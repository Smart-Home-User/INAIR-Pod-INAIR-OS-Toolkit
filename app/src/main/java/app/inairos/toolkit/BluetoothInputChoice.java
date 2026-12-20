package app.inairos.toolkit;

import android.content.Context;
import android.os.Handler;
import java.util.concurrent.atomic.AtomicBoolean;

/** Reuses the paired-device menu. Its connection choice always applies to all Bluetooth Input devices. */
final class BluetoothInputChoice {
    static final String TITLE = "Bluetooth Input · All devices";
    private static final String ENDS = "Current input will stop";
    private static final String DROPS = "Bluetooth devices will disconnect";
    private static final String HOST = "Pod Bluetooth controllers pause";
    private static final String PAIR = "Pair each device again once";
    private static final String ROOT = "Root needed for first setup";
    private static final String HELPER = "Use Root or Shizuku with root";
    private static final String RETRY = "Check Bluetooth and try again";
    private static final String WAIT = "Wait for Bluetooth to restart";
    private static final String CHECKING = "Checking Classic…";
    private static final String ENABLING = "Restarting Bluetooth…";
    private static final String ENABLED = "Classic selected";
    private static final String FAILED = "Check Classic in Toolkit";
    private static final AtomicBoolean reading = new AtomicBoolean();

    enum Step {
        CHECK(-1, CHECKING, "Cancel"),
        LOW_ENERGY(2, ENDS, "Cancel", "Use Bluetooth LE"),
        CLASSIC(4, ENDS, HOST, PAIR, "Cancel", "Use Classic"),
        SETUP(4, DROPS, HOST, PAIR, "Cancel", "Restart Bluetooth for Classic"),
        ROOT_NEEDED(-1, ROOT, HELPER, "Back"),
        UNAVAILABLE(-1, RETRY, "Back"),
        BUSY(-1, WAIT, "Back"),
        APPLYING(-1, ENABLING),
        DONE(-1, ENABLED, PAIR, "Done"),
        UNCERTAIN(-1, FAILED, "Back");

        final int confirm;
        final String[] rows;
        Step(int confirm, String... rows) { this.confirm = confirm; this.rows = rows; }
        boolean back(int row) { return this != APPLYING && row == (confirm < 0 ? rows.length - 1 : confirm - 1); }
    }

    static boolean note(String label) {
        return switch (label) {
            case ENDS, DROPS, HOST, PAIR, ROOT, HELPER, RETRY, WAIT, CHECKING, ENABLING, ENABLED, FAILED -> true;
            default -> false;
        };
    }

    static Step forProfile(int flags) {
        if (flags == ClassicInputSettings.BLUETOOTH_UNKNOWN) return Step.UNAVAILABLE;
        if (flags >= 0 && (flags & ClassicMouseHost.PROFILE_ON) != 0) return Step.CLASSIC;
        return flags >= 0 && (flags & ClassicMouseHost.PROFILE_ROOT) != 0 ? Step.SETUP : Step.ROOT_NEEDED;
    }

    private final Context app;
    private final Handler main;
    private final Runnable changed;
    private final boolean previous;
    private boolean closed;
    private Step step;
    private final Runnable timeout = () -> {
        if (!closed && step == Step.CHECK) show(Step.UNAVAILABLE);
    };

    BluetoothInputChoice(Context context, Handler main, Runnable changed) {
        this.app = context.getApplicationContext();
        this.main = main;
        this.changed = changed;
        previous = ClassicInputSettings.on(app);
        step = previous ? Step.LOW_ENERGY : Step.CHECK;
    }

    Step step() { return step; }
    void close() { closed = true; main.removeCallbacks(timeout); }
    private void show(Step next) {
        if (closed) return;
        main.removeCallbacks(timeout);
        step = next;
        changed.run();
    }

    void start() {
        if (ClassicInputSettings.changing()) { show(Step.BUSY); return; }
        if (previous) { show(Step.LOW_ENERGY); return; }
        if (!reading.compareAndSet(false, true)) { show(Step.UNAVAILABLE); return; }
        show(Step.CHECK);
        main.postDelayed(timeout, 8_000);
        new Thread(() -> {
            int read;
            try { read = ClassicInputSettings.profile(app); }
            catch (RuntimeException unavailable) { read = ClassicInputSettings.BLUETOOTH_UNKNOWN; }
            finally { reading.set(false); }
            Step next = forProfile(read);
            main.post(() -> { if (!closed && step == Step.CHECK) show(next); });
        }, "ToolkitInputProfileRead").start();
    }

    /** Called only for the affirmative row from the displayed menu revision. */
    boolean confirm(int row) {
        if (closed || row < 0 || step.confirm != row) return false;
        if (ClassicInputSettings.changing() || previous != ClassicInputSettings.on(app)) {
            show(Step.UNAVAILABLE);
            return false;
        }
        if (step == Step.LOW_ENERGY || step == Step.CLASSIC) {
            ClassicInputSettings.select(app, step == Step.CLASSIC);
            return true;
        }
        if (step != Step.SETUP || !ClassicInputSettings.beginChange()) return false;
        show(Step.APPLYING);
        // A confirmed restart may temporarily empty the picker. Complete it once, even if the page goes away.
        new Thread(() -> {
            int result;
            try { result = PrivilegeBridge.get(app).classicInputProfile(ClassicMouseHost.TURN_ON); }
            catch (RuntimeException unavailable) { result = ClassicMouseHost.FAIL_UNAVAILABLE; }
            boolean ready = result >= 0 && (result & ClassicMouseHost.PROFILE_ON) != 0;
            main.post(() -> {
                ClassicInputSettings.endChange();
                if (ready) ClassicInputSettings.select(app, true);
                show(ready ? Step.DONE : Step.UNCERTAIN);
            });
        }, "ToolkitInputClassicSetup").start();
        return false;
    }
}
