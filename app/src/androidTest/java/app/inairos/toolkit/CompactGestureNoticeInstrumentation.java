package app.inairos.toolkit;

import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Map;

/** Generated artwork and ordinary-UID refusal only. Never a native/vendor host proof. */
public final class CompactGestureNoticeInstrumentation extends Instrumentation {
    private int checks;
    private void check(boolean value,String message){++checks;if(!value)throw new AssertionError(message);}
    @Override public void onCreate(Bundle args){
        super.onCreate(args);
        try{
            String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
            check("1".equals(qemu)&&Build.MODEL.contains("sdk")&&Build.VERSION.SDK_INT==35
                    &&"app.inairos.toolkit".equals(getTargetContext().getPackageName())
                    &&android.os.Process.myUid()>=10000
                    &&android.os.Process.myUid()==getTargetContext().getApplicationInfo().uid,"Owned ordinary-UID API35 fixture only");
            // Fixture state only, before queued Application boot catch-up. Do not invoke Root sync.
            check(getTargetContext().getSharedPreferences("inair_os_toolkit",android.content.Context.MODE_PRIVATE).edit()
                    .putBoolean("start_on_boot",false).putBoolean("controller_requested",false).commit(),"Isolate fixture auto-start");
            BootRecoveryCoordinator.startupSettingChanged(getTargetContext(),false);
            start();
        }catch(Throwable failure){Bundle result=new Bundle();result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
    }
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
            check("1".equals(qemu)&&Build.MODEL.contains("sdk")&&Build.VERSION.SDK_INT==35,"Isolated API35 emulator required");
            check(!rikka.shizuku.Shizuku.pingBinder()&&!ControlOverlayService.isRunning(),"No actual backend/controller");
            Throwable[] failure={null};
            runOnMainSync(()->{try{render();closureDiagnostics();busyWaitDiagnostics();busyProofHandoff();heldSelection();preAttachmentRecovery();}catch(Throwable e){failure[0]=e;}});
            if(failure[0]!=null)throw failure[0];
            cleanupRetry();
            check(!rikka.shizuku.Shizuku.pingBinder()&&!ControlOverlayService.isRunning(),"No backend/controller appeared during test");
            result.putString("result","PASS: "+checks+" artwork/refusal and synthetic closure-record checks; async metadata mapping/native presentation untested");
            finish(-1,result);
        }catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
    }
    private void render()throws Exception{
        Map<String,byte[]> assets=ControllerFeedbackAssets.render(getTargetContext());
        String[] keys={"native","native_tap_first","native_protected","mode_trackpad","mode_scroll","scroll_unavailable","mode_swipe","mode_dpad","mode_media","mode_volume",
                "native_home_TRACKPAD","native_home_SCROLL","native_home_SWIPE","native_home_DPAD","native_home_MEDIA","native_home_VOLUME","native_home_READER",
                "home_return_TRACKPAD","home_return_SCROLL","home_return_SWIPE","home_return_DPAD","home_return_MEDIA","home_return_VOLUME","home_return_READER",
                "popup_return_TRACKPAD","popup_return_SCROLL","popup_return_SWIPE","popup_return_DPAD","popup_return_MEDIA","popup_return_VOLUME","popup_return_READER"};
        // Window Controls says which input it switched to, and the card on close.
        GestureNoticePolicy.Content closed=GestureNoticePolicy.content("popup_return_READER");
        check(closed!=null&&"Switched back to Reader gestures".equals(closed.title())&&"You closed Window Controls.".equals(closed.hint())
                &&GestureNoticePolicy.content("popup_return_NATIVE")==null,"743: back-from-Window-Controls card text");
        CircularGestureView.Mode reader=CircularGestureView.Mode.READER,dpad=CircularGestureView.Mode.DPAD;
        check(DisplayModePanel.AIR_MOUSE_NOTICE.equals(PrivilegedUserService.popupInputNotice(false,true,reader))
                &&DisplayModePanel.DPAD_NOTICE.equals(PrivilegedUserService.popupInputNotice(true,true,reader))
                &&PrivilegedUserService.popupInputNotice(true,true,dpad)==null
                &&PrivilegedUserService.popupInputNotice(false,false,null)==null
                &&DisplayModePanel.DPAD_NOTICE.equals(PrivilegedUserService.popupInputNotice(true,false,null)),
                "743: the popup's line only when its input differs from before (Air Mouse, or D-pad unless from D-pad mode)");
        // The Home visit line must fit whole, not end in an ellipsis.
        SafeBitmapText fitText=SafeBitmapText.get(getTargetContext());
        check(fitText.ellipsize(GestureNoticePolicy.NATIVE_TAP_FIRST_LINE,800-40-134,23f,false).equals(GestureNoticePolicy.NATIVE_TAP_FIRST_LINE),
                "739 tap-first line fits the compact popup");
        for(String mode:new String[]{"TRACKPAD","SCROLL","SWIPE","DPAD","MEDIA","VOLUME","READER"}){
            String line=GestureNoticePolicy.homeNativeLine(mode);
            check(fitText.ellipsize(line,800-40-134,23f,false).equals(line),"Home visit line fits the compact popup: "+line);
            check(fitText.ellipsize(GestureNoticePolicy.HOME_NATIVE_TITLE,800-40-134,32f,true).equals(GestureNoticePolicy.HOME_NATIVE_TITLE),
                    "Home visit title fits the compact popup");
            String backTitle=GestureNoticePolicy.homeReturnTitle(mode),backLine=GestureNoticePolicy.homeReturnLine(mode);
            check(fitText.ellipsize(backTitle,800-40-134,32f,true).equals(backTitle)
                    &&fitText.ellipsize(backLine,800-40-134,23f,false).equals(backLine),"738 back card fits: "+backTitle);
            String closedLine=GestureNoticePolicy.popupReturnLine(mode);
            check(fitText.ellipsize(closedLine,800-40-134,23f,false).equals(closedLine),"743 Window Controls card fits: "+closedLine);
        }
        Bitmap grid=Bitmap.createBitmap(800,110*keys.length,Bitmap.Config.ARGB_8888);
        try{
            Canvas canvas=new Canvas(grid);canvas.drawColor(PodUi.BG);
            for(int i=0;i<keys.length;i++){
                String key=keys[i];byte[] png=assets.get(key+"_notice");
                check(png!=null&&png.length>0&&png.length<CompactGestureNoticePolicy.MAX_PNG,"compact asset: "+key);
                check(assets.get(key)!=null,"rich asset preserved");
                Bitmap image=BitmapFactory.decodeByteArray(png,0,png.length);
                try{
                    check(image!=null&&image.getWidth()==800&&image.getHeight()==110,"exact800x110");
                    check(Color.alpha(image.getPixel(0,0))==0,"transparent outer gutter");
                    int icon=0,title=0,hint=0;
                    for(int y=8;y<102;y++)for(int x=10;x<790;x++){
                        int c=image.getPixel(x,y);boolean bright=Color.red(c)>120||Color.green(c)>120||Color.blue(c)>120;
                        if(bright&&x<110)icon++;
                        if(bright&&x>=134&&y<61)title++;
                        if(bright&&x>=134&&y>=61)hint++;
                    }
                    check(icon>50&&title>100&&hint>50,"visible icon and both text rows");
                    canvas.drawBitmap(image,0,i*110,null);
                }finally{if(image!=null)image.recycle();}
            }
            check(assets.keySet().stream().filter(k->k.endsWith("_notice")).count()==81,
                    "Thirty-four gesture notices (Reader added in 734), five recenter, twenty edge hold/lift, seven Home visit, seven back-from-Home, one tap-first Native notice (739) and seven back-from-Window-Controls notices (743)");
            try(FileOutputStream out=new FileOutputStream(new File(getTargetContext().getCacheDir(),"compact-notices.png"))){check(grid.compress(Bitmap.CompressFormat.PNG,100,out),"synthetic grid exported");}
        }finally{grid.recycle();}
        for(String action:new String[]{"NATIVE","TRACKPAD","SCROLL","SWIPE","DPAD","MEDIA","VOLUME","READER"})for(int mask=1;mask<=3;mask++){
            String key=ShortcutReleaseHint.key(action,mask);byte[] png=assets.get(key+"_notice");
            check(png!=null&&png.length>0&&png.length<CompactGestureNoticePolicy.MAX_PNG,"Pending compact asset exists for exact target/mask");
            check(assets.get(key)!=null,"Original rich release guide preserved");
            var spec=GestureNoticePolicy.content(key);
            check(spec.held()&&spec.action().equals(action)&&spec.hint().equals(ShortcutReleaseHint.text(mask)),"Correct pending target and release text");
            Bitmap pending=BitmapFactory.decodeByteArray(png,0,png.length);
            check(pending!=null&&pending.getWidth()==800&&pending.getHeight()==110,"Held notice keeps tested native geometry");
            if(pending!=null)pending.recycle();
        }
        for(int step=0;step<4;step++){
            String key=BottomRecenterFeedbackPolicy.progressKey(step);
            check(assets.get(key)!=null&&assets.get(key+"_notice")!=null,
                    "Rich and compact recenter progress assets exist");
        }
        check(assets.get(ControllerFeedbackAssets.RECENTER_LIFT)!=null
                        &&assets.get(ControllerFeedbackAssets.RECENTER_LIFT+"_notice")!=null,
                "Rich and compact lift instructions exist");
        for(boolean side:new boolean[]{false,true})for(boolean second:new boolean[]{false,true}){
            String lift=side?(second?EdgeHoldFeedbackPolicy.RIGHT_LIFT:EdgeHoldFeedbackPolicy.LEFT_LIFT)
                    :(second?EdgeHoldFeedbackPolicy.TOP_LIFT:EdgeHoldFeedbackPolicy.BOTTOM_LIFT);
            for(int step=-1;step<4;step++){
                String key=step<0?lift:side?EdgeHoldFeedbackPolicy.sideProgressKey(second,step)
                        :EdgeHoldFeedbackPolicy.progressKey(second,step);
                check(assets.get(key)!=null&&assets.get(key+"_notice")!=null,
                        "Each of four edges retains rich and compact progress/lift artwork: "+key);
            }
        }
        for(String excluded:new String[]{"release_START_1","release_STOP_1","hold_progress_2","center_DPAD_hold"})
            check(!assets.containsKey(excluded+"_notice"),"Service/countdown/center actions not admitted by held fallback");
        PrivilegedUserService transport=new PrivilegedUserService(null);
        var transportContext=PrivilegedUserService.class.getDeclaredField("context");transportContext.setAccessible(true);
        transportContext.set(transport,getTargetContext()); // Gate fixture only; never initialize native monitors.
        for(String action:new String[]{"NATIVE","TRACKPAD","SCROLL","SWIPE","DPAD","MEDIA","VOLUME","READER"})for(int mask=1;mask<=3;mask++){
            String key=ShortcutReleaseHint.key(action,mask)+"_notice";
            check(transport.setControllerFeedbackAsset(key,assets.get(key)),"App-owned pending artwork passes actual helper upload boundary");
        }
        check(!transport.setControllerFeedbackAsset("release_STOP_1_notice",new byte[]{1}),"Upload rejects service key");
        check(!transport.setControllerFeedbackAsset("release_DPAD_4_notice",new byte[]{1}),"Upload rejects malformed release key");
        check(!transport.setControllerFeedbackAsset("release_DPAD_1_notice",new byte[CompactGestureNoticePolicy.MAX_PNG+1]),"Upload retains size cap");
        PrivilegedUserService missingOwner=new PrivilegedUserService(null);
        check(!missingOwner.setControllerFeedbackAsset("release_DPAD_1_notice",new byte[]{1}),"No app identity cannot upload pending artwork");
        for(String bad:new String[]{null,"","   ","x".repeat(201)}){
            try{CompactGestureNoticeRenderer.render(getTargetContext(),bad,"hint",GestureIconRenderer.Type.DPAD,PodUi.CYAN);throw new AssertionError("invalid title accepted");}
            catch(IllegalArgumentException expected){check(true,"invalid title");}
        }
        byte[] longPng=CompactGestureNoticeRenderer.render(getTargetContext(),"A long title ".repeat(12),"A long hint ".repeat(12),GestureIconRenderer.Type.DPAD,PodUi.CYAN);
        Bitmap longImage=BitmapFactory.decodeByteArray(longPng,0,longPng.length);
        check(longImage!=null&&longImage.getWidth()==800,"long text remains fixed size");if(longImage!=null)longImage.recycle();
        NativeGestureNoticeHost host=new NativeGestureNoticeHost(getTargetContext(),new Handler(Looper.getMainLooper()));
        boolean[] refused={false};
        host.show(assets.get("mode_dpad_notice"),android.os.SystemClock.uptimeMillis(),1600L,()->true,attached->refused[0]=!attached);
        check(refused[0],"ordinary app cannot attach privileged native window");
        check(host.lastClosure().reason()==NativeGestureNoticeHost.CloseReason.ADMISSION_REFUSED,
                "ordinary-UID refusal has a fixed reason");host.destroy();host.destroy();
    }

    /** Synthetic owner state only; no vendor/native window or metadata read. */
    private static Object get(NativeGestureNoticeHost host,String name)throws Exception{
        var field=NativeGestureNoticeHost.class.getDeclaredField(name);field.setAccessible(true);return field.get(host);
    }
    private void preAttachmentRecovery()throws Exception{
        for(int state=0;state<6;state++){
            NativeGestureNoticeHost host=new NativeGestureNoticeHost(getTargetContext(),new Handler(Looper.getMainLooper()));
            try{
                int[] callbacks={0};
                set(host,"finished",(java.util.function.Consumer<Boolean>)attached->callbacks[0]++);
                set(host,"permitted",(java.util.function.BooleanSupplier)()->true);
                if(state==1)set(host,"shown",true);
                if(state==2)set(host,"lastClosure",new NativeGestureNoticeHost.Closure(
                        NativeGestureNoticeHost.CloseReason.VISIBLE_TIMEOUT,true,500L,250L,0,
                        CompactGestureNoticePolicy.WaitReason.READY,CompactGestureNoticePolicy.WaitReason.READY));
                if(state==3)set(host,"cleanupBlocked",true);
                if(state==4)set(host,"destroyed",true);
                if(state==5){
                    set(host,"windows",java.lang.reflect.Proxy.newProxyInstance(android.view.WindowManager.class.getClassLoader(),
                            new Class<?>[]{android.view.WindowManager.class},(proxy,method,args)->{
                                if(method.getName().equals("removeViewImmediate"))throw new IllegalStateException("Synthetic uncertain cleanup");
                                throw new AssertionError("No other window action expected");
                            }));
                    set(host,"view",new android.view.View(getTargetContext()));
                }
                check(host.hasAttached()==(state==1||state==2),"Remember attached/previously-visible route: "+state);
                int[] renders={0};
                var failed=host.tryRichBeforeAttach(()->{renders[0]++;return false;});
                check(failed==(state==0?NativeGestureNoticeHost.RichAttempt.RENDER_FAILED:NativeGestureNoticeHost.RichAttempt.BLOCKED),
                        "Unsafe/failed render keeps fallback: "+state);
                check(get(host,"finished")!=null,"Failed/blocked rich attempt discarded fallback acquisition");
                var result=host.tryRichBeforeAttach(()->{renders[0]++;return true;});
                check(result==(state==0?NativeGestureNoticeHost.RichAttempt.SHOWN:NativeGestureNoticeHost.RichAttempt.BLOCKED),
                        "Rich handoff requires never-attached and certain window state: "+state);
                check(renders[0]==(state==0?2:0),"Blocked state must not call renderer");
                check(callbacks[0]==0,"Recovery cancellation must not run a stale completion");
                if(state==0)check(get(host,"finished")==null&&get(host,"view")==null,"Pending fallback removed before rich render");
                if(state==1||state==2)check(host.hasAttached()&&get(host,"finished")!=null,"Never migrate an attached banner");
                if(state==5)check(get(host,"view")!=null,"Unknown registered view blocks handoff without removing it");
            }finally{host.destroy();}
        }
        NativeGestureNoticeHost denied=new NativeGestureNoticeHost(getTargetContext(),new Handler(Looper.getMainLooper()));
        try{
            set(denied,"finished",(java.util.function.Consumer<Boolean>)attached->{});
            set(denied,"permitted",(java.util.function.BooleanSupplier)()->false);
            check(denied.tryRichBeforeAttach(()->{throw new AssertionError("Denied authority rendered");})
                    ==NativeGestureNoticeHost.RichAttempt.BLOCKED,"Check pending authority immediately before rich renderer");
        }finally{denied.destroy();}
    }
    private void set(NativeGestureNoticeHost host,String name,Object value)throws Exception{
        java.lang.reflect.Field field=NativeGestureNoticeHost.class.getDeclaredField(name);
        field.setAccessible(true);field.set(host,value);
    }
    private void heldSelection()throws Exception{
        Handler main=new Handler(Looper.getMainLooper());long now=android.os.SystemClock.uptimeMillis();
        NativeGestureNoticeHost host=new NativeGestureNoticeHost(getTargetContext(),main);
        java.util.concurrent.atomic.AtomicBoolean held=new java.util.concurrent.atomic.AtomicBoolean(true);
        int[] completed={0};
        set(host,"shown",true);set(host,"createdAt",now-100000);set(host,"attachedAt",now-90000);
        set(host,"visibleUntil",Long.MAX_VALUE);
        set(host,"healthyAt",now);set(host,"reading",true);
        set(host,"permitted",(java.util.function.BooleanSupplier)held::get);
        set(host,"finished",(java.util.function.Consumer<Boolean>)(attached)->{check(attached,"Synthetic held lease was visible");completed[0]++;});
        var tick=NativeGestureNoticeHost.class.getDeclaredMethod("check");tick.setAccessible(true);tick.invoke(host);
        check(completed[0]==0&&host.lastClosure()==null,"Held instruction outlives Brief and old 30-second cap without timer refresh");
        held.set(false);tick.invoke(host);
        check(completed[0]==1&&host.lastClosure().reason()==NativeGestureNoticeHost.CloseReason.AUTHORITY_LOST,"Release cancels held lease immediately");
        host.destroy();

        PrivilegedUserService helper=new PrivilegedUserService(null);
        var requestField=PrivilegedUserService.class.getDeclaredField("feedbackRequest");requestField.setAccessible(true);
        var request=(java.util.concurrent.atomic.AtomicLong)requestField.get(helper);request.set(8L);
        var ownerField=PrivilegedUserService.class.getDeclaredField("helperFeedbackOwner");ownerField.setAccessible(true);
        var ownerType=Class.forName("app.inairos.toolkit.PrivilegedUserService$HelperFeedbackOwner");
        var owner=ownerType.getDeclaredConstructors()[0];owner.setAccessible(true);
        var current=PrivilegedUserService.class.getDeclaredMethod("gestureFeedbackCurrent",String.class,long.class);current.setAccessible(true);
        var hide=PrivilegedUserService.class.getDeclaredMethod("hideShortcutFeedback");hide.setAccessible(true);
        RawPodInputController heldInput=ReleaseHintFeedbackFixture.heldController(this,CircularGestureView.Mode.MEDIA);
        setObject(helper,"rawInput",heldInput);
        ownerField.set(helper,owner.newInstance(8L,"release_MEDIA_1"));
        check((boolean)current.invoke(helper,"release_MEDIA_1",8L),"Pending Media can replace previously active mode");
        check(!(boolean)current.invoke(helper,"release_DPAD_1",8L),"Same-request wrong mode rejected");
        setObject(heldInput,"rawPointerCount",0);
        check(!(boolean)current.invoke(helper,"release_MEDIA_1",8L),"Physical release invalidates owner even before queued cleanup");
        hide.invoke(helper);
        check(request.get()==9L,"Full release invalidates pending compact request");
        ownerField.set(helper,owner.newInstance(10L,"mode_dpad"));request.set(10L);hide.invoke(helper);
        check(request.get()==10L,"Late release clear does not cancel newer active feedback");
        setObject(heldInput,"running",false);
    }
    private static void setObject(Object target,String name,Object value)throws Exception{
        var field=target.getClass().getDeclaredField(name);field.setAccessible(true);field.set(target,value);
    }
    private void closureDiagnostics()throws Exception{
        String[] triggers={"timer","health","authority","acquisition","cancel","destroy","stale","changed","unstable"};
        NativeGestureNoticeHost.CloseReason[] reasons={
                NativeGestureNoticeHost.CloseReason.VISIBLE_TIMEOUT,NativeGestureNoticeHost.CloseReason.HEALTH_TIMEOUT,
                NativeGestureNoticeHost.CloseReason.AUTHORITY_LOST,NativeGestureNoticeHost.CloseReason.ACQUISITION_TIMEOUT,
                NativeGestureNoticeHost.CloseReason.CANCELLED,NativeGestureNoticeHost.CloseReason.DESTROYED,
                NativeGestureNoticeHost.CloseReason.METADATA_STALE,NativeGestureNoticeHost.CloseReason.HOST_OR_OWNERSHIP_CHANGED,
                NativeGestureNoticeHost.CloseReason.METADATA_UNAVAILABLE_OR_UNSTABLE};
        for(int i=0;i<triggers.length;i++){
            NativeGestureNoticeHost host=new NativeGestureNoticeHost(getTargetContext(),new Handler(Looper.getMainLooper()));
            long now=android.os.SystemClock.uptimeMillis();int[] callbacks={0};
            boolean attached=!triggers[i].equals("acquisition");
            set(host,"shown",attached);set(host,"createdAt",now-3000L);set(host,"attachedAt",now-500L);
            set(host,"visibleUntil",now+(triggers[i].equals("timer")?-1L:10000L));
            set(host,"healthyAt",now-(triggers[i].equals("health")?2000L:0L));
            set(host,"nextReadAt",Long.MAX_VALUE);
            int flags=triggers[i].equals("changed")?CompactGestureNoticePolicy.NOTICE_NOT_ON|CompactGestureNoticePolicy.OWN_WINDOW_COUNT:0;
            set(host,"retentionFlags",flags);
            boolean allowed=!triggers[i].equals("authority");
            set(host,"permitted",(java.util.function.BooleanSupplier)()->allowed);
            set(host,"finished",(java.util.function.Consumer<Boolean>)wasAttached->{
                callbacks[0]++;check(wasAttached==attached,"completion retains prior attachment state");
                check(host.lastClosure()!=null,"closure available before callback");
            });
            if(i<4){var method=NativeGestureNoticeHost.class.getDeclaredMethod("check");method.setAccessible(true);method.invoke(host);}
            else if(i==4)host.cancel();
            else if(i==5)host.destroy();
            // These three cases verify report/callback preservation, not real asynchronous metadata mapping.
            else{var method=NativeGestureNoticeHost.class.getDeclaredMethod("finish",NativeGestureNoticeHost.CloseReason.class);
                method.setAccessible(true);method.invoke(host,reasons[i]);}
            var report=host.lastClosure();
            check(report!=null&&report.reason()==reasons[i]&&report.attached()==attached,"exact fixed closure category");
            check(report.retentionFlags()==flags,"diagnostic flags survive completion and remain absent for other reasons");
            check(report.requestMs()>=3000L&&(attached?report.attachedMs()>=500L:report.attachedMs()==0L),"elapsed lease times");
            check(callbacks[0]==(i==4||i==5?0:1),"existing cancel/destroy callback semantics preserved");
            host.cancel();host.destroy();host.destroy();
            check(host.lastClosure()==report,"cleanup never overwrites original reason");
        }
        NativeGestureNoticeHost idle=new NativeGestureNoticeHost(getTargetContext(),new Handler(Looper.getMainLooper()));
        idle.cancel();idle.destroy();check(idle.lastClosure()==null,"idle cleanup invents no closure");
    }
    private void busyWaitDiagnostics()throws Exception{
        var checkMethod=NativeGestureNoticeHost.class.getDeclaredMethod("check");checkMethod.setAccessible(true);
        for(var reason:CompactGestureNoticePolicy.WaitReason.values()){
            NativeGestureNoticeHost host=new NativeGestureNoticeHost(getTargetContext(),new Handler(Looper.getMainLooper()));
            long now=android.os.SystemClock.uptimeMillis();int[] callbacks={0};
            boolean busy=reason==CompactGestureNoticePolicy.WaitReason.NATIVE_NOTICE_BUSY
                    ||reason==CompactGestureNoticePolicy.WaitReason.WINDOWS_BUSY;
            set(host,"createdAt",now-3000L);set(host,"waitReason",reason);
            set(host,"waitSampledAt",now);set(host,"waitEpoch",0);
            set(host,"reading",true);set(host,"permitted",(java.util.function.BooleanSupplier)()->true);
            set(host,"finished",(java.util.function.Consumer<Boolean>)attached->{check(!attached,"No window attached in fake wait");callbacks[0]++;});
            checkMethod.invoke(host);
            check((host.lastClosure()==null)==busy,"Only known busy keeps waiting after2.5s");
            if(busy){
                check(callbacks[0]==0,"Busy wait did not complete prematurely");
                set(host,"permitted",(java.util.function.BooleanSupplier)()->false);checkMethod.invoke(host);
                check(host.lastClosure().reason()==NativeGestureNoticeHost.CloseReason.AUTHORITY_LOST,"Access loss ends busy wait immediately");
            }else check(host.lastClosure().reason()==NativeGestureNoticeHost.CloseReason.ACQUISITION_TIMEOUT,"Unknown state retains original budget");
            check(callbacks[0]==1,"Completion callback once");host.cancel();host.destroy();
            check(callbacks[0]==1,"Cancellation never replays fallback");
        }
        NativeGestureNoticeHost host=new NativeGestureNoticeHost(getTargetContext(),new Handler(Looper.getMainLooper()));
        int[] callbacks={0};set(host,"createdAt",android.os.SystemClock.uptimeMillis()-6100L);
        set(host,"waitReason",CompactGestureNoticePolicy.WaitReason.NATIVE_NOTICE_BUSY);
        set(host,"waitSampledAt",android.os.SystemClock.uptimeMillis());set(host,"waitEpoch",0);
        set(host,"reading",true);set(host,"permitted",(java.util.function.BooleanSupplier)()->true);
        set(host,"finished",(java.util.function.Consumer<Boolean>)attached->{check(!attached,"Timed out without attaching");callbacks[0]++;});
        checkMethod.invoke(host);check(host.lastClosure().reason()==NativeGestureNoticeHost.CloseReason.ACQUISITION_TIMEOUT&&callbacks[0]==1,"Busy wait hard deadline");
        host.destroy();
        for(boolean changedEpoch:new boolean[]{false,true}){
            NativeGestureNoticeHost stale=new NativeGestureNoticeHost(getTargetContext(),new Handler(Looper.getMainLooper()));
            long now=android.os.SystemClock.uptimeMillis();set(stale,"createdAt",now-3000L);
            set(stale,"waitReason",CompactGestureNoticePolicy.WaitReason.NATIVE_NOTICE_BUSY);
            set(stale,"waitSampledAt",changedEpoch?now:now-1100L);set(stale,"waitEpoch",changedEpoch?1:0);
            set(stale,"reading",true);set(stale,"permitted",(java.util.function.BooleanSupplier)()->true);
            set(stale,"finished",(java.util.function.Consumer<Boolean>)attached->check(!attached,"Invalid busy proof never attaches"));
            checkMethod.invoke(stale);
            check(stale.lastClosure().reason()==NativeGestureNoticeHost.CloseReason.ACQUISITION_TIMEOUT,"Stale/changed busy proof gets original timeout");
            check(stale.lastClosure().lastObservation()==CompactGestureNoticePolicy.WaitReason.NATIVE_NOTICE_BUSY,"Diagnostic preserves observed cause");
            check(stale.lastClosure().acquisitionBudget()==(changedEpoch?CompactGestureNoticePolicy.WaitReason.DISPLAY_CHANGED:CompactGestureNoticePolicy.WaitReason.METADATA_STALE),"Diagnostic reports actual refused budget");
            stale.destroy();
        }
    }
    private void busyProofHandoff()throws Exception{
        var tick=NativeGestureNoticeHost.class.getDeclaredMethod("check");tick.setAccessible(true);
        for(boolean revoke:new boolean[]{false,true}) {
            NativeGestureNoticeHost host=new NativeGestureNoticeHost(getTargetContext(),new Handler(Looper.getMainLooper()));
            long now=android.os.SystemClock.uptimeMillis();int[] callbacks={0};
            var field=NativeGestureNoticeHost.class.getDeclaredField("busyProof");field.setAccessible(true);
            var proof=(CompactGestureNoticePolicy.BusyProof)field.get(host);
            var snapshot=new CompactGestureNoticePolicy.Snapshot(
                    new CompactGestureNoticePolicy.Host(8,"notice",800,110,8,2),
                    new CompactGestureNoticePolicy.Host(9,"modal",1000,600,9,1),
                    new CompactGestureNoticePolicy.Output(2,"output",2,1920,1080,2,1920,1080,60000),true,true);
            proof.observe(snapshot,null,0,0,now,now);
            set(host,"createdAt",now-4200L);set(host,"waitReason",CompactGestureNoticePolicy.WaitReason.INVENTORY_INVALID);
            set(host,"reading",true);set(host,"permitted",(java.util.function.BooleanSupplier)()->true);
            set(host,"finished",(java.util.function.Consumer<Boolean>)attached->{check(!attached,"Synthetic wait never creates a window");callbacks[0]++;});
            tick.invoke(host);
            check(host.lastClosure()==null&&callbacks[0]==0,"Recent busy proof keeps actual host waiting through invalid inventory");
            if(revoke)set(host,"displayEpoch",1);
            else proof.observe(snapshot,null,0,0,now-1100L,now-1100L);
            tick.invoke(host);
            check(host.lastClosure()!=null&&host.lastClosure().reason()==NativeGestureNoticeHost.CloseReason.ACQUISITION_TIMEOUT,
                    "Epoch change/expired contention proof cannot keep unknown metadata alive");
            check(callbacks[0]==1,"Failed wait completes once");host.destroy();
        }
    }
    private void cleanupRetry()throws Exception{
        java.util.concurrent.atomic.AtomicInteger removals=new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.CountDownLatch removed=new java.util.concurrent.CountDownLatch(1);
        NativeGestureNoticeHost[] owner={null};Bitmap[] bitmap={null};Throwable[] failure={null};
        runOnMainSync(()->{try{
            NativeGestureNoticeHost host=new NativeGestureNoticeHost(getTargetContext(),new Handler(Looper.getMainLooper()));owner[0]=host;
            android.view.WindowManager fake=(android.view.WindowManager)java.lang.reflect.Proxy.newProxyInstance(
                    android.view.WindowManager.class.getClassLoader(),new Class<?>[]{android.view.WindowManager.class},(p,m,a)->{
                        if(m.getName().equals("removeViewImmediate")){
                            if(removals.incrementAndGet()==1)throw new IllegalStateException("synthetic removal failure");
                            removed.countDown();return null;
                        }throw new AssertionError("Unexpected window operation: "+m.getName());
                    });
            bitmap[0]=Bitmap.createBitmap(1,1,Bitmap.Config.ARGB_8888);
            for(Object[] pair:new Object[][]{{"windows",fake},{"view",new android.view.View(getTargetContext())},{"artwork",bitmap[0]}}){
                java.lang.reflect.Field field=NativeGestureNoticeHost.class.getDeclaredField((String)pair[0]);field.setAccessible(true);field.set(host,pair[1]);
            }
            host.cancel();check(removals.get()==1&&!bitmap[0].isRecycled(),"uncertain own removal retains live bitmap");
        }catch(Throwable error){failure[0]=error;}});
        if(failure[0]!=null)throw new AssertionError(failure[0]);
        check(removed.await(2,java.util.concurrent.TimeUnit.SECONDS),"one bounded own-view removal retry");waitForIdleSync();
        runOnMainSync(()->{check(removals.get()==2&&bitmap[0].isRecycled(),"successful retry recycles owned bitmap");owner[0].destroy();});
    }
}
