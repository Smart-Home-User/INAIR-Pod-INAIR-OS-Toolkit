package app.inairos.toolkit;

import android.content.Context;
import android.os.Handler;
import android.os.SystemClock;
import android.view.WindowManager;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/** Opens a native popup surface without creating another app window. One instance per choice. */
final class WindowCapacityPrompt {
    private final AtomicBoolean finished = new AtomicBoolean();
    private final AtomicInteger selection = new AtomicInteger(-1);
    private final CountDownLatch done = new CountDownLatch(1);
    private final Handler main;
    private NativePopupHost host;

    WindowCapacityPrompt(Handler main) { this.main = main; }

    int ask(Context context, DisplayModePanel renderer, String incoming, List<WindowCapacity.Slot> choices,
            BooleanSupplier valid) throws InterruptedException {
        String[] labels = new String[choices.size()], packages = new String[choices.size()];
        for (int i = 0; i < choices.size(); i++) {
            packages[i] = choices.get(i).pkg();
            labels[i] = packages[i].isEmpty() ? "App window" : label(context, packages[i]);
            if (!WindowCapacity.selectable(choices.get(i))) {
                labels[i] += " · unavailable";
                packages[i] = "";
            }
        }
        String incomingLabel = label(context, incoming);
        main.post(() -> open(context, renderer, incomingLabel, incoming, labels, packages));
        long end = SystemClock.elapsedRealtime() + 60_000;
        try {
            while (!done.await(250, TimeUnit.MILLISECONDS)) {
                if (SystemClock.elapsedRealtime() >= end || !valid.getAsBoolean()) return WindowCapacity.UNAVAILABLE;
            }
            return selection.get();
        } finally {
            finished.set(true);
            main.post(this::dismiss);
        }
    }

    private void open(Context context, DisplayModePanel renderer, String incomingLabel, String incomingPackage,
            String[] labels, String[] packages) {
        if (finished.get()) return;
        IntConsumer answer = index -> {
            if (finished.compareAndSet(false, true)) {
                selection.set(index);
                dismiss();
                done.countDown();
            }
        };
        try {
            int display = LiveDisplayFocus.read();
            if (renderer == null || display < 0) { answer.accept(WindowCapacity.UNAVAILABLE); return; }
            Context wc = PodWindowHost.windowContextForDisplay(context, display, WindowManager.LayoutParams.TYPE_SYSTEM_DIALOG);
            host = new NativePopupHost(context, () -> !finished.get());
            WindowCapacityPicker picker = new WindowCapacityPicker(wc, renderer, incomingLabel, incomingPackage, labels, packages,
                    answer, () -> { if (host != null && host.surface() != null) host.surface().requestFrame(); });
            host.open(display, picker, true, () -> answer.accept(WindowCapacity.UNAVAILABLE), opened -> {
                if (!opened) answer.accept(WindowCapacity.UNAVAILABLE);
            });
        } catch (RuntimeException unavailable) {
            answer.accept(WindowCapacity.UNAVAILABLE);
        }
    }
    private void dismiss() {
        NativePopupHost old = host;
        host = null;
        if (old != null) old.destroy();
    }
    private static String label(Context c, String pkg) {
        try { return c.getPackageManager().getApplicationLabel(c.getPackageManager().getApplicationInfo(pkg, 0)).toString(); }
        catch (android.content.pm.PackageManager.NameNotFoundException ignored) { return pkg; }
    }
}
