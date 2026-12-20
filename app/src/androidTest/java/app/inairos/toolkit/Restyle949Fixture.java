package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;
import android.view.ViewGroup;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The remaining pages take the All settings see-through look (shared styles), the
 * gesture popup names the automation that switched the mode, and the automation editor's name link sits on the title
 * row when there's room, with no line above the tabs.
 */
final class Restyle949Fixture {
    private static final String APP = "com.android.chrome";
    /** The solid fills the page audit found (rest, hover or selected): none may be left on a page. */
    private static final Set<Integer> OLD_SOLID = Set.of(
            Color.rgb(0x28, 0x2C, 0x32),  // the control fill (dropdowns, buttons, customized rows, text fields)
            Color.rgb(28, 29, 32),        // the disabled face
            Color.rgb(56, 56, 60),        // dropdown hover
            Color.rgb(40, 40, 44),        // row hover
            Color.rgb(28, 40, 62),        // selected row
            Color.rgb(32, 46, 70),        // row focus and press
            Color.rgb(40, 33, 19),        // amber note
            Color.rgb(16, 18, 22));       // the Main page's Shizuku / Root buttons
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Restyle949Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Restyle949Fixture fixture = new Restyle949Fixture(inst);
        fixture.styles();
        fixture.popupCard();
        Map<String, PerAppAutomationSettings.Rule> before = PerAppAutomationSettings.load(fixture.context);
        String name = AutomationNames.get(fixture.context, APP);
        try {
            fixture.titleRow();
            fixture.pages();
        } finally {
            PerAppAutomationSettings.save(fixture.context, APP,
                    PerAppAutomationSettings.load(fixture.context).getOrDefault(APP, PerAppAutomationSettings.DEFAULT),
                    before.getOrDefault(APP, PerAppAutomationSettings.DEFAULT));
            AutomationNames.set(fixture.context, APP, name);
        }
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    // ---- Shared styles ----

    private void styles() {
        check(Color.alpha(rest(PodUi.interactiveRect(PodUi.CONTROL_FILL, PodUi.CONTROL_BORDER, 12, context), true)) < 255,
                "A plain control button is see-through");
        check(Color.alpha(rest(PodUi.interactiveRect(PodUi.CONTROL_FILL, PodUi.ERROR, 12, context), true)) < 255,
                "An outlined danger button is see-through");
        check(Color.alpha(rest(PodUi.interactiveRect(PodUi.CONTROL_FILL, PodUi.CONTROL_BORDER, 12, context), false)) < 255,
                "A disabled control button is see-through");
        check(Color.alpha(rest(PodUi.interactiveRect(PodUi.PRIMARY_FILL, PodUi.BLUE, 12, context), true)) == 255,
                "The primary button stays filled");
        check(Color.alpha(rest(PodUi.interactiveRect(PodUi.PRIMARY_FILL, PodUi.BLUE, 12, context), false)) < 255,
                "A disabled primary button is see-through too");
        check(Color.alpha(rest(PodUi.segmentBackground(context, 12), true)) < 255, "A tab or segment is see-through at rest");
        check(Color.alpha(rest(GlassSurface.optionRow(context, 12, true), true)) < 255
                        && Color.alpha(hover(GlassSurface.optionRow(context, 12, false))) < 255,
                "A chosen row and a row's hover are see-through");
        check(Color.alpha(rest(GlassSurface.field(context, 12), true)) < 255, "A text field is see-through");
        Header1044Checks.verify(context);
        GradientDrawable customized = (GradientDrawable) current(GlassSurface.control(context, 12, PodUi.WARNING), true, false);
        check(Color.alpha(customized.getColor().getDefaultColor()) < 255, "A customized (amber) row is see-through");
        int[] holder = new int[2];
        inst.runOnMainSync(() -> {
            PodUi.Selector selector = new PodUi.Selector(context, "Choice", index -> { });
            selector.setOptions("One", "Two");
            View trigger = selector.getChildAt(0);
            holder[0] = Color.alpha(rest((StateListDrawable) trigger.getBackground(), true));
            WidgetVisibilityFilter filter = new WidgetVisibilityFilter(context, value -> { });
            holder[1] = ((GradientDrawable) filter.getBackground()).getColor().getDefaultColor();
        });
        check(holder[0] < 255, "A dropdown is see-through when closed");
        check(Color.alpha(holder[1]) < 64, "The All / Shown / Hidden track is see-through: " + Integer.toHexString(holder[1]));
    }

