package com.bg7yoz.ft8cn.icom;
/**
 * WIFI模式下iCom电台操作。
 *
 * @author BGY70Z
 * @date 2023-03-20
 */

import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;

import com.bg7yoz.ft8cn.DiagLogger;
import com.bg7yoz.ft8cn.GeneralVariables;
import com.bg7yoz.ft8cn.R;
import com.bg7yoz.ft8cn.icom.IcomUdpBase.IcomUdpStyle;
import com.bg7yoz.ft8cn.ui.ToastMessage;

import java.io.IOException;

/**
 * 한국어판: IC-705 Wi-Fi 연결을 끝까지 붙잡아 주는 부분을 보강했다.
 *
 *  - 로그인은 됐는데 오디오(워터폴)가 들어오지 않는 경우를 2~3초마다 살펴보고,
 *    필요하면 오디오 스트림을 새 포트로 다시 요청한다. (최대 3번)
 *  - 스트림 요청이 라디오의 다른 세션 때문에 거절되면, 그 사실과 재시도 상황을 화면에 알린다.
 *  - 그래도 오디오가 없으면 연결을 깔끔히 닫고 링크 리스너에게 알린다. (앱 쪽에서 한 번 자동 재연결)
 *  - 닫기는 몇 번을 불러도 안전하다.
 */
public class IComWifiRig extends WifiRig {

    private static final String TAG = "IComWifiRig";

    //오디오 감시 시간
    private static final long AUDIO_WATCH_FIRST_MS = 3000;//로그인 뒤 첫 확인까지(오디오가 늦게 시작하는 경우를 감안)
    private static final long AUDIO_WATCH_RETRY_MS = 2500;//재요청 사이 간격
    private static final int AUDIO_RESTART_MAX = 3;//자동 재요청 횟수
    //한국어판: FT8 송신(TX)은 15초 가까이 이어진다. 그 동안 IC-705 는 수신 오디오를
    //  줄이거나 멈추므로, 10초로 판정하면 송신 도중에 스스로 연결을 끊어 버린다.
    private static final long AUDIO_GAP_ALERT_MS = 25000;//한 번이라도 오디오가 들어온 뒤, 도중에 소리가 끊겼다고 볼 시간
    private static final long AUDIO_GAP_INITIAL_MS = 10000;//아직 오디오가 한 번도 안 들어온 연결 초기의 판정 시간
    private static final long AUDIO_PTT_GRACE_MS = 15000;//송신이 끝난 직후, 오디오가 돌아오길 기다리는 시간
    private static final long AUDIO_OK_CHECK_MS = 10000;//오디오가 잘 들어오는 동안의 확인 간격

    private Handler watchHandler;
    private final Runnable audioWatchRunnable = new Runnable() {
        @Override
        public void run() {
            onAudioWatch();
        }
    };

    private int audioRestartCount = 0;
    private boolean audioWatchStopped = false;
    private boolean audioStartLogged = false;
    private long lastGapAlertTime = 0;
    //한국어판: 송신 중·송신 직후의 오디오 공백을 끊김으로 보지 않기 위해 둔다
    private long lastPttOffTime = 0;
    private boolean pttGapLogged = false;

    public IComWifiRig(String ip, int port, String userName, String password) {
        super(ip, port, userName, password);
    }

