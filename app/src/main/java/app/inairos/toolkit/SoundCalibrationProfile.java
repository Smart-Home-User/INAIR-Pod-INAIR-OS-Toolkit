package app.inairos.toolkit;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** A calibration belongs to one verified recording path, never an implicit global default. */
final class SoundCalibrationProfile {
    private SoundCalibrationProfile() {}

    static String key(int source, int sampleRate, int deviceType, int deviceId,
            String product, String address, String firmware) {
        String identity = source + ":" + sampleRate + ":" + deviceType + ":" + deviceId
                + ":" + field(product) + field(address) + field(firmware);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(identity.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte value : digest) {
                result.append(Character.forDigit((value >>> 4) & 15, 16));
                result.append(Character.forDigit(value & 15, 16));
            }
            return result.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    /** Wider than the old +-20 dB, for microphones far from the assumed 94 dB sensitivity. */
    static final int LIMIT_DB = 40;

    static float clampOffset(float value) {
        return Float.isFinite(value) ? Math.max(-LIMIT_DB, Math.min(LIMIT_DB, value)) : 0f;
    }

    private static String field(String value) {
        String normalized = value == null ? "" : value;
        return normalized.length() + ":" + normalized;
    }
}
