package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import androidx.core.content.FileProvider;
import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.security.MessageDigest;

/** Isolated emulator checks using synthetic storage bytes and one signed release fixture. */
final class ShizukuApkStoreChecks {
    private static final String FIXTURE = "/data/local/tmp/toolkit-shizuku-next-fixture.apk";

    static void run(Instrumentation instrumentation) throws Exception {
        Context app = instrumentation.getTargetContext();
        File temp = Files.createTempDirectory(app.getCacheDir().toPath(), "shizuku-apk-checks").toFile();
        ShizukuApkStore store = new ShizukuApkStore(temp);
        ShizukuReleaseClient.Release next = release("next", "v1", new byte[]{1}, "");
        ShizukuReleaseClient.Release newer = release("next", "v2", new byte[]{2}, "");
        ShizukuReleaseClient.Release thedjchi = release("thedjchi", "v1", new byte[]{3}, "");
        ShizukuReleaseClient.Release rikka = release("rikka", "v1", new byte[]{4}, "");
        save(store, next, new byte[]{1});
        save(store, thedjchi, new byte[]{3});
        save(store, rikka, new byte[]{4});
        store = new ShizukuApkStore(temp);
        check(store.find(newer) == null && store.find(next) != null
                && store.find(thedjchi) != null && store.find(rikka) != null,
                "Each build can reuse its own exact release after a new store instance");
        ShizukuReleaseClient.Release reuploaded = release("next", "v1", new byte[]{2}, "", 2);
        check(store.find(reuploaded) == null && store.find(next) != null,
                "A new asset ID must miss even if its tag, URL and size match and it has no upstream digest");
        Files.write(store.stagedFile().toPath(), new byte[]{2});
        Files.delete(store.stagedFile().toPath());
        check(store.find(next) != null && store.find(newer) == null, "A failed download preserves the saved APK");
        ShizukuApkStore.LocalCopy beforeUpdate = store.localCopies().get("next");
        save(store, newer, new byte[]{2});
        check(!store.removeLocalCopy(beforeUpdate) && store.find(newer) != null,
                "A stale deletion confirmation cannot remove a newer saved APK");
        ShizukuApkStore.LocalCopy selected = store.localCopies().get("thedjchi");
        check(selected.bytes() == 1 && store.removeLocalCopy(selected) && !store.removeLocalCopy(selected)
                && store.find(thedjchi) == null && store.find(rikka) != null && store.find(newer) != null,
                "Deletion removes only the selected completed build");
        save(store, thedjchi, new byte[]{3});
        ShizukuReleaseClient.Release customA = release("custom-a", "v1", new byte[]{5}, "");
        ShizukuReleaseClient.Release customB = release("custom-b", "v1", new byte[]{6}, "");
        save(store, customA, new byte[]{5});
        ShizukuApkStore.LocalCopy oldCustom = store.localCopies().get("custom");
        save(store, customB, new byte[]{6});
        File unknown = new File(temp, "shizuku-builds/custom-unrelated.apk");
        Files.write(unknown.toPath(), new byte[]{7});
        Files.write(store.stagedFile().toPath(), new byte[]{8});
        check(!store.removeLocalCopy(oldCustom) && store.removeLocalCopy(store.localCopies().get("custom"))
                && store.find(customB) == null && unknown.isFile() && store.stagedFile().isFile(),
                "Custom sources share one slot; deleting protects unrelated and staged files");
        check(store.find(next) == null && store.find(newer) != null
                && store.find(thedjchi) != null && store.find(rikka) != null,
                "A verified replacement prunes only the selected build");
        Files.write(store.find(newer).file().toPath(), new byte[]{9});
        check(store.find(newer) == null && store.find(rikka) != null,
                "Reject same-size corruption even without a published GitHub digest");

        byte[] fixture;
        try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(
                instrumentation.getUiAutomation().executeShellCommand("cat " + FIXTURE))) {
            fixture = in.readAllBytes();
        }
        check(fixture.length > 0 && fixture.length <= ShizukuBuildCatalog.MAX_APK_BYTES, "Signed release fixture");
        String digest = sha256(fixture);
        ShizukuReleaseClient.Release exact = release("next", "fixture", fixture, digest);
        ShizukuApkStore production = new ShizukuApkStore(app.getFilesDir());
        ShizukuApkStore.Saved real = save(production, exact, fixture);
        ShizukuBuildInstaller installer = ShizukuBuildInstaller.get(app);
        Method prepare = ShizukuBuildInstaller.class.getDeclaredMethod("prepareDownload", int.class,
                ShizukuBuildCatalog.Build.class, ShizukuReleaseClient.Release.class, long.class);
        prepare.setAccessible(true);
        // The fixture URL has no allowed download route. This succeeds only from disk.
        Object reused = prepare.invoke(installer, 0, ShizukuBuildCatalog.NEXT, exact, -1L);
        Method file = reused.getClass().getDeclaredMethod("file");
        file.setAccessible(true);
        check(real.file().equals(file.invoke(reused)), "Production installer reuses the checked signed APK");
        Uri uri = FileProvider.getUriForFile(app, app.getPackageName() + ".shizukubuilds", real.file());
        try (InputStream in = app.getContentResolver().openInputStream(uri)) {
            check(in != null && digest.equals(sha256(in.readAllBytes())), "Installer URI reads the retained APK bytes");
        }
        try {
            FileProvider.getUriForFile(app, app.getPackageName() + ".shizukubuilds", production.stagedFile());
            throw new AssertionError("The staged file must stay outside the provider root");
        } catch (IllegalArgumentException expected) {
            // The provider exposes only the directory containing published APKs.
        }
        ShizukuReleaseClient.Release wrong = release("rikka", "fixture", fixture, digest);
        save(production, wrong, fixture);
        try {
            prepare.invoke(installer, 0, ShizukuBuildCatalog.RIKKA, wrong, -1L);
            throw new AssertionError("A cache match must still pass the selected build's signing check");
        } catch (InvocationTargetException rejected) {
            check(rejected.getCause() instanceof java.io.IOException && production.find(wrong) == null
                    && production.find(exact) != null, "Reject another build's signer and preserve the good copy");
        }
        checkInstallerHandoff(installer);
    }

    private static void checkInstallerHandoff(ShizukuBuildInstaller installer) throws Exception {
        Field phase = ShizukuBuildInstaller.class.getDeclaredField("phase");
        Field installDeadline = ShizukuBuildInstaller.class.getDeclaredField("installDeadline");
        phase.setAccessible(true);
        installDeadline.setAccessible(true);
        phase.set(installer, ShizukuBuildInstaller.Phase.WAITING);
        check(installer.canCancel(), "Keep cancellation available before handing off to Android's installer");
        try {
            installDeadline.setLong(installer, System.currentTimeMillis() + 60_000);
            installer.cancel();
            check(installer.busy() && !installer.canCancel(), "Block new work while Android uses the saved APK");
        } finally {
            installDeadline.setLong(installer, 0);
            phase.set(installer, ShizukuBuildInstaller.Phase.IDLE);
        }
    }

    private static ShizukuReleaseClient.Release release(String id, String tag, byte[] bytes, String digest) {
        return release(id, tag, bytes, digest, 1);
    }

    private static ShizukuReleaseClient.Release release(String id, String tag, byte[] bytes, String digest, long assetId) {
        return new ShizukuReleaseClient.Release(id, tag, tag, "", "", "", "", "fixture.apk",
                "https://invalid.example/fixture.apk", bytes.length, assetId, digest, 0);
    }

    private static ShizukuApkStore.Saved save(ShizukuApkStore store, ShizukuReleaseClient.Release release, byte[] bytes)
            throws Exception {
        Files.write(store.stagedFile().toPath(), bytes);
        return store.publish(release, sha256(bytes));
    }

    private static String sha256(byte[] bytes) throws Exception {
        return ShizukuSigners.hex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
