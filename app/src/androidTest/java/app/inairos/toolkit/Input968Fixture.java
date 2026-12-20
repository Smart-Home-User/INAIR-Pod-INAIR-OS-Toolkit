package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.View;
import android.widget.Switch;

import java.lang.reflect.Field;

/**
 * On the Pod screen each switch is
 * the drawn Wireless debugging size, a 34x20 track with a 14 px thumb 3 px inside it, on every tab and in both states.
 * The app's Bluetooth Input settings page keeps the normal app switch.
 */
final class Input968Fixture {
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Input968Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Input968Fixture f = new Input968Fixture(inst);
        SharedPreferences prefs = f.context.getSharedPreferences(BluetoothMouseSettings.STORE, Context.MODE_PRIVATE);
        Object mode = prefs.getAll().get(BluetoothMouseSettings.MODE);
        try {
            f.popup(BluetoothInputMode.TRACKPAD, "trackpad", "bluetooth-mouse-precision", "bluetooth-mouse-hold");
            f.popup(BluetoothInputMode.AIR_MOUSE, "air", "bluetooth-air-touch");
            f.popup(BluetoothInputMode.READER, "reader", "bluetooth-reader-pagekeys");
            f.appPage();
            f.halo();
            f.guideWait();
            f.castTimings();
            f.inairButtons();
        } finally {
            SharedPreferences.Editor p = prefs.edit();
            if (mode instanceof Integer i) p.putInt(BluetoothMouseSettings.MODE, i); else p.remove(BluetoothMouseSettings.MODE);
            p.commit();
        }
        return f.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private static final class FakeHost implements PodBluetoothSettingsPopup.Host {
        volatile int presents;
        volatile byte[] png;
        @Override public boolean current(PodBluetoothSettingsPopup popup) { return true; }
        @Override public void present(PodBluetoothSettingsPopup popup, byte[] bytes) { png = bytes; presents++; }
        @Override public void done(PodBluetoothSettingsPopup popup) { }
        @Override public void grant(PodBluetoothSettingsPopup popup, java.util.function.IntConsumer result) { }
    }

    private static View root(PodBluetoothSettingsPopup popup) throws Exception {
        Field field = PodBluetoothSettingsPopup.class.getDeclaredField("root");
        field.setAccessible(true);
        return (View) field.get(popup);
    }

    private static int[] origin(View view, View root) {
        int x = 0, y = 0;
        for (View v = view; v != root && v != null; v = (View) v.getParent()) {
            x += v.getLeft() - v.getScrollX();
            y += v.getTop() - v.getScrollY();
        }
        return new int[]{x, y};
    }

    /** Number of pixels in r (popup coordinates) close to the given color. */
    private static int count(Bitmap b, Rect r, int color) {
        int n = 0;
        for (int y = Math.max(0, r.top); y < Math.min(b.getHeight(), r.bottom); y++)
            for (int x = Math.max(0, r.left); x < Math.min(b.getWidth(), r.right); x++) {
                int c = b.getPixel(x, y);
                if (Math.abs(Color.red(c) - Color.red(color)) < 30 && Math.abs(Color.green(c) - Color.green(color)) < 30
                        && Math.abs(Color.blue(c) - Color.blue(color)) < 30) n++;
            }
        return n;
    }

    /** 968 code present (checked here, off the main thread: on an older build a missing id would crash the app). */
    private static boolean hasPodSwitch() {
        try {
            PodUi.class.getDeclaredMethod("podSwitch", Switch.class, boolean.class);
            return true;
        } catch (NoSuchMethodException | LinkageError older) {
            return false;
        }
    }

