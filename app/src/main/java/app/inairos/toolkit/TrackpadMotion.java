package app.inairos.toolkit;

/** Contact recognition with explicit button release on lift, cancel or ownership change. */
final class TrackpadMotion {
    /**
     * The centre hold is 500 ms: a short rest before sliding armed a drag.
     * A slide that starts within DRAG_SETTLE_MS of the hold arming moves the cursor (full travel) instead of dragging,
     * as on the Bluetooth trackpad. Lifting an armed hold still right-clicks.
     */
    static final long CENTER_HOLD_MS = 500L;
    static final long EDGE_HOLD_MS = 600L;
    static final long DRAG_SETTLE_MS = 200L;
    private long holdArmedAt;
    static long holdThresholdMs(boolean centerReserved) {
        return centerReserved ? CENTER_HOLD_MS : EDGE_HOLD_MS;
    }
    /**
     * Once the finger has left the touch-start hold allowance (12 px, 40 px of travel) in this contact, no hold
     * arms for the rest of it (hold() answers MOVED): a drag starts only from a still finger at the start of a touch.
     * The 813 mid-move hold (a 600 ms pause after moving) armed drags "randomly" during slow aiming. Holds at the start
     * of a touch (and the centre hold the Center + Home/Volume chords use) are unchanged.
     */
    private boolean tightHold;
    enum HoldResult { PRESSED, ARMED, INELIGIBLE, DISABLED, CONTACT, ALREADY_PRESSED, ALREADY_ARMED, EARLY, MOVED }
    interface Output { void move(int x, int y); void click(int button);
        default void movePointer(int x, int y) { move(x, y); }
        default void endPointer(boolean complete) {}
        default void swipeResult(String result, int contacts, float distance) {}
        default void tapResult(String result,long duration,float travel) {}
        default void pointerGuardResult(String outcome,int rejected,float firstDx,float firstDy,
                long firstGapMs,int coherentSamples) {}
        default boolean liveSwipes() { return false; }
        default void liveSwipe(int action,float x,float y,long time) {}
        default void swipe(float startX, float startY, float endX, float endY, long duration) {}
        default void swipeTrace(float[] points) {
            int end=points.length-3;
            swipe(points[0]*416,points[1]*416,points[end]*416,points[end+1]*416,(long)points[end+2]);
        }
        default void setPressed(boolean pressed) {}
        /** Mouse-wheel steps at the cursor (HID: vertical positive = up, horizontal positive = right). */
        default void wheel(int horizontal, int vertical) {}
        /** A slide right after a hold armed moved the cursor instead of dragging (diagnostics only). */
        default void holdGraceMove(long msSinceArmed) {} }
    private final Output output;
    private final LiveSwipeContact liveSwipe;
    private int previous, peak;
    private long downAt;
    private float lastX, lastY, travel, holdStartX, holdStartY, holdTravel;
    private long holdStartedAt;
    private boolean blocked;
    private String blockedReason="none";
    // Recovery is pointer-only until a real all-up, including across cancel/ownership loss.
    private boolean pointerRecovery;
    private int pointerJumpCount, pointerCoherentSamples;
    private float pointerFirstDx, pointerFirstDy;
    private long pointerFirstGapMs;
    boolean pointerRecoveryActive() { return pointerRecovery; }
    private final StringBuilder contactTrace=new StringBuilder();
    private void block(String reason) { output.endPointer(false); if(!blocked) blockedReason=reason; blocked=true; deferredPress=false; holdArmed=false; liveSwipe.cancel(); }
    private boolean pressed, tapEnabled = true, holdEnabled = true;
    private boolean configured;
    boolean hasHeldButton() { return pressed; }
    private boolean deferredPress;
    /** A hold armed and the finger hasn't moved off yet: lifting right-clicks. Cleared by
     *  movement past the slop, a second finger, a shortcut/ownership block or cancel. */
    private boolean holdArmed;
    /** Whether moving off an armed hold starts a drag (Hold to drag on) or just moves the cursor. */
    private boolean deferredDrag;
    private float deferredStartX, deferredStartY;
    /**
     * Moving this far off an armed hold starts the drag, and this first travel is dropped rather than
     * replayed (733 replayed it; travel beyond it in the same frame still counts): as the finger starts to push its
     * contact point rolls, mostly downward, and replaying it pulled the cursor off the grab point.
     */
    private static final float CENTER_DRAG_START_SLOP = 6f;
    /**
     * Until the finger leaves LANDING_JITTER from where it landed, its motion is held back: dropped if a hold arms
     * (the cursor stays where you pressed), replayed in full once it really moves (as the Bluetooth trackpad since 811).
     */
    private static final float LANDING_JITTER = 4f;
    private boolean landing;
    private float landX, landY, landHeldX, landHeldY, landOutX, landOutY;
    private static final float HELD_DRAG_GAIN = 0.75f;
    private static final float HELD_DRAG_MAX_GAIN = 1.25f;
    private static final float SLOW_DRAG_FULL_BELOW = 40f;
    private static final float SLOW_DRAG_OFF_ABOVE = 120f;
    // Small reports can move INAIR's cursor without moving its window. Combine
    // only held-drag motion; never change total distance or ordinary pointing.
    private static final int HELD_REPORT_MIN = 12;
    private static final long HELD_REPORT_MAX_WAIT_MS = 90L;
    private float speed = 2f, remainderX, remainderY, heldPath;
    /** PC-style pointer (start slop + precision at slow speed) for ordinary pointing. Off
     *  until the app turns it on, so a helper without the setting keeps the classic multiplier. */
    private final TrackpadPointerFeel feel = new TrackpadPointerFeel();
    private boolean smoothPointer;
    private int slowDragAssist = TrackpadSlowDragAssist.STANDARD;
    private long lastHeldMotionAt = -1L;
    private final TrackpadDragAxis dragAxis = new TrackpadDragAxis();
    private int heldPendingX, heldPendingY;
    private long heldReportStarted = -1L;
    private float swipeStartX, swipeStartY, swipeEndX, swipeEndY;
    private long swipeStarted, swipeEnded;
    private boolean swipeSeen, swipeFinished;
    private static final long DROPOUT_MS=120;
    private long dropoutAt=-1;
    private boolean dropoutMoved;
    private final SwipeTrace trace=new SwipeTrace();
    private static final int[] NO_IDS=new int[0];
    private static final float[] NO_COORDS=new float[0];
    private boolean identityContact, identitySwipeIntent;
    private int identityCount, identityActiveMask;
    private final int[] identities=new int[2];
    private final float[] identityX=new float[2],identityY=new float[2];
    private final float[] identityStartX=new float[2],identityStartY=new float[2];
    private long identityLastAt=-1;
    private float identityMaxTravel;
    boolean configure(float speed, boolean tap, boolean hold) {
        return configure(speed, tap, hold, TrackpadSlowDragAssist.STANDARD);
    }
    /** Owner thread: replaying effective settings must not cancel an ongoing contact. */
    boolean configure(float speed, boolean tap, boolean hold, int assistLevel) {
        float normalizedSpeed = Float.isFinite(speed) ? Math.max(.5f, Math.min(4f, speed)) : 2f;
        int normalizedAssist = TrackpadSlowDragAssist.normalize(assistLevel);
        if (configured && this.speed == normalizedSpeed && tapEnabled == tap
                && holdEnabled == hold && slowDragAssist == normalizedAssist) return false;
        cancel(); this.speed = normalizedSpeed;
        tapEnabled = tap; holdEnabled = hold;
        slowDragAssist = normalizedAssist;
        configured = true;
        return true;
    }
    private void release() { release(false); }
    private void release(boolean completeDrag) {
        if (pressed && completeDrag && !blocked) flushHeldMotion();
        if (pressed) { pressed = false; output.setPressed(false); }
        heldPath = 0f;
        lastHeldMotionAt = -1L;
        heldPendingX = heldPendingY = 0;
        heldReportStarted = -1L;
        dragAxis.reset();
    }
    private void flushHeldMotion() {
        if (heldPendingX != 0 || heldPendingY != 0)
            output.move(heldPendingX, heldPendingY);
        heldPendingX = heldPendingY = 0;
        heldReportStarted = -1L;
    }
    private void emitPointerMotion(int x, int y, long now) {
        if (x == 0 && y == 0) {
            if (pressed && heldReportStarted >= 0
                    && now - heldReportStarted >= HELD_REPORT_MAX_WAIT_MS)
                flushHeldMotion();
            return;
        }
        if (!pressed) { output.movePointer(x, y); return; }
        if (heldReportStarted < 0) heldReportStarted = now;
        heldPendingX += x;
        heldPendingY += y;
        if ((long) heldPendingX * heldPendingX + (long) heldPendingY * heldPendingY
                    >= HELD_REPORT_MIN * HELD_REPORT_MIN
                || now - heldReportStarted >= HELD_REPORT_MAX_WAIT_MS)
            flushHeldMotion();
    }
    /** Precision at grab, then more travel across a short Pod-screen swipe. */
    private float motionGain(float dx, float dy, long now) {
        if (!pressed) return 1f;
        float distance = (float) Math.hypot(dx, dy);
        float midpoint = heldPath + distance * 0.5f;
        heldPath += distance;
        float ramp = Math.max(0f, Math.min(1f, (midpoint - 6f) / 18f));
        float base = HELD_DRAG_GAIN + (HELD_DRAG_MAX_GAIN - HELD_DRAG_GAIN) * ramp;
        long elapsed = lastHeldMotionAt < 0 ? 0 : now - lastHeldMotionAt;
        lastHeldMotionAt = now;
        if (!dragAxis.straight() || elapsed <= 0 || distance == 0f) return base;
        // Extra travel is for slow, clearly straight drags only. Fast and
        // diagonal movement retain build 508's gain and cursor behavior.
        float seconds = Math.max(8L, Math.min(80L, elapsed)) / 1000f;
        float unitsPerSecond = distance / seconds;
        float slow = Math.max(0f, Math.min(1f,
                (SLOW_DRAG_OFF_ABOVE - unitsPerSecond)
                        / (SLOW_DRAG_OFF_ABOVE - SLOW_DRAG_FULL_BELOW)));
        return base * (1f + TrackpadSlowDragAssist.boost(slowDragAssist) * slow);
    }
    /** Settings > Trackpad "PC-style pointer". Held drags keep their own gain either way. */
    void setSmoothPointer(boolean smooth) {
        if (smoothPointer == smooth) return;
        output.endPointer(false); smoothPointer = smooth; feel.reset();
        feel.setFeel(feel.extra(), smooth);
    }

