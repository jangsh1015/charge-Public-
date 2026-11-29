package com.bg7yoz.ft8cn.icom;
/**
 * 控制流的基本类。
 *
 * @author BGY70Z
 * @date 2023-08-26
 */

import android.util.Log;

import com.bg7yoz.ft8cn.DiagLogger;

import java.net.DatagramPacket;
import java.util.Timer;
import java.util.TimerTask;

public class ControlUdp extends IcomUdpBase {
    private static final String TAG = "ControlUdp";
    public final String APP_NAME = "FT8CN";

    //与采样率有关，每20ms发送的样本数12000/50=240=F0，实际字节数是（16bit），还要乘以2，也就是480字节


    public String userName;
    public String password;
    public String rigName = "";
    public String audioName = "";
    public byte[] rigMacAddress = new byte[6];//0xA8、0x90包中提供
    public String connectionMode = "";

    public boolean gotAuthOK = false;//token认证通过了
    public boolean isAuthenticated = false;//登录成功
    public boolean rigIsBusy = false;

    //한국어판: 스트림(CI-V·오디오) 상태를 한 곳에 모아 둔다.
    //  라디오는 한 번에 한 세션만 받아 주므로, 이전 세션이 남아 있으면 스트림 요청을 거절한다.
    //  거절되면(0x50 오류·포트 0) 조용히 기다리는 대신 몇 번 다시 요청한다.
    public boolean streamReady = false;//0x50으로 CI-V·오디오 포트를 받아 스트림을 열었다
    public boolean streamRefused = false;//라디오가 스트림 요청을 거절했다(다른 세션 사용 중)
    public int rigCivPort = 0;
    public int rigAudioPort = 0;
    private Timer streamRetryTimer;
    private int streamRetryCount = 0;
    private static final int STREAM_RETRY_MAX = 6;//최대 6번
    private static final long STREAM_RETRY_PERIOD_MS = 1500;//1.5초 간격

    public IcomCivUdp civUdp;
    public AudioUdp audioUdp;


    public ControlUdp(String userName, String password, String remoteIp, int remotePort) {
        udpStyle = IcomUdpStyle.ControlUdp;
        this.userName = userName;
        this.password = password;

        this.rigIp = remoteIp;
        this.rigPort = remotePort;

    }


    @Override
    public void onDataReceived(DatagramPacket packet, byte[] data) {
        // 父类默认处理一下数据包：
        // 控制包0x10（CMD_I_AM_HERE、CMD_RETRANSMIT），
        // ping包0x15
        // 变长包：RETRANSMIT包，type=IComPacketTypes.CMD_RETRANSMIT
        super.onDataReceived(packet, data);
        switch (data.length) {
            case IComPacketTypes.CONTROL_SIZE://在父类中已经实现0x04,0x01指令
                if (IComPacketTypes.ControlPacket.getType(data) == IComPacketTypes.CMD_I_AM_HERE) {
                    rigIp = packet.getAddress().getHostAddress();
                }
                //如果电台回复I'm ready,就发起login
                if (IComPacketTypes.ControlPacket.getType(data) == IComPacketTypes.CMD_I_AM_READY) {
                    sendLoginPacket();//电台准备好了，申请登录 0x80包
                    startIdleTimer();//打开发送空包时钟
                }
                break;
            case IComPacketTypes.TOKEN_SIZE://处理令牌的续订之类的事情
                onReceiveTokenPacket(data);
                break;
            case IComPacketTypes.STATUS_SIZE://0x50电台回复我它的参数：CivPort,AudioPort等
                onReceiveStatusPacket(data);
                break;
            case IComPacketTypes.LOGIN_RESPONSE_SIZE://0x60电台回复登录的请求
                onReceiveLoginResponse(data);
                break;
            case IComPacketTypes.CONNINFO_SIZE://电台会回复2次0x90包，区别在于busy字段
                onReceiveConnInfoPacket(data);
                break;
            case IComPacketTypes.CAP_CAPABILITIES_SIZE://0xA8数据包,返回civ地址
                byte[] audioCap = IComPacketTypes.CapCapabilitiesPacket.getRadioCapPacket(data, 0);
                if (audioCap != null) {
                    civUdp.supportTX = IComPacketTypes.RadioCapPacket.getSupportTX(audioCap);
                    civUdp.civAddress = IComPacketTypes.RadioCapPacket.getCivAddress(audioCap);
                    audioName = IComPacketTypes.RadioCapPacket.getAudioName(audioCap);
                }
                break;
        }
    }


