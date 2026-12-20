package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.Switch;

import java.util.ArrayList;
import java.util.List;

/**
 * Real pages with a
 * mouse pointer moved through the activity's own hover path (ToolkitActivity's forced hover), drawn as the window
 * shows them. For each switch or checkbox: the pointer on the toggle shows its cyan ring and leaves its row or card
 * unlit; the pointer elsewhere on a row that only flips the toggle shows the ring too and leaves the row unlit; on a
 * card whose click opens a page, it lights the card and shows no ring.
 */
final class HaloPageFixture {
    private final Instrumentation inst;
    private final Context context;
    private final List<String> report = new ArrayList<>();
    private final List<String> problems = new ArrayList<>();
    private int checks;

    private HaloPageFixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static String run(Instrumentation inst) throws Exception {
        HaloPageFixture f = new HaloPageFixture(inst);
        // As the 940 sweep does: start from a clean stopped controller (an earlier run can leave a "running" state that
        // the main page rightly reconnects); the checks after this one need it stopped.
        if (!ControlOverlayService.isRunning()) {
            AppPreferences.setControllerRequested(f.context, false);
            AppPreferences.setControllerState(f.context, AppPreferences.ControllerState.STOPPED);
        }
        f.page("SettingsHubActivity", "settings");
        f.page("WidgetDeckSettingsActivity", "deck");
        f.page("BluetoothMouseSettingsActivity", "bluetooth");
        f.page("SketchpadSettingsActivity", "sketchpad");
        f.page("MainActivity", "main");
        f.page("PerAppAutomationsActivity", "automations");
        f.page("QrCardSettingsActivity", "qr");
        f.page("PodSettingsActivity", "pod");
        f.menu();
        if (f.checks < 8) throw new AssertionError("Too few toggles reached: " + String.join(" | ", f.report));
        if (f.problems.stream().anyMatch(line -> line.contains("NO RING")))
            throw new AssertionError("969: the switch halo shows its cyan ring on hover: " + String.join(" | ", f.problems));
        if (!f.problems.isEmpty())
            throw new AssertionError("969: hover only on the toggle: " + String.join(" | ", f.problems));
        return f.checks + " toggles: " + String.join(" | ", f.report);
    }

    /** PodUi.CYAN-like (the halo ring), not the blue row highlight or a blue "on" track. */
    private static boolean cyan(int c) {
        return Color.blue(c) > 200 && Color.green(c) > 170 && Color.red(c) < 160 && Color.green(c) - Color.red(c) > 60;
    }

    // Written without 969's own helpers, so the same check runs against 968 (the build it must fail on).
    private static boolean isToggle(View view) {
        return view instanceof Switch || view instanceof android.widget.CheckBox || view instanceof PodUi.HaloSwitch;
    }

    private static View hoverToggleOf(View view) {
        int id = view.getResources().getIdentifier("hover_toggle", "id", view.getContext().getPackageName());
        Object toggle = id == 0 ? null : view.getTag(id);
        return toggle instanceof View target ? target : null;
    }

