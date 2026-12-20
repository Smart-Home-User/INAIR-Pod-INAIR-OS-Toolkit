package app.inairos.toolkit;

import android.content.Context;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * The list behind the "All settings" page. One row per entry of the main page's settings search
 * ({@link SettingsSearch#ENTRIES}, the one index both pages share) except the Resources links (downloads, not settings)
 * and the page's own entry; each row adds a one-line description and, where the setting is one value, its current
 * value and its default, read through the same getters the settings use. "Hidden by default" marks what is off until
 * turned on (the Wallpaper page, Draw mode). Pure apart from the value readers.
 */
final class AllSettingsCatalog {
    private AllSettingsCatalog() {}

    /** The page's own title (its search entry isn't listed on it). */
    static final String TITLE = "All settings";

    /** A setting's current value and its default, as short labels. */
    record Value(Function<Context, String> current, String defaultLabel) {}

    /**
     * One row of the page. {@code also}: search entries for parts of the same popup, shown as this one row (a search
     * for one of them finds the row).
     */
    record Row(SettingsSearch.Entry entry, String description, Value value, boolean hiddenByDefault,
            List<SettingsSearch.Entry> also) {
        /** The row's name: a popup's name where the entry names what opens it. */
        String name() { return entry.title(); }

        /** Whether a search found this row (its entry, or one of the entries it stands for). */
        boolean foundIn(java.util.Collection<SettingsSearch.Entry> found) {
            if (found.contains(entry)) return true;
            for (SettingsSearch.Entry part : also) if (found.contains(part)) return true;
            return false;
        }

        String current(Context context) { return value == null ? null : value.current().apply(context); }

        /** Differs from its default (a hidden-by-default thing that is now shown counts too). */
        boolean changed(Context context) {
            return value != null && !value.defaultLabel().equals(current(context));
        }
    }

    static String onOff(boolean on) { return on ? "On" : "Off"; }

    private static Value bool(Function<Context, Boolean> reader, boolean byDefault) {
        return new Value(c -> onOff(reader.apply(c)), onOff(byDefault));
    }

    private static final String[] PREVIOUS_WINDOW = {"Keep open", "Ask before closing", "Close automatically"};

    /** Current and default values, by the setting's search title. Defaults match the getters (source check). */
    static final Map<String, Value> VALUES = Map.ofEntries(
            Map.entry("Start on boot", bool(AppPreferences::isStartOnBootEnabled, true)),
            Map.entry("Haptic strength", new Value(c -> AppPreferences.getHapticStrength(c).label,
                    AppPreferences.HapticStrength.MEDIUM.label)),
            Map.entry("Widget Deck", bool(AppPreferences::isWidgetDeckEnabled, true)),
            Map.entry("Single window · When switching apps", new Value(c -> PREVIOUS_WINDOW[AppPreferences.getPreviousWindowPolicy(c)],
                    PREVIOUS_WINDOW[1])),
            Map.entry("Multi-window · When all 6 windows are open", new Value(c -> switch (AppPreferences.getFullWindowPolicy(c)) {
                case WindowCapacity.ASK -> "Ask which window to close";
                case WindowCapacity.KEEP -> "Keep all 6 windows open";
                default -> "Let INAIR decide";
            }, "Let INAIR decide")),
            Map.entry("Gesture popup style", new Value(c -> AppPreferences.getGesturePopupStyle(c).label,
                    AppPreferences.GesturePopupStyle.AUTOMATIC.label)),
            Map.entry("Gesture popup duration", new Value(c -> AppPreferences.getPopupDuration(c).label,
                    AppPreferences.PopupDuration.BRIEF.label)),
            Map.entry("Hide cursor in custom gestures", bool(AppPreferences::shouldHideCustomCursor, true)),
            Map.entry("Center touch + Home tap", new Value(c -> AppPreferences.getCenterHomeAction(c, true).label,
                    AppPreferences.ShortcutAction.WINDOW_CONTROLS.label)),
            Map.entry("Center touch + Volume press", new Value(c -> ShortcutActionChoices.label(
                    AppPreferences.getCenterVolumeAction(c, true), ShortcutActionChoices.SOURCE_CENTER_VOLUME),
                    ShortcutActionChoices.CYCLE_LABEL)),
            Map.entry("Preferred widget", new Value(c -> AppPreferences.getPreferredHomeWidget(c).label,
                    AppPreferences.WidgetPage.CLOCK.label)),
            Map.entry(PageIndicator.TITLE, new Value(c -> PageIndicator.LABELS[PageIndicator.get(c)],
                    PageIndicator.LABELS[PageIndicator.ALWAYS])),
            Map.entry(WidgetCloseButton.TITLE, new Value(c -> WidgetCloseButton.LABELS[WidgetCloseButton.get(c)], WidgetCloseButton.LABELS[WidgetCloseButton.TOUCH])),
            Map.entry(StatusRowMode.TITLE, new Value(c -> StatusRowMode.LABELS[StatusRowMode.get(c)],
                    StatusRowMode.LABELS[StatusRowMode.ALWAYS])),
            Map.entry(PodVolumeOverlaySettings.TITLE, bool(PodVolumeOverlaySettings::enabled, true)),
            Map.entry("Wallpaper", new Value(c -> AppPreferences.isWidgetPageEnabled(c, AppPreferences.WidgetPage.WALLPAPER)
                    ? "Shown" : "Hidden", "Shown")),
            Map.entry("Draw gestures", new Value(c -> GestureModeSettings.cycle(c).isShown(GestureModeOrder.ordinalOf("DRAW"))
                    ? "Draw mode shown" : "Draw mode hidden", "Draw mode hidden")),
            Map.entry("Draw strictness", new Value(c -> DrawGestureMatcher.strictnessName(DrawGestureStore.strictness(c)),
                    DrawGestureMatcher.strictnessName(DrawGestureStore.DEFAULT_STRICTNESS))),
            Map.entry("Draw result on the external display", new Value(
                    c -> DrawSettingsActivity.RESULT_TITLES[DrawGestureStore.resultCard(c)],
                    DrawSettingsActivity.RESULT_TITLES[DrawGestureStore.RESULT_ALWAYS])),
            Map.entry("Network media controls", bool(AppPreferences::areRemoteCastControlsEnabled, false)),
            Map.entry("QR type", new Value(c -> AppPreferences.getQrType(c).label, AppPreferences.QrType.WEBSITE.label)),
            Map.entry("Shake to clear sketch", bool(AppPreferences::isSketchShakeClearEnabled, true)),
            Map.entry("Slow movement precision", bool(BluetoothMouseSettings::slowPrecision, true)),
            Map.entry("Bluetooth Input hold to drag", bool(BluetoothMouseSettings::hold, true)),
            Map.entry("Fan when the Pod is hot", new Value(c -> FanHeatRule.on(c) == 0 ? "Off"
                    : FanHeatRule.label(FanHeatRule.on(c), FanHeatRule.fahrenheit()), "Off")),
            Map.entry(AndroidDarkTheme.SEARCH_TITLE, new Value(c -> AndroidDarkTheme.state(c) == 1 ? "On" : "Off", "Off")),
            Map.entry(PerAppAutomationsActivity.HEAT_SPEED_LABEL, new Value(c -> FanHeatRule.SPEED_CHOICES[
                    FanHeatRule.full(c) ? 1 : 0], FanHeatRule.SPEED_CHOICES[0])),
            Map.entry("Bluetooth Input connection", new Value(c -> ClassicInputSettings.on(c)
                    ? BluetoothConnectionView.CLASSIC : BluetoothConnectionView.LE, BluetoothConnectionView.LE)),
            Map.entry("Air mouse speed", new Value(c -> String.format(java.util.Locale.ROOT, "%.2f×",
                    BluetoothMouseSettings.airSpeed(c)), String.format(java.util.Locale.ROOT, "%.2f×",
                    BluetoothMouseSettings.DEFAULT_AIR_SPEED))),
            Map.entry("Air mouse: Move only while touching", bool(BluetoothMouseSettings::airTouchOnly,
                    BluetoothMouseSettings.DEFAULT_AIR_TOUCH)),
            Map.entry("Bluetooth Input Reader page keys", bool(BluetoothMouseSettings::readerPageKeys, false)),
            Map.entry("Bluetooth Input fast swipe acceleration", new Value(
                    c -> TrackpadPointerFeel.extraLabel(BluetoothMouseSettings.extraAcceleration(c)), "Off")),
            Map.entry("Air mouse acceleration", new Value(c -> BluetoothMouseSettingsPanel.airAccelText(
                    BluetoothMouseSettings.airAcceleration(c)).replace(BluetoothMouseSettingsPanel.AIR_ACCEL_LABEL + " · ", "")
                    .replace(" (Default)", ""), "Up to 2×")),
            Map.entry("Air mouse smoothing", new Value(
                    c -> BluetoothMouseSettingsPanel.AIR_SMOOTHING_NAMES[BluetoothMouseSettings.airSmoothing(c)], "Off")),
            Map.entry("Air mouse hold to drag", bool(BluetoothMouseSettings::airHold, BluetoothMouseSettings.DEFAULT_AIR_HOLD)),
            Map.entry("Trackpad slow movement precision", bool(TrackpadSettings::smoothPointer, true)),
            Map.entry("Reduce system acceleration", bool(TrackpadSettings::accelerationCompensation, false)),
            Map.entry("Trackpad fast swipe acceleration", new Value(
                    c -> TrackpadPointerFeel.extraLabel(TrackpadSettings.extraAcceleration(c)), "Off")),
            Map.entry("Trackpad two-finger mouse wheel", bool(TrackpadSettings::twoFingerWheel, false)),
            Map.entry("Fix Trackpad clicks in Flutter apps", bool(TrackpadSettings::flutterClickFix,
                    TrackpadSettings.DEFAULT_FLUTTER_CLICKS)),
            Map.entry("Bluetooth Input start in", new Value(c -> {
                int start = BluetoothMouseSettings.startMode(c);
                return start < 0 ? BluetoothMouseSettingsPanel.LAST_USED : BluetoothInputMode.label(start);
            }, BluetoothMouseSettingsPanel.LAST_USED)),
            Map.entry("Sound Meter weighting & response", new Value(c ->
                    SoundWeighting.unit(AppPreferences.getSoundMeterWeighting(c)) + " · "
                            + SoundResponse.label(AppPreferences.getSoundMeterResponse(c)),
                    SoundWeighting.unit(SoundWeighting.A) + " · " + SoundResponse.label(SoundResponse.SLOW))),
            Map.entry("Sound Meter high-pitch correction", new Value(c -> AppPreferences.isSoundMeterTrebleBoost(c) ? "Auto" : "Off", "Auto")),
            Map.entry("Window layout default", new Value(c -> AppPreferences.getDefaultWindowLayout(c).label,
                    AppPreferences.WindowLayout.FOLLOW.label)),
            Map.entry("Speech recognition offline or online", new Value(c -> VoiceCommandSettings.online(c)
                    ? "Online" : "Offline", "Offline")),
            Map.entry("Ask before closing an app", bool(VoiceCommandSettings::askBeforeClosing, true)),
            Map.entry("Show what I said", bool(VoiceCommandSettings::showHeard, true)),
            Map.entry("Voice command sounds", bool(VoiceCommandSettings::sounds, true)),
            Map.entry("Your own voice phrases", new Value(c -> {
                int count = VoiceCommandSettings.ownPhrases(c).size();
                return count == 0 ? "None" : count == 1 ? "1 phrase" : count + " phrases";
            }, "None")));

    /** Off until turned on: Draw mode with its pages. */
    static final Set<String> HIDDEN_BY_DEFAULT = Set.of("Draw gestures", "Record a drawn gesture",
            "Test drawn gestures", "Draw settings", "Draw strictness", "Draw result on the external display");

    /** One line each: what the setting does. Every listed row has one (source check). */
    static final Map<String, String> DESCRIPTIONS = Map.ofEntries(
            // Main page
            Map.entry("Toolkit service", "Starts or stops Toolkit's controller for the Pod's touch and buttons."),
            Map.entry("Manage Shizuku", "Check the current session. Pair, start or stop Shizuku, manage its auth key or change builds."),
            Map.entry("Manage root access", "Check or request root access, set up Pod widget startup and read the root guide."),
            Map.entry("Widget Deck", "Shows Toolkit's widgets on the Pod's own screen."),
            Map.entry("Window controls", "Display mode, detected resolutions for HDMI, USB-C DisplayPort and XR glasses, current output, stacked app windows, window shape and distance."),
            Map.entry("Start on boot", "Starts Toolkit by itself after the Pod restarts."),
            Map.entry("Haptic strength", "How strongly the Pod vibrates for taps and gestures."),
            // Settings
            Map.entry("Settings", "Startup, backups, window behavior and per-app settings."),
            Map.entry("Pod widget startup", "Choose Off, Standard or the root startup script. Widgets open at startup when no external display is connected."),
            Map.entry(InairSettings.TITLE, "Control AR Space, Edge Fade Effect and the fan on the Pod. Fan mode is Auto (INAIR’s Default), Silent, Custom or Off; it’s greyed out while an app’s fan automation or the heat rule is running the fan."),
            Map.entry(FanSpeed.TITLE, "Runs the fan at one steady speed, from 5% to 65%, while an external display is connected. Not included in backups."),
            Map.entry(FanCurve.SEARCH_TITLE, "Custom fan speed’s By temperature tab on Pods with a fan: a speed up to and over each of three temperatures, slowing again 5° lower, with a graph and the temperature now. Also speed up under heavy CPU or GPU load lets INAIR run one of your faster rows when CPU or GPU load is high; the line under it shows the Pod’s load levels. Automations set to Auto use it; it’s the Pod’s own setting, not backed up."),
            Map.entry(AndroidDarkTheme.SEARCH_TITLE, "Android’s dark theme for pages INAIR doesn’t style itself (hidden settings pages other apps open) and apps that follow the system theme. INAIR’s Settings, its app installer and Toolkit are always dark. Changing it restarts INAIR’s Home and closes apps open on the external display. Android’s own setting, not backed up."),
            Map.entry("INAIR Display & Sound", "Opens INAIR's Display & Sound settings."),
            Map.entry("INAIR General settings", "Opens INAIR's General settings."),
            Map.entry("Remove root access", "Stops Toolkit's root helper and removes it from Magisk's Superuser list."),
            Map.entry("Developer options & wireless debugging", "INAIR OS's steps for Developer options and Accessibility."),
            Map.entry("Single window · When switching apps", "What happens to the previous window when you open or switch apps."),
            Map.entry("Multi-window · When all 6 windows are open", "Applies when Toolkit's App Drawer or an automation opens a new app window. Apps opened from INAIR Home or the Dock aren't affected."),
            Map.entry("Reset preferred distance", "Restore the default saved distance for multi-window mode."),
            Map.entry("Multi-window distance", "How far away windows appear in multi-window mode."),
            Map.entry("Backup, restore & reset", "Back up settings to a file, restore them, or reset preferences."),
            Map.entry("App window layouts", "Portrait, landscape or widescreen windows, per app."),
            Map.entry("Window position", "Where an app's window goes when it opens in Multi-window: top center, bottom center, or center & recenter view."),
            Map.entry("Per-app AI 3D", "Turns AI 3D on for chosen apps in each window mode. Adjust depth on the app title bar."),
            // Permissions
            Map.entry("Permissions", "Which Android permissions Toolkit has, with shortcuts to grant them."),
            Map.entry("Protected controls", "Whether Shizuku or Root is ready for Toolkit's protected controls."),
            Map.entry("Sensor check", "Whether the Pod's compass, level and magnetometer sensors respond."),
            Map.entry("Microphone access", "For Sound Meter, voice search and Voice in Bluetooth Input."),
            Map.entry("Notifications", "Lets Toolkit show its service status and pairing notices."),
            Map.entry("Display over other apps", "Lets Toolkit show its widgets and windows over other apps."),
            Map.entry("Notification access", "Lets Toolkit see media notifications, Shizuku's pairing request and when Shizuku rejects the auth key."),
            Map.entry("Location access", "Needed once to work out the compass's true-north offset."),
            Map.entry("Camera access", "Needed by the USB Camera widget."),
            Map.entry("Nearby devices", "Needed by the Bluetooth mouse."),
            // Button remapping
            Map.entry(ButtonRemappingActivity.TITLE, ButtonRemappingActivity.DESCRIPTION),
            Map.entry("Service shortcut", "Hold the center and Volume to start or stop Toolkit's service."),
            Map.entry("Screenshots", "Take screenshots with the Pod's buttons."),
            Map.entry("External display shortcuts", "Button shortcuts while an external display is connected."),
            Map.entry("Pod screen shortcuts", "Button shortcuts on the Pod's own screen."),
            Map.entry("Long-press Home", "What holding the Home button does."),
            Map.entry("Center touch + Home tap", "What touching the center and tapping Home does (external display connected)."),
            Map.entry("Center touch + Volume press", "What holding the center and briefly pressing Volume does (external display connected)."),
            Map.entry("Edge hold shortcuts", "Actions for holding an edge of the Pod's touchscreen."),
            Map.entry("Touch zones", "How far the edge-hold zones reach into the touchscreen."),
            // Gestures
            // Custom gestures is the modes page; its gear opens Gesture settings (popup and cursor).
            Map.entry("Custom gestures", "Which gesture modes the Pod cycles through instead of the air mouse, and in what order."),
            Map.entry("Gesture settings", "Gesture popups and the cursor while custom gestures are on."),
            Map.entry("Gesture popup style", "How gesture and voice popups look on the external display."),
            Map.entry("Gesture popup duration", "How long gesture popups stay on the external display."),
            Map.entry("Reset gesture popup settings", "Puts the gesture popup's style and duration back to their defaults."),
            Map.entry("Hide cursor in custom gestures", "Hides the air-mouse cursor while custom gestures are on."),
            Map.entry("Trackpad settings", "Cursor speed, smoothing, hold to drag and taps for Trackpad."),
            Map.entry("Reader settings", "Choose page turning and zoom for Reader. Reset selects the defaults and Done saves."),
            Map.entry(ScrollSettingsPanel.TITLE, "Choose scrolling speed and direction. Reset selects the defaults and Done saves."),
            Map.entry("Trackpad slow movement precision", "Makes slow pointing finer and steadies the cursor when tapping."),
            Map.entry("Reduce system acceleration", "Experimental correction for changes in cursor travel at different finger speeds."),
            Map.entry("Reset Trackpad defaults", "Previews Trackpad gesture defaults. Done saves them."),
            Map.entry("Trackpad fast swipe acceleration", "Makes fast swipes move Trackpad's cursor farther."),
            Map.entry("Trackpad two-finger mouse wheel", "Two fingers scroll like a mouse wheel instead of dragging the content."),
            Map.entry("Fix Trackpad clicks in Flutter apps", "Re-sends Trackpad taps as normal clicks in apps built with Flutter, which ignore them otherwise."),
            Map.entry("Show all modes", "Shows every gesture mode again, hidden ones too."),
            Map.entry("Reset gesture order", "Puts the gesture modes back in their default order."),
            Map.entry("Gesture guides", "How each gesture mode works."),
            Map.entry("Draw gestures", "Shapes you draw on the Pod to run actions (Draw mode)."),
            Map.entry("Record a drawn gesture", "Record a new shape for Draw mode."),
            Map.entry("Test drawn gestures", "See what matches, which gestures are off and when two are too close to call. No actions run."),
            Map.entry("Draw settings", "Strictness and the result card for all your drawn gestures."),
            Map.entry("Draw strictness", "How closely a drawing must match its recording."),
            Map.entry("Draw result on the external display", "When the card after a drawing shows: always, only when one runs, or never."),
            Map.entry("Reset Draw settings", "Puts Strictness and the card on the external display back to their defaults; gestures stay."),
            // Widget Deck
            Map.entry("Customize Widget Deck", "Choose, hide and arrange the widget pages."),
            Map.entry("Preferred widget", "The page the Pod screen opens on."),
            Map.entry("Show all pages", "Shows every widget page again, hidden ones too."),
            Map.entry("Reset page order", "Puts the widget pages back in their default order."),
            Map.entry("Open Pod widgets at startup", "Opens the widgets when the Pod starts."),
            Map.entry("Show widgets on wake", "Opens your preferred widget when the Pod wakes unlocked with no external display."),
            Map.entry("Widget screenshots", "How the screenshot shortcut captures the Pod screen."),
            Map.entry(PageIndicator.TITLE, "When the page number and chevrons show at the bottom."),
            Map.entry("Wallpaper", "A photo page for the Pod screen; tap + to choose a photo."),
            Map.entry("Reset zoom & position", "Shows the wallpaper photo at its default zoom and position again."),
            Map.entry(WidgetCloseButton.TITLE, "When the X appears on the Pod widgets."),
            Map.entry(StatusRowMode.TITLE, "When the battery and Wi-Fi icons show at the top."),
            Map.entry(PodVolumeOverlaySettings.TITLE, "A volume ring when you press Volume on INAIR's own screen."),
            Map.entry("Remote Controls", "Bluetooth Input, Media Controls and Wi-Fi remotes for LG, Samsung and Android TV."),
            Map.entry(LowPowerStandby.TITLE, "Android’s setting that can pause TV and media remotes’ network while the Pod is idle. INAIR OS turns it on by default; changing it needs Shizuku or Root. Also on Pod Settings."),
            Map.entry("Bluetooth Input", "Use the Pod as a trackpad, air mouse, remote, page turner or voice keyboard for a Bluetooth PC, phone or tablet."),
            Map.entry("Slow movement precision", "Slow finger movements move the Bluetooth cursor more finely."),
            Map.entry("Bluetooth Input hold to drag", "Hold, wait for the vibration, then move to drag with the Bluetooth trackpad."),
            Map.entry("Fan when the Pod is hot", "On Pods with a fan: the fan goes to Auto from a processor temperature, over app fan rules, until the Pod cools."),
            Map.entry(PerAppAutomationsActivity.IR_SEARCH, "An automation sends one learned IR button when it runs: when an app opens or closes, the display connects or disconnects, or 3D display mode starts or ends."),
            Map.entry(PerAppAutomationsActivity.HEAT_SPEED_LABEL, "While the Pod is hot: INAIR’s Default speeds, or full speed (65%, the most INAIR allows)."),
            Map.entry("Bluetooth Input connection", "Hold a paired device and choose Advanced to switch Bluetooth Input for all devices. LE can retry once if the first connection fails. Initial Classic setup needs root. Saved devices may need Re-pair once."),
            Map.entry("Reset Bluetooth Input trackpad defaults", "Restores Bluetooth Trackpad defaults. In the popup, Done saves the change."),
            Map.entry("Air mouse speed", "How far the cursor moves when you turn or tilt the Pod in Air mouse."),
            Map.entry("Air mouse: Move only while touching", "Air mouse points only while a finger rests on the Pod screen."),
            Map.entry("Reset Air mouse defaults", "Puts all of Air mouse's settings back to their defaults."),
            Map.entry("Bluetooth Input scroll speed & direction", "How far and which way two-finger scrolling moves the page, for the trackpad and Air mouse."),
            Map.entry("Bluetooth Input fast swipe acceleration", "Makes fast swipes move the Bluetooth cursor farther."),
            Map.entry("Air mouse acceleration", "How much farther quick turns move the cursor than slow ones."),
            Map.entry("Air mouse smoothing", "Steadies a shaky hand; higher adds a little delay."),
            Map.entry("Air mouse hold to drag", "Hold a finger until the Pod vibrates, then turn the Pod to drag."),
            Map.entry("Air mouse invert", "Reverses left and right, or up and down, in Air mouse."),
            Map.entry("Bluetooth Input Reader page keys", "Reader turns pages with Page Up/Down instead of the arrow keys."),
            Map.entry("Bluetooth Input mode list", "Choose which modes the Pod shows and their order. You can also hold a tile in the mode list."),
            Map.entry("Bluetooth Input start in", "Open the last input mode used with each paired device, or choose one mode for every connection."),
            Map.entry("Pod Settings", "The Pod Settings page: brightness, keep awake, access shortcuts and Low Power Standby."),
            Map.entry("Pod brightness", "The Pod screen's brightness."),
            Map.entry("Keep screen awake", "Which widget pages keep the Pod screen on."),
            Map.entry("Android Widget", "Choose, set up and size the Android widget on its page."),
            Map.entry("Keep accessibility running", "Turns chosen accessibility services back on if they stop."),
            // The Shizuku intents page ("Intents for automation apps" in the Shizuku controls)
            Map.entry(ShizukuIntentsActivity.TITLE, "The actions automation apps can send to Shizuku, and its watchdog where the build has one."),
            Map.entry("Shizuku watchdog", "Restarts Shizuku if it stops unexpectedly; turn it on or off here."),
            // The Resources tab's licenses page
            Map.entry(SecurityPrivacyActivity.TITLE, SecurityPrivacyActivity.SUMMARY),
            Map.entry(SecurityPrivacyActivity.BUILD_NOTE_TITLE, SecurityPrivacyActivity.BUILD_NOTE),
            Map.entry(OpenSourceLicensesActivity.TITLE, OpenSourceLicensesActivity.SUMMARY),
            Map.entry("USB Camera", "Camera setup, borescope access, lens switching and preview history."),
            Map.entry(CaptureStylesDialog.CAMERA_STYLE_TITLE, "Choose how USB camera photos and videos look."),
            Map.entry("Video size", "Stream resolution for UVC cameras. Check camera input and choose the save resolution for the DEPSTECH borescope."),
            Map.entry(PodWidgetSetupLayout.CAPTURE_TITLE, "Choose separate styles for Pod screenshots and USB camera photos and videos."),
            Map.entry("Open an app or run a shortcut", "Choose a launcher app or published shortcut for a display automation."),
            Map.entry("Reset picture settings", "Puts the camera's brightness and contrast back to default."),
            Map.entry("Media Controls", "Media and cast controls on the Pod."),
            Map.entry("Network media controls", "Control media playing on TVs and devices on your network. Turn it on in Remotes under TVs or Streaming. IR works with this off."),
            Map.entry("Remotes", "Control TVs, streaming devices and IR devices such as ACs, fans and lights: LG, Samsung, Vizio, Android TV, Google TV, Fire TV, Apple TV, Roku, ADB devices, learned IR remotes and the AnyMote Home hub."),
            Map.entry("Paired devices", "Pair and manage LG and Samsung TVs, Android TV, Google TV, Fire TV, Apple TV and Roku, and add IR remotes."),
            Map.entry(TvRemoteSetupActivity.IR_TITLE, "TV, AC, light, fan and other IR remotes sent through a USB IR blaster plugged into the Pod or the AnyMote Home hub. Add them here or on the Pod; learn buttons, test a saved button or one burst, save for later or check hub output with a USB IR receiver. Match a TV remote online and try commands by brand and model on the Pod. Backed up with your settings."),
            Map.entry("IR hub", "Pair the AnyMote Home Bluetooth IR hub: press its pair button, then Pair within a minute. On the Pod it's under + Add an IR remote. You can try saved buttons with either device. While a remote that uses it is open, Toolkit tries to reconnect if the link drops. The dot shows the link to the hub. The TV cannot confirm an IR button press. The pairing stays on this Pod."),
            Map.entry("AC remote", "An IR AC remote laid out like a wall remote: a display, Temp, Mode, Fan speed and the AC's own buttons. Teach each button on the Pod using your original remote."),
            Map.entry(DeviceGroupsCard.TITLE, "Group TVs, streaming devices, IR remotes and Bluetooth Input devices, like Living Room. The Pod's device lists show one group from their group menu."),
            Map.entry("Flip page", "Control how an IR remote, its options and recording tests turn on the Pod. Automatic follows tilt with USB IR or the IR hub. Choose Always for upside down or Never for upright."),
            Map.entry("Send through", "Per IR remote: Automatic (USB IR when ready, otherwise the IR hub), USB IR only, or IR hub only."),
            Map.entry("Fan and light remotes", "A ceiling fan (Off, Low, Med, High, Light, Timer) or tower fan page, and a color light (colors, effects, My colors) or Mode and Speed light. Buttons on the Pod picks which buttons show."),
            Map.entry("Settings button key", "Per Android TV: send the Settings key, or Menu where Menu opens Settings."),
            Map.entry("Media receivers", "Find a Google Cast or Samsung YouTube receiver for Media Controls, or save its address."),
            Map.entry("ADB devices", "Unencrypted. Authorize a network ADB device for Remotes and Media Controls."),
            Map.entry("QR Card", "A QR code page for Wi-Fi, a website or text."),
            Map.entry("QR type", "What the QR Card holds: Wi-Fi, a website or text."),
            Map.entry("Delete saved QR Card", "Removes the saved QR Card."),
            Map.entry("Sketchpad", "A drawing page on the Pod screen, with shapes you can move, resize and color, and Save as image."),
            Map.entry("Shake to clear sketch", "Shake the Pod to clear the sketch."),
            Map.entry("Brush size", "The Sketchpad's pen width."),
            Map.entry("Brush color", "The Sketchpad's pen color."),
            Map.entry("Eraser size", "The Sketchpad's eraser width."),
            Map.entry("Canvas background", "The Sketchpad's background color."),
            Map.entry("Reset Sketchpad settings", "Puts the Sketchpad's brush, eraser and canvas settings back to their defaults."),
            Map.entry("Utilities", "Bubble Level, Sound Meter, Compass and Magnetometer pages."),
            Map.entry("Bubble Level", "A spirit level from the Pod's sensors."),
            Map.entry("Sound Meter", "The sound level from the Pod's microphone."),
            Map.entry("Sound Meter weighting & response", "dB(A), dB(C) or dB(Z), and Slow or Fast, for the Sound Meter."),
            Map.entry("Sound Meter high-pitch correction", "Auto gently lifts 2 to 6 kHz, which the Pod's microphone picks up weakly, only when those sounds are loud enough to measure. Whistles, hiss and beeps still read low. Off shows the microphone as it is."),
            Map.entry("Compass", "The heading from the Pod's sensors."),
            Map.entry("Magnetometer", "The magnetic field strength from the Pod's sensor."),
            Map.entry("Magnetometer alert", "Vibrates when the magnetic field changes by this much."),
            Map.entry("True north", "Shows true north on the compass instead of magnetic north."),
            // Battery, updates, backups, per-app pages
            Map.entry("Battery & background", "Battery optimization and background running for Toolkit."),
            Map.entry(RestrictedSettingsActivity.TITLE, "Manage accessibility services. For a trusted app installed from an APK, allow restricted settings if Android blocks its service."),
            Map.entry("Battery optimization", "Lets Toolkit keep running while the screen is off."),
            Map.entry("Run in background", "Whether Android lets Toolkit run in the background."),
            Map.entry("App updates", "Toolkit's own updates from GitHub."),
            Map.entry("Check for updates", "Looks for a newer Toolkit release."),
            Map.entry("Password-protect this backup", "Checks password strength on this device as you choose a password for the backup."),
            Map.entry("Back up settings", "Saves your settings to a protected backup or an unencrypted JSON file."),
            Map.entry("Restore settings", "Loads settings from a backup file."),
            Map.entry("What a backup contains", "Which settings a backup includes and leaves out."),
            Map.entry("Reset preferences", "Puts Toolkit's preferences back to their defaults."),
            Map.entry("Erase all Toolkit app data", "Removes all of Toolkit's data, like a fresh install."),
            Map.entry("Window layout default", "The layout for apps without a rule of their own."),
            Map.entry("Reset window layouts", "Removes every per-app window layout."),
            Map.entry("Clear window position rules", "Removes every per-app window position."),
            Map.entry("Clear AI 3D app rules", "Removes every per-app AI 3D rule."),
            Map.entry("Clear gesture mode rules", "Removes every per-app gesture mode rule."),
            Map.entry("Per-app gesture mode", "Switch the gesture mode while an app is focused (Single-window) or fullscreen (Multi-window)."),
            Map.entry("Single-window and Multi-window automations", "Each window mode has its own actions, on its own tab."),
            Map.entry("Copy actions from the other window mode", "Makes this tab's layout, AI 3D and gesture mode match the other tab's."),
            Map.entry("Test an automation", "Run a rule now and see what each action did."),
            Map.entry("When an external display connects", "Opens up to six apps in order in 2D Multi-window. Can recenter, show Window Controls or the App Drawer, and set the gesture mode. Includes separate app and App Drawer skip options."),
            Map.entry("When 3D display mode starts", "Choose an app and optionally enable AI 3D after it opens when INAIR switches to 3D. Includes separate skip options for the selected app and the App Drawer."),
            Map.entry("When 3D display mode ends", "Actions to run when INAIR switches back to 2D. Includes separate skip options for the selected app and the App Drawer."),
            Map.entry("When an external display disconnects", "The External display card's Disconnects tab: shows your preferred widget or another page on the Pod, and can close the apps that were on the external display after a wait."),
            Map.entry("Close apps on the external display", "When the display disconnects, closes the app windows that were on the external display after a wait. Toolkit, Shizuku, the keyboard and INAIR's own apps stay. Stops if the display comes back."),
            Map.entry("Show on the Pod when the display disconnects", "Widget Deck's preferred widget, another widget page or nothing."),
            Map.entry("External display: Connects | Disconnects", "One card with a tab for each: what runs when the display connects and when it disconnects."),
            Map.entry("3D display mode: Starts | Ends", "One card with a tab for each: what runs when 3D display mode starts and when it ends."),
            Map.entry("Copy an automation to another app", "Copies an app's rule to another app from the card's ⋮ menu."),
            Map.entry("Preview automation", "Open an automation’s gear menu to review this tab’s actions, waits and conditions without running it."),
            Map.entry("Recent runs", "See recent results grouped by run, including skipped or stopped steps."),
            Map.entry("Recenter or fullscreen when an app opens", "Recenter view or make a new window fullscreen in Multi-window."),
            Map.entry("Run automation", "A button, touch zone or drawn gesture runs a saved automation."),
            Map.entry(AppPreferences.ShortcutAction.SEND_IR.label, "Assign a saved TV or streaming command or a learned IR button to a button, touch zone or drawn gesture. The gear opens Paired devices. Network shortcuts need Remote Controls and stay on this Pod."),
            Map.entry("Open gesture list", "A Home or edge shortcut opens the list of gesture modes to choose from."),
            Map.entry("Show a popup when an automation runs", "A short popup on the external display names the automation."),
            Map.entry("Show action details on cards", "Each automation card writes out all its actions. Off by default: a cyan count per tab shows them when pointed at or tapped."),
            Map.entry("Clear recenter and fullscreen rules", "Removes every per-app recenter and fullscreen rule."),
            Map.entry("Wait before running", "Delays an automation's actions, up to 10 minutes; it runs only if things are still ready."),
            Map.entry("Wait between actions", "A display automation can wait after each action before the next one."),
            Map.entry("Wait before an app's gesture mode", "Delays an app rule's gesture mode after the app gets focus."),
            Map.entry("Wait before recenter or fullscreen", "Delays an app rule's recenter or fullscreen after a new window opens."),
            Map.entry("Open companion apps", "Opens up to five selected apps when a new app window opens in 2D Multi-window. Already open apps are skipped."),
            Map.entry("When an app closes", "After an app's last window closes, runs the display automation's actions: opens apps or shortcuts, recenters, shows Window Controls or the App Drawer, sets gesture and fan mode, or closes its companion apps."),
            Map.entry("Wait before window position", "Delays an app rule's window position after a new window opens."),
            Map.entry("Wait before AI 3D", "Delays an app rule's AI 3D after the app opens or you come back to it."),
            Map.entry("Make app fullscreen", "A button, touch zone or drawn gesture that only enters fullscreen."),
            Map.entry("Go to desktop", "Takes the fullscreen app back to the desktop, like INAIR's top bar."),
            Map.entry(PerAppAutomationsActivity.CLOSE_OTHERS, "When the selected app is already open in Single-window, keep it and close the other app windows."),
            Map.entry(PerAppAutomationsActivity.BRING_FORWARD, "In Single-window, switch to the selected app when it is already open behind another app. Keep both windows open."),
            Map.entry(PerAppAutomationsActivity.DESKTOP_FIRST, "In Multi-window, a display or 3D display mode automation can leave fullscreen before its other actions."),
            Map.entry(WindowPositionRules.ACTION_CENTER, "A button, touch zone or drawn gesture that moves the focused window to the middle and centers the view."),
            Map.entry(WindowPositionRules.ACTION_TOP, "A button, touch zone or drawn gesture that pins the focused window at the top center."),
            Map.entry(WindowPositionRules.ACTION_BOTTOM, "A button, touch zone or drawn gesture that moves the focused window to the middle of the bottom row."),
            Map.entry("Recenter view in a display automation", "In Multi-window, a display or 3D display mode automation can recenter the view."),
            Map.entry("Rename an automation", "A name shows on the card in place of its actions, and in Recent runs."),
            Map.entry("Why an automation waited", "Recent runs says how long a display automation waited, and for what."),
            Map.entry(PerAppAutomationsActivity.AGAIN_TITLE, "In each automation's gear menu: start over (the default) or let the earlier run finish."),
            Map.entry(PerAppAutomationsActivity.AT_BOOT, "The external display automation can also run when the Pod starts with the display plugged in."),
            Map.entry("Recent runs for one automation", "Use the editor’s gear menu to see that automation’s recent results."),
            Map.entry("Turn an automation on or off", "Each card's switch turns its automation off without removing it."),
            Map.entry("Sort automations", "Order app rules by name in either direction or by the time they last triggered."),
            Map.entry("Filter automations", "Show rules matching every checked property and action in the selected window mode."),
            Map.entry("Move an automation to another app", "In its editor, tap the app's name and choose another app; Save moves it there."),
            Map.entry("When you leave the app (gesture mode)", "Go back to the earlier mode, switch to Native Air Mouse or keep the app's gesture mode."),
            Map.entry("App groups", "Give several apps the same actions in one place; an app's own choices win."),
            Map.entry("When a group's last app closes", "An app group's Closes tab: runs when its last open app closes, unless that app has close actions of its own."),
            Map.entry("Skip a group's action for one app", "In an app's editor, Skip here leaves out one of its group's actions."),
            Map.entry("Remove all automations", "Removes every app automation, every app group and the display (connects and disconnects) and 3D actions."),
            Map.entry("Shizuku stop time", "When Toolkit last saw Shizuku stop, shown while it isn't running."),
            Map.entry("Shizuku with root", "Toolkit follows Shizuku’s root or shell session. Open Advanced for manual startup."),
            Map.entry("Sui", "Use: when the Sui Magisk module and the Shizuku app are both installed, choose which one Toolkit uses."),
            Map.entry("Shizuku auth key", "Lets Toolkit start, stop and restart Shizuku on builds that accept it. You copy it from the Shizuku app and can check it here."),
            // Voice commands (from Button & touch remapping)
            Map.entry(VoiceCommandsActivity.TITLE, "Say a command after pressing the button you set to Voice commands: open apps, change the volume or brightness, change TV channels, start a timer and more."),
            Map.entry("Speech recognition offline or online", "Offline turns speech into text on the Pod; Online uses Google's speech service over the internet."),
            Map.entry("Download English for voice commands", "Downloads English so Offline speech recognition works without the internet."),
            Map.entry("Your own voice phrases", "Add your own words for a command, like \u201cmy music\u201d to open an app."),
            Map.entry("Test a voice command", "Say or type a command to see what would happen; nothing runs."),
            Map.entry("Voice command sounds", "A short sound when listening starts (speak now), and when a command works or doesn't."),
            Map.entry("Ask before closing an app", "Voice commands asks \u201cyes\u201d before it closes an app. Answer by voice, or with Volume + for yes and Volume \u2212 for no."),
            Map.entry("Show what I said", "The voice card shows the words it heard."));

    /**
     * The Resets filter: rows that put something back (Reset …, Clear …, Erase …). They only open their
     * page; each reset still happens there, with its own confirmation where it has one.
     */
    static boolean isReset(String title) {
        List<String> words = SettingsSearch.words(title == null ? "" : title);
        // "Remove all automations" is a reset too.
        return !words.isEmpty() && (words.get(0).equals("reset") || words.get(0).equals("clear") || words.get(0).equals("erase")
                || words.size() > 1 && words.get(0).equals("remove") && words.get(1).equals("all"));
    }

    /** External Resources links stay on their own page. */
    static boolean listed(SettingsSearch.Entry entry) {
        return !"RESOURCES".equals(entry.hubPage()) && !TITLE.equals(entry.title());
    }

    /**
     * Search entries for parts of the Shizuku controls popup (they open it too), listed as its one row.
     * The main page's search keeps them apart, so a search for "uninstall" or "pairing" still names them.
     */
    static final Map<String, String> PART_OF = Map.of(
            "Install or update Shizuku", "Manage Shizuku",
            "Uninstall Shizuku", "Manage Shizuku",
            "Shizuku stop time", "Manage Shizuku",
            "Shizuku auth key", "Manage Shizuku",
            "Shizuku pairing code", "Manage Shizuku",
            "Shizuku with root", "Manage Shizuku",
            "Sui", "Manage Shizuku",
            "Automatic Shizuku pairing code", "Manage Shizuku");

    /** Rows named for the popup they open (the search entry names the main page button). */


    /** Every listed row, in the search index's order ({@link #PART_OF} entries inside their popup's row). */
    static List<Row> rows() {
        List<Row> rows = new ArrayList<>();
        for (SettingsSearch.Entry entry : SettingsSearch.ENTRIES) {
            if (!listed(entry) || PART_OF.containsKey(entry.title())) continue;
            List<SettingsSearch.Entry> also = new ArrayList<>();
            for (SettingsSearch.Entry part : SettingsSearch.ENTRIES)
                if (entry.title().equals(PART_OF.get(part.title()))) also.add(part);
            rows.add(new Row(entry, DESCRIPTIONS.getOrDefault(entry.title(), ""), VALUES.get(entry.title()),
                    HIDDEN_BY_DEFAULT.contains(entry.title()), List.copyOf(also)));
        }
        return rows;
    }

    /** A page's settings: the page, the pages leading to it from the main page ("" for the main page), its rows. */
    record Section(String page, String path, List<Row> rows) {}

    /**
     * One section per page, in the order the pages are reached from the main page (top to bottom, a
     * page's own pages right after it; Settings and its pages last). Each pair is a page and the pages leading to it\n     * (none for the main page and the pages it opens: every page starts there, so it isn't named).
     */
    static final List<String[]> PAGES = List.of(
            new String[]{"Main page", ""},
            new String[]{ShizukuIntentsActivity.TITLE, "Manage Shizuku"},  // "More intents" in the popup
            new String[]{"Custom gestures", ""},
            new String[]{"Gesture settings", "Custom gestures"},  // The gear on Custom gestures
            new String[]{"Draw gestures", "Custom gestures"},
            new String[]{"Draw settings", "Custom gestures › Draw gestures"},
            new String[]{"Customize Widget Deck", ""},
            new String[]{"USB Camera", "Customize Widget Deck"},
            new String[]{"Media Controls", "Customize Widget Deck"},
            new String[]{"QR Card", "Customize Widget Deck"},
            new String[]{"Sketchpad", "Customize Widget Deck"},
            new String[]{"Utilities", "Customize Widget Deck"},
            new String[]{"Remote Controls", "Customize Widget Deck"},
            new String[]{"Bluetooth Input", "Customize Widget Deck › Remote Controls"},
            new String[]{"Pod Settings", "Customize Widget Deck"},
            new String[]{ButtonRemappingActivity.TITLE, ""},
            new String[]{VoiceCommandsActivity.TITLE, ButtonRemappingActivity.TITLE},
            new String[]{"Battery & background", ""},
            new String[]{"App updates", ""},
            new String[]{"Settings", ""},
            new String[]{"Automations", "Settings"},
            new String[]{"App window layouts", "Settings › Automations"},
            new String[]{"Window position", "Settings › Automations"},
            new String[]{"Per-app AI 3D", "Settings › Automations"},
            new String[]{RestrictedSettingsActivity.TITLE, ""},
            new String[]{"Backup, restore & reset", "Settings"},
            new String[]{"Permissions", "Settings"},
            new String[]{SecurityPrivacyActivity.TITLE, "Settings › Resources"},
            new String[]{OpenSourceLicensesActivity.TITLE, "Settings › Resources"});

    /** Rows that belong right after another row of their page (a setting's own options). */
    static final Map<String, String> FOLLOWS = Map.of(
            "Sound Meter weighting & response", "Sound Meter",
            "Sound Meter high-pitch correction", "Sound Meter",
            "True north", "Compass",
            "Magnetometer alert", "Magnetometer");

    /** The page a row is listed under: a page's own entry opens its section; the others go where they live. */
    static String pageOf(SettingsSearch.Entry entry) {
        String title = entry.title(), where = entry.where();
        for (String[] page : PAGES) if (page[0].equals(title)) return title;
        if ("Widget Deck".equals(where)) return "Customize Widget Deck";
        if (where.endsWith("› Permissions")) return "Permissions";
        return where;
    }

    /**
     * Rows grouped by page, in {@link #PAGES} order (a page not in it, like one added later, comes after them in the
     * order it first appears). In a section the page's own row comes first, then the rows in the index's order, with
     * {@link #FOLLOWS} rows right after the row they belong to.
     */
    static List<Section> sections(List<Row> rows) {
        Map<String, List<Row>> byPage = new LinkedHashMap<>();
        for (String[] page : PAGES) byPage.put(page[0], new ArrayList<>());
        for (Row row : rows) byPage.computeIfAbsent(pageOf(row.entry()), key -> new ArrayList<>()).add(row);
        List<Section> sections = new ArrayList<>();
        for (Map.Entry<String, List<Row>> page : byPage.entrySet()) {
            if (page.getValue().isEmpty()) continue;
            List<Row> ordered = new ArrayList<>();
            for (Row row : page.getValue()) if (row.entry().title().equals(page.getKey())) ordered.add(row);
            for (Row row : page.getValue())
                if (!row.entry().title().equals(page.getKey()) && !FOLLOWS.containsKey(row.entry().title())) {
                    ordered.add(row);
                    for (Row follower : page.getValue())
                        if (row.entry().title().equals(FOLLOWS.get(follower.entry().title()))) ordered.add(follower);
                }
            for (Row row : page.getValue()) if (!ordered.contains(row)) ordered.add(row);  // its row isn't here
            String path = null;
            for (String[] known : PAGES) if (known[0].equals(page.getKey())) path = known[1];
            sections.add(new Section(page.getKey(), path == null ? "" : path, ordered));
        }
        return sections;
    }
}
