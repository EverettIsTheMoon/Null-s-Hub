package com.nullhub.nullcast.core;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;

/** The TV side: accepts one headset at a time and hands its audio and video to a listener. */
public final class ReceiverServer implements Closeable {
    /** Calls for one cast all come from one background thread, in order. */
    public interface Listener {
        void onConnected(String headsetName);
        void onVideoConfig(String mime, int width, int height, byte[] codecConfig);
        void onVideo(byte[] data, long ptsUs, boolean keyframe);
        void onAudioConfig(int sampleRate, int channels);
        void onAudio(byte[] pcm);
        void onDisconnected();
    }

    static final int IDLE_TIMEOUT_MS = 6000;
    private static final int HANDSHAKE_TIMEOUT_MS = 3000;
    private static final int WRONG_CODE_DELAY_MS = 1500; // makes guessing the code slow

    private final TvInfo info;
    private final String code;
    private final Listener listener;
    private final ServerSocket server;
    private final Object lock = new Object();
    private Session session;
    private volatile Socket handshaking;
    private volatile boolean closed;

    public ReceiverServer(int port, TvInfo info, String code, Listener listener) throws IOException {
        this.info = info;
        this.code = code;
        this.listener = listener;
        server = new ServerSocket();
        server.setReuseAddress(true);
        server.setReceiveBufferSize(256 * 1024);
        server.bind(new InetSocketAddress(port));
        Thread t = new Thread(this::acceptLoop, "nullcast-accept");
        t.setDaemon(true);
        t.start();
    }

    public int port() {
        return server.getLocalPort();
    }

    /** Asks the headset for a fresh keyframe, after the picture has been lost. Not for the UI thread. */
    public void requestKeyframe() {
        Session s;
        synchronized (lock) { s = session; }
        if (s != null) s.send(Wire.empty(Wire.KEYFRAME));
    }

    private void acceptLoop() {
        while (!closed) {
            Socket socket;
            try {
                socket = server.accept();
            } catch (IOException e) {
                if (closed) return;
                sleep(200);
                continue;
            }
            handshaking = socket;
            if (closed) closeQuietly(socket);
            boolean kept = false;
            try {
                kept = handshake(socket);
            } catch (IOException | RuntimeException ignored) {
                // Something that does not speak our protocol, or a dropped connection.
            } finally {
                handshaking = null;
                if (!kept) closeQuietly(socket);
            }
        }
    }

    private boolean handshake(Socket socket) throws IOException {
        socket.setTcpNoDelay(true);
        // The deadline covers the whole hello, so a slow trickle of bytes cannot hold the door shut.
        socket.setSoTimeout(HANDSHAKE_TIMEOUT_MS);
        Thread watchdog = new Thread(() -> {
            try {
                Thread.sleep(HANDSHAKE_TIMEOUT_MS);
                closeQuietly(socket);
            } catch (InterruptedException done) {
                // Hello arrived in time.
            }
        }, "nullcast-handshake");
        watchdog.setDaemon(true);
        watchdog.start();

        DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream(), 64 * 1024));
        DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
        String name, givenCode;
        boolean probe;
        try {
            Wire.Packet hello = Wire.read(in, Wire.MAX_HELLO);
            DataInputStream b = new DataInputStream(new ByteArrayInputStream(hello.data));
            if (hello.type != Wire.HELLO || b.readInt() != Wire.MAGIC) return false;
            if (b.readInt() != Wire.VERSION) return reject(out, Wire.REJECT_VERSION);
            name = b.readUTF();
            givenCode = b.readUTF();
            probe = b.readBoolean();
        } finally {
            watchdog.interrupt();
        }
        if (!givenCode.equals(code)) {
            sleep(WRONG_CODE_DELAY_MS);
            return reject(out, Wire.REJECT_CODE);
        }
        Session s = null;
        synchronized (lock) {
            if (closed) return false;
            if (session != null) return reject(out, Wire.REJECT_BUSY);
            if (!probe) session = s = new Session(socket, in, out, name);
        }
        boolean started = false;
        try {
            Wire.write(out, Wire.packet(Wire.WELCOME, o -> {
                o.writeUTF(info.id);
                o.writeUTF(info.name);
                o.writeInt(info.maxAvcHeight);
                o.writeInt(info.maxHevcHeight);
            }));
            out.flush();
            if (s == null) return false; // only checking the code
            socket.setSoTimeout(IDLE_TIMEOUT_MS);
            Thread t = new Thread(s, "nullcast-session");
            t.setDaemon(true);
            t.start();
            started = true;
            return true;
        } finally {
            if (s != null && !started) synchronized (lock) { session = null; }
        }
    }

    private static boolean reject(DataOutputStream out, int reason) throws IOException {
        Wire.write(out, Wire.packet(Wire.REJECT, o -> o.writeInt(reason)));
        out.flush();
        return false;
    }

    private final class Session implements Runnable {
        final Socket socket;
        final DataInputStream in;
        final DataOutputStream out;
        final String name;

        Session(Socket socket, DataInputStream in, DataOutputStream out, String name) {
            this.socket = socket;
            this.in = in;
            this.out = out;
            this.name = name;
        }

        @Override public void run() {
            listener.onConnected(name);
            try {
                while (dispatch(Wire.read(in, Wire.MAX_PAYLOAD))) { }
            } catch (IOException | RuntimeException ignored) {
                // Headset left, slept or lost Wi-Fi.
            } finally {
                closeQuietly(socket);
                listener.onDisconnected();
                synchronized (lock) { session = null; }
            }
        }

        private boolean dispatch(Wire.Packet p) throws IOException {
            switch (p.type) {
                case Wire.VIDEO_CONFIG: {
                    DataInputStream b = new DataInputStream(new ByteArrayInputStream(p.data));
                    String mime = b.readUTF();
                    int w = b.readInt(), h = b.readInt();
                    byte[] csd = new byte[b.available()];
                    b.readFully(csd);
                    listener.onVideoConfig(mime, w, h, csd);
                    return true;
                }
                case Wire.VIDEO:
                    listener.onVideo(p.data, p.pts, (p.flags & Wire.FLAG_KEY) != 0);
                    return true;
                case Wire.AUDIO_CONFIG: {
                    DataInputStream b = new DataInputStream(new ByteArrayInputStream(p.data));
                    listener.onAudioConfig(b.readInt(), b.readInt());
                    return true;
                }
                case Wire.AUDIO:
                    listener.onAudio(p.data);
                    return true;
                case Wire.PING:
                    send(new Wire.Packet(Wire.PONG, 0, p.pts, new byte[0]));
                    return true;
                default:
                    return true;
            }
        }

        void send(Wire.Packet p) {
            synchronized (out) {
                try {
                    Wire.write(out, p);
                    out.flush();
                } catch (IOException e) {
                    closeQuietly(socket);
                }
            }
        }
    }

    @Override public void close() {
        Session s;
        synchronized (lock) {
            closed = true;
            s = session;
        }
        closeQuietly(server);
        Socket h = handshaking;
        if (h != null) closeQuietly(h);
        if (s != null) closeQuietly(s.socket);
    }

    static void closeQuietly(Closeable c) {
        try {
            c.close();
        } catch (IOException ignored) {
            // Already gone.
        }
    }

    private static void sleep(int ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
