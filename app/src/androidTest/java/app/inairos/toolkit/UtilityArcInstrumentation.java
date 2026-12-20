package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.MotionEvent;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicReference;

/** Synthetic utility taps, not sensor activation; no activities or personal settings. */
public final class UtilityArcInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        AtomicReference<Throwable> failure=new AtomicReference<>();
        runOnMainSync(()->{try{verify();}catch(Throwable error){failure.set(error);}});
        Bundle result=new Bundle();result.putString("result",failure.get()==null
                ?"PASS: arc icons/labels, single-tap raw/window opening, no replay, back, footer, cancelled and two-finger contact isolation"
                :"FAIL: "+failure.get());finish(failure.get()==null?-1:0,result);
    }
    private void verify()throws Exception{
        Context fixture=new ContextWrapper(getTargetContext()){
            @Override public SharedPreferences getSharedPreferences(String name,int mode){return getBaseContext().getSharedPreferences("utility_arc_fixture",mode);}
        };
        fixture.getSharedPreferences("",0).edit().clear().commit();
        ArrayList<Integer> actions=new ArrayList<>();int[] exits={0};
        PodWidgetDeckWindowView view=new PodWidgetDeckWindowView(fixture,new PodWidgetDeckWindowView.Host(){
            public void onExit(){exits[0]++;}public void onMediaAction(String token,int a){}public void onVolume(int d){}
            public void onWidgetAction(int a){actions.add(a);}public void onHaptic(){}
            public void onPageChanged(){}public void onVisualChanged(){}
            public void onSketchSettingsChanged(int b,int e,int c,int bg,int m,boolean eraser){}
        });
        view.layout(0,0,416,416);view.setShakeClearEnabled(false);view.setEnabledPages(new int[]{3,4});view.showPage(3);
        Field mode=view.getClass().getDeclaredField("sensorToolMode");mode.setAccessible(true);
        try{
            for(int tool:UtilityToolArc.ORDER){
                int expected=switch(tool){case 2->PodWidgetDeckWindowView.ACTION_SENSOR_OPEN_LEVEL;
                    case 4->PodWidgetDeckWindowView.ACTION_SENSOR_OPEN_MAGNET;
                    case 1->PodWidgetDeckWindowView.ACTION_SENSOR_OPEN_COMPASS;
                    default->PodWidgetDeckWindowView.ACTION_SENSOR_OPEN_SOUND;};
                float x=UtilityToolArc.x(tool),y=UtilityToolArc.y(tool);
                for(float offset:new float[]{0,50}){
                    view.setToolModes(0,0);actions.clear();event(view,0,x,y+offset);event(view,1,x,y+offset);
                    check(actions.size()==1&&actions.get(0)==expected&&mode.getInt(view)==tool,"Window icon/label opens the correct tool once");
                    event(view,0,96,54);event(view,1,96,54);
                    check(mode.getInt(view)==0&&actions.get(actions.size()-1)==PodWidgetDeckWindowView.ACTION_SENSOR_BACK,"Back returns to arc");
                    actions.clear();view.handleRawPointer(0,x,y+offset);view.handleRawHold(x,y+offset,800);
                    view.handleRawPointer(1,x,y+offset);view.handleRawGesture(x,y+offset,x,y+offset,80);
                    check(actions.size()==1&&actions.get(0)==expected&&mode.getInt(view)==tool,"Raw contact opens once without replay into details");
                }
                view.setToolModes(0,0);actions.clear();event(view,0,x,y);event(view,5,x,y);event(view,1,x,y);
                check(actions.isEmpty()&&mode.getInt(view)==0,"Second finger does not open");
                view.handleRawPointer(0,x,y);view.handleRawPointer(3,x,y);view.handleRawGesture(x,y,x,y,80);
                check(actions.isEmpty(),"Cancelled raw contact does not replay");
                event(view,0,x,y);event(view,2,x+30,y);event(view,2,x,y);event(view,1,x,y);
                check(actions.isEmpty(),"Excursion and return is not a tool tap");
                view.handleRawPointer(0,x,y);view.handleRawPointer(2,242,400);view.handleRawPointer(1,242,400);
                view.handleRawGesture(x,y,242,400,80);
                check(actions.isEmpty()&&view.getPage()==3,"Tool cannot become page navigation");
            }
            view.setToolModes(0,0);actions.clear();event(view,0,208,240);event(view,1,208,240);
            check(actions.isEmpty(),"Centred accuracy warning is informational");
            for(int tool:new int[]{3,4}){
                view.setToolModes(0,tool);actions.clear();
                event(view,0,208,205);event(view,1,208,205);
                check(actions.size()==1&&actions.get(0)==PodWidgetDeckWindowView.ACTION_METER_PAUSE_TOGGLE,"Meter readout retains pause target");
                // Sound Meter buttons moved below the arc (y 318-350) with the settings gear between them.
                // The Magnetometer uses the same row (baseline left, gear, alert right).
                float buttonX=122, buttonY=334;
                actions.clear();event(view,0,buttonX,buttonY);event(view,1,buttonX,buttonY);
                check(actions.size()==1&&actions.get(0)==(tool==3?PodWidgetDeckWindowView.ACTION_SOUND_RESET:PodWidgetDeckWindowView.ACTION_MAGNET_BASELINE),"Meter reset/baseline remains aligned with artwork");
                actions.clear();event(view,0,buttonX,buttonY);event(view,3,buttonX,buttonY);
                check(actions.isEmpty(),"Cancelled meter button contact cannot activate");
                if(tool==3){
                    actions.clear();event(view,0,294,334);event(view,1,294,334);
                    check(actions.size()==1&&actions.get(0)==PodWidgetDeckWindowView.ACTION_SOUND_WEIGHTING,"Sound weighting button aligned with its artwork");
                    actions.clear();event(view,0,183,334);event(view,1,183,334);
                    check(actions.isEmpty(),"Gap between Reset range and the gear does nothing");
                    actions.clear();event(view,0,272,300);event(view,1,272,300);
                    check(actions.isEmpty(),"Arc end above Weighting is not a hidden Fix access target");
                    actions.clear();event(view,0,208,334);event(view,1,208,334);
                    check(actions.size()==1&&actions.get(0)==SoundMeterLayout.ACTION_SETTINGS,"Gear opens Meter Settings");
                    view.setToolModes(0,tool);
                }else{
                    actions.clear();event(view,0,294,334);event(view,1,294,334);
                    check(actions.size()==1&&actions.get(0)==MagnetLayout.ACTION_ALERT_TOGGLE,"Magnetometer alert button aligned with its artwork");
                    actions.clear();event(view,0,208,334);event(view,1,208,334);
                    check(actions.size()==1&&actions.get(0)==MagnetLayout.ACTION_SETTINGS,"Gear opens Magnetometer Settings");
                    view.setToolModes(0,tool);
                }
            }
            view.setToolModes(0,0);
            view.handleRawPointer(0,275,116);view.handleRawPointer(2,175,116);view.handleRawPointer(1,175,116);
            view.handleRawGesture(275,116,175,116,80);
            check(view.getPage()==4&&actions.isEmpty(),"Horizontal swipe over icons navigates once, never opens a tool");
            view.showPage(3);view.setToolModes(0,0);
            view.handleRawPointer(0,242,400);view.handleRawPointer(1,242,400);view.handleRawGesture(242,400,242,400,80);
            check(view.getPage()==4,"Footer still moves to the next enabled page");
            view.showPage(3);view.setToolModes(0,0);event(view,0,320,54);event(view,1,320,54);
            check(exits[0]==1,"Exit stays accessible");
            Bitmap frame=PodWidgetDeckActivity.renderPageBitmap(fixture,new String[0],"",PodWidgetDeckActivity.DeckState.empty(),3);
            try(FileOutputStream out=new FileOutputStream(new File(getTargetContext().getExternalCacheDir(),"utility-arc316.png"))){
                check(frame.compress(Bitmap.CompressFormat.PNG,100,out),"Artwork export");
            }finally{frame.recycle();}
        }finally{view.release();fixture.getSharedPreferences("",0).edit().clear().commit();}
    }
    private static void event(PodWidgetDeckWindowView v,int action,float x,float y){long now=SystemClock.uptimeMillis();
        MotionEvent e=MotionEvent.obtain(now,now,action,x,y,0);try{v.onTouchEvent(e);}finally{e.recycle();}}
    private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
}
