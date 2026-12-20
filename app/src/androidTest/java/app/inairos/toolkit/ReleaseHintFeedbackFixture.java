package app.inairos.toolkit;

import android.app.Instrumentation;
import android.os.Handler;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/** Called only by the isolated emulator suite. Synthetic contacts, no input streams or injection. */
final class ReleaseHintFeedbackFixture {
    static void run(Instrumentation test) {
        AtomicReference<Throwable> failure=new AtomicReference<>();
        test.runOnMainSync(()->{try{raw(test);expiry(test);snapshotRecovery(test);}catch(Throwable error){failure.set(error);}});
        if(failure.get()!=null)throw new AssertionError("Held-release feedback",failure.get());
        for(int cancellation=0;cancellation<4;cancellation++)offMain(test,cancellation);
    }

    private static void raw(Instrumentation test) throws Exception {
        check(android.os.Looper.myLooper()==android.os.Looper.getMainLooper(),"Raw feedback remains main-owned");
        List<String> hints=new ArrayList<>();
        RawPodInputController.Listener listener=(RawPodInputController.Listener)Proxy.newProxyInstance(
                RawPodInputController.Listener.class.getClassLoader(),new Class<?>[]{RawPodInputController.Listener.class},
                (proxy,method,args)->{
                    if(method.getName().equals("onReleaseHint"))hints.add(args[0]+":"+args[1]);
                    if(method.getReturnType()==boolean.class)return false;
                    return null;
                });
        CircularGestureView.Input input=(CircularGestureView.Input)Proxy.newProxyInstance(
                CircularGestureView.Input.class.getClassLoader(),new Class<?>[]{CircularGestureView.Input.class},
                (proxy,method,args)->{
                    // restoreMode clears this optional callback even with no active
                    // context press. The fixture has no input backend to release.
                    if(method.getName().equals("setDpadContextPress")&&args.length==1&&Boolean.FALSE.equals(args[0]))return null;
                    if(method.getName().equals("windowDistancePinch")
                            && Integer.valueOf(android.view.MotionEvent.ACTION_CANCEL).equals(args[0])
                            && Float.valueOf(0f).equals(args[1]) && Long.valueOf(0L).equals(args[2])) return false;
                    throw new AssertionError("Feedback injected input: "+method.getName());
                });
        RawPodInputController raw=new RawPodInputController(test.getTargetContext(),listener,input,
                (code,value)->{throw new AssertionError("Feedback forwarded a key");});
        set(raw,"running",true);
        boolean[] volume=(boolean[])get(raw,"physicalVolumeDown");
        for(boolean active:new boolean[]{false,true})for(boolean touchFirst:new boolean[]{false,true}){
            hints.clear();set(raw,"pendingActive",active);set(raw,"rawPointerCount",1);volume[0]=true;
            call(raw,"reportReleaseHint");
            check(hints.size()==1&&hints.get(0).endsWith(":3"),"Both held instruction");
            ShortcutReleaseHint.State state=(ShortcutReleaseHint.State)get(raw,"releaseHint");
            String key=ShortcutReleaseHint.key(state.action(),state.mask());
            check(raw.ownsReleaseHint(key),"Persistent prompt has matching physical ownership");
            check(!raw.ownsReleaseHint("release_UNKNOWN_3"),"Wrong action cannot own prompt");
            for(int frame=0;frame<100;frame++)call(raw,"reportReleaseHint");
            check(hints.size()==1,"Held frames do not expire or repeat feedback");
            check(raw.refreshReleaseHint()&&hints.size()==2,"Cancelled countdown restores same held instruction");
            if(touchFirst)set(raw,"rawPointerCount",0);else volume[0]=false;
            call(raw,"reportReleaseHint");
            check(hints.get(hints.size()-1).endsWith(touchFirst?":2":":1"),"Only remaining control requested");
            check(!raw.ownsReleaseHint(key),"Old mask loses ownership when either control releases");
            check(raw.ownsReleaseHint(ShortcutReleaseHint.key(state.action(),state.mask())),"Remaining held control retains its own instruction");
            set(raw,"rawPointerCount",0);volume[0]=false;call(raw,"reportReleaseHint");
            check(hints.get(hints.size()-1).equals(":0"),"Final physical release clears immediately");
            check(!raw.ownsReleaseHint(key),"Final release removes physical ownership");
            check(get(raw,"pendingActive").equals(active),"Feedback does not commit the delayed handoff");
            int count=hints.size();call(raw,"clearReleaseHint");
            check(hints.size()==count+1&&hints.get(count).equals(":0"),"Completion clears replaced persistent countdown too");
        }
        // Actual pending-mode key path: forward then back without lifting.
        set(raw,"pendingActive",true);set(raw,"rawPointerCount",1);
        ((CircularGestureView)get(raw,"gestureView")).restoreMode(CircularGestureView.Mode.TRACKPAD);
        Method hardware=RawPodInputController.class.getDeclaredMethod("handleHardwareKey",int.class,int.class);hardware.setAccessible(true);
        int beforeUnowned=hints.size();hardware.invoke(raw,115,1);hardware.invoke(raw,115,0);
        check(hints.size()==beforeUnowned,"Unowned hardware edges are correctly ignored");
        // Inert fixture state, as in PodServiceShortcutInstrumentation: no stream,
        // file descriptor, JNI grab or root/Shizuku backend is opened.
        set(raw,"keysExclusive",true);
        try {
            for(int code:new int[]{114,115,114,115}) {
                hardware.invoke(raw,code,1);hardware.invoke(raw,code,0);
                ShortcutReleaseHint.State state=(ShortcutReleaseHint.State)get(raw,"releaseHint");
                check(state.mask()==1&&raw.ownsReleaseHint(ShortcutReleaseHint.key(state.action(),1)),"Forward/back cycling keeps a live lift instruction: "+state.action()+":"+state.mask());
                check(state.action().equals(code==114?"SCROLL":"TRACKPAD"),"Cycle-back instruction tracks the current pending selection");
                check((boolean)get(raw,"pendingActive")&&(int)get(raw,"rawPointerCount")==1,"Cycling does not commit mode or invent a lift");
            }
        } finally { set(raw,"keysExclusive",false); }
        set(raw,"rawPointerCount",0);call(raw,"reportReleaseHint");
        check(hints.get(hints.size()-1).equals(":0"),"Final lift clears after repeated cycle-back");
        set(raw,"pendingActive",null);set(raw,"stopAfterRelease",true);set(raw,"rawPointerCount",1);
        call(raw,"reportReleaseHint");check(hints.get(hints.size()-1).equals("STOP:1"),"Stop instruction");
        set(raw,"stopAfterRelease",false);call(raw,"reportReleaseHint");
        check(hints.get(hints.size()-1).equals(":0"),"Cancelled action clears even with finger down");
        set(raw,"pendingActive",true);call(raw,"reportReleaseHint");
        set(raw,"systemMenuSuspended",true);int count=hints.size();
        check(!raw.refreshReleaseHint()&&hints.size()==count,"System menu cannot restore stale hint");
        set(raw,"systemMenuSuspended",false);set(raw,"running",false);
        check(!raw.refreshReleaseHint(),"Stopped controller cannot restore stale hint");
        check(!raw.ownsReleaseHint("release_DPAD_1"),"Stopped controller cannot own persistent prompt");
        try{
            Method cleanup=RawPodInputController.class.getDeclaredMethod("stopCleanup");cleanup.setAccessible(true);
            ((Runnable)cleanup.invoke(raw)).run();
        }catch(NoSuchMethodException older){call(raw,"runStopCleanupOnMain");}
        check(hints.get(hints.size()-1).equals(":0"),"Input teardown clears held feedback");
        check(get(raw,"touchStream")==null&&get(raw,"keyStream")==null,"No device stream opened");
    }

