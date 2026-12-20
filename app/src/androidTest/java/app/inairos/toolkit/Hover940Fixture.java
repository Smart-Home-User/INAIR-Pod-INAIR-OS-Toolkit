package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.Layout;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The shared hover looks, the Window Controls popup fix, and
 * a sweep of the app's pages: every clickable control (or the row it passes its hover to) must change on hover, keep
 * room between its highlight and its text, icon or control, not be cut off, and not overlap its neighbours.
 */
final class Hover940Fixture {
    private final Instrumentation inst;
    private final Context context;
    private final List<String> problems = new ArrayList<>();
    private int checks, swept;
    private final int minGapH, minGapV;

    private Hover940Fixture(Instrumentation inst) {
        this.inst = inst;
        context = inst.getTargetContext();
        minGapH = PodUi.dp(context, 8);
        minGapV = PodUi.dp(context, 2);
    }

    static int run(Instrumentation inst) throws Exception {
        Hover940Fixture fixture = new Hover940Fixture(inst);
        fixture.model();
        fixture.pages();
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    // ---- the shared looks and the popup fix ----

    private void model() {
        StateListDrawable glass = GlassSurface.control(context, 9);
        check(fill(glass, true) == PodUi.HOVER_FILL && fill(glass, false) == PodUi.GLASS_CONTROL_FILL,
                "Glass buttons hover with the blue tint (it was 12% white over 10% at rest)");
        android.widget.Button page = PodUi.pageButton(context, "Reset", false);
        check(PodUi.hasHoverState(page.getBackground())
                        && fill((StateListDrawable) page.getBackground(), true) == PodUi.HOVER_FILL,
                "Page buttons (Run now, Back, Reset…) use the same hover");
        check(fill(GlassSurface.row(context, 12), true) == androidx.core.graphics.ColorUtils.compositeColors(PodUi.HOVER_FILL, 0x8f000000), "Rows and cards too");
        // CompoundButton.setButtonDrawable resets the minimum height; the hover must keep a checkbox's 48 dp target.
        android.widget.CheckBox box = new android.widget.CheckBox(context);
        box.setMinHeight(PodUi.dp(context, 48));
        PodUi.hoverSelf(box);
        check(box.getMinHeight() >= PodUi.dp(context, 48),
                "A checkbox keeps its 48 dp touch target with the hover (" + box.getMinHeight() + " px)");
        StateListDrawable active = GlassSurface.activeRow(context, 12);
        check(PodUi.hasHoverState(active) && fill(active, true) != fill(active, false),
                "A card with a rule of its own changes on hover");
        StateListDrawable face = PodUi.hoverFace(context, 10);
        check(fill(face, true) == PodUi.HOVER_FILL && !(current(face, false) instanceof GradientDrawable),
                "Rows without a face are clear at rest and tinted on hover");
        check(PodUi.hasHoverState(PodUi.softHover(context, 10, 4, 4)), "Icons and links get the soft highlight");

        check(PreviousWindowPolicy.automationLaunch("com.example.a", "com.example.a", 5, 10)
                        && !PreviousWindowPolicy.automationLaunch("com.example.a", "com.example.b", 5, 10)
                        && !PreviousWindowPolicy.automationLaunch("com.example.a", "com.example.a", 11, 10)
                        && !PreviousWindowPolicy.automationLaunch(null, "com.example.a", 5, 10),
                "No 'Close previous window?' only for the app an automation just opened");
        check(AutomationResults.REASONS > AutomationResults.POPUP_BUSY && "another Toolkit popup was open".equals(
                AutomationResults.reason(AutomationResults.POPUP_BUSY)), "Recent runs names a busy popup slot");

        TextView row = new TextView(context);
        row.setPadding(PodUi.dp(context, 24), 0, PodUi.dp(context, 24), 0);
        ToolkitDialog.styleRow(row, PodUi.scale(context));
        check(PodUi.hasHoverState(row.getBackground()) && row.getPaddingStart() == PodUi.dp(context, 24),
                "List dialog rows get the hover face and keep their padding");
    }

    private static Drawable current(StateListDrawable states, boolean hovered) {
        states.setState(hovered ? new int[]{android.R.attr.state_enabled, android.R.attr.state_hovered}
                : new int[]{android.R.attr.state_enabled});
        return states.getCurrent();
    }

    private static int fill(StateListDrawable states, boolean hovered) {
        Drawable drawable = current(states, hovered);
        if (!(drawable instanceof GradientDrawable shape) || shape.getColor() == null) return 0;
        return shape.getColor().getDefaultColor();
    }

    // ---- the page sweep ----

    private interface Prepare { void accept(Activity page) throws Exception; }

    private final StringBuilder hoverSpacing = new StringBuilder();
    /** Every separate highlight's offset from its content, in hundredths of a dp: x, y, then sizes and the control. */
    private final StringBuilder centers = new StringBuilder();

    private void center(View lit, String id) {
        if (lit instanceof ViewGroup || lit instanceof SeekBar || lit instanceof android.widget.EditText
                || PodUi.isToggle(lit) || lit instanceof ToolkitBrandMark) return;
        float[] at = HighlightCenter.measure(lit);
        if (at == null) return;
        float unit = PodUi.dp(context, 100) / 100f;
        boolean words = lit instanceof TextView text && text.getText().length() > 0;
        if (!words && Math.max(Math.abs(at[0]), Math.abs(at[1])) > unit + 0.5f)
            problems.add(id + ": highlight is off the icon's center by " + at[0] + ", " + at[1] + " px");
        centers.append(words ? "text" : "icon");
        for (float value : at) centers.append('\t').append(Math.round(value * 100f / unit));
        centers.append('\t').append(id.replace('\n', ' ').replace('\t', ' ')).append('\n');
    }

    private static View said(View view, String words) {
        if (view.getContentDescription() != null && words.contentEquals(view.getContentDescription())) return view;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            View found = said(group.getChildAt(i), words);
            if (found != null) return found;
        }
        return null;
    }

