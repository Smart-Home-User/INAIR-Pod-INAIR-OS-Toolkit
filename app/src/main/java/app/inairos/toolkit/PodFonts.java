package app.inairos.toolkit;

import android.graphics.Typeface;

/**
 * The one font for Pod pages: Android's own system font, regular and bold, the same
 * faces the app's ordinary Views use. App process only; isolated helpers draw the
 * atlas that {@link SafeBitmapText} renders from these faces.
 */
final class PodFonts {
    private static Typeface regular, bold;

    private PodFonts() {}

    static synchronized Typeface regular() {
        if (regular == null) regular = Typeface.create("sans-serif", Typeface.NORMAL);
        return regular;
    }

    static synchronized Typeface bold() {
        if (bold == null) bold = Typeface.create("sans-serif", Typeface.BOLD);
        return bold;
    }

    static Typeface of(boolean strong) {
        return strong ? bold() : regular();
    }

    /** Test previews only: draw with another device's font files, such as the Pod's own. */
    static void useForPreview(Typeface regularFace, Typeface boldFace) {
        synchronized (PodFonts.class) {
            regular = regularFace;
            bold = boldFace;
        }
        SafeBitmapText.fontsChanged();
    }
}
