package app.inairos.toolkit;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Shared settings entry. Preview reads state only; explicit actions own all setup operations. */
public final class RemoteControlsSettingsActivity extends ToolkitActivity {
    private static final String SELECTION = "selection";
    private static final long REFRESH_MS = 1000L;
    private final Handler main = new Handler(Looper.getMainLooper());
    private RemoteControlsSettingsView content;
    private RemoteControlsLivePreview preview;
    private BluetoothMouseSettingsPanel pointerSettings;
    private MediaControlsSettingsPanel mediaSettings;
    private BluetoothMouseSettingsActions bluetoothActions;
    private Object selectionOwner;
    private boolean resumed, mediaPending;
    private int selected, session;
    private String status = "";
    /** Low Power Standby: a change is going; the message under its switch after one (empty = usual text). */
    private boolean standbyBusy;
    private String standbyMessage = "";
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!current()) return;
            refresh();
            // The TV Remote preview is drawn once; only Low Power Standby is read again (it can change elsewhere).
            main.postDelayed(selected != 2 ? this : standbyPoll, REFRESH_MS);
        }
    };
    private final Runnable standbyPoll = new Runnable() {
        @Override public void run() {
            if (!current() || selected != 2) return;
            showState();
            main.postDelayed(this, REFRESH_MS);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        int saved = state == null ? getSharedPreferences("remote_controls_settings", MODE_PRIVATE)
                .getInt(SELECTION, 0) : state.getInt(SELECTION, 0);
        selected = saved >=0 && saved <=2 ? saved : 0;
        if(state==null && getIntent()!=null && ("Remotes".equals(getIntent().getStringExtra(SettingsSearch.EXTRA_FIND))||"TV Remote".equals(getIntent().getStringExtra(SettingsSearch.EXTRA_FIND))))selected=2;
        // Low Power Standby shows on the network remotes' tabs only.
        if(state==null && selected==0 && getIntent()!=null
                && LowPowerStandby.TITLE.equals(getIntent().getStringExtra(SettingsSearch.EXTRA_FIND)))selected=2;
        getWindow().setStatusBarColor(PodUi.BG); getWindow().setNavigationBarColor(PodUi.BG);
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(PodUi.pageBackground(this));
        LinearLayout header = new LinearLayout(this); header.setGravity(Gravity.CENTER_VERTICAL);
        Button back = PodUi.backButton(this); back.setOnClickListener(v -> onBackPressed());
        header.addView(back, PodUi.backLayout(this));
        TextView title = PodUi.text(this, "Remote Controls", 20, PodUi.TEXT); header.addView(title);
        root.addView(PodUi.pageHeader(this, header, back, title, "Read-only previews and setup for Pod remote controls"));
        PodUi.addFixedSectionGap(root);
        preview = new RemoteControlsLivePreview(this);
        bluetoothActions = new BluetoothMouseSettingsActions(this, this::showBluetoothState);
        pointerSettings = new BluetoothMouseSettingsPanel(this,
                BluetoothMouseSettings.speed(this), BluetoothMouseSettings.slowPrecision(this),
                BluetoothMouseSettings.hold(this), BluetoothMouseSettings.pointerPacing(this),
                new BluetoothMouseSettingsPanel.Listener() {
                    @Override public void onChanged(float speed, boolean precision, boolean hold, int smoothing) {
                        if (!bluetoothCurrent()) return;
                        BluetoothMouseSettings.save(RemoteControlsSettingsActivity.this, speed, precision, hold, smoothing);
                        BluetoothMouseController.refreshVisibleSettings();
                    }
                    @Override public void onReset() {
                        if (!bluetoothCurrent()) return;
                        BluetoothMouseSettings.reset(RemoteControlsSettingsActivity.this);
                        BluetoothMouseController.refreshVisibleSettings();
                    }
                    @Override public void onAirChanged(float speed, boolean touchOnly) {
                        if (!bluetoothCurrent()) return;
                        BluetoothMouseSettings.saveAir(RemoteControlsSettingsActivity.this, speed, touchOnly);
                        BluetoothMouseController.refreshVisibleSettings();
                    }
                    @Override public void onAirReset() {
                        if (!bluetoothCurrent()) return;
                        BluetoothMouseSettings.resetAir(RemoteControlsSettingsActivity.this);
                        BluetoothMouseController.refreshVisibleSettings();
                    }
                    @Override public void onReaderKeysChanged(boolean pageKeys) {  // 964; The key modes' only setting
                        if (!bluetoothCurrent()) return;
                        BluetoothMouseSettings.setReaderPageKeys(RemoteControlsSettingsActivity.this, pageKeys);
                        BluetoothMouseController.refreshVisibleSettings();
                    }
                    @Override public void onModesChanged() {
                        if (bluetoothCurrent()) BluetoothMouseController.refreshVisibleSettings();
                    }
                });
        MediaSettingsActions mediaActions = new MediaSettingsActions(this, () -> {
            if (mediaCurrent() && mediaSettings != null) mediaSettings.refresh();
        }, () -> mediaCurrent() ? selectionOwner : null);
        mediaSettings = new MediaControlsSettingsPanel(this, new MediaControlsSettingsPanel.Actions() {
            public boolean networkEnabled() { return AppPreferences.areRemoteCastControlsEnabled(RemoteControlsSettingsActivity.this); }
            public boolean notificationGranted() { return RemoteCastNotificationService.isAccessGranted(RemoteControlsSettingsActivity.this); }
            public String castStatus() { return RemoteCastNotificationService.status(RemoteControlsSettingsActivity.this); }
            public void networkChanged(boolean enabled) { if (mediaCurrent()) mediaActions.setRemoteCastControlsEnabled(enabled); }
            public void pairedDevices() { if (mediaCurrent()) startActivity(new Intent(RemoteControlsSettingsActivity.this, TvRemoteSetupActivity.class)); }
            public void receivers() { if (mediaCurrent()) receivers = MediaReceiverDialog.show(RemoteControlsSettingsActivity.this, null); }
            public void adbDevices() { if (mediaCurrent()) startActivity(new Intent(RemoteControlsSettingsActivity.this, AdbDevicesActivity.class)); }
            public void notificationAccess() { if (mediaCurrent()) mediaActions.showNotificationListenerAccessChoices(); }
        });
        content = new RemoteControlsSettingsView(this, preview, pointerSettings, mediaSettings, new RemoteControlsSettingsView.Actions() {
            @Override public void pairedTvs(){if(current()&&selected==2)startActivity(new Intent(RemoteControlsSettingsActivity.this,TvRemoteSetupActivity.class));}
            @Override public void select(int value) { selectFeature(value); }
            @Override public void allowNearby() { if (bluetoothCurrent()) bluetoothActions.allowNearby(); }
            @Override public void androidPermission() { if (bluetoothCurrent()) bluetoothActions.requestNearbyFromAndroid(); }
            @Override public void enableBluetooth() { if (bluetoothCurrent()) bluetoothActions.requestBluetoothEnabled(); }
            @Override public void gestureGuide() { if (bluetoothCurrent()) BluetoothMouseSettingsActivity.open(RemoteControlsSettingsActivity.this, true); }
            @Override public void lowPowerStandby(boolean enabled) {
                if (!current() || standbyBusy) return;
                standbyBusy = true;
                standbyMessage = "";
                showState();
                LowPowerStandby.set(RemoteControlsSettingsActivity.this, enabled, problem -> {
                    standbyBusy = false;
                    standbyMessage = problem != null ? problem : enabled ? "" : LowPowerStandby.STILL_PAUSED;
                    if (current()) showState();
                });
            }
            @Override public void keepAwake(boolean enabled) {
                if (!current()) return;
                WidgetScreenAwakeSettings.setRemoteControls(RemoteControlsSettingsActivity.this, enabled);
                PrivilegeBridge bridge = PrivilegeBridge.get(RemoteControlsSettingsActivity.this);
                if (bridge.isConnected()) bridge.configureRemoteControlsKeepAwake(enabled);
                ControlOverlayService.refreshWidgetDeckPolicy(RemoteControlsSettingsActivity.this);
                showState();
            }
        });
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root); PodUi.immersive(root);
    }

    private boolean current() { return resumed && !isFinishing() && !isDestroyed(); }
    private boolean bluetoothCurrent() { return current() && selected == 0; }
    private boolean mediaCurrent() { return current() && selected == 1; }

    /** Activation is the only place saved pointer values are rebound; never during preview polling. */
    private void activateSelection() {
        selectionOwner = new Object();
        bluetoothActions.setActive(false);
        if (selected == 0) {
            pointerSettings.bind(BluetoothMouseSettings.speed(this), BluetoothMouseSettings.slowPrecision(this),
                    BluetoothMouseSettings.hold(this), BluetoothMouseSettings.pointerPacing(this));
            pointerSettings.bindAir(BluetoothMouseSettings.airSpeed(this), BluetoothMouseSettings.airTouchOnly(this));
            pointerSettings.bindReader(BluetoothMouseSettings.readerPageKeys(this));
            pointerSettings.refreshModes();
            bluetoothActions.setActive(true);
        } else if(selected==1)mediaSettings.refresh();
    }

    private void selectFeature(int value) {
        if (!current() || value < 0 || value > 2 || selected == value) return;
        selected = value; session++; mediaPending = false;
        getSharedPreferences("remote_controls_settings", MODE_PRIVATE).edit().putInt(SELECTION, selected).apply();
        preview.release(); status = "Refreshing preview…"; activateSelection(); showState();
        main.removeCallbacks(poll); main.removeCallbacks(standbyPoll); main.post(poll);
    }

    private void refresh() {
        if (selected == 0) bluetoothActions.refresh();
        else if(selected==2){
            status=AppPreferences.areRemoteCastControlsEnabled(this)?"Network media controls are on.":"Turn on Network media controls to use a TV.";
            preview.show(2,null,null);
        }else {
            mediaSettings.refresh();
            if (!mediaPending) readMedia();
        }
        showState();
    }

    /** Permission/radio observations only. Do not enumerate peers or create a Bluetooth owner. */
    private void showBluetoothState(BluetoothMouseSettingsActions.State observed) {
        if (!bluetoothCurrent()) return;
        if (content != null) content.setBluetoothSetupState(observed.permissionGranted, observed.grantBusy,
                observed.radio == BluetoothMouseSettingsActions.Radio.OFF, observed.permissionStatus);
        String label, detail;
        if (!observed.permissionGranted) {
            label = "Permission needed"; detail = observed.permissionStatus;
        } else {
            switch (observed.radio) {
                case UNAVAILABLE -> { label = "Bluetooth unavailable"; detail = "No Bluetooth adapter is available."; }
                case OFF -> { label = "Bluetooth off"; detail = "Use Turn on Bluetooth below."; }
                case ON -> { label = "Bluetooth on"; detail = "Connection status is shown on the Pod Bluetooth Input page."; }
                default -> { label = "Bluetooth state unknown"; detail = observed.permissionStatus; }
            }
        }
        status = label + ". " + detail;
        BluetoothMouseUiState state = new BluetoothMouseUiState("Choose device", label, detail, "Set up",
                false, false, false, false, false, null, -1, false, false);
        preview.show(0, null, state);
        showState();
    }

    /** At most one read in the current selection session; late replies cannot restore another preview. */
    private void readMedia() {
        final int owner = session; mediaPending = true;
        PrivilegeBridge.get(this).getMediaState(values -> {
            if (!current() || selected != 1 || owner != session) return;
            mediaPending = false;
            PodWidgetDeckActivity.MediaState media = PodWidgetDeckActivity.MediaState.parse(values);
            status = media.available ? "Media available · " + media.source
                    : "No active media was reported, or media state is unavailable.";
            preview.show(1, values, null); showState();
        });
    }

    private void showState() {
        if (content == null) return;
        content.setState(selected, WidgetScreenAwakeSettings.remoteControlsEnabled(this), status);
        content.setStandby(LowPowerStandby.state(this), LowPowerStandby.canChange(this), standbyBusy, standbyMessage);
    }

    @Override protected boolean closeNavigationMenus() {
        return content != null && content.closeMenus() || super.closeNavigationMenus();
    }

    @Override protected void onResume() {
        super.onResume(); resumed = true; session++; mediaPending = false;
        status = "Refreshing preview…"; activateSelection(); showState();
        main.removeCallbacks(poll); main.removeCallbacks(standbyPoll); main.post(poll);
    }
    private android.app.AlertDialog receivers;
    @Override protected void onPause() {
        resumed = false; session++; mediaPending = false; main.removeCallbacks(poll); main.removeCallbacks(standbyPoll);
        if (receivers != null) receivers.dismiss(); // Its search ends with the page.
        selectionOwner = null;
        if (bluetoothActions != null) bluetoothActions.setActive(false);
        if (content != null) content.closeMenus();
        if (preview != null) preview.release();
        super.onPause();
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt(SELECTION, selected); super.onSaveInstanceState(state);
    }
    @Override protected void onDestroy() {
        resumed = false; session++; mediaPending = false; main.removeCallbacks(poll); main.removeCallbacks(standbyPoll);
        selectionOwner = null;
        if (bluetoothActions != null) bluetoothActions.close();
        if (preview != null) preview.release();
        super.onDestroy();
    }
    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (bluetoothActions != null) bluetoothActions.onRequestPermissionsResult(request, permissions, results);
    }
}
