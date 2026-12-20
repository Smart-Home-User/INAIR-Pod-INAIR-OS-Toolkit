package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.session.PlaybackState;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/** Playback buttons for saved Samsung TVs, Rokus, Fire TVs and Apple TVs, and the saved TV remote that belongs to a media source. */
final class RemoteMedia {
    private static final String READY="Remote buttons · App support varies";
    private static final ExecutorService IO=new ThreadPoolExecutor(0,1,10,TimeUnit.SECONDS,new ArrayBlockingQueue<>(2));
    private static String selection="",status=READY;
    private static Session session;
    private RemoteMedia(){}

    static boolean handles(String key){return TvSetup.Brand.of(key)!=null;}
    static List<String> keys(Context c){
        if(c==null)return List.of();
        List<String> ids=new ArrayList<>();
        for(TvSetup.Brand brand:TvSetup.Brand.values())ids.addAll(brand.keys(c));
        return ids;
    }
    static boolean saved(Context c,String key){return TvSetup.Brand.saved(c,key);}
    static String label(Context c,String key){return TvSetup.Brand.of(key).label(c,key);}
    static String kind(String key){return TvSetup.Brand.of(key).title;}

    /** The saved TV remote for the device that plays this source, or "". */
    static String remoteFor(Context c,String source){
        if(TvRemoteDevices.device(source)!=null || saved(c,source) || WebOsDevices.keys(c).contains(source))return source;
        String host="";
        if(source.startsWith("net:")){
            NetworkCastMedia.Entry entry=NetworkCastMedia.entry(source);
            if(entry!=null && entry.endpoint!=null && entry.endpoint.getHost()!=null)host=entry.endpoint.getHost().getHostAddress();
        }else if(source.startsWith("yt:")){
            YouTubeTvWire.Device tv=YouTubeTvMedia.device(source);
            if(tv!=null)host=tv.host;
        }else if(source.startsWith(AdbMediaDevices.PREFIX)){
            AdbMediaDevices.Device device=AdbMediaDevices.device(source);
            if(device!=null)host=device.host;
        }
        if(host==null || host.isEmpty())return "";
        for(TvRemoteDevices.Device tv:TvRemoteDevices.devices())if(host.equals(TvRemoteDevices.host(tv)))return tv.key();
        List<SharedPreferences> stores=new ArrayList<>(List.of(WebOsDevices.records(c)));
        for(TvSetup.Brand brand:TvSetup.Brand.values())stores.add(brand.records(c));
        for(SharedPreferences store:stores)
            for(String id:store.getAll().keySet())
                try{if(host.equals(new JSONObject(store.getString(id,"")).getString("host").split(":")[0]))return id;}
                catch(Exception otherEntry){ /* Not a saved device. */ }
        // ADB is the last choice, because it isn't encrypted.
        if(AdbMediaDevices.needsRepair())return "";
        if(AdbMediaDevices.device(source)!=null)return source;
        String match="";
        for(AdbMediaDevices.Device device:AdbMediaDevices.devices())if(host.equals(device.host)){
            if(!match.isEmpty())return ""; // Two ports on one address.
            match=device.key();
        }
        return match;
    }

