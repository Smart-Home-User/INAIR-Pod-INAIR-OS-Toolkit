package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Isolated fake state/contacts only. No real keys, network access, backend or system-volume writes. */
public final class WidgetPolishInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
        check("1".equals(qemu)&&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),"Isolated emulator required");
        Context fixture=new ContextWrapper(getTargetContext()){
            @Override public SharedPreferences getSharedPreferences(String name,int mode){return getBaseContext().getSharedPreferences("widget_polish_fixture",mode);}
        };
        main(()->artwork(fixture));
        repeatUi(fixture);
        main(()->fixture.getSharedPreferences("",0).edit().clear().commit());
        result.putString("result","PASS: real bold fallback/helper native-font isolation, full default QR at unchanged size/custom-label preservation, fixed utility rings/glyph-only feedback, app/raw hold-repeat acknowledgement/cancellation/cleanup and scaled artwork; fake audio only");finish(-1,result);
    }catch(Throwable error){result.putString("result","FAIL: "+error);finish(0,result);}}
    private void artwork(Context fixture)throws Exception{
        SharedPreferences prefs=fixture.getSharedPreferences("",0);prefs.edit().clear().commit();
        check(AppPreferences.getQrLabel(fixture).equals(QrDefaults.LABEL),"Fresh default label");
        prefs.edit().putString("qr_label",QrDefaults.OLD_LABEL).commit();
        check(AppPreferences.getQrLabel(fixture).equals(QrDefaults.LABEL),"Untouched legacy guide label interpreted without a settings write");
        prefs.edit().putString("qr_primary","https://example.org/custom").commit();
        check(AppPreferences.getQrLabel(fixture).equals(QrDefaults.OLD_LABEL),"Customized target preserved");
        prefs.edit().putString("qr_label","My card").commit();
        check(AppPreferences.getQrLabel(fixture).equals("My card"),"Customized label preserved");prefs.edit().clear().commit();
        Context helper=new ContextWrapper(fixture){
            @Override public android.content.pm.ApplicationInfo getApplicationInfo(){
                android.content.pm.ApplicationInfo info=new android.content.pm.ApplicationInfo(super.getApplicationInfo());
                info.uid=android.os.Process.myUid()==0?2000:0;return info;
            }
        };
        Method create=PodWidgetDeckActivity.class.getDeclaredMethod("createRenderView",Context.class,String[].class,String.class,PodWidgetDeckActivity.DeckState.class);create.setAccessible(true);
        Method fit=PodWidgetDeckActivity.PodDeckView.class.getDeclaredMethod("fitQrText",String.class,float.class,float.class,boolean.class);fit.setAccessible(true);
        // One Pod font: Android's own system font in a real bold and a regular weight.
        check(PodFonts.bold().isBold()&&!PodFonts.regular().isBold(),"Pod font has a real bold and a regular weight");
        for(Context context:new Context[]{fixture,helper}){
            Object view=create.invoke(null,context,null,"",PodWidgetDeckActivity.DeckState.empty());
            if(context==helper)check(field(view,"boldTypeface")==null&&field(view,"regularTypeface")==null&&field(view,"bitmapText")!=null,"Helper never initializes native typefaces");
            else check(((Typeface)field(view,"boldTypeface")).isBold(),"Normal view actually uses bold");
            check(fit.invoke(view,QrDefaults.LABEL,280f,13f,true).equals(QrDefaults.LABEL),"Full default QR label fits at the same size in both fonts");
            for(int page:new int[]{0,2,3,4}){
                Bitmap frame=PodWidgetDeckActivity.renderPageBitmap(context,null,"",PodWidgetDeckActivity.DeckState.empty().withVolume(new PodVolumeController.State(5,10,false)),page);
                try{
                    if(page==3)for(int tool:UtilityToolArc.ORDER){
                        int ring=frame.getPixel((int)UtilityToolArc.x(tool)+29,(int)UtilityToolArc.y(tool));
                        check(Color.red(ring)>40&&Color.green(ring)>48,"Subtle permanent ring visible on each utility");
                    }
                    save(frame,(context==helper?"helper-":"native-")+page+".png");
                    for(int side:new int[]{208,300,416,624,832}){Bitmap scaled=Bitmap.createScaledBitmap(frame,side,side,true);if(scaled!=frame)scaled.recycle();}
                }finally{frame.recycle();}
            }
        }
        PodWidgetDeckWindowView physical=new PodWidgetDeckWindowView(fixture,emptyHost());
        physical.layout(0,0,416,416);physical.setEnabledPages(new int[]{3,4});physical.showPage(3);physical.setToolModes(0,0);
        Bitmap base=PodWidgetDeckActivity.renderPageBitmap(fixture,null,"",PodWidgetDeckActivity.DeckState.empty(),3);
        try{
            for(int tool:UtilityToolArc.ORDER){
                float cx=UtilityToolArc.x(tool),cy=UtilityToolArc.y(tool);
                physical.handleRawPointer(0,cx,cy);Bitmap pressed=physical.borrowPhysicalFrame(base);int changes=0;
                check(pressed!=base,"Physical layer has borrowed icon feedback");
                for(int y=0;y<416;y++)for(int x=0;x<416;x++)if(pressed.getPixel(x,y)!=base.getPixel(x,y)){
                    changes++;check(Math.hypot(x+.5f-cx,y+.5f-cy)<=UtilityIconFeedback.RADIUS,"Only glyph region changes; ring/labels/background stay fixed");
                }
                check(changes>0,"Selected glyph visibly brightens");
                physical.handleRawPointer(3,cx,cy);check(physical.borrowPhysicalFrame(base)==base,"Cancel removes utility feedback");
            }
        }finally{physical.release();base.recycle();}
    }
    private void repeatUi(Context fixture)throws Exception{
        for(boolean raw:new boolean[]{false,true}){
            AtomicInteger requests=new AtomicInteger(),level=new AtomicInteger(5);
            AtomicReference<View> view=new AtomicReference<>();AtomicReference<PodVolumeRepeat> repeat=new AtomicReference<>();
            main(()->{
                View target;
                if(raw){
                    AtomicReference<PodWidgetDeckWindowView> ref=new AtomicReference<>();
                    target=new PodWidgetDeckWindowView(fixture,new EmptyHost(){
                        @Override public void onWidgetAction(int action){
                            if(action==PodVolumeArc.ACTION_UP||action==PodVolumeArc.ACTION_DOWN){
                                requests.incrementAndGet();level.addAndGet(action==PodVolumeArc.ACTION_UP?1:-1);
                                ref.get().setVolumeState(new PodVolumeController.State(level.get(),10,false));
                            }
                        }
                    });ref.set((PodWidgetDeckWindowView)target);
                    ref.get().setEnabledPages(new int[]{0,2,3});ref.get().showPage(2);ref.get().setVolumeState(new PodVolumeController.State(5,10,false));
                }else target=new PodWidgetDeckActivity.PodDeckView(fixture,new PodWidgetDeckActivity.PodDeckView.Host(){
                    public void onExit(){}public void onMediaAction(String token,int a){}public void onVolume(int d){}
                    public void onVolumeStep(int direction){requests.incrementAndGet();level.addAndGet(direction);}
                    public PodVolumeController.State volumeState(){return new PodVolumeController.State(level.get(),10,false);}
                    public String privilegeStatus(){return "";}public String controllerStatus(){return "Native monitor";}
                    public PodWifiStatus.Snapshot wifiStatus(){return new PodWifiStatus.Snapshot(PodWifiStatus.UNKNOWN,-1);}
                    public int volumePercent(){return level.get()*10;}
                });
                target.layout(0,0,416,416);if(!raw)((PodWidgetDeckActivity.PodDeckView)target).setPage(2);
                view.set(target);repeat.set((PodVolumeRepeat)field(target,"volumeRepeat"));
                pointer(target,raw,0,PodVolumeArc.STEP_RIGHT,PodVolumeArc.STEP_Y);
            });
            try{
                SystemClock.sleep(300);check(requests.get()==0,"No step before the hold threshold");
                await(()->requests.get()>=2,1200,"Held button repeats through actual app/raw timer paths");
                main(()->pointer(view.get(),raw,1,PodVolumeArc.STEP_RIGHT,PodVolumeArc.STEP_Y));int count=requests.get();
                SystemClock.sleep(300);check(requests.get()==count&&!repeat.get().scheduled(),"Release stops with no extra tap or callback");
                main(()->{level.set(5);if(raw)((PodWidgetDeckWindowView)view.get()).setVolumeState(new PodVolumeController.State(5,10,false));pointer(view.get(),raw,0,PodVolumeArc.STEP_RIGHT,PodVolumeArc.STEP_Y);pointer(view.get(),raw,5,PodVolumeArc.STEP_RIGHT,PodVolumeArc.STEP_Y);});
                SystemClock.sleep(500);check(requests.get()==count&&!repeat.get().scheduled(),"Second finger cancels scheduled repeat");
                main(()->{pointer(view.get(),raw,1,PodVolumeArc.STEP_RIGHT,PodVolumeArc.STEP_Y);pointer(view.get(),raw,0,PodVolumeArc.STEP_RIGHT,PodVolumeArc.STEP_Y);
                    if(raw)((PodWidgetDeckWindowView)view.get()).showPage(3);else ((PodWidgetDeckActivity.PodDeckView)view.get()).setPage(3);});
                SystemClock.sleep(500);check(requests.get()==count&&!repeat.get().scheduled(),"Changing pages cancels timer");
            }finally{main(()->{repeat.get().cancel();if(raw)((PodWidgetDeckWindowView)view.get()).release();});}
        }
    }
    private static class EmptyHost implements PodWidgetDeckWindowView.Host{
        public void onExit(){}public void onMediaAction(String token,int a){}public void onVolume(int d){}public void onWidgetAction(int a){}
        public void onHaptic(){}public void onPageChanged(){}public void onVisualChanged(){}
        public void onSketchSettingsChanged(int a,int b,int c,int d,int e,boolean f){}
    }
    private static EmptyHost emptyHost(){return new EmptyHost();}
    private static Object field(Object value,String name)throws Exception{java.lang.reflect.Field f=value.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(value);}
    private static void pointer(View view,boolean raw,int action,float x,float y){
        if(raw){((PodWidgetDeckWindowView)view).handleRawPointer(action,x,y);return;}
        long now=SystemClock.uptimeMillis();MotionEvent event=MotionEvent.obtain(now,now,action,x,y,0);
        try{view.onTouchEvent(event);}finally{event.recycle();}
    }
    private void save(Bitmap image,String name)throws Exception{
        File dir=new File(getTargetContext().getExternalFilesDir(null),"widget-polish-fixture");check(dir.isDirectory()||dir.mkdirs(),"Preview directory");
        try(FileOutputStream out=new FileOutputStream(new File(dir,name))){check(image.compress(Bitmap.CompressFormat.PNG,100,out),"Preview export");}
    }
    private void main(Throwing work)throws Exception{AtomicReference<Throwable> failure=new AtomicReference<>();runOnMainSync(()->{try{work.run();}catch(Throwable error){failure.set(error);}});if(failure.get()!=null)throw new AssertionError(failure.get());}
    private interface Throwing{void run()throws Exception;}
    private static void await(java.util.function.BooleanSupplier ready,long ms,String why){long until=SystemClock.uptimeMillis()+ms;while(!ready.getAsBoolean()&&SystemClock.uptimeMillis()<until)SystemClock.sleep(20);check(ready.getAsBoolean(),why);}
    private static void check(boolean value,String why){if(!value)throw new AssertionError(why);}
}
