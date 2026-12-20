package app.inairos.toolkit;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.LinkProperties;
import android.os.SystemClock;
import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.BooleanSupplier;

/** One user-requested SSDP search. Only the sender address is used to open a TV connection. */
final class WebOsDiscovery {
    static final String SERVICE = "urn:lge-com:service:webos-second-screen:1";
    enum Stage {
        LAN("No network for Toolkit", "Check Wi-Fi or Ethernet and retry"),
        BLOCKED("Toolkit network access paused", "Open Toolkit on the display and retry"),
        UNAVAILABLE("Network unavailable to Toolkit", "Open Toolkit on the display and retry"),
        VPN("VPN network selected", "Use the TV’s Wi-Fi or Ethernet"),
        CHANGED("Network changed · Search again", "Search on the current local network"),
        BUSY("Another TV search is running", "Wait a moment and retry"),
        ACCESS("Android denied the network check", "Resume setup on a display"),
        HELPER_DEFAULT("No default network for the helper", "Check Wi-Fi or Ethernet and retry"),
        HIDDEN("Toolkit can’t see the Wi-Fi network", "Resume setup to access the network"),
        MULTIPLE("More than one local network", "Choose one local network and retry"),
        INTERFACE("No local IPv4 connection", "Check the Pod’s Wi-Fi or Ethernet"),
        OPEN("Couldn’t open TV search", "Reconnect the Pod, then try again"),
        SEND("Couldn’t send TV search", "Check local network access"),
        RECEIVE("TV search was interrupted", "Check the connection and try again");
        final String title,detail;
        Stage(String title,String detail){this.title=title;this.detail=detail;}
    }
    static final class SearchFailure extends IOException {
        final Stage stage;
        SearchFailure(Stage stage,Exception cause){super(stage.title,cause);this.stage=stage;}
    }
    static Network lan(Context context) throws IOException {
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        Network net = manager.getActiveNetwork();
        if(net==null){
            android.net.NetworkInfo info=manager.getActiveNetworkInfo();
            if(info!=null && info.getDetailedState()==android.net.NetworkInfo.DetailedState.BLOCKED)
                throw new SearchFailure(Stage.BLOCKED,null);
            // Identify a visible transport for the message only. Always honor the app's default network policy.
            for(Network candidate:manager.getAllNetworks()){
                NetworkCapabilities visible=manager.getNetworkCapabilities(candidate);
                if(isLan(visible))throw new SearchFailure(Stage.UNAVAILABLE,null);
            }
            throw new SearchFailure(Stage.LAN,null);
        }
        NetworkCapabilities caps=manager.getNetworkCapabilities(net);
        if(caps!=null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))
            throw new SearchFailure(Stage.VPN,null);
        if(!isLan(caps))throw new SearchFailure(Stage.LAN,null);
        return net;
    }

    private static boolean isLan(NetworkCapabilities caps){
        return caps!=null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)||caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET));
    }

    /** Match the app's blocked LAN to the helper's default network. A VPN or ambiguous LAN cannot be selected. */
    static long pausedLanHandle(Context context) throws IOException {
        ConnectivityManager manager=context.getSystemService(ConnectivityManager.class);
        if(manager==null)throw new SearchFailure(Stage.UNAVAILABLE,null);
        // The app may regain access between showing the offer and the user tapping it.
        if(manager.getActiveNetwork()!=null){lan(context);return 0;}
        android.net.NetworkInfo info=manager.getActiveNetworkInfo();
        if(info==null || info.getDetailedState()!=android.net.NetworkInfo.DetailedState.BLOCKED)
            throw new SearchFailure(Stage.UNAVAILABLE,null);
        int transport=switch(info.getType()){
            case ConnectivityManager.TYPE_WIFI -> NetworkCapabilities.TRANSPORT_WIFI;
            case ConnectivityManager.TYPE_ETHERNET -> NetworkCapabilities.TRANSPORT_ETHERNET;
            default -> throw new SearchFailure(Stage.LAN,null);
        };
        Network selected=null;
        for(Network network:manager.getAllNetworks()){
            NetworkCapabilities caps=manager.getNetworkCapabilities(network);
            if(caps!=null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))throw new SearchFailure(Stage.VPN,null);
            if(!isLan(caps) || !caps.hasTransport(transport))continue;
            if(selected!=null)throw new SearchFailure(Stage.MULTIPLE,null);
            selected=network;
        }
        if(selected==null)throw new SearchFailure(Stage.HIDDEN,null);
        return selected.getNetworkHandle();
    }

    /** The app has verified the handle's non-VPN capabilities. The helper independently checks its own
     * default and the connected transport of that exact Network. Android authorizes both queries by UID. */
    static Network helperLan(Context context,long requiredLan)throws IOException{
        if(requiredLan==0)throw new SearchFailure(Stage.CHANGED,null);
        ConnectivityManager manager=context.getSystemService(ConnectivityManager.class);
        if(manager==null)throw new SearchFailure(Stage.UNAVAILABLE,null);
        try{
            Network current=manager.getActiveNetwork();
            if(current==null)throw new SearchFailure(Stage.HELPER_DEFAULT,null);
            if(current.getNetworkHandle()!=requiredLan)throw new SearchFailure(Stage.CHANGED,null);
            android.net.NetworkInfo info=manager.getNetworkInfo(current);
            if(info==null)throw new SearchFailure(Stage.UNAVAILABLE,null);
            if(info.getDetailedState()==android.net.NetworkInfo.DetailedState.BLOCKED)throw new SearchFailure(Stage.BLOCKED,null);
            if(info.getType()==ConnectivityManager.TYPE_VPN)throw new SearchFailure(Stage.VPN,null);
            if(!info.isConnected() || (info.getType()!=ConnectivityManager.TYPE_WIFI && info.getType()!=ConnectivityManager.TYPE_ETHERNET))
                throw new SearchFailure(Stage.LAN,null);
            return current;
        }catch(SecurityException denied){throw new SearchFailure(Stage.ACCESS,denied);}
    }

    static InetAddress address(String value) throws IOException {
        if (!value.matches("(?:[0-9]{1,3}\\.){3}[0-9]{1,3}")) throw new IOException("Invalid TV address");
        InetAddress addr;
        try{addr=android.net.InetAddresses.parseNumericAddress(value);}
        catch(IllegalArgumentException invalid){throw new IOException("Enter a local IPv4 address");}
        if (!value.equals(addr.getHostAddress()) || !(addr.isSiteLocalAddress() || addr.isLinkLocalAddress()))
            throw new IOException("Use a local TV address");
        return addr;
    }

    static boolean localPeer(InetAddress peer,InetAddress local,int prefixLength) {
        if(!(peer instanceof Inet4Address) || peer.equals(local)
                || !(peer.isSiteLocalAddress() || peer.isLinkLocalAddress()))return false;
        if(!(local instanceof Inet4Address) || prefixLength<=0 || prefixLength>32)return false;
        int a=java.nio.ByteBuffer.wrap(peer.getAddress()).getInt();
        int b=java.nio.ByteBuffer.wrap(local.getAddress()).getInt();
        return ((a^b) & (-1 << (32-prefixLength)))==0;
    }

    static boolean response(String packet) {
        String[] lines = packet.split("\\r?\\n");
        if (lines.length < 2 || !lines[0].matches("HTTP/1\\.[01] 200(?: .*|)")) return false;
        for (String line : lines) {
            int split = line.indexOf(':');
            if (split < 1) continue;
            String header=line.substring(0,split).trim(), value=line.substring(split+1).trim();
            if ("ST".equalsIgnoreCase(header) && SERVICE.equalsIgnoreCase(value)) return true;
            if ("USN".equalsIgnoreCase(header) && value.toLowerCase(Locale.ROOT).matches(
                    "uuid:[a-z0-9-]{1,80}::" + java.util.regex.Pattern.quote(SERVICE))) return true;
        }
        return false;
    }

    /** How long setup keeps looking for a device. */
    static final int SETUP_MS=20000;
    private static final int SEARCH_MS=5000;
    static List<String> search(Context c, BooleanSupplier active) throws IOException {
        return search(c,active,new String[]{SERVICE,SERVICE,"ssdp:all"},WebOsDiscovery::response);
    }
    /** Offers each address as it answers. */
    static List<String> search(Context c,BooleanSupplier active,java.util.function.Consumer<String> found) throws IOException {
        return search(c,active,new String[]{SERVICE,SERVICE,"ssdp:all"},WebOsDiscovery::response,0,SETUP_MS,found);
    }
    static List<String> search(Context c,BooleanSupplier active,String[] types,
            java.util.function.Predicate<String> response) throws IOException {
        return search(c,active,types,response,0);
    }
    static List<String> search(Context c,BooleanSupplier active,String[] types,
            java.util.function.Predicate<String> response,long requiredLan) throws IOException {
        return search(c,active,types,response,requiredLan,SEARCH_MS,host->{});
    }
    static List<String> search(Context c,BooleanSupplier active,String[] types,java.util.function.Predicate<String> response,
            long requiredLan,int millis,java.util.function.Consumer<String> found) throws IOException {
        Stage stage=Stage.LAN;
        try{
            Network net=requiredLan==0?lan(c):helperLan(c,requiredLan);
            stage=Stage.INTERFACE;
            LinkProperties link=c.getSystemService(ConnectivityManager.class).getLinkProperties(net);
            if(link==null || link.getInterfaceName()==null)throw new IOException();
            NetworkInterface nic=NetworkInterface.getByName(link.getInterfaceName());
            android.net.LinkAddress local=null;
            for(android.net.LinkAddress addr:link.getLinkAddresses()){
                if(addr.getAddress() instanceof Inet4Address && !addr.getAddress().isLoopbackAddress()){
                    local=addr;break;
                }
            }
            if(nic==null||local==null)throw new IOException();
            stage=Stage.OPEN;
            Set<String> hosts = new LinkedHashSet<>();
            try (MulticastSocket socket = new MulticastSocket(null)) {
                socket.bind(new InetSocketAddress(local.getAddress(),0));
                net.bindSocket(socket);
                socket.setNetworkInterface(nic);
                socket.setTimeToLive(1);
                socket.setSoTimeout(250);
                if (!active.getAsBoolean()) return List.of();
                byte[] data = new byte[4096];
                long start=SystemClock.elapsedRealtime();
                int sent=0;
                long nextQuery=0;
                for (int n=0; n<millis/20 && active.getAsBoolean() && hosts.size()<12; n++) {
                    long elapsed=SystemClock.elapsedRealtime()-start;
                    if(elapsed>=millis)break;
                    // Each kind of query a second apart, then again every few seconds while there is time to answer.
                    if(elapsed>=nextQuery && elapsed<=millis-2000){
                        if(requiredLan!=0)helperLan(c,requiredLan);
                        stage=Stage.SEND;
                        String type=types[sent++%types.length];
                        nextQuery=elapsed+(sent<types.length?1000:3000);
                        boolean names=type.startsWith("_"); // A service name is asked for with multicast DNS.
                        if(names)socket.setTimeToLive(255);
                        byte[] query=names?AppleTv.question(type,AppleTv.Answer.POINTER):("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: "
                                +type+"\r\n\r\n").getBytes(StandardCharsets.US_ASCII);
                        socket.send(new DatagramPacket(query,query.length,InetAddress.getByAddress(names?
                                new byte[]{(byte)224,0,0,(byte)251}:new byte[]{(byte)239,(byte)255,(byte)255,(byte)250}),names?5353:1900));
                    }
                    stage=Stage.RECEIVE;
                    DatagramPacket result = new DatagramPacket(data,data.length);
                    try { socket.receive(result); } catch (SocketTimeoutException idle) { continue; }
                    if (!localPeer(result.getAddress(),local.getAddress(),local.getPrefixLength()) || result.getLength()==data.length || !response.test(new String(data,0,result.getLength(),StandardCharsets.US_ASCII))) continue;
                    String host = result.getAddress().getHostAddress();
                    try { address(host); } catch (IOException ignored) { continue; }
                    if(hosts.add(host))found.accept(host);
                }
            }
            if(requiredLan!=0){
                if(!active.getAsBoolean())throw new SearchFailure(Stage.UNAVAILABLE,null);
                helperLan(c,requiredLan);
            }
            return new ArrayList<>(hosts);
        }catch(SearchFailure known){throw known;}
        catch(SecurityException denied){throw new SearchFailure(Stage.ACCESS,denied);}
        catch(IOException failure){throw new SearchFailure(stage,failure);}
    }
}
