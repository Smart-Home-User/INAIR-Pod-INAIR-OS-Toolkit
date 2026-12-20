package app.inairos.toolkit;

import android.os.SystemClock;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;
import android.util.Log;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Touch is observed only. Button ownership is limited to the held center shortcut. */
final class StandbyShortcutMonitor implements AutoCloseable {
    private volatile boolean closed;
    private final Runnable requestStart;
    private final RawPodInputController.KeyForwarder forwarder;
    private final java.util.function.IntConsumer releaseHint;
    private final java.util.function.IntConsumer progress;
    private java.io.FileDescriptor primary, secondary;
    private boolean ownsButtons;
    StandbyShortcutMonitor(Runnable requestStart, RawPodInputController.KeyForwarder forwarder,
            java.util.function.IntConsumer releaseHint, java.util.function.IntConsumer progress) {
        this.requestStart = requestStart; this.forwarder = forwarder; this.releaseHint = releaseHint;
        this.progress = progress;
    }
    void start() {
        Thread thread = new Thread(this::read, "Toolkit-standby-shortcut");
        thread.setDaemon(true); thread.start();
    }
    @Override public synchronized void close() { closed = true; releaseButtons(); }
    private synchronized boolean reserveButtons(StructPollfd[] fds) {
        if (closed) return false;
        if (ownsButtons) return true;
        primary = fds[1].fd; secondary = fds[2].fd;
        if (!NativeInputGrab.setExclusive(primary, true)) return false;
        if (!NativeInputGrab.setExclusive(secondary, true)) {
            NativeInputGrab.setExclusive(primary, false); return false;
        }
        ownsButtons = true;
        Log.i("INAIRStandby", "Center held: Volume reserved for service start");
        return true;
    }
    private synchronized boolean ownsButtons() { return ownsButtons; }
    private synchronized void releaseButtons() {
        if (!ownsButtons) return;
        NativeInputGrab.setExclusive(primary, false);
        NativeInputGrab.setExclusive(secondary, false);
        ownsButtons = false;
    }
    private void read() {
        StructPollfd[] fds = new StructPollfd[3];
        try {
            String[] paths = {"/dev/input/event4", "/dev/input/event2", "/dev/input/event0"};
            for (int i = 0; i < fds.length; i++) {
                fds[i] = new StructPollfd();
                fds[i].fd = Os.open(paths[i], OsConstants.O_RDONLY | OsConstants.O_NONBLOCK, 0);
                fds[i].events = (short) OsConstants.POLLIN;
            }
            StandbyChord chord = new StandbyChord();
            boolean[] contacts = new boolean[5];
            boolean[] held = new boolean[768];
            boolean centerHeld = false;
            int lastHint = 0;
            int lastProgress = -1;
            int[] x = new int[5], y = new int[5];
            java.util.Arrays.fill(x, -1000); java.util.Arrays.fill(y, -1000);
            int slot = 0;
            int size = android.os.Process.is64Bit() ? 24 : 16;
            byte[] bytes = new byte[size * 64];
            Log.i("INAIRStandby", "Start shortcut listening; buttons native until center is held");
            while (!closed) {
                Os.poll(fds, chord.waitMillis());
                for (int i = 0; i < fds.length && !closed; i++) {
                    if ((fds[i].revents & (OsConstants.POLLERR | OsConstants.POLLHUP | OsConstants.POLLNVAL)) != 0)
                        throw new java.io.IOException("Input device unavailable");
                    if ((fds[i].revents & OsConstants.POLLIN) == 0) continue;
                    int count = Os.read(fds[i].fd, bytes, 0, bytes.length);
                    if (count <= 0 || count % size != 0) throw new java.io.IOException("Incomplete input event");
                    ByteBuffer b = ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder());
                    for (int offset = 0; offset < count && !closed; offset += size) {
                        int type = b.getShort(offset + size - 8) & 65535;
                        int code = b.getShort(offset + size - 6) & 65535;
                        int value = b.getInt(offset + size - 4);
                        if (type == 0 && code == 3) throw new java.io.IOException("Input events dropped");
                        long now = SystemClock.elapsedRealtime();
                        if (i == 0 && type == 3) {
                            if (code == 47) slot = value;
                            if (slot >= 0 && slot < contacts.length) {
                                if (code == 57) {
                                    contacts[slot] = value >= 0;
                                    if (value >= 0) { x[slot] = -1000; y[slot] = -1000; }
                                }
                                if (code == 53) x[slot] = value;
                                if (code == 54) y[slot] = value;
                            }
                        }
                        if (i == 0 && type == 0 && code == 0) {
                            int n = 0, selected = 0;
                            for (int j = 0; j < contacts.length; j++) if (contacts[j]) { n++; selected = j; }
                            double dx = x[selected] - 206, dy = y[selected] - 206;
                            centerHeld = n == 1 && dx * dx + dy * dy <= (centerHeld ? 126 * 126 : 96 * 96);
                            boolean anyKey = false;
                            for (boolean key : held) anyKey |= key;
                            if (centerHeld && !ownsButtons() && !anyKey && !reserveButtons(fds))
                                throw new java.io.IOException("Unable to reserve shortcut keys");
                            chord.touch(centerHeld && ownsButtons());
                        }
                        if (type == 1 && i != 0) {
                            if (code >= 0 && code < held.length) held[code] = value != 0;
                            if (ownsButtons()) {
                                if ((i == 1 && code == 115) || (i == 2 && code == 114))
                                    chord.key(code == 115, value, now);
                                else forwarder.forward(code, value);
                            }
                        }
                    }
                }
                boolean touching = false;
                for (boolean contact : contacts) touching |= contact;
                boolean start = !closed && chord.poll(SystemClock.elapsedRealtime(), touching);
                int hint = chord.releaseMask(touching);
                int step = chord.progressStep(SystemClock.elapsedRealtime());
                if (!closed && step != lastProgress) {
                    lastProgress = step;
                    // Ready-to-start instructions replace the timer; only cancellation hides it.
                    if (step >= 0 || (hint == 0 && !start)) progress.accept(step);
                }
                if (!closed && hint != lastHint) {
                    lastHint = hint;
                    if (hint != 0) releaseHint.accept(hint);
                }
                boolean anyKey = false;
                for (boolean key : held) anyKey |= key;
                if (!centerHeld && !anyKey) releaseButtons();
                if (start) { releaseButtons(); requestStart.run(); }
            }
        } catch (Exception failure) {
            if (!closed) Log.w("INAIRStandby", "Start shortcut unavailable; use the app", failure);
        } finally {
            releaseButtons();
            for (StructPollfd fd : fds) if (fd != null && fd.fd != null)
                try { Os.close(fd.fd); } catch (Exception ignored) {}
        }
    }
}
