package app.inairos.toolkit;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/** App-owned page/session coordinator. Radio remains app-owned; the helper also owns genuine consent tokens. */
final class BluetoothMouseController {
    interface Host {
        void changed();
        void settings(boolean guide);
        /** Ensure the owning service has its connected-device foreground type before radio work. */
        boolean prepareConnection();
        /** Remove one device's pairing (helper). Calls back with 0 removed, 1 not paired, else failed. */
        default void removeDevice(String address, java.util.function.IntConsumer done) { done.accept(-1); }
        /** Decline one device's pending pairing request that nothing in Toolkit will answer (helper). */
        default void declinePairing(String address) { }
        /** The Bluetooth button: turn the Pod's Bluetooth on or off (helper). 0 or 1 accepted, else failed. */
        default void setBluetooth(boolean enabled, java.util.function.IntConsumer done) { done.accept(-1); }
        /** A trackpad hold was recognized (drag-ready): one haptic tick on the Pod. */
        default void holdHaptic() { }
        /** One vibration of this {@link HapticEngine} type (TICK, ACTION, MODE, ACTIVATE), scaled by Haptic strength. */
        default void haptic(int type) { if (type == HapticEngine.ACTIVATE) holdHaptic(); }
        /** Record verified changes after pairing, or restore only the profiles Toolkit changed. */
        default void setAudio(String address, boolean enabled, java.util.function.IntConsumer done) { done.accept(-1); }
        /** Voice: the microphone while its page is open. Asks for permission only with {@code ask}. */
        default void microphone(boolean on, boolean ask, java.util.function.Consumer<Boolean> ready) {
            ready.accept(on);
        }
        /** Voice is listening: the Pod's screen stays on. */
        default void awake() { }
        /**
         * The identity address Android holds for a device that paired under a private address (helper), the address
         * itself when it has none, or null when unavailable. Blocking: never on the main thread.
         */
        default String identityAddress(String address) { return null; }
    }
    private static final AtomicLong NEXT_PAGE = new AtomicLong();
    private static BluetoothMouseController visibleOwner; // Main looper only.
    private final Context context;
    private final Host host;
    private final java.util.function.Predicate<BluetoothMouseTransport.Snapshot> activeBond;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final HandlerThread thread = new HandlerThread("BluetoothMouseTouch");
    private final Handler input;
    private final AtomicLong inputEpoch = new AtomicLong(1);
    private final AtomicLong inputReadyAt = new AtomicLong(SystemClock.uptimeMillis());
    private final AtomicInteger queued = new AtomicInteger();
    private final Object dispatchLock = new Object();
    private final BluetoothMouseMotion motion;
    private final BluetoothMousePairingCoordinator pairingCoordinator;
    private BluetoothMousePairingCoordinator.Prompt lastPairingPrompt;
    private volatile BluetoothMouseTransport transport;
    private volatile BluetoothMouseTransport.Snapshot snapshot;
    private boolean receiverModeApplied;
    private volatile boolean visible, closed, inputFault;
    private volatile long pageEpoch, revision = 1;
    private List<BluetoothMouseTransport.Host> hosts = List.of();
    private String selectedAddress = "", detail = "", hostsDetail = "";
    private volatile boolean picker, deviceControls;
    private boolean retainedForSettings;
    private record ConnectionIntent(BluetoothMouseTransport transport, long page, Object helper,
            String address, long epoch) { }
    private ConnectionIntent connectionIntent, retryScheduledFor;
    /** The device the latest Connect was for and its epoch (the Re-pair hint names only that device). Main looper. */
    private String connectAddress = "";
    private long connectEpoch = -1L;
    private boolean initializationFailed;
    private int pickerPage;
    // Long-press device menu (main looper only): the device it is for, the remove confirmation
    // step, and an outstanding removal.
    private String menuAddress;
    private boolean menuConfirm, menuBusy;
    /**
     * Re-pair (device menu): the confirmation is for Re-pair rather than Remove device (menuConfirmRepair), the
     * menu is removing the old pairing for a Re-pair (menuBusyRepair), and while the following Pair runs, the name of
     * the device being re-paired (repairName) so the page can say to remove the Pod on that device too.
     */
    private boolean menuConfirmRepair, menuBusyRepair, repairSeenPairing;
    private String repairName;
    // The busy menu is changing that device's audio (not removing it).
    private boolean menuBusyAudio;
    private boolean menuAdvanced;
    private BluetoothInputChoice inputChoice;
    /**
     * Device groups: the list of groups is open, either to choose what the device list shows or, with
     * groupAssign set, to move that device to a group. Paged five at a time.
     */
    private boolean groupList;
    private String groupAssign;
    private int groupPage;
    // Bluetooth button (main looper only). The policy decides; timeouts end a confirmation or a
    // change that never completed.
    private final BluetoothRadioPolicy radio = new BluetoothRadioPolicy();
    private static final long RADIO_CONFIRM_MS = 6_000, RADIO_CHANGE_MS = 15_000;
    /** How soon the transport's one refresh Connect starts (the host stays linked, see BluetoothMouseTransport). */
    static final long REFRESH_DELAY_MS = 150;
    private final Runnable radioConfirmTimeout = () -> { if (radio.cancelConfirm()) changed(); };
    private final Runnable radioChangeTimeout = () -> {
        boolean restart = radio.restarting();
        int target = radio.target();
        if (!radio.fail()) return;
        detail = restart ? "Couldn't restart Bluetooth. Try again."
                : "Couldn't turn Bluetooth " + (target == BluetoothRadioPolicy.ON ? "on" : "off") + ". Try again.";
        changed();
    };
    private long workerEpoch = -1, workerHostEpoch = -1;
    private int sourceGeneration = -1;
    private boolean tickPosted;
    private long tickEpoch;
    private final AtomicBoolean cancelScheduled = new AtomicBoolean();
    private final Runnable tickAction = this::tickInput;
    // Input-thread check that recognizes a hold on time even if a still finger sends no frames.
    private final Runnable holdAction = this::holdInput;
    private long holdEpoch;
    private final Runnable cancelAction = this::applyCancellation;
    private long localSequence, localDownRevision, localDownPage, localDownHost, localDownInputEpoch;
    private boolean localPad, localBlocked;
    private int localAction;
    private float localDownX, localDownY;
    /**
     * Bluetooth Input's mode (BluetoothInputMode; saved, so the screen opens in the last one) and the
     * mode list opened from its name on the trackpad screen (picker && modeMenu: drawn and hit-tested as the device
     * list, so the helper's routing is unchanged). Air mouse runs its sensors only while its screen is in use.
     */
    private volatile int inputMode;
    private volatile boolean modeMenu;
    private BluetoothModeTileMenu tileMenu;
    private final BluetoothAirMouse air;
    private final AtomicBoolean airWanted = new AtomicBoolean();
    /**
     * D-pad, Media, Volume and Reader: the Pod's own gestures turned into keys (input thread), its repeat tick,
     * and a first center tap or hold waiting for its second (for the face).
     */
    private final BluetoothKeyGestures keyGestures;
    private final Runnable keyTickAction = this::keyTick;
    private boolean keyTickPosted;
    private long keyTickEpoch = -1;
    private volatile int keyArmed;
    /** Voice (main thread), and the contact on its page (input thread). After a lost touch the next one starts fresh. */
    private final BluetoothVoice voice;
    private int voiceTouch;
    private boolean voiceDown, voiceBlocked;
    private float voiceX, voiceY;
    private long voiceEpoch;
    /** The Re-pair under way gives the device a keyboard that can type. */

    BluetoothMouseController(Context context, Host host) {
        this(context, host, null);
    }

