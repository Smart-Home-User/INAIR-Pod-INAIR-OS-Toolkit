package app.inairos.toolkit;

import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;
import javax.net.ssl.*;

/** Small, bounded Cast status/control connection. Never launches or loads media. */
final class CastWire implements AutoCloseable {
    private volatile boolean closed;
    private final CastRequest owner;
    private final SSLSocket socket;
    private final DataInputStream in;
    private final DataOutputStream out;
    private final String sender = "toolkit-" + java.util.UUID.randomUUID();
    private int request;
    private final String receiverIdentity;
    static final String PREFIX = "urn:x-cast:com.google.cast.";

    CastWire(InetAddress address, int port) throws Exception {
        this(address,port,new CastRequest());
    }
    CastWire(InetAddress address,int port,CastRequest owner)throws Exception{
        this.owner=owner;
        if (!(address.isSiteLocalAddress() || address.isLinkLocalAddress()) || address.isMulticastAddress()
                || port < 1 || port > 65535){owner.close();throw new IOException("Not a local receiver");}
        // Cast LAN receivers use self-signed certificates. This exception is scoped to
        // this socket. DeviceAuth verifies the signing chain and the actual TLS peer before publication.
        SSLContext tls = SSLContext.getInstance("TLS");
        tls.init(null, new TrustManager[]{new X509TrustManager() {
            public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
            public void checkClientTrusted(X509Certificate[] c,String a){}
            public void checkServerTrusted(X509Certificate[] c,String a){}
        }}, null);
        Socket transport=new Socket();
        try {
            // Own the raw transport before connect; canceling it also interrupts TLS I/O.
            owner.attach(transport);
            transport.connect(new InetSocketAddress(address,port),2000);
            if(owner.closed())throw new IOException("Cast request canceled");
            socket=(SSLSocket)tls.getSocketFactory().createSocket(transport,address.getHostAddress(),port,true);
            socket.setSoTimeout(2000);
            socket.startHandshake();
            in=new DataInputStream(socket.getInputStream());
            out=new DataOutputStream(socket.getOutputStream());
            X509Certificate peer = (X509Certificate) socket.getSession().getPeerCertificates()[0];
            receiverIdentity = CastReceiverAuth.authenticate(in, out, peer);
            if (owner.closed()) throw new IOException("Cast request canceled");
        } catch(Exception e){owner.close();throw e;}
    }
    String sourceKey(String service, String target, long session) {
        return "net:" + service + "|" + target + "|" + session + "|" + receiverIdentity;
    }
    static void number(ByteArrayOutputStream out,int n){
        while((n & ~127)!=0){out.write((n&127)|128);n>>>=7;}out.write(n);
    }
    static void field(ByteArrayOutputStream out,int key,String value){
        byte[] data=value.getBytes(StandardCharsets.UTF_8);
        number(out,key*8+2);number(out,data.length);out.write(data,0,data.length);
    }
    void send(String target,String namespace,JSONObject payload)throws Exception{
        if(closed||owner.closed())throw new IOException("Connection closed");
        ByteArrayOutputStream b=new ByteArrayOutputStream();b.write(8);b.write(0);
        field(b,2,sender);field(b,3,target);field(b,4,PREFIX+namespace);b.write(40);b.write(0);field(b,6,payload.toString());
        byte[] bytes=b.toByteArray();out.writeInt(bytes.length);out.write(bytes);out.flush();
    }
    void connect(String target)throws Exception{send(target,"tp.connection",new JSONObject().put("type","CONNECT"));}
    JSONObject query(String target,String namespace)throws Exception{
        int id=++request;
        send(target,namespace,new JSONObject().put("type","GET_STATUS").put("requestId",id));
        return response(target,namespace,id);
    }
    JSONObject command(String target,JSONObject payload)throws Exception{
        int id=++request;payload.put("requestId",id);send(target,"media",payload);
        return response(target,"media",id);
    }
    private JSONObject response(String target,String namespace,int id)throws Exception{
        long until=android.os.SystemClock.elapsedRealtime()+4000;
        for(int frames=0;frames<64 && android.os.SystemClock.elapsedRealtime()<until;frames++){
            int size=in.readInt();if(size<=0||size>65536)throw new IOException("Invalid Cast frame size");
            byte[] bytes=new byte[size];in.readFully(bytes);
            String[] f=decode(bytes);JSONObject p=new JSONObject(f[6]);
            if("PING".equals(p.optString("type")) && (PREFIX+"tp.heartbeat").equals(f[4]))
                send(f[2],"tp.heartbeat",new JSONObject().put("type","PONG"));
            if(target.equals(f[2])&&(PREFIX+namespace).equals(f[4])&&p.optInt("requestId",-1)==id){
                if(p.optString("type").endsWith("STATUS"))return p;
                throw new IOException("Receiver rejected request");
            }
        }
        throw new IOException("No Cast status response");
    }
    static String[] decode(byte[] bytes)throws IOException{
        ByteArrayInputStream b=new ByteArrayInputStream(bytes);String[] fields=new String[7];java.util.Arrays.fill(fields,"");
        while(b.available()>0){int tag=integer(b),wire=tag&7,key=tag>>>3;
            if(key==0)throw new IOException("Invalid field");
            if(wire==0)integer(b);
            else if(wire==2){int n=integer(b);if(n<0||n>b.available())throw new IOException("Truncated field");
                byte[] value=new byte[n];if(b.read(value,0,n)!=n)throw new IOException("Truncated value");
                if(key<fields.length)fields[key]=new String(value,StandardCharsets.UTF_8);
            }else throw new IOException("Unsupported field");
        }return fields;
    }
    private static int integer(ByteArrayInputStream b)throws IOException{
        int result=0;for(int shift=0;shift<35;shift+=7){int n=b.read();if(n<0)throw new IOException("Truncated integer");
            if(shift==28&&(n&240)!=0)throw new IOException("Oversize integer");
            result|=(n&127)<<shift;if((n&128)==0)return result;}
        throw new IOException("Oversize integer");
    }
    public void close(){
        if(closed)return;closed=true;
        owner.close();
    }
}
