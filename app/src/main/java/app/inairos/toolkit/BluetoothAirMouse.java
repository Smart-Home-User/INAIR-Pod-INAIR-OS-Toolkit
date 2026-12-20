package app.inairos.toolkit;

import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.SystemClock;

/**
 * Air mouse for Bluetooth Input. The Pod's own turns and tilts move the cursor on the connected device;
 * the touch screen clicks, right-clicks and scrolls. Sends the same mouse report as the trackpad, so no re-pair.
 *
 * <p>Lessons applied from a review of an earlier air mouse: turn rates come from the gyroscope, projected with gravity
 * so turning left/right and tilting up/down work the same whether the Pod is held upright or flat (Euler yaw/pitch only
 * works in one grip); acceleration follows the turn rate per second, not per sensor event; the cursor freezes about
 * 150 ms around a tap so the tap lands where you pointed; with Move only while touching (off by default; * Air mouse works as soon as its screen is open, like every other mode) it moves only while a finger rests on the
 * screen; everything stops when the page closes, the screen turns off or the device disconnects (the controller
 * stops this engine).
 *
 * <p>Acceleration strength, smoothing, invert left/right and up/down, scroll speed and direction, and
 * hold to drag. Hold to drag uses the Bluetooth trackpad's rules (hold one finger 500 ms until the Pod vibrates, then
 * move to drag or lift to right-click) with the Pod's own movement doing the dragging. While the finger rests, up to
 * {@link #HOLD_ALLOWANCE} counts of hand movement are held back so the cursor stays where you pointed; more movement
 * means you're aiming: the held-back movement is sent and no hold arms for that touch. After the vibration the first
 * {@link #DRAG_START} counts are dropped (the push that starts the drag), then the button goes down.
 *
 * <p>Single owner thread: the controller's input thread (sensor events are delivered to its handler too).
 */
final class BluetoothAirMouse implements SensorEventListener {
    interface Output { boolean report(int buttons, int dx, int dy, int wheel); }

    /** Every setting the engine uses, read once by the owner. */
    static final class Feel {
        final float speed, acceleration, scrollSpeed;
        final boolean touchOnly, invertX, invertY, holdToDrag, naturalScroll;
        final int smoothing;
        Feel(float speed, boolean touchOnly, float acceleration, int smoothing, boolean invertX, boolean invertY,
                boolean holdToDrag, float scrollSpeed, boolean naturalScroll) {
            this.speed = Float.isFinite(speed) ? Math.max(.5f, Math.min(4f, speed)) : BluetoothMouseSettings.DEFAULT_AIR_SPEED;
            this.touchOnly = touchOnly;
            this.acceleration = BluetoothMouseSettings.normalizeAccel(acceleration, BluetoothMouseSettings.DEFAULT_AIR_ACCEL);
            this.smoothing = smoothing >= 0 && smoothing <= BluetoothMouseSettings.AIR_SMOOTHING_MAX ? smoothing : 0;
            this.invertX = invertX; this.invertY = invertY; this.holdToDrag = holdToDrag;
            this.scrollSpeed = BluetoothMouseSettings.normalizeScroll(scrollSpeed);
            this.naturalScroll = naturalScroll;
        }
        /** Today's behaviour (962–970) at the given speed and touch setting. */
        static Feel basic(float speed, boolean touchOnly) {
            return new Feel(speed, touchOnly, BluetoothMouseSettings.DEFAULT_AIR_ACCEL, 0, false, false, false,
                    BluetoothMouseSettings.DEFAULT_SCROLL, false);
        }
    }

    /** Turn rates below this (rad/s, about 1.4°/s) are hand tremor or gyro bias. */
    static final float DEADZONE = .025f;
    /** Counts per radian at speed 1×, before the gentle acceleration. */
    static final float BASE_GAIN = 450f;
    /**
     * Up to 2× at 2 rad/s (about 115°/s) and faster at the default strength: quick turns cross the screen, slow ones
     * stay fine. The strength (0–2) scales it: 0 = 1:1, 1 = up to 2× (962–970), 2 = up to 3×.
     */
    static final float ACCELERATION = .5f, ACCELERATION_LIMIT = 2f;
    static final long CLUTCH_MS = 150L, TAP_MS = 250L, TAP_FREEZE_MS = 150L;
    static final float TAP_SLOP = 12f, SCROLL_SLOP = 8f, UNITS_PER_WHEEL = 12f;
    /** Per-sample smoothing of the turn rates (125 Hz): Off (962–970), Low, Medium, High. */
    private static final float[] SMOOTHING = {.5f, .3f, .2f, .12f};
    /** Hold to drag (the Bluetooth trackpad's 500 ms). */
    static final long HOLD_MS = BluetoothMouseMotion.HOLD_MS;
    static final float HOLD_ALLOWANCE = 16f, DRAG_START = 6f;

