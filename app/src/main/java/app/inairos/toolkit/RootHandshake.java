package app.inairos.toolkit;

import android.os.Handler;
import android.os.IBinder;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Validate one libsu connection off main. A wedged Binder transaction cannot accumulate queued workers. */
final class RootHandshake {
    enum Result { READY, VERSION, FAILED }
    private final AtomicBoolean busy = new AtomicBoolean();

    boolean start(Handler main, IBinder binder, IPrivilegedService candidate, IGestureEventCallback callback,
                  BooleanSupplier current, Consumer<Result> done) {
        if (!busy.compareAndSet(false, true)) return false;
        Thread worker = new Thread(() -> {
            Result result;
            try {
                result = verify(binder, candidate, callback, current);
            } catch (Exception unavailable) {
                result = Result.FAILED;
            } finally {
                busy.set(false);
            }
            Result answer = result;
            main.post(() -> { if (current.getAsBoolean()) done.accept(answer); });
        }, "ToolkitRootCheck");
        worker.setDaemon(true);
        worker.start();
        return true;
    }

    private static Result verify(IBinder binder, IPrivilegedService helper, IGestureEventCallback callback,
                                 BooleanSupplier current) throws android.os.RemoteException {
        if (helper == null || !current.getAsBoolean() || !binder.pingBinder()
                || !current.getAsBoolean() || helper.getRemoteUid() != 0) return Result.FAILED;
        if (!current.getAsBoolean() || helper.getHelperVersion() != BuildConfig.VERSION_CODE) return Result.VERSION;
        if (!current.getAsBoolean() || !helper.configureGesturePrivilegeSource(null, false)
                || !current.getAsBoolean()) return Result.FAILED;
        helper.setGestureEventCallback(callback);
        return binder.isBinderAlive() ? Result.READY : Result.FAILED;
    }
}
