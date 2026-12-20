package app.inairos.toolkit;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Bounded Java adaptation of IRext core (MIT). Only used on the SHA-256 pinned release. */
final class IrExtDecoder {
    private final byte[] data;
    private final int[] starts = new int[20], counts = new int[20];
    private final int fields, count, width, stride, keys;
    private int[] pulses = new int[144];
    private int size;

    private static void require(boolean ok) {
        if (!ok) throw new IllegalArgumentException("Unsupported IRext profile");
    }
    private int u(int pos) { return data[pos] & 255; }
    private int word(int pos) { return u(pos) | u(pos+1) << 8; }

    IrExtDecoder(byte[] bytes, boolean hex) {
        data = bytes;
        int types = hex ? 20 : 8;
        int pos = 20 + types;
        for (int i=0; i<types; i++) {
            starts[i] = pos;
            counts[i] = u(20+i);
            pos += counts[i]*5;
        }
        require(counts[3] == 1 && counts[4] == 1);
        width = hex ? 4 : counts[6] == 0 && counts[7] == 0 ? 1 : 2;
        count = u(pos++);
        fields = pos;
        pos += 4*count;
        require(word(pos) == 0x7269 && word(pos+2) == 0x6164);
        stride = u(pos+4);
        keys = pos+5;
        require(stride > 0);
    }

    private void append(int duration) {
        require(duration > 0 && duration <= 320000 && size < IrCodec.MAX_DURATIONS);
        if (size == pulses.length) pulses = Arrays.copyOf(pulses, size*2);
        pulses[size++] = duration;
    }
    private void level(boolean mark, int us) {
        if (us == 0 || size == 0 && !mark) return;
        if (mark == ((size & 1) == 0)) append(us);
        else {
            pulses[size-1] += us;
            require(pulses[size-1] <= 320000);
        }
    }
    private void emit(int type) {
        require(type < counts.length && counts[type] > 0);
        int n = type == 5 ? 1 : counts[type];
        for (int k=0; k<n; k++) {
            int offset = starts[type]+k*5, mark = word(offset+1), gap = word(offset+3);
            boolean inverse = u(offset) == 1;
            if (inverse) level(false, gap);
            level(true, mark);
            if (!inverse) level(false, gap);
        }
    }
    private int[] finish() {
        require(size >= 5);
        if ((size & 1) != 0) append(40000);
        return Arrays.copyOf(pulses, size);
    }

    int[] button(int index) {
        int base = keys + index*stride;
        if (base + stride > data.length) return null;
        boolean blank = true;
        for (int i=0; i<stride; i++) if (u(base+i) != 0) blank = false;
        if (blank) return null; // Zero-filled absent key slots must not turn into commands.
        size = 0;
        for (int i=0; i<count; i++) {
            int at = fields + 4*i, bits = u(at), group = u(at+3);
            if (bits == 1) { emit(group); continue; }
            require(group >= 1 && group <= stride && bits <= 8 && bits % width == 0);
            int key = u(base+group-1) ^ (u(at+2) == 1 ? 255 : 0);
            for (int k=0; k<bits; k+=width) {
                int shift = u(at+1)==0 ? k : bits-width-k;
                int symbol = (key >>> shift) & ((1 << width)-1);
                emit(symbol == 0 ? 4 : symbol == 1 ? 3 : 4+symbol);
            }
        }
        return finish();
    }

    // AC data contains whole appliance states. Offer only fixed defaults with explicit Power
    // segments. Never infer a temperature or silently ignore checksums or function overrides.
    private IrExtDecoder(byte[] bytes) {
        data = bytes;
        fields = count = width = stride = keys = 0;
    }
    static int[][] acPower(byte[] data) {
        return new IrExtDecoder(data).fixedPower();
    }
    private int[][] fixedPower() {
        require(u(0) == 29);
        String[] tag = new String[29];
        int end = data.length;
        for (int i=28; i>=0; i--) {
            int off = word(1+2*i);
            if (off == 65535) continue;
            int start = 59+off;
            require(start <= end);
            tag[i] = new String(data, start, end-start, StandardCharsets.US_ASCII);
            end = start;
        }
        if (tag[13]!=null || tag[14]!=null || tag[15]!=null || tag[20]!=null
                || tag[7]==null || tag[8]==null || tag[0]==null || tag[1]==null || tag[2]==null) return null;
        int[] initial = hex(tag[8]), changes = hex(tag[7]);
        require(initial.length == initial[0]+1);
        int[][] pair = new int[2][];
        int at = 0;
        for (int action=0; action<2; action++) {
            int[] frame = Arrays.copyOfRange(initial,1,initial.length);
            int length = changes[at++];
            require(length % 2 == 0);
            for (int i=0; i<length; i+=2) {
                int offset = changes[at++];
                frame[offset] = changes[at++];
            }
            pair[action] = frame(tag,frame);
        }
        return at == changes.length && !Arrays.equals(pair[0], pair[1]) ? pair : null;
    }
    private static int[] hex(String s) {
        require(s.length() % 2 == 0);
        int[] out = new int[s.length()/2];
        for (int i=0;i<out.length;i++) out[i]=Integer.parseInt(s.substring(2*i,2*i+2),16);
        return out;
    }
    private void times(String values) {
        for (String v : values.split(",")) append(Integer.parseInt(v));
    }
    private int[] frame(String[] tag, int[] frame) {
        int[] bits = new int[frame.length];
        Arrays.fill(bits,8);
        if (tag[28] != null) for (String spec: tag[28].split("\\|")) {
            String[] parts = spec.split("&");
            int pos = Integer.parseInt(parts[0]);
            bits[pos == -1 ? bits.length-1 : pos] = Integer.parseInt(parts[1]);
        }
        String[] gaps = new String[frame.length+1];
        if (tag[3]!=null) for (String spec: tag[3].split("\\|")) {
            String[] parts = spec.split("&");
            int pos = Integer.parseInt(parts[0]);
            require(pos >= -1 && pos < frame.length && gaps[pos+1]==null);
            gaps[pos+1] = parts[1];
        }
        int repeats = tag[27]==null ? 1 : Integer.parseInt(tag[27]);
        require(repeats >= 1 && repeats <= 3);
        size = 0;
        boolean little = "1".equals(tag[5]);
        for (int n=0; n<repeats; n++) {
            times(tag[0]);
            for (int i=0; i<frame.length; i++) {
                require(bits[i] > 0 && bits[i] <= 8);
                for (int bit=0; bit<bits[i]; bit++) {
                    int mask = 1 << (little ? bit : bits[i]-1-bit);
                    times(tag[(frame[i] & mask) == 0 ? 1 : 2]);
                }
                if (gaps[i+1]!=null) times(gaps[i+1]);
            }
            if (!"1".equals(tag[6])) append(Integer.parseInt(tag[2].split(",")[0]));
            if (gaps[0]!=null) times(gaps[0]);
            require(n == repeats-1 || (size & 1)==0);
        }
        return finish();
    }
}
