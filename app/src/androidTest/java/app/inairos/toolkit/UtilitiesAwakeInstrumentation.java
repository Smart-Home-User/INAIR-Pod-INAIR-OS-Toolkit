package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;

/** Synthetic UI, stores and fake wake locks only; no sensor registration or actual power action. */
public final class UtilitiesAwakeInstrumentation extends Instrumentation {
    private int checks;private Context fixture;
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
        check("1".equals(qemu)&&Build.VERSION.SDK_INT==35&&android.os.Process.myUid()>=10000,"Owned ordinary-UID API35 emulator only");
        check(!ControlOverlayService.isRunning()&&!rikka.shizuku.Shizuku.pingBinder(),"No real backend/controller");
        fixture=new ContextWrapper(getTargetContext()){
            @Override public Context getApplicationContext(){return this;}
            @Override public SharedPreferences getSharedPreferences(String name,int mode){return getBaseContext().getSharedPreferences("utilities_awake_fixture_"+name,mode);}
        };
        Throwable[] error={null};runOnMainSync(()->{try{settings();policy();touch();artwork();}catch(Throwable failure){error[0]=failure;}});if(error[0]!=null)throw error[0];
        result.putString("result","PASS: "+checks+" Utilities defaults/independent persistence, every page and owner gate, bounded fake wake lease, native/raw/no-replay/cancel/tool/footer contacts, unchanged tool return, both-font checkbox artwork; no real wake/backend/sensors");finish(-1,result);
    }catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
    finally{if(fixture!=null)fixture.getSharedPreferences("widget_display",0).edit().clear().commit();}}
    private void settings()throws Exception{
        for(java.lang.reflect.Field field:PodWidgetDeckWindowView.class.getDeclaredFields())
            if(field.getName().startsWith("ACTION_")&&field.getType()==int.class&&java.lang.reflect.Modifier.isStatic(field.getModifiers())){
                field.setAccessible(true);check(field.getInt(null)!=UtilitiesAwakeControl.ACTION,"New action does not collide with existing widget action IDs");
            }
        for(int clock:new int[]{ClockShortcuts.WIFI,ClockShortcuts.CAST,ClockShortcuts.WIFI_CLOSE})
            check(clock!=UtilitiesAwakeControl.ACTION,"Keep-awake action does not collide with Clock Wi-Fi/Cast shortcuts");
        java.lang.reflect.Field sensorPage=PodWidgetDeckActivity.PodDeckView.class.getDeclaredField("PAGE_SENSOR");sensorPage.setAccessible(true);
        check(sensorPage.getInt(null)==3,"Utilities stable page ID matches drawing and wake policy");
        check(UtilitiesAwakeControl.CENTER_Y==(291f+SketchNavigation.Y-SketchNavigation.CHEVRON_HALF_HEIGHT)*.5f,
                "Checkbox shares Wireless Debugging vertical centre");
        check(!UtilitiesAwakeControl.at(3,0,208,364),"Checkbox never owns the navigation band");
        fixture.getSharedPreferences("widget_display",0).edit().clear().commit();
        check(WidgetScreenAwakeSettings.enabled(fixture)&&WidgetScreenAwakeSettings.utilitiesEnabled(fixture),"Both defaults on");
        WidgetScreenAwakeSettings.setUtilities(fixture,false);check(!WidgetScreenAwakeSettings.utilitiesEnabled(fixture)&&WidgetScreenAwakeSettings.enabled(fixture),"Utilities off does not alter Debugging");
        WidgetScreenAwakeSettings.set(fixture,false);WidgetScreenAwakeSettings.setUtilities(fixture,true);
        check(WidgetScreenAwakeSettings.utilitiesEnabled(fixture)&&!WidgetScreenAwakeSettings.enabled(fixture),"Independent reverse choice");
    }
    private void policy(){
        for(int page=0;page<WidgetPages.COUNT;page++)for(int bits=0;bits<128;bits++){
            boolean debug=(bits&1)!=0,utilities=(bits&2)!=0,visible=(bits&4)!=0,external=(bits&8)!=0,awake=(bits&16)!=0,ready=(bits&32)!=0,destroyed=(bits&64)!=0;
            boolean expected=((page==3&&utilities)||(page==WidgetPages.DEBUGGING&&debug))&&visible&&!external&&awake&&ready&&!destroyed;
            check(WidgetScreenAwakeSettings.shouldHold(debug,utilities,visible,page,external,awake,ready,destroyed)==expected,"Exact combined page/owner gate");
        }
        Handler handler=new Handler(Looper.getMainLooper());long[] now={100};PodDebuggingAwakeInstrumentation.FakePower power=new PodDebuggingAwakeInstrumentation.FakePower();
        PodDebuggingAwakeLease lease=new PodDebuggingAwakeLease(handler,()->now[0],power,10);
        try{
            lease.update(WidgetScreenAwakeSettings.shouldHold(false,true,true,3,false,true,true,false));
            check(lease.active()&&power.timeout==60000,"Utilities uses existing bounded lease");
            now[0]+=30000;lease.update(true);check(power.acquires==2,"Thirty-second renewal only");
            lease.update(WidgetScreenAwakeSettings.shouldHold(true,false,true,3,false,true,true,false));check(!lease.active(),"Utilities off releases even when Debugging on");
            lease.update(true);power.interactive=false;lease.update(true);int created=power.creates;lease.update(true);
            check(!lease.active()&&power.creates==created,"Manual sleep never wakes/reacquires");
            power.interactive=true;lease.update(true);lease.update(WidgetScreenAwakeSettings.shouldHold(false,true,true,0,false,true,true,false));
            check(!lease.active(),"Leaving Utilities releases");
        }finally{lease.close();}
    }
    private void touch()throws Exception{
        ArrayList<Integer> actions=new ArrayList<>();PodWidgetDeckWindowView view=new PodWidgetDeckWindowView(fixture,new PodWidgetDeckWindowView.Host(){
            public void onExit(){}public void onMediaAction(String token,int a){}public void onVolume(int d){}public void onWidgetAction(int a){actions.add(a);}
            public void onHaptic(){}public void onPageChanged(){}public void onVisualChanged(){}
            public void onSketchSettingsChanged(int b,int e,int c,int bg,int m,boolean eraser){}
        });
        view.layout(0,0,416,416);view.setShakeClearEnabled(false);view.setEnabledPages(new int[]{3,0});view.showPage(3);
        try{
            view.setToolModes(0,0);
            Bitmap menu = PodWidgetDeckActivity.renderPageBitmap(fixture, new String[0], "",
                    PodWidgetDeckActivity.DeckState.empty(), 3);
            try {
                event(view, 0, 208, 240);
                check(accuracy(view).pressed(), "Accuracy responds on press");
                event(view, 1, 208, 240);
                check(accuracy(view).open(), "Native Accuracy opens");
                Bitmap readout = view.borrowPhysicalFrame(menu);
                check(readout != menu && !readout.sameAs(menu), "Helper draws details");
                saveAccuracy(readout, "helper");
                event(view, 0, 208, 343); event(view, 1, 208, 343);
                event(view, 0, 342, 232); event(view, 1, 342, 232);
                check(actions.isEmpty() && accuracy(view).open(), "No tap through to checkbox or tool");
                event(view, 0, 96, 54); event(view, 1, 96, 54);
                check(!accuracy(view).open() && view.borrowPhysicalFrame(menu) == menu, "Back restores original");
                for (int action : new int[]{2, 3, 5}) {
                    event(view, 0, 208, 240); event(view, action, 208, 276); event(view, 1, 208, 240);
                    check(!accuracy(view).open(), "Cancelled, dragged or multiple touches never open help");
                }
                view.handleRawPointer(0, 248, 240); view.handleRawPointer(1, 248, 240);
                view.handleRawGesture(248, 240, 248, 240, 80);
                check(accuracy(view).open(), "Raw info icon opens once");
                view.syncToolModes(0, 0);
                check(accuracy(view).open(), "Matching refresh keeps details open");
                view.syncToolModes(0, 2);
                check(!accuracy(view).open(), "Live tool takes precedence");
                view.setToolModes(0, 0);
                event(view, 0, 208, 240); event(view, 1, 208, 240);
                view.cyclePage(1); view.cyclePage(1);
                check(!accuracy(view).open() && view.getPage() == 3, "Leaving clears details");
                actions.clear();
            } finally {
                menu.recycle();
            }
            event(view,0,208,343);check(actions.isEmpty(),"Checkbox waits for release");event(view,1,208,343);
            check(actions.size()==1&&actions.get(0)==UtilitiesAwakeControl.ACTION,"Native checkbox routes one action");
            actions.clear();view.handleRawPointer(0,208,343);view.handleRawPointer(1,208,343);view.handleRawGesture(208,343,208,343,80);
            check(actions.size()==1&&actions.get(0)==UtilitiesAwakeControl.ACTION,"Raw checkbox cannot replay completed gesture");
            for(int cancel:new int[]{3,5}){actions.clear();event(view,0,208,343);event(view,cancel,208,343);event(view,1,208,343);check(actions.isEmpty(),"Cancel/multiple touch cannot toggle");}
            actions.clear();event(view,0,208,343);cancelMultiple(view);event(view,1,208,343);
            check(actions.isEmpty()&&!pressActive(view),"Multi-pointer cancel clears checkbox ownership in native window path");
            event(view,0,UtilityToolArc.x(2),UtilityToolArc.y(2));cancelMultiple(view);
            java.lang.reflect.Field tap=view.getClass().getDeclaredField("utilityTap");tap.setAccessible(true);
            check(!((UtilityToolArc.Tap)tap.get(view)).active,"Multi-pointer cancel also clears existing tool contact");
            actions.clear();view.setToolModes(0,2);event(view,0,208,328);event(view,1,208,328);
            check(actions.size()==1&&actions.get(0)==PodWidgetDeckWindowView.ACTION_SENSOR_CALIBRATE,"Tool's original zero target not stolen");
            view.cyclePage(1);view.cyclePage(1);actions.clear();event(view,0,208,343);event(view,1,208,343);
            check(actions.size()==1&&actions.get(0)==UtilitiesAwakeControl.ACTION,"Returning resets to main Utilities as before");
            actions.clear();event(view,0,242,400);event(view,1,242,400);check(view.getPage()==0,"Footer remains outside checkbox");
        }finally{view.release();}
        int[] taps={0};PodWidgetDeckActivity.PodDeckView nativeView=new PodWidgetDeckActivity.PodDeckView(fixture,new PodWidgetDeckActivity.PodDeckView.Host(){
            public void onExit(){}public void onMediaAction(String token,int a){}public void onVolume(int d){}public void onUtilitiesKeepAwake(){taps[0]++;}
            public String privilegeStatus(){return "Fixture";}public String controllerStatus(){return "Stopped";}
            public PodWifiStatus.Snapshot wifiStatus(){return new PodWifiStatus.Snapshot(PodWifiStatus.DISCONNECTED,-1);}public int volumePercent(){return 50;}
        });
        int spec=View.MeasureSpec.makeMeasureSpec(416,View.MeasureSpec.EXACTLY);nativeView.measure(spec,spec);nativeView.layout(0,0,416,416);nativeView.setPage(3);
        event(nativeView, 0, 208, 240); event(nativeView, 1, 208, 240);
        check(accuracy(nativeView).open(), "Activity opens details");
        Bitmap details = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        nativeView.draw(new Canvas(details));
        saveAccuracy(details, "ordinary");
        details.recycle();
        event(nativeView, 0, 96, 54); event(nativeView, 1, 96, 54);
        check(!accuracy(nativeView).open() && taps[0] == 0, "Activity back without side effects");
        event(nativeView,0,208,343);event(nativeView,1,208,343);check(taps[0]==1,"Ordinary Pod path routes exactly one checkbox callback");
        event(nativeView,0,208,343);nativeView.setPage(0);nativeView.setPage(3);event(nativeView,1,208,343);check(taps[0]==1,"Page change invalidates old checkbox contact");
        event(nativeView,0,208,343);cancelMultiple(nativeView);event(nativeView,1,208,343);
        check(!pressActive(nativeView)&&taps[0]==1,"Multi-pointer cancel clears ordinary Pod checkbox without a toggle");
    }
    private static UtilityAccuracy accuracy(View view) throws Exception {
        var field = view.getClass().getDeclaredField("accuracy");
        field.setAccessible(true);
        return (UtilityAccuracy) field.get(view);
    }

    private void saveAccuracy(Bitmap frame, String name) throws Exception {
        File directory = new File(getTargetContext().getExternalFilesDir(null), "utilities-awake-tests");
        check(directory.isDirectory() || directory.mkdirs(), "Accuracy directory");
        try (FileOutputStream out = new FileOutputStream(new File(directory, "accuracy-" + name + ".png"))) {
            check(frame.compress(Bitmap.CompressFormat.PNG, 100, out), "Accuracy screen saved");
        }
    }

    private void artwork()throws Exception{
        var match = SettingsSearch.search("utilities accuracy").stream()
                .filter(item -> item.title().equals("Utilities")).findFirst().orElseThrow();
        check(match.page() == UtilitiesSettingsActivity.class
                && AllSettingsCatalog.rows().stream().anyMatch(row -> row.entry().equals(match)),
                "Accuracy finds the Utilities page in both searches");
        File directory=new File(getTargetContext().getExternalFilesDir(null),"utilities-awake-tests");check(directory.isDirectory()||directory.mkdirs(),"Own render directory");
        Context bitmapContext=new ContextWrapper(fixture){@Override public android.content.pm.ApplicationInfo getApplicationInfo(){var info=new android.content.pm.ApplicationInfo(super.getApplicationInfo());info.uid=2000;return info;}};
        SafeBitmapText font=SafeBitmapText.get(bitmapContext);check(28+font.width(UtilitiesAwakeControl.LABEL,13,false)<=256,"Single-line bundled-font caption fits row");
        for(boolean enabled:new boolean[]{true,false})for(boolean bitmap:new boolean[]{false,true}){
            WidgetScreenAwakeSettings.setUtilities(fixture,enabled);Bitmap frame=PodWidgetDeckActivity.renderPageBitmap(bitmap?bitmapContext:fixture,new String[0],"",PodWidgetDeckActivity.DeckState.empty(),3);
            try{try(FileOutputStream output=new FileOutputStream(new File(directory,(enabled?"on":"off")+(bitmap?"_bitmap":"_native")+".png"))){check(frame.compress(Bitmap.CompressFormat.PNG,100,output),"PNG saved");}}finally{frame.recycle();}
        }
    }
    private static void event(View view,int action,float x,float y){long now=SystemClock.uptimeMillis();MotionEvent event=MotionEvent.obtain(now,now,action,x,y,0);try{view.onTouchEvent(event);}finally{event.recycle();}}
    private static boolean pressActive(View view)throws Exception{java.lang.reflect.Field field=view.getClass().getDeclaredField("utilitiesAwakePress");field.setAccessible(true);return ((UtilitiesAwakeControl.Press)field.get(view)).active;}
    private static void cancelMultiple(View view){
        MotionEvent.PointerProperties[] properties=new MotionEvent.PointerProperties[2];MotionEvent.PointerCoords[] coordinates=new MotionEvent.PointerCoords[2];
        for(int i=0;i<2;i++){properties[i]=new MotionEvent.PointerProperties();properties[i].id=i;properties[i].toolType=MotionEvent.TOOL_TYPE_FINGER;coordinates[i]=new MotionEvent.PointerCoords();coordinates[i].x=208;coordinates[i].y=343;coordinates[i].pressure=1;coordinates[i].size=1;}
        long now=SystemClock.uptimeMillis();MotionEvent event=MotionEvent.obtain(now,now,MotionEvent.ACTION_CANCEL,2,properties,coordinates,0,0,1,1,0,0,android.view.InputDevice.SOURCE_TOUCHSCREEN,0);
        try{view.onTouchEvent(event);}finally{event.recycle();}
    }
    private void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
}
