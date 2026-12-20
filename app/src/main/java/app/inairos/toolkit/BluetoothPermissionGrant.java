package app.inairos.toolkit;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import java.io.File;
import java.util.concurrent.TimeUnit;

/** Fixed own-package runtime grants. No Bluetooth connection, pairing or arbitrary command API. */
final class BluetoothPermissionGrant {
    static final int CONNECT = 1, ADVERTISE = 2, BOTH = CONNECT | ADVERTISE;
    static final int CONNECT_UNKNOWN = 4, ADVERTISE_UNKNOWN = 8;
    static final int UNAVAILABLE = -1, BUSY = -2, UNKNOWN = -3;
    private static final String PACKAGE = "app.inairos.toolkit";

    enum Permission {
        CONNECT(Manifest.permission.BLUETOOTH_CONNECT, BluetoothPermissionGrant.CONNECT, CONNECT_UNKNOWN),
        ADVERTISE(Manifest.permission.BLUETOOTH_ADVERTISE, BluetoothPermissionGrant.ADVERTISE, ADVERTISE_UNKNOWN),
        NOTIFICATIONS(Manifest.permission.POST_NOTIFICATIONS, 1, 4);
        final String name;
        final int granted, unknown;
        Permission(String name, int granted, int unknown) {
            this.name = name; this.granted = granted; this.unknown = unknown;
        }
    }
    private static final Permission[] BLUETOOTH = { Permission.CONNECT, Permission.ADVERTISE };
    private static final Permission[] NOTIFICATIONS = { Permission.NOTIFICATIONS };
    interface Platform {
        int check(Permission permission, int uid) throws Exception;
        void grant(Permission permission, int user) throws Exception;
    }

    private BluetoothPermissionGrant() { }

    /** Called only after the service validates the Toolkit Binder caller and clears identity. */
    static int grant(Context context, int callerUid) {
        if (context == null) return UNAVAILABLE;
        return apply(Build.VERSION.SDK_INT, callerUid, platform(context));
    }
    static boolean grantNotification(Context context, int callerUid) {
        return context != null && applyFor(Build.VERSION.SDK_INT, 33, callerUid,
                platform(context), NOTIFICATIONS, 1) == 1;
    }
    private static Platform platform(Context context) {
        return new Platform() {
            public int check(Permission permission, int uid) {
                // Explicit UID readback includes the same Android user targeted by --user.
                return context.checkPermission(permission.name, -1, uid);
            }
            public void grant(Permission permission, int user) throws Exception {
                Process process = null;
                try {
                    process = new ProcessBuilder(command(permission, user))
                            .redirectErrorStream(true).redirectOutput(new File("/dev/null")).start();
                    process.waitFor(4, TimeUnit.SECONDS);
                    // Exit status is not permission evidence. Each permission is read back below.
                } finally { if (process != null) process.destroyForcibly(); }
            }
        };
    }

    static int apply(int sdk, int callerUid, Platform platform) {
        return applyFor(sdk, 31, callerUid, platform, BLUETOOTH, BOTH);
    }
    private static int applyFor(int sdk, int runtimeApi, int callerUid, Platform platform,
            Permission[] permissions, int complete) {
        int appId = callerUid % 100_000;
        if (callerUid < 0 || appId < 10_000 || appId > 19_999 || platform == null) return UNAVAILABLE;
        if (sdk < runtimeApi) return complete;
        int user = callerUid / 100_000;
        for (Permission permission : permissions) {
            if (Thread.currentThread().isInterrupted()) break;
            try {
                if (platform.check(permission, callerUid) == PackageManager.PERMISSION_GRANTED) continue;
            } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); break; }
            catch (Exception unavailable) { /* An explicit grant may still be attempted once. */ }
            try { platform.grant(permission, user); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); break; }
            catch (Exception unavailable) { /* Never retry a possibly completed command. */ }
        }
        int result = 0;
        for (Permission permission : permissions) {
            try {
                if (platform.check(permission, callerUid) == PackageManager.PERMISSION_GRANTED)
                    result |= permission.granted;
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt(); result |= permission.unknown;
            } catch (Exception unavailable) { result |= permission.unknown; }
        }
        return result;
    }

    static String[] command(Permission permission, int user) {
        if (permission == null || user < 0 || user > Integer.MAX_VALUE / 100_000)
            throw new IllegalArgumentException();
        return new String[]{"/system/bin/timeout", "3", "/system/bin/pm", "grant", "--user",
                Integer.toString(user), PACKAGE, permission.name};
    }

    static boolean validResult(int value) {
        if (value == UNAVAILABLE || value == BUSY || value == UNKNOWN) return true;
        return value >= 0 && (value & ~15) == 0
                && (value & (CONNECT | CONNECT_UNKNOWN)) != (CONNECT | CONNECT_UNKNOWN)
                && (value & (ADVERTISE | ADVERTISE_UNKNOWN)) != (ADVERTISE | ADVERTISE_UNKNOWN);
    }
}
