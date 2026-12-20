package app.inairos.toolkit;

import android.app.AppOpsManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Process;

/**
 * Whether an app has a camera open right now: Android's camera service keeps the app's camera
 * app-op running while a camera is open. Read before a camera toggle is pressed, so a press never
 * turns off a camera that is already on, and after it, to confirm the camera came on. Helper-side
 * (shell or root). Asking about another app needs WATCH_APPOPS, which the Pod's shell holds; without
 * it Android answers "not active" instead of failing, so the permission is checked first and a
 * missing permission means unknown.
 */
final class CameraUseState {
    private static final String WATCH_APPOPS = "android.permission.WATCH_APPOPS";

    /** TRUE or FALSE, or null when it couldn't be read. */
    static Boolean inUse(Context context, String packageName) {
        if (context == null || packageName == null || packageName.isEmpty()
                || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null;
        try {
            if (context.checkPermission(WATCH_APPOPS, Process.myPid(), Process.myUid())
                    != PackageManager.PERMISSION_GRANTED) return null;
            int uid = context.getPackageManager().getPackageUid(packageName, 0);
            AppOpsManager ops = context.getSystemService(AppOpsManager.class);
            if (ops == null) return null;
            return ops.isOpActive(AppOpsManager.OPSTR_CAMERA, uid, packageName);
        } catch (PackageManager.NameNotFoundException | RuntimeException failure) {
            return null;
        }
    }

    private CameraUseState() { }
}
