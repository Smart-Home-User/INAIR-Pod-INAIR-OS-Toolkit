package app.inairos.toolkit;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.util.Log;
import android.util.SparseArray;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.List;
import app.inairos.toolkit.ShizukuPairingCodes.State;

/**
 * Toolkit's pairing-code reader (an accessibility service, off until the person turns it on). Android shows the
 * wireless-debugging pairing code only in its own Settings dialog, so this is the one way to read it without Root or
 * Shizuku. It receives events from the Settings app only (packageNames in its config) and reads only the dialog's code
 * field (com.android.settings:id/pairing_code):
 * - Shizuku is waiting for a code → the 6 digits go to Shizuku through ShizukuPairingRelay (once per waiting period);
 * - Shizuku isn't pairing yet → no window: on INAIR OS any window in front closes the dialog and cancels its
 *   code. Toolkit may simply have missed Shizuku's request (INAIR can close Toolkit, which disconnects its notification
 *   listener), so the reader asks Android once per dialog to reconnect the listener; Shizuku's notification is then
 *   read again and the code goes in.
 * The code is never logged, stored or sent anywhere else. Main thread only (accessibility and listener callbacks).
 */
public final class ShizukuPairingCodeReader extends AccessibilityService {
    static final String TAG = ShizukuPairingRelay.TAG;
    static final String SETTINGS = "com.android.settings";
    static final String CODE_ID = SETTINGS + ":id/pairing_code";

    private static ShizukuPairingCodeReader running;
    /** The dialog the listener reconnect was asked for; static so Android rebinding the reader doesn't repeat it. */
    private static int rebindWindowId = -1;

    @Override protected void onServiceConnected() {
        running = this;
        Log.i(TAG, "Pairing-code reader on");
        RemoteCastNotificationService.rebindIfUnbound(this, false);  // Shizuku's request comes through the listener
        check(true);
    }

    @Override public boolean onUnbind(Intent intent) {
        if (running == this) running = null;
        return super.onUnbind(intent);
    }

    @Override public void onDestroy() {
        if (running == this) running = null;
        super.onDestroy();
    }

    @Override public void onInterrupt() {}

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getPackageName() == null || !SETTINGS.contentEquals(event.getPackageName())) return;
        check(false);
    }

    /** Shizuku started waiting for a code: read Android's pairing dialog if it is already open. */
    static void shizukuWaiting() {
        ShizukuPairingCodeReader reader = running;
        if (reader != null) reader.check(true);
    }

    /** True while Android has the reader bound (it is turned on in Accessibility settings). */
    static boolean isOn() { return running != null; }

    /** Whether the reader is turned on in Android's Accessibility settings (even if not bound yet). */
    static boolean isEnabled(Context context) {
        String enabled = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null) return false;
        ComponentName me = new ComponentName(context, ShizukuPairingCodeReader.class);
        for (String entry : enabled.split(":")) {
            ComponentName name = ComponentName.unflattenFromString(entry);
            if (me.equals(name)) return true;
        }
        return false;
    }

    private void check(boolean fromRelay) {
        State state = ShizukuPairingRelay.state();
        if (state != State.WAITING && state != State.NONE && state != State.SEARCHING) return;
        int[] windowId = {-1};
        String code = findCode(windowId);
        if (code == null) return;  // Android's pairing dialog isn't showing
        if (state == State.WAITING) {
            if (ShizukuPairingRelay.sentThisPeriod()) return;
            ShizukuPairingRelay.Send result = ShizukuPairingRelay.send(this, code);
            Log.i(TAG, "Pairing code read from Android's pairing dialog: " + result);  // never the code
        } else if (state == State.NONE && windowId[0] != rebindWindowId) {
            // The dialog is open but Toolkit knows of no Shizuku request; never a window here (it closes the
            // dialog). Reconnect the notification listener in case it missed Shizuku's request.
            rebindWindowId = windowId[0];
            Log.i(TAG, "Pairing dialog open while Shizuku isn't pairing; listener "
                    + (RemoteCastNotificationService.isConnected() ? "connected" : "reconnect asked"));
            RemoteCastNotificationService.rebindIfUnbound(this, true);
        }
    }

    /** The 6 digits in Settings' pairing-code field on any display, or null. */
    private String findCode(int[] windowId) {
        java.util.ArrayList<AccessibilityWindowInfo> windows = new java.util.ArrayList<>();
        try {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                SparseArray<List<AccessibilityWindowInfo>> all = getWindowsOnAllDisplays();
                for (int i = 0; i < all.size(); i++) windows.addAll(all.valueAt(i));
            } else {
                windows.addAll(getWindows());
            }
        } catch (RuntimeException unavailable) {
            return null;
        }
        for (AccessibilityWindowInfo window : windows) {
            AccessibilityNodeInfo root = window.getRoot();
            if (root == null || root.getPackageName() == null || !SETTINGS.contentEquals(root.getPackageName())) continue;
            List<AccessibilityNodeInfo> fields = root.findAccessibilityNodeInfosByViewId(CODE_ID);
            for (AccessibilityNodeInfo field : fields) {
                if (field.getPackageName() == null || !SETTINGS.contentEquals(field.getPackageName())) continue;
                String code = ShizukuPairingCodes.normalizeCode(field.getText());
                if (code != null) {
                    windowId[0] = window.getId();
                    return code;
                }
            }
        }
        return null;
    }
}