    private void popup(int mode, String name, String... tags) throws Exception {
        check(hasPodSwitch(), "968: the Pod popup uses the Pod switch (no Pod switch in this build)");
        BluetoothMouseSettings.setInputMode(context, mode);
        FakeHost host = new FakeHost();
        PodBluetoothSettingsPopup[] popup = new PodBluetoothSettingsPopup[1];
        inst.runOnMainSync(() -> popup[0] = new PodBluetoothSettingsPopup(context, new Object(), 1L, 1L, false, host));
        try {
            for (int i = 0; i < 40 && host.presents == 0; i++) { inst.waitForIdleSync(); SystemClock.sleep(50L); }
            View root = root(popup[0]);
            for (String tag : tags) {
                // Scroll the row into view and let the popup draw its own frame, as the Pod shows it.
                int before = host.presents;
                inst.runOnMainSync(() -> {
                    View control = root.findViewWithTag(tag);
                    View scroll = root.findViewWithTag("bluetooth-settings-scroll");
                    // To the middle of the round screen (40 px below the scroll's top is under the header once
                    // a tab is long enough to scroll that far, as the Trackpad tab is since 971).
                    int[] at = origin(control, root);
                    scroll.scrollTo(0, Math.max(0, scroll.getScrollY() + at[1] + control.getHeight() / 2 - 208));
                    popup[0].requestRender();
                });
                waitForFrame(host, before);
                boolean[] first = new boolean[1];
                inst.runOnMainSync(() -> first[0] = ((Switch) root.findViewWithTag(tag)).isChecked());
                // Both states, each reached by a tap through the Pod's touch path (the second tap puts it back).
                for (int step = 0; step < 2; step++) {
                    // Started on: the first tap turns it off. Either way the second tap turns it on.
                    if (step == 1 || first[0]) tap(popup[0], root, host, tag);
                    Rect[] r = new Rect[2];
                    int[] info = new int[5];
                    boolean[] state = new boolean[1];
                    String[] trace = new String[1];
                    inst.runOnMainSync(() -> {
                        Switch control = (Switch) root.findViewWithTag(tag);
                        state[0] = control.isChecked();
                        int[] o = origin(control, root);
                        Rect track = new Rect(control.getTrackDrawable().getBounds());
                        Rect thumb = new Rect(control.getThumbDrawable().getBounds());
                        track.offset(o[0], o[1]);
                        thumb.offset(o[0], o[1]);
                        r[0] = track;
                        r[1] = thumb;
                        info[0] = control.getTrackDrawable().getIntrinsicWidth();
                        info[1] = control.getTrackDrawable().getIntrinsicHeight();
                        info[2] = control.getSwitchMinWidth();
                        info[3] = control.getHeight();
                        info[4] = control.getTag(R.id.switch_default_thumb) != null ? 1 : 0;
                        int[] where = origin(control, root);
                        trace[0] = "track@" + System.identityHashCode(control.getTrackDrawable()) + " at " + where[0] + ","
                                + where[1] + " size " + control.getWidth() + "x" + control.getHeight() + " shown "
                                + control.isShown() + " scrollY " + root.findViewWithTag("bluetooth-settings-scroll").getScrollY();
                    });
                    boolean on = state[0];
                    Bitmap[] shot = {BitmapFactory.decodeByteArray(host.png, 0, host.png.length)};
                    String label = name + " " + tag + (on ? " on" : " off") + " after " + (step == 0 && !first[0] ? "opening"
                            : "a tap");
                    check(info[4] == 1, "968: the Pod popup uses the Pod switch: " + label);
                    check(info[0] == 34 && info[1] == 20 && info[2] == 34, "The track is 34x20: " + info[0] + "x" + info[1]
                            + " min " + info[2] + " " + label);
                    check(r[0].width() == 34 && r[0].height() == 20, "...and is drawn 34x20: " + r[0] + " " + label + " ("
                            + trace[0] + ")");
                    // The thumb's bounds are the 14 px dot's width and the track's height (the dot sits 3 px inside).
                    check(r[1].width() == 14 && r[1].height() == 20, "The thumb is 14 px: " + r[1] + " " + label);
                    check(r[1].left >= r[0].left + 3 && r[1].right <= r[0].right - 3, "...3 px inside the track: " + r[1]
                            + " in " + r[0] + " " + label);
                    check(on == (step == 1), "The tap toggled it: " + label);
                    check(on ? r[1].right == r[0].right - 3 : r[1].left == r[0].left + 3, "...at the "
                            + (on ? "right" : "left") + " end: " + r[1] + " in " + r[0] + " " + label);
                    check(info[3] <= 36, "The row stays 36 px: " + info[3] + " " + label);
                    // Nothing of the thumb's color outside the track (the stock thumb overhung it by 3 px above and below).
                    int thumbColor = on ? PodUi.TEXT : PodUi.SWITCH_OFF_THUMB;
                    Rect above = new Rect(r[0].left, r[0].top - 4, r[0].right, r[0].top);
                    Rect below = new Rect(r[0].left, r[0].bottom, r[0].right, r[0].bottom + 4);
                    Rect dot = new Rect(r[1].left + 3, r[1].top + 6, r[1].right - 3, r[1].bottom - 6);
                    check(count(shot[0], dot, thumbColor) >= dot.width() * dot.height() / 2, "The thumb is drawn: " + label);
                    if (on) check(count(shot[0], above, thumbColor) == 0 && count(shot[0], below, thumbColor) == 0,
                            "The thumb stays inside the track: " + label);
                    if (tag.equals(tags[0])) save(shot[0], "input-968-switches-" + name + (on ? "-on" : "-off"));
                }
                if (!first[0]) tap(popup[0], root, host, tag);  // back to how it was
            }
        } finally {
            inst.runOnMainSync(() -> popup[0].close());
        }
    }

