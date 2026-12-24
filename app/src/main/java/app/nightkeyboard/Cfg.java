package app.nightkeyboard;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/** Theme settings. Stored only in the app's private storage. */
final class Cfg {
    static final int DEFAULT_KEY_ALPHA = 200;
    static final int DEFAULT_DIM = 90;
    static final int DEFAULT_ACCENT = 0xFF23295D;

    static final int DEFAULT_CURSOR = 3;
    static final String[] CURSOR_NAMES = {"Thin line", "Rounded bar", "Block", "Underline", "White line", "Gold line"};

    private Cfg() {}

    static SharedPreferences p(Context c) {
        return c.getSharedPreferences("cfg", Context.MODE_PRIVATE);
    }

    static File bgFile(Context c) { return new File(c.getFilesDir(), "bg.img"); }

    static File voiceFile(Context c) { return new File(c.getFilesDir(), "voice.bin"); }

    static File fontFile(Context c) { return new File(c.getFilesDir(), "font.ttf"); }

    /** Opacity of letter, number and symbol keys: 0 transparent to 255 solid. */
    static int letterAlpha(Context c) { return p(c).getInt("letterAlpha", DEFAULT_KEY_ALPHA); }

    /** Opacity of shift, backspace, ?123, Space and Enter keys. */
    static int otherAlpha(Context c) { return p(c).getInt("otherAlpha", DEFAULT_KEY_ALPHA); }

    static int dim(Context c) { return p(c).getInt("dim", DEFAULT_DIM); }

    static int keyColor(Context c) { return p(c).getInt("keyColor", 0xFF000000); }

    /** 0 = stretch to fill, 1 = crop to fill, 2 = fit inside. */
    static int fit(Context c) { return p(c).getInt("fit", 0); }

    /** Image tint color, 0 = none. */
    static int tint(Context c) { return p(c).getInt("tint", 0); }

    /** Keyboard height as a percent of normal, 60 to 140. */
    static int heightPct(Context c) { return p(c).getInt("heightPct", 100); }

    /** Key letter size as a percent of normal, 60 to 140. */
    static int textPct(Context c) { return p(c).getInt("textPct", 100); }

    /** Slide a finger along the Space bar to move the cursor. */
    static boolean spaceSwipe(Context c) { return p(c).getBoolean("spaceSwipe", true); }

    /** Accent color: Enter key and Settings highlights. */
    /** Lighter version of a color, for text on black. */
    static int ink(int c) {
        int r = (int) (((c >> 16) & 255) * 0.4 + 255 * 0.6), g = (int) (((c >> 8) & 255) * 0.4 + 255 * 0.6), b = (int) ((c & 255) * 0.4 + 255 * 0.6);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    static int accent(Context c) { return p(c).getInt("accent", DEFAULT_ACCENT); }

    /** Color of letters, numbers and toolbar icons. */
    static int textColor(Context c) { return p(c).getInt("textColor", 0xFFFFFFFF); }

    /** Color of the small hint symbols. */
    static int hintColor(Context c) { return p(c).getInt("hintColor", 0xFF9A9AB0); }

    /** Text cursor look in the emoji search box. Default: underline. */
    static int cursorStyle(Context c) { return p(c).getInt("cursorStyle", DEFAULT_CURSOR); }

    static boolean skullFaces(Context c) { return p(c).getBoolean("skullFaces", true); }

    static boolean vibrate(Context c) { return p(c).getBoolean("vibrate", true); }

    static boolean hints(Context c) { return p(c).getBoolean("hints", true); }

    /** Built-in Skull theme: copies the bundled artwork into private storage and sets the look. */
    static boolean applySkull(Context c) {
        try (InputStream in = c.getAssets().open("themes/skull.jpg");
             OutputStream out = new FileOutputStream(bgFile(c))) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } catch (Exception e) {
            return false;
        }
        p(c).edit().putInt("keyColor", 0xFF000000).putInt("letterAlpha", 170).putInt("otherAlpha", 170).putInt("dim", 0)
                .putInt("fit", 0).putInt("tint", 0xFF5C7CFA)
                .putBoolean("themeInit", true).apply();
        applyTypewriterFont(c);
        return true;
    }

    /** Built-in Typewriter font (Special Elite, Apache 2.0): copied into private storage. */
    static boolean applyTypewriterFont(Context c) {
        try (InputStream in = c.getAssets().open("fonts/SpecialElite.ttf");
             OutputStream out = new FileOutputStream(fontFile(c))) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** First run: start with the Skull theme. */
    static void firstRun(Context c) {
        if (!p(c).getBoolean("themeInit", false)) applySkull(c);
    }
}
