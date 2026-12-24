package app.nightkeyboard;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.SparseArray;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Draws the whole keyboard (toolbar + keys) on one canvas. No external libraries. */
public class KeyboardView extends View {
    public interface Listener {
        void onText(String s);
        void onKey(int code);
        void onAction(int toolbarId);
        void onCursor(int direction);
        void onDeleteDown();
        void onDeleteUp(boolean cancelled);
    }

    static final int DEL = -2, SHIFT = -1, SYM = -3, ENTER = -4, SPACE = -5, ABC = -6, EMOJI = -7, NONE = -9;
    static final int T_INC_L = 1, T_SELECT = 2, T_COPY = 3, T_PASTE = 4, T_CUT = 5, T_UNDO = 6, T_SETTINGS = 7, T_INC_R = 8, T_REDO = 9, T_MIC = 10;

    private static final class Key {
        final String label;
        final String hint;
        final float w;
        final int code;
        final RectF r = new RectF();

        Key(String label, String hint, float w, int code) {
            this.label = label;
            this.hint = hint;
            this.w = w;
            this.code = code;
        }
    }

    private static final int[] TOOLS = {T_INC_L, T_SELECT, T_COPY, T_PASTE, T_CUT, T_UNDO, T_MIC, T_SETTINGS, T_INC_R};

    private Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final float dp;
    private final Paint pFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pHint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pStamp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pBmp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private int fit;
    private int heightPct = 100;
    private int textPct = 100;
    private boolean spaceSwipe = true;
    private int accent = Cfg.DEFAULT_ACCENT;
    private boolean previewMode;
    private int textColor = 0xFFFFFFFF;
    private int hintColor = 0xFF9A9AB0;
    private int spaceId = -1;
    private float spaceAnchorX;
    private boolean spaceDragged;

    private final List<List<Key>> rows = new ArrayList<>();
    private final RectF[] toolRects = new RectF[TOOLS.length];
    private final SparseArray<Key> pressedKeys = new SparseArray<>();
    private final SparseArray<Integer> pressedTools = new SparseArray<>();

    private boolean symbols;
    private boolean faces; // text faces panel
    private static final String[][] FACES = {{":)", ":D", "XD", "B)", ":P"}, {";)", ":(", ":'(", ":O", ":/"}, {">:(", "<3", "^_^", "T_T", "=)"}};
    private int shift; // 0 off, 1 once, 2 caps lock
    private long lastShiftTap;
    private boolean incognito = true;

    private final EmojiPanel emoji = new EmojiPanel(getContext(), getResources().getDisplayMetrics().density, new EmojiPanel.Out() {
        @Override public void insert(String s) { if (listener != null) listener.onText(s); }
        @Override public void del() { if (listener != null) listener.onKey(DEL); }
        @Override public void redraw() { invalidate(); }
    });

    private static final int V_IDLE = 0, V_LISTEN = 1, V_REVIEW = 2, V_WORK = 3, V_MSG = 4;
    private int voice = V_IDLE;
    private String voiceText = "";
    private boolean msgOpensSettings;
    private int voiceGen;
    private final RectF vInsert = new RectF(), vDiscard = new RectF();
    private final TextPaint pVoice = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    /** Stops the mic and wipes all voice state. Called whenever the keyboard opens or closes. */
    public void clearVoice() {
        emoji.close();
        if (voice == V_LISTEN) Voice.cancel();
        voice = V_IDLE;
        voiceText = "";
        voiceGen++;
        invalidate();
    }

    private void showMsg(String m, boolean opensSettings) {
        voice = V_MSG;
        voiceText = m;
        msgOpensSettings = opensSettings;
        invalidate();
    }

    private void startListening() {
        Context ctx = getContext();
        if (!Voice.available()) { showMsg("Voice engine is missing from this build", false); return; }
        if (ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            showMsg("Tap here, then Typing: Allow microphone", true);
            return;
        }
        if (!Cfg.voiceFile(ctx).exists()) {
            showMsg("Tap here, then Typing: Load voice model", true);
            return;
        }
        if (!Voice.start()) { showMsg("Could not open the microphone", false); return; }
        Voice.preload(Cfg.voiceFile(ctx).getAbsolutePath());
        voice = V_LISTEN;
        voiceText = "";
        invalidate();
    }

    private void stopListening() {
        final float[] audio = Voice.stop();
        voice = V_WORK;
        invalidate();
        final int gen = ++voiceGen;
        final String model = Cfg.voiceFile(getContext()).getAbsolutePath();
        new Thread(new Runnable() {
            @Override public void run() {
                final String text = Voice.transcribe(model, audio);
                handler.post(new Runnable() {
                    @Override public void run() {
                        if (gen != voiceGen || voice != V_WORK) return;
                        if (text == null) showMsg("Could not run the voice model", false);
                        else if (text.isEmpty()) showMsg("Did not catch that", false);
                        else { voice = V_REVIEW; voiceText = text; invalidate(); }
                    }
                });
            }
        }).start();
    }

