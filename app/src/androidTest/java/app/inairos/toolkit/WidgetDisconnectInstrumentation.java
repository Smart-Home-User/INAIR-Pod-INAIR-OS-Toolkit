package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Fake Root/Shizuku Binders and isolated prefs only; no helper/input/power/permission start. */
public final class WidgetDisconnectInstrumentation extends Instrumentation {
    private Context fixture;
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
        check("1".equals(qemu)&&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),"Isolated emulator required");
        check(!rikka.shizuku.Shizuku.pingBinder(),"No real Shizuku");
        fixture=new ContextWrapper(getTargetContext()){
            @Override public Context getApplicationContext(){return this;}
            @Override public Context createDeviceProtectedStorageContext(){return this;}
            @Override public SharedPreferences getSharedPreferences(String name,int mode){return getBaseContext().getSharedPreferences("disconnect_fixture_"+name,mode);}
        };
        main(this::status);
        main(()->{
            PodWidgetWakeState reader=new PodWidgetWakeState(getTargetContext());
            check(Boolean.FALSE.equals(reader.externalConnected()),"Fresh emulator display inventory recognizes no physical external output");
        });
        for(PrivilegeBridge.Backend backend:new PrivilegeBridge.Backend[]{PrivilegeBridge.Backend.ROOT,PrivilegeBridge.Backend.SHIZUKU})route(backend);
        helperReply();
        result.putString("result","PASS: app disconnect/recovered-frame routing with fake Root/Shizuku, read-only fresh output inventory, actual null-input helper UID/owner/receipt/queue/Stop/image guards, disconnected boot and manual/sleep/expiry cancellation; both-font neutral footer/history; no real backend/input/power or credentials");finish(-1,result);
    }catch(Throwable error){result.putString("result","FAIL: "+error);finish(0,result);}}
    private void status()throws Exception{
        Context helper=new ContextWrapper(fixture){
            @Override public android.content.pm.ApplicationInfo getApplicationInfo(){var info=new android.content.pm.ApplicationInfo(super.getApplicationInfo());info.uid=0;return info;}
        };
        Method create=PodWidgetDeckActivity.class.getDeclaredMethod("createRenderView",Context.class,String[].class,String.class,PodWidgetDeckActivity.DeckState.class);create.setAccessible(true);
        Method width=PodWidgetDeckActivity.PodDeckView.class.getDeclaredMethod("textWidth",String.class,float.class,boolean.class);width.setAccessible(true);
        for(Context c:new Context[]{fixture,helper}){
            Object view=create.invoke(null,c,null,"",PodWidgetDeckActivity.DeckState.empty());
            for(boolean bound:new boolean[]{false,true})for(boolean content:new boolean[]{false,true}){
                String line=AndroidWidgetStatus.footer(bound,content);
                check(!line.contains("block")&&(float)width.invoke(view,line,11f,false)<270,"Neutral complete footer fits both fonts");
            }
        }
        check(AndroidWidgetStatus.HISTORY.contains("earlier"),"Historical warning remains clearly past tense");
    }
    private void route(PrivilegeBridge.Backend backend)throws Exception{
        AtomicReference<PrivilegeBridge> ref=new AtomicReference<>();AtomicReference<ControlOverlayService> hostRef=new AtomicReference<>();
        CopyOnWriteArrayList<Boolean> events=new CopyOnWriteArrayList<>();CopyOnWriteArrayList<byte[]> frames=new CopyOnWriteArrayList<>();
        CopyOnWriteArrayList<byte[]> recoveredFrames=new CopyOnWriteArrayList<>();int[] readyCalls={0};
        main(()->{
            fixture.getSharedPreferences("inair_os_toolkit",0).edit().clear().commit();AppPreferences.setControllerRequested(fixture,true);
            var constructor=PrivilegeBridge.class.getDeclaredConstructor(Context.class);constructor.setAccessible(true);
            PrivilegeBridge bridge=constructor.newInstance(fixture);ref.set(bridge);Binder binder=new Binder();
            IPrivilegedService remote=(IPrivilegedService)Proxy.newProxyInstance(IPrivilegedService.class.getClassLoader(),new Class<?>[]{IPrivilegedService.class},(proxy,method,args)->{
                if(method.getName().equals("asBinder"))return binder;
                if(method.getName().equals("notifyWidgetDisplayConnection")){events.add((boolean)args[0]);frames.add(args[3]==null?new byte[0]:(byte[])args[3]);return null;}
                if(method.getName().equals("configurePodWidgetWifiStatus"))return null;
                if(method.getName().equals("setPodSetupWaitShown")){
                    check((long)args[0]==0L && (long)args[1]==0L,"No setup token in fixture");return null;
                }
                if(method.getName().equals("reconcileWidgetDisconnectRecovery")){check(WidgetDisconnectPolicy.fresh((long)args[0],SystemClock.elapsedRealtime()),"Fresh owner-ready handshake");readyCalls[0]++;return null;}
                if(method.getName().equals("completeWidgetDisconnectRecovery")){check((long)args[0]>0&&(long)args[1]>SystemClock.elapsedRealtime(),"Fresh typed recovery receipt");recoveredFrames.add((byte[])args[2]);return null;}
                throw new AssertionError("Unexpected backend operation: "+method.getName());
            });
            ((RemoteConnection<IPrivilegedService,PrivilegeBridge.Backend>)field(bridge,"connection")).attach(remote,backend);
            ControlOverlayService host=new ControlOverlayService();hostRef.set(host);
            Method attach=ContextWrapper.class.getDeclaredMethod("attachBaseContext",Context.class);attach.setAccessible(true);attach.invoke(host,fixture);
            set(host,"privilege",bridge);set(host,"requestedRawState",RawPodInputController.STATE_NATIVE);
            ((ControllerServiceSession)field(host,"controllerSession")).beginStart();
            relay(host,false);
        });
        ExecutorService worker=(ExecutorService)field(ref.get(),"inputExecutor");
        try{
            drain(worker);check(events.size()==1&&!events.get(0)&&frames.get(0).length>0,"Fresh disconnect frame crosses actual bridge: "+backend);
            android.graphics.Bitmap bitmap=android.graphics.BitmapFactory.decodeByteArray(frames.get(0),0,frames.get(0).length);
            check(bitmap!=null&&bitmap.getWidth()==416&&bitmap.getHeight()==WidgetPages.SHEET_HEIGHT,"Fresh complete widget image, not cached blank");bitmap.recycle();
            main(()->relay(hostRef.get(),true));drain(worker);check(events.size()==2&&events.get(1)&&frames.get(1).length==0,"Connection signal only cancels, never renders/opens");
            CountDownLatch block=new CountDownLatch(1),entered=new CountDownLatch(1);
            worker.execute(()->{entered.countDown();try{block.await(5,TimeUnit.SECONDS);}catch(InterruptedException ignored){}});check(entered.await(2,TimeUnit.SECONDS),"Queued fixture entered");
            main(()->{relay(hostRef.get(),false);invoke(hostRef.get(),"cancelBootWidgetRequest");});block.countDown();drain(worker);
            check(events.size()==2,"Manual/sleep/Stop-generation cancellation skips queued frame");
            main(()->{ControlOverlayService host=hostRef.get();set(host,"requestedRawState",RawPodInputController.STATE_ACTIVE);relay(host,false);
                set(host,"requestedRawState",RawPodInputController.STATE_NATIVE);((ControllerServiceSession)field(host,"controllerSession")).beginStop();relay(host,false);});
            drain(worker);check(events.size()==2,"Custom and stopped service never send open");
            ref.get().notifyWidgetDisplayConnection(false,SystemClock.elapsedRealtime()-4001,SystemClock.elapsedRealtime()+1000,new byte[]{1},()->true);
            drain(worker);check(events.size()==2,"Expired queue cannot enter helper");
            main(()->{
                ControlOverlayService host=hostRef.get();((ControllerServiceSession)field(host,"controllerSession")).beginStart();
                set(host,"controllerInputReady",true);set(host,"requestedRawState",RawPodInputController.STATE_NATIVE);
                ref.get().reconcileWidgetDisconnectRecovery();reply(host,11,SystemClock.elapsedRealtime()+4000);
            });drain(worker);
            check(readyCalls[0]==1&&recoveredFrames.size()==1,"Fresh recovered-owner artwork uses selected bridge only: "+backend);
            bitmap=android.graphics.BitmapFactory.decodeByteArray(recoveredFrames.get(0),0,recoveredFrames.get(0).length);
            check(bitmap!=null&&bitmap.getWidth()==416&&bitmap.getHeight()==WidgetPages.SHEET_HEIGHT,"Recovery supplies complete newly rendered sheet");bitmap.recycle();
            main(()->{ControlOverlayService host=hostRef.get();set(host,"externalDisplayConnected",true);reply(host,12,SystemClock.elapsedRealtime()+4000);
                set(host,"externalDisplayConnected",false);set(host,"controllerInputReady",false);reply(host,13,SystemClock.elapsedRealtime()+4000);
                set(host,"controllerInputReady",true);reply(host,14,SystemClock.elapsedRealtime()-1);reply(host,15,SystemClock.elapsedRealtime()+5000);});
            drain(worker);check(recoveredFrames.size()==1,"Connected/not-ready/expired/unbounded recovery requests never send artwork");
            CountDownLatch recoveryBlock=new CountDownLatch(1),recoveryEntered=new CountDownLatch(1);
            worker.execute(()->{recoveryEntered.countDown();try{recoveryBlock.await(5,TimeUnit.SECONDS);}catch(InterruptedException ignored){}});
            check(recoveryEntered.await(2,TimeUnit.SECONDS),"Recovery queue held");
            main(()->{reply(hostRef.get(),16,SystemClock.elapsedRealtime()+4000);invoke(hostRef.get(),"cancelBootWidgetRequest");});recoveryBlock.countDown();drain(worker);
            check(recoveredFrames.size()==1,"Manual/sleep/Stop boundary invalidates queued recovered frame");
            main(()->{
                ControlOverlayService host=hostRef.get();
                set(host,"widgetDropAt",SystemClock.elapsedRealtime()-2600L);
                set(host,"controllerInputReady",false);
                invoke(host,"relayWidgetDropIfLasted");
                check((long)field(host,"widgetDropAt")>0,"Keep a genuine drop while input restarts");
                set(host,"controllerInputReady",true);
                invoke(host,"relayWidgetDropIfLasted");
                invoke(host,"relayWidgetDropIfLasted");
                check((long)field(host,"widgetDropAt")==-1,"One delivery consumed the drop");
            });
            drain(worker);check(events.size()==3&&!events.get(2),"One late delivery after readiness");
        }finally{main(()->{
            ControlOverlayService host=hostRef.get();((Handler)field(host,"main")).removeCallbacksAndMessages(null);
            PrivilegeBridge bridge=ref.get();((RemoteConnection<?,?>)field(bridge,"connection")).detach();((Handler)field(bridge,"main")).removeCallbacksAndMessages(null);
            rikka.shizuku.Shizuku.removeBinderReceivedListener((rikka.shizuku.Shizuku.OnBinderReceivedListener)field(bridge,"binderReceivedListener"));
            rikka.shizuku.Shizuku.removeBinderDeadListener((rikka.shizuku.Shizuku.OnBinderDeadListener)field(bridge,"binderDeadListener"));
            rikka.shizuku.Shizuku.removeRequestPermissionResultListener((rikka.shizuku.Shizuku.OnRequestPermissionResultListener)field(bridge,"permissionListener"));
            for(String name:new String[]{"inputExecutor","bannerExecutor","wifiExecutor","rootBootExecutor","shizukuProviderExecutor"})((ExecutorService)field(bridge,name)).shutdownNow();
            fixture.getSharedPreferences("inair_os_toolkit",0).edit().clear().commit();
        });}
    }
    /** Null-context construction cannot open raw input or start helper observers. */
    private void helperReply()throws Exception{
        AtomicReference<PrivilegedUserService> helperRef=new AtomicReference<>();int[] opens={0};
        main(()->{
            PrivilegedUserService helper=new PrivilegedUserService();helperRef.set(helper);
            set(helper,"context",fixture);set(helper,"controllerEnabled",true);set(helper,"desiredRawState",RawPodInputController.STATE_NATIVE);
            var reader=new PodWidgetWakeState(fixture);check(reader.awakeUnlocked(),"Emulator naturally awake/unlocked for helper fixture");
            set(helper,"widgetDisconnectScreen",reader);set(helper,"widgetDisconnectOwnerReady",true);
            IGestureEventCallback callback=(IGestureEventCallback)Proxy.newProxyInstance(IGestureEventCallback.class.getClassLoader(),new Class<?>[]{IGestureEventCallback.class},
                    (proxy,method,args)->{if(method.getName().equals("asBinder"))return new Binder();throw new AssertionError("Unexpected helper callback");});
            set(helper,"gestureCallback",callback);set(helper,"widgetDisconnectFrameOwner",callback);
            WidgetDisconnectMonitor monitor=new WidgetDisconnectMonitor((Handler)field(helper,"main"),new WidgetDisconnectMonitor.Host(){
                public boolean allowed(){return true;}public boolean ready(){return true;}public boolean awakeUnlocked(){return true;}
                public boolean restore(){opens[0]++;return true;}
            });monitor.start();set(helper,"widgetDisconnectMonitor",monitor);
            check(field(helper,"rawInput")==null,"No raw input instantiated by fixture");
        });
        PrivilegedUserService helper=helperRef.get();WidgetDisconnectMonitor monitor=(WidgetDisconnectMonitor)field(helper,"widgetDisconnectMonitor");
        byte[] image;android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(416,WidgetPages.SHEET_HEIGHT,android.graphics.Bitmap.Config.ARGB_8888);
        java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,bytes);bitmap.recycle();image=bytes.toByteArray();
        try{
            long id=arm(monitor),until=monitor.missed.deadline();helper.completeWidgetDisconnectRecovery(id+1,until,image);waitForIdleSync();
            check(!frameLoaded(helper)&&!monitor.pending(),"Wrong receipt cannot load/open");
            long current=id,currentUntil=until;main(()->{helper.completeWidgetDisconnectRecovery(current,currentUntil,image);monitor.cancel();});waitForIdleSync();
            check(!frameLoaded(helper)&&!monitor.pending(),"Manual/cancellation generation wins over queued Binder reply");
            id=arm(monitor);until=monitor.missed.deadline();set(helper,"controllerEnabled",false);helper.completeWidgetDisconnectRecovery(id,until,image);waitForIdleSync();
            check(!frameLoaded(helper)&&!monitor.pending(),"Stop rejects pending fresh reply");set(helper,"controllerEnabled",true);
            id=arm(monitor);until=monitor.missed.deadline();helper.completeWidgetDisconnectRecovery(id,until,new byte[]{1});waitForIdleSync();
            check(!frameLoaded(helper)&&!monitor.missed.candidate(),"Invalid new frame cannot reuse cache");
            Context wrongUid=new ContextWrapper(fixture){@Override public android.content.pm.ApplicationInfo getApplicationInfo(){var info=new android.content.pm.ApplicationInfo(super.getApplicationInfo());info.uid++;return info;}};
            id=arm(monitor);until=monitor.missed.deadline();set(helper,"context",wrongUid);helper.completeWidgetDisconnectRecovery(id,until,image);waitForIdleSync();
            check(!frameLoaded(helper),"Only actual app UID may answer");set(helper,"context",fixture);
            helper.completeWidgetDisconnectRecovery(id,until,image);waitForIdleSync();
            check(frameLoaded(helper)&&monitor.pending()&&monitor.recovered(),"Matching live owner loads fresh frame and arms recovered route");
            main(()->invoke(monitor,"attempt"));check(opens[0]==1&&!monitor.missed.candidate(),"One recovered host attempt, receipt consumed");
            helper.completeWidgetDisconnectRecovery(id,until,image);waitForIdleSync();check(opens[0]==1&&!monitor.pending(),"Duplicate cannot replay");
        }finally{main(()->{monitor.stop();((Handler)field(helper,"main")).removeCallbacksAndMessages(null);
            android.graphics.Bitmap sheet=(android.graphics.Bitmap)field(helper,"podWidgetDeckSheet");if(sheet!=null)sheet.recycle();set(helper,"podWidgetDeckSheet",null);set(helper,"podWidgetDeckSheetPng",null);});}
    }
    private static long arm(WidgetDisconnectMonitor monitor){long now=SystemClock.elapsedRealtime();monitor.missed.connected();monitor.missed.ownerLost(now-1000);
        monitor.missed.reconcile(false,true,now-900);return monitor.missed.request(now);}
    private static void relay(ControlOverlayService host,boolean connected)throws Exception{Method m=host.getClass().getDeclaredMethod("relayWidgetDisplayConnection",boolean.class);m.setAccessible(true);m.invoke(host,connected);}
    private static void reply(ControlOverlayService host,long request,long until)throws Exception{Method m=host.getClass().getDeclaredMethod("replyMissedWidgetDisconnect",long.class,long.class);m.setAccessible(true);m.invoke(host,request,until);}
    private void drain(ExecutorService worker)throws Exception{worker.submit(()->{}).get(10,TimeUnit.SECONDS);waitForIdleSync();}
    private interface Work{void run()throws Exception;}
    private void main(Work work)throws Exception{AtomicReference<Throwable> error=new AtomicReference<>();runOnMainSync(()->{try{work.run();}catch(Throwable e){error.set(e);}});if(error.get()!=null)throw new AssertionError(error.get());}
    private static Object field(Object v,String name)throws Exception{Field f=v.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(v);}
    /** A frame was loaded: decoded, or kept compressed while the widgets are closed. */
    private static boolean frameLoaded(PrivilegedUserService helper)throws Exception{return field(helper,"podWidgetDeckSheet")!=null||field(helper,"podWidgetDeckSheetPng")!=null;}
    private static void set(Object v,String name,Object value)throws Exception{Field f=v.getClass().getDeclaredField(name);f.setAccessible(true);f.set(v,value);}
    private static void invoke(Object v,String name)throws Exception{Method m=v.getClass().getDeclaredMethod(name);m.setAccessible(true);m.invoke(v);}
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
}
