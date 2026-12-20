package app.inairos.toolkit;

/**
 * Bluetooth mouse gestures from complete, source-timed Pod snapshots. Single owner thread.
 * No Android calls, local injection, keyboard reports, or native INAIR drag compensation.
 * The owner must reject IPC frames whose source time is too old relative to receipt time.
 */
final class BluetoothMouseMotion {
    interface Output { boolean report(int buttons, int dx, int dy, int wheel); }

    /**
     * 500 ms: resting a finger about a third of a second before sliding armed a drag (825 log:
     * drags 129/374 ms after the tick). A slide that starts within DRAG_SETTLE_MS of the hold being recognized was
     * already under way: it moves the cursor (its full travel) instead of dragging. Lifting still right-clicks.
     */
    static final long HOLD_MS = 500L;
    static final long DRAG_SETTLE_MS = 200L;
    static final long MAX_TAP_MS = 300L;
    static final long MAX_PACING_AGE_MS = 80L;
    private static final float CONTACT_LIMIT = 416f;
    private static final float STILL_SLOP = 3f, TAP_SLOP = 8f, SCROLL_SLOP = 6f;
    /**
     * A hold is a finger kept within HOLD_RADIUS (and HOLD_TRAVEL of wobble) for HOLD_MS, the same allowance
     * as a tap, instead of 3 px: normal finger wobble kept restarting the hold and nudging the cursor, so a drag
     * started late. Moving DRAG_START_SLOP after the hold starts the drag. Until the finger first leaves TOUCH_JITTER
     * after landing, its wobble is held back so the cursor stays put.
     * The drag presses where the finger held and the first DRAG_START_SLOP (6 px, was 2.5) of travel is dropped,
     * not replayed (travel beyond it in the same frame still counts): as the finger starts to push, its contact point
     * rolls (mostly downward), and replaying that pulled the cursor and the dragged window off the grab point.
     */
    private static final float HOLD_RADIUS = 8f, HOLD_TRAVEL = 24f, DRAG_START_SLOP = 6f, TOUCH_JITTER = 4f;
    /** Told when a drag starts: the dropped start travel and the time since the hold armed (diagnostics only). */
    interface DragStartListener { void dragStarted(float droppedDx, float droppedDy, long msSinceArmed); }
    private DragStartListener dragStartListener;
    private long armedAt;
    void onDragStart(DragStartListener listener) { dragStartListener = listener; }
    /** Told when a slide right after the tick moved the cursor instead of dragging (diagnostics only). */
    interface HoldGraceListener { void graceMoved(long msSinceArmed); }
    private HoldGraceListener holdGraceListener;
    void onHoldGrace(HoldGraceListener listener) { holdGraceListener = listener; }
    // Once the cursor has moved in a touch, no hold can arm for the rest of it: a drag starts only from a still
    // finger at the start of a touch (the 813 mid-move hold armed drags "randomly" during slow aiming).
    private static final float UNITS_PER_WHEEL = 12f;
    // A valid same-ID stroke may cross the whole logical pad in one source frame.
    private static final int LEFT = 1, RIGHT = 2, MAX_COUNTS = 416 * 2 * 4;

    private final Output output;
    /** Told once when a hold is recognized (the owner gives a haptic tick); may be null. */
    private final Runnable holdListener;
    private final Runnable tapListener;
    private boolean touchdownHold;
    /** The cursor has moved during this touch. Then no hold arms (and a lift never right-clicks). */
    private boolean pointerMoved;
    private float heldBackX, heldBackY;
    private final TrackpadPointerFeel feel = new TrackpadPointerFeel();
    private static final int PACING_CAPACITY = 8;
    private final long[] pacedAt = new long[PACING_CAPACITY];
    private final int[] pacedX = new int[PACING_CAPACITY], pacedY = new int[PACING_CAPACITY];
    private final int[] sentX = new int[PACING_CAPACITY], sentY = new int[PACING_CAPACITY];
    private int pacedCount;
    private long lastTick = -1;
    private long generation = -1, sequence = -1, lastSource = -1, downAt;
    private final int[] contactIds = new int[2];
    private final float[] startX = new float[2], startY = new float[2];
    private final float[] lastX = new float[2], lastY = new float[2];
    private int known, activeMask, peak, buttons;
    private boolean blocked = true, outputFailed, moved, holdArmed, pairRetiring, scroll;
    private float maxExcursion, totalTravel, holdX, holdY;
    private float stillStartX, stillStartY, stillTravel;
    private long stillStartedAt;
    private float remainderX, remainderY, wheelRemainder, scrollOriginY, scrollLastY;
    private float speed = 2f;
    private boolean precision = true, holdToDrag = true;
    private int smoothing = TrackpadPointerPacing.OFF;

