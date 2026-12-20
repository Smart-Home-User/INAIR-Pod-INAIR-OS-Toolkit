package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.RouteInfo;
import android.os.SystemClock;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Roku's local control service: plain HTTP with no pairing code. Toolkit sends only remote keys, stays on the
 * current Wi-Fi or Ethernet network, and checks that the saved address still belongs to the saved Roku.
 */
final class RokuTv {
    static final int PORT=8060;
    static final String PREFIX="roku:";
    private static final String STORE="roku_devices", SERVICE="roku:ecp";
    private static final int RECHECK_MS=30000;
    private RokuTv(){}

    /** The Roku answered but doesn't allow control from other devices. */
    static final class ControlOff extends IOException {
        ControlOff(){super("Roku control is off");}
    }

    /** A router could forward this plain HTTP elsewhere, so only directly connected addresses are used. */
    static final class OtherNetwork extends IOException {
        OtherNetwork(){super("Not on this network");}
    }

    record Info(String id,String name,boolean tv,LgRemotePanel.PowerState power){
        static Info parse(byte[] body)throws Exception{
            Element root=YouTubeTvWire.xml(body);
            String id=text(root,"udn").toLowerCase(Locale.ROOT);
            if(!id.matches("[a-z0-9-]{8,64}"))throw new IOException("Not a Roku");
            String name="";
            for(String field:new String[]{"user-device-name","friendly-device-name","default-device-name"})
                if(name.isEmpty())name=clean(text(root,field));
            return new Info(id,name.isEmpty()?"Roku":name,"true".equals(text(root,"is-tv")),switch(text(root,"power-mode")){
                case "PowerOn"->LgRemotePanel.PowerState.ON;
                case "PowerOff","DisplayOff","Ready","Suspend"->LgRemotePanel.PowerState.STANDBY;
                default->LgRemotePanel.PowerState.UNKNOWN;
            });
        }
        private static String text(Element root,String name){
            NodeList found=root.getElementsByTagNameNS("*",name);
            return found.getLength()==1?found.item(0).getTextContent().trim():"";
        }
    }
    static String clean(String name){
        StringBuilder kept=new StringBuilder();
        name.codePoints().filter(c->!Character.isISOControl(c) && Character.getType(c)!=Character.FORMAT).limit(40).forEach(kept::appendCodePoint);
        return kept.toString().trim();
    }

    static void discover(Context c,BooleanSupplier active,java.util.function.Consumer<String> found)throws IOException{
        WebOsDiscovery.search(c,active,new String[]{SERVICE,SERVICE,"ssdp:all"},RokuTv::advertised,0,WebOsDiscovery.SETUP_MS,found);
    }
    static boolean advertised(String packet){
        String[] lines=packet.split("\\r?\\n");
        if(lines.length<2 || !lines[0].matches("HTTP/1\\.[01] 200(?: .*|)"))return false;
        for(String line:lines)
            if(line.toLowerCase(Locale.ROOT).matches("(st|usn) *:.*\\broku:ecp.*"))return true;
        return false;
    }
    /** Reads a Roku on the network where it was found or typed in. */
    static Info read(Context c,Network found,String host,YouTubeTvWire.Call call)throws Exception{
        if(!found.equals(WebOsDiscovery.lan(c)))throw new OtherNetwork();
        return Info.parse(exchange(c,found,WebOsDiscovery.address(host),PORT,"GET /query/device-info",call));
    }

