package app.nightkeyboard;

import android.content.Intent;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;

public class KeyboardService extends InputMethodService implements KeyboardView.Listener {
    private KeyboardView view;

    // Delete: the text about to go is highlighted first, then removed.
    private static final int HOLD_MS = 450, LETTER_MS = 120, WORD_MS = 600, NEXT_MS = 250;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean delDone, delHeld, marked;
    private int markLen, markEnd;
    private String markText;
    private final Runnable cut = this::removeMarked;
    private final Runnable hold = () -> {
        delHeld = true;
        flush();
        if (mark(true, WORD_MS)) return;
        InputConnection ic = getCurrentInputConnection();
        CharSequence before = ic == null ? null : ic.getTextBeforeCursor(200, 0);
        if (before == null || before.length() == 0) { // app hides its text: plain Delete, repeated
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
            repeatHold(100);
            return;
        }
        ic.deleteSurroundingText(TextCut.word(before), 0);
        repeatHold(WORD_MS + NEXT_MS);
    };

    private void repeatHold(int ms) { handler.postDelayed(hold, ms); }

    /** Highlights the last word or letter. False if this app does not let a keyboard highlight. */
    private boolean mark(boolean word, int ms) {
        InputConnection ic = getCurrentInputConnection();
        EditorInfo ei = getCurrentInputEditorInfo();
        if (ic == null || ei == null || ei.inputType == InputType.TYPE_NULL) return false;
        CharSequence before = ic.getTextBeforeCursor(200, 0);
        ExtractedText et = ic.getExtractedText(new ExtractedTextRequest(), 0);
        if (before == null || before.length() == 0 || et == null || et.selectionStart != et.selectionEnd) return false;
        int len = word ? TextCut.word(before) : TextCut.letter(before);
        int end = et.startOffset + et.selectionStart;
        if (len <= 0 || end < len || !ic.setSelection(end - len, end)) return false;
        CharSequence got = ic.getSelectedText(0);
        if (got == null || got.length() != len) {
            ic.setSelection(end, end);
            return false;
        }
        marked = true;
        markLen = len;
        markEnd = end;
        markText = got.toString();
        handler.postDelayed(cut, ms);
        return true;
    }

    private void removeMarked() {
        handler.removeCallbacks(cut);
        if (!marked) return;
        marked = false;
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        // Some apps drop the highlight while we wait, so delete by position, not by selection.
        ic.setSelection(markEnd, markEnd);
        CharSequence before = ic.getTextBeforeCursor(markLen, 0);
        if (before != null && markText.contentEquals(before)) ic.deleteSurroundingText(markLen, 0);
        if (delHeld) repeatHold(NEXT_MS);
    }

    /** Finishes a pending letter delete before anything else happens. */
    private void flush() {
        if (marked) removeMarked();
    }

    @Override
    public void onDeleteDown() {
        flush();
        handler.removeCallbacks(hold);
        delHeld = false;
        delDone = false;
        InputConnection ic = getCurrentInputConnection();
        CharSequence sel = ic == null ? null : ic.getSelectedText(0);
        if (sel != null && sel.length() > 0) {
            ic.commitText("", 1); // only the highlighted text goes; the spaces around it stay
            delDone = true;
            return;
        }
        handler.postDelayed(hold, HOLD_MS);
    }

    @Override
    public void onDeleteUp(boolean cancelled) {
        handler.removeCallbacks(hold);
        if (delHeld) {
            delHeld = false;
            if (marked) { // let go while highlighted: keep the word
                marked = false;
                handler.removeCallbacks(cut);
                InputConnection ic = getCurrentInputConnection();
                if (ic != null) ic.setSelection(markEnd, markEnd);
            }
        } else if (!delDone && !cancelled) {
            if (!mark(false, LETTER_MS)) sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
        }
        delDone = false;
    }

    @Override
    public View onCreateInputView() {
        Cfg.firstRun(this);
        view = new KeyboardView(this);
        view.setListener(this);
        return view;
    }

    @Override
    public boolean onEvaluateFullscreenMode() {
        return false;
    }

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        // Some chat apps restart typing after each change. Keep going if Delete is still held.
        if (!(restarting && delHeld)) {
            handler.removeCallbacks(hold);
            handler.removeCallbacks(cut);
            marked = delHeld = false;
        }
        if (view == null) return;
        view.clearVoice();
        view.reloadTheme();
        int cls = info.inputType & InputType.TYPE_MASK_CLASS;
        boolean symbolsFirst = cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE;
        view.setSymbols(symbolsFirst);
        int var = info.inputType & InputType.TYPE_MASK_VARIATION;
        view.setSecret(cls == InputType.TYPE_CLASS_TEXT && (var == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || var == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || var == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)
                || cls == InputType.TYPE_CLASS_NUMBER && var == InputType.TYPE_NUMBER_VARIATION_PASSWORD);
    }

    @Override
    public void onFinishInputView(boolean finishingInput) {
        handler.removeCallbacks(hold);
        delHeld = false;
        flush();
        super.onFinishInputView(finishingInput);
        if (view != null) view.clearVoice();
    }

    @Override
    public void onText(String s) {
        flush();
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.commitText(s, 1);
    }

    @Override
    public void onKey(int code) {
        flush();
        if (code == KeyboardView.DEL) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
        } else if (code == KeyboardView.ENTER) {
            EditorInfo ei = getCurrentInputEditorInfo();
            int action = ei == null ? EditorInfo.IME_ACTION_NONE : ei.imeOptions & EditorInfo.IME_MASK_ACTION;
            boolean noAction = ei == null
                    || (ei.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
                    || action == EditorInfo.IME_ACTION_NONE
                    || action == EditorInfo.IME_ACTION_UNSPECIFIED;
            if (noAction) sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
            else {
                InputConnection ic = getCurrentInputConnection();
                if (ic != null) ic.performEditorAction(action);
            }
        }
    }

    @Override
    public void onCursor(int direction) {
        flush();
        sendDownUpKeyEvents(direction < 0 ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT);
    }

    @Override
    public void onAction(int id) {
        flush();
        InputConnection ic = getCurrentInputConnection();
        switch (id) {
            case KeyboardView.T_SELECT:
                if (ic != null) ic.performContextMenuAction(android.R.id.selectAll);
                break;
            case KeyboardView.T_COPY:
                if (ic != null) ic.performContextMenuAction(android.R.id.copy);
                break;
            case KeyboardView.T_CUT:
                if (ic != null) ic.performContextMenuAction(android.R.id.cut);
                break;
            case KeyboardView.T_UNDO:
                if (ic != null) ic.performContextMenuAction(android.R.id.undo);
                break;
            case KeyboardView.T_REDO:
                if (ic != null) ic.performContextMenuAction(android.R.id.redo);
                break;
            case KeyboardView.T_PASTE:
                if (ic != null) ic.performContextMenuAction(android.R.id.paste);
                break;
            case KeyboardView.T_SETTINGS:
                Intent i = new Intent(this, SettingsActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                break;
            default:
                break;
        }
    }
}