    BluetoothMouseController(Context context, Host host,
            java.util.function.Predicate<BluetoothMouseTransport.Snapshot> activeBond) {
        this.context = context.getApplicationContext(); this.host = host;
        this.activeBond = activeBond != null ? activeBond : state -> {
            BluetoothMouseTransport current = transport;
            return current != null && current.isCurrentBondedReceiver(state);
        };
        thread.start(); input = new Handler(thread.getLooper());
        // Start in: the last used mode, or the one chosen in settings.
        inputMode = BluetoothMouseSettings.openingMode(this.context);
        // The Pod's settings and Guide follow the saved mode, so the opening one is saved as the current one.
        if (inputMode != BluetoothMouseSettings.inputMode(this.context)) BluetoothMouseSettings.setInputMode(this.context, inputMode);
        keyGestures = new BluetoothKeyGestures(new BluetoothKeyGestures.Out() {
            @Override public void key(int kind, int usage) {
                synchronized (dispatchLock) {
                    BluetoothMouseTransport t = transport; BluetoothMouseTransport.Snapshot s = snapshot;
                    if (keysOpen(s, t)) t.sendKey(s.epoch, kind, usage);
                }
            }
            @Override public void wheel(int notches) {
                synchronized (dispatchLock) {
                    BluetoothMouseTransport t = transport; BluetoothMouseTransport.Snapshot s = snapshot;
                    if (keysOpen(s, t)) t.send(s.epoch, 0, 0, 0, notches);
                }
            }
            @Override public void click() {
                synchronized (dispatchLock) {
                    BluetoothMouseTransport t = transport; BluetoothMouseTransport.Snapshot s = snapshot;
                    if (keysOpen(s, t) && t.send(s.epoch, 1, 0, 0, 0)) t.send(s.epoch, 0, 0, 0, 0);
                }
            }
            @Override public void haptic(int type) { if (!closed && visible) host.haptic(type); }
        });
        keyGestures.setMode(inputMode, android.os.SystemClock.uptimeMillis());
        keyGestures.configure(BluetoothMouseSettings.readerPageKeys(this.context));
        voice = new BluetoothVoice(this.context, new BluetoothVoice.Host() {
            @Override public long target() {
                BluetoothMouseTransport t = transport; BluetoothMouseTransport.Snapshot s = snapshot;
                return !closed && t != null && s != null && s.ready && inputMode == BluetoothInputMode.VOICE && t.canType(s.epoch) ? s.epoch : -1;
            }
            @Override public boolean type(long target, int[] strokes) {
                BluetoothMouseTransport t = transport; BluetoothMouseTransport.Snapshot s = snapshot;
                return target >= 0 && t != null && s != null && s.ready && s.epoch == target && t.type(s.epoch, strokes);
            }
            @Override public boolean typingIdle(long target) {
                BluetoothMouseTransport t = transport; BluetoothMouseTransport.Snapshot s = snapshot;
                return target >= 0 && t != null && s != null && s.ready && s.epoch == target && t.typingIdle(s.epoch);
            }
            @Override public void microphone(boolean on, boolean ask, java.util.function.Consumer<Boolean> ready) {
                host.microphone(on, ask, ready);
            }
            @Override public void awake() { host.awake(); }
            @Override public void changed() { repaint(); } // What a tap does stays the same
            @Override public void haptic(int type) { if (!closed && visible) host.haptic(type); }
        });
        Runnable pointerTap = () -> { if (!closed && visible) host.haptic(HapticEngine.ACTION); };
        Runnable pointerHold = () -> { if (!closed && visible) host.holdHaptic(); };
        air = new BluetoothAirMouse((buttons, dx, dy, wheel) -> {
            synchronized (dispatchLock) {
                BluetoothMouseTransport t = transport;
                BluetoothMouseTransport.Snapshot s = snapshot;
                return !closed && visible && !inputFault && !cancelScheduled.get()
                        && inputMode == BluetoothInputMode.AIR_MOUSE && padEnabled()
                        && s != null && s.ready && t != null && t.send(s.epoch, buttons, dx, dy, wheel);
            }
        }, pointerHold, pointerTap);
        pairingCoordinator=new BluetoothMousePairingCoordinator(this.context,PrivilegeBridge.get(this.context),new BluetoothMousePairingCoordinator.Host(){
            public boolean current(long page){return isVisible()&&pageEpoch==page;}
            public BluetoothMouseTransport transport(){return transport;}
            public void changed(){
                BluetoothMousePairingCoordinator.Prompt next=pairingCoordinator.prompt();
                if(lastPairingPrompt!=next){lastPairingPrompt=next;resetLocal();cancelInput();}
                BluetoothMouseController.this.changed();
            }
        });
        motion = new BluetoothMouseMotion((buttons, dx, dy, wheel) -> {
            synchronized (dispatchLock) {
                BluetoothMouseTransport t = transport;
                BluetoothMouseTransport.Snapshot s = snapshot;
                return !closed && visible && !inputFault && !cancelScheduled.get() && workerEpoch == inputEpoch.get()
                        && s != null && s.ready && s.epoch == workerHostEpoch && t != null
                        && t.send(workerHostEpoch, buttons, dx, dy, wheel);
            }
        }, pointerHold, pointerTap);
        // DEBUG only: the start travel a drag dropped (to see how the contact rolls as a drag starts).
        if (BuildConfig.DIAGNOSTICS) motion.onDragStart((dx, dy, ms) -> android.util.Log.i("INAIRBtDrag",
                "drag-start dropped dx=" + Math.round(dx * 10f) / 10f + " dy=" + Math.round(dy * 10f) / 10f
                        + " afterArmMs=" + ms));
        // DEBUG only: a slide right after the hold tick moved the cursor instead of dragging.
        if (BuildConfig.DIAGNOSTICS) motion.onHoldGrace(ms -> android.util.Log.i("INAIRBtDrag",
                "hold-grace cursor move afterArmMs=" + ms));
        // The helper holds Bluetooth Input's services while Toolkit is gone (set before any transport registers them).
        BluetoothStandbyBridge.install(this.context);
        input.post(() -> {
          try {
            BluetoothMouseIdentity.Result identity = BluetoothMouseIdentity.read();
            if (closed) return;
            BluetoothMouseTransport created = new BluetoothMouseTransport(this.context,
                    new BluetoothMouseTransport.Listener() {
                        @Override public void onKeys(long epoch) { if (!closed) changed(); }
                        @Override public void onState(BluetoothMouseTransport.Snapshot state) {
                            if (closed) return;
                            acceptInputState(state);
                            // The mode list belongs to the trackpad screen; it closes when the device drops.
                            if (modeMenu && !selectedReceiverReady(state)) main.post(() -> {
                                if (modeMenu && !selectedReceiverReady(snapshot)) { closeModeMenu(); changed(); }
                            });
                            // The Re-pair's Pair has ended (paired, cancelled or failed): stop its message.
                            if (repairName != null) {
                                if (state.pairing) repairSeenPairing = true;
                                else if (repairSeenPairing) { repairName = null; repairSeenPairing = false; }
                            }
                            if (retainedForSettings && (!selectedReceiverReady(state) || !permissions(context))) visible(false);
                            pairingCoordinator.state(state);
                            changed();
                            scheduleEarlyReconnect(state);
                        }
                        @Override public void onHosts(List<BluetoothMouseTransport.Host> found, String reason) {
                            if (closed) return;
                            String nextDetail = reason == null ? "" : reason;
                            if (sameHosts(hosts, found) && hostsDetail.equals(nextDetail)) {
                                repaint();
                                return;
                            }
                            hosts = List.copyOf(found);
                            if (menuAddress != null && !menuBusy && inputChoice == null && menuHost() == null) closeMenu();
                            pickerPage = Math.min(pickerPage, Math.max(0, (hosts.size() - 1) / 5));
                            hostsDetail = nextDetail;
                            changed();
                        }
                        @Override public void onHostRefreshChanged() {
                            if (!closed) repaint();
                        }
                        @Override public void onBondedHost(BluetoothMouseTransport.Host added) {
                            if (closed) return;
                            // A mouse receiver never needs the Pod's sound; the Pod's attempt to send it audio
                            // took the PC's mouse link down. Quietly turn it off for devices paired here.
                            if (added != null) setAudio(added.address, false, null);
                            detail = "Paired. Choose the device to connect.";
                            pairingCoordinator.clearBluetoothStuck(); // A pairing worked, so it is not stuck
                            picker = true; pickerPage = 0;
                            BluetoothMouseTransport t = transport; if (t != null) t.refreshHosts();
                            changed(); // Unclaimed pairing success stays available for manual selection.
                        }
                        @Override public void onPairingBonded(long epoch, BluetoothMouseTransport.Host added) {
                            if (closed || added == null || !pairingCoordinator.ownsRadio(epoch)) return;
                            // selectHost starts a new epoch, so onBondedHost (810's quiet audio-off) is skipped
                            // for Toolkit's own Pair; turn the new receiver's Pod audio off here too.
                            setAudio(added.address, false, null);
                            selectHost(added.address);
                        }
                        @Override public void onDeclinePairing(String address) {
                            if (!closed) host.declinePairing(address);
                        }
                        @Override public void onRadioState(int state) {
                            if (closed) return;
                            // Bluetooth turning off clears the stuck pairing state.
                            if (state == BluetoothRadioPolicy.OFF) pairingCoordinator.clearBluetoothStuck();
                            boolean restarting = radio.restarting();
                            BluetoothRadioPolicy.Command next = radio.radio(state);
                            if (!radio.confirming()) main.removeCallbacks(radioConfirmTimeout);
                            if (!radio.busy()) main.removeCallbacks(radioChangeTimeout);
                            if (restarting && !radio.restarting()) detail = "Bluetooth restarted. Tap Pair new device to pair.";
                            runRadio(next);
                            changed();
                        }
                    }, identity.pnp);
            created.setIdentityResolver(host::identityAddress);
            created.setKeys(true);  // The keys are always offered (a device paired before re-pairs once)
            created.offerServices();
            main.post(() -> {
                if (closed) { created.close(); return; }
                transport = created; snapshot = created.snapshot();
                if (identity.pnp == null) detail = "Bluetooth Input is unavailable on this firmware.";
                try { selectedAddress = this.context.getSharedPreferences("toolkit_bluetooth_mouse_host", 0)
                        .getString("selected", ""); } catch (ClassCastException ignored) { selectedAddress = ""; }
                if (selectedAddress == null || !selectedAddress.matches("[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){5}")) selectedAddress = "";
                if (visible) created.refreshHosts(); changed();
            });
          } catch (RuntimeException unavailable) {
            main.post(() -> {
                if (closed) return;
                initializationFailed = true;
                detail = "Bluetooth Input could not start. Open settings or restart Toolkit.";
                changed();
            });
          }
        });
    }

