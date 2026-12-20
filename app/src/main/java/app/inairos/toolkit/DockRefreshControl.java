package app.inairos.toolkit;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcel;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;

import java.io.FileInputStream;
import java.lang.reflect.Method;
import java.security.MessageDigest;
import java.util.function.BooleanSupplier;

/** Firmware-locked follow-up for a user-requested full-scene recenter. */
final class DockRefreshControl {
    private static final String TAG = "INAIRDockRefresh";
    private static final String FINGERPRINT =
            "INAIR/Pod/Pod:14/DP2_v3.10_2011_20260722/js.20241202.122207:user/release-keys";
    private static final String FRAMEWORK_SHA =
            "b33e00c4d1ab6fc4654c5f73e997e600664678a18d402266f97777de8642c3df";
    private static final String LAUNCHER_SHA =
            "9afb5613ccdbe8a31c0fc93e48c29e4bd4c192b471e3960ebd2790eb5dab137b";
    private static volatile boolean firmwareHashesVerified;

    private DockRefreshControl() { }

    private static String sha256(String path) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (FileInputStream input = new FileInputStream(path)) {
            byte[] buffer = new byte[65536];
            int count;
            while ((count = input.read(buffer)) >= 0)
                if (count > 0) digest.update(buffer, 0, count);
        }
        StringBuilder result = new StringBuilder(64);
        for (byte value : digest.digest()) {
            result.append(Character.forDigit((value >>> 4) & 15, 16));
            result.append(Character.forDigit(value & 15, 16));
        }
        return result.toString();
    }

    private static synchronized boolean verifiedFirmwareFiles() {
        if (firmwareHashesVerified) return true;
        try {
            firmwareHashesVerified = FRAMEWORK_SHA.equals(
                    sha256("/system/framework/framework.jar"))
                    && LAUNCHER_SHA.equals(sha256(
                    "/system/priv-app/UnitySecondLauncher/UnitySecondLauncher.apk"));
        } catch (Exception unavailable) {
            return false;
        }
        return firmwareHashesVerified;
    }

    private static final class Targets {
        final int dockId;
        final int homeId;

        Targets(int dockId, int homeId) {
            this.dockId = dockId;
            this.homeId = homeId;
        }

        boolean sameIds(Targets other) {
            return other != null && dockId == other.dockId && homeId == other.homeId;
        }
    }

    private static Object hiddenDisplayValue(Display display, String method)
            throws ReflectiveOperationException {
        Method access = Display.class.getDeclaredMethod(method);
        access.setAccessible(true);
        return access.invoke(display);
    }

    private static Targets resolveTargets(Context context, boolean directRootHelper)
            throws ReflectiveOperationException {
        if (context == null || !DockRefreshIdentityPolicy.accepts(
                Process.myUid(), directRootHelper)
                || !FINGERPRINT.equals(Build.FINGERPRINT)
                || !WindowSceneControl.supported(context)
                || !verifiedFirmwareFiles()) return null;
        DisplayManager manager = context.getSystemService(DisplayManager.class);
        if (manager == null) return null;
        int dockId = -1, homeId = -1;
        for (Display display : manager.getDisplays()) {
            if (display == null) continue;
            String name = display.getName();
            boolean dock = DockDisplayIdentityPolicy.DOCK_NAME.equals(name);
            boolean home = DockDisplayIdentityPolicy.HOME_NAME.equals(name);
            if (!dock && !home) continue;
            int id = display.getDisplayId();
            Object uidValue = hiddenDisplayValue(display, "getOwnerUid");
            int ownerUid = uidValue instanceof Integer ? (Integer) uidValue : -1;
            if (!display.isValid() || !DockDisplayIdentityPolicy.matches(name,
                    (String) hiddenDisplayValue(display, "getUniqueId"),
                    (String) hiddenDisplayValue(display, "getOwnerPackageName"),
                    ownerUid, id, dock)) return null;
            if (dock) {
                if (dockId >= 0) return null;
                dockId = id;
            } else {
                if (homeId >= 0) return null;
                homeId = id;
            }
        }
        return DockDisplayIdentityPolicy.distinct(dockId, homeId)
                ? new Targets(dockId, homeId) : null;
    }

    // The sole caller's supplier performs a fresh multi-window and action-policy check.
    // Keep it adjacent to the fixed firmware/display guard without repeating the
    // same slow settings subprocess inside ready().
    private static Targets safeTargets(Context context, boolean directRootHelper,
            BooleanSupplier stillAllowed) {
        try {
            return stillAllowed.getAsBoolean()
                    ? resolveTargets(context, directRootHelper) : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            Log.w(TAG, "Dock identity unavailable; no Home event sent", unavailable);
            return null;
        }
    }

    private static int event(Object service, Class<?> api, Class<?> channel,
            int action, int homeDisplayId) throws Exception {
        Object data = channel.getMethod("createInstance").invoke(null);
        channel.getMethod("setAction", int.class).invoke(data, 1004);
        Bundle bundle = new Bundle();
        bundle.putInt("action", action);
        bundle.putInt("display_id", homeDisplayId);
        channel.getMethod("setBundle", Bundle.class).invoke(data, bundle);
        Parcel parcel = Parcel.obtain();
        byte[] wire;
        try {
            Method write = channel.getMethod("writeToParcel", Parcel.class, int.class);
            write.invoke(data, parcel, 0);
            wire = parcel.marshall();
        } finally {
            parcel.recycle();
        }
        if (wire.length == 0 || wire.length >= 4096) return -1;
        Object receipt = api.getMethod("writeParcel", long.class, byte[].class)
                .invoke(service, 16L, wire);
        return receipt instanceof Integer ? (Integer) receipt : -1;
    }

    /** One show and a finally-hide; false or a Binder exception must never replay show. */
    static boolean afterUserRecenter(Context context, boolean directRootHelper,
            BooleanSupplier stillAllowed) {
        if (stillAllowed == null) return false;
        Targets initial = safeTargets(context, directRootHelper, stillAllowed);
        if (initial == null) {
            Log.i(TAG, "Dock target unavailable; no Home event sent");
            return false;
        }
        // Let the asynchronous scene recenter settle before refreshing the Dock.
        try { Thread.sleep(100L); }
        catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return false;
        }
        int show = -1, hide = -1, hideAttempts = 0;
        long start = SystemClock.elapsedRealtime();
        Object service = null;
        Class<?> api = null, channel = null;
        boolean showAttempted = false;
        try {
            channel = Class.forName("android.service.duoping.ChannelData");
            api = Class.forName("android.duoping.IDpManager");
            service = Class.forName("android.duoping.DpManager")
                    .getMethod("getService").invoke(null);
            if (!api.isInstance(service)) return false;
            Targets current = safeTargets(context, directRootHelper, stillAllowed);
            if (!initial.sameIds(current)) {
                Log.i(TAG, "Dock target changed during settle; no Home event sent");
                return false;
            }
            showAttempted = true;
            show = event(service, api, channel, 2, current.homeId);
            if (show == 0) Thread.sleep(100L);
        } catch (Exception | LinkageError failure) {
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            Log.w(TAG, "Show submission failed or uncertain", failure);
        } finally {
            if (showAttempted && service != null && api != null && channel != null) {
                for (int attempt = 0; attempt < 2 && hide != 0; attempt++) {
                    if (attempt > 0) try { Thread.sleep(75L); }
                    catch (InterruptedException stopped) { Thread.currentThread().interrupt(); }
                    hideAttempts++;
                    try { hide = event(service, api, channel, 3, initial.homeId); }
                    catch (Exception | LinkageError failure) {
                        Log.w(TAG, "Hide submission attempt " + hideAttempts + " failed", failure);
                    }
                }
            }
            Log.i(TAG, "User recenter Dock submissions show=" + show + " hide=" + hide
                    + " hideAttempts=" + hideAttempts + " elapsedMs="
                    + (SystemClock.elapsedRealtime() - start));
        }
        return show == 0 && hide == 0;
    }
}
