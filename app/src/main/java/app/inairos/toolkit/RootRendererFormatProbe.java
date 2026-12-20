package app.inairos.toolkit;

import android.os.Build;
import android.os.Process;
import android.os.SystemClock;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;

import java.io.BufferedReader;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileReader;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Exact-firmware, read-only applied-format check for a Root-selected helper.
 * This is not a vendor API: any mismatch refuses the rich popup. Shizuku never
 * calls this class and no renderer process is attached to, signalled, or written.
 */
final class RootRendererFormatProbe {
    private static final String APK = "/system/priv-app/UnitySecondLauncher/UnitySecondLauncher.apk";
    private static final String METADATA = "/storage/emulated/0/Android/data/com.duoping.launcher/files/il2cpp/Metadata/global-metadata.dat";
    private static final String PROCESS = "com.duoping.launcher";
    private static final String FINGERPRINT_SHA = "014a1727cd4e16232736ce255f6a2465080175a704e467b75672eb69d92eb1a8";
    private static final String APK_SHA = "9afb5613ccdbe8a31c0fc93e48c29e4bd4c192b471e3960ebd2790eb5dab137b";
    private static final long APK_OFFSET = 158257152L;
    private static final long EXEC_PAGE_RVA = 15884288L;
    private static final long EXEC_END_RVA = 39571456L;
    private static final long EXEC_APK_PAGE_OFFSET = 174125056L;
    private static final long GETTER_RVA = 18811668L;
    private static final long TYPEINFO_RVA = 41439184L;
    private static final byte[] GETTER = {0, 72, 64, (byte) 185, (byte) 192, 3, 95, (byte) 214};
    private static final Pattern MAP = Pattern.compile("^([0-9a-f]+)-([0-9a-f]+) ([rwxps-]{4}) ([0-9a-f]+) ([0-9a-f]+):([0-9a-f]+) ([0-9]+)(?: +(.*))?$");
    private static final int MAX_MAPS = 8192, MAX_READS = 40, MAX_BYTES = 256;
    private static final long MAX_APK_BYTES = 300_000_000L;
    private static volatile long verifiedApkInode = -1, verifiedApkSize = -1, verifiedApkMtime = -1;
    private static volatile long rejectedApkInode = -1, rejectedApkSize = -1, rejectedApkMtime = -1;

    record Result(int pid, long startMillis, long sampledAt, int width, int height,
                  int category, int physicalType, boolean stereo) { }
    private record Range(long lo, long hi, long offset, boolean readable, int kind) { }
    private record Fields(int category, int width, int height, int physical, int stereo) { }

    private final int pid;
    private final long expectedStartMillis;
    private final List<Range> ranges = new ArrayList<>();
    private int reads, bytes;
    private FileDescriptor memory;

    private RootRendererFormatProbe(int pid, long expectedStartMillis) {
        this.pid = pid;
        this.expectedStartMillis = expectedStartMillis;
    }

    /** Called only on the one bounded Root feedback worker; null means refuse. */
    static Result read(int pid, long expectedStartMillis) {
        if (Process.myUid() != 0 || pid < 100 || pid > 1_000_000 || expectedStartMillis < 0
                || !"arm64-v8a".equals(Build.SUPPORTED_ABIS[0])) return null;
        RootRendererFormatProbe probe = new RootRendererFormatProbe(pid, expectedStartMillis);
        try { return probe.run(); }
        catch (Throwable refused) { return null; }
        finally {
            if (probe.memory != null) try { Os.close(probe.memory); } catch (Exception ignored) { }
        }
    }

