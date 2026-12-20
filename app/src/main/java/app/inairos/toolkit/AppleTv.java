package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Network;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/**
 * Apple TV's local remote service. Apple doesn't document it, so a tvOS update can change it. Toolkit pairs with the code on
 * the TV and keeps its own key for each Apple TV.
 */
final class AppleTv {
    static final String PREFIX="apple-tv:";
    static final int CODE_LENGTH=4;
    static final String ACCESS="Apple TV Settings › AirPlay and HomeKit";
    private static final String STORE="apple_tv_pairings", ALIAS="toolkit_apple_tv_v1", SERVICE="_companion-link._tcp.local";
    /** Stands for a dot inside a name, since dots separate the parts of a DNS name. */
    private static final char DOT='\1';
    static int searchPort=5353;
    private AppleTv(){}

    /** The Apple TV only lets its own household pair. */
    static final class PairingOff extends IOException { }

    record Info(String name,int port,boolean pairs){}

    static void discover(Context c,BooleanSupplier active,java.util.function.Consumer<String> found)throws IOException{
        WebOsDiscovery.search(c,active,new String[]{SERVICE},AppleTv::advertised,0,WebOsDiscovery.SETUP_MS,found);
    }
    /** Other Apple devices answer the same search. */
    static boolean advertised(String packet){
        String text=packet.toLowerCase(Locale.ROOT);
        return text.contains("_companion-link") && (!text.contains("rpmd=") || text.contains("rpmd=appletv"));
    }
    static byte[] question(String name,int type){
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        out.write(new byte[]{0,0,0,0,0,1,0,0,0,0,0,0},0,12);
        for(String label:name.split("\\.")){
            byte[] text=label.replace(DOT,'.').getBytes(StandardCharsets.UTF_8);
            out.write(text.length);out.write(text,0,text.length);
        }
        out.write(new byte[]{0,0,(byte)type,0,1},0,5);
        return out.toByteArray();
    }
    /** Reads the name and the port an Apple TV uses now. The port can change when it restarts. */
    static Info read(Context c,Network lan,String address,YouTubeTvWire.Call call)throws Exception{
        InetAddress host=WebOsDiscovery.address(address);
        if(!RokuTv.directlyConnected(c,lan,host))throw new RokuTv.OtherNetwork();
        try(DatagramSocket socket=new DatagramSocket()){
            call.attach(socket);
            lan.bindSocket(socket);
            Answer answer=new Answer();
            byte[] data=new byte[9000];
            for(int tries=0;tries<4;tries++){
                byte[] ask=answer.instance.isEmpty()?question(SERVICE,Answer.POINTER):question(answer.instance,255);
                socket.send(new DatagramPacket(ask,ask.length,host,searchPort));
                try{
                    for(int i=0;i<8;i++){
                        socket.setSoTimeout(call.left(700));
                        DatagramPacket reply=new DatagramPacket(data,data.length);
                        socket.receive(reply);
                        if(!host.equals(reply.getAddress()))continue;
                        answer.add(data,reply.getLength());
                        Info info=answer.info();
                        if(info!=null)return info;
                        if(!answer.instance.isEmpty())break;
                    }
                }catch(SocketTimeoutException quiet){ /* Ask again. */ }
            }
            throw new SocketTimeoutException();
        }finally{call.check();}
    }
    /** The parts of a multicast DNS reply that describe an Apple TV. */
    static final class Answer {
        static final int POINTER=12, TEXT=16, SERVER=33;
        String instance="";
        private final Map<String,Integer> ports=new HashMap<>();
        private final Map<String,String> details=new HashMap<>();

