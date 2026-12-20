package app.inairos.toolkit;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * The USB IR blaster's wire format (one maker's family of USB-C blasters), written from a public description of its
 * reverse-engineered protocol: no code copied. Pure: no USB here. Durations are microseconds, mark first.
 */
final class IrCodec {
    private IrCodec() {}

    static final int VENDOR = 0x045C;
    /** The family's product IDs that use these commands; the handshake confirms each one. */
    static final int[] PRODUCTS = {0x02AA, 0x014A, 0x0134, 0x0195, 0x0184, 0x0130, 0x0189, 0x018F, 0x0131, 0x0132, 0x0133};
    /** The one model this was tested with on a Pod. */
    static final int TESTED_PRODUCT = 0x0132;
    static final byte[] HELLO = fill(0xFC), ACK = fill(0xFA), LEARN = fill(0xFE), STOP = fill(0xFD);
    /** Variants: D226 adds Huffman to the payload, D552 sends the compressed pulses as they are. */
    static final int D226 = 226, D552 = 552;
    static final int CARRIER = 38000;
    /** Codes longer than this aren't remote buttons. */
    static final int MAX_DURATIONS = 1024;

    static boolean supported(int vendor, int product) {
        if (vendor != VENDOR) return false;
        for (int p : PRODUCTS) if (p == product) return true;
        return false;
    }

    static byte[] fill(int b) { return new byte[]{(byte) b, (byte) b, (byte) b, (byte) b}; }

    static boolean startsWith(byte[] data, int length, byte[] head) {
        if (length < head.length) return false;
        for (int i = 0; i < head.length; i++) if (data[i] != head[i]) return false;
        return true;
    }

    /** The variant from the handshake reply's bytes 4 and 5, else from the product ID. */
    static int variant(byte[] reply, int length, int product) {
        if (length >= 6) {
            int hi = reply[4] & 0xFF, lo = reply[5] & 0xFF;
            if (hi == 0x70 && lo == 0x01) return D552;
            if (hi == 0x02 && lo == 0xAA) return D226;
        }
        return product == 0x02AA ? D226 : D552;
    }

    // ----- Learn: the device's capture -----

    /** Durations from a capture: each byte below 0xFF is 16 us units plus any carry; 0xFF adds 4080 us to the next. */
    static int[] parseLearn(byte[] data, int length) {
        if (data == null || length <= 0 || length > data.length) return new int[0];
        List<Integer> out = new ArrayList<>();
        int carry = 0;
        for (int i = 0; i < length && i < data.length; i++) {
            int v = data[i] & 0xFF;
            if (v < 0xFF) {
                out.add(v * 16 + carry);
                carry = 0;
            } else {
                carry += 0xFF0;
            }
        }
        // A dangling extension has no duration. Never silently truncate a learned signal.
        return carry != 0 ? new int[0] : normalize(toArray(out));
    }

    /**
     * Drops the near-zero pieces some captures carry (a 0 or 16 us mark or space between two real ones): a short piece
     * and the one after it are added to the one before, so marks and spaces still alternate. Leading short pieces go.
     */
    static int[] normalize(int[] d) {
        List<Integer> out = new ArrayList<>();
        int i = 0;
        while (i < d.length && d[i] < 80) i++;
        if (i % 2 == 1) i++;  // Keep starting on a mark
        for (; i < d.length; i++) {
            int v = Math.max(0, d[i]);
            if (v < 80 && !out.isEmpty()) {
                int next = i + 1 < d.length ? Math.max(0, d[i + 1]) : 0;
                out.set(out.size() - 1, out.get(out.size() - 1) + v + next);
                i++;
                continue;
            }
            out.add(v);
        }
        if (out.size() > MAX_DURATIONS) return new int[0];
        return toArray(out);
    }

    private static int[] toArray(List<Integer> list) {
        int[] r = new int[list.size()];
        for (int i = 0; i < r.length; i++) r[i] = list.get(i);
        return r;
    }

    /** Total time of a code, microseconds. */
    static long length(int[] d) {
        long t = 0;
        for (int v : d) t += v;
        return t;
    }

    // ----- Send: pulse compression, Huffman, framing -----