    static boolean permissions(Context context) {
        return Build.VERSION.SDK_INT < 31 || context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                && context.checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED;
    }
    void visible(boolean value) {
        changeVisibility(value, false);
    }
    boolean pauseForSettings() {
        changeVisibility(false, selectedReceiverReady(snapshot) && permissions(context));
        return retainedForSettings;
    }
    private void changeVisibility(boolean value, boolean retainConnection) {
        if (closed) return;
        if (visible == value) {
            if (!value && !retainConnection && retainedForSettings) {
                retainedForSettings = false;
                if (visibleOwner == this) visibleOwner = null;
                BluetoothMouseTransport t = transport;
                if (t != null) t.stop();
            }
            return;
        }
        if (value) {
            if (visibleOwner != null && visibleOwner != this) visibleOwner.visible(false);
            visibleOwner = this;
            // Start in: opening the page (not coming back from its settings) shows the chosen mode.
            if (!retainedForSettings) {
                int opening = BluetoothMouseSettings.openingMode(context);
                if (opening != inputMode) setInputMode(opening);
            }
        } else if (!retainConnection && visibleOwner == this) visibleOwner = null;
        retainedForSettings = !value && retainConnection;
        visible = value; pageEpoch = NEXT_PAGE.incrementAndGet(); picker = false; deviceControls = false;
        modeMenu = false;
        tileMenu = null;
        closeMenu(); closeGroups(); radio.cancelConfirm(); main.removeCallbacks(radioConfirmTimeout);
        if(!value){pairingCoordinator.cancel();repairName=null;} // Leaving the page ends a Re-pair
        resetLocal(); cancelInput();
        BluetoothMouseTransport t = transport;
        if (t != null) { if (value) { t.refreshPermissions(); t.refreshHosts(); } else if (!retainedForSettings) t.stop(); }
        changed();
    }
    boolean isVisible() { return visible && !closed; }
    long pageEpoch() { return pageEpoch; }
    long hostEpoch() { BluetoothMouseTransport.Snapshot s = snapshot; return s == null ? 0 : s.epoch; }
    long revision() { return revision; }
    private boolean selectedReceiverReady(BluetoothMouseTransport.Snapshot state) {
        return state != null && state.ready && state.host != null
                && state.host.address.equalsIgnoreCase(selectedAddress);
    }
    boolean padEnabled() { return isVisible() && pairingCoordinator.prompt()==null && !picker && !deviceControls && selectedReceiverReady(snapshot); }
    BluetoothMousePairingCoordinator.Prompt pairingPrompt(){return pairingCoordinator.prompt();}
    boolean pairingSubmitting(){return pairingCoordinator.submitting();}
    boolean pairingCurrent(BluetoothMousePairingCoordinator.Prompt prompt){return pairingCoordinator.current(prompt);}
    void pairingDecision(BluetoothMousePairingCoordinator.Prompt prompt,boolean accept){pairingCoordinator.decide(prompt,accept);}
    void cancelPairingPrompt(){pairingCoordinator.cancel();if(transport!=null)transport.stop();}
    /** UI-main only. An obsolete popup cannot stop a replacement receiver epoch. */
    void cancelPairingPrompt(BluetoothMousePairingCoordinator.Prompt expected){
        if(expected==null||!pairingCoordinator.current(expected))return;
        pairingCoordinator.cancel();
        BluetoothMouseTransport current=transport;
        BluetoothMouseTransport.Snapshot state=current==null?null:current.snapshot();
        if(state!=null&&state.epoch==expected.radio&&state.pairing)current.stop();
    }
    boolean pickerOpen() { return picker; }
    boolean countdownActive() {
        BluetoothMouseTransport.Snapshot s = snapshot;
        return isVisible() && s != null && s.deadline > 0;
    }
    int rowCount() {
        if (picker && modeMenu && tileMenu != null) return tileMenu.size();
        if (picker && modeMenu) return BluetoothMouseLayout.modeGridRows(shownModes().length);  // 962; The grid
        if (picker && groupList) return Math.min(5, Math.max(0, groupValues().size() - groupPage * 5));
        if (picker && menuAddress != null) return menuRows().length;
        return Math.min(5, Math.max(0, shownHosts().size() - pickerPage * 5));
    }
    /** The row count the helper is sent: with the group menu at the top of the device list, GROUPED + rows. */
    int sentRowCount() {
        int rows = rowCount();
        boolean list = picker && !modeMenu && menuAddress == null && !groupList;
        return list && !DeviceGroups.all(context).isEmpty() ? BluetoothMouseLayout.GROUPED + rows : rows;
    }
    /** The paired devices the device list shows: all of them, or the chosen group's. */
    private List<BluetoothMouseTransport.Host> shownHosts() {
        String view = DeviceGroups.all(context).isEmpty() ? DeviceGroups.ALL : DeviceGroups.view(context, DeviceGroups.BLUETOOTH);
        if (DeviceGroups.ALL.equals(view)) return hosts;
        List<BluetoothMouseTransport.Host> out = new java.util.ArrayList<>();
        for (BluetoothMouseTransport.Host h : hosts) if (DeviceGroups.shows(context, view, DeviceGroups.bt(h.address))) out.add(h);
        return out;
    }
    /** The group list's choices: what the device list shows, or (moving a device) its group. */
    private List<String> groupValues() {
        List<String> out = new java.util.ArrayList<>();
        if (groupAssign == null) out.add(DeviceGroups.ALL);
        else out.add(DeviceGroups.NONE);
        for (DeviceGroups.Group g : DeviceGroups.all(context)) out.add(g.id());
        if (groupAssign == null) out.add(DeviceGroups.NONE);
        return out;
    }
    private String[] groupRows() {
        List<String> values = groupValues();
        String current = groupAssign == null ? DeviceGroups.view(context, DeviceGroups.BLUETOOTH)
                : DeviceGroups.groupOf(context, DeviceGroups.bt(groupAssign));
        if (groupAssign != null && current.isEmpty()) current = DeviceGroups.NONE;
        String[] rows = new String[rowCount()];
        for (int i = 0; i < rows.length; i++) {
            String v = values.get(groupPage * 5 + i);
            rows[i] = (v.equals(current) ? "✓ " : "") + DeviceGroups.name(context, v);
        }
        return rows;
    }
    private void groupAction(int action) {
        if (action == BluetoothMouseLayout.PICKER_BACK) { closeGroups(); changed(); return; }
        List<String> values = groupValues();
        if (action == BluetoothMouseLayout.PREVIOUS && groupPage > 0) { groupPage--; changed(); return; }
        if (action == BluetoothMouseLayout.NEXT && (groupPage + 1) * 5 < values.size()) { groupPage++; changed(); return; }
        int index = action - BluetoothMouseLayout.ROW_BASE;
        if (index < 0 || index >= rowCount()) return;
        String v = values.get(groupPage * 5 + index);
        if (groupAssign != null) DeviceGroups.setGroup(context, DeviceGroups.bt(groupAssign), DeviceGroups.NONE.equals(v) ? "" : v);
        else { DeviceGroups.setView(context, DeviceGroups.BLUETOOTH, v); pickerPage = 0; }
        closeGroups(); changed();
    }
    private void closeGroups() { groupList = false; groupAssign = null; groupPage = 0; }
    private BluetoothMouseTransport.Host menuHost() {
        if (menuAddress == null) return null;
        for (BluetoothMouseTransport.Host value : hosts) if (value.address.equalsIgnoreCase(menuAddress)) return value;
        return null;
    }
    private boolean menuHostConnected() {
        BluetoothMouseTransport.Snapshot s = snapshot;
        return menuAddress != null && s != null && s.ready && s.host != null && s.host.address.equalsIgnoreCase(menuAddress);
    }
    private static final int MENU_ADVANCED=1, MENU_REPAIR=2, MENU_REMOVE=3, MENU_CANCEL=4;
    private String[] menuRows() {
        if(menuBusy)return new String[]{menuBusyAudio?"Updating audio…":"Removing…"};
        if(menuConfirm)return new String[]{menuConfirmRepair?"Re-pair":"Remove device","Cancel"};
        if(inputChoice != null)return inputChoice.step().rows.clone();
        if(menuAdvanced){
            String connection = ClassicInputSettings.on(context) ? "Pod input · Classic ›" : "Pod input · Bluetooth LE ›";
            String audio=BluetoothAudioRouting.canRestore(context,menuAddress)?"Restore audio routing":"No saved routing changes";
            if(DeviceGroups.all(context).isEmpty())return new String[]{audio,connection};
            String g=DeviceGroups.groupOf(context,DeviceGroups.bt(menuAddress));
            return new String[]{audio,connection,"Group: "+(g.isEmpty()?"None":DeviceGroups.name(context,g))+" ›"};
        }
        return new String[]{menuHostConnected()?"Disconnect":"Connect","Advanced","Re-pair","Remove device","Cancel"};
    }
    private void setAudio(String address,boolean restore,String name) {
        if(address==null)return;
        if(name!=null){menuBusy=true;menuBusyAudio=true;changed();}
        host.setAudio(address,restore,code->main.post(()->{
            if(closed || name==null)return;
            menuBusy=menuBusyAudio=false;
            if(address.equalsIgnoreCase(menuAddress))closeMenu();
            detail=code==0?"Audio routing restored for "+name:"Couldn’t restore all audio settings. Check helper access and retry.";
            changed();
        }));
    }
    private void openMenu(String address) { menuAddress = address; menuAdvanced = false; menuConfirm = menuConfirmRepair = false; cancelInput(); changed(); }
    private void closeInputChoice() {
        if (inputChoice != null) inputChoice.close();
        inputChoice = null;
    }
    private void closeMenu() { closeInputChoice(); menuAddress = null; menuAdvanced = false; menuConfirm = menuConfirmRepair = false; }
    /** A tap while the long-press menu is open. Back or Cancel close it; nothing falls through. */
    private void menuAction(int action) {
        if (menuBusy) return;
        if (inputChoice != null) {
            int row = action - BluetoothMouseLayout.ROW_BASE;
            var step = inputChoice.step();
            if (action == BluetoothMouseLayout.PICKER_BACK || step.back(row)) {
                closeInputChoice();
                if (menuHost() == null || step == BluetoothInputChoice.Step.DONE) closeMenu();
                changed();
            } else if (inputChoice.confirm(row)) {
                closeMenu();
                changed();
            }
            return;
        }
        if (action == BluetoothMouseLayout.PICKER_BACK) { if(menuAdvanced)menuAdvanced=false;else closeMenu(); changed(); return; }
        int index = action - BluetoothMouseLayout.ROW_BASE;
        if (index < 0 || index >= rowCount()) return;
        String address = menuAddress;
        if (menuConfirm) {
            if (index == 0) { if (menuConfirmRepair) repairDevice(address); else removeDevice(address); }
            else { menuConfirm = menuConfirmRepair = false; changed(); }
            return;
        }
        if(menuAdvanced){
            if(index==1) {
                inputChoice = new BluetoothInputChoice(context, main, this::changed);
                inputChoice.start();
                return;
            }
            if(index==2){closeMenu();groupList=true;groupAssign=address;groupPage=0;changed();return;}
            if(BluetoothAudioRouting.canRestore(context,address)){
                BluetoothMouseTransport.Host target=menuHost();
                setAudio(address,true,target==null?"Device":target.displayName());
            }
            return;
        }
        if (index == MENU_CANCEL) { closeMenu(); changed(); return; }
        if (index == MENU_REMOVE) { menuConfirm = true; menuConfirmRepair = false; changed(); return; }
        if (index == MENU_REPAIR) { menuConfirm = true; menuConfirmRepair = true; changed(); return; }
        if(index==MENU_ADVANCED){menuAdvanced=true;changed();return;}
        if (menuHostConnected()) {
            closeMenu();
            revision++; cancelInput(); pairingCoordinator.cancel();
            BluetoothMouseTransport t = transport; if (t != null) t.stop();
            changed();
            return;
        }
        closeMenu();
        selectHost(address);
    }
    private void removeDevice(String address) {
        BluetoothMouseTransport.Host target = menuHost();
        String name = target == null ? "Device" : target.displayName();
        menuBusy = true; changed();
        // A connection to that device ends with its pairing.
        BluetoothMouseTransport t = transport; BluetoothMouseTransport.Snapshot s = snapshot;
        if (t != null && s != null && s.host != null && s.host.address.equalsIgnoreCase(address)) { cancelInput(); t.stop(); }
        host.removeDevice(address, code -> main.post(() -> removed(address, name, code)));
    }
    /**
     * Re-pair: the Pod forgets the device (as Remove device) and then starts Pair new device, so the next pairing
     * never runs over a stale Pod-side bond (which made the first pairing attempt fail). The device must forget the
     * Pod too; the pairing message says so. A pairing that completes connects as usual.
     */
    private void repairDevice(String address) {
        BluetoothMouseTransport.Host target = menuHost();
        String name = target == null ? "Device" : target.displayName();
        menuBusy = true; menuBusyRepair = true; changed();
        BluetoothMouseTransport t = transport; BluetoothMouseTransport.Snapshot s = snapshot;
        if (t != null && s != null && s.host != null && s.host.address.equalsIgnoreCase(address)) { cancelInput(); t.stop(); }
        host.removeDevice(address, code -> main.post(() -> repairRemoved(address, name, code)));
    }
    private void repairRemoved(String address, String name, int code) {
        if (closed) return;
        menuBusy = false; menuBusyRepair = false;
        if (address.equalsIgnoreCase(menuAddress) || menuAddress == null) closeMenu();
        BluetoothMouseTransport t = transport; if (t != null) t.refreshHosts();
        if (code != 0 && code != 1) { detail = "Couldn't re-pair " + name + ". Try again."; changed(); return; }
        if (t != null) t.forgetDevice(address);
        BluetoothAudioRouting.forget(context,address); // A new pairing starts fresh
        repairName = name; repairSeenPairing = false;
        startRepairPairing(name, 0);
    }
    /** Start the Re-pair's Pair once the stopped connection has finished closing (up to about 3 s). */
    private void startRepairPairing(String name, int attempt) {
        if (closed || repairName == null || !name.equals(repairName)) return;
        BluetoothMouseTransport t = transport; BluetoothMouseTransport.Snapshot s = snapshot;
        boolean busy = t == null || s == null || pairingCoordinator.running() || switch (s.state) {
            case STARTING, ADVERTISING, PAIRING, CONNECTED, READY, STOPPING -> true; default -> false; };
        if (busy && attempt < 12) { main.postDelayed(() -> startRepairPairing(name, attempt + 1), 250L); return; }
        if (busy || !visible || !permissions(context) || s.state == BluetoothMouseTransport.State.UNAVAILABLE
                || !host.prepareConnection()) {
            repairName = null;
            detail = name + " was forgotten. Tap Pair new device to pair it again.";
            changed();
            return;
        }
        revision++; cancelInput();
        picker = false; deviceControls = false;
        pairingCoordinator.start(pageEpoch);
        changed();
    }
    private void removed(String address, String name, int code) {
        if (closed) return;
        menuBusy = false;
        if (address.equalsIgnoreCase(menuAddress) || menuAddress == null) closeMenu();
        if (code == 0 || code == 1) {
            BluetoothMouseSettings.forgetDeviceMode(context, address);
            BluetoothMouseTransport t = transport;
            if (t != null) t.forgetDevice(address);
        }
        if (code == 0 || code == 1) {
            detail = name + " removed. Also remove the Pod on that device.";
            BluetoothAudioRouting.forget(context,address); // A new pairing starts fresh
            if (address.equalsIgnoreCase(selectedAddress)) {
                selectedAddress = "";
                context.getSharedPreferences("toolkit_bluetooth_mouse_host", 0).edit().remove("selected").apply();
            }
        } else detail = "Couldn't remove " + name + ". Try again.";
        BluetoothMouseTransport t = transport; if (t != null) t.refreshHosts();
        changed();
    }
    boolean refreshingHosts() {
        BluetoothMouseTransport current = transport;
        return current != null && current.refreshingHosts();
    }
    boolean refreshAnimating() {
        BluetoothMouseTransport current = transport;
        return current != null && current.refreshingHosts()
                && SystemClock.elapsedRealtime() < current.hostRefreshAnimationDeadline();
    }
    private BluetoothMouseTransport.Host selected() {
        for (BluetoothMouseTransport.Host value : hosts) if (value.address.equalsIgnoreCase(selectedAddress)) return value;
        return null;
    }
    BluetoothMouseUiState uiState() {
        BluetoothMouseTransport.Snapshot s = snapshot;
        BluetoothMouseTransport.Host chosen = selected();
        boolean permitted = permissions(context);
        boolean ready = permitted && selectedReceiverReady(s), pairing = pairingCoordinator.running()||s != null && s.pairing;
        String status = "Not connected", action = "Connect", message = hostsDetail.isEmpty() ? detail : hostsDetail;
        boolean active = pairingCoordinator.running()||s != null && switch (s.state) {
            case STARTING, ADVERTISING, PAIRING, CONNECTED, READY, STOPPING -> true;
            default -> false;
        };
        if (!permitted) { status = "Permission needed"; action = "Set up"; message = "Allow nearby devices in Bluetooth Input settings."; }
        else if (s == null) { status = initializationFailed ? "Unavailable" : "Preparing"; action = initializationFailed ? "Set up" : "Connect"; }
        else if (s.state == BluetoothMouseTransport.State.STOPPING) {
            status = "Releasing"; action = "Cancel"; message = "Finishing the previous connection";
        }
        else if (pairingCoordinator.preparing()) {status="Preparing pairing";action="Cancel";message="Checking Pod confirmation. Android pairing remains available.";}
        else if (ready) { status = "Connected"; action = "Disconnect"; message = "One finger to move / two fingers to scroll"; }
        else if (pairing) {
            action = "Cancel";
            if (s.state != BluetoothMouseTransport.State.PAIRING) {
                status = "Preparing pairing"; message = "Preparing the mouse for a new device.";
                if(!pairingCoordinator.status().isEmpty())message=pairingCoordinator.status();
            } else if (s.host == null) {
                status = "Ready to pair";
                // The step on the other device first, then where to confirm: the Pod's own request when Toolkit
                // shows it, else Android's pairing prompt. Other coordinator statuses (ended, failed) replace it.
                String coordinator = pairingCoordinator.status();
                String confirm = BluetoothMousePairingCoordinator.CONFIRM_ON_POD.equals(coordinator) ? "confirm on the Pod when it asks."
                        : BluetoothMousePairingCoordinator.CONFIRM_ON_ANDROID.equals(coordinator) ? "confirm Android's pairing prompt."
                        : coordinator.isEmpty() ? "confirm the pairing on both." : null;
                // Re-pair: the device still remembers the Pod until it is removed there too.
                String add = repairName != null ? "On " + repairName + ", remove the Pod from its Bluetooth devices and add it again"
                        : "On your computer or phone, add the Pod in Bluetooth settings";
                message = confirm == null ? coordinator : add + ", then " + confirm;
            } else {
                status = "Pairing pending"; message = "Waiting for pairing to complete. Confirm any prompt on your devices.";
                if(!pairingCoordinator.status().isEmpty())message=pairingCoordinator.status();
            }
        }
        else if (s.ready) { status = "Another device connected"; action = "Disconnect"; message = detail.isEmpty() ? "Choose a device to connect." : detail; }
        else if (active) {
            action = "Cancel";
            switch (s.state) {
                case STARTING -> {
                    status = "Preparing";
                    message = s.reason == null || s.reason.isEmpty() ? "Preparing Bluetooth Input" : s.reason;
                }
                case ADVERTISING -> {
                    // Classic: the Pod calls the device itself ("Connecting to …"), so its Bluetooth only needs to be on.
                    boolean classic = classicConnecting(s);
                    status = classic ? "Connecting" : "Waiting for device";
                    message = classic ? s.reason + ". Make sure its Bluetooth is on." : "Waiting for the selected device to reconnect";
                }
                default -> { status = "Connecting"; message = "Waiting for a secure mouse connection"; }
            }
        }
        else if (s.state == BluetoothMouseTransport.State.UNAVAILABLE && radioUi() != BluetoothMouseUiState.RADIO_ON
                && radioUi() != BluetoothMouseUiState.RADIO_UNKNOWN) {
            // The Bluetooth button turns it back on.
            status = "Bluetooth is off"; action = "Set up";
            message = detail.isEmpty() ? "Tap the Bluetooth button to turn it on." : detail;
        }
        else if (s.state == BluetoothMouseTransport.State.UNAVAILABLE) { status = "Unavailable"; action = "Set up"; message = detail.isEmpty() ? "Check Bluetooth in settings." : detail; }
        else if (inputLost(s)) {
            String name = s.host != null ? s.host.displayName() : chosen != null ? chosen.displayName() : "The device";
            status = "Stopped accepting input";
            message = name + " stopped accepting Pod input. Re-pair once to fix.";
        }
        else if (s.state == BluetoothMouseTransport.State.ERROR) { status = "Connection ended"; message = s.reason == null || s.reason.isEmpty() ? "Check the device, then connect again." : s.reason; }
        else if (connectTimedOut(s) && chosen != null && hostsDetail.isEmpty() && s.epoch == connectEpoch
                && chosen.address.equalsIgnoreCase(connectAddress)) {
            // The chosen device's own Connect never linked. It may be off or away; a computer may also have dropped
            // the Pod's mouse part (it still lists the Pod), and only a Re-pair brings that back.
            boolean classic = classicRepair(s);
            if (classic) status = "Classic timed out";
            message = classic
                    ? "Check Bluetooth on the other device. Paired before Classic? Re-pair once."
                    : chosen.displayName() + " didn't connect. Wake it and try again. If needed, hold it in the list and choose Re-pair.";
        }
        else if (s.state == BluetoothMouseTransport.State.OFF && hostsDetail.isEmpty()
                && s.reason != null && !s.reason.isEmpty() && !"Stopped".equals(s.reason)) message = s.reason;
        if (message.isEmpty()) message = chosen == null ? "Choose a paired device or pair a new one." : "Connect to use the touchpad.";
        boolean modes = picker && modeMenu;  // The mode list
        boolean groups = picker && groupList && !modes;
        boolean menu = picker && (menuAddress != null || groups) && !modes;
        int[] shown = shownModes();  // The mode list's order, without hidden modes
        List<BluetoothMouseTransport.Host> listed = shownHosts();
        String[] rows = modes && tileMenu != null ? tileMenu.labels() : modes ? modeLabels(shown) : groups ? groupRows() : menu ? menuRows() : new String[rowCount()];
        int selectedRow = modes ? indexOf(shown, inputMode) : -1, connectedRow = -1;
        if (!menu && !modes && rows.length == 0 && !hosts.isEmpty() && !DeviceGroups.all(context).isEmpty())
            message = "None in this group. Hold a device, then Advanced › Group.";
        for (int i = 0; !menu && !modes && i < rows.length; i++) {
            BluetoothMouseTransport.Host item = listed.get(pickerPage * 5 + i); rows[i] = item.displayName();
            if (item.address.equalsIgnoreCase(selectedAddress)) selectedRow = i;
            if (s != null && s.ready && s.host != null && item.address.equalsIgnoreCase(s.host.address)) connectedRow = i;
        }
        BluetoothMouseTransport.Host menuTarget = menu ? menuHost() : null;
        String menuName = menuTarget == null ? "Device" : menuTarget.displayName();
        if (groups) {
            BluetoothMouseTransport.Host moving = null;
            for (BluetoothMouseTransport.Host value : hosts) if (groupAssign != null && value.address.equalsIgnoreCase(groupAssign)) moving = value;
            menuName = groupAssign == null ? "Show group" : "Group for " + (moving == null ? "device" : moving.displayName());
        }
        String menuTitle = modes && tileMenu != null ? BluetoothInputMode.label(tileMenu.mode) : !menu ? "" : groups ? menuName : menuBusy ? (menuBusyAudio ? menuName : (menuBusyRepair ? "Re-pairing " : "Removing ") + menuName)
                : inputChoice != null ? BluetoothInputChoice.TITLE
                : menuAdvanced ? "Advanced" : menuConfirm ? (menuConfirmRepair ? "Re-pair " : "Remove ") + menuName + "?" : menuName;
        return new BluetoothMouseUiState(chosen == null ? "Choose device" : chosen.displayName(), status, message, action,
                ready, pairing, picker, s != null || initializationFailed || !permissions(context),
                !active && s != null && !menu && !modes,
                rows, selectedRow, groups ? groupPage > 0 : !menu && !modes && pickerPage > 0,
                groups ? (groupPage + 1) * 5 < groupValues().size() : !menu && !modes && (pickerPage + 1) * 5 < listed.size(),
                s!=null ? s.deadline : 0, connectedRow, refreshingHosts(),
                transport == null ? 0 : transport.hostRefreshAnimationDeadline(), padEnabled(),
                menuTitle, !menu || groups || menuBusy || menuAdvanced ? -1 : menuConfirm ? (menuConfirmRepair ? -1 : 0) : MENU_REMOVE, radioUi(), radio.confirming(),
                pairingCoordinator.bluetoothStuck(), mainButton(s), inputMode, modes,
                BluetoothMouseSettings.airTouchOnly(context))
                .withInput(shown, keysState(), keyArmed, repairConfirmUntil > android.os.SystemClock.uptimeMillis())
                .withVoice(canType(), voice.face())
                .withGroup(DeviceGroups.all(context).isEmpty() ? "" : DeviceGroups.name(context, DeviceGroups.view(context, DeviceGroups.BLUETOOTH)));
    }