    // ---- The automation popup card ----

    private void popupCard() throws Exception {
        String key = GestureNoticePolicy.automationKey(APP, true, "MEDIA");
        check(key.equals("automation_gesture~com.android.chrome~M~MEDIA"), "The card key: " + key);
        GestureNoticePolicy.Content content = GestureNoticePolicy.content(key);
        check(content != null && "MEDIA".equals(content.action())
                && "Switched to Media gestures".equals(content.title()), "The card counts as Media's notice");
        check(GestureNoticePolicy.content(GestureNoticePolicy.automationKey(APP, false, "WINDOW_DISTANCE")) != null
                        && GestureNoticePolicy.content("automation_gesture~~S~MEDIA") == null
                        && GestureNoticePolicy.content("automation_gesture~com.x~X~MEDIA") == null
                        && GestureNoticePolicy.content("automation_gesture~com.x~S~NOPE") == null,
                "Only well-formed keys count");
        check("Set by Chrome automation".equals(GestureNoticePolicy.automationLine("Chrome", ""))
                        && "Set by the Movie night automation".equals(GestureNoticePolicy.automationLine("Chrome", "Movie night")),
                "The card's line names the app, or the automation's own name");
        Map<String, byte[]> card = ControllerFeedbackAssets.automationCard(context, key, "MEDIA",
                "Set by Chrome automation", "Center touch + Volume cycles modes");
        check(card != null && card.containsKey(key) && card.containsKey(key + "_notice"),
                "The card and its compact notice render");
        Bitmap full = BitmapFactory.decodeByteArray(card.get(key), 0, card.get(key).length);
        Bitmap compact = BitmapFactory.decodeByteArray(card.get(key + "_notice"), 0, card.get(key + "_notice").length);
        check(full != null && full.getWidth() > 0 && compact != null && compact.getWidth() > 0, "Both pictures decode");
        check(card.get(key + "_notice").length <= CompactGestureNoticePolicy.MAX_PNG, "The compact notice fits its limit");
        save("restyle-949-popup", card.get(key));
        save("restyle-949-popup-compact", card.get(key + "_notice"));
        check(ControllerFeedbackAssets.automationCard(context, key, "NOPE", "x", null) == null,
                "No card for an unknown mode");
        String shortcut = AutomationGestureCards.shortcut(context, PerAppAutomationSettings.SINGLE);
        check(shortcut == null || (!shortcut.contains(" · ") && !shortcut.startsWith("To switch")),
                "The card names one shortcut: " + shortcut);
    }

    // ---- The editor's title row ----

