package app.inairos.toolkit;

import java.util.ArrayDeque;

/** Bounded typed reports for one connection. No retries, clocks, Android, or Bluetooth I/O. */
final class BluetoothMouseReportQueue {
    static final int MAX_PENDING = 32;
    static final long MAX_AGE_MS = 250, ACK_TIMEOUT_MS = 1500;
    /** Which input report a packet goes to. Keys exist only in report protocol. */
    static final int MOUSE = 0, KEYBOARD = 1, CONSUMER = 2;

    static final class Packet {
        final long epoch, createdAt, deadline;
        final int buttons, x, y, wheel, protocol;
        /** MOUSE, KEYBOARD or CONSUMER; for keys, the pressed usage (0 = all released). Typing adds its modifiers above the usage. */
        final int kind, usage;
        private boolean submitted, callbackClaimed;
        Packet(long epoch, int buttons, int x, int y, int wheel, int protocol,
                long createdAt, long deadline) {
            this(epoch, buttons, x, y, wheel, protocol, MOUSE, 0, createdAt, deadline);
        }
        Packet(long epoch, int buttons, int x, int y, int wheel, int protocol, int kind, int usage,
                long createdAt, long deadline) {
            this.epoch = epoch; this.buttons = buttons; this.x = x; this.y = y;
            this.wheel = wheel; this.protocol = protocol; this.kind = kind; this.usage = usage;
            this.createdAt = createdAt; this.deadline = deadline;
        }
        byte[] payload() {
            if (kind == KEYBOARD) {
                byte[] report = new byte[BluetoothMouseAttributes.KEYBOARD_REPORT_SIZE];
                report[0] = (byte) (usage >> 8);  // modifiers, reserved, then the first of six key slots
                report[2] = (byte) usage;
                return report;
            }
            if (kind == CONSUMER) return new byte[] {(byte) usage, (byte) (usage >> 8)};
            return protocol == BluetoothMouseAttributes.BOOT_PROTOCOL
                    ? new byte[] {(byte) buttons, (byte) x, (byte) y}
                    : new byte[] {(byte) buttons, (byte) x, (byte) y, (byte) wheel};
        }
        Packet copy(long deadline) {
            return new Packet(epoch, buttons, x, y, wheel, protocol, kind, usage, createdAt, deadline);
        }
    }

    private final ArrayDeque<Packet> pending = new ArrayDeque<>();
    /** Text being typed ({@link BluetoothTyping}), one key at a time when nothing else waits. A lifted finger does not cut it off. */
    private final ArrayDeque<Integer> text = new ArrayDeque<>();
    private long epoch;
    private int protocol;
    private boolean active, finalizing, failed;
    /** A key press was handed to the stack without its release since (so a reset must release it). */
    private boolean keyDown, mediaDown;
    /** Both as they were before the packet in flight, should it never be handed over. */
    private boolean keyBefore, mediaBefore;
    private Packet flight;

