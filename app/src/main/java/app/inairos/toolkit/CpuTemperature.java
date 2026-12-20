package app.inairos.toolkit;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * The hottest CPU core, for the fan heat rule. Read in Toolkit's helper (Shizuku or Root) from the kernel's thermal
 * zones (/sys/class/thermal/thermal_zone*: a {@code type} such as "cpu-1-4-usr" or "cpuss-0-usr" and a {@code temp} in
 * millidegrees), which the shell can read on the Pod. The Pod's skin sensor gives no reading and Android's own heat level
 * only rises at 95 °C, so neither drives the rule. The zone list is found once and kept.
 */
final class CpuTemperature {
    private CpuTemperature() {}

    static final int UNKNOWN = Integer.MIN_VALUE;
    private static final File ROOT = new File("/sys/class/thermal");
    private static volatile List<File> zones;

    /** The hottest CPU zone in tenths of °C, or UNKNOWN. Reads a few small files. */
    static int read() {
        List<File> found = zones;
        if (found == null) zones = found = cpuZones();
        int best = UNKNOWN;
        for (File temp : found) {
            int tenths = tenths(text(temp));
            if (tenths != UNKNOWN && tenths > best) best = tenths;
        }
        return best;
    }

    /** A CPU zone by its type: "cpu…" (cores and clusters), not cooling devices. Pure. */
    static boolean cpuType(String type) {
        return type != null && type.trim().toLowerCase(java.util.Locale.ROOT).matches("cpu[a-z0-9_-]*");
    }

    /**
     * A zone's reading in tenths of °C: millidegrees (the kernel's unit, e.g. 40600 = 40.6 °C), or whole degrees on a
     * kernel that reports them. Outside −40 to 150 °C (a missing or broken sensor) is UNKNOWN. Pure.
     */
    static int tenths(String raw) {
        if (raw == null) return UNKNOWN;
        long value;
        try { value = Long.parseLong(raw.trim()); } catch (NumberFormatException odd) { return UNKNOWN; }
        long tenths = Math.abs(value) >= 1000 ? Math.round(value / 100.0) : value * 10;
        return tenths < -400 || tenths > 1500 ? UNKNOWN : (int) tenths;
    }

    private static List<File> cpuZones() {
        List<File> found = new ArrayList<>();
        File[] all = ROOT.listFiles((dir, name) -> name.startsWith("thermal_zone"));
        if (all == null) return found;
        for (File zone : all) {
            if (cpuType(text(new File(zone, "type")))) found.add(new File(zone, "temp"));
            if (found.size() >= 64) break;
        }
        return found;
    }

    private static String text(File file) {
        try {
            byte[] bytes = Files.readAllBytes(file.toPath());
            return bytes.length > 64 ? null : new String(bytes, StandardCharsets.US_ASCII);
        } catch (java.io.IOException | RuntimeException unreadable) { return null; }
    }
}
