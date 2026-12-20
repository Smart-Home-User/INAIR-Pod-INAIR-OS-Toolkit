package app.inairos.toolkit;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The main page's settings search. A hand-kept list of settings, each with the page it
 * lives on and the label to look for there; a test opens every page and checks the label is
 * still found, so the list can't quietly go stale.
 *
 * Matching: the start of the name, or the start of any word in it ("dist" finds Multi-window
 * distance, "boot" finds Start on boot, "oot" finds nothing); then the same for a few extra words
 * per setting (its location and plain-language synonyms). Descriptions aren't searched: their
 * common words would match almost everything. Voice commands is also found by any command it lists, one title or
 * example at a time. A result only opens its page; it never runs an action itself.
 */
final class SettingsSearch {
    private static final String DRAWER_ORDER_WORDS = " bring it to the front if another app covers it keep both windows then show app drawer single-window appears in front covers shortcut window";

    /** Opening a page from a result: the label to scroll to and outline there ("a|b": either). */
    static final String EXTRA_FIND = "app.inairos.toolkit.extra.SETTINGS_SEARCH_FIND";
    /** The Settings tab to open on: SETTINGS, PERMISSIONS or RESOURCES. */
    static final String EXTRA_HUB_PAGE = "app.inairos.toolkit.extra.SETTINGS_SEARCH_PAGE";
    /** How long the outline stays before it fades. */
    static final long OUTLINE_MS = 1600;

    /** One searchable setting. {@code find} is null for a whole page (it just opens). */
    record Entry(String title, String where, Class<? extends Activity> page, String hubPage,
            String find, String keywords) {}

    // "Main page", not "Home": several settings are about INAIR's Home button.
    private static final String HOME = "Main page", SETTINGS = "Settings",
            PERMISSIONS = "Settings › Permissions", RESOURCES = "Settings › Resources";

    private static Entry e(String title, String where, Class<? extends Activity> page, String find,
            String keywords) {
        return new Entry(title, where, page, null, find, keywords);
    }

    private static Entry hub(String title, String where, String hubPage, String find, String keywords) {
        return new Entry(title, where, SettingsHubActivity.class, hubPage, find, keywords);
    }