    synchronized void activate(long epoch, int protocol) {
        if (epoch <= 0 || (protocol != 0 && protocol != 1)) throw new IllegalArgumentException();
        this.epoch = epoch; this.protocol = protocol;
        pending.clear(); text.clear(); flight = null; failed = finalizing = false; active = true;
        keyDown = mediaDown = false;
    }
    static boolean validReport(int buttons, int x, int y, int wheel) {
        return buttons >= 0 && buttons <= 7 && x >= -127 && x <= 127
                && y >= -127 && y <= 127 && wheel >= -127 && wheel <= 127;
    }
    /** A usage the key reports can carry (0 is the release, never offered on its own). */
    static boolean validKey(int kind, int usage) {
        return kind == KEYBOARD ? usage >= BluetoothMouseAttributes.KEYBOARD_MIN_USAGE && usage <= BluetoothMouseAttributes.KEYBOARD_MAX_USAGE
                : kind == CONSUMER && usage >= 1 && usage <= BluetoothMouseAttributes.CONSUMER_MAX_USAGE;
    }
    synchronized boolean offer(long epoch, int buttons, int x, int y, int wheel, long now) {
        if (!active || failed || this.epoch != epoch || now < 0
                || !validReport(buttons, x, y, wheel) || protocol == 0 && wheel != 0) return false;
        if (pending.size() >= MAX_PENDING) { fail(); return false; }
        // Preserve every button edge and wheel event. A full queue cancels instead of replaying.
        pending.addLast(new Packet(epoch, buttons, x, y, wheel, protocol, now, 0));
        return true;
    }
    /**
     * One key tap, its press and release queued together in order. Report protocol only. A full queue drops the
     * tap (both halves), so no key can be left down by it.
     */
    synchronized boolean offerKey(long epoch, int kind, int usage, long now) {
        if (!active || failed || this.epoch != epoch || now < 0 || protocol != 1 || !validKey(kind, usage)) return false;
        if (pending.size() + 2 > MAX_PENDING) return false;
        pending.addLast(new Packet(epoch, 0, 0, 0, 0, protocol, kind, usage, now, 0));
        pending.addLast(new Packet(epoch, 0, 0, 0, 0, protocol, kind, 0, now, 0));
        return true;
    }
    /** All of it or none of it. */
    synchronized boolean offerText(long epoch, int[] strokes) {
        if (!active || failed || this.epoch != epoch || protocol != 1 || strokes == null || strokes.length == 0
                || text.size() + strokes.length > 2 * BluetoothTyping.MAX_TEXT) return false;
        for (int stroke : strokes) if (!BluetoothTyping.valid(stroke)) return false;
        for (int stroke : strokes) text.addLast(stroke);
        return true;
    }
    /** Nothing typed is waiting: no text left and no key press queued (one may still be on its way). */
    synchronized boolean textIdle(long epoch) {
        if (!active || failed || this.epoch != epoch || !text.isEmpty()) return false;
        for (Packet packet : pending) if (packet.kind == KEYBOARD) return false;
        return true;
    }
    synchronized boolean release(long epoch, long now) {
        if (!active || failed || this.epoch != epoch || now < 0) return false;
        pending.clear();
        text.clear(); // A phrase stops where it was: the page or the connection changed
        pending.addFirst(new Packet(epoch, 0, 0, 0, 0, protocol, now, 0));
        addKeyReleases(now);
        return true;
    }
    /** After a neutral mouse report, release a key whose press went out without its release. */
    private void addKeyReleases(long now) {
        if (protocol != 1) return;
        if (keyDown) pending.addLast(new Packet(epoch, 0, 0, 0, 0, protocol, KEYBOARD, 0, now, 0));
        if (mediaDown) pending.addLast(new Packet(epoch, 0, 0, 0, 0, protocol, CONSUMER, 0, now, 0));
    }
    synchronized Packet begin(long epoch, long now) {
        if ((!active && !finalizing) || failed || this.epoch != epoch || flight != null) return null;
        if (pending.isEmpty()) {
            if (!active || text.isEmpty()) return null;
            pending.addLast(new Packet(epoch, 0, 0, 0, 0, protocol, KEYBOARD, text.removeFirst(), now, 0));
            pending.addLast(new Packet(epoch, 0, 0, 0, 0, protocol, KEYBOARD, 0, now, 0));
        }
        Packet next = pending.removeFirst();
        boolean keyUp = next.kind != MOUSE && next.usage == 0; // Late is better than a key left down
        if (now < next.createdAt || !keyUp && now - next.createdAt > MAX_AGE_MS
                || now > Long.MAX_VALUE - ACK_TIMEOUT_MS) { fail(); return null; }
        flight = next.copy(now + ACK_TIMEOUT_MS);
        keyBefore = keyDown; mediaBefore = mediaDown;
        if (next.kind == KEYBOARD) keyDown = next.usage != 0;
        else if (next.kind == CONSUMER) mediaDown = next.usage != 0;
        return flight;
    }
    synchronized boolean submitted(Packet packet, boolean accepted) {
        if (failed || packet == null || packet != flight || packet.submitted) return false;
        packet.submitted = true;
        if (!accepted) { fail(); return false; }
        return true;
    }
    /** Worker only: call before any native handoff, never after a call with uncertain outcome. */
    synchronized boolean discardBeforeHandoff(Packet packet) {
        if (failed || packet == null || packet != flight || packet.submitted || packet.callbackClaimed) return false;
        flight = null;
        keyDown = keyBefore; mediaDown = mediaBefore;
        return true;
    }
    /** Bind the untagged platform callback to its exact flight before posting to the worker. */
    synchronized Packet claimCallback() {
        // Binder may deliver the callback before notifyCharacteristicChanged returns.
        // Worker completion still requires the submission result to have been recorded.
        if (failed || flight == null || flight.callbackClaimed) return null;
        flight.callbackClaimed = true;
        return flight;
    }
    synchronized boolean complete(Packet packet, boolean success, long now) {
        if (failed || packet == null || packet != flight || !packet.submitted
                || !packet.callbackClaimed || now < packet.createdAt || now >= packet.deadline) {
            fail(); return false;
        }
        if (!success) { fail(); return false; }
        flight = null;
        return true;
    }
    synchronized boolean timedOut(Packet packet, long now) {
        if (failed || packet == null || packet != flight || now < packet.deadline) return false;
        fail(); return true;
    }
    /** Stop new input immediately, but retain a known flight for bounded voluntary release. */
    synchronized void cancelPending() { active = false; pending.clear(); text.clear(); }
    synchronized boolean prepareFinalRelease(long now) {
        if (active || finalizing || failed || flight != null || now < 0) return false;
        // Final neutral has its own reservation path. Ordinary offer/release stay closed.
        pending.clear(); finalizing = true;
        pending.addFirst(new Packet(epoch, 0, 0, 0, 0, protocol, now, 0));
        addKeyReleases(now);
        return true;
    }
    /** Unsent letters are dropped. A press already sent keeps its release. */
    synchronized void dropText() { text.clear(); }
    /** A key or media press may be down on the receiver: sent without a confirmed release. */
    synchronized boolean keysMayBeHeld() {
        return keyDown || mediaDown || flight != null && flight.kind != MOUSE;
    }
    synchronized void fail() { active = finalizing = false; failed = true; pending.clear(); text.clear(); flight = null; }
    synchronized boolean failed() { return failed; }
    synchronized Packet flight() { return flight; }
    synchronized int pendingCount() { return pending.size(); }
}
