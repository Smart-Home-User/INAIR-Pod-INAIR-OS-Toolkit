package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.ArrayList;
import java.util.List;

public final class AppPreferences {
    public static int getFullWindowPolicy(Context context) {
        int value = preferences(context).getInt("full_window_policy", WindowCapacity.DEFAULT);
        return value >= 0 && value <= WindowCapacity.KEEP ? value : WindowCapacity.DEFAULT;
    }
    public static void setFullWindowPolicy(Context context, int value) {
        if (value >= 0 && value <= WindowCapacity.KEEP)
            preferences(context).edit().putInt("full_window_policy", value).apply();
    }
    public static int getPreviousWindowPolicy(Context context) {
        int value=preferences(context).getInt("previous_window_policy",1);
        return value>=0 && value<=2 ? value : 1;
    }
    public static void setPreviousWindowPolicy(Context context,int value) {
        preferences(context).edit().putInt("previous_window_policy",value>=0&&value<=2?value:1).apply();
    }
    public enum PrivilegeMode { NONE, SHIZUKU, ROOT }
    public enum ControllerState { STOPPED, STARTING, ACTIVE, NATIVE }
    public enum HomeAction {
        INAIR_DEFAULT(0, "INAIR default"),
        WINDOW_CONTROLS(1, "Window / Display Controls"),
        TOGGLE_GESTURES(2, "Toggle custom gestures"),
        SYSTEM_ASSISTANT(3, "Voice Assistant"),
        PREFERRED_WIDGET(4, "Preferred Widget"),
        LAUNCH_APP(5, "Launch selected app"),
        NONE(6, "Block native long-press action"),
        GESTURE_CONTROLS(7, "Open gesture list"),
        RECENTER_VIEW(8, "Recenter view"),
        RECENTER_CURSOR(9, "Recenter cursor"),
        TOGGLE_APP_FULLSCREEN(10, "Toggle app fullscreen"),
        TOGGLE_AI3D(11, "Toggle AI 3D (3D mode required)"),
        APP_DRAWER(12, "App drawer"),
        // Legacy media remap codes retained for compatibility with saved assignments.
        PLAY_PAUSE(13, "Play / pause"),
        NEXT_TRACK(14, "Next track"),
        PREVIOUS_TRACK(15, "Previous track"),
        VOLUME_UP(16, "Volume up"),
        VOLUME_DOWN(17, "Volume down"),
        MUTE(18, "Mute / unmute"),
        NATIVE_AIR_MOUSE(19, "Switch to Native Air Mouse"),
        // Runs a saved automation (codes 20/21 are retired).
        RUN_AUTOMATION(22, "Run automation"),
        // One-way fullscreen actions beside the toggle.
        MAKE_APP_FULLSCREEN(23, "Make app fullscreen"),
        GO_TO_DESKTOP(24, "Go to desktop"),
        // The Automations window positions, for the window in focus.
        CENTER_WINDOW(25, WindowPositionRules.ACTION_CENTER),
        PIN_WINDOW_TOP(26, WindowPositionRules.ACTION_TOP),
        WINDOW_BOTTOM_CENTER(27, WindowPositionRules.ACTION_BOTTOM),
        // Listens for one spoken command (VoiceCommands), with or without an external display.
        VOICE_COMMANDS(28, "Voice commands"),
        // Sends one learned IR button (IrSend); its target is kept where Launch app keeps its app.
        SEND_IR(29, "Send remote command"),
        DISPLAY_2D(30, "Switch to 2D"),
        DISPLAY_3D(31, "Switch to 3D"),
        DISPLAY_TOGGLE(32, "Toggle 2D / 3D");

        public final int code;
        public final String label;

        HomeAction(int code, String label) {
            this.code = code;
            this.label = label;
        }

        public static HomeAction fromCode(int code) {
            if (retiredMediaRemap(code)) return INAIR_DEFAULT;
            for (HomeAction action : values()) if (action.code == code) return action;
            return INAIR_DEFAULT;
        }
    }
    public enum ShortcutAction {
        NATIVE_DEFAULT(0, "INAIR default"),
        WINDOW_CONTROLS(1, "Window / Display Controls"),
        TOGGLE_GESTURES(2, "Toggle custom gestures"),
        SYSTEM_ASSISTANT(3, "AI & Voice Assistant"),
        PREFERRED_WIDGET(4, "Preferred Widget"),
        // Offered only for external-display shortcuts; the target can be an app, activity or
        // app shortcut (LaunchTarget). The stored code stays the same as before build 670.
        LAUNCH_APP(5, "Launch app, activity or shortcut"),
        NONE(6, "Block native button action"),
        GESTURE_CONTROLS(7, "Open gesture list"),
        RECENTER_VIEW(8, "Recenter view"),
        RECENTER_CURSOR(9, "Recenter cursor"),
        TOGGLE_APP_FULLSCREEN(10, "Toggle app fullscreen"),
        TOGGLE_AI3D(11, "Toggle AI 3D (3D mode required)"),
        // External-display shortcuts only: opens Toolkit's searchable app drawer window.
        APP_DRAWER(12, "App drawer"),
        // Legacy media remap codes retained for compatibility with saved assignments.
        PLAY_PAUSE(13, "Play / pause"),
        NEXT_TRACK(14, "Next track"),
        PREVIOUS_TRACK(15, "Previous track"),
        VOLUME_UP(16, "Volume up"),
        VOLUME_DOWN(17, "Volume down"),
        MUTE(18, "Mute / unmute"),
        NATIVE_AIR_MOUSE(19, "Switch to Native Air Mouse"),
        // Codes 20/21 (832's Draw-only slide volume / Pod screen brightness) are retired; do not reuse them.
        // Runs a saved automation; external-display shortcuts and drawn gestures only. Its target
        // (an app's package or a display trigger's key) is kept where Launch app keeps its app.
        RUN_AUTOMATION(22, "Run automation"),
        // One-way fullscreen actions beside the toggle (XR multi-window only, like it). Make app fullscreen
        // only enters fullscreen; Go to desktop only leaves it, for whichever app is fullscreen (INAIR's top bar button).
        MAKE_APP_FULLSCREEN(23, "Make app fullscreen"),
        GO_TO_DESKTOP(24, "Go to desktop"),
        // The Automations window positions, for the window in focus (XR multi-window only). The same
        // INAIR commands as the Window position rule: Center = INAIR's centre, top = pin, bottom = pin then unpin.
        CENTER_WINDOW(25, WindowPositionRules.ACTION_CENTER),
        PIN_WINDOW_TOP(26, WindowPositionRules.ACTION_TOP),
        WINDOW_BOTTOM_CENTER(27, WindowPositionRules.ACTION_BOTTOM),
        // Listens for one spoken command (VoiceCommands); external shortcuts, including drawn gestures.
        VOICE_COMMANDS(28, "Voice commands"),
        // Sends one learned IR button (IrSend: "ir:3|power"), kept where Launch app keeps its app; external-display
        // shortcuts and drawn gestures, like Run automation.
        SEND_IR(29, "Send remote command"),
        DISPLAY_2D(30, "Switch to 2D"),
        DISPLAY_3D(31, "Switch to 3D"),
        DISPLAY_TOGGLE(32, "Toggle 2D / 3D");

        public final int code;
        public final String label;

        ShortcutAction(int code, String label) {
            this.code = code;
            this.label = label;
        }

        public String edgeHoldLabel() {
            return this == NONE ? "No edge-hold shortcut" : label;
        }

        public static ShortcutAction fromCode(int code) {
            if (retiredMediaRemap(code)) return NATIVE_DEFAULT;
            for (ShortcutAction action : values()) if (action.code == code) return action;
            return NATIVE_DEFAULT;
        }
    }

    static boolean retiredMediaRemap(int code) {
        return code >= ShortcutAction.PLAY_PAUSE.code && code <= ShortcutAction.MUTE.code;
    }

    /** An obsolete media mapping must not inherit an unrelated assignment. */
    static String normalizeRemap(String key, String value) {
        if (value == null) return null;
        return switch (value) {
            case "PLAY_PAUSE", "NEXT_TRACK", "PREVIOUS_TRACK", "VOLUME_UP", "VOLUME_DOWN", "MUTE" ->
                key.startsWith("home_") ? HomeAction.INAIR_DEFAULT.name()
                        : key.startsWith("center_") ? ShortcutAction.NATIVE_DEFAULT.name() : ShortcutAction.NONE.name();
            default -> value;
        };
    }
    public enum WindowLayout {
        DEFAULT("Use Toolkit default", -2),
        FOLLOW("INAIR default", -1),
        PORTRAIT("Portrait", 0),
        LANDSCAPE("Landscape", 1),
        WIDE("Widescreen", 2),
        /** INAIR Space's PC stream only (see {@link InairSpaceLayout}). */
        ULTRAWIDE("Ultrawide", 3);

        final String label;
        final int layoutId;

        WindowLayout(String label, int layoutId) {
            this.label = label;
            this.layoutId = layoutId;
        }

        static WindowLayout fromName(String name, WindowLayout fallback) {
            try {
                return valueOf(name);
            } catch (IllegalArgumentException | NullPointerException ignored) {
                return fallback;
            }
        }
    }
    public enum HapticStrength {
        OFF("Off", 0f),
        LOW("Low", 0.58f),
        MEDIUM("Medium", 1f),
        HIGH("High", 1.55f);

        final String label;
        final float amplitudeScale;

        HapticStrength(String label, float amplitudeScale) {
            this.label = label;
            this.amplitudeScale = amplitudeScale;
        }
    }
    public enum PopupDuration {
        OFF("Off", 0L),
        BRIEF("Brief", 1600L),
        LONG("3 seconds", 3000L),
        ALWAYS("Always", -1L);

        final String label;
        final long milliseconds;

        PopupDuration(String label, long milliseconds) {
            this.label = label;
            this.milliseconds = milliseconds;
        }
    }
    public enum GesturePopupStyle {
        AUTOMATIC("Automatic", "Automatic", 0),
        FULL_GUIDE("Full Gesture Guide", "Full guide", 1),
        COMPACT("Compact Gesture Popup", "Compact", 2);

        final String label;
        final String shortLabel;
        final int code;

        GesturePopupStyle(String label, String shortLabel, int code) {
            this.label = label;
            this.shortLabel = shortLabel;
            this.code = code;
        }
    }
    public enum WidgetPage {
        CLOCK(0, "Clock"),
        MEDIA(1, "Media Controls"),
        QUICK(2, WidgetPages.VOLUME_TITLE),
        SENSORS(3, "Utilities"),
        QR(4, "QR Card"),
        SKETCHPAD(5, "Sketchpad"),
        ANDROID(6, "Android Widget"),
        TIME_TOOLS(7, "Timer & Stopwatch"),
        SHORTCUTS(WidgetPages.SHORTCUTS, WidgetPages.NAVIGATION_TITLE),
        DEBUGGING(WidgetPages.DEBUGGING, "Wireless debugging"),
        CONTROLS(WidgetPages.CONTROLS, "Shizuku & Root"),
        CAMERA(WidgetPages.CAMERA, WidgetPages.CAMERA_TITLE),
        BLUETOOTH_MOUSE(WidgetPages.BLUETOOTH_MOUSE, "Bluetooth Input"),
        REMOTE_CONTROLS(WidgetPages.REMOTE_CONTROLS, WidgetPages.REMOTE_TITLE),
        POD_SETTINGS(WidgetPages.POD_SETTINGS, WidgetPages.POD_SETTINGS_TITLE),
        WIDGET_SETUP(WidgetPages.WIDGET_SETUP, WidgetPages.WIDGET_SETUP_TITLE),
        WALLPAPER(WidgetPages.WALLPAPER, WidgetPages.WALLPAPER_TITLE);

        public final int id;
        public final String label;

