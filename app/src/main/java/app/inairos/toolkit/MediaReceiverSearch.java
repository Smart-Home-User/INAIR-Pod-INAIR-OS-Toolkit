package app.inairos.toolkit;

import android.content.Context;
import android.net.nsd.*;
import android.os.*;
import java.io.IOException;
import java.util.*;

/** One foreground setup search. Found addresses are hints until the user selects one. */
final class MediaReceiverSearch implements AutoCloseable {
    record Found(String label,ManualMediaAddress address){}
    /** An empty status means that the search goes on, with the receivers found so far. */
    interface Listener {void found(List<Found> found,String status);}
    private final Context app;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Listener listener;
    private final Map<String,Found> found=new LinkedHashMap<>();
    private final ArrayDeque<NsdServiceInfo> queue=new ArrayDeque<>();
    private NsdManager nsd;
    private NsdManager.DiscoveryListener discovery;
    private YouTubeTvWire.Call samsung;
    private boolean resolving;
    private volatile boolean closed;
    private static final int SAMSUNG_PASS_MS=9000;
    final long until=SystemClock.elapsedRealtime()+WebOsDiscovery.SETUP_MS;
    private final Runnable deadline=()->finish("Search finished");
    MediaReceiverSearch(Context app,Listener listener){this.app=app;this.listener=listener;}
    private static final java.util.concurrent.Executor WORK = new java.util.concurrent.ThreadPoolExecutor(
            0,2,10,java.util.concurrent.TimeUnit.SECONDS,new java.util.concurrent.SynchronousQueue<>());
    void start(ManualMediaAddress.Kind kind){start(kind,WORK);}
    void start(ManualMediaAddress.Kind kind,java.util.concurrent.Executor executor){
        try{
            WebOsDiscovery.lan(app);
            if(kind==ManualMediaAddress.Kind.SAMSUNG){
                executor.execute(this::findSamsung);
                return;
            }
            nsd=app.getSystemService(NsdManager.class);
            discovery=new NsdManager.DiscoveryListener(){
                public void onDiscoveryStarted(String type){}
                public void onDiscoveryStopped(String type){}
                public void onStopDiscoveryFailed(String type,int error){}
                public void onStartDiscoveryFailed(String type,int error){main.post(()->finish("Couldn’t start search"));}
                public void onServiceLost(NsdServiceInfo info){main.post(()->{
                    if(!closed){queue.removeIf(queued->Objects.equals(queued.getServiceName(),info.getServiceName()));
                        live.remove(info.getServiceName());if(found.remove(info.getServiceName())!=null)report();}
                });}
                public void onServiceFound(NsdServiceInfo info){main.post(()->{
                    String name=info.getServiceName();
                    if(closed || name==null || name.length()>256 || live.size()>=12 || live.putIfAbsent(name,info)!=null)return;
                    queue.add(info);resolve();
                });}
            };
            nsd.discoverServices(NetworkCastMedia.CAST_SERVICE,NsdManager.PROTOCOL_DNS_SD,discovery);
            main.postDelayed(deadline,WebOsDiscovery.SETUP_MS);
        }catch(WebOsDiscovery.SearchFailure error){finish(error.stage.title);}
        catch(IOException|RuntimeException unavailable){finish("Couldn’t start search");}
    }
    /** Asks again until the time is up, because a TV only answers while YouTube is open. */
    private void findSamsung(){
        String status="Search interrupted";
        for(long left=WebOsDiscovery.SETUP_MS;left>3000 && !closed;left=until-SystemClock.elapsedRealtime()){
            try(YouTubeTvWire.Call call=new YouTubeTvWire.Call(Math.min(left,SAMSUNG_PASS_MS),
                    ()->!closed && AppPreferences.areRemoteCastControlsEnabled(app))){
                samsung=call;
                YouTubeTvWire.discover(call,null,device->main.post(()->{
                    if(closed || found.containsKey(device.host))return;
                    try{found.put(device.host,new Found(device.host,ManualMediaAddress.parse(ManualMediaAddress.Kind.SAMSUNG,device.host,"1900","")));}
                    catch(IOException unusable){return;}
                    report();
                }));
                status="Search finished";
            }catch(IOException unavailable){SystemClock.sleep(1000);}
        }
        String result=status;
        main.post(()->finish(result));
    }
    private void report(){listener.found(List.copyOf(found.values()),"");}
    private final Map<String,NsdServiceInfo> live=new HashMap<>();
    private void resolve(){
        if(closed||resolving||queue.isEmpty())return;
        NsdServiceInfo service=queue.remove();
        resolving=true;
        try{
            nsd.resolveService(service,new NsdManager.ResolveListener(){
                public void onResolveFailed(NsdServiceInfo info,int error){main.post(()->resolved(service,null));}
                public void onServiceResolved(NsdServiceInfo info){main.post(()->resolved(service,info));}
            });
        }catch(RuntimeException unavailable){resolved(service,null);}
    }
    private void resolved(NsdServiceInfo service,NsdServiceInfo info){
        if(closed)return;
        resolving=false;
        if(live.get(service.getServiceName())==service && info!=null && info.getHost()!=null){
            try{
                ManualMediaAddress address=ManualMediaAddress.parse(ManualMediaAddress.Kind.CAST,
                        info.getHost().getHostAddress(),Integer.toString(info.getPort()),"");
                found.put(service.getServiceName(),new Found(address.host(),address));
                report();
            }catch(IOException ignored){/* An advertised address must pass the same checks as manual entry. */}
        }
        resolve();
    }
    private void finish(String status){
        if(closed)return;
        List<Found> results=List.copyOf(found.values());close();listener.found(results,status);
    }
    @Override public void close(){
        if(closed)return;
        closed=true;main.removeCallbacks(deadline);
        if(discovery!=null)try{nsd.stopServiceDiscovery(discovery);}catch(RuntimeException ignored){}
        if(samsung!=null)samsung.close();
        live.clear();queue.clear();found.clear();
    }
}
