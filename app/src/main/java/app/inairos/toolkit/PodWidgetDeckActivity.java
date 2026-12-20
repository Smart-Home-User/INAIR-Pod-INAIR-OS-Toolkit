package app.inairos.toolkit;

import android.app.Activity;
import android.app.ActivityOptions;
import android.appwidget.AppWidgetProviderInfo;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.hardware.SensorManager;
import android.hardware.Sensor;
import android.media.AudioManager;
import android.media.session.PlaybackState;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.MotionEvent;
import android.view.Display;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.io.ByteArrayOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.EnumMap;
import java.util.Map;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

/** Reversible standalone surface rendered above INAIR's untouched 416x416 Home activity. */
public class PodWidgetDeckActivity extends Activity {
    private static final String TAG = "INAIRWidgetDeck";
    static final String ACTION_OPEN = "app.inairos.toolkit.action.OPEN_POD_WIDGET_DECK";
    private static final String ACTION_NETWORK_SEARCH = WidgetSetupPolicy.POD_TV_ACTION;
    private static final String EXTRA_PREVIEW = "preview_while_external";
    private static final long MEDIA_REFRESH_MS = 3000L;
    private static WeakReference<PodWidgetDeckActivity> visible = new WeakReference<>(null);

    private final Handler main = new Handler(Looper.getMainLooper());
    private PrivilegeBridge privilege;
    private ExternalDisplayMonitor externalDisplayMonitor;
    private PodDeckView deck;
    private IrPageFlip irPageFlip;

    private void syncRemoteFlip() {
        if (irPageFlip == null || deck == null) return;
        irPageFlip.update(resumed && !previewMode && deck.page == WidgetPages.TV_REMOTE
                && tvRemote != null ? tvRemote.flipRemote() : null);
    }
    private AudioManager audio;
    private boolean receiverRegistered;
    private boolean previewMode;
    private PodWifiController podWifi;
    private PodDebuggingController debugging;
    private PodSettingsController podSettings;
    private BluetoothMouseController bluetoothMouse;
    private android.widget.FrameLayout deckContent;
    private PodBluetoothPairingPopup bluetoothPairing;
    private PodWidgetWakeState pairingScreen;
    private PodAccessDeckController accessControls;
    private PodAccessInlineView accessCanvas;
    private int accessReturnPage,lastAccessObservedPage=-1;
    private PodWifiStatus.Monitor wifiStatusMonitor;
    private PodVolumeController volume;
    private LgRemoteController tvRemote;
    private boolean resumed;

    private final Runnable mediaSourcesChanged=()->{
        if(!resumed||deck==null||deck.page!=PodDeckView.PAGE_MEDIA)return;
        main.removeCallbacks(this.mediaRefresh);main.post(this.mediaRefresh);
    };
    // Page changes and onResume post the first refresh immediately. The TV handoff has its own read.
    static boolean needsMediaRead(boolean resumed, int page) {
        return resumed && page == PodDeckView.PAGE_MEDIA;
    }

