package app.inairos.toolkit;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Checks, downloads and installs the Shizuku builds offered in the Shizuku controls. One job at
 * a time for the whole app, so it keeps going when the popup closes and the popup shows it again
 * when it reopens. Every APK is checked (size, SHA-256, package name,
 * pinned signing key, newer than the installed copy of the same build) before anything is installed
 * or removed. State is read and changed on the main thread.
 */
final class ShizukuBuildInstaller {
    static final String TAG = "INAIRShizukuBuilds";
    interface Listener { void changed(); }
    /** TRUST holds a custom source's first download until its signing certificate is trusted or declined. */
    enum Phase { IDLE, DOWNLOADING, INSTALLING, WAITING, DONE, FAILED, TRUST }

    /**
     * A custom source without a saved fingerprint, downloaded once: Shizuku's package with exactly one
     * signing certificate. Nothing is saved or installed until the user trusts it; then these same bytes install
     * through the usual checks against the now-saved fingerprint.
     */
    record TrustCandidate(ShizukuBuildCatalog.Build build, ShizukuReleaseClient.Release release, String sha256,
            String signer, String versionName, long versionCode) {}

    private static ShizukuBuildInstaller instance;
    private static final long REMOVAL_WAIT_MS = 3 * 60 * 1000L;

    private final Context app;
    private final ShizukuApkStore apkStore;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService checks = Executors.newSingleThreadExecutor(r -> daemon(r, "inair-shizuku-release"));
    private final ExecutorService jobs = Executors.newSingleThreadExecutor(r -> daemon(r, "inair-shizuku-download"));
    private final Set<Listener> listeners = new LinkedHashSet<>();
    private final Map<String, ShizukuReleaseClient.Release> releases = new HashMap<>();
    private final Map<String, String> checkErrors = new HashMap<>();
    private final Set<String> checking = new HashSet<>();

    private Map<String,ShizukuApkStore.LocalCopy> localCopies = java.util.Collections.emptyMap();
    private boolean deletingCopy, lastBusy;
    private Phase phase = Phase.IDLE;
    private ShizukuBuildCatalog.Build jobBuild;
    private String message = "";
    private Transfer transfer;

    /** Written only by the worker for this download. A reopened chooser samples the same transfer. */
    static final class Transfer {
        final long size, started;
        private volatile long received, lastWrite;

        Transfer(long size, long started) {
            this.size = size;
            this.started = started;
        }

        void written(long total, long now) {
            lastWrite = now;
            received = total;
        }

        record Reading(int percent, String amount, String time) {}

        Reading read(long now) {
            long bytes = received;
            long elapsed = Math.max(0, now - started);
            String time;
            if (bytes == size) time = "Finishing…";
            else if (bytes == 0) time = "Connecting…";
            else if (now - lastWrite >= 2500) time = "Waiting for data…";
            else if (elapsed < 1000 || bytes < 32768) time = "Estimating time…";
            else {
                long seconds = (long) Math.ceil((size - bytes) * (double) elapsed / bytes / 1000);
                time = seconds > 60 ? "Over a minute left" : "About " + Math.max(1, seconds) + " s left";
            }
            return new Reading((int) Math.min(99, bytes * 100 / Math.max(1, size)),
                    String.format(Locale.ROOT, "%.2f of %.2f MB", bytes / 1e6, size / 1e6), time);
        }
    }
    private volatile int generation;  // read by the download thread to stop a cancelled download
    private WeakReference<Activity> owner = new WeakReference<>(null);
    // A verified APK selected for the active install, including while Android prompts are open.
    private Download ready;
    private long removalDeadline, permissionDeadline, installDeadline;
    // The first download waiting for the trust question (its bytes stay in the staged file).
    private TrustCandidate trust;
    /** MainActivity forwards this request's result to onInstallerResult. */
    static final int REQUEST_INSTALL = 8521;
    private boolean freshInstall;

    private record Download(File file, String sha256, long versionCode, boolean reused) {}

    private ShizukuBuildInstaller(Context context) {
        app = context.getApplicationContext();
        apkStore = new ShizukuApkStore(app.getFilesDir());
    }

