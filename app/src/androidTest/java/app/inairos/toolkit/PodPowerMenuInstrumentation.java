package app.inairos.toolkit;

import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Fake menu snapshots and unopened input descriptors only. Refuses real hardware. */
public final class PodPowerMenuInstrumentation extends Instrumentation {
    private int checks;
    private PodPowerMenuMonitor monitor;
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    @Override public void onStart() {
        Bundle out = new Bundle();
        try {
            String qemu = (String)Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class).invoke(null, "ro.kernel.qemu");
            check("1".equals(qemu) && (Build.MODEL.contains("sdk") || Build.FINGERPRINT.contains("generic")),
                    "Isolated emulator only");
            check(!rikka.shizuku.Shizuku.pingBinder(), "No real privileged backend");
            String shutdown = (String)org.lsposed.hiddenapibypass.HiddenApiBypass.invoke(
                    Class.forName("android.os.SystemProperties"), null, "get", "sys.shutdown.requested", "");
            check(PodPowerMenuResumeGate.allowed(true, shutdown), "Read-only shutdown gate usable on idle emulator");
            inputSuspension();
            frameRefreshPause();
            accessFramePause();
            lifecycle();
            deferredMenuAwake();
            out.putString("result", "PASS: " + checks + " Power-menu lifecycle/input/frame assertions; no evdev, injection, native menu or backend operations");
            finish(-1, out);
        } catch (Throwable failure) {
            out.putString("result", "FAIL: " + failure);
            finish(0, out);
        } finally { main(() -> { if (monitor != null) monitor.close(); }); }
    }

    /** Real frame callbacks/cache paths, but no surface creation, raw readers or privileged backend. */
    private void frameRefreshPause() throws Exception {
        PrivilegedUserService helper = new PrivilegedUserService();
        PodWidgetDeckWindowView[] deck = new PodWidgetDeckWindowView[1];
        Bitmap sheet = Bitmap.createBitmap(416, 416 * WidgetPages.COUNT, Bitmap.Config.ARGB_8888);
        PodWidgetDeckWindowView.Host host = (PodWidgetDeckWindowView.Host)Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{PodWidgetDeckWindowView.Host.class},
                (p,m,a) -> m.getReturnType() == boolean.class ? Boolean.FALSE : null);
        RawPodInputController raw = new RawPodInputController(getTargetContext(), null, null, (k,v) -> {});
        // The null-context constructor does not start native workers. Supply only the
        // test app identity for the unchanged public callback authorization checks.
        main(() -> {
            try {
                set(helper, "context", getTargetContext());
                set(helper, "rawInput", raw);
                deck[0] = new PodWidgetDeckWindowView(getTargetContext(), host);
                deck[0].setShakeClearEnabled(false);
                deck[0].setEnabledPages(new int[]{0, WidgetPages.DEBUGGING});
                deck[0].setSheet(sheet);
                deck[0].layout(0, 0, 416, 416);
                set(helper, "podWidgetDeck", deck[0]);
                set(helper, "podWidgetDeckSheet", sheet);
            } catch (Exception failure) { throw new RuntimeException(failure); }
        });
        try {
            for (boolean helperPause : new boolean[]{true, false}) {
                main(() -> {
                    try {
                        set(helper, "podPowerMenuActive", helperPause);
                        set(raw, "systemMenuSuspended", !helperPause);
                        deck[0].showPage(WidgetPages.DEBUGGING);
                    } catch (Exception failure) { throw new RuntimeException(failure); }
                });
                int[] first = {0, 1, 1, 0, 0, 0, 1, 1};
                check(helper.updatePodDebuggingWidget(first, png(Color.RED)), "Paused Debugging frame accepted");
                waitForIdleSync();
                Bitmap old = ((Bitmap[])field(helper,"podWidgetDeckPageOverrides"))[WidgetPages.DEBUGGING];
                check(old != null && old.getPixel(0,0) == Color.RED, "Paused Debugging pixels cached");
                int[] latest = {PodDebuggingWidget.CLIENTS, 1, 0, 0, 2, 0, 2, 1};
                check(helper.updatePodDebuggingWidget(latest, png(Color.BLUE)), "Latest Debugging refresh accepted");
                waitForIdleSync();
                Bitmap current = ((Bitmap[])field(helper,"podWidgetDeckPageOverrides"))[WidgetPages.DEBUGGING];
                check(old.isRecycled(), "Superseded paused Debugging frame recycled");
                check(current.getPixel(0,0) == Color.BLUE, "Only latest Debugging pixels retained");
                check(java.util.Arrays.equals(latest,(int[])field(deck[0],"debuggingShape")), "Latest Debugging targets retained");
                check(field(helper,"podWidgetDeckLayer") == null, "Neither pause latch permits Debugging surface creation");
                check(!(Boolean)invoke(helper,"updatePodWidgetDeckLayer"), "Ordinary redraw also refuses paused surface");
                main(() -> {
                    try {
                        set(helper,"podPowerMenuActive",false);set(raw,"systemMenuSuspended",false);
                        check(deck[0].borrowPhysicalFrame(current) == current, "Restore renderer borrows latest Debugging frame");
                        deck[0].showPage(0);
                        set(helper,"podPowerMenuActive",helperPause);set(raw,"systemMenuSuspended",!helperPause);
                    } catch (Exception failure) { throw new RuntimeException(failure); }
                });
                int[] wifiFirst = {1, 0, 0, 0, 0, 0, 1};
                check(helper.updatePodWifiBrowser(wifiFirst,png(Color.GREEN)), "Paused Wi-Fi frame accepted");
                waitForIdleSync();
                Bitmap wifiOld=(Bitmap)field(deck[0],"pageImage");
                int[] wifiLatest = {1, 1, 0, 0, 0, 0, 2};
                check(helper.updatePodWifiBrowser(wifiLatest,png(Color.CYAN)), "Latest Wi-Fi refresh accepted");
                waitForIdleSync();
                Bitmap wifiCurrent=(Bitmap)field(deck[0],"pageImage");
                check(wifiOld.isRecycled(), "Superseded paused Wi-Fi frame recycled");
                check(java.util.Arrays.equals(wifiLatest,(int[])field(deck[0],"wifiShape")), "Latest Wi-Fi targets retained");
                check(field(helper,"podWidgetDeckLayer") == null, "Neither pause latch permits Wi-Fi surface creation");
                main(() -> {
                    try {
                        set(helper,"podPowerMenuActive",false);set(raw,"systemMenuSuspended",false);
                        check(deck[0].borrowPhysicalFrame(null) == wifiCurrent && wifiCurrent.getPixel(0,0) == Color.CYAN,
                                "Restore renderer borrows latest Wi-Fi frame");
                    } catch (Exception failure) { throw new RuntimeException(failure); }
                });
            }
            // Dispatch before the pause, execute after it: the guard belongs at
            // presentation time, not merely at the Binder entry point.
            byte[] queued = png(Color.YELLOW);
            main(() -> {
                try {
                    deck[0].showPage(WidgetPages.DEBUGGING);
                    check(helper.updatePodDebuggingWidget(new int[]{0,1,1,0,0,0,3,1},queued), "Queued Debugging callback accepted");
                    set(helper,"podPowerMenuActive",true);
                } catch (Exception failure) { throw new RuntimeException(failure); }
            });
            waitForIdleSync();
            check(field(helper,"podWidgetDeckLayer") == null, "Queued Debugging callback cannot bypass new pause");
            Bitmap newest=((Bitmap[])field(helper,"podWidgetDeckPageOverrides"))[WidgetPages.DEBUGGING];
            check(newest.getPixel(0,0) == Color.YELLOW, "Queued latest Debugging frame still cached");
            main(() -> {
                try {
                    set(helper,"podPowerMenuActive",false);deck[0].showPage(0);
                    check(helper.updatePodWifiBrowser(new int[]{1,0,0,0,0,0,3},queued), "Queued Wi-Fi callback accepted");
                    set(helper,"podPowerMenuActive",true);
                } catch (Exception failure) { throw new RuntimeException(failure); }
            });
            waitForIdleSync();
            check(field(helper,"podWidgetDeckLayer") == null, "Queued Wi-Fi callback cannot bypass new pause");
            check(((Bitmap)field(deck[0],"pageImage")).getPixel(0,0) == Color.YELLOW, "Queued latest Wi-Fi frame still cached");
            main(() -> {
                try {
                    set(helper,"podWidgetDeck",null);
                    check(helper.updatePodDebuggingWidget(new int[]{0,1,1,0,0,0,4,1},queued), "Late Debugging frame queued after close");
                    check(helper.updatePodWifiBrowser(new int[]{1,0,0,0,0,0,4},queued), "Late Wi-Fi frame queued after close");
                } catch (Exception failure) { throw new RuntimeException(failure); }
            });
            waitForIdleSync();
            check(field(helper,"podWidgetDeckLayer") == null, "Late callbacks cannot recreate closed deck");
            check(((Bitmap[])field(helper,"podWidgetDeckPageOverrides"))[WidgetPages.DEBUGGING] == newest,
                    "Late closed-deck frame not committed");
        } finally {
            main(() -> {
                ((Handler)fieldUnchecked(helper,"main")).removeCallbacksAndMessages(null);
                if (deck[0] != null) deck[0].release();
                for (Bitmap image : (Bitmap[])fieldUnchecked(helper,"podWidgetDeckPageOverrides"))
                    if (image != null && !image.isRecycled()) image.recycle();
                if (!sheet.isRecycled()) sheet.recycle();
            });
        }
    }

    private void accessFramePause()throws Exception{
        PrivilegedUserService helper=new PrivilegedUserService();
        PodWidgetDeckWindowView[] deck={null};Bitmap sheet=Bitmap.createBitmap(416,416*WidgetPages.COUNT,Bitmap.Config.ARGB_8888);
        PodWidgetDeckWindowView.Host host=(PodWidgetDeckWindowView.Host)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{PodWidgetDeckWindowView.Host.class},(p,m,a)->m.getReturnType()==boolean.class?Boolean.FALSE:null);
        IGestureEventCallback callback=(IGestureEventCallback)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{IGestureEventCallback.class},(p,m,a)->m.getReturnType()==int.class?0:null);
        RawPodInputController raw=new RawPodInputController(getTargetContext(),null,null,(k,v)->{});
        try{
            main(()->{try{
                set(helper,"context",getTargetContext());set(helper,"rawInput",raw);set(helper,"gestureCallback",callback);
                deck[0]=new PodWidgetDeckWindowView(getTargetContext(),host);deck[0].setEnabledPages(new int[]{0,10});deck[0].setSheet(sheet);deck[0].showPage(10);
                set(helper,"podWidgetDeck",deck[0]);set(helper,"podWidgetDeckSheet",sheet);set(helper,"podAccessSession",77L);
            }catch(Exception e){throw new RuntimeException(e);}});
            int[] targets={1,0,1,402,76,244,340,288};long revision=1;
            for(boolean pause:new boolean[]{true,false}){
                main(()->{try{set(helper,"podPowerMenuActive",pause);set(raw,"systemMenuSuspended",!pause);}catch(Exception e){throw new RuntimeException(e);}});
                check(helper.updatePodAccessPanel(77,revision++,targets,png(Color.RED)),"Paused controls frame accepted");waitForIdleSync();
                Bitmap old=((Bitmap[])field(helper,"podWidgetDeckPageOverrides"))[10];check(old!=null&&old.getPixel(0,0)==Color.RED,"Controls frame cached without presentation");
                check(helper.updatePodAccessPanel(77,revision++,targets,png(Color.BLUE)),"Latest controls frame accepted");waitForIdleSync();
                Bitmap latest=((Bitmap[])field(helper,"podWidgetDeckPageOverrides"))[10];check(old.isRecycled()&&latest.getPixel(0,0)==Color.BLUE,"One owned latest controls bitmap, superseded bitmap released");
                check(field(helper,"podWidgetDeckLayer")==null,"Neither Power pause latch permits controls layer creation");
                check(helper.updatePodAccessPanel(77,revision++,null,null),"Closing controls clears same-session frame");waitForIdleSync();
                check(((Bitmap[])field(helper,"podWidgetDeckPageOverrides"))[10]==null&&field(deck[0],"accessTargets")==null,"Closed controls leave no stale pixels or targets");
            }
            long queuedRevision=revision;
            main(()->{try{
                check(helper.updatePodAccessPanel(77,queuedRevision,targets,png(Color.GREEN)),"Queue old page-session frame");
                set(helper,"podAccessSession",78L);
            }catch(Exception e){throw new RuntimeException(e);}});waitForIdleSync();
            check(((Bitmap[])field(helper,"podWidgetDeckPageOverrides"))[10]==null,"Queued frame from previous page session rejected");
            int[] invalid=targets.clone();invalid[3]=999;
            check(!helper.updatePodAccessPanel(78,revision+1,invalid,png(Color.RED)),"Reject arbitrary action target");
            check(!helper.updatePodAccessPanel(78,revision+1,targets,new byte[PodAccessFrame.MAX_BYTES+1]),"Reject oversized panel bytes");
        }finally{
            main(()->{((Handler)fieldUnchecked(helper,"main")).removeCallbacksAndMessages(null);if(deck[0]!=null)deck[0].release();
                for(Bitmap image:(Bitmap[])fieldUnchecked(helper,"podWidgetDeckPageOverrides"))if(image!=null&&!image.isRecycled())image.recycle();if(!sheet.isRecycled())sheet.recycle();});
        }
    }
    private static byte[] png(int color) {
        Bitmap image=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);image.eraseColor(color);
        java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();
        image.compress(Bitmap.CompressFormat.PNG,100,bytes);image.recycle();return bytes.toByteArray();
    }
    private static Object field(Object target,String name)throws Exception{
        Field value=target.getClass().getDeclaredField(name);value.setAccessible(true);return value.get(target);
    }
    private static Object fieldUnchecked(Object target,String name){
        try{return field(target,name);}catch(Exception failure){throw new RuntimeException(failure);}
    }
    private static Object invoke(Object target,String name)throws Exception{
        Method value=target.getClass().getDeclaredMethod(name);value.setAccessible(true);return value.invoke(target);
    }

    private void inputSuspension() throws Exception {
        AtomicInteger modes = new AtomicInteger(), nativeChanges = new AtomicInteger(), pages = new AtomicInteger();
        ArrayList<String> forwarded = new ArrayList<>();
        RawPodInputController.Listener listener = (RawPodInputController.Listener)Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{RawPodInputController.Listener.class}, (p,m,a) -> {
                    if (m.getName().equals("onModeChanged")) modes.incrementAndGet();
                    if (m.getName().equals("onNativeTrackpad")) nativeChanges.incrementAndGet();
                    if (m.getName().equals("onPodWidgetDeckPage")) pages.incrementAndGet();
                    return m.getReturnType() == boolean.class ? Boolean.TRUE : null;
                });
        CircularGestureView.Input input = (CircularGestureView.Input)Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{CircularGestureView.Input.class}, (p,m,a) ->
                        m.getReturnType() == boolean.class ? Boolean.TRUE : null);
        main(() -> {
            RawPodInputController raw = new RawPodInputController(getTargetContext(), listener, input,
                    (key, value) -> forwarded.add(key+":"+value));
            try {
                set(raw,"running",true); set(raw,"active",true); set(raw,"podWidgetDeckActive",true);
                check(raw.suspendForSystemMenu(),"Suspend without opening any descriptor");
                check(raw.isSystemMenuSuspended(),"Input pause set");
                check(!raw.ownsPodWidgetTouch(),"Paused deck cannot claim touch");
                check(raw.readinessFor(RawPodInputController.STATE_ACTIVE)==RawInputReadiness.WAITING,"Health cannot rearm");
                check(!raw.setState(RawPodInputController.STATE_ACTIVE),"Activation rejected during menu");
                check(!raw.setState(RawPodInputController.STATE_NATIVE),"Native transition cannot reset pause");
                check(!raw.prepareNativeMonitor()&&!raw.rearmNativeMonitor(),"Recovery cannot bypass pause");
                check(!raw.setMode("DPAD"),"Mode changes rejected while paused");
                check(!raw.setPodWidgetDeckActive(true),"A new deck cannot grab menu touch");
                check(!raw.setDisplayMenuActive(true)&&!raw.setDisplayMenuPointerMode(true),"Modal cannot steal menu input");
                set(raw,"keysExclusive",true);
                Method key=RawPodInputController.class.getDeclaredMethod("handleHardwareKey",int.class,int.class);
                key.setAccessible(true);
                for(int code:new int[]{116,115,114,102,582})for(int value:new int[]{1,2,0})key.invoke(raw,code,value);
                check(forwarded.size()==11,"Power/Volume edges retained; each Home/Voice press forwarded once");
                for(int i=0;i<3;i++)check(forwarded.get(i).equals("116:"+new int[]{1,2,0}[i]),"Power sequence preserved");
                check(pages.get()==0&&modes.get()==0&&nativeChanges.get()==0,"No pages/modes/native tracking callbacks");
                set(raw,"observedSystemKeys",1);
                check(!raw.resumeAfterSystemMenu(),"Held Power blocks recapture");
                set(raw,"observedSystemKeys",0);set(raw,"rawPointerCount",1);
                check(!raw.resumeAfterSystemMenu(),"Held touch blocks recapture");
                set(raw,"rawPointerCount",0);
                check(!raw.resumeAfterSystemMenu()&&raw.isSystemMenuSuspended(),"Failed grab remains paused");
                check(raw.setPodWidgetDeckActive(false),"Closing deck is allowed");
                set(raw,"active",false);set(raw,"keysExclusive",false);
                check(raw.resumeAfterSystemMenu()&&!raw.isSystemMenuSuspended(),"Native no-grab resume");
                Field traceField=RawPodInputController.class.getDeclaredField("powerMenuInputTrace");traceField.setAccessible(true);
                PodPowerMenuInputTrace trace=(PodPowerMenuInputTrace)traceField.get(raw);
                check(trace.begin(SystemClock.uptimeMillis(),0,0).contains("lastPower=NONE"),"Successful resume resets trace");trace.reset();
                check(modes.get()==0&&nativeChanges.get()==0,"Resume does not synthesize a gesture transition");
                check(raw.suspendForSystemMenu(),"Suspend again before intentional Stop");
                set(raw,"observedSystemKeys",31);
                trace.notePower(0,SystemClock.uptimeMillis());
                raw.stop();
                check(trace.begin(SystemClock.uptimeMillis(),0,0).contains("lastPower=NONE"),"Reader Stop resets Power prelude");trace.reset();
                check(!raw.isSystemMenuSuspended(),"Stop clears an active pause");
                check(raw.readinessFor(RawPodInputController.STATE_NATIVE)==RawInputReadiness.RETRY,"Stopped readers recover normally, not WAITING");
                set(raw,"running",true);
                check(raw.readinessFor(RawPodInputController.STATE_NATIVE)==RawInputReadiness.READY,"Fresh native reader fixture is not stranded");
                raw.stop();
            } catch (Exception error) { throw new RuntimeException(error); }
        });
    }

    private void lifecycle() throws Exception {
        Fake host = new Fake(); AtomicInteger snapshot = new AtomicInteger(1), reads = new AtomicInteger();
        Fake first = host;
        create(host, () -> { reads.incrementAndGet(); return snapshot.get(); });
        main(() -> monitor.physicalPowerEdge());
        await(() -> first.pauses.get()==1,"Verified shown menu pauses once");
        await(() -> first.presences.get()>0,"Only verified presence refreshes the menu awake receipt");
        snapshot.set(0);
        SystemClock.sleep(800L);
        check(host.resumes.get()==0,"One absence is not enough");
        await(() -> reads.get()>=2,"First absence read finished");
        main(() -> monitor.physicalPowerEdge());
        SystemClock.sleep(250L);
        check(host.resumes.get()==0,"New Power edge resets absence evidence");
        await(() -> first.resumes.get()==1,"Two absences restore");
        check(host.page==7,"Same selected page retained");
        int doneReads=reads.get();SystemClock.sleep(850L);
        check(reads.get()==doneReads,"No idle polling after dismissal");

        for(String reason:new String[]{"sleep","external","owner","disabled","manual"}) {
            close();host=new Fake();snapshot.set(1);Fake current=host;
            create(current,snapshot::get);main(() -> monitor.physicalPowerEdge());
            await(() -> current.pauses.get()==1,reason+" paused");
            main(() -> {current.restoreAllowed=false;monitor.reconcile();});
            snapshot.set(0);
            await(() -> current.resumes.get()==1,reason+" releases pause after actual dismissal");
            check(current.restored.get()==0,reason+" never restores stale widget");
        }
        close();host=new Fake();Fake uncertain=host;snapshot.set(1);
        create(host,snapshot::get);main(() -> monitor.physicalPowerEdge());
        await(() -> uncertain.pauses.get()==1,"Uncertain scenario starts verified");
        snapshot.set(-1);await(() -> uncertain.unavailable.get()==1,"Park revokes temporary keep-awake exception");
        check(uncertain.resumes.get()==0,"Read errors never imply dismissal");
        snapshot.set(0);main(() -> monitor.physicalRelease());
        await(() -> uncertain.resumes.get()==1,"Real release retries a parked observation");

        close();host=new Fake();Fake held=host;snapshot.set(1);
        create(host,snapshot::get);main(() -> monitor.physicalPowerEdge());
        await(() -> held.pauses.get()==1,"Held-contact scenario starts");
        held.released=false;snapshot.set(0);SystemClock.sleep(1800L);
        check(held.restored.get()==0,"Absence cannot steal held contact");
        held.released=true;
        await(() -> held.restored.get()==1,"Actual release permits restore");

        close();host=new Fake();Fake stale=host;CountDownLatch started=new CountDownLatch(1),release=new CountDownLatch(1);
        create(host,() -> {started.countDown();try{release.await(2,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}return 1;});
        main(() -> monitor.physicalPowerEdge());check(started.await(2,TimeUnit.SECONDS),"Worker started");
        main(() -> {stale.running=false;monitor.cancel();});release.countDown();SystemClock.sleep(150L);
        check(stale.pauses.get()==0&&stale.restored.get()==0,"Cancelled in-flight snapshot cannot act");
        close();
    }
    private static final class Fake implements PodPowerMenuMonitor.Host {
        volatile boolean running=true,restoreAllowed=true,released=true;
        int page=7; boolean receipt;
        AtomicInteger pauses=new AtomicInteger(),resumes=new AtomicInteger(),restored=new AtomicInteger();
        AtomicInteger presences=new AtomicInteger(),unavailable=new AtomicInteger();
        public boolean running(){return running;}
        public boolean hasWidgets(){return restoreAllowed;}
        public void reconcileRestore(){if(!restoreAllowed)receipt=false;}
        public boolean suspend(){receipt=true;pauses.incrementAndGet();return true;}
        public boolean resume(){if(!released)return false;resumes.incrementAndGet();if(receipt&&restoreAllowed)restored.incrementAndGet();return true;}
        public void verifiedPresence(){presences.incrementAndGet();}
        public void observationUnavailable(){unavailable.incrementAndGet();}
    }
    private void deferredMenuAwake() throws Exception {
        AtomicInteger snapshot=new AtomicInteger(1);
        AtomicInteger presentReads=new AtomicInteger(),absentReads=new AtomicInteger();
        java.util.concurrent.atomic.AtomicLong clock=new java.util.concurrent.atomic.AtomicLong(100);
        PodDebuggingAwakeInstrumentation.FakePower power=new PodDebuggingAwakeInstrumentation.FakePower();
        PodPowerMenuAwakePolicy policy=new PodPowerMenuAwakePolicy();
        PodDebuggingAwakeLease[] lease=new PodDebuggingAwakeLease[1];
        main(() -> {
            Handler handler=new Handler(Looper.getMainLooper());
            lease[0]=new PodDebuggingAwakeLease(handler,clock::get,power,10);
            lease[0].update(true);
            monitor=new PodPowerMenuMonitor(handler,new PodPowerMenuMonitor.Host(){
                public boolean running(){return true;}
                public boolean hasWidgets(){return true;}
                public void reconcileRestore(){}
                public boolean suspend(){return true;}
                public boolean resume(){return false;} // Real contact/key release has not arrived.
                public void verifiedPresence(){policy.confirmed(clock.get());presentReads.incrementAndGet();}
                public void absentSnapshot(){lease[0].update(policy.hold(true,true,true,true,clock.get()));absentReads.incrementAndGet();}
                public void observationUnavailable(){policy.invalidate();lease[0].update(false);}
            },snapshot::get);
            monitor.physicalPowerEdge();
        });
        try{
            await(() -> presentReads.get()>0,"Actual presence receipt delivered");
            main(() -> check(lease[0].active(),"Initial confirmed menu lease held"));
            snapshot.set(0);await(() -> absentReads.get()>0,"Actual absence callback delivered");
            main(() -> clock.addAndGet(31000L));
            await(() -> power.releases==1,"Absent/deferred resume expires lease independently of health polling");
            main(() -> {
                try{
                    Field renew=PodDebuggingAwakeLease.class.getDeclaredField("renew");renew.setAccessible(true);
                    ((Runnable)renew.get(lease[0])).run();
                    check(!lease[0].active()&&power.acquires==1,"Thirty-second renew cannot retain expired paused lease");
                }catch(Exception failure){throw new RuntimeException(failure);}
            });
        }finally{close();main(() -> lease[0].close());}
    }
    private void create(Fake host,java.util.function.IntSupplier query) {
        main(() -> monitor=new PodPowerMenuMonitor(new Handler(Looper.getMainLooper()),host,query));
    }
    private void close(){main(() -> {if(monitor!=null)monitor.close();monitor=null;});}
    private void await(java.util.function.BooleanSupplier condition,String label) {
        long until=SystemClock.uptimeMillis()+4500L;
        while(!condition.getAsBoolean()&&SystemClock.uptimeMillis()<until)SystemClock.sleep(25L);
        check(condition.getAsBoolean(),label);
    }
    private void main(Runnable action){runOnMainSync(action);}
    private void check(boolean value,String label){checks++;if(!value)throw new AssertionError(label);}
    private static void set(Object target,String name,Object value)throws Exception{
        Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);field.set(target,value);
    }
}