    static synchronized void close(){
        if(session!=null)session.close();
        session=null;status=READY;
    }
    static synchronized void select(String key){
        String next=handles(key)?key:"";
        if(!selection.equals(next)){close();selection=next;}
    }
    static synchronized String[] state(Context c,String key){
        boolean available=saved(c,key);
        // Samsung and Vizio have separate Play and Pause keys.
        boolean split=key.startsWith(SamsungTv.PREFIX) || key.startsWith(VizioTv.PREFIX);
        long actions=PlaybackState.ACTION_REWIND|PlaybackState.ACTION_FAST_FORWARD|(split
                ?PlaybackState.ACTION_PLAY|PlaybackState.ACTION_PAUSE:PlaybackState.ACTION_PLAY_PAUSE);
        long face=MediaWidgetLayout.ONCE|(split?MediaWidgetLayout.SPLIT:0L);
        return new String[]{"cast:TV remote",label(c,key),available?status:"Forgotten · Choose another source",
                "0",Long.toString(available?actions|face:face),"0","0"};
    }
    static synchronized boolean control(Context c,String key,int action){
        if(!key.equals(selection) || !saved(c,key) || !AppPreferences.areRemoteCastControlsEnabled(c)
                || !MediaWidgetLayout.enabled(action,MediaWidgetLayout.actions(state(c,key))))return false;
        if(session!=null && session.lost()){session.close();session=null;}
        Context app=c.getApplicationContext();
        if(session==null)session=new Session(app,key);
        Session open=session;
        long queued=android.os.SystemClock.elapsedRealtime();
        try{IO.execute(()->{
            String result;
            boolean expired=!RemoteTap.fresh(queued);
            if(expired)result="Button expired · Tap again";
            else try{
                if(!open.valid())return;
                open.send(app,action);
                result=sent(action);
            }
            catch(Exception failed){result=problem(failed);}
            synchronized(RemoteMedia.class){
                if(session!=open || !open.valid())return;
                status=result;
                if(!expired && open.samsung!=null && !result.equals(sent(action))){open.close();session=null;}
            }
            RemoteCastNotificationService.notifyStatusChanged();
        });}catch(RejectedExecutionException busy){return false;} // Drop excess taps.
        return true;
    }
    static String sent(int action){
        return switch(action){
            case MediaWidgetLayout.PLAY -> "Play sent";case MediaWidgetLayout.PAUSE -> "Pause sent";
            case 4 -> "Rewind sent";case 5 -> "Fast forward sent";default -> "Play/Pause sent";
        };
    }
    private static String problem(Exception failed){
        if(failed instanceof FireTv.PairAgain)return "Pair this Fire TV again in Remotes";
        if(failed instanceof CompanionWire.PairAgain)return "Pair this Apple TV again in Remotes";
        if(failed instanceof VizioTv.PairAgain)return "Pair this Vizio TV again in Remotes";
        if(failed instanceof RokuTv.ControlOff)return RokuSetup.CONTROL_OFF;
        if(failed instanceof YouTubeTvWire.Rejected || failed instanceof UnsupportedOperationException)return "The device declined that button";
        if(failed instanceof WebOsDiscovery.SearchFailure network)return network.stage.title;
        return "No answer · Check the device and Wi-Fi";
    }

    /** One device's connection while Media Controls shows it. */
    private static final class Session implements AutoCloseable {
        private final BooleanSupplier allowed;
        private final String id;
        private final SamsungTv samsung;
        private final KeyRemote remote;
        private volatile boolean connected;
        private volatile boolean closed;
        Session(Context app,String id){
            this.id=id;allowed=()->AppPreferences.areRemoteCastControlsEnabled(app) && saved(app,id);
            samsung=id.startsWith(SamsungTv.PREFIX)?new SamsungTv():null;
            remote=samsung!=null?null:KeyRemote.forDevice(app,id,this::valid,()->{});
        }
        private boolean valid(){return !closed && allowed.getAsBoolean();}
        boolean lost(){return samsung!=null && connected && (samsung.client==null || !samsung.client.isOpen());}
        void send(Context app,int action)throws Exception{
            if(remote instanceof RokuTv.Remote roku)roku.press(action==4?"Rev":action==5?"Fwd":"Play");
            else if(remote instanceof FireTv.Remote fire)fire.media(action);
            else if(remote instanceof AppleTv.Remote apple)apple.media(action);
            else if(remote instanceof VizioTv.Remote vizio)vizio.media(action);
            else{
                if(!connected){samsung.connectSaved(app,id);connected=true;}
                samsung.click(switch(action){
                    case MediaWidgetLayout.PLAY -> SamsungTv.Key.PLAY;case MediaWidgetLayout.PAUSE -> SamsungTv.Key.PAUSE;
                    case 4 -> SamsungTv.Key.REWIND;default -> SamsungTv.Key.FF;
                },this::valid);
            }
        }
        @Override public void close(){
            closed=true;
            if(samsung!=null)samsung.close();else remote.close();
        }
    }
}
