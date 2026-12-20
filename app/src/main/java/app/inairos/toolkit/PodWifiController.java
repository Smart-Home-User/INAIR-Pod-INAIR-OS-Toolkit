package app.inairos.toolkit;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/** Foreground-only browser. No credential store and no background scan loop. */
final class PodWifiController {
    private final Context context;
    interface Access {
        void enable(java.util.function.Consumer<String> callback);
        void networks(boolean scan,java.util.function.Consumer<String> callback);
        void connect(String token,String password,java.util.function.Consumer<String> callback);
        void forget(String token,java.util.function.Consumer<String> callback);
        /** The switch: turn Wi-Fi off. */
        default void disable(java.util.function.Consumer<String> callback){callback.accept("Wi-Fi helper unavailable");}
        /** As enable / disable; {@code still} is asked right before the helper call (a page that moved on changes nothing). */
        default void enable(java.util.function.Consumer<String> callback,java.util.function.BooleanSupplier still){enable(callback);}
        default void disable(java.util.function.Consumer<String> callback,java.util.function.BooleanSupplier still){disable(callback);}
        /** Android's live Wi-Fi link (PodWifiStatus.CONNECTED, DISCONNECTED, OFF or UNKNOWN). */
        default int link(){return PodWifiStatus.UNKNOWN;}
        /** The connected network's details (app-side link info, no scan). */
        default PodWifiDetails.Info details(){return PodWifiDetails.Info.NONE;}
    }
    private final Access bridge;
    private final Runnable changed;
    private final Handler main=new Handler(Looper.getMainLooper());
    private PodWifiBrowser.State state=new PodWifiBrowser.State();
    /** Volatile: a queued Wi-Fi switch request checks it on the bridge's worker right before the helper call. */
    private volatile int generation;
    /** The read after a switch. Skipped while the page waits for other work (a Rescan, Connect or Forget reads the list itself). */
    private final Runnable togglePoll=()->{if(state.open&&!state.busy)load(false,true);};
    /** The generation whose list read hasn't answered yet (-1: none): the details page sends one quiet read at a time. */
    private int listRead=-1;
    private int detailsTicks;
    /** The details page reads the list anyway every this many ticks (10 s), in case Android moved between reads. */
    private static final int DETAILS_LIST_EVERY=5;
    private long connectionUntil;
    private final Runnable poll=()->load(false,true);
    private static final long SCAN_MS=7000L;
    private final Runnable scanTimeout=this::finishTimedOutScan;
    private final Runnable scanTick=this::tickScan;
    /** The connected network's page reads its details again every PodWifiDetails.REFRESH_MS, only while it's open. */
    private final Runnable detailsTick=this::tickDetails;
    private final Runnable disarm=this::disarmSwitch;
    private void disarmSwitch(){if(state.offArmed){state.offArmed=false;changed.run();}}
    private void tickDetails(){
        main.removeCallbacks(detailsTick);
        if(!showsConnectedDetails())return;
        PodWifiDetails.Info info=bridge.details();
        boolean newLink=!info.linked()||info.network()!=state.details.network();
        // The link went away or is a new one (Android may have moved to another network): the list is read again
        // quietly before any of its readings show; it says which network is connected, so this page never shows
        // another network's readings under its name. Every 10 s it's read anyway, in case Android moved between the
        // last list read and the page's first reading. One quiet read at a time, and never while busy (a new read
        // would drop the answer to Forget or Connect that the page waits for).
        if(newLink||++detailsTicks%DETAILS_LIST_EVERY==0){if(!state.busy&&listRead!=generation)load(false,true);}
        if(!newLink&&!info.equals(state.details)){state.details=info;changed.run();}
        if(showsConnectedDetails())main.postDelayed(detailsTick,PodWifiDetails.REFRESH_MS);
    }
    private boolean showsConnectedDetails(){
        return state.open && state.screen==PodWifiPanel.DETAIL && state.selected!=null && state.selected.connected;
    }
    /** Starts (or stops) the details refresh to match the page now shown. */
    private void followDetails(){
        main.removeCallbacks(detailsTick);
        if(!showsConnectedDetails()){state.details=PodWifiDetails.Info.NONE;return;}
        state.details=bridge.details();
        main.postDelayed(detailsTick,PodWifiDetails.REFRESH_MS);
    }
    /** Stop while scanning: stop waiting, keep the list, and read what the scan has found once it's done. */
    private void stopScan(){
        generation++;
        main.removeCallbacks(scanTimeout);main.removeCallbacks(scanTick);
        state.scanning=false;state.busy=false;state.message="Scan stopped";state.newLayout();changed.run();
        load(false,true);
    }
    /** The switch. Off while connected asks once more (SWITCH_CONFIRM_MS); turning on works like Turn on Wi-Fi. */
    private void toggle(){
        if(!state.enabled){enable();return;}
        // Asks again unless no network is connected for sure: the list can be a few seconds old (an automatic
        // connect since), so Android's live link counts too, and an unknown link counts as connected.
        int live=bridge.link();
        boolean connected=!knownDisconnected(live);
        for(PodWifiBrowser.Network n:state.networks)if(n.connected)connected=true;
        boolean confirmed=connected;  // asked and tapped again
        if(connected && !state.offArmed){
            state.offArmed=true;main.removeCallbacks(disarm);main.postDelayed(disarm,PodWifiPanel.SWITCH_CONFIRM_MS);
            changed.run();return;
        }
        state.offArmed=false;main.removeCallbacks(disarm);
        int request=++generation;state.busy=true;state.message="Turning off Wi-Fi…";state.newLayout();changed.run();
        bridge.disable(result->{if(request!=generation || !state.open)return;
            state.busy=false;
            state.message="requested".equals(result)?"Turning off Wi-Fi…"
                    :PrivilegeBridge.WIFI_NOT_CURRENT.equals(result)?"Connected meanwhile · tap again":result;
            changed.run();if("requested".equals(result))pollAfterToggle();},
            // An Off that wasn't asked about (nothing was connected) doesn't go out if a network has connected since.
            ()->request==generation&&(confirmed||knownDisconnected(bridge.link())));
    }
    /** No network connected for sure; an unknown link counts as connected. */
    static boolean knownDisconnected(int link){return link==PodWifiStatus.DISCONNECTED||link==PodWifiStatus.OFF;}
    private void enable(){
        int request=++generation;state.busy=true;state.newLayout();changed.run();
        bridge.enable(result->{if(request!=generation || !state.open)return;
            state.busy=false;state.message="requested".equals(result)?"Turning on Wi-Fi…":result;
            changed.run();if("requested".equals(result))pollAfterToggle();},()->request==generation);
    }
    private void pollAfterToggle(){main.removeCallbacks(togglePoll);main.postDelayed(togglePoll,1500);}
    private void tickScan(){
        if(!state.scanning)return;
        changed.run();
        scheduleTick();
    }
    private void scheduleTick(){
        long wait=Countdown.next(state.scanUntil,SystemClock.elapsedRealtime());
        if(wait>0)main.postDelayed(scanTick,wait);
    }
    private void finishTimedOutScan(){
        if(!state.open || !state.scanning || !state.busy)return;
        generation++;
        state.scanning=false;
        state.busy=false;
        state.message="Scan timed out · tap Rescan";
        state.newLayout();
        changed.run();
    }
    PodWifiController(Context c,PrivilegeBridge b,Runnable changed){this(c,new Access(){
        public void enable(java.util.function.Consumer<String> cb){b.enablePodWifi(cb,()->true);}
        public void enable(java.util.function.Consumer<String> cb,java.util.function.BooleanSupplier still){b.enablePodWifi(cb,still);}
        public void disable(java.util.function.Consumer<String> cb,java.util.function.BooleanSupplier still){b.disablePodWifi(cb,still);}
        public int link(){return PodWifiStatus.read(c).link();}
        public void networks(boolean scan,java.util.function.Consumer<String> cb){b.getPodWifiNetworks(scan,cb);}
        public void connect(String token,String password,java.util.function.Consumer<String> cb){b.connectPodWifi(token,password,cb);}
        public void forget(String token,java.util.function.Consumer<String> cb){b.forgetPodWifi(token,cb);}
        public void disable(java.util.function.Consumer<String> cb){b.disablePodWifi(cb,()->true);}
        public PodWifiDetails.Info details(){return PodWifiDetails.read(c);}
    },changed);}
    PodWifiController(Context c,Access b,Runnable changed){context=c;bridge=b;this.changed=changed;}
    PodWifiBrowser.State snapshot(){return state.copy();}
    boolean isOpen(){return state.open;}
    void close(){generation++;main.removeCallbacks(poll);main.removeCallbacks(scanTimeout);main.removeCallbacks(scanTick);
        main.removeCallbacks(detailsTick);main.removeCallbacks(disarm);main.removeCallbacks(togglePoll);connectionUntil=0;state.clearSecret();
        int revision=(state.revision+1)&65535;state=new PodWifiBrowser.State();state.revision=revision;}
    void open(){close();state.open=true;state.enabled=PodWidgetDeckActivity.wifiState(context)==1;state.message="Reading networks…";load(false,false);}
    void action(int action){
        if(!state.open || !PodWifiPanel.isAction(action) || PodWifiPanel.revision(action)!=state.revision)return;
        int op=PodWifiPanel.operation(action);
        // Anything but a second tap on the switch cancels its "Tap again to turn off Wi-Fi".
        if(op!=PodWifiPanel.SWITCH && state.offArmed){state.offArmed=false;main.removeCallbacks(disarm);}
        if(op==PodWifiPanel.BACK){
            if(state.screen==PodWifiPanel.LIST){close();changed.run();return;}
            generation++;
            main.removeCallbacks(detailsTick);state.details=PodWifiDetails.Info.NONE;
            main.removeCallbacks(scanTimeout);state.scanning=false;
            state.clearSecret();connectionUntil=0;main.removeCallbacks(poll);state.busy=false;state.connecting=false;
            state.screen=PodWifiPanel.LIST;state.selected=null;state.message="";state.newLayout();changed.run();return;
        }
        if(op==PodWifiPanel.CANCEL){
            if(!state.connecting || state.screen!=PodWifiPanel.DETAIL)return;
            // Android's request can't be withdrawn; this only stops waiting for it.
            generation++;connectionUntil=0;main.removeCallbacks(poll);
            state.busy=false;state.connecting=false;state.message="Stopped waiting · it may still connect";
            state.newLayout();changed.run();return;
        }
        // Stop: the same place as Rescan, the one list control that works while the list is busy scanning.
        if(op==PodWifiPanel.REFRESH && state.scanning && state.screen==PodWifiPanel.LIST){stopScan();return;}
        if(state.busy)return;
        if(state.screen==PodWifiPanel.LIST){
            if(op==PodWifiPanel.REFRESH){load(true,false);return;}
            if(op==PodWifiPanel.SWITCH){toggle();return;}
            if(op==PodWifiPanel.ENABLE && !state.enabled){enable();return;}
            if(op==PodWifiPanel.PREVIOUS)state.offset=Math.max(0,state.offset-3);
            else if(op==PodWifiPanel.NEXT)state.offset=Math.min(Math.max(0,((state.networks.size()-1)/3)*3),state.offset+3);
            else if(op>=PodWifiPanel.ROW && op<PodWifiPanel.ROW+3){
                int index=state.offset+op-PodWifiPanel.ROW;if(index>=state.networks.size())return;
                state.selected=state.networks.get(index);state.screen=PodWifiPanel.DETAIL;
                state.clearSecret();state.message="";
                followDetails();
            }
            state.newLayout();
        } else if(state.screen==PodWifiPanel.PASSWORD){
            if(op>=PodWifiPanel.KEY && op<PodWifiPanel.KEY+30){
                int index=op-PodWifiPanel.KEY;String keys=PodWifiPanel.KEYS[state.keyPage];
                if(index<keys.length() && state.password.length()<64)state.password+=keys.charAt(index);
                state.message="";
            } else if(op==PodWifiPanel.LAYOUT){state.keyPage=(state.keyPage+1)%PodWifiPanel.KEYS.length;state.newLayout();}
            else if(op==PodWifiPanel.DELETE){if(!state.password.isEmpty())state.password=state.password.substring(0,state.password.length()-1);state.message="";}
            else if(op==PodWifiPanel.SHOW)state.showPassword=!state.showPassword;
            else if(op==PodWifiPanel.CONNECT){
                state.message=PodWifiSecurity.passwordError(state.selected.security,state.password);
                if(state.message.isEmpty()){state.screen=PodWifiPanel.CONFIRM;state.showPassword=false;state.newLayout();}
            }
        } else if(op==PodWifiPanel.FORGET && state.selected!=null && state.selected.saved){
            if(state.screen==PodWifiPanel.CONFIRM_FORGET){forget();return;}
            if(state.screen!=PodWifiPanel.DETAIL)return;
            state.clearSecret();state.message="";state.screen=PodWifiPanel.CONFIRM_FORGET;
            state.newLayout();
        } else if(op==PodWifiPanel.CONNECT && (state.screen==PodWifiPanel.DETAIL || state.screen==PodWifiPanel.CONFIRM)
                && state.selected!=null && state.selected.canJoin() && !state.selected.connected){
            if(state.screen==PodWifiPanel.CONFIRM){connect();return;}
            if(!state.selected.saved && (state.selected.security==PodWifiSecurity.PSK || state.selected.security==PodWifiSecurity.SAE)){
                state.clearSecret();state.keyPage=0;state.screen=PodWifiPanel.PASSWORD;
            } else state.screen=PodWifiPanel.CONFIRM;
            state.newLayout();
        }
        changed.run();
    }
    private void load(boolean scan,boolean followingConnection){
        load(scan,followingConnection,"");
    }
    private void load(boolean scan,boolean followingConnection,String completedNotice){
        if(!state.open)return;
        int request=++generation;listRead=request;
        main.removeCallbacks(scanTimeout);main.removeCallbacks(scanTick);state.scanning=scan;
        if(scan){state.scanUntil=SystemClock.elapsedRealtime()+SCAN_MS;main.postDelayed(scanTimeout,SCAN_MS);scheduleTick();}
        if(!followingConnection){state.busy=true;state.message=scan?"":"Reading networks…";state.newLayout();changed.run();}
        bridge.networks(scan,result->{
            if(request!=generation || !state.open)return;
            listRead=-1;
            int[] before=state.shape();
            main.removeCallbacks(scanTimeout);state.scanning=false;
            try{
                JSONObject json=new JSONObject(result);
                if(json.has("error")){state.message=json.optString("error");state.busy=false;state.connecting=false;state.newLayout();changed.run();return;}
                state.enabled=json.optBoolean("enabled");state.message=json.optString("notice");
                if(state.message.isEmpty())state.message=completedNotice;
                JSONArray rows=json.optJSONArray("networks");ArrayList<PodWifiBrowser.Network> networks=new ArrayList<>();
                if(rows!=null)for(int i=0;i<Math.min(128,rows.length());i++){
                    JSONObject n=rows.getJSONObject(i);
                    networks.add(new PodWifiBrowser.Network(n.getString("token"),n.getString("name"),n.optInt("security"),n.optInt("level"),
                            n.optBoolean("saved"),n.optBoolean("connected"),n.optBoolean("nearby"),n.optLong("age",-1)));
                }
                state.networks=List.copyOf(networks);state.offset=Math.min(state.offset,Math.max(0,((networks.size()-1)/3)*3));
                if(state.selected!=null){
                    PodWifiBrowser.Network was=state.selected,now=null;
                    for(PodWifiBrowser.Network n:networks)if(n.token.equals(was.token)){now=n;break;}
                    // Gone from the list: keep its page, but it is not the connected network any more.
                    state.selected=now!=null?now:new PodWifiBrowser.Network(was.token,was.name,was.security,was.level,
                            was.saved,false,false,was.age);
                }
                followDetails();
                boolean connected=state.selected!=null && state.selected.connected;
                if(followingConnection && connectionUntil>0 && !connected && SystemClock.elapsedRealtime()<connectionUntil){
                    state.busy=true;state.message="Waiting for connection…";main.postDelayed(poll,1200);
                } else {state.busy=false;state.connecting=false;
                    if(followingConnection && connectionUntil>0)state.message=connected?"Connected":"Not connected · check password / signal";
                    connectionUntil=0;}
                state.newLayoutUnlessSame(before);
            }catch(Exception unavailable){state.busy=false;state.connecting=false;state.message="Wi-Fi status unavailable";state.newLayout();}
            changed.run();
        });
    }
    private void connect(){
        String token=state.selected.token,password=state.password;
        state.clearSecret();state.busy=true;state.connecting=true;state.screen=PodWifiPanel.DETAIL;state.message="Requesting connection…";
        state.newLayout();int request=++generation;changed.run();
        bridge.connect(token,password,result->{
            if(request!=generation || !state.open)return;
            if(!"requested".equals(result)){state.busy=false;state.connecting=false;state.message=result;state.newLayout();changed.run();return;}
            connectionUntil=SystemClock.elapsedRealtime()+25_000L;state.message="Connecting…";changed.run();main.postDelayed(poll,900);
        });
    }
    private void forget(){
        String token=state.selected.token;
        state.clearSecret();connectionUntil=0;main.removeCallbacks(poll);
        state.busy=true;state.message="Forgetting…";state.newLayout();
        int request=++generation;changed.run();
        bridge.forget(token,result->{
            if(request!=generation || !state.open)return;
            state.busy=false;
            if(!"forgotten".equals(result)){
                state.screen=PodWifiPanel.DETAIL;state.message=result;state.newLayout();changed.run();return;
            }
            state.screen=PodWifiPanel.LIST;state.selected=null;state.message="Network forgotten";
            state.newLayout();changed.run();load(false,false,"Network forgotten");
        });
    }
}
