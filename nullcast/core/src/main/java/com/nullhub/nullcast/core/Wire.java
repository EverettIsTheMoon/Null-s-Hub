package com.nullhub.nullcast.core;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/** The framing both apps speak: type(1) flags(1) length(4) ptsUs(8) payload. */
public final class Wire {
    public static final int MAGIC = 0x4E434153; // "NCAS"
    public static final int VERSION = 1;
    public static final int PORT = 47831;
    public static final int DISCOVERY_PORT = 47830;

    // Quest -> TV
    static final int HELLO = 1, VIDEO_CONFIG = 2, VIDEO = 3, AUDIO_CONFIG = 4, AUDIO = 5, PING = 6;
    // TV -> Quest
    static final int WELCOME = 20, REJECT = 21, KEYFRAME = 22, PONG = 23;

    public static final int REJECT_CODE = 1, REJECT_BUSY = 2, REJECT_VERSION = 3;

    static final int FLAG_KEY = 1;
    static final int MAX_PAYLOAD = 8 * 1024 * 1024;
    static final int MAX_HELLO = 4096;

    private Wire() {}

    static final class Packet {
        final int type, flags;
        final long pts;
        final byte[] data;

        Packet(int type, int flags, long pts, byte[] data) {
            this.type = type;
            this.flags = flags;
            this.pts = pts;
            this.data = data;
        }
    }

    static Packet read(DataInputStream in, int maxPayload) throws IOException {
        int type = in.readUnsignedByte();
        int flags = in.readUnsignedByte();
        int len = in.readInt();
        long pts = in.readLong();
        if (len < 0 || len > maxPayload) throw new IOException("bad packet length " + len);
        byte[] data = new byte[len];
        in.readFully(data);
        return new Packet(type, flags, pts, data);
    }

    static void write(DataOutputStream out, Packet p) throws IOException {
        out.writeByte(p.type);
        out.writeByte(p.flags);
        out.writeInt(p.data.length);
        out.writeLong(p.pts);
        out.write(p.data);
    }

    interface Body { void write(DataOutputStream out) throws IOException; }

    static Packet packet(int type, Body body) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try {
            body.write(new DataOutputStream(bytes));
        } catch (IOException e) {
            throw new IllegalStateException(e); // in-memory, cannot happen
        }
        return new Packet(type, 0, 0, bytes.toByteArray());
    }

    static Packet empty(int type) {
        return new Packet(type, 0, 0, new byte[0]);
    }
}
