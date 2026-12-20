package app.inairos.toolkit;

/** A save result belongs to one capture in one visible deck session, not the next reopened deck. */
final class WidgetScreenshotReceipt {
    private int sequence;
    private boolean awaiting;
    private boolean deferred, deferredSaved;
    private int deferredMode=WidgetScreenshotFeedback.TEXT;
    private long since;
    record Result(boolean saved,int mode) {}
    private void clearDeferred(){deferred=false;deferredSaved=false;deferredMode=WidgetScreenshotFeedback.TEXT;}
    synchronized int begin(long now){awaiting=true;clearDeferred();since=now;return ++sequence;}
    synchronized boolean current(int id){return awaiting&&sequence==id;}
    synchronized boolean accept(int id,long now){
        if(!current(id)||deferred)return false;
        if(now<since||now-since>10000L){awaiting=false;clearDeferred();return false;}
        awaiting=false;clearDeferred();return true;
    }
    synchronized boolean defer(int id,boolean saved,long now){
        return defer(id,saved,WidgetScreenshotFeedback.TEXT,now);
    }
    synchronized boolean defer(int id,boolean saved,int mode,long now){
        if(!current(id)||deferred)return false;
        if(now<since||now-since>10000L){awaiting=false;clearDeferred();return false;}
        deferred=true;deferredSaved=saved;
        deferredMode=saved?WidgetScreenshotFeedback.normalize(mode):WidgetScreenshotFeedback.TEXT;
        return true;
    }
    /** One bounded result, still subject to the original session and expiry. */
    synchronized int takeDeferred(long now){
        Result result=takeDeferredResult(now);
        return result==null?0:result.saved()?1:-1;
    }
    synchronized Result takeDeferredResult(long now){
        if(!deferred)return null;
        Result result=new Result(deferredSaved,deferredMode);clearDeferred();
        return accept(sequence,now)?result:null;
    }
    synchronized void invalidate(){sequence++;awaiting=false;clearDeferred();}
}
