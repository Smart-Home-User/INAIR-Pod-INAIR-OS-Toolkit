package app.inairos.toolkit;

import android.content.ComponentName;
import android.content.Context;
import android.os.Bundle;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;

/**
 * Helper side of build 670's "Launch app, activity or shortcut". Apps and activities open with
 * am start on INAIR's launcher display, as the shell or root helper. App shortcuts always start
 * as the app that published them, and INAIR re-launches every new window with fresh options, so
 * a shortcut only opens when that app may start from the background on its own (it is on
 * screen, has "Display over other apps", or holds the exemption). Otherwise the user is asked
 * first; on Allow the exemption is turned on just around this one launch and reset before this
 * call returns. A shortcut is started at most once per request: a launch that may have worked
 * is never repeated, since a shortcut can also do something that isn't visible.
 *
 * Ownership: before turning an exemption on, the app is asked to record it (Journal, committed
 * to its own storage) and nothing is granted without that record. The record is cleared only
 * after the reset is confirmed. Every grant and reset runs under one lock, so a reset of an
 * earlier leftover can't interleave with a launch's grant. The exemption is read before the
 * record is written, so one that someone else turned on is never recorded as Toolkit's, and a
 * helper shutting down waits (bounded) for a launch to finish its reset.
 */
final class LaunchTargetRunner {
    private static final String TAG = "INAIRLaunchTarget";
    private static final long VISIBLE_WAIT_MS = 4_000L;
    private static final long VISIBLE_POLL_MS = 200L;
    private static final long SETTLE_AFTER_VISIBLE_MS = 800L;

    /** Blocks until the user answers: ONCE, ALWAYS, DENY, "no_answer" or "unavailable". */
    interface Prompt { String ask(String packageName); }

    /** The app's durable ownership record; false means it couldn't be written (or cleared). */
    interface Journal { boolean record(String packageName, boolean owned); }

    /** Held from the ownership record through the reset; also around each leftover reset. */
    private static final ReentrantLock EXEMPTION_LOCK = new ReentrantLock();

