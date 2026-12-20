package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.SystemClock;
import org.json.*;
import javax.net.ssl.*;
import javax.security.auth.x500.X500Principal;
import java.net.*;
import java.io.*;
import java.lang.reflect.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/** Synthetic TV on emulator loopback, with a newly generated test identity for each run. */
final class WebOs1034Checks {
    private final Instrumentation test;
    private final Context app;
    private final String host="192.168.10.77";
    private final String alias="webos_fixture_"+UUID.randomUUID();
    private final CountDownLatch approve=new CountDownLatch(1);
    private volatile boolean prompted;
    private int fixtureRemotePort=3001;
    private volatile Throwable transportFailure;
    private final AtomicInteger registrations=new AtomicInteger();
    private final List<String> commands=new CopyOnWriteArrayList<>();
    private final ExecutorService clients=Executors.newCachedThreadPool();
    private final List<Runnable> watchers=new CopyOnWriteArrayList<>();
    /** The TV announces a change, as when its own remote is used. */
    private void announce(){for(Runnable watcher:watchers)watcher.run();}
    private final List<String> navKeys=new CopyOnWriteArrayList<>();
    /** The TV leaves Live TV as soon as a typed key arrives. */
    private volatile boolean leaveAfterKey;
    private SSLServerSocket tv;
    private Thread responder;
    private final String fixtureKey=UUID.randomUUID().toString();
    WebOs1034Checks(Instrumentation t){test=t;app=t.getTargetContext();}
    private static void require(boolean value,String detail){if(!value)throw new AssertionError(detail);}
    private static void until(BooleanSupplier condition,String reason) throws Exception {
        long end=SystemClock.elapsedRealtime()+6500;
        while(!condition.getAsBoolean() && SystemClock.elapsedRealtime()<end)Thread.sleep(20);
        require(condition.getAsBoolean(),reason);
    }
    void setupAndWake() throws Exception {
        Context c=app;
        boolean enabled=AppPreferences.areRemoteCastControlsEnabled(c);
        AppPreferences.setRemoteCastControlsEnabled(c,true);
        String id=null,samsungId=null;
        try{
            for(String target:List.of(WidgetSetupHandoff.TARGET_WIDGET,WidgetSetupHandoff.TARGET_WALLPAPER,WidgetSetupHandoff.TARGET_TV)){
                WidgetSetupHandoff.clear(c);WidgetSetupHandoff.displayEdge(c,false);
                if(target.equals(WidgetSetupHandoff.TARGET_TV))
                    WidgetSetupHandoff.requestTv(c,new LgRemoteController.ForegroundSearch(null,"",false,""));
                else WidgetSetupHandoff.request(c,target);
                require(WidgetSetupHandoff.store(c).getBoolean("awaiting_display",false),"fixture must begin without an external display");
                require(WidgetSetupHandoff.helperObservedAttachment(c),"setup must own its attachment");
                WidgetSetupHandoff.displayEdge(c,true);
                WidgetSetupHandoff.clear(c);
                require(WidgetSetupHandoff.helperObservedAttachment(c),"consuming setup must not unblock its attachment");
                WidgetSetupHandoff.displayEdge(c,false);
                require(!WidgetSetupHandoff.helperObservedAttachment(c),"next ordinary connection must run");
            }
            WidgetSetupHandoff.request(c);
            require(WidgetSetupHandoff.helperObservedAttachment(c),"pending explicit setup");
            WidgetSetupHandoff.displayEdge(c,false);
            require(WidgetSetupHandoff.helperObservedAttachment(c),"late helper query observes pending work");
            WidgetSetupHandoff.clear(c);
            require(!WidgetSetupHandoff.helperObservedAttachment(c),"cancel before attach");
            WidgetSetupHandoff.request(c);
            WidgetSetupHandoff.store(c).edit().putLong("deadline",SystemClock.elapsedRealtime()-1).commit();
            require(!WidgetSetupHandoff.helperObservedAttachment(c),"expired request");
            byte[] bytes=TvWake.packet("021122334455");
            require(bytes.length==102,"wake packet length");
            for(int i=0;i<6;i++)require(bytes[i]==(byte)255,"wake sync");
            byte[] address={2,17,34,51,68,85};
            for(int i=6;i<bytes.length;i++)require(bytes[i]==address[(i-6)%6],"wake payload");
            for(String invalid:List.of("000000000000","FFFFFFFFFFFF","010000000002","00G000000000","00")){
                try{TvWake.packet(invalid);throw new AssertionError("invalid wake address accepted");}catch(IOException expected){}
            }
            InetAddress local=InetAddress.getByName("192.168.29.5");
            require(TvWake.broadcast(local,24,InetAddress.getByName("192.168.29.8")).getHostAddress().equals("192.168.29.255"),"local broadcast");
            try{TvWake.broadcast(local,1,InetAddress.getByName("192.168.29.8"));throw new AssertionError("limited broadcast accepted");}
            catch(IOException expected){}
            for(String outside:List.of("192.168.30.8","192.168.29.255","192.168.29.0","192.168.29.5")){
                try{TvWake.broadcast(local,24,InetAddress.getByName(outside));throw new AssertionError("wrong subnet or non-host accepted");}catch(IOException expected){}
            }
            String pin=android.util.Base64.encodeToString(new byte[32],android.util.Base64.NO_WRAP);
            id=WebOsDevices.save(c,"192.168.29.8",pin,"synthetic-media");
            samsungId=SamsungTv.save(c,"192.168.29.9:8002",pin,"test-token",()->true);
            for(String key:List.of(id,samsungId)){
                TvWake.configure(c,key,"021122334455");TvWake.rename(c,key,"Lounge TV");
                require(TvWake.configured(c,key),"wake address persisted");
                require("Lounge TV".equals(key.equals(id)?WebOsDevices.label(c,key):SamsungTv.label(c,key)),"saved device name");
                TvWake.configure(c,key,"");require(!TvWake.configured(c,key),"wake disabled");
            }
            JSONArray power=WebOsWire.registration(null,true,true).getJSONObject("payload").getJSONObject("manifest").getJSONArray("permissions");
            require(power.length()==1 && "CONTROL_POWER".equals(power.getString(0)),"separate power permission");
            require(!WebOsWire.registration(null,true).toString().contains("CONTROL_POWER"),"regular remote grant stays scoped");
        }finally{
            if(id!=null)WebOsDevices.forget(c,id);
            if(samsungId!=null)SamsungTv.forget(c,samsungId);
            WidgetSetupHandoff.clear(c);WidgetSetupHandoff.displayEdge(c,false);
            AppPreferences.setRemoteCastControlsEnabled(c,enabled);
        }
    }
    void powerPreview() throws Exception {
        int[] keys=new int[LgRemotePanel.LENGTH];
        keys[0]=LgRemotePanel.CONTROLS;
        int token=LgRemotePanel.MIN_TOKEN;
        for(int slot:new int[]{LgRemotePanel.DEVICE,LgRemotePanel.INPUT,LgRemotePanel.POWER,LgRemotePanel.NAVIGATE,
                LgRemotePanel.MUTE,LgRemotePanel.VOL_UP,LgRemotePanel.VOL_DOWN,LgRemotePanel.CHANNEL_UP,LgRemotePanel.CHANNEL_DOWN})keys[slot]=++token;
        require(LgRemotePanel.slot(keys,308,158)==LgRemotePanel.POWER,"Power is missing from the upper-right control");
        screenshot("power-face",new LgRemotePanel.Frame(keys,"TV Remote","Living room TV","Hold Source to choose",
                new String[0],"24","Live TV",true,false,1,1),WidgetPages.TV_REMOTE);
        Arrays.fill(keys,0);keys[0]=LgRemotePanel.NAV;
        for(int i=1;i<=8;i++)keys[i]=++token;
        keys[LgRemotePanel.NAVIGATE]=++token;keys[LgRemotePanel.SETTINGS]=++token;
        require(LgRemotePanel.slot(keys,338,318)==LgRemotePanel.SETTINGS,"Settings hit target");
        screenshot("settings-face",new LgRemotePanel.Frame(keys,"Navigation","Living room TV","",
                new String[0],"","",false,false,1,1),WidgetPages.TV_REMOTE);
        keys[LgRemotePanel.SETTINGS]=0;keys[LgRemotePanel.MENU]=++token;
        require(LgRemotePanel.slot(keys,338,318)==LgRemotePanel.MENU,"Menu hit target");
        screenshot("menu-face",new LgRemotePanel.Frame(keys,"Navigation","Samsung TV","",
                new String[0],"","",false,false,1,1),WidgetPages.TV_REMOTE);
    }
    void retryAddress() throws Exception {
        boolean wasEnabled=AppPreferences.areRemoteCastControlsEnabled(app);
        AppPreferences.setRemoteCastControlsEnabled(app,true);
        List<String> attempts=new CopyOnWriteArrayList<>();
        AtomicInteger searches=new AtomicInteger();
        WebOsPairing flow=new WebOsPairing(app,()->{},new WebOsPairing.NetworkAccess(){
            public List<String> search(Context c,BooleanSupplier active){
                searches.incrementAndGet();
                return List.of();
            }
            public void connect(WebOsWire wire,Context c,String host) throws IOException{
                attempts.add(host);
                throw new WebOsDiscovery.SearchFailure(WebOsDiscovery.Stage.BLOCKED,null);
            }
        });
        try{
            String ip="192.168.10.113",port="3301",endpoint=ip+":"+port;
            flow.manual(ip,port);
            until(flow::networkBlocked,"Fixture reached the policy block");
            WebOsPairing.Row retry=flow.rows().stream().filter(row->row.title().equals("Retry this address"))
                    .findFirst().orElseThrow(()->new AssertionError("Missing retry for the selected LG address"));
            require(endpoint.equals(retry.detail()),"Retry shows the chosen secure port");
            flow.choose(retry.id());
            until(()->attempts.size()==2 && flow.networkBlocked(),"Second attempt completed");
            require(attempts.equals(List.of(endpoint,endpoint)) && searches.get()==0,"Retry only the selected address");
            flow.choose(retry.id());
            require(attempts.size()==2,"A stale retry cannot repeat pairing");
            flow.choose(flow.rows().stream().filter(row->row.title().equals("Search again")).findFirst().get().id());
            until(()->flow.rows().stream().anyMatch(row->row.title().equals("No LG TVs found")),"Fresh discovery completed");
            require(searches.get()==1 && flow.retryTarget().isEmpty() &&
                    flow.rows().stream().noneMatch(row->row.title().equals("Retry this address")),"Discovery drops the old target");
        }finally{
            flow.close();
            AppPreferences.setRemoteCastControlsEnabled(app,wasEnabled);
        }
    }
    // The synthetic server needs an exportable TLS signing key. Keep it in RAM for this run only.
    private static byte[] der(int tag,byte[]... values)throws IOException{
        ByteArrayOutputStream body=new ByteArrayOutputStream(),out=new ByteArrayOutputStream();
        for(byte[] value:values)body.write(value);int n=body.size();out.write(tag);
        if(n<128)out.write(n);else if(n<256){out.write(0x81);out.write(n);}
        else{out.write(0x82);out.write(n>>>8);out.write(n);}
        body.writeTo(out);return out.toByteArray();
    }
    static X509Certificate certificate(KeyPair pair)throws Exception{
        byte[] algorithm=der(0x30,der(6,new byte[]{42,(byte)134,72,(byte)134,(byte)247,13,1,1,11}),der(5));
        byte[] name=new X500Principal("CN=Loopback media test").getEncoded();
        byte[] validity=der(0x30,der(23,"240101000000Z".getBytes(java.nio.charset.StandardCharsets.US_ASCII)),
                der(23,"490101000000Z".getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
        byte[] body=der(0x30,der(2,new byte[]{1}),algorithm,name,validity,name,pair.getPublic().getEncoded());
        Signature signer=Signature.getInstance("SHA256withRSA");signer.initSign(pair.getPrivate());signer.update(body);
        byte[] encoded=der(0x30,body,algorithm,der(3,new byte[]{0},signer.sign()));
        return (X509Certificate)java.security.cert.CertificateFactory.getInstance("X509").generateCertificate(new ByteArrayInputStream(encoded));
    }
    static String playbackIcons() {
        final int play=MediaWidgetLayout.PLAY, pause=MediaWidgetLayout.PAUSE;
        long flags = 6|8|64|MediaWidgetLayout.SPLIT|MediaWidgetLayout.ONCE;
        int x = (int) MediaWidgetLayout.CENTER_X, y = (int) MediaWidgetLayout.CENTER_Y;
        Bitmap image = Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
        try {
            android.graphics.Canvas canvas = new android.graphics.Canvas(image);
            MediaWidgetArtwork.controls(canvas,flags,true,0);
            require(image.getPixel((int) MediaWidgetLayout.TRACK_LEFT,(int) MediaWidgetLayout.TRACK_Y)==0,"previous is hidden");
            require(image.getPixel((int) MediaWidgetLayout.x(4,flags),(int) MediaWidgetLayout.y(4,flags))!=0,"rewind is shown");
            require(image.getPixel(x-35,y)==PodKeyArtwork.PLAY && image.getPixel(x+27,y)==PodKeyArtwork.PLAY,"Play and Pause share one capsule");
            int left=image.getPixel(x-50,y), right=image.getPixel(x+50,y);
            MediaWidgetArtwork.pressed(canvas,flags,play);
            require(image.getPixel(x-50,y)!=left && image.getPixel(x+50,y)==right,"helper Play feedback");
            MediaWidgetArtwork.pressed(canvas,flags,pause);
            require(image.getPixel(x-50,y)==left && image.getPixel(x+50,y)!=right,"helper Pause feedback");
        } finally { image.recycle(); }
        require(MediaWidgetLayout.actionAt(x-55,y,flags)==play && MediaWidgetLayout.actionAt(x+55,y,flags)==pause,
                "full Play and Pause touch areas");
        require(MediaWidgetLayout.actionAt(x-1,y,flags)==play && MediaWidgetLayout.actionAt(x+1,y,flags)==pause,
                "opposite sides of divider");
        require(MediaWidgetLayout.actionAt(x+66,y,flags)==-1 && MediaWidgetLayout.actionAt(x,y+40,flags)==-1,
                "outside touch area");
        require(MediaWidgetLayout.actionAt(x-14,y,6)==1 && MediaWidgetLayout.actionAt(x+14,y,6)==1,
                "standard media toggle");
        MediaControlPress press = new MediaControlPress();
        press.pointer(0,x-3,y,true,flags,0);
        require(press.highlighted(1)==play,"Play touch");
        press.pointer(2,x+3,y,true,flags,2);
        require(press.highlighted(3)==0,"crossing divider cancels");
        return "PASS: one capsule with Play and Pause, full tap areas and feedback on one side";
    }

    private void startTv()throws Exception{
        KeyPairGenerator generator=KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);KeyPair pair=generator.generateKeyPair();
        PrivateKey priv=pair.getPrivate();X509Certificate cert=certificate(pair);
        X509ExtendedKeyManager manager=new X509ExtendedKeyManager(){
            public String chooseServerAlias(String type,java.security.Principal[] issuers,Socket s){return "RSA".equals(type)?alias:null;}
            public String chooseEngineServerAlias(String type,java.security.Principal[] issuers,SSLEngine e){return chooseServerAlias(type,issuers,null);}
            public X509Certificate[] getCertificateChain(String a){return alias.equals(a)?new X509Certificate[]{cert}:null;}
            public PrivateKey getPrivateKey(String a){return alias.equals(a)?priv:null;}
            public String[] getServerAliases(String type,java.security.Principal[] issuers){return "RSA".equals(type)?new String[]{alias}:null;}
            public String chooseClientAlias(String[] t,java.security.Principal[] i,Socket s){return null;}
            public String[] getClientAliases(String t,java.security.Principal[] i){return null;}
        };
        SSLContext ssl=SSLContext.getInstance("TLSv1.2");ssl.init(new KeyManager[]{manager},null,null);
        tv=(SSLServerSocket)ssl.getServerSocketFactory().createServerSocket(0,2,InetAddress.getLoopbackAddress());
        tv.setEnabledProtocols(new String[]{"TLSv1.2"});
        responder=new Thread(()->{
            while(!tv.isClosed()){
                try{
                    SSLSocket socket=(SSLSocket)tv.accept();
                    clients.execute(()->{
                        try(socket){socket.setSoTimeout(90000);socket.startHandshake();serve(socket);}
                        catch(EOFException disconnected){ /* End of fixture connection. */ }
                        catch(Exception failure){if(!tv.isClosed())transportFailure=failure;}
                    });
                }catch(Exception failure){if(!tv.isClosed())transportFailure=failure;}
            }
        },"LG media fixture");responder.start();
    }
    private void serve(Socket socket)throws Exception{
        DataInputStream input=new DataInputStream(socket.getInputStream());DataOutputStream output=new DataOutputStream(socket.getOutputStream());
        StringBuilder headers=new StringBuilder();
        while(headers.length()<8192 && !headers.toString().endsWith("\r\n\r\n"))headers.append((char)input.readUnsignedByte());
        String key="";
        for(String header:headers.toString().split("\r\n")){
            if(header.toLowerCase(Locale.ROOT).startsWith("sec-websocket-key:"))key=header.substring(header.indexOf(':')+1).trim();
        }
        require(!key.isEmpty(),"WebSocket upgrade");
        String accept=android.util.Base64.encodeToString(MessageDigest.getInstance("SHA-1").digest(
                (key+"258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(java.nio.charset.StandardCharsets.US_ASCII)),android.util.Base64.NO_WRAP);
        output.writeBytes("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: "+accept+"\r\n\r\n");output.flush();
        boolean openInputs=false;
        while(true){
            int op=input.readUnsignedByte();if((op&15)==8)return;
            int length=input.readUnsignedByte();require((length&128)!=0,"masked client frame");length&=127;
            if(length==126)length=input.readUnsignedShort();require(length<4096 && length!=127,"fixture frame size");
            byte[] mask=new byte[4],text=new byte[length];input.readFully(mask);input.readFully(text);
            for(int j=0;j<length;j++)text[j]^=mask[j%4];
            String message=new String(text,java.nio.charset.StandardCharsets.UTF_8);
            if(message.startsWith("type:")){navKeys.add(message);if(leaveAfterKey)foreground="example.streaming.app";continue;}
            JSONObject request=new JSONObject(message);
            if("register".equals(request.getString("type"))){
                registrations.incrementAndGet();
                JSONObject payload=request.getJSONObject("payload");
                if(payload.getJSONObject("manifest").getJSONArray("permissions").toString().equals("[\"READ_NETWORK_STATE\"]"))networkDenied=false;
                openInputs=payload.getJSONObject("manifest").getJSONArray("permissions").toString().contains("\"LAUNCH\"");
                if(payload.has("client-key"))require(fixtureKey.equals(payload.getString("client-key")),"wrong stored key");
                else{
                    reply(output,new JSONObject().put("type","response").put("id","pair").put("payload",new JSONObject().put("pairingType","PROMPT")).toString());
                    prompted=true;require(approve.await(8,TimeUnit.SECONDS),"TV approval timed out");
                }
                reply(output,registered());
            }else if("subscribe".equals(request.getString("type"))){
                JSONObject push=new JSONObject().put("id",request.getString("id")).put("type","response");
                Runnable send=()->{
                    try{reply(output,push.put("payload",receiver(request)).toString());}
                    catch(IOException closed){ /* This connection ended. */ }
                    catch(Exception failure){transportFailure=failure;}
                };
                watchers.add(send);send.run();
            }else{
                commands.add(request.getString("uri"));
                if(strictInputs && (request.getString("uri").endsWith("system.launcher/launch") && !openInputs
                        || request.getString("uri").endsWith("tv/switchInput") && (!openInputs || refuseSwitch))){
                    reply(output,new JSONObject().put("id",request.getString("id")).put("type","error").put("error","401 insufficient permissions").toString());continue;
                }
                if(networkDenied && request.getString("uri").endsWith("connectionmanager/getinfo")){
                    reply(output,new JSONObject().put("id",request.getString("id")).put("type","error").put("error","401 insufficient permissions").toString());continue;
                }
                reply(output,new JSONObject().put("id",request.getString("id")).put("type","response").put("payload",receiver(request)).toString());
            }
        }
    }
    private static void reply(DataOutputStream output,String data)throws IOException{
        byte[] bytes=data.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        synchronized(output){
            output.writeByte(0x81);
            if(bytes.length<126)output.writeByte(bytes.length);else{output.writeByte(126);output.writeShort(bytes.length);}
            output.write(bytes);output.flush();
        }
    }
    private String registered()throws Exception{return new JSONObject().put("id","pair").put("type","registered")
            .put("payload",new JSONObject().put("client-key",fixtureKey)).toString();}
    private void channel(WebOsWire wire,String pin)throws Exception{
        Field field=LocalTvSocket.class.getDeclaredField("raw");field.setAccessible(true);
        Socket socket=(Socket)field.get(wire);
        socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(),tv.getLocalPort()),3000);
        Method method=LocalTvSocket.class.getDeclaredMethod("secureChannel",String.class,int.class,String.class,String.class,String.class);method.setAccessible(true);
        method.invoke(wire,"127.0.0.1",tv.getLocalPort(),pin,"/",null);
    }
    private void capture(String name,String[] state){
        test.runOnMainSync(()->{
            Bitmap bitmap=PodWidgetDeckActivity.renderPageBitmap(app,state,"",null,1);
            File folder=new File(app.getExternalFilesDir(null),"audit/webos1034");
            require(folder.isDirectory()||folder.mkdirs(),"preview directory");
            try(FileOutputStream out=new FileOutputStream(new File(folder,name+".png"))){require(bitmap.compress(Bitmap.CompressFormat.PNG,100,out),"preview");}
            catch(IOException failure){throw new AssertionError(failure);}finally{bitmap.recycle();}
        });
    }
    private static Field field(String name)throws Exception{Field f=RemoteCastNotificationService.class.getDeclaredField(name);f.setAccessible(true);return f;}
    String run() throws Exception {return run(false);}
    private static final String POINTER_PATH="/resources/8d05b9ab4e1a5e4e7ee9/netinput.pointer.sock";
    private volatile int volume=24;
    private volatile boolean muted, rejectNextSource;
    private volatile String foreground="com.webos.app.livetv";
    private volatile String chosenInput="";
    private volatile boolean strictInputs,refuseSwitch,refuseChannel;
    private volatile String openedChannel="";
    private String inputApp(String id){return (strictInputs?"com.webos.app.":"")+(id.equals("HDMI_1")?"hdmi1":"hdmi2");}
    private volatile boolean networkDenied=true;
    private volatile String reportedPower="Active";
    private JSONObject receiver(JSONObject request)throws Exception{
        String uri=request.getString("uri").substring(7);
        JSONObject data=new JSONObject().put("returnValue",true),args=request.optJSONObject("payload");
        switch(uri){
            case "com.webos.service.networkinput/getPointerInputSocket" -> data.put("socketPath","wss://"+host+":"+fixtureRemotePort+POINTER_PATH);
            case "com.webos.service.tvpower/power/getPowerState" -> data.put("state",reportedPower);
            case "com.webos.service.connectionmanager/getinfo" -> data.put("wiredInfo",new JSONObject().put("macAddress","02:11:22:33:44:55"))
                    .put("wifiInfo",new JSONObject().put("macAddress","01:00:00:00:00:00"));
            case "audio/getVolume" -> data.put("volumeStatus",new JSONObject().put("volume",volume));
            case "audio/getStatus" -> data.put("mute",muted);
            case "audio/volumeUp" -> volume++;
            case "audio/volumeDown" -> volume--;
            case "audio/setMute" -> muted=args.getBoolean("mute");
            case "com.webos.applicationManager/getForegroundAppInfo" -> data.put("appId",foreground);
            case "tv/openChannel" -> {
                if(refuseChannel)return data.put("returnValue",false);
                openedChannel=args.getString("channelNumber");
            }
            case "tv/getCurrentChannel" -> data.put("channelId","1");
            case "tv/getExternalInputList" -> data.put("devices",new JSONArray()
                    .put(new JSONObject().put("id","HDMI_1").put("label","HDMI 1").put("appId",inputApp("HDMI_1")))
                    .put(new JSONObject().put("id","AV_1").put("label","AV").put("connected",false))
                    .put(new JSONObject().put("id","HDMI_2").put("label","HDMI 2").put("appId",inputApp("HDMI_2"))));
            case "tv/switchInput" -> {
                if(rejectNextSource){rejectNextSource=false;return data.put("returnValue",false);}
                chosenInput=args.getString("inputId");foreground=inputApp(chosenInput);
            }
            case "system.launcher/launch" -> foreground=args.getString("id");
            default -> { }
        }
        return data;
    }
    private void tap(LgRemoteController controller,int slot){
        int token=controller.frame().keys()[slot];require(LgRemotePanel.token(token),"disabled slot "+slot+" on "+controller.frame().title()+" "+java.util.Arrays.toString(controller.frame().rows()));
        test.runOnMainSync(()->controller.act(token));
    }
    private void screenshot(String name,LgRemotePanel.Frame frame,int page){
        test.runOnMainSync(()->{
            PodWidgetDeckActivity.DeckState deck=PodWidgetDeckActivity.DeckState.empty();deck.tvRemote=frame;
            Bitmap image=PodWidgetDeckActivity.renderPageBitmap(app,new String[0],"",deck,page);
            File folder=new File(app.getExternalFilesDir(null),"audit/remote1036");
            require(folder.isDirectory()||folder.mkdirs(),"capture folder");
            try(FileOutputStream output=new FileOutputStream(new File(folder,name+".png"))){require(image.compress(Bitmap.CompressFormat.PNG,100,output),"capture failed");}
            catch(IOException e){throw new AssertionError(e);}finally{image.recycle();}
        });
    }
    private void helperHost(LgRemotePanel.Frame frame){
        java.util.List<Integer> received=new ArrayList<>();
        test.runOnMainSync(()->{
            PodWidgetDeckWindowView.Host host=(PodWidgetDeckWindowView.Host)java.lang.reflect.Proxy.newProxyInstance(
                    getClass().getClassLoader(),new Class<?>[]{PodWidgetDeckWindowView.Host.class},(o,m,args)->{
                if("onWidgetAction".equals(m.getName()))received.add((Integer)args[0]);
                if(m.getReturnType()==boolean.class)return false;
                if(m.getReturnType()==int.class)return 0;
                if(m.getReturnType()==long.class)return 0L;
                return null;
            });
            PodWidgetDeckWindowView view=new PodWidgetDeckWindowView(app,host);view.layout(0,0,416,416);
            view.setEnabledPages(new int[]{13});view.showPage(13);
            touch(view,0,208,276);touch(view,1,208,276);
            require(view.getPage()==WidgetPages.TV_REMOTE,"helper enters TV Remote");
            view.setTvRemoteKeys(frame.keys());touch(view,0,108,329);touch(view,1,108,329);
            require(received.contains(frame.keys()[LgRemotePanel.VOL_DOWN]),"helper dispatches captured token");
            int count=received.size();touch(view,0,108,329);int[] replaced=frame.keys().clone();replaced[LgRemotePanel.VOL_DOWN]++;
            view.setTvRemoteKeys(replaced);touch(view,1,108,329);require(received.size()==count,"helper discarded stale row");
            touch(view,0,96,54);touch(view,1,96,54);require(view.getPage()==13,"helper returns to launcher");
        });
    }
    private static void touch(PodWidgetDeckWindowView view,int action,int x,int y){
        long now=SystemClock.uptimeMillis();android.view.MotionEvent event=android.view.MotionEvent.obtain(now,now,action,x,y,0);
        try{view.onTouchEvent(event);}finally{event.recycle();}
    }
    private void remoteUi(String id)throws Exception{
        Socket[] navChannels=new Socket[2];
        AppPreferences.HapticStrength originalStrength=AppPreferences.getHapticStrength(app);
        java.util.concurrent.atomic.AtomicInteger ticks=new java.util.concurrent.atomic.AtomicInteger();
        Context observed=new android.content.ContextWrapper(app){
            @Override public Context getApplicationContext(){return this;}
            @Override public Object getSystemService(String name){
                if(Context.VIBRATOR_SERVICE.equals(name)){ticks.incrementAndGet();return null;}
                return super.getSystemService(name);
            }
        };
        java.util.concurrent.CountDownLatch paused=new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicBoolean pauseNext=new java.util.concurrent.atomic.AtomicBoolean();
        LgRemotePanel.Press contact=new LgRemotePanel.Press();
        AtomicInteger wakes=new AtomicInteger();
        LgRemoteController[] owner=new LgRemoteController[1];
        LgRemoteController ctrl=new LgRemoteController(observed,()->{
            if(owner[0]!=null)contact.frame(owner[0].frame().keys());
        },new LgRemoteController.Connector(){
            public void wake(Context c,String id,java.util.function.BooleanSupplier current){
                require(current.getAsBoolean() && TvWake.configured(c,id),"wake must reference the configured selected TV");
                reportedPower="Active";wakes.incrementAndGet();
            }
            public void connect(WebOsWire wire,Context c,String ip,String pin)throws Exception{
                if(pauseNext.getAndSet(false)){paused.await(3,java.util.concurrent.TimeUnit.SECONDS);throw new IOException();}
                channel(wire,pin);Field raw=LocalTvSocket.class.getDeclaredField("raw");raw.setAccessible(true);
                if(!Thread.currentThread().getName().equals("LG remote"))navChannels[0]=(Socket)raw.get(wire);
            }
            public void pointer(WebOsWire wire,Context c,String ip,String pin,String endpoint)throws Exception{
                require(WebOsWire.pointerPath(ip,endpoint).equals(POINTER_PATH),"pointer recipient");channel(wire,pin);
                Field raw=LocalTvSocket.class.getDeclaredField("raw");raw.setAccessible(true);
                navChannels[1]=(Socket)raw.get(wire);
            }
        });
        owner[0]=ctrl;
        for(String wrong:new String[]{"http://"+host+":3001/resources/a","wss://other:3001/resources/a","wss://"+host+":3001/resources/a%2Fb","wss://"+host+":3001/../a","wss://"+host+":3001/resources/a?k=1","wss://user@"+host+":3001/resources/a"}){
            try{WebOsWire.pointerPath(host,wrong);throw new AssertionError("untrusted pointer endpoint accepted");}catch(IOException expected){}
        }
        try{
            test.runOnMainSync(()->ctrl.visible(true));screenshot("remote-controls",ctrl.frame(),13);
            AppPreferences.setHapticStrength(app,AppPreferences.HapticStrength.LOW);
            test.runOnMainSync(()->ctrl.act(0));require(ticks.get()==0,"unavailable remote action stays silent");
            tap(ctrl,LgRemotePanel.FIRST);require(ticks.get()==1,"accepted remote action ticks once");
            AppPreferences.setHapticStrength(app,AppPreferences.HapticStrength.OFF);
            require(ctrl.frame().keys()[0]==LgRemotePanel.STANDBY && !WebOsDevices.remoteApproved(app,id),"saved remote opens without gaining permission");
            tap(ctrl,LgRemotePanel.STANDBY_CONNECT);
            require(ctrl.frame().title().equals("Remote access"),"no implicit upgrade");
            int old=ctrl.frame().keys()[LgRemotePanel.FIRST];tap(ctrl,LgRemotePanel.FIRST);
            until(()->ctrl.frame().title().equals("Confirm access"),"expanded TV approval");
            require(ticks.get()==1,"Off suppresses TV action vibration");
            require(!WebOsDevices.remoteApproved(app,id),"saved without second confirmation");
            test.runOnMainSync(()->ctrl.act(old));require(!WebOsDevices.remoteApproved(app,id),"stale approval");
            tap(ctrl,LgRemotePanel.FIRST);until(()->ctrl.frame().keys()[LgRemotePanel.VOL_UP]!=0,"paired controls");
            require(ctrl.frame().live()&&ctrl.frame().keys()[LgRemotePanel.CHANNEL_UP]!=0,"live tuner controls");
            screenshot("lg-tv-remote",ctrl.frame(),WidgetPages.TV_REMOTE);helperHost(ctrl.frame());
            boolean[] staysOnRemote={false};
            test.runOnMainSync(()->{
                ctrl.act(ctrl.frame().keys()[LgRemotePanel.VOL_UP]);
                staysOnRemote[0]=ctrl.frame().keys()[0]==LgRemotePanel.CONTROLS && ctrl.frame().volume().equals("24");
                ctrl.act(ctrl.frame().keys()[LgRemotePanel.VOL_UP]);
            });
            require(staysOnRemote[0],"LG remote must stay visible during a volume command");
            until(()->ctrl.frame().volume().equals("25"),"volume plus");
            require(ctrl.frame().keys()[LgRemotePanel.MUTE]!=0,"separate LG mute status enables Mute");
            tap(ctrl,LgRemotePanel.MUTE);until(()->ctrl.frame().muted(),"explicit mute");
            tap(ctrl,LgRemotePanel.MUTE);until(()->!ctrl.frame().muted(),"unmute");
            tap(ctrl,LgRemotePanel.CHANNEL_UP);until(()->commands.contains("ssap://tv/channelUp"),"channel route");
            tap(ctrl,LgRemotePanel.INPUT);until(()->ctrl.frame().input().equals("HDMI 1"),"cycle from live tuner");
            foreground="example.streaming.app";tap(ctrl,LgRemotePanel.DEVICE);tap(ctrl,LgRemotePanel.PICK_FIRST);
            until(()->ctrl.frame().input().equals("Choose input"),"unreported active input");
            tap(ctrl,LgRemotePanel.INPUT);require(ctrl.frame().title().equals("Choose input"),"unknown active input opens picker");
            require(ctrl.frame().rows()[0].equals("Live TV"),"Live TV leads the inputs");
            tap(ctrl,LgRemotePanel.FIRST+1);until(()->ctrl.frame().input().equals("HDMI 1"),"select input");
            require(!ctrl.frame().live() && ctrl.frame().keys()[LgRemotePanel.CHANNEL_UP]==0,"HDMI disables tuner");
            screenshot("lg-hdmi-disabled",ctrl.frame(),WidgetPages.TV_REMOTE);
            LgRemotePanel.Press disabled=new LgRemotePanel.Press();
            for(int action:new int[]{0,1})disabled.event(action,308,243,ctrl.frame().keys(),token->{throw new AssertionError("disabled channel sent");});
            tap(ctrl,LgRemotePanel.INPUT);until(()->ctrl.frame().input().equals("HDMI 2"),"cycle reported sources");
            until(()->"HDMI_2".equals(chosenInput),"cycle skips input flagged disconnected");
            rejectNextSource=true;
            tap(ctrl,LgRemotePanel.INPUT);
            until(()->ctrl.frame().title().equals("Choose input"),"unavailable source preserves pairing and opens picker");
            tap(ctrl,LgRemotePanel.FIRST+1);until(()->ctrl.frame().input().equals("HDMI 1"),"can select another source");
            int[] keys=ctrl.frame().keys().clone();java.util.List<Integer> seen=new ArrayList<>();
            LgRemotePanel.Press press=new LgRemotePanel.Press();press.event(0,108,158,keys,seen::add);
            Thread.sleep(android.view.ViewConfiguration.getLongPressTimeout()+20);
            press.event(1,108,158,keys,seen::add);
            require(seen.equals(List.of(keys[LgRemotePanel.PICK_INPUT])),"long press emits picker only");
            press.event(0,108,329,keys,seen::add);press.event(1,108,243,keys,seen::add);
            require(seen.size()==1,"crossed volume buttons");
            tap(ctrl,LgRemotePanel.NAVIGATE);until(()->ctrl.frame().keys()[0]==LgRemotePanel.NAV && ctrl.frame().keys()[2]!=0,"open secure D-pad");
            screenshot("lg-navigation",ctrl.frame(),WidgetPages.TV_REMOTE);
            tap(ctrl,LgRemotePanel.SETTINGS);
            until(()->navKeys.contains("type:button\nname:QMENU\n\n"),"LG Quick Settings command");
            navKeys.clear();
            tap(ctrl,2);tap(ctrl,4);tap(ctrl,7);tap(ctrl,8);until(()->navKeys.size()==4,"receive navigation");
            require(navKeys.equals(List.of("type:button\nname:UP\n\n","type:click\n\n","type:button\nname:BACK\n\n","type:button\nname:HOME\n\n")),"navigation keys");
            AppPreferences.setHapticStrength(app,AppPreferences.HapticStrength.LOW);
            int priorTicks=ticks.get();
            int[] pad=ctrl.frame().keys();
            int right=LgRemotePanel.slot(pad,310,254);
            int holdRight=pad[LgRemotePanel.ARROW_HOLD_BASE+right];
            require(LgRemotePanel.token(holdRight) && holdRight!=pad[right],"distinct hold start");
            test.runOnMainSync(()->contact.event(0,310,254,ctrl.frame().keys(),ctrl::act));
            until(()->navKeys.size()>=7,"held Right repeated through the paired channel");
            require(ticks.get()==priorTicks+1 && ctrl.frame().keys()[LgRemotePanel.HOLD_ORIGIN]==pad[right],
                    "one pulse through repeated arrows with the original contact");
            int staleStep=ctrl.frame().keys()[LgRemotePanel.HOLD_STEP];
            test.runOnMainSync(()->contact.event(1,310,254,ctrl.frame().keys(),ctrl::act));
            int steps=navKeys.size();
            test.runOnMainSync(()->ctrl.act(staleStep));
            Thread.sleep(2*LgRemotePanel.REPEAT_MS);
            require(steps==navKeys.size() && navKeys.subList(4,steps).stream().allMatch(s->s.equals("type:button\nname:RIGHT\n\n")),"direction and release");
            require(ticks.get()==priorTicks+1,"one haptic per hold");
            AppPreferences.setHapticStrength(app,AppPreferences.HapticStrength.OFF);
            SystemClock.sleep(61000);
            require(ctrl.frame().keys()[0]==LgRemotePanel.NAV,"LG navigation stays open while idle");
            require(LgRemotePanel.slot(ctrl.frame().keys(),96,54)==LgRemotePanel.NAVIGATE,"header returns to TV controls");
            tap(ctrl,LgRemotePanel.NAVIGATE);
            require(ctrl.frame().keys()[LgRemotePanel.VOL_UP]!=0,"return to TV controls");
            require(navChannels[0].isClosed()&&navChannels[1].isClosed(),"header closes navigation sockets");
            tap(ctrl,LgRemotePanel.NAVIGATE);until(()->ctrl.frame().keys()[0]==LgRemotePanel.NAV && ctrl.frame().keys()[2]!=0,"reopen D-pad");
            int stale=keys[LgRemotePanel.VOL_UP];test.runOnMainSync(()->{ctrl.visible(false);ctrl.act(stale);});
            require(navChannels[0].isClosed()&&navChannels[1].isClosed(),"leaving navigation closes both TV sockets");
            require(WebOsDevices.record(app,id).has("remote")&&!WebOsDevices.record(app,id).toString().contains(fixtureKey),"scoped encryption");
            test.runOnMainSync(()->ctrl.visible(true));tap(ctrl,LgRemotePanel.FIRST);
            until(()->ctrl.frame().keys()[LgRemotePanel.VOL_UP]!=0,"pinned remote reconnect");
            tap(ctrl,LgRemotePanel.POWER);
            require(ctrl.frame().title().equals("Allow TV power control?"),"separate power consent");
            tap(ctrl,LgRemotePanel.FIRST);
            until(()->ctrl.frame().title().equals("Confirm access"),"power approval");
            tap(ctrl,LgRemotePanel.FIRST);
            until(()->ctrl.frame().keys()[0]==LgRemotePanel.CONTROLS,"power saved");
            require(!commands.contains("ssap://system/turnOff"),"grant must leave TV on");
            int off=ctrl.frame().keys()[LgRemotePanel.POWER];
            test.runOnMainSync(()->{ctrl.act(off);ctrl.act(off);});
            until(()->ctrl.frame().hint().equals("TV accepted power off"),"one tap sends LG power");
            require(Collections.frequency(commands,"ssap://system/turnOff")==1,"single confirmed power command");
            require(ctrl.frame().keys()[0]==LgRemotePanel.STANDBY,"standby remote stays open");
            screenshot("standby-face",ctrl.frame(),WidgetPages.TV_REMOTE);
            require(ctrl.frame().keys()[LgRemotePanel.NAVIGATE]==0 && ctrl.frame().powerState()==LgRemotePanel.PowerState.UNKNOWN,
                    "acknowledgment does not confirm standby or allow navigation");
            android.os.SystemClock.sleep(android.view.ViewConfiguration.getDoubleTapTimeout()+30);
            reportedPower="Active Standby";announce();
            until(()->ctrl.frame().powerState()==LgRemotePanel.PowerState.STANDBY,"the TV reports standby");
            tap(ctrl,LgRemotePanel.POWER);
            until(()->ctrl.frame().title().equals("Wake-on-LAN"),"standby routes to wake setup");
            require(ctrl.frame().title().equals("Wake-on-LAN") && wakes.get()==0,"unconfigured wake opens setup only");
            tap(ctrl,LgRemotePanel.FIRST);
            until(()->ctrl.frame().title().equals("LG network access"),"declined LG network-info request has a recovery action");
            tap(ctrl,LgRemotePanel.FIRST);
            until(()->ctrl.frame().title().equals("Confirm access"),"separate network permission approval");
            tap(ctrl,LgRemotePanel.FIRST);
            until(()->ctrl.frame().rows().length==1 && ctrl.frame().rows()[0].equals("Use Ethernet address"),"LG reports a valid adapter");
            require(!TvWake.configured(app,id),"reading adapters does not select or save one");
            tap(ctrl,LgRemotePanel.FIRST);
            require(ctrl.frame().keys()[0]==LgRemotePanel.STANDBY && wakes.get()==0,"saving does not wake TV");
            int wake=ctrl.frame().keys()[LgRemotePanel.POWER];
            test.runOnMainSync(()->{ctrl.act(wake);ctrl.act(wake);});
            until(()->ctrl.frame().hint().contains("Connecting shortly"),"one wake reports reconnect");
            require(wakes.get()==1,"one wake request");
            require(ctrl.frame().rows().length==2 && ctrl.frame().rows()[1].equals("Waking…"),"wake feedback appears by Power");
            until(()->ctrl.frame().keys()[0]==LgRemotePanel.CONTROLS,"ready LG reconnects within the first 6.5 seconds");
            require(ctrl.frame().powerState()==LgRemotePanel.PowerState.ON,"LG reports active");
            reportedPower="Active Standby";
            tap(ctrl,LgRemotePanel.POWER);
            until(()->wakes.get()>=2,"Power rereads actual LG standby and wakes instead of turning off");
            require(Collections.frequency(commands,"ssap://system/turnOff")==1,"no off command for standby");
            reportedPower="Active";
            test.runOnMainSync(()->ctrl.visible(false));test.runOnMainSync(()->ctrl.visible(true));
            pauseNext.set(true);tap(ctrl,LgRemotePanel.FIRST);
            require(ctrl.frame().keys()[0]==LgRemotePanel.STANDBY && ctrl.frame().rows()[0].equals("Cancel"),"offline face available during connection");
            tap(ctrl,LgRemotePanel.STANDBY_CONNECT);paused.countDown();test.waitForIdleSync();
            require(ctrl.frame().keys()[0]==LgRemotePanel.STANDBY && ctrl.frame().rows()[0].equals("Connect"),"canceled connect returns to offline remote");
            test.runOnMainSync(()->AppPreferences.setRemoteCastControlsEnabled(app,false));
            until(()->ctrl.frame().keys()[LgRemotePanel.VOL_UP]==0,"network off invalidates controls");
        }finally{test.runOnMainSync(()->ctrl.visible(false));AppPreferences.setHapticStrength(app,originalStrength);}
    }
    /** A TV that only switches inputs with the LAUNCH permission, then the same TV turned off. */
    String inputsAndWake() throws Exception {
        boolean prior=AppPreferences.areRemoteCastControlsEnabled(app);
        AtomicInteger wakes=new AtomicInteger();
        java.util.concurrent.atomic.AtomicBoolean off=new java.util.concurrent.atomic.AtomicBoolean();
        String id=null;LgRemoteController[] owner={null};
        try{
            AppPreferences.setRemoteCastControlsEnabled(app,true);
            strictInputs=true;approve.countDown();startTv();
            String pin;
            try(WebOsWire first=new WebOsWire()){channel(first,null);pin=first.pin();}
            id=WebOsDevices.save(app,host,pin,"synthetic-media");
            WebOsDevices.storeRemote(app,id,pin,fixtureKey);
            WebOsDevices.storeGrant(app,id,pin,fixtureKey,true);
            TvWake.configure(app,id,"021122334455");
            JSONObject older=WebOsDevices.record(app,id);older.getJSONObject("remote").remove("openInputs");
            require(WebOsDevices.records(app).edit().putString(id,older.toString()).commit(),"approval from an earlier version");
            LgRemoteController ctrl=owner[0]=new LgRemoteController(app,()->{},new LgRemoteController.Connector(){
                public void wake(Context c,String device,BooleanSupplier current){wakes.incrementAndGet();}
                public void connect(WebOsWire wire,Context c,String ip,String expected)throws Exception{
                    if(off.get()){Thread.sleep(3500);throw new SocketTimeoutException();}
                    channel(wire,expected);
                }
            });
            test.runOnMainSync(()->ctrl.visible(true));tap(ctrl,LgRemotePanel.FIRST);
            until(()->ctrl.frame().keys()[LgRemotePanel.INPUT]!=0,"earlier approval still connects");
            tap(ctrl,LgRemotePanel.INPUT);
            until(()->ctrl.frame().keys()[0]==LgRemotePanel.LIST,"the TV answers");
            require(ctrl.frame().title().equals("Allow input switching"),"offers the missing approval, not "+ctrl.frame().title());
            screenshot("lg-allow-inputs",ctrl.frame(),WidgetPages.TV_REMOTE);
            tap(ctrl,LgRemotePanel.FIRST);until(()->ctrl.frame().title().equals("Confirm access"),"TV approval");
            tap(ctrl,LgRemotePanel.FIRST);until(()->ctrl.frame().keys()[LgRemotePanel.INPUT]!=0,"approved controls");
            tap(ctrl,LgRemotePanel.INPUT);until(()->ctrl.frame().input().equals("HDMI 1"),"switches after approval");
            refuseSwitch=true;
            tap(ctrl,LgRemotePanel.INPUT);until(()->ctrl.frame().input().equals("HDMI 2"),"opens the input when switching is refused");
            until(()->commands.contains("ssap://system.launcher/launch"),"input app");

            // The TV is on and answers, so one tap from the disconnected page turns it off without a wake.
            test.runOnMainSync(()->{ctrl.visible(false);ctrl.visible(true);});
            tap(ctrl,LgRemotePanel.FIRST);
            require(ctrl.frame().keys()[0]==LgRemotePanel.STANDBY && ctrl.frame().keys()[LgRemotePanel.POWER]!=0,"Power works while connecting");
            tap(ctrl,LgRemotePanel.POWER);
            until(()->commands.contains("ssap://system/turnOff"),"turns off a TV that answers");
            SystemClock.sleep(1000);require(wakes.get()==0,"no wake for a TV that answers");

            SystemClock.sleep(7500); // Power just after turning off always wakes. This TV has been off longer.
            off.set(true);
            test.runOnMainSync(()->{ctrl.visible(false);ctrl.visible(true);});
            tap(ctrl,LgRemotePanel.FIRST);
            long pressed=SystemClock.elapsedRealtime();
            tap(ctrl,LgRemotePanel.POWER);
            until(()->wakes.get()==1,"wakes a silent TV");
            long waited=SystemClock.elapsedRealtime()-pressed;
            require(waited<1500,"wake took "+waited+" ms");
            screenshot("lg-waking",ctrl.frame(),WidgetPages.TV_REMOTE);
            off.set(false);SystemClock.sleep(android.view.ViewConfiguration.getDoubleTapTimeout()+50);
            int offs=Collections.frequency(commands,"ssap://system/turnOff");
            int earlier=wakes.get();
            tap(ctrl,LgRemotePanel.POWER);until(()->wakes.get()>earlier,"another tap wakes again");
            until(()->ctrl.frame().keys()[0]==LgRemotePanel.CONTROLS,"reconnects");
            require(offs==Collections.frequency(commands,"ssap://system/turnOff"),"a waking TV is never turned off");
            return "PASS: input approval, input app, power and a wake after "+waited+" ms";
        }finally{
            test.runOnMainSync(()->{if(owner[0]!=null)owner[0].visible(false);});
            if(id!=null)WebOsDevices.forget(app,id);
            if(tv!=null)tv.close();if(responder!=null)responder.join(1000);clients.shutdownNow();
            AppPreferences.setRemoteCastControlsEnabled(app,prior);
        }
    }
    /** Typing a channel number, on a TV that opens it directly and on one that doesn't. */
    void channelNumber() throws Exception {
        boolean prior=AppPreferences.areRemoteCastControlsEnabled(app);
        String id=null;LgRemoteController[] owner={null};
        try{
            AppPreferences.setRemoteCastControlsEnabled(app,true);
            approve.countDown();startTv();
            String pin;
            try(WebOsWire first=new WebOsWire()){channel(first,null);pin=first.pin();}
            id=WebOsDevices.save(app,host,pin,"synthetic-media");
            WebOsDevices.storeRemote(app,id,pin,fixtureKey);
            TvWake.rename(app,id,"Living room TV");
            LgRemoteController ctrl=owner[0]=new LgRemoteController(app,()->{},new LgRemoteController.Connector(){
                public void connect(WebOsWire wire,Context c,String ip,String expected)throws Exception{channel(wire,expected);}
                public void pointer(WebOsWire wire,Context c,String ip,String expected,String endpoint)throws Exception{channel(wire,expected);}
            });
            test.runOnMainSync(()->ctrl.visible(true));tap(ctrl,LgRemotePanel.FIRST);
            until(()->ctrl.frame().keys()[LgRemotePanel.CHANNEL_UP]!=0,"connects to Live TV");
            SystemClock.sleep(1500); // The connection that follows the TV carries taps.
            Keys1078Checks keypad=new Keys1078Checks(test,ctrl);
            keypad.shot("lg-remote");
            keypad.open();keypad.shot("lg-keypad-empty");
            keypad.type("5-1");keypad.shot("lg-keypad");keypad.watch();
            until(()->"5-1".equals(openedChannel),"the TV opens the channel");
            require(navKeys.isEmpty(),"without typing it");
            until(()->ctrl.frame().keys()[LgRemotePanel.NUMBERS]!=0,"back on the remote");
            refuseChannel=true;keypad.open();keypad.type("13");keypad.watch();
            until(()->navKeys.size()==3,"a TV that refuses gets the keys instead, not "+navKeys);
            require(navKeys.equals(List.of("type:button\nname:1\n\n","type:button\nname:3\n\n","type:button\nname:ENTER\n\n")),"in order, not "+navKeys);
            until(()->ctrl.frame().keys()[LgRemotePanel.NUMBERS]!=0,"and the remote stays connected");
            foreground=inputApp("HDMI_1");announce();
            until(()->ctrl.frame().keys()[LgRemotePanel.NUMBERS]==0,"no channel numbers on an HDMI input");
            keypad.shot("lg-hdmi");
        }finally{
            test.runOnMainSync(()->{if(owner[0]!=null)owner[0].visible(false);});
            if(id!=null)WebOsDevices.forget(app,id);
            if(tv!=null)tv.close();if(responder!=null)responder.join(1000);clients.shutdownNow();
            AppPreferences.setRemoteCastControlsEnabled(app,prior);
        }
    }
    /** Voice TV commands on this simulated LG (VoiceTv): channels, the next input, exact mute, a cancelled press. */
    String voice1095() throws Exception {
        boolean prior=AppPreferences.areRemoteCastControlsEnabled(app);
        LgRemoteController.Connector original=VoiceTv.lgConnector;
        String id=null;
        try{
            AppPreferences.setRemoteCastControlsEnabled(app,true);
            approve.countDown();startTv();
            String pin;
            try(WebOsWire first=new WebOsWire()){channel(first,null);pin=first.pin();}
            id=WebOsDevices.save(app,host,pin,"synthetic-media");
            WebOsDevices.storeRemote(app,id,pin,fixtureKey);
            VoiceTv.lgConnector=new LgRemoteController.Connector(){
                public void connect(WebOsWire wire,Context c,String ip,String expected)throws Exception{channel(wire,expected);}
                public void pointer(WebOsWire wire,Context c,String ip,String expected,String endpoint)throws Exception{channel(wire,expected);}
            };
            String lg=id;
            foreground=LgRemoteStatus.LIVE_TV;
            String why=VoiceTv.run(app,lg,"tv_channel_up",()->true);
            require(why==null && commands.contains("ssap://tv/channelUp"),"channel up: "+why);
            why=VoiceTv.run(app,lg,"tv_channel_down",()->true);
            require(why==null && commands.contains("ssap://tv/channelDown"),"channel down: "+why);
            why=VoiceTv.run(app,lg,"tv_channel","11-1",()->true);
            require(why==null && "11-1".equals(openedChannel),"channel 11-1 opens directly: "+why+" "+openedChannel);
            refuseChannel=true;navKeys.clear();
            why=VoiceTv.run(app,lg,"tv_channel","5-1",()->true);
            require(why==null && navKeys.equals(List.of("type:button\nname:5\n\n","type:button\nname:DASH\n\n",
                    "type:button\nname:1\n\n","type:button\nname:ENTER\n\n")),"a TV that refuses gets the keys, in order: "+why+" "+navKeys);
            navKeys.clear();leaveAfterKey=true;
            why=VoiceTv.run(app,lg,"tv_channel","7-2",()->true);
            leaveAfterKey=false;
            require(VoiceTv.LIVE_TV_FIRST.equals(why) && navKeys.equals(List.of("type:button\nname:7\n\n")),
                    "a TV that leaves Live TV while typing gets no more keys: "+why+" "+navKeys);
            refuseChannel=false;
            foreground="example.streaming.app";
            int before=commands.size();
            require(VoiceTv.LIVE_TV_FIRST.equals(VoiceTv.run(app,lg,"tv_channel_up",()->true))
                    && !commands.subList(before,commands.size()).contains("ssap://tv/channelUp"),"channels need Live TV, and nothing is sent");
            foreground=LgRemoteStatus.LIVE_TV;chosenInput="";
            why=VoiceTv.run(app,lg,"tv_input",()->true);
            require(why==null && chosenInput.equals("HDMI_1"),"the next connected input: "+why+" "+chosenInput);
            require(VoiceTv.run(app,lg,"tv_mute",()->true)==null && muted,"mute sets mute");
            require(VoiceTv.run(app,lg,"tv_mute",()->true)==null && muted,"and again keeps it muted");
            require(VoiceTv.run(app,lg,"tv_unmute",()->true)==null && !muted,"unmute");
            int sent=commands.size();
            require(VoiceTv.STOPPED.equals(VoiceTv.run(app,lg,"tv_channel_up",()->false)) && commands.size()==sent,
                    "a cancelled press sends nothing");
            require(!VoiceTv.run(app,lg,"tv_channel","1-2-3",()->true).isEmpty() && commands.size()==sent,
                    "a malformed channel sends nothing");
            return "PASS: LG voice channels (up, down, 11-1 opened, 5-1 typed when refused, typing stops when the TV leaves Live TV, Live TV first), next input, exact mute, cancel";
        }finally{
            VoiceTv.lgConnector=original;
            if(id!=null)WebOsDevices.forget(app,id);
            if(tv!=null)tv.close();if(responder!=null)responder.join(1000);clients.shutdownNow();
            AppPreferences.setRemoteCastControlsEnabled(app,prior);
        }
    }
    /** A TV changed with its own remote, navigation that isn't ready, and a TV woken right after it was turned off. */
    String liveRemote() throws Exception {
        boolean prior=AppPreferences.areRemoteCastControlsEnabled(app);
        AtomicInteger wakes=new AtomicInteger();
        java.util.concurrent.atomic.AtomicBoolean off=new java.util.concurrent.atomic.AtomicBoolean(),refuse=new java.util.concurrent.atomic.AtomicBoolean();
        CountDownLatch[] pointer={new CountDownLatch(1)};
        List<Socket> sockets=new CopyOnWriteArrayList<>();
        String id=null;LgRemoteController[] owner={null};
        try{
            AppPreferences.setRemoteCastControlsEnabled(app,true);
            strictInputs=true;approve.countDown();startTv();
            String pin;
            try(WebOsWire first=new WebOsWire()){channel(first,null);pin=first.pin();}
            id=WebOsDevices.save(app,host,pin,"synthetic-media");
            WebOsDevices.storeRemote(app,id,pin,fixtureKey);
            WebOsDevices.storeGrant(app,id,pin,fixtureKey,true);
            TvWake.configure(app,id,"021122334455");
            Field raw=LocalTvSocket.class.getDeclaredField("raw");raw.setAccessible(true);
            LgRemoteController ctrl=owner[0]=new LgRemoteController(app,()->{},new LgRemoteController.Connector(){
                // The TV ignores wake signals until it has finished shutting down.
                public void wake(Context c,String device,BooleanSupplier current){if(wakes.incrementAndGet()==3){off.set(false);reportedPower="Active";}}
                public void connect(WebOsWire wire,Context c,String ip,String expected)throws Exception{
                    if(off.get())throw new ConnectException();
                    channel(wire,expected);sockets.add((Socket)raw.get(wire));
                }
                public void pointer(WebOsWire wire,Context c,String ip,String expected,String endpoint)throws Exception{
                    pointer[0].await(5,TimeUnit.SECONDS);
                    if(refuse.get())throw new IOException();
                    channel(wire,expected);sockets.add((Socket)raw.get(wire));
                }
            });
            foreground="example.streaming.app";
            test.runOnMainSync(()->ctrl.visible(true));tap(ctrl,LgRemotePanel.FIRST);
            until(()->ctrl.frame().keys()[LgRemotePanel.INPUT]!=0,"connects");

            tap(ctrl,LgRemotePanel.NAVIGATE);
            int[] keys=ctrl.frame().keys();
            require(keys[0]==LgRemotePanel.NAV && keys[2]==0 && keys[8]!=0,"the D-pad page opens right away with Home");
            screenshot("lg-nav-connecting",ctrl.frame(),WidgetPages.TV_REMOTE);
            tap(ctrl,8);pointer[0].countDown();
            until(()->navKeys.contains("type:button\nname:HOME\n\n"),"Home follows once the D-pad is ready");
            require(ctrl.frame().keys()[2]!=0 && ctrl.frame().hint().isEmpty(),"arrows are ready");
            tap(ctrl,LgRemotePanel.NAVIGATE);require(ctrl.frame().keys()[0]==LgRemotePanel.CONTROLS,"back to controls");
            refuse.set(true);tap(ctrl,LgRemotePanel.NAVIGATE);
            until(()->ctrl.frame().hint().startsWith("Arrows didn"),"refused navigation keeps the page");
            screenshot("lg-nav-home-only",ctrl.frame(),WidgetPages.TV_REMOTE);
            tap(ctrl,8);until(()->foreground.equals(LgRemoteStatus.HOME),"Home opens without the D-pad connection");
            tap(ctrl,LgRemotePanel.NAVIGATE);

            require(ctrl.frame().keys()[LgRemotePanel.CHANNEL_UP]==0,"no channels outside Live TV");
            foreground=LgRemoteStatus.LIVE_TV;announce();
            until(()->ctrl.frame().keys()[LgRemotePanel.CHANNEL_UP]!=0,"channels light up with the TV's own remote");
            volume=31;announce();until(()->ctrl.frame().volume().equals("31"),"volume follows the TV");
            int lines=sockets.size();
            int up=ctrl.frame().keys()[LgRemotePanel.VOL_UP]; // The Pod sends the key it last showed.
            for(int i=0;i<5;i++)test.runOnMainSync(()->ctrl.act(up));
            until(()->ctrl.frame().volume().equals("36"),"every quick volume tap reaches the TV");
            tap(ctrl,LgRemotePanel.MUTE);require(ctrl.frame().muted(),"Mute shows at once");
            until(()->muted,"Mute reaches the TV");
            tap(ctrl,LgRemotePanel.MUTE);until(()->!muted && !ctrl.frame().muted(),"and unmutes");
            foreground=inputApp("HDMI_1");announce();until(()->ctrl.frame().input().equals("HDMI 1"),"an input to leave");
            tap(ctrl,LgRemotePanel.INPUT);require(ctrl.frame().input().equals("HDMI 2"),"Source shows the next input at once");
            until(()->"HDMI_2".equals(chosenInput),"and the TV switches");
            foreground=LgRemoteStatus.LIVE_TV;announce();until(()->ctrl.frame().input().equals("Live TV"),"back to Live TV");
            require(sockets.size()==lines,"taps use the open connection");
            tap(ctrl,LgRemotePanel.PICK_INPUT);
            screenshot("lg-inputs",ctrl.frame(),WidgetPages.TV_REMOTE);
            tap(ctrl,LgRemotePanel.FIRST+1);until(()->ctrl.frame().input().equals("HDMI 1"),"chosen input");
            tap(ctrl,LgRemotePanel.PICK_INPUT);tap(ctrl,LgRemotePanel.FIRST);
            until(()->ctrl.frame().keys()[LgRemotePanel.CHANNEL_UP]!=0,"Live TV from the input list");

            reportedPower="Active Standby";announce();
            until(()->ctrl.frame().powerState()==LgRemotePanel.PowerState.STANDBY,"turned off with its own remote");
            reportedPower="Active";announce();
            until(()->ctrl.frame().keys()[0]==LgRemotePanel.CONTROLS,"turned back on with its own remote");

            tap(ctrl,LgRemotePanel.POWER);
            until(()->commands.contains("ssap://system/turnOff"),"turns off");
            until(()->ctrl.frame().keys()[LgRemotePanel.POWER]!=0,"Power is back");
            SystemClock.sleep(android.view.ViewConfiguration.getDoubleTapTimeout()+50);
            tap(ctrl,LgRemotePanel.POWER); // The TV still answers here.
            off.set(true);for(Socket socket:sockets)socket.close();
            until(()->wakes.get()>0,"one tap wakes a TV that is shutting down");
            screenshot("lg-waking-again",ctrl.frame(),WidgetPages.TV_REMOTE);
            until(()->ctrl.frame().keys()[0]==LgRemotePanel.CONTROLS,"the repeated signal brings the TV back");
            require(Collections.frequency(commands,"ssap://system/turnOff")==1,"never turned off again");
            return "PASS: navigation page, Home, live updates, Live TV input and one-tap wake after "+wakes.get()+" signals";
        }finally{
            test.runOnMainSync(()->{if(owner[0]!=null)owner[0].visible(false);});
            if(id!=null)WebOsDevices.forget(app,id);
            if(tv!=null)tv.close();if(responder!=null)responder.join(1000);clients.shutdownNow();
            AppPreferences.setRemoteCastControlsEnabled(app,prior);
        }
    }
    String run(boolean remoteTest) throws Exception {
        boolean prior=AppPreferences.areRemoteCastControlsEnabled(app);
        WebOsWidgetPicker picker=(WebOsWidgetPicker)field("LG").get(null);
        String id=null;
        try{
            AppPreferences.setRemoteCastControlsEnabled(app,true);
            require(!WebOsWire.registration(null).toString().contains("client-key"),"discovery must not offer an existing key");
            require(WebOsWire.registration(null).getJSONObject("payload").getJSONObject("manifest").getJSONArray("permissions").length()==1,"permission scope");
            require(WebOsDiscovery.response("HTTP/1.1 200 OK\r\nST: "+WebOsDiscovery.SERVICE+"\r\n"),"LG discovery");
            require(!WebOsDiscovery.response("HTTP/1.1 200 OK\r\nST: unrelated\r\n"),"non-LG advertisement");
            for(String forbidden:new String[]{"8.8.8.8","127.0.0.1","localhost","010.1.2.3","224.0.0.1"}){
                try{WebOsDiscovery.address(forbidden);throw new AssertionError("address allowed");}catch(IOException expected){}
            }
            startTv();
            java.util.concurrent.atomic.AtomicBoolean failSearch=new java.util.concurrent.atomic.AtomicBoolean(true);
            WebOsPairing flow=new WebOsPairing(app,()->{},new WebOsPairing.NetworkAccess(){
                public List<String> search(Context c,BooleanSupplier active)throws Exception{
                    if(failSearch.getAndSet(false))throw new WebOsDiscovery.SearchFailure(WebOsDiscovery.Stage.SEND,new IOException());
                    return List.of(host);
                }
                public void connect(WebOsWire w,Context c,String unused)throws Exception{try{channel(w,null);}catch(Exception error){if(transportFailure==null)transportFailure=error;throw error;}}
            });
            field("appContext").set(null,app);field("remoteEnabled").setBoolean(null,true);
            RemoteCastNotificationService.pickerOpen=true;
            ArrayList<String> previewKeys=new ArrayList<>();previewKeys.add("@auto-playing");previewKeys.add(WebOsWidgetPicker.ENTRY);
            field("pickerKeys").set(null,previewKeys);field("pickerOffset").setInt(null,0);
            capture("choose-source",new String[0]);
            picker.start(flow);
            until(()->flow.rows().stream().anyMatch(r->r.title().equals("Couldn’t send TV search")),"specific discovery failure");
            require(!prompted,"discovery must not pair");
            flow.choose(flow.rows().stream().filter(r->r.id().endsWith(":retry")).findFirst().get().id());
            until(()->flow.rows().stream().anyMatch(r->r.id().contains("host/")),"discovery");
            capture("found-tv",new String[0]);int target=picker.tokens()[0];require(WebOsWidgetPicker.token(target),"sample TV row was not rendered");
            if(remoteTest){fixtureRemotePort=3102;flow.manual(host,"3102");}else picker.select(target);
            until(()->prompted||transportFailure!=null||flow.rows().get(0).title().contains("didn’t"),"request reached TV");
            if(!prompted)throw new AssertionError("Fixture connection: "+flow.rows().get(0).title(),transportFailure);
            capture("approve-on-tv",new String[0]);
            approve.countDown();until(()->flow.rows().get(0).id().endsWith(":save"),"TV registration");
            capture("confirm-on-pod",new String[0]);
            require(!WebOsDevices.hasHost(app,remoteTest?host+":3102":host),"saved without local confirmation");
            require(picker.select(target).isEmpty()&&!WebOsDevices.hasHost(app,remoteTest?host+":3102":host),"obsolete tap");
            int[] current=picker.tokens();
            require(WebOsWidgetPicker.tapped(84,new int[]{target,0,0},current)==-1,"gesture crossed screens");
            require(Arrays.equals(current,picker.frame().tokens()),"image and hit tokens share one frame");
            picker.select(current[0]);until(()->!flow.paired.isEmpty(),"local save");id=flow.paired;
            JSONObject entry=WebOsDevices.record(app,id);require(!entry.toString().contains(fixtureKey),"unencrypted credential");
            require(entry.getString("host").equals(remoteTest?host+":3102":host),"paired endpoint identity");
            String pin=entry.getString("pin");
            Method decrypt=TvPairingSecret.class.getDeclaredMethod("decrypt",String.class,String.class,JSONObject.class);decrypt.setAccessible(true);
            String credential=(String)decrypt.invoke(null,"toolkit_webos_media_v1",id,entry);
            try(WebOsWire wire=new WebOsWire()){channel(wire,pin);wire.register(credential);wire.playback("play");wire.playback("pause");}
            require(commands.equals(List.of("ssap://media.controls/play","ssap://media.controls/pause")),"media command routing");
            int before=registrations.get();
            try(WebOsWire wire=new WebOsWire()){
                try{channel(wire,"wrong pin");throw new AssertionError("changed identity accepted");}catch(InvocationTargetException expected){}
            }
            require(before==registrations.get(),"key sent to new identity");
            picker.close();RemoteCastNotificationService.pickerOpen=false;
            String[] state=WebOsDevices.state(app,id);capture("lg-playback",state);
            long flags=MediaWidgetLayout.actions(state);
            require(MediaWidgetLayout.actionAt(179,246,flags)==MediaWidgetLayout.PLAY && MediaWidgetLayout.actionAt(237,246,flags)==MediaWidgetLayout.PAUSE,"center Play and Pause");
            require(MediaWidgetLayout.actionAt(74,246,flags)==4 && MediaWidgetLayout.actionAt(342,246,flags)==5 && MediaWidgetLayout.actionAt(362,275,flags)==-1,"LG has no previous or next");
            for(int a=1;a<=8;a++)require(MediaWidgetLayout.enabled(a,flags)==(a==4||a==5||a>=7),"unsupported playback control");
            if(remoteTest)remoteUi(id);
            require(WebOsDevices.forget(app,id)&&!WebOsDevices.keys(app).contains(id),"forget");
            if(remoteTest)return "PASS: three-way launcher, scoped LG approval, pinned reconnect, volume/mute, tuner, input tap/hold, secure navigation and stale/off controls";
            return "PASS: local TLS TV, scan and select, both approvals, stale touch, key encryption, reconnect, pin mismatch, Play/Pause, Forget and round previews";
        }finally{
            picker.close();RemoteCastNotificationService.pickerOpen=false;
            if(id!=null)WebOsDevices.forget(app,id);
            approve.countDown();if(tv!=null)tv.close();if(responder!=null)responder.join(1000);clients.shutdownNow();
            AppPreferences.setRemoteCastControlsEnabled(app,prior);
        }
    }
}
