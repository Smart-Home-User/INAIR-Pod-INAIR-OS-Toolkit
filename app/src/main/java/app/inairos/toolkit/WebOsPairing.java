package app.inairos.toolkit;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.*;
import java.io.IOException;
import java.util.concurrent.*;

/** One foreground pairing flow. Rows carry immutable identities across async refreshes. */
final class WebOsPairing {
    record Row(String id,String title,String detail,String hint){}
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static final ThreadPoolExecutor IO=new ThreadPoolExecutor(0,3,15,TimeUnit.SECONDS,
            new SynchronousQueue<>(),new ThreadPoolExecutor.AbortPolicy());
    interface NetworkAccess {
        List<String> search(Context c,java.util.function.BooleanSupplier active) throws Exception;
        /** Also offers each address as it answers. */
        default List<String> search(Context c,java.util.function.BooleanSupplier active,java.util.function.Consumer<String> found) throws Exception{
            return search(c,active);
        }
        void connect(WebOsWire wire,Context c,String host) throws Exception;
    }
    private static final NetworkAccess LAN=new NetworkAccess(){
        public List<String> search(Context c,java.util.function.BooleanSupplier active) throws Exception{return WebOsDiscovery.search(c,active);}
        public List<String> search(Context c,java.util.function.BooleanSupplier active,java.util.function.Consumer<String> found) throws Exception{
            return WebOsDiscovery.search(c,active,found);
        }
        public void connect(WebOsWire wire,Context c,String host) throws Exception{wire.connect(c,host,null);}
    };
    private final NetworkAccess network;
    private final Context context;
    private final Runnable changed;
    private final String nonce=UUID.randomUUID().toString();
    private volatile int generation;
    private List<Row> rows=List.of();
    private WebOsWire call;
    private String host="",pin="",credential="";
    private String retryTarget = "";
    synchronized String retryTarget() { return retryTarget; }
    volatile String paired="";
    private Runnable expiry;
    private boolean closed;
    private volatile long searchUntil;
    /** When the search for TVs ends, or 0 while nothing is being searched. */
    long searchUntil(){return searchUntil;}
    WebOsPairing(Context context,Runnable changed){this(context,changed,LAN);}
    WebOsPairing(Context context,Runnable changed,NetworkAccess network){
        this.context=context.getApplicationContext();this.changed=changed;this.network=network;
    }
    private Row row(String id,String title,String detail,String hint){return new Row(nonce+":"+generation+":"+id,title,detail,hint);}
    synchronized boolean networkBlocked(){
        return !rows.isEmpty() && (rows.get(0).title().equals(WebOsDiscovery.Stage.BLOCKED.title)
                || rows.get(0).title().equals(WebOsDiscovery.Stage.UNAVAILABLE.title));
    }
    synchronized List<Row> rows(){return rows;}
    private void show(List<Row> next){rows=List.copyOf(next);MAIN.post(changed);}
    private boolean enabled(){return AppPreferences.areRemoteCastControlsEnabled(context);}
    private void message(String title,String detail){show(List.of(row("info",title,detail,""),row("retry","Search again","LG webOS","Keep your TV awake")));}
    synchronized void start(){
        if(closed)return;
        clear();retryTarget="";int epoch=generation;
        if(!enabled()){message("Network media is off","Turn it on in Media Controls");return;}
        searchUntil=SystemClock.elapsedRealtime()+WebOsDiscovery.SETUP_MS;
        show(List.of(row("info","Looking for LG TVs…","Searching","Keep your TV awake")));
        List<String> answered=new ArrayList<>();
        try{IO.execute(()->{
            try{
                List<String> found=network.search(context,()->generation==epoch && enabled(),host->{
                    synchronized(this){
                        if(closed||generation!=epoch)return;
                        answered.add(host);
                        List<Row> next=hosts(answered);
                        if(!next.isEmpty())show(next);
                    }
                });
                synchronized(this){
                    if(closed||generation!=epoch)return;
                    searchUntil=0;
                    List<Row> next=hosts(found);
                    if(found.isEmpty())message("No LG TVs found","Check Wi-Fi or enter the TV’s IP");
                    else if(next.isEmpty())message("TV already paired","Choose your TV in Paired devices");
                    else show(next);
                }
            }catch(WebOsDiscovery.SearchFailure error){
                fail(epoch,error.stage.title,error.stage.detail);
            }catch(Exception error){fail(epoch,"TV search unavailable","Try again in a moment");}
        });}catch(RejectedExecutionException busy){searchUntil=0;message("Pairing is busy","Try again in a moment");}
    }
    private List<Row> hosts(List<String> found){
        List<Row> next=new ArrayList<>();
        for(String ip:found)if(!WebOsDevices.hasHost(context,ip))next.add(row("host/"+ip,"LG TV · "+ip,"Pair with this TV","Approve the request on the TV"));
        return next;
    }
    synchronized void choose(String id){
        if(closed||!enabled())return;
        Row shown=null;for(Row r:rows)if(r.id().equals(id))shown=r;
        if(shown==null)return;
        String action=id.substring(id.lastIndexOf(':')+1);
        if("retry".equals(action)){start();return;}
        if("reconnect".equals(action)){
            if(WebOsDevices.hasHost(context,retryTarget)){
                clear();retryTarget="";message("TV already paired","Choose your TV in Paired devices");return;
            }
            begin(retryTarget);
            return;
        }
        if(action.startsWith("host/"))begin(action.substring(5));
        else if("save".equals(action)&&!credential.isEmpty()){
            String selected=host,key=credential,identity=pin;
            clear();int epoch=generation;
            show(List.of(row("info","Saving pairing…",selected,"")));
            try{IO.execute(()->{
                try{
                    if(generation!=epoch || !enabled())return;
                    String savedId=WebOsDevices.save(context,selected,identity,key);
                    synchronized(this){
                        if(closed || generation!=epoch)return;
                        paired=savedId;show(List.of(row("done","Paired with LG TV",selected,"Back to media sources")));
                    }
                }catch(Exception failure){fail(epoch,"Couldn’t save this TV","Check saved devices and retry");}
            });}catch(RejectedExecutionException busy){message("Pairing is busy","Try again in a moment");}
        }
    }
    synchronized void manual(String ip,String port)throws IOException{
        if(closed || !enabled())throw new IOException("Enable Network media controls");
        WebOsEndpoint target=new WebOsEndpoint(WebOsDiscovery.address(ip),WebOsEndpoint.port(port,65535));
        if(WebOsDevices.hasHost(context,target.stored()))throw new IOException("This TV is already paired");
        begin(target.stored());
    }
    private void begin(String selected){
        clear();int epoch=generation;host=selected;retryTarget=selected;
        WebOsWire wire=new WebOsWire();call=wire;
        show(List.of(row("info","Connecting to LG TV…",selected,"Checking the secure connection")));
        expiry=()->fail(epoch,"Pairing expired","Select your TV and try again");
        MAIN.postDelayed(expiry,75000);
        try{IO.execute(()->{
            try(wire){
                network.connect(wire,context,selected);
                synchronized(this){
                    if(closed||epoch!=generation||!enabled())return;
                    show(List.of(row("info","Approve on your LG TV",selected,"Choose Allow with the TV remote")));
                }
                String key=wire.register(null);
                synchronized(this){
                    if(closed||epoch!=generation||!enabled())return;
                    credential=key;pin=wire.pin();
                    show(List.of(row("save","I approved on this TV",selected,"Save pairing on this Pod"),
                            row("retry","That wasn’t my TV","Discard this request","Search again")));
                }
            }catch(WebOsDiscovery.SearchFailure error){fail(epoch,error.stage.title,error.stage.detail);}
            catch(java.net.ConnectException | java.net.SocketTimeoutException failure){fail(epoch,"TV connection failed","Check the TV address and secure port");}
            catch(javax.net.ssl.SSLException failure){fail(epoch,"Secure connection failed","Check the TV’s secure port");}
            catch(Exception failure){fail(epoch,wire.pin()==null?"Couldn’t reach the TV":"TV didn’t pair",
                    wire.pin()==null?"Check the address and local network":"Check the TV for an approval request");}
        });}catch(RejectedExecutionException busy){fail(epoch,"Pairing is busy","Try again in a moment");}
    }
    private synchronized void fail(int epoch,String title,String detail){
        if(closed||epoch!=generation)return;
        boolean canRetryAddress=call!=null && !retryTarget.isEmpty();
        clear();
        if(canRetryAddress){
            show(List.of(row("info",title,detail,""),row("reconnect","Retry this address",retryTarget,""),
                    row("retry","Search again","LG webOS","Keep your TV awake")));
        }else message(title,detail);
    }
    private void clear(){if(expiry!=null){MAIN.removeCallbacks(expiry);expiry=null;}generation++;searchUntil=0;if(call!=null)call.close();call=null;credential="";pin="";host="";}
    synchronized void close(){closed=true;clear();rows=List.of();}
}