    static synchronized ShizukuBuildInstaller get(Context context) {
        if (instance == null) instance = new ShizukuBuildInstaller(context);
        return instance;
    }

    void addListener(Listener listener) {
        if (listeners.add(listener)) refreshLocalCopies();
    }

    ShizukuApkStore.LocalCopy localCopy(String slot) { return localCopies.get(slot); }

    private void refreshLocalCopies() {
        jobs.execute(() -> {
            Map<String,ShizukuApkStore.LocalCopy> found = apkStore.localCopies();
            main.post(() -> {
                if (!found.equals(localCopies)) { localCopies=found; notifyChanged(); }
            });
        });
    }

    void deleteLocalCopy(ShizukuApkStore.LocalCopy shown, java.util.function.Consumer<String> feedback) {
        if (busy() || shown == null || !shown.equals(localCopies.get(shown.slot()))) {
            feedback.accept("The saved download changed or is in use. Check it again.");
            return;
        }
        deletingCopy=true;
        notifyChanged();
        jobs.execute(() -> {
            String message;
            try {
                message=apkStore.removeLocalCopy(shown) ? "Saved APK deleted." : "The saved download changed. Check it again.";
            } catch (IOException | SecurityException unavailable) {
                message="Couldn’t delete the saved APK. Check it again.";
            }
            Map<String,ShizukuApkStore.LocalCopy> found=apkStore.localCopies();
            String result=message;
            main.post(() -> {
                localCopies=found;
                deletingCopy=false;
                notifyChanged();
                feedback.accept(result);
            });
        });
    }
    void removeListener(Listener listener) { listeners.remove(listener); }

    Phase phase() { return phase; }
    ShizukuBuildCatalog.Build jobBuild() { return jobBuild; }
    String message() { return message; }
    Transfer transfer() { return phase == Phase.DOWNLOADING ? transfer : null; }
    boolean busy() {
        return deletingCopy || phase == Phase.DOWNLOADING || phase == Phase.INSTALLING || phase == Phase.WAITING || phase == Phase.TRUST;
    }
    boolean canCancel() {
        return phase == Phase.DOWNLOADING || phase == Phase.TRUST || (phase == Phase.WAITING && installDeadline == 0);
    }
    /** The first download waiting for the trust question, or null. */
    TrustCandidate trustCandidate() { return phase == Phase.TRUST ? trust : null; }

    // ---- Release checks ----

    ShizukuReleaseClient.Release release(ShizukuBuildCatalog.Build build) {
        ShizukuReleaseClient.Release known = releases.get(build.id());
        if (known == null) {
            known = ShizukuReleaseClient.cached(app, build);
            if (known != null) releases.put(build.id(), known);
        }
        return known;
    }

    boolean checking(ShizukuBuildCatalog.Build build) { return checking.contains(build.id()); }
    String checkError(ShizukuBuildCatalog.Build build) { return checkErrors.get(build.id()); }

    void forgetCustom(ShizukuBuildCatalog.Build build) {
        if (build == null || !build.custom()) return;
        releases.remove(build.id());
        checkErrors.remove(build.id());
    }

    /** Checks GitHub for the build's latest release; a recent result is reused unless forced. */
    void check(ShizukuBuildCatalog.Build build, boolean force) {
        if (build.custom()) {
            ShizukuReleaseClient.Release current = releases.get(build.id());
            long age = current == null ? Long.MAX_VALUE : System.currentTimeMillis() - current.checkedAt();
            if (!force && age >= 0 && age < ShizukuReleaseClient.CACHE_MS) return;
        }
        if (!checking.add(build.id())) return;
        Log.i(TAG, "Release check started build=" + build.id() + " force=" + force);  // Pairs with "Release check build="
        notifyChanged();
        checks.execute(() -> {
            ShizukuReleaseClient.Release found = null;
            String error = null;
            try {
                found = ShizukuReleaseClient.latest(app, build, force);
            } catch (IOException failed) {
                error = failed.getMessage();
            }
            ShizukuReleaseClient.Release result = found;
            String problem = error;
            main.post(() -> {
                checking.remove(build.id());
                if (build.custom() && !build.equals(CustomShizukuSource.load(app))) return;
                if (result != null) {
                    releases.put(build.id(), result);
                    checkErrors.remove(build.id());
                } else {
                    checkErrors.put(build.id(), problem == null ? "Couldn't check GitHub." : problem);
                }
                Log.i(TAG, "Release check build=" + build.id() + " ok=" + (result != null));
                notifyChanged();
            });
        });
    }

