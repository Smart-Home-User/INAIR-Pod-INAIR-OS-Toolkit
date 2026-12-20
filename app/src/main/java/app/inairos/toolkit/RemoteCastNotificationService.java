package app.inairos.toolkit;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import androidx.core.app.NotificationManagerCompat;

import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Arrays;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.RejectedExecutionException;

/** Opt-in source registry for media notifications exposed on this device. */
public final class RemoteCastNotificationService extends NotificationListenerService {
    private static final String TAG = "INAIRCastMedia";
    private static final String GOOGLE_PLAY_SERVICES = "com.google.android.gms";
    private static final String GOOGLE_HOME = "com.google.android.apps.chromecast.app";
    private static final Object LOCK = new Object();
    private static final CopyOnWriteArrayList<Runnable> STATUS_LISTENERS =
            new CopyOnWriteArrayList<>();

    private static MediaController controller;
    private static Notification notification;
    private static String sourcePackage = "";
    private static String notificationKey = "";
    private static final java.util.LinkedHashMap<String, StatusBarNotification> sources = new java.util.LinkedHashMap<>();
    private static String selectedKey = "";
    static volatile boolean pickerOpen;
    private static volatile RemoteCastNotificationService connected;
    private static long refreshUntil;
    private static final android.os.Handler STATUS_MAIN=new android.os.Handler(android.os.Looper.getMainLooper());
    private static final java.util.concurrent.atomic.AtomicBoolean statusQueued=new java.util.concurrent.atomic.AtomicBoolean();
    private static final WebOsWidgetPicker LG = new WebOsWidgetPicker();
    static long lgTick(){synchronized(LOCK){return pickerOpen?LG.tick():0;}}
    static WebOsWidgetPicker.Frame lgFrame(){synchronized(LOCK){return pickerOpen && LG.open()?LG.frame():null;}}
    private static int pickerOffset;
    private static java.util.List<String> pickerKeys = new java.util.ArrayList<>();
    private static final String AUTO_KEY="@auto-playing";
    private static final MediaAutoPolicy AUTO=new MediaAutoPolicy();
    private static final ThreadPoolExecutor OBSERVER=new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1),r->{Thread t=new Thread(r,"Media Auto observations");t.setDaemon(true);return t;},new ThreadPoolExecutor.AbortPolicy());
    private static final Map<String,NotificationEvidence> notificationEvidence=new HashMap<>();
    // Owned only by OBSERVER; callbacks validate epoch/token before publishing on MAIN.
    private static final Map<String,NotificationWatch> notificationWatches=new HashMap<>();
    private static Context appContext;
    private static boolean autoMode=true,choiceLoaded,mediaVisible,remoteEnabled,observerBusy,cleanupQueued;
    private static long revision,observerEpoch,observationSequence,tokenSequence;
    private static long currentAt;
    private static MediaAutoPolicy.Presence currentPresence=MediaAutoPolicy.Presence.UNKNOWN;
    private static String publishedToken="",publishedSource="",notificationAbsent="";
    private static String[] publishedState;
    private static final String TOKEN_OWNER=java.util.UUID.randomUUID().toString();
    private static final Runnable AUTO_POLL=RemoteCastNotificationService::observeNotifications;

    static long selectionRevision(){synchronized(LOCK){return revision;}}
    static boolean autoEnabled(){synchronized(LOCK){return autoMode&&remoteEnabled;}}
    static boolean autoSearching(){synchronized(LOCK){return observingLocked()&&currentPresence==MediaAutoPolicy.Presence.ABSENT
            &&android.os.SystemClock.elapsedRealtime()-currentAt<=MediaAutoPolicy.MAX_AGE_MS;}}
    private static boolean observingLocked(){return autoMode&&remoteEnabled&&mediaVisible&&!pickerOpen;}
    private static void loadChoiceLocked(Context context){
        appContext=context.getApplicationContext();
        if(choiceLoaded)return;
        String choice=AppPreferences.getMediaSourceChoice(context);
        autoMode=AUTO_KEY.equals(choice);selectedKey=autoMode?"":choice;
        choiceLoaded=true;invalidateOwnershipLocked();scheduleObserverLocked();notifyStatusChanged();
        // A restored Manual key grants no connection. Visible Auto separately permits status observation.
    }
    private static void invalidateOwnershipLocked(){
        revision++;observerEpoch++;AUTO.reset();publishedToken="";publishedSource="";
        publishedState=null;
        currentPresence=MediaAutoPolicy.Presence.UNKNOWN;currentAt=0;notificationEvidence.clear();
    }
    private static void scheduleObserverLocked(){
        configureYouTubeAutoLocked();
        STATUS_MAIN.removeCallbacks(AUTO_POLL);
        if(observingLocked())STATUS_MAIN.post(AUTO_POLL);
        else queueWatchCleanupLocked();
    }
    private static void configureYouTubeAutoLocked(){
        long age=android.os.SystemClock.elapsedRealtime()-currentAt;
        boolean enabled=observingLocked();
        YouTubeTvMedia.configureAuto(enabled,enabled&&currentPresence==MediaAutoPolicy.Presence.ABSENT
                &&age>=0&&age<=MediaAutoPolicy.MAX_AGE_MS);
    }
    private static void queueWatchCleanupLocked(){
        if(!cleanupQueued){
            cleanupQueued=true;
            try{OBSERVER.execute(()->{clearNotificationWatches();synchronized(LOCK){cleanupQueued=false;}});}
            catch(RejectedExecutionException full){cleanupQueued=false;}
        }
    }
    static void visible(Context context,boolean visible){
        Context app=context.getApplicationContext();
        if(android.os.Looper.myLooper()!=android.os.Looper.getMainLooper()){STATUS_MAIN.post(()->visible(app,visible));return;}
        synchronized(LOCK){
            loadChoiceLocked(app);boolean enabled=AppPreferences.areRemoteCastControlsEnabled(app);
            if(mediaVisible==visible&&remoteEnabled==enabled)return;
            if(!visible || !enabled){
                consentRequest=null;WebOsDevices.invalidate();RemoteMedia.close();
                if(LG.open()){LG.close();pickerOpen=false;}
            }
            mediaVisible=visible;remoteEnabled=enabled;invalidateOwnershipLocked();scheduleObserverLocked();
        }
        notifyStatusChanged();
    }
    private static void selectTargetLocked(String key,boolean explicit,String endpoint){
        selectedKey=key;notificationAbsent="";invalidateOwnershipLocked();
        TvRemoteDevices.select(key);AdbMediaDevices.select(key);WebOsDevices.select(key);RemoteMedia.select(key);
        if(explicit)YouTubeTvMedia.select(key,true,endpoint);else YouTubeTvMedia.select(key);
        STATUS_MAIN.post(NetworkCastMedia::selectionChanged);
        scheduleObserverLocked();
    }
    static boolean commandMatches(Context context,String token){
        synchronized(LOCK){
            if(!mediaVisible||pickerOpen||token==null||token.isEmpty()||!token.equals(publishedToken))return false;
            // A disabled remote setting still permits the ordinary local helper media route.
            return AppPreferences.areRemoteCastControlsEnabled(context)==remoteEnabled;
        }
    }
    static String commandSource(Context context,String token){synchronized(LOCK){return commandMatches(context,token)?publishedSource:"";}}

    static String[] currentPublishedState(Context context){
        synchronized(LOCK){
            loadChoiceLocked(context);
            boolean enabled=AppPreferences.areRemoteCastControlsEnabled(context);
            if(publishedState!=null&&enabled==remoteEnabled&&mediaVisible)return publishedState.clone();
            String[] empty=new String[10];Arrays.fill(empty,"");
            for(int i=3;i<=6;i++)empty[i]="0";
            empty[9]=autoMode&&enabled?"auto":"manual";return empty;
        }
    }

    static String[] completeMediaState(Context context,long expectedRevision,String[] raw,boolean readSucceeded){
        synchronized(LOCK){
            loadChoiceLocked(context);
            if(expectedRevision!=revision)return null;
            appContext=context.getApplicationContext();
            boolean enabled=AppPreferences.areRemoteCastControlsEnabled(context);
            if(enabled!=remoteEnabled){remoteEnabled=enabled;invalidateOwnershipLocked();scheduleObserverLocked();notifyStatusChanged();return null;}
            readSucceeded=readSucceeded&&raw!=null;
            String[] value=raw==null?new String[0]:raw.clone();
            currentAt=android.os.SystemClock.elapsedRealtime();
            currentPresence=presenceLocked(value,readSucceeded);
            configureYouTubeAutoLocked();
            if(evaluateAutoLocked())return null;
            String source=readSucceeded?MediaCommandIdentity.source(value):"";
            if(value.length<7||!readSucceeded||value[0]==null||value[0].isEmpty()||"cast:disconnected".equals(value[0]))source="";
            if(!mediaVisible)source="";
            if(!source.equals(publishedSource)){
                publishedSource=source;publishedToken=source.isEmpty()?"":TOKEN_OWNER+":"+revision+":"+(++tokenSequence);
            }
            String[] result=Arrays.copyOf(value,10);
            for(int i=0;i<result.length;i++)if(result[i]==null)result[i]="";
            if(value.length<7)for(int i=3;i<=6;i++)result[i]="0";
            if(!readSucceeded)result[4]="0";
            if(autoMode&&remoteEnabled&&selectedKey.isEmpty()&&(value.length<8||value[7]==null||value[7].isEmpty()))result[4]="0";
            // Cast receivers are forgotten while Media Controls is hidden, but the remote that belongs to one stays known.
            if(mediaVisible){shownRemote=remoteEnabled?RemoteMedia.remoteFor(context,selectedKey):"";shownSource=selectedKey;}
            if(mediaVisible&&!shownRemote.isEmpty())
                result[4]=Long.toString(MediaWidgetLayout.actions(result)|MediaWidgetLayout.REMOTE);
            result[8]=publishedToken;result[9]=autoMode&&remoteEnabled?"auto":"manual";
            publishedState=result.clone();
            return result;
        }
    }
    private static MediaAutoPolicy.Presence presenceLocked(String[] raw,boolean succeeded){
        if(!succeeded)return MediaAutoPolicy.Presence.UNKNOWN;
        String key=remoteEnabled?selectedKey:"";
        if(key.isEmpty())return raw.length>=7&&raw[0]!=null&&!"cast:disconnected".equals(raw[0])&&!raw[0].isEmpty()
                ?MediaAutoPolicy.Presence.PRESENT:MediaAutoPolicy.Presence.ABSENT;
        if(key.startsWith("net:"))return NetworkCastMedia.entry(key)!=null?MediaAutoPolicy.Presence.PRESENT:
                NetworkCastMedia.confirmedAbsent(key)?MediaAutoPolicy.Presence.ABSENT:MediaAutoPolicy.Presence.UNKNOWN;
        if(key.startsWith("yt:"))return YouTubeTvMedia.presence(key);
        if(key.startsWith(WebOsDevices.PREFIX)||key.startsWith("tv:")||key.startsWith("adb:")||RemoteMedia.handles(key))return MediaAutoPolicy.Presence.UNKNOWN;
        if(sources.containsKey(key))return MediaAutoPolicy.Presence.PRESENT;
        return key.equals(notificationAbsent)?MediaAutoPolicy.Presence.ABSENT:MediaAutoPolicy.Presence.UNKNOWN;
    }
    private static boolean evaluateAutoLocked(){
        long now=android.os.SystemClock.elapsedRealtime();
        List<MediaAutoPolicy.Observation> candidates=NetworkCastMedia.autoObservations();
        for(NotificationEvidence e:notificationEvidence.values())candidates.add(e.observation);
        for(MediaAutoPolicy.Observation observation:YouTubeTvMedia.autoObservations()){
            YouTubeTvWire.Device device=YouTubeTvMedia.device(observation.key);
            // Prefer the existing Cast route when the same receiver already supplies media there.
            if(device!=null&&!NetworkCastMedia.hasPlaybackAt(device.host))candidates.add(observation);
        }
        MediaAutoPolicy.Presence presence=now-currentAt<=MediaAutoPolicy.MAX_AGE_MS?currentPresence:MediaAutoPolicy.Presence.UNKNOWN;
        String chosen=AUTO.choose(autoMode&&remoteEnabled,mediaVisible,pickerOpen,presence,candidates,now);
        if(chosen.isEmpty()||chosen.equals(selectedKey))return false;
        // Samsung Auto promotes its already observed session, without a second connection.
        if(chosen.startsWith("net:")){
            if(NetworkCastMedia.entry(chosen)==null)return false;
        }else if(chosen.startsWith("yt:")){
            String identity="";
            for(MediaAutoPolicy.Observation observation:candidates)if(chosen.equals(observation.key)){identity=observation.identity;break;}
            if(identity.isEmpty()||!YouTubeTvMedia.selectAuto(chosen,identity))return false;
        }else if(!sources.containsKey(chosen)||!notificationEvidence.containsKey(chosen))return false;
        selectTargetLocked(chosen,false,"");notifyStatusChanged();return true;
    }
    private static final class NotificationEvidence {
        final MediaSession.Token token;final long owner;final MediaAutoPolicy.Observation observation;
        NotificationEvidence(MediaSession.Token token,long owner,MediaAutoPolicy.Observation observation){this.token=token;this.owner=owner;this.observation=observation;}
    }
    private static final class NotificationRead {
        final String key;final MediaSession.Token token;boolean succeeded;int state;long at;
        NotificationWatch watch;long signal;
        NotificationRead(String key,MediaSession.Token token){this.key=key;this.token=token;}
    }
    private static final class NotificationWatch {
        final String key;final MediaSession.Token token;final long epoch,owner;
        final MediaController controller;final MediaController.Callback callback;
        volatile long signal;
        NotificationWatch(Context app,NotificationRead read,long epoch){
            key=read.key;token=read.token;this.epoch=epoch;
            synchronized(LOCK){owner=++tokenSequence;}
            controller=new MediaController(app,token);
            callback=new MediaController.Callback(){
                @Override public void onPlaybackStateChanged(PlaybackState state){publish(state,false);}
                @Override public void onSessionDestroyed(){publish(null,true);}
            };
            controller.registerCallback(callback,STATUS_MAIN);
        }
        private void publish(PlaybackState state,boolean destroyed){
            synchronized(LOCK){
                signal++;
                StatusBarNotification sbn=sources.get(key);
                if(epoch!=observerEpoch||!observingLocked()||sbn==null||!token.equals(mediaToken(sbn.getNotification())))return;
                if(destroyed){
                    sources.remove(key);notificationEvidence.remove(key);AUTO.invalidate(key);
                    if(key.equals(selectedKey)){notificationAbsent=key;invalidateOwnershipLocked();scheduleObserverLocked();}
                }else if(state==null){notificationEvidence.remove(key);AUTO.invalidate(key);}
                else{
                    boolean playing=state.getState()==PlaybackState.STATE_PLAYING;
                    if(!playing)AUTO.invalidate(key);
                    notificationEvidence.put(key,new NotificationEvidence(token,owner,new MediaAutoPolicy.Observation(key,
                            key+"|"+owner,++observationSequence,android.os.SystemClock.elapsedRealtime(),playing)));
                }
            }
            notifyStatusChanged();
        }
        void close(){try{controller.unregisterCallback(callback);}catch(RuntimeException ignored){}}
    }
    private static void clearNotificationWatches(){
        for(NotificationWatch watch:notificationWatches.values())watch.close();notificationWatches.clear();
    }
    private static void observeNotifications(){
        final List<NotificationRead> reads=new ArrayList<>();final Context app;final long epoch;
        synchronized(LOCK){
            if(!observingLocked()||appContext==null)return;
            configureYouTubeAutoLocked();
            STATUS_MAIN.removeCallbacks(AUTO_POLL);STATUS_MAIN.postDelayed(AUTO_POLL,1000);
            if(observerBusy)return;
            if(connected==null){notificationEvidence.clear();queueWatchCleanupLocked();return;}
            app=appContext;epoch=observerEpoch;
            List<String> keys=new ArrayList<>(sources.keySet());java.util.Collections.sort(keys);
            for(String key:keys){MediaSession.Token token=mediaToken(sources.get(key).getNotification());
                if(token!=null)reads.add(new NotificationRead(key,token));if(reads.size()>=16)break;}
            if(reads.isEmpty()){notificationEvidence.clear();queueWatchCleanupLocked();return;}
            observerBusy=true;
        }
        try{OBSERVER.execute(()->{
            long started=android.os.SystemClock.elapsedRealtime();
            java.util.Set<String> keys=new java.util.HashSet<>();for(NotificationRead read:reads)keys.add(read.key);
            java.util.Iterator<Map.Entry<String,NotificationWatch>> old=notificationWatches.entrySet().iterator();
            while(old.hasNext()){Map.Entry<String,NotificationWatch> item=old.next();
                if(item.getValue().epoch!=epoch||!keys.contains(item.getKey())){item.getValue().close();old.remove();}}
            for(NotificationRead read:reads){
                synchronized(LOCK){if(epoch!=observerEpoch||!observingLocked())break;}
                if(android.os.SystemClock.elapsedRealtime()-started>1000)break;
                try{
                    NotificationWatch watch=notificationWatches.get(read.key);
                    if(watch==null||!read.token.equals(watch.token)){
                        if(watch!=null)watch.close();watch=new NotificationWatch(app,read,epoch);notificationWatches.put(read.key,watch);
                    }
                    read.watch=watch;read.signal=watch.signal;
                    PlaybackState state=watch.controller.getPlaybackState();
                    if(state!=null){read.succeeded=true;read.state=state.getState();}}
                catch(RuntimeException unavailable){/* Local session failure is unknown, never a playback command. */}
                read.at=android.os.SystemClock.elapsedRealtime();
            }
            STATUS_MAIN.post(()->{
                synchronized(LOCK){
                    observerBusy=false;if(epoch!=observerEpoch||!observingLocked())return;
                    Map<String,NotificationEvidence> next=new HashMap<>();
                    for(NotificationRead read:reads){
                        StatusBarNotification sbn=sources.get(read.key);
                        if(sbn==null||!read.token.equals(mediaToken(sbn.getNotification()))||!read.succeeded||read.watch==null){AUTO.invalidate(read.key);continue;}
                        if(read.signal!=read.watch.signal){
                            NotificationEvidence latest=notificationEvidence.get(read.key);
                            if(latest!=null&&read.token.equals(latest.token))next.put(read.key,latest);
                            continue;
                        }
                        long owner=read.watch.owner;
                        next.put(read.key,new NotificationEvidence(read.token,owner,new MediaAutoPolicy.Observation(read.key,
                                read.key+"|"+owner,++observationSequence,read.at,read.state==PlaybackState.STATE_PLAYING)));
                    }
                    notificationEvidence.clear();notificationEvidence.putAll(next);
                }
                // Switching requires the next completed fresh current/helper read, never cached absence.
                notifyStatusChanged();
            });
        });}catch(RejectedExecutionException full){synchronized(LOCK){observerBusy=false;notificationEvidence.clear();AUTO.reset();}}
    }

    static boolean ownsSelection(Context context) {
        synchronized(LOCK){return AppPreferences.areRemoteCastControlsEnabled(context)&&!selectedKey.isEmpty();}
    }
    private static final java.util.Map<String,String[]> pickerCache=new java.util.HashMap<>();
    private static final java.util.Map<String,String> pickerYouTubeIdentities=new java.util.HashMap<>();

    private static YouTubeTvWire.Device consentRequest;
    private static int consentToken=java.util.concurrent.ThreadLocalRandom.current().nextInt(
            MediaSourcePicker.CONSENT_BASE+1,MediaSourcePicker.CONSENT_LIMIT);
    static int displayedConsent(){synchronized(LOCK){return pickerOpen && consentRequest!=null?consentToken:0;}}
    static YouTubeTvWire.Device consentRequest(){synchronized(LOCK){return pickerOpen?consentRequest:null;}}

    // The chosen source can request renewed consent while visible. Auto never interrupts a different source.
    static void requestChangedScreenConsent(YouTubeTvWire.Device device) {
        synchronized (LOCK) {
            if (!mediaVisible || !remoteEnabled || autoMode || pickerOpen || !selectedKey.equals(device.key)
                    || !YouTubeTvMedia.screenChanged(device)) return;
            invalidateOwnershipLocked();
            pickerOpen = true;
            pickerOffset = 0;
            pickerKeys = availableKeys();
            pickerYouTubeIdentities.clear();
            showYouTubeConsentLocked(device);
        }
        notifyStatusChanged();
    }

    private static void showYouTubeConsentLocked(YouTubeTvWire.Device device) {
        consentToken = consentToken == MediaSourcePicker.CONSENT_LIMIT ? MediaSourcePicker.CONSENT_BASE + 1 : consentToken + 1;
        consentRequest = device;
    }

    private static java.util.List<String> availableKeys(){
        java.util.List<String> keys=new java.util.ArrayList<>();keys.add(AUTO_KEY);keys.addAll(sources.keySet());
        keys.addAll(NetworkCastMedia.keys());keys.addAll(TvRemoteDevices.keys());
        keys.addAll(AdbMediaDevices.keys());keys.addAll(WebOsDevices.keys(appContext));
        keys.addAll(RemoteMedia.keys(appContext));
        for(String key:YouTubeTvMedia.keys()){
            YouTubeTvWire.Device device=YouTubeTvMedia.device(key);
            if(key.equals(selectedKey)||device!=null&&!NetworkCastMedia.hasPlaybackAt(device.host))keys.add(key);
        }
        if(!selectedKey.isEmpty()&&!keys.contains(selectedKey))keys.add(selectedKey);
        return keys;
    }
    static int sourceCount(){synchronized(LOCK){return availableKeys().size()-1;}}
    static String selectedSourceKey(){synchronized(LOCK){return selectedKey;}}
    static boolean pickerCanPage(int direction){
        synchronized(LOCK){return LG.open()?LG.canPage(direction):direction<0?pickerOffset>0:pickerOffset+3<pickerKeys.size();}
    }
    static int pickerPage(){synchronized(LOCK){return LG.open()?LG.page():pickerOffset/3+1;}}
    static int pickerPageCount(){synchronized(LOCK){return LG.open()?LG.pages():Math.max(1,(pickerKeys.size()+2)/3);}}
    /** Returns the kind of receiver whose setup the owner chose, or null. */
    static ManualMediaAddress.Kind pickerAction(int action) {
        synchronized(LOCK){
            if(LG.open()){
                if(action==81 || !mediaVisible || appContext==null || !AppPreferences.areRemoteCastControlsEnabled(appContext)){
                    LG.close();pickerOpen=false;
                }else if(action==82 || action==83)LG.move(action==82?-1:1);
                else if(action==87)LG.refresh();
                else if(WebOsWidgetPicker.token(action)){
                    String paired=LG.select(action);
                    for(ManualMediaAddress.Kind kind:ManualMediaAddress.Kind.values())if(kind.name().equals(paired)){
                        LG.close();pickerOpen=false;
                        return kind;
                    }
                    if(!paired.isEmpty()){
                        LG.close();pickerOpen=false;autoMode=false;
                        selectTargetLocked(paired,true,"");AppPreferences.setMediaSourceChoice(appContext,paired);
                    }
                }
                notifyStatusChanged();return null;
            }
        }
        if(action==87){refreshSources();return null;}
        synchronized(LOCK){
            if(action==80){
                WebOsDevices.invalidate();RemoteMedia.close();invalidateOwnershipLocked();
                consentRequest=null;pickerOpen=true;pickerOffset=0;pickerKeys=availableKeys();
                if(remoteEnabled)pickerKeys.add(WebOsWidgetPicker.ENTRY);
                String[] last=pickerCache.get(selectedKey);pickerCache.clear();
                pickerYouTubeIdentities.clear();
                if(last!=null)pickerCache.put(selectedKey,last);
            }
            else if(action==81){if(pickerOpen)invalidateOwnershipLocked();pickerOpen=false;consentRequest=null;pickerYouTubeIdentities.clear();}
            else if(consentRequest!=null){
                if(action!=consentToken && action!=MediaSourcePicker.DECLINE)return null;
                YouTubeTvWire.Device shown=consentRequest;
                consentRequest=null;
                if(action==consentToken && pickerOpen && mediaVisible && appContext!=null
                        && AppPreferences.areRemoteCastControlsEnabled(appContext) && YouTubeTvMedia.allow(shown)){
                    autoMode=false;
                    selectTargetLocked(shown.key,true,shown.endpointIdentity);
                    AppPreferences.setMediaSourceChoice(appContext,shown.key);
                }
                pickerOpen=false;pickerYouTubeIdentities.clear();
            }
            else if(action==82)pickerOffset=Math.max(0,pickerOffset-3);
            else if(action==83)pickerOffset=Math.min(Math.max(0,((pickerKeys.size()-1)/3)*3),pickerOffset+3);
            else if(action>=84&&action<=86){
                if(!pickerOpen)return null; // A delayed row action cannot authorize a closed picker.
                int index=pickerOffset+action-84;
                if(index<pickerKeys.size()){
                    String key=pickerKeys.get(index);
                    if(WebOsWidgetPicker.ENTRY.equals(key)){
                        if(mediaVisible && appContext!=null && AppPreferences.areRemoteCastControlsEnabled(appContext)){
                            Context app=appContext;
                            LG.start(()->new WebOsPairing(app,RemoteCastNotificationService::notifyStatusChanged));
                        }
                        notifyStatusChanged();return null;
                    }
                    YouTubeTvWire.Device tv=YouTubeTvMedia.device(key);
                    if(tv!=null && !YouTubeTvMedia.allowed(tv)){
                        if(mediaVisible && remoteEnabled && tv.endpointIdentity.equals(pickerYouTubeIdentities.get(key))){
                            showYouTubeConsentLocked(tv);
                        }
                        notifyStatusChanged();
                        return null;
                    }
                    if(AUTO_KEY.equals(key)){autoMode=true;invalidateOwnershipLocked();}
                    else{
                        autoMode=false;
                        // A real row is an explicit, sticky choice, including a disconnected source.
                        selectTargetLocked(key,true,pickerYouTubeIdentities.getOrDefault(key,""));
                    }
                    if(appContext!=null)AppPreferences.setMediaSourceChoice(appContext,key);
                }
                pickerOpen=false;
                pickerYouTubeIdentities.clear();
            }
            scheduleObserverLocked();
        }
        if(action==80)NetworkCastMedia.refresh();
        if(action>=84&&action<=86 || MediaSourcePicker.confirmation(action))NetworkCastMedia.selectionChanged();
        notifyStatusChanged();
        return null;
    }
    /** The saved TV remote for the device Media Controls last showed, and the source it was found for. */
    private static String shownRemote="",shownSource="";
    static String shownRemote(){synchronized(LOCK){return shownRemote;}}
    /** Chooses the device a TV remote is using. Something already chosen on that device stays, with its title and timeline. */
    static void chooseRemote(Context context,String id){
        synchronized(LOCK){
            loadChoiceLocked(context);
            // A Cast receiver is only known again a moment after Media Controls opens.
            if(id.equals(shownSource.equals(selectedKey)?shownRemote:RemoteMedia.remoteFor(context,selectedKey)))return;
            LG.close();pickerOpen=false;consentRequest=null;autoMode=false;
            selectTargetLocked(id,true,"");
        }
        AppPreferences.setMediaSourceChoice(context,id);
        notifyStatusChanged();
    }
    static boolean refreshing(){synchronized(LOCK){return android.os.SystemClock.elapsedRealtime()<refreshUntil;}}
    private static void refreshSources(){
        synchronized(LOCK){
            if(android.os.SystemClock.elapsedRealtime()<refreshUntil)return;
            refreshUntil=android.os.SystemClock.elapsedRealtime()+1500;
        }
        STATUS_MAIN.post(()->{
            NetworkCastMedia.refresh();TvRemoteDevices.refreshSelected();
            RemoteCastNotificationService listener=connected;
            if(listener!=null)listener.scanActiveNotifications();
            notifyStatusChanged();
        });
        STATUS_MAIN.postDelayed(RemoteCastNotificationService::notifyStatusChanged,1500);
    }
    /** Rows: device/app, explicit connection kind, title/status, selected flag. */
    static String[][] pickerRows(Context context){
        TvRemoteDevices.init(context);
        AdbMediaDevices.init(context);
        synchronized(LOCK){
            if(LG.open())return LG.rows();
            // Append new sources without moving existing targets while the picker is open.
            for(String key:availableKeys())if(!pickerKeys.contains(key))pickerKeys.add(key);
            java.util.List<String[]> rows=new java.util.ArrayList<>();
            for(int i=pickerOffset;i<Math.min(pickerKeys.size(),pickerOffset+3);i++){
                String key=pickerKeys.get(i);String[] row;
                if(WebOsWidgetPicker.ENTRY.equals(key)){
                    row=new String[]{WebOsWidgetPicker.TITLE,"","","","add"};
                }else if(key.startsWith(WebOsDevices.PREFIX)){
                    row=new String[]{WebOsDevices.label(context,key),"LG webOS","Saved · Playback buttons",""};
                }else if(RemoteMedia.handles(key)){
                    row=RemoteMedia.saved(context,key)?new String[]{RemoteMedia.label(context,key),RemoteMedia.kind(key),"Saved · Playback buttons",""}
                            :missingRow(key,RemoteMedia.kind(key));
                }else if(AUTO_KEY.equals(key)){
                    row=new String[]{"Auto (playing)","Automatic","Cast, Pod media, Samsung YouTube", ""};
                }else if(key.startsWith("adb:")){
                    AdbMediaDevices.Device d=AdbMediaDevices.device(key);
                    row=d==null?missingRow(key,"ADB"):new String[]{d.name,"ADB · Unencrypted",AdbMediaDevices.status(key),""};
                }else if(key.startsWith("tv:")){
                    TvRemoteDevices.Device d=TvRemoteDevices.device(key);
                    row=d==null?missingRow(key,"Remotes"):new String[]{d.name,"Remotes",TvRemoteDevices.pickerStatus(key),""};
                }else if(key.startsWith("net:")){
                    NetworkCastMedia.Entry entry=NetworkCastMedia.entry(key);
                    row=entry==null?missingRow(key,"Cast"):new String[]{entry.device,"Cast",entry.app+" · "+entry.title(),""};
                }else if(key.startsWith("yt:")){
                    YouTubeTvWire.Device device=YouTubeTvMedia.device(key);
                    row=device==null?missingRow(key,"Cast"):new String[]{device.name,"Cast",YouTubeTvMedia.pickerStatus(key),""};
                    if(device==null)pickerYouTubeIdentities.remove(key);
                    else pickerYouTubeIdentities.put(key,device.endpointIdentity);
                }else{
                    StatusBarNotification sbn=sources.get(key);
                    if(sbn==null)row=missingRow(key,"Pod media");
                    else{
                        String label=sbn.getPackageName();
                        try{label=context.getPackageManager().getApplicationLabel(context.getPackageManager().getApplicationInfo(label,0)).toString();}catch(Exception ignored){}
                        row=new String[]{label,isCastPackage(sbn.getPackageName())?"Cast notification":"Pod media",
                            clean(sbn.getNotification().extras.getCharSequence(Notification.EXTRA_TITLE),"Media"),""};
                    }
                }
                row[3]=AUTO_KEY.equals(key)?(autoMode?"selected":""):(!autoMode&&key.equals(selectedKey)?"selected":"");
                if(key.startsWith("net:")){
                    row=java.util.Arrays.copyOf(row,5);row[4]="cast-receiver";
                }
                pickerCache.put(key,row.clone());rows.add(row);
            }
            return rows.toArray(new String[0][]);
        }
    }
    private static String[] missingRow(String key,String kind){
        String[] previous=pickerCache.get(key);
        return new String[]{previous==null?"Selected source":previous[0],previous==null?kind:previous[1],"Disconnected · Choose another source",""};
    }

    private static void resolveSelected(Context context){
        StatusBarNotification sbn=sources.get(selectedKey);
        notification=sbn==null?null:sbn.getNotification();
        sourcePackage=sbn==null?"":sbn.getPackageName();notificationKey=selectedKey;
        MediaSession.Token token=mediaToken(notification);
        controller=token==null?null:new MediaController(context,token);
    }

    public static ComponentName component(Context context) {
        return new ComponentName(context, RemoteCastNotificationService.class);
    }

    public static boolean isAccessGranted(Context context) {
        return NotificationManagerCompat.getEnabledListenerPackages(context)
                .contains(context.getPackageName());
    }

    /** True while Android has this listener bound (it receives notifications). */
    public static boolean isConnected() { return connected != null; }

    private static long lastRebindAttempt;

    /**
     * Android binds the listener by starting Toolkit; after an update INAIR can refuse that background start and
     * the listener stays allowed but unbound (Android 14 drops a failed bind; requestRebind only undoes requestUnbind,
     * so it can't help). Any package-changed broadcast for an allowed package makes Android rebind its allowed
     * listeners, so Toolkit switches its do-nothing ListenerRebindNudge on and back to its default. The listener
     * component itself is never switched: disabling it makes Android drop it from the allowed listeners. With Toolkit
     * open no background start is needed. Waits a moment first (a pending bind may still arrive), at most once per
     * 30 s unless asked.
     */
    public static void rebindIfUnbound(Context context, boolean now) {
        Context app = context.getApplicationContext();
        if (connected != null || !isAccessGranted(app)) return;
        long time = android.os.SystemClock.elapsedRealtime();
        if (!now && lastRebindAttempt != 0 && time - lastRebindAttempt < 30_000L) return;
        lastRebindAttempt = time;
        STATUS_MAIN.postDelayed(() -> {
            if (connected != null || !isAccessGranted(app)) return;
            android.content.pm.PackageManager pm = app.getPackageManager();
            ComponentName nudge = new ComponentName(app, ListenerRebindNudge.class);
            try {
                pm.setComponentEnabledSetting(nudge, android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                        android.content.pm.PackageManager.DONT_KILL_APP);
                pm.setComponentEnabledSetting(nudge, android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                        android.content.pm.PackageManager.DONT_KILL_APP);
                Log.i(TAG, "Notification listener allowed but not connected; asked Android to bind it again");
            } catch (RuntimeException failed) {
                Log.w(TAG, "Notification listener rebind failed: " + failed.getClass().getSimpleName());
            }
        }, now ? 0L : 3000L);
    }

    public static void requestReconnect(Context context) {
        try {
            NotificationListenerService.requestRebind(component(context));
        } catch (RuntimeException exception) {
            Log.w(TAG, "Could not request notification-listener reconnect", exception);
        }
    }

    public static void addStatusListener(Runnable listener) {
        if (listener != null) STATUS_LISTENERS.addIfAbsent(listener);
    }

    public static void removeStatusListener(Runnable listener) {
        STATUS_LISTENERS.remove(listener);
    }

    public static String status(Context context) {
        if (!AppPreferences.areRemoteCastControlsEnabled(context)) return "Off";
        String[] state = getMediaState(context);
        if (state.length >= 2) return "cast:disconnected".equals(state[0])?"Selected source disconnected":"Detected · " + state[1];
        return NetworkCastMedia.status() + (isAccessGranted(context)?"":" · Notification access adds phone-side sources");
    }

    public static String[] getMediaState(Context context) {
        synchronized(LOCK){loadChoiceLocked(context);}
        TvRemoteDevices.init(context);
        AdbMediaDevices.init(context);
        if (!AppPreferences.areRemoteCastControlsEnabled(context)) return new String[0];
        synchronized (LOCK) {
            WebOsDevices.select(selectedKey);RemoteMedia.select(selectedKey);
            TvRemoteDevices.select(selectedKey);
            AdbMediaDevices.select(selectedKey);
            YouTubeTvMedia.select(selectedKey);
            if(selectedKey.startsWith("yt:"))return YouTubeTvMedia.state(selectedKey);
            if(selectedKey.startsWith("adb:"))return AdbMediaDevices.state(selectedKey);
            if(selectedKey.startsWith(WebOsDevices.PREFIX))return WebOsDevices.state(context,selectedKey);
            if(selectedKey.startsWith("tv:"))return TvRemoteDevices.state(selectedKey);
            if(RemoteMedia.handles(selectedKey))return RemoteMedia.state(context,selectedKey);
            java.util.List<String> networkKeys=NetworkCastMedia.keys();
            if(!autoMode&&selectedKey.isEmpty()&&!networkKeys.isEmpty()){
                selectTargetLocked(networkKeys.get(0),false,"");notifyStatusChanged();
            }
            if(selectedKey.startsWith("net:")){
                NetworkCastMedia.Entry entry=NetworkCastMedia.entry(selectedKey);
                return entry==null?new String[]{"cast:disconnected","Source disconnected","Tap above to choose another","0","0","0","0"}:entry.state();
            }
            if(!isAccessGranted(context))return new String[0];
            resolveSelected(context);
            if (controller == null && notification == null) return selectedKey.isEmpty()?new String[0]:new String[]{"cast:disconnected","Source disconnected","Tap above to choose another","0","0","0","0"};
            PlaybackState playback = controller == null ? null : controller.getPlaybackState();
            MediaMetadata metadata = controller == null ? null : controller.getMetadata();
            CharSequence title = metadata == null ? null
                    : metadata.getText(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
            if (title == null && metadata != null) {
                title = metadata.getText(MediaMetadata.METADATA_KEY_TITLE);
            }
            CharSequence subtitle = metadata == null ? null
                    : metadata.getText(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
            if (subtitle == null && metadata != null) {
                subtitle = metadata.getText(MediaMetadata.METADATA_KEY_ARTIST);
            }
            if (notification != null) {
                if (title == null) title = notification.extras.getCharSequence(
                        Notification.EXTRA_TITLE);
                if (subtitle == null) subtitle = notification.extras.getCharSequence(
                        Notification.EXTRA_TEXT);
                if (subtitle == null) subtitle = notification.extras.getCharSequence(
                        Notification.EXTRA_SUB_TEXT);
            }
            long duration = metadata == null ? 0L
                    : metadata.getLong(MediaMetadata.METADATA_KEY_DURATION);
            long actions = playback == null ? inferredNotificationActions(notification)
                    : playback.getActions();
            return new String[]{
                    "cast:" + sourcePackage,
                    clean(title, "Cast media"),
                    clean(subtitle, "Remote playback"),
                    String.valueOf(playback == null ? PlaybackState.STATE_NONE
                            : playback.getState()),
                    String.valueOf(actions),
                    String.valueOf(playback == null ? 0L
                            : playback.getPosition()),
                    String.valueOf(Math.max(0L, duration)),
                    controller==null?"":selectedKey+":"+controller.getSessionToken().hashCode()
            };
        }
    }

    static boolean seek(Context context,String identity,int fraction){
        synchronized(LOCK){if(autoMode&&remoteEnabled)return false;return seekLocked(context,identity,fraction,getMediaState(context));}
    }
    static boolean seek(Context context,String token,String identity,int fraction){
        synchronized(LOCK){
            try{
                if(!commandMatches(context,token))return false;
                String[] fresh=getMediaState(context);
                if(!publishedSource.equals(MediaCommandIdentity.source(fresh)))return false;
                return seekLocked(context,identity,fraction,fresh);
            }catch(RuntimeException unavailable){return false;}
        }
    }
    private static boolean seekLocked(Context context,String identity,int fraction,String[] state){
        if(identity==null||identity.isEmpty()||fraction<0||fraction>1000
                ||!AppPreferences.areRemoteCastControlsEnabled(context))return false;
        synchronized(LOCK){
            if(!identity.equals(MediaSeek.identity(state)))return false;
            if(selectedKey.startsWith("net:"))return NetworkCastMedia.seek(selectedKey,identity,fraction);
            if(selectedKey.startsWith("yt:"))return YouTubeTvMedia.seek(selectedKey,identity,fraction);
            if(selectedKey.startsWith(WebOsDevices.PREFIX)||selectedKey.startsWith("tv:")||RemoteMedia.handles(selectedKey)||controller==null)return false;
            controller.getTransportControls().seekTo(MediaSeek.target(Long.parseLong(state[6]),fraction));return true;
        }
    }
    public static boolean controlMedia(Context context, int action) {
        synchronized(LOCK){if(autoMode&&remoteEnabled||RemoteMedia.handles(selectedKey))return false;return controlMediaLocked(context,action);}
    }
    static boolean controlMedia(Context context,String token,int action){
        synchronized(LOCK){
            try{
                if(!commandMatches(context,token))return false;
                String[] fresh=getMediaState(context);
                if(!publishedSource.equals(MediaCommandIdentity.source(fresh)))return false;
                return controlMediaLocked(context,action);
            }catch(RuntimeException unavailable){return false;}
        }
    }
    private static boolean controlMediaLocked(Context context,int action){
        if (!AppPreferences.areRemoteCastControlsEnabled(context)) return false;
        synchronized (LOCK) {
            if(selectedKey.startsWith("adb:"))return AdbMediaDevices.control(selectedKey,action);
            if(selectedKey.startsWith(WebOsDevices.PREFIX))return WebOsDevices.control(context.getApplicationContext(),selectedKey,action);
            if(selectedKey.startsWith("tv:"))return TvRemoteDevices.control(selectedKey,action);
            if(RemoteMedia.handles(selectedKey))return RemoteMedia.control(context,selectedKey,action);
            if(selectedKey.startsWith("net:"))return NetworkCastMedia.control(selectedKey,action);
            if(selectedKey.startsWith("yt:"))return YouTubeTvMedia.control(selectedKey,action);
            if(!isAccessGranted(context))return false;
            resolveSelected(context);
            if (controller != null && controlController(controller, action)) return true;
            return sendNotificationAction(notification, action);
        }
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();connected=this;
        synchronized(LOCK){sources.clear();LG.close();pickerOpen=false;}
        // Shizuku's "enter pairing code" notification (works with Remote Cast controls off too).
        try { ShizukuPairingRelay.scan(this, getActiveNotifications()); }
        catch (RuntimeException unreadable) { Log.w(TAG, "Shizuku pairing scan failed: " + unreadable.getClass().getSimpleName()); }
        scanActiveNotifications();
        Log.i(TAG, "Remote Cast notification listener connected");
        notifyStatusChanged();
    }

    @Override
    public void onListenerDisconnected() {
        if(connected==this)connected=null;
        clearCandidate(null);
        ShizukuPairingRelay.listenerLost();  // No more Shizuku updates either
        ShizukuKeyCheck.listenerLost();
        Log.w(TAG, "Remote Cast notification listener disconnected");
        super.onListenerDisconnected();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (ShizukuPairingRelay.isPairing(sbn)) { ShizukuPairingRelay.posted(this, sbn); return; }
        if (ShizukuKeyCheck.isError(sbn)) { ShizukuKeyCheck.posted(this); return; }
        if (sbn == null
                || !AppPreferences.areRemoteCastControlsEnabled(this)) return;
        consider(sbn);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn == null) return;
        ShizukuPairingRelay.removed(sbn);
        clearCandidate(sbn.getKey());
    }

    private void scanActiveNotifications() {
        if (!AppPreferences.areRemoteCastControlsEnabled(this)) {
            clearCandidate(null);
            return;
        }
        try {
            StatusBarNotification[] active = getActiveNotifications();
            if (active == null) return;
            for (StatusBarNotification candidate : active) {
                if (candidate != null) {
                    consider(candidate);
                }
            }
            synchronized(LOCK){
                java.util.Set<String> present=new java.util.HashSet<>();
                for(StatusBarNotification item:active)if(item!=null)present.add(item.getKey());
                if(sources.containsKey(selectedKey)&&!present.contains(selectedKey)){
                    notificationAbsent=selectedKey;invalidateOwnershipLocked();
                }
                sources.keySet().removeIf(key->{if(present.contains(key))return false;AUTO.invalidate(key);return true;});
                notificationEvidence.keySet().removeIf(key->!present.contains(key));
                scheduleObserverLocked();
            }
            notifyStatusChanged();
        } catch (RuntimeException exception) {
            Log.w(TAG, "Could not scan active notifications", exception);
        }
    }

    private void consider(StatusBarNotification sbn) {
        Notification value = sbn.getNotification();
        if (!looksLikeMedia(value)) {clearCandidate(sbn.getKey());return;}
        MediaSession.Token token = mediaToken(value);
        if(!isCastPackage(sbn.getPackageName())&&token==null){clearCandidate(sbn.getKey());return;}
        // A real token is a source, but only a successful PLAYING observation can qualify for Auto.
        // A null/failed state remains unknown; admission must not keep an older replacement token.
        synchronized (LOCK) {
            loadChoiceLocked(this);
            StatusBarNotification previous=sources.get(sbn.getKey());
            MediaSession.Token previousToken=previous==null?null:mediaToken(previous.getNotification());
            if(!java.util.Objects.equals(previousToken,token)){
                notificationEvidence.remove(sbn.getKey());AUTO.invalidate(sbn.getKey());
                if(sbn.getKey().equals(selectedKey))invalidateOwnershipLocked();
            }
            sources.put(sbn.getKey(),sbn);
            if(!autoMode&&selectedKey.isEmpty())selectTargetLocked(sbn.getKey(),false,"");
            notification = value;
            sourcePackage = sbn.getPackageName();
            notificationKey = sbn.getKey();
            controller = token == null ? null : new MediaController(this, token);
        }
        Log.i(TAG, "Detected Cast media notification package=" + sbn.getPackageName()
                + " token=" + (token != null));
        notifyStatusChanged();
    }

    private static boolean looksLikeMedia(Notification value) {
        if (value == null) return false;
        if (mediaToken(value) != null) return true;
        if (Notification.CATEGORY_TRANSPORT.equals(value.category)) return true;
        return hasMediaActionLabel(value);
    }

    private static boolean hasMediaActionLabel(Notification value) {
        if (value.actions == null) return false;
        for (Notification.Action action : value.actions) {
            if (action == null || action.title == null) continue;
            String label = action.title.toString().toLowerCase(Locale.ROOT);
            if (label.contains("play") || label.contains("pause")
                    || label.contains("previous") || label.contains("next")
                    || label.contains("rewind") || label.contains("forward")) return true;
        }
        return false;
    }

    @SuppressWarnings("deprecation")
    private static MediaSession.Token mediaToken(Notification value) {
        if (value == null || value.extras == null) return null;
        if (Build.VERSION.SDK_INT >= 33) {
            return value.extras.getParcelable(Notification.EXTRA_MEDIA_SESSION,
                    MediaSession.Token.class);
        }
        return value.extras.getParcelable(Notification.EXTRA_MEDIA_SESSION);
    }

    private static boolean controlController(MediaController current, int action) {
        PlaybackState playback = current.getPlaybackState();
        long supported = playback == null ? 0L : playback.getActions();
        MediaController.TransportControls controls = current.getTransportControls();
        if (action == 1) {
            boolean playing = playback != null && (playback.getState()
                    == PlaybackState.STATE_PLAYING
                    || playback.getState() == PlaybackState.STATE_BUFFERING
                    || playback.getState() == PlaybackState.STATE_CONNECTING);
            long required=playing?PlaybackState.ACTION_PAUSE:PlaybackState.ACTION_PLAY;
            if((supported&(required|PlaybackState.ACTION_PLAY_PAUSE))==0)return false;
            if (playing) controls.pause(); else controls.play();
            return true;
        }
        if(action==6&&(supported&PlaybackState.ACTION_STOP)!=0){controls.stop();return true;}
        if (action == 2 && (supported & PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0L) {
            controls.skipToPrevious(); return true;
        }
        if (action == 3 && (supported & PlaybackState.ACTION_SKIP_TO_NEXT) != 0L) {
            controls.skipToNext(); return true;
        }
        if (action == 4) {
            if ((supported & PlaybackState.ACTION_REWIND) != 0L) controls.rewind();
            else if ((supported & PlaybackState.ACTION_SEEK_TO) != 0L && playback != null) {
                controls.seekTo(Math.max(0L, playback.getPosition() - 10_000L));
            } else return false;
            return true;
        }
        if (action == 5) {
            if ((supported & PlaybackState.ACTION_FAST_FORWARD) != 0L) controls.fastForward();
            else if ((supported & PlaybackState.ACTION_SEEK_TO) != 0L && playback != null) {
                controls.seekTo(playback.getPosition() + 10_000L);
            } else return false;
            return true;
        }
        return false;
    }

    private static boolean sendNotificationAction(Notification value, int requested) {
        if (value == null || value.actions == null) return false;
        for (Notification.Action action : value.actions) {
            if (action == null || action.actionIntent == null || action.title == null) continue;
            String label = action.title.toString().toLowerCase(Locale.ROOT);
            boolean match = requested == 1 && (label.contains("play") || label.contains("pause"))
                    || requested == 2 && (label.contains("previous") || label.contains("back"))
                    || requested == 3 && label.contains("next")
                    || requested == 4 && (label.contains("rewind") || label.contains("back 10"))
                    || requested == 5 && (label.contains("forward") || label.contains("ahead"));
            if (!match) continue;
            try {
                action.actionIntent.send();
                return true;
            } catch (android.app.PendingIntent.CanceledException exception) {
                Log.w(TAG, "Cast notification action was cancelled", exception);
            }
        }
        return false;
    }

    private static long inferredNotificationActions(Notification value) {
        long result = 0L;
        if (value == null || value.actions == null) return result;
        for (Notification.Action action : value.actions) {
            if (action == null || action.title == null) continue;
            String label = action.title.toString().toLowerCase(Locale.ROOT);
            if(action.actionIntent==null)continue;
            if(label.contains("play")||label.contains("pause"))result|=PlaybackState.ACTION_PLAY_PAUSE;
            if (label.contains("previous")) result |= PlaybackState.ACTION_SKIP_TO_PREVIOUS;
            if (label.contains("next")) result |= PlaybackState.ACTION_SKIP_TO_NEXT;
            if (label.contains("rewind") || label.contains("back 10")) {
                result |= PlaybackState.ACTION_REWIND;
            }
            if (label.contains("forward") || label.contains("ahead")) {
                result |= PlaybackState.ACTION_FAST_FORWARD;
            }
        }
        return result;
    }

    private static boolean isCastPackage(String packageName) {
        return GOOGLE_PLAY_SERVICES.equals(packageName) || GOOGLE_HOME.equals(packageName);
    }

    private static String clean(CharSequence value, String fallback) {
        if (value == null || value.toString().isBlank()) return fallback;
        return value.toString().trim();
    }

    private static void clearCandidate(String expectedKey) {
        synchronized (LOCK) {
            if(expectedKey!=null&&!sources.containsKey(expectedKey)&&!notificationEvidence.containsKey(expectedKey)
                    &&!expectedKey.equals(selectedKey))return;
            if(expectedKey==null){sources.clear();notificationEvidence.clear();notificationAbsent="";invalidateOwnershipLocked();}
            else{
                sources.remove(expectedKey);notificationEvidence.remove(expectedKey);AUTO.invalidate(expectedKey);
                if(expectedKey.equals(selectedKey)){notificationAbsent=expectedKey;invalidateOwnershipLocked();}
            }
            controller = null;
            notification = null;
            sourcePackage = "";
            notificationKey = "";
            scheduleObserverLocked();
        }
        notifyStatusChanged();
    }

    @Override public void onDestroy(){if(connected==this){connected=null;clearCandidate(null);}ShizukuPairingRelay.listenerLost();ShizukuKeyCheck.listenerLost();super.onDestroy();}
    static void notifyStatusChanged() {
        if(!statusQueued.compareAndSet(false,true))return;
        STATUS_MAIN.postDelayed(()->{
            statusQueued.set(false);
            for(Runnable listener:STATUS_LISTENERS)listener.run();
        },80);
    }
}
