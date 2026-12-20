package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 981 checks, run by PopupPolishInstrumentation with "-e fixture fixes981":
 * <ul>
 *   <li>Service off: the selected, connected backend reads amber "Connected · Service off" while the service is
 *   stopped; the service card says to start it; with nothing connected the card keeps "Native Pod controls".</li>
 *   <li>Switching: from Root, a tap on Shizuku while Shizuku isn't running opens "Shizuku isn't running" instead of
 *   doing nothing; Cancel keeps Root and nothing waits; a Start/Open waits for Shizuku and gives up when late.</li>
 *   <li>Closing the last app window on INAIR Home: the switch to Native Air Mouse starts on that change only (not
 *   when a custom mode is picked on Home) and waits for a touch or held key. It stays Native; the raw-input
 *   side is checked by RawGestureOwnershipInstrumentation "-e fixture homeVisit".</li>
 * </ul>
 * The red tap card on a Home visit and the Pod's real Home/app windows are Pod checks.
 */
final class Fixes981Fixture {
    private final Instrumentation inst;
    private int checks;

    private Fixes981Fixture(Instrumentation inst) { this.inst = inst; }

    static String run(Instrumentation inst) throws Exception {
        Fixes981Fixture fixture = new Fixes981Fixture(inst);
        fixture.serviceStatus();
        fixture.backendSwitchRules();
        fixture.homeArrival();
        fixture.switchPopup(inst.getTargetContext());
        return fixture.checks + " checks";
    }

