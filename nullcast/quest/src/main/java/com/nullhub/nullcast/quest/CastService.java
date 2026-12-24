package com.nullhub.nullcast.quest;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.MediaFormat;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import com.nullhub.nullcast.core.RejectedException;
import com.nullhub.nullcast.core.SenderLink;
import com.nullhub.nullcast.core.TvInfo;
import com.nullhub.nullcast.core.Wire;
import java.io.IOException;

/**
 * Captures the headset's view and sound and keeps them flowing to the TV, also while games run.
 * Capture is started once and survives reconnects, because each user approval is good for only one.
 */
public final class CastService extends Service {
    static final String HOST = "host", PORT = "port", CODE = "code", HEIGHT = "height", BITRATE = "bitrate",
            SOUND = "sound", RESULT = "result", DATA = "data";
    private static final String STOP = "stop";
    private static final String TAG = "NullCast";
    private static final String CHANNEL = "cast";
    private static final int NOTIFICATION = 1;
    private static final long RECONNECT_FOR_MS = 30_000;

    /** What the panel shows. Read and written on the main thread only. */
    static String status = "";
    static boolean running;
    static Runnable onStatus;

    private final Handler main = new Handler(Looper.getMainLooper());
    private HandlerThread workerThread;
    private Handler worker;
    private WifiManager.WifiLock wifiLock;
    private volatile boolean stopping;

    // Worker thread only.
    private MediaProjection projection;
    private VirtualDisplay display;
    private AudioCapture audio;
    private String host, code;
    private int port, height, targetBitrate;
    private boolean sound;
    private long lostAt;

    // Shared with the encoder and audio threads.
    private volatile SenderLink link;
    private volatile VideoEncoder encoder;
    private volatile byte[] codecConfig;