        void add(byte[] packet,int length)throws IOException{
            ByteBuffer in=ByteBuffer.wrap(packet,0,length);
            try{
                in.getInt();
                int questions=in.getShort()&0xffff,records=in.getShort()&0xffff;
                records+=(in.getShort()&0xffff)+(in.getShort()&0xffff);
                for(int i=0;i<questions;i++){name(in);in.getInt();}
                for(int i=0;i<records;i++){
                    String owner=name(in);
                    int type=in.getShort()&0xffff;
                    in.getShort();in.getInt();
                    int size=in.getShort()&0xffff,end=in.position()+size;
                    if(end>length)return;
                    in.limit(end);
                    if(type==POINTER && owner.equalsIgnoreCase(SERVICE)){if(instance.isEmpty())instance=name(in);}
                    else if(type==SERVER){in.getInt();ports.put(owner,in.getShort()&0xffff);}
                    else if(type==TEXT){
                        StringBuilder text=new StringBuilder("\n");
                        while(in.position()<end){
                            int part=in.get()&0xff;
                            if(part>end-in.position())break;
                            text.append(new String(packet,in.position(),part,StandardCharsets.UTF_8)).append('\n');
                            in.position(in.position()+part);
                        }
                        details.put(owner,text.toString().toLowerCase(Locale.ROOT));
                    }
                    in.limit(length);in.position(end);
                }
            }catch(BufferUnderflowException | IllegalArgumentException damaged){throw new IOException("Unexpected reply");}
        }
        private static String name(ByteBuffer in){
            StringBuilder name=new StringBuilder();
            int after=-1;
            for(int parts=0;parts<64;parts++){
                int size=in.get()&0xff;
                if(size==0){
                    if(after>=0)in.position(after);
                    return name.toString();
                }
                if(size>=0xc0){
                    int target=(size&0x3f)<<8|in.get()&0xff;
                    if(after<0)after=in.position();
                    in.position(target);
                }else{
                    byte[] label=new byte[size];in.get(label);
                    if(name.length()>0)name.append('.');
                    name.append(new String(label,StandardCharsets.UTF_8).replace('.',DOT));
                }
            }
            throw new IllegalArgumentException();
        }
        /** Null until the port and the model are known. */
        Info info()throws IOException{
            Integer port=ports.get(instance);String text=details.get(instance);
            if(port==null || text==null)return null;
            String model=value(text,"rpmd");
            if(!model.isEmpty() && !model.startsWith("appletv"))throw new IOException("Not an Apple TV");
            int flags;
            try{flags=Integer.decode(value(text,"rpfl"));}catch(NumberFormatException missing){flags=0x4000;}
            String label=RokuTv.clean(instance.substring(0,Math.max(0,instance.toLowerCase(Locale.ROOT).lastIndexOf("."+SERVICE))).replace(DOT,'.'));
            return new Info(label.isEmpty()?"Apple TV":label,port,(flags&4)==0);
        }
        private static String value(String text,String key){
            int at=text.indexOf("\n"+key+"=");
            return at<0?"":text.substring(at+key.length()+2,text.indexOf('\n',at+1));
        }
    }

    /** An Apple TV that is showing its code. */
    static final class Pairing implements AutoCloseable {
        final String host,replaces;
        final CompanionWire wire=new CompanionWire();
        private Info info;
        Pairing(String host,String replaces){this.host=host;this.replaces=replaces;}
        void requestCode(Context c,YouTubeTvWire.Call call)throws Exception{
            Network lan=WebOsDiscovery.lan(c);
            info=read(c,lan,host,call);
            if(!info.pairs())throw new PairingOff();
            call.attach(wire); // The call closes it if this takes too long or fails.
            wire.connect(lan,WebOsDiscovery.address(host),info.port());
            wire.requestCode();
            call.detach(wire);
        }
        /** Returns the saved Apple TV. The same one keeps its entry and name, also at a new address. */
        String finish(Context c,String code,BooleanSupplier wanted)throws Exception{
            try(wire;YouTubeTvWire.Call call=new YouTubeTvWire.Call(15000,wanted)){
                call.attach(wire);
                return save(c,this,wire.pair(code,"INAIR OS Toolkit"),wanted);
            }
        }
        @Override public void close(){wire.close();}
    }

    static final class Remote extends KeyRemote {
        static final int UP=1,DOWN=2,LEFT=3,RIGHT=4,BACK=5,SELECT=6,HOME=7,LOUDER=8,QUIETER=9,SLEEP=12,WAKE=13,PLAY_PAUSE=14;
        private static final int VOLUME=0x100;
        private final Context app;
        private final String id;
        private final BooleanSupplier valid;
        private volatile CompanionWire wire,reading;
        private volatile boolean readAgain;
        /** The TV key this connection was checked against. */
        private String pin="";
        private volatile boolean ended;
        volatile LgRemotePanel.PowerState power=LgRemotePanel.PowerState.UNKNOWN;
        /** From 0 to 100, or -1. */
        volatile int level=-1;
        /** Whether this Apple TV controls the volume of what it's connected to. */
        volatile boolean volume;
        /** Called when the Apple TV reports a change or the connection ends. */
        private final Runnable changed;
        Remote(Context app,String id,BooleanSupplier valid,Runnable changed){
            this.app=app;this.id=id;this.valid=valid;this.changed=changed;
        }
        /** The connection that ended, or null. */
        CompanionWire lost(){CompanionWire open=wire;return open!=null && !open.open()?open:null;}
        @Override public void close(){
            ended=true;super.close();
            CompanionWire open=wire;
            if(open!=null)open.close();
        }
        @Override LgRemotePanel.PowerState open()throws Exception{ready();return power;}

