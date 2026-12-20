package app.inairos.toolkit;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;

/** Bounded, OS-scheduled retry for initial startup; never grants privilege itself. */
public final class BootRecoveryJob extends JobService {
    private static final int ID = 12201;
    private static final int MAX_ATTEMPTS = 6;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable pending;

    static boolean eligible(boolean requested, boolean bootOnly, boolean bootEnabled) {
        return requested && (!bootOnly || bootEnabled);
    }
    static long delayMs(int attempt) {
        return Math.min(300000L, 15000L << Math.min(5, Math.max(0, attempt)));
    }
    static void schedule(Context context, int attempt, boolean bootOnly) {
        if (!eligible(AppPreferences.isControllerRequested(context), bootOnly,
                AppPreferences.isStartOnBootEnabled(context))) return;
        if (attempt >= MAX_ATTEMPTS) {
            BootDiagnostics.record(context, "boot_retry_exhausted", "Open Toolkit to retry startup");
            return;
        }
        PersistableBundle extras = new PersistableBundle();
        extras.putInt("attempt", attempt);
        extras.putBoolean("bootOnly", bootOnly);
        extras.putInt("boot", BootRecoveryCoordinator.boot(context));
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler == null) return;
        try {
            int result = scheduler.schedule(new JobInfo.Builder(ID,
                    new ComponentName(context, BootRecoveryJob.class))
                    .setMinimumLatency(delayMs(attempt)).setPersisted(true).setExtras(extras).build());
            BootDiagnostics.record(context, "boot_retry_scheduled",
                    "attempt=" + attempt + " accepted=" + (result == JobScheduler.RESULT_SUCCESS));
        } catch (RuntimeException failure) {
            BootDiagnostics.record(context, "boot_retry_schedule_failed", failure.toString());
        }
    }
    static void cancel(Context context) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler != null) scheduler.cancel(ID);
    }
    @Override public boolean onStartJob(JobParameters params) {
        pending = () -> {
            pending = null;
            boolean bootOnly = params.getExtras().getBoolean("bootOnly", true);
            int scheduledBoot = params.getExtras().getInt("boot", -1);
            if (scheduledBoot >= 0 && scheduledBoot != BootRecoveryCoordinator.boot(this)) {
                // An old persisted retry must not overwrite the new boot's retry budget.
                BootRecoveryCoordinator.onProcessAvailable(this, false);
                jobFinished(params, false);
                return;
            }
            if (bootOnly && BootRecoveryCoordinator.onProcessAvailable(this, false)) {
                jobFinished(params, false);
                return;
            }
            if (!eligible(AppPreferences.isControllerRequested(this), bootOnly,
                    AppPreferences.isStartOnBootEnabled(this)) || ControlOverlayService.isRunning()) {
                jobFinished(params, false);
                return;
            }
            try {
                ControlOverlayService.recoverController(this);
                BootDiagnostics.record(this, "boot_retry_requested", "Waiting for service startup confirmation");
            } catch (RuntimeException failure) {
                BootDiagnostics.record(this, "boot_retry_rejected", failure.toString());
            }
            jobFinished(params, false);
            schedule(this, params.getExtras().getInt("attempt") + 1, bootOnly);
        };
        handler.post(pending);
        return true;
    }
    @Override public boolean onStopJob(JobParameters params) {
        if (pending != null) handler.removeCallbacks(pending);
        pending = null;
        return eligible(AppPreferences.isControllerRequested(this),
                params.getExtras().getBoolean("bootOnly", true),
                AppPreferences.isStartOnBootEnabled(this));
    }
}