    /** Popups are their own windows: opens one from a page, then measures what it shows. */
    private void popup(String name, String label, String opener) throws Exception {
        Activity page = start(name);
        try {
            android.os.SystemClock.sleep(300L);
            boolean[] opened = {false};
            List<View> before = new ArrayList<>();
            inst.runOnMainSync(() -> {
                before.addAll(android.view.inspector.WindowInspector.getGlobalWindowViews());
                View decor = page.getWindow().getDecorView();
                View button = decor.findViewWithTag(opener);
                if (button == null) button = said(decor, opener);
                if (button != null && button.isShown()) opened[0] = button.performClick();
                else try {
                    java.lang.reflect.Method open = page.getClass().getDeclaredMethod(opener);
                    open.setAccessible(true);
                    open.invoke(page);
                    opened[0] = true;
                } catch (ReflectiveOperationException missing) {
                    opened[0] = false;
                }
            });
            android.os.SystemClock.sleep(700L);  // a popup with a running animation never reports idle
            inst.runOnMainSync(() -> {
                int found = 0;
                for (View root : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
                    if (before.contains(root)) continue;
                    found++;
                    List<View> targets = new ArrayList<>();
                    collect(root, targets);
                    for (View target : targets) center(target, "popup " + label + " " + describe(target));
                }
                centers.append("opened\t").append(opened[0]).append('\t').append(found).append('\t').append(label).append('\n');
            });
            inst.getUiAutomation().performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK);
        } finally {
            finish(page);
        }
    }

    private void pages() throws Exception {
        String[] simple = {"AllSettingsActivity", "BackupRestoreActivity", "BatteryBackgroundActivity",
                "ButtonRemappingActivity", "CustomGesturesActivity", "DrawGesturesActivity", "DrawSettingsActivity",
                "GestureModesActivity", "GuideActivity", "MediaControlsSettingsActivity", "PodSettingsActivity",
                "QrCardSettingsActivity", "RemoteControlsSettingsActivity", "RestrictedSettingsActivity",
                // ShizukuIntentsActivity isn't swept: its watchdog check wakes the emulator's Shizuku (the later
                // checks need it stopped); its copy buttons use the same soft highlight as the icons checked here.
                "SettingsHubActivity", "SketchpadSettingsActivity",
                "UtilitiesSettingsActivity", "WallpaperSettingsActivity", "WidgetDeckSettingsActivity",
                "WindowLayoutAppsActivity", "WindowPositionAppsActivity", "AdbDevicesActivity",
                "AndroidWidgetSettingsActivity", "MainActivity", "PerAppAutomationsActivity"};
        // An earlier run can leave a "running" state on the emulator with nothing running; the main page then
        // (rightly) reconnects the controller. Start from a clean stopped state so a page that starts it is caught.
        if (!ControlOverlayService.isRunning()) {
            AppPreferences.setControllerRequested(context, false);
            AppPreferences.setControllerState(context, AppPreferences.ControllerState.STOPPED);
        }
        for (String name : simple) page(name, name, null);
        redirect();
        // The connect automation's editor with a wait open (Run now, Back, the wait boxes and slider).
        page("PerAppAutomationsActivity", "AutomationsConnectEditor", activity -> {
            View decor = activity.getWindow().getDecorView();
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-connect-card").performClick());
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                View chip = decor.findViewWithTag("automation-connect-wait");
                if (chip != null) chip.performClick();
            });
            inst.waitForIdleSync();
        });
        // Pages whose other hover rules have their own checks: only the centering is measured here.
        for (String name : new String[]{"AppDrawerActivity", "VoiceCommandsActivity", "BluetoothMouseSettingsActivity",
                "CameraSettingsActivity", "TvRemoteSetupActivity", "SecurityPrivacyActivity", "OpenSourceLicensesActivity"}) {
            Activity page = start(name);
            try {
                android.os.SystemClock.sleep(400L);
                inst.runOnMainSync(() -> {
                    List<View> targets = new ArrayList<>();
                    collect(page.getWindow().getDecorView(), targets);
                    for (View target : targets) center(target, name + " " + describe(target));
                });
            } finally {
                finish(page);
            }
        }
        popup("MainActivity", "Shizuku", "showShizukuControls");
        popup("PerAppAutomationsActivity", "Automations gear", "automation-manage-defaults");
        popup("PerAppAutomationsActivity", "Display card menu", "automation-connect-more");
        popup("GestureModesActivity", "Gesture help", "gesture-modes-help");
        int width = context.getResources().getDisplayMetrics().widthPixels;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(new java.io.File(
                context.getExternalFilesDir(null), "centers-" + width + ".tsv"))) {
            out.write(centers.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(new java.io.File(
                context.getExternalFilesDir(null), "measure-" + width + ".tsv"))) {
            String header = "swept=" + swept + " dp100=" + PodUi.dp(context,100) + "\n";
            out.write((header + hoverSpacing).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        check(swept >= 150, "Swept at least 150 controls: " + swept);
        if (!problems.isEmpty()) {
            StringBuilder all = new StringBuilder(problems.size() + " hover problems:");
            for (String problem : problems) all.append('\n').append(problem);
            throw new AssertionError(all.toString());
        }
        checks += swept;
    }

    /**
     * 
     * pointing anywhere on a row whose only click flips its switch picks the switch (its halo), and the row has no
     * hover face; on a card that opens a page, the card lights up except over its switch (forced hover in pages).
     */
    private void redirect() throws Exception {
        Activity page = start("BackupRestoreActivity");
        try {
            boolean[] ok = new boolean[8];
            LinearLayout[] holder = new LinearLayout[2];
            Switch[] toggle = new Switch[2];
            TextView[] labels = new TextView[2];
            inst.runOnMainSync(() -> {
                ViewGroup content = page.findViewById(android.R.id.content);
                LinearLayout column = new LinearLayout(page);
                column.setOrientation(LinearLayout.VERTICAL);
                for (int i = 0; i < 2; i++) {
                    LinearLayout row = new LinearLayout(page);
                    row.setPadding(PodUi.dp(page, 12), 0, PodUi.dp(page, 12), 0);
                    row.setClickable(true);
                    TextView label = new TextView(page);
                    label.setText(i == 0 ? "Toggle row" : "Card that opens a page");
                    row.addView(label, new LinearLayout.LayoutParams(0, PodUi.dp(page, 48), 1f));
                    Switch control = new Switch(page);
                    PodUi.styleSwitch(control);
                    row.addView(control, new LinearLayout.LayoutParams(-2, PodUi.dp(page, 48)));
                    column.addView(row, new LinearLayout.LayoutParams(-1, PodUi.dp(page, 48)));
                    holder[i] = row;
                    toggle[i] = control;
                    labels[i] = label;
                }
                content.addView(column, new ViewGroup.LayoutParams(-1, -2));
                PodUi.hoverRow(holder[0], toggle[0]);  // a toggle row
                holder[1].setBackground(GlassSurface.row(page, 12));  // a card with its own action
                PodUi.hoverTo(holder[1], toggle[1]);
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                View decor = page.getWindow().getDecorView();
                for (int i = 0; i < 2; i++) {
                    int[] at = new int[2];
                    toggle[i].getLocationInWindow(at);
                    View onSwitch = ToolkitActivity.findInteractiveTarget(decor,
                            at[0] + toggle[i].getWidth() / 2, at[1] + toggle[i].getHeight() / 2);
                    labels[i].getLocationInWindow(at);
                    View onLabel = ToolkitActivity.findInteractiveTarget(decor,
                            at[0] + labels[i].getWidth() / 2, at[1] + labels[i].getHeight() / 2);
                    ok[i * 4] = onSwitch == toggle[i];
                    ok[i * 4 + 1] = onLabel == (i == 0 ? toggle[0] : holder[1]);
                    ok[i * 4 + 2] = PodUi.hoverRowOf(toggle[i]) == null;
                    ok[i * 4 + 3] = PodUi.hasHoverState(holder[i].getBackground()) == (i == 1)
                            && !PodUi.hasHoverState(toggle[i].getBackground());
                }
                ((ViewGroup) holder[0].getParent().getParent()).removeView((View) holder[0].getParent());
            });
            check(ok[0], "969: pointing at a toggle row's switch picks the switch");
            check(ok[1], "969: pointing anywhere on a toggle row picks its switch (its halo), not the row");
            check(ok[2], "969: a toggle row's switch doesn't pass its hover to the row");
            check(ok[3], "969: a toggle row has no hover face (its focus and press looks stay), nor the switch");
            check(ok[4], "969: on a card that opens a page, pointing at its switch picks the switch");
            check(ok[5], "969: ...and pointing elsewhere on it lights the card");
            check(ok[6], "969: the card's switch doesn't pass its hover to the card");
            check(ok[7], "969: the card keeps its hover face");
        } finally {
            finish(page);
        }
    }

    private Activity start(String name) throws Exception {
        Class<?> type = Class.forName("app.inairos.toolkit." + name);
        Activity page = inst.startActivitySync(new Intent(context, type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        return page;
    }

    private void finish(Activity page) {
        inst.runOnMainSync(page::finish);
        inst.waitForIdleSync();
    }

    private boolean controllerOn() {
        return ControlOverlayService.isRunning() || AppPreferences.isControllerRequested(context)
                || AppPreferences.getControllerState(context) != AppPreferences.ControllerState.STOPPED;
    }

    private void page(String name, String label, Prepare prepare) throws Exception {
        boolean before = controllerOn();
        Activity page = start(name);
        try {
            if (prepare != null) prepare.accept(page);
            android.os.SystemClock.sleep(300L);
            inst.waitForIdleSync();
            List<View> samples = new ArrayList<>();
            inst.runOnMainSync(() -> sweep(page, label, samples));
            captureHovered(label, samples);
        } finally {
            finish(page);
            // Opening a page must never turn Toolkit's controller on; if one does, say so and stop it again (the
            // later checks need it stopped).
            if (!before && controllerOn()) {
                problems.add(label + ": opening this page turned Toolkit's controller on");
                ControlOverlayService.stopController(context);
                AppPreferences.setControllerState(context, AppPreferences.ControllerState.STOPPED);
                android.os.SystemClock.sleep(500L);
            }
        }
    }

    private void sweep(Activity page, String label, List<View> samples) {
        View decor = page.getWindow().getDecorView();
        List<View> targets = new ArrayList<>();
        collect(decor, targets);
        Set<View> seen = new HashSet<>();
        Set<String> kinds = new HashSet<>();
        for (View target : targets) {
            // A row that only flips its toggle passes its hover to the toggle; a toggle keeps its own.
            View toggle = PodUi.hoverToggleOf(target);
            View lit = toggle != null && toggle.isShown() ? toggle
                    : PodUi.isToggle(target) ? target : PodUi.hoverRowOf(target);
            if (lit == null || !lit.isShown()) lit = target;
            if (toggle != null && PodUi.hasHoverState(target.getBackground()))
                problems.add(label + " " + describe(target) + ": 969: this row only flips its toggle but lights up");
            if (!seen.add(lit) || scrolledAway(lit, paintedRect(lit))) continue;
            swept++;
            String id = label + " " + describe(lit);
            center(lit, id);
            // The logo's only action is a hidden long press (App info): no hover, so it doesn't look like a button.
            if (lit instanceof ToolkitBrandMark) continue;
            if (PodUi.isToggle(lit)) {
                // A switch or checkbox shows only its halo on hover, never a highlight of its own face.
                if (PodUi.hasHoverState(lit.getBackground()) || PodUi.hasHoverState(lit.getForeground()))
                    problems.add(id + ": 969: the toggle's face lights up (only its halo should)");
                if (!hasHalo(lit)) problems.add(id + ": 969: no halo");
                if (lit instanceof android.widget.CheckBox && lit.getHeight() < PodUi.dp(context, 44))
                    problems.add(id + ": only " + lit.getHeight() + " px tall (touch targets are at least 44 dp)");
                if (samples.size() < 6 && kinds.add(kind(lit))) samples.add(lit);
                continue;
            }
            boolean visual = PodUi.hasHoverState(lit.getBackground()) || PodUi.hasHoverState(lit.getForeground())
                    || drawsOwnHover(lit);
            // A card holding a toggle lights up only when its click opens a page (Automations' cards open
            // their editors); any other such card must be a toggle row.
            if (visual && lit instanceof ViewGroup group && containsToggle(group) && !opensPage(lit))
                problems.add(id + ": 969: holds a toggle and lights up, but its click doesn't open a page");
            if (!visual) {
                problems.add(id + ": no hover");
                continue;
            }
            // hoverSelf replaces a checkbox's box, which resets its minimum height: it must keep at least 44 dp.
            if (lit instanceof android.widget.CheckBox && lit.getHeight() < PodUi.dp(context, 44))
                problems.add(id + ": only " + lit.getHeight() + " px tall (touch targets are at least 44 dp)");
            Rect painted = paintedRect(lit);
            if (painted == null) continue;
            int[] at = new int[2];
            lit.getLocationInWindow(at);
            Rect paintedWindow = new Rect(painted);
            paintedWindow.offset(at[0], at[1]);
            Rect visible = new Rect();
            if (!lit.getGlobalVisibleRect(visible) || !visible.contains(paintedWindow))
                problems.add(id + ": highlight cut off " + paintedWindow.toShortString() + " shows " + visible.toShortString());
            int minLeft=Integer.MAX_VALUE,minRight=Integer.MAX_VALUE;
            for (Rect content : contentRects(lit)) {
                int left = content.left - painted.left, right = painted.right - content.right;
                int top = content.top - painted.top, bottom = painted.bottom - content.bottom;
                minLeft=Math.min(minLeft,left);
                minRight=Math.min(minRight,right);
                if (left < minGapH || right < minGapH || top < minGapV || bottom < minGapV)
                    problems.add(id + ": highlight too close to its content (gaps L" + left + " R" + right
                            + " T" + top + " B" + bottom + " px)");
            }
            if(minLeft!=Integer.MAX_VALUE)
                hoverSpacing.append(minLeft).append("\t").append(minRight).append("\t")
                    .append(painted.width()).append("\t").append(painted.height()).append("\t")
                    .append(id.replace('\n',' ').replace('\t',' ')).append("\n");
            if (lit.getParent() instanceof ViewGroup parent) {
                for (int i = 0; i < parent.getChildCount(); i++) {
                    View sibling = parent.getChildAt(i);
                    if (sibling == lit || !sibling.isShown() || sibling.getWidth() == 0 || sibling.getHeight() == 0) continue;
                    int[] s = new int[2];
                    sibling.getLocationInWindow(s);
                    Rect other = new Rect(s[0], s[1], s[0] + sibling.getWidth(), s[1] + sibling.getHeight());
                    if (Rect.intersects(other, paintedWindow))
                        problems.add(id + ": highlight overlaps " + describe(sibling));
                }
            }
            String kind = kind(lit);
            if (samples.size() < 6 && kinds.add(kind)) samples.add(lit);
        }
    }

    private static boolean containsToggle(ViewGroup group) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (!child.isShown()) continue;
            if (PodUi.isToggle(child) || (child instanceof ViewGroup inner && containsToggle(inner))) return true;
        }
        return false;
    }

    /** The cards with a switch whose click opens a page: Automations' app, display and group cards. */
    private static boolean opensPage(View card) {
        Object tag = card.getTag();
        String name = tag instanceof String s ? s : "";
        return card instanceof PerAppAutomationsView.SavedRuleRow
                || (name.startsWith("automation-") && name.endsWith("-card"))
                || name.startsWith("automation-group-card-");
    }

    /** A toggle draws its own halo: a switch's thumb, a checkbox's box, or a hand-drawn switch. */
    static boolean hasHalo(View toggle) {
        if (toggle instanceof PodUi.HaloSwitch) return true;
        if (toggle instanceof Switch control) return control.getThumbDrawable() instanceof PodUi.HaloThumb;
        if (toggle instanceof CompoundButton box) {
            for (Drawable d = box.getButtonDrawable(); d != null;
                    d = d instanceof android.graphics.drawable.DrawableWrapper w ? w.getDrawable() : null)
                if (d instanceof PodUi.HaloBox) return true;
        }
        return false;
    }

    /**
     * Views that draw their own hover (judged in the pictures, not measured): the help "?" and the row icons draw a
     * soft shape around the icon, the page rail its thumb, Guides' buttons and the update icon their own backgrounds.
     */
    private static boolean drawsOwnHover(View view) {
        // Some controls use an inset layer or stateful icon color instead of a row background.
        if (view instanceof android.widget.ImageView icon && icon.getImageTintList() != null) {
            var tint = icon.getImageTintList();
            int rest = tint.getColorForState(new int[]{android.R.attr.state_enabled}, tint.getDefaultColor());
            if (rest != tint.getColorForState(new int[]{android.R.attr.state_enabled,
                    android.R.attr.state_hovered}, rest)) return true;
        }
        if (view.getBackground() instanceof android.graphics.drawable.LayerDrawable layers) {
            for (int i = 0; i < layers.getNumberOfLayers(); i++)
                if (PodUi.hasHoverState(layers.getDrawable(i))) return true;
        }
        String type = view.getClass().getSimpleName();
        Drawable background = view.getBackground();
        String face = background == null ? "" : background.getClass().getSimpleName();
        return view instanceof WidgetHelpIcon || type.equals("Glyph") || type.equals("PageScrollRail")
                || type.equals("StripEdge")
                || face.equals("NavBackground") || face.equals("GlyphHalo");
    }

    /** Clickable views (and text fields), outermost first, skipping hidden or disabled ones and scrolling lists. */
    private static void collect(View view, List<View> out) {
        if (view == null || !view.isShown() || view.getAlpha() == 0f) return;
        boolean container = view instanceof android.widget.ScrollView || view instanceof android.widget.AbsListView
                || view instanceof android.widget.HorizontalScrollView;
        if (!container && view.isEnabled() && view.getWidth() > 0 && view.getHeight() > 0
                && (view.isClickable() || view.isLongClickable() || view instanceof android.widget.EditText))
            out.add(view);
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), out);
    }

    /**
     * Partly scrolled out of its list or page: its look there isn't judged. A highlight that only reaches past the
     * list's edge where the list can still scroll that way is a scroll position too; at the list's top or end (no
     * more scrolling) the cut stays visible, so it is judged.
     */
    private static boolean scrolledAway(View view, Rect painted) {
        int[] at = new int[2];
        view.getLocationInWindow(at);
        Rect rect = new Rect(at[0], at[1], at[0] + view.getWidth(), at[1] + view.getHeight());
        Rect lit = new Rect(rect);
        if (painted != null) {
            Rect p = new Rect(painted);
            p.offset(at[0], at[1]);
            lit.union(p);
        }
        for (android.view.ViewParent parent = view.getParent(); parent instanceof View holder; parent = holder.getParent()) {
            if (holder instanceof android.widget.ScrollView || holder instanceof android.widget.AbsListView
                    || holder instanceof android.widget.HorizontalScrollView) {
                int[] h = new int[2];
                holder.getLocationInWindow(h);
                Rect shown = new Rect(h[0] + holder.getPaddingLeft(), h[1] + holder.getPaddingTop(),
                        h[0] + holder.getWidth() - holder.getPaddingRight(), h[1] + holder.getHeight() - holder.getPaddingBottom());
                if (!shown.contains(rect)) return true;
                if ((lit.top < shown.top && holder.canScrollVertically(-1))
                        || (lit.bottom > shown.bottom && holder.canScrollVertically(1))
                        || (lit.left < shown.left && holder.canScrollHorizontally(-1))
                        || (lit.right > shown.right && holder.canScrollHorizontally(1))) return true;
            }
        }
        View root = view.getRootView();
        return at[1] < 0 || at[1] + view.getHeight() > root.getHeight() || at[0] < 0 || at[0] + view.getWidth() > root.getWidth();
    }

    /** Where the hover face is drawn, in the view's coordinates (inside any inset); null when drawn by the view itself. */
    private static Rect paintedRect(View view) {
        Drawable drawable = PodUi.hasHoverState(view.getBackground()) ? view.getBackground() : view.getForeground();
        if (drawable == null) return null;
        Rect rect = new Rect(drawable.getBounds());
        while (drawable instanceof android.graphics.drawable.DrawableWrapper wrapper && wrapper.getDrawable() != null) {
            drawable = wrapper.getDrawable();
            rect = new Rect(drawable.getBounds());
        }
        return rect.isEmpty() ? null : rect;
    }

    private static List<Rect> contentRects(View lit) {
        List<Rect> out = new ArrayList<>();
        addContent(lit, lit, out);
        return out;
    }

    private static void addContent(View root, View view, List<Rect> out) {
        if (!view.isShown() || view.getWidth() == 0) return;
        int[] r = new int[2], v = new int[2];
        root.getLocationInWindow(r);
        view.getLocationInWindow(v);
        int dx = v[0] - r[0], dy = v[1] - r[1];
        List<Rect> own = new ArrayList<>();
        if (view instanceof SeekBar bar && bar.getThumb() != null) {
            Rect thumb = new Rect(bar.getThumb().getBounds());
            thumb.offset(bar.getPaddingLeft() - bar.getThumbOffset(), bar.getPaddingTop());
            own.add(thumb);
        }
        // The switch's track (Toolkit's own 36 x 14 dp shape) and the round thumb a little above and below it; the
        // thumb and checkbox images carry transparent room, so their bounds overstate what you see.
        int unit = PodUi.dp(view.getContext(), 1);
        if (view instanceof Switch toggle) {
            if (toggle.getTrackDrawable() != null) {
                Rect track = new Rect(toggle.getTrackDrawable().getBounds());
                track.inset(0, -3 * unit);
                own.add(track);
            }
        } else if (view instanceof CompoundButton button && button.getButtonDrawable() != null) {
            Drawable box = button.getButtonDrawable();
            Rect bounds = new Rect(box.getBounds());
            while (box instanceof android.graphics.drawable.DrawableWrapper wrapper && wrapper.getDrawable() != null) {
                box = wrapper.getDrawable();
                bounds = new Rect(box.getBounds());
            }
            int half = 10 * unit;
            own.add(new Rect(bounds.centerX() - half, bounds.centerY() - half, bounds.centerX() + half, bounds.centerY() + half));
        }
        if (view instanceof TextView text) {
            Rect words = textRect(text);
            if (words != null) own.add(words);
            Drawable[] side = text.getCompoundDrawablesRelative();
            if (side[2] != null) {
                Rect b = side[2].getBounds();
                int x = text.getWidth() - text.getPaddingEnd() - b.width();
                int y = (text.getHeight() - b.height()) / 2;
                own.add(new Rect(x, y, x + b.width(), y + b.height()));
            }
            if (side[1] != null) {
                Rect b = side[1].getBounds();
                int x = (text.getWidth() - b.width()) / 2, y = text.getPaddingTop();
                own.add(new Rect(x, y, x + b.width(), y + b.height()));
            }
        } else if (view instanceof ImageView image && image.getDrawable() != null) {
            RectF bounds = new RectF(image.getDrawable().getBounds());
            image.getImageMatrix().mapRect(bounds);
            bounds.offset(image.getPaddingLeft(), image.getPaddingTop());
            own.add(new Rect(Math.round(bounds.left), Math.round(bounds.top), Math.round(bounds.right), Math.round(bounds.bottom)));
        }
        for (Rect rect : own) {
            if (rect.isEmpty()) continue;
            rect.offset(dx, dy);
            out.add(rect);
        }
        if (view instanceof ViewGroup group && !(view instanceof android.widget.AdapterView))
            for (int i = 0; i < group.getChildCount(); i++) addContent(root, group.getChildAt(i), out);
    }

    /** The text's own extent: its lines, placed by the view's gravity. */
    private static Rect textRect(TextView text) {
        Layout layout = text.getLayout();
        if (layout == null || text.getText().length() == 0 || layout.getLineCount() == 0) return null;
        int top = text.getExtendedPaddingTop();
        int box = text.getHeight() - top - text.getExtendedPaddingBottom();
        int vertical = text.getGravity() & Gravity.VERTICAL_GRAVITY_MASK;
        int offset = vertical == Gravity.BOTTOM ? box - layout.getHeight()
                : vertical == Gravity.CENTER_VERTICAL ? (box - layout.getHeight()) / 2 : 0;
        offset = Math.max(0, offset);
        float left = Float.MAX_VALUE, right = -Float.MAX_VALUE;
        int last = Math.min(layout.getLineCount(), Math.max(1, text.getMaxLines() > 0 ? text.getMaxLines() : 99)) - 1;
        for (int line = 0; line <= last; line++) {
            if (layout.getLineEnd(line) <= layout.getLineStart(line)) continue;
            left = Math.min(left, layout.getLineLeft(line));
            right = Math.max(right, layout.getLineRight(line));
        }
        if (left > right) return null;
        int x = text.getCompoundPaddingLeft() - text.getScrollX();
        return new Rect(x + Math.round(left), top + offset + layout.getLineTop(0),
                x + Math.round(right), top + offset + Math.min(box, layout.getLineBottom(last)));
    }

    private static String kind(View view) {
        if (view instanceof SeekBar) return "slider";
        if (view instanceof CompoundButton) return "toggle";
        if (view instanceof android.widget.EditText) return "field";
        if (view instanceof android.widget.Button) return "button";
        if (view instanceof TextView) return "link";
        if (view instanceof ViewGroup) return "row";
        return "icon";
    }

    private static String describe(View view) {
        String text = view instanceof TextView t ? t.getText().toString().replace('\n', ' ') : "";
        if (text.length() > 40) text = text.substring(0, 40) + "…";
        Object tag = view.getTag();
        CharSequence said = view.getContentDescription();
        return view.getClass().getSimpleName() + (tag instanceof String s ? "[" + s + "]" : "")
                + (text.isEmpty() ? said == null ? "" : " '" + said + "'" : " '" + text + "'");
    }

    /** A picture of the page with one control of each kind shown hovered, for review. */
    private void captureHovered(String label, List<View> samples) throws java.io.IOException {
        if (samples.isEmpty()) return;
        inst.runOnMainSync(() -> {
            for (View view : samples) {
                view.setHovered(true);
                view.refreshDrawableState();
                view.invalidate();
            }
        });
        inst.waitForIdleSync();
        android.os.SystemClock.sleep(250L);
        android.graphics.Bitmap image = inst.getUiAutomation().takeScreenshot();
        inst.runOnMainSync(() -> {
            for (View view : samples) {
                view.setHovered(false);
                view.refreshDrawableState();
            }
        });
        if (image == null) return;
        int width = context.getResources().getDisplayMetrics().widthPixels;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(context.getExternalFilesDir(null), "hover-940-" + label + "-" + width + ".png"))) {
            image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
        } finally {
            image.recycle();
        }
    }
}