    @Override
    public void start() {
        if (opened) {//이미 열려 있으면 먼저 깔끔히 닫는다
            DiagLogger.log("WIFI", "이미 열린 세션이 있어 먼저 닫습니다");
            close();
        }
        opened = true;
        audioRestartCount = 0;
        audioWatchStopped = false;
        audioStartLogged = false;
        DiagLogger.log("WIFI", String.format("세션 시작: %s:%d, 사용자=%s", ip, port, userName));
        openAudio();//打开音频
        controlUdp = new IcomControlUdp(userName, password, ip, port);

        //设置事件，这里可以处理电台状态，和接收电台送来的音频数据
        controlUdp.setOnStreamEvents(new IcomUdpBase.OnStreamEvents() {
            @Override
            public void OnReceivedIAmHere(byte[] data) {

            }

            @Override
            public void OnReceivedCivData(byte[] data) {
                if (onDataEvents != null) {
                    onDataEvents.onReceivedCivData(data);
                }
            }

            @Override
            public void OnReceivedAudioData(byte[] audioData) {
                if (onDataEvents != null) {
                    onDataEvents.onReceivedWaveData(audioData);
                }
                if (audioTrack != null) {
                    audioTrack.write(audioData, 0, audioData.length
                            , AudioTrack.WRITE_NON_BLOCKING);
                }
                if (!audioStartLogged) {
                    audioStartLogged = true;
                    DiagLogger.log("WIFI", "오디오가 들어오기 시작했습니다. 워터폴 표시를 시작합니다");
                }
            }

            @Override
            public void OnUdpSendIOException(IcomUdpStyle style, IOException e) {
                //한국어판: Wi-Fi 스트림 시간 초과·송신 오류를 기록에 남긴다
                DiagLogger.log("WIFI", String.format("UDP %s 오류: %s"
                        , IcomUdpBase.getUdpStyle(style), e == null ? "(없음)" : e.getMessage()));
                ToastMessage.show(String.format(GeneralVariables.getStringFromResource(
                        R.string.network_exception), IcomUdpBase.getUdpStyle(style), e.getMessage()));
                close();
            }

            @Override
            public void OnLoginResponse(boolean authIsOK) {
                //한국어판: 로그인 성공·실패를 기록에 남긴다
                DiagLogger.log("WIFI", authIsOK ? "IC-705 로그인 성공" : "IC-705 로그인 실패(아이디·비밀번호 확인)");
                if (authIsOK) {
                    ToastMessage.show(GeneralVariables.getStringFromResource(R.string.login_succeed));
                    startAudioWatch(AUDIO_WATCH_FIRST_MS);
                } else {
                    ToastMessage.show(GeneralVariables.getStringFromResource(R.string.loging_failed));
                    stopAudioWatch();
                    controlUdp.closeAll();
                }
            }

            @Override
            public void OnStreamReady(boolean ok, int civPort, int audioPort) {
                if (ok) {
                    DiagLogger.log("WIFI", String.format("스트림을 받았습니다(CI-V %d, 오디오 %d)", civPort, audioPort));
                    startAudioWatch(AUDIO_WATCH_FIRST_MS);
                } else {
                    ToastMessage.show(GeneralVariables.getStringFromResource(R.string.icom_stream_refused));
                }
            }

            @Override
            public void OnStreamRefusedGaveUp() {
                ToastMessage.show(GeneralVariables.getStringFromResource(R.string.icom_stream_refused_give_up));
                giveUpLink("스트림 요청이 계속 거절되었습니다", false);
            }

        });
        controlUdp.openStream();//打开端口
        controlUdp.startAreYouThereTimer();//开始连接电台
    }

    /**
     * 한국어판: 오디오 감시를 (다시) 건다.
     *
     * @param delayMs 첫 확인까지의 시간
     */
    private void startAudioWatch(long delayMs) {
        if (watchHandler == null) {
            watchHandler = new Handler(Looper.getMainLooper());
        }
        watchHandler.removeCallbacks(audioWatchRunnable);
        audioWatchStopped = false;
        watchHandler.postDelayed(audioWatchRunnable, delayMs);
    }

    private void stopAudioWatch() {
        audioWatchStopped = true;
        if (watchHandler != null) {
            watchHandler.removeCallbacks(audioWatchRunnable);
        }
    }

