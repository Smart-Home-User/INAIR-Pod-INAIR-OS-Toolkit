package app.inairos.toolkit;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Debug-only numeric connection stages. One writer retains two bounded app-private snapshots. */
final class BluetoothMouseTrace {
    private static final int MAX_ROWS = 160, TERMINAL_ROWS = 32, MAX_FILE_BYTES = 32_768;
    private static final long MAX_DURATION_MS = 180_000;
    private static final int PAIR_DIAGNOSTIC_ROWS = 48;
    // File rows contain these indices. Arbitrary strings never enter the snapshots.
    private static final String[] EVENTS = {
        "request", "reconcile", "radio_owner", "server_open_begin", "server_open_end",
        "setup_exception", "advertise_callback", "advertise_failed", "service_callback",
        "service_added", "pairing-cached-bond", "advertising-initialized", "subscription_deadline",
        "subscription-timeout", "phy-request", "ready", "close_begin", "cleanup_begin",
        "server_close_begin", "server_close_end", "cleanup_end", "failure_ingress", "fail",
        "service_add_begin", "service_add_end", "advertise_begin", "advertise_return",
        "advertise_stop_begin", "advertise_stop_end", "state", "connection", "attribute_read",
        "attribute_write", "le_factory", "le_factory_unavailable", "le_factory_failed",
        "interest_begin", "interest_return", "interest_acknowledged", "connection_ingress",
        "connection_rejected", "subscription_ingress", "phy_ingress", "connection_cancel_begin",
        "connection_cancel_end", "peer_match", "pair_bonded", "pairing_diagnostic",
        "link_wait_begin", "link_wait_end", "reconnect_begin", "reconnect_return"
    };
    private static Store processStore;
    private static final List<String> TERMINAL_EVENTS = Arrays.asList(
            "close_begin", "cleanup_begin", "server_close_begin", "server_close_end",
            "cleanup_end", "failure_ingress", "fail", "state",
            "connection_cancel_begin", "connection_cancel_end", "pair_bonded",
            "link_wait_begin", "link_wait_end");

    private final Store store;
    private final long id, epoch, started;
    private final int version;
    private final boolean pairing;
    private final List<long[]> rows = new ArrayList<>();
    private boolean saturated, expired;
    private int ordinaryRows, terminalRows, diagnosticRows;

    private BluetoothMouseTrace(Store store, long id, long epoch, boolean pairing, int version, long now) {
        this.store = store;
        this.id = id;
        this.epoch = epoch;
        this.pairing = pairing;
        this.version = version;
        this.started = now;
    }

    static synchronized BluetoothMouseTrace start(File files, long epoch, boolean pairing, int version, long now) {
        if (files == null) return null;
        Path directory = files.toPath().resolve("bluetooth-diagnostics").toAbsolutePath();
        if (processStore == null) processStore = new Store(directory);
        if (!processStore.directory.equals(directory)) return null;
        return processStore.begin(epoch, pairing, version, now);
    }

    static void record(BluetoothMouseTrace trace, String event, long epoch, int code, long value, long now, boolean terminal) {
        if (trace == null) return;
        for (int index = 0; index < EVENTS.length; index++) {
            if (EVENTS[index].equals(event)) {
                trace.store.add(trace, index, epoch, code, value, now, terminal && TERMINAL_EVENTS.contains(event));
                return;
            }
        }
    }

    private String json(long processToken, int writeFailures) {
        StringBuilder text = new StringBuilder("{\"schema\":1,\"version\":").append(version)
                .append(",\"process_token\":").append(processToken).append(",\"capture_id\":").append(id)
                .append(",\"epoch\":").append(epoch).append(",\"pairing\":").append(pairing)
                .append(",\"start_elapsed_ms\":").append(started)
                .append(",\"deadline_elapsed_ms\":").append(started + MAX_DURATION_MS)
                .append(",\"row_cap_reached\":").append(saturated).append(",\"expired\":").append(expired)
                .append(",\"ordinary_rows\":").append(ordinaryRows).append(",\"terminal_rows\":").append(terminalRows)
                .append(",\"write_failures\":").append(writeFailures).append(",\"rows\":[");
        for (int index = 0; index < rows.size(); index++) {
            if (index != 0) text.append(',');
            long[] row = rows.get(index);
            text.append('[').append(row[0]).append(',').append(row[1]).append(',').append(row[2])
                    .append(',').append(row[3]).append(',').append(row[4]).append(']');
        }
        return text.append("]}\n").toString();
    }