    private void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        checks++;
    }

    // ---- service off ------------------------------------------------------------------------------------------------

    private void serviceStatus() {
        AppPreferences.ControllerState stopped = AppPreferences.ControllerState.STOPPED;
        check(ServiceStatus.serviceOff(true, true, stopped), "Connected, selected, service stopped: service off");
        for (AppPreferences.ControllerState running : new AppPreferences.ControllerState[]{
                AppPreferences.ControllerState.STARTING, AppPreferences.ControllerState.ACTIVE,
                AppPreferences.ControllerState.NATIVE}) {
            check(!ServiceStatus.serviceOff(true, true, running), "Service " + running + ": not service off");
        }
        check(!ServiceStatus.serviceOff(false, true, stopped), "Not connected: the usual status, not service off");
        check(!ServiceStatus.serviceOff(true, false, stopped), "The other (unselected) backend keeps its status");
        check(ServiceStatus.BUTTON_LINE.equals("Connected · Service off"), "Button line wording");
        check(ServiceStatus.BUTTON_LINE.length() <= "Connected - Local service".length(),
                "The button line is no longer than today's connected line (fits the two-line button)");
        check(ServiceStatus.CARD_DETAIL.startsWith("Tap Start service"), "The card says to start the service");
    }

    // ---- switching --------------------------------------------------------------------------------------------------

    private void backendSwitchRules() {
        AppPreferences.PrivilegeMode root = AppPreferences.PrivilegeMode.ROOT, shizuku = AppPreferences.PrivilegeMode.SHIZUKU,
                none = AppPreferences.PrivilegeMode.NONE;
        check(BackendSwitch.offerStart(root, shizuku, false), "Root in use, Shizuku tapped, not running: offer to start");
        check(!BackendSwitch.offerStart(root, shizuku, true), "Shizuku running: switch at once (no popup)");
        check(!BackendSwitch.offerStart(none, shizuku, false), "First setup (nothing chosen) keeps its own path");
        check(!BackendSwitch.offerStart(shizuku, root, false), "Root tapped: Root's own check, no Shizuku popup");
        long now = 100_000L, until = now + BackendSwitch.PENDING_MS;
        check(BackendSwitch.pending(now, until, false, root) == BackendSwitch.Pending.WAIT, "Waits while Shizuku starts");
        check(BackendSwitch.pending(now, until, true, root) == BackendSwitch.Pending.SWITCH, "Switches once it runs");
        check(BackendSwitch.pending(until + 1, until, true, root) == BackendSwitch.Pending.DROP, "Too late: dropped");
        check(BackendSwitch.pending(now, until, true, shizuku) == BackendSwitch.Pending.DROP,
                "Already on Shizuku (switched another way): dropped");
        check(BackendSwitch.pending(now, 0L, true, root) == BackendSwitch.Pending.DROP, "Nothing waiting");
        check(BackendSwitch.offerMessage(true).contains("Start Shizuku now")
                && BackendSwitch.offerMessage(false).contains("Open Shizuku and tap Start"),
                "The popup says what its button does (a build Toolkit can start, or one it can't)");
    }

    // ---- closing the last app window on INAIR Home ----------------------------------------------------------------

    private void homeArrival() {
        HomeArrival arrival = new HomeArrival();
        check(!arrival.observe(0), "Helper start on Home with no windows: no switch (no change seen)");
        check(!arrival.observe(0) && !arrival.pending(), "Still none: nothing (a custom mode picked on Home stays)");
        arrival.observe(3);
        check(!arrival.observe(2) && !arrival.pending(), "Closing some windows: nothing");
        check(!arrival.observe(-1), "An unreadable window list changes nothing");
        check(arrival.observe(0) && arrival.pending(), "The last window closed: start the Home visit");
        check(arrival.ready(true, true, true), "Home showing, custom mode, Pod awake: ready");
        for (int i = 0; i < HomeArrival.MAX_WAITS; i++) check(arrival.waitAgain(), "Waits for a touch or key " + i);
        check(!arrival.waitAgain() && !arrival.pending(), "Gives up after " + HomeArrival.MAX_WAITS + " waits");
        arrival.observe(1);
        arrival.observe(0);
        check(!arrival.ready(false, true, true) && arrival.pending(), "Wait for Home to finish appearing");
        check(arrival.ready(true, true, true), "Delayed Home can complete the same close");
        arrival.observe(1);
        arrival.observe(0);
        check(!arrival.ready(true, false, true) && !arrival.pending(), "Already in Native Air Mouse: dropped");
        arrival.observe(1);
        arrival.observe(0);
        check(!arrival.ready(true, true, false), "Pod asleep or locked: dropped");
        arrival.observe(1);
        arrival.observe(0);
        arrival.observe(1);
        check(!arrival.pending(), "An app window opened again before the check: dropped");
        arrival.observe(0);
        arrival.done();
        check(!arrival.pending(), "Done once the visit started");
    }

    // ---- the popup on the real main page ---------------------------------------------------------------------------

    private void switchPopup(Context context) throws Exception {
        boolean shizukuRunning;
        try { shizukuRunning = rikka.shizuku.Shizuku.pingBinder(); } catch (RuntimeException e) { shizukuRunning = false; }
        check(!shizukuRunning, "The emulator has no running Shizuku (needed for this check)");
        AppPreferences.PrivilegeMode before = AppPreferences.getPrivilegeMode(context);
        Activity main = null;
        try {
            AppPreferences.setPrivilegeMode(context, AppPreferences.PrivilegeMode.ROOT);
            main = inst.startActivitySync(new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            settle();
            Activity page = main;
            Method choose = MainActivity.class.getDeclaredMethod("choosePrivilege", AppPreferences.PrivilegeMode.class);
            choose.setAccessible(true);
            inst.runOnMainSync(() -> {
                try { choose.invoke(page, AppPreferences.PrivilegeMode.SHIZUKU); }
                catch (Exception e) { throw new RuntimeException(e); }
            });
            settle();
            AlertDialog offer = (AlertDialog) field(page, "shizukuStartOffer");
            check(offer != null && offer.isShowing(), "From Root, tapping Shizuku while it isn't running opens a popup");
            AtomicReference<String> texts = new AtomicReference<>("");
            inst.runOnMainSync(() -> texts.set(texts(offer.getWindow().getDecorView())));
            check(texts.get().contains(BackendSwitch.OFFER_TITLE) && texts.get().contains("Toolkit stays on Root"),
                    "The popup says Shizuku isn't running and Toolkit stays on Root: " + texts.get());
            check(AppPreferences.getPrivilegeMode(context) == AppPreferences.PrivilegeMode.ROOT,
                    "Root stays selected while the popup is open");
            inst.runOnMainSync(() -> offer.getButton(DialogInterface.BUTTON_NEGATIVE).performClick());
            settle();
            check(!offer.isShowing() && (long) field(page, "pendingShizukuSwitchUntil") == 0L
                            && AppPreferences.getPrivilegeMode(context) == AppPreferences.PrivilegeMode.ROOT,
                    "Cancel closes it, keeps Root and leaves nothing waiting");
            // A Start/Open from the popup waits for Shizuku; it isn't running, so it keeps waiting, then gives up.
            Method complete = MainActivity.class.getDeclaredMethod("completePendingShizukuSwitch");
            complete.setAccessible(true);
            setField(page, "pendingShizukuSwitchUntil", SystemClock.elapsedRealtime() + 10_000L);
            inst.runOnMainSync(() -> { try { complete.invoke(page); } catch (Exception e) { throw new RuntimeException(e); } });
            check((long) field(page, "pendingShizukuSwitchUntil") != 0L
                    && AppPreferences.getPrivilegeMode(context) == AppPreferences.PrivilegeMode.ROOT,
                    "Shizuku not running yet: still waiting, still on Root");
            setField(page, "pendingShizukuSwitchUntil", SystemClock.elapsedRealtime() - 1L);
            inst.runOnMainSync(() -> { try { complete.invoke(page); } catch (Exception e) { throw new RuntimeException(e); } });
            check((long) field(page, "pendingShizukuSwitchUntil") == 0L, "Too late: no longer waiting");
            // Nothing is connected on the emulator: the card keeps its usual line.
            AtomicReference<String> detail = new AtomicReference<>("");
            inst.runOnMainSync(() -> detail.set(String.valueOf(((TextView) fieldOrNull(page, "modeStatusDetail")).getText())));
            if (AppPreferences.getControllerState(context) == AppPreferences.ControllerState.STOPPED) {
                check(!detail.get().equals(ServiceStatus.CARD_DETAIL), "Nothing connected: no 'Tap Start service' line");
            }
        } finally {
            if (main != null && !main.isFinishing()) inst.runOnMainSync(main::finish);
            inst.waitForIdleSync();
            AppPreferences.setPrivilegeMode(context, before);
        }
    }

    private static String texts(View view) {
        StringBuilder out = new StringBuilder();
        collect(view, out);
        return out.toString();
    }

    private static void collect(View view, StringBuilder out) {
        if (view instanceof TextView text && text.getVisibility() == View.VISIBLE) out.append(text.getText()).append(" | ");
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), out);
    }

    private void settle() {
        inst.waitForIdleSync();
        SystemClock.sleep(600);
        inst.waitForIdleSync();
    }

    private static Object field(Object target, String name) throws Exception {
        Field f = MainActivity.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }

    private static Object fieldOrNull(Object target, String name) {
        try { return field(target, name); } catch (Exception e) { return null; }
    }

    private static void setField(Object target, String name, long value) throws Exception {
        Field f = MainActivity.class.getDeclaredField(name);
        f.setAccessible(true);
        f.setLong(target, value);
    }
}
