package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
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
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Isolated receipt/fake-backend tests. Never starts a service, root, Shizuku or input readers. */
public final class WidgetPageResumeInstrumentation extends Instrumentation {
    private String phase;
    private final java.util.concurrent.atomic.AtomicInteger sessionReads=new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicInteger timelineWrites=new java.util.concurrent.atomic.AtomicInteger();
    private String refreshCounts;
    @Override public void onCreate(Bundle args){super.onCreate(args);phase=args==null?null:args.getString("phase");start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
        check("1".equals(qemu)&&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),"Isolated emulator required");
        check(!rikka.shizuku.Shizuku.pingBinder(),"No real Shizuku for fake-backend test");
        Context fixture=new ContextWrapper(getTargetContext()){
            @Override public Context getApplicationContext(){return this;}
            @Override public Context createDeviceProtectedStorageContext(){return this;}
            @Override public SharedPreferences getSharedPreferences(String name,int mode){return getBaseContext().getSharedPreferences("page_resume_fixture_"+name,mode);}
        };
        if("seed-update".equals(phase)||"verify-update".equals(phase)){
            main(()->apkReplacement(fixture,"seed-update".equals(phase)));
            result.putString("result","PASS: "+phase+" uses real package-update metadata and isolated persistent page receipt; no service start");finish(-1,result);return;
        }
        if("media-reads".equals(phase)||"battery-reads".equals(phase)||"bluetooth-frames".equals(phase)){
            servicePath(fixture,PrivilegeBridge.Backend.SHIZUKU,0);
            result.putString("result","PASS: "+refreshCounts);
            finish(-1,result);return;
        }
        if("redraw".equals(phase)){
            servicePath(fixture,PrivilegeBridge.Backend.SHIZUKU,0);
            result.putString("result","PASS: overlap, current page, minute change, page handoff, wake and close ownership");
            finish(-1,result);return;
        }
        main(()->receipts(fixture));
        for(PrivilegeBridge.Backend backend:new PrivilegeBridge.Backend[]{PrivilegeBridge.Backend.ROOT,PrivilegeBridge.Backend.SHIZUKU})
            for(int outcome:new int[]{WidgetRestoreReceipt.OPENED,WidgetRestoreReceipt.ALREADY_VISIBLE})servicePath(fixture,backend,outcome);
        main(()->fixture.getSharedPreferences(WidgetPageResumeStore.FILE,0).edit().clear().commit());
        result.putString("result","PASS: durable last-page/visibility receipts, update-only preparation and bounded cancellation, actual service fake Root/Shizuku routing with typed automatic/manual-win results, wrong-page/origin/duplicate rejection, queue is not completion and preferred-wake policy; no hardware/backend mutation");finish(-1,result);
    }catch(Throwable error){result.putString("result","FAIL: "+error);finish(0,result);}}
    private void apkReplacement(Context c,boolean seed)throws Exception{
        check(new PodWidgetWakeState(c).awakeUnlocked(),"Awake unlocked emulator for APK replacement");
        SharedPreferences receipt=c.getSharedPreferences(WidgetPageResumeStore.FILE,0);
        WidgetPageResumeStore store=new WidgetPageResumeStore(c);
        if(seed){
            receipt.edit().clear().commit();AppPreferences.setControllerRequested(c,true);
            AppPreferences.setPreferredHomeWidget(c,AppPreferences.WidgetPage.SENSORS);
            // The fixture immediately replaces the APK. Flush the isolated preferences
            // written with apply() before instrumentation can kill its own process.
            check(c.getSharedPreferences("inair_os_toolkit",0).edit().commit()
                    && AppPreferences.isControllerRequested(c),"Persist fixture controller choice");
            WidgetPageResumeStore.prepare(c);store.visibility(true,false,BootRecoveryCoordinator.boot(c));store.page(2);
            check(!store.pending(),"Initial real metadata is baseline only");
        }else{
            long previous=receipt.getLong("seen_update",-1),current=c.getPackageManager().getPackageInfo(c.getPackageName(),0).lastUpdateTime;
            boolean visible=receipt.getBoolean("visible",false);int page=receipt.getInt("page",-1),savedBoot=receipt.getInt("visible_boot",-1);
            WidgetPageResumeStore.prepare(c);check(store.pending()&&store.pendingPage()==2,"Actual data-preserving APK replacement keeps prior page: stampChanged="+(previous!=current)
                    +" visible="+visible+" page="+page+" sameBoot="+(savedBoot==BootRecoveryCoordinator.boot(c))+" requested="+AppPreferences.isControllerRequested(c));
            check(WidgetPageResumePolicy.page(false,store.pendingPage(),3,WidgetPages.defaultOrder())==2,"Update ignores preferred page");
            check(WidgetPageResumePolicy.page(true,store.pendingPage(),3,WidgetPages.defaultOrder())==3,"Wake uses preferred page");
            receipt.edit().clear().commit();c.getSharedPreferences("inair_os_toolkit",0).edit().clear().commit();
        }
    }
    private void receipts(Context c){
        SharedPreferences prefs=c.getSharedPreferences(WidgetPageResumeStore.FILE,0);prefs.edit().clear().commit();
        WidgetPageResumeStore store=new WidgetPageResumeStore(c);
        store.prepare(10,3,100,true,true);check(!store.pending(),"First installation establishes baseline only");
        store.visibility(true,false,3);store.page(WidgetPages.DEBUGGING);store.prepare(11,3,200,true,true);
        check(store.pending()&&store.pendingPage()==WidgetPages.POD_SETTINGS,"Update restores the Pod Settings group for Debugging");
        store=new WidgetPageResumeStore(c);store.prepare(11,3,300,true,true);
        check(store.pending()&&store.pendingPage()==WidgetPages.POD_SETTINGS,"New store/process and duplicate update retain receipt");
        check(store.action(3,200+WidgetPageResumePolicy.WINDOW_MS,true,true,false,true,true,true)==WidgetPageResumePolicy.Action.CANCEL,"Duplicate does not extend expiration");
        for(int i=0;i<3;i++)check(store.claim(),"Bounded attempt admitted");
        check(!new WidgetPageResumeStore(c).claim(),"Recreation cannot renew attempts");
        store.visibility(true,false,3);store.page(2);check(!store.pending(),"Confirmed visibility completes request");
        store.visibility(false,false,3);store.prepare(12,3,400,true,true);check(!store.pending(),"Closed stays closed");
        store.visibility(true,true,3);store.page(4);store.prepare(13,3,500,true,true);check(!store.pending(),"External preview cannot become Pod restore");
        store.visibility(true,false,3);store.page(5);store.prepare(14,4,600,true,true);check(!store.pending(),"Boot change consumes old receipt");
        store.visibility(true,false,4);store.page(8);store.prepare(15,4,700,true,false);check(!store.pending(),"Sleeping update stays dormant");
        store.visibility(true,false,4);store.prepare(16,4,800,false,true);check(!store.pending(),"Stop wins over update");
        store.visibility(true,false,4);store.prepare(17,4,900,true,true);check(store.pending(),"Another genuine update");
        store.dismiss();check(!store.pending(),"Manual dismissal/sleep/stop consumes pending request");
        store.prepare(17,4,1000,true,true);check(!store.pending(),"Late process retry cannot reopen dismissed deck");
        store.visibility(true,false,4);store.page(99);store.prepare(18,4,1100,true,true);
        check(store.pendingPage()==8,"Invalid callback cannot corrupt saved page");
        store.complete();
    }
    private void servicePath(Context c,PrivilegeBridge.Backend backend,int outcome)throws Exception{
        AtomicReference<PrivilegeBridge> bridgeRef=new AtomicReference<>();AtomicReference<ControlOverlayService> hostRef=new AtomicReference<>();
        CopyOnWriteArrayList<Integer> pages=new CopyOnWriteArrayList<>();
        AtomicReference<int[]> request=new AtomicReference<>();
        boolean redraw="redraw".equals(phase)||"bluetooth-frames".equals(phase)||"battery-reads".equals(phase)||"media-reads".equals(phase);
        CopyOnWriteArrayList<Integer> frames=new CopyOnWriteArrayList<>();
        int boot=BootRecoveryCoordinator.boot(c);check(boot>=0,"Known emulator boot");
        check(new PodWidgetWakeState(c).awakeUnlocked(),"Awake unlocked isolated emulator required");
        main(()->{
            c.getSharedPreferences("inair_os_toolkit",0).edit().clear().commit();
            c.getSharedPreferences("boot_recovery_state",0).edit().clear().commit();
            c.getSharedPreferences(WidgetPageResumeStore.FILE,0).edit().clear().commit();
            AppPreferences.setControllerRequested(c,true);AppPreferences.setPreferredHomeWidget(c,AppPreferences.WidgetPage.SENSORS);
            java.lang.reflect.Constructor<PrivilegeBridge> ctor=PrivilegeBridge.class.getDeclaredConstructor(Context.class);ctor.setAccessible(true);
            PrivilegeBridge bridge=ctor.newInstance(c);bridgeRef.set(bridge);
            Binder binder=new Binder();
            IPrivilegedService remote=(IPrivilegedService)Proxy.newProxyInstance(IPrivilegedService.class.getClassLoader(),new Class<?>[]{IPrivilegedService.class},(proxy,method,args)->{
                if(method.getName().equals("asBinder"))return binder;
                if(redraw){
                    switch(method.getName()){
                        case "getHelperVersion":return BuildConfig.VERSION_CODE;
                        case "configurePodBluetooth":case "configurePodBluetoothUi":
                            check(Boolean.FALSE.equals(args[3]),"Bluetooth stays inactive");return null;
                        case "getMediaStateForWidget":sessionReads.incrementAndGet();return new String[0];
                        case "setPodWidgetToolModes":return true;
                        case "updatePodMediaTimeline":timelineWrites.incrementAndGet();return null;
                        case "updatePodWidgetDeck":frames.add(-1);return true;
                        case "updatePodWidgetDeckPage":
                            if(batteryProbe!=null||"bluetooth-frames".equals(phase))lastUtilityFrame=(byte[])args[1];
                            frames.add((int)args[0]);return true;
                    }
                }
                if(method.getName().equals("restorePodWidgetDeck")){
                    pages.add((int)args[2]);request.set(new int[]{(int)args[0],(int)args[1],(int)args[2]});return true;
                }
                if(method.getName().equals("configurePodWidgetWifiStatus"))return null;
                if(method.getName().equals("setPodSetupWaitShown")){
                    check(args.length==2 && (long)args[0]==0 && (long)args[1]==0,"No setup request on synthetic restore");
                    return null;
                }
                throw new AssertionError("Unexpected backend operation: "+method.getName());
            });
            ((RemoteConnection<IPrivilegedService,PrivilegeBridge.Backend>)field(bridge,"connection")).attach(remote,backend);
            ControlOverlayService host=new ControlOverlayService();hostRef.set(host);
            bridge.addGestureListener(new PrivilegeBridge.GestureListener(){
                public void onModeChanged(String m,String h,int d){}
                public void onNativeTrackpad(int d){}
                public void onControllerStopped(){}
                public void onPodWidgetRestoreResult(int id,int origin,int page,int result){
                    try{
                        Method callback=ControlOverlayService.class.getDeclaredMethod("handleWidgetRestoreResult",int.class,int.class,int.class,int.class);
                        callback.setAccessible(true);callback.invoke(host,id,origin,page,result);
                    }catch(Exception error){throw new AssertionError(error);}
                }
            });
            Method attach=ContextWrapper.class.getDeclaredMethod("attachBaseContext",Context.class);attach.setAccessible(true);if("battery-reads".equals(phase))batteryProbe=new BatteryProbe(c);
            attach.invoke(host,batteryProbe==null?c:batteryProbe);
            WidgetPageResumeStore store=new WidgetPageResumeStore(c);store.prepare(100,boot,SystemClock.elapsedRealtime(),true,true);
            store.visibility(true,false,boot);store.page(WidgetPages.DEBUGGING);store.prepare(101,boot,SystemClock.elapsedRealtime(),true,true);
            set(host,"privilege",bridge);set(host,"widgetPageResume",store);set(host,"controllerInputReady",true);
            set(host,"requestedRawState",RawPodInputController.STATE_NATIVE);
            ((ControllerServiceSession)field(host,"controllerSession")).beginStart();
            PodWidgetWakeState state=new PodWidgetWakeState(host);
            check(store.pending(),"Fixture armed before service routing");
            WidgetPageResumePolicy.Action gate=store.action(BootRecoveryCoordinator.boot(host),SystemClock.elapsedRealtime(),
                    AppPreferences.isControllerRequested(host),AppPreferences.isWidgetDeckEnabled(host),ExternalDisplayMonitor.isExternalOrMiracastActive(host),
                    state.awake(),state.unlocked(),bridge.isConnected());
            check(gate==WidgetPageResumePolicy.Action.OPEN,"Fixture service gate="+gate+" requested="+AppPreferences.isControllerRequested(host)
                    +" widgets="+AppPreferences.isWidgetDeckEnabled(host)+" boot="+BootRecoveryCoordinator.boot(host)+" external="+ExternalDisplayMonitor.isExternalOrMiracastActive(host)
                    +" awake="+state.awake()+" unlocked="+state.unlocked()+" connected="+bridge.isConnected());
            if(redraw){
                set(host,"podWidgetDeckVisible",true);
                set(host,"podWidgetPage",0);
                set(host,"podWidgetDeckOpenedWithExternal",true);
            }else invoke(host,"restoreBootWidgets");
        });
        try{
            ExecutorService worker=(ExecutorService)field(bridgeRef.get(),"inputExecutor");worker.submit(()->{}).get(10,TimeUnit.SECONDS);waitForIdleSync();
            if(redraw){
                if("bluetooth-frames".equals(phase))bluetoothFrames(hostRef.get(),worker,frames);
                else if("battery-reads".equals(phase))batteryReads(hostRef.get(),worker,frames);
                else if("media-reads".equals(phase))mediaReads(hostRef.get(),worker,frames);
                else redraws(hostRef.get(),worker,frames);
                return;
            }
            WidgetPageResumeStore receipt=(WidgetPageResumeStore)field(hostRef.get(),"widgetPageResume");
            PodWidgetWakeState screen=new PodWidgetWakeState(c);
            check(pages.equals(java.util.List.of(WidgetPages.POD_SETTINGS)),"Actual service restores last page, not preferred: "+backend+" pages="+pages
                    +" pending="+receipt.pending()+" action="+receipt.action(boot,SystemClock.elapsedRealtime(),AppPreferences.isControllerRequested(c),
                    AppPreferences.isWidgetDeckEnabled(c),ExternalDisplayMonitor.isExternalOrMiracastActive(c),screen.awake(),screen.unlocked(),bridgeRef.get().isConnected()));
            check(receipt.pending(),"Queue acceptance alone cannot complete restore");
            int[] token=request.get();check(token[1]==WidgetRestoreReceipt.UPDATE,"Explicit update origin");
            IGestureEventCallback callback=(IGestureEventCallback)field(bridgeRef.get(),"gestureCallback");
            callback.onPodWidgetRestoreResult(token[0],token[1],0,WidgetRestoreReceipt.OPENED);waitForIdleSync();
            check(receipt.pending(),"Wrong page cannot complete actual service request");
            callback.onPodWidgetRestoreResult(token[0],token[1],WidgetPages.DEBUGGING,WidgetRestoreReceipt.OPENED);waitForIdleSync();
            check(receipt.pending(),"Child cannot acknowledge a request for its parent");
            callback.onPodWidgetRestoreResult(token[0],WidgetRestoreReceipt.BOOT,WidgetPages.POD_SETTINGS,WidgetRestoreReceipt.OPENED);waitForIdleSync();
            check(receipt.pending(),"Boot result cannot certify an update");
            callback.onPodWidgetRestoreResult(token[0],token[1],WidgetPages.POD_SETTINGS,outcome);waitForIdleSync();
            check(!receipt.pending(),"Typed surface result completes actual service request");
            callback.onPodWidgetRestoreResult(token[0],token[1],WidgetPages.POD_SETTINGS,WidgetRestoreReceipt.OPENED);waitForIdleSync();
            main(()->{
                ControlOverlayService host=hostRef.get();WidgetPageResumeStore store=(WidgetPageResumeStore)field(host,"widgetPageResume");
                store.dismiss();invoke(host,"restoreBootWidgets");
                check(!((Handler)field(host,"main")).hasCallbacks((Runnable)field(host,"restoreBootWidgetsAction")),"Dismissal cannot retain delayed retry");
            });
            worker.submit(()->{}).get(10,TimeUnit.SECONDS);check(pages.size()==1,"No replay after close");
        }finally{
            main(()->{
                ((Handler)field(hostRef.get(),"main")).removeCallbacksAndMessages(null);
                PrivilegeBridge bridge=bridgeRef.get();((RemoteConnection<?,?>)field(bridge,"connection")).detach();
                ((Handler)field(bridge,"main")).removeCallbacksAndMessages(null);
                rikka.shizuku.Shizuku.removeBinderReceivedListener((rikka.shizuku.Shizuku.OnBinderReceivedListener)field(bridge,"binderReceivedListener"));
                rikka.shizuku.Shizuku.removeBinderDeadListener((rikka.shizuku.Shizuku.OnBinderDeadListener)field(bridge,"binderDeadListener"));
                rikka.shizuku.Shizuku.removeRequestPermissionResultListener((rikka.shizuku.Shizuku.OnRequestPermissionResultListener)field(bridge,"permissionListener"));
                for(String name:new String[]{"inputExecutor","bannerExecutor","wifiExecutor","rootBootExecutor","shizukuProviderExecutor"})((ExecutorService)field(bridge,name)).shutdownNow();
                c.getSharedPreferences(WidgetPageResumeStore.FILE,0).edit().clear().commit();
                c.getSharedPreferences("inair_os_toolkit",0).edit().clear().commit();
                c.getSharedPreferences("boot_recovery_state",0).edit().clear().commit();
            });
        }
    }
    private interface Throwing{void run()throws Exception;}
    private void main(Throwing work)throws Exception{AtomicReference<Throwable> error=new AtomicReference<>();runOnMainSync(()->{try{work.run();}catch(Throwable failure){error.set(failure);}});if(error.get()!=null)throw new AssertionError(error.get());}
    /** Count frames that ask the real controller for its presentation. Deny radio access throughout. */
    private static final class BluetoothProbe extends ContextWrapper {
        int presentationChecks;
        BluetoothProbe(Context base){super(base);}
        @Override public Context getApplicationContext(){return this;}
        @Override public int checkSelfPermission(String permission){
            if(android.Manifest.permission.BLUETOOTH_CONNECT.equals(permission)
                    ||android.Manifest.permission.BLUETOOTH_ADVERTISE.equals(permission)
                    ||android.Manifest.permission.BLUETOOTH_SCAN.equals(permission)){
                if(android.os.Looper.myLooper()==android.os.Looper.getMainLooper()){
                    for(StackTraceElement caller:Thread.currentThread().getStackTrace()){
                        if(caller.getClassName().equals(BluetoothMouseController.class.getName())
                                &&caller.getMethodName().equals("uiState")){
                            presentationChecks++;
                            break;
                        }
                    }
                }
                return android.content.pm.PackageManager.PERMISSION_DENIED;
            }
            return super.checkSelfPermission(permission);
        }
    }
    private void bluetoothFrames(ControlOverlayService host,ExecutorService worker,CopyOnWriteArrayList<Integer> frames)throws Exception{
        Runnable draw=(Runnable)field(host,"refreshPodWidgetDeckAction");
        Handler handler=(Handler)field(host,"main");
        BluetoothProbe probe=new BluetoothProbe(host.getApplicationContext());
        AtomicReference<BluetoothMouseController> controller=new AtomicReference<>();
        main(()->{
            check(Build.VERSION.SDK_INT>=31,"Bluetooth permission probe needs Android 12+");
            controller.set(new BluetoothMouseController(probe,new BluetoothMouseController.Host(){
                public void changed(){}
                public void settings(boolean guide){throw new AssertionError("No settings expected");}
                public boolean prepareConnection(){throw new AssertionError("No connection expected");}
            }));
            set(host,"podBluetooth",controller.get());
            set(host,"podWidgetDeckOpenedWithExternal",false);
            set(host,"podWidgetPage",3);
        });
        try{
            int hidden=0,required=0;
            for(int mode:new int[]{3,2}){
                main(()->{set(host,"podSensorMode",mode);invoke(host,"cancelPodWidgetRefresh");});
                for(int i=0;i<6;i++){
                    int before=probe.presentationChecks;
                    utilityTick(draw,handler,worker,frames);
                    if(probe.presentationChecks>before)hidden++;
                }
            }
            main(()->{invoke(host,"cancelPodWidgetRefresh");set(host,"podSensorMode",0);});
            for(int page:new int[]{0,AppPreferences.WidgetPage.QR.id,AppPreferences.WidgetPage.SKETCHPAD.id,
                    WidgetPages.REMOTE_CONTROLS,RemoteControlsLayout.MEDIA_PAGE}){
                int before=probe.presentationChecks;
                refresh(host,worker,frames,handler,draw,page,false,false);
                if(probe.presentationChecks>before)hidden++;
            }
            int before=probe.presentationChecks;
            refresh(host,worker,frames,handler,draw,0,true,false);
            if(probe.presentationChecks>before)required++;
            before=probe.presentationChecks;
            main(()->{
                Method m=ControlOverlayService.class.getDeclaredMethod("snapshotPodDeckState",boolean.class);
                m.setAccessible(true);
                PodWidgetDeckActivity.DeckState page=(PodWidgetDeckActivity.DeckState)m.invoke(host,false);
                check("Permission needed".equals(page.bluetooth.status),"Bluetooth page must show current permission state");
                check(!controller.get().isVisible()&&field(host,"podBluetooth")==controller.get(),"Controller lifetime");
            });
            if(probe.presentationChecks>before)required++;
            refreshCounts="17 other frames, "+hidden+" Bluetooth presentations, "+required+" required presentations";
            check(required==2&&hidden==0,refreshCounts);
        }finally{
            main(()->{
                invoke(host,"cancelPodWidgetRefresh");
                set(host,"podBluetooth",null);
                controller.get().close();
            });
        }
    }
    // Delegate to Android on the disposable emulator. Keep unrelated actions out of these counts.
    private static final class BatteryProbe extends ContextWrapper {
        int reads, subscriptions, removals;
        BroadcastReceiver active;
        boolean reject, missing;
        BatteryProbe(Context base){super(base);}
        @Override public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter){
            if(!filter.hasAction(Intent.ACTION_BATTERY_CHANGED)){
                check(receiver==null,"Unexpected non-battery subscription during Utilities probe");
                return super.registerReceiver(null,filter);
            }
            check(filter.countActions()==1,"Only the system battery action");
            if(receiver==null){
                reads++;
                if(missing)return null;
            }else{
                if(reject)throw new SecurityException("Registration unavailable in fixture");
                check(active==null,"Overlapping battery receivers");
                subscriptions++;
                active=receiver;
            }
            // Only the protected system action is admitted in this fixture.
            return super.registerReceiver(receiver,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        }
        @Override public void unregisterReceiver(BroadcastReceiver receiver){
            if(receiver==active){removals++;active=null;}
            super.unregisterReceiver(receiver);
        }
    }
    private BatteryProbe batteryProbe;
    private volatile byte[] lastUtilityFrame;

    private int[] batteryPixels(){
        byte[] bytes=lastUtilityFrame;
        android.graphics.Bitmap image=android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.length);
        try{
            android.graphics.Rect rect=PodStatusArtwork.HEADER;
            int[] pixels=new int[rect.width()*rect.height()];
            image.getPixels(pixels,0,rect.width(),rect.left,rect.top,rect.width(),rect.height());
            return pixels;
        }finally{image.recycle();}
    }
    private Intent batterySample(int level,boolean charging){
        return new Intent(Intent.ACTION_BATTERY_CHANGED)
                .putExtra(BatteryManager.EXTRA_LEVEL,level).putExtra(BatteryManager.EXTRA_SCALE,100)
                .putExtra(BatteryManager.EXTRA_PLUGGED,charging?1:0)
                .putExtra(BatteryManager.EXTRA_STATUS,charging?BatteryManager.BATTERY_STATUS_CHARGING:BatteryManager.BATTERY_STATUS_DISCHARGING);
    }
    private void batteryReads(ControlOverlayService host,ExecutorService worker,CopyOnWriteArrayList<Integer> frames)throws Exception{
        Runnable draw=(Runnable)field(host,"refreshPodWidgetDeckAction");
        Handler handler=(Handler)field(host,"main");
        BatteryProbe probe=batteryProbe;
        int initial=probe.reads;
        try{
            main(()->{set(host,"podWidgetDeckOpenedWithExternal",false);set(host,"podWidgetPage",3);});
            for(int mode:new int[]{3,2}){
                main(()->{set(host,"podSensorMode",mode);invoke(host,"cancelPodWidgetRefresh");});
                for(int i=0;i<6;i++)utilityTick(draw,handler,worker,frames);
            }
            refreshCounts="12 live frames, "+(probe.reads-initial)+" single reads, "+probe.subscriptions+" subscriptions";
            check(probe.reads==initial&&probe.subscriptions==2&&probe.removals==1&&probe.active!=null,refreshCounts);
            BroadcastReceiver old=probe.active;
            main(()->old.onReceive(host,batterySample(19,false)));
            utilityTick(draw,handler,worker,frames);
            int[] low=batteryPixels();
            main(()->old.onReceive(host,batterySample(19,true)));
            utilityTick(draw,handler,worker,frames);
            check(!java.util.Arrays.equals(low,batteryPixels()),"Charging indicator must update");
            main(()->old.onReceive(host,batterySample(87,false)));
            utilityTick(draw,handler,worker,frames);
            int[] high=batteryPixels();
            check(!java.util.Arrays.equals(low,high),"Battery percentage must update");
            main(()->{invoke(host,"cancelPodWidgetRefresh");invoke(host,"cancelPodWidgetRefresh");});
            check(probe.active==null&&probe.removals==2,"Cancel releases once even if repeated");
            utilityTick(draw,handler,worker,frames);
            check(probe.active!=null&&probe.active!=old,"Reopen owns a new subscription");
            main(()->{probe.active.onReceive(host,batterySample(87,false));old.onReceive(host,batterySample(19,false));});
            utilityTick(draw,handler,worker,frames);
            check(java.util.Arrays.equals(high,batteryPixels()),"Cancelled receiver cannot replace live state");
            main(()->set(host,"podSensorMode",0));
            utilityTick(draw,handler,worker,frames);
            check(probe.active==null&&probe.removals==3&&probe.reads==initial+1,"Menu restores regular status lookup");
            main(()->{set(host,"podSensorMode",3);probe.reject=true;});
            utilityTick(draw,handler,worker,frames);
            check(probe.active==null&&probe.reads==initial+2,"Failed subscription falls back to direct reading");
            main(()->probe.missing=true);
            utilityTick(draw,handler,worker,frames);
            check(probe.active==null&&probe.reads==initial+3,"Missing battery must still draw");
            main(()->{invoke(host,"cancelPodWidgetRefresh");probe.reject=false;probe.missing=false;});
            utilityTick(draw,handler,worker,frames);
            check(probe.active!=null,"Can subscribe again after a failure");
            main(()->{set(host,"podWidgetDeckVisible",false);draw.run();});
            check(probe.active==null&&probe.removals==4,"Hidden page releases receiver");
            refreshCounts+=", charging, level, cancellation, reopen, fallback, hidden cleanup";
        }finally{main(()->invoke(host,"cancelPodWidgetRefresh"));}
    }
    private void utilityTick(Runnable draw,Handler handler,ExecutorService worker,CopyOnWriteArrayList<Integer> frames)throws Exception{
        frames.clear();lastUtilityFrame=null;
        main(()->{draw.run();handler.removeCallbacks(draw);});
        settle(handler,draw,worker);
        check(frames.equals(java.util.List.of(3))&&lastUtilityFrame!=null,"Expected exactly one Utilities page "+frames);
    }
    private void mediaReads(ControlOverlayService host,ExecutorService worker,CopyOnWriteArrayList<Integer> frames)throws Exception{
        Runnable draw=(Runnable)field(host,"refreshPodWidgetDeckAction");
        Handler handler=(Handler)field(host,"main");
        int[] quiet={AppPreferences.WidgetPage.CLOCK.id,AppPreferences.WidgetPage.QR.id,
                AppPreferences.WidgetPage.SKETCHPAD.id,WidgetPages.REMOTE_CONTROLS};
        int ticks=0,reads=0,writes=0;
        for(int page:quiet){
            refresh(host,worker,frames,handler,draw,page,true,false);
            int first=sessionReads.get(),published=timelineWrites.get();
            for(int tick=0;tick<3;tick++){
                refresh(host,worker,frames,handler,draw,page,false,false);
                ticks++;
            }
            reads+=sessionReads.get()-first;
            writes+=timelineWrites.get()-published;
        }
        // A minute change, Media entry and a Media-only tick still need current data.
        refresh(host,worker,frames,handler,draw,0,false,true);
        refresh(host,worker,frames,handler,draw,RemoteControlsLayout.MEDIA_PAGE,true,false);
        refresh(host,worker,frames,handler,draw,RemoteControlsLayout.MEDIA_PAGE,false,false);
        // Leaving Media still clears the active controls via the real full-sheet path.
        refresh(host,worker,frames,handler,draw,WidgetPages.REMOTE_CONTROLS,true,false);
        refreshCounts=ticks+" non-media ticks, "+reads+" session reads, "+writes+" timeline writes; "+
                (sessionReads.get()-reads)+" required reads, "+(timelineWrites.get()-writes)+" required timelines";
        check(sessionReads.get()-reads==8&&timelineWrites.get()-writes==8,"Missing Media or sheet refresh: "+refreshCounts);
        check(reads==0&&writes==0,refreshCounts);
    }
    private void refresh(ControlOverlayService host,ExecutorService worker,CopyOnWriteArrayList<Integer> frames,
            Handler handler,Runnable draw,int page,boolean full,boolean rollover)throws Exception{
        frames.clear();
        main(()->{
            set(host,"podWidgetPage",page);
            set(host,"podDeckSheetWanted",full);
            set(host,"podDeckSheetMinute",rollover?-1L:DeckRefreshPolicy.minute(System.currentTimeMillis()));
            draw.run();
        });
        settle(handler,draw,worker);
        check(frames.equals(java.util.List.of(full||rollover?-1:page)),"Unexpected output for "+page+" "+frames);
    }
    private void redraws(ControlOverlayService host,ExecutorService worker,CopyOnWriteArrayList<Integer> frames)throws Exception{
        Runnable draw=(Runnable)field(host,"refreshPodWidgetDeckAction");
        Handler handler=(Handler)field(host,"main");
        main(()->{draw.run();draw.run();});
        settle(handler,draw,worker);
        check(frames.equals(java.util.List.of(-1)),"Superseded media reply drew an extra frame "+frames);
        frames.clear();
        main(()->{
            set(host,"podDeckSheetMinute",DeckRefreshPolicy.minute(System.currentTimeMillis()));
            draw.run();
        });
        settle(handler,draw,worker);
        check(frames.equals(java.util.List.of(0)),"Same-minute tick must only redraw Clock "+frames);
        frames.clear();
        main(()->{set(host,"podDeckSheetMinute",-1L);draw.run();});
        settle(handler,draw,worker);
        check(frames.equals(java.util.List.of(-1)),"Clock rollover must repaint all pages "+frames);
        frames.clear();
        // Hold a real asynchronous sheet request open during the page change.
        main(()->{set(host,"podDeckSheetWanted",true);draw.run();set(host,"podWidgetPage",3);draw.run();});
        settle(handler,draw,worker);
        check(frames.equals(java.util.List.of(3)),"Earlier media callback replaced Utilities "+frames);
        frames.clear();
        main(()->{
            set(host,"podWidgetPage",0);
            set(host,"podDeckSheetWanted",true);
            draw.run();
            set(host,"podWidgetDeckVisible",false);
        });
        settle(handler,draw,worker);
        check(frames.isEmpty(),"A closed deck cannot be redrawn");
        main(()->{
            set(host,"podWidgetDeckVisible",true);
            set(host,"podDeckSheetWanted",true);
            draw.run();
            invoke(host,"cancelPodWidgetRefresh");
        });
        settle(handler,draw,worker);
        check(frames.isEmpty(),"A pending media read cannot undo cancellation");
        main(()->{
            set(host,"podWidgetDeckVisible",true);
            invoke(host,"schedulePodWidgetRefresh");
            invoke(host,"schedulePodWidgetRefresh");
        });
        settle(handler,draw,worker);
        check(frames.equals(java.util.List.of(-1)),"Wake requests must retain one full sheet "+frames);
    }
    private void settle(Handler handler,Runnable draw,ExecutorService worker)throws Exception{
        waitForIdleSync();
        worker.submit(()->{}).get(10,TimeUnit.SECONDS);
        waitForIdleSync();
        main(()->handler.removeCallbacks(draw));
        worker.submit(()->{}).get(10,TimeUnit.SECONDS);
    }
    private static Object field(Object v,String name)throws Exception{Field f=v.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(v);}
    private static void set(Object v,String name,Object value)throws Exception{Field f=v.getClass().getDeclaredField(name);f.setAccessible(true);f.set(v,value);}
    private static void invoke(Object v,String name)throws Exception{Method m=v.getClass().getDeclaredMethod(name);m.setAccessible(true);m.invoke(v);}
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
}
