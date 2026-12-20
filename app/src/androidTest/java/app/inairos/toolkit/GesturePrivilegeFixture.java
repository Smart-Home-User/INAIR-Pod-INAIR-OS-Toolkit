package app.inairos.toolkit;

import android.app.Instrumentation;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Synthetic Binders/input only. No privilege grants, device files, JNI or real Manager. */
final class GesturePrivilegeFixture {
    static void run(Instrumentation test) throws Exception {
        Handler main=new Handler(Looper.getMainLooper());
        AtomicInteger lost=new AtomicInteger();
        GesturePrivilegeSource shell=new GesturePrivilegeSource(main,2000,lost::incrementAndGet);
        FakeBinder old=new FakeBinder(),current=new FakeBinder();
        check(!shell.ready()&&!shell.configure(false,null),"Shell cannot impersonate Root");
        check(!shell.configure(true,null),"Missing source cannot authorize");
        check(shell.configure(true,old)&&shell.ready(),"Authenticated shell source");
        IBinder.DeathRecipient stale=old.death;
        check(shell.configure(true,current)&&old.unlinked==1,"Replace source releases owned death watch");
        stale.binderDied();test.waitForIdleSync();
        check(shell.ready()&&lost.get()==0,"Stale source death affected current source");
        current.alive=false;current.death.binderDied();
        check(!shell.ready(),"Dead source authorized before handler callback");
        test.waitForIdleSync();check(lost.get()==1,"Confirmed source loss callback once");
        FakeBinder replacement=new FakeBinder();
        check(shell.configure(true,replacement)&&shell.ready(),"Fresh authenticated source may recover");
        IBinder.DeathRecipient afterClose=replacement.death;
        shell.close();afterClose.binderDied();test.waitForIdleSync();
        check(!shell.ready()&&lost.get()==1,"Stop/destroy cancels queued death callback");
        GesturePrivilegeSource root=new GesturePrivilegeSource(main,0,()->{throw new AssertionError("Root followed Manager");});
        check(root.configure(false,null)&&root.ready(),"Root independent of Shizuku/UI callback");
        check(!root.configure(true,null)&&root.ready(),"Rejected configuration disrupted healthy Root");
        root.close();
        GesturePrivilegeSource app=new GesturePrivilegeSource(main,10123,()->{});
        check(!app.configure(false,null)&&!app.configure(true,new FakeBinder()),"App UID cannot claim privilege");app.close();
        AtomicReference<Throwable> failure=new AtomicReference<>();
        test.runOnMainSync(()->{try{blockedInput(test);cancelExplicitRecovery();}catch(Throwable error){failure.set(error);}});
        if(failure.get()!=null)throw new AssertionError("Pre-acquisition gesture gate",failure.get());
    }
    private static void cancelExplicitRecovery() throws Exception {
        MainActivity activity=new MainActivity();
        Handler handler=(Handler)get(activity,"lifecycleHandler");
        java.util.concurrent.atomic.AtomicBoolean owned=new java.util.concurrent.atomic.AtomicBoolean(true);
        Runnable poll=()->{throw new AssertionError("Cancelled reconnect opened Manager");};
        set(activity,"shizukuAttachOwned",owned);set(activity,"shizukuAttachPoll",poll);
        handler.postDelayed(poll,10_000);
        ShizukuAttachRecovery session=(ShizukuAttachRecovery)get(activity,"shizukuAttachRecovery");
        session.begin(0);
        Method cancel=MainActivity.class.getDeclaredMethod("cancelShizukuLifecycleAction");
        cancel.setAccessible(true);cancel.invoke(activity);
        check(!owned.get()&&!handler.hasCallbacks(poll)&&get(activity,"shizukuAttachPoll")==null,
                "Stop/key/destroy left an owned reconnect or return alive");
        check(session.next(4000,true,true,true,false,true,true,false)==ShizukuAttachRecovery.Action.DONE,
                "Cancelled real Activity recovery session remained active");
        check(transaction(IPrivilegedService.Stub.class,"configureGesturePrivilegeSource")
                ==transaction(IPrivilegedService.Stub.class,"completeWidgetDisconnectRecovery")+1,
                "Existing service transactions reordered");
        check(transaction(IGestureEventCallback.Stub.class,"onGestureActivationUnavailable")
                ==transaction(IGestureEventCallback.Stub.class,"onWidgetDisconnectFrameRequested")+1,
                "Existing callback transactions reordered");
    }
    private static int transaction(Class<?> type,String method) throws Exception {
        Field field=type.getDeclaredField("TRANSACTION_"+method);field.setAccessible(true);return field.getInt(null);
    }
    private static void blockedInput(Instrumentation test) throws Exception {
        AtomicInteger refused=new AtomicInteger();
        RawPodInputController.Listener listener=(RawPodInputController.Listener)Proxy.newProxyInstance(
                RawPodInputController.Listener.class.getClassLoader(),new Class<?>[]{RawPodInputController.Listener.class},
                (p,m,a)->{
                    if(m.getName().equals("canActivateCustom"))return false;
                    if(m.getName().equals("onCustomActivationUnavailable")){refused.incrementAndGet();return null;}
                    if(m.getName().equals("onModeChanged"))throw new AssertionError("Rejected mode announced");
                    return m.getReturnType()==boolean.class?false:null;
                });
        CircularGestureView.Input input=(CircularGestureView.Input)Proxy.newProxyInstance(
                CircularGestureView.Input.class.getClassLoader(),new Class<?>[]{CircularGestureView.Input.class},
                (p,m,a)->m.getReturnType()==boolean.class?false:null);
        RawPodInputController raw=new RawPodInputController(test.getTargetContext(),listener,input,
                (key,value)->{throw new AssertionError("Rejected activation forwarded input");});
        set(raw,"running",true);
        Method activate=RawPodInputController.class.getDeclaredMethod("setActiveInternal",boolean.class);
        activate.setAccessible(true);activate.invoke(raw,true);
        check(refused.get()==1&&!(boolean)get(raw,"active")&&!(boolean)get(raw,"touchExclusive"),
                "Rejected activation acquired input or missed warning");
        check(get(raw,"touchStream")==null,"Fixture opened device files");
        // The helper API must reject BEFORE any native cursor/air-motion work.
        PrivilegedUserService helper=new PrivilegedUserService(null);
        set(helper,"rawInput",raw);
        check(!helper.setRawGestureState(RawPodInputController.STATE_ACTIVE),"Unconfigured helper activated Custom");
        check(!helper.showPodController(),"Unconfigured helper opened legacy Custom view");
        check(get(helper,"pointerVisible")==null&&get(helper,"vendorCursorVisible")==null
                &&get(helper,"vendorRayVisible")==null,"Rejected API touched cursor state");
        set(raw,"running",false);
    }
    private static Object get(Object object,String name)throws Exception{
        Field f=object.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(object);
    }
    private static void set(Object object,String name,Object value)throws Exception{
        Field f=object.getClass().getDeclaredField(name);f.setAccessible(true);f.set(object,value);
    }
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    private static final class FakeBinder extends Binder {
        boolean alive=true;IBinder.DeathRecipient death;int unlinked;
        @Override public boolean isBinderAlive(){return alive;}
        @Override public void linkToDeath(IBinder.DeathRecipient recipient,int flags){death=recipient;}
        @Override public boolean unlinkToDeath(IBinder.DeathRecipient recipient,int flags){
            check(recipient==death,"Unlinked foreign death watch");unlinked++;return true;
        }
    }
}
