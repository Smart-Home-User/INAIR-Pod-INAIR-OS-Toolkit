package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Network;
import android.os.SystemClock;
import java.io.IOException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import javax.net.ssl.SSLSocket;
import org.json.JSONObject;

/**
 * Fire TV's local remote service. Amazon doesn't document it, so a Fire TV update can change it. Toolkit pairs with the code
 * on the TV, remembers the TV's encryption key, and sends only remote keys on the current Wi-Fi or Ethernet network.
 */
final class FireTv {
    static final String PREFIX="fire-tv:";
    static final int CODE_LENGTH=4, REMOTE_PORT=8080, APPS_PORT=8009;
    private static final String STORE="fire_tv_pairings", ALIAS="toolkit_fire_tv_v1", SERVICE="/apps/FireTVRemote";
    private static final String DIAL="urn:dial-multiscreen-org:service:dial:1";
    private FireTv(){}

    static final class WrongCode extends IOException { }
    /** The TV no longer accepts this pairing, or another device uses its address. */
    static final class PairAgain extends IOException { }
    /** A Fire TV that is showing its code, the encryption key it used, and the saved entry the owner is pairing again. */
    record Pairing(Network lan,String host,String pin,String replaces){}

    static void discover(Context c,BooleanSupplier active,java.util.function.Consumer<String> found)throws IOException{
        WebOsDiscovery.search(c,active,new String[]{DIAL,DIAL},FireTv::advertised,0,WebOsDiscovery.SETUP_MS,found);
    }
    static boolean advertised(String packet){
        String[] lines=packet.split("\\r?\\n");
        if(lines.length<2 || !lines[0].matches("HTTP/1\\.[01] 200(?: .*|)"))return false;
        for(String line:lines)
            if(line.toLowerCase(Locale.ROOT).matches("(st|usn) *:.*"+DIAL))return true;
        return false;
    }
    /** Whether this device has Fire TV's remote service. Reading it starts nothing. */
    static boolean answers(Context c,Network lan,String host,YouTubeTvWire.Call call)throws Exception{
        byte[] info=RokuTv.exchange(c,lan,WebOsDiscovery.address(host),APPS_PORT,"GET "+SERVICE,call);
        return new String(info,StandardCharsets.UTF_8).contains("FireTVRemote");
    }
    private static void startService(Context c,Network lan,InetAddress host,YouTubeTvWire.Call call)throws Exception{
        try{RokuTv.exchange(c,lan,host,APPS_PORT,"POST "+SERVICE,call);}
        catch(YouTubeTvWire.Rejected reply){if(reply.status/100!=2)throw reply;}
    }
    private static SSLSocket connect(LocalTvSocket wire,Network lan,InetAddress host,String pin,YouTubeTvWire.Call call)throws Exception{
        try{return wire.openHttp(lan,host,REMOTE_PORT,pin,call);}
        catch(IOException failed){if(TvRemoteDevices.pairingFailure(failed))throw new PairAgain();throw failed;}
    }
    private record Reply(String pin,String body){}
    private static Reply post(Context c,Network lan,InetAddress host,String path,JSONObject data,String pin,String token,YouTubeTvWire.Call call)throws Exception{
        if(!RokuTv.directlyConnected(c,lan,host))throw new RokuTv.OtherNetwork();
        try(LocalTvSocket wire=new LocalTvSocket();SSLSocket socket=connect(wire,lan,host,pin,call)){
            if(path.isEmpty())return new Reply(wire.pin(),"");
            byte[] body=data.toString().getBytes(StandardCharsets.UTF_8);
            // The same fixed key for every Fire TV. The pairing token is what grants access.
            String head="POST "+path+" HTTP/1.1\r\nHost: "+host.getHostAddress()+":"+REMOTE_PORT+"\r\nX-Api-Key: 0987654321\r\n"
                    +(token.isEmpty()?"":"X-Client-Token: "+token+"\r\n")+"Content-Type: application/json; charset=utf-8\r\n"
                    +"Accept-Encoding: identity\r\nConnection: close\r\nContent-Length: "+body.length+"\r\n\r\n";
            YouTubeTvWire.writeRequest(socket.getOutputStream(),head.getBytes(StandardCharsets.US_ASCII),body,call,null);
            try{
                if(!token.isEmpty()){YouTubeTvWire.accepted(socket);return new Reply(wire.pin(),"");}
                return new Reply(wire.pin(),new String(YouTubeTvWire.boundedResponse(socket,call,8192),StandardCharsets.UTF_8));
            }catch(YouTubeTvWire.Rejected reply){
                if(reply.status/100==2)return new Reply(wire.pin(),"");
                if(!token.isEmpty() && (reply.status==401 || reply.status==403))throw new PairAgain();
                throw reply;
            }
        }
    }
    /** Starts the TV's remote service, which takes a moment to accept connections. */
    private static Reply postWhenReady(Context c,Network lan,InetAddress host,String path,JSONObject data,String pin,String token,YouTubeTvWire.Call call)throws Exception{
        // A saved Fire TV proves who it is first. Its remote service stops when it isn't used.
        if(pin!=null)try{return post(c,lan,host,path,data,pin,token,call);}
        catch(ConnectException | SocketTimeoutException stopped){ /* Start it below. */ }
        startService(c,lan,host,call);
        for(int tries=0;;tries++){
            try{return post(c,lan,host,path,data,pin,token,call);}
            catch(ConnectException starting){if(tries==4)throw starting;Thread.sleep(400);}
        }
    }
    private static Network current(Context c,Network found)throws Exception{
        Network lan=WebOsDiscovery.lan(c);
        if(found!=null && !found.equals(lan))throw new RokuTv.OtherNetwork();
        return lan;
    }
    static Pairing requestCode(Context c,Network found,String address,String replaces,YouTubeTvWire.Call call)throws Exception{
        InetAddress host=WebOsDiscovery.address(address);
        Network lan=current(c,found);
        Reply shown=postWhenReady(c,lan,host,"/v1/FireTV/pin/display",
                new JSONObject().put("friendlyName","INAIR OS Toolkit"),null,"",call);
        return new Pairing(lan,host.getHostAddress(),shown.pin(),replaces);
    }
    /** Returns the access token for the code the owner read on the TV. */
    static String verify(Context c,Pairing pairing,String code,YouTubeTvWire.Call call)throws Exception{
        if(!code.matches("[0-9]{"+CODE_LENGTH+"}"))throw new WrongCode();
        String token;
        try{
            Reply reply=post(c,current(c,pairing.lan()),WebOsDiscovery.address(pairing.host()),"/v1/FireTV/pin/verify",
                    new JSONObject().put("pin",code),pairing.pin(),"",call);
            token=!reply.body().isEmpty() && new JSONObject(reply.body()).opt("description") instanceof String text?text:"";
        }catch(YouTubeTvWire.Rejected refused){throw new WrongCode();}
        if(!token.matches("[!-~]{8,512}"))throw new WrongCode();
        return token;
    }