    private final Output output;
    /** Told once when a hold is recognized (the owner gives a haptic tick); may be null. */
    private final Runnable holdListener;
    private final Runnable tapListener;
    private SensorManager sensors;
    private boolean running;
    private Feel feel = Feel.basic(BluetoothMouseSettings.DEFAULT_AIR_SPEED, BluetoothMouseSettings.DEFAULT_AIR_TOUCH);
    private final float[] up = {0f, 0f, 1f};
    private boolean haveUp;
    private long lastGyroNanos;
    private float rightRate, upRate, accX, accY, wheelRemainder;
    // Touch state (screen coordinates in 416-px Pod units).
    private int contacts, maxContacts;
    private long touchDownAt, freezeUntil;
    private float downX, downY, scrollOriginY, scrollLastY;
    private boolean moved, scroll;
    // Hold to drag.
    private boolean holdWatch, holdArmed, dragging;
    private int heldX, heldY, startX, startY;

    BluetoothAirMouse(Output output) { this(output, null); }
    BluetoothAirMouse(Output output, Runnable holdListener) { this(output, holdListener, null); }
    BluetoothAirMouse(Output output, Runnable holdListener, Runnable tapListener) {
        this.output = output;
        this.holdListener = holdListener;
        this.tapListener = tapListener;
    }

    /** Whether this Pod can run Air mouse (it needs a gyroscope). */
    static boolean available(android.content.Context context) {
        SensorManager manager = context.getSystemService(SensorManager.class);
        return manager != null && manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null;
    }

    /** Starts the sensors on {@code handler}'s thread (the input thread). */
    boolean start(android.content.Context context, Handler handler, float speedSetting, boolean touchOnlySetting) {
        return start(context, handler, Feel.basic(speedSetting, touchOnlySetting));
    }

    boolean start(android.content.Context context, Handler handler, Feel settings) {
        configure(settings);
        if (running) return true;
        SensorManager manager = context.getSystemService(SensorManager.class);
        if (manager == null) return false;
        Sensor gyro = manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        if (gyro == null) return false;
        Sensor gravity = manager.getDefaultSensor(Sensor.TYPE_GRAVITY);
        if (gravity == null) gravity = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        sensors = manager;
        running = manager.registerListener(this, gyro, 8_000, handler);
        if (gravity != null) manager.registerListener(this, gravity, 20_000, handler);
        resetMotion();
        return running;
    }

    void configure(float speedSetting, boolean touchOnlySetting) { configure(Feel.basic(speedSetting, touchOnlySetting)); }

    void configure(Feel settings) {
        if (settings == null) return;
        // Turning hold to drag off mid-hold ends that hold cleanly.
        if (!settings.holdToDrag && (holdWatch || holdArmed || dragging)) endHold();
        feel = settings;
    }

    void stop() {
        if (sensors != null) sensors.unregisterListener(this);
        sensors = null;
        running = false;
        cancel();
    }

    boolean running() { return running; }

    /** Drops the touch and any pending motion (a cancelled or replaced contact); a drag's button is released. */
    void cancel() {
        endHold();
        contacts = maxContacts = 0;
        moved = scroll = false;
        wheelRemainder = 0f;
        resetMotion();
    }

    /** Forgets the hold; a drag in progress lets go of the button (the owner's gates may refuse it after a cancel,
     *  when the transport has already released everything). */
    private void endHold() {
        if (dragging) output.report(0, 0, 0, 0);
        holdWatch = holdArmed = dragging = false;
        heldX = heldY = startX = startY = 0;
    }

    private void resetMotion() {
        accX = accY = 0f;
        rightRate = upRate = 0f;
        lastGyroNanos = 0L;
    }

    // ---- Touch ----

