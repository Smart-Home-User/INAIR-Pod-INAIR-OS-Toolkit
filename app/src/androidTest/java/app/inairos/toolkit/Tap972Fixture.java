package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.SystemClock;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;

/**
 * After a switch from a custom gesture mode to Native Air Mouse, the red "Tap the Pod screen once" card
 * stays until the Pod screen is touched, comes back if another popup replaced it before the tap, and closes without a
 * tap when a custom mode comes back or the controls stop.
 * It says why the cursor may not move (after Trackpad or another gesture mode).
 */
final class Tap972Fixture {
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Tap972Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Tap972Fixture f = new Tap972Fixture(inst);
        f.reminder();
        f.words();
        f.artwork();
        f.helper();
        return f.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private void reminder() {
        NativeTapReminder reminder = new NativeTapReminder();
        check(!reminder.waiting() && !reminder.touched(), "Nothing is waiting at first; a touch then does nothing");
        reminder.start();
        check(reminder.waiting(), "Switching to Native Air Mouse starts the reminder");
        check(reminder.touched() && !reminder.waiting(), "The first Pod touch closes it");
        check(!reminder.touched(), "...once");
        reminder.start();
        reminder.clear();
        check(!reminder.waiting(), "A custom mode coming back (or Stop) clears it without a tap");
        String tap = GestureNoticePolicy.NATIVE_TAP_FIRST;
        check(NativeTapReminder.reshow(true, true, true, "automation_gesture~x", false),
                "It comes back once another popup that took its place has gone");
        check(!NativeTapReminder.reshow(true, true, true, "automation_gesture~x", true),
                "...not while that popup is still on screen");
        check(!NativeTapReminder.reshow(true, true, true, tap, false),
                "Its own notice ending by itself (no display) doesn't loop it");
        check(!NativeTapReminder.reshow(false, true, true, "other", false), "Not after the tap");
        check(!NativeTapReminder.reshow(true, false, true, "other", false), "Not in a custom mode");
        check(!NativeTapReminder.reshow(true, true, false, "other", false), "Not without a display to show it on");
        check(!NativeTapReminder.reshow(true, true, true, null, false), "Not when nothing replaced it");
        ownClose(tap);
    }

    /**
     * On the Pod the
     * notice closed itself 2 to 3 s after the switch (the display changed while the air mouse was restored). Before the
     * tap it comes back, a few times at most.
     */
    private void ownClose(String tap) {
        NativeTapReminder reminder = new NativeTapReminder();
        reminder.start();
        check(reminder.returnAfterOwnClose(true, true, tap, false),
                "977: its own notice closed before the tap, so it comes back");
        check(reminder.ownReturns() == 1, "...counted once (" + reminder.ownReturns() + ")");
        check(!reminder.returnAfterOwnClose(true, true, tap, true), "...not while a notice is on screen or on its way");
        check(!reminder.returnAfterOwnClose(true, false, tap, false), "...not without a display to show it on");
        check(!reminder.returnAfterOwnClose(false, true, tap, false), "...not in a custom mode");
        check(!reminder.returnAfterOwnClose(true, true, "automation_gesture~x", false),
                "...not when another popup is the latest (that's the replaced case)");
        check(!reminder.returnAfterOwnClose(true, true, null, false), "...not when nothing was shown");
        int returns = 1;
        while (reminder.returnAfterOwnClose(true, true, tap, false)) returns++;
        check(returns == NativeTapReminder.MAX_OWN_RETURNS && NativeTapReminder.MAX_OWN_RETURNS >= 3,
                "A notice that keeps closing comes back at most " + NativeTapReminder.MAX_OWN_RETURNS + " times ("
                        + returns + ")");
        reminder.start();
        check(reminder.returnAfterOwnClose(true, true, tap, false), "A new switch to Native Air Mouse starts a new count");
        check(reminder.touched() && !reminder.returnAfterOwnClose(true, true, tap, false),
                "After the tap it never comes back");
        reminder.start();
        reminder.clear();
        check(!reminder.returnAfterOwnClose(true, true, tap, false), "...nor after a custom mode or Stop cleared it");
    }

