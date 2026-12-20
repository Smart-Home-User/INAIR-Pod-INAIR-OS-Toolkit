package app.inairos.toolkit;

import android.app.Instrumentation;
import android.os.Bundle;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.GestureDetector;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewConfiguration;
import java.lang.reflect.Proxy;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/** Packet inspection only: never injects input or connects a privileged service. */
public final class PinchPacketInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    @Override public void onStart() {
        Throwable[] failure = {null};
        runOnMainSync(() -> {
        try {
            ClassLoader loader = getTargetContext().getClassLoader();
            Class<?> targetType = loader.loadClass("app.inairos.toolkit.PinchSession$Target");
            Class<?> packetType = loader.loadClass("app.inairos.toolkit.PinchSession$Packet");
            Constructor<?> targetConstructor = targetType.getDeclaredConstructor(int.class, int.class, int.class, int.class, int.class);
            targetConstructor.setAccessible(true);
            var config = ViewConfiguration.get(getTargetContext());
            int minSpan = config.getScaledMinimumScalingSpan();
            int spanSlop = config.getScaledTouchSlop() * 2;
            Object target = targetConstructor.newInstance(17,1920,1080,minSpan,spanSlop);
            Constructor<?> packetConstructor = packetType.getDeclaredConstructor(targetType,int.class,int.class,float.class,long.class,long.class);
            packetConstructor.setAccessible(true);
            Method create = loader.loadClass("app.inairos.toolkit.PinchEvent").getDeclaredMethod("create",packetType);
            create.setAccessible(true);
            for (int action : new int[]{0,261,2,262,1,3}) {
                int count = action == 0 || action == 1 ? 1 : 2;
                Object packet = packetConstructor.newInstance(target,action,count,240f,100L,120L);
                MotionEvent event = (MotionEvent) create.invoke(null,packet);
                try {
                    check(event.getAction()==action && event.getPointerCount()==count,"pointer/action shape");
                    check(event.getSource()==InputDevice.SOURCE_TOUCHSCREEN,"touchscreen source");
                    check(event.getDownTime()==100 && event.getEventTime()==120,"fixed time");
                    for (int i=0;i<count;i++) {
                        check(event.getPointerId(i)==i && event.getToolType(i)==MotionEvent.TOOL_TYPE_FINGER,"stable finger identity");
                        // Corner to corner around the window center.
                        double angle=Math.atan2(1080-16,1920-16);
                        float side=i==0?-.5f:.5f;
                        check(Math.abs(event.getX(i)-(960f+side*240f*(float)Math.cos(angle)))<.01f
                                && Math.abs(event.getY(i)-(540f+side*240f*(float)Math.sin(angle)))<.01f,"window-local coordinates");
                    }
                    if (action==261||action==262) check(event.getActionIndex()==1,"second-pointer index");
                    if (action==262) check(event.getPressure(0)==1f && event.getPressure(1)==0f,"lifted pointer pressure");
                } finally { event.recycle(); }
            }
            checkReceivers(loader,create,targetType,target,minSpan);
        } catch (Throwable problem) { failure[0]=problem; }
        });
        Bundle result = new Bundle();
        result.putString("result",failure[0]==null?"PASS: pinch packets and actual Android ScaleGestureDetector completion; zoom lifts (736) without fling, unscaled pinch cancels without click; no injection":"FAIL: "+failure[0]);
        finish(failure[0]==null?-1:0,result);
    }
    private void checkReceivers(ClassLoader loader,Method create,Class<?> targetType,Object target,int minSpan) throws Exception {
        for (float[] scales:new float[][]{{1.2f},{1.2f,1.4f,1.6f},{.8f,.7f,.6f}}) {
            int[] counts={0,0,0,0,0};
            float[] startSpan={0f};
            java.util.List<Integer> actions=new java.util.ArrayList<>();
            var context=getTargetContext();
            View button=new View(context);
            button.setClickable(true); button.layout(0,0,1920,1080);
            button.setOnClickListener(v->counts[3]++);
            ScaleGestureDetector scale=new ScaleGestureDetector(context,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
                @Override public boolean onScaleBegin(ScaleGestureDetector detector){counts[0]++;return true;}
                @Override public boolean onScale(ScaleGestureDetector detector){counts[1]++;return true;}
                @Override public void onScaleEnd(ScaleGestureDetector detector){counts[2]++;}
            });
            GestureDetector scroll=new GestureDetector(context,new GestureDetector.SimpleOnGestureListener(){
                @Override public boolean onDown(MotionEvent event){return true;}
                @Override public boolean onFling(MotionEvent a,MotionEvent b,float x,float y){counts[4]++;return true;}
            });
            Class<?> sessionType=loader.loadClass("app.inairos.toolkit.PinchSession");
            Class<?> outputType=loader.loadClass("app.inairos.toolkit.PinchSession$Output");
            Object output=Proxy.newProxyInstance(loader,new Class<?>[]{outputType},(proxy,method,args)->{
                if(!method.getName().equals("send"))throw new AssertionError(method.getName());
                MotionEvent event=(MotionEvent)create.invoke(null,args[0]);
                try {
                    if(event.getActionMasked()==MotionEvent.ACTION_POINTER_DOWN)
                        startSpan[0]=(float)Math.hypot(event.getX(1)-event.getX(0),event.getY(1)-event.getY(0));
                    if(event.getActionMasked()==MotionEvent.ACTION_MOVE)
                        check(Math.hypot(event.getX(1)-event.getX(0),event.getY(1)-event.getY(0))>=minSpan,"move remains above Android minimum");
                    actions.add(event.getActionMasked());
                    scale.onTouchEvent(event);scroll.onTouchEvent(event);button.onTouchEvent(event);return true;
                }
                finally{event.recycle();}
            });
            Constructor<?> constructor=sessionType.getDeclaredConstructor(outputType); constructor.setAccessible(true);
            Object session=constructor.newInstance(output);
            Method begin=sessionType.getDeclaredMethod("begin",targetType,long.class);
            Method move=sessionType.getDeclaredMethod("move",float.class,long.class);
            Method end=sessionType.getDeclaredMethod("end",long.class);
            begin.setAccessible(true);move.setAccessible(true);end.setAccessible(true);
            long now=android.os.SystemClock.uptimeMillis();
            check((Boolean)begin.invoke(session,target,now),"receiver begin");
            check(Math.abs(startSpan[0]-Math.min(2f*minSpan,(minSpan+(float)Math.hypot(1904f,1064f))/2f))<.5f,"density-sized starting span");
            for(int i=0;i<scales.length;i++)check((Boolean)move.invoke(session,scales[i],now+20L*(i+1)),"receiver move");
            // The helper lifts only once the pair was still for LIFT_STILL_MS.
            long last=now+20L*scales.length;
            end.invoke(session,last+50L);
            check(counts[0]==1 && counts[2]==1 && !scale.isInProgress(),"Android scale ends cleanly");
            if(scales.length>1)check(counts[1]>0,"Android receives continuous zoom");
            int n=actions.size();
            check(n>=2 && actions.get(n-2)==MotionEvent.ACTION_POINTER_UP && actions.get(n-1)==MotionEvent.ACTION_UP,
                    "736: a pinch that zoomed lifts like real fingers, so the app keeps the zoom");
            // A plain clickable view under the first finger sees an UP, as with real fingers;
            // scrolling parents take the contact over (CANCEL) once the fingers move.
            check(counts[4]==0,"no fling after the still lift: flings="+counts[4]);
        }
        // A pinch that never scaled still ends in CANCEL: no click, no fling.
        {
            int[] clicks={0};
            java.util.List<Integer> actions=new java.util.ArrayList<>();
            var context=getTargetContext();
            View button=new View(context);
            button.setClickable(true); button.layout(0,0,1920,1080);
            button.setOnClickListener(v->clicks[0]++);
            Class<?> sessionType=loader.loadClass("app.inairos.toolkit.PinchSession");
            Class<?> outputType=loader.loadClass("app.inairos.toolkit.PinchSession$Output");
            Object output=Proxy.newProxyInstance(loader,new Class<?>[]{outputType},(proxy,method,args)->{
                MotionEvent event=(MotionEvent)create.invoke(null,args[0]);
                try { actions.add(event.getActionMasked()); button.onTouchEvent(event); return true; }
                finally { event.recycle(); }
            });
            Constructor<?> constructor=sessionType.getDeclaredConstructor(outputType); constructor.setAccessible(true);
            Object session=constructor.newInstance(output);
            Method begin=sessionType.getDeclaredMethod("begin",targetType,long.class);
            Method move=sessionType.getDeclaredMethod("move",float.class,long.class);
            Method end=sessionType.getDeclaredMethod("end",long.class);
            begin.setAccessible(true);move.setAccessible(true);end.setAccessible(true);
            long now=android.os.SystemClock.uptimeMillis();
            check((Boolean)begin.invoke(session,target,now),"tiny pinch begins");
            move.invoke(session,1.01f,now+20);
            end.invoke(session,now+200);
            check(actions.get(actions.size()-1)==MotionEvent.ACTION_CANCEL && clicks[0]==0 && !button.isPressed(),
                    "a pinch that never scaled cancels, so it cannot click");
        }
    }
    private static void check(boolean value,String message) { if(!value)throw new AssertionError(message); }
}