        private synchronized CompanionWire ready()throws Exception{
            JSONObject saved=record(app,id);
            CompanionWire open=wire;
            if(open!=null && open.open() && pin.equals(saved.getString("pin"))){permit();return open;}
            if(open!=null)open.close();
            Network lan=WebOsDiscovery.lan(app);
            String host=saved.getString("host");
            int port;
            try{port=request(this::current,call->read(app,lan,host,call)).port();}
            catch(SocketTimeoutException quiet){port=saved.getInt("port");}
            if(!RokuTv.directlyConnected(app,lan,WebOsDiscovery.address(host)))throw new RokuTv.OtherNetwork();
            open=new CompanionWire();wire=open;pin=saved.getString("pin");
            try(YouTubeTvWire.Call call=new YouTubeTvWire.Call(15000,this::current)){
                call.attach(open);
                open.connect(lan,WebOsDiscovery.address(host),port);
                CompanionWire.Credentials key=credentials(id,saved);
                open.unlock(key);
                start(open,key.podId());
                call.detach(open);
                permit();
                return open;
            }catch(Exception failed){open.close();throw failed;}
        }
        /** The owner may have left this remote, or forgotten the Apple TV, while it connected. */
        private void permit()throws IOException{if(!current())throw new IOException();}
        private boolean current(){return !ended && valid.getAsBoolean() && saved(app,id);}
        private void start(CompanionWire open,String pod)throws Exception{
            open.listen((name,content)->event(open,name,content),()->{if(!ended)changed.run();});
            // The Apple TV expects these from a remote before it accepts buttons.
            open.request("_systemInfo",Opack.map("_bf",0,"_cf",512,"_clFl",128,"_i",pod.substring(24),
                    "_idsID",pod.getBytes(StandardCharsets.US_ASCII),"_pubID",address(pod),"_sf",256,"_sv","170.18",
                    "model","iPhone10,6","name","INAIR OS Toolkit"));
            open.request("_touchStart",Opack.map("_height",1000.0,"_tFl",0,"_width",1000.0));
            open.request("_sessionStart",Opack.map("_srvT","com.apple.tvremoteservices",
                    "_sid",new java.util.Random().nextInt()&0xffffffffL));
            for(String event:new String[]{"_iMC","SystemStatus","TVSystemStatus"})
                open.tell(CompanionWire.MESSAGE,"_interest",Opack.map("_regEvents",List.of(event)));
            open.tell(CompanionWire.REQUEST,"TVRCSessionStart",Opack.map("ProtocolVersionKey","1.2"));
            try{status(open.request("FetchAttentionState",Opack.map(),1500));}
            catch(UnsupportedOperationException | IOException unknown){
                // Some versions of tvOS don't answer this. Their events can still report the power state.
                if(!open.open())throw unknown;
            }
        }
        /** A made-up hardware address that stays the same for this pairing. */
        private static String address(String pod){
            return ("02"+pod.substring(26)).toUpperCase(Locale.ROOT).replaceAll("(..)(?=.)","$1:");
        }
        private void status(Map<?,?> content){
            if(content.get("state") instanceof Long state)
                power=state==1?LgRemotePanel.PowerState.STANDBY:state>=2 && state<=4?LgRemotePanel.PowerState.ON:LgRemotePanel.PowerState.UNKNOWN;
        }
        private void event(CompanionWire open,String name,Map<?,?> content){
            if(name.endsWith("SystemStatus"))status(content);
            else if(name.equals("_iMC") && content.get("_mcF") instanceof Long flags){
                volume=(flags&VOLUME)!=0;
                if(volume)readLevel(open);else level=-1;
            }else return;
            changed.run();
        }
        /** One question at a time. A change meanwhile asks once more. */
        private void readLevel(CompanionWire open){
            if(reading==open){readAgain=true;return;}
            reading=open;readAgain=false;
            try{
                open.ask("_mcc",Opack.map("_mcc",5)).thenAccept(answer->{
                    reading=null;
                    if(open!=wire || !volume)return;
                    if(readAgain){readLevel(open);return;}
                    if(answer.get("_c") instanceof Map<?,?> sound && sound.get("_vol") instanceof Double now && now>=0 && now<=1){
                        level=(int)Math.round(now*100);changed.run();
                    }
                });
            }catch(Exception unavailable){ /* The buttons still work. */ }
        }

