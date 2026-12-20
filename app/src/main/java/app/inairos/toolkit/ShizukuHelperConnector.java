package app.inairos.toolkit;

import android.content.ComponentName;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** One main-thread-owned attachment, with a single non-overlapping Binder worker. */
final class ShizukuHelperConnector {
    enum Phase { PEEK, DETACH, PROVIDER, BIND, ATTACH, READY }
    enum Failure { DEADLINE, UNAVAILABLE, PROVIDER, HANDSHAKE, DISCONNECTED }
    interface Transport {
        IBinder server();
        int sourceUid(IBinder server);
        boolean authorized(IBinder server);
        int peek(ServiceConnection callback) throws Exception;
        ShizukuManagerProviderProbe.Result provider();
        void bind(ServiceConnection callback) throws Exception;
        void detach(ServiceConnection callback) throws Exception;
        IPrivilegedService helper(IBinder binder);
        void configure(IPrivilegedService helper, IBinder server, BooleanSupplier current) throws Exception;
    }
    interface Listener {
        void progress(Phase phase);
        void ready(IPrivilegedService helper, IBinder server, int uid);
        void failed(Failure reason);
        void disconnected(IBinder helper);
        void idle();
        default void stalled() {}
    }
    private final Handler main;
    private final Executor worker;
    private final Transport transport;
    private final BooleanSupplier wanted;
    private final Listener listener;
    private final int version;
    private volatile Attempt attempt;
    // Only changed on main. A timed-out Binder call cannot be interrupted safely;
    // do not enqueue replacements behind it or allocate more workers.
    private boolean busy;
    private Attempt cleanup;
    private Runnable afterCleanup;
    private volatile boolean stalled;
    private final Runnable cleanupSlow = this::reportSlowCleanup;
    private void reportSlowCleanup() {
        if (busy && attempt == null) {
            stalled = true;
            listener.stalled();
        }
    }

    boolean stalled() { return stalled; }

    // 13.1.5 shares callback registrations by tag. An overlapping attach can lose its registration
    // to an old unbind. Park one already requested reconnect until cleanup finishes, without polling.
    boolean deferUntilIdle(Runnable reconnect) {
        requireMain();
        if (!busy || attempt != null) return false;
        afterCleanup = reconnect;
        return true;
    }

    private void idle() {
        main.removeCallbacks(cleanupSlow);
        stalled = false;
        Runnable pending = afterCleanup;
        afterCleanup = null;
        listener.idle();
        if (pending != null && !busy && attempt == null && wanted.getAsBoolean()) pending.run();
    }

    private Runnable timeout;
    private Runnable providerRetry;

    private static final class Attempt {
        final IBinder server;
        final long began = SystemClock.elapsedRealtime();
        volatile boolean cancelled;
        Phase phase;
        ServiceConnection callback;
        boolean registered, responseReceived;
        int providerPolls;
        IBinder pending;
        IPrivilegedService helper;
        Attempt(IBinder server) { this.server = server; }
    }
    private record Attached(IPrivilegedService helper, int uid) {}
    private interface Work<T> { T run() throws Exception; }

