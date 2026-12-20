package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowManager;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicReference;

/** Owned emulator ordinary overlay only. No boot, backend, native input or permission grant. */
public final class WidgetStartupAnimationInstrumentation extends Instrumentation {
    private int checks;
    private WidgetStartupWaitingView view;
    private WindowManager windows;
    private WindowManager.LayoutParams params;
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        check("1".equals(Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu"))
                &&Build.MODEL.contains("sdk"),"owned emulator only");
        check(android.provider.Settings.canDrawOverlays(getTargetContext()),"harness must authorize only its own emulator fixture");
        main(()->{
            for(WidgetStartupProgress progress:WidgetStartupProgress.values())for(int mask=0;mask<8;mask++){
                boolean expected=progress.animatedRow()>=0&&mask==7;
                check(WidgetStartupWaitingView.shouldAnimate(progress,(mask&1)!=0,(mask&2)!=0,(mask&4)!=0)==expected,
                        "lifecycle/reduced-motion policy: "+progress+"/"+mask);
            }
            for(WidgetStartupProgress progress:new WidgetStartupProgress[]{WidgetStartupProgress.WAIT_SHIZUKU,WidgetStartupProgress.CONNECTING,WidgetStartupProgress.OPENING}){
                Bitmap previous=null;
                try{for(int dots=1;dots<=3;dots++){
                    Bitmap frame=render(progress,dots,"startup453-"+progress.name().toLowerCase(java.util.Locale.ROOT)+"-"+dots+".png");
                    if(previous!=null){check(!frame.sameAs(previous),"each ellipsis phase has different pixels");
                        // Header/copy, Close area and left checklist stay exactly stable.
                        check(sameOutsideDotGutter(frame,previous),"only the existing right-hand dot gutter changes");previous.recycle();}
                    previous=frame;
                }}finally{if(previous!=null)previous.recycle();}
            }
            Bitmap denied1=render(WidgetStartupProgress.ROOT_DENIED,1,null),denied3=render(WidgetStartupProgress.ROOT_DENIED,3,null);
            try{check(denied1.sameAs(denied3),"denial never draws busy dots");}finally{denied1.recycle();denied3.recycle();}
            windows=getTargetContext().getSystemService(WindowManager.class);
            view=new WidgetStartupWaitingView(getTargetContext(),()->{});
            params=new WindowManager.LayoutParams(416,416,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL|WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,PixelFormat.TRANSLUCENT);
            params.setTitle("Owned emulator startup animation fixture");windows.addView(view,params);
        });
        await(()->view.isAttachedToWindow()&&view.isShown()&&!view.hasWindowFocus(),2_500L,"visible fixture lacks input focus, like Pod startup");
        main(()->check((long)field("DOT_STEP_MS")==350L,"all startup steps share the approved 350ms cadence"));
        check(android.animation.ValueAnimator.areAnimatorsEnabled(),"owned emulator must permit motion for the positive live test");
        main(()->view.setProgress(WidgetStartupProgress.WAIT_SHIZUKU,false));
        await(()->(boolean)field("animationScheduled"),1_000L,"visible unfocused view schedules one pulse");
        AtomicReference<Integer> first=new AtomicReference<>();main(()->first.set((int)field("dotCount")));
        await(()->(int)field("dotCount")!=first.get(),1_100L,"dots actually advance without input focus");
        AtomicReference<String> description=new AtomicReference<>();main(()->description.set(view.getChildAt(0).getContentDescription().toString()));
        SystemClock.sleep(500L);main(()->check(description.get().equals(view.getChildAt(0).getContentDescription().toString()),"dot ticks never retrigger accessibility copy"));
        main(()->{params.flags&=~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;windows.updateViewLayout(view,params);});
        await(()->view.hasWindowFocus(),2_500L,"fixture subsequently gains focus");
        main(()->first.set((int)field("dotCount")));
        await(()->(int)field("dotCount")!=first.get(),1_100L,"pulse continues after focus gain");
        main(()->{params.flags|=WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;windows.updateViewLayout(view,params);});
        await(()->!view.hasWindowFocus(),2_500L,"fixture subsequently loses focus while visible");
        main(()->first.set((int)field("dotCount")));
        await(()->(int)field("dotCount")!=first.get(),1_100L,"pulse continues after focus loss");
        main(()->view.setProgress(WidgetStartupProgress.CONNECTING,false));
        main(()->check((boolean)field("animationScheduled")&&WidgetStartupProgress.CONNECTING.animatedRow()==1,"real completion moves pulse to controls row"));
        main(()->view.setProgress(WidgetStartupProgress.SHIZUKU_PERMISSION,false));
        main(()->check(!(boolean)field("animationScheduled")&&(int)field("dotCount")==0,"permission guidance immediately cancels pulse"));
        SystemClock.sleep(520L);main(()->check(!(boolean)field("animationScheduled")&&(int)field("dotCount")==0,"no stale tick survives an attention state"));
        main(()->{view.setProgress(WidgetStartupProgress.OPENING,false);view.setVisibility(View.INVISIBLE);});
        main(()->check(!(boolean)field("animationScheduled"),"hidden view cancels callbacks"));
        main(()->view.setVisibility(View.VISIBLE));await(()->(boolean)field("animationScheduled"),1_500L,"visible unfocused view restarts a single pulse");
        main(()->{
            windows.removeViewImmediate(view);
            check(!view.isAttachedToWindow()&&!(boolean)field("animationScheduled"),"detaching stops all pulse work");
        });
        SystemClock.sleep(520L);main(()->check(!(boolean)field("animationScheduled"),"detached view stays idle"));
        result.putString("result","PASS: "+checks+" ellipsis policy, fixed-gutter renders, real unfocused/focus-gain/focus-loss/hidden/detached UI lifecycle, attention cancellation and accessibility checks; owned emulator only");finish(-1,result);
    }catch(Throwable error){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(error));finish(0,result);}
    finally{try{main(()->{if(view!=null&&view.isAttachedToWindow())windows.removeViewImmediate(view);});}catch(Exception ignored){}}}
    private Bitmap render(WidgetStartupProgress progress,int dots,String name)throws Exception{
        Bitmap frame=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
        WidgetStartupWaitingArtwork.draw(getTargetContext(),new Canvas(frame),new Paint(Paint.ANTI_ALIAS_FLAG),progress,false,dots);
        if(name!=null)try(FileOutputStream file=new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null),name))){frame.compress(Bitmap.CompressFormat.PNG,100,file);}
        return frame;
    }
    private boolean sameOutsideDotGutter(Bitmap a,Bitmap b){for(int y=0;y<416;y++)for(int x=0;x<416;x++)
        if((x<250||x>350||y<208||y>310)&&a.getPixel(x,y)!=b.getPixel(x,y))return false;return true;}
    private Object field(String name)throws Exception{Field field=WidgetStartupWaitingView.class.getDeclaredField(name);field.setAccessible(true);return field.get(view);}
    private interface Work{void run()throws Exception;}
    private interface Condition{boolean read()throws Exception;}
    private void main(Work work)throws Exception{AtomicReference<Throwable> error=new AtomicReference<>();runOnMainSync(()->{try{work.run();}catch(Throwable failure){error.set(failure);}});if(error.get()!=null)throw new AssertionError(error.get());}
    private void await(Condition condition,long budget,String message)throws Exception{long end=SystemClock.uptimeMillis()+budget;
        while(SystemClock.uptimeMillis()<end){AtomicReference<Boolean> value=new AtomicReference<>(false);main(()->value.set(condition.read()));if(value.get()){check(true,message);return;}SystemClock.sleep(30L);}check(false,message);}
    private void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
}
