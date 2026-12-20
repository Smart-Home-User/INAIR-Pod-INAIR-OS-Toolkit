package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

/** Synthetic isolated widget fixture; no hardware readers, activities, media or sensor capture. */
public final class WidgetShortcutsInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            String qemu = (String) Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class).invoke(null, "ro.kernel.qemu");
            check("1".equals(qemu) && (Build.MODEL.contains("sdk") || Build.FINGERPRINT.contains("generic")),
                    "Shortcut instrumentation requires an isolated emulator");
            AtomicReference<Throwable> failure = new AtomicReference<>();
            runOnMainSync(() -> { try { verify(); } catch (Throwable error) { failure.set(error); } });
            if (failure.get() != null) throw new AssertionError(failure.get());
            result.putString("result", "PASS: stable IDs and grouped deck order migration, enabled/preferred policy, full sheet/screenshot pages, raw/direct tap and scroll ownership, footer/volume navigation, circular/scaled rendering");
            finish(-1, result);
        } catch (Throwable error) { result.putString("result", "FAIL: " + error); finish(0, result); }
    }

    private void verify() throws Exception {
        Context context = new ContextWrapper(getTargetContext()) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return getBaseContext().getSharedPreferences("widget_shortcuts_fixture", mode);
            }
        };
        SharedPreferences prefs = context.getSharedPreferences("", 0);
        prefs.edit().clear().commit();
        check(ids(AppPreferences.getWidgetPageOrder(context)).equals("0,16,8,7,13,2,3,11,4,5,6,14"), "Clock, Wallpaper, Navigation and Time lead the grouped deck");
        prefs.edit().putString("widget_page_order", "3,5,0,7,1,2,4,6").commit();
        AppPreferences.setPreferredHomeWidget(context, AppPreferences.WidgetPage.SKETCHPAD);
        check(ids(AppPreferences.getWidgetPageOrder(context)).equals("3,11,5,0,16,8,7,13,2,4,6,14"), "Legacy order keeps existing positions and groups remote and Pod settings pages");
        check(AppPreferences.getPreferredHomeWidget(context).id == 5, "Preferred mapping preserved");
        ArrayList<AppPreferences.WidgetPage> custom = new ArrayList<>();
        for (int id : new int[]{3,5,0,7,1,2,4,6,8}) custom.add(AppPreferences.WidgetPage.fromId(id));
        AppPreferences.setWidgetPageOrder(context, custom);
        check(AppPreferences.getWidgetPageOrder(context).get(8).id == 8, "Explicit user move is preserved");
        check(AppPreferences.setWidgetPageEnabled(context, AppPreferences.WidgetPage.SHORTCUTS, false), "Hub can be hidden");
        check(!contains(AppPreferences.getEnabledWidgetPageIds(context), 8), "Hidden Hub removed from live navigation");
        AppPreferences.setWidgetPageEnabled(context, AppPreferences.WidgetPage.SHORTCUTS, true);
        for (AppPreferences.WidgetPage page : AppPreferences.WidgetPage.values())
            if (page.id != 0 && page.id != 8) AppPreferences.setWidgetPageEnabled(context, page, false);
        check(!AppPreferences.setWidgetPageEnabled(context, AppPreferences.WidgetPage.CLOCK, false), "Cannot leave only an empty shortcuts page");
        prefs.edit().clear().commit();
        AppPreferences.setPreferredHomeWidget(context, AppPreferences.WidgetPage.SKETCHPAD);
        int[] order = AppPreferences.getEnabledWidgetPageIds(context);
        byte[] png = PodWidgetDeckActivity.renderDeck(context, null, "", PodWidgetDeckActivity.DeckState.empty());
        Bitmap sheet = BitmapFactory.decodeByteArray(png, 0, png.length);
        check(sheet != null && sheet.getWidth() == 416 && sheet.getHeight() == WidgetPages.SHEET_HEIGHT, "Complete current sheet pages");
        check(png.length < 800_000, "Fixture sheet remains bounded for Binder transport");
        int[] changes = {0}; ArrayList<Integer> actions = new ArrayList<>();
        PodWidgetDeckWindowView view = new PodWidgetDeckWindowView(context, new PodWidgetDeckWindowView.Host() {
            public void onExit() {} public void onMediaAction(String token,int a) { actions.add(a); } public void onVolume(int d) {}
            public void onWidgetAction(int a) { actions.add(a); } public void onHaptic() {}
            public void onPageChanged() { changes[0]++; } public void onVisualChanged() {}
            public void onSketchSettingsChanged(int b, int e, int c, int bg, int m, boolean eraser) {}
        });
        PodWidgetDeckActivity.PodDeckView regular = new PodWidgetDeckActivity.PodDeckView(context,
                new PodWidgetDeckActivity.PodDeckView.Host() {
                    public void onExit() {} public void onMediaAction(String token,int a) {} public void onVolume(int d) {}
                    public String privilegeStatus() { return ""; } public String controllerStatus() { return ""; }
                    public PodWifiStatus.Snapshot wifiStatus() { return new PodWifiStatus.Snapshot(PodWifiStatus.DISCONNECTED, -1); }
                    public int volumePercent() { return 50; }
                });
        try {
            view.setShakeClearEnabled(false); view.setSheet(sheet); view.setEnabledPages(order); view.setPreferredPage(5);
            view.setToolModes(1, 0); view.layout(0, 0, 416, 416); view.showPage(8);
            save(view.borrowPhysicalFrame(null), "shortcuts-first.png");
            Bitmap copy = WidgetScreenshotFrame.copy(sheet, view.borrowPhysicalFrame(null), 8);
            check(copy != null && copy.getPixel(208,208)==view.borrowPhysicalFrame(null).getPixel(208,208)&&copy.getPixel(0,0)==0, "Screenshot contains actual circular Hub frame"); copy.recycle();
            int before = changes[0]; actions.clear();
            float timerY = rowCenter(2); // Clock and Wallpaper precede Time in the shortcut list.
            raw(view, MotionEvent.ACTION_DOWN, 208, timerY); raw(view, MotionEvent.ACTION_UP, 208, timerY);
            view.handleRawGesture(208, timerY, 208, timerY, 100);
            check(view.getPage() == 7 && changes[0] == before + 1 && actions.isEmpty(), "Raw row tap opens once and cannot replay on Timer");
            view.showPage(8); before = changes[0];
            for (int i = 0; i < 3; i++) {
                raw(view, MotionEvent.ACTION_DOWN, 180, 316); raw(view, MotionEvent.ACTION_MOVE, 180, 146);
                raw(view, MotionEvent.ACTION_UP, 180, 146); view.handleRawGesture(180, 316, 180, 146, 350);
            }
            check(view.getPage() == 8 && changes[0] == before, "Vertical scroll never selects or navigates");
            save(view.borrowPhysicalFrame(null), "shortcuts-last.png");
            raw(view, MotionEvent.ACTION_DOWN, 180, 234); raw(view, MotionEvent.ACTION_CANCEL, 180, 234);
            raw(view, MotionEvent.ACTION_UP, 180, 234); view.handleRawGesture(180, 234, 180, 234, 200);
            check(view.getPage() == 8, "Cancelled contact does not activate a row");
            raw(view, MotionEvent.ACTION_DOWN, SketchNavigation.RIGHT_X, SketchNavigation.Y); raw(view, MotionEvent.ACTION_UP, SketchNavigation.RIGHT_X, SketchNavigation.Y);
            view.handleRawGesture(SketchNavigation.RIGHT_X, SketchNavigation.Y, SketchNavigation.RIGHT_X, SketchNavigation.Y, 100);
            check(view.getPage() == 7, "Hub footer navigates once to next enabled page");
            view.showPage(8); view.cyclePage(-1); check(view.getPage() == WidgetPages.WALLPAPER, "Previous page from Navigation is Wallpaper");

            // Fresh direct-window view: scroll and select without raw callbacks.
            view.setEnabledPages(new int[]{0,8,6,5}); view.showPage(8);
            touch(view, MotionEvent.ACTION_DOWN, 180, rowCenter(0)); touch(view, MotionEvent.ACTION_UP, 180, rowCenter(0));
            check(view.getPage() == 0, "Direct touch uses enabled order, not fixed positions");
            regular.layout(0, 0, 416, 416); regular.setPage(8);
            touch(regular, MotionEvent.ACTION_DOWN, 180, rowCenter(0)); touch(regular, MotionEvent.ACTION_UP, 180, rowCenter(0));
            java.lang.reflect.Field page = regular.getClass().getDeclaredField("page"); page.setAccessible(true);
            check(page.getInt(regular) == 0, "Regular app row opens the same widget");
            regular.setPage(8);
            for (int[] size : new int[][]{{416,416},{320,480},{840,480},{1280,480}}) {
                regular.measure(View.MeasureSpec.makeMeasureSpec(size[0], View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(size[1], View.MeasureSpec.EXACTLY));
                regular.layout(0,0,size[0],size[1]);
                Bitmap frame = Bitmap.createBitmap(size[0],size[1],Bitmap.Config.ARGB_8888);
                regular.draw(new Canvas(frame)); frame.recycle();
            }
            SafeBitmapText text = SafeBitmapText.get(context);
            for (int id : WidgetPages.defaultOrder()) check(WidgetShortcutArtwork.LABEL_X
                    + text.width(WidgetShortcutList.label(id), WidgetShortcutArtwork.LABEL_SIZE, false)
                    <= WidgetShortcutArtwork.STAR_X - 7f - 8f,
                    "Row label leaves breathing room before the preferred star: " + id);
            for (int number = 1; number <= WidgetPages.DECK_COUNT; number++) {
                float left = WidgetShortcutArtwork.PAGE_RIGHT - text.width("Pg " + number,
                        WidgetShortcutArtwork.PAGE_SIZE,false);
                check(left >= WidgetShortcutArtwork.STAR_X + 7f + 4f,
                        "Right-aligned page badge leaves space after the preferred star");
                check(WidgetShortcutList.RIGHT - WidgetShortcutArtwork.PAGE_RIGHT >= 10f,
                        "Page badge stays padded inside the button's right edge");
            }
            check(text.width(WidgetPages.NAVIGATION_TITLE,WidgetPages.TITLE_SIZE,true)
                    <= WidgetShortcutArtwork.HEADER_RIGHT - WidgetShortcutArtwork.HEADER_LEFT - 16f,
                    "Full navigation title fits with padding inside the header clearing area");
            check(AppPreferences.WidgetPage.QUICK.label.equals(WidgetShortcutList.label(2))
                    && AppPreferences.WidgetPage.SHORTCUTS.label.equals(WidgetShortcutList.label(8)),
                    "Navigation, setup and preferred-widget labels share one source");
            check(WidgetShortcutArtwork.RAIL_LEFT - WidgetShortcutList.RIGHT >= 12f,
                    "Separate scrollbar gutter never touches shortcut buttons");
            check(rowCenter(3) + WidgetShortcutList.ROW_HEIGHT * .5f <= WidgetShortcutList.BOTTOM,
                    "Four full compact rows fit without cropping");
        } finally { view.release(); sheet.recycle(); prefs.edit().clear().commit(); }
    }
    private static float rowCenter(int index) {
        return WidgetShortcutList.TOP + index * WidgetShortcutList.STEP + WidgetShortcutList.ROW_HEIGHT * .5f;
    }
    private void save(Bitmap frame, String name) throws Exception {
        File directory = new File(getTargetContext().getExternalFilesDir(null), "widget-shortcuts-test");
        if (!directory.isDirectory() && !directory.mkdirs()) throw new java.io.IOException("Test image directory");
        try (FileOutputStream output = new FileOutputStream(new File(directory, name))) {
            if (!frame.compress(Bitmap.CompressFormat.PNG, 100, output)) throw new java.io.IOException("Test image export");
        }
    }
    private static void raw(PodWidgetDeckWindowView view, int action, float x, float y) { view.handleRawPointer(action,x,y); }
    private static void touch(View view, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(100, 120, action, x, y, 0);
        try { view.onTouchEvent(event); } finally { event.recycle(); }
    }
    private static boolean contains(int[] values, int id) { for (int value : values) if (value == id) return true; return false; }
    private static String ids(java.util.List<AppPreferences.WidgetPage> pages) {
        StringBuilder result = new StringBuilder(); for (AppPreferences.WidgetPage page : pages) {
            if (result.length() > 0) result.append(','); result.append(page.id);
        } return result.toString();
    }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