    BluetoothMouseMotion(Output output) { this(output, null); }
    BluetoothMouseMotion(Output output, Runnable holdListener) { this(output, holdListener, null); }
    BluetoothMouseMotion(Output output, Runnable holdListener, Runnable tapListener) {
        if (output == null) throw new IllegalArgumentException("output");
        this.output = output;
        this.holdListener = holdListener;
        this.tapListener = tapListener;
    }

    /** Every owner/source epoch begins closed until a fresh complete all-up is observed. */
    void beginEpoch(long nextGeneration) {
        cancel(); generation = nextGeneration;
        sequence = lastSource = lastTick = -1;
        outputFailed = false;
    }

    /** Only the local MotionEvent owner may prove a fresh ACTION_DOWN after its current readiness epoch.
     * Raw snapshots still require actual all-up. This never repairs an output failure or an inherited contact. */
    boolean beginFreshLocalContact(long frameGeneration,long frameSequence,long sourceUptime,
            int[] ids,float[] xs,float[] ys) {
        if(outputFailed||known!=0||buttons!=0||generation<=0||frameGeneration!=generation
                ||frameSequence<0||frameSequence<=sequence||sourceUptime<0||sourceUptime<lastSource
                ||!validContacts(ids,xs,ys)||ids.length!=1){cancel();return false;}
        blocked=false;
        frame(frameGeneration,frameSequence,sourceUptime,true,ids,xs,ys);
        return !blocked&&!outputFailed;
    }

    /** Effective replay is a no-op, including while dragging or smoothing a live contact. */
    boolean configure(float value, boolean slowPrecision, boolean hold, int pacingValue) {
        float nextSpeed = Float.isFinite(value) ? Math.max(.5f, Math.min(4f, value)) : 2f;
        int nextSmoothing = TrackpadPointerPacing.normalize(pacingValue);
        if (speed == nextSpeed && precision == slowPrecision && holdToDrag == hold
                && smoothing == nextSmoothing) return false;
        cancel(); speed = nextSpeed; precision = slowPrecision; holdToDrag = hold;
        smoothing = nextSmoothing;
        feel.setFeel(feel.extra(), precision);
        return true;
    }

    /**
     * Scroll speed and direction, and extra acceleration. These change no gesture rules, so a live contact keeps
     * going (the next movement uses them).
     */
    private float scrollSpeed = BluetoothMouseSettings.DEFAULT_SCROLL;
    private boolean naturalScroll;
    void configureFeel(float scroll, boolean natural, float extraAcceleration) {
        scrollSpeed = BluetoothMouseSettings.normalizeScroll(scroll);
        naturalScroll = natural;
        feel.setFeel(extraAcceleration, precision);
    }

    boolean isBlocked() { return blocked; }
    boolean needsTick() { return pacedCount != 0; }

