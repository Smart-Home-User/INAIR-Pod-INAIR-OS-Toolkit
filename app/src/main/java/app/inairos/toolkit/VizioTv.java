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
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import javax.net.ssl.SSLSocket;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * A Vizio SmartCast TV's local control service. Vizio doesn't document it, so a TV update can change it. Toolkit pairs with
 * the code the TV shows, remembers the TV's encryption key, and sends only remote keys on the current Wi-Fi or Ethernet network.
 */
final class VizioTv {
    static final String PREFIX="vizio:";
    static final int CODE_LENGTH=4;
    /** Newer TVs answer on the first port, older ones on the second. */
    static final int[] PORTS={7345,9000};
    private static final String STORE="vizio_pairings", ALIAS="toolkit_vizio_v1", NAME="INAIR OS Toolkit";
    private static final String DIAL="urn:dial-multiscreen-org:device:dial:1";
    private VizioTv(){}

    static final class WrongCode extends IOException { }
    /** The TV no longer accepts this pairing, or another device uses its address. */
    static final class PairAgain extends IOException { }
    /** The TV answered, but with something other than success. */
    static final class Declined extends IOException {
        Declined(String result){super(result);}
    }
    /** A Vizio TV that answered: the network and address it was found on, its port, name and encryption key. */
    record Found(Network lan,String host,int port,String name,String pin){}
    /**
     * A TV that is showing its code: where it is, the encryption key it used, the name this Pod gave the TV, the TV's
     * request, and the saved entry the owner is pairing again.
     */
    record Pairing(Network lan,String host,int port,String pin,String name,String client,int challenge,long request,String replaces){}

    static void discover(Context c,BooleanSupplier active,java.util.function.Consumer<String> found)throws IOException{
        WebOsDiscovery.search(c,active,new String[]{DIAL,DIAL},VizioTv::advertised,0,WebOsDiscovery.SETUP_MS,found);
    }
    static boolean advertised(String packet){
        String[] lines=packet.split("\\r?\\n");
        if(lines.length<2 || !lines[0].matches("HTTP/1\\.[01] 200(?: .*|)"))return false;
        for(String line:lines)
            if(line.toLowerCase(Locale.ROOT).matches("(st|usn) *:.*"+DIAL))return true;
        return false;
    }

    /** A field whatever its case: the TVs write them in upper case, but not every one. */
    static Object field(JSONObject object,String name){
        if(object==null)return null;
        for(Iterator<String> keys=object.keys();keys.hasNext();){
            String key=keys.next();
            if(key.equalsIgnoreCase(name))return object.opt(key);
        }
        return null;
    }
    /** The reply's result in lower case: "success" when it worked. */
    static String result(JSONObject reply){
        return field(reply,"status") instanceof JSONObject status && field(status,"result") instanceof String text
                ?text.toLowerCase(Locale.ROOT):"";
    }
    /** An authenticated request that the TV refused: a refused key means pairing again, anything else is declined. */
    private static JSONObject accepted(JSONObject reply,boolean authenticated)throws IOException{
        String result=result(reply);
        if(result.equals("success"))return reply;
        if(authenticated && result.contains("auth"))throw new PairAgain();
        throw new Declined(result);
    }
    private static JSONObject item(JSONObject reply){
        if(field(reply,"item") instanceof JSONObject item)return item;
        return field(reply,"items") instanceof JSONArray items && items.opt(0) instanceof JSONObject first?first:null;
    }
    /** "Vizio" and the model the TV reports, or "Vizio TV". */
    static String name(JSONObject info){
        Object model=null;
        if(field(item(info),"value") instanceof JSONObject value){
            model=field(value,"model_name");
            if(!(model instanceof String) && field(value,"system_info") instanceof JSONObject system)model=field(system,"model_name");
        }
        String text=model instanceof String name?RokuTv.clean(name):"";
        return text.isEmpty()?"Vizio TV":RokuTv.clean("Vizio "+text);
    }

