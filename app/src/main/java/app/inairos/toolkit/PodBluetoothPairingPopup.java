package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Path;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import java.io.ByteArrayOutputStream;
import java.util.ArrayDeque;

/** Dedicated consent surface. Never starts/stops radio or derives a pairing request from displayed text. */
final class PodBluetoothPairingPopup {
    interface Host {
        boolean current(PodBluetoothPairingPopup popup);
        long nextRevision();
        boolean present(PodBluetoothPairingPopup popup,byte[] png);
        void done(PodBluetoothPairingPopup popup);
        void decide(PodBluetoothPairingPopup popup,boolean accept);
    }
    final BluetoothMousePairingCoordinator.Prompt prompt;
    private final Host host;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final PodBluetoothPairingLayout layout;
    private final PodBluetoothUiTouch touch;
    private static final class Touch {
        final long revision;final PodBluetoothTouchFrame frame;
        Touch(long revision,PodBluetoothTouchFrame frame){this.revision=revision;this.frame=frame;}
    }
    private final ArrayDeque<Touch> pending=new ArrayDeque<>();
    private final long openedAt=SystemClock.uptimeMillis();
    private final Bitmap bitmap;
    private final boolean bitmapMode;
    private final LocalFrame local;
    private volatile boolean closed;
    private boolean draining,renderPending,submitting;
    private long revision,firstAcceptRevision,dispatchRevision;
    private boolean codePublished;
    private int diagnostics=6;
    private final Runnable drain=this::drain;
    private final Runnable render=this::render;
    private final Runnable clock=this::clock;

