package app.inairos.toolkit;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * The AnyMote Home IR hub's learned-code layout (pure). Byte 0 is the carrier the hub measured, in 250 Hz steps; then
 * durations in carrier cycles, mark first. A value under 128 is one byte; a larger one is two bytes, p (0x80-0xFF)
 * then q (0-0x7F), meaning (256 - p) * 128 + q. A zero value ends the code. The hub's own learned codes end with the
 * stop mark, about 33 ms of silence and one short mark. Read from the hub's own codes, lined up with the USB blaster's
 * recording of the same button; Toolkit stores codes in microseconds (IrCodec), so either device can send any code.
 */
final class HubCodes {
    private HubCodes() {}

    /** Default for recordings without a measured carrier, in 250 Hz steps. */
    static final int CARRIER_38K = 152;
    /** The hub's own codes end ~33 ms after the stop mark, then a short mark (20 cycles). */
    static final int END_SILENCE_CYCLES = 1268, END_MARK_CYCLES = 20, MAX_VALUE = 16511;

    /** Carrier step, durations in cycles (up to the first zero), and whether only zeros follow it. */
    record Parsed(int carrier, int[] cycles, boolean cleanEnd) {}

    static Parsed parse(byte[] code) {
        if (code == null || code.length < 3) return null;
        int carrier = code[0] & 0xFF;
        if (carrier == 0) return null;
        List<Integer> values = new ArrayList<>();
        int i = 1;
        boolean terminated = false;
        while (i < code.length) {
            int b = code[i] & 0xFF, v;
            if (b >= 0x80) {
                if (i + 1 >= code.length || (code[i + 1] & 0x80) != 0) return null;
                v = (256 - b) * 128 + (code[i + 1] & 0x7F);
                i += 2;
            } else {
                v = b;
                i++;
            }
            if (v == 0) { terminated = true; break; }
            values.add(v);
        }
        boolean clean = terminated;
        for (; i < code.length; i++) if (code[i] != 0) clean = false;
        int[] cycles = new int[values.size()];
        for (int k = 0; k < cycles.length; k++) cycles[k] = values.get(k);
        return new Parsed(carrier, cycles, clean);
    }

    static byte[] build(int carrier, int[] cycles) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(carrier & 0xFF);
        for (int v : cycles) {
            int c = Math.max(1, Math.min(MAX_VALUE, v));
            if (c < 128) {
                out.write(c);
            } else {
                out.write(256 - (c >> 7));
                out.write(c & 0x7F);
            }
        }
        out.write(0);
        out.write(0);
        return out.toByteArray();
    }

    /**
     * Why a hub recording can't be used, or null when it's clean. The hub sometimes records a burst before the
     * code, splits a later leader, or stops partway (a zero inside): a device ignores those, so learn again.
     */
    static String damage(Parsed p) {
        if (p == null || p.cycles().length < 4) return "too short";
        if (!p.cleanEnd()) return "stops early";
        int[] c = p.cycles();
        for (int k = 2; k + 1 < c.length; k += 2) {
            // A long gap followed by a long mark is a later frame's leader; its space must be long too.
            if (c[k - 1] >= 128 && c[k] >= 100 && c[k + 1] < 128) return "a later leader is broken";
        }
        long first = micros(p.carrier(), c[0]);
        if (first > 20_000L) return "stray signal before the code";
        return null;
    }

    static long micros(int carrier, int cycles) {
        return carrier <= 0 ? 0L : Math.round(cycles * 4000.0 / carrier);
    }

    /**
     * A clean hub recording as Toolkit's stored durations (microseconds, mark first, ending with a space): the hub's
     * trailing short mark after the final silence is dropped. Null when it's damaged.
     */
    static int[] toMicros(byte[] code) {
        Parsed p = parse(code);
        if (damage(p) != null) return null;
        int[] c = p.cycles();
        int n = c.length;
        if (n % 2 == 1 && n >= 3 && micros(p.carrier(), c[n - 2]) >= 20_000L) n--;  // ..., silence, short mark
        int[] out = new int[n % 2 == 1 ? n + 1 : n];
        for (int k = 0; k < n; k++) out[k] = (int) Math.min(Integer.MAX_VALUE, micros(p.carrier(), c[k]));
        if (out.length > n) out[n] = 40_000;  // ends on a mark: add the space after it
        return out;
    }

    /**
     * Stored durations (microseconds, mark first) as hub bytes at the recorded or default carrier, ending like the hub's own codes: the final
     * silence capped at ~33 ms, then the short mark, then the end.
     */
    static byte[] fromMicros(int[] micros) { return fromMicros(micros, 38000); }

    static byte[] fromMicros(int[] micros, int hz) {
        int carrier = hz >= 30_000 && hz <= 60_000 && hz % 250 == 0 ? hz / 250 : CARRIER_38K;
        if (micros == null || micros.length < 2) return null;
        int n = micros.length % 2 == 0 ? micros.length - 1 : micros.length;  // up to the last mark
        int[] cycles = new int[n + 2];
        for (int k = 0; k < n; k++) cycles[k] = (int) Math.max(1, Math.round(micros[k] * (double) carrier / 4000.0));
        int silence = micros.length % 2 == 0
                ? (int) Math.round(micros[micros.length - 1] * (double) carrier / 4000.0) : END_SILENCE_CYCLES;
        cycles[n] = Math.max(1, Math.min(END_SILENCE_CYCLES, silence));
        cycles[n + 1] = END_MARK_CYCLES;
        return build(carrier, cycles);
    }
}
