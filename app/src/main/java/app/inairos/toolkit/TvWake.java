package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/** User-triggered Wake-on-LAN for a saved TV on the active Wi-Fi or Ethernet subnet. */
final class TvWake {
    private TvWake() {}
    private static boolean lg(String id){return id.startsWith(WebOsDevices.PREFIX);}
    private static SharedPreferences records(Context c,String id) throws IOException {
        if(lg(id))return WebOsDevices.records(c);
        if(id.startsWith(SamsungTv.PREFIX))return SamsungTv.records(c);
        throw new IOException();
    }
    private static JSONObject data(Context c,String id) throws Exception {
        return new JSONObject(records(c,id).getString(id,""));
    }
    static boolean configured(Context c,String id){
        try{return data(c,id).has("wakeMac");}catch(Exception missing){return false;}
    }
    static boolean canConfigure(String id){
        return lg(id)||id.startsWith(SamsungTv.PREFIX);
    }
    static String reportedAddress(String mac){
        if(!mac.matches("(?i)([0-9a-f]{2}:){5}[0-9a-f]{2}"))return "";
        String digits=mac.replace(":","").toUpperCase(Locale.ROOT);
        try{packet(digits);return digits;}catch(IOException invalid){return "";}
    }
    record Adapters(String wifi,String ethernet){
        static final Adapters NONE=new Adapters("","");
        boolean empty(){return wifi.isEmpty() && ethernet.isEmpty();}
        static Adapters fromLg(JSONObject info){
            return new Adapters(lgMac(info,"wifiInfo"),lgMac(info,"wiredInfo"));
        }
        private static String lgMac(JSONObject info,String key){
            JSONObject item=info.optJSONObject(key);
            return item==null?"":reportedAddress(item.optString("macAddress"));
        }
        String activeLg(JSONObject status,String ip){
            JSONObject wifiStatus=status.optJSONObject("wifi"),wiredStatus=status.optJSONObject("wired");
            boolean wifiMatches=wifiStatus!=null && ip.equals(wifiStatus.optString("ipAddress"));
            boolean wiredMatches=wiredStatus!=null && ip.equals(wiredStatus.optString("ipAddress"));
            return wifiMatches==wiredMatches?"":wifiMatches?wifi:ethernet;
        }
    }
    static Adapters cached(Context c,String id){
        try{JSONObject r=data(c,id);return new Adapters(r.optString("wakeWifi"),r.optString("wakeEthernet"));}
        catch(Exception unavailable){return Adapters.NONE;}
    }
    static boolean needsLgLookup(Context c,String id){
        try{JSONObject r=data(c,id);return !r.has("wakeMac") && !r.optBoolean("manualWakeOnly") && cached(c,id).empty();}
        catch(Exception unavailable){return false;}
    }
    static void rememberReported(Context c,String id,Adapters adapters,String activeMac,BooleanSupplier valid)throws Exception{
        if(adapters.empty())return;
        synchronized(lg(id)?WebOsDevices.class:SamsungTv.class){
            if(!valid.getAsBoolean() || !AppPreferences.areRemoteCastControlsEnabled(c))return;
            JSONObject entry=data(c,id);
            if(entry.has("wakeMac") || entry.optBoolean("manualWakeOnly"))return;
            if(!activeMac.isEmpty()){
                if(!activeMac.equals(adapters.wifi) && !activeMac.equals(adapters.ethernet))throw new IOException();
                packet(activeMac);entry.put("wakeMac",activeMac);
            }else if(adapters.equals(cached(c,id)))return;
            entry.put("wakeWifi",adapters.wifi).put("wakeEthernet",adapters.ethernet);
            if(!valid.getAsBoolean() || !records(c,id).edit().putString(id,entry.toString()).commit())throw new IOException();
        }
    }
    static void configure(Context c,String id,String value) throws Exception {
        if(!value.isEmpty())packet(value);
        edit(c,id,"wakeMac",value.toUpperCase(Locale.ROOT));
    }
    static void rename(Context c,String id,String name) throws Exception {
        if(!AppPreferences.areRemoteCastControlsEnabled(c))throw new IOException();
        if(name.trim().isEmpty()||name.length()>40||name.codePoints().anyMatch(ch->Character.isISOControl(ch)||Character.getType(ch)==Character.FORMAT))
            throw new IOException("Use a name with 1 to 40 characters");
        if(canConfigure(id))edit(c,id,"name",name.trim());
        else if(id.startsWith(RokuTv.PREFIX))RokuTv.rename(c,id,name.trim());
        else if(id.startsWith(FireTv.PREFIX))FireTv.rename(c,id,name.trim());
        else if(id.startsWith(AppleTv.PREFIX))AppleTv.rename(c,id,name.trim());
        else if(id.startsWith(VizioTv.PREFIX))VizioTv.rename(c,id,name.trim());
        else if(id.startsWith(AdbMediaDevices.PREFIX))AdbMediaDevices.rename(AdbMediaDevices.device(id),name.trim());
        else TvRemoteDevices.rename(id,name);
    }
    private static void edit(Context c,String id,String key,String value) throws Exception {
        synchronized(lg(id)?WebOsDevices.class:SamsungTv.class){
            if(!AppPreferences.areRemoteCastControlsEnabled(c))throw new IOException();
            JSONObject entry=data(c,id);
            if(value.isEmpty())entry.remove(key);else entry.put(key,value);
            if("wakeMac".equals(key)){
                entry.remove("wakeWifi");entry.remove("wakeEthernet");
                if(value.isEmpty())entry.put("manualWakeOnly",true);else entry.remove("manualWakeOnly");
            }
            if(!records(c,id).edit().putString(id,entry.toString()).commit())throw new IOException();
        }
    }
    static byte[] packet(String digits) throws IOException {
        if(digits==null||!digits.matches("[a-fA-F0-9]{12}"))throw new IOException("Enter 12 hex digits");
        byte[] mac=new byte[6];
        for(int i=0;i<6;i++)mac[i]=(byte)Integer.parseInt(digits.substring(i*2,i*2+2),16);
        if((mac[0]&1)!=0||Arrays.equals(mac,new byte[6]))throw new IOException("Use the TV network adapter address");
        byte[] bytes=new byte[102];
        Arrays.fill(bytes,0,6,(byte)0xff);
        for(int i=6;i<bytes.length;i+=6)System.arraycopy(mac,0,bytes,i,6);
        return bytes;
    }
    static InetAddress broadcast(InetAddress local,int prefix,InetAddress television) throws IOException {
        if(prefix<1||prefix>30||!WebOsDiscovery.localPeer(television,local,prefix))throw new IOException();
        int address=ByteBuffer.wrap(local.getAddress()).getInt();
        int hostBits=-1>>>prefix;
        int peer=ByteBuffer.wrap(television.getAddress()).getInt()&hostBits;
        if(peer==0||peer==hostBits)throw new IOException();
        InetAddress directed=InetAddress.getByAddress(ByteBuffer.allocate(4).putInt(address|hostBits).array());
        if(!directed.isSiteLocalAddress() && !directed.isLinkLocalAddress())throw new IOException();
        return directed;
    }
    static void send(Context c,String id,BooleanSupplier current) throws Exception {
        JSONObject entry=data(c,id);
        String mac=entry.getString("wakeMac");
        byte[] bytes=packet(mac);
        InetAddress target=WebOsEndpoint.parse(entry.getString("host")).address();
        Network net=WebOsDiscovery.lan(c);
        ConnectivityManager manager=c.getSystemService(ConnectivityManager.class);
        LinkProperties links=manager.getLinkProperties(net);
        if(links==null)throw new IOException();
        for(LinkAddress local:links.getLinkAddresses()){
            if(!(local.getAddress() instanceof Inet4Address)||!WebOsDiscovery.localPeer(target,local.getAddress(),local.getPrefixLength()))continue;
            InetAddress dest=broadcast(local.getAddress(),local.getPrefixLength(),target);
            try(DatagramSocket socket=new DatagramSocket(null)){
                net.bindSocket(socket);
                socket.bind(new InetSocketAddress(local.getAddress(),0));
                socket.setBroadcast(true);
                synchronized(lg(id)?WebOsDevices.class:SamsungTv.class){
                    JSONObject saved=data(c,id);
                    if(!current.getAsBoolean()||!AppPreferences.areRemoteCastControlsEnabled(c)
                            ||!mac.equals(saved.optString("wakeMac")) || !entry.getString("host").equals(saved.optString("host"))
                            || !entry.getString("pin").equals(saved.optString("pin"))||!net.equals(WebOsDiscovery.lan(c)))throw new IOException();
                    socket.send(new DatagramPacket(bytes,bytes.length,dest,9));
                }
                return;
            }
        }
        throw new IOException();
    }
}
