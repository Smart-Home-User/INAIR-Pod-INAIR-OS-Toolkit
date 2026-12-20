package app.inairos.toolkit;

import android.os.Handler;
import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import java.security.SecureRandom;

/** One explicit Pair attempt. Helper owns the genuine challenge; transport owns the actual radio peer. */
final class BluetoothMousePairingCoordinator {
    interface Host {
        boolean current(long page);
        BluetoothMouseTransport transport();
        void changed();
    }
    static final class Prompt {
        final Object helper;
        final long page,radio,modal,deadline,observationId;
        final BluetoothPairingEvent event;
        Prompt(Object helper,long page,long radio,long deadline,BluetoothPairingEvent event){
            this.helper=helper;this.page=page;this.radio=radio;this.deadline=deadline;this.event=event;
            modal=nextId();
            observationId=event.observationId;
        }
    }
    private static final SecureRandom RANDOM=new SecureRandom();
    private static long nextId(){long value;do{value=RANDOM.nextLong()&Long.MAX_VALUE;}while(value==0);return value;}
    private static final long READY_MS=2000L;
    private static void trace(String stage){if(BuildConfig.DIAGNOSTICS)try{Log.i("INAIRBtPairing","coordinator "+stage);}catch(RuntimeException ignored){}}
    private final java.util.concurrent.atomic.AtomicInteger routeBudget=new java.util.concurrent.atomic.AtomicInteger(32);
    private void traceRoute(String stage,int event,boolean peer) {
        if (!BuildConfig.DIAGNOSTICS) return;
        try {
            if (routeBudget.getAndUpdate(value -> value > 0 ? value - 1 : 0) <= 0) return;
            int safeEvent=event>=0&&event<=5?event:0;
            Log.i("INAIRBtPairing","coordinator route="+stage+" event="+safeEvent+" peer="+peer
                    +" radio="+(radio>0)+" custom="+custom);
        } catch(RuntimeException ignored) {} // No payload identity or exceptions are logged.
    }
    private final PrivilegeBridge bridge;
    private final Context context;
    private BluetoothPairingAppObserver observer;
    private final Host host;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Object authority=new Object();
    private volatile long operation,page,radio,deadline;
    private volatile Object helper;
    private volatile Prompt prompt;
    private volatile boolean preparing,custom,submitting;
    private BluetoothPairingEvent pending;
    private String boundAddress="",status="";
    // A pairing request arrived without Android's bonding state (Bluetooth stuck mid-pairing). Stays set
    // after Pair ends, so the Bluetooth button can offer "Restart Bluetooth", until Bluetooth turns off.
    private boolean bluetoothStuck;
    boolean bluetoothStuck(){return bluetoothStuck;}
    void clearBluetoothStuck(){bluetoothStuck=false;}
    private String observedAddress="";
    private long observationSequence,activeObservationId;
    private boolean acceptedDecision;
    private long paintedAt;
    private final Runnable readyTimeout=()->{trace("ready-timeout preparing="+preparing);if(preparing)startRadio(false);};
    private final Runnable watch=this::watch;

    BluetoothMousePairingCoordinator(Context context,PrivilegeBridge bridge,Host host){this.context=context;this.bridge=bridge;this.host=host;}
    Prompt prompt(){return prompt;}
    boolean submitting(){return submitting;}
    boolean preparing(){return preparing;}
    boolean running(){return operation!=0;}
    boolean ownsRadio(long expected) {
        return expected > 0 && !preparing && radio == expected && current()
                && (helper == null || helper == bridge.getConnectionIdentity());
    }
    String status(){return status;}
    /** The two ordinary statuses once pairing is ready (the page adds the step on the other device in front). */
    static final String CONFIRM_ON_POD="Confirm the request on the Pod when it appears.",
            CONFIRM_ON_ANDROID="Pod confirmation unavailable. Confirm Android's pairing prompt.";

