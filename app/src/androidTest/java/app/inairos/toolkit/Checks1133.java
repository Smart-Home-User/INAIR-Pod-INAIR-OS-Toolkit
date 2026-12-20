package app.inairos.toolkit;

import android.app.Activity;
import android.app.Dialog;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.os.Debug;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ScrollView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/** Real, isolated emulator page. Only changes the query, filter, scroll position and popup. */
final class Checks1133 {
    private final Instrumentation inst;
    private final Activity page;
    private int visible, attached;

    private Checks1133(Instrumentation inst) {
        this.inst = inst;
        page = inst.startActivitySync(new Intent(inst.getTargetContext(), BatteryBackgroundActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    static String run(Instrumentation inst, boolean profile) throws Exception {
        long base = Debug.getPss();
        Checks1133 test = new Checks1133(inst);
        try {
            test.await(() -> !(boolean) field(test.page, "loading") && !(boolean) field(test.page, "loadingDetails")
                    && test.rows().size() == ((List<?>) field(test.page, "apps")).size() && !test.rows().isEmpty());
            if (profile) {
                SystemClock.sleep(1500);
                long a = Debug.getPss();
                SystemClock.sleep(300);
                long b = Debug.getPss();
                SystemClock.sleep(300);
                long c = Debug.getPss();
                int total = test.ui(() -> { test.inspect(false); return test.rows().size(); });
                return "Battery PSS " + base + " " + a + " " + b + " " + c
                        + " rows " + total + " visible " + test.visible + " icons " + test.attached;
            }
            return test.verify();
        } finally {
            inst.runOnMainSync(test.page::finish);
        }
    }

    private String verify() throws Exception {
        ui(() -> { inspect(false); return null; });
        check(attached <= visible, "Offscreen battery icons retained " + attached + " for " + visible + " visible");
        settle();
        int initial = visible;
        List<?> rows = ui(this::rows);
        check(initial > 0 && rows.size() > initial, "Need a scrollable page");
        snapshot("list");
        PowerManager power = page.getSystemService(PowerManager.class);
        for (Object row : rows) {
            Object app = field(row, "app");
            String pkg = (String) field(app, "packageName");
            check(Boolean.valueOf(power.isIgnoringBatteryOptimizations(pkg)).equals(field(app, "exempt")),
                    "All exemptions available before scrolling");
        }
        ScrollView scroll = (ScrollView) field(page, "appScroll");
        EditText search = (EditText) field(page, "search");
        View last = (View) rows.get(rows.size() - 1);
        Object item = field(last, "app");
        String label = (String) field(item, "label");
        String pkg = (String) field(item, "packageName");
        for (int i = 0; i < 6; i++) {
            int y = (i % 2 == 0) ? 0 : 1_000_000;
            ui(() -> { scroll.scrollTo(0, y); return null; });
        }
        settle();
        int bottom = ui(scroll::getScrollY);
        check(bottom > 0 && visible > 0 && ui(() -> last.getLocalVisibleRect(new Rect())), "End of list");
        inst.setInTouchMode(false);
        await(() -> !last.isInTouchMode());
        check(ui(() -> last.requestFocus()), "D-pad focus on last app");
        settle();
        check(ui(() -> last.performClick()), "Open selected app");
        settle();
        ui(() -> {
            ImageView detail = (ImageView) field(page, "detailIcon");
            ImageView row = (ImageView) field(last, "appIcon");
            check(pkg.equals(field(page, "selectedPackage")) && detail.getDrawable() != row.getDrawable()
                    && ((BitmapDrawable) detail.getDrawable()).getBitmap() == ((BitmapDrawable) row.getDrawable()).getBitmap(),
                    "Selected package and independent copies of the same bitmap");
            return null;
        });
        snapshot("detail");
        ui(() -> { ((Dialog) field(page, "detailDialog")).dismiss(); return null; });
        settle();
        check(ui(() -> field(page, "selectedPackage") == null && field(page, "detailIcon") == null
                && last.hasFocus() && scroll.getScrollY() == bottom), "Dismissal restores focus and scroll");
        inst.setInTouchMode(true);
        ui(() -> { search.setText("zz_no_such_package_1133"); return null; });
        settle();
        check(visible == 0 && attached == 0, "Empty filter releases all rows");
        ui(() -> { search.setText(label); return null; });
        settle();
        check(visible > 0 && ui(() -> last.getVisibility() == View.VISIBLE), "Search reveals last app");
        ui(() -> { search.setText(""); return null; });
        for (int index : new int[]{1, 2, 0}) {
            ui(() -> {
                var filter = page.getClass().getDeclaredField("filterIndex");
                filter.setAccessible(true);
                filter.setInt(page, index);
                var refresh = page.getClass().getDeclaredMethod("refreshList");
                refresh.setAccessible(true);
                refresh.invoke(page);
                for (Object row : rows) {
                    boolean exempt = (boolean) field(field(row, "app"), "exempt");
                    check((((View) row).getVisibility() == View.VISIBLE) == (index == 0 || (index == 2) == exempt),
                            "Filter uses full exemption set");
                }
                return null;
            });
            settle();
        }
        Object loader = field(page, "icons");
        Activity other = inst.startActivitySync(new Intent(inst.getTargetContext(), SettingsHubActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            await(() -> field(page, "icons") == null);
            check((boolean) field(loader, "closed") && ((Map<?, ?>) field(loader, "cache")).isEmpty(),
                    "Stopped page released its worker and cache");
        } finally {
            inst.runOnMainSync(other::finish);
        }
        await(() -> field(page, "icons") != null);
        settle();
        check(visible > 0 && field(page, "icons") != loader, "Return reloads visible rows");
        return "Battery visible icons " + initial + "/" + rows.size()
                + ", full exemptions, scroll, selection, popup, focus, search, filters, stop and return";
    }

    private void settle() throws Exception {
        await(() -> {
            Object loader = field(page, "icons");
            if (loader == null || (boolean) field(loader, "running")) return false;
            check(((Map<?, ?>) field(loader, "cache")).size() <= 48, "Bounded icon cache");
            inspect(true);
            return true;
        });
    }

    private void inspect(boolean strict) throws Exception {
        visible = attached = 0;
        Rect rect = new Rect();
        for (Object row : rows()) {
            View view = (View) row;
            boolean shown = view.getVisibility() == View.VISIBLE && view.getLocalVisibleRect(rect);
            if (shown) visible++;
            var image = ((ImageView) field(row, "appIcon")).getDrawable();
            if (image != null) attached++;
            if (strict) {
                check(shown == (image != null), "Only visible rows have icons");
                if (shown) {
                    check(image instanceof BitmapDrawable, "Real icon after loading");
                    Bitmap bitmap = ((BitmapDrawable) image).getBitmap();
                    check(Math.max(bitmap.getWidth(), bitmap.getHeight()) <= PodUi.dp(page, 40), "Display size");
                }
            }
        }
    }

    private void snapshot(String name) throws Exception {
        int width = page.getResources().getDisplayMetrics().widthPixels;
        File out = new File(page.getExternalFilesDir(null), "battery-" + name + "-" + width + ".png");
        Bitmap screen = inst.getUiAutomation().takeScreenshot();
        try (FileOutputStream stream = new FileOutputStream(out)) {
            check(screen.compress(Bitmap.CompressFormat.PNG, 100, stream), "Write preview");
        } finally {
            screen.recycle();
        }
    }

    private void await(Callable<Boolean> ready) throws Exception {
        long deadline = SystemClock.uptimeMillis() + 30000;
        do {
            SystemClock.sleep(100);
            inst.waitForIdleSync();
            if (ui(ready)) return;
        } while (SystemClock.uptimeMillis() < deadline);
        throw new AssertionError("Battery page did not settle");
    }

    private List<?> rows() throws Exception { return (List<?>) field(page, "rows"); }

    private <T> T ui(Callable<T> action) throws Exception {
        FutureTask<T> call = new FutureTask<>(action);
        inst.runOnMainSync(call);
        return call.get();
    }

    private static Object field(Object owner, String name) throws Exception {
        var field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
