package app.inairos.toolkit;

import android.content.Context;
import android.util.Base64;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.drafts.Draft_6455;
import org.java_websocket.handshake.ServerHandshake;
import org.java_websocket.protocols.Protocol;
import org.json.*;
import java.io.IOException;
import java.net.*;
import java.security.*;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.*;

/** User-initiated SSAP requests on the selected LAN. No cloud or cleartext fallback. */
final class WebOsWire extends LocalTvSocket {
    private final java.util.concurrent.atomic.AtomicInteger sequence=new java.util.concurrent.atomic.AtomicInteger();
    /** Requests still waiting for a reply, so a tap can share the connection that follows the TV. */
    private final Map<String,CompletableFuture<JSONObject>> waiting=new ConcurrentHashMap<>();
    private void endRequests(){for(CompletableFuture<JSONObject> request:waiting.values())request.cancel(false);}
    @Override public void close(){super.close();endRequests();}
    void connect(Context c,String host,String expectedPin) throws Exception {
        WebOsEndpoint target=WebOsEndpoint.parse(host);
        open(c,target.address(),target.port(),expectedPin,"/",null);
    }
    /** The TV names its navigation channel as a full address. Only its path on the paired TV is used. */
    static String pointerPath(String address,String endpoint) throws Exception {
        WebOsEndpoint target=WebOsEndpoint.parse(address);
        URI uri=new URI(endpoint);
        String path=uri.getRawPath(),scheme=String.valueOf(uri.getScheme()).toLowerCase(Locale.ROOT);
        boolean secure=scheme.equals("wss") && (uri.getPort()==-1 || uri.getPort()==target.port());
        if(!secure && !scheme.equals("ws")||!target.address().getHostAddress().equals(uri.getHost())
                ||uri.getRawUserInfo()!=null||uri.getRawQuery()!=null||uri.getRawFragment()!=null
                ||path==null||!path.matches("(/[A-Za-z0-9_-][A-Za-z0-9._-]{0,127}){1,4}"))
            throw new PointerAddress(scheme+" "+uri.getPort()+" "+String.valueOf(path).replaceAll("[A-Za-z0-9_-]*[0-9][A-Za-z0-9_-]*|[A-Za-z_-]{16,}","#"));
        return path;
    }
    /** An address this remote doesn't use. Its message has the shape only, for the log. */
    static final class PointerAddress extends IOException {
        PointerAddress(String shape){super(shape.substring(0,Math.min(80,shape.length())));}
    }
    /** Always encrypted and checked against the paired TV's key, also when the TV names its unencrypted port. */
    void connectPointer(Context c,String host,String pin,String endpoint) throws Exception {
        String path=pointerPath(host,endpoint);
        WebOsEndpoint target=WebOsEndpoint.parse(host);
        open(c,target.address(),target.port(),pin,path,null);
    }
    private static final String LIVE="toolkit-live",REQUEST="remote";
    private final Semaphore changes=new Semaphore(0);
    @Override boolean notice(String message){
        JSONObject reply;
        try{reply=new JSONObject(message);}catch(JSONException other){return false;}
        String id=reply.optString("id");
        CompletableFuture<JSONObject> request=waiting.remove(id);
        if(request!=null){request.complete(reply);return true;}
        if(!id.startsWith(LIVE))return id.startsWith(REQUEST);
        changes.release();return true;
    }
    @Override void disconnected(){changes.release();endRequests();}
    /** Read the TV again now instead of waiting for it to report a change. */
    void readAgain(){changes.release();}
    /** Ask the TV to say when its app, sound, channel or power changes. A TV that can't is asked again regularly. */
    void follow() throws Exception {
        ignoreFurtherEvents();
        for(RemoteRequest topic:List.of(RemoteRequest.FOREGROUND,RemoteRequest.AUDIO,RemoteRequest.CHANNEL,RemoteRequest.POWER_STATE))
            send(new JSONObject().put("id",LIVE+topic.ordinal()).put("type","subscribe").put("uri",topic.uri));
    }
    void awaitChange(long most) throws Exception {
        if(changes.tryAcquire(most,TimeUnit.MILLISECONDS)){
            Thread.sleep(120); // One change often arrives as several messages.
            changes.drainPermits();
        }
        synchronized(this){if(closed||client==null||!client.isOpen())throw new IOException();}
    }
    enum NavKey { UP, LEFT, OK, RIGHT, DOWN, BACK, HOME, SETTINGS, MENU }
    synchronized void repeatNavigation(NavKey key)throws IOException{
        if(closed||client==null||!client.isOpen())throw new IOException();
        if(!client.hasBufferedData())navigate(key);
    }
    synchronized void navigate(NavKey key)throws IOException{
        if(closed||client==null||!client.isOpen())throw new IOException();
        client.send(key==NavKey.OK?"type:click\n\n":"type:button\nname:"+(key==NavKey.SETTINGS?"QMENU":key.name())+"\n\n");
    }
    /** Types a channel number as the TV's own remote does. */
    void typeChannel(String number,java.util.function.BooleanSupplier valid)throws Exception{
        typeChannel(number,valid,()->true);
    }
    /** The TV left Live TV while a channel was being typed; the rest wasn't sent. */
    static final class LeftLiveTv extends IOException { }
    /** {@code stillThere}: checked before each key (typed keys go to whatever app is in front). */
    void typeChannel(String number,java.util.function.BooleanSupplier valid,
            java.util.function.BooleanSupplier stillThere)throws Exception{
        for(int i=0;i<=number.length();i++){
            String key=i==number.length()?"ENTER":number.charAt(i)=='-'?"DASH":number.substring(i,i+1);
            if(!stillThere.getAsBoolean())throw new LeftLiveTv();
            synchronized(this){
                if(!valid.getAsBoolean()||closed||client==null||!client.isOpen())throw new IOException();
                client.send("type:button\nname:"+key+"\n\n");
            }
            Thread.sleep(250);
        }
    }
    private static final List<String> REMOTE=List.of("CONTROL_AUDIO","CONTROL_INPUT_TV","READ_INPUT_DEVICE_LIST","READ_RUNNING_APPS",
            "READ_CURRENT_CHANNEL","READ_TV_CHANNEL_LIST","CONTROL_MOUSE_AND_KEYBOARD");
    static JSONObject registration(String key) throws JSONException {
        return registration(key,false);
    }
    static JSONObject registration(String key,boolean remote) throws JSONException {
        return registration(key, remote, false);
    }
    static JSONObject registration(String key, boolean remote, boolean power) throws JSONException {
        JSONArray permissions=new JSONArray();
        if(power)permissions.put("CONTROL_POWER");
        else if(remote)permissions=new JSONArray(REMOTE);
        else permissions.put("CONTROL_INPUT_MEDIA_PLAYBACK");
        return registration(key,permissions);
    }
    private static JSONObject registration(String key,JSONArray permissions)throws JSONException{
        JSONObject manifest=new JSONObject().put("manifestVersion",1)
                .put("permissions",permissions);
        JSONObject payload=new JSONObject().put("manifest",manifest).put("pairingType","PROMPT");
        if(key!=null)payload.put("client-key",key);
        return new JSONObject().put("id","pair").put("type","register").put("payload",payload);
    }

