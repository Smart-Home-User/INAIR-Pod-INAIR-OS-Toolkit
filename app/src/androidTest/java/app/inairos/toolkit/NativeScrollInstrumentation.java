package app.inairos.toolkit;

import android.app.Instrumentation;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.view.MotionEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;

/** Owned-emulator failure contracts only; never starts a backend or opens input fds. */
public final class NativeScrollInstrumentation extends Instrumentation {
    int checks;
    final java.util.List<RawPodInputController> owned=new java.util.ArrayList<>();
    final java.util.List<Runnable> deferredChecks=new java.util.ArrayList<>();
    void check(boolean ok,String label) { checks++;if(!ok)throw new AssertionError(label); }
    @Override public void onCreate(Bundle args) {super.onCreate(args);start();}
    @Override public void onStart() {
        Bundle result=new Bundle();
        try {
            check(android.os.Build.VERSION.SDK_INT==35&&"1".equals(Class.forName("android.os.SystemProperties")
                    .getMethod("get",String.class).invoke(null,"ro.kernel.qemu")),"Owned API35 emulator only");
            check(android.os.Process.myUid()>9999&&!new java.io.File("/dev/uhid").canWrite(),"Ordinary app cannot open UHID");
            check(!ControlOverlayService.isRunning()&&!PodShizukuAction.running(),"No active real backend");
            Throwable[] error={null};AtomicInteger notices=new AtomicInteger();
            runOnMainSync(()->{try {exercise(notices);}catch(Throwable failure){error[0]=failure;}});
            waitForIdleSync();if(error[0]!=null)throw error[0];
            check(notices.get()==4,"One notice per live Scroll episode; obsolete and pending-mode notices suppressed");
            runOnMainSync(()->{try {for(Runnable work:deferredChecks)work.run();}
                catch(Throwable failure){error[0]=failure;}finally{for(RawPodInputController raw:owned)raw.stop();}});
            if(error[0]!=null)throw error[0];
            result.putString("result","PASS: "+checks+" Scroll failure containment, stale callback, repeat and retry-notice contracts; no native-routing proof");
            finish(-1,result);
        } catch(Throwable failure) {result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
    }
    void exercise(AtomicInteger notices)throws Exception {
        for(boolean openFailure:new boolean[]{false,true}) {
            RawPodInputController raw=controller(notices);set(raw,"running",true);set(raw,"active",true);
            CircularGestureView view=(CircularGestureView)get(raw,"gestureView");view.restoreMode(CircularGestureView.Mode.SCROLL);
            if(openFailure) {
                set(raw,"touchExclusive",true);
                check((boolean)call(raw,"syncTrackpad"),"Scroll open failure leaves controller usable");
                // Restore synthetic ownership before disposal: no actual stream was opened.
                set(raw,"touchExclusive",false);
            } else {
                call(raw,"handleVirtualMouseFailure");call(raw,"handleVirtualMouseFailure");
            }
            check((boolean)get(raw,"running")&&(boolean)get(raw,"active"),"Scroll failure does not stop input owner");
            check((boolean)get(raw,"nativeScrollUnavailable"),"Unavailable state latched");
            check(view.getMode()==CircularGestureView.Mode.SCROLL,"No surprise mode switch");
            // No streams/fds were ever opened. Leave it alive until the queued notice is checked.
        }
        RawPodInputController pad=controller(new AtomicInteger());set(pad,"running",true);set(pad,"active",true);
        ((CircularGestureView)get(pad,"gestureView")).restoreMode(CircularGestureView.Mode.TRACKPAD);
        call(pad,"handleVirtualMouseFailure");
        check(!(boolean)get(pad,"running"),"Existing Trackpad failure release preserved");
        RawPodInputController retry=scrollController(notices);
        call(retry,"handleVirtualMouseFailure");
        call(retry,"syncTrackpad"); // A new episode before the old notice can run.
        call(retry,"handleVirtualMouseFailure");
        RawPodInputController chord=scrollController(notices);
        call(chord,"handleVirtualMouseFailure");set(chord,"pendingModeKeyCode",24);
        RawPodInputController changed=scrollController(notices);
        call(changed,"handleVirtualMouseFailure");
        ((CircularGestureView)get(changed,"gestureView")).restoreMode(CircularGestureView.Mode.TRACKPAD);
        RawPodInputController rejected=scrollController(notices);
        call(rejected,"windowScrollRejected");call(rejected,"windowScrollRejected");
        check((boolean)get(rejected,"nativeScrollUnavailable"),"Injection rejection immediately disables output");
        check(((CircularGestureView)get(rejected,"gestureView")).getMode()==CircularGestureView.Mode.SCROLL,"No inline mode/cancel recursion");
        deferredChecks.add(()->{try{
            call(rejected,"resetNativeScroll");
            check((boolean)get(rejected,"nativeScrollUnavailable"),"A new contact does not clear injection failure");
            call(rejected,"syncTrackpad");
            check(!(boolean)get(rejected,"nativeScrollUnavailable"),"Explicit mode sync permits retry");
        }catch(Exception failure){throw new AssertionError(failure);}});
        // Native failures are deferred and invalidated by close/replacement, with no fd opened.
        Handler handler=new Handler(android.os.Looper.getMainLooper());AtomicInteger failures=new AtomicInteger();
        NativeTrackpad mouse=new NativeTrackpad(handler,failures::incrementAndGet);
        call(mouse,"postFailure");check(failures.get()==0,"Failure is not reentrant");mouse.close();
        call(mouse,"postFailure");call(mouse,"postFailure");
        deferredChecks.add(()->check(failures.get()==1,"Only current deferred mouse failure is delivered"));
        repeatCancellation();
    }
    RawPodInputController scrollController(AtomicInteger notices)throws Exception {
        RawPodInputController raw=controller(notices);set(raw,"running",true);set(raw,"active",true);
        ((CircularGestureView)get(raw,"gestureView")).restoreMode(CircularGestureView.Mode.SCROLL);return raw;
    }
    void repeatCancellation()throws Exception {
        AtomicInteger wheels=new AtomicInteger();
        CircularGestureView.Input input=new CircularGestureView.Input() {
            public boolean isReady(){return true;}public void sendKey(int key){}
            public void swipe(float a,float b,float c,float d,long time){}public void scroll(float value){wheels.incrementAndGet();}
        };
        CircularGestureView view=new CircularGestureView(getTargetContext(),new CircularGestureView.Listener(){
            public void onModeChanged(CircularGestureView.Mode mode){}public void onNativeTrackpad(){}public void onStopController(){}
            public void onPrivilegeRequired(CircularGestureView.Mode mode){}
        },input,false,false);
        view.layout(0,0,416,416);view.restoreMode(CircularGestureView.Mode.SCROLL);
        Handler handler=(Handler)get(view,"handler");Runnable repeat=(Runnable)get(view,"scrollRepeat");
        for(int end:new int[]{MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL,-1}) {
            touch(view,MotionEvent.ACTION_DOWN,140,100);touch(view,MotionEvent.ACTION_MOVE,30,100);
            check(handler.hasCallbacks(repeat),"Edge repeat actually armed");
            if(end<0)view.restoreMode(CircularGestureView.Mode.MEDIA);else touch(view,end,30,100);
            check(!handler.hasCallbacks(repeat),"Lift/cancel/mode change removes old repeat");
            view.restoreMode(CircularGestureView.Mode.SCROLL);touch(view,MotionEvent.ACTION_DOWN,140,100);
            int before=wheels.get();repeat.run();
            check(wheels.get()==before&&!handler.hasCallbacks(repeat),"Old repeat cannot scroll or re-arm a new contact");
            touch(view,MotionEvent.ACTION_CANCEL,140,100);
        }
        view.cancelForModeShortcut();
    }
    static void touch(CircularGestureView view,int action,float x,float y) {
        long now=SystemClock.uptimeMillis();MotionEvent event=MotionEvent.obtain(now,now,action,x,y,0);
        view.onTouchEvent(event);event.recycle();
    }
    RawPodInputController controller(AtomicInteger notices) {
        RawPodInputController.Listener listener=(RawPodInputController.Listener)Proxy.newProxyInstance(
                RawPodInputController.Listener.class.getClassLoader(),new Class[]{RawPodInputController.Listener.class},
                (proxy,method,args)->{if(method.getName().equals("onScrollUnavailable"))notices.incrementAndGet();
                    return method.getReturnType()==boolean.class?Boolean.TRUE:null;});
        CircularGestureView.Input input=new CircularGestureView.Input() {
            public boolean isReady(){return true;}public void sendKey(int key){}
            public void swipe(float a,float b,float c,float d,long time){}public void scroll(float amount){}
        };
        RawPodInputController raw=new RawPodInputController(getTargetContext(),listener,input,(code,value)->{});
        owned.add(raw);return raw;
    }
    static Object get(Object o,String name)throws Exception {Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o);}
    static void set(Object o,String name,Object value)throws Exception {Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);f.set(o,value);}
    static Object call(Object o,String name)throws Exception {Method m=o.getClass().getDeclaredMethod(name);m.setAccessible(true);return m.invoke(o);}
}