        WidgetPage(int id, String label) {
            this.id = id;
            this.label = label;
        }

        static WidgetPage fromId(int id) {
            for (WidgetPage page : values()) if (page.id == id) return page;
            return null;
        }
        static WidgetPage deckPage(int id) { return fromId(WidgetPages.deckPage(id)); }
        static WidgetPage[] deckValues() {
            return java.util.Arrays.stream(values()).filter(page -> WidgetPages.isDeckPage(page.id)).toArray(WidgetPage[]::new);
        }
    }
    public enum QrType {
        WEBSITE("Website"),
        WIFI("Wi-Fi network"),
        TEXT("Plain text"),
        CONTACT("Contact card"),
        EMAIL("Email"),
        PHONE("Phone or SMS"),
        LOCATION("Map location");

        public final String label;
        QrType(String label) { this.label = label; }
    }

    private static final String FILE = "inair_os_toolkit";
    private static final String KEY_PRIVILEGE = "privilege_mode";
    private static final String KEY_GESTURE = "gesture_mode";
    private static final String KEY_ROOT_GRANTED = "root_previously_granted";
    private static final String KEY_SHIZUKU_AUTH = "shizuku_automation_auth_key";
    private static final String KEY_POPUP_DURATION = "popup_duration";
    private static final String KEY_GESTURE_POPUP_STYLE = "gesture_popup_style";
    private static final String KEY_CONTROLLER_STATE = "controller_state";
    private static final String KEY_START_ON_BOOT = "start_on_boot";
    private static final String KEY_BOOT_TARGET_STATE = "boot_target_state";
    private static final String KEY_NATIVE_FALLBACK_PENDING = "native_fallback_pending";
    private static final String KEY_LAST_PACKAGE_UPDATE = "last_package_update";
    private static final String KEY_HIDE_CUSTOM_CURSOR = "hide_custom_cursor";
    private static final String KEY_DISPLAY_MODE_DPAD = "display_mode_dpad";
    static final String KEY_APP_DRAWER_KEYBOARD = "app_drawer_keyboard";
    private static final String KEY_WIDGET_DECK_ENABLED = "widget_deck_enabled";
    private static final String KEY_REMOTE_CAST_CONTROLS = "remote_cast_controls";
    private static final String KEY_WIDGET_PAGE_ORDER = "widget_page_order";
    static final String CAMERA_PAGE_ENABLED = "usb_camera_page_enabled";
    /** Wallpaper is shown by default (it offers + Choose photo until one is set); false once it's turned off. */
    static final String WALLPAPER_PAGE_ENABLED = "wallpaper_page_enabled";
    private static final String KEY_HIDDEN_WIDGET_PAGES = "hidden_widget_pages";
    private static final String KEY_SKETCH_BRUSH_SIZE = "sketch_brush_size";
    private static final String KEY_SKETCH_ERASER_SIZE = "sketch_eraser_size";
    private static final String KEY_SKETCH_BRUSH_COLOR = "sketch_brush_color";
    private static final String KEY_SKETCH_BACKGROUND_COLOR = "sketch_background_color";
    private static final String KEY_SKETCH_LAST_MENU = "sketch_last_menu";
    private static final String KEY_SKETCH_ERASER_SELECTED = "sketch_eraser_selected";
    private static final String KEY_HOME_EXTERNAL_ACTION = "home_external_action";
    private static final String KEY_HOME_STANDALONE_ACTION = "home_standalone_action";
    private static final String KEY_HOME_EXTERNAL_APP = "home_external_app";
    private static final String KEY_HOME_STANDALONE_APP = "home_standalone_app";
    private static final String KEY_CENTER_HOME_EXTERNAL_ACTION = "center_home_external_action";
    private static final String KEY_CENTER_HOME_STANDALONE_ACTION = "center_home_standalone_action";
    private static final String KEY_CENTER_HOME_EXTERNAL_APP = "center_home_external_app";
    private static final String KEY_CENTER_HOME_STANDALONE_APP = "center_home_standalone_app";
    private static final String KEY_CENTER_VOLUME_EXTERNAL_ACTION = "center_volume_external_action";
    private static final String KEY_CENTER_VOLUME_STANDALONE_ACTION = "center_volume_standalone_action";
    private static final String KEY_CENTER_VOLUME_EXTERNAL_APP = "center_volume_external_app";
    private static final String KEY_CENTER_VOLUME_STANDALONE_APP = "center_volume_standalone_app";
    private static final String KEY_HOME_WIDGET_PAGE = "home_widget_page";
    private static final String KEY_QR_TYPE = "qr_type";
    private static final String KEY_QR_LABEL = "qr_label";
    private static final String KEY_QR_PRIMARY = "qr_primary";
    private static final String KEY_QR_EXTRA = "qr_extra";
    private static final String KEY_HAPTIC_STRENGTH = "haptic_strength";
    private static final String KEY_SOUND_METER_OFFSET_PREFIX = "sound_meter_route_offset_db_";
    private static final String KEY_SOUND_METER_PROFILE = "sound_meter_last_verified_profile";
    private static final String KEY_SOUND_METER_PROFILE_LABEL = "sound_meter_last_verified_profile_label";
    // Device-specific test choice; excluded from settings backup like the calibration offsets.
    // No longer chosen (the Sound Meter always measures with Raw first); kept so old values stay harmless.
    private static final String KEY_SOUND_METER_INPUT = "sound_meter_input";
    /** Sound Meter frequency weighting (SoundWeighting A / C / Z); portable, in settings backup. */
    static final String KEY_SOUND_METER_WEIGHTING = "sound_meter_weighting";
    /** Sound Meter time weighting (SoundResponse: Slow by default, or Fast). */
    static final String KEY_SOUND_METER_RESPONSE = "sound_meter_response";
    private static final String KEY_ALLOW_STANDALONE_GESTURES =
            "allow_standalone_gestures";
    private static final String KEY_DEFAULT_WINDOW_LAYOUT = "default_window_layout";
    private static final String KEY_APP_WINDOW_LAYOUTS = "app_window_layouts";
    private static final String KEY_PREFERRED_WINDOW_DISTANCE = "preferred_window_distance";
    private static final String KEY_STARTUP_APPLY_WINDOW_DISTANCE = "startup_apply_window_distance";
    private static final String KEY_WINDOW_DISTANCE_TIMING = "window_distance_timing";
    private static final String KEY_BOTTOM_CENTER_RECENTER = "bottom_center_recenter";
    private static final String KEY_BOTTOM_HOLD_ACTION = "bottom_hold_action";
    private static final String KEY_TOP_HOLD_ACTION = "top_hold_action";
    private static final String KEY_LEFT_HOLD_ACTION = "left_hold_action";
    private static final String KEY_RIGHT_HOLD_ACTION = "right_hold_action";
    private static final String KEY_BOTTOM_HOLD_APP = "bottom_hold_app";
    private static final String KEY_TOP_HOLD_APP = "top_hold_app";
    private static final String KEY_LEFT_HOLD_APP = "left_hold_app";
    private static final String KEY_RIGHT_HOLD_APP = "right_hold_app";
    private static final String WINDOW_RULE_SEPARATOR = "\u001f";

    private AppPreferences() {}

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static PrivilegeMode getPrivilegeMode(Context context) {
        String stored = preferences(context).getString(KEY_PRIVILEGE, PrivilegeMode.SHIZUKU.name());
        try {
            PrivilegeMode mode = PrivilegeMode.valueOf(stored);
            return mode == PrivilegeMode.NONE ? PrivilegeMode.SHIZUKU : mode;
        } catch (IllegalArgumentException ignored) {
            return PrivilegeMode.SHIZUKU;
        }
    }

    static boolean hasChosenPrivilegeMode(Context context) {
        return preferences(context).contains(KEY_PRIVILEGE);
    }

    public static void setPrivilegeMode(Context context, PrivilegeMode mode) {
        preferences(context).edit().putString(KEY_PRIVILEGE, mode.name()).apply();
        RootBootHelperSettings.sync(context);
        PrivilegeBridge.bootHelperSettingsChanged();
    }

    public static String getGestureMode(Context context) {
        String mode = preferences(context).getString(KEY_GESTURE, "DPAD");
        return "PORTAL_POINTER".equals(mode) ? "TRACKPAD" : mode; // Pointer test removed
    }

    public static void setGestureMode(Context context, String mode) {
        preferences(context).edit().putString(KEY_GESTURE, mode).apply();
    }

    public static boolean wasRootPreviouslyGranted(Context context) {
        return preferences(context).getBoolean(KEY_ROOT_GRANTED, false);
    }

    public static void setRootPreviouslyGranted(Context context, boolean granted) {
        preferences(context).edit().putBoolean(KEY_ROOT_GRANTED, granted).apply();
        RootBootHelperSettings.sync(context);
        PrivilegeBridge.bootHelperSettingsChanged();
    }

    static boolean hasStoredShizukuAuthKey(Context context) {
        SharedPreferences prefs = preferences(context);
        return prefs.contains(AutomationKeyStorage.ENCRYPTED) || prefs.contains(AutomationKeyStorage.LEGACY);
    }

    public static String getShizukuAutomationAuthKey(Context context) {
        return AutomationKeyStorage.read(preferences(context));
    }

    public static boolean setShizukuAutomationAuthKey(Context context, String key) {
        ShizukuKeyCheck.cancel();
        if (!AutomationKeyStorage.writeAndSelectKeyed(preferences(context), key)) return false;
        return !hasStoredShizukuAuthKey(context) || setShizukuKeyInstall(context, ShizukuAutomationAuth.installTime(context));
    }

    /** First-install time of the Shizuku the saved key belongs to; 0 for a key saved by an older Toolkit. Not backed up. */
    static long getShizukuKeyInstall(Context context) {
        return preferences(context).getLong(AutomationKeyStorage.KEY_INSTALL, 0L);
    }

    static boolean setShizukuKeyInstall(Context context, long installedAt) {
        return preferences(context).edit().putLong(AutomationKeyStorage.KEY_INSTALL, installedAt > 0L ? installedAt : -1L).commit();
    }

    /** Shizuku answered Toolkit's last request with an auth error. Not backed up. */
    static boolean isShizukuKeyRejected(Context context) {
        return preferences(context).getBoolean(AutomationKeyStorage.REJECTED, false);
    }

    static void setShizukuKeyRejected(Context context, boolean rejected) {
        if (isShizukuKeyRejected(context) == rejected) return;
        SharedPreferences.Editor editor = preferences(context).edit();
        if (rejected) editor.putBoolean(AutomationKeyStorage.REJECTED, true);
        else editor.remove(AutomationKeyStorage.REJECTED);
        editor.apply();
    }

    // A local automation choice bound to the installed manager. Excluded from portable settings.
    static long getShizukuKeylessInstall(Context context) {
        return preferences(context).getLong(AutomationKeyStorage.KEYLESS_INSTALL, 0L);
    }

    static boolean setShizukuKeylessInstall(Context context, long installedAt) {
        ShizukuKeyCheck.cancel();
        SharedPreferences.Editor editor = preferences(context).edit().remove(AutomationKeyStorage.REJECTED);
        if (installedAt > 0L) editor.putLong(AutomationKeyStorage.KEYLESS_INSTALL, installedAt);
        else editor.remove(AutomationKeyStorage.KEYLESS_INSTALL);
        return editor.commit();
    }

    public static PopupDuration getPopupDuration(Context context) {
        String stored = preferences(context).getString(
                KEY_POPUP_DURATION, PopupDuration.BRIEF.name());
        try {
            return PopupDuration.valueOf(stored);
        } catch (IllegalArgumentException ignored) {
            return PopupDuration.BRIEF;
        }
    }

