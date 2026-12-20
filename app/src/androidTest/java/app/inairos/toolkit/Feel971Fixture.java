package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Scroll speed and direction for the
 * Bluetooth trackpad, Air mouse and the Pod's Scroll/Reader; extra acceleration for both trackpads; Air mouse's
 * acceleration strength, smoothing, invert and hold to drag; the Pod Trackpad's two fingers as a mouse wheel; and
 * Center's wording (the window, then the view).
 */
final class Feel971Fixture {
    private static final String[] STORES = {BluetoothMouseSettings.STORE, "toolkit_trackpad", ScrollSettings.STORE};
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Feel971Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Feel971Fixture f = new Feel971Fixture(inst);
        Map<String, Map<String, ?>> kept = new HashMap<>();
        for (String store : STORES) kept.put(store, new HashMap<>(f.prefs(store).getAll()));
        try {
            for (String store : STORES) f.prefs(store).edit().clear().commit();
            f.airMath();
            f.airEngine();
            f.pointerFeel();
            f.bluetoothScroll();
            f.podScroll();
            f.podWheel();
            f.settings();
            f.backupAndSearch();
            f.wording();
            f.podPopup();
            f.panels();
            f.gestureGear();
        } finally {
            CircularGestureView.setScrollFeel(ScrollSettings.DEFAULT_SPEED, ScrollSettings.DEFAULT_NATURAL);
            for (String store : STORES) {
                SharedPreferences.Editor edit = f.prefs(store).edit().clear();
                for (Map.Entry<String, ?> entry : kept.get(store).entrySet()) {
                    Object value = entry.getValue();
                    if (value instanceof Boolean b) edit.putBoolean(entry.getKey(), b);
                    else if (value instanceof Integer i) edit.putInt(entry.getKey(), i);
                    else if (value instanceof Float x) edit.putFloat(entry.getKey(), x);
                    else if (value instanceof Long l) edit.putLong(entry.getKey(), l);
                    else if (value instanceof String s) edit.putString(entry.getKey(), s);
                }
                edit.commit();
            }
        }
        return f.checks;
    }

    private SharedPreferences prefs(String store) { return context.getSharedPreferences(store, Context.MODE_PRIVATE); }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private static boolean near(float a, float b) { return Math.abs(a - b) < .01f; }

    // ---- Air mouse: acceleration strength and the wheel ----

    private void airMath() {
        float rate = 2.025f, dt = 1f;  // 2 rad/s past the dead zone: the acceleration's full range
        float plain = BluetoothAirMouse.counts(rate, dt, 1f, 0f), today = BluetoothAirMouse.counts(rate, dt, 1f);
        check(near(plain, 2f * BluetoothAirMouse.BASE_GAIN), "Acceleration Off moves the cursor 1:1 with the turn");
        check(near(today, 2f * plain), "The default strength is 962–970's up to 2×");
        check(near(BluetoothAirMouse.counts(rate, dt, 1f, 2f), 3f * plain), "The top strength is up to 3×");
        check(near(BluetoothAirMouse.counts(rate, dt, 1f, 1f), today), "Strength 1 equals the old 3-argument math");
        check(near(BluetoothAirMouse.maxMultiplier(0f), 1f) && near(BluetoothAirMouse.maxMultiplier(1f), 2f)
                && near(BluetoothAirMouse.maxMultiplier(2f), 3f) && near(BluetoothAirMouse.maxMultiplier(9f), 3f),
                "The label's multiplier, clamped");
        check(near(BluetoothAirMouse.wheelFor(24f, 1f, false), -2f), "Traditional: two fingers down scroll down");
        check(near(BluetoothAirMouse.wheelFor(24f, 1f, true), 2f), "Natural: the content follows the fingers");
        check(near(BluetoothAirMouse.wheelFor(24f, 2f, false), -4f) && near(BluetoothAirMouse.wheelFor(24f, 9f, false), -6f),
                "Scroll speed scales the wheel (0.5–3)");
    }

    /** One finger down at t, the Pod turning right at {@code rate} rad/s from {@code from} to {@code to}. */
    private static void turn(BluetoothAirMouse air, float rate, long from, long to) {
        for (long t = from; t <= to; t += 8) air.motion(rate, 0f, .008f, t);
    }

    private void airEngine() {
        List<int[]> reports = new ArrayList<>();
        int[] holds = {0};
        BluetoothAirMouse air = new BluetoothAirMouse((b, dx, dy, w) -> { reports.add(new int[]{b, dx, dy, w}); return true; },
                () -> holds[0]++);
        air.configure(new BluetoothAirMouse.Feel(1.5f, false, 1f, 0, false, false, true, 1f, false));
        long t = 100_000L;
        // Hold still: it vibrates at 500 ms, then turning the Pod drags.
        air.frame(t, new int[]{1}, new float[]{208f}, new float[]{220f});
        turn(air, 0f, t + 8, t + 520);
        check(holds[0] == 1 && reports.isEmpty(), "Resting a finger 500 ms vibrates once; nothing is sent yet");
        turn(air, 1f, t + 528, t + 700);
        check(!reports.isEmpty() && reports.get(0)[0] == 1 && reports.get(0)[1] == 0 && reports.get(0)[2] == 0,
                "Turning after the vibration presses the button where you held (the start push dropped)");
        boolean dragged = false;
        for (int i = 1; i < reports.size(); i++) dragged |= reports.get(i)[0] == 1 && reports.get(i)[1] > 0;
        check(dragged, "The Pod's turn moves the cursor with the button down (a drag)");
        air.frame(t + 720, new int[0], new float[0], new float[0]);
        int[] last = reports.get(reports.size() - 1);
        check(last[0] == 0 && last[1] == 0 && last[2] == 0, "Lifting lets go of the button");
        // Hold and lift without turning: right-click.
        reports.clear();
        t += 5000;
        air.frame(t, new int[]{1}, new float[]{208f}, new float[]{220f});
        turn(air, 0f, t + 8, t + 600);
        air.frame(t + 610, new int[0], new float[0], new float[0]);
        check(reports.size() == 2 && reports.get(0)[0] == 2 && reports.get(1)[0] == 0,
                "A hold that wasn't moved right-clicks, as on the trackpad");
        // Aiming with a finger down: the held-back movement is sent and no hold arms.
        reports.clear();
        holds[0] = 0;
        t += 5000;
        air.frame(t, new int[]{1}, new float[]{208f}, new float[]{220f});
        turn(air, 1f, t + 160, t + 300);
        int sent = 0;
        for (int[] r : reports) { sent += r[1]; check(r[0] == 0, "Aiming never presses the button"); }
        turn(air, 0f, t + 308, t + 800);
        air.frame(t + 810, new int[0], new float[0], new float[0]);
        check(sent > BluetoothAirMouse.HOLD_ALLOWANCE && holds[0] == 0, "Aiming: the movement goes out and no hold arms");
        // Hold to drag off: a long rest does nothing (962–970).
        reports.clear();
        air.configure(BluetoothAirMouse.Feel.basic(1.5f, false));
        t += 5000;
        air.frame(t, new int[]{1}, new float[]{208f}, new float[]{220f});
        turn(air, 0f, t + 8, t + 700);
        air.frame(t + 710, new int[0], new float[0], new float[0]);
        check(reports.isEmpty(), "With hold to drag off, a long rest does nothing");
        // A quick tap still clicks with hold to drag on.
        air.configure(new BluetoothAirMouse.Feel(1.5f, false, 1f, 0, false, false, true, 1f, false));
        reports.clear();
        t += 5000;
        air.frame(t, new int[]{1}, new float[]{208f}, new float[]{220f});
        air.frame(t + 90, new int[0], new float[0], new float[0]);
        check(reports.size() == 2 && reports.get(0)[0] == 1, "A quick tap still clicks");
        // Invert left/right, and two-finger natural scrolling.
        reports.clear();
        air.configure(new BluetoothAirMouse.Feel(1.5f, false, 1f, 0, true, false, false, 1f, true));
        turn(air, 1f, t + 2000, t + 2100);
        int x = 0;
        for (int[] r : reports) x += r[1];
        check(x < 0, "Invert left and right: turning right moves the cursor left");
        reports.clear();
        t += 5000;
        air.frame(t, new int[]{1, 2}, new float[]{190f, 230f}, new float[]{200f, 200f});
        air.frame(t + 40, new int[]{1, 2}, new float[]{190f, 230f}, new float[]{230f, 230f});
        air.frame(t + 80, new int[]{1, 2}, new float[]{190f, 230f}, new float[]{260f, 260f});
        air.frame(t + 400, new int[0], new float[0], new float[0]);
        int wheel = 0;
        for (int[] r : reports) wheel += r[3];
        check(wheel >= 3, "Natural scrolling: two fingers down send a positive wheel: " + wheel);
        // Smoothing: a sudden turn starts slower when smoothed.
        List<int[]> raw = new ArrayList<>(), smooth = new ArrayList<>();
        BluetoothAirMouse a = new BluetoothAirMouse((b, dx, dy, w) -> raw.add(new int[]{dx}) || true);
        BluetoothAirMouse s = new BluetoothAirMouse((b, dx, dy, w) -> smooth.add(new int[]{dx}) || true);
        s.configure(new BluetoothAirMouse.Feel(1.5f, false, 1f, 3, false, false, false, 1f, false));
        turn(a, 2f, 1000, 1040);
        turn(s, 2f, 1000, 1040);
        int rawSum = 0, smoothSum = 0;
        for (int[] r : raw) rawSum += r[0];
        for (int[] r : smooth) smoothSum += r[0];
        check(smoothSum < rawSum && smoothSum > 0, "High smoothing eases a sudden turn in: " + smoothSum + " < " + rawSum);
    }

    // ---- Extra acceleration ----

    private void pointerFeel() {
        check(near(TrackpadPointerFeel.extraGain(100f, 2f), 1f) && near(TrackpadPointerFeel.extraGain(5000f, 0f), 1f),
                "Slow movement and Off keep their gain");
        check(near(TrackpadPointerFeel.extraGain(900f, 1f), 2f) && near(TrackpadPointerFeel.extraGain(2000f, 2f), 3f),
                "Fast swipes go up to 1 + strength");
        float mid = TrackpadPointerFeel.extraGain(520f, 1f);
        check(mid > 1f && mid < 2f, "It rises smoothly in between");
        check("Off".equals(TrackpadPointerFeel.extraLabel(0f)) && "Up to 1.5×".equals(TrackpadPointerFeel.extraLabel(.5f))
                && "Up to 3×".equals(TrackpadPointerFeel.extraLabel(2f)) && "Up to 2.25×".equals(TrackpadPointerFeel.extraLabel(1.25f)),
                "The labels");
        TrackpadPointerFeel feel = new TrackpadPointerFeel();
        feel.setFeel(1f, false);
        float out = 0f;
        for (int i = 0; i < 12; i++) if (feel.apply(10f, 0f, 1000L + i * 8L)) out += feel.x();
        check(out > 120f * 1.5f, "Without precision, extra acceleration still speeds a fast swipe: " + out);
        TrackpadPointerFeel plain = new TrackpadPointerFeel();
        float before = 0f;
        for (int i = 0; i < 12; i++) if (plain.apply(10f, 0f, 1000L + i * 8L)) before += plain.x();
        check(before < out, "Off (precision only) moves less than with extra acceleration");
    }

    // ---- The Bluetooth trackpad's two-finger scroll ----

    private int bluetoothWheel(float speed, boolean natural) {
        int[] wheel = {0};
        BluetoothMouseMotion motion = new BluetoothMouseMotion((b, dx, dy, w) -> { wheel[0] += w; return true; });
        motion.configureFeel(speed, natural, 0f);
        motion.beginEpoch(1);
        long t = 1000L;
        int seq = 0;
        motion.frame(1, seq++, t, true, new int[0], new float[0], new float[0]);
        for (int i = 0; i <= 10; i++)
            motion.frame(1, seq++, t + 10 + i * 10, true, new int[]{1, 2}, new float[]{180f, 240f},
                    new float[]{150f + i * 10f, 150f + i * 10f});
        motion.frame(1, seq, t + 200, true, new int[0], new float[0], new float[0]);
        return wheel[0];
    }

    private void bluetoothScroll() {
        int traditional = bluetoothWheel(1f, false), natural = bluetoothWheel(1f, true), fast = bluetoothWheel(2f, false);
        check(traditional < 0, "Bluetooth trackpad: traditional (default) two fingers down scroll down: " + traditional);
        check(natural > 0, "Natural scrolling flips it: " + natural);
        check(fast <= traditional * 1.7f, "Scroll speed 2× scrolls about twice as far: " + fast + " vs " + traditional);
    }

    // ---- The Pod's Scroll and Reader ----

    private void podScroll() {
        CircularGestureView.setScrollFeel(1f, true);
        check(near(CircularGestureView.scrollFactor(), 1f), "Natural at 1× keeps 962–970's scrolling");
        CircularGestureView.setScrollFeel(2f, false);
        check(near(CircularGestureView.scrollFactor(), -2f), "Off flips the direction; speed scales it");
        CircularGestureView.setScrollFeel(9f, true);
        check(near(CircularGestureView.scrollFactor(), ScrollSettings.MAX_SPEED), "Speed is clamped to 3×");
        CircularGestureView.setScrollFeel(ScrollSettings.DEFAULT_SPEED, ScrollSettings.DEFAULT_NATURAL);
    }

    /** Two fingers sliding down 100 units on the Pod Trackpad: {wheel vertical sum, live swipe calls, right-clicks}. */
    private int[] podSlide(boolean wheelMode, float distance) {
        int[] out = new int[3];
        TrackpadMotion motion = new TrackpadMotion(new TrackpadMotion.Output() {
            @Override public void move(int x, int y) {}
            @Override public void click(int button) { if (button == 2) out[2]++; }
            @Override public boolean liveSwipes() { return true; }
            @Override public void liveSwipe(int action, float x, float y, long time) { out[1]++; }
            @Override public void wheel(int horizontal, int vertical) { out[0] += vertical; }
        });
        motion.configure(2f, true, true);
        motion.configureFeel(0f, wheelMode);
        long t = 5000L;
        motion.frame(new int[0], new float[0], new float[0], t - 50L, false);  // configure blocks until an all-up
        int steps = 10;
        for (int i = 0; i <= steps; i++)
            motion.frame(new int[]{1, 2}, new float[]{180f, 240f},
                    new float[]{150f + i * distance / steps, 150f + i * distance / steps}, t + i * 10L, false);
        motion.frame(new int[0], new float[0], new float[0], t + 200L, false);
        return out;
    }

    private void podWheel() {
        int[] wheel = podSlide(true, 100f);
        check(wheel[0] >= 2 && wheel[1] == 0, "Wheel mode: two fingers down send wheel steps (natural: up) and no swipe: "
                + wheel[0]);
        int[] drag = podSlide(false, 100f);
        check(drag[0] == 0 && drag[1] > 0, "Off (default): two fingers drag the content as before");
        int[] tap = podSlide(true, 0f);
        check(tap[0] == 0 && tap[2] == 1, "A two-finger tap still right-clicks in wheel mode");
        CircularGestureView.setScrollFeel(1f, false);
        int[] reversed = podSlide(true, 100f);
        check(reversed[0] <= -2, "Wheel mode follows Scroll's direction: " + reversed[0]);
        CircularGestureView.setScrollFeel(ScrollSettings.DEFAULT_SPEED, ScrollSettings.DEFAULT_NATURAL);
    }

    // ---- Settings ----

    private void settings() {
        check(near(BluetoothMouseSettings.scrollSpeed(context), 1f) && !BluetoothMouseSettings.naturalScroll(context)
                && near(BluetoothMouseSettings.extraAcceleration(context), 0f), "Bluetooth trackpad defaults: today's feel");
        check(near(BluetoothMouseSettings.airAcceleration(context), 1f) && BluetoothMouseSettings.airSmoothing(context) == 0
                && !BluetoothMouseSettings.airInvertX(context) && !BluetoothMouseSettings.airInvertY(context)
                && BluetoothMouseSettings.airHold(context) && !BluetoothMouseSettings.airNaturalScroll(context),
                "Air mouse defaults: up to 2×, no extra smoothing, not inverted, hold to drag on, traditional scrolling");
        BluetoothMouseSettings.saveAirFeel(context, 9f, 7, true, true, false, .1f, true);
        BluetoothAirMouse.Feel feel = BluetoothMouseSettings.airFeel(context);
        check(near(feel.acceleration, 2f) && feel.smoothing == 0 && feel.invertX && feel.invertY && !feel.holdToDrag
                && near(feel.scrollSpeed, .5f) && feel.naturalScroll, "Saved Air mouse values are clamped and read back");
        BluetoothMouseSettings.resetAir(context);
        check(BluetoothMouseSettings.airHold(context) && !BluetoothMouseSettings.airInvertX(context)
                && near(BluetoothMouseSettings.airAcceleration(context), 1f), "Reset Air mouse defaults clears them");
        BluetoothMouseSettings.saveScroll(context, 2f, true);
        BluetoothMouseSettings.saveExtraAcceleration(context, 1f);
        BluetoothMouseSettings.reset(context);
        check(near(BluetoothMouseSettings.scrollSpeed(context), 1f) && !BluetoothMouseSettings.naturalScroll(context)
                && near(BluetoothMouseSettings.extraAcceleration(context), 0f), "Reset trackpad defaults clears them");
        check(near(ScrollSettings.speed(context), 1f) && ScrollSettings.natural(context) && ScrollSettings.isDefault(context),
                "Scroll defaults: 1× and natural (962–970)");
        ScrollSettings.save(context, 2.5f, false);
        check(near(ScrollSettings.speed(context), 2.5f) && !ScrollSettings.natural(context), "Scroll saves");
        ScrollSettings.reset(context);
        check(ScrollSettings.isDefault(context), "Scroll's reset");
        check(near(TrackpadSettings.extraAcceleration(context), 0f) && !TrackpadSettings.twoFingerWheel(context),
                "Pod Trackpad defaults: no extra acceleration, two fingers drag the content");
        TrackpadSettings.saveFeel(context, 5f, true);
        check(near(TrackpadSettings.extraAcceleration(context), 2f) && TrackpadSettings.twoFingerWheel(context),
                "Pod Trackpad values save (clamped)");
        TrackpadSettings.saveFeel(context, 0f, false);
    }

    private void backupAndSearch() throws Exception {
        Field specsField = SettingsBackup.class.getDeclaredField("SPECS");
        specsField.setAccessible(true);
        Map<?, ?> specs = (Map<?, ?>) specsField.get(null);
        for (String id : new String[]{
                BluetoothMouseSettings.STORE + "/" + BluetoothMouseSettings.SCROLL_SPEED,
                BluetoothMouseSettings.STORE + "/" + BluetoothMouseSettings.NATURAL,
                BluetoothMouseSettings.STORE + "/" + BluetoothMouseSettings.EXTRA,
                BluetoothMouseSettings.STORE + "/" + BluetoothMouseSettings.AIR_SCROLL_SPEED,
                BluetoothMouseSettings.STORE + "/" + BluetoothMouseSettings.AIR_NATURAL,
                BluetoothMouseSettings.STORE + "/" + BluetoothMouseSettings.AIR_ACCEL,
                BluetoothMouseSettings.STORE + "/" + BluetoothMouseSettings.AIR_SMOOTHING,
                BluetoothMouseSettings.STORE + "/" + BluetoothMouseSettings.AIR_INVERT_X,
                BluetoothMouseSettings.STORE + "/" + BluetoothMouseSettings.AIR_INVERT_Y,
                BluetoothMouseSettings.STORE + "/" + BluetoothMouseSettings.AIR_HOLD,
                "toolkit_trackpad/" + TrackpadSettings.EXTRA, "toolkit_trackpad/" + TrackpadSettings.TWO_FINGER_WHEEL,
                ScrollSettings.STORE + "/" + ScrollSettings.KEY_SPEED, ScrollSettings.STORE + "/" + ScrollSettings.KEY_NATURAL})
            check(specs.containsKey(id), "Backups keep " + id);
        Method validate = SettingsBackup.class.getDeclaredMethod("validate", Map.class);
        validate.setAccessible(true);
        String accel = BluetoothMouseSettings.STORE + "/" + BluetoothMouseSettings.AIR_ACCEL;
        Map<String, Object> zero = new HashMap<>();
        zero.put(accel, 0f);
        validate.invoke(null, zero);
        checks++;  // Acceleration Off (0) restores
        Map<String, Object> high = new HashMap<>();
        high.put(accel, 2.5f);
        boolean refused = false;
        try { validate.invoke(null, high); } catch (InvocationTargetException expected) { refused = true; }
        check(refused, "An acceleration over 2 is refused");
        Map<String, Object> smoothing = new HashMap<>();
        smoothing.put(BluetoothMouseSettings.STORE + "/" + BluetoothMouseSettings.AIR_SMOOTHING, 4);
        refused = false;
        try { validate.invoke(null, smoothing); } catch (InvocationTargetException expected) { refused = true; }
        check(refused, "A smoothing level over High is refused");
        for (String title : new String[]{ScrollSettingsPanel.TITLE, "Trackpad fast swipe acceleration",
                "Trackpad two-finger mouse wheel", "Bluetooth Input scroll speed & direction",
                "Bluetooth Input fast swipe acceleration", "Air mouse acceleration", "Air mouse smoothing",
                "Air mouse hold to drag", "Air mouse invert"}) {
            boolean found = false;
            for (SettingsSearch.Entry entry : SettingsSearch.ENTRIES) found |= title.equals(entry.title());
            check(found && !AllSettingsCatalog.DESCRIPTIONS.getOrDefault(title, "").isEmpty(),
                    "Search and All settings list " + title);
        }
        check("Up to 2×".equals(AllSettingsCatalog.VALUES.get("Air mouse acceleration").current().apply(context)),
                "All settings shows Air mouse acceleration's value");
    }

    private void wording() {
        check(WindowPositionRules.HINT_CENTER.startsWith("Moves the app's window to the middle of the row")
                        && WindowPositionRules.HINT_CENTER.contains("centers the view in front of you")
                        && WindowPositionRules.ACTION_DETAIL_CENTER.startsWith("Moves the focused window to the middle"),
                "971: Center says it moves the window and centers the view");
    }

    // ---- The settings pages ----

    /** A label's text with the reading text's no-break spaces as spaces. */
    private static String text(View view) { return ((TextView) view).getText().toString().replace('\u00a0', ' '); }

    private View tagged(View root, String tag) {
        View view = root.findViewWithTag(tag);
        if (view == null) throw new AssertionError("Missing " + tag);
        return view;
    }

    private void render(View view, int widthPx, String name) {
        int spec = View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY);
        view.measure(spec, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
        Bitmap shot = Bitmap.createBitmap(Math.max(1, view.getWidth()), Math.max(1, view.getHeight()), Bitmap.Config.ARGB_8888);
        shot.eraseColor(android.graphics.Color.rgb(16, 16, 18));
        view.draw(new Canvas(shot));
        int width = context.getResources().getDisplayMetrics().widthPixels;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(context.getExternalFilesDir(null), name + "-" + width + ".png"))) {
            shot.compress(Bitmap.CompressFormat.PNG, 100, out);
        } catch (java.io.IOException ignored) {
            // the picture is only for review
        }
    }

    private void panels() {
        int width = context.getResources().getDisplayMetrics().widthPixels;
        int[] feelCalls = {0};
        Throwable[] failed = new Throwable[1];
        inst.runOnMainSync(() -> { try { panelChecks(width, feelCalls); } catch (Throwable e) { failed[0] = e; } });
        if (failed[0] instanceof AssertionError a) throw a;
        if (failed[0] != null) throw new AssertionError(failed[0]);
    }

    private void panelChecks(int width, int[] feelCalls) {
        {
            BluetoothMouseSettingsPanel.Listener listener = new BluetoothMouseSettingsPanel.Listener() {
                @Override public void onChanged(float speed, boolean precision, boolean hold, int smoothing) {}
                @Override public void onReset() { BluetoothMouseSettings.reset(context); }
                @Override public void onAirReset() { BluetoothMouseSettings.resetAir(context); }
                @Override public void onFeelChanged() { feelCalls[0]++; }
            };
            BluetoothMouseSettingsPanel both = new BluetoothMouseSettingsPanel(context, BluetoothMouseSettingsPanel.BOTH,
                    2f, true, true, TrackpadPointerPacing.OFF, 1.5f, false, listener);
            render(both, Math.min(width, PodUi.dp(context, 560)), "feel-971-bluetooth");
            for (String tag : new String[]{"bluetooth-mouse-extra", "bluetooth-mouse-scroll", "bluetooth-mouse-natural",
                    "bluetooth-air-accel", "bluetooth-air-smoothing", "bluetooth-air-hold", "bluetooth-air-invert-x",
                    "bluetooth-air-invert-y", "bluetooth-air-scroll", "bluetooth-air-natural"})
                tagged(both, tag);
            check(true, "Every new Bluetooth Input control is on the app's page");
            check("Acceleration · Up to 2× (Default)".equals(text((TextView) tagged(both, "bluetooth-air-accel-label"))),
                    "Air mouse acceleration's label");
            check("Fast swipe acceleration · Off (Default)".equals(text((TextView) tagged(both, "bluetooth-mouse-extra-label"))),
                    "Extra acceleration's label");
            Button airReset = (Button) tagged(both, "bluetooth-air-reset");
            check(!airReset.isEnabled(), "Air mouse's reset is off at the defaults");
            Switch hold = (Switch) tagged(both, "bluetooth-air-hold");
            check(hold.isChecked(), "Hold to drag starts on");
            hold.setChecked(false);
            check(!BluetoothMouseSettings.airHold(context) && feelCalls[0] == 1 && airReset.isEnabled(),
                    "Turning Air mouse hold to drag off saves it and enables the reset");
            SeekBar accel = (SeekBar) tagged(both, "bluetooth-air-accel");
            accel.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT));
            check(near(BluetoothMouseSettings.airAcceleration(context), 1.25f),
                    "Stepping Air mouse acceleration saves it: " + BluetoothMouseSettings.airAcceleration(context));
            airReset.performClick();
            check(hold.isChecked() && BluetoothMouseSettings.airHold(context) && !airReset.isEnabled()
                    && near(BluetoothMouseSettings.airAcceleration(context), 1f), "Air mouse's reset puts them back");
            Switch natural = (Switch) tagged(both, "bluetooth-mouse-natural");
            natural.setChecked(true);
            Button reset = (Button) tagged(both, "bluetooth-mouse-reset");
            check(BluetoothMouseSettings.naturalScroll(context) && reset.isEnabled(), "Natural scrolling saves");
            reset.performClick();
            check(!natural.isChecked() && !BluetoothMouseSettings.naturalScroll(context), "The trackpad's reset clears it");
            // The Pod's own settings popup shows one compact tab.
            BluetoothMouseSettingsPanel compact = new BluetoothMouseSettingsPanel(context, BluetoothMouseSettingsPanel.AIR,
                    2f, true, true, TrackpadPointerPacing.OFF, 1.5f, false, listener);
            render(compact, PodUi.dp(context, 300), "feel-971-air-compact");
            check(((Switch) tagged(compact, "bluetooth-air-hold")).getMinHeight() == PodUi.dp(context, 36)
                    && compact.findViewWithTag("bluetooth-mouse-extra") == null,
                    "The Pod's Air mouse tab: compact switches, no trackpad controls");
            TrackpadSettingsPanel trackpad = new TrackpadSettingsPanel(context);
            render(trackpad, Math.min(width, PodUi.dp(context, 560)), "feel-971-trackpad");
            Switch wheel = (Switch) tagged(trackpad, "trackpad-wheel");
            tagged(trackpad, "trackpad-extra");
            check(!wheel.isChecked(), "Two fingers scroll like a mouse wheel starts off");
            wheel.setChecked(true);
            check(TrackpadSettings.twoFingerWheel(context), "Its switch saves");
            tagged(trackpad, "trackpad-reset").performClick();
            check(!wheel.isChecked() && !TrackpadSettings.twoFingerWheel(context), "Reset Trackpad defaults clears it");
            ScrollSettingsPanel scroll = new ScrollSettingsPanel(context);
            render(scroll, Math.min(width, PodUi.dp(context, 560)), "feel-971-scroll");
            check("Scroll speed · 1.00× (Default)".equals(text((TextView) tagged(scroll, "scroll-speed-label"))),
                    "Scroll speed's label");
            Switch direction = (Switch) tagged(scroll, "scroll-natural");
            check(direction.isChecked(), "Natural scrolling starts on for the Pod's own Scroll");
            direction.setChecked(false);
            check(!direction.isChecked() && ScrollSettings.natural(context), "Scroll direction stays in its draft");
            ReaderSettingsPanel reader = new ReaderSettingsPanel(context);
            render(reader, Math.min(width, PodUi.dp(context, 560)), "feel-971-reader");
            tagged(reader, "reader-scroll-settings");
            check(true, "Reader settings link to Scroll settings");
        }
    }

    private static final class PopupHost implements PodBluetoothSettingsPopup.Host {
        volatile int presents;
        @Override public boolean current(PodBluetoothSettingsPopup popup) { return true; }
        @Override public void present(PodBluetoothSettingsPopup popup, byte[] bytes) { presents++; }
        @Override public void done(PodBluetoothSettingsPopup popup) { }
        @Override public void grant(PodBluetoothSettingsPopup popup, java.util.function.IntConsumer result) { }
    }

    /** The Pod's settings popup keeps one layout across frames (compact, its Pod switches never swapped back). */
    private void podPopup() throws Exception {
        for (int mode : new int[]{BluetoothInputMode.TRACKPAD, BluetoothInputMode.AIR_MOUSE}) {
            BluetoothMouseSettings.setInputMode(context, mode);
            PopupHost host = new PopupHost();
            PodBluetoothSettingsPopup[] popup = new PodBluetoothSettingsPopup[1];
            inst.runOnMainSync(() -> popup[0] = new PodBluetoothSettingsPopup(context, new Object(), 1L, 1L, false, host));
            try {
                for (int i = 0; i < 40 && host.presents == 0; i++) { inst.waitForIdleSync(); android.os.SystemClock.sleep(50L); }
                Field rootField = PodBluetoothSettingsPopup.class.getDeclaredField("root");
                rootField.setAccessible(true);
                View root = (View) rootField.get(popup[0]);
                Field compactField = BluetoothMouseSettingsPanel.class.getDeclaredField("compact");
                compactField.setAccessible(true);
                String tab = mode == BluetoothInputMode.TRACKPAD ? "trackpad" : "air";
                String hold = mode == BluetoothInputMode.TRACKPAD ? "bluetooth-mouse-hold" : "bluetooth-air-hold";
                StringBuilder seen = new StringBuilder();
                boolean steady = true;
                Object firstThumb = null;
                for (int frame = 0; frame < 5; frame++) {
                    int before = host.presents;
                    inst.runOnMainSync(() -> popup[0].requestRender());
                    for (int i = 0; i < 40 && host.presents <= before; i++) { inst.waitForIdleSync(); android.os.SystemClock.sleep(30L); }
                    Object[] state = new Object[3];
                    inst.runOnMainSync(() -> {
                        View panel = root.findViewWithTag("bluetooth-settings-tab-" + tab + "-panel");
                        try { state[0] = compactField.getBoolean(panel); } catch (IllegalAccessException e) { throw new AssertionError(e); }
                        state[1] = panel.getWidth();
                        state[2] = ((Switch) root.findViewWithTag(hold)).getThumbDrawable();
                    });
                    seen.append(state[0]).append('/').append(state[1]).append(' ');
                    steady &= Boolean.TRUE.equals(state[0]);
                    if (firstThumb == null) firstThumb = state[2];
                    steady &= firstThumb == state[2];
                }
                check(steady, "971: the Pod's " + tab + " settings tab stays compact with the same switches: " + seen);
            } finally {
                inst.runOnMainSync(() -> popup[0].close());
            }
        }
    }

    private void gestureGear() {
        Activity page = inst.startActivitySync(new Intent(context, GestureModesActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        try {
            View[] gear = new View[1];
            inst.runOnMainSync(() -> gear[0] = page.getWindow().getDecorView().findViewWithTag("gesture-settings-SCROLL"));
            check(gear[0] != null, "Custom gestures: Scroll has a settings gear");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
    }
}
