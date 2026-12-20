package app.inairos.toolkit;

import java.io.Closeable;
import java.io.IOException;
import java.util.concurrent.*;

/** One cancelable network operation, including connect/handshake and blocked reads/writes. */
final class CastRequest implements AutoCloseable {
    private static final ScheduledThreadPoolExecutor TIMER=new ScheduledThreadPoolExecutor(1);
    private static final ExecutorService CLOSER=Executors.newSingleThreadExecutor();
    static { TIMER.setRemoveOnCancelPolicy(true); }
    private final ScheduledFuture<?> timeout;
    private Closeable transport;
    private boolean closed;

    CastRequest(){this(6000);}
    CastRequest(long timeoutMs){timeout=TIMER.schedule(this::close,timeoutMs,TimeUnit.MILLISECONDS);}
    synchronized boolean closed(){return closed;}
    void attach(Closeable socket)throws IOException{
        synchronized(this){
            if(!closed&&transport==null){transport=socket;return;}
        }
        dispose(socket);
        throw new IOException("Cast request no longer active");
    }
    @Override public void close(){
        Closeable socket;
        synchronized(this){if(closed)return;closed=true;socket=transport;transport=null;}
        // Timeout may win during construction in a heavily stalled process.
        if(timeout!=null)timeout.cancel(false);
        if(socket!=null)dispose(socket);
    }
    private static void dispose(Closeable socket){
        CLOSER.execute(()->{try{socket.close();}catch(IOException ignored){}});
    }
}