    // ---- The key modes ----

    /** The mode list: saved order, hidden modes left out (the current mode always listed). */
    int[] shownModes() {
        return BluetoothInputMode.shown(BluetoothMouseSettings.order(context), BluetoothMouseSettings.hidden(context), inputMode);
    }
    private static String[] modeLabels(int[] modes) {
        String[] out = new String[modes.length];
        for (int i = 0; i < modes.length; i++) out[i] = BluetoothInputMode.label(modes[i]);
        return out;
    }
    private static int indexOf(int[] values, int value) {
        for (int i = 0; i < values.length; i++) if (values[i] == value) return i;
        return -1;
    }
    /** Keys can go out now: the key-mode screen is in use on a ready connection (dispatchLock held). */
    private boolean keysOpen(BluetoothMouseTransport.Snapshot s, BluetoothMouseTransport t) {
        return !closed && visible && !inputFault && !cancelScheduled.get() && BluetoothInputMode.needsKeys(inputMode)
                && padEnabled() && s != null && s.ready && t != null;
    }
    /**
     * What the key modes' face shows: keys work, or (keys are always offered) the device paired before the Pod
     * offered them and needs one re-pair. Not connected counts as working (the face isn't shown then).
     */
    private int keysState() {
        BluetoothMouseTransport t = transport; BluetoothMouseTransport.Snapshot s = snapshot;
        if (t == null || s == null || !s.ready) return BluetoothMouseUiState.KEYS_OK;
        return t.keysStatus(s.epoch) == BluetoothMouseTransport.KEYS_READY ? BluetoothMouseUiState.KEYS_OK
                : BluetoothMouseUiState.KEYS_REPAIR;
    }

