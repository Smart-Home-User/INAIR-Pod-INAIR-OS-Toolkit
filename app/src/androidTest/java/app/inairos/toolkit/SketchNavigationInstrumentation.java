package app.inairos.toolkit;

import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.MotionEvent;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

/** Isolated sketch/navigation fixture: never loads or changes a user's drawing. */
public final class SketchNavigationInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle arguments){super.onCreate(arguments);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        AtomicReference<Throwable> failure=new AtomicReference<>();
        runOnMainSync(()->{
            int[] changes={0};
            PodWidgetDeckWindowView view=new PodWidgetDeckWindowView(getTargetContext(),new PodWidgetDeckWindowView.Host(){
                public void onExit(){}public void onMediaAction(String token,int a){}public void onVolume(int d){}
                public void onWidgetAction(int a){}public void onHaptic(){}
                public void onPageChanged(){changes[0]++;}public void onVisualChanged(){}
                public void onSketchSettingsChanged(int b,int e,int c,int bg,int m,boolean eraser){}
            });
            try {
                view.layout(0,0,416,416);view.setShakeClearEnabled(false);
                view.setEnabledPages(new int[]{0,7,1,2,3,4,5,6});view.showPage(5);
                pointer(view,MotionEvent.ACTION_DOWN,130,210);
                pointer(view,MotionEvent.ACTION_MOVE,270,210);
                pointer(view,MotionEvent.ACTION_UP,270,210);
                view.handleRawGesture(130,210,270,210,160);
                byte[] drawing=view.exportSketchDocument();
                save(view,"sketch-navigation"+BuildConfig.VERSION_CODE+".png");

                int before=changes[0];arrow(view,-1);
                check(view.getPage()==4 && changes[0]==before+1,"Previous reaches QR once, never skips to Utilities");
                check(Arrays.equals(drawing,view.exportSketchDocument()),"Navigation preserves sketch document");
                view.showPage(5);before=changes[0];arrow(view,1);
                check(view.getPage()==6 && changes[0]==before+1,"Next reaches Android widget once");
                // A fresh contact on the destination must not inherit sketch ownership.
                before=changes[0];pointer(view,MotionEvent.ACTION_DOWN,300,200);
                pointer(view,MotionEvent.ACTION_UP,100,200);view.handleRawGesture(300,200,100,200,160);
                check(view.getPage()==0 && changes[0]==before+1,"Next non-sketch swipe still works");

                view.showPage(5);before=changes[0];swipe(view,280,400,140,400);
                check(view.getPage()==6&&changes[0]==before+1,"Bottom swipe left reaches next widget exactly once");
                check(Arrays.equals(drawing,view.exportSketchDocument()),"Bottom swipe preserves sketch document");
                view.showPage(5);before=changes[0];swipe(view,140,400,280,400);
                check(view.getPage()==4&&changes[0]==before+1,"Bottom swipe right reaches QR exactly once");
                view.showPage(5);before=changes[0];swipe(view,208,400,146,397);
                check(view.getPage()==6&&changes[0]==before+1,"Bottom swipe can start on counter");
                view.showPage(5);before=changes[0];touchSwipe(view,280,400,140,400);
                view.handleRawGesture(280,400,140,400,160);
                check(view.getPage()==6&&changes[0]==before+1,"Touch-window swipe is not replayed on destination");
                view.showPage(5);before=changes[0];swipe(view,208,400,238,400);
                check(view.getPage()==5&&changes[0]==before,"Short counter drag never becomes next-arrow tap");

                view.showPage(5);before=changes[0];
                pointer(view,MotionEvent.ACTION_DOWN,25,208);pointer(view,MotionEvent.ACTION_MOVE,390,208);
                pointer(view,MotionEvent.ACTION_UP,390,208);view.handleRawGesture(25,208,390,208,160);
                check(view.getPage()==5 && changes[0]==before,"Side rim swipe still does not change pages");
                tap(view,208,SketchNavigation.Y);
                check(view.getPage()==5 && changes[0]==before,"Counter is read-only");
                check(Arrays.equals(drawing,view.exportSketchDocument()),"Footer and old swipe do not draw");
                pointer(view,MotionEvent.ACTION_DOWN,SketchNavigation.LEFT_X,SketchNavigation.Y);
                pointer(view,MotionEvent.ACTION_MOVE,208,208);
                pointer(view,MotionEvent.ACTION_MOVE,SketchNavigation.LEFT_X,SketchNavigation.Y);
                pointer(view,MotionEvent.ACTION_UP,SketchNavigation.LEFT_X,SketchNavigation.Y);
                view.handleRawGesture(SketchNavigation.LEFT_X,SketchNavigation.Y,SketchNavigation.LEFT_X,SketchNavigation.Y,500);
                check(changes[0]==before && Arrays.equals(drawing,view.exportSketchDocument()),"Cancelled footer drag neither navigates nor draws");
                pointer(view,MotionEvent.ACTION_DOWN,280,400);
                pointer(view,MotionEvent.ACTION_MOVE,208,208);
                pointer(view,MotionEvent.ACTION_MOVE,140,400);
                pointer(view,MotionEvent.ACTION_UP,140,400);
                view.handleRawGesture(280,400,140,400,200);
                check(view.getPage()==5&&changes[0]==before&&Arrays.equals(drawing,view.exportSketchDocument()),
                        "Footer-to-canvas excursion cannot swipe or draw");
                pointer(view,MotionEvent.ACTION_DOWN,280,400);
                pointer(view,MotionEvent.ACTION_POINTER_DOWN,220,400);
                pointer(view,MotionEvent.ACTION_MOVE,140,400);
                pointer(view,MotionEvent.ACTION_UP,140,400);
                view.handleRawGesture(280,400,140,400,160);
                check(view.getPage()==5&&changes[0]==before,"Second finger cancels footer swipe");
                pointer(view,MotionEvent.ACTION_DOWN,280,400);
                pointer(view,MotionEvent.ACTION_MOVE,208,400);
                pointer(view,MotionEvent.ACTION_CANCEL,140,400);
                view.handleRawGesture(280,400,140,400,160);
                check(view.getPage()==5&&changes[0]==before,"Cancelled raw swipe cannot be replayed");

                view.setEnabledPages(new int[]{6,5,4});before=changes[0];arrow(view,-1);
                check(view.getPage()==6 && changes[0]==before+1,"Previous respects reordered pages");
                view.showPage(5);arrow(view,1);check(view.getPage()==4,"Next respects reordered pages");
                view.showPage(5);before=changes[0];swipe(view,280,400,140,400);
                check(view.getPage()==4&&changes[0]==before+1,"Swipe follows reordered next widget");
                view.setEnabledPages(new int[]{3,5,6});view.showPage(5);arrow(view,-1);
                check(view.getPage()==3,"Hidden QR is omitted from navigation");
                view.showPage(5);swipe(view,140,400,280,400);
                check(view.getPage()==3,"Swipe also omits hidden QR");
                view.setEnabledPages(new int[]{5,4});view.showPage(5);arrow(view,-1);
                check(view.getPage()==4,"Existing loop behavior is preserved");
                view.setEnabledPages(new int[]{5});view.showPage(5);before=changes[0];arrow(view,-1);arrow(view,1);
                check(view.getPage()==5 && changes[0]==before,"Single page chevrons cannot navigate");
                swipe(view,280,400,140,400);swipe(view,140,400,280,400);
                check(view.getPage()==5&&changes[0]==before,"Single page swipes cannot navigate");
                save(view,"sketch-single"+BuildConfig.VERSION_CODE+".png");

                view.setEnabledPages(new int[]{4,5,6});view.showPage(5);
                invoke(view,"showSketchTools");before=changes[0];arrow(view,1);
                check(view.getPage()==5 && changes[0]==before,"Tool ring disables footer navigation");
                swipe(view,280,400,140,400);
                check(view.getPage()==5&&changes[0]==before,"Tool ring disables bottom swipes");
                save(view,"sketch-tools"+BuildConfig.VERSION_CODE+".png");
                view.showPage(5);invoke(view,"openSketchSizePicker",false);before=changes[0];arrow(view,-1);
                check(view.getPage()==5 && changes[0]==before,"Dialog disables footer navigation");
                swipe(view,140,400,280,400);
                check(view.getPage()==5&&changes[0]==before,"Dialog disables bottom swipes");
                view.showPage(5);before=changes[0];view.cyclePage(-1);
                check(view.getPage()==4 && changes[0]==before+1,"Existing volume navigation remains one page");
            }catch(Throwable error){failure.set(error);}finally{view.release();}
        });
        if(failure.get()!=null){result.putString("result","FAIL: "+failure.get());finish(0,result);}
        else{result.putString("result","PASS: sketch bottom swipes and chevrons, once-only raw/window gesture ownership, dynamic enabled order, footer cancellation, menus/dialogs, drawing preservation");finish(-1,result);}
    }
    private void save(PodWidgetDeckWindowView view,String name)throws Exception{
        Bitmap frame=view.renderSketchpadFrame();
        try(FileOutputStream output=new FileOutputStream(new File(getTargetContext().getExternalCacheDir(),name))){
            check(frame.compress(Bitmap.CompressFormat.PNG,100,output),"Preview export");
        }
    }
    private static void invoke(Object target,String name,Object... values)throws Exception{
        Method method=target.getClass().getDeclaredMethod(name,values.length==0?new Class<?>[0]:new Class<?>[]{boolean.class});
        method.setAccessible(true);method.invoke(target,values);
    }
    private static void pointer(PodWidgetDeckWindowView view,int action,float x,float y){view.handleRawPointer(action,x,y);}
    private static void tap(PodWidgetDeckWindowView view,float x,float y){
        pointer(view,MotionEvent.ACTION_DOWN,x,y);pointer(view,MotionEvent.ACTION_UP,x,y);
        view.handleRawGesture(x,y,x,y,80);
    }
    private static void arrow(PodWidgetDeckWindowView view,int direction){tap(view,direction<0?SketchNavigation.LEFT_X:SketchNavigation.RIGHT_X,SketchNavigation.Y);}
    private static void swipe(PodWidgetDeckWindowView view,float sx,float sy,float ex,float ey){
        pointer(view,MotionEvent.ACTION_DOWN,sx,sy);
        pointer(view,MotionEvent.ACTION_MOVE,(sx+ex)/2f,(sy+ey)/2f);
        pointer(view,MotionEvent.ACTION_MOVE,ex,ey);
        pointer(view,MotionEvent.ACTION_UP,ex,ey);
        view.handleRawGesture(sx,sy,ex,ey,160);
    }
    private static void touchSwipe(PodWidgetDeckWindowView view,float sx,float sy,float ex,float ey){
        long now=android.os.SystemClock.uptimeMillis();
        for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP}){
            float fraction=action==MotionEvent.ACTION_DOWN?0f:action==MotionEvent.ACTION_MOVE?.5f:1f;
            MotionEvent event=MotionEvent.obtain(now,now,action,sx+(ex-sx)*fraction,sy+(ey-sy)*fraction,0);
            try{view.onTouchEvent(event);}finally{event.recycle();}
        }
    }
    private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
}
