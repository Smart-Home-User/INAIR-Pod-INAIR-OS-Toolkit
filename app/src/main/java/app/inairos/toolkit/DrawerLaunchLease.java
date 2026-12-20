package app.inairos.toolkit;

import android.os.ParcelFileDescriptor;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;
import java.io.IOException;

/** An empty pipe signals cancellation when its drawer closes or the app process dies. No payload is read. */
final class DrawerLaunchLease implements AutoCloseable {
    private final ParcelFileDescriptor[] ends;
    DrawerLaunchLease() throws IOException { ends = ParcelFileDescriptor.createPipe(); }
    ParcelFileDescriptor reader() { return ends[0]; }
    @Override public void close() {
        for (ParcelFileDescriptor end : ends) {
            try { end.close(); } catch (IOException ignored) {}
        }
    }
    static boolean isReader(ParcelFileDescriptor p) {
        try {
            return p != null && OsConstants.S_ISFIFO(Os.fstat(p.getFileDescriptor()).st_mode)
                    && (android.os.Build.VERSION.SDK_INT < 30
                    || (Os.fcntlInt(p.getFileDescriptor(), OsConstants.F_GETFL, 0) & OsConstants.O_ACCMODE)
                    == OsConstants.O_RDONLY);
        } catch (android.system.ErrnoException | RuntimeException invalid) { return false; }
    }
    static boolean active(ParcelFileDescriptor p) {
        try {
            StructPollfd probe = new StructPollfd();
            probe.fd = p.getFileDescriptor();
            probe.events = (short) (OsConstants.POLLIN | OsConstants.POLLOUT);
            return Os.poll(new StructPollfd[]{probe}, 0) == 0;
        } catch (android.system.ErrnoException | RuntimeException lost) { return false; }
    }
}
