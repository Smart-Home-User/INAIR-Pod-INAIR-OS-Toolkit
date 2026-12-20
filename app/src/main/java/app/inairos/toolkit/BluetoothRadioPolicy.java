package app.inairos.toolkit;

/**
 * The Bluetooth button's decisions, kept pure so they can be tested. Main looper only.
 * Off: a tap turns Bluetooth on. On: the first tap asks (the button turns red, "Tap again to turn off") and a
 * second tap on the same button turns it off; any other control or a timeout cancels. It asks only while a
 * device is connected; otherwise one tap turns it off. When pairing found the
 * Pod's Bluetooth stuck mid-pairing, the button restarts Bluetooth instead: off, then back on by itself.
 */
final class BluetoothRadioPolicy {
    /** BluetoothAdapter.STATE_* values, so this class needs no Android imports. */
    static final int OFF = 10, TURNING_ON = 11, ON = 12, TURNING_OFF = 13;
    enum Command { NONE, CONFIRM, TURN_OFF, TURN_ON }

    private boolean confirm, restarting;
    private int target = -1;

    boolean confirming() { return confirm; }
    boolean restarting() { return restarting; }
    /** The state a requested change is waiting for, or -1. */
    int target() { return target; }
    boolean busy() { return target >= 0 || restarting; }

    /** A tap on the Bluetooth button while a device is connected (asks first). */
    Command tap(int radio, boolean stuck) { return tap(radio, stuck, true); }

    /**
     * A tap on the Bluetooth button. {@code stuck}: pairing found Bluetooth stuck, so the tap restarts it.
     * {@code connected}: a device is connected to the Pod's mouse; only then does turning off ask for a second
     * tap. With nothing connected one tap turns Bluetooth off, as one tap turns it on.
     */
    Command tap(int radio, boolean stuck, boolean connected) {
        if (busy()) return Command.NONE;
        if (confirm) { confirm = false; target = OFF; return Command.TURN_OFF; }
        if (radio == OFF) { target = ON; return Command.TURN_ON; }
        if (radio != ON) return Command.NONE;
        if (stuck) { restarting = true; target = OFF; return Command.TURN_OFF; }
        if (!connected) { target = OFF; return Command.TURN_OFF; }
        confirm = true;
        return Command.CONFIRM;
    }
    /** Another control, the confirmation timing out, or leaving the page. Returns whether it was showing. */
    boolean cancelConfirm() { boolean was = confirm; confirm = false; return was; }
    /** The radio reported a state. Returns TURN_ON when a restart has reached OFF. */
    Command radio(int state) {
        if (state != ON) confirm = false;
        if (target >= 0 && state == target) target = -1;
        if (restarting && state == OFF && target < 0) { target = ON; return Command.TURN_ON; }
        if (restarting && state == ON && target < 0) restarting = false;
        return Command.NONE;
    }
    /**
     * The helper's answer to a requested change: 0 requested (wait for the radio), 1 already in that state,
     * anything else failed. Returns the next command, if any; {@link #failed} tells whether it failed.
     */
    Command result(boolean enabled, int code, int radioNow) {
        failed = false;
        int wanted = enabled ? ON : OFF;
        if (target != wanted) return Command.NONE; // a later change replaced it
        if (code == 0) return Command.NONE;
        if (code == 1) return radioNow == wanted ? radio(radioNow) : Command.NONE;
        failed = true; fail();
        return Command.NONE;
    }
    private boolean failed;
    boolean failed() { return failed; }
    /** A change failed or timed out: back to idle. Returns whether one was in progress. */
    boolean fail() { boolean was = busy(); target = -1; restarting = false; return was; }
    /** Presentation: BluetoothMouseUiState.RADIO_*. */
    int ui(int radio) {
        if (restarting) return BluetoothMouseUiState.RADIO_RESTARTING;
        if (target == ON || radio == TURNING_ON) return BluetoothMouseUiState.RADIO_TURNING_ON;
        if (target == OFF || radio == TURNING_OFF) return BluetoothMouseUiState.RADIO_TURNING_OFF;
        if (radio == ON) return BluetoothMouseUiState.RADIO_ON;
        if (radio == OFF) return BluetoothMouseUiState.RADIO_OFF;
        return BluetoothMouseUiState.RADIO_UNKNOWN;
    }
}
