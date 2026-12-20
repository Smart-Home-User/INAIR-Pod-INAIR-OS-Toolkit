package app.inairos.toolkit;

import android.content.Context;
import android.media.session.PlaybackState;
import android.net.nsd.*;
import android.os.*;
import android.util.Base64;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;

/** Saved identities are per-TV Android Keystore keys; this file stores only public metadata. */
final class TvRemoteDevices {
    /** Android TV Remote Service's usual port. */
    static final int REMOTE_PORT=6466;
    static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static final ExecutorService CONNECTION=Executors.newSingleThreadExecutor();
    private static final ExecutorService COMMANDS=Executors.newSingleThreadExecutor();
    private static final Object RETRY=new Object();
    private static long addressRevision;
    private static final java.util.concurrent.atomic.AtomicInteger connectionEpoch=new java.util.concurrent.atomic.AtomicInteger(-1);
    private static final java.util.concurrent.atomic.AtomicBoolean sending=new java.util.concurrent.atomic.AtomicBoolean();
    private static Context context;
    static final class Device {
        final String id,name,host,alias,pin,service;
        final int port;
        Device(String id,String name,String host,int port,String alias,String pin,String service){this.id=id;this.name=name;this.host=host;this.port=port;this.alias=alias;this.pin=pin;this.service=service;}
        String key(){return "tv:"+id;}
    }
    static final class Found {
        final String service,name,host;final int port;
        Found(String service,String name,String host,int port){this.service=service;this.name=name;this.host=host;this.port=port;}
    }
    private static final Map<String,Device> saved=new LinkedHashMap<>();
    private static final Map<String,Found> nearby=new LinkedHashMap<>();
    private static final List<Runnable> listeners=new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final Set<String> owners=new HashSet<>();
    private static final ArrayDeque<NsdServiceInfo> resolveQueue=new ArrayDeque<>();
    private static NsdManager nsd;private static NsdManager.DiscoveryListener discovery;
    private static boolean resolving;private static int discoveryGeneration;
    private static volatile boolean discoveryFailed;
    static boolean discoveryFailed(){return discoveryFailed;}
    private static volatile int generation;
    private static volatile boolean visible;
    private static volatile String selection="",status="Select a paired TV";
    private static volatile TvRemoteWire wire;
    private static volatile boolean ready;
    static synchronized void init(Context c){
        if(context!=null)return;context=c.getApplicationContext();
        try{JSONArray array=new JSONArray(context.getSharedPreferences("paired_tv_devices",0).getString("devices","[]"));
            for(int i=0;i<Math.min(16,array.length());i++){JSONObject o=array.getJSONObject(i);
                Device d=new Device(o.getString("id"),o.getString("name"),o.getString("host"),o.getInt("port"),o.getString("alias"),o.getString("pin"),o.optString("service"));saved.put(d.key(),d);}
        }catch(Exception ignored){/* Never silently recreate keys or trust a replacement TV. */}
    }
    /** The TV's current address, if it has been found on this network. */
    static synchronized String host(Device d){
        Found located=nearby.get(d.service);
        return located==null?d.host:located.host;
    }
    static synchronized List<Device> devices(){return new ArrayList<>(saved.values());}
    static synchronized boolean ownsIdentity(String alias){
        if(alias==null)return false;
        for(Device device:saved.values())if(alias.equals(device.alias))return true;
        return false;
    }
    static synchronized List<String> keys(){return new ArrayList<>(saved.keySet());}
    static synchronized Device device(String key){return saved.get(key);}
    static synchronized List<Found> found(){return new ArrayList<>(nearby.values());}
    static void listen(Runnable r){listeners.add(r);}
    static void unlisten(Runnable r){listeners.remove(r);}
    private static void changed(){MAIN.post(()->{for(Runnable r:listeners)r.run();RemoteCastNotificationService.notifyStatusChanged();});}
    private static boolean store(Map<String,Device> values){
        try{JSONArray out=new JSONArray();for(Device d:values.values())out.put(new JSONObject().put("id",d.id).put("name",d.name).put("host",d.host).put("port",d.port).put("alias",d.alias).put("pin",d.pin).put("service",d.service));
            return context.getSharedPreferences("paired_tv_devices",0).edit().putString("devices",out.toString()).commit();
        }catch(Exception e){return false;}
    }
    static synchronized void save(Device d)throws java.io.IOException{
        if(saved.size()>=16&&!saved.containsKey(d.key()))throw new java.io.IOException("Remove a saved TV before adding another (limit 16)");
        Map<String,Device> copy=new LinkedHashMap<>(saved);copy.put(d.key(),d);
        if(!store(copy))throw new java.io.IOException("Could not save pairing");saved.clear();saved.putAll(copy);changed();
    }
    static synchronized boolean alreadyPaired(Found target) {
        return saved.values().stream().anyMatch(device ->
                device.host.equals(target.host) && device.port == target.port
                || !target.service.isEmpty() && target.service.equals(device.service));
    }
    static synchronized void saveNewPairing(Device device) throws java.io.IOException {
        if (alreadyPaired(new Found(device.service, device.name, device.host, device.port)))
            throw new java.io.IOException("Device is already paired");
        save(device);
    }
    static synchronized void rename(String key,String name)throws java.io.IOException{
        Device d=saved.get(key);if(d==null)return;
        String clean=name.trim();if(clean.isEmpty()||clean.length()>40)throw new java.io.IOException("Use a name between 1 and 40 characters");
        save(new Device(d.id,clean,d.host,d.port,d.alias,d.pin,d.service));
    }
    static synchronized void replacePairing(Device previous,Device replacement)throws java.io.IOException{
        Device current=saved.get(previous.key());
        if(current==null||!current.alias.equals(previous.alias)||!replacement.id.equals(previous.id))
            throw new java.io.IOException("Saved device changed; reopen pairing");
        // Commit the new identity before deleting the old one. Failure leaves the old record intact.
        save(new Device(current.id,current.name,replacement.host,replacement.port,
                replacement.alias,replacement.pin,replacement.service));
        if(!current.alias.equals(replacement.alias))TvRemoteWire.deleteIdentity(current.alias);
        if(current.key().equals(selection))restart();
    }
    static synchronized void forget(String key)throws java.io.IOException{
        Device d=saved.get(key);if(d==null)return;Map<String,Device> copy=new LinkedHashMap<>(saved);copy.remove(key);
        if(!store(copy))throw new java.io.IOException("Could not forget TV");saved.remove(key);TvRemoteWire.deleteIdentity(d.alias);
        if(key.equals(selection)){generation++;ready=false;TvRemoteWire current=wire;if(current!=null)current.close();wire=null;status="TV forgotten";}
        synchronized(RETRY){RETRY.notifyAll();}changed();
    }
    static void discovery(Context c,String owner,boolean enabled){
        init(c);if(Looper.myLooper()!=Looper.getMainLooper()){MAIN.post(()->discovery(c,owner,enabled));return;}
        if(enabled)owners.add(owner);else owners.remove(owner);
        if(owners.isEmpty()){
            ++discoveryGeneration;resolveQueue.clear();resolving=false;
            if(discovery!=null)try{nsd.stopServiceDiscovery(discovery);}catch(RuntimeException ignored){}
            discovery=null;synchronized(TvRemoteDevices.class){nearby.clear();}return;
        }
        if(discovery!=null)return;
        int epoch=++discoveryGeneration;discoveryFailed=false;nsd=context.getSystemService(NsdManager.class);
        discovery=new NsdManager.DiscoveryListener(){
            public void onDiscoveryStarted(String s){}
            public void onDiscoveryStopped(String s){}
            public void onStartDiscoveryFailed(String s,int error){MAIN.post(()->{
                if(epoch!=discoveryGeneration)return;discoveryFailed=true;discovery=null;changed();
            });}
            public void onStopDiscoveryFailed(String s,int error){}
            public void onServiceFound(NsdServiceInfo info){MAIN.post(()->{
                if(epoch!=discoveryGeneration||resolveQueue.size()>=32)return;resolveQueue.add(info);resolve(epoch);
            });}
            public void onServiceLost(NsdServiceInfo info){MAIN.post(()->{if(epoch!=discoveryGeneration)return;synchronized(TvRemoteDevices.class){nearby.remove(info.getServiceName());}changed();});}
        };
        try{nsd.discoverServices("_androidtvremote2._tcp.",NsdManager.PROTOCOL_DNS_SD,discovery);}catch(RuntimeException e){discoveryFailed=true;discovery=null;changed();}
    }
    private static void resolve(int epoch){
        if(resolving||resolveQueue.isEmpty()||epoch!=discoveryGeneration)return;
        resolving=true;NsdServiceInfo info=resolveQueue.remove();
        try{nsd.resolveService(info,new NsdManager.ResolveListener(){
            public void onResolveFailed(NsdServiceInfo i,int error){done(null);}
            public void onServiceResolved(NsdServiceInfo i){done(i);}
            void done(NsdServiceInfo info){MAIN.post(()->{
                if(epoch!=discoveryGeneration)return;resolving=false;
                if(info!=null&&info.getHost()!=null&&info.getPort()>0&&info.getPort()<65535){
                    byte[] fn=info.getAttributes().get("fn");String name=fn==null?info.getServiceName():new String(fn,java.nio.charset.StandardCharsets.UTF_8);
                    boolean addressChanged=false;
                    synchronized(TvRemoteDevices.class){
                        Found previous=nearby.get(info.getServiceName());
                        if(previous!=null||nearby.size()<32){
                            String host=info.getHost().getHostAddress();
                            addressChanged=previous==null||!host.equals(previous.host)||info.getPort()!=previous.port;
                            nearby.put(info.getServiceName(),new Found(info.getServiceName(),name,host,info.getPort()));
                        }
                    }
                    Device selected=device(selection);
                    if(addressChanged&&visible&&!ready&&selected!=null&&selected.service.equals(info.getServiceName()))wakeRetry();
                    changed();
                }resolve(epoch);
            });}
        });}catch(RuntimeException e){resolving=false;resolve(epoch);}
    }
    static void visible(Context c,boolean value){
        init(c);boolean wanted=value&&AppPreferences.areRemoteCastControlsEnabled(c);
        if(visible==wanted)return;visible=wanted;discovery(c,"media",wanted);restart();
    }
    static void select(String key){String next=key.startsWith("tv:")?key:"";if(next.equals(selection))return;selection=next;restart();}
    private static void wakeRetry(){synchronized(RETRY){addressRevision++;RETRY.notifyAll();}}
    static void refreshSelected(){
        if(android.os.Looper.myLooper()!=android.os.Looper.getMainLooper()){MAIN.post(TvRemoteDevices::refreshSelected);return;}
        if(!visible)return;
        if(discovery==null)discovery(context,"media",true);
        if(!ready){
            if(connectionEpoch.get()!=generation)restart();
            else wakeRetry();
        }
    }
    private static void restart(){
        int epoch=++generation;ready=false;TvRemoteWire old=wire;if(old!=null)old.close();wire=null;
        synchronized(RETRY){RETRY.notifyAll();}
        status=visible?"Connecting…":"Open the media widget to connect";
        Device d=device(selection);if(!visible||d==null)return;
        connectionEpoch.set(epoch);
        CONNECTION.execute(()->{try{connect(d,epoch);}finally{connectionEpoch.compareAndSet(epoch,-1);}});
    }
    static TvRemoteWire openSavedRemote(Device d)throws Exception{
        Found located;
        synchronized(TvRemoteDevices.class){
            if(saved.get(d.key())!=d)throw new java.io.IOException("Paired device changed");
            located=nearby.get(d.service);
        }
        return TvRemoteWire.forRemote(located==null?d.host:located.host,located==null?d.port:located.port,
                d.alias,Base64.decode(d.pin,Base64.NO_WRAP));
    }
    private static void connect(Device d,int epoch){
        int retry=0;
        while(epoch==generation&&visible&&device(d.key())!=null){
            long revision;synchronized(RETRY){revision=addressRevision;}
            try{
                try(TvRemoteWire current=openSavedRemote(d)){
                    if(epoch!=generation)return;wire=current;current.startRemote();if(epoch!=generation)return;
                    ready=true;status="Remote buttons · App support varies";retry=0;changed();
                    while(epoch==generation&&visible)current.readHeartbeat();
                }
            }catch(Exception e){if(epoch!=generation)return;status=connectionFailure(e);
                if(pairingFailure(e))return;
            }
            finally{if(epoch==generation){ready=false;wire=null;changed();}}
            // Only the selected visible remote retries; no wake lock or background service.
            long delay=Math.min(30000,3000L<<Math.min(4,retry++));
            long until=SystemClock.elapsedRealtime()+delay;
            synchronized(RETRY){
                while(epoch==generation&&visible&&revision==addressRevision){
                    long remaining=until-SystemClock.elapsedRealtime();if(remaining<=0)break;
                    try{RETRY.wait(remaining);}catch(InterruptedException e){Thread.currentThread().interrupt();return;}
                }
            }
        }
    }
    static boolean pairingFailure(Throwable error){
        for(Throwable e=error;e!=null;e=e.getCause())
            if(e instanceof java.security.cert.CertificateException||"Pair this TV again".equals(e.getMessage()))return true;
        return false;
    }
    static String connectionFailure(Throwable error){
        if(pairingFailure(error))return "Identity or key changed · Pair again in Settings";
        if(error instanceof javax.net.ssl.SSLHandshakeException)
            return "Secure connection failed · Retry or pair again in Settings";
        return "Unavailable · Check device and Wi-Fi · Retrying";
    }
    static String[] state(String key){
        Device d=device(key);boolean connected=key.equals(selection)&&visible&&ready;
        long actions=connected?PlaybackState.ACTION_PLAY_PAUSE|PlaybackState.ACTION_SKIP_TO_PREVIOUS|PlaybackState.ACTION_SKIP_TO_NEXT|PlaybackState.ACTION_REWIND|PlaybackState.ACTION_FAST_FORWARD|PlaybackState.ACTION_STOP:0;
        return new String[]{"cast:TV remote",d==null?"TV unavailable":d.name,
            key.equals(selection)?status:"Select this TV to connect","0",String.valueOf(actions),"0","0"};
    }
    static String pickerStatus(String key){
        if(device(key)==null)return "Forgotten · Pair again in Settings";
        if(!key.equals(selection)||!visible)return "Saved · Tap to connect";
        if(ready)return "Connected · Remote buttons";
        return status;
    }
    static boolean control(String key,int action){
        TvRemoteWire current=wire;int epoch=generation;
        if(!visible||!ready||current==null||!key.equals(selection)||device(key)==null||TvRemoteWire.mediaKey(action)==0||!sending.compareAndSet(false,true))return false;
        COMMANDS.execute(()->{try{if(epoch==generation&&visible&&ready&&key.equals(selection)&&current==wire)current.media(action);}
            catch(Exception e){if(epoch==generation){ready=false;status="Disconnected · Command not sent";current.close();}}
            finally{sending.set(false);}});return true;
    }
}
