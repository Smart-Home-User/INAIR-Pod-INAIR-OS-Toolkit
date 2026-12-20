package app.inairos.toolkit;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.ParcelFileDescriptor;
import android.system.Os;
import android.system.OsConstants;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only a verified, sealed APK may reach the package manager. */
final class ShizukuPackageInstall {
    private static final int INSTALL_SECONDS = 120, UNINSTALL_SECONDS = 60;
    private static final Pattern SESSION = Pattern.compile("Success: created install session \\[(\\d{1,10})\\]");
    private ShizukuPackageInstall() {}

    private static final java.util.concurrent.atomic.AtomicBoolean BUSY = new java.util.concurrent.atomic.AtomicBoolean();

    static String install(Context context, ParcelFileDescriptor apk, long size, String sha256,
            boolean replaceInstalled, boolean mayReplace) {
        if (!BUSY.compareAndSet(false, true)) return "busy";
        try { return installExclusive(context, apk, size, sha256, replaceInstalled, mayReplace); }
        finally { BUSY.set(false); }
    }

    private static String installExclusive(Context context, ParcelFileDescriptor apk, long size, String sha256,
            boolean replaceInstalled, boolean mayReplace) {
        // The app reports an unknown result at 200 seconds. Leave time for cleanup and Binder delivery.
        long deadline = android.os.SystemClock.elapsedRealtime() + 175_000;
        java.util.function.LongSupplier remaining = () -> deadline - android.os.SystemClock.elapsedRealtime();
        PackageCommand pm = (input, seconds, args) -> {
            int budget = (int)Math.min(seconds, remaining.getAsLong() / 1000);
            return budget > 0 ? run(input, budget, args) : "";
        };
        if (context == null || apk == null || size <= 0 || size > ShizukuBuildCatalog.MAX_APK_BYTES
                || sha256 == null || !sha256.matches("[0-9a-f]{64}")) return "invalid";
        if (replaceInstalled && !mayReplace) return "needs-root";
        try (ParcelFileDescriptor staged = sealedCopy(apk, size)) {
            if (staged == null) return "invalid";
            if (!sha256.equals(digest(staged))) return "digest-mismatch";
            // The same sealed inode supplies the digest, signer, manifest and package-manager input.
            VerifiedApk archive = verify(staged);
            if (archive == null) return "invalid";
            if (!ShizukuBuildCatalog.PACKAGE.equals(archive.packageName())) return "wrong-package";
            ShizukuBuildCatalog.Build build = archive.build();
            if (build == null) return "wrong-signer";
            PackageInfo installed = ShizukuSigners.installed(context.getPackageManager());
            if (installed != null && !build.equals(ShizukuSigners.buildOf(installed))) {
                if (!replaceInstalled) return "needs-replace";
                return replace(staged, size, installed, () -> ShizukuSigners.installed(context.getPackageManager()),
                        pm, remaining);
            }
            if (installed != null && archive.version() <= installed.getLongVersionCode()) return "not-newer";
            return success(pm.run(staged, INSTALL_SECONDS, "install", "-r", "-S", Long.toString(size))) ? "installed" : "failed";
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return "failed";
        } catch (Exception | LinkageError unavailable) {
            return "failed";
        }
    }

