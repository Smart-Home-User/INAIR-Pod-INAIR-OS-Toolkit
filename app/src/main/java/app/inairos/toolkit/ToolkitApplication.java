package app.inairos.toolkit;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;

/** Passive catch-up when Android allows the ordinary host process to exist. */
public final class ToolkitApplication extends Application {
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(base);
        // Content providers start after this and before onCreate; the Shizuku provider must not take Sui by itself
        // (Toolkit asks Sui once in onCreate, by the Sui / Shizuku app choice).
        ShizukuSource.beforeProviders();
    }

    @Override public void onCreate() {
        super.onCreate();
        // Never bootstrap from the root/Shizuku daemon or another package process.
        if (Process.myUid() != getApplicationInfo().uid
                || !getPackageName().equals(Application.getProcessName())) return;
        // Sui (the Magisk module) hands its Shizuku interface only to apps that ask for it at startup; without Sui
        // (or with the Shizuku app chosen in Shizuku controls) the Shizuku app's interface is used as before.
        ShizukuSource.init(this);
        ShizukuApp.init(this);
        ToolkitWallpaperMode.initialize(this);
        DrawGestureStore.initializeLivePreview(this);
        if (AppPreferences.hasQrRecoveryWork(this)) {
            new Thread(() -> AppPreferences.recoverQrDeletion(this), "QR cleanup").start();
        }
        RootBootHelperSettings.sync(this);
        new Handler(Looper.getMainLooper()).post(() ->
                BootRecoveryCoordinator.onProcessAvailable(this, false));
    }
}
