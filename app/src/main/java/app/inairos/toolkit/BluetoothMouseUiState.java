package app.inairos.toolkit;

/** Immutable presentation only. Contains no Bluetooth identity or privileged handles. */
final class BluetoothMouseUiState {
    final String hostName,status,detail,primaryLabel,menuTitle;
    final boolean ready,pairing,pickerOpen,primaryEnabled,pairEnabled,previous,next,refreshing,connectedPad;
    final String[] rows;
    final int selectedRow,connectedRow,menuDangerRow;
    /** Bluetooth button: radio state (RADIO_*) and whether the turn-off confirmation is showing. */
    static final int RADIO_UNKNOWN=0,RADIO_OFF=1,RADIO_ON=2,RADIO_TURNING_ON=3,RADIO_TURNING_OFF=4,
            RADIO_RESTARTING=5;
    final int radio;
    final boolean radioConfirm;
    /** Pairing found Bluetooth stuck mid-pairing, so the button offers "Restart Bluetooth". */
    final boolean radioRestart;
    final long deadline,refreshDeadline;
    /** The wide button while the trackpad is not available (NONE when connected or in the device list). */
    final BluetoothMainButtonPolicy.Kind mainButton;
    BluetoothMouseUiState(String hostName,String status,String detail,String primaryLabel,
            boolean ready,boolean pairing,boolean pickerOpen,boolean primaryEnabled,boolean pairEnabled,
            String[] rows,int selectedRow,boolean previous,boolean next) {
        this(hostName,status,detail,primaryLabel,ready,pairing,pickerOpen,primaryEnabled,pairEnabled,
                rows,selectedRow,previous,next,0);
    }
    BluetoothMouseUiState(String hostName,String status,String detail,String primaryLabel,
            boolean ready,boolean pairing,boolean pickerOpen,boolean primaryEnabled,boolean pairEnabled,
            String[] rows,int selectedRow,boolean previous,boolean next,long deadline) {
        this(hostName,status,detail,primaryLabel,ready,pairing,pickerOpen,primaryEnabled,pairEnabled,
                rows,selectedRow,previous,next,deadline,ready ? selectedRow : -1);
    }
    BluetoothMouseUiState(String hostName,String status,String detail,String primaryLabel,
            boolean ready,boolean pairing,boolean pickerOpen,boolean primaryEnabled,boolean pairEnabled,
            String[] rows,int selectedRow,boolean previous,boolean next,long deadline,int connectedRow) {
        this(hostName,status,detail,primaryLabel,ready,pairing,pickerOpen,primaryEnabled,pairEnabled,
                rows,selectedRow,previous,next,deadline,connectedRow,false,0);
    }
    BluetoothMouseUiState(String hostName,String status,String detail,String primaryLabel,
            boolean ready,boolean pairing,boolean pickerOpen,boolean primaryEnabled,boolean pairEnabled,
            String[] rows,int selectedRow,boolean previous,boolean next,long deadline,int connectedRow,
            boolean refreshing,long refreshDeadline) {
        this(hostName,status,detail,primaryLabel,ready,pairing,pickerOpen,primaryEnabled,pairEnabled,
                rows,selectedRow,previous,next,deadline,connectedRow,refreshing,refreshDeadline,ready&&!pickerOpen);
    }
    BluetoothMouseUiState(String hostName,String status,String detail,String primaryLabel,
            boolean ready,boolean pairing,boolean pickerOpen,boolean primaryEnabled,boolean pairEnabled,
            String[] rows,int selectedRow,boolean previous,boolean next,long deadline,int connectedRow,
            boolean refreshing,long refreshDeadline,boolean connectedPad) {
        this(hostName,status,detail,primaryLabel,ready,pairing,pickerOpen,primaryEnabled,pairEnabled,
                rows,selectedRow,previous,next,deadline,connectedRow,refreshing,refreshDeadline,connectedPad,"",-1);
    }
    /** A non-empty menuTitle means the rows are the long-press device menu; menuDangerRow is drawn red. */
    BluetoothMouseUiState(String hostName,String status,String detail,String primaryLabel,
            boolean ready,boolean pairing,boolean pickerOpen,boolean primaryEnabled,boolean pairEnabled,
            String[] rows,int selectedRow,boolean previous,boolean next,long deadline,int connectedRow,
            boolean refreshing,long refreshDeadline,boolean connectedPad,String menuTitle,int menuDangerRow) {
        this(hostName,status,detail,primaryLabel,ready,pairing,pickerOpen,primaryEnabled,pairEnabled,
                rows,selectedRow,previous,next,deadline,connectedRow,refreshing,refreshDeadline,connectedPad,
                menuTitle,menuDangerRow,RADIO_UNKNOWN,false);
    }
    BluetoothMouseUiState(String hostName,String status,String detail,String primaryLabel,
            boolean ready,boolean pairing,boolean pickerOpen,boolean primaryEnabled,boolean pairEnabled,
            String[] rows,int selectedRow,boolean previous,boolean next,long deadline,int connectedRow,
            boolean refreshing,long refreshDeadline,boolean connectedPad,String menuTitle,int menuDangerRow,
            int radio,boolean radioConfirm) {
        this(hostName,status,detail,primaryLabel,ready,pairing,pickerOpen,primaryEnabled,pairEnabled,
                rows,selectedRow,previous,next,deadline,connectedRow,refreshing,refreshDeadline,connectedPad,
                menuTitle,menuDangerRow,radio,radioConfirm,false);
    }
    BluetoothMouseUiState(String hostName,String status,String detail,String primaryLabel,
            boolean ready,boolean pairing,boolean pickerOpen,boolean primaryEnabled,boolean pairEnabled,
            String[] rows,int selectedRow,boolean previous,boolean next,long deadline,int connectedRow,
            boolean refreshing,long refreshDeadline,boolean connectedPad,String menuTitle,int menuDangerRow,
            int radio,boolean radioConfirm,boolean radioRestart) {
        this(hostName,status,detail,primaryLabel,ready,pairing,pickerOpen,primaryEnabled,pairEnabled,
                rows,selectedRow,previous,next,deadline,connectedRow,refreshing,refreshDeadline,connectedPad,
                menuTitle,menuDangerRow,radio,radioConfirm,radioRestart,BluetoothMainButtonPolicy.Kind.NONE);
    }
    BluetoothMouseUiState(String hostName,String status,String detail,String primaryLabel,
            boolean ready,boolean pairing,boolean pickerOpen,boolean primaryEnabled,boolean pairEnabled,
            String[] rows,int selectedRow,boolean previous,boolean next,long deadline,int connectedRow,
            boolean refreshing,long refreshDeadline,boolean connectedPad,String menuTitle,int menuDangerRow,
            int radio,boolean radioConfirm,boolean radioRestart,BluetoothMainButtonPolicy.Kind mainButton) {
        this(hostName,status,detail,primaryLabel,ready,pairing,pickerOpen,primaryEnabled,pairEnabled,
                rows,selectedRow,previous,next,deadline,connectedRow,refreshing,refreshDeadline,connectedPad,
                menuTitle,menuDangerRow,radio,radioConfirm,radioRestart,mainButton,BluetoothInputMode.TRACKPAD,false,true);
    }
    /**
     * The input mode shown (BluetoothInputMode), whether the rows are the mode list (opened from the mode name on
     * the trackpad screen; drawn in the device list's place) and, for Air mouse, Move only while touching.
     */
    final int inputMode;
    final boolean modeMenu, airTouchOnly;
    /**
     * The mode list's modes in order (the shown ones; rows holds their names), the key modes' state on this
     * connection (KEYS_*) and a first center hold waiting for its second (BluetoothKeyGestures.ARMED_*). Keys are
     * always offered, so the only other key state is a device paired before them (KEYS_REPAIR); repairConfirm: its
     * face's Re-pair button was tapped once and waits for the second tap.
     */
    static final int KEYS_OK = 0, KEYS_REPAIR = 1;
    final int[] modes;
    final int keysState, armed;
    final boolean repairConfirm;
    /** A second tap on Re-pair was asked for. It shows only on a page that needs a re-pair. */
    private final boolean repairAsked;
    /** Voice: whether text can be typed on this connection, and what the page shows. */
    record Voice(boolean listening, String status, String text, boolean undo) {
        static final Voice IDLE = new Voice(false, "", "", false);
    }
    final boolean typing;
    final Voice voice;
    /** The device list's group menu (the group shown), or "" when there are no device groups. */
    final String groupLabel;
    BluetoothMouseUiState withVoice(boolean typing, Voice voice) {
        return new BluetoothMouseUiState(this, modes, keysState, armed, repairAsked, typing, voice, groupLabel);
    }
    BluetoothMouseUiState withGroup(String label) {
        return new BluetoothMouseUiState(this, modes, keysState, armed, repairAsked, typing, voice, label == null ? "" : label);
    }
    /** The group menu shows in place of the device list's title. */
    boolean groupMenu() { return pickerOpen && !modeMenu && menuTitle.isEmpty() && !groupLabel.isEmpty(); }
    /** A key mode's face needs a re-pair before it works on this connection. */
    boolean needsRepair(int mode) {
        return mode == BluetoothInputMode.VOICE ? !typing : BluetoothInputMode.needsKeys(mode) && keysState != KEYS_OK;
    }
    private static int[] allModes() {
        int[] out = new int[BluetoothInputMode.COUNT];
        for (int i = 0; i < out.length; i++) out[i] = i;
        return out;
    }
    /** A copy with the key mode presentation. */
    BluetoothMouseUiState withInput(int[] modes, int keysState, int armed, boolean repairConfirm) {
        return new BluetoothMouseUiState(this, modes, keysState, armed, repairConfirm, typing, voice, groupLabel);
    }
    private BluetoothMouseUiState(BluetoothMouseUiState base, int[] modes, int keysState, int armed, boolean repairConfirm,
            boolean typing, Voice voice, String groupLabel) {
        this.typing = typing; this.voice = voice; this.groupLabel = groupLabel;
        hostName = base.hostName; status = base.status; detail = base.detail; primaryLabel = base.primaryLabel;
        menuTitle = base.menuTitle; ready = base.ready; pairing = base.pairing; pickerOpen = base.pickerOpen;
        primaryEnabled = base.primaryEnabled; pairEnabled = base.pairEnabled; previous = base.previous; next = base.next;
        refreshing = base.refreshing; connectedPad = base.connectedPad; rows = base.rows.clone();
        selectedRow = base.selectedRow; connectedRow = base.connectedRow; menuDangerRow = base.menuDangerRow;
        radio = base.radio; radioConfirm = base.radioConfirm; radioRestart = base.radioRestart;
        deadline = base.deadline; refreshDeadline = base.refreshDeadline; mainButton = base.mainButton;
        inputMode = base.inputMode; modeMenu = base.modeMenu; airTouchOnly = base.airTouchOnly;
        this.modes = modes == null ? allModes() : modes.clone();
        this.keysState = keysState >= KEYS_OK && keysState <= KEYS_REPAIR ? keysState : KEYS_OK;
        this.armed = armed;
        repairAsked = repairConfirm;
        this.repairConfirm = repairConfirm && needsRepair(inputMode);
    }
    /** The mode shown in mode list row {@code row}, or -1. */
    int modeAt(int row) { return row >= 0 && row < modes.length ? modes[row] : -1; }
    BluetoothMouseUiState(String hostName,String status,String detail,String primaryLabel,
            boolean ready,boolean pairing,boolean pickerOpen,boolean primaryEnabled,boolean pairEnabled,
            String[] rows,int selectedRow,boolean previous,boolean next,long deadline,int connectedRow,
            boolean refreshing,long refreshDeadline,boolean connectedPad,String menuTitle,int menuDangerRow,
            int radio,boolean radioConfirm,boolean radioRestart,BluetoothMainButtonPolicy.Kind mainButton,
            int inputMode,boolean modeMenu,boolean airTouchOnly) {
        this.inputMode=BluetoothInputMode.normalize(inputMode);
        this.modeMenu=modeMenu&&pickerOpen;
        this.airTouchOnly=airTouchOnly;
        this.modes=allModes();this.keysState=KEYS_OK;this.armed=0;this.repairConfirm=false;this.repairAsked=false;this.typing=true;this.voice=Voice.IDLE;this.groupLabel="";  // See withInput
        this.mainButton=ready||pickerOpen||mainButton==null?BluetoothMainButtonPolicy.Kind.NONE:mainButton;
        this.radio=radio>=RADIO_UNKNOWN&&radio<=RADIO_RESTARTING?radio:RADIO_UNKNOWN;
        this.radioConfirm=radioConfirm&&this.radio==RADIO_ON;
        this.radioRestart=radioRestart&&this.radio==RADIO_ON&&!this.radioConfirm;
        this.menuTitle=menuTitle==null?"":menuTitle;
        this.menuDangerRow=menuDangerRow;
        this.hostName=hostName==null?"Choose device":hostName;
        this.status=status==null?"Not connected":status;this.detail=detail==null?"":detail;
        this.primaryLabel=primaryLabel==null?"Connect":primaryLabel;
        this.ready=ready;this.pairing=pairing;this.pickerOpen=pickerOpen;
        this.connectedPad=connectedPad&&ready&&!pickerOpen;
        this.refreshing=refreshing;
        this.refreshDeadline=refreshing ? refreshDeadline : 0;
        this.primaryEnabled=primaryEnabled;this.pairEnabled=pairEnabled;
        this.rows=rows==null?new String[0]:rows.clone();this.selectedRow=selectedRow;
        this.connectedRow=connectedRow>=0 && connectedRow<this.rows.length ? connectedRow : -1;
        this.previous=previous;this.next=next;
        this.deadline=deadline;
    }
    boolean pickerPrimaryVisible() { return !"Connect".equals(primaryLabel); }
    /** No wide button on the row. Bluetooth and Guide are then drawn as a centred pair. */
    boolean radioAlone() { return !ready && !pickerOpen && mainButton == BluetoothMainButtonPolicy.Kind.NONE; }
    /** A device is connected (the chosen one or another), so Disconnect shows under the status line. */
    boolean disconnectShown() { return !pickerOpen && "Disconnect".equals(primaryLabel); }
    boolean refreshAnimating(long elapsedRealtime) { return refreshing && elapsedRealtime < refreshDeadline; }
    /** Compute at draw time so existing refresh ticks can repaint an immutable state. */
    String statusAt(long elapsedRealtime) {
        return deadline<=0?status:Countdown.text(status,deadline,elapsedRealtime);
    }
    static BluetoothMouseUiState empty() {
        return new BluetoothMouseUiState("Choose device","Not connected","Choose a paired device or pair a new one.","Set up",false,false,false,true,true,null,-1,false,false);
    }
}
