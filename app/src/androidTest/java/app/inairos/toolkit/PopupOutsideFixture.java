package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import java.lang.reflect.Field;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Synthetic emulator-only contacts, drafts and owned Canvas; no native/backend operations. */
final class PopupOutsideFixture {
    static void run(Instrumentation test,Context context) {
        ui(test,()->{try{panel(context);}catch(Exception failure){throw new AssertionError(failure);}});
        input(test);
        cleanup(test,context);
    }
    private static void ui(Instrumentation test,Runnable task) {
        Throwable[] failure={null};
        test.runOnMainSync(()->{try{task.run();}catch(Throwable caught){failure[0]=caught;}});
        if(failure[0]!=null)throw new AssertionError("Owned outside fixture",failure[0]);
    }
    private static void check(boolean value,String message) {if(!value)throw new AssertionError(message);}
    private static void set(Object value,String name,Object data) {
        try {Field f=value.getClass().getDeclaredField(name);f.setAccessible(true);f.set(value,data);}
        catch(ReflectiveOperationException failure){throw new AssertionError(failure);}
    }
    private static Object get(Object value,String name) {
        try {Field f=value.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(value);}
        catch(ReflectiveOperationException failure){throw new AssertionError(failure);}
    }
    private static Object call(DisplayModePanel panel,String name,Class<?>[] types,Object... args) {
        try {var m=DisplayModePanel.class.getDeclaredMethod(name,types);m.setAccessible(true);return m.invoke(panel,args);}
        catch(ReflectiveOperationException failure){throw new AssertionError(failure);}
    }
    static void panel(Context context) throws Exception {
        AtomicInteger closes=new AtomicInteger(),renders=new AtomicInteger();
        AtomicInteger distancePreviews=new AtomicInteger();
        float[] lastPreview={Float.NaN};
        var panel=new DisplayModePanel(context,new DisplayModePanel.Host() {
            public int[] getTargetDisplayInfo(){return new int[]{25,810,1080};}
            public DisplayModePanel.DisplayCapabilities getDisplayCapabilities(){throw new AssertionError("Native read");}
            public List<DisplayModePanel.WindowTarget> getAppWindows(){return List.of();}
            public int getPreferredWindowLayout(DisplayModePanel.WindowTarget target){return 0;}
            public boolean applyWindowLayout(DisplayModePanel.WindowTarget target,int layout){throw new AssertionError("Apply");}
            public boolean relaunchWindow(DisplayModePanel.WindowTarget target){throw new AssertionError("Launch");}
            public float readPreferredWindowDistance(){return 7f;}
            public boolean previewWindowDistance(float value){distancePreviews.incrementAndGet();lastPreview[0]=value;return true;}
            public boolean isDpadNavigationEnabled(){return false;}
            public void onDpadNavigationRequested(boolean enabled){throw new AssertionError("Input mode");}
            public void onDismissRequested(DisplayModePanel.DismissReason reason){check(reason==DisplayModePanel.DismissReason.CANCEL,"Unsafe dismissal");closes.incrementAndGet();}
            public void onHaptic(int type){}
            public void onDpadSelectArmed(){}
            public void onResultReady(String title,String detail){throw new AssertionError("Apply result");}
        },new DisplayModePanel.ModeBackend() {
            public DisplayModePanel.ModeState read(){throw new AssertionError("Native read");}
            public void prepare(boolean reconnect){throw new AssertionError("Native prepare");}
            public boolean write(DisplayModePanel.ModeState state){throw new AssertionError("Native write");}
            public void transition(boolean reconnect){throw new AssertionError("Display transition");}
        });
        try {
            panel.setNativePointerView(new View(context){@Override public void invalidate(){renders.incrementAndGet();}});
            for(int[] size:new int[][]{{810,1080},{1080,810},{1920,1080},{3840,1080},{3840,2160},{960,1080},{1920,2160}}) {
                for(int page:new int[]{0,1,2}) {
                    var actual=new DisplayModePanel.ModeState(0,false,true,"1920x1080x60",true);
                    set(panel,"actual",actual);set(panel,"draft",actual.copy());set(panel,"page",page);
                    set(panel,"visible",true);set(panel,"applying",false);set(panel,"discardConfirmation",false);
                    set(panel,"regular3dSetupRequested",false);set(panel,"targetPickerOpen",false);
                    set(panel,"panelWidth",size[0]);set(panel,"panelHeight",size[1]);
                    set(panel,"actualWindowLayout",0);set(panel,"draftWindowLayout",0);
                    check(!panel.hasUnappliedChanges(),"Clean draft marked dirty");
                    int before=closes.get();panel.requestOutsideDismiss();
                    check(closes.get()==before+1&&!(boolean)get(panel,"discardConfirmation"),"Clean outside click missed close");
                    var draft=actual.copy();draft.resolution="3840x1080x60";set(panel,"draft",draft);
                    before=closes.get();panel.requestOutsideDismiss();
                    check(closes.get()==before&&(boolean)get(panel,"discardConfirmation"),"Dirty draft discarded");
                    check((int)get(panel,"discardFocus")==0,"Discard selected by default");
                    panel.requestOutsideDismiss();check(closes.get()==before,"Second outside click confirmed discard");
                    float scale=PopupSizing.controls(size[0],size[1]);
                    // Pinned top (tallest page); the offset keeps the original probe rows on the
                    // confirmation buttons, which sit at fixed page-local positions.
                    float top=(size[1]-PopupControlLayout.MAX_CARD_HEIGHT*scale)/2-29*scale;
                    float left=(size[0]-760*scale)/2;
                    check(panel.containsNativePointer(size[0]/2f,size[1]/2f,size[0],size[1]),"Card center outside");
                    check(!panel.containsNativePointer(0,0,size[0],size[1]),"Outside viewport inside card");
                    panel.handlePointer(left+36*scale,top+550*scale,true);
                    check(closes.get()==before&&(boolean)get(panel,"discardConfirmation"),
                            "Left confirmation-card inset selected a button");
                    panel.handlePointer(left+724*scale,top+550*scale,true);
                    check(closes.get()==before&&(boolean)get(panel,"discardConfirmation"),
                            "Right confirmation-card inset selected a button");
                    panel.handlePointer(left+552*scale,top+550*scale,false);
                    check(closes.get()==before,"Hover confirmed discard");
                    panel.handlePointer(left+204*scale,top+550*scale,true);
                    check(closes.get()==before&&!(boolean)get(panel,"discardConfirmation")
                            &&panel.hasUnappliedChanges(),"Keep editing lost draft");
                    panel.requestOutsideDismiss();
                    panel.handlePointer(left+552*scale,top+550*scale,true);
                    check(closes.get()==before+1,"Discard button did not dismiss");
                    panel.requestOutsideDismiss();
                    set(panel,"dpadNavigationEnabled",true);set(panel,"discardFocus",0);
                    before=closes.get();panel.select();
                    check(closes.get()==before&&(boolean)get(panel,"discardConfirmation"),"First Dpad tap executed");
                    panel.select();check(!(boolean)get(panel,"discardConfirmation")&&panel.hasUnappliedChanges(),"Dpad Keep editing failed");
                    panel.requestOutsideDismiss();panel.navigate(RawPodInputController.MENU_RIGHT);
                    panel.select();check(closes.get()==before,"First Dpad discard tap executed");
                    panel.select();check(closes.get()==before+1,"Dpad discard failed");
                    set(panel,"dpadNavigationEnabled",false);
                    set(panel,"discardConfirmation",false);set(panel,"applying",true);
                    before=closes.get();panel.requestOutsideDismiss();
                    check(closes.get()==before&&!(boolean)get(panel,"discardConfirmation"),"Outside interrupted apply");
                    set(panel,"applying",false);panel.requestOutsideDismiss();
                    var draw=DisplayModePanel.class.getDeclaredMethod("drawPanel",int.class,int.class);draw.setAccessible(true);
                    Bitmap bitmap=(Bitmap)draw.invoke(panel,size[0],size[1]);
                    try {
                        check(bitmap.getWidth()<=size[0]&&bitmap.getHeight()<=size[1],"Confirmation clipped");
                        if(size[0]==1920&&size[1]==1080&&page==1) {
                            try(var out=new java.io.FileOutputStream(new java.io.File(context.getCacheDir(),"popup-discard397.png"))) {
                                check(bitmap.compress(Bitmap.CompressFormat.PNG,100,out),"Preview capture");
                            }
                        }
                    }finally{bitmap.recycle();}
                    if(size[0]==1920&&size[1]==1080) {
                        set(panel,"discardConfirmation",false);
                        Bitmap normal=(Bitmap)draw.invoke(panel,size[0],size[1]);
                        try(var out=new java.io.FileOutputStream(new java.io.File(context.getCacheDir(),"popup-normal397-"+page+".png"))) {
                            check(normal.compress(Bitmap.CompressFormat.PNG,100,out),"Normal preview capture");
                        }finally{normal.recycle();}
                    }
                    panel.hide();check(!(boolean)get(panel,"discardConfirmation"),"Hide kept stale confirmation");
                }
            }
            var state=new DisplayModePanel.ModeState(0,false,true,"1920x1080x60",true);
            set(panel,"actual",state);set(panel,"draft",state.copy());set(panel,"page",2);
            set(panel,"regular3dSetupRequested",true);
            check(panel.hasUnappliedChanges(),"Hidden tab lost regular 3D pending request");
            set(panel,"regular3dSetupRequested",false);
            @SuppressWarnings("unchecked") List<DisplayModePanel.WindowTarget> windows=
                    (List<DisplayModePanel.WindowTarget>)get(panel,"windows");
            windows.add(new DisplayModePanel.WindowTarget(25,1,"synthetic.app","synthetic.app.Main",
                    "Synthetic app",810,1080,true,false));
            set(panel,"selectedWindowIndex",0);set(panel,"draftWindowLayout",1);
            for(int page:new int[]{0,1,2}) {
                set(panel,"page",page);check(panel.hasUnappliedChanges(),"Other tab lost window draft");
            }
            for(int[] size:new int[][]{{810,1080},{1080,810},{1920,1080},{3840,2160},{960,1080}}) {
                set(panel,"page",0);set(panel,"visible",true);set(panel,"discardConfirmation",false);
                set(panel,"selectionArmed",false);set(panel,"dpadNavigationEnabled",false);
                set(panel,"panelWidth",size[0]);set(panel,"panelHeight",size[1]);
                float scale=PopupSizing.controls(size[0],size[1]);
                // The card's top is pinned for the tallest page.
                float left=(size[0]-760*scale)/2,top=(size[1]-PopupControlLayout.MAX_CARD_HEIGHT*scale)/2;
                // The shape dropdown opens its menu; a shape from the menu becomes the draft (hover changes nothing).
                float contentLeft=left+32*scale,contentRight=left+(760-32)*scale;
                for(int slot=0;slot<3;slot++) {
                    android.graphics.RectF drop=((android.graphics.RectF[])call(panel,"windowRowRects",
                            new Class[]{float.class,float.class,float.class,float.class},contentLeft,contentRight,top,scale))[1];
                    int before=(int)get(panel,"draftWindowLayout");
                    panel.handlePointer(drop.centerX(),drop.centerY(),false);
                    check((int)get(panel,"draftWindowLayout")==before,"Window hover applied draft");
                    panel.handlePointer(drop.centerX(),drop.centerY(),true);
                    check((int)get(panel,"windowMenu")==11,"Moved shape dropdown didn't open its menu");
                    android.graphics.RectF anchor=(android.graphics.RectF)call(panel,"windowShapeMenuAnchor",
                            new Class[]{android.graphics.RectF.class,float.class},drop,scale);
                    float width=250f;  // The bar's shape menu is the list's width (993).
                    android.graphics.RectF menu=(android.graphics.RectF)call(panel,"shapeMenuRect",new Class[]{
                            android.graphics.RectF.class,int.class,float.class,float.class,float.class},anchor,3,width,top,scale);
                    android.graphics.RectF item=(android.graphics.RectF)call(panel,"shapeMenuItem",
                            new Class[]{android.graphics.RectF.class,int.class,float.class},menu,slot,scale);
                    panel.handlePointer(item.centerX(),item.centerY(),false);
                    check((int)get(panel,"draftWindowLayout")==before,"Menu hover applied draft");
                    panel.handlePointer(item.centerX(),item.centerY(),true);
                    check((int)get(panel,"draftWindowLayout")==slot&&(int)get(panel,"windowMenu")==0,
                            "Moved Window shape menu missed slot");
                }
                int before=closes.get();
                // Distance is unavailable here, so the footer sits higher by the collapsed block.
                float shift=(float)call(panel,"windowShift",new Class[]{});  // under the bar everything sits higher (993)
                panel.handlePointer(left+(32+220)*scale,top+(PopupControlLayout.WINDOW_FOOTER_TOP
                        -PopupControlLayout.WINDOW_DISTANCE_COLLAPSE-shift+34)*scale,true);
                check(closes.get()==before+1,"Moved Cancel target missed close");
                var draw=DisplayModePanel.class.getDeclaredMethod("drawPanel",int.class,int.class);draw.setAccessible(true);
                Bitmap frame=(Bitmap)draw.invoke(panel,size[0],size[1]);
                try {
                    if(size[0]==1920)try(var out=new java.io.FileOutputStream(new java.io.File(context.getCacheDir(),"window-spacing399.png"))) {
                        check(frame.compress(Bitmap.CompressFormat.PNG,100,out),"Window preview capture");
                    }
                }finally{frame.recycle();}
            }
            // Build 698 replaced the preferred-distance button with the rule dropdowns; their
            // preview/restore and save behavior is covered by DistanceRuleFixture.
        }finally{panel.destroy();}
    }