    private void insertVoice() {
        String t = voiceText;
        clearVoice();
        if (listener != null && !t.isEmpty()) listener.onText(t);
    }

    private void drawVoiceStrip(Canvas c, int w) {
        RectF p = new RectF(dp * 3, dp * 3, w - dp * 3, toolbarH() - dp * 3);
        pFill.setColor(keyColor);
        pFill.setAlpha(otherAlpha);
        c.drawRoundRect(p, dp * 8, dp * 8, pFill);
        pLine.setColor(accent);
        pLine.setAlpha(255);
        c.drawRoundRect(p, dp * 8, dp * 8, pLine);
        pVoice.setTypeface(pText.getTypeface());
        pVoice.setColor(textColor);
        pVoice.setTextSize(dp * 15);
        pVoice.setTextAlign(Paint.Align.LEFT);
        float base = p.centerY() + dp * 5;
        if (voice == V_REVIEW) {
            float bs = p.height() - dp * 10;
            vDiscard.set(p.right - dp * 5 - bs, p.top + dp * 5, p.right - dp * 5, p.top + dp * 5 + bs);
            vInsert.set(vDiscard.left - dp * 6 - bs, vDiscard.top, vDiscard.left - dp * 6, vDiscard.bottom);
            pFill.setColor(accent);
            pFill.setAlpha(255);
            c.drawRoundRect(vInsert, dp * 8, dp * 8, pFill);
            pLine.setColor(textColor);
            float cx = vInsert.centerX(), cy = vInsert.centerY(), s = bs * 0.22f;
            c.drawLine(cx - s, cy, cx - s * 0.3f, cy + s * 0.8f, pLine);
            c.drawLine(cx - s * 0.3f, cy + s * 0.8f, cx + s, cy - s * 0.7f, pLine);
            pLine.setColor(hintColor);
            c.drawRoundRect(vDiscard, dp * 8, dp * 8, pLine);
            cx = vDiscard.centerX();
            cy = vDiscard.centerY();
            c.drawLine(cx - s, cy - s, cx + s, cy + s, pLine);
            c.drawLine(cx - s, cy + s, cx + s, cy - s, pLine);
            float room = vInsert.left - p.left - dp * 20;
            CharSequence t = android.text.TextUtils.ellipsize(voiceText, pVoice, room, android.text.TextUtils.TruncateAt.START);
            c.drawText(t, 0, t.length(), p.left + dp * 12, base, pVoice);
            return;
        }
        String msg;
        if (voice == V_LISTEN) {
            msg = "Listening\u2026 tap here to stop";
            pFill.setColor(accent);
            pFill.setAlpha(255);
            c.drawCircle(p.left + dp * 18, p.centerY(), dp * 6, pFill);
        } else if (voice == V_WORK) {
            msg = "Transcribing\u2026";
        } else {
            msg = voiceText;
        }
        float x = voice == V_LISTEN ? p.left + dp * 34 : p.left + dp * 12;
        CharSequence t = android.text.TextUtils.ellipsize(msg, pVoice, p.right - x - dp * 8, android.text.TextUtils.TruncateAt.END);
        c.drawText(t, 0, t.length(), x, base, pVoice);
    }

    private void voiceTouch(float x, float y) {
        if (voice == V_LISTEN) {
            stopListening();
        } else if (voice == V_REVIEW) {
            if (vInsert.contains(x, y)) insertVoice();
            else if (vDiscard.contains(x, y)) clearVoice();
        } else if (voice == V_MSG) {
            boolean open = msgOpensSettings;
            clearVoice();
            if (open) {
                Intent i = new Intent(getContext(), SettingsActivity.class);
                i.putExtra("tab", 1);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                getContext().startActivity(i);
            }
        }
    }

    private void sendText(String s) {
        if (emoji.active && emoji.searching) {
            emoji.type(s);
            invalidate();
            return;
        }
        if (voice == V_REVIEW) {
            voiceText += s;
            invalidate();
        } else if (listener != null) {
            listener.onText(s);
        }
    }

    private void sendKey(int code) {
        if (emoji.active && emoji.searching) {
            if (code == DEL) emoji.backspace();
            invalidate();
            return;
        }
        if (voice == V_REVIEW) {
            if (code == DEL) {
                if (!voiceText.isEmpty()) voiceText = voiceText.substring(0, voiceText.offsetByCodePoints(voiceText.length(), -1));
            } else if (code == ENTER) {
                insertVoice();
                return;
            }
            invalidate();
        } else if (listener != null) {
            listener.onKey(code);
        }
    }

