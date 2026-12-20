package app.inairos.toolkit;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Private, persistent APKs. A single installer worker owns the staged file. */
final class ShizukuApkStore {
    private final File directory, staged;

    record Saved(File file, String sha256) {}
    record LocalCopy(String slot, java.util.List<String> names, long bytes) {}

    /** List only completed downloads. Inspect filenames and lengths without rehashing APKs on each UI refresh. */
    java.util.Map<String, LocalCopy> localCopies() {
        java.util.Map<String,LocalCopy> copies = new java.util.HashMap<>();
        File[] files = directory.listFiles();
        if (files == null) return copies;
        java.util.Arrays.sort(files);
        for (File file : files) {
            String name = file.getName();
            if (!java.nio.file.Files.isRegularFile(file.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) continue;
            java.util.regex.Matcher match = SAVED_NAME.matcher(name);
            if (!match.matches()) continue;
            String slot = match.group(1);
            LocalCopy previous = copies.get(slot);
            java.util.List<String> names = new java.util.ArrayList<>();
            long bytes = file.length();
            if (previous != null) { names.addAll(previous.names()); bytes += previous.bytes(); }
            names.add(name);
            copies.put(slot,new LocalCopy(slot,java.util.List.copyOf(names),bytes));
        }
        return copies;
    }

    private static final java.util.regex.Pattern SAVED_NAME = java.util.regex.Pattern.compile(
            "(next|thedjchi|rikka|custom)-[a-f0-9]{64}-[a-f0-9]{64}\\.apk");

    /** Refuse stale confirmations. A newer release for the same slot needs its own confirmation. */
    boolean removeLocalCopy(LocalCopy shown) throws IOException {
        if (shown == null || !shown.equals(localCopies().get(shown.slot()))) return false;
        for (String name : shown.names()) Files.delete(new File(directory,name).toPath());
        return true;
    }

    ShizukuApkStore(File files) {
        directory = new File(files, "shizuku-builds");
        staged = new File(files, "shizuku-download.tmp.apk");
    }

    File stagedFile() { return staged; }

    private static String buildPrefix(ShizukuReleaseClient.Release release) {
        return release.buildId().startsWith("custom-") ? "custom-" : release.buildId() + "-";
    }

    private static String releasePrefix(ShizukuReleaseClient.Release release) throws IOException {
        String identity = release.tag() + "\n" + release.assetUrl() + "\n" + release.assetSize() + "\n" + release.assetId()
                + "\n" + release.assetDigest();
        if (release.buildId().startsWith("custom-")) identity = release.buildId() + "\n" + identity;
        return buildPrefix(release) + ShizukuSigners.hex(digest().digest(identity.getBytes(StandardCharsets.UTF_8))) + "-";
    }

    Saved find(ShizukuReleaseClient.Release release) throws IOException {
        String prefix = releasePrefix(release);
        File[] candidates = directory.listFiles((dir, name) -> name.startsWith(prefix)
                && name.substring(prefix.length()).matches("[a-f0-9]{64}\\.apk"));
        if (candidates == null) return null;
        for (File candidate : candidates) {
            String recorded = candidate.getName().substring(prefix.length(), prefix.length() + 64);
            if (matches(candidate, release, recorded)) return new Saved(candidate, recorded);
            delete(candidate);
        }
        return null;
    }

    private static boolean matches(File file, ShizukuReleaseClient.Release release, String recorded) throws IOException {
        long expected = release.assetSize();
        if (!file.isFile() || expected <= 0 || expected > ShizukuBuildCatalog.MAX_APK_BYTES
                || file.length() != expected
                || (!release.assetDigest().isEmpty() && !release.assetDigest().equals(recorded))) return false;
        MessageDigest hash = digest();
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            long total = 0;
            int count;
            while ((count = in.read(buffer)) != -1) {
                total += count;
                if (total > expected) return false;
                hash.update(buffer, 0, count);
            }
            return total == expected && recorded.equals(ShizukuSigners.hex(hash.digest()));
        }
    }

    /** The caller has checked the staged APK's checksum, package, signing identity and version. */
    Saved publish(ShizukuReleaseClient.Release release, String sha256) throws IOException {
        if (!directory.isDirectory() && !directory.mkdirs())
            throw new IOException("Toolkit could not save the verified APK.");
        // The release and digest in the name keep an issued installer URI bound to the same bytes.
        File file = new File(directory, releasePrefix(release) + sha256 + ".apk");
        try (FileChannel contents = FileChannel.open(staged.toPath(), StandardOpenOption.WRITE)) {
            contents.force(true);
        }
        Files.move(staged.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        keepOnly(release, file);
        return new Saved(file, sha256);
    }

    private void keepOnly(ShizukuReleaseClient.Release release, File file) {
        String prefix = buildPrefix(release);
        File[] previous = directory.listFiles((dir, name) -> name.startsWith(prefix)
                && name.substring(prefix.length()).matches("[a-f0-9]{64}-[a-f0-9]{64}\\.apk"));
        if (previous != null) {
            for (File old : previous) if (!old.equals(file)) delete(old);
        }
    }

    private static MessageDigest digest() throws IOException {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IOException("Toolkit could not check the APK.", unavailable);
        }
    }

    private static void delete(File file) {
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }
}
