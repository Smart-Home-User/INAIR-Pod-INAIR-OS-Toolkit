package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.view.MotionEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Dragging a Pod widget slider never turns the page. The three camera bar drags from the Pod's log
 * (starting 8-18 px below the bar and drifting about 50 px down) are replayed on the helper's real widget view: they
 * move the bar and stay on the page. A sideways swipe that starts on or near a slider (the camera's open picture panel,
 * the Pod brightness slider and its status line, the media seek bar, the volume arc) stays on the page; swipes from
 * the picture area, empty space and the bottom strip still turn pages. Run by PopupPolishInstrumentation with
 * "-e fixture fixes986".
 */
final class Fixes986Fixture {
    private int checks;

    private Fixes986Fixture() {}

    static String run(Instrumentation instrumentation) throws Exception {
        return new Fixes986Fixture().runAll(instrumentation);
    }

    /** {startX, startY, endX, endY} of the camera bar drags in the Pod's log after 985 (Nov 28, 12:30). */
    private static final float[][] POD_DRAGS = {{273, 298, 256, 351}, {241, 308, 133, 356}, {237, 305, 125, 357}};
    private static final int[] PANEL = {PodCameraWidget.LIVE, 1, PodCameraWidget.REC_OFF, 3};

    private String runAll(Instrumentation instrumentation) throws Exception {
        Context context = instrumentation.getTargetContext();
        for (float[] drag : POD_DRAGS)
            check(PodCameraWidget.onBar(PANEL, drag[0], drag[1]),
                    "986: a drag starting where the Pod's log shows (" + drag[0] + "," + drag[1] + ") grabs the camera bar");
        check(!PodCameraWidget.onBar(PANEL, 208f, PodCameraWidget.RESET_TOP + 2f), "Reset all keeps its own taps");
        guardZones();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> {
            try { helperView(context); } catch (Throwable thrown) { failure.set(thrown); }
        });
        if (failure.get() instanceof AssertionError) throw (AssertionError) failure.get();
        if (failure.get() != null) throw new AssertionError(failure.get());
        return checks + " checks";
    }

    private void guardZones() {
        float y = PodCameraWidget.PANEL_STEP_Y;
        check(PodCameraWidget.panelGuards(PANEL, 208f, PodCameraWidget.PANEL_LABEL_Y)
                        && PodCameraWidget.panelGuards(PANEL, 208f, y) && PodCameraWidget.panelGuards(PANEL, 208f, PodCameraWidget.RESET_BOTTOM),
                "986: the open picture panel holds the page");
        check(!PodCameraWidget.panelGuards(PANEL, 208f, 150f) && !PodCameraWidget.panelGuards(PANEL, 208f, 356f)
                        && !PodCameraWidget.panelGuards(new int[]{PodCameraWidget.LIVE, 1, 0, 2}, 208f, y),
                "986: the picture area, the bottom strip and a closed panel still swipe");
        check(PodSettingsLayout.actionAt(300f, 185f) == PodSettingsLayout.BRIGHTNESS
                        && PodSettingsLayout.actionAt(300f, 100f) == PodSettingsLayout.RESET_BRIGHTNESS,
                "986: the brightness slider grabs down through its status line; Reset keeps its taps");
        check(PodSettingsLayout.sliderGuards(200f, 194f) && !PodSettingsLayout.sliderGuards(200f, 330f),
                "986: the brightness row holds the page; the empty space below the cards still swipes");
        check(PodSettingsLayout.onSlider(PodSettingsLayout.SLIDER_GRAB_BOTTOM), "A grabbed brightness slider follows in its whole grab zone");
        check(MediaSeek.guards(new String[0], 208f, MediaSeek.Y - 28f) && MediaSeek.guards(new String[0], 208f, MediaSeek.Y)
                        && !MediaSeek.guards(new String[0], 208f, MediaSeek.Y + 30f) && !MediaSeek.guards(new String[0], 208f, 200f),
                "986: the seek bar holds the page; the footer and the buttons above still swipe");
        float top = PodVolumeArc.Y - PodVolumeArc.RADIUS;
        check(PodVolumeArc.guards(208f, top - 35f) && PodVolumeArc.guards(208f, top + 35f),
                "986: near the volume arc holds the page");
        check(!PodVolumeArc.guards(PodVolumeArc.X, PodVolumeArc.Y) && !PodVolumeArc.guards(208f, 405f),
                "986: the volume page's centre and the gap at the bottom still swipe");
    }

    private void helperView(Context target) {
        Context fixture = new ContextWrapper(target) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return getBaseContext().getSharedPreferences("slider_swipe_fixture", mode);
            }
        };
        fixture.getSharedPreferences("", 0).edit().clear().commit();
        List<Integer> actions = new ArrayList<>();
        List<int[]> settings = new ArrayList<>();
        int[] pageChanges = {0};
        PodWidgetDeckWindowView deck = new PodWidgetDeckWindowView(fixture, new PodWidgetDeckWindowView.Host() {
            public void onExit() {}
            public void onMediaAction(String token, int a) {}
            public void onVolume(int d) {}
            public void onWidgetAction(int a) { actions.add(a); }
            public void onPodSettingsAction(int action, int value) { settings.add(new int[]{action, value}); }
            public void onHaptic() {}
            public void onPageChanged() { pageChanges[0]++; }
            public void onVisualChanged() {}
            public void onSketchSettingsChanged(int b, int e, int c, int bg, int m, boolean eraser) {}
        });
        try {
            deck.layout(0, 0, 416, 416);
            deck.setShakeClearEnabled(false);
            deck.setEnabledPages(new int[]{WidgetPages.CAMERA, WidgetPages.POD_SETTINGS, 0, 1});

            // The Pod's three camera bar drags: each moves the bar and stays on the page.
            for (float[] drag : POD_DRAGS) {
                deck.showPage(WidgetPages.CAMERA);
                deck.setCameraShape(PANEL);
                pageChanges[0] = 0;
                actions.clear();
                drag(deck, drag[0], drag[1], drag[2], drag[3]);
                boolean values = !actions.isEmpty();
                for (int action : actions) values &= PodCameraWidget.pictureSet(action);
                check(deck.getPage() == WidgetPages.CAMERA && pageChanges[0] == 0 && values,
                        "986: the Pod's drag " + drag[0] + "," + drag[1] + " -> " + drag[2] + "," + drag[3]
                                + " moves the camera bar and stays on the page (actions " + actions + ", page changes "
                                + pageChanges[0] + ")");
            }

            // A swipe across the panel's control names (not the bar) stays on the page and does nothing.
            deck.showPage(WidgetPages.CAMERA);
            deck.setCameraShape(PANEL);
            pageChanges[0] = 0;
            actions.clear();
            drag(deck, 300f, PodCameraWidget.PANEL_LABEL_Y, 120f, PodCameraWidget.PANEL_LABEL_Y + 6f);
            check(deck.getPage() == WidgetPages.CAMERA && pageChanges[0] == 0 && actions.isEmpty(),
                    "986: a swipe across the open picture panel stays on the page (" + actions + ")");
            // From the picture area or the bottom strip a swipe still turns the page.
            drag(deck, 300f, 150f, 130f, 150f);
            check(deck.getPage() != WidgetPages.CAMERA && pageChanges[0] == 1,
                    "986: a swipe across the picture still turns the page");
            deck.showPage(WidgetPages.CAMERA);
            deck.setCameraShape(PANEL);
            pageChanges[0] = 0;
            drag(deck, 270f, 356f, 150f, 356f);
            check(deck.getPage() != WidgetPages.CAMERA && pageChanges[0] == 1,
                    "986: a swipe along the bottom strip still turns the page");

            // Pod Settings: a drag starting on the status line moves the brightness slider and stays on the page.
            deck.showPage(WidgetPages.POD_SETTINGS);
            deck.setPodSettingsState(new PodSettingsState(PodBrightnessPolicy.OK, 50, false, true, true, true));
            pageChanges[0] = 0;
            settings.clear();
            drag(deck, 300f, 185f, 120f, 190f);
            int[] last = settings.isEmpty() ? null : settings.get(settings.size() - 1);
            check(deck.getPage() == WidgetPages.POD_SETTINGS && pageChanges[0] == 0 && last != null
                            && last[0] == PodSettingsLayout.BRIGHTNESS && last[1] == PodSettingsLayout.percentAt(120f),
                    "986: a drag starting below the brightness track moves it and stays on the page");
            // From the empty space below the cards a swipe still turns the page.
            drag(deck, 300f, 330f, 120f, 330f);
            check(deck.getPage() != WidgetPages.POD_SETTINGS && pageChanges[0] == 1,
                    "986: a swipe below the Pod Settings cards still turns the page");
        } finally {
            deck.release();
            fixture.getSharedPreferences("", 0).edit().clear().commit();
        }
    }

    /** One finger from start to end in raw frames, then the completed gesture, the order RawPodInputController uses. */
    private static void drag(PodWidgetDeckWindowView deck, float x0, float y0, float x1, float y1) {
        deck.handleRawPointer(MotionEvent.ACTION_DOWN, x0, y0);
        for (int i = 1; i <= 8; i++) {
            float t = i / 8f;
            deck.handleRawPointer(MotionEvent.ACTION_MOVE, x0 + (x1 - x0) * t, y0 + (y1 - y0) * t);
        }
        deck.handleRawPointer(MotionEvent.ACTION_UP, x1, y1);
        deck.handleRawGesture(x0, y0, x1, y1, 300L);
    }

    private void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }
}
