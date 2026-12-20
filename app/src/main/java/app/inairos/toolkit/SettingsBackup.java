package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Portable settings only. Never enumerates preference files or reads an auth/QR/device key. */
final class SettingsBackup {
    private static final String LEGACY_RECENTER_KEY = "inair_os_toolkit/startup_recenter_scene";
    static final int MAX_BYTES=2*1024*1024;  // Learned IR codes made 128 KB too small
    static final String FORMAT="inair-os-toolkit-settings";
    private static final String DRAW_PREVIEW_ID=DrawGestureStore.STORE+"/"+DrawGestureStore.KEY_LIVE_PREVIEW;
    static final String EXCLUSIONS="Shizuku auth, custom Shizuku source trust, downloaded APKs, passwords, QR content, paired devices (TVs, streaming devices and the IR hub; IR remotes are backed up), manual media receiver addresses, Android widget bindings, sensor calibration, compass true-north offset, camera picture and video-size settings, wallpaper photo, each AC remote's last sent setting, each fan's last speed and light's last color, which group each device list shows, Automations' Last triggered times and results, Shizuku stop times, Android battery/background rules, Android's dark theme, live INAIR settings (fan mode, fan speed and fan curve included), device access, and startup setup stay on this device.";
    private record Spec(String store,String key,Kind kind,String choices,int minimum,int maximum){}
    private enum Kind { BOOLEAN, INTEGER, FLOAT, DISTANCE, ENUM, REMAP, PACKAGE, ORDER, PAGES, RULES, AI3D_RULES, POSITION_RULES, AUTOMATION_RULES, MODE_ORDER, MODE_SET, LAUNCH_TARGET, DRAWER_FOLDERS, PACKAGE_LIST, PACKAGE_SET, DRAWER_NAMES, SMART_SET, SMART_OVERRIDES, DRAW_GESTURES, TURNED_OFF, AUTOMATION_NAME, AUTOMATION_NAMES, GROUPS, GROUP_SKIPS, RUN_CHOICES, GROUP_LET_FINISH, BT_MODES, GESTURE_LEAVE, COMPANIONS, ACCEL, AUTOMATION_TARGET, CLOSE_APPS, CLOSE_STEPS, GROUP_CLOSES, DISCONNECT_SHOW, VOICE_PHRASES, IR_REMOTES, DEVICE_GROUPS, DEVICE_GROUP_MEMBERS, IR_STEPS }
    private static final Map<String,Spec> SPECS=new LinkedHashMap<>();
    static {
        String app="inair_os_toolkit";
        for(String key:new String[]{"hide_custom_cursor","display_mode_dpad","widget_deck_enabled","remote_cast_controls","sketch_shake_clear","time_tools_enabled","android_widget_page_enabled","usb_camera_page_enabled","startup_apply_window_distance","startup_recenter_scene","bottom_center_recenter","app_drawer_keyboard"})add(app,key,Kind.BOOLEAN,"",0,0);
        for(String key:new String[]{"bottom_hold_action","top_hold_action","left_hold_action","right_hold_action"})
            add(app,key,Kind.REMAP,"WINDOW_CONTROLS,TOGGLE_GESTURES,SYSTEM_ASSISTANT,LAUNCH_APP,NONE,RECENTER_VIEW,RECENTER_CURSOR,NATIVE_AIR_MOUSE,VOICE_COMMANDS",0,0);
        add(app,"edge_zone_shared",Kind.BOOLEAN,"",0,0);
        for(String key:new String[]{"edge_zone_shared_depth","edge_zone_top","edge_zone_bottom",
                "edge_zone_left","edge_zone_right"})
            add(app,key,Kind.INTEGER,"",EdgeCenterHoldZone.MIN_DEPTH,EdgeCenterHoldZone.MAX_DEPTH);
        for(String key:new String[]{"bottom_hold_app","top_hold_app","left_hold_app","right_hold_app"})
            add(app,key,Kind.PACKAGE,"",0,0);
        for(String key:new String[]{"home_external_action","center_home_external_action",
                "center_volume_external_action","bottom_hold_action","top_hold_action",
                "left_hold_action","right_hold_action"})
            add(app,key+"_assistant_package_pod",Kind.PACKAGE,"",0,0);
        add(app,"preferred_window_distance",Kind.DISTANCE,"",0,0);
        add(app,"window_distance_timing",Kind.INTEGER,"",WindowSceneControl.TIMING_EVERY_WINDOW,
                WindowSceneControl.TIMING_FIRST_WINDOW);
        // Reader and Draw were missing (a saved Reader mode made backups fail); PORTAL_POINTER reads as Trackpad.
        add(app,"gesture_mode",Kind.ENUM,"TRACKPAD,SCROLL,SWIPE,DPAD,MEDIA,VOLUME,READER,DRAW,WINDOW_DISTANCE,PORTAL_POINTER",0,0);
        add(app,"popup_duration",Kind.ENUM,"OFF,BRIEF,LONG,ALWAYS",0,0);
        add(app,"gesture_popup_style",Kind.ENUM,"AUTOMATIC,FULL_GUIDE,COMPACT,COMPACT_EXCEPT_3D",0,0);
        add(app,"haptic_strength",Kind.ENUM,"OFF,LOW,MEDIUM,HIGH",0,0);
        add(app,"default_window_layout",Kind.ENUM,"FOLLOW,PORTRAIT,LANDSCAPE,WIDE",0,0);
        for(String side:new String[]{"external","standalone"}){
            add(app,"home_"+side+"_action",Kind.REMAP,
                    "INAIR_DEFAULT,WINDOW_CONTROLS,TOGGLE_GESTURES,SYSTEM_ASSISTANT,PREFERRED_WIDGET,LAUNCH_APP,NONE,NATIVE_AIR_MOUSE,VOICE_COMMANDS"
                            +(side.equals("external")?",GESTURE_CONTROLS,RECENTER_CURSOR,TOGGLE_AI3D,APP_DRAWER":""),0,0);
            add(app,"home_"+side+"_app",Kind.PACKAGE,"",0,0);
            for(String source:new String[]{"home","volume"}){
                add(app,"center_"+source+"_"+side+"_action",Kind.REMAP,
                        "NATIVE_DEFAULT,WINDOW_CONTROLS,TOGGLE_GESTURES,SYSTEM_ASSISTANT,PREFERRED_WIDGET,LAUNCH_APP,NONE,GESTURE_CONTROLS,NATIVE_AIR_MOUSE,VOICE_COMMANDS"
                                +(side.equals("external")?",RECENTER_CURSOR,TOGGLE_AI3D,APP_DRAWER":""),0,0);
                add(app,"center_"+source+"_"+side+"_app",Kind.PACKAGE,"",0,0);
            }
        }
        // New external-mode overrides are portable. Missing keys inherit the old
        // external assignment so backups made before the split keep their behavior.
        for(String mode:new String[]{"single","multi","single_3d","multi_3d"}){
            for(String key:new String[]{"home_external_action","center_home_external_action",
                    "center_volume_external_action","bottom_hold_action","top_hold_action",
                    "left_hold_action","right_hold_action"})
                add(app,key+"_assistant_package_"+mode,Kind.PACKAGE,"",0,0);
            add(app,"home_external_action_"+mode,Kind.REMAP,
                    "INAIR_DEFAULT,WINDOW_CONTROLS,TOGGLE_GESTURES,SYSTEM_ASSISTANT,LAUNCH_APP,NONE,GESTURE_CONTROLS,RECENTER_CURSOR,TOGGLE_AI3D,APP_DRAWER,NATIVE_AIR_MOUSE,RUN_AUTOMATION,SEND_IR,VOICE_COMMANDS,DISPLAY_TOGGLE"+(mode.endsWith("_3d")?",DISPLAY_2D":",DISPLAY_3D")
                            +(mode.startsWith("multi")?",RECENTER_VIEW,TOGGLE_APP_FULLSCREEN,MAKE_APP_FULLSCREEN,GO_TO_DESKTOP,CENTER_WINDOW,PIN_WINDOW_TOP,WINDOW_BOTTOM_CENTER":""),0,0);
            // App, exported activity or app shortcut (LaunchTarget); a bare package is an app.
            add(app,"home_external_app_"+mode,Kind.LAUNCH_TARGET,"",0,0);
            for(String source:new String[]{"home","volume"}){
                add(app,"center_"+source+"_external_action_"+mode,Kind.REMAP,
                        "NATIVE_DEFAULT,WINDOW_CONTROLS,TOGGLE_GESTURES,SYSTEM_ASSISTANT,LAUNCH_APP,NONE,GESTURE_CONTROLS,RECENTER_CURSOR,TOGGLE_AI3D,APP_DRAWER,NATIVE_AIR_MOUSE,RUN_AUTOMATION,SEND_IR,VOICE_COMMANDS,DISPLAY_TOGGLE"+(mode.endsWith("_3d")?",DISPLAY_2D":",DISPLAY_3D")
                                +(mode.startsWith("multi")?",RECENTER_VIEW,TOGGLE_APP_FULLSCREEN,MAKE_APP_FULLSCREEN,GO_TO_DESKTOP,CENTER_WINDOW,PIN_WINDOW_TOP,WINDOW_BOTTOM_CENTER":""),0,0);
                add(app,"center_"+source+"_external_app_"+mode,Kind.LAUNCH_TARGET,"",0,0);
            }
            for(String edge:new String[]{"bottom","top","left","right"}){
                add(app,edge+"_hold_action_"+mode,Kind.REMAP,
                        "WINDOW_CONTROLS,TOGGLE_GESTURES,SYSTEM_ASSISTANT,LAUNCH_APP,NONE,GESTURE_CONTROLS,RECENTER_CURSOR,TOGGLE_AI3D,APP_DRAWER,NATIVE_AIR_MOUSE,RUN_AUTOMATION,SEND_IR,VOICE_COMMANDS,DISPLAY_TOGGLE"+(mode.endsWith("_3d")?",DISPLAY_2D":",DISPLAY_3D")
                                +(mode.startsWith("multi")?",RECENTER_VIEW,TOGGLE_APP_FULLSCREEN,MAKE_APP_FULLSCREEN,GO_TO_DESKTOP,CENTER_WINDOW,PIN_WINDOW_TOP,WINDOW_BOTTOM_CENTER":""),0,0);
                add(app,edge+"_hold_app_"+mode,Kind.LAUNCH_TARGET,"",0,0);
            }
        }
        add(app,"home_widget_page",Kind.INTEGER,"",0,WidgetPages.COUNT-1);
        add(app,"previous_window_policy",Kind.INTEGER,"",0,2);
        add(app,"full_window_policy",Kind.INTEGER,"",0,2);
        add(app,"sketch_brush_size",Kind.INTEGER,"",1,40);add(app,"sketch_eraser_size",Kind.INTEGER,"",4,64);
        add(app,"sketch_brush_color",Kind.INTEGER,"",Integer.MIN_VALUE,Integer.MAX_VALUE);
        add(app,"sketch_background_color",Kind.INTEGER,"",Integer.MIN_VALUE,Integer.MAX_VALUE);
        add(app,"sketch_last_menu",Kind.INTEGER,"",0,5);
        // Sound Meter weighting (A / C / Z) is portable; calibration offsets stay device-only.
        add(app,AppPreferences.KEY_SOUND_METER_WEIGHTING,Kind.INTEGER,"",SoundWeighting.A,SoundWeighting.Z);
        add(app,AppPreferences.KEY_SOUND_METER_RESPONSE,Kind.INTEGER,"",SoundResponse.SLOW,SoundResponse.FAST);
        add(app,AppPreferences.KEY_SOUND_METER_TREBLE_BOOST,Kind.BOOLEAN,"",0,0);
        add(app,AppPreferences.KEY_MAGNET_ALERT,Kind.INTEGER,"",MagnetLayout.ALERT_OFF,MagnetLayout.ALERT_MAX);
        add(app,AppPreferences.KEY_MAGNET_ALERT_LAST,Kind.INTEGER,"",MagnetLayout.ALERT_OFF,MagnetLayout.ALERT_MAX);
        add(app,AppPreferences.KEY_MAGNET_RESPONSE,Kind.INTEGER,"",SoundResponse.SLOW,SoundResponse.FAST);
        add(app,"widget_page_order",Kind.ORDER,"",0,0);add(app,"hidden_widget_pages",Kind.PAGES,"",0,0);
        add(app,GestureModeSettings.KEY_ORDER,Kind.MODE_ORDER,"",0,0);add(app,GestureModeSettings.KEY_HIDDEN,Kind.MODE_SET,"",0,0);
        add(app,GestureModeSettings.KEY_OPTED_IN,Kind.MODE_SET,"",0,0); // Opt-in modes (Draw) turned on once
        add(app,"app_window_layouts",Kind.RULES,"",0,0);
        add(Ai3dSettings.STORE,Ai3dSettings.KEY,Kind.AI3D_RULES,"",0,0);
        add(WindowPositionSettings.STORE,WindowPositionSettings.KEY,Kind.POSITION_RULES,"",0,0);
        // app_window_layouts, toolkit_ai3d/rules and gesture hold Single-window's rules; these Multi-window's.
        add(PerAppAutomationSettings.STORE,PerAppAutomationSettings.LAYOUT_MULTI,Kind.AUTOMATION_RULES,"",0,0);
        add(PerAppAutomationSettings.STORE,PerAppAutomationSettings.AI3D_MULTI,Kind.AUTOMATION_RULES,"",0,0);
        add(PerAppAutomationSettings.STORE,PerAppAutomationSettings.FAN,Kind.AUTOMATION_RULES,"",0,0);
        add(PerAppAutomationSettings.STORE,PerAppAutomationSettings.FAN_IDLE,Kind.INTEGER,"",-1,2);
        // The fan heat rule: on and back levels in °C (0 = off); FanHeatRule ignores a value that isn't one of its levels.
        add(FanHeatRule.STORE,FanHeatRule.ON,Kind.INTEGER,"",0,FanHeatRule.VERY_HOT);
        add(FanHeatRule.STORE,FanHeatRule.COOL,Kind.INTEGER,"",0,FanHeatRule.VERY_HOT);
        // Full speed while hot (the custom fan speed and curve are INAIR's settings, like Fan mode: not backed up).
        add(FanHeatRule.STORE,FanHeatRule.FULL,Kind.BOOLEAN,"",0,0);
        add(PerAppAutomationSettings.STORE,PerAppAutomationSettings.GESTURE,Kind.AUTOMATION_RULES,"",0,0);
        add(PerAppAutomationSettings.STORE,PerAppAutomationSettings.GESTURE_MULTI,Kind.AUTOMATION_RULES,"",0,0);
        // Recenter view / App fullscreen when an app opens, and the "automation ran" popup.
        add(PerAppAutomationSettings.STORE,PerAppAutomationSettings.OPEN_ACTIONS,Kind.AUTOMATION_RULES,"",0,0);
        add(PerAppAutomationSettings.STORE,PerAppAutomationSettings.RAN_POPUP,Kind.BOOLEAN,"",0,0);
        add(PerAppAutomationSettings.STORE,PerAppAutomationSettings.CARD_DETAILS,Kind.BOOLEAN,"",0,0);
        // "When glasses connect"; The 3D display mode triggers (open, gesture code, app, on/off, skip).
        // Each window mode's actions (Multi-window's under the "m_" keys); the window-mode condition is
        // gone (LEGACY_MODES converts it).
        int[] windowModes={PerAppAutomationSettings.SINGLE,PerAppAutomationSettings.MULTI};
        for(ConnectAutomation.Trigger trigger:ConnectAutomation.Trigger.values()){
            add(PerAppAutomationSettings.STORE,trigger.key(ConnectAutomation.K_ON),Kind.BOOLEAN,"",0,0);
            for(int mode:windowModes){
                add(PerAppAutomationSettings.STORE,trigger.key(ConnectAutomation.K_OPEN,mode),Kind.INTEGER,"",ConnectAutomation.NOTHING,ConnectAutomation.APP_DRAWER);
                add(PerAppAutomationSettings.STORE,trigger.key(ConnectAutomation.K_GESTURE,mode),Kind.INTEGER,"",-1,8);
                add(PerAppAutomationSettings.STORE,trigger.key(ConnectAutomation.K_APP,mode),Kind.AUTOMATION_TARGET,"",0,0);
                add(PerAppAutomationSettings.STORE,trigger.key(ConnectAutomation.K_SKIP,mode),Kind.BOOLEAN,"",0,0);
                if (mode == PerAppAutomationSettings.SINGLE) {
                    add(PerAppAutomationSettings.STORE,trigger.key(ConnectAutomation.K_BRING_FORWARD,mode),Kind.BOOLEAN,"",0,0);
                    add(PerAppAutomationSettings.STORE,trigger.key(ConnectAutomation.K_CLOSE_OTHERS,mode),Kind.PACKAGE,"",0,0);
                }
                add(PerAppAutomationSettings.STORE,trigger.key(ConnectAutomation.K_SKIP_APP,mode),Kind.BOOLEAN,"",0,0);
                if (trigger == ConnectAutomation.Trigger.MODE3D_START)
                    add(PerAppAutomationSettings.STORE,trigger.key(ConnectAutomation.K_AI3D,mode),Kind.BOOLEAN,"",0,0);
                add(PerAppAutomationSettings.STORE,trigger.key(ConnectAutomation.K_SKIP_DRAWER,mode),Kind.BOOLEAN,"",0,0);
            }
        }
        for (int i = 1; i < ConnectAutomation.MAX_APPS; i++)
            add(PerAppAutomationSettings.STORE, ConnectAutomation.extraAppKey(i), Kind.AUTOMATION_TARGET, "", 0, 0);
        // "Wait before running": per app and per display trigger (before, after gesture mode, after the app).
        // In seconds under new keys; 936's index keys are converted (LEGACY_WAITS) and Pause media is retired.
        // Per window mode (WAIT_KEYS has the Multi-window gesture wait).
        for(String key:PerAppAutomationSettings.WAIT_KEYS)add(PerAppAutomationSettings.STORE,key,Kind.AUTOMATION_RULES,"",0,0);
        for(ConnectAutomation.Trigger trigger:ConnectAutomation.Trigger.values())
            for(int mode:windowModes)
                // The wait after gesture mode is retired (an older backup's is folded into the wait before
                // running on restore); the wait after Show is new.
                for(String suffix:new String[]{ConnectAutomation.K_WAIT,ConnectAutomation.K_WAIT_GESTURE,ConnectAutomation.K_WAIT_APP,ConnectAutomation.K_WAIT_SHOW})
                    add(PerAppAutomationSettings.STORE,trigger.key(suffix,mode),Kind.INTEGER,"",0,AutomationWait.MAX_SECONDS);
        // "Go to desktop first" per display trigger (Multi-window only). Recenter view and the
        // waits after it and after Go to desktop (Multi-window only too), and fan mode (the same in both modes).
        for(ConnectAutomation.Trigger trigger:ConnectAutomation.Trigger.values()){
            add(PerAppAutomationSettings.STORE,trigger.key(ConnectAutomation.K_DESKTOP),Kind.BOOLEAN,"",0,0);
            add(PerAppAutomationSettings.STORE,trigger.key(ConnectAutomation.K_RECENTER),Kind.BOOLEAN,"",0,0);
            for(String suffix:new String[]{ConnectAutomation.K_WAIT_DESKTOP,ConnectAutomation.K_WAIT_RECENTER})
                add(PerAppAutomationSettings.STORE,trigger.key(suffix),Kind.INTEGER,"",0,AutomationWait.MAX_SECONDS);
            add(PerAppAutomationSettings.STORE,trigger.key(ConnectAutomation.K_FAN),Kind.INTEGER,"",-1,2);
        }
        // Switched-off Automations are portable; the "Last triggered" history stays on this Pod.
        add(PerAppAutomationSettings.STORE,PerAppAutomationSettings.TURNED_OFF,Kind.TURNED_OFF,"",0,0);
        // Automation names (a display trigger's, and app rules' in one set).
        for(ConnectAutomation.Trigger trigger:ConnectAutomation.Trigger.values())
            add(PerAppAutomationSettings.STORE,trigger.key(AutomationNames.K_NAME),Kind.AUTOMATION_NAME,"",0,0);
        add(PerAppAutomationSettings.STORE,AutomationNames.APP_NAMES,Kind.AUTOMATION_NAMES,"",0,0);
        // App groups (their apps, Smart folder, actions and on/off) and the group actions apps skip.
        add(AutomationGroups.STORE,AutomationGroups.GROUPS,Kind.GROUPS,"",0,0);
        add(AutomationGroups.STORE,AutomationGroups.SKIPS,Kind.GROUP_SKIPS,"",0,0);
        // "If it starts again before it's done" (apps' own, groups', display triggers') and the connect
        // automation's "Also run at Pod startup". Which Pod start last ran it stays on this Pod.
        add(PerAppAutomationSettings.STORE,PerAppAutomationSettings.RUN_CHOICES,Kind.RUN_CHOICES,"",0,0);
        add(AutomationGroups.STORE,AutomationGroups.LET_FINISH,Kind.GROUP_LET_FINISH,"",0,0);
        // "When you leave the app" for apps' and groups' gesture modes, per window mode.
        add(PerAppAutomationSettings.STORE,CompanionApps.KEY,Kind.COMPANIONS,"",0,0);
        // "When the app closes": the apps to open per window mode (their waits are in WAIT_KEYS) and the other
        // actions (Go to desktop, Recenter view, Show, gesture mode, fan mode, close companion apps).
        add(PerAppAutomationSettings.STORE,AppCloseAutomations.APPS,Kind.CLOSE_APPS,"",0,0);
        add(PerAppAutomationSettings.STORE,AppCloseAutomations.APPS_MULTI,Kind.CLOSE_APPS,"",0,0);
        add(PerAppAutomationSettings.STORE,AppCloseAutomations.STEPS,Kind.CLOSE_STEPS,"",0,0);
        // App groups' close actions (when a group's last open app closes), a row per group and window mode.
        add(AutomationGroups.STORE,AutomationGroups.CLOSES,Kind.GROUP_CLOSES,"",0,0);
        // When the external display disconnects: on/off, close the glasses' apps and its wait, what the Pod shows.
        add(PerAppAutomationSettings.STORE,DisconnectAutomation.K_ON,Kind.BOOLEAN,"",0,0);
        add(PerAppAutomationSettings.STORE,DisconnectAutomation.K_CLOSE,Kind.BOOLEAN,"",0,0);
        add(PerAppAutomationSettings.STORE,DisconnectAutomation.K_WAIT,Kind.INTEGER,"",0,AutomationWait.MAX_SECONDS);
        add(PerAppAutomationSettings.STORE,DisconnectAutomation.K_SHOW,Kind.DISCONNECT_SHOW,"",0,0);
        add(PerAppAutomationSettings.STORE,GestureLeave.SINGLE_KEY,Kind.GESTURE_LEAVE,"",0,0);
        add(PerAppAutomationSettings.STORE,GestureLeave.MULTI_KEY,Kind.GESTURE_LEAVE,"",0,0);
        for(ConnectAutomation.Trigger trigger:ConnectAutomation.Trigger.values())
            add(PerAppAutomationSettings.STORE,trigger.key(ConnectAutomation.K_LET_FINISH),Kind.BOOLEAN,"",0,0);
        add(PerAppAutomationSettings.STORE,ConnectAutomation.Trigger.CONNECT.key(ConnectAutomation.K_AT_BOOT),Kind.BOOLEAN,"",0,0);
        add(DrawerFolders.STORE,DrawerFolders.KEY,Kind.DRAWER_FOLDERS,"",0,0);
        // App drawer favorites, hidden apps, drawer-only names and view choices. The list of
        // recently opened apps is usage history and is deliberately not backed up.
        add(DrawerPrefs.STORE,DrawerPrefs.FAVORITES,Kind.PACKAGE_LIST,"",0,0);
        add(DrawerPrefs.STORE,DrawerPrefs.HIDDEN,Kind.PACKAGE_SET,"",0,0);
        add(DrawerPrefs.STORE,DrawerPrefs.NAMES,Kind.DRAWER_NAMES,"",0,0);
        for(String key:new String[]{DrawerPrefs.SORT,DrawerPrefs.ICON_SIZE,DrawerPrefs.LABELS})add(DrawerPrefs.STORE,key,Kind.INTEGER,"",0,2);
        add(DrawerPrefs.STORE,DrawerPrefs.CONTENT,Kind.INTEGER,"",0,3);
        add(DrawerPrefs.STORE,DrawerPrefs.WINDOW,Kind.INTEGER,"",-1,2);
        add(DrawerPrefs.STORE,DrawerPrefs.SHOW_RECENT,Kind.BOOLEAN,"",0,0);
        add(DrawerPrefs.STORE,DrawerPrefs.SHOW_SIZE,Kind.BOOLEAN,"",0,0);
        add(DrawerPrefs.STORE,DrawerPrefs.HIDE_KEYBOARD_OUTSIDE,Kind.BOOLEAN,"",0,0);
        add(DrawerPrefs.STORE,DrawerPrefs.SEARCH_KEYBOARD,Kind.INTEGER,"",
                DrawerPrefs.KEYBOARD_SYSTEM,DrawerPrefs.KEYBOARD_COMPACT);  // 0..3 (compact keypad)
        add(DrawerPrefs.STORE,DrawerPrefs.LAYOUT,Kind.INTEGER,"",DrawerPrefs.LAYOUT_GRID,DrawerPrefs.LAYOUT_LIST);
        add(DrawerPrefs.STORE,DrawerPrefs.CLOSE_AFTER_OPEN,Kind.INTEGER,"",DrawerPrefs.CLOSE_BOTH,DrawerPrefs.CLOSE_NEVER);
        add(DrawerPrefs.STORE,DrawerPrefs.SMART_ON,Kind.BOOLEAN,"",0,0);
        add(DrawerPrefs.STORE,DrawerPrefs.SMART_DESCRIPTIONS,Kind.BOOLEAN,"",0,0);
        add(DrawerPrefs.STORE,DrawerPrefs.SMART_HIDDEN,Kind.SMART_SET,"",0,0);
        add(DrawerPrefs.STORE,DrawerPrefs.SMART_OVERRIDES,Kind.SMART_OVERRIDES,"",0,0);
        add("toolkit_trackpad","speed",Kind.FLOAT,"",0,0);
        add(BluetoothMouseSettings.STORE,"speed",Kind.FLOAT,"",0,0);
        add(BluetoothMouseSettings.STORE,"slow_precision",Kind.BOOLEAN,"",0,0);
        add(BluetoothMouseSettings.STORE,"hold",Kind.BOOLEAN,"",0,0);
        add(BluetoothMouseSettings.STORE,"pointer_pacing",Kind.INTEGER,"",TrackpadPointerPacing.OFF,TrackpadPointerPacing.HIGH);
        // Bluetooth Input's mode and Air mouse.
        add(BluetoothMouseSettings.STORE,BluetoothMouseSettings.MODE,Kind.INTEGER,"",0,BluetoothInputMode.COUNT-1);
        add(BluetoothMouseSettings.STORE,BluetoothMouseSettings.AIR_SPEED,Kind.FLOAT,"",0,0);
        add(BluetoothMouseSettings.STORE,BluetoothMouseSettings.AIR_TOUCH,Kind.BOOLEAN,"",0,0);
        // Reader's page keys, the mode list (order, hidden) and Start in. The keys switch and D-pad's
        // single-tap OK are gone (keys are always offered; OK is always a single tap): RETIRED.
        add(BluetoothMouseSettings.STORE,BluetoothMouseSettings.READER_KEYS,Kind.INTEGER,"",BluetoothMouseSettings.READER_ARROWS,BluetoothMouseSettings.READER_PAGE_KEYS);
        add(BluetoothMouseSettings.STORE,BluetoothMouseSettings.ORDER,Kind.BT_MODES,"",0,BluetoothInputMode.COUNT);
        add(BluetoothMouseSettings.STORE,BluetoothMouseSettings.HIDDEN,Kind.BT_MODES,"",0,BluetoothInputMode.COUNT-1);
        add(BluetoothMouseSettings.STORE,BluetoothMouseSettings.START,Kind.INTEGER,"",BluetoothMouseSettings.START_LAST,BluetoothInputMode.COUNT-1);
        add("toolkit_trackpad","hold",Kind.BOOLEAN,"",0,0);
        add("toolkit_trackpad","smooth_pointer",Kind.BOOLEAN,"",0,0);
        add("toolkit_trackpad","acceleration_compensation",Kind.BOOLEAN,"",0,0);
        add("toolkit_trackpad","pointer_pacing",Kind.INTEGER,"",TrackpadPointerPacing.OFF,TrackpadPointerPacing.HIGH);
        add("toolkit_trackpad","slow_drag_assist",Kind.INTEGER,"",
                TrackpadSlowDragAssist.OFF,TrackpadSlowDragAssist.EXTREME);
        // Scrolling and acceleration. Scroll speeds use FLOAT's 0.5–4 check (the settings keep 0.5–3); the
        // acceleration strengths are 0–2 (ACCEL).
        add(BluetoothMouseSettings.STORE,BluetoothMouseSettings.SCROLL_SPEED,Kind.FLOAT,"",0,0);
        add(BluetoothMouseSettings.STORE,BluetoothMouseSettings.NATURAL,Kind.BOOLEAN,"",0,0);
        add(BluetoothMouseSettings.STORE,BluetoothMouseSettings.EXTRA,Kind.ACCEL,"",0,0);
        add(BluetoothMouseSettings.STORE,BluetoothMouseSettings.AIR_SCROLL_SPEED,Kind.FLOAT,"",0,0);
        add(BluetoothMouseSettings.STORE,BluetoothMouseSettings.AIR_NATURAL,Kind.BOOLEAN,"",0,0);
        add(BluetoothMouseSettings.STORE,BluetoothMouseSettings.AIR_ACCEL,Kind.ACCEL,"",0,0);
        add(BluetoothMouseSettings.STORE,BluetoothMouseSettings.AIR_SMOOTHING,Kind.INTEGER,"",
                BluetoothMouseSettings.AIR_SMOOTHING_OFF,BluetoothMouseSettings.AIR_SMOOTHING_MAX);
        add(BluetoothMouseSettings.STORE,BluetoothMouseSettings.AIR_INVERT_X,Kind.BOOLEAN,"",0,0);
        add(BluetoothMouseSettings.STORE,BluetoothMouseSettings.AIR_INVERT_Y,Kind.BOOLEAN,"",0,0);
        add(BluetoothMouseSettings.STORE,BluetoothMouseSettings.AIR_HOLD,Kind.BOOLEAN,"",0,0);
        add("toolkit_trackpad",TrackpadSettings.EXTRA,Kind.ACCEL,"",0,0);
        add("toolkit_trackpad",TrackpadSettings.TWO_FINGER_WHEEL,Kind.BOOLEAN,"",0,0);
        add("toolkit_trackpad",TrackpadSettings.FLUTTER_CLICKS,Kind.BOOLEAN,"",0,0);
        add(ScrollSettings.STORE,ScrollSettings.KEY_SPEED,Kind.FLOAT,"",0,0);
        add(ScrollSettings.STORE,ScrollSettings.KEY_NATURAL,Kind.BOOLEAN,"",0,0);
        add(ReaderSettings.STORE,ReaderSettings.KEY_TURN,Kind.INTEGER,"",
                ReaderGesture.LEFT_RIGHT,ReaderGesture.SCROLL);
        add(ReaderSettings.STORE,ReaderSettings.KEY_ZOOM,Kind.INTEGER,"",
                ReaderGesture.ZOOM_CONTINUOUS,ReaderGesture.ZOOM_ONE_STEP);
        for(String key:new String[]{"standby","widget_screenshot","widget_wake",PodVolumeOverlaySettings.KEY,WindowDistanceFeedbackSettings.KEY})add("toolkit_shortcut",key,Kind.BOOLEAN,"",0,0);
        add("toolkit_shortcut","screenshot_style",Kind.INTEGER,"",
                WidgetScreenshotSettings.STYLE_ROUNDED,WidgetScreenshotSettings.STYLE_POD);
        add(app,CameraStyle.KEY,Kind.INTEGER,"",CameraStyle.FULL,CameraStyle.POD);
        add("widget_display","debugging_keep_awake",Kind.BOOLEAN,"",0,0);
        add("widget_display","utilities_keep_awake",Kind.BOOLEAN,"",0,0);
        add("widget_display","remote_controls_keep_awake",Kind.BOOLEAN,"",0,0);
        add("widget_navigation","independent",Kind.BOOLEAN,"",0,0);
        add("widget_navigation","order",Kind.ORDER,"",0,0);add("widget_navigation","hidden",Kind.PAGES,"",0,0);
        // The north choice is portable; the offset depends on where the Pod is, so it stays on the device.
        add(CompassNorthSettings.STORE,CompassNorthSettings.KEY_TRUE_NORTH,Kind.BOOLEAN,"",0,0);
        // Drawn gestures (shapes, names, actions) and match strictness are portable user data.
        add(DrawGestureStore.STORE,DrawGestureStore.KEY_GESTURES,Kind.DRAW_GESTURES,"",0,0);
        // Voice commands: Offline or Online, asking before closing an app, showing what was heard, and the
        // user's own phrases (stored by command and the ID of what they open, never a name). Nothing heard is kept.
        for(String key:new String[]{VoiceCommandSettings.KEY_ONLINE,VoiceCommandSettings.KEY_ASK_CLOSE,VoiceCommandSettings.KEY_SHOW_HEARD,VoiceCommandSettings.KEY_SOUNDS})
            add(VoiceCommandSettings.FILE,key,Kind.BOOLEAN,"",0,0);
        add(VoiceCommandSettings.FILE,VoiceCommandSettings.KEY_PHRASES,Kind.VOICE_PHRASES,"",0,0);
        // IR remotes: names, templates and learned codes (the blaster and which one opened last stay on the device).
        add(IrRemotes.STORE,IrRemotes.KEY,Kind.IR_REMOTES,"",0,0);
        // Automations' "Send an IR button" steps (which learned button each automation tab sends).
        add(IrSteps.STORE,IrSteps.KEY,Kind.IR_STEPS,"",0,0);
        // Device groups: their names and which device is in each (shared by Remotes and Bluetooth Input). Which group
        // each device list shows stays on the device.
        add(DeviceGroups.STORE,DeviceGroups.GROUPS,Kind.DEVICE_GROUPS,"",0,0);
        add(DeviceGroups.STORE,DeviceGroups.MEMBERS,Kind.DEVICE_GROUP_MEMBERS,"",0,0);
        add(DrawGestureStore.STORE,DrawGestureStore.KEY_STRICTNESS,Kind.INTEGER,"",DrawGestureMatcher.STRICT,DrawGestureMatcher.VERY_STRICT);  // 0..3
        // Draw settings' result card (portable preference)
        add(DrawGestureStore.STORE,DrawGestureStore.KEY_RESULT_CARD,Kind.INTEGER,"",DrawGestureStore.RESULT_ALWAYS,DrawGestureStore.RESULT_OFF);
        add(DrawGestureStore.STORE,DrawGestureStore.KEY_LIVE_PREVIEW,Kind.BOOLEAN,"",0,0);
        add(DrawGestureStore.STORE,DrawGestureStore.KEY_LIVE_HINT,Kind.BOOLEAN,"",0,0);
        // Page indicator mode, the Wallpaper page's look and whether it is shown. The photo and its zoom and
        // position stay on the device (a restored page without the photo shows + to choose one).
        add("widget_display",PageIndicator.KEY,Kind.INTEGER,"",PageIndicator.ALWAYS,PageIndicator.OFF);
        add("widget_display",WidgetCloseButton.KEY,Kind.INTEGER,"",WidgetCloseButton.TOUCH,WidgetCloseButton.ALWAYS);
        add("widget_display",StatusRowMode.KEY,Kind.INTEGER,"",StatusRowMode.ALWAYS,StatusRowMode.OFF);
        add(app,AppPreferences.WALLPAPER_PAGE_ENABLED,Kind.BOOLEAN,"",0,0);
        add(WallpaperStore.PREFS,"fit",Kind.INTEGER,"",PodWallpaperLayout.FIT_FILL,PodWallpaperLayout.FIT_WHOLE);
        add(WallpaperStore.PREFS,"surround",Kind.INTEGER,"",PodWallpaperLayout.SURROUND_BLACK,PodWallpaperLayout.SURROUND_BLUR);
        add(WallpaperStore.PREFS,"dim",Kind.INTEGER,"",0,60);
        add(WallpaperStore.PREFS,"time_date",Kind.BOOLEAN,"",0,0);
    }
    /** Settings older backups may hold that no longer exist; restore skips them.
     *  toolkit_trackpad/tap: Tap to click, always on since 718. toolkit_pointer_test/*: Pointer test, removed in 825.
     *  allow_standalone_gestures: the retired standalone-gesture override (ignored for a while; 830 stops saving it).
     *  disconnect_pause_media / disconnect_pause_wait: Pause media on disconnect, removed in 937.
     *  toolkit_bluetooth_mouse/keys, /dpad_ok: Bluetooth Input's keys switch and single-tap OK, removed in 965. */
    private static final Set<String> RETIRED=Set.of("toolkit_trackpad/tap","toolkit_pointer_test/speed",
            "toolkit_pointer_test/click_test","inair_os_toolkit/allow_standalone_gestures",
            "inair_os_toolkit/sketch_eraser_selected",
            PerAppAutomationSettings.STORE+"/"+ConnectAutomation.RETIRED_PAUSE,
            PerAppAutomationSettings.STORE+"/"+ConnectAutomation.RETIRED_PAUSE_WAIT,
            BluetoothMouseSettings.STORE+"/"+BluetoothMouseSettings.RETIRED_KEYS,
            BluetoothMouseSettings.STORE+"/"+BluetoothMouseSettings.RETIRED_DPAD_OK);
    /** 936's waits (indexes into AutomationWait.LEGACY_SECONDS) and the settings that now hold them in seconds
     *  (936's one per-app wait goes to both the gesture mode and the "when it opens" waits). */
    private static final Map<String,String[]> LEGACY_WAITS=legacyWaits();
    private static Map<String,String[]> legacyWaits(){
        Map<String,String[]> map=new LinkedHashMap<>();
        String store=PerAppAutomationSettings.STORE+"/";
        String[] appTargets=new String[AutomationWait.LEGACY_APP_WAIT_TARGETS.length];
        for(int i=0;i<appTargets.length;i++)appTargets[i]=store+AutomationWait.LEGACY_APP_WAIT_TARGETS[i];
        map.put(store+PerAppAutomationSettings.LEGACY_WAIT,appTargets);
        for(ConnectAutomation.Trigger trigger:ConnectAutomation.Trigger.values())
            for(String[] pair:AutomationWait.LEGACY_TRIGGER_KEYS)map.put(store+trigger.key(pair[0]),new String[]{store+trigger.key(pair[1])});
        return Collections.unmodifiableMap(map);
    }
    /** A 936 wait from an older backup in 937's form (seconds; a set of "package, unit separator, seconds"). */
    private static Object legacyWaitValue(String id,Object value)throws Invalid {
        if(value==null)return null;
        if(id.endsWith("/"+PerAppAutomationSettings.LEGACY_WAIT)){
            Set<String> converted=value instanceof Set<?> set?AutomationWait.convertLegacyAppWaits(set):null;
            if(converted==null)throw new Invalid("Invalid settings backup. Nothing was restored.");
            return Collections.unmodifiableSet(new LinkedHashSet<>(converted));
        }
        if(!(value instanceof Integer index)||index<0||index>=AutomationWait.LEGACY_SECONDS.length)
            throw new Invalid("Invalid settings backup. Nothing was restored.");
        return AutomationWait.fromLegacyIndex(index);
    }
    /**
     * The window-mode settings before 945 (an app's layout modes, AI 3D's own and default modes, the 3D
     * triggers' condition). A backup that has them, or no Multi-window layouts at all, is in the older form: restore
     * writes them back as they were and converts the rules (PerAppAutomationSettings.migrateWindowModes).
     */
    private static final Map<String,String> LEGACY_MODES=legacyModes();
    private static final String MODES_MARKER=PerAppAutomationSettings.STORE+"/"+PerAppAutomationSettings.LAYOUT_MULTI;
    private static Map<String,String> legacyModes(){
        Map<String,String> map=new LinkedHashMap<>();
        map.put(PerAppAutomationSettings.STORE+"/"+PerAppAutomationSettings.LAYOUT_SCOPE,PerAppAutomationSettings.LAYOUT_SCOPE);
        map.put(Ai3dSettings.STORE+"/"+Ai3dSettings.KEY_APP_SCOPES,Ai3dSettings.KEY_APP_SCOPES);
        map.put(Ai3dSettings.STORE+"/"+Ai3dSettings.KEY_WINDOW_SCOPE,Ai3dSettings.KEY_WINDOW_SCOPE);
        for(ConnectAutomation.Trigger trigger:ConnectAutomation.Trigger.values())if(trigger.scoped())
            map.put(PerAppAutomationSettings.STORE+"/"+trigger.key(ConnectAutomation.K_SCOPE),ConnectAutomation.K_SCOPE);
        return Collections.unmodifiableMap(map);
    }
    private static Object legacyModeValue(String id,Object value)throws Invalid {
        if(value==null)return null;
        String key=LEGACY_MODES.get(id);
        boolean valid=key.equals(ConnectAutomation.K_SCOPE)?value instanceof Integer scope
                &&scope>=PerAppAutomationSettings.BOTH&&scope<=PerAppAutomationSettings.MULTI
                :key.equals(Ai3dSettings.KEY_WINDOW_SCOPE)?value instanceof Integer scope&&Ai3dWindowScope.valid(scope)
                :value instanceof Set<?> set&&PerAppAutomationSettings.validModes(set,key);
        if(!valid)throw new Invalid("A setting in this backup is invalid. Nothing was restored.");
        return value;
    }
    private static void add(String store,String key,Kind kind,String choices,int min,int max){SPECS.put(store+"/"+key,new Spec(store,key,kind,choices,min,max));}
    static final class Invalid extends Exception {Invalid(String message){super(message);}}
    static final class Snapshot {
        private final Map<String,Object> values;
        /** An older backup's window-mode settings (LEGACY_MODES ids), and whether it is in the older form. */
        private final Map<String,Object> legacyModes;
        private final boolean olderModes;
        Snapshot(Map<String,Object> values){this(values,Map.of(),false);}
        Snapshot(Map<String,Object> values,Map<String,Object> legacyModes,boolean olderModes){
            this.values=Collections.unmodifiableMap(new LinkedHashMap<>(values));
            this.legacyModes=Collections.unmodifiableMap(new LinkedHashMap<>(legacyModes));
            this.olderModes=olderModes;
        }
        String shortcutReview() {
            Set<String> targets = new LinkedHashSet<>();
            for (Map.Entry<String,Object> entry : values.entrySet()) {
                Spec spec = SPECS.get(entry.getKey());
                if (spec == null || spec.kind() != Kind.AUTOMATION_TARGET
                        || !(entry.getValue() instanceof String value) || !ConnectAutomation.shortcut(value)) continue;
                LaunchTarget target = LaunchTarget.parse(value);
                if (target != null) targets.add(target.packageName + " / " + target.name.replaceAll("\\p{Cf}", ""));
            }
            if (targets.isEmpty()) return "";
            return "\n\nThese shortcuts can run automatically when their display trigger fires:\n"
                    + String.join("\n", targets);
        }
        int count(){return values.size();}
        String warning(){return Integer.valueOf(2).equals(values.get("inair_os_toolkit/previous_window_policy"))
                ?"\n\nWarning: automatic previous-window closing will be enabled. Unsaved work or playback may be lost.":"";}
        String fanWarning(){
            Object value=values.get(PerAppAutomationSettings.STORE+"/"+PerAppAutomationSettings.FAN);
            Object idle=values.get(PerAppAutomationSettings.STORE+"/"+PerAppAutomationSettings.FAN_IDLE);
            Object closing=values.get(PerAppAutomationSettings.STORE+"/"+AppCloseAutomations.STEPS);
            Object groupClosing=values.get(AutomationGroups.STORE+"/"+AutomationGroups.CLOSES);
            Object groupRows=values.get(AutomationGroups.STORE+"/"+AutomationGroups.GROUPS);
            boolean reduced=idle instanceof Integer mode&&mode>0
                    || value instanceof Set<?> fans&&PerAppAutomationSettings.decodeModes(fans,
                    PerAppAutomationSettings.FAN).values().stream().anyMatch(mode->mode>0)
                    || closing instanceof Set<?> steps&&AppCloseAutomations.reducesFan(steps)
                    || groupClosing instanceof Set<?> rows&&AutomationGroups.closesReduceFan(rows)
                    || groupRows instanceof Set<?> stored&&AutomationGroups.opensReduceFan(stored);
            return reduced ?"\n\nSilent or Off fan settings reduce cooling on a Pod with a fan.":"";
        }
        String summary(){
            Set<String> groups=new LinkedHashSet<>();
            for(String id:values.keySet()){
                Spec spec=SPECS.get(id);
                if(spec.store.equals(Ai3dSettings.STORE))groups.add("Per-app AI 3D rules");
                else if(spec.store.equals(WindowPositionSettings.STORE))groups.add("Per-app window position");
                else if(spec.store.equals(AutomationGroups.STORE))groups.add("App groups");
                else if(spec.store.equals(PerAppAutomationSettings.STORE))groups.add("Per-app Multi-window layouts and AI 3D rules, fan rules, gesture modes, recenter and fullscreen rules, what opens when an app closes, waits, the external display and 3D display mode automations (both window modes), automation names, the run popup and on/off switches");
                else if(spec.store.equals("toolkit_trackpad"))groups.add("Trackpad");
                else if(spec.store.equals(BluetoothMouseSettings.STORE))groups.add("Bluetooth Input");
                else if(spec.store.equals(CompassNorthSettings.STORE))groups.add("Compass");
                else if(spec.store.equals(DrawGestureStore.STORE))groups.add("Draw gestures");
                else if(spec.store.equals(ReaderSettings.STORE))groups.add("Reader");
                else if(spec.store.equals(ScrollSettings.STORE))groups.add("Scroll");
                else if(spec.key.startsWith("voice_"))groups.add("Voice commands");
                else if(spec.store.equals(IrRemotes.STORE))groups.add("IR remotes and their learned buttons");
                else if(spec.store.equals(IrSteps.STORE))groups.add("Automations' IR buttons");
                else if(spec.store.equals(DeviceGroups.STORE))groups.add("Device groups");
                else if(spec.key.startsWith("app_drawer")||spec.store.equals(DrawerPrefs.STORE))groups.add("App drawer");
                else if(spec.key.contains("window")&&!spec.key.equals(WindowDistanceFeedbackSettings.KEY))groups.add("Window preferences and app assignments");
                else if(spec.key.startsWith("sketch"))groups.add("Sketchpad appearance");
                else if(spec.store.startsWith("widget_")||spec.key.contains("widget")||spec.key.equals("time_tools_enabled")||spec.key.startsWith("usb_camera"))groups.add("Widget layout and preferences");
                else groups.add("Gesture, feedback and button preferences");
            }
            return String.join("\n",groups);
        }
    }
    static Snapshot capture(Context context)throws Invalid {
        // 936's waits move to their seconds settings first, so a backup (or a rollback copy) has them.
        AutomationWait.migrate(context.getSharedPreferences(PerAppAutomationSettings.STORE,Context.MODE_PRIVATE));
        PerAppAutomationSettings.migrateWindowModes(context);  // And the rules to their window modes
        Map<String,Object> values=new LinkedHashMap<>();
        try{for(var entry:SPECS.entrySet())if(!entry.getKey().equals(LEGACY_RECENTER_KEY))
            values.put(entry.getKey(),read(context,entry.getValue()));}
        catch(RuntimeException invalid){throw new Invalid("A saved setting could not be backed up. Check your settings and try again.");}
        validate(values);return new Snapshot(values);
    }
    private static Object read(Context c,Spec s){
        SharedPreferences p=c.getSharedPreferences(s.store,Context.MODE_PRIVATE);if(!p.contains(s.key))return null;
        return switch(s.kind){
            case BOOLEAN->p.getBoolean(s.key,false);case INTEGER,DISCONNECT_SHOW->p.getInt(s.key,0);case FLOAT,DISTANCE,ACCEL->p.getFloat(s.key,2f);
            case PAGES,RULES,AI3D_RULES,POSITION_RULES,AUTOMATION_RULES,MODE_SET,DRAWER_FOLDERS,PACKAGE_SET,DRAWER_NAMES,SMART_SET,SMART_OVERRIDES,TURNED_OFF,AUTOMATION_NAMES,GROUPS,GROUP_SKIPS,RUN_CHOICES,GROUP_LET_FINISH,GESTURE_LEAVE,COMPANIONS,CLOSE_APPS,CLOSE_STEPS,GROUP_CLOSES->Collections.unmodifiableSet(new LinkedHashSet<>(p.getStringSet(s.key,Collections.emptySet())));
            default->p.getString(s.key,"");
        };
    }
    static byte[] encode(Snapshot snapshot)throws Invalid {
        try{JSONObject settings=new JSONObject();for(var entry:snapshot.values.entrySet()){
            Object value=portableValue(SPECS.get(entry.getKey()),entry.getValue());
            if(value instanceof Set<?> set){List<String> ordered=new ArrayList<>();for(Object v:set)ordered.add((String)v);Collections.sort(ordered);value=new JSONArray(ordered);}
            // 871 encoded an unset preview as null (off). New exports always carry the effective choice.
            if(value==null&&DRAW_PREVIEW_ID.equals(entry.getKey()))value=true;
            settings.put(entry.getKey(),value==null?JSONObject.NULL:value);
        }
            byte[] data=new JSONObject().put("format",FORMAT).put("schema",1).put("settings",settings).toString(2).getBytes(StandardCharsets.UTF_8);
            if(data.length>MAX_BYTES)throw new Invalid("Too many settings to back up.");return data;
        }catch(org.json.JSONException bad){throw new Invalid("Could not prepare the settings backup.");}
    }
    static Snapshot decode(byte[] bytes)throws Invalid {
        if(bytes==null||bytes.length==0||bytes.length>MAX_BYTES)throw new Invalid("Choose a valid settings backup smaller than 2 MB.");
        try{
            String text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            int depth=0;boolean quote=false,escape=false;
            for(char ch:text.toCharArray()){if(quote){if(escape)escape=false;else if(ch=='\\')escape=true;else if(ch=='"')quote=false;}
                else if(ch=='"')quote=true;else if(ch=='{'||ch=='['){if(++depth>5)throw new Invalid("Invalid settings backup.");}else if(ch=='}'||ch==']'){if(--depth<0)throw new Invalid("Invalid settings backup.");}}
            if(quote||depth!=0)throw new Invalid("Invalid settings backup.");
            JSONTokener tokener=new JSONTokener(text);Object parsed=tokener.nextValue();
            if(!(parsed instanceof JSONObject root)||tokener.nextClean()!=0||root.length()!=3||!FORMAT.equals(root.opt("format"))
                    ||!(root.opt("schema") instanceof Integer version)||version!=1||!(root.opt("settings") instanceof JSONObject settings))throw new Invalid("This file is not a supported INAIR OS Toolkit settings backup.");
            Map<String,Object> values=new LinkedHashMap<>();
            Map<String,Object> legacy=new LinkedHashMap<>();
            Map<String,Object> legacyModes=new LinkedHashMap<>();
            var keys=settings.keys();while(keys.hasNext()){
                String id=keys.next();if(RETIRED.contains(id))continue;
                if(LEGACY_MODES.containsKey(id)){
                    // Kept aside; restore writes them back for the conversion.
                    Object value=settings.get(id);if(value==JSONObject.NULL)value=null;
                    if(value instanceof JSONArray list){
                        if(list.length()>512)throw new Invalid("Invalid settings list.");
                        Set<String> set=new LinkedHashSet<>();for(int i=0;i<list.length();i++){Object item=list.get(i);if(!(item instanceof String s)||!set.add(s))throw new Invalid("Invalid settings list.");}value=Collections.unmodifiableSet(set);
                    }
                    legacyModes.put(id,legacyModeValue(id,value));continue;
                }
                if(LEGACY_WAITS.containsKey(id)){
                    // Kept aside; a backup with the newer setting too keeps that one.
                    Object value=settings.get(id);if(value==JSONObject.NULL)value=null;
                    if(value instanceof JSONArray list){
                        if(list.length()>512)throw new Invalid("Invalid settings list.");
                        Set<String> set=new LinkedHashSet<>();for(int i=0;i<list.length();i++){Object item=list.get(i);if(!(item instanceof String s)||!set.add(s))throw new Invalid("Invalid settings list.");}value=set;
                    }
                    legacy.put(id,legacyWaitValue(id,value));continue;
                }
                Spec spec=SPECS.get(id);if(spec==null)throw new Invalid("The backup contains unsupported settings. Nothing was restored.");
                Object value=settings.get(id);if(value==JSONObject.NULL)value=null;
                if(value==null&&DRAW_PREVIEW_ID.equals(id))value=false;
                if(value instanceof JSONArray list){
                    // Close actions have a row per app and window mode.
                    if(list.length()>(spec.kind==Kind.CLOSE_STEPS?2*WindowPositionRules.MAX_RULES:512))throw new Invalid("Invalid settings list.");
                    Set<String> set=new LinkedHashSet<>();for(int i=0;i<list.length();i++){Object item=list.get(i);if(!(item instanceof String s)||!set.add(s))throw new Invalid("Invalid settings list.");}value=Collections.unmodifiableSet(set);
                }
                values.put(id,portableValue(spec,value));
            }
            for(var entry:legacy.entrySet())for(String target:LEGACY_WAITS.get(entry.getKey()))values.putIfAbsent(target,entry.getValue());
            if(values.isEmpty())throw new Invalid("This backup has no settings to restore.");validate(values);
            // A backup made before 945 has no Multi-window layouts (or has the older window-mode settings).
            return new Snapshot(values,legacyModes,!settings.has(MODES_MARKER)||!legacyModes.isEmpty());
        }catch(Invalid safe){throw safe;}catch(Exception bad){throw new Invalid("Invalid settings backup. Nothing was restored.");}
    }
    private static Object portableValue(Spec spec,Object value) {
        return spec.kind==Kind.REMAP&&value instanceof String action
                ? AppPreferences.normalizeRemap(spec.key,action) : value;
    }

