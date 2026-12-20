package app.inairos.toolkit;

/**
 * The Pod's own D-pad, Media, Volume and Reader gestures for Bluetooth Input, turned into HID keys. Recognition
 * mirrors {@code CircularGestureView} (the Pod's custom gesture modes) and shares its pure pieces: {@link DpadGesture}
 * for swipe-and-hold navigation, {@link CenterActionConfirmation} for "tap the center twice" and "hold, release, hold
 * again", {@link TwoFingerTap}, {@link ReaderGesture}'s page and axis decisions, and the same slops and repeat timings.
 * Pure: frames and ticks in, keys out (the caller schedules {@link #tick} at {@link #nextTick}). Input thread only.
 * Coordinates are Pod units (0..416).
 */
final class BluetoothKeyGestures {
    interface Out {
        /** One key tap on the keyboard ({@link BluetoothMouseReportQueue#KEYBOARD}) or consumer report. */
        void key(int kind, int usage);
        /** Mouse wheel notches (positive scrolls up, as the trackpad). */
        void wheel(int notches);
        /** One left click where the host's cursor is. */
        void click();
        /**
         * One vibration on the Pod ({@link HapticEngine} TICK, ACTION, MODE or ACTIVATE), scaled by Haptic strength.
         * ACTION for a step, skip, page turn, key or center action, TICK
         * for each repeat (at most every TICK_GAP_MS), ACTIVATE the moment a center hold is long enough.
         */
        default void haptic(int type) { }
    }

    static final int KEYBOARD = BluetoothMouseReportQueue.KEYBOARD, CONSUMER = BluetoothMouseReportQueue.CONSUMER;
    // HID keyboard usages (page 7) and consumer usages (page 0x0C).
    static final int KEY_ENTER = 0x28, KEY_PAGE_UP = 0x4B, KEY_PAGE_DOWN = 0x4E, KEY_RIGHT = 0x4F, KEY_LEFT = 0x50,
            KEY_DOWN = 0x51, KEY_UP = 0x52, KEY_MENU = 0x65;
    static final int MEDIA_FAST_FORWARD = 0xB3, MEDIA_REWIND = 0xB4, MEDIA_NEXT = 0xB5, MEDIA_PREVIOUS = 0xB6,
            MEDIA_STOP = 0xB7, MEDIA_PLAY_PAUSE = 0xCD, MUTE = 0xE2, VOLUME_UP = 0xE9, VOLUME_DOWN = 0xEA, AC_BACK = 0x224;

    // Same radius as CircularGestureView. The center sits between the mode list above and the hint below.
    static final float CENTER = 208f, CENTER_Y = 231f, CENTER_RADIUS = 78f;
    static final long MEDIA_REPEAT_DELAY_MS = 460L, MEDIA_REPEAT_INTERVAL_MS = 380L;
    static final long VOLUME_REPEAT_DELAY_MS = 320L, VOLUME_REPEAT_INTERVAL_MS = 165L;
    static final long DPAD_SELECT_REARM_DELAY_MS = 300L;
    /** One long press for Bluetooth Input (the Pod's own modes keep CenterActionConfirmation.HOLD_MS). */
    static final long HOLD_MS = 500L;
    /** Repeats tick at most this often (as CircularGestureView.tickHaptic). */
    static final long TICK_GAP_MS = 75L;
    /** Reader's scroll: travel per wheel notch, as Bluetooth Input's trackpad (BluetoothAirMouse.UNITS_PER_WHEEL). */
    static final float UNITS_PER_WHEEL = 12f;
    /** {@link #armed}: nothing waiting, or a first hold waiting for the second (taps act at once; ARMED_TAP is unused). */
    static final int ARMED_NONE = 0, ARMED_TAP = 1, ARMED_HOLD = 2;

    private final Out out;
    private int mode = BluetoothInputMode.DPAD;
    private boolean readerPageKeys;
    private final DpadGesture dpad = new DpadGesture();
    private final CenterActionConfirmation confirm = new CenterActionConfirmation(HOLD_MS);
    private final TwoFingerTap twoFinger = new TwoFingerTap();
    private long armedUntil = -1, selectBlockedUntil = -1;
    private int armedKind = ARMED_NONE;