    private long tapSequence;

    private void waitForFrame(FakeHost host, int before) {
        for (int i = 0; i < 40 && host.presents <= before; i++) { inst.waitForIdleSync(); SystemClock.sleep(50L); }
        SystemClock.sleep(120L);  // a frame that follows within the popup's 32 ms frame time
        inst.waitForIdleSync();
    }

    /** A tap on a tagged view through the Pod's own touch path (raw frames, as the helper sends them). */
    private void tap(PodBluetoothSettingsPopup popup, View root, FakeHost host, String tag) {
        float[] at = new float[2];
        inst.runOnMainSync(() -> {
            View view = root.findViewWithTag(tag);
            int[] o = origin(view, root);
            at[0] = o[0] + view.getWidth() / 2f;
            at[1] = o[1] + view.getHeight() / 2f;
        });
        int before = host.presents;
        long sequence = ++tapSequence * 2;  // the Pod's touch path ignores frames that don't move forward
        popup.offer(7, sequence, SystemClock.uptimeMillis(), true, false, new int[]{3}, new float[]{at[0]},
                new float[]{at[1]});
        SystemClock.sleep(40L);
        popup.offer(7, sequence + 1, SystemClock.uptimeMillis(), true, false, new int[0], new float[0], new float[0]);
        waitForFrame(host, before);
    }

    /** The app's page is wide: its switches stay the normal app switch. */
    private void appPage() {
        int[] info = new int[3];
        inst.runOnMainSync(() -> {
            BluetoothMouseSettingsPanel panel = new BluetoothMouseSettingsPanel(context, 1.5f, true, true, 0,
                    new BluetoothMouseSettingsPanel.Listener() {
                        @Override public void onChanged(float speed, boolean precision, boolean hold, int smoothing) { }
                        @Override public void onReset() { }
                    });
            int width = PodUi.dp(context, 600);
            panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            Switch control = (Switch) panel.findViewWithTag("bluetooth-mouse-precision");
            info[0] = control.getTag(R.id.switch_default_thumb) != null ? 1 : 0;
            info[1] = control.getTrackDrawable().getIntrinsicWidth();
            info[2] = control.getTrackDrawable().getIntrinsicHeight();
        });
        check(info[0] == 0 && info[1] == PodUi.dp(context, 36) && info[2] == PodUi.dp(context, 14),
                "The app's page keeps the app switch: " + info[0] + " " + info[1] + "x" + info[2]);
    }