    public static void setPopupDuration(Context context, PopupDuration duration) {
        preferences(context).edit().putString(KEY_POPUP_DURATION, duration.name()).apply();
    }

    public static GesturePopupStyle getGesturePopupStyle(Context context) {
        String stored = preferences(context).getString(
                KEY_GESTURE_POPUP_STYLE, GesturePopupStyle.AUTOMATIC.name());
        // Builds before 482 used this persisted name for the same numeric style.
        if ("COMPACT_EXCEPT_3D".equals(stored)) return GesturePopupStyle.COMPACT;
        try {
            return GesturePopupStyle.valueOf(stored);
        } catch (IllegalArgumentException ignored) {
            return GesturePopupStyle.AUTOMATIC;
        }
    }

    public static void setGesturePopupStyle(Context context, GesturePopupStyle style) {
        preferences(context).edit().putString(KEY_GESTURE_POPUP_STYLE, style.name()).apply();
    }

    public static ControllerState getControllerState(Context context) {
        String stored = preferences(context).getString(
                KEY_CONTROLLER_STATE, ControllerState.STOPPED.name());
        try {
            return ControllerState.valueOf(stored);
        } catch (IllegalArgumentException ignored) {
            return ControllerState.STOPPED;
        }
    }

    public static void setControllerState(Context context, ControllerState state) {
        preferences(context).edit().putString(KEY_CONTROLLER_STATE, state.name()).apply();
    }

    public static boolean isControllerRequested(Context context) {
        return preferences(context).getBoolean("controller_requested",
                getControllerState(context) != ControllerState.STOPPED);
    }

    /** The service was started or stopped at least once on this Pod (by the user, a restart or a recovery). */
    static boolean hasControllerRequest(Context context) {
        return preferences(context).contains("controller_requested")
                || getControllerState(context) != ControllerState.STOPPED;
    }

    public static void setControllerRequested(Context context, boolean requested) {
        preferences(context).edit().putBoolean("controller_requested", requested).apply();
    }

    public static void registerControllerStateListener(Context context,
            SharedPreferences.OnSharedPreferenceChangeListener listener) {
        preferences(context).registerOnSharedPreferenceChangeListener(listener);
    }

    public static void unregisterControllerStateListener(Context context,
            SharedPreferences.OnSharedPreferenceChangeListener listener) {
        preferences(context).unregisterOnSharedPreferenceChangeListener(listener);
    }

    public static boolean isControllerStatePreference(String key) {
        return KEY_CONTROLLER_STATE.equals(key);
    }

    public static boolean isGestureModePreference(String key) {
        return KEY_GESTURE.equals(key);
    }

    public static boolean isStartOnBootEnabled(Context context) {
        return preferences(context).getBoolean(KEY_START_ON_BOOT, true);
    }

    public static void setStartOnBootEnabled(Context context, boolean enabled) {
        preferences(context).edit().putBoolean(KEY_START_ON_BOOT, enabled).apply();
        BootRecoveryCoordinator.startupSettingChanged(context, enabled);
        RootBootHelperSettings.sync(context);
        PrivilegeBridge.bootHelperSettingsChanged();
    }

    public static boolean shouldHideCustomCursor(Context context) {
        return preferences(context).getBoolean(KEY_HIDE_CUSTOM_CURSOR, true);
    }

    public static void setHideCustomCursor(Context context, boolean hide) {
        preferences(context).edit().putBoolean(KEY_HIDE_CUSTOM_CURSOR, hide).apply();
    }

    public static boolean isDisplayModeDpadEnabled(Context context) {
        return preferences(context).getBoolean(KEY_DISPLAY_MODE_DPAD, false);
    }

    public static void setDisplayModeDpadEnabled(Context context, boolean enabled) {
        preferences(context).edit().putBoolean(KEY_DISPLAY_MODE_DPAD, enabled).apply();
    }

    /** Whether the app drawer focuses its search field and shows the keyboard on opening. */
    static boolean isAppDrawerKeyboardEnabled(Context context) {
        return preferences(context).getBoolean(KEY_APP_DRAWER_KEYBOARD, false);
    }

    static void setAppDrawerKeyboardEnabled(Context context, boolean enabled) {
        preferences(context).edit().putBoolean(KEY_APP_DRAWER_KEYBOARD, enabled).apply();
    }

    public static boolean isWidgetDeckEnabled(Context context) {
        return preferences(context).getBoolean(KEY_WIDGET_DECK_ENABLED, true);
    }

    public static void setWidgetDeckEnabled(Context context, boolean enabled) {
        preferences(context).edit().putBoolean(KEY_WIDGET_DECK_ENABLED, enabled).apply();
        if (!enabled) BootRecoveryCoordinator.finishWidgetRestore(context, "Widget Deck disabled");
    }

    static int[] defaultSketchSettings() {
        return new int[]{8,20,0xFF181F26,0xFFF7F7F4,0,0,1};
    }

    /** Appearance editor only: retain the active tool/menu and never touch the drawing. Run off main. */
    static boolean saveSketchSetupSettings(Context context, int[] values) {
        if(values==null||values.length!=7)return false;
        int[] v=SketchpadSettingsModel.normalize(values);
        return preferences(context).edit()
                .putInt(KEY_SKETCH_BRUSH_SIZE,v[0]).putInt(KEY_SKETCH_ERASER_SIZE,v[1])
                .putInt(KEY_SKETCH_BRUSH_COLOR,v[2]).putInt(KEY_SKETCH_BACKGROUND_COLOR,v[3])
                .putBoolean("sketch_shake_clear",v[6]!=0).commit();
    }

    public static int[] getSketchSettings(Context context) {
        SharedPreferences values = preferences(context);
        return new int[]{
                values.getInt(KEY_SKETCH_BRUSH_SIZE, 8),
                values.getInt(KEY_SKETCH_ERASER_SIZE, 20),
                values.getInt(KEY_SKETCH_BRUSH_COLOR, (int) 0xFF181F26L),
                values.getInt(KEY_SKETCH_BACKGROUND_COLOR, (int) 0xFFF7F7F4L),
                values.getInt(KEY_SKETCH_LAST_MENU, 0),
                0, // Legacy position in the bridge array. Every new session begins with Brush.
                isSketchShakeClearEnabled(context) ? 1 : 0
        };
    }

    public static boolean isSketchShakeClearEnabled(Context context) {
        return preferences(context).getBoolean("sketch_shake_clear", true);
    }

    public static void setSketchShakeClearEnabled(Context context, boolean enabled) {
        preferences(context).edit().putBoolean("sketch_shake_clear", enabled).apply();
    }

    public static void setSketchSettings(Context context, int brushSize,
            int eraserSize, int brushColor, int backgroundColor,
            int lastMenu) {
        preferences(context).edit()
                .putInt(KEY_SKETCH_BRUSH_SIZE, Math.max(1, Math.min(40, brushSize)))
                .putInt(KEY_SKETCH_ERASER_SIZE, Math.max(4, Math.min(64, eraserSize)))
                .putInt(KEY_SKETCH_BRUSH_COLOR, brushColor)
                .putInt(KEY_SKETCH_BACKGROUND_COLOR, backgroundColor)
                .putInt(KEY_SKETCH_LAST_MENU, Math.max(0, Math.min(5, lastMenu)))
                .remove(KEY_SKETCH_ERASER_SELECTED)
                .apply();
    }

    static void observeRemotePolicy(Context c,SharedPreferences.OnSharedPreferenceChangeListener watcher,boolean on){
        if(on)preferences(c).registerOnSharedPreferenceChangeListener(watcher);
        else preferences(c).unregisterOnSharedPreferenceChangeListener(watcher);
    }
    public static boolean areRemoteCastControlsEnabled(Context context) {
        return preferences(context).getBoolean(KEY_REMOTE_CAST_CONTROLS, false);
    }

    // Device-specific selection, deliberately outside the portable settings backup.
    static String getMediaSourceChoice(Context context){
        try{
            String value=preferences(context).getString("media_source_choice","@auto-playing");
            return value==null||value.isEmpty()||value.length()>4096?"@auto-playing":value;
        }catch(ClassCastException invalid){return "@auto-playing";}
    }
    static void setMediaSourceChoice(Context context,String value){
        if(value==null||value.isEmpty()||value.length()>4096)return;
        preferences(context).edit().putString("media_source_choice",value).apply();
    }

    public static void setRemoteCastControlsEnabled(Context context, boolean enabled) {
        preferences(context).edit().putBoolean(KEY_REMOTE_CAST_CONTROLS, enabled).apply();
        if(!enabled)WebOsDevices.cancelRemoteCalls(null);
    }

    /** One app-owned migration, retaining unrelated order/visibility and all feature preferences. */
    private static synchronized void migrateRemoteGroup(Context context) {
        SharedPreferences p = preferences(context);
        String order = p.getString(KEY_WIDGET_PAGE_ORDER, null);
        Set<String> hidden = p.getStringSet(KEY_HIDDEN_WIDGET_PAGES, Collections.emptySet());
        int preferred = p.getInt(KEY_HOME_WIDGET_PAGE, WidgetPage.CLOCK.id);
        if (p.getBoolean(WidgetPageGroups.MIGRATED, false)
                && p.getBoolean(WidgetPageGroups.POD_SETTINGS_MIGRATED, false)
                && !WidgetPageGroups.hasLegacyChildren(order, hidden, preferred)) return;
        boolean explicitPodSettings = WidgetPageGroups.explicitPodSettings(order, hidden, preferred);
        Set<String> updated = WidgetPageGroups.hidden(hidden, WidgetPageGroups.explicit(order, hidden, preferred));
        updated = WidgetPageGroups.hiddenPodSettings(updated, explicitPodSettings);
        SharedPreferences.Editor edit = p.edit().putBoolean(WidgetPageGroups.MIGRATED, true)
                .putBoolean(WidgetPageGroups.POD_SETTINGS_MIGRATED, true);
        if (!updated.equals(hidden)) edit.putStringSet(KEY_HIDDEN_WIDGET_PAGES, updated);
        if (order != null) {
            String normalized = WidgetPageGroups.encode(WidgetPageGroups.order(order));
            if (!normalized.equals(order)) edit.putString(KEY_WIDGET_PAGE_ORDER, normalized);
        }
        int target = WidgetPages.deckPage(preferred);
        if (target >= 0 && target != preferred) edit.putInt(KEY_HOME_WIDGET_PAGE, target);
        edit.apply();
    }

    public static List<WidgetPage> getWidgetPageOrder(Context context) {
        migrateRemoteGroup(context);
        String stored = preferences(context).getString(
                KEY_WIDGET_PAGE_ORDER, "0,1,2,3,4,5");
        return widgetPageOrder(stored);
    }

    private static List<WidgetPage> widgetPageOrder(String stored) {
        List<WidgetPage> pages = new ArrayList<>();
        for (int id : WidgetPageGroups.order(stored)) pages.add(WidgetPage.fromId(id));
        if (!pages.contains(WidgetPage.TIME_TOOLS)) {
            int clock = pages.indexOf(WidgetPage.CLOCK);
            pages.add(clock < 0 ? pages.size() : clock + 1, WidgetPage.TIME_TOOLS);
        }
        if (!pages.contains(WidgetPage.SHORTCUTS)) {
            int clock = pages.indexOf(WidgetPage.CLOCK);
            pages.add(clock < 0 ? 0 : clock + 1, WidgetPage.SHORTCUTS);
        }
        if (!pages.contains(WidgetPage.WALLPAPER)) {
            // Added (off) right after Clock, where it appears once a photo is chosen.
            int clock = pages.indexOf(WidgetPage.CLOCK);
            pages.add(clock < 0 ? 0 : clock + 1, WidgetPage.WALLPAPER);
        }
        if (!pages.contains(WidgetPage.CAMERA)) {
            // Added hidden; when shown it sits beside the other hands-on tools.
            int utilities = pages.indexOf(WidgetPage.SENSORS);
            pages.add(utilities < 0 ? pages.size() : utilities + 1, WidgetPage.CAMERA);
        }
        for (WidgetPage page : WidgetPage.deckValues()) {
            if (!pages.contains(page)) pages.add(page);
        }
        return pages;
    }

