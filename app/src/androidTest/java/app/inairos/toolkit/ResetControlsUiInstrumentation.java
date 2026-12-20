package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** Tests real reset drafts and renders at window widths; disposable emulator only. */
public final class ResetControlsUiInstrumentation extends Instrumentation {
    private int checks;
    private Activity host;
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    @Override public void onStart() {
        Bundle result = new Bundle();
        SettingsBackup.Snapshot before = null;
        try {
            check(Build.MODEL.contains("sdk") || Build.FINGERPRINT.contains("generic"), "isolated emulator only");
            check(!ControlOverlayService.isRunning() && !rikka.shizuku.Shizuku.pingBinder(), "no real backend");
            Context c = getTargetContext();
            before = SettingsBackup.capture(c);
            AppPreferences.setGesturePopupStyle(c, AppPreferences.GesturePopupStyle.COMPACT);
            AppPreferences.setPopupDuration(c, AppPreferences.PopupDuration.BRIEF);
            AppPreferences.setHideCustomCursor(c, false);
            host = startActivitySync(new Intent(c, CustomGesturesActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            runOnMainSync(() -> {
                try {
                    GesturePopupSettingsPanel panel = new GesturePopupSettingsPanel(host);
                    boolean[] dirty = {true};
                    panel.setDirtyListener(value -> dirty[0] = value);
                    check(!dirty[0], "clean panel reports nothing to save");
                    find(panel, "Reset settings").performClick();
                    check(AppPreferences.getGesturePopupStyle(c) == AppPreferences.GesturePopupStyle.COMPACT && !AppPreferences.shouldHideCustomCursor(c), "reset remains draft");
                    check(!find(panel, "Reset settings").isEnabled() && dirty[0], "draft defaults selected; header Save becomes available");
                    panel.save();
                    check(AppPreferences.getGesturePopupStyle(c) == AppPreferences.GesturePopupStyle.AUTOMATIC && AppPreferences.shouldHideCustomCursor(c) && !dirty[0], "Save stores the draft and clears the change");
                    for (int width : new int[]{360, 720, 1280}) {
                        render(panel, width, "gesture-reset-" + width + ".png");
                        checkBounds(panel, find(panel, "Reset settings"));
                    }
                    AppPreferences.EdgeZoneSettings custom = new AppPreferences.EdgeZoneSettings(false, 100, 48, 112, 80, 96);
                    AtomicReference<AppPreferences.EdgeZoneSettings> done = new AtomicReference<>();
                    Method build = TouchZoneDialog.class.getDeclaredMethod("build", Context.class, AppPreferences.EdgeZoneSettings.class, Runnable.class, Consumer.class);
                    build.setAccessible(true);
                    int[] cancelled = {0};
                    View zones = (View) build.invoke(null, host, custom, (Runnable) () -> cancelled[0]++, (Consumer<AppPreferences.EdgeZoneSettings>) done::set);
                    find(zones, "Reset touch zones").performClick();
                    check(done.get() == null, "zone reset does not save");
                    find(zones, "Cancel").performClick();
                    check(cancelled[0] == 1 && done.get() == null, "zone cancel reports no settings");
                    find(zones, "Done").performClick();
                    var value = done.get();
                    check(value != null && value.shared() && value.effectiveTop() == 72 && value.effectiveBottom() == 72 && value.effectiveLeft() == 72 && value.effectiveRight() == 72, "zone done returns defaults");
                    for (int width : new int[]{360, 720}) render(zones, width, "zone-reset-" + width + ".png");
                } catch (Exception e) { throw new RuntimeException(e); }
            });
            runOnMainSync(() -> host.finish());
            c.getSharedPreferences("widget_navigation", 0).edit().putBoolean("independent", true)
                    .remove("order").remove("hidden").commit();
            c.getSharedPreferences("inair_os_toolkit", 0).edit().remove("widget_page_order").remove("hidden_widget_pages")
                    .putBoolean("android_widget_page_enabled", true).putBoolean("time_tools_enabled", true).commit();
            host = startActivitySync(new Intent(c, WidgetDeckSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            runOnMainSync(() -> {
                try {
                    View root = ((ViewGroup) host.findViewById(android.R.id.content)).getChildAt(0);
                    for (int width : new int[]{360, 720, 1280}) {
                        int w = PodUi.dp(host, width), h = PodUi.dp(host, 800);
                        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h);
                        for (String label : new String[]{"Reset page order", "Show all pages", "Reset shortcut order", "Show all shortcuts"}) {
                            Button b = find(root, label); check(b != null && b.getWidth() > 0 && b.getHeight() >= PodUi.dp(host, 48), "deck reset reachable: " + label);
                        }
                        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); root.draw(new Canvas(bitmap)); save(bitmap, "deck-reset-" + width + ".png");
                    }
                    for (String label : new String[]{"Reset page order", "Show all pages", "Reset shortcut order", "Show all shortcuts"})
                        check(!find(root, label).isEnabled(), "deck action greyed at defaults: " + label);
                    root.findViewWithTag("widget-eye-" + AppPreferences.WidgetPage.QR.id).performClick();
                    check(find(root, "Show all pages").isEnabled() && !find(root, "Reset page order").isEnabled(), "Show all pages enables once a page is hidden");
                    root.findViewWithTag("widget-down-" + AppPreferences.WidgetPage.CLOCK.id).performClick();
                    check(find(root, "Reset page order").isEnabled(), "Reset page order enables once order changes");
                } catch (Exception e) { throw new RuntimeException(e); }
            });
            runOnMainSync(() -> host.finish());
            check(AppPreferences.setQrCard(c, AppPreferences.QrType.TEXT, "Synthetic", "SYNTHETIC-CONTENT", "", ""), "QR empty editor fixture");
            check(AppPreferences.deleteQrCard(c), "QR empty editor deleted");
            host = startActivitySync(new Intent(c, QrCardSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            runOnMainSync(() -> {
                try {
                    for (String name : new String[]{"labelField", "primaryField", "secondaryField", "extraField", "setupUrlField", "identityField", "anonymousField", "domainField"}) {
                        var field = QrCardSettingsActivity.class.getDeclaredField(name); field.setAccessible(true);
                        check(((android.widget.EditText) field.get(host)).length() == 0, "deleted QR editor is empty: " + name);
                    }
                    View root = ((ViewGroup) host.findViewById(android.R.id.content)).getChildAt(0);
                    check(!find(root, "Delete saved QR Card").isEnabled(), "no-card Delete disabled");
                    int w = PodUi.dp(host, 1280), h = PodUi.dp(host, 800);
                    root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h);
                    Bitmap image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); root.draw(new Canvas(image)); save(image, "qr-deleted-1280.png");
                } catch (Exception e) { throw new RuntimeException(e); }
            });
            result.putString("result", "PASS: " + checks + " checks; gesture/zone draft and cancel, deleted QR empty editor, responsive reset controls and renders");
            finish(-1, result);
        } catch (Throwable e) { result.putString("result", "FAIL: " + android.util.Log.getStackTraceString(e)); finish(0, result); }
        finally {
            if (host != null) runOnMainSync(() -> host.finish());
            try { if (before != null) SettingsBackup.restore(getTargetContext(), before); } catch (Exception ignored) { }
        }
    }
    private Button find(View root, String label) {
        if (root instanceof Button b && label.contentEquals(b.getText())) return b;
        if (root instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) { Button b = find(g.getChildAt(i), label); if (b != null) return b; }
        return null;
    }
    private void render(View view, int widthDp, String name) throws Exception {
        int width = PodUi.dp(host, widthDp);
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, width, view.getMeasuredHeight());
        Bitmap image = Bitmap.createBitmap(width, view.getHeight(), Bitmap.Config.ARGB_8888); view.draw(new Canvas(image)); save(image, name);
    }
    private void save(Bitmap image, String name) throws Exception { try (FileOutputStream out = new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null), name))) { image.compress(Bitmap.CompressFormat.PNG, 100, out); } image.recycle(); }
    private void checkBounds(View root, View view) {
        check(view != null && view.getWidth() > 0 && view.getHeight() >= PodUi.dp(host, 48), "reset target size");
        ViewGroup parent = (ViewGroup) view.getParent();
        check(view.getLeft() >= 0 && view.getRight() <= parent.getWidth(), "reset action within row");
        for (int i = 0; i < parent.getChildCount(); i++) { View other = parent.getChildAt(i); if (other == view) continue;
            check(view.getRight() <= other.getLeft() || other.getRight() <= view.getLeft() || view.getBottom() <= other.getTop() || other.getBottom() <= view.getTop(), "reset actions do not overlap"); }
    }
    private void check(boolean okay, String reason) { if (!okay) throw new AssertionError(reason); checks++; }
}