    private Bitmap bg;
    private int keyColor = 0xFF000000;
    private int letterAlpha = Cfg.DEFAULT_KEY_ALPHA;
    private int otherAlpha = Cfg.DEFAULT_KEY_ALPHA;
    private int dim = Cfg.DEFAULT_DIM;
    private boolean hints = true;
    private final String stamp;

    private Key longKey;
    private boolean longFired;
    private boolean longTyped;
    private final android.util.SparseBooleanArray downFired = new android.util.SparseBooleanArray();
    private final Runnable longRun = new Runnable() {
        @Override public void run() {
            if (longKey != null && longKey.code == EMOJI) { // hold :) for the emoji picker
                longKey = null;
                pressedKeys.clear();
                downFired.clear();
                if (voice == V_IDLE) emoji.open();
                invalidate();
            } else if (longKey != null && longKey.hint != null && hints) {
                longFired = true;
                if (longTyped) sendKey(DEL);
                sendText(longKey.hint);
                invalidate();
            }
        }
    };
    private int toolLongId = -1;
    private boolean toolLongFired;
    private final Runnable toolLongRun = new Runnable() {
        @Override public void run() {
            Integer t = pressedTools.get(toolLongId);
            if (t != null && t == T_UNDO && listener != null) {
                toolLongFired = true;
                listener.onAction(T_REDO);
            }
        }
    };
    private Key repeatKey;
    private boolean vibrate = true;
    private boolean secret; // password field: no letter preview
    private Key deleteKey;
    private final Runnable repeatRun = new Runnable() {
        @Override public void run() {
            if (repeatKey != null) {
                sendKey(DEL);
                handler.postDelayed(this, 45);
            }
        }
    };

    public KeyboardView(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        pLine.setStyle(Paint.Style.STROKE);
        pLine.setStrokeWidth(dp * 1.6f);
        pLine.setColor(textColor);
        pLine.setStrokeCap(Paint.Cap.ROUND);
        pHint.setTextSize(dp * 11);
        pHint.setTextAlign(Paint.Align.RIGHT);
        pStamp.setTextSize(dp * 10);
        pStamp.setColor(0x99FFFFFF);
        stamp = "v" + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")";
        for (int i = 0; i < toolRects.length; i++) toolRects[i] = new RectF();
        reloadTheme();
        buildRows();
    }

    public void setListener(Listener l) { listener = l; }

    public void setSecret(boolean on) { secret = on; }

    /** Preview mode: draws like the real keyboard but ignores touches (used inside Settings). */
    public void setPreview(boolean on) { previewMode = on; }

    public void setSymbols(boolean on) {
        symbols = on;
        faces = false;
        shift = 0;
        buildRows();
        layoutKeys(getWidth());
        invalidate();
    }

