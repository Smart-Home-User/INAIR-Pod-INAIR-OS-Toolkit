package app.inairos.toolkit;

/** Transient surface-result receipt. Queue acceptance and generic visibility are not success. */
final class WidgetRestoreReceipt {
    static final int UPDATE=1, BOOT=2, STANDARD=3;
    static final int OPENED=1, ALREADY_VISIBLE=2, REJECTED=3, FAILED=4;
    static final long RESULT_WINDOW_MS=6000L;
    private int request, origin, page;
    private Object connection;
    private long started;
    void begin(int request,int origin,int page,Object connection,long now){
        this.request=request;this.origin=origin;this.page=page;this.connection=connection;started=now;
    }
    boolean consume(int request,int origin,int page,int result,Object connection,long now){
        if(this.connection==null||this.connection!=connection||this.request!=request||this.origin!=origin
                ||this.page!=page||now<started||now-started>=RESULT_WINDOW_MS
                ||result<OPENED||result>FAILED)return false;
        clear();return true;
    }
    void clear(){connection=null;}
    static boolean originValid(int origin){return origin==UPDATE||origin==BOOT||origin==STANDARD;}
    static boolean surfaceConfirmed(boolean view,boolean layer,boolean touch,int wanted,int shown){
        return view&&layer&&touch&&wanted==shown;
    }
}
