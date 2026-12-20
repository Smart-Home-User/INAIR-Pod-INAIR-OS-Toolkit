package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/** Real Battery & background page on the owned emulator: layout and wording only, never taps a rule control. */
public final class BatteryPageInstrumentation extends Instrumentation {
    private int checks;

    private void check(boolean ok, String label) { checks++; if (!ok) throw new AssertionError(label); }

    private int expectedColumns;
    private boolean borderOnly;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        borderOnly = args != null && "1".equals(args.getString("border"));
        expectedColumns = args == null ? 0 : Integer.parseInt(args.getString("columns", "0"));
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        Activity[] page = {null};
        try {
            check(Build.MODEL.contains("sdk") || Build.FINGERPRINT.contains("generic"), "Isolated emulator required");
            page[0] = startActivitySync(new Intent(getTargetContext(), BatteryBackgroundActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            long deadline = SystemClock.uptimeMillis() + 30_000L;
            boolean[] ready = {false};
            while (!ready[0] && SystemClock.uptimeMillis() < deadline) {
                runOnMainSync(() -> {
                    try {
                        List<?> rows = (List<?>) field(page[0], "rows");
                        ready[0] = !(Boolean) field(page[0], "loading") && !rows.isEmpty()
                                && rows.size() == ((List<?>) field(page[0], "apps")).size();
                    } catch (Exception error) { throw new RuntimeException(error); }
                });
                if (!ready[0]) SystemClock.sleep(250);
            }
            check(ready[0], "installed apps loaded");
            waitForIdleSync();
            if (borderOnly) {
                Activity current = page[0];
                setInTouchMode(false);
                waitForIdleSync();
                ui(() -> {
                    View row = (View) ((List<?>) field(current, "rows")).get(0);
                    check(row.performClick(), "Open a battery details card");
                });
                waitForDialog(current);
                verifyOutsideCard(current);
                result.putString("result", "PASS: focused popup padding is transparent");
                finish(-1, result);
                return;
            }
            if (expectedColumns > 0) {
                verifyGridWorkflow(page[0]);
                result.putString("result", "PASS: " + expectedColumns + " battery app columns, labels, focus, search and details");
                finish(-1, result);
                return;
            }
            int[][] sizes = {{1080, 1440}, {1920, 1440}, {2560, 1440}};
            PodUi.WindowClass[] kinds = {PodUi.WindowClass.PORTRAIT, PodUi.WindowClass.LANDSCAPE, PodUi.WindowClass.WIDE};
            for (int i = 0; i < kinds.length; i++) {
                int width = sizes[i][0], height = sizes[i][1];
                PodUi.WindowClass kind = kinds[i];
                Throwable[] failure = {null};
                runOnMainSync(() -> { try { verify(page[0], kind, width, height); } catch (Throwable t) { failure[0] = t; } });
                if (failure[0] != null) throw failure[0];
            }
            result.putString("result", "PASS: " + checks
                    + " Battery & background layout checks (brand mark, power cards, compact rows, Run in background wording)");
            finish(-1, result);
        } catch (Throwable error) {
            result.putString("result", "FAIL: " + android.util.Log.getStackTraceString(error));
            finish(0, result);
        } finally {
            if (page[0] != null) runOnMainSync(page[0]::finish);
        }
    }

    private void verify(Activity page, PodUi.WindowClass kind, int width, int height) throws Exception {
        Method rebuild = BatteryBackgroundActivity.class.getDeclaredMethod("rebuildForWindowClass", PodUi.WindowClass.class);
        rebuild.setAccessible(true);
        set(page, "renderedWindowClass", null); // Rebuild even when the emulator already matches this class.
        rebuild.invoke(page, kind);
        View root = (View) field(page, "pageRoot");
        for (int pass = 0; pass < 3; pass++) {
            root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, width, height);
        }
        View mark = root.findViewWithTag("battery-toolkit-mark");
        check(mark instanceof ToolkitBrandMark && mark.getWidth() >= PodUi.dp(page, 30), "main-page brand mark on the Toolkit card " + kind);
        View optimization = root.findViewWithTag("battery-rule-optimization");
        View background = root.findViewWithTag("battery-rule-background");
        check(optimization != null && background != null, "both power cards present " + kind);
        if (kind != PodUi.WindowClass.PORTRAIT) {
            check(optimization.getTop() == background.getTop() && background.getLeft() > optimization.getRight()
                    && optimization.getHeight() == background.getHeight(), "Run in background card sits right of Battery optimization " + kind);
        } else {
            check(background.getTop() > optimization.getBottom(), "portrait stacks the power cards");
        }
        for (View card : new View[]{optimization, background}) {
            ViewGroup box = (ViewGroup) card;
            View copy = box.getChildAt(0), action = box.getChildAt(1);
            check(action != null && action.getHeight() >= PodUi.dp(page, 48), "power card action keeps a 48-unit target " + kind + " " + card.getTag() + " action=" + action.getClass().getSimpleName() + " " + action.getWidth() + "x" + action.getHeight() + " card=" + card.getWidth() + "x" + card.getHeight() + " orient=" + ((android.widget.LinearLayout) card).getOrientation());
            check(action.getLeft() >= copy.getRight(), "action sits beside the rule text " + kind);
            check(card.getHeight() <= PodUi.dp(page, 120), "compact power card " + kind + " " + card.getHeight());
        }
        check(findText(root, "Run in background") != null && findText(root, "Background activity") == null, "Run in background wording " + kind);
        View first = null;
        for (Object row : (List<?>) field(page, "rows")) {
            if (((View) row).getVisibility() == View.VISIBLE) { first = (View) row; break; }
        }
        check(first != null, "apps listed " + kind);
        check(first.getHeight() >= PodUi.dp(page, 48), "accessible app row height " + kind);
        TextView statuses = (TextView) field(first, "statuses");
        check(statuses.getLayout() != null && statuses.getText().toString().contains("Run in background: ")
                && statuses.getLayout().getEllipsisCount(statuses.getLineCount() - 1) == 0, "readable row status " + kind);
    }

