package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * (1) the USB Camera picture bar follows a finger like the Pod brightness slider: the rules (grab on the bar,
 * not on - / + / Reset all; follow near the bar, hold away from it; live values every 80 ms; the value at release;
 * a second finger or a closed panel ends it), the camera value for a point along the bar, and the helper's real
 * widget view (a drag sends values and is never a tap or a page swipe, even with the picture zoomed); (2) every
 * card on the Open-source licenses page ends with its link and the same gap below it. Run by
 * PopupPolishInstrumentation with "-e fixture fixes985"; the page's picture goes to the external files folder, fixes985/.
 */
final class Fixes985Fixture {
    private int checks;

    private Fixes985Fixture() {}

    static String run(Instrumentation instrumentation) throws Exception {
        return new Fixes985Fixture().runAll(instrumentation);
    }

    private String runAll(Instrumentation instrumentation) throws Exception {
        Context context = instrumentation.getTargetContext();
        licenseCards(instrumentation, context);  // first, so 984 (no PodCameraSlider) fails on the cards, not the class
        sliderRules();
        cameraValues();
        instrumentation.runOnMainSync(() -> helperView(context));
        // The camera page's pinch, pan, strip swipe, taps and consent checks still pass with the bar in place (their
        // own runner stops earlier on an outdated page-order check).
        AtomicReference<Throwable> zoom = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> {
            try { CameraZoomDeckChecks.verify(context); } catch (Throwable failure) { zoom.set(failure); }
        });
        check(zoom.get() == null, "985: the camera page's pinch, pan, swipe and tap checks: " + zoom.get());
        cameraHold(instrumentation, context);
        return checks + " checks";
    }

    // ---- the bar's rules ----------------------------------------------------------------------------------------
    private static final int[] PANEL = {PodCameraWidget.LIVE, 1, PodCameraWidget.REC_OFF, 3};
    private static final int[] PANEL_CLOSED = {PodCameraWidget.LIVE, 1, PodCameraWidget.REC_OFF, 2};
    private static final int[] CONTROLS_HIDDEN = {PodCameraWidget.LIVE, 0, PodCameraWidget.REC_OFF, 3};

    private void sliderRules() {
        float y = PodCameraWidget.PANEL_STEP_Y;
        long[] now = {1000L};
        List<Integer> sent = new ArrayList<>();
        PodCameraSlider slider = new PodCameraSlider(() -> now[0]);
        check(slider.event(MotionEvent.ACTION_DOWN, PANEL, PodCameraWidget.BAR_LEFT, y, sent::add) && sent.equals(List.of(0)),
                "985: a finger on the bar's left end sets the lowest value at once (" + sent + ")");
        check(slider.active() && slider.preview() == 0, "The bar is held");
        now[0] += 20L;
        slider.event(MotionEvent.ACTION_MOVE, PANEL, 208f, y, sent::add);
        check(sent.size() == 1 && slider.preview() == 500, "A move within 80 ms follows on screen but sends nothing yet");
        now[0] += 100L;
        float threeQuarters = PodCameraWidget.BAR_LEFT + 0.75f * (PodCameraWidget.BAR_RIGHT - PodCameraWidget.BAR_LEFT);
        slider.event(MotionEvent.ACTION_MOVE, PANEL, threeQuarters, y, sent::add);
        check(sent.size() == 2 && sent.get(1) == 750, "985: after 80 ms the newest value goes out (" + sent + ")");
        now[0] += 100L;
        slider.event(MotionEvent.ACTION_MOVE, PANEL, PodCameraWidget.BAR_RIGHT, y - PodCameraWidget.BAR_FOLLOW - 16f, sent::add);
        check(sent.size() == 2 && slider.preview() == 750, "985: away from the bar the value holds");
        slider.event(MotionEvent.ACTION_MOVE, PANEL, PodCameraWidget.BAR_RIGHT, y + 20f, sent::add);
        check(slider.preview() == 1000 && sent.size() == 3 && sent.get(2) == 1000, "Back near the bar it follows again");
        slider.event(MotionEvent.ACTION_UP, PANEL, PodCameraWidget.BAR_RIGHT, y + 20f, sent::add);
        check(sent.size() == 4 && sent.get(3) == 1000 && !slider.active(), "985: the value at release always goes out");

        for (float[] point : new float[][]{{PodCameraWidget.PANEL_DOWN_X, y}, {PodCameraWidget.PANEL_UP_X, y},
                {208f, PodCameraWidget.RESET_TOP + 12f}, {208f, y - PodCameraWidget.BAR_TOUCH - 4f}, {208f, PodCameraWidget.PANEL_LABEL_Y}}) {
            sent.clear();
            check(!slider.event(MotionEvent.ACTION_DOWN, PANEL, point[0], point[1], sent::add) && sent.isEmpty(),
                    "985: a finger at " + point[0] + "," + point[1] + " is not on the bar (the -, + and Reset all taps stay)");
        }
        check(!slider.event(MotionEvent.ACTION_DOWN, PANEL_CLOSED, 208f, y, sent::add)
                        && !slider.event(MotionEvent.ACTION_DOWN, CONTROLS_HIDDEN, 208f, y, sent::add) && sent.isEmpty(),
                "985: no bar to grab while the panel is closed or the controls are hidden");

        sent.clear();
        slider.event(MotionEvent.ACTION_DOWN, PANEL, 150f, y, sent::add);
        slider.event(MotionEvent.ACTION_POINTER_DOWN, PANEL, 150f, y, sent::add);
        now[0] += 200L;
        slider.event(MotionEvent.ACTION_MOVE, PANEL, 260f, y, sent::add);
        slider.event(MotionEvent.ACTION_UP, PANEL, 260f, y, sent::add);
        check(sent.size() == 1, "985: a second finger ends the drag without sending more (" + sent + ")");

        sent.clear();
        slider.event(MotionEvent.ACTION_DOWN, PANEL, 150f, y, sent::add);
        now[0] += 200L;
        slider.event(MotionEvent.ACTION_MOVE, PANEL_CLOSED, 260f, y, sent::add);
        slider.event(MotionEvent.ACTION_UP, PANEL_CLOSED, 260f, y, sent::add);
        check(sent.size() == 1, "985: the panel closing ends the drag");
        check(PodCameraWidget.barPermille(0f) == 0 && PodCameraWidget.barPermille(416f) == 1000,
                "Past either end the bar reads its end");
        check(PodCameraWidget.pictureSet(PodCameraWidget.PICTURE_SET) && PodCameraWidget.pictureSet(PodCameraWidget.PICTURE_SET_LAST)
                        && !PodCameraWidget.pictureSet(PodCameraWidget.PICTURE_RESET) && !PodCameraWidget.pictureSet(PodVolumeArc.ACTION_UP),
                "The bar's values have their own range");
    }

    // ---- camera values for a point along the bar ------------------------------------------------------------------
    private void cameraValues() {
        UvcPicture.Kind brightness = UvcPicture.KINDS.get(0);
        UvcPicture.Control signed = UvcPicture.control(brightness, -64, 64, 1, 0, 10);
        check(signed.at(0f) == -64 && signed.at(1f) == 64 && signed.at(0.5f) == 0, "985: the ends and the middle of -64..64");
        UvcPicture.Control coarse = UvcPicture.control(brightness, 0, 255, 5, 128, 128);
        check(coarse.at(0.5f) % 5 == 0 && Math.abs(coarse.at(0.5f) - 128) <= 3 && coarse.at(1f) == 255,
                "985: values land on the camera's own steps; the right end is its maximum");
        UvcPicture.Control onOff = UvcPicture.control(brightness, 0, 1, 1, 0, 0);
        check(onOff.at(0.4f) == 0 && onOff.at(0.6f) == 1, "An on/off control flips at the middle");
        check(signed.at(Float.NaN) == -64, "A bad point reads the minimum");
    }

    // ---- the helper's widget view ---------------------------------------------------------------------------------
    private void helperView(Context target) {
        Context fixture = new ContextWrapper(target) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return getBaseContext().getSharedPreferences("camera_bar_fixture", mode);
            }
        };
        fixture.getSharedPreferences("", 0).edit().clear().commit();
        List<Integer> actions = new ArrayList<>();
        List<CameraZoom.View> zooms = new ArrayList<>();
        int[] pageChanges = {0}, haptics = {0};
        PodWidgetDeckWindowView deck = new PodWidgetDeckWindowView(fixture, new PodWidgetDeckWindowView.Host() {
            public void onExit() {}
            public void onMediaAction(String token, int a) {}
            public void onVolume(int d) {}
            public void onWidgetAction(int a) { actions.add(a); }
            public void onCameraZoom(CameraZoom.View view, boolean done) { zooms.add(view); }
            public void onHaptic() { haptics[0]++; }
            public void onPageChanged() { pageChanges[0]++; }
            public void onVisualChanged() {}
            public void onSketchSettingsChanged(int b, int e, int c, int bg, int m, boolean eraser) {}
        });
        try {
            deck.layout(0, 0, 416, 416);
            deck.setShakeClearEnabled(false);
            deck.setEnabledPages(new int[]{WidgetPages.CAMERA, 0, 1});
            deck.showPage(WidgetPages.CAMERA);
            deck.setCameraShape(PANEL);
            pageChanges[0] = 0;
            haptics[0] = 0;
            float y = PodCameraWidget.PANEL_STEP_Y;

            // A full-width drag along the bar: values, never a page swipe or a tap.
            raw(deck, MotionEvent.ACTION_DOWN, PodCameraWidget.BAR_LEFT, y);
            raw(deck, MotionEvent.ACTION_MOVE, 208f, y);
            raw(deck, MotionEvent.ACTION_MOVE, PodCameraWidget.BAR_RIGHT, y);
            raw(deck, MotionEvent.ACTION_UP, PodCameraWidget.BAR_RIGHT, y);
            deck.handleRawGesture(PodCameraWidget.BAR_LEFT, y, PodCameraWidget.BAR_RIGHT, y, 300L);
            check(!actions.isEmpty() && actions.get(0) == PodCameraWidget.PICTURE_SET
                            && actions.get(actions.size() - 1) == PodCameraWidget.PICTURE_SET_LAST,
                    "985: on the helper's view a drag along the bar sends the left end first and the right end at release ("
                            + actions + ")");
            boolean onlyValues = true;
            for (int action : actions) onlyValues &= PodCameraWidget.pictureSet(action);
            check(onlyValues && deck.getPage() == WidgetPages.CAMERA && pageChanges[0] == 0,
                    "985: dragging the bar is never a tap or a page swipe (" + actions + ", page changes " + pageChanges[0] + ")");
            check(haptics[0] == 2, "A tick when the bar is grabbed and when it's let go (" + haptics[0] + ")");

            // A finger that leaves the bar: the value at release is where it left.
            actions.clear();
            raw(deck, MotionEvent.ACTION_DOWN, 150f, y);
            raw(deck, MotionEvent.ACTION_MOVE, 260f, y - 90f);
            raw(deck, MotionEvent.ACTION_UP, 260f, y - 90f);
            deck.handleRawGesture(150f, y, 260f, y - 90f, 300L);
            int left = PodCameraWidget.PICTURE_SET + PodCameraWidget.barPermille(150f);
            check(actions.size() == 2 && actions.get(0) == left && actions.get(1) == left,
                    "985: lifting away from the bar keeps the value where the finger left it (" + actions + ")");

            // The - button and Reset all still take taps.
            actions.clear();
            rawTap(deck, PodCameraWidget.PANEL_DOWN_X, y);
            rawTap(deck, 208f, PodCameraWidget.RESET_TOP + 12f);
            check(actions.equals(List.of(PodCameraWidget.PICTURE_DOWN, PodCameraWidget.PICTURE_RESET)),
                    "985: the - button and Reset all still work (" + actions + ")");

            // Zoomed in: a drag on the bar moves the bar, not the picture.
            raw(deck, MotionEvent.ACTION_DOWN, 180f, 160f);
            raw(deck, MotionEvent.ACTION_CANCEL, 180f, 160f);
            deck.handleRawContacts(2, new int[]{1, 2}, new float[]{180, 236}, new float[]{160, 160});
            deck.handleRawContacts(2, new int[]{1, 2}, new float[]{152, 264}, new float[]{160, 160});
            deck.handleRawContacts(0, new int[0], new float[0], new float[0]);
            CameraZoom.View zoomed = zooms.isEmpty() ? null : zooms.get(zooms.size() - 1);
            check(zoomed != null && zoomed.zoomed(), "Zoomed to 2x for the next check");
            int zoomEvents = zooms.size();
            actions.clear();
            raw(deck, MotionEvent.ACTION_DOWN, 150f, y);
            raw(deck, MotionEvent.ACTION_MOVE, 270f, y);
            raw(deck, MotionEvent.ACTION_UP, 270f, y);
            deck.handleRawGesture(150f, y, 270f, y, 300L);
            check(zooms.size() == zoomEvents && !actions.isEmpty()
                            && actions.get(actions.size() - 1) == PodCameraWidget.PICTURE_SET + PodCameraWidget.barPermille(270f),
                    "985: with the picture zoomed, a drag on the bar moves the bar and not the picture");

            // Panel closed: the same drag is the page's again (a zoomed picture pans).
            deck.setCameraShape(PANEL_CLOSED);
            actions.clear();
            raw(deck, MotionEvent.ACTION_DOWN, 150f, y);
            raw(deck, MotionEvent.ACTION_MOVE, 270f, y);
            raw(deck, MotionEvent.ACTION_UP, 270f, y);
            deck.handleRawGesture(150f, y, 270f, y, 300L);
            check(actions.isEmpty() && zooms.size() > zoomEvents, "985: with the panel closed nothing grabs the bar");
        } finally {
            deck.release();
            fixture.getSharedPreferences("", 0).edit().clear().commit();
        }
    }

    // ---- holding the camera while another page shows -----------------------------------------------------------------
    /**
     * Leaving the camera page for another Widget Deck page holds the stream (a minute), closing the widgets or
     * coming back ends the hold, and the minute running out ends it. The emulator has no USB camera, so this checks
     * the decisions; the stream itself carrying on is a Pod test.
     */
    private void cameraHold(Instrumentation instrumentation, Context context) throws Exception {
        check(PodCameraController.HOLD_MS == 60_000L, "985: a held camera stream runs for a minute");
        java.lang.reflect.Field held = PodCameraController.class.getDeclaredField("held");
        java.lang.reflect.Field expired = PodCameraController.class.getDeclaredField("holdExpired");
        held.setAccessible(true);
        expired.setAccessible(true);
        AtomicReference<PodCameraController> made = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> made.set(new PodCameraController(context, new PodCameraController.Helper() {
            public int grant(String deviceName) { return 0; }
            public boolean grantCamera() { return false; }
            public android.view.Surface open(int width, int height) { return null; }
            public void close() {}
        }, () -> {})));
        PodCameraController camera = made.get();
        AtomicReference<String> problem = new AtomicReference<>();
        try {
            instrumentation.runOnMainSync(() -> {
                try {
                    camera.visible(true, true);
                    camera.visible(false, true);
                    if (!held.getBoolean(camera)) problem.set("switching to another page holds the stream");
                    camera.visible(false, true);
                    if (problem.get() == null && !held.getBoolean(camera)) problem.set("staying on other pages keeps the hold");
                    camera.visible(false, false);
                    if (problem.get() == null && held.getBoolean(camera)) problem.set("closing the widgets ends the hold");
                    camera.visible(true, true);
                    camera.visible(false, true);
                    camera.visible(true, true);
                    if (problem.get() == null && held.getBoolean(camera)) problem.set("coming back to the page ends the hold");
                    camera.visible(false, true);
                    ((Runnable) expired.get(camera)).run();
                    if (problem.get() == null && held.getBoolean(camera)) problem.set("the minute running out ends the hold");
                    camera.visible(true);
                    camera.visible(false);
                    if (problem.get() == null && held.getBoolean(camera))
                        problem.set("hiding without a hold (display connected, screen asleep) stops the camera");
                } catch (IllegalAccessException failure) {
                    problem.set(failure.toString());
                }
            });
        } finally {
            instrumentation.runOnMainSync(camera::close);
        }
        check(problem.get() == null, "985: " + problem.get());
    }

    // ---- license cards ----------------------------------------------------------------------------------------------
    private void licenseCards(Instrumentation instrumentation, Context context) throws Exception {
        Intent intent = new Intent(context, OpenSourceLicensesActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Activity activity = instrumentation.startActivitySync(intent);
        try {
            instrumentation.waitForIdleSync();
            AtomicReference<String> problem = new AtomicReference<>();
            int[] shared = {0};
            instrumentation.runOnMainSync(() -> {
                View grid = activity.getWindow().getDecorView().findViewWithTag("licenses-grid");
                if (!(grid instanceof ViewGroup)) { problem.set("no library grid"); return; }
                ViewGroup tiles = (ViewGroup) grid;
                int below = -1, above = -1, cardGap = PodUi.dp(activity, ColumnGrid.GAP_DP);
                for (int i = 0; i < tiles.getChildCount(); i++) {
                    ViewGroup tile = (ViewGroup) tiles.getChildAt(i);
                    View link = tile.getChildAt(tile.getChildCount() - 1), last = tile.getChildAt(tile.getChildCount() - 2);
                    int linkBelow = tile.getHeight() - link.getBottom(), linkAbove = link.getTop() - last.getBottom();
                    if (below < 0) { below = linkBelow; above = linkAbove; }
                    else if (Math.abs(linkBelow - below) > 1 || Math.abs(linkAbove - above) > 1)
                        problem.set("card " + i + " has " + linkAbove + "/" + linkBelow + " px above/below its link, the first "
                                + above + "/" + below);
                    // The nearest card above in the same column sits one card gap higher.
                    View over = null;
                    for (int j = 0; j < tiles.getChildCount(); j++) {
                        View other = tiles.getChildAt(j);
                        if (other != tile && other.getLeft() == tile.getLeft() && other.getBottom() <= tile.getTop()
                                && (over == null || other.getBottom() > over.getBottom())) over = other;
                        if (j < i && other.getTop() == tile.getTop()) shared[0]++;
                    }
                    if (over != null && Math.abs(tile.getTop() - over.getBottom() - cardGap) > 1)
                        problem.set("card " + i + " sits " + (tile.getTop() - over.getBottom()) + " px below the card above it, not "
                                + cardGap);
                }
            });
            check(shared[0] > 0, "985: the window shows the cards side by side");
            check(problem.get() == null, "985: every license card is only as tall as its text, with even gaps between cards: "
                    + problem.get());
            Bitmap shot = SettledScreenshot.take(instrumentation);
            if (shot != null) {
                File folder = new File(context.getExternalFilesDir(null), "fixes985");
                if (!folder.isDirectory() && !folder.mkdirs()) throw new AssertionError("No picture folder");
                try (FileOutputStream out = new FileOutputStream(new File(folder, "licenses.png"))) {
                    check(shot.compress(Bitmap.CompressFormat.PNG, 100, out), "The page's picture is saved");
                } finally {
                    shot.recycle();
                }
            }
        } finally {
            instrumentation.runOnMainSync(activity::finish);
            instrumentation.waitForIdleSync();
        }
    }

    private static void raw(PodWidgetDeckWindowView deck, int action, float x, float y) { deck.handleRawPointer(action, x, y); }

    private static void rawTap(PodWidgetDeckWindowView deck, float x, float y) {
        raw(deck, MotionEvent.ACTION_DOWN, x, y);
        raw(deck, MotionEvent.ACTION_UP, x, y);
        deck.handleRawGesture(x, y, x, y, 80L);
    }

    private void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }
}
