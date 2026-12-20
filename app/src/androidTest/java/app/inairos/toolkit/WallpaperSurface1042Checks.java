package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.*;
import android.os.Handler;
import android.os.Looper;
import android.view.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** PixelCopy reads the actual activity surface before the system compositor adds its backdrop. */
final class WallpaperSurface1042Checks {
    private final Instrumentation test;
    WallpaperSurface1042Checks(Instrumentation test){this.test=test;}
    private static void require(boolean value,String description){if(!value)throw new AssertionError(description);}

    void run()throws Exception{
        require(android.os.Build.MODEL.startsWith("sdk_gphone"),"emulator fixture only");
        Intent intent=new Intent(test.getTargetContext(),MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        android.app.Application app=(android.app.Application)test.getTargetContext().getApplicationContext();
        android.app.Application.ActivityLifecycleCallbacks early=new android.app.Application.ActivityLifecycleCallbacks(){
            public void onActivityPreCreated(Activity a,android.os.Bundle state){if(a instanceof MainActivity)ToolkitWallpaperMode.prepareSurface(a.getWindow());}
            public void onActivityCreated(Activity a,android.os.Bundle state){}
            public void onActivityStarted(Activity a){}
            public void onActivityResumed(Activity a){}
            public void onActivityPaused(Activity a){}
            public void onActivityStopped(Activity a){}
            public void onActivityDestroyed(Activity a){}
            public void onActivitySaveInstanceState(Activity a,android.os.Bundle state){}
        };
        app.registerActivityLifecycleCallbacks(early);
        Activity activity;
        try{activity=test.startActivitySync(intent);}finally{app.unregisterActivityLifecycleCallbacks(early);}
        Window window=activity.getWindow();
        ToolkitWallpaperMode.WindowBacking[] backing={null};
        ToolkitStarfield[] field={null};
        int original=window.getAttributes().format;
        try{
            test.runOnMainSync(()->{
                View content=new View(activity);
                field[0]=new ToolkitStarfield(activity);content.setBackground(field[0]);activity.setContentView(content);
                backing[0]=new ToolkitWallpaperMode.WindowBacking(window);field[0].setSingleWindow(true);
            });
            require(original==PixelFormat.TRANSLUCENT,"alpha-capable hardware renderer before attachment");
            verify(window,true);
            test.runOnMainSync(()->{field[0].setSingleWindow(false);backing[0].restore(window);});
            require(window.getAttributes().format==original,"restore original surface format");
            verify(window,false);
        }finally{test.runOnMainSync(activity::finish);}
    }
    private void verify(Window window,boolean transparent)throws Exception{
        View decor=window.getDecorView();
        test.waitForIdleSync();
        CountDownLatch frame=new CountDownLatch(1), copied=new CountDownLatch(1);
        test.runOnMainSync(()->{decor.getViewTreeObserver().registerFrameCommitCallback(frame::countDown);decor.invalidate();});
        require(frame.await(5,TimeUnit.SECONDS),"hardware frame committed");
        Bitmap pixels=Bitmap.createBitmap(decor.getWidth(),decor.getHeight(),Bitmap.Config.ARGB_8888);
        int[] code={-1};
        try{
            PixelCopy.request(window,pixels,result->{code[0]=result;copied.countDown();},new Handler(Looper.getMainLooper()));
            require(copied.await(4,TimeUnit.SECONDS)&&code[0]==PixelCopy.SUCCESS,"pixel copy");
            int w=pixels.getWidth(),h=pixels.getHeight();
            for(int x:new int[]{1,w-2}){
                int alpha=Color.alpha(pixels.getPixel(x,h/2));
                require(alpha==(transparent?0:255),"surface side ARGB "+Integer.toHexString(pixels.getPixel(x,h/2))+" expected clear="+transparent);
            }
            for(int x:new int[]{w/25,w-1-w/25})
                require(Color.alpha(pixels.getPixel(x,h/2))==255,"Artwork reaches both card margins");
            require(Color.alpha(pixels.getPixel(w/2,h/2))==255,"center opacity");
        }finally{pixels.recycle();}
    }
}
