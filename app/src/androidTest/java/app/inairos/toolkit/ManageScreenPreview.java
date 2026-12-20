package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;

/** Captures the foreground activity on the guarded emulator, with both privilege backends disconnected. */
final class ManageScreenPreview {
    private final Instrumentation runner;

    ManageScreenPreview(Instrumentation runner) { this.runner = runner; }

    void capture(String run) throws Exception {
        require(run != null && run.matches("[a-f0-9]{16}"), "Unique preview directory required");
        Context context = runner.getTargetContext();
        File dir = new File(context.getExternalFilesDir(null), "audit/manage1001_" + run);
        require(dir.isDirectory() || dir.mkdirs(), "Create preview directory");
        android.content.SharedPreferences preferences = context.getSharedPreferences("inair_os_toolkit", 0);
        String previous = preferences.getString("privilege_mode", null);
        MainActivity page = null;
        try {
            require(preferences.edit().putString("privilege_mode", "SHIZUKU").commit(), "Seed emulator selection");
            page = (MainActivity) runner.startActivitySync(new Intent(context, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            runner.setInTouchMode(false);
            runner.waitForIdleSync();
            for (AppPreferences.PrivilegeMode mode : new AppPreferences.PrivilegeMode[]{
                    AppPreferences.PrivilegeMode.SHIZUKU, AppPreferences.PrivilegeMode.ROOT}) {
                require(preferences.edit().putString("privilege_mode", mode.name()).commit(), "Set emulator selection");
                captureCard(page, dir, mode);
            }
        } finally {
            if (page != null) runner.runOnMainSync(page::finish);
            runner.waitForIdleSync();
            require(preferences.edit().putString("privilege_mode", previous).commit(), "Restore emulator selection");
        }
    }

    static void verifyCentered(View card) {
        TextView label = card instanceof TextView text ? text : (TextView) ((ViewGroup) card).getChildAt(0);
        android.text.Layout lines = label.getLayout();
        require(lines != null && lines.getLineCount() == 2, "Both access-card text lines fit");
        float center = card.getWidth() / 2f;
        int start = (label == card ? 0 : label.getLeft()) + label.getCompoundPaddingLeft() - label.getScrollX();
        for (int i = 0; i < 2; i++) {
            float left = start + lines.getLineLeft(i), right = start + lines.getLineRight(i);
            require(lines.getEllipsisCount(i) == 0 && Math.abs((left + right) / 2f - center) <= 1.5f,
                    "Access name and status must center in the full card, offset " + ((left + right) / 2f - center));
            if (card instanceof ViewGroup group) {
                View link = group.getChildAt(1);
                boolean rtl = card.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
                require(rtl ? left >= link.getRight() : right <= link.getLeft(),
                        "Both lines clear the Manage hit target");
            }
        }
    }

    private record Target(TextView link, View other) {}
    private void captureCard(MainActivity page, File dir, AppPreferences.PrivilegeMode mode) throws Exception {
        Field field = MainActivity.class.getDeclaredField("privilegeButtons");
        field.setAccessible(true);
        ViewGroup cards = (ViewGroup) field.get(page);
        Field guideField = MainActivity.class.getDeclaredField("shizukuGuide");
        guideField.setAccessible(true);
        View guide = (View) guideField.get(page);
        boolean root = mode == AppPreferences.PrivilegeMode.ROOT;
        // Refresh can reorder the cards. Let the new layout complete before requesting D-pad focus.
        runner.runOnMainSync(page::refresh);
        runner.setInTouchMode(false);
        runner.waitForIdleSync();
        Target[] selected = {null};
        runner.runOnMainSync(() -> {
            require(guide.isShown() == !root, "Setup guide matches disconnected backend selection");
            ViewGroup card = (ViewGroup) cards.getChildAt(root ? 1 : 0);
            TextView link = (TextView) card.getChildAt(1);
            require((root ? "Manage root access" : "Manage Shizuku").contentEquals(link.getContentDescription()),
                    "Selected link accessible name");
            selected[0] = new Target(link, cards.getChildAt(root ? 0 : 1));
        });
        Target target = selected[0];
        runner.runOnMainSync(() -> require(target.other.requestFocus(), "Move focus off the selected link"));
        awaitFocus(page, target.other);
        Bitmap idle = screenshot(page);
        try {
            runner.runOnMainSync(() -> require(target.link.requestFocus(), "Focus the selected link"));
            awaitFocus(page, target.link);
            Rect bounds = new Rect();
            runner.runOnMainSync(() -> {
                verifyCentered(cards.getChildAt(0));
                verifyCentered(cards.getChildAt(1));
                int[] xy = new int[2];
                target.link.getLocationOnScreen(xy);
                require(target.link.getGlobalVisibleRect(bounds) && bounds.width() == target.link.getWidth()
                        && bounds.height() == target.link.getHeight(), "Entire focused link is visible");
                bounds.offsetTo(xy[0], xy[1]);
                android.text.Layout layout = target.link.getLayout();
                require(layout != null && layout.getLineCount() == 1 && layout.getEllipsisCount(0) == 0
                        && target.link.getCompoundDrawablesRelative()[2] != null, "Label and chevron fit");
            });
            Bitmap focused = screenshot(page);
            try {
                require(idle.getWidth() == focused.getWidth() && idle.getHeight() == focused.getHeight()
                        && new Rect(0, 0, focused.getWidth(), focused.getHeight()).contains(bounds),
                        "Stable display contains the full link");
                int changed = 0;
                for (int y = bounds.top; y < bounds.bottom; y++) {
                    for (int x = bounds.left; x < bounds.right; x++) {
                        int a = idle.getPixel(x, y), b = focused.getPixel(x, y);
                        if (Math.max(Math.abs(Color.blue(a) - Color.blue(b)),
                                Math.abs(Color.green(a) - Color.green(b))) >= 12) changed++;
                    }
                }
                require(changed >= bounds.width() * bounds.height() / 25,
                        "Visible focus highlight inside Manage link, pixels=" + changed);
                String name = "manage-" + (root ? "root" : "shizuku") + "-" + focused.getWidth() + ".png";
                try (FileOutputStream out = new FileOutputStream(new File(dir, name))) {
                    require(focused.compress(Bitmap.CompressFormat.PNG, 100, out), "Write " + name);
                }
            } finally { focused.recycle(); }
        } finally { idle.recycle(); }
    }

    private void awaitFocus(MainActivity page, View target) {
        long end = SystemClock.uptimeMillis() + 5000;
        boolean[] ready = {false};
        do {
            runner.waitForIdleSync();
            runner.runOnMainSync(() -> ready[0] = page.hasWindowFocus() && target.isShown() && target.hasFocus());
            if (ready[0]) return;
            SystemClock.sleep(40);
        } while (SystemClock.uptimeMillis() < end);
        throw new AssertionError("Expected foreground activity and focused control");
    }

    private Bitmap screenshot(MainActivity page) throws Exception {
        View decor = page.getWindow().getDecorView();
        var frame = new java.util.concurrent.CountDownLatch(1);
        runner.runOnMainSync(() -> {
            decor.getViewTreeObserver().registerFrameCommitCallback(frame::countDown);
            decor.postInvalidateOnAnimation();
        });
        require(frame.await(3, java.util.concurrent.TimeUnit.SECONDS), "Focused activity submitted a frame");
        runner.getUiAutomation().waitForIdle(250, 5000);
        Bitmap image = runner.getUiAutomation().takeScreenshot();
        require(image != null, "Android returned a display image");
        return image;
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
