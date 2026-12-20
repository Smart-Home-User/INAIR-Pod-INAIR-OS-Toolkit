package app.inairos.toolkit;

import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.*;
import org.java_websocket.WebSocket;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.WebSocketServer;
import org.json.JSONObject;

/** Ephemeral emulator-only TV. Its TLS identity and approval token live for one test. */
final class SamsungFixture extends WebSocketServer implements AutoCloseable {
    final String token=UUID.randomUUID().toString();
    /** False: the TV shows its Allow prompt and never answers. */
    volatile boolean approve=true;
    /** True: the TV goes away (closes the connection) shortly after showing its Allow prompt. */
    volatile boolean leave;
    final List<String> sessions=new CopyOnWriteArrayList<>();
    final BlockingQueue<String> keys=new LinkedBlockingQueue<>();
    final BlockingQueue<String> selectEvents=new LinkedBlockingQueue<>();
    private final CountDownLatch started=new CountDownLatch(1);
    private final SSLServerSocket front;
    private final ExecutorService workers=Executors.newCachedThreadPool();
    volatile String infoBody="{\"device\":{\"PowerState\":\"on\",\"networkType\":\"wireless\",\"wifiMac\":\"02:11:22:33:44:55\"}}";
    volatile int infoStatus=200;
    final BlockingQueue<String> infoHeaders=new LinkedBlockingQueue<>();
    int tvPort(){return front.getLocalPort();}
    SamsungFixture(InetAddress local)throws Exception{
        super(new InetSocketAddress(InetAddress.getLoopbackAddress(),0),1);
        KeyPairGenerator generator=KeyPairGenerator.getInstance("RSA");generator.initialize(2048);
        KeyPair pair=generator.generateKeyPair();
        KeyStore store=KeyStore.getInstance("PKCS12");char[] blank=new char[0];store.load(null,blank);
        store.setKeyEntry("fixture",pair.getPrivate(),blank,new java.security.cert.Certificate[]{WebOs1034Checks.certificate(pair)});
        KeyManagerFactory km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());km.init(store,blank);
        SSLContext tls=SSLContext.getInstance("TLS");tls.init(km.getKeyManagers(),null,null);
        front=(SSLServerSocket)tls.getServerSocketFactory().createServerSocket(0,8,local);
        setConnectionLostTimeout(0);start();
        if(!started.await(5,TimeUnit.SECONDS))throw new java.io.IOException("Emulator TV did not start");
        workers.execute(()->{
            while(!front.isClosed())try{
                Socket socket=front.accept();
                if(socket.getInetAddress().equals(local))workers.execute(()->serve(socket));else socket.close();
            }catch(IOException stopped){return;}
        });
    }
    private void serve(Socket socket){
        try(socket){
            socket.setSoTimeout(10000);
            BufferedInputStream input=new BufferedInputStream(socket.getInputStream());
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            int tail=0;
            while(tail!=0x0d0a0d0a && bytes.size()<8192){
                int next=input.read();if(next<0)return;
                bytes.write(next);tail=(tail<<8)|next;
            }
            if(tail!=0x0d0a0d0a)return;
            String head=bytes.toString("US-ASCII");
            if(head.startsWith("GET /api/v2/ HTTP/1.1\r\n")){
                infoHeaders.offer(head);
                byte[] body=infoBody.getBytes(StandardCharsets.UTF_8);
                OutputStream output=socket.getOutputStream();
                output.write(("HTTP/1.1 "+infoStatus+" fixture\r\nContent-Type: application/json\r\nContent-Length: "+body.length+"\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                output.write(body);output.flush();return;
            }
            if(!head.startsWith("GET /api/v2/channels/samsung.remote.control?"))return;
            try(Socket inner=new Socket(InetAddress.getLoopbackAddress(),getPort())){
                socket.setSoTimeout(0);
                inner.getOutputStream().write(bytes.toByteArray());
                workers.execute(()->{
                    try{pump(inner.getInputStream(),socket.getOutputStream());}
                    catch(IOException ended){/* fixture closing */}
                    finally{try{socket.close();}catch(IOException ignored){}}
                });
                pump(input,inner.getOutputStream());
            }
        }catch(IOException ended){/* test clients can cancel at any stage */}
    }
    private static void pump(InputStream in,OutputStream out)throws IOException{
        byte[] buf=new byte[4096];int count;
        while((count=in.read(buf))>=0){out.write(buf,0,count);out.flush();}
    }
    public void onStart(){started.countDown();}
    public void onOpen(WebSocket socket,ClientHandshake request){
        if(!socket.getRemoteSocketAddress().getAddress().equals(getAddress().getAddress())
                || !request.getResourceDescriptor().startsWith("/api/v2/channels/samsung.remote.control?name=")){socket.close();return;}
        sessions.add(request.getResourceDescriptor());
        if(!approve && leave)workers.execute(()->{
            try{Thread.sleep(800);}catch(InterruptedException stopped){return;}
            socket.close();
        });
        if(approve)socket.send("{\"event\":\"ms.channel.connect\",\"data\":{\"id\":\"fixture\",\"token\":\""+token+"\"}}");
    }
    public void onMessage(WebSocket socket,String text){
        try{
            JSONObject message=new JSONObject(text),params=message.getJSONObject("params");
            if("KEY_ENTER".equals(params.getString("DataOfCmd")))selectEvents.add(params.getString("Cmd"));
            if(message.getString("method").equals("ms.remote.control") && params.getString("Cmd").equals("Click")
                    && params.getString("TypeOfRemote").equals("SendRemoteKey"))keys.add(params.getString("DataOfCmd"));
        }catch(org.json.JSONException invalid){socket.close();}
    }
    public void onClose(WebSocket socket,int code,String reason,boolean remote){}
    volatile String lastError="";
    public void onError(WebSocket socket,Exception error){lastError=error.getClass().getSimpleName()+": "+error.getMessage();}
    public void close()throws Exception{front.close();stop(1000);workers.shutdownNow();}
}