    private static final List<Entry> ALL_ENTRIES = List.of(
            // Home
            e("Toolkit service", HOME, MainActivity.class, "Start service|Stop service",
                    "start stop service controller on off"),
            e("Manage Shizuku", HOME, MainActivity.class, "Shizuku", "shizuku controls privilege backend connect permission tcp mode and its security risks turn off close adb tcp port 5555 open allow usb debugging prompt rsa key fingerprint connection keeps dropping reconnect helper stopped start on boot restart access level shell authorization pairing code advanced manual startup automatic live session magisk grant revoked root wireless debugging"),
            // The build chooser in the Shizuku controls (opens from the Shizuku button).
            e("Install or update Shizuku", HOME, MainActivity.class, "Shizuku",
                    "shizuku next thedjchi rikka version update install switch build release notes"),
            // Uninstall link on the installed build's page in the build chooser.
            e("Uninstall Shizuku", HOME, MainActivity.class, "Shizuku",
                    "uninstall remove delete shizuku next thedjchi rikka build"),
            // The auth key guidance in the Shizuku controls (the Recommended box, or why Toolkit can't
            // start the installed build).
            e("Shizuku auth key", HOME, MainActivity.class, "Shizuku",
                    "auth key authentication token automation let toolkit start stop restart shizuku save key no auth "
                            + "key recommended copy replace saved intents original rikka custom build check saved key wrong invalid rejected expired auth error"),
            // Runs as (Root | No root) and Use (Sui | Shizuku app) in the Shizuku controls.
            e("Shizuku with root", HOME, MainActivity.class, "Shizuku",
                    "advanced manual startup automatic session magisk denied runs as root no root start with root shizuku root su magisk switch restart root features display glasses format wireless debugging shell"),
            e("Sui", HOME, MainActivity.class, "Shizuku",
                    "sui magisk module use sui shizuku app instead allow toolkit root"),
            // "Intents for automation apps" (it was "More intents") in the Shizuku controls.
            e(ShizukuIntentsActivity.TITLE, "Manage Shizuku", ShizukuIntentsActivity.class, null,
                    "intents more automation apps broadcast action copy start stop status shizuku next thedjchi"),
            e("Shizuku watchdog", ShizukuIntentsActivity.TITLE, ShizukuIntentsActivity.class, null,
                    "watchdog restart shizuku stops unexpectedly turn on off toggle status"),
            e(SecurityPrivacyActivity.TITLE, RESOURCES, SecurityPrivacyActivity.class, null,
                    "view details security privacy guide permissions shizuku root revoke access stored keys encryption keystore local data "
                            + "backup restore reset erase encrypted unencrypted readable JSON aes gcm 256 bit password protected forgotten password recovery encryption key pairing TV remote trusted network legacy ADB "
                            + "Wi-Fi QR passwords LG Samsung Fire TV Apple TV Roku pairing credentials RSA key fingerprint debugging prompt voice speech recognition microphone"),
            e(SecurityPrivacyActivity.BUILD_NOTE_TITLE, SecurityPrivacyActivity.TITLE, SecurityPrivacyActivity.class,
                    SecurityPrivacyActivity.BUILD_NOTE_TITLE,
                    "inair os toolkit codex claude AI artificial intelligence authorship original code development security privacy review"),
            // Settings > Resources > Open-source licenses.
            e(OpenSourceLicensesActivity.TITLE, RESOURCES, OpenSourceLicensesActivity.class, null,
                    "view licenses open source licenses original code libraries third party notices apache mit copyright credits about dejavu fonts font apksig tink"),
            // Shizuku controls show when Toolkit last saw the Shizuku server stop.
            e("Shizuku stop time", HOME, MainActivity.class, "Shizuku",
                    "stopped at when did shizuku stop last stopped disconnected time"),
            // Manage Shizuku → Help. Opening a search result never starts pairing.
            e("Shizuku pairing instructions", HOME, MainActivity.class, "Shizuku",
                    "pair help guide pairing service optional permissions shizuku next setup wireless debugging "
                            + "manual automatic pair again restricted settings multi-window notification access missing field expired code"),
            e("Shizuku pairing code", HOME, MainActivity.class, "Shizuku",
                    "pair pairing code wireless debugging notification shizuku next enter 6 digit number pad keypad eye show hide"),
            // Toolkit's pairing-code reader (Accessibility); the Pair Shizuku window links to it.
            e("Automatic Shizuku pairing code", HOME, MainActivity.class, "Shizuku",
                    "automatic auto pairing code entry toolkit accessibility reader enter shizuku wireless debugging restricted pc adb command"),
            e("Manage root access", HOME, MainActivity.class, "Root", "root controls privilege backend su magisk"),
            // In Root controls.
            e("Remove root access", HOME, MainActivity.class, "Root",
                    "turn off root for toolkit remove revoke magisk superuser grant stop root access disable"),
            // INAIR OS's steps, shown in the Set up Shizuku guide and Shizuku controls Help.
            e("Developer options & wireless debugging", HOME, MainActivity.class, "Shizuku",
                    "developer options wireless debugging serial number sn tap 7 times accessibility hidden android "
                            + "version inair enable show"),
            e("Widget Deck", HOME, MainActivity.class, "Widget Deck", "widgets pod screen show"),
            e("Window controls", HOME, MainActivity.class, "Window controls",
                    "window display popup mode display mode selection XR glasses prompt remember choice 2d 3d 0dof 3dof head tracking degrees of freedom side by side sbs 1080p 4k portrait landscape widescreen ultrawide resolution shape distance hidden tracking detected resolutions supported resolutions current output HDMI XR glasses refresh rate app windows count stacked windows single-window multi-window AI 3D adjust depth title bar"),
            e("Start on boot", HOME, MainActivity.class, "Start on boot", "boot restart startup automatic"),
            hub("Haptic strength", SETTINGS, "SETTINGS", "Haptic strength", "vibration feedback haptics off low medium high"),
            // Settings
            hub("Settings", SETTINGS, "SETTINGS", null, "options preferences"),
            // Every setting in one place; not listed on its own page (AllSettingsCatalog.listed)
            e(AllSettingsCatalog.TITLE, SETTINGS, AllSettingsActivity.class, null,
                    "every setting list overview defaults changed hidden browse"),
            hub(InairSettings.TITLE, SETTINGS, "SETTINGS", InairSettings.TITLE,
                    "AR Space Edge Fade Effect fan mode fan speed Auto automatic Silent Default Custom Off INAIR Pod"),
            // Fan mode's Custom choice (Pods with a fan) and Android's Dark theme, in the INAIR settings card.
            hub(FanSpeed.TITLE, SETTINGS, "SETTINGS", "Fan mode",
                    "fan mode custom fan speed rpm percent steady fixed constant quiet faster slower INAIR's speeds "
                            + "fan limit 33000 maximum 65 minimum 5 cooling noise automation running greyed same speed "
                            + "live reading now temperature fan starting fan off not spinning stopped display connected"),
            hub(FanCurve.SEARCH_TITLE, SETTINGS, "SETTINGS", "Fan mode",
                    "fan curve by temperature slows down cooling warmer speed temp degrees celsius fahrenheit warmer hotter cooler quiet when cool "
                            + "faster when hot fan table points also speed up under heavy cpu or gpu load processor graphics "
                            + "start from INAIR's curve custom fan speed thermal load levels cpu load gpu load"),
            hub(AndroidDarkTheme.SEARCH_TITLE, SETTINGS, "SETTINGS", AndroidDarkTheme.CARD,
                    "dark theme dark mode night mode android pages settings hidden settings light white bright hard "
                            + "to read text invisible system theme follow system apps"),
            // INAIR's own pages, opened from the INAIR settings card.
            hub("INAIR Display & Sound", SETTINGS, "SETTINGS", SettingsHubActivity.INAIR_SOUND_BUTTON,
                    "display sound field of view boundary edge fade brightness volume INAIR settings"),
            hub("INAIR General settings", SETTINGS, "SETTINGS", SettingsHubActivity.INAIR_GENERAL_BUTTON,
                    "general system language date time storage about INAIR settings"),
            hub("Pod widget startup", SETTINGS, "SETTINGS", "Pod widget startup", "standard startup boot widgets without external display over other apps root startup script helper"),
            hub("Single window · When switching apps", SETTINGS, "SETTINGS", "App window behavior",
                    "single window behavior previous window close keep ask switch apps"),
            hub("Multi-window · When all 6 windows are open", SETTINGS, "SETTINGS", "App window behavior",
                    "app window behavior six seventh 7th capacity full replace close app drawer automations keep all INAIR Home Dock exclusions"),
            hub("Multi-window distance", SETTINGS, "SETTINGS", "Multi-window distance",
                    "window distance closer farther preferred temporary move open windows reset"),
            hub("Reset preferred distance", SETTINGS, "SETTINGS", "Reset distance to|Multi-window distance",
                    "restore default multi-window distance closer farther"),
            e("Backup, restore & reset", SETTINGS, BackupRestoreActivity.class, null,
                    "backup restore reset settings export import"),
            e("Automations", SETTINGS, PerAppAutomationsActivity.class, null,
                    "automation rules per app when app opens"),
            // Each window mode has its own actions, on its own tab.
            e("Single-window and Multi-window automations", "Automations", PerAppAutomationsActivity.class, null,
                    "single window multi window tab tabs window mode now per mode each mode both modes all"),
            e("Copy actions from the other window mode", "Automations", PerAppAutomationsActivity.class, null,
                    "copy from single window multi window same actions both modes tab"),
            e(PerAppAutomationsActivity.IR_SEARCH, "Automations", PerAppAutomationsActivity.class, null,
                    "send an ir button infrared remote automation step turn on tv lights fan ac when display connects disconnects "
                            + "app opens closes 3d starts ends usb ir usb-c blaster hub"),
            e("App window layouts", "Settings › Automations", PerAppAutomationsActivity.class, null,
                    "portrait landscape widescreen ultrawide ultra wide layout per app shape"),
            e("Window position", "Settings › Automations", PerAppAutomationsActivity.class, null,
                    "center & recenter view & recenter all and top center pinned bottom center pin per app multi window"),
            e("Per-app AI 3D", "Settings › Automations", PerAppAutomationsActivity.class, null,
                    "ai 3d depth adjust depth title bar automatic per app single multi window mode"),
            // The fan heat rule in Manage rules (Pods with a fan).
            e("Fan when the Pod is hot", "Automations › Manage rules", PerAppAutomationsActivity.class, null,
                    "fan heat rule hot temperature processor cpu warm very hot cool default silent off celsius "
                            + "fahrenheit overheat cooling"),
            e(PerAppAutomationsActivity.HEAT_SPEED_LABEL, "Automations › Manage rules", PerAppAutomationsActivity.class,
                    PerAppAutomationsActivity.HEAT_SPEED_LABEL,
                    "fan full speed 65 percent maximum while hot heat rule rpm faster cooling default"),
            // Gesture mode while an app is focused, and Test / last result per action.
            e("Per-app gesture mode", "Automations", PerAppAutomationsActivity.class, null,
                    "gesture mode per app media trackpad reader focused fullscreen single multi window automatic "
                            + "switch"),
            e("Test an automation", "Automations", PerAppAutomationsActivity.class, null,
                    "test run rule now result skipped applied why last result"),
            // The display triggers, copying a rule and the recent runs list.
            e("When an external display connects", "Automations", PerAppAutomationsActivity.class, null,
                    "xr glasses hdmi usb c dp displayport connect reconnect monitor miracast plugged in window controls home native air mouse trackpad app drawer open app skip selected app already open app drawer multiple apps open apps skip apps that are already open add apps check uncheck add another app six apps ordered list 2d multi-window" + DRAWER_ORDER_WORDS),
            e("When 3D display mode starts", "Automations", PerAppAutomationsActivity.class, null,
                    "3d sbs side by side stereo switch display mode open app trigger skip selected app already open app drawer enable AI 3D after the app opens adjust depth title bar" + DRAWER_ORDER_WORDS),
            e("When 3D display mode ends", "Automations", PerAppAutomationsActivity.class, null,
                    "2d back sbs stereo switch display mode trigger skip selected app already open app drawer" + DRAWER_ORDER_WORDS),
            // The External display card's Disconnects tab.
            e("When an external display disconnects", "Automations", PerAppAutomationsActivity.class, null,
                    "unplug xr glasses monitor hdmi usb c dp displayport miracast disconnect disconnects tab external display preferred widget widget deck show on "
                            + "the pod nothing close the apps that were on the glasses close apps windows wait "
                            + "resolution switch comes back native air mouse"),
            e("Close apps on the external display", "Automations", PerAppAutomationsActivity.class, null,
                    "unplug disconnect close apps windows glasses external display disconnects wait after toolkit "
                            + "shizuku keyboard inair stay not force stop"),
            e("Show on the Pod when the display disconnects", "Automations", PerAppAutomationsActivity.class, null,
                    "unplug disconnect show widget page preferred widget nothing pod screen widget deck clock"),
            e("External display: Connects | Disconnects", "Automations", PerAppAutomationsActivity.class, null,
                    "external display card tabs connects disconnects one card switch both glasses"),
            e("3D display mode: Starts | Ends", "Automations", PerAppAutomationsActivity.class, null,
                    "3d display mode card tabs starts ends one card switch both sbs stereo"),
            e("Copy an automation to another app", "Automations", PerAppAutomationsActivity.class, null,
                    "duplicate copy rule another app same automation"),
            e("Preview automation", "Automations", PerAppAutomationsActivity.class, null,
                    "preview plan dry run steps waits conditions check before testing gear draft without running"),
            e("Recent runs", "Automations", PerAppAutomationsActivity.class, null,
                    "automation history log recent runs what ran results last triggered skipped stopped failed"),
            e("Recenter or fullscreen when an app opens", "Automations", PerAppAutomationsActivity.class, null,
                    "recenter view app fullscreen when it opens new window multi window automation"),
            // Renamed from "Open gesture picker"; searching "picker" still finds it.
            e("Open gesture list", "Button & touch remapping", ButtonRemappingActivity.class, null,
                    "gesture picker list modes choose long home edge hold shortcut switch mode"),
            e("Open an app or run a shortcut", "Automations", PerAppAutomationsActivity.class, null,
                    "display connects 3D starts ends Android published launcher app shortcut run task macro"),
            e("Run automation", "Button & touch remapping", ButtonRemappingActivity.class, null,
                    "run automation button touch zone draw gesture action shortcut saved automation"),
            e(AppPreferences.ShortcutAction.SEND_IR.label, "Button & touch remapping", ButtonRemappingActivity.class, null,
                    "send an ir button send ir button infrared blaster hub learned button shortcut edge hold draw gesture tv power ac paired devices streaming channel volume remote controls"),
            e("Show a popup when an automation runs", "Automations", PerAppAutomationsActivity.class,
                    "Show a popup when an automation runs", "popup notice automation ran glasses external display manage defaults"),
            e("Show action details on cards", "Automations", PerAppAutomationsActivity.class,
                    "Show action details on cards", "card actions summary details hide compact name only manage defaults count show actions list popup"),
            e("Clear recenter and fullscreen rules", "Automations", PerAppAutomationsActivity.class,
                    "Clear recenter and fullscreen rules", "recenter fullscreen clear manage defaults"),
            // Waits before and between actions. A time chip with a minutes:seconds field and slider.
            e("Wait before running", "Automations", PerAppAutomationsActivity.class, null,
                    "wait delay before run seconds minutes later timer automation trigger slider mm:ss time built in "
                            + "min sec number pad shortest"),  // min/sec boxes, the built-in time is the shortest
            e("Wait between actions", "Automations", PerAppAutomationsActivity.class, null,
                    "then wait delay between actions after go to desktop app recenter window controls app drawer show "
                            + "seconds slider run order"),
            // One-way fullscreen actions and Go to desktop first.
            e("Make app fullscreen", "Button & touch remapping", ButtonRemappingActivity.class, null,
                    "make app fullscreen enter full screen button touch zone draw gesture action multi window"),
            e("Go to desktop", "Button & touch remapping", ButtonRemappingActivity.class, null,
                    "go to desktop leave exit fullscreen full screen button touch zone draw gesture action"),
            // The Automations window positions as button, touch zone and drawn gesture actions.
            e(WindowPositionRules.ACTION_CENTER, "Button & touch remapping", ButtonRemappingActivity.class, null,
                    "center window & and recenter view all middle row group window position button touch zone draw gesture "
                            + "action multi window"),
            e(WindowPositionRules.ACTION_TOP, "Button & touch remapping", ButtonRemappingActivity.class, null,
                    "pin window top center pinned window position button touch zone draw gesture action multi window"),
            e(WindowPositionRules.ACTION_BOTTOM, "Button & touch remapping", ButtonRemappingActivity.class, null,
                    "move window bottom center unpin row window position button touch zone draw gesture action "
                            + "multi window re-pin repin pinned again"),
            e(PerAppAutomationsActivity.CLOSE_OTHERS, "Automations", PerAppAutomationsActivity.class, null,
                    "single window display automation selected app already open close other stacked app windows"),
            e(PerAppAutomationsActivity.BRING_FORWARD, "Automations", PerAppAutomationsActivity.class, null,
                    "single window selected app already open covered bring to front keep both windows display connects 3d starts ends"),
            e(PerAppAutomationsActivity.DESKTOP_FIRST, "Automations", PerAppAutomationsActivity.class, null,
                    "go to desktop first multi window layout leave exit fullscreen display connects 3d display mode automation"),
            // Recenter view in the display automations (fan mode there shows only on Pods with a fan).
            e("Recenter view in a display automation", "Automations", PerAppAutomationsActivity.class, null,
                    "recenter view display connects 3d display mode automation multi window center"),
            // Names, and why a display automation waited.
            e("Rename an automation", "Automations", PerAppAutomationsActivity.class, null,
                    "rename name automation label title card menu add a name movie setup"),
            e("Why an automation waited", "Automations", PerAppAutomationsActivity.class, null,
                    "waited wait reason recent runs focus display connects 3d display mode automation late"),
            // The editors' gear menu.
            e(PerAppAutomationsActivity.AGAIN_TITLE, "Automations", PerAppAutomationsActivity.class, null,
                    "starts again start over let it finish collision overlap run twice gear settings automation "
                            + "group abort new existing"),
            e(PerAppAutomationsActivity.AT_BOOT, "Automations", PerAppAutomationsActivity.class, null,
                    "pod startup boot start restart turn on display connects already plugged in automation gear"),
            e("Recent runs for one automation", "Automations", PerAppAutomationsActivity.class, null,
                    "recent runs history results one automation gear settings stopped skipped"),
            // App rules wait per action.
            e("Wait before an app's gesture mode", "Automations", PerAppAutomationsActivity.class, null,
                    "wait delay gesture mode while focused app rule seconds"),
            e("Wait before recenter or fullscreen", "Automations", PerAppAutomationsActivity.class, null,
                    "wait delay when it opens recenter fullscreen new window app rule seconds"),
            // Window position and AI 3D waits.
            e("Open companion apps", "Automations", PerAppAutomationsActivity.class, null,
                    "per app new window companion apps open together multiple five 2d multi-window launch order"),
            e("When an app closes", "Automations", PerAppAutomationsActivity.class, null,
                    "per app closes closed close quit exit leave last window opens open another app shortcut after wait closes tab single-window multi-window then wait go to desktop switch multi-window layout recenter view show window controls app drawer gesture mode fan mode companion apps close companions"),
            e("Wait before window position", "Automations", PerAppAutomationsActivity.class, null,
                    "wait delay when it opens window position center top bottom pin new window app rule group seconds"),
            e("Wait before AI 3D", "Automations", PerAppAutomationsActivity.class, null,
                    "wait delay ai 3d 3d display mode app opens come back app rule group seconds"),
            // 935 audit: 924's on/off switches and filter, and 929's Remove all, had no entries.
            e("Turn an automation on or off", "Automations", PerAppAutomationsActivity.class, null,
                    "switch turn off on pause disable enable turned off keep rule"),
            e("Filter automations", "Automations", PerAppAutomationsActivity.class, null,
                    "filter checklist match all turned off window layout position ai 3d gesture mode recenter fullscreen wait group closes close fan display external"),
            e("Sort automations", "Automations", PerAppAutomationsActivity.class, null,
                    "sort order name a to z z to a last triggered recent alphabetical"),
            // An automation's app is changed in its editor and moved on Save.
            e("Move an automation to another app", "Automations", PerAppAutomationsActivity.class, null,
                    "change app move automation another app replace when is open"),
            // What an app's gesture mode does when you leave the app.
            e("When you leave the app (gesture mode)", "Automations", PerAppAutomationsActivity.class, null,
                    "leave exit close app gesture mode earlier previous mode back native air mouse keep stay restore"),
            // App groups.
            e("App groups", "Automations", PerAppAutomationsActivity.class, "App groups",  // Its own page
                    "group groups apps same actions several many bulk together smart folder category new group page "
                            + "app drawer include"),
            e("When a group's last app closes", "Automations", PerAppAutomationsActivity.class, null,
                    "app group closes tab last open app closes close actions open app shortcut wait recenter show "
                            + "window controls app drawer gesture mode fan mode group closes opens"),
            e("Skip a group's action for one app", "Automations", PerAppAutomationsActivity.class, null,
                    "skip group action override app own leave group use here"),
            e("Remove all automations", "Automations", PerAppAutomationsActivity.class, "Remove all automations",
                    "remove delete clear every all automations rules triggers manage defaults"),
            // Permissions
            hub("Permissions", PERMISSIONS, "PERMISSIONS", null, "access permission"),
            hub("Protected controls", PERMISSIONS, "PERMISSIONS", "Protected controls",
                    "shizuku root permission connect backend"),
            hub("Sensor check", PERMISSIONS, "PERMISSIONS", "Widgets & utilities",
                    "compass bubble level magnetometer sensors hardware"),
            hub("Microphone access", PERMISSIONS, "PERMISSIONS", "Microphone", "sound meter voice search voice typing dictation mic permission"),
            hub("Notifications", PERMISSIONS, "PERMISSIONS", "Notifications", "alerts service status permission"),
            hub("Display over other apps", PERMISSIONS, "PERMISSIONS", "Display over other apps",
                    "overlay permission startup widgets"),
            hub("Notification access", PERMISSIONS, "PERMISSIONS", "Notification access", "cast media permission Shizuku wireless pairing code notification wrong auth key rejected check"),
            // Resources
            hub("Resources", RESOURCES, "RESOURCES", null, "downloads apps guides links"),
            hub(MainActivity.UNOFFICIAL_LABEL, RESOURCES, "RESOURCES", SettingsHubActivity.UNOFFICIAL_NOTE,
                    "not affiliated endorsed official inair about community"),
            hub("XREAL Unofficial Guide", RESOURCES, "RESOURCES", "XREAL Unofficial Guide", "guide help community"),
            hub("How to Root INAIR Pod", RESOURCES, "RESOURCES", "How to Root INAIR Pod", "root guide magisk"),
            hub("Shizuku download", RESOURCES, "RESOURCES", "Shizuku", "download github install"),
            hub("Sui download", RESOURCES, "RESOURCES", "Sui", "root shizuku download"),
            hub("PortalPad", RESOURCES, "RESOURCES", "PortalPad", "phone trackpad remote app"),
            hub("DroidOS Launcher", RESOURCES, "RESOURCES", "DroidOS Launcher", "launcher multi window app"),
            hub("ScreenLab XR", RESOURCES, "RESOURCES", "ScreenLab XR", "display effects app"),
            hub("Easy Drawer", RESOURCES, "RESOURCES", "Easy Drawer", "app drawer keyboard launcher"),
            hub("Kodi", RESOURCES, "RESOURCES", "Kodi", "media center player sbs"),
            hub("Key Mapper", RESOURCES, "RESOURCES", "Key Mapper", "remap buttons macros app"),
            // Button remapping
            e(ButtonRemappingActivity.TITLE, HOME, ButtonRemappingActivity.class, null,
                    "button remapping buttons home volume remap touchscreen screen edge holds long press center touch button combinations combos shortcuts 2d 3d single multi window display mode switch toggle use same action as 2d"),
            e(VoiceCommandsActivity.TITLE, ButtonRemappingActivity.TITLE, VoiceCommandsActivity.class, null,
                    "voice commands speak say talk microphone spoken command button speech open apps volume brightness "
                            + "bluetooth timer what can i say gemini live grok live camera screen share chatgpt voice "
                            + "google assistant gesture list next previous gesture mode ai 3d on off app shortcuts activities "
                            + "tv volume mute power play pause last used tv tv channel channel up down channel number "
                            + "sub channel dash point dot tv input source"),
            e("Speech recognition offline or online", VoiceCommandsActivity.TITLE, VoiceCommandsActivity.class,
                    "Speech recognition", "speech recognition offline online download english language pack internet "
                            + "voice commands"),
            e("Download English for voice commands", VoiceCommandsActivity.TITLE, VoiceCommandsActivity.class,
                    "Speech recognition", "download english offline language model speech voice commands"),
            e("Your own voice phrases", VoiceCommandsActivity.TITLE, VoiceCommandsActivity.class, null,
                    "own phrase add a phrase custom words say voice commands nickname"),
            e("Test a voice command", VoiceCommandsActivity.TITLE, VoiceCommandsActivity.class, null,
                    "test try speak say type microphone what would happen voice commands"),
            e("Voice command sounds", VoiceCommandsActivity.TITLE, VoiceCommandsActivity.class,
                    "Play sounds when listening starts and ends", "sound beep tone listening speak now voice commands"),
            e("Ask before closing an app", VoiceCommandsActivity.TITLE, VoiceCommandsActivity.class,
                    "Ask before closing an app", "ask confirm yes no answer question close app volume up down voice commands"),
            e("Show what I said", VoiceCommandsActivity.TITLE, VoiceCommandsActivity.class,
                    "Show what I said on the card", "show heard words card voice commands"),
            e("Service shortcut", ButtonRemappingActivity.TITLE, ButtonRemappingActivity.class, "Service shortcut",
                    "start stop service hold volume center"),
            e("Screenshots", ButtonRemappingActivity.TITLE, ButtonRemappingActivity.class, "Screenshots",
                    "screenshot capture styles volume pod screen only round with pod frame photo video"),
            e("External display shortcuts", ButtonRemappingActivity.TITLE, ButtonRemappingActivity.class,
                    "External display / Miracast", "miracast home center volume shortcuts"),
            e("Pod screen shortcuts", ButtonRemappingActivity.TITLE, ButtonRemappingActivity.class, "Pod screen",
                    "home center volume shortcuts"),
            e("Long-press Home", ButtonRemappingActivity.TITLE, ButtonRemappingActivity.class, "Long-press Home",
                    "home button hold shortcut"),
            e("Center touch + Home tap", ButtonRemappingActivity.TITLE, ButtonRemappingActivity.class,
                    "Center touch + Home tap", "home center shortcut"),
            e("Center touch + Volume press", ButtonRemappingActivity.TITLE, ButtonRemappingActivity.class,
                    "Center touch + Volume press", "volume center shortcut tap cycle gesture modes"),
            e("Edge hold shortcuts", ButtonRemappingActivity.TITLE, ButtonRemappingActivity.class,
                    "Pod touchscreen edge hold shortcuts", "edge hold touchscreen top left bottom right"),
            e("Touch zones", ButtonRemappingActivity.TITLE, ButtonRemappingActivity.class, "Touch zones",
                    "edge zones size"),
            // Gestures
            // Custom gestures is the modes page (GestureModesActivity, "Gesture modes" before); its gear opens
            // Gesture settings (CustomGesturesActivity: popup and cursor).
            e("Custom gestures", HOME, GestureModesActivity.class, null,
                    "gestures gesture modes cycle order trackpad scroll d pad swipe media volume reader draw guides"),
            e("Gesture settings", "Custom gestures", CustomGesturesActivity.class, null,
                    "gesture settings gear popup cursor"),
            e("Gesture popup style", "Gesture settings", CustomGesturesActivity.class, "STYLE",
                    "popup guide notice automatic compact full voice card banner question head"),
            e("Gesture popup duration", "Gesture settings", CustomGesturesActivity.class, "DURATION",
                    "popup time brief long"),
            // Every reset has an entry (All settings' Resets filter lists them).
            e("Reset gesture popup settings", "Gesture settings", CustomGesturesActivity.class, "Reset settings",
                    "reset defaults popup style duration"),
            e("Hide cursor in custom gestures", "Gesture settings", CustomGesturesActivity.class,
                    "Hide cursor in custom gestures", "cursor pointer hide"),
            e("Trackpad settings", "Custom gestures", GestureModesActivity.class, "Trackpad",
                    "cursor speed smoothing low balanced pc style pointer acceleration slow speed precision mouse hold to drag slow drag tap click consistent compensation experimental"),
            e("Trackpad slow movement precision", "Custom gestures", GestureModesActivity.class, "Trackpad",
                    "slow-speed precision slow speed finer pointing steady taps"),
            e("Reduce system acceleration", "Custom gestures", GestureModesActivity.class, "Trackpad",
                    "consistent cursor speed compensation experimental reduce system acceleration"),
            e("Reset Trackpad defaults", "Custom gestures", GestureModesActivity.class, "Trackpad",
                    "reset done default settings discard native trackpad gesture"),
            e("Reader settings", "Custom gestures", GestureModesActivity.class, "Reader",
                    "turn pages page up down left right scroll book kindle zoom continuous steps reset defaults done save"),
            // Scroll speed and direction, the Trackpad's extra acceleration and mouse-wheel scrolling.
            e(ScrollSettingsPanel.TITLE, "Custom gestures", GestureModesActivity.class, "Scroll",
                    "scroll speed direction natural traditional reverse invert mouse wheel reader up down reset defaults done save"),
            e("Trackpad fast swipe acceleration", "Custom gestures", GestureModesActivity.class, "Trackpad",
                    "trackpad extra acceleration fast swipe farther cursor speed curve"),
            e("Trackpad two-finger mouse wheel", "Custom gestures", GestureModesActivity.class, "Trackpad",
                    "trackpad two fingers scroll mouse wheel drag content swipe"),
            e("Fix Trackpad clicks in Flutter apps", "Custom gestures", GestureModesActivity.class, "Trackpad",
                    "trackpad tap click flutter not working ignored apps"),
            e("Show all modes", "Custom gestures", GestureModesActivity.class, "Show all modes", "hidden modes"),
            e("Reset gesture order", "Custom gestures", GestureModesActivity.class, "Reset order", "order modes"),
            e("Gesture guides", "Custom gestures", GuideActivity.class, null,
                    "help how to learn controls trackpad scroll swipe d-pad media volume reader draw drawn gestures"),
            // Widget Deck
            e("Customize Widget Deck", HOME, WidgetDeckSettingsActivity.class, null,
                    "pages widgets arrange order preferred hide"),
            e("Preferred widget", "Widget Deck", WidgetDeckSettingsActivity.class, "Pages", "star default widget"),
            e("Show all pages", "Widget Deck", WidgetDeckSettingsActivity.class, "Show all pages", "hidden pages"),
            e("Reset page order", "Widget Deck", WidgetDeckSettingsActivity.class, "Reset page order", "order pages"),
            e("Open Pod widgets at startup", "Widget Deck", WidgetDeckSettingsActivity.class,
                    WidgetStartupControls.DECK_TITLE, "startup boot widgets"),
            e("Show widgets on wake", "Widget Deck", WidgetDeckSettingsActivity.class, "Show widgets on wake",
                    "wake sleep widgets preferred unlocked no external display"),
            e("Widget screenshots", "Widget Deck", WidgetDeckSettingsActivity.class, WidgetDeckSettingsActivity.SCREENSHOTS_TITLE,
                    "screenshot capture styles pod screen widget setup round frame"),
            e("Page indicator", "Widget Deck", WidgetDeckSettingsActivity.class, WidgetDeckSettingsActivity.INDICATOR_TITLE,
                    "page number chevrons dots bottom navigation hide"),
            e("Wallpaper", "Widget Deck", WallpaperSettingsActivity.class, null,
                    "wallpaper photo picture background image gallery"),
            e("Reset zoom & position", "Wallpaper", WallpaperSettingsActivity.class, "Reset zoom & position",
                    "reset wallpaper photo zoom move"),
            e(WidgetCloseButton.TITLE, "Widget Deck", WidgetDeckSettingsActivity.class, WidgetCloseButton.TITLE,
                    "pod widget close button exit X hide always on touch three seconds"),
            e("Status row", "Widget Deck", WidgetDeckSettingsActivity.class, WidgetDeckSettingsActivity.STATUS_TITLE,
                    "battery wifi icons top hide always touch"),
            e(PodVolumeOverlaySettings.TITLE, "Widget Deck", WidgetDeckSettingsActivity.class, PodVolumeOverlaySettings.TITLE,
                    "volume ring percent overlay indicator pod screen buttons media"),
            e("Remotes", "Remote Controls", RemoteControlsSettingsActivity.class, "Remotes",
                    "TV remote remotes IR infrared blaster learn AC air conditioner fan light projector soundbar set-top box AnyMote Home hub Bluetooth IR hub LG webOS television pairing Wi-Fi volume mute change channels up down inputs D-pad navigation paired devices add device connect remote guide Android TV Google TV pairing code six characters Fire TV Apple TV tvOS Roku Vizio SmartCast TV untested devices channel number keypad 123 all tab pair a device address under the device name enter local IP address secure port manual search standby SHIELD streaming remote Samsung TV Tizen Wi-Fi remote 8002 one tap power on off standby wake TV reconnect wake on LAN WOL MAC address read addresses from LG TV request TV approval wake via Ethernet Wi-Fi adapter reported power state rename forget hold saved device quick settings menu media button opens media controls for the same TV"),
            e(LowPowerStandby.TITLE, "Remote Controls", RemoteControlsSettingsActivity.class, LowPowerStandby.TITLE,
                    "low power standby network access paused pause tv remote media controls background idle android "
                            + "setting shizuku root pod settings default on inair default"),
            e("Remote Controls", "Widget Deck", RemoteControlsSettingsActivity.class, null,
                    "remote tv media bluetooth mouse trackpad LG webOS Samsung Android TV Smart TVs Wi-Fi Ethernet network streaming devices streamers volume channel inputs keep screen awake in remote controls on timeout"),
            // Pages behind Widget Deck and Remote Controls
            // Bluetooth Mouse is now Bluetooth Input, with Trackpad and Air mouse modes.
            e("Bluetooth Input", "Remote Controls", BluetoothMouseSettingsActivity.class, null,
                    "bluetooth input mouse trackpad air mouse d-pad dpad media volume reader keys voice typing type by voice dictate dictation speech to text speak mic microphone pc computer phone tablet pair connect reconnect advanced restore audio routing speed smoothing reset"),
            e("Slow movement precision", "Bluetooth Input", BluetoothMouseSettingsActivity.class, "Slow movement precision",
                    "Slow-speed precision slow precision fine speed bluetooth mouse trackpad"),
            e("Bluetooth Input hold to drag", "Bluetooth Input", BluetoothMouseSettingsActivity.class, "Hold to drag",
                    "hold drag grab move windows bluetooth mouse trackpad"),
            e("Bluetooth Input connection", "Bluetooth Input", BluetoothMouseSettingsActivity.class, BluetoothConnectionView.TITLE,
                    "connection classic bluetooth le low energy faster connect reconnect pc computer phone retry reconnect timeout re-pair hid device profile root pair again turn off classic keyboards controllers pod widget hold advanced switch"),
            e("Reset Bluetooth Input trackpad defaults", "Bluetooth Input", BluetoothMouseSettingsActivity.class,
                    BluetoothMouseSettingsPanel.TRACKPAD_RESET, "reset defaults speed precision trackpad bluetooth mouse"),
            e("Air mouse speed", "Bluetooth Input", BluetoothMouseSettingsActivity.class, "Air mouse speed",
                    "air mouse speed gyroscope point move pod tilt turn bluetooth"),
            e("Air mouse: Move only while touching", "Bluetooth Input", BluetoothMouseSettingsActivity.class,
                    BluetoothMouseSettingsPanel.AIR_TOUCH_LABEL, "air mouse touch finger rest clutch hold move pod bluetooth"),
            e("Reset Air mouse defaults", "Bluetooth Input", BluetoothMouseSettingsActivity.class,
                    BluetoothMouseSettingsPanel.AIR_RESET, "reset defaults air mouse speed touch bluetooth"),
            // Scrolling, acceleration and Air mouse's added settings.
            e("Bluetooth Input scroll speed & direction", "Bluetooth Input", BluetoothMouseSettingsActivity.class,
                    BluetoothMouseSettingsPanel.SCROLL_LABEL,
                    "scroll speed direction natural traditional reverse invert wheel two fingers bluetooth trackpad air mouse"),
            e("Bluetooth Input fast swipe acceleration", "Bluetooth Input", BluetoothMouseSettingsActivity.class,
                    BluetoothMouseSettingsPanel.EXTRA_LABEL, "extra acceleration fast swipe farther trackpad bluetooth mouse"),
            e("Air mouse acceleration", "Bluetooth Input", BluetoothMouseSettingsActivity.class,
                    BluetoothMouseSettingsPanel.AIR_ACCEL_LABEL, "air mouse acceleration quick turns farther 1:1 bluetooth"),
            e("Air mouse smoothing", "Bluetooth Input", BluetoothMouseSettingsActivity.class,
                    BluetoothMouseSettingsPanel.AIR_SMOOTHING_LABEL, "air mouse smoothing steady shaky hand jitter bluetooth"),
            e("Air mouse hold to drag", "Bluetooth Input", BluetoothMouseSettingsActivity.class,
                    BluetoothMouseSettingsPanel.AIR_HOLD_LABEL, "air mouse hold drag vibrate right click bluetooth"),
            e("Air mouse invert", "Bluetooth Input", BluetoothMouseSettingsActivity.class,
                    BluetoothMouseSettingsPanel.INVERT_X_LABEL, "air mouse invert reverse flip left right up down bluetooth"),
            // Reader's page keys, the mode list and Start in. No keys switch or single-tap OK (keys are always
            // offered; a device paired before 965 re-pairs once from the mode's face).
            e("Bluetooth Input Reader page keys", "Bluetooth Input", BluetoothMouseSettingsActivity.class,
                    BluetoothMouseSettingsPanel.PAGE_KEYS_LABEL, "reader page up page down arrow keys turn pages book bluetooth"),
            e("Bluetooth Input mode list", "Bluetooth Input", BluetoothMouseSettingsActivity.class,
                    BluetoothMouseSettingsPanel.MODES_HEADING,
                    "mode list modes tile hold long press move earlier later order arrange reorder hide show trackpad air mouse d-pad media volume reader bluetooth"),
            e("Bluetooth Input start in", "Bluetooth Input", BluetoothMouseSettingsActivity.class,
                    BluetoothMouseSettingsPanel.MODES_HEADING, "start in opening mode open last used each device remember paired receiver reconnect default mode bluetooth input"),
            e(WidgetPages.POD_SETTINGS_TITLE, "Widget Deck", PodSettingsActivity.class, null,
                    "pod screen brightness keep awake wireless debugging shizuku root access connection low power standby"),
            e(PodSettingsLayout.LABEL_BRIGHTNESS, WidgetPages.POD_SETTINGS_TITLE, PodSettingsActivity.class,
                    PodSettingsLayout.LABEL_BRIGHTNESS, "brightness dim bright screen pod display"),
            e("Keep screen awake", WidgetPages.POD_SETTINGS_TITLE, PodSettingsActivity.class,
                    PodSettingsLayout.LABEL_KEEP_AWAKE, "awake sleep screen on timeout widgets pages"),
            e("Android Widget", "Widget Deck", AndroidWidgetSettingsActivity.class, null,
                    "android widget add choose replace configure resize fit trim margins"),
            e("Draw gestures", "Custom gestures", DrawGesturesActivity.class, null,  // The modes page's new title
                    "draw shapes custom gestures record test strict matching single multi window 2d 3d display mode toggle switch voice commands open gesture list run automation use same action as 2d"),
            e("Record a drawn gesture", "Draw gestures", DrawGesturesActivity.class, "New gesture",
                    "new draw shape record"),
            // Test gestures is a header link now; Strictness and the glasses' result card are in Draw
            // settings (the Draw page's gear).
            e("Test drawn gestures", "Draw gestures", DrawGesturesActivity.class, "Test gestures",
                    "test draw gesture check match closest off disabled similar tie too close to call compare shapes"),
            e("Draw settings", "Draw gestures", DrawSettingsActivity.class, null,
                    "draw settings gear gesture detection strictness result card glasses"),
            e("Draw strictness", "Draw settings", DrawSettingsActivity.class, "Gesture detection",
                    "strict normal loose very strict strictness matching match gesture detection draw"),  // Very
            e("Reset Draw settings", "Draw settings", DrawSettingsActivity.class, "Reset settings",
                    "reset defaults strictness normal result card glasses draw"),
            e("Draw result on the external display", "Draw settings", DrawSettingsActivity.class, "On the external display",
                    "result card notice glasses matched no match nothing ran draw show off"),
            e("Keep accessibility running", RestrictedSettingsActivity.TITLE, RestrictedSettingsActivity.class, null,
                    "keep running accessibility service restart turn back on"),
            e("Sound Meter weighting & response", "Utilities", UtilitiesSettingsActivity.class, null,
                    "weighting dba dbc dbz slow fast response calibration reference meter"),
            e("Sound Meter high-pitch correction", "Utilities", UtilitiesSettingsActivity.class, UtilitiesSettingsView.TREBLE_FIND,
                    "high pitch correction auto off boost treble microphone 2 4 6 khz frequency response whistle hiss beep aim point top edge"),
            e("Magnetometer alert", "Utilities", UtilitiesSettingsActivity.class, null,
                    "magnet metal detector alert vibrate threshold sensitivity response slow fast"),
            e("True north", "Utilities", UtilitiesSettingsActivity.class, null,
                    "compass true north magnetic declination offset location"),
            hub("Location access", PERMISSIONS, "PERMISSIONS", "Location", "gps true north compass permission"),
            hub("Camera access", PERMISSIONS, "PERMISSIONS", "Camera", "usb camera permission"),
            hub("Nearby devices", PERMISSIONS, "PERMISSIONS", "Nearby devices", "bluetooth mouse permission"),
            // Pages behind the widgets
            e("USB Camera", "Widget Deck", CameraSettingsActivity.class, null, "camera webcam usb video photo diagnostics recent tests clear history switch camera lens front side borescope usb options release usb forget borescope access reconnect"),
            e("Video size", "USB Camera", CameraSettingsActivity.class, "Save resolution|Video size", "save resolution camera input borescope DEPSTECH output 1440p 1080p FPS"),
            e(PodWidgetSetupLayout.CAPTURE_TITLE, "Widget Deck", WidgetDeckSettingsActivity.class, PodWidgetSetupLayout.CAPTURE_TITLE,
                    "capture styles photo and video style full camera view round on INAIR Pod screenshots pod settings"),
            e(CaptureStylesDialog.CAMERA_STYLE_TITLE, "USB Camera", CameraSettingsActivity.class, CaptureStylesDialog.CAMERA_STYLE_TITLE,
                    "usb camera photo and video style capture full camera view round pod frame"),
            e("Reset picture settings", "USB Camera", CameraSettingsActivity.class, "Reset picture settings",
                    "brightness contrast camera"),
            e("Media Controls", "Widget Deck", MediaControlsSettingsActivity.class, null,
                    "media cast tv remote playback button expired tap again play pause rewind fast forward previous next skip choose source playing on LG Samsung TV Roku Amazon Fire TV Apple TV Android TV"),
            e("Network media controls", "Media Controls", MediaControlsSettingsActivity.class,
                    "Network media controls", "remotes pod turn on enable cast network media google cast receiver authentication certificate samsung youtube tv screen id consent allow lookups"),
            e("Paired devices", "Media Controls", TvRemoteSetupActivity.class, null,
                    "android tv google tv fire tv amazon firestick apple tv tvos airplay and homekit roku vizio smartcast untested devices control by mobile apps lg webos streaming devices tvs all tab all devices pair a device pair tv pairing code six characters Pod widget network media remote inputs volume tuner channels ip address port shown under each name"),
            e(TvRemoteSetupActivity.IR_TITLE, "Paired devices", TvRemoteSetupActivity.class, null,
                    "ir remote match remote test saved button try one burst save for later tv profiles brand models try commands previous next check hub output search online missing buttons irext ir catalog profiles download cache clear download updates learn from ir remote infrared blaster test via usb ir usb-c usb-a learn buttons learning air conditioner ac aircon light lamp "
                            + "fan soundbar speaker projector set-top box cable custom template rename delete ir tab"),
            e("IR hub", "Paired devices", TvRemoteSetupActivity.class, null,
                    "anymote home hub bluetooth ir hub reconnect disconnected button tap signal send pair hub pair button forget hub battery firmware infrared choose a template "
                    + "hub connected status green dot keep connected reconnect"),
            e("AC remote", "Paired devices", TvRemoteSetupActivity.class, null,
                    "ac air conditioner aircon remote learn temperature temp mode cool heat dry fan auto "
                            + "fan speed swing sleep turbo direct led display clean timer shortcut learn buttons modes buttons"),
            e(DeviceGroupsCard.TITLE, "Paired devices", TvRemoteSetupActivity.class, null,
                    "device groups group living room bedroom phones computers rooms organize sort tvs streaming devices ir remotes "
                            + "bluetooth input devices new group edit group rename delete group menu all groups no group"),
            e("Flip page", "Paired devices", TvRemoteSetupActivity.class, null,
                    "flip turn over upside down ir remote page usb ir usb-c blaster bottom tilt automatic always never ir hub options recording test"),
            e("Send through", "Paired devices", TvRemoteSetupActivity.class, null,
                    "send through ir remote usb ir usb-c blaster ir hub anymote automatic only which blaster route"),
            e("Fan and light remotes", "Paired devices", TvRemoteSetupActivity.class, null,
                    "ceiling fan tower fan desk fan off low med medium high speed light dimmer timer 1h 2h 4h 8h oscillate "
                            + "rgb led strip color light colors effects flash strobe fade smooth my colors diy brighter dimmer "
                            + "on off mode speed scenes buttons your fan has buttons your light has"),
            e("Settings button key", "Paired devices", TvRemoteSetupActivity.class, null,
                    "android tv google tv shield settings button gear menu key opens settings remote device options tap a paired device"),
            e("Media receivers", "Media Controls", MediaControlsSettingsActivity.class, "Media receivers",
                    "add a source choose source google cast samsung youtube tv search again discover manual receiver address local IP port DIAL"),
            e("ADB devices", "Media Controls", AdbDevicesActivity.class, null, "legacy adb network unencrypted tv remote media buttons volume power trusted private Wi-Fi Ethernet authorize again RSA key fingerprint approve debugging prompt receiver network consent trust this network debugging port reset saved ADB devices damaged list"),
            e("QR Card", "Widget Deck", QrCardSettingsActivity.class, null, "qr code wifi website card"),
            e("QR type", "QR Card", QrCardSettingsActivity.class, "QR type", "wifi website text"),
            e("Delete saved QR Card", "QR Card", QrCardSettingsActivity.class, "Delete saved QR Card", "qr delete"),
            e("Sketchpad", "Widget Deck", SketchpadSettingsActivity.class, null, "draw sketch brush shapes select border fill eraser snap save image picture png transparent highlighter bucket zoom dashed dotted corners recent"),
            e("Highlighter", "Sketchpad", SketchpadSettingsActivity.class, "Highlighter",
                    "marker highlight see-through transparent wide"),
            e("Fill an area", "Sketchpad", SketchpadSettingsActivity.class, null,
                    "fill bucket paint area flood color colour"),
            e("Straight lines", "Sketchpad", SketchpadSettingsActivity.class, null,
                    "hold still straight line ruler straighten"),
            e("Shape border style and corners", "Sketchpad", SketchpadSettingsActivity.class, null,
                    "dashed dotted solid border style corners rounded radius round corner rounded box rounding default"),
            e("Zoom the Sketchpad", "Sketchpad", SketchpadSettingsActivity.class, null,
                    "zoom pinch two fingers move pan magnify"),
            e("Recent colors", "Sketchpad", SketchpadSettingsActivity.class, null,
                    "recent colours history custom color"),
            e("Shake to clear sketch", "Sketchpad", SketchpadSettingsActivity.class, "Shake to clear sketch",
                    "shake clear"),
            e("Brush size", "Sketchpad", SketchpadSettingsActivity.class, "Brush size", "pen"),
            e("Brush color", "Sketchpad", SketchpadSettingsActivity.class, "Brush color", "colour pen"),
            e("Eraser size", "Sketchpad", SketchpadSettingsActivity.class, "Eraser size", "erase"),
            e("Canvas background", "Sketchpad", SketchpadSettingsActivity.class, "Canvas background",
                    "background color colour"),
            e("Reset Sketchpad settings", "Sketchpad", SketchpadSettingsActivity.class, "Reset settings",
                    "reset defaults brush eraser canvas"),
            e("Utilities", "Widget Deck", UtilitiesSettingsActivity.class, null,
                    "sensors compass level sound meter magnetometer accuracy comparisons"),
            e("Bubble Level", "Utilities", UtilitiesSettingsActivity.class, "Bubble Level", "level spirit tilt"),
            e("Sound Meter", "Utilities", UtilitiesSettingsActivity.class, "Sound Meter",
                    "decibel db microphone noise input calibrate"),
            e("Compass", "Utilities", UtilitiesSettingsActivity.class, "Compass", "heading north direction"),
            e("Magnetometer", "Utilities", UtilitiesSettingsActivity.class, "Magnetometer", "magnetic field sensor"),
            // Battery, updates, backup
            e("Battery & background", HOME, BatteryBackgroundActivity.class, null,
                    "battery optimization background power"),
            e(RestrictedSettingsActivity.TITLE, HOME, RestrictedSettingsActivity.class, null,
                    "restricted settings accessibility services notification access turn on off keep running sideload "
                            + "open app access installed from apk file app store allow restricted settings "
                            + "restricted not restricted needs allow adb"),
            e("Battery optimization", "Battery & background", BatteryBackgroundActivity.class,
                    "Battery optimization", "exemption power saver"),
            e("Run in background", "Battery & background", BatteryBackgroundActivity.class, "Run in background",
                    "background restricted allowed"),
            e("App updates", HOME, UpdateActivity.class, null, "update version release github"),
            e("Check for updates", "App updates", UpdateActivity.class, "Check for updates", "update version"),
            e("Password-protect this backup", "Backup, restore & reset", BackupRestoreActivity.class,
                    "Password-protect this backup", "encrypt encrypted password protection AES 256 GCM passphrase inairbackup password strength meter weak fair strong confirm"),
            e("Back up settings", "Backup, restore & reset", BackupRestoreActivity.class, "Back up settings",
                    "backup export save password protect protected encrypted AES 256 GCM"),
            e("Restore settings", "Backup, restore & reset", BackupRestoreActivity.class, "Restore settings",
                    "import restore backup unlock password protected encrypted JSON"),
            e("What a backup contains", "Backup, restore & reset", BackupRestoreActivity.class,
                    "What a backup contains", "backup contents protected password encrypted unencrypted readable JSON file plaintext exclusions"),
            e("Reset preferences", "Backup, restore & reset", BackupRestoreActivity.class, "Reset preferences",
                    "reset defaults"),
            e("Erase all Toolkit app data", "Backup, restore & reset", BackupRestoreActivity.class,
                    "Erase all Toolkit app data", "erase clear data reset"),
            // Per-app defaults and resets live in Automations › Manage defaults, not the old app lists.
            e("Window layout default", "Automations", PerAppAutomationsActivity.class,
                    "Window layout default", "toolkit default portrait landscape widescreen manage defaults"),
            e("Reset window layouts", "Automations", PerAppAutomationsActivity.class,
                    "Reset window layouts", "layouts reset manage defaults"),
            e("Clear window position rules", "Automations", PerAppAutomationsActivity.class,
                    "Clear window position rules", "position clear manage defaults"),
            e("Clear AI 3D app rules", "Automations", PerAppAutomationsActivity.class, "Clear AI 3D app rules",
                    "ai 3d clear manage defaults"),
            e("Clear gesture mode rules", "Automations", PerAppAutomationsActivity.class, "Clear gesture mode rules",
                    "gesture mode clear manage defaults"));