    /** A false validity flag also covers truncated input, uncertain identity and dropped frames. */
    void frame(long frameGeneration, long frameSequence, long sourceUptime, boolean valid,
            int[] ids, float[] xs, float[] ys) {
        if (generation <= 0 || frameGeneration != generation || frameSequence < 0
                || frameSequence <= sequence || sourceUptime < 0 || sourceUptime < lastSource) {
            cancel(); return;
        }
        boolean missingLiveFrame = known > 0 && sequence >= 0 && frameSequence != sequence + 1;
        sequence = frameSequence;
        lastSource = sourceUptime;
        if (!valid || !validContacts(ids, xs, ys)) { cancel(); return; }
        if (missingLiveFrame) cancel();
        if (ids.length == 0) {
            if (!blocked && !outputFailed) finishContact(sourceUptime);
            else resetContact();
            if (!outputFailed) blocked = false;
            return;
        }
        if (blocked || outputFailed) return;
        if (ids.length > 2) { cancel(); return; }
        if (known == 0) {
            downAt = sourceUptime;
            for (int i = 0; i < ids.length; i++) addContact(ids[i], xs[i], ys[i]);
            startHoldCandidate(xs[0], ys[0], sourceUptime);
            touchdownHold = ids.length == 1; heldBackX = heldBackY = 0; pointerMoved = false;
            peak = ids.length;
            if (peak == 2) beginPair();
            return;
        }

        int mask = 0, added = -1;
        int[] slots = new int[2];
        for (int i = 0; i < ids.length; i++) {
            int slot = find(ids[i]);
            if (slot < 0) {
                // A second finger can join once; an old identity may never be replaced.
                if (known != 1 || ids.length != 2 || pairRetiring || buttons != 0
                        || added >= 0 || moved || holdArmed) { cancel(); return; }
                added = i;
            } else {
                if ((activeMask & (1 << slot)) == 0) { cancel(); return; }
                mask |= 1 << slot;
            }
            slots[i] = slot;
        }
        // Validate the complete identity and coordinate transition before emitting any tail.
        // A delayed timer may not turn old segments into a catch-up burst at the next frame.
        if (added < 0 && known == 1 && !advancePacing(sourceUptime)) return;
        if (added >= 0) {
            if (mask != activeMask) { cancel(); return; }
            slots[added] = known;
            addContact(ids[added], xs[added], ys[added]);
            mask |= 1 << slots[added];
            peak = 2;
            holdArmed = false; touchdownHold = false;
            cancelPacing(); remainderX = remainderY = 0;
        }
        if (known == 1 && mask != activeMask) { cancel(); return; }
        if (known == 2 && mask != 3) {
            pairRetiring = true;
            cancelPacing();
        }

        float dx = 0, dy = 0;
        if (peak == 1) {
            dx = xs[0] - lastX[0]; dy = ys[0] - lastY[0];
            if (buttons == 0 && !holdArmed && !pointerMoved && sourceUptime - stillStartedAt >= HOLD_MS) armHold(sourceUptime);
        }
        for (int i = 0; i < ids.length; i++) {
            int slot = slots[i];
            float distance = (float) Math.hypot(xs[i] - lastX[slot], ys[i] - lastY[slot]);
            totalTravel += distance;
            maxExcursion = Math.max(maxExcursion,
                    (float) Math.hypot(xs[i] - startX[slot], ys[i] - startY[slot]));
            lastX[slot] = xs[i]; lastY[slot] = ys[i];
        }
        activeMask = mask;
        if (peak == 2) {
            if (added >= 0) { beginPair(); return; }
            if (!pairRetiring) movePair();
            return;
        }
        if (holdArmed) {
            float heldDx = lastX[0] - holdX, heldDy = lastY[0] - holdY;
            if (Math.hypot(heldDx, heldDy) < DRAG_START_SLOP) return;
            holdArmed = false; moved = true; pointerMoved = true; feel.reset(); feel.startMoving();
            if (sourceUptime - armedAt < DRAG_SETTLE_MS) {
                // The slide began right as the hold was recognized: plain cursor movement, full travel, no press.
                HoldGraceListener grace = holdGraceListener;
                if (grace != null) {
                    try { grace.graceMoved(sourceUptime - armedAt); }
                    catch (RuntimeException ignored) { /* Diagnostics never change input. */ }
                }
                movePointer(heldDx, heldDy, sourceUptime);
                startHoldCandidate(lastX[0], lastY[0], sourceUptime);
                return;
            }
            if (holdToDrag && !setButtons(LEFT)) return;
            // The press stays where the finger held; the first DRAG_START_SLOP of travel is dropped and only what
            // lies beyond it (a fast start) is applied.
            float held = (float) Math.hypot(heldDx, heldDy), keep = (held - DRAG_START_SLOP) / held;
            DragStartListener listener = dragStartListener;
            if (listener != null) {
                try { listener.dragStarted(heldDx * (1f - keep), heldDy * (1f - keep), sourceUptime - armedAt); }
                catch (RuntimeException ignored) { /* Diagnostics never change input. */ }
            }
            if (keep > 0f) movePointer(heldDx * keep, heldDy * keep, sourceUptime);
            startHoldCandidate(lastX[0], lastY[0], sourceUptime);
        } else {
            if (maxExcursion > STILL_SLOP || totalTravel > 12f) moved = true;
            stillTravel += (float) Math.hypot(dx, dy);
            if (Math.hypot(lastX[0] - stillStartX, lastY[0] - stillStartY) > HOLD_RADIUS || stillTravel > HOLD_TRAVEL)
                startHoldCandidate(lastX[0], lastY[0], sourceUptime);
            if (touchdownHold) {
                // Hold back the wobble of a finger that has just landed; release it once it really moves.
                heldBackX += dx; heldBackY += dy;
                if (Math.hypot(lastX[0] - startX[0], lastY[0] - startY[0]) <= TOUCH_JITTER) return;
                touchdownHold = false;
                dx = heldBackX; dy = heldBackY; heldBackX = heldBackY = 0;
            }
            if (!pointerMoved && (dx != 0f || dy != 0f)) {
                // The cursor starts moving: from here no hold arms in this touch.
                pointerMoved = true;
                startHoldCandidate(lastX[0], lastY[0], sourceUptime);
            }
            movePointer(dx, dy, sourceUptime);
        }
    }
    /** The finger has stayed for HOLD_MS: drag-ready (no button yet); a lift right-clicks, moving drags. */
    private void armHold(long now) {
        holdArmed = true; holdX = lastX[0]; holdY = lastY[0]; armedAt = now;
        touchdownHold = false; heldBackX = heldBackY = 0; // held-back wobble is dropped: the cursor stays put
        cancelPacing(); remainderX = remainderY = 0;
        if (holdListener != null) {
            try { holdListener.run(); } catch (RuntimeException ignored) { /* Feedback never changes input. */ }
        }
    }
    /**
     * A timer check, so a still finger that sends no new frames is still recognized on time (and the owner can
     * tick). Only arms; never presses a button or moves the pointer. True when it armed the hold now.
     */
    boolean holdCheck(long now) {
        if (blocked || outputFailed || known != 1 || peak != 1 || buttons != 0 || holdArmed || pointerMoved
                || now < lastSource || now - stillStartedAt < HOLD_MS) return false;
        armHold(now);
        return true;
    }
    /** Milliseconds until a pending hold would be recognized, or -1 when none is pending (none once moved). */
    long holdDelay(long now) {
        if (blocked || outputFailed || known != 1 || peak != 1 || buttons != 0 || holdArmed || pointerMoved) return -1;
        return Math.max(0L, HOLD_MS - (now - stillStartedAt));
    }

