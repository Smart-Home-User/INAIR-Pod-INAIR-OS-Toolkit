package app.inairos.toolkit;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.ActivityOptions;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.content.pm.PackageManager;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.Display;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

import java.util.Map;

public final class ControlOverlayService extends Service {
    private static final String TAG = "INAIRControl";
    private static final String ACTION_ACTIVE = "app.inairos.toolkit.ACTIVE";
    private static final String ACTION_NATIVE = "app.inairos.toolkit.NATIVE";
    private static final String ACTION_REOPEN = "app.inairos.toolkit.REOPEN";
    private static final String ACTION_STOP = "app.inairos.toolkit.STOP";
    private static final String ACTION_BOOT_RESTORE = "app.inairos.toolkit.BOOT_RESTORE";
    private static final String ACTION_WATCHDOG_RECOVER =
            "app.inairos.toolkit.WATCHDOG_RECOVER";
    private static final String ACTION_REFRESH_DISPLAY_POLICY =
            "app.inairos.toolkit.REFRESH_DISPLAY_POLICY";
    private static final String ACTION_TOGGLE_DISPLAY_MODE =
            "app.inairos.toolkit.TOGGLE_DISPLAY_MODE";
    private static final String ACTION_PREVIEW_WIDGET_DECK =
            "app.inairos.toolkit.PREVIEW_WIDGET_DECK";
    private static final String ACTION_REFRESH_WIDGET_DECK_POLICY =
            "app.inairos.toolkit.REFRESH_WIDGET_DECK_POLICY";
    private static final String ACTION_REFRESH_HOME_POLICY =
            "app.inairos.toolkit.REFRESH_HOME_POLICY";
    private static final String ACTION_REFRESH_WALLPAPER =
            "app.inairos.toolkit.REFRESH_WALLPAPER";
    private static final String ACTION_REFRESH_FEEDBACK_POLICY =
            "app.inairos.toolkit.REFRESH_FEEDBACK_POLICY";
    private static final String ACTION_EXTERNAL_WIDGET_PREVIEW =
            "app.inairos.toolkit.EXTERNAL_WIDGET_PREVIEW";
    private static final String ACTION_WIDGET_DECK_ACTION =
            "app.inairos.toolkit.WIDGET_DECK_ACTION";
    private static final String EXTRA_VISIBLE = "visible";
    private static final String EXTRA_PAGE = "page";
    private static final String EXTRA_WIDGET_ACTION = "widget_action";
    private static final String CHANNEL = "inair_gesture_controller";
    private static final int NOTIFICATION_ID = 1001;
    private static final long LEASE_RENEW_INTERVAL_MS = 2000L;
    private static final long RAW_START_RETRY_MS = 1500L;
    private static final long SHIZUKU_RECONNECT_MS = 1500L;
    private static final long FALLBACK_RECONNECT_MS = 5000L;
    private static final long PRIVILEGE_CONNECT_TIMEOUT_MS = 15000L;
    private static final long BOOT_SHIZUKU_RETRY_MS = 10000L;
    private static final long CONTROLLER_STATE_SYNC_TIMEOUT_MS = 1800L;
    private static final long EXPLICIT_STOP_TIMEOUT_MS = 3000L;
    private static volatile boolean running;
    private static volatile ControlOverlayService instance;

    private PrivilegeBridge privilege;
    private WidgetPageResumeStore widgetPageResume;
    private WidgetWakeRelay widgetWakeRelay;
    private final Handler main = new Handler(Looper.getMainLooper());
    private ExternalModeBanner modeBanner;
    private final GestureModeToast gestureModeToast = new GestureModeToast();
    // A Pod shake turns INAIR's Pod-motion pointer back on; in Trackpad mode the helper primes the mouse again.
    private PodShakeWatcher shakeWatcher;
    private ExternalDisplayMonitor externalDisplayMonitor;
    private WidgetSetupCoordinator widgetSetupCoordinator;
    private PodWifiStatus.Monitor wifiStatusMonitor;
    private PodVolumeController podVolume;
    private BluetoothMouseController podBluetooth;
    private volatile PodBluetoothSettingsPopup podBluetoothSettings;
    private volatile PodBluetoothPairingPopup podBluetoothPairing;
    private PodWidgetWakeState podBluetoothSettingsScreen;
    private boolean bluetoothForeground;
    private View localController;
    private View activationHotspot;
    private int requestedRawState = RawPodInputController.STATE_STOPPED;
    /** Draw mode matching and actions (created on the first stroke). */
    private DrawModeController drawMode;
    /** The Remotes page turned over for USB IR or the IR hub (created when an IR remote's page first shows). */
    private IrPageFlip irPageFlip;

    private IrPageFlip irPageFlip() {
        if (irPageFlip == null) irPageFlip = new IrPageFlip(this, flipped -> privilege.setPodRemoteFlipped(flipped));
        return irPageFlip;
    }

    private DrawModeController drawMode() {
        if (drawMode == null) drawMode = new DrawModeController(feedbackRenderContext(this), privilege,
                this::launchExternalTarget, this::launchDrawAssistant,
                key -> runAutomationTarget(key, "Draw gestures"), target -> sendRemoteTarget(target, "Draw gestures"));
        return drawMode;
    }
    private boolean requestSent;
    private boolean controllerStateSyncPending;
    private boolean controllerStateSynced;
    private boolean controllerInputReady;
    private final StartupReadinessProbe readinessProbe = new StartupReadinessProbe();
    private Object privilegeConnectionIdentity;
    private int controllerStateSyncGeneration;
    // Also read by the input worker before dispatch; readiness/loss invalidates old work.
    private volatile int rawStartupGeneration;
    private boolean policiesPushedForConnection;
    private boolean bootRestore;
    private final ControllerServiceSession controllerSession = new ControllerServiceSession();
    private boolean externalDisplayConnected;
    private volatile int widgetDisconnectEvent;
    private boolean displayModeMenuVisible;
    private long suppressNativeGestureBannerUntil;
    private boolean pendingWidgetDeckPreview;
    private int bootWidgetRequestGeneration;
    private final WidgetRestoreReceipt bootWidgetResult = new WidgetRestoreReceipt();
    private final WidgetRestoreReceipt standardWidgetResult = new WidgetRestoreReceipt();
    private WidgetStartupHandoff.Host standardWidgetHost;
    private Object standardWidgetConnection;
    private volatile int standardWidgetRequest;
    private long standardWidgetReadyAt;
    private final Runnable standardWidgetTimeout=()->cancelStandardWidgetHandoff(null);
    private final Runnable restoreBootWidgetsAction = this::restoreBootWidgets;
    private boolean podWidgetDeckVisible;
    /** The next deck refresh draws the whole sheet (see DeckRefreshPolicy); the minute it was last drawn. */
    private boolean podDeckSheetWanted = true;
    private long podDeckSheetMinute = -1L;
    private PodDebuggingController podDebugging;
    private PodSettingsController podSettings;
    private long podSettingsSession, podSettingsRevision;
    private long podWidgetObservedSession,podTimeToolRevision,podTimeToolContextRevision;
    private int podTimeToolPublishedMode=-1,podTimeToolPublishedField=-1;
    private boolean podTimeToolPublishedRunning;
    private Object podWidgetObservedHelper;
    private PodDebuggingAwakeLease timeToolsAwakeLease;
    private PodCameraController podCamera;
    private PodAccessDeckController podAccessControls;
    private final UtilitiesPreviewOwnership utilitiesPreview = new UtilitiesPreviewOwnership();
    private int utilitiesPreviewMode;
    private int activeUtilityMode(){return utilitiesPreview.active()?utilitiesPreviewMode:podSensorMode;}
    private boolean externalWidgetPreviewVisible;
    private int externalWidgetPreviewPage;
    private boolean podWidgetDeckOpenedWithExternal;
    private boolean mediaBridgeChecked;
    private boolean privilegeWasConnected;
    private final PodAccessRecoveryPolicy podAccessRecovery=new PodAccessRecoveryPolicy();
    private int podAccessLostPage;
    private final Runnable openPodAccessAfterLoss=()->{
        android.os.PowerManager power=getSystemService(android.os.PowerManager.class);
        android.app.KeyguardManager keyguard=getSystemService(android.app.KeyguardManager.class);
        boolean awake=power!=null&&power.isInteractive()&&keyguard!=null&&!keyguard.isKeyguardLocked();
        if(podAccessRecovery.shouldOpen(podSelectedAccessReady(),
                ExternalDisplayMonitor.isExternalOrMiracastActive(this),AppPreferences.isControllerRequested(this),awake,
                android.os.SystemClock.elapsedRealtime()))PodAccessActivity.open(this,true,podAccessLostPage);
    };
    private boolean forceNativeAfterPrivilegeLoss;
    private long privilegeWaitStartedAt;
    private String pendingNativeSafetyMessage;
    private int podWidgetPage;
    private long cameraEntryUntil;
    private int podAccessReturnPage;
    private int podSensorMode;
    /** The compass north menu is open on the Pod (mirrors the helper's own flag). */
    private boolean podCompassNorthMenu;
    private long compassDeclinationTriedAt;

    /**
     * True north without a declination: reuse a location Android already has (no new fix from this service;
     * the Utilities page asks for one in the foreground). At most every 30 s while the compass page is shown.
     */
    private void refreshCompassDeclination(long now) {
        if (compassDeclinationTriedAt != 0L && now - compassDeclinationTriedAt < 30_000L) return;
        compassDeclinationTriedAt = now;
        float value = CompassNorthSettings.fromLastKnown(this);
        if (Float.isFinite(value) && CompassNorthSettings.saveDeclination(this, value, CompassNorthSettings.SOURCE_LOCATION)) {
            Log.i(TAG, "Compass true north offset from a known location");
            schedulePodWidgetRefresh();
        }
    }
    private int podTimeMode;
    private static final long TIMER_MAX_MS =
            (99L * 60L * 60L + 59L * 60L + 59L) * 1000L;
    private long timerRemainingMs;
    private long timerTotalMs;
    private long timerStartedAt;
    private boolean timerRunning;
    private int timerSelectedField = 1;
    private long stopwatchElapsedMs;
    private long stopwatchStartedAt;
    private boolean stopwatchRunning;
    private SensorManager podSensorManager;
    private Sensor podRotationSensor;
    private Sensor podGravitySensor;
    private Sensor podMagneticSensor;
    private boolean podSensorListening;
    private int podSensorRegisteredMode = -1;
    private long podSensorSessionStartedNs;
    private boolean podRotationRegistered, podGravityRegistered, podMagneticRegistered;
    private final CompassReadings compassReadings = new CompassReadings();
    private final CompassCalibrationFeedback compassCalibration = new CompassCalibrationFeedback();
    private final LevelReadings levelReadings = new LevelReadings();
    private final LevelPlacementReminder levelPlacementReminder = new LevelPlacementReminder();
    private final MagneticReadings magneticReadings = new MagneticReadings();
    private int podSensorAccuracy = SensorManager.SENSOR_STATUS_UNRELIABLE;
    private float podMagneticBaseline = Float.NaN;
    /** The field when the meter opened (the alert's reference while no baseline is set). */
    private float podMagneticAutoReference = Float.NaN;
    private final MagnetLayout.Alert magnetAlert = new MagnetLayout.Alert();
    private float podMagneticMinimum = Float.NaN;
    private float podMagneticMaximum = Float.NaN;
    private SoundMeter podSoundMeter;
    private AccessibilityKeepRunning accessibilityKeepRunning;
    /** 3 s energy average shown on the Pod's Meter Settings page for matching a reference meter. */
    private final SoundAverageWindow podSoundAverage = new SoundAverageWindow();
    /** Last clipped buffer (for the "Over range" mark) and the average's pause after a Meter Settings tap. */
    private volatile long podSoundOverloadAt = Long.MIN_VALUE / 2, podSoundAverageHoldUntil;
    static final long SOUND_OVER_RANGE_SHOW_MS = 1_000L, SOUND_AVERAGE_TAP_HOLD_MS = 400L;
    private volatile float podSoundDb = Float.NaN;
    private volatile float podSoundMinimumDb = Float.NaN;
    private volatile float podSoundMaximumDb = Float.NaN;
    private volatile int podSoundUnavailableReason;
    private volatile int podSoundStatus = SoundMeter.STATUS_IDLE;
    private volatile int podSoundInput = SoundInputChoice.UNKNOWN;
    private volatile long podSoundLastReadingAt;
    private volatile int podSoundFeedbackGeneration;
    private final java.util.concurrent.atomic.AtomicInteger podSoundContinuity =
            new java.util.concurrent.atomic.AtomicInteger();
    private volatile boolean podSoundPaused;
    private boolean podMagneticPaused;
    private final SoundAlertPolicy soundAlertPolicy = new SoundAlertPolicy();
    private int podMagneticAlertBand;
    private long podMagneticLastAlertAt;
    private long podMagneticIgnoreUntil;
    private boolean podMicrophoneAccessDesired;
    private boolean podMicrophoneAppOpEnabled;
    private boolean podMicrophoneAppOpPending;
    private volatile int podMicrophoneAccessGeneration;
    private boolean microphoneAppOpBaselineRestored;
    private boolean podMicrophoneForegroundHostReady;
    private boolean podMicrophoneForegroundHostPending;
    private final float[] podRotationMatrix = new float[9];
    private final float[] podOrientation = new float[3];
    // Compass heading from gravity + magnetometer, as most compass apps compute it. The fused
    // rotation vector's yaw was seen drifting 18° from the magnetometer on the Pod, so it is now
    // only a fallback for heading and still drives the calibration guide's live Pod pose.
    private final float[] podCompassGravity = new float[3];
    private final float[] podCompassMatrix = new float[9];
    private long podCompassGravityAt;
    // Pod placement for the compass: flat reports where the screen's top edge points; standing on
    // a side or upright reports the direction the viewer faces (out of the back), like phone compasses.
    private int podCompassGeometry = LevelReadoutOrientation.FACE_UP;
    private int podCompassView = LevelReadoutOrientation.FACE_UP;
    private boolean magneticCompassHeading() { return podGravityRegistered && podMagneticRegistered; }

    private final SensorEventListener podSensorListener = new SensorEventListener() {
        @Override public void onSensorChanged(SensorEvent event) {
            if (event == null || event.sensor == null) return;
            long nowNs = SystemClock.elapsedRealtimeNanos();
            // A queued callback from a stopped/previous registration cannot refill
            // the cleared readings. Sensor timestamps share elapsed-realtime time.
            // Compare with the registration mode, so the Magnetometer settings page (shares the meter's
            // registration) keeps its readings instead of dropping every one ("Waiting for a fresh reading").
            if (!podSensorListening || podSensorRegisteredMode != sensorRegistrationMode()
                    || event.timestamp < podSensorSessionStartedNs
                    || !LevelReadings.fresh(event.timestamp, nowNs)) return;
            int type = event.sensor.getType();
            if (type == Sensor.TYPE_ROTATION_VECTOR && podRotationRegistered
                    && event.values.length >= 3) {
                SensorManager.getRotationMatrixFromVector(podRotationMatrix, event.values);
                podSensorAccuracy = event.accuracy;
                if (activeUtilityMode() == 2 && !podGravityRegistered) {
                    // Registration may fail even when a gravity Sensor object exists.
                    // Use the same Pod-axis gravity inclination convention in fallback.
                    if (levelReadings.rotationGravity(podRotationMatrix, event.timestamp)) onPodLevelZeroSaved();
                } else if (activeUtilityMode() == 1 || activeUtilityMode() == PodWidgetDeckWindowView.MODE_COMPASS_GUIDE) {
                    if (!magneticCompassHeading()) {
                        SensorManager.getOrientation(podRotationMatrix, podOrientation);
                        compassReadings.heading((float) Math.toDegrees(podOrientation[0]), event.timestamp);
                    }
                    if (activeUtilityMode() == PodWidgetDeckWindowView.MODE_COMPASS_GUIDE)
                        compassCalibration.rotation(podRotationMatrix, event.accuracy, event.timestamp);
                }
            } else if (type == Sensor.TYPE_GRAVITY && podGravityRegistered
                    && (activeUtilityMode() == 1 || activeUtilityMode() == PodWidgetDeckWindowView.MODE_COMPASS_GUIDE)
                    && event.values.length >= 3) {
                System.arraycopy(event.values, 0, podCompassGravity, 0, 3);
                podCompassGravityAt = event.timestamp;
            } else if (type == Sensor.TYPE_GRAVITY && podGravityRegistered
                    && activeUtilityMode() == 2 && event.values.length >= 3) {
                podSensorAccuracy = event.accuracy;
                if (levelReadings.sample(event.values[0], event.values[1], event.values[2], event.timestamp))
                    onPodLevelZeroSaved();
            } else if (type == Sensor.TYPE_MAGNETIC_FIELD && podMagneticRegistered
                    && event.values.length >= 3) {
                if (activeUtilityMode() == 1 || activeUtilityMode() == PodWidgetDeckWindowView.MODE_COMPASS_GUIDE) {
                    compassReadings.field(event.values[0], event.values[1], event.values[2],
                            event.accuracy, event.timestamp);
                    // Gravity must be from the same moment (within half a second) to tilt-correct.
                    if (magneticCompassHeading() && podCompassGravityAt > 0
                            && Math.abs(event.timestamp - podCompassGravityAt) <= 500_000_000L
                            && SensorManager.getRotationMatrix(podCompassMatrix, null, podCompassGravity, event.values)) {
                        float g = (float) Math.sqrt(podCompassGravity[0] * podCompassGravity[0]
                                + podCompassGravity[1] * podCompassGravity[1] + podCompassGravity[2] * podCompassGravity[2]);
                        if (g > 0f) podCompassGeometry = LevelReadoutOrientation.geometry(podCompassGravity[0] / g,
                                podCompassGravity[1] / g, podCompassGravity[2] / g, podCompassGeometry);
                        if (podCompassGeometry != LevelReadoutOrientation.TILTED) podCompassView = podCompassGeometry;
                        compassReadings.heading(CompassView.heading(podCompassMatrix, podCompassView),
                                event.timestamp);
                    }
                    if (activeUtilityMode() == PodWidgetDeckWindowView.MODE_COMPASS_GUIDE)
                        compassCalibration.field(event.values[0], event.values[1], event.values[2],
                                event.accuracy, event.timestamp);
                    return; // Compass sampling must never trigger magnetic alert vibration.
                }
                if (!PodWidgetDeckWindowView.isMagnetUtility(activeUtilityMode()) || (podMagneticPaused&&!utilitiesPreview.active())
                        || SystemClock.elapsedRealtime() < podMagneticIgnoreUntil) return;
                if (!magneticReadings.sample(event.values[0], event.values[1], event.values[2],
                        event.accuracy, event.timestamp)) return;
                float strength = magneticReadings.snapshot(nowNs, true, false).strength();
                podMagneticMinimum = Float.isNaN(podMagneticMinimum)
                        ? strength : Math.min(podMagneticMinimum, strength);
                podMagneticMaximum = Float.isNaN(podMagneticMaximum)
                        ? strength : Math.max(podMagneticMaximum, strength);
                if(!utilitiesPreview.active())updateMagneticAlert(strength);
            }
        }

        @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {
            // Accuracy is accepted with its timestamped sample above; an old
            // callback without a timestamp cannot overwrite a fresh session.
        }
    };

    private void onPodLevelZeroSaved() {
        HapticEngine.perform(ControlOverlayService.this, HapticEngine.ACTION);
        Log.i(TAG, "Bubble level stable averaged relative zero saved");
        schedulePodWidgetRefresh();
    }

    private final Runnable androidWidgetContentChanged = () -> {
        if (podWidgetPage == AndroidWidgetStore.PAGE && !externalDisplayConnected) schedulePodWidgetRefresh();
    };
    private final Runnable mediaSourcesChanged=()->{
        if(!running||!podWidgetDeckVisible||podWidgetPage!=1||externalDisplayConnected)return;
        // Only the Media page shows its sources, so this redraws that page, not the whole sheet.
        refreshShownPodWidgetPage();
    };

    // Main thread. Removing a posted refresh cannot recall an asynchronous media reply.
    // Invalidate that reply as well so it cannot replace a newer frame or cancel its timer.
    private long podWidgetDrawGeneration;

    // Main-thread only. Live Utilities draw every 90 or 140 ms. Keep the sticky value
    // for this run of frames and let Android deliver changes without scheduling any draws.
    private final class UtilityBattery extends BroadcastReceiver {
        Intent latest;
        boolean registered;