    /** Pixels that differ from black in a bitmap's area. */
    private static int lit(Bitmap b, Rect r) {
        int n = 0;
        for (int y = Math.max(0, r.top); y < Math.min(b.getHeight(), r.bottom); y++)
            for (int x = Math.max(0, r.left); x < Math.min(b.getWidth(), r.right); x++)
                if ((b.getPixel(x, y) & 0xFFFFFF) != 0) n++;
        return n;
    }

    /**
     * A soft blue halo around a switch's thumb while it is hovered
     * or focused (enabled only), on the shared Switch style and on the App Drawer menu's drawn switch.
     */
    private void halo() throws Exception {
        String[] failure = {null};
        int[] lit = new int[8];
        Bitmap[][] shots = new Bitmap[2][2];
        inst.runOnMainSync(() -> {
            try {
                Switch control = new Switch(new android.view.ContextThemeWrapper(context, R.style.Theme_INAIROSToolkit));
                control.setText("Slow-speed precision");
                PodUi.styleSwitch(control);
                control.setMinHeight(PodUi.dp(context, 48));
                int width = PodUi.dp(context, 360), height = PodUi.dp(context, 48);
                check(control.getThumbDrawable() instanceof PodUi.HaloThumb, "968: the shared switch style adds the halo");
                PodUi.HaloThumb thumb = (PodUi.HaloThumb) control.getThumbDrawable();
                for (int c = 0; c < 2; c++) {
                    control.setChecked(c == 1);
                    for (int h = 0; h < 2; h++) {
                        control.setHovered(h == 1);
                        control.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
                        control.layout(0, 0, width, height);
                        Bitmap shot = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                        Canvas canvas = new Canvas(shot);
                        canvas.drawColor(Color.BLACK);
                        control.draw(canvas);
                        shots[c][h] = shot;
                        Rect around = new Rect(thumb.getBounds());
                        int reach = PodUi.dp(context, PodUi.SWITCH_HALO_DP);
                        around.inset(-reach, -reach);
                        // Lit pixels around the thumb (the halo lights the black around the track).
                        lit[c * 2 + h] = lit(shot, around);
                        check(thumb.haloShown() == (h == 1), "The halo follows hover: " + (c == 1 ? "on" : "off")
                                + (h == 1 ? " hovered" : " not hovered"));
                    }
                }
                control.setHovered(false);
                control.setEnabled(false);
                control.setHovered(true);
                check(!thumb.haloShown(), "No halo on a disabled switch");
                control.setEnabled(true);
                control.setHovered(false);
                control.refreshDrawableState();
                // Focus (D-pad) shows it too.
                int[] focused = {android.R.attr.state_enabled, android.R.attr.state_focused};
                check(PodUi.haloState(focused) && !PodUi.haloState(new int[]{android.R.attr.state_focused})
                        && !PodUi.haloState(new int[]{android.R.attr.state_enabled}), "Focus shows it; disabled doesn't");
                // The App Drawer menu's drawn switch takes the row's state.
                DrawerMenu.SwitchMark mark = new DrawerMenu.SwitchMark(40, 16, 22, true);
                mark.haloExtra = 3;
                mark.setBounds(10, 10, 50, 32);
                mark.setState(new int[]{android.R.attr.state_enabled, android.R.attr.state_hovered});
                Bitmap hovered = Bitmap.createBitmap(60, 42, Bitmap.Config.ARGB_8888);
                new Canvas(hovered).drawColor(Color.BLACK);
                mark.draw(new Canvas(hovered));
                boolean shown = mark.haloShown();
                mark.setState(new int[]{android.R.attr.state_enabled});
                Bitmap plain = Bitmap.createBitmap(60, 42, Bitmap.Config.ARGB_8888);
                new Canvas(plain).drawColor(Color.BLACK);
                mark.draw(new Canvas(plain));
                check(mark.isStateful() && shown && !mark.haloShown(), "The App Drawer menu's switch shows it on hover");
                Rect ring = new Rect(0, 0, 60, 10);
                lit[4] = lit(hovered, ring);
                lit[5] = lit(plain, ring);
            } catch (AssertionError error) {
                failure[0] = error.getMessage();
            }
        });
        if (failure[0] != null) throw new AssertionError(failure[0]);
        check(lit[1] > lit[0] + 20 && lit[3] > lit[2] + 20, "The halo is drawn around the thumb (off " + lit[0] + "→"
                + lit[1] + ", on " + lit[2] + "→" + lit[3] + ")");
        check(lit[4] > lit[5], "...and around the App Drawer menu's: " + lit[5] + "→" + lit[4]);
        save(shots[0][0], "input-968-halo-off");
        save(shots[0][1], "input-968-halo-off-hovered");
        save(shots[1][0], "input-968-halo-on");
        save(shots[1][1], "input-968-halo-on-hovered");
    }

