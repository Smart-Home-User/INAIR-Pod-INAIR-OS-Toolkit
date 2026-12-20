package app.inairos.toolkit;

import android.content.Context;
import android.media.session.PlaybackState;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Explicit saved ADB endpoints. No scanning, idle polling, or arbitrary commands. */
final class AdbMediaDevices {
    static final String PREFIX="adb:";
    /** The usual ADB network port. */
    static final int PORT=5555;
    static final class Device {
        final String id,name,host,alias;final int port;
        final int approvedBoot;
        final long approvedNetwork;
        final String approvedRoute;
        Device(String id,String name,String host,int port,String alias){
            this(id,name,host,port,alias,-1,0,"");
        }
        Device(String id,String name,String host,int port,String alias,int approvedBoot,long approvedNetwork,String approvedRoute){
            this.id=id;this.name=name;this.host=host;this.port=port;this.alias=alias;
            this.approvedRoute=approvedRoute;this.approvedBoot=approvedBoot;this.approvedNetwork=approvedNetwork;
        }
        Device renamed(String newName){return new Device(id,newName,host,port,alias,approvedBoot,approvedNetwork,approvedRoute);}
        String key(){return PREFIX+id;}
    }
    private static Context context;
    private static boolean registryIntact;
    private static final Map<String,Device> saved=new LinkedHashMap<>();
    private static final Map<String,String> statuses=new HashMap<>();
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private static final AtomicBoolean busy=new AtomicBoolean();
    private static volatile boolean visible;
    private static volatile String selected="";
    private static volatile int generation;
    private static volatile AdbMediaWire wire;
    static synchronized void init(Context c){
        if(context!=null)return;context=c.getApplicationContext();
        try{registryIntact=readRecords(context.getSharedPreferences("adb_media_devices",0).getString("devices","[]"),saved);}
        catch(ClassCastException damaged){registryIntact=false;}
    }
    static boolean readRecords(String json,Map<String,Device> devices){
        try{
            JSONArray records=new JSONArray(json);
            boolean intact=records.length()<=16;
            for(int index=0;index<Math.min(16,records.length());index++){
                try{
                    JSONObject o=records.getJSONObject(index);
                    Device d=new Device(o.getString("id"),o.getString("name"),o.getString("host"),o.getInt("port"),o.getString("alias"),
                            o.optInt("boot",-1),o.optLong("network",0),o.optString("route",""));
                    if(d.id.isEmpty() || !d.alias.startsWith("toolkit-adb-") || devices.containsKey(d.key()))intact=false;
                    else devices.put(d.key(),d);
                }catch(JSONException malformed){intact=false;}
            }
            return intact;
        }catch(JSONException malformed){return false;}
    }
    static synchronized boolean needsRepair(){return !registryIntact;}
    static boolean ownedLegacyAlias(String alias){
        return alias.matches("toolkit-adb-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    }
    static synchronized void resetDamaged()throws Exception {
        if(registryIntact)throw new java.io.IOException("The ADB device list has already been repaired.");
        cancel();
        // Delete only this feature’s generated identities, including any orphaned by malformed records.
        java.security.KeyStore keys=java.security.KeyStore.getInstance("AndroidKeyStore");
        keys.load(null);
        clearDamagedStorage(context.getSharedPreferences("adb_media_devices",0),keys);
        saved.clear();statuses.clear();selected="";registryIntact=true;
    }
    static void clearDamagedStorage(android.content.SharedPreferences records,java.security.KeyStore keys)throws Exception {
        for(String alias:Collections.list(keys.aliases()))if(ownedLegacyAlias(alias))keys.deleteEntry(alias);
        if(!records.edit().remove("devices").commit())
            throw new java.io.IOException("Couldn’t clear the damaged list. Retry the reset.");
    }
    static synchronized List<Device> devices(){return new ArrayList<>(saved.values());}
    static synchronized List<String> keys(){return new ArrayList<>(saved.keySet());}
    static synchronized Device device(String key){return saved.get(key);}
    interface Write { void run()throws java.io.IOException; }
    /** The record can't be forgotten, changed or moved to another network while this writes. */
    static synchronized void whileSaved(Device shown,Write write)throws java.io.IOException {
        if(!registryIntact || saved.get(shown.key())!=shown)throw new java.io.IOException("Saved device changed");
        write.run();
    }
    private static boolean store(Map<String,Device> records)throws java.io.IOException {
        if(!registryIntact)throw new java.io.IOException("Use Reset saved ADB devices to repair the damaged list.");
        try{
        JSONArray a=new JSONArray();for(Device d:records.values())a.put(new JSONObject().put("id",d.id).put("name",d.name)
            .put("host",d.host).put("port",d.port).put("alias",d.alias).put("boot",d.approvedBoot).put("network",d.approvedNetwork).put("route",d.approvedRoute));
        return context.getSharedPreferences("adb_media_devices",0).edit().putString("devices",a.toString()).commit();
    }catch(Exception e){return false;}}
    static synchronized void save(Device d)throws java.io.IOException {
        if(d.name.isBlank()||d.name.length()>40)throw new java.io.IOException("Use a device name of 1–40 characters");
        if(!saved.containsKey(d.key())&&saved.size()>=16)throw new java.io.IOException("Remove a device first (limit 16)");
        Map<String,Device> next=new LinkedHashMap<>(saved);next.put(d.key(),d);
        if(!store(next))throw new java.io.IOException("Could not save device");saved.clear();saved.putAll(next);statuses.remove(d.key());
    }
    static synchronized void replace(Device previous,Device replacement)throws java.io.IOException {
        Device current=saved.get(previous.key());
        if(current==null||!current.alias.equals(previous.alias)||!replacement.id.equals(previous.id))
            throw new java.io.IOException("Saved device changed; reopen authorization");
        save(replacement);if(previous.key().equals(selected))cancel();
        if(!current.alias.equals(replacement.alias))TvRemoteWire.deleteIdentity(current.alias);
    }
    static synchronized void rename(Device shown,String name)throws java.io.IOException {
        if(saved.get(shown.key())!=shown)throw new java.io.IOException("Saved device changed. Open its settings again.");
        save(shown.renamed(name));
    }
    static synchronized void trust(Device shown,AdbMediaNetwork lan)throws java.io.IOException {
        Device current=saved.get(shown.key());
        if(current!=shown)throw new java.io.IOException("Saved device changed. Open its settings again.");
        lan.requireCurrent(context,current.host);
        save(new Device(current.id,current.name,current.host,current.port,current.alias,lan.boot,lan.network.getNetworkHandle(),lan.routeKey(current.host)));
        if(current.key().equals(selected))cancel();
    }
    static synchronized void forget(String key)throws java.io.IOException {
        Device d=saved.get(key);if(d==null)return;Map<String,Device> next=new LinkedHashMap<>(saved);next.remove(key);
        if(!store(next))throw new java.io.IOException("Could not forget device");saved.remove(key);statuses.remove(key);
        if(key.equals(selected))cancel();TvRemoteWire.deleteIdentity(d.alias);
    }
    static synchronized void visible(Context c,boolean value){init(c);boolean next=value&&AppPreferences.areRemoteCastControlsEnabled(c);
        if(next==visible)return;visible=next;cancel();}
    static synchronized void select(String key){if(key.equals(selected))return;cancel();selected=key;}
    private static synchronized void cancel(){generation++;
        if("Connecting…".equals(statuses.get(selected)))statuses.remove(selected);
        AdbMediaWire old=wire;if(old!=null)old.close();wire=null;}
    static synchronized String status(String key){Device d=saved.get(key);
        String idle=d!=null && d.approvedNetwork==0 ? "Trust this network in ADB devices" : "Saved · Connects when a button is used";
        return statuses.getOrDefault(key,idle);}
    private static synchronized void status(String key,String value){statuses.put(key,value);}
    static String[] state(String key){Device d=device(key);
        long actions=d!=null&&!needsRepair()&&visible?PlaybackState.ACTION_PLAY_PAUSE|PlaybackState.ACTION_STOP|PlaybackState.ACTION_SKIP_TO_PREVIOUS
            |PlaybackState.ACTION_SKIP_TO_NEXT|PlaybackState.ACTION_REWIND|PlaybackState.ACTION_FAST_FORWARD:0;
        return new String[]{"cast:ADB remote",d==null?"Device unavailable":d.name,status(key),"0",String.valueOf(actions),"0","0"};
    }
    private static synchronized boolean active(String key,Device device,int epoch){
        return generation==epoch && visible && selected.equals(key) && saved.get(key)==device;
    }
    static synchronized boolean control(String key,int action){
        Device d=device(key);if(!registryIntact||!visible||d==null||!key.equals(selected)||AdbMediaWire.mediaKey(action)==0||!busy.compareAndSet(false,true))return false;
        int epoch=generation;
        IO.execute(()->{try{
            synchronized(AdbMediaDevices.class){
                if(!active(key,d,epoch))return;
                status(key,"Connecting…");
            }
            AdbMediaNetwork lan=AdbMediaNetwork.current(context);
            if(!lan.permits(d))throw new AdbMediaNetwork.ConsentRequired();
            if(!active(key,d,epoch))return;
            try(AdbMediaWire connection=new AdbMediaWire(lan.network,d.host,d.port)){
                Runnable timeout=connection::close;TvRemoteDevices.MAIN.postDelayed(timeout,10000);
                try{wire=connection;if(epoch!=generation||device(key)!=d)return;lan.requireCurrent(context,d.host);connection.authorize(d.alias,false);
                    if(epoch!=generation||!visible||!key.equals(selected)||device(key)!=d)return;
                    lan.requireCurrent(context,d.host);connection.sendOnlyTo(d);connection.media(action);status(key,"Command sent · App support varies");
                }finally{TvRemoteDevices.MAIN.removeCallbacks(timeout);}
            }
        }catch(AdbMediaNetwork.ConsentRequired e){if(epoch==generation)status(key,e.getMessage());}
        catch(WebOsDiscovery.SearchFailure e){if(epoch==generation)status(key,e.stage.title+" · "+e.stage.detail);}
        catch(Exception e){if(epoch==generation)status(key,"Unavailable · Check network or authorize again");}
        finally{synchronized(AdbMediaDevices.class){
            if("Connecting…".equals(statuses.get(key)))statuses.remove(key);
            wire=null;busy.set(false);
        }}});return true;
    }
}
