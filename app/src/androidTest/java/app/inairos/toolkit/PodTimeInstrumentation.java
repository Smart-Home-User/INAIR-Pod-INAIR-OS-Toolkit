package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.view.MotionEvent;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;

/** Isolated emulator-only time artwork, circular inset and action-routing checks. */
public final class PodTimeInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args);start(); }
    @Override public void onStart() {
        Bundle result=new Bundle();
        try {
            Throwable[] mainFailure={null};
            runOnMainSync(()->{
                try {
                    touchTests();
                    artworkTests();
                    timingTests();
                } catch(Throwable failure) {mainFailure[0]=failure;}
            });
            if(mainFailure[0]!=null)throw mainFailure[0];
            result.putString("result","PASS: arc-free Timer/Stopwatch normal and helper-font artwork, circular insets, selector/fields/controls/raw once-only taps, countdown pause/resume/reset and monotonic timing");
            finish(-1,result);
        } catch(Throwable failure) {
            result.putString("result","FAIL: "+failure);finish(0,result);
        }
    }

    private void touchTests() {
        ArrayList<Integer> actions=new ArrayList<>();
        PodWidgetDeckWindowView view=new PodWidgetDeckWindowView(getTargetContext(),
                new PodWidgetDeckWindowView.Host() {
                    public void onExit() {} public void onMediaAction(String token,int action) {}
                    public void onVolume(int direction) {} public void onWidgetAction(int action) {actions.add(action);}
                    public void onHaptic() {} public void onPageChanged() {} public void onVisualChanged() {}
                    public void onSketchSettingsChanged(int a,int b,int c,int d,int e,boolean f) {}
                });
        try {
            view.layout(0,0,416,416);view.setEnabledPages(new int[]{7});view.showPage(7);
            int before=actions.size();
            tap(view,264,96);check(actions.size()==before+1&&last(actions)==2,"Select Stopwatch");
            tap(view,160,326);check(last(actions)==4,"Stopwatch Start/Pause");
            tap(view,278,326);check(last(actions)==5,"Stopwatch Reset");
            before=actions.size();tap(view,120,176);tap(view,208,96);tap(view,230,326);
            check(actions.size()==before,"Readout and gaps do not toggle modes or reset");
            tap(view,152,96);check(last(actions)==1,"Select Timer");
            for(int i=0;i<3;i++) {
                tap(view,TimeToolLayout.FIELDS[i].centerX(),176);
                check(last(actions)==10+i,"Select timer field "+i);
            }
            tap(view,148,270);check(last(actions)==6,"Timer minus");
            tap(view,268,270);check(last(actions)==7,"Timer plus");
            before=actions.size();pointer(view,0,120,326);pointer(view,1,150,326);
            check(actions.size()==before,"Drag does not activate a button");
            pointer(view,0,160,326);pointer(view,3,160,326);
            check(actions.size()==before,"Cancellation does not activate a button");
            view.handleRawPointer(0,160,326);view.handleRawPointer(1,160,326);
            view.handleRawGesture(160,326,160,326,70);
            check(actions.size()==before+1&&last(actions)==4,"Raw timer tap dispatches once");
        } finally {view.release();}
    }

    private void artworkTests() {
        try {
            Context normal=getTargetContext();
            Context helper=new ContextWrapper(normal) {
                @Override public android.content.pm.ApplicationInfo getApplicationInfo() {
                    android.content.pm.ApplicationInfo info=new android.content.pm.ApplicationInfo(super.getApplicationInfo());
                    info.uid=android.os.Process.myUid()==0?2000:0;return info;
                }
            };
            Method create=PodWidgetDeckActivity.class.getDeclaredMethod("createRenderView",
                    Context.class,String[].class,String.class,PodWidgetDeckActivity.DeckState.class);
            create.setAccessible(true);
            Method draw=PodWidgetDeckActivity.PodDeckView.class.getDeclaredMethod("drawTimeTools",Canvas.class);
            draw.setAccessible(true);
            Method measure=PodWidgetDeckActivity.PodDeckView.class.getDeclaredMethod("textWidth",String.class,float.class,boolean.class);
            measure.setAccessible(true);
            String[] names={"timer-ready","timer-running","timer-paused","timer-complete","timer-max",
                    "stopwatch-ready","stopwatch-running","stopwatch-paused","stopwatch-hours"};
            int[] modes={1,1,1,1,1,2,2,2,2};
            long[] values={60000,30500,30500,0,359999000,0,125000,125000,6000000};
            boolean[] running={false,true,false,false,false,false,true,false,false};
            for(Context context:new Context[]{normal,helper}) {
                for(int i=0;i<names.length;i++) {
                    PodWidgetDeckActivity.DeckState state=state(modes[i],values[i],running[i],i==4?359999000:60000);
                    Object view=create.invoke(null,context,null,"",state);
                    Bitmap ink=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
                    try {
                        draw.invoke(view,new Canvas(ink));
                        int pixels=0;
                        for(int y=0;y<416;y++)for(int x=0;x<416;x++) {
                            if(android.graphics.Color.alpha(ink.getPixel(x,y))==0)continue;
                            pixels++;
                            check(Math.hypot(x-208,y-208)<188,"Time artwork clears circular edge");
                            check(y>=74&&y<=352,"Artwork clears status and footer");
                        }
                        check(pixels>1000,"Visible time artwork");
                        if(modes[i]==1) {
                            for(int y=120;y<140;y++)for(int x=150;x<266;x++) {
                                check(android.graphics.Color.alpha(ink.getPixel(x,y))==0,
                                        "Timer leaves former arc area clear");
                            }
                        }
                        String value=TimeToolLayout.stopwatchText(values[i]);
                        float preferred=TimeToolLayout.STOPWATCH_DIGIT_SIZE;
                        float width=(float)measure.invoke(view,value,preferred,true);
                        float size=ClockFaceLayout.fitSize(preferred,width,TimeToolLayout.STOPWATCH_DIGIT_WIDTH);
                        check((float)measure.invoke(view,value,size,true)<=TimeToolLayout.STOPWATCH_DIGIT_WIDTH+.1f,
                                "Stopwatch fits measured native/helper glyphs");
                    } finally {ink.recycle();}
                    Bitmap frame=PodWidgetDeckActivity.renderPageBitmap(context,null,"",state,7);
                    try(FileOutputStream out=new FileOutputStream(new File(normal.getExternalCacheDir(),
                            names[i]+(context==helper?"-helper":"")+BuildConfig.VERSION_CODE+".png"))) {
                        frame.compress(Bitmap.CompressFormat.PNG,100,out);
                    } finally {frame.recycle();}
                }
            }
        } catch(Exception failure) {throw new IllegalStateException("Time artwork",failure);}
    }

    private void timingTests() {
        // No service is started or external state changed. Exercise the existing engine
        // in an unattached instance with emulator-owned context and fictitious timings.
        try {
            ControlOverlayService service=new ControlOverlayService();
            Method attach=ContextWrapper.class.getDeclaredMethod("attachBaseContext",Context.class);
            attach.setAccessible(true);attach.invoke(service,getTargetContext());
            Method action=ControlOverlayService.class.getDeclaredMethod("handlePodWidgetAction",int.class);
            action.setAccessible(true);
            Method remaining=ControlOverlayService.class.getDeclaredMethod("currentTimerRemaining",long.class);
            remaining.setAccessible(true);
            action.invoke(service,1);action.invoke(service,7);
            check(number(service,"timerRemainingMs")==60000&&number(service,"timerTotalMs")==60000,"Set duration");
            action.invoke(service,4);check(flag(service,"timerRunning"),"Timer starts");
            long started=number(service,"timerStartedAt");
            check((long)remaining.invoke(service,started+2500)==57500,"Monotonic remaining time");
            set(service,"timerStartedAt",android.os.SystemClock.elapsedRealtime()-2500);
            action.invoke(service,4);long paused=number(service,"timerRemainingMs");
            check(paused<=57500&&paused>56500&&!flag(service,"timerRunning"),"Pause freezes remaining time");
            check(number(service,"timerTotalMs")==60000,"Pause preserves original duration");
            action.invoke(service,4);check(flag(service,"timerRunning")&&number(service,"timerTotalMs")==60000,"Resume preserves original duration");
            action.invoke(service,7);check(number(service,"timerRemainingMs")==paused,"Cannot edit running timer");
            action.invoke(service,5);check(number(service,"timerRemainingMs")==0&&number(service,"timerTotalMs")==0&&!flag(service,"timerRunning"),"Reset clears timer and original duration");
            action.invoke(service,4);check(!flag(service,"timerRunning"),"Empty timer cannot start");
            action.invoke(service,2);action.invoke(service,4);
            set(service,"stopwatchStartedAt",android.os.SystemClock.elapsedRealtime()-2500);
            action.invoke(service,4);
            long elapsed=number(service,"stopwatchElapsedMs");
            check(elapsed>=2500&&elapsed<3500&&!flag(service,"stopwatchRunning"),"Stopwatch pause accumulates monotonic time");
            action.invoke(service,4);check(flag(service,"stopwatchRunning"),"Stopwatch resumes");
            action.invoke(service,5);check(number(service,"stopwatchElapsedMs")==0&&!flag(service,"stopwatchRunning"),"Stopwatch reset");
        } catch(Exception failure) {throw new IllegalStateException("Time engine",failure);}
    }

    private static PodWidgetDeckActivity.DeckState state(int mode,long value,boolean running,long total) {
        return new PodWidgetDeckActivity.DeckState(mode,value,running,1,0,
                Float.NaN,Float.NaN,Float.NaN,0,false,false,0,false,
                Float.NaN,Float.NaN,Float.NaN,0,false,false,
                Float.NaN,Float.NaN,Float.NaN,Float.NaN,0,Float.NaN,Float.NaN,Float.NaN)
                .withTimerTotal(total);
    }
    private static long number(Object value,String name)throws Exception {
        var field=value.getClass().getDeclaredField(name);field.setAccessible(true);return field.getLong(value);
    }
    private static boolean flag(Object value,String name)throws Exception {
        var field=value.getClass().getDeclaredField(name);field.setAccessible(true);return field.getBoolean(value);
    }
    private static void set(Object value,String name,long data)throws Exception {
        var field=value.getClass().getDeclaredField(name);field.setAccessible(true);field.setLong(value,data);
    }
    private static int last(ArrayList<Integer> actions) {return actions.get(actions.size()-1);}
    private static void tap(PodWidgetDeckWindowView view,float x,float y) {pointer(view,0,x,y);pointer(view,1,x,y);}
    private static void pointer(PodWidgetDeckWindowView view,int action,float x,float y) {
        long now=android.os.SystemClock.uptimeMillis();
        MotionEvent event=MotionEvent.obtain(now,now,action,x,y,0);
        try{view.onTouchEvent(event);}finally{event.recycle();}
    }
    private static void check(boolean condition,String message) {if(!condition)throw new AssertionError(message);}
}