    static final class Remote extends KeyRemote {
        private static final int RECHECK_MS=30000;
        private final Context app;
        private final String id;
        private final BooleanSupplier valid;
        private Network network;
        private InetAddress host;
        private String pin,token;
        private long checked;
        /** Fire TVs that Power last put to sleep. */
        private static final java.util.Set<String> ASLEEP=java.util.concurrent.ConcurrentHashMap.newKeySet();
        Remote(Context app,String id,BooleanSupplier valid){
            this.app=app;this.id=id;this.valid=()->valid.getAsBoolean() && saved(app,id);
        }
        @Override synchronized LgRemotePanel.PowerState open()throws Exception{
            JSONObject entry=record(app,id);
            String key=entry.getString("pin"),credential=TvPairingSecret.decrypt(ALIAS,id,entry);
            Network lan=WebOsDiscovery.lan(app);
            InetAddress address=WebOsDiscovery.address(entry.getString("host"));
            // The connection itself proves this is the paired Fire TV before a key or the token is sent.
            request(valid,call->postWhenReady(app,lan,address,"",null,key,"",call));
            network=lan;host=address;pin=key;token=credential;checked=SystemClock.elapsedRealtime();
            return LgRemotePanel.PowerState.UNKNOWN;
        }
        private void send(String action)throws Exception{send("/v1/FireTV?action="+action,new JSONObject());}
        private synchronized void send(String path,JSONObject data)throws Exception{
            if(network==null || SystemClock.elapsedRealtime()-checked>RECHECK_MS || !network.equals(WebOsDiscovery.lan(app)))open();
            request(valid,call->post(app,network,host,path,data,pin,token,call));
            checked=SystemClock.elapsedRealtime();
        }
        @Override void press(WebOsWire.NavKey key)throws Exception{
            ASLEEP.remove(id);
            send(switch(key){
                case UP -> "dpad_up";case DOWN -> "dpad_down";case LEFT -> "dpad_left";case RIGHT -> "dpad_right";
                case OK -> "select";case BACK -> "back";case HOME -> "home";case MENU,SETTINGS -> "menu";
            });
        }
        /** Volume goes to the TV itself, or to the TV or speaker that a stick controls. Not every Fire TV accepts it. */
        @Override void volume(int key)throws Exception{
            send(key==android.view.KeyEvent.KEYCODE_VOLUME_UP?"volume_up":key==android.view.KeyEvent.KEYCODE_VOLUME_DOWN?"volume_down":"volume_mute");
        }
        /** Play/Pause, or a short rewind or fast forward. */
        void media(int action)throws Exception{
            if(action!=4 && action!=5){send("/v1/media?action=play",new JSONObject());return;}
            for(String key:new String[]{"keyDown","keyUp"})
                try{
                    send("/v1/media?action=scan",new JSONObject().put("direction",action==4?"back":"forward")
                            .put("keyAction",new JSONObject().put("keyActionType",key)));
                }catch(YouTubeTvWire.Rejected refused){if(key.equals("keyDown"))throw refused;}
        }
        /** Fire TV reports no power state. The first tap puts it to sleep and the next one wakes it with Home. */
        @Override void power()throws Exception{
            boolean wake=ASLEEP.contains(id);
            send(wake?"home":"sleep");
            if(wake)ASLEEP.remove(id);else ASLEEP.add(id);
        }
        /** Sleep or wake exactly, for a voice command (Fire TV doesn't say which it is). */
        void power(boolean on)throws Exception{
            send(on?"home":"sleep");
            if(on)ASLEEP.remove(id);else ASLEEP.add(id);
        }
    }

