package app.inairos.toolkit;

import android.content.Context;
import android.os.*;
import org.json.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static app.inairos.toolkit.LgRemotePanel.*;
import static app.inairos.toolkit.WebOsWire.RemoteRequest.*;

/** App-owned, foreground-only remote. The privileged renderer only sees one-use touch tokens. */
final class LgRemoteController {
    private static final AtomicInteger IDS=new AtomicInteger(new java.security.SecureRandom().nextInt(MAX_TOKEN-MIN_TOKEN)+MIN_TOKEN);
    private static final ExecutorService WORK=new ThreadPoolExecutor(0,3,12,TimeUnit.SECONDS,new SynchronousQueue<>());
    private final ThreadPoolExecutor navigationKeys=new ThreadPoolExecutor(
            0,1,5,TimeUnit.SECONDS,new ArrayBlockingQueue<>(8));
    private final Handler main=new Handler(Looper.getMainLooper());
    interface Connector {
        void connect(WebOsWire wire,Context context,String host,String pin)throws Exception;
        default void wake(Context context,String id,java.util.function.BooleanSupplier current)throws Exception{
            TvWake.send(context,id,current);
        }
        default void pointer(WebOsWire wire,Context c,String host,String pin,String endpoint)throws Exception{
            wire.connectPointer(c,host,pin,endpoint);
        }
    }
    private final Connector connector;
    private final Context app;
    private final boolean onPodActivity;
    private final Runnable changed;
    private final Map<Integer,Runnable> actions=new HashMap<>();
    private volatile Frame frame=empty();
    private String selected="",pendingKey="",pendingPin="";
    private boolean shown;
    private int[] listActions = new int[0], holdActions = new int[0];
    private volatile int epoch;
    private WebOsWire active,navigation,navigationControl;
    private volatile int repeatOrigin;
    private long lastRepeat;
    private int repeatInFlight;

    private void releaseNavigation(){
        repeatOrigin=0;repeatInFlight=0;
        navigationKeys.getQueue().clear();unconfirmed.clear();
        if(navigationControl!=null){navigationControl.close();WebOsDevices.endRemote(navigationControl);navigationControl=null;}
        if(navigation!=null){navigation.close();WebOsDevices.endRemote(navigation);navigation=null;}
    }
    private WebOsPairing pairing;
    private MediaReceiverSearch receiverSearch;
    private ManualMediaAddress.Kind blockedMedia;
    /** {@code approval}: a saved LG TV's first approval request, paused by the network; continued, it asks the TV again. */
    record ForegroundSearch(ManualMediaAddress.Kind media,String endpoint,boolean samsungTv,String androidId,boolean approval) {
        ForegroundSearch(ManualMediaAddress.Kind media,String endpoint,boolean samsungTv,String androidId){this(media,endpoint,samsungTv,androidId,false);}
        ForegroundSearch(ManualMediaAddress.Kind media,String endpoint){this(media,endpoint,false,"");}
        ForegroundSearch(ManualMediaAddress.Kind media,String endpoint,boolean samsungTv){this(media,endpoint,samsungTv,"");}
        private static final String ANDROID_SEARCH="discover", BRAND_SEARCH="discover-";
        /** The brand whose search or address this continues, or null. */
        TvSetup.Brand brand(){
            return samsungTv?TvSetup.Brand.SAMSUNG:androidId.startsWith(BRAND_SEARCH)?
                    TvSetup.Brand.valueOf(androidId.substring(BRAND_SEARCH.length())):null;
        }
        boolean savedRemote(){return !androidId.isEmpty()&&!ANDROID_SEARCH.equals(androidId)&&brand()==null;}
        /** The tab whose Pair list started this setup. */
        boolean streaming(){return ANDROID_SEARCH.equals(androidId)||brand()!=null&&brand().streaming();}
        static ForegroundSearch androidRemote(String id){return new ForegroundSearch(null,"",false,id);}
        static ForegroundSearch lgApproval(String id){return new ForegroundSearch(null,"",false,id,true);}
        static ForegroundSearch setup(TvSetup.Brand brand,String target){
            boolean samsung=brand==TvSetup.Brand.SAMSUNG;
            return new ForegroundSearch(null,target,samsung,samsung?"":BRAND_SEARCH+brand.name());
        }
        String title(){
            if(ANDROID_SEARCH.equals(androidId))return "Android TV / Google TV";
            if(savedRemote())return remoteTitle(androidId);
            return brand()!=null?brand().title:media==null?"LG webOS TV":media.title;
        }
        android.content.Intent intent(Context c){
            String action=ANDROID_SEARCH.equals(androidId)?null:brand()!=null?TvRemoteSetupActivity.OPEN_TV:savedRemote()?TvRemoteSetupActivity.OPEN_ANDROID_REMOTE:
                    media==null?TvRemoteSetupActivity.OPEN_LG:media==ManualMediaAddress.Kind.SAMSUNG?
                    TvRemoteSetupActivity.OPEN_SAMSUNG:TvRemoteSetupActivity.OPEN_CAST;
            return new android.content.Intent(c,TvRemoteSetupActivity.class).setAction(action)
                    .putExtra("endpoint",endpoint).putExtra("saved_remote",androidId).putExtra("brand",brand()==null?null:brand().name())
                    .putExtra("approval",approval);
        }
    }
    private static String remoteTitle(String id){
        TvSetup.Brand brand=TvSetup.Brand.of(id);
        return (brand!=null?brand.brief:id.startsWith(AdbMediaDevices.PREFIX)?"ADB":id.startsWith(WebOsDevices.PREFIX)?"LG TV"
                :"Android TV")+" remote";
    }
    private boolean addingDevice;
    /** Setting up a Google Cast or Samsung YouTube receiver, which is opened from Media Controls and returns there. */
    private boolean mediaSetup;
    /** Media was tapped, and nothing else since. */
    private boolean mediaChosen;
    boolean leavingForMedia(){return shown && (mediaSetup || mediaChosen);}
    /** Opens Media Controls, set by the widget page that shows this remote. */
    Runnable mediaControls=this::devices;
    /** Media Controls for the device this remote is using. */
    private void bindMedia(int[] keys){
        bindTap(keys,LgRemotePanel.MEDIA,()->{
            cancel();
            mediaChosen=true;
            RemoteCastNotificationService.chooseRemote(app,selected);
            mediaControls.run();
        });
    }
    /** Opens a saved device's remote and connects, as a tap in Paired devices does. */
    void open(String id){
        if(!shown || !enabled() && !irSaved(id) || !savedStreaming(id) && !savedRemote(id))return;
        cancel();
        addingDevice=false;mediaSetup=false;
        selected=id;
        VoiceTv.remember(app,id);  // Voice commands' "the TV"
        if(savedStreaming(id))connectStreaming();
        else openSavedRemote();
    }
    /** Which Paired devices tab is open: All, or else Streaming devices or TVs. */
    private boolean all=true,streaming;
    /** The device that stays connected while its owner looks through Paired devices. */
    private String connected="";
    private String blockedAndroid="";
    /** The saved LG TV whose first approval request was paused by the network ("" none). */
    private String blockedApproval="";
    private Runnable displayWait;
    private TvSetup tvSetup;
    private TvSetup.Brand setupBrand;
    private KeyRemote keyRemote;
    private boolean rokuTv(){return keyRemote instanceof RokuTv.Remote roku && roku.tv;}
    private SamsungTv samsungSocket;
    private YouTubeTvWire.Call samsungReport;
    private WebOsWire lgWakeLookup;
    private Runnable lgWakeExpiry;
    private void cancelSamsungReport(){
        if(samsungReport!=null){samsungReport.close();samsungReport=null;}
    }
    private void cancelLgLookup(){
        if(lgWakeExpiry!=null){main.removeCallbacks(lgWakeExpiry);lgWakeExpiry=null;}
        if(lgWakeLookup!=null){lgWakeLookup.close();lgWakeLookup=null;}
    }
    private volatile TvRemoteWire androidSocket;
    private TvSetup.Brand manualBrand;
    private final android.content.BroadcastReceiver screenOff=new android.content.BroadcastReceiver(){
        @Override public void onReceive(Context c,android.content.Intent event){
            if(shown && android.content.Intent.ACTION_SCREEN_OFF.equals(event.getAction()))devices();
        }
    };
    private LgRemoteStatus state;
    private PowerState reportedPower=PowerState.UNKNOWN;
    private Runnable expiry;
    private String note="";
    private String manualIp="",manualPort="";
    private boolean replacePort;
    private ManualMediaAddress.Kind mediaKind;
    private boolean manualAndroid;
    private boolean androidScanning;
    private long androidUntil;
    private String code = "";
    private TvCodePairing androidPairing;
    private final Runnable scanEnded = this::finishAndroidScan;
    private final Runnable androidFound = () -> {
        if (androidScanning) androidResults(TvRemoteDevices.found(), true);
    };
    private record Item(String name,Runnable click,Runnable hold,String detail){
        Item(String name,Runnable click,Runnable hold){this(name,click,hold,"");}
        Item(String name,Runnable click){this(name,click,null);}
    }
    LgRemoteController(Context context,Runnable changed){this(context,changed,WebOsWire::connect);}
    LgRemoteController(Context context,Runnable changed,Connector connector){
        app=context.getApplicationContext();this.changed=changed;this.connector=connector;
        onPodActivity=context instanceof PodWidgetDeckActivity;
    }
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener policy=this::policyChanged;
    private void policyChanged(android.content.SharedPreferences ignored,String key){
        if(!shown)return;
        if("remote_cast_controls".equals(key) && localVisit && enabled()){
            localVisit=false;
            if(frame.keys()[0]==PAIRED){pairedList();return;}
            if(frame.ir()!=null || irSession!=null && irSession.reviewing())return;
        }
        if(key==null || "remote_cast_controls".equals(key) || selected.equals(key) && !savedRemote(key)){devices();return;}
        if(key.startsWith(WebOsDevices.PREFIX) || TvSetup.Brand.of(key)!=null){
            if(frame.keys()[0]==PAIRED)pairedList();
            else if(frame.keys()[0]==HUB && active==null)devices();
        }
    }
    /** Saved by Toolkit itself. Android TVs are kept by {@link TvRemoteDevices}. */
    private boolean savedRemote(String id){
        return TvSetup.Brand.saved(app,id) || WebOsDevices.keys(app).contains(id) || irSaved(id);
    }
    // Setup and recording pages use ordinary lists without an IrFace. Remember their remote
    // separately so they inherit its flip mode without gaining IR controls or changing hit testing.
    private IrRemotes.Remote irOwner;
    IrRemotes.Remote flipRemote(){
        return shown && irOwner!=null && irOwner.id.equals(selected)?irOwner:null;
    }
    Frame frame(){return frame;}
    boolean enabled(){return AppPreferences.areRemoteCastControlsEnabled(app);}
    void visible(boolean visible){
        if(visible==shown)return;
        shown=visible;mediaChosen=false;
        if(!visible){irOwner=null;irTestRefresh=null;}
        if(visible)androidx.core.content.ContextCompat.registerReceiver(app,screenOff,
                new android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_OFF),androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
        else app.unregisterReceiver(screenOff);
        WebOsDevices.observe(app,policy,visible);
        IrBlaster blaster=IrBlaster.get(app);
        if(visible){
            blaster.setGranter(name->PrivilegeBridge.get(app).grantIrBlasterUsb(name));
            blaster.addListener(irListener);
            blaster.connect();
        }else blaster.removeListener(irListener);
        for(TvSetup.Brand brand:TvSetup.Brand.values()){
            android.content.SharedPreferences saved=brand.records(app);
            if(visible)saved.registerOnSharedPreferenceChangeListener(policy);
            else saved.unregisterOnSharedPreferenceChangeListener(policy);
        }
        AppPreferences.observeRemotePolicy(app,policy,visible);
        if(visible){TvRemoteDevices.init(app);AdbMediaDevices.init(app);devices();}else{cancel();irKeepHub(false);frame=empty();}
    }
    private SelectContact selectContact;
    /** A held Select is owned by its original authenticated wire until release or a bounded timeout. */
    private final class SelectContact implements Runnable {
        final String device=selected;
        final int generation=epoch;
        final TvRemoteWire android=androidSocket;
        final SamsungTv samsung=samsungSocket;
        final CountDownLatch release=new CountDownLatch(1);
        private boolean closeWhenDone,finished;
        synchronized void detach(){
            closeWhenDone=true;
            release.countDown();
            if(finished)closeWire();
        }
        private void closeWire(){
            if(android!=null)android.close();
            if(samsung!=null)samsung.close();
        }
        private void press(boolean down)throws Exception{
            if(android!=null)android.holdSelect(down);
            else samsung.holdSelect(down,()->epoch==generation && enabled() && SamsungTv.saved(app,device));
        }
        public void run(){
            boolean began=false;
            try{
                if(epoch!=generation || !enabled() || (android!=null?TvRemoteDevices.device(device)==null:!SamsungTv.saved(app,device)))return;
                press(true);began=true;
                release.await(6,TimeUnit.SECONDS);
            }catch(Exception unavailable){ /* The session may have been closed by the receiver. */ }
            finally{
                if(began)try{press(false);}catch(Exception lost){closeWire();}
                synchronized(this){finished=true;if(closeWhenDone)closeWire();}
                main.post(()->{if(selectContact==this)selectContact=null;});
            }
        }
    }
    private void startSelectContact(){
        if(selectContact!=null || (androidSocket==null && samsungSocket==null))return;
        SelectContact contact=new SelectContact();selectContact=contact;
        try{WORK.execute(contact);}
        catch(RejectedExecutionException busy){selectContact=null;}
    }
    private void endSelectContact(){
        if(selectContact!=null)selectContact.release.countDown();
    }
    private Runnable wakeReconnect;
    private static final long WAKE_CONNECT_MS=2500L, FRESH_STANDBY_MS=15000L, SILENT_MS=700L, WAKING_MS=25000L;
    private static final long WAKE_AGAIN_MS=2000L, TURNING_OFF_MS=8000L, LIVE_MS=5000L;
    private long standbyReportAt, wokenAt, offAt;
    private String wokenDevice="", offDevice="";
    private boolean waking(){return wokenDevice.equals(selected) && SystemClock.elapsedRealtime()-wokenAt<WAKING_MS;}
    /** The picture can take longer than the connection, so a repeated wake tap must not turn the TV back off. */
    private boolean justWoken(){return wokenDevice.equals(selected) && SystemClock.elapsedRealtime()-wokenAt<10000L;}
    /** Toolkit turned this TV off moments ago. It can still answer as if it were on. */
    private boolean turningOff(){return offDevice.equals(selected) && SystemClock.elapsedRealtime()-offAt<TURNING_OFF_MS;}
    /** A TV that is still shutting down ignores a wake signal, so it is repeated until the TV answers. */
    private final Runnable wakeAgain=new Runnable(){
        @Override public void run(){
            if(!shown || !enabled() || !waking() || frame.keys()[0]!=STANDBY)return;
            String id=selected;
            try{WORK.execute(()->{
                try{connector.wake(app,id,()->shown && id.equals(wokenDevice) && id.equals(selected));}
                catch(Exception unavailable){ /* The first signal already reported its result. */ }
            });}catch(RejectedExecutionException busy){ /* The next one follows shortly. */ }
            main.postDelayed(this,WAKE_AGAIN_MS);
        }
    };
    /** Follows an LG TV while its remote is open, so the page shows changes made on the TV or with its own remote. */
    private final class Follower implements Runnable {
        private final String id=selected;
        private volatile boolean stopped;
        private WebOsWire wire, reached;
        private boolean current(){return !stopped && enabled() && WebOsDevices.remoteApproved(app,id);}
        synchronized void stop(){
            stopped=true;notifyAll();
            if(wire!=null)wire.close();
        }
        private synchronized WebOsWire next()throws IOException{
            if(stopped)throw new IOException();
            return wire=new WebOsWire();
        }
        private synchronized void pause()throws InterruptedException{
            if(!stopped)wait(LIVE_MS/2);
        }
        /** The connection taps can use, once the TV has accepted it and answered. */
        synchronized WebOsWire open(){return stopped || wire!=reached?null:wire;}
        private void report(PowerState power,LgRemoteStatus status,int seen){
            // A command sent while the TV was being read has the newer result.
            main.post(()->{if(follower==this && shown && id.equals(selected) && enabled() && seen==commands && unconfirmed.isEmpty())lgChanged(power,status);});
        }
        private void watch(WebOsWire tv)throws Exception{
            JSONObject record=WebOsDevices.record(app,id);
            WebOsDevices.beginRemote(app,id,tv);
            connector.connect(tv,app,record.getString("host"),record.getString("pin"));
            if(!current())return;
            WebOsDevices.registerRemote(tv,id,record);
            tv.follow();
            while(current()){
                int seen=commands;
                PowerState power=LgRemoteStatus.power(tv);
                report(power,power==PowerState.STANDBY?null:LgRemoteStatus.read(tv),seen);
                synchronized(this){reached=tv;}
                tv.awaitChange(LIVE_MS);
            }
        }
        @Override public void run(){
            try{
                int misses=0;
                while(current()){
                    WebOsWire tv=next();
                    try{watch(tv);}
                    catch(Exception lost){
                        // One dropped connection can be the Wi-Fi. Two mean the TV is gone.
                        misses=tv==reached?1:misses+1;
                        if(misses>1 && current()){
                            report(PowerState.UNKNOWN,null,commands);
                            // Asking again would keep showing an approval request on the TV.
                            if(lost instanceof WebOsWire.ApprovalNeeded || TvRemoteDevices.pairingFailure(lost))return;
                        }
                    }
                    finally{tv.close();WebOsDevices.endRemote(tv);}
                    pause();
                }
            }catch(IOException | InterruptedException ended){ /* Stopped. */ }
        }
    }
    private Follower follower;
    /** Counts leaving a remote for the list. Taps still waiting then aren't sent. */
    private volatile int visits;
    /** Taps whose result is shown before the TV has it. */
    private final Set<Object> unconfirmed=new HashSet<>();
    /** Counts commands as they start and finish. */
    private volatile int commands;
    private void follow(){
        if(follower!=null || !shown || !enabled() || !WebOsDevices.remoteApproved(app,selected))return;
        follower=new Follower();
        new Thread(follower,"LG remote").start();
    }
    /** What the TV reports now. No status means it is in standby or doesn't answer. */
    private void lgChanged(PowerState power,LgRemoteStatus status){
        if(active!=null)return; // The command in progress brings its own result.
        int face=frame.keys()[0];
        if(status!=null){
            if(turningOff())return;
            boolean same=power==reportedPower && status.same(state);
            state=status;reportedPower=power;
            if(face==STANDBY || face==CONTROLS && !same){note="";controls();}
            return;
        }
        offDevice="";
        if(power==PowerState.STANDBY)standbyReportAt=SystemClock.elapsedRealtime();
        if(lostBehindList())return;
        if(!waking() && (face==CONTROLS || face==NAV || face==STANDBY && power!=reportedPower)){
            releaseNavigation();reportedPower=power;
            standby(power==PowerState.STANDBY?"TV reports standby":"TV disconnected",ConnectionButton.CONNECT);
        }
    }
    /** Samsung and Roku TVs don't announce changes, so an open remote asks them regularly. */
    private final Runnable liveCheck=this::checkLive;
    private PowerState lastCheck=PowerState.UNKNOWN;
    private void keepLive(){
        main.removeCallbacks(liveCheck);main.postDelayed(liveCheck,LIVE_MS);
    }
    private void checkLive(){
        int face=frame.keys()[0];
        if(!shown || !enabled())return;
        if(!selected.startsWith(SamsungTv.PREFIX) && !rokuTv() && !(keyRemote instanceof VizioTv.Remote))return;
        keepLive();
        if(face!=CONTROLS && face!=STANDBY || active!=null)return;
        if(selected.startsWith(SamsungTv.PREFIX)){
            if(samsungReport==null)readSamsungReport(false,info->samsungChanged(info.power()));
        }else if(keyRemote instanceof VizioTv.Remote || keyRemote instanceof RokuTv.Remote && rokuTv()){
            KeyRemote remote=keyRemote;
            int generation=epoch,seen=commands;
            try{WORK.execute(()->{
                try{
                    PowerState power=remote.open();
                    main.post(()->{if(epoch==generation && seen==commands)showPower(power);});
                }catch(Exception unavailable){ /* The next key or check tells. */ }
            });}catch(RejectedExecutionException busy){ /* Checked again shortly. */ }
        }
    }
    private void showPower(PowerState power){
        if(power==reportedPower)return;
        reportedPower=power;
        if(frame.keys()[0]==CONTROLS)display(frame.withPower(power));
    }
    private void samsungChanged(PowerState power){
        PowerState before=lastCheck;lastCheck=power;
        if(frame.keys()[0]!=STANDBY){showPower(power);return;}
        // Turned back on, for example with its own remote.
        if(before!=PowerState.ON && power==PowerState.ON && samsungSocket==null)connectSamsung();
        else if(power!=reportedPower && samsungSocket==null && wakeReconnect==null && !waking()){
            reportedPower=power;
            standby(power==PowerState.STANDBY?"TV reports standby":"TV disconnected",ConnectionButton.CONNECT);
        }
    }
    private String lastPowerDevice="";
    private long lastPowerPress;
    private void rememberPowerPress(){
        lastPowerDevice=selected;
        lastPowerPress=SystemClock.uptimeMillis();
    }
    private void cancel(){
        stopCatalogProgress();
        connected="";
        if(irSession!=null)irSession.stop();
        if(irHubPairing){irHubPairing=false;IrBlaster.get(app).hub().cancelPair();}
        cancelSamsungReport();cancelLgLookup();
        if(wakeReconnect!=null){main.removeCallbacks(wakeReconnect);wakeReconnect=null;}
        if(displayWait!=null){main.removeCallbacks(displayWait);displayWait=null;}
        blockedMedia=null;blockedAndroid="";blockedApproval="";manualBrand=null;
        main.removeCallbacks(liveCheck);
        if(follower!=null){follower.stop();follower=null;}
        if(tvSetup!=null){tvSetup.close();tvSetup=null;}
        if(keyRemote!=null){keyRemote.close();keyRemote=null;}
        if(selectContact!=null){
            selectContact.detach();
            if(selectContact.android==androidSocket)androidSocket=null;
            if(selectContact.samsung==samsungSocket)samsungSocket=null;
            selectContact=null;
        }
        if(androidSocket!=null){androidSocket.close();androidSocket=null;}
        if(samsungSocket!=null){samsungSocket.close();samsungSocket=null;}
        stopAndroidScan();
        if (androidPairing != null) { androidPairing.close(); androidPairing = null; }
        code = "";
        manualAndroid = false;
        ++epoch;reportedPower=PowerState.UNKNOWN;mediaKind=null;manualIp="";manualPort="";releaseNavigation();actions.clear();pendingKey="";pendingPin="";state=null;note="";
        if(expiry!=null){main.removeCallbacks(expiry);expiry=null;}
        if(active!=null){active.close();active=null;}
        if(pairing!=null){pairing.close();pairing=null;}
        if(receiverSearch!=null){receiverSearch.close();receiverSearch=null;}
    }
    /** A key on a keypad was tapped. A quick second tap arrives before the Pod shows the first one, so the others stay the same. */
    private boolean typing;
    private void bindNavigationKey(int[] keys,int slot,Runnable action){
        bind(keys,slot,action);
        if(arrow(slot))bind(keys,ARROW_HOLD_BASE+slot,action);
    }
    private void bind(int[] keys,int slot,Runnable action){
        if(action==null)return;
        int[] before=frame.keys();
        if(typing && slot<SUBMIT && before[0]==keys[0] && before[slot]!=0){keys[slot]=before[slot];actions.put(before[slot],action);return;}
        int token=IDS.getAndUpdate(n->n>=MAX_TOKEN-1?MIN_TOKEN:n+1);keys[slot]=token;actions.put(token,action);
    }
    private String label(){return selected.isEmpty()?"Choose device":label(selected);}
    private String label(String id){
        TvRemoteDevices.Device android=TvRemoteDevices.device(id);
        if(android!=null)return android.name;
        TvSetup.Brand brand=TvSetup.Brand.of(id);
        if(brand!=null)return brand.label(app,id);
        AdbMediaDevices.Device adb=AdbMediaDevices.device(id);
        if(adb!=null)return adb.name;
        if(IrRemotes.isId(id)){IrRemotes.Remote ir=IrRemotes.find(app,id);return ir==null?"IR remote":ir.name;}
        return WebOsDevices.label(app,id);
    }
    private void display(Frame next){
        if(catalogTick!=null && next.keys()!=frame.keys())stopCatalogProgress();
        if(selectContact!=null && frame.keys()[SELECT_END]!=next.keys()[SELECT_END])endSelectContact();
        irTestRefresh=null;
        frame=next;
        if(next.ir()!=null)irOwner=next.ir().remote();
        boolean irVisible=next.ir()!=null || irSession!=null && irSession.reviewing();
        irKeepHub(shown && irVisible && IrBlaster.get(app).usesHub(irVia(selected)));
        main.removeCallbacks(tick);
        if(Countdown.split(next.hint())>=0){
            long wait=Countdown.next(waitUntil,SystemClock.elapsedRealtime());
            if(wait>0)main.postDelayed(tick,wait);
        }
        changed.run();
    }
    private String waitingFor="";
    private long waitUntil;
    /** Only the time changes, so a button that is being pressed still works. */
    private final Runnable tick=()->{if(shown)display(frame.withHint(countdown(waitingFor,waitUntil)));};
    private String countdown(String what,long until){
        waitingFor=what;waitUntil=until;
        return Countdown.text(what,until,SystemClock.elapsedRealtime());
    }
    private void list(String title,List<Item> items,String hint){list(title,items,hint,this::devices);}
    private void list(String title,List<Item> items,String hint,Runnable back){
        actions.clear();
        int[] keys=new int[LENGTH];
        if(!mediaSetup && !addingDevice)bind(keys,DEVICE,this::picker);
        bind(keys,NAVIGATE,back);
        rows(keys,title,items,hint);
    }
    private int searchEpoch=-1;
    private void rows(int[] keys,String title,List<Item> items,String hint){
        if(items.size()>3){
            int position=frame.keys()[0]==PLATFORMS && title.equals(frame.title())
                    ?frame.keys()[DeviceListScroll.POS]-frame.keys()[DeviceListScroll.BASE]:0;
            scrollingList(keys,PLATFORMS,title,items,hint,-1,position);
            return;
        }
        keys[0]=LIST;
        String[] labels=new String[items.size()];
        for(int i=0;i<items.size();i++)labels[i]=items.get(i).name();
        // While a search goes on, a row that stays in place keeps its button, so a result that arrives doesn't end a tap.
        int[] before=frame.keys();
        boolean goesOn=searchEpoch==epoch && before[0]==LIST && title.equals(frame.title()) && Countdown.split(frame.hint())>=0 && Countdown.split(hint)>=0;
        for(int i=0;i<items.size();i++){
            Runnable click=items.get(i).click();
            if(goesOn && click!=null && before[FIRST+i]!=0 && i<frame.rows().length && frame.rows()[i].equals(labels[i])
                    && Collections.frequency(Arrays.asList(labels),labels[i])==1 && Collections.frequency(Arrays.asList(frame.rows()),labels[i])==1){
                keys[FIRST+i]=before[FIRST+i];actions.put(keys[FIRST+i],click);
            }else bind(keys,FIRST+i,click);
        }
        searchEpoch=epoch;
        display(new Frame(keys,title,keys[DEVICE]==0?"":label(),hint,labels,"","",false,false,1,1));
    }