    private static final class Store {
        final Path directory;
        final long processToken = System.nanoTime();
        final ScheduledExecutorService writer = Executors.newSingleThreadScheduledExecutor(action -> {
            Thread thread = new Thread(action, "BluetoothMouseTrace");
            thread.setDaemon(true);
            return thread;
        });
        BluetoothMouseTrace current, previous;
        long nextId;
        int writeFailures;
        boolean pending;
        boolean firstWrite = true;

        Store(Path directory) { this.directory = directory; }

        synchronized BluetoothMouseTrace begin(long epoch, boolean pairing, int version, long now) {
            previous = current;
            current = new BluetoothMouseTrace(this, ++nextId, epoch, pairing, version, now);
            schedule();
            return current;
        }

        synchronized void add(BluetoothMouseTrace trace, int event, long epoch, int code, long value, long now, boolean terminal) {
            if (trace != current && trace != previous) return;
            if (now < trace.started) return;
            if (now - trace.started > MAX_DURATION_MS) {
                if (!trace.expired) { trace.expired = true; schedule(); }
                return;
            }
            boolean diagnostic = trace.pairing && EVENTS[event].equals("pairing_diagnostic");
            boolean full;
            if (terminal) {
                full = trace.terminalRows >= TERMINAL_ROWS;
            } else if (trace.pairing) {
                // Keep confirmation capacity available when ordinary Pair callbacks are noisy.
                full = diagnostic ? trace.diagnosticRows >= PAIR_DIAGNOSTIC_ROWS
                        : trace.ordinaryRows - trace.diagnosticRows >= MAX_ROWS - TERMINAL_ROWS - PAIR_DIAGNOSTIC_ROWS;
            } else {
                full = trace.ordinaryRows >= MAX_ROWS - TERMINAL_ROWS;
            }
            if (full) {
                // Saturation keeps callback work bounded even during repeated noise.
                if (!trace.saturated) { trace.saturated = true; schedule(); }
                return;
            }
            if (terminal) trace.terminalRows++;
            else {
                trace.ordinaryRows++;
                if (diagnostic) trace.diagnosticRows++;
            }
            trace.rows.add(new long[]{event, epoch, now, code, value});
            schedule();
        }

        private void schedule() {
            if (pending) return;
            pending = true;
            writer.schedule(this::flush, 50, TimeUnit.MILLISECONDS);
        }

        private void flush() {
            String latest, prior;
            synchronized (this) {
                pending = false;
                latest = current == null ? null : current.json(processToken, writeFailures);
                prior = previous == null ? null : previous.json(processToken, writeFailures);
            }
            try {
                Files.createDirectories(directory);
                if (firstWrite && prior == null && Files.isRegularFile(directory.resolve("current.json"))
                        && Files.size(directory.resolve("current.json")) <= MAX_FILE_BYTES) {
                    Files.move(directory.resolve("current.json"), directory.resolve("previous.json"),
                            StandardCopyOption.REPLACE_EXISTING);
                }
                firstWrite = false;
                if (prior != null) write("previous.json", prior);
                if (latest != null) write("current.json", latest);
            } catch (IOException | RuntimeException unavailable) {
                synchronized (this) { if (writeFailures < Integer.MAX_VALUE) writeFailures++; }
            }
        }

        private void write(String name, String text) throws IOException {
            byte[] data = text.getBytes(StandardCharsets.UTF_8);
            if (data.length > MAX_FILE_BYTES) throw new IOException("Trace size exceeded");
            Path temporary = directory.resolve(name + ".tmp");
            Path target = directory.resolve(name);
            Files.write(temporary, data);
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }
}