    /** Entries for the INAIR settings card, which only INAIR firmware shows (its two page buttons too). */
    static final java.util.Set<String> INAIR_ONLY = java.util.Set.of(InairSettings.TITLE,
            "INAIR Display & Sound", "INAIR General settings");

    static final List<Entry> ENTRIES = visibleEntries();

    private static List<Entry> visibleEntries() {
        if (InairSettings.supported()) return ALL_ENTRIES;
        List<Entry> entries = new ArrayList<>(ALL_ENTRIES);
        entries.removeIf(entry -> INAIR_ONLY.contains(entry.title()));
        return List.copyOf(entries);
    }

    /** An app the settings search can find: its real name and its app drawer rename, if any.
     *  Package names never match (as in the drawer). */
    record App(String packageName, String label, String alias) {}

    /** App cards shown at most; more matches get a "keep typing" line. */
    static final int MAX_APP_CARDS = 6;

    /** Apps whose name (or drawer rename) starts with {@code query}, then those with a word that
     *  does; the same word-start rule as settings. */
    static List<App> searchApps(List<App> apps, String query) {
        List<String> parts = words(query == null ? "" : query);
        List<App> out = new ArrayList<>();
        if (parts.isEmpty() || apps == null) return out;
        String joined = String.join(" ", parts);
        for (int rank = 0; rank < 2; rank++)
            for (App app : apps) {
                if (out.contains(app)) continue;
                for (String name : new String[]{app.label(), app.alias()}) {
                    if (name == null || name.isEmpty()) continue;
                    boolean match = rank == 0 ? String.join(" ", words(name)).startsWith(joined)
                            : wordStarts(name, parts);
                    if (match) { out.add(app); break; }
                }
            }
        return out;
    }