    static void stop(android.content.Context c) {
        if (running) c.startService(new Intent(c, CastService.class).setAction(STOP));
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || STOP.equals(intent.getAction())) {
            finish("Stopped");
            return START_NOT_STICKY;
        }
        if (running) return START_NOT_STICKY;
        running = true;
        startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        WifiManager wifi = getApplicationContext().getSystemService(WifiManager.class);
        wifiLock = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "nullcast");
        wifiLock.acquire();
        workerThread = new HandlerThread("nullcast-cast");
        workerThread.start();
        worker = new Handler(workerThread.getLooper());
        setStatus("Connecting…");
        worker.post(() -> begin(intent));
        return START_NOT_STICKY;
    }

    private void begin(Intent intent) {
        host = intent.getStringExtra(HOST);
        port = intent.getIntExtra(PORT, Wire.PORT);
        code = intent.getStringExtra(CODE);
        height = intent.getIntExtra(HEIGHT, 1080);
        targetBitrate = intent.getIntExtra(BITRATE, 25_000_000);
        sound = intent.getBooleanExtra(SOUND, true);
        Intent data = intent.getParcelableExtra(DATA);
        projection = data == null ? null : getSystemService(MediaProjectionManager.class)
                .getMediaProjection(intent.getIntExtra(RESULT, Activity.RESULT_CANCELED), data);
        if (projection == null) {
            finish("The headset did not allow casting");
            return;
        }
        projection.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() {
                finish("The headset ended the cast");
            }
        }, worker);
        connect();
    }

    private void connect() {
        if (stopping) return;
        final SenderLink[] self = new SenderLink[1];
        SenderLink l;
        try {
            l = self[0] = new SenderLink(host, port, Build.MODEL, code, targetBitrate, new SenderLink.Listener() {
                @Override public void onNeedKeyframe() {
                    VideoEncoder e = encoder;
                    if (e != null) e.requestKeyframe();
                }

                @Override public void onBitrate(int bitsPerSecond) {
                    Log.i(TAG, "bitrate " + bitsPerSecond);
                    VideoEncoder e = encoder;
                    if (e != null) e.setBitrate(bitsPerSecond);
                }

                @Override public void onLost() {
                    worker.post(() -> lost(self[0]));
                }
            });
        } catch (IOException e) {
            Log.w(TAG, "connect failed", e);
            boolean wrongCode = e instanceof RejectedException && ((RejectedException) e).reason != Wire.REJECT_BUSY;
            if (wrongCode || lostAt == 0) finish(explain(e));
            else retry();
            return;
        }
        l.start(); // now, so the TV keeps hearing from us even if starting the capture is slow
        if (encoder == null && !startCapture(l.tv)) {
            l.close();
            return;
        }
        VideoEncoder e = encoder;
        if (sound && audio != null) l.sendAudioConfig(AudioCapture.SAMPLE_RATE, AudioCapture.CHANNELS);
        // The encoder announces its config once. If it already has, this link still needs it. Publish
        // the link before looking, so none is missed; a duplicate only makes the TV reopen its decoder.
        link = l;
        byte[] config = codecConfig;
        if (config != null) l.sendVideoConfig(e.mime, e.width, e.height, config);
        e.setBitrate(targetBitrate);
        e.requestKeyframe();
        lostAt = 0;
        setStatus("Casting to " + l.tv.name + " · " + e.height + "p "
                + (e.mime.equals(MediaFormat.MIMETYPE_VIDEO_HEVC) ? "HEVC" : "H.264")
                + (sound && audio == null ? " · no sound" : ""));
    }

    private void lost(SenderLink which) {
        if (stopping || link != which) return;
        link = null;
        lostAt = System.nanoTime();
        setStatus("Connection lost, reconnecting…");
        connect();
    }

    private void retry() {
        if ((System.nanoTime() - lostAt) / 1_000_000 > RECONNECT_FOR_MS) finish("Lost the connection to the TV");
        else worker.postDelayed(this::connect, 1000);
    }

    static String explain(IOException e) {
        if (e instanceof RejectedException) {
            switch (((RejectedException) e).reason) {
                case Wire.REJECT_CODE: return "Wrong code. Check the four digits on the TV.";
                case Wire.REJECT_BUSY: return "That TV is already showing another headset.";
                default: return "The TV app is a different version. Update both apps.";
            }
        }
        return "Could not reach the TV. Is NullCast open on it, on the same Wi-Fi?";
    }

    private boolean startCapture(TvInfo tv) {
        VideoEncoder.Output output = new VideoEncoder.Output() {
            @Override public void onConfig(byte[] config) {
                codecConfig = config;
                SenderLink l = link;
                VideoEncoder e = encoder;
                if (l != null && e != null) l.sendVideoConfig(e.mime, e.width, e.height, config);
            }

            @Override public void onFrame(byte[] data, long ptsUs, boolean key) {
                SenderLink l = link;
                if (l != null) l.sendVideo(data, ptsUs, key);
            }

            @Override public void onFailed() {
                finish("The headset's video encoder stopped");
            }
        };
        VideoEncoder e = openEncoder(tv, output);
        if (e == null) {
            finish("The headset could not start its video encoder");
            return false;
        }
        encoder = e;
        try {
            display = projection.createVirtualDisplay("NullCast", e.width, e.height, 320,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, e.surface, null, worker);
        } catch (RuntimeException ex) {
            Log.e(TAG, "capture failed", ex);
            finish("The headset did not allow casting");
            return false;
        }
        if (sound && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            try {
                audio = new AudioCapture(projection, pcm -> {
                    SenderLink l = link;
                    if (l != null) l.sendAudio(pcm);
                });
            } catch (RuntimeException ex) {
                Log.w(TAG, "casting without sound", ex);
            }
        }
        return true;
    }

    /** Best picture first: HEVC looks better at the same bitrate; H.264 works everywhere. */
    private VideoEncoder openEncoder(TvInfo tv, VideoEncoder.Output output) {
        for (int h : new int[] {1440, 1080, 720}) {
            if (h > height) continue;
            if (h <= tv.maxHevcHeight) {
                try {
                    return new VideoEncoder(MediaFormat.MIMETYPE_VIDEO_HEVC, h, targetBitrate, output);
                } catch (IOException e) {
                    Log.w(TAG, "trying the next option", e);
                }
            }
            if (h <= tv.maxAvcHeight) {
                try {
                    return new VideoEncoder(MediaFormat.MIMETYPE_VIDEO_AVC, h, targetBitrate, output);
                } catch (IOException e) {
                    Log.w(TAG, "trying the next option", e);
                }
            }
        }
        return null;
    }

    /** Ends the cast from any thread. The first reason given is the one shown. */
    private void finish(String reason) {
        main.post(() -> {
            if (stopping) return;
            stopping = true;
            setStatus(reason);
            Handler w = worker;
            if (w == null) {
                stopSelf();
                return;
            }
            w.removeCallbacksAndMessages(null);
            w.post(() -> {
                SenderLink l = link;
                link = null;
                if (l != null) l.close();
                if (audio != null) audio.stop();
                if (display != null) display.release();
                if (encoder != null) encoder.release();
                if (projection != null) projection.stop();
                main.post(this::stopSelf);
                w.getLooper().quit();
            });
        });
    }

    @Override public void onDestroy() {
        if (!stopping) finish("Stopped");
        if (wifiLock != null && wifiLock.isHeld()) wifiLock.release();
        running = false;
        if (onStatus != null) onStatus.run();
        super.onDestroy();
    }

    private void setStatus(String s) {
        Log.i(TAG, s);
        main.post(() -> {
            status = s;
            if (onStatus != null) onStatus.run();
        });
    }

    private Notification notification() {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, "Casting", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, CastService.class).setAction(STOP),
                PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.icon)
                .setContentTitle("Casting to your TV")
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Stop", stop).build())
                .build();
    }
}