    void start(long ownerPage){
        cancel();
        routeBudget.set(32);
        operation=nextId();page=ownerPage;deadline=SystemClock.elapsedRealtime()+BluetoothPairingEvent.MAX_SESSION_MS;
        helper=bridge.getConnectionIdentity();preparing=true;status="Preparing Pod confirmation…";host.changed();
        trace("start helper="+(helper!=null));
        long op=operation;Object owner=helper;
        if(owner==null){startRadio(false);return;}
        observer=new BluetoothPairingAppObserver(context,new BluetoothPairingAppObserver.Listener(){
            public void request(String address,String label,int variant,int key){
                if(operation==op&&helper==owner)nativeRequest(address,label,variant,key);
            }
            public void ended(String address,int reason){
                if(operation==op&&helper==owner)nativeEnded(address,reason);
            }
        });
        if(!observer.start()){startRadio(false);return;}
        bridge.beginPodBluetoothPairing(op,deadline,new PrivilegeBridge.PodBluetoothPairingListener(){
            @Override public void onEvent(BluetoothPairingEvent event){
                long expectedRadio=radio;
                traceRoute("callback-entry",event==null?0:event.event,!boundAddress.isEmpty());
                if(operation==op&&helper==owner)event(event,expectedRadio);
                else traceRoute("callback-stale",0,false);
            }
            @Override public void onDiagnostic(int stage,int value){
                long expectedRadio=radio;
                if(operation==op&&helper==owner)pairingDiagnostic(expectedRadio,stage,value);
            }
        });
        main.postDelayed(readyTimeout,READY_MS);main.postDelayed(watch,250L);
    }
    private boolean current(){
        BluetoothMouseTransport t=host.transport();
        return operation>0&&host.current(page)&&SystemClock.elapsedRealtime()<deadline
                &&(radio==0||t!=null&&t.snapshot().epoch==radio);
    }
    private boolean customCurrent(){return current()&&custom&&observer!=null&&observer.active()
            &&helper!=null&&helper==bridge.getConnectionIdentity();}
    private void closeObserver(){BluetoothPairingAppObserver old=observer;observer=null;if(old!=null)old.close();}
    private void nativeRequest(String address,String label,int variant,int key){
        if(!customCurrent()||radio<=0||!BluetoothPairingEvent.validAddress(address)
                ||!BluetoothPairingEvent.supported(variant,key))return;
        if(!boundAddress.isEmpty()&&!boundAddress.equals(address))return;
        if(observationSequence==Long.MAX_VALUE){nativeEnded(null,BluetoothPairingEvent.EXPIRED);return;}
        synchronized(authority){
            activeObservationId=++observationSequence;observedAddress=address;
            prompt=null;pending=null;submitting=false;
        }
        host.changed();
        bridge.observePodBluetoothPairing(operation,radio,activeObservationId,address,label,variant,key,deadline);
    }
    private void nativeEnded(String address,int reason){
        if(!current())return;
        if(address!=null&&!address.equals(boundAddress)&&!address.equals(observedAddress))return;
        BluetoothMouseTransport transport=host.transport();long oldRadio=radio;
        if(address==null){
            cancel();
            if(transport!=null&&oldRadio>0&&transport.snapshot().epoch==oldRadio&&transport.snapshot().pairing)transport.stop();
            return;
        }
        activeObservationId=0;observedAddress="";custom=false;closeObserver();
        bridge.endPodBluetoothPairing(operation);
        clearPrompt(reason==BluetoothPairingEvent.BOND_FINISHED?"Waiting for Bluetooth's pairing result.":"Pod request ended. Check Android's pairing prompt.");
    }
    private void startRadio(boolean observed){
        main.removeCallbacks(readyTimeout);
        if(!preparing||!current()){cancel();return;}
        preparing=false;custom=observed&&observer!=null&&observer.active()&&helper!=null&&helper==bridge.getConnectionIdentity();
        trace("radio-route custom="+custom);
        if(!custom){closeObserver();bridge.endPodBluetoothPairing(operation);}
        BluetoothMouseTransport transport=host.transport();
        if(transport==null){cancel();return;}
        radio=transport.startPairing();
        // request() publishes this epoch synchronously, before its worker can advertise.
        if(transport.snapshot().epoch!=radio){cancel();return;}
        status=custom?CONFIRM_ON_POD:CONFIRM_ON_ANDROID;
        if(custom){traceRoute("bind",0,false);bridge.bindPodBluetoothPairingPeer(operation,radio,null,deadline);}
        host.changed();main.removeCallbacks(watch);main.postDelayed(watch,250L);
    }
    void state(BluetoothMouseTransport.Snapshot state){
        if(operation==0||preparing)return;
        if(state==null||state.epoch!=radio||!state.pairing
                ||state.state==BluetoothMouseTransport.State.OFF||state.state==BluetoothMouseTransport.State.ERROR
                ||state.state==BluetoothMouseTransport.State.UNAVAILABLE||state.state==BluetoothMouseTransport.State.NEEDS_PERMISSION){cancel();return;}
        traceRoute("state",0,state.host!=null);
        if(state.deadline>0)deadline=Math.min(deadline,state.deadline);
        if(customCurrent()&&state.host!=null){
            if(!boundAddress.isEmpty()&&!boundAddress.equals(state.host.address)){cancel();return;}
            boundAddress=state.host.address;
            if(!observedAddress.isEmpty()&&!observedAddress.equals(boundAddress)){
                activeObservationId=0;observedAddress="";clearPrompt("");
            }
            traceRoute("bind",0,true);
            bridge.bindPodBluetoothPairingPeer(operation,radio,boundAddress,deadline);
        }
    }
    /** Producer-thread safe. No UI, identity query, Bluetooth call or disk I/O here. */
    private void pairingDiagnostic(long epoch,int stage,int value){
        if(!BuildConfig.DIAGNOSTICS)return;
        try{
            BluetoothMouseTransport transport=host.transport();
            if(transport!=null)transport.pairingDiagnostic(epoch,stage,value);
        }catch(RuntimeException ignored){/* Diagnostics cannot change a pairing result. */}
    }
    private void event(BluetoothPairingEvent event,long expectedRadio){
        if(event!=null)pairingDiagnostic(expectedRadio,BluetoothPairingDiagnostics.COORDINATOR_EVENT_RECEIVED,
                BluetoothPairingDiagnostics.event(event.event,event.reason));
        traceRoute("event-entry",event==null?0:event.event,!boundAddress.isEmpty());
        if(event==null||event.operation!=operation||!current()||helper!=bridge.getConnectionIdentity()){traceRoute("event-rejected",0,false);return;}
        if((event.event==BluetoothPairingEvent.CHALLENGE||event.event==BluetoothPairingEvent.SUBMITTED)
                &&(event.observationId<=0||event.observationId!=activeObservationId))return;
        pairingDiagnostic(expectedRadio,BluetoothPairingDiagnostics.COORDINATOR_EVENT_ADMITTED,
                BluetoothPairingDiagnostics.event(event.event,event.reason));
        deadline=Math.min(deadline,event.deadlineElapsed);
        if(event.event==BluetoothPairingEvent.READY){trace("ready preparing="+preparing);if(preparing)startRadio(true);return;}
        if(event.event==BluetoothPairingEvent.UNAVAILABLE){
            trace("unavailable reason="+event.reason);
            if(preparing){startRadio(false);return;}
            clearPrompt("Pod confirmation unavailable. Use Android's pairing prompt.");custom=false;closeObserver();bridge.endPodBluetoothPairing(operation);return;
        }
        if(event.event==BluetoothPairingEvent.CLEARED){
            trace("cleared reason="+event.reason);
            if(event.reason!=BluetoothPairingEvent.PEER_MISMATCH){
                custom=false;activeObservationId=0;observedAddress="";closeObserver();
                bridge.endPodBluetoothPairing(operation);
            }
            if(event.reason==BluetoothPairingEvent.NOT_BONDING)bluetoothStuck=true;
            clearPrompt(event.reason==BluetoothPairingEvent.NOT_BONDING
                    ?"Bluetooth didn't start this pairing. Tap the Bluetooth button to restart it, then tap Pair new device again."
                    :event.reason==BluetoothPairingEvent.BOND_FINISHED?"Waiting for Bluetooth's pairing result.":"Pod request ended. Check Android's pairing prompt.");
            return;
        }
        if(!customCurrent()||radio<=0){traceRoute("event-custom-rejected",event.event,false);return;}
        if(event.event==BluetoothPairingEvent.SUBMITTED){
            Prompt p=prompt;
            boolean admitted=p!=null&&p.event.challenge==event.challenge&&submitting;
            pairingDiagnostic(expectedRadio,BluetoothPairingDiagnostics.SUBMISSION_EVENT_ADMITTED,admitted?1:0);
            if(!admitted)return;
            trace("submitted");
            status="Response sent. Waiting for pairing to complete.";host.changed();
            if(!acceptedDecision){BluetoothMouseTransport t=host.transport();cancel();if(t!=null)t.stop();}
            return;
        }
        if(!event.isChallenge()||event.deadlineElapsed<=SystemClock.elapsedRealtime()){traceRoute("challenge-rejected",event.event,false);return;}
        if(prompt!=null&&prompt.event.challenge==event.challenge){traceRoute("challenge-duplicate",event.event,false);return;}
        trace("challenge-seen");
        synchronized(authority){prompt=null;pending=event;submitting=false;}
        host.changed();
        long op=operation,epoch=radio;Object owner=helper;
        long until=Math.min(deadline,event.deadlineElapsed);
        BluetoothMouseTransport t=host.transport();if(t==null)return;
        t.checkPairingPeer(epoch,event.address,until,valid->{
            if(operation!=op||radio!=epoch||helper!=owner||pending!=event||event.observationId!=activeObservationId||!customCurrent()){traceRoute("admission-stale",0,false);return;}
            trace("peer-admission valid="+valid);
            pending=null;
            if(!valid||SystemClock.elapsedRealtime()>=until){
                custom=false;closeObserver();bridge.endPodBluetoothPairing(operation);
                clearPrompt("Pairing request could not be matched. Use Android's prompt.");return;
            }
            synchronized(authority){prompt=new Prompt(owner,page,epoch,until,event);submitting=false;}
            trace("prompt-ready");
            host.changed();
        });
    }
    boolean current(Prompt value){return value!=null&&prompt==value&&customCurrent()&&value.radio==radio
            &&value.observationId>0&&value.observationId==activeObservationId
            &&value.helper==helper&&SystemClock.elapsedRealtime()<value.deadline;}
    void decide(Prompt value,boolean accept){
        long expectedRadio=value==null?0:value.radio;
        pairingDiagnostic(expectedRadio,BluetoothPairingDiagnostics.DECISION,accept?1:0);
        synchronized(authority){
            boolean admitted=current(value)&&!submitting;
            pairingDiagnostic(expectedRadio,BluetoothPairingDiagnostics.DECISION_ADMISSION,admitted?1:0);
            if(!admitted)return;
            submitting=true;acceptedDecision=accept;
        }
        trace("decision-submitting");
        host.changed();BluetoothMouseTransport t=host.transport();
        if(t==null){clearPrompt("Pairing response unavailable.");return;}
        t.dispatchPairingDecision(value.radio,value.event.address,value.deadline,()->{
            synchronized(authority){
                boolean admitted=current(value)&&submitting;
                pairingDiagnostic(expectedRadio,BluetoothPairingDiagnostics.DECISION_RUNNABLE,admitted?1:0);
                if(admitted){
                    pairingDiagnostic(expectedRadio,BluetoothPairingDiagnostics.BRIDGE_RESPONSE,0);
                    bridge.respondPodBluetoothPairing(value.event.operation,value.event.challenge,accept);
                    pairingDiagnostic(expectedRadio,BluetoothPairingDiagnostics.BRIDGE_RESPONSE,3);
                }
            }
        },()->{if(prompt==value){custom=false;closeObserver();bridge.endPodBluetoothPairing(operation);clearPrompt("Pairing request ended before the response.");}});
    }
    private void clearPrompt(String message){
        pairingDiagnostic(radio,BluetoothPairingDiagnostics.PROMPT_CLEARED,0);
        synchronized(authority){prompt=null;pending=null;submitting=false;}
        trace("prompt-cleared");
        status=message;host.changed();
    }
    private void watch(){
        if(operation==0)return;
        if(!current()||(helper!=null&&helper!=bridge.getConnectionIdentity())){
            BluetoothMouseTransport t=host.transport();long oldRadio=radio;cancel();
            if(t!=null&&oldRadio>0&&t.snapshot().epoch==oldRadio&&t.snapshot().pairing)t.stop();return;
        }
        Prompt p=prompt;
        if(p!=null&&SystemClock.elapsedRealtime()>=p.deadline)clearPrompt("Pairing request expired.");
        long now=SystemClock.elapsedRealtime();if(now-paintedAt>=1000L){paintedAt=now;host.changed();}
        main.postDelayed(watch,250L);
    }
    void cancel(){
        long old;
        synchronized(authority){old=operation;operation=0;prompt=null;pending=null;submitting=false;custom=false;preparing=false;helper=null;}
        closeObserver();activeObservationId=0;observationSequence=0;observedAddress="";
        main.removeCallbacks(readyTimeout);main.removeCallbacks(watch);radio=0;boundAddress="";status="";
        if(old!=0)trace("cancel");
        if(old!=0)bridge.endPodBluetoothPairing(old);
        host.changed();
    }
}
