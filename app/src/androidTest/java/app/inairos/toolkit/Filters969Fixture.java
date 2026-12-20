package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import java.util.EnumMap;
import java.util.Map;

/**
 * The Automations filters and search apply to the display and 3D cards too. Turned off shows the turned-off
 * ones (and counts them), Gesture mode / Recenter or fullscreen / With a wait / Fan mode by their actions, the app-only
 * filters (layout, position, AI 3D, group) leave them out; a card left alone in its row keeps its half width.
 */
final class Filters969Fixture {
    private static final int ALL = 0, OFF = 1, LAYOUT = 2, POSITION = 3, AI3D = 4, GESTURE = 5, OPEN = 6, WAIT = 7,
            GROUP = 8, CLOSES = 9, FAN = 10;
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Filters969Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Filters969Fixture f = new Filters969Fixture(inst);
        f.model();
        Map<ConnectAutomation.Trigger, ConnectAutomation.Modes> before = new EnumMap<>(ConnectAutomation.Trigger.class);
        for (ConnectAutomation.Trigger trigger : ConnectAutomation.Trigger.values())
            before.put(trigger, ConnectAutomation.modes(f.context, trigger));
        try {
            ConnectAutomation.Rule plain = ConnectAutomation.DEFAULT;
            // Connect: a gesture mode, turned off. 3D starts: Recenter view (Multi-window). 3D ends: gesture + a wait.
            f.check(ConnectAutomation.save(f.context, ConnectAutomation.Trigger.CONNECT, new ConnectAutomation.Modes(
                    plain.withGesture(2).withOn(false), plain.withGesture(2).withOn(false))), "Seed the connect card");
            f.check(ConnectAutomation.save(f.context, ConnectAutomation.Trigger.MODE3D_START, new ConnectAutomation.Modes(
                    plain.withOpen(ConnectAutomation.WINDOW_CONTROLS), plain.withOpen(ConnectAutomation.WINDOW_CONTROLS)
                    .withRecenter(true))), "Seed the 3D start card");
            f.check(ConnectAutomation.save(f.context, ConnectAutomation.Trigger.MODE3D_END, new ConnectAutomation.Modes(
                    plain.withGesture(3).withWait(5), plain.withGesture(3).withWait(5))), "Seed the 3D end card");
            f.page();
        } finally {
            before.forEach((trigger, modes) -> ConnectAutomation.save(f.context, trigger, modes));
        }
        return f.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private void model() {
        ConnectAutomation.Rule plain = ConnectAutomation.DEFAULT;
        ConnectAutomation.Modes gestureOff = new ConnectAutomation.Modes(plain.withGesture(2).withOn(false),
                plain.withGesture(2).withOn(false));
        ConnectAutomation.Modes recenter = new ConnectAutomation.Modes(plain.withOpen(ConnectAutomation.WINDOW_CONTROLS),
                plain.withOpen(ConnectAutomation.WINDOW_CONTROLS).withRecenter(true));
        ConnectAutomation.Modes waited = new ConnectAutomation.Modes(plain.withGesture(3).withWait(5),
                plain.withGesture(3).withWait(5));
        ConnectAutomation.Modes fan = new ConnectAutomation.Modes(plain.withFan(1), plain.withFan(1));
        ConnectAutomation.Modes empty = new ConnectAutomation.Modes(plain, plain);
        check(PerAppAutomationsActivity.triggerMatches(gestureOff, OFF, true, true, false)
                        && !PerAppAutomationsActivity.triggerMatches(recenter, OFF, true, true, false)
                        && !PerAppAutomationsActivity.triggerMatches(empty.withOn(false), OFF, true, true, false),
                "Turned off: a set card that is off (an empty card isn't counted)");
        check(PerAppAutomationsActivity.triggerMatches(gestureOff, GESTURE, true, true, false)
                        && PerAppAutomationsActivity.triggerMatches(waited, GESTURE, true, true, false)
                        && !PerAppAutomationsActivity.triggerMatches(recenter, GESTURE, true, true, false),
                "Gesture mode: cards that set one (on or off)");
        check(PerAppAutomationsActivity.triggerMatches(recenter, OPEN, true, true, false)
                        && !PerAppAutomationsActivity.triggerMatches(recenter, OPEN, true, false, false)
                        && !PerAppAutomationsActivity.triggerMatches(gestureOff, OPEN, true, true, false),
                "Recenter or fullscreen: Recenter view, a Multi-window action");
        check(PerAppAutomationsActivity.triggerMatches(waited, WAIT, true, true, false)
                        && !PerAppAutomationsActivity.triggerMatches(gestureOff, WAIT, true, true, false),
                "With a wait: a card with a wait");
        check(PerAppAutomationsActivity.triggerMatches(fan, FAN, true, true, true)
                        && !PerAppAutomationsActivity.triggerMatches(fan, FAN, true, true, false),
                "Fan mode: a card with a fan mode, on a Pod with a fan");
        for (int filter : new int[]{LAYOUT, POSITION, AI3D, GROUP, CLOSES})
            check(!PerAppAutomationsActivity.triggerMatches(waited, filter, true, true, true)
                            && !PerAppAutomationsActivity.triggerMatches(recenter, filter, true, true, true),
                    "Filter " + filter + " is for app automations only");
        check(PerAppAutomationsActivity.triggerMatches(empty, ALL, true, true, false), "All rules: every card");
    }

