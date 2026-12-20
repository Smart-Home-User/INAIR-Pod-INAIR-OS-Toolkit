package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicReference;

/** Real ordinary Activity interactions with synthetic settings on an owned emulator. */
public final class GuideStructureInstrumentation extends Instrumentation {
    private Activity activity, mappings;
    private int checks;
    private Boolean originalTouchMode;
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            check("1".equals(Class.forName("android.os.SystemProperties").getMethod("get", String.class)
                    .invoke(null, "ro.kernel.qemu")) && Build.MODEL.contains("sdk") && Build.VERSION.SDK_INT == 35,
                    "Owned API35 emulator only");
            check(!ControlOverlayService.isRunning() && !rikka.shizuku.Shizuku.pingBinder(), "No real protected controls");
            AppPreferences.setExternalHomeAction(getTargetContext(), AppPreferences.HomeAction.NONE);
            AppPreferences.setStandaloneHomeAction(getTargetContext(), AppPreferences.HomeAction.PREFERRED_WIDGET);
            AppPreferences.setCenterHomeAction(getTargetContext(), true, AppPreferences.ShortcutAction.NONE);
            AppPreferences.setCenterVolumeAction(getTargetContext(), true, AppPreferences.ShortcutAction.NATIVE_DEFAULT);
            StandbyShortcutSettings.save(getTargetContext(), false);
            WidgetScreenshotSettings.save(getTargetContext(), false);
            activity = startActivitySync(new Intent(getTargetContext(), GuideActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();
            originalTouchMode = activity.getWindow().getDecorView().isInTouchMode();
            setInTouchMode(false);
            Object guide = field(activity, "guide");
            main(() -> stripChevrons((View) guide));
            // Restore the Activity's own layout after the measured test sizes.
            main(() -> ((View) guide).requestLayout());
            waitForIdleSync();
            main(() -> {
                // The real attached Activity shows its chevrons without a manual update call.
                android.widget.HorizontalScrollView strip = (android.widget.HorizontalScrollView) field(guide, "navStrip");
                View end = (View) field(guide, "endEdge"), start = (View) field(guide, "startEdge");
                if (((View) field(guide, "navRow")).getParent() == strip)
                    check((end.getVisibility() == View.VISIBLE) == strip.canScrollHorizontally(1)
                            && (start.getVisibility() == View.VISIBLE) == strip.canScrollHorizontally(-1)
                            && end.getWidth() > 0 == (end.getVisibility() == View.VISIBLE),
                            "Live strip chevrons match the real scroll position");
            });
            main(() -> {
                select(guide, 2);
                check(count(content(guide), "Pointer controls") == 1 && count(content(guide), "Navigation") == 1
                        && count(content(guide), "Cursor shortcuts") == 1, "Native controls grouped by purpose");
                for(String nativeCopy:new String[]{"Press and hold the touchscreen.","top title bar", "left to right",
                        "Swipe up or down", "Shake the Pod", "bottom of the touchscreen", "hold to recenter the cursor",
                        "Press Home three times quickly.", "No air mouse"})
                    check(count(content(guide), nativeCopy) > 0, "Native gesture documented: " + nativeCopy);
                select(guide, 1);
            });
            // Let the newly selected ScrollView content attach/layout before native focus.
            waitForIdleSync();
            main(() -> {
                check(count(content(guide), "Current setup: Pod touchscreen only") == 1, "Real active context is explicit");
                check(count(content(guide), "Preferred Widget") > 0, "Current saved Home action rendered");
                check(exact(content(guide), "Off") == 2, "Both disabled optional shortcut settings rendered");
                check(!(Boolean)field(field(activity, "guideDisplays"), "connected"), "Owned fixture is actually Pod-only profile");
                var preferences = getTargetContext().getSharedPreferences("inair_os_toolkit", 0);
                var shortcutPreferences = getTargetContext().getSharedPreferences("toolkit_shortcut", 0);
                var before = preferences.getAll();
                var beforeShortcuts = shortcutPreferences.getAll();
                Button preview = button(guide, "guide-preview-setup");
                check(preview.getHeight() >= PodUi.dp(activity, 48), "Preview has a full control target");
                check(preview.requestFocus() && preview.hasFocus(), "Preview supports native keyboard focus");
                check(preview.getBackground().isStateful(), "Preview retains hover/press/focus states");
                check(preview.performClick(), "Preview control responds");
                check(button(guide, "guide-preview-setup").hasFocus(), "Replacing preview content retains keyboard focus on its control");
                check(count(content(guide), "Previewing External display / Miracast") == 1
                        && count(content(guide), "(not active)") == 1,
                        "Inactive profile cannot look active");
                check(count(content(guide), "Viewing only. Your assignments are unchanged.") == 1, "Read-only preview is disclosed");
                if (GuideAssignments.read(getTargetContext(), true).context.contains("window mode unavailable"))
                    check(count(content(guide), "Check Button & touch remapping") > 0,
                            "Unavailable preview mode does not invent an active assignment");
                else
                    check(count(content(guide), "Block native long-press action") > 0
                            && count(content(guide), "No edge-hold shortcut") > 0
                            && count(content(guide), "INAIR default") > 0,
                            "Distinct default and None labels rendered from the preview's own data");
                check(before.equals(preferences.getAll()) && beforeShortcuts.equals(shortcutPreferences.getAll()), "Preview changes no saved setting");
                check(button(guide, "guide-preview-setup").performClick(), "Back to current setup responds");
                check(count(content(guide), "Current setup: Pod touchscreen only") == 1 && field(guide, "previewExternal") == null, "Preview returns to actual context");
                button(guide, "guide-preview-setup").performClick();
                select(guide, 6);
                check(field(guide, "previewExternal") == null, "Changing sections clears view-only preview");
                select(guide, 1);
                Button edit = button(guide, "guide-edit-mappings");
                check(edit.isFocusable() && edit.isClickable() && edit.getHeight() >= PodUi.dp(activity, 48), "Edit is a real accessible control");
            });
            ActivityMonitor monitor = addMonitor(ButtonRemappingActivity.class.getName(), null, false);
            try {
                main(() -> check(button(guide, "guide-edit-mappings").performClick(), "Edit control dispatches"));
                mappings = waitForMonitorWithTimeout(monitor, 8_000L);
                check(mappings != null, "Edit opens actual Button remapping Activity");
                waitForIdleSync();
                main(() -> check(!(Boolean)field(field(activity, "guideDisplays"), "started"), "Guide display listener stops while hidden behind remapping"));
                AppPreferences.setStandaloneHomeAction(getTargetContext(), AppPreferences.HomeAction.WINDOW_CONTROLS);
                StandbyShortcutSettings.save(getTargetContext(), true);
                WidgetScreenshotSettings.save(getTargetContext(), true);
                main(() -> mappings.finish());
                waitForIdleSync();
                await(() -> count(content(guide), "Current setup: Pod touchscreen only") == 1
                        && count(content(guide), "Window / Display Controls") > 0 && exact(content(guide), "Enabled") == 2,
                        "Returning to the guide refreshes actual assignments and shortcut flags");
                main(() -> {
                    check((Integer)field(guide, "page") == 1, "Returning retains Button shortcuts section");
                    check((Boolean)field(field(activity, "guideDisplays"), "started"), "Visible guide restores one display listener");
                    var listener = (ExternalDisplayMonitor.Listener)field(field(activity, "guideDisplays"), "listener");
                    AppPreferences.setStandaloneHomeAction(getTargetContext(), AppPreferences.HomeAction.NONE);
                    listener.onExternalDisplayChanged(true); // Notification is not trusted as the actual display context.
                    check(count(content(guide), "Current setup: Pod touchscreen only") == 1
                            && count(content(guide), "Block native long-press action") > 0, "Context event refreshes from real detector, not stale callback input");
                });
            } finally { removeMonitor(monitor); }
            check(!ControlOverlayService.isRunning() && !PrivilegeBridge.get(getTargetContext()).isConnected(), "All guide controls preserve backend/service state");
            main(() -> {
                activity.finish();
            });
            waitForIdleSync();
            await(() -> !(Boolean)field(field(activity, "guideDisplays"), "started"), "Finished guide releases its display listener");
            deepLinkAndBack();
            result.putString("result", "PASS: " + checks + " actual profile preview/read-only defaults, Edit navigation, resume/context refresh and listener lifecycle checks; owned emulator only");
            finish(-1, result);
        } catch (Throwable error) {
            result.putString("result", "FAIL: " + android.util.Log.getStackTraceString(error)); finish(0, result);
        } finally {
            if (originalTouchMode != null) setInTouchMode(originalTouchMode);
            try { main(() -> { if (mappings != null) mappings.finish(); if (activity != null) activity.finish(); }); }
            catch (Exception ignored) { }
        }
    }
    /** Main-page Guides link: opens at the current mode's section; Back returns to the opener. */
    private void deepLinkAndBack() throws Exception {
        check(GuideActivity.sectionFor("NATIVE") == 2 && GuideActivity.sectionFor("TRACKPAD") == 3
                && GuideActivity.sectionFor("SCROLL") == 4 && GuideActivity.sectionFor("SWIPE") == 5
                && GuideActivity.sectionFor("DPAD") == 6 && GuideActivity.sectionFor("MEDIA") == 7
                && GuideActivity.sectionFor("VOLUME") == 8 && GuideActivity.sectionFor("READER") == 9
                && GuideActivity.sectionFor(null) == 0
                && GuideActivity.sectionFor("UNKNOWN") == 0, "Mode names map to their guide sections");
        Activity opener = startActivitySync(new Intent(getTargetContext(), SettingsHubActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitForIdleSync();
        ActivityMonitor guides = addMonitor(GuideActivity.class.getName(), null, false);
        // Guides' parent is the Custom gestures page (GestureModesActivity).
        ActivityMonitor parent = addMonitor(GestureModesActivity.class.getName(), null, true);
        AtomicReference<Activity> opened = new AtomicReference<>();
        try {
            main(() -> opener.startActivity(GuideActivity.intentFor(opener, "SCROLL")));
            opened.set(waitForMonitorWithTimeout(guides, 5_000L));
            check(opened.get() != null, "Guides link opens Gesture guides");
            waitForIdleSync();
            Activity guide = opened.get();
            main(() -> {
                check((Integer)field(field(guide, "guide"), "page") == 4, "Guide opens at the Scroll section");
                check(!guide.isTaskRoot(), "Guide shares the opener's task");
            });
            sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            await(() -> guide.isFinishing() || guide.isDestroyed(), "Back closes the guide");
            waitForIdleSync();
            check(parent.getHits() == 0 && !opener.isFinishing(), "Back returns to the opener, not Custom gestures");
        } finally {
            removeMonitor(guides); removeMonitor(parent);
            try { main(() -> { if (opened.get() != null) opened.get().finish(); opener.finish(); }); }
            catch (Exception ignored) { }
        }
    }
    private View content(Object guide) throws Exception { return (View)field(guide, "lineHolder"); }
    private Button button(Object guide, String tag) { return ((View)guide).findViewWithTag(tag); }
    private void select(Object guide, int page) throws Exception {
        Method method = guide.getClass().getDeclaredMethod("moveSelection", int.class); method.setAccessible(true);
        method.invoke(guide, page - (Integer)field(guide, "page"));
        View root = (View)guide;
        int width = root.getWidth(), height = root.getHeight();
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
    }
    private int exact(View view, String text) {
        int result = view instanceof TextView label && text.contentEquals(label.getText()) ? 1 : 0;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) result += exact(group.getChildAt(i), text);
        return result;
    }
    private int count(View view, String text) {
        int result = view instanceof TextView label && label.getText().toString().contains(text) ? 1 : 0;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) result += count(group.getChildAt(i), text);
        return result;
    }
    private Object field(Object owner, String name) throws Exception {
        Field field = owner.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(owner);
    }
    /**
     * The narrow tab strip shows an edge fade and chevron only where more tabs exist,
     * and each chevron page brings the tab cut off at that edge fully into view.
     */
    private void stripChevrons(View guide) throws Exception {
        android.widget.HorizontalScrollView strip = (android.widget.HorizontalScrollView) field(guide, "navStrip");
        View start = (View) field(guide, "startEdge"), end = (View) field(guide, "endEdge");
        Button[] tabs = (Button[]) field(guide, "navButtons");
        Method update = guide.getClass().getDeclaredMethod("updateStripEdges"); update.setAccessible(true);
        Method page = guide.getClass().getDeclaredMethod("stripPageTarget", boolean.class); page.setAccessible(true);
        int edge = PodUi.dp(activity, 56);
        check(end.getContentDescription() != null && start.getContentDescription() != null && end.isClickable(),
                "Chevrons are named, clickable controls");
        for (int[] size : new int[][]{{360, 720}, {400, 760}, {520, 900}}) {
            int w = PodUi.dp(activity, size[0]), h = PodUi.dp(activity, size[1]);
            String tag = " at " + size[0] + "x" + size[1];
            guide.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            guide.layout(0, 0, w, h);
            strip.scrollTo(0, 0); update.invoke(guide);
            // Coming from the wide sidebar the chevron was GONE during that layout; showing it asks
            // for another pass, as on a real frame (the run in landscape/widescreen needs it).
            guide.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            guide.layout(0, 0, w, h);
            check(start.getVisibility() == View.GONE && end.getVisibility() == View.VISIBLE, "Only the right chevron shows at the start" + tag);
            check(end.getWidth() == edge && end.getHeight() == strip.getHeight(), "Chevron edge spans the strip height" + tag
                    + " (edge " + end.getWidth() + "x" + end.getHeight() + ", strip " + strip.getHeight() + ", want width " + edge + ")");
            int taps = 0;
            while (strip.canScrollHorizontally(1)) {
                int x = strip.getScrollX(), width = strip.getWidth();
                Button cut = null;
                for (Button tab : tabs) if (tab.getRight() > x + width - edge) { cut = tab; break; }
                int target = (Integer) page.invoke(guide, true);
                check(target > x, "Forward chevron moves the strip" + tag);
                strip.scrollTo(target, 0); update.invoke(guide);
                int now = strip.getScrollX();
                check(cut != null && cut.getLeft() >= now && cut.getRight() <= now + width,
                        "Tab cut off at the right becomes fully visible" + tag);
                check(start.getVisibility() == View.VISIBLE, "Left chevron appears once scrolled" + tag);
                check(++taps <= 5, "A few taps reach the last section" + tag);
            }
            check(end.getVisibility() == View.GONE && start.getVisibility() == View.VISIBLE, "Only the left chevron shows at the end" + tag);
            Button last = tabs[tabs.length - 1];
            check(last.getRight() <= strip.getScrollX() + strip.getWidth(), "Last section is fully visible at the end" + tag);
            taps = 0;
            while (strip.canScrollHorizontally(-1)) {
                int x = strip.getScrollX(), width = strip.getWidth();
                Button cut = null;
                for (int i = tabs.length - 1; i >= 0; i--) if (tabs[i].getLeft() < x + edge) { cut = tabs[i]; break; }
                int target = (Integer) page.invoke(guide, false);
                check(target < x, "Back chevron moves the strip" + tag);
                strip.scrollTo(target, 0); update.invoke(guide);
                int now = strip.getScrollX();
                check(cut != null && cut.getLeft() >= now && cut.getRight() <= now + width,
                        "Tab cut off at the left becomes fully visible" + tag);
                check(++taps <= 5, "A few taps return to the first section" + tag);
            }
            check(start.getVisibility() == View.GONE && end.getVisibility() == View.VISIBLE, "Back at the start, only the right chevron shows" + tag);
            check(end.performClick(), "Right chevron responds to a tap" + tag);
        }
        // Wide windows use the sidebar: no strip chevrons.
        int w = PodUi.dp(activity, 960), h = PodUi.dp(activity, 600);
        guide.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        guide.layout(0, 0, w, h); update.invoke(guide);
        check(start.getVisibility() == View.GONE && end.getVisibility() == View.GONE, "Sidebar layout shows no strip chevrons");
    }

    private interface Work { void run() throws Exception; }
    private interface Condition { boolean read() throws Exception; }
    private void main(Work work) throws Exception {
        AtomicReference<Throwable> error = new AtomicReference<>();
        runOnMainSync(() -> { try { work.run(); } catch (Throwable failure) { error.set(failure); } });
        if (error.get() != null) throw new AssertionError(error.get());
    }
    private void await(Condition condition, String message) throws Exception {
        long end = SystemClock.uptimeMillis() + 4_000L;
        while (SystemClock.uptimeMillis() < end) {
            AtomicReference<Boolean> passed = new AtomicReference<>(false); main(() -> passed.set(condition.read()));
            if (passed.get()) { check(true, message); return; } SystemClock.sleep(40L);
        }
        check(false, message);
    }
    private void check(boolean value, String message) { checks++; if (!value) throw new AssertionError(message); }
}
