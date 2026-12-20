package app.inairos.toolkit;
import android.app.*;import android.content.*;import android.content.res.*;import android.content.pm.PackageManager;
import android.graphics.*;import android.os.*;import android.view.*;import android.widget.*;
import java.io.*;import java.lang.reflect.*;import java.util.*;import java.util.concurrent.atomic.*;import java.util.function.BooleanSupplier;

/** Owned emulator, synthetic sensor/audio dependencies only. Never opens a microphone or changes a backend. */
public final class UtilitiesLiveInstrumentation extends Instrumentation {
    private int checks;private Activity host;private final String fixturePrefix="utilities592_fixture_"+SystemClock.elapsedRealtimeNanos()+"_";
    @Override public void onCreate(Bundle b){super.onCreate(b);start();}
    @Override public void onStart(){Bundle out=new Bundle();try{
        check(Build.VERSION.SDK_INT==35&&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),"owned API35 only");
        main(()->{ownership();serviceOwnership();for(int[] size:new int[][]{{540,1080},{1440,1080},{1080,810},{1920,1080},{800,600}})layout(size[0],size[1]);});
        runtime();activity();out.putString("result","PASS: "+checks+" utilities responsive, ownership, foreground microphone generation/permission, lifecycle and no-auto-capture checks; synthetic inputs only");finish(-1,out);
    }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}finally{if(host!=null)main(()->host.finish());}}
    private void ownership(){UtilitiesPreviewOwnership lease=new UtilitiesPreviewOwnership();Object a=new Object(),b=new Object();check(!lease.acquire(null),"null owner refused");check(lease.acquire(a)&&lease.owns(a),"owner acquired");check(!lease.acquire(b)&&lease.owns(a),"second owner cannot steal lease");check(!lease.release(b)&&lease.active(),"stale release ignored");check(lease.acquire(a)&&lease.release(a)&&!lease.active(),"same owner release");
        for(int mode:new int[]{-1,0,3,5,10})check(!UtilitiesPreviewOwnership.modeAllowed(mode),"no background sound or launcher mode in sensor lease");
        check(UtilitiesPreviewOwnership.actionAllowed(2,PodWidgetDeckWindowView.ACTION_SENSOR_CALIBRATE),"level action allowed");check(!UtilitiesPreviewOwnership.actionAllowed(2,PodWidgetDeckWindowView.ACTION_SOUND_FIX_PERMISSION)&&!UtilitiesPreviewOwnership.actionAllowed(4,PodWidgetDeckWindowView.ACTION_TIME_TOGGLE),"no unrelated or privileged action route");}
    private void serviceOwnership()throws Exception{
        check(field(null,ControlOverlayService.class,"instance")==null,"no real controller before fake service test");ControlOverlayService service=new ControlOverlayService();Method attach=ContextWrapper.class.getDeclaredMethod("attachBaseContext",Context.class);attach.setAccessible(true);attach.invoke(service,context(1440,1080,new AtomicBoolean(false)));
        Object owner=new Object(),stale=new Object();set(service,"podSensorMode",4);set(service,"podMagneticBaseline",42f);set(service,"podMagneticPaused",true);set(null,ControlOverlayService.class,"instance",service);
        try{check(ControlOverlayService.beginUtilitiesPreview(owner,2),"actual service accepts bounded sensor owner");check((int)field(service,"podSensorMode")==4&&(boolean)field(service,"podMagneticPaused"),"preview leaves native selected mode and pause intact");
            set(service,"podSensorMode",1);ControlOverlayService.endUtilitiesPreview(stale);check(ControlOverlayService.beginUtilitiesPreview(owner,4),"stale end did not close owner");check((float)field(service,"podMagneticBaseline")==42f,"opening magnetic preview does not clear baseline");
            ControlOverlayService.endUtilitiesPreview(owner);check((int)field(service,"podSensorMode")==1,"release preserves later native mode change");
            set(service,"podSensorMode",3);check(ControlOverlayService.beginUtilitiesPreview(owner,2),"sensor preview over prior native Sound");check((boolean)field(service,"podSoundPaused"),"prior Pod microphone requires explicit resume");
            set(service,"podWidgetDeckVisible",true);set(service,"podWidgetPage",3);set(service,"externalDisplayConnected",false);set(service,"podSoundPaused",false);ControlOverlayService.endUtilitiesPreview(owner);check((boolean)field(service,"podSoundPaused")&&field(service,"podSoundMeter")==null,"leaving preview does not start even a later-selected native microphone");
            check(!ControlOverlayService.beginUtilitiesPreview(owner,3),"actual service rejects sound-mode lease");
        }finally{set(null,ControlOverlayService.class,"instance",null);}
    }
    private void layout(int width,int height)throws Exception{
        Context c=context(width,height,new AtomicBoolean(true));Actions actions=new Actions();UtilitiesLivePreview preview=new UtilitiesLivePreview(c);UtilitiesSettingsView view=new UtilitiesSettingsView(c,preview,actions);
        LinearLayout root=new LinearLayout(c);root.setOrientation(1);root.setBackgroundColor(PodUi.BG);LinearLayout row=new LinearLayout(c);Button back=PodUi.backButton(c);row.addView(back,PodUi.backLayout(c));TextView heading=PodUi.text(c,"Utilities",20,PodUi.TEXT);row.addView(heading);root.addView(PodUi.pageHeader(c,row,back,heading,"Live readings and setup for Pod utilities"));PodUi.addFixedSectionGap(root);root.addView(view,new LinearLayout.LayoutParams(-1,0,1));
        for(int selected=0;selected<4;selected++){
            PodWidgetDeckActivity.DeckState frame=frame(selected);preview.show(frame);view.setState(state(selected,true,true));measure(root,width,height);view.setState(state(selected,true,true));measure(root,width,height);
            check(actions.calls==0,"construct refresh and measure never invoke actions");View selector=view.findViewWithTag("utility-selector");View column=(View)selector.getParent();
            check(selector.getWidth()==column.getWidth()&&selector.getWidth()<width,"segmented selector spans the preview column");
            for(int i=0;i<4;i++){Button segment=view.findViewWithTag("utility-segment-"+i);android.text.Layout text=segment.getLayout();
                check(segment.getHeight()>=PodUi.dp(c,48)&&segment.isSelected()==(i==selected),"segment target and selected state "+i);
                check(text!=null&&text.getLineCount()<=2&&text.getEllipsisCount(text.getLineCount()-1)==0,"segment label whole "+width+" "+segment.getText());
                for(int line=0;line<text.getLineCount();line++)check(text.getLineWidth(line)<=segment.getWidth()-segment.getPaddingLeft()-segment.getPaddingRight()+1,"segment label inside its button "+segment.getText());}
            check(findText(view,new String[]{"Bubble Level","Sound Meter","Compass","Magnetometer"}[selected],"utility-segment-"+selected)==null,"card has no duplicate tool heading");
            check(preview.getWidth()==preview.getHeight()&&preview.getWidth()>PodUi.dp(c,100),"readable square preview");check(!preview.isClickable()&&!preview.isFocusable(),"preview cannot perform Pod actions");
            check(Math.abs(absoluteX(selector)+selector.getWidth()/2-absoluteX(preview)-preview.getWidth()/2)<=1,"selector centers over preview in every layout");
            check(absoluteY(selector)+selector.getHeight()<=absoluteY(preview),"selector sits above the preview");
            int next=(selected+1)%4;view.findViewWithTag("utility-segment-"+next).performClick();check(actions.calls==1&&actions.lastSelected==next,"segment tap selects that tool");actions.calls=0;
            validate(view,0,width,c);String[] tags=selected==0?new String[]{"utility-zero"}:selected==1?new String[]{"utility-sound-toggle","utility-sound-calibration","utility-sound-reset"}:selected==2?new String[]{"utility-compass-guide"}:new String[]{"utility-magnetic-baseline","utility-magnetic-reset"};
            for(String tag:tags){View button=view.findViewWithTag(tag);check(button.getVisibility()==View.VISIBLE&&button.getHeight()>=PodUi.dp(c,48),"expected accessible action "+tag);button.performClick();}
            check(actions.calls==tags.length,"only explicit actions invoke exact callbacks");actions.calls=0;
            check(view.findViewWithTag("utility-preview-caption")!=null,"preview read-only label visible");
            if(width==540&&selected==1)for(String tag:new String[]{"utility-sound-toggle","utility-sound-calibration"}){View b=view.findViewWithTag(tag);int bottom=b.getHeight();for(View v=b;v!=root;v=(View)v.getParent())bottom+=v.getTop();check(bottom<=height,"portrait primary/calibration fully visible without initial scroll");}
            if((width==540||width==1440||width==1920)&&(selected==0||selected==1))save(root,width,height,"utilities592-"+width+"-"+selected+".png");
        }
        view.setState(state(0,false,false));measure(root,width,height);check(view.findViewWithTag("utility-open-main").getVisibility()==View.VISIBLE&&view.findViewWithTag("utility-zero").getVisibility()==View.GONE,"stopped service has explicit main-page route");
        view.setState(new UtilitiesSettingsState(1,"Microphone off","Permission needed","No live reading","Input not verified",false,false,false,false,false,false,false,false,false));measure(root,width,height);
        check(!view.findViewWithTag("utility-sound-calibration").isEnabled(),"unverified input cannot open calibration");check(((Button)view.findViewWithTag("utility-sound-toggle")).getText().toString().equals("Allow microphone"),"permission needed is explicit");preview.release();
    }
    private void runtime()throws Exception{
        AtomicBoolean permission=new AtomicBoolean(false);Context c=context(1440,1080,permission);Sensors sensors=new Sensors();Meters meters=new Meters();int[] notices={0};UtilitiesSettingsRuntime[] ref={null};
        main(()->{ref[0]=new UtilitiesSettingsRuntime(c,1,()->notices[0]++,sensors,meters);ref[0].resume();ref[0].frame();check(meters.created==0&&sensors.owner==null,"restored Sound never starts capture or sensor lease");ref[0].toggleSound();check(meters.created==0,"denied permission cannot create capture");permission.set(true);ref[0].resume();check(meters.created==0,"permission and resume do not start audio");ref[0].toggleSound();check(meters.created==1&&meters.latest.running&&meters.latest.gate.getAsBoolean(),"explicit Start creates one foreground capture");});
        Meter first=meters.latest;main(()->{first.listener.onStatus(SoundMeter.STATUS_READY);first.listener.onLevel(52,48,57);});waitForIdleSync();
        main(()->{check(ref[0].state(ref[0].frame()).live(),"fresh synthetic audio displayed live");check(!ref[0].canCalibrateSound(),"unverified calibration profile refused");AppPreferences.rememberSoundMeterCalibrationProfile(c,"synthetic-mic592","Synthetic input");check(ref[0].canCalibrateSound(),"current verified profile allows calibration");
            String verified=ref[0].verifiedSoundProfile();first.profile="other-input";
            check(!SoundMeterSettings.saveVerifiedOffset(c,verified,4,()->ref[0].canCalibrateSound()&&verified.equals(ref[0].verifiedSoundProfile())),"changed input rejects calibration Save");check(AppPreferences.getSoundMeterCalibrationOffset(c,verified)==0,"rejected Save preserves old offset");
            first.profile=verified;first.profileReads=0;first.alternateProfile=true;check(ref[0].verifiedSoundProfile().equals(verified)&&first.profileReads==1,"returned verified profile is one checked atomic value");first.alternateProfile=false;
            check(SoundMeterSettings.saveVerifiedOffset(c,verified,4,ref[0]::canCalibrateSound),"verified input saves scoped offset");ref[0].soundCalibrationSaved();check(!first.gate.getAsBoolean()&&meters.latest.gate.getAsBoolean(),"restart never reopens old capture gate");});
        Meter second=meters.latest;main(()->{second.listener.onStatus(SoundMeter.STATUS_READY);second.listener.onLevel(53,49,58);});waitForIdleSync();
        main(()->{ref[0].soundReset();check(second.resets==1,"range reset uses current capture");ref[0].pause();check(!second.gate.getAsBoolean()&&!second.running&&second.stops==1,"pause closes current capture and gate");});
        int before=notices[0];main(()->{first.listener.onLevel(99,99,99);second.listener.onUnavailable(1);});waitForIdleSync();main(()->{check(notices[0]==before&&!ref[0].state(ref[0].frame()).live(),"late callbacks ignored after pause");ref[0].resume();check(meters.created==2,"return leaves microphone off");ref[0].toggleSound();permission.set(false);ref[0].frame();check(!meters.latest.gate.getAsBoolean()&&!meters.latest.running,"permission loss stops active capture");permission.set(true);ref[0].frame();check(meters.created==3,"permission return does not auto-restart");ref[0].toggleSound();ref[0].select(0);check(!meters.latest.running&&!meters.latest.gate.getAsBoolean()&&sensors.mode==2,"utility switch stops audio before sensor lease");ref[0].relativeZero();check(sensors.actions==1,"level uses shared typed zero action");ref[0].select(2);ref[0].compassGuide();check(sensors.mode==9,"compass guide uses shared live mode");ref[0].select(3);ref[0].magneticBaseline();ref[0].magneticReset();check(sensors.actions==2&&sensors.resets==1,"magnetic typed routes");ref[0].pause();check(sensors.owner==null,"leaving releases sensor owner");
            ref[0].resume();ref[0].select(1);meters.failure=SoundMeter.UNAVAILABLE_BUILT_IN_MIC;ref[0].toggleSound();check(!meters.latest.running&&!meters.latest.gate.getAsBoolean()&&meters.latest.stops==1,"failed start closes capture");check(ref[0].state(ref[0].frame()).detail().contains("built-in microphone is unavailable"),"specific start failure retained");ref[0].pause();
            meters.failure=0;ref[0].resume();ref[0].toggleSound();meters.latest.throwOnStop=true;ref[0].pause();check(!meters.latest.gate.getAsBoolean()&&sensors.owner==null,"throwing close cannot leak capture gate or sensor owner");meters.throwOnCreate=true;ref[0].resume();ref[0].toggleSound();check(!ref[0].state(ref[0].frame()).soundRequested(),"creation exception leaves microphone intent off");ref[0].pause();});waitForIdleSync();
        AtomicBoolean visible=new AtomicBoolean(false);SoundMeter policy=SoundMeter.forForegroundPreview(c,new SoundMeter.Listener(){public void onLevel(float a,float b,float d){}public void onUnavailable(int r){}},visible::get);check(!policy.captureAllowed(),"hidden gate refuses capture");visible.set(true);check(policy.captureAllowed(),"positive gate required");visible.set(false);check(!policy.captureAllowed(),"gate loss refuses further capture");
    }
    private void accuracyDetails() throws Exception {
        main(() -> {
            View button = host.getWindow().getDecorView().findViewWithTag("utility-accuracy");
            check(button != null && button.isShown() && button.performClick(), "Open Utilities accuracy");
        });
        waitForIdleSync();
        main(() -> {
            for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
                TextView message = window.findViewById(android.R.id.message);
                if (message == null || !message.isShown()) continue;
                String details = message.getText().toString();
                if (!details.equals(UtilityAccuracyArtwork.details())) continue;
                for (String text : new String[]{"0.6 dB", "0.8 dB", "pink noise", "16.6 dB",
                        "top microphone", "bottom microphone"}) {
                    check(details.contains(text), "Accuracy comparison includes " + text);
                }
                save(window, window.getWidth(), window.getHeight(), "settings-details.png");
                Button close = window.findViewById(android.R.id.button1);
                check(close != null && close.isShown() && close.performClick(), "Close Accuracy");
                return;
            }
            throw new AssertionError("Expected Utilities accuracy dialog");
        });
        waitForIdleSync();
        main(() -> {
            UtilitiesSettingsRuntime runtime = (UtilitiesSettingsRuntime) field(host, "runtime");
            check(!host.isFinishing() && runtime.selected() == 1 && !(boolean) field(runtime, "soundRequested"),
                    "Accuracy leaves Sound selected and the microphone off");
        });
    }
    private void activity()throws Exception{
        host=startActivitySync(new Intent(getTargetContext(),UtilitiesSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));waitForIdleSync();
        main(()->{check(!host.isFinishing(),"actual Utilities page opens without auto service start");UtilitiesSettingsRuntime r=(UtilitiesSettingsRuntime)field(host,"runtime");r.select(1);check(!(boolean)field(r,"soundRequested"),"selecting Sound on Activity leaves microphone off");});
        accuracyDetails();
        Activity old=host;ActivityMonitor monitor=addMonitor(UtilitiesSettingsActivity.class.getName(),null,false);main(old::recreate);host=waitForMonitorWithTimeout(monitor,7000);removeMonitor(monitor);check(host!=null&&host!=old,"Utilities Activity recreated");waitForIdleSync();
        main(()->{UtilitiesSettingsRuntime r=(UtilitiesSettingsRuntime)field(host,"runtime");check(r.selected()==1&&!(boolean)field(r,"soundRequested"),"restoration keeps selection but no recording intent");check(ToolkitNavigation.parentFor(host.getClass())==WidgetDeckSettingsActivity.class,"Utilities direct parent is Widget Deck");host.finish();});waitForIdleSync();host=null;
    }
    private static PodWidgetDeckActivity.DeckState frame(int selected){int mode=new int[]{2,3,1,4}[selected];return new PodWidgetDeckActivity.DeckState(0,0,false,1,mode,123,.2f,-.1f,3,false,false,100,false,52,48,57,0,true,false,42,16,20,33,3,Float.NaN,40,43).withCompass(new CompassReadings.Reading(123,"Magnetic accuracy: High",3,42)).withUtilityStatus("Stable","Live field").withSoundStatus(SoundMeter.STATUS_READY);}
    private static UtilitiesSettingsState state(int selected,boolean ready,boolean live){return new UtilitiesSettingsState(selected,live?"Live reading":"Waiting for readings","Readings follow the Pod's orientation.",selected==1?"52.0 dB":selected==3?"42.0 µT":selected==2?"123 degrees":"Absolute reference","Synthetic sensor reading",ready,live,selected==1,true,selected==1,false,false,false,false);}
    private static final class Actions implements UtilitiesSettingsView.Actions {int calls,lastSelected=-1;public void select(int i){calls++;lastSelected=i;}public void relativeZero(){calls++;}public void soundToggle(){calls++;}public void soundCalibration(){calls++;}public void soundReset(){calls++;}public void compassGuide(){calls++;}public void magneticBaseline(){calls++;}public void magneticReset(){calls++;}public void openMain(){calls++;}}
    private static final class Sensors implements UtilitiesSettingsRuntime.Sensors {Object owner;int mode,actions,resets;public boolean begin(Object o,int m){owner=o;mode=m;return true;}public void end(Object o){if(owner==o)owner=null;}public PodWidgetDeckActivity.DeckState state(Object o){return frame(mode==2?0:mode==4?3:2);}public boolean action(Object o,int a){actions++;return true;}public boolean reset(Object o){resets++;return true;}}
    private static final class Meters implements UtilitiesSettingsRuntime.MeterFactory {int created,failure;boolean throwOnCreate;Meter latest;public UtilitiesSettingsRuntime.Meter create(Context c,SoundMeter.Listener l,BooleanSupplier v){if(throwOnCreate)throw new IllegalStateException("synthetic create failure");created++;return latest=new Meter(l,v,failure);}}
    private static final class Meter implements UtilitiesSettingsRuntime.Meter {final SoundMeter.Listener listener;final BooleanSupplier gate;final int failure;String profile="synthetic-mic592";boolean running,alternateProfile,throwOnStop;int stops,resets,profileReads;Meter(SoundMeter.Listener l,BooleanSupplier g,int f){listener=l;gate=g;failure=f;}public boolean start(){if(failure!=0){listener.onUnavailable(failure);return false;}return running=gate.getAsBoolean();}public void stop(){running=false;stops++;if(throwOnStop)throw new IllegalStateException("synthetic stop failure");}public void resetRange(){resets++;}public boolean isRunning(){return running;}public String profile(){return alternateProfile&&profileReads++>0?"other-unchecked-input":profile;}}
    private Context context(int width,int height,AtomicBoolean permission){Context base=getTargetContext();android.util.DisplayMetrics dm=new android.util.DisplayMetrics();dm.setTo(base.getResources().getDisplayMetrics());dm.widthPixels=width;dm.heightPixels=height;Resources resources=new Resources(base.getAssets(),dm,new Configuration(base.getResources().getConfiguration())){@Override public android.util.DisplayMetrics getDisplayMetrics(){return dm;}};
        WindowManager wm=(WindowManager)Proxy.newProxyInstance(WindowManager.class.getClassLoader(),new Class[]{WindowManager.class},(p,m,a)->{if(m.getName().equals("getCurrentWindowMetrics")||m.getName().equals("getMaximumWindowMetrics"))return new WindowMetrics(new Rect(0,0,width,height),WindowInsets.CONSUMED);throw new AssertionError(m.getName());});
        return new ContextWrapper(base){@Override public Resources getResources(){return resources;}@Override public Context getApplicationContext(){return this;}@Override public SharedPreferences getSharedPreferences(String n,int m){return base.getSharedPreferences(fixturePrefix+n,m);}@Override public int checkSelfPermission(String p){return android.Manifest.permission.RECORD_AUDIO.equals(p)?permission.get()?PackageManager.PERMISSION_GRANTED:PackageManager.PERMISSION_DENIED:super.checkSelfPermission(p);}@Override public Object getSystemService(String n){return WINDOW_SERVICE.equals(n)?wm:(DISPLAY_SERVICE.equals(n)||SENSOR_SERVICE.equals(n)||VIBRATOR_SERVICE.equals(n)||"vibrator_manager".equals(n))?null:super.getSystemService(n);}@Override public Display getDisplay(){throw new UnsupportedOperationException("Synthetic window");}};}
    private void validate(View v,int left,int width,Context c){if(v.getVisibility()!=View.VISIBLE)return;int x=left+v.getLeft();if(v instanceof Button){check(v.getMeasuredWidth()>0&&x>=0&&x+v.getWidth()<=width,"button stays in horizontal bounds");check(v.getHeight()>=PodUi.dp(c,48),"button target retained");}if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)validate(g.getChildAt(i),x,width,c);}
    private void measure(View v,int w,int h){for(int i=0;i<3;i++){v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));v.layout(0,0,w,h);}}
    private static int absoluteX(View v){int x=0;for(View current=v;current!=null;current=current.getParent() instanceof View parent?parent:null)x+=current.getLeft();return x;}
    private static int absoluteY(View v){int y=0;for(View current=v;current!=null;current=current.getParent() instanceof View parent?parent:null)y+=current.getTop();return y;}
    private static View findText(View v,String text,String exceptTag){if(v instanceof TextView t&&t.getVisibility()==View.VISIBLE&&text.contentEquals(t.getText())&&!exceptTag.equals(t.getTag()))return v;if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++){View f=findText(g.getChildAt(i),text,exceptTag);if(f!=null)return f;}return null;}
    private void save(View v,int w,int h,String name)throws Exception{Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);v.draw(new Canvas(b));try(FileOutputStream file=new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null),name))){b.compress(Bitmap.CompressFormat.PNG,100,file);}b.recycle();}
    private static Object field(Object o,String n)throws Exception{for(Class<?> t=o.getClass();t!=null;t=t.getSuperclass())try{Field f=t.getDeclaredField(n);f.setAccessible(true);return f.get(o);}catch(NoSuchFieldException e){}throw new NoSuchFieldException(n);}
    private static Object field(Object owner,Class<?> type,String name)throws Exception{Field f=type.getDeclaredField(name);f.setAccessible(true);return f.get(owner);}
    private static void set(Object owner,String name,Object value)throws Exception{set(owner,owner.getClass(),name,value);}
    private static void set(Object owner,Class<?> type,String name,Object value)throws Exception{Field f=type.getDeclaredField(name);f.setAccessible(true);f.set(owner,value);}
    private interface Work{void run()throws Exception;}private void main(Work w){AtomicReference<Throwable> failure=new AtomicReference<>();runOnMainSync(()->{try{w.run();}catch(Throwable e){failure.set(e);}});if(failure.get()!=null)throw new AssertionError(failure.get());}
    private void check(boolean yes,String message){if(!yes)throw new AssertionError(message);checks++;}
}