    /**
     * Extra acceleration (fast swipes go farther; held drags unchanged) and two fingers scrolling like a
     * mouse wheel at the cursor instead of dragging the content. The wheel uses Scroll's speed and direction
     * ({@link CircularGestureView#scrollFactor()}); a two-finger tap still right-clicks.
     */
    static final float WHEEL_SLOP = 10f;
    private boolean wheelScroll;
    private int wheelAxis;  // 0 undecided, 1 horizontal, 2 vertical
    private float wheelRemainder;
    void configureFeel(float extra, boolean wheel) {
        if (wheelScroll != wheel) { cancel(); wheelScroll = wheel; }
        feel.setFeel(extra, smoothPointer);
    }
    boolean diagnosticWheel() { return wheelScroll; }

    /** Wheel steps for one two-finger frame's centroid movement. */
    private void wheelMove(float dx, float dy) {
        if (wheelAxis == 0) {
            float tx = swipeEndX - swipeStartX, ty = swipeEndY - swipeStartY;
            if (Math.hypot(tx, ty) < WHEEL_SLOP) return;
            wheelAxis = Math.abs(tx) > Math.abs(ty) ? 1 : 2;
            return;  // the slop itself never scrolls
        }
        float factor = CircularGestureView.scrollFactor() / GestureCoordinates.SCROLL_STEP;
        // Natural: fingers down = content down = scroll up (positive wheel); fingers right = scroll left (negative pan).
        wheelRemainder += wheelAxis == 2 ? dy * factor : -dx * factor;
        int steps = (int) wheelRemainder;
        if (steps == 0) return;
        wheelRemainder -= steps;
        steps = Math.max(-127, Math.min(127, steps));
        if (wheelAxis == 2) output.wheel(0, steps); else output.wheel(steps, 0);
    }
    float diagnosticSpeed() { return speed; }
    boolean diagnosticPrecision() { return smoothPointer; }
    private void movePointer(float dx, float dy, long now) {
        if (pressed) {
            dragAxis.move(dx, dy);
            dx = dragAxis.x();
            dy = dragAxis.y();
        } else if (smoothPointer || feel.extra() > 0f) {  // Extra acceleration too
            if (!feel.apply(dx, dy, now)) return;
            dx = feel.x();
            dy = feel.y();
        }
        float gain = motionGain(dx, dy, now);
        remainderX += dx * 2 * speed * gain;
        remainderY += dy * 2 * speed * gain;
        int mx = (int) remainderX, my = (int) remainderY;
        remainderX -= mx;
        remainderY -= my;
        emitPointerMotion(mx, my, now);
    }
    HoldResult hold(long now, boolean allowed) { return hold(now, allowed, false); }
    long holdDelayMs(long now, boolean centerReserved) {
        long threshold = holdThresholdMs(centerReserved);
        return Math.max(0L, threshold - (now - holdStartedAt));
    }
    private void startHoldCandidate(float x, float y, long now) {
        holdStartX = x; holdStartY = y; holdTravel = 0; holdStartedAt = now;
    }
    /** A new contact starts with the touch-start hold rule. */
    private void beginHoldContact(float x, float y, long now) {
        tightHold = false;
        startHoldCandidate(x, y, now);
        landing = true; landX = x; landY = y; landHeldX = landHeldY = 0;
    }
    /**
     * At lift, a slow small nudge that stayed within LANDING_JITTER and was neither a tap nor a hold still moves
     * the cursor (its held-back motion is replayed), so fine positioning is not lost. A tap or a hold never moves it.
     */
    private void replayLandingAtLift(long now) {
        boolean tap = tapEnabled && Math.max(0L, now - downAt) <= 300 && travel <= 12;
        if (landing && !holdArmed && !pressed && !deferredPress && !blocked && !pointerRecovery && peak == 1 && !tap
                && (landHeldX != 0f || landHeldY != 0f)) movePointer(landHeldX, landHeldY, now);
        landing = false; landHeldX = landHeldY = 0;
    }
    /** Whether this frame moves the pointer (by landOutX/landOutY); see LANDING_JITTER. */
    private boolean landingRelease(float x, float y, float dx, float dy) {
        if (!landing) { landOutX = dx; landOutY = dy; return true; }
        landHeldX += dx; landHeldY += dy;
        if (Math.hypot(x - landX, y - landY) <= LANDING_JITTER) return false;
        landing = false; landOutX = landHeldX; landOutY = landHeldY; landHeldX = landHeldY = 0;
        return true;
    }
    private void updateHoldCandidate(float x, float y, float dx, float dy, long now) {
        if (pressed || deferredPress || tightHold) return;
        holdTravel += (float) Math.hypot(dx, dy);
        if (Math.hypot(x - holdStartX, y - holdStartY) > 12f || holdTravel > 40f) {
            tightHold = true; // The finger is moving: no hold arms for the rest of this contact
            startHoldCandidate(x, y, now);
        }
    }
    HoldResult hold(long now, boolean allowed, boolean deferCenterPress) {
        if (!allowed) return HoldResult.INELIGIBLE;
        if (blocked || pointerRecovery || previous != 1 || peak != 1) return HoldResult.CONTACT;
        if (pressed) return HoldResult.ALREADY_PRESSED;
        if (deferredPress || holdArmed) return HoldResult.ALREADY_ARMED;
        // Once the finger has moved in this contact no hold arms (a drag starts only from a still finger at the
        // start of a touch); the owner's timer stops on MOVED.
        if (tightHold) return HoldResult.MOVED;
        if (holdDelayMs(now, deferCenterPress) > 0) return HoldResult.EARLY;
        // Arming owns the stationary pointer immediately, including any queued pre-hold jitter.
        output.endPointer(false);
        // Every hold arms without a mouse-down (only the center hold did, for Center +
        // Home/Volume). Lifting from here right-clicks; moving off starts the drag (Hold to drag
        // on) or simply moves the cursor (off). A shortcut claiming the contact cancels both.
        deferredPress = true;
        deferredDrag = holdEnabled;
        holdArmed = true;
        holdArmedAt = now;
        landing = false; landHeldX = landHeldY = 0; // The held-back landing wobble is dropped
        deferredStartX = lastX; deferredStartY = lastY;
        return HoldResult.ARMED;
    }
    /** Keep the pointer on its target while a hold is armed; moving off starts the drag (or, with
     *  Hold to drag off, ordinary pointing). Returns true when it handled this frame's motion. */
    private boolean deferCenterMotion(float x, float y, long now) {
        if (!deferredPress) return false;
        float totalX = x - deferredStartX, totalY = y - deferredStartY;
        if (Math.hypot(totalX, totalY) < CENTER_DRAG_START_SLOP)
            return true;
        deferredPress = false;
        holdArmed = false;
        // Moving off a hold: no further hold arms in this contact (Hold to drag off just moves the cursor).
        tightHold = true; startHoldCandidate(x, y, now);
        remainderX = remainderY = 0;
        feel.startMoving();
        if (now - holdArmedAt < DRAG_SETTLE_MS) {
            // The slide began right as the hold armed: plain cursor movement, full travel, no press.
            output.holdGraceMove(now - holdArmedAt);
            movePointer(totalX, totalY, now);
            return true;
        }
        if (deferredDrag) {
            pressed = true;
            heldPath = 0f;
            lastHeldMotionAt = -1L;
            heldPendingX = heldPendingY = 0;
            heldReportStarted = -1L;
            dragAxis.reset();
            output.setPressed(true);
        }
        // The press stays where the finger held; the first CENTER_DRAG_START_SLOP of travel is dropped (733
        // replayed it all) and only what lies beyond it (a fast start) is applied.
        float total = (float) Math.hypot(totalX, totalY), keep = (total - CENTER_DRAG_START_SLOP) / total;
        if (keep > 0f) movePointer(totalX * keep, totalY * keep, now);
        return true;
    }
    TrackpadMotion(Output output) { this.output = output; liveSwipe=new LiveSwipeContact(output::liveSwipe); }
    void cancel() { output.endPointer(false); liveSwipe.cancel(); deferredPress=false; holdArmed=false; blocked=true; reportPointerGuard("cancelled"); release(); previous = 0; peak = 0; blockedReason="ownership change";
        swipeSeen = swipeFinished = false; remainderX = remainderY = 0; feel.reset();
        dropoutAt=-1; dropoutMoved=false; resetIdentities(); }