    // ---- Install jobs ----

    /**
     * Starts the offer for the build. The owner activity launches Android's prompts (kept weakly);
     * the helper routes need Toolkit's connected helper.
     */
    void start(Activity activity, ShizukuBuildCatalog.Build build, ShizukuBuildCatalog.Offer offer,
            ShizukuBuildCatalog.Route route, PrivilegeBridge bridge) {
        if (busy() || route == ShizukuBuildCatalog.Route.NONE) return;
        if (build.custom() && (build.signerSha256().isEmpty() || !build.equals(CustomShizukuSource.load(app))
                || (route != ShizukuBuildCatalog.Route.ANDROID_INSTALL
                && route != ShizukuBuildCatalog.Route.ANDROID_UNINSTALL_FIRST))) return;
        ShizukuReleaseClient.Release release = release(build);
        owner = new WeakReference<>(activity);
        int job = ++generation;
        jobBuild = build;
        freshInstall = offer != ShizukuBuildCatalog.Offer.UPDATE;
        if (release == null || !release.installable() || !build.id().equals(release.buildId())) {
            fail("This release has no APK Toolkit can install. Use View on GitHub.");
            return;
        }
        PackageInfo installed = ShizukuSigners.installed(app.getPackageManager());
        long sameBuildVersion = ShizukuSigners.matches(build, installed)
                ? installed.getLongVersionCode() : -1;
        ready = null;
        phase = Phase.DOWNLOADING;
        transfer = null;
        message = "Checking saved APK for " + build.fullName() + " " + release.version() + "…";
        notifyChanged();
        jobs.execute(() -> {
            Download download = null;
            String problem = null;
            try {
                download = prepareDownload(job, build, release, sameBuildVersion);
            } catch (IOException failed) {
                problem = failed.getMessage();
                if (problem == null) problem = "Toolkit could not prepare the Shizuku APK.";
            } catch (Exception failed) {
                problem = "The download failed.";
            }
            Download done = download;
            String reason = problem;
            main.post(() -> {
                if (job != generation) return;
                if (reason != null) {
                    fail(reason);
                    return;
                }
                if (build.custom() && (!build.equals(CustomShizukuSource.load(app))
                        || !sameInstallation(installed, ShizukuSigners.installed(app.getPackageManager())))) {
                    fail("Shizuku or its source changed. Review the install and try again.");
                    return;
                }
                ready = done;
                proceed(job, build, route, done, bridge);
            });
        });
    }