    /**
     * Every searchable name split into words once, so the side keys can ask "would this
     * query find anything?" for each key without redoing the search: true exactly when
     * {@link #search} or {@link #searchApps} would return something.
     */
    static final class Finder {
        private final List<String> joined = new ArrayList<>();
        private final List<List<String>> words = new ArrayList<>();

        Finder(List<App> apps) {
            for (Entry entry : ENTRIES) {
                joined.add(String.join(" ", words(entry.title())));
                words.add(words(entry.title() + " " + entry.keywords()));
            }
            if (apps != null) for (App app : apps)
                for (String name : new String[]{app.label(), app.alias()}) {
                    if (name == null || name.isEmpty()) continue;
                    List<String> split = words(name);
                    joined.add(String.join(" ", split));
                    words.add(split);
                }
        }

        boolean finds(String query) {
            List<String> parts = words(query == null ? "" : query);
            if (parts.isEmpty()) return false;
            String start = String.join(" ", parts);
            for (int i = 0; i < words.size(); i++) {
                if (joined.get(i).startsWith(start)) return true;
                boolean all = true;
                for (String part : parts) {
                    boolean found = false;
                    for (String word : words.get(i)) if (word.startsWith(part)) { found = true; break; }
                    if (!found) { all = false; break; }
                }
                if (all) return true;
            }
            return false;
        }
    }

