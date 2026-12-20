package app.inairos.toolkit;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * One learned IR button as an action target ("ir:3|power"): for button shortcuts, screen-edge holds, drawn gestures and
 * automation steps. Sends through the USB-C blaster or the paired hub, waiting briefly for either to be ready.
 */
final class IrSend {
    private IrSend() {}

    private static final String TAG = "ToolkitIrSend";
    static final char SEP = '|';
    /** USB is ready almost at once; the hub may need a Bluetooth connection (and one retry). */
    static final long USB_WAIT_MS = 3_000L, HUB_WAIT_MS = 15_000L;
    private static final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ToolkitIrSend");
        t.setDaemon(true);
        return t;
    });

    static String target(String id, String key) { return id + SEP + key; }

    static String id(String target) {
        int i = target == null ? -1 : target.indexOf(SEP);
        return i <= 0 ? "" : target.substring(0, i);
    }

    static String key(String target) {
        int i = target == null ? -1 : target.indexOf(SEP);
        return i < 0 ? "" : target.substring(i + 1);
    }

    /** Well formed (not whether the remote or its code still exists). */
    static boolean valid(String target) {
        return target != null && target.length() <= 64 && IrRemotes.isId(id(target))
                && key(target).matches("[a-z0-9_.]{1,40}");
    }

    /** "TV · Power", or a plain note when the remote is gone. */
    static String title(Context c, String target) {
        if (!valid(target)) return "";
        IrRemotes.Remote r = IrRemotes.find(c, id(target));
        return r == null ? "A deleted IR remote" : r.name + " · " + IrRemotes.label(r, key(target));
    }

    /** Sends it on a worker; {@code done} gets null when sent, else the reason (main thread). */
    static void send(Context context, String target, Consumer<String> done) {
        send(context, target, () -> true, done);
    }

    static void send(Context context, String target, BooleanSupplier valid, Consumer<String> done) {
        Context c = context.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        long queued = android.os.SystemClock.elapsedRealtime();
        worker.execute(() -> {
            String problem;
            try {
                problem = RemoteTap.fresh(queued, android.os.SystemClock.elapsedRealtime())
                        ? sendNow(c, target, valid) : "IR request expired";
            } catch (RuntimeException unavailable) {
                problem = "IR output unavailable";
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                problem = "Stopped";
            }
            Log.i(TAG, "IR button " + (problem == null ? "sent" : "not sent: " + problem));
            String result = problem;
            if (done != null) main.post(() -> done.accept(result));
        });
    }

    /** Blocking: null when sent, else the reason. */
    static String sendNow(Context c, String target, BooleanSupplier valid) throws InterruptedException {
        if (!valid(target)) return "No IR button chosen";
        IrRemotes.Remote r = IrRemotes.find(c, id(target));
        if (r == null) return "That IR remote was deleted";
        if (r.code(key(target)) == null)
            return IrRemotes.label(r, key(target)) + " isn't learned yet";
        IrBlaster blaster = IrBlaster.get(c);
        String problem = waitReady(blaster, r.via, valid);
        if (problem != null) return problem;
        if (!valid.getAsBoolean()) return "Stopped";
        int[] code = IrRemotes.sendable(c, r, key(target));
        if (code == null) return IrRemotes.label(r, key(target)) + " isn't learned yet";
        return transmit(blaster, new IrCapture(code, r.carriers.getOrDefault(key(target), 0)), r.via, valid);
    }

    /** Run on a worker only. A timeout is an unknown outcome and must never trigger another send. */
    static String transmit(IrBlaster blaster, IrCapture code, int via, BooleanSupplier valid) throws InterruptedException {
        java.util.concurrent.CompletableFuture<String> result = new java.util.concurrent.CompletableFuture<>();
        try {
            blaster.dispatch(code, via, () -> !result.isDone() && valid.getAsBoolean(), result::complete);
            return result.get(10, java.util.concurrent.TimeUnit.SECONDS);
        } catch (java.util.concurrent.TimeoutException | java.util.concurrent.ExecutionException unavailable) {
            return "IR delivery unconfirmed";
        } finally {
            result.cancel(false);
        }
    }

    /** Waits briefly for the remote's route to be ready; null when it is, else what it needs. */
    static String waitReady(IrBlaster blaster, int via, BooleanSupplier valid) throws InterruptedException {
        if (!valid.getAsBoolean()) return "Stopped";
        if (blaster.ready(via)) return null;
        blaster.connect(via);
        boolean hub = via == IrBlaster.VIA_HUB || via == IrBlaster.VIA_AUTO && !blaster.usbPresent() && blaster.hubPaired();
        long wait = hub ? HUB_WAIT_MS : USB_WAIT_MS;
        for (long t = 0; t < wait && !blaster.ready(via) && valid.getAsBoolean(); t += 100L) Thread.sleep(100L);
        if (blaster.ready(via)) return null;
        String status = blaster.status(via);
        return status.isEmpty() ? "The IR blaster isn't ready" : status;
    }

    /** Pick a remote, then one of its learned buttons. {@code chosen} gets the target. */
    static void pick(Activity activity, String title, String current, Consumer<String> chosen) {
        List<IrRemotes.Remote> remotes = new ArrayList<>();
        for (IrRemotes.Remote r : IrRemotes.all(activity)) if (r.learned() > 0) remotes.add(r);
        if (remotes.isEmpty()) {
            ToolkitDialog.builder(activity).setTitle(title)
                    .setMessage("No learned IR buttons yet. In Remote Controls → Remotes → Paired devices, add an IR remote. "
                    + "On the Pod, open Remotes → Paired devices → IR, choose the remote and tap Learn.")
                    .setPositiveButton("OK", null).show();
            return;
        }
        String[] names = new String[remotes.size()];
        int checked = -1;
        for (int i = 0; i < remotes.size(); i++) {
            names[i] = remotes.get(i).name;
            if (remotes.get(i).id.equals(id(current))) checked = i;
        }
        ToolkitDialog.builder(activity).setTitle(title)
                .setSingleChoiceItems(names, checked, (d, which) -> {
                    d.dismiss();
                    pickButton(activity, remotes.get(which), current, chosen);
                })
                .setNegativeButton("Cancel", null).show();
    }

    static void pickButton(Activity activity, IrRemotes.Remote r, String current, Consumer<String> chosen) {
        List<String> shown = new ArrayList<>(r.codes.keySet());
        String[] labels = new String[shown.size()];
        int checked = -1;
        for (int i = 0; i < shown.size(); i++) {
            labels[i] = IrRemotes.label(r, shown.get(i));
            if (target(r.id, shown.get(i)).equals(current)) checked = i;
        }
        ToolkitDialog.builder(activity).setTitle(r.name)
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    d.dismiss();
                    chosen.accept(target(r.id, shown.get(which)));
                })
                .setNegativeButton("Cancel", null).show();
    }
}