    /**
     * A custom source's first install without a saved fingerprint. Downloads the release's APK (the usual host,
     * size and checksum checks), reads its package and signing certificate, and holds it for the trust question.
     */
    void inspect(ShizukuBuildCatalog.Build build) {
        if (busy() || !build.custom() || !build.signerSha256().isEmpty()
                || !build.equals(CustomShizukuSource.load(app))) return;
        ShizukuReleaseClient.Release release = release(build);
        int job = ++generation;
        jobBuild = build;
        ready = null;
        trust = null;
        freshInstall = true;
        if (release == null || !release.installable() || !build.id().equals(release.buildId())) {
            fail("This release has no APK Toolkit can install. Use View on GitHub.");
            return;
        }
        phase = Phase.DOWNLOADING;
        transfer = null;
        message = "Downloading " + build.fullName() + " " + release.version() + " to read its signing certificate…";
        notifyChanged();
        jobs.execute(() -> {
            TrustCandidate found = null;
            String problem = null;
            File staged = apkStore.stagedFile();
            try {
                delete(staged);
                String sha256 = download(job, release, staged);
                PackageInfo info = ShizukuSigners.archive(app.getPackageManager(), staged.getPath());
                problem = trustRefusal(info);
                if (problem == null) found = new TrustCandidate(build, release, sha256, ShizukuSigners.signer(info),
                        info.versionName == null ? release.version() : info.versionName, info.getLongVersionCode());
            } catch (IOException failed) {
                problem = failed.getMessage() == null ? "The download failed." : failed.getMessage();
            } catch (Exception failed) {
                problem = "The download failed.";
            }
            if (found == null) delete(staged);
            TrustCandidate candidate = found;
            String reason = problem;
            main.post(() -> {
                if (job != generation) {
                    jobs.execute(() -> delete(apkStore.stagedFile()));
                    return;
                }
                if (candidate == null) {
                    fail(reason);
                } else if (!build.equals(CustomShizukuSource.load(app))) {
                    jobs.execute(() -> delete(apkStore.stagedFile()));
                    fail("The custom source changed. Review it and try again.");
                } else {
                    trust = candidate;
                    phase = Phase.TRUST;
                    transfer = null;
                    message = "Check the signing certificate to continue.";
                    Log.i(TAG, "Custom source download held for trust build=" + build.id());
                    notifyChanged();
                }
            });
        });
    }

    /** Why a first download can't be offered for trust (null when it can). Pure. */
    static String trustRefusal(PackageInfo info) {
        if (info == null) return "The download isn't a readable app. Nothing was installed.";
        if (!ShizukuBuildCatalog.PACKAGE.equals(info.packageName)) return "The download isn't Shizuku. Nothing was installed.";
        if (ShizukuSigners.signer(info) == null)
            return "This APK doesn't have exactly one signing certificate, so Toolkit can't offer to trust it. "
                    + "Nothing was installed.";
        return null;
    }

    /**
     * The user trusts the held download's certificate. Saves the source with that fingerprint, keeps the checked
     * APK for it (the same bytes), and reports the trusted source; the caller then installs it as usual, which checks
     * the APK against the fingerprint again. Null in {@code done} when the source changed or the APK couldn't be kept.
     */
    void acceptTrust(TrustCandidate candidate, java.util.function.Consumer<ShizukuBuildCatalog.Build> done) {
        if (phase != Phase.TRUST || trust == null || trust != candidate) { done.accept(null); return; }
        int job = generation;
        if (!candidate.build().equals(CustomShizukuSource.load(app))) {
            declineTrust();
            fail("The custom source changed. Review it and try again.");
            done.accept(null);
            return;
        }
        ShizukuBuildCatalog.Build trusted = CustomShizukuSource.parse(candidate.build().pageUrl(), candidate.signer());
        ShizukuReleaseClient.Release rekeyed = ShizukuReleaseClient.forBuild(candidate.release(), trusted.id());
        jobs.execute(() -> {
            boolean kept;
            try {
                apkStore.publish(rekeyed, candidate.sha256());
                kept = true;
            } catch (IOException failed) {
                delete(apkStore.stagedFile());
                kept = false;
            }
            boolean saved = kept;
            main.post(() -> {
                if (job != generation || trust != candidate) { done.accept(null); return; }
                trust = null;
                if (!saved) {
                    fail("Toolkit could not keep the checked APK. Nothing was trusted or installed.");
                    done.accept(null);
                    return;
                }
                CustomShizukuSource.save(app, trusted);
                releases.remove(candidate.build().id());
                checkErrors.remove(candidate.build().id());
                releases.put(trusted.id(), rekeyed);
                phase = Phase.IDLE;
                message = "";
                transfer = null;
                jobBuild = null;
                Log.i(TAG, "Custom source trusted build=" + trusted.id());
                notifyChanged();
                done.accept(trusted);
            });
        });
    }

    /** The user didn't trust the certificate: the download is deleted and nothing is saved. */
    void declineTrust() {
        if (phase != Phase.TRUST) return;
        generation++;
        trust = null;
        phase = Phase.IDLE;
        message = "";
        transfer = null;
        jobs.execute(() -> delete(apkStore.stagedFile()));
        Log.i(TAG, "Custom source trust declined");
        notifyChanged();
    }