    /** Not connected counts as working, as in {@link #keysState}. */
    private boolean canType() {
        BluetoothMouseTransport t = transport; BluetoothMouseTransport.Snapshot s = snapshot;
        return t == null || s == null || !s.ready || t.canType(s.epoch);
    }
    private boolean needsRepair() {
        return inputMode == BluetoothInputMode.VOICE ? !canType() : keysState() == BluetoothMouseUiState.KEYS_REPAIR;
    }

    /** Input thread: the finger on Delete slid off it (or a second finger landed): its hold stopped. */
    private boolean voiceDeleteOff;

    /**
     * Input thread: a touch on Voice's page. The mic follows the finger; Delete deletes a letter when it lifts, or
     * keeps deleting while held; Enter acts when it lifts.
     */
    private void voiceFrame(int[] ids, float[] xs, float[] ys) {
        if (ids.length > 0) {
            if (!voiceDown && !voiceBlocked) {
                voiceDown = true;
                voiceDeleteOff = false;
                voiceTouch = ids.length == 1 ? BluetoothMouseLayout.voiceKey(xs[0], ys[0]) : 0;
                voiceEpoch = inputEpoch.get();
                long at = voiceEpoch;
                // A touch belongs to the page and connection it landed on: a cancellation in between drops it.
                if (voiceTouch == BluetoothMouseLayout.VOICE_MIC_KEY) main.post(() -> { if (inputEpoch.get() == at) voice.press(); });
                else if (voiceTouch == BluetoothMouseLayout.VOICE_DELETE_KEY)
                    main.post(() -> { if (inputEpoch.get() == at) voice.deleteDown(); });
            }
            voiceX = xs[0]; voiceY = ys[0];
            if (voiceDown && voiceTouch == BluetoothMouseLayout.VOICE_DELETE_KEY && !voiceDeleteOff
                    && (ids.length != 1 || BluetoothMouseLayout.voiceKey(xs[0], ys[0]) != voiceTouch)) {
                voiceDeleteOff = true;
                main.post(voice::deleteCancel);
            }
            return;
        }
        voiceBlocked = false;
        if (!voiceDown) return;
        voiceDown = false;
        int key = voiceTouch;
        long at = voiceEpoch;
        if (key == BluetoothMouseLayout.VOICE_MIC_KEY) main.post(() -> { if (inputEpoch.get() == at) voice.lift(); else voice.cancelTouch(); });
        else if (key == BluetoothMouseLayout.VOICE_DELETE_KEY) {
            boolean onKey = !voiceDeleteOff && BluetoothMouseLayout.voiceKey(voiceX, voiceY) == key;
            main.post(() -> { if (inputEpoch.get() == at) voice.deleteUp(onKey); else voice.deleteCancel(); });
        }
        else if (key != 0 && BluetoothMouseLayout.voiceKey(voiceX, voiceY) == key) main.post(() -> { if (inputEpoch.get() == at) voice.key(key); });
    }
    private void voiceLost() {
        if (!voiceDown) return;
        voiceDown = false; voiceBlocked = true;
        if (voiceTouch == BluetoothMouseLayout.VOICE_MIC_KEY) main.post(voice::cancelTouch);
        else if (voiceTouch == BluetoothMouseLayout.VOICE_DELETE_KEY) main.post(voice::deleteCancel);
    }

    // ---- The face's Re-pair button and the mode per device ----

    /** Main thread: the Re-pair button's first tap was at this time (+3 s), so a second tap re-pairs. */
    private long repairConfirmUntil;
    private final Runnable repairConfirmTimeout = () -> { if (repairConfirmUntil != 0) { repairConfirmUntil = 0; changed(); } };
    /** Input thread: a touch that landed on the Re-pair button (one finger, still, short). */
    private boolean repairDown;
    private long repairDownAt;
    private float repairDownX, repairDownY;
    private int repairMaxContacts;

    /** Input thread: the key-mode face of a device that needs a re-pair: only its Re-pair button reacts. */
    private void repairFrame(long eventTime, int[] ids, float[] xs, float[] ys) {
        int count = ids.length;
        if (count > 0 && !repairDown) {
            repairDown = true; repairDownAt = eventTime; repairDownX = xs[0]; repairDownY = ys[0]; repairMaxContacts = count;
        }
        if (count > repairMaxContacts) repairMaxContacts = count;
        if (count > 0 && Math.hypot(xs[0] - repairDownX, ys[0] - repairDownY) > GestureCoordinates.MOVE_SLOP) repairMaxContacts = 9;
        if (count == 0 && repairDown) {
            repairDown = false;
            if (repairMaxContacts == 1 && eventTime - repairDownAt < CenterActionConfirmation.HOLD_MS
                    && BluetoothMouseLayout.onRepair(repairDownX, repairDownY)) main.post(this::repairTapped);
        }
    }

    /** Main thread: the first tap arms (the button says "Tap again to re-pair" for 3 s); the second starts the Re-pair. */
    private void repairTapped() {
        if (closed || !visible || !needsRepair()) return;
        long now = android.os.SystemClock.uptimeMillis();
        if (repairConfirmUntil > now) {
            repairConfirmUntil = 0; main.removeCallbacks(repairConfirmTimeout);
            BluetoothMouseTransport.Snapshot s = snapshot;
            if (s == null || s.host == null) return;
            String address = s.host.address, name = s.host.displayName();
            host.holdHaptic();
            // As the device menu's Re-pair: forget the device on the Pod, then Pair new device; the pairing message
            // says to remove the Pod on the device too. The new pairing gets the keys.
            menuBusy = true; menuBusyRepair = true; changed();
            BluetoothMouseTransport t = transport;
            if (t != null) { cancelInput(); t.stop(); }
            host.removeDevice(address, code -> main.post(() -> repairRemoved(address, name, code)));
            return;
        }
        repairConfirmUntil = now + 3000L;
        main.removeCallbacks(repairConfirmTimeout);
        main.postDelayed(repairConfirmTimeout, 3000L);
        host.holdHaptic();
        changed();
    }

    /**
     * Connecting a device opens the mode last used with it (Start in: Last used), so a TV comes back in
     * D-pad and a PC in Trackpad. Main thread.
     */
    void acceptInputState(BluetoothMouseTransport.Snapshot state) {
        BluetoothMouseTransport.Snapshot old = snapshot;
        boolean newSession = old == null || old.epoch != state.epoch || old.ready != state.ready;
        boolean newHost = state.host != null && (old == null || old.host == null
                || !state.host.address.equalsIgnoreCase(old.host.address));
        if (newSession || newHost) {
            cancelInput();
            receiverModeApplied = false;
        }
        snapshot = state;
        if (receiverModeApplied || !selectedReceiverReady(state) || !activeBond.test(state)) return;
        receiverModeApplied = true;
        int start = BluetoothMouseSettings.startMode(context);
        if (start != BluetoothMouseSettings.START_LAST) {
            switchInputMode(start);
            return;
        }
        String address = state.host.address;
        int remembered = BluetoothMouseSettings.deviceMode(context, address);
        if (remembered >= 0) switchInputMode(remembered);
        BluetoothMouseSettings.setDeviceMode(context, address, inputMode);
    }
    /** Input thread: run the key modes' repeats and the center hint's expiry. */
    private void scheduleKeyTick(long token) {
        input.removeCallbacks(keyTickAction); keyTickPosted = false;
        long now = android.os.SystemClock.uptimeMillis();
        long next = keyGestures.nextTick(now);
        if (next < 0) return;
        keyTickPosted = true; keyTickEpoch = token;
        input.postDelayed(keyTickAction, Math.max(0L, next - now));
    }
    private void keyTick() {
        keyTickPosted = false;
        long token = keyTickEpoch;
        if (closed) return;
        long now = android.os.SystemClock.uptimeMillis();
        boolean current = visible && token == inputEpoch.get() && workerEpoch == token && padEnabled();
        if (current) keyGestures.tick(now);  // not current: no key; the hint below still expires by time
        publishArmed(now);
        if (current) scheduleKeyTick(token);
    }
    /** Input thread: the face's center hint follows the recognizer (a redraw only when it changes). */
    private void publishArmed(long now) {
        int armed = keyGestures.armed(now);
        if (armed != keyArmed) { keyArmed = armed; main.post(this::changed); }
    }

    // ---- The input mode and Air mouse ----

    int inputMode() { return inputMode; }

    /** A tap while the mode list is open: Back closes it, a row picks that mode; nothing else falls through. */
    private void modeMenuAction(int action) {
        if (tileMenu != null) {
            int row = action - BluetoothMouseLayout.ROW_BASE;
            if (action != BluetoothMouseLayout.PICKER_BACK && (row < 0 || row >= tileMenu.size())) return;
            if (action != BluetoothMouseLayout.PICKER_BACK) tileMenu.apply(context, row, inputMode);
            tileMenu = null;
            changed();
            return;
        }
        if (action == BluetoothMouseLayout.PICKER_BACK) { closeModeMenu(); changed(); return; }
        int index = action - BluetoothMouseLayout.ROW_BASE;
        int[] order = BluetoothMouseSettings.order(context);
        boolean[] hidden = BluetoothMouseSettings.hidden(context);
        int[] shown = BluetoothInputMode.shown(order, hidden, inputMode);
        int held = action - BluetoothMouseLayout.ROW_MENU_BASE;
        if (held >= 0 && held < shown.length) {
            tileMenu = new BluetoothModeTileMenu(shown[held], inputMode, order, hidden);
            changed();
            return;
        }
        if (index < 0 || index >= shown.length) return;
        int before = inputMode;
        setInputMode(shown[index]);
        if (inputMode != before) host.haptic(HapticEngine.MODE);  // As the Pod's own mode switch
        closeModeMenu();
        changed();
    }

