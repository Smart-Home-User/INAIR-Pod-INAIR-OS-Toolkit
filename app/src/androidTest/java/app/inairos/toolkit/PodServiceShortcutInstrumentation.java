package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/** Isolated synthetic callbacks only. Never starts readers, takes grabs, changes service or requests root. */
public final class PodServiceShortcutInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
            check("1".equals(qemu)&&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),"Isolated emulator required");
            AtomicReference<Throwable> failure=new AtomicReference<>();
            runOnMainSync(()->{try{holds();cancellation();ordinary();assets();}catch(Throwable e){failure.set(e);}});
            if(failure.get()!=null)throw new AssertionError(failure.get());
            realCountdown();
            result.putString("result","PASS: all ten Pod widget service holds/either key/both release orders, default/blocked/native/modal routes, cutoff/countdown, multi-touch/drift/clock/key/option/lifecycle cancellation, native short presses and screenshot/page arbitration, compact start/stop feedback; no hardware input or backend mutation");
            finish(-1,result);
        }catch(Throwable e){result.putString("result","FAIL: "+e);finish(0,result);}
    }
    private final class Fixture implements AutoCloseable {
        final Context context=new ContextWrapper(getTargetContext()){
            @Override public SharedPreferences getSharedPreferences(String name,int mode){return getBaseContext().getSharedPreferences("pod_service_shortcut_fixture",mode);}
        };
        final ArrayList<String> actions=new ArrayList<>();
        final RawPodInputController raw;
        Fixture(boolean widget)throws Exception{
            context.getSharedPreferences("",0).edit().clear().commit();
            RawPodInputController.Listener listener=(RawPodInputController.Listener)Proxy.newProxyInstance(
                    RawPodInputController.Listener.class.getClassLoader(),new Class<?>[]{RawPodInputController.Listener.class},(proxy,method,args)->{
                        switch(method.getName()){
                            case "onStopRequested"->actions.add("stop");
                            case "onStopArmed"->actions.add("armed");
                            case "onHoldProgress"->actions.add("progress:"+args[0]);
                            case "onReleaseHint"->actions.add("release:"+args[0]+":"+args[1]);
                            case "onPodWidgetDeckPage"->actions.add("page:"+args[0]);
                            case "onPodWidgetScreenshotRequested"->actions.add("shot");
                            case "onPodWidgetDeckPointer"->actions.add("pointer:"+args[0]);
                            case "onPodWidgetDeckGesture","onPodWidgetDeckHold"->actions.add("widget-action");
                            case "onMappedShortcutRequested"->actions.add("mapping:"+args[0]);
                        }
                        return method.getReturnType()==boolean.class?false:null;
                    });
            CircularGestureView.Input input=new CircularGestureView.Input(){
                public boolean isReady(){return true;}
                public void sendKey(int key){throw new AssertionError("Unexpected injected key");}
                public void swipe(float a,float b,float c,float d,long t){throw new AssertionError("Unexpected swipe");}
                public void scroll(float amount){throw new AssertionError("Unexpected scroll");}
            };
            raw=new RawPodInputController(context,listener,input,(code,value)->actions.add("native:"+code+":"+value));
            set(raw,"running",true);set(raw,"keysExclusive",true);set(raw,"podWidgetDeckActive",widget);
            raw.setServiceShortcutEnabled(true);
            set(raw,"centerVolumeAction",AppPreferences.ShortcutAction.NATIVE_DEFAULT.code);
        }
        void key(int code,int value)throws Exception{invoke(raw,"handleHardwareKey",new Class<?>[]{int.class,int.class},code,value);}
        void frame(int count,float x,float y,boolean valid)throws Exception{
            Class<?> type=Class.forName("app.inairos.toolkit.RawPodInputController$TouchFrame");
            var ctor=type.getDeclaredConstructors()[0];ctor.setAccessible(true);
            int[] ids=new int[count];float[] xs=new float[count],ys=new float[count];
            for(int i=0;i<count;i++){ids[i]=i;xs[i]=x;ys[i]=y;}
            Object frame=ctor.newInstance(0,1L,1L,ids,xs,ys,x,y,x,y,SystemClock.uptimeMillis(),valid);
            set(raw,"latestTouchFrame",frame);invoke(raw,"handleFrame",new Class<?>[]{type},frame);
        }
        void center()throws Exception{frame(1,208,208,true);actions.clear();}
        void elapsed(long ms)throws Exception{set(raw,"pendingModeKeyAt",SystemClock.uptimeMillis()-ms);}
        void timer(String field)throws Exception{((Runnable)get(raw,field)).run();}
        boolean scheduled(String field)throws Exception{return ((Handler)get(raw,"main")).hasCallbacks((Runnable)get(raw,field));}
        boolean owns()throws Exception{return (boolean)get(raw,"serviceOnlyHold");}
        void noLeak(){check(actions.stream().noneMatch(s->s.startsWith("page:")||s.equals("shot")||s.equals("widget-action")||s.startsWith("mapping:")||s.startsWith("native:")),"Service hold leaked another action: "+actions);}
        int stops(){return (int)actions.stream().filter("stop"::equals).count();}
        @Override public void close(){try{
            set(raw,"running",false);set(raw,"keysExclusive",false);set(raw,"podWidgetDeckActive",false);
            ((Handler)get(raw,"main")).removeCallbacksAndMessages(null);
            context.getSharedPreferences("",0).edit().clear().commit();
        }catch(Exception e){throw new AssertionError(e);}}
    }
    private void holds()throws Exception{
        for(int page=0;page<WidgetPages.COUNT;page++)for(int code:new int[]{114,115})for(boolean touchFirst:new boolean[]{false,true})try(Fixture f=new Fixture(true)){
            f.center();f.key(code,1);check(f.owns(),"Widget page "+page+" service hold not admitted");
            check(f.scheduled("modeKeyLongPress")&&f.scheduled("holdProgress"),"Countdown/deadline not scheduled");
            f.elapsed(500);f.timer("holdProgress");check(f.actions.contains("progress:1"),"First countdown missing");
            f.elapsed(1000);f.timer("modeKeyLongPress");check(!f.actions.contains("armed"),"Stop armed early");
            f.elapsed(2000);f.timer("modeKeyLongPress");check(f.actions.contains("armed")&&f.actions.contains("release:STOP:3"),"Ready/release hint missing");
            if(touchFirst){f.frame(0,208,208,true);check(f.stops()==0,"Finger-only release stopped");f.key(code,0);}
            else{f.key(code,0);check(f.stops()==0,"Key-only release stopped");f.frame(0,208,208,true);}
            check(f.stops()==1&&!f.owns(),"Full release must stop exactly once");f.noLeak();
            f.key(code,0);f.frame(0,208,208,true);check(f.stops()==1,"Duplicate release stopped twice");
        }
        for(int route=0;route<5;route++)for(int code:new int[]{114,115})try(Fixture f=new Fixture(false)){
            if(route==1){set(f.raw,"centerVolumeAction",AppPreferences.ShortcutAction.GESTURE_CONTROLS.code);set(f.raw,"customActivationAllowed",false);}
            if(route==2)set(f.raw,"displayMenuActive",true);
            if(route==3)set(f.raw,"displayMenuPointerMode",true);
            if(route==4){set(f.raw,"centerVolumeAction",AppPreferences.ShortcutAction.WINDOW_CONTROLS.code);if(code==115)continue;}
            f.center();f.key(code,1);check(f.owns(),"Fallback route missing: "+route+"/"+code);
            f.elapsed(2000);f.timer("modeKeyLongPress");f.key(code,0);f.frame(0,208,208,true);check(f.stops()==1,"Fallback stop failed");f.noLeak();
        }
        try(Fixture f=new Fixture(true)){
            f.center();f.key(115,1);f.elapsed(2000);f.key(115,0);f.frame(0,208,208,true);
            check(f.stops()==1,"A due timer cannot be outrun by queued key release");f.noLeak();
        }
        for(CircularGestureView.Mode mode:CircularGestureView.Mode.values())for(int code:new int[]{114,115})try(Fixture f=new Fixture(false)){
            set(f.raw,"active",true);((CircularGestureView)get(f.raw,"gestureView")).restoreMode(mode);
            set(f.raw,"centerVolumeAction",AppPreferences.ShortcutAction.GESTURE_CONTROLS.code);
            f.center();f.key(code,1);check(!f.owns(),"Existing custom short mapping owner changed");
            f.elapsed(2000);f.timer("modeKeyLongPress");f.key(code,0);f.frame(0,208,208,true);
            check(f.stops()==1,"Custom mode service stop changed: "+mode);f.noLeak();
        }
    }
    private void cancellation()throws Exception{
        for(int reason=0;reason<9;reason++)for(boolean alreadyReady:new boolean[]{false,true})try(Fixture f=new Fixture(true)){
            f.center();f.key(115,1);
            if(alreadyReady){f.elapsed(2000);f.timer("modeKeyLongPress");}
            switch(reason){
                case 0->f.frame(2,208,208,true);
                case 1->f.frame(1,350,208,true);
                case 2->f.frame(1,208,208,false);
                case 3->f.key(114,1);
                case 4->f.raw.setServiceShortcutEnabled(false);
                case 5->f.key(102,1);
                case 6->f.key(116,1);
                case 7->invoke(f.raw,"cancelTimers",new Class<?>[0]);
                case 8->{set(f.raw,"pendingActive",false);invoke(f.raw,"cancelTimers",new Class<?>[0]);}
            }
            f.elapsed(3000);f.timer("modeKeyLongPress");f.key(115,0);if(reason==3)f.key(114,0);
            f.frame(0,208,208,true);check(f.stops()==0&&!f.owns(),"Cancelled chord stopped or remained owned: "+reason);
            check(!f.scheduled("modeKeyLongPress")&&!f.scheduled("holdProgress"),"Cancelled timer survived");
            check(f.actions.stream().noneMatch(s->s.startsWith("page:")||s.equals("shot")||s.equals("widget-action")),"Cancelled chord leaked widget action");
            if(reason==8)check(f.scheduled("completeModeHandoff"),"Explicit queued state never resumes after release");
        }
        try(Fixture f=new Fixture(true)){
            f.center();f.key(115,1);f.elapsed(100);f.key(115,0);f.frame(0,208,208,true);check(f.stops()==0,"Short widget chord stopped");f.noLeak();
            f.center();f.key(115,1);f.elapsed(2000);f.timer("modeKeyLongPress");f.key(115,0);f.frame(0,208,208,true);check(f.stops()==1,"Fresh chord after cancellation cannot stop");
        }
        try(Fixture f=new Fixture(false)){
            f.key(115,1);f.center();f.key(115,2);check(!f.owns(),"Pre-held/repeat key armed");
        }
    }
    private void realCountdown(){
        Fixture[] fixture={null};AtomicReference<Throwable> error=new AtomicReference<>();
        try{
            runOnMainSync(()->{try{fixture[0]=new Fixture(true);fixture[0].center();fixture[0].key(114,1);}catch(Throwable e){error.set(e);}});
            if(error.get()!=null)throw new AssertionError(error.get());
            SystemClock.sleep(2300); // Only the isolated fixture's main-handler countdown, no physical key input.
            runOnMainSync(()->{try{
                Fixture f=fixture[0];check(f.actions.contains("progress:1")&&f.actions.contains("progress:3")&&f.actions.contains("armed"),"Real scheduled countdown did not reach Ready");
                f.key(114,0);f.frame(0,208,208,true);check(f.stops()==1,"Real timer's full release did not stop");f.noLeak();
            }catch(Throwable e){error.set(e);}});
            if(error.get()!=null)throw new AssertionError(error.get());
        }finally{runOnMainSync(()->{if(fixture[0]!=null)fixture[0].close();});}
    }
    private void ordinary()throws Exception{
        try(Fixture f=new Fixture(true)){
            f.key(115,1);f.key(115,2);f.key(115,0);check(f.actions.equals(java.util.List.of("page:1")),"Ordinary page/repeat changed");f.actions.clear();
            f.key(115,1);f.key(114,1);f.key(115,0);f.key(114,0);check(f.actions.isEmpty(),"Quick screenshot chord must not capture or navigate");
            f.key(115,1);f.key(114,1);
            set(get(f.raw,"widgetScreenshot"),"togetherAt",SystemClock.uptimeMillis()-WidgetScreenshotShortcut.HOLD_MS);
            f.key(115,0);f.key(114,0);check(f.actions.equals(java.util.List.of("shot")),"Qualified screenshot hold preserves service/page arbitration");
        }
        try(Fixture f=new Fixture(true)){
            f.raw.setServiceShortcutEnabled(false);f.center();f.key(115,1);check(!f.owns(),"Disabled shortcut owns input");
            check(!f.scheduled("modeKeyLongPress"),"Disabled hold timer scheduled");
        }
        for(int code:new int[]{114,115})try(Fixture f=new Fixture(false)){
            f.center();f.key(code,1);f.elapsed(100);f.key(code,0);f.frame(0,208,208,true);
            check(f.actions.contains("native:"+code+":1")&&f.actions.contains("native:"+code+":0")&&f.stops()==0,"Native default short volume changed");
        }
        try(Fixture f=new Fixture(false)){
            set(f.raw,"centerVolumeAction",AppPreferences.ShortcutAction.WINDOW_CONTROLS.code);
            f.center();f.key(115,1);check(!f.owns()&&f.scheduled("modeKeyLongPress"),"Mapped short key must retain mapping and independent service deadline");
            f.elapsed(100);f.key(115,0);f.frame(0,208,208,true);
            check(f.actions.contains("mapping:1")&&f.stops()==0,"Configured short mapping changed");
        }
    }
    private void assets()throws Exception{
        android.text.TextPaint caption=new android.text.TextPaint();caption.setTextSize(19);
        for(int mask=1;mask<=3;mask++)check(caption.measureText(ShortcutReleaseHint.text(mask))<=276,"Release instruction must fit one Pod line: "+mask);
        Map<String,byte[]> assets=ControllerFeedbackAssets.render(getTargetContext());
        String[] keys={"hold_progress_1_pod","hold_progress_3_pod","release_STOP_3_pod","release_START_3_pod",ControllerFeedbackAssets.STARTING+"_pod",ControllerFeedbackAssets.STARTED+"_pod",ControllerFeedbackAssets.SERVICE_STOPPED+"_pod"};
        File dir=new File(getTargetContext().getExternalFilesDir(null),"pod-service-shortcut-fixture");check(dir.isDirectory()||dir.mkdirs(),"Fixture preview directory");
        for(String key:keys){byte[] bytes=assets.get(key);check(bytes!=null,"Compact feedback missing: "+key);Bitmap b=BitmapFactory.decodeByteArray(bytes,0,bytes.length);
            check(b!=null&&b.getWidth()<=316&&b.getHeight()<=260,"Compact Pod bounds: "+key);
            for(float scale:new float[]{.65f,1f,1.5f,2f}){Bitmap scaled=Bitmap.createScaledBitmap(b,Math.round(b.getWidth()*scale),Math.round(b.getHeight()*scale),true);if(scaled!=b)scaled.recycle();}
            try(FileOutputStream out=new FileOutputStream(new File(dir,key+".png"))){out.write(bytes);}b.recycle();
        }
        StandbyChord chord=new StandbyChord();chord.touch(true);chord.key(true,1,0);check(!chord.poll(1999,true),"Start needs the full 2 seconds");
        check(!chord.poll(2000,true),"Start requires release");
        chord.key(true,0,2001);chord.touch(false);check(chord.poll(2001,false)&&!chord.poll(2002,false),"Standby start recognizer changed");
    }
    private static Object get(Object o,String name)throws Exception{Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o);}
    private static void set(Object o,String name,Object value)throws Exception{Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);f.set(o,value);}
    private static void invoke(Object o,String name,Class<?>[] types,Object...args)throws Exception{Method m=o.getClass().getDeclaredMethod(name,types);m.setAccessible(true);m.invoke(o,args);}
    private static void check(boolean v,String why){if(!v)throw new AssertionError(why);}
}
