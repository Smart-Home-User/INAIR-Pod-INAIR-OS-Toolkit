package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.nsd.NsdServiceInfo;
import java.io.IOException;

/** Local media receiver hints. Authentication and screen approval are handled by the transports. */
record ManualMediaAddress(String host, int port, String path) {
    enum Kind {
        CAST("Google Cast", 8009), SAMSUNG("Samsung YouTube", 1900);
        final String title;
        final int defaultPort;
        Kind(String title, int port) { this.title = title; this.defaultPort = port; }
    }

    static ManualMediaAddress parse(Kind kind, String host, String port, String path) throws IOException {
        if (!YouTubeTvWire.privateV4(host)) throw new IOException("Enter the receiver’s private IPv4 address");
        int number = WebOsEndpoint.port(port, 65535);
        if (!path.isEmpty() && (kind != Kind.SAMSUNG || path.length() > 240
                || !path.matches("/[A-Za-z0-9_./~-]+") || path.contains("//")
                || java.util.Arrays.stream(path.split("/")).anyMatch(p -> p.equals(".") || p.equals(".."))))
            throw new IOException("Enter the TV’s DIAL description path starting with /");
        return new ManualMediaAddress(host, number, path);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("local_media_addresses", Context.MODE_PRIVATE);
    }
    static ManualMediaAddress read(Context context, Kind kind) {
        String raw = prefs(context).getString(kind.name(), "");
        String[] parts = raw.split(" ", -1);
        if (parts.length != 3) return null;
        try { return parse(kind, parts[0], parts[1], parts[2]); }
        catch (IOException invalid) { return null; }
    }
    static void save(Context context, Kind kind, ManualMediaAddress address) {
        if (java.util.Objects.equals(address,read(context,kind))) return;
        SharedPreferences.Editor edit = prefs(context).edit();
        if (address == null) edit.remove(kind.name());
        else edit.putString(kind.name(), address.host + " " + address.port + " " + address.path);
        edit.apply();
        if (kind == Kind.CAST) NetworkCastMedia.manualChanged(context);
        else YouTubeTvMedia.manualChanged(context);
    }
    NsdServiceInfo castService() {
        NsdServiceInfo info = new NsdServiceInfo();
        info.setServiceName("Manual Cast " + host + ":" + port);
        info.setHost(android.net.InetAddresses.parseNumericAddress(host));
        info.setPort(port);
        return info;
    }
}