    /** The link a raised list shows above its title, and whether it opens a page (a chevron) or adds (a +). */
    private String listLink="";
    private boolean listLinkOpens;
    /**
     * A setup list with a link above its title, sitting higher and reaching further down. A list short enough to fit
     * without scrolling keeps the usual geometry.
     */
    private void raisedList(int[] keys,String title,List<Item> items,String link,boolean opens,Runnable press){
        raisedList(keys,title,"",items,-1,link,opens,press);
    }
    private void raisedList(int[] keys,String title,String hint,List<Item> items,int selectedRow,String link,boolean opens,Runnable press){
        if(!link.isEmpty())bind(keys,DEVICE,press);
        keys[DeviceListScroll.RAISE]=IDS.getAndUpdate(n->n>=MAX_TOKEN-1?MIN_TOKEN:n+1);
        int position=frame.keys()[0]==PLATFORMS && title.equals(frame.title())
                ?frame.keys()[DeviceListScroll.POS]-frame.keys()[DeviceListScroll.BASE]:0;
        listLink=link;listLinkOpens=opens;
        try{scrollingList(keys,PLATFORMS,title,items,hint,selectedRow,position);}
        finally{listLink="";listLinkOpens=false;}
    }
    private void scrollingList(int[] keys,int mode,String title,List<Item> items,String hint,int selectedRow,int position){
        keys[0]=mode;
        boolean raised=DeviceListScroll.raised(keys);
        String linkKind=raised && listLinkOpens?"open":"",link=raised?listLink:"";
        String[] labels=new String[items.size()],details=new String[items.size()];
        listActions=new int[items.size()];
        holdActions=new int[items.size()];
        for(int i=0;i<items.size();i++){
            Item item=items.get(i);
            labels[i]=item.name();
            details[i]=item.detail();
            bind(listActions,i,item.click());
            bind(holdActions,i,item.hold());
        }
        int limit=DeviceListScroll.limit(DeviceListScroll.geometry(keys),items.size());
        if(limit==0 && !raised){
            for(int i=0;i<items.size();i++){
                keys[DeviceListScroll.slot(i)]=listActions[i];
                keys[HOLD_FIRST+i]=holdActions[i];
            }
            display(new Frame(keys,title,label(),hint,labels,"","",!connected.isEmpty(),false,1,1,selectedRow,PowerState.UNKNOWN,details));
            return;
        }
        int start=IDS.getAndUpdate(n->n+limit+2>=MAX_TOKEN?MIN_TOKEN+limit+1:n+limit+1);
        if(start+limit+2>=MAX_TOKEN)start=MIN_TOKEN;
        keys[DeviceListScroll.BASE]=start;
        keys[DeviceListScroll.END]=start+limit;
        String device=mode==PLATFORMS && (keys[DEVICE]==0 || raised)?"":label();
        Frame layout=new Frame(keys,title,device,hint,labels,linkKind,link,!connected.isEmpty(),false,1,1,selectedRow,PowerState.UNKNOWN,details);
        scrollTo(layout,Math.max(0,Math.min(limit,position)));
    }

    private void scrollTo(Frame layout,int position){
        int[] keys=layout.keys().clone();
        keys[DeviceListScroll.POS]=keys[DeviceListScroll.BASE]+position;
        Arrays.fill(keys,FIRST,FIRST+DeviceListScroll.SLOTS,0);
        int first=DeviceListScroll.first(position);
        Arrays.fill(keys,HOLD_FIRST,HOLD_FIRST+DeviceListScroll.SLOTS,0);
        for(int i=first;i<listActions.length && DeviceListScroll.visible(DeviceListScroll.geometry(keys),i,position);i++){
            keys[DeviceListScroll.slot(i)]=listActions[i];
            keys[HOLD_FIRST+i%DeviceListScroll.SLOTS]=holdActions[i];
        }
        display(new Frame(keys,layout.title(),layout.device(),layout.hint(),layout.rows(),layout.volume(),layout.input(),layout.live(),false,1,1,layout.selectedRow(),PowerState.UNKNOWN,layout.details()));
    }
    // Only the picker and IR routes created after cancelling all network work accept actions while off.
    private boolean localVisit;
    private void devices(){
        irOwner=null;
        addingDevice=false;mediaSetup=false;cancel();
        localVisit=!enabled();
        if(localVisit){
            if(irSaved(selected))irOpen();
            else {selected="";all=true;irTab=false;pairedList();}
            return;
        }
        List<String> saved=paired(false);
        saved.addAll(paired(true));
        saved.addAll(irIds());
        if(!saved.contains(selected))selected=saved.size()==1?saved.get(0):"";
        if(selected.isEmpty()){
            picker();
        }else if(irSaved(selected)){
            irOpen();
        }else if(TvRemoteDevices.device(selected)!=null){
            hub("Paired · Android TV remote","Connect",this::connectAndroidRemote);
        }else if(selected.startsWith(RokuTv.PREFIX)){
            hub("Saved · Roku remote","Connect",this::connectKeyRemote);
        }else if(selected.startsWith(FireTv.PREFIX) || selected.startsWith(AppleTv.PREFIX) || selected.startsWith(VizioTv.PREFIX)){
            hub("Paired · "+remoteTitle(selected),"Connect",this::connectKeyRemote);
        }else if(selected.startsWith(AdbMediaDevices.PREFIX)){
            hub("ADB · Unencrypted","Connect",this::connectKeyRemote);
        }else if(selected.startsWith(SamsungTv.PREFIX)){
            hub("Paired · Ready to connect","Open remote",this::connectSamsung);
        }else{
            boolean ready=WebOsDevices.remoteApproved(app,selected);
            hub(ready?"Paired · Ready to connect":"Paired · Remote access needed",
                    "Open remote",this::openSavedRemote);
        }
    }
    private void networkTab(boolean box){
        all=false;irTab=false;streaming=box;
        pairedList();
    }
    private void enableNetworkTab(){
        if(!shown || !localVisit || enabled() || all || irTab || frame.keys()[0]!=PAIRED
                || frame.keys()[NETWORK_ENABLE]==0)return;
        MediaSettingsActions.changeNetworkControls(app,true);
        if(localVisit && enabled()){localVisit=false;pairedList();}
    }
    private void hub(String status,String button,Runnable primary){
        actions.clear();int[] keys=new int[LENGTH];keys[0]=HUB;
        if(enabled()){
            bind(keys,DEVICE,this::picker);
            bind(keys,FIRST,primary);
            if(active==null)bind(keys,REFRESH,this::guide);
        }
        display(new Frame(keys,"Remotes",label(),status,button.isEmpty()?new String[0]:new String[]{button},
                "","",false,false,1,1));
    }
    private void guide(){
        cancel(); // A connection that is being made would replace this page.
        int[] keys=new int[LENGTH];keys[0]=GUIDE;
        bind(keys,DEVICE,this::picker);bind(keys,NAVIGATE,this::devices);
        display(new Frame(keys,"Remotes guide",label(),"",new String[]{
                "Connect","Use the same local network.","Tap a paired device or pair a new one.",
                "TV power","Tap Power when connected.","For standby, set up Wake TV once.",
                "Navigate","Hold a direction to keep moving.","The remote icon returns to TV controls."
        },"","",false,false,1,1));
    }
    private enum ConnectionButton { CONNECT, CANCEL, WAIT }
    private void openSavedRemote(){
        if(irSaved(selected)){irOpen();return;}
        if(selected.startsWith(SamsungTv.PREFIX))connectSamsung();
        else if(selected.startsWith(VizioTv.PREFIX))connectKeyRemote();
        else if(WebOsDevices.remoteApproved(app,selected))select(selected);
        else standby("Pair to enable TV controls",ConnectionButton.CONNECT);
    }
    private void returnToRemote(String status){
        cancel();
        standby(status,ConnectionButton.CONNECT);
    }
    private void standby(String status,ConnectionButton button){
        standby(status,button,"");
    }
    private void standby(String status,ConnectionButton button,String powerFeedback){
        actions.clear();
        int[] keys=new int[LENGTH];keys[0]=STANDBY;
        bind(keys,DEVICE,this::picker);
        bind(keys,STANDBY_BACK,this::devices);
        String connect="Connect";
        if(button==ConnectionButton.CANCEL){
            connect="Cancel";bind(keys,STANDBY_CONNECT,()->{wokenDevice="";returnToRemote("Connection canceled");});
            bind(keys,POWER,()->{cancel();standbyPower();});
        }else if(button==ConnectionButton.CONNECT){
            if(selected.startsWith(SamsungTv.PREFIX))bind(keys,STANDBY_CONNECT,this::connectSamsung);
            else{
                if(!WebOsDevices.remoteApproved(app,selected))connect=LgRemotePanel.SET_UP_REMOTE;
                bind(keys,STANDBY_CONNECT,()->select(selected));
            }
        }
        if(button==ConnectionButton.CONNECT)bind(keys,POWER,this::standbyPower);
        String[] rows=powerFeedback.isEmpty()?new String[]{connect}:new String[]{connect,powerFeedback};
        Frame next=new Frame(keys,"Remotes",label(),status,rows,"",reportedPower==PowerState.STANDBY?"TV in standby":"",false,false,1,1).withPower(reportedPower);
        display(next);
        if(!powerFeedback.isEmpty() && button==ConnectionButton.CONNECT)
            main.postDelayed(()->{if(shown && frame==next)standby("",button,waking()?powerFeedback:"");},3500L);
    }
    private void standbyPower(){
        // A second tap on the same icon during the off-to-wake transition belongs to the original press.
        if(lastPowerDevice.equals(selected) && SystemClock.uptimeMillis()-lastPowerPress
                <=android.view.ViewConfiguration.getDoubleTapTimeout())return;
        // A tap while the TV is waking asks again. It must not turn the TV back off.
        if(waking() || turningOff()){requestWake();return;}
        if(!selected.startsWith(SamsungTv.PREFIX) && reportedPower==PowerState.STANDBY
                && SystemClock.elapsedRealtime()-standbyReportAt < FRESH_STANDBY_MS && TvWake.configured(app,selected)){
            requestWake();
            return;
        }
        if(selected.startsWith(SamsungTv.PREFIX)){connectSamsung(true);return;}
        try{
            if(WebOsDevices.remoteApproved(app,selected) && WebOsDevices.record(app,selected).has("power")){
                run(POWER_OFF,null,false);
                return;
            }
        }catch(Exception unavailable){returnToRemote("Check TV access");return;}
        requestWake();
    }
    /** A TV that's off never answers. Wake it then instead of waiting for the connection to time out. */
    private void wakeIfSilent(LocalTvSocket wire){
        int generation=epoch;
        if(TvWake.configured(app,selected))main.postDelayed(()->{
            if(shown && epoch==generation && (active==wire || samsungSocket==wire) && !wire.reached())requestWake();
        },SILENT_MS);
    }
    private static boolean unreachable(Exception error){
        return error instanceof java.net.ConnectException || error instanceof java.net.SocketTimeoutException
                || error instanceof java.net.NoRouteToHostException;
    }
    private void requestWake(){
        if(TvWake.configured(app,selected))wakeTv();
        else{
            cancel();
            TvWake.Adapters saved=TvWake.cached(app,selected);
            if(saved.empty())wakeSetup("",this::returnToRemote);
            else chooseAddress(saved,this::returnToRemote,true);
        }
    }
    private void picker(){
        boolean keepTab=addingDevice;
        int face=frame.keys()[0];
        addingDevice=false;
        if((face==CONTROLS||face==NAV) && active==null && enabled()
                && (androidSocket!=null||samsungSocket!=null||keyRemote!=null||state!=null)){
            connected=selected;
            repeatOrigin=0;++visits;
        }else cancel();
        if(!keepTab){
            all=true;irTab=false;
            if(!selected.isEmpty())streaming=savedStreaming(selected);
            else if(paired(streaming).isEmpty() && !paired(!streaming).isEmpty())streaming=!streaming;
        }
        pairedList();
    }
    private boolean savedStreaming(String id){
        return TvRemoteDevices.device(id)!=null || TvSetup.Brand.saved(app,id) && TvSetup.Brand.of(id).streaming() || AdbMediaDevices.device(id)!=null;
    }
    /** A saved device whose remote connects like a streaming device's: those, and a Vizio TV. */
    private boolean savedKeyRemote(String id){return savedStreaming(id) || VizioTv.saved(app,id);}
    private void connectStreaming(){
        if(TvRemoteDevices.device(selected)==null)connectKeyRemote();else connectAndroidRemote();
    }
    /**
     * Android TV, Google TV, Fire TV, Roku and Apple TV are streaming devices, including TVs that run them. An ADB device is listed
     * unless it has a paired remote.
     */
    private List<String> paired(boolean streaming){
        if(streaming){
            List<String> ids=TvRemoteDevices.keys();
            for(TvSetup.Brand brand:TvSetup.Brand.values())if(brand.streaming())ids.addAll(brand.keys(app));
            if(!AdbMediaDevices.needsRepair())for(String id:AdbMediaDevices.keys())if(id.equals(RemoteMedia.remoteFor(app,id)))ids.add(id);
            return ids;
        }
        List<String> ids=WebOsDevices.keys(app);
        ids.addAll(SamsungTv.keys(app));
        ids.addAll(VizioTv.keys(app));
        return ids;
    }
    private void pairedList(){
        irOwner=null;
        addingDevice=false;
        actions.clear();
        int[] keys=new int[LENGTH];
        boolean tvTab=!all && !irTab && !streaming,boxTab=!all && !irTab && streaming,irs=!all && irTab;
        // The IR tab adds a remote while a blaster is plugged in; without one, its link shows the compatible blasters.
        boolean off=localVisit && !enabled();
        if(!off || all || irs)bind(keys,ADD,!irs?this::platforms:IrBlaster.get(app).present()?this::irAdd:this::irBlasters);
        // With no device chosen this is TV Remote's first page, and Back goes to Remote Controls.
        if(!connected.isEmpty())bind(keys,NAVIGATE,this::resumeConnected);
        else if(!selected.isEmpty())bind(keys,NAVIGATE,this::devices);
        if(!all)bind(keys,ALL,()->{all=true;irTab=false;pairedList();});
        if(!tvTab)bind(keys,TVS,()->{all=false;irTab=false;streaming=false;pairedList();});
        if(!boxTab)bind(keys,STREAMING,()->{all=false;irTab=false;streaming=true;pairedList();});
        if(!irs)bind(keys,IR_TAB,()->{all=false;irTab=true;pairedList();});
        if(off && (tvTab || boxTab)){
            keys[0]=PAIRED;
            bind(keys,NETWORK_ENABLE,this::enableNetworkTab);
            display(new Frame(keys,"Network media controls","","Off",new String[0],"","",false,false,1,1));
            return;
        }
        List<String> tvs=all || tvTab?paired(false):List.of(),boxes=all || boxTab?paired(true):List.of(),
                remotes=all || irs?irIds():List.of();
        // Device groups: the group menu replaces the title once a group exists and there's a device to show.
        List<DeviceGroups.Group> named=DeviceGroups.all(app);
        boolean any=!tvs.isEmpty() || !boxes.isEmpty() || !remotes.isEmpty();
        String view=named.isEmpty()?DeviceGroups.ALL:DeviceGroups.view(app,DeviceGroups.REMOTES);
        if(!named.isEmpty() && any)bind(keys,GROUP,this::groupMenu);
        List<String> shownTvs=filter(tvs,view),shownBoxes=filter(boxes,view),shownRemotes=filter(remotes,view);
        // All groups: sorted under group headings once a device is in a group. Otherwise All splits its list by kind
        // when it has more than one kind.
        boolean byGroup=!named.isEmpty() && DeviceGroups.ALL.equals(view) && anyGrouped(named,tvs,boxes,remotes);
        boolean groups=!byGroup && all && (shownTvs.isEmpty()?0:1)+(shownBoxes.isEmpty()?0:1)+(shownRemotes.isEmpty()?0:1)>1;
        List<Item> items=new ArrayList<>();
        List<String> ids=new ArrayList<>();
        if(byGroup){
            List<String> groupIds=new ArrayList<>();
            for(DeviceGroups.Group g:named)groupIds.add(g.id());
            groupIds.add(DeviceGroups.NONE);
            for(String g:groupIds){
                List<String> in=new ArrayList<>(filter(tvs,g));in.addAll(filter(boxes,g));in.addAll(filter(remotes,g));
                if(in.isEmpty())continue;
                items.add(header(DeviceGroups.name(app,g)));ids.add("");
                boolean kinds=all;
                for(String id:in){items.add(irSaved(id)?irItem(id,kinds):pairedItem(id,kinds));ids.add(id);}
            }
        }else{
            if(groups && !shownTvs.isEmpty()){items.add(header(TVS_HEADER));ids.add("");}
            for(String id:shownTvs){items.add(pairedItem(id,groups));ids.add(id);}
            if(groups && !shownBoxes.isEmpty()){items.add(header(STREAMING_HEADER));ids.add("");}
            for(String id:shownBoxes){items.add(pairedItem(id,groups));ids.add(id);}
            if(groups && !shownRemotes.isEmpty()){items.add(header(IR_HEADER));ids.add("");}
            for(String id:shownRemotes){items.add(irItem(id,groups));ids.add(id);}
        }
        if(keys[GROUP]!=0 && items.isEmpty()){
            // A group with none of this tab's devices: the menu stays, with how to move one in (on the IR tab without
            // a blaster, what it needs, as its link opens the compatible blasters).
            scrollingList(keys,PAIRED,DeviceGroups.name(app,view),items,irs && !IrBlaster.get(app).present()?IrBlaster.NEEDS:GROUP_EMPTY,-1,0);
            return;
        }
        int selectedRow=selected.isEmpty()?-1:ids.indexOf(selected);
        String kind=all?"devices":streaming?"streaming devices":"TVs";
        if(irs && remotes.isEmpty())scrollingList(keys,PAIRED,"No IR remotes yet",items,
                IrBlaster.get(app).present()?TvDevicePickerFace.ADD_IR:IrBlaster.NEEDS,-1,0);
        else if(irs)scrollingList(keys,PAIRED,keys[GROUP]!=0?DeviceGroups.name(app,view):"IR remotes",items,IrBlaster.get(app).present()
                ?"Tap to open · Hold for options":IrBlaster.get(app).status(),selectedRow,DeviceListScroll.rowTop(Math.max(0,selectedRow)));
        else if(items.isEmpty())scrollingList(keys,PAIRED,"No paired "+kind,items,
                all?TvDevicePickerFace.PAIR_DEVICE:streaming?TvDevicePickerFace.PAIR_STREAMING:TvDevicePickerFace.PAIR_TV,-1,0);
        else scrollingList(keys,PAIRED,keys[GROUP]!=0?DeviceGroups.name(app,view):"Paired "+kind,items,off?(remotes.isEmpty()?"Choose a network device":"Tap an IR remote to open it"):"Tap to connect · Hold for options",
                selectedRow,DeviceListScroll.rowTop(Math.max(0,selectedRow)));
    }
    static final String TVS_HEADER="TVs",STREAMING_HEADER="Streaming devices",IR_HEADER="IR remotes";
    static final String GROUP_EMPTY="Nothing here yet · Hold a device to move it";

    // ----- Device groups (shared with Bluetooth Input) -----

    private List<String> filter(List<String> ids,String view){
        if(DeviceGroups.ALL.equals(view))return ids;
        List<String> out=new ArrayList<>();
        for(String id:ids)if(DeviceGroups.shows(app,view,id))out.add(id);
        return out;
    }
    private boolean anyGrouped(List<DeviceGroups.Group> named,List<String> tvs,List<String> boxes,List<String> remotes){
        for(List<String> l:List.of(tvs,boxes,remotes))for(String id:l)if(!DeviceGroups.groupOf(app,id).isEmpty())return true;
        return false;
    }
    private List<String> allDeviceIds(){
        List<String> ids=new ArrayList<>(paired(false));ids.addAll(paired(true));ids.addAll(irIds());
        return ids;
    }
    /** Which group Paired devices shows: All groups, each group, No group. Hold a group to rename or delete it. */
    private void groupMenu(){
        cancel();
        actions.clear();
        int[] keys=new int[LENGTH];
        bind(keys,NAVIGATE,this::pairedList);
        List<String> ids=allDeviceIds();
        String view=DeviceGroups.view(app,DeviceGroups.REMOTES);
        List<Item> items=new ArrayList<>();
        List<String> values=new ArrayList<>();
        items.add(new Item(DeviceGroups.ALL_NAME,()->showGroup(DeviceGroups.ALL)));values.add(DeviceGroups.ALL);
        for(DeviceGroups.Group g:DeviceGroups.all(app)){
            items.add(new Item(g.name()+" · "+DeviceGroups.count(app,g.id(),ids),()->showGroup(g.id()),()->groupOptions(g.id())));
            values.add(g.id());
        }
        items.add(new Item(DeviceGroups.NONE_NAME+" · "+DeviceGroups.count(app,DeviceGroups.NONE,ids),()->showGroup(DeviceGroups.NONE)));
        values.add(DeviceGroups.NONE);
        boolean room=DeviceGroups.all(app).size()<DeviceGroups.MAX_GROUPS;
        raisedList(keys,"Groups","Tap to show a group · Hold to rename or delete",items,values.indexOf(view),
                room?"New group":"",false,()->newGroup(this::groupMenu,g->groupMenu()));
    }
    private void showGroup(String view){
        DeviceGroups.setView(app,DeviceGroups.REMOTES,view);
        pairedList();
    }
    private void groupOptions(String id){
        cancel();
        DeviceGroups.Group g=DeviceGroups.find(app,id);
        if(g==null){groupMenu();return;}
        list(g.name(),List.of(
                new Item("Rename group",()->nameEntry("Rename group",g.name(),0,false,"",name->{
                    if(!DeviceGroups.rename(app,id,name)){groupNameProblem(DeviceGroups.problem(app,name,id),()->groupOptions(id));return;}
                    groupMenu();
                },()->groupOptions(id),DeviceGroups.MAX_NAME)),
                new Item("Delete group",()->list("Delete "+g.name()+"?",List.of(
                        new Item("Delete",()->{DeviceGroups.delete(app,id);groupMenu();}),
                        new Item("Cancel",()->groupOptions(id))),"Its devices stay, in no group",()->groupOptions(id)))),
                "Hold a group to see this again",this::groupMenu);
    }
    /** Types a new group's name; {@code made} gets it. */
    private void newGroup(Runnable back,java.util.function.Consumer<DeviceGroups.Group> made){
        cancel();
        nameEntry("New group","",0,true,"",name->{
            DeviceGroups.Group g=DeviceGroups.add(app,name);
            if(g==null){
                String why=DeviceGroups.all(app).size()>=DeviceGroups.MAX_GROUPS?"Up to "+DeviceGroups.MAX_GROUPS+" groups"
                        :DeviceGroups.problem(app,name,"");
                groupNameProblem(why,back);
                return;
            }
            made.accept(g);
        },back,DeviceGroups.MAX_NAME);
    }
    private void groupNameProblem(String why,Runnable back){
        guide("Group",new String[]{"Couldn't save",why.isEmpty()?"Try another name":why,""},"OK",back,back);
    }
    /** Moves a device to a group (or none), from its hold menu. */
    private void deviceGroup(String id,String name,Runnable back){
        cancel();
        String current=DeviceGroups.groupOf(app,id);
        List<Item> items=new ArrayList<>();
        items.add(new Item(DeviceListScroll.check(current.isEmpty())+DeviceGroups.NONE_NAME,()->{DeviceGroups.setGroup(app,id,"");back.run();}));
        for(DeviceGroups.Group g:DeviceGroups.all(app))
            items.add(new Item(DeviceListScroll.check(g.id().equals(current))+g.name(),()->{DeviceGroups.setGroup(app,id,g.id());back.run();}));
        int[] keys=new int[LENGTH];
        actions.clear();
        bind(keys,NAVIGATE,back);
        boolean room=DeviceGroups.all(app).size()<DeviceGroups.MAX_GROUPS;
        raisedList(keys,"Group",name,items,-1,room?"New group":"",false,
                ()->newGroup(()->deviceGroup(id,name,back),g->{DeviceGroups.setGroup(app,id,g.id());back.run();}));
    }
    /** A device's hold-menu row: its group, which opens the choice. */
    private Item groupRow(String id,String name,Runnable back){
        String g=DeviceGroups.groupOf(app,id);
        return new Item("Group: "+(g.isEmpty()?"None":DeviceGroups.name(app,g))+" ›",()->deviceGroup(id,name,back));
    }

    // ----- IR remotes: learned codes sent through a USB IR blaster or IR hub -----