    private static FileInputStream readFromStart(ParcelFileDescriptor data) throws Exception {
        Os.lseek(data.getFileDescriptor(), 0, OsConstants.SEEK_SET);
        return new ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.dup(data.getFileDescriptor()));
    }

    static ParcelFileDescriptor sealedCopy(ParcelFileDescriptor apk, long size) throws Exception {
        if (size <= 0 || size > ShizukuBuildCatalog.MAX_APK_BYTES || apk.getStatSize() != size) return null;
        System.loadLibrary("inair_input");
        int number = createAnonymous();
        if (number < 0) return null;
        ParcelFileDescriptor staged = ParcelFileDescriptor.adoptFd(number);
        boolean ready = false;
        try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.dup(apk.getFileDescriptor()));
             OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(ParcelFileDescriptor.dup(staged.getFileDescriptor()))) {
            byte[] buffer = new byte[65536];
            long total = 0;
            int n;
            while ((n = in.read(buffer)) != -1) {
                if (n > size - total) return null;
                out.write(buffer, 0, n);
                total += n;
            }
            if (total != size || !seal(number)) return null;
            Os.lseek(staged.getFileDescriptor(), 0, OsConstants.SEEK_SET);
            ready = true;
            return staged;
        } finally {
            if (!ready) staged.close();
        }
    }

    record VerifiedApk(String packageName,long version,ShizukuBuildCatalog.Build build) {}

    /** Verify the signature and read the manifest from the same sealed data source. */
    static VerifiedApk verify(ParcelFileDescriptor staged) throws Exception {
        try (FileInputStream file = readFromStart(staged)) {
            com.android.apksig.util.DataSource data = com.android.apksig.util.DataSources.asDataSource(file.getChannel());
            int sdk = android.os.Build.VERSION.SDK_INT;
            com.android.apksig.ApkVerifier.Result result = new com.android.apksig.ApkVerifier.Builder(data)
                    .setMinCheckedPlatformVersion(sdk).setMaxCheckedPlatformVersion(sdk).build().verify();
            if (!result.isVerified() || result.getSignerCertificates().size() != 1) return null;
            java.security.cert.X509Certificate signer = result.getSignerCertificates().get(0);
            ShizukuBuildCatalog.Build build = ShizukuBuildCatalog.bySigner(ShizukuSigners.sha256(signer.getEncoded()));
            com.android.apksig.SigningCertificateLineage lineage = result.getSigningCertificateLineage();
            if (build == null && lineage != null) {
                for (java.security.cert.X509Certificate certificate : lineage.getSubLineage(signer).getCertificatesInLineage()) {
                    build = ShizukuBuildCatalog.bySigner(ShizukuSigners.sha256(certificate.getEncoded()));
                    if (build != null) break;
                }
            }
            java.nio.ByteBuffer manifest = com.android.apksig.apk.ApkUtils.getAndroidManifest(data);
            return new VerifiedApk(com.android.apksig.apk.ApkUtils.getPackageNameFromBinaryAndroidManifest(manifest.duplicate()),
                    com.android.apksig.apk.ApkUtils.getLongVersionCodeFromBinaryAndroidManifest(manifest.duplicate()), build);
        }
    }

    static String digest(ParcelFileDescriptor staged) throws Exception {
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        try (InputStream input = readFromStart(staged)) {
            byte[] buffer = new byte[65536];
            int n;
            while ((n = input.read(buffer)) != -1) hash.update(buffer, 0, n);
        }
        return ShizukuSigners.hex(hash.digest());
    }

    interface PackageCommand { String run(ParcelFileDescriptor input, int seconds, String... args) throws Exception; }

    static String replace(ParcelFileDescriptor source, long size, PackageInfo before, java.util.function.Supplier<PackageInfo> installed,
            PackageCommand pm, java.util.function.LongSupplier remaining) throws Exception {
        String created = pm.run(null, INSTALL_SECONDS, "install-create", "-r", "-S", Long.toString(size));
        Matcher session = SESSION.matcher(created);
        if (!session.matches()) return "failed";
        String id = session.group(1);
        boolean committed = false, removing = false;
        try {
            if (!success(pm.run(source, INSTALL_SECONDS, "install-write", "-S", Long.toString(size), id, "base.apk", "-")))
                return "failed";
            if (remaining.getAsLong() < 60_000 || !ShizukuBuildInstaller.sameInstallation(before, installed.get()))
                return "failed";
            removing = true;
            if (success(pm.run(null, UNINSTALL_SECONDS, "uninstall", ShizukuBuildCatalog.PACKAGE)))
                committed = success(pm.run(null, INSTALL_SECONDS, "install-commit", id));
            if (committed) return "installed";
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception unavailable) {
            // Read back the manager state before reporting a failed replacement.
        } finally {
            if (!committed) {
                try { pm.run(null, 10, "install-abandon", id); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
                catch (Exception ignored) { /* Android expires an abandoned or interrupted session. */ }
            }
        }
        return removing && installed.get() == null ? "removed-not-installed" : "failed";
    }

    private static boolean success(String output) { return output.equals("Success") || output.startsWith("Success:"); }

    /** Feed stdin concurrently so the process deadline also covers a blocked write. */
    private static String run(ParcelFileDescriptor input, int seconds, String... args) throws Exception {
        java.util.List<String> command = new java.util.ArrayList<>();
        command.add("pm");
        java.util.Collections.addAll(command, args);
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Thread reader = new Thread(() -> {
            try (InputStream in = process.getInputStream()) {
                byte[] buffer = new byte[1024];
                int count;
                while ((count = in.read(buffer)) != -1)
                    output.write(buffer, 0, Math.min(count, 16384 - output.size()));
            } catch (java.io.IOException ignored) { /* Process termination closes the stream. */ }
        }, "shizuku-install-output");
        reader.setDaemon(true);
        try {
            reader.start();
            FileInputStream source = input == null ? null : readFromStart(input);
            java.util.concurrent.atomic.AtomicBoolean written = new java.util.concurrent.atomic.AtomicBoolean();
            Thread writer = new Thread(() -> {
                try (InputStream in = source; OutputStream out = process.getOutputStream()) {
                    if (in != null) {
                        byte[] buffer = new byte[65536];
                        int n;
                        while ((n=in.read(buffer)) != -1) out.write(buffer,0,n);
                    }
                    out.flush();
                    written.set(true);
                } catch (java.io.IOException ignored) { /* Refuse incomplete writes. */ }
            }, "shizuku-install-input");
            writer.setDaemon(true);
            writer.start();
            if (!process.waitFor(seconds, TimeUnit.SECONDS)) return "";
            writer.join(2000);
            if (writer.isAlive() || !written.get()) return "";
            reader.join(2000);
            return !reader.isAlive() && process.exitValue() == 0 ? output.toString(StandardCharsets.UTF_8.name()).trim() : "";
        } finally { process.destroyForcibly(); }
    }

    private static native int createAnonymous();
    private static native boolean seal(int fd);
}