    private Result run() throws Exception {
        if (!fingerprintMatches() || !apkMatches() || !identity()) return null;
        memory = Os.open("/proc/" + pid + "/mem", OsConstants.O_RDONLY
                | OsConstants.O_CLOEXEC | OsConstants.O_NOFOLLOW, 0);
        if (!identity()) return null;
        long base = moduleBase();
        if (base == 0) return null;
        if (!identity()) return null;
        if (!Arrays.equals(read(base + GETTER_RVA, 8), GETTER)) return null;
        long type = untag(number(base + TYPEINFO_RVA, 8));
        if (!kind(type, 1)) return null;
        long statics = untag(number(type + 0xb8, 8));
        if (!kind(statics, 1)) return null;
        long instance = untag(number(statics, 8));
        if (!kind(instance, 1) || untag(number(instance, 8)) != type) return null;
        long name = untag(number(type + 0x10, 8));
        if (!kind(name, 2) || !Arrays.equals(read(name, 10), "DpManager\0".getBytes(StandardCharsets.US_ASCII)))
            return null;
        Fields first = fields(instance);
        if (first == null) return null;
        Thread.sleep(100);
        if (Thread.currentThread().isInterrupted() || !identity()
                || untag(number(statics, 8)) != instance || untag(number(instance, 8)) != type) return null;
        Fields second = fields(instance);
        if (second == null || !first.equals(second)) return null;
        return new Result(pid, expectedStartMillis, SystemClock.elapsedRealtime(), second.width,
                second.height, second.category, second.physical, second.stereo == 1);
    }

    private static boolean fingerprintMatches() throws Exception {
        return FINGERPRINT_SHA.equals(sha(Build.FINGERPRINT.getBytes(StandardCharsets.UTF_8)));
    }

    private static synchronized boolean apkMatches() throws Exception {
        StructStat stat = Os.stat(APK);
        if (stat.st_size <= 0 || stat.st_size > MAX_APK_BYTES || !OsConstants.S_ISREG(stat.st_mode)) return false;
        if (stat.st_ino == verifiedApkInode && stat.st_size == verifiedApkSize
                && stat.st_mtime == verifiedApkMtime) return true;
        if (stat.st_ino == rejectedApkInode && stat.st_size == rejectedApkSize
                && stat.st_mtime == rejectedApkMtime) return false;
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[64 * 1024];
        long count = 0;
        try (FileInputStream input = new FileInputStream(APK)) {
            int n;
            while ((n = input.read(buffer)) != -1) {
                if (Thread.currentThread().isInterrupted() || (count += n) > MAX_APK_BYTES) return false;
                digest.update(buffer, 0, n);
            }
        }
        StructStat after = Os.stat(APK);
        if (count != stat.st_size || after.st_ino != stat.st_ino || after.st_size != stat.st_size
                || after.st_mtime != stat.st_mtime) return false;
        if (!APK_SHA.equals(hex(digest.digest()))) {
            rejectedApkInode = stat.st_ino;
            rejectedApkSize = stat.st_size;
            rejectedApkMtime = stat.st_mtime;
            return false;
        }
        verifiedApkInode = stat.st_ino;
        verifiedApkSize = stat.st_size;
        verifiedApkMtime = stat.st_mtime;
        return true;
    }

    private boolean identity() throws Exception {
        byte[] cmd = readFile("/proc/" + pid + "/cmdline", 4096);
        byte[] expected = (PROCESS + "\0").getBytes(StandardCharsets.US_ASCII);
        if (cmd.length < expected.length || !Arrays.equals(Arrays.copyOf(cmd, expected.length), expected)) return false;
        for (int i = expected.length; i < cmd.length; i++) if (cmd[i] != 0) return false;
        String status = new String(readFile("/proc/" + pid + "/status", 16 * 1024), StandardCharsets.US_ASCII);
        if (!Pattern.compile("(?m)^Uid:\\s+1000\\s+1000\\s+1000\\s+1000\\s*$").matcher(status).find()) return false;
        String stat = new String(readFile("/proc/" + pid + "/stat", 4096), StandardCharsets.US_ASCII);
        return InairFeedbackLayout.processStartMillis(stat, pid, Os.sysconf(OsConstants._SC_CLK_TCK))
                == expectedStartMillis;
    }