    private void resetIdentities() {
        identityContact=false; identitySwipeIntent=false; identityCount=identityActiveMask=0;
        identityLastAt=-1; identityMaxTravel=0;
    }

    private void rejectIdentityFrame(String reason) {
        identityContact=true; block(reason); release();
    }

    private void notePointerJump(float dx,float dy,long now) {
        if(pointerJumpCount==0) {
            pointerFirstDx=dx; pointerFirstDy=dy;
            pointerFirstGapMs=identityLastAt<0?-1:now-identityLastAt;
        }
        pointerJumpCount=Math.min(9999,pointerJumpCount+1);
    }
    private void reportPointerGuard(String outcome) {
        if(pointerJumpCount==0)return;
        output.pointerGuardResult(outcome,pointerJumpCount,pointerFirstDx,pointerFirstDy,
                pointerFirstGapMs,pointerCoherentSamples);
        pointerJumpCount=pointerCoherentSamples=0;
        pointerFirstDx=pointerFirstDy=0; pointerFirstGapMs=0;
    }
    /** Drop the suspect delta and pending motion; never replay the missing distance. */
    private void reanchorPointer(int slot,float x,float y,long now) {
        output.endPointer(false);
        pointerRecovery=true;
        remainderX=remainderY=0;
        feel.reset(); feel.startMoving();
        identityX[slot]=x; identityY[slot]=y;
        identityActiveMask=1<<slot; previous=1;
        identityLastAt=now; lastX=x; lastY=y;
    }