    /** The glasses automation waits while INAIR's XREAL One 3DoF guide is open (phase 259), for up to 2 minutes. */
    private void guideWait() {
        check(PrivilegedUserService.guideOpen(259, 5_000L), "968: phase 259 (INAIR's 3DoF guide) holds the automation");
        check(!PrivilegedUserService.guideOpen(258, 5_000L), "...258 (Done pressed) doesn't");
        check(!PrivilegedUserService.guideOpen(259, PrivilegedUserService.GUIDE_WAIT_MS),
                "...and 259 stops counting " + PrivilegedUserService.GUIDE_WAIT_MS + " ms after connecting");
        check(PrivilegedUserService.GUIDE_WAIT_MS <= 120_000L, "The guide wait ends before the 3-minute automation window");
        check(PrivilegedUserService.waitCode(PrivilegedUserService.GUIDE_WAIT) == AutomationResults.GUIDE,
                "The guide wait has its own Recent runs reason");
        check(AutomationResults.GUIDE < AutomationResults.REASONS && !AutomationResults.reason(AutomationResults.GUIDE).isEmpty()
                        && AutomationResults.waitedFor(AutomationResults.GUIDE).contains("Done"),
                "...with words: " + AutomationResults.waitedFor(AutomationResults.GUIDE));
    }

    /** The Clock's Cast tap: no up-front idle wait, a fast poll and its own time for the Cast page after the click. */
    private void castTimings() {
        check(PodCastNavigator.POLL_MS <= 50L, "968: the Cast step polls every 50 ms (was 120)");
        check(PodCastNavigator.BUTTON_WAIT_MS >= 3000L && PodCastNavigator.PAGE_WAIT_MS >= 2000L,
                "...gives the button " + PodCastNavigator.BUTTON_WAIT_MS + " ms and the page "
                        + PodCastNavigator.PAGE_WAIT_MS + " ms after the click");
    }

