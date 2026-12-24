package com.nullhub.nullcast.tv;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.MediaFormat;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.nullhub.nullcast.core.Discovery;
import com.nullhub.nullcast.core.ReceiverServer;
import com.nullhub.nullcast.core.TvInfo;
import com.nullhub.nullcast.core.Wire;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.Locale;
import java.util.UUID;

/** The whole TV app: a waiting screen with the code, and the video on top of nothing else. */
public final class MainActivity extends Activity implements SurfaceHolder.Callback {
    private static final String TAG = "NullCastTv";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private FrameLayout root;
    private SurfaceView surfaceView;
    private View waiting;
    private TextView address, stats;
    private String id, code, name;
    private ReceiverServer server;
    private Discovery.Responder responder;
    private WifiManager.MulticastLock multicastLock;
    private WifiManager.WifiLock wifiLock;
    private volatile Player player;
    private boolean showStats;
    private int videoWidth = 16, videoHeight = 9;

    /** Everything belonging to one run of the server; replaced whenever the surface is. */
    private final class Player implements ReceiverServer.Listener {
        final VideoPlayer video;
        private AudioPlayer audio; // session thread only, except after the server is closed

        Player(android.view.Surface surface) {
            video = new VideoPlayer(surface, () -> {
                ReceiverServer s = server;
                if (s != null) s.requestKeyframe();
            });
        }

        @Override public void onConnected(String headset) {
            Log.i(TAG, "cast started");
            ui.post(() -> { if (player == this) showCasting(true); });
        }

        @Override public void onVideoConfig(String mime, int width, int height, byte[] csd) {
            if (width < 16 || height < 16 || width > 4096 || height > 4096) return;
            video.configure(mime, width, height, csd);
            ui.post(() -> {
                videoWidth = width;
                videoHeight = height;
                layoutVideo();
            });
        }

        @Override public void onVideo(byte[] data, long ptsUs, boolean key) {
            video.feed(data, ptsUs, key);
        }

        @Override public void onAudioConfig(int sampleRate, int channels) {
            stopAudio();
            audio = new AudioPlayer(sampleRate, channels);
        }

        @Override public void onAudio(byte[] pcm) {
            if (audio != null) audio.feed(pcm);
        }

        @Override public void onDisconnected() {
            Log.i(TAG, "cast ended, frames shown: " + video.rendered);
            stopAudio();
            ui.post(() -> { if (player == this) showCasting(false); });
        }

