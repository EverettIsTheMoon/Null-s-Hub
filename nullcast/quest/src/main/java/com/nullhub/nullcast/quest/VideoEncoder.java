package com.nullhub.nullcast.quest;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.view.Surface;
import java.io.IOException;
import java.nio.ByteBuffer;

/** Hardware encoder fed by a Surface, tuned for low delay. */
final class VideoEncoder {
    interface Output {
        void onConfig(byte[] codecConfig);
        void onFrame(byte[] data, long ptsUs, boolean key);
        void onFailed();
    }

    private static final String TAG = "NullCastEncoder";
    static final int FPS = 60;

    final String mime;
    final int width, height;
    final Surface surface;
    private final HandlerThread thread = new HandlerThread("nullcast-encode", android.os.Process.THREAD_PRIORITY_VIDEO);
    private final MediaCodec codec;
    private boolean released;
    private Surface inputSurface;

    VideoEncoder(String mime, int height, int bitrate, Output output) throws IOException {
        this.mime = mime;
        this.height = height;
        this.width = height * 16 / 9;
        thread.start();
        // H.264 High profile looks better at the same bitrate, but not every encoder accepts it.
        boolean avc = mime.equals(MediaFormat.MIMETYPE_VIDEO_AVC);
        MediaCodec c;
        try {
            c = open(output, avc, bitrate);
        } catch (IOException | RuntimeException e) {
            if (!avc) throw failed(e);
            try {
                c = open(output, false, bitrate);
            } catch (IOException | RuntimeException plain) {
                throw failed(plain);
            }
        }
        codec = c;
        surface = inputSurface;
        Log.i(TAG, "encoding " + mime + " " + width + "x" + height + " at " + bitrate);
    }

    private MediaCodec open(Output output, boolean highProfile, int bitrate) throws IOException {
        MediaCodec c = MediaCodec.createEncoderByType(mime);
        try {
            c.setCallback(new Callback(output), new Handler(thread.getLooper()));
            MediaFormat f = format(mime, width, height, bitrate);
            if (highProfile) {
                f.setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileHigh);
                f.setInteger(MediaFormat.KEY_LEVEL, height > 1080 ? MediaCodecInfo.CodecProfileLevel.AVCLevel51
                        : MediaCodecInfo.CodecProfileLevel.AVCLevel42);
            }
            c.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            inputSurface = c.createInputSurface();
            c.start();
            return c;
        } catch (RuntimeException e) {
            c.release();
            throw e;
        }
    }

    private IOException failed(Exception cause) {
        thread.quit();
        return new IOException("encoder " + mime + " " + height + "p", cause);
    }

    private static MediaFormat format(String mime, int width, int height, int bitrate) {
        MediaFormat f = MediaFormat.createVideoFormat(mime, width, height);
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        f.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
        f.setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR);
        f.setInteger(MediaFormat.KEY_FRAME_RATE, FPS);
        f.setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER, FPS);
        // Keyframes are big and cause bursts; the TV asks for one whenever it needs it.
        f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 5);
        f.setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000);
        f.setInteger(MediaFormat.KEY_PRIORITY, 0);
        f.setInteger(MediaFormat.KEY_LATENCY, 1);
        f.setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0);
        return f;
    }

    synchronized void requestKeyframe() {
        set(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
    }

    synchronized void setBitrate(int bitsPerSecond) {
        set(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, bitsPerSecond);
    }

    private void set(String key, int value) {
        if (released) return;
        Bundle b = new Bundle();
        b.putInt(key, value);
        try {
            codec.setParameters(b);
        } catch (IllegalStateException e) {
            Log.w(TAG, "encoder is not running", e);
        }
    }

    synchronized void release() {
        if (released) return;
        released = true;
        codec.release();
        surface.release();
        thread.quit();
    }

    private static final class Callback extends MediaCodec.Callback {
        private final Output output;

        Callback(Output output) { this.output = output; }

        @Override public void onInputBufferAvailable(MediaCodec c, int index) { }

        @Override public void onOutputBufferAvailable(MediaCodec c, int index, MediaCodec.BufferInfo info) {
            byte[] data;
            try {
                ByteBuffer buffer = c.getOutputBuffer(index);
                data = new byte[info.size];
                if (buffer != null) {
                    buffer.position(info.offset);
                    buffer.get(data);
                }
                c.releaseOutputBuffer(index, false);
            } catch (IllegalStateException e) {
                return; // released while this callback was waiting
            }
            if (data.length == 0) return;
            if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) output.onConfig(data);
            else output.onFrame(data, info.presentationTimeUs, (info.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0);
        }

        @Override public void onError(MediaCodec c, MediaCodec.CodecException e) {
            Log.e(TAG, "encoder failed", e);
            output.onFailed();
        }

        @Override public void onOutputFormatChanged(MediaCodec c, MediaFormat format) { }
    }
}
