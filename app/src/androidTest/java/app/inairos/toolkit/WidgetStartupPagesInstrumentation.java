package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/** Owned emulator, detached ordinary Activity and synthetic renders; not a real boot. */
@androidx.annotation.RequiresApi(34)
public final class WidgetStartupPagesInstrumentation extends Instrumentation {
    private int checks;
    private Context fixture;
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        check("1".equals(Class.forName("android.os.SystemProperties").getMethod("get",String.class)
                .invoke(null,"ro.kernel.qemu"))&&Build.MODEL.contains("sdk"),"owned emulator only");
        AtomicReference<Throwable> error=new AtomicReference<>();
        runOnMainSync(()->{try{tests();}catch(Throwable failure){error.set(failure);}});
        if(error.get()!=null)throw new AssertionError(error.get());
        result.putString("result","PASS: "+checks+" waiting-only host, hidden/preferred, fixed status, failure/late recovery, render/Close and no backend checks; emulator only");finish(-1,result);
    }catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}}
    private void tests()throws Exception{
        fixture=new ContextWrapper(getTargetContext()){
            public Context getApplicationContext(){return this;}
            public Context createDeviceProtectedStorageContext(){return this;}
            public SharedPreferences getSharedPreferences(String name,int mode){return getBaseContext().getSharedPreferences("startup451_fixture_"+name,mode);}
        };
        SharedPreferences prefs=fixture.getSharedPreferences("inair_os_toolkit",0);
        for(int mask=0;mask<4;mask++){
            Set<String> hidden=new HashSet<>();if((mask&1)==0)hidden.add("0");if((mask&2)==0)hidden.add("2");
            prefs.edit().clear().putStringSet("hidden_widget_pages",hidden).putInt("home_widget_page",1)
                    .putString("widget_page_order","2,0,1,3,4,5,6,7,8,9,10").commit();
            RootlessWidgetActivity host=host();
            check(field(host,"startupContent") instanceof WidgetStartupWaitingView,"every enabled subset shows waiting, not two temporary pages");
            check(host.page()==WidgetPages.REMOTE_CONTROLS,"legacy Preferred Media migrates to Remote Controls");
            check(prefs.getInt("home_widget_page",-1)==WidgetPages.REMOTE_CONTROLS
                    &&prefs.getStringSet("hidden_widget_pages",Set.of()).equals(hidden),"migration keeps hidden pages");
            java.util.Map<String,?> migrated = new java.util.HashMap<>(prefs.getAll());
            check(host().page()==WidgetPages.REMOTE_CONTROLS&&prefs.getAll().equals(migrated),
                    "waiting leaves migrated preferences untouched");
            check(field(host,"waiting")==field(host,"startupContent"),"no page renderer or status monitors created");
        }
        prefs.edit().clear().putInt("home_widget_page",2).commit();check(host().page()==2,"Preferred Volume used only for full deck");
        prefs.edit().putStringSet("hidden_widget_pages",Set.of("2")).commit();check(host().page()!=2,"hidden Preferred cannot be chosen");
        prefs.edit().putString("privilege_mode","NONE").putBoolean("controller_requested",true).putBoolean("start_on_boot",true).commit();
        check(AppPreferences.getPrivilegeMode(fixture)==AppPreferences.PrivilegeMode.SHIZUKU,"legacy NONE preserves the existing Shizuku default, never requests Root");
        check(ControlOverlayService.widgetStartupProgress(fixture)==WidgetStartupProgress.WAIT_SERVICE,"no service is not mislabeled connected after legacy mode normalization");
        prefs.edit().putString("privilege_mode","ROOT").putBoolean("controller_requested",false).commit();
        check(ControlOverlayService.widgetStartupProgress(fixture)==WidgetStartupProgress.SERVICE_OFF,"explicit Stop shown, no implicit start");
        prefs.edit().putBoolean("controller_requested",true).putBoolean("start_on_boot",true).commit();
        check(ControlOverlayService.widgetStartupProgress(fixture)==WidgetStartupProgress.WAIT_SERVICE,"absent service is not reported as ready");
        final int[] closed={0};WidgetStartupWaitingView view=new WidgetStartupWaitingView(fixture,()->closed[0]++);
        for(boolean root:new boolean[]{false,true})for(WidgetStartupProgress progress:WidgetStartupProgress.values()){
            view.setProgress(progress,root);
            String accessible=view.getChildAt(0).getContentDescription().toString();
            check(accessible.contains(progress.title)&&accessible.contains(progress.line1())&&accessible.contains(progress.line2),"accessible fixed status matches visible state");
            check(view.getChildCount()==2,"only artwork and real Close, no fake counter/navigation");
            check(view.getChildAt(0).getAccessibilityLiveRegion()==View.ACCESSIBILITY_LIVE_REGION_POLITE,"status changes use a polite accessible live region");
            render(view,416,"startup451-"+(root?"root-":"shizuku-")+progress.name().toLowerCase(java.util.Locale.ROOT)+".png");
        }
        view.setProgress(WidgetStartupProgress.SHIZUKU_UNAVAILABLE,false);
        view.setProgress(WidgetStartupProgress.CONNECTING,false);
        check(view.getChildAt(0).getContentDescription().toString().contains("Connecting Toolkit controls"),"late real connection replaces failure guidance");
        view.setProgress(WidgetStartupProgress.OPENING,false);
        check(!view.getChildAt(0).getContentDescription().toString().contains("ready to use"),"opening request is not surface success");
        for(int size:new int[]{208,416,832}){
            render(view,size,"startup451-size-"+size+".png");
            Button close=view.findViewWithTag("startup-wait-close");
            check(close!=null&&close.isEnabled()&&close.getContentDescription().toString().equals("Close widgets"),"accessible Close remains enabled in every state");
            check(close.getWidth()==Math.round(48f*size/416f),"scaled Close target");
            check(Math.abs((close.getLeft()+close.getRight())/2f-size*320f/416f)<2f,"Close matches header position");
        }
        view.findViewWithTag("startup-wait-close").performClick();check(closed[0]==1,"Close dispatches once");
        RootlessWidgetActivity failed=host();set(failed,"handoffAttempted",true);invoke(failed,"refreshProgress");
        check(((WidgetStartupWaitingView)field(failed,"waiting")).getChildAt(0).getContentDescription().toString().contains("Widgets couldn't open"),"failed one-shot handoff is actionable, not endless opening");
        set(failed,"handoffPending",true);invoke(failed,"refreshProgress");
        check(((WidgetStartupWaitingView)field(failed,"waiting")).getChildAt(0).getContentDescription().toString().contains("Opening your widgets"),"opening appears only during pending handoff");
        prefs.edit().putBoolean("controller_requested",false).commit();invoke(failed,"refreshProgress");
        check(((WidgetStartupWaitingView)field(failed,"waiting")).getChildAt(0).getContentDescription().toString().contains("service is stopped"),"Stop beats pending opening status");
        prefs.edit().putBoolean("controller_requested",true).commit();
        RootlessWidgetActivity delayed=host();set(delayed,"active",true);
        set(delayed,"progressBeganElapsed",android.os.SystemClock.elapsedRealtime()-61_000L);invoke(delayed,"refreshProgress");
        check(((WidgetStartupWaitingView)field(delayed,"waiting")).getChildAt(0).getContentDescription().toString().contains("Startup needs attention"),"a prolonged individual stage shows guidance");
        prefs.edit().putBoolean("controller_requested",false).commit();invoke(delayed,"refreshProgress");
        prefs.edit().putBoolean("controller_requested",true).commit();invoke(delayed,"refreshProgress");
        check(((WidgetStartupWaitingView)field(delayed,"waiting")).getChildAt(0).getContentDescription().toString().contains("Waiting for Toolkit service"),"new real stage gets its own deadline, not old slow-state guidance");
        ((android.os.Handler)field(delayed,"main")).removeCallbacksAndMessages(null);set(delayed,"active",false);
        check(!ControlOverlayService.isRunning()&&!rikka.shizuku.Shizuku.pingBinder(),"status content starts no service or server");
        prefs.edit().clear().commit();
    }
    private RootlessWidgetActivity host()throws Exception{
        RootlessWidgetActivity host=new RootlessWidgetActivity();Method attach=ContextWrapper.class.getDeclaredMethod("attachBaseContext",Context.class);
        attach.setAccessible(true);attach.invoke(host,fixture);invoke(host,"createStartupContent");return host;
    }
    private void render(View view,int size,String name)throws Exception{
        int spec=View.MeasureSpec.makeMeasureSpec(size,View.MeasureSpec.EXACTLY);view.measure(spec,spec);view.layout(0,0,size,size);
        Bitmap bitmap=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);try{
            view.draw(new Canvas(bitmap));check(bitmap.getPixel(size/2,size/2)!=0,"circular backdrop drawn");
            check(android.graphics.Color.alpha(bitmap.getPixel(0,0))==0,"outside circle stays transparent");
            try(FileOutputStream file=new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null),name))){bitmap.compress(Bitmap.CompressFormat.PNG,100,file);}
        }finally{bitmap.recycle();}
    }
    private static void invoke(Object object,String name)throws Exception{Method method=object.getClass().getDeclaredMethod(name);method.setAccessible(true);method.invoke(object);}
    private static Object field(Object object,String name)throws Exception{Field field=object.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(object);}
    private static void set(Object object,String name,Object value)throws Exception{Field field=object.getClass().getDeclaredField(name);field.setAccessible(true);field.set(object,value);}
    private void check(boolean value,String label){checks++;if(!value)throw new AssertionError(label);}
}
