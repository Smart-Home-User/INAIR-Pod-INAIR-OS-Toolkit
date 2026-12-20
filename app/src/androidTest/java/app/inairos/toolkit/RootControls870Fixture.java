package app.inairos.toolkit;

import android.app.Instrumentation;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.inspector.WindowInspector;
import android.widget.Button;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

/** Real popup view with staged connection inputs. Never creates the Activity's privileged callbacks. */
final class RootControls870Fixture {
    private final Context context;
    private final Map<String, Bitmap> shots = new LinkedHashMap<>();
    private Method connection, boot;
    private int checks;

    private RootControls870Fixture(Context context) { this.context = context; }

    static int run(Instrumentation inst) throws Exception {
        RootControls870Fixture test = new RootControls870Fixture(inst.getTargetContext());
        Throwable[] failure = {null};
        inst.runOnMainSync(() -> {
            try { test.checkStates(); }
            catch (Throwable problem) { failure[0] = problem; }
        });
        if (failure[0] == null) {
            try { test.cancelConfirmation(inst); }
            catch (Throwable problem) { failure[0] = problem; }
        }
        File dir = new File(test.context.getExternalFilesDir(null), "audit/root870");
        try {
            if (!dir.isDirectory() && !dir.mkdirs()) throw new AssertionError("Create the Root controls screenshot directory");
            for (Map.Entry<String, Bitmap> image : test.shots.entrySet()) {
                try (FileOutputStream out = new FileOutputStream(new File(dir, image.getKey() + ".png"))) {
                    if (!image.getValue().compress(Bitmap.CompressFormat.PNG, 100, out)) throw new AssertionError("Write " + image.getKey());
                }
            }
        } finally { for (Bitmap image : test.shots.values()) image.recycle(); }
        if (failure[0] instanceof AssertionError assertion) throw assertion;
        if (failure[0] != null) throw new AssertionError(failure[0]);
        return test.checks;
    }

    private void checkStates() throws Exception {
        try {
            connection = RootControlsView.class.getDeclaredMethod("setConnectionState", boolean.class, boolean.class, String.class, boolean.class);
            boot = RootControlsView.class.getDeclaredMethod("setBootSummary", String.class, boolean.class);
        } catch (NoSuchMethodException previousVersion) {
            // The previous APK bound the button in its Activity. Stage only that historical UI as the negative control.
            connection = null;
        }
        int width = Math.min(dp(440), context.getResources().getDisplayMetrics().widthPixels - dp(32));
        RootControlsView panel = new RootControlsView(context);
        state(panel, true, false, "Connected", true);
        layout(panel, width);
        capture(panel, "root870-connected");
        // The only connected action belongs inside the status card.
        check(connection != null && boot != null, "The popup uses its connection-state presentation methods");
        check(panel.primary.getVisibility() == View.GONE && panel.turnOff.getVisibility() == View.VISIBLE,
                "983: no Connected button beside Remove root access (the status line says Connected)");
        check("Remove root access".contentEquals(panel.turnOff.getText()) && panel.turnOff.isEnabled()
                        && panel.turnOff.getCurrentTextColor() == PodUi.ERROR && panel.turnOff.getBackground() != null,
                "The enabled removal control retains the red warning treatment");
        check(panel.bootStatus.getVisibility() == View.GONE, "The saved-off widget startup line is hidden");
        arrangement(panel, width >= dp(430));
        fitsButton(panel.turnOff);

        layout(panel, dp(235));
        capture(panel, "root870-narrow");
        arrangement(panel, false);
        fitsButton(panel.turnOff);

        state(panel, false, false, "Disconnected", true);
        boot.invoke(panel, "Paused · Start on boot is off", false);
        layout(panel, width);
        single(panel, "Retry root connection", true);
        check(panel.bootStatus.getVisibility() == View.VISIBLE && panel.bootStatus.getCurrentTextColor() == PodUi.SECONDARY
                        && plain(panel.bootStatus).equals("Paused · Start on boot is off"),
                "An unsaved disabled startup is still explained in the secondary text color");
        check(panel.primary.getCurrentTextColor() == PodUi.WARNING, "Retry keeps the warning color");
        capture(panel, "root870-disconnected");
        state(panel, false, true, "Checking…", true);
        layout(panel, width);
        single(panel, "Checking…", false);
        state(panel, false, false, "Not checked", false);
        layout(panel, width);
        single(panel, "Check / Request access", true);
        state(panel, true, false, "Connected", false);
        layout(panel, width);
        check(panel.primary.getVisibility() == View.GONE && panel.turnOff.getVisibility() == View.GONE,
                "983: Root connected while Shizuku is selected shows no action (the status line says Connected)");
    }

