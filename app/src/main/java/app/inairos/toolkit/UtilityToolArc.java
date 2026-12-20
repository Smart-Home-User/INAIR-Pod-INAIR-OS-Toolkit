package app.inairos.toolkit;

/** Shared launcher positions and contact ownership in the 416px Pod coordinate space. */
final class UtilityToolArc {
    // IDs remain the existing sensor modes; order is visual, not a sensor/protocol change.
    static final int[] ORDER={2,4,1,3};
    static final float CENTER_X=208f,CENTER_Y=232f,RADIUS=134f;
    private UtilityToolArc(){}
    static float x(int tool){return switch(tool){case 2->74f;case 4->141f;case 1->275f;case 3->342f;default->208f;};}
    static float y(int tool){return tool==1||tool==4?116f:232f;}
    static String label(int tool){return switch(tool){case 2->"Bubble Level";case 4->"Magnetometer";case 1->"Compass";case 3->"Sound Meter";default->"";};}
    static boolean launcher(int mode){return mode==0||(mode>=5&&mode<=8);}
    static int at(float x,float y){
        if(!Float.isFinite(x)||!Float.isFinite(y)||y<86f||y>304f||Math.hypot(x-208f,y-208f)>202f)return 0;
        for(int tool:ORDER){float cx=x(tool),cy=y(tool);
            if(Math.hypot(x-cx,y-cy)<=46f||(Math.abs(x-cx)<=57f&&y>=cy+34f&&y<=cy+60f))return tool;
        }
        return 0;
    }
    interface Open {void tool(int mode);default void swipe(int direction){}}
    static final class Tap {
        boolean active;
        private boolean cancelled,multiple;
        private int tool;
        private float downX,downY;
        int highlighted(){return active&&!cancelled?tool:0;}
        void cancel(){active=false;cancelled=false;multiple=false;tool=0;}
        boolean event(int action,float x,float y,Open open){
            if(action==0){cancel();tool=at(x,y);if(tool==0)return false;active=true;downX=x;downY=y;return true;}
            if(!active)return false;
            if(action==3){cancel();return true;}
            if(action==5){cancelled=true;multiple=true;}
            if(action==2||action==1){
                if(Math.hypot(x-downX,y-downY)>22f||at(x,y)!=tool)cancelled=true;
                if(action==1){
                    int selected=cancelled?0:tool;float dx=x-downX,dy=y-downY;
                    boolean swipe=Float.isFinite(x)&&Float.isFinite(y)&&!multiple
                            &&Math.abs(dx)>52f&&Math.abs(dx)>Math.abs(dy);
                    cancel();if(selected!=0)open.tool(selected);else if(swipe)open.swipe(dx<0f?1:-1);
                }
            }
            return true;
        }
    }
}
