package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;

/** Private-design evidence from the isolated emulator only; no actions or real secrets. */
public final class DesignOverviewInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle out=new Bundle();int code=0;Activity main=null,hub=null;
        Bitmap atlas=Bitmap.createBitmap(2048,1600,Bitmap.Config.ARGB_8888);
        try{
            if(!Build.MODEL.contains("sdk")||rikka.shizuku.Shizuku.pingBinder()||ControlOverlayService.isRunning())
                throw new AssertionError("Isolated emulator without backend required");
            Canvas canvas=new Canvas(atlas);canvas.drawColor(PodUi.BG);
            main=startActivitySync(new Intent(getTargetContext(),MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            capture(canvas,0,"Current main screen — 1920×1080 emulator");
            hub=startActivitySync(new Intent(getTargetContext(),SettingsHubActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            capture(canvas,1,"Settings — initial viewport");
            Class<?> page=Class.forName("app.inairos.toolkit.SettingsHubActivity$Page");
            Method select=SettingsHubActivity.class.getDeclaredMethod("selectPage",page);select.setAccessible(true);
            Activity target=hub;
            for(int i=1;i<=2;i++){
                Object value=page.getEnumConstants()[i];runOnMainSync(()->{try{select.invoke(target,value);}catch(Exception e){throw new RuntimeException(e);}});
                capture(canvas,i+1,i==1?"Permissions — initial viewport":"Resources — initial viewport");
            }
            runOnMainSync(()->{
                Paint label=new Paint(Paint.ANTI_ALIAS_FLAG);label.setColor(PodUi.TEXT);label.setTextSize(26);
                canvas.drawText("Current adaptive app icon — same shipped vector at 256 / 64 / 40 pixels",24,1260,label);
                Drawable icon=getTargetContext().getApplicationInfo().loadIcon(getTargetContext().getPackageManager());
                int x=28;for(int size:new int[]{256,64,40}){icon.setBounds(x,1290,x+size,1290+size);icon.draw(canvas);x+=size+55;}
            });
            try(FileOutputStream stream=new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null),"design-overview411.png"))){atlas.compress(Bitmap.CompressFormat.PNG,100,stream);}
            subpages();
            out.putString("result","PASS: synthetic emulator main/Settings/Permissions/Resources and shipped icon overview");code=-1;
        }catch(Throwable failure){out.putString("result","FAIL: "+failure.getClass().getSimpleName());}
        finally{Activity a=hub,b=main;runOnMainSync(()->{if(a!=null)a.finish();if(b!=null)b.finish();});atlas.recycle();}
        finish(code,out);
    }
    private void subpages()throws Exception{
        Class<?>[] pages={WidgetDeckSettingsActivity.class,ButtonRemappingActivity.class,
                AndroidWidgetSettingsActivity.class,GuideActivity.class,BackupRestoreActivity.class,QrCardSettingsActivity.class};
        String[] titles={"Widget Deck customization","Button & touch remapping","Android widget picker — synthetic apps",
                "Gesture guide","Backup and restore","QR card setup"};
        Bitmap atlas=Bitmap.createBitmap(2048,3100,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(atlas);canvas.drawColor(PodUi.BG);
        try{
            for(int i=0;i<pages.length;i++){
                if(i==2){runOnMainSync(()->drawPicker(canvas));continue;}
                Activity page=startActivitySync(new Intent(getTargetContext(),pages[i]).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                if(page.isFinishing())throw new AssertionError("Requested preview page not available");
                try{capture(canvas,i,titles[i]+" — initial viewport");}finally{runOnMainSync(page::finish);waitForIdleSync();}
            }
            runOnMainSync(()->drawNativePopups(canvas));
            try(FileOutputStream stream=new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null),"design-subpages411.png"))){atlas.compress(Bitmap.CompressFormat.PNG,100,stream);}
        }finally{atlas.recycle();}
    }
    private void drawPicker(Canvas atlas){
        java.util.ArrayList<AndroidWidgetPicker.Item> items=new java.util.ArrayList<>();
        for(int app=1;app<=8;app++)for(int widget=1;widget<=3;widget++)items.add(new AndroidWidgetPicker.Item(
                "Example App "+app,"synthetic."+app,"Widget "+widget,"2 × 1 cells","Tap to add","","",true,
                new android.graphics.drawable.ColorDrawable(PodUi.VIOLET),null,
                ()->new android.graphics.drawable.ColorDrawable(PodUi.SURFACE_RAISED),()->{}));
        AndroidWidgetPicker picker=new AndroidWidgetPicker(getTargetContext(),items,null);
        try{
            picker.resize(1920,1080);picker.rows.groups.get(0).heading.performClick();
            android.view.View v=picker.panel;int w=picker.getWindow().getAttributes().width,h=picker.getWindow().getAttributes().height;
            v.measure(android.view.View.MeasureSpec.makeMeasureSpec(w,1073741824),android.view.View.MeasureSpec.makeMeasureSpec(h,1073741824));v.layout(0,0,w,h);
            Bitmap image=Bitmap.createBitmap(1920,1080,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(image);c.drawColor(PodUi.BG);c.translate((1920-w)/2f,(1080-h)/2f);v.draw(c);
            tile(atlas,image,2,"Android widget picker — synthetic apps");image.recycle();
        }finally{picker.dismiss();}
    }
    private void drawNativePopups(Canvas canvas){
        DisplayModePanel p=new DisplayModePanel(getTargetContext(),null);
        try{
            java.lang.reflect.Field actual=DisplayModePanel.class.getDeclaredField("actual"),draft=DisplayModePanel.class.getDeclaredField("draft"),page=DisplayModePanel.class.getDeclaredField("page");
            actual.setAccessible(true);draft.setAccessible(true);page.setAccessible(true);
            DisplayModePanel.ModeState state=new DisplayModePanel.ModeState(3,false,true,"1920x1080",true);actual.set(p,state);draft.set(p,state.copy());
            Method draw=DisplayModePanel.class.getDeclaredMethod("drawPanel",int.class,int.class);draw.setAccessible(true);
            for(int i=0;i<3;i++){
                page.setInt(p,i);Bitmap image=(Bitmap)draw.invoke(p,1920,1080);
                tile(canvas,image,i+6,new String[]{"Window popup","Display popup","Hidden popup"}[i]+" — synthetic unavailable display");image.recycle();
            }
        }catch(ReflectiveOperationException e){throw new AssertionError(e);}finally{p.destroy();}
    }
    private void tile(Canvas canvas,Bitmap image,int index,String title){
        int x=index%2*1024,y=index/2*610;Paint label=new Paint(Paint.ANTI_ALIAS_FLAG);label.setColor(PodUi.TEXT);label.setTextSize(22);
        canvas.drawText(title,x+16,y+28,label);
        float scale=Math.min(1024f/image.getWidth(),576f/image.getHeight());int w=Math.round(image.getWidth()*scale),h=Math.round(image.getHeight()*scale);
        canvas.drawBitmap(image,null,new Rect(x+(1024-w)/2,y+42,x+(1024+w)/2,y+42+h),null);
    }
    private void capture(Canvas canvas,int index,String title)throws Exception{
        waitForIdleSync();SystemClock.sleep(200);Bitmap screen=getUiAutomation().takeScreenshot();
        if(screen==null)throw new AssertionError("Emulator screenshot unavailable");
        int x=index%2*1024,y=index/2*610;Paint label=new Paint(Paint.ANTI_ALIAS_FLAG);label.setColor(PodUi.TEXT);label.setTextSize(22);
        canvas.drawText(title,x+16,y+28,label);canvas.drawBitmap(screen,null,new Rect(x,y+42,x+1024,y+618),null);screen.recycle();
    }
}
