package app.inairos.toolkit;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Fail closed for missing, truncated or malformed numeric WM inventory. */
final class NativePopupWindowInventory {
    private static final int MAX_BYTES = 262144;
    private static final Pattern RECORD = Pattern.compile("mDisplayId=(\\d+)(?=\\s|$)");
    /** API29-compatible read; a full/truncated buffer never proves an empty host. */
    static int readCount(InputStream stream, int hostDisplay) throws IOException {
        ByteArrayOutputStream records = new ByteArrayOutputStream(8192);
        byte[] buffer = new byte[8192];
        while (records.size() < MAX_BYTES) {
            int read = stream.read(buffer, 0, Math.min(buffer.length, MAX_BYTES - records.size()));
            if (read < 0)
                return count(new String(records.toByteArray(), StandardCharsets.UTF_8), hostDisplay);
            if (read == 0) throw new IOException("Window inventory read made no progress");
            records.write(buffer, 0, read);
        }
        return -1;
    }
    static int count(String records, int hostDisplay) {
        if (records == null || records.length() >= MAX_BYTES || hostDisplay <= 2) return -1;
        Matcher matcher = RECORD.matcher(records);
        int all = 0, nativeWindows = 0, markers = 0, start = 0;
        while ((start = records.indexOf("mDisplayId=", start)) >= 0) {
            markers++;
            start += 11;
        }
        while (matcher.find()) {
            if (++all > 2048) return -1;
            try { if (Integer.parseInt(matcher.group(1)) == hostDisplay) nativeWindows++; }
            catch (NumberFormatException invalid) { return -1; }
        }
        return all == 0 || markers != all ? -1 : nativeWindows;
    }
}
