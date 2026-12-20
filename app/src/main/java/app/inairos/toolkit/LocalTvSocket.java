package app.inairos.toolkit;

import android.content.Context;
import android.util.Base64;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.drafts.Draft_6455;
import org.java_websocket.handshake.ServerHandshake;
import org.java_websocket.protocols.Protocol;
import org.json.*;
import java.io.IOException;
import java.net.*;
import java.security.*;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.*;

/** LAN-bound, TLS-only WebSocket. A saved receiver must match its accepted public key. */
class LocalTvSocket implements AutoCloseable {
    private final Socket raw = new Socket(Proxy.NO_PROXY);
    private final BlockingQueue<String> incoming = new ArrayBlockingQueue<>(8);
    private volatile boolean ignoreEvents;
    boolean closed;
    /** Closed because the TV sent more than Toolkit takes (not Toolkit giving up on its own). */
    volatile boolean dropped;
    void disconnected(){ }
    /** Handles a message that answers no request. */
    boolean notice(String message){return false;}
    WebSocketClient client;
    private String peerPin;

    @Override public synchronized void close() {
        closed=true;
        try { raw.close(); } catch(IOException ignored) { }
        incoming.clear(); incoming.offer("");
    }
    final synchronized void send(JSONObject message) throws IOException {
        if (closed || client==null || !client.isOpen()) throw new IOException();
        client.send(message.toString());
    }
    private volatile int pongs;
    /**
     * Waits up to {@code ms} for sent messages to reach the TV, so closing right after a send doesn't drop one: the
     * TV's answer to a ping comes after everything sent before it. A TV that doesn't answer pings gets the whole wait.
     */
    final boolean drained(long ms)throws InterruptedException{
        long end=android.os.SystemClock.elapsedRealtime()+ms;
        WebSocketClient ws=client;
        if(ws==null || closed)return false;
        int before=pongs;
        try{ws.sendPing();}catch(RuntimeException notOpen){return false;}
        while(pongs==before){
            if(closed || !ws.isOpen())return false;
            if(android.os.SystemClock.elapsedRealtime()>=end)return !ws.hasBufferedData();
            Thread.sleep(10);
        }
        return !closed && ws.isOpen();
    }
    final void ignoreFurtherEvents(){ignoreEvents=true;incoming.clear();}
    String pin(){return peerPin;}
    /** The TV accepted the connection, so its network is awake. */
    final boolean reached(){return raw.isConnected();}

    final void open(Context c,InetAddress address,int port,String expectedPin,String path,String query) throws Exception {
        open(c,address,port,expectedPin,path,query,0);
    }
    final void open(Context c,InetAddress address,int port,String expectedPin,String path,String query,long requiredLan) throws Exception {
        android.net.Network network=WebOsDiscovery.lan(c);
        if(requiredLan!=0 && network.getNetworkHandle()!=requiredLan)
            throw new WebOsDiscovery.SearchFailure(WebOsDiscovery.Stage.CHANGED,null);
        network.bindSocket(raw);
        raw.connect(new InetSocketAddress(address,port),3500);
        secureChannel(address.getHostAddress(),port,expectedPin,path,query);
    }
    final SSLSocket openPinnedHttp(android.net.Network network,WebOsEndpoint tv,String pin,YouTubeTvWire.Call call)throws Exception{
        if(pin==null || !pin.matches("[A-Za-z0-9+/]{43}="))throw new IOException("Missing paired TV identity");
        return openHttp(network,tv.address(),tv.port(),pin,call);
    }
    /** Without a saved key, the key is remembered from a pairing the owner confirms with a code. */
    final SSLSocket openHttp(android.net.Network network,InetAddress host,int port,String pin,YouTubeTvWire.Call call)throws Exception{
        call.attach(raw);
        try{
            network.bindSocket(raw);
            raw.connect(new InetSocketAddress(host,port),call.left(1800));
        }catch(IOException refused){call.detach(raw);throw refused;}
        return secureSocket(host.getHostAddress(),port,pin);
    }
    @android.annotation.SuppressLint("CustomX509TrustManager") // Uses the owner-approved public key pin for both TV sockets.
    private SSLSocket secureSocket(String host,int port,String expectedPin) throws Exception {
        raw.setSoTimeout(4500);
        SSLContext tls=SSLContext.getInstance("TLS");
        tls.init(null,new TrustManager[]{new X509TrustManager(){
            public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
            public void checkClientTrusted(X509Certificate[] chain,String auth) throws CertificateException {throw new CertificateException();}
            public void checkServerTrusted(X509Certificate[] chain,String auth) throws CertificateException {
                if(chain==null || chain.length==0) throw new CertificateException();
                try {
                    String seen=Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(chain[0].getPublicKey().getEncoded()),Base64.NO_WRAP);
                    if(expectedPin!=null && !expectedPin.equals(seen))throw new CertificateException("TV identity changed");
                    peerPin=seen;
                } catch(NoSuchAlgorithmException unavailable){throw new CertificateException(unavailable);}
            }
        }},null);
        SSLSocket socket=(SSLSocket)tls.getSocketFactory().createSocket(raw,host,port,true);
        List<String> protocols=new ArrayList<>(Arrays.asList(socket.getEnabledProtocols()));
        protocols.retainAll(Arrays.asList("TLSv1.2","TLSv1.3"));
        socket.setEnabledProtocols(protocols.toArray(new String[0]));
        socket.startHandshake();
        if(peerPin==null)throw new IOException();
        return socket;
    }
    private void secureChannel(String host,int port,String expectedPin,String path,String query) throws Exception {
        SSLSocket socket=secureSocket(host,port,expectedPin);
        socket.setSoTimeout(0);
        Draft_6455 draft=new Draft_6455(Collections.emptyList(),List.of(new Protocol("")),32768);
        WebSocketClient ws=new WebSocketClient(new URI("wss",null,host,port,path,query,null),draft){
            @Override protected void onSetSSLParameters(SSLParameters params){ /* TLS peer verified above on this exact socket. */ }
            public void onOpen(ServerHandshake h){ }
            public void onMessage(String value){if(value.length()>32768 || (!notice(value) && !ignoreEvents && !incoming.offer(value))){dropped=true;LocalTvSocket.this.close();}}
            public void onError(Exception e){incoming.offer("");}
            public void onClose(int code,String reason,boolean remote){incoming.offer("");disconnected();}
            @Override public void onWebsocketPong(org.java_websocket.WebSocket conn,org.java_websocket.framing.Framedata f){pongs++;}
        };
        synchronized(this){if(closed)throw new IOException();client=ws;}
        ws.setConnectionLostTimeout(0);
        ws.setSocket(socket);
        ws.connect();
        long deadline=android.os.SystemClock.elapsedRealtime()+3500;
        while(!ws.isOpen()){
            if(ws.isClosed() || raw.isClosed() || android.os.SystemClock.elapsedRealtime()>=deadline)throw new IOException();
            Thread.sleep(15);
        }
    }

    final JSONObject next(long deadline) throws Exception {
        String value=incoming.poll(Math.max(0,deadline-android.os.SystemClock.elapsedRealtime()),TimeUnit.MILLISECONDS);
        if(value==null||value.isEmpty())throw new IOException();
        return new JSONObject(value);
    }
}