    private void readPrefs() {
        Context c = getContext();
        letterAlpha = Cfg.letterAlpha(c);
        otherAlpha = Cfg.otherAlpha(c);
        keyColor = Cfg.keyColor(c);
        dim = Cfg.dim(c);
        hints = Cfg.hints(c);
        vibrate = Cfg.vibrate(c);
        fit = Cfg.fit(c);
        heightPct = Cfg.heightPct(c);
        textPct = Cfg.textPct(c);
        spaceSwipe = Cfg.spaceSwipe(c);
        accent = Cfg.accent(c);
        textColor = Cfg.textColor(c);
        hintColor = Cfg.hintColor(c);
        pText.setColor(textColor);
        pHint.setColor(hintColor);
        emoji.setCursorStyle(Cfg.cursorStyle(c));
        emoji.setTheme(textColor, accent, hintColor, keyColor, otherAlpha, Cfg.skullFaces(c));
        int tint = Cfg.tint(c);
        pBmp.setColorFilter(tint == 0 ? null : new PorterDuffColorFilter(tint, PorterDuff.Mode.MULTIPLY));
        dropBgCache();
    }

    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener prefListener =
            (sp, key) -> { readPrefs(); requestLayout(); layoutKeys(getWidth()); invalidate(); };

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        Cfg.p(getContext()).registerOnSharedPreferenceChangeListener(prefListener);
    }

    @Override
    protected void onDetachedFromWindow() {
        Cfg.p(getContext()).unregisterOnSharedPreferenceChangeListener(prefListener);
        super.onDetachedFromWindow();
    }

    /** Re-reads theme settings (image, colors, font). Called every time the keyboard opens. */
    public void reloadTheme() {
        readPrefs();
        Context c = getContext();
        Typeface tf = Typeface.DEFAULT;
        File ff = Cfg.fontFile(c);
        if (ff.exists()) {
            try { tf = Typeface.createFromFile(ff); } catch (Exception ignored) { tf = Typeface.DEFAULT; }
        }
        pText.setTypeface(tf);
        pHint.setTypeface(tf);
        pText.setTextAlign(Paint.Align.CENTER);
        if (bg != null) { bg.recycle(); bg = null; }
        File bf = Cfg.bgFile(c);
        if (bf.exists()) {
            try {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(bf.getAbsolutePath(), o);
                int s = 1;
                while (o.outWidth / (s * 2) >= 1200) s *= 2;
                o = new BitmapFactory.Options();
                o.inSampleSize = s;
                bg = BitmapFactory.decodeFile(bf.getAbsolutePath(), o);
            } catch (Throwable ignored) { bg = null; }
        }
        dropBgCache();
        invalidate();
    }

    private void buildRows() {
        rows.clear();
        if (faces) {
            for (String[] line : FACES) {
                List<Key> r = new ArrayList<>();
                for (String f : line) r.add(new Key(f, null, 2f, 0));
                rows.add(r);
            }
            List<Key> last = new ArrayList<>();
            last.add(new Key("ABC", null, 2f, ABC));
            last.add(new Key("Space", null, 6f, SPACE));
            last.add(new Key("<-'", null, 2f, ENTER));
            rows.add(last);
            return;
        }
        if (!symbols) {
            rows.add(textRow("1234567890", null, 0f));
            rows.add(textRow("qwertyuiop", new String[]{"%", "\\", "|", "=", "[", "]", "<", ">", "{", "}"}, 0f));
            rows.add(textRow("asdfghjkl", new String[]{"@", "#", "$", "_", "&", "-", "+", "(", ")"}, 0f));
            List<Key> r3 = new ArrayList<>();
            r3.add(new Key("^", null, 1.5f, SHIFT));
            String z = "zxcvbnm";
            String[] zh = {"*", "\"", "'", ":", ";", "!", "?"};
            for (int i = 0; i < z.length(); i++) r3.add(new Key(z.substring(i, i + 1), zh[i], 1f, 0));
            r3.add(new Key("<x", null, 1.5f, DEL));
            rows.add(r3);
        } else {
            rows.add(textRow("1234567890", null, 0f));
            rows.add(textRow("~`|^={}[]\\", null, 0f));
            rows.add(textRow("@#$_&-+()/", null, 0f));
            List<Key> r3 = new ArrayList<>();
            r3.add(new Key("%", null, 1.5f, 0));
            String z = "*\"':;!?";
            for (int i = 0; i < z.length(); i++) r3.add(new Key(z.substring(i, i + 1), null, 1f, 0));
            r3.add(new Key("<x", null, 1.5f, DEL));
            rows.add(r3);
        }
        List<Key> b = new ArrayList<>();
        b.add(new Key(symbols ? "ABC" : "?123", null, 1.5f, symbols ? ABC : SYM));
        b.add(new Key(",", null, 1f, 0));
        b.add(new Key(":)", null, 1f, EMOJI));
        b.add(new Key("Space", null, 4f, SPACE));
        b.add(new Key(".", null, 1f, 0));
        b.add(new Key("<-'", null, 1.5f, ENTER));
        rows.add(b);
    }

    private List<Key> textRow(String chars, String[] hs, float unused) {
        List<Key> r = new ArrayList<>();
        for (int i = 0; i < chars.length(); i++) {
            r.add(new Key(chars.substring(i, i + 1), hs == null ? null : hs[i], 1f, 0));
        }
        return r;
    }

    private float toolbarH() { return dp * 52; }
    private float rowH() { return dp * 60 * heightPct / 100f; }
    private float ts() { return textPct / 100f; }
    private float bottomPad() { return dp * 16; }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        int h = (int) (toolbarH() + rowH() * 5 + bottomPad());
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        layoutKeys(w);
    }

    private void layoutKeys(int w) {
        if (w <= 0) return;
        float gap = dp * 4;
        float gapY = dp * 6;
        float margin = dp * 4;
        float unit = (w - 2 * margin) / 10f;
        float tw = (float) w / TOOLS.length;
        for (int i = 0; i < TOOLS.length; i++) toolRects[i].set(i * tw, 0, (i + 1) * tw, toolbarH());
        float y = toolbarH();
        float rowH = rowH() * 5 / rows.size(); // fewer rows (faces) are taller, same keyboard height
        for (List<Key> row : rows) {
            float sum = 0;
            for (Key k : row) sum += k.w;
            float x = margin + (10f - sum) / 2f * unit;
            for (Key k : row) {
                k.r.set(x + gap / 2, y + gapY / 2, x + k.w * unit - gap / 2, y + rowH - gapY / 2);
                x += k.w * unit;
            }
            y += rowH;
        }
    }

    private Bitmap bgCache;

    private void dropBgCache() {
        if (bgCache != null) { bgCache.recycle(); bgCache = null; }
    }

    /** Draws the scaled background and dim once, so each key press only blits it. */
    private void buildBgCache(int w, int h) {
        dropBgCache();
        if (w <= 0 || h <= 0) return;
        try {
            bgCache = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        } catch (Throwable t) { bgCache = null; return; }
        Canvas bc = new Canvas(bgCache);
        bc.drawColor(0xFF000000);
        {
            Rect full = new Rect(0, 0, bg.getWidth(), bg.getHeight());
            if (fit == 0) {
                bc.drawBitmap(bg, full, new Rect(0, 0, w, h), pBmp);
            } else if (fit == 2) {
                float sc = Math.min((float) w / bg.getWidth(), (float) h / bg.getHeight());
                int dw = (int) (bg.getWidth() * sc), dh = (int) (bg.getHeight() * sc);
                int dx = (w - dw) / 2, dy = (h - dh) / 2;
                bc.drawBitmap(bg, full, new Rect(dx, dy, dx + dw, dy + dh), pBmp);
            } else {
                float br = (float) bg.getWidth() / bg.getHeight();
                float vr = (float) w / h;
                Rect src;
                if (br > vr) {
                    int sw = (int) (bg.getHeight() * vr);
                    int sx = (bg.getWidth() - sw) / 2;
                    src = new Rect(sx, 0, sx + sw, bg.getHeight());
                } else {
                    int sh = (int) (bg.getWidth() / vr);
                    int sy = (bg.getHeight() - sh) / 2;
                    src = new Rect(0, sy, bg.getWidth(), sy + sh);
                }
                bc.drawBitmap(bg, src, new Rect(0, 0, w, h), pBmp);
            }
            bc.drawColor(Color.argb(dim, 0, 0, 0));
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        c.drawColor(0xFF000000);
        if (bg != null) {
            if (bgCache == null || bgCache.getWidth() != w || bgCache.getHeight() != h) buildBgCache(w, h);
            if (bgCache != null) c.drawBitmap(bgCache, 0, 0, null);
        }
        if (emoji.active) emoji.drawStrip(c, w, toolbarH(), pText.getTypeface());
        else if (voice == V_IDLE) { for (int i = 0; i < TOOLS.length; i++) drawTool(c, TOOLS[i], toolRects[i]); }
        else drawVoiceStrip(c, w);
        float rad = dp * 10;
        if (emoji.active && !emoji.searching) {
            emoji.drawBody(c, w, toolbarH(), rowH(), rows.size(), pText.getTypeface());
            c.drawText(stamp, dp * 8, h - dp * 4, pStamp);
            return;
        }
        int rowIdx = 0;
        for (List<Key> row : rows) {
            if (emoji.active && rowIdx++ == 0) continue;
            for (Key k : row) {
                boolean down = isPressed(k);
                int base = k.code == ENTER ? accent : keyColor;
                int base0 = k.code == 0 ? letterAlpha : otherAlpha;
                if (down) {
                    drawPressed(c, k, base, base0, rad);
                    continue;
                }
                pFill.setColor(base);
                pFill.setAlpha(base0);
                c.drawRoundRect(k.r, rad, rad, pFill);
                drawKeyFace(c, k);
            }
        }
        if (emoji.active) emoji.drawResults(c, w, toolbarH(), rowH(), pText.getTypeface());
        else if (!secret) drawPreviews(c, w, rad);
        c.drawText(stamp, dp * 8, h - dp * 4, pStamp);
    }

    /** A pressed key dips, turns see-through and gets a white edge. */
    private void drawPressed(Canvas c, Key k, int base, int alpha, float rad) {
        int save = c.save();
        c.scale(0.9f, 0.9f, k.r.centerX(), k.r.centerY());
        pFill.setColor(base);
        pFill.setAlpha(alpha * 45 / 100);
        c.drawRoundRect(k.r, rad, rad, pFill);
        edge(c, k.r, rad);
        drawKeyFace(c, k);
        c.restoreToCount(save);
    }

    private void edge(Canvas c, RectF r, float rad) {
        pLine.setColor(0xFFFFFFFF);
        c.drawRoundRect(r, rad, rad, pLine);
        pLine.setColor(textColor);
    }

    /** The letter, large, above each finger on a character key. */
    private void drawPreviews(Canvas c, int w, float rad) {
        for (int i = 0; i < pressedKeys.size(); i++) {
            Key k = pressedKeys.valueAt(i);
            if (k.code != 0) continue;
            float half = dp * 28;
            float cx = Math.max(half + dp * 2, Math.min(w - half - dp * 2, k.r.centerX()));
            RectF b = new RectF(cx - half, Math.max(dp * 2, k.r.top - dp * 66), cx + half, k.r.top - dp * 6);
            pFill.setColor(keyColor);
            pFill.setAlpha(235);
            c.drawRoundRect(b, rad, rad, pFill);
            edge(c, b, rad);
            boolean letter = k.label.length() == 1 && Character.isLetter(k.label.charAt(0));
            pText.setTextSize(dp * 34 * ts());
            drawCentered(c, letter && shift != 0 ? k.label.toUpperCase() : k.label, b.centerX(), b.centerY());
        }
    }

    private boolean isPressed(Key k) {
        for (int i = 0; i < pressedKeys.size(); i++) if (pressedKeys.valueAt(i) == k) return true;
        return false;
    }

    private void drawKeyFace(Canvas c, Key k) {
        float cx = k.r.centerX();
        float cy = k.r.centerY();
        pLine.setColor(textColor);
        if (k.code == SHIFT) {
            pText.setTextSize(dp * 24 * ts());
            drawCentered(c, shift == 2 ? "^^" : (shift == 1 ? "^." : "^"), cx, cy);
            return;
        }
        if (k.code == DEL) { drawBackspace(c, cx, cy); return; }
        if (k.code == ENTER) { drawEnter(c, cx, cy); return; }
        if (k.code == EMOJI) { drawSmiley(c, cx, cy); return; }
        boolean letter = k.code == 0 && k.label.length() == 1 && Character.isLetter(k.label.charAt(0));
        String t = (letter && shift != 0) ? k.label.toUpperCase() : k.label;
        if (k.code == SPACE) {
            pText.setTextSize(dp * 16 * ts());
            pText.setColor(0xFF9A9AB0);
            drawCentered(c, "Space", cx, cy);
            pText.setColor(textColor);
            return;
        }
        pText.setTextSize((k.code == 0 ? dp * 26 : dp * 18) * ts());
        drawCentered(c, t, cx, cy);
        if (hints && k.hint != null) c.drawText(k.hint, k.r.right - dp * 6, k.r.top + dp * 14, pHint);
    }

    private void drawCentered(Canvas c, String t, float cx, float cy) {
        Paint.FontMetrics fm = pText.getFontMetrics();
        c.drawText(t, cx, cy - (fm.ascent + fm.descent) / 2f, pText);
    }

    private void drawBackspace(Canvas c, float cx, float cy) {
        float w = dp * 13, h = dp * 9;
        Path p = new Path();
        p.moveTo(cx - w, cy);
        p.lineTo(cx - w * 0.4f, cy - h);
        p.lineTo(cx + w, cy - h);
        p.lineTo(cx + w, cy + h);
        p.lineTo(cx - w * 0.4f, cy + h);
        p.close();
        c.drawPath(p, pLine);
        c.drawLine(cx - dp * 2, cy - dp * 4, cx + dp * 5, cy + dp * 4, pLine);
        c.drawLine(cx + dp * 5, cy - dp * 4, cx - dp * 2, cy + dp * 4, pLine);
    }

    private void drawEnter(Canvas c, float cx, float cy) {
        pLine.setColor(0xFF0B0B10);
        Path p = new Path();
        p.moveTo(cx + dp * 9, cy - dp * 8);
        p.lineTo(cx + dp * 9, cy + dp * 2);
        p.lineTo(cx - dp * 9, cy + dp * 2);
        c.drawPath(p, pLine);
        c.drawLine(cx - dp * 9, cy + dp * 2, cx - dp * 3, cy - dp * 4, pLine);
        c.drawLine(cx - dp * 9, cy + dp * 2, cx - dp * 3, cy + dp * 8, pLine);
        pLine.setColor(textColor);
    }

    private void drawSmiley(Canvas c, float cx, float cy) {
        float r = dp * 11;
        c.drawCircle(cx, cy, r, pLine);
        c.drawPoint(cx - dp * 4, cy - dp * 3, pLine);
        c.drawPoint(cx + dp * 4, cy - dp * 3, pLine);
        RectF m = new RectF(cx - dp * 6, cy - dp * 4, cx + dp * 6, cy + dp * 6);
        c.drawArc(m, 20, 140, false, pLine);
    }

    private void drawTool(Canvas c, int id, RectF r) {
        float cx = r.centerX(), cy = r.centerY(), s = dp * 11;
        pLine.setColor(textColor);
        pLine.setPathEffect(null);
        pFill.setColor(textColor);
        pFill.setAlpha(255);
        boolean pressed = false;
        for (int i = 0; i < pressedTools.size(); i++) if (pressedTools.valueAt(i) == id) pressed = true;
        if (pressed) { pLine.setAlpha(140); pFill.setAlpha(140); }
        switch (id) {
            case T_INC_L:
            case T_INC_R:
                drawIncognito(c, cx, cy, s, id == T_INC_L);
                break;
            case T_MIC:
                c.drawRoundRect(cx - s * 0.35f, cy - s, cx + s * 0.35f, cy + s * 0.2f, s * 0.35f, s * 0.35f, pLine);
                c.drawArc(new RectF(cx - s * 0.7f, cy - s * 0.5f, cx + s * 0.7f, cy + s * 0.5f), 0, 180, false, pLine);
                c.drawLine(cx, cy + s * 0.5f, cx, cy + s, pLine);
                c.drawLine(cx - s * 0.4f, cy + s, cx + s * 0.4f, cy + s, pLine);
                break;
            case T_SELECT:
                pLine.setPathEffect(new DashPathEffect(new float[]{dp * 3, dp * 3}, 0));
                c.drawRect(cx - s, cy - s, cx + s, cy + s, pLine);
                pLine.setPathEffect(null);
                break;
            case T_COPY:
                c.drawRoundRect(cx - s * 0.5f, cy - s, cx + s, cy + s * 0.6f, dp * 2, dp * 2, pLine);
                c.drawRoundRect(cx - s, cy - s * 0.6f, cx + s * 0.5f, cy + s, dp * 2, dp * 2, pLine);
                break;
            case T_PASTE:
                c.drawRoundRect(cx - s * 0.8f, cy - s * 0.8f, cx + s * 0.8f, cy + s, dp * 2, dp * 2, pLine);
                c.drawRect(cx - s * 0.4f, cy - s, cx + s * 0.4f, cy - s * 0.5f, pFill);
                break;
            case T_CUT:
                c.drawCircle(cx - s * 0.6f, cy + s * 0.6f, s * 0.32f, pLine);
                c.drawCircle(cx + s * 0.6f, cy + s * 0.6f, s * 0.32f, pLine);
                c.drawLine(cx - s * 0.45f, cy + s * 0.3f, cx + s * 0.8f, cy - s, pLine);
                c.drawLine(cx + s * 0.45f, cy + s * 0.3f, cx - s * 0.8f, cy - s, pLine);
                break;
            case T_UNDO:
                c.drawArc(new RectF(cx - s * 0.9f, cy - s * 0.6f, cx + s * 0.9f, cy + s * 0.9f), 180, 200, false, pLine);
                c.drawLine(cx - s * 0.9f, cy + s * 0.15f, cx - s * 1.3f, cy - s * 0.25f, pLine);
                c.drawLine(cx - s * 0.9f, cy + s * 0.15f, cx - s * 0.5f, cy - s * 0.25f, pLine);
                break;
            case T_SETTINGS:
                c.drawCircle(cx, cy, s * 0.45f, pLine);
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI / 4 * i;
                    float ca = (float) Math.cos(a), sa = (float) Math.sin(a);
                    c.drawLine(cx + ca * s * 0.7f, cy + sa * s * 0.7f, cx + ca * s, cy + sa * s, pLine);
                }
                c.drawCircle(cx, cy, s * 0.7f, pLine);
                break;
            default:
                break;
        }
        pLine.setAlpha(255);
    }

    private void drawIncognito(Canvas c, float cx, float cy, float s, boolean left) {
        pFill.setColor(textColor);
        pFill.setAlpha(incognito ? 255 : 110);
        c.drawCircle(cx, cy, s * 1.25f, pFill);
        pLine.setColor(0xFF000000);
        c.drawCircle(cx - s * 0.4f, cy - s * 0.1f, s * 0.28f, pLine);
        c.drawCircle(cx + s * 0.4f, cy - s * 0.1f, s * 0.28f, pLine);
        float d = left ? -1 : 1;
        c.drawLine(cx + d * s * 0.2f, cy + s * 0.5f, cx - d * s * 0.2f, cy + s * 0.75f, pLine);
        c.drawLine(cx + d * s * 0.2f, cy + s * 0.5f, cx - d * s * 0.2f, cy + s * 0.25f, pLine);
        pLine.setColor(textColor);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (previewMode) return false;
        if (emoji.active && emoji.touch(e, toolbarH(), rowH(), rows.size(), getWidth())) return true;
        int a = e.getActionMasked();
        int idx = e.getActionIndex();
        int id = e.getPointerId(idx);
        switch (a) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                down(id, e.getX(idx), e.getY(idx));
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                up(id);
                break;
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < e.getPointerCount(); i++) moveSpace(e.getPointerId(i), e.getX(i));
                break;
            case MotionEvent.ACTION_CANCEL:
                cancelAll();
                break;
            default:
                break;
        }
        return true;
    }

    private void down(int id, float x, float y) {
        if (y < toolbarH() && voice != V_IDLE) {
            voiceTouch(x, y);
            return;
        }
        if (y < toolbarH()) {
            for (int i = 0; i < TOOLS.length; i++) {
                if (toolRects[i].contains(x, y)) {
                    pressedTools.put(id, TOOLS[i]);
                    if (TOOLS[i] == T_UNDO) {
                        toolLongId = id;
                        toolLongFired = false;
                        handler.postDelayed(toolLongRun, 400);
                    }
                    break;
                }
            }
            invalidate();
            return;
        }
        Key hit = null;
        for (List<Key> row : rows) {
            for (Key k : row) {
                RectF r = k.r;
                if (x >= r.left - dp * 1.5f && x <= r.right + dp * 1.5f && y >= r.top - dp * 1.5f && y <= r.bottom + dp * 1.5f) {
                    hit = k;
                }
            }
        }
        if (hit == null) return;
        pressedKeys.put(id, hit);
        if (vibrate) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        if (hit.code == SPACE) {
            spaceId = id;
            spaceAnchorX = x;
            spaceDragged = false;
        }
        if (hit.code == DEL && !(emoji.active && emoji.searching) && voice != V_REVIEW && listener != null) {
            deleteKey = hit;
            listener.onDeleteDown();
        } else if (hit.code == DEL) {
            sendKey(DEL);
            repeatKey = hit;
            handler.postDelayed(repeatRun, 380);
        } else {
            if (hit.code == 0) { downFired.put(id, true); fire(hit); }
            if (hit.code == EMOJI || hit.hint != null && hints) {
                longKey = hit;
                longFired = false;
                longTyped = hit.code == 0;
                handler.postDelayed(longRun, 380);
            }
        }
        invalidate();
    }

    private void up(int id) {
        Integer tool = pressedTools.get(id);
        if (tool != null) {
            pressedTools.remove(id);
            if (tool == T_INC_L || tool == T_INC_R) incognito = !incognito;
            else if (tool == T_MIC) startListening();
            else if (tool == T_UNDO) {
                handler.removeCallbacks(toolLongRun);
                if (!toolLongFired && listener != null) listener.onAction(T_UNDO);
                toolLongFired = false;
            } else if (listener != null) listener.onAction(tool);
            invalidate();
            return;
        }
        Key k = pressedKeys.get(id);
        if (k == null) return;
        pressedKeys.remove(id);
        if (k == deleteKey) {
            deleteKey = null;
            listener.onDeleteUp(false);
        } else if (k == repeatKey) {
            repeatKey = null;
            handler.removeCallbacks(repeatRun);
        } else {
            boolean fired = false;
            if (k == longKey) {
                handler.removeCallbacks(longRun);
                fired = longFired;
                longKey = null;
            }
            if (!fired && !downFired.get(id)) fire(k);
        }
        downFired.delete(id);
        invalidate();
    }

    private void moveSpace(int id, float x) {
        if (!spaceSwipe || id != spaceId) return;
        Key k = pressedKeys.get(id);
        if (k == null || k.code != SPACE || listener == null) return;
        float step = dp * 16;
        while (Math.abs(x - spaceAnchorX) >= step) {
            int dir = x > spaceAnchorX ? 1 : -1;
            listener.onCursor(dir);
            spaceAnchorX += dir * step;
            spaceDragged = true;
        }
    }

    private void cancelAll() {
        spaceId = -1;
        if (deleteKey != null) listener.onDeleteUp(true);
        deleteKey = null;
        handler.removeCallbacks(longRun);
        handler.removeCallbacks(toolLongRun);
        handler.removeCallbacks(repeatRun);
        repeatKey = null;
        longKey = null;
        pressedKeys.clear();
        pressedTools.clear();
        downFired.clear();
        invalidate();
    }

    private void fire(Key k) {
        if (listener == null) return;
        switch (k.code) {
            case SHIFT: {
                long now = System.currentTimeMillis();
                if (shift == 2) shift = 0;
                else if (shift == 1 && now - lastShiftTap < 350) shift = 2;
                else shift = shift == 0 ? 1 : 0;
                lastShiftTap = now;
                break;
            }
            case SYM: setSymbols(true); break;
            case ABC: setSymbols(false); break;
            case ENTER: sendKey(ENTER); break;
            case SPACE:
                if (!spaceDragged) sendText(" ");
                spaceDragged = false;
                spaceId = -1;
                break;
            case EMOJI:
                faces = true;
                buildRows();
                layoutKeys(getWidth());
                break;
            case 0: {
                boolean letter = k.label.length() == 1 && Character.isLetter(k.label.charAt(0));
                sendText(letter && shift != 0 ? k.label.toUpperCase() : k.label);
                if (shift == 1) shift = 0;
                break;
            }
            default: break;
        }
    }
}
