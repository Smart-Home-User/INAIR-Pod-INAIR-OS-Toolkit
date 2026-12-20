package app.inairos.toolkit;

import android.app.Instrumentation;
import android.os.Handler;
import android.os.SystemClock;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicLong;

/** Emulator-only null-context helper: no native output, raw input, settings or real assets. */
final class FeedbackRecoveryFixture {
    static void run(Instrumentation test) {
        Throwable[] failure={null};
        test.runOnMainSync(()->{
            PrivilegedUserService helper=new PrivilegedUserService();
            try {
                Handler main=(Handler)get(helper,"main");
                Runnable action=(Runnable)get(helper,"retryFeedbackAction");
                @SuppressWarnings("unchecked") FeedbackNoticeRetry<Object> pending=
                        (FeedbackNoticeRetry<Object>)get(helper,"pendingFeedback");
                AtomicLong session=(AtomicLong)get(helper,"feedbackSession");
                AtomicLong request=(AtomicLong)get(helper,"feedbackRequest");
                set(helper,"feedbackPopupDurationMs",2500L);
                Object mode=request("mode_trackpad",new byte[]{1},2500L,SystemClock.uptimeMillis(),null);
                Method retry=method("retryHelperFeedback"),refresh=method("refreshFeedbackTarget");
                Method hide=method("hideModeChipInternal",String.class);
                long now=SystemClock.uptimeMillis();
                pending.begin(mode,now,session.get(),request.get());retry.invoke(helper);
                check(main.hasCallbacks(action)&&pending.current(now,session.get(),request.get())==mode,
                        "Unknown target dropped newest pending notice");
                check("NO_CONTEXT".equals(get(helper,"pendingFeedbackFailure")),"Refusal lacks fixed stage");
                check(get(helper,"modeChipLayer")==null&&get(helper,"modeChipImage")==null,
                        "Unknown route decoded/drew an image");
                refresh.invoke(helper);
                check(main.hasCallbacks(action),"Verification event failed to retry with no visible surface");
                hide.invoke(helper,"synthetic release");
                check(!main.hasCallbacks(action)&&pending.current(now,session.get(),request.get())==null,
                        "Lift left a timer/payload");
                Object center=request("center_dpad",new byte[]{1},-1L,SystemClock.uptimeMillis(),null);
                pending.begin(center,now,session.get(),request.get());retry.invoke(helper);
                check(!main.hasCallbacks(action)&&pending.current(now,session.get(),request.get())==null,
                        "Obsolete center hint replayed");
                pending.begin(mode,now,session.get(),request.get());session.incrementAndGet();retry.invoke(helper);
                check(!main.hasCallbacks(action)&&pending.current(now,session.get(),request.get())==null,
                        "Service generation loss retained notice");
                pending.begin(mode,now-FeedbackNoticeRetry.WINDOW_MS,session.get(),request.get());retry.invoke(helper);
                check(!main.hasCallbacks(action),"Expired request started retry timer");
                pending.begin(mode,now,session.get(),request.get());set(helper,"feedbackPopupDurationMs",0L);retry.invoke(helper);
                check(!main.hasCallbacks(action)&&pending.current(now,session.get(),request.get())==null,
                        "Off setting retained notice");
                // A fallback can be waiting on INAIR's busy host beyond the rich
                // deadline. Expiring only the rich attempt must not cancel it.
                NativeGestureNoticeHost host=new NativeGestureNoticeHost(test.getTargetContext(),main);
                try {
                    set(helper,"compactGestureNotice",host);
                    set(helper,"feedbackPopupDurationMs",2500L);
                    int[] completed={0};long ownerSession=session.get(),ownerRequest=request.get();
                    set(host,"finished",(java.util.function.Consumer<Boolean>)attached->completed[0]++);
                    set(host,"permitted",(java.util.function.BooleanSupplier)()->session.get()==ownerSession&&request.get()==ownerRequest);
                    int generation=(Integer)get(host,"generation");
                    now=SystemClock.uptimeMillis();
                    pending.begin(mode,now-FeedbackNoticeRetry.WINDOW_MS,ownerSession,ownerRequest);
                    retry.invoke(helper);
                    check((Integer)get(host,"generation")==generation&&get(host,"finished")!=null&&completed[0]==0,
                            "Rich expiry cancelled the fallback's independent lease");
                    check(!main.hasCallbacks(action)&&pending.current(now,ownerSession,ownerRequest)==null,
                            "Rich expiry kept a payload/timer");
                    // The host's unchanged authority check still closes stale work
                    // before any metadata read or attachment, even after rich expiry.
                    session.incrementAndGet();
                    Method tick=NativeGestureNoticeHost.class.getDeclaredMethod("check");tick.setAccessible(true);tick.invoke(host);
                    check(host.lastClosure().reason()==NativeGestureNoticeHost.CloseReason.AUTHORITY_LOST
                                    &&completed[0]==1&&get(host,"view")==null,
                            "Expired recovery retained a stale-authority fallback");
                    set(host,"finished",(java.util.function.Consumer<Boolean>)attached->completed[0]++);
                    generation=(Integer)get(host,"generation");
                    hide.invoke(helper,"synthetic explicit release");
                    check((Integer)get(host,"generation")>generation&&get(host,"finished")==null,
                            "Explicit release failed to cancel the fallback");
                    for(boolean mismatchSession:new boolean[]{false,true}){
                        now=SystemClock.uptimeMillis();long s=session.get(),r=request.get();
                        set(host,"finished",(java.util.function.Consumer<Boolean>)attached->{});
                        set(helper,"compactRecoveryRequest",r);set(helper,"compactRecoverySession",s);
                        pending.begin(mode,now,s,r);generation=(Integer)get(host,"generation");
                        if(mismatchSession)session.incrementAndGet();else request.incrementAndGet();
                        retry.invoke(helper);
                        check((Integer)get(host,"generation")>generation&&get(host,"finished")==null
                                        &&!main.hasCallbacks(action),"Stale request/session must synchronously cancel fallback");
                    }
                } finally {host.destroy();set(helper,"compactGestureNotice",null);}
            } catch(Throwable caught){failure[0]=caught;}
            finally {
                try {method("hideModeChipInternal",String.class).invoke(helper,"fixture cleanup");}
                catch(Throwable caught){if(failure[0]==null)failure[0]=caught;}
            }
        });
        if(failure[0]!=null)throw new AssertionError("Synthetic notice recovery",failure[0]);
    }
    static Object request(String key,byte[] png,long duration,long createdAt,
                          IGestureEventCallback owner)throws Exception{
        Class<?> type=Class.forName("app.inairos.toolkit.PrivilegedUserService$HelperFeedbackRequest");
        try{
            var ctor=type.getDeclaredConstructor(String.class,byte[].class,long.class,long.class,
                    IGestureEventCallback.class,boolean.class);
            ctor.setAccessible(true);
            return ctor.newInstance(key,png,duration,createdAt,owner,false);
        }catch(NoSuchMethodException earlierBuild){
            var ctor=type.getDeclaredConstructor(String.class,byte[].class,long.class,long.class,IGestureEventCallback.class);
            ctor.setAccessible(true);
            return ctor.newInstance(key,png,duration,createdAt,owner);
        }
    }

    private static Method method(String name,Class<?>...args)throws Exception{
        Method result=PrivilegedUserService.class.getDeclaredMethod(name,args);result.setAccessible(true);return result;
    }
    private static Object get(Object target,String name)throws Exception{
        Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(target);
    }
    private static void set(Object target,String name,Object value)throws Exception{
        Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);field.set(target,value);
    }
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
}
