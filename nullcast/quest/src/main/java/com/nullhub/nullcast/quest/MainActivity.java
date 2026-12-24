package com.nullhub.nullcast.quest;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import com.nullhub.nullcast.core.Discovery;
import com.nullhub.nullcast.core.SenderLink;
import com.nullhub.nullcast.core.TvInfo;
import com.nullhub.nullcast.core.Wire;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The headset panel: pick a TV, type its code once, cast. */
public final class MainActivity extends Activity {
    private static final int ASK_PERMISSIONS = 1, ASK_CAPTURE = 2;
    private static final String[] LABELS = {
            "Smooth: 720p, 10 Mbps", "High: 1080p, 25 Mbps", "Max: 1440p, 40 Mbps (4K Fire TV, 5 GHz Wi-Fi)"};
    private static final int[] HEIGHTS = {720, 1080, 1440};
    private static final int[] BITRATES = {10_000_000, 25_000_000, 40_000_000};

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    private LinearLayout tvList;
    private EditText addressField, codeField;
    private int qualityIndex;
    private CheckBox sound;
    private Button castButton, searchButton;
    private TextView status;
    private List<Discovery.Found> found = new ArrayList<>();
    private Discovery.Found chosen;
    private boolean searching, checking;
    private String castHost, castCode;
    private int castPort;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("nullcast", MODE_PRIVATE);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(28), dp(24), dp(28), dp(24));

        box.addView(label("Cast to your TV", 28, Color.WHITE));
        status = label("", 16, 0xFF5CE1C6);
        status.setMinLines(2);
        box.addView(status);

        castButton = new Button(this);
        castButton.setOnClickListener(v -> {
            if (CastService.running) CastService.stop(this);
            else checkCode();
        });

        tvList = new LinearLayout(this);
        tvList.setOrientation(LinearLayout.VERTICAL);
        box.addView(tvList);
        searchButton = new Button(this);
        searchButton.setText("Search again");
        searchButton.setOnClickListener(v -> search());
        box.addView(searchButton, new LinearLayout.LayoutParams(-2, -2));

        addressField = field("TV address, only if it is not listed", 40,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        addressField.setText(prefs.getString("address", ""));
        box.addView(addressField);
        codeField = field("Code on the TV", 4, InputType.TYPE_CLASS_NUMBER);
        box.addView(codeField);

        qualityIndex = Math.max(0, Math.min(LABELS.length - 1, prefs.getInt("quality", 1)));
        RadioGroup quality = new RadioGroup(this);
        for (int i = 0; i < LABELS.length; i++) {
            RadioButton b = new RadioButton(this);
            int index = i;
            b.setId(View.generateViewId()); // the group needs ids to keep one choice
            b.setText(LABELS[i]);
            b.setTextSize(16);
            b.setTextColor(Color.WHITE);
            b.setOnCheckedChangeListener((v, on) -> { if (on) qualityIndex = index; });
            quality.addView(b);
            if (i == qualityIndex) quality.check(b.getId());
        }
        box.addView(quality);
        sound = new CheckBox(this);
        sound.setText("Send game sound");
        sound.setTextSize(16);
        sound.setTextColor(Color.WHITE);
        sound.setChecked(prefs.getBoolean("sound", true));
        box.addView(sound);
        box.addView(castButton);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(box);
        setContentView(scroll);
        box.setFocusableInTouchMode(true); // do not open the keyboard at launch
        box.requestFocus();
        search();
    }

    @Override protected void onStart() {
        super.onStart();
        CastService.onStatus = this::refresh;
        refresh();
    }

    @Override protected void onStop() {
        CastService.onStatus = null;
        super.onStop();
    }

    @Override protected void onDestroy() {
        net.shutdownNow();
        super.onDestroy();
    }

    private void refresh() {
        castButton.setText(CastService.running ? "Stop casting" : checking ? "Checking…" : "Start casting");
        castButton.setEnabled(CastService.running || !checking);
        status.setText(CastService.status);
    }

    private void say(String message) {
        CastService.status = message;
        refresh();
    }

    private void search() {
        if (searching) return;
        searching = true;
        searchButton.setEnabled(false);
        showTvs();
        net.execute(() -> {
            List<Discovery.Found> result = new ArrayList<>();
            try {
                result = Discovery.search(2500);
            } catch (IOException e) {
                Log.w("NullCast", "search failed", e);
            }
            List<Discovery.Found> tvs = result;
            ui.post(() -> {
                searching = false;
                searchButton.setEnabled(true);
                found = tvs;
                Discovery.Found keep = null;
                for (Discovery.Found f : found) {
                    if (chosen != null ? f.id.equals(chosen.id) : f.id.equals(prefs.getString("last", ""))) keep = f;
                }
                if (keep == null && found.size() == 1) keep = found.get(0);
                choose(keep);
            });
        });
    }

    private void showTvs() {
        tvList.removeAllViews();
        if (found.isEmpty()) {
            tvList.addView(label(searching ? "Looking for TVs…"
                    : "No TVs found. Open NullCast TV on your Fire TV, on the same Wi-Fi.", 16, 0xFFC4C9D6));
            return;
        }
        for (Discovery.Found f : found) {
            RadioButton b = new RadioButton(this);
            b.setText(f.name + "  (" + f.host + ")");
            b.setTextSize(20);
            b.setTextColor(Color.WHITE);
            b.setPadding(dp(8), dp(12), dp(8), dp(12));
            b.setChecked(f == chosen);
            b.setOnClickListener(v -> {
                addressField.setText("");
                choose(f);
            });
            tvList.addView(b);
        }
    }

    private void choose(Discovery.Found f) {
        chosen = f;
        boolean typed = addressField.length() > 0; // a typed address wins over the list
        String id = typed ? prefs.getString("last", "") : f != null ? f.id : null;
        if (id != null && codeField.length() == 0 || !typed && f != null) {
            codeField.setText(prefs.getString("code-" + id, ""));
        }
        showTvs();
    }

    /** Confirms the TV and code before asking for capture, so a typo does not waste the approval. */
    private void checkCode() {
        String typed = addressField.getText().toString().trim();
        if (typed.isEmpty() && chosen == null) {
            say("Pick a TV first.");
            return;
        }
        String code = codeField.getText().toString().trim();
        if (code.length() != 4) {
            say("Enter the four-digit code shown on the TV.");
            return;
        }
        castHost = typed.isEmpty() ? chosen.host : typed;
        castPort = typed.isEmpty() ? chosen.port : Wire.PORT;
        castCode = code;
        checking = true;
        say("Checking the code…");
        net.execute(() -> {
            try {
                TvInfo tv = SenderLink.check(castHost, castPort, Build.MODEL, castCode);
                ui.post(() -> {
                    checking = false;
                    prefs.edit().putString("code-" + tv.id, castCode).putString("last", tv.id)
                            .putString("address", typed)
                            .putInt("quality", qualityIndex)
                            .putBoolean("sound", sound.isChecked()).apply();
                    say("Allow casting when the headset asks.");
                    askPermissions();
                });
            } catch (IOException e) {
                ui.post(() -> {
                    checking = false;
                    say(CastService.explain(e));
                });
            }
        });
    }

    private void askPermissions() {
        List<String> need = new ArrayList<>();
        if (sound.isChecked()) need.add(Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 33) need.add(Manifest.permission.POST_NOTIFICATIONS);
        need.removeIf(p -> checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED);
        if (need.isEmpty()) askCapture();
        else requestPermissions(need.toArray(new String[0]), ASK_PERMISSIONS);
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        if (request == ASK_PERMISSIONS) askCapture(); // refusing only costs sound or the notification
    }

    private void askCapture() {
        startActivityForResult(getSystemService(MediaProjectionManager.class).createScreenCaptureIntent(), ASK_CAPTURE);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (request != ASK_CAPTURE) return;
        if (result != RESULT_OK || data == null) {
            say("Casting needs your permission to share the view.");
            return;
        }
        int q = qualityIndex;
        startForegroundService(new Intent(this, CastService.class)
                .putExtra(CastService.HOST, castHost).putExtra(CastService.PORT, castPort)
                .putExtra(CastService.CODE, castCode)
                .putExtra(CastService.HEIGHT, HEIGHTS[q]).putExtra(CastService.BITRATE, BITRATES[q])
                .putExtra(CastService.SOUND, sound.isChecked())
                .putExtra(CastService.RESULT, result).putExtra(CastService.DATA, data));
    }

    private TextView label(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setPadding(0, dp(6), 0, dp(6));
        t.setGravity(Gravity.START);
        return t;
    }

    private EditText field(String hint, int max, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(type);
        e.setFilters(new InputFilter[] {new InputFilter.LengthFilter(max)});
        e.setTextColor(Color.WHITE);
        e.setHintTextColor(0xFF8D94A6);
        return e;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