    /**
     * Waits up to timeoutMs for a launch holding an exemption to finish its reset. A helper that
     * is shutting down calls this before exiting; true when no launch holds one.
     */
    static boolean awaitIdle(long timeoutMs) {
        try {
            if (!EXEMPTION_LOCK.tryLock(timeoutMs, TimeUnit.MILLISECONDS)) return false;
            EXEMPTION_LOCK.unlock();
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    static String run(Context context, LaunchTarget target, boolean alwaysAllowed,
            BooleanSupplier current, Prompt prompt, Journal journal) {
        if (context == null || target == null) return "unavailable";
        return switch (target.kind) {
            case APP -> InairAssistantLauncher.launchApp(context, target.packageName);
            case ACTIVITY -> InairAssistantLauncher.launchActivity(context, target.packageName,
                    target.name);
            case SHORTCUT -> shortcut(context, target, alwaysAllowed, current, prompt, journal);
        };
    }

    /**
     * Resets exemptions an earlier helper may have left on and clears each confirmed record;
     * returns the packages that are still not confirmed reset.
     */
    static String[] resetLeftovers(Context context, String[] packages, Journal journal) {
        java.util.List<String> failed = new java.util.ArrayList<>();
        for (String pkg : packages) {
            if (!LaunchTarget.validPackage(pkg)) continue;
            EXEMPTION_LOCK.lock();
            try {
                String state = BackgroundStartExemption.apply(context, pkg, false);
                Log.i(TAG, "Leftover background-start exemption reset: " + state);
                boolean reset = "default".equals(state) || "missing".equals(state);
                if (!reset || !journal.record(pkg, false)) failed.add(pkg);
            } finally {
                EXEMPTION_LOCK.unlock();
            }
        }
        return failed.toArray(new String[0]);
    }

    /** An unattended shortcut uses the publisher's existing access and is submitted at most once. */
    static String automationShortcut(Context context, LaunchTarget target, BooleanSupplier current) {
        if (target == null || target.kind != LaunchTarget.Kind.SHORTCUT || !current.getAsBoolean()) return "cancelled";
        return shortcut(context, target, false, current, null, null);
    }

    private static String shortcut(Context context, LaunchTarget target, boolean alwaysAllowed,
            BooleanSupplier current, Prompt prompt, Journal journal) {
        String pkg = target.packageName;
        try {
            context.getPackageManager().getApplicationInfo(pkg, 0);
        } catch (Exception missing) {
            return "app_unavailable";
        }
        int display;
        try {
            display = InairAssistantLauncher.launcherDisplay(context);
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            return "unavailable";
        }
        if (display <= 2) return "display_unavailable";
        Boolean exists = exists(context, pkg, target.name);
        if (exists == null) return "unavailable";
        if (!exists) return "shortcut_unavailable";
        if (!current.getAsBoolean()) return "cancelled";
        Tasks before = Tasks.read(pkg);
        Boolean own = BackgroundStartExemption.canStartOnItsOwn(context, pkg);
        if ((before != null && before.packageVisible) || Boolean.TRUE.equals(own)) {
            if (!current.getAsBoolean()) return "cancelled";
            String started = startOnce(context, pkg, target.name, display);
            if ("accepted".equals(started) && !opened(pkg, before, current))
                Log.i(TAG, "Shortcut accepted; no new window seen (not repeated)");
            return started;
        }
        if (prompt == null) return "permission_needed";
        return withPermission(context, target, display, alwaysAllowed, current, prompt, journal);
    }

    private static String withPermission(Context context, LaunchTarget target, int display,
            boolean alwaysAllowed, BooleanSupplier current, Prompt prompt, Journal journal) {
        String pkg = target.packageName;
        String answer = alwaysAllowed ? BackgroundStartPrompt.ALWAYS : prompt.ask(pkg);
        switch (answer) {
            case BackgroundStartPrompt.ONCE, BackgroundStartPrompt.ALWAYS -> { }
            case BackgroundStartPrompt.DENY -> { return "denied"; }
            case "no_answer" -> { return "no_answer"; }
            case "cancelled" -> { return "cancelled"; }
            default -> { return "permission_needed"; }
        }
        String outcome;
        EXEMPTION_LOCK.lock();
        try {
            if (!current.getAsBoolean()) return "cancelled";
            Tasks before = Tasks.read(pkg);
            // Read first: an exemption someone else turned on (say, while the prompt was open)
            // is used as it is and never recorded as Toolkit's, so recovery can't undo it.
            Boolean exempt = BackgroundStartExemption.isExempt(context, pkg);
            if (exempt == null) return "exemption_failed";
            outcome = exempt ? startAndWatch(context, pkg, target.name, display, before, current)
                    : grantAndStart(context, pkg, target.name, display, before, current, journal);
        } finally {
            EXEMPTION_LOCK.unlock();
        }
        if ("accepted".equals(outcome) && BackgroundStartPrompt.ALWAYS.equals(answer) && !alwaysAllowed)
            return "accepted_always";
        return outcome;
    }

    /** Starts once and waits to see a window; holds a moment so a trampoline can hand over. */
    private static String startAndWatch(Context context, String pkg, String id, int display,
            Tasks before, BooleanSupplier current) {
        String started = current.getAsBoolean() ? startOnce(context, pkg, id, display) : "cancelled";
        if (!"accepted".equals(started)) return started;
        String outcome = opened(pkg, before, current) ? "accepted" : "not_shown";
        // Let a trampoline activity hand over before the exemption goes away.
        if ("accepted".equals(outcome)) SystemClock.sleep(SETTLE_AFTER_VISIBLE_MS);
        return outcome;
    }

    /** Called with EXEMPTION_LOCK held: record, turn on, start once, reset, clear the record. */
    private static String grantAndStart(Context context, String pkg, String id, int display,
            Tasks before, BooleanSupplier current, Journal journal) {
        if (!journal.record(pkg, true)) {
            Log.w(TAG, "Exemption not recorded by the app; not granted");
            return "exemption_failed";
        }
        String outcome = "exemption_failed";
        boolean mayOwn = false;
        try {
            String grant = BackgroundStartExemption.apply(context, pkg, true);
            mayOwn = "allow".equals(grant) || "uncertain".equals(grant);
            Log.i(TAG, "Background-start exemption for one launch: " + grant);
            if ("allow".equals(grant) || "already".equals(grant))
                outcome = startAndWatch(context, pkg, id, display, before, current);
        } finally {
            // "already", "failed", "missing": Toolkit didn't turn it on, so there is nothing
            // of Toolkit's to reset and the record is dropped. Otherwise it stays until the
            // reset is confirmed.
            boolean resetConfirmed = true;
            if (mayOwn) {
                String reset = BackgroundStartExemption.apply(context, pkg, false);
                Log.i(TAG, "Background-start exemption reset: " + reset);
                resetConfirmed = "default".equals(reset) || "missing".equals(reset);
            }
            if (!resetConfirmed) outcome = "reset_failed";
            else if (!journal.record(pkg, false))
                Log.w(TAG, "Exemption reset; app record not cleared (reset again later, harmless)");
        }
        return outcome;
    }

    /** Shell helper: in-process. Root helper: a uid-2000 child (Android rejects uid 0). */
    private static Boolean exists(Context context, String pkg, String id) {
        List<ShortcutAccess.Item> items;
        try {
            items = Process.myUid() == ShortcutAccess.SHELL_UID ? ShortcutAccess.list(pkg)
                    : Process.myUid() == 0 ? ShortcutAccess.listAsShellChild(context, pkg) : null;
        } catch (ReflectiveOperationException | RuntimeException failure) {
            Log.w(TAG, "Shortcut list unavailable: " + failure.getClass().getSimpleName());
            return null;
        }
        if (items == null) return null;
        for (ShortcutAccess.Item item : items)
            if (item.packageName().equals(pkg) && item.id().equals(id)) return true;
        return false;
    }

    private static String startOnce(Context context, String pkg, String id, int display) {
        try {
            if (Process.myUid() == ShortcutAccess.SHELL_UID) {
                Bundle options = android.app.ActivityOptions.makeBasic()
                        .setLaunchDisplayId(display).toBundle();
                return ShortcutAccess.start(pkg, id, options) ? "accepted" : "rejected";
            }
            if (Process.myUid() == 0) {
                Boolean started = ShortcutAccess.startAsShellChild(context, pkg, id, display);
                return started == null ? "unknown" : started ? "accepted" : "rejected";
            }
            return "unavailable";
        } catch (SecurityException denied) {
            Log.w(TAG, "Shortcut start refused: " + denied.getMessage());
            return "rejected";
        } catch (ReflectiveOperationException | RuntimeException failure) {
            Log.w(TAG, "Shortcut start failed: " + failure.getClass().getSimpleName());
            return "unknown"; // It may have started; never retried automatically.
        }
    }

    /** A new visible window appeared, or the app's own window is visible, within the wait. */
    private static boolean opened(String pkg, Tasks before, BooleanSupplier current) {
        long deadline = SystemClock.uptimeMillis() + VISIBLE_WAIT_MS;
        while (SystemClock.uptimeMillis() < deadline && current.getAsBoolean()) {
            SystemClock.sleep(VISIBLE_POLL_MS);
            Tasks now = Tasks.read(pkg);
            if (now == null) continue;
            if (now.packageVisible) return true;
            if (before != null) for (int id : now.visible) if (!before.visible.contains(id)) return true;
        }
        return false;
    }

    /** Visible root tasks on INAIR's app displays, and whether one of them belongs to the app. */
    private record Tasks(Set<Integer> visible, boolean packageVisible) {
        static Tasks read(String pkg) {
            try {
                Object service = Class.forName("android.app.ActivityTaskManager")
                        .getMethod("getService").invoke(null);
                Method all = service.getClass().getMethod("getAllRootTaskInfos");
                all.setAccessible(true);
                if (!(all.invoke(service) instanceof List<?> tasks)) return null;
                Set<Integer> visible = new HashSet<>();
                boolean mine = false;
                for (Object task : tasks) {
                    if (!Boolean.TRUE.equals(task.getClass().getField("visible").get(task))) continue;
                    int display = ((Number) task.getClass().getField("displayId").get(task)).intValue();
                    if (display <= 2) continue;
                    visible.add(((Number) task.getClass().getField("taskId").get(task)).intValue());
                    for (String field : new String[]{"topActivity", "baseActivity"}) {
                        Object component = task.getClass().getField(field).get(task);
                        if (component instanceof ComponentName name && pkg.equals(name.getPackageName()))
                            mine = true;
                    }
                }
                return new Tasks(visible, mine);
            } catch (ReflectiveOperationException | RuntimeException unavailable) {
                return null;
            }
        }
    }

    private LaunchTargetRunner() {}
}
