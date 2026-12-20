package app.inairos.toolkit;

/** Shared hit regions in the Pod's 416px logical coordinate space. */
final class MediaSourcePicker {
    static final int DECLINE=88, ALLOW=89;
    /** Opens the TV remote for the device that Media Controls shows. */
    static final int OPEN_REMOTE=1906;
    static final int CONSENT_BASE=100000000;
    static final int CONSENT_LIMIT=CONSENT_BASE+0x00ffffff;
    static boolean confirmation(int action){return action>CONSENT_BASE && action<=CONSENT_LIMIT;}
    static int consentAction(float x,float y,float dx,float dy){
        if(Math.hypot(dx,dy)>22 || y<314 || y>358 || y-dy<314 || y-dy>358)return -1;
        if(x>=80 && x<=198 && x-dx>=80 && x-dx<=198)return DECLINE;
        return x>=218 && x<=336 && x-dx>=218 && x-dx<=336 ? ALLOW : -1;
    }
    static int actionAt(boolean open,String[] state,float x,float y,float dx,float dy){
        if(!open && Math.hypot(dx,dy)<=22 && MediaWidgetLayout.remoteHit(state,x,y) && MediaWidgetLayout.remoteHit(state,x-dx,y-dy))
            return OPEN_REMOTE;
        return actionAt(open,x,y,dx,dy);
    }
    static int actionAt(boolean open,float x,float y,float dx,float dy){
        if(Math.hypot(dx,dy)<=22&&MediaWidgetLayout.refreshHit(open,x,y)
                &&MediaWidgetLayout.refreshHit(open,x-dx,y-dy))return 87;
        if(!open)return Math.hypot(dx,dy)<=22&&MediaWidgetLayout.sourceHit(x,y)
                &&MediaWidgetLayout.sourceHit(x-dx,y-dy)?80:-1;
        if(Math.abs(dy)>40&&Math.abs(dy)>Math.abs(dx))return dy<0?83:82;
        if(Math.abs(dx)>22||Math.abs(dy)>22)return -1;
        if(x>=66&&x<=350&&y>=118&&y<310)return 84+(int)((y-118)/64);
        if(y>=310&&y<=350){
            if(x>=82&&x<=173)return 82;
            if(x>=244&&x<=335)return 83;
        }
        return -1;
    }
}
