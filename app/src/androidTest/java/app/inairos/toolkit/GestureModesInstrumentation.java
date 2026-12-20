package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Emulator-only checks for the Gesture modes page, the Customize link and the Trackpad settings
 * popup. Saves review renders (gesturemodes-*.png) in the app cache.
 */
public final class GestureModesInstrumentation extends Instrumentation {
    private int checks;
    private AlertDialog dialog;
    private boolean overviewOnly;

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        overviewOnly=arguments!=null&&"guideOverview891".equals(arguments.getString("fixture"));
        start();
    }

    @Override public void onStart() {
        Bundle out = new Bundle();
        Activity modes = null, gestures = null;
        Context context = getTargetContext();
        try {
            if (!(Build.MODEL.contains("sdk") || Build.FINGERPRINT.contains("generic")))
                throw new AssertionError("Isolated emulator required");
            if (overviewOnly) {
                check("1".equals(Class.forName("android.os.SystemProperties").getMethod("get",String.class)
                        .invoke(null,"ro.kernel.qemu")),"Owned emulator required for testing guide navigation");
                guideOverview(context);
                out.putString("result","PASS: Guides opens Overview from an active mode and targeted links still choose their section");
                finish(-1,out);
                return;
            }
            clear(context);
            storageChecks(context);
            backupChecks();
            clear(context);
            modes = startActivitySync(new Intent(context, GestureModesActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();
            Activity page = modes;
            main(() -> pageChecks(page));
            waitForIdleSync();
            main(() -> dialog = TrackpadSettingsPanel.show(page));
            waitForIdleSync();
            main(() -> trackpadPopup(page));
            waitForIdleSync();
            main(() -> dialog = ReaderSettingsPanel.show(page));
            waitForIdleSync();
            main(() -> readerPopup(page));
            waitForIdleSync();
            main(() -> renderPage(page, "default"));
            main(() -> {
                GestureModeSettings.setShown(page, 1, false);
                GestureModeSettings.setShown(page, 4, false);
                GestureModeSettings.move(page, 3, -1);
                invoke(page, "refreshRows");
                renderPage(page, "custom");
            });
            gestures = startActivitySync(new Intent(context, CustomGesturesActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();
            Activity custom = gestures;
            main(() -> guidesPosition(page, custom));
            main(() -> headerChecks(custom));
            clear(context);
            out.putString("result", "PASS: " + checks + " gesture modes checks");
            finish(-1, out);
        } catch (Throwable t) {
            out.putString("result", "FAIL: " + android.util.Log.getStackTraceString(t));
            finish(0, out);
        } finally {
            Activity a = modes, b = gestures;
            runOnMainSync(() -> { if (a != null) a.finish(); if (b != null) b.finish(); });
            if (!overviewOnly) clear(context);
        }
    }

    private void guideOverview(Context context) {
        AppPreferences.ControllerState savedState=AppPreferences.getControllerState(context);
        String savedMode=AppPreferences.getGestureMode(context);
        Activity modes=null,overview=null,targeted=null;
        ActivityMonitor monitor=addMonitor(GuideActivity.class.getName(),null,false);
        try {
            AppPreferences.setGestureMode(context,"MEDIA");
            AppPreferences.setControllerState(context,AppPreferences.ControllerState.ACTIVE);
            modes=startActivitySync(new Intent(context,GestureModesActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();
            Activity host=modes;
            main(() -> host.getWindow().getDecorView().findViewWithTag("gesture-modes-guides").performClick());
            overview=waitForMonitorWithTimeout(monitor,5000);
            check(overview!=null,"The top-bar Guides button opens the guide activity");
            waitForIdleSync();
            Activity page=overview;
            main(() -> check("Overview".contentEquals(((TextView)page.getWindow().getDecorView()
                    .findViewWithTag("guide-heading")).getText()),"The top-bar Guides button opens Overview even in Media mode"));
            main(overview::finish);
            targeted=startActivitySync(GuideActivity.intentFor(context,"MEDIA").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();
            Activity media=targeted;
            main(() -> check("Media".contentEquals(((TextView)media.getWindow().getDecorView()
                    .findViewWithTag("guide-heading")).getText()),"A Media guide link opens its own section"));
        } finally {
            removeMonitor(monitor);
            Activity a=modes,b=overview,c=targeted;
            main(() -> { if (a!=null) a.finish(); if (b!=null) b.finish(); if (c!=null) c.finish(); });
            AppPreferences.setGestureMode(context,savedMode);
            AppPreferences.setControllerState(context,savedState);
        }
    }

    private static void clear(Context context) {
        context.getSharedPreferences(GestureModeSettings.STORE, Context.MODE_PRIVATE).edit()
                .remove(GestureModeSettings.KEY_ORDER).remove(GestureModeSettings.KEY_HIDDEN).commit();
    }

    private void storageChecks(Context c) {
        check(GestureModeSettings.cycle(c).equals(GestureModeOrder.defaults()), "Fresh install shows every mode");
        check(GestureModeSettings.orderIsDefault(c) && GestureModeSettings.allShown(c), "Fresh install defaults");
        check(GestureModeSettings.setShown(c, 4, false) && !GestureModeSettings.isShown(c, 4), "Hide Media");
        for (int mode : new int[]{0, 1, 2, 3, 6}) check(GestureModeSettings.setShown(c, mode, false), "Hide " + mode);
        check(!GestureModeSettings.setShown(c, 5, false) && GestureModeSettings.isShown(c, 5),
                "The last shown mode cannot be hidden");
        check(Arrays.equals(GestureModeSettings.cycle(c).shown(), new int[]{5}), "Only Volume remains");
        AppPreferences.setGestureMode(c, "MEDIA");
        check(GestureModeSettings.startingMode(c).equals("VOLUME"), "Hidden saved mode starts in first shown mode");
        check(GestureModeSettings.showAll(c) && GestureModeSettings.allShown(c), "Show all");
        check(GestureModeSettings.startingMode(c).equals("MEDIA"), "Shown saved mode is kept");
        check(GestureModeSettings.move(c, 5, -1) && Arrays.equals(GestureModeSettings.fullOrder(c),
                new int[]{0, 1, 2, 3, 5, 4, 6}), "Move Volume up");
        check(!GestureModeSettings.move(c, 0, -1), "First mode cannot move up");
        check(GestureModeSettings.resetOrder(c) && GestureModeSettings.orderIsDefault(c), "Reset order");
    }

    @SuppressWarnings("unchecked")
    private void backupChecks() throws Exception {
        Field specs = SettingsBackup.class.getDeclaredField("SPECS");
        specs.setAccessible(true);
        Map<String, ?> map = (Map<String, ?>) specs.get(null);
        check(map.containsKey("inair_os_toolkit/" + GestureModeSettings.KEY_ORDER)
                && map.containsKey("inair_os_toolkit/" + GestureModeSettings.KEY_HIDDEN), "Order and hidden are backed up");
        java.lang.reflect.Method validate = SettingsBackup.class.getDeclaredMethod("validate", Map.class);
        validate.setAccessible(true);
        java.util.LinkedHashMap<String, Object> values = new java.util.LinkedHashMap<>();
        values.put("inair_os_toolkit/" + GestureModeSettings.KEY_ORDER, "VOLUME,DPAD");
        values.put("inair_os_toolkit/" + GestureModeSettings.KEY_HIDDEN, Set.of("MEDIA"));
        validate.invoke(null, values);
        values.put("inair_os_toolkit/" + GestureModeSettings.KEY_HIDDEN,
                Set.of("TRACKPAD", "SCROLL", "SWIPE", "DPAD", "MEDIA", "VOLUME", "READER"));
        boolean rejected = false;
        try { validate.invoke(null, values); } catch (java.lang.reflect.InvocationTargetException expected) { rejected = true; }
        check(rejected, "A backup hiding every mode is rejected");
        values.put("inair_os_toolkit/" + GestureModeSettings.KEY_HIDDEN, Set.of());
        values.put("inair_os_toolkit/" + GestureModeSettings.KEY_ORDER, "DPAD,DPAD");
        rejected = false;
        try { validate.invoke(null, values); } catch (java.lang.reflect.InvocationTargetException expected) { rejected = true; }
        check(rejected, "A backup with a repeated mode is rejected");
    }

    private void pageChecks(Activity page) throws Exception {
        View root = page.getWindow().getDecorView();
        View nativeRow = root.findViewWithTag("gesture-mode-NATIVE");
        check(nativeRow != null, "Native Air Mouse row is listed");
        WidgetPageRow nativePage = (WidgetPageRow) nativeRow;
        check(nativePage.eye.getVisibility() != View.VISIBLE || !nativePage.eye.isShown(),
                "Native Air Mouse has no visibility control");
        for (String name : GestureModeOrder.NAMES)
            check(root.findViewWithTag("gesture-mode-" + name) != null, "Row for " + name);
        check(root.findViewWithTag("gesture-settings-TRACKPAD") != null, "Trackpad row has a gear");
        check(root.findViewWithTag("gesture-settings-READER") != null, "734: Reader row has a gear");
        check(root.findViewWithTag("gesture-settings-SCROLL") == null, "Other rows have no gear");
        WidgetPageRow reader = (WidgetPageRow) root.findViewWithTag("gesture-mode-READER");
        check(reader != null && reader.state.getText().toString().equals("Shown · #8 in cycle"),
                "734: Reader is shown, last in the cycle, on existing installs too");
        // Reader's row works like the others: arrows move it, the eye hides and shows it, and
        // the hardware cycle follows.
        root.findViewWithTag("gesture-up-READER").performClick();
        int[] moved = GestureModeSettings.fullOrder(page);
        check(moved[moved.length - 2] == GestureModeOrder.ordinalOf("READER")
                && moved[moved.length - 1] == GestureModeOrder.ordinalOf("VOLUME"), "735: up arrow moves Reader above Volume");
        check(GestureModeSettings.cycle(page).positionOf(GestureModeOrder.ordinalOf("READER")) == 6,
                "735: the hardware cycle follows the new order");
        root.findViewWithTag("gesture-down-READER").performClick();
        check(GestureModeSettings.orderIsDefault(page), "735: down arrow moves it back");
        root.findViewWithTag("gesture-eye-READER").performClick();
        check(!GestureModeSettings.isShown(page, GestureModeOrder.ordinalOf("READER"))
                && !GestureModeSettings.cycle(page).isShown(GestureModeOrder.ordinalOf("READER")),
                "735: the eye hides Reader and the cycle skips it");
        root.findViewWithTag("gesture-eye-READER").performClick();
        check(GestureModeSettings.isShown(page, GestureModeOrder.ordinalOf("READER")), "735: the eye shows it again");
        AppPreferences.setGestureMode(page, "READER");
        GestureModeSettings.setShown(page, GestureModeOrder.ordinalOf("READER"), false);
        check(GestureModeSettings.startingMode(page).equals("TRACKPAD"), "735: a hidden saved Reader starts in the first shown mode");
        GestureModeSettings.showAll(page);
        check(GestureModeSettings.startingMode(page).equals("READER"), "735: a shown saved Reader is kept");
        AppPreferences.setGestureMode(page, "DPAD");
        invoke(page, "refreshRows");
        check(!root.findViewWithTag("gesture-modes-reset-order").isEnabled()
                && !root.findViewWithTag("gesture-modes-show-all").isEnabled(), "Reset buttons grey out at defaults");
        root.findViewWithTag("gesture-eye-SCROLL").performClick();
        check(!GestureModeSettings.isShown(page, 1), "Eye hides Scroll");
        check(root.findViewWithTag("gesture-modes-show-all").isEnabled(), "Show all enables after hiding");
        WidgetPageRow scroll = (WidgetPageRow) root.findViewWithTag("gesture-mode-SCROLL");
        check(scroll.state.getText().toString().equals("Hidden"), "Hidden status");
        WidgetPageRow trackpad = (WidgetPageRow) root.findViewWithTag("gesture-mode-TRACKPAD");
        check(trackpad.state.getText().toString().equals("Shown · #2 in cycle"), "Trackpad is second after Native");
        View dpadMove=root.findViewWithTag("gesture-up-DPAD");
        boolean earlier=dpadMove.isEnabled();
        if(!earlier)dpadMove=root.findViewWithTag("gesture-down-DPAD");
        check(dpadMove.isShown()&&dpadMove.isEnabled()&&dpadMove.performClick()
                        &&GestureModeSettings.fullOrder(page)[earlier?2:4]==3,
                "An available order arrow moves D-pad to its neighboring slot");
        check(root.findViewWithTag("gesture-modes-reset-order").isEnabled(), "Reset order enables after moving");
        ((View) root.findViewWithTag("widget-filter-hidden")).performClick();
        check(root.findViewWithTag("gesture-mode-SCROLL") != null && root.findViewWithTag("gesture-mode-NATIVE") == null
                && root.findViewWithTag("gesture-mode-TRACKPAD") == null, "Hidden filter lists only hidden modes");
        ((View) root.findViewWithTag("widget-filter-shown")).performClick();
        check(root.findViewWithTag("gesture-mode-SCROLL") == null && root.findViewWithTag("gesture-mode-NATIVE") != null,
                "Shown filter lists Native and shown modes");
        View up = root.findViewWithTag("gesture-up-DPAD");
        check(up != null && !up.isEnabled(), "Arrows are off outside the All filter");
        ((View) root.findViewWithTag("widget-filter-all")).performClick();
        for (int mode : new int[]{0, 2, 3, 4, 6}) GestureModeSettings.setShown(page, mode, false);
        invoke(page, "refreshRows");
        View lastEye = root.findViewWithTag("gesture-eye-VOLUME");
        check(lastEye != null && !lastEye.isEnabled(), "The last shown mode's eye is disabled");
        GestureModeSettings.showAll(page);
        GestureModeSettings.resetOrder(page);
        invoke(page, "refreshRows");
    }

    private void trackpadPopup(Activity page) throws Exception {
        View gear = page.getWindow().getDecorView().findViewWithTag("gesture-settings-TRACKPAD");
        check(dialog != null && dialog.isShowing(), "Trackpad settings popup opens");
        View content = dialog.getWindow().getDecorView();
        check(content.findViewWithTag("trackpad-speed") != null && content.findViewWithTag("trackpad-tap") == null
                && content.findViewWithTag("trackpad-hold") != null && content.findViewWithTag("trackpad-assist") != null,
                "Popup has speed, hold and slow-drag assist; no Tap to click switch (always on, 718)");
        android.widget.Switch smooth = content.findViewWithTag("trackpad-smooth");
        check(smooth != null && smooth.isChecked() == TrackpadSettings.smoothPointer(page)
                && TrackpadSettingsPanel.PRECISION_LABEL.contentEquals(smooth.getText()), "747: precision label retains the existing default");
        smooth.performClick();
        check(TrackpadSettings.smoothPointer(page) && !smooth.isChecked() && content.findViewWithTag("trackpad-reset").isEnabled(),
                "746: turning it off stages the change and enables Reset");
        content.findViewWithTag("trackpad-reset").performClick();
        check(TrackpadSettings.smoothPointer(page) && smooth.isChecked(), "747: Reset turns Slow-speed precision back on");
        check(!content.findViewWithTag("trackpad-reset").isEnabled() || !atDefaults(page),
                "Reset greys out at defaults");
        android.widget.SeekBar pacing = content.findViewWithTag("trackpad-pacing");
        check(pacing != null && pacing.getProgress() == 0 && pacing.getMax() == TrackpadPointerPacing.SLIDER_MAX
                && TrackpadSettings.pointerPacing(page) == TrackpadPointerPacing.OFF,
                "766: smoothing slider defaults to Off after Reset");
        pacing.setProgress(1);
        check(TrackpadSettings.pointerPacing(page)==TrackpadPointerPacing.OFF,
                "766: programmatic slider rendering does not save a user choice");
        setAccessibleProgress(pacing,TrackpadPointerPacing.sliderProgress(TrackpadPointerPacing.BALANCED));
        check(pacing.getProgress() == TrackpadPointerPacing.sliderProgress(TrackpadPointerPacing.BALANCED)
                && TrackpadSettings.pointerPacing(smooth.getContext()) == TrackpadPointerPacing.BALANCED
                && TrackpadSettings.pointerPacing(page) == TrackpadPointerPacing.OFF
                && content.findViewWithTag("trackpad-reset").isEnabled(),
                "766: accessibility adjustment saves Balanced and enables Reset");
        TrackpadSettingsPanel reopened = new TrackpadSettingsPanel(smooth.getContext());
        check(((android.widget.SeekBar) reopened.findViewWithTag("trackpad-pacing")).getProgress()
                == TrackpadPointerPacing.sliderProgress(TrackpadPointerPacing.BALANCED), "766: reopening keeps legacy smoothing choice");
        int fineProgress=11,fineSetting=TrackpadPointerPacing.fromSliderProgress(fineProgress);
        setAccessibleProgress(pacing,fineProgress);
        check(TrackpadSettings.pointerPacing(smooth.getContext())==fineSetting,"766: an in-between smoothing strength persists");
        reopened=new TrackpadSettingsPanel(smooth.getContext());
        android.widget.SeekBar reopenedPacing=reopened.findViewWithTag("trackpad-pacing");
        TextView pacingLabel=reopened.findViewWithTag("trackpad-pacing-label");
        check(reopenedPacing.getProgress()==fineProgress&&pacingLabel!=null
                &&pacingLabel.getText().length()>0&&pacingLabel.getText().toString().contentEquals(reopenedPacing.getContentDescription()),
                "766: fine strength reopens with the same visible and accessible value");
        setAccessibleProgress(pacing,TrackpadPointerPacing.SLIDER_MAX);
        check(TrackpadSettings.pointerPacing(smooth.getContext())==TrackpadPointerPacing.HIGH
                &&pacing.getContentDescription().toString().contains("High"),"766: High endpoint is named and saved");
        for(int legacy:new int[]{TrackpadPointerPacing.OFF,TrackpadPointerPacing.LOW,TrackpadPointerPacing.BALANCED}){
            page.getSharedPreferences("toolkit_trackpad",Context.MODE_PRIVATE).edit().putInt("pointer_pacing",legacy).commit();
            android.widget.SeekBar restored=new TrackpadSettingsPanel(page).findViewWithTag("trackpad-pacing");
            check(restored.getProgress()==TrackpadPointerPacing.sliderProgress(legacy)
                    &&restored.getContentDescription().toString().contains(TrackpadPointerPacing.label(legacy)),
                    "766: existing saved preset reopens at its named anchor");
        }
        content.findViewWithTag("trackpad-reset").performClick();
        check(pacing.getProgress() == 0
                && TrackpadSettings.pointerPacing(smooth.getContext()) == TrackpadPointerPacing.OFF
                && !content.findViewWithTag("trackpad-reset").isEnabled(),
                "747: Reset clears smoothing and disables itself");
        android.widget.Switch compensation = content.findViewWithTag("trackpad-compensation");
        check(compensation != null && !compensation.isChecked()
                && !TrackpadSettings.accelerationCompensation(page), "753: compensation defaults off after Reset");
        compensation.performClick();
        check(TrackpadSettings.accelerationCompensation(smooth.getContext()) && !TrackpadSettings.accelerationCompensation(page)
                && content.findViewWithTag("trackpad-reset").isEnabled(), "753: compensation saves and enables Reset");
        check(((android.widget.Switch) new TrackpadSettingsPanel(smooth.getContext()).findViewWithTag("trackpad-compensation"))
                .isChecked(), "753: compensation survives reopening");
        content.findViewWithTag("trackpad-reset").performClick();
        check(!compensation.isChecked() && !TrackpadSettings.accelerationCompensation(page)
                && !content.findViewWithTag("trackpad-reset").isEnabled(), "753: Reset disables compensation");
        check(gear != null && gear.isClickable(), "Gear is a button");
        View panel = (View) content.findViewWithTag("trackpad-settings-scroll");
        save(panel, page, "gesturemodes-trackpad-popup", panel.getWidth(), panel.getHeight());
        dialog.dismiss();
    }

    private void setAccessibleProgress(android.widget.SeekBar slider,int progress){
        android.os.Bundle args=new android.os.Bundle();
        args.putFloat(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,progress);
        check(slider.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId(),args),
                "766: smoothing accepts actual accessibility progress action");
    }

    /** Reader settings: Turn pages with Left/Right keys (default), Page Up/Down or Scroll. */
    private void readerPopup(Activity page) throws Exception {
        page.getSharedPreferences(ReaderSettings.STORE, Context.MODE_PRIVATE).edit().clear().commit();
        View content = dialog.getWindow().getDecorView();
        check(dialog.isShowing(), "734: Reader settings popup opens");
        for (int i = 0; i < 3; i++) check(content.findViewWithTag("reader-turn-" + i) != null, "734: option " + i);
        check(content.findViewWithTag("reader-turn-0").isSelected() && !content.findViewWithTag("reader-turn-2").isSelected(),
                "734: Left/Right keys is the default");
        View rows = (View) content.findViewWithTag("reader-settings-scroll");
        View first = content.findViewWithTag("reader-turn-0");
        check(first.getHeight() >= PodUi.dp(page, 56) && first.getWidth() > rows.getWidth() / 2,
                "734: the choices are laid out full width, at least 56 tall");
        save(rows, page, "gesturemodes-reader-popup-default", rows.getWidth(), rows.getHeight());
        int before = first.getHeight();
        content.findViewWithTag("reader-turn-2").performClick();
        check(content.findViewWithTag("reader-turn-0") == first && first.getHeight() == before,
                "734: choosing keeps the rows in place");
        check(ReaderSettings.turnMethod(page) == ReaderGesture.DEFAULT_METHOD && content.findViewWithTag("reader-turn-2").isSelected()
                && !content.findViewWithTag("reader-turn-0").isSelected(), "734: choosing Scroll updates the draft");
        View panel = (View) content.findViewWithTag("reader-settings-scroll");
        save(panel, page, "gesturemodes-reader-popup", panel.getWidth(), panel.getHeight());
        content.findViewWithTag("reader-turn-0").performClick();
        check(ReaderSettings.turnMethod(page) == ReaderGesture.LEFT_RIGHT, "734: back to Left/Right keys");
        check(content.findViewWithTag("reader-zoom-0") != null && content.findViewWithTag("reader-zoom-1") != null
                && content.findViewWithTag("reader-zoom-0").isSelected(), "742: zoom style rows, Continuous by default");
        content.findViewWithTag("reader-zoom-1").performClick();
        check(ReaderSettings.zoomStyle(page) == ReaderGesture.DEFAULT_ZOOM_STYLE && content.findViewWithTag("reader-zoom-1").isSelected()
                && !content.findViewWithTag("reader-zoom-0").isSelected(), "742: choosing Steps updates the draft");
        content.findViewWithTag("reader-zoom-0").performClick();
        check(ReaderSettings.zoomStyle(page) == ReaderGesture.ZOOM_CONTINUOUS, "742: back to Continuous");
        dialog.dismiss();
        page.getSharedPreferences(ReaderSettings.STORE, Context.MODE_PRIVATE).edit().clear().commit();
    }

    private static boolean atDefaults(Context c) {
        return TrackpadSettings.speed(c) == 2f && TrackpadSettings.hold(c) && TrackpadSettings.smoothPointer(c)
                && TrackpadSettings.slowDragAssist(c) == TrackpadSlowDragAssist.STANDARD
                && TrackpadSettings.pointerPacing(c) == TrackpadPointerPacing.OFF
                && !TrackpadSettings.accelerationCompensation(c);
    }

    /**
     * Custom gestures is the modes page; its header has Guides and a gear for Gesture settings (743's
     * matching of Guides with the other page's Gesture modes link is gone with that link).
     */
    private void guidesPosition(Activity modes, Activity custom) {
        View modesRoot = ((android.view.ViewGroup) modes.findViewById(android.R.id.content)).getChildAt(0);
        TextView guides = modesRoot.findViewWithTag("gesture-modes-guides");
        HeaderLinkGroup heading = modesRoot.findViewWithTag("gesture-modes-heading");
        View gear = modesRoot.findViewWithTag("gesture-settings-gear");
        check(guides != null && guides.getVisibility() == View.VISIBLE && guides.isClickable() && heading != null,
                "866: Custom gestures has a Guides link");
        check(gear != null && gear.isClickable() && CustomGesturesActivity.TITLE.contentEquals(gear.getContentDescription()),
                "866: and a gear for Gesture settings");
        check("Open gesture guides".contentEquals(guides.getContentDescription()), "Guides opens the overview");
        for (int[] size : new int[][]{{1280, 720}, {540, 720}, {260, 720}}) {
            int w = PodUi.dp(modes, size[0]), h = PodUi.dp(modes, size[1]);
            modesRoot.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            modesRoot.layout(0, 0, w, h);
            android.graphics.Rect g = new android.graphics.Rect(0, 0, guides.getWidth(), guides.getHeight());
            ((android.view.ViewGroup) modesRoot).offsetDescendantRectToMyCoords(guides, g);
            android.graphics.Rect c = new android.graphics.Rect(0, 0, gear.getWidth(), gear.getHeight());
            ((android.view.ViewGroup) modesRoot).offsetDescendantRectToMyCoords(gear, c);
            check(c.left >= g.right && Math.abs(g.centerY() - c.centerY()) <= 1 && gear.getWidth() >= PodUi.dp(modes, 44)
                    && guides.getWidth() >= PodUi.dp(modes, 44), "866: the gear sits after Guides, both 44-unit targets ("
                    + size[0] + " wide: guides " + g + ", gear " + c + ")");
            if (size[0] == 1280) check("Guides".contentEquals(guides.getText()), "Wide: Guides shows its word");
            if (size[0] == 260) check(guides.getText().length() == 0, "Narrow: Guides shows only its book");
        }
    }

    /** Gesture settings (popup and cursor) has only its Save button in the header. */
    private void headerChecks(Activity custom) throws Exception {
        View root = custom.getWindow().getDecorView();
        check(root.findViewWithTag("custom-gesture-heading") == null && root.findViewWithTag("custom-gesture-guides") == null
                && root.findViewWithTag("custom-gesture-customize") == null, "866: Gesture settings has no header links");
        check(root.findViewWithTag("custom-gesture-card-title") != null, "Popup & cursor card keeps its own title");
    }

    private static void measure(View view, Activity a, int widthDp) {
        int w = PodUi.dp(a, widthDp);
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
    }

    private void renderPage(Activity page, String label) throws Exception {
        View content = page.findViewById(android.R.id.content);
        View root = ((android.view.ViewGroup) content).getChildAt(0);
        for (int[] size : new int[][]{{1280, 720}, {540, 720}, {1280, 420}}) {
            int w = PodUi.dp(page, size[0]), h = PodUi.dp(page, size[1]);
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, w, h);
            View scroll = root.findViewWithTag("gesture-modes-scroll");
            PinnedHeaderScroll pinned = root.findViewWithTag("gesture-modes-pinned");
            android.view.ViewGroup grid = root.findViewWithTag("gesture-mode-rows");
            check(pinned.getWidth()==root.getWidth() && grid.getWidth()<=scroll.getWidth(),
                    "The gesture arrangement uses the full window and fits beside the rail");
            View controls = root.findViewWithTag("gesture-modes-header");
            check(pinned != null && controls != null, "Controls and list share a pinned-header scroll");
            boolean expect = PinnedHeaderScroll.shouldPin(controls.getHeight(), pinned.getHeight(), page);
            check(pinned.pinned() == expect, "Pin decision follows the room left for the list " + size[0] + "x" + size[1]);
            check(isInside(controls, scroll) != pinned.pinned(), "Pinned controls sit above the scroll, otherwise inside it");
            if (size[0] == 1280 && size[1] == 720) check(pinned.pinned() && pinned.divided(),
                    "Tall wide window pins the controls with a divider above the list");
            if (size[1] == 420) check(!pinned.pinned() && !pinned.divided(),
                    "Short window scrolls the controls with the list");
            if (pinned.pinned()) {
                int top = controls.getTop();
                scroll.scrollTo(0, PodUi.dp(page, 60));
                root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
                root.layout(0, 0, w, h);
                check(controls.getTop() == top, "Scrolling the list leaves the pinned controls in place");
                scroll.scrollTo(0, 0);
            }
            save(root, page, "gesturemodes-" + label + "-" + size[0] + "x" + size[1], w, h);
        }
    }

    private static boolean isInside(View child, View ancestor) {
        for (android.view.ViewParent p = child.getParent(); p != null; p = p.getParent())
            if (p == ancestor) return true;
        return false;
    }

    /** Draws at full size, then shrinks to 1.5x layout units (like a 1920x1080 output). */
    private static void save(View view, Activity a, String name, int w, int h) throws Exception {
        if (w <= 0 || h <= 0) throw new AssertionError("Empty render " + name);
        Bitmap full = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Bitmap image = null;
        try {
            Canvas canvas = new Canvas(full);
            canvas.drawColor(PodUi.BG);
            view.draw(canvas);
            float out = 1.5f / a.getResources().getDisplayMetrics().density;
            image = Bitmap.createScaledBitmap(full, Math.max(1, Math.round(w * out)),
                    Math.max(1, Math.round(h * out)), true);
            try (FileOutputStream stream = new FileOutputStream(new File(a.getCacheDir(), name + ".png"))) {
                if (!image.compress(Bitmap.CompressFormat.PNG, 100, stream)) throw new AssertionError("PNG");
            }
        } finally {
            full.recycle();
            if (image != null && image != full) image.recycle();
        }
    }

    private static void invoke(Object target, String name) throws Exception {
        java.lang.reflect.Method method = target.getClass().getDeclaredMethod(name);
        method.setAccessible(true);
        method.invoke(target);
    }

    private interface Work { void run() throws Exception; }

    private void main(Work work) {
        AtomicReference<Throwable> error = new AtomicReference<>();
        runOnMainSync(() -> { try { work.run(); } catch (Throwable t) { error.set(t); } });
        if (error.get() != null) throw new AssertionError(error.get());
    }

    private void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