    private final Runnable mediaRefresh = new Runnable() {
        @Override public void run() {
            if (!resumed || isFinishing() || deck == null) return;
            if(!previewMode)NetworkCastMedia.visible(PodWidgetDeckActivity.this,deck.page==PodDeckView.PAGE_MEDIA);
            if(deck.page==7)refreshStandaloneTimeState();
            else if(deck.page==WidgetPages.BLUETOOTH_MOUSE)refreshBluetoothMouseState();
            else if (needsMediaRead(resumed, deck.page)) privilege.getMediaState(state -> {
                if (deck != null && !isFinishing() && needsMediaRead(resumed, deck.page))
                    deck.setMediaState(MediaState.parse(state));
            });
            deck.refreshStatus();
            updateScreenAwake();
            long delay=MEDIA_REFRESH_MS;
            if(deck.page==7)delay=deck.deckState.timeRunning?400L:1000L;
            else if(deck.page==WidgetPages.BLUETOOTH_MOUSE&&bluetoothMouse!=null&&bluetoothMouse.countdownActive())delay=1000L;
            main.postDelayed(this,delay);
        }
    };
    private PodDebuggingAwakeLease debuggingPageAwakeLease;

    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (deck == null || intent == null) return;
            int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = Math.max(1, intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
            int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS,
                    BatteryManager.BATTERY_STATUS_UNKNOWN);
            int plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
            int health = intent.getIntExtra(BatteryManager.EXTRA_HEALTH,
                    BatteryManager.BATTERY_HEALTH_UNKNOWN);
            deck.setBattery(level < 0 ? -1 : Math.round(level * 100f / scale),
                    plugged != 0,
                    status == BatteryManager.BATTERY_STATUS_CHARGING,
                    health == BatteryManager.BATTERY_HEALTH_OVERHEAT
                            || health == BatteryManager.BATTERY_HEALTH_DEAD
                            || health == BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE
                            || health == BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE);
        }
    };

    static void toggle(Context context) {
        toggle(context, false);
    }

    static void toggle(Context context, boolean previewMode) {
        PodWidgetDeckActivity current = visible.get();
        if (current != null && !current.isFinishing()) {
            current.runOnUiThread(current::returnToInairHome);
            return;
        }
        if (!AppPreferences.isWidgetDeckEnabled(context)) {
            Log.i(TAG, "Widget Deck activation ignored because it is disabled");
            return;
        }
        Intent intent = new Intent(context, PodWidgetDeckActivity.class)
                .putExtra(EXTRA_PREVIEW, previewMode)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        try {
            Bundle options = ActivityOptions.makeBasic()
                    .setLaunchDisplayId(Display.DEFAULT_DISPLAY)
                    .toBundle();
            context.startActivity(intent, options);
        } catch (RuntimeException exception) {
            Log.e(TAG, "Could not open standalone Widget Deck", exception);
        }
    }

    private boolean acceptTvRequest(Intent incoming){
        if(!ACTION_NETWORK_SEARCH.equals(incoming.getAction()))return false;
        long ticket=incoming.getLongExtra(WidgetSetupPolicy.POD_TV_EXTRA,0);
        String refusal=getDisplayId()!=Display.DEFAULT_DISPLAY?"opened_on_display_"+getDisplayId()
                :ExternalDisplayMonitor.isExternalOrMiracastActive(this)?"external_display":ControlOverlayService.podTvRefusal(ticket);
        if(refusal!=null){
            ControlOverlayService.rejectForegroundSearch(ticket,"activity_ineligible "+refusal);return false;
        }
        // Only the fixed action and this in-process request can enter the remote setup deck.
        setIntent(new Intent(this,PodTvSetupActivity.class).setAction(ACTION_NETWORK_SEARCH)
                .putExtra(WidgetSetupPolicy.POD_TV_EXTRA,ticket));
        android.util.Log.i("ToolkitTvSetup","pod_setup_activity_opened");
        return true;
    }
    @Override protected void onNewIntent(Intent request) {
        super.onNewIntent(request);
        if(this instanceof PodTvSetupActivity){
            if(acceptTvRequest(request) && resumed)takeNetworkSearch();
        }else setIntent(request);
    }

    @Override protected void onPostResume() {
        super.onPostResume();
        if (this instanceof PodTvSetupActivity && ACTION_NETWORK_SEARCH.equals(getIntent().getAction())) takeNetworkSearch();
    }

    private void takeNetworkSearch() {
        if (!(this instanceof PodTvSetupActivity) || !ACTION_NETWORK_SEARCH.equals(getIntent().getAction()) || !resumed || isFinishing()) return;
        long ticket=getIntent().getLongExtra(WidgetSetupPolicy.POD_TV_EXTRA,0);
        getIntent().setAction(null).removeExtra(WidgetSetupPolicy.POD_TV_EXTRA);
        String refusal=previewMode?"preview":deck==null?"no_deck":getDisplayId()!=Display.DEFAULT_DISPLAY?"opened_on_display_"+getDisplayId()
                :ExternalDisplayMonitor.isExternalOrMiracastActive(this)?"external_display":null;
        if (refusal!=null){ControlOverlayService.rejectForegroundSearch(ticket,"activity_ineligible "+refusal);return;}
        String changed=ControlOverlayService.podTvRefusal(ticket);
        LgRemoteController.ForegroundSearch target = changed==null?ControlOverlayService.takeForegroundSearch(ticket):null;
        if(target==null){ControlOverlayService.rejectForegroundSearch(ticket,"request_changed "+(changed==null?"taken":changed));finish();return;}
        deck.setPageInternal(WidgetPages.TV_REMOTE);
        tvRemote.visible(true);
        tvRemote.retryInForeground(target);
    }

    /** Explicit app-settings link into an existing Pod-only child page. */
    static void openSettingsChild(Context context, int page) {
        if (!WidgetPages.isPodSettingsPage(page) || page == WidgetPages.POD_SETTINGS) return;
        if (ExternalDisplayMonitor.isExternalOrMiracastActive(context)) {
            Toast.makeText(context, "Disconnect the external display to open this Pod page", Toast.LENGTH_LONG).show();
            return;
        }
        Intent intent = new Intent(context, PodWidgetDeckActivity.class).putExtra("settings_child", page);
        try { context.startActivity(intent, ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle()); }
        catch (RuntimeException unavailable) { Toast.makeText(context, "Pod page unavailable", Toast.LENGTH_SHORT).show(); }
    }

    static void closeIfVisible() {
        PodWidgetDeckActivity current = visible.get();
        if (current != null && !current.isFinishing()) {
            current.runOnUiThread(current::returnToInairHome);
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if(this instanceof PodTvSetupActivity && !acceptTvRequest(getIntent())){finish();return;}
        if (!AppPreferences.isWidgetDeckEnabled(this)) {
            finishAndRemoveTask();
            return;
        }
        previewMode = getIntent().getBooleanExtra(EXTRA_PREVIEW, false);
        visible = new WeakReference<>(this);
        Window window = getWindow();
        window.setStatusBarColor(Color.BLACK);
        window.setNavigationBarColor(Color.BLACK);
        window.setDimAmount(0f);
        privilege = PrivilegeBridge.get(this);
        privilege.connectSelected(false);
        podSettings = new PodSettingsController(this, () -> {
            if (deck != null) {
                PodSettingsState current = podSettings.snapshot();
                deck.deckState.withPodSettings(current);
                deck.podSettingsPress.updateAvailability(current.brightnessAvailable(), current.brightnessResetAvailable());
                deck.refreshStatus();
            }
        });
        audio = getSystemService(AudioManager.class);
        volume=new PodVolumeController(this,()->{if(deck!=null)deck.refreshStatus();},
                ()->HapticEngine.perform(this,HapticEngine.VOLUME_STEP),
                ()->HapticEngine.perform(this,HapticEngine.VOLUME_LIMIT));
        irPageFlip=new IrPageFlip(this,flipped->{
            float rotation=flipped?180f:0f;
            if(deck!=null && deck.getRotation()!=rotation){
                deck.tvPress.cancel();
                // View rotation also maps Android's hit tests and hover into the rotated coordinates.
                deck.setRotation(rotation);
            }
        });
        tvRemote=new LgRemoteController(this,()->{
            syncRemoteFlip();
            if(deck!=null){deck.deckState.tvRemote=tvRemote.frame();deck.tvPress.frame(deck.deckState.tvRemote.keys());deck.invalidate();}
        });
        tvRemote.mediaControls=()->{
            NetworkCastMedia.visible(this,true);
            // The page opens with this device's name and buttons already in place.
            privilege.getMediaState(source->{
                if(isFinishing()||deck.page!=WidgetPages.TV_REMOTE||!tvRemote.leavingForMedia())return;
                deck.setMediaState(MediaState.parse(source));
                deck.setPageInternal(PodDeckView.PAGE_MEDIA);
            });
        };
        deck = new PodDeckView(this, new PodDeckView.Host() {
            @Override public void onTvRemote(int token){
                if(resumed&&!previewMode&&deck.page==WidgetPages.TV_REMOTE)tvRemote.act(token);
            }
            @Override public void onMediaSetup(ManualMediaAddress.Kind kind){
                if(!resumed||previewMode)return;
                deck.setPageInternal(WidgetPages.TV_REMOTE);
                tvRemote.mediaOptions(kind);
            }
            @Override public void onMediaRemote(){
                if(!resumed||previewMode)return;
                String id=RemoteCastNotificationService.shownRemote();
                deck.setPageInternal(WidgetPages.TV_REMOTE);
                tvRemote.open(id);
                HapticEngine.perform(PodWidgetDeckActivity.this,HapticEngine.TICK);
            }
            @Override public void onExit() { returnToInairHome(); }
            @Override public void onUtilitiesKeepAwake(){
                if(previewMode)return;
                boolean enabled=!WidgetScreenAwakeSettings.utilitiesEnabled(PodWidgetDeckActivity.this);
                WidgetScreenAwakeSettings.setUtilities(PodWidgetDeckActivity.this,enabled);
                if(privilege!=null&&privilege.isConnected())privilege.configureUtilitiesKeepAwake(enabled);
                deck.refreshStatus();updateScreenAwake();ControlOverlayService.refreshWidgetDeckPolicy(PodWidgetDeckActivity.this);
                HapticEngine.perform(PodWidgetDeckActivity.this,HapticEngine.TICK);
            }
            @Override public void onRemoteControlsKeepAwake(){
                if(previewMode||!resumed||deck==null||deck.page!=WidgetPages.REMOTE_CONTROLS)return;
                boolean enabled=!WidgetScreenAwakeSettings.remoteControlsEnabled(PodWidgetDeckActivity.this);
                WidgetScreenAwakeSettings.setRemoteControls(PodWidgetDeckActivity.this,enabled);
                if(privilege!=null&&privilege.isConnected())privilege.configureRemoteControlsKeepAwake(enabled);
                deck.refreshStatus();updateScreenAwake();ControlOverlayService.refreshWidgetDeckPolicy(PodWidgetDeckActivity.this);
            }
            @Override public void onPodSettingsAction(int action, int value) {
                if (previewMode || !resumed || deck == null || deck.page != WidgetPages.POD_SETTINGS) return;
                handleSettingsAction(podSettings, action, value);
            }
            @Override public void onTimeAction(int action) {
                if(standaloneTimeReady()&&ControlOverlayService.timeToolActivityAction(action,-1,-1))refreshStandaloneTimeState();
            }
            @Override public void onTimeAdjust(int action,int mode,int selectedField) {
                if(standaloneTimeReady()&&ControlOverlayService.timeToolActivityAction(action,mode,selectedField))refreshStandaloneTimeState();
            }
            @Override public void onClockShortcut(int action) { handleClockShortcut(action); }
            @Override public void onMediaSeek(String token,String identity,int fraction){if(!previewMode)privilege.seekMedia(token,identity,fraction);}
            @Override public void onMediaAction(String token,int action) {
                privilege.controlMedia(token,action);
                HapticEngine.perform(PodWidgetDeckActivity.this, HapticEngine.ACTION);
                main.removeCallbacks(mediaRefresh);
                main.postDelayed(mediaRefresh, 180L);
            }
            @Override public void onVolume(int direction) { adjustVolume(direction); }
            @Override public void onVolumePercent(int percent){if(!previewMode)volume.setPercent(percent);}
            @Override public void onVolumeMute(){if(!previewMode)volume.toggleMute();}
            @Override public void onVolumeStep(int direction){if(!previewMode)volume.step(direction);}
            @Override public PodVolumeController.State volumeState(){return volume.snapshot();}
            @Override public void onPageChanged(int page){
                tvRemote.visible(resumed&&!previewMode&&page==WidgetPages.TV_REMOTE);
                syncRemoteFlip();
                if(page==WidgetPages.CONTROLS&&lastAccessObservedPage>=0&&lastAccessObservedPage!=WidgetPages.CONTROLS)accessReturnPage=lastAccessObservedPage;
                lastAccessObservedPage=page;
                volume.setVisible(resumed&&page==2);if(debugging!=null)debugging.visible(resumed&&page==WidgetPages.DEBUGGING&&!previewMode);
                if(accessControls!=null&&page!=WidgetPages.CONTROLS)accessControls.visibility(false);
                if(page==WidgetPages.CONTROLS)openDefaultAccessControls();updateScreenAwake();
                syncBluetoothMouse();
                if(page==7)refreshStandaloneTimeState();
                if (podSettings != null) podSettings.visible(resumed && !previewMode && page == WidgetPages.POD_SETTINGS);
                if(resumed){main.removeCallbacks(mediaRefresh);main.post(mediaRefresh);}
            }
            @Override public boolean onBluetoothTouch(MotionEvent event,float offsetX,float offsetY,float scale){
                return !previewMode&&resumed&&bluetoothMouse!=null&&bluetoothMouse.localTouch(event,offsetX,offsetY,scale);
            }
            @Override public void onAccessControls(int target){if(accessControls!=null)accessControls.open(target,android.os.SystemClock.elapsedRealtimeNanos());}
            @Override public void onDebuggingAction(int action){if(debugging!=null)debugging.action(action);}
            @Override public String privilegeStatus() { return privilege.describeState(); }
            @Override public String controllerStatus() {
                return switch (AppPreferences.getControllerState(PodWidgetDeckActivity.this)) {
                    case ACTIVE -> "Custom gestures";
                    case NATIVE -> "Native monitor";
                    case STARTING -> "Starting";
                    case STOPPED -> "Stopped";
                };
            }
            @Override public PodWifiStatus.Snapshot wifiStatus() {
                return wifiStatusMonitor==null?PodWifiStatus.read(PodWidgetDeckActivity.this):wifiStatusMonitor.snapshot();
            }
            @Override public int volumePercent() { return PodWidgetDeckActivity.this.volumePercent(); }
        });
        android.widget.FrameLayout content=new android.widget.FrameLayout(this);
        deckContent=content;
        content.addView(deck,new android.widget.FrameLayout.LayoutParams(-1,-1));
        accessCanvas=new PodAccessInlineView(this,(owner,session,revision,action)->{if(accessControls!=null)accessControls.action(owner,session,revision,action);});
        content.addView(accessCanvas,new android.widget.FrameLayout.LayoutParams(-1,-1));setContentView(content);
        accessControls=new PodAccessDeckController(this,privilege,new PodAccessDeckController.Host(){
            public boolean available(){return resumed&&!previewMode&&deck.page==WidgetPages.CONTROLS&&privilege.isConnected()
                    &&AppPreferences.isControllerRequested(PodWidgetDeckActivity.this)&&!ExternalDisplayMonitor.isExternalOrMiracastActive(PodWidgetDeckActivity.this);}
            public void frame(Object owner,long session,long revision,int[] targets,byte[] png){if(available())accessCanvas.frame(owner,session,revision,targets,png);}
            public void directory(Object owner,long session,long revision){accessCanvas.clear();}
            public void hidden(){accessCanvas.clear();}
            public void exit(){returnToInairHome();}
            public void back(){
                int page=WidgetPageResumePolicy.page(true,accessReturnPage,0,AppPreferences.getEnabledWidgetPageIds(PodWidgetDeckActivity.this));
                deck.setPageInternal(WidgetPages.POD_SETTINGS);
            }
        });
        debugging=new PodDebuggingController(this,privilege::wirelessDebugging,()->{
            if(deck!=null){deck.deckState.debugging=debugging.state;deck.invalidate();updateScreenAwake();}
        });
        wifiStatusMonitor=new PodWifiStatus.Monitor(this,()->{if(deck!=null)deck.refreshStatus();});
        PodUi.immersive(deck);

        externalDisplayMonitor = new ExternalDisplayMonitor(this, connected -> {
            if (connected) {
                Log.i(TAG, "External display became active; closing Pod-only Widget Deck");
                closeForExternalDisplay();
            }
        });
        if (externalDisplayMonitor.start() && !previewMode) {
            Log.i(TAG, "External display already active; Widget Deck not shown");
            Toast.makeText(this,
                    "Disconnect HDMI or Miracast to preview Pod Widget Deck",
                    Toast.LENGTH_LONG).show();
            closeForExternalDisplay();
            return;
        }
        int requested = getIntent().getIntExtra("settings_child", -1);
        if (this instanceof PodTvSetupActivity) deck.setPageInternal(WidgetPages.TV_REMOTE);
        else if (PodSettingsLayout.isChild(requested)) deck.setPageInternal(requested);
        Log.i(TAG, "Standalone Widget Deck opened on display=" + getDisplayId());
    }

    @Override
    protected void onResume() {
        super.onResume();
        if(isFinishing()||deck==null)return;
        if (!previewMode && ExternalDisplayMonitor.isExternalOrMiracastActive(this)) {
            closeForExternalDisplay(); return;
        }
        resumed=true;
        if(tvRemote!=null)tvRemote.visible(!previewMode&&deck!=null&&deck.page==WidgetPages.TV_REMOTE);
        syncRemoteFlip();
        syncBluetoothMouse();
        if (podSettings != null) podSettings.visible(!previewMode && deck != null && deck.page == WidgetPages.POD_SETTINGS);
        RemoteCastNotificationService.addStatusListener(mediaSourcesChanged);
        openDefaultAccessControls();
        if(debugging!=null)debugging.visible(deck!=null&&deck.page==WidgetPages.DEBUGGING&&!previewMode);
        if(deck!=null)deck.shortcutUi.visible(deck.page==WidgetPages.SHORTCUTS);
        if(volume!=null)volume.setVisible(deck!=null&&deck.page==2);
        visible = new WeakReference<>(this);
        PodUi.immersive(deck);
        if(wifiStatusMonitor!=null)wifiStatusMonitor.start();
        if (!receiverRegistered) {
            registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            receiverRegistered = true;
        }
        main.removeCallbacks(mediaRefresh);
        main.post(mediaRefresh);
        updateScreenAwake();
    }

    private void openDefaultAccessControls(){
        if(accessControls==null||accessControls.isOpen()||deck==null||deck.page!=WidgetPages.CONTROLS||!resumed||previewMode)return;
        accessControls.open(AppPreferences.getPrivilegeMode(this)==AppPreferences.PrivilegeMode.ROOT?PodAccessState.ROOT:PodAccessState.SHIZUKU,
                android.os.SystemClock.elapsedRealtimeNanos());
    }

    private boolean microphoneAllowed(){
        return checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==android.content.pm.PackageManager.PERMISSION_GRANTED;
    }
    private void syncBluetoothMouse(){
        boolean show=!previewMode&&resumed&&!isFinishing()&&deck!=null&&deck.page==WidgetPages.BLUETOOTH_MOUSE;
        // Rendering a sheet/page and opening a read-only preview never creates a Bluetooth session owner.
        if(show&&bluetoothMouse==null)bluetoothMouse=new BluetoothMouseController(this,new BluetoothMouseController.Host(){
            @Override public void changed(){
                refreshBluetoothMouseState();
                if(resumed&&deck!=null&&deck.page==WidgetPages.BLUETOOTH_MOUSE){main.removeCallbacks(mediaRefresh);main.post(mediaRefresh);}
            }
            @Override public void settings(boolean guide){
                if(bluetoothMouse!=null)bluetoothMouse.visible(false);
                BluetoothMouseSettingsActivity.openFromPod(PodWidgetDeckActivity.this,guide);
            }
            @Override public boolean prepareConnection(){return resumed&&!previewMode&&!isFinishing();}
            // Voice: microphone permission, asked for through Shizuku or Root only when the mic is tapped.
            @Override public void microphone(boolean on,boolean ask,java.util.function.Consumer<Boolean> ready){
                if(!on||microphoneAllowed()){ready.accept(on);return;}
                PrivilegeBridge bridge=PrivilegeBridge.get(PodWidgetDeckActivity.this);
                if(!ask||bridge==null||!bridge.isConnected()){ready.accept(false);return;}
                bridge.setToolkitRuntimePermission(android.Manifest.permission.RECORD_AUDIO,true,
                        accepted->main.post(()->ready.accept(!isFinishing()&&microphoneAllowed())));
            }
        });
        if(bluetoothMouse!=null)bluetoothMouse.visible(show);
        refreshBluetoothMouseState();
    }
    private void refreshBluetoothMouseState(){
        if(deck==null)return;
        syncBluetoothPairing();
        deck.deckState.withBluetooth(bluetoothMouse==null?BluetoothMouseUiState.empty():bluetoothMouse.uiState());
        deck.invalidate();
    }
    private boolean pairingCurrent(PodBluetoothPairingPopup popup){
        return popup!=null&&bluetoothPairing==popup&&resumed&&!previewMode&&!isFinishing()
                &&deck!=null&&deck.page==WidgetPages.BLUETOOTH_MOUSE&&bluetoothMouse!=null
                &&bluetoothMouse.pairingCurrent(popup.prompt)&&privilege.getConnectionIdentity()==popup.prompt.helper
                &&pairingScreen!=null&&pairingScreen.awakeUnlocked()
                &&!ExternalDisplayMonitor.isExternalOrMiracastActive(this);
    }
    private void syncBluetoothPairing(){
        BluetoothMousePairingCoordinator.Prompt wanted=resumed&&!previewMode&&!isFinishing()
                &&deck.page==WidgetPages.BLUETOOTH_MOUSE&&bluetoothMouse!=null?bluetoothMouse.pairingPrompt():null;
        if(wanted!=null&&!bluetoothMouse.pairingCurrent(wanted))wanted=null;
        if(bluetoothPairing!=null&&bluetoothPairing.prompt!=wanted)closeBluetoothPairing();
        if(wanted==null||deckContent==null)return;
        if(bluetoothPairing==null){
            if(pairingScreen==null)pairingScreen=new PodWidgetWakeState(this);
            bluetoothPairing=new PodBluetoothPairingPopup(this,wanted,false,new PodBluetoothPairingPopup.Host(){
                public boolean current(PodBluetoothPairingPopup popup){return pairingCurrent(popup);}
                public long nextRevision(){return PrivilegeBridge.nextPodBluetoothFrameRevision();}
                public boolean present(PodBluetoothPairingPopup popup,byte[] png){return false;}
                public void decide(PodBluetoothPairingPopup popup,boolean accept){
                    if(pairingCurrent(popup))bluetoothMouse.pairingDecision(popup.prompt,accept);
                }
                public void done(PodBluetoothPairingPopup popup){
                    if(bluetoothPairing!=popup){popup.close();return;}
                    closeBluetoothPairing();if(bluetoothMouse!=null)bluetoothMouse.cancelPairingPrompt(popup.prompt);
                }
            });
            deckContent.addView(bluetoothPairing.view(),new android.widget.FrameLayout.LayoutParams(-1,-1));
        }
        bluetoothPairing.update(bluetoothMouse.pairingSubmitting());
    }
    private void closeBluetoothPairing(){
        PodBluetoothPairingPopup popup=bluetoothPairing;bluetoothPairing=null;
        if(popup!=null){if(deckContent!=null)deckContent.removeView(popup.view());popup.close();}
    }

    @Override
    protected void onPause() {
        if(tvRemote!=null)tvRemote.visible(false);
        if(irPageFlip!=null)irPageFlip.update(null);
        if(deck!=null)deck.cancelTimeToolInput();
        resumed=false;
        if (podSettings != null) podSettings.visible(false);
        if (deck != null) deck.podSettingsPress.cancel();
        closeBluetoothPairing();
        if(bluetoothMouse!=null)bluetoothMouse.visible(false);
        RemoteCastNotificationService.removeStatusListener(mediaSourcesChanged);
        if(accessControls!=null)accessControls.visibility(false);
        updateScreenAwake();
        if(debugging!=null)debugging.visible(false);
        if(volume!=null)volume.setVisible(false);
        if(deck!=null){
            deck.cancelVolumeInput();
            deck.remotePress.cancel();
        }
        if(wifiStatusMonitor!=null)wifiStatusMonitor.stop();
        if(podWifi!=null)podWifi.close();
        if(deck!=null)deck.deckState.wifi=new PodWifiBrowser.State();
        if(deck!=null)deck.shortcutUi.visible(false);
        if(!previewMode)NetworkCastMedia.visible(this,false);
        main.removeCallbacks(mediaRefresh);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        closeBluetoothPairing();
        if(bluetoothMouse!=null){bluetoothMouse.close();bluetoothMouse=null;}
        RemoteCastNotificationService.removeStatusListener(mediaSourcesChanged);
        if(accessControls!=null)accessControls.close();
        if(debuggingPageAwakeLease!=null){debuggingPageAwakeLease.close();debuggingPageAwakeLease=null;}
        if(debugging!=null)debugging.close();
        if(podSettings!=null)podSettings.close();
        if(volume!=null)volume.close();
        if(wifiStatusMonitor!=null)wifiStatusMonitor.stop();
        if(!previewMode)NetworkCastMedia.visible(this,false);
        main.removeCallbacks(mediaRefresh);
        if (receiverRegistered) {
            try { unregisterReceiver(batteryReceiver); }
            catch (RuntimeException ignored) {}
            receiverRegistered = false;
        }
        if (externalDisplayMonitor != null) externalDisplayMonitor.stop();
        if (visible.get() == this) visible = new WeakReference<>(null);
        Log.i(TAG, "Standalone Widget Deck closed; INAIR Home revealed");
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (deck != null && deck.accuracy.open()) {
            deck.accuracy.leave();
            deck.invalidate();
            return;
        }
        if(bluetoothPairing!=null){closeBluetoothPairing();if(bluetoothMouse!=null)bluetoothMouse.cancelPairingPrompt();return;}
        if (deck != null && deck.page == WidgetPages.DEBUGGING && debugging != null && debugging.state.mode != 0) {
            debugging.action(PodDebuggingWidget.BACK); return;
        }
        if (deck != null && deck.page == WidgetPages.CONTROLS && accessControls != null && accessControls.isOpen()) {
            accessControls.back(); return;
        }
        if (deck != null && PodSettingsLayout.isChild(deck.page)) {
            deck.setPageInternal(WidgetPages.POD_SETTINGS); return;
        }
        returnToInairHome();
    }
    private void closeForExternalDisplay() {
        resumed = false;
        if (podSettings != null) podSettings.visible(false);
        if (deck != null) deck.podSettingsPress.cancel();
        closeBluetoothPairing();
        if(bluetoothMouse!=null)bluetoothMouse.visible(false);
        updateScreenAwake();
        if (debugging != null) debugging.visible(false);
        if (volume != null) volume.setVisible(false);
        if (wifiStatusMonitor != null) wifiStatusMonitor.stop();
        main.removeCallbacks(mediaRefresh);
        // Reveal native controls without launching Home over the external app.
        finish();
    }
    private void updateScreenAwake(){
        boolean keep=WidgetScreenAwakeSettings.shouldHold(WidgetScreenAwakeSettings.enabled(this),WidgetScreenAwakeSettings.utilitiesEnabled(this),
                WidgetScreenAwakeSettings.remoteControlsEnabled(this),
                deck!=null&&deck.page==WidgetPages.CAMERA&&deck.deckState.camera.live(),resumed&&!previewMode,
                deck==null?-1:deck.page,ExternalDisplayMonitor.isExternalOrMiracastActive(this),true,AppPreferences.isControllerRequested(this)&&privilege!=null&&privilege.isConnected(),isFinishing());
        if(deck!=null)keep|=TimeToolAwakePolicy.hold(deck.page,deck.deckState.timeMode,
                deck.deckState.timeRunning,deck.deckState.timeValueMs,deck.deckState.timeRunning,
                resumed&&!previewMode,ExternalDisplayMonitor.isExternalOrMiracastActive(this),
                AppPreferences.isControllerRequested(this)&&privilege!=null&&privilege.isConnected(),isFinishing());
        if(keep)getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if(keep){if(debuggingPageAwakeLease==null)debuggingPageAwakeLease=new PodDebuggingAwakeLease(this,main);debuggingPageAwakeLease.update(true);}
        else if(debuggingPageAwakeLease!=null){debuggingPageAwakeLease.close();debuggingPageAwakeLease=null;}
    }

    private void returnToInairHome() {
        if (isFinishing()) return;
        try {
            Intent home = new Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                            | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            Bundle options = ActivityOptions.makeBasic()
                    .setLaunchDisplayId(Display.DEFAULT_DISPLAY)
                    .toBundle();
            startActivity(home, options);
        } catch (RuntimeException exception) {
            Log.w(TAG, "INAIR Home launch was unavailable; revealing previous screen", exception);
        }
        finishAndRemoveTask();
        overridePendingTransition(0, 0);
    }

    private boolean standaloneTimeReady() {
        return resumed&&!previewMode&&!isFinishing()&&deck!=null&&deck.page==7
                &&!ExternalDisplayMonitor.isExternalOrMiracastActive(this);
    }
    private void refreshStandaloneTimeState() {
        if(deck==null||deck.page!=7||previewMode)return;
        if(standaloneTimeReady()&&ControlOverlayService.widgetPreviewState().timeMode==0)
            ControlOverlayService.timeToolActivityAction(1,-1,-1);
        deck.setDeckState(ControlOverlayService.widgetPreviewState());
        updateScreenAwake();
    }

    static void handleSettingsAction(PodSettingsController controller, int action, int value) {
        if (controller == null) return;
        PodSettingsState state = controller.snapshot();
        switch (action) {
            case PodSettingsLayout.BRIGHTNESS -> controller.setPercent(value);
            case PodSettingsLayout.RESET_BRIGHTNESS -> {
                if (state.brightnessResetAvailable()) controller.setPercent(PodBrightnessPolicy.RESET_PERCENT);
            }
            case PodSettingsLayout.AWAKE_DEBUGGING -> controller.setKeepAwake(0, !state.debuggingAwake);
            case PodSettingsLayout.AWAKE_UTILITIES -> controller.setKeepAwake(1, !state.utilitiesAwake);
            case PodSettingsLayout.AWAKE_REMOTE -> controller.setKeepAwake(2, !state.remoteControlsAwake);
            case PodSettingsLayout.LOW_POWER_STANDBY -> controller.toggleLowPowerStandby();
            // Widget setup page choices.
            case PodWidgetSetupLayout.INDICATOR_ALWAYS, PodWidgetSetupLayout.INDICATOR_TOUCH, PodWidgetSetupLayout.INDICATOR_OFF ->
                    controller.setIndicator(action - PodWidgetSetupLayout.INDICATOR_ALWAYS);
            case PodWidgetSetupLayout.CAMERA_FULL, PodWidgetSetupLayout.CAMERA_ROUND, PodWidgetSetupLayout.CAMERA_POD ->
                    controller.setCameraStyle(action - PodWidgetSetupLayout.CAMERA_FULL);
            case PodWidgetSetupLayout.SHOTS_OFF, PodWidgetSetupLayout.SHOTS_ROUND, PodWidgetSetupLayout.SHOTS_POD ->
                    controller.setScreenshots(action - PodWidgetSetupLayout.SHOTS_OFF);
            // Status row choice.
            case PodWidgetSetupLayout.CLOSE_TOUCH, PodWidgetSetupLayout.CLOSE_ALWAYS ->
                    controller.setCloseMode(action-PodWidgetSetupLayout.CLOSE_TOUCH);
            case PodWidgetSetupLayout.STATUS_ALWAYS, PodWidgetSetupLayout.STATUS_TOUCH, PodWidgetSetupLayout.STATUS_OFF ->
                    controller.setStatusRow(action - PodWidgetSetupLayout.STATUS_ALWAYS);
            default -> { }
        }
    }

    private void adjustVolume(int direction) {
        if (audio == null) return;
        int adjustment = direction > 0 ? AudioManager.ADJUST_RAISE
                : direction < 0 ? AudioManager.ADJUST_LOWER
                : AudioManager.ADJUST_TOGGLE_MUTE;
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, adjustment, 0);
        HapticEngine.perform(this, HapticEngine.TICK);
        if (deck != null) deck.refreshStatus();
    }

    static int wifiState(Context context) {
        try {
            android.net.wifi.WifiManager wifi = context.getApplicationContext()
                    .getSystemService(android.net.wifi.WifiManager.class);
            if (wifi == null) return -1;
            int state = wifi.getWifiState();
            if (state == android.net.wifi.WifiManager.WIFI_STATE_ENABLED) return 1;
            if (state == android.net.wifi.WifiManager.WIFI_STATE_DISABLED) return 0;
            return -1;
        } catch (RuntimeException unavailable) { return -1; }
    }

    private void handleClockShortcut(int action) {
        if (deck == null) return;
        if (previewMode) return;
        if (action == ClockShortcuts.CAST) {
            returnToInairHome();
            privilege.openPodCastPage(result -> {
                if (!PodCastNavigator.OPENED.equals(result) && !PodCastNavigator.CANCELLED.equals(result))
                    Toast.makeText(this, result, Toast.LENGTH_LONG).show();
            });
            return;
        }
        if(podWifi==null)podWifi=new PodWifiController(this,privilege,()->{
            if(deck!=null && !isFinishing()){deck.deckState.wifi=podWifi.snapshot();deck.invalidate();}
        });
        if(action==ClockShortcuts.WIFI)podWifi.open();
        else if(action==ClockShortcuts.WIFI_CLOSE)podWifi.close();
        else podWifi.action(action);
        deck.deckState.wifi=podWifi.snapshot();
        deck.invalidate();
    }

    private int volumePercent() {
        if (audio == null) return 0;
        int max = Math.max(1, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        return Math.round(audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100f / max);
    }

    private int getDisplayId() {
        if (Build.VERSION.SDK_INT >= 30) {
            return getDisplay() == null ? 0 : getDisplay().getDisplayId();
        }
        return getWindowManager().getDefaultDisplay().getDisplayId();
    }

    static byte[] renderDeck(Context context, String[] mediaValues, String privilegeStatus) {
        return renderDeck(context, mediaValues, privilegeStatus, DeckState.empty());
    }

    static byte[] renderDeck(Context context, String[] mediaValues, String privilegeStatus,
            DeckState state) {
        return renderDeck(context,mediaValues,privilegeStatus,state,null);
    }

    /** Optional numeric startup measurements only; never changes the rendered content. */
    static final class RenderTiming {
        long viewMs,drawMs,encodeMs,totalMs;
    }

    static byte[] renderDeck(Context context,String[] mediaValues,String privilegeStatus,
            DeckState state,RenderTiming timing) {
        long start=timing==null?0:android.os.SystemClock.elapsedRealtime();
        PodDeckView view = createRenderView(context, mediaValues, privilegeStatus, state);
        long created=timing==null?0:android.os.SystemClock.elapsedRealtime();
        Bitmap sheet = Bitmap.createBitmap(416, WidgetPages.SHEET_HEIGHT, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(sheet);
        for (int page = 0; page < WidgetPages.COUNT; page++) {
            canvas.save();
            canvas.translate(0f, page * 416f);
            canvas.clipRect(0, 0, 416, 416);
            view.setPageInternal(page);
            view.draw(canvas);
            canvas.restore();
        }
        long drawn=timing==null?0:android.os.SystemClock.elapsedRealtime();
        byte[] encoded;
        try { encoded=WidgetSheetPng.encode(sheet); }
        finally { sheet.recycle(); }
        if(timing!=null){long finished=android.os.SystemClock.elapsedRealtime();
            timing.viewMs=created-start;timing.drawMs=drawn-created;
            timing.encodeMs=finished-drawn;timing.totalMs=finished-start;}
        return encoded;
    }

    static byte[] renderPage(Context context, String[] mediaValues, String privilegeStatus,
            DeckState state, int page) {
        return compressAndRecycle(renderPageBitmap(
                context, mediaValues, privilegeStatus, state, page), 55_000);
    }

    static byte[] renderLgPicker(Context context,String[] values,String status,DeckState state,WebOsWidgetPicker.Frame frame){
        return compressAndRecycle(renderPageBitmap(context,values,status,state,1,frame),55_000);
    }
    static Bitmap renderPageBitmap(Context context, String[] mediaValues,
            String privilegeStatus, DeckState state, int page) {
        return renderPageBitmap(context,mediaValues,privilegeStatus,state,page,null);
    }
    private static Bitmap renderPageBitmap(Context context, String[] mediaValues,
            String privilegeStatus, DeckState state, int page,WebOsWidgetPicker.Frame frame) {
        PodDeckView view = createRenderView(context, mediaValues, privilegeStatus, state);
        view.lgFrame=frame;
        return renderPageBitmap(view, page);
    }

    // Only the settings preview owns this mutable target. Export and widget snapshots stay independent.
    static final class MediaPreviewRenderer implements PodDeckView.Host {
        private final PodDeckView view;
        private PodWifiStatus.Snapshot wifi;
        private int[] pages;

        MediaPreviewRenderer(Context context) {
            view = new PodDeckView(context, this, false);
            view.setPageInternal(AppPreferences.WidgetPage.MEDIA.id);
            int spec = View.MeasureSpec.makeMeasureSpec(416, View.MeasureSpec.EXACTLY);
            view.measure(spec, spec);
            view.layout(0, 0, 416, 416);
        }

        void draw(Canvas target, String[] values, Intent battery, PodWifiStatus.Snapshot wifi, int[] pages) {
            this.wifi = wifi;
            this.pages = pages;
            applyRenderBattery(view, battery);
            view.setMediaState(MediaState.parse(values));
            int save = target.save();
            try {
                target.drawColor(android.graphics.Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR);
                view.draw(target);
            } finally {
                target.restoreToCount(save);
            }
        }

        @Override public int[] navigationPages(Context context) { return pages; }
        @Override public PodWifiStatus.Snapshot wifiStatus() { return wifi; }
        @Override public void onExit() {}
        @Override public void onMediaAction(String token, int action) {}
        @Override public void onVolume(int direction) {}
        @Override public int volumePercent() { return 0; }
        @Override public String privilegeStatus() { return ""; }
        @Override public String controllerStatus() { return ""; }
    }

    static byte[] renderAndroidWidgetPage(Context context, String privilegeStatus, DeckState state,
            int[] shapeOut) {
        PodDeckView view = createRenderView(context, new String[0], privilegeStatus, state);
        view.widgetShapeOut = shapeOut;
        return compressAndRecycle(renderPageBitmap(view, AndroidWidgetStore.PAGE), 55_000);
    }

    private static Bitmap renderPageBitmap(PodDeckView view, int page) {
        view.setPageInternal(Math.max(0, Math.min(WidgetPages.COUNT - 1, page)));
        Bitmap bitmap = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(bitmap));
        return bitmap;
    }

    static Bitmap renderAndroidPreviewChrome(Context context) {
        PodDeckView view=createRenderView(context,null,"",DeckState.empty());
        view.previewChromeOnly=true; view.setPage(AndroidWidgetStore.PAGE);
        Bitmap frame=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(frame)); return frame;
    }
    private static PodDeckView createRenderView(Context context, String[] mediaValues,
            String privilegeStatus, DeckState state) {
        if(state==null)state=DeckState.empty();
        AudioManager audio = context.getSystemService(AudioManager.class);
        PodVolumeController.State volumeState=state.volume==null?PodVolumeController.read(context):state.volume;
        PodWifiStatus.Snapshot wifiStatus=state.wifiStatus==null?PodWifiStatus.read(context):state.wifiStatus;
        Intent batteryIntent = state.batteryStatus;
        if (batteryIntent == null) {
            try {
                batteryIntent = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            } catch (RuntimeException unavailable) {
                // Draw the existing unknown state when Android cannot supply a reading.
            }
        }
        PodDeckView view = new PodDeckView(context, new PodDeckView.Host() {
            // One bitmap or sheet per host. Every new render sees the latest page order.
            private int[] footerPages;
            @Override public int[] navigationPages(Context context) {
                if (footerPages == null) footerPages = AppPreferences.getEnabledWidgetPageIds(context);
                return footerPages;
            }
            @Override public void onExit() {}
            @Override public void onMediaAction(String token,int action) {}
            @Override public void onVolume(int direction) {}
            @Override public PodVolumeController.State volumeState(){return volumeState;}
            @Override public String privilegeStatus() { return privilegeStatus; }
            @Override public String controllerStatus() {
                return switch (AppPreferences.getControllerState(context)) {
                    case ACTIVE -> "Custom gestures";
                    case NATIVE -> "Native monitor";
                    case STARTING -> "Starting";
                    case STOPPED -> "Stopped";
                };
            }
            @Override public PodWifiStatus.Snapshot wifiStatus() {
                return wifiStatus;
            }
            @Override public int volumePercent() {
                if (audio == null) return 0;
                int max = Math.max(1, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
                return Math.round(audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100f / max);
            }
        }, false);
        applyRenderBattery(view, batteryIntent);
        view.setMediaState(MediaState.parse(mediaValues));
        view.setDeckState(state);
        int spec = View.MeasureSpec.makeMeasureSpec(416, View.MeasureSpec.EXACTLY);
        view.measure(spec, spec);
        view.layout(0, 0, 416, 416);
        return view;
    }

    private static void applyRenderBattery(PodDeckView view, Intent batteryIntent) {
        int battery = -1;
        boolean batteryPowered = false;
        boolean batteryCharging = false;
        boolean batteryUnhealthy = false;
        if (batteryIntent != null) {
            int level = batteryIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = Math.max(1, batteryIntent.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
            battery = level < 0 ? -1 : Math.round(level * 100f / scale);
            int status = batteryIntent.getIntExtra(BatteryManager.EXTRA_STATUS,
                    BatteryManager.BATTERY_STATUS_UNKNOWN);
            int health = batteryIntent.getIntExtra(BatteryManager.EXTRA_HEALTH,
                    BatteryManager.BATTERY_HEALTH_UNKNOWN);
            batteryPowered = batteryIntent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
            batteryCharging = status == BatteryManager.BATTERY_STATUS_CHARGING;
            batteryUnhealthy = health == BatteryManager.BATTERY_HEALTH_OVERHEAT
                    || health == BatteryManager.BATTERY_HEALTH_DEAD
                    || health == BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE
                    || health == BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE;
        }
        view.setBattery(battery, batteryPowered, batteryCharging, batteryUnhealthy);
    }

    private static byte[] compressAndRecycle(Bitmap bitmap, int initialCapacity) {
        ByteArrayOutputStream output = new ByteArrayOutputStream(initialCapacity);
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, output);
        bitmap.recycle();
        return output.toByteArray();
    }

    static final class DeckState {
        LgRemotePanel.Frame tvRemote=LgRemotePanel.empty();
        PodDebuggingWidget.State debugging=new PodDebuggingWidget.State();
        PodCameraWidget.State camera=new PodCameraWidget.State();
        BluetoothMouseUiState bluetooth=BluetoothMouseUiState.empty();
        PodSettingsState podSettings=PodSettingsState.initial();
        DeckState withPodSettings(PodSettingsState value){if(value!=null)podSettings=value;return this;}
        PodWifiBrowser.State wifi=new PodWifiBrowser.State();
        PodWifiStatus.Snapshot wifiStatus;
        Intent batteryStatus;
        PodVolumeController.State volume;
        DeckState withVolume(PodVolumeController.State value){volume=value;return this;}
        DeckState withWifiStatus(PodWifiStatus.Snapshot value){wifiStatus=value;return this;}
        DeckState withCamera(PodCameraWidget.State value){if(value!=null)camera=value;return this;}
        DeckState withBluetooth(BluetoothMouseUiState value){if(value!=null)bluetooth=value;return this;}
        CompassReadings.Reading compass = new CompassReadings.Reading(
                Float.NaN, "Waiting for sensor readings", -1);
        CompassCalibrationFeedback.Reading compassGuide = CompassCalibrationFeedback.Reading.empty();

        DeckState withCompassGuide(CompassCalibrationFeedback.Reading reading) {
            compassGuide = reading;
            return this;
        }

        DeckState withCompass(CompassReadings.Reading reading) {
            compass = reading;
            return this;
        }
        String levelStatus = "Waiting for level readings";
        String magneticStatus = "Waiting for magnetic readings";
        int soundStatus = SoundMeter.STATUS_IDLE;

        DeckState withUtilityStatus(String level, String magnetic) {
            levelStatus = level;
            magneticStatus = magnetic;
            return this;
        }

        DeckState withSoundStatus(int status) {
            soundStatus = status;
            return this;
        }
        int soundInput = SoundInputChoice.UNKNOWN;
        DeckState withSoundInput(int input) {
            soundInput = input;
            return this;
        }
        /** Sound Meter frequency weighting (SoundWeighting A / C / Z), shown on the Pod's button. */
        int soundWeighting = SoundWeighting.A;
        DeckState withSoundWeighting(int weighting) {
            soundWeighting = SoundWeighting.sanitize(weighting);
            return this;
        }
        /** Meter Settings page: Slow / Fast, the live input's offset (NaN until verified), 3 s average. */
        int soundResponse = SoundResponse.SLOW;
        float soundCalibration = Float.NaN;
        float soundAverageDb = Float.NaN;
        DeckState withSoundSettings(int response, float calibration, float averageDb) {
            soundResponse = SoundResponse.sanitize(response);
            soundCalibration = calibration;
            soundAverageDb = averageDb;
            return this;
        }
        /** A clipped buffer in the last second: the reading continues but may read low. */
        boolean soundOverRange;
        DeckState withSoundOverRange(boolean value) { soundOverRange = value; return this; }
        /** High-pitch correction: Auto (true, the default) or Off. */
        boolean soundHighPitch = true;
        DeckState withSoundHighPitch(boolean auto) { soundHighPitch = auto; return this; }
        /** Magnetometer settings: alert (µT, 0 = off), response, the alert's reference and whether it's a baseline. */
        int magnetAlert = MagnetLayout.ALERT_DEFAULT, magnetResponse = MagnetLayout.RESPONSE_DEFAULT;
        float magnetReference = Float.NaN;
        boolean magnetBaselineSet;
        DeckState withMagnetSettings(int alert, int response, float reference, boolean baselineSet) {
            magnetAlert = MagnetLayout.sanitizeAlert(alert);
            magnetResponse = SoundResponse.sanitize(response);
            magnetReference = reference;
            magnetBaselineSet = baselineSet;
            return this;
        }
        DeckState withWifiBrowser(PodWifiBrowser.State state) {
            wifi=state;
            return this;
        }
        final int timeMode;
        final long timeValueMs;
        final boolean timeRunning;
        final int timerSelectedField;
        long timerTotalMs;
        DeckState withTimerTotal(long total) {
            timerTotalMs = Math.max(0L,total);
            return this;
        }
        final int sensorMode;
        final float heading;
        final float pitch;
        final float roll;
        final int sensorAccuracy;
        final boolean levelRelative;
        final boolean levelCalibrating;
        final float levelStability;
        final boolean levelReadoutHorizontal;
        int levelGeometry;
        DeckState withLevelGeometry(int geometry){levelGeometry=geometry;return this;}
        int compassView=LevelReadoutOrientation.FACE_UP;
        DeckState withCompassView(int geometry){compassView=geometry;return this;}
        /** North reference (heading already includes the declination when true north has one). */
        boolean trueNorth;
        float declination=Float.NaN;
        boolean northMenuOpen;
        DeckState withCompassNorth(boolean trueNorthValue,float declinationValue,boolean menuOpen){
            trueNorth=trueNorthValue;declination=declinationValue;northMenuOpen=menuOpen;return this;
        }
        boolean levelPlacementReminder;
        DeckState withLevelPlacementReminder(boolean shown){levelPlacementReminder=shown;return this;}
        final float soundDb;
        final float soundMinimumDb;
        final float soundMaximumDb;
        final int soundUnavailableReason;
        final boolean microphonePermission;
        final boolean meterPaused;
        final float magneticStrength;
        final float magneticX;
        final float magneticY;
        final float magneticZ;
        final int magneticAccuracy;
        final float magneticBaseline;
        final float magneticMinimum;
        final float magneticMaximum;

        DeckState(int timeMode, long timeValueMs, boolean timeRunning,
                int timerSelectedField, int sensorMode,
                float heading, float pitch, float roll, int sensorAccuracy,
                boolean levelRelative, boolean levelCalibrating, float levelStability,
                boolean levelReadoutHorizontal,
                float soundDb, float soundMinimumDb,
                float soundMaximumDb, int soundUnavailableReason,
                boolean microphonePermission, boolean meterPaused,
                float magneticStrength, float magneticX, float magneticY,
                float magneticZ, int magneticAccuracy, float magneticBaseline,
                float magneticMinimum, float magneticMaximum) {
            this.timeMode = timeMode;
            this.timeValueMs = Math.max(0L, timeValueMs);
            this.timeRunning = timeRunning;
            this.timerSelectedField = Math.max(0, Math.min(2, timerSelectedField));
            this.sensorMode = sensorMode;
            this.heading = heading;
            this.pitch = pitch;
            this.roll = roll;
            this.sensorAccuracy = sensorAccuracy;
            this.levelRelative = levelRelative;
            this.levelCalibrating = levelCalibrating;
            this.levelStability = Math.max(0f, Math.min(100f, levelStability));
            this.levelReadoutHorizontal = levelReadoutHorizontal;
            this.levelGeometry=levelReadoutHorizontal?LevelReadoutOrientation.SIDE_NEGATIVE
                    :LevelReadoutOrientation.FACE_UP;
            this.soundDb = soundDb;
            this.soundMinimumDb = soundMinimumDb;
            this.soundMaximumDb = soundMaximumDb;
            this.soundUnavailableReason = soundUnavailableReason;
            this.microphonePermission = microphonePermission;
            this.meterPaused = meterPaused;
            this.magneticStrength = magneticStrength;
            this.magneticX = magneticX;
            this.magneticY = magneticY;
            this.magneticZ = magneticZ;
            this.magneticAccuracy = magneticAccuracy;
            this.magneticBaseline = magneticBaseline;
            this.magneticMinimum = Float.isNaN(magneticMinimum)
                    ? magneticStrength : magneticMinimum;
            this.magneticMaximum = Float.isNaN(magneticMaximum)
                    ? magneticStrength : magneticMaximum;
        }

        static DeckState empty() {
            return new DeckState(0, 0L, false, 1, 0,
                    Float.NaN, Float.NaN, Float.NaN, SensorManager.SENSOR_STATUS_UNRELIABLE,
                    false, false, 0f, false,
                    Float.NaN, Float.NaN, Float.NaN, 0, false, false,
                    Float.NaN, Float.NaN, Float.NaN, Float.NaN,
                    SensorManager.SENSOR_STATUS_UNRELIABLE,
                    Float.NaN, Float.NaN, Float.NaN);
        }
    }

    static final class MediaState {
        String[] timeline=new String[0];
        final boolean available;
        final String source;
        final String title;
        final String subtitle;
        final int state;
        final long actions;
        final long position;
        final long duration;

        private MediaState(boolean available, String source, String title, String subtitle,
                int state, long actions, long position, long duration) {
            this.available = available;
            this.source = source;
            this.title = title;
            this.subtitle = subtitle;
            this.state = state;
            this.actions = actions;
            this.position = position;
            this.duration = duration;
        }

        static MediaState empty() {
            return new MediaState(false, "", "No active media", "Play media on the Pod",
                    PlaybackState.STATE_NONE, 0L, 0L, 0L);
        }

        static MediaState parse(String[] values) {
            if (values == null || values.length < 7) return empty();
            if(values[0]==null||values[0].isBlank()){
                MediaState idle=empty();idle.timeline=values.clone();return idle;
            }
            try {
                String source = "com.android.bluetooth".equals(values[0])
                        ? "Bluetooth remote" : shortSource(values[0]);
                MediaState parsed=new MediaState(true, source, clean(values[1], "Media"),
                        clean(values[2], source), Integer.parseInt(values[3]),
                        MediaWidgetLayout.actions(values), Long.parseLong(values[5]),
                        Long.parseLong(values[6]));
                parsed.timeline=values.clone();return parsed;
            } catch (RuntimeException ignored) {
                return empty();
            }
        }

        boolean playing() {
            return state == PlaybackState.STATE_PLAYING
                    || state == PlaybackState.STATE_BUFFERING
                    || state == PlaybackState.STATE_CONNECTING;
        }

        boolean supports(long action) {
            return available && (actions & action) != 0L;
        }

        private static String shortSource(String packageName) {
            if("cast:ADB remote".equals(packageName))return "ADB";
            if("cast:TV remote".equals(packageName))return "TV remote";
            if (packageName == null || packageName.isBlank()) return "Pod media";
            if (packageName.startsWith("cast:")) return "Google Cast";
            int dot = packageName.lastIndexOf('.');
            String value = dot >= 0 ? packageName.substring(dot + 1) : packageName;
            return clean(value, "Pod media");
        }

        private static String clean(String value, String fallback) {
            return value == null || value.isBlank() ? fallback : value.trim();
        }
    }

    static final class PodDeckView extends View {
        private boolean previewChromeOnly;
        private final MediaSeek.Drag mediaSeek=new MediaSeek.Drag();
        interface Host {
            default void onTvRemote(int token){}
            default void onMediaSetup(ManualMediaAddress.Kind kind){}
            default void onMediaRemote(){}
            default int[] navigationPages(Context context){return AppPreferences.getEnabledWidgetPageIds(context);}
            default boolean clockShortcutsEnabled(){return true;}
            void onExit();
            default void onClockShortcut(int action) {}
            default void onDebuggingAction(int action) {}
            default void onUtilitiesKeepAwake() {}
            default void onRemoteControlsKeepAwake() {}
            default void onPodSettingsAction(int action, int value) {}
            default void onTimeAction(int action) {}
            default void onTimeAdjust(int action,int mode,int selectedField) {}
            default void onAccessControls(int target) {}
            void onMediaAction(String token,int action);
            default void onMediaSeek(String token,String identity,int fraction) {}
            void onVolume(int direction);
            default void onVolumePercent(int percent){}
            default void onVolumeMute(){onVolume(0);}
            default void onVolumeStep(int direction){onVolume(direction);}
            default void onPageChanged(int page){}
            default boolean onBluetoothTouch(MotionEvent event,float offsetX,float offsetY,float scale){return false;}
            default PodVolumeController.State volumeState(){
                return new PodVolumeController.State(volumePercent(),100,volumePercent()==0);
            }
            String privilegeStatus();
            String controllerStatus();
            PodWifiStatus.Snapshot wifiStatus();
            int volumePercent();
        }

        private static final int PAGE_HOME = 0;
        private static final int PAGE_MEDIA = 1;
        private static final int PAGE_QUICK = 2;
        private static final int PAGE_SENSOR = 3;
        private static final int PAGE_QR = 4;
        private static final int PAGE_SKETCHPAD = 5;
        private static final int PAGE_COUNT = WidgetPages.COUNT;
        private static final float SWIPE_THRESHOLD = 52f;
        private static final long MEDIA_HOLD_MS = 600L;
        private static final long MEDIA_SEEK_REPEAT_MS = 280L;
        private static final long MEDIA_TRACK_REPEAT_MS = 780L;
        private static String cachedQrPayload;
        private static Bitmap cachedQrBitmap;

        private final Host host;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TimeToolPress timeToolPress = new TimeToolPress();
        private final TimeToolRepeat timeToolRepeat=new TimeToolRepeat(this::stepTimeTool);
        private final Runnable repeatTimeToolAction=this::repeatTimeTool;
        private final ClockShortcutPress clockShortcutPress = new ClockShortcutPress();
        private final MediaControlPress mediaControlPress = new MediaControlPress();
        private final Runnable clearMediaControlPress = () -> {
            mediaControlPress.cancel();invalidate();
        };
        private final Runnable clearClockShortcutPress = () -> {
            clockShortcutPress.cancel();invalidate();
        };
        // Even explicit font files abort in isolated app_process on INAIR firmware.
        // Only the ordinary app UID may initialize or measure native fonts.
        private final SafeBitmapText bitmapText;
        private final PodStatusArtwork statusArtwork;
        private final android.graphics.Typeface regularTypeface;
        private final android.graphics.Typeface boldTypeface;
        // Snapshot renderers often never show the clock. Only a clock or wallpaper needs these.
        private ClockFormats clockFormats;
        private static final class ClockFormats {
            final SimpleDateFormat time = new SimpleDateFormat("h:mm", Locale.getDefault());
            final SimpleDateFormat amPm = new SimpleDateFormat("a", Locale.getDefault());
            final SimpleDateFormat weekday = new SimpleDateFormat("EEEE", Locale.getDefault());
            final SimpleDateFormat date = new SimpleDateFormat(
                    android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "yMMMd"),
                    Locale.getDefault());
            final SimpleDateFormat[] all = {time, amPm, weekday, date};
        }

        private MediaState media = MediaState.empty();
        // The 416 px layout and typefaces are fixed for this view. Cache only the current
        // title layout, never a command token, playback state or position.
        private String measuredTitle;
        private String[] measuredLines;
        private final Paint.FontMetrics textMetrics = new Paint.FontMetrics();
        private DeckState deckState = DeckState.empty();
        // An owned real touch remains consumed through all-up even when a page/lifecycle exit cancels its controller.
        private boolean bluetoothTouchOwned;
        private int page;
        private int battery = -1;
        private boolean batteryPowered;
        private boolean batteryCharging;
        private boolean batteryUnhealthy;
        private float downX;
        private float downY;
        private int[] wifiDownShape;
        private final SketchNavigation.Contact navigationContact=new SketchNavigation.Contact();
        private final WidgetShortcutUi shortcutUi;
        private final WidgetShortcutList shortcuts;
        private final PodDebuggingWidget.Press debuggingPress=new PodDebuggingWidget.Press();
        private final PodSettingsPress podSettingsPress=new PodSettingsPress();
        private int[] navigationDownPages;
        private final PodVolumeArc.Drag volumeDrag=new PodVolumeArc.Drag();
        private final PodVolumeRepeat volumeRepeat;
        private final UtilityAccuracy accuracy = new UtilityAccuracy();
        private final UtilityToolArc.Tap utilityPress=new UtilityToolArc.Tap();
        private final UtilitiesAwakeControl.Press utilitiesAwakePress=new UtilitiesAwakeControl.Press();
        private boolean utilitiesKeepAwake;
        private boolean remoteControlsKeepAwake;
        private final WidgetCloseButton closeButton=new WidgetCloseButton(this::invalidate);
        private final LgRemotePanel.Press tvPress=new LgRemotePanel.Press();
        private final RemoteControlsControl.Press remotePress=new RemoteControlsControl.Press();
        private int utilityHoverTool;
        private int pressedMediaAction = -1;
        private String pressedMediaToken="",pressedMediaSource="";
        private boolean mediaLongPressTriggered;

        private final Runnable mediaHoldAction = new Runnable() {
            @Override public void run() {
                int action = pressedMediaAction;
                if (action < 0 || page!=PAGE_MEDIA || RemoteCastNotificationService.pickerOpen
                        || !mediaCommandCurrent(pressedMediaToken,pressedMediaSource))return;
                mediaLongPressTriggered = true;
                host.onMediaAction(pressedMediaToken,MediaWidgetLayout.held(action,media.actions));
                if (MediaWidgetLayout.repeats(action, media.actions)) {
                    postDelayed(this, action == 2 || action == 3
                            ? MEDIA_TRACK_REPEAT_MS : MEDIA_SEEK_REPEAT_MS);
                }
            }
        };

        PodDeckView(Context context, Host host) {
            this(context, host, true);
        }

        private PodDeckView(Context context, Host host, boolean interactive) {
            super(context);
            this.host = host;
            utilitiesKeepAwake=WidgetScreenAwakeSettings.utilitiesEnabled(context);
            remoteControlsKeepAwake=WidgetScreenAwakeSettings.remoteControlsEnabled(context);
            volumeRepeat=new PodVolumeRepeat(volumeDrag,host::volumeState,new PodVolumeArc.Commit(){
                public void setPercent(int percent){host.onVolumePercent(percent);}
                public void toggleMute(){host.onVolumeMute();}
                public void step(int direction){host.onVolumeStep(direction);}
            },this::invalidate);
            shortcutUi = new WidgetShortcutUi(context, new WidgetShortcutUi.Host() {
                public void open(int id) { setPage(id); haptic(); }
                public void navigate(int direction) { cyclePage(direction); }
                public void reorder(int[] expected, int[] desired) {
                    AppPreferences.applyWidgetShortcutOrder(getContext(), expected, desired);
                    shortcutUi.acknowledge(AppPreferences.getEnabledWidgetPageIds(getContext()));
                    ControlOverlayService.refreshWidgetDeckPolicy(getContext());
                }
                public void reset(int[] expected){
                    AppPreferences.resetWidgetPageOrder(getContext(),expected);
                    shortcutUi.acknowledge(AppPreferences.getEnabledWidgetPageIds(getContext()));
                    ControlOverlayService.refreshWidgetDeckPolicy(getContext());
                }
                public void request(String expected,int action,int page,int[] ordered){
                    if(!previewChromeOnly){
                        WidgetNavigationSettings.apply(getContext(),expected,action,page,ordered);
                        ControlOverlayService.refreshWidgetDeckPolicy(getContext());
                    }
                    WidgetNavigationState next=WidgetNavigationSettings.snapshot(getContext());
                    shortcutUi.navigationSnapshot(next);
                    if(!previewChromeOnly&&!WidgetNavigationState.contains(next.enabled,WidgetPages.deckPage(PodDeckView.this.page)))setPage(next.enabled[0]);
                    invalidate();
                }
                public void visual(boolean immediate) { invalidate(); }
                public void haptic() { HapticEngine.perform(getContext(), HapticEngine.TICK); }
            });
            shortcuts = shortcutUi.list;
            // Bitmap renders load the current shortcut order in the Shortcuts draw branch.
            // Interactive views also need it before the first input event.
            if (interactive) {
                clockFormats = new ClockFormats();
                shortcutUi.navigationSnapshot(WidgetNavigationSettings.snapshot(context));
            }
            bitmapText = SafeBitmapText.required(context) ? SafeBitmapText.get(context) : null;
            statusArtwork = new PodStatusArtwork(context);
            regularTypeface = bitmapText == null ? PodFonts.regular() : null;
            boldTypeface = bitmapText == null ? PodFonts.bold() : null;
            setBackgroundColor(Color.BLACK);
            setFocusable(true);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
        }

        void setMediaState(MediaState value) {
            MediaState next=value == null ? MediaState.empty() : value;
            if (mediaSeek.active && !mediaSeek.matches(next.timeline)) mediaSeek.invalidate();
            if (!MediaWidgetLayout.sameSource(media.timeline, next.timeline)) {
                cancelMediaControlPress();removeCallbacks(mediaHoldAction);pressedMediaAction=-1;
            }
            media = next;
            invalidate();
        }

        void setBattery(int value) {
            setBattery(value, false, false, false);
        }

        void setBattery(int value, boolean powered, boolean charging, boolean unhealthy) {
            battery = value;
            batteryPowered = powered;
            batteryCharging = charging;
            batteryUnhealthy = unhealthy;
            invalidate();
        }

        void setDeckState(DeckState value) {
            if(isAttachedToWindow())closeButton.mode(WidgetCloseButton.get(getContext()));
            deckState = value == null ? DeckState.empty() : value;
            if (!UtilityToolArc.launcher(deckState.sensorMode)) accuracy.leave();
            tvPress.frame(deckState.tvRemote.keys());
            podSettingsPress.updateAvailability(deckState.podSettings.brightnessAvailable(),
                    deckState.podSettings.brightnessResetAvailable());
            timeToolRepeat.sync(page,deckState.timeMode,deckState.timerSelectedField,
                    deckState.timeValueMs,deckState.timeRunning,SystemClock.uptimeMillis());
            scheduleTimeToolRepeat();
            if(deckState.wifi.open) cancelClockShortcutPress();
            invalidate();
        }

        void refreshStatus() {
            utilitiesKeepAwake=WidgetScreenAwakeSettings.utilitiesEnabled(getContext());
            remoteControlsKeepAwake=WidgetScreenAwakeSettings.remoteControlsEnabled(getContext());
            volumeRepeat.sync();
            invalidate();
        }
        void cancelVolumeInput(){volumeRepeat.cancel();}

        void setPage(int value) {
            setPageInternal(WidgetPages.deckPage(value));
        }
        private boolean hasCornerClose(){
            return !connectedBluetoothPad() && page!=PAGE_SKETCHPAD && !(page==WidgetPages.CAMERA && PodCameraWidget.chromeHidden(deckState.camera.shape()))
                    && !(page==WidgetPages.DEBUGGING && PodDebuggingWidget.modal(deckState.debugging.shape()));
        }
        private void setPageInternal(int value) {
            tvPress.cancel();
            if(isAttachedToWindow() && value!=page)closeButton.open();
            if (value != page) {
                accuracy.leave();
                podSettingsPress.leaveSetup();
            }
            // Do not keep an old source actionable across a page change. A TV can supply a fresh
            // selection just before entering Media, so clear only when leaving Media.
            if (page == PAGE_MEDIA && value != page) {
                media = MediaState.empty();
                measuredTitle = null;
                measuredLines = null;
            }
            cancelTimeToolInput();
            remotePress.cancel();
            podSettingsPress.cancel();
            utilitiesAwakePress.cancel();
            utilityPress.cancel();utilityHoverTool=0;
            debuggingPress.cancel();
            cancelClockShortcutPress();
            cancelMediaControlPress();removeCallbacks(mediaHoldAction);pressedMediaAction=-1;
            if (deckState.wifi.open) host.onClockShortcut(ClockShortcuts.WIFI_CLOSE);
            mediaSeek.cancel();
            volumeRepeat.cancel();
            navigationContact.cancel();
            shortcutUi.visible(false);
            page = Math.max(0, Math.min(PAGE_COUNT - 1, value));
            shortcutUi.visible(page == WidgetPages.SHORTCUTS);
            host.onPageChanged(page);
            if(page==7&&deckState.timeMode==0)host.onTimeAction(1);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            long frameTime = android.os.SystemClock.elapsedRealtime();
            float size = Math.min(getWidth(), getHeight());
            float s = size / 416f;
            canvas.save();
            canvas.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
            canvas.scale(s, s);
            // A live camera page leaves the circle clear: the helper's video layer sits underneath.
            boolean cameraLive = page == WidgetPages.CAMERA && (deckState.camera.live()
                    || deckState.camera.mode == PodCameraWidget.TEST_VIDEO);
            boolean chrome = (!cameraLive || deckState.camera.controls) && !connectedBluetoothPad();
            // With a photo, the Wallpaper page is a transparent overlay; the helper draws the photo underneath.
            // Not while a new photo is being chosen (Change photo shows the choose-photo page).
            boolean wallpaperPhoto = page == WidgetPages.WALLPAPER && !previewChromeOnly
                    && WallpaperStore.get(getContext()).showsPhoto();
            if (cameraLive || wallpaperPhoto) {
                // Also clears the view's black background, painted before onDraw.
                canvas.drawColor(Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR);
            }
            if (!cameraLive && !wallpaperPhoto) {
                paint.setShader(PodWidgetBackground.shader());
                canvas.drawCircle(208f, 208f, 208f, paint);
                paint.setShader(null);
            } else if (chrome && cameraLive) {
                // The camera's dark top and bottom bands only. The helper draws the wallpaper's own soft scrims
                // while its status row shows; this overlay is shown clipped to the middle band otherwise, so these
                // bands showed as grey edges across a light photo.
                PodCameraWidget.drawScrim(canvas, deckState.camera);
            }

            if (chrome) drawTopStatus(canvas);
            if (page == PAGE_HOME) drawHome(canvas);
            else if (page == PAGE_MEDIA) drawMedia(canvas);
            else if (page == PAGE_QUICK) drawQuick(canvas);
            else if (page == PAGE_SENSOR && accuracy.open())
                UtilityAccuracyArtwork.page(canvas, paint, SafeBitmapText.get(getContext()));
            else if (page == PAGE_SENSOR) drawSensorTools(canvas);
            else if (page == PAGE_QR) drawQrCard(canvas);
            else if (page == AndroidWidgetStore.PAGE) drawAndroidWidget(canvas);
            else if (page == 7) drawTimeTools(canvas);
            else if (page == WidgetPages.SHORTCUTS) {
                shortcutUi.refreshLocal(getContext());
                WidgetShortcutArtwork.draw(getContext(), canvas, shortcutUi,AppPreferences.getPreferredHomeWidget(getContext()).id);
            }
            else if(page==WidgetPages.DEBUGGING)PodDebuggingWidget.draw(getContext(),canvas,deckState.debugging);
            else if(page==WidgetPages.CONTROLS)PodAccessEntry.draw(getContext(),canvas);
            else if(page==WidgetPages.CAMERA)PodCameraWidget.draw(getContext(),canvas,deckState.camera);
            else if(page==WidgetPages.BLUETOOTH_MOUSE)drawBluetoothMouseArtwork(canvas);
            else if(page==WidgetPages.POD_SETTINGS){
                text(canvas,WidgetPages.POD_SETTINGS_TITLE,208f,WidgetPages.TITLE_BASELINE,WidgetPages.TITLE_SIZE,PodUi.TEXT,Paint.Align.CENTER,true);
                PodSettingsState state=deckState.podSettings;
                int preview=podSettingsPress.displayPercent(state.brightnessPercent);
                if(preview>=0)state=state.withBrightness(state.brightnessStatus,preview,state.busy);
                PodSettingsArtwork.draw(canvas,paint,SafeBitmapText.get(getContext()),state,podSettingsPress.highlighted());
            }
            else if(page==WidgetPages.WIDGET_SETUP){
                boolean capture=podSettingsPress.captureOpen();
                text(canvas,capture?PodWidgetSetupLayout.CAPTURE_TITLE:WidgetPages.WIDGET_SETUP_TITLE,208f,WidgetPages.TITLE_BASELINE,
                        capture?PodWidgetSetupArtwork.captureTitleSize(SafeBitmapText.get(getContext())):WidgetPages.TITLE_SIZE,
                        PodUi.TEXT,Paint.Align.CENTER,true);
                if(podSettingsPress.captureOpen()) PodWidgetSetupArtwork.drawCapture(canvas,paint,SafeBitmapText.get(getContext()),deckState.podSettings,podSettingsPress.highlighted());
                else PodWidgetSetupArtwork.draw(canvas,paint,SafeBitmapText.get(getContext()),deckState.podSettings,podSettingsPress.highlighted());
            }
            else if(page==WidgetPages.WALLPAPER)drawWallpaper(canvas,wallpaperPhoto);
            else if(page==WidgetPages.TV_REMOTE){
                LgRemotePanel.draw(getContext(),canvas,paint,SafeBitmapText.get(getContext()),deckState.tvRemote);
                RemoteFace.drawHeldArrow(canvas,tvPress.heldArrow());
            }
            else if(page==WidgetPages.REMOTE_CONTROLS){
                text(canvas,"Remote Controls",208f,WidgetPages.TITLE_BASELINE,WidgetPages.TITLE_SIZE,PodUi.TEXT,Paint.Align.CENTER,true);
                RemoteControlsArtwork.draw(canvas,paint,SafeBitmapText.get(getContext()),remoteControlsKeepAwake,remotePress.highlighted());
            }
            else drawSketchpadPlaceholder(canvas);
            if(page==WidgetPages.TV_REMOTE||page==PAGE_MEDIA||page==WidgetPages.BLUETOOTH_MOUSE||page==WidgetPages.CONTROLS||page==WidgetPages.WIDGET_SETUP
                    ||page==WidgetPages.DEBUGGING&&deckState.debugging.mode==0)
                drawUtilityBack(canvas);
            if(chrome&&navigationVisible())drawPageNavigation(canvas);
            if(chrome && hasCornerClose() && (closeButton.shown() || !isAttachedToWindow()))drawExit(canvas);
            canvas.restore();
            long countdown = countdownTick(getContext(), page);
            postInvalidateDelayed(page == WidgetPages.BLUETOOTH_MOUSE
                    && deckState.bluetooth.refreshAnimating(frameTime)
                    ? 80L : countdown > 0 ? countdown : page == PAGE_HOME ? 1000L : 5000L);
        }
        /** Milliseconds until the countdown on one of these pages changes, or 0 without one. */
        static long countdownTick(Context context, int page) {
            if (page == PAGE_MEDIA) return RemoteCastNotificationService.lgTick();
            String target = page == AndroidWidgetStore.PAGE ? WidgetSetupHandoff.TARGET_WIDGET
                    : page == WidgetPages.WALLPAPER ? WidgetSetupHandoff.TARGET_WALLPAPER : null;
            return target == null ? 0 : Countdown.next(WidgetSetupHandoff.waitingUntil(context, target), android.os.SystemClock.elapsedRealtime());
        }

        /** Wallpaper page. No photo: the same empty page as Android Widget. With a photo: time & date and the menu. */
        private void drawWallpaper(Canvas canvas, boolean photo) {
            WallpaperStore store = WallpaperStore.get(getContext());
            if (!photo) {
                text(canvas, WidgetPages.WALLPAPER_TITLE, 208f, WidgetPages.TITLE_BASELINE, WidgetPages.TITLE_SIZE, PodUi.TEXT, Paint.Align.CENTER, true);
                SafeBitmapText font = SafeBitmapText.get(getContext());
                boolean changing = store.changing();
                if (changing) {
                    // Change photo: the hint stays until the photo is chosen, and the current photo can come back.
                    PodEmptyFace.icon(canvas, paint, PodEmptyFace.PHOTO, 172f);
                    PodEmptyFace.link(canvas, paint, font, PodEmptyFace.NEW_PHOTO_LINK, 208f, 240f, 16f, 260f);
                    PodEmptyFace.waiting(canvas, paint, font, 
                            WidgetSetupHandoff.waiting(getContext(), WidgetSetupHandoff.TARGET_WALLPAPER), PodWallpaperLayout.WAITING,
                            PodWallpaperLayout.CHANGE_HINT_BASELINE);
                    RectF keep = new RectF(PodWallpaperLayout.KEEP_LEFT, PodWallpaperLayout.KEEP_TOP,
                            PodWallpaperLayout.KEEP_RIGHT, PodWallpaperLayout.KEEP_BOTTOM);
                    float radius = keep.height() / 2f;
                    paint.setShader(null);paint.setStyle(Paint.Style.FILL);paint.setColor(PodUi.SURFACE_RAISED);
                    canvas.drawRoundRect(keep, radius, radius, paint);
                    stroke.setStyle(Paint.Style.STROKE);stroke.setStrokeWidth(1.5f);stroke.setColor(PodUi.BORDER);
                    canvas.drawRoundRect(keep, radius, radius, stroke);
                    text(canvas, PodWallpaperLayout.KEEP_LABEL, 208f, keep.centerY() + 4.5f,
                            PodWallpaperLayout.KEEP_TEXT_SIZE, PodUi.CYAN, Paint.Align.CENTER, false);
                    return;
                }
                PodEmptyFace.page(canvas, paint, font, PodEmptyFace.PHOTO,
                        WidgetSetupHandoff.waiting(getContext(), WidgetSetupHandoff.TARGET_WALLPAPER), PodWallpaperLayout.WAITING);
                return;
            }
            if (store.menuOpen) { drawWallpaperMenu(canvas, store); return; }
            if (store.timeDate()) {
                Date now = new Date();
                String clock = android.text.format.DateFormat.getTimeFormat(getContext()).format(now);
                String day = new SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(
                        java.util.Locale.getDefault(), "EEEMMMd"), java.util.Locale.getDefault()).format(now);
                // A dark copy under the white text keeps it readable on any photo.
                text(canvas, clock, 209.5f, 205.5f, 46f, 0xB0000000, Paint.Align.CENTER, true);
                text(canvas, clock, 208f, 204f, 46f, PodUi.TEXT, Paint.Align.CENTER, true);
                text(canvas, day, 209f, 237f, 16f, 0xB0000000, Paint.Align.CENTER, false);
                text(canvas, day, 208f, 236f, 16f, PodUi.TEXT, Paint.Align.CENTER, false);
            }
        }

        /** The Wallpaper page's long-press menu (cells from {@link PodWallpaperLayout}). */
        private void drawWallpaperMenu(Canvas canvas, WallpaperStore store) {
            paint.setShader(null);paint.setStyle(Paint.Style.FILL);paint.setColor(0xC8000000);
            canvas.drawCircle(208f, 208f, 208f, paint);
            text(canvas, WidgetPages.WALLPAPER_TITLE, 208f, PodWallpaperLayout.MENU_TITLE_BASELINE, WidgetPages.TITLE_SIZE, PodUi.TEXT, Paint.Align.CENTER, true);
            int fit = store.fit(), surround = store.surround();
            boolean preferred = AppPreferences.getPreferredHomeWidget(getContext()) == AppPreferences.WidgetPage.WALLPAPER;
            int level = store.dim();
            for (int action : PodWallpaperLayout.cells()) {
                float[] b = PodWallpaperLayout.cell(action);
                RectF r = new RectF(b[0], b[1], b[2], b[3]);
                boolean enabled = PodWallpaperLayout.cellEnabled(action, fit, preferred);
                boolean selected = action == PodWallpaperLayout.ACTION_FILL && fit == PodWallpaperLayout.FIT_FILL
                        || action == PodWallpaperLayout.ACTION_WHOLE && fit == PodWallpaperLayout.FIT_WHOLE
                        || enabled && action == PodWallpaperLayout.ACTION_BLACK && surround == PodWallpaperLayout.SURROUND_BLACK
                        || enabled && action == PodWallpaperLayout.ACTION_BLUR && surround == PodWallpaperLayout.SURROUND_BLUR;
                boolean danger = action == PodWallpaperLayout.ACTION_REMOVE;
                boolean armed = danger && store.removeArmed;
                int fill = armed ? 0x66D9534F : selected ? PodWidgetControlPalette.SELECTED_FILL
                        : enabled ? PodWidgetControlPalette.FILL : PodWidgetControlPalette.DISABLED_FILL;
                int edge = armed || danger ? PodUi.ERROR : selected ? PodUi.ACTIVE
                        : enabled ? PodWidgetControlPalette.BORDER : PodWidgetControlPalette.DISABLED_BORDER;
                PodSettingsArtwork.fillAndEdge(canvas, paint, r, PodWallpaperLayout.CELL_RADIUS, fill, edge, 1.5f);
                String label = switch (action) {
                    case PodWallpaperLayout.ACTION_FILL -> "Fill circle";
                    case PodWallpaperLayout.ACTION_WHOLE -> "Whole photo";
                    case PodWallpaperLayout.ACTION_BLACK -> "Black";
                    case PodWallpaperLayout.ACTION_BLUR -> "Blurred";
                    case PodWallpaperLayout.ACTION_DIM -> "Dim: " + (level == 0 ? "Off" : level + "%");
                    case PodWallpaperLayout.ACTION_RESET -> "Reset zoom";
                    case PodWallpaperLayout.ACTION_PREFERRED -> preferred ? "Preferred widget" : "Make preferred widget";
                    case PodWallpaperLayout.ACTION_CHANGE -> "Change photo";
                    case PodWallpaperLayout.ACTION_REMOVE -> armed ? "Tap again" : "Remove photo";
                    default -> "";
                };
                boolean choice = action == PodWallpaperLayout.ACTION_FILL || action == PodWallpaperLayout.ACTION_WHOLE
                        || action == PodWallpaperLayout.ACTION_BLACK || action == PodWallpaperLayout.ACTION_BLUR;
                int ink = armed || danger ? PodUi.ERROR : selected ? PodUi.TEXT : !enabled ? PodUi.DISABLED_TEXT
                        : choice ? PodUi.SECONDARY : PodUi.CYAN;
                float size = PodWallpaperLayout.CELL_TEXT_SIZE;
                SafeBitmapText font = SafeBitmapText.get(getContext());
                float baseline = r.centerY() - font.bounds(label, size, selected).centerY();
                if (action == PodWallpaperLayout.ACTION_PREFERRED && preferred) {
                    float width = font.width(label, size, false), left = r.centerX() - (width + 18f) / 2f;
                    stroke.setStyle(Paint.Style.STROKE);stroke.setStrokeWidth(2f);stroke.setStrokeCap(Paint.Cap.ROUND);stroke.setColor(PodUi.ACTIVE);
                    android.graphics.Path check = new android.graphics.Path();
                    check.moveTo(left + 1f, r.centerY());check.lineTo(left + 5f, r.centerY() + 4f);check.lineTo(left + 12f, r.centerY() - 4f);
                    canvas.drawPath(check, stroke);
                    text(canvas, label, left + 18f, baseline, size, PodUi.DISABLED_TEXT, Paint.Align.LEFT, false);
                } else text(canvas, label, r.centerX(), baseline, size, ink, Paint.Align.CENTER, selected || armed);
            }
            text(canvas, "Tap outside to close", 208f, 336f, 11f, PodUi.SECONDARY, Paint.Align.CENTER, false);
        }

        private void drawBluetoothMouseArtwork(Canvas canvas){
            BluetoothMouseArtwork.draw(getContext(),canvas,deckState.bluetooth);
        }

        // Only set on the one-shot helper render view. Never retain provider data between draws.
        private int[] widgetShapeOut;

        private void drawAndroidWidget(Canvas canvas) {
            AndroidWidgetStore widgets = AndroidWidgetStore.get(getContext());
            int mode = widgets.editMode;
            if (mode != AndroidWidgetControls.MODE_WIDGET) drawUtilityBack(canvas);
            else if (widgets.id() >= 0)
                WidgetNavigationGlyphs.drawMenuLabel(canvas,paint,SafeBitmapText.get(getContext()),PodUi.CYAN);
            text(canvas, "Android Widget", 208f, WidgetPages.TITLE_BASELINE, WidgetPages.TITLE_SIZE, PodUi.TEXT, Paint.Align.CENTER, true);
            if (previewChromeOnly) {
                if (widgets.id() >= 0) text(canvas,AndroidWidgetStatus.footer(true,true),208f,340f,11f,PodUi.SECONDARY,Paint.Align.CENTER,false);
                return;
            }
            int[] shape = widgetShapeOut;
            widgetShapeOut = null;
            AppWidgetProviderInfo provider = null;
            if (shape != null || mode == AndroidWidgetControls.MODE_MENU || mode == AndroidWidgetControls.MODE_VALUE) {
                provider = widgets.info();
                shape = widgets.podShape(provider, shape);
            }
            if (mode == AndroidWidgetControls.MODE_REMOVE) {
                text(canvas, "Remove this widget?", 208f, 169f, 18f, PodUi.TEXT, Paint.Align.CENTER, true);
                text(canvas, "The app stays installed", 208f, 201f, 13f, PodUi.SECONDARY, Paint.Align.CENTER, false);
                roundButton(canvas, new RectF(78, 239, 198, 293), "Cancel", true);
                roundButton(canvas, new RectF(218, 239, 338, 293), "Remove", true);
                return;
            }
            if (mode == AndroidWidgetControls.MODE_MENU) {
                drawAndroidWidgetMenu(canvas, widgets.label(provider), shape);
                return;
            }
            if (mode == AndroidWidgetControls.MODE_VALUE) {
                int width = shape[AndroidWidgetResize.WIDTH], height = shape[AndroidWidgetResize.HEIGHT];
                float l = AndroidWidgetControls.VALUE_LEFT, r = AndroidWidgetControls.VALUE_RIGHT;
                float w = AndroidWidgetControls.WIDTH_TOP, h = AndroidWidgetControls.HEIGHT_TOP, tall = AndroidWidgetControls.VALUE_HEIGHT;
                text(canvas, "Width · " + width, 208, w - 9, 14, PodUi.TEXT, Paint.Align.CENTER, false);
                roundButton(canvas, new RectF(l, w, 198, w + tall), "−", width > shape[AndroidWidgetResize.MIN_WIDTH]);
                roundButton(canvas, new RectF(218, w, r, w + tall), "+", width < shape[AndroidWidgetResize.MAX_WIDTH]);
                text(canvas, "Height · " + height, 208, h - 9, 14, PodUi.TEXT, Paint.Align.CENTER, false);
                roundButton(canvas, new RectF(l, h, 198, h + tall), "−", height > shape[AndroidWidgetResize.MIN_HEIGHT]);
                roundButton(canvas, new RectF(218, h, r, h + tall), "+", height < shape[AndroidWidgetResize.MAX_HEIGHT]);
                text(canvas, "Size saves automatically · Back to menu", 208, 305, 11, PodUi.SECONDARY, Paint.Align.CENTER, false);
                return;
            }
            String waiting = WidgetSetupHandoff.waiting(getContext(), WidgetSetupHandoff.TARGET_WIDGET);
            if (widgets.id() < 0 && mode == AndroidWidgetControls.MODE_WIDGET) {
                PodEmptyFace.page(canvas, paint, SafeBitmapText.get(getContext()), PodEmptyFace.WIDGET, waiting, WidgetSetupPolicy.HINT_BOTTOM);
                return;
            }
            if (shape == null)
                provider = widgets.renderProvider(mode == AndroidWidgetControls.MODE_WIDGET && waiting.isEmpty());
            Bitmap widget = widgets.render(provider);
            if (widget != null) {
                canvas.drawBitmap(widget, (416f - widget.getWidth()) / 2f,
                        208f - widget.getHeight() / 2f, paint);
                widget.recycle();
            } else {
                text(canvas, "—", 208f, 213f, 44f,
                        PodUi.SECONDARY, Paint.Align.CENTER, false);
                text(canvas, "Preview unavailable",
                        208f, 244f, 13f, PodUi.TEXT, Paint.Align.CENTER, false);
            }
            if (mode == AndroidWidgetControls.MODE_HANDLES) {
                text(canvas, "Drag a handle to resize", 208f, 346f, 11f,
                        PodUi.SECONDARY, Paint.Align.CENTER, false);
                return;
            }
            if(!waiting.isEmpty())PodEmptyFace.waiting(canvas,paint,SafeBitmapText.get(getContext()),waiting,WidgetSetupPolicy.HINT_BOTTOM,332f);
            else {
                // Creating the host view can deliver the first content during render().
                boolean received = widgets.hasContent();
                String app = widgets.loadingStuck(provider) ? widgets.providerAppLabel(provider) : null;
                text(canvas, AndroidWidgetStatus.footer(widgets.id() >= 0, received, app),
                        208f, 340f, 11f, received ? PodUi.SECONDARY : PodUi.WARNING, Paint.Align.CENTER, false);
            }
        }

        /** The Menu: Resize by value, Resize with handles, Remove widget; a choice that can't apply is greyed. */
        private void drawAndroidWidgetMenu(Canvas canvas, String label, int[] shape) {
            text(canvas, fitQrText(label, 240f, 13f, false), 208f, 113f, 13f,
                    PodUi.SECONDARY, Paint.Align.CENTER, false);
            String[] labels = {"Resize by value", "Resize with handles", "Remove widget"};
            boolean[] enabled = {AndroidWidgetResize.canResize(shape), AndroidWidgetResize.handlesAllowed(shape),
                    AndroidWidgetResize.canRemove(shape)};
            for (int i = 0; i < labels.length; i++) {
                float top = AndroidWidgetControls.MENU_TOPS[i];
                roundButton(canvas, new RectF(AndroidWidgetControls.MENU_LEFT, top, AndroidWidgetControls.MENU_RIGHT,
                        top + AndroidWidgetControls.MENU_HEIGHT), labels[i], enabled[i]);
            }
            String hint = shape[AndroidWidgetResize.HAS_WIDGET] == 0 ? "Add a widget through Widget Deck setup"
                    : shape[AndroidWidgetResize.HAS_INFO] == 0 ? "This widget isn't available"
                    : !enabled[0] ? "This widget has a fixed size"
                    : !enabled[1] && shape[AndroidWidgetResize.TRIMMED] == 1 ? "Trimmed widget: resize by value"
                    : "Back to return to the widget";
            text(canvas, hint, 208f, 330f, 11f, PodUi.SECONDARY, Paint.Align.CENTER, false);
        }

        private void drawSketchpadPlaceholder(Canvas canvas) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.rgb(247, 247, 244));
            canvas.drawCircle(208f, 208f, 176f, paint);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(2f);
            stroke.setColor(Color.rgb(69, 82, 94));
            canvas.drawCircle(208f, 208f, 176f, stroke);
            text(canvas, "SKETCHPAD", 208f, 174f, 19f,
                    Color.rgb(25, 34, 42), Paint.Align.CENTER, true);
            text(canvas, "Draw inside the circle", 208f, 205f, 13f,
                    Color.rgb(76, 86, 96), Paint.Align.CENTER, false);
            text(canvas, "Tap the outer rim for tools", 208f, 228f, 12f,
                    Color.rgb(76, 86, 96), Paint.Align.CENTER, false);
            paint.setColor(Color.rgb(76, 86, 96));
            canvas.drawCircle(200f, 256f, 2.5f, paint);
            canvas.drawCircle(208f, 256f, 2.5f, paint);
            canvas.drawCircle(216f, 256f, 2.5f, paint);
        }

        private void drawTopStatus(Canvas canvas) {
            statusArtwork.draw(canvas,battery,batteryPowered,batteryCharging,batteryUnhealthy,host.wifiStatus());
        }

        private void drawHome(Canvas canvas) {
            if (deckState.wifi.open) { PodWifiBrowser.draw(canvas,SafeBitmapText.get(getContext()),deckState.wifi); return; }
            drawClockFace(canvas, new Date(),
                    android.text.format.DateFormat.is24HourFormat(getContext()));
            ClockShortcutArtwork.drawDivider(canvas,paint);
            drawClockShortcut(canvas, ClockShortcuts.WIFI_X, true);
            drawClockShortcut(canvas, ClockShortcuts.CAST_X, false);
        }

        private void drawClockFace(Canvas canvas, Date now, boolean twentyFourHour) {
            // No seconds animation or new timer: reuse the existing visible-clock refresh.
            java.util.TimeZone zone = java.util.TimeZone.getDefault();
            if (clockFormats == null) clockFormats = new ClockFormats();
            for (SimpleDateFormat format : clockFormats.all)
                format.setTimeZone(zone);
            clockFormats.time.applyPattern(ClockFaceLayout.timePattern(twentyFourHour));
            drawClockDial(canvas);

            String day = clockFormats.weekday.format(now);
            float daySize = ClockFaceLayout.fitSize(16f, textWidth(day, 16f, true),
                    ClockFaceLayout.ROW_MAX_WIDTH);
            text(canvas, day, ClockFaceLayout.CENTER_X, ClockFaceLayout.DAY_BASELINE,
                    daySize, PodUi.SECONDARY, Paint.Align.CENTER, true);

            String value = clockFormats.time.format(now);
            float size = ClockFaceLayout.fitSize(ClockFaceLayout.TIME_SIZE,
                    textWidth(value, ClockFaceLayout.TIME_SIZE, true),
                    ClockFaceLayout.TIME_MAX_WIDTH);
            text(canvas, value, ClockFaceLayout.CENTER_X,
                    centeredTextBaseline(value, ClockFaceLayout.TIME_CENTER_Y, size, true),
                    size, PodUi.TEXT, Paint.Align.CENTER, true);

            String period = twentyFourHour ? "" : clockFormats.amPm.format(now);
            float periodSize = ClockFaceLayout.fitSize(13f, textWidth(period, 13f, true), 88f);
            float periodHalfWidth = textWidth(period, periodSize, true) / 2f;
            stroke.setColor(Color.rgb(62, 76, 88));
            stroke.setStrokeWidth(1.5f);
            float lineY = ClockFaceLayout.PERIOD_BASELINE - 5f;
            if (twentyFourHour) {
                canvas.drawLine(194f, lineY, 222f, lineY, stroke);
            } else {
                canvas.drawLine(ClockFaceLayout.CENTER_X-periodHalfWidth-31f, lineY,
                        ClockFaceLayout.CENTER_X-periodHalfWidth-13f, lineY, stroke);
                canvas.drawLine(ClockFaceLayout.CENTER_X+periodHalfWidth+13f, lineY,
                        ClockFaceLayout.CENTER_X+periodHalfWidth+31f, lineY, stroke);
                text(canvas, period, ClockFaceLayout.CENTER_X, ClockFaceLayout.PERIOD_BASELINE,
                        periodSize, PodUi.SECONDARY, Paint.Align.CENTER, true);
            }

            String dateValue = clockFormats.date.format(now);
            float dateSize = ClockFaceLayout.fitSize(20f, textWidth(dateValue, 20f, false),
                    ClockFaceLayout.ROW_MAX_WIDTH);
            text(canvas, dateValue, ClockFaceLayout.CENTER_X, ClockFaceLayout.DATE_BASELINE,
                    dateSize, PodUi.TEXT, Paint.Align.CENTER, false);
        }

        private void drawClockDial(Canvas canvas) {
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            // Side-only dial marks leave the status, date and shortcuts unobstructed.
            for (int side = 0; side < 2; side++) for (int index = -2; index <= 2; index++) {
                double angle = Math.toRadians((side == 0 ? 180 : 0) + index * 10);
                float outer = ClockFaceLayout.DIAL_RADIUS;
                float inner = outer - (index == 0 ? 10f : 5f);
                stroke.setColor(index == 0 ? Color.rgb(87, 107, 124) : Color.rgb(45, 58, 69));
                stroke.setStrokeWidth(index == 0 ? 2.2f : 1.6f);
                canvas.drawLine(ClockFaceLayout.CENTER_X + (float)Math.cos(angle)*inner,
                        ClockFaceLayout.DIAL_CENTER_Y + (float)Math.sin(angle)*inner,
                        ClockFaceLayout.CENTER_X + (float)Math.cos(angle)*outer,
                        ClockFaceLayout.DIAL_CENTER_Y + (float)Math.sin(angle)*outer, stroke);
            }
        }

        private void drawClockShortcut(Canvas canvas, float x, boolean wifi) {
            int layer=canvas.saveLayerAlpha(null,host.clockShortcutsEnabled()?255:95);
            int action=wifi?ClockShortcuts.WIFI:ClockShortcuts.CAST;
            ClockShortcutArtwork.drawIcon(canvas,paint,action,
                    clockShortcutPress.highlighted(android.os.SystemClock.uptimeMillis())==action,host.wifiStatus());
            text(canvas, wifi ? "Wi-Fi" : "Cast", x, ClockShortcuts.CAPTION_BASELINE,
                    ClockShortcuts.CAPTION_SIZE, PodUi.SECONDARY,
                    Paint.Align.CENTER, false);
            canvas.restoreToCount(layer);
        }

        private void clockShortcutPointer(int action,float x,float y) {
            long now=android.os.SystemClock.uptimeMillis();
            int previous=clockShortcutPress.highlighted(now);
            clockShortcutPress.pointer(action,x,y,page==PAGE_HOME&&!deckState.wifi.open&&host.clockShortcutsEnabled(),now);
            removeCallbacks(clearClockShortcutPress);
            if(clockShortcutPress.flashing(now))postDelayed(clearClockShortcutPress,ClockShortcutPress.FLASH_MS);
            if(previous!=clockShortcutPress.highlighted(now))invalidate();
        }

        private void cancelClockShortcutPress() {
            removeCallbacks(clearClockShortcutPress);clockShortcutPress.cancel();timeToolPress.cancel();
        }

        private void timeToolPointer(int action,float x,float y) {
            int before=timeToolPress.highlighted();
            timeToolPress.pointer(action,x,y,page==7);
            if(before!=timeToolPress.highlighted())invalidate();
        }

        private void stepTimeTool(int action) {
            host.onTimeAdjust(action,deckState.timeMode,deckState.timerSelectedField);
            invalidate();
        }

        private boolean timeToolRepeatPointer(int action,float x,float y) {
            boolean consumed=timeToolRepeat.event(action,page,deckState.timeMode,deckState.timerSelectedField,
                    deckState.timeValueMs,deckState.timeRunning,x,y,SystemClock.uptimeMillis());
            if(consumed){scheduleTimeToolRepeat();invalidate();}
            return consumed;
        }

        private void repeatTimeTool() {
            timeToolRepeat.tick(page,deckState.timeMode,deckState.timerSelectedField,
                    deckState.timeValueMs,deckState.timeRunning,SystemClock.uptimeMillis());
            scheduleTimeToolRepeat();invalidate();
        }

        private void scheduleTimeToolRepeat() {
            removeCallbacks(repeatTimeToolAction);
            long delay=timeToolRepeat.delay(SystemClock.uptimeMillis());
            if(delay>=0)postDelayed(repeatTimeToolAction,delay);
        }

        void cancelTimeToolInput() {
            timeToolRepeat.cancel();removeCallbacks(repeatTimeToolAction);
        }

        private void drawTimeTools(Canvas canvas) {
            boolean timerMode = deckState.timeMode != 2;
            TimeToolTabs.draw(canvas,paint,SafeBitmapText.get(getContext()),deckState.timeMode,timeToolPress.highlighted());
            if (timerMode) {
                drawTimerFields(canvas);
                drawTimeButton(canvas,TimeToolLayout.MINUS,"−",6,false);
                drawTimeButton(canvas,TimeToolLayout.PLUS,"+",7,false);
                if (!deckState.timeRunning) {
                    String[] fields = {"Hours","Minutes","Seconds"};
                    int field = Math.max(0,Math.min(2,deckState.timerSelectedField));
                    text(canvas,fields[field],TimeToolLayout.MINUS.right()
                            +(TimeToolLayout.PLUS.left()-TimeToolLayout.MINUS.right())/2f,
                            centeredTextBaseline("Minutes",TimeToolLayout.MINUS.centerY(),12f,false),
                            12f,PodUi.SECONDARY,Paint.Align.CENTER,false);
                }
            } else {
                String value = TimeToolLayout.stopwatchText(deckState.timeValueMs);
                float size = ClockFaceLayout.fitSize(TimeToolLayout.STOPWATCH_DIGIT_SIZE,
                        textWidth(value,TimeToolLayout.STOPWATCH_DIGIT_SIZE,true),
                        TimeToolLayout.STOPWATCH_DIGIT_WIDTH);
                text(canvas,value,208f,centeredTextBaseline(value,180f,size,true),
                        size,PodUi.TEXT,Paint.Align.CENTER,true);
                text(canvas,deckState.timeValueMs >= 3600000L ? "Hours · minutes · seconds"
                        : "Minutes · seconds",208f,236f,12f,PodUi.SECONDARY,
                        Paint.Align.CENTER,false);
                text(canvas,deckState.timeRunning ? "Running"
                        : deckState.timeValueMs > 0 ? "Paused" : "Ready",208f,264f,13f,
                        deckState.timeRunning ? PodUi.ACTIVE : PodUi.SECONDARY,
                        Paint.Align.CENTER,false);
            }
            drawTimeButton(canvas,TimeToolLayout.TOGGLE,
                    deckState.timeRunning ? "Pause"
                            : deckState.timeValueMs > 0 && (!timerMode
                            || deckState.timerTotalMs > deckState.timeValueMs) ? "Resume" : "Start",
                    4,true);
            drawTimeButton(canvas,TimeToolLayout.RESET,"Reset",5,false);
        }

        private RectF timeBounds(TimeToolLayout.Box box) {
            return new RectF(box.left(),box.top(),box.right(),box.bottom());
        }

        

        

        

        private void drawTimeButton(Canvas canvas,TimeToolLayout.Box box,String label,
                int action,boolean primary) {
            boolean enabled=TimeToolRepeat.enabled(action,deckState.timeMode,
                    deckState.timeValueMs,deckState.timeRunning);
            int textColor = primary ? PodUi.TEXT : PodUi.CYAN;
            if (!enabled) {
                textColor = primary ? PodUi.SECONDARY : Color.rgb(128,140,151);
            }
            if(action==6||action==7){
                stroke.setStyle(Paint.Style.STROKE);stroke.setStrokeWidth(2.6f);
                stroke.setColor(enabled?PodUi.CYAN:PodUi.BORDER);
                float x=box.centerX(),y=box.centerY();
                canvas.drawLine(x-8f,y,x+8f,y,stroke);
                if(action==7)canvas.drawLine(x,y-8f,x,y+8f,stroke);
                return;
            }
            if (action == 5) {
                // Reset: quiet, unboxed, still readable when disabled.
                float size=14f;
                text(canvas,label,box.centerX(),centeredTextBaseline(label,box.centerY(),size,true),
                        size,textColor,Paint.Align.CENTER,true);
                return;
            }
            pill(canvas,timeBounds(box),
                    !enabled ? PodWidgetControlPalette.DISABLED_FILL
                            : primary ? PodWidgetControlPalette.tint(0x1C3C49,PodWidgetControlPalette.SEMANTIC_ALPHA)
                            : PodWidgetControlPalette.FILL,
                    !enabled ? PodWidgetControlPalette.DISABLED_BORDER
                            : primary ? PodWidgetControlPalette.tint(0x47778B,0xE0)
                            : PodWidgetControlPalette.BORDER,false);
            if (!primary) {
                float size=24f;
                text(canvas,label,box.centerX(),centeredTextBaseline(label,box.centerY(),size,true),
                        size,textColor,Paint.Align.CENTER,true);
                return;
            }
            // Primary: small play/pause glyph plus label, centred as a group.
            float size=15f,glyph=12f,gap=8f;
            float labelWidth=textWidth(label,size,true);
            float left=box.centerX()-(glyph+gap+labelWidth)/2f,cy=box.centerY();
            paint.setShader(null);paint.setStyle(Paint.Style.FILL);paint.setColor(textColor);
            if ("Pause".equals(label)) {
                canvas.drawRoundRect(new RectF(left,cy-6f,left+4f,cy+6f),1.5f,1.5f,paint);
                canvas.drawRoundRect(new RectF(left+8f,cy-6f,left+12f,cy+6f),1.5f,1.5f,paint);
            } else {
                Path play=new Path();play.moveTo(left,cy-7f);play.lineTo(left,cy+7f);
                play.lineTo(left+12f,cy);play.close();canvas.drawPath(play,paint);
            }
            text(canvas,label,left+glyph+gap,centeredTextBaseline(label,cy,size,true),size,
                    textColor,Paint.Align.LEFT,true);
        }

        private void drawTimerFields(Canvas canvas) {
            long totalSeconds = TimeToolLayout.timerSeconds(deckState.timeValueMs);
            long[] values = {
                    Math.min(99L, totalSeconds / 3600L),
                    (totalSeconds / 60L) % 60L,
                    totalSeconds % 60L
            };
            String[] labels = {"Hours", "Minutes", "Seconds"};
            boolean empty = deckState.timeValueMs <= 0L;
            float digitY = TimeToolLayout.FIELD_DIGIT_CENTER_Y;
            for (int index = 0; index < labels.length; index++) {
                float cx = TimeToolLayout.FIELDS[index].centerX();
                boolean selected = !deckState.timeRunning
                        && deckState.timerSelectedField == index;
                String value=String.format(Locale.getDefault(), "%02d", values[index]);
                float size=ClockFaceLayout.fitSize(TimeToolLayout.TIMER_DIGIT_SIZE,
                        textWidth(value,TimeToolLayout.TIMER_DIGIT_SIZE,true),
                        TimeToolLayout.TIMER_DIGIT_WIDTH);
                text(canvas,value,cx,centeredTextBaseline(value,digitY,size,true),size,
                        selected ? PodUi.ACTIVE : empty ? PodUi.SECONDARY : PodUi.TEXT,
                        Paint.Align.CENTER, true);
                if (selected) {
                    float half = TimeToolLayout.FIELD_UNDERLINE_HALF_WIDTH;
                    stroke.setStyle(Paint.Style.STROKE);stroke.setStrokeWidth(2f);
                    stroke.setColor(PodUi.ACTIVE);
                    canvas.drawLine(cx-half,TimeToolLayout.FIELD_UNDERLINE_Y,
                            cx+half,TimeToolLayout.FIELD_UNDERLINE_Y,stroke);
                }
                text(canvas, labels[index], cx, TimeToolLayout.FIELD_LABEL_BASELINE, 12f,
                        selected ? PodUi.ACTIVE : PodUi.SECONDARY,
                        Paint.Align.CENTER, false);
            }
            float colonX1=(TimeToolLayout.FIELDS[0].right()+TimeToolLayout.FIELDS[1].left())/2f;
            float colonX2=(TimeToolLayout.FIELDS[1].right()+TimeToolLayout.FIELDS[2].left())/2f;
            text(canvas, ":", colonX1, centeredTextBaseline(":",digitY,30f,true), 30f, PodUi.SECONDARY,
                    Paint.Align.CENTER, true);
            text(canvas, ":", colonX2, centeredTextBaseline(":",digitY,30f,true), 30f, PodUi.SECONDARY,
                    Paint.Align.CENTER, true);
            String status=deckState.timeRunning ? "Counting down"
                    : deckState.timeValueMs <= 0 ? "Set a duration" : "Tap a field to adjust";
            text(canvas,status,208f,TimeToolLayout.TIMER_STATUS_BASELINE,11f,
                    deckState.timeRunning ? PodUi.ACTIVE : PodUi.SECONDARY,
                    Paint.Align.CENTER,false);
        }

        private int drawnConsentToken;
        private int[] drawnLgRows,downLgRows;
        private WebOsWidgetPicker.Frame lgFrame;
        private void drawMedia(Canvas canvas) {
            YouTubeTvWire.Device consent=RemoteCastNotificationService.consentRequest();
            drawnConsentToken=RemoteCastNotificationService.displayedConsent();
            if(consent!=null){
                boolean changedScreen = YouTubeTvMedia.screenChanged(consent);
                text(canvas,changedScreen ? "Allow changed screen?" : "Allow YouTube lookups?",208f,102f,18f,PodUi.TEXT,Paint.Align.CENTER,true);
                text(canvas,fitMediaRow(consent.name,15f,256f,true),208f,136f,15f,PodUi.TEXT,Paint.Align.CENTER,true);
                text(canvas,changedScreen ? "This TV reported a new screen ID." : "YouTube receives this TV’s screen ID",208f,177f,14f,PodUi.TEXT,Paint.Align.CENTER,false);
                text(canvas,changedScreen ? "Share it with YouTube to reconnect" : "to connect and the playing video ID",208f,198f,14f,PodUi.TEXT,Paint.Align.CENTER,false);
                text(canvas,changedScreen ? "and use the video ID for its title." : "to look up its title.",208f,219f,14f,PodUi.TEXT,Paint.Align.CENTER,false);
                text(canvas,"Allow for this Toolkit session.",208f,259f,13f,PodUi.SECONDARY,Paint.Align.CENTER,false);
                roundButton(canvas,new RectF(80f,314f,198f,358f),"Decline",true);
                roundButton(canvas,new RectF(218f,314f,336f,358f),"Allow",true);
                return;
            }
            WebOsWidgetPicker.Frame frame=lgFrame!=null?lgFrame:RemoteCastNotificationService.lgFrame();
            boolean choosing=frame!=null||RemoteCastNotificationService.pickerOpen;
            boolean showRefresh=frame==null||frame.refresh();
            if(showRefresh){
                canvas.save();canvas.translate(MediaWidgetLayout.refreshX(choosing),MediaWidgetLayout.REFRESH_Y);
                float refreshScale=choosing?MediaWidgetLayout.PICKER_REFRESH_SCALE:MediaWidgetLayout.REFRESH_SCALE;
                canvas.scale(refreshScale,refreshScale);
                PodWifiBrowser.drawRefresh(canvas,stroke,0f,0f,RemoteCastNotificationService.refreshing()
                        ?MediaWidgetLayout.REFRESH_BUSY_COLOR:MediaWidgetLayout.REFRESH_COLOR,0f);
                canvas.restore();
            }
            if(choosing){
                text(canvas,frame!=null?frame.title():"Media sources",showRefresh?250.5f:208f,100f,16f,PodUi.TEXT,showRefresh?Paint.Align.RIGHT:Paint.Align.CENTER,true);
                String[][] rows=frame!=null?frame.rows():RemoteCastNotificationService.pickerRows(getContext());
                drawnLgRows=frame!=null?frame.tokens():null;
                if(rows.length==0)text(canvas,"No accessible media sources",208f,200f,15f,PodUi.SECONDARY,Paint.Align.CENTER,false);
                for(int i=0;i<rows.length;i++){
                    boolean selected="selected".equals(rows[i][3]);
                    float top=118f+i*64f;
                    if(rows[i].length>4 && "add".equals(rows[i][4])){
                        PodEmptyFace.link(canvas,paint,SafeBitmapText.get(getContext()),rows[i][0],208f,top+30f,16f,256f);
                        continue;
                    }
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(selected
                            ? PodWidgetControlPalette.tint(0xFF29263D,PodWidgetControlPalette.SEMANTIC_ALPHA)
                            : PodWidgetControlPalette.MENU_FILL);
                    canvas.drawRoundRect(new RectF(66f,top,350f,top+60f),12f,12f,paint);
                    if(selected){
                        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.5f);paint.setColor(PodUi.VIOLET);
                        canvas.drawRoundRect(new RectF(66f,top,350f,top+60f),12f,12f,paint);
                        paint.setStrokeWidth(2f);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);
                        Path selectedMark=new Path();
                        selectedMark.moveTo(329f,top+15f);selectedMark.lineTo(332.5f,top+19f);selectedMark.lineTo(339.5f,top+11f);
                        canvas.drawPath(selectedMark,paint);
                    }
                    boolean castReceiver=rows[i].length>4 && "cast-receiver".equals(rows[i][4]);
                    if(castReceiver)RemoteHubSymbols.castPlay(canvas,paint,91f,top+19f,PodUi.CYAN);
                    float nameX=castReceiver?110f:80f;
                    text(canvas,fitMediaRow(rows[i][0],14f,(selected?238f:256f)-(nameX-80f),true),nameX,top+18f,14f,PodUi.TEXT,Paint.Align.LEFT,true);
                    text(canvas,fitMediaRow(rows[i][1],12f,256f,false),80f,top+35f,12f,PodUi.SECONDARY,Paint.Align.LEFT,false);
                    text(canvas,fitMediaRow(rows[i][2],12f,256f,false),80f,top+51f,12f,PodUi.SECONDARY,Paint.Align.LEFT,false);
                }
                if((frame==null?RemoteCastNotificationService.pickerPageCount():frame.pages())==1)return;
                text(canvas,"↑ Up",127f,335f,13f,(frame==null?RemoteCastNotificationService.pickerCanPage(-1):frame.page()>1)?PodUi.CYAN:PodUi.BORDER,Paint.Align.CENTER,false);
                text(canvas,(frame==null?RemoteCastNotificationService.pickerPage():frame.page())+" / "+(frame==null?RemoteCastNotificationService.pickerPageCount():frame.pages()),208f,335f,12f,PodUi.SECONDARY,Paint.Align.CENTER,false);
                text(canvas,"Down ↓",289f,335f,13f,(frame==null?RemoteCastNotificationService.pickerCanPage(1):frame.page()<frame.pages())?PodUi.CYAN:PodUi.BORDER,Paint.Align.CENTER,false);
                return;
            }
            String source=MediaWidgetLayout.sourceLabel(media.timeline,media.available?media.source:"Choose source");
            RemoteFace.picker(canvas,paint,MediaWidgetLayout.SOURCE_Y,MediaWidgetLayout.SOURCE_WIDTH,MediaWidgetLayout.SOURCE_HEIGHT);
            text(canvas,fitMediaRow(source,15f,156f,false),197f,101.5f,15f,
                    media.available?PodKeyArtwork.GLYPH:PodUi.SECONDARY,Paint.Align.CENTER,false);
            PodKeyArtwork.chevron(canvas,288f,MediaWidgetLayout.SOURCE_Y,180,.58f,0xff78deef,2.6f);

            String title=MediaWidgetLayout.remoteButtonsOnly(media.timeline)?"Media controls":media.title;
            if (measuredLines == null || !java.util.Objects.equals(title, measuredTitle)) {
                measuredLines = MediaWidgetLayout.titleLines(title, MediaWidgetLayout.TITLE_WIDTH,
                        value -> textWidth(value, MediaWidgetLayout.TITLE_SIZE, true));
                measuredTitle = title;
            }
            String[] lines = measuredLines;
            for(int i=0;i<lines.length;i++) {
                float size=lines.length==1?MediaWidgetLayout.TITLE_SIZE:18f,center=lines.length==1?143f:131f+i*21f;
                text(canvas,lines[i],208f,centeredTextBaseline(lines[i],center,size,true),size,PodUi.TEXT,Paint.Align.CENTER,true);
            }
            String subtitle=media.available?media.subtitle:"Choose a source or start playback";
            if(media.timeline.length>0&&media.timeline[0].startsWith("cast:")
                    &&!MediaWidgetLayout.remoteButtonsOnly(media.timeline)) {
                String suffix=" · "+source;
                if(subtitle.endsWith(suffix))subtitle=subtitle.substring(0,subtitle.length()-suffix.length());
            }
            subtitle=fitMediaRow(subtitle,13f,256f,false);
            text(canvas,subtitle,208f,lines.length==1?177f:181f,13f,0xffa8bccb,Paint.Align.CENTER,false);

            MediaWidgetArtwork.controls(canvas,media.actions,media.available,
                    mediaControlPress.highlighted(android.os.SystemClock.uptimeMillis()));
            // One timeline, not an extra progress ring around Play/Pause.
            if(MediaSeek.available(media.timeline))MediaSeek.draw(getContext(),canvas,media.timeline,mediaSeek);
            else if(!MediaWidgetLayout.remoteButtonsOnly(media.timeline))
                text(canvas,media.available?"Timeline unavailable":"No active playback",208f,340f,11f,PodUi.SECONDARY,Paint.Align.CENTER,false);
            MediaWidgetArtwork.remote(canvas,paint,media.timeline);
        }

        private void drawQuick(Canvas canvas) {
            PodVolumeController.State volume=host.volumeState();
            text(canvas,WidgetPages.VOLUME_TITLE,208f,134f,WidgetPages.TITLE_SIZE,PodUi.TEXT,Paint.Align.CENTER,true);
            int preview=volumeDrag.previewPercent();
            int shown=preview>=0?preview:volume.percent();
            PodVolumeArcArtwork.draw(canvas,stroke,shown,volume.muted(),volume.available(),volumeDrag.active);
            String label=preview>=0?preview+"%":!volume.available()?"—":volume.muted()?"Muted":volume.percent()+"%";
            text(canvas,label,208f,212f,preview<0&&volume.muted()?32f:52f,PodUi.TEXT,Paint.Align.CENTER,true);
            drawVolumeStep(canvas,PodVolumeArc.STEP_LEFT,false,volume.available()&&volume.level()>0);
            drawVolumeStep(canvas,PodVolumeArc.STEP_RIGHT,true,volume.available()&&volume.level()<volume.maximum());
            text(canvas,!volume.available()?"Volume unavailable":volume.muted()?"Tap to unmute":"Tap to mute",
                    208f,304f,12f,PodUi.SECONDARY,Paint.Align.CENTER,false);
            text(canvas,"Drag arc · Hold +/− to repeat",208f,360f,11f,PodUi.SECONDARY,Paint.Align.CENTER,false);
        }

        private void drawSensorTools(Canvas canvas) {
            switch (deckState.sensorMode) {
                case 1 -> drawCompass(canvas);
                case PodWidgetDeckWindowView.MODE_COMPASS_GUIDE -> drawCompassGuide(canvas);
                case 2 -> drawBubbleLevel(canvas);
                case 3 -> drawSoundMeter(canvas);
                case PodWidgetDeckWindowView.MODE_SOUND_SETTINGS -> drawSoundSettings(canvas);
                case 4 -> drawMagnetMeter(canvas);
                case PodWidgetDeckWindowView.MODE_MAGNET_SETTINGS -> drawMagnetSettings(canvas);
                default -> drawUtilityTools(canvas);
            }
        }

        private void drawVolumeStep(Canvas canvas,float x,boolean plus,boolean enabled){
            stroke.setStyle(Paint.Style.STROKE);stroke.setStrokeWidth(2.6f);stroke.setColor(enabled?PodUi.CYAN:PodUi.BORDER);
            canvas.drawLine(x-8f,PodVolumeArc.STEP_Y,x+8f,PodVolumeArc.STEP_Y,stroke);
            if(plus)canvas.drawLine(x,PodVolumeArc.STEP_Y-8f,x,PodVolumeArc.STEP_Y+8f,stroke);
        }

        private void drawUtilityTools(Canvas canvas) {
            text(canvas, "Utilities", 208f, WidgetPages.TITLE_BASELINE, WidgetPages.TITLE_SIZE, PodUi.TEXT,
                    Paint.Align.CENTER, true);
            stroke.setStyle(Paint.Style.STROKE);stroke.setStrokeWidth(1.5f);
            stroke.setColor(Color.rgb(32,49,60));
            canvas.drawArc(new RectF(74f,98f,342f,366f),180f,180f,false,stroke);
            for(int tool:UtilityToolArc.ORDER){
                boolean available=switch(tool){
                    case 1->hasUtilitySensor(Sensor.TYPE_ROTATION_VECTOR)
                            ||hasUtilitySensor(Sensor.TYPE_MAGNETIC_FIELD)&&hasUtilitySensor(Sensor.TYPE_GRAVITY);
                    case 3->deckState.microphonePermission;
                    case 4->hasUtilitySensor(Sensor.TYPE_MAGNETIC_FIELD);
                    default->hasUtilitySensor(Sensor.TYPE_GRAVITY)||hasUtilitySensor(Sensor.TYPE_ROTATION_VECTOR);
                };
                drawArcUtility(canvas,UtilityToolArc.x(tool),UtilityToolArc.y(tool),
                        UtilityToolArc.label(tool),tool-1,available);
            }
            drawUtilityAccuracy(canvas);
            drawUtilitiesKeepAwake(canvas);
        }

        private void drawUtilitiesKeepAwake(Canvas canvas){
            String label=UtilitiesAwakeControl.LABEL;float size=UtilitiesAwakeControl.TEXT_SIZE;
            float left=208f-(28f+textWidth(label,size,false))*.5f,center=UtilitiesAwakeControl.CENTER_Y;
            stroke.setStyle(Paint.Style.STROKE);stroke.setStrokeWidth(1.5f);stroke.setColor(utilitiesKeepAwake?PodUi.ACTIVE:PodUi.SECONDARY);
            canvas.drawRoundRect(new RectF(left,center-9f,left+18f,center+9f),3f,3f,stroke);
            if(utilitiesKeepAwake){canvas.drawLine(left+4f,center-1f,left+8f,center+3f,stroke);canvas.drawLine(left+8f,center+3f,left+15f,center-5f,stroke);}
            text(canvas,label,left+28f,inkCenteredTextBaseline(label,center,size,false),size,PodUi.SECONDARY,Paint.Align.LEFT,false);
        }

        private boolean hasUtilitySensor(int type){
            try{
                SensorManager sensors=getContext().getSystemService(SensorManager.class);
                return sensors!=null&&sensors.getDefaultSensor(type)!=null;
            }catch(RuntimeException unavailable){return false;}
        }

        private void drawArcUtility(Canvas canvas, float cx, float cy, String label,
                int icon, boolean available) {
            paint.setColor(available ? PodWidgetControlPalette.FILL : PodWidgetControlPalette.DISABLED_FILL);
            canvas.drawCircle(cx, cy, 30f, paint);
            stroke.setStyle(Paint.Style.STROKE);stroke.setStrokeWidth(1f);
            stroke.setColor(available ? PodWidgetControlPalette.BORDER : PodWidgetControlPalette.DISABLED_BORDER);
            canvas.drawCircle(cx, cy, 29.5f, stroke);
            boolean highlighted=utilityPress.highlighted()==icon+1||utilityHoverTool==icon+1;
            int glow=0;
            if(highlighted){
                glow=canvas.saveLayer(new RectF(cx-30f,cy-30f,cx+30f,cy+30f),UtilityIconFeedback.layerPaint());
                Path clip=new Path();clip.addCircle(cx,cy,UtilityIconFeedback.RADIUS,Path.Direction.CW);canvas.clipPath(clip);
            }
            canvas.save();
            float edgeIconScale = icon == 2 ? .79f
                    : icon == 3 ? 1f : 1.08f;
            canvas.scale(edgeIconScale, edgeIconScale, cx, cy);
            drawUtilityIcon(canvas, cx, cy, icon, available);
            canvas.restore();
            if(highlighted)canvas.restoreToCount(glow);
            text(canvas, label, cx, cy + 50f, 11.5f,
                    available ? PodUi.TEXT : PodUi.SECONDARY,
                    Paint.Align.CENTER, true);
            if (!available) {
                paint.setColor(PodUi.WARNING);
                canvas.drawCircle(cx + 24f, cy - 22f, 3.5f, paint);
            }
        }

        private void drawUtilityAccuracy(Canvas canvas) {
            UtilityAccuracyArtwork.link(canvas, paint, SafeBitmapText.get(getContext()), accuracy.pressed());
        }

        private void drawUtilityIcon(Canvas canvas, float cx, float cy, int icon,
                boolean available) {
            int muted = Color.rgb(88, 94, 101);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeWidth(2.5f);
            stroke.setColor(muted);
            paint.setColor(muted);
            paint.setStyle(Paint.Style.FILL);
            if (icon == 0) {
                int tickColor = available ? Color.rgb(177, 192, 205) : muted;
                stroke.setColor(tickColor);
                stroke.setStrokeWidth(2f);
                canvas.drawLine(cx, cy - 25f, cx, cy - 22f, stroke);
                canvas.drawLine(cx, cy + 22f, cx, cy + 25f, stroke);
                canvas.drawLine(cx - 25f, cy, cx - 21f, cy, stroke);
                canvas.drawLine(cx + 21f, cy, cx + 25f, cy, stroke);
                text(canvas, "N", cx, cy - 13f, 7f,
                        available ? Color.rgb(244, 76, 86) : muted,
                        Paint.Align.CENTER, true);
                text(canvas, "S", cx, cy + 19f, 7f, tickColor,
                        Paint.Align.CENTER, true);
                text(canvas, "W", cx - 15f, cy + 3f, 6.5f, tickColor,
                        Paint.Align.CENTER, true);
                text(canvas, "E", cx + 15f, cy + 3f, 6.5f, tickColor,
                        Paint.Align.CENTER, true);
                paint.setColor(available ? Color.rgb(244, 76, 86) : muted);
                triangle(canvas, cx, cy - 7f, cx - 4.5f, cy,
                        cx + 4.5f, cy);
                paint.setColor(available ? Color.rgb(224, 232, 240) : muted);
                triangle(canvas, cx, cy + 7f, cx - 4.5f, cy,
                        cx + 4.5f, cy);
                paint.setColor(available ? Color.rgb(249, 250, 252) : muted);
                canvas.drawCircle(cx, cy, 2.8f, paint);
            } else if (icon == 1) {
                RectF vial = new RectF(cx - 23f, cy - 11f, cx + 23f, cy + 11f);
                paint.setColor(available ? Color.rgb(73, 119, 29) : Color.rgb(55, 58, 61));
                canvas.drawRoundRect(vial, 8f, 8f, paint);
                RectF liquid = new RectF(cx - 20f, cy - 8f, cx + 20f, cy + 8f);
                paint.setColor(available ? Color.rgb(169, 225, 48) : muted);
                canvas.drawRoundRect(liquid, 6f, 6f, paint);
                stroke.setStrokeWidth(1.5f);
                stroke.setColor(available ? Color.rgb(42, 79, 22) : Color.rgb(66, 69, 73));
                canvas.drawLine(cx - 8f, cy - 8f, cx - 8f, cy + 8f, stroke);
                canvas.drawLine(cx + 8f, cy - 8f, cx + 8f, cy + 8f, stroke);
                paint.setColor(available ? Color.rgb(236, 255, 158) : Color.rgb(126, 130, 134));
                canvas.drawOval(new RectF(cx - 6f, cy - 7f, cx + 6f, cy + 7f), paint);
                stroke.setColor(available ? Color.rgb(92, 133, 35) : muted);
                canvas.drawOval(new RectF(cx - 6f, cy - 7f, cx + 6f, cy + 7f), stroke);
            } else if (icon == 2) {
                int micColor = available ? Color.rgb(236, 241, 246) : muted;
                stroke.setColor(micColor);
                stroke.setStrokeWidth(2.8f);
                canvas.drawRoundRect(new RectF(cx - 5f, cy - 18f,
                        cx + 5f, cy + 4f), 5f, 5f, stroke);
                canvas.drawArc(new RectF(cx - 10f, cy - 5f, cx + 10f, cy + 12f),
                        0f, 180f, false, stroke);
                canvas.drawLine(cx, cy + 12f, cx, cy + 18f, stroke);
                canvas.drawLine(cx - 6f, cy + 18f, cx + 6f, cy + 18f, stroke);
                stroke.setStrokeWidth(3f);
                int[] meterColors = available
                        ? new int[]{Color.rgb(78, 205, 139), Color.rgb(255, 208, 115),
                                Color.rgb(255, 105, 114)}
                        : new int[]{muted, muted, muted};
                float[] heights = {8f, 14f, 20f};
                for (int index = 0; index < 3; index++) {
                    stroke.setColor(meterColors[index]);
                    float x = cx + 16f + index * 5f;
                    canvas.drawLine(x, cy + 8f, x, cy + 8f - heights[index], stroke);
                }
            } else {
                canvas.save();
                canvas.rotate(38f, cx, cy);
                canvas.scale(.76f, .76f, cx, cy);
                // The field marks make the raw artwork top-heavy. Offset its source
                // center before rotation so the complete diagonal glyph is centered.
                float magnetCy = cy + 1.5f;
                stroke.setStrokeCap(Paint.Cap.BUTT);
                stroke.setStrokeWidth(8f);
                stroke.setColor(available ? Color.rgb(242, 78, 68) : muted);
                canvas.drawLine(cx - 14f, magnetCy - 12f,
                        cx - 14f, magnetCy + 4f, stroke);
                canvas.drawLine(cx + 14f, magnetCy - 12f,
                        cx + 14f, magnetCy + 4f, stroke);
                canvas.drawArc(new RectF(cx - 14f, magnetCy - 10f,
                        cx + 14f, magnetCy + 18f), 0f, 180f, false, stroke);
                stroke.setColor(available ? Color.rgb(198, 56, 49) : muted);
                canvas.drawArc(new RectF(cx - 14f, magnetCy - 10f,
                        cx + 14f, magnetCy + 18f), 38f, 104f, false, stroke);
                paint.setColor(available ? Color.rgb(232, 237, 241)
                        : Color.rgb(123, 127, 132));
                canvas.drawRoundRect(new RectF(cx - 18f, magnetCy - 17f,
                        cx - 10f, magnetCy - 10f), 1.5f, 1.5f, paint);
                canvas.drawRoundRect(new RectF(cx + 10f, magnetCy - 17f,
                        cx + 18f, magnetCy - 10f), 1.5f, 1.5f, paint);
                stroke.setStrokeCap(Paint.Cap.ROUND);
                stroke.setStrokeWidth(2f);
                stroke.setColor(available ? Color.rgb(252, 204, 50) : muted);
                canvas.drawLine(cx - 14f, magnetCy - 25f,
                        cx - 14f, magnetCy - 21f, stroke);
                canvas.drawLine(cx - 23f, magnetCy - 21f,
                        cx - 20f, magnetCy - 18f, stroke);
                canvas.drawLine(cx + 14f, magnetCy - 25f,
                        cx + 14f, magnetCy - 21f, stroke);
                canvas.drawLine(cx + 23f, magnetCy - 21f,
                        cx + 20f, magnetCy - 18f, stroke);
                canvas.restore();
            }
        }

        private void drawQrCard(Canvas canvas) {
            synchronized (AppPreferences.class) { drawQrCardLocked(canvas); }
        }

        private void drawQrCardLocked(Canvas canvas) {
            if (!QrCard.savedContainsWifiPassword(getContext())) {
                Paint marker = new Paint();
                marker.setColor(WidgetScreenshotFrame.QR_CAPTURE_ALLOWED);
                canvas.drawRect(0, 0, 1, 1, marker);
            }
            text(canvas, "QR Card", 208f, WidgetPages.TITLE_BASELINE, WidgetPages.TITLE_SIZE, PodUi.TEXT,
                    Paint.Align.CENTER, true);
            if (!AppPreferences.hasQrCard(getContext())) {
                clearQrCache();
                text(canvas, "No QR card", 208f, 200f, 19f, PodUi.TEXT, Paint.Align.CENTER, true);
                text(canvas, "Set up a QR Card in Toolkit", 208f, 230f, 13f,
                        PodUi.SECONDARY, Paint.Align.CENTER, false);
                return;
            }
            String label = AppPreferences.getQrLabel(getContext());
            text(canvas, fitQrText(label, 280f, 13f, true), 208f, 99f, 13f, PodUi.TEXT,
                    Paint.Align.CENTER, true);
            String payload = QrCard.payload(getContext());
            Bitmap qr = qrBitmap(payload, 220);
            if (qr != null) {
                Rect source = new Rect(0, 0, qr.getWidth(), qr.getHeight());
                RectF target = new RectF(98f, 108f, 318f, 328f);
                canvas.drawBitmap(qr, source, target, paint);
            } else {
                pill(canvas, new RectF(98f, 108f, 318f, 328f),
                        Color.WHITE, PodUi.ERROR, false);
                text(canvas, "QR unavailable", 208f, 223f, 13f,
                        PodUi.ERROR, Paint.Align.CENTER, true);
            }
            text(canvas, fitQrText(QrCard.displayTarget(getContext()), 250f, 13f, false),
                    208f, 348f, 13f, PodUi.SECONDARY,
                    Paint.Align.CENTER, false);
        }

        private String fitQrText(String value, float width, float size, boolean bold) {
            if (bitmapText != null) return bitmapText.ellipsize(value, width, size, bold);
            android.text.TextPaint metrics = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
            metrics.setTextSize(size);
            metrics.setTypeface(bold ? boldTypeface : regularTypeface);
            return android.text.TextUtils.ellipsize(value == null ? "" : value.replace('\n', ' '),
                    metrics, width, android.text.TextUtils.TruncateAt.END).toString();
        }

        static synchronized void clearQrCache() {
            cachedQrPayload = null;
            // Let outstanding draws finish before the bitmap is garbage-collected.
            cachedQrBitmap = null;
        }

        private static synchronized Bitmap qrBitmap(String payload, int size) {
            if (payload == null || payload.isBlank()) return null;
            if (payload.equals(cachedQrPayload) && cachedQrBitmap != null
                    && !cachedQrBitmap.isRecycled()
                    && cachedQrBitmap.getWidth() == size) return cachedQrBitmap;
            try {
                Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
                hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
                hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.Q);
                hints.put(EncodeHintType.MARGIN, 4);
                BitMatrix matrix = new QRCodeWriter().encode(
                        payload, BarcodeFormat.QR_CODE, size, size, hints);
                if (matrix.getWidth() > size || matrix.getHeight() > size) return null;
                int[] pixels = new int[size * size];
                for (int y = 0; y < size; y++) {
                    int offset = y * size;
                    for (int x = 0; x < size; x++) {
                        pixels[offset + x] = matrix.get(x, y) ? Color.BLACK : Color.WHITE;
                    }
                }
                Bitmap result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                result.setPixels(pixels, 0, size, 0, 0, size, size);
                if (cachedQrBitmap != null && !cachedQrBitmap.isRecycled()) {
                    cachedQrBitmap.recycle();
                }
                cachedQrPayload = payload;
                cachedQrBitmap = result;
                return result;
            } catch (WriterException | RuntimeException exception) {
                Log.w(TAG, "Could not generate Widget Deck QR Card", exception);
                return null;
            }
        }

        private void drawCompass(Canvas canvas) {
            drawUtilityBack(canvas);
            drawNorthDropdown(canvas); // Replaces the "Compass · Magnetic north" title
            float cx = CompassDial.CENTER_X;
            float cy = CompassDial.CENTER_Y;
            float radius = CompassDial.RADIUS;
            // Standing on an edge, turn the dial and its text to read upright; the title, back and
            // page footer stay put. Text then sits above the dial and Strength below it, which keeps
            // every turn clear of those fixed controls.
            int rotation = CompassView.rotation(deckState.compassView);
            // Upright (top edge up) keeps the normal layout; only turned layouts move the text.
            boolean standing = rotation != 0;
            float readoutY = standing ? 56f : 330f;
            float statusY = standing ? 76f : 350f;
            float hintY = standing ? 94f : 369f;
            canvas.save();
            canvas.rotate(rotation, cx, cy);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(2f);
            stroke.setColor(PodUi.BORDER);
            canvas.drawCircle(cx, cy, radius, stroke);
            for (int degree = 0; degree < 360; degree += 15) {
                double angle = CompassDial.angle(degree, deckState.heading);
                float outerX = cx + (float) Math.cos(angle) * radius;
                float outerY = cy + (float) Math.sin(angle) * radius;
                float innerRadius = degree % 90 == 0 ? radius - 14f : radius - 8f;
                float innerX = cx + (float) Math.cos(angle) * innerRadius;
                float innerY = cy + (float) Math.sin(angle) * innerRadius;
                stroke.setStrokeWidth(degree % 90 == 0 ? 3f : 1.4f);
                stroke.setColor(degree == 0 ? PodUi.ERROR : PodUi.SECONDARY);
                canvas.drawLine(innerX, innerY, outerX, outerY, stroke);
            }
            drawCompassCardinal(canvas, "N", cx, cy, 0, PodUi.ERROR);
            drawCompassCardinal(canvas, "E", cx, cy, 1, PodUi.SECONDARY);
            drawCompassCardinal(canvas, "S", cx, cy, 2, PodUi.SECONDARY);
            drawCompassCardinal(canvas, "W", cx, cy, 3, PodUi.SECONDARY);
            // The fixed top notch is the Pod's forward direction, not north.
            paint.setColor(PodUi.TEXT);
            triangle(canvas, cx, cy-radius-3f, cx-4f, cy-radius-10f, cx+4f, cy-radius-10f);
            if (Float.isFinite(deckState.heading)) {
                canvas.save();
                canvas.rotate(-deckState.heading, cx, cy);
                paint.setColor(PodUi.CYAN);
                triangle(canvas, cx, cy - 58f, cx - 8f, cy, cx + 8f, cy);
                paint.setColor(Color.rgb(75, 86, 98));
                triangle(canvas, cx, cy + 54f, cx - 7f, cy, cx + 7f, cy);
                canvas.restore();
                int heading = Math.round(deckState.heading) % 360;
                text(canvas, heading + "° " + cardinal(heading), cx, readoutY, 24f, PodUi.TEXT,
                        Paint.Align.CENTER, true);
            } else {
                text(canvas, "…", cx, readoutY, 24f, PodUi.SECONDARY,
                        Paint.Align.CENTER, true);
            }
            CompassReadings.Reading compass = deckState.compass;
            boolean fieldInterference = compass.possibleInterference();
            if (standing) {
                text(canvas, "Strength " + compass.strengthValue(), cx, 316f, 11f, PodUi.SECONDARY,
                        Paint.Align.CENTER, false);
            } else {
                text(canvas, "Strength", 348f, cy - 7f, 11f, PodUi.SECONDARY,
                        Paint.Align.CENTER, false);
                text(canvas, compass.strengthValue(), 348f, cy + 14f, 13f, PodUi.SECONDARY,
                        Paint.Align.CENTER, false);
            }
            // True north without a declination still points to magnetic north; say so instead of the status.
            boolean northMissing = deckState.trueNorth && !CompassNorth.validDeclination(deckState.declination);
            int compassColor = fieldInterference ? PodUi.ERROR : northMissing ? PodUi.WARNING
                    : accuracyColor(deckState.compass.accuracy());
            String compassState = fieldInterference
                    ? "Possible magnetic interference"
                    : northMissing ? "No offset yet: magnetic north" // Shorter, clears the Calibrate button
                    : deckState.compass.status();
            text(canvas, compassState, 208f, statusY, 11f, compassColor,
                    Paint.Align.CENTER, true);
            // The calibration guide has its own Calibrate button now; this line only explains a missing offset.
            if (northMissing && !fieldInterference) {
                text(canvas, "Set the offset in Toolkit > Utilities", 208f, hintY, 11f, PodUi.WARNING,
                        Paint.Align.CENTER, false);
            }
            canvas.restore();
            drawCompassCalibrate(canvas);
            if (deckState.northMenuOpen) drawNorthMenu(canvas);
        }

        /** Fixed lower-right Calibrate button (does not turn with the dial); see CompassCalibrate. */
        private void drawCompassCalibrate(Canvas canvas) {
            boolean attention = CompassCalibrate.needsAttention(deckState.compass.accuracy());
            int color = attention ? PodUi.WARNING : PodUi.CYAN;
            Paint.Cap cap = stroke.getStrokeCap();
            Paint.Join join = stroke.getStrokeJoin();
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(2.2f);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            stroke.setColor(color);
            // Figure-8 (the motion the calibration guide asks for): x = a cos t / (1 + sin²t), y = x sin t.
            Path eight = new Path();
            float a = CompassCalibrate.ICON_HALF_WIDTH;
            for (int i = 0; i <= 48; i++) {
                double t = Math.PI * 2 * i / 48;
                double d = 1 + Math.sin(t) * Math.sin(t);
                float x = CompassCalibrate.ICON_X + (float) (a * Math.cos(t) / d);
                float y = CompassCalibrate.ICON_Y + (float) (a * 1.15 * Math.sin(t) * Math.cos(t) / d);
                if (i == 0) eight.moveTo(x, y); else eight.lineTo(x, y);
            }
            eight.close();
            canvas.drawPath(eight, stroke);
            stroke.setStrokeCap(cap);
            stroke.setStrokeJoin(join);
            if (attention) {
                paint.setShader(null);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(PodUi.WARNING);
                canvas.drawCircle(CompassCalibrate.ICON_X + a + 7f, CompassCalibrate.ICON_Y - 5f, 3f, paint);
            }
            text(canvas, CompassCalibrate.LABEL, CompassCalibrate.ICON_X, CompassCalibrate.LABEL_Y,
                    CompassCalibrate.LABEL_SIZE, color, Paint.Align.CENTER, true);
        }

        /** The north dropdown, styled like the Bluetooth mouse device selector (name left, chevron right). */
        private void drawNorthDropdown(Canvas canvas) {
            Paint.Cap cap = stroke.getStrokeCap();
            Paint.Join join = stroke.getStrokeJoin();
            drawNorthBox(canvas);
            stroke.setStrokeCap(cap); // the shared stroke paint keeps the dial's own line ends
            stroke.setStrokeJoin(join);
        }

        private void drawNorthBox(Canvas canvas) {
            RectF box = new RectF(CompassNorth.BOX_LEFT, CompassNorth.BOX_TOP, CompassNorth.BOX_RIGHT, CompassNorth.BOX_BOTTOM);
            boolean open = deckState.northMenuOpen;
            controlBox(canvas, box, open ? PodWidgetControlPalette.SELECTED_FILL : PodWidgetControlPalette.FILL,
                    open ? PodWidgetControlPalette.SELECTED_BORDER : PodWidgetControlPalette.BORDER);
            text(canvas, CompassNorth.title(deckState.trueNorth), box.left + CompassNorth.BOX_TEXT_LEFT,
                    box.centerY() + 4.5f, 13f, PodUi.TEXT, Paint.Align.LEFT, true);
            Path chevron = new Path();
            float x = box.right - CompassNorth.BOX_CHEVRON_RIGHT, y = box.centerY() - 1f, size = 5f;
            chevron.moveTo(x - size, y - size / 2f); chevron.lineTo(x, y + size / 2f); chevron.lineTo(x + size, y - size / 2f);
            menuStroke(PodUi.CYAN, 1.8f);
            canvas.drawPath(chevron, stroke);
        }

        /** The open menu: two rows like the device list, the selected one tinted with a check at the right. */
        private void drawNorthMenu(Canvas canvas) {
            Paint.Cap cap = stroke.getStrokeCap();
            Paint.Join join = stroke.getStrokeJoin();
            drawNorthRows(canvas);
            stroke.setStrokeCap(cap);
            stroke.setStrokeJoin(join);
        }

        private void drawNorthRows(Canvas canvas) {
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.argb(214, 8, 10, 14));
            canvas.drawRect(0f, 0f, 416f, 416f, paint);
            drawNorthBox(canvas);
            boolean known = CompassNorth.validDeclination(deckState.declination);
            for (int row = CompassNorth.ROW_MAGNETIC; row <= CompassNorth.ROW_TRUE; row++) {
                RectF r = new RectF(CompassNorth.ROW_LEFT, CompassNorth.rowTop(row), CompassNorth.ROW_RIGHT,
                        CompassNorth.rowTop(row) + CompassNorth.ROW_HEIGHT);
                boolean selected = (row == CompassNorth.ROW_TRUE) == deckState.trueNorth;
                controlBox(canvas, r, selected ? PodWidgetControlPalette.SELECTED_FILL : PodWidgetControlPalette.FILL,
                        selected ? PodWidgetControlPalette.SELECTED_BORDER : PodWidgetControlPalette.BORDER);
                String sub = row == CompassNorth.ROW_TRUE
                        ? (known ? "Offset " + CompassNorth.offsetLabel(deckState.declination) : "Offset not set yet") : null;
                text(canvas, CompassNorth.title(row == CompassNorth.ROW_TRUE), r.left + 16f,
                        r.centerY() + (sub != null ? -1.75f : 4.5f), 13f, selected ? PodUi.TEXT : Color.rgb(205, 214, 224),
                        Paint.Align.LEFT, selected);
                if (sub != null) text(canvas, sub, r.left + 16f, r.centerY() + 11.25f, 11f,
                        known ? PodUi.TEXT : PodUi.WARNING, Paint.Align.LEFT, false);
                if (selected) {
                    Path check = new Path();
                    float x = r.right - 22f, y = r.centerY();
                    check.moveTo(x - 5f, y); check.lineTo(x - 1.5f, y + 4f); check.lineTo(x + 5.5f, y - 4f);
                    menuStroke(PodUi.ACTIVE, 2f);
                    canvas.drawPath(check, stroke);
                }
            }
        }

        private void controlBox(Canvas canvas, RectF r, int fill, int border) {
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(fill);
            canvas.drawRoundRect(r, 14f, 14f, paint);
            menuStroke(border, 1.5f);
            canvas.drawRoundRect(r, 14f, 14f, stroke);
        }

        private void menuStroke(int color, float width) {
            stroke.setShader(null);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(width);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            stroke.setColor(color);
        }

        private void drawCompassGuide(Canvas canvas) {
            drawUtilityBack(canvas);
            text(canvas, "Compass calibration", 208f, WidgetPages.TITLE_BASELINE, WidgetPages.TITLE_SIZE, PodUi.TEXT,
                    Paint.Align.CENTER, true);
            CompassCalibrationFeedback.Reading guide = deckState.compassGuide;
            boolean already = guide.status() == CompassCalibrationFeedback.Status.READY;
            text(canvas, already ? "The compass is ready to use" : "Move slowly in a figure eight",
                    208f, 107f, 12f, PodUi.SECONDARY, Paint.Align.CENTER, false);
            text(canvas, already ? "Move only if the heading looks wrong" : "Turn and tilt the Pod as you move",
                    208f, 125f, 12f, PodUi.SECONDARY, Paint.Align.CENTER, false);
            text(canvas, "Example", 144f, 145f, 11f, PodUi.SECONDARY,
                    Paint.Align.CENTER, true);
            text(canvas, "Your rotation", 281f, 145f, 11f, PodUi.SECONDARY,
                    Paint.Align.CENTER, true);
            Path example = new Path();
            for (int i = 0; i <= 100; i++) {
                double t = Math.PI * 2 * i / 100.0;
                float x = 144f + 52f * (float) Math.sin(t);
                float y = 186f + 24f * (float) Math.sin(2 * t);
                if (i == 0) example.moveTo(x, y); else example.lineTo(x, y);
            }
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(2f);
            stroke.setColor(PodUi.BORDER);
            canvas.drawPath(example, stroke);
            double phase = (android.os.SystemClock.uptimeMillis() % 5000L)
                    * Math.PI * 2 / 5000.0;
            paint.setColor(already ? PodUi.BORDER : PodUi.CYAN);
            canvas.drawCircle(144f + 52f * (float) Math.sin(already ? 0 : phase),
                    186f + 24f * (float) Math.sin(2 * (already ? 0 : phase)), 4f, paint);
            CompassGuideArtwork.draw(canvas, stroke, guide.pose(), 281f, 188f);
            text(canvas, "Illustration only", 144f, 234f, 11f,
                    PodUi.SECONDARY, Paint.Align.CENTER, false);
            text(canvas, guide.moving() ? "Motion detected" : "Turn and tilt", 281f, 234f, 11f,
                    guide.moving() ? PodUi.ACTIVE : PodUi.SECONDARY, Paint.Align.CENTER, false);
            int qualityColor = guide.ready() ? PodUi.SUCCESS
                    : guide.status() == CompassCalibrationFeedback.Status.INTERFERENCE ? PodUi.ERROR
                    : guide.status() == CompassCalibrationFeedback.Status.WAITING
                            || guide.status() == CompassCalibrationFeedback.Status.UNAVAILABLE
                            || guide.status() == CompassCalibrationFeedback.Status.UNKNOWN
                            ? PodUi.SECONDARY : PodUi.WARNING;
            text(canvas, guide.title(), 208f, 265f, 14f, qualityColor,
                    Paint.Align.CENTER, true);
            text(canvas, guide.detail(), 208f, 285f, 11f,
                    PodUi.SECONDARY, Paint.Align.CENTER, false);
            pill(canvas, new RectF(132f, 310f, 284f, 346f), PodWidgetControlPalette.FILL, PodWidgetControlPalette.BORDER, false);
            text(canvas, "Back to compass", 208f, 333f, 13f, PodUi.CYAN, Paint.Align.CENTER, true);
            text(canvas, "Sensor rating · not guaranteed accuracy", 208f, 369f, 11f,
                    PodUi.SECONDARY, Paint.Align.CENTER, false);
        }

        private static final float SIDE_POSITIVE_ROTATION = 90f;

        private void drawBubbleLevel(Canvas canvas) {
            drawUtilityBack(canvas);
            text(canvas, "Bubble Level", 208f, WidgetPages.TITLE_BASELINE, WidgetPages.TITLE_SIZE, PodUi.TEXT,
                    Paint.Align.CENTER, true);
            int geometry = deckState.levelGeometry;
            if(geometry==LevelReadoutOrientation.SIDE_POSITIVE){
                // Orientation only: gravity cannot identify contact with a wall.
                // Turned like this side's tilt readout, so it reads level while the Pod lies on it.
                canvas.save();
                canvas.rotate(SIDE_POSITIVE_ROTATION,208f,212f);
                stroke.setShader(null);
                stroke.setStyle(Paint.Style.STROKE);
                stroke.setStrokeWidth(3f);
                Paint.Join previousJoin=stroke.getStrokeJoin();
                Paint.Cap previousCap=stroke.getStrokeCap();
                stroke.setStrokeJoin(Paint.Join.ROUND);
                stroke.setStrokeCap(Paint.Cap.ROUND);
                stroke.setColor(PodUi.WARNING);
                Path warning=new Path();
                warning.moveTo(208f,134f);warning.lineTo(185f,173f);
                warning.lineTo(231f,173f);warning.close();
                canvas.drawPath(warning,stroke);
                canvas.drawLine(208f,147f,208f,157f,stroke);
                stroke.setStrokeJoin(previousJoin);stroke.setStrokeCap(previousCap);
                paint.setShader(null);paint.setStyle(Paint.Style.FILL);paint.setColor(PodUi.WARNING);
                canvas.drawCircle(208f,165f,1.8f,paint);
                text(canvas,LevelReadings.VOLUME_SIDE_WARNING,208f,207f,15f,PodUi.WARNING,Paint.Align.CENTER,true);
                text(canvas,"Use the opposite side",208f,239f,14f,PodUi.TEXT,Paint.Align.CENTER,false);
                text(canvas,"for leveling.",208f,259f,14f,PodUi.TEXT,Paint.Align.CENTER,false);
                text(canvas,"Buttons can affect readings.",208f,290f,12f,PodUi.SECONDARY,Paint.Align.CENTER,false);
                canvas.restore();
                return;
            }
            if (geometry == LevelReadoutOrientation.TILTED
                    || !Float.isFinite(deckState.pitch) || !Float.isFinite(deckState.roll)) {
                text(canvas, deckState.levelStatus, 208f, 192f, 14f,
                        PodUi.SECONDARY, Paint.Align.CENTER, true);
                text(canvas, geometry == LevelReadoutOrientation.TILTED
                                ? "Align Pod, then hold still" : "Keep Pod still while readings arrive", 208f, 220f, 11f,
                        PodUi.SECONDARY, Paint.Align.CENTER, false);
                return;
            }
            boolean stable = deckState.levelStability >= 100f;
            boolean edge = LevelReadoutOrientation.side(geometry);
            boolean upright = LevelReadoutOrientation.upright(geometry);
            boolean placementReminder=upright&&deckState.levelPlacementReminder&&!deckState.levelCalibrating;
            boolean level = LevelReadings.isLevel(deckState.pitch,deckState.roll,
                    stable,deckState.levelCalibrating,geometry);
            // Positive-side rests on the opposite edge, so its rotated text mirrors.
            float sideRotation = geometry == LevelReadoutOrientation.SIDE_POSITIVE ? SIDE_POSITIVE_ROTATION : -90f;
            text(canvas, placementReminder?LevelPlacementReminder.MESSAGE
                            :(edge ? "Side · " : upright ? "Upright · " : "Flat · ")
                            + (upright && stable && !deckState.levelCalibrating && !level
                            ? "Adjust" : deckState.levelStatus), 208f, 99f, placementReminder?13f:11f,
                    placementReminder?PodUi.TEXT:stable && !deckState.levelCalibrating && (!upright || level)
                            ? PodUi.SUCCESS : PodUi.SECONDARY,
                    Paint.Align.CENTER, !placementReminder);
            // The circular instrument carries both axes. The vertical vial is kept as
            // a fast Y-axis reference, while the lower band is reserved for calibration.
            float cx = 216f;
            float cy = 192f;
            float radius = 78f;
            // Android's gravity X points downhill, while a physical bubble moves uphill.
            // Convert the sensor axes into screen/bubble axes once, then use the same
            // normalized position for the circular instrument and vertical vial.
            float xAngle = -deckState.roll;
            float yAngle = deckState.pitch;
            float normalizedX = clamp(xAngle / 12f, -1f, 1f);
            float normalizedY = clamp(yAngle / 12f, -1f, 1f);
            // Whole-dial green comes only from the model's combined tolerance.
            paint.setShader(new RadialGradient(cx - 18f, cy - 24f, radius * 1.25f,
                    new int[]{Color.rgb(201, 255, 48), Color.rgb(114, 188, 16),
                            Color.rgb(34, 70, 17)},
                    new float[]{0f, .62f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, radius, paint);
            paint.setShader(null);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setColor(Color.rgb(17, 28, 22));
            stroke.setStrokeWidth(7f);
            canvas.drawCircle(cx, cy, radius, stroke);
            stroke.setColor(Color.argb(145, 10, 24, 12));
            stroke.setStrokeWidth(1.5f);
            canvas.drawLine(cx - radius + 8f, cy, cx + radius - 8f, cy, stroke);
            canvas.drawLine(cx, cy - radius + 8f, cx, cy + radius - 8f, stroke);
            canvas.drawCircle(cx, cy, 19f, stroke);

            float centerBubbleRadius = 17f;
            float centerTravel = radius - centerBubbleRadius - 7f;
            // Bound the two-axis displacement radially, preserving the tilt direction.
            float bubbleX = edge ? 0f : xAngle / 12f;
            float bubbleY = yAngle / 12f;
            float displacement = Math.max(1f, (float) Math.hypot(bubbleX, bubbleY));
            drawLevelBubble(canvas, cx + bubbleX / displacement * centerTravel,
                    cy + bubbleY / displacement * centerTravel, centerBubbleRadius, level);

            RectF vertical = new RectF(40f, 115f, 86f, 270f);
            drawLevelVial(canvas, vertical, true);
            float verticalBubbleRadius = 15f;
            float verticalTravel = vertical.height() / 2f - verticalBubbleRadius - 6f;
            drawLevelBubble(canvas, vertical.centerX(),
                    vertical.centerY() + normalizedY * verticalTravel,
                    verticalBubbleRadius, stable && !deckState.levelCalibrating && Math.abs(yAngle) <= .5f);

            // Flat use keeps X/Y. On the smooth side, show only longitudinal tilt;
            // the inactive near90-degree face attitude is not a level requirement.
            int xValueColor = !edge && stable && !deckState.levelCalibrating
                    && Math.abs(xAngle) <= .5f && (!upright || level) ? PodUi.SUCCESS : PodUi.TEXT;
            int yValueColor = stable && !deckState.levelCalibrating
                    && Math.abs(yAngle) <= .5f && (!upright || level) ? PodUi.SUCCESS : PodUi.TEXT;
            // Presentation only: values that display as zero must not carry a minus sign.
            float shownX = Math.abs(xAngle) < .05f ? 0f : xAngle;
            float shownY = Math.abs(yAngle) < .05f ? 0f : yAngle;
            if (edge) {
                canvas.save();
                canvas.rotate(sideRotation, 338f, 192f);
                String value = String.format(Locale.getDefault(), "%+.1f°", shownY);
                String label = "Side tilt ";
                float total = textWidth(label + value, 17f, true);
                // Preserve the existing readable band, including relative ±180°.
                float textSize = 17f * Math.min(1f, 184f / total);
                float left = 338f - textWidth(label + value, textSize, true) / 2f;
                float baseline = centeredTextBaseline(label + value, 192f, textSize, true);
                text(canvas, "Side tilt", left, baseline, textSize,
                        PodUi.SECONDARY, Paint.Align.LEFT, true);
                text(canvas, value, left + textWidth(label, textSize, true), baseline, textSize,
                        yValueColor, Paint.Align.LEFT, true);
                canvas.restore();
            } else {
                text(canvas, upright ? "Lean" : "X", 338f, 164f, 14f, PodUi.SECONDARY,
                        Paint.Align.CENTER, true);
                text(canvas, String.format(Locale.getDefault(), "%+.1f°", shownX),
                        338f, 187f, 17f, xValueColor, Paint.Align.CENTER, true);
                text(canvas, upright ? "Depth" : "Y", 338f, 217f, 14f, PodUi.SECONDARY,
                        Paint.Align.CENTER, true);
                text(canvas, String.format(Locale.getDefault(), "%+.1f°", shownY),
                        338f, 240f, 17f, yValueColor, Paint.Align.CENTER, true);
            }

            RectF calibrate = new RectF(92f, 301f, 324f, 337f);
            pill(canvas, calibrate, deckState.levelCalibrating
                            ? PodWidgetControlPalette.tint(Color.rgb(51, 49, 38),PodWidgetControlPalette.SEMANTIC_ALPHA)
                            : deckState.levelRelative
                            ? PodWidgetControlPalette.tint(Color.rgb(42, 57, 48),PodWidgetControlPalette.SEMANTIC_ALPHA)
                            : PodWidgetControlPalette.FILL,
                    deckState.levelCalibrating ? PodUi.WARNING
                            : deckState.levelRelative ? PodUi.SUCCESS : PodUi.CYAN, false);
            text(canvas, deckState.levelCalibrating ? "HOLD STILL…"
                            : deckState.levelRelative ? "RESET ZERO" : "SET RELATIVE ZERO",
                    calibrate.centerX(), calibrate.centerY() + 4f, 11f,
                    deckState.levelCalibrating ? PodUi.WARNING
                            : deckState.levelRelative ? PodUi.SUCCESS : PodUi.CYAN,
                    Paint.Align.CENTER, true);
            String levelHint = deckState.levelCalibrating
                    ? "SETTING ZERO · KEEP POD STILL"
                    : deckState.levelRelative
                    ? "Relative to your zero"
                    : edge ? (level ? "Pod's side is level." : "Tilt Pod's side to level")
                    : upright ? (level ? "Pod is upright." : "Tilt Pod to upright")
                    : (level ? "Pod is level." : "Tilt Pod to level");
            if (edge) {
                // Use the clear band between the vial and dial, without moving
                // the zero button or changing the established readout orientation.
                float hintCenterX = (vertical.right + cx - radius) / 2f;
                int hintColor = level ? PodUi.SUCCESS : PodUi.SECONDARY;
                canvas.save();
                canvas.rotate(sideRotation, hintCenterX, cy);
                if (deckState.levelCalibrating) {
                    text(canvas, "Setting zero", hintCenterX,
                            centeredTextBaseline("Setting zero", cy - 8f, 11f, false),
                            11f, hintColor, Paint.Align.CENTER, false);
                    text(canvas, "Keep Pod still", hintCenterX,
                            centeredTextBaseline("Keep Pod still", cy + 8f, 11f, false),
                            11f, hintColor, Paint.Align.CENTER, false);
                } else {
                    text(canvas, levelHint, hintCenterX,
                            centeredTextBaseline(levelHint, cy, 11f, false),
                            11f, hintColor, Paint.Align.CENTER, false);
                }
                canvas.restore();
            } else {
                text(canvas, levelHint,
                        208f, upright ? centeredTextBaseline(levelHint,285.5f,13f,false) : 286f,
                        upright ? 13f : 11f, level ? PodUi.SUCCESS : upright ? PodUi.TEXT : PodUi.SECONDARY,
                        Paint.Align.CENTER, false);
            }
        }

        private void drawCompassCardinal(Canvas canvas, String value, float cx, float cy,
                int direction, int color) {
            float labelX = CompassDial.x(direction*90f, deckState.heading, CompassDial.LABEL_RADIUS);
            float labelY = CompassDial.y(direction*90f, deckState.heading, CompassDial.LABEL_RADIUS);
            if (bitmapText != null) {
                RectF bounds = bitmapText.bounds(value, 12f, true);
                float x = labelX - bounds.centerX();
                float y = labelY - bounds.centerY();
                text(canvas, value, x, y, 12f, color, Paint.Align.LEFT, true);
                return;
            }
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            paint.setTextSize(12f);
            paint.setTypeface(boldTypeface);
            paint.setTextAlign(Paint.Align.LEFT);
            Rect bounds = new Rect();
            paint.getTextBounds(value, 0, value.length(), bounds);
            float x = labelX - (bounds.left + bounds.right) / 2f;
            float y = labelY - (bounds.top + bounds.bottom) / 2f;
            canvas.drawText(value, x, y, paint);
        }

        private void drawSoundMeter(Canvas canvas) {
            drawUtilityBack(canvas);
            text(canvas, "Sound Meter", 208f, WidgetPages.TITLE_BASELINE, WidgetPages.TITLE_SIZE, PodUi.TEXT,
                    Paint.Align.CENTER, true);
            if (!deckState.microphonePermission) {
                text(canvas, "MICROPHONE ACCESS REQUIRED", 208f, 185f, 14f,
                        PodUi.WARNING, Paint.Align.CENTER, true);
                text(canvas, "Enable it in Toolkit > Permissions", 208f, 215f, 12f,
                        PodUi.SECONDARY, Paint.Align.CENTER, false);
                roundButton(canvas, new RectF(130f, 248f, 286f, 290f),
                        "FIX ACCESS", true);
                text(canvas, "Accuracy is not guaranteed.", 208f, 329f, 11f,
                        PodUi.ERROR, Paint.Align.CENTER, true);
                return;
            }
            if (Float.isNaN(deckState.soundDb)) {
                String message;
                String detail;
                if (deckState.soundUnavailableReason
                        == SoundMeter.UNAVAILABLE_EXTERNAL_SESSION) {
                    message = "AVAILABLE ON POD SCREEN ONLY";
                    detail = "Disconnect external display or Miracast";
                } else if (deckState.soundUnavailableReason
                        == SoundMeter.UNAVAILABLE_BUILT_IN_MIC) {
                    message = "POD MICROPHONE UNAVAILABLE";
                    detail = "No built-in microphone was reported";
                } else if (deckState.soundUnavailableReason
                        == SoundMeter.UNAVAILABLE_WRONG_ROUTE) {
                    message = "POD MICROPHONE NOT SELECTED";
                    detail = "External microphones are not used";
                } else if (deckState.soundUnavailableReason != 0) {
                    message = "POD MICROPHONE UNAVAILABLE";
                    detail = "Close and reopen Sound Meter to retry";
                } else if (deckState.soundStatus == SoundMeter.STATUS_NO_SIGNAL) {
                    message = "No usable microphone signal";
                    detail = "Waiting for live Pod audio";
                } else if (deckState.soundStatus == SoundMeter.STATUS_OVERLOAD) {
                    message = "Microphone overloaded";
                    detail = "Reading unavailable · reduce sound level";
                } else {
                    message = "Checking Pod microphone…";
                    detail = "";
                }
                text(canvas, message, 208f, 198f, 13f,
                        deckState.soundUnavailableReason == 0
                                && deckState.soundStatus != SoundMeter.STATUS_NO_SIGNAL
                                && deckState.soundStatus != SoundMeter.STATUS_OVERLOAD
                                ? PodUi.SECONDARY : PodUi.WARNING,
                        Paint.Align.CENTER, true);
                if (!detail.isEmpty()) text(canvas, detail, 208f, 224f, 11f,
                        PodUi.SECONDARY, Paint.Align.CENTER, false);
                return;
            }
            float fraction = clamp((deckState.soundDb - 30f) / 90f, 0f, 1f);
            // Band and colour follow the number shown, so 59.6 reads 60 and "60–69".
            float shownDb = Math.round(deckState.soundDb);
            String comparison = soundComparison(shownDb);
            int comparisonColor = shownDb < 70f ? PodUi.SUCCESS
                    : shownDb < 85f ? PodUi.WARNING : PodUi.ERROR;
            text(canvas, comparison, 208f, 105f, 11f, comparisonColor,
                    Paint.Align.CENTER, true);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(14f);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setColor(Color.rgb(45, 52, 59));
            RectF gauge = new RectF(91f, 119f, 325f, 353f);
            canvas.drawArc(gauge, 145f, 250f, false, stroke);
            stroke.setColor(comparisonColor);
            canvas.drawArc(gauge, 145f, 250f * fraction, false, stroke);
            // One decimal, the tenths smaller (easier to match a reference meter's reading).
            String[] parts = SoundReadingText.parts(deckState.soundDb);
            float wholeWidth = textWidth(parts[0], 61f, true), tenthsWidth = textWidth(parts[1], 34f, true);
            float readingLeft = 208f - (wholeWidth + tenthsWidth) / 2f;
            text(canvas, parts[0], readingLeft, 225f, 61f, comparisonColor, Paint.Align.LEFT, true);
            text(canvas, parts[1], readingLeft + wholeWidth, 225f, 34f, comparisonColor, Paint.Align.LEFT, true);
            boolean overRange = deckState.soundOverRange && !deckState.meterPaused;
            text(canvas, deckState.meterPaused
                            ? "PAUSED · Tap to resume"
                            : overRange ? "Over range · may read low"
                            : deckState.soundStatus == SoundMeter.STATUS_FEEDBACK_SUPPRESSED
                            ? "Feedback · reading held briefly"
                            : "Estimated " + SoundWeighting.unit(deckState.soundWeighting) + " · tap to pause",
                    208f, 251f, 12f,
                    deckState.meterPaused || overRange ? PodUi.WARNING : PodUi.SECONDARY,
                    Paint.Align.CENTER, overRange);
            text(canvas, "MIN " + soundRangeValue(deckState.soundMinimumDb)
                            + "     MAX " + soundRangeValue(deckState.soundMaximumDb),
                    208f, 286f, 12f, PodUi.TEXT, Paint.Align.CENTER, true);
            fittedButton(canvas, new RectF(SOUND_RESET_LEFT, SOUND_BUTTON_TOP,
                    SOUND_RESET_RIGHT, SOUND_BUTTON_BOTTOM), "RESET RANGE");
            // The right button switches the weighting (one measurement input now, Raw first).
            fittedButton(canvas, new RectF(SOUND_INPUT_LEFT, SOUND_BUTTON_TOP,
                    SOUND_INPUT_RIGHT, SOUND_BUTTON_BOTTOM),
                    "WEIGHTING: " + SoundWeighting.label(deckState.soundWeighting));
            // The Widget Deck settings gear (icon only, like the Bluetooth page) opens Meter Settings.
            WidgetNavigationGlyphs.drawSettingsGear(canvas, stroke, SoundMeterLayout.GEAR_X,
                    SoundMeterLayout.GEAR_Y, Color.rgb(188, 201, 212), SoundMeterLayout.GEAR_SIZE);
        }

        /** Meter Settings: response (Slow / Fast), then match a reference meter with − / + (saved at once). */
        private void drawSoundSettings(Canvas canvas) {
            drawUtilityBack(canvas);
            text(canvas, SoundMeterLayout.SETTINGS_TITLE, 208f, WidgetPages.TITLE_BASELINE, WidgetPages.TITLE_SIZE,
                    PodUi.TEXT, Paint.Align.CENTER, true);
            // Two choices side by side: RESPONSE (Slow / Fast) and HIGH PITCH (Auto / Off).
            float responseCenter = (SoundMeterLayout.SOUND_RESPONSE_LEFT + SoundMeterLayout.SOUND_RESPONSE_RIGHT) / 2f,
                    pitchCenter = (SoundMeterLayout.PITCH_LEFT + SoundMeterLayout.PITCH_RIGHT) / 2f;
            text(canvas, SoundMeterLayout.RESPONSE_CAPTION, responseCenter, SoundMeterLayout.CHOICE_CAPTION_BASELINE, 11f,
                    PodUi.SECONDARY, Paint.Align.CENTER, true);
            text(canvas, SoundMeterLayout.PITCH_CAPTION, pitchCenter, SoundMeterLayout.CHOICE_CAPTION_BASELINE, 11f,
                    PodUi.SECONDARY, Paint.Align.CENTER, true);
            segmented(canvas, SoundMeterLayout.SOUND_RESPONSE_LEFT, SoundMeterLayout.SOUND_RESPONSE_RIGHT,
                    new String[]{"SLOW", "FAST"}, deckState.soundResponse == SoundResponse.FAST ? 1 : 0, 13f);
            segmented(canvas, SoundMeterLayout.PITCH_LEFT, SoundMeterLayout.PITCH_RIGHT,
                    new String[]{"AUTO", "OFF"}, deckState.soundHighPitch ? 0 : 1, 13f);
            text(canvas, SoundMeterLayout.responseHint(deckState.soundResponse), 208f,
                    SoundMeterLayout.SOUND_HINT_BASELINE, 11f, PodUi.SECONDARY, Paint.Align.CENTER, false);
            text(canvas, SoundMeterLayout.PITCH_NOTE, 208f,
                    SoundMeterLayout.PITCH_NOTE_BASELINE, 11f, PodUi.SECONDARY, Paint.Align.CENTER, false);

            text(canvas, SoundMeterLayout.MATCH_CAPTION, 208f, SoundMeterLayout.SOUND_MATCH_CAPTION_BASELINE, 11f,
                    PodUi.SECONDARY, Paint.Align.CENTER, true);
            boolean calibratable = Float.isFinite(deckState.soundCalibration);
            int offset = calibratable ? Math.round(deckState.soundCalibration) : 0;
            stepButton(canvas, SoundMeterLayout.MINUS_X, false,
                    calibratable && offset > SoundMeterLayout.OFFSET_MIN);
            stepButton(canvas, SoundMeterLayout.PLUS_X, true,
                    calibratable && offset < SoundMeterLayout.OFFSET_MAX);
            // − and + change the calibration, so the calibration sits between them; the reading is underneath.
            text(canvas, calibratable ? SoundMeterLayout.offsetValue(deckState.soundCalibration) : "—", 208f,
                    SoundMeterLayout.OFFSET_VALUE_BASELINE, SoundMeterLayout.OFFSET_VALUE_SIZE,
                    calibratable ? PodUi.TEXT : PodUi.SECONDARY, Paint.Align.CENTER, true);
            float average = deckState.soundAverageDb;
            boolean reading = calibratable && Float.isFinite(average) && !deckState.meterPaused;
            text(canvas, reading ? SoundMeterLayout.readingLine(average, deckState.soundWeighting)
                            : "Waiting for a steady reading",
                    208f, SoundMeterLayout.READING_LINE_BASELINE, reading ? SoundMeterLayout.READING_LINE_SIZE : 11f,
                    reading ? PodUi.TEXT : PodUi.SECONDARY, Paint.Align.CENTER, reading);
            boolean overRange = deckState.soundOverRange && !deckState.meterPaused; // Clipped readings left out
            text(canvas, overRange ? SoundMeterLayout.OVER_RANGE_NOTE : SoundMeterLayout.AVERAGE_NOTE, 208f,
                    SoundMeterLayout.AVERAGE_NOTE_BASELINE, 11f, overRange ? PodUi.WARNING : PodUi.SECONDARY,
                    Paint.Align.CENTER, false);
            RectF reset = new RectF(SoundMeterLayout.RESET_CAL_LEFT, SoundMeterLayout.RESET_CAL_TOP,
                    SoundMeterLayout.RESET_CAL_RIGHT, SoundMeterLayout.RESET_CAL_BOTTOM);
            boolean resettable = calibratable && offset != 0;
            pill(canvas, reset, resettable ? PodWidgetControlPalette.FILL : PodWidgetControlPalette.DISABLED_FILL,
                    resettable ? PodWidgetControlPalette.BORDER : PodWidgetControlPalette.DISABLED_BORDER, true);
            text(canvas, SoundMeterLayout.RESET_CAL_LABEL, reset.centerX(), reset.centerY() + 12f * .46f, 12f,
                    resettable ? PodUi.CYAN : PodUi.SECONDARY, Paint.Align.CENTER, true);
            text(canvas, SoundMeterLayout.GUIDE, 208f, SoundMeterLayout.GUIDE_BASELINE, 11f,
                    PodUi.SECONDARY, Paint.Align.CENTER, false);
            text(canvas, SoundMeterLayout.QUIET_NOTE, 208f, SoundMeterLayout.QUIET_NOTE_BASELINE, 11f,
                    PodUi.SECONDARY, Paint.Align.CENTER, false);
        }

        /** Magnetometer Settings: response (Slow / Fast), then the alert threshold with − / + (saved at once). */
        private void drawMagnetSettings(Canvas canvas) {
            drawUtilityBack(canvas);
            text(canvas, MagnetLayout.SETTINGS_TITLE, 208f, WidgetPages.TITLE_BASELINE, WidgetPages.TITLE_SIZE,
                    PodUi.TEXT, Paint.Align.CENTER, true);
            text(canvas, MagnetLayout.RESPONSE_CAPTION, 208f, SoundMeterLayout.CHOICE_CAPTION_BASELINE, 11f,
                    PodUi.SECONDARY, Paint.Align.CENTER, true);
            segmented(canvas, SoundMeterLayout.RESPONSE_LEFT, SoundMeterLayout.RESPONSE_RIGHT,
                    new String[]{"SLOW", "FAST"}, deckState.magnetResponse == SoundResponse.FAST ? 1 : 0, 13f);
            text(canvas, MagnetLayout.responseHint(deckState.magnetResponse), 208f,
                    SoundMeterLayout.RESPONSE_HINT_BASELINE, 11f, PodUi.SECONDARY, Paint.Align.CENTER, false);

            text(canvas, MagnetLayout.ALERT_CAPTION, 208f, SoundMeterLayout.MATCH_CAPTION_BASELINE, 11f,
                    PodUi.SECONDARY, Paint.Align.CENTER, true);
            int alert = MagnetLayout.sanitizeAlert(deckState.magnetAlert);
            stepButton(canvas, SoundMeterLayout.MINUS_X, false, alert != MagnetLayout.ALERT_OFF);
            stepButton(canvas, SoundMeterLayout.PLUS_X, true, alert < MagnetLayout.ALERT_MAX);
            text(canvas, MagnetLayout.alertValue(alert), 208f, SoundMeterLayout.OFFSET_VALUE_BASELINE,
                    alert == MagnetLayout.ALERT_OFF ? 24f : SoundMeterLayout.OFFSET_VALUE_SIZE,
                    alert == MagnetLayout.ALERT_OFF ? PodUi.SECONDARY : PodUi.TEXT, Paint.Align.CENTER, true);
            boolean live = Float.isFinite(deckState.magneticStrength) && !deckState.meterPaused;
            text(canvas, live ? MagnetLayout.changeLine(deckState.magneticStrength, deckState.magnetReference,
                            deckState.magnetBaselineSet) : "Waiting for a fresh reading",
                    208f, SoundMeterLayout.READING_LINE_BASELINE, live ? SoundMeterLayout.READING_LINE_SIZE : 11f,
                    live ? PodUi.TEXT : PodUi.SECONDARY, Paint.Align.CENTER, live);
            text(canvas, deckState.magnetBaselineSet ? "Measured from your baseline" : MagnetLayout.GUIDE, 208f,
                    SoundMeterLayout.AVERAGE_NOTE_BASELINE, 11f, PodUi.SECONDARY, Paint.Align.CENTER, false);
            RectF reset = new RectF(SoundMeterLayout.RESET_CAL_LEFT, SoundMeterLayout.RESET_CAL_TOP,
                    SoundMeterLayout.RESET_CAL_RIGHT, SoundMeterLayout.RESET_CAL_BOTTOM);
            boolean resettable = alert != MagnetLayout.ALERT_DEFAULT
                    || SoundResponse.sanitize(deckState.magnetResponse) != MagnetLayout.RESPONSE_DEFAULT;
            pill(canvas, reset, resettable ? PodWidgetControlPalette.FILL : PodWidgetControlPalette.DISABLED_FILL,
                    resettable ? PodWidgetControlPalette.BORDER : PodWidgetControlPalette.DISABLED_BORDER, true);
            float labelSize = 12f;
            while (labelSize > 10f && textWidth(MagnetLayout.DEFAULTS_LABEL, labelSize, true) > reset.width() - 16f) labelSize -= .5f;
            text(canvas, MagnetLayout.DEFAULTS_LABEL, reset.centerX(), reset.centerY() + labelSize * .46f, labelSize,
                    resettable ? PodUi.CYAN : PodUi.SECONDARY, Paint.Align.CENTER, true);
            text(canvas, "Vibrates once, again after it settles back", 208f, SoundMeterLayout.GUIDE_BASELINE, 11f,
                    PodUi.SECONDARY, Paint.Align.CENTER, false);
            text(canvas, MagnetLayout.DEFAULTS_NOTE, 208f, SoundMeterLayout.QUIET_NOTE_BASELINE, 11f,
                    PodUi.SECONDARY, Paint.Align.CENTER, false);
        }

        /** A pill split into equal cells; the chosen cell gets the selected fill. */
        private void segmented(Canvas canvas, float left, float right, String[] labels, int selected, float size) {
            float top = SoundMeterLayout.CHOICE_TOP, bottom = SoundMeterLayout.CHOICE_BOTTOM;
            pill(canvas, new RectF(left, top, right, bottom), PodWidgetControlPalette.FILL,
                    PodWidgetControlPalette.BORDER, false);
            float cell = (right - left) / labels.length;
            for (int i = 0; i < labels.length; i++) {
                float cellLeft = left + i * cell;
                if (i == selected) {
                    pill(canvas, new RectF(cellLeft + 2f, top + 2f, cellLeft + cell - 2f, bottom - 2f),
                            PodWidgetControlPalette.SELECTED_FILL, PodWidgetControlPalette.SELECTED_BORDER, false);
                }
                text(canvas, labels[i], cellLeft + cell / 2f, (top + bottom) / 2f + size * .46f, size,
                        i == selected ? PodUi.TEXT : PodUi.SECONDARY, Paint.Align.CENTER, true);
            }
        }

        /** Round − / + calibration step. */
        private void stepButton(Canvas canvas, float x, boolean plus, boolean enabled) {
            float r = SoundMeterLayout.STEP_RADIUS, y = SoundMeterLayout.STEP_Y;
            pill(canvas, new RectF(x - r, y - r, x + r, y + r),
                    enabled ? PodWidgetControlPalette.FILL : PodWidgetControlPalette.DISABLED_FILL,
                    enabled ? PodWidgetControlPalette.BORDER : PodWidgetControlPalette.DISABLED_BORDER, true);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(3f);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setColor(enabled ? PodUi.CYAN : PodUi.SECONDARY);
            canvas.drawLine(x - 9f, y, x + 9f, y, stroke);
            if (plus) canvas.drawLine(x, y - 9f, x, y + 9f, stroke);
        }

        /** Same pill as roundButton, with the label shrunk to fit the narrower half-width buttons. */
        private void fittedButton(Canvas canvas, RectF bounds, String label) {
            pill(canvas, bounds, PodWidgetControlPalette.FILL, PodWidgetControlPalette.BORDER, true);
            float size = 13f;
            while (size > 10f && textWidth(label, size, true) > bounds.width() - 18f) size -= .5f;
            text(canvas, label, bounds.centerX(), bounds.centerY() + size * .46f, size,
                    PodUi.CYAN, Paint.Align.CENTER, true);
        }

        // Below the gauge arc (its ends used to sit inside these buttons), gear between them (SoundMeterLayout).
        static final float SOUND_BUTTON_TOP = SoundMeterLayout.BUTTON_TOP, SOUND_BUTTON_BOTTOM = SoundMeterLayout.BUTTON_BOTTOM;
        static final float SOUND_RESET_LEFT = SoundMeterLayout.RESET_LEFT, SOUND_RESET_RIGHT = SoundMeterLayout.RESET_RIGHT;
        static final float SOUND_INPUT_LEFT = SoundMeterLayout.WEIGHTING_LEFT, SOUND_INPUT_RIGHT = SoundMeterLayout.WEIGHTING_RIGHT;

        private static String soundRangeValue(float db) {
            return Float.isFinite(db) ? String.format(Locale.getDefault(), "%.0f", db) : "—";
        }

        private static String soundComparison(float db) {
            if (db < 30f) return "<30 dB · VERY QUIET ROOM";
            if (db < 40f) return "30–39 dB · QUIET ROOM";
            if (db < 50f) return "40–49 dB · LIBRARY";
            if (db < 60f) return "50–59 dB · QUIET CONVERSATION";
            if (db < 70f) return "60–69 dB · CONVERSATION";
            if (db < 80f) return "70–79 dB · VACUUM CLEANER";
            if (db < 90f) return "80–89 dB · HEAVY TRAFFIC";
            if (db < 105f) return "90–104 dB · POWER TOOL";
            return "105+ dB · AIRCRAFT ENGINE";
        }

        private void drawMagnetMeter(Canvas canvas) {
            drawUtilityBack(canvas);
            text(canvas, "Magnetometer", 208f, WidgetPages.TITLE_BASELINE, WidgetPages.TITLE_SIZE, PodUi.TEXT,
                    Paint.Align.CENTER, true);
            if (Float.isNaN(deckState.magneticStrength)) {
                text(canvas, deckState.magneticStatus, 208f, 198f, 14f,
                        PodUi.SECONDARY, Paint.Align.CENTER, true);
                text(canvas, "Waiting for a fresh sensor reading", 208f, 225f, 11f,
                        PodUi.SECONDARY, Paint.Align.CENTER, false);
                return;
            }
            float strength = deckState.magneticStrength;
            float fraction = clamp(strength / 200f, 0f, 1f);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(13f);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setColor(Color.rgb(45, 52, 59));
            RectF gauge = new RectF(92f, 120f, 324f, 352f);
            canvas.drawArc(gauge, 145f, 250f, false, stroke);
            int fieldColor = strength < 80f ? PodUi.SUCCESS
                    : strength < 140f ? PodUi.WARNING : PodUi.ERROR;
            stroke.setColor(fieldColor);
            canvas.drawArc(gauge, 145f, 250f * fraction, false, stroke);
            String strengthText = String.format(Locale.getDefault(), "%.1f", strength);
            // Keep the cap-height digits at least 8px inside the arc's inner edge.
            float strengthSize = 58f * Math.min(1f,
                    138f / textWidth(strengthText, 58f, true));
            text(canvas, strengthText, 208f, 208f, strengthSize, fieldColor,
                    Paint.Align.CENTER, true);
            text(canvas, deckState.meterPaused
                            ? "PAUSED · tap to resume"
                            : "µT · tap to pause",
                    208f, 233f, 12f,
                    deckState.meterPaused ? PodUi.WARNING : PodUi.SECONDARY,
                    Paint.Align.CENTER, deckState.meterPaused);
            boolean hasBaseline = !Float.isNaN(deckState.magneticBaseline);
            // The change the alert measures: from the baseline, or from when the meter opened.
            boolean hasReference = Float.isFinite(deckState.magnetReference);
            String deltaText = hasBaseline
                    ? String.format(Locale.getDefault(), "Δ %+.1f µT from baseline",
                            strength - deckState.magneticBaseline)
                    : hasReference ? String.format(Locale.getDefault(), "Δ %+.1f µT since opened",
                            strength - deckState.magnetReference)
                    : "Set a baseline for relative change";
            text(canvas, deltaText, 208f, 254f, 11f,
                    hasBaseline ? PodUi.TEXT : PodUi.SECONDARY,
                    Paint.Align.CENTER, hasBaseline);
            text(canvas, String.format(Locale.getDefault(),
                            "X %+.1f   Y %+.1f   Z %+.1f µT",
                            deckState.magneticX, deckState.magneticY,
                            deckState.magneticZ),
                    208f, 274f, 10.5f, PodUi.SECONDARY, Paint.Align.CENTER, false);
            String fieldStatus = strength >= 140f ? "Strong magnetic field"
                    : strength >= 80f ? "Elevated magnetic field"
                    : "Ambient field · " + accuracyLabel(deckState.magneticAccuracy);
            text(canvas, fieldStatus,
                    208f, 294f, 10.5f, fieldColor, Paint.Align.CENTER, true);
            // Sound Meter's button row: baseline left, settings gear in the middle, alert on/off right.
            fittedButton(canvas, new RectF(SOUND_RESET_LEFT, SOUND_BUTTON_TOP, SOUND_RESET_RIGHT, SOUND_BUTTON_BOTTOM),
                    hasBaseline ? "RESET BASELINE" : "SET BASELINE");
            fittedButton(canvas, new RectF(SOUND_INPUT_LEFT, SOUND_BUTTON_TOP, SOUND_INPUT_RIGHT, SOUND_BUTTON_BOTTOM),
                    MagnetLayout.alertButton(deckState.magnetAlert));
            WidgetNavigationGlyphs.drawSettingsGear(canvas, stroke, SoundMeterLayout.GEAR_X,
                    SoundMeterLayout.GEAR_Y, Color.rgb(188, 201, 212), SoundMeterLayout.GEAR_SIZE);
        }

        private void drawUtilityBack(Canvas canvas) {
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(3f);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            if(connectedBluetoothPad()){
                stroke.setColor(BluetoothMouseArtwork.CONNECTED_SHADE);
                WidgetNavigationGlyphs.drawBackChevron(canvas,stroke,95.65f,53.25f);
                stroke.setColor(BluetoothMouseArtwork.CONNECTED_INK);
                WidgetNavigationGlyphs.drawBackChevron(canvas,stroke,96f,54f);
                return;
            }
            stroke.setColor(PodUi.SECONDARY);
            // Mirror the close glyph's (320,54) position across the 416px screen.
            if(page==PAGE_SENSOR||page==PAGE_MEDIA||page==WidgetPages.TV_REMOTE||page==WidgetPages.BLUETOOTH_MOUSE||PodSettingsLayout.isChild(page)||page==AndroidWidgetStore.PAGE)
                WidgetNavigationGlyphs.drawBackChevron(canvas,stroke,96f,54f);
            else WidgetNavigationGlyphs.drawReturn(canvas, stroke, 96f, 54f);
        }

        private void drawLevelVial(Canvas canvas, RectF bounds, boolean vertical) {
            paint.setShader(new LinearGradient(bounds.left, bounds.top,
                    vertical ? bounds.left : bounds.right,
                    vertical ? bounds.bottom : bounds.top,
                    new int[]{Color.rgb(42, 89, 14), Color.rgb(192, 255, 33),
                            Color.rgb(51, 101, 16)},
                    null, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(bounds, 9f, 9f, paint);
            paint.setShader(null);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setColor(Color.rgb(15, 25, 21));
            stroke.setStrokeWidth(5f);
            canvas.drawRoundRect(bounds, 9f, 9f, stroke);
            stroke.setStrokeWidth(1.4f);
            stroke.setColor(Color.argb(160, 16, 40, 15));
            if (vertical) {
                canvas.drawLine(bounds.left + 5f, bounds.centerY() - 24f,
                        bounds.right - 5f, bounds.centerY() - 24f, stroke);
                canvas.drawLine(bounds.left + 5f, bounds.centerY() + 24f,
                        bounds.right - 5f, bounds.centerY() + 24f, stroke);
            } else {
                canvas.drawLine(bounds.centerX() - 27f, bounds.top + 4f,
                        bounds.centerX() - 27f, bounds.bottom - 4f, stroke);
                canvas.drawLine(bounds.centerX() + 27f, bounds.top + 4f,
                        bounds.centerX() + 27f, bounds.bottom - 4f, stroke);
            }
        }

        private void drawLevelBubble(Canvas canvas, float x, float y, float radius,
                boolean level) {
            paint.setShader(new RadialGradient(x - radius * .35f, y - radius * .45f,
                    radius * 1.35f,
                    new int[]{Color.WHITE, level ? Color.rgb(170, 255, 85)
                            : Color.rgb(214, 255, 77), Color.rgb(69, 125, 19)},
                    new float[]{0f, .24f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(x, y, radius, paint);
            paint.setShader(null);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(1.5f);
            stroke.setColor(Color.argb(185, 25, 62, 15));
            canvas.drawCircle(x, y, radius, stroke);
        }

        private boolean navigationVisible(){
            if(connectedBluetoothPad())return false;
            if(page==WidgetPages.WALLPAPER&&WallpaperStore.get(getContext()).menuOpen
                    &&WallpaperStore.get(getContext()).showsPhoto())return false;
            if(page==WidgetPages.DEBUGGING&&deckState.debugging.mode!=0)return false;
            if(page==WidgetPages.CAMERA&&PodCameraWidget.chromeHidden(deckState.camera.shape()))return false;
            return !(page==WidgetPages.SHORTCUTS&&shortcutUi.blocking())
                    && !(page==PAGE_HOME&&deckState.wifi.open)
                    && !(page==PAGE_MEDIA&&RemoteCastNotificationService.pickerOpen)
                    && !(page==AndroidWidgetStore.PAGE&&AndroidWidgetStore.get(getContext()).editMode!=0);
        }

        private boolean connectedBluetoothPad(){
            return page==WidgetPages.BLUETOOTH_MOUSE&&deckState.bluetooth.connectedPad;
        }

        private void drawPageNavigation(Canvas canvas) {
            int[] visiblePages = host.navigationPages(getContext());
            int position=SketchNavigation.positionOf(visiblePages,page);
            // A hidden page's setup preview has no position in the live deck.
            if(position>=0)WidgetNavigationGlyphs.drawDeckFooter(getContext(),canvas,paint,position,visiblePages.length);
        }

        private void cyclePage(int direction){
            if(page==WidgetPages.SHORTCUTS&&shortcutUi.blocking())return;
            int[] pages=host.navigationPages(getContext());
            if(pages.length<2)return;
            setPage(SketchNavigation.adjacentPage(pages,page,direction));
            HapticEngine.perform(getContext(),HapticEngine.TICK);
        }

        private boolean handleNavigationPointer(int action,float x,float y){
            if(action==MotionEvent.ACTION_DOWN){
                navigationContact.cancel();
                if(!navigationVisible()||!SketchNavigation.contains(x,y))return false;
                navigationContact.begin(x,y,page==PAGE_SKETCHPAD);
                navigationDownPages=host.navigationPages(getContext());
                removeCallbacks(mediaHoldAction);pressedMediaAction=-1;
            }
            if(!navigationContact.active)return false;
            if(action==MotionEvent.ACTION_MOVE)navigationContact.move(x,y);
            if(action==MotionEvent.ACTION_POINTER_DOWN||action==MotionEvent.ACTION_POINTER_UP)
                navigationContact.invalidate();
            if(action==MotionEvent.ACTION_CANCEL)navigationContact.cancel();
            if(action==MotionEvent.ACTION_UP){
                int[] current=host.navigationPages(getContext());
                int direction=navigationContact.finish(x,y,current.length,navigationVisible()
                        &&java.util.Arrays.equals(current,navigationDownPages));
                if(direction!=0)cyclePage(direction);
            }
            return true;
        }

        private void drawExit(Canvas canvas) {
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeWidth(3f);
            stroke.setColor(PodUi.SECONDARY);
            canvas.drawLine(314f, 48f, 326f, 60f, stroke);
            canvas.drawLine(326f, 48f, 314f, 60f, stroke);
        }

        private void triangle(Canvas canvas, float x1, float y1, float x2, float y2,
                float x3, float y3) {
            Path path = new Path();
            path.moveTo(x1, y1);
            path.lineTo(x2, y2);
            path.lineTo(x3, y3);
            path.close();
            canvas.drawPath(path, paint);
        }

        private void roundButton(Canvas canvas, RectF bounds, String label, boolean enabled) {
            pill(canvas, bounds, enabled ? PodWidgetControlPalette.FILL : PodWidgetControlPalette.DISABLED_FILL,
                    enabled ? PodWidgetControlPalette.BORDER : PodWidgetControlPalette.DISABLED_BORDER, true);
            text(canvas, label, bounds.centerX(), bounds.centerY() + 6f,
                    label.length() > 2 ? 13f : 25f,
                    !enabled ? PodUi.SECONDARY : label.startsWith("Remove") ? PodUi.ERROR : PodUi.CYAN,
                    Paint.Align.CENTER, true);
        }

        private void pill(Canvas canvas, RectF bounds, int fill, int border, boolean strong) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(fill);
            canvas.drawRoundRect(bounds, bounds.height() / 2f, bounds.height() / 2f, paint);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(strong ? 2f : 1f);
            stroke.setColor(border);
            canvas.drawRoundRect(bounds, bounds.height() / 2f, bounds.height() / 2f, stroke);
        }

        private String fitMediaRow(String value,float size,float width,boolean bold){
            if(value==null)return "";
            if(bitmapText!=null)return bitmapText.ellipsize(value,width,size,bold);
            if(textWidth(value,size,bold)<=width)return value;
            int end=value.length();
            while(end>0&&textWidth(value.substring(0,end)+"…",size,bold)>width)end=value.offsetByCodePoints(end,-1);
            return value.substring(0,end)+"…";
        }

        private float textWidth(String value, float size, boolean bold) {
            if (bitmapText != null) return bitmapText.width(value, size, bold);
            paint.setTextSize(size);
            paint.setTypeface(bold ? boldTypeface : regularTypeface);
            return paint.measureText(value == null ? "" : value);
        }

        private float centeredTextBaseline(String value, float center, float size, boolean bold) {
            if (bitmapText != null) return center - bitmapText.bounds(value, size, bold).centerY();
            paint.setTextSize(size);
            paint.setTypeface(bold ? boldTypeface : regularTypeface);
            paint.getFontMetrics(textMetrics);
            return center - (textMetrics.ascent + textMetrics.descent) / 2f;
        }

        /** Status percentages align by actual glyph ink, not font ascent/descent or a fixed baseline. */
        private float inkCenteredTextBaseline(String value,float center,float size,boolean bold) {
            if(bitmapText!=null)return center-bitmapText.bounds(value,size,bold).centerY();
            paint.setTextSize(size);paint.setTypeface(bold?boldTypeface:regularTypeface);
            Rect bounds=new Rect();paint.getTextBounds(value,0,value.length(),bounds);
            return center-(bounds.top+bounds.bottom)/2f;
        }

        private RectF textInkBounds(String value,float size,boolean bold) {
            if(bitmapText!=null)return bitmapText.bounds(value,size,bold);
            paint.setTextSize(size);paint.setTypeface(bold?boldTypeface:regularTypeface);
            // Pages share this Paint; a previous centred/right-aligned caption must not
            // change the origin used to measure the left-anchored status label.
            paint.setTextAlign(Paint.Align.LEFT);
            Path glyphs=new Path();paint.getTextPath(value,0,value.length(),0f,0f,glyphs);
            RectF bounds=new RectF();glyphs.computeBounds(bounds,true);
            return bounds;
        }

        private void drawStatusBadge(Canvas canvas,String value,float left,float top,RectF bounds) {
            if(bitmapText!=null){
                text(canvas,value,left-bounds.left,top-bounds.top,WifiSignalGeometry.LABEL_SIZE,PodUi.TEXT,Paint.Align.LEFT,true);
                return;
            }
            // Draw the measured lettering itself so both font paths share the status-row centre.
            paint.setShader(null);paint.setColorFilter(null);paint.setXfermode(null);
            paint.setStyle(Paint.Style.FILL);paint.setColor(PodUi.TEXT);
            paint.setTextSize(WifiSignalGeometry.LABEL_SIZE);paint.setTypeface(boldTypeface);
            paint.setTextAlign(Paint.Align.LEFT);
            Path glyphs=new Path();paint.getTextPath(value,0,value.length(),0f,0f,glyphs);
            int saved=canvas.save();canvas.translate(left-bounds.left,top-bounds.top);
            canvas.drawPath(glyphs,paint);canvas.restoreToCount(saved);
        }

        private void text(Canvas canvas, String value, float x, float y, float size,
                int color, Paint.Align align, boolean bold) {
            if (bitmapText != null) {
                bitmapText.draw(canvas, paint, value, x, y, size, color, align, bold);
                return;
            }
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            paint.setTextSize(size);
            paint.setTextAlign(align);
            paint.setTypeface(bold ? boldTypeface : regularTypeface);
            canvas.drawText(value == null ? "" : value, x, y, paint);
        }

        private static String cardinal(int heading) {
            String[] values = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
            return values[Math.round((heading % 360) / 45f) % values.length];
        }

        private static String accuracyLabel(int accuracy) {
            return switch (accuracy) {
                case SensorManager.SENSOR_STATUS_ACCURACY_HIGH -> "High accuracy";
                case SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM -> "Medium accuracy";
                case SensorManager.SENSOR_STATUS_ACCURACY_LOW -> "Calibrate compass";
                default -> "Move Pod to calibrate";
            };
        }

        private static int accuracyColor(int accuracy) {
            return accuracy >= SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM
                    ? PodUi.SUCCESS : PodUi.WARNING;
        }

        private static float clamp(float value, float min, float max) {
            return Math.max(min, Math.min(max, value));
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            float size = Math.min(getWidth(), getHeight());
            float offsetX = (getWidth() - size) / 2f;
            float offsetY = (getHeight() - size) / 2f;
            int bluetoothAction=event.getActionMasked();
            if(bluetoothAction==MotionEvent.ACTION_DOWN)bluetoothTouchOwned=false;
            if((page==WidgetPages.BLUETOOTH_MOUSE||bluetoothTouchOwned)
                    &&host.onBluetoothTouch(event,offsetX,offsetY,Math.max(1f,size)/416f))bluetoothTouchOwned=true;
            if(bluetoothTouchOwned){
                if(bluetoothAction==MotionEvent.ACTION_UP||bluetoothAction==MotionEvent.ACTION_CANCEL)bluetoothTouchOwned=false;
                return true;
            }
            // The controller owns the pad and its Back target. The remaining header and
            // thin circular edge have no hidden exit, toolbar or page-swipe actions.
            if(connectedBluetoothPad())return true;
            float x = (event.getX() - offsetX) * 416f / Math.max(1f, size);
            float y = (event.getY() - offsetY) * 416f / Math.max(1f, size);
            boolean cameraStop=page==WidgetPages.CAMERA && deckState.camera.live()
                    && deckState.camera.controls && PodCameraWidget.reserveStop(x,y);
            if(closeButton.pointer(event.getActionMasked(),x,y,hasCornerClose()&&!cameraStop,host::onExit))return true;
            if(timeToolRepeatPointer(UtilitiesAwakeControl.pointerAction(event.getActionMasked(),event.getPointerCount()),x,y))return true;
            boolean settingsChildBack=PodSettingsLayout.isChild(page)
                    &&(page!=WidgetPages.DEBUGGING||deckState.debugging.mode==0);
            int settingsPage=settingsChildBack||page==WidgetPages.POD_SETTINGS?page:-1;
            if(podSettingsPress.event(UtilitiesAwakeControl.pointerAction(event.getActionMasked(),event.getPointerCount()),
                    settingsPage,x,y,deckState.podSettings.brightnessAvailable(),
                    deckState.podSettings.brightnessResetAvailable(),deckState.podSettings.standbyChangeable,(action,value)->{
                        if(action==PodSettingsLayout.OPEN_DEBUGGING)setPageInternal(WidgetPages.DEBUGGING);
                        else if(action==PodSettingsLayout.OPEN_ACCESS)setPageInternal(WidgetPages.CONTROLS);
                        else if(action==PodSettingsLayout.OPEN_SETUP)setPageInternal(WidgetPages.WIDGET_SETUP);
                        else if(action==PodSettingsLayout.OPEN_CAPTURE){setPageInternal(WidgetPages.WIDGET_SETUP);podSettingsPress.openCapture();}
                        else if(action==PodSettingsLayout.BACK)setPageInternal(WidgetPages.POD_SETTINGS);
                        else host.onPodSettingsAction(action,value);
                    })){invalidate();return true;}
            if(page==WidgetPages.TV_REMOTE && tvPress.event(UtilitiesAwakeControl.pointerAction(event.getActionMasked(),event.getPointerCount()),
                    x,y,deckState.tvRemote.keys(),host::onTvRemote)){invalidate();return true;}
            if(remotePress.event(UtilitiesAwakeControl.pointerAction(event.getActionMasked(),event.getPointerCount()),page,x,y,action->{
                if(action==RemoteControlsLayout.MENU&&page==PAGE_MEDIA&&RemoteCastNotificationService.pickerOpen){
                    cancelMediaControlPress();mediaSeek.cancel();
                    RemoteCastNotificationService.pickerAction(81);invalidate();return;
                }
                int target=RemoteControlsControl.destination(action);
                if(target>=0&&WidgetPages.isRemotePage(page))setPageInternal(target);
                else if(action==1903&&page==WidgetPages.REMOTE_CONTROLS)host.onRemoteControlsKeepAwake();
                HapticEngine.perform(getContext(),HapticEngine.TICK);
            })){invalidate();return true;}
            if (page == PAGE_SENSOR && UtilityToolArc.launcher(deckState.sensorMode)) {
                if (handleNavigationPointer(event.getActionMasked(), x, y)) return true;
                int action = UtilitiesAwakeControl.pointerAction(event.getActionMasked(), event.getPointerCount());
                int result = accuracy.pointer(action, x, y);
                if (result != UtilityAccuracy.PASS) {
                    if (result == UtilityAccuracy.CHANGE) HapticEngine.perform(getContext(), HapticEngine.TICK);
                    if (result == UtilityAccuracy.NEXT || result == UtilityAccuracy.PREVIOUS)
                        cyclePage(result == UtilityAccuracy.NEXT ? 1 : -1);
                    invalidate();
                    return true;
                }
            }
            if(utilitiesAwakePress.event(UtilitiesAwakeControl.pointerAction(event.getActionMasked(),event.getPointerCount()),page,deckState.sensorMode,x,y,host::onUtilitiesKeepAwake)){
                utilityPress.cancel();return true;
            }
            if((page==PAGE_SENSOR&&UtilityToolArc.launcher(deckState.sensorMode))||utilityPress.active){
                int before=utilityPress.highlighted();
                utilityPress.event(UtilitiesAwakeControl.pointerAction(event.getActionMasked(),event.getPointerCount()),x,y,
                        new UtilityToolArc.Open(){public void tool(int tool){}});
                if(before!=utilityPress.highlighted())invalidate();
            }
            timeToolPointer(UtilitiesAwakeControl.pointerAction(event.getActionMasked(),event.getPointerCount()),x,y);
            mediaControlPointer(event.getActionMasked(),x,y);
            if ((page != PAGE_SENSOR || !UtilityToolArc.launcher(deckState.sensorMode))
                    && handleNavigationPointer(event.getActionMasked(),x,y)) return true;
            if(page==WidgetPages.DEBUGGING&&debuggingPress.event(event.getPointerCount()>1?MotionEvent.ACTION_POINTER_DOWN:event.getActionMasked(),x,y,
                    deckState.debugging.shape(),host::onDebuggingAction))return true;
            if (page == WidgetPages.SHORTCUTS) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN){
                    shortcutUi.refreshLocal(getContext());
                }
                if (event.getPointerCount() > 1) shortcutUi.invalidateContact();
                if (shortcutUi.event(action,x,y)) return true;
            }
            if(page==PAGE_QUICK||volumeDrag.active){
                int action=event.getPointerCount()>1?MotionEvent.ACTION_POINTER_DOWN:event.getActionMasked();
                if(volumeRepeat.event(action,x,y)){invalidate();return true;}
            }
            if(page==PAGE_MEDIA&&!RemoteCastNotificationService.pickerOpen
                    &&mediaSeek.event(event.getActionMasked(),x,y,media.timeline,host::onMediaSeek)){
                removeCallbacks(mediaHoldAction);pressedMediaAction=-1;invalidate();return true;
            }
            clockShortcutPointer(event.getActionMasked(),x,y);
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                downX = x;
                downY = y;
                wifiDownShape = deckState.wifi.open ? deckState.wifi.shape() : null;
                downLgRows=RemoteCastNotificationService.pickerOpen?drawnLgRows:null;
                pressedMediaAction = page == PAGE_MEDIA && !RemoteCastNotificationService.pickerOpen ? mediaActionAt(x, y) : -1;
                pressedMediaToken=MediaCommandIdentity.token(media.timeline);
                pressedMediaSource=MediaWidgetLayout.sourceIdentity(media.timeline);
                if(pressedMediaToken.isEmpty())pressedMediaAction=-1;
                mediaLongPressTriggered = false;
                if (pressedMediaAction >= 0) {
                    invalidate();
                    removeCallbacks(mediaHoldAction);
                    postDelayed(mediaHoldAction, MEDIA_HOLD_MS);
                }
                return true;
            }
            if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                if (pressedMediaAction >= 0 && mediaActionAt(x, y) != pressedMediaAction) {
                    removeCallbacks(mediaHoldAction);
                    pressedMediaAction = -1;
                    invalidate();
                }
                return true;
            }
            if (event.getActionMasked() != MotionEvent.ACTION_UP
                    && event.getActionMasked() != MotionEvent.ACTION_CANCEL) return true;
            int armedMediaAction = pressedMediaAction;
            String armedMediaToken=pressedMediaToken;
            boolean mediaCommandValid=mediaCommandCurrent(armedMediaToken,pressedMediaSource);
            pressedMediaToken="";pressedMediaSource="";
            boolean mediaWasHeld = mediaLongPressTriggered;
            removeCallbacks(mediaHoldAction);
            pressedMediaAction = -1;
            mediaLongPressTriggered = false;
            if (armedMediaAction >= 0) invalidate();
            if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) return true;
            float dx = x - downX;
            float dy = y - downY;
            if(page==PAGE_MEDIA&&distance(x,y,320f,54f)>=34f){
                if(drawnConsentToken!=0){
                    int consent=MediaSourcePicker.consentAction(x,y,dx,dy);
                    if(consent>=0)RemoteCastNotificationService.pickerAction(consent==MediaSourcePicker.ALLOW?drawnConsentToken:consent);
                    invalidate();return true;
                }
                int pickerAction=MediaSourcePicker.actionAt(RemoteCastNotificationService.pickerOpen,media.timeline,x,y,dx,dy);
                pickerAction=WebOsWidgetPicker.tapped(pickerAction,downLgRows,RemoteCastNotificationService.pickerOpen?drawnLgRows:null);
                if(pickerAction==MediaSourcePicker.OPEN_REMOTE){host.onMediaRemote();return true;}
                if(pickerAction>=80){cancelMediaControlPress();mediaSeek.cancel();
                    ManualMediaAddress.Kind receiver=RemoteCastNotificationService.pickerAction(pickerAction);
                    if(receiver!=null)host.onMediaSetup(receiver);
                    invalidate();return true;}
                if(RemoteCastNotificationService.pickerOpen)return true;
            }
            if (Math.abs(dx) > SWIPE_THRESHOLD && Math.abs(dx) > Math.abs(dy)) {
                cyclePage(dx<0f?1:-1);
                return true;
            }
            if (y > 350f) {
                if(page==PAGE_HOME && deckState.wifi.open){
                    int action=PodWifiPanel.tapAction(wifiDownShape,downX,downY,x,y);
                    if(action!=0)host.onClockShortcut(action);
                    return true;
                }
                // Counter and empty footer space never select an unrelated page.
                return true;
            }
            if (page == PAGE_HOME) {
                int action = deckState.wifi.open ? PodWifiPanel.tapAction(
                        wifiDownShape, downX, downY, x, y)
                        : ClockShortcuts.tapAction(downX, downY, x, y);
                if (action != 0) {
                    host.onClockShortcut(action);
                    HapticEngine.perform(getContext(), HapticEngine.TICK);
                }
            } else if(page==7){
                int action=TimeToolLayout.tapAction(deckState.timeMode,downX,downY,x,y);
                if(action!=0&&action!=6&&action!=7&&TimeToolLayout.enabled(action,deckState.timeMode,deckState.timeValueMs,deckState.timeRunning))
                    host.onTimeAction(action);
            } else if(page==WidgetPages.CONTROLS){
                int action=PodAccessEntry.actionAt(downX,downY);
                if(action!=0&&action==PodAccessEntry.actionAt(x,y)&&Math.hypot(dx,dy)<18)host.onAccessControls(action);
            } else if (page == PAGE_MEDIA) {
                int action = mediaActionAt(x, y);
                if (!mediaWasHeld && action >= 0 && action == armedMediaAction
                        && distance(x, y, downX, downY) <= 22f && mediaCommandValid) {
                    host.onMediaAction(armedMediaToken,action);
                }
            }
            return true;
        }

        private int mediaActionAt(float x, float y) {
            int action=MediaWidgetLayout.actionAt(x,y,media.actions);
            return media.available&&MediaWidgetLayout.enabled(action,media.actions)?action:-1;
        }

        private boolean mediaCommandCurrent(String token,String source) {
            return !token.isEmpty()&&token.equals(MediaCommandIdentity.token(media.timeline))
                    &&source.equals(MediaWidgetLayout.sourceIdentity(media.timeline));
        }
        private void mediaControlPointer(int action,float x,float y) {
            if(action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_POINTER_DOWN
                    ||action==MotionEvent.ACTION_POINTER_UP)cancelMediaControlPress();
            long now=android.os.SystemClock.uptimeMillis();
            int before=mediaControlPress.highlighted(now);
            mediaControlPress.pointer(action,x,y,page==PAGE_MEDIA&&!RemoteCastNotificationService.pickerOpen,
                    media.available?media.actions:0L,now);
            removeCallbacks(clearMediaControlPress);
            if(mediaControlPress.flashing(now))postDelayed(clearMediaControlPress,MediaControlPress.FLASH_MS);
            if(before!=mediaControlPress.highlighted(now))invalidate();
        }

        private void cancelMediaControlPress() {
            removeCallbacks(clearMediaControlPress);mediaControlPress.cancel();
            removeCallbacks(mediaHoldAction);pressedMediaAction=-1;mediaLongPressTriggered=false;
            pressedMediaToken="";pressedMediaSource="";mediaSeek.invalidate();
        }
        @Override public boolean onHoverEvent(MotionEvent event){
            float size=Math.min(getWidth(),getHeight());
            float x=(event.getX()-(getWidth()-size)/2f)*416f/Math.max(1f,size);
            float y=(event.getY()-(getHeight()-size)/2f)*416f/Math.max(1f,size);
            int next=event.getActionMasked()!=MotionEvent.ACTION_HOVER_EXIT&&page==PAGE_SENSOR
                    &&UtilityToolArc.launcher(deckState.sensorMode)?UtilityToolArc.at(x,y):0;
            if(next!=utilityHoverTool){utilityHoverTool=next;invalidate();}
            return super.onHoverEvent(event);
        }

        @Override protected void onDetachedFromWindow() {
            cancelTimeToolInput();
            accuracy.leave();utilityPress.cancel();utilitiesAwakePress.cancel();utilityHoverTool=0;
            shortcutUi.visible(false);
            cancelClockShortcutPress();
            cancelMediaControlPress();
            volumeRepeat.cancel();
            navigationContact.cancel();
            mediaSeek.cancel();
            removeCallbacks(mediaHoldAction);
            tvPress.cancel();closeButton.stop();
            super.onDetachedFromWindow();
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow(); closeButton.mode(WidgetCloseButton.get(getContext()));closeButton.open();shortcutUi.visible(page == WidgetPages.SHORTCUTS);
        }
        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            if(closeButton!=null){
                if(visibility==VISIBLE && isAttachedToWindow()){closeButton.mode(WidgetCloseButton.get(getContext()));closeButton.open();}
                else {tvPress.cancel();closeButton.stop();}
            }
            if (shortcutUi != null) shortcutUi.visible(visibility == VISIBLE && page == WidgetPages.SHORTCUTS);
            if(visibility!=VISIBLE&&volumeRepeat!=null)volumeRepeat.cancel();
            if(visibility!=VISIBLE&&timeToolRepeat!=null)cancelTimeToolInput();
            if(visibility!=VISIBLE&&mediaControlPress!=null){cancelMediaControlPress();mediaSeek.cancel();}
            if(visibility!=VISIBLE&&utilityPress!=null){accuracy.leave();utilityPress.cancel();utilitiesAwakePress.cancel();utilityHoverTool=0;}
        }

        private static float distance(float x1, float y1, float x2, float y2) {
            float dx = x1 - x2;
            float dy = y1 - y2;
            return (float) Math.sqrt(dx * dx + dy * dy);
        }

        private static String fit(String value, int max) {
            if (value == null) return "";
            if (value.length() <= max) return value;
            return value.substring(0, Math.max(1, max - 1)) + "…";
        }
    }
}