    private void startHoldCandidate(float x, float y, long now) {
        stillStartX = x; stillStartY = y; stillTravel = 0; stillStartedAt = now;
    }

    /** Timer time only advances smoothing; it never infers a hold or a contact transition. */
    void tick(long now) {
        if (now < 0 || lastTick >= 0 && now < lastTick) { cancel(); return; }
        lastTick = now;
        if (blocked || outputFailed || pacedCount == 0) return;
        advancePacing(now);
    }

    private boolean advancePacing(long now) {
        if (pacedCount == 0) return true;
        int window = TrackpadPointerPacing.windowMs(smoothing), x = 0, y = 0, keep = 0;
        for (int i = 0; i < pacedCount; i++) {
            long age = now - pacedAt[i];
            if (age > MAX_PACING_AGE_MS) { cancel(); return false; }
            // An earlier source event may follow a timer. Never undo already sent counts.
            long elapsed = Math.max(0, Math.min(window, age));
            int targetX = (int) (pacedX[i] * elapsed / window);
            int targetY = (int) (pacedY[i] * elapsed / window);
            if (Math.abs(targetX) < Math.abs(sentX[i])) targetX = sentX[i];
            if (Math.abs(targetY) < Math.abs(sentY[i])) targetY = sentY[i];
            x += targetX - sentX[i]; y += targetY - sentY[i];
            if (elapsed < window) {
                pacedAt[keep] = pacedAt[i]; pacedX[keep] = pacedX[i]; pacedY[keep] = pacedY[i];
                sentX[keep] = targetX; sentY[keep] = targetY;
                keep++;
            }
        }
        pacedCount = keep;
        return emitSplit(x, y, 0);
    }

