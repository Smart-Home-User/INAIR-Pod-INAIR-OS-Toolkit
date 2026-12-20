package app.inairos.toolkit;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Bluetooth Input settings' Connection: Bluetooth LE (any Pod) or Classic (ClassicInputLink). Choosing Classic the first
 * time switches the Pod's Classic mouse profile on, which needs Toolkit's root access and restarts Bluetooth once (asked
 * first). Once it runs, Classic can be chosen without a helper (Toolkit checks the profile itself). Turning Classic back
 * off is a separate button, shown while Bluetooth LE is chosen and Toolkit's overlay is what turned the profile on.
 */
final class BluetoothConnectionView extends LinearLayout {
    static final String TITLE = "Connection", LE = "Bluetooth LE", CLASSIC = "Classic";
    static final String LE_NOTE = "Bluetooth LE can reconnect automatically. Classic needs root once to turn on. "
            + "After that you can switch either way without root. On the Pod, hold a device and choose Advanced.";
    static final String CLASSIC_NOTE = "Classic is on. A saved Bluetooth LE pairing may need Re-pair once for Classic input (requires Shizuku or "
            + "Root). While connecting or connected, the Pod can't use its own Bluetooth keyboards or controllers.";
    static final String CLASSIC_OFF_NOTE = "Classic Bluetooth is off on this Pod. Tap Classic to turn it on again.";
    static final String NEEDS_HELPER = "Classic is off on this Pod. Turning it on needs Shizuku or Root to be connected.";
    static final String BLUETOOTH_OFF = "Turn Bluetooth on first, then choose Classic.";
    static final String CHECKING = "Checking Classic Bluetooth on this Pod…";
    static final String NEEDS_ROOT = "Turning Classic on needs Toolkit's root access once: choose Root, or start Shizuku "
            + "with root. After that it also works with Shizuku without root.";
    static final String TURNING_ON = "Turning Classic on. Bluetooth restarts…", TURNING_OFF = "Turning Classic off. Bluetooth restarts…";
    static final String TURN_OFF = "Turn off Classic on this Pod";
    static final String FAILED_ON = "Classic couldn't be turned on. Try again.", FAILED_OFF = "Classic couldn't be turned off. Try again.";

