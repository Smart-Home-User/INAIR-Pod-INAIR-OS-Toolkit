package app.inairos.toolkit;

/** One app-process automation owner, including the separate Pod activity. No secrets. */
final class ShizukuLifecycleLease {
    private Object owner;
    private boolean abandoned;
    synchronized boolean acquire(Object candidate){
        if(candidate==null||abandoned||owner!=null&&owner!=candidate)return false;
        owner=candidate;return true;
    }
    synchronized boolean release(Object candidate){
        if(candidate==null||owner!=candidate)return false;
        if(abandoned)return false;
        owner=null;return true;
    }
    synchronized boolean abandon(Object candidate){
        if(candidate==null||owner!=candidate||abandoned)return false;
        abandoned=true;return true;
    }
    synchronized boolean expireAbandoned(Object candidate){
        if(candidate==null||owner!=candidate||!abandoned)return false;
        owner=null;abandoned=false;return true;
    }
    synchronized boolean heldByOther(Object candidate){return owner!=null&&(owner!=candidate||abandoned);}
    synchronized boolean isOwner(Object candidate){return candidate!=null&&owner==candidate&&!abandoned;}
}