    private static void collect(View view, List<View> out) {
        if (view == null || !view.isShown()) return;
        if (isToggle(view)) out.add(view);
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), out);
    }

    private static MotionEvent hover(int action, float x, float y) {
        long now = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(now, now, action, x, y, 0);
        event.setSource(InputDevice.SOURCE_MOUSE);
        return event;
    }

    private Bitmap window(Activity page) {
        View decor = page.getWindow().getDecorView();
        Bitmap shot = Bitmap.createBitmap(decor.getWidth(), decor.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(shot);
        canvas.drawColor(Color.BLACK);
        decor.draw(canvas);
        return shot;
    }

    private static Rect inWindow(View view) {
        int[] o = new int[2];
        view.getLocationInWindow(o);
        return new Rect(o[0], o[1], o[0] + view.getWidth(), o[1] + view.getHeight());
    }

    /** Where the toggle itself is drawn: the switch's thumb, the checkbox's box, or the drawn switch. */
    private static float[] toggleCentre(View control) {
        Rect at = inWindow(control);
        Drawable part = control instanceof Switch s ? s.getThumbDrawable()
                : control instanceof CompoundButton b ? b.getButtonDrawable() : null;
        if (part != null && !part.getBounds().isEmpty())
            return new float[]{at.left + part.getBounds().exactCenterX(), at.top + part.getBounds().exactCenterY()};
        return new float[]{at.exactCenterX(), at.exactCenterY()};
    }

    /** The row or card the toggle sits on: a row passing its hover to it, a card holding it, or the toggle itself. */
    private static View holder(View control) {
        View parent = control;
        for (int i = 0; i < 4 && parent.getParent() instanceof View up; i++) {
            parent = up;
            if (hoverToggleOf(parent) == control) return parent;
            if (parent.isClickable() && PodUi.hasHoverState(parent.getBackground())) return parent;
        }
        return control;
    }

    private boolean controllerOn() {
        return ControlOverlayService.isRunning() || AppPreferences.isControllerRequested(context)
                || AppPreferences.getControllerState(context) != AppPreferences.ControllerState.STOPPED;
    }

    private void page(String name, String label) throws Exception {
        boolean before = controllerOn();
        Class<?> type = Class.forName("app.inairos.toolkit." + name);
        Activity page = inst.startActivitySync(new Intent(context, type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        SystemClock.sleep(400L);
        try {
            if ("main".equals(label)) mainCards(page);
            List<View> toggles = new ArrayList<>();
            inst.runOnMainSync(() -> collect(page.getWindow().getDecorView(), toggles));
            int index = 0;
            for (View control : toggles) {
                if (index >= 3) break;  // the first three toggles on each page
                if (!control.isEnabled()) continue;
                // A toggle below the fold is scrolled into view first (with its row).
                inst.runOnMainSync(() -> {
                    View holder = holder(control);
                    holder.requestRectangleOnScreen(new Rect(0, 0, holder.getWidth(), holder.getHeight()), true);
                });
                inst.waitForIdleSync();
                SystemClock.sleep(150L);
                View[] row = new View[1];
                float[][] points = new float[2][];
                Rect[] strip = new Rect[1];
                Rect[] around = new Rect[1];
                int[] size = new int[2];
                inst.runOnMainSync(() -> {
                    row[0] = holder(control);
                    points[0] = toggleCentre(control);
                    Rect r = inWindow(row[0]);
                    // Elsewhere on the row: near its start (the label or icon side), away from the toggle.
                    points[1] = new float[]{r.left + PodUi.dp(context, 12), r.exactCenterY()};
                    // A strip at the row's start edge: its highlight would show there, the halo never reaches it.
                    strip[0] = new Rect(r.left + 1, r.top + r.height() / 4, r.left + PodUi.dp(context, 6),
                            r.bottom - r.height() / 4);
                    int reach = PodUi.dp(context, 30);
                    around[0] = new Rect((int) points[0][0] - reach, (int) points[0][1] - reach,
                            (int) points[0][0] + reach, (int) points[0][1] + reach);
                    size[0] = page.getWindow().getDecorView().getWidth();
                    size[1] = page.getWindow().getDecorView().getHeight();
                });
                // Only toggles inside the window (a list may hold more below the fold).
                if (points[0][1] <= 0 || points[0][1] >= size[1] - PodUi.dp(context, 24) || points[0][0] <= 0
                        || points[0][0] >= size[0]) continue;
                boolean card = row[0] != control && hoverToggleOf(row[0]) != control
                        && PodUi.hasHoverState(row[0].getBackground());
                boolean separateRow = row[0] != control;
                String what = label + "#" + index + " " + (control instanceof CompoundButton b
                        && b.getText() != null && b.getText().length() > 0 ? String.valueOf(b.getText())
                        : control.getClass().getSimpleName()) + (card ? " (card opens a page)"
                        : separateRow ? " (row flips it)" : "");
                Bitmap plain = shot(page, -1, -1);
                for (int at = 0; at < 2; at++) {
                    if (at == 1 && !separateRow && !(control instanceof CompoundButton b && b.getText() != null
                            && b.getText().length() > 0)) continue;  // a bare toggle has nowhere else to point
                    Bitmap hovered = shot(page, points[at][0], points[at][1]);
                    boolean[] state = new boolean[2];
                    inst.runOnMainSync(() -> {
                        state[0] = control.isHovered();
                        state[1] = row[0] != control && row[0].isHovered()
                                && PodUi.hasHoverState(row[0].getBackground());
                    });
                    int ring = count(plain, hovered, around[0], true);
                    int lit = count(plain, hovered, strip[0], false);
                    boolean expectRing = !(card && at == 1);
                    boolean expectLit = card && at == 1;
                    String where = at == 0 ? "on toggle" : "on row";
                    String line = what + " " + where + ": ringPx=" + ring + " rowPx=" + lit + " hovered=" + state[0];
                    report.add(line);
                    if (expectRing && ring < 20) problems.add(line + " NO RING");
                    if (!expectRing && ring >= 20) problems.add(line + " ring on a card's text");
                    if (expectLit && lit == 0) problems.add(line + " the card that opens a page doesn't light up");
                    if (!expectLit && lit > 0) problems.add(line + " the row or card lights up");
                    save(crop(plain, around[0], strip[0]), "halo-page-" + label + "-" + index + "-plain");
                    save(crop(hovered, around[0], strip[0]), "halo-page-" + label + "-" + index + "-" + (at == 0
                            ? "hovered" : "row"));
                    hovered.recycle();
                    checks++;
                }
                plain.recycle();
                index++;
            }
            inst.runOnMainSync(() -> page.dispatchGenericMotionEvent(hover(MotionEvent.ACTION_HOVER_EXIT, 1, 1)));
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
            // A page that turned the controller on (the main page reconnects a requested one) is stopped again.
            if (!before && controllerOn()) {
                ControlOverlayService.stopController(context);
                AppPreferences.setControllerRequested(context, false);
                AppPreferences.setControllerState(context, AppPreferences.ControllerState.STOPPED);
                SystemClock.sleep(500L);
            }
        }
    }

    /**
     * The main page's Widget Deck and Start on boot cards (only flip their switch): checked directly, since the
     * emulator's main page may be in its setup mode with them hidden. No hover face on the card, the card passes its
     * hover to its drawn switch, and the drawn switch shows the cyan ring when hovered.
     */
    private void mainCards(Activity page) throws Exception {
        for (String field : new String[]{"widgetDeckSetting", "bootSetting"}) {
            View[] card = new View[1];
            inst.runOnMainSync(() -> {
                try {
                    java.lang.reflect.Field f = page.getClass().getDeclaredField(field);
                    f.setAccessible(true);
                    card[0] = (View) f.get(page);
                } catch (ReflectiveOperationException missing) {
                    card[0] = null;
                }
            });
            if (card[0] == null) { problems.add("main: no " + field); continue; }
            View[] indicator = new View[1];
            boolean[] face = new boolean[1];
            Bitmap[] shots = new Bitmap[2];
            inst.runOnMainSync(() -> {
                List<View> found = new ArrayList<>();
                collect(card[0], found);
                if (found.isEmpty() && card[0] instanceof ViewGroup group)
                    for (int i = 0; i < group.getChildCount(); i++)
                        if (group.getChildAt(i) instanceof PodUi.HaloSwitch) found.add(group.getChildAt(i));
                indicator[0] = found.isEmpty() ? null : found.get(0);
                face[0] = PodUi.hasHoverState(card[0].getBackground());
                if (indicator[0] == null) return;
                View v = indicator[0];
                int w = Math.max(1, v.getWidth()), h = Math.max(1, v.getHeight());
                if (v.getWidth() == 0) {
                    v.measure(View.MeasureSpec.makeMeasureSpec(PodUi.dp(context, 50), View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(PodUi.dp(context, 48), View.MeasureSpec.EXACTLY));
                    v.layout(0, 0, v.getMeasuredWidth(), v.getMeasuredHeight());
                    w = v.getWidth();
                    h = v.getHeight();
                }
                for (int s = 0; s < 2; s++) {
                    v.setHovered(s == 1);
                    shots[s] = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                    Canvas canvas = new Canvas(shots[s]);
                    canvas.drawColor(Color.BLACK);
                    v.draw(canvas);
                }
                v.setHovered(false);
            });
            String line = "main " + field;
            if (indicator[0] == null) { problems.add(line + ": no drawn switch"); continue; }
            int ring = count(shots[0], shots[1], new Rect(0, 0, shots[0].getWidth(), shots[0].getHeight()), true);
            boolean passes = hoverToggleOf(card[0]) == indicator[0];
            line += ": cardLights=" + face[0] + " passesToSwitch=" + passes + " ringPx=" + ring;
            report.add(line);
            if (face[0]) problems.add(line + " the card only flips its switch but lights up");
            if (!passes) problems.add(line + " the card doesn't pass its hover to its switch");
            if (ring < 20) problems.add(line + " NO RING");
            save(shots[1], "halo-page-main-" + field + "-hovered");
            checks++;
        }
    }

    /**
     * The App Drawer's and main search's menus: a switch row, a box row and the setting card show only their switch's
     * or box's halo when pointed at; a row that runs an action or opens a menu lights up.
     */
    private void menu() throws Exception {
        Activity page = inst.startActivitySync(new Intent(context, BackupRestoreActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        SystemClock.sleep(300L);
        try {
            String[] labels = {"Option row", "Check row", "Setting card", "Normal row", "Status row"};
            inst.runOnMainSync(() -> {
                View anchor = page.findViewById(android.R.id.content);
                DrawerMenu.show(page, anchor, null, "Hover test", java.util.List.of(
                        DrawerMenu.Row.option(labels[0], true, () -> {}),
                        DrawerMenu.Row.check(labels[1], false, () -> {}),
                        DrawerMenu.Row.of(labels[3], () -> {}),
                        DrawerMenu.Row.status(labels[4], true, () -> {}),
                        DrawerMenu.Row.setting(labels[2], null, false, () -> {})), null);
            });
            inst.waitForIdleSync();
            SystemClock.sleep(300L);
            for (int i = 0; i < labels.length; i++) {
                android.widget.TextView[] row = new android.widget.TextView[1];
                String text = labels[i];
                inst.runOnMainSync(() -> row[0] = find(page.getWindow().getDecorView(), text));
                if (row[0] == null) { problems.add("menu: no row '" + text + "'"); continue; }
                boolean toggle = i <= 2;
                Rect[] area = new Rect[2];
                float[] at = new float[2];
                inst.runOnMainSync(() -> {
                    Rect r = inWindow(row[0]);
                    at[0] = r.left + PodUi.dp(context, 24);
                    at[1] = r.exactCenterY();
                    area[0] = new Rect(r.left + 1, r.top + r.height() / 4, r.left + PodUi.dp(context, 6),
                            r.bottom - r.height() / 4);
                    area[1] = new Rect(r.right - PodUi.dp(context, 70), r.top, r.right, r.bottom);
                });
                Bitmap plain = shot(page, -1, -1);
                Bitmap hovered = shot(page, at[0], at[1]);
                int lit = count(plain, hovered, area[0], false), ring = count(plain, hovered, area[1], true);
                String line = "menu '" + text + "': rowPx=" + lit + " ringPx=" + ring;
                report.add(line);
                if (toggle && lit > 0) problems.add(line + " the toggle row lights up");
                if (toggle && ring < 12) problems.add(line + " NO RING");
                if (!toggle && lit == 0) problems.add(line + " the row that runs an action doesn't light up");
                save(crop(hovered, area[1], area[0]), "halo-page-menu-" + i + "-row");
                plain.recycle();
                hovered.recycle();
                checks++;
            }
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
    }

    private static android.widget.TextView find(View view, String text) {
        if (view instanceof android.widget.TextView t && t.isShown() && text.contentEquals(t.getText())) return t;
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) {
                android.widget.TextView found = find(group.getChildAt(i), text);
                if (found != null) return found;
            }
        return null;
    }

    /** The window with the pointer at (x, y), or away from everything (x < 0). */
    private Bitmap shot(Activity page, float x, float y) {
        inst.runOnMainSync(() -> page.dispatchGenericMotionEvent(hover(MotionEvent.ACTION_HOVER_EXIT, 1, 1)));
        inst.waitForIdleSync();
        if (x >= 0) {
            inst.runOnMainSync(() -> {
                page.dispatchGenericMotionEvent(hover(MotionEvent.ACTION_HOVER_ENTER, x, y));
                page.dispatchGenericMotionEvent(hover(MotionEvent.ACTION_HOVER_MOVE, x, y));
            });
            inst.waitForIdleSync();
        }
        Bitmap[] shot = new Bitmap[1];
        inst.runOnMainSync(() -> shot[0] = window(page));
        return shot[0];
    }

    /** New cyan pixels ({@code cyanOnly}), or any changed pixels, inside an area. */
    private static int count(Bitmap before, Bitmap after, Rect area, boolean cyanOnly) {
        Rect clip = new Rect(area);
        if (!clip.intersect(0, 0, before.getWidth(), before.getHeight())) return 0;
        int n = 0;
        for (int y = clip.top; y < clip.bottom; y++)
            for (int x = clip.left; x < clip.right; x++) {
                int b = before.getPixel(x, y), a = after.getPixel(x, y);
                if (cyanOnly ? cyan(a) && !cyan(b) : a != b) n++;
            }
        return n;
    }

    /** The toggle's surroundings and the row's start edge, side by side, for review. */
    private static Bitmap crop(Bitmap shot, Rect around, Rect strip) {
        Rect a = new Rect(around), s = new Rect(strip.left - 20, strip.top - 20, strip.right + 60, strip.bottom + 20);
        if (!a.intersect(0, 0, shot.getWidth(), shot.getHeight())) a.setEmpty();
        if (!s.intersect(0, 0, shot.getWidth(), shot.getHeight())) s.setEmpty();
        Bitmap out = Bitmap.createBitmap(Math.max(1, a.width() + s.width() + 8), Math.max(1, Math.max(a.height(),
                s.height())), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        canvas.drawColor(Color.DKGRAY);
        if (!s.isEmpty()) canvas.drawBitmap(shot, s, new Rect(0, 0, s.width(), s.height()), null);
        if (!a.isEmpty()) canvas.drawBitmap(shot, a, new Rect(s.width() + 8, 0, s.width() + 8 + a.width(),
                a.height()), null);
        return out;
    }

    private void save(Bitmap bitmap, String name) throws java.io.IOException {
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(context.getExternalFilesDir(null), name + ".png"))) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}
