package app.inairos.toolkit;

import android.os.Handler;
import android.os.IBinder;
import android.os.RemoteException;

/** Holds only the authenticated source Binder, never a key or a UI-window lease. */
final class GesturePrivilegeSource implements AutoCloseable {
    private final Handler main;
    private final Runnable lost;
    private final int uid;
    private IBinder source;
    private IBinder.DeathRecipient death;
    private boolean configured, shizuku;
    private long generation;

    GesturePrivilegeSource(Handler main, int uid, Runnable lost) {
        this.main=main; this.uid=uid; this.lost=lost;
    }
    synchronized boolean configure(boolean selectedShizuku, IBinder binder) {
        if(!selectedShizuku&&binder!=null)return false;
        if (!GesturePrivilegePolicy.sourceReady(uid,true,selectedShizuku,
                binder!=null && binder.isBinderAlive())) return false;
        close();
        shizuku=selectedShizuku;
        source=binder;
        long ticket=generation;
        if (selectedShizuku) {
            death=()->main.post(()->{
                synchronized (GesturePrivilegeSource.this) {
                    if (!configured || generation!=ticket || source!=binder) return;
                    configured=false;
                }
                lost.run();
            });
            try { binder.linkToDeath(death,0); }
            catch (RemoteException | RuntimeException unavailable) { close(); return false; }
            if (!binder.isBinderAlive()) { close(); return false; }
        }
        configured=true;
        return true;
    }
    synchronized boolean ready() {
        // No Binder transaction or process scan on the input handler.
        return GesturePrivilegePolicy.sourceReady(uid,configured,shizuku,
                source!=null && source.isBinderAlive());
    }
    synchronized boolean shizukuSelected() { return shizuku; }
    /** Shizuku's server Binder while it's configured and alive (never for Toolkit's own root helper), else null. */
    synchronized IBinder liveSource() {
        return configured && shizuku && source!=null && source.isBinderAlive() ? source : null;
    }
    synchronized long revision() { return generation; }
    @Override public synchronized void close() {
        ++generation;
        configured=false;
        if (source!=null && death!=null) {
            try { source.unlinkToDeath(death,0); } catch (RuntimeException ignored) { }
        }
        source=null; death=null;
    }
}
