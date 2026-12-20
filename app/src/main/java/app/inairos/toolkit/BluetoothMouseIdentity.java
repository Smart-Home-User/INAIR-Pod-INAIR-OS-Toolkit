package app.inairos.toolkit;

import android.os.Build;
import android.os.Looper;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Private-candidate identity resolver. Reads one public firmware file as the ordinary app.
 * Configuration is not active native-stack evidence, vendor allocation, or HOGP qualification.
 */
final class BluetoothMouseIdentity {
    static final String PUBLIC_FILE = "/system/etc/bluetooth/bt_did.conf";
    static final String TESTED_FINGERPRINT =
            "INAIR/Pod/Pod:14/DP2_v3.10_2011_20260722/js.20241202.122207:user/release-keys";
    static final int MAX_BYTES = 8192;
    private static final Pattern SECTION = Pattern.compile("\\[([A-Za-z0-9_ -]{1,64})\\]");
    private static final Pattern KEY_VALUE = Pattern.compile("([A-Za-z][A-Za-z0-9_]{0,63})\\s*=\\s*(.*)");
    private static final Pattern NUMBER = Pattern.compile("(?:0[xX][0-9a-fA-F]{1,4}|[0-9]{1,5})");
    private static final String[] FIELDS = {"vendorId", "vendorIdSource", "productId", "version"};

    static final class Result {
        final byte[] pnp;
        final boolean inferred;
        /** Fixed label only; no file contents, URLs, system exception text or private identifiers. */
        final String reason;
        private Result(byte[] pnp, boolean inferred, String reason) {
            this.pnp = pnp == null ? null : pnp.clone();
            this.inferred = inferred; this.reason = reason;
        }
    }

    private BluetoothMouseIdentity() {}

    /** Worker only. No privileged fallback, alternative path, retry, shell, or private config read. */
    static Result read() {
        if (Looper.myLooper() == Looper.getMainLooper()) return failure("worker_required");
        if (!testedFirmware(Build.MODEL, Build.VERSION.SDK_INT, Build.FINGERPRINT))
            return failure("unsupported_firmware");
        try {
            File file = new File(PUBLIC_FILE);
            if (!PUBLIC_FILE.equals(file.getCanonicalPath())) return failure("public_path_changed");
            if (!file.isFile()) return failure("unreadable_public_config");
            try (FileInputStream input = new FileInputStream(file)) {
                long size = input.getChannel().size();
                Result result = readBounded(input, size, Build.MODEL, Build.VERSION.SDK_INT, Build.FINGERPRINT);
                // Detect a changed/growing file without reading an 8193rd byte.
                if (input.getChannel().size() != size) return failure("changed_public_config");
                return result;
            }
        } catch (IOException | SecurityException ignored) {
            return failure("unreadable_public_config");
        }
    }

    /** Exact-length bounded reader, separated only for host tests. Caller owns stream lifetime. */
    static Result readBounded(InputStream input, long length, String model, int sdk, String fingerprint) {
        if (!testedFirmware(model, sdk, fingerprint)) return failure("unsupported_firmware");
        if (length <= 0) return failure("truncated_config");
        if (length > MAX_BYTES) return failure("oversize_config");
        if (input == null) return failure("unreadable_public_config");
        byte[] bytes = new byte[(int) length];
        int offset = 0;
        try {
            while (offset < bytes.length) {
                int count = input.read(bytes, offset, bytes.length - offset);
                if (count < 0) return failure("truncated_config");
                if (count == 0) return failure("unreadable_public_config");
                offset += count;
            }
        } catch (IOException | SecurityException ignored) {
            return failure("unreadable_public_config");
        }
        return parse(bytes, model, sdk, fingerprint);
    }

