package app.inairos.toolkit;

/** Memory-only proof of output lost while the owning app was absent. Never a boot receipt. */
final class WidgetMissedDisconnectReceipt {
    static final long OWNER_WINDOW_MS=30_000;
    private boolean connected;
    private long lostAt=-1,missingAt=-1,sequence,request,replyUntil;
    synchronized void connected(){clear();connected=true;}
    synchronized void ownerLost(long now){
        if(lostAt>=0){clear();return;} // Another loss cannot renew an existing recovery.
        if(connected&&now>=0){lostAt=now;connected=false;}
    }
    synchronized boolean candidate(){return lostAt>=0;}
    /** Unknown output/power, Stop, custom input, lock, or expiry fail closed. */
    synchronized boolean reconcile(Boolean external,boolean eligible,long now){
        if(!eligible||external==null||!fresh(now)||request!=0&&now>=replyUntil){clear();return false;}
        if(external){
            if(missingAt>=0)clear(); // Reconnection consumes the missed edge.
            return false;
        }
        if(missingAt<0)missingAt=now;
        return true;
    }
    synchronized boolean pending(long now){return missingAt>=0&&fresh(now);}
    synchronized long request(long now){
        if(!pending(now)||request!=0||now-missingAt<WidgetDisconnectPolicy.SETTLE_MS)return 0;
        request=++sequence;if(request==0)request=++sequence;
        replyUntil=Math.min(lostAt+OWNER_WINDOW_MS,now+WidgetDisconnectPolicy.WINDOW_MS);
        return request;
    }
    synchronized long deadline(){return replyUntil;}
    synchronized boolean accepts(long id,long until,long now){
        return id>0&&id==request&&until==replyUntil&&now<replyUntil&&pending(now);
    }
    synchronized boolean consume(long id,long until,long now){
        if(!accepts(id,until,now))return false;clear();return true;
    }
    synchronized void clear(){connected=false;lostAt=-1;missingAt=-1;request=0;replyUntil=0;}
    private boolean fresh(long now){return lostAt>=0&&now>=lostAt&&now-lostAt<OWNER_WINDOW_MS;}
}
