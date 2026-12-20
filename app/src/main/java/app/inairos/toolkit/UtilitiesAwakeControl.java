package app.inairos.toolkit;

/** Utilities menu-only contact ownership; no power, preferences or native input operations. */
final class UtilitiesAwakeControl {
    // 35-37 belong to the Clock page Wi-Fi/Cast shortcuts (ClockShortcuts).
    static final int ACTION=38;
    static final String LABEL="Keep screen awake in Utilities";
    static final float CENTER_Y=(291f+SketchNavigation.Y-SketchNavigation.CHEVRON_HALF_HEIGHT)*.5f,TEXT_SIZE=13f;
    private UtilitiesAwakeControl(){}
    static int pointerAction(int action,int pointers){return action==3?3:pointers>1?5:action;}
    static boolean at(int page,int mode,float x,float y){
        return page==3&&UtilityToolArc.launcher(mode)&&Float.isFinite(x)&&Float.isFinite(y)
                &&x>=86f&&x<=330f&&y>=323f&&y<364f;
    }
    static final class Press {
        boolean active;private boolean cancelled;private int mode;private float x,y;
        void cancel(){active=false;cancelled=false;}
        boolean event(int action,int page,int currentMode,float px,float py,Runnable toggle){
            if(action==0){cancel();if(!at(page,currentMode,px,py))return false;active=true;mode=currentMode;x=px;y=py;return true;}
            if(!active)return false;
            if(action==3){cancel();return true;}
            if(action==5||action==6||mode!=currentMode||!at(page,currentMode,px,py)||Math.hypot(px-x,py-y)>18f)cancelled=true;
            if(action==1){boolean commit=!cancelled;cancel();if(commit)toggle.run();}
            return true;
        }
    }
}