    static synchronized boolean swapWidgetPages(Context context, List<WidgetPage> expected,
            WidgetPage page, int offset) {
        List<WidgetPage> order = getWidgetPageOrder(context);
        if (!order.equals(expected)) return false;
        int from = order.indexOf(page);
        if (from < 0 || offset == 0 || offset < -from || offset >= order.size() - from) return false;
        Collections.swap(order, from, from + offset);
        setWidgetPageOrder(context, order);
        return true;
    }

    static synchronized boolean clearWidgetPageOrder(Context context) {
        migrateRemoteGroup(context);
        return preferences(context).edit().remove(KEY_WIDGET_PAGE_ORDER).commit();
    }

    public static synchronized void setWidgetPageOrder(Context context, List<WidgetPage> pages) {
        migrateRemoteGroup(context);
        List<WidgetPage> sanitized = new ArrayList<>();
        if (pages != null) {
            int[] ids = pages.stream().filter(java.util.Objects::nonNull).mapToInt(page -> page.id).toArray();
            for (int id : WidgetPages.deckOrder(ids)) sanitized.add(WidgetPage.fromId(id));
        }
        for (WidgetPage page : WidgetPage.deckValues()) {
            if (!sanitized.contains(page)) sanitized.add(page);
        }
        StringBuilder encoded = new StringBuilder();
        for (WidgetPage page : sanitized) {
            if (encoded.length() > 0) encoded.append(',');
            encoded.append(page.id);
        }
        preferences(context).edit().putString(KEY_WIDGET_PAGE_ORDER, encoded.toString()).apply();
    }

    // Scoped to a single read. Never mutate the set returned by SharedPreferences.
    record WidgetPageInputs(String order, Set<String> hidden, Boolean timeTools,
                            boolean androidPage, boolean camera, boolean wallpaper) {
        List<WidgetPage> pages() { return widgetPageOrder(order); }

        boolean enabled(WidgetPage page) {
            if (page == null) return false;
            page = WidgetPage.deckPage(page.id);
            if (page == WidgetPage.TIME_TOOLS)
                return timeTools != null ? timeTools : enabled(WidgetPage.CLOCK);
            if (page == WidgetPage.ANDROID && !androidPage) return false;
            if (page == WidgetPage.CAMERA && !camera) return false;
            if (page == WidgetPage.WALLPAPER && !wallpaper) return false;
            return !hidden.contains(Integer.toString(page.id));
        }

        int[] enabledIds(List<WidgetPage> pages) {
            int[] ids = new int[pages.size()];
            int size = 0;
            for (WidgetPage page : pages) if (enabled(page)) ids[size++] = page.id;
            if (size == 0) return new int[]{WidgetPage.CLOCK.id};
            return size == ids.length ? ids : java.util.Arrays.copyOf(ids, size);
        }
    }

    private static WidgetPageInputs widgetPageInputs(SharedPreferences p) {
        return new WidgetPageInputs(p.getString(KEY_WIDGET_PAGE_ORDER, "0,1,2,3,4,5"),
                p.getStringSet(KEY_HIDDEN_WIDGET_PAGES, Collections.emptySet()),
                p.contains("time_tools_enabled") ? p.getBoolean("time_tools_enabled", true) : null,
                p.getBoolean("android_widget_page_enabled", true),
                p.getBoolean(CAMERA_PAGE_ENABLED, true), p.getBoolean(WALLPAPER_PAGE_ENABLED, true));
    }

    static WidgetPageInputs widgetPageInputs(Context context) {
        migrateRemoteGroup(context);
        return widgetPageInputs(preferences(context));
    }

    public static boolean isWidgetPageEnabled(Context context, WidgetPage page) {
        return widgetPageInputs(context).enabled(page);
    }

    static synchronized boolean applyWidgetShortcutOrder(Context context, int[] expected, int[] desired) {
        if (!java.util.Arrays.equals(getEnabledWidgetPageIds(context), expected)) return false;
        List<WidgetPage> full = getWidgetPageOrder(context);
        int[] ids = new int[full.size()];
        for (int i = 0; i < ids.length; i++) ids[i] = full.get(i).id;
        int[] merged = WidgetShortcutOrder.merge(ids, expected, desired);
        if (merged == null) return false;
        List<WidgetPage> updated = new ArrayList<>();
        for (int id : merged) updated.add(WidgetPage.fromId(id));
        setWidgetPageOrder(context, updated);
        return true;
    }

    static synchronized boolean resetWidgetPageOrder(Context context,int[] expected) {
        if(!java.util.Arrays.equals(getEnabledWidgetPageIds(context),expected))return false;
        List<WidgetPage> defaults=new ArrayList<>();
        for(int id:WidgetPages.defaultOrder())defaults.add(WidgetPage.fromId(id));
        setWidgetPageOrder(context,defaults);return true;
    }
    public static boolean setWidgetPageEnabled(
            Context context, WidgetPage page, boolean enabled) {
        migrateRemoteGroup(context);
        if (page == null) return false;
        page = WidgetPage.deckPage(page.id);
        if (!enabled && page != WidgetPage.SHORTCUTS && isWidgetPageEnabled(context, page)) {
            int contentPages = 0;
            for (WidgetPage candidate : WidgetPage.deckValues())
                if (candidate != WidgetPage.SHORTCUTS && isWidgetPageEnabled(context, candidate)) contentPages++;
            if (contentPages <= 1) return false; // The launcher cannot be the only usable page.
        }
        if (page == WidgetPage.ANDROID) {
            if (!enabled && getEnabledWidgetPageIds(context).length <= 1
                    && isWidgetPageEnabled(context, page)) return false;
        }
        Set<String> hidden = new HashSet<>(preferences(context).getStringSet(
                KEY_HIDDEN_WIDGET_PAGES, Collections.emptySet()));
        String id = Integer.toString(page.id);
        if (enabled) hidden.remove(id);
        else {
            int enabledCount = 0;
            for (WidgetPage candidate : WidgetPage.deckValues()) {
                if (isWidgetPageEnabled(context, candidate)) enabledCount++;
            }
            if (enabledCount <= 1 && !hidden.contains(id)) return false;
            hidden.add(id);
        }
        SharedPreferences.Editor edit = preferences(context).edit().putStringSet(KEY_HIDDEN_WIDGET_PAGES, hidden);
        if (!preferences(context).contains("time_tools_enabled"))
            edit.putBoolean("time_tools_enabled", isWidgetPageEnabled(context, WidgetPage.TIME_TOOLS));
        if (page == WidgetPage.ANDROID) edit.putBoolean("android_widget_page_enabled", enabled);
        if (page == WidgetPage.TIME_TOOLS) edit.putBoolean("time_tools_enabled", enabled);
        if (page == WidgetPage.CAMERA) edit.putBoolean(CAMERA_PAGE_ENABLED, enabled);
        if (page == WidgetPage.WALLPAPER) edit.putBoolean(WALLPAPER_PAGE_ENABLED, enabled);
        edit.apply();
        return true;
    }

    public static int[] getEnabledWidgetPageIds(Context context) {
        List<WidgetPage> ordered = getWidgetPageOrder(context);
        // getWidgetPageOrder already migrated both page groups for this read.
        return widgetPageInputs(preferences(context)).enabledIds(ordered);
    }

    public static HomeAction getExternalHomeAction(Context context) {
        return getHomeAction(context, KEY_HOME_EXTERNAL_ACTION);
    }

    public static void setExternalHomeAction(Context context, HomeAction action) {
        setHomeAction(context, KEY_HOME_EXTERNAL_ACTION, action);
    }

    public static HomeAction getStandaloneHomeAction(Context context) {
        HomeAction action = getHomeAction(context, KEY_HOME_STANDALONE_ACTION);
        if (action == HomeAction.SYSTEM_ASSISTANT || action == HomeAction.TOGGLE_AI3D) {
            // Pod-only assistant starts are unverified; a stale app-owned route can
            // fall through to INAIR's assistant while our callback is disconnected.
            setStandaloneHomeAction(context, HomeAction.NONE);
            return HomeAction.NONE;
        }
        return action;
    }

    public static void setStandaloneHomeAction(Context context, HomeAction action) {
        setHomeAction(context, KEY_HOME_STANDALONE_ACTION, action);
    }

    private static HomeAction getHomeAction(Context context, String key) {
        String stored = preferences(context).getString(key, HomeAction.INAIR_DEFAULT.name());
        try { return HomeAction.valueOf(normalizeRemap(key, stored)); }
        catch (IllegalArgumentException ignored) { return HomeAction.INAIR_DEFAULT; }
    }

    private static void setHomeAction(Context context, String key, HomeAction action) {
        preferences(context).edit().putString(key,
                normalizeRemap(key, (action == null ? HomeAction.INAIR_DEFAULT : action).name())).apply();
    }

    public static String getHomeAppPackage(Context context, boolean presenting) {
        return preferences(context).getString(
                presenting ? KEY_HOME_EXTERNAL_APP : KEY_HOME_STANDALONE_APP, "");
    }

    public static void setHomeAppPackage(
            Context context, boolean presenting, String packageName) {
        preferences(context).edit().putString(
                presenting ? KEY_HOME_EXTERNAL_APP : KEY_HOME_STANDALONE_APP,
                packageName == null ? "" : packageName).apply();
    }

    public static ShortcutAction getCenterHomeAction(Context context, boolean presenting) {
        String key = presenting ? KEY_CENTER_HOME_EXTERNAL_ACTION
                : KEY_CENTER_HOME_STANDALONE_ACTION;
        ShortcutAction fallback = presenting ? ShortcutAction.WINDOW_CONTROLS
                : ShortcutAction.PREFERRED_WIDGET;
        return getCenterButtonAction(context, key, fallback, presenting);
    }

    public static void setCenterHomeAction(
            Context context, boolean presenting, ShortcutAction action) {
        setShortcutAction(context, presenting ? KEY_CENTER_HOME_EXTERNAL_ACTION
                : KEY_CENTER_HOME_STANDALONE_ACTION,
                action == ShortcutAction.NONE ? ShortcutAction.NATIVE_DEFAULT : action);
    }

    public static ShortcutAction getCenterVolumeAction(Context context, boolean presenting) {
        String key = presenting ? KEY_CENTER_VOLUME_EXTERNAL_ACTION
                : KEY_CENTER_VOLUME_STANDALONE_ACTION;
        ShortcutAction fallback = presenting ? ShortcutAction.GESTURE_CONTROLS
                : ShortcutAction.NATIVE_DEFAULT;
        return getCenterButtonAction(context, key, fallback, presenting);
    }

    public static void setCenterVolumeAction(
            Context context, boolean presenting, ShortcutAction action) {
        setShortcutAction(context, presenting ? KEY_CENTER_VOLUME_EXTERNAL_ACTION
                : KEY_CENTER_VOLUME_STANDALONE_ACTION,
                action == ShortcutAction.NONE ? ShortcutAction.NATIVE_DEFAULT : action);
    }

    private static ShortcutAction getCenterButtonAction(Context context, String key,
            ShortcutAction fallback, boolean presenting) {
        ShortcutAction action = presenting ? getShortcutAction(context, key, fallback)
                : getPodOnlyShortcutAction(context, key, fallback);
        if (action != ShortcutAction.NONE) return action;
        setShortcutAction(context, key, ShortcutAction.NATIVE_DEFAULT);
        return ShortcutAction.NATIVE_DEFAULT;
    }

