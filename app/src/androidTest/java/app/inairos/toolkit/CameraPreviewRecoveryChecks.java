package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.SurfaceTexture;
import android.view.Surface;
import android.view.View;
import android.widget.FrameLayout;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;

/** Real emulator TextureView replacement/producer tests, with synthetic timeout callbacks and pixels. */
final class CameraPreviewRecoveryChecks {
    interface Work { void run() throws Exception; }
    static void verify(Instrumentation test, Activity page) throws Exception {
        CameraSetupPreview[] setup = {null};
        main(test, () -> setup[0] = page.getWindow().getDecorView().findViewWithTag("camera-settings-preview"));
        CameraLivePreview live = setup[0].live;
        waitAvailable(test,live);
        requests();
        Surface first = open(live);
        Canvas baseline=first.lockCanvas(null);baseline.drawColor(Color.RED);first.unlockCanvasAndPost(baseline);
        main(test,()->{live.state().mode=PodCameraWidget.LIVE;setup[0].refresh();});
        Thread.sleep(150);main(test,()->snapshot(page,live,"before"));
        SurfaceTexture[] before = {null}; boolean[] result = {false};
        main(test, () -> {
            before[0]=live.video.getSurfaceTexture();
            for(int mode:new int[]{PodCameraWidget.NO_CAMERA,PodCameraWidget.CONSENT,PodCameraWidget.DECLINED,PodCameraWidget.NO_ACCESS}) {
                live.state().mode=mode;check(!live.recoverFirstFrame(first),"Non-stream/permission state never auto-recovers: "+mode);
            }
        });
        first.release(); // The real controller stops/releases before notifying its helper.
        quiesceAbsentUsb(test,live);
        main(test, () -> {live.state().mode=PodCameraWidget.ERROR;result[0]=live.recoverFirstFrame(first);
            live.state().mode=PodCameraWidget.STARTING;}); // Concurrent start has not finished yet.
        check(result[0],"First stalled preview rebuilds its texture");
        main(test, () -> check(before[0]!=live.video.getSurfaceTexture()&&before[0].isReleased(),"Old texture released; fresh consumer installed"));
        waitAvailable(test,live);test.waitForIdleSync();
        main(test,()->{
            check((Boolean)field(live,"pendingRecovery"),"Concurrent STARTING does not discard pending recovery");
            live.state().mode=PodCameraWidget.ERROR;
            ((Runnable)field(field(live,"controller"),"publish")).run();
            check(!(Boolean)field(live,"pendingRecovery"),"Its later error resumes the pending retry once");
        });
        Surface second=open(live);
        quiesceAbsentUsb(test,live);
        Canvas pixels=second.lockCanvas(null);pixels.drawColor(Color.GREEN);second.unlockCanvasAndPost(pixels);
        // The real UVC producer posts LIVE after delivering its first frame. Reproduce that event.
        main(test,()->{live.state().mode=PodCameraWidget.LIVE;setup[0].refresh();});
        boolean[] green={false};
        for(int i=0;i<30&&!green[0];i++) {
            Thread.sleep(50);
            main(test,()->{Bitmap b=live.video.getBitmap(32,32);if(b!=null){int c=b.getPixel(16,16);green[0]=Color.green(c)>200&&Color.red(c)<60;b.recycle();}});
        }
        main(test,()->snapshot(page,live,"after"));
        {
            int[] at=new int[2];main(test,()->live.video.getLocationInWindow(at));
            Bitmap copied=Bitmap.createBitmap(live.video.getWidth(),live.video.getHeight(),Bitmap.Config.ARGB_8888);
            java.util.concurrent.CountDownLatch copiedLatch=new java.util.concurrent.CountDownLatch(1);int[] copyStatus={-1};
            android.view.PixelCopy.request(page.getWindow(),new android.graphics.Rect(at[0],at[1],at[0]+copied.getWidth(),at[1]+copied.getHeight()),copied,
                    status->{copyStatus[0]=status;copiedLatch.countDown();},new android.os.Handler(android.os.Looper.getMainLooper()));
            check(copiedLatch.await(3,java.util.concurrent.TimeUnit.SECONDS),"Window PixelCopy completed");
            File dir=new File(page.getExternalFilesDir(null),"camera-recovery693");save(copied,dir,"window-copy.png");
            int actual=copied.getPixel(copied.getWidth()/2,copied.getHeight()/2);
            try(FileOutputStream out=new FileOutputStream(new File(dir,"window-copy.txt"))){out.write(("status="+copyStatus[0]+" center="+Integer.toHexString(actual)).getBytes(java.nio.charset.StandardCharsets.UTF_8));}copied.recycle();
            check(copyStatus[0]==android.view.PixelCopy.SUCCESS&&Color.green(actual)>200&&Color.red(actual)<60,"Actual window shows fresh green pixels after recovery");
        }
        check(green[0],"Fresh preview surface presents newly produced pixels without cable reconnect");
        main(test,()->{
            live.state().mode=PodCameraWidget.ERROR;before[0]=live.video.getSurfaceTexture();
            check(!live.recoverFirstFrame(first)&&before[0]==live.video.getSurfaceTexture(),"Late timeout from old surface ignored");
        });
        second.release();
        main(test,()->{live.state().mode=PodCameraWidget.ERROR;check(live.recoverFirstFrame(second),"Second bounded recovery allowed");});
        waitAvailable(test,live);
        Surface third=open(live);third.release();
        main(test,()->{
            live.state().mode=PodCameraWidget.ERROR;before[0]=live.video.getSurfaceTexture();
            check(!live.recoverFirstFrame(third)&&before[0]==live.video.getSurfaceTexture(),"Persistent failure stops after two surface recoveries");
            live.show(false);check(!live.recoverFirstFrame(third),"Hidden preview never restarts");live.show(true);
        });
        Surface fourth=open(live);fourth.release();
        main(test,()->{
            live.state().mode=PodCameraWidget.ERROR;check(live.recoverFirstFrame(fourth),"Explicit reopen receives a fresh bounded budget");
            live.release();check(!live.recoverFirstFrame(fourth),"Released preview never restarts");
        });
        rollback(test,page);artwork(test,page);
    }
    private static void requests() {
        SurfaceTexture texture=new SurfaceTexture(false);
        try {
            CameraLivePreview.SurfaceRequest cancelled=new CameraLivePreview.SurfaceRequest();cancelled.cancel();
            check(cancelled.open(texture)==null,"Cancelled main-thread handoff cannot create a late surface");
            CameraLivePreview.SurfaceRequest pending=new CameraLivePreview.SurfaceRequest();Surface orphan=pending.open(texture);
            check(orphan!=null&&orphan.isValid(),"Test surface created");pending.cancel();pending.cancel();
            check(!orphan.isValid()&&pending.take(orphan)==null,"Timed-out late surface released once and cannot transfer");
            CameraLivePreview.SurfaceRequest delivered=new CameraLivePreview.SurfaceRequest();Surface owned=delivered.open(texture);
            check(delivered.take(owned)==owned&&delivered.take(owned)==null,"Successful ownership transfer happens once");
            delivered.cancel();check(owned.isValid(),"Cancellation never releases a caller-owned surface");owned.release();
        } finally {texture.release();}
    }
    private static Surface open(CameraLivePreview live) throws Exception {
        Method method=CameraLivePreview.class.getDeclaredMethod("openSurface",int.class,int.class);method.setAccessible(true);
        Surface surface=(Surface)method.invoke(live,640,480);
        check(surface!=null&&surface.isValid(),"Current preview opens a valid producer surface");return surface;
    }
    private static void quiesceAbsentUsb(Instrumentation test,CameraLivePreview live) throws Exception {
        // The fixture supplies frames; the emulator's real absent-USB poll must not hide them.
        Object controller=field(live,"controller");android.os.Handler handler=(android.os.Handler)field(controller,"main");
        Runnable poll=(Runnable)field(controller,"poll");main(test,()->handler.removeCallbacks(poll));
        ((java.util.concurrent.ExecutorService)field(controller,"worker")).submit(()->{}).get(2,java.util.concurrent.TimeUnit.SECONDS);
        test.waitForIdleSync();
    }
    private static void waitAvailable(Instrumentation test,CameraLivePreview live) throws Exception {
        boolean[] ready={false};for(int i=0;i<50&&!ready[0];i++) {main(test,()->ready[0]=live.video.isAvailable());if(!ready[0])Thread.sleep(100);}
        check(ready[0],"Real activity TextureView becomes available");
    }
    private static final class RejectingParent extends FrameLayout {
        View original;boolean rejectOnce;
        RejectingParent(Activity page){super(page);}
        @Override public void addView(View child,int index,android.view.ViewGroup.LayoutParams params){
            if(rejectOnce&&child!=original){rejectOnce=false;throw new IllegalStateException("Synthetic replacement rejection");}
            super.addView(child,index,params);
        }
    }
    private static void rollback(Instrumentation test,Activity page) throws Exception {
        CameraLivePreview[] live={null};RejectingParent[] parent={null};FrameLayout[] root={null};
        main(test,()->{
            root[0]=page.findViewById(android.R.id.content);parent[0]=new RejectingParent(page);
            live[0]=new CameraLivePreview(page,()->{});parent[0].original=live[0].video;
            parent[0].addView(live[0].video,new FrameLayout.LayoutParams(-1,-1));
            root[0].addView(parent[0],new FrameLayout.LayoutParams(240,240));live[0].show(true);
        });
        try {
            waitAvailable(test,live[0]);Surface failed=open(live[0]);failed.release();quiesceAbsentUsb(test,live[0]);
            main(test,()->{
                Object listener=live[0].video.getSurfaceTextureListener();parent[0].rejectOnce=true;live[0].state().mode=PodCameraWidget.ERROR;
                check(!live[0].recoverFirstFrame(failed),"Rejected replacement is reported");
                check(live[0].video==parent[0].original&&live[0].video.getParent()==parent[0]
                        &&live[0].video.getSurfaceTextureListener()==listener,"Old child and listener restored after failed insertion");
            });
            waitAvailable(test,live[0]);main(test,()->live[0].restart());
            Surface after=open(live[0]);check(after.isValid(),"Manual restart still opens a surface after rollback");after.release();
        } finally {main(test,()->{live[0].release();root[0].removeView(parent[0]);});}
    }
    private static void artwork(Instrumentation test,Activity page) throws Exception {
        WidgetPreviewDialog[] popup={null};
        File dir=new File(page.getExternalFilesDir(null),"camera-recovery693");check(dir.isDirectory()||dir.mkdirs(),"Fixture directory");
        main(test,()->{
            popup[0]=WidgetPreviewDialog.show(page,Collections.singletonList(AppPreferences.WidgetPage.CAMERA),0,true,()->{});
            CameraLivePreview live=(CameraLivePreview)field(popup[0],"camera");
            FrameLayout circle=(FrameLayout)live.video.getParent();View fill=new View(page);fill.setBackgroundColor(Color.rgb(48,54,66));
            circle.addView(fill,1,new FrameLayout.LayoutParams(-1,-1));
        });
        try {
            test.waitForIdleSync();
            for(boolean panel:new boolean[]{false,true}) main(test,()->{
                CameraLivePreview live=(CameraLivePreview)field(popup[0],"camera");
                live.state().mode=PodCameraWidget.LIVE;live.state().controls=true;live.state().pictureAvailable=true;live.state().picture=panel;
                Method render=WidgetPreviewDialog.class.getDeclaredMethod("render");render.setAccessible(true);render.invoke(popup[0]);
                View card=popup[0].content();Bitmap b=Bitmap.createBitmap(card.getWidth(),card.getHeight(),Bitmap.Config.ARGB_8888);
                card.draw(new Canvas(b));save(b,dir,"camera-controls-popup-"+panel+"-693.png");b.recycle();
                Bitmap art=PodWidgetDeckActivity.renderPageBitmap(page,null,"",PodWidgetDeckActivity.DeckState.empty().withCamera(live.state()),WidgetPages.CAMERA);
                b=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(b);c.drawColor(Color.rgb(48,54,66));c.drawBitmap(art,0,0,null);
                save(b,dir,"camera-controls-pod-"+panel+"-693.png");b.recycle();art.recycle();
            });
        } finally {main(test,()->popup[0].dismiss());}
    }
    private static Object field(Object target,String name) throws Exception {Field f=target.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(target);}
    private static void snapshot(Activity page,CameraLivePreview live,String phase) throws Exception {
        File dir=new File(page.getExternalFilesDir(null),"camera-recovery693");dir.mkdirs();
        Bitmap b=live.video.getBitmap(64,64);int center=0;if(b!=null){center=b.getPixel(32,32);save(b,dir,"pixels-"+phase+".png");b.recycle();}
        String text="style="+CameraStyle.get(page)+" state="+live.state().mode+" alpha="+live.video.getAlpha()+" visible="+live.video.isShown()
                +" hw="+live.video.isHardwareAccelerated()+" available="+live.video.isAvailable()+" size="+live.video.getWidth()+"x"+live.video.getHeight()
                +" center="+Integer.toHexString(center)+" viewport="+field(live,"viewport")+" transform="+live.video.getTransform(null);
        try(FileOutputStream out=new FileOutputStream(new File(dir,"pixels-"+phase+".txt"))){out.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));}
    }
    private static void save(Bitmap b,File dir,String name) throws Exception {try(FileOutputStream out=new FileOutputStream(new File(dir,name))){check(b.compress(Bitmap.CompressFormat.PNG,100,out),"PNG fixture saved");}}
    private static void main(Instrumentation test,Work action) throws Exception {
        Throwable[] error={null};test.runOnMainSync(()->{try{action.run();}catch(Throwable failure){error[0]=failure;}});
        if(error[0]!=null)throw new AssertionError(error[0]);
    }
    private static void check(boolean value,String message) {if(!value)throw new AssertionError(message);}
}
