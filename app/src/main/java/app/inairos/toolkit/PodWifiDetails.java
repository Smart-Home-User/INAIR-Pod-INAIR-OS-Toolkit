package app.inairos.toolkit;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.os.Build;

/**
 * The connected network's details for its Pod page: signal, band, link speed and IP address. Read in the app process
 * from Android's public link info only while that page is open (no scan, no network name or BSSID, no credentials).
 * Values Android doesn't give are left out of the page.
 */
final class PodWifiDetails {
    /** How often the open page reads them again. */
    static final long REFRESH_MS = 2000L;

    /**
     * {@code network} is Android's handle for that link (Network.getNetworkHandle): a new link, to the same or
     * another network, gets a new one, so the page can tell its readings may belong to another network now.
     */
    record Info(boolean linked, int rssi, int linkMbps, int frequencyMhz, int standard, String ip, long network) {
        static final Info NONE = new Info(false, -127, -1, 0, 0, "", 0L);
        Info(boolean linked, int rssi, int linkMbps, int frequencyMhz, int standard, String ip) {
            this(linked, rssi, linkMbps, frequencyMhz, standard, ip, 0L);
        }
    }
    private PodWifiDetails() {}

    static Info read(Context context) {
        try {
            ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
            if (manager == null) return Info.NONE;
            WifiInfo best = null; int bestRssi = -127; Network bestNetwork = null;
            Network active = manager.getActiveNetwork();
            NetworkCapabilities caps = active == null ? null : manager.getNetworkCapabilities(active);
            if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    && caps.getTransportInfo() instanceof WifiInfo info) { best = info; bestNetwork = active; }
            else for (Network network : manager.getAllNetworks()) {
                caps = manager.getNetworkCapabilities(network);
                if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                        || !(caps.getTransportInfo() instanceof WifiInfo info)) continue;
                if (best == null || info.getRssi() > bestRssi) { best = info; bestRssi = info.getRssi(); bestNetwork = network; }
            }
            if (best == null) return Info.NONE;
            int standard = 0, frequency = 0;
            try { if (Build.VERSION.SDK_INT >= 30) { standard = best.getWifiStandard(); frequency = best.getFrequency(); } }
            catch (RuntimeException optional) { standard = 0; frequency = 0; }
            int speed = best.getLinkSpeed();
            return new Info(true, best.getRssi(), speed > 0 ? speed : -1, frequency, standard,
                    WirelessDebuggingNetwork.ip(context), bestNetwork == null ? 0L : bestNetwork.getNetworkHandle());
        } catch (RuntimeException unavailable) {
            return Info.NONE;
        }
    }

    /** "Excellent · -52 dBm" (Android's four bars as words), or "" when unknown. */
    static String signal(int rssi) {
        if (!PodWifiStatus.validRssi(rssi)) return "";
        String word = rssi >= -55 ? "Excellent" : rssi >= -67 ? "Good" : rssi >= -80 ? "Fair" : "Weak";
        return word + " · " + rssi + " dBm";
    }

    /** "5 GHz · Wi-Fi 6" from the frequency and standard, or "" when neither is known. */
    static String band(int frequencyMhz, int standard) {
        String ghz = frequencyMhz >= 5925 ? "6 GHz" : frequencyMhz >= 4900 ? "5 GHz" : frequencyMhz >= 2400 ? "2.4 GHz" : "";
        String generation = switch (standard) {
            case 4 -> "Wi-Fi 4"; case 5 -> "Wi-Fi 5"; case 6 -> "Wi-Fi 6"; case 8 -> "Wi-Fi 7"; default -> "";
        };
        if (ghz.isEmpty()) return generation;
        return generation.isEmpty() ? ghz : ghz + " · " + generation;
    }

    static String speed(int linkMbps) { return linkMbps > 0 ? linkMbps + " Mbps" : ""; }

    /** The rows the page shows, {label, value}, leaving out unknown values. */
    static String[][] rows(Info info, int security) {
        java.util.ArrayList<String[]> rows = new java.util.ArrayList<>();
        if (info != null && info.linked()) {
            add(rows, "Signal", signal(info.rssi()));
            add(rows, "Band", band(info.frequencyMhz(), info.standard()));
            add(rows, "Speed", speed(info.linkMbps()));
            add(rows, "IP address", info.ip());
        }
        add(rows, "Security", PodWifiSecurity.label(security));
        return rows.toArray(new String[0][]);
    }
    private static void add(java.util.List<String[]> rows, String label, String value) {
        if (value != null && !value.isEmpty()) rows.add(new String[]{label, value});
    }
}