    private static ShortcutAction getShortcutAction(
            Context context, String key, ShortcutAction fallback) {
        String stored = preferences(context).getString(key, fallback.name());
        try { return ShortcutAction.valueOf(normalizeRemap(key, stored)); }
        catch (IllegalArgumentException ignored) { return fallback; }
    }

    private static ShortcutAction getPodOnlyShortcutAction(
            Context context, String key, ShortcutAction fallback) {
        ShortcutAction action = getShortcutAction(context, key, fallback);
        if (action == ShortcutAction.SYSTEM_ASSISTANT || action == ShortcutAction.TOGGLE_AI3D) {
            SharedPreferences prefs = preferences(context);
            SharedPreferences.Editor edit = prefs.edit();
            // Edge-hold keys were also the legacy external fallback. Preserve
            // either window mode's inherited external-only choice before
            // replacing only the unsupported Pod-only assignment.
            if (key.equals(KEY_BOTTOM_HOLD_ACTION) || key.equals(KEY_TOP_HOLD_ACTION)
                    || key.equals(KEY_LEFT_HOLD_ACTION) || key.equals(KEY_RIGHT_HOLD_ACTION)) {
                for (int mode : new int[]{ExternalShortcutPolicy.SINGLE,
                        ExternalShortcutPolicy.MULTI}) {
                    String externalKey = key + ExternalShortcutPolicy.suffix(mode);
                    if (!prefs.contains(externalKey))
                        edit.putString(externalKey, action.name());
                }
            }
            edit.putString(key, ShortcutAction.NONE.name());
            if (key.equals(KEY_BOTTOM_HOLD_ACTION))
                edit.putBoolean(KEY_BOTTOM_CENTER_RECENTER, false);
            edit.apply();
            return ShortcutAction.NONE;
        }
        return action;
    }

    private static void setShortcutAction(Context context, String key, ShortcutAction action) {
        preferences(context).edit().putString(key,
                normalizeRemap(key, (action == null ? ShortcutAction.NATIVE_DEFAULT : action).name())).apply();
    }

    public static String getShortcutAppPackage(
            Context context, boolean presenting, boolean centerHome) {
        String key;
        if (centerHome) key = presenting ? KEY_CENTER_HOME_EXTERNAL_APP
                : KEY_CENTER_HOME_STANDALONE_APP;
        else key = presenting ? KEY_CENTER_VOLUME_EXTERNAL_APP
                : KEY_CENTER_VOLUME_STANDALONE_APP;
        return preferences(context).getString(key, "");
    }

    public static void setShortcutAppPackage(Context context, boolean presenting,
            boolean centerHome, String packageName) {
        String key;
        if (centerHome) key = presenting ? KEY_CENTER_HOME_EXTERNAL_APP
                : KEY_CENTER_HOME_STANDALONE_APP;
        else key = presenting ? KEY_CENTER_VOLUME_EXTERNAL_APP
                : KEY_CENTER_VOLUME_STANDALONE_APP;
        preferences(context).edit().putString(key,
                packageName == null ? "" : packageName).apply();
    }

    public static WidgetPage getPreferredHomeWidget(Context context) {
        migrateRemoteGroup(context);
        WidgetPage stored = WidgetPage.deckPage(preferences(context).getInt(
                KEY_HOME_WIDGET_PAGE, WidgetPage.CLOCK.id));
        if (stored != null && isWidgetPageEnabled(context, stored)) return stored;
        for (WidgetPage page : getWidgetPageOrder(context)) {
            if (isWidgetPageEnabled(context, page)) return page;
        }
        return WidgetPage.CLOCK;
    }

    public static void setPreferredHomeWidget(Context context, WidgetPage page) {
        migrateRemoteGroup(context);
        if (page != null) page = WidgetPage.deckPage(page.id);
        if (page == null || !isWidgetPageEnabled(context, page)) return;
        preferences(context).edit().putInt(KEY_HOME_WIDGET_PAGE, page.id).apply();
    }

    public static QrType getQrType(Context context) {
        if (!hasQrCard(context)) return QrType.WEBSITE;
        String stored = preferences(context).getString(KEY_QR_TYPE, QrType.WEBSITE.name());
        try { return QrType.valueOf(stored); }
        catch (IllegalArgumentException ignored) { return QrType.WEBSITE; }
    }

    public static String getQrLabel(Context context) {
        if (!hasQrCard(context)) return "";
        String value=preferences(context).getString(KEY_QR_LABEL,QrDefaults.LABEL);
        if(!QrDefaults.OLD_LABEL.equals(value)||getQrType(context)!=QrType.WEBSITE)return value;
        return QrDefaults.label(value,true,getQrPrimary(context));
    }

    public static String getQrPrimary(Context context) {
        if (!hasQrCard(context)) return "";
        return preferences(context).getString(KEY_QR_PRIMARY,
                QrDefaults.WEBSITE);
    }

    public static String getQrSecondary(Context context) {
        if (!hasQrCard(context)) return "";
        String encrypted = preferences(context).getString("qr_secondary_ciphertext", null);
        if (encrypted != null) return SecureQrStorage.decode(encrypted);
        return SecureQrStorage.read(context);
    }

    public static String getQrExtra(Context context) {
        if (!hasQrCard(context)) return "";
        return preferences(context).getString(KEY_QR_EXTRA, "");
    }

    static boolean hasQrCard(Context context) {
        // Existing installations retain the supplied public sample until explicitly deleted.
        return !preferences(context).getBoolean("qr_card_deleted", false);
    }

    static boolean qrDeletionNeedsCleanup(Context context) {
        return preferences(context).getBoolean("qr_delete_pending", false);
    }

    private static final String[] QR_STORAGE_KEYS = {KEY_QR_TYPE, KEY_QR_LABEL,
            KEY_QR_PRIMARY, KEY_QR_EXTRA, "qr_secondary_ciphertext", "qr_card_deleted", "qr_delete_pending"};

    private static Map<String, Object> qrSnapshot(Context context) {
        Map<String, Object> result = new HashMap<>();
        SharedPreferences values = preferences(context);
        for (String key : QR_STORAGE_KEYS) if (values.contains(key))
            result.put(key, key.equals("qr_card_deleted") || key.equals("qr_delete_pending")
                    ? values.getBoolean(key, false) : values.getString(key, ""));
        return result;
    }

    private static void restoreQrSnapshot(Context context, Map<String, Object> before) {
        SharedPreferences.Editor restore = preferences(context).edit();
        for (String key : QR_STORAGE_KEYS) {
            Object value = before.get(key);
            if (value instanceof String text) restore.putString(key, text);
            else if (value instanceof Boolean flag) restore.putBoolean(key, flag);
            else restore.remove(key);
        }
        restore.commit();
    }

    static synchronized boolean deleteQrCard(Context context) {
        // Hide all payloads durably before touching the second preference store.
        // A failed/interrupted cleanup stays hidden and can be retried from the editor.
        PodWidgetDeckActivity.PodDeckView.clearQrCache();
        Map<String, Object> before = qrSnapshot(context);
        boolean hidden = preferences(context).edit().putBoolean("qr_card_deleted", true)
                .putBoolean("qr_delete_pending", true).remove(KEY_QR_TYPE)
                .remove(KEY_QR_LABEL).remove(KEY_QR_PRIMARY).remove(KEY_QR_EXTRA)
                .remove("qr_secondary_ciphertext").commit();
        if (!hidden) { restoreQrSnapshot(context, before); return false; }
        if (!SecureQrStorage.clear(context)) return false;
        boolean complete = preferences(context).edit().remove("qr_delete_pending").commit();
        if (!complete) preferences(context).edit().putBoolean("qr_delete_pending", true).commit();
        return complete;
    }

    static synchronized boolean recoverQrDeletion(Context context) {
        if (qrDeletionNeedsCleanup(context)) return deleteQrCard(context);
        // After a successful atomic save, the old format can be removed independently.
        if (preferences(context).contains("qr_secondary_ciphertext")) SecureQrStorage.clear(context);
        return true;
    }

    static boolean hasQrRecoveryWork(Context context) {
        return qrDeletionNeedsCleanup(context) || preferences(context).contains("qr_secondary_ciphertext")
                && SecureQrStorage.hasLegacyValue(context);
    }

    public static synchronized boolean setQrCard(Context context, QrType type, String label,
            String primary, String secondary, String extra) {
        if (!recoverQrDeletion(context)) return false;
        String encrypted = SecureQrStorage.encode(secondary == null ? "" : secondary);
        if (encrypted == null) return false;
        Map<String, Object> before = qrSnapshot(context);
        // Ciphertext and all QR metadata share one atomic preference-file commit.
        // Preparing ciphertext does not persist anything or modify the previous card.
        boolean saved = preferences(context).edit()
                .putString(KEY_QR_TYPE, type.name())
                .putString(KEY_QR_LABEL, label == null ? "" : label.trim())
                .putString(KEY_QR_PRIMARY, primary == null ? "" : type == QrType.WIFI ? primary : primary.trim())
                .putString(KEY_QR_EXTRA, extra == null ? "" : extra.trim())
                .putString("qr_secondary_ciphertext", encrypted)
                .remove("qr_card_deleted").remove("qr_delete_pending")
                .commit();
        if (!saved) {
            // SharedPreferences updates memory even when its disk commit fails.
            restoreQrSnapshot(context, before);
        } else {
            PodWidgetDeckActivity.PodDeckView.clearQrCache();
            // Legacy cleanup is independent of the now-confirmed current card.
            SecureQrStorage.clear(context);
        }
        return saved;
    }

    public static boolean areStandaloneGesturesAllowed(Context context) {
        // Retired override: old saved values must not take over standalone touch input.
        return false;
    }

    public static HapticStrength getHapticStrength(Context context) {
        String stored = preferences(context).getString(
                KEY_HAPTIC_STRENGTH, HapticStrength.MEDIUM.name());
        try {
            return HapticStrength.valueOf(stored);
        } catch (IllegalArgumentException ignored) {
            return HapticStrength.MEDIUM;
        }
    }

    public static void setHapticStrength(Context context, HapticStrength strength) {
        preferences(context).edit().putString(KEY_HAPTIC_STRENGTH, strength.name()).apply();
    }

    public static float getSoundMeterCalibrationOffset(Context context) {
        return getSoundMeterCalibrationOffset(context, getSoundMeterCalibrationProfile(context));
    }

    public static void setSoundMeterCalibrationOffset(Context context, float offsetDb) {
        setSoundMeterCalibrationOffset(context, getSoundMeterCalibrationProfile(context), offsetDb);
    }

    public static String getSoundMeterCalibrationProfile(Context context) {
        return preferences(context).getString(KEY_SOUND_METER_PROFILE, "");
    }

    public static String getSoundMeterCalibrationProfileLabel(Context context) {
        return preferences(context).getString(KEY_SOUND_METER_PROFILE_LABEL, "Built-in microphone");
    }

    static void rememberSoundMeterCalibrationProfile(Context context, String profile, String label) {
        if (profile == null || profile.isEmpty()) return;
        preferences(context).edit().putString(KEY_SOUND_METER_PROFILE, profile)
                .putString(KEY_SOUND_METER_PROFILE_LABEL, label).apply();
    }

    public static int getSoundMeterInput(Context context) {
        return SoundInputChoice.clampPreferred(preferences(context).getInt(KEY_SOUND_METER_INPUT,
                SoundInputChoice.VOICE));
    }

    public static void setSoundMeterInput(Context context, int input) {
        preferences(context).edit().putInt(KEY_SOUND_METER_INPUT,
                SoundInputChoice.clampPreferred(input)).apply();
    }

    /** A (default), C or Z. */
    public static int getSoundMeterWeighting(Context context) {
        return SoundWeighting.sanitize(preferences(context).getInt(KEY_SOUND_METER_WEIGHTING, SoundWeighting.A));
    }

