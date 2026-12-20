package app.inairos.toolkit;

import android.content.Context;
import android.net.Network;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

/** The steps shared by devices that Toolkit finds and saves over short requests on the local network. */
abstract class LanSetup implements TvSetup {
    interface Job { void run()throws Exception; }
    final Handler main=new Handler(Looper.getMainLooper());
    final Context app;
    final SamsungTvSetup.View view;
    private final Executor work;
    private volatile int epoch;
    private volatile YouTubeTvWire.Call active;
    private boolean closed;
    private String retry;
    LanSetup(Context c,Executor work,SamsungTvSetup.View view){app=c.getApplicationContext();this.work=work;this.view=view;}

    final boolean valid(int n){return epoch==n && AppPreferences.areRemoteCastControlsEnabled(app);}
    final int current(){return epoch;}
    /** The generation the next {@link #start} uses. */
    final int next(){return epoch+1;}
    final void start(String status,String target,Job job){start(()->view.show(status,List.of()),target,job);}
    private void start(Runnable show,String target,Job job){
        if(closed)return;
        int n=endSearch();
        retry=null;
        show.run();
        try{work.execute(()->{
            try{job.run();}
            catch(Exception failure){main.post(()->{if(valid(n)){endSearch();failed(target,failure);}});}
        });}catch(RejectedExecutionException busy){view.show("Another connection is busy. Try again.",List.of());}
    }
    /** Stops what is running, so it can't replace the page that is shown next. */
    final synchronized int endSearch(){stop();return ++epoch;}
    /** A device that answers at the last moment still has this long to say what it is. */
    private static final int LATE_MS=1500;
    interface Discover { void run(BooleanSupplier active,Consumer<String> found)throws IOException; }
    /** Reads a device that answered. It fails for any other kind, because those answer the same search. */
    interface Reader<T> { T read(Network lan,String host,YouTubeTvWire.Call call)throws Exception; }
    /** Looks for devices and offers each one as soon as it answers. */
    final <T> void find(Discover discover,Reader<T> reader,Function<List<T>,List<SamsungTvSetup.Row>> rows,String choose,
            Function<List<Exception>,String> none){
        long until=SystemClock.elapsedRealtime()+WebOsDiscovery.SETUP_MS;
        int n=next();
        List<T> found=new ArrayList<>(); // Main thread only.
        start(()->view.searching(until,List.of()),"",()->{
            Network lan=WebOsDiscovery.lan(app);
            List<Exception> refused=Collections.synchronizedList(new ArrayList<>());
            List<Thread> readers=new ArrayList<>();
            discover.run(()->valid(n),host->{
                Thread reading=new Thread(()->{
                    try(YouTubeTvWire.Call call=new YouTubeTvWire.Call(Math.min(4000,until+LATE_MS-SystemClock.elapsedRealtime()),()->valid(n))){
                        T device=reader.read(lan,host,call);
                        main.post(()->{if(valid(n)){found.add(device);view.searching(until,rows.apply(found));}});
                    }catch(Exception other){refused.add(other);}
                },"Device search");
                readers.add(reading);reading.start();
            });
            for(Thread reading:readers)reading.join(Math.max(1,until+LATE_MS-SystemClock.elapsedRealtime()));
            main.post(()->{
                if(!valid(n))return;
                endSearch();
                if(found.isEmpty())for(Exception paused:List.copyOf(refused))
                    if(paused instanceof WebOsDiscovery.SearchFailure){failed("",paused);return;}
                view.show(found.isEmpty()?none.apply(List.copyOf(refused)):choose,rows.apply(found));
            });
        });
    }
    final synchronized YouTubeTvWire.Call call(int n,int timeout){
        YouTubeTvWire.Call call=new YouTubeTvWire.Call(timeout,()->valid(n));
        if(epoch==n)active=call;
        return call;
    }
    private void stop(){
        YouTubeTvWire.Call current=active;
        if(current!=null)current.close();
    }
    private void failed(String address,Exception failure){
        if(failure instanceof WebOsDiscovery.SearchFailure network){
            if(network.stage==WebOsDiscovery.Stage.BLOCKED)retry=address;
            view.show(network.stage.title,List.of());
        }else view.show(failure instanceof RokuTv.OtherNetwork?failure.getMessage():explain(failure),List.of());
    }
    abstract String explain(Exception failure);
    @Override public void searchAgain(){search();}
    @Override public String searchAgainLabel(){return "Search again";}
    @Override public String blockedTarget(){return retry;}
    @Override public synchronized void close(){closed=true;++epoch;stop();}
}
