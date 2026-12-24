package com.nullhub.nullcast.quest;

import android.annotation.SuppressLint;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.projection.MediaProjection;
import android.util.Log;
import java.util.Arrays;

/** Copies what the headset is playing (not the microphone) in 10 ms pieces. */
final class AudioCapture {
    static final int SAMPLE_RATE = 48000, CHANNELS = 2;
    private static final int CHUNK = SAMPLE_RATE / 100 * CHANNELS * 2;

    interface Output { void onAudio(byte[] pcm); }

    private final AudioRecord record;
    private volatile boolean stopped;

    @SuppressLint("MissingPermission") // the caller checks; without it build() throws and we cast silently
    AudioCapture(MediaProjection projection, Output output) {
        AudioPlaybackCaptureConfiguration config = new AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN) // many games never label their sound
                .build();
        AudioFormat format = new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE).setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build();
        int min = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        record = new AudioRecord.Builder().setAudioFormat(format).setBufferSizeInBytes(Math.max(min, CHUNK * 4))
                .setAudioPlaybackCaptureConfig(config).build();
        record.startRecording();
        new Thread(() -> run(output), "nullcast-audio").start();
    }

    private void run(Output output) {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO);
        byte[] buf = new byte[CHUNK];
        try {
            while (!stopped) {
                int n = record.read(buf, 0, CHUNK);
                if (n < 0) {
                    Log.w("NullCastAudio", "capture ended: " + n);
                    break;
                }
                if (n > 0) output.onAudio(Arrays.copyOf(buf, n));
            }
        } finally {
            record.release();
        }
    }

    void stop() {
        stopped = true;
    }
}