    /** One value: up to 2032 us as one byte in 16 us units; above that, 7-bit groups of the microseconds, low first. */
    static void compressValue(int v, ByteArrayOutputStream out) {
        if (v <= 2032) {
            int q = v == 0 || v == 1 ? v : (int) (v / 16.0 + 0.5);
            out.write(q & 0xFF);
            return;
        }
        int x = v;
        while (true) {
            int b = x & 0x7F;
            x >>>= 7;
            if (x != 0) b |= 0x80;
            if ((b & 0xFF) == 0xFF) b = 0xFE;
            out.write(b & 0xFF);
            if (x == 0) break;
        }
    }

    private record Pair(int on, int off) {}

    /** Mark/space pairs; the two most common (first seen wins ties) become 00 and 01, the rest are written out. */
    static byte[] compressPulses(int[] durations) {
        if (durations.length == 0) return new byte[0];
        List<Pair> pulses = new ArrayList<>();
        for (int i = 0; i < durations.length; i += 2) {
            int on = Math.max(0, durations[i]);
            int off = i + 1 < durations.length ? Math.max(0, durations[i + 1]) : 10000;
            pulses.add(new Pair(on, off));
        }
        Map<Pair, Integer> counts = new LinkedHashMap<>();
        for (Pair p : pulses) counts.merge(p, 1, Integer::sum);
        List<Map.Entry<Pair, Integer>> ranked = new ArrayList<>(counts.entrySet());
        ranked.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        List<Pair> top = new ArrayList<>();
        top.add(ranked.get(0).getKey());
        top.add(ranked.size() > 1 ? ranked.get(1).getKey() : ranked.get(0).getKey());
        top.sort(Comparator.comparingInt(p -> p.on() + p.off()));
        Pair pair0 = top.get(0), pair1 = top.get(1);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        compressValue(pair1.on(), out);
        compressValue(pair1.off(), out);
        compressValue(pair0.on(), out);
        compressValue(pair0.off(), out);
        out.write(0xFF);
        out.write(0xFF);
        out.write(0xFF);
        for (Pair p : pulses) {
            if (p.equals(pair0)) out.write(0x00);
            else if (p.equals(pair1)) out.write(0x01);
            else {
                compressValue(p.on(), out);
                compressValue(p.off(), out);
            }
        }
        return out.toByteArray();
    }

    private static final class Node {
        final int symbol;
        final long weight;
        final Node left, right;
        Node(int symbol, long weight) { this.symbol = symbol; this.weight = weight; this.left = null; this.right = null; }
        Node(Node left, Node right) { this.symbol = -1; this.weight = left.weight + right.weight; this.left = left; this.right = right; }
    }

    /** Huffman as the device rebuilds it: a priority queue by weight, leaves offered in symbol order. */
    static byte[] huffman(byte[] data) {
        long[] freq = new long[256];
        for (byte b : data) freq[b & 0xFF]++;
        PriorityQueue<Node> queue = new PriorityQueue<>(Comparator.comparingLong(n -> n.weight));
        int symbols = 0;
        for (int s = 0; s < 256; s++) {
            if (freq[s] > 0) {
                queue.offer(new Node(s, freq[s]));
                symbols++;
            }
        }
        String[] codes = new String[256];
        if (queue.size() == 1) {
            codes[queue.peek().symbol] = "0";
        } else if (!queue.isEmpty()) {
            while (queue.size() > 1) queue.offer(new Node(queue.poll(), queue.poll()));
            assign(queue.poll(), "", codes);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write((symbols >> 8) & 0xFF);
        out.write(symbols & 0xFF);
        for (int s = 0; s < 256; s++) {
            if (freq[s] == 0) continue;
            out.write(s);
            out.write((int) (freq[s] >> 8) & 0xFF);
            out.write((int) freq[s] & 0xFF);
        }
        StringBuilder bits = new StringBuilder();
        for (byte b : data) bits.append(codes[b & 0xFF]);
        int pad = (8 - bits.length() % 8) % 8;
        for (int i = 0; i < pad; i++) bits.append('0');
        out.write(pad & 0xFF);
        for (int i = 0; i < bits.length(); i += 8) out.write(Integer.parseInt(bits.substring(i, i + 8), 2));
        return out.toByteArray();
    }

    private static void assign(Node node, String code, String[] codes) {
        if (node.left == null) {
            codes[node.symbol] = code.isEmpty() ? "0" : code;
            return;
        }
        assign(node.left, code + "0", codes);
        assign(node.right, code + "1", codes);
    }

    /** Bits reversed, then inverted. */
    static int mangle(int v) {
        int value = v & 0xFF, r = 0;
        for (int i = 0; i < 8; i++) {
            r = (r << 1) | (value & 1);
            value >>= 1;
        }
        return (~r) & 0xFF;
    }

    /** The whole message: FF x4, the carrier, the payload length, then the payload. */
    static byte[] message(int[] durations, int carrierHz, int variant) {
        byte[] compressed = compressPulses(durations);
        byte[] payload = variant == D226 ? huffman(compressed) : compressed;
        int f = carrierHz + 0x7FFFF;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 0; i < 4; i++) out.write(0xFF);
        out.write(mangle(f >> 8));
        out.write(mangle(f >> 16));
        out.write(mangle(f));
        out.write(mangle(payload.length >> 8));
        out.write(mangle(payload.length));
        out.write(payload, 0, payload.length);
        return out.toByteArray();
    }

