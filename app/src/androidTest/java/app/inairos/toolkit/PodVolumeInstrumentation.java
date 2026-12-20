package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.view.MotionEvent;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/** Synthetic contacts and artwork, plus reversible volume checks on the emulator only. */
public final class PodVolumeInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();AtomicReference<Throwable> failure=new AtomicReference<>();
        try{
            String qemu=(String)Class.forName("android.os.SystemProperties")
                    .getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
            check("1".equals(qemu)&&(Build.FINGERPRINT.contains("generic")||Build.MODEL.contains("sdk")),
                    "Volume tests require an isolated emulator before any fixture or audio action");
            runOnMainSync(()->{try{viewTests();}catch(Throwable error){failure.set(error);}});
            if(failure.get()!=null)throw new AssertionError(failure.get());
            check(Build.FINGERPRINT.contains("generic")||Build.MODEL.contains("sdk"),"Audio tests require emulator");
            controllerTests();hapticTests();
            result.putString("result","PASS: balanced title spacing with native/bitmap fonts, scaled layouts, forgiving arc drag through redraws, centre/footer ownership, raw/app dispatch, actual OS steps, mute restoration, receiver cleanup and short rate-limited feedback");
            finish(-1,result);
        }catch(Throwable error){result.putString("result","FAIL: "+error);finish(0,result);}
    }
    private void viewTests()throws Exception{
        Context fixture=new ContextWrapper(getTargetContext()){
            @Override public SharedPreferences getSharedPreferences(String name,int mode){
                return getBaseContext().getSharedPreferences("volume_fixture",mode);
            }
        };
        fixture.getSharedPreferences("",0).edit().clear().commit();
        for(AppPreferences.WidgetPage p:AppPreferences.WidgetPage.values())AppPreferences.setWidgetPageEnabled(fixture,p,true);
        ArrayList<Integer> actions=new ArrayList<>();
        PodWidgetDeckWindowView physical=new PodWidgetDeckWindowView(fixture,new PodWidgetDeckWindowView.Host(){
            public void onExit(){}public void onMediaAction(String token,int a){}public void onVolume(int d){}
            public void onWidgetAction(int a){actions.add(a);}public void onHaptic(){}
            public void onPageChanged(){}public void onVisualChanged(){}
            public void onSketchSettingsChanged(int b,int e,int c,int bg,int m,boolean eraser){}
        });
        PodWidgetDeckActivity.PodDeckView regular=new PodWidgetDeckActivity.PodDeckView(fixture,
                new PodWidgetDeckActivity.PodDeckView.Host(){
                    public void onExit(){}public void onMediaAction(String token,int a){}public void onVolume(int d){}
                    public void onVolumePercent(int p){actions.add(PodVolumeArc.ACTION_SET_BASE+p);}
                    public void onVolumeMute(){actions.add(PodVolumeArc.ACTION_MUTE);}
                    public String privilegeStatus(){return "";}public String controllerStatus(){return "Native monitor";}
                    public PodWifiStatus.Snapshot wifiStatus(){return new PodWifiStatus.Snapshot(PodWifiStatus.DISCONNECTED,-1);}
                    public int volumePercent(){return 50;}
                    public PodVolumeController.State volumeState(){return new PodVolumeController.State(10,20,false);}
                });
        physical.layout(0,0,416,416);physical.setEnabledPages(new int[]{0,2,4});physical.setShakeClearEnabled(false);
        physical.setVolumeState(new PodVolumeController.State(10,20,false));regular.layout(0,0,416,416);
        try{
            physical.showPage(2);actions.clear();rawPoint(physical,0,50);rawPoint(physical,1,50);
            physical.handleRawGesture(PodVolumeArc.thumbX(50),PodVolumeArc.thumbY(50),PodVolumeArc.thumbX(50),PodVolumeArc.thumbY(50),80);
            check(actions.isEmpty(),"Arc tap never jumps volume");
            rawPoint(physical,0,50);rawPoint(physical,2,70);rawPoint(physical,1,70);
            int count=actions.size();physical.handleRawGesture(208,102,302,158,80);
            check(count==1&&actions.size()==count&&actions.get(0)==3070&&physical.getPage()==2,"One real-step raw command, no replay/navigation");
            actions.clear();rawPoint(physical,0,10);
            rawRadial(physical,2,25,100);
            physical.setVolumeState(new PodVolumeController.State(13,20,false));
            Bitmap refreshed=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
            physical.setPageImage(refreshed);rawRadial(physical,2,40,196);rawRadial(physical,1,55,110);
            physical.handleRawGesture(PodVolumeArc.thumbX(10),PodVolumeArc.thumbY(10),208,244,80);
            check(actions.equals(java.util.List.of(3025,3040,3055))&&physical.getPage()==2,
                    "Raw drag survives inward/outward drift and state/image refresh without mute or replay");
            actions.clear();
            physical.setVolumeState(new PodVolumeController.State(7,15,false));
            rawPoint(physical,0,15);rawPoint(physical,2,53);rawPoint(physical,2,54);
            Bitmap preview=physical.borrowPhysicalFrame(refreshed);
            int thumbPixel=preview.getPixel(Math.round(PodVolumeArc.thumbX(54)),Math.round(PodVolumeArc.thumbY(54)));
            check(thumbPixel==PodUi.CYAN && actions.equals(java.util.List.of(3053)),
                    "Physical frame follows the finger between audio steps with one level write");
            physical.setVolumeState(new PodVolumeController.State(8,15,false));rawPoint(physical,1,54);
            actions.clear();rawPoint(physical,0,98);rawPoint(physical,2,2);rawPoint(physical,1,2);
            check(actions.isEmpty(),"Crossing the empty bottom gap never wraps the volume");
            physical.setPageImage(null);physical.setVolumeState(new PodVolumeController.State(10,20,false));
            actions.clear();rawTap(physical,208,244);
            check(actions.size()==1&&actions.get(0)==3101,"Raw centre toggles once");
            actions.clear();rawPoint(physical,0,50);physical.handleRawPointer(2,208,244);physical.handleRawPointer(1,208,244);
            physical.handleRawGesture(208,102,208,244,80);
            check(actions.isEmpty()&&physical.getPage()==2,"Arc crossing centre never mutes");
            rawPoint(physical,0,50);physical.handleRawPointer(2,SketchNavigation.RIGHT_X,SketchNavigation.Y);
            physical.handleRawPointer(1,SketchNavigation.RIGHT_X,SketchNavigation.Y);
            physical.handleRawGesture(208,102,SketchNavigation.RIGHT_X,SketchNavigation.Y,80);
            check(actions.isEmpty()&&physical.getPage()==2,"Arc cannot become footer navigation");
            physical.handleRawPointer(0,SketchNavigation.RIGHT_X,SketchNavigation.Y);rawPoint(physical,2,50);rawPoint(physical,1,50);
            physical.handleRawGesture(SketchNavigation.RIGHT_X,SketchNavigation.Y,208,102,80);
            check(actions.isEmpty()&&physical.getPage()==2,"Footer cannot become volume drag");
            rawPoint(physical,0,50);rawPoint(physical,5,50);rawPoint(physical,2,70);rawPoint(physical,1,70);
            physical.handleRawGesture(208,102,302,158,80);check(actions.isEmpty(),"Second finger cancels raw drag");
            rawTap(physical,SketchNavigation.RIGHT_X,SketchNavigation.Y);check(physical.getPage()==4,"Footer still navigates");
            for(View view:new View[]{physical,regular}){
                if(view==physical)physical.showPage(2);else regular.setPage(2);
                actions.clear();point(view,0,50);point(view,2,70);point(view,1,70);
                check(actions.size()==1&&actions.get(0)==3070,"Window/app volume dispatch");
                actions.clear();event(view,0,208,244);event(view,1,208,244);
                check(actions.size()==1&&actions.get(0)==3101,"Window/app mute dispatch");
                actions.clear();point(view,0,50);point(view,5,50);point(view,2,70);point(view,1,70);
                check(actions.isEmpty(),"Window/app second finger cancellation");
                point(view,0,50);event(view,2,242,400);event(view,1,242,400);
                check(actions.isEmpty(),"Window/app footer isolation");
                actions.clear();point(view,0,10);radial(view,2,25,100);radial(view,2,40,196);radial(view,1,55,110);
                check(actions.equals(java.util.List.of(3025,3040,3055)),"Window/app captured drag tolerates radial drift");
            }
            PodVolumeController.State[] states={new PodVolumeController.State(0,20,true),new PodVolumeController.State(10,20,false),
                    new PodVolumeController.State(20,20,false),new PodVolumeController.State(10,20,true),new PodVolumeController.State(0,0,false)};
            Bitmap grid=Bitmap.createBitmap(416*3,416*2,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(grid);
            try{
                for(int index=0;index<states.length;index++){
                    Bitmap frame=PodWidgetDeckActivity.renderPageBitmap(fixture,new String[0],"",
                            PodWidgetDeckActivity.DeckState.empty().withVolume(states[index]),2);
                    if(index==1)checkTitleSpacing(frame);
                    canvas.drawBitmap(frame,(index%3)*416f,(index/3)*416f,null);frame.recycle();
                }
                try(FileOutputStream output=new FileOutputStream(new File(getTargetContext().getExternalCacheDir(),"volume349.png"))){
                    check(grid.compress(Bitmap.CompressFormat.PNG,100,output),"Artwork export");
                }
            }finally{grid.recycle();}
            // Same title renderer supplies the cached sheet for the privileged helper.
            // Exercise its bitmap-font path without creating a shell or input window.
            Field bitmapFont=regular.getClass().getDeclaredField("bitmapText");bitmapFont.setAccessible(true);
            bitmapFont.set(regular,SafeBitmapText.get(fixture));regular.setPage(2);
            Bitmap bitmapFrame=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
            try{
                regular.draw(new Canvas(bitmapFrame));checkTitleSpacing(bitmapFrame);
                try(FileOutputStream output=new FileOutputStream(new File(getTargetContext().getExternalCacheDir(),"volume-title-bitmap349.png"))){
                    check(bitmapFrame.compress(Bitmap.CompressFormat.PNG,100,output),"Bitmap title artwork export");
                }
            }finally{bitmapFrame.recycle();}
            for(int[] size:new int[][]{{320,480},{840,480},{1280,480},{960,1080},
                    {1920,1080},{1920,2160},{3840,1080},{3840,2160}}){
                regular.layout(0,0,size[0],size[1]);
                Bitmap scaled=Bitmap.createBitmap(size[0],size[1],Bitmap.Config.ARGB_8888);
                try{regular.draw(new Canvas(scaled));}finally{scaled.recycle();}
            }
        }finally{physical.release();fixture.getSharedPreferences("",0).edit().clear().commit();}
    }
    private static void checkTitleSpacing(Bitmap frame){
        android.graphics.Rect title=whiteInk(frame,80,95,336,158);
        android.graphics.Rect value=whiteInk(frame,80,164,336,219);
        check(!title.isEmpty()&&!value.isEmpty(),"Title and percentage are visible");
        float insideArc=PodVolumeArc.Y-PodVolumeArc.RADIUS+3.5f;
        float above=title.top-insideArc,below=value.top-title.bottom;
        check(title.top>=119&&above>=30f&&below>=30f,"Lower title retains breathing room from arc/readout");
        check(Math.abs(above-below)<=8f,"Title's visible-ink gaps are balanced: "+above+" / "+below);
    }
    private static android.graphics.Rect whiteInk(Bitmap frame,int left,int top,int right,int bottom){
        android.graphics.Rect bounds=new android.graphics.Rect();
        for(int y=top;y<bottom;y++)for(int x=left;x<right;x++){
            int color=frame.getPixel(x,y);
            if(android.graphics.Color.red(color)>=225&&android.graphics.Color.green(color)>=225
                    &&android.graphics.Color.blue(color)>=225)bounds.union(x,y,x+1,y+1);
        }
        return bounds;
    }
    private void controllerTests()throws Exception{
        Context context=getTargetContext();AudioManager audio=context.getSystemService(AudioManager.class);
        int oldLevel=audio.getStreamVolume(AudioManager.STREAM_MUSIC);boolean oldMute=audio.isStreamMute(AudioManager.STREAM_MUSIC);
        int maximum=audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC),target=Math.max(1,maximum/3);
        AtomicInteger ticks=new AtomicInteger();AtomicReference<PodVolumeController> ref=new AtomicReference<>();
        runOnMainSync(()->{ref.set(new PodVolumeController(context,()->{},ticks::incrementAndGet));ref.get().setVisible(true);});
        PodVolumeController controller=ref.get();
        try{
            controller.setPercent(PodVolumeArc.percent(target,maximum));
            await(()->controller.snapshot().level()==target&&!controller.snapshot().muted(),"Actual Android volume step");
            int before=ticks.get();controller.setPercent(PodVolumeArc.percent(target,maximum));SystemClock.sleep(150);
            check(ticks.get()==before,"Duplicate step has no repeat haptic");
            controller.toggleMute();await(()->controller.snapshot().muted(),"Native mute");
            controller.toggleMute();await(()->!controller.snapshot().muted()&&controller.snapshot().level()==target,"Mute restores previous step");
            controller.step(1);await(()->controller.snapshot().level()==target+1,"Plus is one actual OS step");
            controller.step(-1);await(()->controller.snapshot().level()==target,"Minus is one actual OS step");
            controller.step(1);controller.step(1);controller.step(-1);
            await(()->controller.snapshot().level()==target+1,"Discrete queued taps retain order");
            controller.step(-1);await(()->controller.snapshot().level()==target,"Queued tap restored baseline");
            controller.setPercent(0);await(()->controller.snapshot().level()==0&&controller.snapshot().muted(),"Zero volume readback");
            controller.toggleMute();await(()->!controller.snapshot().muted()&&controller.snapshot().level()==target,"Zero volume unmute restores last audible");
            Field listening=PodVolumeController.class.getDeclaredField("listening");listening.setAccessible(true);
            runOnMainSync(()->controller.setVisible(false));check(!listening.getBoolean(controller),"Hidden widget unregisters receiver");
            runOnMainSync(()->controller.setVisible(true));check(listening.getBoolean(controller),"Visible widget listens");
            int external=target+1;audio.setStreamVolume(AudioManager.STREAM_MUSIC,external,0);
            await(()->controller.snapshot().level()==external,"Hardware/system changes refresh visible widget");
            runOnMainSync(controller::close);check(!listening.getBoolean(controller),"Close unregisters receiver");
            controller.setPercent(100);SystemClock.sleep(100);
            check(audio.getStreamVolume(AudioManager.STREAM_MUSIC)==external,"Closed controller rejects writes");
        }finally{
            runOnMainSync(controller::close);
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,AudioManager.ADJUST_UNMUTE,0);
            audio.setStreamVolume(AudioManager.STREAM_MUSIC,oldLevel,0);
            if(oldMute)audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,AudioManager.ADJUST_MUTE,0);
        }
    }
    private static void await(BooleanSupplier condition,String label){long until=SystemClock.uptimeMillis()+3000;
        while(!condition.getAsBoolean()&&SystemClock.uptimeMillis()<until)SystemClock.sleep(20);check(condition.getAsBoolean(),label);}
    private void hapticTests()throws Exception{
        Method effect=HapticEngine.class.getDeclaredMethod("effect",int.class,float.class);effect.setAccessible(true);
        VibrationEffect volume=(VibrationEffect)effect.invoke(null,HapticEngine.VOLUME_STEP,1f);
        VibrationEffect oldTick=(VibrationEffect)effect.invoke(null,HapticEngine.TICK,1f);
        Method duration=VibrationEffect.class.getMethod("getDuration");
        check((long)duration.invoke(volume)==16L&&(long)duration.invoke(oldTick)==8L,"Volume has its own short pulse; other ticks unchanged");
        check(pulseAmplitude(volume)==120,"Volume pulse is more perceptible");
        VibrationEffect low=(VibrationEffect)effect.invoke(null,HapticEngine.VOLUME_STEP,.58f);
        check(pulseAmplitude(low)==70,"Volume respects haptic strength");
        VibrationEffect limit=(VibrationEffect)effect.invoke(null,HapticEngine.VOLUME_LIMIT,1f);
        check((long)duration.invoke(limit)==22L&&pulseAmplitude(limit)==150,"Limit feedback is one slightly firmer short pulse, not a repeating vibration");
        AtomicInteger pulses=new AtomicInteger();AtomicReference<Throwable> failure=new AtomicReference<>();
        runOnMainSync(()->{
            PodVolumeController c=new PodVolumeController(getTargetContext(),()->{},pulses::incrementAndGet);
            try{
                Method publish=PodVolumeController.class.getDeclaredMethod("publish",PodVolumeController.State.class,boolean.class);
                publish.setAccessible(true);
                Field last=c.getClass().getDeclaredField("lastFeedbackAt");last.setAccessible(true);
                last.setLong(c,SystemClock.uptimeMillis()-60);
                publish.invoke(c,new PodVolumeController.State(1,20,false),true);
                // No elapsed time: a fast burst never becomes a solid vibration.
                last.setLong(c,SystemClock.uptimeMillis());
                for(int i=2;i<10;i++)publish.invoke(c,new PodVolumeController.State(i,20,false),true);
                check(pulses.get()==1,"Feedback is bounded during fast drag");
                publish.invoke(c,new PodVolumeController.State(10,20,false),false);
                check(pulses.get()==1,"External volume updates do not vibrate");
            }catch(Throwable error){failure.set(error);}finally{c.close();}
        });
        if(failure.get()!=null)throw new AssertionError(failure.get());
        AtomicInteger steps=new AtomicInteger(),limits=new AtomicInteger();failure.set(null);
        runOnMainSync(()->{
            PodVolumeController c=new PodVolumeController(getTargetContext(),()->{},steps::incrementAndGet,limits::incrementAndGet);
            try{
                Method publish=PodVolumeController.class.getDeclaredMethod("publish",PodVolumeController.State.class,boolean.class,boolean.class);publish.setAccessible(true);
                Field last=c.getClass().getDeclaredField("lastFeedbackAt");last.setAccessible(true);
                last.setLong(c,SystemClock.uptimeMillis()-60);publish.invoke(c,new PodVolumeController.State(9,10,false),true,false);
                last.setLong(c,SystemClock.uptimeMillis()-60);publish.invoke(c,new PodVolumeController.State(10,10,false),true,true);
                last.setLong(c,SystemClock.uptimeMillis()-60);publish.invoke(c,new PodVolumeController.State(10,10,false),false,false);
                check(steps.get()==1&&limits.get()==1,"Accepted boundary uses one distinct tick; duplicate/rejected steps do not pulse");
            }catch(Throwable error){failure.set(error);}finally{c.close();}
        });
        if(failure.get()!=null)throw new AssertionError(failure.get());
    }
    private static int pulseAmplitude(VibrationEffect effect)throws Exception{
        try{return (int)effect.getClass().getMethod("getAmplitude").invoke(effect);}
        catch(NoSuchMethodException composed){
            java.util.List<?> segments=(java.util.List<?>)effect.getClass().getMethod("getSegments").invoke(effect);
            check(segments.size()==1,"Feedback is one short pulse");Object step=segments.get(0);
            return Math.round((float)step.getClass().getMethod("getAmplitude").invoke(step)*255f);
        }
    }
    private static void event(View v,int a,float x,float y){long now=SystemClock.uptimeMillis();MotionEvent e=MotionEvent.obtain(now,now,a,x,y,0);
        try{v.onTouchEvent(e);}finally{e.recycle();}}
    private static void point(View v,int a,int p){event(v,a,PodVolumeArc.thumbX(p),PodVolumeArc.thumbY(p));}
    private static void rawPoint(PodWidgetDeckWindowView v,int a,int p){v.handleRawPointer(a,PodVolumeArc.thumbX(p),PodVolumeArc.thumbY(p));}
    private static void radial(View v,int a,int p,float radius){double angle=Math.toRadians(PodVolumeArc.angle(p));
        event(v,a,PodVolumeArc.X+(float)Math.cos(angle)*radius,PodVolumeArc.Y+(float)Math.sin(angle)*radius);}
    private static void rawRadial(PodWidgetDeckWindowView v,int a,int p,float radius){double angle=Math.toRadians(PodVolumeArc.angle(p));
        v.handleRawPointer(a,PodVolumeArc.X+(float)Math.cos(angle)*radius,PodVolumeArc.Y+(float)Math.sin(angle)*radius);}
    private static void rawTap(PodWidgetDeckWindowView v,float x,float y){v.handleRawPointer(0,x,y);v.handleRawPointer(1,x,y);v.handleRawGesture(x,y,x,y,80);}
    private static void check(boolean condition,String label){if(!condition)throw new AssertionError(label);}
}
