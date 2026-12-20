package app.inairos.toolkit;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/** One visible setup flow, shared by the round widget and the foreground settings dialog. */
final class SamsungTvSetup implements TvSetup {
    record Row(String title,Runnable select){}
    interface View {
        void show(String status,List<Row> rows);
        /** Still looking, with the devices found so far. */
        void searching(long until,List<Row> rows);
        void saved(String id);
        /** Ask for the digits shown on the TV. */
        default void code(String hint,int length,java.util.function.Consumer<String> submit){}
    }
    interface Helper {
        String label();
        boolean current();
        String[] search(long lan,android.os.ParcelFileDescriptor cancellation)throws Exception;
    }
    interface Discovery {
        List<String> search(Context c,java.util.function.BooleanSupplier active)throws Exception;
        /** Also offers each address as it answers. */
        default List<String> search(Context c,java.util.function.BooleanSupplier active,java.util.function.Consumer<String> found)throws Exception{
            return search(c,active);
        }
        long pausedLan(Context c)throws Exception;
        boolean sameLan(Context c,long expected)throws Exception;
    }
    private static final Discovery WIFI=new Discovery(){
        public List<String> search(Context c,java.util.function.BooleanSupplier active)throws Exception{return SamsungTv.discover(c,active);}
        public List<String> search(Context c,java.util.function.BooleanSupplier active,java.util.function.Consumer<String> found)throws Exception{
            return SamsungTv.discover(c,active,found);
        }
        public long pausedLan(Context c)throws Exception{return WebOsDiscovery.pausedLanHandle(c);}
        public boolean sameLan(Context c,long expected)throws Exception{
            long paused=pausedLan(c);
            return (paused!=0?paused:WebOsDiscovery.lan(c).getNetworkHandle())==expected;
        }
    };
    // One bounded worker across setup screens. A stalled Binder call cannot exhaust TV connection workers.
    private static final Executor HELPER_WORK=new java.util.concurrent.ThreadPoolExecutor(0,1,10,
            java.util.concurrent.TimeUnit.SECONDS,new java.util.concurrent.SynchronousQueue<>());
    private final Discovery discovery;
    private final java.util.function.Supplier<Helper> helpers;
    private DrawerLaunchLease lease;
    private Runnable checkLease;
    private final Context app;
    private final Executor work;
    private final View view;
    private final Handler main=new Handler(Looper.getMainLooper());
    private volatile int epoch;
    private boolean closed;
    private SamsungTv pending;
    private String retry;
    private Helper lastHelper;
    @Override public String searchAgainLabel(){return lastHelper!=null && lastHelper.current()?"Retry with "+lastHelper.label():"Search again";}
    @Override public void searchAgain(){
        if(lastHelper!=null && lastHelper.current())searchWithHelper(epoch,lastHelper);
        else search();
    }
    SamsungTvSetup(Context c,Executor work,View view){
        this(c,work,view,WIFI,()->PrivilegeBridge.get(c.getApplicationContext()).samsungDiscoveryHelper());
    }
    SamsungTvSetup(Context c,Executor work,View view,Discovery discovery,java.util.function.Supplier<Helper> helpers){
        app=c.getApplicationContext();this.work=work;this.view=view;this.discovery=discovery;this.helpers=helpers;
    }
    @Override public String blockedTarget(){return retry;}
    private boolean valid(int generation){return epoch==generation && AppPreferences.areRemoteCastControlsEnabled(app);}
    private int reset(){
        ++epoch;retry=null;lastHelper=null;
        closeLease();
        if(pending!=null){pending.close();pending=null;}
        return epoch;
    }
    private void closeLease(){
        if(checkLease!=null){main.removeCallbacks(checkLease);checkLease=null;}
        if(lease!=null){lease.close();lease=null;}
    }
    private void submit(int n,Runnable job){
        submitOn(work,n,job);
    }
    private void submitOn(Executor executor,int n,Runnable job){
        try{executor.execute(job);}catch(RejectedExecutionException busy){
            if(valid(n)){closeLease();view.show("Another connection is busy. Try again.",List.of());}}
    }
    @Override public void search(){
        if(closed)return;int n=reset();
        long until=android.os.SystemClock.elapsedRealtime()+WebOsDiscovery.SETUP_MS;
        List<String> answered=new java.util.ArrayList<>();
        view.searching(until,List.of());
        submit(n,()->{
            try{
                List<String> hosts=discovery.search(app,()->valid(n),host->main.post(()->{
                    if(!valid(n))return;
                    answered.add(host);view.searching(until,rows(n,answered,null,0));
                }));
                main.post(()->{if(valid(n))results(n,hosts,null,0);});
            }catch(Exception failure){failed(n,"",failure);}
        });
    }
    /** Text when a search finds no TV (a TV in standby often doesn't answer). */
    static final String NONE_FOUND="None found · Make sure the TV is fully on";
    private void results(int n,List<String> hosts,Helper helper,long lan){
        // Counts only, never addresses.
        android.util.Log.i("ToolkitTvSetup","samsung_search found="+hosts.size()+" via="+(helper==null?"app":"helper"));
        String status=hosts.isEmpty()?(helper==null?NONE_FOUND:NONE_FOUND+" · Or enter its IP address")
                :helper==null?"Choose your TV":"Found with "+helper.label()+" · Choose a TV";
        List<Row> rows=rows(n,hosts,helper,lan);
        // The Pod's own search can miss a TV that a Shizuku or Root search finds: offer it whenever nothing was found.
        if(hosts.isEmpty() && helper==null){
            Helper available=helpers.get();
            if(available!=null && available.current())rows.add(new Row("Search with "+available.label(),()->searchWithHelper(n,available)));
        }
        view.show(status,rows);
    }
    private List<Row> rows(int n,List<String> hosts,Helper helper,long lan){
        List<Row> rows=new java.util.ArrayList<>();
        for(String host:hosts){
            rows.add(new Row("Samsung TV · "+host,()->{
                if(!valid(n))return;
                if(helper==null){pair(host+":"+SamsungTv.PORT);return;}
                if(!helper.current()){view.show("Helper disconnected · Search again",List.of());return;}
                pair(host+":"+SamsungTv.PORT,lan);
            }));
        }
        return rows;
    }
    private void searchWithHelper(int offered,Helper helper){
        if(closed || !valid(offered))return;
        int n=reset();
        if(!helper.current()){view.show("Helper disconnected · Search again",List.of());return;}
        try{lease=new DrawerLaunchLease();}catch(java.io.IOException failure){view.show("Couldn’t start helper search",List.of());return;}
        lastHelper=helper;
        DrawerLaunchLease owner=lease;
        long deadline=android.os.SystemClock.elapsedRealtime()+7000;
        checkLease=new Runnable(){
            public void run(){
                if(epoch!=n || lease!=owner)return;
                if(!valid(n) || !helper.current() || android.os.SystemClock.elapsedRealtime()>=deadline){
                    reset();
                    if(helper.current())lastHelper=helper;
                    view.show("Helper search stopped · Search again",List.of());
                }else main.postDelayed(this,300);
            }
        };
        main.postDelayed(checkLease,300);
        view.show("Searching with "+helper.label()+"…",List.of());
        submitOn(HELPER_WORK,n,()->{
            String phase="app_lan";
            try{
                long lan=discovery.pausedLan(app);
                if(!valid(n) || !helper.current())throw new java.io.IOException();
                if(lan==0){
                    main.post(()->{if(valid(n))search();});
                    return;
                }
                phase="helper_access";
                String[] found=helper.search(lan,owner.reader());
                if(found==null || found.length>12)throw new java.io.IOException();
                if(found.length==1 && found[0]!=null && found[0].startsWith("stage:")){
                    phase="helper_lan";
                    throw new WebOsDiscovery.SearchFailure(WebOsDiscovery.Stage.valueOf(found[0].substring(6)),null);
                }
                phase="helper_reply";
                java.util.Set<String> hosts=new java.util.LinkedHashSet<>();
                for(String host:found)hosts.add(WebOsDiscovery.address(host).getHostAddress());
                if(!valid(n) || !helper.current())throw new java.io.IOException();
                phase="app_lan";
                if(!discovery.sameLan(app,lan))throw new WebOsDiscovery.SearchFailure(WebOsDiscovery.Stage.CHANGED,null);
                main.post(()->{
                    if(epoch!=n)return;
                    closeLease();
                    if(!valid(n) || !helper.current()){view.show("Helper search stopped · Search again",List.of());return;}
                    results(n,List.copyOf(hosts),helper,lan);
                });
            }catch(Exception failure){
                WebOsDiscovery.Stage reason=failure instanceof WebOsDiscovery.SearchFailure known?known.stage:null;
                String step=phase;
                main.post(()->{
                    if(epoch!=n)return;
                    closeLease();
                    if(!valid(n))return;
                    retry="";
                    android.util.Log.i("ToolkitTvSetup","samsung_search_failed "+step+" "+(reason==null?"unavailable":reason.name()));
                    String message=switch(step){
                        case "helper_lan" -> reason==null?"Unrecognized helper response":helper.label()+" · "+reason.title;
                        case "helper_access" -> helper.label()+" couldn’t start the search";
                        case "helper_reply" -> "Couldn’t verify the TV search results";
                        default -> reason!=null?reason.title:"Toolkit couldn’t identify its network";
                    };
                    view.show(message,List.of());
                });
            }
        });
    }
    @Override public void pair(String address){pair(address,0);}
    private void pair(String address,long requiredLan){
        if(closed)return;int n=reset();
        SamsungTv wire=new SamsungTv();pending=wire;
        view.show("Choose Allow on your TV",List.of());
        submit(n,()->{
            try(wire){
                if(!valid(n))return;
                String token=wire.request(app,address,requiredLan),pin=wire.pin();
                main.post(()->{
                    if(!valid(n))return;
                    pending=null;
                    view.show("Allowed Toolkit on "+address+"?",List.of(new Row("Save this TV",()->{
                        if(!valid(n))return;
                        int save=reset();view.show("Saving TV…",List.of());
                        submit(save,()->{
                            try{
                                String id=SamsungTv.save(app,address,pin,token,()->valid(save));
                                main.post(()->{if(valid(save))view.saved(id);});
                            }catch(Exception failure){failed(save,address,failure);}
                        });
                    })));
                });
            }catch(Exception failure){
                if(requiredLan!=0 && failure instanceof WebOsDiscovery.SearchFailure network && network.stage==WebOsDiscovery.Stage.BLOCKED){
                    main.post(()->{if(valid(n)){
                        retry=""; // Rescan when the app can access the LAN. Do not forward a stale receiver address.
                        view.show("TV found · Resume setup to pair",List.of());
                    }});
                }else failed(n,address,failure);
            }
        });
    }
    private void failed(int n,String address,Exception failure){
        main.post(()->{
            if(!valid(n))return;
            String message;
            if(failure instanceof WebOsDiscovery.SearchFailure network){
                message=network.stage.title;
                if(network.stage==WebOsDiscovery.Stage.BLOCKED)retry=address;
            }else if("TV already saved".equals(failure.getMessage()))message="Already paired · Choose it in Paired devices";
            else message=SamsungTv.problem(failure,"Couldn’t connect · Check the TV and secure port");
            android.util.Log.i("ToolkitTvSetup","samsung_setup_failed "+SamsungTv.category(failure));
            if(address.isEmpty() && failure instanceof WebOsDiscovery.SearchFailure sf && sf.stage==WebOsDiscovery.Stage.BLOCKED){
                Helper helper=helpers.get();
                if(helper!=null && helper.current()){
                    view.show(message,List.of(new Row("Search with "+helper.label(),()->searchWithHelper(n,helper))));
                    return;
                }
            }
            view.show(message,List.of());
        });
    }
    @Override public void close(){closed=true;reset();}
}