    // The current contact.
    private int contacts, maxContacts;
    private long downAt;
    private float downX, downY, lastX, lastY;
    private boolean moved, actedDuringContact;
    // The center hold ticked for this contact; when the last repeat tick went out.
    private boolean holdTicked;
    private long lastTickAt = Long.MIN_VALUE / 2;
    // Repeats: a key sent now and again every interval while the finger holds (Media, Volume, Reader).
    private int repeatKind, repeatUsage;
    private long repeatAt = -1, repeatInterval;
    private int readerAxis = ReaderGesture.AXIS_NONE, readerPage = ReaderGesture.NONE;
    private float wheelRemainder, scrollLastY;

    BluetoothKeyGestures(Out out) { this.out = out; }

    /** A key mode (DPAD, MEDIA, VOLUME, READER); anything else is ignored. Cancels the contact in progress. */
    void setMode(int value, long now) {
        cancel();
        mode = value;
        confirm.cancel(); armedKind = ARMED_NONE; armedUntil = -1;
        if (value == BluetoothInputMode.DPAD) selectBlockedUntil = now + DPAD_SELECT_REARM_DELAY_MS;
    }

    int mode() { return mode; }

    void configure(boolean readerPageKeys) { this.readerPageKeys = readerPageKeys; }

    /** Drops the contact in progress (repeats stop; nothing more is sent for it). The center confirmation is kept. */
    void cancel() {
        contacts = maxContacts = 0;
        stopRepeat();
        dpad.cancel();
        twoFinger.cancel();
        twoFinger.frame(new int[0], new float[0], new float[0], 0L, true);
        readerAxis = ReaderGesture.AXIS_NONE; readerPage = ReaderGesture.NONE;
        moved = actedDuringContact = false;
    }

    /** One complete touch snapshot. */
    void frame(long now, int[] ids, float[] xs, float[] ys) {
        int count = ids == null ? 0 : ids.length;
        boolean menu = twoFinger.frame(ids == null ? new int[0] : ids, xs == null ? new float[0] : xs,
                ys == null ? new float[0] : ys, now, false);
        if (count > 0 && contacts == 0) begin(now, xs[0], ys[0], count);
        if (count > maxContacts) maxContacts = count;
        if (count >= 2) {
            // Two fingers: no single-finger gesture for this contact (as the Pod's multiTouch).
            stopRepeat(); dpad.cancel(); confirm.cancel(); armedKind = ARMED_NONE;
            moved = true;
        } else if (count == 1 && maxContacts == 1) {
            move(now, xs[0], ys[0]);
        }
        if (count == 0 && contacts > 0) {
            if (maxContacts == 1) lift(now);
            else if (menu && mode == BluetoothInputMode.DPAD) { out.key(KEYBOARD, KEY_MENU); out.haptic(HapticEngine.ACTION); }
            stopRepeat(); dpad.cancel();
            maxContacts = 0;
        }
        contacts = count;
    }

    private void begin(long now, float x, float y, int count) {
        downAt = now; downX = lastX = x; downY = lastY = y; maxContacts = count;
        moved = actedDuringContact = holdTicked = false;
        readerAxis = ReaderGesture.AXIS_NONE; readerPage = ReaderGesture.NONE;
        wheelRemainder = 0f; scrollLastY = y;
    }

    private void move(long now, float x, float y) {
        lastX = x; lastY = y;
        float dx = x - downX, dy = y - downY;
        if (Math.hypot(dx, dy) > GestureCoordinates.MOVE_SLOP) moved = true;
        switch (mode) {
            case BluetoothInputMode.DPAD -> {
                int direction = dpad.move(dx, dy, now);
                if (direction != 0) { confirm.cancel(); armedKind = ARMED_NONE; sendDirection(direction); out.haptic(HapticEngine.ACTION); }
            }
            case BluetoothInputMode.MEDIA -> {
                if (Math.hypot(dx, dy) < GestureCoordinates.MEDIA_SLOP || Math.abs(dx) <= Math.abs(dy)) { stopRepeat(); return; }
                startRepeat(CONSUMER, dx > 0 ? MEDIA_FAST_FORWARD : MEDIA_REWIND, now,
                        MEDIA_REPEAT_DELAY_MS, MEDIA_REPEAT_INTERVAL_MS);
            }
            case BluetoothInputMode.VOLUME -> {
                if (Math.abs(dy) < GestureCoordinates.VOLUME_SLOP) { stopRepeat(); return; }
                startRepeat(CONSUMER, dy < 0 ? VOLUME_UP : VOLUME_DOWN, now, VOLUME_REPEAT_DELAY_MS, VOLUME_REPEAT_INTERVAL_MS);
            }
            case BluetoothInputMode.READER -> reader(now, x, y, dx, dy);
            default -> { }
        }
    }

