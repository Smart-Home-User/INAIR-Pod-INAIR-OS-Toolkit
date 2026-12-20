package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import static app.inairos.toolkit.ManualMediaAddress.Kind.*;

final class ManualMedia1041Checks {
    private final Instrumentation test;
    private final Context app;
    private final InetAddress local;
    ManualMedia1041Checks(Instrumentation test)throws Exception{
        this.test=test;app=test.getTargetContext();
        require(android.os.Build.MODEL.startsWith("sdk_gphone"),"emulator fixture only");
        local=Collections.list(NetworkInterface.getNetworkInterfaces()).stream()
                .flatMap(i->Collections.list(i.getInetAddresses()).stream())
                .filter(a->YouTubeTvWire.privateV4(a.getHostAddress())).findFirst().orElseThrow();
    }
    static void require(boolean yes,String message){if(!yes)throw new AssertionError(message);}
    void cast()throws Exception{
        boolean enabled=AppPreferences.areRemoteCastControlsEnabled(app);
        ManualMediaAddress previous=ManualMediaAddress.read(app,CAST);
        try(ServerSocket receiver=new ServerSocket(0,1,local)){
            receiver.setSoTimeout(9000);
            ManualMediaAddress address=ManualMediaAddress.parse(CAST,local.getHostAddress(),Integer.toString(receiver.getLocalPort()),"");
            test.runOnMainSync(()->{
                AppPreferences.setRemoteCastControlsEnabled(app,true);
                ManualMediaAddress.save(app,CAST,address);
                NetworkCastMedia.visible(app,true);
            });
            require(address.equals(ManualMediaAddress.read(app,CAST)),"saved custom port");
            try(Socket socket=receiver.accept()){
                socket.setSoTimeout(4000);require(socket.getInputStream().read()==22,"TLS handshake must come first");
            }
            require(NetworkCastMedia.keys().stream().noneMatch(key->key.contains("Manual Cast")),"unverified receiver listed as playback");
            for(String host:List.of("127.0.0.1","8.8.8.8","example.local","192.168.4.01","::1"))
                try{ManualMediaAddress.parse(CAST,host,"8009","");throw new AssertionError(host);}catch(IOException expected){}
            test.runOnMainSync(()->ManualMediaAddress.save(app,CAST,null));
            require(ManualMediaAddress.read(app,CAST)==null,"forget address");
        }finally{
            test.runOnMainSync(()->{
                NetworkCastMedia.visible(app,false);
                ManualMediaAddress.save(app,CAST,previous);
                AppPreferences.setRemoteCastControlsEnabled(app,enabled);
            });
        }
    }
    void samsung()throws Exception{
        String host=local.getHostAddress();
        ExecutorService fixture=Executors.newFixedThreadPool(2);
        try(ServerSocket http=new ServerSocket(0,4,local); DatagramSocket discovery=new DatagramSocket(0,local)){
            http.setSoTimeout(11000);discovery.setSoTimeout(8000);
            String origin="http://"+host+":"+http.getLocalPort();
            Future<?> responses=fixture.submit(()->{
                for(int i=0;i<5;i++){
                    try(Socket socket=http.accept()){
                        socket.setSoTimeout(4000);
                        BufferedReader in=new BufferedReader(new InputStreamReader(socket.getInputStream(),StandardCharsets.US_ASCII));
                        String req=in.readLine();String line;
                        while((line=in.readLine())!=null&&!line.isEmpty()){}
                        String path=req.split(" ")[1];require(req.startsWith("GET "),"only a read");
                        boolean desc=path.equals("/device.xml");
                        require(desc||path.equals("/apps/YouTube"),"unexpected request");
                        String body=desc?"<root><device><manufacturer>Samsung</manufacturer><friendlyName>Fixture TV</friendlyName><modelName>Fixture</modelName><UDN>uuid:fixture</UDN></device></root>":
                                "<service><name>YouTube</name><state>running</state></service>";
                        String appOrigin=i==4?"http://192.168.123.9":origin;
                        String msg="HTTP/1.1 200 OK\r\nContent-Length: "+body.length()+"\r\nConnection: close\r\n"
                                +(desc?"Application-URL: "+appOrigin+"/apps\r\n":"")+"\r\n"+body;
                        socket.getOutputStream().write(msg.getBytes(StandardCharsets.US_ASCII));
                    }
                }
                return null;
            });
            Future<?> answer=fixture.submit(()->{
                DatagramPacket packet=new DatagramPacket(new byte[2048],2048);discovery.receive(packet);
                String request=new String(packet.getData(),0,packet.getLength(),StandardCharsets.US_ASCII);
                require(request.contains("HOST: "+host+":"+discovery.getLocalPort()),"targeted search");
                byte[] msg=("HTTP/1.1 200 OK\r\nST: urn:dial-multiscreen-org:service:dial:1\r\nLOCATION: "+origin+"/device.xml\r\n\r\n").getBytes(StandardCharsets.US_ASCII);
                discovery.send(new DatagramPacket(msg,msg.length,packet.getAddress(),packet.getPort()));return null;
            });
            for(int attempt=0;attempt<3;attempt++){
                String path=attempt==0?"":"/device.xml";
                int port=path.isEmpty()?discovery.getLocalPort():http.getLocalPort();
                ManualMediaAddress addr=ManualMediaAddress.parse(SAMSUNG,host,Integer.toString(port),path);
                try(YouTubeTvWire.Call call=new YouTubeTvWire.Call(7500,()->true)){
                    List<YouTubeTvWire.Device> found=YouTubeTvWire.discover(call,addr);
                    require(found.size()==1 && found.get(0).descriptionUrl.equals(origin+"/device.xml"),"validated receiver");
                    require(!YouTubeTvMedia.allowed(found.get(0)),"manual entry cannot consent");
                    require(attempt<2,"accepted different host");
                }catch(IOException expected){
                    if(attempt!=2)throw expected;
                }
            }
            answer.get(3,TimeUnit.SECONDS);responses.get(3,TimeUnit.SECONDS);
            for(String path:List.of("//another","/../admin","/a?secret","/a#x","/%2e%2e/x"))
                try{ManualMediaAddress.parse(SAMSUNG,host,"8080",path);throw new AssertionError(path);}catch(IOException expected){}
        }finally{fixture.shutdownNow();}
    }
}