    static RawPodInputController heldController(Instrumentation test,CircularGestureView.Mode mode)throws Exception {
        RawPodInputController.Listener listener=(RawPodInputController.Listener)Proxy.newProxyInstance(
                RawPodInputController.Listener.class.getClassLoader(),new Class<?>[]{RawPodInputController.Listener.class},
                (proxy,method,args)->method.getReturnType()==boolean.class?Boolean.FALSE:null);
        CircularGestureView.Input input=new CircularGestureView.Input(){
            public boolean isReady(){return false;}public void sendKey(int key){throw new AssertionError("No input");}
            public void swipe(float a,float b,float c,float d,long time){throw new AssertionError("No swipe");}
            public void scroll(float amount){throw new AssertionError("No scroll");}
        };
        RawPodInputController raw=new RawPodInputController(test.getTargetContext(),listener,input,(a,b)->{throw new AssertionError("No keys");});
        ((CircularGestureView)get(raw,"gestureView")).restoreMode(mode);
        set(raw,"running",true);set(raw,"pendingActive",true);set(raw,"rawPointerCount",1);
        call(raw,"reportReleaseHint");return raw;
    }

    @SuppressWarnings("unchecked") private static void expiry(Instrumentation test) throws Exception {
        // Null-context construction avoids backend initialization. No view or
        // privileged operation; exercise the actual expiry/cancellation methods.
        PrivilegedUserService helper=new PrivilegedUserService(null);
        Handler handler=(Handler)get(helper,"main");Runnable oldTimer=(Runnable)get(helper,"hideModeChipAction");
        java.util.concurrent.atomic.AtomicLong requests=(java.util.concurrent.atomic.AtomicLong)get(helper,"feedbackRequest");
        FeedbackNoticeRetry<Object> pending=(FeedbackNoticeRetry<Object>)get(helper,"pendingFeedback");
        long now=android.os.SystemClock.uptimeMillis();Object next=new Object();
        try {
            set(helper,"modeChipFeedbackRequest",1L);requests.set(2L);
            pending.begin(next,now,0L,2L);handler.postDelayed(oldTimer,1600L);
            check(handler.hasCallbacks(oldTimer),"Previous brief timer staged");
            oldTimer.run();
            check(requests.get()==2L&&pending.current(now,0L,2L)==next,"Old expiry removes only old surface, not queued held request");
            check(!handler.hasCallbacks(oldTimer),"Old timer removed after expiration");
            set(helper,"modeChipFeedbackKey","release_DPAD_3");
            set(helper,"modeChipFeedbackRequest",1L);
            call(helper,"releaseUnownedHeldFeedback");
            check(requests.get()==2L&&pending.current(now,0L,2L)==next,"Old held watcher removes only its old drawing, not newer queued release");
            set(helper,"modeChipFeedbackRequest",2L);oldTimer.run();
            check(requests.get()==3L&&pending.current(now,0L,2L)==null,"Current expiry retains normal cancellation");
            Class<?> ownerType=Class.forName("app.inairos.toolkit.PrivilegedUserService$HelperFeedbackOwner");
            java.lang.reflect.Constructor<?> owner=ownerType.getDeclaredConstructor(long.class,String.class);owner.setAccessible(true);
            for(String key:new String[]{"mode_dpad","service_stopped","center_armed","external"}){
                requests.set(10L);set(helper,"helperFeedbackOwner",owner.newInstance(10L,key));
                pending.begin(next,now,0L,10L);call(helper,"hideShortcutFeedback");
                check(requests.get()==10L&&pending.current(now,0L,10L)==next,"Release clear preserves unrelated "+key);
            }
            for(String key:new String[]{"release_DPAD_1","hold_progress_2","start_progress_1"}){
                requests.set(20L);set(helper,"helperFeedbackOwner",owner.newInstance(20L,key));
                pending.begin(next,now,0L,20L);call(helper,"hideShortcutFeedback");
                check(requests.get()==21L&&pending.current(now,0L,20L)==null,"Release clears owned "+key);
            }
            requests.set(31L);set(helper,"helperFeedbackOwner",owner.newInstance(30L,"release_DPAD_1"));
            pending.begin(next,now,0L,31L);call(helper,"hideShortcutFeedback");
            check(requests.get()==31L&&pending.current(now,0L,31L)==next,"Stale clear cannot cancel newer public request");
        } finally {
            set(helper,"destroying",true);handler.removeCallbacks(oldTimer);
            ((java.util.concurrent.atomic.AtomicLong)get(helper,"feedbackSession")).incrementAndGet();
            call(helper,"hideModeChipInternal");
            for(String name:new String[]{"windowLayoutExecutor","assistantSuppressionExecutor","serviceRecoveryExecutor"})
                ((java.util.concurrent.ExecutorService)get(helper,name)).shutdownNow();
        }
    }
    private static Object get(Object object,String name)throws Exception{Field f=object.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(object);}