    private void pace(int x, int y, long now) {
        if (smoothing == TrackpadPointerPacing.OFF) { emitSplit(x, y, 0); return; }
        int pendingX = Math.abs(x), pendingY = Math.abs(y), netX = 0, netY = 0;
        for (int i = 0; i < pacedCount; i++) {
            pendingX += Math.abs(pacedX[i] - sentX[i]);
            pendingY += Math.abs(pacedY[i] - sentY[i]);
            netX += pacedX[i] - sentX[i]; netY += pacedY[i] - sentY[i];
        }
        // Preserve an intentional reversal instead of cancelling its path by summation.
        if ((long) x * netX < 0 || (long) y * netY < 0) {
            if (!finishPacing(now)) return;
            pendingX = Math.abs(x); pendingY = Math.abs(y);
        }
        if (pacedCount == PACING_CAPACITY || pendingX > MAX_COUNTS || pendingY > MAX_COUNTS) {
            cancel(); return;
        }
        int slot = pacedCount++;
        pacedAt[slot] = now; pacedX[slot] = x; pacedY[slot] = y;
        sentX[slot] = sentY[slot] = 0;
    }

    private void cancelPacing() { pacedCount = 0; }

    private boolean finishPacing(long now) {
        int x = 0, y = 0;
        for (int i = 0; i < pacedCount; i++) {
            if (now < pacedAt[i] || now - pacedAt[i] > MAX_PACING_AGE_MS) {
                cancel(); return false;
            }
            x += pacedX[i] - sentX[i]; y += pacedY[i] - sentY[i];
        }
        cancelPacing();
        return emitSplit(x, y, 0);
    }

    private static boolean validContacts(int[] ids, float[] xs, float[] ys) {
        if (ids == null || xs == null || ys == null || ids.length != xs.length
                || ids.length != ys.length || ids.length > 32) return false;
        for (int i = 0; i < ids.length; i++) {
            if (ids[i] < 0 || !Float.isFinite(xs[i]) || !Float.isFinite(ys[i])
                    || xs[i] < 0 || ys[i] < 0 || xs[i] > CONTACT_LIMIT || ys[i] > CONTACT_LIMIT)
                return false;
            for (int j = 0; j < i; j++) if (ids[i] == ids[j]) return false;
        }
        return true;
    }

    private int find(int id) {
        for (int i = 0; i < known; i++) if (contactIds[i] == id) return i;
        return -1;
    }

    private void addContact(int id, float x, float y) {
        int slot = known++;
        contactIds[slot] = id;
        lastX[slot] = startX[slot] = x; lastY[slot] = startY[slot] = y;
        activeMask |= 1 << slot;
    }

    private void beginPair() {
        scrollOriginY = scrollLastY = (lastY[0] + lastY[1]) * .5f;
    }

