package com.nullhub.nullcast.tv;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.view.Surface;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;

/** Decodes to the screen as soon as frames arrive. All state lives on one handler thread. */
final class VideoPlayer {
    private static final String TAG = "NullCastVideo";
    private static final int MAX_QUEUE = 20;
    private static final int MAX_FRAME_BYTES = 4 * 1024 * 1024;

    private static final class Frame {
        final byte[] data;
        final long pts;
        final boolean key;

        Frame(byte[] data, long pts, boolean key) {
            this.data = data;
            this.pts = pts;
            this.key = key;
        }
    }

    private final Surface surface;
    private final Runnable requestKeyframe;
    private final HandlerThread thread = new HandlerThread("nullcast-video", android.os.Process.THREAD_PRIORITY_DISPLAY);
    private final Handler handler;
    private final ArrayDeque<Frame> frames = new ArrayDeque<>();
    private final ArrayDeque<Integer> inputs = new ArrayDeque<>();
    private MediaCodec codec;
    private boolean waitingForKey = true;
    private String mime;
    private int width, height;
    private byte[] csd;
    private int failures;

    volatile int rendered, dropped;
    volatile long bytes;
    volatile String description = "";
    volatile boolean failed;

    VideoPlayer(Surface surface, Runnable requestKeyframe) {
        this.surface = surface;
        this.requestKeyframe = requestKeyframe;
        thread.start();
        handler = new Handler(thread.getLooper());
    }

    void configure(String mime, int width, int height, byte[] csd) {
        handler.post(() -> {
            this.mime = mime;
            this.width = width;
            this.height = height;
            this.csd = csd;
            failures = 0;
            failed = false;
            open();
        });
    }

    void feed(byte[] data, long pts, boolean key) {
        bytes += data.length;
        handler.post(() -> {
            if (codec == null) return;
            if (frames.size() >= MAX_QUEUE) {
                dropped += frames.size();
                frames.clear();
                waitingForKey = true;
                if (!key) requestKeyframe.run();
            }
            if (key) waitingForKey = false;
            if (waitingForKey) {
                dropped++;
                return;
            }
            frames.add(new Frame(data, pts, key));
            pump();
        });
    }

    void release() {
        handler.post(() -> {
            close();
            thread.quit();
        });
        try {
            thread.join(2000); // the surface may be destroyed right after this returns
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void open() {
        close();
        // Low-latency decoding is a hint some decoders reject outright, so fall back to plain settings.
        if (!tryOpen(true) && !tryOpen(false)) {
            failed = true;
            description = "This TV could not start its " + mime + " decoder";
            return;
        }
        requestKeyframe.run();
    }

    private boolean tryOpen(boolean lowLatency) {
        try {
            MediaFormat format = MediaFormat.createVideoFormat(mime, width, height);
            format.setByteBuffer("csd-0", ByteBuffer.wrap(csd));
            format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, MAX_FRAME_BYTES);
            if (lowLatency) {
                if (Build.VERSION.SDK_INT >= 23) format.setInteger(MediaFormat.KEY_PRIORITY, 0);
                if (Build.VERSION.SDK_INT >= 30) format.setInteger(MediaFormat.KEY_LOW_LATENCY, 1);
            }
            codec = MediaCodec.createDecoderByType(mime);
            if (Build.VERSION.SDK_INT >= 23) codec.setCallback(new Callback(), handler);
            else codec.setCallback(new Callback()); // uses this thread's looper
            codec.configure(format, surface, null, 0);
            codec.start();
            description = (mime.endsWith("hevc") ? "HEVC " : "H.264 ") + width + "×" + height;
            return true;
        } catch (Exception e) {
            Log.w(TAG, "decoder start failed, lowLatency=" + lowLatency, e);
            close();
            return false;
        }
    }

    private void close() {
        frames.clear();
        inputs.clear();
        waitingForKey = true;
        MediaCodec old = codec;
        codec = null;
        if (old != null) {
            try {
                old.release();
            } catch (RuntimeException e) {
                Log.w(TAG, "decoder release", e);
            }
        }
    }

    private void pump() {
        while (codec != null && !frames.isEmpty() && !inputs.isEmpty()) {
            Frame f = frames.poll();
            int index = inputs.poll();
            try {
                ByteBuffer buffer = codec.getInputBuffer(index);
                if (buffer == null || buffer.capacity() < f.data.length) {
                    inputs.addFirst(index);
                    lostPicture();
                    return;
                }
                buffer.clear();
                buffer.put(f.data);
                codec.queueInputBuffer(index, 0, f.data.length, f.pts, 0);
            } catch (IllegalStateException e) {
                recover(e);
            }
        }
    }

    private void lostPicture() {
        dropped += frames.size() + 1;
        frames.clear();
        waitingForKey = true;
        requestKeyframe.run();
    }

    private void recover(Exception e) {
        Log.w(TAG, "decoder failed", e);
        close();
        if (++failures <= 5) open();
        else {
            failed = true;
            description = "The video decoder keeps failing. Try a lower quality on the headset.";
        }
    }

    private final class Callback extends MediaCodec.Callback {
        @Override public void onInputBufferAvailable(MediaCodec c, int index) {
            if (c != codec) return;
            inputs.add(index);
            pump();
        }

        @Override public void onOutputBufferAvailable(MediaCodec c, int index, MediaCodec.BufferInfo info) {
            if (c != codec) return;
            try {
                // "Now" as the display time lets the compositor skip a frame if two arrive in one refresh.
                c.releaseOutputBuffer(index, System.nanoTime());
                rendered++;
            } catch (IllegalStateException e) {
                recover(e);
            }
        }

        @Override public void onError(MediaCodec c, MediaCodec.CodecException e) {
            if (c == codec) recover(e);
        }

        @Override public void onOutputFormatChanged(MediaCodec c, MediaFormat format) { }
    }

    /** Tallest 16:9 picture a hardware decoder here plays at 60 fps, or 0. */
    static int maxHeight(String mime) {
        int best = 0;
        for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
            if (info.isEncoder() || isSoftware(info)) continue;
            for (String type : info.getSupportedTypes()) {
                if (!type.equalsIgnoreCase(mime)) continue;
                MediaCodecInfo.VideoCapabilities v = info.getCapabilitiesForType(type).getVideoCapabilities();
                for (int h : new int[] {2160, 1440, 1080, 720}) {
                    if (v.areSizeAndRateSupported(h * 16 / 9, h, 60)) {
                        best = Math.max(best, h);
                        break;
                    }
                }
            }
        }
        return best;
    }

    private static boolean isSoftware(MediaCodecInfo info) {
        if (Build.VERSION.SDK_INT >= 29) return info.isSoftwareOnly();
        String n = info.getName().toLowerCase(java.util.Locale.ROOT);
        return n.startsWith("omx.google.") || n.startsWith("c2.android.");
    }
}
