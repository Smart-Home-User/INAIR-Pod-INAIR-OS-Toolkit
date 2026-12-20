package app.inairos.toolkit;

/** Main-thread ownership of a provisional surface; never closes a pre-existing/user-owned deck. */
final class WidgetStartupLease {
    static final long WINDOW_MS=6000L;
    private int request;
    private Object owner,surface;
    private long started;
    private boolean created,committed;
    boolean begin(int request,Object owner,Object surface,boolean created,long now){
        if(request<=0||owner==null||surface==null||this.owner!=null)return false;
        this.request=request;this.owner=owner;this.surface=surface;this.created=created;committed=false;started=now;return true;
    }
    boolean matches(int request,Object owner,Object surface,long now){
        return this.owner!=null&&this.owner==owner&&this.request==request&&this.surface==surface
                &&now>=started&&now-started<WINDOW_MS;
    }
    Object rollback(){Object result=created?surface:null;clear();return result;}
    void commit(){committed=true;}
    void takeOver(){created=false;}
    Object ownerChanged(Object current){return owner!=null&&owner!=current?rollback():null;}
    Object expire(){if(!committed)return rollback();clear();return null;}
    void clear(){owner=null;surface=null;created=false;committed=false;}
    boolean pending(){return owner!=null;}
    static boolean usable(boolean ready,boolean paused,boolean view,boolean layer,boolean touch){
        return ready&&!paused&&view&&layer&&touch;
    }
}
