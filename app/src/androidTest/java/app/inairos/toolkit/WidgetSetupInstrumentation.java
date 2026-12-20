package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** Synthetic requests/fake transport only. Never launches a real editor, helper or input reader. */
public final class WidgetSetupInstrumentation extends Instrumentation {
    private Context fixture;
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
        check("1".equals(qemu)&&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),"Isolated emulator required");
        check(!rikka.shizuku.Shizuku.pingBinder(),"No real Shizuku for fixture");
        fixture=new ContextWrapper(getTargetContext()){
            @Override public Context getApplicationContext(){return this;}
            @Override public SharedPreferences getSharedPreferences(String name,int mode){return getBaseContext().getSharedPreferences("widget_setup_fixture_"+name,mode);}
        };
        main(this::receipts);main(this::coordinator);main(this::hint);main(this::tvHandoff);
        for(PrivilegeBridge.Backend backend:new PrivilegeBridge.Backend[]{PrivilegeBridge.Backend.ROOT,PrivilegeBridge.Backend.SHIZUKU})bridge(backend);
        main(()->WidgetSetupHandoff.clear(fixture));
        result.putString("result","PASS: durable three-minute explicit request/coalescing/boot/expiry, one-shot readiness/open/ack/manual fallback, stop/close/disconnect/stale callback/timeout protection, fake Root/Shizuku bridge and no-external launcher gates; no real editor/input/backend launch");finish(-1,result);
    }catch(Throwable failure){result.putString("result","FAIL: "+failure);finish(0,result);}}
    private void tvHandoff(){
        boolean before=AppPreferences.areRemoteCastControlsEnabled(fixture);
        try{
            AppPreferences.setRemoteCastControlsEnabled(fixture,true);
            var lg=new LgRemoteController.ForegroundSearch(null,"192.168.4.9:3101");
            var samsung=new LgRemoteController.ForegroundSearch(null,"",true);
            long first=WidgetSetupHandoff.requestTv(fixture,lg);
            check(first!=0&&WidgetSetupHandoff.requestTv(fixture,lg)==first,"One ticket per TV request");
            check(WidgetSetupHandoff.editor(fixture)==TvRemoteSetupActivity.class && lg.intent(fixture).getAction().equals(TvRemoteSetupActivity.OPEN_LG)
                    && lg.endpoint().equals(lg.intent(fixture).getStringExtra("endpoint")),"Exact LG endpoint and destination");
            check(WidgetSetupHandoff.confirmTv(fixture,first)&&WidgetSetupHandoff.consumeTv(fixture,first,false)==null,
                    "A valid ticket on the wrong display cannot start TV setup");
            long replacement=WidgetSetupHandoff.requestTv(fixture,samsung);
            WidgetSetupHandoff.cancelTv(fixture,first);
            check(first!=replacement && WidgetSetupHandoff.tvRequest(fixture,first)==null
                    && samsung.equals(WidgetSetupHandoff.tvRequest(fixture,replacement)),"Replaced setup cannot be revived or cancel its successor");
            check(!WidgetSetupHandoff.store(fixture).getAll().containsValue(lg.endpoint()),"Address stays in memory");
            WidgetSetupHandoff.store(fixture).edit().putLong("deadline",android.os.SystemClock.elapsedRealtime()-1).commit();
            check(WidgetSetupHandoff.tvRequest(fixture,replacement)==null,"Three-minute TV request expires");
            long android=WidgetSetupHandoff.requestTv(fixture,LgRemoteController.ForegroundSearch.androidRemote("tv:fixture"));
            check(android!=0 && "tv:fixture".equals(WidgetSetupHandoff.tvRequest(fixture,android).intent(fixture).getStringExtra("saved_remote")),
                    "Saved remote recovery is bound to its selection");
            AppPreferences.setRemoteCastControlsEnabled(fixture,false);
            check(WidgetSetupHandoff.tvRequest(fixture,android)==null && WidgetSetupHandoff.requestTv(fixture,lg)==0,"Network off invalidates remote recovery");
            AppPreferences.setRemoteCastControlsEnabled(fixture,true);
            check(WidgetSetupHandoff.tvRequest(fixture,android)==null,"Re-enabling network controls cannot revive a canceled request");
        }finally{WidgetSetupHandoff.clear(fixture);AppPreferences.setRemoteCastControlsEnabled(fixture,before);}
    }

    private void receipts(){
        try{
            var entry=fixture.getPackageManager().getActivityInfo(new android.content.ComponentName(fixture,WidgetSetupEntryActivity.class),0);
            var editor=fixture.getPackageManager().getActivityInfo(new android.content.ComponentName(fixture,AndroidWidgetSettingsActivity.class),0);
            check(entry.exported&&"android.permission.DUMP".equals(entry.permission)&&!editor.exported,"Protected entry/private editor metadata");
        }catch(Exception failure){throw new AssertionError(failure);}
        WidgetSetupHandoff.clear(fixture);WidgetSetupHandoff.request(fixture);
        long request=WidgetSetupHandoff.token(fixture),deadline=WidgetSetupHandoff.deadline(fixture);
        check(request>0&&deadline-SystemClock.elapsedRealtime()>179000,"Three-minute monotonic receipt");
        WidgetSetupHandoff.request(fixture);check(request==WidgetSetupHandoff.token(fixture)&&deadline==WidgetSetupHandoff.deadline(fixture),"Duplicates don't renew");
        check(WidgetSetupHandoff.claim(fixture,request)&&!WidgetSetupHandoff.claim(fixture,request),"One attempt only");
        WidgetSetupHandoff.request(fixture);check(request==WidgetSetupHandoff.token(fixture),"In-flight tap coalesces");
        WidgetSetupHandoff.endConfirm(fixture);WidgetSetupHandoff.request(fixture);
        check(request!=WidgetSetupHandoff.token(fixture),"Deliberate retry after failed attempt is new intent");
        WidgetSetupHandoff.store(fixture).edit().putInt("boot",BootRecoveryCoordinator.boot(fixture)+1).commit();
        check(!WidgetSetupHandoff.pending(fixture),"Reboot cannot replay");
        WidgetSetupHandoff.request(fixture);WidgetSetupHandoff.store(fixture).edit().putLong("deadline",SystemClock.elapsedRealtime()-1).commit();
        check(!WidgetSetupHandoff.pending(fixture),"Expiration");
        WidgetSetupHandoff.clear(fixture);check(!WidgetSetupHandoff.pending(fixture),"Clear/decline consumes");
        WidgetSetupLauncher unavailable=new WidgetSetupLauncher(fixture,()->false);
        check(WidgetSetupPolicy.CANCELLED.equals(unavailable.action(WidgetSetupPolicy.OPEN,1,SystemClock.elapsedRealtime()+1000)),"Stopped helper cannot launch");
        check(!ExternalDisplayMonitor.isExternalOrMiracastActive(fixture),"Standalone copied emulator required");
        WidgetSetupLauncher healthy=new WidgetSetupLauncher(fixture,()->true);
        check(WidgetSetupPolicy.WAIT.equals(healthy.action(WidgetSetupPolicy.OPEN,1,SystemClock.elapsedRealtime()+1000)),"No external display cannot launch even with healthy helper");
    }
    private void hint()throws Exception{
        Context helper=new ContextWrapper(fixture){
            @Override public android.content.pm.ApplicationInfo getApplicationInfo(){
                var info=new android.content.pm.ApplicationInfo(super.getApplicationInfo());info.uid=0;return info;
            }
        };
        Method create=PodWidgetDeckActivity.class.getDeclaredMethod("createRenderView",Context.class,String[].class,String.class,PodWidgetDeckActivity.DeckState.class);create.setAccessible(true);
        Method width=PodWidgetDeckActivity.PodDeckView.class.getDeclaredMethod("textWidth",String.class,float.class,boolean.class);width.setAccessible(true);
        AndroidWidgetStore widgets=AndroidWidgetStore.get(fixture);
        try{
            WidgetSetupHandoff.request(fixture);
            for(Context context:new Context[]{fixture,helper}){
                Object view=create.invoke(null,context,null,"",PodWidgetDeckActivity.DeckState.empty());
                for(String line:new String[]{WidgetSetupPolicy.HINT_TOP,WidgetSetupPolicy.HINT_BOTTOM})
                    check((float)width.invoke(view,line,11f,false)<260,"Readable complete hint fits circle with edge padding in both fonts");
                android.graphics.Bitmap frame=PodWidgetDeckActivity.renderPageBitmap(context,null,"",PodWidgetDeckActivity.DeckState.empty(),AndroidWidgetStore.PAGE);
                try{for(int side:new int[]{208,300,416,624,832}){var scaled=android.graphics.Bitmap.createScaledBitmap(frame,side,side,true);if(scaled!=frame)scaled.recycle();}}
                finally{frame.recycle();}
            }
        }finally{WidgetSetupHandoff.clear(fixture);}
    }
    private static final class Pending {
        final int action;final Consumer<String> callback;
        Pending(int action,Consumer<String> callback){this.action=action;this.callback=callback;}
    }
    private final class Harness implements WidgetSetupCoordinator.Transport {
        final Handler handler=new Handler(Looper.getMainLooper());final ArrayList<Pending> calls=new ArrayList<>();
        // Session = Toolkit still counts the display as connected; false keeps these 849 cases as they were.
        boolean enabled=true,external=true,connected=true,session=false;
        final WidgetSetupCoordinator flow=new WidgetSetupCoordinator(fixture,handler,()->enabled,()->external,()->session,this);
        public boolean connected(){return connected;}
        public void call(int action,long request,long deadline,Consumer<String> callback){calls.add(new Pending(action,callback));}
        void checkNow()throws Exception{invoke(flow,"check");}
        void close(){flow.close();handler.removeCallbacksAndMessages(null);WidgetSetupHandoff.clear(fixture);}
    }
    private Harness armed(){WidgetSetupHandoff.clear(fixture);WidgetSetupHandoff.request(fixture);return new Harness();}
    private void coordinator()throws Exception{
        Harness h=new Harness();try{h.checkNow();check(h.calls.isEmpty(),"Ordinary connect does nothing");}finally{h.close();}
        h=armed();try{
            h.external=false;h.checkNow();check(h.calls.isEmpty(),"Wait for connection without polling");
            h.external=true;h.checkNow();check(h.calls.size()==1&&h.calls.get(0).action==0,"Readiness check only");
            h.flow.kick();check(h.calls.size()==1,"No overlapping request");
            h.calls.get(0).callback.accept(WidgetSetupPolicy.WAIT);h.checkNow();check(h.calls.size()==2,"Chooser waits without a launch");
            h.calls.get(1).callback.accept(WidgetSetupPolicy.READY);check(h.calls.size()==3&&h.calls.get(2).action==1,"Ready launches once");
            h.calls.get(2).callback.accept(WidgetSetupPolicy.REQUESTED);h.checkNow();check(h.calls.size()==3,"Dispatch alone not ack and never retries launch");
            WidgetSetupHandoff.clear(fixture);h.checkNow();check(h.calls.size()==3,"Editor acknowledgement consumes");
        }finally{h.close();}
        h=armed();try{h.checkNow();h.flow.cancel();h.calls.get(0).callback.accept(WidgetSetupPolicy.READY);check(h.calls.size()==1&&!WidgetSetupHandoff.pending(fixture),"Stop cancels delayed launch");}finally{h.close();}
        h=armed();try{h.checkNow();h.flow.close();h.calls.get(0).callback.accept(WidgetSetupPolicy.READY);check(h.calls.size()==1,"Destroy discards callbacks");}finally{h.close();}
        h=armed();try{h.checkNow();h.external=false;h.calls.get(0).callback.accept(WidgetSetupPolicy.READY);check(h.calls.size()==1,"Disconnect cannot launch from queued check");}finally{h.close();}
        h=armed();try{h.checkNow();invoke(h.flow,"responseTimedOut");h.calls.get(0).callback.accept(WidgetSetupPolicy.READY);h.checkNow();check(h.calls.size()==1&&WidgetSetupHandoff.attempted(fixture),"Timeout quarantines late ready, no queue growth");}finally{h.close();}
        h=armed();try{h.checkNow();h.calls.get(0).callback.accept(WidgetSetupPolicy.READY);h.calls.get(1).callback.accept(WidgetSetupPolicy.FAILED);h.checkNow();h.checkNow();check(h.calls.size()==2&&WidgetSetupHandoff.pending(fixture),"Blocked launch leaves manual fallback, no automatic retry");}finally{h.close();}
        h=armed();try{h.checkNow();h.calls.get(0).callback.accept(WidgetSetupPolicy.VISIBLE);check(!WidgetSetupHandoff.pending(fixture)&&h.calls.size()==1,"Existing editor consumes without relaunch");}finally{h.close();}
        h=armed();try{h.connected=false;h.checkNow();check(h.calls.isEmpty(),"No connection/grant forced");WidgetSetupHandoff.store(fixture).edit().putLong("deadline",SystemClock.elapsedRealtime()-1).commit();h.checkNow();check(h.calls.isEmpty(),"Expired late connection cannot launch");}finally{h.close();}
    }
    private void bridge(PrivilegeBridge.Backend backend)throws Exception{
        AtomicReference<PrivilegeBridge> ref=new AtomicReference<>();AtomicReference<String> result=new AtomicReference<>();
        java.util.concurrent.atomic.AtomicLong request=new java.util.concurrent.atomic.AtomicLong();
        main(()->{
            var ctor=PrivilegeBridge.class.getDeclaredConstructor(Context.class);ctor.setAccessible(true);PrivilegeBridge bridge=ctor.newInstance(fixture);ref.set(bridge);
            Binder binder=new Binder();
            IPrivilegedService remote=(IPrivilegedService)Proxy.newProxyInstance(IPrivilegedService.class.getClassLoader(),new Class<?>[]{IPrivilegedService.class},(proxy,method,args)->{
                if(method.getName().equals("asBinder"))return binder;
                if(method.getName().equals("androidWidgetSetup")){
                    if((Integer)args[0]==WidgetSetupPolicy.OPEN_POD_TV){request.set((Long)args[1]);return WidgetSetupPolicy.REQUESTED;}
                    return WidgetSetupPolicy.READY;
                }
                if(method.getName().equals("hidePodWidgetDeck"))return null;
                throw new AssertionError("Unexpected operation: "+method.getName());
            });
            ((RemoteConnection<IPrivilegedService,PrivilegeBridge.Backend>)field(bridge,"connection")).attach(remote,backend);
            bridge.androidWidgetSetup(0,1,SystemClock.elapsedRealtime()+1000,result::set);
        });
        try{
            ((ExecutorService)field(ref.get(),"shizukuProviderExecutor")).submit(()->{}).get(5,TimeUnit.SECONDS);waitForIdleSync();
            check(WidgetSetupPolicy.READY.equals(result.get()),"Actual bridge fake backend: "+backend);
            podSetupTap(ref.get(),backend,request);
        }finally{main(()->{
            PrivilegeBridge bridge=ref.get();((RemoteConnection<?,?>)field(bridge,"connection")).detach();
            ((Handler)field(bridge,"main")).removeCallbacksAndMessages(null);
            rikka.shizuku.Shizuku.removeBinderReceivedListener((rikka.shizuku.Shizuku.OnBinderReceivedListener)field(bridge,"binderReceivedListener"));
            rikka.shizuku.Shizuku.removeBinderDeadListener((rikka.shizuku.Shizuku.OnBinderDeadListener)field(bridge,"binderDeadListener"));
            rikka.shizuku.Shizuku.removeRequestPermissionResultListener((rikka.shizuku.Shizuku.OnRequestPermissionResultListener)field(bridge,"permissionListener"));
            for(String name:new String[]{"inputExecutor","bannerExecutor","wifiExecutor","rootBootExecutor","shizukuProviderExecutor"})((ExecutorService)field(bridge,name)).shutdownNow();
        });}
    }
    private void podSetupTap(PrivilegeBridge bridge,PrivilegeBridge.Backend backend,java.util.concurrent.atomic.AtomicLong ticket)throws Exception{
        Field singleton=ControlOverlayService.class.getDeclaredField("instance");singleton.setAccessible(true);
        Object previous=singleton.get(null);
        AtomicReference<LgRemoteController> widget=new AtomicReference<>();
        try{
            main(()->{
                AppPreferences.setPrivilegeMode(fixture,backend==PrivilegeBridge.Backend.ROOT?AppPreferences.PrivilegeMode.ROOT:AppPreferences.PrivilegeMode.SHIZUKU);
                AppPreferences.setWidgetDeckEnabled(fixture,true);AppPreferences.setControllerRequested(fixture,true);
                AppPreferences.setRemoteCastControlsEnabled(fixture,true);
                ControlOverlayService service=new ControlOverlayService();
                Method attach=ContextWrapper.class.getDeclaredMethod("attachBaseContext",Context.class);
                attach.setAccessible(true);attach.invoke(service,fixture);
                var tv=new LgRemoteController(fixture,()->{});widget.set(tv);
                set(tv,"shown",true);set(tv,"blockedAndroid","fixture-saved-remote");
                set(service,"widgetTvRemote",tv);set(service,"podWidgetPage",WidgetPages.TV_REMOTE);
                set(service,"privilege",bridge);set(service,"podWidgetDeckVisible",true);singleton.set(null,service);
                tv.showForegroundProgress(tv.blockedForegroundSearch());
                check(ControlOverlayService.openForegroundSearch(tv),"User tap dispatches protected Pod setup");
            });
            ((ExecutorService)field(bridge,"shizukuProviderExecutor")).submit(()->{}).get(5,TimeUnit.SECONDS);waitForIdleSync();
            long id=ticket.get();
            main(()->{
                check(id>0 && ControlOverlayService.ownsPodTvRequest(id),"Selected helper received the live ticket");
                ControlOverlayService.rejectForegroundSearch(id^1,"fixture_stale");
                check(!ControlOverlayService.ownsPodTvRequest(0) && !ControlOverlayService.ownsPodTvRequest(id^1),"Wrong request rejected");
            });
            Context app=getTargetContext();
            boolean deckWasEnabled=AppPreferences.isWidgetDeckEnabled(app);
            android.app.Instrumentation.ActivityMonitor monitor=addMonitor(PodTvSetupActivity.class.getName(),null,false);
            android.app.Activity opened=null;
            try{
                main(()->AppPreferences.setWidgetDeckEnabled(app,true));
                // Same fixed command as the selected helper. The receiver selection exists only in this fixture.
                try(android.os.ParcelFileDescriptor fd=getUiAutomation().executeShellCommand(String.join(" ",WidgetSetupPolicy.podTvCommand(id)));
                    java.io.InputStream out=new android.os.ParcelFileDescriptor.AutoCloseInputStream(fd)){
                    while(out.read()!=-1){}
                }
                opened=waitForMonitorWithTimeout(monitor,4500);
                check(opened!=null,"Actual protected Pod Activity opened from the shell");
                waitForIdleSync();
                main(()->check(!ControlOverlayService.ownsPodTvRequest(id) && ControlOverlayService.takeForegroundSearch(id)==null,
                        "Activity consumed the requested handoff once"));
                PodTvSetupActivity actual=(PodTvSetupActivity)opened;
                Field deckField=PodWidgetDeckActivity.class.getDeclaredField("deck");deckField.setAccessible(true);
                Object deck=deckField.get(actual);
                check(deck!=null && (int)field(deck,"page")==WidgetPages.TV_REMOTE,"Actual foreground screen shows TV Remote");
            }finally{
                if(opened!=null){android.app.Activity activity=opened;main(activity::finish);waitForIdleSync();}
                removeMonitor(monitor);main(()->AppPreferences.setWidgetDeckEnabled(app,deckWasEnabled));
            }
        }finally{main(()->singleton.set(null,previous));}
    }
    private static void set(Object owner,String name,Object value)throws Exception{
        Field member=owner.getClass().getDeclaredField(name);member.setAccessible(true);member.set(owner,value);
    }
    private interface Work{void run()throws Exception;}
    private void main(Work work)throws Exception{AtomicReference<Throwable> error=new AtomicReference<>();runOnMainSync(()->{try{work.run();}catch(Throwable failure){error.set(failure);}});if(error.get()!=null)throw new AssertionError(error.get());}
    private static Object field(Object object,String name)throws Exception{Field f=object.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(object);}
    private static void invoke(Object object,String name)throws Exception{Method m=object.getClass().getDeclaredMethod(name);m.setAccessible(true);m.invoke(object);}
    private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
}
