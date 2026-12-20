package app.inairos.toolkit;

import android.Manifest;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.hardware.usb.UsbManager;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.util.concurrent.atomic.AtomicBoolean;

/** Foreground settings only. Android access prompts never start a test or remember a choice. */
final class DepstechPreview {
    private static final int REQUEST_CAMERA = 5515;
    static final AtomicBoolean BUSY = new AtomicBoolean();
    private final CameraSettingsActivity page;
    private final CameraSetupPreview preview;
    private final CameraSettingsPanel panel;
    private final UsbManager usb;
    private final ImageView picture;
    private final Button button;
    private DepstechTest.Standby standby = new DepstechTest.Standby();
    private final Handler main = new Handler(Looper.getMainLooper());
    private DepstechTest.Device displayed;
    private volatile Session running;
    private long clearRevision, clearAt;
    private volatile boolean foreground;
    private boolean ready, resetOffered, navigatingBack;
    private long actionReadyAt;
    private final Runnable updateCaption;
    private String result = "";
    private boolean expanded;
    private long displayedRevision = -1;
    private Object releaseShown, releaseArmed;
    private long armedAt;

    DepstechPreview(CameraSettingsActivity page, CameraSetupPreview preview, CameraSettingsPanel panel, Runnable updateCaption) {
        this.updateCaption = updateCaption;
        this.page = page;
        this.preview = preview;
        this.panel = panel;
        usb = page.getSystemService(UsbManager.class);
        picture = new ImageView(page);
        picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
        picture.setBackgroundColor(Color.BLACK);
        picture.setVisibility(View.GONE);
        picture.setContentDescription("Temporary DEPSTECH preview");
        preview.addView(picture, new FrameLayout.LayoutParams(-1, -1));
        CameraInfo.attachHistory(page);
        panel.switchLens.setFilterTouchesWhenObscured(true);
        panel.clearHistory.setFilterTouchesWhenObscured(true);
        panel.clearHistory.setOnClickListener(view -> clearTap());
        button = panel.testPreview;
        button.setFilterTouchesWhenObscured(true);
        button.setOnClickListener(view -> tap());
        panel.forgetAccess.setFilterTouchesWhenObscured(true);
        panel.forgetAccess.setOnClickListener(view -> {
            if (!foreground || !page.hasWindowFocus()) return;
            CameraInfo.reconnect(page, false);
            diagnostics(null);
        });
        panel.releaseUsb.setFilterTouchesWhenObscured(true);
        panel.releaseUsb.setOnClickListener(view -> releaseTap());
        panel.recentTests.setOnClickListener(view -> {
            releaseArmed = null;
            expanded = !expanded;
            displayedRevision = -1;
            refreshHistory();
        });
    }

    void resume() { foreground = true; navigatingBack = false; }

    void pause() {
        if (!foreground) return;
        foreground = false;
        focusLost();
        releaseShown = releaseArmed = null;
        if (navigatingBack && page.isFinishing() && displayed != null && ready
                && (running == null || running.stopping)) {
            // A second Back can arrive during the STOP drain. Let the
            // worker finish cleanup without publishing to this activity.
            standby.leave(guard(page.getApplicationContext(), displayed), true);
            finish("Settings closed");
        } else stop("Settings closed");
        displayed = null;
        button.setVisibility(View.GONE);
    }