    /** Which Paired devices tab is open: IR (when not All). */
    private boolean irTab;
    private IrSession irSession;
    private String irSessionId="";
    /** TV-style IR remotes: 0 TV Remote, 1 Navigate, 2 Media, 3 the 123 keypad. An AC: 0 its page, 4 More. */
    private int irPage;
    private String irTyped="";
    /** The lift and lost-touch tokens stay the same across redraws, so a hold always ends. */
    private final int irReleaseToken=IDS.getAndUpdate(n->n>=MAX_TOKEN-1?MIN_TOKEN:n+1),
            irCancelToken=IDS.getAndUpdate(n->n>=MAX_TOKEN-1?MIN_TOKEN:n+1);
    // Rebind a test page if the USB or hub route changes. Never redirect a test already in progress.
    private Runnable irTestRefresh;
    private final IrBlaster.Listener irListener=()->{
        if(!shown)return;
        if(irTestRefresh!=null)irTestRefresh.run();
        else if(frame.ir()!=null)irShow();
        else if(frame.keys()[0]==PAIRED)pairedList();
        else if(IR_HUB.equals(frame.title())&&!this.irHubPairing)irHub();
    };
    private boolean irSaved(String id){return IrRemotes.isId(id) && IrRemotes.find(app,id)!=null;}
    private List<String> irIds(){
        List<String> ids=new ArrayList<>();
        for(IrRemotes.Remote r:IrRemotes.all(app))ids.add(r.id);
        return ids;
    }
    private Item irItem(String id,boolean kind){
        IrRemotes.Remote r=IrRemotes.find(app,id);
        if(r==null)return new Item("IR remote",null);
        int learned=r.learned();
        String count=learned==0?"No buttons learned":learned==1?"1 button":learned+" buttons";
        String detail=(kind?"IR "+r.kind.label:r.kind.label)+" · "+count;
        return new Item(r.name,()->open(id),()->{cancel();selected=id;irManage("");},detail);
    }
    private IrSession ir(){
        if(irSession==null || !irSessionId.equals(selected)){
            if(irSession!=null)irSession.stop();
            irSessionId=selected;
            String id=selected;
            irSession=new IrSession(new IrSession.Host(){
                @Override public IrRemotes.Remote remote(){return IrRemotes.find(app,id);}
                @Override public boolean save(IrRemotes.Remote expected,String key,IrCapture capture){
                    return id.equals(selected) && id.equals(expected.id) && IrRemotes.saveCapture(app,expected,key,capture);
                }
                @Override public void holdFeedback(){HapticEngine.perform(app,HapticEngine.HOLD);}
                @Override public void send(IrCapture capture){IrBlaster.get(app).send(capture,irVia(id));}
                @Override public void review(IrRemotes.Remote expected,String key,IrCapture capture,boolean suspect,
                        java.util.function.Consumer<IrCapture> decision){
                    irReview(expected,key,capture,suspect,decision);
                }
                @Override public void learn(IrBlaster.LearnResult result){IrBlaster.get(app).learn(result,irVia(id));}
                @Override public void cancelLearn(){IrBlaster.get(app).cancelLearn();}
                @Override public boolean blasterReady(){return IrBlaster.get(app).ready(irVia(id));}
                @Override public String blasterStatus(){return IrBlaster.get(app).status(irVia(id));}
                @Override public void redraw(){if(shown && id.equals(selected) && frame.ir()!=null)irShow();}
                @Override public void postDelayed(Runnable r,long ms){main.postDelayed(r,ms);}
                @Override public void cancel(Runnable r){main.removeCallbacks(r);}
                @Override public long now(){return SystemClock.elapsedRealtime();}
                @Override public AcCodes.State loadAc(){return IrRemotes.loadAc(app,id);}
                @Override public void saveAc(AcCodes.State state){IrRemotes.saveAc(app,id,state);}
                @Override public void sent(String key){IrRemotes.noteSent(app,IrRemotes.find(app,id),key);}
                @Override public String lastSent(){return IrRemotes.lastSent(app,id);}
                @Override public int hubLink(){return IrBlaster.get(app).hubLink(irVia(id));}
            });
        }
        return irSession;
    }
    /** The hub is being kept connected for the remote on screen. */
    private boolean irKeeping;
    /** Keeps the IR hub connected while a remote that sends through it is on screen, and lets it go after. */
    private void irKeepHub(boolean on){
        if(on==irKeeping)return;
        irKeeping=on;
        IrBlaster.get(app).keepHub(on);
    }
    /** The remote's Send through choice (Automatic when it's gone). */
    private int irVia(String id){
        IrRemotes.Remote r=IrRemotes.find(app,id);
        return r==null?IrBlaster.VIA_AUTO:r.via;
    }
    /** Opens the selected IR remote on its first page. */
    private void irOpen(){irOpen(0);}
    private void irOpen(int page){
        cancel();
        addingDevice=false;mediaSetup=false;
        IrRemotes.setLastUsed(app,selected);
        VoiceTv.remember(app,selected);
        irPage=page;irTyped="";
        IrBlaster.get(app).connect(irVia(selected));
        irShow();
    }
    private void irShow(){
        IrRemotes.Remote r=IrRemotes.find(app,selected);
        if(r==null){selected="";pairedList();return;}
        IrSession s=ir();
        IrFace.View v=s.view();
        if(r.kind==IrRemotes.Kind.AC){irAcPage(r,s,v,irPage==4);return;}
        if(r.kind==IrRemotes.Kind.FAN || r.kind==IrRemotes.Kind.LIGHT){irPanelPage(r,s,v);return;}
        if(!r.kind.tvPages()){irFacePage(r,s,v);return;}
        switch(irPage){
            case 1 -> irNav(r,s,v);
            case 2 -> irMedia(r,s,v);
            case 3 -> irKeypad(r,s,v);
            default -> irControls(r,s,v);
        }
    }
    private void irPage(int page){irPage=page;irTyped="";irShow();}
    /** The light's pages after its main page: Colors, Effects and My colors. */
    static final int IR_COLORS_PAGE=5,IR_EFFECTS_PAGE=6,IR_MINE_PAGE=7;
    /**
     * A fan or light: every button its Buttons list has is bound (an unlearned one says so when tapped), so the helper
     * reads the layout from the keys. A light's page links open its Colors, Effects and My colors pages.
     */
    private void irPanelPage(IrRemotes.Remote r,IrSession s,IrFace.View v){
        actions.clear();
        int mode;
        if(r.kind==IrRemotes.Kind.FAN){irPage=0;mode=IR_FAN;}
        else if(IrPanels.lightMain(r)==IR_LIGHT_WHEEL){irPage=0;mode=IR_LIGHT_WHEEL;}
        else mode=switch(irPage){
            case IR_COLORS_PAGE -> IR_LIGHT_COLORS;
            case IR_EFFECTS_PAGE -> IR_LIGHT_EFFECTS;
            case IR_MINE_PAGE -> IR_LIGHT_MINE;
            default -> IR_LIGHT;
        };
        int[] keys=new int[LENGTH];keys[0]=mode;
        irCommon(keys,s,!IrPanels.subPage(mode));
        for(IrPanels.Spot spot:IrPanels.spots(mode,r)){
            String key=spot.key();
            Runnable press=switch(key){
                case IrPanels.COLORS_PAGE -> ()->irPage(IR_COLORS_PAGE);
                case IrPanels.EFFECTS_PAGE -> ()->irPage(IR_EFFECTS_PAGE);
                case IrPanels.MINE_PAGE -> ()->irPage(IR_MINE_PAGE);
                default -> ()->s.down(key);
            };
            bind(keys,spot.slot(),press);
        }
        if(mode==IR_LIGHT_MINE)bind(keys,NAVIGATE,()->irPage(IR_COLORS_PAGE));
        else if(IrPanels.subPage(mode))bind(keys,NAVIGATE,()->irPage(0));
        display(new Frame(keys,r.kind.label,r.name,"",new String[0],"","",false,false,1,1).withIr(v));
    }
    /** The dropdown, the Learn link and the touch-end tokens every IR page has. */
    private void irCommon(int[] keys,IrSession s){irCommon(keys,s,true);}
    private void irCommon(int[] keys,IrSession s,boolean dropdown){
        if(dropdown)bind(keys,DEVICE,this::picker);
        bind(keys,IR_LINK,()->{if(s.learning())s.link();else irLearnMenu(IrRemotes.find(app,selected));});
        keys[IR_RELEASE]=irReleaseToken;actions.put(irReleaseToken,s::release);
        keys[IR_CANCEL]=irCancelToken;actions.put(irCancelToken,s::cancelHold);
    }
    /** Binds a TV-style page's buttons: all of them while learning, else the learned ones. */
    private void irButtons(int[] keys,IrRemotes.Remote r,IrSession s,boolean learning){
        List<String> allowed=IrRemotes.buttons(r.kind);
        for(IrFace.Button b:IrFace.tvLayout(keys[0])){
            String key=b.key();
            int slot=IrFace.tvSlot(keys[0],key);
            if(slot>0 && allowed.contains(key) && (learning || r.has(key)))bind(keys,slot,()->s.down(key));
        }
    }
    private void irControls(IrRemotes.Remote r,IrSession s,IrFace.View v){
        actions.clear();
        int[] keys=new int[LENGTH];keys[0]=CONTROLS;
        irCommon(keys,s);
        irButtons(keys,r,s,v.learning());
        List<String> b=IrRemotes.buttons(r.kind);
        if(b.contains(IrRemotes.UP))bind(keys,NAVIGATE,()->irPage(1));
        if(b.contains(IrRemotes.digit(1)) && (v.learning() || irAnyDigit(r)))bind(keys,NUMBERS,()->irPage(3));
        if(b.contains(IrRemotes.PLAY))bind(keys,MEDIA,()->irPage(2));
        String input,hint;
        if(v.learning()){input="Dashed: not learned";hint="Green dot: learned";}
        else if(!v.note().isEmpty()){input="";hint=v.note();}
        else if(v.hub()!=IrFace.HUB_NONE){input=IrFace.hubLine(v.hub());hint="";}  // Drawn with its dot (RemoteFace)
        else{input="IR remote";hint="Point the blaster at the TV";}
        display(new Frame(keys,"Remotes",r.name,hint,new String[0],"",input,false,false,1,1).withIr(v));
    }
    private static boolean irAnyDigit(IrRemotes.Remote r){
        for(int d=0;d<=9;d++)if(r.has(IrRemotes.digit(d)))return true;
        return false;
    }
    private void irNav(IrRemotes.Remote r,IrSession s,IrFace.View v){
        actions.clear();
        int[] keys=new int[LENGTH];keys[0]=NAV;
        irCommon(keys,s);
        irButtons(keys,r,s,v.learning());
        bind(keys,NAVIGATE,()->irPage(0));
        if(IrRemotes.buttons(r.kind).contains(IrRemotes.PLAY))bind(keys,MEDIA,()->irPage(2));
        display(new Frame(keys,"Navigation",r.name,"",new String[0],"","",false,false,1,1).withIr(v));
    }
    private void irMedia(IrRemotes.Remote r,IrSession s,IrFace.View v){
        actions.clear();
        int[] keys=new int[LENGTH];keys[0]=IR_MEDIA;
        irCommon(keys,s);
        for(int slot=2;slot<=7;slot++){
            String key=IrFace.key(IR_MEDIA,slot);
            if(key!=null && (v.learning() || r.has(key)))bind(keys,slot,()->s.down(key));
        }
        bind(keys,NAVIGATE,()->irPage(0));
        display(new Frame(keys,"Media controls",r.name,"",new String[0],"","",false,false,1,1).withIr(v));
    }
    /** The 123 keypad: learning, each key learns its digit; else digits type a channel and Watch sends them. */
    private void irKeypad(IrRemotes.Remote r,IrSession s,IrFace.View v){
        actions.clear();
        int[] keys=new int[LENGTH];keys[0]=NAME_ENTRY;
        boolean learning=v.learning();
        String[] labels={learning?"Done":"Watch","1","2","3","4","5","6","7","8","9","-","0","⌫"};
        for(int slot=1;slot<=11;slot++){
            String key=slot<=9?IrRemotes.digit(slot):slot==10?IrRemotes.DASH:IrRemotes.digit(0);
            String label=labels[slot];
            if(learning)bind(keys,slot,()->s.down(key));
            else if(r.has(key) && irTyped.length()<8)bind(keys,slot,()->{irTyped+=label;irShow();});
        }
        if(!learning && !irTyped.isEmpty())bind(keys,12,()->{irTyped=irTyped.substring(0,irTyped.length()-1);irShow();});
        if(learning)bind(keys,SUBMIT,s::link);
        else if(!irTyped.isEmpty())bind(keys,SUBMIT,()->irWatch(r,irTyped));
        bind(keys,NAVIGATE,()->irPage(0));
        Frame next=learning?new Frame(keys,"Learning",v.line1(),v.line2(),labels,"","",false,false,1,1)
                :new Frame(keys,r.name,irTyped,"",labels,"","",false,false,1,1);
        display(next.withIr(v));
    }
    /** Sends a typed channel's digits one after another. */
    private void irWatch(IrRemotes.Remote r,String typed){
        IrBlaster blaster=IrBlaster.get(app);
        for(int i=0;i<typed.length();i++){
            char c=typed.charAt(i);
            IrCapture code=r.signal(c=='-'?IrRemotes.DASH:IrRemotes.digit(c-'0'));
            if(code!=null)main.postDelayed(()->blaster.send(code,r.via),i*IR_DIGIT_GAP_MS);
        }
        irTyped="";
        irShow();
    }
    static final long IR_DIGIT_GAP_MS=350;
    private void irFacePage(IrRemotes.Remote r,IrSession s,IrFace.View v){
        actions.clear();
        int mode=IrFace.mode(r.kind);
        int[] keys=new int[LENGTH];keys[0]=mode;
        irCommon(keys,s);
        List<String> allowed=IrRemotes.buttons(r.kind);
        for(int slot=2;slot<=13;slot++){
            String key=IrFace.key(mode,slot);
            if(key==null)continue;
            if(key.startsWith("@") || allowed.contains(key) && (v.learning() || r.has(key)))bind(keys,slot,()->s.down(key));
        }
        display(new Frame(keys,r.kind.label,r.name,"",new String[0],"","",false,false,1,1).withIr(v));
    }
    /**
     * An AC: the display, Temp, Power, Mode, Fan speed and its own buttons, or More. Every button that's drawn is bound (a
     * button that can't act yet says why), so the page's layout can be read from its keys.
     */
    private void irAcPage(IrRemotes.Remote r,IrSession s,IrFace.View v,boolean more){
        actions.clear();
        int[] keys=new int[LENGTH];keys[0]=more?IR_AC_MORE:IR_AC;
        irCommon(keys,s);
        boolean learning=v.learning();
        if(!more){
            bind(keys,IrFace.AC_DOWN,()->s.down(IrFace.AC_MINUS));
            bind(keys,IrFace.AC_UP,()->s.down(IrFace.AC_PLUS));
            bind(keys,IrFace.AC_MODE_SLOT,()->s.down(IrFace.AC_MODE));
            bind(keys,IrFace.AC_FAN_SLOT,()->s.down(IrFace.AC_FAN));
            bind(keys,IrFace.AC_POWER,()->s.down(IrRemotes.POWER));
            List<String> main=IrFace.acMain(r);
            for(int i=0;i<main.size();i++){String key=main.get(i);bind(keys,IrFace.AC_EXTRA+i,()->s.down(key));}
            if(IrFace.acHasMore(r))bind(keys,IrFace.AC_MORE_SLOT,()->irPage(4));
            if(learning)bind(keys,IrFace.AC_PANEL_SLOT,()->s.down(IrFace.AC_PANEL));
        }else{
            List<String> list=IrFace.acMore(r);
            for(int i=0;i<list.size() && IrFace.AC_MORE_FIRST+i<=IrFace.AC_MORE_LAST;i++){
                String key=list.get(i);bind(keys,IrFace.AC_MORE_FIRST+i,()->s.down(key));
            }
            bind(keys,NAVIGATE,()->irPage(0));
        }
        display(new Frame(keys,r.kind.label,r.name,"",new String[0],"","",false,false,1,1).withIr(v));
    }
    /** An AC's modes, ticked when it has them: Mode skips the others. At least one stays. */
    private void irAcModes(){
        cancel();
        String id=selected;
        IrRemotes.Remote r=IrRemotes.find(app,id);
        if(r==null){pairedList();return;}
        List<Item> rows=new ArrayList<>();
        for(int i=0;i<AcCodes.MODES.length;i++){
            int bit=1<<i;
            boolean on=(r.acModes&bit)!=0;
            rows.add(new Item(DeviceListScroll.check(on)+AcCodes.MODE_NAMES[i],()->{
                IrRemotes.update(app,id,x->{int next=x.acModes^bit;if((next&IrRemotes.AC_ALL_MODES)!=0)x.acModes=next;});
                irAcModes();
            }));
        }
        list("Modes your AC has",rows,"Mode skips the ones you turn off",()->irManage(""));
    }
    /** An AC's other buttons, ticked when it has them: unticked ones leave its page. */
    private void irAcButtons(){
        cancel();
        String id=selected;
        IrRemotes.Remote r=IrRemotes.find(app,id);
        if(r==null){pairedList();return;}
        int mask=r.acExtrasMask();
        List<Item> rows=new ArrayList<>();
        for(int i=0;i<IrRemotes.AC_EXTRAS.length;i++){
            int bit=1<<i;
            rows.add(new Item(DeviceListScroll.check((mask&bit)!=0)+IrRemotes.AC_EXTRA_NAMES[i],()->{
                IrRemotes.update(app,id,x->x.acExtras=x.acExtrasMask()^bit);
                irAcButtons();
            }));
        }
        list("Buttons your AC has",rows,"Unticked buttons leave the AC page",()->irManage(""));
    }
    /** A fan's buttons, ticked when it has them: unticked ones leave its page. A change that doesn't fit is refused. */
    private void irFanButtons(String hint){
        cancel();
        String id=selected;
        IrRemotes.Remote r=IrRemotes.find(app,id);
        if(r==null){pairedList();return;}
        int mask=r.fanMask();
        boolean ceiling=(mask&IrRemotes.F_SPEEDS)!=0;
        int[] bits={IrRemotes.F_POWER,IrRemotes.F_SPEEDS,IrRemotes.F_STEPS,IrRemotes.F_LIGHT,IrRemotes.F_DIM,
                IrRemotes.F_TIMERS,IrRemotes.F_OSCILLATE,IrRemotes.F_MODE,IrRemotes.F_TIMER};
        String[] names={ceiling?"Off":"Power","Speeds: Low, Med, High","Slower and Faster","Light","Light dimmer",
                "Timer 1h, 2h, 4h, 8h","Oscillate","Mode","Timer (one button)"};
        List<Item> rows=new ArrayList<>();
        for(int i=0;i<bits.length;i++){
            int bit=bits[i];
            rows.add(new Item(DeviceListScroll.check((mask&bit)!=0)+names[i],()->{
                int next=mask^bit;
                if((next&IrRemotes.FAN_ALL)==0){irFanButtons("Keep at least one button");return;}
                if(!IrPanels.fanFits(next)){irFanButtons("No room on the fan page · untick another first");return;}
                IrRemotes.update(app,id,x->x.fanButtons=next);
                irFanButtons("");
            }));
        }
        list("Buttons your fan has",rows,hint.isEmpty()?"Unticked buttons leave the fan page":hint,()->irManage(""));
    }
    /** A light's layout, power buttons, colors and pages: unticked ones leave its pages. */
    private void irLightButtons(String hint){
        cancel();
        String id=selected;
        IrRemotes.Remote r=IrRemotes.find(app,id);
        if(r==null){pairedList();return;}
        int mask=r.lightMask(),colors=r.colorCount();
        boolean wheel=(mask&IrRemotes.L_WHEEL)!=0;
        List<Item> rows=new ArrayList<>();
        rows.add(new Item("Layout: "+(wheel?"Mode and Speed":"Color buttons"),()->{
            // Back to color buttons from Mode and Speed (which has none): all 20 colors, as a new color light.
            IrRemotes.update(app,id,x->{x.lightButtons=mask^IrRemotes.L_WHEEL;x.lightColors=wheel&&colors==0?IrRemotes.COLOR_COUNT:colors;});
            irPage=0;
            irLightButtons(wheel?"Colors, effects and brightness":"Mode, Speed and scenes");
        }));
        rows.add(new Item("Power: "+((mask&IrRemotes.L_ON_OFF)!=0?"On and Off":"One button"),()->{
            IrRemotes.update(app,id,x->{x.lightButtons=mask^IrRemotes.L_ON_OFF;x.lightColors=colors;});
            irLightButtons((mask&IrRemotes.L_ON_OFF)!=0?"One button turns it on and off":"Separate On and Off buttons");
        }));
        rows.add(lightCheck(id,mask,colors,IrRemotes.L_DIM,"Brighter and Dimmer"));
        if(wheel){
            rows.add(lightCheck(id,mask,colors,IrRemotes.L_SCENES,"Scenes 1–8"));
        }else{
            rows.add(new Item("Colors: "+(colors==0?"None":colors),()->{
                int at=0;
                for(int i=0;i<IrRemotes.COLOR_CHOICES.length;i++)if(IrRemotes.COLOR_CHOICES[i]==colors)at=i;
                int next=IrRemotes.COLOR_CHOICES[(at+1)%IrRemotes.COLOR_CHOICES.length];
                IrRemotes.update(app,id,x->{x.lightButtons=mask;x.lightColors=next;});
                irLightButtons(next==0?"No color buttons":next+" color buttons, as on your remote");
            }));
            rows.add(lightCheck(id,mask,colors,IrRemotes.L_EFFECTS,"Effects"));
            rows.add(lightCheck(id,mask,colors,IrRemotes.L_SPEED,"Speed and Pause"));
            rows.add(lightCheck(id,mask,colors,IrRemotes.L_MINE,"My colors"));
        }
        list("Buttons your light has",rows,hint.isEmpty()?"Unticked buttons leave the light page":hint,()->irManage(""));
    }
    private Item lightCheck(String id,int mask,int colors,int bit,String name){
        return new Item(DeviceListScroll.check((mask&bit)!=0)+name,()->{
            IrRemotes.update(app,id,x->{x.lightButtons=mask^bit;x.lightColors=colors;});
            irLightButtons("");
        });
    }
    /** Which USB IR blasters work: the tested one, and others from its maker (untested). */
    private void irBlasters(){
        cancel();
        actions.clear();
        Runnable back=()->{all=false;irTab=true;pairedList();};
        // The bottom button pairs the hub; the chevron goes back to the IR tab.
        guide(TvDevicePickerFace.IR_BLASTERS,new String[]{
                "Tested",IrBlaster.TESTED,"Plug it into the Pod's USB-C port.",
                "May work","Other "+IrBlaster.FAMILY+" IR blasters","of the same family. Not tested yet.",
                "Bluetooth hub",IrHub.MODEL,"Pair it with the button below."
        },"Pair IR hub",this::irHub,back);
    }
    /** A page of up to three headed text sections and one button (the bottom button runs press, the chevron back). */
    private void guide(String title,String[] rows,String button,Runnable press,Runnable back){
        int[] keys=new int[LENGTH];keys[0]=GUIDE;
        bind(keys,DEVICE,press);bind(keys,NAVIGATE,back);
        display(new Frame(keys,title,label(),"",rows,"",button,false,false,1,1));
    }
    static final String IR_HUB="IR hub";
    /** A hub pairing is running: its own page shows until it answers. */
    private boolean irHubPairing;
    /**
     * The AnyMote Home IR hub: pair it (its pair button, then Pair within a minute), see it, or forget it. Opened from
     * Choose a template, where its back returns.
     */
    private void irHub(){
        cancel();
        IrHub hub=IrBlaster.get(app).hub();
        Runnable back=()->{all=false;irTab=true;irAdd();};
        if(!hub.paired()){
            guide(IR_HUB,new String[]{
                    "Pair it","Press the hub's pair button,","then tap Pair within a minute.",
                    "Keep it close","Within a few meters of the Pod","while it pairs.",
                    "Works with","Remotes learned on the hub","or on a USB IR blaster."
            },"Pair",this::irHubPair,back);
            return;
        }
        hub.connect();
        String battery=hub.battery()<0?"":" · Battery "+hub.battery()+"%";
        String state=hub.state()==IrHub.State.READY?"Connected"+battery
                :hub.state()==IrHub.State.IDLE?"Not connected · connects when a remote uses it":hub.status();
        addingDevice=true;  // No device selector over the hub's own page
        list(IR_HUB,List.of(new Item("Pair again",this::irHubPair),
                new Item("Forget hub",()->list("Forget "+hub.name()+"?",List.of(
                        new Item("Forget",()->{hub.forget();back.run();}),new Item("Cancel",this::irHub)),
                        "Learned remotes stay",this::irHub))),
                state.isEmpty()?hub.name():state,back);
    }
    private void irHubPair(){
        cancel();
        IrHub hub=IrBlaster.get(app).hub();
        irHubPairing=true;
        Runnable stop=()->{irHubPairing=false;hub.cancelPair();irHub();};
        guide(IR_HUB,new String[]{"Looking for the hub","Keep it close to the Pod.","This takes up to 15 seconds."},
                "Cancel",stop,stop);
        PrivilegeBridge bridge=PrivilegeBridge.get(app);
        IrHub.PairResult done=(paired,line)->{
            if(!irHubPairing||!shown)return;
            irHubPairing=false;
            if(paired)guide(IR_HUB,new String[]{"Paired",line,"Learn buttons on any IR remote."},"Done",this::irHub,this::irHub);
            else guide(IR_HUB,new String[]{"Not paired",line,line.startsWith("No IR hub")?"Press its pair button, then try again."
                    :line.startsWith("Couldn't connect")?"Keep it close to the Pod and try again.":""},"Try again",this::irHubPair,this::irHub);
        };
        // Bluetooth scan permission (Nearby devices): through Shizuku or Root when it isn't granted yet.
        if(app.checkSelfPermission(ToolkitPermissionSwitches.SCAN)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
            bridge.setToolkitRuntimePermission(ToolkitPermissionSwitches.NEARBY,true,ok->hub.pair(done));
        else hub.pair(done);
    }    /** Templates for a new IR remote; then its name, then learning. */
    private void irAdd(){
        addingDevice=true;cancel();
        List<Item> items=new ArrayList<>();
        for(IrRemotes.Kind kind:IrRemotes.Kind.values())
            items.add(new Item(kind.label,()->{
                if(kind==IrRemotes.Kind.FAN || kind==IrRemotes.Kind.LIGHT)irStyle(kind);
                else irName(kind,kind.label,-1);
            }));
        actions.clear();
        int[] keys=new int[LENGTH];
        bind(keys,NAVIGATE,this::pairedList);
        // The IR hub is offered here, where buttons are about to be learned: Pair, or its own page once paired.
        IrBlaster blaster=IrBlaster.get(app);
        raisedList(keys,"Choose a template",items,blaster.hubPaired()?IR_HUB+" · "+blaster.hub().name():"Pair an IR hub",
                blaster.hubPaired(),this::irHub);
    }
    /** A fan or light: which kind, so its page starts with the buttons that kind's remote has. */
    private void irStyle(IrRemotes.Kind kind){
        cancel();
        List<Item> rows=new ArrayList<>();
        if(kind==IrRemotes.Kind.FAN){
            rows.add(new Item("Ceiling fan",()->irName(kind,"Ceiling fan",IrRemotes.FAN_CEILING),null,"Off, Low, Med, High, Light, Timer"));
            rows.add(new Item("Tower or desk fan",()->irName(kind,"Fan",IrRemotes.FAN_TOWER),null,"Power, Slower, Faster, Oscillate, Timer"));
        }else{
            rows.add(new Item("Color light",()->irName(kind,"Light",IrRemotes.LIGHT_COLOR),null,"Color buttons, effects and brightness"));
            rows.add(new Item("Mode and Speed light",()->irName(kind,"Light",IrRemotes.LIGHT_WHEEL),null,"Mode, Speed and scenes"));
        }
        list(kind==IrRemotes.Kind.FAN?"Which fan?":"Which light?",rows,"You can change its buttons later",this::irAdd);
    }
    /** Names a new remote, adds it with its kind's buttons and starts learning. */
    private void irName(IrRemotes.Kind kind,String suggested,int buttons){
        nameEntry("Name this remote",suggested,0,false,"Then learn its buttons",name->{
            IrRemotes.Remote r=IrRemotes.add(app,name,kind);
            if(r==null){list("IR remotes",List.of(),"Up to "+IrRemotes.MAX_REMOTES+" IR remotes",this::pairedList);return;}
            if(buttons>=0)IrRemotes.update(app,r.id,x->{
                if(kind==IrRemotes.Kind.FAN)x.fanButtons=buttons;
                else{x.lightButtons=buttons;x.lightColors=(buttons&IrRemotes.L_WHEEL)!=0?0:IrRemotes.COLOR_COUNT;}
            });
            selected=r.id;all=false;irTab=true;
            irOpen();
            irLearnMenu(IrRemotes.find(app,selected));
        },kind==IrRemotes.Kind.FAN || kind==IrRemotes.Kind.LIGHT?()->irStyle(kind):this::irAdd,IrRemotes.MAX_NAME);
    }
    private void irLearnMenu(IrRemotes.Remote r) {
        if (r==null) return;
        int page=irPage;
        cancel();
        irOwner=r;
        Runnable back=()->irOpen(page);
        list("Learn IR commands", List.of(
                new Item("Learn from IR remote",()->{back.run();ir().link();}),
                new Item("Search online",()->irMatchStart(r))),
                "Your saved buttons stay in place",back);
    }

    void irReviewDpad(IrRemotes.Remote r){
        if(!sameRemote(r)){irManage("Remote changed · try again");return;}
        irOwner=r;
        var items=new ArrayList<Item>();
        IrDpad.review(r).forEach((key,control)->items.add(new Item("Try another "+IrRemotes.label(r,key),()->{
            int type=IrExtCatalog.category(r.kind);
            if(IrExtStore.cached(app.getNoBackupFilesDir()))irSearch(r,false,type,key);
            else list("Download IR commands",List.of(new Item("Download · "+IrExtStore.DISPLAY_SIZE,
                    ()->irSearch(r,true,type,key))),"Search IRext for alternatives",()->irReviewDpad(r));
        },null,"Same signal as "+IrRemotes.label(r,control))));
        items.add(new Item("Learn from IR remote",()->{irOpen();ir().link();}));
        irDetailRows("Review D-pad",items,"Test a replacement before saving",()->irManage(""));
    }
    private void irDetailRows(String title,List<Item> items,String hint,Runnable back){
        actions.clear();
        int[] keys=new int[LENGTH];
        bind(keys,NAVIGATE,back);
        scrollingList(keys,PLATFORMS,title,items,hint,-1,0);
    }
    void irMatchStart(IrRemotes.Remote r){
        cancel();
        irOwner=r;
        Runnable exit=()->irManage("");
        if (!IrExtStore.cached(app.getNoBackupFilesDir())) {
            guide("Download IR commands",new String[]{
                    "IRext on GitHub · "+IrExtStore.DISPLAY_SIZE,"One download for all remotes.","Search offline after that.",
                    "Try similar models","Different models can share codes.","Test a command before saving.",
                    "On your Pod","Recordings stay on your Pod.","No GitHub account needed."},
                    "Download",()->irSearch(r,true),exit);
            return;
        }
        list("IRext · Saved",List.of(new Item("Search saved catalog",()->irSearch(r,false)),
                new Item("Check for updates",()->irCheckVersion(r)),
                new Item("Remove saved catalog",()->irRemoveCatalog(r))),
                "Models may share commands",exit);
    }
    private void irRemoveCatalog(IrRemotes.Remote r){
        actions.clear();
        guide("Remove catalog?",new String[]{
                "All IR remotes","Remove the shared "+IrExtStore.DISPLAY_SIZE+" catalog","from this Pod.",
                "Saved buttons stay","Use your remotes and learn new","buttons as usual.",
                "Search online","You’ll need to download the catalog","again to search."},
                "Remove",()->irManage(IrExtStore.clear(app.getNoBackupFilesDir())?
                        "Catalog removed":"Couldn’t remove catalog"),()->irMatchStart(r));
    }
    private boolean sameRemote(IrRemotes.Remote r){
        return r.id.equals(selected) && IrRemotes.sameRecording(r,IrRemotes.find(app,r.id));
    }
    private Runnable catalogTick;

    private void stopCatalogProgress(){
        if(catalogTick!=null)main.removeCallbacks(catalogTick);
        catalogTick=null;
    }

    // Keep action tokens stable between readings. A different page or visit invalidates the worker.
    private IrCatalogProgress catalogProgress(boolean download,Runnable exit){
        stopCatalogProgress();
        actions.clear();
        int[] keys=new int[LENGTH];
        keys[0]=GUIDE;
        bind(keys,DEVICE,exit);
        bind(keys,NAVIGATE,exit);
        IrCatalogProgress meter=new IrCatalogProgress(download,SystemClock::elapsedRealtime);
        Frame start=new Frame(keys,download?"Downloading catalog":"Checking for updates",label(),"",
                new String[0],"","Cancel",false,false,1,1).withProgress(meter.read());
        int visit=epoch;
        display(start);
        if(visit!=epoch || frame.keys()!=keys)return meter;
        catalogTick=new Runnable(){
            @Override public void run(){
                if(this!=catalogTick || !shown || visit!=epoch || frame.keys()!=keys)return;
                IrCatalogProgress.Reading reading=meter.read();
                if(!reading.equals(frame.progress())){
                    frame=frame.withProgress(reading);
                    changed.run();
                }
                if(this==catalogTick && reading.percent()!=100)main.postDelayed(this,download?350:1000);
            }
        };
        main.postDelayed(catalogTick,download?350:1000);
        return meter;
    }

    private void irCheckVersion(IrRemotes.Remote r){
        Runnable back=()->irMatchStart(r);
        catalogProgress(false,back);
        int[] keys=frame.keys();
        int visit=epoch;
        try { WORK.execute(()->{
            String status;
            try { status=IrExtStore.current(()->visit==epoch && frame.keys()==keys)?"Up to date":"Newer data on GitHub"; }
            catch (IOException | RuntimeException unavailable) { status="Couldn’t check for updates"; }
            String title=status;
            main.post(()->{
                if(!shown || visit!=epoch || frame.keys()!=keys) return;
                list(title,List.of(new Item("Search saved catalog",()->irSearch(r,false)),
                        new Item("Back",back)),title.startsWith("Newer")?"Check for a Toolkit update":"IRext · Sep 29, 2026",back);
            });
        }); } catch (RejectedExecutionException busy) { irManage("Busy · try again"); }
    }

    private void irSearch(IrRemotes.Remote r,boolean download){
        if(r.kind==IrRemotes.Kind.CUSTOM){
            List<Item> categories=new ArrayList<>();
            for(int i=1;i<IrExtCatalog.TYPES.length;i++){
                int type=i;
                categories.add(new Item(IrExtCatalog.TYPES[i],()->irSearch(r,download,type)));
            }
            list("Device type",categories,"Test a command, then choose a slot",()->irMatchStart(r));
        }else irSearch(r,download,IrExtCatalog.category(r.kind));
    }
    private void irSearch(IrRemotes.Remote r,boolean download,int type){
        irSearch(r,download,type,null);
    }
    private void irSearch(IrRemotes.Remote r,boolean download,int type,String repair){
        cancel();
        irOwner=r;
        int visit=epoch;
        Runnable exit=repair==null?()->irMatchStart(r):()->irReviewDpad(r);
        IrCatalogProgress meter=download?catalogProgress(true,exit):null;
        if(!download)list("Searching IRext",List.of(new Item("Cancel",exit)),"Using the saved catalog",exit);
        int[] keys=frame.keys();
        java.util.function.BooleanSupplier live=()->visit==epoch && keys==frame.keys();
        try{WORK.execute(()->{
            try {
                IrExtStore.Fetch fetch=meter==null?IrExtStore::fetch:meter.counting(IrExtStore::fetch);
                byte[] data=IrExtStore.load(app.getNoBackupFilesDir(),download,fetch,live);
                if(meter!=null)meter.verified();
                var profiles=IrExtCatalog.read(data,type,r,live);
                if(repair!=null){
                    var options=IrDpad.alternatives(r,repair,profiles);
                    main.post(()->{
                        if(!shown || !live.getAsBoolean())return;
                        if(!sameRemote(r)){irManage("Remote changed · try again");return;}
                        if(options.variants().isEmpty()){
                            list("No alternative found",List.of(new Item("Learn from IR remote",()->{irOpen();ir().link();})),
                                    "Try another profile or learn the key",exit);
                        }else {
                            // No bulk offer here. The owner tests and confirms one direction at a time.
                            irCommand(r,new IrBrandGroups.Brand("D-pad",List.of()),options,0,false,exit);
                        }
                    });
                    return;
                }
                var recorded=r.signals();
                var all=IrBrandGroups.group(profiles,recorded,true);
                var matches=recorded.isEmpty()?List.<IrBrandGroups.Brand>of():IrBrandGroups.group(profiles,recorded,false);
                IrExtStore.check(live);
                main.post(()->{
                    if(!shown || !live.getAsBoolean())return;
                    if(!sameRemote(r)){irManage("Remote changed · try again");return;}
                    if(all.isEmpty()){
                        list("No supported commands",List.of(new Item("Learn from IR remote",()->{irOpen();ir().link();})),
                                "Try the original remote",exit);
                        return;
                    }
                    irBrands(r,all,matches,recorded.isEmpty() || r.kind==IrRemotes.Kind.CUSTOM,
                            r.kind==IrRemotes.Kind.CUSTOM?()->irSearch(r,false):exit);
                });
            } catch(IOException | RuntimeException e) {
                main.post(()->{
                    if(!shown || !live.getAsBoolean()) return;
                    list(download?"Download unavailable":"Can’t open download",List.of(
                            new Item("Download · "+IrExtStore.DISPLAY_SIZE,()->irSearch(r,true,type,repair)),
                            new Item("Cancel",exit)),download?"Check the connection and retry":"Download IRext again",exit);
                });
            }
        });}catch(RejectedExecutionException busy){irManage("Busy · try again");}
    }

    void irMatchList(IrRemotes.Remote r,List<IrTvMatches.Profile> profiles,boolean browse){
        var recorded=r.signals();
        irBrands(r,IrBrandGroups.group(profiles,recorded,true),IrBrandGroups.group(profiles,recorded,false),
                browse,()->irManage(""));
    }
    private void irBrands(IrRemotes.Remote r,List<IrBrandGroups.Brand> all,List<IrBrandGroups.Brand> matches,
            boolean browse,Runnable exit){
        List<Item> items=new ArrayList<>();
        Runnable again=()->irBrands(r,all,matches,browse,exit);
        var brands=browse?all:matches;
        boolean none=brands.isEmpty();
        if (browse && brands.size()>32) {
            var groups=new LinkedHashMap<String,List<IrBrandGroups.Brand>>();
            for(var brand:brands){
                String letter=brand.name().substring(0,1).toUpperCase(Locale.ROOT);
                if(!letter.matches("[A-Z]"))letter="Other";
                groups.computeIfAbsent(letter,k->new ArrayList<>()).add(brand);
            }
            for(var entry:groups.entrySet()){
                var group=entry.getValue();
                String title=entry.getKey();
                items.add(new Item(title+"  ·  "+group.size(),()->irBrandRows(r,group,all,title,again)));
            }
        } else for(var brand:brands)items.add(irBrandRow(r,brand,all,again));
        if (!browse) items.add(new Item("Browse all brands",()->irBrands(r,all,matches,true,again)));
        if(!browse && none)items.add(new Item("Learn another button",()->{irOpen();ir().link();}));
        list(browse?r.kind.label+" brands":none?"No match found":"Possible matches",items,
                none?"Try a similar model or another key":browse && brands.size()>32?"Choose a brand initial":"Models can share commands",exit);
    }
    private void irBrandRows(IrRemotes.Remote r,List<IrBrandGroups.Brand> brands,List<IrBrandGroups.Brand> all,
            String title,Runnable back){
        var items=new ArrayList<Item>();
        Runnable again=()->irBrandRows(r,brands,all,title,back);
        for(var brand:brands)items.add(irBrandRow(r,brand,all,again));
        list("Brands · "+title,items,"Choose a brand",back);
    }
    private Item irBrandRow(IrRemotes.Remote r,IrBrandGroups.Brand brand,List<IrBrandGroups.Brand> all,Runnable back){
        int n=brand.models().size();
        var full=all.stream().filter(g->g.name().equalsIgnoreCase(brand.name())).findFirst().orElse(brand);
        return new Item(brand.name(),()->irModels(r,brand,full,back),null,n+(n==1?" profile":" profiles"));
    }
    private void irModels(IrRemotes.Remote r,IrBrandGroups.Brand brand,IrBrandGroups.Brand full,Runnable back){
        var items=new ArrayList<Item>();
        Runnable again=()->irModels(r,brand,full,back);
        items.add(new Item("Try commands",()->irCommands(r,full,again),null,"One button across all profiles"));
        for(var model:brand.models()){
            var profile=model.profile();
            int n=irMissingCount(r,profile);
            String detail=IrDpad.shared(r,profile)?"Shared D-pad keys skipped":
                    n==0?"Try individual commands":n+(n==1?" missing button":" missing buttons")+
                    (model.score()==0?"":" · "+model.score()+" matched");
            items.add(new Item(model.rowName(),()->{
                var single=new IrBrandGroups.Brand(brand.name(),List.of(model));
                var keys=new ArrayList<>(r.missing(profile).keySet());
                if(keys.isEmpty()){irCommands(r,single,again);return;}
                String key=keys.contains("up")?"up":keys.stream().filter(k->!k.endsWith(IrRemotes.HOLD)
                        && !k.equals("power")).findFirst().orElse(keys.get(0));
                list(profile.source().label(),List.of(
                        new Item("Test "+IrRemotes.label(r,key),()->irTestProfile(r,profile,key,again)),
                        new Item("Try commands",()->irCommands(r,single,again))),
                        key.equals("power")?"Test may switch power":"Test before adding missing keys",again);
            },null,detail));
        }
        actions.clear();
        int[] keys=new int[LENGTH];
        bind(keys,NAVIGATE,back);
        scrollingList(keys,PLATFORMS,brand.name()+" profiles",items,"Numbers identify catalog profiles",-1,0);
    }

    private void irCommands(IrRemotes.Remote r,IrBrandGroups.Brand brand,Runnable back){
        var items=new ArrayList<Item>();
        Runnable again=()->irCommands(r,brand,back);
        for(var command:IrBrandGroups.commands(brand)){
            int count=command.variants().size();
            items.add(new Item(IrExtCatalog.label(r,command.key()),
                    ()->irCommand(r,brand,command,0,false,again),null,
                    count+(count==1?" signal":" signals")+(r.has(command.key())?" · already saved":"")));
        }
        actions.clear();
        int[] keys=new int[LENGTH];
        bind(keys,NAVIGATE,back);
        scrollingList(keys,PLATFORMS,brand.name(),items,"Choose a button to test",-1,0);
    }

    void irCommand(IrRemotes.Remote r,IrBrandGroups.Brand brand,IrBrandGroups.Command command,
                   int index,boolean tested,Runnable back){
        var blaster=IrBlaster.get(app);
        int via=r.via==IrBlaster.VIA_AUTO?(blaster.usesHub(r.via)?IrBlaster.VIA_HUB:IrBlaster.VIA_USB):r.via;
        var choices=command.variants();
        var choice=choices.get(index);
        String key=command.key();
        boolean assign=r.kind==IrRemotes.Kind.CUSTOM || !IrRemotes.onlineKey(r,key);
        String name=IrExtCatalog.label(r,key);
        IrCapture signal=IrCapture.recorded(choice.signal().pulses(),0);
        boolean has=!assign && r.has(key);
        boolean identical=has && java.util.Arrays.equals(r.code(key),signal.pulses()) && r.signal(key).frequency()==signal.frequency();
        boolean needsTap=!assign && key.endsWith(IrRemotes.HOLD) && !r.has(key.substring(0,key.length()-IrRemotes.HOLD.length()));
        int count=choices.size();
        int[] keys=new int[LENGTH];keys[0]=IR_TRY;
        irOwner=r;
        actions.clear();
        bind(keys,NAVIGATE,back);
        if(index>0)bind(keys,TRY_PREVIOUS,()->irCommand(r,brand,command,index-1,false,back));
        if(index+1<count)bind(keys,TRY_NEXT,()->irCommand(r,brand,command,index+1,false,back));
        String emitter=IrRemotes.VIA_NAMES[via];
        Runnable retest=()->irCommand(r,brand,command,index,false,back);
        Runnable result=()->irCommand(r,brand,command,index,true,back);
        bind(keys,TRY_SIGNAL,()->irTrySignal(r,signal,via,"Testing "+name,emitter+" · check the device",result,retest));
        String shared=IrBrandGroups.sharedControl(brand,r,key,choice.signal());
        var matching=tested && !assign && !needsTap && shared==null ? IrBrandGroups.sharing(brand,key,choice.signal(),r) : null;
        boolean offer=matching!=null && !matching.models().isEmpty();
        if(offer)bind(keys,TRY_SAVE,()->irTestedOptions(r,matching,key,choice.signal(),identical,result,retest));
        else if(tested && !identical && !needsTap)bind(keys,TRY_SAVE,()->{
            if(!assign)irSaveTested(r,key,choice.signal(),result);
            else {
                var items=new ArrayList<Item>();
                var destinations=new LinkedHashSet<>(IrRemotes.buttons(r.kind));
                if(r.kind==IrRemotes.Kind.LIGHT || r.kind==IrRemotes.Kind.FAN){
                    var available=new HashSet<String>();
                    int mode=r.kind==IrRemotes.Kind.FAN?IR_FAN:IrPanels.lightMain(r);
                    for(var spot:IrPanels.spots(mode,r))available.add(spot.key());
                    if(mode==IR_LIGHT) for(int sub:new int[]{IR_LIGHT_COLORS,IR_LIGHT_EFFECTS,IR_LIGHT_MINE})
                        for(var spot:IrPanels.spots(sub,r))available.add(spot.key());
                    destinations.retainAll(available);
                }
                for(String dest:destinations){
                    items.add(new Item(IrRemotes.label(r,dest),()->irSaveTested(r,dest,choice.signal(),result),
                            null,r.has(dest)?"Already saved":""));
                }
                list("Save "+name+" to",items,"Choose a destination button",result);
            }
        });
        if(blaster.usbReady() && blaster.hubPaired())
            bind(keys,TRY_CHECK,()->irCheckGuide(r,signal,name,tested?result:retest));
        String hint=shared!=null?"Same signal as "+IrRemotes.label(r,shared):offer?"Continue only if it worked":identical?"This signal is already saved":needsTap?"Save the tap first":tested?"Save only if it worked":
                r.kind==IrRemotes.Kind.AC?"Power may change AC settings":
                key.equals("power") || key.equals("@Power")?"Test may switch power":"Test before saving";
        display(new Frame(keys,brand.name()+" · "+name,choice.label(),hint,new String[0],
                "Test via "+emitter,offer?"It worked · Save options":identical?"Already saved":assign?"Choose button":"Save button",false,false,index+1,count));
        boolean offered=keys[TRY_CHECK]!=0;
        irTestRefresh=()->{
            int now=r.via==IrBlaster.VIA_AUTO?(blaster.usesHub(r.via)?IrBlaster.VIA_HUB:IrBlaster.VIA_USB):r.via;
            if(now!=via || offered!=(blaster.usbReady() && blaster.hubPaired()))
                irCommand(r,brand,command,index,tested && now==via,back);
        };
    }

    private void irTestedOptions(IrRemotes.Remote r,IrBrandGroups.Brand matches,String key,
                                 IrTvMatches.Signal signal,boolean identical,Runnable back,Runnable retest){
        if(!sameRemote(r)){irManage("Remote changed · try again");return;}
        String name=IrRemotes.label(r,key);
        List<Item> options=new ArrayList<>();
        if(!identical)options.add(new Item("Save "+name+" only",()->irSaveTested(r,key,signal,back)));
        options.add(new Item("Add missing buttons",()->irChooseMatch(r,matches,back)));
        options.add(new Item("Try again",retest));
        list(name+" worked",options,identical?"This button is already saved":"Only add buttons you want",back);
    }

    private void irChooseMatch(IrRemotes.Remote r,IrBrandGroups.Brand matches,Runnable back){
        if(!sameRemote(r)){irManage("Remote changed · try again");return;}
        int n=matches.models().size();
        if(n==1){irConfirmAdd(r,matches.models().get(0),back);return;}
        var next=IrBrandGroups.followUp(matches,r);
        if(next==null){irSelectProfile(r,matches,back);return;}
        Runnable again=()->irChooseMatch(r,matches,back);
        list(n+" matching profiles",List.of(
                new Item("Test "+IrRemotes.label(r,next.key()),()->irCommand(r,matches,next,0,false,again)),
                new Item("Choose a profile",()->irSelectProfile(r,matches,again))),
                "Another test can narrow the list",back);
    }

    private void irSelectProfile(IrRemotes.Remote r,IrBrandGroups.Brand matches,Runnable back){
        var items=new ArrayList<Item>();
        for(var model:matches.models()){
            int count=irMissingCount(r,model.profile());
            items.add(new Item(model.rowName(),()->irConfirmAdd(r,model,()->irSelectProfile(r,matches,back)),
                    null,IrDpad.shared(r,model.profile())?"Shared D-pad keys skipped":
                    count+(count==1?" missing button":" missing buttons")));
        }
        irDetailRows("Choose a profile",items,"Only one profile will be used",back);
    }

    private static int irMissingCount(IrRemotes.Remote r,IrTvMatches.Profile profile){
        int count=0;
        for(String key:r.missing(profile).keySet())if(!key.endsWith(IrRemotes.HOLD))count++;
        return count;
    }

    private void irConfirmAdd(IrRemotes.Remote r,IrBrandGroups.Model model,Runnable back){
        int n=irMissingCount(r,model.profile());
        list(model.name(),List.of(
                new Item("Add "+n+(n==1?" missing button":" missing buttons"),()->irAddMissing(r,model.profile(),back)),
                new Item("Cancel",back)),IrDpad.shared(r,model.profile())?
                    "Shared D-pad keys skipped":"Keep saved buttons · others may vary",back);
    }

    private void irSaveTested(IrRemotes.Remote r,String key,IrTvMatches.Signal signal,Runnable back){
        String name=IrRemotes.label(r,key);
        boolean has=r.has(key);
        Runnable save=()->{
            if (!r.id.equals(selected))return;
            irManage(IrRemotes.saveOnlineButton(app,r,key,signal,has)?"Saved "+name:"Couldn’t save · check the remote");
        };
        if(has)list("Replace "+name+"?",List.of(new Item("Replace saved button",save),
                new Item("Keep saved button",back)),"The old recording will be lost",back);
        else save.run();
    }

    private void irTestProfile(IrRemotes.Remote r,IrTvMatches.Profile profile,String key,Runnable back){
        if(!sameRemote(r)){irManage("Remote changed · try again");return;}
        cancel();
        String name=IrRemotes.label(r,key);
        irTrySignal(r,IrCapture.recorded(profile.buttons().get(key).pulses(),0),"Testing "+name,"Check your device",
                ()->irConfirmMatch(r,profile,name,back),back);
    }

    void irReview(IrRemotes.Remote r,String key,IrCapture capture,boolean suspect,
            java.util.function.Consumer<IrCapture> decision){
        int visit=epoch;
        irOwner=r;
        irChoices(r,key,capture,suspect,false,chosen->{
            if(!shown || visit!=epoch || !r.id.equals(selected))return;
            decision.accept(chosen);
            if(shown && visit==epoch && r.id.equals(selected))irShow();
        });
    }

    /** A saved recording can be tested without learning it again. Only a confirmed alternate replaces it. */
    private void irSavedButtons(IrRemotes.Remote r){
        if(!IrRemotes.sameRecording(r,IrRemotes.find(app,r.id))){irManage("Remote changed");return;}
        List<Item> rows=new ArrayList<>();
        for(String key:r.codes.keySet())rows.add(new Item(IrRemotes.label(r,key),()->irTestSaved(r,key)));
        list("Test saved button",rows,"Choose a button to check",()->irManage(""));
    }

    void irTestSaved(IrRemotes.Remote r,String key){
        IrCapture capture=r.signal(key);
        if(capture==null || !r.id.equals(selected)){irManage("Remote changed");return;}
        irOwner=r;
        int visit=epoch;
        irChoices(r,key,capture,capture.questionable(),true,chosen->{
            if(!shown || visit!=epoch || !r.id.equals(selected))return;
            if(chosen==null){irSavedButtons(r);return;}
            if(chosen==capture){irManage("Saved button kept");return;}
            irManage(IrRemotes.saveCapture(app,r,key,chosen)?"Button saved":"Couldn’t save · check the remote");
        });
    }

    private void irChoices(IrRemotes.Remote r,String key,IrCapture capture,boolean suspect,boolean saved,
            java.util.function.Consumer<IrCapture> finish){
        String name=IrRemotes.label(r,key);
        boolean replacing=r.has(key);
        Runnable discard=()->finish.accept(null);
        IrCapture burst=capture.oneBurst();
        // Return to choices after a failed send. Only an explicit row tap can send or replace.
        Runnable choices=()->irChoices(r,key,capture,suspect,saved,finish);
        List<Item> rows=new ArrayList<>();
        rows.add(new Item("Test "+name,()->irRunTest(r,capture,name,false,replacing,saved,finish,choices)));
        if(burst!=null)rows.add(new Item("Test one burst",()->irRunTest(r,burst,name,true,replacing,saved,finish,choices)));
        if(!saved)rows.add(new Item("Save for later",()->irSaveLater(name,replacing,()->finish.accept(capture),choices)));
        var blaster=IrBlaster.get(app);
        boolean checkHub=blaster.hubPaired() && blaster.usbReady();
        if(saved && checkHub)
            rows.add(new Item("Check hub output",()->irCheckGuide(r,capture,name,choices)));
        if(rows.size()<3)rows.add(new Item(saved?"Back":replacing?"Keep saved button":"Discard recording",discard));
        list(suspect?"Check recording":saved?"Saved recording":"New recording",rows,
                suspect?"Signal may be incomplete":burst!=null?"One burst tests a shorter signal":saved?name:"Only Test sends a signal",discard);
        if(saved)irTestRefresh=()->{
            if(checkHub!=(blaster.hubPaired() && blaster.usbReady()))choices.run();
        };
    }

    void irCheckGuide(IrRemotes.Remote r,IrCapture capture,String name,Runnable back){
        guide("Check hub output",new String[]{"Aim USB IR at the hub","Keep both devices connected.","Block the path to the TV if needed.",
                name,"The hub will send this once.","The device may respond.",
                "Compare IR timings","The USB IR receiver listens briefly.","Nothing is saved."},
                "Send once",()->irCheckOutput(r,capture,back),back);
    }

    private void irCheckOutput(IrRemotes.Remote r,IrCapture capture,Runnable back){
        if(!IrRemotes.sameRecording(r,IrRemotes.find(app,r.id))){irManage("Remote changed");return;}
        list("Checking hub output",List.of(new Item("Back",back)),"Aim USB IR at the hub",back);
        int visit=epoch;
        Frame page=frame;
        java.util.function.BooleanSupplier active=()->visit==epoch && page==frame;
        IrBlaster.get(app).checkHub(capture,active,status->{
            if(!shown || !active.getAsBoolean())return;
            String help=switch(status){
                case "IR timings match"->"USB IR received the expected timing";
                case "IR timings differ"->"USB IR received a different pattern";
                default->"Check alignment and connection";
            };
            list(status,List.of(new Item("Back",back)),help,back);
        });
    }

    private void irSaveLater(String name,boolean replacing,Runnable save,Runnable back){
        list(replacing?"Replace saved button?":"Save without testing?",List.of(
                new Item(replacing?"Replace saved button":"Save button",save),
                new Item("Back",back)),replacing?"The old recording will be lost":name,back);
    }

    private void irRunTest(IrRemotes.Remote r,IrCapture signal,String name,boolean burst,boolean replacing,boolean saved,
            java.util.function.Consumer<IrCapture> finish,Runnable choices){
        String title=burst?"Testing one burst":"Testing once";
        Runnable again=()->irRunTest(r,signal,name,burst,replacing,saved,finish,choices);
        boolean original=saved && !burst;
        irTrySignal(r,signal,title,"Check your device",()->irRecordingWorked(
                original?"Done":replacing?"Yes · replace button":"Yes · save button",
                burst?"One burst · "+name:name,()->finish.accept(signal),again,choices),choices);
    }

    void irRecordingWorked(String yes,String name,Runnable save,Runnable again,Runnable back){
        list("Did it work?",List.of(new Item(yes,save),
                new Item("Test again",again),new Item("Back to options",back)),name,back);
    }

    private void irTrySignal(IrRemotes.Remote r,IrCapture capture,String title,String hint,Runnable success,Runnable back){
        irTrySignal(r,capture,r.via,title,hint,success,back);
    }

    private void irTrySignal(IrRemotes.Remote r,IrCapture capture,int via,String title,String hint,Runnable success,Runnable back){
        int visit=epoch;
        list(title,List.of(new Item("Back",back)),hint,back);
        Frame page=frame;
        java.util.function.BooleanSupplier current=()->visit==epoch && page==frame;
        try{WORK.execute(()->{
            String problem;
            try{
                IrBlaster blaster=IrBlaster.get(app);
                problem=IrSend.waitReady(blaster,via,current);
                if(problem==null)problem=IrRemotes.sameRecording(r,IrRemotes.find(app,r.id))
                        ?IrSend.transmit(blaster,capture,via,current):"Remote changed";
            }catch(InterruptedException stopped){Thread.currentThread().interrupt();problem="Test stopped";}
            catch(RuntimeException e){problem="Test unavailable";}
            String message=problem;
            main.post(()->{
                if(!shown || !current.getAsBoolean())return;
                // A completed USB write may operate the device even without an adapter reply.
                // This is a question for the user only. Automations still get an unconfirmed result.
                if(message!=null && !IrBlaster.USB_NO_REPLY.equals(message)){list("Test incomplete",List.of(new Item("Back",back)),message,back);return;}
                success.run();
            });
        });}catch(RejectedExecutionException busy){list("Test unavailable",List.of(new Item("Back",back)),"Busy · try again",back);}
    }
    void irConfirmMatch(IrRemotes.Remote r,IrTvMatches.Profile profile,Runnable back){
        irConfirmMatch(r,profile,"Up",back);
    }
    private void irConfirmMatch(IrRemotes.Remote r,IrTvMatches.Profile profile,String name,Runnable back){
        int n=irMissingCount(r,profile);
        list("Did "+name+" work?",List.of(new Item("Yes · add "+n+(n==1?" button":" buttons"),()->irAddMissing(r,profile,back)),
                new Item("No · try another",back)),IrDpad.shared(r,profile)?
                    "Shared D-pad keys skipped":"Keep all recorded buttons",back);
    }
    private void irAddMissing(IrRemotes.Remote r,IrTvMatches.Profile profile,Runnable back){
        int count=irMissingCount(r,profile);
        if(count>0 && r.id.equals(selected) && IrRemotes.editMatched(app,r,profile)){
            irOpen(irPage);
            ir().addedButtons(count);
            return;
        }
        list(count==0?"No missing buttons":"Couldn’t add buttons",
                List.of(new Item("Back",back),new Item("Search again",()->{
                    var current=IrRemotes.find(app,selected);
                    if(current!=null && r.id.equals(selected))irMatchStart(current);
                    else irManage("Remote changed");
                })),count==0?"Saved buttons were kept":"Check the remote and try again",back);
    }
    private void irRemoveMatched(IrRemotes.Remote r){
        boolean ok=r.id.equals(selected) && IrRemotes.editMatched(app,r,null);
        irManage(ok?"Matched buttons removed":"Couldn’t save · check the remote");
    }
    private void irManage(String hint){
        cancel();
        String id=selected;
        IrRemotes.Remote r=IrRemotes.find(app,id);
        if(r==null){pairedList();return;}
        List<Item> rows=new ArrayList<>();
        irOwner=r;
        rows.add(new Item("Learn buttons",()->{irOpen();ir().link();}));
        rows.add(new Item("Search online",()->irMatchStart(r)));
        if(!IrDpad.review(r).isEmpty())rows.add(new Item("Review D-pad",()->irReviewDpad(r)));
        if(!r.matched.isEmpty())rows.add(new Item("Remove matched buttons",()->
                    list("Remove matches?",List.of(new Item("Remove "+r.matched.size()+(r.matched.size()==1?" button":" buttons"),()->irRemoveMatched(r)),
                            new Item("Cancel",()->irManage(""))),"Your recordings stay saved",()->irManage(""))));
        if(r.kind==IrRemotes.Kind.AC){
            rows.add(new Item("Modes ›",this::irAcModes));
            rows.add(new Item("Buttons ›",this::irAcButtons));
        }
        if(r.kind==IrRemotes.Kind.FAN)rows.add(new Item("Buttons ›",()->irFanButtons("")));
        if(r.kind==IrRemotes.Kind.LIGHT)rows.add(new Item("Buttons ›",()->irLightButtons("")));
        if(!r.codes.isEmpty())rows.add(new Item("Test saved button",()->irSavedButtons(r)));
        rows.add(new Item("Rename remote",()->nameEntry("Rename remote",r.name,0,false,"Enter a name",name->
                irManage(IrRemotes.rename(app,id,name)?"Name saved":"Couldn’t save the name"),()->irManage(""),IrRemotes.MAX_NAME)));
        // The new setting takes effect on this page as well as the main remote.
        rows.add(new Item("Flip page: "+IrRemotes.FLIP_NAMES[r.flip],()->{
            int next=(r.flip+1)%IrRemotes.FLIP_NAMES.length;
            IrRemotes.update(app,id,x->x.flip=next);
            irManage(next==IrRemotes.FLIP_AUTO?"Follows the tilt of your Pod":next==IrRemotes.FLIP_ALWAYS?"Always upside down":"Never turns over");
        }));
        // Which blaster it uses: the USB IR blaster when it's plugged in, else the hub (Automatic), or only one of them.
        rows.add(new Item("Send through: "+IrRemotes.VIA_NAMES[r.via],()->{
            int next=(r.via+1)%IrRemotes.VIA_NAMES.length;
            IrRemotes.update(app,id,x->x.via=next);
            IrBlaster.get(app).connect(next);
            irManage(next==IrBlaster.VIA_AUTO?"USB IR when ready, otherwise the hub":next==IrBlaster.VIA_USB?"USB IR only":"IR hub only");
        }));
        rows.add(groupRow(id,r.name,()->irManage("")));
        rows.add(new Item("Delete remote",()->list("Delete this remote?",List.of(new Item("Delete",()->{
            IrRemotes.delete(app,id);VoiceTv.forget(app,id);DeviceGroups.forget(app,id);
            if(IrSteps.all(app).values().stream().anyMatch(t->IrSend.id(t).equals(id)))
                ControlOverlayService.pushWindowLayoutPolicy(app);  // Its automation steps stop
            selected="";pairedList();
        }),new Item("Cancel",()->irManage(""))),r.name,()->irManage(""))));
        list("Remote options",rows,hint.isEmpty()?r.name:hint,this::pairedList);
    }
    /** A list label for the group below it, with no button. */
    private static Item header(String name){return new Item(DeviceListScroll.HEADER+name,null);}
    /** The name, with the address on a smaller line under it. All adds the kind, since its list mixes them. */
    private Item pairedItem(String id,boolean kind){
        String address=address(id),name=withoutAddress(label(id),address);
        if(localVisit && !enabled()){
            Runnable show=()->networkTab(savedStreaming(id));
            return new Item(name,show,show,"Network controls off");
        }
        String detail=kind?(address.isEmpty()?kind(id):kind(id)+" · "+address):address;
        return new Item(name,()->{
            if(id.equals(connected)){resumeConnected();return;}
            open(id);
        },()->{cancel();selected=id;manageSaved("");},detail);
    }
    /** Where a paired device is, with its port only when it isn't that kind's usual one. */
    private String address(String id){
        TvRemoteDevices.Device android=TvRemoteDevices.device(id);
        if(android!=null)return hostPort(android.host,android.port,TvRemoteDevices.REMOTE_PORT);
        AdbMediaDevices.Device adb=AdbMediaDevices.device(id);
        if(adb!=null)return hostPort(adb.host,adb.port,AdbMediaDevices.PORT);
        TvSetup.Brand brand=TvSetup.Brand.of(id);
        if(brand!=null)return brand.address(app,id);
        return WebOsDevices.address(app,id);
    }
    static String hostPort(String host,int port,int usual){
        if(host==null || host.isEmpty())return "";
        return port<=0 || port==usual?host:host+":"+port;
    }
    /** A device saved without a name is called "LG TV · address"; its address is on the line below already. */
    static String withoutAddress(String name,String address){
        int dot=name.lastIndexOf(" · ");
        if(dot<=0 || address.isEmpty())return name;
        String tail=name.substring(dot+3);
        return tail.equals(address) || address.startsWith(tail+":") || tail.startsWith(address+":")?name.substring(0,dot):name;
    }
    /** The kind shown with the address on All. */
    private static String kind(String id){
        if(id.startsWith(WebOsDevices.PREFIX))return "LG";
        String title=remoteTitle(id);
        return title.substring(0,title.length()-" remote".length());
    }
    private void resumeConnected(){
        connected="";
        if(androidSocket!=null || keyRemote!=null)senderNavigation(0,null);
        else if(samsungSocket!=null){samsungControls(false);refreshSamsungPower();}
        else{releaseNavigation();run(null,null,false);}
    }
    /** A connection that ends behind the list only clears its Connected mark. */
    private boolean lostBehindList(){
        if(connected.isEmpty())return false;
        cancel();pairedList();
        return true;
    }
    private void manageSaved(String hint){
        cancel();
        List<Item> rows=new ArrayList<>();
        boolean tv=TvWake.canConfigure(selected);
        if(tv && TvWake.configured(app,selected))rows.add(new Item("Wake TV",this::wakeTv));
        rows.add(new Item("Rename device",()->namePage("",0,true,"Enter a name")));
        if(tv)rows.add(new Item("Wake-on-LAN setup",()->wakeSetup("",this::manageSaved)));
        if(TvRemoteDevices.device(selected)!=null){
            // Android TV: which key the Settings button sends (some setups open Settings with Menu).
            boolean menu=TvSettingsButton.sendsMenu(app,selected);String id=selected;
            rows.add(new Item("Settings button: "+TvSettingsButton.keyName(menu),()->{
                boolean saved=TvSettingsButton.setSendsMenu(app,id,!menu);
                manageSaved(saved?"Settings button sends the "+TvSettingsButton.keyName(!menu):"Couldn’t save the choice");
            }));
        }
        if(selected.startsWith(WebOsDevices.PREFIX) && WebOsDevices.remoteApproved(app,selected))
            rows.add(new Item("Request remote access again",this::authorize));
        rows.add(groupRow(selected,label(),()->manageSaved("")));
        rows.add(new Item("Forget device",this::confirmForget));
        list("Device options",rows,hint.isEmpty()?label():hint,this::pairedList);
    }
    private void confirmForget(){
        String id=selected;
        list("Forget this device?",List.of(new Item("Forget",()->{
            try{
                boolean ok=true;
                if(id.startsWith(WebOsDevices.PREFIX))ok=WebOsDevices.forget(app,id);
                else if(TvSetup.Brand.of(id)!=null)ok=TvSetup.Brand.of(id).forget(app,id);
                else if(id.startsWith(AdbMediaDevices.PREFIX))AdbMediaDevices.forget(id);
                else TvRemoteDevices.forget(id);
                if(!ok)throw new IOException();
                VoiceTv.forget(app,id);TvSettingsButton.forget(app,id);DeviceGroups.forget(app,id);
                selected="";pairedList();
            }catch(Exception failed){manageSaved("Couldn’t forget this device");}
        }),new Item("Cancel",()->manageSaved(""))),label(),()->manageSaved(""));
    }
    private void namePage(String draft,int page,boolean upper,String hint){
        String id=selected;
        nameEntry("Rename device",draft,page,upper,hint,name->{
            try{TvWake.rename(app,id,name);manageSaved("Name saved");}
            catch(Exception failed){manageSaved("Couldn’t save the name");}
        },()->manageSaved(""),40);
    }
    /** The typing keypad's letter pages. Prev and Next go round them; Space is on every page. */
    static final String[] NAME_PAGES={"abcdefghi","jklmnopqr","stuvwxyz'","123456789","0-._"};
    /** What a page's Prev or Next key shows: the first letters of the page it goes to. */
    static String pageLabel(int page,boolean upper){
        String g=NAME_PAGES[page];
        String head=g.substring(0,Math.min(3,g.length()));
        return upper?head.toUpperCase(Locale.ROOT):head;
    }
    /**
     * Types a name on the Pod: nine characters a page, Prev and Next beside Save for the other pages (round from the last
     * to the first), Space on every page, Save when it isn't blank.
     */
    private void nameEntry(String title,String draft,int page,boolean upper,String hint,
                           java.util.function.Consumer<String> save,Runnable back,int limit){
        String[] groups=NAME_PAGES;
        String group=groups[page];
        actions.clear();
        int[] keys=new int[LENGTH];keys[0]=NAME_ENTRY;
        int prev=(page+groups.length-1)%groups.length,next=(page+1)%groups.length;
        String[] labels=new String[15];Arrays.fill(labels,"");labels[0]="Save";
        for(int i=0;i<group.length();i++){
            String character=group.substring(i,i+1);
            String letter=upper?character.toUpperCase(Locale.ROOT):character;
            labels[i+1]=letter;
            if(draft.length()<limit)bind(keys,i+1,()->nameEntry(title,draft+letter,page,false,hint,save,back,limit));
        }
        labels[10]="Space";
        if(draft.length()<limit && !draft.isEmpty() && !draft.endsWith(" "))
            bind(keys,10,()->nameEntry(title,draft+" ",page,upper,hint,save,back,limit));
        labels[13]=pageLabel(prev,upper);labels[14]=pageLabel(next,upper);
        bind(keys,KEYPAD_PREV,()->{typing=false;nameEntry(title,draft,prev,upper,hint,save,back,limit);});
        bind(keys,KEYPAD_NEXT,()->{typing=false;nameEntry(title,draft,next,upper,hint,save,back,limit);});
        labels[11]=upper?"abc":"ABC";bind(keys,11,()->{typing=false;nameEntry(title,draft,page,!upper,hint,save,back,limit);});
        labels[12]="⌫";if(!draft.isEmpty())bind(keys,12,()->nameEntry(title,draft.substring(0,draft.length()-1),page,upper,hint,save,back,limit));
        if(!draft.trim().isEmpty())bind(keys,SUBMIT,()->save.accept(draft));
        bind(keys,NAVIGATE,back);
        display(new Frame(keys,title,draft,hint,labels,"","",false,false,1,1));
    }
    private void wakeSetup(String hint,java.util.function.Consumer<String> back){
        String id=selected;
        List<Item> rows=new ArrayList<>();
        if(WebOsDevices.remoteApproved(app,id))
            rows.add(new Item("Read addresses from LG TV",()->run(NETWORK_INFO,null,false,back)));
        else if(SamsungTv.saved(app,id))
            rows.add(new Item("Read address from Samsung TV",()->{
                list("TV network adapter",List.of(),"Reading from your TV…",()->{cancelSamsungReport();wakeSetup("",back);});
                readSamsungReport(false,info->{
                    if(info.wired() && info.ethernet().isEmpty()){wakeSetup("Enter Ethernet MAC from your TV",back);return;}
                    chooseAddress(new TvWake.Adapters(info.wifi(),info.ethernet()),back,false);
                });
            }));
        rows.add(new Item("Enter TV MAC address",()->wakeAddress("",false,"Use the TV’s active network adapter",back)));
        if(TvWake.configured(app,selected))rows.add(new Item("Remove wake address",()->{
            try{TvWake.configure(app,id,"");back.accept("Wake address removed");}
            catch(Exception failed){back.accept("Couldn’t remove wake address");}
        }));
        list("Wake-on-LAN",rows,hint.isEmpty()?"Enable network wake on the TV first":hint,()->back.accept(""));
    }
    private void chooseAddress(TvWake.Adapters adapters,java.util.function.Consumer<String> back,boolean wake){
        String id=selected;
        List<Item> rows=new ArrayList<>();
        for(boolean wifi:new boolean[]{false,true}){
            String digits=wifi?adapters.wifi():adapters.ethernet();
            if(digits.isEmpty())continue;
            String medium=wifi?"Wi-Fi":"Ethernet";
            rows.add(new Item(wake?"Wake via "+medium:"Use "+medium+" address",()->{
                try{
                    TvWake.configure(app,id,digits);
                    if(wake)wakeTv();else back.accept("Wake address saved");
                }catch(Exception unavailable){back.accept("Couldn’t save wake address");}
            }));
        }
        if(rows.isEmpty()){
            list("TV wake address",List.of(new Item("Enter MAC address",()->wakeAddress("",false,"Use the TV’s active adapter",back))),
                    "TV reported no usable address",()->wakeSetup("",back));return;
        }
        list("TV network adapter",rows,"Choose how your TV connects",()->wakeSetup("",back));
    }
    private void wakeAddress(String digits,boolean letters,String hint,java.util.function.Consumer<String> back){
        String id=selected;
        actions.clear();int[] keys=new int[LENGTH];keys[0]=letters?CODE_LETTERS:CODE_DIGITS;
        String[] labels=TvDevicePickerFace.keypadLabels(keys[0]);
        for(int i=0;i<labels.length;i++){
            String key=labels[i];
            if(i==9)bind(keys,i+1,()->wakeAddress(digits,!letters,hint,back));
            else if(i==11){if(!digits.isEmpty())bind(keys,i+1,()->wakeAddress(digits.substring(0,digits.length()-1),letters,hint,back));}
            else if(!key.isEmpty()&&digits.length()<12)bind(keys,i+1,()->wakeAddress(digits+key,letters,hint,back));
        }
        if(digits.length()==12)bind(keys,SUBMIT,()->{
            try{TvWake.packet(digits);}
            catch(IOException invalid){wakeAddress(digits,letters,"Check the TV adapter address",back);return;}
            try{TvWake.configure(app,id,digits);back.accept("Wake address saved");}
            catch(Exception unavailable){back.accept("Couldn’t save wake address");}
        });
        bind(keys,NAVIGATE,()->wakeSetup("",back));
        display(new Frame(keys,"TV MAC address",digits.replaceAll("(..)(?=.)","$1:"),hint,new String[]{"Save"},"","",false,false,1,1));
    }
    private void wakeTv(){
        cancel();
        String id=selected;int generation=epoch;
        wokenDevice=id;wokenAt=SystemClock.elapsedRealtime();
        main.removeCallbacks(wakeAgain);main.postDelayed(wakeAgain,WAKE_AGAIN_MS);
        standby("Sending wake request…",ConnectionButton.WAIT,"Waking…");
        try{WORK.execute(()->{
            try{
                connector.wake(app,id,()->epoch==generation);
                main.post(()->{
                    if(!shown || epoch!=generation || !enabled() || !id.equals(selected))return;
                    if(SamsungTv.saved(app,id))scheduleWakeConnect();
                    else if(WebOsDevices.remoteApproved(app,id)){
                        standby("Wake sent · Connecting shortly",ConnectionButton.CONNECT,"Waking…");
                        follow();
                    }
                    else standby("Wake sent · Set up remote when ready",ConnectionButton.CONNECT);
                });
            }catch(Exception failure){
                String status=failure instanceof WebOsDiscovery.SearchFailure failed?failed.stage.title:"Wake failed · Check TV and network";
                main.post(()->{if(shown && epoch==generation){wokenDevice="";returnToRemote(status);}});
            }
        });}catch(RejectedExecutionException busy){wokenDevice="";returnToRemote("Busy · Try again");}
    }
    private void scheduleWakeConnect(){
        String id=selected;
        int generation=epoch;
        standby("Wake sent · Connecting shortly",ConnectionButton.CONNECT,"Waking…");
        wakeReconnect=()->{
            wakeReconnect=null;
            if(!shown || epoch!=generation || !id.equals(selected) || !enabled() || frame.keys()[0]!=STANDBY)return;
            if(SamsungTv.saved(app,id))connectSamsung(false,waking());
        };
        main.postDelayed(wakeReconnect,WAKE_CONNECT_MS);
    }
    /** Setup for the selected tab. Media Controls sets up Cast and YouTube receivers itself. */
    private void platforms(){
        addingDevice=true;cancel();
        if(!enabled()){
            list(TvDevicePickerFace.PAIR_DEVICE,List.of(
                    new Item("TV on your network",()->networkTab(false)),
                    new Item("Streaming device",()->networkTab(true)),
                    new Item("IR remote",this::irAdd)),"Choose a device type",this::pairedList);
            return;
        }
        Item lg=new Item("LG webOS TV",this::startPair),samsung=new Item("Samsung TV",()->tvOptions(TvSetup.Brand.SAMSUNG,""));
        if(all){
            // Every kind, so nobody has to know whether theirs counts as a TV.
            actions.clear();
            int[] keys=new int[LENGTH];
            bind(keys,NAVIGATE,this::pairedList);
            rows(keys,TvDevicePickerFace.PAIR_DEVICE,List.of(header(TVS_HEADER),lg,samsung,header(STREAMING_HEADER),
                    new Item("Android TV / Google TV",this::startAndroidScan),
                    new Item(TvSetup.Brand.FIRE_TV.title,()->tvOptions(TvSetup.Brand.FIRE_TV,"")),
                    new Item(UNTESTED,this::untested),header(IR_HEADER),new Item("IR remote",this::irAdd)),"");
            return;
        }
        List<Item> items=streaming?List.of(new Item("Android TV / Google TV",this::startAndroidScan),
                new Item(TvSetup.Brand.FIRE_TV.title,()->tvOptions(TvSetup.Brand.FIRE_TV,"")),
                new Item(UNTESTED,this::untested))
                :List.of(lg,samsung,new Item(UNTESTED,this::untested));
        actions.clear();
        int[] keys=new int[LENGTH];
        bind(keys,NAVIGATE,this::pairedList);
        rows(keys,streaming?TvDevicePickerFace.PAIR_STREAMING:TvDevicePickerFace.PAIR_TV,items,
                streaming?"":"Google TV is under Streaming devices");
    }
    /** Devices that can be paired, although nobody has tried them with Toolkit yet. The kind whose tab opened it comes first. */
    private void untested(){
        addingDevice=true;cancel();
        actions.clear();
        int[] keys=new int[LENGTH];
        bind(keys,NAVIGATE,this::platforms);
        List<Item> tvs=List.of(header(TVS_HEADER),new Item(TvSetup.Brand.VIZIO.title,()->tvOptions(TvSetup.Brand.VIZIO,""))),
                boxes=List.of(header(STREAMING_HEADER),new Item(TvSetup.Brand.APPLE_TV.title,()->tvOptions(TvSetup.Brand.APPLE_TV,"")),
                        new Item(TvSetup.Brand.ROKU.title,()->tvOptions(TvSetup.Brand.ROKU,"")));
        boolean boxesFirst=!all && streaming;
        List<Item> items=new ArrayList<>(boxesFirst?boxes:tvs);items.addAll(boxesFirst?tvs:boxes);
        rows(keys,UNTESTED,items,"Pairing or some buttons may not work");
    }
    /** The page that lists the device being set up. */
    private void setupList(){
        if(setupBrand!=null && setupBrand.untested())untested();else platforms();
    }
    private void startAndroidScan() {
        addingDevice = true;
        cancel();
        try{WebOsDiscovery.lan(app);}catch(IOException failure){
            if(failure instanceof WebOsDiscovery.SearchFailure sf && (sf.stage==WebOsDiscovery.Stage.BLOCKED||sf.stage==WebOsDiscovery.Stage.UNAVAILABLE)){
                blockedAndroid=ForegroundSearch.ANDROID_SEARCH;
                ForegroundSearch request=ForegroundSearch.androidRemote(blockedAndroid);
                networkPaused(request,sf.stage,this::startAndroidScan,this::platforms);
            }else list("Android TV / Google TV",List.of(new Item("Search again",this::startAndroidScan)),
                    "Connect to Wi-Fi or Ethernet",this::platforms);
            return;
        }
        androidScanning = true;
        androidUntil = SystemClock.elapsedRealtime() + WebOsDiscovery.SETUP_MS;
        TvRemoteDevices.listen(androidFound);
        TvRemoteDevices.discovery(app, "pod-tv-pairing", true);
        androidResults(TvRemoteDevices.found(), true);
        main.postDelayed(scanEnded, WebOsDiscovery.SETUP_MS);
    }
    private void stopAndroidScan() {
        if (!androidScanning) return;
        androidScanning = false;
        main.removeCallbacks(scanEnded);
        TvRemoteDevices.unlisten(androidFound);
        TvRemoteDevices.discovery(app, "pod-tv-pairing", false);
    }
    private void finishAndroidScan() {
        if (!androidScanning) return;
        List<TvRemoteDevices.Found> found = TvRemoteDevices.found();
        stopAndroidScan();
        androidResults(found, false);
    }
    private void androidResults(List<TvRemoteDevices.Found> found, boolean scanning) {
        List<Item> rows = new ArrayList<>();
        for (TvRemoteDevices.Found tv : found) {
            if (!TvRemoteDevices.alreadyPaired(tv)) rows.add(new Item(tv.name, () -> beginAndroid(tv)));
        }
        String hint = rows.isEmpty() ? "No new TVs · Try the IP address" : "Choose a TV to request its code";
        if (scanning && TvRemoteDevices.discoveryFailed()) {
            stopAndroidScan();
            scanning = false;
            hint = "Couldn’t search for TVs";
        } else if (scanning) hint = countdown("Searching", androidUntil);
        rows.add(new Item("Enter IP address", this::androidManual));
        if (!scanning) rows.add(new Item("Search again", this::startAndroidScan));
        else rows.add(new Item("Cancel", this::platforms));
        list("Android TV / Google TV", rows, hint, this::platforms);
    }
    private void androidManual() {
        cancel();
        manualAndroid = true;
        manualPort = "6466";
        manualPage(false, "");
    }
    private void beginAndroid(TvRemoteDevices.Found tv) {
        cancel();
        if (TvRemoteDevices.alreadyPaired(tv)) { pairedMedia(tv.name); return; }
        final int generation = epoch;
        list("Android TV pairing", List.of(new Item("Cancel", this::platforms)),
                "Requesting a code from the TV…", this::startAndroidScan);
        androidPairing = new TvCodePairing(tv, null, this::enabled, new TvCodePairing.Listener() {
            public void enterCode() {
                if (generation == epoch && shown) androidCode(false, "Enter the six characters on your TV");
            }
            public void retryCode() {
                if (generation == epoch && shown) androidCode(false, "Code didn’t match. Try again.");
            }
            public void finished(String error) {
                if (generation != epoch || !shown) return;
                if (error.isEmpty()) { pairedMedia(tv.name); return; }
                cancel();
                list("Android TV pairing", List.of(new Item("Try again", () -> beginAndroid(tv)),
                        new Item("Search again", LgRemoteController.this::startAndroidScan)), error,
                        LgRemoteController.this::platforms);
            }
        });
        androidPairing.start();
    }
    private void androidCode(boolean letters, String hint) {
        actions.clear();
        int[] keys = new int[LENGTH];
        keys[0] = letters ? CODE_LETTERS : CODE_DIGITS;
        String[] labels = TvDevicePickerFace.keypadLabels(keys[0]);
        for (int i = 0; i < labels.length; i++) {
            String key = labels[i];
            if (i == 9) bind(keys, i+1, () -> androidCode(!letters, hint));
            else if (i == 11) {
                if (!code.isEmpty()) bind(keys, i+1, () -> {
                    code = code.substring(0, code.length()-1);
                    androidCode(letters, hint);
                });
            } else if (!key.isEmpty() && code.length() < 6) bind(keys, i+1, () -> {
                code += key;
                androidCode(letters, hint);
            });
        }
        if (code.length() == 6) bind(keys, SUBMIT, () -> {
            boolean sent = androidPairing != null && androidPairing.submit(code);
            code = "";
            if (sent) list("Checking code", List.of(new Item("Cancel", this::platforms)),
                    "Waiting for the TV", this::startAndroidScan);
            else startAndroidScan();
        });
        bind(keys, NAVIGATE, this::startAndroidScan);
        bind(keys, KEYPAD_CANCEL, this::startAndroidScan);
        display(new Frame(keys, "TV pairing code", "●".repeat(code.length()) + "—".repeat(6-code.length()),
                hint, new String[]{"Pair"}, "", "", false, false, 1, 1));
    }
    private void tvOptions(TvSetup.Brand brand,String target){
        addingDevice=true;cancel();setupBrand=brand;
        SamsungTvSetup.View view=new SamsungTvSetup.View(){
            public void searching(long until,List<SamsungTvSetup.Row> choices){show(countdown("Searching",until),choices);}
            public void show(String status,List<SamsungTvSetup.Row> choices){
                List<Item> items=new ArrayList<>();
                for(SamsungTvSetup.Row choice:choices)items.add(new Item(choice.title(),choice.select()));
                if(tvSetup.blockedTarget()!=null)
                    addResumeChoices(items,items.size(),()->ForegroundSearch.setup(brand,tvSetup.blockedTarget()));
                if(status.startsWith("Choose Allow"))items.add(new Item("Cancel",LgRemoteController.this::setupList));
                else if(!status.startsWith("Saving")){
                    items.add(new Item("Enter IP address",()->{cancel();manualBrand=brand;
                        manualPort=Integer.toString(SamsungTv.PORT);manualPage(false,"");}));
                    if(!status.startsWith("Searching"))items.add(new Item(tvSetup.searchAgainLabel(),tvSetup::searchAgain));
                    else items.add(new Item("Cancel",LgRemoteController.this::setupList));
                }
                list(brand.title,items,status,LgRemoteController.this::setupList);
            }
            public void saved(String id){selected=id;devices();}
            public void code(String hint,int length,java.util.function.Consumer<String> submit){digits("",length,hint,submit);}
        };
        tvSetup=brand.setup(app,WORK,view);
        if(target.isEmpty())tvSetup.search();else tvSetup.pair(target);
    }
    private void digits(String typed,int length,String hint,java.util.function.Consumer<String> submit){
        actions.clear();int[] keys=new int[LENGTH];keys[0]=NAME_ENTRY;
        String[] labels={"Pair","1","2","3","4","5","6","7","8","9","","0","⌫"};
        for(int i=1;i<labels.length;i++){
            String digit=labels[i];
            if(i==12){if(!typed.isEmpty())bind(keys,i,()->digits(typed.substring(0,typed.length()-1),length,hint,submit));}
            else if(!digit.isEmpty() && typed.length()<length)bind(keys,i,()->digits(typed+digit,length,hint,submit));
        }
        if(typed.length()==length)bind(keys,SUBMIT,()->submit.accept(typed));
        bind(keys,NAVIGATE,this::setupList);
        bind(keys,KEYPAD_CANCEL,this::setupList);
        display(new Frame(keys,"TV pairing code","●".repeat(typed.length())+"—".repeat(length-typed.length()),hint,
                labels,"","",false,false,1,1));
    }
    private void pairedMedia(String name) {
        cancel();

        list("Device paired",List.of(new Item("Choose paired device",this::pairedList),
                new Item("Back to Remotes",this::devices)),name,this::pairedList);
    }
    private void connectAndroidRemote(){
        cancel();int generation=epoch;TvRemoteDevices.Device target=TvRemoteDevices.device(selected);
        if(target==null){devices();return;}
        VoiceTv.remember(app,selected);  // However its remote was opened
        hub("Connecting to Android TV…","Cancel",this::devices);
        try{WORK.execute(()->{
            try{
                WebOsDiscovery.lan(app);
                try(TvRemoteWire wire=TvRemoteDevices.openSavedRemote(target)){
                    if(epoch!=generation || !enabled())return;
                    androidSocket=wire;
                    if(epoch!=generation)return;
                    // The TV reports its own volume and power changes.
                    java.util.concurrent.atomic.AtomicBoolean waiting=new java.util.concurrent.atomic.AtomicBoolean();
                    wire.observe(()->{if(waiting.compareAndSet(false,true))main.post(()->{
                        waiting.set(false);
                        if(epoch==generation && androidSocket==wire && frame.keys()[0]==CONTROLS)androidControls();
                    });});
                    wire.startVisibleRemote();
                    main.post(()->{if(epoch==generation && enabled() && TvRemoteDevices.device(selected)==target){
                        senderNavigation(0,null);
                    }});
                    while(epoch==generation && enabled() && TvRemoteDevices.device(target.key())==target)wire.readVisibleRemote();
                }
            }catch(Exception failed){main.post(()->{
                if(epoch==generation)androidRemoteFailed(target,failed);
            });}
        });}catch(RejectedExecutionException busy){devices();}
    }
    private void androidRemoteFailed(TvRemoteDevices.Device target,Exception failed){
        if(lostBehindList())return;
        cancel();
        String why=failed instanceof WebOsDiscovery.SearchFailure sf?sf.stage.title:TvRemoteDevices.connectionFailure(failed);
        if(failed instanceof WebOsDiscovery.SearchFailure sf &&
                (sf.stage==WebOsDiscovery.Stage.BLOCKED || sf.stage==WebOsDiscovery.Stage.UNAVAILABLE)){
            android.util.Log.i("ToolkitTvSetup","android_remote_lan "+sf.stage.name());
            blockedAndroid=target.key();
            ForegroundSearch request=ForegroundSearch.androidRemote(blockedAndroid);
            networkPaused(request,sf.stage,this::connectAndroidRemote,this::devices);
        }else{
            String reason=why.replace(" · Retrying","");
            list("Android TV remote",List.of(new Item(reason,null),new Item("Connect again",this::connectAndroidRemote)),
                    "",this::devices);
        }
    }
    private void connectKeyRemote(){
        cancel();int generation=epoch;String id=selected;
        if(VoiceTv.saved(app,id))VoiceTv.remember(app,id);
        TvSetup.Brand brand=TvSetup.Brand.of(id);
        hub(brand==null?"Connecting over ADB…":"Connecting to "+brand.brief+"…","Cancel",this::devices);
        java.util.function.BooleanSupplier valid=()->epoch==generation && enabled() && (keyVisit<0 || keyVisit==visits);
        KeyRemote remote=KeyRemote.forDevice(app,id,valid,()->main.post(()->{if(epoch==generation)appleChanged();}));keyRemote=remote;
        try{WORK.execute(()->{
            try{
                PowerState power=remote.open();
                main.post(()->{
                    if(epoch!=generation || !enabled())return;
                    reportedPower=power;
                    senderNavigation(0,null);
                    keepLive();
                });
            }catch(Exception failed){main.post(()->{if(epoch==generation)keyRemoteFailed(failed);});}
        });}catch(RejectedExecutionException busy){devices();}
    }
    private long appleReopened;
    private CompanionWire appleLost;
    /** An Apple TV says when its power or volume changes, and can end a connection it thinks is idle. */
    private void appleChanged(){
        if(!(keyRemote instanceof AppleTv.Remote remote))return;
        CompanionWire lost=remote.lost();
        if(lost!=null){
            if(lost==appleLost)return; // Already reconnecting.
            appleLost=lost;
            long now=SystemClock.elapsedRealtime();
            if(now-appleReopened<LIVE_MS){keyRemoteFailed(new IOException());return;}
            appleReopened=now;
            sendKey(remote::open);
            return;
        }
        reportedPower=remote.power;
        if(frame.keys()[0]==CONTROLS)plainControls();
    }
    private void keyRemoteFailed(Exception failed){
        if(lostBehindList())return;
        cancel();
        if(failed instanceof WebOsDiscovery.SearchFailure sf && (sf.stage==WebOsDiscovery.Stage.BLOCKED || sf.stage==WebOsDiscovery.Stage.UNAVAILABLE)){
            blockedAndroid=selected;
            networkPaused(ForegroundSearch.androidRemote(selected),sf.stage,this::connectKeyRemote,this::devices);
            return;
        }
        if(selected.startsWith(AdbMediaDevices.PREFIX)){
            if(failed instanceof AdbMediaNetwork.ConsentRequired){trustNetwork("");return;}
            String reason=failed instanceof AdbMediaWire.NotAuthorized?"Authorize it again in ADB devices":
                    failed instanceof WebOsDiscovery.SearchFailure sf?sf.stage.title:"Check the device and network";
            list("ADB remote",List.of(new Item(reason,null),new Item("Connect again",this::connectKeyRemote)),"",this::devices);
            return;
        }
        TvSetup.Brand brand=TvSetup.Brand.of(selected);
        if(brand==TvSetup.Brand.FIRE_TV || brand==TvSetup.Brand.APPLE_TV || brand==TvSetup.Brand.VIZIO){
            boolean again=failed instanceof FireTv.PairAgain || failed instanceof CompanionWire.PairAgain || failed instanceof VizioTv.PairAgain;
            String reason=again?brand.brief+" needs pairing again":failed instanceof VizioTv.Declined?brand.brief+" declined that button"
                    :failed instanceof WebOsDiscovery.SearchFailure sf?sf.stage.title:
                    "Check the "+brand.brief+" and network";
            list(remoteTitle(selected),List.of(new Item(reason,null),again?
                    new Item("Pair again",()->tvOptions(brand,selected)):new Item("Connect again",this::connectKeyRemote)),
                    "",this::devices);
            return;
        }
        boolean off=failed instanceof RokuTv.ControlOff;
        String reason=off?RokuSetup.CONTROL_OFF:failed instanceof WebOsDiscovery.SearchFailure sf?sf.stage.title:
                unreachable(failed)?"Check the Roku and network":"Roku unavailable · Add it again if moved";
        list("Roku remote",List.of(new Item(reason,null),new Item("Connect again",this::connectKeyRemote)),
                off?"Roku Settings › System › Advanced":"",this::devices);
    }
    /** ADB can't prove which device answers, so its owner confirms the address after a restart or a network change. */
    private void trustNetwork(String problem){
        AdbMediaDevices.Device device=AdbMediaDevices.device(selected);
        AdbMediaNetwork lan;
        try{lan=AdbMediaNetwork.current(app);}
        catch(IOException | SecurityException unavailable){lan=null;}
        if(device==null || lan==null){devices();return;}
        AdbMediaNetwork shown=lan;
        if(device.host.contains(":")){ // Too long to show in full here.
            list("ADB remote",List.of(new Item("Trust its address in ADB devices",null),new Item("Connect again",this::connectKeyRemote)),
                    "",this::devices);
            return;
        }
        list("Trust this network?",List.of(new Item(device.host+":"+device.port+" · "+shown.transport,null),new Item("Trust network",()->{
            cancel();int generation=epoch;
            hub("Connecting over ADB…","Cancel",this::devices);
            try{WORK.execute(()->{
                boolean trusted;
                try{AdbMediaDevices.trust(device,shown);trusted=true;}catch(IOException changed){trusted=false;}
                boolean go=trusted;
                main.post(()->{
                    if(epoch!=generation || !this.shown)return;
                    if(go)connectKeyRemote();else trustNetwork("Network changed · Check it again");
                });
            });}catch(RejectedExecutionException busy){devices();}
        }),new Item("Cancel",this::devices)),problem.isEmpty()?"Not encrypted · Check the device’s IP first":problem,this::devices);
    }
    private void rokuKey(String key){
        if(keyRemote instanceof RokuTv.Remote remote)sendKey(()->remote.press(key));
    }
    /** The visit to the remote that the key being sent belongs to, or -1. Leaving the remote stops a key that is still connecting. */
    private volatile int keyVisit=-1;
    private void sendKey(LanSetup.Job press){
        int generation=epoch,visit=visits;long queued=SystemClock.elapsedRealtime();
        try{navigationKeys.execute(()->{
            if(epoch!=generation || visit!=visits || !RemoteTap.fresh(queued) || !enabled())return;
            keyVisit=visit;
            try{press.run();}
            catch(Exception failed){if(visit==visits)main.post(()->{if(epoch==generation && visit==visits)keyRemoteFailed(failed);});}
            finally{keyVisit=-1;}
        });}catch(RejectedExecutionException busy){/* Ignore excess taps. */}
    }
    private boolean secondPowerTap(){
        boolean again=lastPowerDevice.equals(selected) && SystemClock.uptimeMillis()-lastPowerPress
                <=android.view.ViewConfiguration.getDoubleTapTimeout();
        if(!again)rememberPowerPress();
        return again;
    }
    /** Volume, channels, inputs and power, for TVs that run Roku. */
    private void rokuControls(){
        actions.clear();int[] keys=new int[LENGTH];keys[0]=CONTROLS;
        bind(keys,DEVICE,this::picker);bind(keys,NAVIGATE,()->senderNavigation(0,null));
        bind(keys,VOL_UP,()->rokuKey("VolumeUp"));bind(keys,VOL_DOWN,()->rokuKey("VolumeDown"));
        bind(keys,LgRemotePanel.MUTE,()->rokuKey("VolumeMute"));
        bind(keys,LgRemotePanel.CHANNEL_UP,()->rokuKey("ChannelUp"));bind(keys,LgRemotePanel.CHANNEL_DOWN,()->rokuKey("ChannelDown"));
        bind(keys,NUMBERS,()->channelPage("",".",this::rokuControls,number->{
            if(keyRemote instanceof RokuTv.Remote remote)sendKey(()->remote.channel(number));
            rokuControls();
        }));
        bind(keys,LgRemotePanel.INPUT,this::rokuInputs);
        bind(keys,POWER,this::rokuPower);
        bindMedia(keys);
        display(new Frame(keys,"Remotes",label(),"",new String[0],"","",false,false,1,1).withPower(reportedPower));
    }
    private void rokuInputs(){
        List<Item> rows=new ArrayList<>();
        for(String[] input:new String[][]{{"Live TV","InputTuner"},{"HDMI 1","InputHDMI1"},{"HDMI 2","InputHDMI2"},{"HDMI 3","InputHDMI3"},
                {"HDMI 4","InputHDMI4"},{"AV","InputAV1"}})
            rows.add(new Item(input[0],()->{rokuKey(input[1]);rokuControls();}));
        list("Choose input",rows,"Choose an input your TV has",this::rokuControls);
    }
    private void rokuPower(){
        int generation=epoch;
        if(!(keyRemote instanceof RokuTv.Remote remote) || secondPowerTap())return;
        sendKey(()->{
            // Ask first, so one tap always does what the TV's current state needs.
            PowerState now=remote.open();
            remote.press(now==PowerState.ON?"PowerOff":now==PowerState.STANDBY?"PowerOn":"Power");
            main.post(()->{
                if(epoch!=generation)return;
                commands++;reportedPower=now==PowerState.ON?PowerState.STANDBY:now==PowerState.STANDBY?PowerState.ON:PowerState.UNKNOWN;
                if(frame.keys()[0]==CONTROLS)rokuControls();
            });
        });
    }
    private void vizioKey(LanSetup.Job press){if(keyRemote instanceof VizioTv.Remote)sendKey(press);}
    /** Volume, channels, Source (the next input) and power, for a Vizio TV. It has no number keys or input list. */
    private void vizioControls(){
        if(!(keyRemote instanceof VizioTv.Remote tv)){devices();return;}
        actions.clear();int[] keys=new int[LENGTH];keys[0]=CONTROLS;
        bind(keys,DEVICE,this::picker);bind(keys,NAVIGATE,()->senderNavigation(0,null));
        bindTap(keys,VOL_UP,()->vizioKey(()->tv.volume(android.view.KeyEvent.KEYCODE_VOLUME_UP)));
        bindTap(keys,VOL_DOWN,()->vizioKey(()->tv.volume(android.view.KeyEvent.KEYCODE_VOLUME_DOWN)));
        bindTap(keys,LgRemotePanel.MUTE,()->vizioKey(()->tv.volume(android.view.KeyEvent.KEYCODE_VOLUME_MUTE)));
        bindTap(keys,LgRemotePanel.CHANNEL_UP,()->vizioKey(()->tv.channel(true)));
        bindTap(keys,LgRemotePanel.CHANNEL_DOWN,()->vizioKey(()->tv.channel(false)));
        bindTap(keys,LgRemotePanel.INPUT,()->vizioKey(tv::nextInput));
        bind(keys,POWER,()->vizioPower(tv));
        bindMedia(keys);
        display(new Frame(keys,"Remotes",label(),"",new String[0],"","",false,false,1,1).withPower(reportedPower));
        controlsEpoch=epoch;
    }
    private void vizioPower(VizioTv.Remote tv){
        int generation=epoch;
        if(secondPowerTap())return;
        sendKey(()->{
            PowerState next=tv.switchPower();
            main.post(()->{
                if(epoch!=generation)return;
                commands++;reportedPower=next;
                if(frame.keys()[0]==CONTROLS)vizioControls();
            });
        });
    }
    private void networkPaused(ForegroundSearch request,WebOsDiscovery.Stage stage,Runnable retry,Runnable back){
        String status=stage==WebOsDiscovery.Stage.BLOCKED?"Network access paused":stage.title;
        List<Item> items=new ArrayList<>(List.of(new Item(status,null),new Item(request.savedRemote()?"Connect again":"Search again",retry)));
        if(request.savedRemote()){
            // A saved remote reconnects on this Pod page, which closes when a display connects: one way, as before.
            boolean pod=!ExternalDisplayMonitor.isExternalOrMiracastActive(app) && !onPodActivity;
            items.add(1,pod?new Item(CONTINUE_ON_POD,()->continueOnPod(request)):new Item(OPEN_ON_DISPLAY,()->openOnDisplay(request)));
        }else addResumeChoices(items,1,()->request);
        // Android's Low Power Standby is what pauses Toolkit's network in the background: offer to turn it off.
        if(stage==WebOsDiscovery.Stage.BLOCKED && LowPowerStandby.state(app)==1 && LowPowerStandby.canChange(app))
            items.add(new Item(LowPowerStandby.TURN_OFF,()->turnOffStandby(request,retry,back)));
        list(request.title(),items,"",back);
    }
    private void turnOffStandby(ForegroundSearch request,Runnable retry,Runnable back){
        int generation=epoch;
        list(request.title(),List.of(new Item("Turning off Low Power Standby…",null)),"",back);
        LowPowerStandby.set(app,false,why->{
            if(!shown || epoch!=generation)return;
            List<Item> items=new ArrayList<>(List.of(new Item(why==null?"Low Power Standby is off":why,null),
                    new Item(request.savedRemote()?"Connect again":"Search again",retry)));
            list(request.title(),items,why==null?LowPowerStandby.STILL_PAUSED:"",back);
        });
    }
    /** A paused or missing network, which TV remotes show as Network access paused. */
    private static boolean paused(Exception failure){
        return failure instanceof WebOsDiscovery.SearchFailure sf
                && (sf.stage==WebOsDiscovery.Stage.BLOCKED || sf.stage==WebOsDiscovery.Stage.UNAVAILABLE);
    }
    /**
     * The ways past a paused network: this Pod's page in front (Continue on Pod), or Toolkit on a display. With a display
     * connected, or on the Pod page that is already in front, only the display.
     */
    private void addResumeChoices(List<Item> items,int at,java.util.function.Supplier<ForegroundSearch> request){
        boolean external=ExternalDisplayMonitor.isExternalOrMiracastActive(app);
        if(!external && !onPodActivity)items.add(at++,new Item(CONTINUE_ON_POD,()->continueOnPod(request.get())));
        items.add(at,new Item(OPEN_ON_DISPLAY,()->openOnDisplay(request.get())));
    }
    static final String CONTINUE_ON_POD="Continue on Pod",OPEN_ON_DISPLAY="Open setup on display";
    /** Volume, mute and power for a Fire TV, an ADB device or an Apple TV. Only an Apple TV reports them, and it has no mute. */
    private void plainControls(){
        KeyRemote remote=keyRemote;
        if(remote==null){devices();return;}
        actions.clear();int[] keys=new int[LENGTH];keys[0]=CONTROLS;
        bind(keys,DEVICE,this::picker);bind(keys,NAVIGATE,()->{note="";senderNavigation(0,null);});
        AppleTv.Remote apple=remote instanceof AppleTv.Remote tv?tv:null;
        if(apple==null || apple.volume){
            bindTap(keys,VOL_UP,()->plainVolume(remote,android.view.KeyEvent.KEYCODE_VOLUME_UP));
            bindTap(keys,VOL_DOWN,()->plainVolume(remote,android.view.KeyEvent.KEYCODE_VOLUME_DOWN));
        }
        if(apple==null)bindTap(keys,LgRemotePanel.MUTE,()->plainVolume(remote,android.view.KeyEvent.KEYCODE_VOLUME_MUTE));
        dpadChannels(keys);
        bindTap(keys,POWER,()->{if(!secondPowerTap())sendKey(remote::power);});
        bindMedia(keys);
        display(new Frame(keys,"Remotes",label(),note,new String[0],apple==null || apple.level<0?"":Integer.toString(apple.level),"",
                false,false,1,1).withPower(reportedPower));
        controlsEpoch=epoch;
    }
    private void plainVolume(KeyRemote remote,int key){
        int generation=epoch;
        sendKey(()->{
            boolean accepted=true;
            try{remote.volume(key);}catch(YouTubeTvWire.Rejected | UnsupportedOperationException refused){accepted=false;}
            TvSetup.Brand brand=TvSetup.Brand.of(selected);
            String result=accepted || brand==null?"":brand.brief+" declined volume";
            main.post(()->{
                if(epoch!=generation || note.equals(result))return;
                note=result;
                if(frame.keys()[0]==CONTROLS)plainControls();
            });
        });
    }
    private void dpadChannels(int[] keys){
        bindTap(keys,LgRemotePanel.DPAD_UP,()->sendSenderKey(WebOsWire.NavKey.UP,0));
        bindTap(keys,LgRemotePanel.DPAD_DOWN,()->sendSenderKey(WebOsWire.NavKey.DOWN,0));
    }
    private void androidControls(){
        TvRemoteWire wire=androidSocket;
        if(wire==null){devices();return;}
        actions.clear();int[] keys=new int[LENGTH];keys[0]=CONTROLS;
        bind(keys,DEVICE,this::picker);bind(keys,NAVIGATE,()->senderNavigation(0,null));
        if(wire.hasVolumeControls()){
            bind(keys,VOL_UP,()->androidVolume(wire,android.view.KeyEvent.KEYCODE_VOLUME_UP));
            bind(keys,VOL_DOWN,()->androidVolume(wire,android.view.KeyEvent.KEYCODE_VOLUME_DOWN));
            bind(keys,LgRemotePanel.MUTE,()->androidVolume(wire,android.view.KeyEvent.KEYCODE_VOLUME_MUTE));
        }
        dpadChannels(keys);
        bind(keys,POWER,()->{if(!secondPowerTap())androidKey(wire,wire::pressPower);});
        bindMedia(keys);
        int level=wire.volume();
        display(new Frame(keys,"Remotes",label(),wire.power()==PowerState.STANDBY?"TV in standby":"Connected",new String[0],
                level<0?"":Integer.toString(level),"",false,wire.muted(),1,1).withPower(wire.power()));
    }
    private void androidVolume(TvRemoteWire wire,int key){androidKey(wire,()->wire.volumeKey(key));}
    private void androidKey(TvRemoteWire wire,LanSetup.Job press){
        int generation=epoch,visit=visits;long queued=SystemClock.elapsedRealtime();TvRemoteDevices.Device target=TvRemoteDevices.device(selected);
        if(target==null)return;
        try{navigationKeys.execute(()->{
            if(epoch!=generation || visit!=visits || !RemoteTap.fresh(queued) || !enabled() || androidSocket!=wire || TvRemoteDevices.device(target.key())!=target)return;
            try{press.run();}
            catch(Exception failed){main.post(()->{if(epoch==generation && visit==visits)androidRemoteFailed(target,failed);});}
        });}catch(RejectedExecutionException busy){/* Ignore excess taps. */}
    }
    private void senderNavigation(int origin,WebOsWire.NavKey held){
        repeatOrigin=origin;actions.clear();int[] keys=new int[LENGTH];keys[0]=NAV;
        bind(keys,DEVICE,this::picker);
        bind(keys,NAVIGATE,keyRemote instanceof VizioTv.Remote?this::vizioControls:keyRemote instanceof RokuTv.Remote?rokuTv()?this::rokuControls:this::devices
                :keyRemote!=null?this::plainControls:samsungSocket==null?this::androidControls:()->samsungControls(false));
        WebOsWire.NavKey[] buttons=WebOsWire.NavKey.values();
        for(int i=0;i<=WebOsWire.NavKey.HOME.ordinal();i++){
            int slot=2+i;WebOsWire.NavKey key=buttons[i];
            bindNavigationKey(keys,slot,()->{sendSenderKey(key,0);if(arrow(slot))senderNavigation(keys[slot],key);});
        }
        if(keyRemote==null){
            bind(keys,SELECT_START,this::startSelectContact);
            bind(keys,SELECT_END,this::endSelectContact);
        }
        if(keyRemote instanceof AppleTv.Remote){ /* Its remote has no Menu or Settings button. */ }
        else if(samsungSocket!=null || keyRemote!=null)bind(keys,MENU,()->sendSenderKey(WebOsWire.NavKey.MENU,0));
        else bind(keys,SETTINGS,()->sendSenderKey(TvSettingsButton.sendsMenu(app,selected)?WebOsWire.NavKey.MENU:WebOsWire.NavKey.SETTINGS,0));
        bindMedia(keys);
        if(origin!=0){
            keys[HOLD_ORIGIN]=origin;
            bind(keys,HOLD_STEP,()->{if(repeatOrigin==origin)sendSenderKey(held,origin);});
            bind(keys,HOLD_END,()->{if(repeatOrigin==origin)repeatOrigin=0;});
        }
        display(new Frame(keys,"Navigation",label(),"",new String[0],"","",false,false,1,1));
    }
    private void sendSenderKey(WebOsWire.NavKey key,int origin){
        if(selectContact!=null)return;
        TvRemoteWire android=androidSocket;SamsungTv samsung=samsungSocket;KeyRemote remote=keyRemote;String id=selected;int generation=epoch,visit=visits;
        TvRemoteDevices.Device target=TvRemoteDevices.device(id);
        long now=SystemClock.uptimeMillis();
        if(origin!=0 && (now-lastRepeat<REPEAT_MS-15 || navigationKeys.getActiveCount()!=0 || !navigationKeys.getQueue().isEmpty()))return;
        lastRepeat=now;
        long queued=SystemClock.elapsedRealtime();
        // Still this page, still held (a repeat), still in time: checked before the key and again in Samsung's lock.
        java.util.function.BooleanSupplier fresh=()->epoch==generation && visit==visits && RemoteTap.fresh(queued) && enabled()
                && (origin==0 || repeatOrigin==origin && SystemClock.uptimeMillis()-now<REPEAT_MS);
        try{navigationKeys.execute(()->{
            if(!fresh.getAsBoolean())return;
            keyVisit=visit;
            try{
                if(remote!=null)remote.press(key);
                else if(android!=null && target!=null && TvRemoteDevices.device(id)==target)android.navigation(key);
                else if(samsung!=null && SamsungTv.saved(app,id))samsung.click(switch(key){
                    case OK -> SamsungTv.Key.ENTER;case BACK -> SamsungTv.Key.RETURN;default -> SamsungTv.Key.valueOf(key.name());
                },()->fresh.getAsBoolean() && SamsungTv.saved(app,id));
            }catch(Exception lost){main.post(()->{
                if(epoch!=generation || visit!=visits || !enabled())return;
                if(remote!=null)keyRemoteFailed(lost);else if(android!=null && target!=null)androidRemoteFailed(target,lost);else samsungOffline("Connection lost");
            });}finally{keyVisit=-1;}
        });}catch(RejectedExecutionException busy){/* Drop excess repeats. */}
    }
    private void connectSamsung(){connectSamsung(false);}
    private void connectSamsung(boolean powerTap){
        connectSamsung(powerTap,false);
    }
    private void connectSamsung(boolean powerTap,boolean retryAfterWake){
        cancel();int generation=epoch;String id=selected;
        if(VoiceTv.saved(app,id))VoiceTv.remember(app,id);
        SamsungTv wire=new SamsungTv();samsungSocket=wire;
        standby("Connecting to Samsung TV…",ConnectionButton.CANCEL);
        if(powerTap)wakeIfSilent(wire);
        try{WORK.execute(()->{
            try{
                wire.connectSaved(app,id);
                wire.whenDisconnected(()->main.post(()->{
                    if(shown && epoch==generation && samsungSocket==wire && enabled() && SamsungTv.saved(app,id))
                        samsungOffline("TV disconnected");
                }));
                main.post(()->{
                    if(epoch!=generation || !enabled() || !SamsungTv.saved(app,id)){wire.close();return;}
                    samsungControls(false);
                    if(powerTap)samsungPower();else refreshSamsungPower();
                    keepLive();
                });
            }catch(Exception unavailable){wire.close();main.post(()->{
                if(epoch!=generation)return;
                samsungSocket=null;
                android.util.Log.i("ToolkitTvSetup","samsung_remote "+SamsungTv.category(unavailable));
                if(paused(unavailable)){
                    blockedAndroid=id;
                    networkPaused(ForegroundSearch.androidRemote(id),((WebOsDiscovery.SearchFailure)unavailable).stage,
                            ()->connectSamsung(powerTap,retryAfterWake),this::devices);
                }
                else if(powerTap && unreachable(unavailable))requestWake();
                else if(retryAfterWake && unreachable(unavailable))scheduleWakeConnect();
                else if(!powerTap && unreachable(unavailable))samsungOffline("No answer · Make sure the TV is fully on");
                else standby(SamsungTv.problem(unavailable,"Couldn’t connect · Check the TV and Wi-Fi"),ConnectionButton.CONNECT);
            });}
        });}catch(RejectedExecutionException busy){devices();}
    }
    private void samsungOffline(String message){
        if(lostBehindList())return;
        returnToRemote(message);
        readSamsungReport(true,info->{
            reportedPower=lastCheck=info.power();
            if(frame.keys()[0]==STANDBY)standby(reportedPower==PowerState.STANDBY?"TV reports standby":message,ConnectionButton.CONNECT);
        });
        keepLive();
    }
    private void readSamsungReport(boolean remember,java.util.function.Consumer<SamsungTv.Info> done){
        cancelSamsungReport();
        String id=selected;int generation=epoch;
        java.util.function.BooleanSupplier current=()->epoch==generation && enabled() && SamsungTv.saved(app,id);
        YouTubeTvWire.Call call=new YouTubeTvWire.Call(3200,current);samsungReport=call;
        try{WORK.execute(()->{
            SamsungTv.Info result=SamsungTv.Info.UNKNOWN;
            try(call){
                result=SamsungTv.readInfo(app,id,call);
                if(remember){
                    String wifi=result.wired()?"":result.wifi();
                    TvWake.rememberReported(app,id,new TvWake.Adapters(wifi,result.ethernet()),result.activeMac(),
                            ()->!call.closed() && current.getAsBoolean());
                }
            }catch(Exception unavailable){ /* Optional information does not stop remote keys. */ }
            SamsungTv.Info info=result;
            main.post(()->{
                if(samsungReport!=call)return;
                samsungReport=null;
                if(shown && selected.equals(id) && current.getAsBoolean())done.accept(info);
            });
        });}catch(RejectedExecutionException busy){call.close();samsungReport=null;done.accept(SamsungTv.Info.UNKNOWN);}
    }
    private void refreshSamsungPower(){
        readSamsungReport(true,info->showPower(info.power()));
    }
    private void samsungControls(boolean nav){
        actions.clear();int[] keys=new int[LENGTH];keys[0]=nav?NAV:CONTROLS;bind(keys,DEVICE,this::picker);
        if(nav){senderNavigation(0,null);return;}
        {
            samsungButton(keys,VOL_UP,SamsungTv.Key.VOLUP);samsungButton(keys,VOL_DOWN,SamsungTv.Key.VOLDOWN);
            samsungButton(keys,LgRemotePanel.MUTE,SamsungTv.Key.MUTE);samsungButton(keys,LgRemotePanel.INPUT,SamsungTv.Key.SOURCE);
            bind(keys,PICK_INPUT,this::samsungInputs);
            samsungButton(keys,LgRemotePanel.CHANNEL_UP,SamsungTv.Key.CHUP);samsungButton(keys,LgRemotePanel.CHANNEL_DOWN,SamsungTv.Key.CHDOWN);
            bind(keys,NUMBERS,this::samsungChannel);
            bind(keys,POWER,()->{if(!justWoken())samsungPower();});
            bindMedia(keys);
        }
        bind(keys,NAVIGATE,()->samsungControls(!nav));
        display(new Frame(keys,nav?"Navigation":"Remotes",label(),nav?"":"Hold Source to choose",new String[0],"","",true,false,1,1).withPower(reportedPower));
    }
    private void samsungInputs(){
        SamsungTv wire=samsungSocket;
        List<Item> rows=new ArrayList<>();
        for(SamsungTv.Key key:List.of(SamsungTv.Key.TV,SamsungTv.Key.HDMI1,SamsungTv.Key.HDMI2,SamsungTv.Key.HDMI3,SamsungTv.Key.HDMI4))
            rows.add(new Item(key==SamsungTv.Key.TV?"Live TV":key.name().replace("HDMI","HDMI "),()->{
                samsungKey(wire,key);samsungControls(false);
            }));
        list("Choose input",rows,"Some models only use Source",()->samsungControls(false));
    }
    private void samsungPower(){
        SamsungTv wire=samsungSocket;String id=selected;int generation=epoch,visit=visits;long queued=SystemClock.elapsedRealtime();
        if(wire==null || (lastPowerDevice.equals(selected) && SystemClock.uptimeMillis()-lastPowerPress
                <=android.view.ViewConfiguration.getDoubleTapTimeout()))return;
        rememberPowerPress();
        cancelSamsungReport();reportedPower=PowerState.UNKNOWN;
        standby("Sending power key…",ConnectionButton.WAIT,"Sending…");
        try{navigationKeys.execute(()->{
            boolean sent=false;
            try{if(epoch==generation && visit==visits && RemoteTap.fresh(queued) && enabled() && SamsungTv.saved(app,id)){
                wire.click(SamsungTv.Key.POWER,()->epoch==generation && visit==visits && enabled() && SamsungTv.saved(app,id));sent=true;
            }}catch(Exception unavailable){ /* A TV may disconnect while turning off. */ }
            final boolean written=sent;
            main.post(()->{
                if(epoch!=generation || visit!=visits || !enabled())return;
                // Retain the session if the TV keeps its remote channel open.
                if(written && wire.client!=null && wire.client.isOpen()){
                    samsungControls(false);
                    refreshSamsungPower();
                }
                else returnToRemote("Power key unconfirmed");
            });
        });}catch(RejectedExecutionException busy){samsungControls(false);}
    }
    /** Type a channel number. TVs write a second part as 5-1 or 5.1. */
    private void channelPage(String typed,String separator,Runnable back,java.util.function.Consumer<String> watch){
        actions.clear();
        int[] keys=new int[LENGTH];keys[0]=NAME_ENTRY;
        String[] labels={"Watch","1","2","3","4","5","6","7","8","9",separator,"0","⌫"};
        for(int i=1;i<labels.length;i++){
            boolean erase=i==12;
            String next=!erase?typed+labels[i]:typed.isEmpty()?typed:typed.substring(0,typed.length()-1);
            if(erase?!typed.isEmpty():next.matches("[0-9]{1,4}([-.][0-9]{0,3})?"))
                bind(keys,i,()->channelPage(next,separator,back,watch));
        }
        if(typed.matches("[0-9]{1,4}([-.][0-9]{1,3})?"))bind(keys,SUBMIT,()->watch.accept(typed));
        bind(keys,NAVIGATE,back);
        display(new Frame(keys,label(),typed,"",labels,"","",false,false,1,1));
    }
    private void samsungChannel(){
        SamsungTv wire=samsungSocket;String id=selected;
        channelPage("","-",()->samsungControls(false),number->{
            int generation=epoch,visit=visits;
            samsungSend(()->wire.typeChannel(number,()->epoch==generation && visit==visits && enabled() && SamsungTv.saved(app,id)));
            samsungControls(false);
        });
    }
    private void samsungButton(int[] keys,int slot,SamsungTv.Key key){
        SamsungTv wire=samsungSocket;
        bind(keys,slot,()->samsungKey(wire,key));
    }
    private void samsungKey(SamsungTv wire,SamsungTv.Key key){
        String id=selected;int generation=epoch,visit=visits;
        samsungSend(()->wire.click(key,()->epoch==generation && visit==visits && enabled() && SamsungTv.saved(app,id)));
    }
    private void samsungSend(LanSetup.Job press){
        SamsungTv wire=samsungSocket;String id=selected;int generation=epoch,visit=visits;long queued=SystemClock.elapsedRealtime();
        try{navigationKeys.execute(()->{
            if(epoch!=generation || visit!=visits || !RemoteTap.fresh(queued) || !enabled() || wire==null || !SamsungTv.saved(app,id))return;
            try{press.run();}catch(Exception lost){main.post(()->{if(epoch==generation && visit==visits)samsungOffline("Connection lost");});}
        });}catch(RejectedExecutionException busy){/* Drop excess input. */}
    }
    /** Media Controls opens this for a receiver it can play. */
    void mediaOptions(ManualMediaAddress.Kind kind){
        if(!enabled())return;
        cancel();addingDevice=false;mediaSetup=true;
        int generation=epoch;
        receiverSearch=new MediaReceiverSearch(app,(found,status)->{
            if(!shown || epoch!=generation || !enabled())return;
            mediaResults(kind,found,status);
        });
        mediaResults(kind,List.of(),"");
        receiverSearch.start(kind);
    }
    private void mediaResults(ManualMediaAddress.Kind kind,List<MediaReceiverSearch.Found> found,String status){
        ManualMediaAddress saved=ManualMediaAddress.read(app,kind);
        List<Item> items=new ArrayList<>();
        items.add(new Item(saved==null?"Enter IP address":!saved.path().isEmpty()?"Use discovery port":"Edit address",()->{
            cancel();
            mediaKind=kind;
            manualIp=saved==null?"":saved.host();
            manualPort=Integer.toString(saved==null || !saved.path().isEmpty()?kind.defaultPort:saved.port());
            manualPage(false,"");
        }));
        for(MediaReceiverSearch.Found result:found)items.add(new Item(result.label(),()->{
            cancel();
            list("Use for media?",List.of(new Item("Use this receiver",()->mediaSave(kind,result.address())),
                    new Item("Cancel",()->mediaOptions(kind))),result.address().host(),()->mediaOptions(kind));
        }));
        if(!status.isEmpty())items.add(new Item("Search again",()->mediaOptions(kind)));
        if(saved!=null)items.add(new Item("Forget address",()->{cancel();list("Forget address?",
                List.of(new Item("Forget",()->{ManualMediaAddress.save(app,kind,null);mediaOptions(kind);}),
                        new Item("Cancel",()->mediaOptions(kind))),saved.host(),()->mediaOptions(kind));}));
        // Leaving stops the search first and shows no rows while Media Controls opens, so nothing repaints or is tapped meanwhile.
        // Its chevron does nothing meanwhile, so a second tap can't queue another return.
        Runnable leave=()->{cancel();list(kind.title,List.of(),"Opening Media Controls…",null);mediaControls.run();};
        if(status.isEmpty())items.add(new Item("Cancel",leave));
        blockedMedia=WebOsDiscovery.Stage.BLOCKED.title.equals(status)?kind:null;
        if(blockedMedia!=null)addResumeChoices(items,0,()->new ForegroundSearch(kind,""));
        String hint=status.isEmpty()?countdown("Searching",receiverSearch.until):status;
        if("Search finished".equals(status))hint=found.isEmpty()?(kind==ManualMediaAddress.Kind.SAMSUNG?
                "No TVs found · Open YouTube on the TV":"None found · Try the IP address"):"Choose a receiver for Media Controls";
        list(kind.title,items,hint,leave);
    }
    private void mediaSave(ManualMediaAddress.Kind kind,ManualMediaAddress address){
        ManualMediaAddress.save(app,kind,address);
        cancel();
        list(kind.title,List.of(new Item("Back to Media Controls",mediaControls)),"Saved · Tap Choose source while it plays",mediaControls);
    }
    /** Where to return from a search that continues on the Pod or another display. */
    private Runnable setupHome(ForegroundSearch request){
        return request.media()!=null?()->mediaOptions(request.media()):request.savedRemote()?this::devices:
                request.brand()!=null && request.brand().untested()?this::untested:this::platforms;
    }
    /** These find their port themselves. */
    /** A streaming device or a Vizio TV, which finds its own port. */
    private boolean addressOnly(){return manualBrand!=null && (manualBrand.streaming() || manualBrand==TvSetup.Brand.VIZIO);}
    private void startManual(){
        cancel();manualPort=Integer.toString(WebOsEndpoint.DEFAULT_PORT);
        manualPage(false,"");
    }
    private void manualPage(boolean portPage,String error){
        actions.clear();int[] keys=new int[LENGTH];keys[0]=MANUAL;
        String value=portPage?manualPort:manualIp;
        for(int i=0;i<TvDevicePickerFace.DIGITS.length;i++){
            String digit=TvDevicePickerFace.DIGITS[i];
            if(portPage && ".".equals(digit))continue;
            if("⌫".equals(digit)?value.isEmpty():value.length()>=(portPage?5:15)&&!(portPage&&replacePort))continue;
            bind(keys,i+1,()->{
                String old=portPage?manualPort:manualIp;
                String next="⌫".equals(digit)?old.substring(0,Math.max(0,old.length()-1)):
                        (portPage && replacePort?"":old)+digit;
                if(portPage){manualPort=next;replacePort=false;}else manualIp=next;
                manualPage(portPage,"");
            });
        }
        if(!value.isEmpty())bind(keys,SUBMIT,()->{
            try{
                if(addressOnly()){tvOptions(manualBrand,WebOsDiscovery.address(manualIp).getHostAddress());return;}
                if(!portPage){
                    if(mediaKind==null)WebOsDiscovery.address(manualIp);
                    else ManualMediaAddress.parse(mediaKind,manualIp,manualPort,"");
                    replacePort=true;manualPage(true,"");return;
                }
                if(mediaKind!=null){
                    ManualMediaAddress.Kind kind=mediaKind;
                    ManualMediaAddress endpoint=ManualMediaAddress.parse(kind,manualIp,manualPort,"");
                    mediaSave(kind,endpoint);return;
                }
                if(manualBrand!=null){tvOptions(manualBrand,SamsungTv.endpoint(manualIp,manualPort));return;}
                if (manualAndroid) {
                    int port = WebOsEndpoint.port(manualPort, 65534);
                    beginAndroid(new TvRemoteDevices.Found("", manualIp, manualIp, port));
                    return;
                }
                WebOsEndpoint.port(manualPort,65535);
                if(pairing==null)pairing=new WebOsPairing(app,this::pairRows);
                pairing.manual(manualIp,manualPort);pairRows();
            }catch(IOException invalid){manualPage(portPage,invalid.getMessage());}
        });
        bind(keys,NAVIGATE,()->{if(portPage)manualPage(false,"");else if(manualBrand!=null)tvOptions(manualBrand,"");else if(manualAndroid)startAndroidScan();else if(mediaKind!=null)mediaOptions(mediaKind);else startPair();});
        String helper=portPage?"Default "+(manualBrand!=null?SamsungTv.PORT:manualAndroid?6466:mediaKind==null?WebOsEndpoint.DEFAULT_PORT:mediaKind.defaultPort)+" · type to replace":
                mediaKind!=null?"Use the receiver’s local IPv4 address":!addressOnly()?"Use the TV’s local IPv4 address":
                manualBrand==TvSetup.Brand.VIZIO?"Use the TV’s local IPv4 address":
                manualBrand==TvSetup.Brand.ROKU?"Roku Settings › Network › About":
                manualBrand==TvSetup.Brand.APPLE_TV?"Apple TV Settings › Network":"Settings › My Fire TV › About › Network";
        String title=portPage?(manualAndroid?"Remote port":mediaKind==null?"Secure port":mediaKind==ManualMediaAddress.Kind.CAST?"Cast port":"Discovery port"):
                addressOnly()?manualBrand.title+" IP address":mediaKind==null?"TV IP address":"Receiver IP address";
        display(new Frame(keys,title,value,error.isEmpty()?helper:error,
                new String[]{portPage?(mediaKind==null?"Pair":"Save"):!addressOnly()?"Next: port":manualBrand==TvSetup.Brand.ROKU?"Find Roku":"Get code"},"","",false,false,1,1));
    }
    private void startPair(){
        addingDevice=true;cancel();
        pairing=new WebOsPairing(app,this::pairRows);pairing.start();pairRows();
    }
    String blockedLgTarget() {
        return shown && enabled() && pairing != null && pairing.networkBlocked() ? pairing.retryTarget() : null;
    }
    ForegroundSearch blockedForegroundSearch(){
        if(!shown || !enabled())return null;
        if(!blockedAndroid.isEmpty())return blockedAndroid.equals(blockedApproval)?ForegroundSearch.lgApproval(blockedAndroid)
                :ForegroundSearch.androidRemote(blockedAndroid);
        if(tvSetup!=null && tvSetup.blockedTarget()!=null)return ForegroundSearch.setup(setupBrand,tvSetup.blockedTarget());
        if(blockedMedia!=null)return new ForegroundSearch(blockedMedia,"");
        String endpoint=blockedLgTarget();
        return endpoint==null?null:new ForegroundSearch(null,endpoint);
    }
    void retryInForeground(ForegroundSearch request) {
        if (!shown || !enabled()) return;
        cancel();
        mediaSetup=request.media()!=null;addingDevice=!mediaSetup && !request.savedRemote();
        if(addingDevice)streaming=request.streaming();else if(!mediaSetup)selected=request.androidId();
        Runnable back=setupHome(request);
        list(request.title(),List.of(new Item("Checking network access…",null),new Item("Cancel",back)),
                "Retrying on this Pod",back);
        waitForForegroundNetwork(request, epoch, 0);
    }
    private void waitForForegroundNetwork(ForegroundSearch request, int generation, int retry) {
        if (epoch != generation || !shown || !enabled()) return;
        try {
            WebOsDiscovery.lan(app);
        } catch (IOException unavailable) {
            if (retry < 3) {
                main.postDelayed(() -> waitForForegroundNetwork(request, generation, retry + 1), 300L << retry);
                return;
            }
        }
        if(ForegroundSearch.ANDROID_SEARCH.equals(request.androidId())){startAndroidScan();return;}
        if(request.savedRemote()){
            // A paused first LG approval asks the TV again right away, as its Request access tap did.
            if(request.approval() && WebOsDevices.keys(app).contains(selected) && !WebOsDevices.remoteApproved(app,selected)){
                VoiceTv.remember(app,selected);
                run(null,null,true);
                return;
            }
            if(savedKeyRemote(selected))connectStreaming();
            else if(savedRemote(selected))openSavedRemote();  // An LG or Samsung TV
            else devices();
            return;
        }
        if(request.brand()!=null){tvOptions(request.brand(),request.endpoint());return;}
        if(request.media()!=null){mediaOptions(request.media());return;}
        String endpoint=request.endpoint();
        if (endpoint.isEmpty()) { startPair(); return; }
        cancel();
        try {
            WebOsEndpoint target = WebOsEndpoint.parse(endpoint);
            manualIp = target.address().getHostAddress();
            manualPort = Integer.toString(target.port());
            pairing = new WebOsPairing(app, this::pairRows);
            pairing.manual(manualIp, manualPort);
            pairRows();
        } catch (IOException unavailable) {
            startPair();
        }
    }
    private void continueOnPod(ForegroundSearch request){
        if(!request.equals(blockedForegroundSearch()))return;
        showForegroundProgress(request);
        if(!ControlOverlayService.openForegroundSearch(this))foregroundUnavailable(request);
    }
    void showForegroundProgress(ForegroundSearch request){
        Runnable back=setupHome(request);
        list(request.title(),List.of(new Item("Opening setup on Pod…",null),new Item("Cancel",back)),
                "Waiting for the Pod widget to open",back);
    }
    void foregroundUnavailable(ForegroundSearch requested){
        if(!requested.equals(blockedForegroundSearch()))return;
        addingDevice=!mediaSetup && !requested.savedRemote();
        Runnable back=mediaSetup?setupHome(requested):this::devices;
        list(requested.title(),List.of(new Item("Couldn’t open setup on Pod",null),new Item("Open setup on display",
                ()->openOnDisplay(requested))),"",back);
    }
    private void openOnDisplay(ForegroundSearch requested){
        if(!enabled())return;
        long ticket=ControlOverlayService.queueTvSetup(app,requested);
        if(ticket==0){
            Runnable back=mediaSetup?setupHome(requested):this::devices;
            list(requested.title(),List.of(new Item("Couldn’t open setup on display",null)),
                    "Open "+(mediaSetup?"Media Controls":"Paired devices")+" in Toolkit",back);
            return;
        }
        showDisplayWait(requested,ticket,ExternalDisplayMonitor.isExternalOrMiracastActive(app));
    }
    void showDisplayWait(ForegroundSearch requested,long ticket,boolean connected){
        if(ticket==0 || !requested.equals(WidgetSetupHandoff.tvRequest(app,ticket)))return;
        Runnable home=setupHome(requested);
        Runnable back=()->{
            WidgetSetupHandoff.cancelTv(app,ticket);
            home.run();
        };
        long until=WidgetSetupHandoff.deadline(app);
        list(requested.title(),List.of(new Item("Cancel",back)),connected?"Opening setup on display…":countdown(WidgetSetupPolicy.HINT_TOP,until),back);
        int generation=epoch,tapped=taps;
        if(displayWait!=null)main.removeCallbacks(displayWait);
        displayWait=()->{
            displayWait=null;
            if(!shown || epoch!=generation || taps!=tapped)return;  // The page moved on (its own redraws don't count)
            // Unused when the time ran out: say so. Used (setup opened there) or replaced: back.
            if(WidgetSetupHandoff.endTv(app,ticket))displayEnded(requested);else home.run();
        };
        main.postDelayed(displayWait,Math.max(1,until-SystemClock.elapsedRealtime()));
    }
    /** The display wait ran out on this page: say so and offer another wait. Nothing opens by itself afterwards. */
    private void displayEnded(ForegroundSearch requested){
        Runnable home=setupHome(requested);
        list(requested.title(),List.of(new Item(DISPLAY_ENDED,null),new Item(WAIT_AGAIN,()->openOnDisplay(requested))),
                "Tap Wait again, then connect a display",home);
    }
    static final String DISPLAY_ENDED="Setup on the display ended",WAIT_AGAIN="Wait again";
    void resumeSavedRemote(String id){resumeSavedRemote(id,false);}
    /** False when this remote isn't showing that TV (nothing was sent). */
    boolean resumeSavedRemote(String id,boolean approval){
        if(!shown || !enabled() || !id.equals(selected) || !savedKeyRemote(id) && !savedRemote(id))return false;
        retryInForeground(approval && WebOsDevices.keys(app).contains(id)?ForegroundSearch.lgApproval(id):ForegroundSearch.androidRemote(id));
        return true;
    }
    private void pairRows(){
        if(pairing==null||!shown)return;
        if(!pairing.paired.isEmpty()){selected=pairing.paired;devices();return;}
        List<WebOsPairing.Row> shownRows;long until;boolean blocked;
        synchronized(pairing){shownRows=pairing.rows();until=pairing.searchUntil();blocked=pairing.networkBlocked();}
        boolean searching=until!=0;
        List<Item> items=new ArrayList<>();String hint=searching?countdown("Searching",until):"";
        for(WebOsPairing.Row r:shownRows){
            if(searching && r.id().endsWith(":info"))continue;
            if(hint.isEmpty())hint=r.detail();
            items.add(new Item(r.title(),r.id().endsWith(":info")?null:()->{if(pairing!=null)pairing.choose(r.id());}));
        }
        if (blocked) {
            addResumeChoices(items,Math.min(1,items.size()),()->new ForegroundSearch(null,blockedLgTarget()));
            if(!onPodActivity && !ExternalDisplayMonitor.isExternalOrMiracastActive(app))hint = "Continue here on the Pod, or on a display";
        }
        boolean found=shownRows.stream().anyMatch(r->r.id().contains(":host/"));
        if(searching || found || shownRows.stream().anyMatch(r->r.id().endsWith(":retry")))
            items.add(new Item("Enter IP address",this::startManual));
        if(found && !searching)items.add(new Item("Search again",this::startPair));
        if(searching)items.add(new Item("Cancel",this::platforms));
        list("LG webOS TV",items,hint,this::platforms);
    }
    private void select(String id){
        cancel();selected=id;
        if(!enabled()||!WebOsDevices.keys(app).contains(id)){devices();return;}
        VoiceTv.remember(app,id);
        if(WebOsDevices.remoteApproved(app,id)){run(null,null,false);return;}
        authorize();
    }
    private void authorize(){
        list("Remote access",List.of(new Item("Request access on this TV",()->run(null,null,true)),new Item("Reads active app · Opens inputs",null),new Item("Choose another device",this::picker)),
                "Volume, channels, inputs and navigation");
    }
    private void inputs(){
        inputs("Select a source on this TV");
    }
    private void inputs(String hint){
        List<Item> items=new ArrayList<>();
        items.add(new Item("Live TV",()->run(OPEN,LgRemoteStatus.LIVE_TV,false)));
        for(LgRemoteStatus.Input in:state.inputs)items.add(new Item(in.label(),()->run(WebOsWire.RemoteRequest.INPUT,in.id(),false)));
        list("Choose input",items,hint,this::controls);
    }
    private void learnLgWakeAddress(String id){
        if(!TvWake.needsLgLookup(app,id) || lgWakeLookup!=null)return;
        int generation=epoch;
        WebOsWire wire=new WebOsWire();lgWakeLookup=wire;
        lgWakeExpiry=wire::close;main.postDelayed(lgWakeExpiry,5500);
        java.util.function.BooleanSupplier current=()->epoch==generation && enabled() && WebOsDevices.remoteApproved(app,id);
        try{WORK.execute(()->{
            try(wire){
                JSONObject record=WebOsDevices.record(app,id);
                WebOsDevices.beginRemote(app,id,wire);
                String host=record.getString("host");connector.connect(wire,app,host,record.getString("pin"));
                if(!current.getAsBoolean())return;
                WebOsDevices.registerForNetworkInfo(wire,id,record);
                TvWake.Adapters adapters=TvWake.Adapters.fromLg(wire.request(NETWORK_INFO,null,current));
                if(adapters.empty())return;
                String mac="";
                try{mac=adapters.activeLg(wire.request(NETWORK_STATUS,null,current),WebOsEndpoint.parse(host).address().getHostAddress());}
                catch(Exception unsupported){ /* The owner can select a previously reported adapter. */ }
                TvWake.rememberReported(app,id,adapters,mac,current);
            }catch(Exception unavailable){ /* Manual wake setup remains available. */ }
            finally{
                WebOsDevices.endRemote(wire);
                main.post(()->{if(lgWakeLookup==wire)cancelLgLookup();});
            }
        });}catch(RejectedExecutionException busy){cancelLgLookup();}
    }
    private void powerOptions(){
        try{
            if(WebOsDevices.record(app,selected).has("power")){
                rememberPowerPress();
                run(POWER_OFF,null,false);
                return;
            }
            list("Allow TV power control?",List.of(new Item("Request TV approval",()->run(POWER_OFF,null,true)),
                    new Item("Cancel",this::controls)),"Approve on your LG TV to enable Power",this::controls);
        }catch(Exception unavailable){devices();}
    }
    private int controlsEpoch;
    /** A quick second tap arrives before the Pod shows the first one, so these keep their key during one connection. */
    private void bindTap(int[] keys,int slot,Runnable action){
        int[] before=frame.keys();
        if(before[0]!=CONTROLS || controlsEpoch!=epoch || before[slot]==0){bind(keys,slot,action);return;}
        keys[slot]=before[slot];actions.put(keys[slot],action);
    }
    private void controls(){
        actions.clear();int[] keys=new int[LENGTH];keys[0]=CONTROLS;bind(keys,DEVICE,this::picker);
        if(state.volume>=0){bindTap(keys,VOL_UP,()->run(UP,null,false));bindTap(keys,VOL_DOWN,()->run(DOWN,null,false));}
        if(state.muted!=null)bindTap(keys,LgRemotePanel.MUTE,()->run(WebOsWire.RemoteRequest.MUTE,Boolean.toString(!state.muted),false));
        if(state.live){bindTap(keys,LgRemotePanel.CHANNEL_UP,()->run(WebOsWire.RemoteRequest.CHANNEL_UP,null,false));bindTap(keys,LgRemotePanel.CHANNEL_DOWN,()->run(WebOsWire.RemoteRequest.CHANNEL_DOWN,null,false));
            bindTap(keys,NUMBERS,()->channelPage("","-",this::controls,number->run(OPEN_CHANNEL,number,false)));}
        if(!state.inputs.isEmpty()){
            bind(keys,PICK_INPUT,this::inputs);
            bindTap(keys,LgRemotePanel.INPUT,()->{LgRemoteStatus.Input next=state.next();if(next==null)inputs();else run(WebOsWire.RemoteRequest.INPUT,next.id(),false);});
        }
        bind(keys,POWER,this::powerOptions);
        bind(keys,NAVIGATE,()->{homeNext=false;run(POINTER,null,false);});
        bindMedia(keys);
        // Keep the current face while a command is in flight. Switching devices can still cancel it.
        if(active!=null)actions.keySet().removeIf(token->token!=keys[DEVICE] && token!=keys[LgRemotePanel.MEDIA]);
        String hint=note.isEmpty()&&!state.inputs.isEmpty()?"Hold Source to choose":note;
        display(new Frame(keys,"Remotes",label(),hint,new String[0],state.volume<0?"":Integer.toString(state.volume),
                state.label(),state.live,Boolean.TRUE.equals(state.muted),1,1).withPower(reportedPower));
        controlsEpoch=epoch;
        follow();
    }
    /** Why the D-pad is gray, or "" once it works. The page opens before the TV accepts the navigation connection. */
    private String padStatus="";
    /** Home was tapped while the D-pad was still connecting. */
    private boolean homeNext;
    private void navigationPage(String status){padStatus=status;navigationPage();}
    private void navigationPage(){navigationPage(0,null);}
    private void navigationPage(int origin,WebOsWire.NavKey direction){
        repeatOrigin=origin;
        actions.clear();int[] keys=new int[LENGTH];keys[0]=NAV;bind(keys,DEVICE,this::picker);
        WebOsWire.NavKey[] buttons=WebOsWire.NavKey.values();
        if(padStatus.isEmpty()){
            for(int i=0;i<=WebOsWire.NavKey.HOME.ordinal();i++){
                WebOsWire.NavKey key=buttons[i];
                int slot=2+i;
                bindNavigationKey(keys,slot,()->sendNavigation(key,arrow(slot)?keys[slot]:0));
            }
            bind(keys,SETTINGS,()->sendNavigation(WebOsWire.NavKey.SETTINGS,0));
            bindMedia(keys);
        }else bind(keys,2+WebOsWire.NavKey.HOME.ordinal(),this::openHome);
        if(origin!=0){
            keys[HOLD_ORIGIN]=origin;
            bind(keys,HOLD_STEP,()->repeatNavigation(direction,origin));
            bind(keys,HOLD_END,()->{if(repeatOrigin==origin)repeatOrigin=0;});
        }
        bind(keys,NAVIGATE,()->{
            if(active!=null){
                ++epoch;main.removeCallbacks(expiry);expiry=null;active=null;
            }
            releaseNavigation();controls();
        });
        display(new Frame(keys,"Navigation",label(),padStatus,new String[0],"","",false,false,1,1));
    }
    /** Home opens through the TV's app launcher, which doesn't need the navigation connection. */
    private void openHome(){
        if(active!=null){homeNext=true;navigationPage("Opening Home…");return;}
        WebOsWire tv=navigationControl;String id=selected;int generation=epoch,visit=visits;long queued=SystemClock.elapsedRealtime();
        if(tv==null)return;
        try{navigationKeys.execute(()->{
            if(!RemoteTap.fresh(queued))return;
            try{
                tv.request(OPEN,new JSONObject().put("id",LgRemoteStatus.HOME),()->epoch==generation && visit==visits && enabled() && WebOsDevices.remoteApproved(app,id));
            }catch(Exception failure){
                main.post(()->{
                    if(epoch!=generation||visit!=visits||tv!=navigationControl||lostBehindList())return;
                    if(failure instanceof WebOsWire.CommandDenied && !opensInputs(id)){releaseNavigation();allowOpening("Allow opening Home");}
                    else if(failure instanceof UnsupportedOperationException)navigationPage("TV declined Home");
                    else{releaseNavigation();note="Navigation disconnected";controls();}
                });
            }
        });}catch(RejectedExecutionException busy){ /* Home is already opening. */ }
    }
    private void allowOpening(String title){
        list(title,List.of(new Item("Request access on this TV",()->run(null,null,true)),
                new Item("Back to controls",this::controls)),"Your TV approves this once",this::controls);
    }
    private void sendNavigation(WebOsWire.NavKey key,int origin){
        WebOsWire socket=navigation;
        String id=selected;
        int generation=epoch,visit=visits;long queued=SystemClock.elapsedRealtime();
        if(socket==null)return;
        try{
            navigationKeys.execute(()->{
                try{
                    if(epoch!=generation || visit!=visits || !RemoteTap.fresh(queued) || !enabled()||!WebOsDevices.remoteApproved(app,id))return;
                    socket.navigate(key);
                }catch(Exception ended){
                    main.post(()->{
                        if(epoch!=generation||visit!=visits||socket!=navigation||lostBehindList())return;
                        releaseNavigation();note="Navigation disconnected";controls();
                    });
                }
            });
        }catch(RejectedExecutionException busy){return;}
        lastRepeat=SystemClock.uptimeMillis();
        navigationPage(origin,key);
    }
    private void repeatNavigation(WebOsWire.NavKey direction,int origin){
        long now=SystemClock.uptimeMillis();
        // A slow write drops a repeat. It must never build a backlog of movement.
        if(repeatOrigin!=origin || repeatInFlight!=0 || now-lastRepeat<REPEAT_MS-15
                || navigationKeys.getActiveCount()!=0 || !navigationKeys.getQueue().isEmpty())return;
        WebOsWire socket=navigation;
        if(socket==null)return;
        int generation=epoch,visit=visits;long queued=SystemClock.elapsedRealtime();String id=selected;
        lastRepeat=now;repeatInFlight=origin;
        try{
            navigationKeys.execute(()->{
                try{
                    if(repeatOrigin==origin && epoch==generation && visit==visits && SystemClock.elapsedRealtime()-queued<REPEAT_MS
                            && enabled() && WebOsDevices.remoteApproved(app,id))socket.repeatNavigation(direction);
                }catch(Exception ended){
                    main.post(()->{
                        if(epoch==generation && visit==visits && socket==navigation && !lostBehindList()){
                            releaseNavigation();note="Navigation disconnected";controls();
                        }
                    });
                }finally{main.post(()->{if(repeatInFlight==origin)repeatInFlight=0;});}
            });
        }catch(RejectedExecutionException busy){repeatInFlight=0;}
    }
    private static boolean containsAction(int[] keys,int action){
        for(int i=1;i<keys.length;i++)if(keys[i]==action)return true;
        return false;
    }
    void act(int token){
        if(!shown)return;
        // A settings change can be waiting on the main thread. Rebuild before accepting another tap.
        if(localVisit!=(!enabled())){devices();return;}
        if(!addingDevice&&!selected.isEmpty()&&!savedStreaming(selected)&&!savedRemote(selected)){devices();return;}
        if(DeviceListScroll.enabled(frame.keys())){
            int position=token-frame.keys()[DeviceListScroll.BASE];
            if(position>=0 && position<=DeviceListScroll.limit(DeviceListScroll.geometry(frame.keys()),frame.rows().length)){
                if(frame.keys()[DeviceListScroll.POS]!=token)scrollTo(frame,position);
                return;
            }
        }
        if(DeviceListScroll.enabled(frame.keys()) && !containsAction(frame.keys(),token))return;
        Runnable action=actions.get(token);
        if(action==null)return;
        mediaChosen=false;
        int[] keys=frame.keys();
        boolean irEnd=token==irReleaseToken || token==irCancelToken;  // An IR button's lift: it ticked when touched
        boolean navSilent=keys[0]==NAV && (token==keys[HOLD_STEP] || token==keys[HOLD_END] || token==keys[SELECT_END]);
        if(!irEnd && !navSilent){
            boolean held=keys[0]==NAV && token==keys[SELECT_START] || keys[0]==CONTROLS && token==keys[PICK_INPUT];
            if(keys[0]==NAV && keys[IR_RELEASE]==0)
                for(int i=2;i<=6;i++)if(arrow(i) && token==keys[ARROW_HOLD_BASE+i])held=true;
            if(keys[0]==PAIRED)
                for(int i=HOLD_FIRST;i<HOLD_FIRST+DeviceListScroll.SLOTS;i++)held|=keys[i]==token;
            HapticEngine.perform(app,held?HapticEngine.HOLD:HapticEngine.ACTION);
        }
        typing=keypad(keys[0]) && token!=keys[SUBMIT] && token!=keys[NAVIGATE] && token!=keys[KEYPAD_CANCEL];
        taps++;
        try{action.run();}finally{typing=false;}
    }
    /** Counts taps that ran an action. The page's own redraws (search results, countdowns) don't count. */
    private int taps;
    int taps(){return taps;}
    private void run(WebOsWire.RemoteRequest operation,String input,boolean grant){
        if(grant || !sendOverOpenConnection(operation,input))run(operation,input,grant,null);
    }
    private static final Set<WebOsWire.RemoteRequest> TAPS=EnumSet.of(UP,DOWN,WebOsWire.RemoteRequest.MUTE,
            WebOsWire.RemoteRequest.CHANNEL_UP,WebOsWire.RemoteRequest.CHANNEL_DOWN,OPEN_CHANNEL,WebOsWire.RemoteRequest.INPUT,OPEN);
    /** The connection that follows the TV also carries taps, so they don't wait for a new one. */
    private boolean sendOverOpenConnection(WebOsWire.RemoteRequest operation,String input){
        if(active!=null || !shown || !enabled() || state==null || follower==null || !TAPS.contains(operation))return false;
        WebOsWire tv=follower.open();
        if(tv==null)return false;
        String id=selected;int generation=epoch,visit=visits;long queued=SystemClock.elapsedRealtime();
        boolean source=operation==WebOsWire.RemoteRequest.INPUT;
        // Shown at once. What the TV reports next replaces it.
        LgRemoteStatus expected=source?state.withInput(input):
                operation==WebOsWire.RemoteRequest.MUTE?state.withMute(Boolean.parseBoolean(input)):null;
        try{navigationKeys.execute(()->{
            Exception failure=null;
            boolean expired=!RemoteTap.fresh(queued);
            if(!expired)try{issue(tv,id,generation,visit,operation,input);}catch(Exception failed){failure=failed;}
            Exception result=failure;
            main.post(()->{
                if(expected!=null && unconfirmed.remove(expected))commands++;
                if(!shown || epoch!=generation || !id.equals(selected) || !enabled())return;
                if(expired || !source || result!=null)tv.readAgain(); // A TV changing inputs still reports the earlier one.
                if(visit!=visits)return;
                if(expired){
                    if(frame.keys()[0]==CONTROLS){note="Button expired · Tap again";controls();}
                    return;
                }
                if(result==null || declined(id,operation,input,result))return;
                if(result instanceof WebOsWire.NotSent && RemoteTap.fresh(queued))run(operation,input,false,null);
                else if(frame.keys()[0]==CONTROLS){note="Change unconfirmed · Check TV";controls();}
            });
        });}catch(RejectedExecutionException busy){return true;} // Drop excess taps.
        if(expected!=null){commands++;unconfirmed.add(expected);state=expected;}
        note="";controls();
        return true;
    }
    /** Explains a refused command. False when the TV didn't answer it. */
    private boolean declined(String id,WebOsWire.RemoteRequest operation,String input,Exception failure){
        boolean opens=operation==WebOsWire.RemoteRequest.INPUT || operation==OPEN;
        if(failure instanceof WebOsWire.CommandDenied){
            if(opens && !opensInputs(id))allowOpening(LgRemoteStatus.HOME.equals(input)?"Allow opening Home":"Allow input switching");
            else list("TV denied this control",List.of(new Item("Back to controls",this::controls),
                    new Item("Request access again",this::authorize)),"Other controls may still work",this::controls);
        }else if(failure instanceof UnsupportedOperationException){
            if(opens)inputs("Unavailable · Choose another source");
            else{note="TV declined this control";controls();}
        }else return false;
        return true;
    }
    private void run(WebOsWire.RemoteRequest operation,String input,boolean grant,java.util.function.Consumer<String> wakeBack){
        if(active!=null||!shown||!enabled())return;
        boolean offlinePress=operation==POWER_OFF && frame.keys()[0]==STANDBY,starting=!offlinePress && justWoken();
        String id=selected;int generation=++epoch;
        WebOsWire wire=new WebOsWire();active=wire;commands++;actions.clear();
        WebOsWire pointer=operation==POINTER?new WebOsWire():null;
        if(pointer!=null){releaseNavigation();navigation=pointer;navigationControl=wire;}
        expiry=()->{wire.close();if(pointer!=null)pointer.close();};main.postDelayed(expiry,grant?72000:24000);
        if(operation==POWER_OFF && !grant){reportedPower=PowerState.UNKNOWN;standby("Checking TV power…",ConnectionButton.WAIT,"Checking…");}
        else if(operation==NETWORK_INFO){
            Runnable leave=()->{cancel();wakeSetup("",wakeBack);};
            list("TV network adapter",grant?List.of(new Item("Cancel",leave)):List.of(),
                    grant?"Approve network info on the LG TV":"Reading from your TV…",leave);
        }
        else if(grant)list("Remotes",List.of(new Item("Approve on your LG TV",null),new Item("Cancel",this::devices)),
                "Then confirm here on the Pod");
        else if(pointer!=null)navigationPage("Connecting…");
        else if(state!=null)controls();
        else standby("Connecting to TV…",ConnectionButton.CANCEL);
        if(offlinePress && !grant)wakeIfSilent(wire);
        try{WORK.execute(()->{
            boolean keepChannels=false,connected=false,registered=false,sent=false;
            try{
                JSONObject record=WebOsDevices.record(app,id);
                String pin=record.getString("pin");
                if(epoch!=generation)throw new IOException();
                WebOsDevices.beginRemote(app,id,wire);
                connector.connect(wire,app,record.getString("host"),pin);connected=true;
                if(!enabled()||epoch!=generation)throw new IOException();
                if(grant){
                    boolean power=operation==POWER_OFF;
                    String key=operation==NETWORK_INFO?wire.registerNetwork(null):power?wire.register(null,true,true):wire.registerRemote(null,true);
                    finish(generation,id,()->confirm(id,pin,key,power,wakeBack));return;
                }
                if(operation==POWER_OFF){
                    wire.register(WebOsDevices.grantKey(id,record,true),true,true);
                    if(epoch!=generation||!enabled()||!WebOsDevices.remoteApproved(app,id))throw new IOException();
                    PowerState now=LgRemoteStatus.power(wire);
                    if(now==PowerState.STANDBY || (offlinePress && now==PowerState.UNKNOWN)){
                        finish(generation,id,this::requestWake);
                        return;
                    }
                    if(starting){
                        finish(generation,id,()->{reportedPower=now;note="TV is starting";controls();});
                        return;
                    }
                    wire.request(POWER_OFF,null,()->epoch==generation && enabled() && WebOsDevices.remoteApproved(app,id));
                    finish(generation,id,()->{
                        reportedPower=PowerState.UNKNOWN;wokenDevice="";offDevice=id;offAt=SystemClock.elapsedRealtime();
                        standby("TV accepted power off",ConnectionButton.CONNECT,"Power off sent");
                    });
                    return;
                }
                if(operation==NETWORK_INFO)WebOsDevices.registerForNetworkInfo(wire,id,record);
                else WebOsDevices.registerRemote(wire,id,record);
                registered=true;
                if(epoch!=generation||!enabled()||!WebOsDevices.remoteApproved(app,id))throw new IOException();
                if(operation==NETWORK_INFO){
                    JSONObject info=wire.request(NETWORK_INFO,null,()->epoch==generation && enabled() && WebOsDevices.remoteApproved(app,id));
                    finish(generation,id,()->chooseAddress(TvWake.Adapters.fromLg(info),wakeBack,false));
                    return;
                }
                if(pointer!=null){
                    String endpoint=wire.request(POINTER,null).getString("socketPath");
                    WebOsWire.pointerPath(record.getString("host"),endpoint);
                    WebOsDevices.beginRemote(app,id,pointer);
                    try{
                        if(epoch!=generation)throw new IOException();
                        connector.pointer(pointer,app,record.getString("host"),pin,endpoint);
                        keepChannels=true;
                        finish(generation,id,()->{
                            if(!WebOsDevices.remoteApproved(app,id)){devices();return;}
                            padStatus="";
                            if(homeNext)sendNavigation(WebOsWire.NavKey.HOME,0);else navigationPage();
                        });
                    }catch(Exception failed){pointer.close();WebOsDevices.endRemote(pointer);throw failed;}
                    return;
                }
                if(operation!=null){
                    issue(wire,id,generation,visits,operation,input);sent=true;
                }
                PowerState measured=operation==null?LgRemoteStatus.power(wire):reportedPower;
                if(measured==PowerState.STANDBY){
                    finish(generation,id,()->{
                        reportedPower=measured;standbyReportAt=SystemClock.elapsedRealtime();
                        standby("TV reports standby",ConnectionButton.CONNECT,"Standby");
                        follow();
                    });
                    return;
                }
                LgRemoteStatus fresh=LgRemoteStatus.read(wire);
                final boolean confirmed=sent;
                finish(generation,id,()->{reportedPower=measured;
                    state=fresh;note=confirmed?"TV confirmed the change":"";
                    controls();if(operation==null)learnLgWakeAddress(id);});
            }catch(Exception failure){
                if(operation==NETWORK_INFO){
                    finish(generation,id,()->{
                        if(!grant && failure instanceof WebOsWire.NetworkInfoDenied){
                            list("LG network access",List.of(new Item("Request TV approval",()->run(NETWORK_INFO,null,true,wakeBack)),
                                    new Item("Enter MAC address",()->wakeAddress("",false,"Use the TV’s active adapter",wakeBack))),
                                    "LG denied access to network info",()->wakeSetup("",wakeBack));
                        }else{
                            String reason=grant?"Network access wasn’t approved":failure instanceof UnsupportedOperationException?
                                    "TV doesn’t offer network info":failure instanceof WebOsDiscovery.SearchFailure sf?sf.stage.title:"Couldn’t read from the TV";
                            list("LG wake address",List.of(new Item("Try again",()->run(NETWORK_INFO,null,false,wakeBack)),
                                    new Item("Enter MAC address",()->wakeAddress("",false,"Use the TV’s active adapter",wakeBack))),
                                    reason,()->wakeSetup("",wakeBack));
                        }
                    });return;
                }
                if(pointer!=null){
                    boolean denied=failure instanceof WebOsWire.CommandDenied;
                    android.util.Log.i("ToolkitTvSetup","lg_navigation "+(denied?"denied":failure instanceof WebOsWire.PointerAddress?
                            "address "+failure.getMessage():failure.getClass().getSimpleName()));
                    boolean usable=keepChannels=registered;
                    finish(generation,id,()->{
                        navigation=null;
                        if(denied){
                            releaseNavigation();
                            list("TV denied navigation",List.of(new Item("Request access again",this::authorize),
                                    new Item("Open Home",()->run(OPEN,LgRemoteStatus.HOME,false)),
                                    new Item("Back to controls",this::controls)),"Other controls may still work",this::controls);
                        }else if(usable){
                            navigationPage("Arrows didn’t connect");
                            if(homeNext)openHome();
                        }else{releaseNavigation();note="Couldn’t open navigation · Try again";controls();}
                    });
                    return;
                }
                if(!connected && paused(failure)){
                    android.util.Log.i("ToolkitTvSetup","lg_remote_lan "+((WebOsDiscovery.SearchFailure)failure).stage.name());
                    WebOsDiscovery.Stage stage=((WebOsDiscovery.SearchFailure)failure).stage;
                    // An approval request is asked again as it was; anything else reconnects the remote.
                    Runnable retry=grant?()->{if(!id.equals(selected))return;run(operation,input,true,wakeBack);}:()->select(id);
                    // Continuing elsewhere asks again for the remote's own approval (power and network info reconnect).
                    boolean remoteApproval=grant && operation==null;
                    finish(generation,id,()->{
                        blockedAndroid=id;
                        blockedApproval=remoteApproval?id:"";
                        networkPaused(remoteApproval?ForegroundSearch.lgApproval(id):ForegroundSearch.androidRemote(id),stage,retry,this::devices);
                    });
                    return;
                }
                if(operation==POWER_OFF){
                    if(!grant && !connected && unreachable(failure)){finish(generation,id,this::requestWake);return;}
                    finish(generation,id,()->standby(grant?"Power access wasn’t approved":"Power off unconfirmed",ConnectionButton.CONNECT));
                    return;
                }
                if(operation==null && !grant){
                    finish(generation,id,()->{
                        standby(failure instanceof WebOsDiscovery.SearchFailure sf?sf.stage.title:"Check TV and network",ConnectionButton.CONNECT);
                        follow();
                    });
                    return;
                }
                if(registered && state!=null && operation!=null){
                    boolean confirmed=sent;
                    finish(generation,id,()->{
                        if(confirmed)standby("Change accepted · Reconnect for status",ConnectionButton.CONNECT);
                        else if(!declined(id,operation,input,failure))standby("Change unconfirmed · Check TV",ConnectionButton.CONNECT);
                    });return;
                }
                finish(generation,id,()->list("Remotes",List.of(new Item("Retry connection",()->select(id)),
                        new Item("Request access again",this::authorize),new Item("Choose another device",this::picker)),
                        failure instanceof WebOsDiscovery.SearchFailure reason?reason.stage.title:
                        operation==null?"Check TV access and connection":"Change unconfirmed · check your TV",this::devices));
            }finally{if(!keepChannels){wire.close();WebOsDevices.endRemote(wire);}}
        });}catch(RejectedExecutionException busy){wire.close();finish(generation,id,this::devices);}
    }
    private boolean opensInputs(String id){
        try{return WebOsDevices.canOpenInputs(WebOsDevices.record(app,id));}catch(Exception unavailable){return false;}
    }
    private void confirm(String id,String pin,String key,boolean power,java.util.function.Consumer<String> wakeBack){
        pendingKey=key;pendingPin=pin;
        expiry=()->{pendingKey="";pendingPin="";if(shown)devices();};main.postDelayed(expiry,60000);
        list("Confirm access",List.of(new Item("I approved on this TV",()->{
            if(pendingKey.isEmpty())return;
            try{
                String pinToSave=pendingPin,keyToSave=pendingKey;
                pendingPin="";pendingKey="";
                main.removeCallbacks(expiry);expiry=null;
                if(wakeBack!=null){
                    WebOsDevices.storeNetworkGrant(app,id,pinToSave,keyToSave);
                    run(NETWORK_INFO,null,false,wakeBack);
                }else{
                    WebOsDevices.storeGrant(app,id,pinToSave,keyToSave,power);
                    select(id);
                }
            }
            catch(Exception unavailable){devices();}
        }),new Item("Cancel",this::devices)),wakeBack!=null?"Save access to TV network info":power?"Save power access · TV stays on":"Save remote access on this Pod");
    }
    private void finish(int generation,String id,Runnable done){
        main.post(()->{
            if(!shown||epoch!=generation||!id.equals(selected))return;
            main.removeCallbacks(expiry);expiry=null;active=null;commands++;
            if(!enabled()||!WebOsDevices.keys(app).contains(selected)){devices();return;}
            done.run();
        });
    }
    private void issue(WebOsWire wire,String id,int generation,int visit,WebOsWire.RemoteRequest op,String input) throws Exception{
        JSONObject args=null;
        String inputApp="";
        if(op==WebOsWire.RemoteRequest.INPUT){
            inputApp=LgRemoteStatus.readInputs(wire).stream().filter(i->i.id().equals(input)).findFirst()
                    .orElseThrow(UnsupportedOperationException::new).app();
            args=new JSONObject().put("inputId",input);
        }else if(op==WebOsWire.RemoteRequest.MUTE){
            if(!"true".equals(input)&&!"false".equals(input))throw new IOException();
            args=new JSONObject().put("mute",Boolean.parseBoolean(input));
        }else if(op==OPEN){
            args=new JSONObject().put("id",input);
        }else if(op==WebOsWire.RemoteRequest.CHANNEL_UP||op==WebOsWire.RemoteRequest.CHANNEL_DOWN||op==OPEN_CHANNEL){
            if(!LgRemoteStatus.LIVE_TV.equalsIgnoreCase(wire.request(FOREGROUND,null).optString("appId")))throw new IOException();
            if(op==OPEN_CHANNEL)args=new JSONObject().put("channelNumber",input);
        }
        java.util.function.BooleanSupplier valid=()->epoch==generation && visit==visits && enabled() && WebOsDevices.remoteApproved(app,id);
        try{wire.request(op,args,valid);}
        catch(UnsupportedOperationException denied){
            if(op==OPEN_CHANNEL){typeChannel(wire,id,input,valid);return;}
            if(!(denied instanceof WebOsWire.CommandDenied))throw denied;
            // The same approval can open the input's own app.
            if(!inputApp.matches("com\\.webos\\.app\\.[A-Za-z0-9.]{1,64}"))throw denied;
            wire.request(OPEN,new JSONObject().put("id",inputApp),valid);
        }
    }
    /** For a TV that only opens a channel by its own ID. */
    private void typeChannel(WebOsWire wire,String id,String number,java.util.function.BooleanSupplier valid)throws Exception{
        JSONObject record=WebOsDevices.record(app,id);String host=record.getString("host");
        String endpoint=wire.request(POINTER,null,valid).getString("socketPath");
        WebOsWire keys=new WebOsWire();
        WebOsDevices.beginRemote(app,id,keys);
        try{
            connector.pointer(keys,app,host,record.getString("pin"),endpoint);
            if(!LgRemoteStatus.LIVE_TV.equalsIgnoreCase(wire.request(FOREGROUND,null).optString("appId")))throw new IOException();
            keys.typeChannel(number,valid);
        }finally{keys.close();WebOsDevices.endRemote(keys);}
    }
}
