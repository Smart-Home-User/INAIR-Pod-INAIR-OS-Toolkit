package app.inairos.toolkit;

import org.json.*;
import org.w3c.dom.*;
import org.xml.sax.InputSource;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.net.ssl.*;
import java.io.*;
import java.net.*;
import java.nio.charset.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

/** Samsung DIAL / YouTube Lounge transport. No launch, pairing code, cookies or persistence.
 * Original implementation from protocol observations in the private media764 probe;
 * protocol vocabulary also checked against pyytlounge's public API documentation.
 * Closing a session only forgets local credentials; remote expiry is not confirmed.
 */
final class YouTubeTvWire {
    private static final String CLOUD="www.youtube.com", BASE="/api/lounge/", NAME="INAIR OS Toolkit";
    private static final String CLIENT=UUID.randomUUID().toString(); // One identity per app process.
    private static final String SERVICE="urn:dial-multiscreen-org:service:dial:1";
    private static final String DEVICE="urn:dial-multiscreen-org:device:dial:1";
    private static final int BODY=131072, FRAME=32768;
    private static final ThreadFactory THREADS=r->{Thread t=new Thread(r,"YouTubeTV IO");t.setDaemon(true);return t;};
    private static final ScheduledThreadPoolExecutor TIMER=new ScheduledThreadPoolExecutor(1,THREADS);
    private static final ExecutorService CLOSER=Executors.newSingleThreadExecutor(THREADS);
    // A stalled platform DNS lookup must not accumulate unbounded resolver threads/jobs.
    private static final ThreadPoolExecutor DNS=new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1),THREADS,new ThreadPoolExecutor.AbortPolicy());
    static {TIMER.setRemoveOnCancelPolicy(true);}
    private static IOException failure(){return new IOException("YouTube TV unavailable");}
    private static long now(){return System.nanoTime();}

    static final class Call implements AutoCloseable {
        private final long end;
        private final BooleanSupplier valid,observationValid;
        private final Set<Closeable> resources=new HashSet<>();
        private final ScheduledFuture<?> timeout;
        private volatile boolean closed;
        private boolean observationInterrupted,forwardProtected;
        Call(long timeoutMs,BooleanSupplier valid){
            this(timeoutMs,valid,()->true);
        }
        Call(long timeoutMs,BooleanSupplier valid,BooleanSupplier observationValid){
            long ms=Math.max(1,Math.min(30000,timeoutMs));
            this.valid=Objects.requireNonNull(valid);this.observationValid=Objects.requireNonNull(observationValid);
            end=now()+TimeUnit.MILLISECONDS.toNanos(ms);
            timeout=TIMER.schedule(this::close,ms,TimeUnit.MILLISECONDS);
        }
        boolean closed(){return closed;}
        private boolean permits(BooleanSupplier guard){try{return guard.getAsBoolean();}catch(Exception ignored){return false;}}
        void checkHard()throws IOException{
            if(closed||now()>=end||!permits(valid)){close();throw failure();}
        }
        void check()throws IOException{
            checkHard();boolean soft=permits(observationValid);
            synchronized(this){
                if(!soft)observationInterrupted=true;
                if(observationInterrupted&&!forwardProtected){close();throw failure();}
            }
        }
        int left(int limit)throws IOException{check();return (int)Math.max(1,Math.min(limit,TimeUnit.NANOSECONDS.toMillis(end-now())));}
        void attach(Closeable resource)throws IOException{
            check();synchronized(this){if(closed||resources.size()>=4)throw failure();resources.add(resource);}
        }
        synchronized void detach(Closeable resource){resources.remove(resource);}
        void interruptObservation(){
            synchronized(this){observationInterrupted=true;if(!forwardProtected)close();}
        }
        void beginObservationForward()throws IOException{
            check();synchronized(this){if(closed||observationInterrupted)throw failure();forwardProtected=true;}
        }
        void endObservationForward(){
            synchronized(this){forwardProtected=false;}
            try{check();}catch(IOException interrupted){/* Pending soft intent applies before subscribing. */}
        }
        @Override public void close(){
            Closeable[] pending;
            synchronized(this){if(closed)return;closed=true;pending=resources.toArray(new Closeable[0]);resources.clear();}
            if(timeout!=null)timeout.cancel(false);
            // UI cancellation never waits for a peer or TLS close-notify.
            for(Closeable r:pending)CLOSER.execute(()->quietClose(r));
        }
    }
    private static void quietClose(Closeable c){try{c.close();}catch(Exception ignored){}}

    static final class Device {
        final String key,name,host,model,udn,endpointIdentity,appUrl,descriptionUrl;
        Device(String name,String host,String model,String udn,String descriptionUrl,String appUrl)throws IOException{
            local(descriptionUrl,host);local(appUrl,host);
            this.name=label(name,128);this.host=host;this.model=label(model,128);
            this.udn=label(udn,256).toLowerCase(Locale.ROOT);
            if(!this.udn.matches("uuid:[a-z0-9._:-]{1,251}"))throw failure();
            this.descriptionUrl=descriptionUrl;this.appUrl=appUrl;key="yt:"+host;
            // UDN distinguishes honest receivers; it does not authenticate a LAN peer.
            endpointIdentity=this.name+"\n"+this.model+"\n"+this.udn+"\n"+descriptionUrl+"\n"+appUrl;
        }
    }
    static final class Snapshot {
        final String videoId;
        final long positionMs,durationMs;
        final int rawState;
        final boolean videoConfirmed;
        private final long observed;
        Snapshot(String videoId,long positionMs,long durationMs,int rawState,boolean confirmed){
            this.videoId=videoId;this.positionMs=positionMs;this.durationMs=durationMs;
            this.rawState=rawState;videoConfirmed=confirmed;observed=now();
        }
        Snapshot unconfirmed(){return new Snapshot(videoId,positionMs,durationMs,rawState,false);}
    }
    private static Snapshot empty(){return new Snapshot("",-1,-1,-2,false);}
    static final class Session implements AutoCloseable {
        private String token="",sid="",gsid="";
        private long aid;
        private int rid=2,offset=1;
        private boolean forgotten;
        private Call active;
        private Snapshot snapshot=empty();
        synchronized Snapshot snapshot(){return snapshot;}
        synchronized boolean reusable(){return !forgotten;}
        synchronized void begin(Call call)throws IOException{
            call.check();if(forgotten||active!=null)throw failure();active=call;
        }
        synchronized void end(Call call){if(active==call)active=null;}
        synchronized void check(Call call)throws IOException{
            call.check();if(forgotten||active!=call)throw failure();
        }
        synchronized void update(Snapshot value,Call call)throws IOException{check(call);snapshot=value;}
        synchronized void token(String value,Call call)throws IOException{check(call);token=value;}
        synchronized void identity(String kind,String value,Call call)throws IOException{
            check(call);String previous=kind.equals("c")?sid:gsid;
            if(!previous.isEmpty()&&!previous.equals(value))throw failure();
            if(kind.equals("c"))sid=value;else gsid=value;
        }
        synchronized void event(long id,Call call)throws IOException{check(call);aid=Math.max(aid,id);}
        void forget(){
            Call pending;
            synchronized(this){forgotten=true;token=sid=gsid="";snapshot=empty();pending=active;active=null;}
            if(pending!=null)pending.close();
        }
        @Override public void close(){forget();}
    }

    static List<Device> discover(Call call)throws IOException{return discover(call,null);}
    static List<Device> discover(Call call,ManualMediaAddress target)throws IOException{return discover(call,target,device->{});}
    /** Reports each TV as soon as it has answered for itself. */
    static List<Device> discover(Call call,ManualMediaAddress target,java.util.function.Consumer<Device> answered)throws IOException{
        List<Device> found=new ArrayList<>();
        try{
            if(target!=null && !target.path().isEmpty()){
                String url="http://"+target.host()+":"+target.port()+target.path();
                return List.of(discoveredDevice(target.host(),url,call));
            }
            Map<String,String> advertisements=new LinkedHashMap<>();
            MulticastSocket socket=new MulticastSocket(null);
            try{
                call.attach(socket);if(target!=null)socket.setBroadcast(false);socket.bind(new InetSocketAddress(0));socket.setTimeToLive(1);
                InetAddress group=target!=null?android.net.InetAddresses.parseNumericAddress(target.host()):InetAddress.getByAddress(new byte[]{(byte)239,(byte)255,(byte)255,(byte)250});
                int port=target==null?1900:target.port();
                String authority=group.getHostAddress()+":"+port;
                for(String type:new String[]{SERVICE,DEVICE}){
                    byte[] message=("M-SEARCH * HTTP/1.1\r\nHOST: "+authority+"\r\nMAN: \"ssdp:discover\"\r\nMX: 1\r\nST: "+type+"\r\n\r\n").getBytes(StandardCharsets.US_ASCII);
                    call.check();socket.send(new DatagramPacket(message,message.length,group,port));
                }
                long end=now()+TimeUnit.SECONDS.toNanos(3);
                for(int count=0;count<64&&now()<end;count++){
                    socket.setSoTimeout(Math.min(call.left(3000),(int)Math.max(1,TimeUnit.NANOSECONDS.toMillis(end-now()))));
                    DatagramPacket packet=new DatagramPacket(new byte[4097],4097);
                    try{socket.receive(packet);}catch(SocketTimeoutException done){break;}
                    try{
                        String host=packet.getAddress().getHostAddress();
                        if(packet.getLength()>4096||!privateV4(host)||target!=null&&!target.host().equals(host))continue;
                        Map<String,String> h=headers(new ByteArrayInputStream(packet.getData(),0,packet.getLength()),4096);
                        if(!SERVICE.equals(h.get("st"))&&!DEVICE.equals(h.get("st")))continue;
                        String url=h.get("location");local(url,host);
                        if(advertisements.size()<8)advertisements.putIfAbsent(host,url);
                    }catch(Exception rejected){/* Untrusted advertisements never reach logs. */}
                }
            }finally{quietClose(socket);call.detach(socket);}
            for(Map.Entry<String,String> item:advertisements.entrySet()){
                call.check();
                try{
                    Device device=discoveredDevice(item.getKey(),item.getValue(),call);
                    found.add(device);answered.accept(device);
                }catch(Exception unavailable){call.check();}
            }
            call.check();return found;
        }catch(Exception e){throw failure();}
    }
    private static Device discoveredDevice(String host,String url,Call call)throws Exception{
        Device device=describe(host,url,call);
        try(Http h=localGet(device.appUrl,device.host,call)){app(xml(h.all(65536)),false);}
        return device;
    }
    private static Device describe(String host,String descriptionUrl,Call call)throws Exception{
        try(Http h=localGet(descriptionUrl,host,call)){
            Element root=xml(h.all(65536));
            if(!"Samsung".equalsIgnoreCase(field(root,"manufacturer")))throw failure();
            String advertised=h.headers.get("application-url");local(advertised,host);
            String appUrl=advertised.replaceAll("/+$","")+"/YouTube";local(appUrl,host);
            return new Device(field(root,"friendlyName"),host,field(root,"modelName"),field(root,"UDN"),descriptionUrl,appUrl);
        }
    }
    static String approvedScreen(Element dialApp, java.util.function.Predicate<String> permitsScreen) throws IOException {
        String screen = app(dialApp, true);
        if (!permitsScreen.test(screen)) throw failure();
        return screen;
    }

    static Session connect(Device device,Call call,java.util.function.Predicate<String> permitsScreen)throws IOException{
        Session session=new Session();
        try{
            session.begin(call);
            Device fresh=describe(device.host,device.descriptionUrl,call);
            if(!device.endpointIdentity.equals(fresh.endpointIdentity))throw failure();
            String screen;
            try(Http h=localGet(fresh.appUrl,fresh.host,call)){
                screen=approvedScreen(xml(h.all(65536)),permitsScreen);
            }
            try(Http h=cloud("POST",BASE+"pairing/get_lounge_token_batch",form("screen_ids",screen),call)){
                JSONObject obj=object(json(utf8(h.all(16384))));JSONArray screens=obj.getJSONArray("screens");
                if(screens.length()!=1)throw failure();JSONObject entry=object(screens.get(0));
                if(!screen.equals(entry.opt("screenId")))throw failure();session.token(secret(entry.opt("loungeToken")),call);
            }
            screen="";
            byte[] body=form("loungeIdToken",session.token,"device","REMOTE_CONTROL","name",NAME,"id",CLIENT,
                    "app","web","mdx-version","3","ui","false","capabilities","que,dsdtr,atp,vsp",
                    "magnaKey","cloudPairedDevice","deviceContext","user_agent=INAIR-Toolkit&window_width_points=&window_height_points=&os_name=android&ms=","theme","cl");
            session.check(call);
            try(Http h=cloud("POST",BASE+"bc/bind?RID=1&VER=8&CVER=1&auth_failure_option=send_error",body,call)){
                receive(h,session,call,true);
            }
            session.check(call);if(session.sid.isEmpty()||session.gsid.isEmpty())throw failure();return session;
        }catch(Exception e){session.forget();throw failure();}finally{session.end(call);}
    }
    static Snapshot poll(Session session,Call call)throws IOException{
        try{
            session.begin(call);send(session,"getNowPlaying",null,null,call);
            Snapshot observed;
            try(Http h=cloud("GET",channel(session,"rpc")+"&CI=0&TYPE=xmlhttp",null,call)){
                observed=receive(h,session,call,false);
            }
            session.update(observed,call);return observed;
        // The owner distinguishes expected poll cancellation from a failed session.
        }catch(Exception e){throw failure();}finally{session.end(call);}
    }
    static void command(Session session,String expectedVideoId,int action,long seekMs,Call call)throws IOException{
        try{
            session.begin(call);Snapshot s=session.snapshot();
            mutationGuard(session,expectedVideoId,call);
            if(action==1){
                String verb=(s.rawState==1||s.rawState==3)?"pause":(s.rawState==0||s.rawState==2||s.rawState==5)?"play":"";
                if(verb.isEmpty())throw failure();send(session,verb,null,expectedVideoId,call);
            }else if(action==0){
                if(seekMs<0||s.durationMs<=0||seekMs>s.durationMs)throw failure();
                send(session,"seekTo",java.math.BigDecimal.valueOf(seekMs,3).stripTrailingZeros().toPlainString(),expectedVideoId,call);
            }else throw failure();
            // An ACK is acceptance only. A subsequent poll must establish the new state.
            session.update(s.unconfirmed(),call);
        // send() forgets only an unacknowledged forward request that may have been written.
        }catch(Exception e){throw failure();}finally{session.end(call);}
    }
    private static void mutationGuard(Session session,String expectedVideoId,Call call)throws IOException{
        session.check(call);Snapshot s=session.snapshot();
        if(!video(expectedVideoId)||!s.videoConfirmed||!expectedVideoId.equals(s.videoId)
                ||now()-s.observed>TimeUnit.SECONDS.toNanos(2))throw failure();
    }
    static String[] metadata(String videoId,Call call)throws IOException{
        try{
            if(!video(videoId))throw failure();
            String path="/oembed?"+encoded("url","https://www.youtube.com/watch?v="+videoId,"format","json");
            try(Http h=cloud("GET",path,null,call)){
                JSONObject o=object(json(utf8(h.all(32768))));
                return new String[]{label(o.getString("title"),512),label(o.getString("author_name"),256)};
            }
        }catch(Exception e){throw failure();}
    }
    private static String channel(Session s,String rid)throws IOException{
        return BASE+"bc/bind?"+encoded("loungeIdToken",secret(s.token),"SID",secret(s.sid),"gsessionid",secret(s.gsid),
                "AID",Long.toString(s.aid),"name",NAME,"device","REMOTE_CONTROL","app","youtube-desktop","VER","8","v","2","RID",rid);
    }
    private static void send(Session s,String verb,String seek,String expectedVideoId,Call call)throws Exception{
        if(!Arrays.asList("getNowPlaying","play","pause","seekTo").contains(verb)||("seekTo".equals(verb)!=(seek!=null)))throw failure();
        if(!"getNowPlaying".equals(verb)&&!video(expectedVideoId))throw failure();
        Forward forward=new Forward(s,call,expectedVideoId);
        byte[] body=seek==null?form("count","1","ofs",Integer.toString(forward.offset),"req0__sc",verb)
                :form("count","1","ofs",Integer.toString(forward.offset),"req0__sc",verb,"req0_newTime",seek);
        try(Http h=request(CLOUD,443,true,"POST",channel(s,Integer.toString(forward.rid)),body,call,forward)){
            h.all(16384);forward.acknowledge();
        }finally{forward.finish();}
        // Forward-channel replies are ACKs, not event frames, and are never logged.
    }
    /** One forward-channel transaction. An uncertain write must never reuse its sequence. */
    static final class Forward {
        final Session session;final Call call;final String expectedVideoId;final int rid,offset;
        private boolean started,acknowledged,observationProtected;
        Forward(Session session,Call call,String expectedVideoId)throws IOException{
            this.session=session;this.call=call;this.expectedVideoId=expectedVideoId;
            synchronized(session){session.check(call);rid=session.rid;offset=session.offset;
                if(rid==Integer.MAX_VALUE||offset==Integer.MAX_VALUE)throw failure();}
        }
        void beforeWrite()throws IOException{
            // Only an ordinary status forward defers soft intent. Hard validity/deadlines
            // still apply throughout writes and ACK reads; mutations never get this guard.
            if(!started&&expectedVideoId==null){call.beginObservationForward();observationProtected=true;}
            session.check(call);if(expectedVideoId!=null)mutationGuard(session,expectedVideoId,call);
            started=true; // Set before the write: even an exception may follow a partial write.
        }
        void acknowledge()throws IOException{
            call.checkHard();
            synchronized(session){
                // Soft observation intent cannot abandon an in-flight forward sequence.
                if(!started||call.closed()||session.forgotten||session.active!=call||session.rid!=rid||session.offset!=offset)throw failure();
                session.rid++;session.offset++;acknowledged=true;
                if(expectedVideoId!=null)session.snapshot=session.snapshot.unconfirmed();
            }
        }
        void finish(){
            if(started&&!acknowledged)session.forget();
            if(observationProtected)call.endObservationForward();
        }
    }
    private static Snapshot receive(Http h,Session s,Call call,boolean binding)throws Exception{
        Frames frames=new Frames(h.body);Observation observation=new Observation(s.snapshot());
        int events=0;long end=now()+TimeUnit.SECONDS.toNanos(binding?4:5);
        h.body.end=end;
        while(now()<end){
            Object frame;
            try{frame=frames.next();}catch(SocketTimeoutException timeout){if(binding)throw timeout;break;}
            if(frame==null)break;
            if(!(frame instanceof JSONArray))throw failure();JSONArray batch=(JSONArray)frame;
            for(int i=0;i<batch.length();i++){
                if(++events>128)throw failure();JSONArray event=batch.getJSONArray(i);
                if(event.length()!=2)throw failure();Object number=event.get(0);
                if(!(number instanceof Long)||((Long)number)<0||((Long)number)>Integer.MAX_VALUE)throw failure();
                s.event((Long)number,call);JSONArray payload=event.getJSONArray(1);
                if(payload.length()==0||!(payload.get(0) instanceof String))throw failure();String kind=payload.getString(0);
                if(kind.equals("c")||kind.equals("S")){
                    if(payload.length()<2)throw failure();String value=secret(payload.get(1));
                    s.identity(kind,value,call);
                }else if(kind.equals("nowPlaying")||kind.equals("onStateChange")){
                    if(payload.length()!=2)throw failure();observation.accept(kind,object(payload.get(1)));
                }else if(Arrays.asList("loungeScreenDisconnected","stop","error","authFailure").contains(kind))throw failure();
            }
            s.check(call);
            if(binding&&!s.sid.isEmpty()&&!s.gsid.isEmpty())break;
            if(!binding&&observation.seenIdentity)break;
        }
        call.check();return observation.result();
    }
    /** State arriving before this response's identity is not assigned to an old video. */
    static final class Observation {
        private final Snapshot previous;
        private Snapshot value=empty();
        boolean seenIdentity;
        Observation(Snapshot previous){this.previous=previous;}
        void accept(String kind,JSONObject data)throws Exception{
            if("nowPlaying".equals(kind)){
                seenIdentity=true;Object id=data.opt("videoId");
                if(!(id instanceof String)||!video((String)id)){value=empty();return;}
                value=new Snapshot((String)id,millis(data.opt("currentTime")),millis(data.opt("duration")),state(data.opt("state")),true);
            }else if(seenIdentity&&video(value.videoId)){
                // A state event carrying a different ID cannot inherit this video's timeline.
                Object id=data.opt("videoId");
                if(id!=null&&id!=JSONObject.NULL&&!value.videoId.equals(id)){value=empty();return;}
                long position=millis(data.opt("currentTime")),duration=millis(data.opt("duration"));int state=state(data.opt("state"));
                value=new Snapshot(value.videoId,position>=0?position:value.positionMs,duration>=0?duration:value.durationMs,
                        state!=-2?state:value.rawState,true);
            }
        }
        Snapshot result(){return seenIdentity?value:previous.unconfirmed();}
    }
    private static double number(Object o){
        try{
            if(!(o instanceof Number)&&!(o instanceof String))return Double.NaN;
            String text=o.toString();if(text.length()>24||!text.matches("-?[0-9]+(?:\\.[0-9]+)?"))return Double.NaN;
            double value=Double.parseDouble(text);return Double.isFinite(value)?value:Double.NaN;
        }catch(Exception ignored){return Double.NaN;}
    }
    private static long millis(Object o){double n=number(o);return n>=0&&n<=604800?(long)(n*1000):-1;}
    private static int state(Object o){double n=number(o);return n>=-1&&n<=10000&&n==Math.rint(n)?(int)n:-2;}
    private static boolean video(String s){return s!=null&&s.matches("[A-Za-z0-9_-]{11}");}
    private static String secret(Object o)throws IOException{
        if(!(o instanceof String))throw failure();String s=(String)o;
        if(s.length()<1||s.length()>2048||!s.matches("[!-~]+"))throw failure();return s;
    }
    private static String label(String value,int max)throws IOException{
        if(value==null)throw failure();String s=value.trim();if(s.isEmpty()||s.length()>max)throw failure();
        for(int i=0;i<s.length();i++)if(Character.isISOControl(s.charAt(i)))throw failure();return s;
    }
    private static String encoded(String... pairs)throws IOException{
        try{StringBuilder b=new StringBuilder();for(int i=0;i<pairs.length;i+=2){if(i>0)b.append('&');
            b.append(URLEncoder.encode(pairs[i],"UTF-8")).append('=').append(URLEncoder.encode(pairs[i+1],"UTF-8"));}return b.toString();
        }catch(Exception e){throw failure();}
    }
    private static byte[] form(String... pairs)throws IOException{return encoded(pairs).getBytes(StandardCharsets.US_ASCII);}

    static boolean privateV4(String host){
        if(host==null||!host.matches("[0-9]{1,3}(?:\\.[0-9]{1,3}){3}"))return false;
        String[] parts=host.split("\\.");int[] n=new int[4];
        for(int i=0;i<4;i++){if(parts[i].length()>1&&parts[i].startsWith("0"))return false;n[i]=Integer.parseInt(parts[i]);if(n[i]>255)return false;}
        return n[0]==10||(n[0]==172&&n[1]>=16&&n[1]<=31)||(n[0]==192&&n[1]==168);
    }
    static URI local(String url,String peer)throws IOException{
        try{
            if(!privateV4(peer)||url==null||url.length()>1024||!url.matches("[!-~]+"))throw failure();URI u=new URI(url);
            if(!"http".equals(u.getScheme())||!peer.equals(u.getHost())||u.getRawUserInfo()!=null||u.getRawQuery()!=null||u.getRawFragment()!=null
                    ||u.getPort()==0||u.getPort()<-1||u.getPort()>65535||u.getRawPath().startsWith("//"))throw failure();
            return u;
        }catch(Exception e){throw failure();}
    }
    private static Http localGet(String url,String peer,Call call)throws Exception{
        URI u=local(url,peer);String path=u.getRawPath().isEmpty()?"/":u.getRawPath();
        return request(peer,u.getPort()==-1?80:u.getPort(),false,"GET",path,null,call);
    }
    private static Http cloud(String method,String path,byte[] body,Call call)throws Exception{
        if(!path.startsWith(BASE+"bc/bind?")&&!path.equals(BASE+"pairing/get_lounge_token_batch")&&!path.startsWith("/oembed?"))throw failure();
        return request(CLOUD,443,true,method,path,body,call);
    }
    private static InetAddress resolve(Call call)throws Exception{
        Future<InetAddress> future=DNS.submit(()->InetAddress.getByName(CLOUD));
        long end=now()+TimeUnit.MILLISECONDS.toNanos(call.left(2500));
        try{
            while(now()<end){call.check();try{return future.get(Math.min(100,call.left(100)),TimeUnit.MILLISECONDS);}catch(TimeoutException retry){}}
            throw failure();
        }finally{if(!future.isDone())future.cancel(true);DNS.purge();}
    }
    private static Http request(String host,int port,boolean tls,String method,String path,byte[] data,Call call)throws Exception{
        return request(host,port,tls,method,path,data,call,null);
    }
    private static Http request(String host,int port,boolean tls,String method,String path,byte[] data,Call call,Forward forward)throws Exception{
        call.check();Socket raw=new Socket(Proxy.NO_PROXY);boolean owned=false;
        try{
            call.attach(raw);
            InetAddress address;
            if(tls)address=resolve(call);
            else{if(!privateV4(host))throw failure();String[] parts=host.split("\\.");byte[] ip=new byte[4];for(int i=0;i<4;i++)ip[i]=(byte)Integer.parseInt(parts[i]);address=InetAddress.getByAddress(ip);}
            raw.connect(new InetSocketAddress(address,port),call.left(tls?2500:1000));raw.setSoTimeout(call.left(tls?4000:1000));
            Socket io=raw;
            if(tls){
                SSLContext context=SSLContext.getInstance("TLS");context.init(null,null,null);
                SSLSocket secure=(SSLSocket)context.getSocketFactory().createSocket(raw,CLOUD,443,true);
                SSLParameters parameters=secure.getSSLParameters();parameters.setEndpointIdentificationAlgorithm("HTTPS");
                parameters.setServerNames(Collections.singletonList(new SNIHostName(CLOUD)));secure.setSSLParameters(parameters);
                secure.setSoTimeout(call.left(4000));call.check();secure.startHandshake();io=secure;
            }
            if(!("GET".equals(method)||"POST".equals(method))||path.length()>16000||!path.matches("[!-~]+")||!path.startsWith("/"))throw failure();
            String text=method+" "+path+" HTTP/1.1\r\nHost: "+host+(port==80||port==443?"":":"+port)
                    +"\r\nConnection: close\r\nAccept-Encoding: identity\r\n";
            if(data!=null)text+="Content-Type: application/x-www-form-urlencoded\r\nContent-Length: "+data.length+"\r\n";
            byte[] head=(text+"\r\n").getBytes(StandardCharsets.US_ASCII);
            writeRequest(io.getOutputStream(),head,data,call,forward);
            Http result=response(raw,io,call);owned=true;return result;
        }finally{if(!owned){quietClose(raw);call.detach(raw);}}
    }
    private static Http response(Socket raw,Socket io,Call call)throws IOException{
        BufferedInputStream input=new BufferedInputStream(io.getInputStream(),4096);
        Map<String,String> fields=headers(input,16384);
        if(!"identity".equalsIgnoreCase(fields.getOrDefault("content-encoding","identity")))throw failure();
        return new Http(raw,io,input,fields,call);
    }
    static byte[] boundedResponse(Socket io,Call call,int cap)throws IOException{
        return response(io,io,call).all(cap);
    }
    /** A receiver answered with an HTTP error. */
    static final class Rejected extends IOException {
        final int status;
        Rejected(int status){super("YouTube TV unavailable");this.status=status;}
    }
    /** A command needs only its status. Some receivers leave the connection open afterwards. */
    static void accepted(Socket io)throws IOException{headers(new BufferedInputStream(io.getInputStream(),1024),16384);}
    static void writeRequest(OutputStream out,byte[] head,byte[] data,Call call,Forward forward)throws IOException{
        call.check();if(forward!=null)forward.beforeWrite();out.write(head);
        if(data!=null){call.check();if(forward!=null)forward.beforeWrite();out.write(data);}out.flush();
    }
    private static String line(InputStream input,int max)throws IOException{
        StringBuilder b=new StringBuilder();for(int count=0;count<=max;count++){
            int c=input.read();if(c<0)throw failure();if(c=='\r'){if(input.read()!='\n')throw failure();return b.toString();}
            if(c<32||c>126)throw failure();b.append((char)c);
        }throw failure();
    }
    private static Map<String,String> headers(InputStream input,int cap)throws IOException{
        String status=line(input,128);
        if(!status.matches("HTTP/1\\.[01] 200(?: .*)?")){
            if(status.matches("HTTP/1\\.[01] [0-9]{3}(?: .*)?"))throw new Rejected(Integer.parseInt(status.substring(9,12)));
            throw failure();
        }
        Map<String,String> headers=new HashMap<>();int total=status.length();
        for(int count=0;count<64;count++){
            String row=line(input,2048);total+=row.length()+2;if(total>cap)throw failure();if(row.isEmpty())return headers;
            int colon=row.indexOf(':');if(colon<=0)throw failure();String key=row.substring(0,colon).toLowerCase(Locale.ROOT);
            // RFC 9110 field-name token; UPnP uses names such as BOOTID.UPNP.ORG.
            if(!key.matches("[!#$%&'*+.^_`|~a-z0-9-]+"))throw failure();String value=row.substring(colon+1).trim();
            // Repeated irrelevant headers (e.g. Set-Cookie) are discarded, never applied.
            if(Arrays.asList("location","st","application-url","content-length","transfer-encoding","content-encoding").contains(key)){
                if(headers.put(key,value)!=null)throw failure();
            }
        }throw failure();
    }
    private static final class Http implements AutoCloseable {
        final Socket raw;final Call call;final Map<String,String> headers;final Body body;
        Http(Socket raw,Socket io,InputStream input,Map<String,String> headers,Call call)throws IOException{
            this.raw=raw;this.call=call;this.headers=headers;body=new Body(input,io,headers,call);
        }
        byte[] all(int cap)throws IOException{
            ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] block=new byte[2048];int n;
            while((n=body.read(block))>=0){if(out.size()+n>cap)throw failure();out.write(block,0,n);}return out.toByteArray();
        }
        public void close(){quietClose(raw);call.detach(raw);}
    }
    /** Minimal HTTP/1.1 body reader, bounded also for chunk metadata and trailers. */
    private static final class Body extends InputStream {
        final InputStream input;final Socket socket;final Call call;final boolean chunked;
        long remaining;int total,chunks;boolean chunkEnd,done;long end=Long.MAX_VALUE;
        Body(InputStream input,Socket socket,Map<String,String> h,Call call)throws IOException{
            this.input=input;this.socket=socket;this.call=call;
            String transfer=h.get("transfer-encoding"),length=h.get("content-length");
            if(transfer!=null&&(!transfer.equalsIgnoreCase("chunked")||length!=null))throw failure();chunked=transfer!=null;
            if(length!=null){if(!length.matches("[0-9]{1,6}"))throw failure();remaining=Long.parseLong(length);if(remaining>BODY)throw failure();}
            else remaining=chunked?0:-1;
        }
        private void check()throws IOException{
            call.check();long left=TimeUnit.NANOSECONDS.toMillis(end-now());if(left<=0)throw new SocketTimeoutException();
            socket.setSoTimeout((int)Math.min(call.left(4000),Math.max(1,left)));
        }
        private String bodyLine(int cap)throws IOException{
            return line(new InputStream(){@Override public int read()throws IOException{check();return input.read();}},cap);
        }
        @Override public int read()throws IOException{byte[] one=new byte[1];return read(one,0,1)<0?-1:one[0]&255;}
        @Override public int read(byte[] b,int off,int len)throws IOException{
            if(len==0)return 0;if(done)return -1;check();
            if(chunked&&remaining==0){
                if(chunkEnd&&!bodyLine(0).isEmpty())throw failure();
                if(++chunks>4096)throw failure();String text=bodyLine(128);int extension=text.indexOf(';');if(extension>=0)text=text.substring(0,extension);
                if(!text.matches("[0-9a-fA-F]{1,8}"))throw failure();remaining=Long.parseLong(text,16);if(remaining>BODY-total)throw failure();
                if(remaining==0){for(int i=0;i<16;i++){if(bodyLine(1024).isEmpty()){done=true;return -1;}}throw failure();}chunkEnd=true;
            }else if(!chunked&&remaining==0){done=true;return -1;}
            int n=input.read(b,off,(int)Math.min(len,remaining<0?len:remaining));
            if(n<0){if(chunked||remaining>0)throw failure();done=true;return -1;}
            total+=n;if(total>BODY)throw failure();if(remaining>0)remaining-=n;return n;
        }
    }
    private static String utf8(byte[] data)throws CharacterCodingException{
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(data)).toString();
    }
    static Element xml(byte[] bytes)throws Exception{
        String text=utf8(bytes);String upper=text.toUpperCase(Locale.ROOT);
        if(text.indexOf('\0')>=0||upper.contains("<!DOCTYPE")||upper.contains("<!ENTITY"))throw failure();
        boundXml(text);
        DocumentBuilderFactory factory=DocumentBuilderFactory.newInstance();factory.setNamespaceAware(true);factory.setExpandEntityReferences(false);
        javax.xml.parsers.DocumentBuilder builder=factory.newDocumentBuilder();
        builder.setEntityResolver((publicId,systemId)->{throw new org.xml.sax.SAXException("Blocked entity");});
        builder.setErrorHandler(new org.xml.sax.helpers.DefaultHandler(){
            @Override public void error(org.xml.sax.SAXParseException e)throws org.xml.sax.SAXException{throw new org.xml.sax.SAXException("Invalid XML");}
            @Override public void fatalError(org.xml.sax.SAXParseException e)throws org.xml.sax.SAXException{throw new org.xml.sax.SAXException("Invalid XML");}
        });
        return builder.parse(new InputSource(new StringReader(text))).getDocumentElement();
    }
    /** The tree builder recurses, so deep nesting has to be refused before it runs. */
    private static void boundXml(String text)throws Exception{
        int[] seen=new int[2];
        javax.xml.parsers.SAXParserFactory.newInstance().newSAXParser().parse(new InputSource(new StringReader(text)),new org.xml.sax.helpers.DefaultHandler(){
            @Override public void startElement(String uri,String local,String name,org.xml.sax.Attributes attributes)throws org.xml.sax.SAXException{
                if(++seen[0]>24||++seen[1]>2048)throw new org.xml.sax.SAXException("Too many elements");
            }
            @Override public void endElement(String uri,String local,String name){seen[0]--;}
        });
    }
    private static String tag(Node n){return n.getLocalName()!=null?n.getLocalName():n.getNodeName();}
    private static String field(Element parent,String name)throws IOException{
        NodeList list=parent.getElementsByTagNameNS("*",name);if(list.getLength()!=1)throw failure();return list.item(0).getTextContent();
    }
    private static String app(Element root,boolean getScreen)throws IOException{
        Map<String,Element> children=new HashMap<>();NodeList list=root.getChildNodes();
        for(int i=0;i<list.getLength();i++)if(list.item(i) instanceof Element){Element e=(Element)list.item(i);if(children.put(tag(e),e)!=null)throw failure();}
        if(!children.containsKey("name")||!children.containsKey("state")||!"YouTube".equals(children.get("name").getTextContent())
                ||!"running".equals(children.get("state").getTextContent()))throw failure();
        if(!getScreen)return "";Element additional=children.get("additionalData");if(additional==null)throw failure();return secret(field(additional,"screenId"));
    }
    /** Wire lengths count Unicode scalar values, not UTF-8 bytes or Java UTF-16 units. */
    static final class Frames {
        final Reader reader;int count;
        Frames(InputStream stream){reader=new InputStreamReader(stream,StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT));}
        Object next()throws Exception{
            StringBuilder header=new StringBuilder();int c=reader.read();if(c<0)return null;
            while(c!='\n'){if(c<'0'||c>'9'||header.length()>=5)throw failure();header.append((char)c);c=reader.read();}
            if(!header.toString().matches("[1-9][0-9]{0,4}"))throw failure();int length=Integer.parseInt(header.toString());
            if(length>FRAME||++count>32)throw failure();StringBuilder payload=new StringBuilder();
            for(int i=0;i<length;i++){
                c=reader.read();if(c<0)throw failure();char first=(char)c;payload.append(first);
                if(Character.isHighSurrogate(first)){int second=reader.read();if(second<0||!Character.isLowSurrogate((char)second))throw failure();payload.append((char)second);}
                else if(Character.isLowSurrogate(first))throw failure();
            }return json(payload.toString());
        }
    }
    private static JSONObject object(Object value)throws IOException{if(!(value instanceof JSONObject))throw failure();return (JSONObject)value;}
    // Android's JSONTokener is intentionally lenient. This small bounded parser accepts
    // strict JSON only, rejects duplicate keys, and caps depth before constructing objects.
    static Object json(String text)throws Exception{return new Json(text).parse();}
    private static final class Json {
        final String text;int pos,nodes;
        Json(String text)throws IOException{if(text.length()>65536)throw failure();this.text=text;}
        void space(){while(pos<text.length()&&" \t\r\n".indexOf(text.charAt(pos))>=0)pos++;}
        Object parse()throws Exception{Object v=value(0);space();if(pos!=text.length())throw failure();return v;}
        Object value(int depth)throws Exception{
            space();if(depth>16||++nodes>4096||pos>=text.length())throw failure();char c=text.charAt(pos);
            if(c=='"')return string();
            if(c=='{'||c=='['){
                boolean map=c=='{';pos++;JSONObject object=new JSONObject();JSONArray array=new JSONArray();space();char close=map?'}':']';
                if(pos<text.length()&&text.charAt(pos)==close){pos++;return map?object:array;}
                while(true){
                    if(map){space();String key=string();if(object.has(key))throw failure();space();if(pos>=text.length()||text.charAt(pos++)!=':')throw failure();object.put(key,value(depth+1));}
                    else array.put(value(depth+1));space();if(pos>=text.length())throw failure();char next=text.charAt(pos++);
                    if(next==close)return map?object:array;if(next!=',')throw failure();
                }
            }
            for(String literal:new String[]{"true","false","null"})if(text.startsWith(literal,pos)){pos+=literal.length();return literal.equals("null")?JSONObject.NULL:literal.equals("true");}
            int start=pos;while(pos<text.length()&&"-+0123456789.eE".indexOf(text.charAt(pos))>=0)pos++;
            String n=text.substring(start,pos);if(n.length()>32||!n.matches("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?"))throw failure();
            if(n.indexOf('.')<0&&n.indexOf('e')<0&&n.indexOf('E')<0)return Long.valueOf(n);
            double d=Double.parseDouble(n);if(!Double.isFinite(d))throw failure();return d;
        }
        String string()throws Exception{
            if(pos>=text.length()||text.charAt(pos++)!='"')throw failure();StringBuilder b=new StringBuilder();
            while(pos<text.length()){
                char c=text.charAt(pos++);if(c=='"'){
                    String s=b.toString();for(int i=0;i<s.length();i++){char ch=s.charAt(i);if(Character.isHighSurrogate(ch)){if(++i>=s.length()||!Character.isLowSurrogate(s.charAt(i)))throw failure();}else if(Character.isLowSurrogate(ch))throw failure();}return s;
                }
                if(c<' ')throw failure();if(c=='\\'){
                    if(pos>=text.length())throw failure();c=text.charAt(pos++);
                    int at="\"\\/bfnrt".indexOf(c);if(at>=0)c="\"\\/\b\f\n\r\t".charAt(at);
                    else if(c=='u'){if(pos+4>text.length())throw failure();String hex=text.substring(pos,pos+4);if(!hex.matches("[0-9a-fA-F]{4}"))throw failure();c=(char)Integer.parseInt(hex,16);pos+=4;}else throw failure();
                }
                b.append(c);if(b.length()>4096)throw failure();
            }throw failure();
        }
    }
}