    ShizukuHelperConnector(Handler main, Executor worker, Transport transport,
            BooleanSupplier wanted, Listener listener, int version) {
        this.main=main; this.worker=worker; this.transport=transport;
        this.wanted=wanted; this.listener=listener; this.version=version;
    }
    private void requireMain() {
        if (Looper.myLooper()!=main.getLooper()) throw new IllegalStateException("Connection owner thread");
    }
    boolean start() {
        requireMain();
        if (attempt!=null || busy || cleanup!=null || !wanted.getAsBoolean()) return false;
        IBinder server=transport.server();
        if (server==null || !server.isBinderAlive()) return false;
        Attempt owner=new Attempt(server);
        attempt=owner;
        owner.callback=callback(owner);
        run(owner,Phase.PEEK,()->{
            if (!transport.authorized(owner.server)) throw new IllegalStateException("Source unavailable");
            if (!workerOwns(owner))throw new IllegalStateException("Request expired");
            owner.registered=true;
            return transport.peek(owner.callback);
        },actual->{
            owner.responseReceived=true;
            if (ShizukuHelperPolicy.versionMatches(actual,version)) {
                if (owner.pending!=null) attach(owner,owner.pending);
                else waitForHelper(owner);
            } else {
                // peek can register a callback even for an unready or older record.
                // Remove only that registration before requesting normal versioned startup.
                owner.pending=null;
                run(owner,Phase.DETACH,()->{transport.detach(owner.callback);return true;},ignored->{
                    owner.registered=false;
                    owner.callback=callback(owner);
                    owner.responseReceived=false;
                    checkProvider(owner);
                });
            }
        });
        return true;
    }
    private void checkProvider(Attempt owner){
        run(owner,Phase.PROVIDER,transport::provider,result->{
            if(result==ShizukuManagerProviderProbe.Result.UNAVAILABLE){fail(owner,Failure.PROVIDER);return;}
            if(result==ShizukuManagerProviderProbe.Result.WAITING){
                // Read-only bounded wait, never a second START or a helper process
                // while Manager is still receiving the server Binder.
                arm(owner,false);
                providerRetry=()->{providerRetry=null;if(owns(owner))checkProvider(owner);else if(attempt==owner)fail(owner,Failure.UNAVAILABLE);};
                long delay=Math.min(2000L,500L<<Math.min(owner.providerPolls++,2));
                main.postDelayed(providerRetry,delay);return;
            }
            run(owner,Phase.BIND,()->{
                            if (!transport.authorized(owner.server))
                                throw new IllegalStateException("Source unavailable");
                            if (!workerOwns(owner))throw new IllegalStateException("Request expired");
                            owner.registered=true;
                            transport.bind(owner.callback);
                            return true;
                        },bound->{
                            owner.responseReceived=true;
                            if (owner.pending!=null) attach(owner,owner.pending);
                            else waitForHelper(owner);
            });
        });
    }
    private ServiceConnection callback(Attempt owner) {
        return new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName name,IBinder binder) {
                main.post(()->{
                    if (!owns(owner) || owner.callback!=this
                            || (owner.phase!=Phase.PEEK && owner.phase!=Phase.BIND)
                            || owner.pending!=null) return;
                    if (binder==null) {fail(owner,Failure.HANDSHAKE);return;}
                    owner.pending=binder;
                    if (owner.responseReceived && !busy) attach(owner,binder);
                });
            }
            @Override public void onServiceDisconnected(ComponentName name) { disconnected(); }
            @Override public void onBindingDied(ComponentName name) { disconnected(); }
            @Override public void onNullBinding(ComponentName name) { disconnected(); }
            private void disconnected() {
                main.post(()->{
                    if (attempt!=owner || owner.cancelled || owner.callback!=this) return;
                    IBinder helper=owner.helper==null?null:owner.helper.asBinder();
                    boolean ready=owner.phase==Phase.READY;
                    cancel();
                    if (ready) listener.disconnected(helper);
                    else listener.failed(Failure.DISCONNECTED);
                });
            }
        };
    }
    private boolean owns(Attempt owner) {
        return attempt==owner && !owner.cancelled && wanted.getAsBoolean()
                && transport.server()==owner.server && owner.server.isBinderAlive()
                && ShizukuHelperPolicy.current(owner.began,SystemClock.elapsedRealtime());
    }
    private boolean workerOwns(Attempt owner) {
        return attempt==owner && !owner.cancelled && owner.server.isBinderAlive()
                && ShizukuHelperPolicy.current(owner.began,SystemClock.elapsedRealtime());
    }
    private void waitForHelper(Attempt owner) {
        if (!owns(owner)) { fail(owner,Failure.UNAVAILABLE);return; }
        owner.phase=Phase.BIND;
        arm(owner,true);
        listener.progress(Phase.BIND);
    }
    private void attach(Attempt owner,IBinder binder) {
        if (!owns(owner)) { fail(owner,Failure.UNAVAILABLE);return; }
        run(owner,Phase.ATTACH,()->{
            if (!binder.isBinderAlive() || !transport.authorized(owner.server))
                throw new IllegalStateException("Attachment unavailable");
            IPrivilegedService candidate=transport.helper(binder);
            if (candidate==null || !ShizukuHelperPolicy.versionMatches(candidate.getHelperVersion(),version))
                throw new IllegalStateException("Helper version mismatch");
            int uid=candidate.getRemoteUid();
            if ((uid!=0 && uid!=2000) || uid!=transport.sourceUid(owner.server))
                throw new IllegalStateException("Helper identity mismatch");
            if (!workerOwns(owner)) throw new IllegalStateException("Attachment expired");
            transport.configure(candidate,owner.server,()->workerOwns(owner));
            return new Attached(candidate,uid);
        },attached->{
            if (!attached.helper().asBinder().isBinderAlive()) {fail(owner,Failure.HANDSHAKE);return;}
            disarm();
            owner.helper=attached.helper();
            owner.phase=Phase.READY;
            listener.ready(attached.helper(),owner.server,attached.uid());
        });
    }
    private <T> void run(Attempt owner,Phase phase,Work<T> work,Consumer<T> complete) {
        if (!owns(owner) || busy) {fail(owner,Failure.UNAVAILABLE);return;}
        boolean changed=owner.phase!=phase;owner.phase=phase;
        busy=true;
        arm(owner,false);
        if(changed)listener.progress(phase);
        worker.execute(()->{
            T result=null;
            boolean ok=false;
            try { if (workerOwns(owner)) {result=work.run();ok=true;} }
            catch (Exception unavailable) { /* Fixed failure enums only, no remote values. */ }
            final T value=result;
            final boolean success=ok;
            main.post(()->{
                busy=false;
                if (!owns(owner)) {
                    if (attempt==owner) fail(owner,Failure.UNAVAILABLE);
                    drainCleanup();
                    return;
                }
                disarm();
                if (!success) {fail(owner,phase==Phase.ATTACH?Failure.HANDSHAKE:Failure.UNAVAILABLE);return;}
                complete.accept(value);
            });
        });
    }
    private void arm(Attempt owner,boolean waitingForHelper) {
        disarm();
        long delay=ShizukuHelperPolicy.delay(owner.began,SystemClock.elapsedRealtime(),waitingForHelper);
        timeout=()->{if(attempt==owner)fail(owner,Failure.DEADLINE);};
        main.postDelayed(timeout,delay);
    }
    private void disarm() {
        if(timeout!=null)main.removeCallbacks(timeout);
        timeout=null;
    }
    private void fail(Attempt owner,Failure reason) {
        if (attempt!=owner) return;
        cancel();
        if (reason == Failure.DEADLINE && busy) stalled = true;
        listener.failed(reason);
    }
    /** A new server can arrive before Android delivers the previous server's death callback. */
    boolean obsoleteSource(boolean authorized) {
        requireMain();
        return attempt!=null && (!authorized || attempt.server!=transport.server());
    }

    void cancelPending() {
        requireMain();
        afterCleanup=null;
        if(attempt!=null && attempt.phase!=Phase.READY)cancel();
    }
    void cancel() {
        requireMain();
        afterCleanup=null;
        Attempt old=attempt;
        attempt=null;
        disarm();
        if(providerRetry!=null)main.removeCallbacks(providerRetry);
        providerRetry=null;
        if(old!=null) {
            old.cancelled=true;
            cleanup=old;
            main.removeCallbacks(cleanupSlow);
            main.postDelayed(cleanupSlow,ShizukuHelperPolicy.CALL_TIMEOUT_MS);
        }
        drainCleanup();
    }
    private void drainCleanup() {
        if (busy) return;
        Attempt old=cleanup;
        cleanup=null;
        if (old == null) return;
        if (!old.registered) { idle(); return; }
        busy=true;
        worker.execute(()->{
            try {transport.detach(old.callback);}
            catch(Exception unavailable) { /* No remote destruction, even on timeout. */ }
            main.post(()->{busy=false;idle();});
        });
    }
}