    /** 62-byte chunks; a full chunk gets a checksum byte (63 bytes), a shorter last one doesn't. */
    static List<byte[]> frames(byte[] message) {
        List<byte[]> frames = new ArrayList<>();
        for (int i = 0; i < message.length; i += 62) {
            int n = Math.min(62, message.length - i);
            byte[] frame = new byte[n == 62 ? 63 : n];
            System.arraycopy(message, i, frame, 0, n);
            if (n == 62) {
                int s = 0;
                for (int k = 0; k < 62; k++) s += frame[k] & 0xFF;
                frame[62] = (byte) mangle((s & 0xF0) | ((s >> 8) & 0x0F));
            }
            frames.add(frame);
        }
        return frames;
    }

    // ----- Naming a learned code -----

    /** "NEC 04·08", "Samsung 07·02" or "" for other codes; for the app's details only. */
    static String describe(int[] d) {
        String s = bits(d, 9000, 4500, "NEC");
        if (!s.isEmpty()) return s;
        return bits(d, 4500, 4500, "Samsung");
    }

    private static String bits(int[] d, int leadMark, int leadSpace, String name) {
        if (d.length < 67 || !near(d[0], leadMark, .25) || !near(d[1], leadSpace, .25)) return "";
        long value = 0;
        for (int i = 0; i < 32; i++) {
            int mark = d[2 + 2 * i], space = d[3 + 2 * i];
            if (!near(mark, 560, .45)) return "";
            boolean one = near(space, 1690, .35);
            if (!one && !near(space, 560, .45)) return "";
            if (one) value |= 1L << i;
        }
        int address = (int) (value & 0xFF), command = (int) ((value >> 16) & 0xFF);
        return String.format("%s %02X·%02X", name, address, command);
    }

    private static boolean near(int value, int target, double share) {
        return Math.abs(value - target) <= target * share;
    }

    // ----- Stored form -----

    /** Durations as text in 16 us steps, comma-separated: small enough for preferences and backups. */
    static String store(int[] d) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < d.length; i++) {
            if (i > 0) s.append(',');
            s.append(Math.max(1, Math.round(d[i] / 16f)));
        }
        return s.toString();
    }

    /** The stored form back, or null when it isn't one (empty, too long, not numbers, out of range). */
    static int[] load(String s) {
        if (s == null || s.isEmpty() || s.length() > 8 * MAX_DURATIONS) return null;
        String[] parts = s.split(",", -1);
        if (parts.length < 2 || parts.length > MAX_DURATIONS) return null;
        int[] d = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].isEmpty() || parts[i].length() > 5) return null;
            int v;
            try {
                v = Integer.parseInt(parts[i]);
            } catch (NumberFormatException e) {
                return null;
            }
            if (v < 1 || v > 20000) return null;  // 16 us to 320 ms
            d[i] = v * 16;
        }
        return d;
    }
}