    private static void validate(Map<String,Object> values)throws Invalid {
        for(var entry:values.entrySet()){
            Spec s=SPECS.get(entry.getKey());boolean valid=s!=null;
            Object v=valid?portableValue(s,entry.getValue()):entry.getValue();
            if(v!=null&&valid)valid=switch(s.kind){
                case BOOLEAN->v instanceof Boolean;
                case INTEGER->v instanceof Integer i&&i>=s.minimum&&i<=s.maximum
                        &&(!(entry.getKey().equals("toolkit_trackpad/pointer_pacing")
                        ||entry.getKey().equals(BluetoothMouseSettings.STORE+"/pointer_pacing"))
                        ||TrackpadPointerPacing.isValidSetting(i));
                case FLOAT->v instanceof Number n&&Float.isFinite(n.floatValue())&&n.doubleValue()>=.5&&n.doubleValue()<=4;
                case ACCEL->v instanceof Number n&&Float.isFinite(n.floatValue())&&n.doubleValue()>=0&&n.doubleValue()<=2;
                case DISTANCE->v instanceof Number n&&WindowSceneControl.valid(n.floatValue());
                case ENUM,REMAP->v instanceof String str&&java.util.Arrays.asList(s.choices.split(",")).contains(str);
                case PACKAGE->v instanceof String str&&(str.isEmpty()||packageName(str));
                case ORDER->v instanceof String str&&order(str);
                case BT_MODES->v instanceof String str&&BluetoothInputMode.validList(str,s.maximum());
                case PAGES->v instanceof Set<?> set&&pages(set)&&(!s.store.equals("widget_navigation")||!set.contains("8"));
                case RULES->v instanceof Set<?> set&&rules(set);
                case AI3D_RULES->v instanceof Set<?> set&&Ai3dRules.valid(set);
                case POSITION_RULES->v instanceof Set<?> set&&WindowPositionRules.valid(set);
                case AUTOMATION_RULES->v instanceof Set<?> set&&PerAppAutomationSettings.validModes(set,s.key);
                case MODE_ORDER->v instanceof String str&&GestureModeOrder.validEncodedOrder(str);
                case MODE_SET->v instanceof Set<?> set&&GestureModeOrder.validHidden(set)
                        &&(!s.key.equals(GestureModeSettings.KEY_OPTED_IN)||GestureModeSettings.VISIBILITY_MARKERS.containsAll(set));
                case DRAW_GESTURES->v instanceof String str&&DrawGestureStore.validEncoded(str);
                case VOICE_PHRASES->v instanceof String str&&VoiceCommandSettings.validEncoded(str);
                case IR_REMOTES->v instanceof String str&&IrRemotes.validEncoded(str);
                case IR_STEPS->v instanceof String str&&IrSteps.validEncoded(str);
                case DEVICE_GROUPS->v instanceof String str&&DeviceGroups.validGroups(str);
                case DEVICE_GROUP_MEMBERS->v instanceof String str&&DeviceGroups.validMembers(str);
                case AUTOMATION_TARGET->v instanceof String str&&ConnectAutomation.validTarget(str);
            case LAUNCH_TARGET->v instanceof String str&&(LaunchTarget.validStored(str)||RemoteShortcut.valid(str));  // Or a learned IR button or device-local remote reference
                case DRAWER_FOLDERS->v instanceof Set<?> set&&DrawerFolders.valid(set);
                case PACKAGE_LIST->v instanceof String str&&DrawerPrefs.validList(str);
                case PACKAGE_SET->v instanceof Set<?> set&&DrawerPrefs.validSet(set);
                case DRAWER_NAMES->v instanceof Set<?> set&&DrawerPrefs.validNames(set);
                case SMART_SET->v instanceof Set<?> set&&DrawerSmartFolders.validHidden(set);
                case SMART_OVERRIDES->v instanceof Set<?> set&&DrawerSmartFolders.validOverrides(set);
                case TURNED_OFF->v instanceof Set<?> set&&PerAppAutomationSettings.validTurnedOff(set);
                case AUTOMATION_NAME->v instanceof String str&&(str.isEmpty()||AutomationNames.valid(str));
                case AUTOMATION_NAMES->v instanceof Set<?> set&&AutomationNames.validAppNames(set);
                case GROUPS->v instanceof Set<?> set&&AutomationGroups.valid(set);
                case GROUP_SKIPS->v instanceof Set<?> set&&AutomationGroups.validSkips(set);
                case RUN_CHOICES->v instanceof Set<?> set&&PerAppAutomationSettings.validRunChoices(set);
                case COMPANIONS->v instanceof Set<?> set&&CompanionApps.validRows(set);
                case CLOSE_APPS->v instanceof Set<?> set&&AppCloseAutomations.validRows(set);
                case CLOSE_STEPS->v instanceof Set<?> set&&AppCloseAutomations.validStepRows(set);
                case GROUP_CLOSES->v instanceof Set<?> set&&AutomationGroups.validCloses(set);
                case DISCONNECT_SHOW->v instanceof Integer i&&DisconnectAutomation.validShow(i);
            case GESTURE_LEAVE->v instanceof Set<?> set&&GestureLeave.valid(set);
                case GROUP_LET_FINISH->v instanceof Set<?> set&&AutomationGroups.validLetFinish(set);
            };
            if(!valid)throw new Invalid("A setting in this backup is invalid. Nothing was restored.");
        }
    }
    private static boolean packageName(String s){return s.length()<=250&&s.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+");}
    private static boolean pageToken(String s){return s.matches("0|[1-9][0-9]?")&&Integer.parseInt(s)<WidgetPages.COUNT;}
    private static boolean pages(Set<?> set){for(Object v:set)if(!(v instanceof String s)||!pageToken(s))return false;return true;}
    private static boolean order(String s){if(s.length()>WidgetPages.COUNT*4)return false;if(s.isEmpty())return true;Set<String> seen=new LinkedHashSet<>();for(String token:s.split(",",-1))if(!pageToken(token)||!seen.add(token))return false;return true;}
    private static boolean rules(Set<?> set){if(set.size()>512)return false;Set<String> packages=new LinkedHashSet<>();for(Object value:set){if(!(value instanceof String s))return false;String[] parts=s.split("\u001f",-1);if(parts.length!=2||!packageName(parts[0])||!packages.add(parts[0])||!(Set.of("FOLLOW","PORTRAIT","LANDSCAPE","WIDE").contains(parts[1])||"ULTRAWIDE".equals(parts[1])&&InairSpaceLayout.isSpace(parts[0])))return false;}return true;}
    static boolean canRestore(Context c){return !AppPreferences.isControllerRequested(c)&&AppPreferences.getControllerState(c)==AppPreferences.ControllerState.STOPPED&&!ControlOverlayService.isRunning();}
    static synchronized void restore(Context c,Snapshot snapshot)throws Invalid {
        restore(c,snapshot,()->true);
    }
    static synchronized void restore(Context c,Snapshot snapshot,java.util.function.BooleanSupplier current)throws Invalid {
        if(!current.getAsBoolean())throw new Invalid("Restore cancelled. Settings unchanged.");
        if(!canRestore(c))throw new Invalid("Stop Toolkit service before restoring settings.");
        Map<String,Object> incoming=new LinkedHashMap<>(snapshot.values);
        // Older backups may contain this removed option. Accept the backup,
        // but clear the old preference instead of restoring invisible behavior.
        incoming.put(LEGACY_RECENTER_KEY,null);
        // A pre-1008 shared switch restores both actions even over independently edited choices.
        String storePrefix = PerAppAutomationSettings.STORE + "/";
        if (incoming.containsKey(storePrefix + PerAppAutomationSettings.OPEN_ACTIONS))
        {
            incoming.putIfAbsent(storePrefix + CompanionApps.KEY, null);
            // Backups from before 1081 have no close actions, and 1081's have no other close steps: restoring one
            // clears what it lacks, as for its other rules (a 1081 rule keeps its apps and wait).
            for (String key : new String[]{AppCloseAutomations.APPS, AppCloseAutomations.APPS_MULTI,
                    AppCloseAutomations.WAIT, AppCloseAutomations.WAIT_MULTI, AppCloseAutomations.STEPS})
                incoming.putIfAbsent(storePrefix + key, null);
            // Nor what happens when the display disconnects: Widget Deck's preferred widget again, nothing closed.
            for (String key : new String[]{DisconnectAutomation.K_ON, DisconnectAutomation.K_CLOSE,
                    DisconnectAutomation.K_WAIT, DisconnectAutomation.K_SHOW})
                incoming.putIfAbsent(storePrefix + key, null);
        }
        // A backup with automations (also one from before app groups) or app groups from before groups had close
        // actions clears theirs.
        if (incoming.containsKey(AutomationGroups.STORE + "/" + AutomationGroups.GROUPS)
                || incoming.containsKey(storePrefix + PerAppAutomationSettings.OPEN_ACTIONS))
            incoming.putIfAbsent(AutomationGroups.STORE + "/" + AutomationGroups.CLOSES, null);
        // A backup with automations from before IR steps clears theirs, as for its other actions.
        if (incoming.containsKey(storePrefix + PerAppAutomationSettings.OPEN_ACTIONS))
            incoming.putIfAbsent(IrSteps.STORE + "/" + IrSteps.KEY, null);
        String primary = storePrefix + ConnectAutomation.Trigger.CONNECT.key(ConnectAutomation.K_APP, PerAppAutomationSettings.MULTI);
        if (incoming.containsKey(primary)) {
            // Old backups of the display automation have a primary app and no additional slots.
            for (int i = 1; i < ConnectAutomation.MAX_APPS; i++)
                incoming.putIfAbsent(storePrefix + ConnectAutomation.extraAppKey(i), null);
        }

        for (ConnectAutomation.Trigger trigger : ConnectAutomation.Trigger.values()) {
            for (int mode : new int[]{PerAppAutomationSettings.SINGLE, PerAppAutomationSettings.MULTI}) {
                if (mode == PerAppAutomationSettings.SINGLE
                        && incoming.containsKey(storePrefix + trigger.key(ConnectAutomation.K_APP, mode))) {
                    incoming.putIfAbsent(storePrefix + trigger.key(ConnectAutomation.K_BRING_FORWARD, mode), null);
                    incoming.putIfAbsent(storePrefix + trigger.key(ConnectAutomation.K_CLOSE_OTHERS, mode), null);
                }
                String shared = storePrefix + trigger.key(ConnectAutomation.K_SKIP, mode);
                String app = storePrefix + trigger.key(ConnectAutomation.K_SKIP_APP, mode);
                String drawer = storePrefix + trigger.key(ConnectAutomation.K_SKIP_DRAWER, mode);
                if (incoming.containsKey(shared) && !incoming.containsKey(app) && !incoming.containsKey(drawer)) {
                    incoming.put(app, null);
                    incoming.put(drawer, null);
                }
            }
        }
        // Restore an older assignment without retaining a newer unrelated stereo destination.
        for (String id : SPECS.keySet()) if (id.endsWith("_3d") && id.startsWith("inair_os_toolkit/")
                && (id.contains("_hold_") || id.contains("_external_"))
                && (incoming.containsKey(id.substring(0, id.length()-3))
                || incoming.containsKey("inair_os_toolkit/home_external_action"))) incoming.putIfAbsent(id,null);
        // An older complete backup has only the legacy external keys. Clear any
        // newer per-mode overrides so its restored choices actually take effect.
        if(incoming.containsKey("inair_os_toolkit/home_external_action")
                && !incoming.containsKey("inair_os_toolkit/home_external_action_single")){
            for(String id:SPECS.keySet())if(id.endsWith("_single")||id.endsWith("_multi")){
                if(id.contains("_hold_")||id.contains("_external_"))incoming.put(id,null);
            }
        }
        Snapshot before=capture(c);Map<String,Object> merged=new LinkedHashMap<>(before.values);merged.putAll(incoming);validate(merged);
        // The helper takes every app's close actions at once: a restore whose rules it couldn't take isn't made.
        if(!PerAppAutomationSettings.closesFitHelper(merged.get(storePrefix+AppCloseAutomations.APPS),
                merged.get(storePrefix+AppCloseAutomations.APPS_MULTI),merged.get(storePrefix+AppCloseAutomations.WAIT),
                merged.get(storePrefix+AppCloseAutomations.WAIT_MULTI),merged.get(storePrefix+AppCloseAutomations.STEPS)))
            throw new Invalid("This backup has more close actions than Toolkit can run. Nothing was restored.");
        if(!hasVisibleContent(merged))throw new Invalid("Keep at least one content widget visible. Nothing was restored.");
        String hiddenModes=GestureModeSettings.STORE+"/"+GestureModeSettings.KEY_HIDDEN;
        String optedInModes=GestureModeSettings.STORE+"/"+GestureModeSettings.KEY_OPTED_IN;
        if((incoming.containsKey(hiddenModes)||incoming.containsKey(optedInModes))
                &&GestureModeSettings.effectiveHidden((Set<?>)merged.get(hiddenModes),(Set<?>)merged.get(optedInModes)).size()==GestureModeOrder.COUNT)
            throw new Invalid("Keep at least one custom gesture mode shown. Nothing was restored.");
        if(!current.getAsBoolean())throw new Invalid("Restore cancelled. Settings unchanged.");
        if(!canRestore(c))throw new Invalid("Stop Toolkit service before restoring settings.");
        try{
            write(c,incoming,()->current.getAsBoolean()&&canRestore(c));
            // An older backup's run order ("then wait" after gesture mode, "Fullscreen and recenter") converts
            // like an update converts it; a 947 backup has nothing to convert.
            if(!c.getSharedPreferences(PerAppAutomationSettings.STORE,Context.MODE_PRIVATE).edit()
                    .putBoolean(PerAppAutomationSettings.ORDER_MIGRATED,false).commit())
                throw new IllegalStateException("Settings commit failed");
            if(snapshot.olderModes)restoreOlderModes(c,snapshot.legacyModes);
            else PerAppAutomationSettings.migrateWindowModes(c);
        }
        catch(RuntimeException failed){try{write(c,before.values,()->true);}catch(RuntimeException ignored){}throw new Invalid("Settings could not be fully restored. Please check your settings and try again.");}
    }
    /**
     * A backup from before 945 holds each rule once with the window modes it applied in. Its window-mode settings
     * go back as they were (none: both modes, and AI 3D's old default of Single-window), then the rules are converted
     * to their window modes like an update converts them.
     */
    private static void restoreOlderModes(Context c,Map<String,Object> legacyModes){
        Map<String,SharedPreferences.Editor> editors=new LinkedHashMap<>();
        for(var entry:LEGACY_MODES.entrySet()){
            String id=entry.getKey();
            String store=id.substring(0,id.indexOf('/'));
            String stored=id.substring(store.length()+1);
            SharedPreferences.Editor edit=editors.computeIfAbsent(store,k->c.getSharedPreferences(k,Context.MODE_PRIVATE).edit());
            Object value=legacyModes.get(id);
            if(value==null)edit.remove(stored);
            else if(value instanceof Integer number)edit.putInt(stored,number);
            else{@SuppressWarnings("unchecked") Set<String> set=(Set<String>)value;edit.putStringSet(stored,new LinkedHashSet<>(set));}
        }
        editors.computeIfAbsent(PerAppAutomationSettings.STORE,k->c.getSharedPreferences(k,Context.MODE_PRIVATE).edit())
                .putBoolean(PerAppAutomationSettings.MODES_MIGRATED,false);
        for(SharedPreferences.Editor edit:editors.values())if(!edit.commit())throw new IllegalStateException("Settings commit failed");
        PerAppAutomationSettings.migrateWindowModes(c);
    }
    /** Evaluate the same grouped roots the restored preferences will expose. */
    static boolean hasVisibleContent(Map<String,Object> values) {
        @SuppressWarnings("unchecked") Set<String> hidden=(Set<String>)values.get("inair_os_toolkit/hidden_widget_pages");
        if(hidden==null)hidden=Collections.emptySet();
        String order=(String)values.get("inair_os_toolkit/widget_page_order");
        Object preferredValue=values.get("inair_os_toolkit/home_widget_page");
        int preferred=preferredValue instanceof Integer id?id:0;
        boolean explicitPodSettings=WidgetPageGroups.explicitPodSettings(order,hidden,preferred);
        hidden=WidgetPageGroups.hidden(hidden,WidgetPageGroups.explicit(order,hidden,preferred));
        hidden=WidgetPageGroups.hiddenPodSettings(hidden,explicitPodSettings);
        for(int id=0;id<WidgetPages.COUNT;id++)if(WidgetPages.isDeckPage(id)
                &&id!=WidgetPages.SHORTCUTS&&!hidden.contains(""+id)
                &&(id!=6||!Boolean.FALSE.equals(values.get("inair_os_toolkit/android_widget_page_enabled")))
                &&(id!=WidgetPages.CAMERA||!Boolean.FALSE.equals(values.get("inair_os_toolkit/usb_camera_page_enabled")))
                // Wallpaper is shown by default; a restored page without a photo shows + Choose photo.
                &&(id!=WidgetPages.WALLPAPER||!Boolean.FALSE.equals(values.get("inair_os_toolkit/"+AppPreferences.WALLPAPER_PAGE_ENABLED)))
                &&(id!=7||!Boolean.FALSE.equals(values.get("inair_os_toolkit/time_tools_enabled"))
                    &&(values.get("inair_os_toolkit/time_tools_enabled")!=null||!hidden.contains("0"))))return true;
        return false;
    }
    /** Reset only the explicit portable allowlist; private/device setup is never enumerated. */
    static synchronized void resetPortable(Context c)throws Invalid {
        resetPortable(c,()->true);
    }
    static synchronized void resetPortable(Context c,java.util.function.BooleanSupplier current)throws Invalid {
        if(!current.getAsBoolean())throw new Invalid("Reset cancelled. Settings unchanged.");
        if(!canRestore(c))throw new Invalid("Stop Toolkit service before resetting settings.");
        Snapshot before=capture(c);
        Map<String,Object> defaults=new LinkedHashMap<>();
        for(String id:SPECS.keySet())defaults.put(id,null);
        defaults.put(DRAW_PREVIEW_ID,true);
        if(!current.getAsBoolean())throw new Invalid("Reset cancelled. Settings unchanged.");
        if(!canRestore(c))throw new Invalid("Stop Toolkit service before resetting settings.");
        try{write(c,defaults,()->current.getAsBoolean()&&canRestore(c));}
        catch(RuntimeException failed){
            try{write(c,before.values,()->true);}catch(RuntimeException ignored){}
            throw new Invalid("Settings could not be fully reset. Please check your settings and try again.");
        }
        RemoteShortcut.clear(c);
        IrExtStore.clear(c.getNoBackupFilesDir());
    }
    private static void write(Context c,Map<String,Object> values,java.util.function.BooleanSupplier current){
        AutomationWait.migrate(c.getSharedPreferences(PerAppAutomationSettings.STORE,Context.MODE_PRIVATE));
        Map<String,SharedPreferences.Editor> editors=new LinkedHashMap<>();
        for(var entry:values.entrySet()){
            Spec s=SPECS.get(entry.getKey());SharedPreferences.Editor edit=editors.computeIfAbsent(s.store,k->c.getSharedPreferences(k,Context.MODE_PRIVATE).edit());Object value=entry.getValue();
            if(value==null)edit.remove(s.key);else switch(s.kind){
                case BOOLEAN->edit.putBoolean(s.key,(Boolean)value);case INTEGER,DISCONNECT_SHOW->edit.putInt(s.key,(Integer)value);case FLOAT,DISTANCE,ACCEL->edit.putFloat(s.key,((Number)value).floatValue());
                case PAGES,RULES,AI3D_RULES,POSITION_RULES,AUTOMATION_RULES,MODE_SET,DRAWER_FOLDERS,PACKAGE_SET,DRAWER_NAMES,SMART_SET,SMART_OVERRIDES,TURNED_OFF,AUTOMATION_NAMES,GROUPS,GROUP_SKIPS,RUN_CHOICES,GROUP_LET_FINISH,GESTURE_LEAVE,COMPANIONS,CLOSE_APPS,CLOSE_STEPS,GROUP_CLOSES->{@SuppressWarnings("unchecked") Set<String> set=(Set<String>)value;edit.putStringSet(s.key,new LinkedHashSet<>(set));}
                default->edit.putString(s.key,(String)value);
            }
        }
        for(SharedPreferences.Editor edit:editors.values())if(!current.getAsBoolean()||!edit.commit())throw new IllegalStateException("Settings commit failed");
    }
    private SettingsBackup(){}
}