    private long moduleBase() throws Exception {
        StructStat apk = Os.stat(APK);
        long dev = apk.st_dev;
        long major = ((dev >>> 8) & 0xfff) | ((dev >>> 32) & ~0xfffL);
        long minor = (dev & 0xff) | ((dev >>> 12) & ~0xffL);
        List<Long> candidates = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/" + pid + "/maps"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (Thread.currentThread().isInterrupted() || line.length() > 2048 || ranges.size() >= MAX_MAPS) return 0;
                Matcher m = MAP.matcher(line);
                if (!m.matches()) return 0;
                long lo = Long.parseUnsignedLong(m.group(1), 16), hi = Long.parseUnsignedLong(m.group(2), 16);
                long offset = Long.parseUnsignedLong(m.group(4), 16);
                long mapMajor = Long.parseUnsignedLong(m.group(5), 16), mapMinor = Long.parseUnsignedLong(m.group(6), 16);
                long inode = Long.parseUnsignedLong(m.group(7));
                if (lo >= hi) return 0;
                String path = m.group(8) == null ? "" : m.group(8);
                String perm = m.group(3);
                boolean module = APK.equals(path) && inode == apk.st_ino && mapMajor == major && mapMinor == minor;
                boolean data = perm.startsWith("rw") && (path.isEmpty() || path.startsWith("[anon:") || path.equals("[heap]"));
                int kind = (data ? 1 : 0) | (module || METADATA.equals(path) ? 2 : 0)
                        | (module && perm.charAt(2) == 'x' ? 4 : 0);
                ranges.add(new Range(lo, hi, offset, perm.charAt(0) == 'r', kind));
                if (module && offset == APK_OFFSET && perm.charAt(0) == 'r') {
                    if (candidates.size() >= 8) return 0;
                    candidates.add(lo);
                }
            }
        }
        long selected = 0;
        int found = 0;
        for (long base : candidates) {
            if (base > Long.MAX_VALUE - EXEC_END_RVA) continue;
            for (Range r : ranges) if ((r.kind & 4) != 0 && r.lo == base + EXEC_PAGE_RVA
                    && r.hi >= base + EXEC_END_RVA && r.offset == EXEC_APK_PAGE_OFFSET) {
                selected = base;
                found++;
            }
        }
        return found == 1 ? selected : 0;
    }

    private Fields fields(long instance) throws Exception {
        int category = (int) number(instance + 0x48, 4);
        int stereo = (int) number(instance + 0x4c, 1);
        int width = (int) number(instance + 0x70, 4), height = (int) number(instance + 0x74, 4);
        int physical = (int) number(instance + 0x7c, 4);
        if (category < 0 || category > 5 || stereo < 0 || stereo > 1 || width < 320 || width > 8192
                || height < 320 || height > 8192 || physical < 0 || physical > 10) return null;
        return new Fields(category, width, height, physical, stereo);
    }

    private long number(long at, int count) throws Exception {
        byte[] b = read(at, count);
        ByteBuffer buffer = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
        return count == 8 ? buffer.getLong() : count == 4 ? buffer.getInt() & 0xffffffffL : b[0] & 0xffL;
    }

    private byte[] read(long at, int count) throws Exception {
        at = untag(at);
        if (Thread.currentThread().isInterrupted() || count < 1 || count > 16 || reads >= MAX_READS
                || bytes + count > MAX_BYTES || at < 4096 || at > 0x0000ffffffffffffL - count
                || !allowed(at, count)) throw new IOException("Read refused");
        reads++;
        bytes += count;
        byte[] value = new byte[count];
        if (Os.pread(memory, value, 0, count, at) != count) throw new IOException("Short read");
        return value;
    }

    private boolean allowed(long at, int count) {
        for (Range r : ranges) if (r.readable && (r.kind & 3) != 0
                && at >= r.lo && at + count <= r.hi) return true;
        return false;
    }

    private boolean kind(long at, int desired) {
        at = untag(at);
        for (Range r : ranges) if (r.readable && at >= r.lo && at < r.hi) return (r.kind & desired) != 0;
        return false;
    }

    private static long untag(long value) { return value & 0x00ffffffffffffffL; }

    private static byte[] readFile(String path, int max) throws IOException {
        try (FileInputStream input = new FileInputStream(path)) {
            byte[] data = new byte[max + 1];
            int total = 0, n;
            while (total < data.length && (n = input.read(data, total, data.length - total)) != -1) total += n;
            if (total <= 0 || total > max) throw new IOException("Oversized proc entry");
            return Arrays.copyOf(data, total);
        }
    }

    private static String sha(byte[] data) throws Exception {
        return hex(MessageDigest.getInstance("SHA-256").digest(data));
    }
    private static String hex(byte[] data) {
        char[] digits = "0123456789abcdef".toCharArray(), chars = new char[data.length * 2];
        for (int i = 0; i < data.length; i++) {
            chars[i * 2] = digits[(data[i] >>> 4) & 15];
            chars[i * 2 + 1] = digits[data[i] & 15];
        }
        return new String(chars);
    }
}
