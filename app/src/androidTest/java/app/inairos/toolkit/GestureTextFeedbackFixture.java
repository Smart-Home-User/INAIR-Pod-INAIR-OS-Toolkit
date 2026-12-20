package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.lang.reflect.*;
import java.util.concurrent.atomic.*;

/** Emulator only, fake Toast sink and synthetic Root source; no real grant or window. */
final class GestureTextFeedbackFixture {
    static void run(Instrumentation test) throws Exception {
        AtomicReference<Throwable> failure=new AtomicReference<>();
        test.runOnMainSync(()->{try{adapter(test);helper();}catch(Throwable error){failure.set(error);}});
        if(failure.get()!=null)throw new AssertionError("Mode text fallback",failure.get());
        bridge(test);
    }
    private static void adapter(Instrumentation test) {
        Handler main=new Handler(Looper.getMainLooper());AtomicLong now=new AtomicLong(1000);
        AtomicInteger shown=new AtomicInteger(),cancelled=new AtomicInteger();
        GestureModeToast toast=new GestureModeToast(main,now::get,new GestureModeToast.Sink(){
            public void show(Context c,String text,boolean longer){check("D-pad active".equals(text)&&!longer,"Fixed short text");shown.incrementAndGet();}
            public void cancel(){cancelled.incrementAndGet();}
        });
        Object owner=new Object();
        toast.update(test.getTargetContext(),owner,1,"",0,1600);
        toast.update(test.getTargetContext(),owner,1,"mode_dpad",2600,1600);
        check(shown.get()==1,"Fallback shown once");
        toast.update(test.getTargetContext(),owner,1,"mode_dpad",2600,1600);
        toast.update(test.getTargetContext(),owner,0,"mode_dpad",2600,1600);
        check(shown.get()==1,"Duplicate/old callback did not queue another Toast");
        int count=cancelled.get();toast.cancel();
        check(cancelled.get()==count+1,"Lifecycle cancels owned Toast");
        toast.update(test.getTargetContext(),owner,1,"mode_dpad",2600,1600);
        check(shown.get()==1,"Cancelled request sealed");
        toast.update(test.getTargetContext(),owner,2,"mode_dpad",2600,0);
        toast.update(test.getTargetContext(),owner,3,"mode_dpad",1000,1600);
        check(shown.get()==1,"Off/expired never rendered");toast.cancel();
    }
    private static void helper() throws Exception {
        check(transaction("onGestureModeTextFeedback")==transaction("onGestureActivationUnavailable")+1,"Legacy callback ordinal preserved");
        for (Method method:PrivilegedUserService.class.getDeclaredMethods())
            check(!method.getName().equals("relayGestureModeText"),"Current helper has no legacy text fallback producer");
        PrivilegedUserService helper=new PrivilegedUserService(null);
        AtomicInteger positive=new AtomicInteger(),cancelled=new AtomicInteger();
        IGestureEventCallback callback=(IGestureEventCallback)Proxy.newProxyInstance(IGestureEventCallback.class.getClassLoader(),
                new Class<?>[]{IGestureEventCallback.class},(proxy,method,args)->{
                    if(method.getName().equals("onGestureModeTextFeedback")) {
                        if("".equals(args[2]))cancelled.incrementAndGet();else positive.incrementAndGet();
                    }
                    return null;
                });
        set(helper,"gestureCallback",callback);
        AtomicLong session=(AtomicLong)get(helper,"feedbackSession"),request=(AtomicLong)get(helper,"feedbackRequest");
        @SuppressWarnings("unchecked") FeedbackNoticeRetry<Object> queue=(FeedbackNoticeRetry<Object>)get(helper,"pendingFeedback");
        Method retry=PrivilegedUserService.class.getDeclaredMethod("retryHelperFeedback");retry.setAccessible(true);
        Method clear=PrivilegedUserService.class.getDeclaredMethod("clearPendingFeedback");clear.setAccessible(true);
        Method cancel=PrivilegedUserService.class.getDeclaredMethod("cancelGestureModeText");cancel.setAccessible(true);
        set(helper,"controllerEnabled",true);
        try {
            for(String key:new String[]{"mode_dpad","mode_media","release_DPAD_1","release_MEDIA_3"})
                for(long age:new long[]{800L,2600L,6100L}) {
                    request.incrementAndGet();long at=SystemClock.uptimeMillis()-age;
                    queue.begin(FeedbackRecoveryFixture.request(key,new byte[]{1},1600L,at,callback),at,session.get(),request.get());
                    retry.invoke(helper);clear.invoke(helper);
                    check(positive.get()==0,"Missing destination/expired request never emits a text Toast");
                }
            cancel.invoke(helper);
            check(cancelled.get()==1&&positive.get()==0,"Existing compatibility Toast can still be cancelled without showing a new one");
        } finally { clear.invoke(helper); }
    }
    private static void bridge(Instrumentation test) throws Exception {
        // Current-session fence before AND after the app main queue, no real backend.
        PrivilegeBridge bridge=PrivilegeBridge.get(test.getTargetContext());
        IGestureEventCallback callback=(IGestureEventCallback)get(bridge,"gestureCallback");
        @SuppressWarnings("unchecked") RemoteConnection<IPrivilegedService,PrivilegeBridge.Backend> connection=
                (RemoteConnection<IPrivilegedService,PrivilegeBridge.Backend>)get(bridge,"connection");
        android.os.Binder binder=new android.os.Binder();
        IPrivilegedService remote=(IPrivilegedService)Proxy.newProxyInstance(IPrivilegedService.class.getClassLoader(),
                new Class<?>[]{IPrivilegedService.class},(p,m,a)->{
                    if(m.getName().equals("asBinder"))return binder;
                    throw new AssertionError("Text receipt must not invoke helper commands");
                });
        AtomicInteger received=new AtomicInteger();
        PrivilegeBridge.GestureListener listener=new PrivilegeBridge.GestureListener(){
            public void onModeChanged(String m,String h,int d){}
            public void onNativeTrackpad(int d){}
            public void onControllerStopped(){}
            public void onGestureModeTextFeedback(Object owner,long request,String key,long deadline){received.incrementAndGet();}
        };
        bridge.addGestureListener(listener);
        try {
            test.runOnMainSync(()->{
                try {
                    callback.onGestureModeTextFeedback(binder,1,"mode_dpad",SystemClock.elapsedRealtime()+1000);
                    connection.attach(remote,PrivilegeBridge.Backend.ROOT);
                    callback.onGestureModeTextFeedback(new android.os.Binder(),1,"mode_dpad",SystemClock.elapsedRealtime()+1000);
                    callback.onGestureModeTextFeedback(binder,1,"arbitrary text",SystemClock.elapsedRealtime()+1000);
                    callback.onGestureModeTextFeedback(binder,1,"mode_dpad",SystemClock.elapsedRealtime()+1000);
                    connection.detach();
                } catch(Exception error){throw new AssertionError(error);}
            });
            test.waitForIdleSync();check(received.get()==0,"Absent/foreign/invalid/detached callback reached listener");
            test.runOnMainSync(()->{
                connection.attach(remote,PrivilegeBridge.Backend.ROOT);
                try{callback.onGestureModeTextFeedback(binder,2,"mode_dpad",SystemClock.elapsedRealtime()+1000);}
                catch(Exception error){throw new AssertionError(error);}
            });
            test.waitForIdleSync();check(received.get()==1,"Current owned callback not delivered once");
        } finally { connection.detach();bridge.removeGestureListener(listener); }
        check(!bridge.isConnected(),"Synthetic attachment retained");
    }
    private static int transaction(String name)throws Exception{Field f=IGestureEventCallback.Stub.class.getDeclaredField("TRANSACTION_"+name);f.setAccessible(true);return f.getInt(null);}
    private static Object get(Object o,String name)throws Exception{Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o);}
    private static void set(Object o,String name,Object value)throws Exception{Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);f.set(o,value);}
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
}