    private void arrangement(RootControlsView panel, boolean wide) {
        Rect remove = bounds(panel, panel.turnOff), status = bounds(panel, panel.status);
        Rect card = bounds(panel, (View)panel.turnOff.getParent());
        check(card.contains(remove) && card.contains(status) && !Rect.intersects(remove, status)
                && remove.height() >= dp(48), "The inline removal action fits inside the status card");
        Rect boot = bounds(panel, panel.bootRecovery), info = bounds(panel, panel.bootInfo);
        Rect guide = bounds(panel, panel.guide);
        check(!Rect.intersects(boot, info) && !Rect.intersects(guide, info)
                && !Rect.intersects(boot, guide), "Startup, info and root guide have separate targets");
        check(panel.bootInfo.getParent() == panel.bootRecovery.getParent()
                        && ((View)panel.bootInfo.getParent()).getBackground() != null
                        && panel.bootInfo.isClickable() && panel.bootInfo.isFocusable()
                        && panel.bootRecovery.isClickable() && panel.bootRecovery.isFocusable()
                        && info.width() >= dp(48) && info.height() >= dp(48)
                        && Math.abs(info.left - boot.right - dp(1)) <= 1,
                "Startup and info share a border with independent focus and touch areas");
        check(Math.abs(guide.width() - (info.right - boot.left)) <= 1, "Equal outer button widths");
        if (wide) {
            check(Math.abs(guide.left - info.right - dp(10)) <= 1
                    && Math.abs(boot.left + guide.right - 2 * available(panel).centerX()) <= 2,
                    "The two controls are centered with a small gap");
            check(remove.left >= status.right && guide.left >= info.right
                    && Math.abs(guide.centerY() - boot.centerY()) <= 1, "Wide popup shares two rows");
        } else if (panel.getWidth() <= dp(235)) {
            check(remove.top >= status.bottom && guide.top >= info.bottom, "Narrow popup stacks inside its bounds");
        }
    }

    private void state(RootControlsView panel, boolean ready, boolean checking, String status, boolean selected) throws Exception {
        // These two display strings are normally supplied by the Activity. The view binds the actions itself.
        panel.status.setText(status);
        panel.status.setTextColor(ready ? PodUi.SUCCESS : checking ? PodUi.WARNING : PodUi.SECONDARY);
        panel.detail.setText(ready ? "Direct root is ready. Wi-Fi and wireless debugging are not required."
                : checking ? "Allow Toolkit if your root manager asks. Your working connection stays selected until root is ready."
                : "Allow Toolkit in your root manager, then retry. A timeout does not prove access was denied.");
        if (connection != null) {
            connection.invoke(panel, ready, checking, status, selected);
            boot.invoke(panel, "Off · your choice is saved", true);
        } else {
            panel.primary.setText(ready ? "Connected" : "Retry root connection");
            panel.primary.setEnabled(!ready && !checking);
            panel.setTurnOffAvailable(ready && selected);
            panel.bootStatus.setText("Off · your choice is saved");
        }
    }

