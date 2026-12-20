package app.inairos.toolkit;

import java.util.function.IntConsumer;

/** A real initiating contact owns each Remote Controls menu action through release. */
final class RemoteControlsControl {
    private RemoteControlsControl() {}
    static int destination(int action) {
        return action==1901?1:action==1902?WidgetPages.BLUETOOTH_MOUSE:
                action==RemoteControlsLayout.OPEN_TV?WidgetPages.TV_REMOTE:
                action==1904?WidgetPages.REMOTE_CONTROLS:-1;
    }
    static final class Press {
        private boolean active,cancelled;
        private int page,action;
        private float x,y;
        boolean active(){return active;}
        int highlighted(){return active&&!cancelled?action:0;}
        void cancel(){active=false;cancelled=false;action=0;}
        boolean event(int event,int currentPage,float px,float py,IntConsumer commit){
            if(event==0){
                cancel();int hit=RemoteControlsLayout.actionAt(currentPage,px,py);
                if(hit==0)return false;
                active=true;page=currentPage;action=hit;x=px;y=py;return true;
            }
            if(!active)return false;
            if(event==3){cancel();return true;}
            if(event==5||event==6||page!=currentPage||!Float.isFinite(px)||!Float.isFinite(py)
                    ||Math.hypot(px-x,py-y)>18f||RemoteControlsLayout.actionAt(page,px,py)!=action)cancelled=true;
            if(event==1){int accepted=cancelled?0:action;cancel();if(accepted!=0)commit.accept(accepted);}
            return true;
        }
    }
}