    private void titleRow() throws Exception {
        check(PerAppAutomationSettings.save(context, APP,
                PerAppAutomationSettings.load(context).getOrDefault(APP, PerAppAutomationSettings.DEFAULT),
                PerAppAutomationSettings.DEFAULT.withGesture(PerAppAutomationSettings.SINGLE, 5)), "A Chrome rule");
        AutomationNames.set(context, APP, "");
        Activity page = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .putExtra(PerAppAutomationsActivity.EXTRA_PACKAGE, APP).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        try {
            View decor = page.getWindow().getDecorView();
            Object[] state = new Object[6];
            inst.runOnMainSync(() -> {
                // The title line ends with the gear; naming is in its menu (958's bottom row is gone).
                View tabs = decor.findViewWithTag("automation-editor-tabs");
                ViewGroup card = tabs == null ? null : (ViewGroup) tabs.getParent();
                View row = decor.findViewWithTag("automation-title-gear-row");
                state[0] = card != null && card.indexOfChild(tabs) == 1 && card.getChildAt(0) == row;
                state[1] = decor.findViewWithTag("automation-trigger-divider") == null
                        && decor.findViewWithTag("automation-title-row") == null
                        && decor.findViewWithTag("automation-name-divider") == null
                        && decor.findViewWithTag("automation-editor-name") == null;  // unnamed: no name line
                View gear = decor.findViewWithTag("automation-gear");
                state[2] = gear != null && gear.getWidth() >= PodUi.dp(context, 44) - 1
                        && gear.getHeight() >= PodUi.dp(context, 44) - 1;
                state[3] = "Name this automation".equals(PerAppAutomationsActivity.nameAction(""))
                        && "Rename automation".equals(PerAppAutomationsActivity.nameAction("Trip"));
                // The gear's icon (22 dp in the middle of its 44 dp target) is as far from the card's right edge as
                // the title's text is from its left edge.
                View title = row instanceof ViewGroup group && group.getChildAt(0) instanceof ViewGroup slot
                        ? slot.getChildAt(0) : null;
                if (card != null && gear != null && title != null) {
                    int[] cardAt = new int[2], gearAt = new int[2], titleAt = new int[2];
                    card.getLocationInWindow(cardAt);
                    gear.getLocationInWindow(gearAt);
                    title.getLocationInWindow(titleAt);
                    int left = titleAt[0] + title.getPaddingStart() - cardAt[0];
                    int right = cardAt[0] + card.getWidth() - (gearAt[0] + gear.getWidth() - PodUi.dp(context, 11));
                    state[4] = left;
                    state[5] = right;
                } else {
                    state[4] = -1;
                    state[5] = Integer.MAX_VALUE;
                }
            });
            check((boolean) state[0], "The title row with the gear, then the editor tabs right away");
            check((boolean) state[1], "No line above the tabs, no name link and (unnamed) no name line");
            check((boolean) state[2], "The gear has a 44 dp target");
            check((boolean) state[3], "Name this automation until named, then Rename automation");
            check(Math.abs((int) state[4] - (int) state[5]) <= 2,
                    "The gear's icon sits as far from the card's edge as the title: " + state[4] + " vs " + state[5]);
            capture("restyle-949-editor");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
    }

    // ---- The pages: no solid fills from the audit left ----

    private void pages() throws Exception {
        String[] names = {"AllSettingsActivity", "BackupRestoreActivity", "BatteryBackgroundActivity",
                "ButtonRemappingActivity", "CustomGesturesActivity", "DrawGesturesActivity", "DrawSettingsActivity",
                "GestureModesActivity", "MediaControlsSettingsActivity", "PodSettingsActivity",
                "QrCardSettingsActivity", "RemoteControlsSettingsActivity", "RestrictedSettingsActivity",
                "SettingsHubActivity", "SketchpadSettingsActivity", "UtilitiesSettingsActivity",
                "WallpaperSettingsActivity", "WidgetDeckSettingsActivity", "WindowLayoutAppsActivity",
                "WindowPositionAppsActivity", "AdbDevicesActivity", "AndroidWidgetSettingsActivity",
                "PerAppAutomationsActivity"};
        if (!ControlOverlayService.isRunning()) {
            AppPreferences.setControllerRequested(context, false);
            AppPreferences.setControllerState(context, AppPreferences.ControllerState.STOPPED);
        }
        List<String> problems = new ArrayList<>();
        int scanned = 0;
        for (String name : names) {
            Class<?> type = Class.forName("app.inairos.toolkit." + name);
            Activity page = inst.startActivitySync(new Intent(context, type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            inst.waitForIdleSync();
            android.os.SystemClock.sleep(250L);
            try {
                int[] count = new int[1];
                inst.runOnMainSync(() -> count[0] = scan(page.getWindow().getDecorView(), name, problems));
                scanned += count[0];
            } finally {
                inst.runOnMainSync(page::finish);
                inst.waitForIdleSync();
            }
        }
        check(scanned >= 200, "Scanned at least 200 views with a face: " + scanned);
        if (!problems.isEmpty()) {
            StringBuilder all = new StringBuilder(problems.size() + " solid faces left:");
            for (String problem : problems) all.append('\n').append(problem);
            throw new AssertionError(all.toString());
        }
        checks += scanned;
    }

    private int scan(View view, String page, List<String> problems) {
        if (view.getVisibility() != View.VISIBLE) return 0;
        int count = 0;
        Drawable face = view.getBackground();
        if (face != null && view.getWidth() >= PodUi.dp(context, 24) && view.getHeight() >= PodUi.dp(context, 24)) {
            count++;
            int restColor = colorOf(face, view.isEnabled(), view.isSelected(), false);
            int hoverColor = colorOf(face, view.isEnabled(), view.isSelected(), true);
            if (OLD_SOLID.contains(restColor) || OLD_SOLID.contains(hoverColor))
                problems.add(page + ": " + view.getClass().getSimpleName()
                        + (view.getTag() instanceof String tag ? "[" + tag + "]" : "")
                        + (view instanceof android.widget.TextView text ? " \"" + text.getText() + "\"" : "")
                        + " rest=" + Integer.toHexString(restColor) + " hover=" + Integer.toHexString(hoverColor));
        }
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) count += scan(group.getChildAt(i), page, problems);
        return count;
    }

    private static int colorOf(Drawable face, boolean enabled, boolean selected, boolean hovered) {
        Drawable drawable = face;
        if (drawable instanceof InsetDrawable inset) drawable = inset.getDrawable();
        if (drawable instanceof StateListDrawable states) {
            drawable = current(states, enabled, selected, hovered);
            if (drawable instanceof InsetDrawable inset) drawable = inset.getDrawable();
        }
        if (drawable instanceof GradientDrawable shape && shape.getColor() != null)
            return shape.getColor().getDefaultColor() | 0;
        return 0;
    }

    private static Drawable current(StateListDrawable states, boolean enabled, boolean selected, boolean hovered) {
        List<Integer> state = new ArrayList<>();
        if (enabled) state.add(android.R.attr.state_enabled);
        if (selected) state.add(android.R.attr.state_selected);
        if (hovered) state.add(android.R.attr.state_hovered);
        int[] array = new int[state.size()];
        for (int i = 0; i < array.length; i++) array[i] = state.get(i);
        Drawable copy = states.getConstantState() == null ? states : states.getConstantState().newDrawable().mutate();
        copy.setState(array);
        return copy.getCurrent();
    }

    private static Drawable current(StateListDrawable states, boolean enabled, boolean hovered) {
        return current(states, enabled, false, hovered);
    }

    private static int rest(StateListDrawable states, boolean enabled) {
        Drawable drawable = current(states, enabled, false, false);
        if (drawable instanceof InsetDrawable inset) drawable = inset.getDrawable();
        return drawable instanceof GradientDrawable shape && shape.getColor() != null
                ? shape.getColor().getDefaultColor() : 0;
    }

    private static int hover(StateListDrawable states) {
        Drawable drawable = current(states, true, false, true);
        return drawable instanceof GradientDrawable shape && shape.getColor() != null
                ? shape.getColor().getDefaultColor() : 0;
    }

    private void save(String name, byte[] png) throws java.io.IOException {
        int width = context.getResources().getDisplayMetrics().widthPixels;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(context.getExternalFilesDir(null), name + "-" + width + ".png"))) {
            out.write(png);
        }
    }

    private void capture(String name) throws java.io.IOException {
        inst.waitForIdleSync();
        android.os.SystemClock.sleep(360L);
        Bitmap image = inst.getUiAutomation().takeScreenshot();
        if (image == null) return;
        int width = context.getResources().getDisplayMetrics().widthPixels;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(context.getExternalFilesDir(null), name + "-" + width + ".png"))) {
            image.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}
