package app.inairos.toolkit;

import android.app.*;
import android.content.*;
import android.content.res.Resources;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.lang.reflect.*;
import java.util.*;

/** Synthetic settings/layouts only. Refuses physical devices and never grants notification access. */
public final class WidgetSettingsInstrumentation extends Instrumentation {
    private int checks;
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle out=new Bundle();Throwable[] error={null};try{
        check(Build.VERSION.SDK_INT==35&&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),"owned API35 emulator only");
        runOnMainSync(()->{try{
            for(int[] size:new int[][]{{540,1080},{1440,1080},{1080,810},{1920,1080},{800,600}})verify(size[0],size[1]);
            navigation();
        }catch(Throwable t){error[0]=t;}});
        if(error[0]!=null)throw error[0];out.putString("result","PASS: "+checks+" widget gear, hidden-state, popup read-only, responsive and navigation-state checks");finish(-1,out);
    }catch(Throwable t){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(t));finish(0,out);}}
    private void verify(int width,int height)throws Exception{
        Context c=context(width,height);WidgetDeckSettingsActivity page=new WidgetDeckSettingsActivity();attach(page,c);
        Method build=WidgetDeckSettingsActivity.class.getDeclaredMethod("buildContent");build.setAccessible(true);View root=(View)build.invoke(page);
        measure(root,width,height);
        for(int id:new int[]{1,3,4,5,6,11}){
            View gear=root.findViewWithTag("widget-settings-"+id);check(gear!=null&&gear.isEnabled(),"gear present "+id);
            check(gear.getWidth()==PodUi.dp(c,48)&&gear.getHeight()==((View)gear.getParent()).getHeight()&&gear.getHeight()>=PodUi.dp(c,36),
                    "gear target is 48 wide and spans the inset, title line and status gap");
            ViewGroup group=(ViewGroup)gear.getParent();View title=group.getChildAt(0);
            check(gear.getLeft()-title.getRight()==PodUi.dp(c,4),"gear immediately follows name");
            check(gear.getRight()<=group.getWidth()&&gear.getTop()>=0,"gear stays inside title row");
        }
        for(int id:new int[]{0,2,7})check(root.findViewWithTag("widget-settings-"+id)==null,"no unused gear placeholder "+id);
        check(root.findViewWithTag("widget-setup-android")==null&&root.findViewWithTag("widget-setup-qr")==null,"setup launch duplicates removed");
        check(root.findViewWithTag("widget-setup-preview")==null&&root.findViewWithTag("widget-preview-"+AppPreferences.WidgetPage.QR.id)!=null,"preview opens from each row; the separate page is gone");
        int[] calls={0,0};WidgetPageRow hidden=new WidgetPageRow(c,"Media Controls",0,false,false,true,true,()->calls[1]++,()->calls[1]++,()->calls[1]++,()->calls[1]++);
        hidden.setSettingsAction("Media Controls settings",()->calls[0]++);measure(hidden,Math.min(width,PodUi.dp(c,500)),PodUi.dp(c,160));hidden.settings.performClick();
        check(calls[0]==1&&calls[1]==0&&hidden.settings.isEnabled(),"hidden gear is independent of visibility/order/preferred");
        // Media Controls setup is a page: live read-only Pod preview beside the connection settings.
        FakeActions actions=new FakeActions();MediaLivePreview mediaPreview=new MediaLivePreview(c);MediaControlsSettingsView media=new MediaControlsSettingsView(c,mediaPreview,actions);
        mediaPreview.show(null);measure(media,width,height);
        View caption=media.findViewWithTag("media-preview-caption");check(caption!=null&&caption.getHeight()>0,"media preview read-only caption visible "+width);
        check(mediaPreview.getWidth()==mediaPreview.getHeight()&&mediaPreview.getWidth()>PodUi.dp(c,100),"media preview is a readable square "+width);
        check(!mediaPreview.isClickable()&&!mediaPreview.isFocusable()&&!((View)mediaPreview.getParent()).dispatchTouchEvent(android.view.MotionEvent.obtain(0,0,0,1,1,0)),"media preview cannot send Pod actions");
        check(media.findViewWithTag("media-settings-done")==null,"page has no popup Done button");
        media.refresh();measure(media,width,height);check(actions.changed==0&&actions.notif==0,"construct/refresh/measure never mutate settings or grant access");
        for(String tag:new String[]{"media-settings-network","media-settings-notification"}){View v=media.findViewWithTag(tag);check(v.getHeight()>=PodUi.dp(c,48)&&v.getWidth()>0,"media control keeps a 48-unit target "+tag);}
        findText(media,"Paired devices").performClick();findText(media,"ADB devices").performClick();media.findViewWithTag("media-settings-notification").performClick();
        check(actions.paired==1&&actions.adb==1&&actions.notif==1,"explicit settings navigation calls exact routes");
        ((Switch)media.findViewWithTag("media-settings-network")).performClick();check(actions.changed==1,"network changes only on explicit control");media.refresh();check(actions.changed==1,"refresh after toggle does not repeat command");
        mediaPreview.release();
        // The floating preview reserves room for its tallest page note so the circle keeps one size while paging.
        int noteRoom=WidgetPreviewDialog.tallestPageNote(c,Math.min(width,PodUi.dp(c,480)));
        TextView oneNote=PodUi.readingText(c,WidgetPreviewDialog.pageNote(0,true),13,PodUi.SECONDARY);oneNote.setLineSpacing(0,1.08f);oneNote.measure(exact(Math.min(width,PodUi.dp(c,480))),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        check(noteRoom>=oneNote.getMeasuredHeight()&&noteRoom==WidgetPreviewDialog.tallestPageNote(c,Math.min(width,PodUi.dp(c,480))),"preview note reserve covers every page note and is stable");
        if(width==540||width==1440||width==1920){save(root,width,height,"deck591-"+width+".png");save(media,width,height,"media607-"+width+".png");}
    }
    private void navigation()throws Exception{
        check(ToolkitNavigation.parentFor(QrCardSettingsActivity.class)==WidgetDeckSettingsActivity.class,"QR direct parent");
        check(ToolkitNavigation.parentFor(AndroidWidgetSettingsActivity.class)==WidgetDeckSettingsActivity.class,"Android Widget direct parent");
        check(ToolkitNavigation.parentFor(MediaControlsSettingsActivity.class)==WidgetDeckSettingsActivity.class,"Media Controls direct parent");
        check(ToolkitNavigation.parentFor(TvRemoteSetupActivity.class)==MediaControlsSettingsActivity.class,"paired devices direct parent");
        check(ToolkitNavigation.parentFor(AdbDevicesActivity.class)==MediaControlsSettingsActivity.class,"ADB devices direct parent");
        check(ToolkitNavigation.parentFor(Ai3dAppsActivity.class)==SettingsHubActivity.class,"AI rules direct parent");
        check(ToolkitNavigation.parentFor(GuideActivity.class)==GestureModesActivity.class,"guide direct parent");  // Custom gestures
        check(ToolkitNavigation.parentFor(PodWidgetDeckActivity.class)==null&&ToolkitNavigation.parentFor(RootlessWidgetActivity.class)==null&&ToolkitNavigation.parentFor(MainActivity.class)==null,"Pod hosts and root main behavior excluded");
        Context c=context(1440,1080);LinearLayout root=new LinearLayout(c);root.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll=new ScrollView(c);scroll.setTag("synthetic-list");LinearLayout body=new LinearLayout(c);body.setOrientation(LinearLayout.VERTICAL);EditText secret=new EditText(c);secret.setText("SYNTHETIC-NEVER-SAVE-THIS-QR-PASSWORD");body.addView(secret);body.setMinimumHeight(2200);scroll.addView(body);root.addView(scroll,new LinearLayout.LayoutParams(-1,-1));measure(root,1440,1080);
        scroll.scrollTo(0,500);Bundle saved=ToolkitNavigation.captureScroll(root);scroll.scrollTo(0,0);check(ToolkitNavigation.restoreScroll(root,saved)&&scroll.getScrollY()==500,"scroll position restored");
        Parcel parcel=Parcel.obtain();parcel.writeBundle(saved);byte[] data=parcel.marshall();parcel.recycle();
        check(!contains(data,"SYNTHETIC-NEVER-SAVE-THIS-QR-PASSWORD".getBytes(java.nio.charset.StandardCharsets.UTF_16LE)),"scroll snapshot excludes form contents");
        Bundle invalid=new Bundle();invalid.putStringArrayList("keys",new ArrayList<>(List.of("synthetic-list")));check(ToolkitNavigation.restoreScroll(root,invalid),"malformed scroll state handled");
    }
    private static final class FakeActions implements MediaControlsSettingsView.Actions{
        boolean enabled=true;int changed,paired,adb,notif,done;
        public boolean networkEnabled(){return enabled;}public boolean notificationGranted(){return false;}public String castStatus(){return "Waiting for notification access";}
        public void networkChanged(boolean next){enabled=next;changed++;}public void pairedDevices(){paired++;}public void receivers(){}public void adbDevices(){adb++;}public void notificationAccess(){notif++;}
    }
    private Context context(int width,int height){Context base=getTargetContext();android.util.DisplayMetrics metrics=new android.util.DisplayMetrics();metrics.setTo(base.getResources().getDisplayMetrics());metrics.widthPixels=width;metrics.heightPixels=height;
        Resources resources=new Resources(base.getAssets(),metrics,new android.content.res.Configuration(base.getResources().getConfiguration())){@Override public android.util.DisplayMetrics getDisplayMetrics(){return metrics;}};
        WindowManager manager=(WindowManager)Proxy.newProxyInstance(WindowManager.class.getClassLoader(),new Class[]{WindowManager.class},(p,m,a)->{if(m.getName().equals("getCurrentWindowMetrics")||m.getName().equals("getMaximumWindowMetrics"))return new WindowMetrics(new Rect(0,0,width,height),WindowInsets.CONSUMED);throw new AssertionError("Unexpected window operation "+m.getName());});
        return new ContextWrapper(base){@Override public Resources getResources(){return resources;}@Override public Context getApplicationContext(){return this;}@Override public SharedPreferences getSharedPreferences(String name,int mode){return base.getSharedPreferences("widget591_fixture_"+name,mode);}@Override public Object getSystemService(String name){return WINDOW_SERVICE.equals(name)?manager:DISPLAY_SERVICE.equals(name)?null:super.getSystemService(name);}@Override public Display getDisplay(){throw new UnsupportedOperationException("Synthetic window");}};
    }
    private void attach(Activity page,Context c)throws Exception{Method method=ContextWrapper.class.getDeclaredMethod("attachBaseContext",Context.class);method.setAccessible(true);method.invoke(page,c);framework(page,"mWindow",org.lsposed.hiddenapibypass.HiddenApiBypass.newInstance(Class.forName("com.android.internal.policy.PhoneWindow"),new ContextThemeWrapper(c,R.style.Theme_INAIROSToolkit)));framework(page,"mWindowManager",c.getSystemService(Context.WINDOW_SERVICE));framework(page,"mUiThread",Thread.currentThread());page.setTheme(R.style.Theme_INAIROSToolkit);}
    private void framework(Activity page,String name,Object value)throws Exception{for(Field f:org.lsposed.hiddenapibypass.HiddenApiBypass.getInstanceFields(Activity.class))if(f.getName().equals(name)){f.setAccessible(true);f.set(page,value);return;}throw new NoSuchFieldException(name);}
    private View findText(View v,String text){if(v instanceof Button b&&b.getText().toString().startsWith(text))return v;if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++){View found=findText(g.getChildAt(i),text);if(found!=null)return found;}return null;}
    private void measure(View view,int w,int h){for(int i=0;i<3;i++){view.measure(exact(w),exact(h));view.layout(0,0,w,h);}}
    private void save(View view,int w,int h,String name)throws Exception{Bitmap image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);view.draw(new Canvas(image));try(FileOutputStream file=new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null),name))){image.compress(Bitmap.CompressFormat.PNG,100,file);}image.recycle();}
    private static boolean contains(byte[] data,byte[] needle){outer:for(int i=0;i<=data.length-needle.length;i++){for(int j=0;j<needle.length;j++)if(data[i+j]!=needle[j])continue outer;return true;}return false;}
    private static int exact(int n){return View.MeasureSpec.makeMeasureSpec(n,View.MeasureSpec.EXACTLY);}
    private void check(boolean yes,String message){if(!yes)throw new AssertionError(message);checks++;}
}
