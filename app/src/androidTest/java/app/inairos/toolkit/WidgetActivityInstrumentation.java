package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.view.MotionEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicReference;

/** Fake power + synthetic raw callbacks only; no native reader/grab, power action or personal preferences. */
public final class WidgetActivityInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
            check("1".equals(qemu)&&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),"Isolated emulator required");
            AtomicReference<Throwable> failure=new AtomicReference<>();
            runOnMainSync(()->{try{policy();raw();}catch(Throwable error){failure.set(error);}});
            if(failure.get()!=null)throw new AssertionError(failure.get());
            result.putString("result","PASS: event-only Root/shell activity reporting, all-widget eligibility/throttle/clock/errors/close/no-wake, real raw touch/held-contact callbacks, immediate held-volume activity, unchanged screenshot/page/native-key arbitration");finish(-1,result);
        }catch(Throwable error){result.putString("result","FAIL: "+error);finish(0,result);}
    }
    private static final class Power implements PodWidgetUserActivity.Backend {
        boolean awake=true,fail;int queries,calls,closes;long timestamp;
        public boolean awake(){queries++;return awake;}
        public void report(long now){if(fail)throw new SecurityException("Synthetic fixture");calls++;timestamp=now;}
        public void close(){closes++;}
    }
    private void policy(){
        for(int uid:new int[]{0,2000}){
            long[] clock={1000};Power power=new Power();PodWidgetUserActivity activity=new PodWidgetUserActivity(()->clock[0],power,uid);
            check(!activity.report(false)&&power.queries==0,"Ineligible events do not even query power");
            check(activity.report(true)&&power.calls==1&&power.timestamp==1000,"First genuine event reports current time");
            check(!activity.report(true)&&power.queries==1,"Duplicate burst is coalesced");
            clock[0]=1249;check(!activity.report(true),"Sub-interval event rejected");clock[0]=1250;check(activity.report(true),"Next real event accepted");
            for(int page=0;page<WidgetPages.COUNT;page++){clock[0]+=1000;check(activity.report(WidgetActivityPolicy.eligible(true,false,true,true,false)),"Physical page eligible: "+page);}
            int before=power.calls;clock[0]+=30000;check(power.calls==before,"No event means no idle work/report");
            power.awake=false;check(!activity.report(true)&&power.calls==before,"Manual sleep/missing primary display cannot report or wake");
            clock[0]+=250;power.awake=true;power.fail=true;check(!activity.report(true)&&power.calls==before,"Permission/API failure is not success");
            clock[0]+=250;power.fail=false;check(activity.report(true),"Later genuine event may retry transient failure");
            before=power.calls;activity.close();activity.close();clock[0]+=1000;
            check(!activity.report(true)&&power.calls==before&&power.closes==1,"Close is terminal and idempotent");
        }
        Power power=new Power();PodWidgetUserActivity denied=new PodWidgetUserActivity(()->1000,power,10096);
        check(!denied.report(true)&&power.queries==0&&power.calls==0,"Ordinary app UID never invokes privileged power API");denied.close();
    }
    private void raw()throws Exception{
        Context fixture=new ContextWrapper(getTargetContext()){
            @Override public SharedPreferences getSharedPreferences(String name,int mode){return getBaseContext().getSharedPreferences("widget_activity_fixture",mode);}
        };
        fixture.getSharedPreferences("",0).edit().clear().commit();
        int[] activity={0};ArrayList<String> actions=new ArrayList<>();
        RawPodInputController.Listener listener=(RawPodInputController.Listener)Proxy.newProxyInstance(
                RawPodInputController.Listener.class.getClassLoader(),new Class<?>[]{RawPodInputController.Listener.class},(proxy,method,args)->{
                    if(method.getName().equals("onPodWidgetDeckInteraction"))activity[0]++;
                    if(method.getName().equals("onPodWidgetDeckPage"))actions.add("page:"+args[0]);
                    if(method.getName().equals("onPodWidgetScreenshotRequested"))actions.add("shot");
                    return method.getReturnType()==boolean.class?false:null;
                });
        CircularGestureView.Input input=new CircularGestureView.Input(){
            public boolean isReady(){return true;}public void sendKey(int key){throw new AssertionError("Unexpected injection");}
            public void swipe(float a,float b,float c,float d,long duration){throw new AssertionError("Unexpected swipe");}
            public void scroll(float amount){throw new AssertionError("Unexpected scroll");}
        };
        RawPodInputController raw=new RawPodInputController(fixture,listener,input,(code,value)->actions.add("native:"+code+":"+value));
        set(raw,"running",true);set(raw,"keysExclusive",true);set(raw,"podWidgetDeckActive",true);
        Method key=RawPodInputController.class.getDeclaredMethod("handleHardwareKey",int.class,int.class);key.setAccessible(true);
        Method frame=RawPodInputController.class.getDeclaredMethod("handlePodWidgetDeckFrame",int.class,int.class,float.class,float.class,long.class);frame.setAccessible(true);
        try{
            key.invoke(raw,115,1);check(activity[0]==1&&actions.isEmpty(),"Volume down edge refreshes before release without navigation");
            key.invoke(raw,115,2);check(activity[0]==2&&actions.isEmpty(),"Genuine held-key repeat refreshes without repeating action");
            key.invoke(raw,115,0);check(actions.equals(java.util.List.of("page:1")),"Single-key release still navigates exactly once");actions.clear();
            key.invoke(raw,115,1);key.invoke(raw,114,1);key.invoke(raw,115,0);key.invoke(raw,114,0);
            check(actions.isEmpty(),"Quick two-key overlap never captures, rearranges or changes volume");
            key.invoke(raw,115,1);key.invoke(raw,114,1);
            Field shortcut=RawPodInputController.class.getDeclaredField("widgetScreenshot");shortcut.setAccessible(true);
            set(shortcut.get(raw),"togetherAt",android.os.SystemClock.uptimeMillis()-WidgetScreenshotShortcut.HOLD_MS);
            key.invoke(raw,115,0);key.invoke(raw,114,0);
            check(actions.equals(java.util.List.of("shot")),"Held keys capture once while genuine-key awake callbacks remain intact");actions.clear();
            int before=activity[0];set(raw,"rawPointerCount",1);
            frame.invoke(raw,0,1,180f,220f,android.os.SystemClock.uptimeMillis());
            check(activity[0]>before,"Real widget contact refreshes activity");
            Field pulseField=RawPodInputController.class.getDeclaredField("podWidgetActivityPulse");pulseField.setAccessible(true);Runnable pulse=(Runnable)pulseField.get(raw);
            before=activity[0];pulse.run();check(activity[0]==before+1,"Existing held-touch pulse refreshes activity");
            set(raw,"rawPointerCount",0);frame.invoke(raw,1,0,180f,220f,android.os.SystemClock.uptimeMillis());
            before=activity[0];pulse.run();check(activity[0]==before,"Lifted contact stops heartbeat");
            set(raw,"podWidgetDeckActive",false);key.invoke(raw,114,1);key.invoke(raw,114,0);
            check(activity[0]==before&&actions.equals(java.util.List.of("native:114:1","native:114:0")),"Outside widgets native volume remains unchanged");
            set(raw,"running",false);key.invoke(raw,115,1);check(activity[0]==before,"Stopped raw controller never refreshes");
        }finally{
            set(raw,"running",false);set(raw,"keysExclusive",false);set(raw,"rawPointerCount",0);set(raw,"podWidgetDeckActive",false);
            // No hardware start/stop is used by this fixture.
            Field mainField=RawPodInputController.class.getDeclaredField("main");mainField.setAccessible(true);
            ((Handler)mainField.get(raw)).removeCallbacksAndMessages(null);
            fixture.getSharedPreferences("",0).edit().clear().commit();
        }
    }
    private static void set(Object object,String name,Object value)throws Exception{Field field=object.getClass().getDeclaredField(name);field.setAccessible(true);field.set(object,value);}
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
}