    private void movePair() {
        float centerY = (lastY[0] + lastY[1]) * .5f;
        if (!scroll) {
            float distance = centerY - scrollOriginY;
            if (Math.abs(distance) < SCROLL_SLOP) return;
            scroll = true;
            scrollLastY = scrollOriginY + Math.copySign(SCROLL_SLOP, distance);
        }
        // A downward two-finger swipe scrolls content downward (negative mouse wheel); Unless natural scrolling
        // is on (content follows the fingers), at the chosen scroll speed.
        float steps = (centerY - scrollLastY) / UNITS_PER_WHEEL * scrollSpeed;
        wheelRemainder += naturalScroll ? steps : -steps;
        scrollLastY = centerY;
        int wheel = (int) wheelRemainder; wheelRemainder -= wheel;
        if (wheel != 0) emitSplit(0, 0, wheel);
    }

    private void movePointer(float dx, float dy, long now) {
        if (buttons == 0 && (precision || feel.extra() > 0f)) {  // Extra acceleration too
            if (!feel.apply(dx, dy, now)) return;
            dx = feel.x(); dy = feel.y();
        }
        remainderX += dx * 2f * speed; remainderY += dy * 2f * speed;
        int x = (int) remainderX, y = (int) remainderY;
        remainderX -= x; remainderY -= y;
        if (Math.abs((long) x) > MAX_COUNTS || Math.abs((long) y) > MAX_COUNTS) {
            cancel(); return;
        }
        if (x == 0 && y == 0) return;
        if (buttons != 0) emitSplit(x, y, 0);
        else pace(x, y, now);
    }

    private void finishContact(long now) {
        if (known == 0) { resetContact(); return; }
        if (!finishPacing(now)) return;
        if (buttons != 0) setButtons(0);
        // Only a hold at the start of a touch right-clicks; a lift after moving the cursor never does.
        else if (peak == 1 && !pointerMoved && (holdArmed || now - stillStartedAt >= HOLD_MS)) pulse(RIGHT);
        else if (!scroll && now - downAt <= MAX_TAP_MS && maxExcursion <= TAP_SLOP
                && totalTravel <= 24f) {
            if (pulse(peak == 2 ? RIGHT : LEFT) && tapListener != null) tapListener.run();
        }
        resetContact();
    }

    private boolean pulse(int value) {
        return setButtons(value) && setButtons(0);
    }

    private boolean setButtons(int value) {
        cancelPacing();
        if (buttons == value) return true;
        if (!send(value, 0, 0, 0)) return false;
        buttons = value;
        return true;
    }

    /** Each logical sample is at most 27 signed-byte reports; preserve its complete distance. */
    private boolean emitSplit(int dx, int dy, int wheel) {
        if (blocked || outputFailed || Math.abs((long) dx) > MAX_COUNTS
                || Math.abs((long) dy) > MAX_COUNTS || Math.abs((long) wheel) > MAX_COUNTS) {
            cancel(); return false;
        }
        while (dx != 0 || dy != 0 || wheel != 0) {
            int x = Math.max(-127, Math.min(127, dx));
            int y = Math.max(-127, Math.min(127, dy));
            int w = Math.max(-127, Math.min(127, wheel));
            if (!send(buttons, x, y, w)) return false;
            dx -= x; dy -= y; wheel -= w;
        }
        return true;
    }

    private boolean send(int nextButtons, int dx, int dy, int wheel) {
        if (outputFailed) return false;
        if (output.report(nextButtons, dx, dy, wheel)) return true;
        // Stop immediately. A failed transport owns its final release/disconnect policy;
        // recursively offering a release to the same full/failed queue would be unsafe.
        outputFailed = true; buttons = 0; blocked = true;
        resetContact();
        return false;
    }

    /** Releases an accepted down edge once, drops every tail, then requires actual all-up. */
    void cancel() {
        blocked = true;
        cancelPacing();
        if (buttons != 0 && !outputFailed) {
            buttons = 0;
            send(0, 0, 0, 0);
        }
        resetContact();
    }

    private void resetContact() {
        cancelPacing(); feel.reset();
        known = activeMask = peak = 0;
        moved = holdArmed = pairRetiring = scroll = touchdownHold = false;
        heldBackX = heldBackY = 0;
        maxExcursion = totalTravel = remainderX = remainderY = wheelRemainder = 0;
    }
}