    private void closeModeMenu() { tileMenu = null; modeMenu = false; picker = false; deviceControls = false; }

    /** Switches mode; a contact in progress is dropped (the next one starts in the new mode). */
    void setInputMode(int mode) {
        int next = BluetoothInputMode.normalize(mode);
        BluetoothMouseTransport.Snapshot connected = snapshot;
        if (selectedReceiverReady(connected) && activeBond.test(connected))
            BluetoothMouseSettings.setDeviceMode(context, connected.host.address, next);
        switchInputMode(next);
    }

    private void switchInputMode(int next) {
        if (next == inputMode) return;
        cancelInput();
        inputMode = next;
        BluetoothMouseSettings.setInputMode(context, next);
        updateAir();
        // The key recognizer starts the new mode clean (D-pad's center ignores taps for its first 300 ms).
        input.post(() -> { keyGestures.setMode(next, android.os.SystemClock.uptimeMillis()); publishArmed(android.os.SystemClock.uptimeMillis()); });
    }

    /** Air mouse's sensors run only while its screen is in use (visible, connected, no list or popup open). */
    private void updateAir() {
        boolean want = !closed && inputMode == BluetoothInputMode.AIR_MOUSE && padEnabled();
        if (airWanted.getAndSet(want) == want) return;
        BluetoothAirMouse.Feel airFeel = BluetoothMouseSettings.airFeel(context);
        input.post(() -> {
            if (want && airWanted.get() && !closed) air.start(context, input, airFeel);
            else if (!want) air.stop();
        });
    }
    /** No wide button, so Bluetooth and Guide are drawn as a centred pair; same rule as the drawing. */
    private boolean radioAlone() {
        return !picker && !(permissions(context) && selectedReceiverReady(snapshot))
                && mainButton(snapshot) == BluetoothMainButtonPolicy.Kind.NONE;
    }
    /** What the wide button beside the Bluetooth button does while the trackpad is not available. */
    private BluetoothMainButtonPolicy.Kind mainButton(BluetoothMouseTransport.Snapshot s) {
        if (s == null) return BluetoothMainButtonPolicy.Kind.NONE;
        boolean available = !picker && !initializationFailed && permissions(context);
        boolean busy = pairingCoordinator.running() || pairingCoordinator.preparing()
                || pairingCoordinator.prompt() != null || s.pairing;
        boolean connecting = switch (s.state) { case STARTING, ADVERTISING, CONNECTED, STOPPING -> true; default -> false; };
        boolean idle = s.state == BluetoothMouseTransport.State.OFF || s.state == BluetoothMouseTransport.State.ERROR;
        int radioState = radioUi();
        boolean radioUsable = radioState == BluetoothMouseUiState.RADIO_ON || radioState == BluetoothMouseUiState.RADIO_UNKNOWN;
        return BluetoothMainButtonPolicy.decide(available, selected() != null, busy, s.ready, connecting, idle, radioUsable,
                inputLost(s) || classicRepair(s), pairingCoordinator.prompt() != null);
    }

    private boolean classicRepair(BluetoothMouseTransport.Snapshot s) {
        BluetoothMouseTransport t = transport;
        if (!connectTimedOut(s) || t == null || !t.classicMode() || !hostsDetail.isEmpty()
                || s.epoch != connectEpoch || !ClassicInputSettings.on(context) || ClassicInputSettings.changing()) return false;
        BluetoothMouseTransport.Host chosen = selected();
        return chosen != null && chosen.address.equalsIgnoreCase(connectAddress);
    }
    /** The last Connect ran out of time without the device ever linking (not a Pair). */
    static boolean connectTimedOut(BluetoothMouseTransport.Snapshot s) {
        return s != null && s.state == BluetoothMouseTransport.State.OFF && !s.pairing
                && CONNECT_WINDOW_ENDED.equals(s.reason);
    }
    static final String CONNECT_WINDOW_ENDED = "Connection window ended";
    /** A Classic Connect paging its device (ClassicInputLink's "Connecting to …" or "Reconnecting to …"). */
    private boolean classicConnecting(BluetoothMouseTransport.Snapshot s) {
        BluetoothMouseTransport t = transport;
        return t != null && t.classicMode() && s.reason != null
                && (s.reason.startsWith(ClassicInputLink.CONNECTING) || s.reason.startsWith(ClassicInputLink.RECONNECTING));
    }
    /** The chosen device's last Connect ended because it no longer takes the Pod's input (see BluetoothMouseTransport). */
    private boolean inputLost(BluetoothMouseTransport.Snapshot s) {
        if (s == null || s.state != BluetoothMouseTransport.State.ERROR
                || !BluetoothMouseTransport.INPUT_LOST.equals(s.reason)) return false;
        BluetoothMouseTransport.Host chosen = selected();
        return chosen != null && (s.host == null || s.host.address.equalsIgnoreCase(chosen.address));
    }
    private static boolean sameHosts(List<BluetoothMouseTransport.Host> previous, List<BluetoothMouseTransport.Host> next) {
        if (previous.size() != next.size()) return false;
        for (int index = 0; index < previous.size(); index++) {
            BluetoothMouseTransport.Host before = previous.get(index), after = next.get(index);
            if (!before.address.equalsIgnoreCase(after.address) || !before.name.equals(after.name)) return false;
        }
        return true;
    }
    private void repaint() { if (isVisible()) host.changed(); }
    private void changed() { revision++; updateAir(); updateVoice(); repaint(); }
    private void updateVoice() {
        BluetoothMouseTransport.Snapshot s = snapshot;
        voice.open(!closed && inputMode == BluetoothInputMode.VOICE && s != null && s.ready && padEnabled() && canType());
    }
    /** DEBUG trace of why a delivered Bluetooth page tap did nothing (booleans and counters only). */
    private static void tapTrace(String outcome, int action) {
        if (BuildConfig.DIAGNOSTICS) android.util.Log.i("INAIRBtTap", "controller " + outcome + " action=" + action);
    }
    void action(long page, long receiver, long shownRevision, int action) {
        if (!isVisible() || page != pageEpoch || receiver != hostEpoch() || shownRevision != revision) {
            tapTrace("stale visible=" + isVisible() + " page=" + (page == pageEpoch) + " receiver=" + (receiver == hostEpoch())
                    + " revision=" + shownRevision + "/" + revision, action);
            return;
        }
        connectionIntent = null; // User interaction retires a pending recovery, including a briefly opened panel.
        if(pairingCoordinator.prompt()!=null){tapTrace("pairing-prompt", action);return;}
        if(pairingCoordinator.preparing()){
            tapTrace("pairing-preparing", action);
            // The main page's wide button reads Cancel here too; its tap arrives as RESUME_PAD (or as the centred
            // Bluetooth/Guide targets that lie inside it, see below), and only while it is drawn.
            boolean wide=!picker&&(action==BluetoothMouseLayout.RESUME_PAD||action==BluetoothMouseLayout.RADIO_ALONE
                    ||action==BluetoothMouseLayout.GUIDE_ALONE)&&mainButton(snapshot)==BluetoothMainButtonPolicy.Kind.CANCEL;
            if(action==BluetoothMouseLayout.PRIMARY||wide){pairingCoordinator.cancel();changed();}
            return;
        }
        // Alone on its row the round Bluetooth button is drawn centred, where its target (RADIO_ALONE) lies
        // inside the wide button's area. With Guide it is a centred pair (GUIDE_ALONE likewise). Map each tap
        // to what was drawn (the revision check above matches it).
        if (!picker && (action == BluetoothMouseLayout.RADIO_ALONE || action == BluetoothMouseLayout.RADIO
                || action == BluetoothMouseLayout.GUIDE_ALONE || action == BluetoothMouseLayout.GUIDE)) {
            boolean alone = radioAlone();
            if (action == BluetoothMouseLayout.RADIO_ALONE)
                action = alone ? BluetoothMouseLayout.RADIO : BluetoothMouseLayout.RESUME_PAD;
            else if (action == BluetoothMouseLayout.GUIDE_ALONE)
                action = alone ? BluetoothMouseLayout.GUIDE : BluetoothMouseLayout.RESUME_PAD;
            else if (alone) {
                tapTrace(action == BluetoothMouseLayout.RADIO ? "radio-drawn-centred" : "guide-drawn-paired", action);
                return;
            }
        }
        if (action == BluetoothMouseLayout.RADIO && !picker) { radioAction(); return; }
        // Any other control cancels the turn-off confirmation, then works as usual.
        if (radio.cancelConfirm()) { main.removeCallbacks(radioConfirmTimeout); changed(); }
        // Disconnect under the status line (drawn only while a device is connected) is the device list's
        // Disconnect; a tap on its place while it is not drawn does nothing.
        if (action == BluetoothMouseLayout.DISCONNECT) {
            if (picker || !uiState().disconnectShown()) { tapTrace("disconnect-not-drawn", action); return; }
            tapTrace("main-disconnect", action);
            action = BluetoothMouseLayout.PRIMARY;
        }
        // While the trackpad is not available the wide button is Connect/Cancel (as in the device list) or
        // Choose device (opens the device list). The revision check above matches it to what was drawn.
        if (action == BluetoothMouseLayout.RESUME_PAD && !picker
                && !(permissions(context) && selectedReceiverReady(snapshot))) {
            BluetoothMainButtonPolicy.Kind kind = mainButton(snapshot);
            if (kind == BluetoothMainButtonPolicy.Kind.CONNECT || kind == BluetoothMainButtonPolicy.Kind.CANCEL) {
                tapTrace("main-button " + kind, action);
                action = BluetoothMouseLayout.PRIMARY;
            } else if (kind == BluetoothMainButtonPolicy.Kind.CHOOSE) {
                tapTrace("main-button " + kind, action);
                action = BluetoothMouseLayout.SELECTOR;
            } else if (kind == BluetoothMainButtonPolicy.Kind.REPAIR) {
                // The same confirmation as Re-pair in the device's hold menu.
                tapTrace("main-button " + kind, action);
                BluetoothMouseTransport.Host chosen = selected();
                if (chosen == null) return;
                cancelInput();
                picker = true; pickerPage = 0; deviceControls = true;
                menuAddress = chosen.address; menuAdvanced = false; menuConfirm = true; menuConfirmRepair = true;
                changed();
                return;
            }
        }
        // The mode name on the trackpad screen opens the mode list.
        if (action == BluetoothMouseLayout.MODE) {
            if (!padEnabled()) { tapTrace("mode-not-drawn", action); return; }
            cancelInput();
            picker = true; modeMenu = true; pickerPage = 0;
            changed();
            return;
        }
        if (picker && modeMenu) { modeMenuAction(action); return; }
        if (action == BluetoothMouseLayout.GUIDE && inputMode == BluetoothInputMode.VOICE && padEnabled()) return; // Not drawn there
        if (action == BluetoothMouseLayout.SETTINGS || action == BluetoothMouseLayout.GUIDE) {
            pairingCoordinator.cancel();
            deviceControls = true;
            cancelInput(); host.settings(action == BluetoothMouseLayout.GUIDE); changed(); return;
        }
        if (action == BluetoothMouseLayout.SELECTOR) {
            boolean wasPad = padEnabled();
            deviceControls = true;
            cancelInput();
            if (wasPad) { changed(); return; }
            picker = !picker; pickerPage = 0; closeGroups();
            if (transport != null && picker) transport.refreshHosts(); changed(); return;
        }
        if (action == BluetoothMouseLayout.RESUME_PAD) {
            if (!picker && permissions(context) && selectedReceiverReady(snapshot)) {
                cancelInput(); deviceControls = false; changed();
                tapTrace("opened-trackpad", action);
            } else {
                BluetoothMouseTransport.Snapshot s = snapshot;
                tapTrace("refused picker=" + picker + " permissions=" + permissions(context)
                        + " snapshot=" + (s != null) + " ready=" + (s != null && s.ready)
                        + " host=" + (s != null && s.host != null)
                        + " selected=" + (s != null && s.host != null && s.host.address.equalsIgnoreCase(selectedAddress)), action);
            }
            return;
        }
        if (picker) {
            // The group list and the long-press device menu take every tap while open; a held row opens the menu.
            if (groupList) { groupAction(action); return; }
            if (menuAddress != null) { menuAction(action); return; }
            if (action == BluetoothMouseLayout.GROUP_MENU && !DeviceGroups.all(context).isEmpty()) {
                groupList = true; groupAssign = null; groupPage = 0; changed(); return;
            }
            int held = action - BluetoothMouseLayout.ROW_MENU_BASE;
            if (held >= 0 && held < rowCount()) { openMenu(shownHosts().get(pickerPage * 5 + held).address); return; }
            if (action == BluetoothMouseLayout.PRIMARY && !uiState().pickerPrimaryVisible()) return;
            if (action == BluetoothMouseLayout.REFRESH) {
                if (transport != null && !transport.refreshingHosts()) transport.refreshHosts();
                return;
            }
            if (action == BluetoothMouseLayout.PICKER_BACK) { picker = false; deviceControls = true; changed(); return; }
            if (action == BluetoothMouseLayout.PREVIOUS && pickerPage > 0) { pickerPage--; changed(); return; }
            if (action == BluetoothMouseLayout.NEXT && (pickerPage + 1) * 5 < shownHosts().size()) { pickerPage++; changed(); return; }
            int index = action - BluetoothMouseLayout.ROW_BASE;
            if (index >= 0 && index < rowCount()) {
                selectHost(shownHosts().get(pickerPage * 5 + index).address);
                return;
            }
        }
        if (action != BluetoothMouseLayout.PRIMARY && action != BluetoothMouseLayout.PAIR) return;
        if (!permissions(context)) { host.settings(false); return; }
        if (initializationFailed) { host.settings(false); return; }
        BluetoothMouseTransport t = transport; BluetoothMouseTransport.Snapshot s = snapshot;
        if (t == null || s == null) return;
        boolean active = pairingCoordinator.running()||switch (s.state) { case STARTING, ADVERTISING, PAIRING, CONNECTED, READY, STOPPING -> true; default -> false; };
        if (action == BluetoothMouseLayout.PAIR && active) return;
        // Consume this displayed action before an asynchronous transport state callback.
        revision++;
        cancelInput();
        if (active) { pairingCoordinator.cancel();t.stop(); return; }
        if (s.state == BluetoothMouseTransport.State.UNAVAILABLE) { host.settings(false); return; }
        if (!host.prepareConnection()) { detail = "Open Toolkit and try again."; changed(); return; }
        if (action == BluetoothMouseLayout.PAIR) {
            repairName = null; // An ordinary Pair new device is not a Re-pair
            picker = false; deviceControls = false; pairingCoordinator.start(pageEpoch);
        }
        else if (selected() != null) {pairingCoordinator.cancel();connectSelectedHost(t);}
        else { picker = true; pickerPage = 0; t.refreshHosts(); changed(); }
    }