    /** Cancels a download or stops waiting for Android; an install already handed over cannot be cancelled. */
    void cancel() {
        if (!canCancel()) return;
        if (phase == Phase.TRUST) { declineTrust(); return; }
        generation++;
        removalDeadline = 0;
        permissionDeadline = 0;
        installDeadline = 0;
        phase = Phase.IDLE;
        message = "";
        transfer = null;
        notifyChanged();
    }

    /**
     * Called with the installed state whenever the popup refreshes: continues once Android removed the old build or
     * allowed installs, but only when the popup is in front again (not while Android's page is still open).
     */
    void onPackageState(boolean installed, boolean foreground) {
        if (phase == Phase.WAITING && installDeadline > 0 && ready != null && jobBuild != null) {
            if (installedNow(jobBuild, ready.versionCode())) succeed(jobBuild);
            else if (System.currentTimeMillis() > installDeadline)
                fail("Not installed. Tap " + (freshInstall ? "Install" : "Update") + " to try again.");
            return;
        }
        if (phase == Phase.WAITING && permissionDeadline > 0 && ready != null && jobBuild != null) {
            if (foreground && app.getPackageManager().canRequestPackageInstalls()) {
                permissionDeadline = 0;
                androidInstall(generation, jobBuild, ready);
            } else if (System.currentTimeMillis() > permissionDeadline) {
                fail("Toolkit wasn't allowed to install apps, so nothing was installed.");
            }
            return;
        }
        if (phase == Phase.WAITING && removalDeadline > 0) {
            if (!installed && foreground && ready != null && jobBuild != null) {
                removalDeadline = 0;
                Log.i(TAG, "Old Shizuku removed; installing build=" + jobBuild.id());
                proceed(generation, jobBuild, ShizukuBuildCatalog.Route.ANDROID_INSTALL, ready, null);
            } else if (System.currentTimeMillis() > removalDeadline) {
                removalDeadline = 0;
                fail("The installed Shizuku was not removed, so nothing was installed.");
            }
        }
    }