    private final Activity activity;
    private final TextView le, classic, note;
    private final Button turnOff;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "ToolkitConnectionView"));
    /** Bluetooth is off and no helper answered: whether the profile runs is unknown. */
    /** The profile's flags (ClassicMouseHost.PROFILE_*), or a negative value while unknown or unreachable. */
    private int flags = ClassicMouseHost.FAIL_UNAVAILABLE;
    private boolean busy, closed;
    private String message;

    /** Made by Bluetooth Input settings (an Activity: Turn on and Turn off ask in a dialog). */
    BluetoothConnectionView(Context context) {
        super(context);
        this.activity = (Activity) context;
        setOrientation(VERTICAL);
        setTag("bluetooth-connection");
        TextView title = text(TITLE, 13, PodUi.SECONDARY);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        androidx.core.view.ViewCompat.setAccessibilityHeading(title, true);
        addView(title, new LayoutParams(-1, -2));
        LinearLayout track = PodUi.segmentTrack(activity, true);
        LayoutParams trackParams = new LayoutParams(-1, -2);
        trackParams.topMargin = dp(2);
        addView(track, trackParams);
        le = segment(track, LE, "bluetooth-connection-le");
        classic = segment(track, CLASSIC, "bluetooth-connection-classic");
        note = text("", 12.5f, PodUi.SECONDARY);
        note.setTag("bluetooth-connection-note");
        LayoutParams noteParams = new LayoutParams(-1, -2);
        noteParams.topMargin = dp(4);
        addView(note, noteParams);
        turnOff = PodUi.button(activity, TURN_OFF, false);
        turnOff.setTag("bluetooth-connection-turn-off");
        LayoutParams offParams = new LayoutParams(-2, dp(44));
        offParams.topMargin = dp(8);
        addView(turnOff, offParams);
        le.setOnClickListener(v -> chooseLowEnergy());
        classic.setOnClickListener(v -> chooseClassic());
        turnOff.setOnClickListener(v -> confirm(false));
        render();
    }

    /** Reads the profile again (opening and returning to the page). */
    void refresh() { read(null); }

    /** Reads the profile on the worker, then (on the main thread) runs {@code then}, if any. */
    private void read(Runnable then) {
        if (closed || busy) return;
        worker.execute(() -> {
            int read = ClassicInputSettings.profile(activity);
            main.post(() -> {
                if (closed || busy) return;
                flags = read;
                if (then != null) then.run(); else render();
            });
        });
    }

    void close() { closed = true; if (busy) worker.shutdown(); else worker.shutdownNow(); }

    private void chooseLowEnergy() {
        if (busy) return;
        message = null;
        if (ClassicInputSettings.changing()) { message = "Wait for Bluetooth to restart."; render(); return; }
        ClassicInputSettings.select(activity, false);
        render();
    }

    private void chooseClassic() { chooseClassic(true); }

    /** recheck: an unknown profile is read once more first (the page's first read may have come too early). */
    private void chooseClassic(boolean recheck) {
        if (busy || ClassicInputSettings.on(activity) && profileOn()) return;
        message = null;
        if (!profileOn() && flags < 0 && recheck) {
            message = CHECKING;
            render();
            read(() -> chooseClassic(false));
            return;
        }
        if (profileOn()) {
            if (ClassicInputSettings.changing()) { message = "Wait for Bluetooth to restart."; render(); return; }
            ClassicInputSettings.select(activity, true);
        } else if (flags == ClassicInputSettings.BLUETOOTH_UNKNOWN) message = BLUETOOTH_OFF;
        else if (flags < 0) message = NEEDS_HELPER;
        else if ((flags & ClassicMouseHost.PROFILE_ROOT) == 0) message = NEEDS_ROOT;
        else { confirm(true); return; }
        render();
    }

    private void confirm(boolean on) {
        if (busy) return;
        ToolkitDialog.builder(activity)
                .setTitle(on ? "Turn on Classic Bluetooth?" : "Turn off Classic Bluetooth?")
                .setMessage(on ? "Toolkit switches on Android's Classic mouse profile on this Pod and restarts its "
                        + "Bluetooth once: connected Bluetooth devices drop for a few seconds. Each computer or phone then "
                        + "pairs again once."
                        : "Toolkit switches the Classic mouse profile off again and restarts the Pod's Bluetooth once.")
                .setPositiveButton(on ? "Turn on" : "Turn off", (dialog, which) -> change(on))
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void change(boolean on) {
        if (busy || closed) return;
        if (!ClassicInputSettings.beginChange()) { message = "Wait for Bluetooth to restart."; render(); return; }
        busy = true;
        message = on ? TURNING_ON : TURNING_OFF;
        render();
        worker.execute(() -> {
            int reply;
            try { reply = PrivilegeBridge.get(activity).classicInputProfile(on ? ClassicMouseHost.TURN_ON : ClassicMouseHost.TURN_OFF); }
            catch (RuntimeException unavailable) { reply = ClassicMouseHost.FAIL_UNAVAILABLE; }
            int result = reply;
            main.post(() -> {
                ClassicInputSettings.endChange();
                if (closed) return;
                busy = false;
                boolean done = result >= 0 && ((result & ClassicMouseHost.PROFILE_ON) != 0) == on;
                if (result >= 0) flags = result;
                message = done ? null : on ? FAILED_ON : FAILED_OFF;
                if (done && on) ClassicInputSettings.select(activity, true);
                render();
            });
        });
    }

    private boolean profileOn() { return flags >= 0 && (flags & ClassicMouseHost.PROFILE_ON) != 0; }

    private void render() {
        boolean chosen = ClassicInputSettings.on(activity);
        le.setSelected(!chosen);
        classic.setSelected(chosen);
        le.setEnabled(!busy);
        classic.setEnabled(!busy);
        String text = message != null ? message
                : chosen ? (flags >= 0 && !profileOn() ? CLASSIC_OFF_NOTE : CLASSIC_NOTE) : LE_NOTE;
        if (!text.contentEquals(note.getText())) note.setText(text);
        // Only what Toolkit turned on can be turned off here (a firmware that has the profile keeps it).
        boolean offShown = !chosen && flags >= 0 && (flags & ClassicMouseHost.PROFILE_OVERLAY) != 0
                && (flags & ClassicMouseHost.PROFILE_ROOT) != 0;
        turnOff.setVisibility(offShown ? VISIBLE : GONE);
        turnOff.setEnabled(!busy);
    }

    private TextView segment(LinearLayout track, String label, String tag) {
        TextView segment = text(label, 14, PodUi.SECONDARY);
        segment.setTag(tag);
        segment.setGravity(Gravity.CENTER);
        segment.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        segment.setTextColor(PodUi.segmentText());
        segment.setBackground(PodUi.trackSegmentBackground(activity, 17, 7));
        segment.setDefaultFocusHighlightEnabled(false);
        segment.setClickable(true);
        segment.setFocusable(true);
        segment.setMaxLines(1);
        LayoutParams params = new LayoutParams(0, dp(48), 1);
        if (track.getChildCount() > 0) params.setMarginStart(dp(2));
        track.addView(segment, params);
        return segment;
    }

    private TextView text(String value, float size, int color) {
        TextView view = PodUi.readingText(activity, value, size, color);
        view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        return view;
    }

    private int dp(float value) { return PodUi.dp(activity, value); }
}