    PodBluetoothPairingPopup(Context context,BluetoothMousePairingCoordinator.Prompt prompt,
            boolean bitmapMode,Host host){
        this.prompt=prompt;this.host=host;this.bitmapMode=bitmapMode;
        Context visual=PodUi.podBitmapContext(PodWindowHost.podVisualContext(context));
        String label=prompt.event.label.isEmpty()?prompt.event.address:prompt.event.label+"\n"+prompt.event.address;
        layout=new PodBluetoothPairingLayout(visual,prompt.event.variant==BluetoothPairingEvent.COMPARISON,
                label,prompt.event.code(),()->decide(true),()->decide(false));
        installButtons(layout.root);
        touch=new PodBluetoothUiTouch(openedAt,this::dispatch);
        // A request can arrive during an existing raw contact. It cannot become consent.
        touch.cancel(openedAt);
        bitmap=bitmapMode?Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888):null;
        local=bitmapMode?null:new LocalFrame(context);
        if(local!=null)local.addView(layout.root,new FrameLayout.LayoutParams(416,416,Gravity.CENTER));
        requestRender();main.postDelayed(clock,500L);
    }
    View view(){return local;}
    long revision(){return revision;}
    boolean current(long page,long radio){return !closed&&prompt.modal==page&&prompt.radio==radio;}
    void update(boolean busy){if(closed)return;submitting|=busy;requestRender();}
    private boolean current(){return !closed&&SystemClock.elapsedRealtime()<prompt.deadline&&host.current(this);}
    private boolean positiveFrameCurrent(){return !bitmapMode||firstAcceptRevision>0
            &&dispatchRevision>=firstAcceptRevision&&dispatchRevision<=revision;}
    private void decide(boolean accept){
        if(!current()||submitting||(!bitmapMode&&!local.ready()))return;
        if(accept&&(!layout.canConfirm()||!positiveFrameCurrent()))return;
        submitting=true;layout.update(true,Math.max(0,prompt.deadline-SystemClock.elapsedRealtime()));
        requestRender();host.decide(this,accept);
    }
    void offer(long frameRevision,int generation,long sequence,long time,boolean valid,boolean cancelled,int[] ids,float[] xs,float[] ys){
        PodBluetoothTouchFrame frame=PodBluetoothTouchFrame.copy(generation,sequence,time,valid,cancelled,ids,xs,ys);
        synchronized(pending){
            if(closed)return;
            if(frame==null||!cancelled&&!frame.fresh(SystemClock.uptimeMillis())||pending.size()>=32){
                pending.clear();frame=PodBluetoothTouchFrame.cancel(generation,sequence,SystemClock.uptimeMillis());
            }
            pending.addLast(new Touch(frameRevision,frame));if(!draining){draining=true;main.post(drain);}
        }
    }
    private void drain(){
        for(int count=0;count<8;count++){
            Touch entry;
            synchronized(pending){
                if(closed){pending.clear();draining=false;return;}
                entry=pending.pollFirst();if(entry==null){draining=false;return;}
            }
            if(!current()){host.done(this);return;}
            dispatchRevision=entry.revision;
            try{touch.accept(entry.frame,SystemClock.uptimeMillis());}catch(RuntimeException failure){host.done(this);return;}
        }
        synchronized(pending){if(!closed)main.post(drain);else draining=false;}
    }
    private void dispatch(int action,long down,long time,float x,float y){
        MotionEvent event=MotionEvent.obtain(down,time,action,x,y,0);
        event.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        try{layout.root.dispatchTouchEvent(event);}finally{event.recycle();}
        requestRender();
    }
    private void installButtons(View view){
        if(view instanceof Button){
            PodBluetoothPopupButton press=new PodBluetoothPopupButton();
            float slop=ViewConfiguration.get(view.getContext()).getScaledTouchSlop();
            view.setOnTouchListener((target,event)->{
                boolean fire=press.event(event.getActionMasked(),event.getX(),event.getY(),
                        target.getWidth(),target.getHeight(),slop,current()&&!submitting&&target.isEnabled()
                                &&(!"bluetooth-pairing-accept".equals(target.getTag())||positiveFrameCurrent()));
                target.setPressed(press.pressed());if(fire)target.performClick();return true;
            });
        }
        if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)installButtons(group.getChildAt(i));
    }
    private void clock(){
        if(closed)return;
        if(!current()){host.done(this);return;}
        requestRender();main.postDelayed(clock,500L);
    }
    private void requestRender(){if(!closed&&!renderPending){renderPending=true;main.postDelayed(render,32L);}}
    private void render(){
        renderPending=false;if(closed)return;
        if(!current()){host.done(this);return;}
        try{
            layout.update(submitting,Math.max(0,prompt.deadline-SystemClock.elapsedRealtime()));
            if(!bitmapMode){layout.root.invalidate();return;}
            int exact=View.MeasureSpec.makeMeasureSpec(416,View.MeasureSpec.EXACTLY);
            layout.root.measure(exact,exact);layout.root.layout(0,0,416,416);
            bitmap.eraseColor(android.graphics.Color.BLACK);
            Canvas canvas=new Canvas(bitmap);Path circle=new Path();circle.addCircle(208,208,208,Path.Direction.CW);
            canvas.clipPath(circle);layout.beginCodeFrame();layout.root.draw(canvas);
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            boolean fits=layout.codeReady();
            boolean ink=fits&&layout.codeInk(bitmap);
            if(bitmap.compress(Bitmap.CompressFormat.PNG,100,bytes)){
                revision=host.nextRevision();
                boolean enabled=layout.canConfirm();
                boolean accepted=host.present(this,bytes.toByteArray());
                if(accepted&&fits&&ink){
                    if(enabled&&firstAcceptRevision==0)firstAcceptRevision=revision;
                    if(!codePublished){codePublished=true;layout.codePresented(true);requestRender();}
                } else if(!fits||!ink){codePublished=false;firstAcceptRevision=0;layout.codePresented(false);}
                traceRender(true,fits,ink,accepted);
            } else host.done(this);
        }catch(RuntimeException|OutOfMemoryError failure){host.done(this);}
    }
    private void traceRender(boolean bitmapRoute,boolean fits,boolean ink,boolean submitted){
        if(!BuildConfig.DIAGNOSTICS||diagnostics<=0)return;
        diagnostics--;
        try{android.util.Log.i("INAIRBtPairing","code-frame bitmap="+bitmapRoute+" fits="+fits
                +" ink="+ink+" submitted="+submitted+" actionable="+layout.canConfirm());}
        catch(RuntimeException ignored){}
    }
    void close(){
        synchronized(pending){if(closed)return;closed=true;pending.clear();}
        touch.cancel(SystemClock.uptimeMillis());
        if(local!=null){local.cancelTouch();local.cancelKey();}
        main.removeCallbacks(drain);main.removeCallbacks(render);main.removeCallbacks(clock);
        layout.root.cancelPendingInputEvents();if(bitmap!=null)bitmap.recycle();
    }
    /** Attached Android route requires an original fresh DOWN; Android transforms coordinates into the scaled child. */
    private final class LocalFrame extends FrameLayout {
        private boolean held,blocked,drawn;
        private int pointer,keyCode=-1,keyDevice;
        private long down,inputSince,keyDown;
        private View keyTarget;
        LocalFrame(Context context){super(context);setClickable(true);}
        boolean ready(){return drawn&&isAttachedToWindow()&&isShown();}
        @Override protected void dispatchDraw(Canvas canvas){
            layout.beginCodeFrame();
            super.dispatchDraw(canvas);
            boolean fits=layout.codeReady();
            layout.codePresented(fits&&isAttachedToWindow()&&isShown()&&current());
            traceRender(false,fits,false,drawn);
            // Fresh native input starts after the attached child has completed its first draw.
            if(!drawn&&isAttachedToWindow()&&isShown()&&current()){
                inputSince=SystemClock.uptimeMillis();drawn=true;
            }
        }
        @Override protected void onDetachedFromWindow(){
            drawn=false;cancelTouch();cancelKey();super.onDetachedFromWindow();
        }
        @Override public void onWindowFocusChanged(boolean hasWindowFocus){
            if(!hasWindowFocus){cancelTouch();cancelKey();}
            super.onWindowFocusChanged(hasWindowFocus);
        }
        @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){
            super.onSizeChanged(w,h,oldw,oldh);float scale=Math.min(w,h)/416f;
            layout.root.setScaleX(scale);layout.root.setScaleY(scale);
        }
        @Override public boolean dispatchTouchEvent(MotionEvent event){
            int action=event.getActionMasked();long now=SystemClock.uptimeMillis();
            if(!current()){cancelTouch();host.done(PodBluetoothPairingPopup.this);return true;}
            if(!ready()){cancelTouch();return true;}
            if(action==MotionEvent.ACTION_DOWN){
                cancelTouch();blocked=event.getPointerCount()!=1||event.getDownTime()!=event.getEventTime()
                        ||event.getDownTime()<=inputSince||now-event.getEventTime()>200||event.getEventTime()>now+16;
                if(!blocked){held=true;pointer=event.getPointerId(0);down=event.getDownTime();}
            }
            if(!held||blocked)return true;
            if(action==MotionEvent.ACTION_CANCEL||event.getPointerCount()!=1||event.getPointerId(0)!=pointer
                    ||event.getDownTime()!=down||now-event.getEventTime()>200||event.getEventTime()>now+16){cancelTouch();return true;}
            boolean consumed=super.dispatchTouchEvent(event);
            if(action==MotionEvent.ACTION_UP)held=false;
            return consumed||held||action==MotionEvent.ACTION_UP;
        }
        @Override public boolean dispatchKeyEvent(KeyEvent event){
            int code=event.getKeyCode();
            if(code!=KeyEvent.KEYCODE_ENTER&&code!=KeyEvent.KEYCODE_DPAD_CENTER
                    &&code!=KeyEvent.KEYCODE_NUMPAD_ENTER&&code!=KeyEvent.KEYCODE_SPACE)
                return super.dispatchKeyEvent(event);
            long now=SystemClock.uptimeMillis();
            if(!current()||!ready()||event.isCanceled()||now-event.getEventTime()>200||event.getEventTime()>now+16){
                cancelKey();return true;
            }
            if(event.getAction()==KeyEvent.ACTION_DOWN){
                if(event.getRepeatCount()!=0)return true;
                cancelKey();
                if(event.getDownTime()!=event.getEventTime()||event.getDownTime()<=inputSince)return true;
                keyTarget=layout.root.findFocus();if(keyTarget==null)return true;
                keyCode=code;keyDevice=event.getDeviceId();keyDown=event.getDownTime();
                return super.dispatchKeyEvent(event);
            }
            if(event.getAction()!=KeyEvent.ACTION_UP||keyCode!=code||keyDevice!=event.getDeviceId()
                    ||keyDown!=event.getDownTime()||keyTarget!=layout.root.findFocus()){
                cancelKey();return true;
            }
            try{return super.dispatchKeyEvent(event);}finally{cancelKey();}
        }
        void cancelKey(){
            keyCode=-1;
            if(keyTarget!=null){keyTarget.cancelPendingInputEvents();keyTarget.setPressed(false);keyTarget=null;}
        }
        void cancelTouch(){
            if(held){held=false;MotionEvent cancel=MotionEvent.obtain(down,SystemClock.uptimeMillis(),MotionEvent.ACTION_CANCEL,0,0,0);
                try{super.dispatchTouchEvent(cancel);}finally{cancel.recycle();}}
            blocked=true;
        }
    }
}