    String register(String savedKey) throws Exception {
        return register(savedKey,false);
    }
    String register(String savedKey,boolean remote) throws Exception {
        return register(savedKey, remote, false);
    }
    String register(String savedKey, boolean remote, boolean power) throws Exception {
        return register(savedKey,registration(savedKey,remote,power));
    }
    /** LG treats an input as an app to open. An approval keeps the permissions it was given with. */
    String registerRemote(String key,boolean openInputs)throws Exception{
        JSONArray permissions=new JSONArray(REMOTE);
        if(openInputs)permissions.put("LAUNCH");
        return register(key,registration(key,permissions));
    }
    String registerNetwork(String key)throws Exception{
        return register(key,registration(key,new JSONArray().put("READ_NETWORK_STATE")));
    }
    private String register(String savedKey,JSONObject message)throws Exception{
        send(message);
        long deadline=android.os.SystemClock.elapsedRealtime()+(savedKey==null?60000:4000);
        for(int i=0;i<8;i++){
            JSONObject reply=next(deadline);
            if(!"pair".equals(reply.optString("id")))continue;
            JSONObject data=reply.optJSONObject("payload");
            String type=reply.optString("type");
            if(data!=null && "registered".equals(type)){
                String key=data.optString("client-key","");
                if(savedKey!=null && (key.isEmpty()||key.equals(savedKey)))return savedKey;
                if(savedKey==null && key.matches("[!-~]{1,256}"))return key;
            }
            if(savedKey!=null || !"response".equals(type) || data==null || !"PROMPT".equals(data.optString("pairingType")))break;
        }
        throw new ApprovalNeeded();
    }
    enum RemoteRequest {
        POWER_STATE("com.webos.service.tvpower/power/getPowerState"),
        NETWORK_STATUS("com.webos.service.connectionmanager/getStatus"),
        NETWORK_INFO("com.webos.service.connectionmanager/getinfo"), POWER_OFF("system/turnOff"), AUDIO("audio/getVolume"), UP("audio/volumeUp"), DOWN("audio/volumeDown"), MUTE("audio/setMute"),
        AUDIO_STATUS("audio/getStatus"), MUTE_STATUS("audio/getMute"),
        INPUTS("tv/getExternalInputList"), INPUT("tv/switchInput"), OPEN("system.launcher/launch"), FOREGROUND("com.webos.applicationManager/getForegroundAppInfo"),
        POINTER("com.webos.service.networkinput/getPointerInputSocket"),
        CHANNEL("tv/getCurrentChannel"), CHANNEL_UP("tv/channelUp"), CHANNEL_DOWN("tv/channelDown"),
        OPEN_CHANNEL("tv/openChannel");
        final String uri;
        RemoteRequest(String path){uri="ssap://"+path;}
    }
    static final class NetworkInfoDenied extends IOException { }
    static final class ApprovalNeeded extends IOException { ApprovalNeeded(){super("TV approval required");} }
    static final class CommandDenied extends UnsupportedOperationException { }
    /** The connection had already ended, so the TV never received the request. */
    static final class NotSent extends IOException { }
    JSONObject request(RemoteRequest op,JSONObject payload) throws Exception {
        return request(op,payload,()->true);
    }
    JSONObject request(RemoteRequest op,JSONObject payload,java.util.function.BooleanSupplier valid) throws Exception {
        String id=REQUEST+sequence.incrementAndGet();
        JSONObject message=new JSONObject().put("id",id).put("type","request").put("uri",op.uri);
        if(payload!=null)message.put("payload",payload);
        CompletableFuture<JSONObject> answer=new CompletableFuture<>();
        waiting.put(id,answer);
        JSONObject reply;
        try{
            synchronized(this){
                if(!valid.getAsBoolean())throw new IOException();
                if(closed || client==null || !client.isOpen())throw new NotSent();
                send(message);
            }
            reply=answer.get(4000,TimeUnit.MILLISECONDS);
        }catch(TimeoutException | ExecutionException | CancellationException lost){throw new IOException(lost);}
        finally{waiting.remove(id);}
        JSONObject result=reply.optJSONObject("payload");
        if("response".equals(reply.optString("type")) && result!=null && result.optBoolean("returnValue"))return result;
        if(op==RemoteRequest.NETWORK_INFO){
            if("response".equals(reply.optString("type")) && result!=null && !result.has("returnValue")
                    && !TvWake.Adapters.fromLg(result).empty())return result;
        }
        String error=(reply.optString("error")+" "+(result==null?"":result.optString("errorText"))).trim().toLowerCase(Locale.ROOT);
        if(error.startsWith("401") || error.startsWith("403") || error.contains("permission") || error.contains("access denied")){
            if(op==RemoteRequest.NETWORK_INFO)throw new NetworkInfoDenied();
            throw new CommandDenied();
        }
        throw new UnsupportedOperationException();
    }
    /** Playback for the app that is open on the TV. */
    void playback(String command) throws Exception {
        send(new JSONObject().put("id","media").put("type","request").put("uri","ssap://media.controls/"+command));
        long deadline=android.os.SystemClock.elapsedRealtime()+4000;
        for(int i=0;i<8;i++){
            JSONObject reply=next(deadline);
            if(!"media".equals(reply.optString("id")))continue;
            JSONObject payload=reply.optJSONObject("payload");
            if("response".equals(reply.optString("type")) && payload!=null && payload.optBoolean("returnValue"))return;
            break;
        }
        throw new IOException("TV did not confirm the command");
    }
}
