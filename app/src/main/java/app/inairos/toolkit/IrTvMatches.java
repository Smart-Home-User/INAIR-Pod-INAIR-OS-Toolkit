package app.inairos.toolkit;

import java.util.Arrays;
import java.util.Map;

/** Compare recordings locally. The decoded address never replaces the catalog waveform on send. */
final class IrTvMatches {
    private IrTvMatches() {}
    record Source(String label, String path, String revision) {}
    record Signal(boolean samsung, int address, int command, int[] original) {
        Signal(boolean samsung, int address, int command) { this(samsung, address, command, null); }
        static Signal from(int[] d) {
            Signal known = decode(d);
            return known == null ? new Signal(false, -1, -1, d)
                    : new Signal(known.samsung, known.address, known.command, d);
        }
        @Override public int hashCode() {
            return address < 0 ? Arrays.hashCode(original) : (samsung ? 1 << 24 : 0) | address << 8 | command;
        }
        @Override public boolean equals(Object o) {
            return o instanceof Signal s && address == s.address && command == s.command && samsung == s.samsung
                    && (address >= 0 || Arrays.equals(original, s.original));
        }
        boolean resembles(Signal other) {
            if (equals(other)) return true;
            if (address >= 0 || other.address >= 0) return false;
            int[] a = original, b = other.original;
            if (a.length != b.length || a.length < 12) return false;
            for (int i=0; i<a.length; i++) {
                if (i == a.length-1 && a[i] > 8000 && b[i] > 8000) continue;
                if (Math.abs(a[i]-b[i]) > Math.max(85, a[i]/5)) return false;
            }
            return true;
        }
        int[] pulses() {
            if (original != null) return original;
            int[] d = new int[68];
            d[0] = samsung ? 4500 : 9000;
            d[1] = 4500;
            int word = address | (command << 16) | ((255 - command) << 24);
            for (int bit = 0; bit < 32; bit++) {
                d[2 + bit * 2] = 560;
                d[3 + bit * 2] = ((word >>> bit) & 1) == 1 ? 1690 : 560;
            }
            d[66] = 560;
            d[67] = 40000;
            return d;
        }
    }

    /** Ignore incomplete bursts and reject recordings that mix different complete commands. */
    static Signal decode(int[] d) {
        if (d == null) return null;
        Signal found = null;
        for (int i = 0; i + 66 < d.length; i += 2) {
            if (i > 0 && d[i - 1] < 8000) continue;
            boolean samsung = near(d[i], 4500, 1000);
            if ((!samsung && !near(d[i], 9000, 1800)) || !near(d[i + 1], 4500, 1000)
                    || !near(d[i + 66], 560, 240) || (i + 67 < d.length && d[i + 67] < 5000)) continue;
            int word = 0;
            boolean ok = true;
            for (int bit = 0; bit < 32; bit++) {
                int space = d[i + 3 + bit * 2];
                if (!near(d[i + 2 + bit * 2], 560, 240)) { ok = false; break; }
                if (near(space, 1690, 490)) word |= 1 << bit;
                else if (!near(space, 560, 240)) { ok = false; break; }
            }
            if (!ok || (samsung && (word & 255) != ((word >>> 8) & 255))) continue;
            int cmd = (word >>> 16) & 255;
            if (cmd + (word >>> 24) != 255) continue;
            Signal next = new Signal(samsung, word & 65535, cmd);
            if (found != null && !found.equals(next)) return null;
            found = next;
        }
        return found;
    }

    private static boolean near(int n, int target, int tolerance) {
        return n >= target - tolerance && n <= target + tolerance;
    }

    record Profile(Source source, Map<String, Signal> buttons) {
        int score(Map<String, Signal> learned) {
            int count = 0;
            for (Map.Entry<String, Signal> item : learned.entrySet()) {
                Signal s = buttons.get(item.getKey());
                if (s == null) continue;
                if (!s.resembles(item.getValue())) return 0;
                count++;
            }
            return count;
        }
    }

}