    /** One complete touch snapshot (eventTime in uptime ms; xs/ys in Pod units). */
    void frame(long eventTime, int[] ids, float[] xs, float[] ys) {
        int count = ids == null ? 0 : ids.length;
        float cx = 0f, cy = 0f;
        for (int i = 0; i < count; i++) { cx += xs[i]; cy += ys[i]; }
        if (count > 0) { cx /= count; cy /= count; }
        if (contacts == 0 && count > 0) {
            touchDownAt = eventTime;
            downX = cx; downY = cy;
            maxContacts = count;
            moved = scroll = false;
            scrollOriginY = scrollLastY = cy;
            wheelRemainder = 0f;
            accX = accY = 0f;  // the press itself jolts the Pod
            endHold();
            holdWatch = feel.holdToDrag && count == 1;
        }
        if (count > maxContacts) {
            maxContacts = count;
            scrollOriginY = scrollLastY = cy;
            // Two fingers scroll or right-click: never a hold; a drag lets go.
            if (holdWatch || holdArmed || dragging) endHold();
        }
        if (count > 0 && Math.hypot(cx - downX, cy - downY) > TAP_SLOP) {
            moved = true;
            if (holdWatch) releaseHeld();  // a slide, not a hold
        }
        if (count >= 2) {
            if (!scroll && Math.abs(cy - scrollOriginY) > SCROLL_SLOP) {
                scroll = true;
                scrollLastY = scrollOriginY + Math.copySign(SCROLL_SLOP, cy - scrollOriginY);
            }
            if (scroll) {
                // As on the trackpad: a downward two-finger swipe scrolls content down (negative wheel) unless
                // 971's natural scrolling is on (then content follows the fingers).
                wheelRemainder += wheelFor(cy - scrollLastY, feel.scrollSpeed, feel.naturalScroll);
                scrollLastY = cy;
                int wheel = (int) wheelRemainder;
                wheelRemainder -= wheel;
                if (wheel != 0) output.report(0, 0, 0, Math.max(-127, Math.min(127, wheel)));
            }
        }
        if (count == 0 && contacts > 0) {
            long duration = eventTime - touchDownAt;
            if (dragging) {
                output.report(0, 0, 0, 0);
            } else if (holdArmed || holdWatch && maxContacts == 1 && !moved && duration >= HOLD_MS) {
                // A hold that wasn't moved right-clicks, as on the trackpad.
                output.report(2, 0, 0, 0);
                output.report(0, 0, 0, 0);
            } else if (isTap(duration, moved, scroll)) {
                int button = maxContacts >= 2 ? 2 : 1;
                boolean pressed = output.report(button, 0, 0, 0);
                boolean released = output.report(0, 0, 0, 0);
                if (pressed && released && tapListener != null) tapListener.run();
            }
            // Held-back hand movement of a tap or a hold is dropped: the click lands where you pointed.
            holdWatch = holdArmed = dragging = false;
            heldX = heldY = startX = startY = 0;
            freezeUntil = eventTime + TAP_FREEZE_MS;
            accX = accY = 0f;
            maxContacts = 0;
        }
        contacts = count;
    }

    /** Mouse-wheel steps for a vertical finger movement (Pod units). Pure. Traditional: down = negative (scroll down). */
    static float wheelFor(float fingerDy, float scrollSpeed, boolean natural) {
        float steps = fingerDy / UNITS_PER_WHEEL * BluetoothMouseSettings.normalizeScroll(scrollSpeed);
        return natural ? steps : -steps;
    }

    /** A quick touch that stayed put and didn't scroll. Pure. */
    static boolean isTap(long duration, boolean moved, boolean scrolled) {
        return duration >= 0 && duration <= TAP_MS && !moved && !scrolled;
    }

    /**
     * Whether the Pod's movement moves the cursor now. Pure. A touch freezes it for its first 150 ms (it may be a tap)
     * and two fingers never point (they scroll); a tap freezes it for 150 ms after. With {@code touchOnly}, it moves
     * only while one finger rests.
     */
    static boolean pointing(boolean touchOnly, int contacts, long sinceTouch, long now, long freezeUntil) {
        if (now < freezeUntil || contacts >= 2) return false;
        if (contacts == 1) return sinceTouch >= CLUTCH_MS;
        return !touchOnly;
    }

    // ---- Sensors ----

    @Override public void onSensorChanged(SensorEvent event) {
        if (!running || event == null || event.values == null || event.values.length < 3) return;
        int type = event.sensor.getType();
        if (type == Sensor.TYPE_GRAVITY || type == Sensor.TYPE_ACCELEROMETER) {
            float a = type == Sensor.TYPE_GRAVITY || !haveUp ? 1f : .1f;  // the accelerometer is low-passed
            for (int i = 0; i < 3; i++) up[i] += a * (event.values[i] - up[i]);
            haveUp = true;
            return;
        }
        if (type != Sensor.TYPE_GYROSCOPE) return;
        long nanos = event.timestamp;
        float dt = lastGyroNanos == 0L ? 0f : (nanos - lastGyroNanos) / 1e9f;
        lastGyroNanos = nanos;
        if (!(dt > 0f) || dt > .05f) return;  // the first sample, or a gap: no jump
        float[] rates = turnRates(event.values[0], event.values[1], event.values[2], up[0], up[1], up[2]);
        motion(rates[0], rates[1], dt, SystemClock.uptimeMillis());
    }

