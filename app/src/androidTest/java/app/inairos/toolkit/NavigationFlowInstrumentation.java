package app.inairos.toolkit;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

/** Real emulator Activities, synthetic edits only. No Save, permission grant, backend or display change. */
public final class NavigationFlowInstrumentation extends Instrumentation {
    private Activity host;private int checks;
    private static final String CANARY="SYNTHETIC-QR591-DO-NOT-PERSIST-SECRET";
    @Override public void onCreate(Bundle state){super.onCreate(state);start();}
    @Override public void onStart(){Bundle out=new Bundle();try{
        check(Build.VERSION.SDK_INT==35&&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),"owned API35 emulator only");
        for(Class<? extends Activity> type:List.of(CustomGesturesActivity.class,WindowLayoutAppsActivity.class,Ai3dAppsActivity.class,QrCardSettingsActivity.class))verify(type);
        verifyDeck();
        out.putString("result","PASS: "+checks+" real-Activity menu-first Back, dirty/discard/cancel, QR recreation and no-secret saved-state checks");finish(-1,out);
    }catch(Throwable t){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(t));finish(0,out);}finally{if(host!=null)main(()->host.finish());}}
    private void verify(Class<? extends Activity> type)throws Exception{
        host=startActivitySync(new Intent(getTargetContext(),type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));waitForIdleSync();
        main(()->{
            check(!host.isFinishing(),"editor opened: "+type.getSimpleName());
            ToolkitActivity page=(ToolkitActivity)host;check(!page.hasUnsavedChanges(),"fresh editor is clean");
            if(host instanceof CustomGesturesActivity){Object panel=field(host,"settingsPanel");((Switch)field(panel,"cursorSwitch")).performClick();}
            else if(host instanceof WindowLayoutAppsActivity){Object current=field(host,"draftDefault");set(host,"draftDefault",current==AppPreferences.WindowLayout.LANDSCAPE?AppPreferences.WindowLayout.PORTRAIT:AppPreferences.WindowLayout.LANDSCAPE);}
            else if(host instanceof Ai3dAppsActivity){
                @SuppressWarnings("unchecked") Map<String,Integer> draft=(Map<String,Integer>)field(host,"draft");int old=draft.getOrDefault("com.android.chrome",Ai3dRules.UNCHANGED);draft.put("com.android.chrome",old==Ai3dRules.ENABLE?Ai3dRules.DISABLE:Ai3dRules.ENABLE);((Ai3dAppsView)field(host,"content")).setRules(draft);
            }else if(host instanceof QrCardSettingsActivity){((EditText)field(host,"primaryField")).setText(CANARY);((EditText)field(host,"secondaryField")).setText(CANARY);}
            check(page.hasUnsavedChanges(),"synthetic edit stays draft");
            if(host instanceof WindowLayoutAppsActivity){
                PodUi.Selector selector=(PodUi.Selector)field(host,"defaultSelector");selector.getChildAt(0).performClick();check(selector.isOpen(),"layout selector opened");
                backButton(host.getWindow().getDecorView()).performClick();check(!selector.isOpen()&&field(page,"discardDialog")==null&&!host.isFinishing(),"header Back closes selector before draft prompt");
            }
        });
        // Exercise the platform key route as well as the shared header handler on API35.
        sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);waitForIdleSync();
        main(()->{
            ToolkitActivity page=(ToolkitActivity)host;AlertDialog dialog=(AlertDialog)field(page,"discardDialog");check(dialog!=null&&dialog.isShowing()&&!host.isFinishing(),"system Back protects draft");
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();check(page.hasUnsavedChanges()&&!host.isFinishing(),"Keep editing preserves draft");
            if(host instanceof QrCardSettingsActivity){
                Bundle saved=new Bundle();Method save=ToolkitActivity.class.getDeclaredMethod("onSaveInstanceState",Bundle.class);save.setAccessible(true);save.invoke(host,saved);
                Parcel parcel=Parcel.obtain();parcel.writeBundle(saved);byte[] bytes=parcel.marshall();parcel.recycle();
                check(!contains(bytes,CANARY.getBytes(StandardCharsets.UTF_16LE))&&!contains(bytes,CANARY.getBytes(StandardCharsets.UTF_8)),"QR form excluded from saved-state Parcel");
                for(String name:new String[]{"labelField","primaryField","secondaryField","extraField","setupUrlField","identityField","anonymousField","domainField"})check(!((EditText)field(host,name)).isSaveEnabled(),"QR field automatic saving disabled");
            }
        });
        if(type==QrCardSettingsActivity.class){
            Activity old=host;ActivityMonitor monitor=addMonitor(type.getName(),null,false);main(old::recreate);
            Activity replacement=waitForMonitorWithTimeout(monitor,7000);removeMonitor(monitor);check(replacement!=null&&replacement!=old,"QR Activity recreated");host=replacement;waitForIdleSync();
            main(()->{check(CANARY.contentEquals(((EditText)field(host,"primaryField")).getText()),"QR draft retained in memory across recreation");check(((ToolkitActivity)host).hasUnsavedChanges(),"retained QR draft still marked dirty");});
        }
        CaptureLaunch capture=new CaptureLaunch();boolean[] rootTask={false};
        main(()->{
            ToolkitActivity page=(ToolkitActivity)host;Button back=backButton(host.getWindow().getDecorView());check(back!=null,"header Back reachable");back.performClick();
            AlertDialog dialog=(AlertDialog)field(page,"discardDialog");check(dialog!=null&&dialog.isShowing(),"header uses same draft protection");
            setFramework(host,"mInstrumentation",capture);rootTask[0]=host.isTaskRoot();dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        });
        // AlertDialog dispatches button callbacks through its Handler after performClick returns.
        waitForIdleSync();
        main(()->{
            check(host.isFinishing(),"explicit Discard leaves editor: "+type.getSimpleName());
            if(rootTask[0]){check(capture.last!=null&&capture.last.getComponent()!=null&&capture.last.getComponent().getClassName().equals(ToolkitNavigation.parentFor(type).getName()),"direct launch falls back to fixed parent");check(capture.last.getFlags()==0,"parent stays in same task/display route");}
            setFramework(host,"mInstrumentation",this);
        });waitForIdleSync();host=null;
    }
    private void verifyDeck()throws Exception{
        host=startActivitySync(new Intent(getTargetContext(),WidgetDeckSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));waitForIdleSync();
        boolean originalNetwork=AppPreferences.areRemoteCastControlsEnabled(host);
        main(()->{
            CaptureLaunch capture=new CaptureLaunch();setFramework(host,"mInstrumentation",capture);
            host.getWindow().getDecorView().findViewWithTag("widget-settings-1").performClick();
            check(capture.last!=null&&capture.last.getComponent().getClassName().equals(MediaControlsSettingsActivity.class.getName()),"Media gear opens the Media Controls page");
            host.getWindow().getDecorView().findViewWithTag("widget-settings-4").performClick();
            check(capture.last.getComponent().getClassName().equals(QrCardSettingsActivity.class.getName()),"QR gear opens existing QR editor");
            host.getWindow().getDecorView().findViewWithTag("widget-settings-6").performClick();
            check(capture.last.getComponent().getClassName().equals(AndroidWidgetSettingsActivity.class.getName()),"Android gear opens existing widget editor");setFramework(host,"mInstrumentation",this);
            host.finish();
        });waitForIdleSync();
        host=startActivitySync(new Intent(getTargetContext(),MediaControlsSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));waitForIdleSync();
        SystemClock.sleep(1600);waitForIdleSync();
        main(()->{
            View decor=host.getWindow().getDecorView();
            check(decor.findViewWithTag("media-preview-caption")!=null&&decor.findViewWithTag("media-settings-network")!=null,"page shows live preview and connection settings");
            check((Integer)field(host,"requested")>=2&&(Integer)field(host,"shown")>=1,"preview reads media state while visible");
            Intent parent=ToolkitNavigation.parentIntent(host);check(parent!=null&&parent.getComponent().getClassName().equals(WidgetDeckSettingsActivity.class.getName())&&parent.getExtras()==null,"Media page falls back to Widget Deck without popup extras");
        });
        recreateHost(MediaControlsSettingsActivity.class);SystemClock.sleep(1300);waitForIdleSync();
        int[] reads={0};
        main(()->{check((Integer)field(host,"requested")>=1,"recreated page resumes its preview reads");host.finish();reads[0]=(Integer)field(host,"requested");});
        SystemClock.sleep(1500);waitForIdleSync();
        main(()->check((Integer)field(host,"requested")==reads[0],"leaving the page stops preview reads"));
        check(AppPreferences.areRemoteCastControlsEnabled(getTargetContext())==originalNetwork,"opening, recreating and leaving never change media preference");
        host=null;
    }
    private void recreateHost(Class<? extends Activity> type)throws Exception{
        Activity old=host;ActivityMonitor monitor=addMonitor(type.getName(),null,false);main(old::recreate);
        Activity replacement=waitForMonitorWithTimeout(monitor,7000);removeMonitor(monitor);check(replacement!=null&&replacement!=old,"Activity recreated: "+type.getSimpleName());host=replacement;waitForIdleSync();
    }
    private Button backButton(View view){if(view instanceof Button b&&("toolkit-page-back".equals(b.getTag())||String.valueOf(b.getContentDescription()).startsWith("Back")))return b;if(view instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++){Button b=backButton(g.getChildAt(i));if(b!=null)return b;}return null;}
    private static Object field(Object owner,String name)throws Exception{for(Class<?> type=owner.getClass();type!=null;type=type.getSuperclass())try{Field f=type.getDeclaredField(name);f.setAccessible(true);return f.get(owner);}catch(NoSuchFieldException missing){}throw new NoSuchFieldException(name);}
    private static void set(Object owner,String name,Object value)throws Exception{Field f=owner.getClass().getDeclaredField(name);f.setAccessible(true);f.set(owner,value);}
    private static void setFramework(Activity host,String name,Object value)throws Exception{for(Field f:org.lsposed.hiddenapibypass.HiddenApiBypass.getInstanceFields(Activity.class))if(f.getName().equals(name)){f.setAccessible(true);f.set(host,value);return;}throw new NoSuchFieldException(name);}
    private static final class CaptureLaunch extends Instrumentation{Intent last;public ActivityResult execStartActivity(Context c,IBinder thread,IBinder token,Activity owner,Intent intent,int request,Bundle options){last=intent;return null;}}
    private interface Work{void run()throws Exception;}
    private void main(Work work){AtomicReference<Throwable> error=new AtomicReference<>();runOnMainSync(()->{try{work.run();}catch(Throwable t){error.set(t);}});if(error.get()!=null)throw new AssertionError(error.get());}
    private static boolean contains(byte[] data,byte[] needle){outer:for(int i=0;i<=data.length-needle.length;i++){for(int j=0;j<needle.length;j++)if(data[i+j]!=needle[j])continue outer;return true;}return false;}
    private void check(boolean yes,String message){if(!yes)throw new AssertionError(message);checks++;}
}