    /**
     * 处理电台发送过来的connInfo（0x90）数据包，电台发送0x90包有两次，第一次busy=0,第二次busy=1。
     * 在0x90数据包中取macAddress，电台名称
     * 这部分留给IcomControlUdp和XieGuControlUdp来处理
     * @param data 0x90数据包
     */
    public void onReceiveConnInfoPacket(byte[] data) {
    }


    /**
     * 处理电台回复登录数据包
     *
     * @param data 0x60数据包
     */
    public void onReceiveLoginResponse(byte[] data) {
        if (IComPacketTypes.ControlPacket.getType(data) == 0x01) return;
        connectionMode = IComPacketTypes.LoginResponsePacket.getConnection(data);
        Log.d(TAG, "connection mode:" + connectionMode);
        if (IComPacketTypes.LoginResponsePacket.authIsOK(data)) {//errorCode=0x00,认证成功
            Log.d(TAG, "onReceiveLoginResponse: Login succeed!");
            if (!isAuthenticated) {
                rigToken = IComPacketTypes.LoginResponsePacket.getToken(data);
                Log.d(TAG, "onReceiveLoginResponse: send token confirm 0x02");
                sendTokenPacket(IComPacketTypes.TOKEN_TYPE_CONFIRM);//发送令牌确认包 0x40
                startTokenTimer();//启动令牌续订时钟
                isAuthenticated = true;
            }
        }
        if (onStreamEvents != null) {//触发认证事件
            onStreamEvents.OnLoginResponse(IComPacketTypes.LoginResponsePacket.authIsOK(data));
        }
    }

    /**
     * 处理电台回复我的参数。0x50数据包
     * 한국어판: 오류 코드와 포트 값을 함께 본다.
     *  - 라디오가 다른 세션을 붙들고 있으면 error!=0 또는 포트 0 으로 거절한다.
     *    예전에는 그대로 포트 0 에 are-you-there 를 보내고 다시 시도하지 않아
     *    'CI-V는 되는데 워터폴이 까만' 상태로 멈춰 있었다.
     *  - 거절이면 잠시 뒤 conninfo(0x90)를 다시 보내 스트림을 다시 요청한다.
     *
     * @param data 0x50数据包
     */
    public void onReceiveStatusPacket(byte[] data) {
        //if (this.authDone) return;//6100会频繁激活0x50包
        if (IComPacketTypes.ControlPacket.getType(data) == 0x01) return;

        int error = IComPacketTypes.StatusPacket.getError(data);
        boolean connected = IComPacketTypes.StatusPacket.getIsConnected(data);
        int civPort = IComPacketTypes.StatusPacket.getRigCivPort(data);
        int audioPort = IComPacketTypes.StatusPacket.getRigAudioPort(data);

        if (!connected) {//라디오가 연결을 끊었다고 알린 경우
            DiagLogger.log("WIFI", "라디오가 연결을 끊었습니다(0x50 disc=1)");
            streamReady = false;
        }

        if (!connected || error != 0 || civPort == 0 || audioPort == 0) {
            //다른 세션이 남아 있어 스트림을 내주지 않는 상태
            streamRefused = true;
            streamReady = false;
            rigCivPort = 0;
            rigAudioPort = 0;
            DiagLogger.log("WIFI", String.format(
                    "스트림 요청 거절: 오류=0x%08x, CI-V 포트=%d, 오디오 포트=%d (다른 세션 사용 중일 수 있음)"
                    , error, civPort, audioPort));
            scheduleStreamRetry();
            if (onStreamEvents != null) {
                onStreamEvents.OnStreamReady(false, 0, 0);
            }
            return;
        }

        rigCivPort = civPort;
        rigAudioPort = audioPort;
        audioUdp.rigPort = audioPort;
        audioUdp.rigIp = rigIp;
        civUdp.rigPort = civPort;
        civUdp.rigIp = rigIp;
        Log.e(TAG, String.format("onReceiveStatusPacket: Status packet 0x50: civRigPort:%d,audioRigPort:%d"
                , civUdp.rigPort, audioUdp.rigPort));
        DiagLogger.log("WIFI", String.format("스트림 준비 완료: CI-V 포트=%d, 오디오 포트=%d", civPort, audioPort));

        streamRetryCount = 0;
        stopTimer(streamRetryTimer);
        streamRefused = false;
        streamReady = true;
        //todo 6100与icom有差异
        //한국어판: 이미 열린 CI-V 스트림을 다시 협상하지 않는다(오디오 재요청 때 CI-V가 끊기지 않게)
        if (civUdp != null && !civUdp.civOpened) {
            civUdp.startAreYouThereTimer();//civ端口启动连接电台
        }
        audioUdp.startAreYouThereTimer();//audio端口启动连接电台
        if (onStreamEvents != null) {
            onStreamEvents.OnStreamReady(true, civPort, audioPort);
        }
    }