    static SharedPreferences records(Context c){return c.getSharedPreferences(STORE,Context.MODE_PRIVATE);}
    static List<String> keys(Context c){
        List<String> ids=new ArrayList<>(records(c).getAll().keySet());
        ids.removeIf(id->!id.startsWith(PREFIX));java.util.Collections.sort(ids);return ids;
    }
    static boolean saved(Context c,String id){return id.startsWith(PREFIX) && records(c).contains(id);}
    private static JSONObject record(Context c,String id)throws Exception{
        if(!saved(c,id) || !AppPreferences.areRemoteCastControlsEnabled(c))throw new IOException();
        return new JSONObject(records(c).getString(id,""));
    }
    static String host(Context c,String id){
        try{return record(c,id).getString("host");}catch(Exception missing){return "";}
    }
    static String label(Context c,String id){
        try{return record(c,id).getString("name");}catch(Exception missing){return "Fire TV";}
    }
    /** The same Fire TV keeps its entry and name, also at a new address. */
    static synchronized String save(Context c,Pairing pairing,String token,BooleanSupplier wanted)throws Exception{
        String id=pairing.replaces();
        for(String known:keys(c))if(pairing.pin().equals(record(c,known).optString("pin")))id=known;
        String name=saved(c,id)?label(c,id):"Fire TV · "+pairing.host();
        if(!saved(c,id))id=PREFIX+UUID.randomUUID();
        if(!saved(c,id) && keys(c).size()>=16)throw new IOException("Forget a saved Fire TV first");
        JSONObject entry=TvPairingSecret.seal(ALIAS,id,pairing.host(),pairing.pin(),token).put("name",name);
        if(!wanted.getAsBoolean() || !records(c).edit().putString(id,entry.toString()).commit())throw new IOException();
        return id;
    }
    static synchronized void rename(Context c,String id,String name)throws Exception{
        if(!records(c).edit().putString(id,record(c,id).put("name",name).toString()).commit())throw new IOException();
    }
    static synchronized boolean forget(Context c,String id){return id.startsWith(PREFIX) && records(c).edit().remove(id).commit();}
}
