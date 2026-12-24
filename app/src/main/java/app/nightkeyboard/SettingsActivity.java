package app.nightkeyboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

public class SettingsActivity extends Activity {
    private static final int REQ_IMAGE = 1, REQ_FONT = 2, REQ_VOICE = 3, REQ_MIC = 7;
    private static final int BG = 0xFF0B0B10, CARD = 0xFF13131A, BTN = 0xFF1B1B24, MUTED = 0xFF9A9AB0;
    private static final int LINE = 0xFF2A2A38, EDGE = 0xFF6A6A80, GOOD = 0xFF8FD6A5;
    private static final String RELEASES = "https://github.com/Blackout-78/Keyboard/releases";
    private static final String[] TABS = {"Theme", "Typing", "Privacy", "About"};
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private LinearLayout col;
    private LinearLayout tabBar;
    private int tab = 0;
    private int accent;
    private KeyboardView preview;
    private ScrollView sv;
    private TextView screenName;
    private TextView step1, step2;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Cfg.firstRun(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(20), dp(16), dp(20), dp(8));
        TextView h = text("Keyboard", 22, Color.WHITE);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(h, new LinearLayout.LayoutParams(0, WRAP, 1f));
        screenName = text("", 14, MUTED);
        bar.addView(screenName);
        root.addView(bar, new LinearLayout.LayoutParams(MATCH, WRAP));
        sv = new ScrollView(this);
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(12), 0, dp(12), dp(12));
        sv.addView(col, new ViewGroup.LayoutParams(MATCH, WRAP));
        root.addView(sv, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        TextView stamp = text("v" + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")", 11, MUTED);
        stamp.setBackground(shape(Color.TRANSPARENT, 6, LINE));
        stamp.setPadding(dp(8), dp(2), dp(8), dp(2));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(WRAP, WRAP);
        slp.setMargins(dp(12), dp(4), dp(12), dp(6));
        root.addView(stamp, slp);
        tabBar = new LinearLayout(this);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        tabBar.setBackgroundColor(0xFF0F0F15);
        tabBar.setPadding(dp(6), dp(8), dp(6), dp(8));
        for (int i = 0; i < TABS.length; i++) {
            final int idx = i;
            TextView t = new TextView(this);
            t.setText(TABS[i]);
            t.setTextSize(13);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setGravity(Gravity.CENTER);
            t.setMinHeight(dp(44));
            t.setOnClickListener(v -> selectTab(idx));
            tabBar.addView(t, new LinearLayout.LayoutParams(0, WRAP, 1f));
        }
        root.addView(tabBar, new LinearLayout.LayoutParams(MATCH, WRAP));
        setContentView(root);
        selectTab(getIntent().getIntExtra("tab", 0));
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private void selectTab(int i) {
        boolean moved = tab != i;
        tab = i;
        accent = Cfg.accent(this);
        preview = null;
        step1 = step2 = null;
        col.removeAllViews();
        screenName.setText(TABS[i]);
        if (moved) sv.scrollTo(0, 0);
        if (i == 0) buildTheme();
        else if (i == 1) buildTyping();
        else if (i == 2) buildPrivacy();
        else buildAbout();
        for (int k = 0; k < tabBar.getChildCount(); k++) {
            TextView t = (TextView) tabBar.getChildAt(k);
            t.setTextColor(k == i ? Color.WHITE : MUTED);
            t.setBackground(k == i ? shape(accent, 12, 0) : null);
        }
    }

    private void buildTheme() {
        preview = new KeyboardView(this);
        preview.setPreview(true);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(MATCH, WRAP);
        plp.topMargin = dp(8);
        col.addView(preview, plp);

        LinearLayout c = card("BACKGROUND");
        primary(c, "Use Skull theme", v -> {
            toast(Cfg.applySkull(this) ? "Skull theme applied" : "Could not apply");
            selectTab(tab);
        });
        pair(c, "Choose image", v -> pick("image/*", REQ_IMAGE), "Remove image", v -> {
            Cfg.bgFile(this).delete();
            refreshPreview();
            toast("Background removed");
        });
        segments(c, "Image fit", new String[]{"Stretch", "Crop", "Fit inside"}, Cfg.fit(this), 3, i -> {
            Cfg.p(this).edit().putInt("fit", i).apply();
            selectTab(tab);
        });
        final int[] tints = {0, 0xFF5C7CFA, 0xFF8B5CF6, 0xFFE5384D};
        int tintAt = 4;
        for (int i = 0; i < tints.length; i++) if (tints[i] == Cfg.tint(this)) tintAt = i;
        segments(c, "Tint", new String[]{"None", "Blue", "Violet", "Crimson", "Custom"}, tintAt, 5, i -> {
            if (i == 4) {
                pickColor("Image tint", "tint", 0xFF5C7CFA);
                return;
            }
            Cfg.p(this).edit().putInt("tint", tints[i]).apply();
            selectTab(tab);
        });
        slider(c, "Dim image", "dim", 255, Cfg.DEFAULT_DIM);

        c = card("KEYS");
        slider(c, "Letter keys solid", "letterAlpha", 255, Cfg.DEFAULT_KEY_ALPHA);
        slider(c, "Other keys solid", "otherAlpha", 255, Cfg.DEFAULT_KEY_ALPHA);
        rangeSlider(c, "Keyboard height", "heightPct", 60, 140, 100);
        rangeSlider(c, "Letter size", "textPct", 60, 140, 100);
        colorRow(c, "Key color", "keyColor", 0xFF000000);

        c = card("COLORS");
        colorRow(c, "Accent color", "accent", Cfg.DEFAULT_ACCENT);
        colorRow(c, "Text color", "textColor", 0xFFFFFFFF);
        colorRow(c, "Hint color", "hintColor", 0xFF9A9AB0);

        c = card("FONT");
        info(c, "Current font", Cfg.fontFile(this).exists() ? "Custom" : "Default", MUTED);
        button(c, "Use Typewriter font", v -> {
            toast(Cfg.applyTypewriterFont(this) ? "Typewriter font set" : "Could not apply");
            selectTab(tab);
        });
        pair(c, "Choose font", v -> pick("*/*", REQ_FONT), "Remove font", v -> {
            Cfg.fontFile(this).delete();
            toast("Font removed");
            selectTab(tab);
        });
    }

    private void buildTyping() {
        LinearLayout c = card("SET UP");
        step1 = step(c, "1. Enable keyboard", v -> startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        step2 = step(c, "2. Switch keyboard", v -> {
            InputMethodManager m = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (m != null) m.showInputMethodPicker();
        });
        refreshSteps();
        EditText test = new EditText(this);
        test.setHint("Type here to test");
        test.setHintTextColor(MUTED);
        test.setTextColor(Color.WHITE);
        test.setTextSize(14);
        test.setBackground(shape(Color.TRANSPARENT, 10, EDGE));
        test.setPadding(dp(12), dp(12), dp(12), dp(12));
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            GradientDrawable cur = new GradientDrawable();
            cur.setColor(Color.WHITE);
            cur.setSize(dp(2), dp(22));
            test.setTextCursorDrawable(cur);
        }
        c.addView(test, spaced());

        c = card("TYPING");
        toggle(c, "Slide Space to move cursor", "spaceSwipe", true);
        toggle(c, "Show hint symbols", "hints", true);
        toggle(c, "Vibrate on key press", "vibrate", true);
        toggle(c, "Show skull faces", "skullFaces", true);
        segments(c, "Text cursor", Cfg.CURSOR_NAMES, Cfg.cursorStyle(this), 3, i -> {
            Cfg.p(this).edit().putInt("cursorStyle", i).apply();
            selectTab(tab);
        });

        c = card("VOICE (OFFLINE)");
        File vm = Cfg.voiceFile(this);
        boolean mic = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED;
        label(c, "Audio stays on this phone", 14, Color.WHITE);
        info(c, "Microphone", mic ? "Allowed" : "Not allowed", mic ? GOOD : MUTED);
        if (!mic) primary(c, "Allow microphone", v -> requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, REQ_MIC));
        info(c, "Voice model", vm.exists() ? "Loaded (" + (vm.length() / 1048576) + " MB)" : "Not loaded", vm.exists() ? GOOD : MUTED);
        button(c, "Load voice model", v -> pick("*/*", REQ_VOICE));
        if (vm.exists()) button(c, "Remove voice model", v -> { vm.delete(); selectTab(tab); });
    }

    /** Shows "Done" on each setup step the phone has already completed. */
    private void refreshSteps() {
        if (step1 == null || step2 == null) return;
        boolean enabled = false;
        InputMethodManager m = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (m != null) {
            for (android.view.inputmethod.InputMethodInfo info : m.getEnabledInputMethodList()) {
                if (getPackageName().equals(info.getPackageName())) enabled = true;
            }
        }
        String now = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        step1.setText(enabled ? "\u2713 Done" : "");
        step2.setText(now != null && now.startsWith(getPackageName() + "/") ? "\u2713 Done" : "");
    }

    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has) refreshSteps();
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        super.onRequestPermissionsResult(req, perms, results);
        selectTab(tab);
    }

    private void buildPrivacy() {
        LinearLayout c = card("PRIVACY");
        fact(c, "No internet", "The app has no network permission.");
        fact(c, "No backups", "Cloud sync is off for this app.");
        fact(c, "Nothing typed is saved", "Never stored, logged or sent.");
        fact(c, "No clipboard history", "Copy and paste use Android's clipboard.");
        fact(c, "Only your look is saved", "Theme choices and image stay private. A voice model you load is kept too.");
    }

    private void buildAbout() {
        LinearLayout c = card("ABOUT");
        info(c, "Version", BuildConfig.VERSION_NAME + " (build " + BuildConfig.VERSION_CODE + ")", MUTED);
        info(c, "Works", "Offline", MUTED);
        info(c, "Installs from", "GitHub only", MUTED);
        primary(c, "Open GitHub Releases", v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES)));
            } catch (Exception e) {
                toast("No browser found");
            }
        });
        c = card("CREDITS");
        credit(c, "Typewriter font: Special Elite", "By Astigmatic, Apache License 2.0");
        credit(c, "Emoji data: Emojibase", "MIT, from Unicode CLDR (Unicode License)");
    }

    // ---- helpers ----

    private void refreshPreview() {
        if (preview != null) preview.reloadTheme();
    }

    private interface Choice { void pick(int i); }

    private GradientDrawable shape(int fill, int radius, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radius));
        if (stroke != 0) g.setStroke(dp(1), stroke);
        return g;
    }

    /** Lighter accent for the edge of filled controls. */
    private int edge() {
        if (accent == Cfg.DEFAULT_ACCENT) return 0xFF4A52A0;
        int r = Color.red(accent), g = Color.green(accent), b = Color.blue(accent);
        return Color.rgb(r + (255 - r) / 5, g + (255 - g) / 5, b + (255 - b) / 5);
    }

    private TextView text(String t, int sp, int color) {
        TextView tv = new TextView(this);
        tv.setText(t);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        return tv;
    }

    private LinearLayout.LayoutParams spaced() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.topMargin = dp(8);
        return lp;
    }

    private LinearLayout card(String title) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(shape(CARD, 14, 0));
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.topMargin = dp(10);
        col.addView(c, lp);
        TextView h = label(c, title, 12, Cfg.ink(accent));
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setLetterSpacing(0.12f);
        return c;
    }

    private TextView label(LinearLayout p, String t, int sp, int color) {
        TextView tv = text(t, sp, color);
        tv.setPadding(0, dp(4), 0, dp(4));
        p.addView(tv);
        return tv;
    }

    /** A name on the left and its value on the right. Returns the value. */
    private TextView info(LinearLayout p, String name, String value, int color) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, 0);
        row.addView(text(name, 14, Color.WHITE), new LinearLayout.LayoutParams(0, WRAP, 1f));
        TextView v = text(value, 13, color);
        row.addView(v);
        p.addView(row);
        return v;
    }

    private void fact(LinearLayout p, String title, String detail) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(8), 0, dp(4));
        row.addView(text("\u2713", 16, GOOD), new LinearLayout.LayoutParams(dp(28), WRAP));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        credit(words, title, detail);
        row.addView(words, new LinearLayout.LayoutParams(0, WRAP, 1f));
        p.addView(row);
    }

    private void credit(LinearLayout p, String title, String detail) {
        TextView t = text(title, 14, Color.WHITE);
        t.setPadding(0, dp(4), 0, 0);
        p.addView(t);
        p.addView(text(detail, 12, MUTED));
    }

    private Button plain(String t, int sp) {
        Button bt = new Button(this);
        bt.setText(t);
        bt.setTextSize(sp);
        bt.setAllCaps(false);
        bt.setTypeface(Typeface.DEFAULT_BOLD);
        bt.setTextColor(Color.WHITE);
        bt.setMinWidth(0);
        bt.setMinimumWidth(0);
        bt.setPadding(dp(4), 0, dp(4), 0);
        bt.setStateListAnimator(null);
        bt.setBackground(shape(BTN, 10, LINE));
        return bt;
    }

    private Button button(LinearLayout p, String t, View.OnClickListener l) {
        Button bt = plain(t, 14);
        bt.setOnClickListener(l);
        p.addView(bt, spaced());
        return bt;
    }

    private void primary(LinearLayout p, String t, View.OnClickListener l) {
        button(p, t, l).setBackground(shape(accent, 10, edge()));
    }

    private void pair(LinearLayout p, String a, View.OnClickListener la, String b, View.OnClickListener lb) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button left = plain(a, 14), right = plain(b, 14);
        left.setOnClickListener(la);
        right.setOnClickListener(lb);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, WRAP, 1f);
        llp.rightMargin = dp(8);
        row.addView(left, llp);
        row.addView(right, new LinearLayout.LayoutParams(0, WRAP, 1f));
        p.addView(row, spaced());
    }

    /** Every choice on screen at once, the current one filled. */
    private void segments(LinearLayout p, String title, String[] names, int sel, int cols, final Choice choice) {
        label(p, title, 14, Color.WHITE).setPadding(0, dp(10), 0, 0);
        LinearLayout row = null;
        for (int i = 0; i < names.length; i++) {
            if (i % cols == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                p.addView(row, spaced());
            }
            final int idx = i;
            Button bt = plain(names[i], cols > 3 ? 11 : 13);
            if (i == sel) bt.setBackground(shape(accent, 10, edge()));
            bt.setOnClickListener(v -> choice.pick(idx));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WRAP, 1f);
            if (i % cols != cols - 1) lp.rightMargin = dp(6);
            row.addView(bt, lp);
        }
    }

    /** A setup step. Returns the place where its "Done" mark goes. */
    private TextView step(LinearLayout p, String t, View.OnClickListener l) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(48));
        row.setPadding(dp(14), 0, dp(14), 0);
        row.setBackground(shape(BTN, 10, LINE));
        row.setOnClickListener(l);
        TextView name = text(t, 14, Color.WHITE);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(name, new LinearLayout.LayoutParams(0, WRAP, 1f));
        TextView done = text("", 13, GOOD);
        row.addView(done);
        p.addView(row, spaced());
        return done;
    }

    private void toggle(LinearLayout p, String t, final String key, boolean def) {
        Switch sw = new Switch(this);
        sw.setText(t);
        sw.setTextSize(14);
        sw.setTextColor(Color.WHITE);
        sw.setMinHeight(dp(48));
        sw.setChecked(Cfg.p(this).getBoolean(key, def));
        int[][] states = {{android.R.attr.state_checked}, {}};
        sw.setTrackTintList(new ColorStateList(states, new int[]{edge(), EDGE}));
        sw.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        sw.setOnCheckedChangeListener((bv, on) -> Cfg.p(this).edit().putBoolean(key, on).apply());
        p.addView(sw);
    }

    private void tintBar(SeekBar sb) {
        sb.setProgressTintList(ColorStateList.valueOf(Cfg.ink(accent)));
        sb.setProgressBackgroundTintList(ColorStateList.valueOf(EDGE));
        sb.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
    }

    private void slider(LinearLayout p, String title, final String key, final int max, int def) {
        final TextView val = info(p, title, percent(Cfg.p(this).getInt(key, def), max), MUTED);
        SeekBar sb = new SeekBar(this);
        sb.setMax(max);
        sb.setProgress(Cfg.p(this).getInt(key, def));
        tintBar(sb);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean user) {
                val.setText(percent(v, max));
                if (user) Cfg.p(SettingsActivity.this).edit().putInt(key, v).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) { refreshPreview(); }
        });
        p.addView(sb, spaced());
    }

    private static String percent(int v, int max) {
        return Math.round(v * 100f / max) + "%";
    }

    private void rangeSlider(LinearLayout p, String title, final String key, final int min, int max, int def) {
        final TextView val = info(p, title, Cfg.p(this).getInt(key, def) + "%", MUTED);
        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        sb.setProgress(Cfg.p(this).getInt(key, def) - min);
        tintBar(sb);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean user) {
                val.setText((v + min) + "%");
                if (user) Cfg.p(SettingsActivity.this).edit().putInt(key, v + min).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) { refreshPreview(); }
        });
        p.addView(sb, spaced());
    }

    private void colorRow(LinearLayout p, String title, final String key, final int def) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(14);
        t.setTextColor(Color.WHITE);
        row.addView(t, new LinearLayout.LayoutParams(0, WRAP, 1f));
        View sw = new View(this);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Cfg.p(this).getInt(key, def));
        g.setCornerRadius(dp(6));
        g.setStroke(dp(1), 0xFF5A5A70);
        sw.setBackground(g);
        row.addView(sw, new LinearLayout.LayoutParams(dp(44), dp(26)));
        row.setOnClickListener(v -> pickColor(title, key, def));
        p.addView(row);
    }

    /** Opens the color wheel. Changes apply to the keyboard live. */
    private void pickColor(String title, final String key, final int def) {
        int start = Cfg.p(this).getInt(key, def);
        if (start == 0) start = def;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));
        final ColorWheelView wheel = new ColorWheelView(this);
        wheel.setColor(start);
        wheel.setListener(c -> Cfg.p(this).edit().putInt(key, c).apply());
        box.addView(wheel, new LinearLayout.LayoutParams(MATCH, WRAP));
        TextView lb = new TextView(this);
        lb.setText("Brightness");
        lb.setTextColor(MUTED);
        lb.setTextSize(13);
        box.addView(lb);
        float[] hsv = new float[3];
        Color.colorToHSV(start, hsv);
        SeekBar sb = new SeekBar(this);
        sb.setMax(100);
        sb.setProgress((int) (hsv[2] * 100));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean user) {
                if (user) wheel.setValue(v / 100f);
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        box.addView(sb);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title)
                .setView(box)
                .setPositiveButton("Done", null)
                .setNeutralButton("Reset", (d, w) -> {
                    if (key.equals("tint")) Cfg.p(this).edit().putInt(key, 0).apply();
                    else Cfg.p(this).edit().remove(key).apply();
                })
                .setOnDismissListener(d -> selectTab(tab))
                .show();
    }

    private void pick(String mime, int req) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(mime);
        startActivityForResult(i, req);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        if (req == REQ_VOICE) {
            toast("Loading voice model\u2026");
            final Uri src = u;
            new Thread(new Runnable() {
                @Override public void run() {
                    final File f = Cfg.voiceFile(SettingsActivity.this);
                    boolean ok = false;
                    try (InputStream in = getContentResolver().openInputStream(src);
                         OutputStream out = new FileOutputStream(f)) {
                        byte[] buf = new byte[65536];
                        int n;
                        if (in != null) {
                            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                            ok = true;
                        }
                    } catch (Exception e) {
                        ok = false;
                    }
                    // whisper.cpp GGML_FILE_MAGIC 0x67676d6c, stored little-endian: 6c 6d 67 67
                    if (ok) {
                        byte[] hdr = new byte[4];
                        try (InputStream hin = new java.io.FileInputStream(f)) {
                            int got = 0, r;
                            while (got < 4 && (r = hin.read(hdr, got, 4 - got)) > 0) got += r;
                            ok = got == 4 && hdr[0] == 0x6c && hdr[1] == 0x6d
                                    && hdr[2] == 0x67 && hdr[3] == 0x67;
                        } catch (Exception e) {
                            ok = false;
                        }
                    }
                    final boolean good = ok && f.length() > 1000000;
                    if (!good) f.delete();
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            toast(good ? "Voice model loaded" : "Could not load that file");
                            selectTab(tab);
                        }
                    });
                }
            }).start();
            return;
        }
        if (req == REQ_IMAGE) {
            File f = Cfg.bgFile(this);
            if (!copy(u, f)) return;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            if (o.outWidth <= 0) {
                f.delete();
                toast("That file is not an image");
            } else {
                toast("Background set");
            }
            refreshPreview();
        } else if (req == REQ_FONT) {
            File f = Cfg.fontFile(this);
            if (!copy(u, f)) return;
            try {
                Typeface.createFromFile(f);
                toast("Font set");
            } catch (Exception e) {
                f.delete();
                toast("That file is not a usable font");
            }
            refreshPreview();
            selectTab(tab);
        }
    }

    private boolean copy(Uri u, File to) {
        try (InputStream in = getContentResolver().openInputStream(u);
             OutputStream out = new FileOutputStream(to)) {
            if (in == null) return false;
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return true;
        } catch (Exception e) {
            toast("Could not read that file");
            return false;
        }
    }

    private void toast(String s) {
        Toast t = Toast.makeText(this, s, Toast.LENGTH_SHORT);
        t.setGravity(Gravity.BOTTOM, 0, dp(80));
        t.show();
    }
}
