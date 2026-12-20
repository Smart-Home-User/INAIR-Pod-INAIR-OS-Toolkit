package app.inairos.toolkit;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.SystemClock;
import android.os.Looper;
import android.util.Log;

import com.topjohnwu.superuser.ipc.RootService;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import rikka.shizuku.Shizuku;
import rikka.sui.Sui;

public final class PrivilegeBridge {
    private static final java.util.concurrent.atomic.AtomicLong podBluetoothFrameRevision =
            new java.util.concurrent.atomic.AtomicLong();

    static long nextPodBluetoothFrameRevision() {
        return podBluetoothFrameRevision.updateAndGet(Math::incrementExact);
    }

    void checkWidgetProvider(String pkg, long since, java.util.function.Consumer<String> result) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if (current == null) { main.post(() -> result.accept("unverified")); return; }
        new Thread(() -> {
            String status;
            try { status = current.checkWidgetProvider(pkg, since); }
            catch (Exception ignored) { status = "unverified"; }
            final String answer = status;
            main.post(() -> result.accept(answer));
        }, "WidgetCompatibility").start();
    }
    /**
     * Whether a widget app is running (1), not (0) or unknown (-1, e.g. no helper), on the main
     * thread. Used before adding a widget and while waiting for an app opened to load one.
     */
    void widgetAppProcessState(String pkg, java.util.function.IntConsumer result) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if (current == null) { main.post(() -> result.accept(WidgetAppProcess.UNKNOWN)); return; }
        new Thread(() -> {
            int state;
            try {
                state = connection.snapshot() == session && currentHelper(current)
                        ? current.widgetAppProcessState(pkg) : WidgetAppProcess.UNKNOWN;
            } catch (Exception ignored) { state = WidgetAppProcess.UNKNOWN; }
            final int answer = state;
            main.post(() -> result.accept(answer));
        }, "WidgetAppProcess").start();
    }
    private final ExecutorService widgetRefreshExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "ToolkitWidgetRefresh");
        thread.setDaemon(true);
        return thread;
    });
    private final java.util.concurrent.atomic.AtomicBoolean widgetRefreshBusy =
            new java.util.concurrent.atomic.AtomicBoolean();

    void refreshMissingWidgetPackage(String pkg, java.util.function.Consumer<String> callback) {
        widgetPackageOperation(pkg, false, callback);
    }
    void restoreMissingWidgetPackage(String pkg, java.util.function.Consumer<String> callback) {
        widgetPackageOperation(pkg, true, callback);
    }
    private void widgetPackageOperation(String pkg, boolean restore,
            java.util.function.Consumer<String> callback) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        AppPreferences.PrivilegeMode mode = AppPreferences.getPrivilegeMode(context);
        if (session == null || !isModeReady(mode)) {
            main.post(() -> callback.accept("unavailable")); return;
        }
        if (!widgetRefreshBusy.compareAndSet(false, true)) {
            main.post(() -> callback.accept("busy")); return;
        }
        java.util.concurrent.atomic.AtomicBoolean delivered = new java.util.concurrent.atomic.AtomicBoolean();
        Runnable timeout = () -> {
            if (delivered.compareAndSet(false, true)) callback.accept("unknown");
        };
        main.postDelayed(timeout, 16_000L);
        widgetRefreshExecutor.execute(() -> {
            String outcome = "unknown";
            try {
                if (connection.snapshot() == session && AppPreferences.getPrivilegeMode(context) == mode
                        && session.remote.getHelperVersion() == BuildConfig.VERSION_CODE)
                    outcome = restore ? session.remote.restoreMissingWidgetPackage(pkg)
                            : session.remote.refreshMissingWidgetPackage(pkg);
                else outcome = "unavailable";
            } catch (Exception ignored) {
                // A Binder failure after dispatch cannot prove whether the refresh happened.
            }
            final String result = outcome;
            main.post(() -> {
                widgetRefreshBusy.set(false);
                main.removeCallbacks(timeout);
                if (!delivered.compareAndSet(false, true)) return;
                callback.accept(connection.snapshot() == session
                        && AppPreferences.getPrivilegeMode(context) == mode ? result : "unknown");
            });
        });
    }
    public enum Backend { NONE, SHIZUKU, SUI, ROOT }

    /** Touch delivery is on the dedicated input worker; controls are delivered on the main thread. */
    public interface PodBluetoothListener {
        void onTouch(long pageEpoch,long hostEpoch,long revision,int generation,long sequence,
                long eventTime,boolean valid,boolean cancelled,int[] ids,float[] xs,float[] ys);
        void onControl(long pageEpoch,long hostEpoch,long revision,int action);
    }
    private record PodBluetoothConfig(RemoteConnection.Session<IPrivilegedService,Backend> owner,
            long page,long host,long revision,boolean active,boolean padEnabled,boolean pickerOpen,int rows,
            boolean settingsTouchMode) {}
    private final Object podBluetoothLock=new Object();
    private final PodBluetoothEventQueue podBluetoothInput=new PodBluetoothEventQueue("ToolkitBluetoothInput");
    private final PodBluetoothEventQueue podBluetoothConfigure=new PodBluetoothEventQueue("ToolkitBluetoothConfig");
    private final PodBluetoothTouchFrame.Stream podBluetoothStream=new PodBluetoothTouchFrame.Stream();
    private volatile PodBluetoothListener podBluetoothListener;
    private volatile PodBluetoothConfig podBluetoothConfig;
    private volatile Object podBluetoothInputToken=new Object();

    public void setPodBluetoothListener(PodBluetoothListener listener) {
        synchronized(podBluetoothLock){
            if(podBluetoothListener==listener)return;
            PodBluetoothListener previous=podBluetoothListener;
            PodBluetoothConfig old=podBluetoothConfig;
            podBluetoothListener=listener;podBluetoothInputToken=new Object();
            podBluetoothInput.replace(()->{deliverPodBluetoothCancel(previous,old);podBluetoothStream.reset();});
        }
    }

    public void configurePodBluetooth(long pageEpoch,long hostEpoch,long revision,boolean active,
            boolean padEnabled,boolean pickerOpen,int rowCount,byte[] imagePng) {
        configurePodBluetoothUi(pageEpoch,hostEpoch,revision,active,padEnabled,pickerOpen,rowCount,false,imagePng);
    }
    public void configurePodBluetoothUi(long pageEpoch,long hostEpoch,long revision,boolean active,
            boolean padEnabled,boolean pickerOpen,int rowCount,boolean settingsTouchMode,byte[] imagePng) {
        if(pageEpoch<0||hostEpoch<0||revision<0||!BluetoothMouseLayout.validRowCount(rowCount)
                ||(active&&(pageEpoch==0||revision==0||imagePng==null))
                ||(settingsTouchMode&&(!active||padEnabled||pickerOpen||rowCount!=0))
                ||(imagePng!=null&&imagePng.length>800_000))return;
        podBluetoothFrameRevision.accumulateAndGet(revision,Math::max);
        RemoteConnection.Session<IPrivilegedService,Backend> owner=connection.snapshot();
        PodBluetoothConfig incoming=new PodBluetoothConfig(owner,pageEpoch,hostEpoch,revision,active,padEnabled,pickerOpen,rowCount,settingsTouchMode);
        final PodBluetoothConfig next;
        byte[] copy=imagePng==null?null:imagePng.clone();
        synchronized(podBluetoothLock){
            PodBluetoothConfig old=podBluetoothConfig;
            next=old!=null&&old.owner==owner&&old.equals(incoming)?old:incoming;
            podBluetoothConfig=next;
            if(old==null||old.owner!=owner||old.page!=pageEpoch||old.host!=hostEpoch
                    ||old.active!=active||old.padEnabled!=padEnabled||old.pickerOpen!=pickerOpen
                    ||old.settingsTouchMode!=settingsTouchMode){
                PodBluetoothListener listener=podBluetoothListener;
                podBluetoothInputToken=new Object();
                podBluetoothInput.replace(()->{deliverPodBluetoothCancel(listener,old);podBluetoothStream.reset();});
            }
        }
        if(owner==null)return;
        podBluetoothConfigure.replace(()->{
            if(connection.snapshot()!=owner||podBluetoothConfig!=next)return;
            try{
                int version=owner.remote.getHelperVersion();
                if(version<770||connection.snapshot()!=owner||podBluetoothConfig!=next)return;
                if(version>=771)owner.remote.configurePodBluetoothUi(pageEpoch,hostEpoch,revision,active,
                        padEnabled,pickerOpen,rowCount,settingsTouchMode,copy);
                else if(!settingsTouchMode)owner.remote.configurePodBluetooth(pageEpoch,hostEpoch,revision,active,padEnabled,pickerOpen,rowCount,copy);
            }catch(Exception failure){handleRemoteFailure(owner,failure);}
        });
    }

    private static void deliverPodBluetoothCancel(PodBluetoothListener listener,PodBluetoothConfig config) {
        if(listener==null||config==null)return;
        listener.onTouch(config.page,config.host,config.revision,0,0,android.os.SystemClock.uptimeMillis(),
                false,true,new int[0],new float[0],new float[0]);
    }
    private boolean podBluetoothInputCurrent(RemoteConnection.Session<IPrivilegedService,Backend> owner,
            long page,long host,Object token,PodBluetoothListener listener) {
        PodBluetoothConfig config=podBluetoothConfig;
        return listener!=null&&listener==podBluetoothListener&&podBluetoothInputToken==token
                &&connection.snapshot()==owner&&config!=null&&config.owner==owner&&config.page==page
                &&config.host==host&&config.active&&(config.settingsTouchMode||config.padEnabled&&!config.pickerOpen);
    }
    private RemoteConnection.Session<IPrivilegedService,Backend> podBluetoothCaller(IBinder helper) {
        int caller=android.os.Binder.getCallingUid();
        RemoteConnection.Session<IPrivilegedService,Backend> owner=connection.snapshot();
        return (caller==0||caller==2000)&&owner!=null&&helper!=null
                &&owner.remote.asBinder().equals(helper)?owner:null;
    }
    private void acceptPodBluetoothTouch(IBinder helper,long page,long host,long revision,int generation,
            long sequence,long eventTime,boolean valid,boolean cancelled,int[] ids,float[] xs,float[] ys) {
        RemoteConnection.Session<IPrivilegedService,Backend> owner=podBluetoothCaller(helper);
        if(owner==null)return;
        synchronized(podBluetoothLock){
            Object token=podBluetoothInputToken;PodBluetoothListener listener=podBluetoothListener;
            if(!podBluetoothInputCurrent(owner,page,host,token,listener))return;
            PodBluetoothTouchFrame frame=PodBluetoothTouchFrame.copy(generation,sequence,eventTime,valid,cancelled,ids,xs,ys);
            PodBluetoothConfig config=podBluetoothConfig;
            Runnable cancellation=()->{
                if(!podBluetoothInputCurrent(owner,page,host,token,listener))return;
                podBluetoothStream.accept(PodBluetoothTouchFrame.cancel(generation,sequence,android.os.SystemClock.uptimeMillis()),
                        android.os.SystemClock.uptimeMillis());
                deliverPodBluetoothCancel(listener,config);
            };
            if(frame==null||(!frame.cancelled&&!frame.fresh(android.os.SystemClock.uptimeMillis()))){
                podBluetoothInput.replace(cancellation);return;
            }
            podBluetoothInput.offer(()->{
                if(!podBluetoothInputCurrent(owner,page,host,token,listener))return;
                int decision=podBluetoothStream.accept(frame,android.os.SystemClock.uptimeMillis());
                if(decision==PodBluetoothTouchFrame.Stream.DROP)return;
                if(decision==PodBluetoothTouchFrame.Stream.CANCEL){deliverPodBluetoothCancel(listener,config);return;}
                // Immutable arrays are private to this one callback; neither Binder nor the helper can mutate them.
                listener.onTouch(page,host,revision,frame.generation,frame.sequence,frame.eventTime,
                        frame.valid,false,frame.ids,frame.xs,frame.ys);
            },cancellation);
        }
    }
    /** The action check for a delivered Bluetooth page tap (962 refused the mode name, action 15). */
    static boolean podBluetoothActionAccepted(int action,boolean pickerOpen,int rows){
        return BluetoothMouseLayout.deliverable(action,pickerOpen,rows);
    }
    private void acceptPodBluetoothControl(IBinder helper,long page,long host,long revision,int action) {
        RemoteConnection.Session<IPrivilegedService,Backend> owner=podBluetoothCaller(helper);
        PodBluetoothConfig config=podBluetoothConfig;PodBluetoothListener listener=podBluetoothListener;
        if(owner==null||listener==null||config==null||config.owner!=owner||!config.active||config.settingsTouchMode
                ||config.page!=page||config.host!=host||config.revision!=revision
                ||!podBluetoothActionAccepted(action,config.pickerOpen,config.rows)){
            // DEBUG reason a delivered Bluetooth page tap was not accepted (booleans only).
            if(BuildConfig.DIAGNOSTICS)android.util.Log.i("INAIRBtTap","bridge refused action="+action+" owner="+(owner!=null)
                    +" listener="+(listener!=null)+" config="+(config!=null)+(config==null?"":" current="+(config.owner==owner)
                    +" active="+config.active+" settings="+config.settingsTouchMode+" page="+(config.page==page)
                    +" host="+(config.host==host)+" revision="+(config.revision==revision)));
            return;
        }
        long deadline=android.os.SystemClock.uptimeMillis()+PodBluetoothTouchFrame.MAX_AGE_MS;
        main.post(()->{
            if(connection.snapshot()!=owner||podBluetoothConfig!=config||podBluetoothListener!=listener
                    ||config.settingsTouchMode||android.os.SystemClock.uptimeMillis()>deadline)return;
            listener.onControl(page,host,revision,action);
        });
    }
    private void cancelPodBluetoothIfDetached() {
        synchronized(podBluetoothLock){
            PodBluetoothConfig old=podBluetoothConfig;
            if(old==null||old.owner==connection.snapshot())return;
            PodBluetoothListener listener=podBluetoothListener;
            podBluetoothConfig=null;podBluetoothInputToken=new Object();
            podBluetoothInput.replace(()->{deliverPodBluetoothCancel(listener,old);podBluetoothStream.reset();});
        }
    }

    interface PodBluetoothPairingListener {
        void onEvent(BluetoothPairingEvent event);
        /** Debug-only numeric sink on the producer thread. Implementations must avoid UI and IPC. */
        default void onDiagnostic(int stage,int value) { }
    }
    private final Object podPairingLock = new Object();
    private volatile PodPairingOperation podPairingOperation;
    private volatile PodPairingOperation podPairingCallbackOwner;
    private final java.util.concurrent.atomic.AtomicInteger pendingPairingEvents =
            new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.ThreadPoolExecutor podPairingExecutor =
            new java.util.concurrent.ThreadPoolExecutor(1, 1, 0L, java.util.concurrent.TimeUnit.MILLISECONDS,
                    new java.util.concurrent.ArrayBlockingQueue<>(16), runnable -> {
                        Thread thread = new Thread(runnable, "ToolkitBluetoothPairing");
                        thread.setDaemon(true);
                        return thread;
                    });

    private final class PodPairingOperation {
        final RemoteConnection.Session<IPrivilegedService, Backend> owner;
        final long operation;
        final PodBluetoothPairingListener listener;
        final Runnable expiry;
        volatile long deadline;
        volatile long radioEpoch;
        volatile long observationId;
        volatile String peer;
        volatile boolean closed, submitted;
        volatile BluetoothPairingEvent prompt;

        PodPairingOperation(RemoteConnection.Session<IPrivilegedService, Backend> owner,
                long operation, long deadline, PodBluetoothPairingListener listener) {
            this.owner = owner;
            this.operation = operation;
            this.deadline = deadline;
            this.listener = listener;
            expiry = () -> failPodPairing(this, BluetoothPairingEvent.EXPIRED);
        }
    }

    /** Preparation is read-only. Advertising starts only after READY or native fallback. */
    void beginPodBluetoothPairing(long operation, long deadlineElapsed, PodBluetoothPairingListener listener) {
        if (operation <= 0 || listener == null) return;
        synchronized (podPairingLock) {
            PodPairingOperation previous = podPairingOperation;
            if (previous != null) closePodPairing(previous);
            long now = android.os.SystemClock.elapsedRealtime();
            PodPairingOperation next = new PodPairingOperation(connection.snapshot(), operation, deadlineElapsed, listener);
            podPairingOperation = next;
            podPairingCallbackOwner = next;
            if (next.owner == null || deadlineElapsed <= now
                    || deadlineElapsed - now > BluetoothPairingEvent.MAX_SESSION_MS) {
                failPodPairing(next, next.owner == null ? BluetoothPairingEvent.OWNER_LOST : BluetoothPairingEvent.MALFORMED);
                return;
            }
            schedulePodPairingExpiry(next);
            enqueuePodPairing(next, BluetoothPairingEvent.CAPABILITY, remote -> {
                remote.beginPodBluetoothPairing(operation, deadlineElapsed);
                return true;
            });
        }
    }

    void bindPodBluetoothPairingPeer(long operation, long radioEpoch, String address, long deadlineElapsed) {
        PodPairingOperation current = podPairingOperation;
        if (current == null || current.operation != operation || !podPairingLive(current)) return;
        if (radioEpoch <= 0 || deadlineElapsed <= android.os.SystemClock.elapsedRealtime()
                || address != null && !BluetoothPairingEvent.validAddress(address)) {
            failPodPairing(current, BluetoothPairingEvent.MALFORMED);
            return;
        }
        synchronized (podPairingLock) {
            if (!podPairingLive(current)) return;
            if (current.radioEpoch != 0 && current.radioEpoch != radioEpoch
                    || current.peer != null && address != null && !current.peer.equals(address)) {
                failPodPairing(current, BluetoothPairingEvent.PEER_MISMATCH);
                return;
            }
            current.radioEpoch = radioEpoch;
            if (address != null) current.peer = address;
            current.deadline = Math.min(current.deadline, deadlineElapsed);
        }
        schedulePodPairingExpiry(current);
        enqueuePodPairing(current, BluetoothPairingEvent.CAPABILITY, remote -> {
            remote.bindPodBluetoothPairingPeer(operation, radioEpoch, address, deadlineElapsed);
            return true;
        });
    }

    /** Relays a protected request observed by this app's managed Android process. */
    void observePodBluetoothPairing(long operation, long radioEpoch, long observationId,
            String address, String label, int variant, int key, long deadlineElapsed) {
        PodPairingOperation current = podPairingOperation;
        synchronized (podPairingLock) {
            if (current == null || current.operation != operation || !podPairingLive(current)
                    || radioEpoch <= 0 || current.radioEpoch != radioEpoch
                    || observationId <= current.observationId) return;
            long now = android.os.SystemClock.elapsedRealtime();
            if (!BluetoothPairingPolicy.validDeadline(deadlineElapsed, now)
                    || deadlineElapsed > current.deadline
                    || !BluetoothPairingEvent.validAddress(address) || label == null
                    || label.length() > BluetoothPairingEvent.MAX_LABEL
                    || !label.equals(BluetoothPairingEvent.cleanLabel(label))
                    || !BluetoothPairingEvent.supported(variant, key)) {
                failPodPairing(current, BluetoothPairingEvent.MALFORMED);
                return;
            }
            if (current.peer != null && !current.peer.equals(address)) return;
            current.observationId = observationId;
            current.prompt = null;
            current.submitted = false;
            current.deadline = Math.min(current.deadline, deadlineElapsed);
        }
        schedulePodPairingExpiry(current);
        enqueuePodPairing(current, BluetoothPairingEvent.CAPABILITY, remote -> {
            synchronized (podPairingLock) {
                if (!podPairingLive(current) || current.radioEpoch != radioEpoch
                        || current.observationId != observationId) return false;
            }
            remote.observePodBluetoothPairing(operation, radioEpoch, observationId,
                    address, label, variant, key, deadlineElapsed);
            return true;
        });
    }

    /** Called by the transport's final worker gate. It never invokes a listener synchronously. */
    void respondPodBluetoothPairing(long operation, long challenge, boolean accept) {
        PodPairingOperation current = podPairingOperation;
        final BluetoothPairingEvent prompt;
        synchronized (podPairingLock) {
            if (current == null || current.operation != operation || !podPairingLive(current)
                    || current.prompt == null || current.prompt.challenge != challenge || current.submitted
                    || current.observationId <= 0 || current.prompt.observationId != current.observationId) {
                prompt = null;
            } else {
                prompt = current.prompt;
                current.submitted = true;
            }
        }
        if (prompt == null) {
            if (current != null && current.operation == operation)
                pairingDiagnostic(current, BluetoothPairingDiagnostics.BRIDGE_RESPONSE, 1);
            return;
        }
        pairingDiagnostic(current, BluetoothPairingDiagnostics.BRIDGE_RESPONSE, 2);
        enqueuePodPairing(current, BluetoothPairingEvent.SUBMISSION_UNKNOWN, remote -> {
            final boolean admitted;
            synchronized (podPairingLock) {
                admitted = podPairingLive(current) && current.prompt == prompt && current.submitted
                        && current.observationId == prompt.observationId;
            }
            if (!admitted) {
                pairingDiagnostic(current, BluetoothPairingDiagnostics.BRIDGE_RESPONSE, 1);
                return false;
            }
            pairingDiagnostic(current, BluetoothPairingDiagnostics.BRIDGE_REMOTE_CALL, 0);
            remote.respondPodBluetoothPairing(operation, challenge, accept);
            pairingDiagnostic(current, BluetoothPairingDiagnostics.BRIDGE_REMOTE_CALL, 1);
            return true;
        });
    }

    void endPodBluetoothPairing(long operation) {
        PodPairingOperation current = podPairingOperation;
        synchronized (podPairingLock) {
            if (podPairingCallbackOwner != null && podPairingCallbackOwner.operation == operation)
                podPairingCallbackOwner = null;
        }
        if (current != null && current.operation == operation) closePodPairing(current);
    }

    private boolean podPairingAttached(PodPairingOperation operation) {
        return operation != null && !operation.closed && operation == podPairingOperation
                && operation.owner != null && connection.snapshot() == operation.owner;
    }

    private boolean podPairingLive(PodPairingOperation operation) {
        return podPairingAttached(operation) && android.os.SystemClock.elapsedRealtime() < operation.deadline;
    }

    private void schedulePodPairingExpiry(PodPairingOperation operation) {
        main.removeCallbacks(operation.expiry);
        main.postDelayed(operation.expiry, Math.max(1L,
                operation.deadline - android.os.SystemClock.elapsedRealtime()));
    }

    private void pairingDiagnostic(PodPairingOperation operation,int stage,int value) {
        if(!BuildConfig.DIAGNOSTICS||operation==null||!BluetoothPairingDiagnostics.valid(stage,value))return;
        try{operation.listener.onDiagnostic(stage,value);}
        catch(RuntimeException ignored){/* The optional sink cannot affect consent or dispatch. */}
    }

    private void enqueuePodPairing(PodPairingOperation operation, int failureReason, RemoteCall call) {
        boolean response=failureReason==BluetoothPairingEvent.SUBMISSION_UNKNOWN;
        if(response)pairingDiagnostic(operation,BluetoothPairingDiagnostics.BRIDGE_EXECUTOR,0);
        try {
            podPairingExecutor.execute(() -> {
                if(response)pairingDiagnostic(operation,BluetoothPairingDiagnostics.BRIDGE_EXECUTOR,1);
                if (!podPairingLive(operation)) {
                    if(response)pairingDiagnostic(operation,BluetoothPairingDiagnostics.BRIDGE_EXECUTOR,2);
                    return;
                }
                try {
                    boolean returned=call.run(operation.owner.remote);
                    if(response)pairingDiagnostic(operation,BluetoothPairingDiagnostics.BRIDGE_EXECUTOR,returned?4:5);
                } catch (Exception unavailable) {
                    if(response)pairingDiagnostic(operation,BluetoothPairingDiagnostics.BRIDGE_EXECUTOR,6);
                    failPodPairing(operation, failureReason);
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException busy) {
            if(response)pairingDiagnostic(operation,BluetoothPairingDiagnostics.BRIDGE_EXECUTOR,3);
            failPodPairing(operation, BluetoothPairingEvent.BUSY);
        }
    }

    private boolean closePodPairing(PodPairingOperation operation) {
        synchronized (podPairingLock) {
            if (operation.closed || podPairingOperation != operation) return false;
            operation.closed = true;
            podPairingOperation = null;
            operation.prompt = null;
        }
        main.removeCallbacks(operation.expiry);
        if (operation.owner != null) {
            try {
                podPairingExecutor.execute(() -> {
                    try { operation.owner.remote.endPodBluetoothPairing(operation.operation); }
                    catch (Exception ignored) { /* Local authority is already revoked. Helper lease is bounded. */ }
                });
            } catch (java.util.concurrent.RejectedExecutionException ignored) {
                // No consent is sent. The helper's original lease still expires.
            }
        }
        return true;
    }

    private void failPodPairing(PodPairingOperation operation, int reason) {
        if (!closePodPairing(operation)) return;
        BluetoothPairingEvent status = BluetoothPairingEvent.copy(operation.operation, 0,
                BluetoothPairingEvent.UNAVAILABLE, reason, -1, -1, "", "",
                Math.max(1L, operation.deadline));
        main.post(() -> {
            synchronized (podPairingLock) {
                if (podPairingCallbackOwner != operation) return;
                podPairingCallbackOwner = null;
            }
            operation.listener.onEvent(status);
        });
    }

    private void cancelPodPairingIfDetached() {
        PodPairingOperation operation = podPairingOperation;
        if (operation != null && operation.owner != connection.snapshot())
            failPodPairing(operation, BluetoothPairingEvent.OWNER_LOST);
    }

    private void acceptPodBluetoothPairingEvent(IBinder helper, long operation, long observationId, long challenge,
            int event, int reason, int variant, int key, String address, String label, long deadlineElapsed) {
        RemoteConnection.Session<IPrivilegedService, Backend> owner = podBluetoothCaller(helper);
        PodPairingOperation current = podPairingOperation;
        BluetoothPairingEvent copy = observationId > 0
                ? BluetoothPairingEvent.copyObserved(operation, observationId, challenge, event, reason,
                        variant, key, address, label, deadlineElapsed)
                : BluetoothPairingEvent.copy(operation, challenge, event, reason,
                        variant, key, address, label, deadlineElapsed);
        if(owner!=null&&current!=null&&current.owner==owner&&current.operation==operation)
            pairingDiagnostic(current,BluetoothPairingDiagnostics.BRIDGE_EVENT_RECEIVED,
                    BluetoothPairingDiagnostics.event(event,reason));
        if (owner == null || current == null || current.owner != owner || current.operation != operation
                || copy == null || !podPairingAttached(current) || deadlineElapsed > current.deadline) return;
        boolean prompt = event == BluetoothPairingEvent.CHALLENGE || event == BluetoothPairingEvent.SUBMITTED;
        if (observationId < 0 || prompt && (observationId <= 0 || observationId != current.observationId
                || !podPairingLive(current) || current.radioEpoch <= 0
                || !address.equals(current.peer) || deadlineElapsed <= android.os.SystemClock.elapsedRealtime())) return;
        if (pendingPairingEvents.incrementAndGet() > 16) {
            pendingPairingEvents.decrementAndGet();
            failPodPairing(current, BluetoothPairingEvent.BUSY);
            return;
        }
        main.post(() -> {
            pendingPairingEvents.decrementAndGet();
            if (!podPairingAttached(current)) return;
            synchronized (podPairingLock) {
                if (!podPairingAttached(current)) return;
                if (prompt && (observationId != current.observationId || !podPairingLive(current)
                        || !address.equals(current.peer)
                        || deadlineElapsed <= android.os.SystemClock.elapsedRealtime())) return;
                if (event == BluetoothPairingEvent.CHALLENGE) {
                    BluetoothPairingEvent previous = current.prompt;
                    if (previous != null && previous.observationId == observationId && previous.challenge == challenge) {
                        if (current.submitted || previous.variant != variant || previous.key != key
                                || !previous.address.equals(address)) return;
                    }
                    current.prompt = copy;
                    current.submitted = false;
                    current.deadline = Math.min(current.deadline, deadlineElapsed);
                } else if (event == BluetoothPairingEvent.SUBMITTED) {
                    BluetoothPairingEvent previous = current.prompt;
                    if (previous == null || previous.observationId != observationId
                            || previous.challenge != challenge || previous.variant != variant
                            || previous.key != key || !previous.address.equals(address)) return;
                    current.submitted = true;
                } else if (event == BluetoothPairingEvent.CLEARED || event == BluetoothPairingEvent.UNAVAILABLE) {
                    current.prompt = null;
                }
            }
            schedulePodPairingExpiry(current);
            pairingDiagnostic(current,BluetoothPairingDiagnostics.BRIDGE_EVENT_ADMITTED,
                    BluetoothPairingDiagnostics.event(event,reason));
            current.listener.onEvent(copy);
        });
    }

    public interface GestureListener {
        void onModeChanged(String mode, String hint, int displayId);
        void onNativeTrackpad(int displayId);
        void onControllerStopped();
        default void onControllerStopRequested() {}
        default void onHaptic(int type) {}
        default void onDpadSelectArmed(int displayId) {}
        default void onLongHomeRequested(boolean presenting) {}
        default void onMappedShortcutRequested(boolean presenting, int action, int source) {}
        default void onExternalModeShortcutRequested(int mode, int action, int source) {}
        default void onGesturePickerOpenCustomGestures() {}
        /** An automation ran (an app's package or a display trigger's key). */
        default void onAutomationRan(String key) {}
        /** The user closed the voice card with a tap on the Pod or Home. */
        default void onVoiceCardDismissed() {}
        /** What happened to the voice question (VoiceQuestionLayout events). */
        default void onVoiceQuestion(int id, int event) {}
        default void onToolkitSurfaceToggleRequested() {}
        default void onPodWidgetDeckVisibilityChanged(boolean visible, boolean previewMode) {}
        default void onPodWidgetDeckPageChanged(int page) {}
        default void onPodSettingsAction(Object helper, long pageSession, int action, int value) {}
        default void onPodTimeAdjust(Object helper,long pageSession,int mode,int selectedField,int action,long stateRevision,long eventUptime) {}
        /** A Draw mode stroke from the current helper (Pod coordinates). */
        default void onPodDrawStroke(float[] points,int fingers,long durationMs,boolean tap) {}
        /** tapFingers 0 = drawing, else the finger count of a short tap; windowMode from the helper. */
        default void onPodDrawStroke2(float[] points,int fingers,long durationMs,int tapFingers,int windowMode) {}
        /** The path so far while drawing (recorder live preview). */
        default void onPodDrawProgress(float[] points,int fingers) {}
        /** Flags 1 = held still at the end, 2 = ended as a slide adjust. */
        default void onPodDrawStroke3(float[] points,int fingers,long durationMs,int tapFingers,int windowMode,int flags) {}
        /** Points added since index start of stroke strokeId; sentUptime from the helper. */
        default void onPodDrawProgress2(int strokeId,int start,float[] points,int fingers,long sentUptime) {}
        /** A finished stroke with each finger's own path (null for one finger or a tap). */
        default void onPodDrawStroke4(float[] points,int fingers,long durationMs,int tapFingers,int windowMode,int flags,
                float[][] fingerPaths) {}
        /** Live preview tracks (0 = midpoint, 1.. = each finger): new points of track t start at starts[t]. */
        default void onPodDrawProgress3(int strokeId,int[] starts,float[][] tracks,int fingers,long sentUptime) {}
        /** The drawing so far, held still at its end (a slide action may begin). */
        default void onPodDrawEndHold(float[] points,int fingers,int windowMode) {}
        /** The Wallpaper page's zoom and position settled on the Pod (to save). */
        default void onPodWallpaperFraming(float zoom,float panX,float panY) {}
        default void onPodWidgetDeckAction(int action) {}
        default void onPodPreviewTap(Object session, int token) {}
        default void onPodCameraEntry(Object session, long until) {}
        /** A Cancel tap on the Android Widget or Wallpaper page, with the setup request that page showed (0: none). */
        default void onPodSetupCancel(int page, long shownToken) {}
        default void onPodAccessPanelAction(Object owner,long session,long revision,int action) {}
        default void onPodMediaSeek(String identity,int permille) {}
        default void onPodMediaControlBound(String token,int action) {}
        default void onPodMediaSeekBound(String token,String identity,int permille) {}
        default void onPodWidgetScreenshot(byte[] imagePng) {}
        default void onPodWidgetDeckOrderChanged(int[] expectedPages, int[] orderedPages) {}
        default void onPodWidgetDeckResetOrder(int[] expectedPages) {}
        default void onPodWidgetNavigationRequest(String expected,int action,int page,int[] ordered){}
        default void onPodWidgetScreenshotCaptured(int requestId,byte[] imagePng){}
        default void onPodScreenScreenshotCaptured(int requestId,byte[] imagePng){}
        default void onPodWidgetRestoreResult(int requestId,int origin,int page,int result){}
        default void onGestureActivationUnavailable(){}
        default void onGestureModeTextFeedback(Object owner,long request,String key,long deadlineElapsed){}
        default void onWidgetDisconnectFrameRequested(long requestId,long deadlineElapsed){}
        default void onPodCameraZoom(float zoom,float centerX,float centerY){}
        default void onPodAndroidWidgetResize(int width,int height){}
        default void onSketchSettingsChanged(int brushSize, int eraserSize,
                int brushColor, int backgroundColor, int lastMenu,
                boolean eraserSelected) {}
        default void onSketchDocumentChanged(byte[] imagePng) {}
        default void onDisplayModeMenuVisibilityChanged(
                boolean visible, int displayId, int dismissReason) {}
        default void onDisplayModeDpadChanged(boolean enabled) {}
        default void onDisplayModeResult(String title, String detail, int displayId) {}
        default void onWindowDistanceSaved(float distance) {}
    }

    interface RawStateResult {
        void onResult(boolean accepted);
    }

    interface ControllerStateResult {
        void onResult(int state, String mode);
    }

    interface ModeChipResult {
        void onResult(boolean shown);
    }

    interface MediaStateResult {
        void onResult(String[] state);
    }

    interface BooleanResult {
        void onResult(boolean accepted);
    }

    private static final String TAG = "INAIRPrivilege";
    private static final int SHIZUKU_REQUEST = 71;
    private static final int SHIZUKU_SETUP_REQUEST = 72;
    private static final int SHIZUKU_RECONNECT_MAX_ATTEMPTS = 6;
    private static final long ROOT_RECONNECT_BASE_MS = 750L;
    private static final long ROOT_RECONNECT_MAX_MS = 8000L;
    private static final int ROOT_RECONNECT_FAST_ATTEMPTS = 6;
    private static final long ROOT_RECONNECT_MAINTENANCE_MS = 30000L;
    private static final long ROOT_BIND_TIMEOUT_MS = 8000L;
    private static volatile PrivilegeBridge instance;

    private Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArrayList<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<GestureListener> gestureListeners =
            new CopyOnWriteArrayList<>();
    private final ExecutorService inputExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "inair-input");
        thread.setDaemon(true);
        return thread;
    });
    private final ExecutorService bannerExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "inair-mode-chip");
        thread.setDaemon(true);
        return thread;
    });
    // A live-mode assistant launch waits while the helper presses the app's buttons (up to about
    // 17 s), so it gets its own queue and never delays banners or input.
    private final ExecutorService assistantExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "INAIRAssistantLaunch");
        thread.setDaemon(true);
        return thread;
    });
    // Scan/connect may wait for Android callbacks. Never block gesture/banner delivery.
    private final ExecutorService wifiExecutor=Executors.newSingleThreadExecutor(runnable->{
        Thread thread=new Thread(runnable,"INAIRWifi");thread.setDaemon(true);return thread;
    });
    private final ExecutorService rootBootExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "ToolkitRootBootHelper");
        thread.setDaemon(true);
        return thread;
    });
    private final ExecutorService shizukuProviderExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "ToolkitShizukuProvider");
        thread.setDaemon(true);
        return thread;
    });
    private final ShizukuReconnectWindow shizukuReconnectWindow = new ShizukuReconnectWindow();
    private boolean shizukuProviderChecking, shizukuProviderWaiting;
    private boolean shizukuLifecycleBusy;
    private final ShizukuHelperConnector shizukuConnector;
    public boolean isShizukuProviderWaiting() { return shizukuProviderWaiting; }
    private volatile int rootBootHelperGeneration;
    private boolean rootBootMaintenanceBusy;
    private boolean rootBootMutationBusy;
    private final RemoteConnection<IPrivilegedService, Backend> connection =
            new RemoteConnection<>();
    private IPrivilegedService currentService() { return connection.remote(); }
    private Backend currentBackend() { return connection.backend(Backend.NONE); }
    private volatile boolean binding;
    private volatile boolean rootBound;
    private volatile boolean shizukuBound;
    /** The attached Shizuku-interface helper came through the Sui module (set with the attachment). */
    private volatile boolean suiAttached;
    private volatile boolean rootDenied;
    private boolean rootSelectionPending;
    private boolean shizukuPermissionPending;
    private record SetupAuthorization(IBinder server, long installTime) {}
    private SetupAuthorization pendingSetupAuthorization;
    private int shizukuPermissionGeneration;
    private String shizukuSelectionFailure = "";
    private boolean rootChecked;
    private final RootHandshake rootHandshake = new RootHandshake();
    private volatile RootConnection rootConnection;
    private String rootFailure = "";

    public String rootControlStatus() {
        if (isModeReady(AppPreferences.PrivilegeMode.ROOT)) return "Connected";
        if (rootSelectionPending || (binding && AppPreferences.getPrivilegeMode(context)
                == AppPreferences.PrivilegeMode.ROOT)) return "Checking…";
        if (!rootFailure.isEmpty()) return rootFailure;
        return rootChecked || AppPreferences.wasRootPreviouslyGranted(context)
                ? "Disconnected" : "Not checked";
    }

    public boolean isRootCheckInProgress() {
        return rootSelectionPending || (binding && AppPreferences.getPrivilegeMode(context)
                == AppPreferences.PrivilegeMode.ROOT);
    }
    private final HelperRestartGuard restartGuard = new HelperRestartGuard();
    private int shizukuReconnectAttempt;
    private boolean shizukuRetryPaused;
    private volatile int startupShizukuPermission=-1;
    public boolean isShizukuRetryPaused() { return shizukuRetryPaused; }
    /** Owner-observed presentation only; no Binder call, permission request or binding. */
    boolean startupAccessDenied(AppPreferences.PrivilegeMode mode) {
        if(mode==AppPreferences.PrivilegeMode.ROOT)return rootDenied;
        return mode==AppPreferences.PrivilegeMode.SHIZUKU&&startupShizukuPermission==0;
    }
    /** Last observed attachment, not authorization for an operation. Gates still check live access. */
    boolean startupAccessAttached(AppPreferences.PrivilegeMode mode) {
        RemoteConnection.Session<IPrivilegedService,Backend> current=connection.snapshot();
        if(current==null)return false;
        if(mode==AppPreferences.PrivilegeMode.ROOT)return current.backend==Backend.ROOT;
        return mode==AppPreferences.PrivilegeMode.SHIZUKU
                &&(current.backend==Backend.SHIZUKU||current.backend==Backend.SUI)
                &&Shizuku.getBinder()!=null&&startupShizukuPermission==1;
    }
    private int rootReconnectAttempt;
    private volatile int rootBindGeneration;
    private long nextAutomaticConnectAt;
    private final Runnable shizukuReconnectAction = this::resumeShizuku;
    private void resumeShizuku() {
        if (shizukuStoppedByUser || restartGuard.tripped() || !wantsShizukuRecovery()
                || currentService() != null || binding || shizukuProviderChecking || rootSelectionPending) return;
        // A scheduled retry may reattach, but never start a server or request permission.
        connectShizuku(false);
    }

    private final Runnable rootReconnectAction = () -> {
        if (restartGuard.tripped() || !AppPreferences.isControllerRequested(context) || currentService() != null || binding
                || AppPreferences.getPrivilegeMode(context)
                != AppPreferences.PrivilegeMode.ROOT
                || !AppPreferences.wasRootPreviouslyGranted(context)) return;
        connectRoot(false);
    };

    private boolean shortcutConfigured(int slot, int source, int action) {
        if (!ShortcutSlots.valid(slot)) return false;
        if (ExternalShortcutPolicy.validSource(source))
            return AppPreferences.getExternalActionCode(context, slot, source) == action;
        if (source == ShortcutSlots.DRAW && (ShortcutSlots.drawRelay(source,action)
                || action == AppPreferences.ShortcutAction.GESTURE_CONTROLS.code)) {
            for (var gesture : DrawGestureStore.all(context))
                if (gesture.enabled() && gesture.action(slot) == action) return true;
        }
        return false;
    }

    // Main thread only, scoped to the listener dispatch. Never reuse a revision for a subsequent stroke.
    private long activeShortcutRevision = -1;
    /** Recheck on the input worker. Never deliver a shortcut from a replaced helper. */
    private void deliverShortcut(RemoteConnection.Session<IPrivilegedService, Backend> owner,
                                 int slot, long revision, long at, Runnable deliver) {
        if (!ShortcutSlots.valid(slot)) return;
        inputExecutor.execute(() -> {
            try {
                if (connection.snapshot() != owner || !ShortcutSlots.fresh(at,android.os.SystemClock.elapsedRealtime())
                        || !owner.remote.shortcutCurrent(slot,revision)) return;
            } catch (Exception unavailable) { return; }
            main.post(() -> {
                if (connection.snapshot() != owner || !isConnected()
                        || !ShortcutSlots.fresh(at,android.os.SystemClock.elapsedRealtime())) return;
                activeShortcutRevision = revision;
                // The command can wait behind another TV operation. Capture this delivery only.
                activeRemoteCheck = () -> {
                    try {
                        return connection.snapshot() == owner && isConnected()
                                && ShortcutSlots.fresh(at,android.os.SystemClock.elapsedRealtime())
                                && owner.remote.shortcutCurrent(slot,revision)
                                && connection.snapshot() == owner;
                    } catch (Exception unavailable) { return false; }
                };
                try { deliver.run(); } finally {
                    activeRemoteCheck = null;
                    activeShortcutRevision = -1;
                }
            });
        });
    }

    private java.util.function.BooleanSupplier activeRemoteCheck;
    // Capture on main during delivery. Evaluate once on the remote worker, never on main.
    java.util.function.BooleanSupplier remoteShortcutGuard() {
        return activeRemoteCheck != null ? activeRemoteCheck : () -> false;
    }

    private final IGestureEventCallback gestureCallback = new IGestureEventCallback.Stub() {
        private RemoteConnection.Session<IPrivilegedService, Backend> pickerCaller(
                IBinder helper, int windowMode, int source) {
            var owner = connection.snapshot();
            int uid = android.os.Binder.getCallingUid();
            if (owner == null || helper == null || !owner.remote.asBinder().equals(helper)
                    || !((owner.backend == Backend.SHIZUKU && uid == 2000)
                        || ((owner.backend == Backend.ROOT || owner.backend == Backend.SUI) && uid == 0))
                    || !AppPreferences.isControllerRequested(context)
                    || source == ExternalShortcutPolicy.CENTER_VOLUME
                    || !shortcutConfigured(windowMode, source, AppPreferences.ShortcutAction.GESTURE_CONTROLS.code)) return null;
            return owner;
        }

        @Override public int[] getGesturePickerVisibility(IBinder helper, int windowMode, int source) {
            return pickerCaller(helper, windowMode, source) == null ? null
                    : GestureModeSettings.pickerVisibility(context).encode();
        }

        @Override public int[] setGesturePickerVisibility(IBinder helper, int windowMode, int source,
                int[] expected, int mode, boolean shown, long deadlineElapsed) {
            if (expected == null || expected.length != GestureModeOrder.COUNT) return null;
            synchronized (GestureModeSettings.class) {
                if (!pickerWriteAllowed(helper, windowMode, source, deadlineElapsed)) return null;
                var saved = GestureModeSettings.setShownFromPicker(context, expected, mode, shown,
                        ShortcutSlots.window(windowMode) == ExternalShortcutPolicy.MULTI);
                return saved == null ? null : saved.encode();
            }
        }

        @Override public int[] showAllGesturePickerModes(IBinder helper, int windowMode, int source,
                int[] expected, long deadlineElapsed) {
            if (expected == null || expected.length != GestureModeOrder.COUNT) return null;
            synchronized (GestureModeSettings.class) {
                if (!pickerWriteAllowed(helper, windowMode, source, deadlineElapsed)) return null;
                var saved = GestureModeSettings.showAllFromPicker(context, expected,
                        ShortcutSlots.window(windowMode) == ExternalShortcutPolicy.MULTI);
                return saved == null ? null : saved.encode();
            }
        }

        private boolean pickerWriteAllowed(IBinder helper, int windowMode, int source, long deadlineElapsed) {
            long now = android.os.SystemClock.elapsedRealtime();
            return deadlineElapsed > now && deadlineElapsed - now <= 2000L
                    && pickerCaller(helper, windowMode, source) != null;
        }

        @Override public void onGesturePickerOpenCustomGestures(IBinder helper, int windowMode, int source) {
            var owner = pickerCaller(helper, windowMode, source);
            if (owner == null) return;
            long expires = android.os.SystemClock.elapsedRealtime() + 1500L;
            main.post(() -> {
                if (connection.snapshot() != owner || !isConnected()
                        || android.os.SystemClock.elapsedRealtime() >= expires
                        || !AppPreferences.isControllerRequested(context)
                        || !shortcutConfigured(windowMode, source, AppPreferences.ShortcutAction.GESTURE_CONTROLS.code)) return;
                for (GestureListener listener : gestureListeners) listener.onGesturePickerOpenCustomGestures();
            });
        }

        @Override public boolean widgetSetupOwnsConnection(IBinder helper){
            int uid=android.os.Binder.getCallingUid();
            if(uid!=0 && uid!=2000)return false;
            var session=connection.snapshot();
            return session!=null && helper!=null && session.remote.asBinder().equals(helper)
                    && WidgetSetupHandoff.helperObservedAttachment(context);
        }
        @Override public void onAutomationRan(IBinder helper, String key) {
            int caller = android.os.Binder.getCallingUid();
            if (caller != 0 && caller != 2000) return;
            RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
            if (session == null || helper == null || !session.remote.asBinder().equals(helper)
                    || key == null || !Ai3dRules.packageName(key)) return;
            main.post(() -> {
                if (connection.snapshot() == session)
                    for (GestureListener listener : gestureListeners) listener.onAutomationRan(key);
            });
        }
        @Override public void onAutomationIrStep(IBinder helper, String ticket) {
            String key = IrSteps.requestKey(ticket);
            int caller = android.os.Binder.getCallingUid();
            if (caller != 0 && caller != 2000) return;
            RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
            if (session == null || helper == null || !session.remote.asBinder().equals(helper)
                    || key == null) return;
            main.post(() -> {
                if (connection.snapshot() != session) return;
                // A pause can reach settings before the helper sees it. Recheck just this rule at dispatch.
                if (!AppPreferences.isControllerRequested(context) || !irStepEnabled(context, key)) return;
                String target = IrSteps.get(context, key);
                if (target.isEmpty()) {
                    reportIrStep(ticket, false);
                    return;
                }
                IrSend.send(context, target, () -> connection.snapshot() == session
                        && AppPreferences.isControllerRequested(context) && irStepEnabled(context, key)
                        && target.equals(IrSteps.get(context, key)), problem -> {
                    if (connection.snapshot() == session) reportIrStep(ticket, problem == null);
                });
            });
        }
        @Override public void onVoiceCardDismissed(IBinder helper) {
            int caller = android.os.Binder.getCallingUid();
            if (caller != 0 && caller != 2000) return;
            RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
            if (session == null || helper == null || !session.remote.asBinder().equals(helper)) return;
            main.post(() -> {
                if (connection.snapshot() == session)
                    for (GestureListener listener : gestureListeners) listener.onVoiceCardDismissed();
            });
        }
        @Override public void onVoiceQuestion(IBinder helper, int id, int event) {
            int caller = android.os.Binder.getCallingUid();
            if (caller != 0 && caller != 2000) return;
            RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
            if (session == null || helper == null || !session.remote.asBinder().equals(helper)) return;
            main.post(() -> {
                if (connection.snapshot() == session)
                    for (GestureListener listener : gestureListeners) listener.onVoiceQuestion(id, event);
            });
        }

        @Override public void onExternalModeShortcutRequested(IBinder helper, int mode,
                int action, int source) { /* An older helper has no display evidence. */ }

        @Override public void onExternalShortcut(IBinder helper, int mode,
                int action, int source, long revision, long at) {
            RemoteConnection.Session<IPrivilegedService, Backend> owner = connection.snapshot();
            int callerUid = android.os.Binder.getCallingUid();
            if (owner == null || helper == null || !owner.remote.asBinder().equals(helper)
                    || !((owner.backend == Backend.SHIZUKU && callerUid == 2000)
                        || ((owner.backend == Backend.SUI || owner.backend == Backend.ROOT)
                            && callerUid == 0))
                    || !ShortcutSlots.valid(mode)
                    || (!ExternalShortcutPolicy.validSource(source) && !ShortcutSlots.drawRelay(source,action))
                    || (action != AppPreferences.ShortcutAction.SYSTEM_ASSISTANT.code
                        && action != AppPreferences.ShortcutAction.LAUNCH_APP.code
                        && action != AppPreferences.ShortcutAction.RUN_AUTOMATION.code
                        && action != AppPreferences.ShortcutAction.SEND_IR.code
                        && action != AppPreferences.ShortcutAction.VOICE_COMMANDS.code)
                    || !shortcutConfigured(mode,source,action)) return;
            deliverShortcut(owner,mode,revision,at,() -> {
                if (!shortcutConfigured(mode,source,action)) return;
                for (GestureListener listener : gestureListeners)
                    listener.onExternalModeShortcutRequested(mode, action, source);
            });
        }
        @Override public void onGestureModeTextFeedback(IBinder helper,long request,String key,long deadlineElapsed) {
            RemoteConnection.Session<IPrivilegedService, Backend> owner = connection.snapshot();
            if (owner == null || helper == null || !owner.remote.asBinder().equals(helper)
                    || key == null || (!key.isEmpty() && GestureTextFeedbackPolicy.message(key) == null)) return;
            main.post(() -> {
                if (connection.snapshot() != owner || !isConnected()) return;
                for (GestureListener listener : gestureListeners)
                    listener.onGestureModeTextFeedback(owner,request,key,deadlineElapsed);
            });
        }
        @Override public void onGestureActivationUnavailable() {
            main.post(()->{
                for(GestureListener listener:gestureListeners)listener.onGestureActivationUnavailable();
            });
        }
        @Override public int getShizukuAuthorizationState() {
            try {
                if (!Shizuku.pingBinder()) return -1;
                return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED ? 1 : 0;
            } catch (RuntimeException unavailable) {
                return -1;
            }
        }
        @Override
        public void onModeChanged(String mode, String hint, int displayId) {
            main.post(() -> {
                for (GestureListener listener : gestureListeners) {
                    listener.onModeChanged(mode, hint, displayId);
                }
            });
        }

        @Override
        public void onNativeTrackpad(int displayId) {
            main.post(() -> {
                for (GestureListener listener : gestureListeners) {
                    listener.onNativeTrackpad(displayId);
                }
            });
        }

        @Override
        public void onControllerStopped() {
            main.post(() -> {
                for (GestureListener listener : gestureListeners) {
                    listener.onControllerStopped();
                }
            });
        }

        @Override
        public void onControllerStopRequested() {
            main.post(() -> {
                for (GestureListener listener : gestureListeners) {
                    listener.onControllerStopRequested();
                }
            });
        }

        @Override
        public void onHaptic(int type) {
            main.post(() -> {
                for (GestureListener listener : gestureListeners) {
                    listener.onHaptic(type);
                }
            });
        }

        @Override
        public void onDpadSelectArmed(int displayId) {
            main.post(() -> {
                for (GestureListener listener : gestureListeners) {
                    listener.onDpadSelectArmed(displayId);
                }
            });
        }

        @Override
        public void onLongHomeRequested(boolean presenting) {
            main.post(() -> {
                for (GestureListener listener : gestureListeners) {
                    listener.onLongHomeRequested(presenting);
                }
            });
        }

        @Override
        public void onMappedShortcutRequested(boolean presenting, int action, int source) {
            main.post(() -> {
                for (GestureListener listener : gestureListeners) {
                    listener.onMappedShortcutRequested(presenting, action, source);
                }
            });
        }

        @Override
        public void onToolkitSurfaceToggleRequested() {
            main.post(() -> {
                for (GestureListener listener : gestureListeners) {
                    listener.onToolkitSurfaceToggleRequested();
                }
            });
        }

        @Override
        public void onPodWidgetDeckVisibilityChanged(boolean visible, boolean previewMode) {
            main.post(() -> {
                for (GestureListener listener : gestureListeners) {
                    listener.onPodWidgetDeckVisibilityChanged(visible, previewMode);
                }
            });
        }

        @Override
        public void onPodWidgetDeckPageChanged(int page) {
            main.post(() -> {
                for (GestureListener listener : gestureListeners) {
                    listener.onPodWidgetDeckPageChanged(page);
                }
            });
        }

        @Override public void onPodWidgetRestoreResult(int requestId,int origin,int page,int result){
            Object identity=getConnectionIdentity();
            main.post(()->{
                if(identity==null||identity!=getConnectionIdentity())return;
                for(GestureListener listener:gestureListeners)listener.onPodWidgetRestoreResult(requestId,origin,page,result);
            });
        }

        @Override public void onWidgetDisconnectFrameRequested(long request,long until){
            Object identity=getConnectionIdentity();
            main.post(()->{
                if(identity==null||identity!=getConnectionIdentity()||android.os.SystemClock.elapsedRealtime()>=until)return;
                for(GestureListener listener:gestureListeners)listener.onWidgetDisconnectFrameRequested(request,until);
            });
        }

        @Override
        public void onPodWidgetDeckAction(int action) {
            if(action==1903)return; // Remote Controls uses the helper-bound callback below.
            if(LgRemotePanel.token(action)){
                int uid=android.os.Binder.getCallingUid();
                if(uid!=0 && uid!=2000)return;
                Object session=getConnectionIdentity();
                main.post(()->{if(session!=null && session==getConnectionIdentity())
                    for(GestureListener listener:gestureListeners)listener.onPodWidgetDeckAction(action);});
                return;
            }
            main.post(() -> {
                for (GestureListener listener : gestureListeners) {
                    listener.onPodWidgetDeckAction(action);
                }
            });
        }

        @Override public void onPodAccessPanelAction(IBinder helper,long pageSession,long revision,int action){
            int caller=android.os.Binder.getCallingUid();if(caller!=0&&caller!=2000)return;
            RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
            if(session==null||helper==null||!session.remote.asBinder().equals(helper)||pageSession<=0||revision<0||action<400||action>PodAccessState.REMOVE_ROOT
                    ||revision==0&&action!=400&&action!=401)return;
            main.post(()->{if(connection.snapshot()==session)for(GestureListener listener:gestureListeners)
                listener.onPodAccessPanelAction(session,pageSession,revision,action);});
        }
        @Override public void onPodDrawStroke(IBinder helper,float[] points,int fingers,long durationMs,boolean tap) {
            int caller=android.os.Binder.getCallingUid();
            if(caller!=0&&caller!=2000)return;
            RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
            if(session==null||helper==null||!session.remote.asBinder().equals(helper)||points==null
                    ||points.length<2||points.length%2!=0||points.length>DrawStrokeCapture.MAX_POINTS*2
                    ||fingers<1||fingers>5||durationMs<0||durationMs>DrawStrokeCapture.MAX_STROKE_MS+1000L)return;
            for(float value:points)if(!Float.isFinite(value)||value<-64f||value>480f)return;
            float[] copy=points.clone();
            main.post(()->{if(connection.snapshot()==session)for(GestureListener listener:gestureListeners)
                listener.onPodDrawStroke(copy,fingers,durationMs,tap);});
        }
        @Override public void onPodDrawStroke2(IBinder helper,float[] points,int fingers,long durationMs,int tapFingers,int windowMode) {
            int caller=android.os.Binder.getCallingUid();
            if(caller!=0&&caller!=2000)return;
            RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
            if(session==null||helper==null||!session.remote.asBinder().equals(helper)||!validDrawPoints(points)
                    ||fingers<1||fingers>5||durationMs<0||durationMs>DrawStrokeCapture.MAX_STROKE_MS+1000L
                    ||tapFingers<0||tapFingers>fingers||windowMode<ExternalShortcutPolicy.UNKNOWN
                    ||windowMode>ExternalShortcutPolicy.SINGLE)return;
            float[] copy=points.clone();
            main.post(()->{if(connection.snapshot()==session)for(GestureListener listener:gestureListeners)
                listener.onPodDrawStroke2(copy,fingers,durationMs,tapFingers,windowMode);});
        }
        @Override public void onPodDrawStroke3(IBinder helper,float[] points,int fingers,long durationMs,int tapFingers,int windowMode,int flags) {
            int caller=android.os.Binder.getCallingUid();
            if(caller!=0&&caller!=2000)return;
            RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
            if(session==null||helper==null||!session.remote.asBinder().equals(helper)||!validDrawPoints(points)
                    ||fingers<1||fingers>5||durationMs<0||durationMs>DrawStrokeCapture.MAX_STROKE_MS+60_000L
                    ||tapFingers<0||tapFingers>fingers||windowMode<ExternalShortcutPolicy.UNKNOWN
                    ||windowMode>ExternalShortcutPolicy.SINGLE||flags<0||flags>3)return;
            float[] copy=points.clone();
            main.post(()->{if(connection.snapshot()==session)for(GestureListener listener:gestureListeners)
                listener.onPodDrawStroke3(copy,fingers,durationMs,tapFingers,windowMode,flags);});
        }
        @Override public void onPodDrawProgress2(IBinder helper,int strokeId,int start,float[] points,int fingers,long sentUptime) {
            int caller=android.os.Binder.getCallingUid();
            if(caller!=0&&caller!=2000)return;
            RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
            if(session==null||helper==null||!session.remote.asBinder().equals(helper)||!validDrawPoints(points)
                    ||fingers<1||fingers>5||start<0||start>=DrawStrokeCapture.MAX_POINTS
                    ||start+points.length/2>DrawStrokeCapture.MAX_POINTS)return;
            float[] copy=points.clone();
            main.post(()->{if(connection.snapshot()==session)for(GestureListener listener:gestureListeners)
                listener.onPodDrawProgress2(strokeId,start,copy,fingers,sentUptime);});
        }
        // The finished stroke with each finger's own path.
        @Override public void onPodDrawStroke4(IBinder helper,float[] points,int fingers,long durationMs,int tapFingers,int windowMode,
                int flags,float[] fingerPoints,int[] fingerCounts) {
            onPodDrawStroke5(helper,points,fingers,durationMs,tapFingers,windowMode,
                    flags|DrawStrokeCapture.FLAG_RECORDER_ONLY,fingerPoints,fingerCounts,-1,-1);
        }
        @Override public void onPodDrawStroke5(IBinder helper,float[] points,int fingers,long durationMs,int tapFingers,int windowMode,
                int flags,float[] fingerPoints,int[] fingerCounts,long revision,long at) {
            int caller=android.os.Binder.getCallingUid();
            if(caller!=0&&caller!=2000)return;
            RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
            if(session==null||helper==null||!session.remote.asBinder().equals(helper)||!validDrawPoints(points)
                    ||fingers<1||fingers>5||durationMs<0||durationMs>DrawStrokeCapture.MAX_STROKE_MS+60_000L
                    ||tapFingers<0||tapFingers>fingers||windowMode<ExternalShortcutPolicy.UNKNOWN
                    ||windowMode>3||flags<0||flags>(3|DrawStrokeCapture.FLAG_RECORDER_ONLY))return;
            float[][] fingerPaths=splitFingerPaths(fingerPoints,fingerCounts,fingers);
            if(fingerPaths==INVALID_FINGERS)return;
            float[] copy=points.clone();
            Runnable deliver = () -> {
                if (connection.snapshot()==session) for (GestureListener listener:gestureListeners)
                    listener.onPodDrawStroke4(copy,fingers,durationMs,tapFingers,windowMode,flags,fingerPaths);
            };
            if ((flags & DrawStrokeCapture.FLAG_RECORDER_ONLY)!=0 || tapFingers!=0 || windowMode<0)
                main.post(deliver);
            else deliverShortcut(session,windowMode,revision,at,deliver);
        }
        // Live preview tracks (0 = midpoint, 1.. = each finger).
        @Override public void onPodDrawProgress3(IBinder helper,int strokeId,int[] starts,float[] points,int[] counts,int fingers,
                long sentUptime) {
            int caller=android.os.Binder.getCallingUid();
            if(caller!=0&&caller!=2000)return;
            RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
            if(session==null||helper==null||!session.remote.asBinder().equals(helper)||fingers<1||fingers>5
                    ||starts==null||counts==null||starts.length!=counts.length||starts.length<1
                    ||starts.length>1+DrawStrokeCapture.MAX_FINGERS||points==null||points.length%2!=0)return;
            int total=0;
            for(int t=0;t<counts.length;t++){
                int limit=t==0?DrawStrokeCapture.MAX_POINTS:DrawStrokeCapture.MAX_FINGER_POINTS;
                if(counts[t]<0||counts[t]>limit||starts[t]<0||starts[t]>limit-counts[t])return;
                total+=counts[t];
            }
            if(total*2!=points.length||!validPodValues(points))return;
            float[][] tracks=new float[counts.length][];
            for(int t=0,at=0;t<counts.length;t++){
                tracks[t]=java.util.Arrays.copyOfRange(points,at,at+counts[t]*2);
                at+=counts[t]*2;
            }
            int[] startsCopy=starts.clone();
            main.post(()->{if(connection.snapshot()==session)for(GestureListener listener:gestureListeners)
                listener.onPodDrawProgress3(strokeId,startsCopy,tracks,fingers,sentUptime);});
        }
        @Override public void onPodDrawEndHold(IBinder helper,float[] points,int fingers,int windowMode) {
            int caller=android.os.Binder.getCallingUid();
            if(caller!=0&&caller!=2000)return;
            RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
            if(session==null||helper==null||!session.remote.asBinder().equals(helper)||!validDrawPoints(points)
                    ||fingers<1||fingers>5||windowMode<ExternalShortcutPolicy.UNKNOWN||windowMode>ExternalShortcutPolicy.SINGLE)return;
            float[] copy=points.clone();
            main.post(()->{if(connection.snapshot()==session)for(GestureListener listener:gestureListeners)
                listener.onPodDrawEndHold(copy,fingers,windowMode);});
        }
        @Override public void onPodWallpaperFraming(IBinder helper,float zoom,float panX,float panY) {
            int caller=android.os.Binder.getCallingUid();
            if(caller!=0&&caller!=2000)return;
            RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
            if(session==null||helper==null||!session.remote.asBinder().equals(helper)
                    ||!Float.isFinite(zoom)||!Float.isFinite(panX)||!Float.isFinite(panY)
                    ||zoom<PodWallpaperLayout.MIN_ZOOM||zoom>PodWallpaperLayout.MAX_ZOOM
                    ||Math.abs(panX)>4000f||Math.abs(panY)>4000f)return;
            main.post(()->{if(connection.snapshot()==session)for(GestureListener listener:gestureListeners)
                listener.onPodWallpaperFraming(zoom,panX,panY);});
        }
        @Override public void onPodDrawProgress(IBinder helper,float[] points,int fingers) {
            int caller=android.os.Binder.getCallingUid();
            if(caller!=0&&caller!=2000)return;
            RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
            if(session==null||helper==null||!session.remote.asBinder().equals(helper)||!validDrawPoints(points)
                    ||fingers<1||fingers>5)return;
            float[] copy=points.clone();
            main.post(()->{if(connection.snapshot()==session)for(GestureListener listener:gestureListeners)
                listener.onPodDrawProgress(copy,fingers);});
        }
        @Override public void onPodTimeToolAction(IBinder helper,long pageSession,int mode,int selectedField,int action,long stateRevision,long eventUptime) {
            int caller=android.os.Binder.getCallingUid();
            if(caller!=0&&caller!=2000)return;
            long now=SystemClock.uptimeMillis();
            RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
            if(session==null||helper==null||!session.remote.asBinder().equals(helper)||pageSession<=0
                    ||mode!=1||selectedField<0||selectedField>2||(action!=6&&action!=7)||stateRevision<=0
                    ||eventUptime<0||now<eventUptime||now-eventUptime>250L)return;
            main.post(()->{
                long deliveredAt=SystemClock.uptimeMillis();
                if(connection.snapshot()!=session||deliveredAt<eventUptime||deliveredAt-eventUptime>250L)return;
                for(GestureListener listener:gestureListeners)
                    listener.onPodTimeAdjust(session,pageSession,mode,selectedField,action,stateRevision,eventUptime);
            });
        }
        @Override public void onPodSetupCancel(IBinder helper, int page, long shownToken) {
            int caller = android.os.Binder.getCallingUid();
            if (caller != 0 && caller != 2000) return;
            RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
            if (session == null || helper == null || !session.remote.asBinder().equals(helper) || shownToken < 0L
                    || page != AndroidWidgetStore.PAGE && page != WidgetPages.WALLPAPER) return;
            main.post(() -> {
                if (connection.snapshot() == session) for (GestureListener listener : gestureListeners)
                    listener.onPodSetupCancel(page, shownToken);
            });
        }
        @Override public void onPodSettingsAction(IBinder helper, long pageSession, int action, int value) {
            int caller = android.os.Binder.getCallingUid();
            if (caller != 0 && caller != 2000) return;
            RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
            if (session == null || helper == null || !session.remote.asBinder().equals(helper) || pageSession <= 0
                    || !(action == -1 || action == 0 || action >= 2000 && action <= 2003 || action == PodSettingsLayout.RESET_BRIGHTNESS
                        || action == PodSettingsLayout.LOW_POWER_STANDBY
                        || PodWidgetSetupLayout.isAction(action))
                    || action == 2000 && !PodBrightnessPolicy.validPercent(value)) return;
            main.post(() -> {
                if (connection.snapshot() == session) for (GestureListener listener : gestureListeners)
                    listener.onPodSettingsAction(session, pageSession, action, value);
            });
        }
        @Override public void onPodPreviewTap(IBinder helper, int token, long uptime) {
            int caller = android.os.Binder.getCallingUid();
            if ((caller != 0 && caller != 2000) || !PodCameraWidget.testToken(token)) return;
            RemoteConnection.Session<IPrivilegedService,Backend> session = connection.snapshot();
            if (session == null || helper == null || !session.remote.asBinder().equals(helper)) return;
            main.post(() -> {
                boolean entry = token == PodCameraWidget.ENTER_CAMERA;
                long age = (entry ? android.os.SystemClock.elapsedRealtime() : android.os.SystemClock.uptimeMillis()) - uptime;
                if (connection.snapshot() != session || age < 0 || age > 500L) return;
                for (GestureListener listener : gestureListeners) {
                    if (entry) listener.onPodCameraEntry(session, uptime + 500L);
                    else listener.onPodPreviewTap(session, token);
                }
            });
        }
        @Override public void onRemoteControlsAction(IBinder helper,int action){
            int caller=android.os.Binder.getCallingUid();if(caller!=0&&caller!=2000)return;
            RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
            if(action!=1903||session==null||helper==null||!session.remote.asBinder().equals(helper))return;
            main.post(()->{if(connection.snapshot()==session)for(GestureListener listener:gestureListeners)
                listener.onPodWidgetDeckAction(action);});
        }
        @Override public void onPodBluetoothPairingEvent(IBinder helper, long operation, long challenge,
                int event, int reason, int variant, int key, String address, String label, long deadlineElapsed) {
            acceptPodBluetoothPairingEvent(helper, operation, 0, challenge, event, reason, variant, key,
                    address, label, deadlineElapsed);
        }
        @Override public void onPodBluetoothObservedPairingEvent(IBinder helper, long operation,
                long observationId, long challenge, int event, int reason, int variant, int key,
                String address, String label, long deadlineElapsed) {
            acceptPodBluetoothPairingEvent(helper, operation, observationId, challenge, event, reason,
                    variant, key, address, label, deadlineElapsed);
        }
        @Override public void onPodMediaSeek(String identity,int permille){
            main.post(()->{for(GestureListener listener:gestureListeners)listener.onPodMediaSeek(identity,permille);});
        }
        @Override public void onPodMediaControlBound(IBinder helper,String token,int action){
            int caller=android.os.Binder.getCallingUid();if(caller!=0&&caller!=2000)return;
            RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
            if(session==null||helper==null||!session.remote.asBinder().equals(helper)
                    ||!MediaCommandIdentity.valid(token)||action<1||action>MediaWidgetLayout.PAUSE)return;
            main.post(()->{if(connection.snapshot()==session)for(GestureListener listener:gestureListeners)
                listener.onPodMediaControlBound(token,action);});
        }
        @Override public void onPodMediaSeekBound(IBinder helper,String token,String identity,int permille){
            int caller=android.os.Binder.getCallingUid();if(caller!=0&&caller!=2000)return;
            RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
            if(session==null||helper==null||!session.remote.asBinder().equals(helper)
                    ||!MediaCommandIdentity.valid(token)||!MediaCommandIdentity.valid(identity)
                    ||permille<0||permille>1000)return;
            main.post(()->{if(connection.snapshot()==session)for(GestureListener listener:gestureListeners)
                listener.onPodMediaSeekBound(token,identity,permille);});
        }

        @Override public void onPodWidgetScreenshot(byte[] imagePng) {
            if (imagePng == null || imagePng.length > WidgetScreenshotFrame.MAX_PNG_BYTES) return;
            main.post(() -> {
                for (GestureListener listener : gestureListeners) listener.onPodWidgetScreenshot(imagePng);
            });
        }

        @Override public void onPodWidgetDeckOrderChanged(int[] expectedPages, int[] orderedPages) {
            if (!WidgetShortcutOrder.sameMembers(expectedPages, orderedPages)) return;
            int[] before = expectedPages.clone(), after = orderedPages.clone();
            main.post(() -> { for (GestureListener listener : gestureListeners)
                listener.onPodWidgetDeckOrderChanged(before.clone(), after.clone()); });
        }
        @Override public void onPodWidgetDeckResetOrder(int[] expectedPages) {
            if(!WidgetShortcutOrder.valid(expectedPages))return;
            int[] expected=expectedPages.clone();main.post(()->{
                for(GestureListener listener:gestureListeners)listener.onPodWidgetDeckResetOrder(expected.clone());
            });
        }
        @Override public void onPodWidgetNavigationRequest(String expected,int action,int page,int[] ordered){
            if(WidgetNavigationState.parse(expected)==null||ordered==null||ordered.length>WidgetPages.COUNT)return;
            int[] copy=ordered.clone();main.post(()->{for(GestureListener listener:gestureListeners)
                listener.onPodWidgetNavigationRequest(expected,action,page,copy.clone());});
        }
        @Override public void onPodWidgetScreenshotCaptured(int id,byte[] image){
            if(image==null||image.length>WidgetScreenshotFrame.MAX_PNG_BYTES)return;
            byte[] copy=image.clone();main.post(()->{for(GestureListener listener:gestureListeners)listener.onPodWidgetScreenshotCaptured(id,copy);});
        }
        @Override public void onRendererFormatHandoff(long[] handoff){
            // Only the privileged helper (shell or root) reports; the store keeps the newest.
            int caller=android.os.Binder.getCallingUid();
            if((caller!=0&&caller!=2000)||handoff==null||handoff.length!=InairFeedbackLayout.HANDOFF_FIELDS)return;
            long[] copy=handoff.clone();main.post(()->{if(context!=null)RendererFormatHandoffStore.save(context,copy);});
        }
        @Override public void onPodScreenScreenshotCaptured(int id,byte[] image){
            if(image==null||image.length>WidgetScreenshotFrame.MAX_PNG_BYTES)return;
            byte[] copy=image.clone();main.post(()->{for(GestureListener listener:gestureListeners)listener.onPodScreenScreenshotCaptured(id,copy);});
        }

        @Override
        public void onSketchSettingsChanged(int brushSize, int eraserSize,
                int brushColor, int backgroundColor, int lastMenu,
                boolean eraserSelected) {
            main.post(() -> {
                for (GestureListener listener : gestureListeners) {
                    listener.onSketchSettingsChanged(brushSize, eraserSize,
                            brushColor, backgroundColor, lastMenu,
                            eraserSelected);
                }
            });
        }

        @Override
        public void onSketchDocumentChanged(byte[] imagePng) {
            main.post(() -> {
                for (GestureListener listener : gestureListeners) {
                    listener.onSketchDocumentChanged(imagePng);
                }
            });
        }

        @Override
        public void onDisplayModeMenuVisibilityChanged(
                boolean visible, int displayId, int dismissReason) {
            main.post(() -> {
                for (GestureListener listener : gestureListeners) {
                    listener.onDisplayModeMenuVisibilityChanged(
                            visible, displayId, dismissReason);
                }
            });
        }

        @Override
        public void onDisplayModeDpadChanged(boolean enabled) {
            main.post(() -> {
                for (GestureListener listener : gestureListeners) {
                    listener.onDisplayModeDpadChanged(enabled);
                }
            });
        }

        @Override
        public void onDisplayModeResult(String title, String detail, int displayId) {
            main.post(() -> {
                for (GestureListener listener : gestureListeners) {
                    listener.onDisplayModeResult(title, detail, displayId);
                }
            });
        }

        @Override public boolean onWindowDistanceRuleSaved(IBinder helper, float distance,
                boolean applyDistance, int timing) {
            if (!WindowSceneControl.validTiming(timing)
                    || (!Float.isNaN(distance) && !WindowSceneControl.valid(distance))) return false;
            RemoteConnection.Session<IPrivilegedService, Backend> owner = connection.snapshot();
            if (owner == null || helper == null || !owner.remote.asBinder().equals(helper))
                return false;
            if (!AppPreferences.saveWindowDistanceRule(context, distance, applyDistance, timing))
                return false;
            main.post(() -> {
                if (connection.snapshot() != owner || !isConnected()) return;
                configureWindowSceneAutomationFromPreferences();
                if (WindowSceneControl.valid(distance)) {
                    for (GestureListener listener : gestureListeners)
                        listener.onWindowDistanceSaved(distance);
                }
            });
            return true;
        }

        @Override public boolean onWindowDistanceSaved(IBinder helper, float distance) {
            if (!WindowSceneControl.valid(distance)) return false;
            RemoteConnection.Session<IPrivilegedService, Backend> owner = connection.snapshot();
            if (owner == null || helper == null || !owner.remote.asBinder().equals(helper))
                return false;
            if (!AppPreferences.savePreferredWindowDistance(context, distance)) return false;
            main.post(() -> {
                if (connection.snapshot() != owner || !isConnected()) return;
                configureWindowSceneAutomationFromPreferences();
                for (GestureListener listener : gestureListeners)
                    listener.onWindowDistanceSaved(distance);
            });
            return true;
        }

        /**
         * The helper's durable ownership journal for background-start exemptions: owned=true is
         * written (and committed) before the helper turns one on, owned=false after it confirmed
         * the reset. Only the connected helper of the selected backend may write it.
         */
        @Override public boolean onBackgroundStartExemption(IBinder helper, String packageName,
                boolean owned) {
            RemoteConnection.Session<IPrivilegedService, Backend> owner = connection.snapshot();
            int callerUid = android.os.Binder.getCallingUid();
            if (owner == null || helper == null || !owner.remote.asBinder().equals(helper)
                    || !((owner.backend == Backend.SHIZUKU && callerUid == 2000)
                        || ((owner.backend == Backend.SUI || owner.backend == Backend.ROOT)
                            && callerUid == 0))
                    || !LaunchTarget.validPackage(packageName)) return false;
            return owned ? LaunchPermissions.markPending(context, packageName)
                    : LaunchPermissions.clearPending(context, packageName);
        }
        @Override public void onPodAndroidWidgetResize(IBinder helper, int width, int height) {
            // Only the current helper (shell or root) reports; the widget store clamps the size.
            int caller = android.os.Binder.getCallingUid();
            RemoteConnection.Session<IPrivilegedService, Backend> owner = connection.snapshot();
            if ((caller != 0 && caller != 2000) || owner == null || helper == null
                    || !owner.remote.asBinder().equals(helper)
                    || width < 60 || height < 60 || width > AndroidWidgetStore.MAX_LAYOUT
                    || height > AndroidWidgetStore.MAX_LAYOUT) return;
            main.post(() -> {
                if (connection.snapshot() != owner) return;
                for (GestureListener listener : gestureListeners) listener.onPodAndroidWidgetResize(width, height);
            });
        }
        @Override public void onPodCameraZoom(IBinder helper, float zoom, float centerX, float centerY) {
            // Only the current helper (shell or root) reports; values are re-clamped by the camera page.
            int caller = android.os.Binder.getCallingUid();
            RemoteConnection.Session<IPrivilegedService, Backend> owner = connection.snapshot();
            if ((caller != 0 && caller != 2000) || owner == null || helper == null
                    || !owner.remote.asBinder().equals(helper)
                    || !Float.isFinite(zoom) || !Float.isFinite(centerX) || !Float.isFinite(centerY)) return;
            main.post(() -> {
                if (connection.snapshot() != owner) return;
                for (GestureListener listener : gestureListeners) listener.onPodCameraZoom(zoom, centerX, centerY);
            });
        }
        @Override public void onPodBluetoothTouch(IBinder helper,long page,long host,long revision,
                int generation,long sequence,long eventTime,boolean valid,boolean cancelled,int[] ids,float[] xs,float[] ys){
            acceptPodBluetoothTouch(helper,page,host,revision,generation,sequence,eventTime,valid,cancelled,ids,xs,ys);
        }
        @Override public void onPodBluetoothControl(IBinder helper,long page,long host,long revision,int action){
            acceptPodBluetoothControl(helper,page,host,revision,action);
        }
    };

    private final Shizuku.OnBinderReceivedListener binderReceivedListener = () -> {
        boolean running = false, authorized = false;
        startupShizukuPermission=-1;
        setShizukuStoppedByUser(false); // Shizuku runs again: normal reconnects resume
        restartGuard.reset(); // A new Shizuku start is a fresh start
        try {
            running = Shizuku.pingBinder();
            if (running) {
                authorized = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
                startupShizukuPermission=authorized?1:0;
                ShizukuStartFallback.confirmRunning(context);
            }
        } catch (RuntimeException unavailable) {
            Log.w(TAG, "Could not confirm Shizuku startup connection");
        }
        handleShizukuServerAvailable(running, authorized);
    };

    private void handleShizukuServerAvailable(boolean running, boolean authorized) {
        // A live helper from the previous server must not satisfy isConnected() for its replacement.
        // Retire only this client's attachment. The ordinary bounded recovery below checks the new grant.
        if (shizukuConnector.obsoleteSource(running && authorized)) {
            var previous = connection.snapshot();
            if (previous != null && (previous.backend == Backend.SHIZUKU || previous.backend == Backend.SUI))
                connection.detach(previous);
            shizukuBound = false;
            if (!rootSelectionPending && currentBackend() != Backend.ROOT) binding = false;
            cancelShizukuAttachment();
        }
        if (shizukuRetryPaused) {
            recordShizukuDiagnostic("shizuku_binder_after_pause",
                    "server Binder arrived after active retries paused");
        }
        cancelShizukuReconnect(true);
        if (pairSwitch == null || !pairSwitch.attaching) cancelShizukuProviderCheck();
        if (running && AppPreferences.getPrivilegeMode(context) == AppPreferences.PrivilegeMode.SHIZUKU) {
            if (shizukuReconnectWindow.serverAvailable(true, authorized, isConnected(),
                    android.os.SystemClock.elapsedRealtime())) {
                Log.i(TAG, "Live Shizuku Binder reopened bounded helper recovery; controller state unchanged");
            }
            connectSelected(false);
        }
        notifyChanged();
    }
    private final Shizuku.OnBinderDeadListener binderDeadListener = () -> {
        cancelPairSwitch(null);
        ShizukuServerStops.record(context);  // The stop time survives the Pod's short main log
        startupShizukuPermission=-1;
        if (pendingSetupAuthorization != null) cancelShizukuPermissionSelection();
        cancelShizukuProviderCheck();
        cancelShizukuAttachment();
        if (currentBackend() == Backend.SHIZUKU || currentBackend() == Backend.SUI) {
            connection.detach();
            if (!rootSelectionPending) binding = false;
            shizukuBound = false;
        }
        notifyChanged();
        scheduleShizukuReconnect("Shizuku binder died");
    };
    // The UI explicitly submits Pair & switch. A popup result only starts checking readiness.
    private PairSwitch pairSwitch;
    private Activity pairOwner;
    private IBinder pairServer;
    private int pairRequest = 8100;
    private final Runnable pairTick = this::checkPairSwitch;

    void pairSubmitted(Activity owner) {
        cancelPairSwitch(null);
        if (ShizukuPairingRelay.sentThisPeriod()) BootRecoveryCoordinator.skipDisplayStartup(context);
        if (owner == null || owner.isFinishing() || owner.isDestroyed()
                || !ShizukuPairingRelay.sentThisPeriod() || !pairAvailable()
                || AppPreferences.getPrivilegeMode(context) != AppPreferences.PrivilegeMode.ROOT) return;
        pairOwner = owner;
        pairSwitch = new PairSwitch(ShizukuPairingRelay.waitingGeneration(), ShizukuPairingRelay.senderUid(),
                ++pairRequest, android.os.SystemClock.elapsedRealtime());
        ShizukuPairingRelay.switchStatus(pairSwitch.generation, "Waiting for the pairing result…");
        main.postDelayed(pairTick, 1000);
    }

    private boolean pairAvailable() {
        return !RootTurnOff.running() && !rootSelectionPending && !shizukuLifecycleBusy
                && !isRootBootMutationBusy() && !shizukuPermissionPending && !suiInterface()
                && !shizukuBound;
    }

    boolean pairSwitchPending() { return pairSwitch != null; }

    private boolean pairCurrent() {
        return pairSwitch != null && pairOwner != null && !pairOwner.isDestroyed() && !pairOwner.isFinishing()
                && pairSwitch.current(android.os.SystemClock.elapsedRealtime(), ShizukuPairingRelay.waitingGeneration(),
                AppPreferences.getPrivilegeMode(context) == AppPreferences.PrivilegeMode.ROOT, pairAvailable());
    }

    void pairSignal(int generation, int uid, ShizukuPairingCodes.State signal) {
        PairSwitch pending = pairSwitch;
        if (pending == null) return;
        if (pending.generation != generation || pending.uid != uid
                || signal == ShizukuPairingCodes.State.FAILED || signal == ShizukuPairingCodes.State.SEARCHING) {
            cancelPairSwitch(null);
        } else if (!pending.result && (signal == ShizukuPairingCodes.State.FINISHED
                || signal == ShizukuPairingCodes.State.SUCCEEDED)) {
            pending.result = true;
            ShizukuPairingRelay.switchStatus(generation, "Checking for Shizuku… If needed, open " + ShizukuApp.name() + " and tap Start.");
            main.removeCallbacks(pairTick);
            main.post(pairTick);
        }
    }

    void cancelPairSwitch(Activity owner) {
        if (pairSwitch == null || owner != null && pairOwner != owner) return;
        PairSwitch pending = pairSwitch;
        clearPairSwitch();
        if (pending.attaching) {
            shizukuConnector.cancel();
            shizukuProviderChecking = false;
            binding = false;
        }
        ShizukuPairingRelay.switchStatus(pending.generation,
                "Toolkit didn’t switch. Once Shizuku is running, tap Shizuku in Toolkit.");
    }

    private void clearPairSwitch() {
        main.removeCallbacks(pairTick);
        pairSwitch = null;
        pairServer = null;
        pairOwner = null;
    }

    private void checkPairSwitch() {
        PairSwitch pending = pairSwitch;
        if (pending == null) return;
        main.removeCallbacks(pairTick);
        try {
            if (!pairCurrent()) { cancelPairSwitch(null); return; }
            boolean live = pending.result && Shizuku.pingBinder();
            if (live && pairServer == null) pairServer = Shizuku.getBinder();
            if (pairServer != null && pairServer != Shizuku.getBinder()) { cancelPairSwitch(null); return; }
            boolean allowed = live && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
            switch (pending.next(true, live, allowed, pairOwner.hasWindowFocus() || ShizukuPairingActivity.resultVisible(pending.generation))) {
                case CANCEL -> { cancelPairSwitch(null); return; }
                case REQUEST -> {
                    if (!ShizukuPairingRelay.sameManager(context, pending.uid)) { cancelPairSwitch(null); return; }
                    ShizukuPairingRelay.switchStatus(pending.generation, "Allow Toolkit in Shizuku to connect.");
                    Shizuku.requestPermission(pending.request);
                }
                case ATTACH -> {
                    if (!ShizukuPairingRelay.sameManager(context, pending.uid) || !shizukuConnector.start()) {
                        cancelPairSwitch(null);
                        return;
                    }
                    ShizukuPairingRelay.switchStatus(pending.generation, "Connecting Toolkit to Shizuku…");
                }
                case WAIT -> { }
            }
        } catch (RuntimeException unavailable) {
            cancelPairSwitch(null);
            return;
        }
        if (pairSwitch == pending) main.postDelayed(pairTick, pending.result ? 500 : 1000);
    }

    private boolean finishPairSwitch(IPrivilegedService helper, IBinder source, int uid) {
        PairSwitch pending = pairSwitch;
        try {
            if (!pending.canCommit(pairCurrent(), source == pairServer && source == Shizuku.getBinder(),
                    Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
                            && ShizukuPairingRelay.sameManager(context, pending.uid),
                    (uid == 0 || uid == 2000) && helper.asBinder().isBinderAlive()
                            && helper.asBinder().pingBinder())) return false;
        } catch (RuntimeException unavailable) { return false; }
        var old = connection.snapshot();
        if (old != null && old.backend != Backend.ROOT) return false;
        // Same liveness check as isModeReady, before any teardown. attach swaps an in-memory reference.
        if (!pairCurrent() || Shizuku.getBinder() != source) return false;
        connection.attach(helper, uid == 0 ? Backend.SUI : Backend.SHIZUKU);
        clearPairSwitch();
        // Keep the verified Shizuku connection while retiring the old Root session.
        cancelRootReconnect(true);
        rootBindGeneration++;
        if (old != null) destroyHelper(old.remote);
        releaseRootConnection(old == null ? Backend.NONE : old.backend);
        rootBound = false;
        AppPreferences.setPrivilegeMode(context, AppPreferences.PrivilegeMode.SHIZUKU);
        return true;
    }

    private final Shizuku.OnRequestPermissionResultListener permissionListener =
            (requestCode, result) -> {
                boolean granted = result == PackageManager.PERMISSION_GRANTED;
                if (pairSwitch != null && pairSwitch.requested && pairSwitch.request == requestCode) {
                    if (!granted) cancelPairSwitch(null);
                    else checkPairSwitch();
                    return;
                }
                SetupAuthorization setup = pendingSetupAuthorization;
                boolean currentSetup = setup != null && setupAuthorizationCurrent(setup);
                if (requestCode == SHIZUKU_REQUEST
                        || requestCode == SHIZUKU_SETUP_REQUEST && currentSetup)
                    startupShizukuPermission = granted ? 1 : 0;
                int pendingCode = setup == null ? SHIZUKU_REQUEST : SHIZUKU_SETUP_REQUEST;
                if (requestCode == pendingCode && shizukuPermissionPending) {
                    shizukuPermissionPending = false;
                    pendingSetupAuthorization = null;
                    shizukuPermissionGeneration++;
                    if (granted) {
                        if (setup == null) selectShizuku(null);
                        else if (currentSetup) attachAuthorizedSetup();
                    } else {
                        shizukuSelectionFailure = "Access not granted · current mode kept";
                    }
                }
                notifyChanged();
            };

    private final class RootConnection implements ServiceConnection {
        private final int generation;
        private final long until;
        private boolean validating, attached;

        RootConnection(int generation, long until) {
            this.generation = generation;
            this.until = until;
        }

        private boolean current() {
            return rootConnection == this && generation == rootBindGeneration && !RootTurnOff.running()
                    && android.os.SystemClock.elapsedRealtime() < until;
        }

        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (!current() || validating || attached) return;
            validating = true;
            IPrivilegedService candidate = IPrivilegedService.Stub.asInterface(binder);
            if (!rootHandshake.start(main, binder, candidate, gestureCallback, this::current,
                    result -> checked(candidate, result))) failRootCheck("Root helper busy · try again");
        }

        private void checked(IPrivilegedService candidate, RootHandshake.Result result) {
            if (!current() || attached) return;
            if (!rootSelectionPending && AppPreferences.getPrivilegeMode(context)
                    != AppPreferences.PrivilegeMode.ROOT) {
                failRootCheck("Root check canceled");
                return;
            }
            if (result != RootHandshake.Result.READY || !candidate.asBinder().isBinderAlive()) {
                failRootCheck(result == RootHandshake.Result.VERSION
                        ? "Root helper update pending · reconnecting" : "Root connection not confirmed");
                scheduleRootReconnect("root validation failed");
                return;
            }
            attached = true;
            if (rootSelectionPending) {
                // Keep this new libsu registration out of the older backend's teardown.
                rootSelectionPending = false;
                rootConnection = null;
                disconnect();
                rootConnection = this;
                AppPreferences.setPrivilegeMode(context, AppPreferences.PrivilegeMode.ROOT);
            }
            cancelRootReconnect(true);
            binding = false;
            rootBound = true;
            rootDenied = false;
            rootChecked = true;
            rootFailure = "";
            AppPreferences.setRootPreviouslyGranted(context, true);
            connection.attach(candidate, Backend.ROOT);
            restartGuard.attached(android.os.SystemClock.elapsedRealtime());
            notifyChanged();
            maintainRootBootHelper();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            if (rootConnection != this) return;
            rootConnection = null;
            if (!attached) {
                failRootCheck("Root connection interrupted");
                scheduleRootReconnect("root bind disconnected");
                return;
            }
            rootBindGeneration++;
            if (currentBackend() == Backend.ROOT) {
                connection.detach();
                helperDied("root helper ended");
            }
            if (rootSelectionPending || AppPreferences.getPrivilegeMode(context)
                    == AppPreferences.PrivilegeMode.ROOT) binding = false;
            rootBound = false;
            notifyChanged();
            scheduleRootReconnect("root helper service disconnected");
        }
    }

    private PrivilegeBridge(Context context) {
        this.context = context.getApplicationContext();
        shizukuStoppedByUser = savedShizukuStop();
        shizukuConnector = createShizukuConnector();
        try {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener,main);
            Shizuku.addBinderDeadListener(binderDeadListener,main);
            Shizuku.addRequestPermissionResultListener(permissionListener,main);
        } catch (RuntimeException exception) {
            Log.w(TAG, "Shizuku listeners unavailable", exception);
        }
    }

    private ShizukuHelperConnector createShizukuConnector() {
        Shizuku.UserServiceArgs args=shizukuArgs();
        ExecutorService worker=Executors.newSingleThreadExecutor(task->{
            Thread thread=new Thread(task,"ToolkitShizukuAttach");thread.setDaemon(true);return thread;
        });
        return new ShizukuHelperConnector(main,worker,new ShizukuHelperConnector.Transport() {
            public IBinder server() { return Shizuku.getBinder(); }
            public int sourceUid(IBinder source) {
                if(Shizuku.getBinder()!=source)throw new IllegalStateException("Source changed");
                return Shizuku.getUid();
            }
            public boolean authorized(IBinder source) {
                return source!=null && Shizuku.getBinder()==source && Shizuku.pingBinder()
                        && Shizuku.checkSelfPermission()==PackageManager.PERMISSION_GRANTED;
            }
            public int peek(ServiceConnection callback) {
                // Older servers do not return an attributable version from peek.
                // Keep the normal versioned bind path for them.
                return !Shizuku.isPreV11()&&Shizuku.getVersion()>=13
                        ?Shizuku.peekUserService(args,callback):-1;
            }
            public ShizukuManagerProviderProbe.Result provider() {
                // Sui has no Shizuku app (and no Manager provider): its server is the system-side module itself.
                return suiInterface()?ShizukuManagerProviderProbe.Result.READY:ShizukuManagerProviderProbe.check();
            }
            public void bind(ServiceConnection callback) { Shizuku.bindUserService(args,callback); }
            public void detach(ServiceConnection callback) { Shizuku.unbindUserService(args,callback,false); }
            public IPrivilegedService helper(IBinder binder) { return IPrivilegedService.Stub.asInterface(binder); }
            public void configure(IPrivilegedService helper,IBinder source,
                    java.util.function.BooleanSupplier current) throws Exception {
                if(!current.getAsBoolean() || !authorized(source)
                        || !helper.configureGesturePrivilegeSource(source,true))
                    throw new IllegalStateException("Shizuku source not ready");
                if(!current.getAsBoolean() || !authorized(source))
                    throw new IllegalStateException("Shizuku attachment expired");
                helper.setGestureEventCallback(gestureCallback);
            }
        },()->(pairSwitch != null ? pairCurrent() && pairSwitch.attaching : wantsShizukuRecovery())
                && !rootSelectionPending,
                new ShizukuHelperConnector.Listener() {
            public void progress(ShizukuHelperConnector.Phase phase) {
                binding=true;
                shizukuProviderChecking=true;
                Log.i(TAG,"Shizuku helper connection stage="+phase);
                notifyChanged();
            }
            public void ready(IPrivilegedService helper,IBinder source,int uid) {
                // The existing connector has just verified live authorization and identity.
                PairSwitch pending = pairSwitch;
                if (pending == null && AppPreferences.getPrivilegeMode(context) != AppPreferences.PrivilegeMode.SHIZUKU) {
                    shizukuConnector.cancel();
                    binding = false;
                    shizukuProviderChecking = false;
                    return;
                }
                if (pending != null && !finishPairSwitch(helper, source, uid)) {
                    cancelPairSwitch(null);
                    return;
                }
                cancelShizukuWake();
                startupShizukuPermission=1;
                cancelShizukuReconnect(true);
                binding=false;
                shizukuProviderChecking=false;
                shizukuProviderWaiting=false;
                shizukuBound=true;
                shizukuReconnectWindow.cancel();
                suiAttached=uid==0&&suiInterface();
                if (pending == null) connection.attach(helper,uid==0?Backend.SUI:Backend.SHIZUKU);
                if (pending != null) ShizukuPairingRelay.switchStatus(pending.generation,
                        isModeReady(AppPreferences.PrivilegeMode.SHIZUKU)
                                ? "Toolkit is connected to Shizuku." : "Check Toolkit’s Shizuku connection.");
                restartGuard.attached(android.os.SystemClock.elapsedRealtime());
                notifyChanged();
            }
            public void failed(ShizukuHelperConnector.Failure reason) {
                binding=false;
                shizukuProviderChecking=false;
                if (pairSwitch != null) {
                    pairSwitch.attaching = false;
                    main.removeCallbacks(pairTick);
                    main.postDelayed(pairTick, 750);
                    return;
                }
                shizukuProviderWaiting=reason==ShizukuHelperConnector.Failure.PROVIDER;
                Log.w(TAG,"Shizuku helper connection unavailable: "+reason);
                if(reason!=ShizukuHelperConnector.Failure.PROVIDER||!wakeShizukuManager())
                    scheduleShizukuReconnect("helper connection "+reason);
                notifyChanged();
            }
            public void disconnected(IBinder helper) {
                RemoteConnection.Session<IPrivilegedService,Backend> owner=connection.snapshot();
                if(owner==null || helper==null || owner.remote.asBinder()!=helper
                        || (owner.backend!=Backend.SHIZUKU && owner.backend!=Backend.SUI))return;
                discardFailedConnection(owner,null,"helper service disconnected",true);
            }
            public void idle() { notifyChanged(); }
            public void stalled() { notifyChanged(); }
        },BuildConfig.VERSION_CODE);
    }

    public static PrivilegeBridge get(Context context) {
        if (instance == null) {
            synchronized (PrivilegeBridge.class) {
                if (instance == null) instance = new PrivilegeBridge(context);
            }
        }
        return instance;
    }

    public void addStateListener(Runnable listener) {
        if (listener != null) listeners.addIfAbsent(listener);
    }

    public void removeStateListener(Runnable listener) {
        listeners.remove(listener);
    }

    public void addGestureListener(GestureListener listener) {
        if (listener != null) gestureListeners.addIfAbsent(listener);
    }

    public void removeGestureListener(GestureListener listener) {
        gestureListeners.remove(listener);
    }

    public boolean isConnected() {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if (current == null) return false;
        IBinder binder = current.asBinder();
        if (binder != null && binder.isBinderAlive() && binder.pingBinder()) return true;
        discardFailedConnection(session, null, "stale binder detected", true);
        return false;
    }

    public Backend getBackend() {
        return isConnected() ? currentBackend() : Backend.NONE;
    }

    /** The Shizuku interface is the Sui module's (Sui.init found it at app start). */
    static boolean suiInterface() {
        try { return Sui.isSui(); } catch (RuntimeException | LinkageError unavailable) { return false; }
    }

    /** How the connected Shizuku interface runs (no root, root, Sui); null unless connected through it. */
    public ShizukuKind shizukuKind() {
        Backend backend = getBackend();
        if (backend != Backend.SHIZUKU && backend != Backend.SUI) return null;
        return ShizukuKind.of(backend == Backend.SUI ? 0 : 2000, suiAttached);
    }

    /** {@code rules} are the merged ones (AutomationGroups.effectiveValues): turned-off rules are already out. */
    void setWindowPositionRules(java.util.Map<String,Integer> rules) {
        String[] packages = rules.keySet().toArray(new String[0]);
        int[] values = new int[packages.length];
        for (int i=0;i<packages.length;i++) values[i]=rules.get(packages[i]);
        // Older helpers do not have this transaction; they simply keep INAIR's default.
        callRemote(remote -> remote.getHelperVersion() < 700
                || remote.configureWindowPositionRules(packages, values));
    }

    /** Recenter view / App fullscreen when an app opens; switched-off apps are left out. */
    void setOpenActions(java.util.Map<String,Integer> rules) {  // Merged rules, turned-off ones already out
        java.util.List<String> packages = new java.util.ArrayList<>();
        java.util.List<Integer> values = new java.util.ArrayList<>();
        for (java.util.Map.Entry<String,Integer> rule : rules.entrySet()) {
            int value = rule.getValue() == null ? 0 : rule.getValue();
            if (value < 1 || !PerAppAutomationSettings.validOpen(value) || WindowPositionRules.excluded(rule.getKey()))
                continue;
            packages.add(rule.getKey());
            values.add(value);
        }
        String[] names = packages.toArray(new String[0]);
        int[] actions = values.stream().mapToInt(Integer::intValue).toArray();
        callRemote(remote -> remote.getHelperVersion() < 932 || remote.configureOpenActions(names, actions));
    }

    /**
     * The display triggers' actions in each window mode; switched off sends nothing set, so they never
     * run. A helper before 945 gets the forms it understands: the connect trigger's Single-window actions for both
     * modes, a 3D trigger's actions for the modes where they're set (Single-window's when the two differ).
     */
    void setDisplayTriggers(Context source) {
        if (source == null) return;
        ConnectAutomation.Trigger[] triggers = ConnectAutomation.Trigger.values();
        // 11 values per trigger and mode, in this order: open, gesture, skip, before, after app, desktop,
        // recenter, fan, after desktop, after recenter, after Show. A 945/946 helper gets its 7 (no after-gesture
        // wait any more: gesture mode runs last).
        int[] values = new int[2 * triggers.length * 11];
        int[] separate = new int[2 * triggers.length * 12];
        int[] withAi3d = new int[2 * triggers.length * 13];
        int[] legacy = new int[2 * triggers.length * 7];
        String[] apps = new String[2 * triggers.length];
        ConnectAutomation.Modes[] all = new ConnectAutomation.Modes[triggers.length];
        for (int i = 0; i < triggers.length; i++) {
            all[i] = ConnectAutomation.modes(source, triggers[i]);
            for (int m = 0; m < 2; m++) {
                ConnectAutomation.Rule rule = all[i].in(m == 0 ? PerAppAutomationSettings.SINGLE
                        : PerAppAutomationSettings.MULTI);
                boolean on = rule.on() && rule.configured();
                int base = 11 * (2 * i + m);
                values[base] = on ? rule.open() : ConnectAutomation.NOTHING;
                values[base + 1] = triggerGesture(on, rule);
                values[base + 2] = rule.legacySkip() ? 1 : 0;
                values[base + 3] = on ? rule.waitBefore() : 0;
                values[base + 4] = on && rule.gapAfterApp() ? rule.waitAfterApp() : 0;
                values[base + 5] = on && rule.desktopFirst() ? 1 : 0;
                values[base + 6] = on && rule.recenter() ? 1 : 0;
                values[base + 7] = on ? rule.fan() : PerAppAutomationSettings.UNCHANGED;
                values[base + 8] = on && rule.gapAfterDesktop() ? rule.waitAfterDesktop() : 0;
                values[base + 9] = on && rule.gapAfterRecenter() ? rule.waitAfterRecenter() : 0;
                values[base + 10] = on && rule.gapAfterShow() ? rule.waitAfterShow() : 0;
                int next = 12 * (2 * i + m);
                System.arraycopy(values, base, separate, next, 11);
                separate[next + 2] = rule.skipAppWhenOpen() ? 1 : 0;
                separate[next + 11] = rule.skipDrawerWhenOpen() ? 1 : 0;
                int old = 7 * (2 * i + m);
                legacy[old] = values[base];
                legacy[old + 1] = values[base + 1];
                legacy[old + 2] = values[base + 2];
                legacy[old + 3] = values[base + 3];
                legacy[old + 5] = values[base + 4];
                legacy[old + 6] = values[base + 5];
                int index = 2 * i + m;
                apps[index] = triggerApp(on, rule);
                System.arraycopy(separate, next, withAi3d, 13 * index, 12);
                withAi3d[13 * index + 12] = triggers[i] == ConnectAutomation.Trigger.MODE3D_START
                        && rule.enableAi3d() && !apps[index].isEmpty() && !Ai3dRules.excluded(apps[index]) ? 1 : 0;
            }
        }
        callRemote(remote -> {
            int version = remote.getHelperVersion();
            String[] supportedApps = apps.clone();
            int[] latest = withAi3d;
            if (version >= 1024) {
                latest = withAi3d.clone();
                for (int i = 0; i < triggers.length; i++) {
                    int index = 2 * i;
                    if (apps[index].isEmpty() || ConnectAutomation.shortcut(apps[index])) continue;
                    var rule = all[i].single();
                    if (rule.bringForward()) latest[13 * index + 2] = 2;
                    else if (version >= 1026 && rule.existingApp() == ConnectAutomation.ExistingApp.CLOSE_OTHERS)
                        latest[13 * index + 2] = 3;
                }
            }
            java.util.List<String> orderedApps = all[0].multi().apps();
            if (version < 1016) {
                for (int i = 0; i < supportedApps.length; i++)
                    if (ConnectAutomation.shortcut(supportedApps[i])) supportedApps[i] = "";
                java.util.List<String> packages = new java.util.ArrayList<>();
                for (String target : orderedApps)
                    if (!ConnectAutomation.shortcut(target)) packages.add(target);
                orderedApps = packages;
                if (!apps[1].isEmpty() && !packages.isEmpty()) supportedApps[1] = packages.get(0);
            }
            if (version >= 1010 && !supportedApps[1].isEmpty() && orderedApps.size() > 1) {
                String[] ordered = java.util.Arrays.copyOf(supportedApps, supportedApps.length + orderedApps.size() - 1);
                for (int i = 1; i < orderedApps.size(); i++) ordered[supportedApps.length + i - 1] = orderedApps.get(i);
                return remote.configureModeTriggers(version >= 1014 ? latest : separate, ordered);
            }
            if (version >= 1014) return remote.configureModeTriggers(latest, supportedApps);
            if (version >= 1008) return remote.configureModeTriggers(separate, supportedApps);
            if (version >= 947) return remote.configureModeTriggers(values, supportedApps);
            if (version >= 945) return remote.configureModeTriggers(legacy, supportedApps);
            if (version < 928) return true;
            boolean ok = true;
            for (int i = 0; i < triggers.length; i++) {
                ConnectAutomation.Modes modes = all[i];
                boolean singleSet = modes.single().configured(), multiSet = modes.multi().configured();
                ConnectAutomation.Rule rule = singleSet ? modes.single() : modes.multi();
                boolean on = rule.on() && rule.configured();
                int scope = singleSet && multiSet && !modes.differ() || !singleSet && !multiSet
                        ? PerAppAutomationSettings.BOTH : singleSet ? PerAppAutomationSettings.SINGLE
                        : PerAppAutomationSettings.MULTI;
                int open = on ? rule.open() : ConnectAutomation.NOTHING;
                if (triggers[i] == ConnectAutomation.Trigger.CONNECT)
                    ok &= remote.configureConnectAutomation(open, triggerGesture(on, rule), ConnectAutomation.shortcut(rule.app()) ? "" : triggerApp(on, rule),
                            rule.legacySkip());
                else if (version >= 931) ok &= remote.configureModeAutomation(
                        triggers[i] == ConnectAutomation.Trigger.MODE3D_START, open, triggerGesture(on, rule),
                        ConnectAutomation.shortcut(rule.app()) ? "" : triggerApp(on, rule), rule.legacySkip(), scope);
            }
            if (version >= 938) {
                boolean[] first = new boolean[triggers.length];
                for (int i = 0; i < triggers.length; i++) first[i] = all[i].multi().desktopFirst();
                ok &= remote.configureTriggerDesktopFirst(first);
            }
            return ok;
        });
    }

    private int triggerGesture(boolean on, ConnectAutomation.Rule rule) {
        return !on || rule.gesture() == PerAppAutomationSettings.UNCHANGED ? -2
                : PerAppAutomationSettings.gestureIndex(rule.gesture());
    }

    private String triggerApp(boolean on, ConnectAutomation.Rule rule) {
        return !on || context != null && rule.app().equals(context.getPackageName()) ? "" : rule.app();
    }

    /**
     * Every "Wait before running": per app (switched-off apps and apps without gesture mode or "when it
     * opens" actions left out) and per display trigger (before, after gesture mode, after the app). Waits are
     * saved in seconds; Pause media is gone, so its wait is always 0.
     */
    void setAutomationWaits(Context source) {
        if (source == null) return;
        java.util.Map<String, PerAppAutomationSettings.Rule> rules = AutomationGroups.effective(source);
        java.util.List<String> packages = new java.util.ArrayList<>();
        java.util.List<Integer> seconds = new java.util.ArrayList<>();
        for (java.util.Map.Entry<String, PerAppAutomationSettings.Rule> rule : rules.entrySet()) {
            PerAppAutomationSettings.Rule value = rule.getValue();
            // Close actions' waits go with the close rules (configureCloseAutomations), not here.
            if (!value.withCloses(AppCloseAutomations.Closes.NONE).hasWaits()) continue;
            // Three per app, in this order: gesture mode, the "when it opens" actions, recenter after fullscreen.
            // A helper before 945 has one gesture wait for both modes (Single-window's here).
            packages.add(rule.getKey());
            seconds.add(value.effectiveWaitGesture(PerAppAutomationSettings.SINGLE));
            seconds.add(value.effectiveWaitOpen());
            seconds.add(value.effectiveWaitBetween());
            // Then the window position's wait and AI 3D's in Single- and Multi-window (a helper before 958
            // gets the first three only).
            seconds.add(value.effectiveWaitPosition());
            seconds.add(value.effectiveWaitAi3d(PerAppAutomationSettings.SINGLE));
            seconds.add(value.effectiveWaitAi3d(PerAppAutomationSettings.MULTI));
        }
        ConnectAutomation.Trigger[] triggers = ConnectAutomation.Trigger.values();
        int[] triggerSeconds = new int[3 * triggers.length];
        for (int i = 0; i < triggers.length; i++) {
            // Per mode in configureModeTriggers; these are for a helper before 945.
            ConnectAutomation.Rule rule = ConnectAutomation.load(source, triggers[i]);
            triggerSeconds[3 * i] = rule.waitBefore();
            triggerSeconds[3 * i + 1] = 0;  // No wait after gesture mode (it runs last)
            triggerSeconds[3 * i + 2] = rule.gapAfterApp() ? rule.waitAfterApp() : 0;
        }
        String[] names = packages.toArray(new String[0]);
        int[] six = seconds.stream().mapToInt(Integer::intValue).toArray();
        int[] three = new int[3 * names.length];
        for (int i = 0; i < names.length; i++) System.arraycopy(six, 6 * i, three, 3 * i, 3);
        callRemote(remote -> {
            int version = remote.getHelperVersion();
            return version < 937 || remote.configureAutomationWaits(names, version >= 958 ? six : three,
                    triggerSeconds, 0);
        });
    }

    /**
     * "If it starts again before it's done" (the apps and display triggers set to Let it finish) and
     * "Also run at Pod startup" (once per Pod start). A helper before 959 keeps its old behavior.
     */
    void setRunChoices(Context source) {
        if (source == null) return;
        String[] apps = AutomationGroups.letFinishApps(source).toArray(new String[0]);
        ConnectAutomation.Trigger[] triggers = ConnectAutomation.Trigger.values();
        boolean[] finish = new boolean[triggers.length];
        for (int i = 0; i < triggers.length; i++) finish[i] = ConnectAutomation.letFinish(source, triggers[i]);
        callRemote(remote -> {
            int version = remote.getHelperVersion();
            if (version < 959) return true;
            boolean optedIn = ConnectAutomation.atBoot(source);
            // Saving a new rule later in this boot must not simulate a connection.
            if (!optedIn) BootRecoveryCoordinator.skipDisplayStartup(source);
            boolean enabled = optedIn && BootRecoveryCoordinator.automaticDisplayStart(source,
                    BootRecoveryCoordinator.boot(source));
            boolean grant = enabled && ConnectAutomation.takeBootRun(source);
            return version >= 1013 ? remote.configureRunChoicesWithStartup(apps, finish, enabled, grant)
                    : remote.configureRunChoices(apps, finish, grant);
        });
    }

    /** Requested only on opening Recent runs. Older helpers keep their per-action view. */
    void readAutomationHistory(java.util.function.Consumer<java.util.List<AutomationHistory.Run>> callback) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null) {
            main.post(() -> callback.accept(null));
            return;
        }
        inairSettingsExecutor.execute(() -> {
            java.util.List<AutomationHistory.Run> result = null;
            try {
                if (connection.snapshot() == session && currentHelper(session.remote)
                        && session.remote.getHelperVersion() >= 1130)
                    result = AutomationHistory.decode(session.remote.readAutomationHistory());
            } catch (Exception unavailable) {
                result = null;
            }
            var answer = result;
            main.post(() -> callback.accept(connection.snapshot() == session ? answer : null));
        });
    }

    /** The helper's latest Automations results, on the main thread (null when no current helper answers). */
    void readAutomationResults(java.util.function.Consumer<java.util.Map<String, AutomationResults.Result[]>> callback) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null) {
            main.post(() -> callback.accept(null));
            return;
        }
        inairSettingsExecutor.execute(() -> {
            java.util.Map<String, AutomationResults.Result[]> result = null;
            try {
                if (connection.snapshot() == session && currentHelper(session.remote)
                        && session.remote.getHelperVersion() >= 927) {
                    String[] reply = session.remote.readAutomationResults();
                    if (reply != null) result = AutomationResults.decode(java.util.Arrays.asList(reply));
                }
            } catch (Exception unavailable) {
                result = null;
            }
            java.util.Map<String, AutomationResults.Result[]> answer = result;
            main.post(() -> callback.accept(answer));
        });
    }

    /** Test in the Automations editor; answers an AutomationResults.TEST_* value on the main thread. */
    void testAutomation(String packageName, java.util.function.IntConsumer callback) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null) {
            main.post(() -> callback.accept(AutomationResults.TEST_UNAVAILABLE));
            return;
        }
        new Thread(() -> {
            int result = AutomationResults.TEST_UNAVAILABLE;
            try {
                if (connection.snapshot() == session && currentHelper(session.remote)
                        && session.remote.getHelperVersion() >= 927)
                    result = session.remote.testAutomation(packageName);
            } catch (Exception unavailable) {
                result = AutomationResults.TEST_UNAVAILABLE;
            }
            int answer = result;
            main.post(() -> callback.accept(answer));
        }, "test-automation").start();
    }

    /** The app drawer's own window shape. applyNow also reshapes an open drawer window.
     *  Older helpers lack the transaction and leave the drawer at INAIR's default. */
    void setDrawerWindowLayout(int layout, boolean applyNow) {
        callRemote(remote -> remote.getHelperVersion() < 722
                || remote.configureDrawerWindowLayout(layout, applyNow));
    }

    void configureWindowSceneAutomationFromPreferences() {
        float distance = AppPreferences.getPreferredWindowDistance(context);
        boolean apply = AppPreferences.getStartupApplyWindowDistance(context);
        int timing = AppPreferences.getWindowDistanceTiming(context);
        // Build 698 helpers take the whole rule; an older helper keeps the every-window
        // transaction (with the retired automatic recenter off) until it is replaced.
        callRemote(remote -> remote.getHelperVersion() >= 698
                ? remote.configureWindowDistanceRule(distance, apply, timing)
                : remote.configureWindowSceneAutomation(distance, apply, false));
        configureExternalModeShortcutsFromPreferences();
        configureEdgeHoldZonesFromPreferences();
    }

    void configureEdgeHoldZonesFromPreferences() {
        callRemote(remote -> {
            if (remote.getHelperVersion() < 537) return true;
            // Read inside the serialized task so a delayed policy push cannot
            // overwrite a newer value saved by the dialog.
            AppPreferences.EdgeZoneSettings zones = AppPreferences.getEdgeZoneSettings(context);
            if (!remote.configureEdgeHoldZones(zones.effectiveTop(), zones.effectiveBottom(),
                    zones.effectiveLeft(), zones.effectiveRight()))
                throw new IllegalStateException("Touch-zone policy rejected by helper");
            return true;
        });
    }

    void configureExternalModeShortcutsFromPreferences() {
        int[] single = new int[2 * ExternalShortcutPolicy.COUNT];
        int[] multi = new int[2 * ExternalShortcutPolicy.COUNT];
        for (int i = 0; i < single.length; i++) {
            int base = i >= ExternalShortcutPolicy.COUNT ? 2 : 0;
            int source = i % ExternalShortcutPolicy.COUNT;
            single[i] = AppPreferences.getExternalActionCode(context,base+1,source);
            multi[i] = AppPreferences.getExternalActionCode(context,base,source);
        }
        callRemote(remote -> {
            // Fail closed against an older helper: disable the legacy bottom hold
            // and all four old edge routes before the appended mode-aware call.
            if (!remote.configureBottomRecenterGesture(false)
                    || !remote.configureEdgeHoldActions(
                            AppPreferences.ShortcutAction.NONE.code,
                            AppPreferences.ShortcutAction.NONE.code)
                    || !remote.configureFourEdgeHoldActions(
                            AppPreferences.ShortcutAction.NONE.code,
                            AppPreferences.ShortcutAction.NONE.code,
                            AppPreferences.ShortcutAction.NONE.code,
                            AppPreferences.ShortcutAction.NONE.code))
                throw new IllegalStateException("External mode shortcut policy rejected by helper");
            if (remote.getHelperVersion() < 534) {
                Log.w(TAG, "External shortcuts held at native defaults until build 534 helper starts");
                return true;
            }
            if (remote.getHelperVersion() < 1227) return false;
            if (!remote.configureExternalModeShortcuts(single, multi))
                throw new IllegalStateException("Mode-aware shortcut policy rejected by helper");
            return true;
        });
    }

    record Ai3dReadResult(Backend backend, int state, int uid, int helperVersion) {}
    private final java.util.concurrent.atomic.AtomicBoolean ai3dReadBusy = new java.util.concurrent.atomic.AtomicBoolean();
    private final ExecutorService ai3dReadExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "ToolkitAi3dRead"); thread.setDaemon(true); return thread;
    });
    void readWindowAi3d(int display, int task, String pkg, java.util.function.Consumer<Ai3dReadResult> done) {
        RemoteConnection.Session<IPrivilegedService, Backend> owner = connection.snapshot();
        if (!Ai3dReadPolicy.validTarget(display, task, pkg) || owner == null) {
            main.post(() -> done.accept(new Ai3dReadResult(Backend.NONE, Ai3dReadPolicy.UNAVAILABLE, -1, -1)));
            return;
        }
        if (!ai3dReadBusy.compareAndSet(false, true)) {
            main.post(() -> done.accept(new Ai3dReadResult(owner.backend, Ai3dReadPolicy.BUSY, -1, -1)));
            return;
        }
        java.util.concurrent.atomic.AtomicBoolean delivered = new java.util.concurrent.atomic.AtomicBoolean();
        Runnable timeout = () -> {
            if (delivered.compareAndSet(false, true))
                done.accept(new Ai3dReadResult(Backend.NONE, Ai3dReadPolicy.UNKNOWN, -1, -1));
            // A hung Binder call still owns the worker. Never queue replacement calls behind it.
        };
        main.postDelayed(timeout, 8000L);
        ai3dReadExecutor.execute(() -> {
            int state = Ai3dReadPolicy.UNKNOWN, uid = -1, version = -1;
            try {
                if (connection.snapshot() == owner && owner.remote.asBinder().isBinderAlive()) {
                    uid = owner.remote.getRemoteUid(); version = owner.remote.getHelperVersion();
                    if (version == BuildConfig.VERSION_CODE)
                        state = owner.remote.getWindowAi3dState(display, task, pkg);
                }
            } catch (Exception unavailable) { state = Ai3dReadPolicy.UNAVAILABLE; }
            final Ai3dReadResult result = new Ai3dReadResult(owner.backend, state, uid, version);
            main.post(() -> {
                ai3dReadBusy.set(false);
                main.removeCallbacks(timeout);
                if (!delivered.compareAndSet(false, true)) return;
                done.accept(connection.snapshot() == owner ? result
                        : new Ai3dReadResult(Backend.NONE, Ai3dReadPolicy.UNAVAILABLE, -1, -1));
            });
        });
    }

    void rootBootHelperStatus(java.util.function.Consumer<String> result) {
        runRootBootHelperOperation(null, result);
    }

    void configureRootBootHelper(boolean enable, java.util.function.Consumer<String> result) {
        // Remove root access deletes the script: nothing may put it back (or race it) until that has finished.
        if(rootBootMutationBusy||RootTurnOff.running()){main.post(()->result.accept("busy"));return;}
        rootBootMutationBusy=true;
        notifyChanged();
        runRootBootHelperOperation(enable, answer->{
            rootBootMutationBusy=false;
            result.accept(answer);
            notifyChanged();
        });
    }
    boolean isRootBootMutationBusy(){return rootBootMutationBusy||RootTurnOff.running();}
    /** A Pod widget startup change (the user's or automatic upkeep) is on its way to the helper. */
    boolean rootBootChangeInFlight(){return rootBootMutationBusy||rootBootMaintenanceBusy;}
    /** Remove root access: an install still on its way can't save startup as on afterwards (its generation is stale). */
    void cancelRootBootChanges(){++rootBootHelperGeneration;}

    static void bootHelperSettingsChanged() {
        // Never create a bridge or request root just because a preference changed.
        PrivilegeBridge current = instance;
        if (current != null) current.main.post(current::maintainRootBootHelper);
    }

    private void maintainRootBootHelper() {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (rootBootMaintenanceBusy || session == null || session.backend != Backend.ROOT
                || !RootBootHelperSettings.shouldMaintain(context)) return;
        rootBootMaintenanceBusy = true;
        int generation = rootBootHelperGeneration;
        rootBootExecutor.execute(() -> {
            String status = "cancelled";
            if (generation == rootBootHelperGeneration && connection.snapshot() == session
                    && RootBootHelperSettings.shouldMaintain(context)) {
                try { status = session.remote.configureRootBootHelper(true); }
                catch (Exception failure) { status = "unavailable"; }
            }
            String answer = status;
            main.post(() -> {
                rootBootMaintenanceBusy = false;
                if ("installed".equals(answer) && generation == rootBootHelperGeneration
                        && connection.snapshot() == session
                        && RootBootHelperSettings.shouldMaintain(context)) {
                    if (RootBootHelperSettings.setEnabled(context, true)) notifyChanged();
                    else Log.w(TAG, "Could not save root boot recovery setting");
                } else if (!"cancelled".equals(answer) && !"installed".equals(answer)) {
                    Log.w(TAG, "Root boot recovery unavailable: " + answer);
                }
                // A newer root attachment may have arrived while this one was busy.
                // Catch up once on that session; never poll or retry a failed same-session install.
                if (connection.snapshot() != session && RootBootHelperSettings.shouldMaintain(context)) {
                    maintainRootBootHelper();
                }
            });
        });
    }

    private void runRootBootHelperOperation(Boolean enable, java.util.function.Consumer<String> result) {
        if (enable != null) ++rootBootHelperGeneration;
        // An explicit Off is saved even without root. An installed script becomes inert.
        if (Boolean.FALSE.equals(enable) && !RootBootHelperSettings.setEnabled(context, false)) {
            main.post(() -> result.accept("settings_failed"));
            return;
        }
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null || session.backend != Backend.ROOT
                || AppPreferences.getPrivilegeMode(context) != AppPreferences.PrivilegeMode.ROOT) {
            main.post(() -> result.accept(Boolean.FALSE.equals(enable)
                    ? "disabled_local" : "root_required"));
            return;
        }
        if (Boolean.TRUE.equals(enable) && !RootBootHelperSettings.rememberChoice(context)) {
            main.post(() -> result.accept("settings_failed"));
            return;
        }
        int generation = rootBootHelperGeneration;
        rootBootExecutor.execute(() -> {
            String status;
            try {
                status = Boolean.TRUE.equals(enable) && (generation != rootBootHelperGeneration
                        || connection.snapshot() != session
                        || AppPreferences.getPrivilegeMode(context) != AppPreferences.PrivilegeMode.ROOT)
                        ? "settings_failed"
                        : enable == null ? session.remote.getRootBootHelperStatus()
                        : session.remote.configureRootBootHelper(enable);
            } catch (Exception failure) { status = "unavailable"; }
            String answer = status;
            main.post(() -> {
                String completed = answer;
                if (Boolean.TRUE.equals(enable) && "installed".equals(answer)) {
                    // Off or a backend change during installation must win.
                    if (generation != rootBootHelperGeneration || connection.snapshot() != session
                            || AppPreferences.getPrivilegeMode(context) != AppPreferences.PrivilegeMode.ROOT
                            || !RootBootHelperSettings.setEnabled(context, true)) completed = "settings_failed";
                }
                result.accept(completed);
                if (enable != null) notifyChanged();
            });
        });
    }

    /** Opaque attachment token; compare by identity, and check isConnected separately. */
    public Object getConnectionIdentity() {
        return connection.snapshot();
    }

    SamsungTvSetup.Helper samsungDiscoveryHelper(){
        RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
        AppPreferences.PrivilegeMode mode=AppPreferences.getPrivilegeMode(context);
        if(session==null || !isModeReady(mode) || session!=connection.snapshot())return null;
        boolean root=mode==AppPreferences.PrivilegeMode.ROOT;
        IBinder server=root?null:Shizuku.getBinder();
        return new SamsungTvSetup.Helper(){
            public String label(){return root?"root":"Shizuku";}
            public boolean current(){
                return session==connection.snapshot() && mode==AppPreferences.getPrivilegeMode(context)
                        && session.remote.asBinder().isBinderAlive()
                        && (root?rootBound && !rootDenied:server!=null && Shizuku.getBinder()==server);
            }
            public String[] search(long lan,android.os.ParcelFileDescriptor cancellation)throws Exception{
                if(!current() || !AppPreferences.areRemoteCastControlsEnabled(context))return null;
                if(root && Boolean.FALSE.equals(com.topjohnwu.superuser.Shell.isAppGrantedRoot()))return null;
                if(!root && (!Shizuku.pingBinder() || Shizuku.checkSelfPermission()!=PackageManager.PERMISSION_GRANTED))return null;
                if(session.remote.getHelperVersion()!=BuildConfig.VERSION_CODE || !current())return null;
                return session.remote.discoverSamsungTvs(lan,cancellation);
            }
        };
    }

    public boolean isModeReady(AppPreferences.PrivilegeMode mode) {
        if (!isConnected()) return false;
        if (mode == AppPreferences.PrivilegeMode.ROOT) return currentBackend() == Backend.ROOT;
        return mode == AppPreferences.PrivilegeMode.SHIZUKU
                && (currentBackend() == Backend.SHIZUKU || currentBackend() == Backend.SUI);
    }

    public boolean isModeConnecting(AppPreferences.PrivilegeMode mode) {
        if (mode == AppPreferences.PrivilegeMode.SHIZUKU && shizukuPermissionPending) return true;
        if (mode == AppPreferences.PrivilegeMode.SHIZUKU && shizukuProviderChecking) return true;
        if (mode == AppPreferences.PrivilegeMode.ROOT && rootSelectionPending) return true;
        return binding && AppPreferences.getPrivilegeMode(context) == mode;
    }

    /** What Shizuku's or Root's button and status say while automatic reconnects are paused (HelperRestartGuard). */
    static final String GUARD_STATUS = "Connection keeps dropping · tap to reconnect";

    public String describeModeStatus(AppPreferences.PrivilegeMode mode) {
        if (isModeReady(mode)) {
            if (mode == AppPreferences.PrivilegeMode.ROOT) return "Connected - Direct root";
            ShizukuKind kind = shizukuKind();
            return "Connected · " + (kind == null ? ShizukuKind.NO_ROOT : kind).label;
        }
        if (isModeConnecting(mode)) return "Connecting…";
        if (restartGuard.tripped() && AppPreferences.getPrivilegeMode(context) == mode) return GUARD_STATUS;
        if (mode == AppPreferences.PrivilegeMode.ROOT) {
            return rootControlStatus();
        }
        if (!shizukuSelectionFailure.isEmpty()) return shizukuSelectionFailure;
        if (shizukuConnector.stalled()) return "Shizuku slow · restart Toolkit if it stays stuck";
        try {
            if (!Shizuku.pingBinder()) {
                // A live runtime remains valid if a Manager fork hides its package.
                if (!isShizukuInstalled()) return "Shizuku not installed";
                String pending = ShizukuStartFallback.shortStatus(context);
                if (shizukuRetryPaused && !pending.startsWith("Startup requested") && !pending.startsWith("Awaiting"))
                    return "Start Shizuku in its app";
                return pending.isEmpty() ? "No service connection" : pending;
            }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                return "Access not granted";
            }
            if (shizukuProviderWaiting) return ShizukuApp.open() + " to reconnect";
            return shizukuRetryPaused ? "Connection timed out · open " + ShizukuApp.name()
                    : "Available - Tap to connect";
        } catch (RuntimeException ignored) {
            return "Shizuku unavailable";
        }
    }

    public String describeState() {
        if (isConnected()) {
            return switch (currentBackend()) {
                case SHIZUKU -> "Ready - Shizuku, no root";
                case SUI -> suiAttached ? "Ready - Sui" : "Ready - Shizuku as root";
                case ROOT -> "Ready - Direct root";
                default -> "Privilege is required";
            };
        }
        if (binding || shizukuProviderChecking) return "Connecting…";
        AppPreferences.PrivilegeMode mode = AppPreferences.getPrivilegeMode(context);
        if (mode == AppPreferences.PrivilegeMode.NONE) return "Choose Shizuku or root";
        if (restartGuard.tripped()) return GUARD_STATUS;
        if (mode == AppPreferences.PrivilegeMode.ROOT) {
            return rootControlStatus();
        }
        if (shizukuConnector.stalled()) return "Shizuku slow · restart Toolkit if it stays stuck";
        try {
            if (!Shizuku.pingBinder()) {
                String pending = ShizukuStartFallback.status(context);
                if (ShizukuControlStatus.needsManualStart(shizukuRetryPaused, pending))
                    return ShizukuControlStatus.manualStart();
                if (!pending.isEmpty()) return pending;
                return isShizukuInstalled()
                        ? "Shizuku not connected · open Shizuku control"
                        : "Shizuku is not installed";
            }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                return "Shizuku access not granted · tap to authorize";
            }
        } catch (RuntimeException ignored) {
            return "Shizuku is unavailable";
        }
        if (shizukuProviderWaiting) return ShizukuControlStatus.providerWaiting();
        return shizukuRetryPaused ? "Shizuku running · connection timed out · open " + ShizukuApp.name()
                : "Shizuku running · reconnecting Toolkit";
    }

    void offerFirstSetupShizukuAuthorization(Activity activity, long installTime) {
        if (activity.isFinishing() || !activity.hasWindowFocus()
                || AppPreferences.getPrivilegeMode(context) != AppPreferences.PrivilegeMode.SHIZUKU
                || rootSelectionPending || isRootBootMutationBusy() || shizukuPermissionPending) return;
        PackageInfo manager = ShizukuSigners.installed(context.getPackageManager());
        if (manager == null || manager.firstInstallTime != installTime
                || ShizukuSigners.buildOf(manager) == null
                || ShizukuSetupGuide.authorizationOffered(context, installTime)) return;
        try {
            IBinder server = Shizuku.getBinder();
            if (server == null || !Shizuku.pingBinder() || Shizuku.isPreV11() || Sui.isSui()
                    || Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
                    || Shizuku.shouldShowRequestPermissionRationale()) return;
            pendingSetupAuthorization = new SetupAuthorization(server, installTime);
            requestShizukuPermission(SHIZUKU_SETUP_REQUEST);
            ShizukuSetupGuide.recordFirstAuthorizationOffer(context, installTime);
        } catch (RuntimeException unavailable) {
            cancelShizukuPermissionSelection();
            shizukuSelectionFailure = "Shizuku unavailable · tap Authorize Toolkit to retry";
            notifyChanged();
        }
    }

    private boolean setupAuthorizationCurrent(SetupAuthorization setup) {
        return AppPreferences.getPrivilegeMode(context) == AppPreferences.PrivilegeMode.SHIZUKU
                && !rootSelectionPending && setup.server() == Shizuku.getBinder()
                && setup.installTime() == ShizukuSetupGuide.shizukuInstallTime(context);
    }

    private void attachAuthorizedSetup() {
        if (isConnected() || binding) return;
        cancelShizukuReconnect(true);
        shizukuReconnectWindow.begin(android.os.SystemClock.elapsedRealtime());
        connectShizuku(false);
    }

    private void requestShizukuPermission(int request) {
        shizukuPermissionPending = true;
        final int generation = ++shizukuPermissionGeneration;
        Shizuku.requestPermission(request);
        main.postDelayed(() -> {
            if (!shizukuPermissionPending || generation != shizukuPermissionGeneration) return;
            cancelShizukuPermissionSelection();
            shizukuSelectionFailure = "Authorization not confirmed · current mode kept";
            notifyChanged();
        }, 30_000L);
        notifyChanged();
    }

    public void selectShizuku(Activity activity) {
        cancelPairSwitch(null);
        if (isRootBootMutationBusy()) return;
        if (shizukuPermissionPending) return;
        BootRecoveryCoordinator.skipDisplayStartup(context);
        shizukuSelectionFailure = "";
        try {
            // Keep the selected backend and its input owner intact until the
            // manager is reachable and permission has actually been granted.
            if (!Shizuku.pingBinder()) {
                if (AppPreferences.getPrivilegeMode(context) != AppPreferences.PrivilegeMode.ROOT
                        && !rootSelectionPending) {
                    // Preserve initial setup and the existing saved-key start path.
                    AppPreferences.setPrivilegeMode(context, AppPreferences.PrivilegeMode.SHIZUKU);
                    connectSelected(true);
                    return;
                }
                shizukuSelectionFailure = "Start Shizuku first · current mode kept";
                notifyChanged();
                return;
            }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                requestShizukuPermission(SHIZUKU_REQUEST);
                return;
            }
        } catch (RuntimeException ignored) {
            shizukuPermissionPending = false;
            shizukuPermissionGeneration++;
            shizukuSelectionFailure = "Shizuku unavailable · current mode kept";
            notifyChanged();
            return;
        }
        if (rootSelectionPending) failRootCheck("Root check canceled");
        if (isModeReady(AppPreferences.PrivilegeMode.SHIZUKU)) { notifyChanged(); return; }
        disconnect();
        AppPreferences.setPrivilegeMode(context, AppPreferences.PrivilegeMode.SHIZUKU);
        connectSelected(true);
    }

    public void selectRoot() {
        cancelPairSwitch(null);
        if (isRootBootMutationBusy()) return;
        cancelShizukuPermissionSelection();
        if (isModeReady(AppPreferences.PrivilegeMode.ROOT) || rootSelectionPending || binding) return;
        BootRecoveryCoordinator.skipDisplayStartup(context);
        restartGuard.reset();
        rootSelectionPending = true;
        connectRoot(true);
    }

    public void connectSelected(boolean userInitiated) {
        if (RootTurnOff.running()) return;
        if (userInitiated) {
            BootRecoveryCoordinator.skipDisplayStartup(context);
            setShizukuStoppedByUser(false); // The user asked to connect again
            restartGuard.reset();
        } else if (restartGuard.tripped()) return; // Automatic reconnects pause until the user reconnects
        long now = android.os.SystemClock.elapsedRealtime();
        if (!userInitiated && (!(AppPreferences.isControllerRequested(context)
                || shizukuReconnectWindow.remainingMs(now) > 0L)
                || android.os.SystemClock.elapsedRealtime() < nextAutomaticConnectAt)) return;
        AppPreferences.PrivilegeMode selected = AppPreferences.getPrivilegeMode(context);
        if (userInitiated) {
            nextAutomaticConnectAt = 0L;
            shizukuRetryPaused = false;
            shizukuReconnectAttempt = 0;
            if (selected == AppPreferences.PrivilegeMode.SHIZUKU) shizukuReconnectWindow.begin(now);
        }
        if (isConnected() || binding || shizukuProviderChecking) return;
        if (selected == AppPreferences.PrivilegeMode.NONE) return;
        if (selected == AppPreferences.PrivilegeMode.ROOT) {
            connectRoot(userInitiated);
        } else {
            connectShizuku();
        }
    }

    private void connectShizuku() {
        connectShizuku(true);
    }

    private void connectShizuku(boolean mayStart) {
        if (shizukuRetryPaused || shizukuProviderChecking || rootSelectionPending
                || !wantsShizukuRecovery()) return;
        try {
            if (shizukuConnector.deferUntilIdle(this::resumeShizuku)) return;
            // Never starts Shizuku again after the user stopped it (the flag clears when they connect or start it).
            if (mayStart && !shizukuStoppedByUser) ShizukuStartFallback.tryStart(context, Shizuku.pingBinder());
            if (!Shizuku.pingBinder()) {
                scheduleShizukuReconnect("Shizuku server Binder absent");
                notifyChanged();
                return;
            }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                scheduleShizukuReconnect("Shizuku server running; Toolkit authorization missing");
                notifyChanged();
                return;
            }
            if(!shizukuConnector.start())scheduleShizukuReconnect("previous helper request finishing");
        } catch (RuntimeException exception) {
            binding = false;
            Log.w(TAG, "Could not bind Shizuku service", exception);
            notifyChanged();
            scheduleShizukuReconnect("bind threw an exception");
        }
    }

    private boolean wantsShizukuRecovery() {
        return !RootTurnOff.running() && shizukuReconnectWindow.wanted(AppPreferences.getPrivilegeMode(context)
                == AppPreferences.PrivilegeMode.SHIZUKU, AppPreferences.isControllerRequested(context),
                shizukuLifecycleBusy, android.os.SystemClock.elapsedRealtime());
    }

    private final ExecutorService shizukuWakeExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "ToolkitShizukuWake");
        thread.setDaemon(true);
        return thread;
    });
    private final ShizukuWakeBudget shizukuWakeBudget = new ShizukuWakeBudget();
    /** Bumped by Stop, helper attachment and the deadline; a start from an older one is stale. */
    private final java.util.concurrent.atomic.AtomicInteger shizukuWakeGeneration =
            new java.util.concurrent.atomic.AtomicInteger();
    /** True from submit until the worker really returns, so a stuck start never doubles up. */
    private boolean shizukuWakeWorkerBusy;
    private Runnable shizukuWakeDeadline;
    private static final long SHIZUKU_WAKE_RETRY_MS = 600L, SHIZUKU_WAKE_DEADLINE_MS = 12_000L;

    /**
     * Shizuku's provider couldn't start (INAIR blocks it in the background, e.g. right after a
     * Toolkit update). Quietly start the Shizuku app, then retry at once instead of waiting for
     * someone to open it. Main thread; false means "schedule the normal retry".
     */
    private boolean wakeShizukuManager() {
        long now = android.os.SystemClock.elapsedRealtime();
        IBinder server = Shizuku.getBinder();
        if (shizukuWakeWorkerBusy || server == null || !wantsShizukuRecovery() || rootSelectionPending
                || currentService() != null || !shizukuWakeBudget.allowed(now)) return false;
        shizukuWakeBudget.record(now);
        shizukuWakeWorkerBusy = true;
        int generation = shizukuWakeGeneration.incrementAndGet();
        // Checked on the worker right before the command goes out (thread-safe reads only).
        java.util.function.BooleanSupplier wanted = () -> shizukuWakeGeneration.get() == generation
                && Shizuku.getBinder() == server && connection.remote() == null
                && AppPreferences.getPrivilegeMode(context) == AppPreferences.PrivilegeMode.SHIZUKU;
        shizukuWakeDeadline = () -> {
            shizukuWakeDeadline = null;
            // The start is stuck; resume the normal bounded retries and ignore its late result.
            if (shizukuWakeGeneration.compareAndSet(generation, generation + 1) && currentService() == null)
                scheduleShizukuReconnect("helper connection PROVIDER");
        };
        main.postDelayed(shizukuWakeDeadline, SHIZUKU_WAKE_DEADLINE_MS);
        shizukuWakeExecutor.execute(() -> {
            boolean started = false;
            try {
                started = ShizukuManagerWake.start(context, server, wanted);
            } finally {
                boolean result = started;
                main.post(() -> finishShizukuWake(generation, result));
            }
        });
        return true;
    }

    private void finishShizukuWake(int generation, boolean started) {
        shizukuWakeWorkerBusy = false;
        if (shizukuWakeGeneration.get() != generation) return; // Stopped, attached or timed out.
        if (shizukuWakeDeadline != null) main.removeCallbacks(shizukuWakeDeadline);
        shizukuWakeDeadline = null;
        if (currentService() != null) return;
        if (!started || !wantsShizukuRecovery() || binding || shizukuProviderChecking || rootSelectionPending) {
            scheduleShizukuReconnect("helper connection PROVIDER");
            return;
        }
        // Give Shizuku a moment to publish its provider; the connector still checks it.
        main.removeCallbacks(shizukuReconnectAction);
        main.postDelayed(shizukuReconnectAction, SHIZUKU_WAKE_RETRY_MS);
    }

    private void cancelShizukuWake() {
        shizukuWakeGeneration.incrementAndGet();
        if (shizukuWakeDeadline != null) main.removeCallbacks(shizukuWakeDeadline);
        shizukuWakeDeadline = null;
    }

    private void cancelShizukuProviderCheck() {
        shizukuConnector.cancelPending();
        if(currentBackend()!=Backend.ROOT&&!rootSelectionPending)binding=false;
        shizukuProviderChecking = false;
    }

    private void cancelShizukuAttachment() { shizukuConnector.cancel(); }

    /** A real foreground transition can catch up paused attachment, without editing a key. */
    public void onToolkitForegrounded() {
        if(currentService()!=null || binding || shizukuProviderChecking || rootSelectionPending
                || AppPreferences.getPrivilegeMode(context)!=AppPreferences.PrivilegeMode.SHIZUKU)return;
        boolean authorized=false;
        try {authorized=Shizuku.pingBinder()&&Shizuku.checkSelfPermission()==PackageManager.PERMISSION_GRANTED;}
        catch(RuntimeException unavailable) { }
        if (!authorized || !shizukuReconnectWindow.foregroundRetry(shizukuProviderWaiting||shizukuRetryPaused,
                AppPreferences.getPrivilegeMode(context) == AppPreferences.PrivilegeMode.SHIZUKU,
                AppPreferences.isControllerRequested(context), shizukuLifecycleBusy,
                android.os.SystemClock.elapsedRealtime())) return;
        cancelShizukuReconnect(true);
        connectSelected(false);
    }

    private final ShizukuLifecycleLease lifecycleLease=new ShizukuLifecycleLease();
    private long lifecycleLeaseDeadline;
    boolean beginShizukuLifecycle(Object owner){
        if(!lifecycleLease.acquire(owner))return false;
        BootRecoveryCoordinator.skipDisplayStartup(context);
        lifecycleLeaseDeadline=android.os.SystemClock.elapsedRealtime()+ShizukuOpenRetrySession.TIMEOUT_MS;
        setShizukuLifecycleBusy(true);return true;
    }
    void endShizukuLifecycle(Object owner){if(lifecycleLease.release(owner))setShizukuLifecycleBusy(false);}
    void shizukuLifecycleDispatched(Object owner){
        // A delayed foreground retry still gets its full confirmation window.
        if(lifecycleLease.isOwner(owner))lifecycleLeaseDeadline=android.os.SystemClock.elapsedRealtime()+ShizukuOpenRetrySession.TIMEOUT_MS;
    }
    void abandonShizukuLifecycle(Object owner){
        if(!lifecycleLease.abandon(owner))return;
        // A dispatched broadcast cannot be cancelled with its Activity. Retain only an
        // opaque operation token, never an Activity/key, until its last dispatch's bounded
        // confirmation window ends. No resend, manager launch or outcome claim here.
        long delay=Math.max(0L,lifecycleLeaseDeadline-android.os.SystemClock.elapsedRealtime());
        main.postDelayed(()->{
            if(lifecycleLease.expireAbandoned(owner)){
                Log.i(TAG,"Abandoned Shizuku action confirmation window ended; outcome unknown");
                setShizukuLifecycleBusy(false);notifyChanged();
            }
        },delay);
    }
    boolean shizukuLifecycleBusyForOther(Object owner){return lifecycleLease.heldByOther(owner);}
    private void setShizukuLifecycleBusy(boolean busy) {
        if (shizukuLifecycleBusy == busy) return;
        shizukuLifecycleBusy = busy;
        if (busy) {
            main.removeCallbacks(shizukuReconnectAction);
            cancelShizukuProviderCheck();
        } else if (wantsShizukuRecovery() && currentService() == null && !binding) {
            main.post(shizukuReconnectAction);
        }
    }

    private void connectRoot(boolean userInitiated) {
        if (RootTurnOff.running()) return;
        if (!userInitiated && (rootDenied || !AppPreferences.wasRootPreviouslyGranted(context))) return;
        binding = true;
        rootDenied = false;
        rootChecked = true;
        rootFailure = "";
        final int generation = ++rootBindGeneration;
        long wait = userInitiated ? 30_000L : ROOT_BIND_TIMEOUT_MS;
        RootConnection previous = rootConnection;
        rootConnection = null;
        if (previous != null) {
            try { RootService.unbind(previous); } catch (RuntimeException ignored) {}
        }
        rootConnection = new RootConnection(generation, android.os.SystemClock.elapsedRealtime() + wait);
        // Libsu skips su after an earlier refusal in this process (remembered flag, cached plain shell).
        // A request from the user asks the root manager again; automatic retries don't, so they never re-prompt.
        if (userInitiated) {
            forgetRootRefusal();
            closeRefusedShell(com.topjohnwu.superuser.Shell.getCachedShell());
        }
        notifyChanged();
        try {
            // Daemon mode keeps the root controller alive when INAIR closes the app
            // window with force-stop. It is the direct-root equivalent of Shizuku's
            // daemon UserService and preserves the same remaps/gesture policies.
            RootService.bind(rootServiceIntent(), rootConnection);
            Log.i(TAG, "Binding persistent root helper generation=" + generation);
        } catch (RuntimeException exception) {
            failRootCheck("Root connection not confirmed");
            Log.w(TAG, "Could not bind root service", exception);
            notifyChanged();
            if (!userInitiated) scheduleRootReconnect("root bind threw an exception");
        }
        // A refused root request ends the check at once with a clear reason.
        main.postDelayed(new Runnable() {
            @Override public void run() {
                if (generation != rootBindGeneration || !(rootSelectionPending || binding)
                        || currentBackend() == Backend.ROOT) return;
                if (rootConnection != null && rootConnection.validating) return;
                if (!failIfRootRefused()) main.postDelayed(this, ROOT_REFUSAL_POLL_MS);
            }
        }, ROOT_REFUSAL_POLL_MS);
        main.postDelayed(() -> {
            if (generation == rootBindGeneration && (rootSelectionPending || binding)
                    && currentBackend() != Backend.ROOT) {
                if (rootConnection != null && !rootConnection.validating && failIfRootRefused()) return;
                failRootCheck("Root connection not confirmed");
                if (!userInitiated) scheduleRootReconnect("root helper bind timed out");
            }
        }, wait);
    }

    private static final long ROOT_REFUSAL_POLL_MS = 500L;
    static final String ROOT_DENIED = "Root permission denied", ROOT_UNAVAILABLE = "Root isn't available";

    /**
     * Libsu's answer (Shell.isAppGrantedRoot) is null while su could still be asked, and false once su gave no
     * root shell (it then keeps a plain shell) or when no su the app can run exists; with false, RootService.bind does
     * nothing, so the root helper can never connect. A cached root shell overrides it. With an su the app can run,
     * false is a refusal (the root manager's Deny, or its prompt timing out); without one, root isn't installed.
     * Returns null while the answer is unknown or root was granted.
     */
    static String rootRefusal(Boolean granted, Boolean cachedShellIsRoot, boolean suPresent) {
        if (!Boolean.FALSE.equals(granted) || Boolean.TRUE.equals(cachedShellIsRoot)) return null;
        return suPresent ? ROOT_DENIED : ROOT_UNAVAILABLE;
    }

    /**
     * Libsu remembers a refusal for the whole process (Utils.currentRootState 0) and from then on skips su, so
     * allowing Toolkit in the root manager had no effect until Toolkit restarted. Puts it back to unknown (-1, its
     * starting value) so the next bind asks su again. Only a confirmed refusal is cleared; a grant is kept. libsu's
     * own methods change this field while holding the class lock, so this does too.
     */
    static boolean forgetRootRefusal() {
        try {
            Class<?> utils = Class.forName("com.topjohnwu.superuser.internal.Utils");
            java.lang.reflect.Field state = utils.getDeclaredField("currentRootState");
            state.setAccessible(true);
            synchronized (utils) {
                if (state.getInt(null) != 0) return false;
                state.setInt(null, -1);
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }

    /** Closes libsu's cached shell only when it is a plain (non-root) one. Closing it is quick (no shell command). */
    private static void closeRefusedShell(com.topjohnwu.superuser.Shell cached) {
        if (cached == null || cached.isRoot()) return;
        try { cached.close(); } catch (java.io.IOException | RuntimeException ignored) { }
    }

    /** An su the app can run (as libsu checks it). The emulator's shell-only su doesn't count. */
    static boolean suPresent() {
        String path = System.getenv("PATH");
        if (path == null) path = "/sbin:/system/bin:/system/xbin:/vendor/bin:/product/bin";
        for (String dir : path.split(":"))
            if (!dir.isEmpty() && new java.io.File(dir, "su").canExecute()) return true;
        return false;
    }

    /** Main thread, during a root check. True when it ended the check because root was refused. */
    private boolean failIfRootRefused() {
        com.topjohnwu.superuser.Shell cached = com.topjohnwu.superuser.Shell.getCachedShell();
        String refusal = rootRefusal(com.topjohnwu.superuser.Shell.isAppGrantedRoot(),
                cached == null ? null : cached.isRoot(), suPresent());
        if (refusal == null) return false;
        // The refused plain shell stays cached; close it so asking again (after allowing Toolkit) tries su again.
        closeRefusedShell(cached);
        rootDenied = ROOT_DENIED.equals(refusal);
        cancelRootReconnect(true);
        // The old grant is no longer evidence of access. Keep mode and boot choices, disarm auto-start.
        if (rootDenied && AppPreferences.wasRootPreviouslyGranted(context)) AppPreferences.setRootPreviouslyGranted(context, false);
        Log.i(TAG, "Root check ended: " + refusal);
        failRootCheck(refusal);
        return true;
    }

    private void failRootCheck(String message) {
        RootConnection failed = rootConnection;
        rootConnection = null;
        rootSelectionPending = false;
        rootBindGeneration++;
        binding = false;
        rootFailure = message;
        if (currentBackend() != Backend.ROOT) {
            try { if (failed != null) RootService.unbind(failed); RootService.stop(rootServiceIntent()); }
            catch (RuntimeException ignored) { }
            // A start that never connected must not block the next request (see forgetStuckRootStart).
            if (forgetStuckRootStart()) Log.i(TAG, "Root check ended; cleared libsu's unfinished root start");
        }
        notifyChanged();
    }

    /**
     * Libsu (6.0.0) starts the root process only when no start is already "on its way" (RootServiceManager's
     * REMOTE_EN_ROUTE 1 / DAEMON_EN_ROUTE 2 flags) and clears those flags only when the started root process reports
     * back; its start and stop never clear them. A request made while the root manager still refused Toolkit set the
     * flag and no root process came, so every later request (after allowing Toolkit) only queued behind it until
     * Toolkit restarted (Pod log Nov 27, 20:29: two retries, 30 s each, su never asked). Clears the flags and the
     * queued binds, so the next request starts the root process again. Main thread (libsu changes them there too).
     * Returns true when a stuck start was cleared.
     */
    static boolean forgetStuckRootStart() {
        try {
            Class<?> type = Class.forName("com.topjohnwu.superuser.internal.RootServiceManager");
            Object manager = type.getMethod("getInstance").invoke(null);
            java.lang.reflect.Field flags = type.getDeclaredField("flags");
            java.lang.reflect.Field pending = type.getDeclaredField("pendingTasks");
            flags.setAccessible(true);
            pending.setAccessible(true);
            int value = flags.getInt(manager);
            int enRoute = value & ROOT_START_EN_ROUTE;
            if (enRoute == 0) return false;
            flags.setInt(manager, value & ~ROOT_START_EN_ROUTE);
            Object queued = pending.get(manager);
            if (queued instanceof java.util.List<?> list) list.clear();
            return true;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }

    /** libsu's RootServiceManager REMOTE_EN_ROUTE (1) | DAEMON_EN_ROUTE (2). */
    static final int ROOT_START_EN_ROUTE = 1 | 2;

    private Intent rootServiceIntent() {
        return new Intent(context, DirectRootService.class)
                .addCategory(RootService.CATEGORY_DAEMON_MODE);
    }

    public void disconnect() {
        if (RootTurnOff.running()) return;
        prepareDisconnect();
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session != null) destroyHelper(session.remote);
        finishDisconnect(session == null ? Backend.NONE : session.backend);
    }

    /** Stop issuing work to the old helper, then finish on the main thread after shutdown or the deadline. */
    void disconnectAfterRootRemoval(long destroyWaitMs, Runnable done) {
        prepareDisconnect();
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null) {
            finishDisconnect(Backend.NONE);
            done.run();
            return;
        }
        connection.detach(session);
        AtomicBoolean finished = new AtomicBoolean();
        Runnable finish = () -> {
            if (!finished.compareAndSet(false, true)) return;
            try {
                finishDisconnect(session.backend);
            } finally {
                done.run();
            }
        };
        main.postDelayed(finish, destroyWaitMs);
        Thread stopper = new Thread(() -> {
            try {
                destroyHelper(session.remote);
            } finally {
                main.post(() -> {
                    main.removeCallbacks(finish);
                    finish.run();
                });
            }
        }, "ToolkitHelperDestroy");
        stopper.setDaemon(true);
        stopper.start();
    }

    private void prepareDisconnect() {
        cancelPairSwitch(null);
        cancelShizukuProviderCheck();
        shizukuConnector.cancel();
        shizukuProviderWaiting = false;
        shizukuReconnectWindow.cancel();
        cancelShizukuPermissionSelection();
        cancelShizukuReconnect(true);
        cancelRootReconnect(true);
        rootBindGeneration++;
    }

    private void destroyHelper(IPrivilegedService helper) {
        try {
            // Release the old helper's evdev grabs before starting another backend.
            helper.destroy();
        } catch (Exception exception) {
            Log.w(TAG, "Could not stop the previous privilege helper cleanly", exception);
        }
    }

    private void finishDisconnect(Backend backend) {
        try {
            if (shizukuBound || backend == Backend.SHIZUKU || backend == Backend.SUI) {
                Shizuku.unbindUserService(shizukuArgs(), null, true);
            }
        } catch (RuntimeException ignored) {}
        releaseRootConnection(backend);
        connection.detach();
        binding = false;
        shizukuBound = false;
        rootBound = false;
        notifyChanged();
    }

    private void releaseRootConnection(Backend backend) {
        try {
            RootConnection previous = rootConnection;
            rootConnection = null;
            if (previous != null || rootBound || backend == Backend.ROOT) {
                if (previous != null) RootService.unbind(previous);
                // disconnect() means the user selected another privilege backend.
                // Stop the persistent daemon so an old root helper cannot retain an
                // evdev grab or keep button remaps active behind the new backend.
                RootService.stop(rootServiceIntent());
            }
        } catch (RuntimeException ignored) {}
    }

    /** Explicit Stop must also reach a detached persistent daemon, not only our Binder. */
    public void stopDetachedController() {
        shizukuConnector.cancel();
        cancelAutomaticRecovery();
        try { Shizuku.unbindUserService(shizukuArgs(), null, true); }
        catch (RuntimeException failure) { Log.w(TAG, "Could not request detached Shizuku daemon stop", failure); }
        try { RootService.stop(rootServiceIntent()); }
        catch (RuntimeException failure) { Log.w(TAG, "Could not request detached root daemon stop", failure); }
    }

    public void sendKey(int keyCode) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if (current == null) return;
        inputExecutor.execute(() -> {
            try { current.sendKeyEvent(keyCode); }
            catch (Exception exception) { handleRemoteFailure(session, exception); }
        });
    }

    public void setDpadContextPress(boolean start) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if (current == null) return;
        inputExecutor.execute(() -> {
            try { current.setDpadContextPress(start); }
            catch (Exception exception) { handleRemoteFailure(session, exception); }
        });
    }

    public void requestVoiceAssistant(java.util.function.Consumer<String> callback) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if (current == null) { main.post(() -> callback.accept("Shizuku or root is unavailable")); return; }
        bannerExecutor.execute(() -> {
            String result;
            try { result = current.requestVoiceAssistant(); }
            catch (Exception exception) { result = "Assistant helper is unavailable"; }
            final String outcome = result;
            main.post(() -> callback.accept(outcome));
        });
    }


    public void launchAssistantApp(String packageName,
            java.util.function.Consumer<String> callback) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if (current == null) {
            main.post(() -> callback.accept("unavailable"));
            return;
        }
        // One launch at a time: a second shortcut press is answered "busy" now instead of
        // waiting in the queue and relaunching (or capturing) long after the first finishes.
        if (!assistantLaunchBusy.compareAndSet(false, true)) {
            main.post(() -> callback.accept("busy"));
            return;
        }
        try {
            assistantExecutor.execute(() -> {
                String result;
                try {
                    // A replaced or lost connection drops the request rather than sending it on.
                    result = connection.snapshot() == session
                            ? current.launchAssistantApp(packageName) : "unavailable";
                } catch (Exception exception) {
                    handleRemoteFailure(session, exception);
                    result = "unavailable";
                } finally {
                    assistantLaunchBusy.set(false);
                }
                final String outcome = result;
                main.post(() -> callback.accept(outcome));
            });
        } catch (java.util.concurrent.RejectedExecutionException rejected) {
            assistantLaunchBusy.set(false);
            main.post(() -> callback.accept("unavailable"));
        }
    }

    private final java.util.concurrent.atomic.AtomicBoolean assistantLaunchBusy =
            new java.util.concurrent.atomic.AtomicBoolean();

    /** Turns Gemini's background-start exemption on (allow) or back to default (reset only). */
    public void setGeminiBackgroundStartExemption(boolean allow, boolean ownedByToolkit,
            java.util.function.Consumer<String> callback) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if (current == null) {
            main.post(() -> callback.accept("unavailable"));
            return;
        }
        bannerExecutor.execute(() -> {
            String result;
            try { result = current.setGeminiBackgroundStartExemption(allow, ownedByToolkit); }
            catch (Exception exception) {
                handleRemoteFailure(session, exception);
                result = "unavailable";
            }
            final String outcome = result;
            main.post(() -> callback.accept(outcome));
        });
    }

    // ----- Launch an app, activity or app shortcut through the helper -----

    private final ExecutorService launchTargetExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "ToolkitLaunchTarget");
        thread.setDaemon(true);
        return thread;
    });
    private final java.util.concurrent.atomic.AtomicBoolean launchTargetBusy =
            new java.util.concurrent.atomic.AtomicBoolean();

    /** True when the connected helper is this build's, so build 670's methods exist. */
    // ----- The app drawer's Close window -----

    private final ExecutorService windowExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "ToolkitDrawerWindows");
        thread.setDaemon(true);
        return thread;
    });

    /** Packages of the open app windows, one entry per window; empty when the helper isn't
     *  connected or is an older build. The result arrives on the main thread. */
    public void openWindowPackages(java.util.function.Consumer<String[]> callback) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if (current == null) { main.post(() -> callback.accept(new String[0])); return; }
        try {
            windowExecutor.execute(() -> {
                String[] result = null;
                try {
                    if (connection.snapshot() == session && currentHelper(current))
                        result = current.openWindowPackages();
                } catch (Exception exception) {
                    handleRemoteFailure(session, exception);
                }
                String[] out = result == null ? new String[0] : result;
                main.post(() -> callback.accept(out));
            });
        } catch (java.util.concurrent.RejectedExecutionException rejected) {
            main.post(() -> callback.accept(new String[0]));
        }
    }

    /** A close that waited this long behind another window call is dropped, never sent late. */
    static final long CLOSE_QUEUE_LIMIT_MS = 3000;

    /** Closes an app's open windows; the count closed, or -1 when the helper can't. Main thread. */
    public void closeWindowsOf(String packageName, java.util.function.IntConsumer callback) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if (current == null) { main.post(() -> callback.accept(-1)); return; }
        long queued = android.os.SystemClock.uptimeMillis();
        try {
            windowExecutor.execute(() -> {
                int result = -1;
                try {
                    if (android.os.SystemClock.uptimeMillis() - queued <= CLOSE_QUEUE_LIMIT_MS
                            && connection.snapshot() == session && currentHelper(current))
                        result = current.closeWindowsOf(packageName);
                } catch (Exception exception) {
                    handleRemoteFailure(session, exception);
                }
                int out = result;
                main.post(() -> callback.accept(out));
            });
        } catch (java.util.concurrent.RejectedExecutionException rejected) {
            main.post(() -> callback.accept(-1));
        }
    }

    private static boolean currentHelper(IPrivilegedService remote) throws android.os.RemoteException {
        return remote.getHelperVersion() == BuildConfig.VERSION_CODE;
    }

    private final ExecutorService inairSettingsExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "ToolkitInairSettings");
        thread.setDaemon(true);
        return thread;
    });
    private final java.util.concurrent.atomic.AtomicBoolean inairSettingBusy =
            new java.util.concurrent.atomic.AtomicBoolean();

    void readInairSettings(java.util.function.Consumer<InairSettings.Snapshot> callback) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null) {
            main.post(() -> callback.accept(null));
            return;
        }
        inairSettingsExecutor.execute(() -> {
            InairSettings.Snapshot result = null;
            try {
                if (connection.snapshot() == session && currentHelper(session.remote)
                        && connection.snapshot() == session) {
                    result = InairSettings.fromWire(session.remote.readInairSettings());
                }
            } catch (Exception failure) {
                handleRemoteFailure(session, failure);
            }
            InairSettings.Snapshot reply = result;
            main.post(() -> callback.accept(connection.snapshot() == session ? reply : null));
        });
    }

    /** Turns Android's Low Power Standby on or off through the helper: 0 written, -1 failed, -2 no helper. */
    void setLowPowerStandby(boolean enabled, java.util.function.IntConsumer callback) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null) {
            main.post(() -> callback.accept(-2));
            return;
        }
        // One change at a time: another while one is still going fails at once and is never sent later.
        if (!standbyCalling.compareAndSet(false, true)) {
            main.post(() -> callback.accept(-1));
            return;
        }
        // Answers once: a helper call that hangs ends as failed after 5 s. If it finishes later anyway, the pages that
        // show the setting read it again.
        java.util.concurrent.atomic.AtomicBoolean answered = new java.util.concurrent.atomic.AtomicBoolean();
        java.util.function.IntConsumer once = value -> { if (answered.compareAndSet(false, true)) callback.accept(value); };
        Runnable late = () -> once.accept(-1);
        try {
            standbyExecutor.execute(() -> {
                int result = -2;
                try {
                    if (connection.snapshot() == session && currentHelper(session.remote))
                        result = session.remote.setLowPowerStandby(enabled);
                } catch (Exception failure) {
                    handleRemoteFailure(session, failure);
                    result = -1;
                } finally {
                    standbyCalling.set(false);
                }
                int out = result;
                main.post(() -> {
                    main.removeCallbacks(late);
                    if (answered.get()) notifyChanged();  // It finished after the 5 s answer
                    else once.accept(out);
                });
            });
            main.postDelayed(late, 5_000L);
        } catch (java.util.concurrent.RejectedExecutionException stopped) {
            standbyCalling.set(false);
            main.post(() -> once.accept(-2));
        }
    }
    private final java.util.concurrent.atomic.AtomicBoolean standbyCalling = new java.util.concurrent.atomic.AtomicBoolean();
    // Its own queue, so a slow standby change never delays the other INAIR settings.
    private final ExecutorService standbyExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "ToolkitLowPowerStandby");
        thread.setDaemon(true);
        return thread;
    });

    void setInairSetting(int setting, int value, int expectedDof, java.util.function.IntConsumer callback) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null || !inairSettingBusy.compareAndSet(false, true)) {
            main.post(() -> callback.accept(InairSettingsCommand.UNAVAILABLE));
            return;
        }
        long queuedAt = SystemClock.uptimeMillis();
        inairSettingsExecutor.execute(() -> {
            int result = InairSettingsCommand.UNAVAILABLE;
            try {
                if (connection.snapshot() == session && currentHelper(session.remote)
                        && connection.snapshot() == session
                        && SystemClock.uptimeMillis() - queuedAt <= 3000) {
                    result = session.remote.setInairSetting(setting, value, expectedDof);
                }
            } catch (Exception failure) {
                handleRemoteFailure(session, failure);
                result = InairSettingsCommand.UNCONFIRMED;
            } finally {
                inairSettingBusy.set(false);
            }
            int reply = result;
            main.post(() -> callback.accept(reply));
        });
    }

    /** App shortcuts the helper can see, or null when the helper can't list them. */
    public void listLauncherShortcuts(java.util.function.Consumer<java.util.List<LaunchTarget>> callback) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if (current == null) { main.post(() -> callback.accept(null)); return; }
        launchTargetExecutor.execute(() -> {
            java.util.List<LaunchTarget> items = null;
            try {
                String reply = connection.snapshot() == session && currentHelper(current)
                        ? current.listLauncherShortcuts() : null;
                if (reply != null && reply.startsWith("ok\n")) {
                    items = new java.util.ArrayList<>();
                    for (String line : reply.substring(3).split("\n")) {
                        String[] parts = line.split("\t", -1);
                        if (parts.length != 3) continue;
                        LaunchTarget target = LaunchTarget.shortcut(ShortcutAccess.unhex(parts[0]),
                                ShortcutAccess.unhex(parts[1]), ShortcutAccess.unhex(parts[2]));
                        if (target != null) items.add(target);
                        if (items.size() >= ShortcutAccess.MAX_ITEMS) break;
                    }
                }
            } catch (Exception exception) {
                handleRemoteFailure(session, exception);
                items = null;
            }
            final java.util.List<LaunchTarget> result = items;
            main.post(() -> callback.accept(result));
        });
    }

    /**
     * One launch target. The helper itself journals any exemption it turns on (see
     * onBackgroundStartExemption), so this side only checks that an earlier, unresolved
     * exemption for the same app is reset before a new shortcut launch.
     */
    public void launchTarget(LaunchTarget target, boolean alwaysAllowed,
            java.util.function.Consumer<String> callback) {
        launchTarget(target, alwaysAllowed, WindowCapacity.DEFAULT, null, callback);
    }

    void launchTarget(LaunchTarget target, boolean alwaysAllowed, int policy, android.os.ParcelFileDescriptor owner,
            java.util.function.Consumer<String> callback) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if (current == null || target == null) { main.post(() -> callback.accept("unavailable")); return; }
        if (!launchTargetBusy.compareAndSet(false, true)) { main.post(() -> callback.accept("busy")); return; }
        try {
            launchTargetExecutor.execute(() -> {
                String result;
                try {
                    if (connection.snapshot() != session || !currentHelper(current)) {
                        result = "unavailable";
                    } else if (target.kind == LaunchTarget.Kind.SHORTCUT
                            && LaunchPermissions.pending(context).contains(target.packageName)) {
                        // A previous launch couldn't confirm its reset; finish that first.
                        String[] failed = current.resetBackgroundStartExemptions(
                                new String[]{target.packageName});
                        result = failed == null || failed.length > 0
                                || LaunchPermissions.pending(context).contains(target.packageName)
                                ? "reset_failed" : current.launchTarget(target.encode(), alwaysAllowed);
                    } else if (owner != null && policy != WindowCapacity.DEFAULT) {
                        result = current.launchDrawerAtCapacity(target.packageName, policy, owner);
                    } else {
                        result = current.launchTarget(target.encode(), alwaysAllowed);
                    }
                    if (result == null) result = "unavailable";
                } catch (Exception exception) {
                    handleRemoteFailure(session, exception);
                    result = "helper_lost";
                } finally {
                    launchTargetBusy.set(false);
                }
                final String outcome = result;
                main.post(() -> callback.accept(outcome));
            });
        } catch (java.util.concurrent.RejectedExecutionException rejected) {
            launchTargetBusy.set(false);
            main.post(() -> callback.accept("unavailable"));
        }
    }

    /**
     * Resets exemptions an earlier helper may have left on. The helper clears each record
     * itself (through onBackgroundStartExemption) once that reset is confirmed, under the same
     * lock as its grants, so a record written by a newer launch is never lost here.
     */
    public void resetPendingBackgroundStarts() {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        java.util.Set<String> pending = LaunchPermissions.pending(context);
        if (current == null || pending.isEmpty()) return;
        launchTargetExecutor.execute(() -> {
            try {
                if (connection.snapshot() != session || !currentHelper(current)) return;
                String[] packages = pending.stream().limit(64).toArray(String[]::new);
                String[] failed = current.resetBackgroundStartExemptions(packages);
                if (failed != null && failed.length > 0)
                    Log.w(TAG, "Background-start exemptions still pending: " + failed.length);
            } catch (Exception exception) {
                handleRemoteFailure(session, exception);
            }
        });
    }

    private final ExecutorService assistantRoleExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "ToolkitAssistantRole");
        thread.setDaemon(true);
        return thread;
    });
    private final java.util.concurrent.atomic.AtomicBoolean assistantRoleBusy =
            new java.util.concurrent.atomic.AtomicBoolean();

    void selectAndroidAssistant(String packageName, java.util.function.Consumer<String> callback) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        AppPreferences.PrivilegeMode mode = AppPreferences.getPrivilegeMode(context);
        if (session == null || !isModeReady(mode)) {
            main.post(() -> callback.accept("unavailable"));
            return;
        }
        if (!assistantRoleBusy.compareAndSet(false, true)) {
            main.post(() -> callback.accept("busy"));
            return;
        }
        java.util.concurrent.atomic.AtomicBoolean delivered = new java.util.concurrent.atomic.AtomicBoolean();
        Runnable timeout = () -> {
            if (delivered.compareAndSet(false, true)) callback.accept("unknown");
        };
        main.postDelayed(timeout, 12_000L);
        assistantRoleExecutor.execute(() -> {
            String result = "unknown";
            try {
                if (connection.snapshot() == session
                        && AppPreferences.getPrivilegeMode(context) == mode
                        && session.remote.getHelperVersion() == BuildConfig.VERSION_CODE) {
                    result = session.remote.selectAndroidAssistant(packageName);
                } else result = "unavailable";
            } catch (Exception ignored) {
                // A Binder failure after dispatch leaves the operation's result uncertain.
            }
            String outcome = result;
            main.post(() -> {
                assistantRoleBusy.set(false);
                main.removeCallbacks(timeout);
                if (!delivered.compareAndSet(false, true)) return;
                callback.accept(connection.snapshot() == session
                        && AppPreferences.getPrivilegeMode(context) == mode ? outcome : "unknown");
            });
        });
    }

    public void enablePodWifi(java.util.function.Consumer<String> callback, java.util.function.BooleanSupplier still) {
        setPodWifi(true, callback, still);
    }
    /** Turns the Pod's Wi-Fi off (the Pod Wi-Fi page's switch). An older helper without the call answers unavailable. */
    /** A Wi-Fi on/off request whose page, press or helper moved on (or a network connected before an unasked Off). */
    static final String WIFI_NOT_CURRENT = "Wi-Fi request no longer current";
    public void disablePodWifi(java.util.function.Consumer<String> callback, java.util.function.BooleanSupplier still) {
        setPodWifi(false, callback, still);
    }
    /**
     * {@code still} is asked on the worker right before the helper call: a request that waited behind a slow network
     * read doesn't change the radio for a page or voice press that has moved on, or through a replaced helper.
     */
    private void setPodWifi(boolean enabled, java.util.function.Consumer<String> callback,
            java.util.function.BooleanSupplier still) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null) { main.post(() -> callback.accept("Shizuku or root required")); return; }
        wifiExecutor.execute(() -> {
            String result;
            if (connection.snapshot() != session || !still.getAsBoolean()) result = WIFI_NOT_CURRENT;
            else try { result = enabled ? session.remote.enablePodWifi() : session.remote.disablePodWifi(); }
            catch (Exception unavailable) { result = "Wi-Fi helper unavailable"; }
            String outcome = result;
            main.post(() -> callback.accept(outcome));
        });
    }
    void getPodWifiNetworks(boolean scan, java.util.function.Consumer<String> callback) {
        RemoteConnection.Session<IPrivilegedService, Backend> session=connection.snapshot();
        if(session==null){main.post(()->callback.accept("{\"error\":\"Shizuku or root required\"}"));return;}
        wifiExecutor.execute(()->{
            String result;
            try{result=session.remote.getPodWifiNetworks(scan);}
            catch(Exception unavailable){result="{\"error\":\"Wi-Fi helper unavailable\"}";}
            String outcome=result;main.post(()->callback.accept(outcome));
        });
    }
    void wirelessDebugging(int action,String owner,java.util.function.Consumer<String> callback){
        RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
        if(session==null){main.post(()->callback.accept(WirelessDebuggingBackend.error("Debugging connection unavailable")));return;}
        wifiExecutor.execute(()->{
            String result;try{
                if(connection.snapshot()!=session)result=WirelessDebuggingBackend.error("Debugging connection changed");
                else result=session.remote.wirelessDebugging(action,owner);
            }
            catch(Exception unavailable){result=WirelessDebuggingBackend.error("Debugging helper unavailable");}
            String output=result;main.post(()->callback.accept(connection.snapshot()==session
                    ? output : WirelessDebuggingBackend.error("Debugging connection changed")));
        });
    }
    /** Blocking single-attempt call. Pod Settings owns its dedicated worker and lifetime. */
    int[] readPodBrightness(Object expected, java.util.function.BooleanSupplier allowed) {
        return podBrightness(expected,-1,allowed);
    }
    /**
     * Remove one bonded device's pairing through the helper (Remove device). Blocking binder
     * call: never on the main thread. 0 removed, 1 not paired, 2 unavailable, 3 refused, -1 no helper.
     */
    /**
     * Classic Bluetooth Input's profile (ClassicMouseHost.profile). Blocking, up to about 40 s while Bluetooth restarts:
     * never on the main thread. FAIL_UNAVAILABLE with no helper of this build.
     */
    int classicInputProfile(int action) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null || !isConnected()) return ClassicMouseHost.FAIL_UNAVAILABLE;
        try {
            if (session.remote.getHelperVersion() != BuildConfig.VERSION_CODE || connection.snapshot() != session)
                return ClassicMouseHost.FAIL_UNAVAILABLE;
            return session.remote.classicInputProfile(action);
        } catch (Exception unavailable) { return ClassicMouseHost.FAIL_UNAVAILABLE; }
    }
    /** The hottest CPU core in tenths of °C (the helper reads it), or Integer.MIN_VALUE. Blocking: not on the main thread. */
    int readCpuTemperature() {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null || !isConnected()) return Integer.MIN_VALUE;
        try {
            if (session.remote.getHelperVersion() < 1114) return Integer.MIN_VALUE;
            return session.remote.readCpuTemperature();
        } catch (Exception unavailable) { return Integer.MIN_VALUE; }
    }

    /** Custom fan speed's By temperature choice (FanCurve; null = INAIR's speeds). Blocking, never on the main thread. */
    int setFanCurve(FanCurve.Curve curve) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null || !isConnected()) return FanSpeedCommand.UNAVAILABLE;
        try {
            if (session.remote.getHelperVersion() < 1120 || connection.snapshot() != session) return FanSpeedCommand.UNAVAILABLE;
            return session.remote.setFanCurve(curve == null ? "" : curve.encode());
        } catch (Exception unavailable) { return FanSpeedCommand.UNCONFIRMED; }
    }

    /** Custom fan speed (FanSpeed; 0 = INAIR's speeds). Blocking, never on the main thread. A FanSpeedCommand result. */
    int setFanCustomSpeed(int percent) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null || !isConnected()) return FanSpeedCommand.UNAVAILABLE;
        try {
            if (session.remote.getHelperVersion() < 1115 || connection.snapshot() != session) return FanSpeedCommand.UNAVAILABLE;
            return session.remote.setFanCustomSpeed(percent);
        } catch (Exception unavailable) { return FanSpeedCommand.UNCONFIRMED; }
    }

    /**
     * {has a fan, chosen speed, duty %, rpm, fan type} and, from helper 1120, INAIR's fan temperature, the curve and the
     * Pod's own speeds and points (FanCurve.STATUS_LENGTH); or null. Blocking for about 2 s, never on the main thread.
     */
    int[] readFanStatus() {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null || !isConnected()) return null;
        try {
            if (session.remote.getHelperVersion() < 1115) return null;
            int[] status = session.remote.readFanStatus();
            return status != null && (status.length == 5 || status.length == FanCurve.STATUS_LENGTH
                    || status.length == FanCurve.LOADS_LENGTH) ? status : null;
        } catch (Exception unavailable) { return null; }
    }

    /**
     * The fan's live reading, {duty %, rpm, INAIR's fan temperature (tenths of °C)}: from helper 1121 without any
     * setting reads, before that taken from readFanStatus. Null when unavailable. Blocking (INAIR measures the rpm for
     * about 1.5 s), never on the main thread.
     */
    int[] readFanLive() {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null || !isConnected()) return null;
        try {
            int version = session.remote.getHelperVersion();
            if (version >= 1121) {
                int[] live = session.remote.readFanLive();
                return live != null && live.length == 3 ? live : null;
            }
            if (version < 1115) return null;
            int[] status = session.remote.readFanStatus();
            if (status == null || status.length < 5) return null;
            return new int[]{status[2], status[3], FanCurve.temperatureIn(status)};
        } catch (Exception unavailable) { return null; }
    }

    /** Android's Dark theme for its own pages: 0 done, -1 failed, -2 no helper. Blocking, never on the main thread. */
    int setAndroidDarkTheme(boolean dark) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null || !isConnected()) return -2;
        try {
            if (session.remote.getHelperVersion() < 1115 || connection.snapshot() != session) return -2;
            return session.remote.setAndroidDarkTheme(dark);
        } catch (Exception unavailable) { return -1; }
    }
    /** Whether an automation's IR button went out (helper 1119 or later), for Recent runs. */
    void reportIrStep(String key, boolean sent) {
        callRemote(remote -> {
            if (remote.getHelperVersion() < 1119) return false;
            remote.reportIrStep(key, sent);
            return true;
        });
    }

    /**
     * The automations whose IR step can run: its remote is still there and its automation is on (an app's not turned
     * off, a display card switched on).
     */
    static boolean irStepEnabled(Context source, String key) {
        if (key.equals(IrSteps.disconnect())) return DisconnectAutomation.load(source).on();
        if (key.startsWith(IrSteps.OPEN) || key.startsWith(IrSteps.CLOSE))
            return !PerAppAutomationSettings.turnedOff(source).contains(IrSteps.resultKey(key));
        ConnectAutomation.Trigger trigger = ConnectAutomation.Trigger.forResultKey(IrSteps.resultKey(key));
        return trigger != null && ConnectAutomation.modes(source, trigger).on();
    }

    static String[] irStepKeys(Context source) {
        java.util.Map<String, String> steps = IrSteps.all(source);
        java.util.Set<String> off = PerAppAutomationSettings.turnedOff(source);
        java.util.List<String> keys = new java.util.ArrayList<>();
        for (java.util.Map.Entry<String, String> step : steps.entrySet()) {
            String key = step.getKey();
            if (IrRemotes.find(source, IrSend.id(step.getValue())) == null) continue;
            if (key.equals(IrSteps.disconnect())) {
                if (!DisconnectAutomation.load(source).on()) continue;
            } else if (key.startsWith(IrSteps.OPEN) || key.startsWith(IrSteps.CLOSE)) {
                if (off.contains(IrSteps.resultKey(key))) continue;
            } else {
                ConnectAutomation.Trigger trigger = ConnectAutomation.Trigger.forResultKey(IrSteps.resultKey(key));
                if (trigger == null || !ConnectAutomation.modes(source, trigger).on()) continue;
            }
            keys.add(key);
        }
        return keys.toArray(new String[0]);
    }

    /** The IR blaster's USB access through the helper (IrUsbGrant): 0 granted, -2 no helper. Blocking, never on main. */
    /** The Pod's Remotes page turned upside down for a USB-C IR blaster (helper 1117 or later; older ones ignore it). */
    void setPodRemoteFlipped(boolean flipped) {
        callRemote(remote -> {
            if (remote.getHelperVersion() < 1117) return false;
            remote.setPodRemoteFlipped(flipped);
            return true;
        });
    }

    int grantIrBlasterUsb(String deviceName) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null || !isConnected()) return -2;
        try {
            if (session.remote.getHelperVersion() < 1116 || connection.snapshot() != session) return -2;
            return session.remote.grantIrBlasterUsb(deviceName);
        } catch (Exception unavailable) { return -1; }
    }
    /** Classic Pair's discoverable window (ClassicMouseHost.discoverable). Blocking: never on the main thread. -1 with no helper. */
    int classicInputDiscoverable(IBinder owner, boolean on) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null || !isConnected()) return -1;
        try {
            if (session.remote.getHelperVersion() != BuildConfig.VERSION_CODE || connection.snapshot() != session) return -1;
            return session.remote.classicInputDiscoverable(owner, on);
        } catch (Exception unavailable) { return -1; }
    }
    int removePodBluetoothBond(String address) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null || !isConnected() || !BluetoothPairingEvent.validAddress(address)) return -1;
        try {
            if (session.remote.getHelperVersion() != BuildConfig.VERSION_CODE) return -1;
            if (connection.snapshot() != session) return -1;
            return session.remote.removePodBluetoothBond(address);
        } catch (Exception unavailable) { return -1; }
    }
    /**
     * Bluetooth Input's services, held by the helper while Toolkit is gone (BluetoothInputStandby). Blocking binder
     * calls: never on the main thread. No version check: a helper from another build still holds and releases them
     * (older ones lack the calls, which then fail harmlessly). The helper's answer (see IPrivilegedService.aidl), or -1
     * with no helper.
     */
    int armBluetoothInputStandby(IBinder owner, boolean keys, byte[] pnp, String[] addresses, int[] flags) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null || !isConnected()) return -1;
        try { return session.remote.armBluetoothInputStandby(owner, keys, pnp, addresses, flags); }
        catch (Exception unavailable) { return -1; }
    }
    /**
     * The connected helper's Binder, or null with no helper: a different one is a helper that started later or replaced
     * the last one (and has no arm). Blocking briefly (one ping): never on the main thread.
     */
    IBinder connectedHelperBinder() {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null || !isConnected()) return null;
        IBinder binder = session.remote.asBinder();
        return connection.snapshot() == session ? binder : null;
    }
    int disarmBluetoothInputStandby() {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null || !isConnected()) return -1;
        try { return session.remote.disarmBluetoothInputStandby(); }
        catch (Exception unavailable) { return -1; }
    }
    int releaseBluetoothInputStandby(IBinder owner) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null || !isConnected()) return -1;
        try { return session.remote.releaseBluetoothInputStandby(owner); }
        catch (Exception unavailable) { return -1; }
    }
    /** Decline one device's stray pairing request (helper). Blocking: never on the main thread. */
    int declinePodBluetoothPairing(String address) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null || !isConnected() || !BluetoothPairingEvent.validAddress(address)) return -1;
        try {
            if (session.remote.getHelperVersion() != BuildConfig.VERSION_CODE) return -1;
            if (connection.snapshot() != session) return -1;
            return session.remote.declinePodBluetoothPairing(address);
        } catch (Exception unavailable) { return -1; }
    }
    /**
     * The identity address the Pod's Bluetooth holds for a device that paired under a private address (helper), the
     * address itself when it has none, or null when unavailable. Blocking: never on the main thread.
     */
    String podBluetoothIdentity(String address) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null || !isConnected() || !BluetoothPairingEvent.validAddress(address)) return null;
        try {
            if (session.remote.getHelperVersion() != BuildConfig.VERSION_CODE) return null;
            if (connection.snapshot() != session) return null;
            String identity = session.remote.podBluetoothIdentity(address);
            return BluetoothPairingEvent.validAddress(identity) ? identity : null;
        } catch (Exception unavailable) { return null; }
    }
    /** The Pod's audio for one device (helper). Blocking: never on the main thread. -1 no helper. */
    int changePodAudioProfile(String address, int profile, boolean restore) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null || !isConnected() || !BluetoothPairingEvent.validAddress(address)) return -1;
        try {
            if (session.remote.getHelperVersion() != BuildConfig.VERSION_CODE) return -1;
            if (connection.snapshot() != session) return -1;
            return session.remote.changePodAudioProfile(address, profile, restore);
        } catch (Exception unavailable) { return -1; }
    }
    /**
     * Bluetooth from a voice command: only on the {@code expected} connection, and only while {@code allowed} (the
     * press) still holds, checked again right before the radio changes. -2 when not allowed any more.
     */
    int setPodBluetoothEnabled(boolean enabled, Object expected, java.util.function.BooleanSupplier allowed) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null || session != expected || !isConnected()) return -1;
        if (!allowed.getAsBoolean()) return -2;
        try {
            if (session.remote.getHelperVersion() != BuildConfig.VERSION_CODE) return -1;
            if (connection.snapshot() != session || !isConnected()) return -1;
            if (!allowed.getAsBoolean()) return -2;
            return session.remote.setPodBluetoothEnabled(enabled);
        } catch (Exception unavailable) { return -1; }
    }
    /** The Bluetooth button (helper). Blocking: never on the main thread. -1 no helper. */
    int setPodBluetoothEnabled(boolean enabled) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null || !isConnected()) return -1;
        try {
            if (session.remote.getHelperVersion() != BuildConfig.VERSION_CODE) return -1;
            if (connection.snapshot() != session) return -1;
            return session.remote.setPodBluetoothEnabled(enabled);
        } catch (Exception unavailable) { return -1; }
    }
    int[] setPodBrightnessPercent(Object expected, int percent, java.util.function.BooleanSupplier allowed) {
        if (!PodBrightnessPolicy.validPercent(percent)) return new int[]{PodBrightnessPolicy.INVALID, -1};
        return podBrightness(expected,percent,allowed);
    }
    private int[] podBrightness(Object expected, int percent, java.util.function.BooleanSupplier allowed) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        boolean write = percent >= 0;
        int unknown = write ? PodBrightnessPolicy.UNCONFIRMED : PodBrightnessPolicy.UNAVAILABLE;
        if (session == null || session != expected || !isConnected() || !allowed.getAsBoolean())
            return new int[]{PodBrightnessPolicy.UNAVAILABLE, -1};
        try {
            if (session.remote.getHelperVersion() != BuildConfig.VERSION_CODE)
                return new int[]{PodBrightnessPolicy.UNSUPPORTED, -1};
            if (connection.snapshot() != session || !isConnected() || !allowed.getAsBoolean())
                return new int[]{PodBrightnessPolicy.UNAVAILABLE, -1};
            int[] result = write ? session.remote.setPodBrightnessPercent(percent)
                    : session.remote.getPodBrightness();
            if (connection.snapshot() != session || result == null || result.length != 2
                    || result[0] < PodBrightnessPolicy.OK || result[0] > PodBrightnessPolicy.INVALID
                    || result[1] < -1 || result[1] > 100)
                return new int[]{unknown, -1};
            return result.clone();
        } catch (Exception unavailable) {
            // A lost write reply may follow a successful change. Never replay it.
            return new int[]{unknown, -1};
        }
    }

    void updatePodTimeToolState(Object expected,long pageSession,long revision,int mode,int selectedField,long valueMillis,boolean running) {
        RemoteConnection.Session<IPrivilegedService,Backend> owner=connection.snapshot();
        if(owner==null||owner!=expected||pageSession<=0||revision<=0)return;
        callRemote(remote->{
            if(connection.snapshot()!=owner||remote!=owner.remote)return false;
            remote.updatePodTimeToolState(pageSession,revision,mode,selectedField,valueMillis,running);
            return true;
        });
    }
    void updatePodSettingsWidget(Object expected, long pageSession, long revision, PodSettingsState state, byte[] image) {
        RemoteConnection.Session<IPrivilegedService, Backend> owner=connection.snapshot();
        if(owner==null||owner!=expected||pageSession<=0||revision<=0)return;
        int[] wire = {state.brightnessStatus, state.brightnessPercent, state.busy ? 1 : 0,
                state.debuggingAwake ? 1 : 0, state.utilitiesAwake ? 1 : 0, state.remoteControlsAwake ? 1 : 0,
                state.indicatorMode, state.screenshotMode, state.statusMode, state.cameraStyle,
                state.lowPowerStandby < 0 ? -1 : state.lowPowerStandby | (state.standbyChangeable ? 2 : 0)};
        callRemote(remote -> {
            if (connection.snapshot() != owner || remote != owner.remote) return false;
            int helper = remote.getHelperVersion();
            return remote.updatePodSettingsWidget(pageSession, revision, helper >= 1094 ? wire
                    : java.util.Arrays.copyOf(wire, helper >= 1016 ? 10 : 9), image);
        });
    }
    void updatePodDebuggingWidget(int[] shape,byte[] image){callRemote(remote->remote.updatePodDebuggingWidget(shape,image));}
    void updatePodCameraWidget(int[] shape,byte[] image){callRemote(remote->remote.updatePodCameraWidget(shape,image));}
    void updatePodAndroidWidget(int[] shape,byte[] image){
        long[] wait=WidgetSetupHandoff.drawnTokens();  // The countdown and Cancel this picture shows, if any
        callRemote(remote->{sendSetupWait(remote,wait);return remote.updatePodAndroidWidget(shape,image);});
    }
    /** Blocking; call off the main thread, in order with openPodCameraSurface. */
    void closePodCameraSurface(){
        RemoteConnection.Session<IPrivilegedService, Backend> session=connection.snapshot();
        if(session==null)return;
        try{session.remote.closePodCameraSurface();}catch(Exception unavailable){}
    }
    // The manual test uses only the helper session that displayed the control.
    void grantPreviewCamera(Object expected) {
        RemoteConnection.Session<IPrivilegedService,Backend> session = connection.snapshot();
        if (session == null || session != expected) return;
        try { session.remote.grantPodCameraPermission(); } catch (Exception unavailable) { /* recheck locally */ }
    }
    android.view.Surface openPreviewSurface(Object expected) {
        RemoteConnection.Session<IPrivilegedService,Backend> session = connection.snapshot();
        if (session == null || session != expected) return null;
        try { return session.remote.openPodCameraSurface(416,416); } catch (Exception unavailable) { return null; }
    }
    void closePreviewSurface(Object expected) {
        RemoteConnection.Session<IPrivilegedService,Backend> session = connection.snapshot();
        if (session == null || session != expected) return;
        try { session.remote.closePodCameraSurface(); } catch (Exception unavailable) { /* helper ended */ }
    }
    int grantPodPreviewUsb(Object expected, String name) {
        RemoteConnection.Session<IPrivilegedService,Backend> session = connection.snapshot();
        if (session == null || session != expected) return CAMERA_GRANT_NO_HELPER;
        try { return session.remote.grantPodPreviewUsb(name); }
        catch (Exception unavailable) { return CAMERA_GRANT_NO_HELPER; }
    }
    /** Blocking; call off the main thread. */
    /** A {@link PodCameraHost} GRANT_* code; {@link #CAMERA_GRANT_NO_HELPER} when no helper answered. */
    int grantPodCameraUsb(String deviceName){
        RemoteConnection.Session<IPrivilegedService, Backend> session=connection.snapshot();
        if(session==null)return CAMERA_GRANT_NO_HELPER;
        try{return session.remote.grantPodCameraUsb(deviceName);}catch(Exception unavailable){return CAMERA_GRANT_NO_HELPER;}
    }
    static final int CAMERA_GRANT_NO_HELPER=-100;
    /** Blocking; call off the main thread. Only after the user tapped Allow on the Pod camera page. */
    boolean grantPodCameraPermission(){
        RemoteConnection.Session<IPrivilegedService, Backend> session=connection.snapshot();
        if(session==null)return false;
        try{return session.remote.grantPodCameraPermission();}catch(Exception unavailable){return false;}
    }
    /** Blocking; call off the main thread. Null unless the camera page is what the Pod shows. */
    android.view.Surface openPodCameraSurface(int width,int height){
        RemoteConnection.Session<IPrivilegedService, Backend> session=connection.snapshot();
        if(session==null)return null;
        try{return session.remote.openPodCameraSurface(width,height);}catch(Exception unavailable){return null;}
    }
    void connectPodWifi(String token,String password,java.util.function.Consumer<String> callback){
        RemoteConnection.Session<IPrivilegedService, Backend> session=connection.snapshot();
        if(session==null){main.post(()->callback.accept("Shizuku or root required"));return;}
        wifiExecutor.execute(()->{
            String result;
            try{result=session.remote.connectPodWifi(token,password);}
            catch(Exception unavailable){result="Wi-Fi helper unavailable";}
            String outcome=result;main.post(()->callback.accept(outcome));
        });
    }
    void updatePodWifiBrowser(int[] shape,byte[] image){
        callRemote(remote -> remote.updatePodWifiBrowser(shape,image));
    }

    void forgetPodWifi(String token,java.util.function.Consumer<String> callback){
        RemoteConnection.Session<IPrivilegedService, Backend> session=connection.snapshot();
        if(session==null){main.post(()->callback.accept("Shizuku or root required"));return;}
        wifiExecutor.execute(()->{
            String result;
            try{result=session.remote.forgetPodWifi(token);}
            catch(Exception unavailable){result="Wi-Fi helper unavailable · refresh to check";}
            String outcome=result;main.post(()->callback.accept(outcome));
        });
    }

    void openPodCastPage(java.util.function.Consumer<String> callback) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null) {
            main.post(() -> callback.accept("Shizuku or root required to open Cast directly"));
            return;
        }
        bannerExecutor.execute(() -> {
            String result;
            try { result = session.remote.openPodCastPage(); }
            catch (Exception unavailable) { result = PodCastNavigator.UNAVAILABLE; }
            String outcome = result;
            main.post(() -> callback.accept(outcome));
        });
    }

    public void swipe(float startX, float startY, float endX, float endY, long durationMs) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if (current == null) return;
        inputExecutor.execute(() -> {
            try { current.injectSwipe(startX, startY, endX, endY, durationMs); }
            catch (Exception exception) { handleRemoteFailure(session, exception); }
        });
    }

    public void swipeTrace(float[] points) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if(current==null || !SwipeTrace.valid(points)) return;
        float[] copy=points.clone();
        inputExecutor.execute(() -> {
            try { current.injectSwipeTrace(copy); }
            catch(Exception exception) { handleRemoteFailure(session, exception); }
        });
    }

    public void liveSwipe(int action,float x,float y,long time) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if(current==null)return;
        inputExecutor.execute(() -> {
            try { current.injectLiveSwipe(action,x,y,time); }
            catch(Exception exception) { handleRemoteFailure(session, exception); }
        });
    }

    public void scroll(float verticalAmount) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if (current == null) return;
        inputExecutor.execute(() -> {
            try { current.injectScroll(verticalAmount); }
            catch (Exception exception) { handleRemoteFailure(session, exception); }
        });
    }

    public void scrollAxes(float horizontalAmount, float verticalAmount) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if (current == null) return;
        inputExecutor.execute(() -> {
            try { current.injectScrollAxes(horizontalAmount, verticalAmount); }
            catch (Exception exception) { handleRemoteFailure(session, exception); }
        });
    }

    public void refreshTargetDisplay() {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if (current == null) return;
        inputExecutor.execute(() -> {
            try { current.getTargetDisplayInfo(); }
            catch (Exception exception) { handleRemoteFailure(session, exception); }
        });
    }

    /** One owned return request, using an existing connection only; never requests access. */
    void returnToToolkitWindow(int taskId, java.util.function.BooleanSupplier stillOwned,
            java.util.function.Consumer<String> result) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null || taskId < 0) { main.post(() -> result.accept("unavailable")); return; }
        shizukuProviderExecutor.execute(() -> {
            String status = "cancelled";
            if (stillOwned.getAsBoolean() && connection.snapshot() == session) {
                try { status = session.remote.returnToToolkitWindow(taskId); }
                catch (Exception unavailable) { status = "unavailable"; }
            }
            String answer = status;
            main.post(() -> result.accept(answer));
        });
    }

    Object widgetSetupSession(){
        return isModeReady(AppPreferences.getPrivilegeMode(context))?connection.snapshot():null;
    }

    void androidWidgetSetup(int action,long request,long deadline,java.util.function.Consumer<String> result){
        RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
        if(session==null){main.post(()->result.accept(WidgetSetupPolicy.WAIT));return;}
        shizukuProviderExecutor.execute(()->{
            String status=WidgetSetupPolicy.CANCELLED;
            if(connection.snapshot()==session)try{status=session.remote.androidWidgetSetup(action,request,deadline);}
            catch(Exception unavailable){status=WidgetSetupPolicy.FAILED;}
            String answer=status;
            main.post(()->result.accept(connection.snapshot()==session?answer:WidgetSetupPolicy.CANCELLED));
        });
    }

    public void showController() {
        callRemote(IPrivilegedService::showPodController);
    }

    public void showNativeTrackpad() {
        callRemote(IPrivilegedService::showNativeTrackpad);
    }

    public void hideController() {
        callRemote(IPrivilegedService::hidePodController);
    }

    public void setRawGestureState(int state) {
        setRawGestureState(state, null);
    }

    public void setGestureMode(String mode) {
        callRemote(remote -> remote.setGestureMode(mode));
    }

    public void setRawGestureState(int state, RawStateResult result) {
        setRawGestureState(state, null, result);
    }

    void setRawGestureState(int state, java.util.function.BooleanSupplier valid,
            RawStateResult result) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if (current == null) {
            if (result != null) main.post(() -> result.onResult(false));
            return;
        }
        inputExecutor.execute(() -> {
            if (valid != null && (connection.snapshot() != session || !valid.getAsBoolean())) return;
            try {
                boolean accepted = current.setRawGestureState(state);
                Log.i(TAG, "Raw controller state " + state + " accepted=" + accepted);
                if (result != null) main.post(() -> {
                    if (valid == null || (connection.snapshot() == session && valid.getAsBoolean())) result.onResult(accepted);
                });
            } catch (Exception exception) {
                handleRemoteFailure(session, exception);
                if (result != null) main.post(() -> {
                    if (valid == null || (connection.snapshot() == session && valid.getAsBoolean())) result.onResult(false);
                });
            }
        });
    }

    public void getGestureControllerState(ControllerStateResult result) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if (current == null) {
            if (result != null) main.post(() -> result.onResult(-1, null));
            return;
        }
        inputExecutor.execute(() -> {
            int state = -1;
            String mode = null;
            try {
                String[] snapshot = current.getGestureControllerState();
                if (snapshot != null && snapshot.length >= 2) {
                    state = Integer.parseInt(snapshot[0]);
                    mode = snapshot[1];
                }
            } catch (Exception exception) {
                handleRemoteFailure(session, exception);
            }
            int finalState = state;
            String finalMode = mode;
            if (result != null) {
                main.post(() -> {
                    // A healthy replacement may attach before this queued result is
                    // delivered. Readiness belongs to this attachment, not its successor.
                    if (connection.snapshot() != session) result.onResult(-1, null);
                    else result.onResult(finalState, finalMode);
                });
            }
        });
    }

    public void renewControllerLease() {
        callRemote(IPrivilegedService::renewControllerLease);
    }

    public void setControllerFeedbackPolicy(long popupDurationMs, float hapticScale, int popupStyle) {
        callRemote(remote -> remote.setControllerFeedbackPolicy(
                popupDurationMs, hapticScale, popupStyle));
    }

    public void setControllerFeedbackAsset(String key, byte[] imagePng) {
        callRemote(remote -> remote.setControllerFeedbackAsset(key, imagePng));
    }

    public void setHideCursorInCustomMode(boolean hide) {
        callRemote(remote -> remote.setHideCursorInCustomMode(hide));
    }
    public void configureStandbyShortcut(boolean enabled) {
        callRemote(remote -> { remote.configureStandbyShortcut(enabled); return true; });
    }
    public void configureWidgetScreenshot(boolean enabled) {
        callRemote(remote -> { remote.configureWidgetScreenshot(enabled); return true; });
    }
    void configureWidgetKeepAwake(boolean enabled){callRemote(remote->{remote.configureWidgetKeepAwake(enabled);return true;});}
    /** The Wallpaper page's photo (JPEG; empty removes) and settings, and the page indicator mode. */
    void setPodWallpaper(byte[] imageJpeg){if(imageJpeg!=null)callRemote(remote->remote.setPodWallpaper(imageJpeg));}
    void configurePodWallpaper(int[] settings,float[] framing){
        if(settings!=null&&framing!=null)callRemote(remote->remote.configurePodWallpaper(settings,framing));
    }
    void configurePodPageIndicator(int mode){callRemote(remote->remote.configurePodPageIndicator(PageIndicator.sanitize(mode)));}
    /** Status row at the top of the widgets (always, when touched, off). */
    void configurePodCloseButton(int mode){if(WidgetCloseButton.valid(mode))callRemote(remote->remote.configurePodCloseButton(mode));}
    void configurePodStatusRow(int mode){callRemote(remote->remote.configurePodStatusRow(StatusRowMode.sanitize(mode)));}
    /** Volume ring and % on INAIR's own Pod screen while the media volume changes. */
    void configurePodVolumeOverlay(boolean enabled){callRemote(remote->remote.configurePodVolumeOverlay(enabled));}
    /** The Timer/Stopwatch tab and Utilities screen being drawn, so the Pod's touch handling matches. */
    void setPodWidgetToolModes(int timeMode,int sensorMode){callRemote(remote->remote.setPodWidgetToolModes(timeMode,sensorMode));}
    void configureUtilitiesKeepAwake(boolean enabled){callRemote(remote->{remote.configureUtilitiesKeepAwake(enabled);return true;});}
    void configureRemoteControlsKeepAwake(boolean enabled){callRemote(remote->{remote.configureRemoteControlsKeepAwake(enabled);return true;});}
    private RemoteConnection.Session<IPrivilegedService, Backend> widgetWifiSession;
    private PodWifiStatus.Snapshot widgetWifiSent;
    void configurePodWidgetWifiStatus(PodWifiStatus.Snapshot status){
        RemoteConnection.Session<IPrivilegedService, Backend> attached=connection.snapshot();
        if(attached==null||status==null)return;
        PodWifiStatus.Snapshot signal=new PodWifiStatus.Snapshot(status.link(),status.level());
        if(widgetWifiSession==attached&&signal.equals(widgetWifiSent))return;
        widgetWifiSession=attached;widgetWifiSent=signal;
        inputExecutor.execute(()->{
            if(connection.snapshot()!=attached)return;
            try{attached.remote.configurePodWidgetWifiStatus(signal.link(),signal.level());}
            catch(Exception failure){handleRemoteFailure(attached,failure);}
        });
    }
    void configurePodWidgetNavigation(String state){callRemote(remote->{remote.configurePodWidgetNavigation(state);return true;});}
    /** A fixed USB Camera notice code ({@link PodCameraWidget#NOTICE_SAVED}...) in the Pod's notice bubble. */
    void showPodCameraNotice(int kind){callRemote(remote->{remote.showPodCameraNotice(kind);return true;});}
    void showPodWidgetScreenshotResult(int id,boolean saved){callRemote(remote->{remote.showPodWidgetScreenshotResult(id,saved);return true;});}
    void showPodWidgetScreenshotResult(int id,boolean saved,int mode){
        // Both backends already require this APK's helper version before attach.
        // Never replay an uncertain call as a second legacy completion.
        callRemote(remote->{remote.showPodWidgetScreenshotResultV2(id,saved,WidgetScreenshotFeedback.normalize(mode));return true;});
    }
    public void configureWidgetWake(boolean enabled) {
        callRemote(remote -> { remote.configureWidgetWake(enabled); return true; });
    }
    void notifyPodWidgetWakeEvent(int event) {
        callRemote(remote -> { remote.notifyPodWidgetWakeEvent(event); return true; });
    }
    /** Offers the last helper's vouched renderer format to the current helper. */
    void configureRendererFormatHandoff() {
        long[] handoff = context == null ? null : RendererFormatHandoffStore.load(context);
        if (handoff == null) return;
        callRemote(remote -> { remote.configureRendererFormatHandoff(handoff); return true; });
    }
    /** Sends the system-font image so helper-drawn Pod text matches app-drawn pages. */
    void configurePodTextAtlas() {
        callRemote(remote -> {
            SafeBitmapText.Export atlas = SafeBitmapText.export();
            return atlas != null && remote.configurePodTextAtlas(atlas.png(), atlas.codepoints(), atlas.metrics());
        });
    }
    /** Shown custom modes in cycle order; the helper keeps Native Air Mouse as position 0. */
    public void configureGestureModes(int[] shownOrder) {
        int[] order = GestureModeOrder.of(shownOrder).shown();
        callRemote(remote -> { remote.configureGestureModes(order); return true; });
    }

    void configureWindowDistanceFeedback(boolean enabled) {
        var owner = connection.snapshot();
        if (owner == null || !isConnected()) return;
        callRemote(remote -> {
            if (connection.snapshot() != owner || remote != owner.remote) return false;
            remote.configureWindowDistanceFeedback(enabled);
            return true;
        });
    }
    /** Reader's page-turn method. Older helpers lack the transaction and have no Reader. */
    public void configureReader(int turnMethod) {
        int method = ReaderGesture.method(turnMethod);
        callRemote(remote -> {
            if (remote.getHelperVersion() >= 734) remote.configureReader(method);
            return true;
        });
    }
    /** Scroll settings and the Trackpad's extra acceleration and two-finger wheel. Older helpers keep 970's feel. */
    public void configureScrollFeel(float scrollSpeed, boolean natural, float trackpadExtra, boolean trackpadWheel) {
        float speed = ScrollSettings.normalizeSpeed(scrollSpeed);
        float extra = Float.isFinite(trackpadExtra) ? Math.max(0f, Math.min(TrackpadPointerFeel.MAX_EXTRA, trackpadExtra)) : 0f;
        callRemote(remote -> {
            if (remote.getHelperVersion() >= 971) remote.configureScrollFeel(speed, natural, extra, trackpadWheel);
            return true;
        });
    }
    /** Trackpad taps in Flutter apps sent again as normal clicks. Older helpers don't have it. */
    public void configureTrackpadClickFix(boolean enabled) {
        callRemote(remote -> {
            if (remote.getHelperVersion() >= 980) remote.configureTrackpadClickFix(enabled);
            return true;
        });
    }
    /** Reader's zoom style. Older helpers always zoom continuously. */
    public void configureReaderZoom(int style) {
        int value = ReaderGesture.zoomStyle(style);
        callRemote(remote -> {
            if (remote.getHelperVersion() >= 742) remote.configureReaderZoom(value);
            return true;
        });
    }
    public void configureTrackpad(float speed, boolean tap, boolean hold, int assistLevel) {
        callRemote(remote -> {
            remote.configureTrackpadV3(speed, tap, hold,
                    TrackpadSlowDragAssist.normalize(assistLevel));
            return true;
        });
    }
    /** PC-style pointer. Older helpers keep the classic multiplier. */
    public void configureTrackpadFeel(boolean smooth) {
        callRemote(remote -> {
            if (remote.getHelperVersion() >= 746) remote.configureTrackpadFeel(smooth);
            return true;
        });
    }
    public void configureTrackpadPacing(int level) {
        int normalized = TrackpadPointerPacing.normalize(level);
        callRemote(remote -> {
            int version = remote.getHelperVersion();
            if (version >= 747)
                remote.configureTrackpadPacing(TrackpadPointerPacing.forHelperVersion(normalized, version));
            return true;
        });
    }

    /** Optional pointer-only gain compensation. Older helpers keep existing behavior. */
    public void configureTrackpadAccelerationCompensation(boolean enabled) {
        callRemote(remote -> {
            if (remote.getHelperVersion() >= 753) remote.configureTrackpadAccelerationCompensation(enabled);
            return true;
        });
    }

    public void setCustomGestureActivationAllowed(boolean allowed) {
        callRemote(remote -> remote.setCustomGestureActivationAllowed(allowed));
    }

    public void setHomeButtonPolicy(int externalAction, int standaloneAction,
            int externalCenterHomeAction, int standaloneCenterHomeAction,
            int externalCenterVolumeAction, int standaloneCenterVolumeAction,
            int preferredWidgetPage) {
        callRemote(remote -> remote.setHomeButtonPolicy(
                externalAction, standaloneAction,
                externalCenterHomeAction, standaloneCenterHomeAction,
                externalCenterVolumeAction, standaloneCenterVolumeAction,
                preferredWidgetPage));
    }

    public void setWindowLayoutPolicy(
            int defaultLayout, String[] packageNames, int[] layouts) {
        callRemote(remote -> remote.setWindowLayoutPolicy(
                defaultLayout, packageNames, layouts));
    }

    /**
     * Every app's layout, AI 3D and gesture rules (with gesture waits) in both window modes, the default
     * layout and the fan rules, in one call. A switched-off app keeps INAIR's default layout (the default rule), no fan
     * rule and nothing else. A helper before 945 gets the forms it understands: one rule with the modes it applies in
     * (Single-window's when the two modes differ).
     */
    void setAutomations(Context source) {
        if (source == null) return;
        // Each app's own rule (turned-off ones left out) merged with its group's.
        java.util.Map<String, PerAppAutomationSettings.Rule> rules = AutomationGroups.effective(source);
        String own = source.getPackageName();
        int defaultLayout = AppPreferences.getDefaultWindowLayout(source).layoutId;
        java.util.Map<String, Integer> fanRules = AutomationGroups.effectiveValues(rules, AutomationGroups.FAN);
        int idleMode = PerAppAutomationSettings.fanIdleMode(source);
        String[] fanPackages = fanRules.keySet().toArray(new String[0]);
        int[] fans = new int[fanPackages.length];
        for (int i = 0; i < fanPackages.length; i++) fans[i] = fanRules.get(fanPackages[i]);
        java.util.List<String> packages = new java.util.ArrayList<>();
        java.util.List<Integer> values = new java.util.ArrayList<>();
        // Older helpers: layouts with their window modes, AI 3D rules with theirs, gesture rules.
        java.util.List<String> layoutPackages = new java.util.ArrayList<>(), aiPackages = new java.util.ArrayList<>(),
                gesturePackages = new java.util.ArrayList<>();
        java.util.List<Integer> layoutValues = new java.util.ArrayList<>(), layoutScopes = new java.util.ArrayList<>(),
                aiValues = new java.util.ArrayList<>(), aiScopes = new java.util.ArrayList<>(),
                gestureValues = new java.util.ArrayList<>();
        int[] modes = {PerAppAutomationSettings.SINGLE, PerAppAutomationSettings.MULTI};
        for (java.util.Map.Entry<String, PerAppAutomationSettings.Rule> entry : rules.entrySet()) {
            String pkg = entry.getKey();
            PerAppAutomationSettings.Rule rule = entry.getValue();
            int[] row = new int[8];
            boolean any = false;
            for (int m = 0; m < 2; m++) {
                int mode = modes[m];
                AppPreferences.WindowLayout layout = rule.layout(mode);
                row[m] = layout == AppPreferences.WindowLayout.DEFAULT ? MODE_RULE_NONE : layout.layoutId;
                int ai3d = rule.ai3d(mode);
                row[2 + m] = ai3d == Ai3dRules.UNCHANGED || Ai3dRules.excluded(pkg) ? MODE_RULE_NONE : ai3d;
                int gesture = PerAppAutomationSettings.gestureIndex(rule.gesture(mode));
                row[4 + m] = rule.gesture(mode) == PerAppAutomationSettings.UNCHANGED || pkg.equals(own)
                        || !PerAppAutomationSettings.validGestureIndex(gesture) ? MODE_RULE_NONE : gesture;
                row[6 + m] = row[4 + m] == MODE_RULE_NONE ? 0 : rule.effectiveWaitGesture(mode);
                for (int j : new int[]{m, 2 + m, 4 + m}) any |= row[j] != MODE_RULE_NONE;
            }
            if (any) {
                packages.add(pkg);
                for (int value : row) values.add(value);
            }
            int single = row[0], multi = row[1];
            if (single != MODE_RULE_NONE || multi != MODE_RULE_NONE) {
                layoutPackages.add(pkg);
                layoutValues.add(single != MODE_RULE_NONE ? single : multi);
                layoutScopes.add(single == multi ? PerAppAutomationSettings.BOTH
                        : single != MODE_RULE_NONE ? PerAppAutomationSettings.SINGLE : PerAppAutomationSettings.MULTI);
            }
            if (row[2] != MODE_RULE_NONE || row[3] != MODE_RULE_NONE) {
                aiPackages.add(pkg);
                aiValues.add(row[2] != MODE_RULE_NONE ? row[2] : row[3]);
                aiScopes.add(row[2] == row[3] ? Ai3dWindowScope.BOTH
                        : row[2] != MODE_RULE_NONE ? Ai3dWindowScope.SINGLE : Ai3dWindowScope.MULTI);
            }
            if (row[4] != MODE_RULE_NONE || row[5] != MODE_RULE_NONE) {
                gesturePackages.add(pkg);
                gestureValues.add(row[4] != MODE_RULE_NONE ? row[4] : row[5]);
            }
        }
        String[] names = packages.toArray(new String[0]);
        int[] modeValues = values.stream().mapToInt(Integer::intValue).toArray();
        String[] legacyLayoutPackages = layoutPackages.toArray(new String[0]);
        int[] legacyLayouts = layoutValues.stream().mapToInt(Integer::intValue).toArray();
        int[] legacyScopes = layoutScopes.stream().mapToInt(Integer::intValue).toArray();
        String[] legacyAiPackages = aiPackages.toArray(new String[0]);
        int[] legacyAi = aiValues.stream().mapToInt(Integer::intValue).toArray();
        int[] legacyAiScopes = aiScopes.stream().mapToInt(Integer::intValue).toArray();
        String[] legacyGesturePackages = gesturePackages.toArray(new String[0]);
        int[] legacyGestures = gestureValues.stream().mapToInt(Integer::intValue).toArray();
        java.util.Map<String, java.util.List<String>> companionRules = new java.util.HashMap<>();
        rules.forEach((pkg, rule) -> {
            if (!rule.companions().isEmpty() && (rule.open() & PerAppAutomationSettings.OPEN_FULLSCREEN) == 0
                    && rule.ai3dMulti() != Ai3dRules.ENABLE) companionRules.put(pkg, rule.companions());
        });
        String[] companions = CompanionApps.encode(companionRules).toArray(new String[0]);
        // Each app's "When you leave the app" (from whoever sets its gesture mode), 2 per app.
        java.util.Map<String, int[]> leave = GestureLeave.forHelper(source);
        String[] leavePackages = leave.keySet().toArray(new String[0]);
        int[] leaveValues = new int[2 * leavePackages.length];
        for (int i = 0; i < leavePackages.length; i++) {
            int[] row = leave.get(leavePackages[i]);
            leaveValues[2 * i] = row[0];
            leaveValues[2 * i + 1] = row[1];
        }
        callRemote(remote -> {
            int version = remote.getHelperVersion();
            if (version >= 945) {
                // The Disconnects rule first, bounded on its own: a later call too large to send can't keep an old
                // one running.
                boolean displayOk = version < 1083 || sendDisplayCloses(remote, groupCloseRows(source),
                        DisconnectAutomation.helperValues(DisconnectAutomation.load(source)));
                boolean ok = remote.configureModeAutomations(defaultLayout, names, modeValues, fanPackages, fans)
                        && remote.configureAutomationFanIdleMode(idleMode)
                        && (version < 1114 || remote.configureFanHeatRule(FanHeatRule.on(source), FanHeatRule.cool(source)))
                        && (version < 1115 || remote.configureFanHeatFull(FanHeatRule.full(source)))
                        && (version < 970 || remote.configureGestureLeave(leavePackages, leaveValues))
                        && (version < 1011 || remote.configureCompanionApps(companions));
                // Close rules go on their own (another call failing can't keep a removed one running), read here on
                // the serial sender so an older read can't follow a newer one.
                boolean closesOk = version < 1081 || remote.configureCloseAutomations(closeRows(source));
                // Automations' IR steps on their own as well.
                boolean irOk = version < 1119 || remote.configureIrSteps(irStepKeys(source));
                return ok && closesOk && displayOk && irOk;
            }
            boolean ok;
            if (version < 901) ok = remote.setWindowLayoutPolicy(defaultLayout, legacyLayoutPackages, legacyLayouts);
            else ok = remote.configureAutomations(defaultLayout, legacyLayoutPackages, legacyLayouts, legacyScopes,
                    fanPackages, fans) && (version < 918 || remote.configureAutomationFanIdleMode(idleMode));
            ok &= version >= 918
                    ? remote.configureScopedAi3dRules(legacyAiPackages, legacyAi, Ai3dWindowScope.SINGLE, legacyAiScopes)
                    : remote.configureAi3dRules(legacyAiPackages, legacyAi, Ai3dWindowScope.BOTH);
            if (version >= 927) ok &= remote.configureGestureRules(legacyGesturePackages, legacyGestures);
            return ok;
        });
    }

    /** Each turned-on app's own "When the app closes", as the helper's rows. */
    private static String[] closeRows(Context source) {
        java.util.Map<String, AppCloseAutomations.Closes> closeRules = new java.util.HashMap<>();
        AutomationGroups.effective(source).forEach((pkg, rule) -> {
            if (rule.closes().set() && AppCloseAutomations.subject(pkg)) closeRules.put(pkg, rule.closes());
        });
        return AppCloseAutomations.helperRows(closeRules);
    }

    /**
     * Each turned-on app group's close actions as the helper's rows, and its member apps ("owner, unit separator,
     * packages"), with each app's group decided across all groups as for their other actions. Groups with no member,
     * nothing to run once cleaned, or more members than the helper takes (a large Smart folder) are left out whole.
     */
    static String[][] groupCloseRows(Context source) {
        java.util.List<AutomationGroups.Group> all = AutomationGroups.load(source);
        java.util.List<AutomationGroups.Group> groups = new java.util.ArrayList<>();
        for (AutomationGroups.Group group : all)
            if (group.on() && AutomationGroups.cleanCloses(group.rule().closes()).set()) groups.add(group);
        if (groups.isEmpty()) return new String[][]{new String[0], new String[0]};
        java.util.Map<String, java.util.List<String>> byGroup = new java.util.LinkedHashMap<>();
        AutomationGroups.members(source, all).forEach((pkg, id) -> {
            if (AppCloseAutomations.member(pkg)) byGroup.computeIfAbsent(id, key -> new java.util.ArrayList<>()).add(pkg);
        });
        java.util.Map<String, AppCloseAutomations.Closes> rules = new java.util.HashMap<>();
        java.util.List<String> members = new java.util.ArrayList<>();
        for (AutomationGroups.Group group : groups) {
            java.util.List<String> apps = byGroup.get(group.id());
            if (apps == null || apps.isEmpty() || apps.size() > AutomationGroups.MAX_APPS) continue;
            String owner = AutomationGroups.closeKey(group.id());
            rules.put(owner, AutomationGroups.cleanCloses(group.rule().closes()));
            members.add(owner + "\u001f" + String.join("\u001f", apps));
        }
        return new String[][]{AppCloseAutomations.helperRows(rules), members.toArray(new String[0])};
    }

    /** Characters of group close rows and members sent in one call (well inside Binder's transaction limit). */
    static final int DISPLAY_CLOSE_CHARS = 200_000;

    /**
     * Groups' close actions with the Disconnects rule. When they are too much for one call (or refused), the
     * Disconnects rule still goes, with no group close actions, so an older one can't stay running.
     */
    private static boolean sendDisplayCloses(IPrivilegedService remote, String[][] groups, int[] disconnect)
            throws android.os.RemoteException {
        long chars = 0;
        for (String[] list : groups) for (String row : list) chars += row.length();
        if (chars <= DISPLAY_CLOSE_CHARS) {
            try {
                if (remote.configureDisplayCloses(groups[0], groups[1], disconnect)) return true;
            } catch (android.os.TransactionTooLargeException tooLarge) {
                // Below
            }
        }
        remote.configureDisplayCloses(new String[0], new String[0], disconnect);
        return false;
    }

    /** "not set for this window mode" in configureModeAutomations (PrivilegedUserService.MODE_RULE_NONE). */
    private static final int MODE_RULE_NONE = -2;

    /**
     * When the helper last applied each app's rule (wall-clock millis), for the list's "Last triggered" line.
     * Calls back on the main thread with null when no current helper answers (an older helper has no record).
     */
    /** The distance of the app windows open now (NaN when not Multi-window or no 948 helper). */
    void readOpenWindowDistance(java.util.function.Consumer<Float> callback) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null) {
            main.post(() -> callback.accept(Float.NaN));
            return;
        }
        inairSettingsExecutor.execute(() -> {
            float result = Float.NaN;
            try {
                if (connection.snapshot() == session && currentHelper(session.remote)
                        && session.remote.getHelperVersion() >= 948)
                    result = session.remote.readOpenWindowDistance();
            } catch (Exception unavailable) {
                result = Float.NaN;
            }
            float answer = result;
            main.post(() -> callback.accept(answer));
        });
    }

    /** Moves the open app windows to {@code distance} now; saves nothing. The latest call wins. */
    void previewOpenWindowDistance(float distance) {
        pendingOpenDistance = distance;
        if (openDistanceQueued) return;
        openDistanceQueued = true;
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null) {
            openDistanceQueued = false;
            return;
        }
        // The settings worker, not the input one: a slow INAIR call must not hold up Trackpad.
        inairSettingsExecutor.execute(() -> {
            openDistanceQueued = false;
            try {
                if (connection.snapshot() == session && currentHelper(session.remote)
                        && session.remote.getHelperVersion() >= 948)
                    session.remote.previewOpenWindowDistance(pendingOpenDistance);
            } catch (Exception unavailable) {
                Log.w(TAG, "Could not move the open windows", unavailable);
            }
        });
    }

    private volatile float pendingOpenDistance = Float.NaN;
    private volatile boolean openDistanceQueued;

    void readAutomationTriggers(java.util.function.Consumer<java.util.Map<String, Long>> callback) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null) {
            main.post(() -> callback.accept(null));
            return;
        }
        inairSettingsExecutor.execute(() -> {
            java.util.Map<String, Long> result = null;
            try {
                if (connection.snapshot() == session && currentHelper(session.remote)
                        && session.remote.getHelperVersion() >= 924) {
                    String[] reply = session.remote.readAutomationTriggers();
                    if (reply != null && reply.length <= 4 * WindowPositionRules.MAX_RULES)
                        result = PerAppAutomationSettings.decodeTriggers(java.util.Set.of(reply));
                }
            } catch (Exception unavailable) {
                result = null;
            }
            java.util.Map<String, Long> answer = result;
            main.post(() -> callback.accept(answer));
        });
    }

    record AutomationFanStatus(String winningApp, int mode) {}

    /** What runs the fan now: an app's rule (package), the heat rule ({@link FanHeatRule#KEY}), or nothing. */
    record FanController(String owner, int mode) {
        boolean heat() { return FanHeatRule.KEY.equals(owner); }
    }

    /** Reads {@link FanController} off the main thread; the callback gets null when nothing (or no helper) runs it. */
    void readFanController(java.util.function.Consumer<FanController> callback) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null) {
            main.post(() -> callback.accept(null));
            return;
        }
        inairSettingsExecutor.execute(() -> {
            FanController result = null;
            try {
                if (connection.snapshot() == session && currentHelper(session.remote)
                        && session.remote.getHelperVersion() >= 1116) {
                    String[] reply = session.remote.readFanController();
                    if (reply != null && reply.length == 2
                            && (Ai3dRules.packageName(reply[0]) || FanHeatRule.KEY.equals(reply[0]))) {
                        int mode = Integer.parseInt(reply[1]);
                        if (InairSettings.valid(InairSettings.FAN_MODE, mode)) result = new FanController(reply[0], mode);
                    }
                }
            } catch (NumberFormatException invalid) {
                // An odd reply reads as "nothing in charge".
            } catch (Exception failure) {
                handleRemoteFailure(session, failure);
            }
            FanController controller = result;
            main.post(() -> callback.accept(connection.snapshot() == session ? controller : null));
        });
    }

    void readAutomationFanStatus(String editedApp, java.util.function.Consumer<AutomationFanStatus> callback) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null) {
            main.post(() -> callback.accept(null));
            return;
        }
        inairSettingsExecutor.execute(() -> {
            AutomationFanStatus result = null;
            try {
                if (connection.snapshot() == session && currentHelper(session.remote)
                        && connection.snapshot() == session && session.remote.getHelperVersion() >= 918) {
                    String[] reply = session.remote.readAutomationFanStatus(editedApp);
                    if (reply != null && reply.length == 2 && Ai3dRules.packageName(reply[0])) {
                        int mode = Integer.parseInt(reply[1]);
                        if (InairSettings.valid(InairSettings.FAN_MODE, mode)) result = new AutomationFanStatus(reply[0], mode);
                    }
                }
            } catch (NumberFormatException invalid) {
                // Ignore an invalid reply without disrupting the connected helper.
            } catch (Exception failure) {
                handleRemoteFailure(session, failure);
            }
            AutomationFanStatus status = result;
            main.post(() -> callback.accept(connection.snapshot() == session ? status : null));
        });
    }
    public void setPreviousWindowPolicy(int policy) {
        callRemote(remote -> { remote.setPreviousWindowPolicy(policy); return true; });
    }

    void setFullWindowPolicy(int policy) {
        callRemote(remote -> { remote.setFullWindowPolicy(policy); return true; });
    }

    public void showModeChip(byte[] imagePng, long durationMs, ModeChipResult result) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if (current == null) {
            if (result != null) main.post(() -> result.onResult(false));
            return;
        }
        bannerExecutor.execute(() -> {
            boolean shown = false;
            try {
                shown = current.showModeChip(imagePng, durationMs);
            } catch (Exception exception) {
                Log.w(TAG, "Could not show privileged mode chip", exception);
            }
            boolean finalShown = shown;
            if (result != null) main.post(() -> result.onResult(finalShown));
        });
    }

    /** Voice cards and hides in the order they were asked for: a queued card skips itself when something newer follows. */
    private final java.util.concurrent.atomic.AtomicLong voiceCardSequence = new java.util.concurrent.atomic.AtomicLong();

    public void hideModeChip() {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if (current == null) return;
        voiceCardSequence.incrementAndGet();
        bannerExecutor.execute(() -> {
            try { current.hideModeChip(); }
            catch (Exception exception) {
                Log.w(TAG, "Could not hide privileged mode chip", exception);
            }
        });
    }

    public void toggleDisplayModeMenu() {
        callRemote(IPrivilegedService::toggleDisplayModeMenu);
    }

    public void hideDisplayModeMenu() {
        callRemote(IPrivilegedService::hideDisplayModeMenu);
    }

    public void setDisplayModeDpadEnabled(boolean enabled) {
        callRemote(remote -> remote.setDisplayModeDpadEnabled(enabled));
    }

    public void togglePodWidgetDeck(byte[] imagePng) {
        long[] wait = WidgetSetupHandoff.drawnTokens();
        callRemote(remote -> { sendSetupWait(remote, wait); return remote.togglePodWidgetDeck(false, imagePng); });
    }

    public void showPodWidgetDeckPage(int page, byte[] imagePng) {
        long[] wait = WidgetSetupHandoff.drawnTokens();
        callRemote(remote -> { sendSetupWait(remote, wait); return remote.showPodWidgetDeckPage(page, imagePng); });
    }
    void returnToPodWidgetPage(int page,byte[] image,java.util.function.BooleanSupplier valid,BooleanResult result){
        RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
        if(session==null){main.post(()->result.onResult(false));return;}
        long[] wait=WidgetSetupHandoff.drawnTokens();
        inputExecutor.execute(()->{
            boolean accepted=false;
            try{if(connection.snapshot()==session&&valid.getAsBoolean()){sendSetupWait(session.remote,wait);accepted=session.remote.showPodWidgetDeckPage(page,image);}}
            catch(Exception failure){handleRemoteFailure(session,failure);}
            boolean outcome=accepted;
            main.post(()->result.onResult(outcome&&valid.getAsBoolean()&&connection.snapshot()==session));
        });
    }
    void updatePodAccessPanel(Object owner,long pageSession,long revision,int[] targets,byte[] png){
        RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
        if(session==null||session!=owner)return;
        inputExecutor.execute(()->{
            try{if(connection.snapshot()==session)session.remote.updatePodAccessPanel(pageSession,revision,targets,png);}
            catch(Exception failure){handleRemoteFailure(session,failure);}
        });
    }
    void hidePodAccessDeck(){
        RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
        if(session==null)return;
        inputExecutor.execute(()->{
            try{if(connection.snapshot()==session)session.remote.hidePodWidgetDeck();}
            catch(Exception failure){handleRemoteFailure(session,failure);}
        });
    }

    void restorePodWidgetDeck(int requestId,int origin,int page,byte[] imagePng,BooleanResult result) {
        restorePodWidgetDeck(requestId,origin,page,imagePng,()->true,result);
    }
    void restorePodWidgetDeck(int requestId,int origin,int page,byte[] imagePng,java.util.function.BooleanSupplier valid,BooleanResult result) {
        long queuedAt=BuildConfig.DIAGNOSTICS&&origin==WidgetRestoreReceipt.STANDARD?android.os.SystemClock.elapsedRealtime():0;
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if (current == null) {
            main.post(() -> result.onResult(false));
            return;
        }
        long[] wait = WidgetSetupHandoff.drawnTokens();
        inputExecutor.execute(() -> {
            if(queuedAt>0)Log.i(TAG,"Standard timing request="+requestId+" input_queue_ms="+(android.os.SystemClock.elapsedRealtime()-queuedAt));
            boolean accepted = false;
            try { if(connection.snapshot()==session&&valid.getAsBoolean()){sendSetupWait(current,wait);accepted = current.restorePodWidgetDeck(requestId,origin,page,imagePng);} }
            catch (Exception failure) { handleRemoteFailure(session, failure); }
            boolean queued = accepted;
            main.post(() -> result.onResult(connection.snapshot() == session && queued));
        });
    }

    @SuppressWarnings("unchecked") // Identity is the private snapshot captured by the controller service.
    void finishWidgetStartupHandoff(Object identity,int request,boolean keep,BooleanResult result){
        if(!(identity instanceof RemoteConnection.Session<?,?>)){main.post(()->result.onResult(false));return;}
        RemoteConnection.Session<IPrivilegedService,Backend> session=(RemoteConnection.Session<IPrivilegedService,Backend>)identity;
        if(keep&&connection.snapshot()!=session){main.post(()->result.onResult(false));return;}
        inputExecutor.execute(()->{
            boolean accepted=false;
            // Cancellation targets only its original helper/lease, even after replacement.
            // Never send a stale commit, and never redirect cleanup to the new backend.
            try{if(!keep||connection.snapshot()==session)accepted=session.remote.finishWidgetStartupHandoff(request,keep);}
            catch(Exception failure){handleRemoteFailure(session,failure);}
            boolean finished=accepted;
            main.post(()->result.onResult(connection.snapshot()==session&&finished));
        });
    }

    void notifyWidgetDisplayConnection(boolean connected,long observed,long until,byte[] image,java.util.function.BooleanSupplier valid){
        RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
        if(session==null)return;
        long[] wait=WidgetSetupHandoff.drawnTokens();
        inputExecutor.execute(()->{
            if(connection.snapshot()!=session||!valid.getAsBoolean()||!WidgetDisconnectPolicy.fresh(observed,android.os.SystemClock.elapsedRealtime()))return;
            if(image!=null&&image.length>0)sendSetupWait(session.remote,wait);
            try{session.remote.notifyWidgetDisplayConnection(connected,observed,until,image);}
            catch(Exception failure){handleRemoteFailure(session,failure);}
        });
    }

    void reconcileWidgetDisconnectRecovery(){
        RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
        if(session==null){return;}
        long observed=android.os.SystemClock.elapsedRealtime();
        inputExecutor.execute(()->{
            if(connection.snapshot()!=session||!WidgetDisconnectPolicy.fresh(observed,android.os.SystemClock.elapsedRealtime()))return;
            try{session.remote.reconcileWidgetDisconnectRecovery(observed);}
            catch(Exception failure){handleRemoteFailure(session,failure);}
        });
    }

    void completeWidgetDisconnectRecovery(long request,long until,byte[] image,java.util.function.BooleanSupplier valid){
        RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
        if(session==null)return;
        long[] wait=WidgetSetupHandoff.drawnTokens();
        inputExecutor.execute(()->{
            if(connection.snapshot()!=session||!valid.getAsBoolean()||android.os.SystemClock.elapsedRealtime()>=until)return;
            sendSetupWait(session.remote,wait);
            try{session.remote.completeWidgetDisconnectRecovery(request,until,image);}
            catch(Exception failure){handleRemoteFailure(session,failure);}
        });
    }

    public void updatePodWidgetDeck(byte[] imagePng) {
        long[] wait = WidgetSetupHandoff.drawnTokens();
        callRemote(remote -> { sendSetupWait(remote, wait); return remote.updatePodWidgetDeck(imagePng); });
    }

    public void updatePodWidgetDeckPage(int page, byte[] imagePng) {
        long[] wait = WidgetSetupHandoff.drawnTokens();
        callRemote(remote -> { sendSetupWait(remote, wait); return remote.updatePodWidgetDeckPage(page, imagePng); });
    }

    /**
     * The setup requests the Widget Deck frame about to be sent shows (taken when the call was made, just after the
     * frame was drawn), sent first on the same queue: the helper applies them with that frame, so a Cancel tap comes
     * back with the request that was on screen.
     */
    private static void sendSetupWait(IPrivilegedService remote, long[] wait) {
        try { remote.setPodSetupWaitShown(wait[0], wait[1]); }
        catch (RuntimeException | android.os.RemoteException unavailable) {
            // The frame call that follows reports a lost helper; an older helper keeps Cancel's earlier rule.
        }
    }

    public void hidePodWidgetDeck() {
        callRemote(IPrivilegedService::hidePodWidgetDeck);
    }

    public void setPodWidgetDeckEnabled(boolean enabled) {
        callRemote(remote -> remote.setPodWidgetDeckEnabled(enabled));
    }

    public void setPodWidgetDeckPages(int[] pageIds) {
        callRemote(remote -> remote.setPodWidgetDeckPages(pageIds));
        configurePodWidgetNavigation(WidgetNavigationSettings.snapshot(context).wire());
        configureWidgetKeepAwake(WidgetScreenAwakeSettings.enabled(context));
        configureUtilitiesKeepAwake(WidgetScreenAwakeSettings.utilitiesEnabled(context));
        configureRemoteControlsKeepAwake(WidgetScreenAwakeSettings.remoteControlsEnabled(context));
    }

    public void setSketchSettings(int[] values) {
        if (values == null || values.length < 6) return;
        callRemote(remote -> remote.setSketchSettings(values[0], values[1],
                values[2], values[3], values[4], values[5] != 0));
        callRemote(remote -> remote.setSketchShakeClearEnabled(
                values.length < 7 || values[6] != 0));
    }

    public void setSketchDocument(byte[] imagePng) {
        if (imagePng == null || imagePng.length == 0 || imagePng.length > 900_000) return;
        callRemote(remote -> remote.setSketchDocument(imagePng));
    }

    private static final java.util.concurrent.atomic.AtomicLong mediaReadSequence=new java.util.concurrent.atomic.AtomicLong();
    private static long completedMediaRead; // Main-thread only; shared by the two widget hosts.
    public void getMediaState(MediaStateResult result) {
        long request=mediaReadSequence.incrementAndGet();
        long revision=RemoteCastNotificationService.selectionRevision();
        final String[] castState;
        try{castState=RemoteCastNotificationService.getMediaState(context);}
        catch(RuntimeException unavailable){
            main.post(()->finishMediaState(result,request,revision,null,false));return;
        }
        if (castState.length >= 7) {
            main.post(()->finishMediaState(result,request,revision,castState,true));
            return;
        }
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if (current == null) {
            main.post(()->finishMediaState(result,request,revision,new String[0],false));
            return;
        }
        try{inputExecutor.execute(() -> {
            String[] state = null;
            try {
                if(connection.snapshot()==session)state=current.getMediaStateForWidget();
            } catch (Exception exception) {
                Log.w(TAG, "Could not read active media session", exception);
            }
            String[] finalState = state;
            main.post(()->{
                if(connection.snapshot()==session)finishMediaState(result,request,revision,finalState,finalState!=null);
                else if(result!=null)result.onResult(RemoteCastNotificationService.currentPublishedState(context));
            });
        });}catch(java.util.concurrent.RejectedExecutionException closing){
            main.post(()->{if(result!=null)result.onResult(RemoteCastNotificationService.currentPublishedState(context));});
        }
    }

    private void finishMediaState(MediaStateResult result,long request,long revision,String[] state,boolean known){
        if(request<completedMediaRead){
            if(result!=null)result.onResult(RemoteCastNotificationService.currentPublishedState(context));return;
        }
        completedMediaRead=request;
        String[] published=RemoteCastNotificationService.completeMediaState(context,revision,state,known);
        // Callers use completion to schedule their next bounded read. Return the current
        // publication after a stale read; never feed the obsolete result back into Auto.
        if(result!=null)result.onResult(published!=null?published:RemoteCastNotificationService.currentPublishedState(context));
    }

    public void controlMedia(String token,int action){
        if(action<1||action>MediaWidgetLayout.PAUSE||!RemoteCastNotificationService.commandMatches(context,token))return;
        if(RemoteCastNotificationService.ownsSelection(context)){
            RemoteCastNotificationService.controlMedia(context,token,action);return;
        }
        String expected=RemoteCastNotificationService.commandSource(context,token);
        RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
        if(session==null||expected.isEmpty()||action>6)return;
        inputExecutor.execute(()->{
            if(connection.snapshot()!=session||!RemoteCastNotificationService.commandMatches(context,token)
                    ||RemoteCastNotificationService.ownsSelection(context))return;
            try{session.remote.controlMediaBound(expected,action,!RemoteCastNotificationService.autoEnabled());}
            catch(Exception failure){handleRemoteFailure(session,failure);}
        });
    }

    public void controlMedia(int action) {
        if(RemoteCastNotificationService.autoEnabled())return; // Old unbound callbacks cannot follow Auto.
        if (RemoteCastNotificationService.ownsSelection(context)) {
            RemoteCastNotificationService.controlMedia(context, action); return;
        }
        callRemote(remote -> remote.controlMedia(action));
    }
    void updateLgPickerFrame(byte[] image,int[] tokens){
        callRemote(remote->{remote.updateLgPickerFrame(image,tokens);return true;});
    }
    void openRemotePage(int page,byte[] image,int[] keys){
        callRemote(remote->{remote.openRemotePage(page,image,keys);return true;});
    }
    public void updatePodMediaTimeline(String[] state){callRemote(remote->{remote.updatePodMediaTimeline(state);return true;});}
    void updatePodVolumeState(PodVolumeController.State state){
        callRemote(remote->{remote.updatePodVolumeState(state.level(),state.maximum(),state.muted());return true;});
    }
    /** A drawn gesture's helper-side action (DrawActions code). */
    void runDrawAction(int slot, int action){
        if(!isConnected()||!DrawActions.runsInHelper(action))return;
        if (!DrawActions.kept(slot,action)) return;
        long revision = activeShortcutRevision;
        if (revision < 0) return;
        callRemote(remote->remote.runDrawShortcut(slot,action,revision));
    }
    /** A spoken command's helper-side action (a ShortcutAction code); the helper accepts it only after a voice press. */
    // Hold the exact helper used to identify the window. An old confirmation cannot
    // be delivered to a replacement helper or to a different privilege selection.
    record WindowVoiceLease(RemoteConnection.Session<IPrivilegedService,Backend> owner,
            AppPreferences.PrivilegeMode access, long handle) {}
    void prepareVoiceWindow(VoiceWindow op,int amount,String pkg,java.util.function.Consumer<WindowVoiceLease> done){
        var current=connection.snapshot();
        var access=AppPreferences.getPrivilegeMode(context);
        if(current==null||!isModeReady(access)||!op.valid(amount,pkg)){done.accept(null);return;}
        try{
            assistantExecutor.execute(()->{
                long reply=VoiceWindow.STALE;
                try{
                    if(connection.snapshot()==current&&AppPreferences.getPrivilegeMode(context)==access
                            &&current.remote.getHelperVersion()==BuildConfig.VERSION_CODE)
                        reply=current.remote.prepareVoiceWindow(op.code,amount,pkg);
                }catch(Exception unavailable){handleRemoteFailure(current,unavailable);}
                WindowVoiceLease lease=new WindowVoiceLease(current,access,reply);
                main.post(()->done.accept(connection.snapshot()==current?lease:null));
            });
        }catch(java.util.concurrent.RejectedExecutionException stopped){done.accept(null);}
    }
    void applyVoiceWindow(WindowVoiceLease lease,java.util.function.BooleanSupplier active,
            java.util.function.IntConsumer done){
        if(lease==null||lease.handle<=0||connection.snapshot()!=lease.owner||!isModeReady(lease.access)){
            done.accept(VoiceWindow.STALE);return;
        }
        try{
            assistantExecutor.execute(()->{
                int reply=VoiceWindow.STALE;
                try{
                    if(connection.snapshot()==lease.owner&&AppPreferences.getPrivilegeMode(context)==lease.access&&active.getAsBoolean())
                        reply=lease.owner.remote.applyVoiceWindow(lease.handle);
                }catch(Exception unavailable){reply=VoiceWindow.UNKNOWN;handleRemoteFailure(lease.owner,unavailable);}
                int result=reply;
                main.post(()->done.accept(connection.snapshot()==lease.owner?result:VoiceWindow.UNKNOWN));
            });
        }catch(java.util.concurrent.RejectedExecutionException stopped){done.accept(VoiceWindow.STALE);}
    }

    void runVoiceAction(int action){
        if(!isConnected())return;
        callRemote(remote->remote.runVoiceAction(action));
    }
    /** {@code done}, on the main thread: whether the helper took the action (it runs it next). */
    void runVoiceAction(int action,java.util.function.Consumer<Boolean> done){
        RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
        IPrivilegedService current=session==null?null:session.remote;
        if(current==null){main.post(()->done.accept(false));return;}
        try{
            inputExecutor.execute(()->{
                boolean ok=false;
                try{ok=current.runVoiceAction(action);}catch(Exception exception){handleRemoteFailure(session,exception);}
                boolean result=ok;
                main.post(()->done.accept(result));
            });
        }catch(java.util.concurrent.RejectedExecutionException stopped){main.post(()->done.accept(false));}
    }
    /** A voice command card: on the external display, or the Pod's own screen without one. Negative: until replaced. */
    void showVoiceCard(byte[] imagePng,long durationMs){showVoiceCard(imagePng,durationMs,null);}
    /** {@code shown}, on the main thread: whether the helper put the card on a screen. */
    void showVoiceCard(byte[] imagePng,long durationMs,java.util.function.Consumer<Boolean> shown){
        RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
        if(session==null||imagePng==null){if(shown!=null)main.post(()->shown.accept(false));return;}
        try{
            bannerExecutor.execute(()->{
                boolean ok=false;
                try{ok=session.remote.showVoiceCard(imagePng,durationMs);}
                catch(Exception failure){Log.w(TAG,"Could not show voice card",failure);}
                if(shown!=null){boolean result=ok;main.post(()->shown.accept(result));}
            });
        }catch(java.util.concurrent.RejectedExecutionException stopped){
            if(shown!=null)main.post(()->shown.accept(false));
        }
    }
    /**
     * A voice command card for both screens: {@code glassesPng} on the external display when it can be drawn there,
     * otherwise {@code podPng} on the Pod's own screen. {@code shown}, on the main thread: whether one is on a screen.
     */
    void showVoiceCards(byte[] glassesPng,byte[] podPng,long durationMs,java.util.function.Consumer<Boolean> shown){
        RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
        if(session==null||(glassesPng==null&&podPng==null)){if(shown!=null)main.post(()->shown.accept(false));return;}
        try{
            bannerExecutor.execute(()->{
                boolean ok=false;
                try{ok=session.remote.showVoiceCards(glassesPng,podPng,durationMs);}
                catch(Exception failure){Log.w(TAG,"Could not show voice card",failure);}
                if(shown!=null){boolean result=ok;main.post(()->shown.accept(result));}
            });
        }catch(java.util.concurrent.RejectedExecutionException stopped){
            if(shown!=null)main.post(()->shown.accept(false));
        }
    }
    /**
     * As {@link #showVoiceCards}, plus {@code bannerPng} (800x110) for INAIR's notification surface on the external
     * display when the glasses card can't be drawn there. Any picture may be null: a press on the Pod's own screen
     * sends only the Pod card.
     */
    void showVoiceCardSet(byte[] glassesPng,byte[] bannerPng,byte[] podPng,long durationMs,java.util.function.Consumer<Boolean> shown){
        RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
        if(session==null||(glassesPng==null&&bannerPng==null&&podPng==null)){if(shown!=null)main.post(()->shown.accept(false));return;}
        long sequence=voiceCardSequence.incrementAndGet();
        try{
            bannerExecutor.execute(()->{
                boolean ok=false;
                // A newer card or a hide is already on its way (the app has moved on): this one would only flash.
                if(sequence==voiceCardSequence.get()&&connection.snapshot()==session)
                    try{ok=session.remote.showVoiceCardSet(glassesPng,bannerPng,podPng,durationMs);}
                    catch(Exception failure){Log.w(TAG,"Could not show voice card",failure);}
                if(shown!=null){boolean result=ok;main.post(()->shown.accept(result));}
            });
        }catch(java.util.concurrent.RejectedExecutionException stopped){
            if(shown!=null)main.post(()->shown.accept(false));
        }
    }
    /**
     * A voice command's yes/no question that stays until it's answered (see IPrivilegedService.showVoiceQuestion).
     * {@code accepted}: false when it can't be on its way (then it never shows); otherwise onVoiceQuestion follows.
     */
    void showVoiceQuestion(int id,String title,String yesLabel,boolean danger,int micMs,byte[] podButtons,
            byte[] podPlain,java.util.function.Consumer<Boolean> accepted){
        RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
        if(session==null){main.post(()->accepted.accept(false));return;}
        voiceCardSequence.incrementAndGet();  // A listening card still on its way would only flash
        try{
            bannerExecutor.execute(()->{
                boolean ok=false;
                if(connection.snapshot()==session)
                    try{ok=session.remote.showVoiceQuestion(id,title,yesLabel,danger,micMs,podButtons,podPlain);}
                    catch(Exception failure){Log.w(TAG,"Could not show the voice question",failure);}
                boolean result=ok;
                main.post(()->accepted.accept(result));
            });
        }catch(java.util.concurrent.RejectedExecutionException stopped){
            main.post(()->accepted.accept(false));
        }
    }
    /** The question's microphone stopped; the Pod pictures for tapping (null on the external display). */
    void voiceQuestionMicOff(int id,byte[] podButtons,byte[] podPlain){
        RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
        if(session==null)return;
        try{
            bannerExecutor.execute(()->{
                if(connection.snapshot()!=session)return;
                try{session.remote.voiceQuestionMicOff(id,podButtons,podPlain);}
                catch(Exception failure){Log.w(TAG,"Could not update the voice question",failure);}
            });
        }catch(java.util.concurrent.RejectedExecutionException ignored){ }
    }
    /** Voice "take a screenshot": the widgets' screenshot (see IPrivilegedService.takePodWidgetScreenshot); 3 when unavailable. */
    void takePodWidgetScreenshot(java.util.function.IntConsumer result){
        RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
        if(session==null){main.post(()->result.accept(3));return;}
        try{
            bannerExecutor.execute(()->{
                int outcome=3;
                if(connection.snapshot()==session)
                    try{outcome=session.remote.takePodWidgetScreenshot();}
                    catch(Exception failure){outcome=3;}  // An older helper has no such call
                int answer=outcome;
                main.post(()->result.accept(answer));
            });
        }catch(java.util.concurrent.RejectedExecutionException stopped){
            main.post(()->result.accept(3));
        }
    }
    /**
     * Yes or no said, or the voice button pressed (yes): the helper decides (onVoiceQuestion YES or NO comes back, or
     * nothing if the question already ended). {@code sent}: false when it couldn't be asked (main thread).
     */
    void answerVoiceQuestionByVoice(int id,boolean yes,java.util.function.Consumer<Boolean> sent){
        RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
        if(session==null){main.post(()->sent.accept(false));return;}
        try{
            bannerExecutor.execute(()->{
                boolean ok=false;
                if(connection.snapshot()==session)
                    try{session.remote.answerVoiceQuestionByVoice(id,yes);ok=true;}
                    catch(Exception failure){Log.w(TAG,"Could not answer the voice question",failure);}
                boolean result=ok;
                main.post(()->sent.accept(result));
            });
        }catch(java.util.concurrent.RejectedExecutionException stopped){
            main.post(()->sent.accept(false));
        }
    }
    /** The voice command moved on (the press ended, or another card took over): the question goes. */
    void endVoiceQuestion(int id){
        RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
        if(session==null)return;
        try{
            bannerExecutor.execute(()->{
                if(connection.snapshot()!=session)return;
                try{session.remote.endVoiceQuestion(id);}
                catch(Exception failure){Log.w(TAG,"Could not end the voice question",failure);}
            });
        }catch(java.util.concurrent.RejectedExecutionException ignored){ }
    }
    /** The Pod's own media sessions (1 play/pause, 2 previous, 3 next, 6 stop), whatever Media Controls is set to. */
    void controlPodMedia(int action){
        if(action<1||action>6)return;
        callRemote(remote->remote.controlMedia(action));
    }
    /** Shows a Draw notice picture pushed just before with setControllerFeedbackAsset. */
    void showDrawFeedback(String key,long durationMs){
        if(!isConnected())return;
        callRemote(remote->remote.showDrawFeedback(key,durationMs));
    }
    /** Live path while drawing, only while the Draw gestures recorder is open. */
    void setDrawLivePreview(boolean enabled){
        if(!isConnected())return;
        callRemote(remote->remote.setDrawLivePreview(enabled));
    }
    /** Pod coordinates from the helper: even count, bounded, finite, near the 416 px surface. */
    /** Marker for a malformed finger path message (the whole stroke is ignored). */
    static final float[][] INVALID_FINGERS=new float[0][];

    /** Each finger's own path out of the concatenated points; null when none was sent (one finger, a tap). */
    static float[][] splitFingerPaths(float[] points,int[] counts,int fingers){
        if(counts==null||counts.length==0)return points==null||points.length==0?null:INVALID_FINGERS;
        if(points==null||counts.length!=fingers||counts.length<2||counts.length>DrawStrokeCapture.MAX_FINGERS)return INVALID_FINGERS;
        int total=0;
        for(int count:counts){
            if(count<1||count>DrawStrokeCapture.MAX_FINGER_POINTS)return INVALID_FINGERS;
            total+=count;
        }
        if(total*2!=points.length||!validPodValues(points))return INVALID_FINGERS;
        float[][] paths=new float[counts.length][];
        for(int f=0,at=0;f<counts.length;f++){
            paths[f]=java.util.Arrays.copyOfRange(points,at,at+counts[f]*2);
            at+=counts[f]*2;
        }
        return paths;
    }

    /** Finite Pod coordinates (any number of points; the callers bound the counts). */
    static boolean validPodValues(float[] points){
        if(points==null)return false;
        for(float value:points)if(!Float.isFinite(value)||value<-64f||value>480f)return false;
        return true;
    }

    static boolean validDrawPoints(float[] points){
        if(points==null||points.length<2||points.length%2!=0||points.length>DrawStrokeCapture.MAX_POINTS*2)return false;
        for(float value:points)if(!Float.isFinite(value)||value<-64f||value>480f)return false;
        return true;
    }
    /** The Pod was shaken in Trackpad mode; the helper rechecks the mode, then primes its mouse again. */
    void podShakeEnded(){
        if(!isConnected())return;
        callRemote(remote->{remote.podShakeEnded();return true;});
    }
    /** One tick on the Pod when the Bluetooth mouse trackpad recognizes a hold. */
    void performPodBluetoothHoldHaptic(){
        if(!isConnected()){HapticEngine.perform(context,HapticEngine.ACTIVATE);return;}
        callRemote(remote->{remote.performPodBluetoothHoldHaptic();return true;});
    }
    /** One Bluetooth Input vibration of this HapticEngine type (TICK, ACTION, MODE, ACTIVATE). */
    void performPodBluetoothHaptic(int type){
        if(!isConnected()){HapticEngine.perform(context,type);return;}
        callRemote(remote->{remote.performPodBluetoothHaptic(type);return true;});
    }
    void reportPodListening(){callRemote(remote->{remote.reportPodListening();return true;});}
    void performPodVolumeHaptic(){
        if(!isConnected()){HapticEngine.perform(context,HapticEngine.VOLUME_STEP);return;}
        callRemote(remote->{remote.performPodVolumeHaptic();return true;});
    }
    void performPodVolumeBoundaryHaptic(){
        if(!isConnected()){HapticEngine.perform(context,HapticEngine.VOLUME_LIMIT);return;}
        callRemote(remote->{remote.performPodVolumeBoundaryHaptic();return true;});
    }
    public void seekMedia(String identity,int permille){
        if(RemoteCastNotificationService.autoEnabled())return;
        if(identity==null||identity.isEmpty()||permille<0||permille>1000)return;
        if(RemoteCastNotificationService.ownsSelection(context)){
            RemoteCastNotificationService.seek(context,identity,permille);return;
        }
        callRemote(remote->remote.seekMedia(identity,permille));
    }
    public void seekMedia(String token,String identity,int permille){
        if(!MediaCommandIdentity.valid(identity)||permille<0||permille>1000
                ||!RemoteCastNotificationService.commandMatches(context,token))return;
        if(RemoteCastNotificationService.ownsSelection(context)){
            RemoteCastNotificationService.seek(context,token,identity,permille);return;
        }
        String expected=RemoteCastNotificationService.commandSource(context,token);
        RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
        if(session==null||expected.isEmpty())return;
        inputExecutor.execute(()->{
            if(connection.snapshot()!=session||!RemoteCastNotificationService.commandMatches(context,token)
                    ||RemoteCastNotificationService.ownsSelection(context))return;
            try{session.remote.seekMediaBound(expected,identity,permille);}
            catch(Exception failure){handleRemoteFailure(session,failure);}
        });
    }

    public void setNotificationListenerAccess(boolean enabled, BooleanResult result) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if (current == null) {
            if (result != null) main.post(() -> result.onResult(false));
            return;
        }
        String component = RemoteCastNotificationService.component(context)
                .flattenToString();
        inputExecutor.execute(() -> {
            boolean accepted = false;
            try {
                accepted = current.setNotificationListenerAccess(component, enabled);
            } catch (Exception exception) {
                Log.w(TAG, "Could not change notification-listener access", exception);
            }
            boolean finalAccepted = accepted;
            if (result != null) main.post(() -> result.onResult(finalAccepted));
        });
    }

    private final java.util.concurrent.atomic.AtomicBoolean batteryExemptionBusy =
            new java.util.concurrent.atomic.AtomicBoolean();
    private final ExecutorService batteryExemptionExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "inair-battery-exemption");
        thread.setDaemon(true);
        return thread;
    });

    public void setToolkitBatteryExemption(boolean exempt,
            java.util.function.Consumer<String> callback) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        AppPreferences.PrivilegeMode mode = AppPreferences.getPrivilegeMode(context);
        if (session == null || !isModeReady(mode)) {
            main.post(() -> callback.accept("unavailable"));
            return;
        }
        if (!batteryExemptionBusy.compareAndSet(false, true)) {
            main.post(() -> callback.accept("busy"));
            return;
        }
        java.util.concurrent.atomic.AtomicBoolean delivered = new java.util.concurrent.atomic.AtomicBoolean();
        main.postDelayed(() -> {
            if (delivered.compareAndSet(false, true)) callback.accept("unknown");
        }, 15_000L);
        batteryExemptionExecutor.execute(() -> {
            String status = "unknown";
            try {
                // A queued request must not mutate settings after its timeout was shown.
                if (!delivered.get() && connection.snapshot() == session
                        && AppPreferences.getPrivilegeMode(context) == mode) {
                    status = session.remote.setToolkitBatteryExemption(exempt);
                }
            } catch (Exception uncertain) {
                // Never replay: the command may have completed before Binder failed.
            } finally {
                batteryExemptionBusy.set(false);
            }
            String result = status;
            main.post(() -> {
                if (delivered.compareAndSet(false, true)) callback.accept(
                        connection.snapshot() == session
                                && AppPreferences.getPrivilegeMode(context) == mode
                                ? result : "unknown");
            });
        });
    }

    private interface BatteryAppOperation {
        String call(IPrivilegedService remote) throws Exception;
    }

    private final ExecutorService batteryAppExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "inair-battery-app-rules");
        thread.setDaemon(true);
        return thread;
    });
    private final java.util.concurrent.atomic.AtomicBoolean batteryAppWriteBusy =
            new java.util.concurrent.atomic.AtomicBoolean();

    public void getBatteryBackgroundModes(java.util.function.Consumer<String> callback) {
        batteryAppRequest(false, IPrivilegedService::getBatteryBackgroundModes, callback);
    }

    public void setAppBatteryExemption(String packageName, boolean exempt,
            java.util.function.Consumer<String> callback) {
        batteryAppRequest(true, remote -> remote.setAppBatteryExemption(packageName, exempt),
                callback);
    }

    public void setAppBackgroundMode(String packageName, String value,
            java.util.function.Consumer<String> callback) {
        batteryAppRequest(true, remote -> remote.setAppBackgroundMode(packageName, value),
                callback);
    }

    /** Restricted settings modes ("mode TAB package" lines, "unknown" or "unavailable"). */
    public void getRestrictedSettingsModes(java.util.function.Consumer<String> callback) {
        batteryAppRequest(false, IPrivilegedService::getRestrictedSettingsModes, callback);
    }

    /** "allow" or "deny" for one eligible app; the verified mode, "busy", "unavailable" or "unknown". */
    public void setRestrictedSettingsMode(String packageName, String mode, java.util.function.Consumer<String> callback) {
        batteryAppRequest(true, remote -> remote.setRestrictedSettingsMode(packageName, mode), callback);
    }

    /** Other apps' enabled accessibility services and notification listeners ("A/N TAB list" lines or "unknown"). */
    public void getAccessibilityAccessStates(java.util.function.Consumer<String> callback) {
        batteryAppRequest(false, IPrivilegedService::getAccessibilityAccessStates, callback);
    }

    /** One eligible app's accessibility service on / off; "on", "off", "busy", "unavailable" or "unknown". */
    public void setAccessibilityServiceEnabled(String component, boolean on, java.util.function.Consumer<String> callback) {
        batteryAppRequest(true, remote -> remote.setAccessibilityServiceEnabled(component, on), callback);
    }

    /** One eligible app's notification access on / off. */
    public void setNotificationListenerEnabled(String component, boolean on, java.util.function.Consumer<String> callback) {
        batteryAppRequest(true, remote -> remote.setNotificationListenerEnabled(component, on), callback);
    }

    /** Keep running: off and on again for a stopped accessibility service. */
    public void restartAccessibilityService(String component, java.util.function.Consumer<String> callback) {
        batteryAppRequest(true, remote -> remote.restartAccessibilityService(component), callback);
    }

    // Shizuku builds from the Shizuku controls. Own thread and a longer limit than the battery/app rule requests:
    // an install takes seconds and must neither wait behind nor hold up those.
    private final ExecutorService shizukuInstallExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "inair-shizuku-install");
        thread.setDaemon(true);
        return thread;
    });
    private final java.util.concurrent.atomic.AtomicBoolean shizukuInstallBusy =
            new java.util.concurrent.atomic.AtomicBoolean();

    /**
     * Has the helper install a checked Shizuku APK (see IPrivilegedService.installShizukuPackage). The result is
     * delivered even when the connection changed meanwhile (updating Shizuku can restart its manager); the caller
     * confirms the outcome from the installed version. "unavailable", "busy" or "unknown" when not sent or not answered.
     */
    public void installShizukuPackage(java.io.File apk, String sha256, boolean replaceInstalled,
            java.util.function.Consumer<String> callback) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        AppPreferences.PrivilegeMode mode = AppPreferences.getPrivilegeMode(context);
        if (session == null || !isModeReady(mode)) {
            main.post(() -> callback.accept("unavailable"));
            return;
        }
        if (!shizukuInstallBusy.compareAndSet(false, true)) {
            main.post(() -> callback.accept("busy"));
            return;
        }
        java.util.concurrent.atomic.AtomicBoolean delivered = new java.util.concurrent.atomic.AtomicBoolean();
        main.postDelayed(() -> {
            if (delivered.compareAndSet(false, true)) callback.accept("unknown");
        }, 200_000L);
        shizukuInstallExecutor.execute(() -> {
            String status = "unavailable";
            try (android.os.ParcelFileDescriptor file = android.os.ParcelFileDescriptor.open(apk,
                    android.os.ParcelFileDescriptor.MODE_READ_ONLY)) {
                if (!delivered.get() && connection.snapshot() == session
                        && AppPreferences.getPrivilegeMode(context) == mode) {
                    status = session.remote.installShizukuPackage(file, apk.length(), sha256, replaceInstalled);
                }
            } catch (Exception uncertain) {
                // The install may have finished before Binder failed: never replay it.
                status = "unknown";
            } finally {
                shizukuInstallBusy.set(false);
            }
            String result = status == null ? "unknown" : status;
            main.post(() -> {
                if (delivered.compareAndSet(false, true)) callback.accept(result);
            });
        });
    }

    /** One worker for the helper's watchdog and Turn off Root calls (each bounded on the helper's side). */
    private final ExecutorService helperTaskExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "ToolkitHelperTasks");
        thread.setDaemon(true);
        return thread;
    });

    /**
     * Shizuku's watchdog through the helper (state 0, on 1, off 2; see IPrivilegedService.shizukuWatchdog).
     * ShizukuWatchdogCommand.UNAVAILABLE without a connected helper; the intents page then sends its own broadcast.
     */
    public void shizukuWatchdog(int command, java.util.function.IntConsumer callback) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null || !isModeReady(AppPreferences.getPrivilegeMode(context))) {
            main.post(() -> callback.accept(ShizukuWatchdogCommand.UNAVAILABLE));
            return;
        }
        helperTaskExecutor.execute(() -> {
            int result;
            try {
                result = connection.snapshot() == session ? session.remote.shizukuWatchdog(command)
                        : ShizukuWatchdogCommand.UNAVAILABLE;
            } catch (Exception lost) {
                result = ShizukuWatchdogCommand.UNAVAILABLE;
            }
            int answer = result;
            main.post(() -> callback.accept(answer));
        });
    }

    /**
     * Turn off Root for Toolkit, only through Toolkit's own Root helper (see
     * IPrivilegedService.turnOffRootForToolkit). "boot=unavailable;grant=unavailable" when Root isn't connected. The caller
     * then leaves Root mode and disconnects (stopping the root daemon).
     */
    public void turnOffRootForToolkit(java.util.function.Consumer<String> callback) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        if (session == null || session.backend != Backend.ROOT || !isModeReady(AppPreferences.PrivilegeMode.ROOT)) {
            main.post(() -> callback.accept("boot=unavailable;grant=unavailable"));
            return;
        }
        // No automatic Root reconnect from here on, and the caller always gets an answer: a stuck
        // helper call ends as "unknown" after ROOT_TURN_OFF_TIMEOUT_MS, so Toolkit still leaves Root and stops the helper.
        cancelRootReconnect(true);
        java.util.concurrent.atomic.AtomicBoolean delivered = new java.util.concurrent.atomic.AtomicBoolean();
        main.postDelayed(() -> {
            if (delivered.compareAndSet(false, true)) callback.accept("boot=unknown;grant=unknown");
        }, ROOT_TURN_OFF_TIMEOUT_MS);
        helperTaskExecutor.execute(() -> {
            String result;
            try {
                result = connection.snapshot() == session ? session.remote.turnOffRootForToolkit()
                        : "boot=unavailable;grant=unavailable";
            } catch (Exception lost) {
                result = "boot=unknown;grant=unknown";
            }
            String answer = result == null ? "boot=unknown;grant=unknown" : result;
            main.post(() -> { if (delivered.compareAndSet(false, true)) callback.accept(answer); });
        });
    }

    /** The helper bounds each Magisk command to 10 s; this covers the boot script and both commands. */
    static final long ROOT_TURN_OFF_TIMEOUT_MS = 30_000L;

    /**
     * Closes libsu's cached root shell after Turn off Root for Toolkit. libsu keeps the shell it
     * started the root daemon with, and a later Root bind could reuse it without asking the root manager again. Off the
     * main thread; never opens a new shell.
     */
    public void closeRootShell() {
        com.topjohnwu.superuser.Shell cached = com.topjohnwu.superuser.Shell.getCachedShell();
        if (cached == null) return;
        Thread closer = new Thread(() -> {
            try {
                cached.close();
            } catch (Exception ignored) {
                // Already closed, or never opened.
            }
        }, "ToolkitRootShellClose");
        closer.setDaemon(true);
        closer.start();
    }

    private void batteryAppRequest(boolean write, BatteryAppOperation operation,
            java.util.function.Consumer<String> callback) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        AppPreferences.PrivilegeMode mode = AppPreferences.getPrivilegeMode(context);
        if (session == null || !isModeReady(mode)) {
            main.post(() -> callback.accept("unavailable"));
            return;
        }
        if (write && !batteryAppWriteBusy.compareAndSet(false, true)) {
            main.post(() -> callback.accept("busy"));
            return;
        }
        java.util.concurrent.atomic.AtomicBoolean delivered = new java.util.concurrent.atomic.AtomicBoolean();
        main.postDelayed(() -> {
            if (delivered.compareAndSet(false, true)) callback.accept("unknown");
        }, 20_000L);
        batteryAppExecutor.execute(() -> {
            String status = "unknown";
            try {
                if (!delivered.get() && connection.snapshot() == session
                        && AppPreferences.getPrivilegeMode(context) == mode) {
                    status = operation.call(session.remote);
                }
            } catch (Exception uncertain) {
                // A mutation may have completed before Binder failed. Never replay it.
            } finally {
                if (write) batteryAppWriteBusy.set(false);
            }
            String result = status;
            main.post(() -> {
                if (delivered.compareAndSet(false, true)) callback.accept(
                        connection.snapshot() == session
                                && AppPreferences.getPrivilegeMode(context) == mode
                                ? result : "unknown");
            });
        });
    }

    public void grantToolkitOverlay(BooleanResult result){
        RemoteConnection.Session<IPrivilegedService,Backend> session=connection.snapshot();
        AppPreferences.PrivilegeMode mode=AppPreferences.getPrivilegeMode(context);
        if(session==null||!isModeReady(mode)){if(result!=null)main.post(()->result.onResult(false));return;}
        inputExecutor.execute(()->{
            boolean accepted=false;
            try{if(connection.snapshot()==session&&AppPreferences.getPrivilegeMode(context)==mode)accepted=session.remote.grantToolkitOverlay();}
            catch(Exception unavailable){ /* No replay when a grant's outcome is uncertain. */ }
            boolean value=accepted;
            if(result!=null)main.post(()->result.onResult(connection.snapshot()==session&&AppPreferences.getPrivilegeMode(context)==mode&&value));
        });
    }
    private final java.util.concurrent.atomic.AtomicBoolean bluetoothPermissionGrantBusy =
            new java.util.concurrent.atomic.AtomicBoolean();
    private final ExecutorService bluetoothPermissionGrantExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "inair-bluetooth-permission");
        thread.setDaemon(true);
        return thread;
    });
    private enum ToolkitPermissionOperation { BLUETOOTH, NOTIFICATIONS, MICROPHONE_GRANT, MICROPHONE_REVOKE }

    /** Explicit user action only. Result is observed permission bits, never pairing/connection success. */
    public void grantToolkitBluetoothPermissions(java.util.function.IntConsumer callback) {
        requestToolkitPermission(ToolkitPermissionOperation.BLUETOOTH, callback);
    }
    /** Explicit user action only; startup continues to use Android's normal notification prompt. */
    public void grantToolkitNotificationPermission(BooleanResult callback) {
        if (callback != null) requestToolkitPermission(ToolkitPermissionOperation.NOTIFICATIONS,
                result -> callback.onResult(result == BluetoothPermissionGrant.BOTH));
    }
    private void requestToolkitPermission(ToolkitPermissionOperation operation, java.util.function.IntConsumer callback) {
        requestToolkitPermission(operation, android.Manifest.permission.RECORD_AUDIO, callback);
    }
    /** MICROPHONE_GRANT / REVOKE carry any switchable Toolkit permission (ToolkitPermissionSwitches). */
    private void requestToolkitPermission(ToolkitPermissionOperation operation, String runtimePermission,
            java.util.function.IntConsumer callback) {
        if (callback == null) return;
        if ((operation == ToolkitPermissionOperation.NOTIFICATIONS && android.os.Build.VERSION.SDK_INT < 33)
                || (operation == ToolkitPermissionOperation.BLUETOOTH && android.os.Build.VERSION.SDK_INT < 31)) {
            main.post(() -> callback.accept(BluetoothPermissionGrant.BOTH)); return;
        }
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        AppPreferences.PrivilegeMode mode = AppPreferences.getPrivilegeMode(context);
        if (session == null || !isModeReady(mode)) {
            main.post(() -> callback.accept(BluetoothPermissionGrant.UNAVAILABLE)); return;
        }
        if (!bluetoothPermissionGrantBusy.compareAndSet(false, true)) {
            main.post(() -> callback.accept(BluetoothPermissionGrant.BUSY)); return;
        }
        java.util.concurrent.atomic.AtomicBoolean delivered = new java.util.concurrent.atomic.AtomicBoolean();
        Runnable timeout = () -> {
            if (delivered.compareAndSet(false, true)) callback.accept(BluetoothPermissionGrant.UNKNOWN);
        };
        main.postDelayed(timeout, 15_000L);
        Runnable job = () -> {
            int status = BluetoothPermissionGrant.UNKNOWN;
            try {
                if (!delivered.get() && connection.snapshot() == session
                        && AppPreferences.getPrivilegeMode(context) == mode && isModeReady(mode)) {
                    int version = session.remote.getHelperVersion();
                    if (version >= 771 && version == BuildConfig.VERSION_CODE && !delivered.get()
                            && connection.snapshot() == session && AppPreferences.getPrivilegeMode(context) == mode) {
                        status = switch (operation) {
                            case BLUETOOTH -> session.remote.grantToolkitBluetoothPermissions();
                            case NOTIFICATIONS -> session.remote.grantToolkitNotificationPermission()
                                    ? BluetoothPermissionGrant.BOTH : 0;
                            case MICROPHONE_GRANT, MICROPHONE_REVOKE -> session.remote.setToolkitRuntimePermission(
                                    runtimePermission,
                                    operation == ToolkitPermissionOperation.MICROPHONE_GRANT)
                                    ? BluetoothPermissionGrant.BOTH : 0;
                        };
                    } else if (!delivered.get()) status = BluetoothPermissionGrant.UNAVAILABLE;
                }
            } catch (Exception uncertain) { /* Never replay a possibly completed permission mutation. */ }
            finally { bluetoothPermissionGrantBusy.set(false); }
            int answer = BluetoothPermissionGrant.validResult(status) ? status : BluetoothPermissionGrant.UNKNOWN;
            main.post(() -> {
                main.removeCallbacks(timeout);
                if (delivered.compareAndSet(false, true)) callback.accept(
                        connection.snapshot() == session && AppPreferences.getPrivilegeMode(context) == mode
                                && isModeReady(mode) ? answer : BluetoothPermissionGrant.UNKNOWN);
            });
        };
        try { bluetoothPermissionGrantExecutor.execute(job); }
        catch (java.util.concurrent.RejectedExecutionException unavailable) {
            bluetoothPermissionGrantBusy.set(false);
            main.removeCallbacks(timeout);
            main.post(() -> {
                if (delivered.compareAndSet(false, true)) callback.accept(BluetoothPermissionGrant.UNAVAILABLE);
            });
        }
    }

    public void setToolkitRuntimePermission(
            String permissionName, boolean enabled, BooleanResult result) {
        if (!ToolkitPermissionSwitches.switchable(permissionName)) {
            if (result != null) main.post(() -> result.onResult(false));
            return;
        }
        requestToolkitPermission(enabled ? ToolkitPermissionOperation.MICROPHONE_GRANT
                : ToolkitPermissionOperation.MICROPHONE_REVOKE, permissionName,
                status -> { if (result != null) result.onResult(status == BluetoothPermissionGrant.BOTH); });
    }

    public void setToolkitMicrophoneAppOp(boolean enabled, BooleanResult result) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if (current == null) {
            if (result != null) main.post(() -> result.onResult(false));
            return;
        }
        inputExecutor.execute(() -> {
            boolean accepted = false;
            try {
                accepted = current.setToolkitMicrophoneAppOp(enabled);
            } catch (Exception exception) {
                Log.w(TAG, "Could not change Toolkit microphone app-op", exception);
            }
            boolean finalAccepted = accepted;
            if (result != null) main.post(() -> result.onResult(finalAccepted));
        });
    }

    public void setToolkitMicrophoneForeground(boolean enabled, BooleanResult result) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if (current == null) {
            if (result != null) main.post(() -> result.onResult(false));
            return;
        }
        inputExecutor.execute(() -> {
            boolean accepted = false;
            try {
                accepted = current.setToolkitMicrophoneForeground(enabled);
            } catch (Exception exception) {
                Log.w(TAG, "Could not change microphone foreground host", exception);
            }
            boolean finalAccepted = accepted;
            if (result != null) main.post(() -> result.onResult(finalAccepted));
        });
    }

    private void callRemote(RemoteCall call) {
        RemoteConnection.Session<IPrivilegedService, Backend> session = connection.snapshot();
        IPrivilegedService current = session == null ? null : session.remote;
        if (current == null) return;
        inputExecutor.execute(() -> {
            try { call.run(current); }
            catch (Exception exception) { handleRemoteFailure(session, exception); }
        });
    }

    private interface RemoteCall {
        boolean run(IPrivilegedService remote) throws Exception;
    }

    private void handleRemoteFailure(
            RemoteConnection.Session<IPrivilegedService, Backend> session, Exception exception) {
        discardFailedConnection(session, exception, "remote call failed", false);
    }

    private void discardFailedConnection(RemoteConnection.Session<IPrivilegedService, Backend> session,
            Exception exception, String reason, boolean staleBinder) {
        Runnable discard = () -> {
            // Recheck on the main handler: a replacement can connect after the RPC
            // failed but before this task runs, including the same Binder reattached.
            if (!connection.detach(session)) return;
            if(session.backend==Backend.SHIZUKU || session.backend==Backend.SUI)
                shizukuConnector.cancel();
            if (staleBinder) {
                if (!rootSelectionPending) binding = false;
                if (session.backend == Backend.ROOT) rootBound = false;
                else shizukuBound = false;
                helperDied(reason);
            }
            Log.w(TAG, "Privilege helper disconnected: " + reason, exception);
            notifyChanged();
            if (session.backend == Backend.SHIZUKU || session.backend == Backend.SUI) {
                scheduleShizukuReconnect(reason);
            } else if (session.backend == Backend.ROOT) {
                scheduleRootReconnect(reason);
            }
        };
        if (Looper.myLooper() == main.getLooper()) discard.run();
        else main.post(discard);
    }

    /** An attached helper ended by itself; after several short-lived ones, automatic reconnects pause. */
    private void helperDied(String reason) {
        if (!restartGuard.died(android.os.SystemClock.elapsedRealtime())) return;
        cancelRootReconnect(false);
        cancelShizukuReconnect(false);
        recordShizukuDiagnostic("helper_reconnect_paused", "reason=" + reason);
        Log.w(TAG, "The helper keeps ending soon after it connects (" + reason + "); automatic reconnects wait for the user");
        notifyChanged();
    }

    /** Whether automatic reconnects are paused because the helper keeps ending (for pages and checks). */
    boolean reconnectPausedByGuard() { return restartGuard.tripped(); }

    private void scheduleRootReconnect(String reason) {
        if (rootDenied || restartGuard.tripped()) return;
        if (!AppPreferences.isControllerRequested(context) || AppPreferences.getPrivilegeMode(context)
                != AppPreferences.PrivilegeMode.ROOT
                || !AppPreferences.wasRootPreviouslyGranted(context)
                || currentService() != null || binding) return;
        main.removeCallbacks(rootReconnectAction);
        int attempt = ++rootReconnectAttempt;
        long delay = attempt > ROOT_RECONNECT_FAST_ATTEMPTS
                ? ROOT_RECONNECT_MAINTENANCE_MS
                : Math.min(ROOT_RECONNECT_MAX_MS,
                        ROOT_RECONNECT_BASE_MS << Math.min(3, attempt - 1));
        Log.w(TAG, "Scheduling root reconnect attempt=" + attempt
                + " in " + delay + "ms after: " + reason);
        nextAutomaticConnectAt = android.os.SystemClock.elapsedRealtime() + delay;
        main.postDelayed(rootReconnectAction, delay);
    }

    private void cancelRootReconnect(boolean resetAttempts) {
        main.removeCallbacks(rootReconnectAction);
        if (resetAttempts) rootReconnectAttempt = 0;
    }

    /**
     * A Stop the user asked for was confirmed. Until Shizuku runs again (its Binder arrives) or the user asks to
     * connect, there is nothing to reconnect to. Saved for this boot, so a Toolkit restart keeps it too.
     */
    private boolean shizukuStoppedByUser;
    static final String SHIZUKU_STOP_STORE = "toolkit_shizuku_stop", SHIZUKU_STOP_BOOT = "stopped_boot";

    private int bootCount() {
        return android.provider.Settings.Global.getInt(context.getContentResolver(),
                android.provider.Settings.Global.BOOT_COUNT, 0);
    }

    private boolean savedShizukuStop() {
        int boot = bootCount();
        return boot > 0 && context.getSharedPreferences(SHIZUKU_STOP_STORE, Context.MODE_PRIVATE)
                .getInt(SHIZUKU_STOP_BOOT, 0) == boot;
    }

    private void setShizukuStoppedByUser(boolean stopped) {
        if (shizukuStoppedByUser == stopped) return;
        shizukuStoppedByUser = stopped;
        int boot = bootCount();
        android.content.SharedPreferences.Editor e = context.getSharedPreferences(SHIZUKU_STOP_STORE,
                Context.MODE_PRIVATE).edit();
        if (stopped && boot > 0) e.putInt(SHIZUKU_STOP_BOOT, boot);
        else e.remove(SHIZUKU_STOP_BOOT);
        e.apply();
    }

    void noteShizukuStoppedByUser() {
        setShizukuStoppedByUser(true);
        cancelShizukuReconnect(false);
        Log.i(TAG, "Shizuku stopped by the user; helper reconnects wait until Shizuku runs again");
    }

    private void scheduleShizukuReconnect(String reason) {
        if (shizukuStoppedByUser || restartGuard.tripped()) return;
        if (!wantsShizukuRecovery() || currentService() != null || binding || rootSelectionPending) return;
        main.removeCallbacks(shizukuReconnectAction);
        int attempt = shizukuReconnectAttempt = Math.min(
                SHIZUKU_RECONNECT_MAX_ATTEMPTS + 1, shizukuReconnectAttempt + 1);
        // Boot restore and a saved-key START get one persisted startup window. After
        // it expires, stop polling; a later Binder arrival still resets this pause.
        long delay = ShizukuStartupGrace.retryDelayMs(attempt,
                Math.max(ShizukuStartFallback.startupGraceRemainingMs(context),
                        shizukuReconnectWindow.remainingMs(android.os.SystemClock.elapsedRealtime())));
        if (delay < 0L) {
            boolean newlyPaused = !shizukuRetryPaused;
            shizukuRetryPaused = true;
            if (newlyPaused) recordShizukuDiagnostic("shizuku_retry_paused", "reason=" + reason);
            Log.w(TAG, "Shizuku helper retries paused after: " + reason
                    + "; awaiting Binder or explicit reconnect");
            notifyChanged();
            return;
        }
        nextAutomaticConnectAt = android.os.SystemClock.elapsedRealtime() + delay;
        Log.w(TAG, "Scheduling Shizuku reconnect attempt=" + attempt
                + " in " + delay + "ms after: " + reason);
        main.postDelayed(shizukuReconnectAction, delay);
    }

    private void recordShizukuDiagnostic(String event, String detail) {
        try {
            BootDiagnostics.record(context, event, detail);
        } catch (RuntimeException unavailable) {
            // A journal failure must never prevent the existing recovery path.
            Log.w(TAG, "Shizuku recovery diagnostic could not be saved");
        }
    }

    private void cancelShizukuReconnect(boolean resetAttempts) {
        main.removeCallbacks(shizukuReconnectAction);
        if (resetAttempts) {
            shizukuRetryPaused = false;
            shizukuReconnectAttempt = 0;
            nextAutomaticConnectAt = 0L;
        }
    }

    public void cancelAutomaticRecovery() {
        cancelPairSwitch(null);
        cancelShizukuWake(); // A quiet Shizuku start not yet sent is dropped; its result ignored.
        cancelShizukuProviderCheck();
        shizukuReconnectWindow.cancel();
        cancelShizukuPermissionSelection();
        if (rootSelectionPending || (rootConnection != null && !rootConnection.attached)) failRootCheck("Root check canceled");
        cancelShizukuReconnect(true);
        cancelRootReconnect(true);
        nextAutomaticConnectAt = 0L;
    }

    private void cancelShizukuPermissionSelection() {
        shizukuPermissionPending = false;
        pendingSetupAuthorization = null;
        shizukuPermissionGeneration++;
        shizukuSelectionFailure = "";
    }

    private boolean isShizukuInstalled() {
        if (suiInterface()) return true; // Sui provides the Shizuku interface without the app.
        try {
            context.getPackageManager().getPackageInfo("moe.shizuku.privileged.api", 0);
            return true;
        } catch (PackageManager.NameNotFoundException exception) {
            return false;
        }
    }

    private Shizuku.UserServiceArgs shizukuArgs() {
        return new Shizuku.UserServiceArgs(new ComponentName(context, PrivilegedUserService.class))
                // A versioned suffix prevents Shizuku from reconnecting to a daemon
                // that is still running code from the APK installed before an update.
                .processNameSuffix("privileged_v" + BuildConfig.VERSION_CODE)
                // INAIR closes app windows with am force-stop. A daemon user service keeps
                // the explicitly started controller alive and lets the next UI reconnect
                // to the same tagged helper instead of spawning an orphan replacement.
                .daemon(true)
                .debuggable(false)
                .version(BuildConfig.VERSION_CODE)
                .tag("inair-os-toolkit");
    }

    // Registration and observer delivery are serialized on the app main thread.
    private RemoteConnection.Session<IPrivilegedService, Backend> modeObserverSession;
    private ExternalWindowModeObserver modeObserver;
    private boolean controllerForeground;

    // Android can defer content notifications to background processes. Keep independent fast reads then.
    void setControllerForeground(boolean foreground) {
        if (controllerForeground == foreground) return;
        controllerForeground = foreground;
        syncWindowModeObserver();
    }

    private void syncWindowModeObserver() {
        RemoteConnection.Session<IPrivilegedService, Backend> current = controllerForeground ? connection.snapshot() : null;
        if (current == modeObserverSession) return;
        if (modeObserver != null) {
            modeObserver.close();
            signalWindowModeObserver(modeObserverSession, false);
            modeObserver = null;
        }
        modeObserverSession = current;
        if (current == null) return;
        modeObserver = new ExternalWindowModeObserver(context.getContentResolver(), main, () -> {
            if (connection.snapshot() == current) signalWindowModeObserver(current, true);
        });
        signalWindowModeObserver(current, modeObserver.start());
    }

    private void signalWindowModeObserver(RemoteConnection.Session<IPrivilegedService, Backend> session,
            boolean watching) {
        try {
            session.remote.signalWindowModeObserver(gestureCallback, watching);
        } catch (android.os.RemoteException | RuntimeException unavailable) {
            // Callback death or backend disconnect restores the helper's independent checks.
        }
    }

    private void notifyChanged() {
        cancelPodBluetoothIfDetached();
        cancelPodPairingIfDetached();
        main.post(() -> {
            syncWindowModeObserver();
            for (Runnable listener : listeners) listener.run();
        });
    }
}
