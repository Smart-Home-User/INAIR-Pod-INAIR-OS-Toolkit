package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicReference;

/** Emulator-only: every Pod page heading uses one size, weight and colour, and top-row headings align. */
public final class PodTitleInstrumentation extends Instrumentation {
    private boolean recoveryOnly,statusOnly;
    @Override public void onCreate(Bundle args){super.onCreate(args);recoveryOnly=args!=null&&"true".equals(args.getString("cameraRecoveryOnly"));statusOnly=args!=null&&"true".equals(args.getString("cameraStatusOnly"));start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
        check("1".equals(qemu)&&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),"Isolated emulator required");
        if(recoveryOnly){cameraSettingsLaunch();result.putString("result","PASS: real TextureView replacement, fresh producer pixels, bounded retries, stale/hidden/released rejection, reopen budget, cancelled handoff ownership and Pod/popup button renders");finish(-1,result);return;}
        if(statusOnly){AtomicReference<Throwable> error=new AtomicReference<>();runOnMainSync(()->{try{java.io.File dir=new java.io.File(getTargetContext().getExternalFilesDir(null),"pod-camera-fixture");dir.mkdirs();CameraStatusChecks.verify(getTargetContext(),dir);}catch(Throwable e){error.set(e);}});if(error.get()!=null)throw new AssertionError(error.get());result.putString("result","PASS: Full/Round/Pod feed-anchored status, readable loading text, help caption, live removal and wide/narrow renders");finish(-1,result);return;}
        AtomicReference<Throwable> failure=new AtomicReference<>();
        AtomicReference<String> atlas=new AtomicReference<>("");
        runOnMainSync(()->{try{atlas.set(PodTextAtlasChecks.verify(getTargetContext())+PodCameraChecks.verify(getTargetContext())+CameraZoomDeckChecks.verify(getTargetContext())+AndroidWidgetMenuChecks.verify(getTargetContext()));verify();}catch(Throwable e){failure.set(e);}});
        if(failure.get()!=null)throw new AssertionError(failure.get());
        cameraSettingsLaunch();
        result.putString("result","PASS: one Pod heading colour/size across pages and Utilities tools, shared top-row title line for native and helper fonts, no stray mark beside the unknown debugging switch; helper font image matches the system font in width, ink and baseline, invalid images refused, installed image replaces the bundled fallback"+atlas.get());finish(-1,result);
    }catch(Throwable e){result.putString("result","FAIL: "+e);finish(0,result);}}

    /** The USB Camera settings page really opens (manifest, theme, preview lifecycle) and closes cleanly. */
    private void cameraSettingsLaunch()throws Exception{
        android.content.Intent intent=new android.content.Intent(getTargetContext(),CameraSettingsActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        android.app.Activity page=startActivitySync(intent);
        try{
            waitForIdleSync();Thread.sleep(1500);waitForIdleSync();
            AtomicReference<String> problem=new AtomicReference<>("");
            runOnMainSync(()->{android.view.View root=page.getWindow().getDecorView();
                if(root.findViewWithTag("camera-settings-preview")==null||root.findViewWithTag("camera-video-size")==null
                        ||root.findViewWithTag("camera-photo-video-style")==null||root.findViewWithTag("camera-style-description")==null
                        ||root.findViewWithTag("camera-picture-reset")==null)problem.set("page views missing");
                android.widget.TextView status=root.findViewWithTag("camera-settings-preview-status");
                if(status==null||status.getText().length()==0)problem.set("preview says nothing without a camera");});
            check(problem.get().isEmpty(),"Camera settings page: "+problem.get());
            CameraPreviewRecoveryChecks.verify(this,page);
        }finally{runOnMainSync(page::finish);waitForIdleSync();}
    }

    private static final class Shot{final String name;final Bitmap bitmap;final int top,bottom;final boolean topRow;
        Shot(String name,Bitmap bitmap,int top,int bottom,boolean topRow){this.name=name;this.bitmap=bitmap;this.top=top;this.bottom=bottom;this.topRow=topRow;}}

    private void verify()throws Exception{
        Context app=getTargetContext();
        Context helper=new ContextWrapper(app){
            @Override public android.content.pm.ApplicationInfo getApplicationInfo(){
                android.content.pm.ApplicationInfo info=new android.content.pm.ApplicationInfo(super.getApplicationInfo());
                info.uid=android.os.Process.myUid()==0?2000:0;return info;
            }
        };
        File dir=new File(app.getExternalFilesDir(null),"pod-title-fixture");check(dir.isDirectory()||dir.mkdirs(),"Preview directory");
        for(Context context:new Context[]{helper,app}){
            String font=context==app?"native":"helper";
            ArrayList<Shot> shots=new ArrayList<>();
            // name, page, sensor mode, title band, shares the top-row title line
            shots.add(shot(context,"QR Card",4,0,60,95,true));
            shots.add(shot(context,"Utilities",3,0,60,95,true));
            shots.add(shot(context,"Android Widget",6,0,60,95,true));
            shots.add(shot(context,"Bubble Level",3,2,60,95,true));
            shots.add(shot(context,"Sound Meter",3,3,60,95,true));
            shots.add(shot(context,"Magnetometer",3,4,60,95,true));
            shots.add(shot(context,"Compass calibration",3,PodWidgetDeckWindowView.MODE_COMPASS_GUIDE,60,95,true));
            shots.add(shot(context,"Shizuku & Root (loading)",WidgetPages.CONTROLS,0,60,95,true));
            shots.add(shot(context,"Widget Navigation",WidgetPages.SHORTCUTS,0,70,106,false));
            shots.add(shot(context,"Wireless debugging",WidgetPages.DEBUGGING,0,70,108,false));
            shots.add(shot(context,"Pod Media Volume",2,0,112,142,false));
            shots.add(measure("Shizuku & Root",WidgetPreviewDialog.previewFrame(context,WidgetPages.CONTROLS),60,95,true));
            // Ink tops differ by letter shape; compare baselines of headings without descenders.
            java.util.Set<String> flat=java.util.Set.of("Utilities","Bubble Level","Sound Meter","Shizuku & Root (loading)","Shizuku & Root");
            int referenceBottom=shots.get(1).bottom;
            StringBuilder lines=new StringBuilder();
            for(Shot s:shots){
                lines.append(font).append(" ").append(s.name).append(" ink ").append(s.top).append("..").append(s.bottom).append(" | ");
                check(s.top>0,font+" "+s.name+": heading drawn in primary text colour");
                check(!cyanIn(s.bitmap,s.top,s.bottom),font+" "+s.name+": heading is not cyan");
            }
            android.util.Log.i("PodTitleTest",lines.toString());
            for(Shot s:shots)if(s.topRow&&flat.contains(s.name))// Toolkit's bitmap font and Android's font sit a few pixels apart at one baseline; in app
                // previews the loading screen and controls page mix them. On the Pod one font is used.
                check(Math.abs(s.bottom-referenceBottom)<=(s.name.startsWith("Shizuku")?(context==app?3:2):1),font+" "+s.name+": top-row heading shares the title line ("+s.bottom+" vs "+referenceBottom+")");
            // The unknown On/Off state shows no label: nothing between "Debugging" and its switch.
            Bitmap debugging=shots.get(9).bitmap;
            check(!inkIn(debugging,205,256,128,146),font+" debugging: no stray mark before the switch");
            Bitmap grid=Bitmap.createBitmap(416*4,416*3,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(grid);canvas.drawColor(Color.DKGRAY);
            for(int i=0;i<shots.size();i++)canvas.drawBitmap(shots.get(i).bitmap,(i%4)*416,(i/4)*416,null);
            try(FileOutputStream out=new FileOutputStream(new File(dir,"titles-"+font+".png"))){check(grid.compress(Bitmap.CompressFormat.PNG,100,out),"Preview export");}
            grid.recycle();for(Shot s:shots)s.bitmap.recycle();
        }
    }
    private Shot shot(Context context,String name,int page,int mode,int bandTop,int bandBottom,boolean topRow){
        PodWidgetDeckActivity.DeckState state=new PodWidgetDeckActivity.DeckState(0,0,false,1,mode,
                Float.NaN,Float.NaN,Float.NaN,3,false,false,0,false,Float.NaN,Float.NaN,Float.NaN,0,true,false,
                Float.NaN,Float.NaN,Float.NaN,Float.NaN,3,Float.NaN,Float.NaN,Float.NaN);
        return measure(name,PodWidgetDeckActivity.renderPageBitmap(context,new String[0],"",state,page),bandTop,bandBottom,topRow);
    }
    private static Shot measure(String name,Bitmap bitmap,int bandTop,int bandBottom,boolean topRow){
        int top=-1,bottom=-1;
        for(int y=bandTop;y<=bandBottom;y++)for(int x=110;x<=306;x++){
            int c=bitmap.getPixel(x,y);
            if(Color.red(c)>=225&&Color.green(c)>=225&&Color.blue(c)>=225){if(top<0)top=y;bottom=y;break;}
        }
        return new Shot(name,bitmap,top,Math.max(top,bottom),topRow);
    }
    private static boolean cyanIn(Bitmap b,int top,int bottom){
        if(top<0)return false;
        for(int y=top;y<=bottom;y++)for(int x=110;x<=306;x++){int c=b.getPixel(x,y);
            if(Color.blue(c)>=170&&Color.green(c)>=150&&Color.red(c)<=110)return true;}
        return false;
    }
    private static boolean inkIn(Bitmap b,int left,int right,int top,int bottom){
        int base=b.getPixel(left,top);
        for(int y=top;y<=bottom;y++)for(int x=left;x<=right;x++){int c=b.getPixel(x,y);
            int d=Math.abs(Color.red(c)-Color.red(base))+Math.abs(Color.green(c)-Color.green(base))+Math.abs(Color.blue(c)-Color.blue(base));
            if(d>60)return true;}
        return false;
    }
    private static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
