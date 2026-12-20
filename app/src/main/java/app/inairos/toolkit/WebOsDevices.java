package app.inairos.toolkit;

import android.content.*;
import android.security.keystore.*;
import android.util.Base64;
import android.media.session.PlaybackState;
import org.json.JSONObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

final class WebOsDevices {
    static final String PREFIX="webos:";
    private static final String FILE="webos_pairings", ALIAS="toolkit_webos_media_v1";
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private static final String READY="Remote buttons · App support varies";
    private static String selection="", status=READY;
    private static WebOsWire active;

    static SharedPreferences records(Context c){return c.getSharedPreferences(FILE,Context.MODE_PRIVATE);}
    static List<String> keys(Context c){
        if(c==null)return List.of();
        List<String> keys=new ArrayList<>(records(c).getAll().keySet());
        keys.removeIf(k->!k.startsWith(PREFIX));Collections.sort(keys);return keys;
    }
    static JSONObject record(Context c,String id) throws Exception {
        return new JSONObject(records(c).getString(id,""));
    }
    static String label(Context c,String id){
        try{JSONObject entry=record(c,id);return entry.optString("name","LG TV · "+entry.getString("host"));}catch(Exception invalid){return "LG TV unavailable";}
    }
    /** Saved without the usual port. */
    static String address(Context c,String id){
        try{return record(c,id).getString("host");}catch(Exception invalid){return "";}
    }
    static boolean hasHost(Context c,String host){
        for(String id:keys(c)){try{if(host.equals(record(c,id).getString("host")))return true;}catch(Exception ignored){}}
        return false;
    }
    static String save(Context c,String host,String pin,String clientKey) throws Exception {
        if(!WebOsEndpoint.parse(host).stored().equals(host))throw new IOException("Invalid TV endpoint");
        if(!AppPreferences.areRemoteCastControlsEnabled(c)||pin==null||!pin.matches("[A-Za-z0-9+/]{43}=")
                ||!clientKey.matches("[!-~]{1,256}")||keys(c).size()>=16||hasHost(c,host))throw new IOException();
        String id=PREFIX+UUID.randomUUID();
        JSONObject data=TvPairingSecret.seal(ALIAS,id,host,pin,clientKey);
        synchronized(WebOsDevices.class){
            if(!AppPreferences.areRemoteCastControlsEnabled(c)||hasHost(c,host)||keys(c).size()>=16
                    ||!records(c).edit().putString(id,data.toString()).commit())throw new IOException();
        }
        RemoteCastNotificationService.notifyStatusChanged();return id;
    }
    private static final Map<WebOsWire,String> remoteCalls=new IdentityHashMap<>();
    static synchronized void beginRemote(Context c,String id,WebOsWire wire) throws IOException {
        if(!AppPreferences.areRemoteCastControlsEnabled(c)||!records(c).contains(id))throw new IOException();
        remoteCalls.put(wire,id);
    }
    static synchronized void endRemote(WebOsWire wire){remoteCalls.remove(wire);}
    static synchronized void cancelRemoteCalls(String id){
        for(var entry:remoteCalls.entrySet())if(id==null||id.equals(entry.getValue()))entry.getKey().close();
    }
    static void observe(Context c,SharedPreferences.OnSharedPreferenceChangeListener watcher,boolean on){
        if(on)records(c).registerOnSharedPreferenceChangeListener(watcher);
        else records(c).unregisterOnSharedPreferenceChangeListener(watcher);
    }
    static boolean remoteApproved(Context c,String id){
        try{return record(c,id).has("remote");}catch(Exception invalid){return false;}
    }
    static synchronized void storeRemote(Context c,String id,String pin,String value) throws Exception {
        storeGrant(c,id,pin,value,false);
    }
    static synchronized void storeGrant(Context c,String id,String pin,String value,boolean power) throws Exception {
        storeGrant(c,id,pin,value,power?"power":"remote");
    }
    static synchronized void storeNetworkGrant(Context c,String id,String pin,String value)throws Exception{
        storeGrant(c,id,pin,value,"network");
    }
    private static void storeGrant(Context c,String id,String pin,String value,String grant)throws Exception{
        if(!AppPreferences.areRemoteCastControlsEnabled(c)||!value.matches("[!-~]{1,256}"))throw new IOException();
        JSONObject entry=record(c,id);
        if(!pin.equals(entry.getString("pin")))throw new IOException();
        JSONObject remote=TvPairingSecret.seal(ALIAS,grant+"/"+id,entry.getString("host"),pin,value);
        remote.remove("host");remote.remove("pin");
        if(grant.equals("remote"))remote.put("openInputs",true);
        if(!records(c).edit().putString(id,entry.put(grant,remote).toString()).commit())throw new IOException();
    }
    static String remoteKey(String id,JSONObject entry) throws Exception {
        return grantKey(id,entry,false);
    }
    static String grantKey(String id,JSONObject entry,boolean power) throws Exception {
        return grantKey(id,entry,power?"power":"remote");
    }
    static boolean canOpenInputs(JSONObject entry){
        JSONObject remote=entry.optJSONObject("remote");
        return remote!=null && remote.optBoolean("openInputs");
    }
    static void registerRemote(WebOsWire wire,String id,JSONObject entry)throws Exception{
        wire.registerRemote(remoteKey(id,entry),canOpenInputs(entry));
    }
    /** Media playback's own approval (the TV's first pairing), as Media Controls uses it. */
    static void registerMedia(WebOsWire wire,String id,JSONObject entry)throws Exception{
        wire.register(TvPairingSecret.decrypt(ALIAS,id,entry));
    }
    static void registerForNetworkInfo(WebOsWire wire,String id,JSONObject entry)throws Exception{
        if(entry.has("network"))wire.registerNetwork(grantKey(id,entry,"network"));
        else registerRemote(wire,id,entry);
    }
    private static String grantKey(String id,JSONObject entry,String grant)throws Exception{
        JSONObject envelope=new JSONObject(entry.getJSONObject(grant).toString());
        envelope.put("host",entry.getString("host")).put("pin",entry.getString("pin"));
        return TvPairingSecret.decrypt(ALIAS,grant+"/"+id,envelope);
    }
    static synchronized boolean forget(Context c,String id){
        if(!id.startsWith(PREFIX)||!records(c).contains(id))return false;
        cancelRemoteCalls(id);
        if(selection.equals(id))invalidate();
        boolean ok=records(c).edit().remove(id).commit();
        RemoteCastNotificationService.notifyStatusChanged();return ok;
    }
    static synchronized void invalidate(){
        if(active!=null)active.close();
        active=null;status=READY;
    }
    static synchronized void select(String id){
        String next=id.startsWith(PREFIX)?id:"";
        if(!selection.equals(next)){invalidate();selection=next;}
    }
    static synchronized String[] state(Context c,String id){
        boolean available=records(c).contains(id);
        return new String[]{"cast:LG webOS",label(c,id),available?status:"Forgotten · Choose another source",
                "0",String.valueOf(MediaWidgetLayout.SPLIT|MediaWidgetLayout.ONCE|(available?PlaybackState.ACTION_PLAY
                |PlaybackState.ACTION_PAUSE|PlaybackState.ACTION_REWIND|PlaybackState.ACTION_FAST_FORWARD:0)),"0","0"};
    }
    static synchronized boolean control(Context c,String id,int action){
        if(!id.equals(selection)||!records(c).contains(id)||active!=null || !MediaWidgetLayout.enabled(action,MediaWidgetLayout.actions(state(c,id)))
                ||!AppPreferences.areRemoteCastControlsEnabled(c))return false;
        Context app=c.getApplicationContext();
        WebOsWire call=new WebOsWire();active=call;
        android.os.Handler deadline=new android.os.Handler(android.os.Looper.getMainLooper());
        Runnable expire=call::close;
        deadline.postDelayed(expire,15000);
        IO.execute(()->{
            String result="Check the TV and its network";
            try(call){
                JSONObject data=record(app,id);
                try{call.connect(app,data.getString("host"),data.getString("pin"));}
                catch(javax.net.ssl.SSLHandshakeException mismatch){result="Check TV identity · Forget to pair again";throw mismatch;}
                result="Forget this TV in Paired devices to pair again";
                call.register(TvPairingSecret.decrypt(ALIAS,id,data));
                if(!AppPreferences.areRemoteCastControlsEnabled(app))return;
                result="The TV app did not confirm playback";
                call.playback(switch(action){
                    case MediaWidgetLayout.PLAY -> "play";case MediaWidgetLayout.PAUSE -> "pause";
                    case 4 -> "rewind";default -> "fastForward";
                });
                result=RemoteMedia.sent(action);
            }catch(Exception unavailable){ /* Status never contains network data or the client key. */ }
            finally{
                deadline.removeCallbacks(expire);
                synchronized(WebOsDevices.class){if(active==call){active=null;status=result;}}
                RemoteCastNotificationService.notifyStatusChanged();
            }
        });return true;
    }
}
