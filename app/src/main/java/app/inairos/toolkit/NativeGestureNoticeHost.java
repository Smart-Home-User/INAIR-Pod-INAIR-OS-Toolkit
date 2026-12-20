package app.inairos.toolkit;

import android.app.KeyguardManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Brief, noninteractive banner on INAIR's separate notification surface. Never uses
 * the modal host, sends native commands, changes tracking or resizes the vendor panel.
 * NOT_TOUCHABLE does not promise pass-through through the vendor's own raycast area.
 */
final class NativeGestureNoticeHost {
    enum CloseReason {
        ADMISSION_REFUSED, LISTENER_UNAVAILABLE, DESTROYED, CANCELLED, REPLACED,
        AUTHORITY_LOST, VISIBLE_TIMEOUT, HEALTH_TIMEOUT, ACQUISITION_TIMEOUT,
        METADATA_UNAVAILABLE_OR_UNSTABLE, METADATA_STALE, HOST_OR_OWNERSHIP_CHANGED,
        READER_UNAVAILABLE, API_UNSUPPORTED, INVALID_ARTWORK, NOTICE_DISPLAY_MISSING,
        WINDOW_MANAGER_UNAVAILABLE, ATTACH_GUARD_CHANGED, ATTACH_REFUSED
    }
    // Fixed categories and elapsed times only; no window titles, identifiers, or raw metadata.
    record Closure(CloseReason reason, boolean attached, long requestMs, long attachedMs, int retentionFlags,
            CompactGestureNoticePolicy.WaitReason lastObservation, CompactGestureNoticePolicy.WaitReason acquisitionBudget) { }
    private static final String VENDOR = "com.duoping.launcher";
    private static final String NOTICE = "vitual_display_notification";
    private static final String MODAL = "vitual_display_system_window";
    private static final String TAG = "INAIRGestureNotice";
    // Remove all titles before they reach this process; retain only numeric window metadata.
    private static final String INVENTORY_COMMAND = "( /system/bin/dumpsys -t 1 window windows 2>/dev/null; "
            + "printf '\\nToolkitInventoryEnd:%s\\n' \"$?\" ) | /system/bin/toybox sed -n -E "
            // Each substitution must see the original line: display and session can share it.
            + "-e h -e 's/^[[:space:]]*Window #[0-9]+ Window\\{.*\\}:[[:space:]]*$/Window:/p' -e g "
            + "-e 's/^[[:space:]]*mDisplayId=([0-9]+)([[:space:]].*)?$/display:\\1/p' -e g "
            + "-e 's/^[[:space:]]*mOwnerUid=([0-9]+)([[:space:]].*)?$/owner:\\1/p' -e g "
            + "-e 's/^[[:space:]]*mSession=Session\\{[a-fA-F0-9]+ ([0-9]+):([0-9]+)\\}.*$/session:\\1:\\2/p' -e g "
            + "-e 's/^[[:space:]]*mDisplayId=[0-9]+[[:space:]]+(rootTaskId=-?[0-9]+[[:space:]]+)?mSession=Session\\{[a-fA-F0-9]+ ([0-9]+):([0-9]+)\\}.*$/session:\\2:\\3/p' -e g "
            + "-e 's/^ToolkitInventoryEnd:([0-9]+)$/end:\\1/p' -e g "
            + "-e '/DUMP TIMEOUT|DUMP FAILED|Permission Denial/s/.*/invalid:/p' -e g "
            + "-e '/mSession=Session\\{.*mSession=Session\\{|mDisplayId=.*mDisplayId=|mOwnerUid=.*mOwnerUid=/s/.*/invalid:/p'";
    private final Context context;
    private final Handler main;
    private final DisplayManager displays;
    private final ExecutorService reader = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "ToolkitNoticeMetadata"); thread.setDaemon(true); return thread;
    });
    private volatile int generation;
    private volatile boolean destroyed;
    private volatile java.lang.Process process;
    private boolean reading, listening, shown, cleanupBlocked, removalRetried, removalRetryScheduled;
    private long createdAt, duration, visibleUntil, nextReadAt, healthyAt, attachedAt;
    private Closure lastClosure;
    /** Which part of the last failed reading failed (main thread; logged with the closure, then cleared). */
    private String closeDetail = "";
    /** The last notice closed before it was shown while its latest reading (fresh) said the display was busy. */
    private boolean closedBusy;
    private int retentionFlags;
    private CompactGestureNoticePolicy.WaitReason waitReason = CompactGestureNoticePolicy.WaitReason.NOT_SAMPLED;
    private CompactGestureNoticePolicy.WaitReason attachedBudget = CompactGestureNoticePolicy.WaitReason.NOT_SAMPLED;
    private long waitSampledAt = -1L;
    private int waitEpoch = -1;
    private final CompactGestureNoticePolicy.BusyProof busyProof = new CompactGestureNoticePolicy.BusyProof();
    private int displayEpoch;
    private byte[] png;
    private BooleanSupplier permitted;
    private Consumer<Boolean> finished;
    private Runnable onAttached;
    private CompactGestureNoticePolicy.Snapshot original;
    private WindowManager windows;
    private View view;
    private Bitmap artwork;
    private final Runnable tick = this::check;
    private final Runnable retryRemoval = () -> { removalRetryScheduled = false; removalRetried = true; detachOwnView(); };

    NativeGestureNoticeHost(Context context, Handler main) {
        this.context = context; this.main = main;
        displays = context.getSystemService(DisplayManager.class);
    }
    private void requireMain() {
        if (Looper.myLooper() != main.getLooper()) throw new IllegalStateException("Notice owner thread");
    }

    void show(byte[] image, long requestedAt, long configuredDuration, BooleanSupplier authority,
            Consumer<Boolean> completion) {
        show(image, requestedAt, configuredDuration, false, authority, completion);
    }

    void show(byte[] image, long requestedAt, long configuredDuration, boolean held, BooleanSupplier authority,
            Consumer<Boolean> completion) {
        show(image, requestedAt, configuredDuration, held, false, authority, completion);
    }

    void show(byte[] image, long requestedAt, long configuredDuration, boolean held, boolean pickerGuide,
            BooleanSupplier authority, Consumer<Boolean> completion) {
        show(image, requestedAt, configuredDuration, held, pickerGuide, authority, null, completion);
    }

    /** {@code attachedNow}: runs on the main thread once the banner is attached (completion still runs on close). */
    void show(byte[] image, long requestedAt, long configuredDuration, boolean held, boolean pickerGuide,
            BooleanSupplier authority, Runnable attachedNow, Consumer<Boolean> completion) {
        requireMain(); cancel(CloseReason.REPLACED); lastClosure = null; closedBusy = false; retentionFlags = 0;
        onAttached = attachedNow;
        waitReason = CompactGestureNoticePolicy.WaitReason.NOT_SAMPLED;
        attachedBudget = CompactGestureNoticePolicy.WaitReason.NOT_SAMPLED;
        waitSampledAt = -1L; waitEpoch = -1;
        busyProof.clear();
        long now = SystemClock.uptimeMillis();
        long visibleDuration = visibleDuration(configuredDuration, held, pickerGuide);
        if (destroyed || cleanupBlocked || Build.VERSION.SDK_INT < 30 || displays == null
                || Process.myUid() != 0 && Process.myUid() != 2000 || image == null
                || image.length == 0 || image.length > CompactGestureNoticePolicy.MAX_PNG
                || !CompactGestureNoticePolicy.waiting(requestedAt, now, waitReason)
                || visibleDuration == 0L || authority == null
                || !authority.getAsBoolean()) {
            lastClosure = new Closure(CloseReason.ADMISSION_REFUSED, false, 0L, 0L, 0, waitReason, waitReason);
            completion.accept(false); return;
        }
        png = image.clone(); permitted = authority; finished = completion;
        createdAt = requestedAt; duration = visibleDuration; nextReadAt = now;
        try { displays.registerDisplayListener(listener, main); listening = true; }
        catch (RuntimeException unavailable) { finish(CloseReason.LISTENER_UNAVAILABLE); return; }
        check();
    }

    static long visibleDuration(long configured, boolean held, boolean pickerGuide) {
        if (pickerGuide && !held && configured == GestureNoticePolicy.PICKER_GUIDE_MS) return configured;
        return CompactGestureNoticePolicy.duration(configured, held);
    }

    private void check() {
        requireMain(); main.removeCallbacks(tick);
        if (finished == null) return;
        long now = SystemClock.uptimeMillis();
        if (destroyed) { finish(CloseReason.DESTROYED); return; }
        if (permitted == null || !permitted.getAsBoolean()) { finish(CloseReason.AUTHORITY_LOST); return; }
        if (shown && now >= visibleUntil) { finish(CloseReason.VISIBLE_TIMEOUT); return; }
        if (shown && now - healthyAt > 1000L) { finish(CloseReason.HEALTH_TIMEOUT); return; }
        if (!shown && !CompactGestureNoticePolicy.waiting(createdAt, now, currentWaitBudget(now))) {
            finish(CloseReason.ACQUISITION_TIMEOUT); return;
        }
        if (!reading && now >= nextReadAt) read();
        main.postDelayed(tick, 100L); // Only a pending/visible bounded lease; no idle polling.
    }

    private record Observation(CompactGestureNoticePolicy.Snapshot snapshot,
            CompactGestureNoticePolicy.Inventory inventory, long sampledAt) { }

    private void read() {
        final int expected = generation, epoch = displayEpoch;
        final boolean wasShown = shown;
        reading = true; nextReadAt = SystemClock.uptimeMillis() + 500L;
        try {
            reader.execute(() -> {
                Observation observed = null;
                // Which part of a failed reading failed, for the close log only (fixed words, no metadata).
                String detail = "";
                try {
                    if (!destroyed && expected == generation) {
                        long startedAt = SystemClock.uptimeMillis();
                        CompactGestureNoticePolicy.Snapshot before = snapshot();
                        String inventory = inventory(expected);
                        CompactGestureNoticePolicy.Snapshot after = snapshot();
                        if (before != null && before.equals(after)) observed = new Observation(after,
                                CompactGestureNoticePolicy.inventory(inventory, after.notice().id(),
                                        after.modal().id(), Process.myPid(), Process.myUid()), startedAt);
                        else detail = !awakeUnlocked() ? "SCREEN_OFF_OR_LOCKED"
                                : before == null ? "DISPLAYS_UNUSABLE" : "DISPLAYS_CHANGED_DURING_READ";
                    }
                } catch (Exception unavailable) { detail = "READ_FAILED"; /* Unknown metadata never grants attachment. */ }
                Observation result = observed;
                String failed = detail;
                main.post(() -> {
                    if (destroyed || expected != generation || finished == null) return;
                    reading = false;
                    long now = SystemClock.uptimeMillis();
                    if (!permitted.getAsBoolean()) { finish(CloseReason.AUTHORITY_LOST); return; }
                    if (wasShown) {
                        if (result == null) { closeDetail = failed; finish(CloseReason.METADATA_UNAVAILABLE_OR_UNSTABLE); return; }
                        if (!CompactGestureNoticePolicy.fresh(result.sampledAt(), now)) {
                            finish(CloseReason.METADATA_STALE); return;
                        }
                        if (!CompactGestureNoticePolicy.retained(original, result.snapshot(), result.inventory())) {
                            retentionFlags = CompactGestureNoticePolicy.retentionFailures(original, result.snapshot(), result.inventory());
                            finish(CloseReason.HOST_OR_OWNERSHIP_CHANGED); return;
                        }
                        healthyAt = result.sampledAt();
                    } else {
                        busyProof.observe(result == null ? null : result.snapshot(),
                                result == null ? null : result.inventory(), epoch, displayEpoch,
                                result == null ? -1L : result.sampledAt(), now);
                        waitReason = CompactGestureNoticePolicy.waitReason(result == null ? null : result.snapshot(),
                                result == null ? null : result.inventory(), epoch == displayEpoch,
                                result == null ? -1L : result.sampledAt(), now);
                        waitSampledAt = result == null ? -1L : result.sampledAt();
                        waitEpoch = epoch;
                        if (epoch == displayEpoch && result != null
                                && CompactGestureNoticePolicy.waiting(createdAt, now, currentWaitBudget(now))
                                && CompactGestureNoticePolicy.acquisition(result.snapshot(), result.inventory(), result.sampledAt(), now))
                            attach(result, expected, epoch);
                    }
                    check();
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException closed) {
            reading = false; finish(CloseReason.READER_UNAVAILABLE);
        }
    }

    private boolean awakeUnlocked() {
        PowerManager power = context.getSystemService(PowerManager.class);
        KeyguardManager lock = context.getSystemService(KeyguardManager.class);
        return power != null && lock != null && power.isInteractive() && !lock.isKeyguardLocked();
    }

    private CompactGestureNoticePolicy.Snapshot snapshot() throws Exception {
        PowerManager power = context.getSystemService(PowerManager.class);
        KeyguardManager lock = context.getSystemService(KeyguardManager.class);
        if (power == null || lock == null || !power.isInteractive() || lock.isKeyguardLocked()) return null;
        int vendorUid = context.getPackageManager().getApplicationInfo(VENDOR, 0).uid;
        CompactGestureNoticePolicy.Host notice = null, modal = null;
        CompactGestureNoticePolicy.Output output = null;
        for (Display display : displays.getDisplays()) {
            int type = NativeDisplayMetadata.type(display);
            Point size = new Point(); display.getRealSize(size);
            if ((type == 2 || type == 3) && display.getState() == Display.STATE_ON) {
                if (output != null) return null;
                Display.Mode mode = display.getMode();
                output = new CompactGestureNoticePolicy.Output(display.getDisplayId(),
                        NativeDisplayMetadata.uniqueId(display), type, size.x, size.y,
                        NativeDisplayMetadata.layerStack(display), mode.getPhysicalWidth(),
                        mode.getPhysicalHeight(), Math.round(mode.getRefreshRate() * 1000f));
            } else if (type == 5 && (NOTICE.equals(display.getName()) || MODAL.equals(display.getName()))) {
                if (!VENDOR.equals(NativeDisplayMetadata.ownerPackage(display))
                        || NativeDisplayMetadata.ownerUid(display) != vendorUid) return null;
                CompactGestureNoticePolicy.Host host = new CompactGestureNoticePolicy.Host(display.getDisplayId(),
                        NativeDisplayMetadata.uniqueId(display), size.x, size.y,
                        NativeDisplayMetadata.layerStack(display), display.getState());
                if (NOTICE.equals(display.getName())) { if (notice != null) return null; notice = host; }
                else { if (modal != null) return null; modal = host; }
            }
        }
        CompactGestureNoticePolicy.Snapshot result = new CompactGestureNoticePolicy.Snapshot(notice, modal, output, true, true);
        return CompactGestureNoticePolicy.usable(result) ? result : null;
    }

    private String inventory(int expected) throws Exception {
        java.lang.Process own = null;
        try {
            if (destroyed || expected != generation) return null;
            own = new ProcessBuilder("/system/bin/sh", "-c", INVENTORY_COMMAND).redirectErrorStream(true).start();
            process = own;
            try (InputStream input = own.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[2048]; long until = SystemClock.uptimeMillis() + 1200L;
                while (!destroyed && expected == generation && SystemClock.uptimeMillis() < until) {
                    int available;
                    while ((available = input.available()) > 0) {
                        int read = input.read(buffer, 0, Math.min(buffer.length, available));
                        if (read < 0) break;
                        if (out.size() + read >= CompactGestureNoticePolicy.MAX_INVENTORY) return null;
                        out.write(buffer, 0, read);
                        if (SystemClock.uptimeMillis() >= until) return null;
                    }
                    if (own.waitFor(25L, TimeUnit.MILLISECONDS) && input.available() == 0)
                        return own.exitValue() == 0 ? out.toString("UTF-8") : null;
                }
            }
            return null;
        } finally {
            if (own != null) own.destroyForcibly();
            if (process == own) process = null;
        }
    }

    private void attach(Observation prepared, int expected, int epoch) {
        requireMain();
        if (Build.VERSION.SDK_INT < 30) { finish(CloseReason.API_UNSUPPORTED); return; }
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options(); bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(png, 0, png.length, bounds);
            if (bounds.outWidth != 800 || bounds.outHeight != 110) { finish(CloseReason.INVALID_ARTWORK); return; }
            artwork = BitmapFactory.decodeByteArray(png, 0, png.length);
            if (artwork == null) { finish(CloseReason.INVALID_ARTWORK); return; }
            Display display = displays.getDisplay(prepared.snapshot().notice().id());
            if (display == null) { finish(CloseReason.NOTICE_DISPLAY_MISSING); return; }
            Context wc = context.createDisplayContext(display)
                    .createWindowContext(WindowManager.LayoutParams.TYPE_SYSTEM_DIALOG, null);
            windows = wc.getSystemService(WindowManager.class);
            if (windows == null) { finish(CloseReason.WINDOW_MANAGER_UNAVAILABLE); return; }
            view = new View(wc) {
                private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                private final Rect destination = new Rect();
                @Override protected void onDraw(Canvas canvas) {
                    super.onDraw(canvas);
                    Bitmap image = artwork;  // The current picture (replaceShown can change it)
                    if (image == null || image.isRecycled()
                            || CompactGestureNoticePolicy.factor(getWidth(), getHeight()) == 0) return;
                    destination.set(0, 0, getWidth(), getHeight());
                    canvas.drawBitmap(image, null, destination, paint);
                }
            };
            view.setFocusable(false); view.setClickable(false);
            view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_SYSTEM_DIALOG,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.TOP | Gravity.START;
            params.setTitle("Toolkit compact gesture notice");
            long now = SystemClock.uptimeMillis();
            CompactGestureNoticePolicy.WaitReason appliedBudget = currentWaitBudget(now);
            if (destroyed || expected != generation || epoch != displayEpoch || !permitted.getAsBoolean()
                    || !CompactGestureNoticePolicy.waiting(createdAt, now, appliedBudget)
                    || !CompactGestureNoticePolicy.acquisition(prepared.snapshot(), prepared.inventory(), prepared.sampledAt(), now)) {
                finish(CloseReason.ATTACH_GUARD_CHANGED); return;
            }
            original = prepared.snapshot();
            attachedBudget = appliedBudget;
            windows.addView(view, params); // Normal WM attachment, not an explicit vendor resize/show command.
            shown = true; png = null; healthyAt = prepared.sampledAt(); attachedAt = now;
            // Held visibility follows the caller's physical-release proof, not a timer.
            // Authority, host metadata, health, screen-off and teardown checks still apply.
            visibleUntil = duration == CompactGestureNoticePolicy.UNTIL_RELEASE ? Long.MAX_VALUE : now + duration;
            nextReadAt = now + 500L;
            Log.i(TAG, "Compact fallback attached; physical appearance unverified");
        } catch (RuntimeException refused) { finish(CloseReason.ATTACH_REFUSED); return; }
        Runnable attachedNow = onAttached;
        onAttached = null;
        if (attachedNow != null) attachedNow.run();
    }

    private final DisplayManager.DisplayListener listener = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) { changed(); }
        @Override public void onDisplayRemoved(int id) { changed(); }
        @Override public void onDisplayChanged(int id) { changed(); }
        private void changed() {
            ++displayEpoch; waitReason = CompactGestureNoticePolicy.WaitReason.DISPLAY_CHANGED;
            waitSampledAt = -1L; waitEpoch = -1;
            busyProof.clear();
            nextReadAt = Math.min(nextReadAt, SystemClock.uptimeMillis() + 100L); check();
        }
    };

    /**
     * The banner on screen now shows {@code image} (an 800x110 PNG) instead, in place: no new acquisition, so a card
     * that changes often (words as they're heard) doesn't flicker. False when none is on screen or still owned.
     */
    boolean replaceShown(byte[] image) {
        requireMain();
        if (!shown || view == null || finished == null || permitted == null || !permitted.getAsBoolean()
                || image == null || image.length == 0 || image.length > CompactGestureNoticePolicy.MAX_PNG) return false;
        BitmapFactory.Options bounds = new BitmapFactory.Options(); bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(image, 0, image.length, bounds);
        if (bounds.outWidth != 800 || bounds.outHeight != 110) return false;
        Bitmap next = BitmapFactory.decodeByteArray(image, 0, image.length);
        if (next == null) return false;
        // The old picture isn't recycled here: a frame being drawn may still use it (the collector frees it).
        artwork = next;
        view.invalidate();
        return true;
    }

    /** A banner still on its way shows {@code image} instead when it gets there (the same acquisition goes on). */
    boolean replacePending(byte[] image) {
        requireMain();
        if (shown || finished == null || png == null || permitted == null || !permitted.getAsBoolean()
                || image == null || image.length == 0 || image.length > CompactGestureNoticePolicy.MAX_PNG) return false;
        png = image.clone();
        return true;
    }

    Closure lastClosure() { requireMain(); return lastClosure; }
    /** A notice is waiting for its display or on screen now. */
    boolean showing() { requireMain(); return finished != null; }
    /**
     * INAIR's own notice (or another window) holds the notification display: for a notice on its way, its latest reading
     * (still fresh, same displays); otherwise the last one closed while waiting with such a reading. A notice that closed
     * for any other reason (INAIR refused it, for one) isn't busy, and an older busy reading doesn't count.
     */
    boolean noticeBusy() {
        requireMain();
        if (finished != null && !shown) return busyNow(SystemClock.uptimeMillis());
        return lastClosure != null && closedBusy && !lastClosure.attached()
                && (lastClosure.reason() == CloseReason.CANCELLED || lastClosure.reason() == CloseReason.ACQUISITION_TIMEOUT);
    }
    private boolean busyNow(long now) {
        return busy(CompactGestureNoticePolicy.waitBudget(waitReason, waitSampledAt, waitEpoch == displayEpoch, now));
    }
    private static boolean busy(CompactGestureNoticePolicy.WaitReason reason) {
        return reason == CompactGestureNoticePolicy.WaitReason.NATIVE_NOTICE_BUSY
                || reason == CompactGestureNoticePolicy.WaitReason.WINDOWS_BUSY;
    }
    boolean hasAttached() {
        requireMain(); return shown || lastClosure != null && lastClosure.attached();
    }
    enum RichAttempt { BLOCKED, RENDER_FAILED, SHOWN }
    /** Main-thread transaction: no registered fallback view; failed render keeps acquisition alive. */
    RichAttempt tryRichBeforeAttach(BooleanSupplier render) {
        requireMain();
        if (hasAttached() || cleanupBlocked || destroyed || view != null || windows != null
                || render == null || finished != null && (permitted == null || !permitted.getAsBoolean()))
            return RichAttempt.BLOCKED;
        if (!render.getAsBoolean()) return RichAttempt.RENDER_FAILED;
        // Only main can attach: no fallback callback can interleave with the render.
        // There was no fallback window to remove, even if listener cleanup fails.
        cancel();return RichAttempt.SHOWN;
    }
    private CompactGestureNoticePolicy.WaitReason currentWaitBudget(long now) {
        CompactGestureNoticePolicy.WaitReason proof = busyProof.budget(displayEpoch, now);
        if (proof == CompactGestureNoticePolicy.WaitReason.NATIVE_NOTICE_BUSY
                || proof == CompactGestureNoticePolicy.WaitReason.WINDOWS_BUSY) return proof;
        return CompactGestureNoticePolicy.waitBudget(waitReason, waitSampledAt, waitEpoch == displayEpoch, now);
    }
    private void finish(CloseReason reason) {
        Consumer<Boolean> callback = finished; boolean attached = shown;
        cancel(reason);
        if (callback != null) callback.accept(attached);
    }
    void cancel() { cancel(CloseReason.CANCELLED); }
    private void cancel(CloseReason reason) {
        requireMain();
        if (finished != null) {
            long now = SystemClock.uptimeMillis();
            closedBusy = !shown && busyNow(now);
            lastClosure = new Closure(reason, shown, Math.max(0L, now - createdAt),
                    shown ? Math.max(0L, now - attachedAt) : 0L, retentionFlags, waitReason,
                    shown ? attachedBudget : currentWaitBudget(now));
            Log.i(TAG, "Compact fallback closed; reason=" + reason + "; attached=" + shown
                    + "; requestMs=" + lastClosure.requestMs() + "; attachedMs=" + lastClosure.attachedMs()
                    + "; retentionFlags=" + lastClosure.retentionFlags() + "; lastObservation=" + lastClosure.lastObservation()
                    + "; acquisitionBudget=" + lastClosure.acquisitionBudget()
                    + (closeDetail.isEmpty() ? "" : "; detail=" + closeDetail));
        }
        closeDetail = "";
        ++generation; main.removeCallbacks(tick); finished = null; permitted = null; onAttached = null; reading = false;
        busyProof.clear();
        if (listening) {
            try { displays.unregisterDisplayListener(listener); }
            catch (RuntimeException unavailable) { cleanupBlocked = true; }
            listening = false;
        }
        java.lang.Process own = process;
        if (own != null) try { own.destroyForcibly(); } catch (RuntimeException unavailable) { /* Reader deadline also applies. */ }
        detachOwnView();
        png = null; original = null; shown = false;
    }
    private void detachOwnView() {
        // Always attempt removal: addView can register a client before isAttachedToWindow becomes true.
        boolean removed = true;
        if (windows != null && view != null) try { windows.removeViewImmediate(view); }
        catch (IllegalArgumentException absent) { /* Not registered/already removed. */ }
        catch (RuntimeException uncertain) {
            removed = false; cleanupBlocked = true;
            if (!removalRetried && !removalRetryScheduled && !destroyed) {
                removalRetryScheduled = true; main.postDelayed(retryRemoval, 200L);
            }
            Log.w(TAG, "Own banner removal uncertain; further attachment disabled");
        }
        if (removed) {
            main.removeCallbacks(retryRemoval);
            removalRetryScheduled = false;
            view = null; windows = null;
            if (artwork != null && !artwork.isRecycled()) artwork.recycle();
            artwork = null;
        } // Keep at most this one bitmap if removal is uncertain; never recycle a possibly-live draw.
    }
    void destroy() {
        requireMain(); destroyed = true; main.removeCallbacks(retryRemoval);
        try { cancel(CloseReason.DESTROYED); } finally { reader.shutdownNow(); }
    }
}