    private void page() throws Exception {
        Activity page = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        try {
            View decor = page.getWindow().getDecorView();
            // 1083: one External display card (Connects | Disconnects) and one 3D display mode card (Starts | Ends).
            expect(page, decor, ALL, "", "display mode3d", "All rules shows both cards");
            expect(page, decor, OFF, "", "display", "Turned off shows the turned-off External display card");
            boolean[] heading = new boolean[1];
            inst.runOnMainSync(() -> {
                View display = decor.findViewWithTag("automation-display-heading");
                heading[0] = display != null && display.isShown();
            });
            check(heading[0], "Its heading stays while one of its cards shows");
            // A card left alone keeps its half width in a wide row.
            int[] widths = new int[2];
            inst.runOnMainSync(() -> {
                View card = decor.findViewWithTag("automation-connect-card");
                View row = (View) card.getParent();
                widths[0] = card.getWidth();
                widths[1] = row.getWidth();
            });
            if (widths[1] >= PodUi.dp(context, 640))
                check(widths[0] < widths[1] * 0.6f, "The card alone keeps its half width (" + widths[0] + " of "
                        + widths[1] + ")");
            int offCount = shownCount(decor);
            // The Turned off count follows the card's switch.
            inst.runOnMainSync(() -> ((android.widget.Switch) decor.findViewWithTag("automation-connect-card")
                    .findViewWithTag("automation-connect-switch")).setChecked(true));
            inst.waitForIdleSync();
            check(shownCount(decor) == offCount - 1 && !shown(decor, "automation-connect-card"),
                    "Turning the card on takes it out of Turned off (" + offCount + " -> " + shownCount(decor) + ")");
            inst.runOnMainSync(() -> ((android.widget.Switch) decor.findViewWithTag("automation-connect-card")
                    .findViewWithTag("automation-connect-switch")).setChecked(false));
            inst.waitForIdleSync();
            check(shownCount(decor) == offCount && shown(decor, "automation-connect-card"), "...and back");
            expect(page, decor, GESTURE, "", "display mode3d", "Gesture mode shows the cards that set one");
            expect(page, decor, OPEN, "", "mode3d", "Recenter or fullscreen shows the card with Recenter view");
            expect(page, decor, WAIT, "", "mode3d", "With a wait shows the card with a wait");
            expect(page, decor, LAYOUT, "", "", "Window layout leaves the display cards out");
            expect(page, decor, ALL, "3D", "mode3d", "Searching 3D finds the 3D card");
            expect(page, decor, ALL, "disconnects", "display", "Searching disconnects finds the External display card");
            expect(page, decor, ALL, "", "display mode3d", "Back to every card");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
    }

    private void expect(Activity page, View decor, int filter, String query, String cards, String label) {
        inst.runOnMainSync(() -> {
            try {
                java.lang.reflect.Field field = PerAppAutomationsActivity.class.getDeclaredField("filterMask");
                field.setAccessible(true);
                field.setInt(page, PerAppAutomationsActivity.filterBit(filter));
                ((EditText) readField(page, "search")).setText(query);
                java.lang.reflect.Method update = PerAppAutomationsActivity.class.getDeclaredMethod("updateFilters");
                update.setAccessible(true);
                update.invoke(page);
                java.lang.reflect.Method render = PerAppAutomationsActivity.class.getDeclaredMethod("renderList",
                        boolean.class);
                render.setAccessible(true);
                render.invoke(page, true);
            } catch (ReflectiveOperationException failure) {
                throw new AssertionError(failure);
            }
        });
        inst.waitForIdleSync();
        String got = (shown(decor, "automation-connect-card") ? "display " : "")
                + (shown(decor, "automation-mode3d-card") ? "mode3d " : "");
        check(got.trim().equals(cards), "969: " + label + " (shown: '" + got.trim() + "')");
    }

    private boolean shown(View decor, String tag) {
        boolean[] out = new boolean[1];
        inst.runOnMainSync(() -> {
            View view = decor.findViewWithTag(tag);
            out[0] = view != null && view.isShown();
        });
        return out[0];
    }

    private int shownCount(View decor) {
        String[] text = new String[1];
        inst.runOnMainSync(() -> {
            View count = decor.findViewWithTag("automation-result-count");
            text[0] = count instanceof TextView label ? label.getText().toString() : "";
        });
        String digits = text[0].replaceAll("[^0-9].*$", "");
        return digits.isEmpty() ? -1 : Integer.parseInt(digits);
    }

    private static Object readField(Object target, String name) throws ReflectiveOperationException {
        java.lang.reflect.Field field = PerAppAutomationsActivity.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }
}