    static void input(Instrumentation test) {
        AtomicInteger requests=new AtomicInteger(),validations=new AtomicInteger(),cancels=new AtomicInteger();
        NativePopupOutsideInput[] input={null};boolean[] owned={true},allowed={true};
        ui(test,()->{
            input[0]=new NativePopupOutsideInput(new Handler(Looper.getMainLooper()),new NativePopupSurface.Content() {
                public void draw(Canvas c,int w,int h){}
                public void outsideClick(){requests.incrementAndGet();}
                public void cancelContact(){cancels.incrementAndGet();}
            },()->owned[0],()->{validations.incrementAndGet();return allowed[0];},8);
            event(input[0],MotionEvent.ACTION_HOVER_MOVE,true,0);
            check(requests.get()==0&&validations.get()==0,"Hover validated/dismissed");
            event(input[0],MotionEvent.ACTION_DOWN,true,1);
            event(input[0],MotionEvent.ACTION_UP,true,1);
            check(requests.get()==0,"Dismissal ran before UP dispatch finished");
        });
        ui(test,()->check(requests.get()==1&&validations.get()==1,"Queued outside callback missing"));
        ui(test,()->{
            input[0].close();
            event(input[0],MotionEvent.ACTION_UP,true,1);
            check(requests.get()==1&&validations.get()==1,"Closed lease acted");
        });
        for(int failure:new int[]{0,1,2}) {
            ui(test,()->{
                owned[0]=true;allowed[0]=true;
                input[0]=new NativePopupOutsideInput(new Handler(Looper.getMainLooper()),new NativePopupSurface.Content(){
                    public void draw(Canvas c,int w,int h){}
                    public void outsideClick(){requests.incrementAndGet();}
                },()->owned[0],()->{validations.incrementAndGet();return allowed[0];},8);
                event(input[0],MotionEvent.ACTION_UP,true,1);
                if(failure==0)input[0].close();else if(failure==1)owned[0]=false;else allowed[0]=false;
            });
            ui(test,()->{check(requests.get()==1,"Queued stale/denied action executed");input[0].close();});
        }
        check(cancels.get()>=3,"Outside contact missed cancellation");
    }
    private static void cleanup(Instrumentation test,Context context) {
        AtomicInteger removals=new AtomicInteger(),callbacks=new AtomicInteger();
        ui(test,()->{
            NativePopupHost host=new NativePopupHost(context,()->true);
            var surface=new NativePopupSurface(context,new NativePopupSurface.Content(){public void draw(Canvas c,int w,int h){}},()->{});
            android.view.WindowManager first=(android.view.WindowManager)java.lang.reflect.Proxy.newProxyInstance(
                    android.view.WindowManager.class.getClassLoader(),new Class<?>[]{android.view.WindowManager.class},
                    (proxy,method,args)->{if(method.getName().equals("removeViewImmediate")){removals.incrementAndGet();throw new IllegalStateException("Synthetic removal failure");}throw new AssertionError("Unexpected window operation");});
            android.view.WindowManager second=(android.view.WindowManager)java.lang.reflect.Proxy.newProxyInstance(
                    android.view.WindowManager.class.getClassLoader(),new Class<?>[]{android.view.WindowManager.class},
                    (proxy,method,args)->{if(method.getName().equals("removeViewImmediate")){removals.incrementAndGet();return null;}throw new AssertionError("Unexpected window operation");});
            var lease=new NativePopupSession(new NativePopupSession.Snapshot(
                    new NativePopupSession.Surface(23,"virtual_display_system_window",5,1732,1504,1),
                    new NativePopupSession.Surface(24,"synthetic-output",2,3840,2160,2),
                    new NativePopupSession.Surface(25,"virtual_display_main",5,810,1080,2),25,true,true,true));
            var outside=new NativePopupOutsideInput(new Handler(Looper.getMainLooper()),new NativePopupSurface.Content(){
                public void draw(Canvas c,int w,int h){}
                public void outsideClick(){callbacks.incrementAndGet();}
            },()->true,()->true,8);
            set(host,"session",lease);set(host,"surface",surface);set(host,"windows",first);
            set(host,"shield",new View(context));set(host,"shieldWindows",second);set(host,"outsideInput",outside);
            event(outside,MotionEvent.ACTION_UP,true,1);
            host.close();
            check(removals.get()==2,"Failed surface removal skipped shield removal");
            check(host.displayInfo()==null&&lease.isClosed()&&get(host,"shield")==null
                    &&get(host,"outsideInput")==null,"Closed host retained lease/input/shield");
            host.destroy();check(removals.get()==2,"Cleanup removed unrelated/repeated windows");
        });
        ui(test,()->check(callbacks.get()==0,"Closed host ran queued outside callback"));
    }
    private static void event(NativePopupOutsideInput input,int action,boolean outside,int origin) {
        long now=SystemClock.uptimeMillis();MotionEvent event=MotionEvent.obtain(now,now,action,10,10,0);
        try{check(input.pointer(event,outside,origin),"Outside event leaked");}finally{event.recycle();}
    }
}
