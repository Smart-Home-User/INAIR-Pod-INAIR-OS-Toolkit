package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import org.json.*;

/** Owned-emulator only, synthetic window contexts and preferences; never invokes a reset/backend. */
public final class CompactPagesInstrumentation extends Instrumentation {
    private int checks;private boolean baseline;private JSONObject sizes=new JSONObject();
    @Override public void onCreate(Bundle args){super.onCreate(args);baseline=args!=null&&"true".equals(args.getString("baseline"));start();}
    @Override public void onStart(){
        Bundle out=new Bundle();Throwable[] error={null};
        try{
            check(Build.VERSION.SDK_INT==35&&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),"owned API35 emulator only");
            runOnMainSync(()->{try{
                for(int[] size:new int[][]{{540,1080},{1440,1080},{1080,810},{1920,1080},{800,600}})
                    for(String name:new String[]{"remapping","backup","deck"})verify(name,size[0],size[1]);
            }catch(Throwable t){error[0]=t;}});
            if(error[0]!=null)throw error[0];
            try(FileWriter file=new FileWriter(new File(getTargetContext().getExternalFilesDir(null),baseline?"compact-baseline.json":"compact-results.json"))){file.write(sizes.toString(2));}
            out.putString("result","PASS: "+checks+" compact-page fit, reachable controls and preference-preservation checks");finish(-1,out);
        }catch(Throwable t){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(t));finish(0,out);}
    }
    private void verify(String name,int width,int height)throws Exception{
        Context c=context(width,height);Activity page=switch(name){case "remapping"->new ButtonRemappingActivity();case "backup"->new BackupRestoreActivity();default->new WidgetDeckSettingsActivity();};
        Method attach=ContextWrapper.class.getDeclaredMethod("attachBaseContext",Context.class);attach.setAccessible(true);attach.invoke(page,c);
        framework(page,"mWindow",org.lsposed.hiddenapibypass.HiddenApiBypass.newInstance(Class.forName("com.android.internal.policy.PhoneWindow"),new ContextThemeWrapper(c,R.style.Theme_INAIROSToolkit)));
        framework(page,"mWindowManager",c.getSystemService(Context.WINDOW_SERVICE));framework(page,"mUiThread",Thread.currentThread());page.setTheme(R.style.Theme_INAIROSToolkit);
        Method build=page.getClass().getDeclaredMethod(name.equals("backup")?"content":"buildContent");build.setAccessible(true);View root=(View)build.invoke(page);
        for(int i=0;i<3;i++){root.measure(exact(width),exact(height));root.layout(0,0,width,height);}
        ScrollView scroll=findScroll(root);check(scroll!=null&&scroll.getHeight()>0,"scroll viewport remains usable "+name);
        JSONObject row=new JSONObject().put("content",scroll.getChildAt(0).getHeight()).put("viewport",scroll.getHeight()).put("scale",PodUi.scale(c));
        sizes.put(name+"-"+width+"x"+height,row);
        Map<String,?> before=new HashMap<>(c.getSharedPreferences("inair_os_toolkit",0).getAll());
        if(!baseline){
            if(name.equals("remapping")){
                for(String title:new String[]{"Long-press Home","Center touch + Home tap","Center touch + Volume tap","Top-center edge hold","Bottom-center edge hold","Left-center edge hold","Right-center edge hold"})
                    check(findText(root,title)!=null,"mapping remains present: "+title);
                check(countText(root,"Both window modes · 2D & 3D:")+countText(root,"Single-window · 2D")>=7
                        &&countText(root,"Both window modes · 2D & 3D:")+countText(root,"Multi-window · 2D")>=7,
                        "Each external source shows matching or separate mode assignments");
                check(root.findViewWithTag("remapping-service-shortcut")!=null&&root.findViewWithTag("remapping-widget-screenshots")!=null,"top toggles retained");
                // Edge-card actions hug their text at every size (no theme minimum-width padding).
                for(String tag:new String[]{"remapping-touch-zones","remapping-edge-reset"}){
                    android.widget.Button b=root.findViewWithTag(tag);
                    int hug=(int)Math.ceil(b.getPaint().measureText(b.getText().toString()))+b.getPaddingLeft()+b.getPaddingRight();
                    check(b.getWidth()<=Math.max(hug,PodUi.dp(c,48))+2,"edge action hugs its text "+tag+" "+width+"x"+height+": "+b.getWidth()+" vs "+hug);
                }
            }else if(name.equals("backup")){
                for(String label:new String[]{"Back up settings","Restore settings","Reset preferences","Erase all Toolkit app data"})check(findText(root,label)!=null,"backup/reset action retained "+label);
                check(findText(root,"Anyone with an unencrypted backup")!=null,"trusted storage warning stays visible");
                View toggle=root.findViewWithTag("backup-contents-disclosure"),contents=root.findViewWithTag("backup-contents-body");
                check(toggle!=null&&contents!=null&&contents.getVisibility()==View.GONE,"backup disclosure starts collapsed");
                toggle.performClick();root.measure(exact(width),exact(height));root.layout(0,0,width,height);
                check(contents.getVisibility()==View.VISIBLE&&contents.getHeight()>0,"backup disclosure opens");
                toggle.performClick();root.measure(exact(width),exact(height));root.layout(0,0,width,height);
                check(contents.getVisibility()==View.GONE,"backup disclosure closes");
            }else{
                for(String tag:new String[]{"widget-settings-"+AppPreferences.WidgetPage.ANDROID.id,
                        "widget-settings-"+AppPreferences.WidgetPage.QR.id,"widget-preview-"+AppPreferences.WidgetPage.QR.id,
                        "widget-page-reset-order","widget-page-show-all","widget-wake-switch",
                        "widget-startup-method"})
                    check(root.findViewWithTag(tag)!=null,"deck control retained "+tag);
                for(AppPreferences.WidgetPage pageType:new AppPreferences.WidgetPage[]{
                        AppPreferences.WidgetPage.ANDROID,AppPreferences.WidgetPage.QR}){
                    View gear=root.findViewWithTag("widget-settings-"+pageType.id);
                    check(gear.isEnabled()&&gear.getWidth()>=PodUi.dp(c,48)
                            &&gear.getHeight()>=PodUi.dp(c,36),"Per-page setup gear keeps a 48-wide, title-block-tall target: "+pageType);
                }
                check(isDescendant(root.findViewWithTag("widget-preview-"+AppPreferences.WidgetPage.QR.id),scroll),"Row Preview link scrolls with content");
                check(isDescendant(root.findViewWithTag("widget-settings-"+AppPreferences.WidgetPage.ANDROID.id),scroll)
                        &&isDescendant(root.findViewWithTag("widget-settings-"+AppPreferences.WidgetPage.QR.id),scroll),
                        "Per-page setup gears scroll with their rows");
            }
            // Button remapping's toggles and card-header actions are owner-approved compact 36-unit
            // controls (ButtonRemappingActivity.HEADER_ACTION_DP, builds 621-622); the other compact pages keep the 48-unit minimum.
            checkTargets(root,c,name.equals("remapping")?36:48);
        }
        root.measure(exact(width),exact(height));root.layout(0,0,width,height);
        check(before.equals(c.getSharedPreferences("inair_os_toolkit",0).getAll()),"measuring page preserves settings "+name);
        if(!baseline&&width==1440){
            int contentHeight=scroll.getChildAt(0).getHeight();
            for(int next:new int[]{800,1920,1440}){
                for(int repeat=0;repeat<3;repeat++){root.measure(exact(next),exact(height));root.layout(0,0,next,height);}
                if(name.equals("deck"))check(countTag(root,"widget-preview-"+AppPreferences.WidgetPage.QR.id)==1&&countTag(root,"widget-page-rows")==1
                        &&countTag(root,"widget-settings-"+AppPreferences.WidgetPage.ANDROID.id)==1
                        &&countTag(root,"widget-settings-"+AppPreferences.WidgetPage.QR.id)==1,
                        "resize preserves deck sections and setup targets exactly once");
                if(name.equals("backup"))check(countAction(root,"Back up settings")==1&&countAction(root,"Erase all Toolkit app data")==1,"resize preserves backup actions exactly once");
                check(before.equals(c.getSharedPreferences("inair_os_toolkit",0).getAll()),"live resize preserves settings "+name);
            }
            check(contentHeight==scroll.getChildAt(0).getHeight(),"stable height after narrow/wide round trip "+name);
        }
        if((width==540||width==1440||width==1920)&&height==1080){
            save(root,width,height,(baseline?"baseline-":"compact-")+name+"-"+width+".png");
            if(width==1440&&!baseline){View content=scroll.getChildAt(0);save(content,content.getWidth(),Math.min(content.getHeight(),2700),"compact-"+name+"-content.png");}
        }
    }
    private Context context(int width,int height){
        Context base=getTargetContext();android.util.DisplayMetrics metrics=new android.util.DisplayMetrics();metrics.setTo(base.getResources().getDisplayMetrics());metrics.widthPixels=width;metrics.heightPixels=height;
        Resources resources=new Resources(base.getAssets(),metrics,new android.content.res.Configuration(base.getResources().getConfiguration())){@Override public android.util.DisplayMetrics getDisplayMetrics(){return metrics;}};
        WindowManager manager=(WindowManager)Proxy.newProxyInstance(WindowManager.class.getClassLoader(),new Class[]{WindowManager.class},(p,m,a)->{
            if(m.getName().equals("getCurrentWindowMetrics")||m.getName().equals("getMaximumWindowMetrics"))return new WindowMetrics(new Rect(0,0,width,height),WindowInsets.CONSUMED);
            throw new AssertionError("Unexpected window operation "+m.getName());});
        return new ContextWrapper(base){
            @Override public Resources getResources(){return resources;}
            @Override public Context getApplicationContext(){return this;}
            @Override public SharedPreferences getSharedPreferences(String name,int mode){return base.getSharedPreferences("compact590_fixture_"+name,mode);}
            @Override public Object getSystemService(String name){return WINDOW_SERVICE.equals(name)?manager:DISPLAY_SERVICE.equals(name)?null:super.getSystemService(name);}
            @Override public Display getDisplay(){throw new UnsupportedOperationException("Synthetic window");}
        };
    }
    private void checkTargets(View view,Context c,int minimumDp){
        if(view.getVisibility()!=View.VISIBLE)return;
        if(view instanceof Button||view instanceof Switch){
            check(view.getWidth()>0&&view.getHeight()>=PodUi.dp(c,minimumDp),"target size "+(view instanceof TextView t?t.getText():view.getTag()));
            ViewGroup parent=(ViewGroup)view.getParent();check(view.getLeft()>=0&&view.getRight()<=parent.getWidth(),"target stays within parent");
        }
        if(view instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)checkTargets(g.getChildAt(i),c,minimumDp);
    }
    private ScrollView findScroll(View v){if(v instanceof ScrollView s)return s;if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++){ScrollView s=findScroll(g.getChildAt(i));if(s!=null)return s;}return null;}
    private View findText(View v,String text){if(v instanceof TextView t&&t.getText().toString().contains(text))return v;if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++){View f=findText(g.getChildAt(i),text);if(f!=null)return f;}return null;}
    private int countText(View v,String text){int count=v instanceof TextView t&&t.getText().toString().contains(text)?1:0;if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)count+=countText(g.getChildAt(i),text);return count;}
    private int countTag(View v,String tag){int count=tag.equals(v.getTag())?1:0;if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)count+=countTag(g.getChildAt(i),tag);return count;}
    private int countAction(View v,String label){int count=v instanceof Button b&&label.contentEquals(b.getText())?1:0;if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)count+=countAction(g.getChildAt(i),label);return count;}
    private boolean isDescendant(View child,View parent){while(child!=null){if(child==parent)return true;child=child.getParent() instanceof View v?v:null;}return false;}
    private void framework(Activity a,String name,Object value)throws Exception{for(Field f:org.lsposed.hiddenapibypass.HiddenApiBypass.getInstanceFields(Activity.class))if(f.getName().equals(name)){f.setAccessible(true);f.set(a,value);return;}throw new NoSuchFieldException(name);}
    private void save(View view,int w,int h,String name)throws Exception{Bitmap bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);view.draw(new Canvas(bitmap));try(FileOutputStream file=new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null),name))){bitmap.compress(Bitmap.CompressFormat.PNG,100,file);}bitmap.recycle();}
    private static int exact(int v){return View.MeasureSpec.makeMeasureSpec(v,View.MeasureSpec.EXACTLY);}
    private void check(boolean okay,String message){if(!okay)throw new AssertionError(message);checks++;}
}
