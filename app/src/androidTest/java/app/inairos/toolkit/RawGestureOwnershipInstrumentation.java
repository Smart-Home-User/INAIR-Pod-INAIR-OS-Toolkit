package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;

/** Real raw-frame routing with fake outputs; never starts a reader or privilege backend. */
public final class RawGestureOwnershipInstrumentation extends Instrumentation {
    private boolean cycleOnly, homeOnly, popupHomeOnly;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        cycleOnly = args != null && "volumeCycle".equals(args.getString("fixture"));
        homeOnly = args != null && "homeVisit".equals(args.getString("fixture"));
        popupHomeOnly = args != null && "popupHome".equals(args.getString("fixture"));
        start();
    }

    @Override public void onStart() {
        Throwable[] failure = new Throwable[1];
        // One uninterrupted main-thread block: delayed gesture callbacks cannot run
        // between a synthetic frame and fixture cleanup, even on an assertion failure.
        runOnMainSync(() -> {
            try {
                Context context = new OutputDisabledContext(getTargetContext());
                if (cycleOnly) {
                    checkCustomModeOrder(context);
                    checkNativeVolumeUnchanged(context);
                    return;
                }
                if (popupHomeOnly) {
                    checkPopupHomeNative(context);
                    checkHomeArrival(context);
                    return;
                }
                if (homeOnly) {
                    checkHomeNativeVisit(context);
                    checkHomeArrival(context);
                    return;
                }
                checkPinch(context);
                checkTrackpadRecoveryPinch(context, false);
                checkTrackpadRecoveryPinch(context, true);
                checkDirection(context, -24, 0, KeyEvent.KEYCODE_DPAD_LEFT);
                checkDirection(context, 24, 0, KeyEvent.KEYCODE_DPAD_RIGHT);
                checkDirection(context, 0, -24, KeyEvent.KEYCODE_DPAD_UP);
                checkDirection(context, 0, 60, KeyEvent.KEYCODE_DPAD_DOWN);
                checkSlop(context);
                checkReturnToCenter(context, false);
                checkReturnToCenter(context, true);
                for (String owner : new String[] {"pendingVolume", "heldVolume", "claimedHome"}) {
                    checkShortcutCancellation(context, owner, false);
                    checkShortcutCancellation(context, owner, true);
                }
                checkHomeClearsCenterArm(context);
                for (String mode : new String[] {"NATIVE", "SWIPE", "DPAD"}) {
                    for (int code : new int[] {102, 582}) {
                        checkHomeTouchRelease(context, mode, code, false);
                        checkHomeTouchRelease(context, mode, code, true);
                    }
                }
                checkHomeTransitionCancellation(context, false);
                checkHomeTransitionCancellation(context, true);
                checkHomeNativeVisit(context);
                checkHomeArrival(context);
                checkPopupHomeNative(context);
                checkCenterHomeReleaseOrder(context, false);
                checkCenterHomeReleaseOrder(context, true);
                checkReaderCenterHomeKept(context, false);
                checkReaderCenterHomeKept(context, true);
                checkCenterHomeHeldTooLong(context);
                checkTrackpadCenterHomeLiftFirst(context);
                for (float drift : new float[] {0, 24, 32, 50, 64}) {
                    checkHardwareVolumeRecovery(context, drift);
                    checkHardwareHomeRecovery(context, drift, 102);
                }
                checkHardwareHomeRecovery(context, 32, 582);
                checkCustomModeOrder(context);
                checkHardwareRecoveryRejected(context, "moving");
                checkHardwareRecoveryRejected(context, "repeat");
                checkHardwareRecoveryRejected(context, "stale");
                checkHardwareRecoveryRejected(context, "identity");
                checkHardwareRecoveryRejected(context, "multitouch");
                checkHardwareRecoveryRejected(context, "cancelled");
                checkHardwareRecoveryRejected(context, "outside");
                checkDisabledHomeNoRecovery(context);
                checkEdgeCenterZones();
                checkBottomRecenter(context);
                checkTopHold(context);
                checkSideHolds(context);
                checkReaderEdges(context);
                checkNativeVolumeUnchanged(context);
                checkDpadTwoFinger(context, false);
                checkDpadTwoFinger(context, true);
                for (String mode : new String[] {"SCROLL", "MEDIA", "VOLUME"})
                    checkOtherModeQuarantine(context, mode);
                DpadOwnershipInstrumentation.runChecks(context);
            } catch (Throwable problem) { failure[0] = problem; }
        });
        Bundle result = new Bundle();
        result.putString("result", failure[0] == null
                ? "PASS: actual raw-to-view ownership and legacy view checks; native handles unopened"
                : "FAIL: " + failure[0]);
        finish(failure[0] == null ? -1 : 0, result);
    }

    private static void checkDirection(Context context, float dx, float dy, int key) {
        try (Fixture f = new Fixture(context, "DPAD")) {
            f.one(208, 208, 0);
            check(!f.flag("deliveredPointer"), "Raw center must initially remain reserved");
            f.one(208 + dx, 208 + dy, 100);
            keys(f, key); // The actual raw handler must commit before physical lift.
            check(f.flag("deliveredPointer") && !f.flag("centerTouchSession"),
                    "Directional intent must own the raw contact");
            f.up(150);
            keys(f, key);
        }
    }

    private static void checkSlop(Context context) {
        try (Fixture f = new Fixture(context, "DPAD")) {
            f.one(208, 208, 0);
            f.one(231, 208, 100);
            keys(f);
            check(!f.flag("deliveredPointer"), "23 units must preserve center reservation");
            f.one(232, 208, 120);
            keys(f, KeyEvent.KEYCODE_DPAD_RIGHT);
            f.up(150);
            keys(f, KeyEvent.KEYCODE_DPAD_RIGHT);
        }
    }

    private static void checkReturnToCenter(Context context, boolean hold) {
        try (Fixture f = new Fixture(context, "DPAD")) {
            long duration = hold ? 600 : 50;
            f.one(208, 208, 400);
            f.up(400 + duration);
            keys(f);
            f.one(208, 208, 1200);
            f.one(232, 208, 1220);
            f.one(208, 208, 1230);
            f.up(1200 + duration);
            keys(f, KeyEvent.KEYCODE_DPAD_RIGHT);
            f.one(208, 208, 2200);
            f.up(2200 + duration);
            keys(f, KeyEvent.KEYCODE_DPAD_RIGHT); // Navigation also discarded the old arm.
        }
    }

    private static void checkShortcutCancellation(Context context, String owner, boolean committed) {
        try (Fixture f = new Fixture(context, "DPAD")) {
            f.one(208, 208, 0);
            if (committed) f.one(232, 208, 60);
            int previous = f.output.keys.size();
            f.shortcut(owner, true);
            f.one(148, 208, 100);
            check(!f.flag("deliveredPointer"), owner + " must cancel delivered ownership");
            // Releasing the shortcut must not restart the still-down gesture. Clear
            // the modeled Home claim before lift; menu execution is outside this test.
            f.shortcut(owner, false);
            f.one(148, 208, 120);
            f.up(150);
            check(f.output.keys.size() == previous, owner + " resurrected a cancelled gesture");
            f.one(208, 208, 200);
            f.one(148, 208, 300);
            check(f.output.keys.size() == previous + 1
                    && f.output.keys.get(previous) == KeyEvent.KEYCODE_DPAD_LEFT,
                    owner + " prevented recovery on a fresh contact");
            f.up(350);
        }
    }

    private static void checkHomeClearsCenterArm(Context context) {
        try (Fixture f = new Fixture(context, "DPAD")) {
            f.one(208, 208, 400);
            f.up(450);
            keys(f);
            f.allowHomeForward = true;
            f.call("handleHomeKey", new Class<?>[] {int.class, int.class}, 102, 1);
            f.call("handleHomeKey", new Class<?>[] {int.class, int.class}, 102, 0);
            f.allowHomeForward = false;
            // Home in a custom mode switches to Native first; the key follows later.
            check(f.output.natives == 1 && f.output.homeForwards == 0,
                    "Home in D-pad borrows Native Air Mouse before INAIR sees Home");
            f.call("cancelHomeReturn", new Class<?>[] {String.class}, "test");
            set(f.raw, "active", true); // back in D-pad, as after INAIR Home closes
            f.one(208, 208, 1200);
            f.up(1250);
            keys(f); // A new first tap must arm, not confirm the pre-Home tap.
            f.one(208, 208, 1600);
            f.up(1650);
            keys(f, KeyEvent.KEYCODE_DPAD_CENTER);
        }
    }

    private static void checkHomeTouchRelease(Context context, String mode, int code,
            boolean shortPress) {
        try (Fixture f = new Fixture(context, mode.equals("NATIVE") ? "DPAD" : mode)) {
            set(f.raw, "active", !mode.equals("NATIVE"));
            set(f.raw, "homeOverrideEnabled", true);
            f.allowShortcutCallbacks = true;
            f.one(32, 32, 0); // Deliberately outside the center+Home chord.
            f.key(code, 1, false);
            check(f.homeDeadlineQueued(), mode + " must arm the actual Home timer");
            f.up(100);
            f.up(120); // An idle zero-contact frame must not cancel Home either.
            check(f.flag("homeLongPressPending") && f.homeDeadlineQueued(),
                    mode + " touch release cancelled an independently held Home");
            if (shortPress) {
                f.key(code, 0, true);
                if (mode.equals("NATIVE")) {
                    check(f.output.hardwareForwards == 1 && !f.homeDeadlineQueued(),
                            mode + " short Home must forward exactly once and remove its timer");
                } else {
                    check(f.output.natives == 1 && f.output.hardwareForwards == 0 && !f.flag("active")
                                    && !f.homeDeadlineQueued() && f.homeReturnQueued(),
                            mode + " short Home must switch to Native first and send Home a moment later");
                    f.call("cancelHomeReturn", new Class<?>[] {String.class}, "test");
                }
                f.expireHomeDeadline();
                check(f.output.longHomes == 0, "Released short Home must not fire later");
            } else {
                f.expireHomeDeadline();
                check(f.output.longHomes == 1 && f.output.hardwareForwards == 0,
                        mode + " independently held Home must fire exactly once");
                f.key(code, 2, false);
                f.up(450);
                f.key(code, 0, false);
                f.expireHomeDeadline();
                check(f.output.longHomes == 1 && f.output.hardwareForwards == 0
                                && !f.flag("suppressTriggeredHomeUntilRelease"),
                        "Long Home repeat/release must not forward or invoke a second action");
            }
            check(f.output.menuToggles == 0, "Off-center Home must not become a center chord");
        }
    }

    /** Home in a custom mode borrows Native Air Mouse until INAIR Home closes. */
    private static void checkHomeNativeVisit(Context context) {
        // Home opens and closes: Home goes out once after the handoff; staying Native when
        // no app window is left.
        try (Fixture f = new Fixture(context, "READER")) {
            f.allowHomeForward = true;
            f.key(102, 1, false);
            check(f.output.natives == 1 && !f.flag("active") && f.output.homeForwards == 0,
                    "Home in Reader switches to Native before INAIR sees Home");
            check("READER".equals(String.valueOf(f.call("pendingHomeReturnMode", new Class<?>[0]))),
                    "the visit remembers Reader");
            f.key(102, 0, false);
            check(f.output.hardwareForwards == 0, "the release of the intercepted Home is swallowed");
            f.runHomeReturnAfter(HomeNativeReturn.FORWARD_DELAY_MS + 30);
            check(f.output.homeForwards == 1, "Home is sent after the Native handoff");
            check(f.output.homeOpened == 0, "737: no popup before INAIR Home opens");
            f.launcherShowing = true;
            f.runHomeReturnAfter(HomeNativeReturn.OPEN_POLL_MS + 30);
            check(f.output.homeOpened == 1, "737: the visit sees Home open by itself and explains the switch once");
            check(f.homeReturnQueued(), "737: while Home shows the visit keeps checking the launcher");
            f.launcherShowing = false;
            f.runHomeReturnAfter(HomeNativeReturn.SHOWING_POLL_MS + 30);
            check(f.homeReturnQueued() && f.output.homeOpened == 1,
                    "737: Home closing is noticed without a display callback; the settle is queued");
            f.launcherShowing = true;
            f.call("onHomeLauncherChanged", new Class<?>[] {boolean.class}, true);
            check(f.output.homeOpened == 1, "a display callback after the poll does not repeat the popup");
            f.launcherShowing = false;
            f.call("onHomeLauncherChanged", new Class<?>[] {boolean.class}, false);
            check(f.homeReturnQueued(), "Home closing starts the short settle");
            f.returnUseful = false;
            f.runHomeReturnAfter(HomeNativeReturn.CLOSE_SETTLE_MS + 30);
            check(f.call("pendingHomeReturnMode", new Class<?>[0]) != null && f.homeReturnQueued(),
                    "736: a closed Home waits a moment for an app window to take focus");
            f.runHomeReturnAfter(HomeNativeReturn.FOCUS_WAIT_MS);
            check(f.call("pendingHomeReturnMode", new Class<?>[0]) == null && !f.flag("active")
                            && f.output.modeChanges == 0 && f.output.homeForwards == 1,
                    "with no app window left the Pod stays in Native Air Mouse");
        }
        // INAIR used the tap to show its cursor: one more Home, then give the mode back
        // (here not useful, so it stays Native).
        try (Fixture f = new Fixture(context, "TRACKPAD")) {
            f.allowHomeForward = true;
            f.key(102, 1, false);
            f.key(102, 0, false);
            f.runHomeReturnAfter(HomeNativeReturn.FORWARD_DELAY_MS + 30);
            f.runHomeReturnAfter(HomeNativeReturn.RETRY_AFTER_MS + 30);
            check(f.output.homeForwards == 2, "a Home that did not open gets exactly one more Home");
            f.runHomeReturnAfter(HomeNativeReturn.GIVE_UP_MS);
            check(f.output.homeForwards == 2 && f.call("pendingHomeReturnMode", new Class<?>[0]) == null,
                    "no third Home; the visit ends");
        }
        // The user's own Home during the visit replaces our key; sleep cancels.
        try (Fixture f = new Fixture(context, "READER")) {
            f.allowHomeForward = true;
            f.key(102, 1, false);
            f.key(102, 0, false);
            f.call("noteUserHomeDuringVisit", new Class<?>[0]);
            f.runHomeReturnAfter(HomeNativeReturn.FORWARD_DELAY_MS + 30);
            f.runHomeReturnAfter(HomeNativeReturn.RETRY_AFTER_MS + 30);
            check(f.output.homeForwards == 0, "a user Home during the visit: Toolkit sends no Home and no retry");
        }
        try (Fixture f = new Fixture(context, "READER")) {
            f.allowHomeForward = true;
            f.key(102, 1, false);
            f.key(102, 0, false);
            f.podAwake = false;
            f.runHomeReturnAfter(HomeNativeReturn.FORWARD_DELAY_MS + 30);
            check(f.output.homeForwards == 0 && f.call("pendingHomeReturnMode", new Class<?>[0]) == null,
                    "asleep or locked before the forward: no Home is sent and the visit ends");
        }
        try (Fixture f = new Fixture(context, "READER")) {
            f.allowHomeForward = true;
            f.key(102, 1, false);
            f.key(102, 0, false);
            set(f.raw, "displayMenuPointerMode", true);
            f.runHomeReturnAfter(HomeNativeReturn.FORWARD_DELAY_MS + 30);
            check(f.output.homeForwards == 0 && f.call("pendingHomeReturnMode", new Class<?>[0]) == null,
                    "Window Controls taking input ends the visit");
            set(f.raw, "displayMenuPointerMode", false);
        }
        // A manual mode change cancels the return.
        try (Fixture f = new Fixture(context, "READER")) {
            f.allowHomeForward = true;
            f.key(102, 1, false);
            f.key(102, 0, false);
            f.call("setActiveInternal", new Class<?>[] {boolean.class}, false);
            check(f.call("pendingHomeReturnMode", new Class<?>[0]) == null && !f.homeReturnQueued(),
                    "the user's own mode change cancels the return");
        }
        // Home with a finger on the screen, or in Native, keeps the old behavior.
        try (Fixture f = new Fixture(context, "READER")) {
            f.allowShortcutCallbacks = true;
            f.one(32, 32, 0);
            f.key(102, 1, true);
            check(f.output.natives == 0 && f.flag("active") && f.output.homeForwards == 1,
                    "Home while touching is forwarded as before");
        }
        try (Fixture f = new Fixture(context, "READER")) {
            set(f.raw, "active", false);
            f.key(102, 1, true);
            check(f.output.natives == 0 && f.output.homeForwards == 1
                            && f.call("pendingHomeReturnMode", new Class<?>[0]) == null,
                    "Home in Native Air Mouse is unchanged");
        }
    }

    /**
     * Closing the last app window on INAIR Home switches a custom mode to Native Air Mouse (the
     * helper decides when; this is the raw-input side) and it stays Native: no Home visit, no Home key, and an app
     * taking focus later doesn't bring the old mode back.
     */
    private static void checkHomeArrival(Context context) {
        try (Fixture f = new Fixture(context, "TRACKPAD")) {
            check(Boolean.TRUE.equals(f.call("startHomeArrival", new Class<?>[0])),
                    "982: the last app closed on Home switches the custom mode");
            check(f.output.natives == 1 && !f.flag("active"), "982: Native Air Mouse");
            check(f.call("pendingHomeReturnMode", new Class<?>[0]) == null && !f.homeReturnQueued()
                            && f.output.homeOpened == 0 && f.output.homeForwards == 0,
                    "982: no Home visit is started and no Home key is sent");
            f.launcherShowing = false;
            f.returnUseful = true;
            f.runHomeReturnAfter(HomeNativeReturn.CLOSE_SETTLE_MS + 30);
            check(!f.flag("active") && f.output.modeChanges == 0,
                    "982: an app taking focus afterwards doesn't bring Trackpad back");
        }
        try (Fixture f = new Fixture(context, "TRACKPAD")) {
            f.allowShortcutCallbacks = true;
            f.one(32, 32, 0);
            check(Boolean.FALSE.equals(f.call("startHomeArrival", new Class<?>[0])) && f.flag("active")
                    && f.output.natives == 0, "982: not while a finger is on the screen (the helper tries again)");
        }
        try (Fixture f = new Fixture(context, "TRACKPAD")) {
            set(f.raw, "active", false);
            check(Boolean.FALSE.equals(f.call("startHomeArrival", new Class<?>[0])) && f.output.natives == 0,
                    "982: already Native Air Mouse: nothing to do");
        }
        try (Fixture f = new Fixture(context, "TRACKPAD")) {
            f.key(114, 1, true);
            f.key(115, 1, true);
            check(Boolean.FALSE.equals(f.call("startHomeArrival", new Class<?>[0])), "Home waits for both volume keys");
            f.key(114, 0, true);
            check(f.output.homeInputReleases == 0, "First volume release leaves the other key held");
            f.key(115, 0, true);
            check(f.output.hardwareForwards == 4, "Both volume presses and releases reach the ordinary key path");
            check(f.output.homeInputReleases == 1 && f.flag("active"), "Last release asks the helper to recheck Home once");
            f.call("notifyHomeInputRelease", new Class<?>[0]);
            check(f.output.homeInputReleases == 1, "Duplicate release leaves the pending check alone");
        }
        try (Fixture f = new Fixture(context, "READER")) {
            f.allowHomeForward = true;
            f.key(102, 1, false);
            f.key(102, 0, false);
            check(Boolean.FALSE.equals(f.call("startHomeArrival", new Class<?>[0]))
                            && "READER".equals(String.valueOf(f.call("pendingHomeReturnMode", new Class<?>[0]))),
                    "982: during a Home press's visit the visit keeps its own return");
        }
    }

    /**
     * Window Controls closing on INAIR Home with no app windows ends in Native Air Mouse: the custom mode it
     * paused stays off. The helper selects the red reminder when the paused mode was Trackpad.
     */
    private static void checkPopupHomeNative(Context context) {
        check(PopupHomeNative.stayNative(true, 0), "992: INAIR Home with no app windows stays Native");
        check(!PopupHomeNative.stayNative(true, 1) && !PopupHomeNative.stayNative(true, 4),
                "992: with an app window open the paused mode comes back");
        check(!PopupHomeNative.stayNative(true, -1), "992: an unreadable window list keeps the earlier behavior");
        check(!PopupHomeNative.stayNative(false, 0), "992: INAIR Home not showing keeps the earlier behavior");
        Class<?>[] flag = {boolean.class};
        try (Fixture f = new Fixture(context, "TRACKPAD")) {
            check(f.call("dropCustomAfterDisplayMenu", new Class<?>[0]) == null,
                    "992: nothing to drop while Window Controls is closed");
            check(Boolean.TRUE.equals(f.call("setDisplayMenuPointerMode", flag, true))
                            && !f.flag("active") && f.flag("resumeCustomAfterDisplayMenu"),
                    "992: opening Window Controls pauses Trackpad");
            check("TRACKPAD".equals(String.valueOf(f.call("dropCustomAfterDisplayMenu", new Class<?>[0]))),
                    "992: closing on INAIR Home drops the paused Trackpad");
            check(f.call("dropCustomAfterDisplayMenu", new Class<?>[0]) == null
                    && !f.flag("resumeCustomAfterDisplayMenu"), "992: dropped once");
            check(Boolean.TRUE.equals(f.call("setDisplayMenuPointerMode", flag, false)),
                    "992: Window Controls releases its input");
            check(!f.flag("active") && !f.flag("displayMenuPointerMode") && f.output.modeChanges == 0
                            && f.output.natives == 0,
                    "992: raw input stays Native without reactivating Trackpad or sending duplicate mode callbacks");
        }
        try (Fixture f = new Fixture(context, "READER")) {
            set(f.raw, "active", false); // opened from Native Air Mouse
            check(Boolean.TRUE.equals(f.call("setDisplayMenuPointerMode", flag, true))
                            && f.call("dropCustomAfterDisplayMenu", new Class<?>[0]) == null,
                    "992: opened from Native Air Mouse there is nothing to drop");
            check(Boolean.TRUE.equals(f.call("setDisplayMenuPointerMode", flag, false)) && !f.flag("active")
                    && f.output.modeChanges == 0 && f.output.natives == 0, "992: still Native, nothing announced");
        }
        GestureNoticePolicy.Content content = GestureNoticePolicy.content(GestureNoticePolicy.POPUP_HOME_NATIVE);
        check(content != null && "NATIVE".equals(content.action())
                        && GestureNoticePolicy.HOME_NATIVE_TITLE.equals(content.title())
                        && GestureNoticePolicy.POPUP_HOME_NATIVE_LINE.equals(content.hint())
                        && content.hint().indexOf(',') < 0,
                "992: the card says Switched to Native Air Mouse with no comma");
        byte[] compact = ControllerFeedbackAssets.compactNotice(context, GestureNoticePolicy.POPUP_HOME_NATIVE);
        byte[] rich = ModeChipRenderer.renderGestureGuide(context, GestureNoticePolicy.HOME_NATIVE_TITLE,
                GestureIconRenderer.Type.AIR_MOUSE, new String[]{GestureNoticePolicy.POPUP_HOME_NATIVE_LINE},
                PodUi.CYAN);
        check(compact != null && compact.length > 0 && rich != null && rich.length > 0,
                "992: both card styles render");
        java.io.File dir = new java.io.File(context.getExternalFilesDir(null), "popup992");
        check(dir.isDirectory() || dir.mkdirs(), "992: preview folder");
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(new java.io.File(dir, "card-full.png"))) {
            out.write(rich);
        } catch (java.io.IOException problem) { throw failure("992 preview", problem); }
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(new java.io.File(dir, "card-compact.png"))) {
            out.write(compact);
        } catch (java.io.IOException problem) { throw failure("992 preview", problem); }
    }

    private static void checkHomeTransitionCancellation(Context context, boolean stop) {
        try (Fixture f = new Fixture(context, "DPAD")) {
            set(f.raw, "active", false);
            set(f.raw, "homeOverrideEnabled", true);
            f.allowShortcutCallbacks = true;
            f.one(32, 32, 0);
            f.key(102, 1, false);
            check(f.homeDeadlineQueued(), "Home timer must be armed before transition");
            if (stop) f.call("stop", new Class<?>[0]);
            else f.call("setActiveInternal", new Class<?>[] {boolean.class}, true);
            check(!f.flag("homeLongPressPending") && !f.homeDeadlineQueued(),
                    "Service stop and queued mode handoff must still cancel Home");
            f.expireHomeDeadline();
            check(f.output.longHomes == 0 && f.output.hardwareForwards == 0,
                    "A cancelled Home must not escape its lifecycle transition");
        }
    }

    private static void checkCenterHomeReleaseOrder(Context context, boolean touchFirst) {
        try (Fixture f = new Fixture(context, "DPAD")) {
            set(f.raw, "homeOverrideEnabled", true);
            f.allowShortcutCallbacks = true;
            f.one(208, 208, 0);
            f.key(102, 1, false);
            check(f.flag("displayMenuHomeClaimed") && !f.homeDeadlineQueued(),
                    "Center+Home must claim the chord before independent Home routing");
            if (touchFirst) f.up(100);
            f.key(102, 0, false);
            if (!touchFirst) f.up(100);
            f.expireHomeDeadline();
            check(f.output.menuToggles == 1 && f.output.longHomes == 0
                            && f.output.hardwareForwards == 0,
                    "Center+Home must toggle once for either release order");
        }
    }

    /** In Reader a new finger id (or a brief second touch) between Home's press and release
     *  ends the center hold; the chord armed at the press must still open Window Controls. */
    private static void checkReaderCenterHomeKept(Context context, boolean secondTouch) {
        try (Fixture f = new Fixture(context, "READER")) {
            f.allowShortcutCallbacks = true;
            f.one(208, 208, 0);
            f.key(102, 1, false);
            check(f.flag("displayMenuHomeClaimed"), "743: Center + Home armed in Reader");
            if (secondTouch) f.two(208, 208, 330, 380, 40);
            f.frame(new int[] {11}, new float[] {209}, new float[] {209}, 70);
            check(!f.flag("centerTouchSession"), "743: the Reader quarantine ended the center hold (fixture)");
            f.key(102, 0, false);
            check(f.output.menuToggles == 1 && f.output.hardwareForwards == 0 && f.output.homeForwards == 0,
                    "743: Window Controls opens; Home is not sent to INAIR (" + (secondTouch ? "second touch" : "new id") + ")");
            f.up(140);
        }
    }

    /** A Center + Home held too long in a custom mode no longer sends Home to INAIR (that only
     *  brought INAIR's cursor back into the gesture mode). */
    private static void checkCenterHomeHeldTooLong(Context context) {
        try (Fixture f = new Fixture(context, "READER")) {
            f.allowShortcutCallbacks = true;
            f.one(208, 208, 0);
            f.key(102, 1, false);
            set(f.raw, "displayMenuHomePressedAt", SystemClock.uptimeMillis() - 900L);
            f.key(102, 0, false);
            check(f.output.menuToggles == 0 && f.output.hardwareForwards == 0 && f.output.homeForwards == 0,
                    "743: a too-long Center + Home in a custom mode does nothing");
            f.up(140);
        }
    }

    /** In Trackpad, lifting before Home's release completes the chord at the lift, and
     *  the claim never reaches a new finger. */
    private static void checkTrackpadCenterHomeLiftFirst(Context context) {
        try (Fixture f = new Fixture(context, "TRACKPAD")) {
            f.allowShortcutCallbacks = true;
            f.one(208, 208, 0);
            f.key(102, 1, false);
            check(f.flag("displayMenuHomeClaimed"), "743: Center + Home armed in Trackpad");
            f.up(60);
            check(!f.flag("displayMenuHomeClaimed") && f.output.menuToggles == 1,
                    "743: lifting first completes the chord at the lift, even in Trackpad");
            f.one(330, 380, 90);
            f.key(102, 0, false);
            check(f.output.menuToggles == 1 && f.output.hardwareForwards == 0 && f.output.homeForwards == 0,
                    "743: Home's release after a new finger opens nothing more and sends no Home");
            f.up(140);
        }
    }

    private static void checkDpadTwoFinger(Context context, boolean survivorMoves) {
        try (Fixture f = new Fixture(context, "DPAD")) {
            f.one(100, 100, 0);
            f.two(100, 100, 150, 100, 40);
            check(!f.flag("deliveredPointer"), "Two fingers must cancel the old pointer");
            f.one(100, 100, 90);
            check(!f.flag("deliveredPointer"), "2-to-1 must not restart D-pad delivery");
            if (survivorMoves) f.one(180, 100, 120);
            keys(f);
            check(!f.flag("deliveredPointer"), "Surviving finger must stay quarantined");
            f.up(180);
            check(f.output.contextStarts == (survivorMoves ? 0 : 1),
                    "Only the complete stationary two-finger contact may request context press");
            keys(f);
            f.one(208, 208, 400);
            f.one(232, 208, 500);
            keys(f, KeyEvent.KEYCODE_DPAD_RIGHT);
            f.up(550);
        }
    }

    private static void checkHardwareVolumeRecovery(Context context, float drift) {
        try (Fixture f = new Fixture(context, "DPAD")) {
            f.allowShortcutCallbacks = true;
            f.one(208, 208, 0);
            f.one(208 + drift, 208, 100);
            int before = f.output.keys.size();
            f.settleCenter();
            f.key(115, 1, false);
            check(((boolean[]) get(f.raw, "claimedVolumeKeys"))[1]
                            && ((Integer) get(f.raw, "pendingModeKeyCode")) == 115,
                    "Actual Volume down must claim a settled " + drift + "-unit center contact");
            check(!f.flag("deliveredPointer"), "Hardware takeover must cancel D-pad delivery");
            f.key(115, 0, false);
            check(f.output.pendingModes.size() == 1 && f.output.pendingModes.get(0).equals("SWIPE")
                            && Boolean.TRUE.equals(get(f.raw, "pendingActive")),
                    "Volume Up release must preview the previous mode until finger release");
            f.up(250);
            check(f.output.keys.size() == before && f.output.contextStarts == 0,
                    "Volume takeover must not add D-pad OK/Back or context actions");
            // No looper yield: the real acquisition handoff remains queued, then cleanup cancels it.
        }
    }

    private static void checkHardwareHomeRecovery(Context context, float drift, int code) {
        try (Fixture f = new Fixture(context, "DPAD")) {
            f.allowShortcutCallbacks = true;
            f.one(208, 208, 400); f.up(450); // Arm an earlier OK confirmation.
            f.one(208, 208, 1200);
            f.one(208 + drift, 208, 1250);
            int before = f.output.keys.size();
            f.settleCenter();
            f.key(code, 1, false);
            check(f.flag("displayMenuHomeClaimed"), "Actual Home down must claim settled center drift");
            f.key(code, 0, false);
            check(f.output.menuToggles == 1, "Actual Home release must reach only the fake menu callback");
            f.one(208, 208, 1300); f.up(1350);
            check(f.output.keys.size() == before, "Home takeover must not revive directional or center output");
            f.one(208, 208, 2200); f.up(2250);
            check(f.output.keys.size() == before, "A fresh center tap must arm, not reuse pre-Home confirmation");
        }
    }

    private static void checkHardwareRecoveryRejected(Context context, String reason) {
        try (Fixture f = new Fixture(context, "DPAD")) {
            f.one(208, 208, 0); f.one(reason.equals("outside") ? 273 : 240, 208, 100);
            f.settleCenter();
            if (reason.equals("moving"))
                set(get(f.raw, "centerContactTracker"), "stableSince", SystemClock.uptimeMillis() + 10_000L);
            else if (reason.equals("stale"))
                set(f.raw, "latestTouchFrame", null);
            else if (reason.equals("identity"))
                f.frame(new int[] {9}, new float[] {240}, new float[] {208}, 120);
            else if (reason.equals("multitouch")) {
                f.two(240, 208, 270, 208, 120); f.one(240, 208, 140); f.settleCenter();
            } else if (reason.equals("cancelled"))
                invoke(get(f.raw, "dpadContact"), "cancel", new Class<?>[0]);
            int before = f.output.keys.size();
            f.key(115, reason.equals("repeat") ? 2 : 1, true);
            check(!((boolean[]) get(f.raw, "claimedVolumeKeys"))[1]
                            && ((Integer) get(f.raw, "pendingModeKeyCode")) == -1,
                    reason + " contact must not be recovered as a center shortcut");
            f.key(115, 0, true);
            f.one(208, 208, 180); f.up(220);
            check(f.output.keys.size() == before && f.output.contextStarts == 0,
                    reason + " cancellation must not restart an action through release");
            f.one(208, 208, 400); f.one(232, 208, 500); f.up(550);
            check(f.output.keys.size() == before + 1,
                    "A fresh contact must recover after rejected " + reason + " shortcut");
        }
    }

    private static void checkDisabledHomeNoRecovery(Context context) {
        try (Fixture f = new Fixture(context, "DPAD")) {
            f.one(208, 208, 0); f.one(240, 208, 100); f.settleCenter();
            set(f.raw, "centerHomeShortcutEnabled", false);
            f.key(102, 1, true); f.key(102, 0, true); f.up(200);
            check(f.output.homeForwards == 2 && !f.flag("centerChordGrace"),
                    "Disabled Home shortcut must pass through without creating center shortcut grace");
            keys(f, KeyEvent.KEYCODE_DPAD_RIGHT);
        }
    }

    /** Gesture modes page: Volume cycling visits only shown modes, in saved order, then Native. */
    private static void checkCustomModeOrder(Context context) {
        try (Fixture f = new Fixture(context, "DPAD")) {
            f.allowShortcutCallbacks = true;
            // Shown order D-pad, Trackpad; Media, Volume, Scroll and Swipe are hidden.
            set(f.raw, "modeOrder", GestureModeOrder.of(new int[] {3, 0}));
            f.one(208, 208, 0);
            f.settleCenter();
            f.key(114, 1, false); f.key(114, 0, false);
            check(f.output.pendingModes.size() == 1 && f.output.pendingModes.get(0).equals("TRACKPAD"),
                    "Volume Down from D-pad must skip hidden Media and preview Trackpad");
            f.key(114, 1, false); f.key(114, 0, false);
            check(f.output.pendingModes.size() == 2 && f.output.pendingModes.get(1).equals("NATIVE")
                            && Boolean.FALSE.equals(get(f.raw, "pendingActive")),
                    "Volume Down after the last shown mode must wrap to Native Air Mouse");
            f.key(115, 1, false); f.key(115, 0, false);
            check(f.output.pendingModes.size() == 3 && f.output.pendingModes.get(2).equals("TRACKPAD"),
                    "Volume Up in the pending cycle must return to the previous shown mode");
            f.key(115, 1, false); f.key(115, 0, false);
            check(f.output.pendingModes.size() == 4 && f.output.pendingModes.get(3).equals("DPAD"),
                    "Volume Up in the pending cycle must follow the saved order backward");
            f.up(300);
        }
        try (Fixture f = new Fixture(context, "DPAD")) {
            f.allowShortcutCallbacks = true;
            // D-pad, the current mode, was hidden while in use: it stays until the next switch.
            set(f.raw, "modeOrder", GestureModeOrder.of(new int[] {0, 1}));
            check(((CircularGestureView) get(f.raw, "gestureView")).getMode() == CircularGestureView.Mode.DPAD
                            && Boolean.TRUE.equals(get(f.raw, "active")),
                    "Hiding the current mode must not switch modes or deactivate input");
            f.one(208, 208, 0);
            f.settleCenter();
            f.key(114, 1, false); f.key(114, 0, false);
            check(f.output.pendingModes.size() == 1 && f.output.pendingModes.get(0).equals("TRACKPAD"),
                    "Volume Down from a hidden current mode must preview the first shown mode");
            f.up(300);
        }
    }

    private static void checkNativeVolumeUnchanged(Context context) {
        try (Fixture f = new Fixture(context, "DPAD")) {
            f.allowShortcutCallbacks = true;
            f.one(208, 208, 0);
            set(f.raw, "active", false); // Model an already latched Native center; no Native reader is opened.
            set(f.raw, "modeOrder", GestureModeOrder.of(new int[] {0, 2}));
            f.key(115, 1, false);
            check(((boolean[]) get(f.raw, "claimedVolumeKeys"))[1], "Native center+Volume still arms activation");
            f.key(115, 0, false);
            check(f.output.pendingModes.size() == 1 && f.output.pendingModes.get(0).equals("SWIPE"),
                    "Volume Up from Native Air Mouse must preview the last shown mode");
            f.up(150);
            keys(f);
        }
    }

    private static void checkOtherModeQuarantine(Context context, String mode) {
        try (Fixture f = new Fixture(context, mode)) {
            f.one(100, 100, 0);
            check(f.flag("deliveredPointer"), mode + " must accept an ordinary contact");
            f.two(100, 100, 150, 100, 40);
            check(f.flag("ignoreUntilAllUp") && !f.flag("deliveredPointer"),
                    mode + " must quarantine a multi-finger contact");
            f.one(100, 100, 90);
            f.one(100, 200, 120);
            // A broken VOLUME quarantine would hit the null AudioManager and fail
            // here before it can adjust any real volume or display system UI.
            check(!f.flag("deliveredPointer") && f.output.actionCount() == 0,
                    mode + " must not restart or act after 2-to-1");
            f.up(180);
            check(!f.flag("ignoreUntilAllUp"), mode + " must reset after all fingers lift");
            f.one(100, 100, 400);
            check(f.flag("deliveredPointer"), mode + " must accept the fresh contact");
            if (mode.equals("SCROLL")) {
                f.one(100, 180, 500);
                check(f.output.scrolls > 0, "Fresh scroll must reach the fake output");
            } else if (mode.equals("MEDIA")) {
                f.one(180, 100, 500);
                keys(f, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD);
            } else {
                // Fresh VOLUME ownership is enough; never invoke its real-audio path.
                f.one(100, 100, 500);
                check(f.output.actionCount() == 0, "Stationary volume contact must not act");
            }
            f.up(550);
            check(f.output.contextStarts == 0, mode + " must not inherit a D-pad context tap");
        }
    }

    private static void checkEdgeCenterZones() {
        for (float x : new float[] {0, 127, 128, 208, 288, 289, 416}) {
            for (int y = 0; y <= 416; y++) {
                check(EdgeCenterHoldZone.containsTop(x, y)
                                == EdgeCenterHoldZone.containsBottom(x, 416 - y),
                        "Top and bottom center zones must be exact mirrors");
            }
        }
        check(EdgeCenterHoldZone.containsTop(208, 0)
                        && EdgeCenterHoldZone.containsBottom(208, 416)
                        && EdgeCenterHoldZone.containsTop(128, 72)
                        && EdgeCenterHoldZone.containsBottom(288, 344),
                "Both center holds must include their physical and inner boundaries");
        check(!EdgeCenterHoldZone.containsTop(208, 73)
                        && !EdgeCenterHoldZone.containsBottom(208, 343)
                        && !EdgeCenterHoldZone.containsTop(127, 0)
                        && !EdgeCenterHoldZone.containsBottom(289, 416),
                "Neither center zone may capture neighboring edge gestures");
        for (int point = 0; point <= 416; point++) {
            for (float cross : new float[] {0, 71, 72, 73, 128, 208, 288, 289, 416}) {
                check(EdgeCenterHoldZone.containsTop(cross, point)
                                == EdgeCenterHoldZone.containsLeft(point, cross)
                                && EdgeCenterHoldZone.containsBottom(cross, point)
                                == EdgeCenterHoldZone.containsRight(point, cross),
                        "Side zones must be exact quarter-turns of top/bottom");
            }
        }
        check(EdgeCenterHoldZone.containsLeft(0, 208)
                        && EdgeCenterHoldZone.containsRight(416, 208)
                        && !EdgeCenterHoldZone.containsLeft(73, 208)
                        && !EdgeCenterHoldZone.containsRight(343, 208)
                        && !EdgeCenterHoldZone.containsLeft(0, 127)
                        && !EdgeCenterHoldZone.containsRight(416, 289),
                "Side zones include physical edges but exclude corners and neighboring gestures");
    }

    private static void checkSideHolds(Context context) {
        for (boolean right : new boolean[] {false, true}) {
            for (boolean nativeInput : new boolean[] {false, true}) {
                try (Fixture f = new Fixture(context, "MEDIA")) {
                    f.allowSideHold = true;
                    set(f.raw, "touchExclusive", !nativeInput);
                    set(f.raw, "active", !nativeInput);
                    float x = right ? 416 : 0;
                    f.one(x, 208, 0);
                    check(f.sideProgressQueued(right), "Physical side edge starts hold");
                    f.advanceSideProgress(right);
                    check(f.output.sideProgress.isEmpty(), "Side timer remains quiet before 1 second");
                    f.advanceSideProgress(right);
                    check(f.output.sideProgress.equals(java.util.List.of(right ? 12 : 2))
                                    && f.ownsEdge(EdgeHoldFeedbackPolicy.sideProgressKey(right, 2)),
                            "Side timer appears after 1 second and belongs to the live contact");
                    f.armSide(right);
                    check(f.ownsEdge(right ? EdgeHoldFeedbackPolicy.RIGHT_LIFT
                                    : EdgeHoldFeedbackPolicy.LEFT_LIFT),
                            "Side lift cue remains owned until release");
                    f.up(2100);
                    check(f.output.sideCommitted[right ? 1 : 0] == 1
                                    && (!nativeInput || !f.flag("touchExclusive")),
                            "Side action commits on lift without grabbing Native input");
                    f.one(x, 208, 2400);
                    f.up(2500);
                    check(f.output.sideCommitted[right ? 1 : 0] == 1,
                            "Short side tap must not run an action");
                    f.one(x, 208, 2800);
                    f.two(x, 208, x, 210, 2850);
                    f.armSide(right);
                    f.up(5000);
                    check(f.output.sideCommitted[right ? 1 : 0] == 1,
                            "Second finger cancels side hold");
                    f.one(x, 208, 5200);
                    f.policyRevision += 2;
                    f.armSide(right);
                    f.up(7400);
                    check(f.output.sideCommitted[right ? 1 : 0] == 1,
                            "Policy change cancels side hold");
                }
            }
        }
    }

    /** Reader: swipes only. Edge strips own their touches as in every mode; the center
     *  held still then slid up/down hands the contact to the view as a zoom; up/down scrolls. */
    private static void checkReaderEdges(Context context) {
        for (boolean right : new boolean[] {false, true}) {
            try (Fixture f = new Fixture(context, "READER")) {
                f.allowSideHold = true;
                set(f.raw, "touchExclusive", true);
                float x = right ? 416 : 0;
                f.one(x, 208, 0);
                f.up(150);
                check(f.output.keys.isEmpty() && f.output.sideCommitted[right ? 1 : 0] == 0,
                        "Reader 735: a quick tap in an assigned strip turns no page and runs nothing");
                f.one(x, 208, 400);
                f.armSide(right);
                f.up(2600);
                check(f.output.sideCommitted[right ? 1 : 0] == 1 && f.output.keys.isEmpty(),
                        "Reader: the strip's hold still runs its shortcut");
            }
        }
        try (Fixture f = new Fixture(context, "READER")) {
            set(f.raw, "touchExclusive", true);
            Handler main = (Handler) get(f.raw, "main");
            Runnable arm = (Runnable) get(f.raw, "readerCenterZoom");
            f.one(208, 208, 0);
            f.one(228, 210, 50);
            main.removeCallbacks(arm); arm.run();
            check(f.flag("readerCenterZoomArmed"), "Reader 736: a small thumb wobble still arms the zoom");
            f.call("cancelDeliveredPointer", new Class<?>[0]);
        }
        try (Fixture f = new Fixture(context, "READER")) {
            set(f.raw, "touchExclusive", true);
            Handler main = (Handler) get(f.raw, "main");
            Runnable arm = (Runnable) get(f.raw, "readerCenterZoom");
            f.one(208, 208, 0);
            check(main.hasCallbacks(arm), "Reader: holding the center queues the zoom arm");
            main.removeCallbacks(arm); arm.run();
            check(f.flag("readerCenterZoomArmed"), "Reader: a still center hold arms the zoom");
            f.one(208, 150, 500);
            Handler viewHandler = (Handler) get(f.view, "handler");
            Runnable zoomTick = (Runnable) get(f.view, "readerZoomTick");
            check(!f.flag("centerTouchSession") && f.flag("deliveredPointer") && viewHandler.hasCallbacks(zoomTick),
                    "Reader: sliding after the hold hands the contact over as a zoom (741: ticking)");
            for (int i = 0; i < 2; i++) {
                SystemClock.sleep(30); viewHandler.removeCallbacks(zoomTick); zoomTick.run();
            }
            check(f.output.pinchActions.equals(java.util.List.of(0, 2)), "Reader 741: holding past the dead zone starts and moves a zoom");
            f.one(208, 130, 520);
            SystemClock.sleep(30); viewHandler.removeCallbacks(zoomTick); zoomTick.run();
            f.up(540);
            check(f.output.pinchActions.equals(java.util.List.of(0, 2, 2, 1)) && f.output.keys.isEmpty()
                            && !viewHandler.hasCallbacks(zoomTick),
                    "Reader: the zoom keeps going while held and ends on lift; no page turn or center action");
            f.one(208, 208, 1000);
            main.removeCallbacks(arm); arm.run();
            f.up(1700);
            check(f.output.pinchActions.size() == 4 && f.output.keys.isEmpty(),
                    "Reader: holding the center and releasing without sliding zooms nothing");
            f.one(208, 208, 2000);
            set(f.raw, "modeChordUsed", true);
            main.removeCallbacks(arm); arm.run();
            check(!f.flag("readerCenterZoomArmed"), "Reader: a chord leaves the center alone");
            set(f.raw, "modeChordUsed", false);
            f.up(2400);
            f.one(208, 208, 2600);
            f.one(250, 208, 2700);
            main.removeCallbacks(arm); arm.run();
            check(!f.flag("readerCenterZoomArmed") && main.hasCallbacks(arm),
                    "Reader 736: a finger that moved arms no zoom yet and holds again from where it rests");
            main.removeCallbacks(arm); arm.run();
            check(f.flag("readerCenterZoomArmed"), "Reader 736: resting in the new spot for a hold arms the zoom");
            f.up(3100);
            f.one(330, 208, 3300);
            check(!main.hasCallbacks(arm), "Reader: only the center arms the zoom");
            f.up(3350);
            int scrolls = f.output.scrolls;
            f.one(330, 140, 3500);
            f.one(331, 190, 3520);
            f.one(332, 240, 3540);
            f.up(3560);
            check(f.output.scrolls > scrolls && f.output.keys.isEmpty(), "Reader: swiping down scrolls, no page turn");
            scrolls = f.output.scrolls;
            f.one(330, 140, 3580);
            f.one(331, 170, 3590);
            int beforeReplace = f.output.scrolls;
            f.frame(new int[] {8}, new float[] {330}, new float[] {300}, 3600);
            f.frame(new int[] {8}, new float[] {330}, new float[] {340}, 3610);
            f.up(3620);
            check(f.output.scrolls == beforeReplace && f.output.keys.isEmpty() && f.output.pinchActions.size() == 4,
                    "Reader 735: a finger replaced without a lift neither scrolls, turns nor zooms");
            f.one(340, 208, 3700);
            f.one(280, 208, 3720);
            f.up(3740);
            check(f.output.keys.equals(java.util.List.of(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)),
                    "Reader: swiping left turns to the next page");
        }
        try (Fixture f = new Fixture(context, "MEDIA")) {
            f.allowSideHold = true;
            set(f.raw, "touchExclusive", true);
            f.one(416, 208, 0);
            f.up(150);
            check(f.output.keys.isEmpty(), "Other modes: a quick strip tap still does nothing");
            f.one(300, 208, 400);
            set(f.raw, "dispatchedTouchFrame", get(f.raw, "latestTouchFrame"));
            check(!(Boolean) invoke(f.raw, "canContinueReaderZoom", new Class<?>[0]),
                    "Other modes: no one-finger zoom");
            f.up(450);
        }
        // The helper's pinch stream may follow Reader's one-finger zoom only while that same single
        // contact is live in Reader; a second finger or a chord ends it.
        try (Fixture f = new Fixture(context, "READER")) {
            set(f.raw, "touchExclusive", true);
            f.one(300, 208, 0);
            set(f.raw, "dispatchedTouchFrame", get(f.raw, "latestTouchFrame"));
            check((Boolean) invoke(f.raw, "canContinueReaderZoom", new Class<?>[0])
                            && (Boolean) invoke(f.raw, "canContinueZoom", new Class<?>[0]),
                    "Reader: one live contact may carry the zoom");
            set(f.raw, "modeChordUsed", true);
            check(!(Boolean) invoke(f.raw, "canContinueReaderZoom", new Class<?>[0]), "Reader: a chord ends the zoom");
            set(f.raw, "modeChordUsed", false);
            try {
                // A newer queued frame of the same finger (its epoch moves on every one-finger
                // frame) keeps the zoom; another finger's frame does not.
                Object dispatched = get(f.raw, "dispatchedTouchFrame");
                Constructor<?> queued = f.frameType.getDeclaredConstructor(int.class, long.class, long.class,
                        int[].class, float[].class, float[].class, float.class, float.class, float.class, float.class,
                        long.class, boolean.class, long.class);
                queued.setAccessible(true);
                int generation = (Integer) invoke(get(f.raw, "streamSession"), "current", new Class<?>[0]);
                long epoch = (Long) invoke(dispatched, "pinchEpoch", new Class<?>[0]);
                Object ahead = queued.newInstance(generation, f.sequence + 1, f.contactState + 1, new int[]{7},
                        new float[]{300}, new float[]{190}, 300f, 190f, 300f, 190f, f.base + 20, true, epoch + 1);
                set(f.raw, "latestTouchFrame", ahead);
                check((Boolean) invoke(f.raw, "canContinueReaderZoom", new Class<?>[0]),
                        "Reader: a queued frame of the same finger keeps the zoom");
                Object other = queued.newInstance(generation, f.sequence + 2, f.contactState + 2, new int[]{8},
                        new float[]{300}, new float[]{190}, 300f, 190f, 300f, 190f, f.base + 21, true, epoch + 2);
                set(f.raw, "latestTouchFrame", other);
                check(!(Boolean) invoke(f.raw, "canContinueReaderZoom", new Class<?>[0]),
                        "Reader: another finger's frame ends the zoom");
                // Finger replaced without a lift: both frames show the new finger.
                set(f.raw, "dispatchedTouchFrame", other);
                check(!(Boolean) invoke(f.raw, "canContinueReaderZoom", new Class<?>[0]),
                        "Reader: a replaced finger never continues the zoom it did not start");
                set(f.raw, "dispatchedTouchFrame", dispatched);
                set(f.raw, "latestTouchFrame", dispatched);
            } catch (ReflectiveOperationException problem) { throw failure("reader zoom frames", problem); }
            f.two(300, 208, 340, 208, 50);
            set(f.raw, "dispatchedTouchFrame", get(f.raw, "latestTouchFrame"));
            check(!(Boolean) invoke(f.raw, "canContinueReaderZoom", new Class<?>[0]),
                    "Reader: a second finger is not the one-finger zoom");
            f.up(100);
            check(!(Boolean) invoke(f.raw, "canContinueReaderZoom", new Class<?>[0]), "Reader: lifting ends the zoom");
        }
        // Two-finger pinch in Reader: the first two-finger frame is still pending in the pinch
        // recognizer, so the contact must not be quarantined with ignoreUntilAllUp.
        for (boolean oneFirst : new boolean[] {false, true}) {
            try (Fixture f = new Fixture(context, "READER")) {
                set(f.raw, "touchExclusive", true);
                if (oneFirst) f.one(150, 208, 380);
                f.two(150, 208, 250, 208, 400);
                check(!f.flag("ignoreUntilAllUp"), "Reader: two fingers stay available to the pinch");
                f.two(140, 208, 260, 208, 420);
                f.two(130, 208, 270, 208, 440);
                f.one(130, 208, 460);
                f.up(480);
                check(f.output.pinchActions.equals(java.util.List.of(0, 2, 1)) && f.output.keys.isEmpty(),
                        "Reader: two-finger pinch zooms and turns no page" + (oneFirst ? " (one finger first)" : ""));
                // A swipe outside the raw controller's 96-unit center zone.
                f.one(340, 208, 600);
                f.one(280, 208, 620);
                boolean delivered = f.flag("deliveredPointer"), quarantined = f.flag("readerMultiContact"),
                        ignoring = f.flag("ignoreUntilAllUp");
                f.up(650);
                check(f.output.keys.equals(java.util.List.of(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)),
                        "Reader: the next contact turns pages again (delivered=" + delivered + " quarantined="
                        + quarantined + " ignoring=" + ignoring + " keys=" + f.output.keys + " pinch="
                        + f.output.pinchActions + ")");
            }
        }
    }

    private static void checkBottomRecenter(Context context) {
        check(BottomRecenterFeedbackPolicy.retrySnapshotGap(
                        ControllerFeedbackAssets.RECENTER_LIFT, "SNAPSHOT_STALE", true)
                        && !BottomRecenterFeedbackPolicy.retrySnapshotGap(
                        ControllerFeedbackAssets.RECENTER_LIFT, "NO_LIVE_OUTPUT", true)
                        && !BottomRecenterFeedbackPolicy.retrySnapshotGap(
                        ControllerFeedbackAssets.RECENTER_LIFT, "SNAPSHOT_STALE", false),
                "Only a still-held recenter hint may recover from a stale format snapshot");
        for (int step = 0; step < 4; step++) {
            String key = BottomRecenterFeedbackPolicy.progressKey(step);
            check(BottomRecenterFeedbackPolicy.current(key, true, false)
                            && !BottomRecenterFeedbackPolicy.current(key, false, true)
                            && ModeChipRenderer.renderRecenterProgress(context, step).length > 0,
                    "Each recenter hold step must have an owned visual asset");
        }
        try (Fixture f = new Fixture(context, "MEDIA")) {
            f.allowBottomRecenter = true;
            // Synthetic ownership only: no device node or privileged scene call.
            set(f.raw, "touchExclusive", true);
            // Initial coordinate measured from an actual bottom-center Pod press.
            f.one(204, 404, 0);
            check(!f.flag("deliveredPointer") && f.output.bottomArmed == 0,
                    "Bottom hold must reserve touch without acting early");
            check(f.output.bottomProgress.isEmpty()
                            && f.ownsBottom(BottomRecenterFeedbackPolicy.progressKey(0))
                            && f.bottomProgressQueued(),
                    "Bottom contact owns the hold but must not show a timer on a tap");
            f.advanceBottomProgress();
            check(f.output.bottomProgress.isEmpty() && f.bottomProgressQueued(),
                    "Half-second contact must still be visually quiet");
            f.advanceBottomProgress();
            check(f.output.bottomProgress.equals(java.util.List.of(2)),
                    "The first visible countdown frame must arrive at one second");
            f.advanceBottomProgress();
            check(f.output.bottomProgress.equals(java.util.List.of(2, 3)),
                    "The held countdown must continue before the two-second deadline");
            f.armBottom();
            check(f.output.bottomArmed == 1 && f.output.bottomCommitted == 0,
                    "Two-second deadline must show a lift hint, not recenter immediately");
            check(f.ownsBottom(ControllerFeedbackAssets.RECENTER_LIFT)
                            && !f.ownsBottom(BottomRecenterFeedbackPolicy.progressKey(3))
                            && !f.bottomProgressQueued(),
                    "Lift instruction replaces the countdown and remains owned while held");
            f.up(2100);
            check(f.output.bottomCommitted == 1 && !f.flag("deliveredPointer"),
                    "Only release after arming may request recenter");
            check(!f.ownsBottom(ControllerFeedbackAssets.RECENTER_LIFT),
                    "Release must end lift-instruction ownership");
            f.one(208, 358, 2400);
            f.one(250, 358, 2450);
            check(!f.bottomProgressQueued()
                            && !f.ownsBottom(BottomRecenterFeedbackPolicy.progressKey(0)),
                    "Moving out of the hold cancels its progress feedback immediately");
            f.armBottom();
            f.up(4600);
            check(f.output.bottomCommitted == 1 && f.output.bottomArmed == 1,
                    "Movement must cancel the reserved hold");
            f.one(208, 358, 4800);
            f.two(208, 358, 210, 360, 4850);
            f.up(7000);
            check(f.output.bottomCommitted == 1, "Second finger must cancel recenter");
            f.one(208, 358, 7200);
            f.bottomRevision++;
            f.armBottom();
            f.up(9400);
            check(f.output.bottomCommitted == 1,
                    "Privilege-source change during hold must cancel recenter");
            f.one(208, 358, 9600);
            f.armBottom();
            f.bottomRevision++;
            f.up(11800);
            check(f.output.bottomCommitted == 1,
                    "Privilege-source change after arming must cancel recenter");
        }
        try (Fixture f = new Fixture(context, "MEDIA")) {
            f.allowBottomRecenter = true;
            set(f.raw, "active", false);
            f.one(204, 404, 0);
            check(!f.flag("touchExclusive") && f.output.bottomArmed == 0,
                    "Native hold must only observe, never grab the touchscreen");
            check(f.output.bottomProgress.isEmpty()
                            && f.ownsBottom(BottomRecenterFeedbackPolicy.progressKey(0)),
                    "Native tap must not show a countdown or claim touch input");
            f.advanceBottomProgress();
            check(f.output.bottomProgress.isEmpty(),
                    "Native half-second hold must also remain visually quiet");
            f.advanceBottomProgress();
            check(f.output.bottomProgress.equals(java.util.List.of(2)),
                    "Native first visible countdown must arrive at one second");
            f.armBottom();
            check(f.output.bottomArmed == 1,
                    "Native bottom hold must show the lift hint after its deadline");
            check(f.ownsBottom(ControllerFeedbackAssets.RECENTER_LIFT),
                    "Native lift hint remains owned while the finger stays down");
            f.up(2100);
            check(f.output.bottomCommitted == 1 && f.output.bottomNativeCommitted == 1
                            && !f.flag("touchExclusive"),
                    "Native release must request recenter without taking touch ownership");
            f.one(204, 404, 2400);
            f.two(204, 404, 205, 403, 2450);
            f.armBottom();
            f.up(4600);
            check(f.output.bottomCommitted == 1,
                    "Native second finger must cancel recenter");
            f.one(204, 404, 4800);
            f.bottomRevision++;
            f.armBottom();
            f.up(7000);
            check(f.output.bottomCommitted == 1,
                    "Native privilege-source change must cancel recenter");
            f.one(204, 330, 7200);
            f.armBottom();
            f.up(9400);
            check(f.output.bottomCommitted == 1,
                    "Native touch above the bottom strip must not request recenter");
        }
        try (Fixture f = new Fixture(context, "MEDIA")) {
            set(f.raw, "touchExclusive", true);
            f.one(208, 358, 0);
            check(f.flag("deliveredPointer"), "Off-default shortcut must not reserve touch");
            f.up(120);
        }
        for (boolean nativeInput : new boolean[] {false, true}) {
            try (Fixture f = new Fixture(context, "MEDIA")) {
                f.allowBottomRecenter = true;
                set(f.raw, "touchExclusive", !nativeInput);
                set(f.raw, "active", !nativeInput);
                f.one(208, 416, 0);
                check(f.bottomProgressQueued(),
                        "A touch at the last bottom coordinate must start the hold");
                f.armBottom();
                f.up(2100);
                check(f.output.bottomCommitted == 1,
                        "The extreme bottom edge must commit after a held release");
            }
            try (Fixture f = new Fixture(context, "MEDIA")) {
                f.allowBottomRecenter = true;
                set(f.raw, "touchExclusive", !nativeInput);
                set(f.raw, "active", !nativeInput);
                f.one(204, 404, 0);
                f.up(120);
                check(f.output.bottomProgress.isEmpty()
                                && f.output.bottomArmed == 0
                                && f.output.bottomCommitted == 0
                                && !f.bottomProgressQueued(),
                        "Short bottom-center tap must not show timer or recenter in either mode");
            }
        }
    }

    private static void checkTopHold(Context context) {
        for (boolean nativeInput : new boolean[] {false, true}) {
            try (Fixture f = new Fixture(context, "MEDIA")) {
                f.allowTopHold = true;
                set(f.raw, "touchExclusive", !nativeInput);
                set(f.raw, "active", !nativeInput);
                f.one(208, 0, 0);
                check(f.topProgressQueued(),
                        "A touch at the first top coordinate must start the hold");
                f.armTop();
                f.up(2100);
                check(f.output.topCommitted == 1,
                        "The extreme top edge must commit after a held release");
            }
            try (Fixture f = new Fixture(context, "MEDIA")) {
                f.allowTopHold = true;
                set(f.raw, "touchExclusive", !nativeInput);
                set(f.raw, "active", !nativeInput);
                f.one(208, 24, 0);
                check(f.output.topProgress.isEmpty() && f.topProgressQueued(),
                        "Top contact must not flash a timer immediately");
                f.advanceTopProgress();
                check(f.output.topProgress.isEmpty(),
                        "Top hold remains visually quiet for the first half-second");
                f.advanceTopProgress();
                check(f.output.topProgress.equals(java.util.List.of(2))
                                && f.ownsEdge(EdgeHoldFeedbackPolicy.progressKey(true, 2)),
                        "Top hold countdown appears at one second");
                f.armTop();
                check(f.output.topArmed == 1 && f.output.topCommitted == 0
                                && f.ownsEdge(EdgeHoldFeedbackPolicy.TOP_LIFT),
                        "Top hold arms a persistent lift cue without running early");
                f.up(2100);
                check(f.output.topCommitted == 1 && !f.ownsEdge(EdgeHoldFeedbackPolicy.TOP_LIFT)
                                && (!nativeInput || !f.flag("touchExclusive")),
                        "Top action runs on release and Native never grabs the touchscreen");
                f.one(208, 24, 2400);
                f.up(2520);
                check(f.output.topCommitted == 1 && f.output.topProgress.size() == 1,
                        "A later short tap must not show another timer or run an action");
                f.one(208, 24, 2800);
                f.two(208, 24, 210, 26, 2850);
                f.armTop();
                f.up(5000);
                check(f.output.topCommitted == 1, "Second finger cancels top hold");
                f.one(208, 24, 5200);
                f.bottomRevision++;
                f.armTop();
                f.up(7400);
                check(f.output.topCommitted == 1, "Privilege-source change cancels top hold");
                f.one(208, 24, 7600);
                f.policyRevision += 2;
                f.armTop();
                f.up(9800);
                check(f.output.topCommitted == 1,
                        "Changing top action while held cancels the old cue and action");
            }
            try (Fixture f = new Fixture(context, "MEDIA")) {
                f.allowTopHold = true;
                set(f.raw, "touchExclusive", !nativeInput);
                set(f.raw, "active", !nativeInput);
                // The physical Pod trace began at (269, 34), outside the old
                // 160..256 zone, despite being a natural top-center press.
                f.one(269, 34, 0);
                f.armTop();
                f.up(2100);
                check(f.output.topCommitted == 1,
                        "A natural top-center press near the right edge must commit");
                f.one(127, 34, 2400);
                check(!f.topProgressQueued(), "Top-left corner must remain outside the hold zone");
                f.up(4600);
                f.one(289, 34, 4800);
                check(!f.topProgressQueued(), "Top-right corner must remain outside the hold zone");
                f.up(7000);
                check(f.output.topCommitted == 1,
                        "Top-corner presses must not run the mapped action");
            }
        }
        try (Fixture f = new Fixture(context, "MEDIA")) {
            f.one(208, 24, 0);
            check(!f.topProgressQueued(), "Unassigned top hold must stay inactive");
            f.up(120);
        }
    }

    /** Audio is deliberately unavailable, so a regression fails before an external effect. */
    private static void checkPinch(Context context) {
        try (Fixture f = new Fixture(context, "SWIPE")) {
            set(f.raw, "touchExclusive", true);
            f.two(150, 208, 250, 208, 400);
            check((Boolean) invoke(f.raw, "canContinuePinch", new Class<?>[0]), "Two-finger freshness permits pinch");
            try {
                Object dispatched = get(f.raw, "dispatchedTouchFrame");
                long epoch=(Long)invoke(dispatched,"pinchEpoch",new Class<?>[0]);
                Constructor<?> queued=f.frameType.getDeclaredConstructor(int.class,long.class,long.class,
                        int[].class,float[].class,float[].class,float.class,float.class,float.class,float.class,
                        long.class,boolean.class,long.class);
                queued.setAccessible(true);
                int generation=(Integer)invoke(get(f.raw,"streamSession"),"current",new Class<?>[0]);
                Object motion=queued.newInstance(generation,f.sequence+1,f.contactState+1,new int[]{7,9},
                        new float[]{149,251},new float[]{208,208},149f,208f,200f,208f,f.base+401,true,epoch);
                set(f.raw,"latestTouchFrame",motion);
                check((Boolean)invoke(f.raw,"canContinuePinch",new Class<?>[0]),"Queued motion must not cancel same finger pair");
                Object replaced=queued.newInstance(generation,f.sequence+2,f.contactState+2,new int[]{7,9},
                        new float[]{149,251},new float[]{208,208},149f,208f,200f,208f,f.base+402,true,epoch+1);
                set(f.raw,"latestTouchFrame",replaced);
                check(!(Boolean)invoke(f.raw,"canContinuePinch",new Class<?>[0]),"Release/re-add must invalidate even reused IDs");
                set(f.raw,"latestTouchFrame",dispatched);
            } catch (ReflectiveOperationException problem) { throw failure("queued pinch",problem); }
            f.two(140, 208, 260, 208, 420);
            f.two(130, 208, 270, 208, 440);
            f.one(130, 208, 460);
            f.up(480);
            check(f.output.pinchActions.equals(java.util.List.of(0, 2, 1)), "Raw pinch DOWN/MOVE/UP ordering");
            check(f.output.actionCount() == 0, "Pinch must not emit keys or wheel scroll");
            f.two(150, 208, 250, 208, 500);
            f.two(140, 208, 260, 208, 520);
            set(f.raw, "pendingModeKeyCode", 115);
            f.two(130, 208, 270, 208, 540);
            check(f.output.pinchActions.get(f.output.pinchActions.size()-1) == 3, "Mode chord cancels pinch");
            set(f.raw, "pendingModeKeyCode", -1);
            f.up(560);
        }
        try (Fixture f = new Fixture(context, "SWIPE")) {
            set(f.raw, "touchExclusive", true);
            f.two(150, 208, 250, 208, 400);
            Object dispatched = get(f.raw, "dispatchedTouchFrame");
            f.up(420);
            set(f.raw, "dispatchedTouchFrame", dispatched);
            set(f.raw, "rawPointerCount", 2);
            check(!(Boolean) invoke(f.raw, "canContinuePinch", new Class<?>[0]), "Queued stale two-finger frame cannot start pinch after release");
        }
    }

    /** Exercise Raw recovery/all-up cleanup without opening UHID. Ready Trackpad
     * pinch eligibility is covered by the host contract and source review; this fixture's
     * closed mouse deliberately cannot satisfy Trackpad's native readiness gate. */
    private static void checkTrackpadRecoveryPinch(Context context, boolean cancel) {
        try (Fixture f = new Fixture(context, "TRACKPAD")) {
            set(f.raw, "touchExclusive", true);
            Object motion=get(f.raw,"trackpadMotion");
            Class<?>[] types={int[].class,float[].class,float[].class,long.class,boolean.class};
            invoke(motion,"frame",types,new int[0],new float[0],new float[0],f.base,false);
            invoke(motion,"frame",types,new int[]{7},new float[]{100},new float[]{208},f.base+100,false);
            invoke(motion,"frame",types,new int[]{7},new float[]{200},new float[]{208},f.base+120,false);
            check((Boolean)invoke(motion,"pointerRecoveryActive",new Class<?>[0]),"Recovery latch must be armed");
            if(cancel)invoke(motion,"cancel",new Class<?>[0]);
            f.two(150,208,250,208,400);
            f.two(140,208,260,208,420);
            check(f.output.pinchActions.isEmpty(),"Recovered contact must not promote to Raw pinch after cancel="+cancel);
            f.up(480);
            check(!(Boolean)invoke(motion,"pointerRecoveryActive",new Class<?>[0]),"Raw all-up clears recovery quarantine");
            Object mode=invoke(f.view,"getMode",new Class<?>[0]);
            Object swipe=null;
            for(Object value:mode.getClass().getEnumConstants())
                if(((Enum<?>)value).name().equals("SWIPE"))swipe=value;
            check(swipe!=null,"Swipe fixture mode exists");
            invoke(f.view,"restoreMode",new Class<?>[]{mode.getClass()},swipe);
            f.two(150,208,250,208,500);
            f.two(140,208,260,208,520);
            f.up(540);
            check(f.output.pinchActions.equals(java.util.List.of(0,1)),"Fresh Swipe contact may pinch after recovery all-up");
            f.assertUnopened();
        }
    }

    private static final class OutputDisabledContext extends ContextWrapper {
        OutputDisabledContext(Context base) { super(base); }
        @Override public Object getSystemService(String name) {
            if (Context.AUDIO_SERVICE.equals(name) || Context.MEDIA_SESSION_SERVICE.equals(name))
                return null;
            return super.getSystemService(name);
        }
        @Override public Context getApplicationContext() { return this; }
    }

    private static final class Fixture implements AutoCloseable {
        final Output output = new Output();
        long base;
        Object raw, view;
        Constructor<?> frameConstructor;
        Class<?> frameType;
        long sequence, contactState;
        int[] previousIds = new int[0];
        float lastX = 208, lastY = 208;
        boolean allowHomeForward;
        boolean allowShortcutCallbacks;
        boolean launcherShowing;
        boolean returnUseful;
        boolean podAwake = true;
        boolean allowBottomRecenter;
        boolean allowTopHold;
        boolean allowSideHold;
        long bottomRevision = 1;
        long policyRevision = 2;
        int allowedHardwareForward = -1;

        Fixture(Context context, String mode) {
            try {
                // Use the target loader for every app type. --no-restart can give
                // instrumentation a different loader even with the same package name.
                ClassLoader loader = context.getClassLoader();
                Class<?> rawType = loader.loadClass("app.inairos.toolkit.RawPodInputController");
                Class<?> listenerType = loader.loadClass(rawType.getName() + "$Listener");
                Class<?> forwarderType = loader.loadClass(rawType.getName() + "$KeyForwarder");
                Class<?> inputType = loader.loadClass("app.inairos.toolkit.CircularGestureView$Input");
                Class<?> modeType = loader.loadClass("app.inairos.toolkit.CircularGestureView$Mode");
                Object input = Proxy.newProxyInstance(loader, new Class<?>[] {inputType},
                        (proxy, method, args) -> output.input(proxy, method, args));
                Object listener = Proxy.newProxyInstance(loader, new Class<?>[] {listenerType},
                        (proxy, method, args) -> {
                            if (method.getDeclaringClass() == Object.class)
                                return objectMethod(proxy, method, args);
                            switch (method.getName()) {
                                case "onHomeInputReleased": output.homeInputReleases++; return null;
                                case "onHaptic": case "onCenterHint": case "onDpadSelectArmed":
                                case "onPhysicalTouchReleased":
                                case "onPhysicalTouchStarted": return null;  // 972's tap reminder hook
                                case "allowBottomRecenter": return allowBottomRecenter;
                                case "allowTopHold": return allowTopHold;
                                case "allowSideHold": return allowSideHold;
                                case "bottomRecenterSourceRevision": return bottomRevision;
                                case "edgeHoldPolicyRevision": return policyRevision;
                                case "onBottomRecenterProgress":
                                    output.bottomProgress.add((Integer) args[0]); return null;
                                case "onBottomRecenterArmed": output.bottomArmed++; return null;
                                case "onBottomRecenterEnded":
                                    if ((Boolean) args[0]) {
                                        output.bottomCommitted++;
                                        if ((Boolean) args[3]) output.bottomNativeCommitted++;
                                    }
                                    return null;
                                case "onTopHoldProgress":
                                    output.topProgress.add((Integer) args[0]); return null;
                                case "onTopHoldArmed": output.topArmed++; return null;
                                case "onTopHoldEnded":
                                    if ((Boolean) args[0]) output.topCommitted++;
                                    return null;
                                case "onSideHoldProgress":
                                    output.sideProgress.add((Boolean) args[0]
                                            ? 10 + (Integer) args[1] : (Integer) args[1]);
                                    return null;
                                case "onSideHoldArmed": return null;
                                case "onSideHoldEnded":
                                    if ((Boolean) args[1]) output.sideCommitted[(Boolean) args[0] ? 1 : 0]++;
                                    return null;
                                case "onReleaseHint":
                                    check(allowShortcutCallbacks, "Unexpected handoff hint"); return null;
                                case "onPendingMode":
                                    check(allowShortcutCallbacks, "Unexpected mode preview");
                                    output.pendingModes.add(args[0] == null ? "NATIVE" : ((Enum<?>) args[0]).name());
                                    return null;
                                case "onPodWidgetDeckInputCancelled": return null;
                                case "onDisplayModeMenuToggleRequested":
                                    check(allowShortcutCallbacks, "Unexpected menu action");
                                    output.menuToggles++; return null;
                                case "onLongHomeRequested":
                                    check(allowShortcutCallbacks, "Unexpected long Home action");
                                    output.longHomes++; return null;
                                case "onStopped":
                                    check(allowShortcutCallbacks, "Unexpected controller stop"); return null;
                                case "onNativeTrackpad": output.natives++; return null;
                                case "onModeChanged": output.modeChanges++; return null;
                                case "homeLauncherShowing": return launcherShowing;
                                case "customReturnUseful": return returnUseful;
                                case "podAwake": return podAwake;
                                case "onHomeVisitOpened": output.homeOpened++; return null;
                                default: throw new AssertionError("Unexpected raw callback: " + method.getName());
                            }
                        });
                Object forwarder = Proxy.newProxyInstance(loader, new Class<?>[] {forwarderType},
                        (proxy, method, args) -> {
                            if (method.getDeclaringClass() == Object.class)
                                return objectMethod(proxy, method, args);
                            check(method.getName().equals("forward")
                                    && (allowHomeForward && ((Integer) args[0]) == 102
                                    || ((Integer) args[0]) == allowedHardwareForward),
                                    "Unexpected hardware-key forwarding");
                            output.hardwareForwards++;
                            if (((Integer) args[0]) == 102) output.homeForwards++;
                            return null;
                        });
                Constructor<?> constructor = rawType.getDeclaredConstructor(Context.class,
                        listenerType, inputType, forwarderType);
                constructor.setAccessible(true);
                raw = constructor.newInstance(context, listener, input, forwarder);
                view = get(raw, "gestureView");
                check(get(view, "audio") == null, "Fixture must not hold an AudioManager");
                Object selected = null;
                for (Object candidate : modeType.getEnumConstants())
                    if (((Enum<?>) candidate).name().equals(mode)) selected = candidate;
                check(selected != null, "Unknown fixture mode " + mode);
                invoke(view, "restoreMode", new Class<?>[] {modeType}, selected);
                frameType = loader.loadClass(rawType.getName() + "$TouchFrame");
                frameConstructor = frameType.getDeclaredConstructor(int.class, long.class,
                        long.class, int[].class, float[].class, float[].class, float.class,
                        float.class, float.class, float.class, long.class, boolean.class);
                frameConstructor.setAccessible(true);
                assertUnopened();
                // Bypass activation: no start/openStreams/setState. A stop test only
                // tears down this fixture with every native handle still unopened.
                set(raw, "active", true);
                set(raw, "running", true);
                // Start after construction so a cold view/font load cannot consume
                // the synthetic 400 ms wait past restoreMode's center rearm guard.
                base = SystemClock.uptimeMillis();
            } catch (Throwable problem) {
                close();
                throw failure("constructor", problem);
            }
        }

        void restoreMode(String name) {
            Class<?> modeType = get(view, "mode").getClass();
            for (Object candidate : modeType.getEnumConstants()) {
                if (((Enum<?>) candidate).name().equals(name)) {
                    invoke(view, "restoreMode", new Class<?>[]{modeType}, candidate);
                    return;
                }
            }
            throw new AssertionError("Unknown fixture mode " + name);
        }
        void one(float x, float y, long offset) {
            frame(new int[] {7}, new float[] {x}, new float[] {y}, offset);
        }
        void two(float x, float y, float secondX, float secondY, long offset) {
            frame(new int[] {7, 9}, new float[] {x, secondX}, new float[] {y, secondY}, offset);
        }
        void up(long offset) { frame(new int[0], new float[0], new float[0], offset); }
        void frame(int[] ids, float[] xs, float[] ys, long offset) {
            try {
                if (!Arrays.equals(previousIds, ids) || ids.length != 1
                        || xs[0] != lastX || ys[0] != lastY) contactState++;
                previousIds = ids.clone();
                float cx = lastX, cy = lastY;
                if (ids.length > 0) {
                    lastX = xs[0]; lastY = ys[0]; cx = cy = 0;
                    for (int i = 0; i < ids.length; i++) { cx += xs[i]; cy += ys[i]; }
                    cx /= ids.length; cy /= ids.length;
                }
                int generation = (Integer) invoke(get(raw, "streamSession"), "current", new Class<?>[0]);
                Object frame = frameConstructor.newInstance(generation, ++sequence, contactState,
                        ids, xs, ys, lastX, lastY, cx, cy, base + offset, true);
                // Real reader dispatch establishes both of these before view repeat guards run.
                set(raw, "latestTouchFrame", frame);
                call("handleFrame", new Class<?>[] {frameType}, frame);
                assertUnopened();
            } catch (Throwable problem) { throw failure("frame " + sequence, problem); }
        }
        void shortcut(String owner, boolean held) {
            if (owner.equals("pendingVolume")) set(raw, "pendingModeKeyCode", held ? 115 : -1);
            else if (owner.equals("heldVolume")) ((boolean[]) get(raw, "physicalVolumeDown"))[0] = held;
            else set(raw, "displayMenuHomeClaimed", held);
        }
        void settleCenter() {
            // Advance only the fixture's stationary dwell, without yielding to real timers.
            set(get(raw, "centerContactTracker"), "stableSince", SystemClock.uptimeMillis() - 120L);
        }
        void armBottom() {
            Runnable deadline = (Runnable) get(raw, "armBottomRecenter");
            ((Handler) get(raw, "main")).removeCallbacks(deadline);
            deadline.run();
            assertUnopened();
        }
        void armTop() {
            Runnable deadline = (Runnable) get(raw, "armTopHold");
            ((Handler) get(raw, "main")).removeCallbacks(deadline);
            deadline.run();
            assertUnopened();
        }
        void armSide(boolean right) {
            Runnable deadline = ((Runnable[]) get(raw, "armSideHolds"))[right ? 1 : 0];
            ((Handler) get(raw, "main")).removeCallbacks(deadline);
            deadline.run();
            assertUnopened();
        }
        void advanceSideProgress(boolean right) {
            Runnable progress = ((Runnable[]) get(raw, "advanceSideProgress"))[right ? 1 : 0];
            ((Handler) get(raw, "main")).removeCallbacks(progress);
            progress.run();
            assertUnopened();
        }
        boolean sideProgressQueued(boolean right) {
            return ((Handler) get(raw, "main")).hasCallbacks(
                    ((Runnable[]) get(raw, "advanceSideProgress"))[right ? 1 : 0]);
        }
        void advanceTopProgress() {
            Runnable progress = (Runnable) get(raw, "advanceTopHoldProgress");
            ((Handler) get(raw, "main")).removeCallbacks(progress);
            progress.run();
            assertUnopened();
        }
        boolean topProgressQueued() {
            return ((Handler) get(raw, "main")).hasCallbacks(
                    (Runnable) get(raw, "advanceTopHoldProgress"));
        }
        boolean ownsEdge(String key) {
            return (Boolean) invoke(raw, "ownsEdgeHoldFeedback",
                    new Class<?>[] {String.class}, key);
        }
        void advanceBottomProgress() {
            Runnable progress = (Runnable) get(raw, "advanceBottomRecenterProgress");
            ((Handler) get(raw, "main")).removeCallbacks(progress);
            progress.run();
            assertUnopened();
        }
        boolean bottomProgressQueued() {
            return ((Handler) get(raw, "main")).hasCallbacks(
                    (Runnable) get(raw, "advanceBottomRecenterProgress"));
        }
        boolean ownsBottom(String key) {
            return (Boolean) invoke(raw, "ownsBottomRecenterFeedback",
                    new Class<?>[] {String.class}, key);
        }
        void key(int code, int value, boolean allowForward) {
            allowedHardwareForward = allowForward ? code : -1;
            // Model ownership of this edge only. Streams/fds remain null/-1; no grab method is called.
            set(raw, "keysExclusive", true);
            try { call("handleHardwareKey", new Class<?>[] {int.class, int.class}, code, value); }
            finally { set(raw, "keysExclusive", false); allowedHardwareForward = -1; }
            assertUnopened();
        }
        boolean flag(String name) { return (Boolean) get(raw, name); }
        boolean homeReturnQueued() {
            return ((Handler) get(raw, "main")).hasCallbacks((Runnable) get(raw, "homeReturnTick"));
        }
        /** Let real time pass for the Home visit's timer, then run it now (no other timers). */
        void runHomeReturnAfter(long waitMs) {
            SystemClock.sleep(waitMs);
            Runnable tick = (Runnable) get(raw, "homeReturnTick");
            ((Handler) get(raw, "main")).removeCallbacks(tick);
            tick.run();
        }
        boolean homeDeadlineQueued() {
            return ((Handler) get(raw, "main")).hasCallbacks((Runnable) get(raw, "triggerLongHome"));
        }
        void expireHomeDeadline() {
            // Run the real deadline callback deterministically without sleeping or
            // allowing unrelated gesture timers to run between synthetic frames.
            Runnable deadline = (Runnable) get(raw, "triggerLongHome");
            ((Handler) get(raw, "main")).removeCallbacks(deadline);
            set(raw, "keysExclusive", true);
            try { deadline.run(); }
            finally { set(raw, "keysExclusive", false); }
            assertUnopened();
        }
        Object call(String name, Class<?>[] types, Object... args) { return invoke(raw, name, types, args); }
        void assertUnopened() {
            for (String stream : new String[] {"touchStream", "keyStream", "volumeDownStream"})
                check(get(raw, stream) == null, "Fixture opened " + stream);
            check(((Integer) get(get(raw, "trackpad"), "fd")) == -1,
                    "Fixture must leave the native trackpad unopened");
            check(!(Boolean) get(raw, "keysExclusive"), "Fixture must not grab keys");
        }
        @Override public void close() {
            if (raw == null) return;
            set(raw, "running", false);
            // These handlers belong only to this synthetic raw controller/view.
            ((Handler) get(raw, "main")).removeCallbacksAndMessages(null);
            if (view != null) invoke(view, "releaseResources", new Class<?>[0]);
            assertUnopened();
        }
    }

    private static final class Output {
        final ArrayList<Integer> pinchActions = new ArrayList<>();
        final ArrayList<Integer> keys = new ArrayList<>();
        final ArrayList<String> pendingModes = new ArrayList<>();
        int scrolls, contextStarts, homeForwards, hardwareForwards, menuToggles, longHomes;
        int natives, modeChanges, homeOpened, homeInputReleases;
        int bottomArmed, bottomCommitted, bottomNativeCommitted;
        final ArrayList<Integer> bottomProgress = new ArrayList<>();
        int topArmed, topCommitted;
        final ArrayList<Integer> topProgress = new ArrayList<>();
        final int[] sideCommitted = new int[2];
        final ArrayList<Integer> sideProgress = new ArrayList<>();
        int actionCount() { return keys.size() + scrolls + contextStarts; }
        Object input(Object proxy, Method method, Object[] args) {
            if (method.getDeclaringClass() == Object.class) return objectMethod(proxy, method, args);
            switch (method.getName()) {
                case "isReady": return true;
                case "pinch": pinchActions.add((Integer) args[0]); return true;
                case "windowDistancePinch":
                    check((int) args[0] == MotionEvent.ACTION_CANCEL, "Mode cycling can only cancel distance input");
                    return false;
                case "sendKey": keys.add((Integer) args[0]); return null;
                case "scroll": case "scrollAxes": case "scrollZone": scrolls++; return null;
                case "setDpadContextPress": if ((Boolean) args[0]) contextStarts++; return null;
                default: throw new AssertionError("Unexpected input output: " + method.getName());
            }
        }
    }

    private static Object objectMethod(Object proxy, Method method, Object[] args) {
        switch (method.getName()) {
            case "toString": return "FakeRawGestureOutput";
            case "hashCode": return System.identityHashCode(proxy);
            case "equals": return proxy == args[0];
            default: throw new AssertionError("Unexpected Object method " + method.getName());
        }
    }
    private static Object get(Object target, String name) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException problem) { throw failure("get " + name, problem); }
    }
    private static void set(Object target, String name, Object value) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException problem) { throw failure("set " + name, problem); }
    }
    private static Object invoke(Object target, String name, Class<?>[] types, Object... args) {
        try {
            Method method = target.getClass().getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method.invoke(target, args);
        } catch (ReflectiveOperationException problem) { throw failure(name, problem); }
    }
    private static AssertionError failure(String operation, Throwable problem) {
        Throwable cause = problem instanceof InvocationTargetException
                ? ((InvocationTargetException) problem).getCause() : problem;
        return new AssertionError("Raw fixture " + operation + " failed: " + cause, cause);
    }
    private static void keys(Fixture f, int... expected) {
        check(f.output.keys.size() == expected.length,
                "Expected " + expected.length + " keys, got " + f.output.keys);
        for (int i = 0; i < expected.length; i++)
            check(f.output.keys.get(i) == expected[i], "Unexpected key sequence " + f.output.keys);
    }
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