    /** The view outlined last (tests). */
    static java.lang.ref.WeakReference<View> lastRevealed = new java.lang.ref.WeakReference<>(null);

    private SettingsSearch() {}

    private static final java.util.regex.Pattern WORD_BREAK = java.util.regex.Pattern.compile("[^\\p{L}\\p{N}]+");

    /** Lower-case words of {@code text}, split at anything that isn't a letter or digit. */
    static List<String> words(String text) {
        List<String> out = new ArrayList<>();
        for (String word : WORD_BREAK.split(text.toLowerCase(Locale.ROOT)))
            if (!word.isEmpty()) out.add(word);
        return out;
    }

    /** True when every word of the query starts some word of {@code text}. */
    static boolean wordStarts(String text, List<String> query) {
        return wordStarts(words(text), query);
    }

    static boolean wordStarts(List<String> words, List<String> query) {
        for (String part : query) {
            boolean found = false;
            for (String word : words) if (word.startsWith(part)) { found = true; break; }
            if (!found) return false;
        }
        return true;
    }

    /** Settings matching {@code query}: names that start with it, then names with a word that
     *  does, then those found through their hand-picked extra words. Not the page name:
     *  "reset" no longer lists everything on "Backup, restore & reset"; each page has its own
     *  entry, found by its name. */
    static List<Entry> search(String query) {
        List<String> parts = words(query == null ? "" : query);
        List<Entry> out = new ArrayList<>();
        if (parts.isEmpty()) return out;
        String joined = String.join(" ", parts);
        for (int rank = 0; rank < 3; rank++)
            for (Entry entry : ENTRIES) {
                if (out.contains(entry)) continue;
                boolean match = switch (rank) {
                    case 0 -> String.join(" ", words(entry.title())).startsWith(joined);
                    case 1 -> wordStarts(entry.title(), parts);
                    default -> wordStarts(entry.title() + " " + entry.keywords(), parts)
                            || VoiceCommandsActivity.TITLE.equals(entry.title()) && VoiceCommands.says(parts);
                };
                if (match) out.add(entry);
            }
        return out;
    }

