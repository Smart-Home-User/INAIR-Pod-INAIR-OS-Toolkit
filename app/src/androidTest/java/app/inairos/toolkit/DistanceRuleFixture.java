package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Window tab multi-window distance section: rule and timing dropdowns, the disabled
 * slider, Done saving the rule, the centered divider, the Toolkit link and the Hidden footer gap.
 * Synthetic host and owned Canvas only; no native, backend or display operations.
 */
final class DistanceRuleFixture {
    private static final String TAG = "DistanceRuleFixture";
    private static final float W = 1920, H = 1080;

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    private static void set(Object target, String name, Object value) throws Exception {
        Field field = DisplayModePanel.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
    private static Object get(Object target, String name) throws Exception {
        Field field = DisplayModePanel.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }
    private static Object invoke(Object target, String name, Class<?>[] types, Object... args)
            throws Exception {
        Method method = DisplayModePanel.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(target, args);
    }

    static void run(Context context) throws Exception {
        run(context, false);
    }

    static void run(Context context, boolean temporaryOnly) throws Exception {
        AtomicInteger previews = new AtomicInteger(), saves = new AtomicInteger();
        AtomicInteger dones = new AtomicInteger(), cancels = new AtomicInteger();
        AtomicInteger opened = new AtomicInteger(), drawers = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        float[] lastPreview = {Float.NaN};
        float[] savedDistance = {Float.NaN};
        boolean[] savedApply = {false};
        int[] savedTiming = {-1};
        DisplayModePanel panel = new DisplayModePanel(context, new DisplayModePanel.Host() {
            public int[] getTargetDisplayInfo() { return new int[]{25, (int) W, (int) H}; }
            public DisplayModePanel.DisplayCapabilities getDisplayCapabilities() {
                throw new AssertionError("Native read");
            }
            public List<DisplayModePanel.WindowTarget> getAppWindows() { return List.of(); }
            public int getPreferredWindowLayout(DisplayModePanel.WindowTarget target) { return 0; }
            public boolean applyWindowLayout(DisplayModePanel.WindowTarget target, int layout) {
                throw new AssertionError("Apply layout");
            }
            public boolean relaunchWindow(DisplayModePanel.WindowTarget target) {
                throw new AssertionError("Relaunch");
            }
            public boolean previewWindowDistance(float value) {
                previews.incrementAndGet();
                lastPreview[0] = value;
                return true;
            }
            public boolean saveWindowDistanceRule(float distance, boolean apply, int timing) {
                saves.incrementAndGet();
                savedDistance[0] = distance;
                savedApply[0] = apply;
                savedTiming[0] = timing;
                return true;
            }
            public boolean isDpadNavigationEnabled() { return false; }
            public void onDpadNavigationRequested(boolean enabled) {
                throw new AssertionError("Input mode");
            }
            public void onDismissRequested(DisplayModePanel.DismissReason reason) {
                if (reason == DisplayModePanel.DismissReason.DONE) dones.incrementAndGet();
                else cancels.incrementAndGet();
            }
            public void onHaptic(int type) {}
            public void onDpadSelectArmed() {}
            public void onResultReady(String title, String detail) {
                throw new AssertionError("Apply result");
            }
            public void onOpenToolkitRequested() { opened.incrementAndGet(); }
            public void onOpenAppDrawerRequested() { drawers.incrementAndGet(); }
            // "Close all app windows" closes through the same per-window path (synthetic, background thread).
            public boolean closeWindow(DisplayModePanel.WindowTarget target) {
                closes.incrementAndGet();
                return true;
            }
        }, new DisplayModePanel.ModeBackend() {
            public DisplayModePanel.ModeState read() { throw new AssertionError("Native read"); }
            public void prepare(boolean reconnect) { throw new AssertionError("Native prepare"); }
            public boolean write(DisplayModePanel.ModeState state) {
                throw new AssertionError("Native write");
            }
            public void transition(boolean reconnect) {
                throw new AssertionError("Display transition");
            }
        });
        try {
            panel.setNativePointerView(new View(context));
            float scale = PopupSizing.controls((int) W, (int) H);
            float left = (W - 760f * scale) / 2f;
            float cardTop = (H - PopupControlLayout.MAX_CARD_HEIGHT * scale) / 2f;
            float pageTop = cardTop;
            // The Window tab's distance section and footer sit higher with the old shape row gone; this fixture
            // lists no window, so by the bare shift.
            float winTop = cardTop - PopupControlLayout.WINDOW_SHIFT_BARE * scale;
            float contentLeft = left + 32f * scale, contentRight = left + 728f * scale;
            if (temporaryOnly) {
                reset(panel, 5f, true, WindowSceneControl.TIMING_FIRST_WINDOW);
                float ruleX = contentLeft + 100f * scale;
                float ruleY = winTop + (PopupControlLayout.WINDOW_RULE_TOP + PopupControlLayout.WINDOW_RULE_BOTTOM) / 2f * scale;
                float tempY = winTop + (PopupControlLayout.WINDOW_RULE_TOP - 42f - 58f) * scale;  // Middle row
                float sliderY = winTop + PopupControlLayout.WINDOW_SLIDER_Y * scale;
                float footerY = winTop + (PopupControlLayout.WINDOW_FOOTER_TOP + 34f) * scale;
                panel.handlePointer(ruleX, ruleY, true);
                android.graphics.RectF[] rows = (android.graphics.RectF[]) invoke(panel, "distanceMenuRows",
                        new Class[]{float.class,float.class,float.class,float.class},contentLeft,contentRight,winTop,scale);
                check((int) get(panel,"distanceMenu")==6 && rows.length==3,
                        "Window Controls offers a third temporary distance choice");
                String[] labels = (String[]) invoke(panel, "distanceMenuLabels", new Class[]{});
                check(java.util.Arrays.equals(labels, new String[]{"Disabled", "Use temporary distance",
                        "Use preferred distance"}), "948: Use temporary distance sits between Disabled and"
                        + " Use preferred distance: " + java.util.Arrays.toString(labels));
                save(context,panel,"popup876-temporary-menu");
                panel.handlePointer(ruleX, tempY, true);
                check((boolean) get(panel,"temporaryDistance") && !(boolean) invoke(panel,"timingDropdownShown",new Class[]{}),
                        "Temporary selection hides the saved rule's timing control");
                panel.handlePointer(contentLeft + 180f * scale, sliderY, true);
                check(previews.get()==1 && lastPreview[0]!=5f && panel.hasUnappliedChanges(),
                        "Temporary selection previews on a live slider");
                save(context,panel,"popup876-temporary-selected");
                float preview = lastPreview[0];
                panel.handlePointer(left + 500f * scale, footerY, true);
                check(saves.get()==0 && dones.get()==1 && lastPreview[0]==preview
                        && !(boolean) get(panel,"distancePreviewed")
                        && (boolean) get(panel,"openingRuleApply")
                        && (int) get(panel,"openingRuleTiming")==WindowSceneControl.TIMING_FIRST_WINDOW,
                        "Done keeps the preview with the preferred distance and timing untouched");
                panel.hide();
                check(previews.get()==1,"Dismissing after Done keeps the temporary preview");
                reset(panel, 5f, false, WindowSceneControl.TIMING_EVERY_WINDOW);
                set(panel,"focus",6);
                panel.select();
                panel.navigate(RawPodInputController.MENU_DOWN);
                panel.select();
                check((boolean) get(panel,"temporaryDistance"),"948: D-pad down from Disabled reaches Temporary");
                panel.handlePointer(contentLeft + 180f * scale, sliderY, true);
                panel.hide();
                check(lastPreview[0]==5f && saves.get()==0,"Cancel restores the opening scene without saving");
                return;
            }
            // The link left its own row, so the popup's fitted height shrank 888 -> 848.
            check(PopupControlLayout.MAX_CARD_HEIGHT <= 848f,
                    "Window tab grew the popup (every tab would shrink)");

            reset(panel, 5f, false, WindowSceneControl.TIMING_EVERY_WINDOW);
            // With Disabled the slider still moves the open windows, as a one-off: Done keeps
            // it for them and saves nothing (no rule, no preferred or INAIR saved distance).
            float sliderY = winTop + PopupControlLayout.WINDOW_SLIDER_Y * scale;
            float footerY = winTop + (PopupControlLayout.WINDOW_FOOTER_TOP + 34f) * scale;
            panel.handlePointer((contentLeft + contentRight) / 2f, sliderY, true);
            check(previews.get() == 1 && panel.hasUnappliedChanges()
                    && String.valueOf(get(panel, "statusMessage")).equals("Distance preview - Done keeps it, not saved"),
                    "726: with Disabled the slider previews a one-off: " + get(panel, "statusMessage"));
            check(!(boolean) invoke(panel, "timingDropdownShown", new Class[]{}),
                    "Timing dropdown shown while Disabled");
            save(context, panel, "popup726-oneoff");
            panel.handlePointer(left + 400f * scale, footerY, true);
            check(saves.get() == 0 && dones.get() == 1 && previews.get() == 1
                    && !(boolean) get(panel, "distancePreviewed"),
                    "726: Done keeps a one-off distance for the open windows and saves nothing");

            // Reset, at the right of the section title, puts the slider back to 7.0 (a
            // preview like a drag); at 7.0 it's dimmed and does nothing.
            reset(panel, 5f, true, WindowSceneControl.TIMING_EVERY_WINDOW);
            android.graphics.RectF resetBox = (android.graphics.RectF) invoke(panel, "resetBounds",
                    new Class[]{float.class, float.class, float.class, float.class},
                    contentLeft, contentRight, winTop, scale);
            float titleBaseline = winTop + PopupControlLayout.WINDOW_SECTION_TITLE * scale;
            check(resetBox.right <= contentRight + 12f * scale && resetBox.top < titleBaseline
                    && resetBox.bottom > titleBaseline - 4f * scale
                    && resetBox.bottom <= winTop + PopupControlLayout.WINDOW_DISTANCE_TOP * scale,
                    "726: Reset sits on the title row, clear of the slider");
            panel.handlePointer(resetBox.centerX(), resetBox.centerY(), false);
            check((int) get(panel, "focus") == 8, "726: hovering Reset focuses it");
            save(context, panel, "popup726-reset-hover");
            // With the touchscreen as D-pad the focused slider has a ring (it looked skipped), and the
            // toggle says it's for this popup; left / right move it.
            set(panel, "dpadNavigationEnabled", true);
            set(panel, "pointerActive", false);
            set(panel, "focus", 3);
            save(context, panel, "popup865-dpad-slider");
            float before865 = (float) get(panel, "draftWindowDistance");
            int previews865 = previews.get();
            float lastPreview865 = lastPreview[0];
            panel.navigate(RawPodInputController.MENU_RIGHT);
            check(Math.abs((float) get(panel, "draftWindowDistance") - (before865 + .1f)) < .02f,
                    "865: the D-pad's right steps the focused slider: " + get(panel, "draftWindowDistance"));
            panel.navigate(RawPodInputController.MENU_LEFT);
            previews.set(previews865);  // the checks below count the pointer's previews only
            lastPreview[0] = lastPreview865;
            set(panel, "dpadNavigationEnabled", false);
            set(panel, "focus", 8);
            panel.handlePointer(resetBox.centerX(), resetBox.centerY(), true);
            check(previews.get() == 2 && Math.abs(lastPreview[0] - WindowSceneControl.DEFAULT_DISTANCE) < .001f
                    && Math.abs((float) get(panel, "draftWindowDistance") - WindowSceneControl.DEFAULT_DISTANCE) < .001f
                    && panel.hasUnappliedChanges(),
                    "726: Reset previews 7.0 (Done saves, Cancel undoes): " + lastPreview[0]);
            check(!(boolean) invoke(panel, "resetAvailable", new Class[]{}), "726: Reset is spent at 7.0");
            panel.handlePointer(resetBox.centerX(), resetBox.centerY(), false);
            check((int) get(panel, "focus") == -1, "726: a dimmed Reset takes no hover");
            panel.handlePointer(resetBox.centerX(), resetBox.centerY(), true);
            check(previews.get() == 2, "726: a dimmed Reset does nothing");
            save(context, panel, "popup726-reset-done");
            previews.set(0);
            saves.set(0);
            dones.set(0);
            reset(panel, 5f, false, WindowSceneControl.TIMING_EVERY_WINDOW);

            float ruleY = winTop + (PopupControlLayout.WINDOW_RULE_TOP
                    + PopupControlLayout.WINDOW_RULE_BOTTOM) / 2f * scale;
            float leftColumn = contentLeft + 100f * scale, rightColumn = contentRight - 100f * scale;
            // Lower choice of a menu sits just above its dropdown; the upper one above that.
            float lowerRowY = winTop + (PopupControlLayout.WINDOW_RULE_TOP - 16f - 26f) * scale;
            float upperRowY = lowerRowY - 58f * scale;
            panel.handlePointer(rightColumn, ruleY, true);
            check((int) get(panel, "distanceMenu") == 0, "Hidden timing dropdown opened");
            panel.handlePointer(leftColumn, ruleY, false);
            check((int) get(panel, "focus") == 6 && (int) get(panel, "distanceMenu") == 0,
                    "Rule dropdown hover opened or missed it");
            panel.handlePointer(leftColumn, ruleY, true);
            check((int) get(panel, "distanceMenu") == 6, "Rule dropdown did not open");
            save(context, panel, "speed699-rule-menu");
            // The rule menu has three rows; Use preferred distance is the lowest.
            panel.handlePointer(leftColumn, lowerRowY, true);
            check((boolean) get(panel, "draftRuleApply") && (int) get(panel, "distanceMenu") == 0,
                    "Use preferred distance not chosen");
            check(panel.hasUnappliedChanges(), "Rule change not treated as unsaved");
            check((boolean) invoke(panel, "timingDropdownShown", new Class[]{}),
                    "Timing dropdown missing once in use");

            // A click outside an open menu only closes it.
            panel.handlePointer(rightColumn, ruleY, true);
            check((int) get(panel, "distanceMenu") == 7, "Timing dropdown did not open");
            save(context, panel, "speed699-timing-menu");
            panel.handlePointer(contentLeft + 40f * scale,
                    pageTop + (PopupControlLayout.WINDOW_SELECTOR_TOP + 26f) * scale, true);
            check((int) get(panel, "distanceMenu") == 0
                    && (int) get(panel, "draftWindowLayout") == 0
                    && (int) get(panel, "draftRuleTiming") == 0, "Outside click acted under menu");
            panel.handlePointer(rightColumn, ruleY, true);
            panel.handlePointer(rightColumn, lowerRowY, true);
            check((int) get(panel, "draftRuleTiming") == WindowSceneControl.TIMING_FIRST_WINDOW,
                    "First-window timing not chosen");

            // In use, the slider previews; switching back to Disabled restores the opening value.
            float trackLeft = contentLeft + 14f * scale, trackRight = contentRight - 14f * scale;
            panel.handlePointer(trackLeft + .75f * (trackRight - trackLeft), sliderY, true);
            check(previews.get() == 1 && Math.abs(lastPreview[0] - 7.1f) < .051f,
                    "Slider did not preview while in use: " + lastPreview[0]);
            save(context, panel, "speed699-on");
            measureDivider(context, panel, scale);
            panel.handlePointer(leftColumn, ruleY, true);
            panel.handlePointer(leftColumn, upperRowY - 58f * scale, true);
            check(!(boolean) get(panel, "draftRuleApply"), "Disabled not chosen");
            check(previews.get() == 2 && Math.abs(lastPreview[0] - 5f) < .001f
                            && Math.abs((float) get(panel, "draftWindowDistance") - 5f) < .001f,
                    "Disabled kept the previewed distance");
            check(!panel.hasUnappliedChanges(), "Back to saved Disabled still dirty");

            // Done saves the whole rule; the slider value becomes the preferred distance.
            panel.handlePointer(leftColumn, ruleY, true);
            panel.handlePointer(leftColumn, lowerRowY, true);  // Use preferred distance is the lowest row
            panel.handlePointer(trackLeft + .52f * (trackRight - trackLeft), sliderY, true);
            panel.handlePointer(left + 400f * scale, footerY, true);
            check(saves.get() == 1 && savedApply[0]
                            && savedTiming[0] == WindowSceneControl.TIMING_FIRST_WINDOW
                            && Math.abs(savedDistance[0] - 5.3f) < .051f && dones.get() == 1,
                    "Done did not save the rule in use: " + savedDistance[0]);

            // Turning it off saves without a distance (NaN keeps the preferred one).
            reset(panel, 6f, true, WindowSceneControl.TIMING_FIRST_WINDOW);
            panel.handlePointer(leftColumn, ruleY, true);
            panel.handlePointer(leftColumn, upperRowY - 58f * scale, true);
            panel.handlePointer(left + 400f * scale, footerY, true);
            check(saves.get() == 2 && !savedApply[0] && Float.isNaN(savedDistance[0])
                            && savedTiming[0] == WindowSceneControl.TIMING_FIRST_WINDOW
                            && dones.get() == 2, "Done did not save the rule off");

            // D-pad: slider -> rule dropdown -> its menu, Up/Down then center chooses.
            reset(panel, 6f, true, WindowSceneControl.TIMING_EVERY_WINDOW);
            set(panel, "focus", 3);
            panel.navigate(RawPodInputController.MENU_DOWN);
            check((int) get(panel, "focus") == 8, "726: D-pad goes from the slider to Reset");
            panel.navigate(RawPodInputController.MENU_DOWN);
            check((int) get(panel, "focus") == 6, "D-pad skipped the rule dropdown");
            panel.navigate(RawPodInputController.MENU_RIGHT);
            check((int) get(panel, "focus") == 7, "D-pad right missed the timing dropdown");
            panel.select();
            check((int) get(panel, "distanceMenu") == 7
                    && (int) get(panel, "distanceMenuIndex") == 0, "D-pad did not open timing");
            panel.navigate(RawPodInputController.MENU_DOWN);
            panel.select();
            check((int) get(panel, "draftRuleTiming") == 1 && (int) get(panel, "distanceMenu") == 0,
                    "D-pad menu choice failed");
            panel.navigate(RawPodInputController.MENU_DOWN);
            check((int) get(panel, "focus") == 4, "D-pad did not reach Cancel");
            reset(panel, 6f, false, WindowSceneControl.TIMING_EVERY_WINDOW);
            set(panel, "focus", 2);
            panel.navigate(RawPodInputController.MENU_DOWN);
            check((int) get(panel, "focus") == 3, "726: with Disabled the slider is reachable too");
            panel.navigate(RawPodInputController.MENU_DOWN);
            check((int) get(panel, "focus") == 8, "726: then Reset");
            int before726 = previews.get();
            panel.select();
            check(previews.get() == before726 + 1 && Math.abs(lastPreview[0] - WindowSceneControl.DEFAULT_DISTANCE) < .001f
                    && (int) get(panel, "focus") == 3, "726: center on Reset previews 7.0 and returns to the slider");
            panel.navigate(RawPodInputController.MENU_DOWN);
            check((int) get(panel, "focus") == 6, "726: at 7.0 the D-pad skips the spent Reset");

            // Single-window: divider, title and one line; the footer follows the shorter card.
            reset(panel, Float.NaN, true, WindowSceneControl.TIMING_EVERY_WINDOW);
            float singleHeight = (float) invoke(panel, "pageCardHeight", new Class[]{});
            check(Math.abs(singleHeight - (PopupControlLayout.WINDOW_CARD_HEIGHT
                    - PopupControlLayout.WINDOW_DISTANCE_COLLAPSE - PopupControlLayout.WINDOW_SHIFT_BARE)) < .01f,
                    "Single-window height");
            panel.handlePointer(leftColumn, ruleY, true);
            check((int) get(panel, "distanceMenu") == 0, "Single-window opened a rule menu");
            save(context, panel, "speed699-single");

            // Toolkit link: title row, after the title and clear of the close X.
            reset(panel, 6f, true, WindowSceneControl.TIMING_EVERY_WINDOW);
            android.graphics.RectF group = (android.graphics.RectF) invoke(panel,
                    "toolkitLinkGroup", new Class[]{float.class, float.class, float.class,
                            float.class}, contentLeft, contentRight, cardTop, scale);
            float titleRight = contentLeft + (float) invoke(panel, "measureTextWidth",
                    new Class[]{String.class, float.class, boolean.class},
                    "Window & Display", 31f * scale, true);
            check(group.left - titleRight >= 24f * scale, "Link crowds the title");
            check(contentRight - 46f * scale - group.right >= 20f * scale, "Link crowds the X");
            float linkX = group.right - 30f * scale, linkY = group.centerY();
            panel.handlePointer(linkX, linkY, false);
            check((boolean) get(panel, "openToolkitFocused"), "Link hover missed");
            save(context, panel, "speed699-link-hover");
            panel.handlePointer(contentLeft + 100f * scale, linkY, true);
            check(!(boolean) get(panel, "openToolkitFocused") && opened.get() == 0,
                    "Title beside the link opened Toolkit");
            panel.handlePointer(linkX, linkY, true);
            check(opened.get() == 1, "Link click did not open Toolkit");

            // Hidden: the gap above Cancel/Done equals the Display tab's.
            float hiddenLast = (float) invoke(panel, "secretRowTop", new Class[]{int.class}, 1)
                    + PopupControlLayout.HIDDEN_TRACK_BOTTOM;
            float systemLast = PopupControlLayout.systemRowTop(2)
                    + PopupControlLayout.SYSTEM_TRACK_BOTTOM;
            // The Display tab's footer and status positions come from the (compact) layout, not 978's literals.
            check(PopupControlLayout.HIDDEN_FOOTER_TOP - hiddenLast
                            == PopupControlLayout.SYSTEM_FOOTER_TOP - systemLast,
                    "Hidden footer gap differs from Display");
            check(PopupControlLayout.HIDDEN_STATUS - hiddenLast
                            == PopupControlLayout.SYSTEM_STATUS - systemLast,
                    "Hidden status line placed differently from Display");
            set(panel, "page", 2);
            int before = cancels.get();
            panel.handlePointer(contentLeft + 220f * scale,
                    pageTop + (PopupControlLayout.HIDDEN_FOOTER_BOTTOM + 10f) * scale, true);
            check(cancels.get() == before, "Old Hidden Cancel spot still closes");
            panel.handlePointer(contentLeft + 220f * scale,
                    pageTop + (PopupControlLayout.HIDDEN_FOOTER_TOP + 34f) * scale, true);
            check(cancels.get() == before + 1, "Hidden Cancel moved without its target");

            // Apps link at the left of every footer: hover lights it, click opens the drawer.
            float hiddenFooterY = pageTop + (PopupControlLayout.HIDDEN_FOOTER_TOP + 34f) * scale;
            // The single-window check above taps where the shorter card's footer now sits.
            drawers.set(0);
            set(panel, "visible", true);
            set(panel, "page", 2);
            panel.handlePointer(contentLeft + 40f * scale, hiddenFooterY, false);
            check((boolean) get(panel, "appsFocused") && drawers.get() == 0
                    && (int) get(panel, "focus") == -1, "Apps hover missed or opened: apps="
                    + get(panel, "appsFocused") + " focus=" + get(panel, "focus") + " drawers="
                    + drawers.get() + " discard=" + get(panel, "discardConfirmation") + " menu="
                    + get(panel, "distanceMenu") + " picker=" + get(panel, "targetPickerOpen")
                    + " visible=" + get(panel, "visible") + " applying=" + get(panel, "applying"));
            save(context, panel, "drawer705-apps-hover");
            panel.handlePointer(contentLeft + 220f * scale, hiddenFooterY, false);
            check(!(boolean) get(panel, "appsFocused") && (int) get(panel, "focus") == 3,
                    "Apps highlight stuck on Cancel hover");
            save(context, panel, "drawer705-apps-rest");
            panel.handlePointer(contentLeft + 40f * scale, hiddenFooterY, true);
            check(drawers.get() == 1 && cancels.get() == before + 1,
                    "Apps click did not open the drawer (or also cancelled)");
            float systemFooterY = pageTop + (PopupControlLayout.SYSTEM_FOOTER_TOP + 28f) * scale;
            set(panel, "page", 1);
            panel.handlePointer(contentLeft + 40f * scale, systemFooterY, true);
            check(drawers.get() == 2, "Display tab Apps link missed");
            reset(panel, 6f, true, WindowSceneControl.TIMING_EVERY_WINDOW);
            float windowFooterY = winTop + (PopupControlLayout.WINDOW_FOOTER_TOP + 34f) * scale;
            panel.handlePointer(contentLeft + 40f * scale, windowFooterY, true);
            check(drawers.get() == 3, "Window tab Apps link missed");
            // D-pad: Apps <- Cancel <- Done; Down from Apps continues from Cancel.
            set(panel, "pointerActive", false);
            set(panel, "appsFocused", false);
            set(panel, "focus", 4);
            panel.navigate(RawPodInputController.MENU_LEFT);
            check((boolean) get(panel, "appsFocused") && (int) get(panel, "focus") == -1,
                    "D-pad left from Cancel missed Apps");
            save(context, panel, "drawer705-apps-dpad");
            panel.navigate(RawPodInputController.MENU_LEFT);
            check((boolean) get(panel, "appsFocused"), "D-pad left past Apps moved focus");
            panel.navigate(RawPodInputController.MENU_RIGHT);
            check(!(boolean) get(panel, "appsFocused") && (int) get(panel, "focus") == 4,
                    "D-pad right from Apps missed Cancel");
            panel.navigate(RawPodInputController.MENU_RIGHT);
            check((int) get(panel, "focus") == 5, "D-pad right from Cancel missed Done");
            panel.navigate(RawPodInputController.MENU_RIGHT);
            check((int) get(panel, "focus") == 5, "D-pad right past Done moved focus");
            panel.navigate(RawPodInputController.MENU_LEFT);
            panel.navigate(RawPodInputController.MENU_LEFT);
            panel.navigate(RawPodInputController.MENU_DOWN);
            check(!(boolean) get(panel, "appsFocused") && (int) get(panel, "focus") == 5,
                    "D-pad down from Apps did not continue from Cancel");
            panel.navigate(RawPodInputController.MENU_LEFT);
            panel.navigate(RawPodInputController.MENU_LEFT);
            panel.select();
            check(drawers.get() == 4, "D-pad select on Apps did not open the drawer");
            // Unapplied changes: the discard prompt comes first; Discard then opens the drawer.
            reset(panel, 6f, true, WindowSceneControl.TIMING_EVERY_WINDOW);
            set(panel, "draftRuleApply", false);
            panel.handlePointer(contentLeft + 40f * scale, windowFooterY, true);
            check((boolean) get(panel, "discardConfirmation") && drawers.get() == 4,
                    "Apps skipped the discard prompt");
            invoke(panel, "finishOutsideDismiss", new Class[]{boolean.class}, false);
            check(!(boolean) get(panel, "discardConfirmation") && drawers.get() == 4,
                    "Keep editing opened the drawer");
            panel.handlePointer(contentLeft + 40f * scale, windowFooterY, true);
            invoke(panel, "finishOutsideDismiss", new Class[]{boolean.class}, true);
            check(drawers.get() == 5, "Discard did not open the drawer");
            // The input line says what the popup switched to, then gives the status back.
            reset(panel, 7f, false, WindowSceneControl.TIMING_EVERY_WINDOW);
            panel.showInputNotice(DisplayModePanel.AIR_MOUSE_NOTICE);
            check(DisplayModePanel.AIR_MOUSE_NOTICE.equals(get(panel, "statusMessage"))
                    && DisplayModePanel.AIR_MOUSE_NOTICE.equals(panel.inputNoticeForTest()),
                    "743: the status row says Switched to Native Air Mouse");
            save(context, panel, "popup743-airmouse");
            ((Runnable) get(panel, "clearInputNotice")).run();
            check(panel.inputNoticeForTest() == null
                    && !DisplayModePanel.AIR_MOUSE_NOTICE.equals(get(panel, "statusMessage")),
                    "743: after its few seconds the line gives the status row back");
            panel.setDpadNavigationEnabled(true);
            check(DisplayModePanel.DPAD_NOTICE.equals(get(panel, "statusMessage")),
                    "743: turning the D-pad on in the popup says Switched to D-pad");
            save(context, panel, "popup743-dpad");
            panel.setDpadNavigationEnabled(false);
            check(DisplayModePanel.AIR_MOUSE_NOTICE.equals(get(panel, "statusMessage")),
                    "743: turning it off says Switched to Native Air Mouse");
            check(DisplayModePanel.INPUT_NOTICE_MS == 5000L, "743: the line stays 5 seconds");
            panel.showInputNotice(null);
            check(panel.inputNoticeForTest() == null, "743: no line when the input did not change");
            set(panel, "page", 2);
            set(panel, "visible", true);
            save(context, panel, "speed699-hidden");
            set(panel, "page", 1);
            save(context, panel, "speed699-display");
            closeAllChecks(context, panel, closes, scale, left, cardTop);
        } finally {
            panel.destroy();
        }
    }

    /**
     * The target window list shows each app's icon left of its name, and a "Close all app windows" button
     * under the list (Toolkit's own window stays open). The D-pad reaches it after the last row (its double-tap is the
     * confirmation); a pointer click arms it and a second click closes.
     */
    @SuppressWarnings("unchecked")
    private static void closeAllChecks(Context context, DisplayModePanel panel, AtomicInteger closes, float scale,
            float left, float cardTop) throws Exception {
        reset(panel, 5f, false, WindowSceneControl.TIMING_EVERY_WINDOW);
        List<DisplayModePanel.WindowTarget> windows = (List<DisplayModePanel.WindowTarget>) get(panel, "windows");
        windows.clear();
        windows.add(new DisplayModePanel.WindowTarget(25, 201, "com.android.settings", "com.android.settings/.Settings",
                "Settings", 1080, 810, true, false));
        windows.add(new DisplayModePanel.WindowTarget(26, 202, BuildConfig.APPLICATION_ID,
                BuildConfig.APPLICATION_ID + "/.MainActivity", "INAIR OS Toolkit", 1080, 810, true, false));
        for (int i = 0; i < 4; i++) {
            windows.add(new DisplayModePanel.WindowTarget(30 + i, 210 + i, "synthetic.app" + i,
                    "synthetic.app" + i + "/.Main", "Example app " + (i + 1), 1080, 810, true, false));
        }
        set(panel, "selectedWindowIndex", 0);
        set(panel, "targetPickerOpen", true);
        set(panel, "dpadNavigationEnabled", true);
        set(panel, "pointerActive", false);
        set(panel, "pickerIndex", 0);
        int closable = ((List<?>) invoke(panel, "closableWindows", new Class[]{})).size();
        check(closable == 5, "865: every listed window except Toolkit's can be closed: " + closable);
        check((boolean) invoke(panel, "closeAllShown", new Class[]{})
                && (int) invoke(panel, "pickerVisibleCount", new Class[]{}) == 6,
                "865: Close all shows; all six windows (INAIR's most) still show above it");
        android.graphics.RectF shade = (android.graphics.RectF) invoke(panel, "targetPickerShade",
                new Class[]{float.class, float.class, float.class, float.class}, left, 760f * scale, cardTop, scale);
        android.graphics.RectF button = (android.graphics.RectF) invoke(panel, "targetPickerCloseAll",
                new Class[]{android.graphics.RectF.class, float.class}, shade, scale);
        for (boolean dpad : new boolean[]{false, true}) {
            set(panel, "dpadNavigationEnabled", dpad);
            android.graphics.RectF firstRow = (android.graphics.RectF) invoke(panel, "targetPickerRow",
                    new Class[]{android.graphics.RectF.class, int.class, float.class}, shade, 0, scale);
            android.graphics.RectF lastRow = (android.graphics.RectF) invoke(panel, "targetPickerRow",
                    new Class[]{android.graphics.RectF.class, int.class, float.class}, shade, 5, scale);
            android.graphics.RectF rowClose = (android.graphics.RectF) invoke(panel, "targetPickerClose",
                    new Class[]{android.graphics.RectF.class, float.class}, lastRow, scale);
            check(firstRow.top - shade.top >= (dpad ? 112f : 90f) * scale
                    && button.top >= lastRow.bottom + 16f * scale && button.bottom <= shade.bottom - 16f * scale
                    && button.left >= shade.left && button.right <= shade.right
                    && button.height() >= 48f * scale && rowClose.height() >= 38f * scale - .5f
                    // The compact layout's list rows (52); each row's Close keeps 865's 38 minimum (above).
                    && lastRow.height() >= PopupControlLayout.PICKER_ROW_COMPACT * scale - .5f,
                    "865: six rows, their Close buttons and Close all fit the list card (dpad=" + dpad + ")");
        }
        set(panel, "dpadNavigationEnabled", true);
        save(context, panel, "popup865-picker-icons");

        // D-pad: down from the last row reaches Close all; down again wraps to the first row; up from the first row too.
        set(panel, "pickerIndex", windows.size() - 1);
        panel.navigate(RawPodInputController.MENU_DOWN);
        check((boolean) get(panel, "closeAllFocused"), "865: down from the last row focuses Close all");
        save(context, panel, "popup865-closeall-dpad");
        panel.navigate(RawPodInputController.MENU_RIGHT);
        // Apply sits right of Close all; Only while a shape waits, so with none picked right stays put.
        check((boolean) get(panel, "closeAllFocused") && !(boolean) get(panel, "applyShapesFocused")
                && !(boolean) get(panel, "pickerCloseFocused"), "984: right from Close all goes nowhere while no shape waits");
        panel.navigate(RawPodInputController.MENU_DOWN);
        check(!(boolean) get(panel, "closeAllFocused") && (int) get(panel, "pickerIndex") == 0,
                "865: down from Close all goes back to the first row");
        panel.navigate(RawPodInputController.MENU_UP);
        check((boolean) get(panel, "closeAllFocused"), "865: up from the first row reaches Close all");
        panel.navigate(RawPodInputController.MENU_UP);
        check(!(boolean) get(panel, "closeAllFocused") && (int) get(panel, "pickerIndex") == windows.size() - 1,
                "865: up from Close all goes to the last row");

        // Pointer: hover, a click arms it (nothing closes), a second click closes the five windows, not Toolkit's.
        set(panel, "dpadNavigationEnabled", false);
        set(panel, "pointerActive", true);
        set(panel, "closeAllFocused", false);
        panel.handlePointer(button.centerX(), button.centerY(), false);
        check((boolean) get(panel, "pointerHoverCloseAll") && (int) get(panel, "pointerHoverPickerIndex") == -1,
                "865: hovering Close all highlights it");
        save(context, panel, "popup865-closeall-hover");
        panel.handlePointer(button.centerX(), button.centerY(), true);
        check((boolean) get(panel, "closeAllArmed") && !(boolean) get(panel, "closingAll") && closes.get() == 0,
                "865: the first click only arms Close all");
        save(context, panel, "popup865-closeall-armed");
        panel.handlePointer(button.centerX(), button.centerY(), true);
        check((boolean) get(panel, "closingAll") && (boolean) get(panel, "closingWindow")
                && !(boolean) get(panel, "closeAllArmed"), "865: the second click starts closing");
        save(context, panel, "popup865-closeall-closing");
        // The closes run off the main thread; finish them here as the background task would.
        List<DisplayModePanel.WindowTarget> closed = new java.util.ArrayList<>();
        for (DisplayModePanel.WindowTarget target : windows) {
            if (!BuildConfig.APPLICATION_ID.equals(target.packageName)) closed.add(target);
        }
        invoke(panel, "finishCloseAll", new Class[]{List.class, int.class, int.class}, closed, 0,
                (int) get(panel, "pollGeneration"));
        check(windows.size() == 1 && BuildConfig.APPLICATION_ID.equals(windows.get(0).packageName)
                && !(boolean) get(panel, "closingAll") && !(boolean) invoke(panel, "closeAllShown", new Class[]{}),
                "865: only Toolkit's window is left and Close all hides: " + windows.size());
        save(context, panel, "popup865-closeall-done");
        set(panel, "targetPickerOpen", false);
        windows.clear();
    }

    private static void reset(DisplayModePanel panel, float distance, boolean apply, int timing)
            throws Exception {
        DisplayModePanel.ModeState state =
                new DisplayModePanel.ModeState(0, false, false, "1920x1080x60", true);
        set(panel, "actual", state);
        set(panel, "draft", state.copy());
        set(panel, "visible", true);
        set(panel, "applying", false);
        set(panel, "discardConfirmation", false);
        set(panel, "targetPickerOpen", false);
        set(panel, "page", 0);
        set(panel, "panelWidth", (int) W);
        set(panel, "panelHeight", (int) H);
        set(panel, "actualWindowLayout", 0);
        set(panel, "draftWindowLayout", 0);
        set(panel, "openingWindowDistance", distance);
        set(panel, "draftWindowDistance", distance);
        set(panel, "distancePreviewed", false);
        set(panel, "ruleKnown", true);
        set(panel, "openingRuleApply", apply);
        set(panel, "draftRuleApply", apply);
        try { set(panel, "temporaryDistance", false); }
        catch (NoSuchFieldException olderApp) { /* Prior-build control. */ }
        set(panel, "openingRuleTiming", timing);
        set(panel, "draftRuleTiming", timing);
        set(panel, "distanceMenu", 0);
        set(panel, "focus", -1);
        set(panel, "statusMessage", "Focused window selected");
    }

    private static Bitmap draw(DisplayModePanel panel) throws Exception {
        return (Bitmap) invoke(panel, "drawPanel", new Class[]{int.class, int.class}, (int) W,
                (int) H);
    }

    private static void save(Context context, DisplayModePanel panel, String name)
            throws Exception {
        Bitmap image = draw(panel);
        try (var out = new java.io.FileOutputStream(new java.io.File(context.getCacheDir(),
                name + ".png"))) {
            check(image.getHeight() <= H, "Popup taller than the display: " + name);
            check(image.compress(Bitmap.CompressFormat.PNG, 100, out), "Capture " + name);
        } finally {
            image.recycle();
        }
    }

    /** The divider sits midway between the Target window bar's bottom (no window: no words line) and the title's letters. */
    private static void measureDivider(Context context, DisplayModePanel panel, float scale)
            throws Exception {
        Bitmap image = draw(panel);
        try {
            float origin = 2f * scale; // drawPanel's padding
            int expected = Math.round(origin + (PopupControlLayout.WINDOW_DIVIDER - PopupControlLayout.WINDOW_SHIFT_BARE) * scale);
            // Rows are averaged across a strip, so the panel's fine frosted grain never reads as an edge.
            int lineX0 = Math.round(origin + (32f + 260f) * scale), lineX1 = Math.round(origin + (32f + 340f) * scale);
            // Card background well clear of the line, the buttons and the title.
            int background = rowAverage(image, Math.round(expected + 6f * scale), lineX0, lineX1);
            // The line includes its anti-aliased edge rows: anything visibly off background.
            int divider = -1;
            for (int y = expected - 6; y <= expected + 6; y++) {
                if (difference(rowAverage(image, y, lineX0, lineX1), background) > 8) {
                    divider = y;
                    break;
                }
            }
            check(divider > 0, "Divider not found");
            int lineBottom = divider;
            while (lineBottom + 1 < image.getHeight()
                    && difference(rowAverage(image, lineBottom + 1, lineX0, lineX1), background) > 8)
                lineBottom++;
            int segmentX0 = Math.round(origin + (32f + 20f) * scale), segmentX1 = Math.round(origin + (32f + 100f) * scale);
            int segmentBottom = -1;
            for (int y = divider - 1; y > divider - 60 * scale; y--) {
                if (difference(rowAverage(image, y, segmentX0, segmentX1), background) > 24) {
                    segmentBottom = y;
                    break;
                }
            }
            int centerX = image.getWidth() / 2;
            int titleTop = -1;
            for (int y = lineBottom + 1; y < lineBottom + 60 * scale && titleTop < 0; y++) {
                for (int x = centerX - Math.round(90 * scale); x < centerX + 90 * scale; x++) {
                    if (Color.red(image.getPixel(x, y)) > 120) { titleTop = y; break; }
                }
            }
            check(segmentBottom > 0 && titleTop > 0, "Divider neighbours not found");
            float above = (divider - segmentBottom - 1) / scale;
            float below = (titleTop - lineBottom - 1) / scale;
            Log.i(TAG, "Divider gaps above=" + above + " below=" + below + " units");
            check(Math.abs(above - below) <= 2f, "Divider not centered: above=" + above
                    + " below=" + below);
        } finally {
            image.recycle();
        }
    }

    /** One row's colour averaged from x0 to x1. */
    private static int rowAverage(Bitmap image, int y, int x0, int x1) {
        int r = 0, g = 0, b = 0, n = 0;
        for (int x = x0; x <= x1; x++) {
            int c = image.getPixel(x, y);
            r += Color.red(c);
            g += Color.green(c);
            b += Color.blue(c);
            n++;
        }
        return Color.rgb(r / n, g / n, b / n);
    }

    private static int difference(int a, int b) {
        return Math.abs(Color.red(a) - Color.red(b)) + Math.abs(Color.green(a) - Color.green(b))
                + Math.abs(Color.blue(a) - Color.blue(b));
    }
}