    /** Stable tracking IDs let landing/lifting frames retain movement without centroid jumps. */
    void frame(int[] ids,float[] xs,float[] ys,long now,boolean suppress) {
        if (ids==null||xs==null||ys==null||ids.length!=xs.length||ids.length!=ys.length) {
            rejectIdentityFrame("invalid contact frame"); return;
        }
        int count=ids.length;
        if (count > 1) output.endPointer(false);
        if (count != 1) deferredPress = false;
        if (count > 1) holdArmed = false;
        if (count==0&&!identityContact) { frame(0,lastX,lastY,now,suppress); return; }
        if(pointerRecovery&&count>1)block("contact changed after pointer recovery");
        if (suppress) { block("shortcut or not-ready"); release(); }
        if (pressed&&count!=1) { release(count==0); block("held mouse button"); }
        if (now<0||identityLastAt>=0&&now<identityLastAt) {
            rejectIdentityFrame("invalid input time");
            if (count==0) finishIdentityContact(now);
            return;
        }
        if (count==0) { finishIdentityContact(now); return; }
        if (count>2) { peak=Math.max(peak,count); rejectIdentityFrame("more than two contacts"); return; }
        for (int i=0;i<count;i++) {
            if (ids[i]<0||!Float.isFinite(xs[i])||!Float.isFinite(ys[i])
                    ||i>0&&ids[i]==ids[0]) {
                rejectIdentityFrame("invalid contact identity or coordinates"); return;
            }
        }
        if (!identityContact&&previous>0) rejectIdentityFrame("input identity format changed");
        if (previous==0) {
            resetIdentities(); identityContact=true;
            downAt=now; peak=count; travel=0; remainderX=remainderY=0; feel.reset();
            beginHoldContact(xs[0], ys[0], now);
            swipeSeen=swipeFinished=false; dropoutAt=-1; dropoutMoved=false;
            contactTrace.setLength(0);
        }
        identityContact=true;
        peak=Math.max(peak,count);
        if (count==2&&swipeSeen&&swipeFinished
                &&(previous!=1||dropoutAt<0||now-dropoutAt>DROPOUT_MS)) {
            rejectIdentityFrame("second contact returned after tolerance"); return;
        }
        double sumX=0,sumY=0,deltaX=0,deltaY=0;
        int present=0,matched=0;
        boolean ignoreSurvivorJump=false;
        for (int i=0;i<count;i++) {
            int slot=0;
            while(slot<identityCount&&identities[slot]!=ids[i])slot++;
            if (slot==identityCount) {
                if(identityCount==2) { rejectIdentityFrame("contact identity replaced"); return; }
                identities[slot]=ids[i]; identityStartX[slot]=xs[i]; identityStartY[slot]=ys[i];
                identityCount++;
            } else if ((identityActiveMask&(1<<slot))==0
                    &&(previous!=1||count!=2||dropoutAt<0||now-dropoutAt>DROPOUT_MS)) {
                rejectIdentityFrame("contact identity replaced"); return;
            }
            if ((identityActiveMask&(1<<slot))!=0) {
                float dx=xs[i]-identityX[slot],dy=ys[i]-identityY[slot];
                float limit=peak==2&&count==1?96f:64f;
                if(Math.abs(dx)>limit||Math.abs(dy)>limit) {
                    if(peak==2&&count==1)ignoreSurvivorJump=true;
                    else {
                        if(!blocked)notePointerJump(dx,dy,now);
                        // Only unpressed ordinary pointing may recover. All gesture/ownership
                        // failures retain their existing all-up quarantine.
                        if(!blocked&&previous==1&&peak==1&&count==1&&!pressed&&!holdArmed&&!deferredPress
                                &&Float.isFinite(dx)&&Float.isFinite(dy)) {
                            reanchorPointer(slot,xs[i],ys[i],now);
                        } else rejectIdentityFrame("coordinate jump");
                        return;
                    }
                }
                deltaX+=dx; deltaY+=dy; matched++;
            }
            identityMaxTravel=Math.max(identityMaxTravel,(float)Math.hypot(
                    xs[i]-identityStartX[slot],ys[i]-identityStartY[slot]));
            // Copy every coordinate; caller-owned arrays must not become history.
            identityX[slot]=xs[i]; identityY[slot]=ys[i]; present|=1<<slot;
            sumX+=xs[i]; sumY+=ys[i];
        }
        if(previous>0&&matched==0) { rejectIdentityFrame("contact identity replaced"); return; }
        float x=(float)(sumX/count),y=(float)(sumY/count);
        float dx=matched==0?0:(float)(deltaX/matched),dy=matched==0?0:(float)(deltaY/matched);
        if(contactTrace.length()<1800)contactTrace.append(count).append(':')
                .append(Math.round(x)).append(',').append(Math.round(y)).append('@').append(now-downAt).append(' ');
        if(count==2&&!swipeSeen) {
            swipeSeen=true;
            // The matched delta spans the preceding sample, not the whole time
            // since the first finger landed. Preserve precisely that interval.
            swipeStarted=previous>0&&matched>0&&identityLastAt>=0?identityLastAt:now;
            // The new finger contributes position, not a false motion jump. Retain
            // the already-present finger's delta in this first two-contact frame.
            swipeStartX=swipeEndX=x-dx; swipeStartY=swipeEndY=y-dy;
            trace.begin(swipeStartX,swipeStartY,swipeStarted);
            wheelAxis=0; wheelRemainder=0f;
            if(output.liveSwipes()&&!blocked&&!wheelScroll)liveSwipe.begin(swipeStartX,swipeStartY,swipeStarted);
        }
        if(previous==2&&count==1) {
            swipeFinished=true; dropoutAt=now; dropoutMoved=false;
        } else if(count==2&&swipeFinished) {
            swipeFinished=false; dropoutAt=-1; dropoutMoved=false;
        }
        if(!blocked&&peak==1&&matched>0) {
            if(pointerRecovery&&(dx!=0||dy!=0))pointerCoherentSamples=Math.min(9999,pointerCoherentSamples+1);
            travel+=(float)Math.hypot(dx,dy);
            updateHoldCandidate(x, y, dx, dy, now);
            if (!deferCenterMotion(x,y,now) && landingRelease(x, y, dx, dy)) movePointer(landOutX, landOutY, now);
        }
        boolean followSurvivor=count==1&&swipeFinished&&dropoutAt>=0
                &&now-dropoutAt<=DROPOUT_MS&&!ignoreSurvivorJump;
        if(!blocked&&peak==2&&swipeSeen&&(count==2||followSurvivor)) {
            swipeEndX+=dx; swipeEndY+=dy; swipeEnded=now;
            if(followSurvivor)dropoutMoved=true;
            identitySwipeIntent|=Math.hypot(swipeEndX-swipeStartX,swipeEndY-swipeStartY)>16;
            // Multiple frames may share one millisecond. Do not replace the anchor
            // with that millisecond's endpoint; append it at the next real time.
            if(now>swipeStarted)trace.add(swipeEndX,swipeEndY,now);
            if(wheelScroll&&count==2)wheelMove(dx,dy);
        }
        if(output.liveSwipes()&&swipeSeen&&!blocked&&peak==2&&!wheelScroll)
            liveSwipe.move(swipeEndX,swipeEndY,now);
        identityActiveMask=present; identityLastAt=now;
        previous=count; lastX=x; lastY=y;
    }