    private void proceed(int job, ShizukuBuildCatalog.Build build, ShizukuBuildCatalog.Route route, Download download,
            PrivilegeBridge bridge) {
        switch (route) {
            case HELPER:
            case HELPER_REPLACE:
                phase = Phase.INSTALLING;
                transfer = null;
                message = "Installing " + build.fullName() + (download.reused() ? " from the saved APK…" : "…");
                notifyChanged();
                bridge.installShizukuPackage(download.file(), download.sha256(),
                        route == ShizukuBuildCatalog.Route.HELPER_REPLACE,
                        result -> afterHelper(job, build, route, download, result));
                break;
            case ANDROID_UNINSTALL_FIRST:
                Intent remove = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + ShizukuBuildCatalog.PACKAGE));
                if (build.custom() && !targetSystemActivity(remove)) {
                    fail("Android’s uninstall prompt could not be opened.");
                    return;
                }
                phase = Phase.WAITING;
                transfer = null;
                removalDeadline = System.currentTimeMillis() + REMOVAL_WAIT_MS;
                message = "Remove the installed Shizuku in Android's prompt. " + build.fullName()
                        + (download.reused() ? " installs from the saved APK next." : " installs next.");
                notifyChanged();
                launch(remove);
                break;
            case ANDROID_INSTALL:
                androidInstall(job, build, download);
                break;
            default:
                fail("Nothing to install.");
        }
    }

    private void afterHelper(int job, ShizukuBuildCatalog.Build build, ShizukuBuildCatalog.Route route,
            Download download, String result) {
        if (job != generation) return;
        Log.i(TAG, "Helper install build=" + build.id() + " result=" + result);
        if (installedNow(build, download.versionCode())) {
            succeed(build);
            return;
        }
        if ("unavailable".equals(result) && route == ShizukuBuildCatalog.Route.HELPER) {
            androidInstall(job, build, download);  // No helper after all: Android's prompt instead.
            return;
        }
        switch (result) {
            case "removed-not-installed":
                fail("The old Shizuku was removed but installing " + build.fullName() + " failed. Tap Install to try again.");
                break;
            case "not-newer":
                fail("The installed version is already this release or newer.");
                break;
            case "digest-mismatch": case "wrong-package": case "wrong-signer": case "invalid":
                delete(download.file());
                ready = null;
                fail("The helper refused the download (" + result + "). Nothing was installed.");
                break;
            case "needs-root": case "needs-replace":
                fail("Removing another Shizuku needs Toolkit's Root access. Android's prompts are used without it.");
                break;
            default:
                fail("Installing didn't finish (" + result + "). Check the Shizuku status and try again.");
        }
    }

    private void androidInstall(int job, ShizukuBuildCatalog.Build build, Download download) {
        if (build.custom() && !build.equals(CustomShizukuSource.load(app))) {
            fail("The custom source changed. Review it and try again.");
            return;
        }
        PackageManager pm = app.getPackageManager();
        if (!pm.canRequestPackageInstalls()) {
            // Continues by itself once allowed (onPackageState), within the same wait as a removal.
            phase = Phase.WAITING;
            transfer = null;
            permissionDeadline = System.currentTimeMillis() + REMOVAL_WAIT_MS;
            message = "Allow Toolkit to install apps in the Android setting that opened. The install continues when you come back.";
            notifyChanged();
            launch(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + app.getPackageName())));
            return;
        }
        // The way a file manager installs an APK. INAIR's installer rejects a session another app commits
        // (it sends both accept and reject: "User rejected permissions"), but installs it fine when it copies the
        // APK itself (Android's installer via a content Uri). Success is read from the installed version.
        Uri apk;
        try {
            apk = androidx.core.content.FileProvider.getUriForFile(app, app.getPackageName() + ".shizukubuilds",
                    download.file());
        } catch (Exception unavailable) {
            fail("Android's installer could not be given the download.");
            return;
        }
        Intent intent = installIntent(apk);
        if (build.custom() && !targetSystemActivity(intent)) {
            fail("Android’s installer could not be opened. Use View on GitHub.");
            return;
        }
        phase = Phase.WAITING;
        transfer = null;
        installDeadline = System.currentTimeMillis() + REMOVAL_WAIT_MS;
        message = download.reused()
                ? "Using the saved APK. Confirm the install in Android's installer."
                : "Confirm the install in Android's installer.";
        notifyChanged();
        launchForResult(intent);
    }

    private boolean targetSystemActivity(Intent intent) {
        android.content.pm.ResolveInfo resolved = app.getPackageManager().resolveActivity(intent,
                PackageManager.MATCH_SYSTEM_ONLY | PackageManager.MATCH_DEFAULT_ONLY);
        if (resolved == null || resolved.activityInfo == null) return false;
        intent.setClassName(resolved.activityInfo.packageName, resolved.activityInfo.name);
        return true;
    }

    @SuppressWarnings("deprecation")  // ACTION_INSTALL_PACKAGE: the only installer intent that returns a result.
    private static Intent installIntent(Uri apk) {
        return new Intent(Intent.ACTION_INSTALL_PACKAGE)
                .setDataAndType(apk, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .putExtra(Intent.EXTRA_RETURN_RESULT, true);
    }

    /** From MainActivity: Android's installer closed. The installed version decides; this only reports early. */
    void onInstallerResult(int resultCode, Intent data) {
        int code = data == null ? 0 : data.getIntExtra("android.intent.extra.INSTALL_RESULT", 0);
        Log.i(TAG, "Installer closed result=" + resultCode + " installResult=" + code);
        if (phase != Phase.WAITING || installDeadline == 0 || jobBuild == null || ready == null) return;
        if (installedNow(jobBuild, ready.versionCode())) {
            succeed(jobBuild);
        } else if (resultCode == Activity.RESULT_CANCELED) {
            fail("The install was cancelled. Tap " + (freshInstall ? "Install" : "Update") + " to try again.");
        } else if (resultCode != Activity.RESULT_OK) {
            fail("Android didn't install it" + (code != 0 ? " (code " + code + ")." : "."));
        }
        // RESULT_OK before the new version shows: onPackageState confirms it.
    }
    private void succeed(ShizukuBuildCatalog.Build build) {
        ready = null;
        removalDeadline = 0;
        installDeadline = 0;
        phase = Phase.DONE;
        transfer = null;
        message = freshInstall
                ? build.fullName() + " is installed. Open it to pair and start Shizuku, then authorize Toolkit."
                : build.fullName() + " is updated.";
        Log.i(TAG, "Installed build=" + build.id() + " fresh=" + freshInstall);
        notifyChanged();
    }

    private void fail(String reason) {
        removalDeadline = 0;
        permissionDeadline = 0;
        installDeadline = 0;
        phase = Phase.FAILED;
        transfer = null;
        message = reason;
        notifyChanged();
    }

    private boolean installedNow(ShizukuBuildCatalog.Build build, long versionCode) {
        PackageInfo now = ShizukuSigners.installed(app.getPackageManager());
        return ShizukuSigners.matches(build, now) && now.getLongVersionCode() == versionCode;
    }

    static boolean sameInstallation(PackageInfo before, PackageInfo now) {
        if (before == null || now == null) return before == now;
        return before.firstInstallTime == now.firstInstallTime && before.lastUpdateTime == now.lastUpdateTime
                && before.getLongVersionCode() == now.getLongVersionCode()
                && java.util.Objects.equals(ShizukuSigners.signer(before), ShizukuSigners.signer(now));
    }

    private void launch(Intent intent) {
        Activity activity = owner.get();
        try {
            if (activity != null && !activity.isFinishing() && !activity.isDestroyed()) activity.startActivity(intent);
            else app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception unavailable) {
            fail("Android's prompt could not be opened.");
        }
    }

    /** Android's installer from the owner activity, which forwards its result (MainActivity.onActivityResult). */
    private void launchForResult(Intent intent) {
        Activity activity = owner.get();
        try {
            if (activity != null && !activity.isFinishing() && !activity.isDestroyed())
                activity.startActivityForResult(intent, REQUEST_INSTALL);
            else app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception unavailable) {
            fail("Android's installer could not be opened.");
        }
    }

    // ---- Download (worker thread) ----

    private Download prepareDownload(int job, ShizukuBuildCatalog.Build build,
            ShizukuReleaseClient.Release release, long sameBuildVersion) throws IOException {
        delete(apkStore.stagedFile());
        ShizukuApkStore.Saved saved = apkStore.find(release);
        if (saved != null) {
            PackageInfo info = ShizukuSigners.archive(app.getPackageManager(), saved.file().getPath());
            if (refusal(build, info, -1) == null) {
                requireInstallable(build, info, sameBuildVersion);
                return new Download(saved.file(), saved.sha256(), info.getLongVersionCode(), true);
            }
            if (info != null) delete(saved.file());
        }
        if (job != generation) throw new IOException("Cancelled.");
        File staged = apkStore.stagedFile();
        try {
            String sha256 = download(job, release, staged);
            PackageInfo info = ShizukuSigners.archive(app.getPackageManager(), staged.getPath());
            requireInstallable(build, info, sameBuildVersion);
            if (job != generation) throw new IOException("Cancelled.");
            ShizukuApkStore.Saved checked = apkStore.publish(release, sha256);
            return new Download(checked.file(), checked.sha256(), info.getLongVersionCode(), false);
        } finally {
            delete(staged);
        }
    }

    private void requireInstallable(ShizukuBuildCatalog.Build build, PackageInfo info, long installedVersion)
            throws IOException {
        String reason = refusal(build, info, installedVersion);
        if (reason != null) throw new IOException(reason);
    }

    private String download(int job, ShizukuReleaseClient.Release release, File part)
            throws IOException {
        long expected = release.assetSize();
        Transfer current = new Transfer(expected, android.os.SystemClock.elapsedRealtime());
        main.post(() -> showTransfer(job, current));
        URL url = new URL(release.assetUrl());
        HttpURLConnection connection = null;
        try {
            for (int hop = 0; ; hop++) {
                if (!allowedHost(url, hop)) throw new IOException("The download pointed somewhere unexpected.");
                connection = (HttpURLConnection) url.openConnection();
                connection.setInstanceFollowRedirects(false);
                connection.setConnectTimeout(10_000);
                connection.setReadTimeout(20_000);
                connection.setRequestProperty("User-Agent", "INAIR-OS-Toolkit/" + BuildConfig.VERSION_NAME);
                int code = connection.getResponseCode();
                if (code >= 300 && code < 400 && hop < 5) {
                    String location = connection.getHeaderField("Location");
                    connection.disconnect();
                    if (location == null) throw new IOException("The download pointed somewhere unexpected.");
                    url = new URL(url, location);
                    continue;
                }
                if (code != 200) throw new IOException("The download failed (HTTP " + code + ").");
                break;
            }
            long length = connection.getContentLengthLong();
            if (length > 0 && length != expected) throw new IOException("The download's size didn't match GitHub's.");
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            long total = 0;
            try (InputStream in = connection.getInputStream(); OutputStream out = new FileOutputStream(part)) {
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    if (job != generation) throw new IOException("Cancelled.");
                    total += count;
                    if (total > expected || total > ShizukuBuildCatalog.MAX_APK_BYTES)
                        throw new IOException("The download was larger than GitHub said.");
                    digest.update(buffer, 0, count);
                    out.write(buffer, 0, count);
                    current.written(total, android.os.SystemClock.elapsedRealtime());
                }
            }
            if (total != expected) throw new IOException("The download was incomplete.");
            main.post(() -> showTransfer(job, null));
            String sha = ShizukuSigners.hex(digest.digest());
            if (!release.assetDigest().isEmpty() && !release.assetDigest().equals(sha))
                throw new IOException("The download didn't match GitHub's checksum. Nothing was installed.");
            return sha;
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IOException("The download could not be checked.");
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    /** Package name, pinned key and version; null when it may be installed, else the reason shown. */
    private String refusal(ShizukuBuildCatalog.Build build, PackageInfo info, long sameBuildVersion) {
        if (info == null) return "The download isn't a readable app. Nothing was installed.";
        ShizukuBuildCatalog.Build signedBy = ShizukuSigners.matches(build, info) ? build : null;
        String reason = ShizukuBuildCatalog.verify(build, info.packageName, signedBy,
                info.getLongVersionCode(), sameBuildVersion);
        if (reason == null) return null;
        Log.i(TAG, "Download refused build=" + build.id() + " reason=" + reason);
        switch (reason) {
            case "wrong-package": return "The download isn't Shizuku. Nothing was installed.";
            case "wrong-signer": return build.custom()
                    ? "The APK signer does not match the saved fingerprint. Nothing was installed."
                    : "The download isn't signed with " + build.owner() + "'s key. Nothing was installed.";
            default: return "The installed version is already this release or newer.";
        }
    }

    private static boolean allowedHost(URL url, int hop) {
        if (!"https".equalsIgnoreCase(url.getProtocol())) return false;
        String host = url.getHost() == null ? "" : url.getHost().toLowerCase(Locale.ROOT);
        return host.equals("github.com") || hop > 0 && host.endsWith(".githubusercontent.com");
    }

    private void showTransfer(int job, Transfer current) {
        if (job != generation || phase != Phase.DOWNLOADING) return;
        transfer = current;
        message = current == null ? "Verifying APK…" : "Downloading";
        notifyChanged();
    }

    private void notifyChanged() {
        boolean active=busy();
        if(lastBusy && !active) refreshLocalCopies();
        lastBusy=active;
        for (Listener listener : listeners.toArray(new Listener[0])) listener.changed();
    }

    private static void delete(File file) {
        //noinspection ResultOfMethodCallIgnored
        if (file != null) file.delete();
    }

    private static Thread daemon(Runnable runnable, String name) {
        Thread thread = new Thread(runnable, name);
        thread.setDaemon(true);
        return thread;
    }
}
