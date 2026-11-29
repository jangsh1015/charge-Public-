package com.bg7yoz.ft8cn.icom;
/**
 * WIFI模式下iCom电台操作。
 *
 * @author BGY70Z
 * @date 2023-03-20
 */

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

import com.bg7yoz.ft8cn.GeneralVariables;
import com.bg7yoz.ft8cn.R;
import com.bg7yoz.ft8cn.icom.IcomUdpBase.IcomUdpStyle;
import com.bg7yoz.ft8cn.ui.ToastMessage;

import java.io.IOException;

public abstract class WifiRig {
    public interface OnDataEvents {
        void onReceivedCivData(byte[] data);

        void onReceivedWaveData(byte[] data);
    }

    /**
     * 한국어판: 연결이 스스로 회복하지 못했을 때 앱 쪽에 알리는 통로.
     */
    public interface OnLinkEvents {
        /**
         * 로그인과 스트림 재요청까지 했는데 오디오가 끝내 들어오지 않았다.
         * (연결은 이미 닫힌 상태로 불린다)
         */
        void onAudioStreamMissing();
    }

    public ControlUdp controlUdp;
    public AudioTrack audioTrack = null;
    public final String ip;
    public final int port;
    public final String userName;
    public final String password;
    public volatile boolean opened = false;
    public boolean isPttOn = false;

    public OnDataEvents onDataEvents;
    private OnLinkEvents onLinkEvents;


    public WifiRig(String ip, int port, String userName, String password) {
        this.ip = ip;
        this.port = port;
        this.userName = userName;
        this.password = password;
    }


    public abstract void start();

    public abstract void setPttOn(boolean on);

    public abstract void sendCivData(byte[] data);

    public abstract void sendWaveData(float[] data);

    /**
     * 关闭各种连接，以及音频
     */
    public abstract void close();


    /**
     * 打开音频，流方式。当收到音频流的时候，播放数据
     */
    public void openAudio() {
        if (audioTrack != null) closeAudio();

        AudioAttributes attributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
        AudioFormat myFormat = new AudioFormat.Builder().setSampleRate(IComPacketTypes.AUDIO_SAMPLE_RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build();
        int mySession = 0;

        audioTrack = new AudioTrack(attributes, myFormat
                , IComPacketTypes.AUDIO_SAMPLE_RATE * 4, AudioTrack.MODE_STREAM
                , mySession);
        audioTrack.play();
    }

    /**
     * 关闭音频
     */
    public void closeAudio() {
        AudioTrack track = audioTrack;
        audioTrack = null;
        if (track != null) {
            try {
                track.stop();
            } catch (Exception ignored) {
            }
            try {
                track.release();//한국어판: 다시 연결할 때 오디오 장치가 남지 않게 반납한다
            } catch (Exception ignored) {
            }
        }
    }

    public void setOnDataEvents(OnDataEvents onDataEvents) {
        this.onDataEvents = onDataEvents;
    }

    public OnLinkEvents getOnLinkEvents() {
        return onLinkEvents;
    }

    public void setOnLinkEvents(OnLinkEvents onLinkEvents) {
        this.onLinkEvents = onLinkEvents;
    }
}
