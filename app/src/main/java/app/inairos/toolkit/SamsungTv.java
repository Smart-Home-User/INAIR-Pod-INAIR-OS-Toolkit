package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import java.io.IOException;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/** Samsung's secure local remote channel. Discovery never opens a pairing connection. */
final class SamsungTv extends LocalTvSocket {
    static final int PORT=8002;
    static final String PREFIX="samsung-tv:";
    private static final String STORE="samsung_tv_pairings", ALIAS="toolkit_samsung_tv_v1";
    private static final String DEVICE="urn:samsung.com:device:RemoteControlReceiver:1";
    private static final String SERVICE="urn:samsung.com:service:MainTVAgent2:1";
    private static final String[] TYPES={DEVICE,SERVICE,"ssdp:all"};
    private static final String CHANNEL="/api/v2/channels/samsung.remote.control";
    // Base64 of the public name shown in the TV's approval prompt.
    private static final String NAME=android.util.Base64.encodeToString("INAIR OS Toolkit".getBytes(
            java.nio.charset.StandardCharsets.UTF_8),android.util.Base64.NO_WRAP);
    private Runnable disconnectObserver;
    synchronized void whenDisconnected(Runnable observer){
        if(client==null || !client.isOpen())observer.run();
        else disconnectObserver=observer;
    }
    @Override synchronized void disconnected(){
        Runnable observer=disconnectObserver;
        disconnectObserver=null;
        if(observer!=null)observer.run();
    }
    enum Key { VOLUP,VOLDOWN,MUTE,CHUP,CHDOWN,SOURCE,UP,LEFT,ENTER,RIGHT,DOWN,RETURN,HOME,MENU,POWER,TV,HDMI1,HDMI2,HDMI3,HDMI4,PLAY,PAUSE,REWIND,FF }
    /** A fixed name for why a connection failed, for count-only logs (never addresses or messages from the TV). */
    static String category(Throwable failure){
        if(failure instanceof WebOsDiscovery.SearchFailure network)return "network_"+network.stage.name();
        if(identityChanged(failure))return "identity";
        String message=failure==null?null:failure.getMessage();
        if("TV denied access".equals(message))return "refused";
        if("TV approval timed out".equals(message))return "approval_timeout";
        if(failure instanceof java.net.ConnectException || failure instanceof java.net.SocketTimeoutException
                || failure instanceof java.net.NoRouteToHostException)return "no_answer";
        return "other";
    }
    /** What a failed connection means, as a status line ({@code fallback} for anything else). */
    static String problem(Throwable failure,String fallback){
        return switch(category(failure)){
            case "identity" -> "TV identity changed · Forget it and pair again";
            case "refused" -> "The TV refused · Choose Allow on the TV";
            case "approval_timeout" -> "No answer on the TV · Choose Allow there";
            case "no_answer" -> "No answer · Make sure the TV is fully on";
            default -> failure instanceof WebOsDiscovery.SearchFailure network?network.stage.title:fallback;
        };
    }
    private static boolean identityChanged(Throwable failure){
        for(Throwable e=failure;e!=null;e=e.getCause())if(e instanceof java.security.cert.CertificateException)return true;
        return false;
    }
    static List<String> discover(Context c,BooleanSupplier active)throws IOException{
        return WebOsDiscovery.search(c,active,TYPES,SamsungTv::advertised);
    }
    static List<String> discover(Context c,BooleanSupplier active,java.util.function.Consumer<String> found)throws IOException{
        return WebOsDiscovery.search(c,active,TYPES,SamsungTv::advertised,0,WebOsDiscovery.SETUP_MS,found);
    }
    static List<String> discoverWithHelper(Context c,long requiredLan,BooleanSupplier active)throws IOException{
        if(requiredLan==0)throw new IOException("Missing LAN");
        return WebOsDiscovery.search(c,active,TYPES,SamsungTv::advertised,requiredLan);
    }
    static boolean advertised(String packet){
        String[] lines=packet.split("\\r?\\n");
        if(lines.length<2 || !lines[0].matches("HTTP/1\\.[01] 200(?: .*|)"))return false;
        String st="",server="",usn="";
        for(String line:lines){
            int split=line.indexOf(':');if(split<=0)continue;
            String value=line.substring(split+1).trim().toLowerCase(Locale.ROOT);
            switch(line.substring(0,split).trim().toLowerCase(Locale.ROOT)){
                case "st" -> st=value; case "usn" -> usn=value; case "server" -> server=value;
            }
        }
        for(String type:List.of(DEVICE,SERVICE)){
            if(st.equalsIgnoreCase(type)||usn.endsWith("::"+type.toLowerCase(Locale.ROOT)))return true;
        }
        return server.contains("samsung") && (st.contains(":device:mediarenderer:") || st.contains(":service:renderingcontrol:"));
    }
    static String endpoint(String ip,String port)throws IOException{
        return WebOsDiscovery.address(ip).getHostAddress()+":"+WebOsEndpoint.port(port,65535);
    }
    private String authorize(Context c,String address,String pin,String token,long requiredLan)throws Exception{
        WebOsEndpoint tv=WebOsEndpoint.parse(address);
        if(!address.equals(endpoint(tv.address().getHostAddress(),Integer.toString(tv.port()))))throw new IOException();
        boolean paired=pin!=null;
        awaitingApproval=false;
        if(paired && !pin.matches("[A-Za-z0-9+/]{43}=") || !validToken(token) || !paired&&!token.isEmpty())throw new IOException();
        open(c,tv.address(),tv.port(),pin,CHANNEL,"name="+NAME+(token.isEmpty()?"":"&token="+token),requiredLan);
        awaitingApproval=true;
        long end=SystemClock.elapsedRealtime()+(paired?10000:55000);
        for(int i=0;i<12 && SystemClock.elapsedRealtime()<end;i++){
            JSONObject msg;
            try{msg=next(end);}
            catch(IOException quiet){
                // Still connected when the wait ran out: the TV is waiting for Allow, not off the network.
                if(SystemClock.elapsedRealtime()>=end-100 && client!=null && client.isOpen())throw new IOException("TV approval timed out");
                throw quiet;
            }
            String event=msg.optString("event");
            if("ms.channel.unauthorized".equals(event)||"ms.error".equals(event)){awaitingApproval=false;throw new IOException("TV denied access");}
            if("ms.channel.connect".equals(event)){
                awaitingApproval=false;
                JSONObject data=msg.getJSONObject("data");
                if(data.optString("id").isEmpty())throw new IOException();
                String reply=data.optString("token","");
                if(!validToken(reply))throw new IOException();
                ignoreFurtherEvents();
                return reply;
            }
        }
        // Only a wait that ran out is an approval timeout; too many other messages first is just a failure.
        throw SystemClock.elapsedRealtime()>=end-100 ? new IOException("TV approval timed out") : new IOException();
    }
    /** Connected, but the TV hasn't answered yet: it's showing its Allow prompt. */
    private volatile boolean awaitingApproval;
    /**
     * Still waiting for Allow when Toolkit itself closed the connection (its time ran out), not the TV going away or
     * sending more than Toolkit takes.
     */
    synchronized boolean stoppedAwaitingApproval(){return awaitingApproval && closed && !dropped;}
    private static boolean validToken(String value){return value!=null&&value.matches("[A-Za-z0-9_-]{0,256}");}
    String request(Context c,String address)throws Exception{return request(c,address,0);}
    String request(Context c,String address,long requiredLan)throws Exception{return authorize(c,address,null,"",requiredLan);}
    void connectSaved(Context c,String id)throws Exception{
        JSONObject record=record(c,id);
        authorize(c,record.getString("host"),record.getString("pin"),TvPairingSecret.decrypt(ALIAS,id,record),0);
    }
    void click(Key key)throws Exception{click(key,()->true);}
    /**
     * Checks {@code valid} and queues the key in one step that {@link #forget} can't land in (it takes the same class
     * lock), so a TV forgotten while a key is about to go never gets it. The class lock comes first: Forget's cleanup
     * closes this connection while still holding it, so a key waiting for it must not hold the connection's lock.
     * Queuing doesn't wait on the network.
     */
    void click(Key key,BooleanSupplier valid)throws Exception{
        synchronized(SamsungTv.class){
            synchronized(this){
                if(!valid.getAsBoolean())throw new IOException();
                keyEvent(key,"Click");
            }
        }
    }
    /** Types a channel number as the TV's own remote does. */
    void typeChannel(String number,BooleanSupplier valid)throws Exception{
        for(int i=0;i<=number.length();i++){
            synchronized(SamsungTv.class){  // As in click: no forget between the check and the key, class lock first
                synchronized(this){
                    if(!valid.getAsBoolean())throw new IOException();
                    keyEvent(i==number.length()?"ENTER":number.charAt(i)=='-'?"PLUS100":number.substring(i,i+1),"Click");
                }
            }
            Thread.sleep(300);
        }
    }
    synchronized void holdSelect(boolean pressed)throws Exception{
        keyEvent(Key.ENTER,pressed?"Press":"Release");
    }
    /** A new press is checked as a click is; the release of a press already sent always goes. */
    void holdSelect(boolean pressed,BooleanSupplier valid)throws Exception{
        if(!pressed){holdSelect(false);return;}
        synchronized(SamsungTv.class){
            synchronized(this){
                if(!valid.getAsBoolean())throw new IOException();
                keyEvent(Key.ENTER,"Press");
            }
        }
    }
    private void keyEvent(Key key,String command)throws Exception{keyEvent(key.name(),command);}
    private void keyEvent(String key,String command)throws Exception{
        if(client==null || !client.isOpen() || closed)throw new IOException();
        send(new JSONObject().put("method","ms.remote.control").put("params",new JSONObject()
                .put("Cmd",command).put("DataOfCmd","KEY_"+key).put("Option","false").put("TypeOfRemote","SendRemoteKey")));
    }
    static SharedPreferences records(Context c){return c.getSharedPreferences(STORE,Context.MODE_PRIVATE);}
    static List<String> keys(Context c){
        List<String> ids=new ArrayList<>(records(c).getAll().keySet());
        ids.removeIf(id->!id.startsWith(PREFIX));java.util.Collections.sort(ids);return ids;
    }
    private static JSONObject record(Context c,String id)throws Exception{
        if(!id.startsWith(PREFIX)||!AppPreferences.areRemoteCastControlsEnabled(c))throw new IOException();
        return new JSONObject(records(c).getString(id,""));
    }
    record Info(LgRemotePanel.PowerState power,String wifi,String ethernet,String transport){
        static final Info UNKNOWN=new Info(LgRemotePanel.PowerState.UNKNOWN,"","","");
        String activeMac(){
            return switch(transport){
                case "wired","ethernet" -> ethernet;
                case "wireless","wifi","wi-fi" -> wifi;
                default -> "";
            };
        }
        boolean wired(){return transport.equals("wired") || transport.equals("ethernet");}
        static Info parse(JSONObject root){
            JSONObject device=root.optJSONObject("device");
            if(device==null)return UNKNOWN;
            LgRemotePanel.PowerState power=switch(device.optString("PowerState").trim().toLowerCase(Locale.ROOT)){
                case "on" -> LgRemotePanel.PowerState.ON;
                case "off","standby" -> LgRemotePanel.PowerState.STANDBY;
                default -> LgRemotePanel.PowerState.UNKNOWN;
            };
            String wired=TvWake.reportedAddress(device.optString("wiredMac"));
            return new Info(power,TvWake.reportedAddress(device.optString("wifiMac")),wired,
                    device.optString("networkType").trim().toLowerCase(Locale.ROOT));
        }
    }
    static Info readInfo(Context c,String id,YouTubeTvWire.Call call)throws Exception{
        JSONObject entry=record(c,id);
        WebOsEndpoint tv=WebOsEndpoint.parse(entry.getString("host"));
        android.net.Network network=WebOsDiscovery.lan(c);
        try(LocalTvSocket connection=new LocalTvSocket()){
            javax.net.ssl.SSLSocket socket=connection.openPinnedHttp(network,tv,entry.getString("pin"),call);
            if(!network.equals(WebOsDiscovery.lan(c)))throw new IOException();
            String request="GET /api/v2/ HTTP/1.1\r\nHost: "+tv.address().getHostAddress()+":"+tv.port()
                    +"\r\nAccept: application/json\r\nAccept-Encoding: identity\r\nConnection: close\r\n\r\n";
            socket.setSoTimeout(call.left(1800));
            YouTubeTvWire.writeRequest(socket.getOutputStream(),request.getBytes(java.nio.charset.StandardCharsets.US_ASCII),null,call,null);
            byte[] body=YouTubeTvWire.boundedResponse(socket,call,32768);
            call.check();
            if(!network.equals(WebOsDiscovery.lan(c)))throw new IOException();
            Object parsed=YouTubeTvWire.json(new String(body,java.nio.charset.StandardCharsets.UTF_8));
            return parsed instanceof JSONObject root?Info.parse(root):Info.UNKNOWN;
        }
    }
    static String label(Context c,String id){
        try{JSONObject entry=record(c,id);return entry.optString("name","Samsung TV · "+entry.getString("host").split(":")[0]);}catch(Exception missing){return "Samsung TV";}
    }
    /** Saved as "ip:port"; the port shows only when it isn't the usual one. */
    static String address(Context c,String id){
        try{
            String host=record(c,id).getString("host");int colon=host.lastIndexOf(':');
            return colon<0?host:LgRemoteController.hostPort(host.substring(0,colon),Integer.parseInt(host.substring(colon+1)),PORT);
        }catch(Exception missing){return "";}
    }
    static boolean saved(Context c,String id){return id.startsWith(PREFIX)&&records(c).contains(id);}
    static String save(Context c,String address,String pin,String token,BooleanSupplier valid)throws Exception{
        if(pin==null||!pin.matches("[A-Za-z0-9+/]{43}=")||!validToken(token))throw new IOException();
        WebOsEndpoint tv=WebOsEndpoint.parse(address);
        if(!address.equals(endpoint(tv.address().getHostAddress(),Integer.toString(tv.port()))))throw new IOException();
        String id=PREFIX+UUID.randomUUID();
        JSONObject data=TvPairingSecret.seal(ALIAS,id,address,pin,token);
        synchronized(SamsungTv.class){
            if(!valid.getAsBoolean()||!AppPreferences.areRemoteCastControlsEnabled(c)||keys(c).size()>=16)throw new IOException();
            for(String old:keys(c))if(address.equals(record(c,old).getString("host")))throw new IOException("TV already saved");
            if(!records(c).edit().putString(id,data.toString()).commit())throw new IOException();
        }
        return id;
    }
    static synchronized boolean forget(Context c,String id){return id.startsWith(PREFIX)&&records(c).edit().remove(id).commit();}
}
