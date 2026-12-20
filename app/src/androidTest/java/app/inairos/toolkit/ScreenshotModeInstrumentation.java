package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.ContentResolver;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Parcel;
import android.os.SystemClock;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Emulator-only app preference and synthetic held-feedback IPC. No surfaces or raw input. */
public final class ScreenshotModeInstrumentation extends Instrumentation {
    private int checks;
    private PrivilegedUserService helper;
    private PodWidgetDeckWindowView deck;
    private RawPodInputController raw;
    private WidgetScreenshotReceipt receipt;
    private Context safeContext;
    private final AtomicInteger forbiddenReads=new AtomicInteger();
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle out=new Bundle();
        try {
            String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
            check("1".equals(qemu)&&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),"Isolated emulator only");
            check(!rikka.shizuku.Shizuku.pingBinder(),"No privileged backend");
            check(WidgetScreenshotNotice.feedbackMode(getTargetContext())==WidgetScreenshotFeedback.fromSetting(
                    android.provider.Settings.Global.getString(getTargetContext().getContentResolver(),android.provider.Settings.Global.ANIMATOR_DURATION_SCALE)),
                    "Ordinary app can read preference");
            Context denied=new ContextWrapper(getTargetContext()){
                @Override public ContentResolver getContentResolver(){throw new SecurityException("synthetic read denial");}
            };
            check(WidgetScreenshotNotice.feedbackMode(denied)==WidgetScreenshotFeedback.TEXT,"Failed app read conservatively uses text");
            onMain(this::setup);
            for(int mode:new int[]{0,1,-1,2,Integer.MAX_VALUE})for(boolean saved:new boolean[]{false,true}){
                int id=receipt.begin(SystemClock.uptimeMillis());
                transact(id,saved,mode);
                onMain(()->{
                    WidgetScreenshotReceipt.Result result=receipt.takeDeferredResult(SystemClock.uptimeMillis());
                    check(result!=null&&result.saved()==saved&&result.mode()==(saved&&mode==1?1:0),"AIDL roundtrip preserves normalized held mode");
                });
            }
            int duplicate=receipt.begin(SystemClock.uptimeMillis());
            transact(duplicate,true,1);transact(duplicate,false,0);
            onMain(()->check(receipt.takeDeferredResult(SystemClock.uptimeMillis()).mode()==1,"Duplicate cannot replace pending flash"));
            int legacy=receipt.begin(SystemClock.uptimeMillis());
            onMain(()->helper.showPodWidgetScreenshotResult(legacy,true));
            onMain(()->check(receipt.takeDeferredResult(SystemClock.uptimeMillis()).mode()==0,"Legacy client always uses text"));
            onMain(()->set(helper,"podPowerMenuActive",true));
            int blocked=receipt.begin(SystemClock.uptimeMillis());transact(blocked,true,1);
            onMain(()->check(receipt.current(blocked)&&receipt.takeDeferredResult(SystemClock.uptimeMillis())==null,"Mode cannot override native-menu gate"));
            onMain(()->{set(helper,"podPowerMenuActive",false);set(helper,"context",null);});
            int refused=receipt.begin(SystemClock.uptimeMillis());transact(refused,true,1);
            onMain(()->check(receipt.current(refused)&&receipt.takeDeferredResult(SystemClock.uptimeMillis())==null,"Unavailable caller context rejects without receipt mutation"));
            onMain(()->set(helper,"context",new ContextWrapper(safeContext){
                @Override public PackageManager getPackageManager(){throw new SecurityException("synthetic package lookup denial");}
            }));
            transact(refused,true,1);
            onMain(()->check(receipt.current(refused)&&receipt.takeDeferredResult(SystemClock.uptimeMillis())==null,"Failed UID lookup rejects without receipt mutation"));
            check(forbiddenReads.get()==0,"Helper never queries animation settings, including legacy/deferred paths");
            out.putString("result","PASS: "+checks+" app-read/AIDL/mode/deferral/duplicate/gate/caller-failure assertions; no surfaces/input/backend operations");
            finish(-1,out);
        } catch(Throwable failure){out.putString("result","FAIL: "+failure);finish(0,out);}
        finally {runOnMainSync(()->{
            try {
                if(helper!=null)((Handler)get(helper,"main")).removeCallbacksAndMessages(null);
                if(raw!=null){set(raw,"running",false);((Handler)get(raw,"main")).removeCallbacksAndMessages(null);}
                if(deck!=null)deck.release();
            }catch(Exception ignored){}
        });}
    }
    private void setup() throws Exception {
        helper=new PrivilegedUserService();
        safeContext=new ContextWrapper(getTargetContext()){
            @Override public ContentResolver getContentResolver(){forbiddenReads.incrementAndGet();throw new SecurityException("helper must not read settings");}
        };
        set(helper,"context",safeContext);
        raw=new RawPodInputController(getTargetContext(),null,null,(k,v)->{throw new AssertionError("Unexpected native input");});
        set(raw,"running",true);set(helper,"rawInput",raw);set(helper,"controllerEnabled",true);
        PodWidgetDeckWindowView.Host host=(PodWidgetDeckWindowView.Host)Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{PodWidgetDeckWindowView.Host.class},(p,m,a)->m.getReturnType()==boolean.class?false:null);
        deck=new PodWidgetDeckWindowView(getTargetContext(),host);
        set(helper,"podWidgetDeck",deck);set(helper,"podWidgetDeckLayer",new Object());
        set(helper,"widgetScreenshotHoldLayer",new Object());set(helper,"gestureCallbackBinder",new Binder());
        receipt=(WidgetScreenshotReceipt)get(helper,"widgetScreenshotReceipt");
    }
    private void transact(int id,boolean saved,int mode) throws Exception {
        Field field=IPrivilegedService.Stub.class.getDeclaredField("TRANSACTION_showPodWidgetScreenshotResultV2");field.setAccessible(true);
        Parcel data=Parcel.obtain(),reply=Parcel.obtain();
        try {
            data.writeInterfaceToken("app.inairos.toolkit.IPrivilegedService");data.writeInt(id);data.writeInt(saved?1:0);data.writeInt(mode);
            check(helper.asBinder().transact(field.getInt(null),data,reply,0),"New transaction is handled");reply.readException();
        }finally{data.recycle();reply.recycle();}
    }
    private interface Action {void run()throws Exception;}
    private void onMain(Action action)throws Exception{
        AtomicReference<Throwable> failure=new AtomicReference<>();runOnMainSync(()->{try{action.run();}catch(Throwable e){failure.set(e);}});
        if(failure.get()!=null)throw new AssertionError(failure.get());
    }
    private static Object get(Object owner,String name)throws Exception{Field f=owner.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(owner);}
    private static void set(Object owner,String name,Object value)throws Exception{Field f=owner.getClass().getDeclaredField(name);f.setAccessible(true);f.set(owner,value);}
    private void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
}