    /**
     * 한국어판: 스트림 요청이 거절됐을 때 잠시 뒤 다시 요청한다.
     * 라디오가 이전 세션을 정리하면 그때 받아 준다.
     */
    private void scheduleStreamRetry() {
        if (streamRetryCount >= STREAM_RETRY_MAX) {
            DiagLogger.log("WIFI", "스트림 재요청을 그만둡니다(" + STREAM_RETRY_MAX + "회). 무전기 전원을 껐다 켜거나 잠시 뒤 다시 연결하세요");
            if (onStreamEvents != null) {
                onStreamEvents.OnStreamRefusedGaveUp();
            }
            return;
        }
        streamRetryCount++;
        final int attempt = streamRetryCount;
        stopTimer(streamRetryTimer);
        streamRetryTimer = new Timer();
        streamRetryTimer.schedule(new TimerTask() {
            @Override
            public void run() {
                if (!streamOpened()) return;
                DiagLogger.log("WIFI", String.format("스트림 다시 요청 %d/%d", attempt, STREAM_RETRY_MAX));
                sendConnectionRequest();//0x90 conninfo 다시 보내기
            }
        }, STREAM_RETRY_PERIOD_MS);
    }

    /**
     * 한국어판: 오디오 스트림을 새 포트로 다시 요청한다.
     * 라디오가 이전 포트로 오디오를 보내고 있으면 워터폴이 까맣게 남는다.
     * 포트를 새로 열고 conninfo(0x90)로 새 포트를 알린다.
     *
     * @return 새 오디오 포트. 실패하면 0
     */
    public int requestAudioStreamAgain() {
        if (audioUdp == null || !isAuthenticated) return 0;
        int port = audioUdp.reopenStream();
        if (port == 0) {
            DiagLogger.log("WIFI", "오디오 스트림을 다시 열지 못했습니다");
            return 0;
        }
        DiagLogger.log("WIFI", "오디오 스트림 재요청: 새 로컬 포트 " + port);
        sendConnectionRequest();
        return port;
    }