        @Override public void onReceive(Context context, Intent intent) {
            if (utilityBattery == this && Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction())) {
                latest = intent;
            }
        }
    }

    private UtilityBattery utilityBattery;

    private Intent liveBatteryStatus() {
        if (utilityBattery == null) {
            utilityBattery = new UtilityBattery();
            try {
                utilityBattery.latest = registerReceiver(utilityBattery,
                        new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                utilityBattery.registered = true;
            } catch (RuntimeException unavailable) {
                // Keep using the page's single read until the next session.
            }
        }
        return utilityBattery.latest;
    }

    private void stopUtilityBattery() {
        UtilityBattery old = utilityBattery;
        utilityBattery = null;
        if (old != null && old.registered) unregisterReceiver(old);
    }

    private void cancelPodWidgetRefresh() {
        ++podWidgetDrawGeneration;
        main.removeCallbacks(refreshPodWidgetDeckAction);
        stopUtilityBattery();
    }

    /** Refresh now without asking for the whole sheet (only the shown page changed). */
    private void refreshShownPodWidgetPage() {
        cancelPodWidgetRefresh();
        main.post(refreshPodWidgetDeckAction);
    }
    // These pages draw no playback controls. A full sheet still includes Media,
    // including after a page change, on wake and when the minute rolls over.
    private boolean canSkipPageMediaRead(int page) {
        if (page != AppPreferences.WidgetPage.CLOCK.id && page != AppPreferences.WidgetPage.QR.id
                && page != AppPreferences.WidgetPage.SKETCHPAD.id && page != WidgetPages.REMOTE_CONTROLS) {
            return false;
        }
        long minute = DeckRefreshPolicy.minute(System.currentTimeMillis());
        return DeckRefreshPolicy.decide(true, podDeckSheetWanted, minute, podDeckSheetMinute)
                == DeckRefreshPolicy.PAGE;
    }

    private final Runnable refreshPodWidgetDeckAction = new Runnable() {
        @Override public void run() {
            final long drawGeneration = ++podWidgetDrawGeneration;
            syncPodDebugging();
            syncPodSettings();
            syncTimeToolsAwake();
            syncPodCamera();
            syncPodBluetooth();
            syncPodAccessControls();
            if(podAccessControls!=null&&podAccessControls.isOpen()){
                stopUtilityBattery();
                podAccessControls.refresh();main.removeCallbacks(this);main.postDelayed(this,1000);return;
            }
            if (podWidgetDeckVisible && !podWidgetDeckOpenedWithExternal && !externalDisplayConnected
                    && DeckRefreshPolicy.decide(podScreenInteractive(), false, 0L, 0L) == DeckRefreshPolicy.SKIP) {
                // A dark Pod screen shows nothing, so no drawing and no network media search. The
                // screen-on event refreshes the page. Sensors and the Sound Meter keep going (their alerts). Not
                // for the external display's preview, which doesn't depend on the Pod screen. A slow re-check covers
                // a missed screen-on event.
                NetworkCastMedia.visible(ControlOverlayService.this, false);
                stopUtilityBattery();
                podDeckSheetWanted = true;
                main.removeCallbacks(this);
                main.postDelayed(this, 30_000L);
                return;
            }
            NetworkCastMedia.visible(ControlOverlayService.this, podWidgetDeckVisible && podWidgetPage == 1
                    && !externalDisplayConnected && privilege != null && privilege.isConnected());
            if (!podWidgetDeckVisible || privilege == null || !privilege.isConnected()) {
                stopUtilityBattery();
                return;
            }
            boolean liveUtility = podWidgetPage == 3 && !podWidgetDeckOpenedWithExternal
                    && !externalDisplayConnected && PodWidgetDeckWindowView.isLiveUtility(podSensorMode);
            if (!liveUtility) stopUtilityBattery();
            pushPodToolModes(false); // The Pod's touch handling follows the screen drawn here
            if(podWidgetPage==WidgetPages.BLUETOOTH_MOUSE){
                boolean animateRefresh = podBluetooth!=null&&podBluetooth.refreshAnimating();
                // The Bluetooth button's "..." steps while Bluetooth turns on/off or restarts.
                publishPodBluetooth();main.removeCallbacks(this);main.postDelayed(this,
                        animateRefresh?80L:
                        podBluetooth!=null&&podBluetooth.radioAnimating()?BluetoothMouseArtwork.RADIO_DOTS_MS:
                        podBluetooth!=null&&podBluetooth.countdownActive()?1000L:10_000L);return;
            }
            if(podWidgetPage==WidgetPages.POD_SETTINGS||podWidgetPage==WidgetPages.WIDGET_SETUP){
                publishPodSettings();main.removeCallbacks(this);main.postDelayed(this,10_000L);return;
            }
            if(podWidgetPage==WidgetPages.WALLPAPER){
                WallpaperStore wallpaper=WallpaperStore.get(ControlOverlayService.this);
                // A Change photo request ran out: the helper shows the current photo again.
                if(wallpaper.consumeChangeExpired())wallpaper.push(privilege,false,false);
                // The overlay over the helper-drawn photo (status row, indicator, time & date, menu, choose-photo page).
                privilege.updatePodWidgetDeckPage(WidgetPages.WALLPAPER,PodWidgetDeckActivity.renderPage(
                        ControlOverlayService.this,new String[0],privilege.describeState(),snapshotNonBluetoothPage(true),WidgetPages.WALLPAPER));
                long countdown=PodWidgetDeckActivity.PodDeckView.countdownTick(ControlOverlayService.this,podWidgetPage);
                long delay=countdown>0?countdown
                        :wallpaper.changing()?Math.max(100L,wallpaper.changeUntil-SystemClock.elapsedRealtime()+50L)
                        :wallpaper.timeDate()&&wallpaper.showsPhoto()?60_050L-System.currentTimeMillis()%60_000L:10_000L;
                main.removeCallbacks(this);main.postDelayed(this,delay);return;
            }
            if(podWidgetPage==WidgetPages.DEBUGGING){if(podDebugging!=null)podDebugging.query();return;}
            // The camera page publishes its own frames; this only keeps the header's clock and status fresh.
            if(podWidgetPage==WidgetPages.TV_REMOTE){
                tvRemote().visible(!externalDisplayConnected&&!podWidgetDeckOpenedWithExternal);
                LgRemotePanel.Frame frame=widgetTvRemote.frame();
                irPageFlip().update(widgetTvRemote.flipRemote());  // Before the picture: the helper turns it
                privilege.updateLgPickerFrame(renderTvRemote(frame),frame.keys());
                // The picture carries the status row (battery, charging, Wi-Fi, clock): redraw it on a timer too, not only
                // when the remote changes, so an idle remote page keeps them current.
                main.removeCallbacks(this);main.postDelayed(this,10_000L);return;
            }
            if(podWidgetPage==WidgetPages.CAMERA){publishPodCamera();main.removeCallbacks(this);main.postDelayed(this,10_000L);return;}
            if(podWidgetPage==2){
                PodWidgetDeckActivity.DeckState snapshot=snapshotNonBluetoothPage(true);
                privilege.updatePodVolumeState(snapshot.volume);
                privilege.updatePodWidgetDeckPage(2,PodWidgetDeckActivity.renderPage(
                        ControlOverlayService.this,new String[0],privilege.describeState(),snapshot,2));
                main.removeCallbacks(this);main.postDelayed(this,3000L);return;
            }
            if(podWidgetPage==0 && podWifi!=null && podWifi.isOpen()){
                PodWidgetDeckActivity.DeckState snapshot=snapshotNonBluetoothPage(true);
                privilege.updatePodWifiBrowser(snapshot.wifi.shape(),
                        PodWidgetDeckActivity.renderPage(ControlOverlayService.this,new String[0],
                                privilege.describeState(),snapshot,0));
                main.removeCallbacks(this);main.postDelayed(this,3000L);return;
            }
            if (podWidgetPage == AndroidWidgetStore.PAGE) {
                // The page picture with its size and limits, for the Pod's grab bars.
                int[] shape = new int[AndroidWidgetResize.LENGTH];
                byte[] picture = PodWidgetDeckActivity.renderAndroidWidgetPage(ControlOverlayService.this,
                        privilege.describeState(), snapshotNonBluetoothPage(true), shape);
                privilege.updatePodAndroidWidget(shape, picture);
                main.removeCallbacks(this);
                main.postDelayed(this, podWidgetRefreshDelay());
                return;
            }
            if (podWidgetPage == 3 || podWidgetPage == 7 || podWidgetPage == WidgetPages.SHORTCUTS
                    || canSkipPageMediaRead(podWidgetPage)) {
                if(podWidgetPage==7)publishPodTimeToolState();
                PodWidgetDeckActivity.DeckState snapshot = snapshotNonBluetoothPage(true);
                if (liveUtility) snapshot.batteryStatus = liveBatteryStatus();
                privilege.updatePodWidgetDeckPage(podWidgetPage,
                        PodWidgetDeckActivity.renderPage(ControlOverlayService.this,
                                new String[0], privilege.describeState(), snapshot, podWidgetPage));
                main.removeCallbacks(this);
                main.postDelayed(this, podWidgetRefreshDelay());
                return;
            }
            final int requestedPage = podWidgetPage;
            privilege.getMediaState(state -> {
                if (drawGeneration != podWidgetDrawGeneration || requestedPage != podWidgetPage) return;
                if (!podWidgetDeckVisible || privilege == null || !privilege.isConnected()) return;
                // A media reply can arrive after SCREEN_OFF removed the scheduled refresh.
                if (!podWidgetDeckOpenedWithExternal && !externalDisplayConnected && !podScreenInteractive()) {
                    podDeckSheetWanted = true;
                    return;
                }
                if(podWidgetPage==0 && podWifi!=null && podWifi.isOpen()){
                    main.removeCallbacks(this);main.post(this);return;
                }
                WebOsWidgetPicker.Frame lg=podWidgetPage==1?RemoteCastNotificationService.lgFrame():null;
                if(lg!=null){
                    byte[] image=PodWidgetDeckActivity.renderLgPicker(ControlOverlayService.this,state,privilege.describeState(),snapshotNonBluetoothPage(true),lg);
                    privilege.updateLgPickerFrame(image,lg.tokens());
                    main.removeCallbacks(this);main.postDelayed(this,podWidgetRefreshDelay());return;
                }
                long minute = DeckRefreshPolicy.minute(System.currentTimeMillis());
                if (DeckRefreshPolicy.decide(true, podDeckSheetWanted, minute, podDeckSheetMinute)
                        == DeckRefreshPolicy.SHEET) {
                    podDeckSheetWanted = false;
                    podDeckSheetMinute = minute;
                    privilege.updatePodWidgetDeck(renderPodWidgetDeck(state));
                } else {
                    // A periodic tick changes only what's on screen, so draw just this page instead of
                    // all 17 (the same drawing; the helper shows it over that page of the sheet).
                    privilege.updatePodWidgetDeckPage(podWidgetPage, PodWidgetDeckActivity.renderPage(
                            ControlOverlayService.this, state, privilege.describeState(), snapshotNonBluetoothPage(true),
                            podWidgetPage));
                }
                int consent=RemoteCastNotificationService.displayedConsent();
                String[] timeline=state;
                if(consent!=0){
                    timeline=state==null?new String[11]:java.util.Arrays.copyOf(state,Math.max(10,state.length)+1);
                    timeline[timeline.length-1]="yt-consent:"+consent;
                }
                privilege.updatePodMediaTimeline(timeline);
                main.removeCallbacks(this);
                main.postDelayed(this, podWidgetRefreshDelay());
            });
        }
    };

    private final Runnable renewLeaseAction = new Runnable() {
        @Override
        public void run() {
            if (requestedRawState == RawPodInputController.STATE_STOPPED
                    || privilege == null) return;
            if (privilege.isConnected()) privilege.renewControllerLease();
            main.postDelayed(this, LEASE_RENEW_INTERVAL_MS);
        }
    };

    private final Runnable reconnectAction = () -> {
        if (requestedRawState == RawPodInputController.STATE_STOPPED) return;
        if (controllerInputReady && requestSent && controllerStateSynced
                && privilege != null && privilege.isConnected()
                && privilegeConnectionIdentity == privilege.getConnectionIdentity()) return;
        privilege.connectSelected(false);
        handlePrivilegeState();
    };

    private final PrivilegeBridge.GestureListener gestureListener =
            new PrivilegeBridge.GestureListener() {
                @Override public void onGestureModeTextFeedback(Object owner,long request,String key,long deadlineElapsed) {
                    if (controllerSession.isStopRequested() || !AppPreferences.isControllerRequested(ControlOverlayService.this)
                            || requestedRawState == RawPodInputController.STATE_STOPPED
                            || privilege == null || !privilege.isModeReady(AppPreferences.getPrivilegeMode(ControlOverlayService.this))) {
                        gestureModeToast.cancel(); return;
                    }
                    gestureModeToast.update(feedbackRenderContext(ControlOverlayService.this),owner,request,key,
                            deadlineElapsed,AppPreferences.getPopupDuration(ControlOverlayService.this).milliseconds);
                }
                @Override public void onGestureActivationUnavailable() {
                    StartupFeedback.show(feedbackRenderContext(ControlOverlayService.this),
                            privilege != null && privilege.isConnected());
                }
                @Override
                public void onModeChanged(String mode, String hint, int displayId) {
                    if (!customGesturesAllowed()) {
                        Log.w(TAG, "Rejected Custom-mode activation without an external display");
                        requestNativeForDisplaySafety(
                                "Connect an external display or start Pod Miracast");
                        return;
                    }
                    AppPreferences.setGestureMode(ControlOverlayService.this,
                            mode.replace("-", ""));
                    requestedRawState = RawPodInputController.STATE_ACTIVE;
                    setControllerState(AppPreferences.ControllerState.ACTIVE);
                    AppPreferences.setBootTargetState(ControlOverlayService.this,
                            AppPreferences.ControllerState.ACTIVE);
                    startControllerForeground(false);
                    readinessProbe.retryOnRequest();
                    confirmInputReadiness();
                }

                @Override
                public void onNativeTrackpad(int displayId) {
                    forceNativeAfterPrivilegeLoss = false;
                    AppPreferences.clearNativeFallback(ControlOverlayService.this);
                    requestedRawState = RawPodInputController.STATE_NATIVE;
                    setControllerState(AppPreferences.ControllerState.NATIVE);
                    AppPreferences.setBootTargetState(ControlOverlayService.this,
                            AppPreferences.ControllerState.NATIVE);
                    pendingNativeSafetyMessage = null;
                    if (displayModeMenuVisible
                            || SystemClock.uptimeMillis() < suppressNativeGestureBannerUntil) {
                        Log.i(TAG, "Suppressed gesture banner during Window/Display menu restore");
                    }
                    startControllerForeground(true);
                    readinessProbe.retryOnRequest();
                    confirmInputReadiness();
                }

                @Override
                public void onControllerStopped() {
                    gestureModeToast.cancel();
                    invalidateInputReadiness();
                    if (requestedRawState != RawPodInputController.STATE_STOPPED) {
                        Log.w(TAG, "Input reader stopped; waiting for paced helper recovery");
                        requestSent = false;
                        controllerStateSynced = false;
                        setControllerState(AppPreferences.ControllerState.STARTING);
                        startWaitingForeground("Reconnecting input controller… · Shortcuts not ready");
                        main.removeCallbacks(reconnectAction);
                        main.postDelayed(reconnectAction, RAW_START_RETRY_MS);
                        return;
                    }
                    // This event carries no request generation and may be delayed from
                    // an earlier Stop. Only the tagged release reply (or its timeout)
                    // may finalize the currently pending explicit Stop.
                    Log.i(TAG, "Input release event observed; awaiting Stop acknowledgement");
                }

                @Override
                public void onControllerStopRequested() {
                    requestedRawState = RawPodInputController.STATE_STOPPED;
                    requestSent = false;
                    bootRestore = false;
                    main.removeCallbacks(reconnectAction);
                    main.removeCallbacks(renewLeaseAction);
                    BootDiagnostics.record(ControlOverlayService.this,
                            "controller_service_stopped", "physical center + Volume hold");
                    beginExplicitStop("physical center + Volume hold");
                }

                @Override
                public void onHaptic(int type) {
                    // The persistent helper owns gesture haptics. This callback is only a
                    // fallback for a backend that cannot access the vibrator itself.
                    HapticEngine.perform(ControlOverlayService.this, type);
                }

                @Override
                public void onDpadSelectArmed(int displayId) {
                    // The helper renders this feedback so it also works after force-stop.
                }

                @Override
                public void onLongHomeRequested(boolean presenting) {
                    handleMappedAction(presenting,
                            presenting ? AppPreferences.getExternalHomeAction(
                                    ControlOverlayService.this)
                                    : AppPreferences.getStandaloneHomeAction(
                                            ControlOverlayService.this), 0);
                }

                @Override
                public void onMappedShortcutRequested(
                        boolean presenting, int action, int source) {
                    if ((source >= 3 && source <= 6)
                            && action != AppPreferences.ShortcutAction.WINDOW_CONTROLS.code
                            && action != AppPreferences.ShortcutAction.TOGGLE_GESTURES.code
                            && action != AppPreferences.ShortcutAction.SYSTEM_ASSISTANT.code
                            && action != AppPreferences.ShortcutAction.LAUNCH_APP.code
                            && action != AppPreferences.ShortcutAction.VOICE_COMMANDS.code
                            && action != AppPreferences.ShortcutAction.NONE.code) return;
                    handleMappedAction(presenting,
                            AppPreferences.HomeAction.fromCode(action), source);
                }

                @Override public void onAutomationRan(String key) {
                    // The fan heat rule took the fan over: always said, so a fan that starts doesn't look broken.
                    if (FanHeatRule.KEY.equals(key)) {
                        if (modeBanner != null) modeBanner.showAutomation(FanHeatRule.NOTICE_TITLE, FanHeatRule.NOTICE_HINT, false);
                        return;
                    }
                    if (FanHeatRule.KEY_FULL.equals(key)) {
                        if (modeBanner != null) modeBanner.showAutomation(FanHeatRule.FULL_TITLE, FanHeatRule.FULL_HINT, false);
                        return;
                    }
                    // Only when "Show a popup when an automation runs" is on.
                    if (!PerAppAutomationSettings.ranPopup(ControlOverlayService.this) || modeBanner == null) return;
                    modeBanner.showAutomation("AUTOMATION RAN",
                            AutomationRunner.name(ControlOverlayService.this, key), false);
                }

                @Override public void onVoiceCardDismissed() {
                    if (voiceCommands != null) voiceCommands.dismissed();
                }

                @Override public void onVoiceQuestion(int id, int event) {
                    if (voiceCommands != null) voiceCommands.question(id, event);
                }

                @Override public void onGesturePickerOpenCustomGestures() {
                    Intent page = new Intent(ControlOverlayService.this, GestureModesActivity.class)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    try {
                        startHomeActivityOnExpectedDisplay(page, true);
                    } catch (RuntimeException unavailable) {
                        android.widget.Toast.makeText(ControlOverlayService.this,
                                "Open Custom gestures from Toolkit.", android.widget.Toast.LENGTH_SHORT).show();
                    }
                }

                @Override public void onExternalModeShortcutRequested(
                        int mode, int action, int source) {
                    if (!ShortcutSlots.valid(mode)
                            || (!ExternalShortcutPolicy.validSource(source) && !ShortcutSlots.drawRelay(source,action))) return;
                    handleMappedAction(true, AppPreferences.HomeAction.fromCode(action),
                            source, mode);
                }

                @Override
                public void onToolkitSurfaceToggleRequested() {
                    if (!privilege.isConnected()) {
                        StartupFeedback.show(feedbackRenderContext(ControlOverlayService.this), false);
                        return;
                    }
                    if (externalDisplayConnected) {
                        privilege.toggleDisplayModeMenu();
                        Log.i(TAG, "Center + Home routed to external Window Controls");
                    } else if (!AppPreferences.isWidgetDeckEnabled(
                            ControlOverlayService.this)) {
                        Toast.makeText(ControlOverlayService.this,
                                "Widget Deck is disabled in INAIR OS Toolkit",
                                Toast.LENGTH_SHORT).show();
                        Log.i(TAG, "Center + Home ignored because Widget Deck is disabled");
                    } else {
                        privilege.setPodWidgetDeckPages(
                                AppPreferences.getEnabledWidgetPageIds(
                                        ControlOverlayService.this));
                        privilege.togglePodWidgetDeck(renderPodWidgetDeck(new String[0]));
                        Log.i(TAG, "Center + Home routed to standalone Widget Deck");
                    }
                }

                @Override
                public void onPodWidgetDeckVisibilityChanged(
                        boolean visible, boolean previewMode) {
                    if (visible && !previewMode && ExternalDisplayMonitor.isExternalOrMiracastActive(ControlOverlayService.this)) {
                        if (privilege != null && privilege.isConnected()) privilege.hidePodWidgetDeck();
                        Log.i(TAG,"Ignored stale Pod surface visibility after external connection");
                        return;
                    }
                    if(podWidgetDeckVisible&&!visible&&!podSelectedAccessReady())schedulePodAccessRecovery(true);
                    ++widgetDisconnectEvent; // A manual/wake open or dismissal wins over queued frames.
                    // A real open or close also drops a disconnect still waiting to be relayed (not a repeated hide).
                    cameraEntryUntil = 0;
                    if(visible!=podWidgetDeckVisible)cancelWidgetDrop();
                    podWidgetDeckVisible = visible;
                    if(widgetPageResume!=null)widgetPageResume.visibility(visible,previewMode,BootRecoveryCoordinator.boot(ControlOverlayService.this));
                    if (visible && !previewMode) {
                        BootRecoveryCoordinator.finishWidgetRestore(ControlOverlayService.this,
                                "Pod surface visibility confirmed");
                        // Visibility consumes the pending open but isn't origin proof.
                        ++bootWidgetRequestGeneration;
                        main.removeCallbacks(restoreBootWidgetsAction);
                    }
                    else if(!visible)cancelBootWidgetRequest();
                    if (visible) podWidgetDeckOpenedWithExternal = previewMode;
                    if (!visible && !externalWidgetPreviewVisible) {
                        pauseWidgetRuntime("Widget Deck closed");
                    }
                    cancelPodWidgetRefresh();
                    updatePodSensorRegistration();
                    if (visible) pushPodToolModes(true); // A reshown deck (e.g. after a Pod wake) starts in step
                    if (visible) {
                        podDeckSheetWanted = true;  // A shown deck gets every page fresh
                        main.post(refreshPodWidgetDeckAction);
                    }
                }

                @Override public void onPodWidgetRestoreResult(int request,int origin,int page,int result){
                    handleWidgetRestoreResult(request,origin,page,result);
                }

                @Override public void onWidgetDisconnectFrameRequested(long request,long until){
                    replyMissedWidgetDisconnect(request,until);
                }

                @Override public void onPodWidgetDeckPageChanged(int page) {
                    if(page==WidgetPages.CONTROLS&&podWidgetPage!=WidgetPages.CONTROLS)podAccessReturnPage=podWidgetPage;
                    int previousPage = podWidgetPage;
                    cameraEntryUntil = page == WidgetPages.CAMERA && previousPage != page && podWidgetDeckVisible
                            && !podWidgetDeckOpenedWithExternal && !externalDisplayConnected
                            ? android.os.SystemClock.elapsedRealtime() + 500L : 0;
                    podWidgetPage = Math.max(0, Math.min(WidgetPages.COUNT - 1, page));
                    if (previousPage != podWidgetPage) leavePodWidgetPage(previousPage); // Back to its main screen
                    voiceToolPending = false;  // Later Backs are the user's
                    podCompassNorthMenu = false; // The helper closes its north menu on any page change too
                    if(widgetPageResume!=null&&podWidgetDeckVisible&&!podWidgetDeckOpenedWithExternal&&!externalDisplayConnected)
                        widgetPageResume.page(page);
                    if(podWidgetPage!=WidgetPages.TV_REMOTE && widgetTvRemote!=null){widgetTvRemote.visible(false);if(irPageFlip!=null)irPageFlip.update(null);}
                    if (podWidgetPage != 0) resetPodWifiPanel();
                    NetworkCastMedia.visible(ControlOverlayService.this, podWidgetDeckVisible && podWidgetPage == 1 && !externalDisplayConnected);
                    updatePodSensorRegistration();
                    schedulePodWidgetRefresh();
                }

                @Override public void onPodDrawStroke(float[] points, int fingers, long durationMs, boolean tap) {
                    // 830 callback (an older helper): window mode unknown.
                    drawMode().onStroke(points, fingers, durationMs, tap ? 1 : 0, ExternalShortcutPolicy.UNKNOWN, 0);
                }
                @Override public void onPodDrawStroke2(float[] points, int fingers, long durationMs, int tapFingers,
                        int windowMode) {
                    drawMode().onStroke(points, fingers, durationMs, tapFingers, windowMode, 0);
                }
                @Override public void onPodDrawStroke3(float[] points, int fingers, long durationMs, int tapFingers,
                        int windowMode, int flags) {
                    drawMode().onStroke(points, null, fingers, durationMs, tapFingers, windowMode, flags);
                }
                // With each finger's own path.
                @Override public void onPodDrawStroke4(float[] points, int fingers, long durationMs, int tapFingers,
                        int windowMode, int flags, float[][] fingerPaths) {
                    drawMode().onStroke(points, fingerPaths, fingers, durationMs, tapFingers, windowMode, flags);
                }
                @Override public void onPodDrawProgress3(int strokeId, int[] starts, float[][] tracks, int fingers,
                        long sentUptime) {
                    drawMode().onProgressTracks(strokeId, starts, tracks, fingers, sentUptime);
                }
                @Override public void onPodDrawProgress(float[] points, int fingers) {
                    drawMode().onProgressDelta(-1, 0, points, fingers, -1L); // 831 helper: the whole path
                }
                @Override public void onPodDrawProgress2(int strokeId, int start, float[] points, int fingers,
                        long sentUptime) {
                    drawMode().onProgressDelta(strokeId, start, points, fingers, sentUptime);
                }
                @Override public void onPodTimeAdjust(Object helper,long pageSession,int mode,int selectedField,int action,long stateRevision,long eventUptime) {
                    long now=SystemClock.uptimeMillis();
                    if(helper!=privilege.getConnectionIdentity()||helper!=podWidgetObservedHelper
                            ||pageSession!=podWidgetObservedSession||!podWidgetDeckVisible||podWidgetPage!=7
                            ||podWidgetDeckOpenedWithExternal||externalDisplayConnected||!privilege.isConnected()
                            ||!AppPreferences.isControllerRequested(ControlOverlayService.this)
                            ||mode!=podTimeMode||mode!=1||selectedField!=timerSelectedField||timerRunning
                            ||stateRevision<=0||stateRevision<podTimeToolContextRevision||stateRevision>podTimeToolRevision
                            ||eventUptime<0||now<eventUptime||now-eventUptime>250L)return;
                    if(action==6||action==7)handlePodWidgetAction(action);
                }
                @Override public void onPodSettingsAction(Object helper, long pageSession, int action, int value) {
                    if (helper != privilege.getConnectionIdentity()) return;
                    if (podWidgetObservedHelper != helper) {
                        podWidgetObservedHelper=helper;podWidgetObservedSession=0;podSettingsSession=0;
                    }
                    if (action == -1 || action == 0) {
                        if (pageSession < podWidgetObservedSession) return;
                        podWidgetObservedSession=pageSession;
                        if (action == -1) { podSettingsSession=0; if(podWidgetPage==7)publishPodTimeToolState(); return; }
                    }
                    if (!podSettingsShown()) return;
                    if (action == 0) { podSettingsSession=pageSession; publishPodSettings(); return; }
                    if (pageSession != podSettingsSession) return;
                    PodWidgetDeckActivity.handleSettingsAction(podSettings,action,value);
                }
                @Override public void onPodCameraEntry(Object session, long until) {
                    long expires = Math.min(until, cameraEntryUntil);
                    cameraEntryUntil = 0;
                    if (expires <= android.os.SystemClock.elapsedRealtime()) return;
                    if (!podWidgetDeckVisible || podWidgetPage != WidgetPages.CAMERA || externalDisplayConnected
                            || podWidgetDeckOpenedWithExternal || privilege == null || !privilege.isConnected()
                            || privilege.getConnectionIdentity() != session || podCamera == null
                            || !AppPreferences.isControllerRequested(ControlOverlayService.this)) return;
                    podCamera.entered(session, expires, ControlOverlayService.this::cameraEntryAllowed);
                }
                @Override public void onPodPreviewTap(Object session, int token) {
                    cameraEntryUntil = 0;
                    if (!podWidgetDeckVisible || podWidgetPage != WidgetPages.CAMERA || externalDisplayConnected
                            || podWidgetDeckOpenedWithExternal || privilege == null || !privilege.isConnected()
                            || privilege.getConnectionIdentity() != session || podCamera == null
                            || !AppPreferences.isControllerRequested(ControlOverlayService.this)) return;
                    podCamera.previewTap(session, token);
                }
                @Override public void onPodWidgetDeckAction(int action) {
                    handlePodWidgetAction(action);
                }
                @Override public void onPodSetupCancel(int page, long shownToken) {
                    handlePodSetupCancel(page, shownToken);
                }
                @Override public void onPodWallpaperFraming(float zoom,float panX,float panY){
                    WallpaperStore.get(ControlOverlayService.this).saveFraming(zoom,panX,panY);
                }
                @Override public void onPodAndroidWidgetResize(int width,int height){
                    if(!podWidgetDeckVisible||podWidgetPage!=AndroidWidgetStore.PAGE||externalDisplayConnected)return;
                    if(AndroidWidgetStore.get(ControlOverlayService.this).resizeFromHandles(width,height))schedulePodWidgetRefresh();
                }
                @Override public void onPodCameraZoom(float zoom,float centerX,float centerY){
                    if(podCamera!=null&&podWidgetPage==WidgetPages.CAMERA)podCamera.zoom(zoom,centerX,centerY);
                }
                @Override public void onPodAccessPanelAction(Object owner,long session,long revision,int action){
                    syncPodAccessControls();
                    if(podAccessControls==null||!podAccessControlsAvailable()||owner!=privilege.getConnectionIdentity())return;
                    if(revision==0&&(action==400||action==401)){
                        podAccessControls.open(AppPreferences.getPrivilegeMode(ControlOverlayService.this)==AppPreferences.PrivilegeMode.ROOT?PodAccessState.ROOT:PodAccessState.SHIZUKU,session);
                    }
                    else podAccessControls.action(owner,session,revision,action);
                }
                @Override public void onPodWidgetScreenshot(byte[] imagePng) {
                    if (podWidgetDeckVisible && !externalDisplayConnected
                            && WidgetScreenshotSettings.enabled(ControlOverlayService.this))
                        WidgetScreenshotStore.saveAsync(ControlOverlayService.this, imagePng);
                }
                @Override public void onPodWidgetScreenshotCaptured(int id,byte[] image){
                    if(!podWidgetDeckVisible||externalDisplayConnected||privilege==null||!privilege.isConnected()
                            ||!WidgetScreenshotSettings.enabled(ControlOverlayService.this))return;
                    // The USB Camera page's video is its own layer: put the latest frame under the page.
                    if(podWidgetPage==WidgetPages.CAMERA&&podCamera!=null)podCamera.screenshot(image,picture->saveWidgetScreenshot(id,picture));
                    else saveWidgetScreenshot(id,image);
                }
                private void saveWidgetScreenshot(int id,byte[] image){
                    if(!podWidgetDeckVisible||externalDisplayConnected||privilege==null||!privilege.isConnected())return;
                    WidgetScreenshotStore.saveAsync(ControlOverlayService.this,image,saved->{
                        if(podWidgetDeckVisible&&!externalDisplayConnected&&privilege!=null&&privilege.isConnected()){
                            int mode=saved?WidgetScreenshotNotice.feedbackMode(ControlOverlayService.this):WidgetScreenshotFeedback.TEXT;
                            if(BuildConfig.DIAGNOSTICS)Log.i("INAIRWidgetShot","Save result forwarded; saved="+saved+"; mode="+mode+"; request="+id);
                            privilege.showPodWidgetScreenshotResult(id,saved,mode);
                        } else if(BuildConfig.DIAGNOSTICS)Log.i("INAIRWidgetShot","Save feedback skipped: app deck/display/connection gate; request="+id);
                    });
                }
                @Override public void onPodScreenScreenshotCaptured(int id,byte[] image){
                    // Widgets closed: the helper captured the Pod's own round screen.
                    if(externalDisplayConnected||privilege==null||!privilege.isConnected()
                            ||!WidgetScreenshotSettings.enabled(ControlOverlayService.this))return;
                    WidgetScreenshotStore.saveAsync(ControlOverlayService.this,image,saved->{
                        if(!externalDisplayConnected&&privilege!=null&&privilege.isConnected()){
                            int mode=saved?WidgetScreenshotNotice.feedbackMode(ControlOverlayService.this):WidgetScreenshotFeedback.TEXT;
                            if(BuildConfig.DIAGNOSTICS)Log.i("INAIRWidgetShot","Pod screen save result forwarded; saved="+saved+"; mode="+mode+"; request="+id);
                            privilege.showPodWidgetScreenshotResult(id,saved,mode);
                        }
                    });
                }
                @Override public void onPodWidgetNavigationRequest(String expected,int action,int page,int[] ordered){
                    if(!podWidgetDeckVisible||podWidgetPage!=WidgetPages.SHORTCUTS||externalDisplayConnected||privilege==null||!privilege.isConnected())return;
                    WidgetNavigationSettings.apply(ControlOverlayService.this,expected,action,page,ordered);
                    privilege.setPodWidgetDeckPages(AppPreferences.getEnabledWidgetPageIds(ControlOverlayService.this));schedulePodWidgetRefresh();
                }

                @Override public void onPodWidgetDeckOrderChanged(int[] expectedPages, int[] orderedPages) {
                    if (!podWidgetDeckVisible || podWidgetPage != WidgetPages.SHORTCUTS || externalDisplayConnected
                            || privilege == null || !privilege.isConnected()) return;
                    AppPreferences.applyWidgetShortcutOrder(ControlOverlayService.this, expectedPages, orderedPages);
                    // Acknowledge accepted moves or reconcile a stale request with the app's authoritative order.
                    privilege.setPodWidgetDeckPages(AppPreferences.getEnabledWidgetPageIds(ControlOverlayService.this));
                    cancelPodWidgetRefresh(); main.post(refreshPodWidgetDeckAction);
                }
                @Override public void onPodWidgetDeckResetOrder(int[] expectedPages){
                    if(!podWidgetDeckVisible||podWidgetPage!=WidgetPages.SHORTCUTS||externalDisplayConnected||privilege==null||!privilege.isConnected())return;
                    AppPreferences.resetWidgetPageOrder(ControlOverlayService.this,expectedPages);
                    privilege.setPodWidgetDeckPages(AppPreferences.getEnabledWidgetPageIds(ControlOverlayService.this));schedulePodWidgetRefresh();
                }
                @Override public void onPodMediaSeek(String identity,int fraction){
                    if(podWidgetDeckVisible&&podWidgetPage==1&&!externalDisplayConnected&&privilege!=null&&privilege.isConnected())
                        privilege.seekMedia(identity,fraction);
                }
                @Override public void onPodMediaControlBound(String token,int action){
                    if(podWidgetDeckVisible&&podWidgetPage==1&&!externalDisplayConnected&&privilege!=null&&privilege.isConnected())
                        privilege.controlMedia(token,action);
                }
                @Override public void onPodMediaSeekBound(String token,String identity,int fraction){
                    if(podWidgetDeckVisible&&podWidgetPage==1&&!externalDisplayConnected&&privilege!=null&&privilege.isConnected())
                        privilege.seekMedia(token,identity,fraction);
                }

                @Override public void onSketchSettingsChanged(int brushSize,
                        int eraserSize, int brushColor, int backgroundColor,
                        int lastMenu, boolean eraserSelected) {
                    AppPreferences.setSketchSettings(ControlOverlayService.this,
                            brushSize, eraserSize, brushColor, backgroundColor, lastMenu);
                }

                @Override public void onSketchDocumentChanged(byte[] imagePng) {
                    SketchDocumentStore.saveAsync(ControlOverlayService.this, imagePng);
                }

                @Override
                public void onDisplayModeMenuVisibilityChanged(
                        boolean visible, int displayId, int dismissReason) {
                    displayModeMenuVisible = visible;
                    if (visible) {
                        suppressNativeGestureBannerUntil = Long.MAX_VALUE;
                    } else {
                        suppressNativeGestureBannerUntil = SystemClock.uptimeMillis() + 1800L;
                    }
                }

                @Override public void onDisplayModeDpadChanged(boolean enabled) {
                    AppPreferences.setDisplayModeDpadEnabled(
                            ControlOverlayService.this, enabled);
                }

                @Override
                public void onDisplayModeResult(String title, String detail, int displayId) {
                    modeBanner.showDisplayModeResult(title, detail, displayId);
                }

                @Override public void onWindowDistanceSaved(float distance) {
                    // The bridge committed the preference before acknowledging the helper.
                }
            };

    private final Runnable privilegeStateListener = this::onPrivilegeStateChanged;

    public static void startControllerNative(Context context) {
        AppPreferences.setControllerRequested(context, true);
        context.startForegroundService(new Intent(context, ControlOverlayService.class)
                .setAction(ACTION_NATIVE));
    }

    public static void resumeController(Context context,
            AppPreferences.ControllerState state) {
        AppPreferences.setControllerRequested(context, true);
        String action = state == AppPreferences.ControllerState.ACTIVE
                ? ACTION_ACTIVE : ACTION_NATIVE;
        context.startForegroundService(new Intent(context, ControlOverlayService.class)
                .setAction(action));
    }

    public static void stopController(Context context) {
        AppPreferences.setControllerRequested(context, false);
        BootRecoveryCoordinator.stopped(context);
        context.startService(new Intent(context, ControlOverlayService.class)
                .setAction(ACTION_STOP));
    }

    public static void restoreAfterBoot(Context context) {
        AppPreferences.setControllerRequested(context, true);
        context.startForegroundService(new Intent(context, ControlOverlayService.class)
                .setAction(ACTION_BOOT_RESTORE));
    }

    static void recoverController(Context context) {
        if (!AppPreferences.isControllerRequested(context)) return;
        context.startForegroundService(new Intent(context, ControlOverlayService.class)
                .setAction(ACTION_WATCHDOG_RECOVER));
    }

    public static void refreshDisplayPolicy(Context context) {
        if (!running) return;
        context.startService(new Intent(context, ControlOverlayService.class)
                .setAction(ACTION_REFRESH_DISPLAY_POLICY));
    }

    public static void refreshWidgetDeckPolicy(Context context) {
        if (!running) return;
        context.startService(new Intent(context, ControlOverlayService.class)
                .setAction(ACTION_REFRESH_WIDGET_DECK_POLICY));
    }

    /** The Wallpaper settings changed in the app (already pushed to the helper): redraw the Pod page. */
    public static void refreshWallpaper(Context context) {
        if (!running) return;
        context.startService(new Intent(context, ControlOverlayService.class).setAction(ACTION_REFRESH_WALLPAPER));
    }

    public static void refreshHomeButtonPolicy(Context context) {
        if (!running) return;
        context.startService(new Intent(context, ControlOverlayService.class)
                .setAction(ACTION_REFRESH_HOME_POLICY));
    }

    public static void refreshFeedbackPolicy(Context context) {
        PrivilegeBridge bridge = PrivilegeBridge.get(context);
        if (bridge.isConnected()) pushFeedbackPolicy(context, bridge);
        if (!running) return;
        context.startService(new Intent(context, ControlOverlayService.class)
                .setAction(ACTION_REFRESH_FEEDBACK_POLICY));
    }

    public static void toggleDisplayModePanel(Context context) {
        if (!running) return;
        context.startService(new Intent(context, ControlOverlayService.class)
                .setAction(ACTION_TOGGLE_DISPLAY_MODE));
    }

    public static boolean isRunning() {
        return running;
    }

    static boolean isInputReady() {
        ControlOverlayService service = instance;
        return service != null && running && service.controllerInputReady
                && !service.controllerSession.isStopRequested()
                && AppPreferences.isControllerRequested(service)
                && service.privilege != null && service.privilege.isConnected()
                && service.privilegeConnectionIdentity == service.privilege.getConnectionIdentity();
    }

    /** Read-only presentation of the existing owner; never creates a connection owner. */
    static WidgetStartupProgress widgetStartupProgress(Context context) {
        AppPreferences.PrivilegeMode mode=AppPreferences.getPrivilegeMode(context);
        if(mode==AppPreferences.PrivilegeMode.NONE)return WidgetStartupProgress.CHOOSE_ACCESS;
        if(!AppPreferences.isStartOnBootEnabled(context))return WidgetStartupProgress.AUTOMATIC_START_OFF;
        if(!AppPreferences.isControllerRequested(context))return WidgetStartupProgress.SERVICE_OFF;
        ControlOverlayService service=instance;
        if(service==null||!running)return WidgetStartupProgress.WAIT_SERVICE;
        if(service.controllerSession.isStopRequested())return WidgetStartupProgress.SERVICE_OFF;
        PrivilegeBridge bridge=service.privilege;
        if(bridge==null)return WidgetStartupProgress.WAIT_SERVICE;
        boolean connected=bridge.startupAccessAttached(mode);
        return WidgetStartupProgress.access(mode==AppPreferences.PrivilegeMode.ROOT,connected,
                bridge.startupAccessDenied(mode),bridge.isShizukuProviderWaiting(),bridge.isShizukuRetryPaused(),
                service.controllerInputReady&&service.privilegeConnectionIdentity==bridge.getConnectionIdentity(),
                service.readinessProbe.isExhausted());
    }
    private void reportWidgetStartupProgress(){
        if(Build.VERSION.SDK_INT>=34)RootlessWidgetActivity.progressChanged();
    }

    static void retryInputReadiness() {
        ControlOverlayService service = instance;
        if (service == null || !running) return;
        service.readinessProbe.retryOnRequest();
        service.confirmInputReadiness();
    }

    static void handoffStandardWidgets(WidgetStartupHandoff.Host host){
        ControlOverlayService service=instance;
        if(service!=null&&running){long queued=SystemClock.elapsedRealtime();service.main.post(()->{
            if(BuildConfig.DIAGNOSTICS)Log.i(TAG,"Standard timing host_queue_ms="+(SystemClock.elapsedRealtime()-queued));
            service.beginStandardWidgetHandoff(host);
        });}
    }
    static void cancelStandardWidgets(WidgetStartupHandoff.Host host){
        ControlOverlayService service=instance;
        if(service!=null){if(Looper.myLooper()==Looper.getMainLooper())service.cancelStandardWidgetHandoff(host);
            else service.main.post(()->service.cancelStandardWidgetHandoff(host));}
    }

    static PodWidgetDeckActivity.DeckState widgetPreviewState() {
        ControlOverlayService current = instance;
        return current == null
                ? PodWidgetDeckActivity.DeckState.empty()
                : current.snapshotPodDeckState();
    }

    private static boolean utilityMainThread(){return android.os.Looper.myLooper()==android.os.Looper.getMainLooper();}
    static boolean beginUtilitiesPreview(Object owner,int mode) {
        ControlOverlayService current=instance;
        if(!utilityMainThread()||current==null||!UtilitiesPreviewOwnership.modeAllowed(mode))return false;
        boolean already=current.utilitiesPreview.owns(owner);
        if(!current.utilitiesPreview.acquire(owner))return false;
        if(!already&&PodWidgetDeckWindowView.isSoundUtility(current.podSensorMode))current.podSoundPaused=true; // Never resume Pod microphone merely by leaving this page.
        if(!already||current.utilitiesPreviewMode!=mode){
            current.stopPodSensors();current.utilitiesPreviewMode=mode;
            current.updateUtilitySensorRegistration();
        }
        return true;
    }
    static void endUtilitiesPreview(Object owner) {
        ControlOverlayService current=instance;
        if(!utilityMainThread()||current==null||!current.utilitiesPreview.owns(owner))return;
        current.levelReadings.cancelZero();
        if(PodWidgetDeckWindowView.isSoundUtility(current.podSensorMode))current.podSoundPaused=true;
        current.utilitiesPreview.release(owner);current.utilitiesPreviewMode=0;
        current.stopPodSensors();current.updateUtilitySensorRegistration();
    }
    static PodWidgetDeckActivity.DeckState utilitiesPreviewState(Object owner) {
        ControlOverlayService current=instance;
        return utilityMainThread()&&current!=null&&current.utilitiesPreview.owns(owner)
                ?current.snapshotNonBluetoothPage(false):PodWidgetDeckActivity.DeckState.empty();
    }
    static boolean utilitiesPreviewAction(Object owner,int action) {
        ControlOverlayService current=instance;
        if(!utilityMainThread()||current==null||!current.utilitiesPreview.owns(owner)
                ||!UtilitiesPreviewOwnership.actionAllowed(current.utilitiesPreviewMode,action))return false;
        if(action==PodWidgetDeckWindowView.ACTION_SENSOR_CALIBRATE){
            if(current.levelReadings.snapshot(SystemClock.elapsedRealtimeNanos(),current.podSensorListening).relative())current.levelReadings.clearZero();
            else current.levelReadings.requestZero(SystemClock.elapsedRealtimeNanos());
        }else{
            float fresh=current.magneticReadings.snapshot(SystemClock.elapsedRealtimeNanos(),current.podMagneticRegistered,false).strength();
            if(Float.isNaN(current.podMagneticBaseline)){if(Float.isFinite(fresh))current.podMagneticBaseline=fresh;}
            else {current.podMagneticBaseline=Float.NaN;current.podMagneticMinimum=fresh;current.podMagneticMaximum=fresh;}
        }
        return true;
    }
    /** The app changed the Magnetometer settings: apply the response now and re-arm the alert. */
    static void magnetSettingsChanged(){
        ControlOverlayService current=instance;
        if(!utilityMainThread()||current==null)return;
        current.magneticReadings.smoothing(MagnetLayout.smoothingNs(AppPreferences.getMagnetResponse(current)));
        current.magnetAlert.reset();
        current.schedulePodWidgetRefresh();
    }
    static boolean resetUtilitiesMagnet(Object owner){
        ControlOverlayService current=instance;
        if(!utilityMainThread()||current==null||!current.utilitiesPreview.owns(owner)||current.utilitiesPreviewMode!=4)return false;
        current.resetPodMagneticSession();return true;
    }

    static void setExternalWidgetPreview(Context context, boolean visible, int page) {
        if (!running) return;
        context.startService(new Intent(context, ControlOverlayService.class)
                .setAction(ACTION_EXTERNAL_WIDGET_PREVIEW)
                .putExtra(EXTRA_VISIBLE, visible)
                .putExtra(EXTRA_PAGE, page));
    }

    /** Same-process, visible Activity path. The Activity supplies its current mode/field for repeats. */
    static boolean timeToolActivityAction(int action,int expectedMode,int expectedField) {
        ControlOverlayService current=instance;
        if(!utilityMainThread()||current==null||!running||current.externalDisplayConnected)return false;
        if(action==6||action==7){
            if(expectedMode!=1||current.podTimeMode!=expectedMode||current.timerSelectedField!=expectedField
                    ||expectedField<0||expectedField>2||current.timerRunning)return false;
        }else if(action!=1&&action!=2&&action!=4&&action!=5&&(action<10||action>12))return false;
        current.handlePodWidgetAction(action);
        return true;
    }

    static void dispatchWidgetPreviewAction(Context context, int action) {
        if (!running) return;
        context.startService(new Intent(context, ControlOverlayService.class)
                .setAction(ACTION_WIDGET_DECK_ACTION)
                .putExtra(EXTRA_WIDGET_ACTION, action));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        RemoteCastNotificationService.addStatusListener(mediaSourcesChanged);
        WidgetPageResumeStore.prepare(this);
        ShizukuAutomationAuth.forgetRemovedKey(this);  // Also when Toolkit's own pages stay closed
        widgetPageResume=new WidgetPageResumeStore(this);
        // Migrate intent before runtime/upgrade status can change.
        AppPreferences.setControllerRequested(this, AppPreferences.isControllerRequested(this));
        BootDiagnostics.captureLatestProcessExit(this);
        BootDiagnostics.record(this, "controller_service_created", "process="
                + android.os.Process.myPid());
        if (AppPreferences.detectPackageUpdate(this)) {
            AppPreferences.requestNativeFallback(this);
            Log.i(TAG, "Package update detected; requiring Native recovery");
        }
        running = true;
        instance = this;
        privilege = PrivilegeBridge.get(this);
        AndroidWidgetStore.get(this).addContentListener(androidWidgetContentChanged);
        widgetWakeRelay = new WidgetWakeRelay(this,
                () -> privilege != null && (WidgetWakeSettings.enabled(this)||AppPreferences.isWidgetDeckEnabled(this)),
                event -> {
                    // The deck stops drawing while the Pod screen is off and redraws when it's back on.
                    if(event==PodWidgetWakeMonitor.EVENT_SLEEP)cancelPodWidgetRefresh();
                    else if(event==PodWidgetWakeMonitor.EVENT_WAKE)schedulePodWidgetRefresh();
                    if(event==PodWidgetWakeMonitor.EVENT_SLEEP)closePodBluetoothSettings(false);
                    if(event==PodWidgetWakeMonitor.EVENT_SLEEP&&!new PodWidgetWakeState(this).awake()){
                        cancelWidgetDrop();
                        widgetPageResume.dismiss();cancelBootWidgetRequest();
                    }
                    privilege.notifyPodWidgetWakeEvent(event);
                });
        widgetWakeRelay.start();
        // Keep running for accessibility services the user marked (event-driven; needs Shizuku or Root).
        accessibilityKeepRunning = new AccessibilityKeepRunning(this, privilege);
        accessibilityKeepRunning.start();
        magneticReadings.smoothing(MagnetLayout.smoothingNs(AppPreferences.getMagnetResponse(this)));
        podVolume=new PodVolumeController(this,this::schedulePodWidgetRefresh,
                ()->privilege.performPodVolumeHaptic(),()->privilege.performPodVolumeBoundaryHaptic());
        podSoundMeter = new SoundMeter(this, new SoundMeter.Listener() {
            @Override public void onLevel(float estimatedDb, float minimumDb, float maximumDb) {
                onLevel(estimatedDb, minimumDb, maximumDb, estimatedDb, 0d);
            }

            @Override public void onLevel(float estimatedDb, float minimumDb, float maximumDb, float bufferDb,
                    double seconds) {
                podSoundUnavailableReason = 0;
                podSoundDb = estimatedDb;
                podSoundMinimumDb = minimumDb;
                podSoundMaximumDb = maximumDb;
                podSoundLastReadingAt = SystemClock.elapsedRealtime();
                // The Meter Settings average; Not clipped (over range) readings, and not just after a tap on
                // that page (a finger on the Pod screen is loud right at its microphone).
                // Each buffer's own level and length, so the average is a true 3 s Leq.
                if (podSoundStatus != SoundMeter.STATUS_OVERLOAD && podSoundLastReadingAt >= podSoundAverageHoldUntil) {
                    if (seconds > 0d) podSoundAverage.add(podSoundLastReadingAt, bufferDb, seconds);
                    else podSoundAverage.add(podSoundLastReadingAt, estimatedDb);
                }
                updateSoundAlert(estimatedDb);
            }

            @Override public void onStatus(int status) {
                podSoundStatus = status;
                // Over range keeps the reading (marked "Over range" for a second after the last clipped buffer).
                if (status == SoundMeter.STATUS_OVERLOAD) podSoundOverloadAt = SystemClock.elapsedRealtime();
                if (status != SoundMeter.STATUS_READY && status != SoundMeter.STATUS_OVERLOAD
                        && status != SoundMeter.STATUS_FEEDBACK_SUPPRESSED) {
                    podSoundContinuity.incrementAndGet();
                    soundAlertPolicy.breakContinuity();
                    podSoundAverage.reset(); // An interrupted reading never mixes into the average
                    if (!(status == SoundMeter.STATUS_IDLE && podSoundPaused)) {
                        podSoundDb = Float.NaN;
                    }
                }
            }

            @Override public void onInput(int input, int sampleRate) {
                podSoundInput = input;
                Log.i(TAG, "Sound Meter input " + SoundInputChoice.longName(input) + " " + sampleRate + " Hz");
            }

            @Override public void onUnavailable(int reason) {
                podSoundUnavailableReason = reason;
                podSoundStatus = SoundMeter.STATUS_IDLE;
                podSoundDb = Float.NaN;
                podSoundContinuity.incrementAndGet();
                soundAlertPolicy.breakContinuity();
                int accessGeneration = podMicrophoneAccessGeneration;
                int feedbackGeneration = podSoundFeedbackGeneration;
                main.post(() -> {
                    if (accessGeneration == podMicrophoneAccessGeneration
                            && feedbackGeneration == podSoundFeedbackGeneration
                            && podSoundUnavailableReason == reason
                            && !podSoundMeter.isRunning()) {
                        releasePodMicrophoneAppOp("capture unavailable");
                    }
                });
            }
        });
        privilegeWasConnected = privilege.isConnected();
        SketchDocumentStore.snapshot(this);
        modeBanner = new ExternalModeBanner(this);
        wifiStatusMonitor=new PodWifiStatus.Monitor(this,this::schedulePodWidgetRefresh);
        externalDisplayMonitor = new ExternalDisplayMonitor(this,
                this::onExternalDisplayChanged, true);
        externalDisplayConnected = externalDisplayMonitor.start();
        WidgetSetupHandoff.displayEdge(this,externalDisplayConnected);
        widgetSetupCoordinator=new WidgetSetupCoordinator(this,main,
                ()->AppPreferences.isControllerRequested(this)&&!controllerSession.isStopRequested(),
                ()->externalDisplayConnected&&ExternalDisplayMonitor.isExternalOrMiracastActive(this),
                ()->externalDisplayConnected, // Connected as far as the monitor's events say
                new WidgetSetupCoordinator.Transport(){
                    public boolean connected(){return controllerInputReady&&privilege!=null&&privilege.isConnected();}
                    public void call(int action,long request,long deadline,java.util.function.Consumer<String> result){
                        privilege.androidWidgetSetup(action,request,deadline,result);
                    }
                });
        privilege.addGestureListener(gestureListener);
        privilege.addStateListener(privilegeStateListener);
        LegacyGeminiWidget.remove(this); // Builds 657-664 bound a hidden Gemini widget; 665 doesn't.
        createNotificationChannel();
        startWaitingForeground("Preparing gesture controller…");
        // onCreate runs before the incoming action can record Start Service.
        // Arm the bridge only after an accepted start initializes its requested state.
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_NATIVE : intent.getAction();
        if ((intent == null || ACTION_WATCHDOG_RECOVER.equals(action))
                && !AppPreferences.isControllerRequested(this)) {
            beginExplicitStop("recovery ignored: service not requested");
            return START_NOT_STICKY;
        }
        if (ACTION_BOOT_RESTORE.equals(action) || ACTION_WATCHDOG_RECOVER.equals(action)) {
            BootDiagnostics.record(this, "controller_service_start", String.valueOf(action));
        }
        if (ACTION_EXTERNAL_WIDGET_PREVIEW.equals(action)) {
            externalWidgetPreviewVisible = intent != null
                    && intent.getBooleanExtra(EXTRA_VISIBLE, false);
            externalWidgetPreviewPage = intent == null ? 0
                    : Math.max(0, Math.min(WidgetPages.COUNT - 1, intent.getIntExtra(EXTRA_PAGE, 0)));
            if (!externalWidgetPreviewVisible && !podWidgetDeckVisible) {
                pauseWidgetRuntime("External Widget Preview left foreground");
            }
            updatePodSensorRegistration();
            return START_STICKY;
        }
        if (ACTION_WIDGET_DECK_ACTION.equals(action)) {
            if (!podWidgetDeckVisible && !externalWidgetPreviewVisible) {
                Log.w(TAG, "Ignored background Widget Deck action");
                return START_STICKY;
            }
            if (intent != null) {
                handlePodWidgetAction(intent.getIntExtra(EXTRA_WIDGET_ACTION, -1));
            }
            return START_STICKY;
        }
        if (ACTION_REFRESH_DISPLAY_POLICY.equals(action)) {
            applyDisplayPolicyChange();
            return START_STICKY;
        }
        if (ACTION_REFRESH_WIDGET_DECK_POLICY.equals(action)) {
            applyWidgetDeckPolicy();
            return START_STICKY;
        }
        if (ACTION_REFRESH_WALLPAPER.equals(action)) {
            schedulePodWidgetRefresh();
            return START_STICKY;
        }
        if (ACTION_REFRESH_HOME_POLICY.equals(action)) {
            pushHomeButtonPolicy();
            return START_STICKY;
        }
        if (ACTION_REFRESH_FEEDBACK_POLICY.equals(action)) {
            gestureModeToast.cancel();
            pushFeedbackPolicy();
            return START_STICKY;
        }
        if (ACTION_TOGGLE_DISPLAY_MODE.equals(action)) {
            if (isInputReady()) {
                privilege.setDisplayModeDpadEnabled(
                        AppPreferences.isDisplayModeDpadEnabled(this));
                privilege.toggleDisplayModeMenu();
            } else {
                // This request belongs to this interaction, not a future reconnect.
                retryInputReadiness();
                StartupFeedback.show(feedbackRenderContext(this), privilege.isConnected());
            }
            return START_STICKY;
        }
        if (ACTION_REOPEN.equals(action) && !isInputReady()) {
            retryInputReadiness();
            StartupFeedback.show(feedbackRenderContext(this), privilege.isConnected());
            if (requestedRawState != RawPodInputController.STATE_STOPPED
                    || !AppPreferences.isControllerRequested(this)) return START_STICKY;
            // A surviving notification may recreate this service. Restore Native
            // monitoring, never replay the unavailable Custom-mode request later.
            action = ACTION_NATIVE;
        }
        if (ACTION_PREVIEW_WIDGET_DECK.equals(action)) {
            pendingWidgetDeckPreview = true;
            requestedRawState = RawPodInputController.STATE_NATIVE;
        }
        if (ACTION_STOP.equals(action)) {
            modeBanner.hide();
            BootDiagnostics.record(this, "controller_service_stopped", "explicit user stop");
            beginExplicitStop("explicit user stop");
            return START_NOT_STICKY;
        }
        bootRestore = ACTION_BOOT_RESTORE.equals(action)
                || BootRecoveryCoordinator.awaitingReadiness(this);
        controllerSession.beginStart();
        AppPreferences.setControllerRequested(this, true);
        forceNativeAfterPrivilegeLoss |= AppPreferences.isNativeFallbackPending(this);
        requestedRawState = ACTION_ACTIVE.equals(action) || ACTION_REOPEN.equals(action)
                ? RawPodInputController.STATE_ACTIVE : RawPodInputController.STATE_NATIVE;
        if (bootRestore || forceNativeAfterPrivilegeLoss) {
            requestedRawState = RawPodInputController.STATE_NATIVE;
            AppPreferences.setBootTargetState(this, AppPreferences.ControllerState.NATIVE);
        }
        if (requestedRawState == RawPodInputController.STATE_ACTIVE
                && !customGesturesAllowed()) {
            requestedRawState = RawPodInputController.STATE_NATIVE;
            AppPreferences.setBootTargetState(this, AppPreferences.ControllerState.NATIVE);
            pendingNativeSafetyMessage =
                    "Connect an external display or start Pod Miracast";
            Log.i(TAG, "Starting safely in Native mode because no external display is active");
        }
        requestSent = false;
        controllerStateSynced = false;
        controllerStateSyncPending = false;
        controllerStateSyncGeneration++;
        invalidateInputReadiness();
        privilegeWaitStartedAt = SystemClock.elapsedRealtime();
        setControllerState(AppPreferences.ControllerState.STARTING);
        main.removeCallbacks(renewLeaseAction);
        main.post(renewLeaseAction);
        controllerSession.connectOnce(AppPreferences.isControllerRequested(this),
                () -> privilege.connectSelected(false));
        syncPodBluetooth();
        handlePrivilegeState();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (voiceCommands != null) { voiceCommands.close(); voiceCommands = null; }
        RemoteCastNotificationService.removeStatusListener(mediaSourcesChanged);
        podAccessRecovery.cancel();main.removeCallbacks(openPodAccessAfterLoss);
        main.removeCallbacks(relayWidgetDropAction);
        gestureModeToast.cancel();
        if(shakeWatcher!=null)shakeWatcher.setActive(false);
        if(accessibilityKeepRunning!=null)accessibilityKeepRunning.stop();
        if(widgetSetupCoordinator!=null)widgetSetupCoordinator.close();
        if(podDebugging!=null)podDebugging.close();
        if(podSettings!=null)podSettings.close();
        releaseTimeToolsAwake();
        if(podCamera!=null)podCamera.close();
        closePodBluetoothSettings(false);
        closePodBluetoothPairing();
        if(podBluetooth!=null)podBluetooth.close();
        if(privilege!=null)privilege.setPodBluetoothListener(null);
        if(podAccessControls!=null)podAccessControls.close();
        cancelWidgetDrop();
        if (widgetWakeRelay != null) widgetWakeRelay.close();
        widgetWakeRelay = null;
        if(podVolume!=null)podVolume.close();
        if(wifiStatusMonitor!=null)wifiStatusMonitor.stop();
        resetPodWifiPanel();
        NetworkCastMedia.visible(this, false);
        AndroidWidgetStore.get(this).removeContentListener(androidWidgetContentChanged);
        AndroidWidgetStore.get(this).visible("deck", false);
        BootDiagnostics.record(this, "controller_service_destroyed",
                controllerSession.isStopRequested() ? "explicit stop" : "unexpected/service lifecycle");
        running = false;
        if (privilege != null) privilege.setControllerForeground(false);
        if (instance == this) instance = null;
        requestedRawState = RawPodInputController.STATE_STOPPED;
        invalidateInputReadiness();
        main.removeCallbacks(reconnectAction);
        main.removeCallbacks(renewLeaseAction);
        cancelPodWidgetRefresh();
        cancelBootWidgetRequest();
        stopPodSensors();
        stopPodSoundMeter();
        if (externalDisplayMonitor != null) externalDisplayMonitor.stop();
        removeLocalWindows();
        if (modeBanner != null) modeBanner.hide();
        if (privilege != null) {
            privilege.removeGestureListener(gestureListener);
            privilege.removeStateListener(privilegeStateListener);
            if (controllerSession.isStopRequested()) {
                privilege.setRawGestureState(RawPodInputController.STATE_STOPPED);
                privilege.hideController();
            } else {
                Log.i(TAG, "App service ended without Stop Service; privileged controller remains latched");
            }
        }
        if (controllerSession.isStopRequested()) {
            setControllerState(AppPreferences.ControllerState.STOPPED);
        }
        super.onDestroy();
    }

    /**
     * Stops custom input only after the privileged helper has synchronously released
     * its evdev grabs. Ending the Android service before this acknowledgement can leave
     * the Pod touchscreen/Home keys owned by a daemon helper until its next reconnect.
     */
    private void beginExplicitStop(String reason) {
        gestureModeToast.cancel();
        final int stopTicket = controllerSession.beginStop();
        if (stopTicket < 0) return;
        if (voiceCommands != null) { voiceCommands.close(); voiceCommands = null; }  // Nothing heard acts after Stop
        AppPreferences.setControllerRequested(this, false);
        if(widgetSetupCoordinator!=null)widgetSetupCoordinator.cancel();
        if(widgetPageResume!=null)widgetPageResume.dismiss();
        BootRecoveryCoordinator.stopped(this);
        cancelWidgetDrop();
        cancelBootWidgetRequest();
        BootRecoveryJob.cancel(this);
        if (privilege != null) privilege.cancelAutomaticRecovery();
        requestedRawState = RawPodInputController.STATE_STOPPED;
        requestSent = false;
        bootRestore = false;
        forceNativeAfterPrivilegeLoss = false;
        invalidateInputReadiness();
        pendingWidgetDeckPreview = false;
        main.removeCallbacks(reconnectAction);
        main.removeCallbacks(renewLeaseAction);
        cancelPodWidgetRefresh();
        setControllerState(AppPreferences.ControllerState.STOPPED);
        removeLocalWindows();
        if (modeBanner != null) modeBanner.hide();
        pauseWidgetRuntime("Stop Service");
        stopPodSensors();
        stopPodSoundMeter();
        Log.i(TAG, "Waiting for privileged helper to restore INAIR defaults: " + reason);
        if (privilege != null && privilege.isConnected()) {
            privilege.setRawGestureState(RawPodInputController.STATE_STOPPED,
                    accepted -> {
                        if (accepted) finishExplicitStop(stopTicket,
                                "helper acknowledged native input release");
                        else stopDetachedHelper(stopTicket, "helper rejected stop");
                    });
            main.postDelayed(() -> {
                stopDetachedHelper(stopTicket, "helper acknowledgement timed out");
            }, EXPLICIT_STOP_TIMEOUT_MS);
        } else {
            stopDetachedHelper(stopTicket, "helper Binder disconnected");
        }
    }

    private void stopDetachedHelper(int stopTicket, String reason) {
        if (!controllerSession.isPendingStop(stopTicket)) return;
        if (privilege != null) privilege.stopDetachedController();
        finishExplicitStop(stopTicket, "unconfirmed daemon stop requested: " + reason);
    }

    private void finishExplicitStop(int stopTicket, String reason) {
        if (!controllerSession.finishStop(stopTicket)) return;
        requestedRawState = RawPodInputController.STATE_STOPPED;
        main.removeCallbacks(reconnectAction);
        main.removeCallbacks(renewLeaseAction);
        setControllerState(AppPreferences.ControllerState.STOPPED);
        if (modeBanner != null) modeBanner.hide();
        Log.i(TAG, "Finishing Stop Service: " + reason);
        BootDiagnostics.record(this, "controller_stop_finished", reason);
        // System text toast: no privileged helper, overlay permission or touch window.
        // Do not promise restoration on a timeout merely because shutdown finalized.
        Toast.makeText(getApplicationContext(),
                reason.startsWith("unconfirmed")
                        ? "Stop requested. Helper input release could not be confirmed."
                        : StandbyShortcutSettings.enabled(this)
                            ? "Toolkit service stopped\nCenter + hold Volume, then release to start while helper access remains available."
                            : "Toolkit service stopped\nPress Start service to use Toolkit controls.",
                Toast.LENGTH_LONG).show();
        stopSelf();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level == TRIM_MEMORY_RUNNING_LOW
                || level == TRIM_MEMORY_RUNNING_CRITICAL
                || level >= TRIM_MEMORY_MODERATE) {
            BootDiagnostics.record(this, "controller_memory_pressure", "level=" + level);
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private boolean usesRawPodController() {
        return privilege.getBackend() == PrivilegeBridge.Backend.SHIZUKU
                || privilege.getBackend() == PrivilegeBridge.Backend.SUI
                || privilege.getBackend() == PrivilegeBridge.Backend.ROOT;
    }

    private void handlePodWidgetAction(int action) {
        if(LgRemotePanel.token(action)){
            if(widgetTvRemote!=null && podWidgetPageUsable(WidgetPages.TV_REMOTE))widgetTvRemote.act(action);
            return;
        }
        if(action==MediaSourcePicker.OPEN_REMOTE){openMediaRemote();return;}
        if(SketchImageExport.action(action)){
            if(podWidgetDeckVisible&&podWidgetPage==5/* Sketchpad */&&!externalDisplayConnected)
                SketchImageExport.saveAsync(this,action==SketchImageExport.SAVE_TRANSPARENT);
            return;
        }
        if(action==1903){
            if(!podWidgetDeckVisible||podWidgetPage!=WidgetPages.REMOTE_CONTROLS
                    ||externalDisplayConnected||privilege==null||!privilege.isConnected())return;
            boolean enabled=!WidgetScreenAwakeSettings.remoteControlsEnabled(this);
            WidgetScreenAwakeSettings.setRemoteControls(this,enabled);
            privilege.configureRemoteControlsKeepAwake(enabled);schedulePodWidgetRefresh();return;
        }
        if (action >= AndroidWidgetControls.RESIZE_BEGIN && action <= AndroidWidgetControls.RESIZE_CANCEL
                && (!podWidgetDeckVisible || podWidgetPage != AndroidWidgetStore.PAGE || externalDisplayConnected
                    || privilege == null || !privilege.isConnected())) return;
        if(action==UtilitiesAwakeControl.ACTION){
            if(!podWidgetDeckVisible||podWidgetPage!=3||!UtilityToolArc.launcher(podSensorMode)
                    ||externalDisplayConnected||privilege==null||!privilege.isConnected())return;
            boolean enabled=!WidgetScreenAwakeSettings.utilitiesEnabled(this);
            WidgetScreenAwakeSettings.setUtilities(this,enabled);
            privilege.configureUtilitiesKeepAwake(enabled);schedulePodWidgetRefresh();return;
        }
        if(action==PodAccessState.SHIZUKU||action==PodAccessState.ROOT){
            // Controls must originate through the current helper's typed page-session route.
            return;
        }
        if(action==PodCameraWidget.TOGGLE||action==PodCameraWidget.PHOTO||action==PodCameraWidget.RETRY
                ||action==PodCameraWidget.ALLOW||action==PodCameraWidget.NOT_NOW
                ||action==PodCameraWidget.RECORD||action==PodCameraWidget.PAUSE
                ||action>=PodCameraWidget.PICTURE&&action<=PodCameraWidget.SIZE
                ||PodCameraWidget.pictureSet(action)){
            syncPodCamera();if(podCamera!=null)podCamera.action(action);return;
        }
        if(action>=PodDebuggingWidget.TOGGLE&&action<=PodDebuggingWidget.KEEP_AWAKE||action>=PodDebuggingWidget.CLIENT_BASE&&action<PodDebuggingWidget.CLIENT_BASE+PodDebuggingWidget.CLIENT_ROWS){
            syncPodDebugging();if(podDebugging!=null)podDebugging.action(action);return;
        }
        if (action == ClockShortcuts.CAST) {
            if (!podWidgetDeckVisible || podWidgetPage != 0 || externalDisplayConnected
                    || privilege == null) return;
            privilege.openPodCastPage(result -> {
                if (!PodCastNavigator.OPENED.equals(result) && !PodCastNavigator.CANCELLED.equals(result))
                    Toast.makeText(this, result, Toast.LENGTH_LONG).show();
            });
            return;
        }
        if(action==ClockShortcuts.WIFI || action==ClockShortcuts.WIFI_CLOSE || PodWifiPanel.isAction(action)){
            handlePodWifiAction(action);return;
        }
        if(action>=PodVolumeArc.ACTION_SET_BASE&&action<=PodVolumeArc.ACTION_SET_BASE+100
                ||action==PodVolumeArc.ACTION_MUTE||action==PodVolumeArc.ACTION_UP||action==PodVolumeArc.ACTION_DOWN){
            if(podVolume==null||!podWidgetDeckVisible||podWidgetPage!=2||externalDisplayConnected
                    ||privilege==null||!privilege.isConnected())return;
            if(action==PodVolumeArc.ACTION_MUTE)podVolume.toggleMute();
            else if(action==PodVolumeArc.ACTION_UP||action==PodVolumeArc.ACTION_DOWN)podVolume.step(action==PodVolumeArc.ACTION_UP?1:-1);
            else podVolume.setPercent(action-PodVolumeArc.ACTION_SET_BASE);
            return;
        }
        if(PodWallpaperLayout.isAction(action)){handleWallpaperAction(action);return;}
        if(action>=101&&action<=106){if(privilege!=null)privilege.controlMedia(action-100);return;}
        if(action>=80&&action<=MediaSourcePicker.DECLINE || MediaSourcePicker.confirmation(action) || WebOsWidgetPicker.token(action)){
            ManualMediaAddress.Kind receiver=RemoteCastNotificationService.pickerAction(action);
            if(receiver!=null)openMediaSetup(receiver);
            cancelPodWidgetRefresh();main.post(refreshPodWidgetDeckAction);return;
        }
        if(SoundMeterLayout.isAction(action)){ // Sound Meter gear and its Meter Settings page
            handlePodSoundSettingsAction(action);updatePodSensorRegistration();schedulePodWidgetRefresh();return;
        }
        if(MagnetLayout.isAction(action)){ // Magnetometer gear, ALERT button and Magnetometer Settings
            handlePodMagnetSettingsAction(action);updatePodSensorRegistration();schedulePodWidgetRefresh();return;
        }
        long now = SystemClock.elapsedRealtime();
        switch (action) {
            case AndroidWidgetControls.MENU, AndroidWidgetControls.BACK, AndroidWidgetControls.NARROWER,
                    AndroidWidgetControls.WIDER, AndroidWidgetControls.SHORTER, AndroidWidgetControls.TALLER,
                    AndroidWidgetControls.REMOVE_ASK, AndroidWidgetControls.REMOVE, AndroidWidgetControls.MENU_VALUE,
                    AndroidWidgetControls.MENU_HANDLES, AndroidWidgetControls.EXIT,
                    AndroidWidgetControls.RESIZE_BEGIN, AndroidWidgetControls.RESIZE_END, AndroidWidgetControls.RESIZE_CANCEL ->
                    AndroidWidgetStore.get(this).handleAction(action);
            // Cancel's place holds the page's note when nothing waits: a tap there starts setup, as before.
            case AndroidWidgetControls.SETUP_CANCEL, PodWidgetDeckWindowView.ACTION_ANDROID_WIDGET_HELP -> {
                if (action == AndroidWidgetControls.SETUP_CANCEL) {
                    if (WidgetSetupHandoff.waitingUntil(this, WidgetSetupHandoff.TARGET_WIDGET) != 0L) {
                        cancelSetupWait(WidgetSetupHandoff.TARGET_WIDGET);
                        break;
                    }
                    // A Cancel from a picture whose wait has just ended or moved: nothing to cancel, nothing to start.
                    if (WidgetSetupHandoff.shownWaitingRecently(WidgetSetupHandoff.TARGET_WIDGET, WidgetSetupHandoff.CANCEL_GRACE_MS)) break;
                }
                WidgetSetupHandoff.request(this);
                if (externalDisplayConnected) WidgetSetupHandoff.notifyConnected(this);
                if(widgetSetupCoordinator!=null)widgetSetupCoordinator.kick();
            }
            case PodWidgetDeckWindowView.ACTION_TIME_TIMER -> podTimeMode = 1;
            case PodWidgetDeckWindowView.ACTION_TIME_STOPWATCH -> podTimeMode = 2;
            case PodWidgetDeckWindowView.ACTION_TIME_CLOCK -> podTimeMode = 0;
            case PodWidgetDeckWindowView.ACTION_TIME_TOGGLE -> {
                if (podTimeMode == 1) {
                    if (timerRunning) {
                        timerRemainingMs = Math.max(0L,
                                timerRemainingMs - (now - timerStartedAt));
                        timerRunning = false;
                    } else {
                        if (timerRemainingMs <= 0L) break;
                        if (timerTotalMs <= 0L) timerTotalMs = timerRemainingMs;
                        timerStartedAt = now;
                        timerRunning = true;
                    }
                } else if (podTimeMode == 2) {
                    if (stopwatchRunning) {
                        stopwatchElapsedMs += now - stopwatchStartedAt;
                        stopwatchRunning = false;
                    } else {
                        stopwatchStartedAt = now;
                        stopwatchRunning = true;
                    }
                }
            }
            case PodWidgetDeckWindowView.ACTION_TIME_RESET -> {
                if (podTimeMode == 1) {
                    timerRemainingMs = 0L;
                    timerTotalMs = 0L;
                    timerRunning = false;
                } else if (podTimeMode == 2) {
                    stopwatchElapsedMs = 0L;
                    stopwatchRunning = false;
                }
            }
            case PodWidgetDeckWindowView.ACTION_TIME_MINUS -> {
                if (podTimeMode != 1 || timerRunning) break;
                timerRemainingMs = Math.max(0L,
                        currentTimerRemaining(now) - timerFieldStep());
                timerTotalMs = timerRemainingMs;
                timerStartedAt = now;
            }
            case PodWidgetDeckWindowView.ACTION_TIME_PLUS -> {
                if (podTimeMode != 1 || timerRunning) break;
                timerRemainingMs = Math.min(TIMER_MAX_MS,
                        currentTimerRemaining(now) + timerFieldStep());
                timerTotalMs = timerRemainingMs;
                timerStartedAt = now;
            }
            case PodWidgetDeckWindowView.ACTION_TIMER_SELECT_HOURS -> {
                if (!timerRunning) timerSelectedField = 0;
            }
            case PodWidgetDeckWindowView.ACTION_TIMER_SELECT_MINUTES -> {
                if (!timerRunning) timerSelectedField = 1;
            }
            case PodWidgetDeckWindowView.ACTION_TIMER_SELECT_SECONDS -> {
                if (!timerRunning) timerSelectedField = 2;
            }
            case PodWidgetDeckWindowView.ACTION_SENSOR_OPEN_COMPASS -> openPodUtility(1);
            case PodWidgetDeckWindowView.ACTION_COMPASS_GUIDE -> {
                podSensorMode = PodWidgetDeckWindowView.MODE_COMPASS_GUIDE;
                podCompassNorthMenu = false;
            }
            // The north dropdown. A choice only counts while the menu this service drew is open.
            case PodWidgetDeckWindowView.ACTION_COMPASS_NORTH_MENU -> { if (podSensorMode == 1) podCompassNorthMenu = true; }
            case PodWidgetDeckWindowView.ACTION_COMPASS_MAGNETIC -> {
                if (podCompassNorthMenu) CompassNorthSettings.setTrueNorth(this, false);
                podCompassNorthMenu = false;
            }
            case PodWidgetDeckWindowView.ACTION_COMPASS_TRUE -> {
                if (podCompassNorthMenu) {
                    CompassNorthSettings.setTrueNorth(this, true);
                    compassDeclinationTriedAt = 0L;
                    refreshCompassDeclination(SystemClock.elapsedRealtime());
                }
                podCompassNorthMenu = false;
            }
            case PodWidgetDeckWindowView.ACTION_COMPASS_NORTH_CLOSE -> podCompassNorthMenu = false;
            case PodWidgetDeckWindowView.ACTION_SENSOR_OPEN_LEVEL -> openPodUtility(2);
            case PodWidgetDeckWindowView.ACTION_SENSOR_OPEN_SOUND -> openPodUtility(3);
            case PodWidgetDeckWindowView.ACTION_SENSOR_OPEN_MAGNET -> openPodUtility(4);
            case PodWidgetDeckWindowView.ACTION_SENSOR_SELECT_COMPASS -> podSensorMode = 5;
            case PodWidgetDeckWindowView.ACTION_SENSOR_SELECT_LEVEL -> podSensorMode = 6;
            case PodWidgetDeckWindowView.ACTION_SENSOR_SELECT_SOUND -> podSensorMode = 7;
            case PodWidgetDeckWindowView.ACTION_SENSOR_SELECT_MAGNET -> podSensorMode = 8;
            case PodWidgetDeckWindowView.ACTION_SENSOR_BACK -> {
                // The page change a voice command just made sends Utilities back before it reports the new page;
                // that one keeps the tool the command opened. A Back after the page change is the user's.
                if (voiceToolPending && SystemClock.uptimeMillis() < voiceToolUntil && podSensorMode != 0) {
                    pushPodToolModes(true);
                } else resetPodUtilityToLauncher();
            }
            case PodWidgetDeckWindowView.ACTION_METER_PAUSE_TOGGLE -> {
                if (podSensorMode == 3 && !Float.isNaN(podSoundDb)) {
                    podSoundPaused = !podSoundPaused;
                    if (podSoundPaused) pausePodSoundMeter();
                    Log.i(TAG, "Sound Meter " + (podSoundPaused ? "paused" : "resumed"));
                } else if (podSensorMode == 4 && (podMagneticPaused || Float.isFinite(
                        magneticReadings.snapshot(SystemClock.elapsedRealtimeNanos(),
                                podMagneticRegistered, false).strength()))) {
                    podMagneticPaused = !podMagneticPaused;
                    if (!podMagneticPaused) magneticReadings.reset();
                    Log.i(TAG, "Magnetometer "
                            + (podMagneticPaused ? "paused" : "resumed"));
                }
            }
            case PodWidgetDeckWindowView.ACTION_SOUND_RESET -> {
                if (podSoundMeter != null) podSoundMeter.resetRange();
                podSoundMinimumDb = Float.NaN;
                podSoundMaximumDb = Float.NaN;
            }
            case PodWidgetDeckWindowView.ACTION_SOUND_FIX_PERMISSION ->
                    repairSoundMeterPermission();
            case PodWidgetDeckWindowView.ACTION_SOUND_WEIGHTING -> changePodSoundWeighting();
            case PodWidgetDeckWindowView.ACTION_MAGNET_BASELINE -> {
                // Ignore the pause exemption: baselines require a genuinely fresh
                // sample, not a frozen or expired measurement.
                float freshStrength = magneticReadings.snapshot(SystemClock.elapsedRealtimeNanos(),
                        podMagneticSensor != null, false).strength();
                if (Float.isNaN(podMagneticBaseline)) {
                    if (podSensorMode == 4 && Float.isFinite(freshStrength)) {
                        podMagneticBaseline = freshStrength;
                        magnetAlert.reset(); // Alerts now measure from the baseline
                        Log.i(TAG, "Magnetometer baseline set at " + podMagneticBaseline + " uT");
                    }
                } else {
                    podMagneticBaseline = Float.NaN;
                    podMagneticMinimum = freshStrength;
                    podMagneticMaximum = freshStrength;
                    podMagneticAutoReference = freshStrength; // Measure from here until a new baseline
                    magnetAlert.reset();
                    Log.i(TAG, "Magnetometer baseline and range reset");
                }
            }
            case PodWidgetDeckWindowView.ACTION_SENSOR_CALIBRATE -> {
                LevelReadings.Reading level = levelReadings.snapshot(SystemClock.elapsedRealtimeNanos(),
                        podSensorListening && podSensorRegisteredMode == 2);
                if (level.relative()) {
                    levelReadings.clearZero();
                    Log.i(TAG, "Bubble level restored to automatic absolute mode");
                } else if (podSensorMode == 2 && !level.calibrating()) {
                    levelReadings.requestZero(SystemClock.elapsedRealtimeNanos());
                }
            }
            default -> { return; }
        }
        if(podWidgetPage==7)publishPodTimeToolState();
        updatePodSensorRegistration();
        schedulePodWidgetRefresh();
    }

    /** A voice command's page change to Utilities until the helper reports it (1.5 s at most). */
    private boolean voiceToolPending;
    private long voiceToolUntil;

    /** Opens a Utilities tool: 1 compass, 2 bubble level, 3 Sound Meter, 4 magnetometer (as its launcher tile does). */
    private void openPodUtility(int mode) {
        switch (mode) {
            case 1 -> { podSensorMode = 1; podCompassNorthMenu = false; }
            case 2 -> podSensorMode = 2;
            case 3 -> {
                podSensorMode = 3;
                podSoundPaused = false;
                soundAlertPolicy.breakContinuity();
            }
            case 4 -> {
                podSensorMode = 4;
                podMagneticPaused = false;
                podMagneticAlertBand = 0;
                resetPodMagneticSession();
            }
            default -> { }
        }
    }

    private long currentTimerRemaining(long now) {
        return timerRunning
                ? Math.max(0L, timerRemainingMs - (now - timerStartedAt))
                : timerRemainingMs;
    }

    private void pauseWidgetRuntime(String reason) {
        if(widgetTvRemote!=null)widgetTvRemote.visible(false);
        if(irPageFlip!=null)irPageFlip.update(null);
        closePodBluetoothPairing();
        closePodBluetoothSettings(false);
        if(podDebugging!=null)podDebugging.visible(false);
        podSettingsSession=0;
        if(podSettings!=null)podSettings.visible(false);
        releaseTimeToolsAwake();
        if(podCamera!=null)podCamera.visible(false);
        if(podBluetooth!=null)podBluetooth.visible(false);
        bluetoothForeground=false;
        if(wifiStatusMonitor!=null)wifiStatusMonitor.stop();
        resetPodWifiPanel();
        NetworkCastMedia.visible(this, false);
        RemoteCastNotificationService.pickerAction(81);
        AndroidWidgetStore.get(this).visible("deck", false);
        long now = SystemClock.elapsedRealtime();
        boolean paused = false;
        if (timerRunning) {
            timerRemainingMs = Math.max(0L,
                    timerRemainingMs - (now - timerStartedAt));
            timerRunning = false;
            paused = true;
        }
        if (stopwatchRunning) {
            stopwatchElapsedMs += Math.max(0L, now - stopwatchStartedAt);
            stopwatchRunning = false;
            paused = true;
        }
        if (paused) Log.i(TAG, reason + "; paused Widget Deck time tools");
    }

    private long timerFieldStep() {
        return timerSelectedField == 0 ? 60L * 60_000L
                : timerSelectedField == 2 ? 1000L : 60_000L;
    }

    private PodWidgetDeckActivity.DeckState snapshotPodDeckState() { return snapshotPodDeckState(true); }
    private PodWidgetDeckActivity.DeckState snapshotPodDeckState(boolean includeHostStatus) {
        PodWidgetDeckActivity.DeckState state = snapshotNonBluetoothPage(includeHostStatus);
        if (podBluetooth != null) state.withBluetooth(podBluetooth.uiState());
        return state;
    }

    // Full sheets, general previews and Bluetooth Input use snapshotPodDeckState.
    // A single unrelated page has no Bluetooth rows or labels to draw.
    private PodWidgetDeckActivity.DeckState snapshotNonBluetoothPage(boolean includeHostStatus) {
        PodWifiStatus.Snapshot wifi=includeHostStatus?(wifiStatusMonitor==null?PodWifiStatus.read(this):wifiStatusMonitor.snapshot()):null;
        if(includeHostStatus&&privilege!=null)privilege.configurePodWidgetWifiStatus(wifi);
        long now = SystemClock.elapsedRealtime();
        long timerValue = currentTimerRemaining(now);
        if (timerRunning && timerValue <= 0L) {
            timerRunning = false;
            timerRemainingMs = 0L;
        }
        long stopwatchValue = stopwatchElapsedMs
                + (stopwatchRunning ? now - stopwatchStartedAt : 0L);
        long timeValue = podTimeMode == 1 ? timerValue : stopwatchValue;
        boolean timeRunning = podTimeMode == 1 ? timerRunning : stopwatchRunning;
        long nowNs = SystemClock.elapsedRealtimeNanos();
        CompassReadings.Reading compass = compassReadings.snapshot(nowNs,
                podRotationRegistered || magneticCompassHeading(), podMagneticRegistered);
        // True north adds the saved declination; without one the heading stays magnetic (the page says so).
        boolean trueNorth = CompassNorthSettings.trueNorth(this);
        float declination = CompassNorthSettings.declination(this);
        if (trueNorth && !Float.isFinite(declination) && activeUtilityMode() == 1) refreshCompassDeclination(now);
        float shownHeading = CompassNorth.apply(compass.heading(), trueNorth, declination);
        LevelReadings.Reading level = levelReadings.snapshot(nowNs,
                podSensorListening && podSensorRegisteredMode == 2);
        MagneticReadings.Reading magnetic = magneticReadings.snapshot(nowNs,
                podMagneticSensor != null && (podMagneticRegistered || (podMagneticPaused&&!utilitiesPreview.active())), (podMagneticPaused&&!utilitiesPreview.active()));
        return new PodWidgetDeckActivity.DeckState(
                podTimeMode, timeValue, timeRunning, timerSelectedField, activeUtilityMode(),
                shownHeading, level.pitch(), level.roll(), podSensorAccuracy, level.relative(),
                level.calibrating(), level.stable() ? 100f : 0f, level.edge(),
                podSoundDb, podSoundMinimumDb, podSoundMaximumDb,
                podSoundUnavailableReason,
                checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED,
                PodWidgetDeckWindowView.isSoundUtility(activeUtilityMode()) ? podSoundPaused
                        : PodWidgetDeckWindowView.isMagnetUtility(activeUtilityMode()) && (podMagneticPaused&&!utilitiesPreview.active()),
                magnetic.strength(), magnetic.x(), magnetic.y(), magnetic.z(),
                magnetic.accuracy(), podMagneticBaseline,
                Float.isNaN(podMagneticMinimum) ? magnetic.strength() : podMagneticMinimum,
                Float.isNaN(podMagneticMaximum) ? magnetic.strength() : podMagneticMaximum)
                .withLevelGeometry(level.geometry())
                .withLevelPlacementReminder(levelPlacementReminder.visible(activeUtilityMode()==2
                        && ((podWidgetDeckVisible&&!externalDisplayConnected&&podWidgetPage==3)
                        ||(externalWidgetPreviewVisible&&externalWidgetPreviewPage==3)),level.geometry(),
                        Float.isFinite(level.absoluteRoll())
                                ||level.geometry()==LevelReadoutOrientation.SIDE_POSITIVE,now))
                .withCompass(compass)
                .withCompassView(magneticCompassHeading() ? podCompassView : LevelReadoutOrientation.FACE_UP)
                .withCompassNorth(trueNorth, declination,
                        podCompassNorthMenu && activeUtilityMode() == 1 && !utilitiesPreview.active())
                .withCompassGuide(activeUtilityMode() == PodWidgetDeckWindowView.MODE_COMPASS_GUIDE
                        ? compassCalibration.snapshot(nowNs, podRotationRegistered, podMagneticRegistered, compass)
                        : CompassCalibrationFeedback.Reading.empty())
                .withTimerTotal(timerTotalMs)
                .withUtilityStatus(level.status(), magnetic.status())
                .withSoundStatus(podSoundStatus)
                .withSoundInput(podSoundInput != SoundInputChoice.UNKNOWN ? podSoundInput
                        : SoundInputChoice.RAW)
                .withSoundWeighting(AppPreferences.getSoundMeterWeighting(this))
                .withSoundSettings(AppPreferences.getSoundMeterResponse(this), podSoundCalibrationShown(),
                        podSoundAverage.average(SystemClock.elapsedRealtime()))
                .withSoundOverRange(SystemClock.elapsedRealtime() - podSoundOverloadAt < SOUND_OVER_RANGE_SHOW_MS)
                .withSoundHighPitch(AppPreferences.isSoundMeterTrebleBoost(this))
                .withMagnetSettings(AppPreferences.getMagnetAlert(this), AppPreferences.getMagnetResponse(this),
                        magnetReference(), Float.isFinite(podMagneticBaseline))
                .withWifiStatus(wifi)
                .withVolume(podVolume==null?PodVolumeController.read(this):podVolume.snapshot())
                .withWifiBrowser(podWifi==null?new PodWifiBrowser.State():podWifi.snapshot())
                .withCamera(podCamera==null?new PodCameraWidget.State():podCamera.state)
                .withPodSettings(podSettings==null?PodSettingsState.initial():podSettings.snapshot());
    }
    private boolean podAccessControlsAvailable(){
        return podWidgetDeckVisible&&podWidgetPage==WidgetPages.CONTROLS&&!externalDisplayConnected
                &&privilege!=null&&privilege.isConnected()&&AppPreferences.isControllerRequested(this);
    }
    private void syncPodAccessControls(){
        boolean available=podAccessControlsAvailable();
        if(available&&podAccessControls==null)podAccessControls=new PodAccessDeckController(this,privilege,new PodAccessDeckController.Host(){
            public boolean available(){return podAccessControlsAvailable();}
            public void frame(Object owner,long session,long revision,int[] targets,byte[] png){
                if(available())privilege.updatePodAccessPanel(owner,session,revision,targets,png);
            }
            public void directory(Object owner,long session,long revision){
                if(podWidgetDeckVisible&&podWidgetPage==WidgetPages.CONTROLS&&!externalDisplayConnected&&privilege!=null)
                    privilege.updatePodAccessPanel(owner,session,revision,null,null);
            }
            public void exit(){if(privilege!=null)privilege.hidePodWidgetDeck();}
            public void back(){
                if(available())privilege.showPodWidgetDeckPage(WidgetPages.POD_SETTINGS,renderPodWidgetDeck(new String[0]));
            }
        });
        if(podAccessControls!=null)podAccessControls.visibility(available);
    }
    private void publishPodTimeToolState() {
        if(!podWidgetDeckVisible||podWidgetPage!=7||podWidgetDeckOpenedWithExternal||externalDisplayConnected
                ||privilege==null||!privilege.isConnected()||podWidgetObservedHelper!=privilege.getConnectionIdentity()
                ||podWidgetObservedSession<=0)return;
        podTimeToolRevision=Math.max(podTimeToolRevision+1,SystemClock.elapsedRealtimeNanos());
        boolean stateRunning=podTimeMode==2?stopwatchRunning:timerRunning;
        if(podTimeToolPublishedMode!=podTimeMode||podTimeToolPublishedField!=timerSelectedField
                ||podTimeToolPublishedRunning!=stateRunning){
            podTimeToolContextRevision=podTimeToolRevision;
            podTimeToolPublishedMode=podTimeMode;
            podTimeToolPublishedField=timerSelectedField;
            podTimeToolPublishedRunning=stateRunning;
        }
        long value=podTimeMode==2?stopwatchElapsedMs:currentTimerRemaining(SystemClock.elapsedRealtime());
        privilege.updatePodTimeToolState(podWidgetObservedHelper,podWidgetObservedSession,podTimeToolRevision,
                podTimeMode,timerSelectedField,Math.max(0L,value),stateRunning);
    }

    private void syncTimeToolsAwake() {
        boolean hold=TimeToolAwakePolicy.hold(podWidgetPage,podTimeMode,timerRunning,
                currentTimerRemaining(SystemClock.elapsedRealtime()),stopwatchRunning,
                podWidgetDeckVisible&&!podWidgetDeckOpenedWithExternal,externalDisplayConnected,
                privilege!=null&&privilege.isConnected()&&AppPreferences.isControllerRequested(this),!running);
        if(!hold){releaseTimeToolsAwake();return;}
        if(timeToolsAwakeLease==null)timeToolsAwakeLease=new PodDebuggingAwakeLease(this,main);
        timeToolsAwakeLease.update(true);
    }
    private void releaseTimeToolsAwake() {
        if(timeToolsAwakeLease!=null)timeToolsAwakeLease.close();
        timeToolsAwakeLease=null;
    }

    private boolean podSettingsShown() {
        return podWidgetDeckVisible && (podWidgetPage==WidgetPages.POD_SETTINGS||podWidgetPage==WidgetPages.WIDGET_SETUP)
                && !podWidgetDeckOpenedWithExternal
                && !externalDisplayConnected && privilege!=null && privilege.isConnected()
                && AppPreferences.isControllerRequested(this);
    }
    private void syncPodSettings() {
        boolean shown=podSettingsShown();
        if(shown&&podSettings==null)podSettings=new PodSettingsController(this,this::publishPodSettings);
        if(podSettings!=null)podSettings.visible(shown);
        if(!shown)podSettingsSession=0;
    }
    private void publishPodSettings() {
        if(!podSettingsShown()||podSettings==null||podSettingsSession<=0)return;
        PodSettingsState state=podSettings.snapshot();
        PodWidgetDeckActivity.DeckState snapshot=snapshotNonBluetoothPage(true);
        snapshot.withPodSettings(state);
        podSettingsRevision=Math.max(podSettingsRevision+1,SystemClock.elapsedRealtimeNanos());
        // The hub or its Widget setup child, whichever is showing.
        int page=podWidgetPage==WidgetPages.WIDGET_SETUP?WidgetPages.WIDGET_SETUP:WidgetPages.POD_SETTINGS;
        privilege.updatePodSettingsWidget(privilege.getConnectionIdentity(),podSettingsSession,podSettingsRevision,
                state,PodWidgetDeckActivity.renderPage(this,new String[0],"",snapshot,page));
    }

    /** Utilities back to its main screen (the tool icons); also used when the Utilities page is left. */
    private void resetPodUtilityToLauncher() {
        podSensorMode = 0;
        podCompassNorthMenu = false;
        levelReadings.cancelZero();
        podSoundPaused = false;
        podMagneticPaused = false;
        soundAlertPolicy.breakContinuity();
        podMagneticAlertBand = 0;
    }

    /**
     * Changing pages (volume buttons, swipe, jump) shows every widget on its main screen next time. The
     * helper sends Utilities back itself, but only when its own copy of the screen was right; this also covers a
     * helper that came back from a Pod wake on the main screen. Bluetooth and Wireless debugging reset when hidden.
     */
    private void leavePodWidgetPage(int page) {
        if (page == 3 && podSensorMode != 0) {
            resetPodUtilityToLauncher();
            pushPodToolModes(true);
        }
        if (page == WidgetPages.WALLPAPER) {
            WallpaperStore store = WallpaperStore.get(this);
            if (store.menuOpen || store.removeArmed) {
                store.menuOpen = false;
                store.removeArmed = false;
                if (privilege != null && privilege.isConnected()) store.push(privilege, false, false);
            }
        }
    }

    // Last Timer/Stopwatch tab and Utilities screen sent to the helper (its touch handling follows them).
    private int pushedPodTimeMode = -1, pushedPodSensorMode = -1;
    private long pushedPodToolModesAt;

    /** Sends the drawn tool screens when they changed, when forced (deck shown) and every 2 s while the deck shows. */
    private void pushPodToolModes(boolean force) {
        if (privilege == null || !privilege.isConnected()) return;
        long now = SystemClock.uptimeMillis();
        int time = Math.max(0, Math.min(2, podTimeMode));
        int sensor = Math.max(0, Math.min(PodWidgetDeckWindowView.MODE_MAGNET_SETTINGS, podSensorMode));
        if (!force && time == pushedPodTimeMode && sensor == pushedPodSensorMode
                && now - pushedPodToolModesAt < PodToolModeSync.REFRESH_MS) return;
        pushedPodTimeMode = time;
        pushedPodSensorMode = sensor;
        pushedPodToolModesAt = now;
        privilege.setPodWidgetToolModes(time, sensor);
    }

    /**
     * Cancel on the Android Widget or Wallpaper page while its setup waits for a display: drops only that page's
     * request (a TV remote or another page's request stays). Nothing when that page isn't waiting.
     */
    /**
     * A Cancel tap from the helper with the setup request its page showed when the finger went down: Cancel ends only
     * that request; a request that ended or was replaced since is left alone, and nothing new starts from its picture.
     * No wait shown: the tap was on the page's own note, which starts setup as a tap on that page does.
     */
    private void handlePodSetupCancel(int page, long shown) {
        if (!podWidgetDeckVisible || podWidgetPage != page) return;
        boolean wallpaper = page == WidgetPages.WALLPAPER;
        String target = wallpaper ? WidgetSetupHandoff.TARGET_WALLPAPER : WidgetSetupHandoff.TARGET_WIDGET;
        int outcome = SetupCancelPolicy.decide(shown, WidgetSetupHandoff.waitingToken(this, target));
        if (outcome == SetupCancelPolicy.CANCEL) { cancelSetupWait(target); return; }
        if (outcome == SetupCancelPolicy.IGNORE) {
            android.util.Log.i("INAIRWidgetSetup", "Setup Cancel from an older picture ignored target=" + target);
            schedulePodWidgetRefresh();
            return;
        }
        if (wallpaper && WallpaperStore.get(this).hasPhoto()) return;  // Only the choose-photo page has that place
        handlePodWidgetAction(wallpaper ? PodWallpaperLayout.ACTION_CHOOSE : PodWidgetDeckWindowView.ACTION_ANDROID_WIDGET_HELP);
    }

    private void cancelSetupWait(String target){
        if(WidgetSetupHandoff.waitingUntil(this,target)==0L)return;
        if(widgetSetupCoordinator!=null)widgetSetupCoordinator.cancel();
        else WidgetSetupHandoff.clear(this);
        android.util.Log.i("INAIRWidgetSetup","Setup wait cancelled on the Pod target="+target);
        schedulePodWidgetRefresh();
    }

    /** The Wallpaper page's + (choose on the external display), long-press menu and its choices. */
    private void handleWallpaperAction(int action){
        if(!podWidgetDeckVisible||podWidgetPage!=WidgetPages.WALLPAPER||privilege==null||!privilege.isConnected())return;
        WallpaperStore store=WallpaperStore.get(this);
        boolean photo=false,framing=false;
        boolean armed=store.removeArmed;
        store.removeArmed=false;
        switch(action){
            // Cancel's place holds the page's note when nothing waits: a tap there chooses a photo, as before.
            case PodWallpaperLayout.ACTION_CHOOSE, PodWallpaperLayout.ACTION_CHANGE, PodWallpaperLayout.ACTION_CANCEL_SETUP -> {
                if(action==PodWallpaperLayout.ACTION_CANCEL_SETUP){
                    if(WidgetSetupHandoff.waitingUntil(this,WidgetSetupHandoff.TARGET_WALLPAPER)!=0L){
                        cancelSetupWait(WidgetSetupHandoff.TARGET_WALLPAPER);break;
                    }
                    // A Cancel from a picture whose wait has just ended or moved: nothing to cancel, nothing to start.
                    if(WidgetSetupHandoff.shownWaitingRecently(WidgetSetupHandoff.TARGET_WALLPAPER,WidgetSetupHandoff.CANCEL_GRACE_MS))break;
                    if(store.hasPhoto())break;  // Only the choose-photo page has that place
                }
                store.menuOpen=false;
                WidgetSetupHandoff.request(this,WidgetSetupHandoff.TARGET_WALLPAPER);
                // Change photo shows the choose-photo page and its hint like Add; the current photo stays until a new one.
                if(action==PodWallpaperLayout.ACTION_CHANGE&&store.hasPhoto()&&WidgetSetupHandoff.wallpaper(this)
                        &&WidgetSetupHandoff.token(this)!=0)store.beginChange(WidgetSetupHandoff.deadline(this));
                if(externalDisplayConnected)WidgetSetupHandoff.notifyConnected(this);
                if(widgetSetupCoordinator!=null)widgetSetupCoordinator.kick();
            }
            case PodWallpaperLayout.ACTION_KEEP -> {
                // Back to the current photo; a waiting photo request is dropped.
                if(store.changeUntil!=0L){
                    store.endChange("keep current photo");
                    if(WidgetSetupHandoff.wallpaper(this)&&WidgetSetupHandoff.token(this)!=0){
                        if(widgetSetupCoordinator!=null)widgetSetupCoordinator.cancel();
                        else WidgetSetupHandoff.clear(this);
                    }
                }
            }
            case PodWallpaperLayout.ACTION_MENU -> store.menuOpen=store.hasPhoto();
            case PodWallpaperLayout.ACTION_MENU_CLOSE -> store.menuOpen=false;
            case PodWallpaperLayout.ACTION_FILL -> { store.setFit(PodWallpaperLayout.FIT_FILL); framing=true; }
            case PodWallpaperLayout.ACTION_WHOLE -> { store.setFit(PodWallpaperLayout.FIT_WHOLE); framing=true; }
            case PodWallpaperLayout.ACTION_BLACK -> { if(store.fit()==PodWallpaperLayout.FIT_WHOLE)store.setSurround(PodWallpaperLayout.SURROUND_BLACK); }
            case PodWallpaperLayout.ACTION_BLUR -> { if(store.fit()==PodWallpaperLayout.FIT_WHOLE)store.setSurround(PodWallpaperLayout.SURROUND_BLUR); }
            case PodWallpaperLayout.ACTION_DIM -> store.setDim(PodWallpaperLayout.nextDim(store.dim()));
            case PodWallpaperLayout.ACTION_RESET -> { store.resetFraming(); framing=true; store.menuOpen=false; }
            case PodWallpaperLayout.ACTION_PREFERRED -> {
                AppPreferences.setPreferredHomeWidget(this,AppPreferences.WidgetPage.WALLPAPER);
                pushHomeButtonPolicy();
                store.menuOpen=false;
            }
            case PodWallpaperLayout.ACTION_REMOVE -> {
                // First tap asks ("Tap again to remove"), a second tap removes; the page then shows + again.
                if(armed){store.removePhoto();photo=true;framing=true;}
                else store.removeArmed=true;
            }
            default -> { }
        }
        store.push(privilege,photo,framing);
        schedulePodWidgetRefresh();
    }

    private void syncPodDebugging(){
        boolean shown=podWidgetDeckVisible&&podWidgetPage==WidgetPages.DEBUGGING&&!externalDisplayConnected
                &&privilege!=null&&privilege.isConnected();
        if(shown&&podDebugging==null)podDebugging=new PodDebuggingController(this,privilege::wirelessDebugging,()->{
            if(!podWidgetDeckVisible||podWidgetPage!=WidgetPages.DEBUGGING||externalDisplayConnected||privilege==null||!privilege.isConnected())return;
            PodWidgetDeckActivity.DeckState snapshot=snapshotNonBluetoothPage(true);snapshot.debugging=podDebugging.state;
            privilege.configureWidgetKeepAwake(WidgetScreenAwakeSettings.enabled(this));
            privilege.updatePodDebuggingWidget(podDebugging.state.shape(),PodWidgetDeckActivity.renderPage(this,new String[0],"",snapshot,WidgetPages.DEBUGGING));
        });
        if(podDebugging!=null)podDebugging.visible(shown);
    }
    private boolean podBluetoothShown(){
        return podWidgetDeckVisible&&podWidgetPage==WidgetPages.BLUETOOTH_MOUSE&&!externalDisplayConnected
                &&privilege!=null&&privilege.isConnected()&&AppPreferences.isControllerRequested(this);
    }
    private void syncPodBluetooth(){
        boolean shown=podBluetoothShown();
        // A receiver paired earlier finds the Pod's mouse again before the page is opened.
        if(podBluetooth==null&&(shown||privilege!=null&&AppPreferences.isControllerRequested(this)
                &&BluetoothMouseController.permissions(this)&&BluetoothMouseTransport.remembersReceiver(this))){
            podBluetooth=new BluetoothMouseController(this,new BluetoothMouseController.Host(){
                @Override public void changed(){publishPodBluetooth();}
                @Override public void settings(boolean guide){openPodBluetoothSettings(guide);}
                @Override public boolean prepareConnection(){
                    if(!podBluetoothShown()||!BluetoothMouseController.permissions(ControlOverlayService.this))return false;
                    bluetoothForeground=true;
                    try{startControllerForeground(requestedRawState==RawPodInputController.STATE_NATIVE);return true;}
                    catch(RuntimeException denied){bluetoothForeground=false;return false;}
                }
                @Override public void removeDevice(String address,java.util.function.IntConsumer done){
                    PrivilegeBridge bridge=privilege;
                    if(bridge==null){done.accept(-1);return;}
                    new Thread(()->done.accept(bridge.removePodBluetoothBond(address)),"PodBluetoothRemove").start();
                }
                @Override public void declinePairing(String address){
                    PrivilegeBridge bridge=privilege;
                    if(bridge==null)return;
                    new Thread(()->bridge.declinePodBluetoothPairing(address),"PodBluetoothDecline").start();
                }
                @Override public String identityAddress(String address){
                    PrivilegeBridge bridge=privilege;
                    return bridge==null?null:bridge.podBluetoothIdentity(address);
                }
                @Override public void haptic(int type){
                    PrivilegeBridge bridge=privilege;
                    if(bridge!=null)bridge.performPodBluetoothHaptic(type);
                }
                @Override public void holdHaptic(){
                    PrivilegeBridge bridge=privilege;
                    if(bridge!=null)bridge.performPodBluetoothHoldHaptic();
                }
                @Override public void microphone(boolean on,boolean ask,java.util.function.Consumer<Boolean> ready){
                    preparePodVoice(on,ask,ready);
                }
                @Override public void awake(){
                    PrivilegeBridge bridge=privilege;
                    if(bridge!=null)bridge.reportPodListening();
                }
                @Override public void setAudio(String address,boolean enabled,java.util.function.IntConsumer done){
                    PrivilegeBridge bridge=privilege;
                    if(bridge==null){done.accept(-1);return;}
                    BluetoothAudioRouting.submit(()->done.accept(BluetoothAudioRouting.update(ControlOverlayService.this,address,enabled,
                            (profile,restore)->bridge.changePodAudioProfile(address,profile,restore))));
                }
                @Override public void setBluetooth(boolean enabled,java.util.function.IntConsumer done){
                    PrivilegeBridge bridge=privilege;
                    if(bridge==null){done.accept(-1);return;}
                    new Thread(()->done.accept(bridge.setPodBluetoothEnabled(enabled)),"PodBluetoothRadio").start();
                }
            });
            privilege.setPodBluetoothListener(new PrivilegeBridge.PodBluetoothListener(){
                @Override public void onTouch(long page,long receiver,long revision,int generation,long sequence,
                        long time,boolean valid,boolean cancelled,int[] ids,float[] xs,float[] ys){
                    PodBluetoothPairingPopup pairing=podBluetoothPairing;
                    if(pairing!=null){
                        if(pairing.current(page,receiver))pairing.offer(revision,generation,sequence,time,valid,cancelled,ids,xs,ys);
                        return;
                    }
                    PodBluetoothSettingsPopup popup=podBluetoothSettings;
                    if(popup!=null){
                        if(popup.current(page,receiver))popup.offer(generation,sequence,time,valid,cancelled,ids,xs,ys);
                        return;
                    }
                    BluetoothMouseController controller=podBluetooth;
                    if(controller!=null)controller.frame(page,receiver,generation,sequence,time,valid,cancelled,ids,xs,ys);
                }
                @Override public void onControl(long page,long receiver,long revision,int action){
                    if(podBluetoothPairing==null&&podBluetoothSettings==null&&podBluetoothShown()&&podBluetooth!=null)podBluetooth.action(page,receiver,revision,action);
                    else if(BuildConfig.DIAGNOSTICS)Log.i("INAIRBtTap","app ignored action="+action+" pairingPopup="+(podBluetoothPairing!=null)
                            +" settingsPopup="+(podBluetoothSettings!=null)+" deck="+podWidgetDeckVisible
                            +" page="+(podWidgetPage==WidgetPages.BLUETOOTH_MOUSE)+" external="+externalDisplayConnected
                            +" helper="+(privilege!=null&&privilege.isConnected())+" controller="+(podBluetooth!=null));
                }
            });
        }
        PodBluetoothSettingsPopup popup=podBluetoothSettings;
        if(popup!=null&&(!shown||popup.owner!=privilege.getConnectionIdentity()))closePodBluetoothSettings(false);
        if(podBluetooth!=null&&(!shown||podBluetoothSettings==null))podBluetooth.visible(shown);
        syncPodBluetoothPairing();
        if(!shown){
            bluetoothForeground=false;
            if(privilege!=null)privilege.configurePodBluetooth(0,0,0,false,false,false,0,null);
        }
    }
    /** Android lets Toolkit use the microphone without a visible window only while its microphone service runs. */
    private int podVoiceGeneration;
    /** Voice wants the microphone, its foreground service was started for it, and the recognizer may start. */
    private boolean podVoiceReady, podVoiceWanted, podVoiceService;
    private void preparePodVoice(boolean on,boolean ask,java.util.function.Consumer<Boolean> ready){
        PrivilegeBridge bridge=privilege;
        int generation=on&&podVoiceReady?podVoiceGeneration:++podVoiceGeneration;
        podVoiceWanted=on;
        if(!on){
            boolean used=podVoiceService;podVoiceReady=podVoiceService=false;
            if(used&&!podMicrophoneAccessDesired&&!voiceCommandsMicWanted&&bridge!=null&&bridge.isConnected())bridge.setToolkitMicrophoneForeground(false,null);
            ready.accept(false);return;
        }
        if(podVoiceReady){ready.accept(true);return;}
        if(bridge==null||!bridge.isConnected()){ready.accept(false);return;}
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            if(!ask){ready.accept(false);return;}
            bridge.setToolkitRuntimePermission(Manifest.permission.RECORD_AUDIO,true,accepted->{
                if(generation!=podVoiceGeneration)return;
                if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)preparePodVoice(true,false,ready);
                else ready.accept(false);
            });
            return;
        }
        bridge.setToolkitMicrophoneForeground(true,accepted->{
            if(generation!=podVoiceGeneration){
                // Voice closed while it was starting.
                if(accepted&&!podVoiceWanted&&!podMicrophoneAccessDesired&&!voiceCommandsMicWanted&&bridge.isConnected())bridge.setToolkitMicrophoneForeground(false,null);
                return;
            }
            podVoiceService=accepted; // Closing Voice from now on stops it
            main.postDelayed(()->{
                if(generation!=podVoiceGeneration)return;
                podVoiceReady=accepted;
                ready.accept(accepted);
            },250L);
        });
    }
    private void publishPodBluetooth(){
        if(syncPodBluetoothPairing())return;
        PodBluetoothSettingsPopup popup=podBluetoothSettings;
        if(popup!=null){popup.requestRender();return;}
        if(!podBluetoothShown()||podBluetooth==null||!podBluetooth.isVisible())return;
        boolean animateRefresh = podBluetooth.refreshAnimating();
        PodWidgetDeckActivity.DeckState state=snapshotPodDeckState(false);
        privilege.configurePodBluetooth(podBluetooth.pageEpoch(),podBluetooth.hostEpoch(),podBluetooth.revision(),true,
                podBluetooth.padEnabled(),podBluetooth.pickerOpen(),podBluetooth.sentRowCount(),
                PodWidgetDeckActivity.renderPage(this,new String[0],"",state,WidgetPages.BLUETOOTH_MOUSE));
        boolean animateRadio=podBluetooth.radioAnimating(); // The Bluetooth button's "..."
        if(animateRefresh||animateRadio||podBluetooth.countdownActive()){
            cancelPodWidgetRefresh();
            main.postDelayed(refreshPodWidgetDeckAction,animateRefresh?80L:animateRadio?BluetoothMouseArtwork.RADIO_DOTS_MS:1000L);
        }
    }

    private boolean podBluetoothPairingCurrent(PodBluetoothPairingPopup popup){
        return popup!=null&&podBluetoothPairing==popup&&podBluetoothSettings==null&&podBluetoothShown()
                &&podBluetooth!=null&&podBluetooth.pairingCurrent(popup.prompt)
                &&popup.prompt.helper==privilege.getConnectionIdentity()
                &&podBluetoothSettingsScreen!=null&&podBluetoothSettingsScreen.awakeUnlocked();
    }
    private boolean syncPodBluetoothPairing(){
        BluetoothMousePairingCoordinator.Prompt wanted=podBluetooth!=null&&podBluetoothShown()
                &&podBluetoothSettings==null?podBluetooth.pairingPrompt():null;
        if(wanted!=null&&!podBluetooth.pairingCurrent(wanted))wanted=null;
        if(podBluetoothPairing!=null&&podBluetoothPairing.prompt!=wanted)closePodBluetoothPairing();
        if(wanted==null)return false;
        if(podBluetoothPairing==null){
            if(podBluetoothSettingsScreen==null)podBluetoothSettingsScreen=new PodWidgetWakeState(this);
            podBluetoothPairing=new PodBluetoothPairingPopup(this,wanted,true,new PodBluetoothPairingPopup.Host(){
                public boolean current(PodBluetoothPairingPopup popup){return podBluetoothPairingCurrent(popup);}
                public long nextRevision(){return PrivilegeBridge.nextPodBluetoothFrameRevision();}
                public boolean present(PodBluetoothPairingPopup popup,byte[] png){
                    if(!podBluetoothPairingCurrent(popup))return false;
                    privilege.configurePodBluetoothUi(popup.prompt.modal,popup.prompt.radio,popup.revision(),
                            true,false,false,0,true,png);
                    return podBluetoothPairingCurrent(popup);
                }
                public void decide(PodBluetoothPairingPopup popup,boolean accept){
                    if(podBluetoothPairingCurrent(popup))podBluetooth.pairingDecision(popup.prompt,accept);
                }
                public void done(PodBluetoothPairingPopup popup){
                    if(podBluetoothPairing!=popup){popup.close();return;}
                    closePodBluetoothPairing();if(podBluetooth!=null)podBluetooth.cancelPairingPrompt(popup.prompt);
                    publishPodBluetooth();
                }
            });
        }
        podBluetoothPairing.update(podBluetooth.pairingSubmitting());return true;
    }
    private void closePodBluetoothPairing(){
        PodBluetoothPairingPopup popup=podBluetoothPairing;podBluetoothPairing=null;if(popup!=null)popup.close();
    }

    private boolean podBluetoothSettingsCurrent(PodBluetoothSettingsPopup popup){
        return popup!=null&&podBluetoothSettings==popup&&podBluetoothShown()
                &&popup.owner==privilege.getConnectionIdentity()
                &&podBluetoothSettingsScreen!=null&&podBluetoothSettingsScreen.awakeUnlocked();
    }
    private void openPodBluetoothSettings(boolean guide){
        if(!podBluetoothShown()||podBluetooth==null||podBluetoothSettings!=null||podBluetoothPairing!=null)return;
        try {
            if(!podBluetooth.pauseForSettings())bluetoothForeground=false;
            if(podBluetoothSettingsScreen==null)podBluetoothSettingsScreen=new PodWidgetWakeState(this);
            Object owner=privilege.getConnectionIdentity();
            podBluetoothSettings=new PodBluetoothSettingsPopup(this,owner,podBluetooth.pageEpoch(),0,guide,
                    new PodBluetoothSettingsPopup.Host(){
                        public boolean current(PodBluetoothSettingsPopup popup){return podBluetoothSettingsCurrent(popup);}
                        public void present(PodBluetoothSettingsPopup popup,byte[] png){
                            if(!podBluetoothSettingsCurrent(popup))return;
                            privilege.configurePodBluetoothUi(popup.pageEpoch,popup.hostEpoch,popup.revision(),
                                    true,false,false,0,true,png);
                        }
                        public void done(PodBluetoothSettingsPopup popup){
                            if(podBluetoothSettings==popup)closePodBluetoothSettings(podBluetoothSettingsCurrent(popup));
                        }
                        public void grant(PodBluetoothSettingsPopup popup,java.util.function.IntConsumer result){
                            if(podBluetoothSettingsCurrent(popup))privilege.grantToolkitBluetoothPermissions(result);
                            else result.accept(BluetoothPermissionGrant.UNAVAILABLE);
                        }
                    });
        } catch (RuntimeException unavailable) {
            closePodBluetoothSettings(false);
            podBluetooth.visible(false);bluetoothForeground=false;
            syncPodBluetooth();
            Log.w(TAG,"Bluetooth settings could not open");
        }
    }
    private void closePodBluetoothSettings(boolean restore){
        PodBluetoothSettingsPopup popup=podBluetoothSettings;if(popup==null)return;
        podBluetoothSettings=null;popup.close();
        if(restore&&podBluetoothShown()&&popup.owner==privilege.getConnectionIdentity()&&podBluetooth!=null
                &&podBluetoothSettingsScreen!=null&&podBluetoothSettingsScreen.awakeUnlocked()){
            podBluetooth.visible(true);publishPodBluetooth();
        }else{
            if(podBluetooth!=null)podBluetooth.visible(false);
            bluetoothForeground=false;
            if(privilege!=null)privilege.configurePodBluetooth(0,0,0,false,false,false,0,null);
        }
    }
    private int controllerForegroundTypes(){
        int types=ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;
        if(bluetoothForeground&&BluetoothMouseController.permissions(this))types|=ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE;
        return types;
    }
    private void syncPodCamera(){
        // On another Widget Deck page (widgets still shown on the Pod) a running stream is held for a minute
        // instead of stopped, so coming back doesn't restart the camera.
        boolean deck=podWidgetDeckVisible&&!externalDisplayConnected&&privilege!=null&&privilege.isConnected();
        boolean shown=deck&&podWidgetPage==WidgetPages.CAMERA;
        if(shown&&podCamera==null)podCamera=new PodCameraController(this,new PodCameraController.Helper(){
            @Override public PrivilegeBridge previewBridge() { return privilege; }
            @Override public boolean allowPreviewNow() { return cameraEntryAllowed(); }
            @Override public int grant(String deviceName){PrivilegeBridge bridge=privilege;return bridge==null?PrivilegeBridge.CAMERA_GRANT_NO_HELPER:bridge.grantPodCameraUsb(deviceName);}
            @Override public boolean grantCamera(){PrivilegeBridge bridge=privilege;return bridge!=null&&bridge.grantPodCameraPermission();}
            @Override public android.view.Surface open(int width,int height){PrivilegeBridge bridge=privilege;return bridge==null?null:bridge.openPodCameraSurface(width,height);}
            @Override public void close(){PrivilegeBridge bridge=privilege;if(bridge!=null)bridge.closePodCameraSurface();}
            @Override public void notice(int kind){PrivilegeBridge bridge=privilege;if(bridge!=null)bridge.showPodCameraNotice(kind);}
        },this::publishPodCamera);
        if(podCamera!=null)podCamera.visible(shown,deck);
    }
    private void publishPodCamera(){
        if(podCamera==null||!podWidgetDeckVisible||podWidgetPage!=WidgetPages.CAMERA||externalDisplayConnected
                ||privilege==null||!privilege.isConnected())return;
        PodWidgetDeckActivity.DeckState snapshot=snapshotNonBluetoothPage(true);
        privilege.updatePodCameraWidget(podCamera.state.shape(),
                PodWidgetDeckActivity.renderPage(this,new String[0],"",snapshot,WidgetPages.CAMERA));
    }

    private byte[] renderPodWidgetDeck(String[] mediaState) {
        return PodWidgetDeckActivity.renderDeck(this, mediaState,
                privilege == null ? "Unavailable" : privilege.describeState(),
                snapshotPodDeckState());
    }

    private long podWidgetRefreshDelay() {
        if (podWidgetPage == 3 && PodWidgetDeckWindowView.isLiveUtility(podSensorMode)) {
            return PodWidgetDeckWindowView.isSoundUtility(podSensorMode) ? 140L : 90L;
        }
        if (podWidgetPage == 3) return 1200L;
        if (podWidgetPage == 7 && podTimeMode != 0
                && (timerRunning || stopwatchRunning)) return 400L;
        if (podWidgetPage == 7) return 1000L;
        long countdown = PodWidgetDeckActivity.PodDeckView.countdownTick(this, podWidgetPage);
        return countdown > 0 ? countdown : 3000L;
    }

    /** The Pod's own screen is on. A dark screen shows nothing, so the deck doesn't draw then. */
    private boolean cameraEntryAllowed() {
        android.os.PowerManager power = getSystemService(android.os.PowerManager.class);
        android.app.KeyguardManager lock = getSystemService(android.app.KeyguardManager.class);
        return power != null && power.isInteractive() && lock != null && !lock.isKeyguardLocked();
    }

    private boolean podScreenInteractive() {
        android.os.PowerManager power = getSystemService(android.os.PowerManager.class);
        return power == null || power.isInteractive();
    }

    private void schedulePodWidgetRefresh() {
        if (!podWidgetDeckVisible) return;
        podDeckSheetWanted = true;  // An event can change any page, so the next refresh draws them all
        cancelPodWidgetRefresh();
        main.post(refreshPodWidgetDeckAction);
    }

    private void updatePodSensorRegistration() {
        syncPodAccessControls();
        syncPodDebugging();
        syncPodSettings();
        syncTimeToolsAwake();
        syncPodCamera();
        syncPodBluetooth();
        if(podVolume!=null)podVolume.setVisible(podWidgetDeckVisible&&podWidgetPage==2&&!externalDisplayConnected);
        if(wifiStatusMonitor!=null)wifiStatusMonitor.setVisible(podWidgetDeckVisible&&!externalDisplayConnected);
        AndroidWidgetStore.get(this).visible("deck",
                (podWidgetDeckVisible && !externalDisplayConnected && podWidgetPage == AndroidWidgetStore.PAGE)
                        || (externalWidgetPreviewVisible && externalWidgetPreviewPage == AndroidWidgetStore.PAGE));
        updateUtilitySensorRegistration();
    }
    private void updateUtilitySensorRegistration() {
        boolean needed = utilitiesPreview.active() || (podWidgetDeckVisible && !externalDisplayConnected && podWidgetPage == 3)
                || (externalWidgetPreviewVisible && externalWidgetPreviewPage == 3);
        if (!needed) {
            stopPodSensors();
            stopPodSoundMeter();
            return;
        }
        if (podSensorManager == null) {
            podSensorManager = getSystemService(SensorManager.class);
            podRotationSensor = podSensorManager == null ? null
                    : podSensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
            podGravitySensor = podSensorManager == null ? null
                    : podSensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY);
            podMagneticSensor = podSensorManager == null ? null
                    : podSensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);
        }

        if (PodWidgetDeckWindowView.isSoundUtility(activeUtilityMode())) { // Meter or Meter Settings
            stopPodSensors();
            if (podSoundPaused) pausePodSoundMeter();
            else startPodSoundMeter();
            return;
        }
        stopPodSoundMeter();
        if (!PodWidgetDeckWindowView.isLiveUtility(activeUtilityMode())) {
            stopPodSensors();
            return;
        }
        if (PodWidgetDeckWindowView.isMagnetUtility(activeUtilityMode()) && (podMagneticPaused&&!utilitiesPreview.active())) {
            // Preserve only an explicit pause on the visible magnetic tool.
            // Hiding/leaving it calls the normal invalidating stop above.
            stopPodSensors(true);
            return;
        }
        // The Magnetometer and its settings page share one registration (no reset when switching between them).
        if (podSensorListening && podSensorRegisteredMode == sensorRegistrationMode()) return;
        stopPodSensors();
        if (podSensorManager == null) return;
        podSensorSessionStartedNs = SystemClock.elapsedRealtimeNanos();
        boolean registered;
        if (activeUtilityMode() == 1 || activeUtilityMode() == PodWidgetDeckWindowView.MODE_COMPASS_GUIDE) {
            podRotationRegistered = podRotationSensor != null && podSensorManager.registerListener(
                    podSensorListener, podRotationSensor, SensorManager.SENSOR_DELAY_GAME);
            // The magnetometer gives the heading (with gravity) and the field strength that
            // tells poor calibration from nearby magnetic interference.
            if (podMagneticSensor != null) {
                podMagneticRegistered = podSensorManager.registerListener(podSensorListener,
                        podMagneticSensor, SensorManager.SENSOR_DELAY_GAME);
            }
            if (podMagneticRegistered && podGravitySensor != null) {
                podGravityRegistered = podSensorManager.registerListener(podSensorListener,
                        podGravitySensor, SensorManager.SENSOR_DELAY_GAME);
            }
            registered = podRotationRegistered || magneticCompassHeading();
        } else if (activeUtilityMode() == 2) {
            podGravityRegistered = podGravitySensor != null && podSensorManager.registerListener(
                    podSensorListener, podGravitySensor, SensorManager.SENSOR_DELAY_GAME);
            registered = podGravityRegistered;
            if (!registered && podRotationSensor != null) {
                podRotationRegistered = podSensorManager.registerListener(podSensorListener,
                        podRotationSensor, SensorManager.SENSOR_DELAY_GAME);
                registered = podRotationRegistered;
            }
        } else {
            podMagneticRegistered = podMagneticSensor != null && podSensorManager.registerListener(
                    podSensorListener, podMagneticSensor, SensorManager.SENSOR_DELAY_GAME);
            registered = podMagneticRegistered;
        }
        podSensorListening = registered;
        podSensorRegisteredMode = registered ? sensorRegistrationMode() : -1;
        Log.i(TAG, podSensorListening
                ? "Utility sensor active mode=" + activeUtilityMode()
                : "Utility sensor unavailable mode=" + activeUtilityMode());
    }

    private int sensorRegistrationMode() {
        int mode = activeUtilityMode();
        return PodWidgetDeckWindowView.isMagnetUtility(mode) ? 4 : mode;
    }

    private void resetPodMagneticSession() {
        magneticReadings.reset();
        podMagneticBaseline = Float.NaN;
        podMagneticMinimum = Float.NaN;
        podMagneticMaximum = Float.NaN;
        podMagneticAutoReference = Float.NaN; // The next reading becomes "when the meter opened"
        magnetAlert.reset();
    }

    private void updateSoundAlert(float db) {
        long now = SystemClock.elapsedRealtime();
        int alert = soundAlertPolicy.update(db, now);
        if (alert == SoundAlertPolicy.NONE) return;
        int generation = podSoundFeedbackGeneration;
        int accessGeneration = podMicrophoneAccessGeneration;
        int continuity = podSoundContinuity.get();
        main.post(() -> {
            long dispatchNow = SystemClock.elapsedRealtime();
            if (dispatchNow < now || dispatchNow - now > 750L
                    || accessGeneration != podMicrophoneAccessGeneration
                    || continuity != podSoundContinuity.get()) return;
            if (generation != podSoundFeedbackGeneration || podSoundPaused
                    // Never on the Meter Settings page (calibrating with a loud test sound).
                    || !podWidgetDeckVisible || podWidgetPage != 3 || podSensorMode != 3
                    || externalDisplayConnected || podSoundMeter == null
                    || !podSoundMeter.isRunning() || podSoundStatus != SoundMeter.STATUS_READY
                    || dispatchNow - podSoundLastReadingAt > 750L
                    || !Float.isFinite(podSoundDb)
                    || podSoundDb < (alert == SoundAlertPolicy.VERY_HIGH ? 87f : 82f)) return;
            float strength = AppPreferences.getHapticStrength(this).amplitudeScale;
            if (strength <= 0f) return;
            // Include mechanical settling. The sampler additionally drains its
            // queued recorder buffer, so our own vibration cannot escalate the alarm.
            podSoundMeter.suppressFeedbackSamples(
                    alert == SoundAlertPolicy.VERY_HIGH ? 540L : 310L);
            HapticEngine.perform(this, alert == SoundAlertPolicy.VERY_HIGH
                    ? HapticEngine.SOUND_VERY_HIGH : HapticEngine.SOUND_ALERT, strength);
        });
    }

    /**
     * Vibrate when the field moves the chosen amount (Magnetometer Settings) from the reference (baseline, or
     * the field when the meter opened); was fixed 80 / 140 µT absolute, which missed small changes from metal.
     */
    private void updateMagneticAlert(float strength) {
        if (!Float.isFinite(strength)) return;
        if (!Float.isFinite(podMagneticAutoReference)) podMagneticAutoReference = strength;
        float reference = magnetReference();
        long now = SystemClock.elapsedRealtime();
        if (magnetAlert.update(Math.abs(strength - reference), AppPreferences.getMagnetAlert(this), now)) {
            podMagneticLastAlertAt = now;
            podMagneticIgnoreUntil = now + 380L; // our own vibration must not shake the reading into another alert
            main.post(() -> HapticEngine.perform(ControlOverlayService.this, HapticEngine.MAGNET_ALERT));
        }
    }

    private void stopPodSensors() {
        stopPodSensors(false);
    }

    private void stopPodSensors(boolean preserveMagneticPause) {
        compassReadings.reset();
        compassCalibration.reset();
        levelReadings.resetSamples(); // Cancel pending zero, retain an already saved reference.
        levelPlacementReminder.reset();
        if (!preserveMagneticPause) magneticReadings.reset();
        boolean wasListening = podSensorListening;
        podSensorSessionStartedNs = Long.MAX_VALUE;
        podSensorListening = false;
        if (wasListening && podSensorManager != null) {
            podSensorManager.unregisterListener(podSensorListener);
        }
        podSensorRegisteredMode = -1;
        podRotationRegistered = podGravityRegistered = podMagneticRegistered = false;
        podCompassGravityAt = 0L;
        podCompassGeometry = podCompassView = LevelReadoutOrientation.FACE_UP;
        podSensorAccuracy = SensorManager.SENSOR_STATUS_UNRELIABLE;
        if (wasListening) Log.i(TAG, "Utility sensors stopped outside their visible tool");
    }

    private void startPodSoundMeter() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            podSoundDb = Float.NaN;
            return;
        }
        if (podSoundPaused || !podWidgetDeckVisible
                || podWidgetPage != 3 || !PodWidgetDeckWindowView.isSoundUtility(podSensorMode)
                || externalDisplayConnected) return;
        if (podSoundMeter != null && podSoundMeter.isRunning()) return;
        if (privilege == null || !privilege.isConnected()) {
            podSoundUnavailableReason = SoundMeter.UNAVAILABLE_CAPTURE;
            podSoundDb = Float.NaN;
            return;
        }
        podMicrophoneAccessDesired = true;
        if (podMicrophoneForegroundHostReady) {
            startPodSoundCapture();
            return;
        }
        if (podMicrophoneForegroundHostPending) return;
        podMicrophoneForegroundHostPending = true;
        final int generation = ++podMicrophoneAccessGeneration;
        privilege.setToolkitMicrophoneForeground(true, accepted -> {
            if (generation != podMicrophoneAccessGeneration
                    || !podMicrophoneAccessDesired) {
                if (accepted && !podMicrophoneAccessDesired && !podVoiceWanted && !voiceCommandsMicWanted
                        && privilege != null && privilege.isConnected()) {
                    privilege.setToolkitMicrophoneForeground(false, null);
                }
                return;
            }
            podMicrophoneForegroundHostPending = false;
            podMicrophoneForegroundHostReady = accepted;
            if (!accepted) {
                podSoundUnavailableReason = SoundMeter.UNAVAILABLE_CAPTURE;
                podSoundDb = Float.NaN;
                schedulePodWidgetRefresh();
                return;
            }
            main.postDelayed(() -> {
                if (generation == podMicrophoneAccessGeneration) startPodSoundCapture();
            }, 250L);
        });
    }

    private void startPodSoundCapture() {
        if (podSoundPaused || !podMicrophoneAccessDesired || !podWidgetDeckVisible
                || podWidgetPage != 3 || !PodWidgetDeckWindowView.isSoundUtility(podSensorMode)
                || externalDisplayConnected) {
            releasePodMicrophoneAppOp("Sound Meter no longer visible");
            return;
        }
        if (podSoundMeter != null && !podSoundMeter.isRunning()) {
            ++podSoundFeedbackGeneration;
            soundAlertPolicy.breakContinuity();
            podSoundUnavailableReason = 0;
            podSoundMeter.start();
            Log.i(TAG, "Sound Meter microphone sampling requested while visible");
        }
    }

    private void repairSoundMeterPermission() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED) {
            startPodSoundMeter();
            schedulePodWidgetRefresh();
            return;
        }
        if (privilege == null || !privilege.isConnected()) {
            Log.w(TAG, "Sound Meter access repair needs an active privilege backend");
            schedulePodWidgetRefresh();
            return;
        }
        privilege.setToolkitRuntimePermission(
                Manifest.permission.RECORD_AUDIO, true, accepted -> {
                    Log.i(TAG, "Sound Meter access repair accepted=" + accepted);
                    main.postDelayed(() -> {
                        if (accepted && podWidgetDeckVisible && PodWidgetDeckWindowView.isSoundUtility(podSensorMode)) {
                            startPodSoundMeter();
                        }
                        schedulePodWidgetRefresh();
                    }, 220L);
                });
    }

    private void stopPodSoundMeter() {
        ++podSoundFeedbackGeneration;
        HapticEngine.cancelSoundFeedback(this);
        soundAlertPolicy.breakContinuity();
        if (podSoundMeter != null && podSoundMeter.isRunning()) {
            podSoundMeter.stop();
            Log.i(TAG, "Sound Meter microphone sampling stopped outside visible tool");
        }
        // Never present a previous session as live when the tool is reopened.
        podSoundAverage.reset();
        podSoundInput = SoundInputChoice.UNKNOWN;
        podSoundDb = Float.NaN;
        podSoundMinimumDb = Float.NaN;
        podSoundMaximumDb = Float.NaN;
        podSoundUnavailableReason = 0;
        podSoundStatus = SoundMeter.STATUS_IDLE;
        releasePodMicrophoneAppOp("Sound Meter stopped");
    }

    /** The Sound Meter's right button: A -> C -> Z weighting (one measurement input, Raw first). */
    private void changePodSoundWeighting() {
        // The button is only drawn beside a live or paused reading.
        if (podSensorMode != 3 || !podWidgetDeckVisible || podWidgetPage != 3
                || externalDisplayConnected || Float.isNaN(podSoundDb)) return;
        int next = SoundWeighting.next(AppPreferences.getSoundMeterWeighting(this));
        AppPreferences.setSoundMeterWeighting(this, next);
        Log.i(TAG, "Sound Meter weighting selected " + SoundWeighting.unit(next));
        ++podSoundFeedbackGeneration;
        HapticEngine.cancelSoundFeedback(this);
        soundAlertPolicy.breakContinuity();
        // The live reading switches in place; its min/max start over (they are not comparable across weightings).
        if (podSoundMeter != null && podSoundMeter.isRunning()) podSoundMeter.setWeighting(next);
        podSoundAverage.reset();
        podSoundMinimumDb = Float.NaN;
        podSoundMaximumDb = Float.NaN;
        schedulePodWidgetRefresh();
    }

    /** The gear on the Sound Meter page and the Pod's Meter Settings page (live meter only). */
    /** Magnetometer settings from the Pod (gear page and the meter's ALERT button). */
    private void handlePodMagnetSettingsAction(int action) {
        if (!podWidgetDeckVisible || podWidgetPage != 3 || externalDisplayConnected
                || utilitiesPreview.active()) return;
        boolean meter = podSensorMode == 4;
        boolean settings = podSensorMode == MagnetLayout.MODE_SETTINGS;
        switch (action) {
            case MagnetLayout.ACTION_SETTINGS -> {
                if (!meter && !settings) return;
                podSensorMode = MagnetLayout.MODE_SETTINGS;
                podMagneticPaused = false; // tuning the alert needs a live reading
            }
            case MagnetLayout.ACTION_SETTINGS_BACK -> { if (settings) podSensorMode = 4; }
            case MagnetLayout.ACTION_ALERT_TOGGLE -> {
                if (!meter) return;
                applyMagnetAlert(MagnetLayout.toggleAlert(AppPreferences.getMagnetAlert(this),
                        AppPreferences.getMagnetAlertLast(this)));
            }
            case MagnetLayout.ACTION_ALERT_DOWN, MagnetLayout.ACTION_ALERT_UP -> {
                if (settings) applyMagnetAlert(MagnetLayout.stepAlert(AppPreferences.getMagnetAlert(this),
                        action == MagnetLayout.ACTION_ALERT_UP ? 1 : -1));
            }
            case MagnetLayout.ACTION_RESPONSE_SLOW, MagnetLayout.ACTION_RESPONSE_FAST -> {
                if (settings) applyMagnetResponse(action == MagnetLayout.ACTION_RESPONSE_FAST
                        ? SoundResponse.FAST : SoundResponse.SLOW);
            }
            case MagnetLayout.ACTION_DEFAULTS -> {
                if (!settings) return;
                applyMagnetAlert(MagnetLayout.ALERT_DEFAULT);
                applyMagnetResponse(MagnetLayout.RESPONSE_DEFAULT);
            }
            default -> { }
        }
    }

    void applyMagnetAlert(int alert) {
        AppPreferences.setMagnetAlert(this, alert);
        magnetAlert.reset();
        Log.i(TAG, "Magnetometer alert set to " + MagnetLayout.alertValue(alert));
    }

    void applyMagnetResponse(int response) {
        AppPreferences.setMagnetResponse(this, response);
        magneticReadings.smoothing(MagnetLayout.smoothingNs(response));
        Log.i(TAG, "Magnetometer response selected " + SoundResponse.label(response));
    }

    /** The alert's reference: the baseline when set, otherwise the field when the meter opened. */
    private float magnetReference() {
        return Float.isFinite(podMagneticBaseline) ? podMagneticBaseline : podMagneticAutoReference;
    }

    private void handlePodSoundSettingsAction(int action) {
        if (!podWidgetDeckVisible || podWidgetPage != 3 || externalDisplayConnected
                || utilitiesPreview.active()) return;
        // Whatever the tap was, start the 3 s average over and leave the tap's own sound out of it.
        podSoundAverage.reset();
        podSoundAverageHoldUntil = SystemClock.elapsedRealtime() + SOUND_AVERAGE_TAP_HOLD_MS;
        boolean settings = podSensorMode == PodWidgetDeckWindowView.MODE_SOUND_SETTINGS;
        switch (action) {
            case SoundMeterLayout.ACTION_SETTINGS -> {
                if (podSensorMode != 3 && !settings) return;
                podSensorMode = PodWidgetDeckWindowView.MODE_SOUND_SETTINGS;
                podSoundPaused = false; // matching a reference meter needs a live reading
                ++podSoundFeedbackGeneration;
                HapticEngine.cancelSoundFeedback(this);
                soundAlertPolicy.breakContinuity();
                podSoundAverage.reset();
            }
            case SoundMeterLayout.ACTION_SETTINGS_BACK -> { if (settings) podSensorMode = 3; }
            case SoundMeterLayout.ACTION_RESPONSE_SLOW, SoundMeterLayout.ACTION_RESPONSE_FAST -> {
                if (settings) applyPodSoundResponse(action == SoundMeterLayout.ACTION_RESPONSE_FAST
                        ? SoundResponse.FAST : SoundResponse.SLOW);
            }
            case SoundMeterLayout.ACTION_CAL_DOWN, SoundMeterLayout.ACTION_CAL_UP -> {
                if (!settings) return;
                String profile = podSoundCalibrationProfile();
                if (profile.isEmpty()) return;
                applyPodSoundCalibration(profile, SoundMeterLayout.stepOffset(
                        AppPreferences.getSoundMeterCalibrationOffset(this, profile),
                        action == SoundMeterLayout.ACTION_CAL_UP ? 1 : -1));
            }
            case SoundMeterLayout.ACTION_CAL_RESET -> {
                if (!settings) return;
                String profile = podSoundCalibrationProfile();
                if (!profile.isEmpty()) applyPodSoundCalibration(profile, 0);
            }
            case SoundMeterLayout.ACTION_PITCH_AUTO, SoundMeterLayout.ACTION_PITCH_OFF -> {
                if (settings) applyPodSoundHighPitch(action == SoundMeterLayout.ACTION_PITCH_AUTO);
            }
            default -> { }
        }
    }

    /** High-pitch correction Auto / Off from the Pod's Meter Settings (the same setting as the app's Utilities). */
    private void applyPodSoundHighPitch(boolean auto) {
        if (auto == AppPreferences.isSoundMeterTrebleBoost(this)) return;
        AppPreferences.setSoundMeterTrebleBoost(this, auto);
        Log.i(TAG, "Sound Meter high-pitch correction " + (auto ? "Auto" : "Off") + " from the Pod");
        if (podSoundMeter != null && podSoundMeter.isRunning()) podSoundMeter.setTrebleBoost(auto);
        podSoundAverage.reset();
        podSoundMinimumDb = Float.NaN;
        podSoundMaximumDb = Float.NaN;
    }

    /** The verified live input the Pod meter is measuring right now ("" until it has a steady reading). */
    private String podSoundCalibrationProfile() {
        if (podSoundMeter == null || !podSoundMeter.isRunning()) return "";
        String profile = podSoundMeter.verifiedCalibrationProfile();
        return profile == null ? "" : profile;
    }

    /** Offset shown on the Meter Settings page, or NaN while there is no verified live input. */
    private float podSoundCalibrationShown() {
        if (podSensorMode != PodWidgetDeckWindowView.MODE_SOUND_SETTINGS) return Float.NaN;
        String profile = podSoundCalibrationProfile();
        return profile.isEmpty() ? Float.NaN : AppPreferences.getSoundMeterCalibrationOffset(this, profile);
    }

    private void applyPodSoundCalibration(String profile, int offset) {
        int value = Math.max(SoundMeterLayout.OFFSET_MIN, Math.min(SoundMeterLayout.OFFSET_MAX, offset));
        if (podSoundMeter == null || !podSoundMeter.setCalibrationOffset(profile, value)) return;
        AppPreferences.setSoundMeterCalibrationOffset(this, profile, value);
        podSoundAverage.reset();
        podSoundMinimumDb = Float.NaN;
        podSoundMaximumDb = Float.NaN;
        Log.i(TAG, "Sound Meter calibration offset set to " + value + " dB from the Pod");
    }

    private void applyPodSoundResponse(int response) {
        int next = SoundResponse.sanitize(response);
        if (next == AppPreferences.getSoundMeterResponse(this)) return;
        AppPreferences.setSoundMeterResponse(this, next);
        Log.i(TAG, "Sound Meter response selected " + SoundResponse.label(next));
        if (podSoundMeter != null && podSoundMeter.isRunning()) podSoundMeter.setResponse(next);
        podSoundAverage.reset();
        podSoundMinimumDb = Float.NaN;
        podSoundMaximumDb = Float.NaN;
    }

    private void pausePodSoundMeter() {
        ++podSoundFeedbackGeneration;
        HapticEngine.cancelSoundFeedback(this);
        soundAlertPolicy.breakContinuity();
        if (podSoundMeter != null && podSoundMeter.isRunning()) podSoundMeter.stop();
        releasePodMicrophoneAppOp("Sound Meter paused");
    }

    private void releasePodMicrophoneAppOp(String reason) {
        boolean shouldRestore = podMicrophoneAccessDesired
                || podMicrophoneAppOpEnabled || podMicrophoneAppOpPending
                || podMicrophoneForegroundHostReady || podMicrophoneForegroundHostPending;
        podMicrophoneAccessDesired = false;
        podMicrophoneAppOpPending = false;
        podMicrophoneAppOpEnabled = false;
        podMicrophoneForegroundHostPending = false;
        podMicrophoneForegroundHostReady = false;
        ++podMicrophoneAccessGeneration;
        if (shouldRestore && !podVoiceWanted && !voiceCommandsMicWanted && privilege != null && privilege.isConnected()) {
            privilege.setToolkitMicrophoneForeground(false, accepted -> Log.i(TAG,
                    "Sound Meter foreground host closed reason=" + reason
                            + " accepted=" + accepted));
        }
    }

    private void showShizukuController() {
        removeLocalWindows();
        if (!privilege.isConnected()) {
            setControllerState(AppPreferences.ControllerState.STOPPED);
            StartupFeedback.show(feedbackRenderContext(this), false);
            return;
        }
        setControllerState(AppPreferences.ControllerState.STARTING);
        privilege.setRawGestureState(RawPodInputController.STATE_ACTIVE);
        Log.i(TAG, "Requested raw Shizuku gesture controller");
    }

    private void handlePrivilegeState() {
        if (privilege == null || !privilege.isModeReady(AppPreferences.getPrivilegeMode(this))) gestureModeToast.cancel();
        if (controllerSession.isStopRequested()
                || !AppPreferences.isControllerRequested(this)
                || requestedRawState == RawPodInputController.STATE_STOPPED || privilege == null) return;
        if (!privilege.isConnected()) {
            // During startup, status follows the same bounded grace as the bridge.
            // No popup is shown here: only a detected user request gets a toast.
            if (AppPreferences.getPrivilegeMode(this) == AppPreferences.PrivilegeMode.SHIZUKU) {
                requestedRawState = RawPodInputController.STATE_NATIVE;
                requestSent = false;
                controllerStateSynced = false;
                controllerStateSyncPending = false;
                invalidateInputReadiness();
                setControllerState(AppPreferences.ControllerState.STARTING);
                startWaitingForeground(shizukuWaitingStatus());
                main.removeCallbacks(reconnectAction);
                // PrivilegeBridge owns the bounded retries and passive Binder listener.
                // Avoid a second perpetual service timer after its grace expires.
                return;
            }
            if (forceNativeAfterPrivilegeLoss) {
                requestedRawState = RawPodInputController.STATE_NATIVE;
                requestSent = false;
                controllerStateSynced = false;
                controllerStateSyncPending = false;
                setControllerState(AppPreferences.ControllerState.NATIVE);
                startWaitingForeground("Reconnecting controller… · Native controls available; shortcuts not ready");
                main.removeCallbacks(reconnectAction);
                if (AppPreferences.getPrivilegeMode(this)
                        != AppPreferences.PrivilegeMode.NONE) {
                    main.postDelayed(reconnectAction, FALLBACK_RECONNECT_MS);
                }
                return;
            }
            long now = SystemClock.elapsedRealtime();
            if (privilegeWaitStartedAt == 0L) privilegeWaitStartedAt = now;
            if (now - privilegeWaitStartedAt >= PRIVILEGE_CONNECT_TIMEOUT_MS) {
                AppPreferences.PrivilegeMode selectedPrivilege =
                        AppPreferences.getPrivilegeMode(this);
                String selectedName = selectedPrivilege
                        == AppPreferences.PrivilegeMode.ROOT ? "Root" : "Shizuku";
                boolean recoverAfterBoot = selectedPrivilege
                        == AppPreferences.PrivilegeMode.SHIZUKU
                        || (selectedPrivilege == AppPreferences.PrivilegeMode.ROOT
                        && AppPreferences.wasRootPreviouslyGranted(this));
                if (bootRestore && recoverAfterBoot) {
                    // Privilege daemons commonly become ready after BOOT_COMPLETED on this Pod.
                    // Keep the lightweight foreground recovery alive instead of giving
                    // up and waiting for the user to open the Toolkit.
                    privilegeWaitStartedAt = now;
                    setControllerState(AppPreferences.ControllerState.STARTING);
                    startWaitingForeground(selectedPrivilege
                            == AppPreferences.PrivilegeMode.ROOT
                            ? "Waiting for root after boot…"
                            : "Waiting for Shizuku after boot…");
                    main.removeCallbacks(reconnectAction);
                    main.postDelayed(reconnectAction, BOOT_SHIZUKU_RETRY_MS);
                    Log.w(TAG, selectedPrivilege
                            + " is not ready after boot; recovery remains armed");
                    return;
                }
                Log.w(TAG, "Privilege helper timed out; preserving requested service in Native recovery");
                requestedRawState = RawPodInputController.STATE_NATIVE;
                forceNativeAfterPrivilegeLoss = true;
                AppPreferences.requestNativeFallback(this);
                requestSent = false;
                controllerStateSynced = false;
                controllerStateSyncPending = false;
                main.removeCallbacks(reconnectAction);
                setControllerState(AppPreferences.ControllerState.NATIVE);
                startWaitingForeground(selectedName + " unavailable · Reconnecting; shortcuts not ready");
                main.postDelayed(reconnectAction, FALLBACK_RECONNECT_MS);
                return;
            }
            requestSent = false;
            controllerStateSynced = false;
            controllerStateSyncPending = false;
            setControllerState(AppPreferences.ControllerState.STARTING);
            startWaitingForeground("Reconnecting to "
                    + (AppPreferences.getPrivilegeMode(this)
                    == AppPreferences.PrivilegeMode.ROOT ? "Root" : "Shizuku") + "… · Shortcuts not ready");
            main.removeCallbacks(reconnectAction);
            main.postDelayed(reconnectAction, SHIZUKU_RECONNECT_MS);
            return;
        }
        privilegeWaitStartedAt = 0L;
        privilegeWasConnected = true;
        main.removeCallbacks(reconnectAction);
        if (!microphoneAppOpBaselineRestored) {
            microphoneAppOpBaselineRestored = true;
            privilege.setToolkitMicrophoneAppOp(false, accepted -> Log.i(TAG,
                    "Microphone app-op startup baseline restored=" + accepted));
        }
        // Also covers a service started while the helper was already connected (no transition).
        // Does nothing unless Toolkit set the old exemption and the reset hasn't succeeded yet.
        resetLegacyGeminiExemption();
        // An exemption a lost helper may have left on for a shortcut's app.
        resetPendingBackgroundStarts();
        if (requestSent) return;
        if (usesRawPodController() && !controllerStateSynced) {
            if (!controllerStateSyncPending) {
                startWaitingForeground("Reconnecting… · Checking input controller readiness");
                controllerStateSyncPending = true;
                final int generation = ++controllerStateSyncGeneration;
                privilege.getGestureControllerState((state, mode) ->
                        adoptPersistentControllerState(generation, state, mode));
                main.postDelayed(() -> onControllerStateSyncTimeout(generation),
                        CONTROLLER_STATE_SYNC_TIMEOUT_MS);
            }
            return;
        }
        pushConnectedPoliciesOnce();
        requestSent = true;
        privilege.setCustomGestureActivationAllowed(customGesturesAllowed());
        privilege.setHideCursorInCustomMode(
                AppPreferences.shouldHideCustomCursor(this));
        if (usesRawPodController()) {
            invalidateInputReadiness(); // A new mutation cannot reuse the old mode's proof.
            removeLocalWindows();
            startWaitingForeground("Connecting input controller… · Shortcuts not ready");
            final int requested = requestedRawState;
            final int generation = ++rawStartupGeneration;
            final Object connection = privilege.getConnectionIdentity();
            // A hidden saved mode starts in the first shown mode instead.
            privilege.setGestureMode(GestureModeSettings.startingMode(this));
            privilege.setRawGestureState(requested,
                    () -> generation == rawStartupGeneration,
                    accepted -> handleRawStartupResult(generation, connection, requested, accepted));
            Log.i(TAG, requestedRawState == RawPodInputController.STATE_NATIVE
                    ? "Restoring raw native-mode activation monitor"
                    : "Restoring raw custom gesture controller");
        } else if (!bootRestore) {
            if (requestedRawState == RawPodInputController.STATE_NATIVE) {
                privilege.showNativeTrackpad();
            } else {
                privilege.showController();
            }
        }
        // Queue input acquisition before drawing/compressing the full atlas. The
        // existing complete frame is still supplied for shortcuts, wake and navigation.
        if (AppPreferences.isWidgetDeckEnabled(this)) {
            privilege.updatePodWidgetDeck(renderPodWidgetDeck(new String[0]));
        }
    }

    private void handleRawStartupResult(int generation, Object connection, int requested,
            boolean accepted) {
        if (generation != rawStartupGeneration || controllerSession.isStopRequested()
                || !AppPreferences.isControllerRequested(this) || requestedRawState != requested
                || privilege == null || !privilege.isConnected()
                || connection != privilege.getConnectionIdentity()) return;
        if (!accepted) {
            Log.w(TAG, "Raw controller request not accepted; reconciling helper readiness");
        }
        // Neither acceptance nor rejection proves current reader state. The helper
        // owns raw-reader recovery. Reconcile with bounded reads, never replay Native
        // just to obtain status: doing so closes an already-open Widget Deck.
        confirmInputReadiness();
    }

    private void adoptPersistentControllerState(int generation, int state, String mode) {
        if (controllerSession.isStopRequested()
                || generation != controllerStateSyncGeneration) return;
        controllerStateSyncPending = false;
        if (!privilege.isConnected() || requestedRawState == RawPodInputController.STATE_STOPPED) {
            return;
        }
        if (state == RawPodInputController.STATE_STARTING) {
            controllerStateSynced = false;
            requestSent = false;
            setControllerState(AppPreferences.ControllerState.STARTING);
            startWaitingForeground("Connecting input controller… · Shortcuts not ready");
            main.removeCallbacks(reconnectAction);
            main.postDelayed(reconnectAction, RAW_START_RETRY_MS);
            return;
        }
        if (state < RawPodInputController.STATE_STOPPED
                || state > RawPodInputController.STATE_NATIVE) {
            controllerStateSynced = true;
            requestSent = false;
            Log.w(TAG, "Persistent helper state was unavailable; starting a fresh Native monitor");
            handlePrivilegeState();
            return;
        }
        controllerStateSynced = true;
        if (bootRestore || forceNativeAfterPrivilegeLoss) {
            requestedRawState = RawPodInputController.STATE_NATIVE;
            requestSent = false;
            Log.i(TAG, "Ignoring persistent Custom state after boot, update, or privilege loss");
            handlePrivilegeState();
            return;
        }
        boolean canAdopt = state != RawPodInputController.STATE_STOPPED
                && (state != RawPodInputController.STATE_ACTIVE || customGesturesAllowed());
        if (!canAdopt) {
            handlePrivilegeState();
            return;
        }
        try {
            CircularGestureView.Mode restored = CircularGestureView.Mode.valueOf(mode);
            AppPreferences.setGestureMode(this, restored.name());
        } catch (IllegalArgumentException | NullPointerException ignored) {}
        requestedRawState = state;
        requestSent = true;
        AppPreferences.ControllerState adopted = state == RawPodInputController.STATE_ACTIVE
                ? AppPreferences.ControllerState.ACTIVE
                : AppPreferences.ControllerState.NATIVE;
        setControllerState(adopted);
        markInputReady();
        AppPreferences.setBootTargetState(this, adopted);
        pushConnectedPoliciesOnce();
        startControllerForeground(state == RawPodInputController.STATE_NATIVE);
        checkMediaBridge();
        Log.i(TAG, state == RawPodInputController.STATE_ACTIVE
                ? "Adopted persistent helper in Custom mode"
                : "Adopted persistent helper in Native Air Mouse mode");
    }

    private void onControllerStateSyncTimeout(int generation) {
        if (generation != controllerStateSyncGeneration || !controllerStateSyncPending) return;
        controllerStateSyncGeneration++;
        controllerStateSyncPending = false;
        controllerStateSynced = true;
        requestSent = false;
        Log.w(TAG, "Privileged helper state check timed out; continuing with requested Native state");
        handlePrivilegeState();
    }

    private void invalidateInputReadiness() {
        ++rawStartupGeneration;
        controllerInputReady = false;
        readinessProbe.reset();
        reportWidgetStartupProgress();
    }

    private void confirmInputReadiness() {
        if (controllerInputReady || privilege == null
                || !privilege.isConnected() || controllerSession.isStopRequested()
                || !AppPreferences.isControllerRequested(this)
                || requestedRawState == RawPodInputController.STATE_STOPPED) return;
        int ticket = readinessProbe.begin();
        if (ticket < 0) return;
        int requested = requestedRawState;
        Object connection = privilege.getConnectionIdentity();
        privilege.getGestureControllerState((state, mode) -> {
            if (!readinessProbe.finish(ticket)) return;
            if (controllerSession.isStopRequested()
                    || !privilege.isConnected() || connection != privilege.getConnectionIdentity()
                    || !AppPreferences.isControllerRequested(this)) return;
            if (requestedRawState == requested && state == requested
                    && (state == RawPodInputController.STATE_NATIVE
                    || state == RawPodInputController.STATE_ACTIVE)) {
                markInputReady();
                startControllerForeground(state == RawPodInputController.STATE_NATIVE);
            } else scheduleReadinessRetry(ticket);
        });
        // Retry only the read-only check. Never reapply input ownership to obtain status.
        main.postDelayed(() -> {
            if (readinessProbe.finish(ticket)) scheduleReadinessRetry(ticket);
        }, CONTROLLER_STATE_SYNC_TIMEOUT_MS);
    }

    private void scheduleReadinessRetry(int ticket) {
        if (readinessProbe.exhausted(ticket)) {
            // Stop polling, not the shared helper. Its later ready event or an
            // explicit Stop/start may recover; never replay an uncertain mutation.
            startWaitingForeground("Input not ready · Stop and start service to retry");
            reportWidgetStartupProgress();
            return;
        }
        if (!readinessProbe.canRetry(ticket)) return;
        main.postDelayed(() -> {
            if (readinessProbe.canRetry(ticket)) confirmInputReadiness();
        }, RAW_START_RETRY_MS);
    }

    private void markInputReady() {
        if(BuildConfig.DIAGNOSTICS&&standardWidgetReadyAt==0)standardWidgetReadyAt=SystemClock.elapsedRealtime();
        controllerInputReady = true;
        requestSent = true;
        controllerStateSynced = true;
        controllerStateSyncPending = false;
        ++controllerStateSyncGeneration;
        ++rawStartupGeneration;
        main.removeCallbacks(reconnectAction);
        readinessProbe.reset();
        privilegeConnectionIdentity = privilege.getConnectionIdentity();
        BootDiagnostics.recordControlsReady(this, privilege.getBackend());
        BootRecoveryCoordinator.ready(this);
        if(Build.VERSION.SDK_INT>=34)RootlessWidgetActivity.helperReady();
        if(externalDisplayConnected)relayWidgetDisplayConnection(true); // Baseline only; no disconnected-boot open.
        else if (widgetDropAt >= 0) relayWidgetDropIfLasted();
        privilege.reconcileWidgetDisconnectRecovery(); // No receipt means no open, including headless boot.
        if(widgetSetupCoordinator!=null)widgetSetupCoordinator.kick();
        // Updates use fresh app + helper display gates, not the boot settle delay.
        main.removeCallbacks(restoreBootWidgetsAction);
        if (BootRecoveryCoordinator.hasPendingWidgets(this)||(widgetPageResume!=null&&widgetPageResume.pending())) {
            main.postDelayed(restoreBootWidgetsAction,
                    widgetPageResume!=null&&widgetPageResume.pending()?0L:750L);
        }
    }

    private void cancelBootWidgetRequest() {
        cancelStandardWidgetHandoff(null);
        ++widgetDisconnectEvent;
        ++bootWidgetRequestGeneration;
        bootWidgetResult.clear();
        main.removeCallbacks(restoreBootWidgetsAction);
    }

    private void handleWidgetRestoreResult(int request,int origin,int page,int result){
        if(origin==WidgetRestoreReceipt.STANDARD){finishStandardWidgetHandoff(request,page,result);return;}
        if(privilege==null||controllerSession.isStopRequested()||!controllerInputReady
                ||!bootWidgetResult.consume(request,origin,page,result,privilege.getConnectionIdentity(),SystemClock.elapsedRealtime()))return;
        if(result==WidgetRestoreReceipt.OPENED&&(!AppPreferences.isControllerRequested(this)
                ||!AppPreferences.isWidgetDeckEnabled(this)||externalDisplayConnected
                ||ExternalDisplayMonitor.isExternalOrMiracastActive(this)||!new PodWidgetWakeState(this).awakeUnlocked()))return;
        String prefix=origin==WidgetRestoreReceipt.UPDATE?"update_widgets_":"boot_widgets_";
        BootDiagnostics.record(this,prefix+(result==WidgetRestoreReceipt.OPENED?"opened":
                result==WidgetRestoreReceipt.ALREADY_VISIBLE?"already_visible":"not_opened"),
                "surface result="+result+" page="+page);
        if(result==WidgetRestoreReceipt.OPENED||result==WidgetRestoreReceipt.ALREADY_VISIBLE){
            if(widgetPageResume!=null)widgetPageResume.complete();
            BootRecoveryCoordinator.finishWidgetRestore(this,"typed surface result confirmed");
            cancelBootWidgetRequest();
        }
    }

    private boolean standardWidgetReady(){
        return !controllerSession.isStopRequested()&&AppPreferences.isControllerRequested(this)
                &&AppPreferences.isStartOnBootEnabled(this)&&controllerInputReady&&privilege!=null
                &&podSelectedAccessReady()
                &&privilegeConnectionIdentity==privilege.getConnectionIdentity()
                &&requestedRawState==RawPodInputController.STATE_NATIVE&&!externalDisplayConnected
                &&!ExternalDisplayMonitor.isExternalOrMiracastActive(this)&&WidgetStartup.gate(this)==null;
    }
    private void beginStandardWidgetHandoff(WidgetStartupHandoff.Host host){
        long entered=BuildConfig.DIAGNOSTICS?SystemClock.elapsedRealtime():0;
        if(standardWidgetHost!=null){
            if(BuildConfig.DIAGNOSTICS)Log.i(TAG,"Standard timing gate_elapsed_ms="+entered+" pending=true");
            return;
        }
        boolean ready=standardWidgetReady();
        if(!ready||!host.eligible()){
            if(BuildConfig.DIAGNOSTICS)Log.i(TAG,"Standard timing gate_elapsed_ms="+entered+" helper_ready="+ready+" pending=false");
            return;
        }
        int page=host.page();if(page<0||!host.begin())return;
        standardWidgetHost=host;standardWidgetConnection=privilege.getConnectionIdentity();
        final int request=++standardWidgetRequest;
        AppPreferences.PrivilegeMode mode=AppPreferences.getPrivilegeMode(this);
        long revision=WidgetStartup.revision(this);int boot=WidgetStartup.boot(this);
        standardWidgetResult.begin(request,WidgetRestoreReceipt.STANDARD,page,standardWidgetConnection,SystemClock.elapsedRealtime());
        main.postDelayed(standardWidgetTimeout,WidgetRestoreReceipt.RESULT_WINDOW_MS);
        PodWidgetDeckActivity.RenderTiming timing=BuildConfig.DIAGNOSTICS?new PodWidgetDeckActivity.RenderTiming():null;
        byte[] frame=timing==null?renderPodWidgetDeck(new String[0]):PodWidgetDeckActivity.renderDeck(this,new String[0],privilege.describeState(),snapshotPodDeckState(),timing);
        if(BuildConfig.DIAGNOSTICS)Log.i(TAG,"Standard timing request="+request+" ready_to_enter_ms="+(standardWidgetReadyAt>0?entered-standardWidgetReadyAt:-1)
                +" prepare_ms="+(SystemClock.elapsedRealtime()-entered)+" view_ms="+timing.viewMs+" draw_ms="+timing.drawMs
                +" encode_ms="+timing.encodeMs+" render_ms="+timing.totalMs+" bytes="+frame.length);
        privilege.restorePodWidgetDeck(request,WidgetRestoreReceipt.STANDARD,page,frame,
                ()->standardWidgetRequest==request&&AppPreferences.getPrivilegeMode(this)==mode
                        &&AppPreferences.isControllerRequested(this)&&AppPreferences.isStartOnBootEnabled(this)
                        &&WidgetStartup.revision(this)==revision&&WidgetStartup.boot(this)==boot,accepted->{
                    if(standardWidgetHost==host&&standardWidgetRequest==request&&!accepted)cancelStandardWidgetHandoff(host);
                });
        Log.i(TAG,"Standard widget handoff requested page="+page+"; waiting for surface confirmation");
    }
    private void finishStandardWidgetHandoff(int request,int page,int result){
        if(standardWidgetHost==null||privilege==null||!standardWidgetResult.consume(request,WidgetRestoreReceipt.STANDARD,
                page,result,privilege.getConnectionIdentity(),SystemClock.elapsedRealtime()))return;
        WidgetStartupHandoff.Host host=standardWidgetHost;
        if((result!=WidgetRestoreReceipt.OPENED&&result!=WidgetRestoreReceipt.ALREADY_VISIBLE)
                ||!standardWidgetReady()||!host.eligible()){cancelStandardWidgetHandoff(host);return;}
        privilege.finishWidgetStartupHandoff(standardWidgetConnection,request,true,committed->{
            if(standardWidgetRequest!=request||standardWidgetHost!=host)return;
            if(!committed||!standardWidgetReady()||!host.eligible()){cancelStandardWidgetHandoff(host);return;}
            standardWidgetHost=null;standardWidgetConnection=null;standardWidgetResult.clear();
            main.removeCallbacks(standardWidgetTimeout);
            host.complete(true);
            Log.i(TAG,"Standard widget handoff confirmed page="+page);
        });
    }
    private void cancelStandardWidgetHandoff(WidgetStartupHandoff.Host only){
        WidgetStartupHandoff.Host host=standardWidgetHost;
        if(host==null||(only!=null&&only!=host))return;
        Object connection=standardWidgetConnection;int request=standardWidgetRequest++;
        standardWidgetHost=null;standardWidgetConnection=null;standardWidgetResult.clear();main.removeCallbacks(standardWidgetTimeout);
        if(privilege!=null)privilege.finishWidgetStartupHandoff(connection,request,false,ignored->{});
        host.complete(false);
        Log.i(TAG,"Standard widget handoff cancelled");
    }

    private void restoreBootWidgets() {
        main.removeCallbacks(restoreBootWidgetsAction);
        boolean external = externalDisplayConnected
                || ExternalDisplayMonitor.isExternalOrMiracastActive(this);
        boolean updateResume=false;
        if(widgetPageResume!=null&&widgetPageResume.pending()){
            PodWidgetWakeState screen=new PodWidgetWakeState(this);
            WidgetPageResumePolicy.Action update=widgetPageResume.action(BootRecoveryCoordinator.boot(this),SystemClock.elapsedRealtime(),
                    AppPreferences.isControllerRequested(this)&&!controllerSession.isStopRequested(),AppPreferences.isWidgetDeckEnabled(this),
                    external,screen.awake(),screen.unlocked(),controllerInputReady&&privilege!=null&&privilege.isConnected());
            if(update==WidgetPageResumePolicy.Action.CANCEL)widgetPageResume.complete();
            else if(update==WidgetPageResumePolicy.Action.WAIT){
                main.removeCallbacks(restoreBootWidgetsAction);
                main.postDelayed(restoreBootWidgetsAction,1000L);return;
            }
            updateResume=update==WidgetPageResumePolicy.Action.OPEN;
        }
        BootRestorePolicy.WidgetAction action = BootRecoveryCoordinator.widgetAction(this,
                external, controllerInputReady && privilege != null && privilege.isConnected()
                        && !controllerSession.isStopRequested());
        if (!updateResume&&(action == BootRestorePolicy.WidgetAction.NONE
                || action == BootRestorePolicy.WidgetAction.WAIT)) return;
        if (!updateResume&&action == BootRestorePolicy.WidgetAction.CANCEL) {
            BootRecoveryCoordinator.finishWidgetRestore(this, "display connected or startup/widgets disabled");
            cancelBootWidgetRequest();
            return;
        }
        if (podWidgetDeckVisible) {
            if(widgetPageResume!=null)widgetPageResume.complete();
            BootRecoveryCoordinator.finishWidgetRestore(this, "Pod widgets already visible");
            return;
        }
        if (requestedRawState != RawPodInputController.STATE_NATIVE) {
            if(widgetPageResume!=null)widgetPageResume.complete();
            BootRecoveryCoordinator.finishWidgetRestore(this, "user selected Custom controls during startup");
            return;
        }
        if (!(updateResume?widgetPageResume.claim():BootRecoveryCoordinator.claimWidgetAttempt(this))) {
            if(widgetPageResume!=null)widgetPageResume.complete();
            BootRecoveryCoordinator.finishWidgetRestore(this,
                    "surface not confirmed after bounded attempts; mapped widget shortcut remains available");
            return;
        }
        int generation = ++bootWidgetRequestGeneration;
        Object connection = privilege.getConnectionIdentity();
        int page=WidgetPageResumePolicy.page(false,updateResume?widgetPageResume.pendingPage():-1,
                AppPreferences.getPreferredHomeWidget(this).id,AppPreferences.getEnabledWidgetPageIds(this));
        final boolean restoringUpdate=updateResume;
        int origin=restoringUpdate?WidgetRestoreReceipt.UPDATE:WidgetRestoreReceipt.BOOT;
        bootWidgetResult.begin(generation,origin,page,connection,SystemClock.elapsedRealtime());
        privilege.restorePodWidgetDeck(generation,origin,page, renderPodWidgetDeck(new String[0]), accepted -> {
            if (generation != bootWidgetRequestGeneration || controllerSession.isStopRequested()
                    || connection != privilege.getConnectionIdentity()) return;
            if (!restoringUpdate&&BootRecoveryCoordinator.widgetAction(this, externalDisplayConnected,
                    controllerInputReady) != BootRestorePolicy.WidgetAction.OPEN) return;
            if(restoringUpdate&&!widgetPageResume.pending())return;
            // A queued Binder reply isn't proof that the Surface/touch grab succeeded.
            // The visibility callback consumes the persisted boot request above.
            BootDiagnostics.record(this, restoringUpdate?"update_widgets_requested":"boot_widgets_requested", "helper accepted=" + accepted);
            main.removeCallbacks(restoreBootWidgetsAction);
            main.postDelayed(restoreBootWidgetsAction, 2000L);
        });
    }

    private String shizukuWaitingStatus() {
        if (AppPreferences.getPrivilegeMode(this) != AppPreferences.PrivilegeMode.SHIZUKU) {
            return "Waiting for root… · Shortcuts not ready";
        }
        return privilege.describeState() + " · Shortcuts not ready";
    }

    private void pushConnectedPoliciesOnce() {
        if (policiesPushedForConnection || privilege == null || !privilege.isConnected()) return;
        policiesPushedForConnection = true;
        TrackpadSettings.push(this, privilege);
        ReaderSettings.push(this, privilege);
        GestureModeSettings.push(this, privilege);
        WindowDistanceFeedbackSettings.push(this, privilege);
        privilege.configureStandbyShortcut(StandbyShortcutSettings.enabled(this));
        privilege.configureWidgetScreenshot(WidgetScreenshotSettings.enabled(this));
        privilege.configureWidgetWake(WidgetWakeSettings.enabled(this));
        pushWindowLayoutPolicy();
        privilege.setPodWidgetDeckEnabled(AppPreferences.isWidgetDeckEnabled(this));
        privilege.setPodWidgetDeckPages(AppPreferences.getEnabledWidgetPageIds(this));
        privilege.setSketchSettings(AppPreferences.getSketchSettings(this));
        privilege.setSketchDocument(SketchDocumentStore.load(this));
        privilege.setDisplayModeDpadEnabled(AppPreferences.isDisplayModeDpadEnabled(this));
        pushHomeButtonPolicy();
        if (!AppPreferences.isWidgetDeckEnabled(this)) {
            pendingWidgetDeckPreview = false;
            privilege.hidePodWidgetDeck();
        }
        // Artwork is intentionally queued last. It can no longer delay controller
        // adoption or leave the Start button waiting behind bitmap transfers.
        privilege.configureRendererFormatHandoff();
        privilege.configurePodTextAtlas();
        pushFeedbackPolicy();
        // Page indicator mode and the Wallpaper page's photo and settings (framing adopted on connect).
        privilege.configurePodPageIndicator(PageIndicator.get(this));
        privilege.configurePodCloseButton(WidgetCloseButton.get(this));
        privilege.configurePodStatusRow(StatusRowMode.get(this));
        privilege.configurePodVolumeOverlay(PodVolumeOverlaySettings.enabled(this));
        pushedPodTimeMode = pushedPodSensorMode = -1; // A new helper gets the tool screens again
        WallpaperStore.get(this).push(privilege, true, true);
        if (pendingWidgetDeckPreview && AppPreferences.isWidgetDeckEnabled(this)) {
            pendingWidgetDeckPreview = false;
            privilege.togglePodWidgetDeck(renderPodWidgetDeck(new String[0]));
        }
    }

    private void onRawCustomReady() {
        cancelWidgetDrop();
        requestedRawState = RawPodInputController.STATE_ACTIVE;
        setControllerState(AppPreferences.ControllerState.ACTIVE);
        AppPreferences.setBootTargetState(this, AppPreferences.ControllerState.ACTIVE);
        startControllerForeground(false);
        Log.i(TAG, "Raw custom gesture controller acknowledged ready");
    }

    private void onRawNativeReady() {
        forceNativeAfterPrivilegeLoss = false;
        AppPreferences.clearNativeFallback(this);
        requestedRawState = RawPodInputController.STATE_NATIVE;
        setControllerState(AppPreferences.ControllerState.NATIVE);
        AppPreferences.setBootTargetState(this, AppPreferences.ControllerState.NATIVE);
        pendingNativeSafetyMessage = null;
        startControllerForeground(true);
        checkMediaBridge();
        if (widgetDropAt >= 0) relayWidgetDropIfLasted();
        Log.i(TAG, "Raw native Air Mouse monitor acknowledged ready");
    }

    private void onPrivilegeStateChanged() {
        boolean connected = privilege != null && privilege.isConnected();
        Object connection = connected ? privilege.getConnectionIdentity() : null;
        if(!connected||connection!=privilegeConnectionIdentity)closePodBluetoothPairing();
        if(podBluetooth!=null&&(!connected||connection!=privilegeConnectionIdentity))podBluetooth.visible(false);
        if (connected && externalDisplayConnected
                && (!privilegeWasConnected || connection != privilegeConnectionIdentity)) {
            // Reconcile any orphaned Pod surface even if its last visibility
            // callback was lost while the app/helper connection was unavailable.
            privilege.hidePodWidgetDeck();
        }
        if (connected != privilegeWasConnected || connection != privilegeConnectionIdentity) {
            cancelBootWidgetRequest();
            policiesPushedForConnection = false;
            microphoneAppOpBaselineRestored = false;
            if (connected) main.post(this::resetLegacyGeminiExemption);
            invalidateInputReadiness();
            controllerStateSyncGeneration++;
            controllerStateSynced = false;
            controllerStateSyncPending = false;
            requestSent = false;
        }
        privilegeConnectionIdentity = connection;
        if(privilegeWasConnected&&!connected)schedulePodAccessRecovery(podWidgetDeckVisible&&!podWidgetDeckOpenedWithExternal);
        if (privilegeWasConnected && !connected
                && requestedRawState != RawPodInputController.STATE_STOPPED) {
            forceNativeAfterPrivilegeLoss = true;
            requestedRawState = RawPodInputController.STATE_NATIVE;
            requestSent = false;
            controllerStateSynced = false;
            controllerStateSyncPending = false;
            invalidateInputReadiness();
            pendingWidgetDeckPreview = false;
            podMicrophoneAccessDesired = false;
            podMicrophoneAppOpEnabled = false;
            podMicrophoneAppOpPending = false;
            podMicrophoneForegroundHostReady = false;
            podMicrophoneForegroundHostPending = false;
            ++podMicrophoneAccessGeneration;
            podVoiceReady = podVoiceWanted = podVoiceService = false;
            ++podVoiceGeneration;
            if (voiceCommands != null) { voiceCommands.close(); voiceCommands = null; }
            voiceCommandsMicWanted = voiceCommandsMicService = false;
            ++voiceCommandsMicGeneration;
            if (podSoundMeter != null && podSoundMeter.isRunning()) podSoundMeter.stop();
            AppPreferences.requestNativeFallback(this);
            removeLocalWindows();
            if (modeBanner != null) modeBanner.hide();
            Log.w(TAG, "Privilege connection lost; failing open to native Pod controls");
        }
        if (privilegeWasConnected && !connected) {
            // Also after an explicit Stop: the helper may go before it stops Toolkit's microphone service (Sound
            // Meter's, Bluetooth Voice's or Voice commands'). Toolkit stops its own; one that isn't running is fine.
            if (voiceCommands != null) { voiceCommands.close(); voiceCommands = null; }
            voiceCommandsMicWanted = voiceCommandsMicService = false;
            try { stopService(new Intent(this, MicrophoneForegroundService.class)); }
            catch (RuntimeException ignored) { }
        }
        privilegeWasConnected = connected;
        if(connected&&podSelectedAccessReady()){podAccessRecovery.cancel();main.removeCallbacks(openPodAccessAfterLoss);}
        handlePrivilegeState();
        reportWidgetStartupProgress();
    }
    private void schedulePodAccessRecovery(boolean wasVisible){
        if(podAccessRecovery.lost(wasVisible,externalDisplayConnected,AppPreferences.isControllerRequested(this),android.os.SystemClock.elapsedRealtime())){
            podAccessLostPage=podWidgetPage;main.removeCallbacks(openPodAccessAfterLoss);main.postDelayed(openPodAccessAfterLoss,1100L);
        }
    }
    private boolean podSelectedAccessReady(){
        if(privilege==null||!privilege.isModeReady(AppPreferences.getPrivilegeMode(this)))return false;
        if(AppPreferences.getPrivilegeMode(this)==AppPreferences.PrivilegeMode.ROOT)return true;
        try{return rikka.shizuku.Shizuku.pingBinder()&&rikka.shizuku.Shizuku.checkSelfPermission()==android.content.pm.PackageManager.PERMISSION_GRANTED;}
        catch(RuntimeException unavailable){return false;}
    }

    private void checkMediaBridge() {
        if (mediaBridgeChecked || privilege == null || !privilege.isConnected()) return;
        mediaBridgeChecked = true;
        privilege.getMediaState(state -> Log.i(TAG,
                state == null || state.length < 7 || state[0] == null || state[0].isBlank()
                        || MediaWidgetLayout.actions(state) == 0
                        ? "Media bridge ready; no controllable session"
                        : "Media bridge ready; controllable session available"));
    }

    private void showActivationHotspot() {
        removeLocalWindows();
        if (!privilege.isConnected()) {
            setControllerState(AppPreferences.ControllerState.STOPPED);
            StartupFeedback.show(feedbackRenderContext(this), false);
            return;
        }
        privilege.setRawGestureState(RawPodInputController.STATE_NATIVE);
        Log.i(TAG, "Requested raw native-mode activation monitor");
    }

    private void removeLocalWindows() {
        View controller = localController;
        View hotspot = activationHotspot;
        localController = null;
        activationHotspot = null;
        if (controller != null) PodWindowHost.remove(controller);
        if (hotspot != null) PodWindowHost.remove(hotspot);
    }

    private void setControllerState(AppPreferences.ControllerState state) {
        AppPreferences.setControllerState(this, state);
        Log.i(TAG, "Controller UI state=" + state);
        reportWidgetStartupProgress();
        updateShakeWatch(state);
    }

    /** The gyroscope runs only while Pod Trackpad is the active custom mode (the helper rechecks the mode). */
    private void updateShakeWatch(AppPreferences.ControllerState state) {
        boolean trackpad = state == AppPreferences.ControllerState.ACTIVE
                && "TRACKPAD".equals(AppPreferences.getGestureMode(this));
        if (shakeWatcher == null) {
            if (!trackpad) return;
            shakeWatcher = new PodShakeWatcher(this, () -> {
                if (privilege != null && AppPreferences.getControllerState(this) == AppPreferences.ControllerState.ACTIVE)
                    privilege.podShakeEnded();
            });
        }
        shakeWatcher.setActive(trackpad);
    }

    private boolean customGesturesAllowed() {
        return externalDisplayConnected
                || AppPreferences.areStandaloneGesturesAllowed(this);
    }

    private VoiceCommandSession voiceCommands;
    /** Voice commands' own claim on the microphone service, beside Bluetooth Input's Voice. */
    private int voiceCommandsMicGeneration;
    /** Wanted from the request (so the others don't stop the service under a start); service once it's running. */
    private boolean voiceCommandsMicWanted, voiceCommandsMicService;

    private VoiceCommandSession voiceCommands() {
        if (voiceCommands != null) return voiceCommands;
        voiceCommands = new VoiceCommandSession(this, new VoiceCommandSession.Host() {
            @Override public PrivilegeBridge bridge() {
                return privilege != null && privilege.isConnected() ? privilege : null;
            }
            @Override public boolean presenting() { return externalDisplayConnected; }
            @Override public Context renderContext() { return feedbackRenderContext(ControlOverlayService.this); }
            @Override public void microphone(boolean on, java.util.function.Consumer<Boolean> ready) {
                voiceCommandsMicrophone(on, ready);
            }
            @Override public void launch(String packageName) { launchExternalTarget(packageName); }
            @Override public void runAutomation(String key) { runAutomationTarget(key, "Voice commands"); }
            @Override public String gestureMode(String mode) {
                if (!customGesturesAllowed()) return "Needs an external display";
                AppPreferences.setGestureMode(ControlOverlayService.this, mode);
                if (requestedRawState == RawPodInputController.STATE_ACTIVE) privilege.setGestureMode(mode);
                else toggleCustomFromLongHome(externalDisplayConnected);  // Starts in the saved mode
                return null;
            }
            @Override public String customGestures(boolean on) {
                if ((requestedRawState == RawPodInputController.STATE_ACTIVE) == on) return null;
                if (on && !customGesturesAllowed())
                    return "Needs an external display";
                toggleCustomFromLongHome(externalDisplayConnected);
                return null;
            }
            @Override public String widgets(String what, int page) { return voiceWidgets(what, page); }
            @Override public String time(String command, int seconds) { return voiceTime(command, seconds); }
            @Override public boolean customActive() {
                return requestedRawState == RawPodInputController.STATE_ACTIVE;
            }
            @Override public void assistant(String choice) {
                if (controllerSession.isStopRequested()) return;
                launchAssistantChoice(externalDisplayConnected, choice);
            }
        });
        return voiceCommands;
    }

    private void voiceCommandsMicrophone(boolean on, java.util.function.Consumer<Boolean> ready) {
        PrivilegeBridge bridge = privilege;
        int generation = ++voiceCommandsMicGeneration;
        if (!on) {
            boolean used = voiceCommandsMicService;
            voiceCommandsMicWanted = voiceCommandsMicService = false;
            if (used && !podVoiceWanted && !podMicrophoneAccessDesired) stopMicrophoneService(bridge);
            ready.accept(false);
            return;
        }
        if (controllerSession.isStopRequested() || bridge == null || !bridge.isConnected()) { ready.accept(false); return; }
        voiceCommandsMicWanted = true;
        Runnable start = () -> bridge.setToolkitMicrophoneForeground(true, accepted -> {
            if (generation != voiceCommandsMicGeneration) {
                // Released while starting: stop it unless something else wants it now.
                if (accepted && !voiceCommandsMicWanted && !podVoiceWanted && !podMicrophoneAccessDesired)
                    stopMicrophoneService(bridge);
                return;
            }
            voiceCommandsMicService = accepted;
            // The service needs a moment before Android lets the recognizer use the microphone.
            main.postDelayed(() -> { if (generation == voiceCommandsMicGeneration) ready.accept(accepted); }, 250L);
        });
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            start.run();
            return;
        }
        // The first press grants Toolkit's own microphone permission through Shizuku or Root.
        bridge.setToolkitRuntimePermission(Manifest.permission.RECORD_AUDIO, true, accepted -> {
            if (generation != voiceCommandsMicGeneration) return;
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) start.run();
            else ready.accept(false);
        });
    }

    /** Stops Toolkit's own microphone service: through the helper, or directly when the helper is gone. */
    private void stopMicrophoneService(PrivilegeBridge bridge) {
        if (bridge != null && bridge.isConnected()) bridge.setToolkitMicrophoneForeground(false, null);
        else try { stopService(new Intent(this, MicrophoneForegroundService.class)); } catch (RuntimeException ignored) { }
    }

    /** A spoken Widget Deck command; null when done, else why not. */
    private String voiceWidgets(String what, int page) {
        if (externalDisplayConnected) return "Widgets show on the Pod screen when no external display is connected";
        if (!AppPreferences.isWidgetDeckEnabled(this)) return "Widget Deck is off · Turn it on in Toolkit's Settings";
        if (privilege == null || !privilege.isConnected()) return "Toolkit's helper isn't connected";
        int[] pages = AppPreferences.getEnabledWidgetPageIds(this);
        int target = AppPreferences.getPreferredHomeWidget(this).id;
        switch (what) {
            case "close" -> {
                if (!podWidgetDeckVisible) return "Widgets aren't open";
                privilege.hidePodWidgetDeck();
                return null;
            }
            case "page" -> {
                boolean shown = false;
                for (int id : pages) shown |= id == page;
                if (!shown) return "That widget is hidden · Show it in Customize Widget Deck";
                target = page;
            }
            case "tool" -> {
                boolean shown = false;
                for (int id : pages) shown |= id == AppPreferences.WidgetPage.SENSORS.id;
                if (!shown) return "Utilities is hidden · Show it in Customize Widget Deck";
                if (page < 1 || page > 4) return "Try again";
                openPodUtility(page);
                target = AppPreferences.WidgetPage.SENSORS.id;
                if (!podWidgetDeckVisible || podWidgetPage != target) {  // Already there: no page change
                    voiceToolPending = true;
                    voiceToolUntil = SystemClock.uptimeMillis() + 1_500L;
                    privilege.setPodWidgetDeckPages(pages);
                    privilege.showPodWidgetDeckPage(target, renderPodWidgetDeck(new String[0]));
                }
                updatePodSensorRegistration();
                pushPodToolModes(true);
                schedulePodWidgetRefresh();
                return null;
            }
            case "next", "previous" -> {
                if (podWidgetDeckVisible && pages.length > 0) {
                    int index = 0;
                    for (int i = 0; i < pages.length; i++) if (pages[i] == podWidgetPage) index = i;
                    index = (index + (what.equals("next") ? 1 : -1) + pages.length) % pages.length;
                    target = pages[index];
                }
            }
            default -> { }
        }
        privilege.setPodWidgetDeckPages(pages);
        privilege.showPodWidgetDeckPage(target, renderPodWidgetDeck(new String[0]));
        return null;
    }

    /** A spoken timer or stopwatch command (VoiceCommands id); opens Timer & Stopwatch. Null when done. */
    private String voiceTime(String command, int seconds) {
        if (externalDisplayConnected) return "Timers show on the Pod screen when no external display is connected";
        if (!AppPreferences.isWidgetDeckEnabled(this)) return "Widget Deck is off · Turn it on in Toolkit's Settings";
        if (privilege == null || !privilege.isConnected()) return "Toolkit's helper isn't connected";
        int[] pages = AppPreferences.getEnabledWidgetPageIds(this);
        boolean shown = false;
        for (int id : pages) shown |= id == AppPreferences.WidgetPage.TIME_TOOLS.id;
        if (!shown) return "Timer & Stopwatch is hidden · Show it in Customize Widget Deck";
        long now = SystemClock.elapsedRealtime();
        switch (command) {
            case "timer" -> {
                if (seconds <= 0) return "Say how long, like \u201c5 minutes\u201d";
                podTimeMode = 1;
                timerRemainingMs = Math.min(TIMER_MAX_MS, seconds * 1000L);
                timerTotalMs = timerRemainingMs;
                timerStartedAt = now;
                timerRunning = true;
            }
            case "timer_pause" -> {
                if (!timerRunning) return "No timer is running";
                podTimeMode = 1;
                timerRemainingMs = currentTimerRemaining(now);
                timerRunning = false;
            }
            case "timer_resume" -> {
                if (timerRunning) return "The timer is already running";
                if (timerRemainingMs <= 0L) return "There's no timer to resume";
                podTimeMode = 1;
                timerStartedAt = now;
                timerRunning = true;
            }
            case "timer_cancel" -> {
                if (!timerRunning && timerRemainingMs <= 0L) return "No timer is set";
                podTimeMode = 1;
                timerRemainingMs = 0L;
                timerTotalMs = 0L;
                timerRunning = false;
            }
            case "stopwatch_start" -> {
                podTimeMode = 2;
                if (!stopwatchRunning) { stopwatchStartedAt = now; stopwatchRunning = true; }
            }
            case "stopwatch_stop" -> {
                if (!stopwatchRunning) return "The stopwatch isn't running";
                podTimeMode = 2;
                stopwatchElapsedMs += now - stopwatchStartedAt;
                stopwatchRunning = false;
            }
            case "stopwatch_reset" -> {
                podTimeMode = 2;
                stopwatchElapsedMs = 0L;
                stopwatchRunning = false;
            }
            default -> { return "Try again"; }
        }
        privilege.setPodWidgetDeckPages(pages);
        privilege.showPodWidgetDeckPage(AppPreferences.WidgetPage.TIME_TOOLS.id, renderPodWidgetDeck(new String[0]));
        schedulePodWidgetRefresh();
        return null;
    }

    private void onExternalDisplayChanged(boolean connected) {
        boolean wasConnected = externalDisplayConnected;
        boolean widgetOwnedPodInput = podWidgetDeckVisible;
        externalDisplayConnected = connected;
        WidgetSetupHandoff.displayEdge(this,connected);
        if (connected) {
            if(widgetPageResume!=null)widgetPageResume.dismiss();
            BootRecoveryCoordinator.finishWidgetRestore(this, "external display connected during boot recovery");
            cancelBootWidgetRequest();
        }
        if (connected && !wasConnected) WidgetSetupHandoff.notifyConnected(this);
        if(widgetSetupCoordinator!=null)widgetSetupCoordinator.kick();
        Log.i(TAG, connected ? "External display session connected"
                : "External display session disconnected");
        if (connected && !externalWidgetPreviewVisible) {
            pauseWidgetRuntime("External display or Miracast connected");
            stopPodSoundMeter();
        }
        if (connected) {
            // Local page lifetime must not depend on an RPC succeeding while the
            // helper is reconnecting. The helper also closes its own surface.
            podWidgetDeckVisible = false;
            if (podDebugging != null) podDebugging.visible(false);
            if (podCamera != null) podCamera.visible(false);
            if (podVolume != null) podVolume.setVisible(false);
            if (wifiStatusMonitor != null) wifiStatusMonitor.stop();
            cancelPodWidgetRefresh();
            updatePodSensorRegistration();
        }
        if (privilege != null && privilege.isConnected()) {
            privilege.setCustomGestureActivationAllowed(customGesturesAllowed());
            pushHomeButtonPolicy();
            if (connected) {
                privilege.hidePodWidgetDeck();
                Log.i(TAG, "HDMI or Miracast connected; closed Pod-only Widget Deck");
            }
        }
        if (connected && widgetOwnedPodInput
                && requestedRawState != RawPodInputController.STATE_STOPPED) {
            // The helper performs the same release independently. Keep app state in
            // agreement so a delayed policy sync cannot put Custom mode back afterward.
            requestNativeForDisplaySafety(
                    "External display connected · Widget Deck closed · native controls restored");
        } else if (wasConnected && !connected
                && !AppPreferences.areStandaloneGesturesAllowed(this)
                && requestedRawState == RawPodInputController.STATE_ACTIVE) {
            requestNativeForDisplaySafety(
                    "External display disconnected · native controls restored");
        } else if (connected
                && requestedRawState == RawPodInputController.STATE_NATIVE) {
            // Reconnecting never re-enables Custom mode automatically.
            startControllerForeground(true);
        }
        if(connected||wasConnected){
            main.removeCallbacks(relayWidgetDropAction);
            if(connected){
                widgetDropAt=-1;
                relayWidgetDisplayConnection(true);
            }else{
                // The listener has already filtered brief drops. Unknown outputs
                // and XR mode changes retain the longer disconnect fallback.
                widgetDropAt=SystemClock.elapsedRealtime();
                monitorRemoved = externalDisplayMonitor != null && externalDisplayMonitor.removedMonitor();
                main.postDelayed(relayWidgetDropAction,WidgetDisconnectPolicy.delay(monitorRemoved));
            }
        }
    }

    private boolean monitorRemoved;
    private long widgetDropAt=-1;
    private final Runnable relayWidgetDropAction=this::relayWidgetDropIfLasted;

    private void cancelWidgetDrop() {
        widgetDropAt = -1;
        main.removeCallbacks(relayWidgetDropAction);
    }

    /** Recovery uses the existing input-ready event, never a polling loop or a disconnected boot. */
    private void relayWidgetDropIfLasted(){
        long now = SystemClock.elapsedRealtime();
        if (widgetDropAt < 0 || now - widgetDropAt < WidgetDisconnectPolicy.delay(monitorRemoved)) return;
        long until = WidgetDisconnectPolicy.relayDeadline(widgetDropAt, now, externalDisplayConnected, monitorRemoved);
        if (until == 0 || podWidgetDeckVisible || controllerSession.isStopRequested()
                || ExternalDisplayMonitor.isExternalOrMiracastActive(this)
                || !AppPreferences.isControllerRequested(this) || !AppPreferences.isWidgetDeckEnabled(this)
                || DisconnectAutomation.load(this).effectiveShow() == DisconnectAutomation.SHOW_NOTHING) {
            cancelWidgetDrop();
            return;
        }
        if (!controllerInputReady || privilege == null || !privilege.isConnected()
                || requestedRawState != RawPodInputController.STATE_NATIVE) return;
        cancelWidgetDrop();
        relayWidgetDisplayConnection(false, now, until);
    }

    private void relayWidgetDisplayConnection(boolean connected){
        long now = SystemClock.elapsedRealtime();
        relayWidgetDisplayConnection(connected, now, connected ? 0 : now + WidgetDisconnectPolicy.WINDOW_MS);
    }

    private void relayWidgetDisplayConnection(boolean connected, long observed, long until){
        int ticket=++widgetDisconnectEvent;
        if(privilege==null||!privilege.isConnected()||controllerSession.isStopRequested()
                ||!AppPreferences.isControllerRequested(this))return;
        if(!connected&&(!AppPreferences.isWidgetDeckEnabled(this)||requestedRawState!=RawPodInputController.STATE_NATIVE))return;
        byte[] frame=connected?null:renderPodWidgetDeck(new String[0]);
        privilege.notifyWidgetDisplayConnection(connected,observed,until,frame,()->widgetDisconnectEvent==ticket
                &&!controllerSession.isStopRequested()&&AppPreferences.isControllerRequested(this)
                &&(connected||requestedRawState==RawPodInputController.STATE_NATIVE));
        Log.i("INAIRWidgetDisconnect",connected?"External connection relayed; pending Pod handoff cancelled"
                :"Confirmed app disconnect relayed with fresh widget artwork");
    }

    private void replyMissedWidgetDisconnect(long request,long until){
        if(request<=0||until<=SystemClock.elapsedRealtime()||until-SystemClock.elapsedRealtime()>WidgetDisconnectPolicy.WINDOW_MS
                ||!canReplyMissedWidgetDisconnect())return;
        int ticket=widgetDisconnectEvent;
        byte[] frame=renderPodWidgetDeck(new String[0]);
        privilege.completeWidgetDisconnectRecovery(request,until,frame,()->widgetDisconnectEvent==ticket&&canReplyMissedWidgetDisconnect());
    }

    private boolean canReplyMissedWidgetDisconnect(){
        return privilege!=null&&privilege.isConnected()&&controllerInputReady&&!controllerSession.isStopRequested()
                &&AppPreferences.isControllerRequested(this)&&AppPreferences.isWidgetDeckEnabled(this)
                &&requestedRawState==RawPodInputController.STATE_NATIVE&&!externalDisplayConnected&&!podWidgetDeckVisible;
    }

    private LgRemoteController widgetTvRemote;
    private LgRemoteController tvRemote(){
        if(widgetTvRemote==null){
            widgetTvRemote=new LgRemoteController(this,this::schedulePodWidgetRefresh);
            widgetTvRemote.mediaControls=this::returnToMediaControls;
        }
        return widgetTvRemote;
    }
    private byte[] renderTvRemote(LgRemotePanel.Frame frame){
        PodWidgetDeckActivity.DeckState snapshot=snapshotNonBluetoothPage(true);
        snapshot.tvRemote=frame;
        return PodWidgetDeckActivity.renderPage(this,new String[0],privilege.describeState(),snapshot,WidgetPages.TV_REMOTE);
    }
    private boolean podWidgetPageUsable(int page){
        return podWidgetDeckVisible && podWidgetPage==page && !podWidgetDeckOpenedWithExternal && !externalDisplayConnected
                && privilege!=null && privilege.isConnected();
    }
    /** Media Controls borrows TV Remote's setup pages for the receivers it can play. */
    private void openMediaSetup(ManualMediaAddress.Kind kind){
        if(!podWidgetPageUsable(1))return;
        tvRemote().visible(true);
        widgetTvRemote.mediaOptions(kind);
        showTvRemote();
    }
    /** The TV remote for the device that Media Controls shows. */
    private void openMediaRemote(){
        if(!podWidgetPageUsable(1))return;
        tvRemote().visible(true);
        widgetTvRemote.open(RemoteCastNotificationService.shownRemote());
        showTvRemote();
        HapticEngine.perform(this,HapticEngine.TICK);
    }
    private void showTvRemote(){
        LgRemotePanel.Frame frame=widgetTvRemote.frame();
        irPageFlip().update(widgetTvRemote.flipRemote());
        privilege.openRemotePage(WidgetPages.TV_REMOTE,renderTvRemote(frame),frame.keys());
    }
    private void returnToMediaControls(){
        if(!podWidgetPageUsable(WidgetPages.TV_REMOTE))return;
        NetworkCastMedia.visible(this,true); // The page opens with its source already connecting.
        privilege.getMediaState(state->{
            if(!podWidgetPageUsable(WidgetPages.TV_REMOTE) || !widgetTvRemote.leavingForMedia())return;
            privilege.updatePodMediaTimeline(state); // The buttons of the device that opens, not of the last one shown.
            privilege.openRemotePage(1,PodWidgetDeckActivity.renderPage(
                    this,state,privilege.describeState(),snapshotNonBluetoothPage(true),1),new int[0]);
        });
    }
    /** The TV page's tap count when the handoff started: any later tap there ends it (its own redraws don't). */
    private int networkHandoffTaps=-1;
    private LgRemoteController.ForegroundSearch networkHandoffTarget;
    private long networkHandoffExpires,networkHandoffTicket;
    private Object networkHandoffSession;
    private static final java.security.SecureRandom podTvTickets=new java.security.SecureRandom();

    private String networkHandoffBlock() {
        if(widgetTvRemote==null || !podWidgetDeckVisible || podWidgetPage!=WidgetPages.TV_REMOTE)return "widget_inactive";
        if(podWidgetDeckOpenedWithExternal || externalDisplayConnected)return "external_display";
        if(privilege==null || !privilege.isConnected())return "helper_disconnected";
        return null;
    }
    static long queueTvSetup(Context app,LgRemoteController.ForegroundSearch route){
        ControlOverlayService service=instance;
        if(service==null || service.widgetSetupCoordinator==null || !AppPreferences.isWidgetDeckEnabled(app)
                || !AppPreferences.isControllerRequested(app) || !AppPreferences.areRemoteCastControlsEnabled(app))return 0;
        long ticket=WidgetSetupHandoff.requestTv(app,route);
        if(ticket==0)return 0;
        if(service.externalDisplayConnected)WidgetSetupHandoff.notifyConnected(app);
        service.widgetSetupCoordinator.kick();
        return ticket;
    }
    static void resumePodTvRemote(String id){resumePodTvRemote(id,false);}
    /**
     * {@code approval}: continue a paused first LG approval (the Pod's remote asks the TV again). False when the Pod
     * isn't showing that TV's remote, so nothing was sent.
     */
    static boolean resumePodTvRemote(String id,boolean approval){
        ControlOverlayService service=instance;
        return service!=null && service.widgetTvRemote!=null && service.podWidgetDeckVisible
                && service.podWidgetPage==WidgetPages.TV_REMOTE && service.widgetTvRemote.resumeSavedRemote(id,approval);
    }
    static boolean openForegroundSearch(LgRemoteController source) {
        ControlOverlayService service = instance;
        String block=service==null?"service_unavailable":service.networkHandoffBlock();
        if(block==null && (source!=service.widgetTvRemote || source.blockedForegroundSearch()==null))block="request_changed";
        if(block!=null){
            android.util.Log.i("ToolkitTvSetup","pod_setup_declined "+block);
            return false;
        }
        if(ownsPodTvRequest(service.networkHandoffTicket))return true;
        Object session=service.privilege.widgetSetupSession();
        if(session==null)return false;
        service.networkHandoffSession=session;
        service.networkHandoffTarget = source.blockedForegroundSearch();
        service.networkHandoffTaps = source.taps();
        long ticket;
        do{ticket=podTvTickets.nextLong() & Long.MAX_VALUE;}while(ticket==0);
        final long claim=ticket;
        service.networkHandoffTicket=claim;
        service.networkHandoffExpires=android.os.SystemClock.elapsedRealtime()+WidgetSetupPolicy.POD_TV_TIMEOUT_MS;
        service.main.postDelayed(()->rejectForegroundSearch(claim,"activity_timeout"),WidgetSetupPolicy.POD_TV_TIMEOUT_MS);
        try{
            service.privilege.androidWidgetSetup(WidgetSetupPolicy.OPEN_POD_TV,claim,service.networkHandoffExpires,result->{
                if(!WidgetSetupPolicy.REQUESTED.equals(result))rejectForegroundSearch(claim,"helper_launch_unavailable");
            });
        }catch(java.util.concurrent.RejectedExecutionException busy){rejectForegroundSearch(claim,"helper_busy");}
        return true;
    }
    static boolean ownsPodTvRequest(long ticket){
        return podTvRefusal(ticket)==null;
    }
    /** Why the Pod-screen page may not take this request, or null if it may. Logged when it refuses. */
    static String podTvRefusal(long ticket){
        ControlOverlayService service=instance;
        if(service==null)return "service_unavailable";
        if(ticket<=0 || ticket!=service.networkHandoffTicket)return "request_unknown";
        if(android.os.SystemClock.elapsedRealtime()>=service.networkHandoffExpires)return "request_expired";
        String block=service.networkHandoffBlock();
        if(block!=null)return block;
        if(service.networkHandoffSession!=service.privilege.widgetSetupSession())return "helper_changed";
        if(!new PodWidgetWakeState(service).unlocked())return "pod_locked";
        if(!AppPreferences.isControllerRequested(service))return "controller_stopped";
        if(!AppPreferences.isWidgetDeckEnabled(service))return "widget_deck_off";
        if(service.networkHandoffTaps!=service.widgetTvRemote.taps())return "page_changed";
        if(service.networkHandoffTarget==null || !service.networkHandoffTarget.equals(service.widgetTvRemote.blockedForegroundSearch()))
            return "request_changed";
        return null;
    }
    private void clearNetworkHandoff(){
        networkHandoffTicket=0;networkHandoffSession=null;networkHandoffTaps=-1;networkHandoffTarget=null;
    }
    static void rejectForegroundSearch(long ticket,String reason){
        ControlOverlayService service=instance;
        if(service==null || ticket<=0 || ticket!=service.networkHandoffTicket){
            // The Pod page refused a request this service doesn't own (no service, unknown ticket): still say why.
            if(reason.startsWith("activity_ineligible") || reason.startsWith("request_changed"))
                android.util.Log.i("ToolkitTvSetup","pod_setup_refused "+reason);
            return;
        }
        int taps=service.networkHandoffTaps;
        LgRemoteController.ForegroundSearch target=service.networkHandoffTarget;
        service.clearNetworkHandoff();
        android.util.Log.i("ToolkitTvSetup","pod_setup_ended "+reason);
        if(target!=null && service.widgetTvRemote!=null && service.widgetTvRemote.taps()==taps)
            service.widgetTvRemote.foregroundUnavailable(target);
    }
    static LgRemoteController.ForegroundSearch takeForegroundSearch(long ticket){
        if(!ownsPodTvRequest(ticket))return null;
        ControlOverlayService service=instance;
        LgRemoteController.ForegroundSearch target=service.networkHandoffTarget;
        service.clearNetworkHandoff();
        android.util.Log.i("ToolkitTvSetup","pod_setup_received");
        service.privilege.hidePodWidgetDeck();
        return target;
    }
    private PodWifiController podWifi;

    private void resetPodWifiPanel() {
        if(podWifi!=null)podWifi.close();
    }

    private void handlePodWifiAction(int action) {
        if(podWifi==null)podWifi=new PodWifiController(this,privilege,this::schedulePodWidgetRefresh);
        if(action==ClockShortcuts.WIFI)podWifi.open();
        else if(action==ClockShortcuts.WIFI_CLOSE)podWifi.close();
        else podWifi.action(action);
        schedulePodWidgetRefresh();
    }

    private void applyDisplayPolicyChange() {
        if (privilege != null && privilege.isConnected()) {
            privilege.setCustomGestureActivationAllowed(customGesturesAllowed());
        }
        if (!customGesturesAllowed()
                && requestedRawState == RawPodInputController.STATE_ACTIVE) {
            requestNativeForDisplaySafety(
                    "Standalone gestures disabled · native controls restored");
        }
    }

    private void applyWidgetDeckPolicy() {
        boolean enabled = AppPreferences.isWidgetDeckEnabled(this);
        if(!enabled)cancelWidgetDrop();
        if(!enabled&&widgetPageResume!=null){widgetPageResume.dismiss();cancelBootWidgetRequest();
            if(widgetSetupCoordinator!=null)widgetSetupCoordinator.cancel();}
        if (privilege != null && privilege.isConnected()) {
            privilege.setPodWidgetDeckEnabled(enabled);
            privilege.configureWidgetWake(WidgetWakeSettings.enabled(this));
            privilege.setPodWidgetDeckPages(AppPreferences.getEnabledWidgetPageIds(this));
            privilege.setSketchSettings(AppPreferences.getSketchSettings(this));
            privilege.setSketchDocument(SketchDocumentStore.load(this));
            if (!enabled) privilege.hidePodWidgetDeck();
        }
        if (!enabled) {
            pendingWidgetDeckPreview = false;
            podWidgetDeckVisible = false;
            cancelPodWidgetRefresh();
            pauseWidgetRuntime("Widget Deck disabled");
            stopPodSensors();
            PodWidgetDeckActivity.closeIfVisible();
            Log.i(TAG, "Widget Deck disabled; all standalone surfaces closed");
        }
    }

    private void pushHomeButtonPolicy() {
        if (privilege == null || !privilege.isConnected()) return;
        privilege.setHomeButtonPolicy(
                AppPreferences.HomeAction.INAIR_DEFAULT.code,
                AppPreferences.getStandaloneHomeAction(this).code,
                AppPreferences.ShortcutAction.NATIVE_DEFAULT.code,
                AppPreferences.getCenterHomeAction(this, false).code,
                AppPreferences.ShortcutAction.NATIVE_DEFAULT.code,
                AppPreferences.getCenterVolumeAction(this, false).code,
                AppPreferences.getPreferredHomeWidget(this).id);
        privilege.configureExternalModeShortcutsFromPreferences();
        // The automation cards name the shortcut that switches modes; a remapping change redraws them.
        AutomationGestureCards.push(feedbackRenderContext(this), this, privilege);
    }

    private void pushFeedbackPolicy() {
        if (privilege == null || !privilege.isConnected()) return;
        pushFeedbackPolicy(this, privilege);
    }

    /**
     * Draws the gesture popup pictures, one set at a time and in order. Never on the main thread: drawing them takes
     * seconds on the Pod, and after a restart a shortcut pressed meanwhile waited for it.
     */
    private static final java.util.concurrent.ExecutorService FEEDBACK_ART =
            java.util.concurrent.Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "ToolkitFeedbackArt");
                thread.setDaemon(true);
                return thread;
            });

    /** The newest set asked for: an older set still being drawn is dropped (a newer one replaces it). */
    private static final java.util.concurrent.atomic.AtomicLong FEEDBACK_ART_GENERATION =
            new java.util.concurrent.atomic.AtomicLong();

    private static void pushFeedbackPolicy(Context context, PrivilegeBridge bridge) {
        AppPreferences.PopupDuration popup = AppPreferences.getPopupDuration(context);
        AppPreferences.HapticStrength haptic = AppPreferences.getHapticStrength(context);
        bridge.setControllerFeedbackPolicy(popup.milliseconds, haptic.amplitudeScale,
                AppPreferences.getGesturePopupStyle(context).code);
        Context renderContext = feedbackRenderContext(context);
        long generation = FEEDBACK_ART_GENERATION.incrementAndGet();
        FEEDBACK_ART.execute(() -> {
            if (generation != FEEDBACK_ART_GENERATION.get()) return;  // A newer set (a reconnect, a setting) follows
            Map<String, byte[]> assets;
            try {
                assets = ControllerFeedbackAssets.render(renderContext);
            } catch (RuntimeException failed) {
                Log.w(TAG, "Gesture popup pictures not drawn: " + failed.getClass().getSimpleName());
                return;
            }
            // Sent only while a helper is connected (callRemote); a newer set, drawn for a new connection or
            // setting, replaces this one, so this one stops.
            for (Map.Entry<String, byte[]> asset : assets.entrySet()) {
                if (generation != FEEDBACK_ART_GENERATION.get()) return;
                bridge.setControllerFeedbackAsset(asset.getKey(), asset.getValue());
            }
        });
        DrawModeController.pushPreviewChoice(context, bridge);
        DrawModeController.pushSheet(renderContext, bridge); // The Draw mode hold sheet
        AutomationGestureCards.push(renderContext, context, bridge);
    }

    private static Context feedbackRenderContext(Context context) {
        DisplayManager manager = context.getSystemService(DisplayManager.class);
        Display best = null;
        long bestArea = 0L;
        if (manager != null) {
            for (Display display : manager.getDisplays()) {
                if (display == null || display.getDisplayId() == Display.DEFAULT_DISPLAY
                        || display.getDisplayId() == 2
                        || display.getState() != Display.STATE_ON) continue;
                android.graphics.Point size = new android.graphics.Point();
                display.getRealSize(size);
                long area = (long) size.x * size.y;
                if (area > bestArea) {
                    best = display;
                    bestArea = area;
                }
            }
        }
        return best == null ? context : context.createDisplayContext(best);
    }

    private void handleMappedAction(boolean presenting,
            AppPreferences.HomeAction action, int source) {
        handleMappedAction(presenting, action, source, ExternalShortcutPolicy.UNKNOWN);
    }

    private void handleMappedAction(boolean presenting,
            AppPreferences.HomeAction action, int source, int windowMode) {
        Log.i(TAG, "Mapped action=" + action + " presenting=" + presenting
                + " source=" + source);
        if (!privilege.isConnected()
                && action != AppPreferences.HomeAction.SYSTEM_ASSISTANT
                && action != AppPreferences.HomeAction.LAUNCH_APP) {
            StartupFeedback.show(feedbackRenderContext(this), false);
            return;
        }
        switch (action) {
            case WINDOW_CONTROLS -> {
                if (!presenting) {
                    modeBanner.showHomeAction("WINDOW CONTROLS UNAVAILABLE",
                            "Connect USB-C, HDMI, or start Pod Miracast", -1, false);
                    return;
                }
                privilege.setDisplayModeDpadEnabled(
                        AppPreferences.isDisplayModeDpadEnabled(this));
                privilege.toggleDisplayModeMenu();
            }
            case TOGGLE_GESTURES -> toggleCustomFromLongHome(presenting);
            case SYSTEM_ASSISTANT -> launchSystemAssistant(presenting, source, windowMode);
            case PREFERRED_WIDGET -> openPreferredHomeWidget(presenting);
            case LAUNCH_APP -> launchMappedApp(presenting, source, windowMode);
            case RUN_AUTOMATION -> {
                if (!presenting || !ShortcutSlots.valid(windowMode)) {
                    modeBanner.showAutomation("RUN AUTOMATION UNAVAILABLE",
                            "Connect an external display", true);
                    return;
                }
                runAutomationTarget(AppPreferences.getExternalAppPackage(this, windowMode, source),
                        "Button & touch remapping");
            }
            case SEND_IR -> {
                if (!presenting || !ShortcutSlots.valid(windowMode)) {
                    modeBanner.showAutomation("REMOTE COMMAND UNAVAILABLE",
                            "Connect an external display", true);
                    return;
                }
                sendRemoteTarget(AppPreferences.getExternalAppPackage(this, windowMode, source),
                        "Button & touch remapping");
            }
            case VOICE_COMMANDS -> { if (!controllerSession.isStopRequested()) voiceCommands().press(presenting, ShortcutSlots.window(windowMode)); }
            case NONE -> modeBanner.showHomeAction("SHORTCUT DISABLED",
                    "No action is assigned", -1, true);
            case INAIR_DEFAULT -> {
                // This callback is normally impossible for the stock route because the
                // privileged helper releases Home completely. Ignore stale policy events.
                Log.i(TAG, "Ignored stale custom Long Home event for INAIR default");
            }
        }
    }

    private void toggleCustomFromLongHome(boolean presenting) {
        if (requestedRawState == RawPodInputController.STATE_ACTIVE) {
            requestedRawState = RawPodInputController.STATE_NATIVE;
            requestSent = false;
            setControllerState(AppPreferences.ControllerState.STARTING);
            handlePrivilegeState();
            return;
        }
        if (!presenting && !AppPreferences.areStandaloneGesturesAllowed(this)) {
            modeBanner.showHomeAction("CUSTOM GESTURES UNAVAILABLE",
                    "Connect an external display or start Pod Miracast", -1, false);
            return;
        }
        requestedRawState = RawPodInputController.STATE_ACTIVE;
        requestSent = false;
        setControllerState(AppPreferences.ControllerState.STARTING);
        handlePrivilegeState();
    }

    private void openPreferredHomeWidget(boolean presenting) {
        if (presenting || !AppPreferences.isWidgetDeckEnabled(this)) {
            modeBanner.showHomeAction("PREFERRED WIDGET UNAVAILABLE",
                    presenting ? "Disconnect USB-C, HDMI, or Pod Miracast"
                            : "Enable Widget Deck in Settings", -1, false);
            return;
        }
        AppPreferences.WidgetPage page = AppPreferences.getPreferredHomeWidget(this);
        privilege.setPodWidgetDeckPages(AppPreferences.getEnabledWidgetPageIds(this));
        privilege.showPodWidgetDeckPage(page.id, renderPodWidgetDeck(new String[0]));
    }

    private void launchMappedApp(boolean presenting, int source, int windowMode) {
        if (presenting && ShortcutSlots.valid(windowMode)) {
            launchExternalTarget(AppPreferences.getExternalAppPackage(this, windowMode, source));
            return;
        }
        String packageName = source == 0
                ? AppPreferences.getHomeAppPackage(this, presenting)
                : source == 3 || source == 4
                ? AppPreferences.getEdgeHoldAppPackage(this, source == 4)
                : source == 5 || source == 6
                ? AppPreferences.getSideHoldAppPackage(this, source == 6)
                : AppPreferences.getShortcutAppPackage(
                        this, presenting, source == 1);
        launchPackage(packageName, presenting, "SHORTCUT APP UNAVAILABLE");
    }

    void sendRemoteTarget(String target, String where) {
        if (RemoteShortcut.network(target)) {
            RemoteShortcut.send(getApplicationContext(), target, privilege.remoteShortcutGuard(), () -> instance == this && running
                    && !controllerSession.isStopRequested() && AppPreferences.isControllerRequested(this), note -> {
                if (note == null || VoiceTv.STOPPED.equals(note)) return;
                boolean info = VoiceTv.SOURCE_MENU.equals(note) || VoiceTv.ALREADY_ON.equals(note)
                        || VoiceTv.ALREADY_OFF.equals(note);
                modeBanner.showAutomation("REMOTE COMMAND", note, !info);
            });
        } else if (IrSend.valid(target)) {
            IrSend.send(this, target, problem -> {
                if (problem != null) modeBanner.showAutomation("IR BUTTON NOT SENT", problem, true);
            });
        } else modeBanner.showAutomation("CHOOSE A REMOTE COMMAND", "Pick one in " + where, true);
    }

    /**
     * Run automation. An app's rule: the app opens when it isn't open; when it is, it comes to the
     * front and its rule runs again. A display trigger runs its actions. Off, empty or removed: a popup says so.
     * {@code where}: the page to choose another automation on.
     */
    void runAutomationTarget(String key, String where) {
        String name = AutomationRunner.name(this, key);
        switch (AutomationRunner.status(this, key)) {
            case NOT_SET -> modeBanner.showAutomation("CHOOSE AN AUTOMATION", "Pick one in " + where, true);
            case REMOVED -> modeBanner.showAutomation("AUTOMATION NOT FOUND",
                    name + " has no automation now. Choose another in " + where, true);
            case OFF -> modeBanner.showAutomation("AUTOMATION IS OFF", name + " · Turn it on in Automations", true);
            case NO_ACTIONS -> modeBanner.showAutomation("NO ACTIONS SET", name + " · Choose actions in Automations", true);
            case READY -> {
                if (ConnectAutomation.Trigger.forResultKey(key) != null) {
                    privilege.testAutomation(key, outcome -> {
                        // Set to let the earlier run finish, and it's still going.
                        if (outcome == AutomationResults.TEST_STILL_RUNNING) modeBanner.showAutomation(
                                "STILL RUNNING", name + " · It's set to let the earlier run finish", true);
                        else if (outcome != AutomationResults.TEST_RAN) modeBanner.showAutomation("COULDN'T RUN",
                                "Needs INAIR Home or an app in front, and Toolkit's controls running", true);
                    });
                    return;
                }
                privilege.openWindowPackages(open -> {
                    boolean isOpen = java.util.Arrays.asList(open).contains(key);
                    // Open, or bring forward. A new window gets its rule as it opens.
                    launchExternalTarget(key);
                    if (!isOpen) return;
                    main.postDelayed(() -> privilege.testAutomation(key, outcome -> {
                        if (outcome == AutomationResults.TEST_STILL_RUNNING) modeBanner.showAutomation(
                                "STILL RUNNING", name + " · It's set to let the earlier run finish", true);
                        else if (outcome == AutomationResults.TEST_UNAVAILABLE) modeBanner.showAutomation(
                                "COULDN'T RUN", "Toolkit's controls need to be running", true);
                    }), 1200L);
                });
            }
        }
    }

    private boolean pendingBackgroundStartResetBusy;

    private void resetPendingBackgroundStarts() {
        if (pendingBackgroundStartResetBusy || privilege == null || !privilege.isConnected()
                || LaunchPermissions.pending(this).isEmpty()) return;
        pendingBackgroundStartResetBusy = true;
        privilege.resetPendingBackgroundStarts();
        // One attempt per connection change is enough; a later connection tries again.
        main.postDelayed(() -> pendingBackgroundStartResetBusy = false, 30_000L);
    }

    /**
     * An external-display app, activity or app shortcut, opened by the helper on
     * INAIR's launcher display (the route assistant apps use). A plain app still opens the old
     * way when no helper is connected.
     */
    private void launchExternalTarget(String stored) {
        LaunchTarget target = LaunchTarget.parse(stored);
        if (target == null) {
            modeBanner.showHomeAction("SHORTCUT APP UNAVAILABLE",
                    "Choose an app, activity or shortcut in Button & touch remapping", -1, false);
            return;
        }
        if (privilege == null || !privilege.isConnected()) {
            if (target.kind == LaunchTarget.Kind.APP) {
                launchPackage(target.packageName, true, "SHORTCUT APP UNAVAILABLE");
            } else {
                modeBanner.showHomeAction("SHORTCUT UNAVAILABLE",
                        "Connect Shizuku or root in Toolkit", -1, false);
            }
            return;
        }
        boolean always = target.kind == LaunchTarget.Kind.SHORTCUT
                && LaunchPermissions.alwaysAllowed(this, target.packageName);
        privilege.launchTarget(target, always, result -> {
            if (!"accepted".equals(result)) Log.i(TAG, "Launch target " + target.kind + ": " + result);
            switch (result) {
                case "accepted", "busy", "denied", "no_answer", "cancelled" -> { }
                case "accepted_always" -> LaunchPermissions.rememberAlways(this, target.packageName);
                case "unavailable" -> {
                    // An older helper without build 670's route: a plain app opens the old way.
                    if (target.kind == LaunchTarget.Kind.APP)
                        launchPackage(target.packageName, true, "SHORTCUT APP UNAVAILABLE");
                    else modeBanner.showHomeAction("COULD NOT OPEN",
                            "Reopen Toolkit, then try again", -1, false);
                }
                case "app_unavailable" -> modeBanner.showHomeAction("APP NOT INSTALLED",
                        "Choose another in Button & touch remapping", -1, false);
                case "activity_unavailable" -> modeBanner.showHomeAction("ACTIVITY UNAVAILABLE",
                        "The app removed it or doesn't allow it", -1, false);
                case "shortcut_unavailable" -> modeBanner.showHomeAction("SHORTCUT UNAVAILABLE",
                        "The app removed it. Choose another in Button & touch remapping", -1, false);
                case "display_unavailable" -> modeBanner.showHomeAction("SHORTCUT UNAVAILABLE",
                        "Connect the external display, then try again", -1, false);
                case "permission_needed" -> modeBanner.showHomeAction("COULD NOT ASK",
                        "Couldn't show the permission prompt. Try again", -1, false);
                case "not_shown" -> modeBanner.showHomeAction("DIDN'T OPEN",
                        "The app didn't open. Try again", -1, false);
                // The pending record (if any) stays; the next connection resets it quietly.
                case "helper_lost" -> modeBanner.showHomeAction("COULD NOT OPEN",
                        "Toolkit's helper disconnected. Try again", -1, false);
                case "reset_failed" -> {
                    modeBanner.showHomeAction("PERMISSION NOT UNDONE",
                            "Toolkit will undo it when the helper reconnects", -1, false);
                    pendingBackgroundStartResetBusy = false;
                    resetPendingBackgroundStarts();
                }
                default -> modeBanner.showHomeAction("COULD NOT OPEN", "Try again", -1, false);
            }
        });
    }

    private void launchPackage(String packageName, boolean presenting, String unavailableTitle) {
        Intent launch = packageName == null || packageName.isBlank() ? null
                : getPackageManager().getLaunchIntentForPackage(packageName);
        if (launch == null) {
            modeBanner.showHomeAction(unavailableTitle,
                    "Choose an installed app in Button & touch remapping", -1, false);
            return;
        }
        try {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startHomeActivityOnExpectedDisplay(launch, presenting);
        } catch (RuntimeException exception) {
            Log.e(TAG, "Could not launch mapped app " + packageName, exception);
            modeBanner.showHomeAction("COULD NOT OPEN APP",
                    "Choose another app in Button & touch remapping", -1, false);
        }
    }

    private String currentAssistantPackage() {
        for (String key : new String[] {"voice_interaction_service", "assistant"}) {
            String value = Settings.Secure.getString(getContentResolver(), key);
            android.content.ComponentName component = value == null ? null
                    : android.content.ComponentName.unflattenFromString(value);
            if (component != null) return component.getPackageName();
        }
        return "";
    }

    // Builds 660-664 turned on Gemini's background-start exemption for the hidden-widget route.
    // Build 665 no longer needs it, so Toolkit resets it once (only if Toolkit set it).
    private boolean legacyGeminiExemptionBusy;

    private void resetLegacyGeminiExemption() {
        if (legacyGeminiExemptionBusy || privilege == null || !privilege.isConnected()
                || !LegacyGeminiWidget.exemptionSetByToolkit(this)) return;
        legacyGeminiExemptionBusy = true;
        privilege.setGeminiBackgroundStartExemption(false, true, result -> {
            legacyGeminiExemptionBusy = false;
            if ("default".equals(result) || "missing".equals(result))
                LegacyGeminiWidget.clearExemptionFlag(this);
            else Log.w(TAG, "Gemini background-start exemption reset: " + result);
        });
    }

    /**
     * Gemini Live and Grok Live. The helper opens the app (Gemini with root: its Live screen
     * directly) and, when there's no direct route, presses the app's own buttons by name.
     */
    private void startLive(String choice) {
        String title = AssistantChoices.liveTitle(choice);
        String app = AssistantChoices.isGrokLive(choice) ? "Grok" : "Gemini";
        privilege.launchAssistantApp(choice, result -> {
            // "already_on": the app already had its screen share or camera on, so its toggle
            // wasn't pressed (pressing would have turned it off).
            if ("accepted".equals(result) || "already_on".equals(result)) return;
            Log.w(TAG, title + " launch: " + result);
            boolean camera = AssistantChoices.liveMode(choice) == AssistantChoices.LiveMode.VIDEO;
            String detail = switch (result) {
                case "busy" -> "Already starting, try again in a moment";
                case "capture_state_unknown" -> camera
                        ? "Couldn't check the camera, so it stopped there"
                        : "Couldn't check screen share, so it stopped there";
                case "capture_unconfirmed" -> camera
                        ? "The camera didn't turn on. Try again"
                        : "Screen share didn't start. Try again";
                case "button_missing" -> "Couldn't find " + app + "'s button. It may have updated";
                case "automation_unavailable" -> "Couldn't press " + app + "'s buttons";
                case "voice_unavailable", "app_unavailable" -> "Add or update " + app + ", then try again";
                case "display_unavailable" -> "Connect the external display, then try again";
                default -> "Could not open " + title;
            };
            modeBanner.showHomeAction(title.toUpperCase(java.util.Locale.ROOT) + " UNAVAILABLE",
                    detail, -1, false);
        });
    }

    private void launchSystemAssistant(boolean presenting, int source, int windowMode) {
        if (!presenting) {
            // ChatGPT's visible assistant activity is aborted on this Pod firmware;
            // other Pod-only assistants have not passed physical validation.
            // Keep existing mappings intact without launching invisibly.
            modeBanner.showHomeAction("ASSISTANT UNAVAILABLE",
                    "Voice Assistant is unavailable in Pod-only mode", -1, false);
            return;
        }
        String configured = ShortcutSlots.valid(windowMode)
                ? AppPreferences.getExternalAssistantPackage(this, windowMode, source) : "";
        launchAssistantChoice(presenting, configured);
    }

    /** A drawn gesture's Voice Assistant (its own assistant choice; blank = Android's default assistant). */
    void launchDrawAssistant(String configured) {
        launchAssistantChoice(true, configured == null ? "" : configured);
    }

    private void launchAssistantChoice(boolean presenting, String configured) {
        String androidDefault = currentAssistantPackage();
        // An explicit shortcut selection is independent of Android's global
        // assistant role. The external INAIR launcher display is required for
        // app windows; a physical-display launch can restart INAIR's launcher.
        if (!configured.isBlank()) {
            if (privilege == null || !privilege.isConnected()) {
                modeBanner.showHomeAction("ASSISTANT UNAVAILABLE",
                        "Connect Shizuku or root in Toolkit", -1, false);
                return;
            }
            if (AssistantChoices.isLive(configured)) { startLive(configured); return; }
            privilege.launchAssistantApp(configured, result -> {
                // "busy": the previous press is still opening it; nothing to report.
                if (!"accepted".equals(result) && !"busy".equals(result)) {
                    Log.w(TAG, "Selected assistant launch: " + result);
                    modeBanner.showHomeAction("ASSISTANT UNAVAILABLE",
                            "Could not open on the external display", -1, false);
                }
            });
            return;
        }
        String fallback = androidDefault;
        if (privilege == null || !privilege.isConnected()) {
            if (!fallback.isBlank()) launchPackage(fallback, presenting,
                    "ASSISTANT APP UNAVAILABLE");
            else modeBanner.showHomeAction("ASSISTANT UNAVAILABLE",
                    "Shizuku or root is unavailable", -1, false);
            return;
        }
        privilege.requestVoiceAssistant(result -> {
            if (!"shown".equals(result)) {
                Log.w(TAG, "Voice Assistant launch: " + result);
                if (!fallback.isBlank()) launchPackage(fallback, presenting,
                        "ASSISTANT APP UNAVAILABLE");
                else modeBanner.showHomeAction("ASSISTANT UNAVAILABLE", result, -1, false);
            }
        });
    }

    private void startHomeActivityOnExpectedDisplay(Intent intent, boolean presenting) {
        if (!presenting) {
            startActivity(intent);
            return;
        }
        Context targetContext = feedbackRenderContext(this);
        Display targetDisplay = null;
        DisplayManager manager = getSystemService(DisplayManager.class);
        long bestArea = 0L;
        if (manager != null) {
            for (Display candidate : manager.getDisplays()) {
                if (candidate == null
                        || candidate.getDisplayId() == Display.DEFAULT_DISPLAY
                        || candidate.getDisplayId() == 2
                        || candidate.getState() != Display.STATE_ON) continue;
                Display.Mode mode = candidate.getMode();
                long area = mode == null ? 0L
                        : (long) mode.getPhysicalWidth() * mode.getPhysicalHeight();
                if (area > bestArea) {
                    targetDisplay = candidate;
                    bestArea = area;
                }
            }
        }
        if (targetDisplay == null || targetDisplay.getDisplayId() == Display.DEFAULT_DISPLAY) {
            startActivity(intent);
            return;
        }
        ActivityOptions options = ActivityOptions.makeBasic();
        options.setLaunchDisplayId(targetDisplay.getDisplayId());
        targetContext.startActivity(intent, options.toBundle());
        Log.i(TAG, "Long Home activity routed to display="
                + targetDisplay.getDisplayId());
    }

    private void pushWindowLayoutPolicy() {
        if (privilege == null || !privilege.isConnected()) return;
        pushWindowLayoutPolicy(this, privilege);
    }

    /** Redraws the gesture popup's automation cards (a name changed); the rules themselves are unchanged. */
    static void pushAutomationCards(Context context) {
        PrivilegeBridge bridge = PrivilegeBridge.get(context);
        if (bridge.isConnected()) AutomationGestureCards.push(feedbackRenderContext(context), context, bridge);
    }

    static void pushWindowLayoutPolicy(Context context) {
        PrivilegeBridge bridge = PrivilegeBridge.get(context);
        if (!bridge.isConnected()) bridge.connectSelected(false);
        pushWindowLayoutPolicy(context, bridge);
    }

    private static void pushWindowLayoutPolicy(Context context, PrivilegeBridge bridge) {
        PerAppAutomationSettings.migrateWindowModes(context);  // The per-mode keys, once
        // Layouts, AI 3D and gesture rules in both window modes, the default layout and fan rules in one call.
        bridge.setAutomations(context);
        AutomationGestureCards.push(feedbackRenderContext(context), context, bridge);  // Their popup cards
        bridge.setPreviousWindowPolicy(AppPreferences.getPreviousWindowPolicy(context));
        bridge.setFullWindowPolicy(AppPreferences.getFullWindowPolicy(context));
        // Positions and the "when it opens" actions with each app's group's.
        java.util.Map<String, PerAppAutomationSettings.Rule> merged = AutomationGroups.effective(context);
        bridge.setWindowPositionRules(AutomationGroups.effectiveValues(merged, AutomationGroups.POSITION));
        bridge.setOpenActions(AutomationGroups.effectiveValues(merged, AutomationGroups.OPEN));
        bridge.setDisplayTriggers(context);  // 928, 931, 938; Per window mode
        bridge.setAutomationWaits(context);  // 936 (no Pause media to send)
        bridge.setRunChoices(context);  // "If it starts again before it's done", "Also run at Pod startup"
        bridge.setDrawerWindowLayout(DrawerPrefs.windowLayout(context), false);
        bridge.configureWindowSceneAutomationFromPreferences();
    }

    private void requestNativeForDisplaySafety(String message) {
        if (requestedRawState == RawPodInputController.STATE_STOPPED) return;
        pendingNativeSafetyMessage = message;
        requestedRawState = RawPodInputController.STATE_NATIVE;
        requestSent = false;
        AppPreferences.setBootTargetState(this, AppPreferences.ControllerState.NATIVE);
        setControllerState(AppPreferences.ControllerState.STARTING);
        handlePrivilegeState();
    }

    private void showNativeBanner(int displayId) {
        String safetyMessage = pendingNativeSafetyMessage;
        pendingNativeSafetyMessage = null;
        if (safetyMessage != null) modeBanner.showNativeProtected(safetyMessage, displayId);
        else if (!customGesturesAllowed()) {
            modeBanner.showNativeProtected(
                    "Connect an external display or start Pod Miracast", displayId);
        } else {
            modeBanner.showNative(displayId);
        }
    }

    private void createNotificationChannel() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(CHANNEL,
                "Gesture controller", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Keeps the INAIR Pod gesture controller available");
        manager.createNotificationChannel(channel);
    }

    private void startControllerForeground(boolean nativeMode) {
        if (!controllerInputReady) {
            startWaitingForeground(privilege != null && privilege.isConnected()
                    ? "Connecting input controller… · Shortcuts not ready"
                    : shizukuWaitingStatus());
            return;
        }
        PendingIntent openController = PendingIntent.getService(this, 1,
                new Intent(this, ControlOverlayService.class).setAction(ACTION_REOPEN),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent nativeTrackpad = PendingIntent.getService(this, 2,
                new Intent(this, ControlOverlayService.class).setAction(ACTION_NATIVE),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 3,
                new Intent(this, ControlOverlayService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("INAIR OS Toolkit")
                .setContentText(nativeMode
                        ? customGesturesAllowed()
                                ? "Native controls · center + tap Volume for gestures"
                                : "Native controls · connect a display for gestures"
                        : "Gesture controller active · center + hold Volume exits")
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setContentIntent(openController)
                .addAction(new Notification.Action.Builder(null,
                        nativeMode ? "Open controls" : "INAIR Trackpad",
                        nativeMode ? openController : nativeTrackpad).build())
                .addAction(new Notification.Action.Builder(null, "Stop", stop).build())
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification,
                    controllerForegroundTypes());
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
        if (privilege != null) privilege.setControllerForeground(true);
    }

    private void startWaitingForeground(String message) {
        PendingIntent openApp = PendingIntent.getActivity(this, 4,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 3,
                new Intent(this, ControlOverlayService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("INAIR OS Toolkit")
                .setContentText(message)
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setContentIntent(openApp)
                .addAction(new Notification.Action.Builder(null, "Stop", stop).build())
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification,
                    controllerForegroundTypes());
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
        if (privilege != null) privilege.setControllerForeground(true);
    }
}
