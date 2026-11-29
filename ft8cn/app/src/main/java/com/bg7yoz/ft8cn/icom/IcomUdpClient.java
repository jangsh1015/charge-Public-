package com.bg7yoz.ft8cn.icom;
/**
 * 简单封装的udp协议处理
 *
 * @author BGY70Z
 * @date 2023-03-20
 */

import android.util.Log;

import com.bg7yoz.ft8cn.DiagLogger;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 한국어판: UDP 송수신을 다시 손봤다.
 *
 *  - 예전에는 보내는 스레드가 하나뿐인 Runnable 을 여러 곳에서 함께 써서, 제어·CI-V·오디오가
 *    동시에 보낼 때 앞 패킷의 주소·길이를 덮어쓰는 일이 있었다. 이제 보낼 때마다 값이 고정된
 *    작업을 하나씩 만들어 보낸다.
 *  - 예전에는 받기 스레드가 끝나면서 sendSocket 을 null 로 지웠는데, 그 사이 새로 연 소켓이
 *    들어 있으면 그것까지 지워져 송신이 조용히 멈췄다. 이제 받기 스레드는 자기 소켓만 다룬다.
 *  - 연결을 다시 열 때(오디오 스트림 재요청 등) 이전 스레드가 새 소켓을 건드리지 않는다.
 */
public class IcomUdpClient {
    private static final String TAG = "RadioUdpSocket";
    private static final String DIAG_TAG = "WIFI";

    private final int MAX_BUFFER_SIZE = 1024 * 2;
    private final Object sendLock = new Object();
    private DatagramSocket sendSocket;
    private final int preferredLocalPort;//-1 이면 임의 포트
    private int localPort = -1;
    private volatile boolean activated = false;
    private OnUdpEvents onUdpEvents = null;
    private final ExecutorService doReceiveThreadPool = Executors.newCachedThreadPool();
    private final ExecutorService sendDataThreadPool = Executors.newCachedThreadPool();

    public IcomUdpClient() {//本地端口随机
        preferredLocalPort = -1;
    }

    public IcomUdpClient(int localPort) {//如果localPort==-1，本地端口随机
        this.preferredLocalPort = localPort;
    }

    public void sendData(byte[] data, String ip, int port) throws UnknownHostException {
        if (!activated || data == null) return;

        InetAddress address = InetAddress.getByName(ip);
        sendDataThreadPool.execute(new SendDataRunnable(this, data, address, port));
    }

    /**
     * 보내기 작업. 보낼 값은 만들 때 고정되므로 여러 스레드가 동시에 불러도 섞이지 않는다.
     */
    private static class SendDataRunnable implements Runnable {
        private final byte[] data;
        private final int port;
        private final InetAddress address;
        private final IcomUdpClient client;

        public SendDataRunnable(IcomUdpClient client, byte[] data, InetAddress address, int port) {
            this.client = client;
            this.data = data;
            this.address = address;
            this.port = port;
        }

        @Override
        public void run() {
            DatagramPacket packet = new DatagramPacket(data, data.length, address, port);
            DatagramSocket socket = client.sendSocket;
            if (socket == null || socket.isClosed()) return;
            synchronized (client.sendLock) {
                try {
                    socket.send(packet);
                } catch (IOException e) {
                    //한국어판: 소켓이 닫히는 중이면 오류로 보지 않는다
                    if (client.activated) {
                        Log.e(TAG, "IComUdpClient: " + e.getMessage());
                        if (client.onUdpEvents != null) {
                            client.onUdpEvents.OnUdpSendIOException(e);
                        }
                    }
                }
            }
        }
    }

    public boolean isActivated() {
        return activated;
    }

    public synchronized void setActivated(boolean activated) throws SocketException {
        if (this.activated == activated) {
            return;//이미 그 상태
        }
        this.activated = activated;
        if (activated) {//通过activated判断是否结束接收线程，并清空sendSocket指针
            DatagramSocket socket = new DatagramSocket(null);
            socket.setReuseAddress(true);
            if (preferredLocalPort > 0) {//绑定指定的本机端口
                socket.bind(new InetSocketAddress(preferredLocalPort));
            } else {
                socket.bind(new InetSocketAddress(0));
            }
            sendSocket = socket;
            localPort = socket.getLocalPort();
            Log.d(TAG, "openUdpPort: " + localPort);
            DiagLogger.log(DIAG_TAG, "UDP 포트 열기: " + localPort);
            receiveData(socket);
        } else {
            DatagramSocket socket = sendSocket;
            sendSocket = null;//받기 스레드가 더 이상 이 소켓을 쓰지 않게 먼저 떼어 낸다
            if (socket != null) {
                socket.close();
            }
        }
    }

    /**
     * 이 소켓으로 받기만 한다. 소켓이 닫히면 조용히 끝나고, 다른 소켓은 건드리지 않는다.
     *
     * @param socket 이번에 연 소켓
     */
    private void receiveData(final DatagramSocket socket) {
        doReceiveThreadPool.execute(new Runnable() {
            @Override
            public void run() {
                while (activated && socket == sendSocket) {
                    byte[] data = new byte[MAX_BUFFER_SIZE];
                    DatagramPacket packet = new DatagramPacket(data, data.length);
                    try {
                        socket.receive(packet);
                        if (onUdpEvents != null) {
                            byte[] temp = Arrays.copyOf(packet.getData(), packet.getLength());
                            onUdpEvents.OnReceiveData(socket, packet, temp);
                        }
                    } catch (IOException e) {
                        if (activated && socket == sendSocket) {
                            Log.e(TAG, "receiveData: error:" + e.getMessage());
                            DiagLogger.log(DIAG_TAG, "UDP 수신 오류(" + localPort + "): " + e.getMessage());
                        }
                        break;//소켓이 닫혔거나 오류 - 이 스레드는 여기서 끝난다
                    }
                }
                if (!socket.isClosed()) {
                    socket.close();
                }
                Log.d(TAG, "udpClient: is exit! port:" + localPort);
            }
        });
    }

    public void setOnUdpEvents(OnUdpEvents onUdpEvents) {
        this.onUdpEvents = onUdpEvents;
    }

    public interface OnUdpEvents {
        void OnReceiveData(DatagramSocket socket, DatagramPacket packet, byte[] data);

        void OnUdpSendIOException(IOException e);
    }

    public int getLocalPort() {
        return localPort;
    }

    public String getLocalIp() {
        if (sendSocket != null) {
            return sendSocket.getLocalAddress().toString();
        } else {
            return "127.0.0.1";
        }
    }

    public DatagramSocket getSendSocket() {
        return sendSocket;
    }


    public static String byteToStr(byte[] data) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < data.length; i++) {
            s.append(String.format("%02x ", data[i] & 0xff));
        }
        return s.toString();
    }
}
