package app.inairos.toolkit;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The varint and byte-string fields used by the bounded Cast authentication messages. */
final class CastProto {
    static final int MAX_FRAME = 65536;
    private record Field(int id, byte[] bytes, long number) {}
    private final List<Field> fields = new ArrayList<>();

    CastProto(byte[] message) throws IOException {
        if (message.length > MAX_FRAME) throw invalid();
        int[] cursor = {0};
        while (cursor[0] < message.length) {
            long tag = varint(message, cursor);
            if (tag < 8 || tag > Integer.MAX_VALUE || fields.size() >= 4096) throw invalid();
            int id = (int) tag >>> 3;
            switch ((int) tag & 7) {
                case 0 -> fields.add(new Field(id, null, varint(message, cursor)));
                case 2 -> {
                    long length = varint(message, cursor);
                    if (length < 0 || length > message.length - cursor[0]) throw invalid();
                    int end = cursor[0] + (int) length;
                    fields.add(new Field(id, Arrays.copyOfRange(message, cursor[0], end), 0));
                    cursor[0] = end;
                }
                default -> throw invalid();
            }
        }
    }

    private static long varint(byte[] message, int[] cursor) throws IOException {
        long value = 0;
        for (int shift = 0; shift <= 63 && cursor[0] < message.length; shift += 7) {
            int part = message[cursor[0]++] & 255;
            if (shift == 63 && part > 1) throw invalid();
            value |= (long) (part & 127) << shift;
            if ((part & 128) == 0) return value;
        }
        throw invalid();
    }

    private Field single(int id) throws IOException {
        Field result = null;
        for (Field f : fields) if (f.id == id) {
            if (result != null) throw invalid();
            result = f;
        }
        return result;
    }

    long number(int id, long fallback) throws IOException {
        Field f = single(id);
        if (f == null) return fallback;
        if (f.bytes != null) throw invalid();
        return f.number;
    }

    byte[] optional(int id) throws IOException {
        Field f = single(id);
        if (f != null && f.bytes == null) throw invalid();
        return f == null ? null : f.bytes;
    }

    byte[] bytes(int id) throws IOException {
        byte[] value = optional(id);
        if (value == null || value.length == 0) throw invalid();
        return value;
    }

    List<byte[]> repeated(int id, int limit) throws IOException {
        List<byte[]> result = new ArrayList<>();
        for (Field f : fields) if (f.id == id) {
            if (f.bytes == null || result.size() == limit) throw invalid();
            result.add(f.bytes);
        }
        return result;
    }

    String text(int id) throws IOException { return new String(bytes(id), StandardCharsets.UTF_8); }

    static void put(ByteArrayOutputStream out, int id, byte[] value) {
        CastWire.number(out, id * 8 + 2);
        CastWire.number(out, value.length);
        out.write(value, 0, value.length);
    }

    static IOException invalid() { return new IOException("Invalid Cast authentication response"); }
}