    static boolean openAccessPage(Activity from, Entry entry) {
        if (entry.page() != MainActivity.class) return false;
        int mode = "Shizuku".equals(entry.find()) ? PrivilegedSetupGate.SHIZUKU
                : "Root".equals(entry.find()) ? PrivilegedSetupGate.ROOT : PrivilegedSetupGate.NONE;
        if (mode == PrivilegedSetupGate.NONE) return false;
        PrivilegedSetupGate.setUp(from, mode);
        return true;
    }

    /** The intent that opens {@code entry}'s page at its setting. */
    static Intent intent(Activity from, Entry entry) {
        Intent intent = new Intent(from, entry.page());
        if (entry.find() != null) intent.putExtra(EXTRA_FIND, entry.find());
        if (entry.hubPage() != null) intent.putExtra(EXTRA_HUB_PAGE, entry.hubPage());
        return intent;
    }

    /** True when {@code text} is {@code label}, or starts with it followed by a non-letter
     *  ("Service shortcut  ● Not available", "Pages · 11 shown"). */
    static boolean labelMatches(CharSequence text, String label) {
        if (text == null) return false;
        // Reading text keeps its last two words together with a no-break space; match it as a space.
        String value = text.toString().replace(' ', ' ');
        if (!value.startsWith(label)) return false;
        return value.length() == label.length() || !Character.isLetterOrDigit(value.charAt(label.length()));
    }