    private void finishIdentityContact(long now) {
        if (previous > 0) replayLandingAtLift(now);
        output.endPointer(previous > 0 && peak == 1 && !blocked && !pressed);
        if(output.liveSwipes()&&swipeSeen&&!blocked&&peak==2&&!wheelScroll)liveSwipe.end(swipeEndX,swipeEndY,now);
        if(swipeSeen&&!blocked&&now>swipeStarted&&(previous==2
                ||previous==1&&dropoutMoved&&now-dropoutAt<=DROPOUT_MS))
            trace.add(swipeEndX,swipeEndY,now);
        long duration=Math.max(0,now-downAt);
        // Lifting an armed hold that never moved off: right-click; Not a mid-move hold.
        boolean holdRightClick=holdArmed&&!blocked&&!pointerRecovery&&peak==1;
        holdArmed=false;
        if(previous>0&&peak==1)output.tapResult(blocked?blockedReason:
                pointerRecovery?"pointer recovery; click suppressed":
                holdRightClick?"hold right-click":
                !tapEnabled?"tap disabled":duration>300?"over tap duration":
                travel>12?"over tap movement":"recognized",duration,travel);
        float distance=(float)Math.hypot(swipeEndX-swipeStartX,swipeEndY-swipeStartY);
        if(holdRightClick) {
            output.click(2);
        } else if(wheelScroll&&!blocked&&!pointerRecovery&&peak==2&&swipeSeen&&identitySwipeIntent) {
            output.swipeResult("wheel scroll",peak,distance);  // Already scrolled while moving
        } else if(!blocked&&!pointerRecovery&&peak==2&&swipeSeen&&identitySwipeIntent) {
            float[] points=trace.normalized();
            // Duplicate-millisecond points can collapse an out-and-back path.
            // Do not replay a stationary/under-slop touch as an accidental click.
            boolean usable=points!=null&&(output.liveSwipes()||hasSwipeExcursion(points));
            if(usable&&!output.liveSwipes())output.swipeTrace(points);
            output.swipeResult(usable?"recognized":"invalid trace",peak,distance);
        } else if(previous>0&&!blocked&&!pointerRecovery&&duration<=300
                &&(peak==2?identityMaxTravel<=12&&!identitySwipeIntent:tapEnabled&&travel<=12)) {
            output.click(peak==2?2:1);
        }
        if(peak>=2&&(blocked||!swipeSeen||!identitySwipeIntent))
            output.swipeResult((blocked?blockedReason:!swipeSeen?"no two-finger segment":"below swipe distance")
                    +" frames="+contactTrace,peak,distance);
        reportPointerGuard(blocked?"blocked":"reanchored");
        pointerRecovery=false;
        release(); previous=peak=0; blocked=false; blockedReason="none";
        swipeSeen=swipeFinished=false; dropoutAt=-1; dropoutMoved=false;
        remainderX=remainderY=0; feel.reset(); resetIdentities();
    }

