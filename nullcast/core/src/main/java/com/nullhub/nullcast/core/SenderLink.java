package com.nullhub.nullcast.core;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayDeque;

/**
 * The headset side of one connection. Sending never blocks the encoder: when Wi-Fi cannot keep up,
 * stale video is thrown away, a new keyframe is requested and the bitrate drops, so the picture
 * softens for a moment instead of falling behind.
 */
public final class SenderLink implements Closeable {
    public interface Listener {
        void onNeedKeyframe();
        void onBitrate(int bitsPerSecond);
        /** Called once, from a background thread, when the link ends for any reason but close(). */
        void onLost();
    }

    private static final long MAX_VIDEO_AGE_NS = 200_000_000L;
    private static final long RAISE_AFTER_NS = 4_000_000_000L;
    private static final long LOWER_AT_MOST_EVERY_NS = 700_000_000L;
    private static final int PING_MS = 1000;
    private static final int MAX_AUDIO_QUEUE = 20;

    private static final class Queued {
        final Wire.Packet packet;
        final long at = System.nanoTime();

        Queued(Wire.Packet packet) { this.packet = packet; }
    }

    private final Socket socket;
    private final DataInputStream in;
    private final DataOutputStream out;
    private final Listener listener;
    private final int maxBitrate, minBitrate;
    public final TvInfo tv;

    private final Object lock = new Object();
    private final ArrayDeque<Queued> control = new ArrayDeque<>();
    private final ArrayDeque<Queued> audio = new ArrayDeque<>();
    private final ArrayDeque<Queued> video = new ArrayDeque<>();
    private boolean waitingForKey = true;
    private boolean ended;
    private int bitrate;
    private long lastChange = System.nanoTime();
    private volatile int rttMs = -1;

    /** Checks that the TV is there and the code is right, without starting a cast. */
    public static TvInfo check(String host, int port, String name, String code) throws IOException {
        try (Socket s = open(host, port)) {
            return hello(new DataInputStream(s.getInputStream()), new DataOutputStream(new BufferedOutputStream(s.getOutputStream())),
                    name, code, true);
        }
    }