    private interface UiAction { void run() throws Exception; }

    private void ui(UiAction action) throws Exception {
        Throwable[] failure = {null};
        runOnMainSync(() -> { try { action.run(); } catch (Throwable t) { failure[0] = t; } });
        if (failure[0] instanceof Exception e) throw e;
        if (failure[0] != null) throw new AssertionError(failure[0]);
        waitForIdleSync();
    }

    private int visibleColumns(List<?> rows) {
        int top = -1, count = 0;
        for (Object item : rows) {
            View row = (View) item;
            if (row.getVisibility() != View.VISIBLE) continue;
            if (count == 0) top = row.getTop();
            else if (row.getTop() != top) break;
            count++;
        }
        return count;
    }

    private void screenshot(Activity page, String name) throws Exception {
        android.graphics.Bitmap image = getUiAutomation().takeScreenshot();
        check(image != null, "Capture of the real activity");
        java.io.File folder = new java.io.File(page.getExternalFilesDir(null), "audit/battery999");
        check(folder.isDirectory() || folder.mkdirs(), "Private test picture folder");
        try (var stream = new java.io.FileOutputStream(new java.io.File(folder, name + ".png"))) {
            check(image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream), "Save screen");
        } finally { image.recycle(); }
    }

    private void verifyGridWorkflow(Activity page) throws Exception {
        var rows = (List<?>)field(page, "rows");
        View first = (View)rows.get(0), second = (View)rows.get(1);
        var search = (android.widget.EditText)field(page, "search");
        setInTouchMode(false);
        ui(() -> {
            check(visibleColumns(rows) == expectedColumns, "Battery app columns must match available width");
            check(first.getHeight() >= PodUi.dp(page, 48), "Touch target");
            TextView statuses = (TextView) field(first, "statuses");
            android.text.Layout text = statuses.getLayout();
            check(text != null && text.getLineCount() > 0 && statuses.getText().toString().contains("Run in background: "), "Both statuses shown");
            for (int i = 0; i < text.getLineCount(); i++) check(text.getEllipsisCount(i) == 0, "Statuses fit");
            if (expectedColumns > 1) {
                check(first.requestFocus(), "First app can take D-pad focus");
                View right = first.focusSearch(View.FOCUS_RIGHT);
                check(right == second, "D-pad right goes to next app; received "
                        + (right == null ? "none" : right.getClass().getSimpleName() + " at " + right.getLeft() + "," + right.getTop()));
            }
            String prefix = ((String)field(field(first, "app"), "label")).substring(0, 1);
            search.setText(prefix);
        });
        ui(() -> check(first.getVisibility() == View.VISIBLE && first.getLeft() == 0, "Filtered rows pack from the start"));
        ui(() -> search.setText("no-such-app-for-999"));
        ui(() -> check(((View)field(page,"empty")).getVisibility() == View.VISIBLE
                && ((View)field(page,"empty")).getWidth() > first.getWidth() / 2, "Readable empty state"));
        ui(() -> search.setText(""));
        screenshot(page, "battery-999-" + expectedColumns);
        var list = (View) field(page, "appScroll");
        View selected = (View) rows.get(Math.min(18, rows.size() - 1));
        ui(() -> check(selected.requestFocus(), "Selected app takes focus"));
        ui(() -> selected.requestRectangleOnScreen(new android.graphics.Rect(0, 0,
                selected.getWidth(), selected.getHeight()), true));
        int scrollY = list.getScrollY();
        ui(selected::performClick);
        ui(() -> {
            var dialog = (android.app.Dialog) field(page, "detailDialog");
            check(dialog != null && dialog.isShowing(), "App details open in a modal window");
            check(visibleColumns(rows) == expectedColumns, "App grid keeps its width behind the modal");
            check(field(field(selected, "app"), "packageName").equals(field(page, "selectedPackage")), "Exact selected app");
            ViewGroup host = (ViewGroup) field(page, "detailHost");
            View card = host.getChildAt(0);
            check(findText(card, "Battery optimization") != null && findText(card, "Run in background") != null,
                    "Both rule controls appear in the popup");
            View owner = page.getWindow().getDecorView();
            int[] ownerLocation = new int[2], cardLocation = new int[2];
            owner.getLocationOnScreen(ownerLocation);
            card.getLocationOnScreen(cardLocation);
            int dx = cardLocation[0] + card.getWidth() / 2 - ownerLocation[0] - owner.getWidth() / 2;
            int dy = cardLocation[1] + card.getHeight() / 2 - ownerLocation[1] - owner.getHeight() / 2;
            int tolerance = PodUi.dp(page, 8);
            check(Math.abs(dx) <= tolerance && Math.abs(dy) <= tolerance,
                    "Visible battery card centers in its owner window, offset " + dx + ", " + dy);
        });
        var dialog = (android.app.Dialog) field(page, "detailDialog");
        waitForDialog(page);
        verifyOutsideCard(page);
        screenshot(page, "battery-999-popup-" + expectedColumns);
        sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
        long deadline = SystemClock.uptimeMillis() + 3000;
        while (!page.hasWindowFocus() && !page.isFinishing() && SystemClock.uptimeMillis() < deadline)
            SystemClock.sleep(40);
        ui(() -> {
            check(!page.isFinishing() && field(page, "detailDialog") == null,
                    "Back dismisses only the popup: owner finishing=" + page.isFinishing() + ", owner focused="
                            + page.hasWindowFocus() + ", dialog showing=" + dialog.isShowing()
                            + ", dialog focused=" + dialog.getWindow().getDecorView().hasWindowFocus());
            check(visibleColumns(rows) == expectedColumns, "Back keeps grid columns");
            check(selected.hasFocus(), "Back returns D-pad focus to the row, actual " + page.getCurrentFocus());
            check(list.getScrollY() == scrollY, "Back preserves scroll, before " + scrollY + ", after " + list.getScrollY());
        });

    }

    private void waitForDialog(Activity page) throws Exception {
        var dialog = (android.app.Dialog) field(page, "detailDialog");
        check(dialog != null && dialog.isShowing(), "App details dialog is showing");
        long deadline = SystemClock.uptimeMillis() + 3000;
        while (!dialog.getWindow().getDecorView().hasWindowFocus() && SystemClock.uptimeMillis() < deadline)
            SystemClock.sleep(40);
        check(dialog.getWindow().getDecorView().hasWindowFocus(), "Popup owns input");
        getUiAutomation().waitForIdle(400, 5000);
    }

    private void verifyOutsideCard(Activity page) throws Exception {
        var details = (ViewGroup) field(page, "detailHost");
        View scroll = (View) details.getParent();
        int[] card = new int[2], outer = new int[2];
        ui(() -> {
            check(scroll.requestFocus(), "Focus the padded content for the D-pad screenshot");
            details.getChildAt(0).getLocationOnScreen(card);
            scroll.getLocationOnScreen(outer);
        });
        int y = (outer[1] + card[1]) / 2;
        int left = card[0] + details.getWidth() / 4, width = details.getWidth() / 2;
        check(y > outer[1] && y < card[1] && width > 20, "Sample inside popup padding");
        getUiAutomation().waitForIdle(300, 3000);
        android.graphics.Bitmap visible = getUiAutomation().takeScreenshot();
        android.graphics.Bitmap hidden = null;
        try {
            ui(() -> scroll.setAlpha(0));
            getUiAutomation().waitForIdle(250, 3000);
            hidden = getUiAutomation().takeScreenshot();
            check(visible != null && hidden != null, "Two attached popup captures");
            int changed = 0;
            for (int x = left; x < left + width; x++) {
                int a = visible.getPixel(x, y), b = hidden.getPixel(x, y);
                if (Math.abs(android.graphics.Color.red(a) - android.graphics.Color.red(b)) > 4
                        || Math.abs(android.graphics.Color.green(a) - android.graphics.Color.green(b)) > 4
                        || Math.abs(android.graphics.Color.blue(a) - android.graphics.Color.blue(b)) > 4) changed++;
            }
            check(changed * 100 < width * 3, "Popup paints outside rounded card: " + changed + "/" + width);
        } finally {
            ui(() -> scroll.setAlpha(1));
            if (visible != null) visible.recycle();
            if (hidden != null) hidden.recycle();
            getUiAutomation().waitForIdle(250, 3000);
        }
    }

    private static View findText(View view, String text) {
        if (view instanceof TextView t && view.getVisibility() == View.VISIBLE
                && text.equals(t.getText().toString().replace('\u00a0', ' '))) return view;
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) { View found = findText(group.getChildAt(i), text); if (found != null) return found; }
        return null;
    }

    private static Object field(Object owner, String name) throws Exception {
        for (Class<?> type = owner.getClass(); type != null; type = type.getSuperclass()) {
            try { Field f = type.getDeclaredField(name); f.setAccessible(true); return f.get(owner); }
            catch (NoSuchFieldException missing) { /* keep looking */ }
        }
        throw new NoSuchFieldException(name);
    }

    private static void set(Object owner, String name, Object value) throws Exception {
        for (Class<?> type = owner.getClass(); type != null; type = type.getSuperclass()) {
            try { Field f = type.getDeclaredField(name); f.setAccessible(true); f.set(owner, value); return; }
            catch (NoSuchFieldException missing) { /* keep looking */ }
        }
        throw new NoSuchFieldException(name);
    }
}