    /** Bluetooth button state for drawing (BluetoothMouseUiState.RADIO_*). */
    private int radioUi() {
        BluetoothMouseTransport t = transport;
        return radio.ui(t == null ? -1 : t.radioState());
    }
    /** Bluetooth is turning on or off, or restarting: the button animates "..." while the service repaints. */
    boolean radioAnimating() {
        if (!isVisible() || picker) return false;
        int ui = radioUi();
        return ui == BluetoothMouseUiState.RADIO_TURNING_ON || ui == BluetoothMouseUiState.RADIO_TURNING_OFF
                || ui == BluetoothMouseUiState.RADIO_RESTARTING;
    }
    /** A tap on the Bluetooth button (see BluetoothRadioPolicy). */
    private void radioAction() {
        BluetoothMouseTransport t = transport;
        // Ask for a second tap only while a device is connected (Connected / Another device connected, the
        // states that show Disconnect); with nothing connected one tap turns Bluetooth off.
        BluetoothMouseTransport.Snapshot connectedNow = snapshot;
        BluetoothRadioPolicy.Command next = radio.tap(t == null ? -1 : t.radioState(), pairingCoordinator.bluetoothStuck(),
                connectedNow != null && connectedNow.ready);
        if (next == BluetoothRadioPolicy.Command.CONFIRM) {
            cancelInput();
            main.removeCallbacks(radioConfirmTimeout); main.postDelayed(radioConfirmTimeout, RADIO_CONFIRM_MS);
            changed();
            return;
        }
        runRadio(next);
    }
    /** Ask the helper to turn Bluetooth on or off, as the policy decided. */
    private void runRadio(BluetoothRadioPolicy.Command next) {
        if (next != BluetoothRadioPolicy.Command.TURN_ON && next != BluetoothRadioPolicy.Command.TURN_OFF) return;
        boolean enabled = next == BluetoothRadioPolicy.Command.TURN_ON;
        main.removeCallbacks(radioConfirmTimeout);
        detail = "";
        revision++; cancelInput();
        if (!enabled) {
            // Close the mouse connection first, so the receiver is released before the radio goes.
            pairingCoordinator.cancel(); closeMenu();
            BluetoothMouseTransport t = transport; if (t != null) t.stop();
        }
        main.removeCallbacks(radioChangeTimeout); main.postDelayed(radioChangeTimeout, RADIO_CHANGE_MS);
        host.setBluetooth(enabled, code -> main.post(() -> {
            if (closed) return;
            boolean restart = radio.restarting();
            BluetoothMouseTransport t = transport;
            BluetoothRadioPolicy.Command then = radio.result(enabled, code, t == null ? -1 : t.radioState());
            if (radio.failed()) {
                main.removeCallbacks(radioChangeTimeout);
                detail = (restart ? "Couldn't restart Bluetooth" : "Couldn't turn Bluetooth " + (enabled ? "on" : "off"))
                        + (code == -1 ? ". Check Shizuku or root access." : ". Try again.");
            } else if (!radio.busy()) main.removeCallbacks(radioChangeTimeout);
            runRadio(then);
            changed();
        }));
        changed();
    }

    private void selectHost(String address) {
        selectedAddress = address;
        context.getSharedPreferences("toolkit_bluetooth_mouse_host", 0).edit()
                .putString("selected", selectedAddress).apply();
        picker = false; deviceControls = true;
        cancelInput();
        pairingCoordinator.cancel();
        BluetoothMouseTransport current = transport;
        BluetoothMouseTransport.Snapshot state = snapshot;
        if (permissions(context) && current != null && selectedReceiverReady(state)) {
            deviceControls = false; changed(); return;
        }
        if (permissions(context) && current != null && host.prepareConnection()) {
            detail = "";
            connectSelectedHost(current);
            deviceControls = false;
            current.refreshHosts();
        } else detail = "Couldn't start the selected connection. Try again.";
        changed();
    }

    private void connectSelectedHost(BluetoothMouseTransport current) {
        Object helper = PrivilegeBridge.get(context).getConnectionIdentity();
        long page = pageEpoch;
        String address = selectedAddress;
        long epoch = current.connect(address);
        connectionIntent = new ConnectionIntent(current, page, helper, address, epoch);
        connectAddress = address;
        connectEpoch = epoch;
    }

    private boolean earlyReconnectCurrent(ConnectionIntent owner, BluetoothMouseTransport.Snapshot failed) {
        return owner != null && connectionIntent == owner && isVisible() && !retainedForSettings
                && !picker && !deviceControls && pageEpoch == owner.page
                && transport == owner.transport && snapshot == failed && failed.epoch == owner.epoch
                && owner.transport.snapshot() == failed && selectedAddress.equalsIgnoreCase(owner.address)
                && selected() != null && permissions(context) && !pairingCoordinator.running()
                && pairingCoordinator.prompt() == null
                && owner.helper == PrivilegeBridge.get(context).getConnectionIdentity();
    }

    private void scheduleEarlyReconnect(BluetoothMouseTransport.Snapshot failed) {
        ConnectionIntent owner = connectionIntent;
        if (!failed.earlyDisconnectRetryAllowed || retryScheduledFor == owner
                || !earlyReconnectCurrent(owner, failed)) return;
        retryScheduledFor = owner;
        main.postDelayed(() -> {
            if (!earlyReconnectCurrent(owner, failed)) return;
            cancelInput();
            if (!earlyReconnectCurrent(owner, failed) || !host.prepareConnection()
                    || !earlyReconnectCurrent(owner, failed)) return;
            revision++; // Consume the displayed controls before asynchronous state publication.
            long epoch = owner.transport.retryEarlyDisconnect(failed);
            if (epoch > owner.epoch) {
                connectionIntent = new ConnectionIntent(owner.transport, owner.page, owner.helper, owner.address, epoch);
                connectAddress = owner.address;
                connectEpoch = epoch;
            } else changed();
        }, failed.refresh ? REFRESH_DELAY_MS : 1000L);  // A refresh keeps the link: no need to wait for the host
    }