    private static SSLSocket connect(LocalTvSocket wire,Network lan,InetAddress host,int port,String pin,YouTubeTvWire.Call call)throws Exception{
        try{return wire.openHttp(lan,host,port,pin,call);}
        catch(IOException failed){if(pin!=null && TvRemoteDevices.pairingFailure(failed))throw new PairAgain();throw failed;}
    }
    private record Reply(String pin,JSONObject body){}
    /** One request over the TV's encrypted connection, checking the saved key when there is one. */
    private static Reply send(Context c,Network lan,InetAddress host,int port,String method,String path,JSONObject data,
            String pin,String token,YouTubeTvWire.Call call)throws Exception{
        if(!RokuTv.directlyConnected(c,lan,host))throw new RokuTv.OtherNetwork();
        if(!token.isEmpty() && !token.matches("[!-~]{1,512}"))throw new PairAgain();
        try(LocalTvSocket wire=new LocalTvSocket();SSLSocket socket=connect(wire,lan,host,port,pin,call)){
            byte[] body=data==null?null:data.toString().getBytes(StandardCharsets.UTF_8);
            String head=method+" "+path+" HTTP/1.1\r\nHost: "+host.getHostAddress()+":"+port+"\r\n"
                    +(token.isEmpty()?"":"AUTH: "+token+"\r\n")
                    +(body==null?"":"Content-Type: application/json\r\nContent-Length: "+body.length+"\r\n")
                    +"Accept-Encoding: identity\r\nConnection: close\r\n\r\n";
            YouTubeTvWire.writeRequest(socket.getOutputStream(),head.getBytes(StandardCharsets.US_ASCII),body,call,null);
            try{
                // The bounded parser: a reply nested too deeply is refused instead of overflowing the stack.
                Object reply=YouTubeTvWire.json(new String(YouTubeTvWire.boundedResponse(socket,call,16384),StandardCharsets.UTF_8));
                if(!(reply instanceof JSONObject object))throw new IOException("Not a SmartCast reply");
                return new Reply(wire.pin(),object);
            }catch(YouTubeTvWire.Rejected reply){
                if(!token.isEmpty() && (reply.status==401 || reply.status==403))throw new PairAgain();
                throw reply;
            }
        }
    }
    private static Network current(Context c,Network found)throws Exception{
        Network lan=WebOsDiscovery.lan(c);
        if(found!=null && !found.equals(lan))throw new RokuTv.OtherNetwork();
        return lan;
    }

