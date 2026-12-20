package app.inairos.toolkit;

import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/** Isolated synthetic bitmap/export checks; no screen capture or privileged input. */
public final class ScreenshotFlashInstrumentation extends Instrumentation {
    private int checks;
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        try {
            Class<?> properties=Class.forName("android.os.SystemProperties");
            check("1".equals(properties.getMethod("get",String.class).invoke(null,"ro.kernel.qemu"))
                    && (Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),"Isolated emulator required");
            renderAndExport();
            result.putString("result","PASS: "+checks+" flash alpha/circle/fade, isolated widget PNG/export and notice checks");
            finish(-1,result);
        } catch(Throwable error){result.putString("result","FAIL: "+error);finish(0,result);}
    }
    private void renderAndExport() throws Exception {
        Bitmap widget=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
        widget.eraseColor(Color.rgb(8,20,30));
        Paint paint=new Paint();paint.setColor(Color.BLACK);
        new Canvas(widget).drawRect(190,190,226,226,paint); // Black QR-like module must stay black.
        Bitmap capture=WidgetScreenshotFrame.copy(null,widget,0);
        Bitmap previews=Bitmap.createBitmap(416*3,416,Bitmap.Config.ARGB_8888);
        Uri own=null;
        try {
            ByteArrayOutputStream before=new ByteArrayOutputStream();
            check(capture.compress(Bitmap.CompressFormat.PNG,100,before),"Captured widget encodes before feedback");
            WidgetScreenshotFlash flash=new WidgetScreenshotFlash();flash.prepare();
            android.os.SystemClock.sleep(350L); // Longer than the entire fade: slow first draw must not exhaust it.
            check(flash.alpha(android.os.SystemClock.uptimeMillis())==153,"Preparation preserves the 60% initial flash");
            check(flash.firstFrameSubmitted(1000),"Arm only after first submitted frame");
            int index=0;
            for(int elapsed:new int[]{0,150,300}){
                int alpha=flash.alpha(1000+elapsed);
                Bitmap layer=WidgetScreenshotNotice.renderFlash(alpha);
                Bitmap visible=widget.copy(Bitmap.Config.ARGB_8888,true);
                try {
                    int[] pixels=new int[416*416];layer.getPixels(pixels,0,416,0,0,416,416);
                    for(int y=0;y<416;y++)for(int x=0;x<416;x++){
                        int pixel=pixels[y*416+x];
                        check(Color.alpha(pixel)<=alpha,"No pixel exceeds the soft flash opacity");
                        if((x-208L)*(x-208L)+(y-208L)*(y-208L)>210L*210L)
                            check(Color.alpha(pixel)==0,"Flash stays inside circular screen");
                    }
                    check(Color.alpha(layer.getPixel(208,208))==alpha,"Actual center follows fade");
                    check(layer.getPixel(0,0)==Color.TRANSPARENT,"Transparent corners");
                    new Canvas(visible).drawBitmap(layer,0,0,null);
                    check(alpha==0?visible.getPixel(208,208)==Color.BLACK:
                            visible.getPixel(208,208)!=Color.BLACK,"Flash overlays display only and returns to widget");
                    new Canvas(previews).drawBitmap(visible,index++*416,0,null);
                    Bitmap during=WidgetScreenshotFrame.copy(null,widget,0);
                    try {
                        ByteArrayOutputStream after=new ByteArrayOutputStream();during.compress(Bitmap.CompressFormat.PNG,100,after);
                        check(java.util.Arrays.equals(before.toByteArray(),after.toByteArray()),"Capture bytes unchanged while separate flash is displayed");
                    } finally {during.recycle();}
                } finally {visible.recycle();layer.recycle();}
            }
            check(capture.getPixel(208,208)==Color.BLACK&&capture.getPixel(0,0)==Color.TRANSPARENT,
                    "QR black and outside-circle transparency preserved");
            own=WidgetScreenshotStore.savePng(getTargetContext(),before.toByteArray());
            try(InputStream stream=getTargetContext().getContentResolver().openInputStream(own)){
                Bitmap saved=BitmapFactory.decodeStream(stream);
                try {check(saved.sameAs(capture),"MediaStore saves the widget PNG, not feedback layers");}
                finally {if(saved!=null)saved.recycle();}
            }
            for(boolean success:new boolean[]{false,true}){
                Bitmap notice=WidgetScreenshotNotice.render(getTargetContext(),success);
                try {check(notice.getPixel(208,290)!=Color.TRANSPARENT,"Error and reduced-motion notices remain available");}
                finally {notice.recycle();}
            }
            File file=new File(getTargetContext().getCacheDir(),"screenshot462-flash.png");
            try(FileOutputStream stream=new FileOutputStream(file)){check(previews.compress(Bitmap.CompressFormat.PNG,100,stream),"Synthetic fade preview saved");}
        } finally {
            if(own!=null)getTargetContext().getContentResolver().delete(own,null,null);
            previews.recycle();capture.recycle();widget.recycle();
        }
    }
    private void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
}