    private static java.util.function.BooleanSupplier guard(Context app, DepstechTest.Device device) {
        return () -> {
            if (app.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return false;
            UsbManager usb = app.getSystemService(UsbManager.class);
            return device.matches(DepstechTest.find(usb)) && usb.hasPermission(device.device());
        };
    }

    boolean testing() { return running != null; }

    String cameraInput() {
        if (running != null) return running.input.label();
        String previous = PreviewHistory.lastInput();
        return previous.isEmpty() ? "" : "Last measured · " + previous;
    }

    String caption() {
        return running == null || running.count == 0 ? "Live preview" : running.input.label();
    }

    private boolean cameraAllowed() {
        return page.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    private DepstechTest.Device current() {
        try { return DepstechTest.find(usb); }
        catch (RuntimeException unavailable) { return null; }
    }

    void focusLost() {
        clearRevision = 0;
        releaseArmed = null;
        if (running != null) {
            long until = running.lensUntil.get();
            if (until > 0) running.lensUntil.compareAndSet(until, -1);
        }
    }

    private void clearTap() {
        releaseArmed = null;
        if (!foreground || !page.hasWindowFocus() || !expanded || displayedRevision <= 0
                || displayedRevision != PreviewHistory.revision()) {
            clearRevision = 0;
        } else {
            long now = android.os.SystemClock.elapsedRealtime();
            if (clearRevision != displayedRevision || now - clearAt >= 8_000L) {
                clearRevision = displayedRevision;
                clearAt = now;
            } else if (now - clearAt >= 750L) {
                PreviewHistory.clear(clearRevision);
                clearRevision = 0;
                expanded = false;
                displayedRevision = -1;
            }
        }
        refreshHistory();
        diagnostics(ready ? displayed : null);
        updateCaption.run();
    }

    private void refreshHistory() {
        long revision = PreviewHistory.revision();
        if (revision != displayedRevision || !expanded || !page.hasWindowFocus()
                || android.os.SystemClock.elapsedRealtime() - clearAt >= 8_000L) clearRevision = 0;
        String label = clearRevision == 0 ? "Clear history" : "Confirm clear";
        if (!label.contentEquals(panel.clearHistory.getText())) panel.clearHistory.setText(label);
        if (revision == displayedRevision) return;
        if (revision == 0) expanded = false;
        panel.clearHistory.setVisibility(expanded ? View.VISIBLE : View.GONE);
        panel.historyNote.setVisibility(expanded ? View.VISIBLE : View.GONE);
        displayedRevision = revision;
        panel.recentTests.setVisibility(revision == 0 ? View.GONE : View.VISIBLE);
        panel.recentTests.setText(expanded ? "Hide tests" : "Recent tests");
        panel.testDetails.setVisibility(expanded ? View.VISIBLE : View.GONE);
        if (expanded) panel.showTestDetails(PreviewHistory.details());
        else panel.testDetails.setText("");
    }

    private void diagnostics(DepstechTest.Device current) {
        int opt = CameraInfo.reconnect(page) ? View.VISIBLE : View.GONE;
        panel.forgetAccess.setVisibility(opt);
        panel.accessNote.setVisibility(opt);
        Object target = foreground && current != null && running == null && !BUSY.get()
                ? DepstechTest.Standby.releaseTarget(current) : null;
        if (target != releaseShown || target == null || !page.hasWindowFocus()
                || android.os.SystemClock.elapsedRealtime() - armedAt >= 8_000L) releaseArmed = null;
        releaseShown = target;
        int show = target == null ? View.GONE : View.VISIBLE;
        panel.diagnosticsHeading.setVisibility(target != null || displayedRevision > 0 ? View.VISIBLE : View.GONE);
        panel.releaseUsb.setVisibility(show);
        panel.releaseNote.setVisibility(show);
        String caption = releaseArmed == null ? "Release USB" : "Confirm release";
        if (!caption.contentEquals(panel.releaseUsb.getText())) panel.releaseUsb.setText(caption);
    }

    private void releaseTap() {
        clearRevision = 0;
        refreshHistory();
        Object expected = releaseShown;
        DepstechTest.Device now = current();
        if (expected == null || !foreground || !page.hasWindowFocus() || running != null || BUSY.get()
                || displayed == null || !displayed.matches(now) || !ready
                || DepstechTest.Standby.releaseTarget(now) != expected) {
            diagnostics(null);
            return;
        }
        try {
            if (!cameraAllowed() || !usb.hasPermission(now.device())) { diagnostics(null); return; }
        } catch (RuntimeException unavailable) { diagnostics(null); return; }
        long time = android.os.SystemClock.elapsedRealtime();
        if (releaseArmed != expected || time - armedAt >= 8_000L) {
            releaseArmed = expected;
            armedAt = time;
        } else if (time - armedAt >= 750L) {
            releaseArmed = null;
            if (DepstechTest.Standby.releaseTarget(now, expected)) {
                result = "USB release requested. Replug the camera if needed.";
                refresh(true);
                return;
            }
        }
        diagnostics(now);
    }

    void refresh(boolean candidate) {
        refreshHistory();
        DepstechTest.Device now = foreground && candidate ? current() : null;
        if (displayed == null || !displayed.matches(now)) {
            stop(running == null ? "" : "Camera disconnected or changed");
            displayed = now;
            actionReadyAt = 0;
        }
        button.setVisibility(now == null ? View.GONE : View.VISIBLE);
        if (now == null) { diagnostics(null); return; }
        boolean allowed = false;
        try { allowed = cameraAllowed() && usb.hasPermission(now.device()); }
        catch (RuntimeException unavailable) { result = DepstechTest.NO_ACCESS; }
        if (ready != allowed || actionReadyAt == 0)
            actionReadyAt = android.os.SystemClock.elapsedRealtime() + 450L;
        if (!allowed) {
            standby.clear();
            resetOffered = false;
        }
        ready = allowed;
        diagnostics(allowed ? now : null);
        if (running != null && !allowed) stop(DepstechTest.NO_ACCESS);
        boolean stopping = running != null && running.stopping;
        String label = stopping ? "Stopping…" : running != null ? "Stop preview" : resetOffered ? "Reset & test"
                : allowed ? "Open preview" : "Allow access";
        String status = stopping ? "Stopping preview" : running != null
                ? (running.count > 0 ? "Preview · " + running.count + " frames" : "Waiting for video…")
                : resetOffered ? result + ". Reset interrupts camera use. Close other camera apps first or leave to skip."
                : (result.isEmpty() ? "" : result + "\n")
                    + "20-second setup preview. Open the camera on the Pod to take photos or record video.";
        if (!label.contentEquals(button.getText())) button.setText(label);
        if (!status.contentEquals(panel.cameraStatus.getText())) panel.cameraStatus.setText(status);
    }

    // Stop and the first Back dismiss the preview. Only intentional
    // Back navigation may leave a fully stopped connection for re-entry.
    boolean back() {
        if (running == null || running.stopping) {
            navigatingBack = true;
            return false;
        }
        navigatingBack = false;
        if (running.count > 0 && !running.resetRequested && foreground && page.hasWindowFocus()) {
            running.stopping = true;
            hideLens();
            picture.setImageDrawable(null);
            picture.setVisibility(View.GONE);
        } else {
            stop(DepstechTest.STOPPED);
        }
        refresh(true);
        return true;
    }

    private void tap() {
        clearRevision = 0;
        releaseArmed = null;
        if (running != null) { back(); return; }
        if (android.os.SystemClock.elapsedRealtime() < actionReadyAt) return;
        if (!foreground || !page.hasWindowFocus() || displayed == null || !displayed.matches(current())) {
            refresh(true);
            return;
        }
        try {
            if (!cameraAllowed()) {
                page.requestPermissions(new String[]{Manifest.permission.CAMERA}, REQUEST_CAMERA);
                return;
            }
            if (!usb.hasPermission(displayed.device())) {
                // No receiver or trusted result extras. Poll UsbManager again when the page resumes.
                Intent action = new Intent("app.inairos.toolkit.USB_TEST_ACCESS").setPackage(page.getPackageName());
                PendingIntent response = PendingIntent.getBroadcast(page, REQUEST_CAMERA, action,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_CANCEL_CURRENT);
                usb.requestPermission(displayed.device(), response);
                return;
            }
            if (!ready) { refresh(true); return; }
            if (!BUSY.compareAndSet(false, true)) {
                result = "Previous test closing. Try again shortly.";
                refresh(true);
                return;
            }
            if (!resetOffered) {
                DepstechTest.Standby.Return prior = DepstechTest.Standby.settingsReturn(displayed);
                if (prior != null) {
                    standby = prior.standby();
                    displayed = prior.selection();
                }
            }
            navigatingBack = false;
            Session session = new Session(displayed, resetOffered);
            resetOffered = false;
            running = session;
            preview.live.show(false);
            new Thread(session, "Camera preview test").start();
        } catch (RuntimeException unavailable) {
            if (running != null) BUSY.set(false);
            stop(DepstechTest.NO_ACCESS);
        }
        refresh(true);
        updateCaption.run();
    }

    private void stop(String message) {
        if (running != null) {
            running.stopReason = message;
            running.cancelled = true;
        }
        standby.clear();
        finish(message);
    }

    private void hideLens() {
        panel.switchLens.setVisibility(View.GONE);
        panel.switchLens.setOnClickListener(null);
        panel.lensStatus.setVisibility(View.GONE);
    }

    private void finish(String message) {
        hideLens();
        resetOffered = false;
        result = message;
        if (running == null) return;
        running = null;
        actionReadyAt = 0;
        picture.setImageDrawable(null);
        picture.setVisibility(View.GONE);
        if (foreground) {
            preview.live.show(true);
            updateCaption.run();
        }
    }

    private final class Session implements Runnable, DepstechTest.Frames {
        private final DepstechTest.Device device;
        private final boolean resetRequested;
        private volatile boolean cancelled, stopping, queued;
        private String stopReason = DepstechTest.STOPPED;
        private volatile int count;
        private final java.util.concurrent.atomic.AtomicLong lensUntil = new java.util.concurrent.atomic.AtomicLong();
        private volatile boolean dual;
        private boolean switching;
        private volatile long displayedAt;
        private final BorescopeStream.Input input = new BorescopeStream.Input();
        private long lastDecode;
        private int decoded;

        Session(DepstechTest.Device device, boolean resetRequested) {
            this.device = device;
            this.resetRequested = resetRequested;
        }

        @Override public void run() {
            PreviewHistory.Trial trial = new PreviewHistory.Trial(false, resetRequested);
            String message;
            try {
                message = DepstechTest.run(usb, device, () -> !cancelled && cameraAllowed(), this, trial, standby);
            } catch (RuntimeException | UnsatisfiedLinkError unavailable) {
                message = DepstechTest.FAILED;
            } finally {
                BUSY.set(false);
            }
            trial.input = input.measured();
            trial.ended();
            String ended = message;
            main.post(() -> {
                // A queued frame can reach the UI between the worker's last poll and this callback.
                String status = count > 0 && ended.startsWith(DepstechTest.DISPLAY_DELAY)
                        ? "Preview ended after a late frame" : ended;
                trial.save(cancelled ? stopReason : status, decoded, count);
                if (running != this) {
                    if (foreground) refreshHistory();
                    return;
                }
                finish(status + (count > 0 ? " · " + count + " frames" : ""));
                if (!resetRequested && (DepstechTest.NO_GREETING.equals(ended)
                        || DepstechTest.RESTART_TIMEOUT.equals(ended))) {
                    resetOffered = true;
                    actionReadyAt = android.os.SystemClock.elapsedRealtime() + 1_500L;
                }
                refresh(true);
            });
        }

        @Override public boolean supportsLens() { return !resetRequested; }
        @Override public void lensAvailable() { dual = true; }

        private boolean liveLens() {
            return dual && running == this && !cancelled && !stopping && foreground
                    && !resetRequested && count > 0 && BUSY.get();
        }

        private void showLens(String status, boolean available) {
            if (!liveLens()) return;
            panel.switchLens.setVisibility(available ? View.VISIBLE : View.GONE);
            panel.switchLens.setEnabled(!switching);
            panel.switchLens.setOnClickListener(available ? view -> requestLens() : null);
            panel.lensStatus.setText(status);
            panel.lensStatus.setVisibility(View.VISIBLE);
        }

        private void requestLens() {
            if (switching || !liveLens() || !page.hasWindowFocus() || !stillAllowed()) return;
            switching = true;
            showLens("Switching camera…", true);
            lensUntil.set(android.os.SystemClock.elapsedRealtime() + 500L);
        }

        @Override public boolean takeLensRequest() {
            long until = lensUntil.get();
            // Do not let a previously queued picture count as a post-switch frame.
            if (until == 0 || queued) return false;
            boolean authorized = liveLens() && stillAllowed() && android.os.SystemClock.elapsedRealtime() <= until;
            if (lensUntil.getAndSet(0) != until || !authorized) {
                lensResult(false, true);
                return false;
            }
            return true;
        }

        @Override public void lensResult(boolean confirmed, boolean available) {
            main.post(() -> {
                switching = false;
                showLens(confirmed ? "Lens switched" : "Lens change unconfirmed", available);
            });
        }

        @Override public int decoded() { return decoded; }
        @Override public boolean stopRequested() { return stopping; }
        @Override public int displayed() { return count; }
        @Override public long displayedAt() { return displayedAt; }

        private boolean stillAllowed() {
            try { return cameraAllowed() && usb.hasPermission(device.device()) && device.matches(current()); }
            catch (RuntimeException lost) { return false; }
        }

        @Override public void frame(byte[] data, int size) {
            long now = android.os.SystemClock.elapsedRealtime();
            if (cancelled || stopping) return;
            input.observe(data, size, now);
            // Let a pre-tap frame drain. At low input rates every read can otherwise
            // enqueue a new picture before the worker checks the switch request.
            if (queued || lensUntil.get() != 0 || now - lastDecode < 80L) return;
            lastDecode = now;
            Bitmap next = SupercameraPackets.decode(data, size);
            if (next == null) return;
            decoded++;
            queued = true;
            main.post(() -> {
                if (running != this || cancelled || stopping || !foreground || !stillAllowed()) {
                    next.recycle();
                } else {
                    picture.setImageBitmap(next);
                    picture.setVisibility(View.VISIBLE);
                    displayedAt = android.os.SystemClock.elapsedRealtime();
                    count++;
                    if (count == 1) showLens("Dual camera", true);
                }
                queued = false;
            });
        }
    }
}
