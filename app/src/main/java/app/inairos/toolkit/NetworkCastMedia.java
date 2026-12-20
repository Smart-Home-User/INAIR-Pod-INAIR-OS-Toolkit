package app.inairos.toolkit;

import android.content.Context;
import android.net.nsd.*;
import android.media.session.PlaybackState;
import android.os.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;

/** Visible-media-page-only LAN discovery; no app launch, load, or receiver stop. */
final class NetworkCastMedia {
    static final String CAST_SERVICE="_googlecast._tcp.";
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static final ExecutorService QUERIES=worker(2,2), COMMANDS=worker(1,1);
    private static ExecutorService worker(int threads,int queued){
        return new ThreadPoolExecutor(threads,threads,0L,TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(queued),new ThreadPoolExecutor.AbortPolicy());
    }
    private static final Map<String,NsdServiceInfo> devices=new LinkedHashMap<>();
    private static final Map<String,Entry> sessions=new LinkedHashMap<>();
    private static long nextObservation,nextBinding;
    private static NsdServiceInfo manual;
    private static String absentSelection="";
    // Main-thread coordinator; workers never mutate these collections.
    private static final Map<String,NsdServiceInfo> observed=new LinkedHashMap<>();
    private static final Map<String,Long> nextQueries=new HashMap<>();
    private static final Map<String,Integer> failures=new HashMap<>();
    private static final Set<String> refreshQueries=new HashSet<>();
    private static final Map<String,Query> queries=new LinkedHashMap<>();
    private static final ArrayDeque<NsdServiceInfo> pending=new ArrayDeque<>();
    private static volatile int generation;
    private static volatile boolean active;
    private static NsdManager nsd;
    private static NsdManager.DiscoveryListener discovery;
    private static NsdServiceInfo resolving;
    private static long discoveryRetryAt;
    private static int discoveryFailures;
    private static final java.util.concurrent.atomic.AtomicBoolean commandPending=new java.util.concurrent.atomic.AtomicBoolean();
    private static CastRequest command;
    private static NsdServiceInfo commandDevice;
    private static String commandKey="";
    private static final Runnable pumpAction=NetworkCastMedia::pump;
    private static final Runnable tick=new Runnable(){public void run(){
        if(!active)return;
        if(discovery==null&&SystemClock.elapsedRealtime()>=discoveryRetryAt)startDiscovery(generation);
        pump();MAIN.postDelayed(this,3000);
    }};
    private static final class Query {
        final NsdServiceInfo device;final int epoch;final CastRequest request=new CastRequest();
        Query(NsdServiceInfo device,int epoch){this.device=device;this.epoch=epoch;}
    }
    private static volatile String message="Open the media widget to find Cast receivers";
    static final class Entry {
        final String key,device,app,target,service;
        final NsdServiceInfo endpoint;
        final long id;
        final JSONObject status;
        final long observedAt,observation,binding;
        Entry(String key,String device,String app,String target,long id,JSONObject status){
            this(key,device,app,target,id,status,"");
        }
        Entry(String key,String device,String app,String target,long id,JSONObject status,String service){
            this(key,device,app,target,id,status,service,null);
        }
        Entry(String key,String device,String app,String target,long id,JSONObject status,String service,NsdServiceInfo endpoint){
            this(key,device,app,target,id,status,service,endpoint,-1,0,0);
        }
        private Entry(String key,String device,String app,String target,long id,JSONObject status,String service,NsdServiceInfo endpoint,long at,long observation,long binding){
            this.key=key;this.device=device;this.app=app;this.target=target;this.id=id;this.status=status;this.service=service;this.endpoint=endpoint;
            this.observedAt=at;this.observation=observation;this.binding=binding;
        }
        Entry observed(long at,long sequence,long owner){
            return new Entry(key,device,app,target,id,status,service,endpoint,at,sequence,owner);
        }
        String title(){JSONObject m=status.optJSONObject("media");JSONObject meta=m==null?null:m.optJSONObject("metadata");
            return meta==null?app:meta.optString("title",app);}
        String[] state(){JSONObject media=status.optJSONObject("media");String p=status.optString("playerState");
            return new String[]{"cast:"+device,title(),app+" · "+device,
                String.valueOf("PLAYING".equals(p)?PlaybackState.STATE_PLAYING:"PAUSED".equals(p)?PlaybackState.STATE_PAUSED:PlaybackState.STATE_BUFFERING),
                String.valueOf(actions(status)),String.valueOf(secondsMs(status.optDouble("currentTime",-1))),
                String.valueOf(media==null||"LIVE".equals(media.optString("streamType"))?0:secondsMs(media.optDouble("duration",0))),
                key+(endpoint==null||endpoint.getHost()==null?"":"|"+endpoint.getHost().getHostAddress()+":"+endpoint.getPort())
                        +"|"+(media==null?"":media.optString("contentId"))};}
    }
    private static long secondsMs(double seconds){return !Double.isFinite(seconds)||seconds<0||seconds>Long.MAX_VALUE/1000d?-1:(long)(seconds*1000);}
    /** The Cast app's queue commands, from its supportedMediaCommands. */
    private static final long QUEUE_NEXT=64, QUEUE_PREV=128;
    static long actions(JSONObject status){
        long bits=status.optLong("supportedMediaCommands",0),actions=0;
        if((bits&1)!=0)actions|=PlaybackState.ACTION_PLAY_PAUSE|PlaybackState.ACTION_PLAY|PlaybackState.ACTION_PAUSE;
        if((bits&2)!=0)actions|=PlaybackState.ACTION_SEEK_TO;
        if((bits&QUEUE_PREV)!=0)actions|=PlaybackState.ACTION_SKIP_TO_PREVIOUS;
        if((bits&QUEUE_NEXT)!=0)actions|=PlaybackState.ACTION_SKIP_TO_NEXT;
        if((bits&(QUEUE_PREV|QUEUE_NEXT))==0)actions|=MediaWidgetLayout.NO_TRACKS;
        // STOP is a core media command, not a supportedMediaCommands flag.
        String state=status.optString("playerState");
        if(status.optLong("mediaSessionId",-1)>=0&&("PLAYING".equals(state)
                ||"PAUSED".equals(state)||"BUFFERING".equals(state)))actions|=PlaybackState.ACTION_STOP;
        return actions;
    }
    static synchronized List<String> keys(){return new ArrayList<>(sessions.keySet());}
    static synchronized Entry entry(String key){return sessions.get(key);}
    static synchronized List<MediaAutoPolicy.Observation> autoObservations(){
        List<MediaAutoPolicy.Observation> result=new ArrayList<>();
        if(!active)return result;
        for(Entry e:sessions.values()){
            JSONObject media=e.status.optJSONObject("media");
            String identity=e.key+"|"+e.binding+"|"+(media==null?"":media.optString("contentId"));
            result.add(new MediaAutoPolicy.Observation(e.key,identity,e.observation,e.observedAt,
                    e.endpoint!=null&&"PLAYING".equals(e.status.optString("playerState"))));
        }
        return result;
    }
    static synchronized boolean confirmedAbsent(String key){return active&&key!=null&&key.equals(absentSelection)&&!sessions.containsKey(key);}
    static synchronized boolean hasPlaybackAt(String host){
        for(Entry entry:sessions.values())if(entry.endpoint!=null&&entry.endpoint.getHost()!=null
                &&entry.endpoint.getHost().getHostAddress().equals(host))return true;
        return false;
    }
    static String status(){return message;}
    static void visible(Context context,boolean visible){
        final Context app=context.getApplicationContext();
        if(Looper.myLooper()!=Looper.getMainLooper()){MAIN.post(()->visible(app,visible));return;}
        RemoteCastNotificationService.visible(app,visible);
        TvRemoteDevices.visible(app,visible);AdbMediaDevices.visible(app,visible);
        YouTubeTvMedia.visible(app,visible);
        boolean wanted=visible&&AppPreferences.areRemoteCastControlsEnabled(app);
        if(wanted==active)return;
        active=wanted;++generation;
        MAIN.removeCallbacks(tick);MAIN.removeCallbacks(pumpAction);
        for(Query q:queries.values())q.request.close();queries.clear();
        if(command!=null)command.close();
        if(discovery!=null)try{nsd.stopServiceDiscovery(discovery);}catch(RuntimeException ignored){}
        manual=null;discovery=null;pending.clear();observed.clear();resolving=null;nextQueries.clear();refreshQueries.clear();failures.clear();
        synchronized(NetworkCastMedia.class){devices.clear();sessions.clear();absentSelection="";}
        if(!wanted){message="Open the media widget to find Cast receivers";changed();return;}
        discoveryRetryAt=0;discoveryFailures=0;message="Looking for Cast playback on this network";
        nsd=(NsdManager)app.getSystemService(Context.NSD_SERVICE);
        manualChanged(app);startDiscovery(generation);MAIN.post(tick);changed();
    }
    static void manualChanged(Context context){
        if(!active)return;
        if(manual!=null){
            String name=manual.getServiceName();
            Query old=queries.remove(name);
            if(old!=null)old.request.close();
            if(commandDevice==manual && command!=null)command.close();
            synchronized(NetworkCastMedia.class){
                devices.remove(name);
                sessions.entrySet().removeIf(e->name.equals(e.getValue().service));
            }
            failures.remove(name);nextQueries.remove(name);refreshQueries.remove(name);manual=null;
        }
        ManualMediaAddress address=ManualMediaAddress.read(context,ManualMediaAddress.Kind.CAST);
        if(address!=null){
            manual=address.castService();
            synchronized(NetworkCastMedia.class){devices.put(manual.getServiceName(),manual);}
        }
        requestPump();changed();
    }
    private static void changed(){RemoteCastNotificationService.notifyStatusChanged();}
    private static void startDiscovery(int epoch){
        if(!active||epoch!=generation||discovery!=null)return;
        NsdManager.DiscoveryListener listener=new NsdManager.DiscoveryListener(){
            public void onDiscoveryStarted(String type){MAIN.post(()->{if(discovery==this&&epoch==generation)discoveryFailures=0;});}
            public void onDiscoveryStopped(String type){}
            public void onStartDiscoveryFailed(String type,int error){MAIN.post(()->discoveryFailed(epoch,this));}
            public void onStopDiscoveryFailed(String type,int error){}
            public void onServiceFound(NsdServiceInfo info){MAIN.post(()->{
                if(epoch!=generation||discovery!=this)return;
                String name=info.getServiceName();if(name==null||name.isEmpty()||name.length()>256||name.startsWith("Manual Cast "))return;
                if(!observed.containsKey(name)&&observed.size()>=12)return;
                observed.put(name,info);queueResolve(info,epoch);
            });}
            public void onServiceLost(NsdServiceInfo info){MAIN.post(()->{
                if(epoch!=generation||discovery!=this)return;
                String name=info.getServiceName();if(name==null||name.startsWith("Manual Cast "))return;observed.remove(name);refreshQueries.remove(name);failures.remove(name);
                pending.removeIf(p->name.equals(p.getServiceName()));
                Query old=queries.remove(name);if(old!=null)old.request.close();nextQueries.remove(name);
                if(commandDevice!=null&&name.equals(commandDevice.getServiceName())&&command!=null)command.close();
                String selected=RemoteCastNotificationService.selectedSourceKey();
                synchronized(NetworkCastMedia.class){devices.remove(name);sessions.entrySet().removeIf(e->name.equals(e.getValue().service));
                    if(selected.startsWith("net:"+name+"|"))absentSelection=selected;}
                changed();requestPump();
            });}
        };
        discovery=listener;
        try{nsd.discoverServices(CAST_SERVICE,NsdManager.PROTOCOL_DNS_SD,listener);}
        catch(RuntimeException unavailable){discoveryFailed(epoch,listener);}
    }
    private static void discoveryFailed(int epoch,NsdManager.DiscoveryListener listener){
        if(epoch!=generation||discovery!=listener)return;
        try{nsd.stopServiceDiscovery(listener);}catch(RuntimeException ignored){}
        discovery=null;discoveryRetryAt=SystemClock.elapsedRealtime()+Math.min(30000,1000L<<Math.min(5,discoveryFailures++));
        message="Network discovery unavailable; retrying while this page is open";changed();
    }
    private static void queueResolve(NsdServiceInfo info,int epoch){
        if(resolving==info||pending.stream().anyMatch(p->p.getServiceName().equals(info.getServiceName())))return;
        if(pending.size()<12)pending.add(info);resolve(epoch);
    }
    private static void resolve(int epoch){
        if(resolving!=null||pending.isEmpty()||epoch!=generation||!active)return;
        NsdServiceInfo info=pending.remove();resolving=info;
        try{nsd.resolveService(info,new NsdManager.ResolveListener(){
            public void onResolveFailed(NsdServiceInfo ignored,int error){done(null);}
            public void onServiceResolved(NsdServiceInfo value){done(value);}
            private void done(NsdServiceInfo value){MAIN.post(()->{
                if(epoch!=generation||resolving!=info)return;resolving=null;
                String name=info.getServiceName();
                if(observed.get(name)==info&&value!=null&&value.getHost()!=null
                        &&name.equals(value.getServiceName())&&value.getPort()>0&&value.getPort()<=65535){
                    NsdServiceInfo previous;synchronized(NetworkCastMedia.class){previous=devices.get(name);}
                    if(previous==null||!previous.getHost().equals(value.getHost())||previous.getPort()!=value.getPort()){
                        Query old=queries.remove(name);if(old!=null)old.request.close();
                        if(commandDevice==previous&&command!=null)command.close();
                        synchronized(NetworkCastMedia.class){
                            devices.put(name,value);
                            sessions.entrySet().removeIf(e->name.equals(e.getValue().service));
                        }
                        failures.remove(name);nextQueries.remove(name);refreshQueries.add(name);changed();requestPump();
                    }
                }else if(observed.containsKey(name)&&observed.get(name)!=info)queueResolve(observed.get(name),epoch);
                resolve(epoch);
            });}
        });}catch(RuntimeException failure){resolving=null;resolve(epoch);}
    }
    private static void requestPump(){MAIN.removeCallbacks(pumpAction);MAIN.post(pumpAction);}
    /** Manual refresh/picker opening: coalesce work, preserve selection and active playback. */
    static void refresh(){
        if(Looper.myLooper()!=Looper.getMainLooper()){MAIN.post(NetworkCastMedia::refresh);return;}
        YouTubeTvMedia.refresh();
        if(!active)return;
        synchronized(NetworkCastMedia.class){for(String name:devices.keySet())if(!queries.containsKey(name)){
            nextQueries.remove(name);refreshQueries.add(name);
        }}
        for(NsdServiceInfo info:observed.values()){
            synchronized(NetworkCastMedia.class){if(devices.containsKey(info.getServiceName()))continue;}
            refreshQueries.add(info.getServiceName());
            queueResolve(info,generation);
        }
        if(discovery==null){discoveryRetryAt=0;startDiscovery(generation);}
        requestPump();changed();
    }
    static void selectionChanged(){
        if(Looper.myLooper()!=Looper.getMainLooper()){MAIN.post(NetworkCastMedia::selectionChanged);return;}
        String selected=RemoteCastNotificationService.selectedSourceKey();
        YouTubeTvMedia.select(selected);
        if(command!=null&&!selected.equals(commandKey))command.close();
        Entry chosen=entry(selected);if(chosen!=null)nextQueries.remove(chosen.service);
        requestPump();
    }
    private static boolean current(int epoch,NsdServiceInfo device){
        if(epoch!=generation||!active)return false;
        synchronized(NetworkCastMedia.class){return devices.get(device.getServiceName())==device;}
    }
    private static void pump(){
        if(!active)return;
        String selected=RemoteCastNotificationService.selectedSourceKey();Entry selectedEntry=entry(selected);
        String selectedService=selectedEntry==null?"":selectedEntry.service;
        List<NsdServiceInfo> copy;synchronized(NetworkCastMedia.class){copy=new ArrayList<>(devices.values());}
        copy.sort((a,b)->Boolean.compare(b.getServiceName().equals(selectedService),a.getServiceName().equals(selectedService)));
        for(NsdServiceInfo device:copy){
            if(queries.size()>=2)break;
            String name=device.getServiceName();
            if(device==manual && copy.stream().anyMatch(other->other!=device && other.getPort()==device.getPort()
                    && device.getHost().equals(other.getHost()))){
                synchronized(NetworkCastMedia.class){sessions.entrySet().removeIf(e->name.equals(e.getValue().service));}
                continue;
            }
            long interval=pollInterval(selected,name,RemoteCastNotificationService.pickerOpen);
            if((interval==Long.MAX_VALUE&&!refreshQueries.contains(name))||queries.containsKey(name)
                    ||SystemClock.elapsedRealtime()<nextQueries.getOrDefault(name,0L))continue;
            Query query=new Query(device,generation);queries.put(name,query);
            try{QUERIES.execute(()->query(query));refreshQueries.remove(name);}
            catch(RejectedExecutionException full){queries.remove(name,query);query.request.close();nextQueries.put(name,SystemClock.elapsedRealtime()+1000);}
        }
    }
    private static void query(Query query){
        List<Entry> found=new ArrayList<>();NsdServiceInfo device=query.device;boolean complete=false,unverified=false;
        try{
            if(!current(query.epoch,device)||query.request.closed())return;
            try(CastWire wire=new CastWire(device.getHost(),device.getPort(),query.request)){
                if(!current(query.epoch,device))return;
                wire.connect("receiver-0");JSONObject root=wire.query("receiver-0","receiver").optJSONObject("status");
                JSONArray apps=root==null?null:root.optJSONArray("applications");
                for(int i=0;apps!=null&&i<Math.min(4,apps.length());i++){
                    if(!current(query.epoch,device)||query.request.closed())return;
                    JSONObject app=apps.getJSONObject(i);JSONArray namespaces=app.optJSONArray("namespaces");boolean media=false;
                    for(int n=0;namespaces!=null&&n<namespaces.length();n++)if((CastWire.PREFIX+"media").equals(namespaces.getJSONObject(n).optString("name")))media=true;
                    String target=app.optString("transportId");if(!media||target.isEmpty())continue;
                    wire.connect(target);JSONArray states=wire.query(target,"media").optJSONArray("status");
                    for(int n=0;states!=null&&n<Math.min(4,states.length());n++){
                        JSONObject state=states.getJSONObject(n);long id=state.optLong("mediaSessionId",-1);
                        if(id<0||"IDLE".equals(state.optString("playerState")))continue;
                        byte[] name=device.getAttributes().get("fn");String friendly=name==null?device.getServiceName():new String(name,java.nio.charset.StandardCharsets.UTF_8);
                        found.add(new Entry(wire.sourceKey(device.getServiceName(),target,id),friendly,app.optString("displayName","Cast media"),target,id,state,device.getServiceName(),device));
                    }
                }
                complete=!query.request.closed();
            }
        }catch(CastReceiverAuth.Unverified rejected){unverified=true;}
        catch(Exception unavailable){/* A receiver cannot stall its peers or the command worker. */}
        finally{query.request.close();boolean finished=complete,rejected=unverified;MAIN.post(()->queryFinished(query,found,finished,rejected));}
    }
    private static void queryFinished(Query query,List<Entry> found,boolean complete,boolean unverified){
        String name=query.device.getServiceName();
        if(!queries.remove(name,query))return;
        if(!current(query.epoch,query.device))return;
        int failed=complete?0:Math.min(5,failures.getOrDefault(name,0)+1);
        if(complete)failures.remove(name);else failures.put(name,failed);
        long interval=complete?Math.min(30000,pollInterval(RemoteCastNotificationService.selectedSourceKey(),name,RemoteCastNotificationService.pickerOpen))
                :Math.min(30000,3000L<<(failed-1));
        nextQueries.put(name,SystemClock.elapsedRealtime()+interval);
        String selected=RemoteCastNotificationService.selectedSourceKey();
        synchronized(NetworkCastMedia.class){
            // A partial response is not an authoritative source list. Retain at most two failed passes.
            if(complete){
                long at=SystemClock.elapsedRealtime(),sequence=++nextObservation;
                List<Entry> fresh=new ArrayList<>();
                for(Entry e:found){
                    Entry prior=sessions.get(e.key);
                    JSONObject media=e.status.optJSONObject("media");
                    JSONObject priorMedia=prior==null?null:prior.status.optJSONObject("media");
                    String content=media==null?"":media.optString("contentId");
                    String priorContent=priorMedia==null?"":priorMedia.optString("contentId");
                    boolean continuous=prior!=null&&prior.observation>0&&prior.endpoint==e.endpoint
                            &&content.equals(priorContent)
                            &&e.status.optString("playerState").equals(prior.status.optString("playerState"));
                    fresh.add(e.observed(at,sequence,continuous?prior.binding:++nextBinding));
                }
                // Track each transition at query completion, even if no UI refresh saw the gap.
                sessions.entrySet().removeIf(e->name.equals(e.getValue().service));
                for(Entry e:fresh)sessions.put(e.key,e);
            }else{
                // Retained display rows are not fresh playback evidence. Break confirmation even
                // if no policy evaluation happens between this failure and the next success.
                if(unverified||failed>=3)sessions.entrySet().removeIf(e->name.equals(e.getValue().service));
                sessions.replaceAll((key,e)->name.equals(e.service)?e.observed(-1,0,0):e);
            }
            if(selected.startsWith("net:"+name+"|"))
                // Pruning after repeated transport failures is not proof that playback ended.
                absentSelection=complete&&!sessions.containsKey(selected)?selected:"";
            message=unverified?"Cast receiver could not be verified":!complete?"Cast receiver unavailable; retrying":sessions.isEmpty()?"No accessible Cast playback found":"Found "+sessions.size()+" Cast media source(s)";
        }
        changed();requestPump();
    }
    static long pollInterval(String selected,String service,boolean choosing){
        if(choosing||selected.isEmpty()||RemoteCastNotificationService.autoSearching())return 3000;
        if(selected.startsWith("net:"+service+"|"))return 3000;
        if(selected.startsWith("tv:")||selected.startsWith("adb:")||selected.startsWith("yt:"))return Long.MAX_VALUE;
        return 30000;
    }
    static boolean control(String key,int action){return control(key,action,-1,"");}
    static boolean seek(String key,String identity,int fraction){return control(key,0,fraction,identity);}
    private static boolean control(String key,int action,int fraction,String identity){
        Entry expected=entry(key);boolean seeking=action==0;
        if(!active||expected==null)return false;
        if(seeking){if(fraction<0||fraction>1000||identity==null||identity.isEmpty()||!identity.equals(MediaSeek.identity(expected.state())))return false;}
        else if(action<1||action>6)return false;
        if(!commandPending.compareAndSet(false,true))return false;
        int epoch=generation;long selection=RemoteCastNotificationService.selectionRevision();
        MAIN.post(()->{
            NsdServiceInfo device=expected.endpoint;
            if(device==null||!current(epoch,device)||selection!=RemoteCastNotificationService.selectionRevision()
                    ||!key.equals(RemoteCastNotificationService.selectedSourceKey())){commandPending.set(false);return;}
            CastRequest request=new CastRequest();command=request;commandDevice=device;commandKey=key;
            try{COMMANDS.execute(()->{
                try{
                    if(!current(epoch,device)||request.closed()||selection!=RemoteCastNotificationService.selectionRevision()
                            ||!key.equals(RemoteCastNotificationService.selectedSourceKey()))return;
                    try(CastWire wire=new CastWire(device.getHost(),device.getPort(),request)){
                        if(!current(epoch,device)||selection!=RemoteCastNotificationService.selectionRevision()
                                ||!key.equals(RemoteCastNotificationService.selectedSourceKey()))return;
                        if (!key.equals(wire.sourceKey(expected.service,expected.target,expected.id))) return;
                        wire.connect(expected.target);JSONArray statuses=wire.query(expected.target,"media").optJSONArray("status");
                        for(int i=0;statuses!=null&&i<Math.min(4,statuses.length());i++){
                            JSONObject state=statuses.getJSONObject(i);if(state.optLong("mediaSessionId",-1)!=expected.id)continue;
                            Entry fresh=new Entry(expected.key,expected.device,expected.app,expected.target,expected.id,state,expected.service,expected.endpoint);
                            if(!MediaCommandIdentity.source(expected.state()).equals(MediaCommandIdentity.source(fresh.state())))return;
                            JSONObject payload=seeking?seekMessage(fresh,identity,fraction):controlMessage(state,action);
                            if(payload==null||request.closed()||!current(epoch,device)||selection!=RemoteCastNotificationService.selectionRevision()
                                    ||!key.equals(RemoteCastNotificationService.selectedSourceKey()))return;
                            wire.command(expected.target,payload);break;
                        }
                    }
                }catch(Exception unavailable){if(epoch==generation&&active&&selection==RemoteCastNotificationService.selectionRevision()
                        &&key.equals(RemoteCastNotificationService.selectedSourceKey()))message="Cast command unavailable; check the receiver";}
                finally{request.close();commandPending.set(false);MAIN.post(()->{
                    if(command==request){command=null;commandDevice=null;commandKey="";}
                    if(current(epoch,device)){nextQueries.remove(device.getServiceName());requestPump();changed();}
                });}
            });}catch(RejectedExecutionException full){request.close();command=null;commandDevice=null;commandKey="";commandPending.set(false);}
        });return true;
    }
    static JSONObject seekMessage(Entry fresh,String identity,int fraction)throws JSONException{
        if(fraction<0||fraction>1000||identity==null||identity.isEmpty()||!identity.equals(MediaSeek.identity(fresh.state())))return null;
        return new JSONObject().put("type","SEEK").put("mediaSessionId",fresh.id)
                .put("currentTime",MediaSeek.target(Long.parseLong(fresh.state()[6]),fraction)/1000d);
    }
    static JSONObject controlMessage(JSONObject status,int action)throws JSONException{
        long available=actions(status);
        JSONObject result=new JSONObject().put("mediaSessionId",status.getLong("mediaSessionId"));
        if(action==6&&(available&PlaybackState.ACTION_STOP)!=0)return result.put("type","STOP");
        if(action==1&&(available&PlaybackState.ACTION_PLAY_PAUSE)!=0){
            String state=status.optString("playerState");if(!"PLAYING".equals(state)&&!"PAUSED".equals(state))return null;
            return result.put("type","PLAYING".equals(state)?"PAUSE":"PLAY");
        }
        if(action==2&&(available&PlaybackState.ACTION_SKIP_TO_PREVIOUS)!=0)return result.put("type","QUEUE_UPDATE").put("jump",-1);
        if(action==3&&(available&PlaybackState.ACTION_SKIP_TO_NEXT)!=0)return result.put("type","QUEUE_UPDATE").put("jump",1);
        if((action==4||action==5)&&(available&PlaybackState.ACTION_SEEK_TO)!=0){
            double time=Math.max(0,status.optDouble("currentTime",0)+(action==4?-10:10));
            JSONObject media=status.optJSONObject("media");double duration=media==null?0:media.optDouble("duration",0);
            if(duration>0)time=Math.min(time,duration);
            return result.put("type","SEEK").put("currentTime",time);
        }return null;
    }
}