    /** Strict, pure parser: never combines files, chooses another DID, or invents missing IDs. */
    static Result parse(byte[] raw, String model, int sdk, String fingerprint) {
        if (!testedFirmware(model, sdk, fingerprint)) return failure("unsupported_firmware");
        if (raw == null || raw.length == 0) return failure("truncated_config");
        if (raw.length > MAX_BYTES) return failure("oversize_config");
        // A bounded/truncated final token must not accidentally become a plausible numeric ID.
        if (raw[raw.length - 1] != '\n') return failure("truncated_config");
        final String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(raw)).toString();
        } catch (CharacterCodingException ignored) { return failure("malformed_config"); }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t')
                return failure("malformed_config");
        }
        Map<String, Record> records = new HashMap<>();
        Set<String> sections = new HashSet<>();
        Record current = null;
        String source = text.startsWith("\ufeff") ? text.substring(1) : text;
        for (String original : source.split("\\r?\\n", -1)) {
            String line = original.split("[#;]", 2)[0].trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("[")) {
                Matcher section = SECTION.matcher(line);
                if (!section.matches()) return failure("malformed_config");
                String name = section.group(1).trim();
                if (!sections.add(name.toLowerCase(Locale.ROOT))) return failure("duplicate_config");
                if (name.toUpperCase(Locale.ROOT).startsWith("DID") && !name.matches("DID[0-9]{0,2}"))
                    return failure("malformed_config");
                current = null;
                if (name.matches("DID[0-9]{0,2}")) {
                    if (records.size() == 8) return failure("malformed_config");
                    current = new Record(); records.put(name, current);
                }
                continue;
            }
            Matcher entry = KEY_VALUE.matcher(line);
            if (!entry.matches()) return failure("malformed_config");
            if (current == null) continue;
            String key = entry.group(1), value = entry.group(2).trim();
            if (!current.keys.add(key.toLowerCase(Locale.ROOT))) return failure("duplicate_config");
            String field = canonicalField(key);
            if (field == null) continue; // Optional names/URLs are discarded and never retained.
            if (!field.equals(key)) return failure("malformed_config");
            if (key.equals("primaryRecord")) {
                if (!value.equals("true") && !value.equals("false")) return failure("malformed_config");
                current.primary = value.equals("true");
            } else {
                if (!NUMBER.matcher(value).matches()) return failure("malformed_config");
                int number = value.startsWith("0x") || value.startsWith("0X")
                        ? Integer.parseInt(value.substring(2), 16) : Integer.parseInt(value, 10);
                if (number > 65535) return failure("malformed_config");
                current.numbers.put(key, number);
            }
        }
        Record primary = records.get("DID1");
        if (primary == null || !Boolean.TRUE.equals(primary.primary)) return failure("missing_primary_did1");
        for (Map.Entry<String, Record> entry : records.entrySet()) {
            if (entry.getKey().equals("DID1")) continue;
            Record other = entry.getValue();
            if (Boolean.TRUE.equals(other.primary)
                    || !other.numbers.isEmpty() && !Boolean.FALSE.equals(other.primary))
                return failure("ambiguous_primary");
        }
        Integer vendor = primary.numbers.get("vendorId"), product = primary.numbers.get("productId");
        Integer version = primary.numbers.get("version"), vendorSource = primary.numbers.get("vendorIdSource");
        if (vendor == null || product == null || version == null) return failure("missing_identity_fields");
        boolean inferred = vendorSource == null;
        if (inferred) {
            // INFERENCE ONLY: recorded public config plus AOSP's documented source=1 default.
            // Exact Pod native loader/active identity remains unverified. This is not a release
            // default or qualification claim; never extend it to another firmware or identity.
            if (vendor != 0x001D || product != 0x1200 || version != 0x1436)
                return failure("source_unresolved");
            vendorSource = 1;
        }
        if (vendorSource != 1 && vendorSource != 2 || vendor == 0xffff
                || vendorSource == 2 && vendor == 0) return failure("invalid_identity_fields");
        for (int shift = 0; shift < 16; shift += 4)
            if (((version >>> shift) & 15) > 9) return failure("invalid_version_bcd");
        byte[] pnp = {(byte) (int) vendorSource, (byte) (int) vendor, (byte) (vendor >>> 8),
                (byte) (int) product, (byte) (product >>> 8), (byte) (int) version, (byte) (version >>> 8)};
        return new Result(pnp, inferred, inferred ? "inferred_aosp_source1_private_candidate" : "explicit_public_config");
    }

    private static boolean testedFirmware(String model, int sdk, String fingerprint) {
        return "Pod".equals(model) && sdk == 34 && TESTED_FINGERPRINT.equals(fingerprint);
    }

    private static String canonicalField(String key) {
        if ("primaryRecord".equalsIgnoreCase(key)) return "primaryRecord";
        for (String field : FIELDS) if (field.equalsIgnoreCase(key)) return field;
        return null;
    }

    private static Result failure(String reason) { return new Result(null, false, reason); }

    private static final class Record {
        final Map<String, Integer> numbers = new HashMap<>();
        final Set<String> keys = new HashSet<>();
        Boolean primary;
    }
}