    /** Whether a device that answered is a Vizio TV, and on which port. Reading it changes nothing. */
    static Found read(Context c,Network found,String host,YouTubeTvWire.Call call)throws Exception{
        return read(c,found,host,null,call);
    }
    /** The same, for a saved TV: it must still have the key it had when it was paired (else {@link PairAgain}). */
    static Found read(Context c,Network found,String host,String expected,YouTubeTvWire.Call call)throws Exception{
        Network lan=current(c,found);
        InetAddress address=WebOsDiscovery.address(host);
        IOException closed=null;
        for(int i=0;i<PORTS.length;i++){
            boolean last=i==PORTS.length-1;
            // The first port gets half the time, so a TV that stalls there still leaves time for the other.
            try(YouTubeTvWire.Call probe=last?null:new YouTubeTvWire.Call(Math.max(1,call.left(30000)/2),()->!call.closed())){
                Reply reply=send(c,lan,address,PORTS[i],"GET","/state/device/deviceinfo",null,expected,"",probe!=null?probe:call);
                return new Found(lan,address.getHostAddress(),PORTS[i],name(accepted(reply.body(),false)),reply.pin());
            }catch(PairAgain changed){throw changed;}
            catch(IOException silent){if(last || call.closed())throw silent;closed=silent;} // Then the other port.
        }
        throw closed;
    }
    /**
     * Asks the TV that answered to show a code, over a connection with the same key. Pairing a saved TV again uses the
     * same name for this Pod, so the TV replaces it.
     */
    static Pairing requestCode(Context c,Found tv,String replaces,YouTubeTvWire.Call call)throws Exception{
        String client=replaces.isEmpty()?"":client(c,replaces);
        if(client.isEmpty())client="toolkit-"+UUID.randomUUID();
        return start(c,tv.lan(),tv.host(),tv.port(),tv.pin(),tv.name(),client,replaces,call);
    }
    /** A new code from the same TV, after a wrong one. */
    static Pairing requestAgain(Context c,Pairing shown,YouTubeTvWire.Call call)throws Exception{
        InetAddress host=WebOsDiscovery.address(shown.host());
        try{
            send(c,current(c,shown.lan()),host,shown.port(),"PUT","/pairing/cancel",
                    new JSONObject().put("DEVICE_ID",shown.client()).put("DEVICE_NAME",NAME),shown.pin(),"",call);
        }catch(IOException notShowing){ /* It may have dropped the code already. */ }
        return start(c,shown.lan(),shown.host(),shown.port(),shown.pin(),shown.name(),shown.client(),shown.replaces(),call);
    }
    private static Pairing start(Context c,Network found,String address,int port,String pin,String name,String client,
            String replaces,YouTubeTvWire.Call call)throws Exception{
        InetAddress host=WebOsDiscovery.address(address);
        Network lan=current(c,found);
        Reply reply=send(c,lan,host,port,"PUT","/pairing/start",new JSONObject().put("DEVICE_ID",client).put("DEVICE_NAME",NAME),pin,"",call);
        JSONObject request=item(accepted(reply.body(),false));
        if(!(field(request,"challenge_type") instanceof Number challenge) || !(field(request,"pairing_req_token") instanceof Number token))
            throw new Declined("no_challenge");
        return new Pairing(lan,host.getHostAddress(),port,reply.pin(),name,client,challenge.intValue(),token.longValue(),replaces);
    }
    /** Returns the access token for the code the owner read on the TV. */
    static String verify(Context c,Pairing pairing,String code,YouTubeTvWire.Call call)throws Exception{
        if(!code.matches("[0-9]{"+CODE_LENGTH+"}"))throw new WrongCode();
        Reply reply=send(c,current(c,pairing.lan()),WebOsDiscovery.address(pairing.host()),pairing.port(),"PUT","/pairing/pair",
                new JSONObject().put("DEVICE_ID",pairing.client()).put("CHALLENGE_TYPE",pairing.challenge())
                        .put("RESPONSE_VALUE",code).put("PAIRING_REQ_TOKEN",pairing.request()),pairing.pin(),"",call);
        if(!result(reply.body()).equals("success"))throw new WrongCode();
        if(!(field(item(reply.body()),"auth_token") instanceof String token) || !token.matches("[!-~]{1,512}"))
            throw new Declined("no_token");
        return token;
    }

