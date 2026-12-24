package app.nightkeyboard;

import java.text.BreakIterator;

/** How much text one Delete step removes, counted back from the cursor. */
final class TextCut {
    private TextCut() {}

    /** Length of the last word plus any spaces after it. The space before the word stays. */
    static int word(CharSequence before) {
        int i = before.length();
        while (i > 0 && Character.isWhitespace(before.charAt(i - 1))) i--;
        while (i > 0 && !Character.isWhitespace(before.charAt(i - 1))) i--;
        return before.length() - i;
    }

    /** Length of the last visible character, so an emoji is removed whole. */
    static int letter(CharSequence before) {
        if (before.length() == 0) return 0;
        BreakIterator it = BreakIterator.getCharacterInstance();
        it.setText(before.toString());
        it.last();
        return before.length() - it.previous();
    }
}
