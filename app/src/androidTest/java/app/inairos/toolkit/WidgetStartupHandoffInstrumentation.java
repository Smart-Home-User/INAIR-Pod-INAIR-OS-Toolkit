package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Detached service + fake helper, emulator only. No permission grant, real input, service start or reboot. */
public final class WidgetStartupHandoffInstrumentation extends Instrumentation {
    private int checks,requests,commits,cancels;
    private int[] token;
    private boolean commitAllowed=true;
    private Runnable commitHook;
    private android.os.IBinder fakeBinder,lastCancelBinder;
    private PrivilegeBridge bridge;
    private ControlOverlayService service;
    private Context fixture;
    private static final class Host implements WidgetStartupHandoff.Host {
        boolean valid=true,attempted,opened,failed;
        int page=2;
        public boolean eligible(){return valid;}
        public int page(){return page;}
        public boolean begin(){if(attempted||!valid)return false;attempted=true;return true;}
        public void complete(boolean success){opened=success;failed=!success;}
    }
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        check("1".equals(Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu"))
                &&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),"owned emulator required");
        fixture=new ContextWrapper(getTargetContext()){
            public Context getApplicationContext(){return this;}
            public Context createDeviceProtectedStorageContext(){return this;}
            public SharedPreferences getSharedPreferences(String n,int m){return getBaseContext().getSharedPreferences("handoff447_fixture_"+n,m);}
        };
        main(()->setup());
        main(()->presentation());
        // The actual startup gate must pass on the isolated emulator. No overlay permission is changed here.
        check(WidgetStartup.gate(fixture)==null,"fixture startup gate: "+WidgetStartup.gate(fixture));
        Host chosen=new Host();main(()->invoke("beginStandardWidgetHandoff",new Class[]{WidgetStartupHandoff.Host.class},chosen));drain();
        check(requests==1&&token[1]==WidgetRestoreReceipt.STANDARD&&token[2]==2,"ready helper gets chosen page with distinct origin");
        check(!chosen.opened,"queue acceptance is not surface proof");
        int[] original=token.clone();
        result(original[0]+1,original[2],WidgetRestoreReceipt.OPENED);check(!chosen.opened&&commits==0,"wrong request ignored");
        result(original[0],0,WidgetRestoreReceipt.OPENED);check(!chosen.opened&&commits==0,"wrong page ignored");
        result(original[0],original[2],WidgetRestoreReceipt.OPENED);drain();
        check(chosen.opened&&commits==1,"surface plus commit closes ordinary host");
        main(()->invoke("beginStandardWidgetHandoff",new Class[]{WidgetStartupHandoff.Host.class},chosen));drain();
        check(requests==1,"same host cannot repeat handoff");
        result(original[0],original[2],WidgetRestoreReceipt.OPENED);drain();check(commits==1,"duplicate result ignored");
        Host closed=new Host();begin(closed);int[] stale=token.clone();
        main(()->{closed.valid=false;invoke("cancelStandardWidgetHandoff",new Class[]{WidgetStartupHandoff.Host.class},closed);});drain();
        result(stale[0],stale[2],WidgetRestoreReceipt.OPENED);drain();check(!closed.opened&&closed.failed&&cancels==1,"close beats late surface result");
        Host rejected=new Host();begin(rejected);result(token[0],token[2],WidgetRestoreReceipt.REJECTED);drain();
        check(rejected.failed&&!rejected.opened,"rejection restores basic host");
        Host timeout=new Host();begin(timeout);main(()->((Runnable)field(service,"standardWidgetTimeout")).run());drain();
        check(timeout.failed,"deadline cancels once");
        Host lost=new Host();begin(lost);main(()->{((RemoteConnection<?,?>)field(bridge,"connection")).detach();
            invoke("cancelStandardWidgetHandoff",new Class[]{WidgetStartupHandoff.Host.class},lost);});drain();
        check(lost.failed&&!lost.opened,"connection loss cannot commit or redirect cancellation");
        main(()->attach(PrivilegeBridge.Backend.ROOT));
        Host stopped=new Host();main(()->{((ControllerServiceSession)field(service,"controllerSession")).beginStop();
            invoke("beginStandardWidgetHandoff",new Class[]{WidgetStartupHandoff.Host.class},stopped);});drain();
        check(!stopped.attempted,"explicit Stop cannot hand off");
        main(()->((ControllerServiceSession)field(service,"controllerSession")).beginStart());
        Host disabled=new Host();main(()->{fixture.getSharedPreferences("inair_os_toolkit",0).edit().putBoolean("start_on_boot",false).commit();
            invoke("beginStandardWidgetHandoff",new Class[]{WidgetStartupHandoff.Host.class},disabled);});drain();
        check(!disabled.attempted,"startup disabled cannot hand off");
        main(()->fixture.getSharedPreferences("inair_os_toolkit",0).edit().putBoolean("start_on_boot",true).commit());
        Host notReady=new Host();main(()->{set(service,"controllerInputReady",false);invoke("beginStandardWidgetHandoff",new Class[]{WidgetStartupHandoff.Host.class},notReady);});drain();
        check(!notReady.attempted,"bound helper alone is not raw readiness");
        main(()->set(service,"controllerInputReady",true));
        Host deniedCommit=new Host();commitAllowed=false;begin(deniedCommit);result(token[0],token[2],WidgetRestoreReceipt.OPENED);drain();
        check(deniedCommit.failed&&!deniedCommit.opened,"failed final confirmation leaves basic host");
        commitAllowed=true;
        Host manual=new Host();begin(manual);result(token[0],token[2],WidgetRestoreReceipt.ALREADY_VISIBLE);drain();
        check(manual.opened,"pre-existing full deck wins without another open");
        Host held=new Host();held.valid=false;begin(held);check(!held.attempted,"touch/volume/focus-ineligible host waits");
        int beforeQueue=requests;
        java.util.concurrent.CountDownLatch blocked=new java.util.concurrent.CountDownLatch(1),release=new java.util.concurrent.CountDownLatch(1);
        ((ExecutorService)field(bridge,"inputExecutor")).execute(()->{blocked.countDown();try{release.await(5,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}});
        check(blocked.await(5,TimeUnit.SECONDS),"worker deliberately held");
        Host queuedClose=new Host();
        main(()->{invoke("beginStandardWidgetHandoff",new Class[]{WidgetStartupHandoff.Host.class},queuedClose);
            queuedClose.valid=false;invoke("cancelStandardWidgetHandoff",new Class[]{WidgetStartupHandoff.Host.class},queuedClose);});
        release.countDown();drain();check(requests==beforeQueue&&queuedClose.failed,"cancelled queued mutation never dispatches");
        java.util.concurrent.CountDownLatch commitEntered=new java.util.concurrent.CountDownLatch(1),commitRelease=new java.util.concurrent.CountDownLatch(1);
        android.os.IBinder originalBinder=fakeBinder;
        commitHook=()->{commitEntered.countDown();try{commitRelease.await(5,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}};
        Host replacing=new Host();begin(replacing);result(token[0],token[2],WidgetRestoreReceipt.OPENED);
        check(commitEntered.await(5,TimeUnit.SECONDS),"commit held at old helper");
        main(()->{attach(PrivilegeBridge.Backend.ROOT);invoke("cancelStandardWidgetHandoff",new Class[]{WidgetStartupHandoff.Host.class},replacing);});
        commitRelease.countDown();drain();commitHook=null;
        check(!replacing.opened&&replacing.failed&&lastCancelBinder==originalBinder&&fakeBinder!=originalBinder,
                "replaced session cancels original lease, never commits/closes through new helper");
        Host custom=new Host();main(()->{set(service,"requestedRawState",RawPodInputController.STATE_ACTIVE);
            invoke("beginStandardWidgetHandoff",new Class[]{WidgetStartupHandoff.Host.class},custom);});drain();
        check(!custom.attempted,"custom gesture mode wins over automatic widgets");
        main(()->set(service,"requestedRawState",RawPodInputController.STATE_NATIVE));
        Host external=new Host();main(()->{set(service,"externalDisplayConnected",true);
            invoke("beginStandardWidgetHandoff",new Class[]{WidgetStartupHandoff.Host.class},external);});drain();
        check(!external.attempted,"external connection cancels Pod handoff");
        main(()->set(service,"externalDisplayConnected",false));
        // Shizuku authorization must be live, not inferred merely from an attached fake helper.
        main(()->{attach(PrivilegeBridge.Backend.SHIZUKU);fixture.getSharedPreferences("inair_os_toolkit",0).edit().putString("privilege_mode","SHIZUKU").commit();});
        Host noServer=new Host();begin(noServer);check(!noServer.attempted,"fake Shizuku attachment without server authorization is not ready");
        result.putString("result","PASS: "+checks+" actual service handoff/typed-result/commit/stop/close/loss/timeout/authorization checks; fake Root, no real privileged device operation");
        finish(-1,result);
    }catch(Throwable error){result.putString("result","FAIL: "+error);finish(0,result);}finally{try{main(()->cleanup());}catch(Exception ignored){}}}
    private void presentation()throws Exception{
        Object previous=field(service,"instance");boolean running=(boolean)field(service,"running");
        try{
            set(service,"instance",service);set(service,"running",true);
            check(ControlOverlayService.widgetStartupProgress(fixture)==WidgetStartupProgress.READY,"current Root input proof reports ready, not opening");
            set(service,"controllerInputReady",false);
            check(ControlOverlayService.widgetStartupProgress(fixture)==WidgetStartupProgress.CONNECTING,"bound Root still needs input proof");
            StartupReadinessProbe probe=(StartupReadinessProbe)field(service,"readinessProbe");
            for(int i=0;i<StartupReadinessProbe.MAX_ATTEMPTS;i++){int ticket=probe.begin();check(ticket>=0&&probe.finish(ticket),"synthetic bounded read exhaustion");}
            check(ControlOverlayService.widgetStartupProgress(fixture)==WidgetStartupProgress.INPUT_UNAVAILABLE,"input exhaustion shows guidance");
            probe.reset();
            Object identity=bridge.getConnectionIdentity();set(service,"controllerInputReady",true);set(service,"privilegeConnectionIdentity",new Object());
            check(ControlOverlayService.widgetStartupProgress(fixture)==WidgetStartupProgress.CONNECTING,"stale helper proof cannot report ready");
            set(service,"privilegeConnectionIdentity",identity);
            ((ControllerServiceSession)field(service,"controllerSession")).beginStop();
            check(ControlOverlayService.widgetStartupProgress(fixture)==WidgetStartupProgress.SERVICE_OFF,"service Stop wins live helper readiness");
            ((ControllerServiceSession)field(service,"controllerSession")).beginStart();
            ((RemoteConnection<?,?>)field(bridge,"connection")).detach();set(bridge,"rootDenied",true);
            check(ControlOverlayService.widgetStartupProgress(fixture)==WidgetStartupProgress.ROOT_DENIED,"actual owner root-denial flag reaches screen");
            set(bridge,"rootDenied",false);
            check(ControlOverlayService.widgetStartupProgress(fixture)==WidgetStartupProgress.WAIT_ROOT,"missing Root connection waits without claiming readiness");
            fixture.getSharedPreferences("inair_os_toolkit",0).edit().putString("privilege_mode","SHIZUKU").commit();
            set(bridge,"shizukuRetryPaused",true);
            check(ControlOverlayService.widgetStartupProgress(fixture)==WidgetStartupProgress.SHIZUKU_UNAVAILABLE,"Shizuku exhausted recovery is actionable");
            set(bridge,"shizukuRetryPaused",false);set(bridge,"shizukuProviderWaiting",true);
            check(ControlOverlayService.widgetStartupProgress(fixture)==WidgetStartupProgress.SHIZUKU_UNAVAILABLE,"provider waiting is actionable");
            set(bridge,"shizukuProviderWaiting",false);
            set(bridge,"startupShizukuPermission",0);
            check(ControlOverlayService.widgetStartupProgress(fixture)==WidgetStartupProgress.SHIZUKU_PERMISSION,"owner-observed authorization denial updates presentation without Binder work");
            set(bridge,"startupShizukuPermission",-1);
            attach(PrivilegeBridge.Backend.SHIZUKU);
            check(ControlOverlayService.widgetStartupProgress(fixture)==WidgetStartupProgress.WAIT_SHIZUKU,"fake attachment alone without live Shizuku auth cannot report ready");
            fixture.getSharedPreferences("inair_os_toolkit",0).edit().putString("privilege_mode","ROOT").putBoolean("start_on_boot",false).commit();
            check(ControlOverlayService.widgetStartupProgress(fixture)==WidgetStartupProgress.AUTOMATIC_START_OFF,"automatic startup Off is not mislabeled stopped service");
            fixture.getSharedPreferences("inair_os_toolkit",0).edit().putBoolean("start_on_boot",true).commit();
            attach(PrivilegeBridge.Backend.ROOT);
            check(ControlOverlayService.widgetStartupProgress(fixture)==WidgetStartupProgress.READY,"actual current session recovery replaces wait");
            set(service,"requestedRawState",RawPodInputController.STATE_ACTIVE);
            check(ControlOverlayService.widgetStartupProgress(fixture).afterWait()==WidgetStartupProgress.WIDGETS_DELAYED,"custom-mode gate cannot leave indefinite generic ready guidance");
            set(service,"requestedRawState",RawPodInputController.STATE_NATIVE);
            check(requests==0&&commits==0&&cancels==0,"all presentation reads issued zero helper mutations");
        }finally{set(service,"instance",previous);set(service,"running",running);}
    }
    @SuppressWarnings("unchecked") private void setup()throws Exception{
        fixture.getSharedPreferences("inair_os_toolkit",0).edit().clear().putString("privilege_mode","ROOT").putBoolean("controller_requested",true).commit();
        fixture.getSharedPreferences(WidgetStartup.STORE,0).edit().clear().putInt("method",WidgetStartupPolicy.STANDARD).commit();
        java.lang.reflect.Constructor<PrivilegeBridge> ctor=PrivilegeBridge.class.getDeclaredConstructor(Context.class);ctor.setAccessible(true);bridge=ctor.newInstance(fixture);
        service=new ControlOverlayService();Method attach=ContextWrapper.class.getDeclaredMethod("attachBaseContext",Context.class);attach.setAccessible(true);attach.invoke(service,fixture);
        set(service,"privilege",bridge);set(service,"controllerInputReady",true);set(service,"requestedRawState",RawPodInputController.STATE_NATIVE);
        ((ControllerServiceSession)field(service,"controllerSession")).beginStart();attach(PrivilegeBridge.Backend.ROOT);
    }
    @SuppressWarnings("unchecked") private void attach(PrivilegeBridge.Backend backend)throws Exception{
        Binder binder=new Binder();fakeBinder=binder;
        IPrivilegedService remote=(IPrivilegedService)Proxy.newProxyInstance(IPrivilegedService.class.getClassLoader(),new Class[]{IPrivilegedService.class},(p,m,a)->{
            if(m.getName().equals("asBinder"))return binder;
            if(m.getName().equals("restorePodWidgetDeck")){requests++;token=new int[]{(int)a[0],(int)a[1],(int)a[2]};return true;}
            if(m.getName().equals("finishWidgetStartupHandoff")){if((boolean)a[1]){commits++;if(commitHook!=null)commitHook.run();return commitAllowed;}
                lastCancelBinder=binder;cancels++;return false;}
            if(m.getName().equals("configurePodWidgetWifiStatus"))return null;
            throw new AssertionError("unexpected RPC: "+m.getName());
        });
        ((RemoteConnection<IPrivilegedService,PrivilegeBridge.Backend>)field(bridge,"connection")).attach(remote,backend);
        set(service,"privilegeConnectionIdentity",bridge.getConnectionIdentity());
    }
    private void begin(Host host)throws Exception{main(()->invoke("beginStandardWidgetHandoff",new Class[]{WidgetStartupHandoff.Host.class},host));drain();}
    private void result(int id,int page,int outcome)throws Exception{main(()->invoke("handleWidgetRestoreResult",new Class[]{int.class,int.class,int.class,int.class},id,WidgetRestoreReceipt.STANDARD,page,outcome));}
    private void drain()throws Exception{for(int i=0;i<2;i++){((ExecutorService)field(bridge,"inputExecutor")).submit(()->{}).get(10,TimeUnit.SECONDS);waitForIdleSync();}}
    private void cleanup()throws Exception{
        if(service!=null)((Handler)field(service,"main")).removeCallbacksAndMessages(null);
        if(bridge!=null){((RemoteConnection<?,?>)field(bridge,"connection")).detach();((Handler)field(bridge,"main")).removeCallbacksAndMessages(null);
            rikka.shizuku.Shizuku.removeBinderReceivedListener((rikka.shizuku.Shizuku.OnBinderReceivedListener)field(bridge,"binderReceivedListener"));
            rikka.shizuku.Shizuku.removeBinderDeadListener((rikka.shizuku.Shizuku.OnBinderDeadListener)field(bridge,"binderDeadListener"));
            rikka.shizuku.Shizuku.removeRequestPermissionResultListener((rikka.shizuku.Shizuku.OnRequestPermissionResultListener)field(bridge,"permissionListener"));
            for(String n:new String[]{"inputExecutor","bannerExecutor","wifiExecutor","rootBootExecutor","shizukuProviderExecutor"})((ExecutorService)field(bridge,n)).shutdownNow();}
        if(fixture!=null)for(String n:new String[]{"inair_os_toolkit",WidgetStartup.STORE,"boot_recovery_state"})fixture.getSharedPreferences(n,0).edit().clear().commit();
    }
    private void invoke(String name,Class<?>[] types,Object... args)throws Exception{Method m=ControlOverlayService.class.getDeclaredMethod(name,types);m.setAccessible(true);m.invoke(service,args);}
    private interface Work{void run()throws Exception;}
    private void main(Work work)throws Exception{AtomicReference<Throwable> error=new AtomicReference<>();runOnMainSync(()->{try{work.run();}catch(Throwable e){error.set(e);}});if(error.get()!=null)throw new AssertionError(error.get());}
    private static Object field(Object o,String n)throws Exception{Field f=o.getClass().getDeclaredField(n);f.setAccessible(true);return f.get(o);}
    private static void set(Object o,String n,Object v)throws Exception{Field f=o.getClass().getDeclaredField(n);f.setAccessible(true);f.set(o,v);}
    private void check(boolean value,String text){checks++;if(!value)throw new AssertionError(text);}
}