    /** INAIR's Display & Sound and General pages from the INAIR settings card, side by side or stacked. */
    private void inairButtons() throws Exception {
        Class<?> snapshotType = Class.forName("app.inairos.toolkit.InairSettings$Snapshot");
        java.lang.reflect.Method card = SettingsHubActivity.class.getDeclaredMethod("inairSettingsCard", snapshotType,
                boolean.class);
        card.setAccessible(true);
        SettingsHubActivity activity = (SettingsHubActivity) inst.startActivitySync(
                new android.content.Intent(context, SettingsHubActivity.class)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        java.util.List<android.content.Intent> launched = new java.util.concurrent.CopyOnWriteArrayList<>();
        Instrumentation.ActivityMonitor monitor = new Instrumentation.ActivityMonitor() {
            @Override public Instrumentation.ActivityResult onStartActivity(android.content.Intent intent) {
                String action = intent.getAction();
                if (!android.provider.Settings.ACTION_SOUND_SETTINGS.equals(action)
                        && !SettingsHubActivity.INAIR_GENERAL_ACTION.equals(action)) return null;
                launched.add(intent);
                return new Instrumentation.ActivityResult(android.app.Activity.RESULT_CANCELED, null);
            }
        };
        inst.addMonitor(monitor);
        Throwable[] failure = new Throwable[1];
        int[][] geometry = new int[4][];
        try {
            inst.runOnMainSync(() -> {
                try {
                    View withHelper = (View) card.invoke(activity,
                            new InairSettings.Snapshot(3, true, true, false, false, -1), true);
                    View noHelper = (View) card.invoke(activity, null, false);
                    for (View root : new View[]{withHelper, noHelper}) {
                        check(root.findViewWithTag("inair-open-display-sound") instanceof android.widget.Button sound
                                        && SettingsHubActivity.INAIR_SOUND_BUTTON.contentEquals(sound.getText())
                                        && root.findViewWithTag("inair-open-general") instanceof android.widget.Button general
                                        && SettingsHubActivity.INAIR_GENERAL_BUTTON.contentEquals(general.getText()),
                                "968: the INAIR card has Display & Sound and General buttons"
                                        + (root == noHelper ? " (also without Shizuku or Root)" : ""));
                    }
                    int[] widths = {PodUi.dp(context, 600), PodUi.dp(context, 250)};
                    for (int i = 0; i < 2; i++) {
                        withHelper.measure(View.MeasureSpec.makeMeasureSpec(widths[i], View.MeasureSpec.EXACTLY),
                                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                        withHelper.layout(0, 0, withHelper.getMeasuredWidth(), withHelper.getMeasuredHeight());
                        View sound = withHelper.findViewWithTag("inair-open-display-sound");
                        View general = withHelper.findViewWithTag("inair-open-general");
                        geometry[i * 2] = new int[]{sound.getLeft(), sound.getTop(), sound.getWidth(), sound.getHeight()};
                        geometry[i * 2 + 1] = new int[]{general.getLeft(), general.getTop(), general.getWidth(),
                                general.getHeight()};
                    }
                    withHelper.findViewWithTag("inair-open-display-sound").performClick();
                    withHelper.findViewWithTag("inair-open-general").performClick();
                } catch (Throwable error) {
                    failure[0] = error;
                }
            });
            inst.waitForIdleSync();
            if (failure[0] instanceof AssertionError assertion) throw assertion;
            if (failure[0] != null) throw new AssertionError(failure[0]);
            check(geometry[0][1] == geometry[1][1] && geometry[1][0] > geometry[0][0] + geometry[0][2]
                            && Math.abs(geometry[0][2] - geometry[1][2]) <= 1,
                    "Wide: the two buttons sit side by side, equal width");
            check(geometry[2][0] == geometry[3][0] && geometry[3][1] >= geometry[2][1] + geometry[2][3],
                    "Narrow: General goes under Display & Sound");
            check(geometry[0][3] >= PodUi.dp(context, 40), "The buttons stay easy to tap: " + geometry[0][3]);
            check(launched.size() == 2
                            && android.provider.Settings.ACTION_SOUND_SETTINGS.equals(launched.get(0).getAction())
                            && SettingsHubActivity.INAIR_GENERAL_ACTION.equals(launched.get(1).getAction())
                            && "com.android.settings".equals(launched.get(0).getPackage())
                            && "com.android.settings".equals(launched.get(1).getPackage()),
                    "Each button opens its INAIR Settings page: " + launched);
        } finally {
            inst.removeMonitor(monitor);
            inst.runOnMainSync(activity::finish);
        }
        boolean hidden = !InairSettings.supported();
        boolean listed = SettingsSearch.ENTRIES.stream().anyMatch(e -> "INAIR General settings".equals(e.title()));
        check(hidden != listed, "Search lists the INAIR page buttons only on INAIR firmware");
    }

    private void save(Bitmap bitmap, String name) throws java.io.IOException {
        int width = context.getResources().getDisplayMetrics().widthPixels;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(context.getExternalFilesDir(null), name + "-" + width + ".png"))) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}