    private void words() throws Exception {
        GestureNoticePolicy.Content content = GestureNoticePolicy.content(GestureNoticePolicy.NATIVE_TAP_FIRST);
        // The popup says why: after Trackpad (or another gesture mode) the cursor may not move until the
        // Pod screen is tapped. Same compact popup: a title and one line.
        check(content != null && "Tap the Pod screen once".equals(content.title())
                        && "The cursor may not move after Trackpad or other modes".equals(content.hint()),
                "975: the compact popup says why the cursor may not move (title \""
                        + (content == null ? null : content.title()) + "\", line \""
                        + (content == null ? null : content.hint()) + "\")");
        check(!content.held() && "NATIVE".equals(content.action()), "The compact card belongs to Native Air Mouse");
        check(content.hint().indexOf(',') < 0 && content.title().indexOf(',') < 0,
                "No comma in the compact popup (its font draws it raised)");
        // Both lines fit the compact popup whole (800 wide, text from 134 to 40 before the right edge).
        SafeBitmapText text = SafeBitmapText.get(context);
        float room = CompactGestureNoticeRenderer.WIDTH - 40f - 134f;
        check(text.ellipsize(content.title(), room, 32f, true).equals(content.title()),
                "The title fits the compact popup: " + text.width(content.title(), 32f, true) + " of " + room);
        check(text.ellipsize(content.hint(), room, 23f, false).equals(content.hint()),
                "The line fits the compact popup: " + text.width(content.hint(), 23f, false) + " of " + room);
        check(text.width(content.hint(), 23f, false) <= room * 0.96f,
                "...with room to spare: " + text.width(content.hint(), 23f, false) + " of " + room);
        // The full card's two lines, read from the app (not compiled into this test).
        String why = (String) field("NATIVE_TAP_WHY"), then = (String) field("NATIVE_TAP_THEN");
        check(why.contains("Trackpad") && why.contains("gesture mode") && why.contains("may not move")
                        && why.contains("Pod screen"),
                "The full card says why: " + why);
        check(then.startsWith("Tap") && then.contains("move the Pod"), "...and what to do: " + then);
        check(GestureNoticePolicy.current(GestureNoticePolicy.NATIVE_TAP_FIRST, GestureNoticePolicy.NATIVE_TAP_FIRST,
                        false, null)
                        && !GestureNoticePolicy.current(GestureNoticePolicy.NATIVE_TAP_FIRST,
                        GestureNoticePolicy.NATIVE_TAP_FIRST, true, "TRACKPAD"),
                "It belongs to Native Air Mouse only (a custom mode's card takes over)");
        check(NativeGestureNoticeHost.visibleDuration(1600L, true, false) == CompactGestureNoticePolicy.UNTIL_RELEASE,
                "The compact notice can stay until its authority ends (until dismissed)");
    }

    private static Object field(String name) throws Exception {
        Field field = GestureNoticePolicy.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(null);
    }

    /** Pixels close to PodUi.ERROR (the red accent). */
    private static int red(Bitmap image) {
        int count = 0, target = PodUi.ERROR;
        for (int y = 0; y < image.getHeight(); y++)
            for (int x = 0; x < image.getWidth(); x++) {
                int p = image.getPixel(x, y);
                if (Color.alpha(p) > 200 && Math.abs(Color.red(p) - Color.red(target)) < 24
                        && Math.abs(Color.green(p) - Color.green(target)) < 24
                        && Math.abs(Color.blue(p) - Color.blue(target)) < 24) count++;
            }
        return count;
    }

    private void save(byte[] png, String name) {
        int width = context.getResources().getDisplayMetrics().widthPixels;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(context.getExternalFilesDir(null), name + "-" + width + ".png"))) {
            out.write(png);
        } catch (java.io.IOException ignored) {
            // the picture is only for review
        }
    }

    private void artwork() {
        Map<String, byte[]> assets = ControllerFeedbackAssets.render(context);
        byte[] card = assets.get(GestureNoticePolicy.NATIVE_TAP_FIRST);
        byte[] notice = assets.get(GestureNoticePolicy.NATIVE_TAP_FIRST + "_notice");
        byte[] plain = assets.get(ControllerFeedbackAssets.NATIVE + "_notice");
        check(card != null && notice != null && plain != null, "The full card and compact notice are rendered");
        Bitmap cardImage = BitmapFactory.decodeByteArray(card, 0, card.length);
        Bitmap noticeImage = BitmapFactory.decodeByteArray(notice, 0, notice.length);
        Bitmap plainImage = BitmapFactory.decodeByteArray(plain, 0, plain.length);
        int cardRed = red(cardImage), noticeRed = red(noticeImage), plainRed = red(plainImage);
        check(cardRed > 50, "The full card is red: " + cardRed);
        check(noticeRed > 30, "The compact notice is red: " + noticeRed);
        check(plainRed == 0, "The plain Native Air Mouse notice stays cyan: " + plainRed);
        save(card, "tap-972-card");
        save(notice, "tap-972-notice");
    }

    private void helper() throws Exception {
        PrivilegedUserService helper = new PrivilegedUserService(null);
        inst.waitForIdleSync();
        Field field = PrivilegedUserService.class.getDeclaredField("nativeTapReminder");
        field.setAccessible(true);
        NativeTapReminder reminder = (NativeTapReminder) field.get(helper);
        Method show = PrivilegedUserService.class.getDeclaredMethod("showHelperNativeTapFirst");
        show.setAccessible(true);
        Method dismiss = PrivilegedUserService.class.getDeclaredMethod("dismissNativeTapReminder", String.class);
        dismiss.setAccessible(true);
        inst.runOnMainSync(() -> {
            try { show.invoke(helper); } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        });
        boolean[] waiting = new boolean[1];
        inst.runOnMainSync(() -> waiting[0] = reminder.waiting());
        check(waiting[0], "The helper starts the reminder on the switch to Native Air Mouse");
        inst.runOnMainSync(() -> {
            try { dismiss.invoke(helper, "test tap"); } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        });
        inst.runOnMainSync(() -> waiting[0] = reminder.waiting());
        check(!waiting[0], "A Pod touch closes it in the helper");
        // A helper whose controls aren't running drops a waiting reminder at its next check instead of re-showing it.
        inst.runOnMainSync(() -> {
            try { show.invoke(helper); } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        });
        SystemClock.sleep(NativeTapReminder.CHECK_MS + 600L);
        inst.waitForIdleSync();
        inst.runOnMainSync(() -> waiting[0] = reminder.waiting());
        check(!waiting[0], "With the controls stopped, the reminder clears itself at its next check");
    }
}