    public static void setSoundMeterWeighting(Context context, int weighting) {
        preferences(context).edit().putInt(KEY_SOUND_METER_WEIGHTING, SoundWeighting.sanitize(weighting)).apply();
    }

    /**
     * Accessibility services ("package/full.Class") the user asked Toolkit to keep running. Device-only and never
     * in settings backups: a restore must not turn other apps' accessibility services on.
     */
    static final String KEY_ACCESSIBILITY_KEEP_RUNNING = "accessibility_keep_running";
    private static final int MAX_KEEP_RUNNING = 32;

    static Set<String> getAccessibilityKeepRunning(Context context) {
        Set<String> out = new HashSet<>();
        for (String value : preferences(context).getStringSet(KEY_ACCESSIBILITY_KEEP_RUNNING, Collections.emptySet())) {
            String normal = AccessServiceList.normalize(value);
            if (normal != null && out.size() < MAX_KEEP_RUNNING) out.add(normal);
        }
        return out;
    }

    static void setAccessibilityKeepRunning(Context context, String component, boolean keep) {
        String normal = AccessServiceList.normalize(component);
        if (normal == null) return;
        Set<String> next = getAccessibilityKeepRunning(context);
        if (keep && next.size() < MAX_KEEP_RUNNING) next.add(normal); else next.remove(normal);
        preferences(context).edit().putStringSet(KEY_ACCESSIBILITY_KEEP_RUNNING, next).apply();
    }

    /**
     * The Sound Meter's high-pitch correction for the Pod's microphone: true = Auto (the default), false = Off.
     * Portable. The key and its values are 1104's boost on / off, so a 1104 choice carries over as Auto / Off.
     */
    static final String KEY_SOUND_METER_TREBLE_BOOST = "sound_meter_treble_boost";

    static boolean isSoundMeterTrebleBoost(Context context) {
        return preferences(context).getBoolean(KEY_SOUND_METER_TREBLE_BOOST, true);
    }

    static void setSoundMeterTrebleBoost(Context context, boolean on) {
        preferences(context).edit().putBoolean(KEY_SOUND_METER_TREBLE_BOOST, on).apply();
    }

    public static int getSoundMeterResponse(Context context) {
        return SoundResponse.sanitize(preferences(context).getInt(KEY_SOUND_METER_RESPONSE, SoundResponse.SLOW));
    }

    public static void setSoundMeterResponse(Context context, int response) {
        preferences(context).edit().putInt(KEY_SOUND_METER_RESPONSE, SoundResponse.sanitize(response)).apply();
    }

    // Magnetometer settings (portable: in settings backups).
    static final String KEY_MAGNET_ALERT = "magnet_alert_ut";
    static final String KEY_MAGNET_ALERT_LAST = "magnet_alert_last_ut";
    static final String KEY_MAGNET_RESPONSE = "magnet_response";

    public static int getMagnetAlert(Context context) {
        return MagnetLayout.sanitizeAlert(preferences(context).getInt(KEY_MAGNET_ALERT, MagnetLayout.ALERT_DEFAULT));
    }

    /** Saves the alert; a value that is on is also remembered for the meter's ALERT on/off button. */
    public static void setMagnetAlert(Context context, int alert) {
        int value = MagnetLayout.sanitizeAlert(alert);
        SharedPreferences.Editor edit = preferences(context).edit().putInt(KEY_MAGNET_ALERT, value);
        if (value != MagnetLayout.ALERT_OFF) edit.putInt(KEY_MAGNET_ALERT_LAST, value);
        edit.apply();
    }

    public static int getMagnetAlertLast(Context context) {
        return MagnetLayout.sanitizeAlert(preferences(context).getInt(KEY_MAGNET_ALERT_LAST, MagnetLayout.ALERT_DEFAULT));
    }

    public static int getMagnetResponse(Context context) {
        return SoundResponse.sanitize(preferences(context).getInt(KEY_MAGNET_RESPONSE, MagnetLayout.RESPONSE_DEFAULT));
    }

    public static void setMagnetResponse(Context context, int response) {
        preferences(context).edit().putInt(KEY_MAGNET_RESPONSE, SoundResponse.sanitize(response)).apply();
    }

    public static float getSoundMeterCalibrationOffset(Context context, String profile) {
        if (profile == null || profile.isEmpty()) return 0f;
        // Intentionally do not migrate the legacy global sound_meter_offset_db:
        // its recording source, rate and microphone identity were never stored.
        return SoundCalibrationProfile.clampOffset(preferences(context)
                .getFloat(KEY_SOUND_METER_OFFSET_PREFIX + profile, 0f));
    }

    public static void setSoundMeterCalibrationOffset(Context context, String profile, float offsetDb) {
        if (profile == null || profile.isEmpty()) return;
        preferences(context).edit().putFloat(KEY_SOUND_METER_OFFSET_PREFIX + profile,
                SoundCalibrationProfile.clampOffset(offsetDb)).apply();
    }

    public static WindowLayout getDefaultWindowLayout(Context context) {
        WindowLayout layout = WindowLayout.fromName(preferences(context).getString(
                KEY_DEFAULT_WINDOW_LAYOUT, WindowLayout.FOLLOW.name()),
                WindowLayout.FOLLOW);
        return layout == WindowLayout.ULTRAWIDE ? WindowLayout.FOLLOW : layout;
    }

    /** Ultrawide is a rule for INAIR Space's stream only, never another app's. */
    static boolean validAppWindowLayout(String packageName, WindowLayout layout) {
        return layout != null && layout != WindowLayout.DEFAULT
                && (layout != WindowLayout.ULTRAWIDE || InairSpaceLayout.isSpace(packageName));
    }

    public static void setDefaultWindowLayout(Context context, WindowLayout layout) {
        preferences(context).edit().putString(
                KEY_DEFAULT_WINDOW_LAYOUT, layout.name()).apply();
    }

    public static float getPreferredWindowDistance(Context context) {
        float current = WindowSceneControl.readSaved(context);
        float saved = preferences(context).getFloat(KEY_PREFERRED_WINDOW_DISTANCE,
                WindowSceneControl.valid(current) ? current : WindowSceneControl.DEFAULT_DISTANCE);
        return WindowSceneControl.valid(saved) ? saved : WindowSceneControl.DEFAULT_DISTANCE;
    }

    public static void setPreferredWindowDistance(Context context, float distance) {
        if (!WindowSceneControl.valid(distance)) return;
        preferences(context).edit().putFloat(KEY_PREFERRED_WINDOW_DISTANCE, distance).apply();
    }

    static boolean savePreferredWindowDistance(Context context, float distance) {
        return WindowSceneControl.valid(distance) && preferences(context).edit()
                .putFloat(KEY_PREFERRED_WINDOW_DISTANCE, distance).commit();
    }

    public static boolean getStartupApplyWindowDistance(Context context) {
        return preferences(context).getBoolean(KEY_STARTUP_APPLY_WINDOW_DISTANCE, false);
    }

    public static void setStartupApplyWindowDistance(Context context, boolean enabled) {
        preferences(context).edit().putBoolean(KEY_STARTUP_APPLY_WINDOW_DISTANCE, enabled).apply();
    }

    /** WindowSceneControl.TIMING_*; missing keeps the original every-new-window behavior. */
    public static int getWindowDistanceTiming(Context context) {
        int timing = preferences(context).getInt(KEY_WINDOW_DISTANCE_TIMING,
                WindowSceneControl.TIMING_EVERY_WINDOW);
        return WindowSceneControl.validTiming(timing) ? timing
                : WindowSceneControl.TIMING_EVERY_WINDOW;
    }

    /**
     * Saves the multi-window distance rule in one commit. An invalid distance (NaN) keeps the
     * saved preferred distance, e.g. when the rule is only being turned off.
     */
    static boolean saveWindowDistanceRule(Context context, float distance, boolean apply,
            int timing) {
        if (!WindowSceneControl.validTiming(timing)) return false;
        SharedPreferences.Editor edit = preferences(context).edit()
                .putBoolean(KEY_STARTUP_APPLY_WINDOW_DISTANCE, apply)
                .putInt(KEY_WINDOW_DISTANCE_TIMING, timing);
        if (WindowSceneControl.valid(distance))
            edit.putFloat(KEY_PREFERRED_WINDOW_DISTANCE, WindowSceneControl.step(distance));
        return edit.commit();
    }

    public static boolean getBottomCenterRecenter(Context context) {
        return preferences(context).getBoolean(KEY_BOTTOM_CENTER_RECENTER, false);
    }

    public static void setBottomCenterRecenter(Context context, boolean enabled) {
        preferences(context).edit().putBoolean(KEY_BOTTOM_CENTER_RECENTER, enabled).apply();
    }

    /** Keep the legacy stored action so existing disabled mappings can be restored. */
    public static ShortcutAction getBottomHoldAction(Context context) {
        ShortcutAction action = getPodOnlyShortcutAction(context, KEY_BOTTOM_HOLD_ACTION,
                ShortcutAction.RECENTER_VIEW);
        if (action == ShortcutAction.NONE && getBottomCenterRecenter(context)) {
            // Keep the separate enabled flag aligned with a migrated No action.
            setBottomCenterRecenter(context, false);
        }
        return action == ShortcutAction.NATIVE_DEFAULT || action == ShortcutAction.GESTURE_CONTROLS
                || action == ShortcutAction.PREFERRED_WIDGET ? ShortcutAction.RECENTER_VIEW : action;
    }

    public static ShortcutAction getEffectiveBottomHoldAction(Context context) {
        return getBottomCenterRecenter(context) ? getBottomHoldAction(context)
                : ShortcutAction.NONE;
    }

    public static void setBottomHoldAction(Context context, ShortcutAction action) {
        setShortcutAction(context, KEY_BOTTOM_HOLD_ACTION, action);
    }

    public static ShortcutAction getTopHoldAction(Context context) {
        ShortcutAction action = getPodOnlyShortcutAction(
                context, KEY_TOP_HOLD_ACTION, ShortcutAction.NONE);
        return action == ShortcutAction.NATIVE_DEFAULT || action == ShortcutAction.GESTURE_CONTROLS
                || action == ShortcutAction.PREFERRED_WIDGET ? ShortcutAction.NONE : action;
    }

    public static void setTopHoldAction(Context context, ShortcutAction action) {
        setShortcutAction(context, KEY_TOP_HOLD_ACTION, action);
    }

    public static ShortcutAction getSideHoldAction(Context context, boolean right) {
        ShortcutAction action = getPodOnlyShortcutAction(context,
                right ? KEY_RIGHT_HOLD_ACTION : KEY_LEFT_HOLD_ACTION, ShortcutAction.NONE);
        return action == ShortcutAction.NATIVE_DEFAULT || action == ShortcutAction.GESTURE_CONTROLS
                || action == ShortcutAction.PREFERRED_WIDGET ? ShortcutAction.NONE : action;
    }

    public static void setSideHoldAction(Context context, boolean right, ShortcutAction action) {
        setShortcutAction(context, right ? KEY_RIGHT_HOLD_ACTION : KEY_LEFT_HOLD_ACTION, action);
    }

    public static String getEdgeHoldAppPackage(Context context, boolean top) {
        return preferences(context).getString(top ? KEY_TOP_HOLD_APP : KEY_BOTTOM_HOLD_APP, "");
    }

    public static void setEdgeHoldAppPackage(Context context, boolean top, String packageName) {
        preferences(context).edit().putString(top ? KEY_TOP_HOLD_APP : KEY_BOTTOM_HOLD_APP,
                packageName == null ? "" : packageName).apply();
    }

    public static String getSideHoldAppPackage(Context context, boolean right) {
        return preferences(context).getString(right ? KEY_RIGHT_HOLD_APP : KEY_LEFT_HOLD_APP, "");
    }