    @SuppressWarnings("unchecked") private static void snapshotRecovery(Instrumentation test)throws Exception {
        PrivilegedUserService helper=new PrivilegedUserService(null);
        try {
            set(helper,"context",test.getTargetContext());set(helper,"controllerEnabled",true);
            set(helper,"feedbackPopupDurationMs",1600L);
            RawPodInputController raw=heldController(test,CircularGestureView.Mode.MEDIA);
            set(helper,"rawInput",raw);
            var requests=(java.util.concurrent.atomic.AtomicLong)get(helper,"feedbackRequest");requests.set(8L);
            var session=(java.util.concurrent.atomic.AtomicLong)get(helper,"feedbackSession");
            Class<?> type=Class.forName("app.inairos.toolkit.PrivilegedUserService$HelperFeedbackOwner");
            var owner=type.getDeclaredConstructor(long.class,String.class);owner.setAccessible(true);
            set(helper,"helperFeedbackOwner",owner.newInstance(8L,"release_MEDIA_1"));
            set(helper,"modeChipFeedbackKey","release_MEDIA_1");set(helper,"modeChipFeedbackRequest",8L);
            set(helper,"feedbackDestinationStatus","SNAPSHOT_STALE");
            byte[] source={1,2,3};((java.util.Map<String,byte[]>)get(helper,"feedbackAssets")).put("release_MEDIA_1",source);
            IGestureEventCallback originalOwner=new IGestureEventCallback.Default();
            long originalAt=android.os.SystemClock.uptimeMillis()-4000L;
            Object original=FeedbackRecoveryFixture.request("release_MEDIA_1",source,-1L,originalAt,originalOwner);
            set(helper,"visibleHelperFeedback",original);
            Method stage=PrivilegedUserService.class.getDeclaredMethod("stageHeldFeedbackSnapshotRecovery");stage.setAccessible(true);
            check((boolean)stage.invoke(helper),"A live held prompt can stage bounded fresh-snapshot recovery");
            var pending=(FeedbackNoticeRetry<Object>)get(helper,"pendingFeedback");long now=android.os.SystemClock.uptimeMillis();
            Object recovered=pending.current(now,session.get(),8L);check(recovered!=null&&requests.get()==8L,"Recovery preserves exact owner/request");
            Method key=recovered.getClass().getDeclaredMethod("key"),png=recovered.getClass().getDeclaredMethod("png"),duration=recovered.getClass().getDeclaredMethod("duration");
            key.setAccessible(true);png.setAccessible(true);duration.setAccessible(true);
            check("release_MEDIA_1".equals(key.invoke(recovered))&&(long)duration.invoke(recovered)==-1L,"Recovery keeps latest held content, never a completed mode");
            check(png.invoke(recovered)!=source,"Recovery uses isolated existing artwork");
            Method ownerMethod=recovered.getClass().getDeclaredMethod("owner"),created=recovered.getClass().getDeclaredMethod("createdAt");ownerMethod.setAccessible(true);created.setAccessible(true);
            check(ownerMethod.invoke(recovered)==originalOwner&&(long)created.invoke(recovered)==originalAt,"Original callback and event age are not rebound by recovery");
            set(helper,"visibleHelperFeedback",original);
            check(!(boolean)stage.invoke(helper),"One request cannot reset its recovery budget again");
            check(pending.current(now+2600L,session.get(),8L)==null,"Snapshot-gap recovery is bounded, not idle retry");
            set(helper,"heldSnapshotRecoveryRequest",-1L);
            for(String reason:new String[]{"NO_LIVE_OUTPUT","OUTPUT_OR_PERMISSION_CHANGED","SNAPSHOT_UNKNOWN","CONFIGURATION_MISMATCH"}) {
                set(helper,"feedbackDestinationStatus",reason);check(!(boolean)stage.invoke(helper),"Actual/unknown output changes do not resurrect feedback");
            }
            set(helper,"feedbackDestinationStatus","SNAPSHOT_STALE");
            check((boolean)stage.invoke(helper),"Prepare a fresh fixture for release without request bump");
            set(raw,"rawPointerCount",0);call(helper,"retryHelperFeedback");
            check(pending.current(android.os.SystemClock.uptimeMillis(),session.get(),8L)==null&&requests.get()==8L,"Retry rechecks live ownership before any destination query or redraw");
            set(helper,"visibleHelperFeedback",original);set(helper,"heldSnapshotRecoveryRequest",-1L);
            check(!(boolean)stage.invoke(helper),"Final lift blocks recovery even before cleanup callback");
            set(raw,"rawPointerCount",1);requests.set(9L);
            check(!(boolean)stage.invoke(helper),"Older drawing cannot recover over a newer selection");
            requests.set(8L);set(helper,"feedbackPopupDurationMs",0L);
            check(!(boolean)stage.invoke(helper),"Popups Off blocks held recovery");
            set(raw,"running",false);
        } finally { cleanupFixture(helper); }
    }

