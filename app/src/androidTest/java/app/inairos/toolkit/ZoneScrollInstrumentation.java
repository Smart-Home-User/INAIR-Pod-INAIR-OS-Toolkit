package app.inairos.toolkit;

import android.app.Instrumentation;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import java.lang.reflect.Field;
import java.util.ArrayList;

/** Ordinary owned-emulator views only; no privileged injection or native INAIR proof. */
public final class ZoneScrollInstrumentation extends Instrumentation {
    int checks;
    void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        try {
            check(android.os.Build.VERSION.SDK_INT==35&&"1".equals(Class.forName("android.os.SystemProperties")
                    .getMethod("get",String.class).invoke(null,"ro.kernel.qemu")),"Owned API35 emulator only");
            check(android.os.Process.myUid()>9999&&!ControlOverlayService.isRunning()
                    &&!rikka.shizuku.Shizuku.pingBinder(),"Ordinary fixture, no real backend");
            Throwable[] error={null};
            runOnMainSync(()->{try{exercise();exerciseReader();}catch(Throwable failure){error[0]=failure;}});
            if(error[0]!=null)throw error[0];
            result.putString("result","PASS: "+checks+" zone gesture, edge-repeat, payload, synthetic pane routing and Reader view checks; no INAIR routing proof");
            finish(-1,result);
        }catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
    }
    void exercise()throws Exception {
        LinearLayout panes=new LinearLayout(getTargetContext());panes.setOrientation(LinearLayout.HORIZONTAL);
        int[] hits=new int[3];
        for(int i=0;i<3;i++){
            final int index=i;
            View pane=new View(getTargetContext()){
                @Override public boolean onGenericMotionEvent(MotionEvent event){
                    if(event.getAction()!=MotionEvent.ACTION_SCROLL)return false;
                    check(event.getSource()==InputDevice.SOURCE_MOUSE&&event.getToolType(0)==MotionEvent.TOOL_TYPE_MOUSE,"Mouse wheel, not touch/drag");
                    check(event.getAxisValue(MotionEvent.AXIS_VSCROLL)==.7f&&event.getAxisValue(MotionEvent.AXIS_HSCROLL)==0,"Vertical fractional payload only");
                    check(event.getButtonState()==0&&event.getMetaState()==0,"No click or modifier");
                    hits[index]++;return true;
                }
            };
            panes.addView(pane,new LinearLayout.LayoutParams(300,400));
        }
        panes.measure(View.MeasureSpec.makeMeasureSpec(900,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(400,View.MeasureSpec.EXACTLY));
        panes.layout(0,0,900,400);
        for(int zone=0;zone<3;zone++){
            WindowScrollTarget target=new WindowScrollTarget();
            MotionEvent event=WindowScrollEvent.create(target.step(zone,new int[]{12,900,400},.7f));
            try{
                check(!WindowScrollEvent.assignDisplay(event,12,null),"Missing display setter fails closed");
                java.lang.reflect.Method setter=android.view.InputEvent.class.getDeclaredMethod("setDisplayId",int.class);setter.setAccessible(true);
                check(WindowScrollEvent.assignDisplay(event,12,setter),"Exact display assignment read back through runtime API");
                Field getterField=WindowScrollEvent.class.getDeclaredField("displayGetter");getterField.setAccessible(true);
                Object original=getterField.get(null);
                try{
                    getterField.set(null,android.view.InputEvent.class.getDeclaredMethod("getSource"));
                    check(!WindowScrollEvent.assignDisplay(event,12,setter),"Mismatching readback fails closed");
                }finally{getterField.set(null,original);}
                check(panes.dispatchGenericMotionEvent(event),"Synthetic pane accepts targeted wheel");
            }finally{event.recycle();}
        }
        check(hits[0]==1&&hits[1]==1&&hits[2]==1,"Each synthetic pane receives only its zone");
        WindowScrollTarget horizontalTarget=new WindowScrollTarget();
        MotionEvent horizontalEvent=WindowScrollEvent.create(horizontalTarget.step(1,new int[]{12,900,400},2,0));
        try{check(horizontalEvent.getX()==450&&horizontalEvent.getAxisValue(MotionEvent.AXIS_HSCROLL)==2
                &&horizontalEvent.getAxisValue(MotionEvent.AXIS_VSCROLL)==0,"Horizontal center payload keeps detents and no vertical axis");}
        finally{horizontalEvent.recycle();}
        ArrayList<Integer> zones=new ArrayList<>();int[] horizontal={0};
        CircularGestureView.Input input=new CircularGestureView.Input(){
            public boolean isReady(){return true;}public void sendKey(int key){}
            public void swipe(float a,float b,float c,float d,long time){}public void scroll(float value){throw new AssertionError("No unzoned vertical fallback");}
            @Override public void scrollAxes(float x,float y){check(x!=0&&y==0,"Horizontal route unchanged");horizontal[0]++;}
            @Override public void scrollZone(int zone,float amount){check(amount!=0,"Vertical amount preserved");zones.add(zone);}
        };
        CircularGestureView view=new CircularGestureView(getTargetContext(),new CircularGestureView.Listener(){
            public void onModeChanged(CircularGestureView.Mode mode){}public void onNativeTrackpad(){}
            public void onStopController(){}public void onPrivilegeRequired(CircularGestureView.Mode mode){}
        },input,false,false);
        view.layout(0,0,416,416);view.restoreMode(CircularGestureView.Mode.SCROLL);
        Handler handler=(Handler)field(view,"handler");Runnable repeat=(Runnable)field(view,"scrollRepeat");
        int[] starts={60,200,360};
        for(int zone=0;zone<3;zone++){
            int begin=zones.size();touch(view,MotionEvent.ACTION_DOWN,starts[zone],100);
            touch(view,MotionEvent.ACTION_MOVE,starts[zone],180);
            touch(view,MotionEvent.ACTION_MOVE,zone==0?360:60,390);
            check(handler.hasCallbacks(repeat),"Vertical edge repeat armed");repeat.run();
            check(zones.size()>begin,"Vertical callback produced");
            for(int i=begin;i<zones.size();i++)check(zones.get(i)==zone,"Starting zone stays locked through lateral drift/repeat");
            touch(view,MotionEvent.ACTION_UP,starts[zone],390);
            check(!handler.hasCallbacks(repeat),"Lift cancels repeat");
            check((Integer)field(view,"scrollZone")==-1,"Lift discards prior start zone");
        }
        int before=zones.size();
        touch(view,MotionEvent.ACTION_DOWN,60,100);touch(view,MotionEvent.ACTION_MOVE,150,100);
        touch(view,MotionEvent.ACTION_MOVE,390,100);repeat.run();touch(view,MotionEvent.ACTION_CANCEL,390,100);
        check(horizontal[0]>=2&&zones.size()==before,"Horizontal uses existing route only, with edge repeat");
        check((Integer)field(view,"scrollZone")==-1,"Cancel discards prior start zone");
        view.restoreMode(CircularGestureView.Mode.SCROLL);
        int prior=zones.size(),priorHorizontal=horizontal[0];touch(view,MotionEvent.ACTION_MOVE,390,390);
        repeat.run();
        check(zones.size()==prior&&horizontal[0]==priorHorizontal&&!handler.hasCallbacks(repeat),"Entering Scroll without a fresh DOWN cannot reuse a contact");
        touch(view,MotionEvent.ACTION_DOWN,360,100);view.cancelForModeShortcut();
        touch(view,MotionEvent.ACTION_MOVE,360,390);
        check(zones.size()==prior&&(Integer)field(view,"scrollZone")==-1,"Shortcut cancellation blocks old zone until new contact");
        touch(view,MotionEvent.ACTION_CANCEL,360,390);
        view.cancelForModeShortcut();
    }
    /** Reader: the real gesture view with a recording input; no injection or INAIR proof.
     *  Swipes turn pages, up/down scrolls, the center hands over a zoom; taps turn nothing. */
    void exerciseReader()throws Exception {
        ArrayList<Integer> keys=new ArrayList<>(),scrolls=new ArrayList<>(),wheelZones=new ArrayList<>();
        ArrayList<Float> wheel=new ArrayList<>();
        ArrayList<String> pinches=new ArrayList<>();
        int[] taps={0},privilege={0};
        boolean[] ready={true},pinchOk={true};
        CircularGestureView.Input input=new CircularGestureView.Input(){
            public boolean isReady(){return ready[0];}
            public void sendKey(int key){keys.add(key);}
            public void swipe(float a,float b,float c,float d,long time){throw new AssertionError("Reader uses no plain swipe");}
            public void scroll(float value){throw new AssertionError("Reader uses no unzoned scroll");}
            @Override public void scrollZone(int zone,float amount){wheelZones.add(zone);wheel.add(amount);}
            @Override public boolean pinch(int action,float scale,long time){pinches.add(action+":"+scale);return pinchOk[0];}
            @Override public void tapPage(){taps[0]++;}
            @Override public void pageScroll(int page){scrolls.add(page);}
        };
        CircularGestureView view=new CircularGestureView(getTargetContext(),new CircularGestureView.Listener(){
            public void onModeChanged(CircularGestureView.Mode mode){}public void onNativeTrackpad(){}
            public void onStopController(){}public void onPrivilegeRequired(CircularGestureView.Mode mode){privilege[0]++;}
        },input,false,false);
        view.layout(0,0,416,416);view.restoreMode(CircularGestureView.Mode.READER);
        Handler handler=(Handler)field(view,"handler");
        Runnable repeat=(Runnable)field(view,"readerRepeat");
        check(view.readerTurnMethod()==ReaderGesture.LEFT_RIGHT,"Left/Right keys by default");
        tap(view,330,208);tap(view,90,208);
        check(keys.isEmpty()&&scrolls.isEmpty()&&wheel.isEmpty(),"735: taps turn no pages");
        touch(view,MotionEvent.ACTION_DOWN,330,208);touch(view,MotionEvent.ACTION_MOVE,280,212);
        check(keys.size()==1&&keys.get(0)==android.view.KeyEvent.KEYCODE_DPAD_RIGHT,"Swipe left turns forward as it crosses the slop");
        check(handler.hasCallbacks(repeat),"Holding the swipe keeps turning");
        repeat.run();
        check(keys.size()==2&&keys.get(1)==android.view.KeyEvent.KEYCODE_DPAD_RIGHT,"Repeat turns the same way");
        touch(view,MotionEvent.ACTION_MOVE,280,300);
        check(keys.size()==2&&wheel.isEmpty(),"A page swipe that drifts down never scrolls (axis kept)");
        touch(view,MotionEvent.ACTION_UP,280,300);
        check(keys.size()==2&&!handler.hasCallbacks(repeat),"Lift stops repeating and sends nothing more");
        touch(view,MotionEvent.ACTION_DOWN,100,208);touch(view,MotionEvent.ACTION_MOVE,150,206);touch(view,MotionEvent.ACTION_UP,150,206);
        check(keys.size()==3&&keys.get(2)==android.view.KeyEvent.KEYCODE_DPAD_LEFT,"Swipe right turns back once");
        // Up/down scrolls the middle of the window as the finger moves; no page turn.
        touch(view,MotionEvent.ACTION_DOWN,320,140);touch(view,MotionEvent.ACTION_MOVE,322,170);
        touch(view,MotionEvent.ACTION_MOVE,322,230);touch(view,MotionEvent.ACTION_MOVE,330,260);
        touch(view,MotionEvent.ACTION_UP,330,260);
        check(keys.size()==3&&wheel.size()>=2&&wheelZones.stream().allMatch(z->z==ReaderGesture.SCROLL_ZONE)
                &&wheel.stream().allMatch(a->a>0&&a<=4f),"735: swiping down scrolls the window middle, no page turn");
        int wheelCount=wheel.size();
        touch(view,MotionEvent.ACTION_DOWN,320,300);touch(view,MotionEvent.ACTION_MOVE,318,240);touch(view,MotionEvent.ACTION_UP,318,240);
        check(wheel.size()>wheelCount&&wheel.get(wheel.size()-1)<0&&keys.size()==3,"735: swiping up scrolls the other way");
        touch(view,MotionEvent.ACTION_DOWN,320,140);touch(view,MotionEvent.ACTION_MOVE,322,200);touch(view,MotionEvent.ACTION_MOVE,250,205);
        touch(view,MotionEvent.ACTION_UP,250,205);
        check(keys.size()==3,"735: a scroll that drifts sideways never turns a page");
        view.setReaderTurnMethod(ReaderGesture.PAGE_KEYS);
        swipe(view,330,208,270,208);
        check(keys.size()==4&&keys.get(3)==android.view.KeyEvent.KEYCODE_PAGE_DOWN,"Page Up/Down method sends Page Down");
        view.setReaderTurnMethod(ReaderGesture.SCROLL);
        swipe(view,100,208,160,208);
        check(keys.size()==4&&scrolls.size()==1&&scrolls.get(0)==ReaderGesture.PREVIOUS,"Scroll method scrolls a page instead of a key");
        view.setReaderTurnMethod(9);
        check(view.readerTurnMethod()==ReaderGesture.LEFT_RIGHT,"An unknown method falls back to Left/Right");
        // A held finger away from the center does nothing now.
        touch(view,MotionEvent.ACTION_DOWN,330,208);
        check(field(view,"readerZoomArmed").equals(false),"735: holding away from the center arms no zoom");
        touch(view,MotionEvent.ACTION_UP,330,208);
        // Zoom handed over from the center hold by raw input (continuous, like a joystick).
        Runnable zoomTick=(Runnable)field(view,"readerZoomTick");
        touch(view,MotionEvent.ACTION_DOWN,208,208);view.startReaderZoom(208);
        check(handler.hasCallbacks(zoomTick),"741: the zoom ticks while the finger is held");
        touch(view,MotionEvent.ACTION_MOVE,208,200);
        tick(handler,zoomTick,20);
        check(pinches.isEmpty(),"741: a thumb resting inside the dead zone does not zoom");
        touch(view,MotionEvent.ACTION_MOVE,208,150);
        tick(handler,zoomTick,20);
        check(pinches.size()==1&&pinches.get(0).equals(MotionEvent.ACTION_DOWN+":1.0"),"Sliding after the center hold starts a zoom");
        tick(handler,zoomTick,40);float s1=lastScale(pinches,MotionEvent.ACTION_MOVE);
        tick(handler,zoomTick,40);float s2=lastScale(pinches,MotionEvent.ACTION_MOVE);
        check(s1>1f&&s2>s1,"741: holding up keeps zooming in without moving the finger");
        int ups=0;
        for(int i=0;i<60&&ups==0;i++){tick(handler,zoomTick,60);ups=count(pinches,MotionEvent.ACTION_UP);}
        check(ups==1&&lastScale(pinches,MotionEvent.ACTION_UP)>=ReaderGesture.ZOOM_CHAIN_IN,
                "741: a pinch that zoomed its share lifts so the app keeps it");
        int afterChain=pinches.size();
        tick(handler,zoomTick,10);
        check(pinches.size()==afterChain,"741: the next pinch waits for the chain gap");
        tick(handler,zoomTick,(int)ReaderGesture.ZOOM_CHAIN_GAP_MS+20);
        check(pinches.get(pinches.size()-1).equals(MotionEvent.ACTION_DOWN+":1.0"),"741: the next pinch starts by itself");
        touch(view,MotionEvent.ACTION_MOVE,208,270);
        tick(handler,zoomTick,40);tick(handler,zoomTick,40);
        check(lastScale(pinches,MotionEvent.ACTION_MOVE)<1f,"Sliding down zooms out");
        touch(view,MotionEvent.ACTION_MOVE,208,212);
        int beforeRest=count(pinches,MotionEvent.ACTION_UP);
        tick(handler,zoomTick,40);
        tick(handler,zoomTick,(int)ReaderGesture.ZOOM_REST_LIFT_MS+40);
        check(count(pinches,MotionEvent.ACTION_UP)==beforeRest+1,"741: resting near the start lifts the pinch, keeping the zoom");
        touch(view,MotionEvent.ACTION_UP,208,212);
        check(!handler.hasCallbacks(zoomTick)&&keys.size()==4&&scrolls.size()==1&&taps[0]==0,
                "Lift ends the zoom; no page turn, scroll or center tap");
        touch(view,MotionEvent.ACTION_DOWN,208,208);view.startReaderZoom(208);touch(view,MotionEvent.ACTION_MOVE,208,170);
        tick(handler,zoomTick,20);tick(handler,zoomTick,40);
        view.cancelForModeShortcut();
        check(pinches.get(pinches.size()-1).startsWith(MotionEvent.ACTION_CANCEL+":")&&!handler.hasCallbacks(zoomTick),
                "A shortcut chord cancels the zoom");
        touch(view,MotionEvent.ACTION_UP,208,170);
        int pinchCount=pinches.size();
        pinchOk[0]=false;
        touch(view,MotionEvent.ACTION_DOWN,208,208);view.startReaderZoom(208);touch(view,MotionEvent.ACTION_MOVE,208,150);
        tick(handler,zoomTick,20);
        touch(view,MotionEvent.ACTION_UP,208,150);
        check(pinches.size()==pinchCount+1&&keys.size()==4&&taps[0]==0,"A refused zoom stops quietly");
        pinchOk[0]=true;
        // Each slide sends two pinch moves to 1.4x and lifts. Holding repeats every 600 ms.
        // Returning to the dead zone lets the next slide start a fresh pinch.
        view.setReaderZoomStyle(ReaderGesture.ZOOM_ONE_STEP);
        check(view.readerZoomStyle()==ReaderGesture.ZOOM_ONE_STEP,"743: steps style set");
        touch(view,MotionEvent.ACTION_DOWN,208,208);view.startReaderZoom(208);touch(view,MotionEvent.ACTION_MOVE,208,120);
        int stepStart=pinches.size();
        tick(handler,zoomTick,20);
        java.util.List<String> step=new ArrayList<>(pinches.subList(stepStart,pinches.size()));
        check(step.size()==4&&step.get(0).equals(MotionEvent.ACTION_DOWN+":1.0")
                &&step.get(1).equals(MotionEvent.ACTION_MOVE+":1.2")&&step.get(2).equals(MotionEvent.ACTION_MOVE+":1.4")
                &&step.get(3).equals(MotionEvent.ACTION_UP+":1.4"),"743: one slide sends one quick 1.4x pinch and lifts: "+step);
        int afterStep=pinches.size();
        tick(handler,zoomTick,200);
        check(pinches.size()==afterStep,"743: the next step waits while held");
        tick(handler,zoomTick,(int)ReaderGesture.ZOOM_STEP_REPEAT_MS);
        check(pinches.size()==afterStep+4&&lastScale(pinches,MotionEvent.ACTION_UP)==ReaderGesture.ZOOM_STEP_IN,
                "743: holding adds another step after 600 ms");
        touch(view,MotionEvent.ACTION_MOVE,208,206);
        tick(handler,zoomTick,(int)ReaderGesture.ZOOM_STEP_MIN_GAP_MS+20);
        int afterRest=pinches.size();
        check(afterRest==afterStep+4,"743: resting near the start sends no step");
        touch(view,MotionEvent.ACTION_MOVE,208,290);
        tick(handler,zoomTick,20);
        check(pinches.size()==afterRest+4&&lastScale(pinches,MotionEvent.ACTION_UP)==ReaderGesture.ZOOM_STEP_OUT,
                "743: a new slide down steps out at once (0.72x)");
        touch(view,MotionEvent.ACTION_UP,208,290);
        check(!handler.hasCallbacks(zoomTick)&&count(pinches,MotionEvent.ACTION_CANCEL)==count(new ArrayList<>(pinches.subList(0,stepStart)),MotionEvent.ACTION_CANCEL),
                "743: lifting after steps sends nothing more");
        view.setReaderZoomStyle(ReaderGesture.ZOOM_CONTINUOUS);
        pinchCount=pinches.size()-1; // the Reader-only check below counts from here, as before
        // Center: double-tap taps the page; hold, release, hold again goes Back.
        tap(view,208,208);tap(view,208,208);
        check(taps[0]==1&&keys.size()==4,"Double-tap center taps the page");
        long now=SystemClock.uptimeMillis();
        touchAt(view,MotionEvent.ACTION_DOWN,208,208,now-1800,now-1800);touchAt(view,MotionEvent.ACTION_UP,208,208,now-1800,now-1100);
        touchAt(view,MotionEvent.ACTION_DOWN,208,208,now-900,now-900);touchAt(view,MotionEvent.ACTION_UP,208,208,now-900,now-200);
        check(keys.size()==5&&keys.get(4)==android.view.KeyEvent.KEYCODE_BACK,"Hold, release, hold center again = Back");
        ready[0]=false;
        swipe(view,330,208,270,208);
        check(keys.size()==5&&privilege[0]>=1,"Without the helper nothing is sent");
        ready[0]=true;
        view.restoreMode(CircularGestureView.Mode.MEDIA);
        touch(view,MotionEvent.ACTION_DOWN,208,208);view.startReaderZoom(208);touch(view,MotionEvent.ACTION_MOVE,208,150);
        check(field(view,"readerZoomArmed").equals(false)&&pinches.size()==pinchCount+1,"Zoom hand-over is Reader-only");
        touch(view,MotionEvent.ACTION_CANCEL,208,150);
    }
    /** Let real time pass, then run the continuous-zoom tick now. */
    void tick(Handler handler,Runnable tick,int waitMs){
        SystemClock.sleep(waitMs);handler.removeCallbacks(tick);tick.run();
    }
    static float lastScale(ArrayList<String> pinches,int action){
        for(int i=pinches.size()-1;i>=0;i--)if(pinches.get(i).startsWith(action+":"))return Float.parseFloat(pinches.get(i).split(":")[1]);
        return Float.NaN;
    }
    static int count(ArrayList<String> pinches,int action){
        int n=0;for(String p:pinches)if(p.startsWith(action+":"))n++;return n;
    }
    void swipe(CircularGestureView view,float x1,float y1,float x2,float y2){
        touch(view,MotionEvent.ACTION_DOWN,x1,y1);touch(view,MotionEvent.ACTION_MOVE,x2,y2);touch(view,MotionEvent.ACTION_UP,x2,y2);
    }
    void tap(CircularGestureView view,float x,float y){
        touch(view,MotionEvent.ACTION_DOWN,x,y);touch(view,MotionEvent.ACTION_UP,x,y);
    }
    static void touchAt(CircularGestureView view,int action,float x,float y,long down,long time){
        MotionEvent event=MotionEvent.obtain(down,time,action,x,y,0);
        try{view.onTouchEvent(event);}finally{event.recycle();}
    }
    static Object field(Object owner,String name)throws Exception{Field f=owner.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(owner);}
    static void touch(CircularGestureView view,int action,float x,float y){
        long now=SystemClock.uptimeMillis();MotionEvent event=MotionEvent.obtain(now,now,action,x,y,0);
        try{view.onTouchEvent(event);}finally{event.recycle();}
    }
}