    private static boolean hasSwipeExcursion(float[] points) {
        for(int i=3;i<points.length;i+=3)
            if(Math.hypot(points[i]-points[0],points[i+1]-points[1])*416>16)return true;
        return false;
    }

    /** Compatibility for existing centroid-only callers/tests. Production passes IDs. */
    void frame(int count, float x, float y, long now, boolean suppress) {
        if(identityContact) {
            if(count==0)frame(NO_IDS,NO_COORDS,NO_COORDS,now,suppress);
            else rejectIdentityFrame("input identity format changed");
            return;
        }
        if (count != 1) deferredPress = false;
        if (count > 1) output.endPointer(false);
        if (count > 1) holdArmed = false;
        if (suppress) { block("shortcut or not-ready"); release(); }
        if (pressed && count != 1) { release(count==0); block("held mouse button"); }
        if (previous == 0 && count > 0) {
            downAt = now; peak = count; travel = 0;
            beginHoldContact(x, y, now);
            contactTrace.setLength(0);
            lastX = x; lastY = y; remainderX = remainderY = 0; feel.reset();
            swipeSeen = swipeFinished = false;
            dropoutAt=-1; dropoutMoved=false;
        }
        peak = Math.max(peak, count);
        if(contactTrace.length()<1800) contactTrace.append(count).append(':')
                .append(Math.round(x)).append(',').append(Math.round(y)).append('@').append(now-downAt).append(' ');
        if (previous == 2 && count != 2) {
            trace.add(swipeEndX,swipeEndY,now);
            swipeFinished = true;
            if(count==1 && dropoutAt<0) dropoutAt=now;
        }
        if (count == 2 && !swipeSeen) {
            swipeSeen = true; swipeStarted = now;
            swipeStartX = swipeEndX = x; swipeStartY = swipeEndY = y;
            swipeEnded = now;
            trace.begin(x,y,now);
            if(output.liveSwipes() && !blocked) liveSwipe.begin(x,y,now);
        } else if (count == 2 && swipeFinished) {
            if(previous==1 && dropoutAt>=0 && now-dropoutAt<=DROPOUT_MS) {
                swipeFinished=false;
                // A later contact loss needs its own tolerance window.
                dropoutAt=-1; dropoutMoved=false;
                // Keep the virtual finger still while the centroid changes.
                trace.add(swipeEndX,swipeEndY,now);
            } else block("second contact returned after tolerance");
        }
        if (count > 2) block("more than two contacts");
        // Briefly follow only relative movement of the surviving finger. Never
        // use the centroid-to-finger jump as movement or resume cursor motion.
        if(!blocked && peak==2 && swipeFinished && previous==1 && count==1
                && dropoutAt>=0 && now-dropoutAt<=DROPOUT_MS) {
            float dx=x-lastX,dy=y-lastY;
            if(Math.abs(dx)<=96 && Math.abs(dy)<=96) {
                travel+=(float)Math.hypot(dx,dy);
                swipeEndX+=dx; swipeEndY+=dy;
                trace.add(swipeEndX,swipeEndY,now);
                dropoutMoved=true;
            }
        }
        if (count > 0 && previous == count && !(peak == 2 && swipeFinished && count == 1)) {
            float dx = x - lastX, dy = y - lastY;
            travel += (float)Math.hypot(dx, dy);
            if (Math.abs(dx) > 64 || Math.abs(dy) > 64) { block("coordinate jump"); release(); }
            if (!blocked && peak == 1) {
                updateHoldCandidate(x, y, dx, dy, now);
                if (!deferCenterMotion(x,y,now) && landingRelease(x, y, dx, dy)) movePointer(landOutX, landOutY, now);
            }
            if (!blocked && count == 2 && peak == 2) {
                swipeEndX += dx; swipeEndY += dy; swipeEnded = now;
                trace.add(swipeEndX,swipeEndY,now);
            }
        }
        if(output.liveSwipes() && swipeSeen && !blocked && peak==2) {
            if(count==0) liveSwipe.end(swipeEndX,swipeEndY,now);
            else liveSwipe.move(swipeEndX,swipeEndY,now);
        }
        if (count == 0) {
            if (previous > 0) replayLandingAtLift(now);
            output.endPointer(previous > 0 && peak == 1 && !blocked && !pressed);
            if(previous==1 && dropoutMoved && !blocked && now-dropoutAt<=DROPOUT_MS)
                trace.add(swipeEndX,swipeEndY,now);
            // Lifting an armed hold that never moved off: right-click; Not a mid-move hold.
            boolean holdRightClick = holdArmed && !blocked && peak == 1;
            holdArmed = false;
            if(previous>0 && peak==1) output.tapResult(blocked?blockedReason:
                    holdRightClick?"hold right-click":
                    !tapEnabled?"tap disabled":now-downAt>300?"over tap duration":
                    travel>12?"over tap movement":"recognized",now-downAt,travel);
            float swipeDistance=(float)Math.hypot(swipeEndX-swipeStartX,swipeEndY-swipeStartY);
            if (holdRightClick) {
                output.click(2);
            } else if (!blocked && peak == 2 && swipeSeen
                    && Math.hypot(swipeEndX - swipeStartX, swipeEndY - swipeStartY) > 16) {
                float[] points=trace.normalized();
                if(points!=null && !output.liveSwipes()) output.swipeTrace(points);
                output.swipeResult(points==null?"invalid trace":"recognized",peak,swipeDistance);
            } else if (previous > 0 && !blocked && (peak == 2 || tapEnabled)
                    && now - downAt <= 300 && travel <= 12)
                output.click(peak == 2 ? 2 : 1);
            if(peak>=2 && (blocked || !swipeSeen || swipeDistance<=16))
                output.swipeResult((blocked?blockedReason:!swipeSeen?"no two-finger segment":"below swipe distance")
                        +" frames="+contactTrace,peak,swipeDistance);
            reportPointerGuard(blocked?"blocked":"reanchored");
            pointerRecovery=false;
            blocked = false; blockedReason="none"; peak = 0;
            resetIdentities();
        }
        previous = count; lastX = x; lastY = y;
    }
}
