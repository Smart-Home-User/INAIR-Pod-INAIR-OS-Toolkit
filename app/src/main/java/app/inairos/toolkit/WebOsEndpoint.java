package app.inairos.toolkit;

import java.io.IOException;
import java.net.InetAddress;

/** Bare addresses keep their original pairing identity on the default secure port. */
record WebOsEndpoint(InetAddress address,int port) {
    static final int DEFAULT_PORT=3001;
    static int port(String text,int max) throws IOException {
        if(text==null || !text.matches("[0-9]{1,5}"))throw new IOException("Enter a valid port");
        int port=Integer.parseInt(text);
        if(port<1 || port>max)throw new IOException("Enter a port from 1 to "+max);
        return port;
    }
    static WebOsEndpoint parse(String endpoint) throws IOException {
        if(endpoint==null || endpoint.length()>21)throw new IOException("Invalid TV address");
        String[] parts=endpoint.split(":",-1);
        if(parts.length>2)throw new IOException("Invalid TV address");
        return new WebOsEndpoint(WebOsDiscovery.address(parts[0]),parts.length==1?DEFAULT_PORT:port(parts[1],65535));
    }
    String stored(){return address.getHostAddress()+(port==DEFAULT_PORT?"":":"+port);}
}
