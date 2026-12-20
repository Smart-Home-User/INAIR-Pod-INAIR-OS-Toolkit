package app.inairos.toolkit;
/** Main-thread ownership; stale pages cannot stop or control another page's sensor session. */
final class UtilitiesPreviewOwnership {
    private Object owner;
    boolean acquire(Object candidate){
        if(candidate==null||(owner!=null&&owner!=candidate))return false;
        owner=candidate;return true;
    }
    boolean owns(Object candidate){return candidate!=null&&owner==candidate;}
    boolean active(){return owner!=null;}
    boolean release(Object candidate){if(!owns(candidate))return false;owner=null;return true;}
    static boolean modeAllowed(int mode){return mode==1||mode==2||mode==4||mode==PodWidgetDeckWindowView.MODE_COMPASS_GUIDE;}
    static boolean actionAllowed(int mode,int action){return mode==2&&action==PodWidgetDeckWindowView.ACTION_SENSOR_CALIBRATE
            ||mode==4&&action==PodWidgetDeckWindowView.ACTION_MAGNET_BASELINE;}
}
