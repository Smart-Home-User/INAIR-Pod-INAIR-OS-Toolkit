package app.inairos.toolkit;

import java.io.OutputStream;
import java.io.IOException;
import java.util.Locale;
import java.util.function.LongSupplier;

/** One foreground catalog request. The worker counts bytes, the UI samples at a bounded rate. */
final class IrCatalogProgress {
    record Reading(int percent, String amount, String status) {}
    private final boolean download;
    private final LongSupplier clock;
    private final long start;
    private volatile long lastData;
    private volatile int received;
    private volatile boolean verified;

    IrCatalogProgress(boolean download, LongSupplier clock) {
        this.download = download;
        this.clock = clock;
        start = clock.getAsLong();
    }

    IrExtStore.Fetch counting(IrExtStore.Fetch source) {
        return (url, offset, length, out, live) -> source.copy(url, offset, length, new OutputStream() {
            @Override public void write(int b) throws IOException {
                out.write(b);
                count(1);
            }
            @Override public void write(byte[] bytes, int first, int n) throws IOException {
                out.write(bytes, first, n);
                if (n > 0) count(n);
            }
            private void count(int n) {
                lastData = clock.getAsLong();
                received += n;
            }
        }, live);
    }

    void verified() { verified = true; }

    Reading read() {
        long now = clock.getAsLong();
        long elapsed = Math.max(0L, now - start);
        String waited = elapsed / 1000 + " s elapsed";
        if (!download) return new Reading(-1, "Contacting GitHub", waited);
        if (verified) return new Reading(100, IrExtStore.DISPLAY_SIZE + " verified", "Preparing catalog…");
        int bytes = received;
        int total = IrExtStore.SIZE;
        int percent = Math.min(99, (int) (100L * bytes / total));
        String amount = String.format(Locale.ROOT, "%.2f of %s", bytes / 1000000.0, IrExtStore.DISPLAY_SIZE);
        String status;
        if (bytes == total) status = "Verifying catalog…";
        else if (bytes == 0) status = "Connecting · " + waited;
        else if (now - lastData >= 2500L) status = "Waiting for data · " + waited;
        else if (elapsed < 1000L || bytes < 32768) status = "Estimating time…";
        else {
            long seconds = (long) Math.ceil((total - bytes) * (double) elapsed / bytes / 1000.0);
            status = seconds > 60 ? "Over a minute left" : "About " + Math.max(1L, seconds) + " s left";
        }
        return new Reading(percent, amount, status);
    }
}
