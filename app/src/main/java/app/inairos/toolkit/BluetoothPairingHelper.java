package app.inairos.toolkit;

import java.util.ArrayDeque;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/** Memory-only authority gate. Bluetooth and callback IPC never hold it. */
final class BluetoothPairingHelper implements AutoCloseable {
    interface Owner {
        boolean current(Object owner); // Memory-only predicate, never IPC.
        void event(Object owner,BluetoothPairingEvent event);
    }
    interface Observer {
        void request(String address,String label,int variant,int key);
        void ended(String address,int reason);
    }
    interface Platform extends AutoCloseable {
        int prepare(Observer observer);
        default boolean interactionAllowed(){return false;}
        boolean bonding(String address);
        boolean confirm(String address,boolean accept);
        void close();
    }
    interface Factory { Platform create(); }

    private final Object gate=new Object();
    private final Owner owner;
    private final Factory factory;
    private final LongSupplier clock;
    private final AtomicLong tokens=new AtomicLong();
    private final ThreadPoolExecutor worker=executor("PodPairing");
    private final ThreadPoolExecutor callbacks=executor("PodPairingEvents");
    private final ScheduledThreadPoolExecutor timer=new ScheduledThreadPoolExecutor(1,
            r->{Thread t=new Thread(r,"PodPairingDeadline");t.setDaemon(true);return t;});
    // Only worker creates platforms; it drains retirement before creating another one.
    private final ArrayDeque<Platform> retired=new ArrayDeque<>();
    private Session current,notificationOwner;
    private boolean closed;