    /** One gyroscope sample's {right, up} turn rates (rad/s) over {@code dt} seconds at uptime {@code now}. */
    void motion(float right, float upward, float dt, long now) {
        float smoothing = SMOOTHING[feel.smoothing];
        rightRate += smoothing * (right - rightRate);
        upRate += smoothing * (upward - upRate);
        checkHold(now);
        if (!pointing(feel.touchOnly, contacts, now - touchDownAt, now, freezeUntil)) { accX = accY = 0f; return; }
        float sx = feel.invertX ? -1f : 1f, sy = feel.invertY ? -1f : 1f;
        accX += sx * counts(rightRate, dt, feel.speed, feel.acceleration);
        accY -= sy * counts(upRate, dt, feel.speed, feel.acceleration);  // screen y grows downward
        int dx = (int) accX, dy = (int) accY;
        if (dx == 0 && dy == 0) return;
        accX -= dx; accY -= dy;
        route(dx, dy);
    }

    /** Arms the hold once one finger has rested {@link #HOLD_MS} without aiming. */
    private void checkHold(long now) {
        if (!holdWatch || contacts != 1 || maxContacts != 1 || moved || now - touchDownAt < HOLD_MS) return;
        holdWatch = false; holdArmed = true;
        heldX = heldY = 0;  // the cursor stays where you pointed
        if (holdListener != null) holdListener.run();
    }

    private void route(int dx, int dy) {
        if (holdWatch) {
            heldX += dx; heldY += dy;
            if (Math.hypot(heldX, heldY) > HOLD_ALLOWANCE) releaseHeld();  // aiming, not holding
            return;
        }
        if (holdArmed && !dragging) {
            startX += dx; startY += dy;
            if (Math.hypot(startX, startY) <= DRAG_START) return;
            // The push that starts the drag is dropped; the button goes down where the hold was.
            startX = startY = 0;
            if (!output.report(1, 0, 0, 0)) { endHold(); return; }
            dragging = true;
            return;
        }
        send(dragging ? 1 : 0, dx, dy);
    }

    /** No hold this touch; the held-back movement is sent so aiming loses nothing. */
    private void releaseHeld() {
        holdWatch = false;
        int x = heldX, y = heldY;
        heldX = heldY = 0;
        if (x != 0 || y != 0) send(0, x, y);
    }

    private void send(int buttons, int dx, int dy) {
        while (dx != 0 || dy != 0) {
            int x = Math.max(-127, Math.min(127, dx)), y = Math.max(-127, Math.min(127, dy));
            if (!output.report(buttons, x, y, 0)) return;
            dx -= x; dy -= y;
        }
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) { }

    /**
     * {right, up} turn rates in rad/s from the gyroscope's device-frame rates and the up direction (the gravity
     * reading, device frame). Turning right is minus the rate about "up"; pointing up is the rate about the Pod's
     * right edge made level. Works held upright or flat. Pure.
     */
    static float[] turnRates(float gx, float gy, float gz, float ux, float uy, float uz) {
        float n = (float) Math.sqrt(ux * ux + uy * uy + uz * uz);
        if (!(n > 1e-3f)) { ux = 0f; uy = 0f; uz = 1f; n = 1f; }
        ux /= n; uy /= n; uz /= n;
        float right = -(gx * ux + gy * uy + gz * uz);
        // The Pod's right edge (device X), made level.
        float rx = 1f - ux * ux, ry = -ux * uy, rz = -ux * uz;
        float rn = (float) Math.sqrt(rx * rx + ry * ry + rz * rz);
        float upward = rn < .2f ? 0f : (gx * rx + gy * ry + gz * rz) / rn;
        return new float[]{right, upward};
    }

    /** Cursor counts for a turn rate over {@code dt} seconds: dead zone, then gentle acceleration. Pure. */
    static float counts(float rate, float dt, float speed) { return counts(rate, dt, speed, BluetoothMouseSettings.DEFAULT_AIR_ACCEL); }

    /** With an acceleration strength (0 = none, 1 = up to 2×, 2 = up to 3×). Pure. */
    static float counts(float rate, float dt, float speed, float strength) {
        float magnitude = Math.abs(rate) - DEADZONE;
        if (magnitude <= 0f || !(dt > 0f)) return 0f;
        float accel = BluetoothMouseSettings.normalizeAccel(strength, BluetoothMouseSettings.DEFAULT_AIR_ACCEL);
        float gain = speed * BASE_GAIN * (1f + ACCELERATION * accel * Math.min(magnitude, ACCELERATION_LIMIT));
        return Math.copySign(magnitude * dt * gain, rate);
    }

    /** The largest multiplier a strength gives (for the settings label). Pure. */
    static float maxMultiplier(float strength) {
        return 1f + ACCELERATION * BluetoothMouseSettings.normalizeAccel(strength, BluetoothMouseSettings.DEFAULT_AIR_ACCEL)
                * ACCELERATION_LIMIT;
    }
}