        private void button(int button,boolean tap)throws Exception{
            CompanionWire open=ready();
            if(tap)open.tell(CompanionWire.REQUEST,"_hidC",Opack.map("_hBtS",1,"_hidC",button));
            open.request("_hidC",Opack.map("_hBtS",2,"_hidC",button));
        }
        @Override void press(WebOsWire.NavKey key)throws Exception{
            button(switch(key){
                case UP -> UP;case DOWN -> DOWN;case LEFT -> LEFT;case RIGHT -> RIGHT;
                case OK -> SELECT;case BACK -> BACK;case HOME,MENU,SETTINGS -> HOME;
            },true);
        }
        @Override void volume(int key)throws Exception{
            button(key==android.view.KeyEvent.KEYCODE_VOLUME_UP?LOUDER:QUIETER,true);
        }
        @Override void power()throws Exception{
            ready();
            boolean wake=power==LgRemotePanel.PowerState.STANDBY;
            button(wake?WAKE:SLEEP,false);
            power=wake?LgRemotePanel.PowerState.ON:LgRemotePanel.PowerState.STANDBY;
            changed.run();
        }
        /** Play/Pause, or 10 seconds back or forward. */
        void media(int action)throws Exception{
            if(action==4 || action==5)
                ready().request("_mcc",Opack.map("_mcc",7,"_skpS",action==4?-10.0:10.0));
            else button(PLAY_PAUSE,true);
        }
        /** Play or pause exactly, for a voice command. */
        void playback(boolean play)throws Exception{ready().request("_mcc",Opack.map("_mcc",play?1:2));}
    }

    static SharedPreferences records(Context c){return c.getSharedPreferences(STORE,Context.MODE_PRIVATE);}
    static List<String> keys(Context c){
        List<String> ids=new ArrayList<>(records(c).getAll().keySet());
        ids.removeIf(id->!id.startsWith(PREFIX));java.util.Collections.sort(ids);return ids;
    }
    static boolean saved(Context c,String id){return id.startsWith(PREFIX) && records(c).contains(id);}
    private static JSONObject record(Context c,String id)throws Exception{
        if(!saved(c,id) || !AppPreferences.areRemoteCastControlsEnabled(c))throw new IOException();
        return new JSONObject(records(c).getString(id,""));
    }
    static String host(Context c,String id){
        try{return record(c,id).getString("host");}catch(Exception missing){return "";}
    }
    static String label(Context c,String id){
        try{return record(c,id).getString("name");}catch(Exception missing){return "Apple TV";}
    }
    private static CompanionWire.Credentials credentials(String id,JSONObject entry)throws Exception{
        String[] secret=TvPairingSecret.decrypt(ALIAS,id,entry).split(" ");
        return new CompanionWire.Credentials(Base64.decode(secret[0],Base64.NO_WRAP),Base64.decode(entry.getString("pin"),Base64.NO_WRAP),
                secret[1],Base64.decode(secret[2],Base64.NO_WRAP));
    }
    private static String save(Context c,Pairing pairing,CompanionWire.Credentials key,BooleanSupplier wanted)throws Exception{
        String id=pairing.replaces,pin=Base64.encodeToString(key.tvKey(),Base64.NO_WRAP);
        for(String known:keys(c))if(pin.equals(record(c,known).optString("pin")))id=known;
        boolean known=saved(c,id);
        if(!known && !id.isEmpty())throw new IOException(); // Forgotten while pairing again.
        if(!known && keys(c).size()>=16)throw new IOException("Forget a saved Apple TV first");
        String name=known?label(c,id):pairing.info.name();
        if(!known)id=PREFIX+UUID.randomUUID();
        JSONObject entry=TvPairingSecret.seal(ALIAS,id,pairing.host,pin,Base64.encodeToString(key.tvId(),Base64.NO_WRAP)+" "+key.podId()
                +" "+Base64.encodeToString(key.podSeed(),Base64.NO_WRAP)).put("name",name).put("port",pairing.info.port());
        synchronized(AppleTv.class){
            if(!wanted.getAsBoolean() || known!=saved(c,id) || !records(c).edit().putString(id,entry.toString()).commit())throw new IOException();
        }
        return id;
    }
    static synchronized void rename(Context c,String id,String name)throws Exception{
        if(!records(c).edit().putString(id,record(c,id).put("name",name).toString()).commit())throw new IOException();
    }
    static synchronized boolean forget(Context c,String id){return id.startsWith(PREFIX) && records(c).edit().remove(id).commit();}
}