    private void cancelConfirmation(Instrumentation inst) throws Exception {
        check(AppPreferences.getPrivilegeMode(context) == AppPreferences.PrivilegeMode.SHIZUKU && !rikka.shizuku.Shizuku.pingBinder(),
                "The confirmation is opened only on the isolated, non-root-mode AVD");
        MainActivity activity = (MainActivity) inst.startActivitySync(new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            Method show = MainActivity.class.getDeclaredMethod("confirmTurnOffRoot", AlertDialog.class);
            show.setAccessible(true);
            ReflectiveOperationException[] error = {null};
            inst.runOnMainSync(() -> {
                try { show.invoke(activity, new Object[]{null}); }
                catch (ReflectiveOperationException problem) { error[0] = problem; }
            });
            if (error[0] != null) throw error[0];
            inst.waitForIdleSync();
            View window = null;
            for (View visible : WindowInspector.getGlobalWindowViews()) {
                Button positive = visible.findViewById(android.R.id.button1);
                if (positive != null && "Remove access".equals(plain(positive))) window = visible;
            }
            check(window != null && containsTitle(window), "Removal confirmation spells out whose root access is affected");
            TextView message = window.findViewById(android.R.id.message);
            Button cancel = window.findViewById(android.R.id.button2);
            check(message != null && plain(message).contains("removes its Pod widget startup script")
                            && plain(message).contains("Magisk") && cancel != null && "Cancel".equals(plain(cancel)),
                    "The confirmation explains the consequences and offers Cancel");
            Bitmap image = inst.getUiAutomation().takeScreenshot();
            if (image != null) shots.put("root870-confirm", image);
            inst.runOnMainSync(cancel::performClick);
            inst.waitForIdleSync();
            check(!window.isAttachedToWindow(), "Cancel dismisses the real confirmation");
        } finally {
            inst.runOnMainSync(activity::finish);
            inst.waitForIdleSync();
        }
    }

    private static boolean containsTitle(View v) {
        if (v instanceof TextView t && plain(t).equals("Remove Toolkit’s root access?")) return true;
        if (v instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) if (containsTitle(g.getChildAt(i))) return true;
        return false;
    }
    private static String plain(TextView t) { return t.getText().toString().replace(LastWords.NO_BREAK, ' '); }

    private void single(RootControlsView panel, String label, boolean enabled) {
        check(panel.turnOff.getVisibility() == View.GONE && label.contentEquals(panel.primary.getText()) && panel.primary.isEnabled() == enabled,
                label + " has the correct enabled state with removal hidden");
        Rect primary = bounds(panel, panel.primary), body = available(panel);
        check(Math.abs(primary.left - body.left) <= 1 && Math.abs(primary.right - body.right) <= 1,
                label + " occupies the full width");
        fitsButton(panel.primary);
    }

    private void fitsButton(Button button) {
        android.text.Layout text = button.getLayout();
        check(button.getHeight() >= dp(48) && text != null && text.getLineCount() > 0
                && text.getEllipsisCount(text.getLineCount() - 1) == 0, "Action has a 48 dp target and untruncated label");
        for (int i = 0; i < text.getLineCount(); i++)
            check(text.getLineWidth(i) <= button.getWidth() - button.getCompoundPaddingLeft() - button.getCompoundPaddingRight() + 2,
                    "Action label fits inside its button");
    }

    private void layout(RootControlsView panel, int width) {
        int height = Math.max(dp(520), context.getResources().getDisplayMetrics().heightPixels - dp(60));
        panel.scroll.setMaximumHeight(height - dp(60));
        panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST));
        panel.layout(0, 0, panel.getMeasuredWidth(), panel.getMeasuredHeight());
    }
    private static Rect available(RootControlsView panel) {
        View body = panel.scroll.getChildAt(0);
        Rect r = bounds(panel, body);
        r.left += body.getPaddingLeft(); r.right -= body.getPaddingRight();
        return r;
    }
    private static Rect bounds(ViewGroup parent, View child) {
        Rect r = new Rect();
        child.getDrawingRect(r);
        parent.offsetDescendantRectToMyCoords(child, r);
        return r;
    }
    private void capture(RootControlsView panel, String name) {
        Bitmap bitmap = Bitmap.createBitmap(panel.getWidth(), panel.getHeight(), Bitmap.Config.ARGB_8888);
        panel.draw(new Canvas(bitmap));
        shots.put(name, bitmap);
    }
    private int dp(int value) { return PodUi.dp(context, value); }
    private void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); checks++; }
}
