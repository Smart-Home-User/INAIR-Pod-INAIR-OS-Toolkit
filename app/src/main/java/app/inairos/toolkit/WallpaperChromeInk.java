package app.inairos.toolkit;

/**
 * On the Wallpaper page the close X, status row and page indicator follow the photo behind them. On a
 * light photo (a white background made the grey X disappear) the band gets a light scrim and its grey/white glyphs
 * turn dark; coloured parts (battery fill, warnings) keep their colour. Dark photos keep the dark scrim and the normal
 * light glyphs. Pure: colours only, used by the helper's wallpaper frame.
 */
final class WallpaperChromeInk {
    private WallpaperChromeInk() { }

    /** Dark glyph colour on light photos (near the deck's own background). */
    static final int DARK = 0xFF15171B;
    /** Mean relative luminance from which a band counts as light (about sRGB 137 grey). */
    static final double LIGHT_FROM = 0.25;
    /** Glyph pixels whose colour channels differ by more than this are coloured and keep their colour. */
    static final int COLOURED_SPREAD = 48;

    /** Top and bottom scrim start colours (they fade to transparent): white on light photos, black otherwise. */
    static int scrim(boolean light) { return light ? 0xB4FFFFFF : 0xA0000000; }
    static int scrimEnd(boolean light) { return light ? 0x00FFFFFF : 0x00000000; }

    static boolean light(double meanLuminance) { return meanLuminance >= LIGHT_FROM; }

    /** Relative luminance (0..1) of an opaque sRGB colour. */
    static double luminance(int argb) {
        return 0.2126 * linear((argb >> 16) & 0xFF) + 0.7152 * linear((argb >> 8) & 0xFF) + 0.0722 * linear(argb & 0xFF);
    }

    /** Mean luminance of the first {@code count} pixels (the photo behind a band, before any scrim). */
    static double meanLuminance(int[] pixels, int count) {
        if (pixels == null || count <= 0) return 0;
        int n = Math.min(count, pixels.length);
        double sum = 0;
        for (int i = 0; i < n; i++) sum += luminance(pixels[i]);
        return sum / n;
    }

    /** A glyph pixel for a light photo: grey or white becomes {@link #DARK} (alpha kept); coloured pixels stay. */
    static int darken(int argb) {
        int alpha = argb >>> 24;
        if (alpha == 0) return argb;
        int r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
        int spread = Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
        if (spread > COLOURED_SPREAD) return argb;
        return (alpha << 24) | (DARK & 0xFFFFFF);
    }

    private static double linear(int channel) {
        double c = channel / 255.0;
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }
}