    private static ThreadPoolExecutor executor(String name) {
        return new ThreadPoolExecutor(1,1,0L,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(16),
                r->{Thread t=new Thread(r,name);t.setDaemon(true);return t;});
    }
    private static final class Session {
        final Object owner;
        final BluetoothPairingPolicy policy;
        final AtomicLong received=new AtomicLong();
        final java.util.concurrent.atomic.AtomicInteger routeBudget=new java.util.concurrent.atomic.AtomicInteger(40);
        long applied,latestObservation,appliedObservation;
        boolean guardPending;
        Platform platform;
        ScheduledFuture<?> timeout,guard;
        Session(Object owner,BluetoothPairingPolicy policy){this.owner=owner;this.policy=policy;}
    }
    BluetoothPairingHelper(Owner owner,Factory factory,LongSupplier clock) {
        this.owner=owner;this.factory=factory;this.clock=clock;timer.setRemoveOnCancelPolicy(true);
    }
    void begin(Object callback,long operation,long deadline) {
        synchronized(gate) {
            if(closed||callback==null||!owner.current(callback)||operation<=0)return;
            if(current!=null&&current.owner==callback&&current.policy.operation==operation)return;
            long now=clock.getAsLong();
            if(!BluetoothPairingPolicy.validDeadline(deadline,now))return;
            revokeLocked(BluetoothPairingEvent.CANCELLED,false);
            Session next=new Session(callback,new BluetoothPairingPolicy(operation,deadline,now,tokens::incrementAndGet));
            current=next;notificationOwner=next;scheduleExpiry(next);
            enqueue(next,()->prepare(next));
        }
    }
    void bind(Object callback,long operation,long epoch,String address,long deadline) {
        Session diagnostic=null;int disposition=1,kind=0;boolean peer=false,radio=false;
        try {
            synchronized(gate) {
                diagnostic=current;
                Session s=find(callback,operation);if(s==null)return;
                BluetoothPairingEvent event=s.policy.bind(epoch,address,deadline,clock.getAsLong());
                peer=s.policy.peer()!=null;radio=s.policy.radioEpoch()!=0;kind=event==null?0:event.event;
                if(!s.policy.active()) {disposition=2;finishLocked(s,event);return;}
                disposition=3;scheduleExpiry(s);
                if(event!=null&&event.isChallenge()) {
                    long request=s.applied;
                    enqueue(s,()->publishBound(s,event,request));
                } else emitLocked(s,event);
            }
        } finally {traceRoute(diagnostic,"bind",disposition,peer,radio,kind);}
    }
    /** Authenticated app relay. The IPC owner validates the caller before reaching this gate. */
    void observe(Object callback,long operation,long epoch,long observationId,String address,String label,
            int variant,int key,long deadline) {
        synchronized(gate) {
            Session s=find(callback,operation);
            long now=clock.getAsLong();
            if(s==null||epoch<=0||epoch!=s.policy.radioEpoch()||observationId<=s.latestObservation
                    ||!BluetoothPairingPolicy.validDeadline(deadline,now)||deadline>s.policy.deadline()
                    ||!BluetoothPairingEvent.validAddress(address)||label==null
                    ||label.length()>BluetoothPairingEvent.MAX_LABEL||!label.equals(BluetoothPairingEvent.cleanLabel(label))
                    ||!BluetoothPairingEvent.supported(variant,key)||s.policy.otherPeer(address))return;
            s.latestObservation=observationId;
            // The lease may only shrink. Discard any old prompt returned by bind.
            s.policy.bind(epoch,null,deadline,now);scheduleExpiry(s);
            receiveLocked(s,observationId,address,label,variant,key);
        }
    }
    private void receiveLocked(Session s,long observationId,String address,String label,int variant,int key) {
        if(!valid(s)||s.policy.otherPeer(address))return;
        long version=s.received.incrementAndGet(); // Invalidates responses before the worker can run.
        enqueue(s,()->applyObservation(s,version,observationId,address,label,variant,key));
    }
    private void applyObservation(Session s,long version,long observationId,String address,String label,int variant,int key) {
        final Platform platform;
        synchronized(gate) {
            if(!valid(s)||version!=s.received.get()||s.platform==null)return;
            platform=s.platform;
        }
        boolean allowed=nativeInteraction(platform);
        boolean bonding=allowed&&nativeBonding(platform,address);
        synchronized(gate) {
            if(!valid(s)||version!=s.received.get())return;
            if(!allowed){finishLocked(s,s.policy.end(BluetoothPairingEvent.OWNER_LOST));return;}
            // A request that has only just arrived and is not bonding means Android skipped its bonding
            // state (it still thinks an older pairing is in progress); say so instead of "finished".
            if(!bonding){finishLocked(s,s.policy.end(BluetoothPairingEvent.NOT_BONDING));return;}
            s.applied=version;s.appliedObservation=observationId;
            emitLocked(s,s.policy.observe(address,label,variant,key,clock.getAsLong()));
        }
    }
    private void publishBound(Session s,BluetoothPairingEvent event,long request) {
        final Platform platform;
        synchronized(gate) {
            if(!valid(s)||s.received.get()!=request||s.applied!=request||s.platform==null)return;
            platform=s.platform;
        }
        boolean allowed=nativeInteraction(platform);
        boolean bonding=allowed&&nativeBonding(platform,event.address);
        synchronized(gate) {
            if(!valid(s)||s.received.get()!=request||s.applied!=request)return;
            if(!allowed){finishLocked(s,s.policy.end(BluetoothPairingEvent.OWNER_LOST));return;}
            if(!bonding){finishLocked(s,s.policy.end(BluetoothPairingEvent.BOND_FINISHED));return;}
            emitLocked(s,event);
        }
    }
    private static boolean nativeInteraction(Platform platform) {
        try{return platform.interactionAllowed();}catch(RuntimeException|LinkageError unavailable){return false;}
    }
    private static boolean nativeBonding(Platform platform,String address) {
        try{return platform.bonding(address);}catch(RuntimeException|LinkageError unavailable){return false;}
    }
    void respond(Object callback,long operation,long challenge,boolean accept) {
        synchronized(gate) {
            Session s=find(callback,operation);if(s==null||challenge<=0)return;
            enqueue(s,()->submit(s,challenge,accept));
        }
    }
    private void submit(Session s,long token,boolean accept) {
        final Platform platform;final String peer;final long request;
        synchronized(gate) {
            if(!valid(s)||s.platform==null||s.received.get()!=s.applied||!s.policy.canRespond(token,clock.getAsLong()))return;
            platform=s.platform;peer=s.policy.peer();request=s.applied;
        }
        final boolean bonding;
        final boolean allowed=nativeInteraction(platform);
        try {bonding=allowed&&platform.bonding(peer);}
        catch(RuntimeException|LinkageError unavailable) {
            synchronized(gate){if(requestCurrent(s,token,request))finishLocked(s,s.policy.end(BluetoothPairingEvent.SUBMISSION_UNKNOWN));}
            return;
        }
        final BluetoothPairingEvent admitted;
        synchronized(gate) {
            // Revocation or a new request during the read prevents the mutation.
            if(!requestCurrent(s,token,request))return;
            if(!allowed){finishLocked(s,s.policy.end(BluetoothPairingEvent.OWNER_LOST));return;}
            if(!bonding){finishLocked(s,s.policy.end(BluetoothPairingEvent.BOND_FINISHED));return;}
            admitted=s.policy.consume(token,clock.getAsLong());if(admitted==null)return;
        }
        // Admission linearizes at token consumption above. A later cancellation cannot
        // roll back this one explicit in-flight call, but never waits for it or retries it.
        int failure=BluetoothPairingEvent.NONE;
        try{if(!platform.confirm(peer,accept))failure=BluetoothPairingEvent.SUBMISSION_REJECTED;}
        catch(RuntimeException|LinkageError unavailable){failure=BluetoothPairingEvent.SUBMISSION_UNKNOWN;}
        synchronized(gate) {
            if(!valid(s)||s.received.get()!=request||!s.policy.consumed(token))return;
            if(failure==BluetoothPairingEvent.NONE)emitLocked(s,admitted);
            else finishLocked(s,s.policy.submissionFailure(failure));
        }
    }
    private boolean requestCurrent(Session s,long token,long request) {
        return valid(s)&&s.received.get()==request&&s.applied==request&&s.policy.canRespond(token,clock.getAsLong());
    }
    void end(Object callback,long operation) {
        synchronized(gate) {
            if(notificationOwner!=null&&notificationOwner.owner==callback&&notificationOwner.policy.operation==operation)
                notificationOwner=null;
            if(current!=null&&current.owner==callback&&current.policy.operation==operation)
                revokeLocked(BluetoothPairingEvent.CANCELLED,false);
        }
    }
    void ownerLost(){synchronized(gate){notificationOwner=null;revokeLocked(BluetoothPairingEvent.OWNER_LOST,false);}}
    private Session find(Object callback,long operation) {
        return current!=null&&current.owner==callback&&current.policy.operation==operation&&valid(current)?current:null;
    }
    private boolean valid(Session s){return !closed&&current==s&&owner.current(s.owner);}
    private void prepare(Session s) {
        synchronized(gate){if(!valid(s))return;}
        try {
            Platform platform=factory.create();
            synchronized(gate) {
                if(!valid(s)){retired.addLast(platform);return;}
                s.platform=platform;
            }
            int reason=platform.prepare(new Observer(){
                public void request(String address,String label,int variant,int key) {
                    synchronized(gate){receiveLocked(s,0,address,label,variant,key);}
                }
                public void ended(String address,int reason) {
                    int disposition=1;
                    try {
                        synchronized(gate) {
                            if(valid(s)&&(address==null||address.equals(s.policy.peer())||address.equals(s.policy.requestPeer()))) {
                                disposition=2;revokeLocked(reason,true);
                            }
                        }
                    } finally {traceRoute(s,"ended",disposition,false,false,0);}
                }
            });
            if(reason==BluetoothPairingEvent.NONE&&!nativeInteraction(platform))reason=BluetoothPairingEvent.OWNER_LOST;
            synchronized(gate) {
                if(!valid(s))return;
                if(reason!=BluetoothPairingEvent.NONE)finishLocked(s,s.policy.unavailable(reason));
                else {emitLocked(s,s.policy.ready(clock.getAsLong()));scheduleGuard(s);}
            }
        } catch(RuntimeException unavailable) {
            synchronized(gate) {if(valid(s))finishLocked(s,s.policy.unavailable(BluetoothPairingEvent.CAPABILITY));}
        }
    }
    private void scheduleGuard(Session s) {
        s.guard=timer.scheduleWithFixedDelay(()->{
            synchronized(gate) {
                if(!valid(s)||s.guardPending)return;
                s.guardPending=true;
                enqueue(s,()->checkGuard(s));
            }
        },500,500,TimeUnit.MILLISECONDS);
    }
    private void checkGuard(Session s) {
        final Platform platform;
        synchronized(gate){if(!valid(s))return;platform=s.platform;}
        boolean allowed=platform!=null&&nativeInteraction(platform);
        synchronized(gate) {
            s.guardPending=false;
            if(valid(s)&&!allowed)finishLocked(s,s.policy.end(BluetoothPairingEvent.OWNER_LOST));
        }
    }
    private void scheduleExpiry(Session s) {
        if(s.timeout!=null)s.timeout.cancel(false);
        s.timeout=timer.schedule(()->{synchronized(gate){if(current==s)revokeLocked(BluetoothPairingEvent.EXPIRED,true);}},
                Math.max(1,s.policy.deadline()-clock.getAsLong()),TimeUnit.MILLISECONDS);
    }
    private void emitLocked(Session s,BluetoothPairingEvent source) {
        if(source==null||closed||notificationOwner!=s)return;
        boolean sourcePrompt=source.event==BluetoothPairingEvent.CHALLENGE||source.event==BluetoothPairingEvent.SUBMITTED;
        if(sourcePrompt&&s.applied!=s.received.get())return;
        final BluetoothPairingEvent event=sourcePrompt&&s.appliedObservation>0
                ?BluetoothPairingEvent.withObservation(source,s.appliedObservation):source;
        long request=s.applied;
        boolean prompt=event.event==BluetoothPairingEvent.CHALLENGE||event.event==BluetoothPairingEvent.SUBMITTED;
        boolean terminal=event.event==BluetoothPairingEvent.UNAVAILABLE||event.event==BluetoothPairingEvent.CLEARED;
        try {
            callbacks.execute(()->{
                int disposition=1;
                try {
                    synchronized(gate) {
                        if(closed||notificationOwner!=s||!owner.current(s.owner)
                                ||!terminal&&!valid(s)||prompt&&s.received.get()!=request)return;
                    }
                    disposition=2;
                    try{owner.event(s.owner,event);}catch(RuntimeException lost){
                        disposition=3;
                        synchronized(gate){if(notificationOwner==s){notificationOwner=null;if(current==s)revokeLocked(BluetoothPairingEvent.OWNER_LOST,false);}}
                    }
                } finally {traceRoute(s,"delivery",disposition,false,false,event.event);}
            });
        }catch(java.util.concurrent.RejectedExecutionException full){
            notificationOwner=null;callbacks.getQueue().clear();revokeLocked(BluetoothPairingEvent.BUSY,false);
        }
    }
    private static void traceRoute(Session session, String stage, int disposition, boolean peer, boolean radio, int event) {
        if (!BuildConfig.DIAGNOSTICS || session == null) return;
        try {
            if (session.routeBudget.getAndUpdate(value -> value > 0 ? value - 1 : 0) <= 0) return;
            int safeDisposition = disposition >= 1 && disposition <= 3 ? disposition : 0;
            int safeEvent = event >= 0 && event <= 5 ? event : 0;
            android.util.Log.i("INAIRBtPairing", "helper stage=" + stage + " disposition=" + safeDisposition
                    + " peer=" + peer + " radio=" + radio + " event=" + safeEvent);
        } catch (RuntimeException ignored) {} // Called after the authority gate is released.
    }
    private void enqueue(Session s,Runnable action) {
        synchronized(gate) {
            if(!valid(s))return;
            try {worker.execute(()->{
                drainRetired();
                try{boolean live;synchronized(gate){live=valid(s);}if(live)action.run();}
                finally{drainRetired();}
            });}catch(java.util.concurrent.RejectedExecutionException full){revokeLocked(BluetoothPairingEvent.BUSY,true);}
        }
    }
    private void finishLocked(Session s,BluetoothPairingEvent event) {
        if(current!=s)return;
        retireLocked(s);emitLocked(s,event);
    }
    private void revokeLocked(int reason,boolean notify) {
        Session old=current;if(old==null)return;
        BluetoothPairingEvent event=old.policy.end(reason);
        retireLocked(old);
        if(notify)emitLocked(old,event);else if(notificationOwner==old)notificationOwner=null;
    }
    private void retireLocked(Session s) {
        current=null; // Immediate cutoff; no native call or callback occurs under this lock.
        if(s.timeout!=null)s.timeout.cancel(false);
        if(s.guard!=null)s.guard.cancel(false);
        if(s.platform!=null){retired.addLast(s.platform);s.platform=null;}
        // All queued platform tasks belong to the revoked operation. Resources are kept
        // separately, so clearing obsolete work cannot discard mandatory cleanup.
        worker.getQueue().clear();
        try{worker.execute(this::drainRetired);}catch(java.util.concurrent.RejectedExecutionException closedWorker){
            // close() shuts down only after retirement is queued. An active task also
            // drains in finally; lifecycle callers never perform native cleanup.
        }
    }
    private void drainRetired() {
        for(;;) {
            Platform platform;synchronized(gate){platform=retired.pollFirst();}
            if(platform==null)return;
            try{platform.close();}catch(RuntimeException ignored){}
        }
    }
    @Override public void close() {
        synchronized(gate){if(closed)return;notificationOwner=null;revokeLocked(BluetoothPairingEvent.OWNER_LOST,false);closed=true;}
        timer.shutdownNow();worker.shutdown();callbacks.getQueue().clear();callbacks.shutdown();
    }
}
