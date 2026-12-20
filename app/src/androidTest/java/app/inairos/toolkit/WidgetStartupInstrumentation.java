package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.atomic.AtomicReference;

/** Owned emulator only. No overlay grant, root/Shizuku startup, audio write, reboot or real boot. */
public final class WidgetStartupInstrumentation extends Instrumentation {
    private int checks;
    private void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
            check("1".equals(qemu)&&(Build.FINGERPRINT.contains("generic")||Build.MODEL.contains("sdk")),"owned emulator required");
            AtomicReference<Throwable> failure=new AtomicReference<>();
            runOnMainSync(()->{try{tests();}catch(Throwable e){failure.set(e);}});
            if(failure.get()!=null)throw new AssertionError(failure.get());
            result.putString("result","PASS: "+checks+" startup defaults/ticket/renderer/navigation/copy checks; no real boot or privileged grant tested");finish(-1,result);
        }catch(Throwable e){result.putString("result","FAIL: "+e);finish(0,result);}
    }
    private void tests()throws Exception{
        Context fixture=new ContextWrapper(getTargetContext()){
            @Override public SharedPreferences getSharedPreferences(String name,int mode){return getBaseContext().getSharedPreferences("startup446_fixture_"+name,mode);}
            @Override public Context getApplicationContext(){return this;}
            @Override public Context createDeviceProtectedStorageContext(){return this;}
        };
        SharedPreferences p=fixture.getSharedPreferences(WidgetStartup.STORE,0);p.edit().clear().commit();
        check(WidgetStartup.method(fixture)==WidgetStartupPolicy.LEGACY,"unchosen upgrade preserves legacy behavior");
        check(!WidgetStartup.save(fixture,57),"unknown choice refused");
        check(WidgetStartup.save(fixture,WidgetStartupPolicy.OFF),"explicit Off saved");
        long revision=WidgetStartup.revision(fixture);check(revision>0,"choice has revision fence");
        check(WidgetStartup.method(fixture)==0,"Off readback");
        int boot=WidgetStartup.boot(fixture);long now=SystemClock.elapsedRealtime();
        check(boot>=0,"known fixture boot");
        p.edit().putString("ticket","fixture-only").putLong("issued",now).putInt("ticket_boot",boot).commit();
        check(!WidgetStartup.consume(fixture,"wrong",now),"foreign ticket refused");
        check(WidgetStartup.consume(fixture,"fixture-only",now),"one-use ticket consumed");
        check(!WidgetStartup.consume(fixture,"fixture-only",now),"replay refused");
        p.edit().putString("ticket","fixture-only").putLong("issued",now).putInt("ticket_boot",boot-1).commit();
        check(!WidgetStartup.consume(fixture,"fixture-only",now),"previous-boot ticket refused");
        check(WidgetStartup.save(fixture,WidgetStartupPolicy.STANDARD),"standard saved explicitly");
        check(WidgetStartup.revision(fixture)>revision,"newer choice supersedes async selection");
        check(!WidgetStartup.saveIfRevision(fixture,WidgetStartupPolicy.ROOT_SCRIPT,revision),"stale Root choice cannot supersede newer method");
        check(WidgetStartup.method(fixture)==WidgetStartupPolicy.STANDARD,"stale choice kept current method");
        check(!p.contains("ticket"),"selection invalidates pending request");
        check(p.getInt("attempted",-1)==boot,"selection cannot activate same-boot startup");
        check(WidgetStartup.save(fixture,WidgetStartupPolicy.OFF),"fixture disabled before renderer tests");
        SharedPreferences bootState=fixture.getSharedPreferences("boot_recovery_state",0);
        bootState.edit().putInt("widget_boot",boot).commit();
        for(int method:new int[]{WidgetStartupPolicy.LEGACY,WidgetStartupPolicy.OFF,WidgetStartupPolicy.STANDARD,WidgetStartupPolicy.ROOT_SCRIPT}){
            p.edit().putInt("method",method).commit();
            check(BootRecoveryCoordinator.hasPendingWidgets(fixture)==WidgetStartupPolicy.privilegedWidgets(method),
                    "legacy/root-only boot widget restore: "+method);
        }
        p.edit().putInt("method",WidgetStartupPolicy.OFF).commit();bootState.edit().clear().commit();
        String portable=new String(SettingsBackup.encode(SettingsBackup.capture(fixture)),java.nio.charset.StandardCharsets.UTF_8);
        check(!portable.contains(WidgetStartup.STORE)&&!portable.contains("fixture-only"),"startup consent and ticket excluded from portable backup");
        final int[] page={0},volume={0};
        PodWidgetDeckActivity.PodDeckView.Host host=new PodWidgetDeckActivity.PodDeckView.Host(){
            public int[] navigationPages(Context c){return new int[]{0,2};}
            public boolean clockShortcutsEnabled(){return false;}
            public void onExit(){}public void onMediaAction(String token,int a){}public void onVolume(int d){volume[0]++;}
            public void onPageChanged(int next){page[0]=next;}
            public String privilegeStatus(){return "Standard widget host";}public String controllerStatus(){return "Local widgets";}
            public PodWifiStatus.Snapshot wifiStatus(){return new PodWifiStatus.Snapshot(PodWifiStatus.DISCONNECTED,-1);}
            public int volumePercent(){return 50;}
        };
        check(host.navigationPages(fixture).length==2,"prototype exposes supported pages only");
        PodWidgetDeckActivity.PodDeckView view=new PodWidgetDeckActivity.PodDeckView(fixture,host);
        for(int side:new int[]{208,416,832}){
            int spec=View.MeasureSpec.makeMeasureSpec(side,View.MeasureSpec.EXACTLY);view.measure(spec,spec);view.layout(0,0,side,side);
            for(int id:new int[]{0,2}){view.setPage(id);Bitmap image=Bitmap.createBitmap(side,side,Bitmap.Config.ARGB_8888);
                view.draw(new Canvas(image));check(image.getPixel(side/2,side/2)!=0,"existing renderer drew page "+id);
                if(side==416){File directory=getTargetContext().getExternalFilesDir(null);check(directory!=null,"owned target artifact directory");
                    File file=new File(directory,"startup446-"+id+".png");
                    try(FileOutputStream stream=new FileOutputStream(file)){image.compress(Bitmap.CompressFormat.PNG,100,stream);}}
                image.recycle();view.cancelVolumeInput();}
        }
        int spec=View.MeasureSpec.makeMeasureSpec(416,View.MeasureSpec.EXACTLY);view.measure(spec,spec);view.layout(0,0,416,416);
        view.setPage(0);pointer(view,0,310,190);pointer(view,1,100,190);check(page[0]==2,"swipe reaches volume not unavailable Media");
        // The volume arc owns contacts on its dial; use the existing footer to leave it.
        pointer(view,0,SketchNavigation.LEFT_X,SketchNavigation.Y);pointer(view,1,SketchNavigation.LEFT_X,SketchNavigation.Y);
        check(page[0]==0,"footer returns to clock without changing audio");
        check(volume[0]==0,"navigation did not change audio");
        Activity owner=new Activity(){ {attachBaseContext(fixture);} };
        for (int flags = 0; flags < 8; flags++) {
            boolean bootOn = (flags & 1) != 0, deck = (flags & 2) != 0, allowed = (flags & 4) != 0;
            String hint = WidgetStartupControls.standardHint(bootOn, deck, allowed);
            check(hint.contains("Start on boot") == !bootOn && hint.contains("Widget Deck") == !deck
                    && hint.contains("Display over other apps") == !allowed
                    && hint.isEmpty() == (bootOn && deck && allowed), "All Standard prerequisites " + flags);
        }
        WidgetStartupControls controls=new WidgetStartupControls(owner);
        check(controls.findViewWithTag("widget-startup-method")!=null,"method selector accessible");
        check(WidgetStartup.method(fixture)==WidgetStartupPolicy.OFF,"opening settings does not choose or grant");
        for(int selected:new int[]{WidgetStartupPolicy.OFF,WidgetStartupPolicy.STANDARD,WidgetStartupPolicy.ROOT_SCRIPT}){
        p.edit().putInt("method",selected).commit();controls.refresh();
        for(int width:new int[]{320,640,1000}){
            controls.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(2000,View.MeasureSpec.AT_MOST));
            controls.layout(0,0,width,controls.getMeasuredHeight());check(controls.getMeasuredHeight()>0,"settings card measures "+width);
            check(controls.findViewWithTag("widget-startup-method").getHeight()>=PodUi.dp(owner,48),"method keeps a 48-unit target: "+selected+" / "+width);
            View allow=controls.findViewWithTag("widget-startup-permission");
            if(allow.getVisibility()==View.VISIBLE)check(allow.getHeight()>=PodUi.dp(owner,48),"permission action keeps a 48-unit target");
        }}
        p.edit().clear().commit();view.cancelVolumeInput();
    }
    private void pointer(View view,int action,float x,float y){long now=SystemClock.uptimeMillis();MotionEvent e=MotionEvent.obtain(now,now,action,x,y,0);try{view.onTouchEvent(e);}finally{e.recycle();}}
}
