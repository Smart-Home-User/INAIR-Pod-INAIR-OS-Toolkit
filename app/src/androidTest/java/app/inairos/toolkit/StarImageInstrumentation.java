package app.inairos.toolkit;

import android.app.Instrumentation;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import java.lang.reflect.Field;

/** Isolated drawable check: source reuse, proportional cover and resizing across real output sizes. */
public final class StarImageInstrumentation extends Instrumentation {
    private int checks;
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        // Each window draws one of two shared copies, chosen by its size (1920 x 1080 up to that size, else 4K).
        ToolkitStarfield first=new ToolkitStarfield(getTargetContext()),second=new ToolkitStarfield(getTargetContext());
        first.setBounds(0,0,3840,2160);second.setBounds(0,0,3840,2160);
        Bitmap texture=(Bitmap)field(first,"texture");check(texture!=null&&texture.getWidth()==3840&&texture.getHeight()==2160,"original 4K PNG decoded without density scaling");
        check(texture==field(second,"texture"),"pages share one decoded source");
        final int[] invalidations={0},schedules={0};first.setCallback(new Drawable.Callback(){
            public void invalidateDrawable(Drawable d){invalidations[0]++;}public void scheduleDrawable(Drawable d,Runnable r,long w){schedules[0]++;}public void unscheduleDrawable(Drawable d,Runnable r){}
        });
        for(int[] size:new int[][]{{540,1080},{1440,1080},{1920,1080},{3840,1080},{3840,2160},{800,600}}){
            int w=size[0],h=size[1];first.setBounds(0,0,w,h);RectF dest=new RectF((RectF)field(first,"destination"));
            check(dest.left<=.01f&&dest.top<=.01f&&dest.right>=w-.01f&&dest.bottom>=h-.01f,"background covers "+w+"x"+h);
            check(Math.abs(dest.width()/3840f-dest.height()/2160f)<.0001f,"uniform scaling without distortion "+w+"x"+h);
            check(Math.abs(dest.centerX()-w/2f)<.01f&&Math.abs(dest.centerY()-h/2f)<.01f,"crop centered "+w+"x"+h);
            Bitmap frame=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);int previous=invalidations[0];first.draw(new Canvas(frame));
            check(Color.alpha(frame.getPixel(w/2,h/2))==255,"opaque coverage "+w+"x"+h);
            check(invalidations[0]==previous&&schedules[0]==0,"drawing never schedules background work");frame.recycle();
        }
        first.setBounds(0,0,600,400);Bitmap a=Bitmap.createBitmap(600,400,Bitmap.Config.ARGB_8888),b=Bitmap.createBitmap(600,400,Bitmap.Config.ARGB_8888);first.draw(new Canvas(a));first.draw(new Canvas(b));check(a.sameAs(b),"static repeated draw");a.recycle();b.recycle();
        Bitmap empty=Bitmap.createBitmap(600,400,Bitmap.Config.ARGB_8888);first.setAlpha(0);first.draw(new Canvas(empty));check(Color.alpha(empty.getPixel(300,200))==0,"drawable alpha obeyed");empty.recycle();
        first.setAlpha(255);first.setBounds(0,0,0,0);check(!texture.isRecycled()&&second.getOpacity()==PixelFormat.OPAQUE,"reusable source survives resize/alpha changes");
        result.putString("result","PASS: "+checks+" image cache, proportional crop, resolution, alpha and static-render checks");finish(-1,result);
    }catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}}
    private static Object field(Object value,String name)throws Exception{Field f=value.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(value);}
    private void check(boolean value,String message){if(!value)throw new AssertionError(message);checks++;}
}
