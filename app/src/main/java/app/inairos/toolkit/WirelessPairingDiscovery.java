package app.inairos.toolkit;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.net.InetAddress;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

/** Resolves only the current native pairing session, in the real app process. */
final class WirelessPairingDiscovery implements PodDebuggingController.Discovery {
    static final String TYPE="_adb-tls-pairing._tcp.";
    private final NsdManager manager;
    private final Context context;
    private Set<String> localAddresses=new HashSet<>();
    private final Handler main=new Handler(Looper.getMainLooper());
    private NsdManager.DiscoveryListener discovery;
    private NsdManager.ResolveListener resolution;
    private final ArrayDeque<NsdServiceInfo> queue=new ArrayDeque<>();
    private final HashSet<String> queued=new HashSet<>();
    private int generation;
    private String service="",ip="";
    private boolean seen;
    private PodDebuggingController.PairEvents events;
    private Consumer<String> idleResult;
    private final Runnable idleTimeout=()->finishIdle(resolution==null&&queue.isEmpty()?"":"Pairing check incomplete · try again");
    private final Runnable discoveryTimeout=()->finishIdle("Pairing check unavailable · try again");
    @Override public void checkIdle(String address,Consumer<String> result){
        stop();ip=address;localAddresses=WirelessDebuggingNetwork.localAddresses(context);localAddresses.add(WirelessDebuggingNetwork.normal(ip));idleResult=result;
        if(manager==null||ip.isEmpty()){finishIdle("Wi-Fi address unavailable");return;}
        beginDiscovery(generation);
    }
    WirelessPairingDiscovery(Context context){this.context=context;manager=context.getSystemService(NsdManager.class);}
    @Override public void start(String serviceName,String address,PodDebuggingController.PairEvents target){
        stop();service=serviceName;ip=address;localAddresses=WirelessDebuggingNetwork.localAddresses(context);localAddresses.add(WirelessDebuggingNetwork.normal(ip));events=target;int epoch=generation;
        if(manager==null||!service.startsWith("inair-pair-")||ip.isEmpty()){main.post(()->{if(epoch==generation)target.failure();});return;}
        beginDiscovery(epoch);
    }
    private void beginDiscovery(int epoch){
        discovery=new NsdManager.DiscoveryListener(){
            public void onDiscoveryStarted(String type){main.post(()->{if(epoch==generation&&idleResult!=null){main.removeCallbacks(idleTimeout);main.postDelayed(idleTimeout,1800);}});}
            public void onDiscoveryStopped(String type){}
            public void onStartDiscoveryFailed(String type,int error){main.post(()->{if(epoch==generation)failed();});}
            public void onStopDiscoveryFailed(String type,int error){}
            public void onServiceFound(NsdServiceInfo info){main.post(()->{
                if(epoch!=generation||info==null||!TYPE.equals(normalType(info.getServiceType())))return;
                String name=info.getServiceName();if(name==null||queued.contains(name))return;
                if(queued.size()>=32){if(idleResult!=null)finishIdle("Pairing check incomplete · try again");return;}
                queued.add(name);if(service.equals(name))queue.addFirst(info);else queue.addLast(info);resolve(epoch);
            });}
            public void onServiceLost(NsdServiceInfo info){main.post(()->{
                if(epoch!=generation||info==null)return;
                queued.remove(info.getServiceName());queue.removeIf(item->item.getServiceName().equals(info.getServiceName()));
                if(seen&&service.equals(info.getServiceName())&&events!=null)events.lost();
            });}
        };
        try{manager.discoverServices(TYPE,NsdManager.PROTOCOL_DNS_SD,discovery);}catch(RuntimeException denied){failed();}
        // Covers a platform that never returns onDiscoveryStarted, too.
        if(idleResult!=null)main.postDelayed(discoveryTimeout,5000);
    }
    private void resolve(int epoch){
        if(epoch!=generation||resolution!=null||queue.isEmpty())return;
        NsdServiceInfo info=queue.removeFirst();
        NsdManager.ResolveListener listener=new NsdManager.ResolveListener(){
            public void onResolveFailed(NsdServiceInfo value,int error){main.post(()->{
                if(epoch!=generation||resolution!=this)return;resolution=null;queued.remove(info.getServiceName());
                if(idleResult!=null)finishIdle("Pairing check incomplete · try again");
                else if(service.equals(info.getServiceName()))failed();else resolve(epoch);
            });}
            public void onServiceResolved(NsdServiceInfo value){main.post(()->{
                if(epoch!=generation||resolution!=this)return;resolution=null;
                if(value==null||value.getHost()==null&&Build.VERSION.SDK_INT<34){if(idleResult!=null){finishIdle("Pairing check incomplete · try again");return;}}
                if(value!=null&&local(value)&&value.getPort()>0&&value.getPort()<=65535){
                    if(idleResult!=null){if(!toolkit(value.getServiceName())){finishIdle("Another pairing is open · close it first");return;}}
                    else if(service.equals(value.getServiceName())){seen=true;events.port(value.getPort());}
                    else if(seen&&!toolkit(value.getServiceName())){events.replaced();return;}
                }
                resolve(epoch);
            });}
        };
        resolution=listener;
        try{manager.resolveService(info,listener);}catch(RuntimeException failure){resolution=null;queued.remove(info.getServiceName());
            if(idleResult!=null)finishIdle("Pairing check incomplete · try again");
            else if(service.equals(info.getServiceName()))failed();else resolve(epoch);}
    }
    // mDNS can keep resolving a Toolkit announcement after its pairing closed. Those are our own:
    // the helper still refuses a new PAIR while it owns a live session, so only other apps block.
    static boolean toolkit(String name){return name!=null&&name.startsWith("inair-pair-");}
    private boolean local(NsdServiceInfo info){
        if(Build.VERSION.SDK_INT>=34)for(InetAddress address:info.getHostAddresses())if(localAddresses.contains(WirelessDebuggingNetwork.normal(address.getHostAddress())))return true;
        InetAddress host=info.getHost();return host!=null&&localAddresses.contains(WirelessDebuggingNetwork.normal(host.getHostAddress()));
    }
    static String normalType(String value){return value!=null&&!value.endsWith(".")?value+".":value;}
    private void finishIdle(String issue){Consumer<String> result=idleResult;if(result==null)return;stop();result.accept(issue);}
    private void failed(){if(idleResult!=null){finishIdle("Pairing check unavailable · try again");return;}
        PodDebuggingController.PairEvents target=events;stop();if(target!=null)target.failure();}
    @Override public void stop(){
        generation++;main.removeCallbacks(idleTimeout);main.removeCallbacks(discoveryTimeout);idleResult=null;events=null;seen=false;service="";ip="";localAddresses.clear();queue.clear();queued.clear();
        NsdManager.DiscoveryListener old=discovery;discovery=null;
        NsdManager.ResolveListener pending=resolution;resolution=null;
        if(manager!=null&&old!=null)try{manager.stopServiceDiscovery(old);}catch(RuntimeException ignored){}
        if(manager!=null&&pending!=null&&Build.VERSION.SDK_INT>=34)try{manager.stopServiceResolution(pending);}catch(RuntimeException ignored){}
    }
}