    /** No Bluetooth calls or disk access execute on the helper's input thread. */
    void frame(long page, long receiver, int generation, long sequence, long eventTime,
            boolean valid, boolean cancelled, int[] ids, float[] xs, float[] ys) {
        enqueueFrame(page,receiver,generation,sequence,eventTime,valid,cancelled,ids,xs,ys,false,-1,-1);
    }
    private void enqueueFrame(long page,long receiver,int generation,long sequence,long eventTime,
            boolean valid,boolean cancelled,int[] ids,float[] xs,float[] ys,
            boolean freshLocalDown,long downTime,long localEpoch) {
        if (!isVisible() || page != pageEpoch || receiver != hostEpoch() || !padEnabled()) return;
        if (cancelled) { cancelInput(); return; }
        long age = SystemClock.uptimeMillis() - eventTime;
        if (!valid || age > 200 || age < -16 || ids == null || xs == null || ys == null
                || ids.length > 5 || ids.length != xs.length || ids.length != ys.length) { cancelInput(); return; }
        if (ids.length == 0 && eventTime < inputReadyAt.get()) return;
        if(freshLocalDown&&(ids.length!=1||downTime!=eventTime||downTime<inputReadyAt.get()
                ||localEpoch!=inputEpoch.get())){cancelInput();return;}
        int[] idCopy = ids.clone(); float[] xCopy = xs.clone(), yCopy = ys.clone();
        long token = inputEpoch.get();
        if (queued.incrementAndGet() > 32) {
            queued.decrementAndGet(); inputFault = true; cancelInput(); return;
        }
        if (!input.post(() -> {
            queued.decrementAndGet();
            if (closed || !visible || page!=pageEpoch || token != inputEpoch.get() || receiver != hostEpoch() || !padEnabled()) return;
            long delayed = SystemClock.uptimeMillis() - eventTime;
            if (delayed > 200 || delayed < -16) { cancelInput(); return; }
            if (idCopy.length == 0 && eventTime < inputReadyAt.get()) return;
            if(freshLocalDown&&(localEpoch!=token||downTime<inputReadyAt.get()))return;
            if (inputMode == BluetoothInputMode.AIR_MOUSE) {
                // Air mouse: the screen clicks, right-clicks and scrolls; the Pod's motion points.
                if (workerEpoch != token) {
                    workerEpoch = token; workerHostEpoch = receiver; sourceGeneration = generation; air.cancel();
                } else if (sourceGeneration != generation) { sourceGeneration = generation; air.cancel(); }
                if (inputFault) { if (idCopy.length != 0) return; inputFault = false; air.cancel(); }
                air.frame(eventTime, idCopy, xCopy, yCopy);
                return;
            }
            if (inputMode == BluetoothInputMode.VOICE) {
                if (workerEpoch != token || sourceGeneration != generation) {
                    workerEpoch = token; workerHostEpoch = receiver; sourceGeneration = generation; voiceLost();
                }
                if (inputFault) { if (idCopy.length != 0) return; inputFault = false; }
                if (needsRepair()) { repairFrame(eventTime, idCopy, xCopy, yCopy); return; }
                repairDown = false;
                voiceFrame(idCopy, xCopy, yCopy);
                return;
            }
            if (BluetoothInputMode.needsKeys(inputMode)) {
                // D-pad, Media, Volume, Reader: the Pod's own gestures, sent as keys.
                if (workerEpoch != token) {
                    workerEpoch = token; workerHostEpoch = receiver; sourceGeneration = generation; keyGestures.cancel();
                } else if (sourceGeneration != generation) { sourceGeneration = generation; keyGestures.cancel(); }
                if (inputFault) { if (idCopy.length != 0) return; inputFault = false; keyGestures.cancel(); }
                if (keyGestures.mode() != inputMode) keyGestures.setMode(inputMode, eventTime);
                if (keysState() == BluetoothMouseUiState.KEYS_REPAIR) {
                    // No keys on this connection yet: the face's Re-pair button is the only control.
                    keyGestures.cancel();
                    repairFrame(eventTime, idCopy, xCopy, yCopy);
                    return;
                }
                repairDown = false;
                keyGestures.frame(eventTime, idCopy, xCopy, yCopy);
                publishArmed(eventTime);
                scheduleKeyTick(token);
                return;
            }
            if (workerEpoch != token) {
                workerEpoch = token; workerHostEpoch = receiver; sourceGeneration = generation; motion.beginEpoch(token);
                motion.configure(BluetoothMouseSettings.speed(context), BluetoothMouseSettings.slowPrecision(context),
                        BluetoothMouseSettings.hold(context), BluetoothMouseSettings.pointerPacing(context));
                motion.configureFeel(BluetoothMouseSettings.scrollSpeed(context), BluetoothMouseSettings.naturalScroll(context),
                        BluetoothMouseSettings.extraAcceleration(context));
            } else if (sourceGeneration != generation) {
                sourceGeneration = generation; motion.beginEpoch(token);
            }
            if (inputFault) { if (idCopy.length != 0) return; inputFault = false; motion.beginEpoch(token); }
            if(freshLocalDown)motion.beginFreshLocalContact(token,sequence,eventTime,idCopy,xCopy,yCopy);
            else motion.frame(token, sequence, eventTime, true, idCopy, xCopy, yCopy);
            scheduleTick(token);
            scheduleHold(token);
        })) queued.decrementAndGet();
    }
    private void scheduleTick(long token) {
        if (tickPosted || !motion.needsTick()) return;
        tickPosted = true; tickEpoch = token;
        input.postDelayed(tickAction, 8);
    }
    /** (re)arm the hold check for the current contact, if a hold is pending. Input thread only. */
    private void scheduleHold(long token) {
        input.removeCallbacks(holdAction);
        long delay = motion.holdDelay(SystemClock.uptimeMillis());
        if (delay < 0) return;
        holdEpoch = token;
        input.postDelayed(holdAction, delay + 5);
    }
    private void holdInput() {
        long token = holdEpoch;
        if (closed || !visible || token != inputEpoch.get() || workerEpoch != token || !padEnabled()) return;
        if (!motion.holdCheck(SystemClock.uptimeMillis())) scheduleHold(token);
    }
    private void tickInput() {
        tickPosted = false;
        long token = tickEpoch;
        if (closed || !visible || token != inputEpoch.get() || workerEpoch != token || !padEnabled()) return;
        motion.tick(SystemClock.uptimeMillis()); scheduleTick(token);
    }
    private void cancelInput() {
        synchronized (dispatchLock) {
            inputReadyAt.accumulateAndGet(SystemClock.uptimeMillis(),Math::max);
            inputEpoch.incrementAndGet();
            // Transport calls only admit queued reports: the old send precedes this neutral or fails its gate.
            // Pending cancellation also keeps output closed until the worker clears old motion state.
            if (!cancelScheduled.compareAndSet(false, true)) return;
            BluetoothMouseTransport t = transport; BluetoothMouseTransport.Snapshot s = snapshot;
            if (t != null && s != null && s.ready) t.release(s.epoch);
        }
        if (!input.postAtFrontOfQueue(cancelAction)) cancelScheduled.set(false);
    }
    private void applyCancellation() {
        cancelScheduled.set(false);
        input.removeCallbacks(tickAction); tickPosted = false;
        input.removeCallbacks(holdAction);
        motion.cancel(); air.cancel(); workerEpoch = workerHostEpoch = -1; sourceGeneration = -1;
        keyGestures.cancel(); input.removeCallbacks(keyTickAction); keyTickPosted = false;
        voiceLost();
    }
    static void refreshVisibleSettings() {
        if (visibleOwner != null) visibleOwner.settingsChanged();
    }
    void settingsChanged() {
        cancelInput();
        if (retainedForSettings && !permissions(context)) visible(false);
        if (transport != null) transport.refreshPermissions();
        // Air mouse picks up a new speed or Move only while touching at once. And its other settings, and
        // the trackpad its scrolling and extra acceleration.
        BluetoothAirMouse.Feel airFeel = BluetoothMouseSettings.airFeel(context);
        input.post(() -> air.configure(airFeel));
        float scroll = BluetoothMouseSettings.scrollSpeed(context), extra = BluetoothMouseSettings.extraAcceleration(context);
        boolean natural = BluetoothMouseSettings.naturalScroll(context);
        input.post(() -> motion.configureFeel(scroll, natural, extra));
        // The key modes' options, and the keys switch for the next Connect or Pair.
        boolean pageKeys = BluetoothMouseSettings.readerPageKeys(context);
        input.post(() -> keyGestures.configure(pageKeys));
        if (transport != null) transport.setKeys(true);
        changed();
    }
    void close() {
        if (closed) return;
        pairingCoordinator.cancel();
        visible(false); closed = true; inputEpoch.incrementAndGet();
        BluetoothMouseTransport t = transport; if (t != null) t.close();
        input.post(() -> { motion.cancel(); air.stop(); thread.quitSafely(); });
    }
    private void resetLocal() { localPad = false; localAction = 0; localBlocked = true; }

    /** Standalone Activity route; previews never call this method. */
    boolean localTouch(MotionEvent event, float offsetX, float offsetY, float scale) {
        if (!isVisible() || scale <= 0 || !Float.isFinite(scale)) return false;
        if(pairingCoordinator.prompt()!=null)return true;
        int action = event.getActionMasked(); float x = (event.getX() - offsetX) / scale, y = (event.getY() - offsetY) / scale;
        boolean freshLocalDown=action==MotionEvent.ACTION_DOWN&&!localPad&&event.getPointerCount()==1;
        if (action == MotionEvent.ACTION_DOWN) {
            localPad = padEnabled() && BluetoothMouseLayout.padHit(x, y);
            localAction = localPad ? 0 : BluetoothMouseLayout.actionAt(padEnabled(), picker, sentRowCount(), x, y);
            localDownX = x; localDownY = y; localDownPage = pageEpoch; localDownHost = hostEpoch(); localDownRevision = revision;
            localDownInputEpoch=inputEpoch.get();
        }
        if(action==MotionEvent.ACTION_UP&&!localPad&&padEnabled()&&event.getEventTime()>=inputReadyAt.get())
            frame(pageEpoch,hostEpoch(),1,++localSequence,event.getEventTime(),true,false,new int[0],new float[0],new float[0]);
        if (!localPad && localAction == 0) return false;
        if (localDownPage != pageEpoch || localDownHost != hostEpoch()) { cancelInput(); localBlocked = true; }
        if (localPad && padEnabled()) {
            int count = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL ? 0
                    : event.getPointerCount() - (action == MotionEvent.ACTION_POINTER_UP ? 1 : 0);
            if (count < 0 || count > 5) { cancelInput(); return true; }
            int[] ids = new int[count]; float[] xs = new float[count], ys = new float[count]; int at = 0;
            for (int i = 0; i < event.getPointerCount() && at < count; i++) {
                if (action == MotionEvent.ACTION_POINTER_UP && i == event.getActionIndex()) continue;
                ids[at] = event.getPointerId(i); xs[at] = (event.getX(i) - offsetX) / scale; ys[at] = (event.getY(i) - offsetY) / scale; at++;
            }
            if(count!=0||event.getEventTime()>=inputReadyAt.get())
                enqueueFrame(count==0?pageEpoch:localDownPage,count==0?hostEpoch():localDownHost,
                        1,++localSequence,event.getEventTime(),true,action==MotionEvent.ACTION_CANCEL,ids,xs,ys,
                        freshLocalDown,event.getDownTime(),localDownInputEpoch);
        } else if (localAction != 0) {
            if (event.getPointerCount() != 1 || Math.hypot(x - localDownX, y - localDownY) > 12) localBlocked = true;
            if (action == MotionEvent.ACTION_DOWN) localBlocked = false;
            if (action == MotionEvent.ACTION_UP && !localBlocked
                    && localAction == BluetoothMouseLayout.actionAt(padEnabled(), picker, sentRowCount(), x, y)) {
                // A long press on a device row opens its menu (standalone route: judged at release).
                boolean longPress = picker && menuAddress == null && tileMenu == null
                        && BluetoothMouseLayout.holdableRow(localAction, rowCount())
                        && event.getEventTime() - event.getDownTime() >= BluetoothMouseLayout.LONG_PRESS_MS;
                action(localDownPage, localDownHost, localDownRevision, longPress
                        ? localAction - BluetoothMouseLayout.ROW_BASE + BluetoothMouseLayout.ROW_MENU_BASE : localAction);
            }
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) { localPad = false; localAction = 0; localBlocked = false; }
        return true;
    }
}