    public static void setSideHoldAppPackage(Context context, boolean right, String packageName) {
        preferences(context).edit().putString(right ? KEY_RIGHT_HOLD_APP : KEY_LEFT_HOLD_APP,
                packageName == null ? "" : packageName).apply();
    }

    /** Mode-specific external mappings inherit the pre-split assignment until edited. */
    private static String externalActionKey(int source) {
        return switch (source) {
            case ExternalShortcutPolicy.LONG_HOME -> KEY_HOME_EXTERNAL_ACTION;
            case ExternalShortcutPolicy.CENTER_HOME -> KEY_CENTER_HOME_EXTERNAL_ACTION;
            case ExternalShortcutPolicy.CENTER_VOLUME -> KEY_CENTER_VOLUME_EXTERNAL_ACTION;
            case ExternalShortcutPolicy.BOTTOM_HOLD -> KEY_BOTTOM_HOLD_ACTION;
            case ExternalShortcutPolicy.TOP_HOLD -> KEY_TOP_HOLD_ACTION;
            case ExternalShortcutPolicy.LEFT_HOLD -> KEY_LEFT_HOLD_ACTION;
            case ExternalShortcutPolicy.RIGHT_HOLD -> KEY_RIGHT_HOLD_ACTION;
            default -> throw new IllegalArgumentException("Unknown external shortcut source");
        };
    }

    private static String externalAppKey(int source) {
        return switch (source) {
            case ExternalShortcutPolicy.LONG_HOME -> KEY_HOME_EXTERNAL_APP;
            case ExternalShortcutPolicy.CENTER_HOME -> KEY_CENTER_HOME_EXTERNAL_APP;
            case ExternalShortcutPolicy.CENTER_VOLUME -> KEY_CENTER_VOLUME_EXTERNAL_APP;
            case ExternalShortcutPolicy.BOTTOM_HOLD -> KEY_BOTTOM_HOLD_APP;
            case ExternalShortcutPolicy.TOP_HOLD -> KEY_TOP_HOLD_APP;
            case ExternalShortcutPolicy.LEFT_HOLD -> KEY_LEFT_HOLD_APP;
            case ExternalShortcutPolicy.RIGHT_HOLD -> KEY_RIGHT_HOLD_APP;
            default -> throw new IllegalArgumentException("Unknown external shortcut source");
        };
    }

    private static String assistantPackageKey(int source) {
        return externalActionKey(source) + "_assistant_package";
    }

    /** Empty means use Android's current default assistant (legacy mappings). */
    static String getExternalAssistantPackage(Context context, int mode, int source) {
        if (!ShortcutSlots.valid(mode) || !ExternalShortcutPolicy.validSource(source))
            return "";
        if (inherits2d(context, mode, source)) mode &= 1;
        return preferences(context).getString(assistantPackageKey(source)
                + slotSuffix(mode), "");
    }

    static String getStandaloneAssistantPackage(Context context, int source) {
        if (!ExternalShortcutPolicy.validSource(source)) return "";
        return preferences(context).getString(assistantPackageKey(source) + "_pod", "");
    }

    static void setStandaloneAssistantPackage(Context context, int source, String packageName) {
        if (!ExternalShortcutPolicy.validSource(source)) return;
        preferences(context).edit().putString(assistantPackageKey(source) + "_pod",
                packageName == null ? "" : packageName).apply();
    }

    static void registerChangeListener(Context context,
            SharedPreferences.OnSharedPreferenceChangeListener listener) {
        preferences(context).registerOnSharedPreferenceChangeListener(listener);
    }

    static void unregisterChangeListener(Context context,
            SharedPreferences.OnSharedPreferenceChangeListener listener) {
        preferences(context).unregisterOnSharedPreferenceChangeListener(listener);
    }

    private static int legacyExternalActionCode(Context context, int source) {
        return switch (source) {
            case ExternalShortcutPolicy.LONG_HOME -> getExternalHomeAction(context).code;
            case ExternalShortcutPolicy.CENTER_HOME -> getCenterHomeAction(context, true).code;
            case ExternalShortcutPolicy.CENTER_VOLUME -> getCenterVolumeAction(context, true).code;
            case ExternalShortcutPolicy.BOTTOM_HOLD -> getEffectiveBottomHoldAction(context).code;
            case ExternalShortcutPolicy.TOP_HOLD -> getTopHoldAction(context).code;
            case ExternalShortcutPolicy.LEFT_HOLD -> getSideHoldAction(context, false).code;
            case ExternalShortcutPolicy.RIGHT_HOLD -> getSideHoldAction(context, true).code;
            default -> AppPreferences.ShortcutAction.NONE.code;
        };
    }

    private static String slotSuffix(int slot) {
        return ExternalShortcutPolicy.suffix(ShortcutSlots.window(slot)) + (slot >= 2 ? "_3d" : "");
    }

    static boolean inherits2d(Context context, int slot, int source) {
        return slot >= 2 && ShortcutSlots.valid(slot) && ExternalShortcutPolicy.validSource(source)
                && !preferences(context).contains(externalActionKey(source) + slotSuffix(slot))
                && ShortcutSlots.shareable(storedExternalCode(context, slot & 1, source));
    }

    static int getExternalActionCode(Context context, int slot, int source) {
        if (!ShortcutSlots.valid(slot) || !ExternalShortcutPolicy.validSource(source))
            return ExternalShortcutPolicy.safeAction(-1, source, -1);
        int mode = slot & 1;
        int code = storedExternalCode(context, mode, source);
        if (slot >= 2) {
            String override = preferences(context).getString(externalActionKey(source) + slotSuffix(slot), null);
            if (override != null) try {
                code = source == ExternalShortcutPolicy.LONG_HOME
                        ? HomeAction.valueOf(override).code : ShortcutAction.valueOf(override).code;
            } catch (IllegalArgumentException invalid) { return ShortcutSlots.fallback(source); }
        }
        return ShortcutSlots.allowed(slot, code) ? ExternalShortcutPolicy.safeAction(mode, source, code)
                : ShortcutSlots.fallback(source);
    }

    private static void clearStereo(SharedPreferences.Editor edit, int mode, int source) {
        String suffix = slotSuffix(mode + 2);
        edit.remove(externalActionKey(source) + suffix).remove(externalAppKey(source) + suffix)
                .remove(assistantPackageKey(source) + suffix);
    }

    /** Commit all tabs and their destinations in one transaction. A missing stereo key follows 2D.
     * A legacy AI 3D assignment belongs exclusively to 3D even after the user edits 2D. */
    static void saveShortcutSlots(Context context, int source, int[] codes, String[] apps,
                                  String[] assistants, boolean[] changed, boolean[] linked) {
        if (!ExternalShortcutPolicy.validSource(source)) return;
        SharedPreferences.Editor edit = preferences(context).edit();
        for (int slot : ShortcutSlots.ALL) {
            int window = slot & 1;
            boolean preserve = slot >= 2 && !changed[slot] && changed[window]
                    && !preferences(context).contains(externalActionKey(source) + slotSuffix(slot))
                    && storedExternalCode(context, window, source) == ShortcutAction.TOGGLE_AI3D.code;
            if (!changed[slot] && !preserve) continue;
            if (slot >= 2 && linked[slot] && !preserve) {
                clearStereo(edit, window, source);
                continue;
            }
            int code = preserve ? ShortcutAction.TOGGLE_AI3D.code : codes[slot];
            if (!ShortcutSlots.allowed(slot, code) || ExternalShortcutPolicy.safeAction(window, source, code) != code) return;
            String suffix = slotSuffix(slot);
            String saved = source == ExternalShortcutPolicy.LONG_HOME
                    ? HomeAction.fromCode(code).name() : ShortcutAction.fromCode(code).name();
            edit.putString(externalActionKey(source) + suffix, saved);
            edit.putString(externalAppKey(source) + suffix, code == ShortcutAction.LAUNCH_APP.code
                    || code == ShortcutAction.RUN_AUTOMATION.code || code == ShortcutAction.SEND_IR.code ? apps[slot] : "");
            edit.putString(assistantPackageKey(source) + suffix,
                    code == ShortcutAction.SYSTEM_ASSISTANT.code ? assistants[slot] : "");
        }
        edit.apply();
    }

    private static int storedExternalCode(Context context, int mode, int source) {
        if (!ExternalShortcutPolicy.validMode(mode) || !ExternalShortcutPolicy.validSource(source))
            return ExternalShortcutPolicy.safeAction(mode, source, -1);
        String key = externalActionKey(source) + ExternalShortcutPolicy.suffix(mode);
        int code = legacyExternalActionCode(context, source);
        // The legacy edge getter may migrate an old Pod-only assistant choice
        // and preserve it in this mode key during the call above.
        String saved = preferences(context).getString(key, null);
        if (saved != null) try {
            code = source == ExternalShortcutPolicy.LONG_HOME
                    ? HomeAction.valueOf(saved).code : ShortcutAction.valueOf(saved).code;
        } catch (IllegalArgumentException ignored) { /* Preserve the legacy assignment. */ }
        int safe = ExternalShortcutPolicy.safeAction(mode, source, code);
        if (saved != null && code == ShortcutAction.NONE.code
                && (source == ExternalShortcutPolicy.CENTER_HOME
                    || source == ExternalShortcutPolicy.CENTER_VOLUME))
            preferences(context).edit().putString(key,
                    ShortcutAction.NATIVE_DEFAULT.name()).apply();
        return safe;
    }

    static void setExternalActionCode(Context context, int mode, int source, int code) {
        if (!ExternalShortcutPolicy.validMode(mode) || !ExternalShortcutPolicy.validSource(source)) return;
        int safe = ExternalShortcutPolicy.safeAction(mode, source, code);
        String saved = source == ExternalShortcutPolicy.LONG_HOME
                ? HomeAction.fromCode(safe).name() : ShortcutAction.fromCode(safe).name();
        preferences(context).edit().putString(externalActionKey(source)
                + ExternalShortcutPolicy.suffix(mode), saved).apply();
    }

    static String getExternalAppPackage(Context context, int mode, int source) {
        if (!ShortcutSlots.valid(mode) || !ExternalShortcutPolicy.validSource(source))
            return "";
        if (inherits2d(context, mode, source)) mode &= 1;
        String key = externalAppKey(source);
        String legacy = mode >= 2 ? "" : preferences(context).getString(key, "");
        return preferences(context).getString(key + slotSuffix(mode), legacy);
    }

    static void setExternalAppPackage(Context context, int mode, int source, String packageName) {
        if (!ExternalShortcutPolicy.validMode(mode) || !ExternalShortcutPolicy.validSource(source)) return;
        preferences(context).edit().putString(externalAppKey(source)
                + ExternalShortcutPolicy.suffix(mode), packageName == null ? "" : packageName).apply();
    }

    /** Commit both external mode assignments together after all picker follow-ups succeed. */
    static void setExternalAssignments(Context context, int source, int singleCode,
            String singlePackage, boolean singleTouched, int multiCode,
            String multiPackage, boolean multiTouched) {
        setExternalAssignments(context, source, singleCode, singlePackage,
                getExternalAssistantPackage(context, ExternalShortcutPolicy.SINGLE, source),
                singleTouched, multiCode, multiPackage,
                getExternalAssistantPackage(context, ExternalShortcutPolicy.MULTI, source),
                multiTouched);
    }

