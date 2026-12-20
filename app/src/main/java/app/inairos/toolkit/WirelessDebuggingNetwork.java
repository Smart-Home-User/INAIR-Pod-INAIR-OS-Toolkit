package app.inairos.toolkit;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.LinkProperties;
import android.net.LinkAddress;
import java.net.Inet4Address;
import java.util.HashSet;
import java.util.Set;

/** Public link metadata, read in the real app process, never the privileged package context. */
final class WirelessDebuggingNetwork {
    private WirelessDebuggingNetwork(){}
    static Set<String> localAddresses(Context context){
        HashSet<String> result=new HashSet<>();
        try{ConnectivityManager manager=context.getSystemService(ConnectivityManager.class);if(manager==null)return result;
            for(Network network:manager.getAllNetworks())try{
                NetworkCapabilities caps=manager.getNetworkCapabilities(network);if(caps==null||!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))continue;
                LinkProperties link=manager.getLinkProperties(network);if(link==null)continue;
                for(LinkAddress address:link.getLinkAddresses())result.add(normal(address.getAddress().getHostAddress()));
            }catch(RuntimeException ignored){}
        }catch(RuntimeException ignored){}
        return result;
    }
    static String normal(String address){if(address==null)return "";int scope=address.indexOf('%');return scope<0?address:address.substring(0,scope);}
    static String ip(Context context){
        try{
            ConnectivityManager manager=context.getSystemService(ConnectivityManager.class);
            if(manager==null)return "";
            Network active=manager.getActiveNetwork();
            String selected=address(manager,active);if(!selected.isEmpty())return selected;
            for(Network network:manager.getAllNetworks()){String value=address(manager,network);if(!value.isEmpty())return value;}
        }catch(RuntimeException ignored){}
        return "";
    }
    private static String address(ConnectivityManager manager,Network network){
        if(network==null)return "";
        try{
        NetworkCapabilities caps=manager.getNetworkCapabilities(network);
        if(caps==null||!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))return "";
        LinkProperties link=manager.getLinkProperties(network);if(link==null)return "";
        for(LinkAddress address:link.getLinkAddresses())if(address.getAddress() instanceof Inet4Address
                &&!address.getAddress().isLoopbackAddress()&&!address.getAddress().isLinkLocalAddress())return address.getAddress().getHostAddress();
        }catch(RuntimeException ignored){ /* A failed candidate must not hide another usable Wi-Fi link. */ }
        return "";
    }
}
