package app.inairos.toolkit;

import android.app.Instrumentation;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/** Owned emulator only: no root/Shizuku/native input/output/settings commands. */
public final class DisplayDisconnectSafetyInstrumentation extends Instrumentation {
    private int checks;
    private void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
    @Override public void onCreate(Bundle args){
        super.onCreate(args);
        try{
            String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
            check("1".equals(qemu)&&Build.VERSION.SDK_INT==35&&android.os.Process.myUid()>=10000,"Owned ordinary-UID API35 emulator only");
            getTargetContext().getSharedPreferences("inair_os_toolkit",0).edit().putBoolean("start_on_boot",false).putBoolean("controller_requested",false).commit();
            BootRecoveryCoordinator.startupSettingChanged(getTargetContext(),false);start();
        }catch(Throwable failure){Bundle result=new Bundle();result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
    }
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            check(!ControlOverlayService.isRunning()&&!rikka.shizuku.Shizuku.pingBinder(),"No real controller/backend");
            ownerCleanup();monitor();
            check(!ControlOverlayService.isRunning()&&!rikka.shizuku.Shizuku.pingBinder(),"No backend started");
            result.putString("result","PASS: "+checks+" owner-thread cleanup, stale cancellation, bounded wake release and event-order checks; synthetic fixtures, not physical topology proof");finish(-1,result);
        }catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
    }
    private void main(Checked task)throws Exception{
        Throwable[] failure={null};runOnMainSync(()->{try{task.run();}catch(Throwable error){failure[0]=error;}});
        if(failure[0]!=null)throw new AssertionError(failure[0]);
    }
    interface Checked{void run()throws Exception;}
    private void ownerCleanup()throws Exception{
        PrivilegedUserService helper=new PrivilegedUserService();
        Handler owner=(Handler)get(helper,"main");
        NativeGestureNoticeHost[] host={null};
        PodDebuggingAwakeInstrumentation.FakePower power=new PodDebuggingAwakeInstrumentation.FakePower();
        PodDebuggingAwakeLease[] lease={null};
        try{
            main(()->{
                host[0]=new NativeGestureNoticeHost(getTargetContext(),owner);set(helper,"compactGestureNotice",host[0]);
                set(host[0],"finished",(Consumer<Boolean>)attached->{});
                lease[0]=new PodDebuggingAwakeLease(owner,SystemClock::uptimeMillis,power,0x6);
                lease[0].update(true);set(helper,"debuggingPageAwakeLease",lease[0]);
                check(lease[0].active(),"Synthetic wake lease active");
            });
            // This was the actual failing call chain: Binder/input thread -> closeWindows
            // -> hideModeChip -> compact notice cancellation. Null-context helper only.
            helper.closeWindows();waitForIdleSync();
            main(()->{
                check(get(host[0],"finished")==null,"Off-main close canceled notice on owner");
                check(!lease[0].active()&&!power.held&&get(helper,"debuggingPageAwakeLease")==null,"Close released wake lease");
            });
            Method hide=PrivilegedUserService.class.getDeclaredMethod("hideModeChipInternal",String.class);hide.setAccessible(true);
            AtomicLong request=(AtomicLong)get(helper,"feedbackRequest");
            main(()->{
                set(host[0],"finished",(Consumer<Boolean>)attached->{});
                int before=(Integer)get(host[0],"generation");
                worker(()->hide.invoke(helper,"synthetic Binder hide"));
                // The owner receives a newer popup before the queued old hide runs.
                request.incrementAndGet();
                set(host[0],"png",new byte[]{1});
                set(helper,"compactRecoveryRequest",(long)before);
            });
            waitForIdleSync();
            main(()->{
                check(get(host[0],"finished")!=null,"Stale worker hide preserved newer request");
                hide.invoke(helper,"current owner hide");
                check(get(host[0],"finished")==null,"Current owner hide remains synchronous");
            });
            AtomicLong session=(AtomicLong)get(helper,"feedbackSession");
            android.graphics.Bitmap[] oldImage={null};
            main(()->{
                set(host[0],"finished",(Consumer<Boolean>)attached->{});
                oldImage[0]=android.graphics.Bitmap.createBitmap(2,2,android.graphics.Bitmap.Config.ARGB_8888);
                set(helper,"modeChipImage",oldImage[0]);
                owner.postDelayed((Runnable)get(helper,"retryFeedbackAction"),50_000);
                worker(()->hide.invoke(helper,"old feedback before disable"));
                set(helper,"controllerEnabled",true);
                Method enabled=PrivilegedUserService.class.getDeclaredMethod("setControllerEnabled",boolean.class);
                enabled.setAccessible(true);enabled.invoke(helper,false);
                owner.removeCallbacks((Runnable)get(helper,"standbyRefresh"));
            });
            waitForIdleSync();
            main(()->{
                check(get(host[0],"finished")==null,"Session-only transition cannot strand old compact notice");
                check(get(helper,"modeChipImage")==null&&oldImage[0].isRecycled(),"Old rich artwork released after session change");
                check(!owner.hasCallbacks((Runnable)get(helper,"retryFeedbackAction")),"Session-only cleanup canceled pending retry");
            });
            main(()->{
                set(host[0],"finished",(Consumer<Boolean>)attached->{});
                lease[0]=new PodDebuggingAwakeLease(owner,SystemClock::uptimeMillis,power,0x6);
                lease[0].update(true);set(helper,"debuggingPageAwakeLease",lease[0]);
                worker(helper::closeWindows);
                // Actual controller-disable epoch changes cannot suppress teardown.
                set(helper,"controllerEnabled",true);
                Method enabled=PrivilegedUserService.class.getDeclaredMethod("setControllerEnabled",boolean.class);
                enabled.setAccessible(true);enabled.invoke(helper,false);
                owner.removeCallbacks((Runnable)get(helper,"standbyRefresh"));
            });
            waitForIdleSync();
            main(()->{
                check(get(host[0],"finished")==null,"Feedback-only epoch change cannot strand window teardown");
                check(!lease[0].active()&&!power.held,"Controller-disable interleaving released wake lease");
                worker(helper::closeWindows);
                // Model the actual show paths: they close previous windows on main
                // immediately before attaching a new one, advancing close ownership.
                helper.closeWindows();
                set(host[0],"finished",(Consumer<Boolean>)attached->{});
            });
            waitForIdleSync();
            main(()->{
                check(get(host[0],"finished")!=null,"Old queued close cannot remove newer window ownership");
                helper.closeWindows();check(get(host[0],"finished")==null,"Main close clears current session");
            });
        }finally{
            main(()->{helper.closeWindows();if(host[0]!=null)host[0].destroy();set(helper,"compactGestureNotice",null);owner.removeCallbacksAndMessages(null);});
        }
    }
    private void worker(Checked action)throws Exception{
        Throwable[] failure={null};Thread thread=new Thread(()->{try{action.run();}catch(Throwable error){failure[0]=error;}},"SyntheticBinderCaller");
        thread.start();thread.join(1500);check(!thread.isAlive(),"Worker did not wait for UI owner");
        if(failure[0]!=null)throw new AssertionError("Worker escaped: "+failure[0],failure[0]);
    }
    private void monitor()throws Exception{
        AtomicBoolean present=new AtomicBoolean();List<Boolean> changes=new ArrayList<>();ExternalDisplayMonitor[] monitor={null};
        main(()->{
            monitor[0]=new ExternalDisplayMonitor(present::get,changes::add);
            check(!monitor[0].start(),"Disconnected baseline");
            monitor[0].onDisplayAdded(7);
            present.set(true);monitor[0].onDisplayChanged(7);
            check(changes.equals(List.of(true)),"Connection published immediately, no settle delay");
            for(int i=0;i<100;i++)monitor[0].onDisplayChanged(7);
            check(changes.size()==1,"Repeated active topology does not duplicate notification");
            present.set(false);monitor[0].onDisplayRemoved(7);
            check(monitor[0].isConnected(),"Removal still settles, does not flicker");
        });
        SystemClock.sleep(370);waitForIdleSync();
        main(()->{
            check(changes.equals(List.of(true,false))&&!monitor[0].isConnected(),"Confirmed removal published once");
            present.set(true);monitor[0].onDisplayChanged(8);check(monitor[0].isConnected(),"Reconnect immediate");
            monitor[0].stop();present.set(false);monitor[0].onDisplayRemoved(8);
        });
        SystemClock.sleep(370);waitForIdleSync();
        main(()->check(changes.equals(List.of(true,false,true)),"Stopped monitor has no late callback"));
    }
    private static Object get(Object target,String name)throws Exception{Field f=target.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(target);}
    private static void set(Object target,String name,Object value)throws Exception{Field f=target.getClass().getDeclaredField(name);f.setAccessible(true);f.set(target,value);}
}