    static void setExternalAssignments(Context context, int source, int singleCode,
            String singlePackage, String singleAssistant, boolean singleTouched, int multiCode,
            String multiPackage, String multiAssistant, boolean multiTouched) {
        if (!ExternalShortcutPolicy.validSource(source)) return;
        SharedPreferences.Editor edit = preferences(context).edit();
        for (int mode : new int[] {ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.MULTI}) {
            if (!(mode == ExternalShortcutPolicy.SINGLE ? singleTouched : multiTouched)) continue;
            int safe = ExternalShortcutPolicy.safeAction(mode, source,
                    mode == ExternalShortcutPolicy.SINGLE ? singleCode : multiCode);
            String saved = source == ExternalShortcutPolicy.LONG_HOME
                    ? HomeAction.fromCode(safe).name() : ShortcutAction.fromCode(safe).name();
            String suffix = ExternalShortcutPolicy.suffix(mode);
            edit.putString(externalActionKey(source) + suffix, saved);
            String app = mode == ExternalShortcutPolicy.SINGLE ? singlePackage : multiPackage;
            edit.putString(externalAppKey(source) + suffix, app == null ? "" : app);
            String assistant = mode == ExternalShortcutPolicy.SINGLE
                    ? singleAssistant : multiAssistant;
            edit.putString(assistantPackageKey(source) + suffix,
                    assistant == null ? "" : assistant);
        }
        edit.apply();
    }

    /** Reset the three external button shortcuts, leaving the separate edge holds intact. */
    static void resetExternalActions(Context context, int... modes) {
        SharedPreferences.Editor edit = preferences(context).edit();
        for (int mode : modes) {
            if (!ExternalShortcutPolicy.validMode(mode)) continue;
            for (int source = ExternalShortcutPolicy.LONG_HOME;
                    source <= ExternalShortcutPolicy.CENTER_VOLUME; source++) {
                clearStereo(edit, mode, source);
                int defaultCode = switch (source) {
                    case ExternalShortcutPolicy.LONG_HOME -> HomeAction.INAIR_DEFAULT.code;
                    case ExternalShortcutPolicy.CENTER_HOME -> ShortcutAction.WINDOW_CONTROLS.code;
                    default -> ShortcutAction.GESTURE_CONTROLS.code;
                };
                edit.putString(externalActionKey(source) + ExternalShortcutPolicy.suffix(mode),
                        source == ExternalShortcutPolicy.LONG_HOME
                                ? HomeAction.fromCode(defaultCode).name()
                                : ShortcutAction.fromCode(defaultCode).name());
                edit.putString(externalAppKey(source) + ExternalShortcutPolicy.suffix(mode), "");
                edit.putString(assistantPackageKey(source) + ExternalShortcutPolicy.suffix(mode), "");
            }
        }
        edit.apply();
    }

    /** Reset only the four external touchscreen edge holds for the requested window modes. */
    static void resetExternalEdgeHolds(Context context, int... modes) {
        SharedPreferences.Editor edit = preferences(context).edit();
        for (int mode : modes) {
            if (!ExternalShortcutPolicy.validMode(mode)) continue;
            String suffix = ExternalShortcutPolicy.suffix(mode);
            for (int source = ExternalShortcutPolicy.BOTTOM_HOLD;
                    source <= ExternalShortcutPolicy.RIGHT_HOLD; source++) {
                clearStereo(edit, mode, source);
                edit.putString(externalActionKey(source) + suffix, ShortcutAction.NONE.name());
                edit.putString(externalAppKey(source) + suffix, "");
                edit.putString(assistantPackageKey(source) + suffix, "");
            }
        }
        edit.apply();
    }

    /** Toolkit's own window opens in this layout until the user picks another for it. */
    static final WindowLayout TOOLKIT_DEFAULT_LAYOUT = WindowLayout.LANDSCAPE;
    private static final String KEY_TOOLKIT_LAYOUT_SEEDED = "toolkit_window_layout_seeded";

    public static Map<String, WindowLayout> getAppWindowLayouts(Context context) {
        Set<String> stored = preferences(context).getStringSet(
                KEY_APP_WINDOW_LAYOUTS, Collections.emptySet());
        Map<String, WindowLayout> result = new HashMap<>();
        for (String encoded : stored) {
            int separator = encoded.indexOf(WINDOW_RULE_SEPARATOR);
            if (separator <= 0 || separator >= encoded.length() - 1) continue;
            String packageName = encoded.substring(0, separator);
            WindowLayout layout = WindowLayout.fromName(
                    encoded.substring(separator + WINDOW_RULE_SEPARATOR.length()),
                    WindowLayout.FOLLOW);
            if (validAppWindowLayout(packageName, layout)) result.put(packageName, layout);
        }
        // Once only: give Toolkit itself a Landscape rule if it has none. Done as a saved rule
        // so a later choice for Toolkit, including "Use Toolkit default", is kept.
        if (!preferences(context).getBoolean(KEY_TOOLKIT_LAYOUT_SEEDED, false)) {
            preferences(context).edit().putBoolean(KEY_TOOLKIT_LAYOUT_SEEDED, true).apply();
            if (!result.containsKey(context.getPackageName())) {
                result.put(context.getPackageName(), TOOLKIT_DEFAULT_LAYOUT);
                setAppWindowLayouts(context, result);
            }
        }
        return result;
    }

    public static WindowLayout getAppWindowLayout(Context context, String packageName) {
        WindowLayout layout = getAppWindowLayouts(context).get(packageName);
        return layout == null ? WindowLayout.DEFAULT : layout;
    }

    public static void setAppWindowLayout(
            Context context, String packageName, WindowLayout layout) {
        Map<String, WindowLayout> rules = getAppWindowLayouts(context);
        if (layout == WindowLayout.DEFAULT) rules.remove(packageName);
        else rules.put(packageName, layout);
        setAppWindowLayouts(context, rules);
    }

    public static void setAppWindowLayouts(
            Context context, Map<String, WindowLayout> rules) {
        Set<String> encoded = new HashSet<>();
        for (Map.Entry<String, WindowLayout> entry : rules.entrySet()) {
            String packageName = entry.getKey();
            WindowLayout layout = entry.getValue();
            if (packageName == null || packageName.isBlank()
                    || !validAppWindowLayout(packageName, layout)) continue;
            encoded.add(packageName + WINDOW_RULE_SEPARATOR + layout.name());
        }
        preferences(context).edit().putStringSet(KEY_APP_WINDOW_LAYOUTS, encoded).apply();
    }

    /** Save the draft default and per-app rules together; no helper call occurs here. */
    public static boolean saveWindowLayoutConfiguration(Context context,
            WindowLayout defaultLayout, Map<String, WindowLayout> rules) {
        if (defaultLayout == null || defaultLayout == WindowLayout.DEFAULT
                || defaultLayout == WindowLayout.ULTRAWIDE || rules == null) {
            return false;
        }
        Set<String> encoded = new HashSet<>();
        for (Map.Entry<String, WindowLayout> entry : rules.entrySet()) {
            String packageName = entry.getKey();
            WindowLayout layout = entry.getValue();
            if (packageName == null || packageName.isBlank()
                    || !validAppWindowLayout(packageName, layout)) continue;
            encoded.add(packageName + WINDOW_RULE_SEPARATOR + layout.name());
        }
        return preferences(context).edit()
                .putString(KEY_DEFAULT_WINDOW_LAYOUT, defaultLayout.name())
                .putStringSet(KEY_APP_WINDOW_LAYOUTS, encoded)
                .commit();
    }

    public static void clearAppWindowLayouts(Context context) {
        preferences(context).edit().remove(KEY_APP_WINDOW_LAYOUTS).apply();
    }

    public static ControllerState getBootTargetState(Context context) {
        String stored = preferences(context).getString(
                KEY_BOOT_TARGET_STATE, ControllerState.ACTIVE.name());
        try {
            ControllerState state = ControllerState.valueOf(stored);
            return state == ControllerState.NATIVE ? state : ControllerState.ACTIVE;
        } catch (IllegalArgumentException ignored) {
            return ControllerState.ACTIVE;
        }
    }

    public static void setBootTargetState(Context context, ControllerState state) {
        if (state != ControllerState.ACTIVE && state != ControllerState.NATIVE) return;
        preferences(context).edit().putString(KEY_BOOT_TARGET_STATE, state.name()).apply();
    }

    public static boolean isNativeFallbackPending(Context context) {
        return preferences(context).getBoolean(KEY_NATIVE_FALLBACK_PENDING, false);
    }

    /** Pod touch-zone sizes are normalized to the existing 416-unit input plane. */
    record EdgeZoneSettings(boolean shared, int sharedDepth, int top, int bottom,
            int left, int right) {
        int effectiveTop() { return shared ? sharedDepth : top; }
        int effectiveBottom() { return shared ? sharedDepth : bottom; }
        int effectiveLeft() { return shared ? sharedDepth : left; }
        int effectiveRight() { return shared ? sharedDepth : right; }
    }

    static EdgeZoneSettings getEdgeZoneSettings(Context context) {
        SharedPreferences values = preferences(context);
        int fallback = EdgeCenterHoldZone.DEFAULT_DEPTH;
        return new EdgeZoneSettings(values.getBoolean("edge_zone_shared", true),
                safeEdgeDepth(values.getInt("edge_zone_shared_depth", fallback)),
                safeEdgeDepth(values.getInt("edge_zone_top", fallback)),
                safeEdgeDepth(values.getInt("edge_zone_bottom", fallback)),
                safeEdgeDepth(values.getInt("edge_zone_left", fallback)),
                safeEdgeDepth(values.getInt("edge_zone_right", fallback)));
    }

    private static int safeEdgeDepth(int depth) {
        return EdgeCenterHoldZone.validDepth(depth) ? depth : EdgeCenterHoldZone.DEFAULT_DEPTH;
    }

    static boolean saveEdgeZoneSettings(Context context, EdgeZoneSettings settings) {
        if (settings == null || !EdgeCenterHoldZone.validDepth(settings.sharedDepth())
                || !EdgeCenterHoldZone.validDepth(settings.top())
                || !EdgeCenterHoldZone.validDepth(settings.bottom())
                || !EdgeCenterHoldZone.validDepth(settings.left())
                || !EdgeCenterHoldZone.validDepth(settings.right())) return false;
        preferences(context).edit().putBoolean("edge_zone_shared", settings.shared())
                .putInt("edge_zone_shared_depth", settings.sharedDepth())
                .putInt("edge_zone_top", settings.top())
                .putInt("edge_zone_bottom", settings.bottom())
                .putInt("edge_zone_left", settings.left())
                .putInt("edge_zone_right", settings.right()).apply();
        return true;
    }

    public static void requestNativeFallback(Context context) {
        SharedPreferences values = preferences(context);
        ControllerState current = getControllerState(context);
        SharedPreferences.Editor editor = values.edit()
                .putBoolean(KEY_NATIVE_FALLBACK_PENDING, true)
                .putString(KEY_BOOT_TARGET_STATE, ControllerState.NATIVE.name());
        if (current != ControllerState.STOPPED) {
            editor.putString(KEY_CONTROLLER_STATE, ControllerState.NATIVE.name());
        }
        editor.apply();
    }

    public static void clearNativeFallback(Context context) {
        preferences(context).edit().putBoolean(KEY_NATIVE_FALLBACK_PENDING, false).apply();
    }

    @SuppressWarnings("deprecation")
    public static boolean detectPackageUpdate(Context context) {
        long current;
        try {
            current = context.getPackageManager().getPackageInfo(
                    context.getPackageName(), 0).lastUpdateTime;
        } catch (android.content.pm.PackageManager.NameNotFoundException exception) {
            return false;
        }
        SharedPreferences values = preferences(context);
        long previous = values.getLong(KEY_LAST_PACKAGE_UPDATE, -1L);
        if (previous == current) return false;
        values.edit().putLong(KEY_LAST_PACKAGE_UPDATE, current).apply();
        // On a fresh install there is no helper to recover. On an existing active
        // installation, a missing marker means this safety logic has just been added.
        return previous >= 0L || getControllerState(context) != ControllerState.STOPPED;
    }
}