    public SenderLink(String host, int port, String name, String code, int maxBitrate, Listener listener)
            throws IOException {
        this.listener = listener;
        this.maxBitrate = maxBitrate;
        this.minBitrate = Math.min(maxBitrate, 2_000_000);
        this.bitrate = maxBitrate;
        socket = open(host, port);
        try {
            in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream(), 32 * 1024));
            tv = hello(in, out, name, code, false);
            socket.setSoTimeout(ReceiverServer.IDLE_TIMEOUT_MS);
        } catch (IOException e) {
            ReceiverServer.closeQuietly(socket);
            throw e;
        }
    }

    /** Begins moving data. Separate from the constructor so callers can publish the link first. */
    public void start() {
        thread(this::writeLoop, "nullcast-send");
        thread(this::readLoop, "nullcast-recv");
    }

    private static Socket open(String host, int port) throws IOException {
        Socket s = new Socket();
        try {
            s.setTcpNoDelay(true);
            // Small on purpose: whatever sits in the kernel's buffer is delay we cannot take back.
            s.setSendBufferSize(192 * 1024);
            s.connect(new InetSocketAddress(host, port), 4000);
            s.setSoTimeout(6000);
            return s;
        } catch (IOException e) {
            ReceiverServer.closeQuietly(s);
            throw e;
        }
    }

    private static TvInfo hello(DataInputStream in, DataOutputStream out, String name, String code, boolean probe)
            throws IOException {
        Wire.write(out, Wire.packet(Wire.HELLO, o -> {
            o.writeInt(Wire.MAGIC);
            o.writeInt(Wire.VERSION);
            o.writeUTF(name);
            o.writeUTF(code);
            o.writeBoolean(probe);
        }));
        out.flush();
        Wire.Packet reply = Wire.read(in, Wire.MAX_HELLO);
        DataInputStream b = new DataInputStream(new ByteArrayInputStream(reply.data));
        if (reply.type == Wire.REJECT) throw new RejectedException(b.readInt());
        if (reply.type != Wire.WELCOME) throw new IOException("not a NullCast TV");
        return new TvInfo(b.readUTF(), b.readUTF(), b.readInt(), b.readInt());
    }

    public void sendVideoConfig(String mime, int width, int height, byte[] codecConfig) {
        enqueueControl(Wire.packet(Wire.VIDEO_CONFIG, o -> {
            o.writeUTF(mime);
            o.writeInt(width);
            o.writeInt(height);
            o.write(codecConfig);
        }));
    }

    public void sendAudioConfig(int sampleRate, int channels) {
        enqueueControl(Wire.packet(Wire.AUDIO_CONFIG, o -> {
            o.writeInt(sampleRate);
            o.writeInt(channels);
        }));
    }

    private void enqueueControl(Wire.Packet p) {
        synchronized (lock) {
            control.add(new Queued(p));
            lock.notifyAll();
        }
    }

    public void sendAudio(byte[] pcm) {
        synchronized (lock) {
            if (ended) return;
            if (audio.size() >= MAX_AUDIO_QUEUE) audio.poll();
            audio.add(new Queued(new Wire.Packet(Wire.AUDIO, 0, 0, pcm)));
            lock.notifyAll();
        }
    }

    public void sendVideo(byte[] data, long ptsUs, boolean key) {
        boolean askKey = false;
        int newBitrate = 0;
        synchronized (lock) {
            if (ended) return;
            long now = System.nanoTime();
            Queued oldest = video.peek();
            if (oldest != null && now - oldest.at > MAX_VIDEO_AGE_NS) {
                video.clear();
                askKey = !key;
                waitingForKey = true;
                if (now - lastChange > LOWER_AT_MOST_EVERY_NS) {
                    lastChange = now;
                    int lowered = Math.max(minBitrate, (int) (bitrate * 0.7));
                    if (lowered != bitrate) newBitrate = bitrate = lowered;
                }
            } else if (bitrate < maxBitrate && now - lastChange > RAISE_AFTER_NS) {
                lastChange = now;
                newBitrate = bitrate = (int) Math.min(maxBitrate, bitrate * 1.15);
            }
            if (key) waitingForKey = false;
            if (!waitingForKey) {
                video.add(new Queued(new Wire.Packet(Wire.VIDEO, key ? Wire.FLAG_KEY : 0, ptsUs, data)));
                lock.notifyAll();
            }
        }
        if (newBitrate != 0) listener.onBitrate(newBitrate);
        if (askKey) listener.onNeedKeyframe();
    }

    /** Round trip to the TV in milliseconds, or -1 before the first answer. */
    public int rttMs() {
        return rttMs;
    }

    private void writeLoop() {
        long nextPing = System.nanoTime();
        try {
            while (true) {
                Wire.Packet p;
                boolean drained;
                synchronized (lock) {
                    long wait;
                    while (!ended && control.isEmpty() && audio.isEmpty() && video.isEmpty()
                            && (wait = (nextPing - System.nanoTime()) / 1_000_000) > 0) {
                        lock.wait(wait);
                    }
                    if (ended) return;
                    if (System.nanoTime() >= nextPing) {
                        nextPing = System.nanoTime() + PING_MS * 1_000_000L;
                        p = new Wire.Packet(Wire.PING, 0, System.nanoTime(), new byte[0]);
                    } else if (!control.isEmpty()) {
                        p = control.poll().packet;
                    } else if (!audio.isEmpty()) {
                        p = audio.poll().packet; // before video: a gap in sound is worse than a late frame
                    } else if (!video.isEmpty()) {
                        p = video.poll().packet;
                    } else {
                        continue;
                    }
                    drained = control.isEmpty() && audio.isEmpty() && video.isEmpty();
                }
                Wire.write(out, p);
                if (drained) out.flush();
            }
        } catch (IOException e) {
            lost();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            lost();
        }
    }

    private void readLoop() {
        try {
            while (true) {
                Wire.Packet p = Wire.read(in, Wire.MAX_HELLO);
                if (p.type == Wire.KEYFRAME) listener.onNeedKeyframe();
                else if (p.type == Wire.PONG) rttMs = (int) ((System.nanoTime() - p.pts) / 1_000_000);
            }
        } catch (IOException e) {
            lost();
        }
    }

    private boolean end() {
        synchronized (lock) {
            if (ended) return false;
            ended = true;
            lock.notifyAll();
            return true;
        }
    }

    private void lost() {
        if (!end()) return;
        ReceiverServer.closeQuietly(socket);
        listener.onLost();
    }

    /** Closing the socket is how the TV learns the cast is over. Not for the UI thread. */
    @Override public void close() {
        end();
        ReceiverServer.closeQuietly(socket);
    }

    private static void thread(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        t.start();
    }
}