    static boolean directlyConnected(Context c,Network network,InetAddress host){
        LinkProperties link=c.getSystemService(ConnectivityManager.class).getLinkProperties(network);
        RouteInfo used=null;
        if(link!=null)for(RouteInfo route:link.getRoutes())
            if(route.matches(host) && (used==null || route.getDestination().getPrefixLength()>used.getDestination().getPrefixLength()))used=route;
        return used!=null && !used.hasGateway() && !used.isDefaultRoute();
    }
    static byte[] exchange(Context c,Network network,InetAddress host,int port,String request,YouTubeTvWire.Call call)throws Exception{
        if(!directlyConnected(c,network,host))throw new OtherNetwork();
        boolean command=request.startsWith("POST");
        Socket socket=new Socket(Proxy.NO_PROXY);
        call.attach(socket);
        try{
            network.bindSocket(socket);
            socket.connect(new InetSocketAddress(host,port),call.left(2000));
            socket.setSoTimeout(call.left(2500));
            String head=request+" HTTP/1.1\r\nHost: "+host.getHostAddress()+":"+port+"\r\nAccept-Encoding: identity\r\nConnection: close\r\n"
                    +(command?"Content-Length: 0\r\n":"")+"\r\n";
            YouTubeTvWire.writeRequest(socket.getOutputStream(),head.getBytes(StandardCharsets.US_ASCII),null,call,null);
            if(!command)return YouTubeTvWire.boundedResponse(socket,call,65536);
            YouTubeTvWire.accepted(socket);
            return new byte[0];
        }catch(YouTubeTvWire.Rejected refused){
            if(refused.status==401 || refused.status==403)throw new ControlOff();
            throw refused;
        }finally{
            call.detach(socket);
            socket.close();
        }
    }

    static final class Remote extends KeyRemote {
        private final Context app;
        private final String id;
        private final BooleanSupplier valid;
        private Network network;
        private InetAddress host;
        private long checked;
        volatile boolean tv;
        Remote(Context app,String id,BooleanSupplier valid){this.app=app;this.id=id;this.valid=valid;}

        @Override LgRemotePanel.PowerState open()throws Exception{return connect().power();}
        @Override void press(WebOsWire.NavKey key)throws Exception{
            press(switch(key){
                case UP -> "Up";case DOWN -> "Down";case LEFT -> "Left";case RIGHT -> "Right";
                case OK -> "Select";case BACK -> "Back";case HOME -> "Home";default -> "Info";
            });
        }
        private synchronized Info connect()throws Exception{
            JSONObject saved=record(app,id);
            Network lan=WebOsDiscovery.lan(app);
            InetAddress address=WebOsDiscovery.address(saved.getString("host"));
            Info info=Info.parse(send(lan,address,"GET /query/device-info"));
            if(!id.equals(PREFIX+info.id()))throw new IOException("Another Roku uses this address");
            network=lan;host=address;tv=info.tv();checked=SystemClock.elapsedRealtime();
            return info;
        }
        synchronized void press(String key)throws Exception{post("/keypress/"+key);}
        /** Opens the Roku TV's tuner on a channel, such as 5.1. */
        synchronized void channel(String number)throws Exception{connect();post("/launch/tvinput.dtv?ch="+number);}
        private synchronized void post(String path)throws Exception{
            if(network==null || SystemClock.elapsedRealtime()-checked>RECHECK_MS || !network.equals(WebOsDiscovery.lan(app)))connect();
            send(network,host,"POST "+path);
        }
        private byte[] send(Network lan,InetAddress address,String request)throws Exception{
            return request(()->valid.getAsBoolean() && saved(app,id),call->exchange(app,lan,address,PORT,request,call));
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
    static String label(Context c,String id){
        try{return record(c,id).getString("name");}catch(Exception missing){return "Roku";}
    }
    static String address(Context c,String id){
        try{return record(c,id).getString("host");}catch(Exception missing){return "";}
    }
    /** Saving a Roku again updates its address and keeps its name. */
    static synchronized String save(Context c,String address,Info info)throws Exception{
        if(!AppPreferences.areRemoteCastControlsEnabled(c))throw new IOException();
        String id=PREFIX+info.id();
        boolean known=saved(c,id);
        if(!known && keys(c).size()>=16)throw new IOException("Forget a saved Roku first");
        JSONObject entry=new JSONObject().put("host",WebOsDiscovery.address(address).getHostAddress())
                .put("name",known?label(c,id):info.name());
        if(!records(c).edit().putString(id,entry.toString()).commit())throw new IOException();
        return id;
    }
    static synchronized void rename(Context c,String id,String name)throws Exception{
        if(!records(c).edit().putString(id,record(c,id).put("name",name).toString()).commit())throw new IOException();
    }
    static synchronized boolean forget(Context c,String id){return id.startsWith(PREFIX) && records(c).edit().remove(id).commit();}
}
