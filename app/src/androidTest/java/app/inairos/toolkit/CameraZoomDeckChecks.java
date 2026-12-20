package app.inairos.toolkit;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.view.MotionEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * The helper's widget view on the live USB Camera page: two-finger pinch zooms for the whole
 * touch, one finger pans a zoomed picture without changing page, bottom-strip swipes still change
 * page, taps still reach the page, and leaving the page or losing video resets to 1x. Raw events
 * are fed in the order RawPodInputController sends them. Run from {@link PodTitleInstrumentation}.
 */
final class CameraZoomDeckChecks {
    static String verify(Context target) {
        Context fixture = new ContextWrapper(target) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return getBaseContext().getSharedPreferences("camera_zoom_fixture", mode);
            }
        };
        fixture.getSharedPreferences("", 0).edit().clear().commit();
        List<CameraZoom.View> zooms = new ArrayList<>();
        List<Boolean> settled = new ArrayList<>();
        List<Integer> actions = new ArrayList<>();
        int[] pageChanges = {0};
        PodWidgetDeckWindowView deck = new PodWidgetDeckWindowView(fixture, new PodWidgetDeckWindowView.Host() {
            public void onExit() {}
            public void onMediaAction(String token,int a) {}
            public void onVolume(int d) {}
            public void onWidgetAction(int a) { actions.add(a); }
            public void onCameraZoom(CameraZoom.View view, boolean done) { zooms.add(view); settled.add(done); }
            public void onHaptic() {}
            public void onPageChanged() { pageChanges[0]++; }
            public void onVisualChanged() {}
            public void onSketchSettingsChanged(int b, int e, int c, int bg, int m, boolean eraser) {}
        });
        deck.layout(0, 0, 416, 416);
        deck.setShakeClearEnabled(false);
        deck.setEnabledPages(new int[]{WidgetPages.CAMERA, 0, 1});
        deck.showPage(WidgetPages.CAMERA);
        int[] live = {PodCameraWidget.LIVE, 1, 0, 0};
        deck.setCameraShape(live);
        check(zooms.isEmpty(), "A live page at 1x reports nothing");
        pageChanges[0] = 0; // Showing the camera page above counted as one.

        // Pinch: first finger down, second joins (the deck cancels the first), fingers spread, both lift.
        raw(deck, MotionEvent.ACTION_DOWN, 180, 208);
        raw(deck, MotionEvent.ACTION_CANCEL, 180, 208);
        deck.handleRawContacts(2, new int[]{1, 2}, new float[]{180, 236}, new float[]{208, 208});
        deck.handleRawContacts(2, new int[]{1, 2}, new float[]{152, 264}, new float[]{208, 208});
        deck.handleRawContacts(0, new int[0], new float[0], new float[0]);
        CameraZoom.View pinched = last(zooms);
        check(pinched != null && Math.abs(pinched.zoom() - 2f) < 0.01f && last(settled), "Spreading 56 to 112 settles at 2x");
        check(deck.getPage() == WidgetPages.CAMERA && actions.isEmpty() && pageChanges[0] == 0,
                "A pinch is never a tap or a page swipe");
        // The Pod screen shows the frame the helper composes, so the zoom label must be in it.
        android.graphics.Bitmap clear = android.graphics.Bitmap.createBitmap(416, 416, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Bitmap labelled = deck.borrowPhysicalFrame(clear);
        check(labelled != null && labelled != clear && android.graphics.Color.alpha(labelled.getPixel(208, 138)) > 150,
                "The Pod frame shows the zoom label");
        check(android.graphics.Color.alpha(labelled.getPixel(208, 250)) == 0, "The picture area stays clear for the video");
        clear.recycle();

        // One finger pans the zoomed picture; a long horizontal drag doesn't change page.
        raw(deck, MotionEvent.ACTION_DOWN, 260, 200);
        raw(deck, MotionEvent.ACTION_MOVE, 210, 200);
        raw(deck, MotionEvent.ACTION_MOVE, 160, 200);
        raw(deck, MotionEvent.ACTION_UP, 160, 200);
        deck.handleRawGesture(260, 200, 160, 200, 300);
        CameraZoom.View panned = last(zooms);
        check(deck.getPage() == WidgetPages.CAMERA && pageChanges[0] == 0, "Dragging a zoomed picture keeps the page");
        check(Math.abs(panned.centerX() - (pinched.centerX() + 50f)) < 0.5f && last(settled), "Dragged 100 at 2x moves the view 50");

        // A tap still toggles the controls while zoomed.
        rawTap(deck, 208, 180);
        check(actions.size() == 1 && actions.get(0) == PodCameraWidget.TOGGLE, "A tap still reaches the page");

        // Lost video resets to 1x (once).
        int before = zooms.size();
        deck.setCameraShape(new int[]{PodCameraWidget.STARTING, 1, 0, 0});
        check(zooms.size() == before + 1 && !last(zooms).zoomed(), "Video lost: back to 1x");
        deck.setCameraShape(new int[]{PodCameraWidget.NO_CAMERA, 1, 0, 0});
        check(zooms.size() == before + 1, "No repeat reset");

        // Zoom again, then a swipe along the bottom strip changes page and resets the zoom.
        deck.setCameraShape(live);
        raw(deck, MotionEvent.ACTION_DOWN, 200, 208);
        raw(deck, MotionEvent.ACTION_CANCEL, 200, 208);
        deck.handleRawContacts(2, new int[]{3, 4}, new float[]{180, 236}, new float[]{208, 208});
        deck.handleRawContacts(2, new int[]{3, 4}, new float[]{152, 264}, new float[]{208, 208});
        deck.handleRawContacts(0, new int[0], new float[0], new float[0]);
        check(last(zooms).zoomed(), "Zoomed again");
        // (Between the picture and the footer ring, whose chevrons keep working at any zoom.)
        raw(deck, MotionEvent.ACTION_DOWN, 270, 356);
        raw(deck, MotionEvent.ACTION_MOVE, 210, 356);
        raw(deck, MotionEvent.ACTION_UP, 150, 356);
        deck.handleRawGesture(270, 356, 150, 356, 250);
        check(deck.getPage() != WidgetPages.CAMERA && pageChanges[0] == 1, "Bottom-strip swipe still changes page while zoomed (page "
                + deck.getPage() + ", changes " + pageChanges[0] + ", actions " + actions + ")");
        check(!last(zooms).zoomed() && last(settled), "Leaving the page resets the zoom");

        // At 1x a swipe across the picture changes page as before.
        deck.showPage(WidgetPages.CAMERA);
        deck.setCameraShape(live);
        int changes = pageChanges[0];
        raw(deck, MotionEvent.ACTION_DOWN, 300, 200);
        raw(deck, MotionEvent.ACTION_MOVE, 220, 200);
        raw(deck, MotionEvent.ACTION_UP, 140, 200);
        deck.handleRawGesture(300, 200, 140, 200, 250);
        check(pageChanges[0] == changes + 1, "At 1x a swipe changes page");

        // A pan cut short by an invalid-time frame (contacts 0, no pointer up) still ends and settles.
        deck.showPage(WidgetPages.CAMERA);
        deck.setCameraShape(live);
        raw(deck, MotionEvent.ACTION_DOWN, 200, 208);
        raw(deck, MotionEvent.ACTION_CANCEL, 200, 208);
        deck.handleRawContacts(2, new int[]{7, 8}, new float[]{180, 236}, new float[]{208, 208});
        deck.handleRawContacts(2, new int[]{7, 8}, new float[]{152, 264}, new float[]{208, 208});
        deck.handleRawContacts(0, new int[0], new float[0], new float[0]);
        raw(deck, MotionEvent.ACTION_DOWN, 260, 200);
        raw(deck, MotionEvent.ACTION_MOVE, 200, 200);
        int beforeCut = settled.size();
        deck.handleRawContacts(0, new int[0], new float[0], new float[0]);
        check(settled.size() == beforeCut + 1 && last(settled), "A cancelled pan settles instead of staying active");

        // A touch held from before the Allow prompt appeared is not an Allow tap; a fresh one is.
        deck.setCameraShape(new int[]{PodCameraWidget.NO_CAMERA, 1, 0, 0});
        actions.clear();
        raw(deck, MotionEvent.ACTION_DOWN, 268, 303);
        deck.setCameraShape(new int[]{PodCameraWidget.CONSENT, 1, 0, 0});
        raw(deck, MotionEvent.ACTION_UP, 268, 303);
        deck.handleRawGesture(268, 303, 268, 303, 900);
        check(actions.isEmpty(), "A held touch doesn't become Allow when the prompt appears under it");
        rawTap(deck, 268, 303);
        check(actions.size() == 1 && actions.get(0) == PodCameraWidget.ALLOW, "A fresh tap on Allow works");

        // A pinch on another page does nothing.
        deck.showPage(0);
        int count = zooms.size();
        deck.handleRawContacts(2, new int[]{5, 6}, new float[]{180, 236}, new float[]{208, 208});
        deck.handleRawContacts(2, new int[]{5, 6}, new float[]{100, 316}, new float[]{208, 208});
        deck.handleRawContacts(0, new int[0], new float[0], new float[0]);
        check(zooms.size() == count, "Other pages ignore pinches");
        deck.release();
        fixture.getSharedPreferences("", 0).edit().clear().commit();
        return "; camera pinch/pan/strip swipe/tap/reset/cancelled pan/held-touch consent on the helper's widget view";
    }

    private static void raw(PodWidgetDeckWindowView deck, int action, float x, float y) { deck.handleRawPointer(action, x, y); }

    private static void rawTap(PodWidgetDeckWindowView deck, float x, float y) {
        raw(deck, MotionEvent.ACTION_DOWN, x, y);
        raw(deck, MotionEvent.ACTION_UP, x, y);
        deck.handleRawGesture(x, y, x, y, 80);
    }

    private static <T> T last(List<T> list) { return list.isEmpty() ? null : list.get(list.size() - 1); }

    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

    private CameraZoomDeckChecks() {}
}