    /**
     * 오디오가 들어오는지 살펴보고, 없으면 스트림을 다시 요청한다.
     */
    private void onAudioWatch() {
        if (!opened || controlUdp == null || audioWatchStopped) {
            return;
        }
        IcomAudioUdp audio = controlUdp.audioUdp instanceof IcomAudioUdp
                ? (IcomAudioUdp) controlUdp.audioUdp : null;
        if (audio == null) {
            return;
        }
        //한국어판: 연결 초기에는 10초, 한 번이라도 오디오가 들어온 뒤에는 25초로 본다
        long gapLimit = audio.hasHadAudio() ? AUDIO_GAP_ALERT_MS : AUDIO_GAP_INITIAL_MS;
        if (audio.hasAudio(gapLimit)) {//오디오가 들어오고 있다
            audioRestartCount = 0;
            lastGapAlertTime = 0;
            pttGapLogged = false;
            //잘 들어오는 동안에는 10초에 한 번만 살펴본다(배터리)
            watchHandler.postDelayed(audioWatchRunnable, AUDIO_OK_CHECK_MS);
            return;
        }

        //한국어판: 송신 중(또는 송신이 막 끝난 직후)에는 라디오가 수신 오디오를 줄이는 것이
        //  정상이다. 이때는 끊김으로 보지 않고 다음에 다시 살펴본다.
        //  (예전에는 송신 도중에 스트림을 다시 요청하고, 3번 실패하면 스스로 연결을 끊었다)
        long pttOffAgo = lastPttOffTime == 0 ? Long.MAX_VALUE
                : System.currentTimeMillis() - lastPttOffTime;
        if (isTransmitting()) {
            if (!pttGapLogged) {
                pttGapLogged = true;
                DiagLogger.log("WIFI", "송신 중이라 오디오 공백을 끊김으로 보지 않습니다");
            }
            watchHandler.postDelayed(audioWatchRunnable, AUDIO_OK_CHECK_MS);
            return;
        }
        if (pttOffAgo < AUDIO_PTT_GRACE_MS) {
            if (!pttGapLogged) {
                pttGapLogged = true;
                DiagLogger.log("WIFI", "송신이 끝나 오디오가 돌아오기를 기다립니다");
            }
            watchHandler.postDelayed(audioWatchRunnable, AUDIO_WATCH_RETRY_MS);
            return;
        }

        if (!controlUdp.isAuthenticated) {//아직 로그인 전이면 조금 더 기다린다
            watchHandler.postDelayed(audioWatchRunnable, AUDIO_WATCH_RETRY_MS);
            return;
        }

        if (!controlUdp.streamReady) {
            //아직 스트림 포트를 받지 못한 상태 - 스트림 요청을 한 번 더 보낸다
            if (audioRestartCount < AUDIO_RESTART_MAX) {
                audioRestartCount++;
                DiagLogger.log("WIFI", String.format("아직 스트림이 없어 요청을 다시 보냅니다(%d/%d)"
                        , audioRestartCount, AUDIO_RESTART_MAX));
                controlUdp.requestStreamNow();
                watchHandler.postDelayed(audioWatchRunnable, AUDIO_WATCH_RETRY_MS);
            } else {
                giveUpLink("스트림 포트를 받지 못했습니다", true);
            }
            return;
        }

        //스트림은 열렸는데 오디오가 없다 - 새 포트로 다시 요청한다
        if (audioRestartCount < AUDIO_RESTART_MAX) {
            audioRestartCount++;
            DiagLogger.log("WIFI", String.format("오디오가 들어오지 않아 오디오 스트림을 다시 요청합니다(%d/%d)"
                    , audioRestartCount, AUDIO_RESTART_MAX));
            ToastMessage.show(String.format(GeneralVariables.getStringFromResource(
                    R.string.icom_audio_retry), audioRestartCount, AUDIO_RESTART_MAX));
            controlUdp.requestAudioStreamAgain();
            if (lastGapAlertTime == 0) {
                lastGapAlertTime = System.currentTimeMillis();
            }
            watchHandler.postDelayed(audioWatchRunnable, AUDIO_WATCH_RETRY_MS);
        } else {
            giveUpLink("오디오 스트림을 다시 요청했지만 들어오지 않았습니다", true);
        }
    }

    /**
     * 한국어판: 연결을 스스로 회복하지 못했을 때. 연결을 닫고 리스너에게 알린다.
     *
     * @param reason           기록에 남길 사유
     * @param showAudioToast   '오디오가 들어오지 않아…' 안내를 보일지
     */
    private void giveUpLink(String reason, boolean showAudioToast) {
        DiagLogger.log("WIFI", reason + " - 연결을 닫고 다시 연결합니다");
        stopAudioWatch();
        if (showAudioToast) {
            ToastMessage.show(GeneralVariables.getStringFromResource(R.string.icom_audio_failed));
        }
        OnLinkEvents listener = getOnLinkEvents();
        close();
        if (listener != null) {
            listener.onAudioStreamMissing();
        }
    }

    @Override
    public void setPttOn(boolean on) {//打开PTT
        isPttOn = on;
        if (!on) {
            //한국어판: 송신이 끝난 시각을 기억해 두었다가, 오디오가 돌아올 때까지 기다린다
            lastPttOffTime = System.currentTimeMillis();
        }
        if (controlUdp != null) {
            controlUdp.civUdp.sendPttAction(on);
            controlUdp.audioUdp.isPttOn = on;
        }
    }

    /**
     * 한국어판: 지금 송신 중인지(이 객체와 오디오 스트림 어느 쪽이든).
     *
     * @return 송신 중이면 true
     */
    private boolean isTransmitting() {
        if (isPttOn) {
            return true;
        }
        return controlUdp != null && controlUdp.audioUdp != null && controlUdp.audioUdp.isPttOn;
    }

    @Override
    public void sendCivData(byte[] data) {
        if (controlUdp != null) {
            controlUdp.sendCivData(data);
        }
    }

    @Override
    public void sendWaveData(float[] data) {//发送音频数据到电台
        if (controlUdp != null) {
            controlUdp.sendWaveData(data);
        }
    }

    /**
     * 关闭各种连接，以及音频
     * 한국어판: 여러 번 불러도 안전하고, 제어 스트림이 만들어지기 전에
     * 닫아도 예외가 나지 않는다.
     */
    @Override
    public void close() {
        stopAudioWatch();
        opened = false;
        if (controlUdp != null) {
            try {
                controlUdp.closeAll();
            } catch (Exception e) {
                DiagLogger.log("WIFI", "연결을 닫다 생긴 오류: " + e.getMessage());
            }
            controlUdp = null;
        }
        closeAudio();
        DiagLogger.log("WIFI", "세션을 닫았습니다");
    }
}
