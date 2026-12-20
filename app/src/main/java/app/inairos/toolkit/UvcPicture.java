package app.inairos.toolkit;

import java.util.ArrayList;
import java.util.List;

/**
 * Picture controls of a UVC camera's processing unit that the USB Camera page offers:
 * brightness, contrast, gamma, gain and backlight compensation. Holds what the camera reported
 * (range, step, default, current) and the request fields to read or set each one. Pure; the
 * controller does the USB transfers.
 */
final class UvcPicture {
    static final int SET_CUR = 0x01, GET_CUR = 0x81, GET_MIN = 0x82, GET_MAX = 0x83, GET_RES = 0x84, GET_DEF = 0x87;

    /** A control: its UVC selector, its bmControls bit and whether its 2-byte value is signed. */
    record Kind(int selector, int bit, String label, boolean signed) {}

    static final List<Kind> KINDS = List.of(
            new Kind(0x02, 0, "Brightness", true),
            new Kind(0x03, 1, "Contrast", false),
            new Kind(0x09, 5, "Gamma", false),
            new Kind(0x04, 9, "Gain", false),
            new Kind(0x01, 8, "Backlight compensation", false));

    /** What the camera reported for one control. */
    static final class Control {
        final Kind kind;
        final int min, max, step, def;
        /** The camera's own resolution (smallest change it takes). */
        final int res;
        int value;

        Control(Kind kind, int min, int max, int resolution, int def, int value) {
            this.kind = kind;
            this.min = min;
            this.max = max;
            this.def = clamp(def);
            this.value = clamp(value);
            int range = max - min, res = Math.max(1, resolution);
            this.res = res;
            // About 16 taps from one end to the other, in whole steps of the camera's own resolution.
            this.step = range <= 16 ? res : Math.max(res, Math.round(range / 16f / res) * res);
        }

        int clamp(int v) { return Math.max(min, Math.min(max, v)); }
        /** The value one step down (-1) or up (+1). */
        int stepped(int direction) { return clamp(value + Integer.signum(direction) * step); }
        float fraction() { return max == min ? 0f : (value - min) / (float) (max - min); }
        /**
         * The value at a point along the bar (0 left end, 1 right end), in whole steps of the
         * camera's resolution counted from min; the ends are min and max exactly.
         */
        int at(float fraction) {
            if (!Float.isFinite(fraction) || fraction <= 0f) return min;
            if (fraction >= 1f) return max;
            return clamp(min + Math.round(fraction * (max - min) / res) * res);
        }

        /** Small ranges show the camera's number; larger ones a percentage. */
        String text() {
            if (min == 0 && max == 1) return value == 0 ? "Off" : "On";
            if (max - min <= 10) return min == 0 ? value + " of " + max : String.valueOf(value);
            return Math.round(fraction() * 100f) + "%";
        }
    }

    /** The offered kinds a processing unit with these bmControls bits supports. */
    static List<Kind> supported(long processingControls) {
        List<Kind> kinds = new ArrayList<>();
        for (Kind kind : KINDS) if ((processingControls >> kind.bit & 1L) != 0) kinds.add(kind);
        return kinds;
    }

    /** A usable control from the camera's GET_MIN/MAX/RES/DEF/CUR replies, or null. */
    static Control control(Kind kind, int min, int max, int resolution, int def, int value) {
        if (min >= max || resolution < 0) return null;
        return new Control(kind, min, max, resolution, def, value);
    }

    /** A 2-byte little-endian reply as this kind reads it. */
    static int decode(Kind kind, byte[] data) {
        int raw = (data[0] & 0xff) | (data[1] & 0xff) << 8;
        return kind.signed ? (short) raw : raw;
    }

    static byte[] encode(int value) { return new byte[]{(byte) value, (byte) (value >> 8)}; }

    /** wValue and wIndex of a request for {@code kind} on processing unit {@code unit}. */
    static int value(Kind kind) { return kind.selector << 8; }
    static int index(int unit, int controlInterface) { return (unit & 0xff) << 8 | (controlInterface & 0xff); }

    private UvcPicture() {}
}