    static final class Remote extends KeyRemote {
        private static final int RECHECK_MS=30000;
        private final Context app;
        private final String id;
        private final BooleanSupplier valid;
        private Network network;
        private InetAddress host;
        private int port;
        private String pin,token;
        private long checked;
        Remote(Context app,String id,BooleanSupplier valid){
            this.app=app;this.id=id;this.valid=()->valid.getAsBoolean() && saved(app,id);
        }
        /** Reads the TV's power. The connection proves this is the paired TV before the token is sent. */
        @Override synchronized LgRemotePanel.PowerState open()throws Exception{
            JSONObject entry=record(app,id);
            String key=entry.getString("pin"),credential=TvPairingSecret.decrypt(ALIAS,id,entry);
            Network lan=WebOsDiscovery.lan(app);
            InetAddress address=WebOsDiscovery.address(entry.getString("host"));
            int at=entry.getInt("port");
            JSONObject reply=request(valid,call->send(app,lan,address,at,"GET","/state/device/power_mode",null,key,credential,call).body());
            network=lan;host=address;port=at;pin=key;token=credential;checked=SystemClock.elapsedRealtime();
            try{accepted(reply,true);}
            catch(Declined unread){return LgRemotePanel.PowerState.UNKNOWN;}
            return field(item(reply),"value") instanceof Number on
                    ?on.intValue()==1?LgRemotePanel.PowerState.ON:LgRemotePanel.PowerState.STANDBY:LgRemotePanel.PowerState.UNKNOWN;
        }
        private synchronized void key(int codeset,int code)throws Exception{
            if(network==null || SystemClock.elapsedRealtime()-checked>RECHECK_MS || !network.equals(WebOsDiscovery.lan(app)))open();
            JSONObject keys=new JSONObject().put("KEYLIST",new JSONArray()
                    .put(new JSONObject().put("CODESET",codeset).put("CODE",code).put("ACTION","KEYPRESS")));
            accepted(request(valid,call->send(app,network,host,port,"PUT","/key_command/",keys,pin,token,call).body()),true);
            checked=SystemClock.elapsedRealtime();
        }
        @Override void press(WebOsWire.NavKey key)throws Exception{
            switch(key){
                case UP -> key(3,8);case DOWN -> key(3,0);case LEFT -> key(3,1);case RIGHT -> key(3,7);
                case OK -> key(3,2);case BACK -> key(4,0);case HOME -> key(4,15);case MENU,SETTINGS -> key(4,8);
            }
        }
        @Override void volume(int key)throws Exception{
            if(key==android.view.KeyEvent.KEYCODE_VOLUME_UP)key(5,1);
            else if(key==android.view.KeyEvent.KEYCODE_VOLUME_DOWN)key(5,0);
            else key(5,4);
        }
        /** Mute on or off exactly, for a voice command. */
        void mute(boolean on)throws Exception{key(5,on?3:2);}
        void channel(boolean up)throws Exception{key(8,up?1:0);}
        void nextInput()throws Exception{key(7,1);}
        /** Asks first, so one tap does what the TV's current state needs. Returns the state it asked for. */
        LgRemotePanel.PowerState switchPower()throws Exception{
            LgRemotePanel.PowerState now=open();
            key(11,now==LgRemotePanel.PowerState.ON?0:now==LgRemotePanel.PowerState.STANDBY?1:2);
            return now==LgRemotePanel.PowerState.ON?LgRemotePanel.PowerState.STANDBY
                    :now==LgRemotePanel.PowerState.STANDBY?LgRemotePanel.PowerState.ON:LgRemotePanel.PowerState.UNKNOWN;
        }
        @Override void power()throws Exception{switchPower();}
        /** Play, pause, or a short rewind or fast forward. */
        void media(int action)throws Exception{
            if(action==MediaWidgetLayout.PAUSE)key(2,2);
            else if(action==4)key(2,1);
            else if(action==5)key(2,0);
            else key(2,3);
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
        try{return record(c,id).getString("name");}catch(Exception missing){return "Vizio TV";}
    }
    /** The key a saved TV had when it was paired, or null. */
    static String pin(Context c,String id){
        try{return record(c,id).getString("pin");}catch(Exception missing){return null;}
    }
    private static String client(Context c,String id){
        try{return record(c,id).optString("client");}catch(Exception missing){return "";}
    }
    /**
     * The same TV (the same key) keeps its entry and name, also at a new address. A TV with another key gets its own
     * entry, so another device at a saved TV's address can't take it over (pairing again also checks the saved key).
     */
    static synchronized String save(Context c,Pairing pairing,String token,BooleanSupplier wanted)throws Exception{
        String id="";
        for(String known:keys(c))if(pairing.pin().equals(record(c,known).optString("pin")))id=known;
        String name=saved(c,id)?label(c,id):pairing.name();
        if(!saved(c,id))id=PREFIX+UUID.randomUUID();
        if(!saved(c,id) && keys(c).size()>=16)throw new IOException("Forget a saved Vizio TV first");
        JSONObject entry=TvPairingSecret.seal(ALIAS,id,pairing.host(),pairing.pin(),token).put("name",name)
                .put("port",pairing.port()).put("client",pairing.client());
        if(!wanted.getAsBoolean() || !records(c).edit().putString(id,entry.toString()).commit())throw new IOException();
        return id;
    }
    static synchronized void rename(Context c,String id,String name)throws Exception{
        if(!records(c).edit().putString(id,record(c,id).put("name",name).toString()).commit())throw new IOException();
    }
    static synchronized boolean forget(Context c,String id){return id.startsWith(PREFIX) && records(c).edit().remove(id).commit();}
}
