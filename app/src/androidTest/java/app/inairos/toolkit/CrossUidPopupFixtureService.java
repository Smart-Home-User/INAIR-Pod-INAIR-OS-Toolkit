package app.inairos.toolkit;

import android.app.Presentation;
import android.app.Service;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.ImageReader;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.Process;
import android.view.SurfaceControlViewHost;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.ViewGroup;

/** Test APK only. Own public virtual display/token; accepts only its signed target app on qemu. */
public final class CrossUidPopupFixtureService extends Service {
    static final int PREPARE=1, ATTACH=2, CLOSE=3, EXIT_FIXTURE=4, FAILED=5;
    private final Handler main=new Handler(Looper.getMainLooper(),this::message);
    private final Messenger endpoint=new Messenger(main);
    private int targetUid=-1;
    private boolean isolated;
    private ImageReader frames;
    private VirtualDisplay display;
    private Presentation window;
    private SurfaceView surface;
    private SurfaceControlViewHost.SurfacePackage child;
    private IBinder lease;
    private Messenger client;

    @Override public void onCreate(){
        super.onCreate();
        try {
            String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class)
                    .invoke(null,"ro.kernel.qemu");
            targetUid=getPackageManager().getApplicationInfo("app.inairos.toolkit",0).uid;
            isolated="1".equals(qemu)&&targetUid!=Process.myUid()
                    &&getPackageManager().checkSignatures(targetUid,Process.myUid())
                    ==android.content.pm.PackageManager.SIGNATURE_MATCH;
        }catch(Exception unavailable){isolated=false;}
    }
    @Override public IBinder onBind(Intent request){return isolated?endpoint.getBinder():null;}
    private boolean message(Message request){
        if(!isolated||request.sendingUid!=targetUid||request.replyTo==null)return true;
        try {
            if(request.what==PREPARE){
                if(request.arg1<400||request.arg1>2000||request.arg2<400||request.arg2>2000)
                    throw new IllegalArgumentException("Synthetic fixture bounds only");
                cleanup();client=request.replyTo;lease=new Binder();
                prepare(request.arg1,request.arg2);
            }else if(lease!=null&&lease.equals(request.getData().getBinder("lease"))){
                if(request.what==ATTACH){
                    request.getData().setClassLoader(SurfaceControlViewHost.SurfacePackage.class.getClassLoader());
                    SurfaceControlViewHost.SurfacePackage next=request.getData().getParcelable("surface",
                            SurfaceControlViewHost.SurfacePackage.class);
                    if(next==null||surface==null)throw new IllegalStateException("Invalid own attachment");
                    // Revoke focus from the old owned child before replacing its token/package.
                    surface.clearFocus();child=next;surface.setChildSurfacePackage(next);surface.requestFocus();
                    if(!surface.isHardwareAccelerated())throw new IllegalStateException("No owned host frame-commit support");
                    IBinder expected=lease;java.util.concurrent.atomic.AtomicBoolean completed=new java.util.concurrent.atomic.AtomicBoolean();
                    Runnable timeout=()->{
                        if(lease==expected&&child==next&&completed.compareAndSet(false,true)){
                            Bundle info=new Bundle();info.putString("category","Own host frame-commit timeout");
                            cleanup();reply(FAILED,info);client=null;
                        }
                    };
                    surface.getViewTreeObserver().registerFrameCommitCallback(()->main.post(()->{
                        if(lease==expected&&child==next&&completed.compareAndSet(false,true)){
                            main.removeCallbacks(timeout);reply(ATTACH,new Bundle());
                        }
                    }));surface.invalidate();main.postDelayed(timeout,1500);
                }else if(request.what==CLOSE){
                    cleanup();reply(CLOSE,new Bundle());client=null;
                }else if(request.what==EXIT_FIXTURE){
                    // Abrupt loss is confined to this separate, emulator-only fixture process.
                    main.postDelayed(()->Process.killProcess(Process.myPid()),50);
                }
            }
        }catch(Throwable failure){
            Bundle info=new Bundle();info.putString("category",android.util.Log.getStackTraceString(failure));
            cleanup();reply(FAILED,info);client=null;
        }
        return true;
    }
    private void prepare(int width,int height){
        frames=ImageReader.newInstance(width,height,PixelFormat.RGBA_8888,3);
        frames.setOnImageAvailableListener(reader->{android.media.Image image=reader.acquireLatestImage();if(image!=null)image.close();},main);
        display=getSystemService(DisplayManager.class).createVirtualDisplay("Toolkit isolated cross-UID popup",
                width,height,160,frames.getSurface(),DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                        |DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
                        |DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY);
        if(display==null)throw new IllegalStateException("Own virtual display unavailable");
        window=new Presentation(this,display.getDisplay());window.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        surface=new SurfaceView(window.getContext());surface.setZOrderOnTop(true);
        surface.setFocusable(true);surface.setFocusableInTouchMode(true);
        surface.getHolder().setFormat(PixelFormat.TRANSLUCENT);
        IBinder expected=lease;
        surface.getHolder().addCallback(new SurfaceHolder.Callback(){
            public void surfaceCreated(SurfaceHolder holder){
                if(lease!=expected||surface==null||surface.getHostToken()==null)return;
                Bundle info=new Bundle();info.putBinder("lease",lease);info.putBinder("host",surface.getHostToken());
                info.putInt("display",display.getDisplay().getDisplayId());info.putInt("uid",Process.myUid());
                info.putInt("width",width);info.putInt("height",height);reply(PREPARE,info);
            }
            public void surfaceChanged(SurfaceHolder holder,int format,int w,int h){}
            public void surfaceDestroyed(SurfaceHolder holder){}
        });
        window.setContentView(surface,new ViewGroup.LayoutParams(-1,-1));
        window.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        window.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED);
        window.getWindow().getDecorView().setPadding(0,0,0,0);window.show();window.getWindow().setLayout(width,height);
    }
    private void reply(int what,Bundle info){
        if(client==null)return;
        try{Message answer=Message.obtain(null,what);answer.setData(info);client.send(answer);}
        catch(android.os.RemoteException gone){cleanup();client=null;}
    }
    private void cleanup(){
        lease=null;
        if(child!=null){try{child.notifyDetachedFromWindow();}catch(RuntimeException ignored){}child=null;}
        if(window!=null)window.dismiss();window=null;surface=null;
        if(display!=null)display.release();display=null;
        if(frames!=null){frames.setOnImageAvailableListener(null,null);frames.close();}frames=null;
    }
    @Override public void onDestroy(){cleanup();client=null;main.removeCallbacksAndMessages(null);super.onDestroy();}
}
