package com.nullhub.nullcast.tv;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.util.Log;
import java.util.ArrayDeque;

/** Plays raw PCM with a small cushion, skipping ahead if it ever falls behind the picture. */
final class AudioPlayer {
    private static final int BUFFER_MS = 80;
    private static final int MAX_QUEUED_MS = 120;
    private static final int KEEP_MS = 30;

    private final ArrayDeque<byte[]> queue = new ArrayDeque<>();
    private final int bytesPerMs;
    private int queuedBytes;
    private boolean closed;

    AudioPlayer(int sampleRate, int channels) {
        if (sampleRate < 8000 || sampleRate > 96000 || channels < 1 || channels > 2) {
            throw new IllegalArgumentException("unsupported audio " + sampleRate + "/" + channels);
        }
        bytesPerMs = sampleRate * channels * 2 / 1000;
        Thread t = new Thread(() -> run(sampleRate, channels), "nullcast-audio");
        t.start();
    }

    void feed(byte[] pcm) {
        synchronized (queue) {
            queue.add(pcm);
            queuedBytes += pcm.length;
            if (queuedBytes > MAX_QUEUED_MS * bytesPerMs) {
                while (queuedBytes > KEEP_MS * bytesPerMs && queue.size() > 1) queuedBytes -= queue.poll().length;
            }
            queue.notifyAll();
        }
    }

    void release() {
        synchronized (queue) {
            closed = true;
            queue.notifyAll();
        }
    }

    private void run(int sampleRate, int channels) {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO);
        AudioTrack track = null;
        try {
            int mask = channels == 1 ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
            int min = AudioTrack.getMinBufferSize(sampleRate, mask, AudioFormat.ENCODING_PCM_16BIT);
            track = new AudioTrack(
                    new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build(),
                    new AudioFormat.Builder().setSampleRate(sampleRate).setChannelMask(mask)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build(),
                    Math.max(min, BUFFER_MS * bytesPerMs), AudioTrack.MODE_STREAM, AudioManager.AUDIO_SESSION_ID_GENERATE);
            track.play();
            while (true) {
                byte[] pcm;
                synchronized (queue) {
                    while (!closed && queue.isEmpty()) queue.wait();
                    if (closed) return;
                    pcm = queue.poll();
                    queuedBytes -= pcm.length;
                }
                if (track.write(pcm, 0, pcm.length) < 0) return;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            Log.w("NullCastAudio", "sound is off for this cast", e);
        } finally {
            if (track != null) track.release();
        }
    }
}