    /**
     * 处理令牌数据包
     *
     * @param data 0x40数据包
     */
    public void onReceiveTokenPacket(byte[] data) {
        //看是不是续订令牌包
        if (IComPacketTypes.TokenPacket.getRequestType(data) == IComPacketTypes.TOKEN_TYPE_RENEWAL
                && IComPacketTypes.TokenPacket.getRequestReply(data) == 0x02
                && IComPacketTypes.ControlPacket.getType(data) != IComPacketTypes.CMD_RETRANSMIT) {
            int response = IComPacketTypes.TokenPacket.getResponse(data);
            if (response == 0x0000) {//说明续订成功了
                gotAuthOK = true;
            } else if (response == 0xffffffff) {
                remoteId = IComPacketTypes.ControlPacket.getSentId(data);
                localToken = IComPacketTypes.TokenPacket.getTokRequest(data);
                rigToken = IComPacketTypes.TokenPacket.getToken(data);
                sendConnectionRequest();//申请连接
            } else {
                Log.e(TAG, "Token renewal failed,unknow response");
            }
        }
    }

    /**
     * 发送civ指令
     *
     * @param data 指令
     */
    public void sendCivData(byte[] data) {
        civUdp.sendCivData(data);
    }

    /**
     * 发送音频数据到电台
     *
     * @param data 数据
     */
    public void sendWaveData(float[] data) {
        audioUdp.sendTxAudioData(data);
    }

    /**
     * 发送0x90数据包，向电台请求连接
     */
    public void sendConnectionRequest() {
        sendTrackedPacket(IComPacketTypes.ConnInfoPacket.connectRequestPacket((short) 0
                , localId, remoteId, (byte) 0x01, (byte) 0x03, innerSeq, localToken, rigToken
                , rigMacAddress, rigName, userName, IComPacketTypes.AUDIO_SAMPLE_RATE
                , civUdp.getLocalPort(), audioUdp.getLocalPort()
                , IComPacketTypes.TX_BUFFER_SIZE));
        innerSeq++;
    }

    /**
     * 한국어판: 지금 바로 스트림(0x90 conninfo)을 다시 요청한다.
     * 로그인은 됐는데 0x50(스트림 포트)이 오지 않을 때 쓴다.
     */
    public void requestStreamNow() {
        if (!isAuthenticated || !streamOpened()) return;
        DiagLogger.log("WIFI", "스트림 요청(0x90)을 다시 보냅니다");
        sendConnectionRequest();
    }

    /**
     * 发送登录数据包0x80包
     */
    public void sendLoginPacket() {
        sendTrackedPacket(IComPacketTypes.LoginPacket.loginPacketData((short) 0
                , localId, remoteId, innerSeq, localToken, rigToken, userName, password, APP_NAME));
        innerSeq++;
    }

    @Override
    public void setOnStreamEvents(OnStreamEvents onStreamEvents) {
        super.setOnStreamEvents(onStreamEvents);
        audioUdp.onStreamEvents = onStreamEvents;
        civUdp.onStreamEvents = onStreamEvents;
    }

    /**
     * 启动令牌续订时钟
     */
    public void startTokenTimer() {
        stopTimer(tokenTimer);
        Log.d(TAG, String.format("start Toke Timer: local port:%d,remote port %d", localPort, rigPort));
        tokenTimer = new Timer();
        tokenTimer.scheduleAtFixedRate(new TimerTask() {
            @Override
            public void run() {
                sendTokenPacket(IComPacketTypes.TOKEN_TYPE_RENEWAL);
            }
        }, IComPacketTypes.TOKEN_RENEWAL_PERIOD_MS, IComPacketTypes.TOKEN_RENEWAL_PERIOD_MS);
    }

    public void closeAll() {
        stopTimer(streamRetryTimer);
        if (streamOpened()) {
            sendTrackedPacket(IComPacketTypes.TokenPacket.getTokenPacketData((short) 0
                    , localId, remoteId, IComPacketTypes.TOKEN_TYPE_DELETE, innerSeq, localToken, rigToken));
            innerSeq++;
        }
        this.close();//제어·핑·유휴·토큰 시계를 모두 멈추고 제어 소켓을 닫는다
        if (civUdp != null) {
            civUdp.close();
        }
        if (audioUdp != null) {
            audioUdp.stopTXAudio();
            audioUdp.close();
        }
    }
}