        private void stopAudio() {
            if (audio != null) audio.release();
            audio = null;
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        SharedPreferences prefs = getSharedPreferences("nullcast", MODE_PRIVATE);
        id = prefs.getString("id", null);
        code = prefs.getString("code", null);
        if (id == null || code == null) {
            id = UUID.randomUUID().toString();
            code = String.format(Locale.ROOT, "%04d", new SecureRandom().nextInt(10000));
            prefs.edit().putString("id", id).putString("code", code).apply();
        }
        name = Settings.Global.getString(getContentResolver(), "device_name");
        if (name == null || name.trim().isEmpty()) name = Build.MODEL;

        WifiManager wifi = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wifi != null) {
            multicastLock = wifi.createMulticastLock("nullcast");
            wifiLock = wifi.createWifiLock(Build.VERSION.SDK_INT >= 29
                    ? WifiManager.WIFI_MODE_FULL_LOW_LATENCY : WifiManager.WIFI_MODE_FULL_HIGH_PERF, "nullcast");
        }

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        surfaceView = new SurfaceView(this);
        surfaceView.getHolder().addCallback(this);
        root.addView(surfaceView, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        waiting = buildWaitingScreen();
        root.addView(waiting, new FrameLayout.LayoutParams(-1, -1));
        stats = text("", 14, Color.WHITE);
        stats.setBackgroundColor(0xB0000000);
        stats.setPadding(dp(12), dp(6), dp(12), dp(6));
        stats.setVisibility(View.GONE);
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        sp.setMargins(dp(32), dp(24), 0, 0);
        root.addView(stats, sp);
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) ui.post(this::layoutVideo);
        });
        setContentView(root);
        root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private View buildWaitingScreen() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(0xFF10131C);
        box.addView(text("Ready to cast", 34, Color.WHITE));
        TextView who = text(name, 20, 0xFF5CE1C6);
        who.setPadding(0, dp(4), 0, dp(20));
        box.addView(who);
        TextView digits = text(code, 76, Color.WHITE);
        digits.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        digits.setLetterSpacing(0.2f);
        box.addView(digits);
        TextView how = text("On your Quest, open NullCast, pick this TV and enter the code.", 18, 0xFFC4C9D6);
        how.setPadding(0, dp(16), 0, dp(8));
        box.addView(how);
        address = text("", 15, 0xFF8D94A6);
        box.addView(address);
        return box;
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    // The server runs exactly while there is a surface to draw on.

    @Override public void surfaceCreated(SurfaceHolder holder) {
        if (multicastLock != null) multicastLock.acquire();
        if (wifiLock != null) wifiLock.acquire();
        player = new Player(holder.getSurface());
        start();
        ui.post(tick);
    }

    private void start() {
        try {
            if (server == null) {
                TvInfo info = new TvInfo(id, name,
                        // Every Fire TV plays 720p H.264, whatever its codec list claims.
                        Math.max(720, VideoPlayer.maxHeight(MediaFormat.MIMETYPE_VIDEO_AVC)),
                        VideoPlayer.maxHeight(MediaFormat.MIMETYPE_VIDEO_HEVC));
                Log.i(TAG, "decoders: avc " + info.maxAvcHeight + " hevc " + info.maxHevcHeight);
                server = new ReceiverServer(Wire.PORT, info, code, player);
            }
            if (responder == null) responder = new Discovery.Responder(id, name, Wire.PORT, Wire.DISCOVERY_PORT);
        } catch (IOException e) {
            Log.w(TAG, "could not listen, will retry", e);
        }
    }

    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) { }

    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        ui.removeCallbacks(tick);
        if (responder != null) responder.close();
        responder = null;
        ReceiverServer s = server;
        server = null;
        if (s != null) s.close();
        Player p = player;
        player = null;
        if (p != null) p.video.release();
        showCasting(false);
        if (multicastLock != null && multicastLock.isHeld()) multicastLock.release();
        if (wifiLock != null && wifiLock.isHeld()) wifiLock.release();
    }

    private void showCasting(boolean casting) {
        waiting.setVisibility(casting ? View.GONE : View.VISIBLE);
        if (!casting) stats.setVisibility(View.GONE);
        else if (showStats) stats.setVisibility(View.VISIBLE);
    }

    private void layoutVideo() {
        int w = root.getWidth(), h = root.getHeight();
        if (w == 0 || h == 0) return;
        float scale = Math.min(w / (float) videoWidth, h / (float) videoHeight);
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) surfaceView.getLayoutParams();
        int nw = Math.round(videoWidth * scale), nh = Math.round(videoHeight * scale);
        if (p.width == nw && p.height == nh) return;
        p.width = nw;
        p.height = nh;
        surfaceView.setLayoutParams(p);
    }

    private final Runnable tick = new Runnable() {
        private int lastFrames;
        private long lastBytes, lastTime;

        @Override public void run() {
            Player p = player;
            if (p == null) return;
            start(); // no-op unless the port was busy earlier
            String ip = localIp();
            address.setText(server == null ? "Starting…"
                    : ip == null ? "Not connected to a network" : "Address: " + ip);
            long now = System.nanoTime();
            int frames = p.video.rendered;
            long bytes = p.video.bytes;
            if (lastTime != 0 && frames >= lastFrames) {
                double s = (now - lastTime) / 1e9;
                stats.setText(String.format(Locale.US, "%s   %.0f fps   %.1f Mbps   %d dropped",
                        p.video.description, (frames - lastFrames) / s, (bytes - lastBytes) * 8 / 1e6 / s, p.video.dropped));
            }
            if (p.video.failed && waiting.getVisibility() != View.VISIBLE) stats.setVisibility(View.VISIBLE);
            lastFrames = frames;
            lastBytes = bytes;
            lastTime = now;
            ui.postDelayed(this, 1000);
        }
    };

    @Override public boolean onKeyDown(int key, KeyEvent event) {
        if (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER) {
            showStats = !showStats;
            boolean casting = waiting.getVisibility() != View.VISIBLE;
            stats.setVisibility(showStats && casting ? View.VISIBLE : View.GONE);
            return true;
        }
        return super.onKeyDown(key, event);
    }

    private static String localIp() {
        try {
            for (NetworkInterface nic : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nic.isUp() || nic.isLoopback()) continue;
                for (InetAddress a : Collections.list(nic.getInetAddresses())) {
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) return a.getHostAddress();
                }
            }
        } catch (IOException e) {
            Log.w(TAG, "no address", e);
        }
        return null;
    }
}