    /** Two queued shows must coalesce to the newest, while later cancellation wins. */
    @SuppressWarnings("unchecked") private static void offMain(Instrumentation test,int cancellation) {
        AtomicReference<Throwable> failure=new AtomicReference<>();
        java.util.concurrent.CountDownLatch completed=new java.util.concurrent.CountDownLatch(1);
        test.runOnMainSync(()->{
            PrivilegedUserService helper=new PrivilegedUserService(null);
            try {
                set(helper,"context",test.getTargetContext()); // Never initialize a backend.
                var assets=(java.util.Map<String,byte[]>)get(helper,"feedbackAssets");
                assets.put("mode_dpad",new byte[]{1});assets.put("mode_media",new byte[]{2});
                Method show=PrivilegedUserService.class.getDeclaredMethod("showHelperFeedback",String.class,String.class,long.class);
                show.setAccessible(true);
                Thread worker=new Thread(()->{try{
                    show.invoke(helper,"mode_dpad","First",1600L);
                    show.invoke(helper,"mode_media","Newest",1600L);
                }catch(Throwable error){failure.set(error);}},"held-feedback-fixture");
                worker.start();worker.join(2000L);check(!worker.isAlive(),"Feedback dispatch must not block its caller");
                if(cancellation==1)call(helper,"hideModeChipInternal");
                if(cancellation==2)((java.util.concurrent.atomic.AtomicLong)get(helper,"feedbackSession")).incrementAndGet();
                if(cancellation==3)check(!helper.showModeChip(new byte[]{1},1600L),"Newer external request fixture has no valid artwork");
                Handler main=(Handler)get(helper,"main");
                main.post(()->{
                    try {
                        if(failure.get()!=null)throw failure.get();
                        Object owner=get(helper,"helperFeedbackOwner");
                        var requests=(java.util.concurrent.atomic.AtomicLong)get(helper,"feedbackRequest");
                        if(cancellation==0) {
                            Method key=owner.getClass().getDeclaredMethod("key");key.setAccessible(true);
                            check("mode_media".equals(key.invoke(owner))&&requests.get()==1L,"Newest of two off-main notices wins, not first");
                        } else check(owner==null,"Hide, generation and external replacements reject older queued feedback");
                    }catch(Throwable error){failure.set(error);}
                    finally {
                        // This inspection is queued before the accepted show renders.
                        // Invalidate first so no native/physical renderer can run.
                        try{cleanupFixture(helper);}catch(Throwable error){failure.compareAndSet(null,error);}
                        completed.countDown();
                    }
                });
            } catch(Throwable error) {
                failure.set(error);
                try{cleanupFixture(helper);}catch(Throwable cleanup){error.addSuppressed(cleanup);}
                completed.countDown();
            }
        });
        try{check(completed.await(5,java.util.concurrent.TimeUnit.SECONDS),"Queued feedback inspection completed");}
        catch(InterruptedException error){Thread.currentThread().interrupt();throw new AssertionError(error);}
        if(failure.get()!=null)throw new AssertionError("Off-main feedback case "+cancellation,failure.get());
    }
    private static void cleanupFixture(PrivilegedUserService helper)throws Exception {
        set(helper,"destroying",true);
        ((java.util.concurrent.atomic.AtomicLong)get(helper,"feedbackSession")).incrementAndGet();
        call(helper,"hideModeChipInternal");
        for(String name:new String[]{"windowLayoutExecutor","assistantSuppressionExecutor","serviceRecoveryExecutor"})
            ((java.util.concurrent.ExecutorService)get(helper,name)).shutdownNow();
    }
    private static void set(Object object,String name,Object value)throws Exception{Field f=object.getClass().getDeclaredField(name);f.setAccessible(true);f.set(object,value);}
    private static void call(Object object,String name)throws Exception{Method m=object.getClass().getDeclaredMethod(name);m.setAccessible(true);m.invoke(object);}
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
}