    private void reader(long now, float x, float y, float dx, float dy) {
        if (readerAxis == ReaderGesture.AXIS_NONE) {
            readerAxis = ReaderGesture.axis(dx, dy);
            if (readerAxis == ReaderGesture.AXIS_SCROLL) scrollLastY = downY;
        }
        if (readerAxis == ReaderGesture.AXIS_SCROLL) {
            float delta = y - scrollLastY;
            if (Math.abs(delta) < GestureCoordinates.SCROLL_QUANTUM) return;
            // As Bluetooth Input's trackpad: a downward swipe scrolls content down (negative wheel).
            wheelRemainder -= delta / UNITS_PER_WHEEL;
            scrollLastY = y;
            int notches = (int) wheelRemainder;
            wheelRemainder -= notches;
            if (notches != 0) { out.wheel(Math.max(-127, Math.min(127, notches))); actedDuringContact = true; }
            confirm.cancel(); armedKind = ARMED_NONE;
            return;
        }
        if (readerAxis == ReaderGesture.AXIS_NONE) return;
        int page = ReaderGesture.swipePage(dx, dy);
        if (page == ReaderGesture.NONE) { if (readerPage != ReaderGesture.NONE) stopRepeat(); readerPage = ReaderGesture.NONE; return; }
        if (page == readerPage) return;
        readerPage = page;
        confirm.cancel(); armedKind = ARMED_NONE;
        startRepeat(KEYBOARD, pageKey(page), now, ReaderGesture.REPEAT_DELAY_MS, ReaderGesture.REPEAT_INTERVAL_MS);
    }

    private int pageKey(int page) {
        if (readerPageKeys) return page == ReaderGesture.NEXT ? KEY_PAGE_DOWN : KEY_PAGE_UP;
        return page == ReaderGesture.NEXT ? KEY_RIGHT : KEY_LEFT;
    }

    private void sendDirection(int direction) {
        int usage = direction == DpadGesture.LEFT ? KEY_LEFT : direction == DpadGesture.RIGHT ? KEY_RIGHT
                : direction == DpadGesture.UP ? KEY_UP : KEY_DOWN;
        actedDuringContact = true;
        out.key(KEYBOARD, usage);
    }

    private void startRepeat(int kind, int usage, long now, long delay, long interval) {
        if (repeatKind == kind && repeatUsage == usage && repeatAt >= 0) return;
        repeatKind = kind; repeatUsage = usage; repeatInterval = interval; repeatAt = now + delay;
        actedDuringContact = true;
        confirm.cancel(); armedKind = ARMED_NONE;
        out.key(kind, usage);
        out.haptic(HapticEngine.ACTION);  // Seek, volume step or page turn starts
    }

    private void stopRepeat() { repeatKind = repeatUsage = 0; repeatAt = -1; }

    private void lift(long now) {
        float dx = lastX - downX, dy = lastY - downY;
        boolean centered = !moved && Math.hypot(downX - CENTER, downY - CENTER_Y) <= CENTER_RADIUS
                && Math.hypot(lastX - CENTER, lastY - CENTER_Y) <= CENTER_RADIUS;
        if (centered && !actedDuringContact) { center(now); return; }
        confirm.cancel(); armedKind = ARMED_NONE;
        if (actedDuringContact) return;
        float distance = (float) Math.hypot(dx, dy);
        if (mode == BluetoothInputMode.MEDIA && distance >= GestureCoordinates.MEDIA_SLOP && Math.abs(dy) >= Math.abs(dx)) {
            out.key(CONSUMER, dy > 0 ? MEDIA_NEXT : MEDIA_PREVIOUS);  // as the Pod's Media: down = next
            out.haptic(HapticEngine.ACTION);
        } else if (mode == BluetoothInputMode.READER && readerAxis != ReaderGesture.AXIS_SCROLL) {
            int page = ReaderGesture.swipePage(dx, dy);  // a swipe that only crossed the slop with the lift
            if (page != ReaderGesture.NONE) { out.key(KEYBOARD, pageKey(page)); out.haptic(HapticEngine.ACTION); }
        }
    }

