package app.inairos.toolkit;

import android.app.Instrumentation;
import android.app.Presentation;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.ImageReader;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.InputEvent;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceControlViewHost;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.concurrent.atomic.AtomicInteger;

/** Isolated synthetic app-owned View/input prototype; no real dialog/key/helper is used. */
public final class EditablePopupProbeInstrumentation extends Instrumentation {
    private final AtomicInteger clicks=new AtomicInteger(), detached=new AtomicInteger();
    private ImageReader images;
    private VirtualDisplay output;
    private Presentation window;
    private SurfaceView surface;
    private SurfaceControlViewHost producer;
    private LinearLayout content;
    private Button button;
    private EditText editor;
    private volatile boolean attached;
    private volatile boolean laidOut, typed;
    private volatile Throwable creationFailure;

    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        try {
            String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class)
                    .invoke(null,"ro.kernel.qemu");
            check("1".equals(qemu)&&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),
                    "Isolated emulator mandatory");
            check(!rikka.shizuku.Shizuku.pingBinder()&&!ControlOverlayService.isRunning(),"No live backend/controller allowed");
            org.lsposed.hiddenapibypass.HiddenApiBypass.addHiddenApiExemptions("Landroid/view/InputEvent;");
            for(int[] size:new int[][]{{866,752},{1732,1504}}){
                clicks.set(0);detached.set(0);attached=false;laidOut=false;typed=false;creationFailure=null;
                runOnMainSync(()->create(size[0],size[1]));
                waitUntil(()->attached&&laidOut||creationFailure!=null,"Embedded app view did not attach/layout");
                if(creationFailure!=null)throw new AssertionError("Producer creation failed",creationFailure);
                int[] point=new int[2];
                runOnMainSync(()->{check(content.getWidth()==size[0]&&content.getHeight()==size[1],"Producer used source-window bounds");
                    button.getLocationOnScreen(point);point[0]+=button.getWidth()/2;point[1]+=button.getHeight()/2;});
                tap(point[0],point[1]);
                waitUntil(()->clicks.get()==1,"Injected pointer did not reach embedded button");
                runOnMainSync(()->{editor.getLocationOnScreen(point);point[0]+=editor.getWidth()/2;point[1]+=editor.getHeight()/2;});
                tap(point[0],point[1]);
                runOnMainSync(()->check(editor.isFocused(),"Embedded editor did not acquire local focus"));
                waitUntil(()->editor.hasWindowFocus(),"Embedded editor did not acquire window focus");
                key(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_A);key(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_A);
                waitUntil(()->typed,"Focused embedded editor did not receive keyboard input");
                runOnMainSync(()->check(editor.onCreateInputConnection(new android.view.inputmethod.EditorInfo())!=null,
                        "No app-owned editor input connection"));
                runOnMainSync(this::cleanup);
                check(detached.get()==1,"Producer view did not detach exactly once");
                runOnMainSync(this::cleanup);
            }
            result.putString("result","PASS: synthetic app-owned SurfacePackage, exact host bounds, real pointer click/key routing, editor input connection and teardown. Same-UID isolated emulator only; NOT cross-UID/native INAIR/IME-window certification.");
            finish(-1,result);
        }catch(Throwable failure){
            runOnMainSync(this::cleanup);
            result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);
        }
    }
    private void create(int width,int height){
        images=ImageReader.newInstance(width,height,PixelFormat.RGBA_8888,3);
        images.setOnImageAvailableListener(reader->{android.media.Image frame=reader.acquireLatestImage();if(frame!=null)frame.close();},new Handler(Looper.getMainLooper()));
        output=getTargetContext().getSystemService(DisplayManager.class).createVirtualDisplay(
                "Toolkit isolated editable popup fixture",width,height,160,images.getSurface(),DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY);
        check(output!=null,"Own fixture display unavailable");
        window=new Presentation(getTargetContext(),output.getDisplay());
        window.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        surface=new SurfaceView(window.getContext());surface.setZOrderOnTop(true);
        surface.setFocusable(true);surface.setFocusableInTouchMode(true);
        surface.getHolder().setFormat(PixelFormat.TRANSLUCENT);
        surface.getHolder().addCallback(new SurfaceHolder.Callback(){
            public void surfaceCreated(SurfaceHolder holder){
                try {
                    check(surface.getHostToken()!=null,"Host input token unavailable");
                    content=new LinearLayout(window.getContext()){
                        @Override protected void onAttachedToWindow(){super.onAttachedToWindow();attached=true;}
                        @Override protected void onLayout(boolean changed,int l,int t,int r,int b){super.onLayout(changed,l,t,r,b);laidOut=r>l&&b>t;}
                        @Override protected void onDetachedFromWindow(){detached.incrementAndGet();super.onDetachedFromWindow();}
                    };
                    content.setOrientation(LinearLayout.VERTICAL);content.setPadding(24,24,24,24);content.setBackgroundColor(0xFF1B1D25);
                    TextView title=new TextView(window.getContext());title.setText("Synthetic editable popup");title.setTextSize(22);title.setTextColor(0xFFF5F7FA);content.addView(title);
                    editor=new EditText(window.getContext());editor.setSingleLine(true);editor.setHint("Synthetic value only");content.addView(editor,new LinearLayout.LayoutParams(-1,90));
                    editor.addTextChangedListener(new android.text.TextWatcher(){
                        public void beforeTextChanged(CharSequence s,int start,int count,int after){}
                        public void onTextChanged(CharSequence s,int start,int before,int count){typed=s.toString().contains("a");}
                        public void afterTextChanged(android.text.Editable value){}
                    });
                    button=new Button(window.getContext());button.setText("Test action");button.setOnClickListener(view->clicks.incrementAndGet());content.addView(button,new LinearLayout.LayoutParams(-1,90));
                    producer=new SurfaceControlViewHost(window.getContext(),output.getDisplay(),surface.getHostToken());
                    producer.setView(content,width,height);
                    SurfaceControlViewHost.SurfacePackage original=producer.getSurfacePackage();
                    check(original!=null,"Producer package missing");
                    android.os.Parcel parcel=android.os.Parcel.obtain();
                    SurfaceControlViewHost.SurfacePackage transferred;
                    try{original.writeToParcel(parcel,0);parcel.setDataPosition(0);transferred=SurfaceControlViewHost.SurfacePackage.CREATOR.createFromParcel(parcel);}
                    finally{parcel.recycle();original.release();}
                    surface.setChildSurfacePackage(transferred); // SurfaceView now owns this copy.
                    surface.requestFocus();
                }catch(Throwable failure){creationFailure=failure;}
            }
            public void surfaceChanged(SurfaceHolder holder,int format,int w,int h){}
            public void surfaceDestroyed(SurfaceHolder holder){}
        });
        window.setContentView(surface,new ViewGroup.LayoutParams(-1,-1));
        window.getWindow().setBackgroundDrawableResource(android.R.color.transparent);window.getWindow().getDecorView().setPadding(0,0,0,0);
        window.show();window.getWindow().setLayout(width,height);
    }
    private void tap(int x,int y)throws Exception{
        long down=SystemClock.uptimeMillis();
        MotionEvent press=MotionEvent.obtain(down,down,MotionEvent.ACTION_DOWN,x,y,0);
        MotionEvent release=MotionEvent.obtain(down,down+35,MotionEvent.ACTION_UP,x,y,0);
        press.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);release.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        try{inject(press);inject(release);}finally{press.recycle();release.recycle();}
    }
    private void key(int action,int code)throws Exception{
        long now=SystemClock.uptimeMillis();
        inject(new KeyEvent(now,now,action,code,0,0,android.view.KeyCharacterMap.VIRTUAL_KEYBOARD,0,0,
                android.view.InputDevice.SOURCE_KEYBOARD));
    }
    private void inject(InputEvent event)throws Exception{
        check(output!=null&&output.getDisplay().getDisplayId()>0,"No owned injection display");
        InputEvent.class.getMethod("setDisplayId",int.class).invoke(event,output.getDisplay().getDisplayId());
        check(getUiAutomation().injectInputEvent(event,true),"Own fixture input injection rejected");
    }
    private void waitUntil(java.util.function.BooleanSupplier condition,String message){
        long deadline=SystemClock.uptimeMillis()+4000;
        while(!condition.getAsBoolean()&&SystemClock.uptimeMillis()<deadline)SystemClock.sleep(25);
        check(condition.getAsBoolean(),message);
    }
    private void cleanup(){
        if(producer!=null)producer.release();producer=null;
        if(window!=null)window.dismiss();window=null;
        if(output!=null)output.release();output=null;
        if(images!=null){images.setOnImageAvailableListener(null,null);images.close();}images=null;
        surface=null;content=null;button=null;editor=null;
    }
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
}