    /** The first shown TextView (tree order) matching one of {@code find}'s labels. */
    static TextView findLabel(View root, String find) {
        for (String label : find.split("\\|")) {
            TextView found = first(root, label);
            if (found != null) return found;
        }
        return null;
    }

    private static TextView first(View view, String label) {
        if (view == null || view.getVisibility() != View.VISIBLE) return null;
        if (view instanceof TextView text && !(view instanceof android.widget.EditText)
                && labelMatches(text.getText(), label)) return text;
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = first(group.getChildAt(i), label);
                if (found != null) return found;
            }
        return null;
    }

    /** What to outline for a found label: the clickable row holding it, else the block it sits in
     *  (a card) just below the scrolling content. */
    static View outlineTarget(TextView label) {
        View content = null;
        for (View v = label; v.getParent() instanceof View parent; v = parent) {
            if (v.isClickable() || "settings-haptic-card".equals(v.getTag())
                    || SecurityPrivacyActivity.BUILD_NOTE_TAG.equals(v.getTag())) return v;
            if (parent instanceof ScrollView) { content = v; break; }
        }
        if (content == null) return label;
        View block = label;
        for (View v = label; v.getParent() instanceof View parent && parent != content; v = parent) block = parent;
        return block;
    }

    /** Scrolls {@code target} into view (a little room above it) and outlines it briefly. */
    static void reveal(View target) {
        ScrollView scroll = null;
        for (View v = target; v.getParent() instanceof View parent; v = parent)
            if (parent instanceof ScrollView s) { scroll = s; break; }
        if (scroll != null && scroll.getChildCount() > 0) {
            Rect rect = new Rect(0, 0, target.getWidth(), target.getHeight());
            scroll.offsetDescendantRectToMyCoords(target, rect);
            scroll.scrollTo(0, Math.max(0, rect.top - PodUi.dp(target.getContext(), 24)));
        }
        GradientDrawable outline = new GradientDrawable();
        outline.setColor(android.graphics.Color.TRANSPARENT);
        outline.setStroke(PodUi.dp(target.getContext(), 2), PodUi.SELECTED_FOCUS);
        outline.setCornerRadius(PodUi.dp(target.getContext(), 14));
        outline.setBounds(0, 0, target.getWidth(), target.getHeight());
        target.getOverlay().add(outline);
        lastRevealed = new java.lang.ref.WeakReference<>(target);
        target.postDelayed(() -> {
            android.animation.ValueAnimator fade = android.animation.ValueAnimator.ofInt(255, 0);
            fade.setDuration(400);
            fade.addUpdateListener(animation -> {
                outline.setAlpha((int) animation.getAnimatedValue());
                target.invalidate();
            });
            fade.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator animation) {
                    target.getOverlay().remove(outline);
                }
            });
            fade.start();
        }, OUTLINE_MS);
    }

    /** On a page opened from a result: waits for the page to be built (up to about two
     *  seconds), then scrolls to the label and outlines it. Runs once per opening. */
    static void revealOnOpen(Activity activity) {
        Intent intent = activity.getIntent();
        String find = intent == null ? null : intent.getStringExtra(EXTRA_FIND);
        if (find == null) return;
        intent.removeExtra(EXTRA_FIND);
        View decor = activity.getWindow().getDecorView();
        Runnable[] attempt = new Runnable[1];
        int[] tries = {0};
        attempt[0] = () -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            TextView label = findLabel(decor, find);
            if (label != null && label.getWidth() > 0) {
                reveal(outlineTarget(label));
                return;
            }
            // About 5 s: per-app pages load their app lists in the background.
            if (++tries[0] < 50) decor.postDelayed(attempt[0], 100);
        };
        decor.postDelayed(attempt[0], 150);
    }
}
