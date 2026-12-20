package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.SystemClock;
import android.view.Display;
import android.view.InputEvent;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceControlViewHost;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import java.util.concurrent.atomic.AtomicInteger;

/** Isolated cross-UID/token/SurfacePackage/input/loss prototype. Never installed or run on Pod. */
public final class CrossUidEditablePopupInstrumentation extends Instrumentation {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final AtomicInteger clicks=new AtomicInteger(),detach=new AtomicInteger();
    private final AtomicInteger packageAcks=new AtomicInteger();
    private final Messenger replies=new Messenger(new Handler(Looper.getMainLooper(),message->{
        if(message.what==CrossUidPopupFixtureService.PREPARE){ready=message.getData();}
        else if(message.what==CrossUidPopupFixtureService.ATTACH){attached=true;packageAcks.incrementAndGet();}
        else if(message.what==CrossUidPopupFixtureService.CLOSE)closed=true;
        else if(message.what==CrossUidPopupFixtureService.FAILED)failure=message.getData().getString("category");
        return true;
    }));
    private volatile Messenger remote;
    private volatile Bundle ready;
    private volatile boolean attached,closed,laidOut,typed,died;
    private volatile String failure;
    private boolean bound;
    private int fixtureDisplay=-1;
    private IBinder lease, endpoint;
    private SurfaceControlViewHost producer;
    private LinearLayout content;
    private Button button;
    private EditText editor;
    private android.app.AlertDialog dialog;
    private EditText dialogEditor;
    private final AtomicInteger dialogShows=new AtomicInteger(),dialogDismisses=new AtomicInteger(),dialogActions=new AtomicInteger();
    private volatile boolean dialogTyped;
    private volatile boolean dialogReady;
    private final AtomicInteger parentBKeys=new AtomicInteger(),dialogBKeys=new AtomicInteger();
    private SurfaceControlViewHost dialogProducer;
    private android.widget.FrameLayout dialogFrame;
    private final IBinder.DeathRecipient death=()->{died=true;main.post(this::releaseProducer);};
    private final ServiceConnection connection=new ServiceConnection(){
        public void onServiceConnected(ComponentName name,IBinder binder){
            endpoint=binder;
            try{binder.linkToDeath(death,0);remote=new Messenger(binder);}
            catch(android.os.RemoteException gone){failure="Fixture binder unavailable";}
        }
        public void onServiceDisconnected(ComponentName name){remote=null;}
        public void onBindingDied(ComponentName name){died=true;releaseProducer();}
        public void onNullBinding(ComponentName name){failure="Fixture guard rejected binding";}
    };
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class)
                    .invoke(null,"ro.kernel.qemu");
            check("1".equals(qemu),"Owned isolated emulator required");
            check(!rikka.shizuku.Shizuku.pingBinder()&&!ControlOverlayService.isRunning(),"No real backend/controller");
            org.lsposed.hiddenapibypass.HiddenApiBypass.addHiddenApiExemptions("Landroid/view/InputEvent;","Landroid/app/Dialog;");
            for(int[] size:new int[][]{{866,752},{1732,1504}}){
                reset();bind();prepare(size[0],size[1]);exercise(size);exerciseDialog(size[0]);
                await(()->packageAcks.get()>=3,"Original producer package not restored after Dialog");
                runOnMainSync(()->{clicks.set(0);typed=false;});exercise(size);
                send(CrossUidPopupFixtureService.CLOSE,new Bundle());
                await(()->closed&&detach.get()==1,"Host-owned close did not detach producer once");
                runOnMainSync(this::releaseProducer);check(detach.get()==1,"Repeated release detached twice");
                unbind();
            }
            reset();bind();prepare(866,752);exercise(new int[]{866,752});
            send(CrossUidPopupFixtureService.EXIT_FIXTURE,new Bundle());
            await(()->died&&detach.get()==1,"Abrupt fixture loss did not release app-owned producer");
            runOnMainSync(this::releaseProducer);check(detach.get()==1,"Loss cleanup repeated detach");unbind();
            result.putString("result","PASS: separate-UID public-display access, host token/SurfacePackage IPC, exact host bounds, actual click/key editor routing, dialog-owned synthetic AlertDialog embedding with original show/dismiss/action callbacks, host-close and abrupt-host-loss cleanup. Isolated synthetic prototype ONLY; no real IME window, nesting or native INAIR certification.");finish(-1,result);
        }catch(Throwable problem){
            try{if(remote!=null&&lease!=null)send(CrossUidPopupFixtureService.CLOSE,new Bundle());}catch(Exception ignored){}
            runOnMainSync(this::releaseProducer);unbind();
            result.putString("result","FAIL: "+android.util.Log.getStackTraceString(problem));finish(0,result);
        }
    }
    private void reset(){
        remote=null;ready=null;attached=false;closed=false;laidOut=false;typed=false;died=false;failure=null;
        clicks.set(0);detach.set(0);packageAcks.set(0);fixtureDisplay=-1;lease=null;endpoint=null;
    }
    private void bind(){
        runOnMainSync(()->{
            Intent intent=new Intent().setComponent(new ComponentName(getContext().getPackageName(),CrossUidPopupFixtureService.class.getName()));
            bound=getTargetContext().bindService(intent,connection,Context.BIND_AUTO_CREATE);
            check(bound,"Cannot bind isolated fixture");
        });await(()->remote!=null,"Fixture did not connect");
    }
    private void prepare(int width,int height)throws Exception{
        Message request=Message.obtain(null,CrossUidPopupFixtureService.PREPARE,width,height);request.replyTo=replies;remote.send(request);
        await(()->ready!=null,"Fixture host not prepared");
        check(ready.getInt("uid")==getContext().getApplicationInfo().uid
                &&ready.getInt("uid")!=android.os.Process.myUid(),"Host is not separate test-APK UID");
        check(ready.getInt("width")==width&&ready.getInt("height")==height,"Wrong host geometry");
        fixtureDisplay=ready.getInt("display",-1);lease=ready.getBinder("lease");
        check(fixtureDisplay>0&&lease!=null&&ready.getBinder("host")!=null,"Missing owned display/lease/token");
        runOnMainSync(()->create(width,height));
        await(()->laidOut&&attached,"Cross-UID producer not laid out/attached");
    }
    private void create(int width,int height){
        Display display=getTargetContext().getSystemService(DisplayManager.class).getDisplay(fixtureDisplay);
        check(display!=null&&display.getName().equals("Toolkit isolated cross-UID popup"),"App cannot access exact fixture display");
        Context context=new android.view.ContextThemeWrapper(getTargetContext().createDisplayContext(display),android.R.style.Theme_Material);
        content=new LinearLayout(context){
            @Override protected void onLayout(boolean changed,int l,int t,int r,int b){super.onLayout(changed,l,t,r,b);laidOut=r>l&&b>t;}
            @Override protected void onDetachedFromWindow(){detach.incrementAndGet();super.onDetachedFromWindow();}
        };
        content.setOrientation(LinearLayout.VERTICAL);content.setPadding(24,24,24,24);content.setBackgroundColor(0xFF1B1D25);
        editor=new EditText(context);editor.setSingleLine(true);editor.setHint("Synthetic value only");content.addView(editor,new LinearLayout.LayoutParams(-1,90));
        editor.setOnKeyListener((view,code,event)->{if(code==KeyEvent.KEYCODE_B)parentBKeys.incrementAndGet();return false;});
        editor.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){typed=s.toString().contains("a");}
            public void afterTextChanged(android.text.Editable value){}
        });
        button=new Button(context);button.setText("Dummy action");button.setOnClickListener(view->clicks.incrementAndGet());content.addView(button,new LinearLayout.LayoutParams(-1,90));
        producer=new SurfaceControlViewHost(context,display,ready.getBinder("host"));producer.setView(content,width,height);
        SurfaceControlViewHost.SurfacePackage transfer=producer.getSurfacePackage();check(transfer!=null,"No transferable package");
        Bundle payload=new Bundle();payload.putParcelable("surface",transfer);
        try{send(CrossUidPopupFixtureService.ATTACH,payload);}catch(Exception error){throw new AssertionError("Surface IPC failed",error);}
        finally{transfer.release();} // Receiver owns its independent Binder-parcel copy.
    }
    private void exercise(int[] size)throws Exception{
        int[] point=new int[2];
        runOnMainSync(()->{check(content.getWidth()==size[0]&&content.getHeight()==size[1],"Source-window-sized producer");
            button.getLocationOnScreen(point);point[0]+=button.getWidth()/2;point[1]+=button.getHeight()/2;});
        tap(point);await(()->clicks.get()==1,"Cross-UID click not delivered");
        runOnMainSync(()->{editor.getLocationOnScreen(point);point[0]+=editor.getWidth()/2;point[1]+=editor.getHeight()/2;});
        tap(point);await(()->editor.isFocused()&&editor.hasWindowFocus(),"Cross-UID editor focus not granted");
        key(KeyEvent.ACTION_DOWN);key(KeyEvent.ACTION_UP);await(()->typed,"Cross-UID keyboard input not routed");
        runOnMainSync(()->check(editor.onCreateInputConnection(new EditorInfo())!=null,"Missing app-owned editor connection"));
    }
    private void send(int what,Bundle data)throws android.os.RemoteException{
        data.putBinder("lease",lease);Message request=Message.obtain(null,what);request.setData(data);request.replyTo=replies;remote.send(request);
    }
    private void exerciseDialog(int width)throws Exception{
        dialogShows.set(0);dialogDismisses.set(0);dialogActions.set(0);parentBKeys.set(0);dialogBKeys.set(0);dialogTyped=false;dialogReady=false;
        runOnMainSync(()->{
            Context context=content.getContext();dialogEditor=new EditText(context);dialogEditor.setSingleLine(true);
            dialogEditor.setOnKeyListener((view,code,event)->{if(code==KeyEvent.KEYCODE_B)dialogBKeys.incrementAndGet();return false;});
            dialogEditor.setHint("Synthetic child value");
            dialogEditor.addTextChangedListener(new android.text.TextWatcher(){
                public void beforeTextChanged(CharSequence s,int start,int count,int after){}
                public void onTextChanged(CharSequence s,int start,int before,int count){dialogTyped=s.toString().toLowerCase(java.util.Locale.ROOT).contains("b");}
                public void afterTextChanged(android.text.Editable value){}
            });
            dialog=new android.app.AlertDialog.Builder(context).setTitle("Dummy attached dialog")
                    .setView(dialogEditor).setPositiveButton("Dummy apply",(d,which)->dialogActions.incrementAndGet())
                    .setNegativeButton("Cancel",null).create();
            dialog.setOnShowListener(d->dialogShows.incrementAndGet());dialog.setOnDismissListener(d->dialogDismisses.incrementAndGet());
            android.view.Window window=dialog.getWindow();check(window!=null,"Missing real Dialog window");
            // Experimental per-object Dialog adapter ONLY. No WindowManagerGlobal/session changes.
            // The real Dialog still builds/shows/dismisses its own decor and dispatches its callbacks.
            try{
                java.lang.reflect.Field field=android.app.Dialog.class.getDeclaredField("mWindowManager");field.setAccessible(true);
                android.view.WindowManager original=(android.view.WindowManager)field.get(dialog);
                Object adapter=java.lang.reflect.Proxy.newProxyInstance(android.view.WindowManager.class.getClassLoader(),
                        new Class<?>[]{android.view.WindowManager.class},(proxy,method,args)->{
                    switch(method.getName()){
                        case "addView"->{
                            android.view.View decor=(android.view.View)args[0];
                            android.view.WindowManager.LayoutParams attrs=(android.view.WindowManager.LayoutParams)args[1];
                            Context dc=content.getContext();Display target=getTargetContext().getSystemService(DisplayManager.class).getDisplay(fixtureDisplay);
                            dialogFrame=new android.widget.FrameLayout(dc){
                                @Override protected void onLayout(boolean changed,int l,int t,int r,int b){super.onLayout(changed,l,t,r,b);dialogReady=true;}
                            };
                            dialogFrame.addView(decor,dialogParams(attrs,width));
                            dialogProducer=new SurfaceControlViewHost(dc,target,ready.getBinder("host"));
                            dialogProducer.setView(dialogFrame,ready.getInt("width"),ready.getInt("height"));
                            transfer(dialogProducer);return null;
                        }
                        case "updateViewLayout"->{
                            android.view.View decor=(android.view.View)args[0];
                            decor.setLayoutParams(dialogParams((android.view.WindowManager.LayoutParams)args[1],width));return null;
                        }
                        case "removeView", "removeViewImmediate"->{releaseDialogProducer(true);return null;}
                        default->{return method.invoke(original,args);}
                    }
                });field.set(dialog,adapter);
            }catch(ReflectiveOperationException inaccessible){throw new AssertionError("Per-dialog adapter unavailable",inaccessible);}
            dialog.show();window.setLayout(width-120,android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
            check(dialog.isShowing(),"Actual Dialog did not report showing");
        });
        await(()->dialogShows.get()==1&&dialogReady&&packageAcks.get()>=2,"Actual OnShow/layout/package acknowledgement missing");
        int[] point=new int[2];
        waitForIdleSync();
        runOnMainSync(()->{dialogEditor.getLocationOnScreen(point);point[0]+=dialogEditor.getWidth()/2;point[1]+=dialogEditor.getHeight()/2;});
        tap(point);await(()->dialogEditor.isFocused()&&dialogEditor.hasWindowFocus(),"Actual Dialog editor lacks focus");
        long now=SystemClock.uptimeMillis();
        inject(new KeyEvent(now,now,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_B,0,0,
                android.view.KeyCharacterMap.VIRTUAL_KEYBOARD,0,0,android.view.InputDevice.SOURCE_KEYBOARD));
        inject(new KeyEvent(now,now,KeyEvent.ACTION_UP,KeyEvent.KEYCODE_B,0,0,
                android.view.KeyCharacterMap.VIRTUAL_KEYBOARD,0,0,android.view.InputDevice.SOURCE_KEYBOARD));
        await(()->dialogTyped,"Actual Dialog lost editor key routing; child events="+dialogBKeys.get()+", parent events="+parentBKeys.get());
        runOnMainSync(()->{Button apply=dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE);
            apply.getLocationOnScreen(point);point[0]+=apply.getWidth()/2;point[1]+=apply.getHeight()/2;});
        tap(point);await(()->dialogActions.get()==1&&dialogDismisses.get()==1,"Actual Dialog callbacks not preserved");
        runOnMainSync(()->{check(!dialog.isShowing(),"Actual Dialog still showing after action");dialog.dismiss();dialog=null;dialogEditor=null;});
        check(dialogDismisses.get()==1,"Actual OnDismiss repeated");check(detach.get()==0,"Child dialog removed parent producer");
    }
    private android.widget.FrameLayout.LayoutParams dialogParams(android.view.WindowManager.LayoutParams attrs,int width){
        return new android.widget.FrameLayout.LayoutParams(attrs.width>0?attrs.width:width-120,
                attrs.height>0?attrs.height:android.view.ViewGroup.LayoutParams.WRAP_CONTENT,android.view.Gravity.CENTER);
    }
    private void transfer(SurfaceControlViewHost value)throws android.os.RemoteException{
        SurfaceControlViewHost.SurfacePackage packet=value.getSurfacePackage();check(packet!=null,"Missing dialog package");
        Bundle data=new Bundle();data.putParcelable("surface",packet);
        try{send(CrossUidPopupFixtureService.ATTACH,data);}finally{packet.release();}
    }
    private void releaseDialogProducer(boolean restore){
        if(dialogFrame!=null)dialogFrame.removeAllViews();dialogFrame=null;
        if(dialogProducer!=null)dialogProducer.release();dialogProducer=null;
        if(restore&&producer!=null&&remote!=null&&!died){
            try{transfer(producer);}catch(android.os.RemoteException ignored){}
        }
    }
    private void tap(int[] point)throws Exception{
        long now=SystemClock.uptimeMillis();MotionEvent down=MotionEvent.obtain(now,now,MotionEvent.ACTION_DOWN,point[0],point[1],0);
        MotionEvent up=MotionEvent.obtain(now,now+35,MotionEvent.ACTION_UP,point[0],point[1],0);
        down.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);up.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        try{inject(down);inject(up);}finally{down.recycle();up.recycle();}
    }
    private void key(int action)throws Exception{
        long now=SystemClock.uptimeMillis();inject(new KeyEvent(now,now,action,KeyEvent.KEYCODE_A,0,0,
                android.view.KeyCharacterMap.VIRTUAL_KEYBOARD,0,0,android.view.InputDevice.SOURCE_KEYBOARD));
    }
    private void inject(InputEvent event)throws Exception{
        check(fixtureDisplay>0&&lease!=null&&!died,"Injection restricted to own live fixture");
        InputEvent.class.getMethod("setDisplayId",int.class).invoke(event,fixtureDisplay);
        check(getUiAutomation().injectInputEvent(event,true),"Fixture injection rejected");
    }
    private void await(java.util.function.BooleanSupplier condition,String message){
        long end=SystemClock.uptimeMillis()+5000;
        while(!condition.getAsBoolean()&&failure==null&&SystemClock.uptimeMillis()<end)SystemClock.sleep(25);
        check(failure==null,message+": "+failure);check(condition.getAsBoolean(),message);
    }
    private void releaseProducer(){
        if(dialog!=null)dialog.dismiss();dialog=null;dialogEditor=null;
        releaseDialogProducer(false);
        if(producer!=null)producer.release();producer=null;content=null;editor=null;button=null;
    }
    private void unbind(){
        runOnMainSync(()->{
            if(endpoint!=null){endpoint.unlinkToDeath(death,0);endpoint=null;}
            if(bound){getTargetContext().unbindService(connection);bound=false;}remote=null;
        });
    }
    private static void check(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
