package app.inairos.toolkit;

import java.util.Locale;

/**
 * The compass widget's north reference. Magnetic north is what the sensors give; true north adds the local
 * magnetic declination (east positive). The calibration is the same for both: only this offset differs.
 * Pure: geometry and arithmetic shared by the app's Pod renderer and the helper's touch handling.
 */
final class CompassNorth {
    private CompassNorth() { }

    /** Declination outside +-90 degrees does not occur where people use a compass. */
    static final float MAX_DECLINATION = 90f;

    // Dropdown on the 416 px compass page, styled like the Bluetooth mouse device selector. Centred between the
    // status row (battery outline bottom 44.1, PodStatusArtwork) and the dial's forward notch (top 104), about 15 px
    // each side; 827 put it at 41..71, over the battery/Wi-Fi icons.
    static final float BOX_LEFT = 130f, BOX_TOP = 59f, BOX_RIGHT = 286f, BOX_BOTTOM = 89f;
    static final float BOX_TEXT_LEFT = 14f, BOX_CHEVRON_RIGHT = 18f;
    // The open menu: two rows like the device list, selected row tinted with a check at the right.
    static final float ROW_LEFT = 98f, ROW_RIGHT = 318f, ROW_HEIGHT = 40f, ROW_TOP = 100f, ROW_GAP = 6f;
    static final int ROW_MAGNETIC = 0, ROW_TRUE = 1, ROW_NONE = -1;
    /** The utility back button the dropdown must not steal (PodWidgetDeckWindowView: centre 96,54, radius 34). */
    private static final float BACK_X = 96f, BACK_Y = 54f, BACK_RADIUS = 34f;

    static float rowTop(int row) { return ROW_TOP + row * (ROW_HEIGHT + ROW_GAP); }

    /** The closed dropdown's touch area (a little larger than its box), never the back button. */
    static boolean boxHit(float x, float y) {
        if (Math.hypot(x - BACK_X, y - BACK_Y) < BACK_RADIUS) return false;
        return x >= BOX_LEFT - 2f && x <= BOX_RIGHT + 6f && y >= BOX_TOP - 9f && y <= BOX_BOTTOM + 9f;
    }

    /** Which menu row a tap is on, or ROW_NONE (a tap anywhere else closes the menu). */
    static int rowAt(float x, float y) {
        if (x < ROW_LEFT - 4f || x > ROW_RIGHT + 4f) return ROW_NONE;
        for (int row = ROW_MAGNETIC; row <= ROW_TRUE; row++) {
            float top = rowTop(row);
            if (y >= top - 3f && y <= top + ROW_HEIGHT + 3f) return row;
        }
        return ROW_NONE;
    }

    static String title(boolean trueNorth) { return trueNorth ? "True north" : "Magnetic north"; }

    static boolean validDeclination(float degrees) {
        return Float.isFinite(degrees) && Math.abs(degrees) <= MAX_DECLINATION;
    }

    /** The heading to show: magnetic, or magnetic plus a known declination (0..360). Unknown stays unknown. */
    static float apply(float magneticHeading, boolean trueNorth, float declination) {
        if (!Float.isFinite(magneticHeading) || !trueNorth || !validDeclination(declination)) return magneticHeading;
        float heading = (magneticHeading + declination) % 360f;
        return heading < 0f ? heading + 360f : heading;
    }

    /** "12.3° E", "4.0° W" or "0.0°". */
    static String offsetLabel(float declination) {
        if (!validDeclination(declination)) return "";
        float rounded = Math.round(declination * 10f) / 10f;
        if (rounded == 0f) return "0.0°";
        return String.format(Locale.US, "%.1f° %s", Math.abs(rounded), rounded > 0f ? "E" : "W");
    }

    /** Parses what the user types: "12.3", "-4", "12.3E", "4 W", "12.3° e". Returns NaN when invalid. */
    static float parseOffset(String text) {
        if (text == null) return Float.NaN;
        String value = text.trim().toUpperCase(Locale.US).replace("°", "").replace(" ", "");
        if (value.isEmpty()) return Float.NaN;
        float sign = 1f;
        boolean letter = false;
        if (value.endsWith("E")) { letter = true; value = value.substring(0, value.length() - 1); }
        else if (value.endsWith("W")) { letter = true; sign = -1f; value = value.substring(0, value.length() - 1); }
        // Plain numbers only (Float.parseFloat would also take "NaN", "12d" or hex). A minus with a letter, like
        // "-4W", is ambiguous.
        if (!value.matches("[+-]?(\\d{1,3}(\\.\\d{0,3})?|\\.\\d{1,3})")) return Float.NaN;
        if (letter && value.startsWith("-")) return Float.NaN;
        float result = sign * Float.parseFloat(value);
        return validDeclination(result) ? result : Float.NaN;
    }
}
