package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.Collections;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** A non-dimming, Pod-navigated per-window control surface for INAIR. */
final class DisplayModePanel {
    // Append reasons: their ordinals are sent through the existing callback.
    enum DismissReason { CANCEL, DONE, APPLIED, APPLYING }
    enum CapabilitySupport { SUPPORTED, UNSUPPORTED, UNKNOWN }

    static final int LAYOUT_PORTRAIT = 0;
    static final int LAYOUT_LANDSCAPE = 1;
    static final int LAYOUT_WIDE = 2;
    static final int LAYOUT_ULTRAWIDE = 3;
    /** The D-pad line under "Use Pod touchscreen as D-pad in this popup". */
    // No comma: the Pod's bitmap font draws it raised.
    static final String DPAD_HINT = "Swipe a direction to move. Hold to keep moving. Double-tap center for OK";

    static final class WindowTarget {
        final int displayId;
        final int taskId;
        final String packageName;
        final String componentName;
        final String label;
        final int width;
        final int height;
        final boolean layoutChangeSupported;
        final boolean ultraWideSupported;
        final int layoutOverride;

        WindowTarget(int displayId, int taskId, String packageName,
                String componentName, String label, int width, int height,
                boolean layoutChangeSupported, boolean ultraWideSupported) {
            this(displayId, taskId, packageName, componentName, label, width, height,
                    layoutChangeSupported, ultraWideSupported, -1);
        }

        WindowTarget(int displayId, int taskId, String packageName,
                String componentName, String label, int width, int height,
                boolean layoutChangeSupported, boolean ultraWideSupported,
                int layoutOverride) {
            this.displayId = displayId;
            this.taskId = taskId;
            this.packageName = packageName == null ? "" : packageName;
            this.componentName = componentName == null ? "" : componentName;
            this.label = label == null || label.isBlank() ? this.packageName : label;
            this.width = Math.max(1, width);
            this.height = Math.max(1, height);
            this.layoutChangeSupported = layoutChangeSupported;
            this.ultraWideSupported = ultraWideSupported;
            this.layoutOverride = layoutOverride;
        }

        int layout() {
            if (layoutOverride >= LAYOUT_PORTRAIT
                    && layoutOverride <= LAYOUT_ULTRAWIDE) return layoutOverride;
            return layoutForSize(width, height);
        }

        String layoutLabel() {
            return layoutName(layout());
        }
    }

    /** Shape of an INAIR app window from its logical bounds, independent of its launch rule. */
    static int layoutForSize(int width, int height) {
        if (width <= 0 || height <= 0) return -1;
        if (width < height) return LAYOUT_PORTRAIT;
        if (width >= height * 3L) return LAYOUT_ULTRAWIDE;
        return width * 10L >= height * 16L ? LAYOUT_WIDE : LAYOUT_LANDSCAPE;
    }

    static final class DisplayCapabilities {
        final int displayId;
        final String displayName;
        final boolean connected;
        final int currentWidth;
        final int currentHeight;
        final int currentRefreshRate;
        final boolean xrCapable;
        final boolean xrClassificationKnown;
        final boolean vendorReportsXr;
        final boolean wiredExternal;
        private final Display.Mode wiredActive;
        private final Display.Mode[] wiredAdvertised;
        final boolean modeListKnown;
        final boolean hasAdvertisedModes;
        private final List<ModeSpec> modes;
        private String shortName;
        private String signalLabel;

        DisplayCapabilities(int displayId, String displayName, Display.Mode activeMode,
                Display.Mode[] supportedModes) {
            this(displayId, displayName, activeMode, supportedModes, false, false);
        }

        DisplayCapabilities(int displayId, String displayName, Display.Mode activeMode,
                Display.Mode[] supportedModes, boolean xrCapable) {
            this(displayId, displayName, activeMode, supportedModes, xrCapable, true);
        }

        DisplayCapabilities(int displayId, String displayName, Display.Mode activeMode,
                Display.Mode[] supportedModes, boolean xrCapable,
                boolean xrClassificationKnown) {
            this(displayId, displayName, activeMode, supportedModes, xrCapable, xrClassificationKnown, xrCapable);
        }

        DisplayCapabilities(int displayId, String displayName, Display.Mode activeMode,
                Display.Mode[] supportedModes, boolean xrCapable,
                boolean xrClassificationKnown, boolean vendorReportsXr) {
            this(displayId, displayName, activeMode, supportedModes, xrCapable,
                    xrClassificationKnown, vendorReportsXr, false);
        }

        DisplayCapabilities(int displayId, String displayName, Display.Mode activeMode,
                Display.Mode[] supportedModes, boolean xrCapable, boolean xrClassificationKnown,
                boolean vendorReportsXr, boolean wiredExternal) {
            this.displayId = displayId;
            this.displayName = displayName == null || displayName.isBlank()
                    ? "External display" : displayName;
            connected = displayId > Display.DEFAULT_DISPLAY;
            currentWidth = activeMode == null ? 0 : activeMode.getPhysicalWidth();
            currentHeight = activeMode == null ? 0 : activeMode.getPhysicalHeight();
            currentRefreshRate = activeMode == null ? 0
                    : Math.round(activeMode.getRefreshRate());
            this.xrCapable = xrCapable;
            this.xrClassificationKnown = connected && xrClassificationKnown;
            this.vendorReportsXr = xrCapable && vendorReportsXr;
            this.wiredExternal = wiredExternal;
            wiredActive = wiredExternal ? activeMode : null;
            if (wiredExternal && activeMode != null) signalLabel = HdmiModes.liveTiming(activeMode);
            wiredAdvertised = wiredExternal && supportedModes != null ? supportedModes.clone() : null;
            List<ModeSpec> detected = new ArrayList<>();
            if (supportedModes != null) {
                for (Display.Mode mode : supportedModes) {
                    if (mode == null) continue;
                    detected.add(new ModeSpec(mode.getPhysicalWidth(), mode.getPhysicalHeight(),
                            Math.round(mode.getRefreshRate())));
                }
            }
            hasAdvertisedModes = !detected.isEmpty();
            // A sink can briefly omit its active mode from the supported-mode array
            // during hot-plug negotiation. Keep that authoritative live mode usable.
            if (activeMode != null) {
                int activeWidth = activeMode.getPhysicalWidth();
                int activeHeight = activeMode.getPhysicalHeight();
                int activeRate = Math.round(activeMode.getRefreshRate());
                boolean activeIncluded = false;
                for (ModeSpec mode : detected) {
                    if (mode.width == activeWidth && mode.height == activeHeight
                            && Math.abs(mode.refreshRate - activeRate) <= 1) {
                        activeIncluded = true;
                        break;
                    }
                }
                if (!activeIncluded) {
                    detected.add(new ModeSpec(activeWidth, activeHeight, activeRate));
                }
            }
            modes = Collections.unmodifiableList(detected);
            modeListKnown = connected && activeMode != null && !detected.isEmpty();
        }

        static DisplayCapabilities unavailable() {
            return new DisplayCapabilities(Display.INVALID_DISPLAY,
                    "No external display", null, new Display.Mode[0]);
        }

        boolean supports(int width, int height, int refreshRate) {
            for (ModeSpec mode : modes) {
                if (mode.width == width && mode.height == height
                        && Math.abs(mode.refreshRate - refreshRate) <= 1) return true;
            }
            return false;
        }

        boolean supportsResolution(int width, int height) {
            return resolutionSupport(width, height) == CapabilitySupport.SUPPORTED;
        }

        boolean allowsResolutionChoice(int width, int height) {
            // Never expose an unverified HDMI mode while the new display's mode
            // list is still arriving. XR controls use the vendor capability path.
            return resolutionSupport(width, height) == CapabilitySupport.SUPPORTED;
        }

        CapabilitySupport resolutionSupport(int width, int height) {
            for (ModeSpec mode : modes) {
                if (mode.width == width && mode.height == height) {
                    return CapabilitySupport.SUPPORTED;
                }
            }
            return modeListKnown ? CapabilitySupport.UNSUPPORTED
                    : CapabilitySupport.UNKNOWN;
        }

        String refreshRatesLabel(int width, int height) {
            List<Integer> rates = new ArrayList<>();
            for (ModeSpec mode : modes) {
                if (mode.width != width || mode.height != height
                        || rates.contains(mode.refreshRate)) continue;
                rates.add(mode.refreshRate);
            }
            Collections.sort(rates);
            if (rates.isEmpty()) return modeListKnown ? "Not available" : "Checking…";
            StringBuilder label = new StringBuilder("@ ");
            for (int index = 0; index < rates.size(); index++) {
                if (index > 0) label.append('/');
                label.append(rates.get(index));
            }
            return label.append(" Hz").toString();
        }

        String preferredResolutionSetting(int width, int height) {
            int preferredRate = -1;
            for (ModeSpec mode : modes) {
                if (mode.width != width || mode.height != height) continue;
                if (Math.abs(mode.refreshRate - 60) <= 1) {
                    preferredRate = 60;
                    break;
                }
                preferredRate = Math.max(preferredRate, mode.refreshRate);
            }
            if (preferredRate < 1) preferredRate = 60;
            return width + "x" + height + "x" + preferredRate;
        }

        String compactName() {
            if (shortName != null) return shortName;
            String friendly = displayName
                    .replace("XREAL ONE PRO", "XREAL One Pro")
                    .replace("XREAL ONE", "XREAL One");
            shortName = compactLabel(friendly, 21);
            return shortName;
        }

        String liveModeLabel() {
            if (signalLabel != null) return signalLabel;
            if (!connected || currentWidth < 1 || currentHeight < 1) {
                return "No active signal";
            }
            StringBuilder label = new StringBuilder()
                    .append(currentWidth).append(" x ").append(currentHeight);
            if (currentRefreshRate > 0) {
                label.append(" @ ").append(currentRefreshRate).append(" Hz");
            }
            signalLabel = label.toString();
            return signalLabel;
        }

        String controlProfileLabel() {
            if (!connected) return "Waiting for display";
            if (!xrClassificationKnown) return "Detecting controls…";
            if (xrCapable) return "XR controls ready";
            return modeListKnown
                    ? outputKind() + " modes verified"
                    : outputKind() + " modes loading…";
        }

        String outputKind() {
            String normalized = displayName.toLowerCase(Locale.ROOT);
            return normalized.contains("miracast") || normalized.contains("wireless")
                    ? "Wireless" : "HDMI";
        }

        @Override public boolean equals(Object other) {
            if (!(other instanceof DisplayCapabilities value)) return false;
            return displayId == value.displayId && connected == value.connected
                    && currentWidth == value.currentWidth
                    && currentHeight == value.currentHeight
                    && currentRefreshRate == value.currentRefreshRate
                    && xrCapable == value.xrCapable
                    && xrClassificationKnown == value.xrClassificationKnown
                    && vendorReportsXr == value.vendorReportsXr
                    && wiredExternal == value.wiredExternal
                    && java.util.Objects.equals(wiredActive, value.wiredActive)
                    && Arrays.equals(wiredAdvertised, value.wiredAdvertised)
                    && modeListKnown == value.modeListKnown && hasAdvertisedModes == value.hasAdvertisedModes
                    && displayName.equals(value.displayName) && modes.equals(value.modes);
        }

        @Override public int hashCode() {
            int result = displayId;
            result = 31 * result + displayName.hashCode();
            result = 31 * result + (connected ? 1 : 0);
            result = 31 * result + currentWidth;
            result = 31 * result + currentHeight;
            result = 31 * result + currentRefreshRate;
            result = 31 * result + (xrCapable ? 1 : 0);
            result = 31 * result + (xrClassificationKnown ? 1 : 0);
            result = 31 * result + (vendorReportsXr ? 1 : 0);
            result = 31 * result + (wiredExternal ? 1 : 0);
            result = 31 * result + java.util.Objects.hashCode(wiredActive);
            result = 31 * result + Arrays.hashCode(wiredAdvertised);
            result = 31 * result + (modeListKnown ? 1 : 0);
            result = 31 * result + (hasAdvertisedModes ? 1 : 0);
            return 31 * result + modes.hashCode();
        }
    }

    private static final class ModeSpec {
        final int width;
        final int height;
        final int refreshRate;

        ModeSpec(int width, int height, int refreshRate) {
            this.width = width;
            this.height = height;
            this.refreshRate = refreshRate;
        }

        @Override public boolean equals(Object other) {
            if (!(other instanceof ModeSpec value)) return false;
            return width == value.width && height == value.height
                    && refreshRate == value.refreshRate;
        }

        @Override public int hashCode() {
            return 31 * (31 * width + height) + refreshRate;
        }
    }

    interface Host {
        /** Application source for actions, never the auxiliary popup display. */
        int[] getTargetDisplayInfo();
        /** Drawing/hit-test geometry can live independently of that application. */
        default int[] getPopupDisplayInfo() { return getTargetDisplayInfo(); }
        DisplayCapabilities getDisplayCapabilities();
        default boolean observesDisplayChanges() { return false; }
        List<WindowTarget> getAppWindows();
        default int focusedWindowTaskId() { return -1; }
        int getPreferredWindowLayout(WindowTarget target);
        boolean applyWindowLayout(WindowTarget target, int layout);
        boolean relaunchWindow(WindowTarget target);
        /** Closes that app window (its task), as INAIR's own window X does. Off main thread. */
        default boolean closeWindow(WindowTarget target) { return false; }
        /** Worker: check the target before detaching any input window. */
        default java.util.function.BooleanSupplier checkedClose(WindowTarget target) {
            return () -> closeWindow(target);
        }
        /** Main thread: release the matching source shield, then settle its ownership after the result. */
        default java.util.function.Consumer<Boolean> releaseCloseShield(WindowTarget target) { return accepted -> {}; }
        /** Close other displays first, then source-display peers, then the actual input owner. */
        default int closePriority(WindowTarget target) { return 0; }

        /** Moves that window (WindowPositionRules); off main thread; true when INAIR accepted it. */
        default boolean moveWindow(WindowTarget target, int rule) { return false; }
        /** That window's last known position (what Toolkit last set), or WindowPositionRules.DEFAULT. */
        default int lastKnownPosition(WindowTarget target) { return WindowPositionRules.DEFAULT; }
        /** INAIR reports this window pinned at the top center right now (its log lines). */
        default boolean pinnedNow(WindowTarget target) { return false; }
        /** Off main thread: 1 when the display is confirmed in 3D display mode, 0 confirmed 2D, -1 not known. */
        default int readThreeDDisplay() { return -1; }
        /** Off main thread: that window's AI 3D as INAIR reports it (Ai3dReadPolicy ON or OFF, else a failure code). */
        default int readAi3d(WindowTarget target) { return Ai3dReadPolicy.UNAVAILABLE; }
        /** Off main thread: turns that window's AI 3D on or off, then reads it back (Ai3dReadPolicy). */
        default int setAi3d(WindowTarget target, boolean on) { return Ai3dReadPolicy.UNAVAILABLE; }
        default float readWindowDistance() { return Float.NaN; }
        default float readPreferredWindowDistance() { return Float.NaN; }
        default boolean previewWindowDistance(float distance) { return false; }
        default boolean saveWindowDistance(float distance) { return false; }
        /** {apply (1/0), WindowSceneControl timing}; null when the rule is not known yet. */
        default int[] readWindowDistanceRule() { return null; }
        /** Saves the rule; distance NaN keeps the saved preferred distance. */
        default boolean saveWindowDistanceRule(float distance, boolean apply, int timing) {
            return false;
        }
        boolean isDpadNavigationEnabled();
        void onDpadNavigationRequested(boolean enabled);
        void onDismissRequested(DismissReason reason);
        default void onWindowModeWriteFinished() {}
        void onHaptic(int type);
        void onDpadSelectArmed();
        void onResultReady(String title, String detail);
        default void onNative3dGuideRequested(String resolution) {}
        default void onBackgroundApplyResult(String title, String detail, boolean confirmed) {}
        default void onOpenToolkitRequested() {}
        default void onOpenAppDrawerRequested() {}
    }

    /** Platform boundary used by isolated tests; production keeps the native path below. */
    interface ModeBackend {
        ModeState read();
        void prepare(boolean reconnect) throws Exception;
        boolean write(ModeState requested);
        default boolean writeSelection(int choice) { return false; }
        void transition(boolean reconnect) throws Exception;
    }

    private static final String TAG = "INAIRDisplayMode";
    private static final String KEY_DOF = InairSettings.DOF;
    private static final String KEY_3D = "dp_preferred_3d_mode";
    private static final String KEY_SINGLE = ExternalWindowModeObserver.SETTING;
    private static final String KEY_RESOLUTION = "dp_preferred_resolution";
    private static final String KEY_XR_SUPPORTED = InairSettings.XR_SUPPORTED;
    private static final String KEY_XR_DEVICE_ID = "dp_xr_device_id";
    private static final String KEY_SETTINGS_SOURCE =
            "dp_flag_switch_3d_mode_by_settings";
    private static final String LAUNCHER_PACKAGE = "com.duoping.launcher";
    private static final long APPLY_TIMEOUT_MS = 18_000L;
    private static final long SELECT_CONFIRM_MS = 700L;
    private static final int PAGE_WINDOW = 0;
    private static final int PAGE_SYSTEM = 1;
    private static final int PAGE_SECRET = 2;
    /** The Hidden tab note's steps; INAIR asks for about 20 taps. Two lines in the note. */
    static final String HIDDEN_NOTE_STEPS = "Open Android Settings > INAIR OS account, then tap the empty "
            + "area below Log out (signed in) or Log in now (signed out) about 20 times.";
    private static float secretRowTop(int row) { return PopupControlLayout.secretRowTop(row); }
    private static final int[] PAGE_ORDER = {PAGE_SYSTEM, PAGE_WINDOW, PAGE_SECRET};
    private static final String RESOLUTION_1080 = "1920x1080x60";
    private static final String RESOLUTION_DUAL = "3840x1080x60";
    private static final String RESOLUTION_4K = "3840x2160x30";

    private static final int BG = Color.rgb(6, 7, 9);
    /** Cards, panels, the outer frame and dividers: clearly visible, quieter than buttons. */
    private static final int BORDER = Color.rgb(112, 118, 128);
    // Functional colors have one meaning throughout the panel: blue is interactive (and a choice not applied yet),
    // green is already applied, amber is a real warning (such as discarding changes), and gray is inactive.
    // Violet remains part of the Toolkit identity mark, not a competing control state.
    private static final int BLUE = Color.rgb(47, 125, 244);
    private static final int BLUE_BRIGHT = Color.rgb(102, 166, 255);
    /** A choice or change that isn't applied yet (status lines). */
    private static final int PENDING = Color.rgb(102, 166, 255);
    private static final int TEXT = Color.rgb(245, 247, 250);
    private static final int SECONDARY = Color.rgb(176, 185, 197);
    private static final int SUCCESS = Color.rgb(78, 205, 139);
    private static final int WARNING = Color.rgb(255, 208, 115);
    // The app's cyan link (PodUi.CYAN), brighter while hovered, focused or pressed.
    private static final int LINK = Color.rgb(101, 230, 255);
    private static final int LINK_ACTIVE = Color.rgb(170, 241, 255);
    private static final int LINK_HOVER_FILL = Color.rgb(35, 43, 54);
    /** The footer's Apps link: cyan, brighter with a soft gray fill on hover; an unfilled link beside the filled
     *  blue Done. */
    static final int APPS_HOVER_FILL = Color.rgb(46, 49, 56);
    private static final int DISABLED_TEXT = Color.rgb(116, 122, 132);
    // Use temporary distance between Disabled and Use preferred distance, as in Settings.
    private static final int RULE_DISABLED = 0, RULE_TEMPORARY = 1, RULE_PREFERRED = 2;
    private static final String[] RULE_LABELS = {"Disabled", "Use temporary distance", "Use preferred distance"};
    private static final String TEMPORARY_DISTANCE_HINT = "Applies to open windows only. Your preferred distance stays saved.";
    private static final int RULE_MENU = 6, TIMING_MENU = 7;
    /** The distance section's Reset link. */
    private static final int RESET_FOCUS = 8;
    private static final float RESET_LABEL = 17f;
    private static final int ERROR = Color.rgb(255, 114, 122);
    // 979 palette: one solid navy panel (it floats over other apps, so nothing behind it
    // can be blurred), glass tracks with unboxed choices, neutral navigation, and colour kept for state: green
    // applied, blue pending/primary.
    private static final int P_LABEL = Color.rgb(152, 162, 175);
    private static final int P_CHOICE_TEXT = Color.rgb(206, 211, 219);
    private static Bitmap grainTile;
    // Glass tiles: light layers over the panel (white at low alpha), each with a bright lip along its top edge.
    /** The window list: the page under it dimmed with the panel's navy, and its card a lighter navy glass. */
    private static final int PICKER_SCRIM = Color.argb(232, 8, 11, 19);
    private static final int PICKER_TOP = Color.rgb(24, 33, 54), PICKER_BOTTOM = Color.rgb(14, 19, 32);
    private static final int G_TRACK = Color.argb(13, 255, 255, 255);
    private static final int G_ROW = Color.argb(17, 255, 255, 255);
    private static final int TAB_SELECTED = Color.rgb(44, 60, 86);
    private static final int TAB_FOCUS = Color.rgb(145, 196, 242);
    /** The open page's label. Labels under the pointer turn white. */
    private static final int TAB_TEXT = Color.rgb(140, 205, 255);
    /** A faint edge on the open page's pill (the compact tabs). */
    private static final int TAB_SELECTED_EDGE = Color.argb(90, 140, 205, 255);
    private static final int G_RAISED = Color.argb(44, 255, 255, 255);
    private static final int G_APPLIED = Color.argb(48, 78, 205, 139);
    private static final int G_PENDING = Color.argb(78, 47, 125, 244);
    private static final int G_FOCUS_FILL = Color.argb(46, 102, 166, 255);
    private static final int G_OUTLINE = Color.argb(70, 255, 255, 255);
    // Hover matches the app's (PodUi.HOVER_FILL / HOVER_EDGE): a soft blue fill and a thin blue edge. The thicker
    // ring stays for the D-pad, which has to be seen from across the panel.
    private static final int H_FILL = Color.argb(56, 47, 125, 244), H_EDGE = Color.rgb(80, 146, 246);
    // The app's switch halo (PodUi.SWITCH_HALO / SWITCH_HALO_RING): hovering the D-pad row lights only its switch.
    private static final int H_HALO = Color.argb(70, 101, 230, 255), H_HALO_RING = Color.argb(230, 101, 230, 255);
    // The app's off switch (PodUi.SWITCH_OFF_TRACK / SWITCH_OFF_THUMB): a dark knob on a solid gray track.
    static final int SWITCH_OFF_TRACK = Color.rgb(116, 124, 136), SWITCH_OFF_KNOB = Color.rgb(38, 42, 48);
    /** The D-pad row's line while it is off: what turning it on does. */
    static final String DPAD_OFF_HINT = "Swipe and tap on the Pod instead of pointing";
    // Shizuku starts this service through app_process without Android's default font
    // registry. Canvas.drawText and even Typeface.createFromFile abort on this Pod's
    // firmware, so the privileged panel uses a bundled sans-serif bitmap atlas. The
    // original 5x7 alphabet remains as a recovery fallback if the atlas cannot load.
    private static final Map<Character, Long> GLYPHS = createGlyphs();
    private static final int FONT_FIRST_CHARACTER = 32;
    private static final int FONT_LAST_CHARACTER = 126;
    private static final int FONT_ATLAS_COLUMNS = 16;
    private static final int FONT_ATLAS_ROWS_PER_WEIGHT = 6;
    private static final int FONT_CELL_WIDTH = 40;
    private static final int FONT_CELL_HEIGHT = 56;
    private static final int FONT_CONTENT_TOP = 8;
    private static final int FONT_CONTENT_BOTTOM = 48;

    private final Host host;
    private final ModeBackend modeBackend;
    private final Bitmap fontAtlas;
    /** Scratch path for the Toolkit brand mark, drawn from shapes rather than an icon file. */
    private final android.graphics.Path brandPath = new android.graphics.Path();
    private final int[][] fontGlyphLeft = new int[2][FONT_LAST_CHARACTER
            - FONT_FIRST_CHARACTER + 1];
    private final int[][] fontGlyphRight = new int[2][FONT_LAST_CHARACTER
            - FONT_FIRST_CHARACTER + 1];
    private final int[][] fontGlyphTop = new int[2][FONT_LAST_CHARACTER
            - FONT_FIRST_CHARACTER + 1];
    private final int[][] fontGlyphBottom = new int[2][FONT_LAST_CHARACTER
            - FONT_FIRST_CHARACTER + 1];
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService applyExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "inair-display-mode");
        thread.setDaemon(true);
        return thread;
    });
    private final Runnable pollSettingsAction = this::pollSettings;
    private volatile int pollGeneration;
    private boolean pollInFlight;
    private volatile int capabilityRevision;
    private static final String KEY_SELECTION = "dp_preferred_remember_show_choice";
    private static final int XR_FOCUS = 7;
    private static final float XR_EXTRA = 46f;
    private boolean selectionShown() {
        return capabilities.connected && capabilities.wiredExternal
                && capabilities.xrClassificationKnown && capabilities.xrCapable;
    }

    private boolean selectionEnabled() {
        return selectionShown() && !awaitingDisplayRead && pendingCapabilities == null
                && actual != null && actual.selection >= 0 && actual.readConfirmed;
    }

    private boolean selectionDirty() {
        return selectionShown() && actual != null && draft != null && actual.selection >= 0
                && draft.selection >= 0 && draft.selection != actual.selection;
    }

    private float systemOffset() { return selectionShown() ? XR_EXTRA : 0f; }

    private void toggleSelection() {
        if (!selectionEnabled() || applying) return;
        draft.selection = 1 - draft.selection;
        statusMessage = isDirty() ? "Selected - tap Apply changes" : "Live INAIR system state";
        statusColor = isDirty() ? PENDING : SUCCESS;
        host.onHaptic(HapticEngine.ACTION);
        render();
    }

    private void clearSelectionFocus() {
        if (page == PAGE_SYSTEM && focus == XR_FOCUS) {
            focus = 3;
            pointerHoverToken = -1;
            cancelArmedSelection(false);
        }
    }
    private boolean awaitingDisplayRead;
    private ModeState lastCapabilityMode;
    private long capabilityCheckDue;
    private static final long CAPABILITY_RECOVERY_MS = 5_000L;
    private boolean batchingRefresh;
    private boolean refreshNeedsRender;

    private Object layer;
    private int layerDisplayId = Display.INVALID_DISPLAY;
    private int panelDisplayId = Display.INVALID_DISPLAY;
    private int actionDisplayId = Display.INVALID_DISPLAY;
    private int panelWidth = 1920;
    private int panelHeight = 1080;
    private int pendingPanelDisplayId = Display.INVALID_DISPLAY;
    private int pendingPanelWidth;
    private int pendingPanelHeight;
    private int pendingPanelTargetSamples;
    private boolean visible;
    private boolean applying;
    private boolean discardConfirmation;
    private static final int RESOLUTIONS_FOCUS = 6;
    private boolean resolutionPopupOpen;
    private int resolutionOffset, resolutionHover;
    private boolean draggingResolutions;
    private float resolutionDragY;
    private int discardFocus, discardHover = -1;
    private boolean dpadNavigationEnabled;
    private boolean closeFocused;
    private boolean inputToggleFocused;
    private boolean pointerActive;
    private int pointerHoverTab = -1;
    private boolean openToolkitFocused, pendingOpenToolkit;
    // The quiet "Apps" link at the left end of every footer row opens the app drawer.
    private boolean appsFocused, pendingOpenAppDrawer;
    // Resolved by display-space hit-testing; bitmap-local rendering uses the same
    // target so hover cannot drift when the centered popup changes size or page.
    private int pointerHoverToken = -1;
    private int pointerHoverPickerIndex = -1;
    // The window list's per-row Close: pointer hover row, D-pad focus, one close in flight,
    // and a short failure notice shown in the list's hint line.
    private int pointerHoverPickerClose = -1;
    private boolean pickerCloseFocused, closingWindow;
    /** The pointer is over the window list's own close X. */
    private boolean pointerHoverPickerX;
    private WindowTarget closingTarget;
    // "Close all app windows" under the target list. The D-pad's double-tap confirms it; a pointer click
    // arms it ("Tap again ...") and a second click within CLOSE_ALL_ARM_MS closes. Toolkit's own window stays open.
    private boolean closeAllFocused, pointerHoverCloseAll, closeAllArmed, closingAll;
    private List<WindowTarget> armedCloseTargets = java.util.Collections.emptyList();
    private static final long CLOSE_ALL_ARM_MS = 4000L;
    private final Runnable disarmCloseAllAction = () -> {
        if (!closeAllArmed) return;
        disarmCloseAll();
        if (visible) render();
    };
    /** Launcher icons for the target list's rows, loaded once per package while the list is open. */
    private final java.util.HashMap<String, Bitmap> pickerIcons = new java.util.HashMap<>();
    private String pickerNotice;
    private int focus;
    private int page;
    private boolean targetPickerOpen;
    private int pickerIndex, pickerOffset;
    private int frontTaskId = -1;
    private boolean pickerTouchCandidate, pickerDragging;
    private float pickerDragY;
    // The App windows list sets each window's AI 3D, shape and position in one place. D-pad column of the
    // focused row: its name (picks the Target window), AI 3D (3D display mode only), the shape dropdown, its
    // position (Multi-window only); the row's Close is pickerCloseFocused. Apply sits beside Close all.
    private static final int LIST_NAME = 0, LIST_AI3D = 1, LIST_SHAPE = 2, LIST_POSITION = 4;
    private int pickerColumn;
    private boolean applyShapesFocused, pointerHoverApply, applyingShapes, movingWindow;
    private int pointerHoverPickerShape = -1;     // window index (its shape dropdown)
    private int pointerHoverPickerAi3d = -1;      // window index (its AI 3D button)
    private int pointerHoverPickerPosition = -1;  // window index
    private int shapeMenuWindow = -1;             // the window whose shape menu is open
    private int shapeMenuFocus, pointerHoverShapeItem = -1;
    // AI 3D, shown only in a confirmed 3D display mode. A tap picks a change that waits for Apply (blue); every other
    // state shown is what INAIR reports, read when the popup opens and after each Apply.
    private static final int AI3D_CHECKING = 2;   // with Ai3dReadPolicy.ON / OFF / UNKNOWN
    private final java.util.HashMap<Integer, Integer> ai3dStates = new java.util.HashMap<>();
    private int threeDDisplay = -1;               // 1 confirmed 3D display mode, 0 confirmed 2D, -1 not known
    private int ai3dGeneration;
    private int ai3dBusyKey = Integer.MIN_VALUE;  // the window whose AI 3D is being changed
    private final ExecutorService ai3dExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "inair-window-ai3d");
        thread.setDaemon(true);
        return thread;
    });
    // The Window tab's row: AI 3D, the shape dropdown (focus 2) and the position dropdown, each with its menu.
    private static final int AI3D_FOCUS = 9, POSITION_FOCUS = 10;
    private static final int WINDOW_SHAPE_MENU = 11, WINDOW_POSITION_MENU = 12;
    private int windowMenu;                       // 0 closed, or the open Window tab menu
    private int windowShapeFocus;
    /** What the Window tab's Apply sends after its shape: the bar's position and AI 3D. */
    private LaterChanges windowLater;
    private int positionMenuWindow = -1;          // the window whose Position menu is open
    private int positionMenuFocus, pointerHoverPositionItem = -1;
    private int shapeApplyGeneration;
    private WindowTarget movingTarget;
    /** Shapes picked in the App windows list but not applied yet (blue), by window. */
    private final java.util.HashMap<Integer, Integer> pendingShapes = new java.util.HashMap<>();
    /** Positions picked but not applied yet (blue), by window; the Window tab's bar and the list share them. */
    private final java.util.HashMap<Integer, Integer> pendingPositions = new java.util.HashMap<>();
    /**
     * An AI 3D change waiting for Apply. INAIR keeps AI 3D on for one window at a time, so the whole choice is which
     * window has it after Apply (AI3D_NONE: no window); turning it on for one shows the window that has it now
     * turning off.
     */
    private boolean ai3dPending;
    private int ai3dWantedKey = AI3D_NONE;
    private static final int AI3D_NONE = Integer.MIN_VALUE;
    /** What the bar had waiting when the list opened: choices made in the list go with it unless applied. */
    private final java.util.HashMap<Integer, Integer> barPendingPositions = new java.util.HashMap<>();
    private boolean barAi3dPending;
    private int barAi3dWantedKey = AI3D_NONE;
    /** The Target window the bar's waiting choices belong to. */
    private int pendingOwnerKey = AI3D_NONE;
    /** Each window's last known position (what Toolkit last set), read when the list opens and after a move. */
    private final java.util.HashMap<Integer, Integer> listPositions = new java.util.HashMap<>();
    /** Listed windows INAIR reports pinned at the top center now (by list key). */
    private final java.util.HashSet<Integer> listPinnedNow = new java.util.HashSet<>();
    private final List<WindowTarget> windows = new ArrayList<>();
    private int selectedWindowIndex = -1;
    private int actualWindowLayout = LAYOUT_PORTRAIT;
    private int draftWindowLayout = LAYOUT_PORTRAIT;
    private float openingWindowDistance = Float.NaN;
    private float draftWindowDistance = Float.NaN;
    // Multi-window distance rule: Disabled leaves INAIR's distance alone; otherwise the slider
    // value is the preferred distance and applies per the timing choice.
    private boolean ruleKnown;
    private boolean openingRuleApply, draftRuleApply;
    private boolean temporaryDistance;
    private int openingRuleTiming, draftRuleTiming;
    private int distanceMenu; // 0 closed, RULE_MENU or TIMING_MENU open
    private int distanceMenuIndex;
    private int pointerHoverMenuIndex = -1;
    private boolean distancePreviewed;
    private boolean distanceTracking;
    private boolean distancePendingPreview;
    private long lastDistancePreviewAt;
    private volatile int applyGeneration;
    private volatile ModeApplyRequest pendingModeApply;
    private final Runnable verifyModeApplyAction = () -> {
        ModeApplyRequest request = pendingModeApply;
        if (request != null) verifyApply(request);
    };
    private int applyStartDisplayId = Display.INVALID_DISPLAY;
    private long applyStartedAt;
    private String statusMessage = "Live system state";
    private int statusColor = SUCCESS;
    private ModeState actual;
    private ModeState draft;
    private DisplayCapabilities capabilities = DisplayCapabilities.unavailable();
    private DisplayCapabilities draftResolutionSource;
    private DisplayCapabilities pendingCapabilities;
    private long pendingCapabilitiesSince;
    private boolean selectionArmed;
    private long selectionArmedUntil;
    private String armedSelectionKey;
    private String statusBeforeArm;
    private int statusColorBeforeArm;
    private final Runnable disarmSelectionAction = () -> cancelArmedSelection(true);

    DisplayModePanel(Context context, Host host) {
        this(context, host, null);
    }

    DisplayModePanel(Context context, Host host, ModeBackend modeBackend) {
        this.host = host;
        this.modeBackend = modeBackend;
        this.powerManager = context == null ? null
                : context.getSystemService(android.os.PowerManager.class);
        fontAtlas = context == null ? null : BitmapFactory.decodeResource(
                context.getResources(), R.drawable.inair_font_atlas);
        iconContext = context;
        buildFontMetrics();
    }

    private final Context iconContext;
    private String targetIconPackage;
    private Bitmap targetIcon;

    /**
     * The App windows list's shape buttons draw the App Drawer's window icons (picture frames), plus a
     * wider one for INAIR Space's Ultrawide. Loaded once, tinted per button.
     */
    private final android.graphics.drawable.Drawable[] shapeIcons = new android.graphics.drawable.Drawable[4];
    private boolean shapeIconsUnavailable;

    private android.graphics.drawable.Drawable shapeIcon(int layout) {
        if (iconContext == null || shapeIconsUnavailable) return null;
        int slot = layout == LAYOUT_PORTRAIT ? 0 : layout == LAYOUT_LANDSCAPE ? 1 : layout == LAYOUT_WIDE ? 2 : 3;
        if (shapeIcons[slot] == null) {
            int id = slot == 0 ? R.drawable.ic_window_portrait : slot == 1 ? R.drawable.ic_window_landscape
                    : slot == 2 ? R.drawable.ic_window_wide : R.drawable.ic_window_ultrawide;
            try {
                android.graphics.drawable.Drawable icon = iconContext.getResources().getDrawable(id, null);
                if (icon == null) throw new IllegalStateException("No drawable");
                shapeIcons[slot] = icon.mutate();
            } catch (RuntimeException unavailable) {
                // The plain outlines below stand in.
                shapeIconsUnavailable = true;
                Log.w(TAG, "Window shape icons unavailable", unavailable);
                return null;
            }
        }
        return shapeIcons[slot];
    }

    /** A target list row's launcher icon (the selected window's cached one when it's the same app). */
    private Bitmap pickerIcon(String packageName) {
        if (iconContext == null || packageName == null || packageName.isEmpty()) return null;
        if (packageName.equals(targetIconPackage)) return targetIcon;
        if (!pickerIcons.containsKey(packageName)) {
            pickerIcons.put(packageName, PreviousWindowPrompt.loadAppIcon(iconContext, packageName));
        }
        return pickerIcons.get(packageName);
    }

    private void releasePickerIcons() {
        for (Bitmap icon : pickerIcons.values()) {
            if (icon != null && !icon.isRecycled()) icon.recycle();
        }
        pickerIcons.clear();
    }

    /** One cached launcher icon for the selected target window; null shows the initial. */
    private Bitmap targetIcon(String packageName) {
        if (iconContext == null || packageName == null || packageName.isEmpty()) return null;
        if (!packageName.equals(targetIconPackage)) {
            if (targetIcon != null && !targetIcon.isRecycled()) targetIcon.recycle();
            targetIcon = PreviousWindowPrompt.loadAppIcon(iconContext, packageName);
            targetIconPackage = packageName;
        }
        return targetIcon;
    }

    private final android.os.PowerManager powerManager;

    boolean isVisible() {
        return visible;
    }

    boolean hasAttachedSurface() {
        if (!visible) return false;
        if (nativePointerView != null) return nativePointerView.isAttachedToWindow()
                && nativePointerView.isShown() && nativePointerView.getWidth() > 0
                && nativePointerView.getHeight() > 0;
        return layer != null && layerDisplayId == panelDisplayId;
    }

    int[] currentTargetDisplayInfo() {
        return new int[]{panelDisplayId, panelWidth, panelHeight};
    }

    int currentActionDisplayId() { return actionDisplayId; }

    /** Moves the existing modal to INAIR's current app layer without losing its draft. */
    boolean retarget() {
        if (!visible) return false;
        int[] target = host.getPopupDisplayInfo();
        if (target[0] <= Display.DEFAULT_DISPLAY) return false;
        int nextActionDisplayId = host.getTargetDisplayInfo()[0];
        boolean changed = panelDisplayId != target[0]
                || panelWidth != target[1] || panelHeight != target[2]
                || actionDisplayId != nextActionDisplayId;
        panelDisplayId = target[0];
        panelWidth = target[1];
        panelHeight = target[2];
        actionDisplayId = nextActionDisplayId;
        clearPendingPanelTarget();
        if (changed) {
            refreshWindowTargets(actionDisplayId, false);
            PodWindowHost.releaseBitmapLayer(layer);
            layer = null;
            layerDisplayId = Display.INVALID_DISPLAY;
            Log.i(TAG, "Window Controls rebound to display=" + panelDisplayId
                    + " size=" + panelWidth + "x" + panelHeight);
        }
        return render();
    }

    private boolean regular3dSetupRequested;

    boolean show() {
        // A deliberate reopen starts a new UI session, never adopts old apply callbacks.
        cancelPendingModeApply();
        regular3dSetupRequested = false;
        pollGeneration++;
        pollInFlight = false;
        capabilities = safeCapabilities();
        actual = readState(selectionShown());
        draft = actual.copy();
        openingWindowDistance = host.readWindowDistance();
        draftWindowDistance = openingWindowDistance;
        int[] rule = host.readWindowDistanceRule();
        ruleKnown = rule != null && rule.length >= 2 && WindowSceneControl.validTiming(rule[1]);
        openingRuleApply = ruleKnown && rule[0] == 1;
        openingRuleTiming = ruleKnown ? rule[1] : WindowSceneControl.TIMING_EVERY_WINDOW;
        draftRuleApply = openingRuleApply;
        draftRuleTiming = openingRuleTiming;
        temporaryDistance = false;
        distanceMenu = 0;
        pointerHoverMenuIndex = -1;
        distancePreviewed = false;
        distanceTracking = false;
        distancePendingPreview = false;
        lastDistancePreviewAt = 0L;
        draftResolutionSource = null;
        pendingCapabilities = null;
        awaitingDisplayRead = false;
        rememberCapabilityRead(actual);
        int[] panelTarget = host.getPopupDisplayInfo();
        actionDisplayId = host.getTargetDisplayInfo()[0];
        panelDisplayId = panelTarget[0];
        panelWidth = panelTarget[1];
        panelHeight = panelTarget[2];
        clearPendingPanelTarget();
        refreshWindowTargets(actionDisplayId, false);
        page = PAGE_SYSTEM;
        resolutionPopupOpen = false;
        targetPickerOpen = false;
        applying = false;
        discardConfirmation = false;
        openToolkitFocused = false;
        pendingOpenToolkit = false;
        appsFocused = false;
        pendingOpenAppDrawer = false;
        discardFocus = 0;
        discardHover = -1;
        cancelArmedSelection(false);
        dpadNavigationEnabled = host.isDpadNavigationEnabled();
        // Start D-pad users on the first actionable row. The tabs, input toggle,
        // and Close remain reachable by swiping Up without adding setup swipes.
        focus = dpadNavigationEnabled ? 1 : 0;
        closeFocused = false;
        inputToggleFocused = false;
        pointerActive = false;
        pointerHoverTab = -1;
        pointerHoverToken = -1;
        clearPickerHover();
        resetPickerClose();
        windowMenu = 0;
        loadListPositions();
        ai3dStates.clear();
        threeDDisplay = -1;
        boolean unknownSelection = selectionShown() && !selectionEnabled();
        statusMessage = unknownSelection ? "Display Mode Selection unavailable" : pageStatus();
        statusColor = unknownSelection ? WARNING : SUCCESS;
        visible = true;
        refreshAi3d(new ArrayList<>(windows));
        Log.i(TAG, "Window & Display opened: display=" + capabilities.compactName()
                + " signal=" + capabilities.liveModeLabel()
                + " vendorXr=" + actual.advanced3dSupported
                + " controls=" + (usesHdmiOutputControls() ? "HDMI" : "0DoF/3DoF"));
        boolean shown = render();
        scheduleSettingsPoll();
        return shown;
    }

    void hide() {
        hide(false);
    }

    void hideForModeApply() {
        hide(true);
    }

    void cancelPendingModeApply() {
        pendingModeApply = null;
        applyGeneration++;
        main.removeCallbacks(verifyModeApplyAction);
    }

    private void hide(boolean preserveModeApply) {
        resolutionPopupOpen = false;
        if (distancePreviewed && WindowSceneControl.valid(openingWindowDistance))
            host.previewWindowDistance(openingWindowDistance);
        distancePreviewed = false;
        distanceTracking = false;
        distancePendingPreview = false;
        distanceMenu = 0;
        pointerHoverMenuIndex = -1;
        windowMenu = 0;
        ai3dGeneration++;
        ai3dBusyKey = Integer.MIN_VALUE;
        ai3dStates.clear();
        threeDDisplay = -1;
        nativePointerView = null;
        visible = false;
        main.removeCallbacks(clearInputNotice);
        inputNotice = null;
        discardConfirmation = false;
        discardHover = -1;
        pollGeneration++;
        pollInFlight = false;
        lastCapabilityMode = null;
        applying = false;
        cancelArmedSelection(false);
        if (!preserveModeApply) cancelPendingModeApply();
        main.removeCallbacks(pollSettingsAction);
        pendingCapabilities = null;
        PodWindowHost.releaseBitmapLayer(layer);
        draftResolutionSource = null;
        layer = null;
        layerDisplayId = Display.INVALID_DISPLAY;
        panelDisplayId = Display.INVALID_DISPLAY;
        actionDisplayId = Display.INVALID_DISPLAY;
        clearPendingPanelTarget();
        targetPickerOpen = false;
        resetPickerClose();
        releasePickerIcons();
        if (targetIcon != null && !targetIcon.isRecycled()) targetIcon.recycle();
        targetIcon = null;
        targetIconPackage = null;
        releasePanelFrame();
    }

    void destroy() {
        hide();
        applyExecutor.shutdownNow();
        ai3dExecutor.shutdownNow();
        if (fontAtlas != null && !fontAtlas.isRecycled()) fontAtlas.recycle();
    }

    void navigate(int direction) {
        if (!visible || applying || draft == null) return;
        if (resolutionPopupOpen) {
            pointerActive = false;
            cancelArmedSelection(false);
            if (direction == RawPodInputController.MENU_UP) scrollResolutions(-1);
            else if (direction == RawPodInputController.MENU_DOWN) scrollResolutions(1);
            else if (direction == RawPodInputController.MENU_LEFT) closeResolutionPopup();
            render();
            return;
        }
        if (discardConfirmation) {
            cancelArmedSelection(false);
            pointerActive = false;
            discardHover = -1;
            discardFocus = direction == RawPodInputController.MENU_RIGHT
                    || direction == RawPodInputController.MENU_DOWN ? 1 : 0;
            host.onHaptic(HapticEngine.TICK);
            render();
            return;
        }
        pointerActive = false;
        pointerHoverTab = -1;
        pointerHoverToken = -1;
        clearPickerHover();
        cancelArmedSelection(true);
        boolean stripLink = page == PAGE_SYSTEM && hasResolutionLink();
        if (stripLink && focus == RESOLUTIONS_FOCUS) {
            if (direction != RawPodInputController.MENU_UP && direction != RawPodInputController.MENU_DOWN) return;
            focus = -1;
            closeFocused = direction == RawPodInputController.MENU_UP;
            inputToggleFocused = direction == RawPodInputController.MENU_DOWN;
            host.onHaptic(HapticEngine.TICK);
            render();
            return;
        }
        if (closeFocused) {
            if (direction == RawPodInputController.MENU_DOWN) {
                closeFocused = false;
                inputToggleFocused = !stripLink;
                focus = stripLink ? RESOLUTIONS_FOCUS : -1;
                host.onHaptic(HapticEngine.TICK);
                render();
            } else if (direction == RawPodInputController.MENU_LEFT) {
                closeFocused = false;
                openToolkitFocused = true;
                host.onHaptic(HapticEngine.TICK);
                render();
            }
            return;
        }
        if (inputToggleFocused) {
            if (direction == RawPodInputController.MENU_UP) {
                inputToggleFocused = false;
                closeFocused = !stripLink;
                focus = stripLink ? RESOLUTIONS_FOCUS : -1;
                host.onHaptic(HapticEngine.TICK);
                render();
            } else if (direction == RawPodInputController.MENU_DOWN) {
                inputToggleFocused = false;
                focus = 0;
                host.onHaptic(HapticEngine.TICK);
                render();
            }
            return;
        }
        // The link sits in the title row, left of the close X.
        if (openToolkitFocused) {
            if (direction == RawPodInputController.MENU_RIGHT
                    || direction == RawPodInputController.MENU_DOWN) {
                openToolkitFocused = false;
                closeFocused = direction == RawPodInputController.MENU_RIGHT;
                boolean moveToStrip = stripLink && direction == RawPodInputController.MENU_DOWN;
                inputToggleFocused = direction == RawPodInputController.MENU_DOWN && !moveToStrip;
                focus = moveToStrip ? RESOLUTIONS_FOCUS : -1;
                host.onHaptic(HapticEngine.TICK); render();
            }
            return;
        }
        if (appsFocused) {
            if (direction == RawPodInputController.MENU_LEFT) return;
            appsFocused = false;
            focus = cancelFocus();
            if (direction == RawPodInputController.MENU_RIGHT) {
                host.onHaptic(HapticEngine.TICK);
                render();
                return;
            }
            // Up or down continue from Cancel's place in the page order.
        }
        if (focus == cancelFocus() && direction == RawPodInputController.MENU_LEFT
                && distanceMenu == 0 && windowMenu == 0 && !targetPickerOpen) {
            focus = -1;
            appsFocused = true;
            host.onHaptic(HapticEngine.TICK);
            render();
            return;
        }
        if (focus == 0 && direction == RawPodInputController.MENU_UP) {
            inputToggleFocused = true;
            focus = -1;
            host.onHaptic(HapticEngine.TICK);
            render();
            return;
        }
        if (distanceMenu != 0) {
            if (direction == RawPodInputController.MENU_UP
                    || direction == RawPodInputController.MENU_DOWN) {
                int count = distanceMenuLabels().length;
                int step = direction == RawPodInputController.MENU_DOWN ? 1 : -1;
                distanceMenuIndex = (distanceMenuIndex + step + count) % count;
            } else if (direction == RawPodInputController.MENU_LEFT) {
                distanceMenu = 0;
            } else {
                return;
            }
            host.onHaptic(HapticEngine.TICK);
            render();
            return;
        }
        if (windowMenu != 0 && !targetPickerOpen) {
            if (direction == RawPodInputController.MENU_UP || direction == RawPodInputController.MENU_DOWN) {
                int step = direction == RawPodInputController.MENU_DOWN ? 1 : -1;
                if (windowMenu == WINDOW_SHAPE_MENU) {
                    int count = shapeChoices(selectedWindow()).length;
                    windowShapeFocus = (windowShapeFocus + step + count) % count;
                } else {
                    int count = WindowPositionRules.ORDER.length;
                    positionMenuFocus = (positionMenuFocus + step + count) % count;
                }
            } else if (direction == RawPodInputController.MENU_LEFT) {
                closeWindowMenu();
            } else {
                return;
            }
            host.onHaptic(HapticEngine.TICK);
            render();
            return;
        }
        if (targetPickerOpen) {
            if (!navigateTargetPicker(direction)) return;
            host.onHaptic(HapticEngine.TICK);
            render();
            return;
        }
        if (focus == 0 && (direction == RawPodInputController.MENU_LEFT
                || direction == RawPodInputController.MENU_RIGHT)) {
            page = nextPage(page,
                    direction == RawPodInputController.MENU_RIGHT ? 1 : -1);
            focus = 0;
            statusMessage = pageStatus();
            statusColor = SUCCESS;
            host.onHaptic(HapticEngine.TICK);
            render();
            return;
        }
        if (page == PAGE_WINDOW) {
            navigateWindowPage(direction);
            return;
        }
        if (page == PAGE_SYSTEM) navigateSystemPage(direction);
        else navigateSecretPage(direction);
    }

    /**
     * The D-pad in the App windows list. Up and down go through the rows, then the buttons under them (Close all,
     * Apply; Whichever are shown) and back to the first row; left and right go along a row: its name, AI 3D (3D display
     * mode), its shape dropdown, its position (Multi-window), its Close.
     * Left from a row's name (or from the leftmost button) leaves the list. In the Position and shape menus up and down
     * pick a choice and left closes the menu. False: nothing changed.
     */
    private boolean navigateTargetPicker(int direction) {
        if (windows.isEmpty()) return false;
        boolean up = direction == RawPodInputController.MENU_UP;
        boolean down = direction == RawPodInputController.MENU_DOWN;
        boolean left = direction == RawPodInputController.MENU_LEFT;
        boolean right = direction == RawPodInputController.MENU_RIGHT;
        if (positionMenuWindow >= 0) {
            int count = WindowPositionRules.ORDER.length;
            if (up || down) positionMenuFocus = (positionMenuFocus + (down ? 1 : -1) + count) % count;
            else if (left) positionMenuWindow = -1;
            else return false;
            return true;
        }
        if (shapeMenuWindow >= 0) {
            int count = shapeChoices(windows.get(Math.min(shapeMenuWindow, windows.size() - 1))).length;
            if (up || down) shapeMenuFocus = (shapeMenuFocus + (down ? 1 : -1) + count) % count;
            else if (left) shapeMenuWindow = -1;
            else return false;
            return true;
        }
        boolean closeAll = closeAllShown();
        boolean apply = applyShown();  // Apply is there only while a shape waits
        if (closeAllFocused || applyShapesFocused) {
            if (up || down) {
                closeAllFocused = false;
                applyShapesFocused = false;
                pickerIndex = up ? windows.size() - 1 : 0;
                pickerCloseFocused = false;
                pickerColumn = LIST_NAME;
            } else if (right && closeAllFocused && apply) {
                closeAllFocused = false;
                applyShapesFocused = true;
            } else if (left && applyShapesFocused && closeAll) {
                applyShapesFocused = false;
                closeAllFocused = true;
            } else if (left) {
                closeTargetPicker();
            } else {
                return false;
            }
            return true;
        }
        if (up || down) {
            boolean leave = up ? pickerIndex == 0 : pickerIndex >= windows.size() - 1;
            if (leave && !closeAll && !apply) return false;  // No buttons under the rows
            if (leave) {
                pickerCloseFocused = false;
                closeAllFocused = closeAll;
                applyShapesFocused = !closeAll;
            } else {
                pickerIndex += up ? -1 : 1;
            }
            return true;
        }
        int[] columns = pickerColumns();
        int at = 0;
        for (int i = 0; i < columns.length; i++) if (columns[i] == validPickerColumn(pickerColumn)) at = i;
        if (right) {
            if (pickerCloseFocused) return false;
            if (at == columns.length - 1) pickerCloseFocused = true;
            else pickerColumn = columns[at + 1];
            return true;
        }
        if (left) {
            if (pickerCloseFocused) { pickerCloseFocused = false; pickerColumn = columns[columns.length - 1]; }
            else if (at > 0) pickerColumn = columns[at - 1];
            else closeTargetPicker();
            return true;
        }
        return false;
    }

    /** A row's D-pad stops in order: name, AI 3D (3D display mode), shape, position (Multi-window). */
    private int[] pickerColumns() {
        if (!isMultiWindowMode()) return new int[]{LIST_NAME};
        boolean ai3d = ai3dShown(), position = isMultiWindowMode();
        if (ai3d && position) return new int[]{LIST_NAME, LIST_AI3D, LIST_SHAPE, LIST_POSITION};
        if (ai3d) return new int[]{LIST_NAME, LIST_AI3D, LIST_SHAPE};
        if (position) return new int[]{LIST_NAME, LIST_SHAPE, LIST_POSITION};
        return new int[]{LIST_NAME, LIST_SHAPE};
    }

    /** A column that has gone (AI 3D or the Position box hidden) becomes the shape dropdown. */
    private int validPickerColumn(int column) {
        for (int candidate : pickerColumns()) if (candidate == column) return column;
        return isMultiWindowMode() ? LIST_SHAPE : LIST_NAME;
    }

    private void navigateWindowPage(int direction) {
        boolean changed = false;
        if (direction == RawPodInputController.MENU_UP
                || direction == RawPodInputController.MENU_DOWN) {
            // The bar's buttons (AI 3D, shape, position, close) share one stop, entered on the shape; left and right
            // move along it. "App windows ›" above it is a stop of its own.
            int[] order = {0, 1, 2, 3, RESET_FOCUS, RULE_MENU, TIMING_MENU, 4, 5};
            int current = focus == AI3D_FOCUS || focus == POSITION_FOCUS || focus == WINDOW_CLOSE_FOCUS ? 2 : focus;
            int position = 0;
            for (int i = 0; i < order.length; i++) {
                if (order[i] == current) { position = i; break; }
            }
            int delta = direction == RawPodInputController.MENU_UP ? -1 : 1;
            int next = focus;
            do {
                position = (position + delta + order.length) % order.length;
                next = order[position];
            } while ((next == 1 && !hasWindowSelector())
                    || (next == 2 && selectedWindow() == null)
                    || (next == 3 && !distanceEditable())
                    || (next == RESET_FOCUS && !resetAvailable())
                    || (next == RULE_MENU && !ruleDropdownShown())
                    || (next == TIMING_MENU && !timingDropdownShown()));
            changed = next != focus;
            focus = next;
        } else if (focus == 4 || focus == 5) {
            int next = direction == RawPodInputController.MENU_RIGHT ? 5 : 4;
            changed = next != focus;
            focus = next;
        } else if ((focus == RULE_MENU || focus == TIMING_MENU) && timingDropdownShown()
                && (direction == RawPodInputController.MENU_LEFT
                || direction == RawPodInputController.MENU_RIGHT)) {
            int next = direction == RawPodInputController.MENU_RIGHT ? TIMING_MENU : RULE_MENU;
            changed = next != focus;
            focus = next;
        } else if (focus == 3 && WindowSceneControl.valid(draftWindowDistance)
                && (direction == RawPodInputController.MENU_LEFT
                || direction == RawPodInputController.MENU_RIGHT)) {
            float step = direction == RawPodInputController.MENU_RIGHT ? .1f : -.1f;
            updateWindowDistance(WindowSceneControl.step(draftWindowDistance + step), true);
            return;
        } else if (focus == 1 && hasWindowSelector()
                && (direction == RawPodInputController.MENU_LEFT
                || direction == RawPodInputController.MENU_RIGHT)) {
            int delta = direction == RawPodInputController.MENU_RIGHT ? 1 : -1;
            selectWindow((selectedWindowIndex + delta + windows.size()) % windows.size(), true);
            changed = true;
        } else if ((focus == 2 || focus == AI3D_FOCUS || focus == POSITION_FOCUS || focus == WINDOW_CLOSE_FOCUS)
                && (direction == RawPodInputController.MENU_LEFT
                || direction == RawPodInputController.MENU_RIGHT)) {
            int[] stops = windowRowStops();
            int at = 0;
            for (int i = 0; i < stops.length; i++) if (stops[i] == focus) at = i;
            int next = stops[Math.max(0, Math.min(stops.length - 1,
                    at + (direction == RawPodInputController.MENU_RIGHT ? 1 : -1)))];
            if (next != focus) {
                focus = next;
                host.onHaptic(HapticEngine.TICK);
                render();
            }
            return;
        }
        if (changed) {
            if (!selectedWindowSupportsAnyLayout()) {
                statusMessage = "Window controls locked for this app";
                statusColor = SECONDARY;
            } else {
                statusMessage = isWindowDirty() ? "Window shape ready to apply"
                        : "Current window shape";
                statusColor = isWindowDirty() ? PENDING : SUCCESS;
            }
            host.onHaptic(HapticEngine.TICK);
            render();
        }
    }

    private void navigateSystemPage(int direction) {
        if (selectionEnabled()) {
            boolean up = direction == RawPodInputController.MENU_UP;
            boolean down = direction == RawPodInputController.MENU_DOWN;
            if (focus == XR_FOCUS || down && focus == 3 || up && (focus == 4 || focus == 5)) {
                if (!up && !down) return;
                focus = focus == XR_FOCUS ? (up ? 3 : 5) : XR_FOCUS;
                host.onHaptic(HapticEngine.TICK);
                render();
                return;
            }
        }
        boolean changed = false;
        if (direction == RawPodInputController.MENU_UP) {
            int next = focus - 1;
            if (next < 0) next = 5;
            changed = next != focus;
            focus = next;
        } else if (direction == RawPodInputController.MENU_DOWN) {
            int next = focus + 1;
            if (next > 5) next = 0;
            changed = next != focus;
            focus = next;
        } else if (focus >= 4) {
            int next = direction == RawPodInputController.MENU_RIGHT ? 5 : 4;
            changed = next != focus;
            focus = next;
        } else if (focus >= 1 && (direction == RawPodInputController.MENU_LEFT
                || direction == RawPodInputController.MENU_RIGHT)) {
            // Left picks the row's left choice and right its right one (it flipped either way).
            if (!chooseSystemSide(focus - 1, direction == RawPodInputController.MENU_RIGHT)) return;
            changed = true;
        }
        if (changed) {
            statusMessage = isDirty() ? "System changes ready to apply"
                    : "Live INAIR system state";
            statusColor = isDirty() ? PENDING : SUCCESS;
            host.onHaptic(HapticEngine.TICK);
            render();
        }
    }

    private void navigateSecretPage(int direction) {
        boolean changed = false;
        if (direction == RawPodInputController.MENU_UP) {
            int next = nextSecretFocus(focus, -1);
            changed = next != focus;
            focus = next;
        } else if (direction == RawPodInputController.MENU_DOWN) {
            int next = nextSecretFocus(focus, 1);
            changed = next != focus;
            focus = next;
        } else if (focus >= 3) {
            int next = direction == RawPodInputController.MENU_RIGHT ? 4 : 3;
            changed = next != focus;
            focus = next;
        } else if (focus >= 1 && (direction == RawPodInputController.MENU_LEFT
                || direction == RawPodInputController.MENU_RIGHT)) {
            int step = direction == RawPodInputController.MENU_RIGHT ? 1 : -1;
            int choice = HiddenModeChoices.next(secretChoices(), secretIndex(draft.resolution), step);
            if (choice < 0) return;
            if (!setSecretChoice(focus == 2, choice)) return;
            changed = true;
        }
        if (changed) {
            statusMessage = isDirty() ? "Hidden mode ready to apply"
                    : "Live hidden display mode";
            statusColor = isDirty() ? PENDING : SUCCESS;
            host.onHaptic(HapticEngine.TICK);
            render();
        }
    }

    void select() {
        if (!visible || applying || draft == null) return;
        pointerActive = false;
        pointerHoverTab = -1;
        pointerHoverToken = -1;
        clearPickerHover();
        if (dpadNavigationEnabled && !confirmDpadSelection()) return;
        if (resolutionPopupOpen) { closeResolutionPopup(); return; }
        if (page == PAGE_SYSTEM && focus == RESOLUTIONS_FOCUS && hasResolutionLink()) {
            openResolutionPopup();
            return;
        }
        if (discardConfirmation) {
            finishOutsideDismiss(discardFocus == 1);
            return;
        }
        if (openToolkitFocused) { requestOpenToolkit(); return; }
        if (appsFocused) { requestOpenAppDrawer(); return; }
        if (closeFocused) {
            host.onHaptic(HapticEngine.ACTION);
            host.onDismissRequested(DismissReason.CANCEL);
            return;
        }
        if (inputToggleFocused) {
            host.onHaptic(HapticEngine.ACTION);
            host.onDpadNavigationRequested(!dpadNavigationEnabled);
            return;
        }
        if (distanceMenu != 0) {
            chooseDistanceMenu(distanceMenuIndex);
            return;
        }
        if (windowMenu != 0 && !targetPickerOpen) {
            if (windowMenu == WINDOW_SHAPE_MENU) {
                int[] choices = shapeChoices(selectedWindow());
                chooseWindowShape(choices[Math.max(0, Math.min(windowShapeFocus, choices.length - 1))]);
            } else {
                chooseWindowPosition(selectedWindowIndex,
                        WindowPositionRules.ORDER[Math.max(0, Math.min(positionMenuFocus, 2))]);
            }
            return;
        }
        if (targetPickerOpen) {
            if (positionMenuWindow >= 0) {
                chooseWindowPosition(positionMenuWindow,
                        WindowPositionRules.ORDER[Math.max(0, Math.min(positionMenuFocus, 2))]);
                return;
            }
            if (shapeMenuWindow >= 0) {
                int[] choices = shapeChoices(windows.get(Math.min(shapeMenuWindow, windows.size() - 1)));
                chooseListShape(shapeMenuWindow, choices[Math.max(0, Math.min(shapeMenuFocus, choices.length - 1))]);
                return;
            }
            if (closeAllFocused) { activateCloseAll(dpadNavigationEnabled); return; }
            if (applyShapesFocused) { applyPendingShapes(); return; }
            if (pickerCloseFocused) { requestCloseWindow(pickerIndex); return; }
            int column = validPickerColumn(pickerColumn);
            if (column == LIST_POSITION) { openPositionMenu(pickerIndex); return; }
            if (column == LIST_SHAPE) { openShapeMenu(pickerIndex); return; }
            if (column == LIST_AI3D) {
                if (pickerIndex >= 0 && pickerIndex < windows.size()) toggleAi3d(windows.get(pickerIndex));
                return;
            }
            selectWindow(pickerIndex, true);
            closeTargetPicker();
            host.onHaptic(HapticEngine.ACTION);
            render();
            return;
        }
        if (focus == 0) {
            page = nextPage(page, 1);
            statusMessage = pageStatus();
            statusColor = SUCCESS;
            host.onHaptic(HapticEngine.ACTION);
            render();
            return;
        }
        if (page == PAGE_WINDOW) {
            selectWindowPage();
            return;
        }
        if (page == PAGE_SECRET) {
            selectSecretPage();
            return;
        }
        if (focus == XR_FOCUS) {
            toggleSelection();
        } else if (focus >= 1 && focus <= 3) {
            // left/right already picked the choice; OK confirms it and goes to Apply instead of
            // flipping it again (a 3DoF chosen with right turned back into 0DoF), as the Window page already does.
            focus = 5;
            statusMessage = isDirty() ? "Selected - tap Apply changes" : "Current setting selected - tap Done";
            statusColor = isDirty() ? PENDING : SUCCESS;
            host.onHaptic(HapticEngine.ACTION);
            render();
        } else if (focus == 4) {
            host.onHaptic(HapticEngine.ACTION);
            host.onDismissRequested(DismissReason.CANCEL);
        } else if (!isDirty()) {
            host.onHaptic(HapticEngine.ACTION);
            host.onDismissRequested(DismissReason.DONE);
        } else {
            applyDraft();
        }
    }

    private void selectSecretPage() {
        if (focus >= 1 && focus <= 2) {
            boolean mode3d = focus == 2;
            int choice = HiddenModeChoices.selected(secretChoices(), secretIndex(draft.resolution));
            if (choice < 0) return;
            if (!setSecretChoice(mode3d, choice)) return;
            statusMessage = isDirty() ? "Hidden mode ready to apply"
                    : "Live hidden display mode";
            statusColor = isDirty() ? PENDING : SUCCESS;
            host.onHaptic(HapticEngine.ACTION);
            render();
        } else if (focus == 3) {
            host.onHaptic(HapticEngine.ACTION);
            host.onDismissRequested(DismissReason.CANCEL);
        } else if (!isDirty()) {
            host.onHaptic(HapticEngine.ACTION);
            host.onDismissRequested(DismissReason.DONE);
        } else {
            applyDraft();
        }
    }

    private boolean setSecretChoice(boolean mode3d, boolean dual) {
        return setSecretChoice(mode3d, dual ? 1 : 0);
    }

    static int secretIndex(String resolution) {
        return RESOLUTION_4K.equals(resolution) ? 2 : RESOLUTION_DUAL.equals(resolution) ? 1 : 0;
    }
    static String secretResolution(int choice) {
        return choice == 2 ? RESOLUTION_4K : choice == 1 ? RESOLUTION_DUAL : RESOLUTION_1080;
    }
    static int[] secretChoices(boolean xr) {
        return HiddenModeChoices.choices(true, true, xr, true, true);
    }
    static int secretChoiceAt(boolean xr, float fraction) {
        return HiddenModeChoices.at(secretChoices(xr), fraction);
    }
    static int nextSecretChoice(boolean xr, int current, int step) {
        return HiddenModeChoices.next(secretChoices(xr), current, step);
    }
    private int[] secretChoices() {
        // INAIR can switch recognized glasses to stereo even when Android only lists their
        // current mono timing. A product-name match alone identifies the row, not its timings.
        boolean wideSupported = capabilities.xrCapable
                ? capabilities.vendorReportsXr || capabilities.supports(3840, 1080, 60)
                : capabilities.supports(3840, 2160, 30);
        return HiddenModeChoices.choices(capabilities.connected, capabilities.xrClassificationKnown,
                capabilities.xrCapable, capabilities.vendorReportsXr || capabilities.supports(1920, 1080, 60),
                wideSupported);
    }
    /** The row keeps both slots once the output type is known. D-pad and Apply use supported choices. */
    private int[] visibleSecretChoices() {
        return capabilities.xrClassificationKnown ? secretChoices(capabilities.xrCapable) : new int[0];
    }
    private boolean setSecretChoice(boolean mode3d, int choice) {
        if (!supportsSecretChoice(mode3d, choice)) {
            statusMessage = secretResolution(choice).replace('x', ' ')
                    + " not reported by " + capabilities.compactName();
            statusColor = WARNING;
            host.onHaptic(HapticEngine.ACTION);
            render();
            return false;
        }
        draft.is3d = mode3d;
        draft.resolution = secretResolution(choice);
        draftResolutionSource = null; // Explicit Hidden profile replaces the derived repair.
        if (usesHdmiOutputControls()) draft.dof = 0;
        return true;
    }

    private void selectWindowPage() {
        if (focus == 1 && hasWindowSelector()) {
            openTargetPicker();
        } else if (focus == 2) {
            openWindowShapeMenu();
        } else if (focus == AI3D_FOCUS) {
            toggleAi3d(selectedWindow());
        } else if (focus == POSITION_FOCUS) {
            openWindowPositionMenu();
        } else if (focus == WINDOW_CLOSE_FOCUS) {
            tapCloseTarget();  // With the D-pad, its double tap on OK is the confirmation.
        } else if (focus == 3) {
            statusMessage = "Swipe left or right to change distance";
            statusColor = SECONDARY;
            render();
        } else if (focus == RESET_FOCUS) {
            resetDistance();
        } else if (focus == RULE_MENU || focus == TIMING_MENU) {
            openDistanceMenu(focus);
        } else if (focus == 4) {
            host.onHaptic(HapticEngine.ACTION);
            host.onDismissRequested(DismissReason.CANCEL);
        } else if (focus == 5 && !windowPageChanges()) {
            host.onHaptic(HapticEngine.ACTION);
            host.onDismissRequested(DismissReason.DONE);
        } else if (focus == 5) {
            applyWindowPageChanges();
        }
    }

    /** Something on the Window tab waits for its Apply: the shape, the bar's position or AI 3D, the distance. */
    private boolean windowPageChanges() {
        return isWindowDirty() || barPending() || isDistanceDirty() || isRuleDirty();
    }

    // ---- The Target window bar: the window's name and its own controls, as an App windows row has them -----------
    // AI 3D (3D display mode), shape, position (Multi-window) and close; the bar itself does nothing, so it never
    // lights up and takes no D-pad stop. "App windows ›" on the label line above opens the list (2 or more windows).

    private static final float WINDOW_POSITION_WIDTH = 227f, WINDOW_BAR_GAP = 10f, WINDOW_BAR_INSET = 8f;
    /** The bar's close X (a stop after position): one tap closes, as in the App windows list. */
    private static final int WINDOW_CLOSE_FOCUS = 11;

    /** The bar's stops, left to right, for the D-pad. */
    private int[] windowRowStops() {
        WindowTarget target = selectedWindow();
        if (target == null) return new int[]{2};
        List<Integer> stops = new ArrayList<>();
        if (ai3dShown()) stops.add(AI3D_FOCUS);
        stops.add(2);
        if (isMultiWindowMode()) stops.add(POSITION_FOCUS);
        stops.add(WINDOW_CLOSE_FOCUS);
        int[] out = new int[stops.size()];
        for (int i = 0; i < out.length; i++) out[i] = stops.get(i);
        return out;
    }

    private static RectF windowBarRect(float contentLeft, float contentRight, float top, float scale) {
        return new RectF(contentLeft, top + PopupControlLayout.WINDOW_SELECTOR_TOP * scale,
                contentRight, top + PopupControlLayout.WINDOW_SELECTOR_BOTTOM * scale);
    }

    /**
     * {AI 3D or null, shape, position or null, close} inside the bar, from its right end: close,
     * position (Multi-window), shape (the list's icon pill in Multi-window; with its name in
     * Single-window, which has the room), AI 3D (3D display mode). All null without a window.
     */
    private RectF[] windowRowRects(float contentLeft, float contentRight, float top, float scale) {
        WindowTarget target = selectedWindow();
        if (target == null) return new RectF[]{null, null, null, null};
        RectF bar = windowBarRect(contentLeft, contentRight, top, scale);
        float cy = bar.centerY(), half = 19f * scale, gap = WINDOW_BAR_GAP * scale;
        float right = bar.right - WINDOW_BAR_INSET * scale;
        RectF close = new RectF(right - LIST_CLOSE_WIDTH * scale, cy - half, right, cy + half);
        right = close.left - gap;
        RectF position = null, shape;
        if (isMultiWindowMode()) {
            position = new RectF(right - WINDOW_POSITION_WIDTH * scale, cy - half, right, cy + half);
            right = position.left - gap;
            shape = new RectF(right - LIST_SHAPE_WIDTH * scale, cy - half, right, cy + half);
        } else {
            shape = new RectF(right - singleShapeWidth(target) * scale, cy - half, right, cy + half);
        }
        RectF ai3d = null;
        if (ai3dShown()) {
            float r = shape.left - LIST_CONTROL_GAP * scale;
            ai3d = new RectF(r - LIST_AI3D_WIDTH * scale, cy - half, r, cy + half);
        }
        return new RectF[]{ai3d, shape, position, close};
    }

    /** Single-window's shape dropdown: wide enough for its icon, its longest shape name and its chevron. */
    private float singleShapeWidth(WindowTarget target) {
        float widest = 0f;
        for (int layout : shapeChoices(target)) {
            widest = Math.max(widest, measureTextWidth(windowLayoutName(target, layout), WINDOW_SHAPE_NAME, true));
        }
        return Math.max(150f, 42f + widest + 34f);
    }

    private static final float WINDOW_SHAPE_NAME = 15.5f;

    /** "App windows ›" at the right end of the Target window line (like Reset), as wide as its pill. */
    private RectF appWindowsLinkRect(float contentRight, float top, float scale) {
        float size = 16f * scale, word = measureTextWidth(appWindowsLinkLabel(), size, true);
        float tail = 14f * scale, x = contentRight - 5f * scale - tail - word;
        float baseline = top + PopupControlLayout.WINDOW_TARGET_LABEL * scale;
        return new RectF(x - 10f * scale, baseline - 25f * scale, x + word + tail + 10f * scale, baseline + 9f * scale);
    }

    static final String APP_WINDOWS_LINK = "App windows";
    private int countedWindows = -1;
    private String countedLink;

    private String appWindowsLinkLabel() {
        int count = windows.size();
        if (count != countedWindows) {
            countedWindows = count;
            countedLink = APP_WINDOWS_LINK + " (" + count + ")";
        }
        return countedLink;
    }

    /** Everything under the bar sits this much higher than the layout's positions (in layout units). */
    private float windowShift() {
        return isMultiWindowMode() && selectedWindow() != null
                ? PopupControlLayout.WINDOW_SHIFT_WORDS : PopupControlLayout.WINDOW_SHIFT_BARE;
    }

    /** The shape menu hangs from the dropdown's chevron end (6 units in, where its pointer meets the chevron). */
    private static RectF windowShapeMenuAnchor(RectF dropdown, float scale) {
        return new RectF(dropdown.left, dropdown.top, dropdown.right - 6f * scale, dropdown.bottom);
    }

    private void openWindowShapeMenu() {
        WindowTarget target = selectedWindow();
        if (target == null || !shapeChangeable(target)) {
            showFixedWindowStatus();
            return;
        }
        int[] choices = shapeChoices(target);
        windowShapeFocus = 0;
        for (int i = 0; i < choices.length; i++) if (choices[i] == draftWindowLayout) windowShapeFocus = i;
        windowMenu = WINDOW_SHAPE_MENU;
        pointerHoverShapeItem = -1;
        focus = 2;
        host.onHaptic(HapticEngine.ACTION);
        render();
    }

    /** A shape from the Window tab's menu waits for Apply layout; the D-pad then goes to Apply, as OK did before. */
    private void chooseWindowShape(int layout) {
        windowMenu = 0;
        pointerHoverShapeItem = -1;
        if (!selectedWindowSupportsLayout(layout)) {
            showFixedWindowStatus();
            return;
        }
        draftWindowLayout = layout;
        if (!pointerActive && isWindowDirty()) {
            focus = 5;
            statusMessage = barPending() ? "Layout selected - tap Apply changes" : "Layout selected - tap Apply Layout";
        } else {
            focus = 2;
            statusMessage = isWindowDirty() ? "Window shape ready to apply" : "Current window shape";
        }
        statusColor = isWindowDirty() ? PENDING : SUCCESS;
        host.onHaptic(HapticEngine.ACTION);
        render();
    }

    /**
     * The Window tab's position menu: the list's Set position menu for the Target window; a choice waits for Apply
     * changes. It opens on the waiting choice, else on the known one.
     */
    private void openWindowPositionMenu() {
        WindowTarget target = selectedWindow();
        if (target == null || !isMultiWindowMode() || movingWindow || applying || applyingShapes) return;
        int known = pendingPosition(target) >= 0 ? pendingPosition(target)
                : pinnedNow(target) ? WindowPositionRules.TOP_CENTER : listPosition(target);
        positionMenuFocus = 0;
        for (int i = 0; i < WindowPositionRules.ORDER.length; i++) {
            if (WindowPositionRules.ORDER[i] == known) positionMenuFocus = i;
        }
        positionMenuWindow = selectedWindowIndex;
        pointerHoverPositionItem = -1;
        windowMenu = WINDOW_POSITION_MENU;
        focus = POSITION_FOCUS;
        host.onHaptic(HapticEngine.ACTION);
        render();
    }

    private void closeWindowMenu() {
        windowMenu = 0;
        positionMenuWindow = -1;
        pointerHoverPositionItem = -1;
        pointerHoverShapeItem = -1;
    }

    /** While a Window tab menu is open it takes the pointer: a tap outside it only closes the menu. */
    private void handleWindowMenuPointer(float x, float y, boolean click, float left, float right, float top,
            float scale) {
        WindowTarget target = selectedWindow();
        RectF[] row = windowRowRects(left, right, top, scale);
        if (target == null || row[1] == null || (windowMenu == WINDOW_POSITION_MENU && row[2] == null)) {
            closeWindowMenu();
            render();
            return;
        }
        RectF menu;
        int item = -1;
        if (windowMenu == WINDOW_SHAPE_MENU) {
            int[] choices = shapeChoices(target);
            RectF anchor = windowShapeMenuAnchor(row[1], scale);
            menu = shapeMenuRect(anchor, choices.length, LIST_SHAPE_MENU_WIDTH, top, scale);
            for (int i = 0; i < choices.length && menu.contains(x, y); i++) {
                if (shapeMenuItem(menu, i, scale).contains(x, y)) { item = i; break; }
            }
            if (pointerHoverShapeItem != item) { pointerHoverShapeItem = item; render(); }
            if (click && item >= 0) { chooseWindowShape(choices[item]); return; }
        } else {
            menu = positionMenuRect(new RectF(left, top, right, top), row[2], top, scale);
            for (int i = 0; i < WindowPositionRules.ORDER.length && menu.contains(x, y); i++) {
                if (positionMenuItem(menu, i, scale).contains(x, y)) { item = i; break; }
            }
            if (pointerHoverPositionItem != item) { pointerHoverPositionItem = item; render(); }
            if (click && item >= 0) { chooseWindowPosition(selectedWindowIndex, WindowPositionRules.ORDER[item]); return; }
        }
        if (click && !menu.contains(x, y)) {
            closeWindowMenu();
            host.onHaptic(HapticEngine.TICK);
            render();
        }
    }

    /**
     * The bar's shape button: the shape's icon and a cyan chevron (Multi-window, the list's pill), or icon, name and
     * chevron (Single-window). Green while it shows the window's shape now, blue while another shape waits for Apply
     * or its menu is open; without a chevron when the window's shape can't change.
     */
    private void drawWindowShapeButton(Canvas canvas, Paint paint, RectF button, WindowTarget target, boolean named,
            boolean open, boolean active, float scale) {
        float radius = 10f * scale;
        int now = actualWindowLayout, picked = draftWindowLayout;
        boolean pending = picked != now;
        boolean changeable = shapeChangeable(target);
        if (open || pending) {
            fillRound(canvas, paint, button, Color.argb(60, 102, 166, 255), radius);
            strokeRound(canvas, paint, button, PENDING, radius, 1.5f * scale);
        } else {
            fillRound(canvas, paint, button, active && pointerActive && changeable ? Color.argb(80, 78, 205, 139)
                    : Color.argb(46, 78, 205, 139), radius);
            strokeRound(canvas, paint, button, SUCCESS, radius, 1.5f * scale);
        }
        if (active && !pointerActive) strokeRound(canvas, paint, button, BLUE_BRIGHT, radius, 2.5f * scale);
        int layout = pending ? picked : now;
        int ink = pending ? PENDING : SUCCESS;
        if (named) {
            drawShapeIcon(canvas, paint, layout, button.left + 22f * scale, button.centerY(), LIST_SHAPE_ICON, ink, scale);
            float nx = button.left + 42f * scale, end = button.right - (changeable ? 32f : 12f) * scale;
            drawText(canvas, paint, fitLabel(windowLayoutName(target, layout), end - nx, WINDOW_SHAPE_NAME * scale), nx,
                    button.centerY() + 6f * scale, WINDOW_SHAPE_NAME * scale, TEXT, Paint.Align.LEFT, true);
        } else {
            drawShapeIcon(canvas, paint, layout, changeable ? button.left + 22f * scale : button.centerX(),
                    button.centerY(), LIST_SHAPE_ICON, ink, scale);
        }
        if (changeable) drawChevron(canvas, paint, button.right - 16f * scale, button.centerY(), open,
                open || pending ? PENDING : LINK, scale);
    }

    /**
     * Multi-window: one line under the bar naming the shape the pill's icon stands for, and its size (the Position box
     * already says its value in words). INAIR Space's PC stream says "INAIR Space session layout".
     */
    private void drawWindowWords(Canvas canvas, Paint paint, WindowTarget target, float contentLeft, float top,
            float scale) {
        int now = actualWindowLayout, picked = draftWindowLayout;
        boolean pending = picked != now;
        int layout = pending ? picked : now;
        int[] size = shapeSize(layout);
        float y = top + PopupControlLayout.WINDOW_WORDS * scale, x = contentLeft + 5f * scale, s = 15f * scale;
        String label = target.ultraWideSupported ? "INAIR Space session layout" : "Window shape";
        drawText(canvas, paint, label, x, y, s, P_LABEL, Paint.Align.LEFT, true);
        x += measureTextWidth(label, s, true) + measureTextWidth("  ", s, false);
        String name = windowLayoutName(target, layout);
        drawText(canvas, paint, name, x, y, s, pending ? PENDING : SUCCESS, Paint.Align.LEFT, true);
        x += measureTextWidth(name + " ", s, true);
        drawText(canvas, paint, size[0] + " x " + size[1] + (pending ? " to apply" : ""), x, y, s, SECONDARY,
                Paint.Align.LEFT, false);
    }

    /** "App windows" and a right chevron in cyan, like Reset: a soft pill while hovered or focused (an outline too with the D-pad). */
    private void drawAppWindowsLink(Canvas canvas, Paint paint, float contentRight, float top, float scale) {
        boolean active = focus == 1 && (!pointerActive || pointerHoverToken == 263);
        RectF box = appWindowsLinkRect(contentRight, top, scale);
        if (active) {
            fillRound(canvas, paint, box, LINK_HOVER_FILL, 12f * scale);
            if (!pointerActive) strokeRound(canvas, paint, box, LINK, 12f * scale, 1.5f * scale);
        }
        int color = active ? LINK_ACTIVE : LINK;
        float size = 16f * scale, word = measureTextWidth(appWindowsLinkLabel(), size, true);
        float baseline = top + PopupControlLayout.WINDOW_TARGET_LABEL * scale;
        float x = box.left + 10f * scale;
        drawText(canvas, paint, appWindowsLinkLabel(), x, baseline, size, color, Paint.Align.LEFT, true);
        float cx = x + word + 8f * scale, cy = baseline - 6f * scale;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(2f * scale);
        paint.setColor(color);
        canvas.drawLine(cx, cy - 6f * scale, cx + 6f * scale, cy, paint);
        canvas.drawLine(cx + 6f * scale, cy, cx, cy + 6f * scale, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
    }

    private boolean isDistanceDirty() {
        return WindowSceneControl.valid(openingWindowDistance)
                && WindowSceneControl.valid(draftWindowDistance)
                && Math.abs(draftWindowDistance - openingWindowDistance) >= .049f;
    }

    private boolean isRuleDirty() {
        return ruleKnown && !temporaryDistance && (draftRuleApply != openingRuleApply
                || (draftRuleApply && draftRuleTiming != openingRuleTiming));
    }

    /** The slider moves the open windows. With Use preferred distance, Done also saves it; with
     *  Disabled it's a one-off: Done keeps it for the open windows and saves nothing. */
    private boolean distanceEditable() {
        return WindowSceneControl.valid(openingWindowDistance) && ruleKnown;
    }

    /** Reset puts the slider back to Toolkit's default, the value Settings' Reset uses. */
    private boolean resetAvailable() {
        return distanceEditable()
                && Math.abs(draftWindowDistance - WindowSceneControl.DEFAULT_DISTANCE) >= .049f;
    }

    private void resetDistance() {
        if (!resetAvailable()) return;
        host.onHaptic(HapticEngine.ACTION);
        updateWindowDistance(WindowSceneControl.DEFAULT_DISTANCE, true);
        // Reset is spent; a D-pad user carries on from the slider.
        if (!pointerActive) focus = 3;
        render();
    }

    /** "Reset" at the right end of the section title's row, as wide as its pill. */
    private RectF resetBounds(float contentLeft, float contentRight, float top, float scale) {
        float textRight = contentRight - 5f * scale;
        float width = measureTextWidth("Reset", RESET_LABEL * scale, true);
        float baseline = top + PopupControlLayout.WINDOW_SECTION_TITLE * scale;
        return new RectF(textRight - width - 10f * scale, baseline - 25f * scale,
                textRight + 10f * scale, baseline + 9f * scale);
    }

    private boolean ruleDropdownShown() {
        return WindowSceneControl.valid(openingWindowDistance);
    }

    private boolean timingDropdownShown() {
        return ruleDropdownShown() && ruleKnown && draftRuleApply && !temporaryDistance;
    }

    private int ruleChoice() {
        return temporaryDistance ? RULE_TEMPORARY : draftRuleApply ? RULE_PREFERRED : RULE_DISABLED;
    }

    private String[] distanceMenuLabels() {
        return distanceMenu == RULE_MENU ? RULE_LABELS : WindowSceneControl.TIMING_LABELS;
    }

    private void openDistanceMenu(int menu) {
        if (!ruleKnown) {
            statusMessage = "Distance settings unavailable - try again";
            statusColor = WARNING;
            host.onHaptic(HapticEngine.ACTION);
            render();
            return;
        }
        if (menu == TIMING_MENU && !timingDropdownShown()) return;
        distanceMenu = menu;
        distanceMenuIndex = menu == RULE_MENU ? ruleChoice() : draftRuleTiming;
        pointerHoverMenuIndex = -1;
        distanceTracking = false;
        host.onHaptic(HapticEngine.ACTION);
        render();
    }

    private void chooseDistanceMenu(int index) {
        int menu = distanceMenu;
        distanceMenu = 0;
        pointerHoverMenuIndex = -1;
        if (menu == RULE_MENU && index == RULE_TEMPORARY) {
            temporaryDistance = true;
            draftRuleApply = openingRuleApply;
            draftRuleTiming = openingRuleTiming;
            statusMessage = TEMPORARY_DISTANCE_HINT;
            statusColor = SECONDARY;
        } else if (menu == RULE_MENU) setRuleApply(index == RULE_PREFERRED);
        else if (menu == TIMING_MENU && WindowSceneControl.validTiming(index)) {
            draftRuleTiming = index;
            statusMessage = !isRuleDirty() && !isDistanceDirty() ? "Saved distance setting"
                    : index == WindowSceneControl.TIMING_FIRST_WINDOW
                    ? "Applies when the first app window opens"
                    : "Applies whenever an app window opens";
            statusColor = isRuleDirty() || isDistanceDirty() ? PENDING : SUCCESS;
        }
        focus = menu;
        host.onHaptic(HapticEngine.ACTION);
        render();
    }

    private void setRuleApply(boolean apply) {
        if (!ruleKnown) return;
        temporaryDistance = false;
        draftRuleApply = apply;
        if (!apply) {
            // Disabled hands the distance back to INAIR: undo any preview from this session.
            if (distancePreviewed && WindowSceneControl.valid(openingWindowDistance))
                host.previewWindowDistance(openingWindowDistance);
            distancePreviewed = false;
            distancePendingPreview = false;
            distanceTracking = false;
            draftWindowDistance = openingWindowDistance;
        }
        statusMessage = !isRuleDirty() && !isDistanceDirty() ? "Saved distance setting"
                : apply ? "Preferred distance on - Done saves"
                : "Distance off - Toolkit leaves it unchanged";
        statusColor = isRuleDirty() || isDistanceDirty() ? PENDING : SUCCESS;
    }

    private void updateWindowDistance(float value, boolean force) {
        if (!visible || applying || !distanceEditable()
                || !WindowSceneControl.valid(value)) return;
        long now = SystemClock.uptimeMillis();
        if (Math.abs(value - draftWindowDistance) < .049f
                && !(force && distancePendingPreview)) return;
        draftWindowDistance = value;
        if (force || now - lastDistancePreviewAt >= 60L) {
            if (!host.previewWindowDistance(value)) {
                statusMessage = "Window distance unavailable";
                statusColor = WARNING;
                draftWindowDistance = openingWindowDistance;
                distancePendingPreview = false;
                render();
                return;
            }
            lastDistancePreviewAt = now;
            distancePreviewed = true;
            distancePendingPreview = false;
        } else distancePendingPreview = true;
        statusMessage = temporaryDistance ? TEMPORARY_DISTANCE_HINT
                : draftRuleApply ? "Distance preview - Done saves, Cancel restores"
                : "Distance preview - Done keeps it, not saved";
        statusColor = temporaryDistance ? SECONDARY : WARNING;
        render();
    }

    private void applyWindowPageChanges() {
        if (applying || applyingShapes || movingWindow) {
            host.onHaptic(HapticEngine.TICK);
            return;
        }
        float requestedDistance = draftWindowDistance;
        if (distancePendingPreview) {
            updateWindowDistance(draftWindowDistance, true);
            if (Math.abs(draftWindowDistance - requestedDistance) >= .049f) return;
        }
        if (temporaryDistance || !draftRuleApply && !isRuleDirty() && isDistanceDirty()) {
            // Keep the live preview and leave both the preferred distance and launch rule intact.
            openingWindowDistance = draftWindowDistance;
            distancePreviewed = false;
        } else if (ruleKnown && (isRuleDirty() || isDistanceDirty())) {
            // In use, the slider value becomes the preferred distance (and INAIR's current one).
            float distance = draftRuleApply ? draftWindowDistance : Float.NaN;
            if (!host.saveWindowDistanceRule(distance, draftRuleApply, draftRuleTiming)) {
                statusMessage = "Distance not saved - try again";
                statusColor = WARNING;
                render();
                return;
            }
            openingRuleApply = draftRuleApply;
            openingRuleTiming = draftRuleTiming;
            openingWindowDistance = draftWindowDistance;
            distancePreviewed = false;
        }
        // The bar's position and AI 3D go after the shape (a new shape reopens the app).
        LaterChanges later = takeLaterChanges();
        if (isWindowDirty()) {
            applyWindowDraft(later);
        } else if (!later.isEmpty()) {
            applying = true;
            windowMenu = 0;
            focus = 5;
            statusMessage = "Applying changes to " + compactLabel(selectedWindow() == null ? "" : selectedWindow().label, 18);
            statusColor = WARNING;
            host.onHaptic(HapticEngine.HOLD);
            render();
            applyLaterChanges(later, false, null, SUCCESS, 0, null);
        } else {
            host.onHaptic(HapticEngine.ACTION);
            host.onDismissRequested(DismissReason.DONE);
        }
    }

    /**
     * The D-pad's left/right on a Display page row picks that side: Tracking 0DoF | 3DoF, Display 2D |
     * 3D, Window Single | Multi, and on HDMI or Miracast 1080p | 4K for the 2D and 3D rows. False when that side is
     * already chosen (nothing to do) or it isn't available (the status line says why).
     */
    private boolean chooseSystemSide(int row, boolean right) {
        if (usesHdmiOutputControls() && row < 2) {
            boolean mode3d = row == 1;
            if (draft.is3d == mode3d && RESOLUTION_4K.equals(draft.resolution) == right) return false;
            return setHdmiMode(mode3d, right);
        }
        boolean rightChosen = row == 0 ? draft.dof == 3 : row == 1 ? draft.is3d : !draft.single;
        return rightChosen != right && changeSystemChoice(row);
    }

    /** Test hook: the Display page's draft (tracking, 2D/3D, single window) and the focused row. */
    int[] systemDraftForTest() {
        return new int[]{draft.dof, draft.is3d ? 1 : 0, draft.single ? 1 : 0, focus, page};
    }

    private boolean changeSystemChoice(int row) {
        if (usesHdmiOutputControls() && row < 2) {
            return setHdmiMode(row == 1, !RESOLUTION_4K.equals(draft.resolution));
        }
        // INAIR can retain the previous HDMI sink's 4K preference on an XR
        // hot-plug. Repair only this explicit draft edit, never the saved state
        // or popup-open path. Resolution alone does not establish 2D/3D.
        String nextResolution = systemChoiceResolution();
        if (nextResolution == null) {
            statusMessage = "Display resolution unavailable - try again";
            statusColor = WARNING;
            host.onHaptic(HapticEngine.ACTION);
            render();
            return false;
        }
        if (row == 0) {
            if (usesHdmiOutputControls()) {
                return setHdmiOutputChoice(!RESOLUTION_DUAL.equals(draft.resolution));
            }
            boolean enabling = draft.dof != 3;
            if (enabling && !supportsSystem3d()) {
                showUnsupportedSystemStatus("3DoF");
                return false;
            }
            draft.dof = enabling ? 3 : 0;
        } else if (row == 1) {
            if (!draft.is3d && !supportsSystem3d()) {
                showUnsupportedSystemStatus("3D");
                return false;
            }
            draft.is3d = !draft.is3d;
        } else if (row == 2) {
            draft.single = !draft.single;
        }
        if (!draft.resolution.equals(nextResolution)) draftResolutionSource = capabilities;
        draft.resolution = nextResolution;
        return true;
    }

    private String systemChoiceResolution() {
        if (!RESOLUTION_4K.equals(draft.resolution) || usesHdmiOutputControls()) {
            return draft.resolution;
        }
        if (actual == null || !actual.readConfirmed || pendingCapabilities != null
                || !capabilities.connected || !capabilities.xrClassificationKnown
                || !capabilities.xrCapable || capabilities.currentHeight != 1080) return null;
        if (capabilities.currentWidth == 3840) return RESOLUTION_DUAL;
        if (capabilities.currentWidth == 1920) return RESOLUTION_1080;
        return null;
    }

    private boolean setHdmiOutputChoice(boolean dual) {
        int width = dual ? 3840 : 1920;
        int height = dual ? 2160 : 1080;
        CapabilitySupport support = capabilities.resolutionSupport(width, height);
        if (!capabilities.supports(width, height, dual ? 30 : 60)) {
            statusMessage = width + " x " + height + " not reported by "
                    + capabilities.compactName();
            statusColor = WARNING;
            host.onHaptic(HapticEngine.ACTION);
            render();
            return false;
        }
        if (support == CapabilitySupport.UNKNOWN) {
            statusMessage = "Display modes still loading · change will be verified";
            statusColor = WARNING;
        }
        draft.resolution = dual ? RESOLUTION_4K : RESOLUTION_1080;
        draftResolutionSource = null;
        // A regular HDMI sink has no head-tracking coordinate system. Clear a
        // stale DoF value left behind by a previously connected XR display.
        draft.dof = 0;
        return true;
    }

    private boolean setHdmiMode(boolean mode3d, boolean fourK) {
        if (!setHdmiOutputChoice(fourK)) return false;
        draft.is3d = mode3d;
        // A stored preference is not proof that the native guide completed.
        regular3dSetupRequested = mode3d && actual != null && !actual.is3d;
        return true;
    }

    private void showUnsupportedSystemStatus(String feature) {
        statusMessage = capabilities.xrClassificationKnown
                ? feature + " not supported by " + capabilities.compactName()
                : "Still checking display capabilities";
        statusColor = WARNING;
        host.onHaptic(HapticEngine.ACTION);
        render();
    }

    private boolean supportsAdvanced3d() {
        // A completed non-XR transport classification is authoritative. Vendor
        // globals can remain set after glasses are disconnected and must not make
        // a Miracast or regular HDMI output expose 0DoF/3DoF controls.
        if (capabilities.xrClassificationKnown && !capabilities.xrCapable) {
            return false;
        }
        // A live positive vendor state is stronger than a temporary negative
        // display-name classification. INAIR can expose a generic product name
        // and briefly clear its capability flag while the link renegotiates.
        if ((draft != null && draft.advanced3dSupported)
                || (actual != null && (actual.advanced3dSupported
                || actual.is3d || actual.dof == 3))) return true;
        // Once the connected display has been classified, its live identity is
        // authoritative. This prevents an HDMI hot-plug from inheriting a stale
        // 3DoF/3D state from the previously connected XR display.
        if (capabilities.xrClassificationKnown) return capabilities.xrCapable;
        return false;
    }

    private boolean usesHdmiOutputControls() {
        return capabilities.xrClassificationKnown && !supportsAdvanced3d();
    }

    private boolean hasResolutionLink() {
        return capabilities.connected && capabilities.wiredExternal && capabilities.xrClassificationKnown;
    }

    private boolean resolutionListChecking() {
        return awaitingDisplayRead || pendingCapabilities != null || !capabilities.hasAdvertisedModes;
    }

    private DisplayCapabilities resolutionSource;
    private List<HdmiModes.Line> cachedResolutionLines = Collections.emptyList();

    private List<HdmiModes.Line> resolutionLines() {
        if (resolutionListChecking() || capabilities.wiredAdvertised == null) return Collections.emptyList();
        if (resolutionSource != capabilities) {
            cachedResolutionLines = HdmiModes.lines(capabilities.wiredAdvertised, capabilities.wiredActive, this);
            resolutionSource = capabilities;
        }
        return cachedResolutionLines;
    }

    /** XR glasses that list no 3840-wide 3D or ultrawide size: it may have to be turned on in the glasses first. */
    private boolean resolutionNote() {
        List<HdmiModes.Line> lines = resolutionLines();
        return !lines.isEmpty() && supportsAdvanced3d() && !HdmiModes.listsExtraWide(lines);
    }

    private int maxResolutionOffset() {
        return Math.max(0, resolutionLines().size() - HdmiResolutionPopup.VISIBLE_ROWS);
    }

    boolean resolutionPopupVisible() { return visible && resolutionPopupOpen; }

    private void openResolutionPopup() {
        cancelArmedSelection(false);
        resolutionPopupOpen = true;
        resolutionOffset = 0;
        resolutionHover = HdmiResolutionPopup.NONE;
        draggingResolutions = false;
        host.onHaptic(HapticEngine.ACTION);
        render();
    }

    void closeResolutionPopup() {
        if (!resolutionPopupOpen) return;
        cancelArmedSelection(false);
        resolutionPopupOpen = false;
        draggingResolutions = false;
        focus = hasResolutionLink() ? RESOLUTIONS_FOCUS : 0;
        render();
    }

    private void scrollResolutions(int delta) {
        int next = Math.max(0, Math.min(maxResolutionOffset(), resolutionOffset + delta));
        if (next == resolutionOffset) return;
        resolutionOffset = next;
        render();
    }

    boolean handleResolutionScroll(android.view.MotionEvent event) {
        if (targetPickerOpen) return handleWindowListScroll(event);
        if (!resolutionPopupVisible()) return false;
        int action = event.getActionMasked();
        if (action == android.view.MotionEvent.ACTION_SCROLL) {
            scrollResolutions(-(int)Math.signum(event.getAxisValue(android.view.MotionEvent.AXIS_VSCROLL)));
            return true;
        }
        int[] size = pointerLayoutSize();
        float scale = panelScale(size[0], size[1]);
        if (action == android.view.MotionEvent.ACTION_DOWN && maxResolutionOffset() > 0) {
            float x = (event.getX() - size[0] / 2f) / scale + 380f;
            float y = (event.getY() - size[1] / 2f) / scale + maxPageCardHeight() / 2f;
            draggingResolutions = HdmiResolutionPopup.hit(x, y, resolutionLines().size(), resolutionNote()) == HdmiResolutionPopup.NONE;
            resolutionDragY = event.getY();
        }
        if (!draggingResolutions) return false;
        if (action == android.view.MotionEvent.ACTION_MOVE) {
            float step = 44f * scale;
            int delta = (int)((resolutionDragY - event.getY()) / step);
            resolutionDragY -= delta * step;
            scrollResolutions(delta);
        } else if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) {
            draggingResolutions = false;
        }
        return true;
    }

    private String hdmiResolutionNote() {
        if (awaitingDisplayRead || !capabilities.wiredExternal || !usesHdmiOutputControls() || pendingCapabilities != null
                || !capabilities.hasAdvertisedModes || !capabilities.modeListKnown || !actual.readConfirmed) return null;
        if (RESOLUTION_4K.equals(actual.resolution) && !capabilities.supportsResolution(3840, 2160)) {
            return "INAIR OS didn't detect 3840 x 2160 as an available resolution on this display.";
        }
        if (RESOLUTION_1080.equals(actual.resolution) && !capabilities.supportsResolution(1920, 1080)) {
            return "INAIR OS didn't detect 1920 x 1080 as an available resolution on this display.";
        }
        return null;
    }

    private boolean supportsSystem3d() {
        return supportsAdvanced3d();
    }

    private boolean supportsSecretChoice(boolean mode3d, boolean dual) {
        return supportsSecretChoice(mode3d, dual ? 1 : 0);
    }
    private boolean supportsSecretChoice(boolean mode3d, int choice) {
        return HiddenModeChoices.contains(secretChoices(), choice);
    }

    // Non-Hidden pages keep their existing mode validation; filtering Hidden's
    // buttons must not rewrite or reject another page's native XR settings.
    private boolean supportsNativeResolution(boolean mode3d, int choice) {
        if (choice == 1 && !supportsAdvanced3d()) return false;
        // A retained HDMI setting is not evidence that an identified XR sink
        // supports 4K, even when its saved 2D/3D value happens to match.
        if (choice == 2 && capabilities.xrClassificationKnown && capabilities.xrCapable) return false;
        String resolution = secretResolution(choice);
        if (actual != null && actual.is3d == mode3d
                && resolution.equals(actual.resolution)) return true;
        if (supportsSystem3d() && choice != 2) return true;
        // SBS output does not require head tracking. Keep hidden resolutions
        // distinct and gate on the connected output's advertised dimensions.
        return capabilities.connected && capabilities.supports(choice == 0 ? 1920 : 3840,
                choice == 2 ? 2160 : 1080, choice == 2 ? 30 : 60);
    }

    private String unsupportedSecretMessage(boolean mode3d, boolean dual) {
        if (mode3d) return "3D not supported by " + capabilities.compactName();
        return (dual ? "3840 x 1080" : "1920 x 1080")
                + " not supported by " + capabilities.compactName();
    }

    private boolean secretRowAvailable(int row) {
        if (row == 1 || row == 2) return secretChoices().length > 0;
        return true;
    }

    private int nextSecretFocus(int current, int delta) {
        int next = current;
        for (int step = 0; step < 5; step++) {
            next = (next + delta + 5) % 5;
            if (secretRowAvailable(next)) return next;
        }
        return current;
    }

    void setDpadNavigationEnabled(boolean enabled) {
        cancelArmedSelection(false);
        dpadNavigationEnabled = enabled;
        closeFocused = false;
        inputToggleFocused = enabled;
        showInputNotice(enabled ? DPAD_NOTICE : AIR_MOUSE_NOTICE);
    }

    /** Which input the popup uses now, said in the status row for a few seconds. */
    static final String AIR_MOUSE_NOTICE = "Switched to Native Air Mouse";
    static final String DPAD_NOTICE = "Switched to D-pad";
    static final long INPUT_NOTICE_MS = 5000L;
    private String inputNotice;
    private final Runnable clearInputNotice = () -> {
        String shown = inputNotice;
        inputNotice = null;
        if (visible && shown != null && shown.equals(statusMessage)) {
            statusMessage = pageStatus();
            statusColor = SUCCESS;
            render();
        }
    };

    void showInputNotice(String text) {
        main.removeCallbacks(clearInputNotice);
        inputNotice = null;
        if (text == null) return;
        inputNotice = text;
        statusMessage = text;
        statusColor = SUCCESS;
        if (!visible) return;
        render();
        main.postDelayed(clearInputNotice, INPUT_NOTICE_MS);
    }

    /** Test hook: the input line shown right now, or null. */
    String inputNoticeForTest() { return inputNotice; }

    private boolean confirmDpadSelection() {
        long now = SystemClock.uptimeMillis();
        String key = currentSelectionKey();
        if (selectionArmed && now <= selectionArmedUntil
                && key.equals(armedSelectionKey)) {
            cancelArmedSelection(false);
            Log.i(TAG, "Display Mode selection confirmed by second center tap: " + key);
            return true;
        }
        cancelArmedSelection(false);
        selectionArmed = true;
        selectionArmedUntil = now + SELECT_CONFIRM_MS;
        armedSelectionKey = key;
        statusBeforeArm = statusMessage;
        statusColorBeforeArm = statusColor;
        WindowTarget closing = page == PAGE_WINDOW && focus == WINDOW_CLOSE_FOCUS && !targetPickerOpen
                && distanceMenu == 0 && windowMenu == 0 && !discardConfirmation ? selectedWindow() : null;
        statusMessage = closing != null ? "Tap center again to close " + compactLabel(closing.label, 20)
                : "Tap center again for OK";
        statusColor = WARNING;
        host.onHaptic(HapticEngine.TICK);
        host.onDpadSelectArmed();
        main.postDelayed(disarmSelectionAction, SELECT_CONFIRM_MS);
        Log.i(TAG, "Display Mode selection armed: " + key);
        render();
        return false;
    }

    private String currentSelectionKey() {
        if (resolutionPopupOpen) return "RESOLUTIONS_CLOSE";
        if (discardConfirmation) return "DISCARD_" + discardFocus;
        if (openToolkitFocused) return "OPEN_TOOLKIT";
        if (appsFocused) return "APPS";
        if (closeFocused) return "CLOSE";
        if (inputToggleFocused) return "INPUT_TOGGLE";
        if (targetPickerOpen && positionMenuWindow >= 0)
            return "PICKER_MENU_" + positionMenuWindow + "_" + positionMenuFocus;
        if (targetPickerOpen && closeAllFocused) return "PICKER_CLOSE_ALL";
        if (targetPickerOpen && applyShapesFocused) return "PICKER_APPLY";
        if (targetPickerOpen) return (pickerCloseFocused ? "PICKER_CLOSE_" : "PICKER_" + pickerColumn + "_") + pickerIndex;
        if (distanceMenu != 0) return "MENU_" + distanceMenu + "_" + distanceMenuIndex;
        return page + "_" + focus;
    }

    private void cancelArmedSelection(boolean restoreStatus) {
        main.removeCallbacks(disarmSelectionAction);
        if (!selectionArmed) return;
        selectionArmed = false;
        selectionArmedUntil = 0L;
        armedSelectionKey = null;
        if (restoreStatus && statusBeforeArm != null) {
            statusMessage = statusBeforeArm;
            statusColor = statusColorBeforeArm;
            if (visible) render();
        }
        statusBeforeArm = null;
    }

    /** Handles native Air Mouse hover and click coordinates on the transparent input window. */
    void handlePointer(float x, float y, boolean click) {
        if (!BuildConfig.DIAGNOSTICS) { handlePointerInner(x, y, click); return; }
        String before = pointerState();
        handlePointerInner(x, y, click);
        String after = pointerState();
        long now = android.os.SystemClock.uptimeMillis();
        if (now - traceWindowStart >= 1000) { traceWindowStart = now; traceCount = 0; }
        // Debug-only: where the pointer was and what the popup highlighted, when that changes.
        if ((click || !after.equals(before)) && ++traceCount <= 20) {
            int[] size = pointerLayoutSize();
            android.util.Log.i("INAIRHoverTrace", "Popup " + (click ? "click" : "hover")
                    + " xy=" + Math.round(x) + "," + Math.round(y)
                    + " panel=" + size[0] + "x" + size[1]
                    + " scale=" + String.format(java.util.Locale.US, "%.3f", panelScale(size[0], size[1]))
                    + " state=" + after);
        }
    }

    private long traceWindowStart;
    private int traceCount;

    private String pointerState() {
        return "page=" + page + " focus=" + focus + " toggle=" + inputToggleFocused
                + " close=" + closeFocused + " toolkit=" + openToolkitFocused + " apps=" + appsFocused
                + " tab=" + pointerHoverTab + " token=" + pointerHoverToken
                + " picker=" + pointerHoverPickerIndex + " discard=" + discardHover;
    }

    private void handlePointerInner(float x, float y, boolean click) {
        if (!visible || applying || draft == null) return;
        pointerActive = true;
        int[] pointerSize = pointerLayoutSize();
        int panelWidth = pointerSize[0];
        int panelHeight = pointerSize[1];
        float scale = panelScale(panelWidth, panelHeight);
        float cardWidth = 760f * scale;
        float left = (panelWidth - cardWidth) / 2f;
        float top = (panelHeight - maxPageCardHeight() * scale) / 2f;
        float contentLeft = left + 32f * scale;
        float contentRight = left + cardWidth - 32f * scale;

        if (resolutionPopupOpen) {
            int hit = HdmiResolutionPopup.hit((x - left) / scale, (y - top) / scale,
                    resolutionLines().size(), resolutionNote());
            if (click && (hit == HdmiResolutionPopup.CLOSE || hit == HdmiResolutionPopup.OUTSIDE)) {
                closeResolutionPopup();
                return;
            }
            if (click && hit == HdmiResolutionPopup.UP) scrollResolutions(-1);
            if (click && hit == HdmiResolutionPopup.DOWN) scrollResolutions(1);
            if (resolutionHover != hit) { resolutionHover = hit; render(); }
            return;
        }

        // The Position menu can sit over the list's title and the D-pad row; while it's open it takes the
        // pointer (a tap outside it closes only the menu).
        if (targetPickerOpen && (positionMenuWindow >= 0 || shapeMenuWindow >= 0) && !discardConfirmation
                && distanceMenu == 0) {
            if (openToolkitFocused || closeFocused || inputToggleFocused) {
                openToolkitFocused = false;
                closeFocused = false;
                inputToggleFocused = false;
                render();
            }
            handleTargetPickerPointer(x, y, click, targetPickerShade(left, cardWidth, top, scale), top, scale);
            return;
        }

        // The link stays live over the window list, as the close X does.
        boolean overToolkit = !discardConfirmation && distanceMenu == 0 && windowMenu == 0
                && toolkitLinkTarget(contentLeft, contentRight, top, scale).contains(x, y);
        if (openToolkitFocused != overToolkit) { openToolkitFocused=overToolkit; render(); }
        if (overToolkit) {
            closeFocused=false; inputToggleFocused=false; focus=-1; appsFocused=false;
            if(click) requestOpenToolkit();
            return;
        }
        if (!targetPickerOpen
                && y >= top+PopupControlLayout.DPAD_BOTTOM*scale && y < top+PopupControlLayout.TABS_TOP*scale) {
            clearPointerHover(); return; // The gap above the tabs is inert, never a tab target.
        }
        RectF apps = currentAppsSlot(contentLeft, contentRight, top, scale);
        if (apps != null && apps.contains(x, y)) { pointAtApps(click); return; }
        if (appsFocused) { appsFocused = false; render(); }

        if (discardConfirmation) {
            int choice = discardButtonBounds(contentLeft, contentRight, top, scale, 0)
                    .contains(x, y) ? 0
                    : discardButtonBounds(contentLeft, contentRight, top, scale, 1)
                            .contains(x, y) ? 1 : -1;
            if (discardHover != choice) { discardHover = choice; render(); }
            if (click && choice >= 0) finishOutsideDismiss(choice == 1);
            return;
        }
        if (distanceMenu != 0) {
            handleDistanceMenuPointer(x, y, click, contentLeft, contentRight, top - windowShift() * scale, scale);
            return;
        }
        if (windowMenu != 0 && !targetPickerOpen) {
            handleWindowMenuPointer(x, y, click, contentLeft, contentRight, top, scale);
            return;
        }

        // The tabs sit under the dimmed page while the window list is open; they don't light up.
        int nextHoverTab = targetPickerOpen ? -1 : tabAt(x, y, contentLeft, contentRight, top, scale);
        if (pointerHoverTab != nextHoverTab) {
            pointerHoverTab = nextHoverTab;
            render();
        }

        if (inside(x, y, left + cardWidth - 78f * scale, top + PopupControlLayout.CLOSE_TOP * scale,
                left + cardWidth - 28f * scale, top + PopupControlLayout.CLOSE_BOTTOM * scale)) {
            if (!closeFocused || inputToggleFocused) {
                closeFocused = true;
                inputToggleFocused = false;
                focus = -1;
                pointerHoverToken = -1;
                render();
            }
            if (click) {
                host.onHaptic(HapticEngine.ACTION);
                host.onDismissRequested(DismissReason.CANCEL);
            }
            return;
        }

        if (inside(x, y, left + 32f * scale, top + PopupControlLayout.DPAD_TOP * scale,
                left + cardWidth - 32f * scale, top + PopupControlLayout.DPAD_BOTTOM * scale)) {
            setPointerFocus(true, -1, page);
            if (click) {
                host.onHaptic(HapticEngine.ACTION);
                host.onDpadNavigationRequested(!dpadNavigationEnabled);
            }
            return;
        }
        if (targetPickerOpen) {
            RectF shade = targetPickerShade(left, cardWidth, top, scale);
            // The list's own X closes it; a tap anywhere outside the list card (the dimmed page, the
            // title band) closes only the list. The popup's X, its Toolkit link and the D-pad row stay live above.
            if (targetPickerCloseX(shade, scale).contains(x, y)) {
                if (!pointerHoverPickerX || pickerHoverShown()) {
                    clearPickerHover();
                    pointerHoverPickerX = true;
                    render();
                }
                if (click) {
                    host.onHaptic(HapticEngine.ACTION);
                    closeTargetPicker();
                    render();
                }
                return;
            }
            if (pointerHoverPickerX) { pointerHoverPickerX = false; render(); }
            handleTargetPickerPointer(x, y, click, shade, top, scale);
            return;
        }

        int hoveredPage = tabAt(x, y, contentLeft, contentRight, top, scale);
        if (hoveredPage >= 0) {
            setPointerFocus(false, 0, page);
            if (click && page != hoveredPage) {
                page = hoveredPage;
                focus = 0;
                statusMessage = pageStatus();
                statusColor = SUCCESS;
                host.onHaptic(HapticEngine.ACTION);
                render();
            }
            return;
        }
        if (page == PAGE_WINDOW) {
            handleWindowPointer(x, y, click, contentLeft, contentRight, top, scale);
        } else if (page == PAGE_SYSTEM) {
            handleSystemPointer(x, y, click, contentLeft, contentRight, top, scale);
        } else {
            handleSecretPointer(x, y, click, contentLeft, contentRight, top, scale);
        }
    }

    /** What the pointer is over in the App windows list (rows, buttons, menus); when one changes, it redraws. */
    private void setPickerHover(int name, int close, int ai3d, int shape, int position, boolean closeAll, boolean apply,
            int menuItem, int shapeItem) {
        if (pointerHoverPickerIndex == name && pointerHoverPickerClose == close && pointerHoverPickerAi3d == ai3d
                && pointerHoverPickerShape == shape && pointerHoverPickerPosition == position
                && pointerHoverCloseAll == closeAll && pointerHoverApply == apply
                && pointerHoverPositionItem == menuItem && pointerHoverShapeItem == shapeItem) return;
        pointerHoverPickerIndex = name;
        pointerHoverPickerClose = close;
        pointerHoverPickerAi3d = ai3d;
        pointerHoverPickerShape = shape;
        pointerHoverPickerPosition = position;
        pointerHoverCloseAll = closeAll;
        pointerHoverApply = apply;
        pointerHoverPositionItem = menuItem;
        pointerHoverShapeItem = shapeItem;
        render();
    }

    private void clearPickerHover() {
        pointerHoverPickerIndex = -1;
        pointerHoverPickerClose = -1;
        pointerHoverPickerAi3d = -1;
        pointerHoverPickerShape = -1;
        pointerHoverPickerPosition = -1;
        pointerHoverCloseAll = false;
        pointerHoverApply = false;
        pointerHoverPositionItem = -1;
        pointerHoverShapeItem = -1;
        pointerHoverPickerX = false;
    }

    private boolean pickerHoverShown() {
        return pointerHoverPickerIndex != -1 || pointerHoverPickerClose != -1 || pointerHoverPickerAi3d != -1
                || pointerHoverPickerShape != -1 || pointerHoverPickerPosition != -1 || pointerHoverCloseAll
                || pointerHoverApply || pointerHoverPositionItem != -1 || pointerHoverShapeItem != -1;
    }

    private void clearPickerHoverRedraw() {
        setPickerHover(-1, -1, -1, -1, -1, false, false, -1, -1);
    }

    /**
     * The pointer in the App windows list. A row's name picks it as the Target window (as before), its AI 3D button
     * picks AI 3D on or off, its shape dropdown opens the shape menu, its position opens the Position menu (each choice
     * waits for Apply), its X closes it. While a menu is open a tap outside
     * it only closes the menu.
     */
    private void handleTargetPickerPointer(float x, float y, boolean click, RectF shade, float top, float scale) {
        if (positionMenuWindow >= 0) {
            RectF anchor = positionAnchor(shade, scale);
            RectF menu = anchor == null ? null : positionMenuRect(shade, anchor, top, scale);
            int item = -1;
            if (menu != null && menu.contains(x, y)) {
                for (int i = 0; i < WindowPositionRules.ORDER.length; i++) {
                    if (positionMenuItem(menu, i, scale).contains(x, y)) { item = i; break; }
                }
            }
            setPickerHover(-1, -1, -1, -1, -1, false, false, item, -1);
            if (!click) return;
            if (item >= 0) {
                chooseWindowPosition(positionMenuWindow, WindowPositionRules.ORDER[item]);
            } else if (menu == null || !menu.contains(x, y)) {
                positionMenuWindow = -1;
                pointerHoverPositionItem = -1;
                host.onHaptic(HapticEngine.TICK);
                render();
            }
            return;
        }
        if (shapeMenuWindow >= 0) {
            RectF anchor = shapeAnchor(shade, scale);
            WindowTarget target = windows.get(shapeMenuWindow);
            int[] choices = shapeChoices(target);
            RectF menu = anchor == null ? null : shapeMenuRect(anchor, choices.length, LIST_SHAPE_MENU_WIDTH, top, scale);
            int item = -1;
            if (menu != null && menu.contains(x, y)) {
                for (int i = 0; i < choices.length; i++) {
                    if (shapeMenuItem(menu, i, scale).contains(x, y)) { item = i; break; }
                }
            }
            setPickerHover(-1, -1, -1, -1, -1, false, false, -1, item);
            if (!click) return;
            if (item >= 0) {
                chooseListShape(shapeMenuWindow, choices[item]);
            } else if (menu == null || !menu.contains(x, y)) {
                shapeMenuWindow = -1;
                pointerHoverShapeItem = -1;
                host.onHaptic(HapticEngine.TICK);
                render();
            }
            return;
        }
        if (!shade.contains(x, y)) {
            clearPickerHoverRedraw();
            if (click) {
                closeTargetPicker();
                render();
            }
            return;
        }
        if (closeAllShown() && targetPickerCloseAll(shade, scale).contains(x, y)) {
            setPickerHover(-1, -1, -1, -1, -1, true, false, -1, -1);
            if (click) activateCloseAll(false);
            return;
        }
        if (applyShown() && targetPickerApply(shade, scale).contains(x, y)) {
            setPickerHover(-1, -1, -1, -1, -1, false, true, -1, -1);
            if (click) applyPendingShapes();
            return;
        }
        int visibleCount = pickerVisibleCount(), start = pickerStart();
        for (int row = 0; row < visibleCount; row++) {
            RectF item = targetPickerRow(shade, row, scale);
            if (!item.contains(x, y)) continue;
            int index = start + row;
            if (targetPickerClose(item, scale).contains(x, y)) {
                setPickerHover(-1, index, -1, -1, -1, false, false, -1, -1);
                if (click) requestCloseWindow(index);
                return;
            }
            if (isMultiWindowMode() && listPositionRect(item, scale).contains(x, y)) {
                setPickerHover(-1, -1, -1, -1, index, false, false, -1, -1);
                if (click) openPositionMenu(index);
                return;
            }
            if (isMultiWindowMode() && listShapeRect(item, scale).contains(x, y)) {
                setPickerHover(-1, -1, -1, index, -1, false, false, -1, -1);
                if (click) openShapeMenu(index);
                return;
            }
            if (isMultiWindowMode() && ai3dShown() && listAi3dRect(item, scale).contains(x, y)) {
                setPickerHover(-1, -1, index, -1, -1, false, false, -1, -1);
                if (click) toggleAi3d(windows.get(index));
                return;
            }
            if (x < listNameRight(item, scale)) {
                setPickerHover(index, -1, -1, -1, -1, false, false, -1, -1);
                if (click) {
                    pickerIndex = index;
                    selectWindow(index, true);
                    closeTargetPicker();
                    host.onHaptic(HapticEngine.ACTION);
                    render();
                }
                return;
            }
            break;
        }
        clearPickerHoverRedraw();
    }
    private int tabAt(float x, float y, float left, float right, float top,
            float scale) {
        float trackTop = top + PopupControlLayout.TABS_TOP * scale;
        float trackBottom = top + PopupControlLayout.TABS_BOTTOM * scale;
        if (!inside(x, y, left, trackTop, right, trackBottom)) return -1;
        float gap = 6f * scale, between = BUTTON_GAP * scale;
        float tabWidth = (right - left - gap * 2f - between * 2f) / 3f;
        for (int index = 0; index < PAGE_ORDER.length; index++) {
            float tabLeft = left + gap + index * (tabWidth + between);
            int candidate = PAGE_ORDER[index];
            if (candidate == PAGE_WINDOW && !isWindowPageAvailable()) continue;
            if (inside(x, y, tabLeft, trackTop + gap,
                    tabLeft + tabWidth, trackBottom - gap)) return candidate;
        }
        return -1;
    }

    /** Clears stale native-pointer focus when the Air Mouse leaves the popup surface. */
    void clearPointerHover() {
        if (!visible) return;
        if (resolutionPopupOpen) {
            if (resolutionHover != HdmiResolutionPopup.NONE) { resolutionHover = HdmiResolutionPopup.NONE; render(); }
            return;
        }
        if (discardConfirmation) {
            if (discardHover != -1) { discardHover = -1; render(); }
            return;
        }
        boolean changed = closeFocused || inputToggleFocused || openToolkitFocused || appsFocused
                || focus != -1
                || pointerHoverTab != -1 || pointerHoverToken != -1
                || pickerHoverShown() || pointerHoverPickerX || pointerHoverMenuIndex != -1;
        // Stay in pointer presentation mode so leaving the surface does not reveal
        // a D-pad focus ring. A new pointer move or D-pad swipe chooses the next mode.
        pointerActive = true;
        openToolkitFocused = false;
        appsFocused = false;
        closeFocused = false;
        inputToggleFocused = false;
        focus = -1;
        pointerHoverTab = -1;
        pointerHoverToken = -1;
        clearPickerHover();
        pointerHoverMenuIndex = -1;
        if (changed) render();
    }

    /** Contact capture for the distance track; ordinary button clicks remain release-based. */
    boolean handleDistanceTouch(int action, float x, float y) {
        if (!visible || applying || page != PAGE_WINDOW || discardConfirmation
                || targetPickerOpen || distanceMenu != 0 || !distanceEditable()) {
            distanceTracking = false;
            return false;
        }
        if (action == android.view.MotionEvent.ACTION_CANCEL) {
            boolean hadContact = distanceTracking;
            distanceTracking = false;
            return hadContact;
        }
        int[] size = pointerLayoutSize();
        float scale = panelScale(size[0], size[1]);
        float left = (size[0] - 760f * scale) / 2f + 32f * scale;
        float right = (size[0] + 760f * scale) / 2f - 32f * scale;
        // The distance section sits higher than its layout position by the bar's shift.
        float top = (size[1] - maxPageCardHeight() * scale) / 2f - windowShift() * scale;
        float trackY = top + PopupControlLayout.WINDOW_DISTANCE_TOP * scale;
        boolean press = action == android.view.MotionEvent.ACTION_DOWN
                || action == android.view.MotionEvent.ACTION_BUTTON_PRESS;
        if (press && inside(x, y, left, trackY, right,
                top + PopupControlLayout.WINDOW_DISTANCE_BOTTOM * scale)) {
            distanceTracking = true;
            setPointerFocus(false, 3, page, 250);
            updateWindowDistance(distanceAtX(x, left, right, scale), true);
            return true;
        }
        if (!distanceTracking) return false;
        if (action == android.view.MotionEvent.ACTION_MOVE
                || action == android.view.MotionEvent.ACTION_HOVER_MOVE) {
            updateWindowDistance(distanceAtX(x, left, right, scale), false);
            return true;
        }
        if (action == android.view.MotionEvent.ACTION_UP
                || action == android.view.MotionEvent.ACTION_BUTTON_RELEASE) {
            updateWindowDistance(distanceAtX(x, left, right, scale), true);
            distanceTracking = false;
            return true;
        }
        return true;
    }

    void cancelDistanceContact() { distanceTracking = false; draggingResolutions = false; }

    private static float distanceAtX(float x, float left, float right, float scale) {
        float start = left + 14f * scale, end = right - 14f * scale;
        float fraction = Math.max(0f, Math.min(1f, (x - start) / (end - start)));
        return WindowSceneControl.step(WindowSceneControl.MIN_DISTANCE
                + fraction * (WindowSceneControl.MAX_DISTANCE - WindowSceneControl.MIN_DISTANCE));
    }

    private void handleWindowPointer(float x, float y, boolean click, float left,
            float right, float top, float scale) {
        if (selectedWindow() != null && hasWindowSelector() && appWindowsLinkRect(right, top, scale).contains(x, y)) {
            setPointerFocus(false, 1, page, 263);
            if (click) openTargetPicker();
            return;
        }
        if (windowBarRect(left, right, top, scale).contains(x, y)) {
            // Only the bar's buttons react; the bar itself (name, icon) does nothing.
            RectF[] row = windowRowRects(left, right, top, scale);
            if (row[0] != null && row[0].contains(x, y)) {
                setPointerFocus(false, AI3D_FOCUS, page, 260);
                if (click) toggleAi3d(selectedWindow());
            } else if (row[2] != null && row[2].contains(x, y)) {
                setPointerFocus(false, POSITION_FOCUS, page, 262);
                if (click) openWindowPositionMenu();
            } else if (row[1] != null && row[1].contains(x, y)) {
                setPointerFocus(false, 2, page, 261);
                if (click) openWindowShapeMenu();
            } else if (row[3] != null && row[3].contains(x, y)) {
                setPointerFocus(false, WINDOW_CLOSE_FOCUS, page, 264);
                if (click) tapCloseTarget();
            } else {
                setPointerFocus(false, -1, page);
            }
            return;
        }
        // Everything under the bar moved up with the old shape row gone.
        top -= windowShift() * scale;
        boolean distanceShown = WindowSceneControl.valid(openingWindowDistance);
        if (distanceShown && resetBounds(left, right, top, scale).contains(x, y)) {
            setPointerFocus(false, resetAvailable() ? RESET_FOCUS : -1, page);
            if (click) resetDistance();
            return;
        }
        if (distanceShown && inside(x, y, left, top + PopupControlLayout.WINDOW_DISTANCE_TOP * scale,
                right, top + PopupControlLayout.WINDOW_DISTANCE_BOTTOM * scale)) {
            if (!distanceEditable()) {
                setPointerFocus(false, -1, page);
                if (click) {
                    statusMessage = "Window distance isn't available now";
                    statusColor = SECONDARY;
                    render();
                }
                return;
            }
            setPointerFocus(false, 3, page, 250);
            if (click) updateWindowDistance(distanceAtX(x, left, right, scale), true);
            return;
        }
        for (int menu : new int[]{RULE_MENU, TIMING_MENU}) {
            if (menu == RULE_MENU ? !ruleDropdownShown() : !timingDropdownShown()) continue;
            if (!ruleDropdownBounds(menu, left, right, top, scale).contains(x, y)) continue;
            setPointerFocus(false, ruleKnown ? menu : -1, page);
            if (click) openDistanceMenu(menu);
            return;
        }
        // The footer moves up with the collapsed distance block; taps follow it.
        float footerTop = top - (distanceShown ? 0f : PopupControlLayout.WINDOW_DISTANCE_COLLAPSE * scale);
        RectF[] slots = footerSlots(left, right, footerTop + PopupControlLayout.WINDOW_FOOTER_TOP * scale,
                footerTop + PopupControlLayout.WINDOW_FOOTER_BOTTOM * scale, scale);
        if (slots[1].contains(x, y)) {
            setPointerFocus(false, 4, page);
            if (click) {
                host.onHaptic(HapticEngine.ACTION);
                host.onDismissRequested(DismissReason.CANCEL);
            }
            return;
        }
        if (slots[2].contains(x, y)) {
            setPointerFocus(false, 5, page);
            if (click) {
                if (windowPageChanges()) applyWindowPageChanges();
                else {
                    host.onHaptic(HapticEngine.ACTION);
                    host.onDismissRequested(DismissReason.DONE);
                }
            }
            return;
        }
        setPointerFocus(false, -1, page);
    }

    /** Two equal columns edge to edge: the rule (left) and, while it is on, its timing. */
    private static RectF ruleDropdownBounds(int menu, float contentLeft, float contentRight,
            float top, float scale) {
        float gap = PopupControlLayout.WINDOW_RULE_GAP * scale;
        float column = (contentRight - contentLeft - gap) / 2f;
        float left = menu == RULE_MENU ? contentLeft : contentRight - column;
        return new RectF(left, top + PopupControlLayout.WINDOW_RULE_TOP * scale,
                left + column, top + PopupControlLayout.WINDOW_RULE_BOTTOM * scale);
    }

    /** The open menu's choices, stacked just above its dropdown. */
    private RectF[] distanceMenuRows(float contentLeft, float contentRight, float top,
            float scale) {
        RectF anchor = ruleDropdownBounds(distanceMenu, contentLeft, contentRight, top, scale);
        float row = 52f * scale, gap = 6f * scale, pad = 8f * scale;
        float bottom = anchor.top - 8f * scale - pad;
        RectF[] rows = new RectF[distanceMenuLabels().length];
        for (int index = rows.length - 1; index >= 0; index--) {
            rows[index] = new RectF(anchor.left + pad, bottom - row, anchor.right - pad, bottom);
            bottom -= row + gap;
        }
        return rows;
    }

    private RectF distanceMenuPanel(float contentLeft, float contentRight, float top,
            float scale) {
        RectF[] rows = distanceMenuRows(contentLeft, contentRight, top, scale);
        float pad = 8f * scale;
        RectF last = rows[rows.length - 1];
        return new RectF(rows[0].left - pad, rows[0].top - pad, last.right + pad, last.bottom + pad);
    }

    private void handleDistanceMenuPointer(float x, float y, boolean click,
            float left, float right, float top, float scale) {
        RectF[] rows = distanceMenuRows(left, right, top, scale);
        for (int index = 0; index < rows.length; index++) {
            if (!rows[index].contains(x, y)) continue;
            if (pointerHoverMenuIndex != index) {
                pointerHoverMenuIndex = index;
                render();
            }
            if (click) chooseDistanceMenu(index);
            return;
        }
        if (pointerHoverMenuIndex != -1) {
            pointerHoverMenuIndex = -1;
            render();
        }
        // A click anywhere else only closes the menu; it never reaches the control below.
        if (click) {
            distanceMenu = 0;
            host.onHaptic(HapticEngine.TICK);
            render();
        }
    }

    private static final float TOOLKIT_MARK = 28f, TOOLKIT_LABEL = 18f, TOOLKIT_CHEVRON = 8f;
    private static final float TOOLKIT_PAD = 10f;

    /** The Toolkit link's mark, label and chevron as drawn: title row, before the close X. */
    private RectF toolkitLinkGroup(float contentLeft, float contentRight, float top,
            float scale) {
        float width = toolkitLinkWidth(scale);
        // The close target starts 46 units left of the content's right edge (card - 78).
        float right = contentRight - (46f + PopupControlLayout.TITLE_LINK_GAP) * scale;
        float centerY = top + PopupControlLayout.TITLE_LINK_CENTER_Y * scale;
        return new RectF(right - width, centerY - 17f * scale, right, centerY + 17f * scale);
    }

    /** Only the link (with a little padding) responds; the rest of the title row is inert. */
    private RectF toolkitLinkTarget(float contentLeft, float contentRight, float top,
            float scale) {
        RectF group = toolkitLinkGroup(contentLeft, contentRight, top, scale);
        return new RectF(group.left - TOOLKIT_PAD * scale, group.centerY() - 22f * scale,
                group.right + TOOLKIT_PAD * scale, group.centerY() + 22f * scale);
    }

    /** Mark, two spaces, label, two spaces, chevron. */
    private float toolkitLinkWidth(float scale) {
        float spaces = measureTextWidth("  ", TOOLKIT_LABEL * scale, true);
        return ToolkitBrandMark.visibleHalf(TOOLKIT_MARK * scale) * 2f + spaces
                + measureTextWidth("Open INAIR OS Toolkit", TOOLKIT_LABEL * scale, true)
                + spaces + TOOLKIT_CHEVRON * scale;
    }



    private void handleSystemPointer(float x, float y, boolean click, float left,
            float right, float top, float scale) {
        float adjustedLeft = left - 32f * scale;
        if (hasResolutionLink() && HdmiResolutionPopup.linkHit(this, (x-adjustedLeft)/scale, (y-top)/scale)) {
            setPointerFocus(false, RESOLUTIONS_FOCUS, page);
            if (click) openResolutionPopup();
            return;
        }
        float adjustedRight = right + 32f * scale;
        if (selectionEnabled() && inside(x, y, left, top + 627f * scale, right, top + 675f * scale)) {
            setPointerFocus(false, XR_FOCUS, page, 306);
            if (click) toggleSelection();
            return;
        }
        for (int row = 0; row < 3; row++) {
            float trackTop = top + (PopupControlLayout.systemRowTop(row) + PopupControlLayout.ROW_TRACK_TOP) * scale;
            if (!inside(x, y, adjustedLeft + 32f * scale, trackTop,
                    adjustedRight - 32f * scale,
                    top + (PopupControlLayout.systemRowTop(row) + PopupControlLayout.SYSTEM_TRACK_BOTTOM) * scale)) continue;
            boolean second = x >= (left + right) / 2f;
            setPointerFocus(false, row + 1, page,
                    300 + row * 2 + (second ? 1 : 0));
            if (click) {
                if (!setSystemChoice(row, second)) return;
                statusMessage = isDirty() ? "System changes ready to apply"
                        : "Live INAIR system state";
                statusColor = isDirty() ? PENDING : SUCCESS;
                host.onHaptic(HapticEngine.ACTION);
                render();
            }
            return;
        }
        RectF[] slots = footerSlots(left, right, top + (PopupControlLayout.SYSTEM_FOOTER_TOP + systemOffset()) * scale, top + (PopupControlLayout.SYSTEM_FOOTER_BOTTOM + systemOffset()) * scale, scale);
        if (slots[1].contains(x, y)) {
            setPointerFocus(false, 4, page);
            if (click) {
                host.onHaptic(HapticEngine.ACTION);
                host.onDismissRequested(DismissReason.CANCEL);
            }
            return;
        }
        if (slots[2].contains(x, y)) {
            setPointerFocus(false, 5, page);
            if (click) {
                if (isDirty()) applyDraft();
                else {
                    host.onHaptic(HapticEngine.ACTION);
                    host.onDismissRequested(DismissReason.DONE);
                }
            }
            return;
        }
        setPointerFocus(false, -1, page);
    }

    private void handleSecretPointer(float x, float y, boolean click, float left,
            float right, float top, float scale) {
        for (int row = 0; row < 2; row++) {
            if (!inside(x, y, left, top + (secretRowTop(row) + PopupControlLayout.ROW_TRACK_TOP) * scale,
                    right, top + (secretRowTop(row) + PopupControlLayout.HIDDEN_TRACK_BOTTOM) * scale)) continue;
            if (!secretRowAvailable(row + 1)) {
                setPointerFocus(false, -1, page);
                if (click) {
                    statusMessage = secretUnavailableMessage();
                    statusColor = WARNING;
                    host.onHaptic(HapticEngine.ACTION);
                    render();
                }
                return;
            }
            int choice = HiddenModeChoices.at(visibleSecretChoices(), (x - left) / (right - left));
            if (!supportsSecretChoice(row == 1, choice)) {
                setPointerFocus(false, -1, page);
                return;
            }
            setPointerFocus(false, row + 1, page,
                    400 + row * 3 + choice);
            if (click) {
                if (!setSecretChoice(row == 1, choice)) return;
                statusMessage = isDirty() ? "Hidden mode ready to apply"
                        : "Live hidden display mode";
                statusColor = isDirty() ? PENDING : SUCCESS;
                host.onHaptic(HapticEngine.ACTION);
                render();
            }
            return;
        }
        RectF[] slots = footerSlots(left, right, top + PopupControlLayout.HIDDEN_FOOTER_TOP * scale,
                top + PopupControlLayout.HIDDEN_FOOTER_BOTTOM * scale, scale);
        if (slots[1].contains(x, y)) {
            setPointerFocus(false, 3, page);
            if (click) {
                host.onHaptic(HapticEngine.ACTION);
                host.onDismissRequested(DismissReason.CANCEL);
            }
            return;
        }
        if (slots[2].contains(x, y)) {
            setPointerFocus(false, 4, page);
            if (click) {
                if (isDirty()) applyDraft();
                else {
                    host.onHaptic(HapticEngine.ACTION);
                    host.onDismissRequested(DismissReason.DONE);
                }
            }
            return;
        }
        setPointerFocus(false, -1, page);
    }

    private boolean setSystemChoice(int row, boolean second) {
        if (row < 2 && usesHdmiOutputControls()) {
            return setHdmiMode(row == 1, second);
        }
        boolean current = row == 0 ? draft.dof == 3
                : row == 1 ? draft.is3d : !draft.single;
        return current == second || changeSystemChoice(row);
    }

    private void setPointerFocus(boolean toggle, int nextFocus, int nextPage) {
        setPointerFocus(toggle, nextFocus, nextPage, -1);
    }

    private void setPointerFocus(boolean toggle, int nextFocus, int nextPage,
            int nextHoverToken) {
        boolean changed = closeFocused || appsFocused || inputToggleFocused != toggle
                || focus != nextFocus || page != nextPage
                || pointerHoverToken != nextHoverToken;
        closeFocused = false;
        appsFocused = false;
        inputToggleFocused = toggle;
        focus = nextFocus;
        page = nextPage;
        pointerHoverToken = nextHoverToken;
        if (changed) render();
    }

    private static boolean inside(float x, float y, float left, float top,
            float right, float bottom) {
        return x >= left && x <= right && y >= top && y <= bottom;
    }

    private void applyWindowDraft(LaterChanges later) {applyWindowDraft(later,null);}
    private void applyWindowDraft(LaterChanges later,java.util.function.BooleanSupplier voiceValid) {
        WindowTarget target = selectedWindow();
        if (target == null) {
            putBack(later);
            statusMessage = "No app window is available";
            statusColor = ERROR;
            render();
            return;
        }
        if (!selectedWindowSupportsLayout(draftWindowLayout)) {
            putBack(later);
            showFixedWindowStatus();
            return;
        }
        applying = true;
        windowMenu = 0;
        windowLater = later;
        // AI 3D on for this window comes back once it reopens, unless an AI 3D change waits anyway.
        if (later.ai3dTarget == null && ai3dShown() && ai3dState(target) == Ai3dReadPolicy.ON) {
            later.ai3dTarget = target;
            later.ai3dOn = true;
            later.ai3dRestore = true;
            later.ai3dRestoreLayout = draftWindowLayout;
        }
        statusMessage = "Applying layout to " + compactLabel(target.label, 18);
        statusColor = WARNING;
        focus = 5;
        applyStartDisplayId = target.displayId;
        applyStartedAt = SystemClock.uptimeMillis();
        final int generation = ++applyGeneration;
        final int requestedLayout = draftWindowLayout;
        final WindowTarget requestedTarget = target;
        host.onHaptic(HapticEngine.HOLD);
        render();
        applyExecutor.execute(() -> {
            boolean accepted = (voiceValid==null || voiceValid.getAsBoolean())
                    && host.applyWindowLayout(requestedTarget, requestedLayout);
            // INAIR Space's native Single/Ultrawide action performs its own session
            // reconnect. Relaunching the activity here interrupts that transaction.
            if (accepted && !requestedTarget.ultraWideSupported) {
                SystemClock.sleep(420L);
                host.relaunchWindow(requestedTarget);
            }
            main.post(() -> {
                if (!visible || generation != applyGeneration) return;
                if (!accepted) {
                    applying = false;
                    // The bar's other choices wait again (the shape was refused before they could run).
                    if (windowLater != null) putBack(windowLater);
                    windowLater = null;
                    statusMessage = "INAIR rejected the window layout";
                    statusColor = ERROR;
                    render();
                    return;
                }
                scheduleWindowVerification(generation, requestedTarget, requestedLayout);
            });
        });
    }

    private void scheduleWindowVerification(int generation, WindowTarget target, int layout) {
        main.postDelayed(() -> verifyWindowApply(generation, target, layout), 500L);
    }

    private void verifyWindowApply(int generation, WindowTarget requestedTarget,
            int requestedLayout) {
        if (!visible || !applying || generation != applyGeneration) return;
        refreshWindowTargets(requestedTarget.displayId, true);
        WindowTarget updated = findUpdatedTarget(requestedTarget);
        long elapsed = SystemClock.uptimeMillis() - applyStartedAt;
        LaterChanges later = windowLater;
        if (updated != null && updated.layout() == requestedLayout) {
            actualWindowLayout = requestedLayout;
            draftWindowLayout = requestedLayout;
            String applied = compactLabel(updated.label, 18) + " shape applied";
            host.onResultReady("Window shape applied",
                    compactLabel(updated.label, 18) + " - "
                            + windowLayoutName(updated, requestedLayout));
            if (later != null && !later.isEmpty()) {
                // The bar's position and AI 3D now, for the reopened window; the popup closes after them.
                windowLater = null;
                statusMessage = applied;
                statusColor = WARNING;
                render();
                applyLaterChanges(later, false, null, SUCCESS, 1, applied);
                return;
            }
            windowLater = null;
            applying = false;
            statusMessage = applied;
            statusColor = SUCCESS;
            host.onHaptic(HapticEngine.ACTIVATE);
            render();
            main.postDelayed(() -> {
                if (visible && generation == applyGeneration && !applying) {
                    host.onDismissRequested(DismissReason.APPLIED);
                }
            }, 900L);
            return;
        }
        if (elapsed >= APPLY_TIMEOUT_MS) {
            windowLater = null;
            if (later != null && !later.isEmpty()) {
                applyLaterChanges(later, false, "Layout sent - reopen the app if needed", WARNING, 0, null);
                return;
            }
            applying = false;
            statusMessage = "Layout sent - reopen the app if needed";
            statusColor = WARNING;
            render();
            return;
        }
        statusMessage = "Waiting for the app window to resize";
        statusColor = WARNING;
        render();
        scheduleWindowVerification(generation, requestedTarget, requestedLayout);
    }

    /** This preference needs neither a mode transition nor a launcher restart. */
    // Speech uses the same draft checks, native transitions and readback as a deliberate popup action.
    boolean saveVoicePreference(float value,int timing){
        return WindowSceneControl.valid(value)&&WindowSceneControl.validTiming(timing)
                &&host.saveWindowDistanceRule(value,true,timing);
    }

    static boolean voiceLayoutAllowed(WindowTarget target,int layout,boolean multi){
        return target!=null && layout>=LAYOUT_PORTRAIT && layout<=LAYOUT_ULTRAWIDE
                && (target.ultraWideSupported ? multi&&(layout==LAYOUT_WIDE||layout==LAYOUT_ULTRAWIDE)
                    : target.layoutChangeSupported&&layout!=LAYOUT_ULTRAWIDE);
    }

    static int voiceTargetIndex(List<WindowTarget> open,String pkg,int focused,WindowTarget pinned){
        int match=VoiceWindow.NO_APP;
        for(int i=0;i<open.size();i++){
            WindowTarget window=open.get(i);
            if(window.taskId<0||window.displayId<=2||window.packageName.isEmpty())continue;
            if(pkg.isEmpty()?window.taskId!=focused:!pkg.equals(window.packageName))continue;
            if(match>=0)return VoiceWindow.DUPLICATE;
            match=i;
        }
        if(match>=0 && pinned!=null){
            WindowTarget now=open.get(match);
            if(now.taskId!=pinned.taskId||now.displayId!=pinned.displayId
                    ||!now.packageName.equals(pinned.packageName)||!now.componentName.equals(pinned.componentName))
                return VoiceWindow.STALE;
        }
        return match;
    }

    private void voiceStatus(String message,boolean ok){
        statusMessage=message;
        statusColor=ok?SUCCESS:WARNING;
        render();
    }

    void shortcutChoice(int slot, int action, java.util.function.BooleanSupplier current) {
        if (!visible || !ShortcutSlots.displayAction(action) || !ShortcutSlots.allowed(slot,action)
                || actual == null || !actual.readConfirmed || capabilities == null || !current.getAsBoolean()
                || actual.single != (ShortcutSlots.window(slot) == 1) || actual.is3d != (slot >= 2)) {
            if (visible) voiceStatus("Check the current display mode first",false);
            return;
        }
        // The current slot offers only the opposite format and Toggle. Use the same checked path as Voice.
        checkedChoice(slot >= 2 ? VoiceWindow.TWO : VoiceWindow.THREE, "", null, capabilities, current, true);
    }

    void voiceChoice(VoiceWindow op,String pkg,WindowTarget pinned,DisplayCapabilities expected,
                     java.util.function.BooleanSupplier current) {
        checkedChoice(op,pkg,pinned,expected,current,false);
    }

    private void checkedChoice(VoiceWindow op,String pkg,WindowTarget pinned,DisplayCapabilities expected,
            java.util.function.BooleanSupplier current, boolean shortcut){
        if(!visible||applying||movingWindow||applyingShapes||!current.getAsBoolean()
                ||pendingCapabilities!=null||awaitingDisplayRead||!expected.equals(capabilities)
                ||!capabilities.connected||!capabilities.xrClassificationKnown){
            if(visible)voiceStatus(VoiceWindow.problem(VoiceWindow.STALE),false);
            return;
        }
        if(op==VoiceWindow.DETECTED){
            if(hasResolutionLink())openResolutionPopup();
            else voiceStatus("Detected resolutions require wired HDMI or XR",false);
            return;
        }
        if(op==VoiceWindow.HIDDEN){page=PAGE_SECRET;focus=1;voiceStatus(pageStatus(),true);return;}
        if(actual==null||!actual.readConfirmed||actual.single!=draft.single){
            voiceStatus("Check the current display mode first",false);return;
        }
        if(op.shape()){
            int focused=op.named()?-1:host.focusedWindowTaskId();
            int index=voiceTargetIndex(windows,pkg,focused,pinned);
            if(index<0||pinned==null){voiceStatus(VoiceWindow.problem(index),false);return;}
            page=PAGE_WINDOW;
            selectWindow(index,false);
            if(!selectedWindowSupportsLayout(op.layout())){showFixedWindowStatus();return;}
            if(actualWindowLayout==op.layout()){voiceStatus("Window already has this shape",true);return;}
            draftWindowLayout=op.layout();
            applyWindowDraft(new LaterChanges(),()->current.getAsBoolean()
                    &&voiceTargetIndex(host.getAppWindows(),pkg,op.named()?-1:host.focusedWindowTaskId(),pinned)>=0
                    &&current.getAsBoolean());
            return;
        }
        boolean hdmi=usesHdmiOutputControls();
        boolean ok=switch(op){
            case FIXED,TRACK -> !hdmi&&capabilities.xrCapable&&setSystemChoice(0,op==VoiceWindow.TRACK);
            case TWO,THREE -> hdmi?setHdmiMode(op==VoiceWindow.THREE,RESOLUTION_4K.equals(actual.resolution))
                    : setSystemChoice(1,op==VoiceWindow.THREE);
            case SINGLE,MULTI -> setSystemChoice(2,op==VoiceWindow.MULTI);
            case SELECT_ON,SELECT_OFF -> {
                if(!selectionEnabled())yield false;
                draft.selection=op==VoiceWindow.SELECT_ON?1:0;
                yield true;
            }
            case HD,UHD -> {
                if(hdmi)yield setHdmiMode(actual.is3d,op==VoiceWindow.UHD);
                if(op!=VoiceWindow.HD||!supportsSecretChoice(actual.is3d,0))yield false;
                draft.resolution=RESOLUTION_1080;yield true;
            }
            case H2_HD,H2_WIDE,H2_4K,H3_HD,H3_WIDE,H3_4K -> {
                page=PAGE_SECRET;
                yield setSecretChoice(op.code>=16,(op.code-13)%3);
            }
            default -> false;
        };
        if(!ok||!current.getAsBoolean()){
            draft=actual.copy();regular3dSetupRequested=false;draftResolutionSource=null;
            voiceStatus("Setting unavailable on this display",false);return;
        }
        if(!isDirty()){voiceStatus("Already selected",true);return;}
        if(!selectionDirty())draftResolutionSource=capabilities;
        applyDraft(shortcut ? current : null);
    }

    private void applySelection() {
        if (!selectionEnabled() || applying) return;
        final DisplayCapabilities output = capabilities;
        final int revision = capabilityRevision;
        final int generation = ++applyGeneration;
        final int requested = draft.selection;
        final int device = actual.xrDeviceId;
        final int support = actual.xrSupport;
        final ModeState before = actual.copy();
        applying = true;
        focus = 5;
        statusMessage = "Saving Display Mode Selection";
        statusColor = PENDING;
        host.onHaptic(HapticEngine.HOLD);
        render();
        applyExecutor.execute(() -> {
            ModeState result = null;
            boolean confirmed = false;
            try {
                ModeState current = readState(true);
                if (current.readConfirmed && current.selection >= 0 && current.xrDeviceId == device
                        && current.xrSupport == support && output.equals(safeCapabilities())
                        && revision == capabilityRevision && generation == applyGeneration) {
                    boolean accepted = current.selection == requested || (modeBackend != null
                            ? modeBackend.writeSelection(requested) : writeSelection(requested));
                    result = readState(true);
                    confirmed = accepted && result.readConfirmed && result.selection == requested
                            && result.xrDeviceId == device && result.xrSupport == support
                            && output.equals(safeCapabilities());
                }
            } catch (RuntimeException unavailable) {
                // An uncertain write must be read back, never repeated automatically.
            }
            ModeState observed = result;
            boolean verified = confirmed;
            main.post(() -> {
                if (!visible || generation != applyGeneration) return;
                applyGeneration++;
                applying = false;
                boolean same = revision == capabilityRevision && output.equals(capabilities)
                        && pendingCapabilities == null && !awaitingDisplayRead;
                draft.selection = actual.selection;
                if (same && observed != null) refreshFromSystem(observed);
                if (!verified || !same) {
                    statusMessage = "Selection not confirmed - check INAIR Settings";
                    statusColor = WARNING;
                } else if (isDirty() && before.sameSettings(observed)) {
                    applyDraft();
                    return;
                } else {
                    statusMessage = isDirty() ? "Selection saved - review other changes" : "Display Mode Selection saved";
                    statusColor = isDirty() ? PENDING : SUCCESS;
                    host.onHaptic(HapticEngine.ACTIVATE);
                }
                render();
            });
        });
    }

    private boolean writeSelection(int value) {
        if (value != 0 && value != 1) return false;
        java.lang.Process process = null;
        try {
            process = new ProcessBuilder("/system/bin/settings", "put", "global", KEY_SELECTION,
                    Integer.toString(value)).redirectErrorStream(true).start();
            return process.waitFor(3, TimeUnit.SECONDS) && process.exitValue() == 0;
        } catch (IOException unavailable) {
            return false;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            if (process != null) process.destroy();
        }
    }

    private void applyDraft() { applyDraft(null); }

    private void applyDraft(java.util.function.BooleanSupplier guard) {
        if (!isDirty()) return;
        if (selectionDirty() && page != PAGE_SYSTEM) {
            statusMessage = "Apply Display Mode Selection on the Display tab first";
            statusColor = WARNING;
            render();
            return;
        }
        if (page == PAGE_SYSTEM && selectionDirty()) {
            applySelection();
            return;
        }
        if (draftResolutionSource != null && (pendingCapabilities != null
                || !draftResolutionSource.equals(capabilities)
                || !draftResolutionSource.equals(safeCapabilities()))) {
            draft = actual.copy();
            draftResolutionSource = null;
            statusMessage = "Display changed - reopen controls and try again";
            statusColor = WARNING;
            render();
            return;
        }
        if (requiresNative3dGuide(page == PAGE_SYSTEM, usesHdmiOutputControls(),
                actual != null && actual.is3d, draft != null && draft.is3d) && actual != null) {
            if (!draftSupported()) {
                statusMessage = "Selected mode is unavailable";
                statusColor = WARNING;
                render();
                return;
            }
            if (draft.single != actual.single) {
                statusMessage = "Apply Single/Multi-window separately before 3D setup";
                statusColor = WARNING;
                render();
                return;
            }
            statusMessage = "Awaiting INAIR 3D setup";
            statusColor = WARNING;
            render();
            host.onNative3dGuideRequested(draft.resolution);
            return;
        }
        if (page == PAGE_SYSTEM && usesHdmiOutputControls()) {
            draft.dof = 0;
        }
        if (!draftSupported()) {
            statusMessage = "Selected mode is unavailable on "
                    + capabilities.compactName();
            statusColor = WARNING;
            host.onHaptic(HapticEngine.ACTION);
            render();
            return;
        }
        applying = true;
        statusMessage = page == PAGE_SECRET
                ? "Applying hidden display mode" : "Applying INAIR system mode";
        statusColor = WARNING;
        focus = page == PAGE_SECRET ? 4 : 5;
        applyStartDisplayId = host.getTargetDisplayInfo()[0];
        applyStartedAt = SystemClock.uptimeMillis();
        final int generation = ++applyGeneration;
        final ModeState requested = draft.copy();
        final DisplayCapabilities requestedResolutionSource = draftResolutionSource;
        if (page == PAGE_SYSTEM && usesHdmiOutputControls()) {
            // INAIR's regular selector uses these exact profiles. Do not borrow
            // the hidden 3840x1080 profile or select a different advertised Hz.
            requested.resolution = RESOLUTION_4K.equals(requested.resolution)
                    ? RESOLUTION_4K : RESOLUTION_1080;
        }
        host.onHaptic(HapticEngine.HOLD);
        render();
        final boolean reconnect = usesHdmiOutputControls()
                && actual != null
                && !requested.resolution.equals(actual.resolution);
        final boolean dofOnly = isDofOnlyChange(actual, requested);
        final boolean trackingRequested = !usesHdmiOutputControls()
                && actual != null && actual.dof != 3 && requested.dof == 3;
        final ModeApplyRequest request = new ModeApplyRequest(generation, requested,
                page == PAGE_SECRET, usesHdmiOutputControls(), trackingRequested,
                applyStartDisplayId,
                applyStartedAt, page == PAGE_SECRET ? hiddenModeSummary(requested)
                        : systemModeSummary(requested));
        pendingModeApply = request;
        applyExecutor.execute(() -> {
            try {
                if (!isCurrentModeApply(request)) return;
                // Resolve vendor support before touching preferences. Never silently
                // fall back to the incomplete launcher-only resolution transition.
                java.lang.reflect.Method connectionMethod = modeBackend == null && reconnect
                        ? android.os.PowerManager.class.getMethod(
                                "setDisplayConnectionState", boolean.class) : null;
                if (modeBackend != null) modeBackend.prepare(reconnect);
                else if (reconnect && powerManager == null)
                    throw new IllegalStateException("Display connection service unavailable");
                if (!isCurrentModeApply(request)) return;
                if (requestedResolutionSource != null
                        && !requestedResolutionSource.equals(safeCapabilities()))
                    throw new IOException("Display changed before XR preferences could be applied");
                if (guard != null && !guard.getAsBoolean())
                    throw new IOException("Shortcut mode changed before applying");
                boolean written = modeBackend == null ? writeState(requested, dofOnly)
                        : modeBackend.write(requested.copy());
                if (!written) throw new IOException("Display preferences were not accepted");
                // Release the modal AND its input window before the native transition.
                // The immutable request survives that close, not the UI/draft/polling session.
                if (!releaseMenuForModeApply(request)) return;
                if (!isCurrentModeApply(request)) return;
                if (modeBackend != null) {
                    if (!dofOnly) modeBackend.transition(reconnect);
                } else if (reconnect) {
                    runDisplayConnectionCycle(
                            connected -> connectionMethod.invoke(powerManager, connected),
                            this::forceStopLauncher);
                    Log.i(TAG, "Completed native display connection cycle for " + requested.resolution);
                } else if (!dofOnly) {
                    forceStopLauncher();
                } else {
                    Log.i(TAG, "DoF preference saved without launcher restart; tracking unverified");
                }
                main.post(() -> scheduleVerification(request));
            } catch (Exception exception) {
                if (exception instanceof InterruptedException) Thread.currentThread().interrupt();
                Log.e(TAG, "Display Mode settings were rejected", exception);
                main.post(() -> failModeApply(request));
            }
        });
    }

    private boolean isCurrentModeApply(ModeApplyRequest request) {
        return pendingModeApply == request && request.generation == applyGeneration;
    }

    private boolean releaseMenuForModeApply(ModeApplyRequest request) throws Exception {
        java.util.concurrent.CountDownLatch released = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicBoolean proceed = new java.util.concurrent.atomic.AtomicBoolean();
        java.util.concurrent.atomic.AtomicBoolean cancelled = new java.util.concurrent.atomic.AtomicBoolean();
        main.post(() -> {
            try {
                if (cancelled.get() || !isCurrentModeApply(request) || !visible) return;
                host.onDismissRequested(DismissReason.APPLYING);
                request.released = !visible && isCurrentModeApply(request);
                proceed.set(request.released);
            } finally {
                released.countDown();
            }
        });
        if (!released.await(2L, TimeUnit.SECONDS)) {
            cancelled.set(true);
            throw new IOException("Window Controls release timed out");
        }
        if (!proceed.get() && isCurrentModeApply(request))
            throw new IOException("Window Controls input was not released");
        return proceed.get();
    }

    private void failModeApply(ModeApplyRequest request) {
        if (!isCurrentModeApply(request)) return;
        cancelPendingModeApply();
        if (!request.released && visible) {
            applying = false;
            statusMessage = "Could not change the INAIR display settings";
            statusColor = ERROR;
            render();
        } else {
            host.onBackgroundApplyResult("Display mode not confirmed",
                    "Check the display mode in INAIR Settings.", false);
        }
    }

    interface DisplayConnectionToggle { void set(boolean connected) throws Exception; }

    static void runDisplayConnectionCycle(DisplayConnectionToggle toggle, Runnable restart)
            throws Exception {
        // Even a disconnect call with an uncertain result must get a reconnect attempt.
        try {
            toggle.set(false);
            restart.run();
        } finally {
            android.os.SystemClock.sleep(500L);
            toggle.set(true);
        }
    }

    private void scheduleVerification(ModeApplyRequest request) {
        if (!isCurrentModeApply(request)) return;
        main.removeCallbacks(verifyModeApplyAction);
        main.postDelayed(verifyModeApplyAction, 650L);
    }

    private void verifyApply(ModeApplyRequest request) {
        if (!isCurrentModeApply(request) || !request.released) return;
        // Read fresh state off the UI/input thread, with one bounded request at a time.
        applyExecutor.execute(() -> {
            if (!isCurrentModeApply(request)) return;
            try {
                ModeState observed = readState();
                DisplayCapabilities output = safeCapabilities();
                int[] target = host.getTargetDisplayInfo();
                main.post(() -> completeModeVerification(request, observed, output, target));
            } catch (RuntimeException unavailable) {
                Log.w(TAG, "Display mode confirmation unavailable", unavailable);
                main.post(() -> completeModeVerification(request, null,
                        DisplayCapabilities.unavailable(), null));
            }
        });
    }

    private void completeModeVerification(ModeApplyRequest request, ModeState observed,
            DisplayCapabilities output, int[] target) {
        if (!isCurrentModeApply(request)) return;
        long elapsed = SystemClock.uptimeMillis() - request.startedAt;
        boolean targetReturned = target != null && target.length >= 3
                && target[0] > Display.DEFAULT_DISPLAY
                && (target[0] != request.startDisplayId || elapsed >= 2800L);
        boolean settingsMatch = observed != null && observed.readConfirmed
                && request.mode.sameSettings(observed);
        boolean confirmed = settingsMatch && targetReturned
                && (!request.hdmi || confirmsOutput(request.mode, output));
        if (confirmed || elapsed >= APPLY_TIMEOUT_MS) {
            cancelPendingModeApply();
            String title;
            String detail;
            if (confirmed) {
                title = request.trackingRequested ? "3DoF requested"
                        : request.hidden ? "Hidden display mode applied" : "Display mode applied";
                detail = request.trackingRequested
                        ? "Head tracking not verified. If inactive, reconnect your XR glasses."
                        : request.detail;
            } else {
                title = request.trackingRequested ? "3DoF not confirmed"
                        : "Display mode not confirmed";
                detail = !settingsMatch ? "Check the display mode in INAIR Settings."
                        : request.trackingRequested
                        ? "3DoF saved, but XR output was not confirmed. Reconnect your glasses."
                        : "Settings saved; display output was not confirmed. Check INAIR Settings.";
            }
            Log.i(TAG, confirmed ? request.trackingRequested
                    ? "3DoF setting confirmed after popup release; tracking unverified"
                    : "Display mode confirmed after popup release"
                    : "Display mode confirmation timed out; controls remain closed");
            if (confirmed) host.onHaptic(HapticEngine.ACTIVATE);
            host.onBackgroundApplyResult(title, detail, confirmed);
            return;
        }
        scheduleVerification(request);
    }

    static boolean confirmsOutput(ModeState mode, DisplayCapabilities output) {
        boolean fourK = RESOLUTION_4K.equals(mode.resolution);
        boolean dual = RESOLUTION_DUAL.equals(mode.resolution);
        return output != null && output.connected
                && output.currentWidth == (fourK || dual ? 3840 : 1920)
                && output.currentHeight == (fourK ? 2160 : 1080)
                && Math.abs(output.currentRefreshRate - (fourK ? 30 : 60)) <= 1;
    }

    private void refreshFromSystem(ModeState next) {
        if (applying || next.equals(actual) && next.readConfirmed == actual.readConfirmed
                && next.selection == actual.selection && next.xrDeviceId == actual.xrDeviceId
                && next.xrSupport == actual.xrSupport) return;
        ModeState before = actual;
        boolean newDevice = before.xrDeviceId != next.xrDeviceId || before.xrSupport != next.xrSupport;
        actual = next;
        if (!next.readConfirmed || newDevice || !before.readConfirmed || draft == null) {
            draft = next.copy();
            draftResolutionSource = null;
            regular3dSetupRequested = false;
            cancelArmedSelection(false);
        } else {
            // Follow Settings independently for each unedited control.
            if (!selectionShown() || before.selection < 0 || next.selection < 0
                    || draft.selection == before.selection) draft.selection = next.selection;
            if (draft.single == before.single) draft.single = next.single;
            if (draft.dof == before.dof) draft.dof = next.dof;
            if (draft.is3d == before.is3d && draft.resolution.equals(before.resolution)
                    && !regular3dSetupRequested) {
                draft.is3d = next.is3d;
                draft.resolution = next.resolution;
                draftResolutionSource = null;
            }
            draft.advanced3dSupported = next.advanced3dSupported;
            if (!draft.advanced3dSupported && !capabilities.xrCapable && !actual.is3d) draft.is3d = false;
        }
        if (before.selection != next.selection && page == PAGE_SYSTEM && (focus == XR_FOCUS || focus == 5))
            cancelArmedSelection(false);
        if (!selectionEnabled() || newDevice) clearSelectionFocus();
        if (page == PAGE_SYSTEM && !selectionArmed && !discardConfirmation) {
            statusMessage = !next.readConfirmed ? "Waiting for display settings"
                    : selectionShown() && next.selection < 0 ? "Display Mode Selection unavailable"
                    : isDirty() ? "System changes ready to apply" : "Live INAIR system state";
            statusColor = !next.readConfirmed || selectionShown() && next.selection < 0
                    ? WARNING : isDirty() ? PENDING : SUCCESS;
        }
        if (visible) render();
    }

    private DisplayCapabilities safeCapabilities() {
        try {
            DisplayCapabilities detected = host.getDisplayCapabilities();
            return detected == null ? DisplayCapabilities.unavailable() : detected;
        } catch (RuntimeException exception) {
            Log.w(TAG, "Could not read connected display capabilities", exception);
            return DisplayCapabilities.unavailable();
        }
    }

    private void refreshCapabilities(DisplayCapabilities next) {
        if (next == null) return;
        boolean wasAwaitingRead = awaitingDisplayRead;
        awaitingDisplayRead = false;
        if (next.equals(capabilities)) {
            boolean wasInitializing = pendingCapabilities != null;
            pendingCapabilities = null;
            if (visible && (wasInitializing || (wasAwaitingRead && page == PAGE_SYSTEM
                    && (selectionShown() || resolutionPopupOpen || hdmiResolutionNote() != null)))) render();
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (pendingCapabilities == null || !pendingCapabilities.equals(next)) {
            pendingCapabilities = next;
            pendingCapabilitiesSince = now;
            if (selectionShown()) {
                clearSelectionFocus();
                draft.selection = actual.selection;
                if (visible) render();
            }
            if (visible) render();
            return;
        }
        // INAIR can publish a temporary display classification while HDMI is
        // negotiating. Require the same capability set twice before replacing
        // the controls that are already visible.
        if (now - pendingCapabilitiesSince < 900L) return;
        draft.selection = actual.selection = -1;
        clearSelectionFocus();
        capabilities = pendingCapabilities;
        pendingCapabilities = null;
        if (!hasResolutionLink() && (resolutionPopupOpen || (page == PAGE_SYSTEM && focus == RESOLUTIONS_FOCUS))) {
            resolutionPopupOpen = false;
            focus = 0;
            cancelArmedSelection(false);
        }
        if (resolutionPopupOpen) resolutionOffset = Math.min(resolutionOffset, maxResolutionOffset());
        if (page == PAGE_SECRET) {
            cancelArmedSelection(false);
            pointerHoverToken = -1;
            if (!secretRowAvailable(focus)) focus = nextSecretFocus(focus, 1);
        }
        if (!applying && ((draftResolutionSource != null
                && !draftResolutionSource.equals(capabilities))
                || (isDirty() && !draftSupported()))) {
            draft = actual.copy();
            draftResolutionSource = null;
            statusMessage = "Options updated for " + capabilities.compactName();
            statusColor = WARNING;
        }
        if (visible) render();
    }

    private boolean draftSupported() {
        if (draft == null) return false;
        if (page == PAGE_SECRET) return supportsSecretChoice(draft.is3d, secretIndex(draft.resolution));
        if (page == PAGE_SYSTEM && usesHdmiOutputControls()) {
            boolean fourK = RESOLUTION_4K.equals(draft.resolution);
            return draft.dof == 0 && capabilities.connected
                    && capabilities.supports(fourK ? 3840 : 1920, fourK ? 2160 : 1080, fourK ? 30 : 60);
        }
        if (draft.dof == 3 && !supportsAdvanced3d()) return false;
        return supportsNativeResolution(draft.is3d, secretIndex(draft.resolution));
    }

    private void refreshWindowTargets(int preferredDisplayId, boolean preserveSelection) {
        WindowTarget previous = preserveSelection ? selectedWindow() : null;
        List<WindowTarget> next = host.getAppWindows();
        windows.clear();
        if (next != null) windows.addAll(next);
        int index = -1;
        if (previous != null) index = findTargetIndex(previous);
        if (index < 0) {
            for (int i = 0; i < windows.size(); i++) {
                if (windows.get(i).displayId == preferredDisplayId) {
                    index = i;
                    break;
                }
            }
        }
        if (index < 0 && !windows.isEmpty()) index = 0;
        selectWindow(index, !preserveSelection);
        returnToDisplayIfWindowUnavailable();
    }

    private boolean returnToDisplayIfWindowUnavailable() {
        if (page != PAGE_WINDOW || isWindowPageAvailable()) return false;
        page = PAGE_SYSTEM;
        focus = 0;
        targetPickerOpen = false;
        pickerIndex = 0;
        pointerHoverTab = -1;
        pointerHoverToken = -1;
        clearPickerHover();
        // The disabled Window tab communicates this state. Once we return to
        // Display, do not leak a window-specific footer into the display controls.
        statusMessage = pageStatus();
        statusColor = SUCCESS;
        Log.i(TAG, "Window page disabled; returned to Display because no app window exists");
        return true;
    }

    /**
     * Opens the App windows list with the D-pad on its first row (the Target window keeps its own picked look). What
     * the bar has waiting for the Target window (shape, position, AI 3D) shows in its row too.
     */
    private int frontWindowIndex() {
        if (frontTaskId < 0) return -1;
        for (int i = 0; i < windows.size(); i++) if (windows.get(i).taskId == frontTaskId) return i;
        return -1;
    }

    private void openTargetPicker() {
        frontTaskId = isMultiWindowMode() ? -1 : host.focusedWindowTaskId();
        int front = frontWindowIndex();
        if (front > 0) {
            WindowTarget selected = selectedWindow();
            windows.add(0, windows.remove(front));
            selectedWindowIndex = findTargetIndex(selected);
        }
        pickerOffset = 0;
        pickerIndex = 0;
        targetPickerOpen = true;
        pickerCloseFocused = false;
        closeAllFocused = false;
        applyShapesFocused = false;
        pickerColumn = LIST_NAME;
        positionMenuWindow = -1;
        shapeMenuWindow = -1;
        windowMenu = 0;
        pendingShapes.clear();
        WindowTarget selected = selectedWindow();
        if (selected != null && isWindowDirty()) pendingShapes.put(listKey(selected), draftWindowLayout);
        barPendingPositions.clear();
        barPendingPositions.putAll(pendingPositions);
        barAi3dPending = ai3dPending;
        barAi3dWantedKey = ai3dWantedKey;
        pickerNotice = null;
        clearPickerHover();
        if (isMultiWindowMode()) {
            loadListPositions();
            refreshAi3d(new ArrayList<>(windows));
        }
        host.onHaptic(HapticEngine.ACTION);
        render();
    }

    private void closeTargetPicker() {
        pickerTouchCandidate = pickerDragging = false;
        targetPickerOpen = false;
        pickerCloseFocused = false;
        closeAllFocused = false;
        applyShapesFocused = false;
        pickerColumn = LIST_NAME;
        positionMenuWindow = -1;
        shapeMenuWindow = -1;
        clearPickerHover();
        disarmCloseAll();
        pickerNotice = null;
        // Choices made in the list but not applied go with it: the bar keeps what it had waiting for its window.
        pendingShapes.clear();
        pendingPositions.clear();
        pendingPositions.putAll(barPendingPositions);
        ai3dPending = barAi3dPending;
        ai3dWantedKey = barAi3dWantedKey;
        clearBarSnapshot();
        dropPendingForOtherWindows();
        // An Apply under way keeps going; its result shows in the Window tab's status line.
        releasePickerIcons();
    }

    private void clearBarSnapshot() {
        barPendingPositions.clear();
        barAi3dPending = false;
        barAi3dWantedKey = AI3D_NONE;
    }

    /** Outside the list the waiting position and AI 3D belong to the Target window; another window's are dropped. */
    private void dropPendingForOtherWindows() {
        WindowTarget selected = selectedWindow();
        int key = selected == null ? AI3D_NONE : listKey(selected);
        java.util.Iterator<Integer> keys = pendingPositions.keySet().iterator();
        while (keys.hasNext()) {
            int owner = keys.next();
            if (key == AI3D_NONE || owner != key) keys.remove();
        }
        if (ai3dPending && (key == AI3D_NONE
                || ai3dWantedKey != key && !(ai3dWantedKey == AI3D_NONE && ai3dOnKey() == key))) {
            ai3dPending = false;
            ai3dWantedKey = AI3D_NONE;
        }
        pendingOwnerKey = key;
    }

    private void resetPickerClose() {
        pointerHoverPickerClose = -1;
        pickerCloseFocused = false;
        closingWindow = false;
        closingTarget = null;
        closeAllFocused = false;
        pointerHoverCloseAll = false;
        closingAll = false;
        disarmCloseAll();
        pickerNotice = null;
        applyShapesFocused = false;
        pickerColumn = LIST_NAME;
        positionMenuWindow = -1;
        shapeMenuWindow = -1;
        clearPickerHover();
        applyingShapes = false;
        shapeApplyGeneration++;
        movingWindow = false;
        movingTarget = null;
        pendingShapes.clear();
        pendingPositions.clear();
        ai3dPending = false;
        ai3dWantedKey = AI3D_NONE;
        clearBarSnapshot();
        windowLater = null;
        listPositions.clear();
        listPinnedNow.clear();
    }

    /** A window's key in the list's maps (its task; a window without one by its display). */
    private static int listKey(WindowTarget target) {
        return target.taskId >= 0 ? target.taskId : -1000 - target.displayId;
    }

    private void loadListPositions() {
        listPositions.clear();
        listPinnedNow.clear();
        for (WindowTarget target : windows) {
            int rule;
            boolean now;
            try {
                rule = host.lastKnownPosition(target);
                now = host.pinnedNow(target);
            } catch (RuntimeException failure) {
                rule = WindowPositionRules.DEFAULT;
                now = false;
            }
            listPositions.put(listKey(target), rule);
            if (now) listPinnedNow.add(listKey(target));
        }
    }

    /** INAIR's pinned window changed (the helper's log stream): an open App windows list shows it at once. */
    void pinsChanged() {
        if (!visible || movingWindow) return;
        loadListPositions();
        render();
    }

    /** INAIR reports this listed window pinned at the top center now. */
    private boolean pinnedNow(WindowTarget target) {
        return listPinnedNow.contains(listKey(target));
    }

    private int listPosition(WindowTarget target) {
        Integer rule = listPositions.get(listKey(target));
        return rule == null ? WindowPositionRules.DEFAULT : rule;
    }

    /**
     * The shapes a window's menu offers: Portrait, Landscape, Widescreen; INAIR Space's PC stream adds Ultrawide (its
     * Portrait and Landscape rows are dimmed: the stream takes only Widescreen or Ultrawide). No other window has
     * Ultrawide.
     */
    private static int[] shapeChoices(WindowTarget target) {
        return target != null && target.ultraWideSupported
                ? new int[]{LAYOUT_PORTRAIT, LAYOUT_LANDSCAPE, LAYOUT_WIDE, LAYOUT_ULTRAWIDE}
                : new int[]{LAYOUT_PORTRAIT, LAYOUT_LANDSCAPE, LAYOUT_WIDE};
    }

    /** Why a stream menu row is dimmed, in place of its size line; null for any other row. */
    private String streamRowNote(WindowTarget target, int layout) {
        if (target == null || !target.ultraWideSupported || supportsWindowLayout(target, layout)) return null;
        if (layout == LAYOUT_PORTRAIT || layout == LAYOUT_LANDSCAPE) return "Not in the PC stream";
        return isMultiWindowMode() ? null : "Needs Multi-window";
    }

    static final String STREAM_SHAPES_NOTICE = "The PC stream offers Widescreen or Ultrawide";

    /** A window whose shape can change at all (otherwise its dropdown shows the shape without a chevron). */
    private static boolean shapeChangeable(WindowTarget target) {
        return target != null && (target.layoutChangeSupported || target.ultraWideSupported);
    }

    // ---- AI 3D ----------------------------------------------------------------------------------------------------

    /** The AI 3D buttons show only in a confirmed 3D display mode. */
    private boolean ai3dShown() {
        return threeDDisplay == 1;
    }

    /** AI 3D works for this app (not Toolkit, Settings or INAIR's own apps). */
    private boolean ai3dSupported(WindowTarget target) {
        return target != null && !isToolkit(target) && !Ai3dRules.excluded(target.packageName);
    }

    private int ai3dState(WindowTarget target) {
        Integer state = target == null ? null : ai3dStates.get(listKey(target));
        return state == null ? Ai3dReadPolicy.UNKNOWN : state;
    }

    private static int knownAi3d(int observed) {
        return observed == Ai3dReadPolicy.ON || observed == Ai3dReadPolicy.OFF ? observed : Ai3dReadPolicy.UNKNOWN;
    }

    /** Reads the display mode and, in 3D display mode, each window's AI 3D from INAIR, one window at a time. */
    private void refreshAi3d(List<WindowTarget> targets) {
        final int generation = ++ai3dGeneration;
        final int poll = pollGeneration;
        try {
            ai3dExecutor.execute(() -> {
                int mode;
                try { mode = host.readThreeDDisplay(); } catch (RuntimeException failure) { mode = -1; }
                final int observedMode = mode;
                main.post(() -> {
                    if (!visible || poll != pollGeneration || generation != ai3dGeneration) return;
                    // In 3D display mode a window not read yet shows "checking" until its read arrives (posted after this).
                    for (WindowTarget target : targets) {
                        if (observedMode == 1 && ai3dSupported(target) && !ai3dStates.containsKey(listKey(target)))
                            ai3dStates.put(listKey(target), AI3D_CHECKING);
                    }
                    if (threeDDisplay != observedMode) {
                        threeDDisplay = observedMode;
                        Log.i(TAG, "Window Controls 3D display mode=" + observedMode);
                        render();
                    }
                });
                if (mode != 1) return;
                for (WindowTarget target : targets) {
                    if (!ai3dSupported(target)) continue;
                    int state;
                    try { state = host.readAi3d(target); } catch (RuntimeException failure) { state = Ai3dReadPolicy.UNKNOWN; }
                    final int observed = knownAi3d(state);
                    main.post(() -> {
                        if (!visible || poll != pollGeneration || generation != ai3dGeneration
                                || ai3dBusyKey == listKey(target)) return;
                        ai3dStates.put(listKey(target), observed);
                        render();
                    });
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException stopped) { /* Shutting down. */ }
    }

    /**
     * A tap on a window's AI 3D button picks a change that waits for Apply (blue) instead of sending it at once.
     * INAIR keeps AI 3D on for one window at a time: turning it on for one shows the window that has it now turning
     * off, and another tap goes back to how INAIR has it.
     */
    private void toggleAi3d(WindowTarget target) {
        if (!ai3dShown() || target == null) return;
        String name = compactLabel(target.label, 20);
        if (!ai3dSupported(target)) {
            ai3dNotice("AI 3D doesn't work for " + name, WARNING);
            host.onHaptic(HapticEngine.TICK);
            render();
            return;
        }
        if (ai3dBusyKey != Integer.MIN_VALUE || applying || applyingShapes || movingWindow
                || ai3dState(target) == AI3D_CHECKING) {
            host.onHaptic(HapticEngine.TICK);
            return;
        }
        boolean shownOn = shownAi3d(target) == Ai3dReadPolicy.ON;
        int nowKey = ai3dOnKey();
        int key = listKey(target);
        ai3dWantedKey = shownOn ? AI3D_NONE : key;
        ai3dPending = ai3dWantedKey != nowKey;
        WindowTarget losing = !shownOn && nowKey != AI3D_NONE && nowKey != key ? windowWithKey(nowKey) : null;
        String losingName = losing == null ? null : compactLabel(losing.label, 16);
        if (targetPickerOpen) {
            pickerNotice = losingName != null ? "Only one window can have AI 3D - " + losingName + " turns off" : null;
        } else {
            statusMessage = !ai3dPending ? (shownOn ? "AI 3D stays off" : "AI 3D stays on")
                    : losingName != null ? "AI 3D moves here from " + losingName + " - tap Apply changes"
                    : (shownOn ? "AI 3D off" : "AI 3D on") + " - tap Apply changes";
            statusColor = ai3dPending ? PENDING : SECONDARY;
            if (!pointerActive && ai3dPending) focus = 5;
        }
        host.onHaptic(HapticEngine.ACTION);
        render();
    }

    /** The App windows list says it in its hint line; the Window tab in its status line. */
    private void ai3dNotice(String message, int color) {
        if (targetPickerOpen) {
            pickerNotice = message;
        } else {
            statusMessage = message;
            statusColor = color;
        }
    }

    private WindowTarget windowWithKey(int key) {
        for (WindowTarget target : windows) if (listKey(target) == key) return target;
        return null;
    }

    private int pendingPosition(WindowTarget target) {
        Integer rule = target == null ? null : pendingPositions.get(listKey(target));
        return rule == null ? -1 : rule;
    }

    /** The window INAIR reports AI 3D on for now (AI3D_NONE when none). */
    private int ai3dOnKey() {
        for (WindowTarget target : windows) if (ai3dState(target) == Ai3dReadPolicy.ON) return listKey(target);
        return AI3D_NONE;
    }

    /** What a window's AI 3D button shows: what INAIR reports, or the change waiting for Apply. */
    private int shownAi3d(WindowTarget target) {
        if (!ai3dPending || target == null) return ai3dState(target);
        return listKey(target) == ai3dWantedKey ? Ai3dReadPolicy.ON : Ai3dReadPolicy.OFF;
    }

    /** The window's AI 3D button shows a change that waits for Apply. */
    private boolean ai3dWaits(WindowTarget target) {
        return ai3dPending && target != null
                && (listKey(target) == ai3dWantedKey) != (ai3dState(target) == Ai3dReadPolicy.ON);
    }

    /** An AI 3D change waits (only while the buttons show: in 3D display mode). */
    private boolean ai3dChangeWaits() {
        return ai3dPending && ai3dShown();
    }

    private int pendingPositionCount() {
        int count = 0;
        for (WindowTarget target : windows) if (pendingPosition(target) >= 0) count++;
        return count;
    }

    /** What the list's Apply sends: picked shapes, positions and the AI 3D change (one, however many buttons it turns). */
    private int pendingChangeCount() {
        return pendingShapeCount() + pendingPositionCount() + (ai3dChangeWaits() ? 1 : 0);
    }

    /** The bar's position or AI 3D for the Target window waits for the Window tab's Apply changes. */
    private boolean barPending() {
        WindowTarget target = selectedWindow();
        return target != null && (pendingPosition(target) >= 0 || ai3dChangeWaits());
    }

    /**
     * What Apply sends after any shapes, in this order: positions (Center, Bottom center, then Top center so its pin
     * stays), then one AI 3D change. Kept as the windows were when Apply was tapped; a new shape can reopen a window,
     * so each one is found again before its change is sent.
     */
    private static final class LaterChanges {
        final List<WindowTarget> moveTargets = new ArrayList<>();
        final List<Integer> moveRules = new ArrayList<>();
        WindowTarget ai3dTarget;
        boolean ai3dOn, ai3dRestore;
        int ai3dRestoreLayout = -1;
        // Filled in as they are sent.
        final List<WindowTarget> moved = new ArrayList<>();
        final List<Integer> movedRules = new ArrayList<>();
        boolean[] moveResults = new boolean[0];
        int missing;
        WindowTarget ai3dSent;
        int ai3dResult = Ai3dReadPolicy.UNKNOWN;
        final List<WindowTarget> wereOn = new ArrayList<>();
        int[] others = new int[0];

        boolean isEmpty() {
            return moveTargets.isEmpty() && ai3dTarget == null;
        }
    }

    /** Takes the waiting positions and AI 3D change for Apply. */
    private LaterChanges takeLaterChanges() {
        LaterChanges later = new LaterChanges();
        int[] order = {WindowPositionRules.CENTER, WindowPositionRules.BOTTOM_CENTER, WindowPositionRules.TOP_CENTER};
        for (int rule : order) {
            for (WindowTarget target : windows) {
                if (pendingPosition(target) != rule) continue;
                later.moveTargets.add(target);
                later.moveRules.add(rule);
            }
        }
        if (ai3dChangeWaits()) {
            later.ai3dOn = ai3dWantedKey != AI3D_NONE;
            later.ai3dTarget = windowWithKey(later.ai3dOn ? ai3dWantedKey : ai3dOnKey());
        }
        pendingPositions.clear();
        ai3dPending = false;
        ai3dWantedKey = AI3D_NONE;
        return later;
    }

    /** Apply couldn't start (its shape was refused): the choices wait again. */
    private void putBack(LaterChanges later) {
        if (later == null) return;
        for (int i = 0; i < later.moveTargets.size(); i++)
            pendingPositions.put(listKey(later.moveTargets.get(i)), later.moveRules.get(i));
        if (later.ai3dTarget != null && !later.ai3dRestore) {
            ai3dPending = true;
            ai3dWantedKey = later.ai3dOn ? listKey(later.ai3dTarget) : AI3D_NONE;
        }
    }

    /**
     * Sends the positions and the AI 3D change off the main thread, after any shapes, to the windows as they are now
     * (a new shape may have reopened them). The result goes in the status line, and in the list's hint line.
     */
    private void applyLaterChanges(LaterChanges later, boolean fromList, String shapeProblem, int shapeProblemColor,
            int shapesDone, String shapeMessage) {
        for (int i = 0; i < later.moveTargets.size(); i++) {
            WindowTarget now = findUpdatedTarget(later.moveTargets.get(i));
            if (now == null) {
                later.missing++;
            } else {
                later.moved.add(now);
                later.movedRules.add(later.moveRules.get(i));
            }
        }
        WindowTarget ai3d = later.ai3dTarget == null ? null : findUpdatedTarget(later.ai3dTarget);
        // AI 3D comes back after a new shape only if the shape took.
        if (ai3d != null && (!ai3dShown() || later.ai3dRestore && ai3d.layout() != later.ai3dRestoreLayout)) ai3d = null;
        later.ai3dSent = ai3d;
        if (ai3d != null && later.ai3dOn) {
            for (WindowTarget other : windows) {
                if (other != ai3d && ai3dState(other) == Ai3dReadPolicy.ON) later.wereOn.add(other);
            }
        }
        final int poll = pollGeneration;
        if (later.moved.isEmpty() && ai3d == null) {
            finishLaterChanges(later, fromList, shapeProblem, shapeProblemColor, shapesDone, shapeMessage, poll);
            return;
        }
        movingWindow = true;
        movingTarget = null;
        if (ai3d != null) {
            ai3dBusyKey = listKey(ai3d);
            ai3dStates.put(ai3dBusyKey, AI3D_CHECKING);
        }
        render();
        try {
            applyExecutor.execute(() -> {
                boolean[] results = new boolean[later.moved.size()];
                for (int i = 0; i < results.length; i++) {
                    try {
                        results[i] = host.moveWindow(later.moved.get(i), later.movedRules.get(i));
                    } catch (RuntimeException failure) {
                        Log.w(TAG, "Window move failed", failure);
                    }
                }
                later.moveResults = results;
                WindowTarget sent = later.ai3dSent;
                if (sent != null) {
                    int result;
                    try { result = host.setAi3d(sent, later.ai3dOn); } catch (RuntimeException failure) { result = Ai3dReadPolicy.UNKNOWN; }
                    later.ai3dResult = result;
                    int[] others = new int[later.wereOn.size()];
                    for (int i = 0; i < others.length; i++) {
                        try { others[i] = host.readAi3d(later.wereOn.get(i)); } catch (RuntimeException failure) { others[i] = Ai3dReadPolicy.UNKNOWN; }
                    }
                    later.others = others;
                }
                main.post(() -> finishLaterChanges(later, fromList, shapeProblem, shapeProblemColor, shapesDone,
                        shapeMessage, poll));
            });
        } catch (java.util.concurrent.RejectedExecutionException stopped) {
            movingWindow = false;
            ai3dBusyKey = Integer.MIN_VALUE;
        }
    }

    private void finishLaterChanges(LaterChanges later, boolean fromList, String shapeProblem, int shapeProblemColor,
            int shapesDone, String shapeMessage, int poll) {
        if (poll != pollGeneration) return;
        movingWindow = false;
        ai3dBusyKey = Integer.MIN_VALUE;
        if (!visible) return;
        loadListPositions();
        String problem = shapeProblem;
        int problemColor = shapeProblemColor;
        int done = shapesDone;
        String single = shapesDone == 1 ? shapeMessage : null;
        int failed = later.missing;
        String failedName = null;
        for (int i = 0; i < later.moved.size(); i++) {
            String name = compactLabel(later.moved.get(i).label, 18);
            if (i < later.moveResults.length && later.moveResults[i]) {
                done++;
                int rule = later.movedRules.get(i);
                single = rule == WindowPositionRules.TOP_CENTER ? name + " pinned at the top center"
                        : rule == WindowPositionRules.BOTTOM_CENTER ? name + " moved to the bottom center"
                        : name + " centered";
            } else {
                failed++;
                if (failedName == null) failedName = name;
            }
        }
        Log.i(TAG, "Window Controls applied moves=" + later.moved.size() + " failed=" + failed);
        if (problem == null && failed > 0) {
            problem = failed == 1 && failedName != null ? "Couldn't move " + failedName
                    : "Couldn't move " + failed + " windows";
            problemColor = WARNING;
        }
        WindowTarget ai3d = later.ai3dSent;
        if (problem == null && ai3d == null && later.ai3dTarget != null && !later.ai3dRestore) {
            problem = "Couldn't change AI 3D for " + compactLabel(later.ai3dTarget.label, 18);
            problemColor = WARNING;
        }
        if (ai3d != null) {
            int result = later.ai3dResult;
            ai3dStates.put(listKey(ai3d), knownAi3d(result));
            String movedFrom = null;
            for (int i = 0; i < later.wereOn.size() && i < later.others.length; i++) {
                ai3dStates.put(listKey(later.wereOn.get(i)), knownAi3d(later.others[i]));
                if (later.ai3dOn && result == Ai3dReadPolicy.ON && later.others[i] == Ai3dReadPolicy.OFF)
                    movedFrom = compactLabel(later.wereOn.get(i).label, 16);
            }
            Log.i(TAG, "Window Controls AI3D on=" + later.ai3dOn + " restore=" + later.ai3dRestore
                    + " observed=" + result + " moved=" + (movedFrom != null));
            String name = compactLabel(ai3d.label, 18);
            int wanted = later.ai3dOn ? Ai3dReadPolicy.ON : Ai3dReadPolicy.OFF;
            if (result == wanted) {
                if (!later.ai3dRestore) {
                    done++;
                    single = movedFrom != null ? "AI 3D moved from " + movedFrom + " to " + name
                            : later.ai3dOn ? "AI 3D on for " + name : "AI 3D off for " + name;
                }
            } else if (problem == null) {
                problem = later.ai3dRestore ? "AI 3D didn't come back on for " + name
                        : ai3dProblem(result, later.ai3dOn, name);
                problemColor = WARNING;
            }
        }
        if (fromList) applyingShapes = false;
        else applying = false;
        if (problem != null) {
            statusMessage = problem;
            statusColor = problemColor;
            if (targetPickerOpen) pickerNotice = problem;
            host.onHaptic(HapticEngine.TICK);
        } else {
            statusMessage = done == 1 && single != null ? single : done > 1 ? done + " changes applied"
                    : "Changes applied";
            statusColor = SUCCESS;
            host.onHaptic(HapticEngine.ACTIVATE);
            if (!fromList) {
                // As after a new shape: the popup closes a moment after it says so.
                if (shapesDone == 0) host.onResultReady("Window changes applied", statusMessage);
                final int generation = applyGeneration;
                main.postDelayed(() -> {
                    if (visible && generation == applyGeneration && !applying) {
                        host.onDismissRequested(DismissReason.APPLIED);
                    }
                }, 900L);
            }
        }
        render();
    }

    private static String ai3dProblem(int result, boolean on, String name) {
        return result == Ai3dReadPolicy.REQUIRES_3D ? "AI 3D needs 3D display mode"
                : result == Ai3dReadPolicy.DENIED ? "AI 3D doesn't work for " + name
                : result == Ai3dReadPolicy.BUSY ? "AI 3D is busy - try again"
                : result == Ai3dReadPolicy.UNSUPPORTED ? "AI 3D isn't supported on this firmware"
                : result == Ai3dReadPolicy.ON || result == Ai3dReadPolicy.OFF
                        ? (on ? "INAIR kept AI 3D off for " : "INAIR kept AI 3D on for ") + name
                : "Couldn't confirm AI 3D for " + name;
    }

    private int pendingShape(WindowTarget target) {
        Integer layout = pendingShapes.get(listKey(target));
        return layout == null ? -1 : layout;
    }

    private int pendingShapeCount() {
        int count = 0;
        for (WindowTarget target : windows) {
            int layout = pendingShape(target);
            if (layout >= 0 && layout != target.layout()) count++;
        }
        return count;
    }

    /** Opens a row's shape menu on the shape it shows (picked, else now). A locked window says so instead. */
    private void openShapeMenu(int index) {
        if (applyingShapes || index < 0 || index >= windows.size()) return;
        WindowTarget target = windows.get(index);
        if (!shapeChangeable(target)) {
            pickerNotice = "Shape can't be changed for " + compactLabel(target.label, 20);
            host.onHaptic(HapticEngine.TICK);
            render();
            return;
        }
        int shown = pendingShape(target) >= 0 ? pendingShape(target) : target.layout();
        int[] choices = shapeChoices(target);
        shapeMenuFocus = 0;
        for (int i = 0; i < choices.length; i++) if (choices[i] == shown) shapeMenuFocus = i;
        shapeMenuWindow = index;
        pointerHoverShapeItem = -1;
        pickerNotice = null;
        host.onHaptic(HapticEngine.ACTION);
        render();
    }

    /**
     * A choice in a row's shape menu: blue until Apply, or its shape now (which clears the pick). One the window can't
     * take says so in the hint line.
     */
    private void chooseListShape(int index, int layout) {
        shapeMenuWindow = -1;
        pointerHoverShapeItem = -1;
        if (applyingShapes || index < 0 || index >= windows.size()) { render(); return; }
        WindowTarget target = windows.get(index);
        if (!supportsWindowLayout(target, layout)) {
            pickerNotice = !target.ultraWideSupported ? "Shape can't be changed for " + compactLabel(target.label, 20)
                    : layout == LAYOUT_PORTRAIT || layout == LAYOUT_LANDSCAPE ? STREAM_SHAPES_NOTICE
                    : "Session layouts require Multi-window mode";
            host.onHaptic(HapticEngine.TICK);
            render();
            return;
        }
        pickerNotice = null;
        if (layout == target.layout()) pendingShapes.remove(listKey(target));
        else pendingShapes.put(listKey(target), layout);
        host.onHaptic(HapticEngine.ACTION);
        render();
    }

    /**
     * Applies everything the list has waiting, off the main thread and in order: shapes first (they reopen the app, as
     * on the Window tab), then positions, then the AI 3D change, on the windows as they are after the new shapes.
     */
    private void applyPendingShapes() {
        if (!visible || applyingShapes || applying || closingWindow || movingWindow) return;
        List<WindowTarget> targets = new ArrayList<>();
        List<Integer> layouts = new ArrayList<>();
        for (WindowTarget target : windows) {
            int layout = pendingShape(target);
            if (layout >= 0 && layout != target.layout() && supportsWindowLayout(target, layout)) {
                targets.add(target);
                layouts.add(layout);
            }
        }
        // The bar's shape for the Target window follows what the list applies (or put back to how it is).
        WindowTarget selected = selectedWindow();
        if (selected != null) {
            int picked = pendingShape(selected);
            draftWindowLayout = picked >= 0 ? picked : actualWindowLayout;
        }
        pendingShapes.clear();
        LaterChanges later = takeLaterChanges();
        clearBarSnapshot();  // Closing the list afterwards brings nothing back.
        int count = targets.size();
        if (count == 0 && later.isEmpty()) {
            render();
            return;
        }
        // AI 3D on for a window getting a new shape comes back once it reopens, unless an AI 3D change waits anyway.
        if (later.ai3dTarget == null && ai3dShown()) {
            for (int i = 0; i < count; i++) {
                if (ai3dState(targets.get(i)) != Ai3dReadPolicy.ON) continue;
                later.ai3dTarget = targets.get(i);
                later.ai3dOn = true;
                later.ai3dRestore = true;
                later.ai3dRestoreLayout = layouts.get(i);
                break;
            }
        }
        int total = count + later.moveTargets.size() + (later.ai3dTarget != null && !later.ai3dRestore ? 1 : 0);
        applyingShapes = true;
        pickerNotice = null;
        cancelArmedSelection(false);
        statusMessage = total == count ? (count == 1 ? "Applying the shape to " + compactLabel(targets.get(0).label, 18)
                : "Applying " + count + " shapes")
                : total == 1 ? "Applying the change" : "Applying " + total + " changes";
        statusColor = WARNING;
        host.onHaptic(HapticEngine.HOLD);
        render();
        if (count == 0) {
            applyLaterChanges(later, true, null, SUCCESS, 0, null);
            return;
        }
        final int generation = ++shapeApplyGeneration;
        final int poll = pollGeneration;
        final long started = SystemClock.uptimeMillis();
        try {
            applyExecutor.execute(() -> {
                boolean[] accepted = new boolean[count];
                for (int i = 0; i < count; i++) {
                    WindowTarget target = targets.get(i);
                    try {
                        accepted[i] = host.applyWindowLayout(target, layouts.get(i));
                        // As the Window tab: INAIR Space reconnects its own session; other apps relaunch.
                        if (accepted[i] && !target.ultraWideSupported) {
                            SystemClock.sleep(420L);
                            host.relaunchWindow(target);
                        }
                    } catch (RuntimeException failure) {
                        Log.w(TAG, "Window list shape failed", failure);
                    }
                }
                main.post(() -> verifyListShapes(generation, poll, targets, layouts, accepted, later, started));
            });
        } catch (java.util.concurrent.RejectedExecutionException stopped) {
            applyingShapes = false;
        }
    }

    private void verifyListShapes(int generation, int poll, List<WindowTarget> targets, List<Integer> layouts,
            boolean[] accepted, LaterChanges later, long started) {
        if (!visible || poll != pollGeneration || generation != shapeApplyGeneration || !applyingShapes) return;
        // The list holds its windows while open; read them again to see the new shapes.
        WindowTarget previous = selectedWindow();
        boolean hadPendingWindowChange = isWindowDirty();
        int pendingLayout = draftWindowLayout;
        refreshWindowTargets(actionDisplayId, true);
        if (hadPendingWindowChange && previous != null && findTargetIndex(previous) == selectedWindowIndex)
            draftWindowLayout = pendingLayout;
        if (pickerIndex >= windows.size()) pickerIndex = Math.max(0, windows.size() - 1);
        if (windows.isEmpty()) {
            applyingShapes = false;
            closeTargetPicker();
            render();
            return;
        }
        int rejected = 0, done = 0, waiting = 0;
        for (int i = 0; i < targets.size(); i++) {
            if (!accepted[i]) { rejected++; continue; }
            WindowTarget updated = findUpdatedTarget(targets.get(i));
            if (updated != null && updated.layout() == layouts.get(i)) done++; else waiting++;
        }
        long elapsed = SystemClock.uptimeMillis() - started;
        if (waiting > 0 && elapsed < APPLY_TIMEOUT_MS) {
            statusMessage = "Waiting for the app windows to resize";
            statusColor = WARNING;
            render();
            main.postDelayed(() -> verifyListShapes(generation, poll, targets, layouts, accepted, later, started),
                    500L);
            return;
        }
        Log.i(TAG, "Window list shapes: applied=" + done + " waiting=" + waiting + " rejected=" + rejected);
        String problem = null, message = null;
        int problemColor = SUCCESS;
        if (rejected > 0) {
            problem = rejected == targets.size() ? "INAIR rejected the window shape"
                    : "INAIR rejected " + rejected + " of " + targets.size() + " shapes";
            problemColor = ERROR;
        } else if (waiting > 0) {
            problem = "Shapes sent - reopen the app if needed";
            problemColor = WARNING;
        } else {
            message = done == 1 ? compactLabel(targets.get(0).label, 18) + " shape applied" : done + " shapes applied";
        }
        if (!later.isEmpty()) {
            // Positions and AI 3D next, on the windows as they are now.
            applyLaterChanges(later, true, problem, problemColor, done, message);
            return;
        }
        applyingShapes = false;
        if (rejected > 0) {
            pickerNotice = problem;
            statusMessage = problem;
            statusColor = ERROR;
            host.onHaptic(HapticEngine.TICK);
        } else if (problem != null) {
            statusMessage = problem;
            statusColor = WARNING;
        } else {
            statusMessage = message;
            statusColor = SUCCESS;
            host.onHaptic(HapticEngine.ACTIVATE);
        }
        render();
    }

    /** Opens a row's Position menu on its waiting choice, else its last known position (or the first choice). */
    private void openPositionMenu(int index) {
        if (movingWindow || applyingShapes || index < 0 || index >= windows.size()) return;
        positionMenuWindow = index;
        WindowTarget target = windows.get(index);
        int known = pendingPosition(target) >= 0 ? pendingPosition(target)
                : pinnedNow(target) ? WindowPositionRules.TOP_CENTER : listPosition(target);
        positionMenuFocus = 0;
        for (int i = 0; i < WindowPositionRules.ORDER.length; i++) {
            if (WindowPositionRules.ORDER[i] == known) positionMenuFocus = i;
        }
        pointerHoverPositionItem = -1;
        pickerNotice = null;
        host.onHaptic(HapticEngine.ACTION);
        render();
    }

    /**
     * A choice in a Position menu (the list's or the Window tab's) waits for Apply (blue). Top center for a window
     * INAIR has pinned already clears it; INAIR keeps one window pinned, so Top center for one replaces another's.
     */
    private void chooseWindowPosition(int index, int rule) {
        positionMenuWindow = -1;
        pointerHoverPositionItem = -1;
        windowMenu = 0;
        if (!visible || movingWindow || applying || applyingShapes || index < 0 || index >= windows.size()
                || !WindowPositionRules.validRule(rule)) {
            render();
            return;
        }
        WindowTarget target = windows.get(index);
        int key = listKey(target);
        String unpins = null;  // another window that loses its pin
        if (rule == WindowPositionRules.TOP_CENTER && pinnedNow(target)) {
            pendingPositions.remove(key);
        } else {
            if (rule == WindowPositionRules.TOP_CENTER) {
                java.util.Iterator<java.util.Map.Entry<Integer, Integer>> entries =
                        pendingPositions.entrySet().iterator();
                while (entries.hasNext()) {
                    java.util.Map.Entry<Integer, Integer> entry = entries.next();
                    if (entry.getKey() == key || entry.getValue() != WindowPositionRules.TOP_CENTER) continue;
                    WindowTarget other = windowWithKey(entry.getKey());
                    if (other != null) unpins = compactLabel(other.label, 16);
                    entries.remove();
                }
                for (WindowTarget other : windows) {
                    if (other != target && pinnedNow(other)) unpins = compactLabel(other.label, 16);
                }
            }
            pendingPositions.put(key, rule);
        }
        boolean waits = pendingPositions.containsKey(key);
        String note = unpins != null ? "Only one window stays pinned - " + unpins + " unpins" : null;
        if (targetPickerOpen) {
            pickerNotice = note;
        } else {
            statusMessage = note != null ? note : waits ? WindowPositionRules.label(rule) + " - tap Apply changes"
                    : "Already pinned at the top center";
            statusColor = waits ? PENDING : SECONDARY;
            if (!pointerActive && waits) focus = 5;
        }
        host.onHaptic(HapticEngine.ACTION);
        render();
    }

    private void disarmCloseAll() {
        main.removeCallbacks(disarmCloseAllAction);
        closeAllArmed = false;
        armedCloseTargets = java.util.Collections.emptyList();
    }

    private List<WindowTarget> closableWindows() {
        List<WindowTarget> targets = new ArrayList<>();
        java.util.HashSet<Integer> tasks = new java.util.HashSet<>();
        for (WindowTarget target : windows) {
            if (target.taskId >= 0 && !isToolkit(target) && tasks.add(target.taskId)) targets.add(target);
        }
        return targets;
    }

    private int closeAllCount() {
        if (closeAllArmed) return armedCloseTargets.size();
        int count = 0;
        for (WindowTarget target : windows) if (target.taskId >= 0 && !isToolkit(target)) count++;
        return count;
    }

    private boolean toolkitWindowListed() {
        for (WindowTarget target : windows) if (isToolkit(target)) return true;
        return false;
    }

    /** The button shows under the list when there are two or more windows to close (one has its row's Close). */
    private boolean closeAllShown() {
        return closingAll || closeAllCount() >= 2;
    }

    /** Apply shows while a shape, position or AI 3D change waits, and while they are being applied. */
    private boolean applyShown() {
        return isMultiWindowMode() && (applyingShapes || pendingChangeCount() > 0);
    }

    /** The button bar under the rows is there while it holds Close all or Apply. */
    private boolean pickerBarShown() {
        return closeAllShown() || applyShown();
    }

    /**
     * A D-pad focus on a button that has gone (Apply after its shapes were applied or cleared, Close all after
     * windows closed) moves to the other button, or back to the last row.
     */
    private void keepPickerBarFocusValid() {
        if (applyShapesFocused && !applyShown()) {
            applyShapesFocused = false;
            closeAllFocused = closeAllShown();
        }
        if (closeAllFocused && !closeAllShown()) {
            closeAllFocused = false;
            applyShapesFocused = applyShown();
        }
        if (!closeAllFocused && !applyShapesFocused && (pickerIndex < 0 || pickerIndex >= windows.size())) {
            pickerIndex = Math.max(0, windows.size() - 1);
        }
        pickerColumn = validPickerColumn(pickerColumn);
        if (shapeMenuWindow >= windows.size()) shapeMenuWindow = -1;
    }

    /** Reserve space for the footer and allow longer stacks to scroll. */
    private int pickerVisibleCount() {
        return Math.min(6, windows.size());
    }

    /**
     * A click arms Close all; a second click while armed closes. The D-pad's double-tap already confirmed, so it
     * closes at once ({@code confirmed}).
     */
    private void activateCloseAll(boolean confirmed) {
        if (!visible || applying || closingWindow) return;
        if (confirmed || closeAllArmed) {
            requestCloseAll();
            return;
        }
        closeAllArmed = true;
        armedCloseTargets = closableWindows();
        main.removeCallbacks(disarmCloseAllAction);
        main.postDelayed(disarmCloseAllAction, CLOSE_ALL_ARM_MS);
        host.onHaptic(HapticEngine.TICK);
        render();
    }

    /** Closes every listed app window except Toolkit's, one after another off the main thread. */
    private void requestCloseAll() {
        List<WindowTarget> targets = closeAllArmed ? armedCloseTargets : closableWindows();
        disarmCloseAll();
        if (!visible || applying || closingWindow || targets.isEmpty()) return;
        closingWindow = true;
        closingAll = true;
        closingTarget = null;
        pickerNotice = null;
        cancelArmedSelection(false);
        host.onHaptic(HapticEngine.ACTION);
        render();
        closeNext(targets, 0, new ArrayList<>(), pollGeneration);
    }

    private void closeNext(List<WindowTarget> targets, int index, List<WindowTarget> closed, int generation) {
        if (!visible || generation != pollGeneration || !closingAll) return;
        if (index == targets.size()) {
            finishCloseAll(closed, targets.size() - closed.size(), generation);
            return;
        }
        targets.subList(index, targets.size()).sort(java.util.Comparator.comparingInt(host::closePriority));
        WindowTarget target = targets.get(index);
        runCheckedClose(target, generation, accepted -> {
            if (accepted) closed.add(target);
            closeNext(targets, index + 1, closed, generation);
        });
    }

    private void finishCloseAll(List<WindowTarget> closed, int failed, int generation) {
        if (generation != pollGeneration || !closingAll) return;
        closingWindow = false;
        closingAll = false;
        if (!visible) return;
        Log.i(TAG, "Window list close all: closed=" + closed.size() + " failed=" + failed);
        for (WindowTarget target : closed) removeClosedWindow(target);
        closeAllFocused = false;
        pointerHoverCloseAll = false;
        if (failed > 0 && targetPickerOpen) {
            pickerNotice = failed == 1 ? "Couldn't confirm 1 close" : "Couldn't confirm " + failed + " closes";
            host.onHaptic(HapticEngine.TICK);
        }
        render();
    }

    /** The bar and the list close the selected window through the same individual task action. */
    private void tapCloseTarget() {
        WindowTarget target = selectedWindow();
        if (target == null) return;
        requestCloseWindow(selectedWindowIndex);
    }

    /** Closes one listed app window (its task), off the main thread. One close at a time. */
    private void requestCloseWindow(int index) {
        if (!visible || applying || closingWindow || index < 0 || index >= windows.size()) return;
        WindowTarget target = windows.get(index);
        closingWindow = true;
        closingTarget = target;
        pickerNotice = null;
        cancelArmedSelection(false);
        host.onHaptic(HapticEngine.ACTION);
        render();
        final int generation = pollGeneration;
        runCheckedClose(target, generation, accepted -> finishCloseWindow(target, accepted, generation));
    }

    /** Verify the target, hand off any matching source shield on main, then issue one close. */
    private void runCheckedClose(WindowTarget target, int generation, java.util.function.Consumer<Boolean> finished) {
        try {
            java.util.concurrent.CompletableFuture.supplyAsync(() -> host.checkedClose(target), applyExecutor)
                    .whenCompleteAsync((remove, failure) -> {
                        if (!visible || generation != pollGeneration || !closingWindow
                                || (!closingAll && closingTarget != target)) return;
                        if (failure != null || remove == null) {
                            finished.accept(false);
                            return;
                        }
                        closeAfterInput(target, generation, remove, finished);
                    }, main::post);
        } catch (java.util.concurrent.RejectedExecutionException stopped) {
            finished.accept(false);
        }
    }

    private void closeAfterInput(WindowTarget target, int generation, java.util.function.BooleanSupplier remove,
            java.util.function.Consumer<Boolean> finished) {
        java.util.function.Consumer<Boolean> settle;
        try {
            settle = host.releaseCloseShield(target);
        } catch (RuntimeException unavailable) {
            dismissAfterHandoffFailure(generation);
            return;
        }
        java.util.function.Consumer<Boolean> complete = accepted -> {
            try {
                settle.accept(accepted);
            } catch (RuntimeException lost) {
                dismissAfterHandoffFailure(generation);
                return;
            }
            finished.accept(accepted);
        };
        try {
            java.util.concurrent.CompletableFuture.supplyAsync(() -> generation == pollGeneration && remove.getAsBoolean(), applyExecutor)
                    .whenCompleteAsync((removed, failure) -> complete.accept(failure == null && Boolean.TRUE.equals(removed)), main::post);
        } catch (java.util.concurrent.RejectedExecutionException stopped) {
            complete.accept(false);
        }
    }

    private void dismissAfterHandoffFailure(int generation) {
        if (visible && generation == pollGeneration) host.onDismissRequested(DismissReason.CANCEL);
    }

    private void finishCloseWindow(WindowTarget target, boolean closed, int generation) {
        if (generation != pollGeneration || closingTarget != target) return;
        closingWindow = false;
        closingTarget = null;
        if (!visible) return;
        Log.i(TAG, "Window list close accepted=" + closed);
        boolean fromBar = !targetPickerOpen;
        if (!closed) {
            pickerNotice = "Couldn't close " + compactLabel(target.label, 22);
            if (fromBar) {
                statusMessage = pickerNotice;
                statusColor = WARNING;
            }
            host.onHaptic(HapticEngine.TICK);
        } else {
            removeClosedWindow(target);
            if (fromBar && page == PAGE_WINDOW) {
                statusMessage = "Closed " + compactLabel(target.label, 24);
                statusColor = SUCCESS;
            }
        }
        render();
    }

    /** Drops a closed window from the list; the next refresh confirms it with the system. */
    private void removeClosedWindow(WindowTarget closed) {
        int closedIndex = -1;
        for (int i = 0; i < windows.size(); i++) {
            WindowTarget live = windows.get(i);
            if (closed.taskId == live.taskId && closed.displayId == live.displayId
                    && closed.packageName.equals(live.packageName)) {
                closedIndex = i;
                break;
            }
        }
        if (closedIndex < 0) return;
        boolean selectedClosed = closedIndex == selectedWindowIndex;
        WindowTarget previous = selectedClosed ? null : selectedWindow();
        boolean hadPendingWindowChange = !selectedClosed && isWindowDirty();
        int pendingLayout = draftWindowLayout;
        windows.remove(closedIndex);
        if (targetPickerOpen && !isMultiWindowMode() && closed.taskId == frontTaskId)
            frontTaskId = host.focusedWindowTaskId();
        if (closedIndex < pickerOffset) pickerOffset--;
        int nextIndex = previous == null ? -1 : findTargetIndex(previous);
        if (nextIndex < 0) {
            for (int index = 0; index < windows.size(); index++) {
                if (windows.get(index).displayId == actionDisplayId) {
                    nextIndex = index;
                    break;
                }
            }
        }
        if (nextIndex < 0 && !windows.isEmpty()) nextIndex = 0;
        selectWindow(nextIndex);
        if (hadPendingWindowChange && nextIndex >= 0) draftWindowLayout = pendingLayout;
        if (pickerIndex >= windows.size()) pickerIndex = Math.max(0, windows.size() - 1);
        pickerCloseFocused = false;
        pickerColumn = LIST_NAME;
        positionMenuWindow = -1;  // The rows moved up
        int closedKey = listKey(closed);
        pendingShapes.remove(closedKey);
        pendingPositions.remove(closedKey);
        barPendingPositions.remove(closedKey);
        if (ai3dPending && (ai3dWantedKey == closedKey
                || ai3dWantedKey == AI3D_NONE && ai3dState(closed) == Ai3dReadPolicy.ON)) {
            ai3dPending = false;
            ai3dWantedKey = AI3D_NONE;
        }
        clearPickerHover();
        if (windows.isEmpty()) {
            closeTargetPicker();
            returnToDisplayIfWindowUnavailable();
        }
    }

    private int findTargetIndex(WindowTarget target) {
        if (target == null) return -1;
        for (int i = 0; i < windows.size(); i++) {
            WindowTarget candidate = windows.get(i);
            if (target.taskId >= 0 && candidate.taskId == target.taskId) return i;
        }
        for (int i = 0; i < windows.size(); i++) {
            WindowTarget candidate = windows.get(i);
            if (candidate.displayId == target.displayId
                    && candidate.packageName.equals(target.packageName)) return i;
        }
        return -1;
    }

    private WindowTarget findUpdatedTarget(WindowTarget target) {
        int index = findTargetIndex(target);
        return index < 0 ? null : windows.get(index);
    }

    private void selectWindow(int index) {
        selectWindow(index, false);
    }

    private void selectWindow(int index, boolean useSavedRule) {
        if (index < 0 || index >= windows.size()) {
            selectedWindowIndex = -1;
            actualWindowLayout = LAYOUT_PORTRAIT;
            draftWindowLayout = LAYOUT_PORTRAIT;
            if (!targetPickerOpen) dropPendingForOtherWindows();
            return;
        }
        selectedWindowIndex = index;
        WindowTarget target = windows.get(index);
        // Another Target window: the bar's waiting position and AI 3D were for the one before (the list keeps its own).
        if (listKey(target) != pendingOwnerKey && !targetPickerOpen) dropPendingForOtherWindows();
        actualWindowLayout = target.layout();
        int preferred = useSavedRule && target.layoutChangeSupported
                ? host.getPreferredWindowLayout(target) : -1;
        draftWindowLayout = preferred >= LAYOUT_PORTRAIT && preferred <= LAYOUT_WIDE
                ? preferred : actualWindowLayout;
        if (!supportsAnyWindowLayout(target)) {
            if (target.ultraWideSupported && !isMultiWindowMode()) {
                statusMessage = "Session layouts require Multi-window mode";
                statusColor = WARNING;
            } else {
                statusMessage = "Window controls locked for " + target.label;
                statusColor = SECONDARY;
            }
        } else if (target.ultraWideSupported && isMultiWindowMode()) {
            statusMessage = "INAIR Space session layouts available";
            statusColor = SUCCESS;
        }
    }

    private WindowTarget selectedWindow() {
        return selectedWindowIndex >= 0 && selectedWindowIndex < windows.size()
                ? windows.get(selectedWindowIndex) : null;
    }

    private boolean handleWindowListScroll(android.view.MotionEvent event) {
        if (!targetPickerOpen || windows.size() <= pickerVisibleCount()) return false;
        int[] size = pointerLayoutSize();
        float scale = panelScale(size[0], size[1]);
        float width = 760f * scale;
        RectF shade = targetPickerShade((size[0] - width) / 2f, width,
                (size[1] - maxPageCardHeight() * scale) / 2f, scale);
        RectF rows = targetPickerRow(shade, 0, scale);
        rows.union(targetPickerRow(shade, pickerVisibleCount() - 1, scale));
        int action = event.getActionMasked();
        float y = event.getY();
        boolean inside = rows.contains(event.getX(), y);
        int steps = 0;
        if (action == android.view.MotionEvent.ACTION_DOWN) {
            pickerTouchCandidate = inside;
            pickerDragging = false;
            pickerDragY = y;
        } else if (action == android.view.MotionEvent.ACTION_MOVE && pickerTouchCandidate) {
            float pitch = PopupControlLayout.PICKER_PITCH_COMPACT * scale;
            if (Math.abs(pickerDragY - y) >= 10f * scale) pickerDragging = true;
            steps = (int)((pickerDragY - y) / pitch);
            pickerDragY -= steps * pitch;
        } else if (action == android.view.MotionEvent.ACTION_SCROLL && inside) {
            steps = -(int)Math.signum(event.getAxisValue(android.view.MotionEvent.AXIS_VSCROLL));
        } else if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) {
            boolean consumed = pickerDragging;
            pickerTouchCandidate = pickerDragging = false;
            return consumed;
        }
        if (steps != 0) {
            pointerActive = true;
            pickerOffset = Math.max(0, Math.min(windows.size() - pickerVisibleCount(), pickerOffset + steps));
            pickerIndex = Math.max(pickerOffset, Math.min(pickerIndex, pickerOffset + pickerVisibleCount() - 1));
            clearPickerHover();
            render();
        }
        return pickerDragging || (action == android.view.MotionEvent.ACTION_SCROLL && inside);
    }

    private boolean hasWindowSelector() {
        return actual != null && windows.size() > 1;
    }

    private boolean isWindowDirty() {
        WindowTarget target = selectedWindow();
        return target != null && supportsWindowLayout(target, draftWindowLayout)
                && actualWindowLayout != draftWindowLayout;
    }

    private boolean selectedWindowSupportsAnyLayout() {
        return supportsAnyWindowLayout(selectedWindow());
    }

    private boolean selectedWindowSupportsLayout(int layout) {
        return supportsWindowLayout(selectedWindow(), layout);
    }

    private boolean supportsAnyWindowLayout(WindowTarget target) {
        if (target == null) return false;
        for (int layout = LAYOUT_PORTRAIT; layout <= LAYOUT_ULTRAWIDE; layout++) {
            if (layout != actualWindowLayout && supportsWindowLayout(target, layout)) return true;
        }
        return false;
    }

    private boolean supportsWindowLayout(WindowTarget target, int layout) {
        if (target == null) return false;
        if (target.ultraWideSupported) {
            return isMultiWindowMode() && (layout == LAYOUT_WIDE
                    || layout == LAYOUT_ULTRAWIDE);
        }
        return layout != LAYOUT_ULTRAWIDE && target.layoutChangeSupported;
    }

    private boolean isMultiWindowMode() {
        return actual != null && !actual.single;
    }



    private String initialWindowStatus() {
        WindowTarget target = selectedWindow();
        if (target == null) return "No controllable app window";
        if (target.ultraWideSupported) {
            return isMultiWindowMode() ? "INAIR Space session layouts available"
                    : "Session layouts require Multi-window mode";
        }
        return target.layoutChangeSupported ? "Focused window selected"
                : "Window controls locked for this app";
    }

    private void showFixedWindowStatus() {
        draftWindowLayout = actualWindowLayout;
        WindowTarget target = selectedWindow();
        if (target != null && target.ultraWideSupported && !isMultiWindowMode()) {
            statusMessage = "Session layouts require Multi-window mode";
            statusColor = WARNING;
        } else if (target != null && target.ultraWideSupported) {
            statusMessage = STREAM_SHAPES_NOTICE;
            statusColor = WARNING;
        } else {
            statusMessage = "Window controls locked for this app";
            statusColor = SECONDARY;
        }
        host.onHaptic(HapticEngine.ACTION);
        render();
    }

    private ModeState readState() { return readState(false); }

    private ModeState readState(boolean includeSelection) {
        if (modeBackend != null) return modeBackend.read().copy();
        java.lang.Process process = null;
        int dof = 0;
        int mode3d = 0;
        int single = 1;
        String resolution = RESOLUTION_1080;
        int xrSupported = 0;
        int xrDeviceId = 0;
        int selection = -1;
        boolean readConfirmed = false;
        try {
            String command = "settings get global " + KEY_DOF
                    + "; settings get global " + KEY_3D
                    + "; settings get global " + KEY_SINGLE
                    + "; settings get global " + KEY_RESOLUTION
                    + "; settings get global " + KEY_XR_SUPPORTED
                    + "; settings get global " + KEY_XR_DEVICE_ID
                    + (includeSelection ? "; settings get global " + KEY_SELECTION : "");
            process = new ProcessBuilder("/system/bin/sh", "-c", command)
                    .redirectErrorStream(true)
                    .start();
            // These small setting values cannot fill the pipe. Wait with a bound before
            // reading, rather than blocking indefinitely on a stalled settings process.
            if (!process.waitFor(3L, TimeUnit.SECONDS) || process.exitValue() != 0)
                throw new IOException("Display settings query unavailable");
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream()))) {
                int queriedDof = parseSetting(reader.readLine(), -1);
                int queried3d = parseSetting(reader.readLine(), -1);
                int queriedSingle = parseSetting(reader.readLine(), -1);
                String queriedResolution = reader.readLine();
                readConfirmed = (queriedDof == 0 || queriedDof == 3)
                        && (queried3d == 0 || queried3d == 1)
                        && (queriedSingle == 0 || queriedSingle == 1)
                        && queriedResolution != null && queriedResolution.trim().matches(
                                "(?i)(1920x1080|3840x1080|3840x2160)([x@][0-9]{1,3}(hz)?)?");
                dof = queriedDof < 0 ? 0 : queriedDof;
                mode3d = queried3d < 0 ? 0 : queried3d;
                single = queriedSingle < 0 ? 1 : queriedSingle;
                resolution = normalizeResolution(queriedResolution);
                xrSupported = parseSetting(reader.readLine(), 0);
                xrDeviceId = parseSetting(reader.readLine(), 0);
                if (includeSelection) {
                    String value = reader.readLine();
                    selection = "1".equals(value) ? 1 : "0".equals(value) ? 0 : -1;
                }
            }
        } catch (IOException exception) {
            Log.w(TAG, "Could not read INAIR Display Mode settings", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } finally {
            if (process != null) process.destroy();
        }
        // dp_xr_device_id is zero on this firmware even while an identified XREAL
        // display is active. dp_support_xr_device is the vendor's authoritative
        // capability flag; requiring a positive transient ID incorrectly hides
        // 0DoF/3DoF and 2D/3D controls.
        boolean xrAvailable = xrSupported == 1 || dof == 3 || mode3d == 1;
        Log.d(TAG, "INAIR display state xrSupported=" + xrSupported
                + " xrDeviceId=" + xrDeviceId + " xrAvailable=" + xrAvailable);
        ModeState state = new ModeState(dof, mode3d == 1, single == 1, resolution, xrAvailable);
        state.readConfirmed = readConfirmed;
        state.xrSupport = xrSupported;
        state.xrDeviceId = xrDeviceId;
        state.selection = selection;
        return state;
    }

    static boolean isDofOnlyChange(ModeState before, ModeState requested) {
        return before != null && requested != null && before.dof != requested.dof
                && before.is3d == requested.is3d && before.single == requested.single
                && before.resolution.equals(requested.resolution);
    }

    static String displaySettingsCommand(ModeState state, boolean dofOnly) {
        if (dofOnly) return "settings put global " + KEY_DOF + " " + state.dof;
        return "settings put global " + KEY_SETTINGS_SOURCE + " 1"
                + " && settings put global " + KEY_DOF + " " + state.dof
                + " && settings put global " + KEY_3D + " " + (state.is3d ? 1 : 0)
                + " && settings put global " + KEY_SINGLE + " "
                + (state.single ? 1 : 0)
                + " && settings put global " + KEY_RESOLUTION + " "
                + state.resolution;
    }

    private boolean writeState(ModeState state, boolean dofOnly) {
        java.lang.Process process = null;
        try {
            String command = displaySettingsCommand(state, dofOnly);
            process = new ProcessBuilder("/system/bin/sh", "-c", command)
                    .redirectErrorStream(true)
                    .start();
            if (!process.waitFor(5L, TimeUnit.SECONDS)) {
                process.destroy();
                return false;
            }
            return process.exitValue() == 0;
        } catch (IOException exception) {
            Log.e(TAG, "Could not write INAIR Display Mode settings", exception);
            return false;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            if (process != null) {
                process.destroy();
                if (!dofOnly) host.onWindowModeWriteFinished();
            }
        }
    }

    // Display listener and panel lifecycle callbacks run on main. Apply and its verification
    // always use safeCapabilities() directly, even while an idle snapshot is reusable.
    void displayTopologyChanged() {
        boolean hideNote = visible && page == PAGE_SYSTEM && hdmiResolutionNote() != null;
        if (visible && selectionShown()) {
            clearSelectionFocus();
            if (selectionDirty()) {
                draft.selection = actual.selection;
                statusMessage = "Display changed - check selection again";
                statusColor = WARNING;
            }
            hideNote = true;
        }
        awaitingDisplayRead = true;
        if (hideNote || resolutionPopupOpen) render();
        capabilityRevision++;
        lastCapabilityMode = null;
        if (visible && !pollInFlight) {
            main.removeCallbacks(pollSettingsAction);
            main.post(pollSettingsAction);
        }
    }

    private void rememberCapabilityRead(ModeState state) {
        lastCapabilityMode = state.readConfirmed && pendingCapabilities == null && capabilities.connected
                && capabilities.xrClassificationKnown && capabilities.modeListKnown && capabilities.hasAdvertisedModes
                ? state.copy() : null;
        capabilityCheckDue = SystemClock.uptimeMillis() + CAPABILITY_RECOVERY_MS;
    }

    private void scheduleSettingsPoll() {
        main.removeCallbacks(pollSettingsAction);
        if (visible) main.postDelayed(pollSettingsAction, 600L);
    }

    private void pollSettings() {
        if (!visible || pollInFlight) return;
        pollInFlight = true;
        final int generation = pollGeneration;
        final int revision = capabilityRevision;
        final int applyAtRead = applyGeneration;
        final boolean includeSelection = selectionShown();
        final ModeState reusable = host.observesDisplayChanges() && SystemClock.uptimeMillis() < capabilityCheckDue
                ? lastCapabilityMode : null;
        applyExecutor.execute(() -> {
            try {
            ModeState next = readState(includeSelection);
            boolean reuse = reusable != null && next.readConfirmed && next.equals(reusable)
                    && next.xrSupport == reusable.xrSupport && next.xrDeviceId == reusable.xrDeviceId;
            DisplayCapabilities nextCapabilities = reuse ? null : safeCapabilities();
            List<WindowTarget> nextWindows = host.getAppWindows();
            int[] nextPanelTarget = host.getPopupDisplayInfo();
            int nextActionDisplayId = host.getTargetDisplayInfo()[0];
            main.post(() -> {
                if (!visible || generation != pollGeneration) return;
                pollInFlight = false;
                if (revision != capabilityRevision || applyAtRead != applyGeneration) {
                    main.post(pollSettingsAction);
                    return;
                }
                batchingRefresh = true;
                refreshNeedsRender = false;
                try {
                refreshFromSystem(next);
                if (nextCapabilities != null) {
                    refreshCapabilities(nextCapabilities);
                    rememberCapabilityRead(next);
                }
                if (targetPickerOpen && !applying && nextWindows != null
                        && nextWindows.isEmpty()) {
                    windows.clear();
                    selectWindow(-1);
                    targetPickerOpen = false;
                    returnToDisplayIfWindowUnavailable();
                    render();
                }
                if (!targetPickerOpen && !applying && nextWindows != null) {
                    boolean panelTargetCandidate = nextPanelTarget != null
                            && nextPanelTarget.length >= 3
                            && nextPanelTarget[0] > Display.DEFAULT_DISPLAY
                            && (panelDisplayId != nextPanelTarget[0]
                            || panelWidth != nextPanelTarget[1]
                            || panelHeight != nextPanelTarget[2]);
                    boolean panelTargetChanged = false;
                    if (panelTargetCandidate) {
                        boolean sameCandidate = pendingPanelDisplayId == nextPanelTarget[0]
                                && pendingPanelWidth == nextPanelTarget[1]
                                && pendingPanelHeight == nextPanelTarget[2];
                        if (sameCandidate) {
                            pendingPanelTargetSamples++;
                        } else {
                            pendingPanelDisplayId = nextPanelTarget[0];
                            pendingPanelWidth = nextPanelTarget[1];
                            pendingPanelHeight = nextPanelTarget[2];
                            pendingPanelTargetSamples = 1;
                        }
                    } else {
                        clearPendingPanelTarget();
                    }
                    if (panelTargetCandidate && pendingPanelTargetSamples >= 2) {
                        panelDisplayId = nextPanelTarget[0];
                        panelWidth = Math.max(1, nextPanelTarget[1]);
                        panelHeight = Math.max(1, nextPanelTarget[2]);
                        clearPendingPanelTarget();
                        panelTargetChanged = true;
                        PodWindowHost.releaseBitmapLayer(layer);
                        layer = null;
                        layerDisplayId = Display.INVALID_DISPLAY;
                        Log.i(TAG, "Window Controls followed foreground display="
                                + panelDisplayId + " size=" + panelWidth + "x" + panelHeight);
                    }
                    boolean actionTargetChanged = actionDisplayId != nextActionDisplayId;
                    actionDisplayId = nextActionDisplayId;
                    WindowTarget previous = panelTargetChanged || actionTargetChanged ? null : selectedWindow();
                    boolean hadPendingWindowChange = isWindowDirty();
                    int pendingLayout = draftWindowLayout;
                    boolean windowsChanged = !sameWindowTargets(windows, nextWindows);
                    windows.clear();
                    windows.addAll(nextWindows);
                    int nextIndex = previous == null ? -1 : findTargetIndex(previous);
                    if (nextIndex < 0) {
                        for (int index = 0; index < windows.size(); index++) {
                            if (windows.get(index).displayId == actionDisplayId) {
                                nextIndex = index;
                                break;
                            }
                        }
                    }
                    if (nextIndex < 0 && !windows.isEmpty()) nextIndex = 0;
                    selectWindow(nextIndex);
                    if (hadPendingWindowChange && nextIndex >= 0) {
                        draftWindowLayout = pendingLayout;
                    }
                    boolean returnedToDisplay = returnToDisplayIfWindowUnavailable();
                    if (panelTargetChanged || actionTargetChanged || windowsChanged) {
                        if (!returnedToDisplay && !hadPendingWindowChange) {
                            statusMessage = page == PAGE_WINDOW
                                    ? initialWindowStatus() : pageStatus();
                            statusColor = SUCCESS;
                        }
                        render();
                    }
                }
                } finally {
                    batchingRefresh = false;
                    boolean redraw = refreshNeedsRender;
                    refreshNeedsRender = false;
                    if (redraw && visible) render();
                    scheduleSettingsPoll();
                }
            });
            } catch (RuntimeException exception) {
                Log.w(TAG, "Display refresh failed; will retry", exception);
                main.post(() -> {
                    if (visible && generation == pollGeneration) {
                        pollInFlight = false;
                        lastCapabilityMode = null;
                        if (revision != capabilityRevision) main.post(pollSettingsAction);
                        else scheduleSettingsPoll();
                    }
                });
            }
        });
    }

    private static boolean sameWindowTargets(
            List<WindowTarget> first, List<WindowTarget> second) {
        if (first == second) return true;
        if (first == null || second == null || first.size() != second.size()) return false;
        for (int index = 0; index < first.size(); index++) {
            WindowTarget left = first.get(index);
            WindowTarget right = second.get(index);
            if (left.displayId != right.displayId || left.taskId != right.taskId
                    || left.width != right.width || left.height != right.height
                    || left.layoutChangeSupported != right.layoutChangeSupported
                    || left.ultraWideSupported != right.ultraWideSupported
                    || left.layoutOverride != right.layoutOverride
                    || !left.packageName.equals(right.packageName)
                    || !left.componentName.equals(right.componentName)) return false;
        }
        return true;
    }

    private void clearPendingPanelTarget() {
        pendingPanelDisplayId = Display.INVALID_DISPLAY;
        pendingPanelWidth = 0;
        pendingPanelHeight = 0;
        pendingPanelTargetSamples = 0;
    }

    private static int parseSetting(String value, int fallback) {
        if (value == null) return fallback;
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static String normalizeResolution(String value) {
        if (value == null) return RESOLUTION_1080;
        String normalized = value.trim().toLowerCase(Locale.ROOT)
                .replace('@', 'x').replace("hz", "");
        if (normalized.startsWith("3840x2160")) return RESOLUTION_4K;
        return normalized.startsWith("3840x1080") ? RESOLUTION_DUAL : RESOLUTION_1080;
    }

    private static String hiddenModeSummary(ModeState state) {
        boolean dual = RESOLUTION_DUAL.equals(state.resolution);
        if (RESOLUTION_4K.equals(state.resolution))
            return (state.is3d ? "3D" : "2D") + " - 3840 x 2160 @ 30 Hz requested";
        int refreshRate = 60;
        return (state.is3d ? "3D" : "2D") + " - "
                + (dual ? "3840 x 1080" : "1920 x 1080")
                + " @ " + refreshRate + " Hz requested";
    }

    private void forceStopLauncher() {
        java.lang.Process process = null;
        try {
            process = new ProcessBuilder("/system/bin/am", "force-stop", LAUNCHER_PACKAGE)
                    .redirectErrorStream(true)
                    .start();
            if (!process.waitFor(4L, TimeUnit.SECONDS)) process.destroy();
            Log.i(TAG, "Requested INAIR launcher restart after Display Mode change");
        } catch (IOException exception) {
            Log.e(TAG, "Could not restart the INAIR launcher", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } finally {
            if (process != null) process.destroy();
        }
    }

    static boolean requiresNative3dGuide(boolean regularPage, boolean nonXr,
            boolean current3d, boolean requested3d) {
        return regularPage && nonXr && !current3d && requested3d;
    }

    private boolean isDirty() {
        return actual != null && draft != null && (!actual.sameSettings(draft)
                || (page == PAGE_SYSTEM && (regular3dSetupRequested || selectionDirty())));
    }

    /** All tabs share a draft; a hidden tab's pending choice must not be discarded silently. */
    boolean hasUnappliedChanges() {
        return actual != null && draft != null && (!actual.sameSettings(draft)
                || selectionDirty() || regular3dSetupRequested || selectedWindow() != null
                        && actualWindowLayout != draftWindowLayout || isDistanceDirty()
                || isRuleDirty() || !pendingPositions.isEmpty() || ai3dChangeWaits()
                || targetPickerOpen && pendingShapeCount() > 0);
    }

    /** Cancel's focus index: the Hidden page has one row fewer. */
    private int cancelFocus() {
        return page == PAGE_SECRET ? 3 : 4;
    }

    private void pointAtApps(boolean click) {
        boolean changed = !appsFocused || closeFocused || inputToggleFocused || focus != -1
                || pointerHoverToken != -1;
        closeFocused = false;
        inputToggleFocused = false;
        focus = -1;
        pointerHoverToken = -1;
        appsFocused = true;
        if (changed) render();
        if (click) requestOpenAppDrawer();
    }

    /** The current page's Apps link slot, or null while the footer is covered. */
    private RectF currentAppsSlot(float contentLeft, float contentRight, float top, float scale) {
        if (discardConfirmation || targetPickerOpen || distanceMenu != 0) return null;
        float rowTop, rowBottom;
        if (page == PAGE_WINDOW) {
            float shift = (WindowSceneControl.valid(openingWindowDistance)
                    ? 0f : PopupControlLayout.WINDOW_DISTANCE_COLLAPSE) + windowShift();
            rowTop = PopupControlLayout.WINDOW_FOOTER_TOP - shift;
            rowBottom = PopupControlLayout.WINDOW_FOOTER_BOTTOM - shift;
        } else if (page == PAGE_SYSTEM) {
            rowTop = (PopupControlLayout.SYSTEM_FOOTER_TOP + systemOffset());
            rowBottom = (PopupControlLayout.SYSTEM_FOOTER_BOTTOM + systemOffset());
        } else {
            rowTop = PopupControlLayout.HIDDEN_FOOTER_TOP;
            rowBottom = PopupControlLayout.HIDDEN_FOOTER_BOTTOM;
        }
        return footerSlots(contentLeft, contentRight, top + rowTop * scale,
                top + rowBottom * scale, scale)[0];
    }

    private void requestOpenAppDrawer() {
        if (!visible || applying || discardConfirmation) return;
        host.onHaptic(HapticEngine.ACTION);
        if (!hasUnappliedChanges()) { host.onOpenAppDrawerRequested(); return; }
        pendingOpenAppDrawer = true;
        requestOutsideDismiss();
    }

    private void requestOpenToolkit() {
        if (!visible || applying || discardConfirmation) return;
        host.onHaptic(HapticEngine.ACTION);
        if (!hasUnappliedChanges()) { host.onOpenToolkitRequested(); return; }
        pendingOpenToolkit = true;
        requestOutsideDismiss();
    }

    void requestOutsideDismiss() {
        if (!visible || applying || discardConfirmation) return;
        if (resolutionPopupOpen) { closeResolutionPopup(); return; }
        if (!hasUnappliedChanges()) {
            host.onDismissRequested(DismissReason.CANCEL);
            return;
        }
        cancelArmedSelection(false);
        discardConfirmation = true;
        discardFocus = 0;
        discardHover = -1;
        closeFocused = false;
        inputToggleFocused = false;
        host.onHaptic(HapticEngine.TICK);
        render();
    }

    private void finishOutsideDismiss(boolean discard) {
        cancelArmedSelection(false);
        host.onHaptic(HapticEngine.ACTION);
        if (discard) {
            if (pendingOpenToolkit) { pendingOpenToolkit=false; host.onOpenToolkitRequested(); }
            else if (pendingOpenAppDrawer) { pendingOpenAppDrawer=false; host.onOpenAppDrawerRequested(); }
            else host.onDismissRequested(DismissReason.CANCEL);
        } else {
            pendingOpenToolkit=false;
            pendingOpenAppDrawer=false;
            discardConfirmation = false;
            discardHover = -1;
            clearPointerHover();
            render();
        }
    }

    boolean containsNativePointer(float x, float y, int width, int height) {
        if (!visible || width <= 0 || height <= 0 || !Float.isFinite(x) || !Float.isFinite(y)) return false;
        float scale = panelScale(width, height);
        float left = (width - 760f * scale) / 2f;
        float top = (height - maxPageCardHeight() * scale) / 2f;
        return inside(x, y, left, top, left + 760f * scale, top + pageCardHeight() * scale);
    }

    private int nextPage(int current, int delta) {
        int index = 0;
        for (int candidate = 0; candidate < PAGE_ORDER.length; candidate++) {
            if (PAGE_ORDER[candidate] == current) {
                index = candidate;
                break;
            }
        }
        for (int attempt = 0; attempt < PAGE_ORDER.length; attempt++) {
            index = (index + delta + PAGE_ORDER.length) % PAGE_ORDER.length;
            int candidate = PAGE_ORDER[index];
            if (candidate != PAGE_WINDOW || isWindowPageAvailable()) return candidate;
        }
        return PAGE_SYSTEM;
    }

    private boolean isWindowPageAvailable() {
        return !windows.isEmpty();
    }

    private String pageStatus() {
        if (page == PAGE_WINDOW) return isWindowPageAvailable()
                ? "Focused window selected" : "No controllable app window detected";
        if (page == PAGE_SECRET) return capabilities.compactName() + (capabilities.xrClassificationKnown
                ? capabilities.xrCapable ? " - XR hidden modes" : " - " + capabilities.outputKind() + " hidden modes"
                : " - hidden modes");
        return capabilities.compactName() + (usesHdmiOutputControls()
                ? " - live " + capabilities.outputKind().toLowerCase(Locale.ROOT)
                        + " output"
                : " - live display state");
    }

    private String systemModeSummary(ModeState state) {
        if (!usesHdmiOutputControls()) return state.summary();
        boolean dual = RESOLUTION_4K.equals(state.resolution);
        int width = dual ? 3840 : 1920;
        return capabilities.outputKind() + "  ·  " + width + " x " + (dual ? 2160 : 1080)
                + (dual ? " @ 30 Hz" : " @ 60 Hz") + "  ·  "
                + (state.is3d ? "3D" : "2D") + "  ·  "
                + (state.single ? "Single" : "Multi");
    }

    private boolean render() {
        if (!visible || actual == null || draft == null) return false;
        if (batchingRefresh) {
            refreshNeedsRender = true;
            return true;
        }
        if (panelDisplayId <= Display.DEFAULT_DISPLAY) {
            Log.w(TAG, "No app display is available for Window Controls");
            return false;
        }
        if (layer != null && layerDisplayId != panelDisplayId) {
            PodWindowHost.releaseBitmapLayer(layer);
            layer = null;
        }
        Bitmap image = null;
        try {
            if (nativePointerView != null) {
                nativePointerView.invalidate();
                return true;
            }
            image = drawPanel(panelWidth, panelHeight);
            // The layer copies the picture into its own buffer before this returns (BitmapLayer.draw).
            layer = PodWindowHost.showBitmapOnLayerStack(
                    layer, image, panelDisplayId, panelWidth, panelHeight);
            layerDisplayId = panelDisplayId;
            Log.d(TAG, "Window Controls rendered on display " + layerDisplayId);
            return true;
        } catch (RuntimeException exception) {
            Log.w(TAG, "Could not render Display Mode panel", exception);
            return false;
        }
    }

    private android.view.View nativePointerView;

    void setNativePointerView(android.view.View view) {
        nativePointerView = view;
        if (view != null) {
            PodWindowHost.releaseBitmapLayer(layer);
            layer = null;
            view.invalidate();
        }
    }

    void drawNativePointerPanel(Canvas canvas, int width, int height) {
        if (!visible || width <= 0 || height <= 0) return;
        Bitmap bitmap = drawPanel(width, height);
        int save = canvas.save();
        try {
            // The popup's surface canvas is a software canvas: the picture is copied before unlockCanvasAndPost.
            canvas.drawBitmap(bitmap, (width - bitmap.getWidth()) / 2f,
                    (height - bitmap.getHeight()) / 2f, null);
        } finally {
            canvas.restoreToCount(save);
        }
    }

    /**
     * The panel was drawn into a new
     * full-size picture for every frame (each hover redraws it), and the helper's native memory climbed by about
     * 137 MB while Window Controls was open on the Pod (23 MB once it closed). One picture, reused while its size stays
     * the same, released when the panel hides. Both callers copy it into their surface before returning, so reusing
     * it can't change what is shown.
     */
    private Bitmap panelFrame;

    private Bitmap obtainPanelFrame(int width, int height) {
        if (panelFrame == null || panelFrame.isRecycled() || panelFrame.getWidth() != width
                || panelFrame.getHeight() != height) {
            releasePanelFrame();
            panelFrame = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        }
        return panelFrame;
    }

    private void releasePanelFrame() {
        if (panelFrame != null && !panelFrame.isRecycled()) panelFrame.recycle();
        panelFrame = null;
    }

    /** The reused panel picture (tests): null while the panel isn't drawn. */
    Bitmap panelFrameForTest() { return panelFrame; }

    int[] pointerLayoutSize() {
        return nativePointerView != null && nativePointerView.getWidth() > 0
                && nativePointerView.getHeight() > 0
                ? new int[]{nativePointerView.getWidth(), nativePointerView.getHeight()}
                : new int[]{panelWidth, panelHeight};
    }

    private Bitmap drawPanel(int width, int height) {
        // Use more of a 1080p display while still fitting narrow INAIR app layers.
        // Pointer hit-testing uses this same scale so visual and input bounds stay aligned.
        float scale = panelScale(width, height);
        float cardWidth = 760f * scale;
        float cardHeight = pageCardHeight() * scale;
        float padding = 2f * scale;
        // The bitmap always has the tallest page's height and the card sits at its top, so
        // switching tabs keeps the top edge (and the tabs) still while the card shrinks.
        Bitmap bitmap = obtainPanelFrame(Math.max(1, (int) Math.ceil(cardWidth + padding * 2f)),
                Math.max(1, (int) Math.ceil(maxPageCardHeight() * scale + padding * 2f)));
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        bitmap.eraseColor(Color.TRANSPARENT);

        float left = padding;
        float top = padding;
        RectF card = new RectF(left, top, left + cardWidth, top + cardHeight);
        // One solid navy panel, lighter at the top; light and the glasses-line band on it (drawPanelField); a soft
        // sheen; and a glass edge, so the card reads as one raised surface over a bright app as well as a dark one.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
        // Every long, faint fade below is dithered, so its 8-bit steps never show as bands.
        paint.setDither(true);
        paint.setShader(new LinearGradient(0f, card.top, 0f, card.bottom, Color.rgb(15, 20, 33),
                Color.rgb(8, 10, 17), Shader.TileMode.CLAMP));
        canvas.drawRoundRect(card, 32f * scale, 32f * scale, paint);
        paint.setShader(null);
        drawPanelField(canvas, card, scale);
        // A soft sheen from the top left, as light catches glass.
        paint.setShader(new android.graphics.RadialGradient(card.left + card.width() * .22f,
                card.top - card.height() * .05f, card.width() * .75f,
                Color.argb(12, 190, 210, 255), Color.argb(0, 190, 210, 255), Shader.TileMode.CLAMP));
        canvas.drawRoundRect(card, 32f * scale, 32f * scale, paint);
        paint.setShader(null);
        paint.setDither(false);
        // Glass edge: bright along the top, fading down the sides.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.5f * scale);
        paint.setShader(new LinearGradient(0f, card.top, 0f, card.bottom,
                new int[]{Color.argb(120, 220, 230, 255), Color.argb(40, 220, 230, 255),
                        Color.argb(26, 220, 230, 255)}, new float[]{0f, .35f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(card, 32f * scale, 32f * scale, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        // The title's capitals sit centred on the Toolkit link and close X.
        drawText(canvas, paint, "Window & Display", left + 32f * scale,
                top + PopupControlLayout.TITLE_BASELINE * scale, 31f * scale, TEXT, Paint.Align.LEFT, true);
        drawDisplayHeader(canvas, paint, left + 32f * scale,
                left + cardWidth - 32f * scale, top, scale);

        RectF close = new RectF(left + cardWidth - 78f * scale, top + PopupControlLayout.CLOSE_TOP * scale,
                left + cardWidth - 28f * scale, top + PopupControlLayout.CLOSE_BOTTOM * scale);
        drawCloseIcon(canvas, paint, close.centerX(), close.centerY(), scale, closeFocused);

        RectF inputMode = new RectF(left + 32f * scale, top + PopupControlLayout.DPAD_TOP * scale,
                left + cardWidth - 32f * scale, top + PopupControlLayout.DPAD_BOTTOM * scale);
        // A plain settings row in both states (the switch shows on or off); the D-pad focus keeps its blue ring.
        glassTile(canvas, paint, inputMode, 16f * scale, G_ROW, scale);
        // Hover lights only the switch (below), as the app's switch rows do; the D-pad rings the whole row.
        if (inputToggleFocused && !pointerActive)
            strokeRound(canvas, paint, inputMode, BLUE_BRIGHT, 16f * scale, 2.5f * scale);
        drawDpadRowIcon(canvas, paint, inputMode.left + 34f * scale, inputMode.centerY(), scale,
                dpadNavigationEnabled ? BLUE_BRIGHT : SECONDARY);
        float inputText = inputMode.left + 62f * scale;
        // Says it's for this popup (not the D-pad gesture mode); a swipe moves once, swipe and hold repeats.
        drawText(canvas, paint, "Use Pod touchscreen as D-pad in this popup",
                inputText, top + PopupControlLayout.DPAD_TITLE * scale, 18f * scale,
                TEXT, Paint.Align.LEFT, true);
        String inputHint = dpadNavigationEnabled
                ? selectionArmed && inputToggleFocused
                        ? "Tap center again to confirm"
                        : DPAD_HINT
                : DPAD_OFF_HINT;
        // The longer D-pad line shrinks a little (not below 14) to keep a clear gap before the switch.
        float hintRoom = inputMode.right - (92f + 20f) * scale - inputText;
        float hintSize = 17f * scale;
        float hintWidth = measureTextWidth(inputHint, hintSize, false);
        if (hintWidth > hintRoom) hintSize = Math.max(14f * scale, hintSize * hintRoom / hintWidth);
        drawText(canvas, paint, inputHint,
                inputText, top + PopupControlLayout.DPAD_HINT * scale, hintSize,
                selectionArmed && inputToggleFocused ? WARNING
                        : dpadNavigationEnabled ? P_CHOICE_TEXT : SECONDARY,
                Paint.Align.LEFT, false);
        RectF inputSwitch = new RectF(inputMode.right - 92f * scale,
                inputMode.top + PopupControlLayout.DPAD_SWITCH_INSET * scale, inputMode.right - 16f * scale,
                inputMode.bottom - PopupControlLayout.DPAD_SWITCH_INSET * scale);
        fillRound(canvas, paint, inputSwitch, dpadNavigationEnabled ? BLUE : SWITCH_OFF_TRACK, 20f * scale);
        if (inputToggleFocused && pointerActive) {
            float knobX = dpadNavigationEnabled ? inputSwitch.right - 18f * scale : inputSwitch.left + 18f * scale;
            float halo = (13f + 9f) * scale, ring = Math.max(1f, halo * 1.75f / 16f);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(H_HALO);
            canvas.drawCircle(knobX, inputSwitch.centerY(), halo, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(ring);
            paint.setColor(H_HALO_RING);
            canvas.drawCircle(knobX, inputSwitch.centerY(), halo - ring / 2f, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(dpadNavigationEnabled ? TEXT : SWITCH_OFF_KNOB);
        canvas.drawCircle(dpadNavigationEnabled
                        ? inputSwitch.right - 18f * scale
                        : inputSwitch.left + 18f * scale,
                inputSwitch.centerY(), 13f * scale, paint);

        float contentLeft = left + 32f * scale;
        float contentRight = left + cardWidth - 32f * scale;
        drawToolkitLink(canvas, paint, contentLeft, contentRight, top, scale);
        canvas.save();
        drawTabs(canvas, paint, contentLeft, contentRight, top, scale);
        if (discardConfirmation) {
            drawDiscardConfirmation(canvas, paint, contentLeft, contentRight, top, scale);
        } else if (page == PAGE_WINDOW) {
            drawWindowPage(canvas, paint, contentLeft, contentRight, top, scale);
        } else if (page == PAGE_SYSTEM) {
            drawSystemPage(canvas, paint, contentLeft, contentRight, top, scale);
        } else {
            drawSecretPage(canvas, paint, contentLeft, contentRight, top, scale);
        }
        if (targetPickerOpen && !discardConfirmation)
            drawTargetPicker(canvas, paint, left, cardWidth, top, cardHeight, scale);
        if (distanceMenu != 0 && page == PAGE_WINDOW && !discardConfirmation)
            drawDistanceMenu(canvas, paint, contentLeft, contentRight, top - windowShift() * scale, scale);
        if (resolutionPopupOpen) {
            canvas.save();
            canvas.translate(left, top);
            canvas.scale(scale, scale);
            HdmiResolutionPopup.draw(this, canvas, paint, cardHeight / scale, resolutionLines(), resolutionOffset,
                    resolutionListChecking(), resolutionNote(), pointerActive ? resolutionHover : HdmiResolutionPopup.CLOSE);
            canvas.restore();
        }
        canvas.restore();
        return bitmap;
    }

    private void drawBrandMark(Canvas canvas, Paint paint, float centerX, float centerY,
            float size, boolean available) {
        if (!available) canvas.saveLayerAlpha(centerX - size, centerY - size,
                centerX + size, centerY + size, 128);
        ToolkitBrandMark.draw(canvas, paint, brandPath, centerX, centerY, size);
        if (!available) canvas.restore();
    }

    /** Window icons are 32 units (were 40, which filled about 77% of the row), so the names lead. */
    static final float WINDOW_ICON_SIZE = 32f;

    /**
     * A window's icon ({@link #WINDOW_ICON_SIZE} units) centred at (cx, cy): Toolkit's own window shows the in-app brand
     * mark rather than its launcher icon; an app without a readable icon shows its initial. The selector and the
     * target list share it.
     */
    private void drawWindowIcon(Canvas canvas, Paint paint, WindowTarget target, Bitmap icon,
            float cx, float cy, float scale) {
        float half = WINDOW_ICON_SIZE / 2f * scale;
        if (isToolkit(target)) {
            drawBrandMark(canvas, paint, cx, cy, WINDOW_ICON_SIZE * scale, true);
        } else if (icon != null && !icon.isRecycled()) {
            RectF iconBox = new RectF(cx - half, cy - half, cx + half, cy + half);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            paint.setFilterBitmap(true);
            canvas.drawBitmap(icon, null, iconBox, paint);
        } else {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.rgb(48, 72, 108));
            canvas.drawCircle(cx, cy, half + 1f * scale, paint);
            String initial = normalizeText(target.label).trim();
            if (initial.isEmpty()) initial = "?";
            drawText(canvas, paint, initial.substring(0, 1), cx, cy + 6f * scale,
                    16f * scale, BLUE_BRIGHT, Paint.Align.CENTER, true);
        }
    }

    private boolean isToolkit(WindowTarget target) {
        // Fixed ID, not the context: this popup is drawn inside the privileged helper process.
        return BuildConfig.APPLICATION_ID.equals(target.packageName);
    }

    private void drawDiscardConfirmation(Canvas canvas, Paint paint, float left, float right,
            float top, float scale) {
        RectF box = new RectF(left, top + PopupControlLayout.DISCARD_TOP * scale, right,
                top + PopupControlLayout.DISCARD_BOTTOM * scale);
        glassTile(canvas, paint, box, 16f * scale, G_ROW, scale);
        drawText(canvas, paint, "Discard unapplied changes?", left + 24f * scale,
                top + (PopupControlLayout.DISCARD_TOP + 49f) * scale, 28f * scale, TEXT, Paint.Align.LEFT, true);
        drawText(canvas, paint, "Your selections have not been applied.", left + 24f * scale,
                top + (PopupControlLayout.DISCARD_TOP + 89f) * scale, 21f * scale, SECONDARY, Paint.Align.LEFT, false);
        drawText(canvas, paint, selectionArmed ? "Tap center again for OK" : "Keep editing, or discard and close this popup.",
                left + 24f * scale, top + (PopupControlLayout.DISCARD_TOP + 126f) * scale, 18f * scale,
                selectionArmed ? WARNING : SECONDARY, Paint.Align.LEFT, false);
        drawDiscardButton(canvas, paint, discardButtonBounds(left, right, top, scale, 0),
                "Keep editing", 0, scale);
        drawDiscardButton(canvas, paint, discardButtonBounds(left, right, top, scale, 1),
                "Discard", 1, scale);
    }

    private static RectF discardButtonBounds(float left, float right, float top,
            float scale, int choice) {
        float middle = (left + right) / 2f;
        return new RectF(choice == 0 ? left + 24f * scale : middle + BUTTON_GAP / 2f * scale,
                top + PopupControlLayout.DISCARD_BUTTON_TOP * scale,
                choice == 0 ? middle - BUTTON_GAP / 2f * scale : right - 24f * scale,
                top + PopupControlLayout.DISCARD_BUTTON_BOTTOM * scale);
    }

    private void drawDiscardButton(Canvas canvas, Paint paint, RectF box, String label,
            int choice, float scale) {
        boolean focused = pointerActive ? discardHover == choice : discardFocus == choice;
        polishItem(canvas, paint, box, 16f * scale, focused, G_RAISED, scale);
        drawText(canvas, paint, label, box.centerX(), box.centerY() + 8f * scale,
                23f * scale, choice == 1 ? WARNING : LINK, Paint.Align.CENTER, true);
    }

    private float pageCardHeight() {
        return page == PAGE_WINDOW ? targetPickerOpen
                ? PopupControlLayout.WINDOW_CARD_HEIGHT
                : PopupControlLayout.WINDOW_CARD_HEIGHT
                        - (WindowSceneControl.valid(openingWindowDistance) ? 0f
                                : PopupControlLayout.WINDOW_DISTANCE_COLLAPSE)
                        - windowShift()
                : page == PAGE_SECRET ? PopupControlLayout.HIDDEN_CARD_HEIGHT
                : (PopupControlLayout.SYSTEM_CARD_HEIGHT + systemOffset());
    }

    /** Tallest card of any page; the top edge is placed for this height so it never moves. */
    private static float maxPageCardHeight() {
        return PopupControlLayout.MAX_CARD_HEIGHT;
    }

    static void drawCloseIcon(Canvas canvas, Paint paint, float cx, float cy, float scale, boolean focused) {
        float arm = 8f * scale;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.4f * scale);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(focused ? BLUE_BRIGHT : SECONDARY);
        canvas.drawLine(cx - arm, cy - arm,
                cx + arm, cy + arm, paint);
        canvas.drawLine(cx + arm, cy - arm,
                cx - arm, cy + arm, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawDisplayHeader(Canvas canvas, Paint paint, float left, float right,
            float top, float scale) {
        if (page == PAGE_SYSTEM && hasResolutionLink()) {
            float cardLeft = left - 32f * scale;
            right = cardLeft + (HdmiResolutionPopup.linkLeft(this) - 12f) * scale;
            canvas.save();
            canvas.translate(cardLeft, top);
            canvas.scale(scale, scale);
            HdmiResolutionPopup.drawLink(this, canvas, paint, focus == RESOLUTIONS_FOCUS && !resolutionPopupOpen);
            canvas.restore();
        }
        drawDisplayStrip(canvas, paint, left, right, top + PopupControlLayout.STATUS_CENTER * scale, scale);
    }

    void drawDisplayStrip(Canvas canvas, Paint paint, float left, float right, float cy, float scale) {
        boolean initializing = awaitingDisplayRead || pendingCapabilities != null
                || (capabilities.connected && (!capabilities.modeListKnown || !capabilities.xrClassificationKnown));
        int stateColor = initializing ? WARNING : capabilities.connected ? SUCCESS : ERROR;
        // The glasses line, centred in its band (drawn with the panel) and lined up with the title's left edge:
        // status dot, display name, a small dot, the live signal. It's information, not a control, so it has no box.
        String signal = initializing ? "Checking signal" : capabilities.liveModeLabel();
        float signalWidth = measureTextWidth(signal, 17f * scale, false);
        float maxName = right - left - (22f + 26f) * scale - signalWidth;
        String name = pendingCapabilities != null || awaitingDisplayRead ? "External display" : capabilities.displayName;
        if (measureTextWidth(name, 17f * scale, true) > maxName) {
            int end = name.length();
            while (end > 0 && measureTextWidth(name.substring(0, end) + "...", 17f * scale, true) > maxName)
                end = name.offsetByCodePoints(end, -1);
            name = name.substring(0, end) + "...";
        }
        float nameWidth = measureTextWidth(name, 17f * scale, true);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.argb(60, Color.red(stateColor), Color.green(stateColor), Color.blue(stateColor)));
        canvas.drawCircle(left + 6f * scale, cy, 8.5f * scale, paint);
        paint.setColor(stateColor);
        canvas.drawCircle(left + 6f * scale, cy, 4.5f * scale, paint);
        drawText(canvas, paint, name, left + 22f * scale, cy + 6f * scale, 17f * scale,
                TEXT, Paint.Align.LEFT, true);
        float sep = left + 22f * scale + nameWidth + 13f * scale;
        paint.setColor(P_LABEL);
        canvas.drawCircle(sep, cy, 2f * scale, paint);
        drawText(canvas, paint, signal, sep + 13f * scale, cy + 6f * scale, 17f * scale,
                initializing ? WARNING : SECONDARY, Paint.Align.LEFT, false);
    }

    private void drawTabs(Canvas canvas, Paint paint, float left, float right,
            float top, float scale) {
        // A compact track centred in the tab row; the tap areas (tabAt) still cover the whole row.
        RectF track = new RectF(left, top + PopupControlLayout.TABS_TRACK_TOP * scale,
                right, top + PopupControlLayout.TABS_TRACK_BOTTOM * scale);
        glassTile(canvas, paint, track, PopupControlLayout.TABS_TRACK_RADIUS * scale, G_TRACK, scale);
        // The same columns as tabAt, so each pill sits over its own tap area.
        float gap = 6f * scale, inset = PopupControlLayout.TABS_PILL_INSET * scale, between = BUTTON_GAP * scale;
        float tabWidth = (track.width() - gap * 2f - between * 2f) / 3f;
        RectF displayTab = new RectF(track.left + gap, track.top + inset,
                track.left + gap + tabWidth, track.bottom - inset);
        RectF windowTab = new RectF(displayTab.right + between, track.top + inset,
                displayTab.right + between + tabWidth, track.bottom - inset);
        RectF secretTab = new RectF(windowTab.right + between, track.top + inset,
                track.right - gap, track.bottom - inset);
        boolean keyboardFocus = focus == 0 && !pointerActive;
        drawTab(canvas, paint, displayTab, "Display",
                page == PAGE_SYSTEM, keyboardFocus && page == PAGE_SYSTEM,
                pointerActive && pointerHoverTab == PAGE_SYSTEM, true, scale);
        boolean windowAvailable = isWindowPageAvailable();
        drawTab(canvas, paint, windowTab, "Window",
                windowAvailable && page == PAGE_WINDOW,
                windowAvailable && keyboardFocus && page == PAGE_WINDOW,
                windowAvailable && pointerActive && pointerHoverTab == PAGE_WINDOW,
                windowAvailable, scale);
        drawTab(canvas, paint, secretTab, "Hidden",
                page == PAGE_SECRET, keyboardFocus && page == PAGE_SECRET,
                pointerActive && pointerHoverTab == PAGE_SECRET, true, scale);
    }

    private void drawTab(Canvas canvas, Paint paint, RectF rect, String label,
            boolean selected, boolean focused, boolean hovered, boolean enabled,
            float scale) {
        float radius = PopupControlLayout.TABS_PILL_RADIUS * scale;
        if (enabled && selected) {
            fillRound(canvas, paint, rect, TAB_SELECTED, radius);
        } else if (enabled && hovered) {
            fillRound(canvas, paint, rect, H_FILL, radius);
        }
        if (enabled && (focused || hovered))
            strokeRound(canvas, paint, rect, TAB_FOCUS, radius, (focused ? 2.5f : 2f) * scale);
        else if (enabled && selected)
            strokeRound(canvas, paint, rect, TAB_SELECTED_EDGE, radius, 1.5f * scale);
        float size = PopupControlLayout.TABS_TEXT_SIZE * scale;
        drawText(canvas, paint, label, rect.centerX(), capCenteredY(rect.centerY(), size, true), size,
                !enabled ? Color.rgb(96, 100, 108) : selected ? TAB_TEXT : hovered ? TEXT : P_LABEL,
                Paint.Align.CENTER, true);
    }

    /**
     * The y to pass to {@link #drawText} so a label's capitals sit centred on {@code centerY}, for the bundled
     * font and for the fallback glyphs.
     */
    float capCenteredY(float centerY, float size, boolean bold) {
        if (fontAtlas != null && !fontAtlas.isRecycled()) {
            int weight = bold ? 1 : 0, index = 'H' - FONT_FIRST_CHARACTER;
            int capTop = fontGlyphTop[weight][index], capBottom = fontGlyphBottom[weight][index];
            float glyphScale = size / (FONT_CONTENT_BOTTOM - FONT_CONTENT_TOP);
            float cap = capBottom > capTop ? (capBottom - capTop) * glyphScale : size * .7f;
            // drawAtlasText sets capitals on a baseline .15 of the size above y.
            return centerY + size * .15f + cap / 2f;
        }
        // The fallback glyphs fill y - size to y.
        return centerY + size / 2f;
    }

    /**
     * The Target window line ("App windows ›" at its right end with 2 or more windows), the bar with the window's name
     * and its own controls, Multi-window's words line, then the distance section moved up to follow them.
     */
    private void drawWindowPage(Canvas canvas, Paint paint, float contentLeft,
            float contentRight, float top, float scale) {
        WindowTarget target = selectedWindow();
        drawText(canvas, paint, "Target window", contentLeft + 5f * scale,
                top + PopupControlLayout.WINDOW_TARGET_LABEL * scale, 16f * scale, P_LABEL,
                Paint.Align.LEFT, true);
        if (focus == 1 && !hasWindowSelector()) focus = 2;
        if (target != null && hasWindowSelector()) drawAppWindowsLink(canvas, paint, contentRight, top, scale);
        // The bar does nothing itself, so it never lights up; only its buttons do.
        RectF bar = windowBarRect(contentLeft, contentRight, top, scale);
        glassTile(canvas, paint, bar, 16f * scale, G_ROW, scale);
        RectF[] row = windowRowRects(contentLeft, contentRight, top, scale);
        if (target == null) {
            drawText(canvas, paint, "No app window", bar.left + 24f * scale, bar.centerY() + 7f * scale, 18f * scale,
                    DISABLED_TEXT, Paint.Align.LEFT, true);
        } else {
            if (focus == AI3D_FOCUS && row[0] == null) focus = 2;
            if (focus == POSITION_FOCUS && row[2] == null) focus = 2;
            if (focus == WINDOW_CLOSE_FOCUS && row[3] == null) focus = 2;
            float cy = bar.centerY();
            drawWindowIcon(canvas, paint, target, isToolkit(target) ? null : targetIcon(target.packageName),
                    bar.left + 32f * scale, cy, scale);
            float nameLeft = bar.left + 60f * scale;
            float nameRight = (row[0] != null ? row[0].left : row[1].left) - 12f * scale;
            drawRowName(canvas, paint, target.label, nameLeft, cy, nameRight - nameLeft, scale);
            if (row[0] != null) {
                drawAi3dButton(canvas, paint, row[0], target, false,
                        pointerActive ? pointerHoverToken == 260 : focus == AI3D_FOCUS, scale);
            }
            boolean shapeOpen = windowMenu == WINDOW_SHAPE_MENU;
            drawWindowShapeButton(canvas, paint, row[1], target, !isMultiWindowMode(), shapeOpen,
                    !shapeOpen && (pointerActive ? pointerHoverToken == 261 : focus == 2), scale);
            if (row[2] != null) {
                boolean open = windowMenu == WINDOW_POSITION_MENU;
                drawListPosition(canvas, paint, row[2], target, open,
                        !open && (pointerActive ? pointerHoverToken == 262 : focus == POSITION_FOCUS), scale);
            }
            if (row[3] != null) {
                boolean closing = closingWindow && closingTarget == target;
                boolean active = pointerActive ? pointerHoverToken == 264 : focus == WINDOW_CLOSE_FOCUS;
                drawListClose(canvas, paint, row[3], active && !closing, closing, !closingWindow, scale);
            }
            if (isMultiWindowMode()) drawWindowWords(canvas, paint, target, contentLeft, top, scale);
        }
        drawDistanceSection(canvas, paint, contentLeft, contentRight, top - windowShift() * scale, scale);
        // The bar's menus float over the section below; drawn last.
        if (windowMenu != 0 && target != null) {
            if (windowMenu == WINDOW_SHAPE_MENU) {
                RectF anchor = windowShapeMenuAnchor(row[1], scale);
                drawShapeMenu(canvas, paint, shapeMenuRect(anchor, shapeChoices(target).length, LIST_SHAPE_MENU_WIDTH,
                        top, scale), anchor, target, actualWindowLayout, draftWindowLayout, windowShapeFocus,
                        pointerHoverShapeItem, scale);
            } else if (row[2] != null && positionMenuWindow == selectedWindowIndex) {
                drawPositionMenu(canvas, paint, new RectF(contentLeft, top, contentRight, top), row[2], top, scale);
            }
        }
    }

    /**
     * Below a divider centered in its gap: the multi-window distance title, the slider (range at
     * its ends, value between them), then the rule and timing dropdowns. Single-window shows one
     * line instead.
     */
    private void drawDistanceSection(Canvas canvas, Paint paint, float contentLeft,
            float contentRight, float top, float scale) {
        float centerX = (contentLeft + contentRight) / 2f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.5f * scale);
        paint.setColor(Color.argb(34, 255, 255, 255));
        float dividerY = top + PopupControlLayout.WINDOW_DIVIDER * scale;
        canvas.drawLine(contentLeft, dividerY, contentRight, dividerY, paint);
        paint.setStyle(Paint.Style.FILL);
        // In single window the section can't be used: its heading is dimmed; the line under
        // it stays readable, as it says what to do.
        boolean multiWindow = WindowSceneControl.valid(openingWindowDistance);
        drawText(canvas, paint, "Multi-window only", centerX,
                top + PopupControlLayout.WINDOW_SECTION_TITLE * scale,
                PopupControlLayout.WINDOW_SECTION_TITLE_SIZE * scale, multiWindow ? TEXT : DISABLED_TEXT,
                Paint.Align.CENTER, true);
        if (!multiWindow) {
            drawText(canvas, paint, "Switch to Multi-window to use window distance", centerX,
                    top + PopupControlLayout.WINDOW_SINGLE_LINE * scale, 17f * scale,
                    SECONDARY, Paint.Align.CENTER, false);
            drawWindowFooter(canvas, paint, contentLeft, contentRight,
                    top - PopupControlLayout.WINDOW_DISTANCE_COLLAPSE * scale, scale);
            return;
        }
        drawResetLink(canvas, paint, contentLeft, contentRight, top, scale);
        boolean editable = distanceEditable();
        float trackLeft = contentLeft + 14f * scale;
        float trackRight = contentRight - 14f * scale;
        float trackY = top + PopupControlLayout.WINDOW_SLIDER_Y * scale;
        if (editable) {
            // A soft blue halo under the thumb (the shared slider then draws on top of it).
            float fraction = (draftWindowDistance - WindowSceneControl.MIN_DISTANCE)
                    / (WindowSceneControl.MAX_DISTANCE - WindowSceneControl.MIN_DISTANCE);
            float thumbX = trackLeft + (trackRight - trackLeft) * Math.max(0f, Math.min(1f, fraction));
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.argb(56, Color.red(BLUE_BRIGHT), Color.green(BLUE_BRIGHT), Color.blue(BLUE_BRIGHT)));
            canvas.drawCircle(thumbX, trackY, 22f * scale, paint);
        }
        WindowDistanceSlider.draw(canvas,paint,trackLeft,trackRight,trackY,scale,
                draftWindowDistance,editable,BLUE,focus==3?BLUE_BRIGHT:TEXT);

        int rangeColor = editable ? P_LABEL : DISABLED_TEXT;
        float labelsY = top + PopupControlLayout.WINDOW_DISTANCE_LABELS * scale;
        drawText(canvas, paint, "1.3 - Closer", contentLeft + 5f * scale, labelsY,
                16f * scale, rangeColor, Paint.Align.LEFT, false);
        drawText(canvas, paint, "9.0 - Farther", contentRight - 5f * scale, labelsY,
                16f * scale, rangeColor, Paint.Align.RIGHT, false);
        String name = "Window distance";
        String value = String.format(Locale.US, "%.1f", draftWindowDistance);
        float nameWidth = measureTextWidth(name, 17f * scale, false);
        float spaces = measureTextWidth("  ", 17f * scale, false);
        float valueWidth = measureTextWidth(value, 18f * scale, true);
        float start = centerX - (nameWidth + spaces + valueWidth) / 2f;
        drawText(canvas, paint, name, start, labelsY, 17f * scale,
                editable ? SECONDARY : DISABLED_TEXT, Paint.Align.LEFT, false);
        drawText(canvas, paint, value, start + nameWidth + spaces, labelsY, 18f * scale,
                editable ? BLUE_BRIGHT : DISABLED_TEXT, Paint.Align.LEFT, true);
        // With the D-pad the slider shows its focus with a ring, as buttons do (only the thumb turned blue,
        // so it looked skipped); left / right then move it.
        if (editable && focus == 3 && !pointerActive) {
            RectF ring = new RectF(contentLeft - 6f * scale, trackY - 20f * scale,
                    contentRight + 6f * scale, labelsY + 8f * scale);
            strokeRound(canvas, paint, ring, BLUE_BRIGHT, 14f * scale, 2.5f * scale);
            paint.setStyle(Paint.Style.FILL);
        }

        drawRuleDropdown(canvas, paint, ruleDropdownBounds(RULE_MENU, contentLeft,
                        contentRight, top, scale),
                ruleKnown ? RULE_LABELS[ruleChoice()] : "Unavailable", RULE_MENU,
                ruleKnown && (temporaryDistance || draftRuleApply != openingRuleApply), ruleKnown, scale);
        if (timingDropdownShown()) {
            drawRuleDropdown(canvas, paint, ruleDropdownBounds(TIMING_MENU, contentLeft,
                            contentRight, top, scale),
                    WindowSceneControl.TIMING_LABELS[draftRuleTiming], TIMING_MENU,
                    draftRuleTiming != openingRuleTiming || !openingRuleApply, true, scale);
        }
        drawWindowFooter(canvas, paint, contentLeft, contentRight, top, scale);
    }

    /** Cyan "Reset" (it does something): a soft pill while hovered or focused (an outline
     *  too with the D-pad); gray while the slider is already at the default. */
    private void drawResetLink(Canvas canvas, Paint paint, float contentLeft, float contentRight,
            float top, float scale) {
        boolean available = resetAvailable() && !discardConfirmation && distanceMenu == 0;
        boolean active = available && focus == RESET_FOCUS;
        RectF box = resetBounds(contentLeft, contentRight, top, scale);
        if (active) {
            fillRound(canvas, paint, box, LINK_HOVER_FILL, 12f * scale);
            if (!pointerActive) strokeRound(canvas, paint, box, LINK, 12f * scale, 1.5f * scale);
        }
        drawText(canvas, paint, "Reset", contentRight - 5f * scale,
                top + PopupControlLayout.WINDOW_SECTION_TITLE * scale, RESET_LABEL * scale,
                !available ? DISABLED_TEXT : active ? LINK_ACTIVE : LINK, Paint.Align.RIGHT, true);
    }

    private void drawRuleDropdown(Canvas canvas, Paint paint, RectF box, String label,
            int menu, boolean pending, boolean enabled, float scale) {
        boolean active = enabled && (focus == menu || distanceMenu == menu);
        // Hovered (pointer over it, menu closed): soft blue; open menu or D-pad focus: the ring.
        boolean hovered = active && pointerActive && distanceMenu != menu;
        glassTile(canvas, paint, box, 14f * scale, !enabled ? G_TRACK : hovered ? H_FILL
                : active ? G_FOCUS_FILL : G_ROW, scale);
        if (active || pending) strokeRound(canvas, paint, box, hovered ? (pending ? BLUE_BRIGHT : H_EDGE)
                : BLUE_BRIGHT, 14f * scale, (active && !hovered ? 2.5f : 1.5f) * scale);
        float size = fittedTextSize(label, box.width() - 56f * scale, 17f * scale,
                14f * scale, true);
        drawText(canvas, paint, label, box.left + 16f * scale, box.centerY() + 6f * scale,
                size, enabled ? TEXT : DISABLED_TEXT, Paint.Align.LEFT, true);
        drawChevron(canvas, paint, box.right - 24f * scale, box.centerY(),
                distanceMenu == menu,
                active ? BLUE_BRIGHT : enabled ? LINK : DISABLED_TEXT, scale);
    }

    /** Opens upward over the slider; the current choice carries a check mark. */
    private void drawDistanceMenu(Canvas canvas, Paint paint, float contentLeft,
            float contentRight, float top, float scale) {
        RectF panel = distanceMenuPanel(contentLeft, contentRight, top, scale);
        fillRound(canvas, paint, panel, Color.rgb(17, 19, 26), 18f * scale);
        glassEdge(canvas, paint, panel, 18f * scale, scale);
        String[] labels = distanceMenuLabels();
        int current = distanceMenu == RULE_MENU ? ruleChoice() : draftRuleTiming;
        RectF[] rows = distanceMenuRows(contentLeft, contentRight, top, scale);
        for (int index = 0; index < rows.length; index++) {
            RectF row = rows[index];
            boolean highlighted = pointerActive ? pointerHoverMenuIndex == index
                    : distanceMenuIndex == index;
            polishItem(canvas, paint, row, 14f * scale, highlighted, G_ROW, scale);
            float size = fittedTextSize(labels[index], row.width() - 56f * scale,
                    17f * scale, 14f * scale, true);
            drawText(canvas, paint, labels[index], row.left + 14f * scale,
                    row.centerY() + 6f * scale, size, TEXT, Paint.Align.LEFT, true);
            if (index == current) drawCheck(canvas, paint, row.right - 24f * scale,
                    row.centerY(), scale);
        }
    }

    private static final float APPS_SLOT = 140f, FOOTER_GAP = 14f, CANCEL_SLOT = 160f;
    /** Between side-by-side buttons everywhere in the popup: the gap Cancel and Done have.
     *  Rows keep their outer edges; the buttons narrow to make room, labels stay centred. */
    static final float BUTTON_GAP = FOOTER_GAP;
    /** The Apps link: a grid icon with "Apps" under it, smaller than the footer buttons' text. */
    static final float APPS_ICON = 22f, APPS_ICON_GAP = 9f, APPS_LABEL = 17f;

    /** One footer row: Apps, Cancel, then the page's Done/apply button. Drawing and pointer
     *  hits share these rectangles. */
    static RectF[] footerSlots(float contentLeft, float contentRight, float rowTop,
            float rowBottom, float scale) {
        float appsRight = contentLeft + APPS_SLOT * scale;
        float cancelLeft = appsRight + FOOTER_GAP * scale;
        float cancelRight = cancelLeft + CANCEL_SLOT * scale;
        return new RectF[]{new RectF(contentLeft, rowTop, appsRight, rowBottom),
                new RectF(cancelLeft, rowTop, cancelRight, rowBottom),
                new RectF(cancelRight + FOOTER_GAP * scale, rowTop, contentRight, rowBottom)};
    }

    /** Horizontal centre of the Apps link: midway between the content's left edge (where the
     *  cards above start) and the Cancel button, so the gaps on both sides match. */
    static float appsCenterX(RectF slot, float scale) {
        return (slot.left + slot.right + FOOTER_GAP * scale) / 2f;
    }

    /** Apps opens the app drawer: a cyan link like the title row's Toolkit link (no box at
     *  rest), the grid icon above the word "Apps", the pair centred between the content's left
     *  edge and Cancel (see {@link #appsCenterX}) and vertically in the row. Hover and focus add
     *  the links' soft fill at the full button height; a D-pad focus also gets the link
     *  outline. The whole slot stays clickable. */
    private void drawAppsLink(Canvas canvas, Paint paint, RectF slot, float scale) {
        boolean available = !applying && !discardConfirmation;
        boolean active = available && appsFocused;
        float labelSize = APPS_LABEL * scale;
        float icon = APPS_ICON * scale;
        float group = Math.max(icon, measureTextWidth("Apps", labelSize, true));
        float centerX = appsCenterX(slot, scale);
        if (active) {
            RectF pill = new RectF(centerX - group / 2f - TOOLKIT_PAD * scale, slot.top,
                    centerX + group / 2f + TOOLKIT_PAD * scale, slot.bottom);
            fillRound(canvas, paint, pill, APPS_HOVER_FILL, 16f * scale);
            if (!pointerActive) strokeRound(canvas, paint, pill, BLUE_BRIGHT, 16f * scale, 1.5f * scale);
        }
        int color = !available ? SECONDARY : active ? LINK_ACTIVE : LINK;
        // Icon, gap, then the label's capitals (about two thirds of its size), centred as one
        // block; the label's baseline sits a third of its size below its capitals' centre, the
        // same ratio as the footer buttons' centred labels (+6 at 18).
        float capitals = labelSize * 2f / 3f;
        float blockTop = slot.centerY() - (icon + APPS_ICON_GAP * scale + capitals) / 2f;
        drawAppsIcon(canvas, paint, centerX - icon / 2f, blockTop, icon, color, scale);
        float baseline = blockTop + icon + APPS_ICON_GAP * scale + capitals;
        drawText(canvas, paint, "Apps", centerX, baseline, labelSize, color, Paint.Align.CENTER, true);
    }

    /** The app drawer icon: three outlined rounded squares and, top right, an outlined diamond
     *  (a square turned 45 degrees), in a {@code size} box at ({@code left}, {@code top}). */
    private void drawAppsIcon(Canvas canvas, Paint paint, float left, float top, float size,
            int color, float scale) {
        float stroke = 1.6f * scale;
        // Inset by half the line so the outlines stay inside the box.
        float inner = size - stroke, origin = stroke / 2f;
        float cell = inner * .38f, gap = inner - 2f * cell, corner = cell * .26f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(stroke);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(color);
        for (int row = 0; row < 2; row++) {
            for (int col = 0; col < 2; col++) {
                float l = left + origin + col * (cell + gap), t = top + origin + row * (cell + gap);
                if (row == 0 && col == 1) {
                    // A little larger than the squares so it looks the same size, kept inside
                    // the box: its right and top points sit on the box's edges.
                    float half = cell * .66f, cx = l + cell - half, cy = t + half;
                    android.graphics.Path diamond = new android.graphics.Path();
                    diamond.moveTo(cx, cy - half);
                    diamond.lineTo(cx + half, cy);
                    diamond.lineTo(cx, cy + half);
                    diamond.lineTo(cx - half, cy);
                    diamond.close();
                    canvas.drawPath(diamond, paint);
                } else {
                    canvas.drawRoundRect(new RectF(l, t, l + cell, t + cell), corner, corner, paint);
                }
            }
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeJoin(Paint.Join.MITER);
    }

    /** Cyan link like the app's: mark, two spaces, label, two spaces, chevron; no box at rest. */
    private void drawToolkitLink(Canvas canvas, Paint paint, float contentLeft,
            float contentRight, float top, float scale) {
        boolean available = !discardConfirmation && distanceMenu == 0;
        boolean active = available && openToolkitFocused;
        RectF group = toolkitLinkGroup(contentLeft, contentRight, top, scale);
        if (active) {
            RectF pill = new RectF(group.left - TOOLKIT_PAD * scale, group.top,
                    group.right + TOOLKIT_PAD * scale, group.bottom);
            fillRound(canvas, paint, pill, Color.argb(40, 255, 255, 255), 12f * scale);
            // A D-pad selection also gets the link outline, as app links do on focus.
            if (!pointerActive) strokeRound(canvas, paint, pill, LINK, 12f * scale, 1.5f * scale);
        }
        int color = !available ? SECONDARY : active ? LINK_ACTIVE : LINK;
        float markSize = TOOLKIT_MARK * scale;
        float markHalf = ToolkitBrandMark.visibleHalf(markSize);
        float centerY = group.centerY();
        drawBrandMark(canvas, paint, group.left + markHalf, centerY, markSize, available);
        float spaces = measureTextWidth("  ", TOOLKIT_LABEL * scale, true);
        drawText(canvas, paint, "Open INAIR OS Toolkit", group.left + markHalf * 2f + spaces,
                centerY + 6.5f * scale, TOOLKIT_LABEL * scale, color, Paint.Align.LEFT, true);
        float chevronLeft = group.right - TOOLKIT_CHEVRON * scale;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(2f * scale);
        paint.setColor(color);
        canvas.drawLine(chevronLeft, centerY - 6f * scale, group.right, centerY, paint);
        canvas.drawLine(group.right, centerY, chevronLeft, centerY + 6f * scale, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawChevron(Canvas canvas, Paint paint, float centerX, float centerY,
            boolean up, int color, float scale) {
        float half = 6f * scale, rise = (up ? -3f : 3f) * scale;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(2f * scale);
        paint.setColor(color);
        canvas.drawLine(centerX - half, centerY - rise, centerX, centerY + rise, paint);
        canvas.drawLine(centerX, centerY + rise, centerX + half, centerY - rise, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawCheck(Canvas canvas, Paint paint, float centerX, float centerY,
            float scale) {
        drawCheck(canvas, paint, centerX, centerY, BLUE_BRIGHT, scale);
    }

    private void drawCheck(Canvas canvas, Paint paint, float centerX, float centerY, int color, float scale) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(2.5f * scale);
        paint.setColor(color);
        canvas.drawLine(centerX - 7f * scale, centerY, centerX - 2f * scale,
                centerY + 5f * scale, paint);
        canvas.drawLine(centerX - 2f * scale, centerY + 5f * scale, centerX + 7f * scale,
                centerY - 6f * scale, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
    }

    /** Largest size from {@code preferred} down to {@code minimum} that fits {@code width}. */
    private float fittedTextSize(String text, float width, float preferred, float minimum,
            boolean bold) {
        float size = preferred;
        while (size > minimum && measureTextWidth(text, size, bold) > width) size -= .5f;
        return Math.max(minimum, size);
    }

    private boolean showWindowDepthHint() {
        WindowTarget target = selectedWindow();
        return target != null && ai3dShown() && ai3dSupported(target) && !appsFocused && !applying
                && !discardConfirmation && !ai3dPending && ai3dState(target) == Ai3dReadPolicy.ON
                && !hasStatusMessage();
    }

    /** Status line and Cancel/apply buttons; {@code top} is shifted up when distance is collapsed. */
    private void drawWindowFooter(Canvas canvas, Paint paint, float contentLeft,
            float contentRight, float top, float scale) {
        if (!appsFocused && TEMPORARY_DISTANCE_HINT.equals(statusMessage)) {
            drawWrappedText(canvas, paint, TEMPORARY_DISTANCE_HINT, contentLeft,
                    top + (PopupControlLayout.WINDOW_RULE_BOTTOM + 18f) * scale,
                    contentRight - contentLeft, 16f * scale, 16f * scale, SECONDARY, false);
        } else if (showWindowDepthHint()) {
            drawText(canvas, paint, Ai3dRules.DEPTH_SHORT, contentLeft,
                    top + (PopupControlLayout.WINDOW_STATUS + 6f) * scale, 16f * scale,
                    SECONDARY, Paint.Align.LEFT, false);
        } else drawStatusLine(canvas, paint, contentLeft, top + PopupControlLayout.WINDOW_STATUS * scale, scale);

        RectF[] slots = footerSlots(contentLeft, contentRight,
                top + PopupControlLayout.WINDOW_FOOTER_TOP * scale,
                top + PopupControlLayout.WINDOW_FOOTER_BOTTOM * scale, scale);
        RectF cancel = slots[1], apply = slots[2];
        drawAppsLink(canvas, paint, slots[0], scale);
        drawButton(canvas, paint, cancel, "Cancel", focus == 4, false, scale);
        boolean distanceChanged = isDistanceDirty() || isRuleDirty();
        String applyText = applying || applyingShapes ? "Applying"
                : barPending() || isWindowDirty() && distanceChanged ? "Apply changes"
                : isWindowDirty() ? "Apply layout"
                : isDistanceDirty() && draftRuleApply && !temporaryDistance ? "Save distance" : isRuleDirty() ? "Save" : "Done";
        drawButton(canvas, paint, apply, applyText, focus == 5, true, scale);
    }

    private void drawSystemPage(Canvas canvas, Paint paint, float contentLeft,
            float contentRight, float top, float scale) {
        float adjustedLeft = contentLeft - 32f * scale;
        float adjustedWidth = contentRight - contentLeft + 64f * scale;
        float rowTop = top + PopupControlLayout.systemRowTop(0) * scale;
        if (usesHdmiOutputControls()) {
            drawHdmiOutputRow(canvas, paint, adjustedLeft, adjustedWidth,
                    rowTop, scale, false);
        } else {
            drawChoiceRow(canvas, paint, adjustedLeft, adjustedWidth, rowTop, scale, 1,
                    "Tracking mode", "0DoF", "3DoF", draft.dof == 3, actual.dof == 3,
                    true, supportsSystem3d());
        }
        rowTop = top + PopupControlLayout.systemRowTop(1) * scale;
        if (usesHdmiOutputControls()) {
            drawHdmiOutputRow(canvas, paint, adjustedLeft, adjustedWidth, rowTop, scale, true);
        } else drawChoiceRow(canvas, paint, adjustedLeft, adjustedWidth, rowTop, scale, 2,
                "Display mode", "2D", "3D", draft.is3d, actual.is3d,
                true, supportsSystem3d());
        rowTop = top + PopupControlLayout.systemRowTop(2) * scale;
        String note = hdmiResolutionNote();
        if (note != null) {
            float noteSize = 15f * scale;
            float width = contentRight - contentLeft - 12f * scale;
            noteSize *= Math.min(1f, width / measureTextWidth(note, noteSize, false));
            drawText(canvas, paint, note, contentLeft + 6f * scale, rowTop - 3f * scale,
                    noteSize, WARNING, Paint.Align.LEFT, false);
        }
        drawChoiceRow(canvas, paint, adjustedLeft, adjustedWidth, rowTop, scale, 3,
                "Window mode", "Single", "Multi", !draft.single, !actual.single,
                true, capabilities.connected);

        if (selectionShown()) XrSelectionRow.draw(this, canvas, paint, adjustedLeft, top, scale,
                draft.selection == 1, selectionDirty(), selectionEnabled() && !applying,
                !pointerActive && focus == XR_FOCUS, pointerActive && pointerHoverToken == 306);
        drawStatusLine(canvas, paint, contentLeft, top + (PopupControlLayout.SYSTEM_STATUS + systemOffset()) * scale, scale);

        RectF[] slots = footerSlots(contentLeft, contentRight, top + (PopupControlLayout.SYSTEM_FOOTER_TOP + systemOffset()) * scale,
                top + (PopupControlLayout.SYSTEM_FOOTER_BOTTOM + systemOffset()) * scale, scale);
        RectF cancel = slots[1], apply = slots[2];
        drawAppsLink(canvas, paint, slots[0], scale);
        drawButton(canvas, paint, cancel, "Cancel", focus == 4, false, scale);
        String applyText = applying ? "Applying" : isDirty()
                ? "Apply changes" : "Done";
        drawButton(canvas, paint, apply, applyText, focus == 5, true, scale);
    }

    private void drawHdmiOutputRow(Canvas canvas, Paint paint, float left,
            float cardWidth, float top, float scale, boolean mode3d) {
        drawText(canvas, paint, mode3d ? "3D SBS output" : "2D output",
                left + 38f * scale,
                top + 18f * scale, 16f * scale, P_LABEL,
                Paint.Align.LEFT, true);
        RectF track = new RectF(left + 32f * scale, top + PopupControlLayout.ROW_TRACK_TOP * scale,
                left + cardWidth - 32f * scale, top + PopupControlLayout.SYSTEM_TRACK_BOTTOM * scale);
        glassTile(canvas, paint, track, 22f * scale, G_TRACK, scale);
        float center = track.centerX();
        RectF first =new RectF(track.left + 6f * scale, track.top + 6f * scale,
                center - BUTTON_GAP / 2f * scale, track.bottom - 6f * scale);
        RectF second = new RectF(center + BUTTON_GAP / 2f * scale, track.top + 6f * scale,
                track.right - 6f * scale, track.bottom - 6f * scale);
        boolean draftDual = RESOLUTION_4K.equals(draft.resolution);
        boolean actualDual = RESOLUTION_4K.equals(actual.resolution);
        int row = mode3d ? 2 : 1;
        int token = mode3d ? 302 : 300;
        drawOutputSegment(canvas, paint, first, mode3d ? "3D 1080p" : "2D 1080p",
                "1920 x 1080 @60 Hz", !draftDual && draft.is3d == mode3d,
                !actualDual && actual.is3d == mode3d,
                capabilities.supports(1920, 1080, 60), scale,
                pointerActive ? pointerHoverToken == token : focus == row && !draftDual);
        drawOutputSegment(canvas, paint, second, mode3d ? "3D 4K" : "2D 4K",
                "3840 x 2160 @30 Hz", draftDual && draft.is3d == mode3d,
                actualDual && actual.is3d == mode3d,
                capabilities.supports(3840, 2160, 30), scale,
                pointerActive ? pointerHoverToken == token + 1 : focus == row && draftDual);
    }

    private void drawOutputSegment(Canvas canvas, Paint paint, RectF rect,
            String mode, String rates, boolean selected, boolean current,
            boolean enabled, float scale, boolean interactionHighlighted) {
        boolean applied = selected && current;
        boolean pending = selected && !current;
        polishChoice(canvas, paint, rect, applied, pending, enabled, interactionHighlighted, pointerActive, scale);
        drawText(canvas, paint, mode, rect.centerX(), rect.top + PopupControlLayout.OUTPUT_MODE_TEXT * scale, 18f * scale,
                polishChoiceText(applied, pending, enabled, interactionHighlighted), Paint.Align.CENTER, true);
        drawText(canvas, paint, rates, rect.centerX(), rect.top + PopupControlLayout.OUTPUT_RATE_TEXT * scale, 15f * scale,
                enabled ? P_LABEL : Color.rgb(90, 94, 102), Paint.Align.CENTER, false);
        polishDot(canvas, paint, rect, applied, pending, 15f, scale);
    }

    private void drawSecretPage(Canvas canvas, Paint paint, float contentLeft,
            float contentRight, float top, float scale) {
        RectF note = new RectF(contentLeft, top + PopupControlLayout.SECRET_NOTE_TOP * scale,
                contentRight, top + PopupControlLayout.SECRET_NOTE_BOTTOM * scale);
        // A tinted callout without an outline.
        glassTile(canvas, paint, note, 16f * scale, Color.argb(36, 102, 166, 255), scale);
        drawText(canvas, paint, "Note:", note.left + 15f * scale,
                note.top + 27f * scale, 17f * scale, BLUE_BRIGHT,
                Paint.Align.LEFT, true);
        float notePrefixWidth = measureAtlasText("Note:", 17f * scale, true);
        drawText(canvas, paint,
                "These modes are also available in INAIR Pod's hidden settings.",
                note.left + 15f * scale + notePrefixWidth + 8f * scale,
                note.top + 27f * scale,
                16f * scale, TEXT, Paint.Align.LEFT, false);
        drawWrappedText(canvas, paint, HIDDEN_NOTE_STEPS,
                note.left + 15f * scale, note.top + 59f * scale,
                note.width() - 30f * scale, 25f * scale,
                15f * scale, SECONDARY, false);

        drawSecretOptionsRow(canvas, paint, contentLeft, contentRight,
                top + secretRowTop(0) * scale, scale, 1, false, "2D options");
        drawSecretOptionsRow(canvas, paint, contentLeft, contentRight,
                top + secretRowTop(1) * scale, scale, 2, true, "3D options");

        drawStatusLine(canvas, paint, contentLeft,
                top + PopupControlLayout.HIDDEN_STATUS * scale, scale);

        RectF[] slots = footerSlots(contentLeft, contentRight,
                top + PopupControlLayout.HIDDEN_FOOTER_TOP * scale,
                top + PopupControlLayout.HIDDEN_FOOTER_BOTTOM * scale, scale);
        RectF cancel = slots[1], apply = slots[2];
        drawAppsLink(canvas, paint, slots[0], scale);
        drawButton(canvas, paint, cancel, "Cancel", focus == 3, false, scale);
        String applyText = applying ? "Applying" : isDirty()
                ? "Apply hidden mode" : "Done";
        drawButton(canvas, paint, apply, applyText, focus == 4, true, scale);
    }

    private void drawSecretOptionsRow(Canvas canvas, Paint paint, float left,
            float right, float top, float scale, int row, boolean mode3d,
            String label) {
        drawText(canvas, paint, label, left + 6f * scale, top + 18f * scale,
                16f * scale, P_LABEL, Paint.Align.LEFT, true);
        RectF track = new RectF(left, top + PopupControlLayout.ROW_TRACK_TOP * scale,
                right, top + PopupControlLayout.HIDDEN_TRACK_BOTTOM * scale);
        String[] labels = {"1920 x 1080", "3840 x 1080", "3840 x 2160"};
        int[] choices = visibleSecretChoices();
        if (choices.length > 0) glassTile(canvas, paint, track, 22f * scale, G_TRACK, scale);
        if (choices.length == 0) {
            drawText(canvas, paint, secretUnavailableMessage(), left + 4f * scale,
                    track.top + 46f * scale, 16f * scale, SECONDARY, Paint.Align.LEFT, false);
            return;
        }
        float edge = 4f * scale, between = BUTTON_GAP * scale;
        float cell = (track.width() - edge * 2f - between * (choices.length - 1)) / choices.length;
        int focusedChoice = HiddenModeChoices.selected(secretChoices(), secretIndex(draft.resolution));
        for (int slot = 0; slot < choices.length; slot++) {
            int choice = choices[slot];
            float cellLeft = track.left + edge + slot * (cell + between);
            RectF rect = new RectF(cellLeft, track.top + 6f * scale, cellLeft + cell,
                    track.bottom - 6f * scale);
            String resolution = secretResolution(choice);
            drawSecretDisplayModeSegment(canvas, paint, rect, labels[choice],
                    choice == 2 ? "30 Hz requested" : "60 Hz requested",
                    draft.is3d == mode3d && resolution.equals(draft.resolution),
                    actual.is3d == mode3d && resolution.equals(actual.resolution),
                    supportsSecretChoice(mode3d, choice), scale, pointerActive
                            ? pointerHoverToken == 400 + (row - 1) * 3 + choice
                            : focus == row && focusedChoice == choice);
        }
    }

    private void drawSecretDisplayModeSegment(Canvas canvas, Paint paint, RectF rect,
            String mode, String resolution, boolean selected, boolean current,
            boolean enabled, float scale, boolean interactionHighlighted) {
        boolean applied = enabled && selected && current;
        boolean pending = enabled && selected && !current;
        polishChoice(canvas, paint, rect, applied, pending, enabled, interactionHighlighted, pointerActive, scale);
        drawText(canvas, paint, mode, rect.centerX(), rect.top + PopupControlLayout.HIDDEN_MODE_TEXT * scale, 20f * scale,
                polishChoiceText(applied, pending, enabled, interactionHighlighted), Paint.Align.CENTER, true);
        drawText(canvas, paint, resolution, rect.centerX(), rect.top + (PopupControlLayout.HIDDEN_RES_TEXT - 1f) * scale, 15f * scale,
                enabled ? P_LABEL : Color.rgb(90, 94, 102), Paint.Align.CENTER, false);
        polishDot(canvas, paint, rect, applied, pending, 16f, scale);
    }

    private String secretUnavailableMessage() {
        return !capabilities.connected ? "No external display connected"
                : !capabilities.xrClassificationKnown || !capabilities.modeListKnown
                        ? "Checking display modes..." : "No supported hidden profiles reported";
    }

    // The App windows list's layout, in panel units from the list card's top or a row's left edge. Six
    // rows (INAIR's most app windows) and the Close all / Apply bar under them fit the card (ends 751 of 756).
    static final float LIST_HINT = 70f, LIST_LEGEND = 96f, LIST_ROWS_TOP = 112f;
    // A row, left to right: icon and name, AI 3D (3D display mode), the shape dropdown (icon and chevron), the Position
    // box (Multi-window; just room for "Center & recenter view", 180 of 181) and the close X. What a mode hides gives
    // its room to the name. Single-window shows the name and X.
    static final float LIST_AI3D_WIDTH = 44f, LIST_SHAPE_WIDTH = 64f, LIST_CONTROL_GAP = 6f, LIST_SHAPE_ICON = 26f;
    /** The gap under the last row when the card has no button bar (no Close all, no shape waiting). */
    static final float LIST_BOTTOM_GAP = 18f;
    static final float LIST_POSITION_LEFT = 379f, LIST_CLOSE_WIDTH = 44f;
    /** A Position box's text: one size smaller than the app names, so the longest choice shows whole. */
    static final float POSITION_TEXT = 14f;
    /** A position not known yet ("Set position"): dimmer than a last known one, a placeholder. */
    private static final int LIST_PLACEHOLDER = Color.rgb(92, 98, 110);
    private static final int APPLY_HOVER = Color.rgb(70, 145, 250);

    /** The App windows list card: the same side insets as the cards above it, a little under the D-pad row. */
    private RectF targetPickerShade(float left, float cardWidth, float top, float scale) {
        // The list card fits its rows instead of filling the page; the page under it is dimmed, and a
        // tap there closes the list. Close all and Apply share the bar under the rows: 16 under the last row,
        // 52 tall, 18 above the card's bottom. No bar when it would be empty (one window, no shape waiting); the
        // card grows downward when Apply appears, so the rows don't move.
        float sheetTop = PopupControlLayout.DPAD_BOTTOM + 9f;
        float rowsBottom = pickerRowsTop() + Math.max(0, pickerVisibleCount() - 1) * PopupControlLayout.PICKER_PITCH_COMPACT
                + PopupControlLayout.PICKER_ROW_COMPACT;
        float height = rowsBottom + (pickerBarShown() ? 16f + 52f + 18f : LIST_BOTTOM_GAP);
        float bottom = Math.min(sheetTop + height, PopupControlLayout.WINDOW_CARD_HEIGHT - 32f);
        return new RectF(left + 32f * scale, top + sheetTop * scale,
                left + cardWidth - 32f * scale, top + bottom * scale);
    }

    /** The list's own close X, top right of the list card, level with its title. */
    private RectF targetPickerCloseX(RectF shade, float scale) {
        float cx = shade.right - 40f * scale, cy = shade.top + 34f * scale;
        return new RectF(cx - 24f * scale, cy - 24f * scale, cx + 24f * scale, cy + 24f * scale);
    }

    private float pickerRowsTop() {
        return isMultiWindowMode() ? LIST_ROWS_TOP : LIST_ROWS_TOP - 20f;
    }

    /** Drawing and pointer hits use the same row bounds. */
    private RectF targetPickerRow(RectF shade, int row, float scale) {
        float rowTop = shade.top + (pickerRowsTop() + row * PopupControlLayout.PICKER_PITCH_COMPACT) * scale;
        return new RectF(shade.left + 18f * scale, rowTop,
                shade.right - 18f * scale, rowTop + PopupControlLayout.PICKER_ROW_COMPACT * scale);
    }

    /**
     * "Close all" under the rows; drawing and pointer hits share it. The whole bar, as wide as the
     * rows, until a shape waits for Apply; then the bar's left half, beside Apply.
     */
    private RectF targetPickerCloseAll(RectF shade, float scale) {
        return new RectF(shade.left + 18f * scale, shade.bottom - 70f * scale,
                applyShown() ? shade.centerX() - 6f * scale : shade.right - 18f * scale, shade.bottom - 18f * scale);
    }

    /** Apply the picked shapes: right of Close all, or the whole bar when Close all isn't shown. */
    private RectF targetPickerApply(RectF shade, float scale) {
        float start = closeAllShown() ? shade.centerX() + 6f * scale : shade.left + 18f * scale;
        return new RectF(start, shade.bottom - 70f * scale, shade.right - 18f * scale, shade.bottom - 18f * scale);
    }

    /** A row's close X at its right end (44 wide, 38 tall). */
    private RectF targetPickerClose(RectF item, float scale) {
        return new RectF(item.right - (6f + LIST_CLOSE_WIDTH) * scale, item.centerY() - 19f * scale,
                item.right - 6f * scale, item.centerY() + 19f * scale);
    }

    /** The Multi-window shape dropdown sits to the left of Position. */
    private RectF listShapeRect(RectF item, float scale) {
        float right = isMultiWindowMode() ? item.left + (LIST_POSITION_LEFT - 10f) * scale
                : item.right - (10f + LIST_CLOSE_WIDTH + 10f) * scale;
        return new RectF(right - LIST_SHAPE_WIDTH * scale, item.centerY() - 19f * scale, right,
                item.centerY() + 19f * scale);
    }

    /** A row's AI 3D button, just left of its shape dropdown (3D display mode only). */
    private RectF listAi3dRect(RectF item, float scale) {
        float right = listShapeRect(item, scale).left - LIST_CONTROL_GAP * scale;
        return new RectF(right - LIST_AI3D_WIDTH * scale, item.centerY() - 19f * scale, right,
                item.centerY() + 19f * scale);
    }

    /** Where a row's name area ends: just before its first control. */
    private float listNameRight(RectF item, float scale) {
        if (!isMultiWindowMode()) return targetPickerClose(item, scale).left - 4f * scale;
        return (ai3dShown() ? listAi3dRect(item, scale) : listShapeRect(item, scale)).left - 4f * scale;
    }

    /** A row's Position value (it opens the Position menu); Just room for "Center & recenter view". */
    private RectF listPositionRect(RectF item, float scale) {
        return new RectF(item.left + LIST_POSITION_LEFT * scale, item.centerY() - 19f * scale,
                item.right - (10f + LIST_CLOSE_WIDTH) * scale, item.centerY() + 19f * scale);
    }

    /** Keep the focused row visible without moving the viewport on each tap. */
    private int pickerStart() {
        int visibleCount = pickerVisibleCount();
        pickerOffset = Math.max(0, Math.min(pickerOffset, windows.size() - visibleCount));
        if (!pointerActive) {
            if (pickerIndex < pickerOffset) pickerOffset = pickerIndex;
            if (pickerIndex >= pickerOffset + visibleCount) pickerOffset = pickerIndex - visibleCount + 1;
        }
        return Math.max(0, pickerOffset);
    }

    /** The open Position menu's row value, which the menu sits above (or below); null if that row isn't shown. */
    private RectF positionAnchor(RectF shade, float scale) {
        int row = positionMenuWindow - pickerStart();
        if (positionMenuWindow < 0 || positionMenuWindow >= windows.size() || row < 0 || row >= pickerVisibleCount())
            return null;
        return listPositionRect(targetPickerRow(shade, row, scale), scale);
    }

    /** The Position dropdown's width and the room inside it above the first row and below the last. */
    private static final float POSITION_MENU_WIDTH = 326f, POSITION_MENU_PAD = 6f;
    /** The dropdown's navy glass: the App windows card's own colours (PICKER_TOP/BOTTOM) one step lighter, as the rows are. */
    private static final int POSITION_MENU_TOP = Color.rgb(40, 53, 84), POSITION_MENU_BOTTOM = Color.rgb(29, 38, 61);

    /** Each Position dropdown row's height: its name and short line, plus Bottom center's amber line. */
    private float[] positionMenuHeights(float scale) {
        float[] heights = new float[WindowPositionRules.ORDER.length];
        for (int i = 0; i < heights.length; i++) {
            int rule = WindowPositionRules.ORDER[i];
            heights[i] = (rule == WindowPositionRules.BOTTOM_CENTER ? 76f : 58f) * scale;
        }
        return heights;
    }

    /**
     * The Position dropdown, attached to its Position box like any dropdown: right edges lined up, just below the box,
     * or just above it when there's no room below in the card.
     */
    private RectF positionMenuRect(RectF shade, RectF anchor, float cardTop, float scale) {
        float width = POSITION_MENU_WIDTH * scale;
        float height = 2f * POSITION_MENU_PAD * scale;
        for (float h : positionMenuHeights(scale)) height += h;
        float minTop = cardTop + 16f * scale;
        float maxBottom = cardTop + (pageCardHeight() - 16f) * scale;  // the card as tall as it is now
        float left = Math.max(shade.left + 16f * scale, anchor.right - width);
        // 8 units off the box: room for the pointer that ties the menu to it.
        float menuTop = anchor.bottom + 8f * scale;
        if (menuTop + height > maxBottom) {
            menuTop = anchor.top - 8f * scale - height;
            if (menuTop < minTop) menuTop = Math.max(minTop, maxBottom - height);
        }
        return new RectF(left, menuTop, left + width, menuTop + height);
    }

    private RectF positionMenuItem(RectF menu, int item, float scale) {
        float[] heights = positionMenuHeights(scale);
        float itemTop = menu.top + POSITION_MENU_PAD * scale;
        for (int i = 0; i < item; i++) itemTop += heights[i];
        return new RectF(menu.left + POSITION_MENU_PAD * scale, itemTop, menu.right - POSITION_MENU_PAD * scale,
                itemTop + heights[item]);
    }

    // Closing a window is a caution action, but a quiet one: gray glass at rest so the
    // window names lead, amber like the previous-window prompt's Close window only on the
    // button that is hovered or focused.
    private static final int CLOSE_FILL_ACTIVE = Color.rgb(58, 51, 40);
    private static final int CLOSE_BORDER_ACTIVE = Color.rgb(224, 185, 101);
    private static final int CLOSE_TEXT = Color.rgb(200, 204, 210);
    private static final int CLOSE_TEXT_ACTIVE = Color.rgb(232, 199, 126);
    // The bundled atlas draws ink a little above its baseline; these baselines put the ink's
    // middle on the button's (and the row's) middle, like the drawn X.
    private static final float CLOSE_LABEL_BASELINE = 7.5f;
    private static final float PICKER_NAME_BASELINE = 9f;

    /** A row's close X: gray glass at rest, amber when hovered or focused, dim while a close is running. */
    private void drawListClose(Canvas canvas, Paint paint, RectF close, boolean active, boolean closing,
            boolean available, float scale) {
        float radius = 10f * scale;
        if (active) {
            fillRound(canvas, paint, close, CLOSE_FILL_ACTIVE, radius);
            strokeRound(canvas, paint, close, CLOSE_BORDER_ACTIVE, radius, (pointerActive ? 1.5f : 2f) * scale);
        } else {
            glassTile(canvas, paint, close, radius, Color.argb(14, 255, 255, 255), scale);
        }
        float arm = 7f * scale;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.2f * scale);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(closing || !available ? DISABLED_TEXT : active ? CLOSE_TEXT_ACTIVE : CLOSE_TEXT);
        canvas.drawLine(close.centerX() - arm, close.centerY() - arm, close.centerX() + arm, close.centerY() + arm, paint);
        canvas.drawLine(close.centerX() + arm, close.centerY() - arm, close.centerX() - arm, close.centerY() + arm, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
    }

    /**
     * A row's shape dropdown: the shape's icon and a cyan chevron. Green while it shows the window's shape now, blue while
     * another shape waits for Apply (or its menu is open). A window whose shape can't change keeps the green icon,
     * without a chevron.
     */
    private void drawShapePill(Canvas canvas, Paint paint, RectF button, WindowTarget target, boolean open,
            boolean active, float scale) {
        float radius = 10f * scale;
        int now = target.layout(), picked = pendingShape(target);
        boolean pending = picked >= 0 && picked != now;
        boolean changeable = shapeChangeable(target);
        if (open || pending) {
            fillRound(canvas, paint, button, Color.argb(60, 102, 166, 255), radius);
            strokeRound(canvas, paint, button, PENDING, radius, 1.5f * scale);
        } else {
            fillRound(canvas, paint, button, active && pointerActive && changeable ? Color.argb(80, 78, 205, 139)
                    : Color.argb(46, 78, 205, 139), radius);
            strokeRound(canvas, paint, button, SUCCESS, radius, 1.5f * scale);
        }
        if (active && !pointerActive) strokeRound(canvas, paint, button, BLUE_BRIGHT, radius, 2.5f * scale);
        int layout = pending ? picked : now;
        drawShapeIcon(canvas, paint, layout, changeable ? button.left + 22f * scale : button.centerX(), button.centerY(),
                LIST_SHAPE_ICON, pending ? PENDING : SUCCESS, scale);
        if (changeable) drawChevron(canvas, paint, button.right - 16f * scale, button.centerY(), open,
                open || pending ? PENDING : LINK, scale);
    }

    /** The App Drawer's window icon for a shape (an outline of its proportions if the icon is missing). */
    private void drawShapeIcon(Canvas canvas, Paint paint, int layout, float cx, float cy, float units, int ink,
            float scale) {
        android.graphics.drawable.Drawable icon = shapeIcon(layout);
        if (icon != null) {
            int size = Math.round(units * scale);
            int x = Math.round(cx - size / 2f), y = Math.round(cy - size / 2f);
            icon.setBounds(x, y, x + size, y + size);
            icon.setTint(ink);
            icon.draw(canvas);
            return;
        }
        float w = layout == LAYOUT_PORTRAIT ? 11f : layout == LAYOUT_LANDSCAPE ? 18f : layout == LAYOUT_WIDE ? 25f : 34f;
        float h = layout == LAYOUT_PORTRAIT ? 18f : layout == LAYOUT_LANDSCAPE ? 12f : layout == LAYOUT_WIDE ? 10f : 8f;
        RectF glyph = new RectF(cx - w / 2f * scale, cy - h / 2f * scale, cx + w / 2f * scale, cy + h / 2f * scale);
        strokeRound(canvas, paint, glyph, ink, 2f * scale, 2f * scale);
    }

    /**
     * The AI 3D button: "3D" over "AI", and at their left a dot centred between the two lines. Green with a green dot
     * when INAIR reports AI 3D on, plain with a gray ring when off, a blue ring while checking or changing, "?" when INAIR
     * didn't answer; blue (filled for on, outlined for off) while a change waits for Apply; dimmed without a dot for an app AI 3D doesn't work for. Big is the Window tab's.
     */
    private void drawAi3dButton(Canvas canvas, Paint paint, RectF button, WindowTarget target, boolean big,
            boolean active, float scale) {
        boolean supported = ai3dSupported(target);
        int state = shownAi3d(target);
        boolean waits = supported && ai3dWaits(target);
        boolean on = supported && state == Ai3dReadPolicy.ON;
        float radius = (big ? 16f : 10f) * scale;
        if (waits) {
            // A change waiting for Apply: blue, filled when it turns AI 3D on, outlined when it turns it off.
            fillRound(canvas, paint, button, active && pointerActive ? Color.argb(90, 102, 166, 255)
                    : on ? Color.argb(60, 102, 166, 255) : Color.argb(22, 102, 166, 255), radius);
            strokeRound(canvas, paint, button, PENDING, radius, 1.5f * scale);
        } else if (big) {
            if (!on) glassTile(canvas, paint, button, radius, supported ? G_ROW : Color.argb(6, 255, 255, 255), scale);
            polishChoice(canvas, paint, button, on, false, supported, active, pointerActive, scale);
        } else if (on) {
            fillRound(canvas, paint, button, active && pointerActive ? Color.argb(80, 78, 205, 139)
                    : Color.argb(46, 78, 205, 139), radius);
            strokeRound(canvas, paint, button, SUCCESS, radius, 1.5f * scale);
        } else if (active && pointerActive && supported) {
            fillRound(canvas, paint, button, H_FILL, radius);
            strokeRound(canvas, paint, button, H_EDGE, radius, 1.5f * scale);
        } else {
            glassTile(canvas, paint, button, radius, Color.argb(supported ? 14 : 6, 255, 255, 255), scale);
        }
        if (!big && active && !pointerActive) strokeRound(canvas, paint, button, BLUE_BRIGHT, radius, 2.5f * scale);
        float top = big ? 18f : 12.5f, bottom = big ? 15f : 11f;
        int ink = !supported ? Color.argb(110, 176, 185, 197) : on ? TEXT : P_CHOICE_TEXT;
        float textX = supported ? button.left + (big ? 41f : 28f) * scale : button.centerX();
        drawText(canvas, paint, "3D", textX, button.centerY() - (big ? 3f : 2f) * scale, top * scale, ink,
                Paint.Align.CENTER, true);
        drawText(canvas, paint, "AI", textX, button.centerY() + (big ? 16f : 11.5f) * scale, bottom * scale, ink,
                Paint.Align.CENTER, true);
        if (!supported) return;
        float dotX = button.left + (big ? 18f : 12f) * scale, dotY = button.centerY();
        float dot = (big ? 5f : 4f) * scale;
        paint.setStyle(Paint.Style.FILL);
        if (on) {
            paint.setColor(waits ? Color.argb(70, 102, 166, 255) : Color.argb(70, 78, 205, 139));
            canvas.drawCircle(dotX, dotY, dot * 1.75f, paint);
            paint.setColor(waits ? PENDING : SUCCESS);
            canvas.drawCircle(dotX, dotY, dot, paint);
        } else if (state == Ai3dReadPolicy.OFF || state == AI3D_CHECKING) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.5f * scale);
            paint.setColor(state == AI3D_CHECKING || waits ? (waits ? PENDING : BLUE_BRIGHT) : Color.rgb(132, 140, 152));
            canvas.drawCircle(dotX, dotY, dot, paint);
            paint.setStyle(Paint.Style.FILL);
        } else {
            drawText(canvas, paint, "?", dotX, dotY + (big ? 5.5f : 4.5f) * scale, (big ? 15f : 13f) * scale, SECONDARY,
                    Paint.Align.CENTER, true);
        }
    }

    /** The shape menu under (or over) the dropdown that opened it, right edges lined up, inside the card. */
    private RectF shapeMenuRect(RectF anchor, int count, float width, float cardTop, float scale) {
        float height = (count * SHAPE_MENU_ROW + 12f) * scale;
        float minTop = cardTop + 16f * scale;
        float maxBottom = cardTop + (pageCardHeight() - 16f) * scale;  // the card as tall as it is now
        float menuTop = anchor.bottom + 8f * scale;
        if (menuTop + height > maxBottom) {
            menuTop = anchor.top - 8f * scale - height;
            if (menuTop < minTop) menuTop = Math.max(minTop, maxBottom - height);
        }
        return new RectF(anchor.right - width * scale, menuTop, anchor.right, menuTop + height);
    }

    private static final float SHAPE_MENU_ROW = 52f, LIST_SHAPE_MENU_WIDTH = 250f, WINDOW_SHAPE_MENU_WIDTH = 360f;

    private RectF shapeMenuItem(RectF menu, int item, float scale) {
        float top = menu.top + (6f + item * SHAPE_MENU_ROW) * scale;
        return new RectF(menu.left + 6f * scale, top, menu.right - 6f * scale, top + SHAPE_MENU_ROW * scale);
    }

    /**
     * The shape menu: one row per shape the window offers, its icon, name and size; the shape now checked green with
     * "Now", a picked one checked blue with "To apply", one the window can't take dimmed.
     */
    private void drawShapeMenu(Canvas canvas, Paint paint, RectF menu, RectF anchor, WindowTarget target, int now,
            int picked, int focusItem, int hoverItem, float scale) {
        drawMenuGlass(canvas, paint, menu, anchor, scale);
        int[] layouts = shapeChoices(target);
        for (int i = 0; i < layouts.length; i++) {
            int layout = layouts[i];
            RectF item = shapeMenuItem(menu, i, scale);
            if (i > 0) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.argb(26, 255, 255, 255));
                canvas.drawRect(item.left + 8f * scale, item.top, item.right - 8f * scale, item.top + Math.max(1f, scale),
                        paint);
            }
            boolean active = pointerActive ? hoverItem == i : focusItem == i;
            RectF face = new RectF(item.left, item.top + 2f * scale, item.right, item.bottom - 2f * scale);
            if (active && pointerActive) {
                fillRound(canvas, paint, face, H_FILL, 8f * scale);
                strokeRound(canvas, paint, face, H_EDGE, 8f * scale, 1.5f * scale);
            } else if (active) {
                fillRound(canvas, paint, face, G_FOCUS_FILL, 8f * scale);
                strokeRound(canvas, paint, face, BLUE_BRIGHT, 8f * scale, 2.5f * scale);
            }
            boolean supported = layout == now || supportsWindowLayout(target, layout);
            boolean isPicked = layout == picked && picked != now;
            int ink = !supported ? DISABLED_TEXT : layout == now ? SUCCESS : isPicked ? PENDING : SECONDARY;
            drawShapeIcon(canvas, paint, layout, item.left + 25f * scale, item.centerY(), LIST_SHAPE_ICON, ink, scale);
            int[] size = shapeSize(layout);
            float tx = item.left + 50f * scale, right = item.right - 12f * scale;
            drawText(canvas, paint, windowLayoutName(target, layout), tx, item.top + 23f * scale, 15.5f * scale,
                    supported ? TEXT : DISABLED_TEXT, Paint.Align.LEFT, true);
            String note = streamRowNote(target, layout);
            drawText(canvas, paint, note != null ? note : size[0] + " x " + size[1], tx, item.top + 42f * scale,
                    13f * scale, supported ? SECONDARY : DISABLED_TEXT, Paint.Align.LEFT, false);
            if (layout == now || isPicked) {
                int mark = layout == now ? SUCCESS : PENDING;
                drawCheck(canvas, paint, right - 8f * scale, item.centerY(), mark, scale);
                drawText(canvas, paint, layout == now ? "Now" : "To apply", right - 24f * scale,
                        item.centerY() + 5f * scale, 13f * scale, mark, Paint.Align.RIGHT, false);
            }
        }
    }

    /** A shape's window size in INAIR (its menu line). */
    private static int[] shapeSize(int layout) {
        return layout == LAYOUT_PORTRAIT ? new int[]{810, 1080} : layout == LAYOUT_LANDSCAPE ? new int[]{1440, 1080}
                : layout == LAYOUT_WIDE ? new int[]{1920, 1080} : new int[]{3840, 1080};
    }
    /**
     * A row's Position value: a choice waiting for Apply in blue, else its last known position in gray, "Set position"
     * (dimmer) when none is known; Top center in green when INAIR reports the window pinned now.
     */
    private void drawListPosition(Canvas canvas, Paint paint, RectF pos, WindowTarget target, boolean open,
            boolean active, float scale) {
        float radius = 10f * scale;
        int waiting = pendingPosition(target);
        if (open || waiting >= 0 && !active) {
            fillRound(canvas, paint, pos, Color.argb(60, 102, 166, 255), radius);
            strokeRound(canvas, paint, pos, PENDING, radius, 1.5f * scale);
        } else if (active && pointerActive) {
            fillRound(canvas, paint, pos, H_FILL, radius);
            strokeRound(canvas, paint, pos, H_EDGE, radius, 1.5f * scale);
        } else if (active) {
            fillRound(canvas, paint, pos, G_FOCUS_FILL, radius);
            strokeRound(canvas, paint, pos, BLUE_BRIGHT, radius, 2.5f * scale);
        } else {
            glassTile(canvas, paint, pos, radius, Color.argb(14, 255, 255, 255), scale);
        }
        boolean moving = movingWindow && movingTarget == target;
        boolean now = !moving && waiting < 0 && pinnedNow(target);
        int rule = waiting >= 0 ? waiting : now ? WindowPositionRules.TOP_CENTER : listPosition(target);
        boolean known = WindowPositionRules.validRule(rule);
        String value = moving ? "Moving..." : known ? WindowPositionRules.label(rule) : "Set position";
        float size = POSITION_TEXT * scale;
        drawText(canvas, paint, fitLabel(value, pos.width() - 46f * scale, size), pos.left + 14f * scale,
                pos.centerY() + 5.6f * scale, size, moving ? WARNING : waiting >= 0 ? PENDING : now ? SUCCESS
                        : known ? SECONDARY : LIST_PLACEHOLDER,
                Paint.Align.LEFT, true);
        drawChevron(canvas, paint, pos.right - 18f * scale, pos.centerY(), open,
                open || waiting >= 0 ? PENDING : LINK, scale);
    }

    /** An app name on one line, or two (smaller) when long; "..." only past two lines. */
    private void drawRowName(Canvas canvas, Paint paint, String label, float x, float centerY, float width,
            float scale) {
        String name = label == null ? "" : label.trim();
        if (measureTextWidth(name, 17f * scale, true) <= width) {
            drawText(canvas, paint, name, x, centerY + PICKER_NAME_BASELINE * scale, 17f * scale, TEXT,
                    Paint.Align.LEFT, true);
            return;
        }
        float size = 15f * scale;
        String[] words = name.split("\\s+");
        StringBuilder first = new StringBuilder();
        int i = 0;
        while (i < words.length) {
            String next = first.length() == 0 ? words[i] : first + " " + words[i];
            if (first.length() > 0 && measureTextWidth(next, size, true) > width) break;
            first.setLength(0);
            first.append(next);
            i++;
        }
        StringBuilder rest = new StringBuilder();
        for (int j = i; j < words.length; j++) rest.append(j == i ? "" : " ").append(words[j]);
        drawText(canvas, paint, fitLabel(first.toString(), width, size), x, centerY - 2f * scale, size, TEXT,
                Paint.Align.LEFT, true);
        if (rest.length() > 0) drawText(canvas, paint, fitLabel(rest.toString(), width, size), x,
                centerY + 17f * scale, size, TEXT, Paint.Align.LEFT, true);
    }

    /** A label cut with "..." to fit a width in the popup's font (bold). */
    private String fitLabel(String label, float width, float size) {
        String value = label == null ? "" : label;
        if (measureTextWidth(value, size, true) <= width) return value;
        while (value.length() > 1 && measureTextWidth(value + "...", size, true) > width)
            value = value.substring(0, value.length() - 1);
        return value.trim() + "...";
    }

    /** The first label that fits a width (bold), else the last one. */
    private String fitFirst(String[] labels, float width, float size) {
        for (String label : labels) if (measureTextWidth(label, size, true) <= width) return label;
        return labels[labels.length - 1];
    }

    /**
     * The Position dropdown, opened from a row's Position box: one row per choice (Top center, Bottom center, Center &
     * recenter view) with its name and one short line, faint lines between rows, and the box's current value checked
     * (green with "Now" when INAIR reports the window pinned at the top center now, grey for the last position Toolkit
     * set). The full descriptions are in Automations and the action list.
     */
    /**
     * What ties the dropdown to the box that opened it (another row's box can sit right next to it): the open box's
     * blue on the menu's edge, and a small pointer from that edge to the box, at the box's chevron.
     */
    private void drawPositionMenuTie(Canvas canvas, Paint paint, RectF menu, RectF anchor, float radius, float scale) {
        boolean below = menu.top >= anchor.bottom;
        float x = anchor.right - 18f * scale, half = 8f * scale, tip = 7f * scale, line = 1.5f * scale;
        float edge = below ? menu.top : menu.bottom, apex = below ? edge - tip : edge + tip;
        int fill = below ? POSITION_MENU_TOP : POSITION_MENU_BOTTOM;
        android.graphics.Path pointer = new android.graphics.Path();
        pointer.moveTo(x - half, edge);
        pointer.lineTo(x, apex);
        pointer.lineTo(x + half, edge);
        pointer.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(fill);
        canvas.drawPath(pointer, paint);
        strokeRound(canvas, paint, menu, PENDING, radius, line);
        // The edge opens into the pointer, whose two sides carry the blue on to the box.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(fill);
        canvas.drawRect(x - half + line, edge - line, x + half - line, edge + line, paint);
        pointer.reset();
        pointer.moveTo(x - half, edge);
        pointer.lineTo(x, apex);
        pointer.lineTo(x + half, edge);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(line);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(PENDING);
        canvas.drawPath(pointer, paint);
        paint.setStrokeJoin(Paint.Join.MITER);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawPositionMenu(Canvas canvas, Paint paint, RectF shade, RectF anchor, float top, float scale) {
        RectF menu = positionMenuRect(shade, anchor, top, scale);
        drawMenuGlass(canvas, paint, menu, anchor, scale);
        WindowTarget target = windows.get(positionMenuWindow);
        boolean now = pinnedNow(target);
        int known = now ? WindowPositionRules.TOP_CENTER : listPosition(target);
        drawPositionMenuItems(canvas, paint, menu, now, known, pendingPosition(target), scale);
    }

    /**
     * A dropdown's menu: it floats over the card (a soft shadow under it) in the card's own navy glass, one step lighter
     * like the rows, with the card's blue glow and glass edge, tied to the box that opened it.
     */
    private void drawMenuGlass(Canvas canvas, Paint paint, RectF menu, RectF anchor, float scale) {
        float radius = 12f * scale;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.argb(120, 0, 0, 0));
        paint.setMaskFilter(new android.graphics.BlurMaskFilter(12f * scale, android.graphics.BlurMaskFilter.Blur.NORMAL));
        canvas.drawRoundRect(menu.left, menu.top + 6f * scale, menu.right, menu.bottom + 6f * scale, radius, radius, paint);
        paint.setMaskFilter(null);
        paint.setColor(Color.WHITE);
        paint.setDither(true);
        paint.setShader(new LinearGradient(0f, menu.top, 0f, menu.bottom, POSITION_MENU_TOP, POSITION_MENU_BOTTOM,
                Shader.TileMode.CLAMP));
        canvas.drawRoundRect(menu, radius, radius, paint);
        paint.setShader(new android.graphics.RadialGradient(menu.left + menu.width() * .25f, menu.top, menu.width() * .9f,
                Color.argb(40, 132, 170, 255), Color.argb(0, 132, 170, 255), Shader.TileMode.CLAMP));
        canvas.drawRoundRect(menu, radius, radius, paint);
        paint.setShader(null);
        paint.setDither(false);
        glassEdge(canvas, paint, menu, radius, scale);
        drawPositionMenuTie(canvas, paint, menu, anchor, radius, scale);
    }

    /** A choice waiting for Apply is checked blue with "To apply"; otherwise the known one green ("Now") or gray. */
    private void drawPositionMenuItems(Canvas canvas, Paint paint, RectF menu, boolean now, int known, int waiting,
            float scale) {
        for (int i = 0; i < WindowPositionRules.ORDER.length; i++) {
            int rule = WindowPositionRules.ORDER[i];
            RectF item = positionMenuItem(menu, i, scale);
            if (i > 0) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.argb(26, 255, 255, 255));
                canvas.drawRect(item.left + 8f * scale, item.top, item.right - 8f * scale, item.top + Math.max(1f, scale),
                        paint);
            }
            boolean active = pointerActive ? pointerHoverPositionItem == i : positionMenuFocus == i;
            RectF face = new RectF(item.left, item.top + 2f * scale, item.right, item.bottom - 2f * scale);
            if (active && pointerActive) {
                fillRound(canvas, paint, face, H_FILL, 8f * scale);
                strokeRound(canvas, paint, face, H_EDGE, 8f * scale, 1.5f * scale);
            } else if (active) {
                fillRound(canvas, paint, face, G_FOCUS_FILL, 8f * scale);
                strokeRound(canvas, paint, face, BLUE_BRIGHT, 8f * scale, 2.5f * scale);
            }
            float tx = item.left + 12f * scale, right = item.right - 12f * scale;
            float markWidth = 0f;
            if (rule == waiting) {
                drawCheck(canvas, paint, right - 8f * scale, item.top + 19f * scale, PENDING, scale);
                markWidth = 24f * scale;
                drawText(canvas, paint, "To apply", right - markWidth, item.top + 24f * scale, 13f * scale, PENDING,
                        Paint.Align.RIGHT, false);
                markWidth += measureTextWidth("To apply", 13f * scale, false) + 4f * scale;
            } else if (rule == known && waiting < 0) {
                int markColor = now ? SUCCESS : SECONDARY;
                drawCheck(canvas, paint, right - 8f * scale, item.top + 19f * scale, markColor, scale);
                markWidth = 24f * scale;
                if (now) {
                    drawText(canvas, paint, "Now", right - markWidth, item.top + 24f * scale, 13f * scale, SUCCESS,
                            Paint.Align.RIGHT, false);
                    markWidth += measureTextWidth("Now", 13f * scale, false) + 4f * scale;
                }
            }
            drawText(canvas, paint, fitLabel(WindowPositionRules.label(rule), right - markWidth - tx, 15.5f * scale),
                    tx, item.top + 24f * scale, 15.5f * scale, TEXT, Paint.Align.LEFT, true);
            String line = WindowPositionRules.menuLine(WindowPositionRules.THIS_WINDOW, rule,
                    now && rule == WindowPositionRules.CENTER);
            if (line != null) drawText(canvas, paint, line, tx, item.top + 45f * scale, 13f * scale, SECONDARY,
                    Paint.Align.LEFT, false);
            if (rule == WindowPositionRules.BOTTOM_CENTER) {
                drawText(canvas, paint, WindowPositionRules.MENU_WARNING_BOTTOM, tx, item.top + 63f * scale,
                        13f * scale, WARNING, Paint.Align.LEFT, false);
            }
        }
    }

    /**
     * The App windows list, opened by "App windows ›" beside Target window. One list: each row has the app's name (tap:
     * it becomes the Target window), its AI 3D, shape and position (green now, blue picked; Apply under the rows applies
     * the picked ones) and its close X.
     */
    private void drawTargetPicker(Canvas canvas, Paint paint, float left,
            float cardWidth, float top, float cardHeight, float scale) {
        keepPickerBarFocusValid();
        RectF shade = targetPickerShade(left, cardWidth, top, scale);
        // The page below the D-pad row is dimmed with the panel's own navy (a tap there closes the list),
        // and the list is a navy glass card like the popup, sized to its rows; no flat gray sheet.
        RectF card = new RectF(left, top, left + cardWidth, top + cardHeight);
        canvas.save();
        android.graphics.Path clip = new android.graphics.Path();
        clip.addRoundRect(card, 32f * scale, 32f * scale, android.graphics.Path.Direction.CW);
        canvas.clipPath(clip);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(PICKER_SCRIM);
        canvas.drawRect(card.left, top + (PopupControlLayout.DPAD_BOTTOM + 4f) * scale, card.right, card.bottom, paint);
        canvas.restore();
        paint.setColor(Color.WHITE);
        paint.setDither(true);
        paint.setShader(new LinearGradient(0f, shade.top, 0f, shade.bottom, PICKER_TOP, PICKER_BOTTOM,
                Shader.TileMode.CLAMP));
        canvas.drawRoundRect(shade, 20f * scale, 20f * scale, paint);
        // The band's light, once more: a soft blue glow from the top left of the list card.
        paint.setShader(new android.graphics.RadialGradient(shade.left + shade.width() * .25f, shade.top,
                shade.width() * .8f, Color.argb(34, 132, 170, 255), Color.argb(0, 132, 170, 255),
                Shader.TileMode.CLAMP));
        canvas.drawRoundRect(shade, 20f * scale, 20f * scale, paint);
        paint.setShader(null);
        paint.setDither(false);
        glassEdge(canvas, paint, shade, 20f * scale, scale);
        drawText(canvas, paint, "App windows", shade.left + 22f * scale,
                shade.top + 42f * scale, 22f * scale, TEXT, Paint.Align.LEFT, true);
        RectF xBox = targetPickerCloseX(shade, scale);
        float arm = 8f * scale;
        if (pointerHoverPickerX && pointerActive) fillRound(canvas, paint, xBox, H_FILL, 14f * scale);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.4f * scale);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(pointerHoverPickerX && pointerActive ? TEXT : SECONDARY);
        canvas.drawLine(xBox.centerX() - arm, xBox.centerY() - arm, xBox.centerX() + arm, xBox.centerY() + arm, paint);
        canvas.drawLine(xBox.centerX() + arm, xBox.centerY() - arm, xBox.centerX() - arm, xBox.centerY() + arm, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);

        boolean temporary = pickerNotice != null || selectionArmed;
        int closable = closeAllCount();
        String hint = pickerHint(closable);
        float hintSize = 16f * scale;
        float hintRoom = shade.width() - 44f * scale;
        float hintWidth = measureTextWidth(hint, hintSize, false);
        if (hintWidth > hintRoom) hintSize = Math.max(13f * scale, hintSize * hintRoom / hintWidth);
        drawText(canvas, paint, hint, shade.left + 22f * scale, shade.top + LIST_HINT * scale,
                hintSize, temporary ? WARNING : SECONDARY, Paint.Align.LEFT, false);
        // What the colours mean, once: green = how a window is now, blue = picked (Apply), gray = last known position
        // (only in Multi-window, where rows have a Position box; Single-window rows have no colours to explain).
        boolean multi = isMultiWindowMode();
        float ly = shade.top + LIST_LEGEND * scale, lx = shade.left + 22f * scale;
        String[] keys = {"Now", "To apply", "Last known position"};
        int[] keyColors = {SUCCESS, PENDING, SECONDARY};
        for (int k = 0; multi && k < keys.length; k++) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(keyColors[k]);
            canvas.drawCircle(lx + 4f * scale, ly - 5f * scale, 4f * scale, paint);
            drawText(canvas, paint, keys[k], lx + 14f * scale, ly, 14f * scale, keyColors[k], Paint.Align.LEFT, false);
            lx += 14f * scale + measureTextWidth(keys[k], 14f * scale, false) + 22f * scale;
        }

        int visibleCount = pickerVisibleCount(), start = pickerStart();
        boolean rowFocusShown = !pointerActive && positionMenuWindow < 0 && shapeMenuWindow < 0 && !closeAllFocused
                && !applyShapesFocused;
        for (int row = 0; row < visibleCount; row++) {
            int index = start + row;
            WindowTarget target = windows.get(index);
            RectF item = targetPickerRow(shade, row, scale);
            glassTile(canvas, paint, item, 16f * scale, G_ROW, scale);
            boolean rowFocused = rowFocusShown && index == pickerIndex;
            boolean nameActive = pointerActive ? index == pointerHoverPickerIndex
                    : rowFocused && !pickerCloseFocused && pickerColumn == LIST_NAME;
            RectF closeBox = targetPickerClose(item, scale);
            boolean inFront = !multi && frontTaskId >= 0 && target.taskId == frontTaskId;
            float frontWidth = inFront ? measureTextWidth("In front", 13f * scale, false) : 0f;
            // Single-window has only the name and the X: the name takes the room, less the "In front" label.
            float nameRight = multi ? listNameRight(item, scale)
                    : closeBox.left - 4f * scale - (inFront ? frontWidth + 10f * scale : 0f);
            if (inFront) {
                drawText(canvas, paint, "In front", closeBox.left - 8f * scale, item.centerY() + 5f * scale,
                        13f * scale, SUCCESS, Paint.Align.RIGHT, false);
            }
            if (nameActive) {
                polishItem(canvas, paint, new RectF(item.left + 4f * scale, item.top + 4f * scale,
                        nameRight - 4f * scale, item.bottom - 4f * scale), 12f * scale, true, G_ROW, scale);
            }
            // The app's icon left of its name, as in the Target window box (the smaller icon).
            drawWindowIcon(canvas, paint, target, isToolkit(target) ? null : pickerIcon(target.packageName),
                    item.left + 30f * scale, item.centerY(), scale);
            drawRowName(canvas, paint, target.label, item.left + 58f * scale, item.centerY(),
                    nameRight - 8f * scale - (item.left + 58f * scale), scale);
            if (multi && ai3dShown()) {
                boolean active = pointerActive ? pointerHoverPickerAi3d == index
                        : rowFocused && !pickerCloseFocused && pickerColumn == LIST_AI3D;
                drawAi3dButton(canvas, paint, listAi3dRect(item, scale), target, false, active, scale);
            }
            if (multi) {
                boolean shapeOpen = shapeMenuWindow == index;
                boolean shapeActive = !shapeOpen && (pointerActive ? pointerHoverPickerShape == index
                        : rowFocused && !pickerCloseFocused && pickerColumn == LIST_SHAPE);
                drawShapePill(canvas, paint, listShapeRect(item, scale), target, shapeOpen, shapeActive, scale);
            }
            if (multi) {
                boolean open = positionMenuWindow == index;
                boolean positionActive = !open && (pointerActive ? pointerHoverPickerPosition == index
                        : rowFocused && !pickerCloseFocused && pickerColumn == LIST_POSITION);
                drawListPosition(canvas, paint, listPositionRect(item, scale), target, open, positionActive, scale);
            }
            boolean closeActive = !closingWindow && (pointerActive ? index == pointerHoverPickerClose
                    : rowFocused && pickerCloseFocused);
            drawListClose(canvas, paint, targetPickerClose(item, scale), closeActive,
                    (closingWindow && closingTarget == target) || (closingAll && !isToolkit(target)),
                    !closingWindow, scale);
        }
        if (!multi && windows.size() > visibleCount) {
            // A slim scroll thumb in the gap between the rows and the card's right edge, along the visible rows.
            RectF firstRow = targetPickerRow(shade, 0, scale), lastRow = targetPickerRow(shade, visibleCount - 1, scale);
            float railX = (firstRow.right + shade.right) / 2f, railHalf = 2.5f * scale;
            RectF rail = new RectF(railX - railHalf, firstRow.top, railX + railHalf, lastRow.bottom);
            fillRound(canvas, paint, rail, Color.argb(30, 255, 255, 255), railHalf);
            float thumbHeight = Math.max(rail.height() * visibleCount / windows.size(), 16f * scale);
            float thumbTop = rail.top + (rail.height() - thumbHeight) * start / (windows.size() - visibleCount);
            fillRound(canvas, paint, new RectF(rail.left, thumbTop, rail.right, thumbTop + thumbHeight), SECONDARY,
                    railHalf);
        }
        if (closeAllShown()) {
            boolean active = !closingWindow && (pointerActive ? pointerHoverCloseAll : closeAllFocused);
            drawCloseAll(canvas, paint, targetPickerCloseAll(shade, scale), active, closable, scale);
        }
        if (applyShown()) {
            drawApplyShapes(canvas, paint, targetPickerApply(shade, scale),
                    pointerActive ? pointerHoverApply : applyShapesFocused, scale);
        }
        if (positionMenuWindow >= 0) {
            RectF anchor = positionAnchor(shade, scale);
            if (anchor != null) drawPositionMenu(canvas, paint, shade, anchor, top, scale);
        }
        if (shapeMenuWindow >= 0) {
            RectF anchor = shapeAnchor(shade, scale);
            if (anchor != null) {
                WindowTarget target = windows.get(shapeMenuWindow);
                drawShapeMenu(canvas, paint, shapeMenuRect(anchor, shapeChoices(target).length, LIST_SHAPE_MENU_WIDTH, top,
                        scale), anchor, target, target.layout(), pendingShape(target), shapeMenuFocus,
                        pointerHoverShapeItem, scale);
            }
        }
    }

    /** The open shape menu's row dropdown, which the menu hangs from; null if that row isn't shown. */
    private RectF shapeAnchor(RectF shade, float scale) {
        int row = shapeMenuWindow - pickerStart();
        if (shapeMenuWindow < 0 || shapeMenuWindow >= windows.size() || row < 0 || row >= pickerVisibleCount())
            return null;
        return listShapeRect(targetPickerRow(shade, row, scale), scale);
    }

    /**
     * One hint line (no commas: the popup font draws them raised): notices and "Tap center again" replace it. 
     *: while a shape waits, it says why shapes need Apply and positions don't.
     */
    private String pickerHint(int closable) {
        if (pickerNotice != null) return pickerNotice;
        if (selectionArmed) {
            return closeAllFocused ? "Tap center again to close " + closable + " windows"
                    : pickerCloseFocused ? "Tap center again to close" : "Tap center again for OK";
        }
        if (!isMultiWindowMode()) return dpadNavigationEnabled
                ? "Choose a window. Press right for Close." : "Tap a name to select the target window.";
        if (pendingChangeCount() > 0 && !applyingShapes) return PICKER_SHAPES_HINT;
        if (ai3dShown() && !applyingShapes) {
            for (WindowTarget window : windows)
                if (ai3dState(window) == Ai3dReadPolicy.ON) return Ai3dRules.DEPTH_SHORT;
        }
        return dpadNavigationEnabled ? "Up or down for a window - left or right along it - double-tap center"
                : "Tap a name to pick it for the Window tab. Or set each window here";
    }

    static final String PICKER_SHAPES_HINT = "Changes wait for Apply. A new shape reopens the app";

    /** "Apply" in the panel's blue; shown only while a change waits ("Applying..." while they are sent). */
    private void drawApplyShapes(Canvas canvas, Paint paint, RectF button, boolean active, float scale) {
        int count = pendingChangeCount();
        boolean enabled = count > 0 && !applyingShapes;
        float radius = 14f * scale;
        if (enabled) {
            fillRound(canvas, paint, button, active && pointerActive ? APPLY_HOVER : BLUE, radius);
            if (active) strokeRound(canvas, paint, button, pointerActive ? H_EDGE : Color.WHITE, radius,
                    (pointerActive ? 1.5f : 2.5f) * scale);
        } else {
            glassTile(canvas, paint, button, radius, Color.argb(12, 255, 255, 255), scale);
            if (active) strokeRound(canvas, paint, button, pointerActive ? H_EDGE : BLUE_BRIGHT, radius,
                    (pointerActive ? 1.5f : 2.5f) * scale);
        }
        String label = applyingShapes ? "Applying..." : "Apply";
        drawText(canvas, paint, label, button.centerX(), button.centerY() + CLOSE_LABEL_BASELINE * scale,
                17f * scale, enabled ? TEXT : DISABLED_TEXT, Paint.Align.CENTER, true);
    }

    /**
     * The amber outlined "Close all" button: a caution colour at rest (each row's Close is gray until
     * hovered), brighter when hovered/focused, filled amber while a click has armed it. Half the bar (Apply
     * beside it), so its label shortens to fit.
     */
    private void drawCloseAll(Canvas canvas, Paint paint, RectF button, boolean active, int closable,
            float scale) {
        int fill = closeAllArmed ? Color.rgb(84, 66, 34) : active ? CLOSE_FILL_ACTIVE : Color.rgb(42, 38, 32);
        fillRound(canvas, paint, button, fill, 14f * scale);
        strokeRound(canvas, paint, button, closingAll ? BORDER : CLOSE_BORDER_ACTIVE, 14f * scale,
                (active || closeAllArmed ? 2.5f : 1.5f) * scale);
        float labelSize = 17f * scale;
        float arm = 6f * scale;
        float gap = 10f * scale;
        float room = button.width() - 24f * scale;
        String label = closingAll ? "Closing app windows..."
                : closeAllArmed ? fitFirst(new String[]{"Tap again to close " + closable + " windows",
                        "Tap again to close " + closable}, room, labelSize)
                : fitFirst(new String[]{"Close all " + closable + " app windows"
                        + (toolkitWindowListed() ? " - Toolkit stays open" : ""),
                        "Close all " + closable + " app windows", "Close all " + closable},
                        room - 2f * arm - gap, labelSize);
        int color = closingAll ? DISABLED_TEXT : active || closeAllArmed ? Color.rgb(246, 214, 140) : CLOSE_TEXT_ACTIVE;
        float baseline = button.centerY() + CLOSE_LABEL_BASELINE * scale;
        if (closingAll || closeAllArmed) {
            drawText(canvas, paint, label, button.centerX(), baseline, labelSize, color, Paint.Align.CENTER, true);
            return;
        }
        float group = 2f * arm + gap + measureTextWidth(label, labelSize, true);
        float cx = button.centerX() - group / 2f + arm;
        float cy = button.centerY();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.4f * scale);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(color);
        canvas.drawLine(cx - arm, cy - arm, cx + arm, cy + arm, paint);
        canvas.drawLine(cx + arm, cy - arm, cx - arm, cy + arm, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
        drawText(canvas, paint, label, cx + arm + gap, baseline, labelSize, color, Paint.Align.LEFT, true);
    }

    private void drawChoiceRow(Canvas canvas, Paint paint, float left, float cardWidth,
            float top, float scale, int row, String label, String first, String second,
            boolean secondSelected, boolean secondActual,
            boolean firstEnabled, boolean secondEnabled) {
        boolean rowFocused = focus == row;
        drawText(canvas, paint, label, left + 38f * scale, top + 18f * scale,
                16f * scale, P_LABEL,
                Paint.Align.LEFT, true);
        RectF track = new RectF(left + 32f * scale, top + PopupControlLayout.ROW_TRACK_TOP * scale,
                left + cardWidth - 32f * scale, top + PopupControlLayout.SYSTEM_TRACK_BOTTOM * scale);
        glassTile(canvas, paint, track, 22f * scale, G_TRACK, scale);
        float center = track.centerX();
        RectF firstRect = new RectF(track.left + 6f * scale, track.top + 6f * scale,
                center - BUTTON_GAP / 2f * scale, track.bottom - 6f * scale);
        RectF secondRect = new RectF(center + BUTTON_GAP / 2f * scale, track.top + 6f * scale,
                track.right - 6f * scale, track.bottom - 6f * scale);
        boolean firstInteraction = firstEnabled && (pointerActive
                ? pointerHoverToken == 300 + (row - 1) * 2
                : rowFocused && !secondSelected);
        boolean secondInteraction = secondEnabled && (pointerActive
                ? pointerHoverToken == 301 + (row - 1) * 2
                : rowFocused && secondSelected);
        drawSegment(canvas, paint, firstRect, first, !secondSelected, !secondActual,
                firstEnabled, scale, 23f, firstInteraction);
        drawSegment(canvas, paint, secondRect, second, secondSelected, secondActual,
                secondEnabled, scale, 23f, secondInteraction);
    }

    private void drawSegment(Canvas canvas, Paint paint, RectF rect, String label,
            boolean selected, boolean current, float scale) {
        drawSegment(canvas, paint, rect, label, selected, current, true, scale);
    }

    private void drawSegment(Canvas canvas, Paint paint, RectF rect, String label,
            boolean selected, boolean current, boolean enabled, float scale) {
        drawSegment(canvas, paint, rect, label, selected, current, enabled, scale, 22f);
    }

    private void drawSegment(Canvas canvas, Paint paint, RectF rect, String label,
            boolean selected, boolean current, boolean enabled, float scale,
            float textSize) {
        drawSegment(canvas, paint, rect, label, selected, current, enabled, scale,
                textSize, false);
    }

    private void drawSegment(Canvas canvas, Paint paint, RectF rect, String label,
            boolean selected, boolean current, boolean enabled, float scale,
            float textSize, boolean interactionHighlighted) {
        // Exactly one value owns persistent state: green when applied, blue while chosen but not applied, each with
        // its dot. Hover adds a soft blue fill, the D-pad a ring.
        boolean applied = selected && current;
        boolean pending = selected && !current;
        polishChoice(canvas, paint, rect, applied, pending, enabled, interactionHighlighted, pointerActive, scale);
        drawText(canvas, paint, label, rect.centerX(), rect.centerY() + 7f * scale,
                textSize * scale, polishChoiceText(applied, pending, enabled, interactionHighlighted),
                Paint.Align.CENTER, true);
        polishDot(canvas, paint, rect, applied, pending, 17f, scale);
    }

    /** The colored band behind the display's name: here and in Detected resolutions. */
    static void drawNameBand(Canvas canvas, Paint wash, float left, float right, float top, float bottom, float scale) {
        wash.setStyle(Paint.Style.FILL);
        wash.setShader(new LinearGradient(0f, top, 0f, bottom, Color.argb(40, 132, 170, 255),
                Color.argb(26, 132, 170, 255), Shader.TileMode.CLAMP));
        canvas.drawRect(left, top, right, bottom, wash);
        wash.setShader(new LinearGradient(left, 0f, right, 0f,
                new int[]{Color.argb(18, 150, 190, 255), Color.argb(40, 150, 190, 255), Color.argb(18, 150, 190, 255)},
                new float[]{0f, .5f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(left, top, right, top + 1f * scale, wash);
        wash.setShader(new LinearGradient(left, 0f, right, 0f,
                new int[]{Color.argb(24, 150, 190, 255), Color.argb(56, 150, 190, 255), Color.argb(24, 150, 190, 255)},
                new float[]{0f, .5f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(left, bottom - 1f * scale, right, bottom, wash);
        wash.setShader(null);
    }

    /**
     * The light on the panel and the band behind the glasses line. One field of
     * light over the whole card, title row included, so the panel never changes colour partway down: a broad navy glow
     * centred on the band (a little left of centre), spreading up behind the title and down the body alike, and a cool
     * cyan light (the Toolkit mark's) rising from the lower right corner. The band is a light glass layer over that
     * field, edge to edge behind the side borders, a touch stronger at its top, with faint blue-tinted lines along its
     * top and bottom. Then a fine frosted grain over the card. Everything is large and soft, so colour only changes
     * slowly; every fade is dithered.
     */
    private static void drawPanelField(Canvas canvas, RectF card, float scale) {
        canvas.save();
        android.graphics.Path clip = new android.graphics.Path();
        clip.addRoundRect(card, 32f * scale, 32f * scale, android.graphics.Path.Direction.CW);
        canvas.clipPath(clip);
        Paint wash = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        float w = card.width(), h = card.height();
        float bandTop = card.top + PopupControlLayout.BAND_TOP * scale;
        float bandBottom = card.top + PopupControlLayout.BAND_BOTTOM * scale;
        wash.setShader(new android.graphics.RadialGradient(card.left + w * .32f, (bandTop + bandBottom) / 2f,
                w * .95f, new int[]{Color.argb(74, 56, 92, 176), Color.argb(30, 56, 92, 176), Color.argb(0, 56, 92, 176)},
                new float[]{0f, .45f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(card, wash);
        wash.setShader(new android.graphics.RadialGradient(card.right - w * .06f, card.bottom + h * .04f, w * .72f,
                new int[]{Color.argb(46, 40, 160, 214), Color.argb(16, 40, 160, 214), Color.argb(0, 40, 160, 214)},
                new float[]{0f, .5f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(card, wash);
        drawNameBand(canvas, wash, card.left, card.right, bandTop, bandBottom, scale);
        // Fine frosted grain: a small fixed noise tile repeated over the card.
        if (grainTile == null || grainTile.isRecycled()) {
            int size = 96;
            int[] pixels = new int[size * size];
            java.util.Random noise = new java.util.Random(31L);
            for (int i = 0; i < pixels.length; i++) {
                int v = noise.nextBoolean() ? 255 : 0;
                pixels[i] = Color.argb(3 + noise.nextInt(6), v, v, v);
            }
            grainTile = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888);
        }
        Paint grain = new Paint();
        grain.setShader(new android.graphics.BitmapShader(grainTile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
        canvas.drawRect(card, grain);
        canvas.restore();
    }

    /** The glass edge of a card that floats over the page (the window list, the distance menu): bright
     *  along the top, fading down the sides, like the panel's own edge. */
    private static void glassEdge(Canvas canvas, Paint paint, RectF rect, float radius, float scale) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.5f * scale);
        paint.setColor(Color.WHITE);
        paint.setShader(new LinearGradient(0f, rect.top, 0f, rect.bottom,
                new int[]{Color.argb(110, 220, 230, 255), Color.argb(36, 220, 230, 255),
                        Color.argb(24, 220, 230, 255)}, new float[]{0f, .3f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(rect, radius, radius, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
    }

    /** One row or button under the pointer (soft blue, thin edge) or the D-pad (blue ring), else a glass
     *  tile. Used by the window list, the distance menu and the discard buttons. */
    private void polishItem(Canvas canvas, Paint paint, RectF rect, float radius, boolean active, int rest,
            float scale) {
        if (active && pointerActive) {
            fillRound(canvas, paint, rect, H_FILL, radius);
            strokeRound(canvas, paint, rect, H_EDGE, radius, 1.5f * scale);
        } else if (active) {
            fillRound(canvas, paint, rect, G_FOCUS_FILL, radius);
            strokeRound(canvas, paint, rect, BLUE_BRIGHT, radius, 2.5f * scale);
        } else {
            glassTile(canvas, paint, rect, radius, rest, scale);
        }
    }

    /** A glass tile, a light layer over the panel with a bright lip along its top edge (no outline). */
    /** The D-pad row's icon: a game-pad cross outline with a small arrow in each arm, 26 px across. */
    private static void drawDpadRowIcon(Canvas canvas, Paint paint, float cx, float cy, float scale, int color) {
        float a = 13f * scale, h = 4.6f * scale;
        android.graphics.Path cross = new android.graphics.Path();
        float[] points = {-h, -a, h, -a, h, -h, a, -h, a, h, h, h, h, a, -h, a, -h, h, -a, h, -a, -h, -h, -h};
        cross.moveTo(cx + points[0], cy + points[1]);
        for (int i = 2; i < points.length; i += 2) cross.lineTo(cx + points[i], cy + points[i + 1]);
        cross.close();
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.8f * scale);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setPathEffect(new android.graphics.CornerPathEffect(2.2f * scale));
        canvas.drawPath(cross, paint);
        paint.setPathEffect(null);
        paint.setStrokeJoin(Paint.Join.MITER);
        paint.setStyle(Paint.Style.FILL);
        float arm = 8.6f * scale, tip = 1.9f * scale, base = 1.5f * scale, half = 2.4f * scale;
        for (int turn = 0; turn < 4; turn++) {
            canvas.save();
            canvas.rotate(turn * 90f, cx, cy);
            android.graphics.Path arrow = new android.graphics.Path();
            arrow.moveTo(cx, cy - arm - tip);
            arrow.lineTo(cx + half, cy - arm + base);
            arrow.lineTo(cx - half, cy - arm + base);
            arrow.close();
            canvas.drawPath(arrow, paint);
            canvas.restore();
        }
    }

    private static void glassTile(Canvas canvas, Paint paint, RectF rect, float radius, int fill, float scale) {
        fillRound(canvas, paint, rect, fill, radius);
        RectF lip = new RectF(rect);
        lip.inset(.75f * scale, .75f * scale);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1f * scale);
        paint.setColor(Color.WHITE);
        paint.setShader(new LinearGradient(0f, lip.top, 0f, lip.top + Math.max(1f, lip.height() * .55f),
                Color.argb(Math.min(255, 26 + Color.alpha(fill)), 255, 255, 255), Color.argb(0, 255, 255, 255),
                Shader.TileMode.CLAMP));
        canvas.drawRoundRect(lip, Math.max(0f, radius - .75f * scale), Math.max(0f, radius - .75f * scale), paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
    }

    /** A choice inside its track. Unselected is text only; applied is green and pending blue (each with a
     *  dot); hover/D-pad focus add the soft blue fill and a blue ring. */
    private static void polishChoice(Canvas canvas, Paint paint, RectF rect, boolean applied, boolean pending,
            boolean enabled, boolean interaction, boolean hover, float scale) {
        if (!enabled) return;
        boolean hovered = interaction && hover;
        if (pending || applied) {
            // Hovering a chosen value only brightens it: its colour (its meaning) never changes.
            int fill = pending ? (hovered ? Color.argb(112, 47, 125, 244) : G_PENDING)
                    : (hovered ? Color.argb(80, 78, 205, 139) : G_APPLIED);
            fillRound(canvas, paint, rect, fill, 16f * scale);
            strokeRound(canvas, paint, rect, pending ? BLUE_BRIGHT : SUCCESS, 16f * scale, 1.5f * scale);
        } else if (hovered) {
            fillRound(canvas, paint, rect, H_FILL, 16f * scale);
            strokeRound(canvas, paint, rect, H_EDGE, 16f * scale, 1.5f * scale);
        } else if (interaction) {
            fillRound(canvas, paint, rect, G_FOCUS_FILL, 16f * scale);
        }
        if (interaction && !hover) strokeRound(canvas, paint, rect, BLUE_BRIGHT, 16f * scale, 2.5f * scale);
    }

    private static int polishChoiceText(boolean applied, boolean pending, boolean enabled, boolean interaction) {
        return !enabled ? Color.rgb(96, 100, 108) : applied || pending || interaction ? TEXT : P_CHOICE_TEXT;
    }

    private static void polishDot(Canvas canvas, Paint paint, RectF rect, boolean applied, boolean pending,
            float inset, float scale) {
        if (!applied && !pending) return;
        int color = pending ? BLUE_BRIGHT : SUCCESS;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.argb(70, Color.red(color), Color.green(color), Color.blue(color)));
        canvas.drawCircle(rect.right - inset * scale, rect.top + inset * scale, 8f * scale, paint);
        paint.setColor(color);
        canvas.drawCircle(rect.right - inset * scale, rect.top + inset * scale, 4.5f * scale, paint);
    }

    private void drawButton(Canvas canvas, Paint paint, RectF rect, String label,
            boolean focused, boolean primary, float scale) {
        boolean applyingState = primary && applying;
        boolean successState = primary && statusMessage != null
                && statusMessage.toLowerCase(Locale.ROOT).contains("applied");
        boolean actionable = primary && (isDirty() || windowPageChanges());
        boolean pendingAction = primary && actionable && !applyingState;
        boolean warningCancel = !primary && focused && (isDirty() || windowPageChanges());
        // Done/apply is always the solid blue primary (brighter while something waits to be applied); Cancel is
        // an outline. Focus keeps a ring; Cancel still turns amber as the lose-changes warning.
        boolean hovered = focused && pointerActive;
        if (primary && !successState) {
            // Glassy blue: lighter at the top; brighter while something waits to be applied, and lighter
            // still under the pointer.
            boolean bright = applyingState || pendingAction || hovered;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            boolean lift = hovered && (applyingState || pendingAction);
            paint.setShader(new LinearGradient(0f, rect.top, 0f, rect.bottom,
                    lift ? Color.rgb(104, 170, 255) : bright ? Color.rgb(78, 150, 255) : Color.rgb(46, 112, 214),
                    lift ? Color.rgb(56, 128, 242) : bright ? Color.rgb(36, 108, 230) : Color.rgb(22, 80, 172),
                    Shader.TileMode.CLAMP));
            canvas.drawRoundRect(rect, 16f * scale, 16f * scale, paint);
            paint.setShader(null);
            // A light-blue glass edge, bright along the top and softer at the bottom, like the panel's edge.
            RectF edge = new RectF(rect);
            edge.inset(.75f * scale, .75f * scale);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.5f * scale);
            paint.setShader(new LinearGradient(0f, edge.top, 0f, edge.bottom,
                    Color.argb(235, 196, 222, 255), Color.argb(120, 150, 192, 255), Shader.TileMode.CLAMP));
            canvas.drawRoundRect(edge, 15.25f * scale, 15.25f * scale, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            if (focused && !hovered) strokeRound(canvas, paint, rect, Color.WHITE, 16f * scale, 2.5f * scale);
        } else if (primary) {
            fillRound(canvas, paint, rect, SUCCESS, 16f * scale);
        } else if (warningCancel) {
            fillRound(canvas, paint, rect, Color.rgb(64, 49, 25), 16f * scale);
            strokeRound(canvas, paint, rect, WARNING, 16f * scale, (hovered ? 1.5f : 2.5f) * scale);
        } else {
            fillRound(canvas, paint, rect, hovered ? H_FILL : focused ? G_FOCUS_FILL
                    : Color.argb(8, 255, 255, 255), 16f * scale);
            strokeRound(canvas, paint, rect, hovered ? H_EDGE : focused ? BLUE_BRIGHT : G_OUTLINE,
                    16f * scale, (focused && !hovered ? 2.5f : 1.5f) * scale);
        }
        drawText(canvas, paint, label, rect.centerX(), rect.centerY() + 6f * scale, 18f * scale,
                successState ? BG : primary ? Color.WHITE : warningCancel ? WARNING : LINK,
                Paint.Align.CENTER, true);
    }

    private static final String APPS_HINT = "Opens the app drawer and closes this popup";

    private boolean hasStatusMessage() {
        return statusMessage != null && !statusMessage.isBlank() && !statusMessage.equals(pageStatus())
                && !statusMessage.trim().toLowerCase(Locale.ROOT).startsWith("live ");
    }

    private void drawStatusLine(Canvas canvas, Paint paint, float left, float centerY,
            float scale) {
        // While Apps is hovered or D-pad selected, say what it does in place of the status.
        if (appsFocused && !applying && !discardConfirmation) {
            drawText(canvas, paint, APPS_HINT, left, centerY + 6f * scale, 17f * scale,
                    SECONDARY, Paint.Align.LEFT, false);
            return;
        }
        if (!hasStatusMessage()) return;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(statusColor);
        canvas.drawCircle(left + 5f * scale, centerY, 5f * scale, paint);
        drawText(canvas, paint, compactLabel(statusMessage, 47),
                left + 19f * scale, centerY + 6f * scale,
                17f * scale, statusColor, Paint.Align.LEFT, false);
    }

    private static float panelScale(int width, int height) {
        return PopupSizing.controls(width,height);
    }

    private static void fillRound(Canvas canvas, Paint paint, RectF rect, int color,
            float radius) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        canvas.drawRoundRect(rect, radius, radius, paint);
    }

    private static void strokeRound(Canvas canvas, Paint paint, RectF rect, int color,
            float radius, float width) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setColor(color);
        canvas.drawRoundRect(rect, radius, radius, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    void drawText(Canvas canvas, Paint paint, String text, float x, float y,
            float size, int color, Paint.Align align, boolean bold) {
        if (fontAtlas != null && !fontAtlas.isRecycled()) {
            drawAtlasText(canvas, paint, text, x, y, size, color, align, bold);
            return;
        }
        drawFallbackText(canvas, paint, text, x, y, size, color, align, bold);
    }

    private void drawWrappedText(Canvas canvas, Paint paint, String text,
            float left, float firstBaseline, float maxWidth, float lineHeight,
            float size, int color, boolean bold) {
        String[] words = normalizeAtlasText(text).trim().split("\\s+");
        StringBuilder line = new StringBuilder();
        float baseline = firstBaseline;
        for (String word : words) {
            String candidate = line.length() == 0 ? word : line + " " + word;
            if (line.length() > 0
                    && measureTextWidth(candidate, size, bold) > maxWidth) {
                drawText(canvas, paint, line.toString(), left, baseline,
                        size, color, Paint.Align.LEFT, bold);
                line.setLength(0);
                line.append(word);
                baseline += lineHeight;
            } else {
                if (line.length() > 0) line.append(' ');
                line.append(word);
            }
        }
        if (line.length() > 0) {
            drawText(canvas, paint, line.toString(), left, baseline,
                    size, color, Paint.Align.LEFT, bold);
        }
    }

    float measureTextWidth(String text, float size, boolean bold) {
        if (fontAtlas != null && !fontAtlas.isRecycled()) {
            return measureAtlasText(normalizeAtlasText(text), size, bold);
        }
        String safe = normalizeText(text);
        float cell = Math.max(1f, size / 7f);
        return safe.isEmpty() ? 0f : cell * 6f * safe.length() - cell;
    }

    private void drawAtlasText(Canvas canvas, Paint paint, String text, float x, float y,
            float size, int color, Paint.Align align, boolean bold) {
        drawAtlasText(canvas,paint,text,x,y,size,color,align,bold,true);
    }

    void drawPromptText(Canvas canvas, Paint paint, String text, float x, float y,
            float size, int color, Paint.Align align, boolean bold) {
        if(fontAtlas==null || fontAtlas.isRecycled()) {
            drawFallbackText(canvas,paint,text,x,y,size,color,align,bold);
            return;
        }
        // The prompt is scaled as a whole. Avoid rounding individual glyphs before
        // that transform, which magnifies baseline and letter-height differences.
        drawAtlasText(canvas,paint,text,x,y,size,color,align,bold,false);
    }

    private void drawAtlasText(Canvas canvas, Paint paint, String text, float x, float y,
            float size, int color, Paint.Align align, boolean bold, boolean snap) {
        String safe = normalizeAtlasText(text);
        float width = measureAtlasText(safe, size, bold);
        float start = switch (align) {
            case CENTER -> x - width / 2f;
            case RIGHT -> x - width;
            default -> x;
        };
        int weight = bold ? 1 : 0;
        int rowOffset = bold ? FONT_ATLAS_ROWS_PER_WEIGHT : 0;
        float glyphScale = size / (FONT_CONTENT_BOTTOM - FONT_CONTENT_TOP);
        float letterSpacing = size * .08f;
        float cursor = start;
        paint.setStyle(Paint.Style.FILL);
        paint.setFilterBitmap(true);
        // The glass fills leave a translucent colour on the shared paint; text is always fully opaque.
        paint.setAlpha(255);
        paint.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
        for (int index = 0; index < safe.length(); index++) {
            int character = safe.charAt(index);
            if (character < FONT_FIRST_CHARACTER || character > FONT_LAST_CHARACTER) {
                character = '?';
            }
            int glyphIndex = character - FONT_FIRST_CHARACTER;
            int column = glyphIndex % FONT_ATLAS_COLUMNS;
            int row = rowOffset + glyphIndex / FONT_ATLAS_COLUMNS;
            int contentLeft = fontGlyphLeft[weight][glyphIndex];
            int contentRight = fontGlyphRight[weight][glyphIndex];
            int contentTop = fontGlyphTop[weight][glyphIndex];
            int contentBottom = fontGlyphBottom[weight][glyphIndex];
            float glyphWidth = atlasGlyphWidth(character, contentLeft, contentRight,
                    size, glyphScale);
            if (contentRight > contentLeft && contentBottom > contentTop) {
                Rect source = new Rect(column * FONT_CELL_WIDTH + contentLeft,
                        row * FONT_CELL_HEIGHT + contentTop,
                        column * FONT_CELL_WIDTH + contentRight,
                        row * FONT_CELL_HEIGHT + contentBottom);
                float destinationBottom;
                float destinationTop;
                if (isBaselineGlyph(character)) {
                    // The bundled atlas was generated from individually centered glyphs.
                    // Crop each letter to its actual ink and anchor it to one shared
                    // baseline; descenders alone extend below that line.
                    // The period also sits on this baseline for numeric values.
                    float baseline = snap ? Math.round(y - size * .15f) : y - size * .15f;
                    destinationBottom = baseline
                            + (isDescender(character) ? size * .10f : 0f);
                    float glyphHeight = (contentBottom - contentTop) * glyphScale;
                    if (isDescender(character)) glyphHeight *= .88f;
                    destinationTop = destinationBottom - glyphHeight;
                } else {
                    // Preserve the atlas's intentional vertical placement for punctuation.
                    destinationTop = y - size
                            + (contentTop - FONT_CONTENT_TOP) * glyphScale;
                    destinationBottom = y - size
                            + (contentBottom - FONT_CONTENT_TOP) * glyphScale;
                }
                RectF destination = snap ? new RectF(Math.round(cursor),
                        Math.round(destinationTop),
                        Math.round(cursor + glyphWidth), Math.round(destinationBottom))
                        : new RectF(cursor,destinationTop,cursor+glyphWidth,destinationBottom);
                canvas.drawBitmap(fontAtlas, source, destination, paint);
            }
            cursor += glyphWidth;
            if (index + 1 < safe.length()) cursor += letterSpacing;
        }
        paint.setColorFilter(null);
        paint.setFilterBitmap(false);
    }

    private float measureAtlasText(String text, float size, boolean bold) {
        if (text == null || text.isEmpty()) return 0f;
        int weight = bold ? 1 : 0;
        float glyphScale = size / (FONT_CONTENT_BOTTOM - FONT_CONTENT_TOP);
        float width = 0f;
        for (int index = 0; index < text.length(); index++) {
            int character = text.charAt(index);
            if (character < FONT_FIRST_CHARACTER || character > FONT_LAST_CHARACTER) {
                character = '?';
            }
            int glyphIndex = character - FONT_FIRST_CHARACTER;
            width += atlasGlyphWidth(character, fontGlyphLeft[weight][glyphIndex],
                    fontGlyphRight[weight][glyphIndex], size, glyphScale);
            if (index + 1 < text.length()) width += size * .08f;
        }
        return width;
    }

    private static float atlasGlyphWidth(int character, int left, int right,
            float size, float glyphScale) {
        if (character == ' ') return size * .34f;
        if (right <= left) return size * .5f;
        return (right - left) * glyphScale;
    }

    private static boolean isBaselineGlyph(int character) {
        return character >= 'A' && character <= 'Z'
                || character >= 'a' && character <= 'z'
                || character >= '0' && character <= '9'
                || character == '.';
    }

    private static boolean isDescender(int character) {
        return character == 'g' || character == 'j' || character == 'p'
                || character == 'q' || character == 'y';
    }

    private void buildFontMetrics() {
        if (fontAtlas == null || fontAtlas.isRecycled()) return;
        int glyphCount = FONT_LAST_CHARACTER - FONT_FIRST_CHARACTER + 1;
        for (int weight = 0; weight < 2; weight++) {
            int rowOffset = weight == 1 ? FONT_ATLAS_ROWS_PER_WEIGHT : 0;
            for (int glyphIndex = 0; glyphIndex < glyphCount; glyphIndex++) {
                int cellLeft = (glyphIndex % FONT_ATLAS_COLUMNS) * FONT_CELL_WIDTH;
                int cellTop = (rowOffset + glyphIndex / FONT_ATLAS_COLUMNS)
                        * FONT_CELL_HEIGHT;
                int minimum = FONT_CELL_WIDTH;
                int maximum = -1;
                int minimumY = FONT_CONTENT_BOTTOM;
                int maximumY = -1;
                for (int sourceY = FONT_CONTENT_TOP;
                        sourceY < FONT_CONTENT_BOTTOM; sourceY++) {
                    for (int sourceX = 0; sourceX < FONT_CELL_WIDTH; sourceX++) {
                        if (Color.alpha(fontAtlas.getPixel(
                                cellLeft + sourceX, cellTop + sourceY)) == 0) continue;
                        minimum = Math.min(minimum, sourceX);
                        maximum = Math.max(maximum, sourceX);
                        minimumY = Math.min(minimumY, sourceY);
                        maximumY = Math.max(maximumY, sourceY);
                    }
                }
                if (maximum >= minimum) {
                    fontGlyphLeft[weight][glyphIndex] = minimum;
                    fontGlyphRight[weight][glyphIndex] = maximum + 1;
                    fontGlyphTop[weight][glyphIndex] = minimumY;
                    fontGlyphBottom[weight][glyphIndex] = maximumY + 1;
                }
            }
        }
    }

    private static void drawFallbackText(Canvas canvas, Paint paint, String text,
            float x, float y, float size, int color, Paint.Align align, boolean bold) {
        String safe = normalizeText(text);
        float cell = Math.max(1f, size / 7f);
        float advance = cell * 6f;
        float width = safe.isEmpty() ? 0f : advance * safe.length() - cell;
        float start = switch (align) {
            case CENTER -> x - width / 2f;
            case RIGHT -> x - width;
            default -> x;
        };
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(color);
        float stroke = cell * (bold ? .72f : .52f);
        paint.setStrokeWidth(Math.max(.8f, stroke));
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        float top = y - size;
        for (int index = 0; index < safe.length(); index++) {
            long glyph = GLYPHS.getOrDefault(safe.charAt(index), GLYPHS.get('?'));
            float glyphLeft = start + index * advance;
            for (int row = 0; row < 7; row++) {
                for (int column = 0; column < 5; column++) {
                    if (!glyphPixel(glyph, row, column)) continue;
                    float centerX = glyphLeft + (column + .5f) * cell;
                    float centerY = top + (row + .5f) * cell;
                    if (glyphPixel(glyph, row, column + 1)) {
                        canvas.drawLine(centerX, centerY, centerX + cell, centerY, paint);
                    }
                    if (glyphPixel(glyph, row + 1, column)) {
                        canvas.drawLine(centerX, centerY, centerX, centerY + cell, paint);
                    }
                    if (glyphPixel(glyph, row + 1, column + 1)
                            && !glyphPixel(glyph, row, column + 1)
                            && !glyphPixel(glyph, row + 1, column)) {
                        canvas.drawLine(centerX, centerY,
                                centerX + cell, centerY + cell, paint);
                    }
                    if (glyphPixel(glyph, row + 1, column - 1)
                            && !glyphPixel(glyph, row, column - 1)
                            && !glyphPixel(glyph, row + 1, column)) {
                        canvas.drawLine(centerX, centerY,
                                centerX - cell, centerY + cell, paint);
                    }
                }
            }
            paint.setStyle(Paint.Style.FILL);
            float nodeRadius = Math.max(.4f, stroke * .5f);
            for (int row = 0; row < 7; row++) {
                for (int column = 0; column < 5; column++) {
                    if (!glyphPixel(glyph, row, column)) continue;
                    canvas.drawCircle(glyphLeft + (column + .5f) * cell,
                            top + (row + .5f) * cell, nodeRadius, paint);
                }
            }
            paint.setStyle(Paint.Style.STROKE);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    private static boolean glyphPixel(long glyph, int row, int column) {
        if (row < 0 || row >= 7 || column < 0 || column >= 5) return false;
        int shift = (6 - row) * 5 + (4 - column);
        return ((glyph >> shift) & 1L) != 0L;
    }

    private static String normalizeText(String text) {
        if (text == null || text.isEmpty()) return "";
        return text.toUpperCase(Locale.ROOT)
                .replace("·", "-")
                .replace("•", "-")
                .replace("…", "...");
    }

    private static String normalizeAtlasText(String text) {
        if (text == null || text.isEmpty()) return "";
        return text.replace("·", "-")
                .replace("•", "-")
                .replace("…", "...")
                .replace('↑', '^')
                .replace('↓', 'v');
    }

    private static String layoutName(int layout) {
        return layout == LAYOUT_ULTRAWIDE ? "Ultrawide"
                : layout == LAYOUT_WIDE ? "Widescreen"
                : layout == LAYOUT_LANDSCAPE ? "Landscape" : "Portrait";
    }

    /** A shape's name; the same for every window (INAIR Space's PC stream calls its 1920 x 1080 Widescreen too). */
    private static String windowLayoutName(WindowTarget target, int layout) {
        return layoutName(layout);
    }

    private static String compactLabel(String value, int maxCharacters) {
        if (value == null) return "";
        String normalized = normalizeAtlasText(value).trim();
        if (normalized.length() <= maxCharacters) return normalized;
        return normalized.substring(0, Math.max(1, maxCharacters - 3)).trim() + "...";
    }

    private static Map<Character, Long> createGlyphs() {
        Map<Character, Long> glyphs = new HashMap<>();
        putGlyph(glyphs, ' ', "00000", "00000", "00000", "00000", "00000", "00000", "00000");
        putGlyph(glyphs, 'A', "01110", "10001", "10001", "11111", "10001", "10001", "10001");
        putGlyph(glyphs, 'B', "11110", "10001", "10001", "11110", "10001", "10001", "11110");
        putGlyph(glyphs, 'C', "01111", "10000", "10000", "10000", "10000", "10000", "01111");
        putGlyph(glyphs, 'D', "11110", "10001", "10001", "10001", "10001", "10001", "11110");
        putGlyph(glyphs, 'E', "11111", "10000", "10000", "11110", "10000", "10000", "11111");
        putGlyph(glyphs, 'F', "11111", "10000", "10000", "11110", "10000", "10000", "10000");
        putGlyph(glyphs, 'G', "01111", "10000", "10000", "10111", "10001", "10001", "01111");
        putGlyph(glyphs, 'H', "10001", "10001", "10001", "11111", "10001", "10001", "10001");
        putGlyph(glyphs, 'I', "11111", "00100", "00100", "00100", "00100", "00100", "11111");
        putGlyph(glyphs, 'J', "00111", "00010", "00010", "00010", "10010", "10010", "01100");
        putGlyph(glyphs, 'K', "10001", "10010", "10100", "11000", "10100", "10010", "10001");
        putGlyph(glyphs, 'L', "10000", "10000", "10000", "10000", "10000", "10000", "11111");
        putGlyph(glyphs, 'M', "10001", "11011", "10101", "10101", "10001", "10001", "10001");
        putGlyph(glyphs, 'N', "10001", "11001", "10101", "10011", "10001", "10001", "10001");
        putGlyph(glyphs, 'O', "01110", "10001", "10001", "10001", "10001", "10001", "01110");
        putGlyph(glyphs, 'P', "11110", "10001", "10001", "11110", "10000", "10000", "10000");
        putGlyph(glyphs, 'Q', "01110", "10001", "10001", "10001", "10101", "10010", "01101");
        putGlyph(glyphs, 'R', "11110", "10001", "10001", "11110", "10100", "10010", "10001");
        putGlyph(glyphs, 'S', "01111", "10000", "10000", "01110", "00001", "00001", "11110");
        putGlyph(glyphs, 'T', "11111", "00100", "00100", "00100", "00100", "00100", "00100");
        putGlyph(glyphs, 'U', "10001", "10001", "10001", "10001", "10001", "10001", "01110");
        putGlyph(glyphs, 'V', "10001", "10001", "10001", "10001", "10001", "01010", "00100");
        putGlyph(glyphs, 'W', "10001", "10001", "10001", "10101", "10101", "11011", "10001");
        putGlyph(glyphs, 'X', "10001", "10001", "01010", "00100", "01010", "10001", "10001");
        putGlyph(glyphs, 'Y', "10001", "10001", "01010", "00100", "00100", "00100", "00100");
        putGlyph(glyphs, 'Z', "11111", "00001", "00010", "00100", "01000", "10000", "11111");
        putGlyph(glyphs, '0', "01110", "10001", "10011", "10101", "11001", "10001", "01110");
        putGlyph(glyphs, '1', "00100", "01100", "00100", "00100", "00100", "00100", "01110");
        putGlyph(glyphs, '2', "01110", "10001", "00001", "00010", "00100", "01000", "11111");
        putGlyph(glyphs, '3', "11110", "00001", "00001", "01110", "00001", "00001", "11110");
        putGlyph(glyphs, '4', "00010", "00110", "01010", "10010", "11111", "00010", "00010");
        putGlyph(glyphs, '5', "11111", "10000", "10000", "11110", "00001", "00001", "11110");
        putGlyph(glyphs, '6', "01110", "10000", "10000", "11110", "10001", "10001", "01110");
        putGlyph(glyphs, '7', "11111", "00001", "00010", "00100", "01000", "01000", "01000");
        putGlyph(glyphs, '8', "01110", "10001", "10001", "01110", "10001", "10001", "01110");
        putGlyph(glyphs, '9', "01110", "10001", "10001", "01111", "00001", "00001", "01110");
        putGlyph(glyphs, '-', "00000", "00000", "00000", "11111", "00000", "00000", "00000");
        putGlyph(glyphs, '.', "00000", "00000", "00000", "00000", "00000", "00110", "00110");
        putGlyph(glyphs, ':', "00000", "00110", "00110", "00000", "00110", "00110", "00000");
        putGlyph(glyphs, '/', "00001", "00010", "00010", "00100", "01000", "01000", "10000");
        putGlyph(glyphs, '+', "00000", "00100", "00100", "11111", "00100", "00100", "00000");
        putGlyph(glyphs, '&', "01100", "10010", "10100", "01000", "10101", "10010", "01101");
        putGlyph(glyphs, '(', "00010", "00100", "01000", "01000", "01000", "00100", "00010");
        putGlyph(glyphs, ')', "01000", "00100", "00010", "00010", "00010", "00100", "01000");
        putGlyph(glyphs, '?', "01110", "10001", "00001", "00010", "00100", "00000", "00100");
        putGlyph(glyphs, '@', "01110", "10001", "10111", "10101", "10111", "10000", "01110");
        putGlyph(glyphs, '\'', "00100", "00100", "00000", "00000", "00000", "00000", "00000");
        return Collections.unmodifiableMap(glyphs);
    }

    private static void putGlyph(Map<Character, Long> glyphs, char character,
            String... rows) {
        long bits = 0L;
        for (String row : rows) bits = (bits << 5) | Integer.parseInt(row, 2);
        glyphs.put(character, bits);
    }

    private static final class ModeApplyRequest {
        final int generation;
        final ModeState mode;
        final boolean hidden, hdmi, trackingRequested;
        final int startDisplayId;
        final long startedAt;
        final String detail;
        volatile boolean released;

        ModeApplyRequest(int generation, ModeState mode, boolean hidden, boolean hdmi,
                boolean trackingRequested, int startDisplayId, long startedAt,
                String detail) {
            this.generation = generation;
            this.mode = mode.copy();
            this.hidden = hidden;
            this.hdmi = hdmi;
            this.trackingRequested = trackingRequested;
            this.startDisplayId = startDisplayId;
            this.startedAt = startedAt;
            this.detail = detail;
        }
    }

    static final class ModeState {
        int dof;
        boolean is3d;
        boolean single;
        String resolution;
        boolean advanced3dSupported;
        boolean readConfirmed = true;
        int xrSupport, xrDeviceId;
        int selection = -1; // Separate XR prompt preference. Never part of a mode write.

        ModeState(int dof, boolean is3d, boolean single, String resolution,
                boolean advanced3dSupported) {
            this.dof = dof == 3 ? 3 : 0;
            this.is3d = is3d;
            this.single = single;
            this.resolution = normalizeResolution(resolution);
            this.advanced3dSupported = advanced3dSupported;
        }

        ModeState copy() {
            ModeState copy = new ModeState(dof, is3d, single, resolution,
                    advanced3dSupported);
            copy.readConfirmed = readConfirmed;
            copy.xrSupport = xrSupport;
            copy.xrDeviceId = xrDeviceId;
            copy.selection = selection;
            return copy;
        }

        boolean sameSettings(ModeState state) {
            // Capabilities are observations, not values the user requested to set.
            return state != null && dof == state.dof && is3d == state.is3d
                    && single == state.single && resolution.equals(state.resolution);
        }

        String summary() {
            return (dof == 3 ? "3DoF" : "0DoF") + "  ·  "
                    + (is3d ? "3D" : "2D") + "  ·  "
                    + (single ? "Single" : "Multi");
        }

        @Override public boolean equals(Object other) {
            if (!(other instanceof ModeState state)) return false;
            return dof == state.dof && is3d == state.is3d && single == state.single
                    && resolution.equals(state.resolution)
                    && advanced3dSupported == state.advanced3dSupported;
        }

        @Override public int hashCode() {
            int result = dof;
            result = 31 * result + (is3d ? 1 : 0);
            result = 31 * result + (single ? 1 : 0);
            result = 31 * result + resolution.hashCode();
            return 31 * result + (advanced3dSupported ? 1 : 0);
        }
    }
}
