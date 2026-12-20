package app.inairos.toolkit;

import java.text.Normalizer;

/** Text as key presses on a US keyboard: the key's HID usage, plus {@link #SHIFT} when Shift is held. Pure. */
final class BluetoothTyping {
    static final int SHIFT = 0x0200, ENTER = 0x28, BACKSPACE = 0x2A, SPACE = 0x2C;
    /** The longest text typed at once. */
    static final int MAX_TEXT = 4000;
    private static final String PLAIN = "-=[]\\", AFTER = ";'`,./";
    private static final String SHIFTED_DIGITS = "!@#$%^&*()", SHIFTED_PLAIN = "_+{}|", SHIFTED_AFTER = ":\"~<>?";

    private BluetoothTyping() {}

    static boolean valid(int stroke) {
        int usage = stroke & 0xff, modifiers = stroke & ~0xff;
        return usage >= 0x04 && usage <= 0x38 && (modifiers == 0 || modifiers == SHIFT);
    }

    /** Accents and curly punctuation become plain. Line breaks become spaces. What a US keyboard lacks is left out. */
    static int[] strokes(String text) {
        if (text == null || text.isEmpty()) return new int[0];
        String plain = Normalizer.normalize(text, Normalizer.Form.NFKD);
        int[] out = new int[Math.min(plain.length(), MAX_TEXT)];
        int count = 0;
        for (int i = 0; i < plain.length() && count < out.length; i++) {
            int stroke = stroke(plain.charAt(i));
            if (stroke == 0 || stroke == SPACE && (count == 0 || out[count - 1] == SPACE)) continue;
            out[count++] = stroke;
        }
        return java.util.Arrays.copyOf(out, count);
    }

    private static int stroke(char c) {
        if (c >= 'a' && c <= 'z') return 0x04 + c - 'a';
        if (c >= 'A' && c <= 'Z') return SHIFT | 0x04 + c - 'A';
        if (c >= '1' && c <= '9') return 0x1E + c - '1';
        if (c == '0') return 0x27;
        if (Character.isWhitespace(c)) return SPACE;
        switch (c) {
            case '‘': case '’': case 'ʼ': c = '\''; break;
            case '“': case '”': c = '"'; break;
            case '‐': case '‑': case '‒': case '–': case '—': case '−': c = '-'; break;
            case '⁄': c = '/'; break;
            default: break;
        }
        int at;
        if ((at = PLAIN.indexOf(c)) >= 0) return 0x2D + at;
        if ((at = AFTER.indexOf(c)) >= 0) return 0x33 + at;
        if ((at = SHIFTED_DIGITS.indexOf(c)) >= 0) return SHIFT | 0x1E + at;
        if ((at = SHIFTED_PLAIN.indexOf(c)) >= 0) return SHIFT | 0x2D + at;
        if ((at = SHIFTED_AFTER.indexOf(c)) >= 0) return SHIFT | 0x33 + at;
        return 0;
    }
}
