package app.inairos.toolkit;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;
import java.net.InetAddress;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import android.provider.Settings;
import java.io.IOException;

/** A legacy receiver address is meaningful only on the LAN the owner approved. */
final class AdbMediaNetwork {
    final Network network;
    final int boot;

    final String transport;
    private final LinkProperties links;

    private AdbMediaNetwork(Network network, int boot, String transport, LinkProperties links) {
        this.transport = transport;
        this.links = links;
        this.network = network;
        this.boot = boot;
    }

    static AdbMediaNetwork current(Context context) throws IOException {
        Network lan = WebOsDiscovery.lan(context);
        int boot = Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        if (boot < 0 || lan.getNetworkHandle() == 0) {
            throw new IOException("Couldn’t identify this network connection. Reconnect and try again.");
        }
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        LinkProperties links = manager.getLinkProperties(lan);
        NetworkCapabilities caps = manager.getNetworkCapabilities(lan);
        if (links == null || links.getInterfaceName() == null || caps == null) throw new ConsentRequired();
        String transport = caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ? "Ethernet" : "Wi-Fi";
        return new AdbMediaNetwork(lan, boot, transport, links);
    }

    static boolean matches(int approvedBoot, long approvedHandle, int boot, long handle) {
        return boot >= 0 && handle != 0 && boot == approvedBoot && handle == approvedHandle;
    }

    boolean matches(int approvedBoot, long approvedHandle) {
        return matches(approvedBoot, approvedHandle, boot, network.getNetworkHandle());
    }

    String routeKey(String host) throws IOException {
        InetAddress address = AdbMediaWire.address(host, 1);
        int longest = -1;
        ArrayList<String> routes = new ArrayList<>();
        ArrayList<String> prefixes = new ArrayList<>();
        for (RouteInfo route : links.getRoutes()) {
            if (!route.hasGateway() && route.getDestination().getAddress().getAddress().length == address.getAddress().length)
                prefixes.add(route.getDestination().toString());
            if (!route.matches(address)) continue;
            int length = route.getDestination().getPrefixLength();
            if (length < longest) continue;
            if (length > longest) routes.clear();
            longest = length;
            String hop = route.hasGateway() ? route.getGateway().getHostAddress() : "direct";
            routes.add(route.getDestination() + "|" + hop);
        }
        if (routes.isEmpty()) throw new ConsentRequired();
        Collections.sort(routes);
        if (prefixes.isEmpty()) throw new ConsentRequired();
        Collections.sort(prefixes);
        String route = transport + "|" + links.getInterfaceName() + "|" + prefixes + "|" + routes;
        try {
            return android.util.Base64.encodeToString(MessageDigest.getInstance("SHA-256")
                    .digest(route.getBytes(StandardCharsets.UTF_8)),android.util.Base64.NO_WRAP);
        } catch (NoSuchAlgorithmException unavailable) { throw new IOException(unavailable); }
    }

    boolean permits(AdbMediaDevices.Device device) throws IOException {
        return matches(device.approvedBoot, device.approvedNetwork) && routeKey(device.host).equals(device.approvedRoute);
    }

    void requireCurrent(Context context,String host) throws IOException {
        AdbMediaNetwork now = current(context);
        if (!now.matches(boot, network.getNetworkHandle()) || !now.routeKey(host).equals(routeKey(host)))
            throw new ConsentRequired();
    }

    static final class ConsentRequired extends IOException {
        ConsentRequired() { super("Open ADB devices and choose Trust this network."); }
    }
}