    /**
     * One tap on the center does the mode's main action at once (OK, play or pause, mute, tap the page):
     * this screen is only a remote, unlike the Pod's gesture modes, which share the screen with INAIR's own touch
     * controls and so ask for a second tap. Back (D-pad, Reader) and Stop (Media) stay hold, release, hold again.
     */
    private void center(long now) {
        if (mode == BluetoothInputMode.DPAD && now < selectBlockedUntil) { confirm.cancel(); armedKind = ARMED_NONE; return; }
        boolean hold = now - downAt >= HOLD_MS;
        if (!hold) {
            confirm.cancel(); armedKind = ARMED_NONE; armedUntil = -1;
            switch (mode) {
                case BluetoothInputMode.DPAD -> out.key(KEYBOARD, KEY_ENTER);
                case BluetoothInputMode.MEDIA -> out.key(CONSUMER, MEDIA_PLAY_PAUSE);
                case BluetoothInputMode.VOLUME -> out.key(CONSUMER, MUTE);
                case BluetoothInputMode.READER -> out.click();
                default -> { return; }
            }
            out.haptic(HapticEngine.ACTION);
            return;
        }
        if (mode == BluetoothInputMode.VOLUME) { confirm.cancel(); return; }  // a hold does nothing in Volume
        CenterActionConfirmation.Result result = confirm.release(downAt, now, true);
        if (result == CenterActionConfirmation.Result.HOLD_ARMED) {
            armedKind = ARMED_HOLD;
            armedUntil = now + CenterActionConfirmation.CONFIRM_MS;
            if (!holdTicked) out.haptic(HapticEngine.ACTIVATE);  // Normally already felt while holding
            return;
        }
        armedKind = ARMED_NONE; armedUntil = -1;
        if (result != CenterActionConfirmation.Result.HOLD) return;
        switch (mode) {
            case BluetoothInputMode.DPAD, BluetoothInputMode.READER -> out.key(CONSUMER, AC_BACK);
            case BluetoothInputMode.MEDIA -> out.key(CONSUMER, MEDIA_STOP);
            default -> { }
        }
        out.haptic(HapticEngine.ACTION);
    }

    /** Repeats due now (D-pad navigation, Media seek, Volume, Reader page turns). */
    void tick(long now) {
        if (contacts == 1 && maxContacts == 1) {
            if (mode == BluetoothInputMode.DPAD) {
                int direction = dpad.repeat(now);
                if (direction != 0) { sendDirection(direction); tick(now, true); }
            } else if (repeatAt >= 0 && now >= repeatAt) {
                out.key(repeatKind, repeatUsage);
                repeatAt = now + repeatInterval;
                tick(now, true);
            }
            // The moment a center hold is long enough, while the finger is still down.
            if (holdDue(now)) { holdTicked = true; out.haptic(HapticEngine.ACTIVATE); }
        }
        if (armedKind != ARMED_NONE && now >= armedUntil) { armedKind = ARMED_NONE; armedUntil = -1; }
    }

    /** When {@link #tick} next has something to do, or -1. */
    long nextTick(long now) {
        long next = -1;
        if (contacts == 1 && maxContacts == 1) {
            if (mode == BluetoothInputMode.DPAD) {
                long delay = dpad.delay(now);
                if (delay >= 0) next = now + delay;
            } else if (repeatAt >= 0) next = repeatAt;
            long hold = holdTickAt();
            if (hold >= 0 && (next < 0 || hold < next)) next = Math.max(now, hold);
        }
        if (armedKind != ARMED_NONE && (next < 0 || armedUntil < next)) next = armedUntil;
        return next;
    }

    /** A repeat's tick, at most every TICK_GAP_MS. */
    private void tick(long now, boolean repeat) {
        if (!repeat || now - lastTickAt < TICK_GAP_MS) return;
        lastTickAt = now;
        out.haptic(HapticEngine.TICK);
    }

    /** When this contact's center hold becomes long enough (it can still be a hold), or -1. */
    private long holdTickAt() {
        if (holdTicked || moved || actedDuringContact || mode == BluetoothInputMode.VOLUME
                || mode != BluetoothInputMode.DPAD && mode != BluetoothInputMode.MEDIA && mode != BluetoothInputMode.READER
                || Math.hypot(downX - CENTER, downY - CENTER_Y) > CENTER_RADIUS
                || Math.hypot(lastX - CENTER, lastY - CENTER_Y) > CENTER_RADIUS) return -1;
        return downAt + HOLD_MS;
    }

    private boolean holdDue(long now) {
        long at = holdTickAt();
        return at >= 0 && now >= at;
    }

    /** {@link #ARMED_HOLD} while a first center hold waits for its second; for the face. */
    int armed(long now) { return armedKind != ARMED_NONE && now < armedUntil ? armedKind : ARMED_NONE; }
}
