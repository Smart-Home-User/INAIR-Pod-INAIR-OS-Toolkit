package app.inairos.toolkit;

import android.app.PendingIntent;
import android.os.ParcelFileDescriptor;
import android.view.Surface;
import app.inairos.toolkit.IGestureEventCallback;

interface IPrivilegedService {
    int getRemoteUid();
    int[] getTargetDisplayInfo();
    boolean sendKeyEvent(int keyCode);
    boolean injectSwipe(float startXFraction, float startYFraction,
            float endXFraction, float endYFraction, long durationMs);
    boolean injectScroll(float verticalAmount);
    boolean showPodController();
    boolean showNativeTrackpad();
    boolean hidePodController();
    boolean setGestureMode(String mode);
    boolean setRawGestureState(int state);
    String[] getGestureControllerState();
    boolean renewControllerLease();
    boolean setControllerFeedbackPolicy(long popupDurationMs, float hapticScale, int popupStyle);
    boolean setControllerFeedbackAsset(String key, in byte[] imagePng);
    boolean setHideCursorInCustomMode(boolean hide);
    boolean setCustomGestureActivationAllowed(boolean allowed);
    boolean setHomeButtonPolicy(int externalAction, int standaloneAction,
            int externalCenterHomeAction, int standaloneCenterHomeAction,
            int externalCenterVolumeAction, int standaloneCenterVolumeAction,
            int preferredWidgetPage);
    boolean showModeChip(in byte[] imagePng, long durationMs);
    boolean hideModeChip();
    boolean toggleDisplayModeMenu();
    boolean hideDisplayModeMenu();
    boolean setDisplayModeDpadEnabled(boolean enabled);
    boolean togglePodWidgetDeck(boolean previewWhileExternal, in byte[] imagePng);
    boolean showPodWidgetDeckPage(int page, in byte[] imagePng);
    boolean updatePodWidgetDeck(in byte[] imagePng);
    boolean updatePodWidgetDeckPage(int page, in byte[] imagePng);
    boolean hidePodWidgetDeck();
    boolean setPodWidgetDeckEnabled(boolean enabled);
    boolean setPodWidgetDeckPages(in int[] pageIds);
    boolean setSketchSettings(int brushSize, int eraserSize,
            int brushColor, int backgroundColor, int lastMenu,
            boolean eraserSelected);
    boolean setSketchDocument(in byte[] imagePng);
    String[] getMediaState();
    boolean controlMedia(int action);
    boolean setNotificationListenerAccess(String componentName, boolean enabled);
    boolean setToolkitRuntimePermission(String permissionName, boolean enabled);
    boolean setToolkitMicrophoneAppOp(boolean enabled);
    boolean setToolkitMicrophoneForeground(boolean enabled);
    boolean setWindowLayoutPolicy(int defaultLayout,
            in String[] packageNames, in int[] layouts);
    void setGestureEventCallback(IGestureEventCallback callback);
    void destroy();
    boolean setSketchShakeClearEnabled(boolean enabled);
    String checkWidgetProvider(String packageName, long sinceMillis);
    boolean seekMedia(String identity, int permille);
    void updatePodMediaTimeline(in String[] state);
    String requestVoiceAssistant();
    void configureTrackpad(float speed, boolean tap, boolean hold);
    void configureStandbyShortcut(boolean enabled);
    boolean injectScrollAxes(float horizontalAmount, float verticalAmount);
    void setDpadContextPress(boolean start);
    void setPreviousWindowPolicy(int policy);
    boolean injectSwipeTrace(in float[] points);
    void injectLiveSwipe(int action,float x,float y,long eventTime);
    boolean showPodWidgetDeckAfterBoot(int page, in byte[] imagePng);
    String getRootBootHelperStatus();
    String configureRootBootHelper(boolean enable);
    String enablePodWifi();
    String getPodWifiNetworks(boolean scan);
    String connectPodWifi(String token, String password);
    boolean updatePodWifiBrowser(in int[] shape, in byte[] imagePng);
    String openPodCastPage();
    String forgetPodWifi(String token);
    void updatePodVolumeState(int level,int maximum,boolean muted);
    void performPodVolumeHaptic();
    String returnToToolkitWindow(int taskId);
    void configureWidgetScreenshot(boolean enabled);
    void configureWidgetWake(boolean enabled);
    void notifyPodWidgetWakeEvent(int event);
    String wirelessDebugging(int action,String owner);
    boolean updatePodDebuggingWidget(in int[] shape,in byte[] imagePng);
    void configureWidgetKeepAwake(boolean enabled);
    void configurePodWidgetNavigation(String stateJson);
    void showPodWidgetScreenshotResult(int requestId,boolean saved);
    // App-observed radio/link metadata only; appended to preserve prior transactions.
    void configurePodWidgetWifiStatus(int link,int level);
    // Appended: preserve every existing transaction number and volume feedback route.
    void performPodVolumeBoundaryHaptic();
    // Appended; old boot transaction remains compatible and never changes ordinal.
    boolean restorePodWidgetDeck(int requestId,int origin,int page,in byte[] imagePng);
    // Fixed own-app destination; appended to preserve every prior transaction.
    String androidWidgetSetup(int action,long requestId,long deadlineElapsed);
    // App-owned physical edge and fresh frame. Appended; never reorders prior transactions.
    void notifyWidgetDisplayConnection(boolean connected,long observedElapsed,long deadlineElapsed,in byte[] imagePng);
    // Appended: a ready owner cannot itself create a missed-disconnect receipt.
    void reconcileWidgetDisconnectRecovery(long observedElapsed);
    void completeWidgetDisconnectRecovery(long requestId,long deadlineElapsed,in byte[] imagePng);
    // Appended: source liveness is distinct from Toolkit's window/callback lifetime.
    boolean configureGesturePrivilegeSource(IBinder source, boolean shizukuSelected);
    // Appended: validate the actual helper, including callbacks from a no-create peek.
    int getHelperVersion();
    // Fixed Pod panel artwork/targets only. Null artwork clears this panel, not the deck.
    boolean updatePodAccessPanel(long session,long revision,in int[] targets,in byte[] imagePng);
    // Appended: independent visible Utilities page wake preference.
    void configureUtilitiesKeepAwake(boolean enabled);
    // User-initiated, fixed Toolkit package/op only; caller must verify actual permission.
    boolean grantToolkitOverlay();
    // Complete/cancel only the caller's provisional Standard-startup surface.
    boolean finishWidgetStartupHandoff(int requestId, boolean keepOpen);
    // App-read UI-only mode; all prior transaction numbers remain unchanged.
    void showPodWidgetScreenshotResultV2(int requestId, boolean saved, int feedbackMode);
    // Appended; preserve the legacy Trackpad transaction and its free-drag behavior.
    void configureTrackpadV2(float speed, boolean tap, boolean hold, boolean straightDrag);
    // Read-only native flag, not render proof. Unknown is distinct from OFF.
    int getWindowAi3dState(int displayId, int taskId, String packageName);
    // User rules only; existing windows are preserved when policy/backend changes.
    boolean configureAi3dRules(in String[] packages, in int[] rules, int windowScope);
    int setWindowAi3dState(int displayId, int taskId, String packageName, boolean enabled);
    // Explicit user choice only. Empty package clears Android's assistant role.
    String selectAndroidAssistant(String packageName);
    // Atomic Trackpad configuration; appended without changing older transaction IDs.
    void configureTrackpadV3(float speed, boolean tap, boolean hold, int assistLevel);
    // Preferred global distance and two separate opt-in new-window scene actions.
    boolean configureWindowSceneAutomation(float distance, boolean applyDistance,
            boolean recenterScene);
    // Independent opt-in; appended to preserve existing transaction IDs.
    boolean configureBottomRecenterGesture(boolean enabled);
    // Keep the existing transaction ID and parcel shape for older clients/helpers.
    boolean configureEdgeHoldActions(int bottomAction, int topAction);
    // App-owned remapping for all four deliberate touchscreen edge holds.
    boolean configureFourEdgeHoldActions(int bottomAction, int topAction,
            int leftAction, int rightAction);
    // Appended: atomic per-mode external mappings; seven sources in fixed order.
    boolean configureExternalModeShortcuts(in int[] singleActions, in int[] multiActions);
    boolean configureEdgeHoldZones(int topDepth, int bottomDepth, int leftDepth, int rightDepth);
    // Explicit, one-package request. Never refresh providers in a batch.
    String refreshMissingWidgetPackage(String packageName);
    String restoreMissingWidgetPackage(String packageName);
    // Launch only a user-selected assistant through INAIR's verified launcher display. For a
    // Gemini Live / Grok Live mode the helper then presses that app's own buttons from a fixed
    // plan (LiveButtonPlan); nothing about which buttons comes from the caller.
    String launchAssistantApp(String packageName);
    // Explicit tap only; fixed Toolkit package and verified deviceidle readback.
    String setToolkitBatteryExemption(boolean exempt);
    // Explicit per-app battery manager operations. No arbitrary shell input.
    String getBatteryBackgroundModes();
    String setAppBatteryExemption(String packageName, boolean exempt);
    String setAppBackgroundMode(String packageName, String mode);
    // Shown custom gesture modes in cycle order (mode ordinals). Toolkit caller only.
    void configureGestureModes(in int[] shownOrder);
    // Appended: an image of the system font, so helper-drawn Pod text uses the same font
    // as app-drawn pages. Toolkit caller only; validated before use.
    boolean configurePodTextAtlas(in byte[] png, in int[] codepoints, in float[] metrics);
    // Appended: the previous helper's vouched renderer format, offered once to the
    // new helper's observer. Toolkit caller only; validated before use.
    void configureRendererFormatHandoff(in long[] handoff);
    // Retired in build 665 (the hidden Gemini widget is gone): always returns "unsupported".
    // Kept so later methods keep their transaction numbers.
    String sendGeminiLivePendingIntent(in PendingIntent pendingIntent);
    // Appended: turn Gemini's fixed background-start exemption app-op on (allow) or back to
    // Android's default. Since build 665 Toolkit only calls it to reset an exemption an older
    // build set. Toolkit caller only; returns the read-back state.
    String setGeminiBackgroundStartExemption(boolean allow, boolean ownedByToolkit);
    // Appended (build 670): app shortcuts a launcher would show, as hex-encoded lines after "ok".
    // Toolkit caller only.
    String listLauncherShortcuts();
    // Appended (build 670): open one validated LaunchTarget (app, exported activity, or app
    // shortcut) on INAIR's launcher display. May ask the user first; any exemption it turns on is
    // reset before it returns (otherwise it returns "reset_failed"). Toolkit caller only.
    String launchTarget(String target, boolean alwaysAllowed);
    // Appended (build 670): reset background-start exemptions an earlier helper may have left
    // on for these packages; returns the ones still not reset. Toolkit caller only.
    String[] resetBackgroundStartExemptions(in String[] packages);
    // Appended (build 671): 1 when a process named exactly like this package runs, 0 when not,
    // -1 when unknown. INAIR only lets widget broadcasts reach apps that are running. Toolkit
    // caller only; read-only.
    int widgetAppProcessState(String packageName);
    // Appended (build 673): USB Camera page. Toolkit caller only.
    // Page frame and its tap state ({mode, controls}); shown only while the camera page is current.
    boolean updatePodCameraWidget(in int[] shape, in byte[] imagePng);
    // Android USB permission for one attached video-class device, granted to the caller only.
    // Build 675: returns a PodCameraHost.GRANT_* code (same transaction; was boolean, same wire form).
    int grantPodCameraUsb(String deviceName);
    // A video layer under the widget layer while the camera page is shown; null otherwise.
    Surface openPodCameraSurface(int width, int height);
    void closePodCameraSurface();
    // Appended (build 674): turns on Android's Camera permission for the caller (Toolkit) only, after
    // the user taps Allow on the Pod camera page. Toolkit caller only; fixed package and permission.
    boolean grantPodCameraPermission();
    // Appended (build 683): a fixed USB Camera notice (PodCameraWidget.NOTICE_*: video saved, recording
    // empty, couldn't save video) in the Pod's notice bubble, for a recording that ended after its page
    // stopped showing video. Toolkit caller only; a code, never text.
    void showPodCameraNotice(int kind);
    // Appended (build 687): the Android Widget page picture with its size and limits
    // (AndroidWidgetResize shape), so the helper can draw and drag the Pod's grab bars itself.
    // Toolkit caller only; a 416 x 416 PNG.
    boolean updatePodAndroidWidget(in int[] shape, in byte[] imagePng);
    // Appended (build 698): the multi-window distance rule in one call. applyDistance=false means
    // Toolkit never changes the distance; timing is WindowSceneControl.TIMING_* (every new app
    // window, or only one that opens while no other app window is open). Toolkit caller only.
    boolean configureWindowDistanceRule(float distance, boolean applyDistance, int timing);
    // Appended (build 700): per-app window position for new multi-window app windows.
    // rules are WindowPositionRules.TOP_CENTER or BOTTOM_CENTER; absent apps keep INAIR's default.
    // Toolkit caller only. The helper chooses the window itself; the app never names a display.
    boolean configureWindowPositionRules(in String[] packages, in int[] rules);
    // Appended (build 722): the app drawer's own window shape, -1 for INAIR's default or
    // DisplayModePanel.LAYOUT_PORTRAIT / LANDSCAPE / WIDE, for every new drawer window. applyNow
    // also reshapes a drawer window that is already open (the user just picked it). Toolkit's row
    // in App window layouts keeps shaping only the main window. Toolkit caller only.
    boolean configureDrawerWindowLayout(int layout, boolean applyNow);
    // Appended (build 724): the app drawer's Close window. Packages of the open app windows, one
    // entry per window (Toolkit's own windows left out). Toolkit caller only; null otherwise.
    String[] openWindowPackages();
    // Appended (build 724): closes every open window of one app, the way Window Controls' Close
    // does (the task is removed; no force-stop). Returns how many closed, -1 when refused
    // (not the Toolkit caller, a bad or own package, or the controller is off).
    int closeWindowsOf(String packageName);
    // Appended (build 734): how Reader gesture mode turns pages, ReaderGesture.LEFT_RIGHT,
    // PAGE_KEYS or SCROLL. Toolkit caller only; anything else keeps Left/Right keys.
    void configureReader(int turnMethod);
    // Appended (build 742): Reader's center zoom, ReaderGesture.ZOOM_CONTINUOUS or ZOOM_ONE_STEP.
    // Toolkit caller only; anything else keeps continuous zoom.
    void configureReaderZoom(int style);
    // Appended (build 746): Settings > Trackpad "PC-style pointer" (start slop + finer slow
    // movement for one-finger pointing). Toolkit caller only; helpers start with it off.
    void configureTrackpadFeel(boolean smooth);
    // Appended (build 747): pointer-only smoothing OFF/LOW/BALANCED. Toolkit caller only.
    // Invalid values normalize to OFF; helpers start OFF until configured by the app.
    void configureTrackpadPacing(int level);
    // Appended (750), retired (825): Pointer test removed; kept so later transaction ids do not move. No-op.
    void configurePortalPointerSpeed(float speed);
    // Appended (750), retired (825): Pointer test removed; kept so later transaction ids do not move. No-op.
    void configurePortalPointerClicks(int mode);
    // Appended (753): experimental pointer-only gain compensation. Default OFF.
    // Toolkit caller only; no coordinates, paths, commands or system-setting writes.
    void configureTrackpadAccelerationCompensation(boolean enabled);
    // Appended (754), retired (825): the timing recorder was removed; kept so later transaction ids do not move.
    // Always returns 0 (unavailable).
    int armTrackpadTimingTrace(long deadlineUptimeMs);
    // Appended (768): null means unknown; empty means a successful no-session lookup.
    String[] getMediaStateForWidget();
    // Toolkit UID only. Never redirect an old widget intent to a replacement session.
    boolean controlMediaBound(String sourceIdentity, int action, boolean allowGlobalFallback);
    boolean seekMediaBound(String sourceIdentity, String identity, int permille);
    // Appended (770): Toolkit UID only. Opaque epochs and hit-test state; Bluetooth remains app-owned.
    void configurePodBluetooth(long pageEpoch,long hostEpoch,long revision,boolean active,
            boolean padEnabled,boolean pickerOpen,int rowCount,in byte[] imagePng);
    // Appended (771): Toolkit UID only; fixed own-package/user CONNECT + ADVERTISE grant.
    // BluetoothPermissionGrant result bits; no pairing, arbitrary permission/package or retries.
    int grantToolkitBluetoothPermissions();
    // Appended (771): modal settings receive touch frames only, never mouse or legacy controls.
    void configurePodBluetoothUi(long pageEpoch,long hostEpoch,long revision,boolean active,
            boolean padEnabled,boolean pickerOpen,int rowCount,boolean settingsTouchMode,in byte[] imagePng);
    // Appended (771): explicit own-package/user POST_NOTIFICATIONS grant only, API33+.
    boolean grantToolkitNotificationPermission();
    // Appended (773): own visible Remote Controls group only; never wakes a sleeping display.
    void configureRemoteControlsKeepAwake(boolean enabled);
    // Appended (774): own Toolkit UID; genuine request, one explicit decision.
    // Asynchronous status through onPodBluetoothPairingEvent; no arbitrary confirm address/key.
    void beginPodBluetoothPairing(long operation,long deadlineElapsed);
    void bindPodBluetoothPairingPeer(long operation,long radioEpoch,String address,long deadlineElapsed);
    void respondPodBluetoothPairing(long operation,long challenge,boolean accept);
    void endPodBluetoothPairing(long operation);
    // Appended (779): authenticated app observation of a protected native request.
    // Operation/epoch/monotonic observation/deadline are checked again by the selected helper.
    void observePodBluetoothPairing(long operation,long radioEpoch,long observationId,
            String address,String label,int variant,int key,long deadlineElapsed);
    // Appended (788): authenticated Toolkit caller, fixed Pod display 0 only.
    // Two integers: PodBrightnessPolicy status, observed percent (-1 if unknown).
    int[] getPodBrightness();
    int[] setPodBrightnessPercent(int percent);
    // Toolkit caller only. Fixed 416px page; status/percent/busy and three awake flags.
    boolean updatePodSettingsWidget(long pageSession, long revision, in int[] state, in byte[] imagePng);
    // Appended (789): own Toolkit caller and current physical Time Tools page only.
    void updatePodTimeToolState(long pageSession,long revision,int mode,int selectedField,long valueMillis,boolean running);
    // Appended (806): Toolkit UID only. Remove one bonded device's pairing.
    // 0 removed, 1 not paired, 2 unavailable, 3 refused.
    int removePodBluetoothBond(String address);
    // Appended (807): Toolkit UID only. Decline one device's pending pairing request that nothing in
    // Toolkit will answer: 0 declined, 1 not pairing, 2 unavailable, 3 refused.
    int declinePodBluetoothPairing(String address);
    // Appended (807): Toolkit UID only. Turn the Pod's Bluetooth on or off.
    // 0 requested, 1 already so, 2 unavailable, 3 refused.
    int setPodBluetoothEnabled(boolean enabled);
    // Appended (810): Toolkit UID only. The Pod's audio (media and calls) for one device off or back on;
    // the mouse is unaffected. 0 changed, 1 no audio profile, 2 unavailable, 3 refused.
    int setPodBluetoothAudio(String address, boolean enabled);
    // Appended (811): Toolkit UID only, Bluetooth Mouse page only. One tick when a trackpad hold is recognized.
    void performPodBluetoothHoldHaptic();
    // Appended (824): Toolkit UID only, Pod Trackpad mode only. A Pod shake ended: INAIR turned its Pod-motion pointer
    // back on, so the helper's trackpad mouse sends its idle prime again (and shows the switched-back notice).
    void podShakeEnded();
    // Appended (830): Toolkit UID only. Draw mode: run a drawn gesture's helper-side action (DrawActions codes)
    // and show a Draw notice picture the app pushed with setControllerFeedbackAsset (draw_result or draw_sheet).
    boolean runDrawAction(int action);
    boolean showDrawFeedback(String key, long durationMs);
    // Appended (831): Toolkit UID only. While the Draw gestures recorder is open, send the path so far while drawing
    // (onPodDrawProgress). Cleared when Draw mode is left or the app's callback changes.
    boolean setDrawLivePreview(boolean enabled);
    // Appended (832): Toolkit UID only, Draw mode only. After a hold at the end matched a slide action, the rest of
    // the touch adjusts: kind 1 = volume, 2 = Pod screen brightness. Ends when the fingers lift.
    // 833: slide actions retired; always returns false (kept so later transaction ids stay put).
    boolean beginDrawAdjust(int kind);
    // Appended (834): Toolkit UID only. The Wallpaper page's photo (JPEG, at most 900 KB; empty removes it).
    boolean setPodWallpaper(in byte[] imageJpeg);
    // Appended (834): Toolkit UID only. Wallpaper settings {fit, surround, dim, menuOpen, removeArmed, applyFraming,
    // hasPhoto} and framing {zoom, panX, panY} (adopted only when applyFraming is 1).
    boolean configurePodWallpaper(in int[] settings, in float[] framing);
    // Appended (834): Toolkit UID only. Page indicator at the bottom of the widgets: 0 always, 1 when touched, 2 off.
    boolean configurePodPageIndicator(int mode);
    // Appended (836): Toolkit UID only. Restricted settings (app op ACCESS_RESTRICTED_SETTINGS): lines
    // "mode TAB package" for deny / ignore / allow (unlisted = default), or "unknown".
    String getRestrictedSettingsModes();
    // Appended (836): Toolkit UID only. mode "allow" or "deny" for an installed user app offering an Accessibility
    // service or Notification listener; returns the verified mode, "unavailable" or "unknown".
    String setRestrictedSettingsMode(String packageName, String mode);
    // Appended (836): Toolkit UID only. Status row (battery, Wi-Fi) at the top of the widgets: 0 always, 1 when
    // touched, 2 off.
    boolean configurePodStatusRow(int mode);
    // Appended (839): Toolkit UID only. Other apps' Accessibility services and Notification access: "A TAB list" and
    // "N TAB list" (Android's colon lists), or "unknown".
    String getAccessibilityAccessStates();
    // Appended (839): Toolkit UID only. Turns an eligible user app's accessibility service ("package/class") on or off,
    // keeping every other enabled service: "on" / "off" when read back, "unavailable", "busy" or "unknown".
    String setAccessibilityServiceEnabled(String component, boolean on);
    // Appended (839): Toolkit UID only. Gives or takes an eligible user app's notification access ("package/class").
    String setNotificationListenerEnabled(String component, boolean on);
    // Appended (839): Toolkit UID only. Keep running: switches a stopped accessibility service off and on again.
    String restartAccessibilityService(String component);
    // Appended (844): Toolkit UID only. Volume ring and percentage on INAIR's own Pod screen (widgets closed, no
    // external display) while the media volume changes.
    boolean configurePodVolumeOverlay(boolean enabled);
    // Appended (844): Toolkit UID only. The Timer/Stopwatch tab (0..2) and Utilities screen (0..11) Toolkit is drawing,
    // so the Pod's touch handling matches the page (for example after the widgets come back from a Pod wake).
    boolean setPodWidgetToolModes(int timeMode, int sensorMode);
    // Appended (851): Toolkit UID only. Installs a Shizuku APK Toolkit downloaded and checked; the helper checks the
    // exact bytes again (size, SHA-256, package name, a pinned signing key, newer than the installed copy of the same
    // build). replaceInstalled: first remove a different installed Shizuku, only from Toolkit's own Root helper.
    // Returns installed, removed-not-installed, invalid, digest-mismatch, wrong-package, wrong-signer, not-newer,
    // needs-replace, needs-root, failed or unavailable.
    String installShizukuPackage(in ParcelFileDescriptor apk, long size, String sha256, boolean replaceInstalled);
    // Appended (862): Toolkit UID only. Shizuku's watchdog through this helper (INAIR OS doesn't let an app's broadcast
    // start a stopped Shizuku app): command 0 asks its state, 1 turns it on, 2 turns it off; fixed broadcasts only.
    // Returns 1 on, 0 off, -1 no answer, -2 failed, -3 unavailable.
    int shizukuWatchdog(int command);
    // Appended (862): Toolkit UID only, Toolkit's own Root helper only. Turn off Root for Toolkit: removes Toolkit's
    // boot script and deletes Toolkit's own entry (by its UID) from Magisk's Superuser list. Returns
    // "boot=<status>;grant=<revoked|not-magisk|still-listed|failed|root-required|unavailable>".
    String turnOffRootForToolkit();
    // Appended (873): show or dismiss the live distance readout while moving windows.
    void configureWindowDistanceFeedback(boolean enabled);
    int setInairSetting(int setting, int value, int expectedDof);
    int[] readInairSettings();
    boolean configureAutomations(int defaultLayout, in String[] packages, in int[] layouts,
            in int[] scopes, in String[] fanPackages, in int[] fans);
    boolean configureAutomationFanIdleMode(int mode);
    String[] readAutomationFanStatus(String editedApp);
    boolean configureScopedAi3dRules(in String[] packages, in int[] rules, int windowScope, in int[] appScopes);
    // Appended (924): Toolkit UID only. When this helper last applied each app's Automations rule, as
    // "package" + unit separator (0x1F) + millis (wall clock). Read-only; nothing is changed.
    String[] readAutomationTriggers();
    // Appended (927): Toolkit UID only. The latest result of each Automations action per app, encoded by
    // AutomationResults (package, action, millis, outcome, reason, value; unit separated). Read-only.
    String[] readAutomationResults();
    // Appended (927): Toolkit UID only. Per-app gesture mode rules (GestureModeOrder index; -1 Native Air Mouse).
    boolean configureGestureRules(in String[] packages, in int[] modes);
    // Appended (927): Toolkit UID only. Runs one app's layout, position and AI 3D rules on its open window now.
    // Returns AutomationResults.TEST_* (records each action's result for readAutomationResults).
    int testAutomation(String packageName);
    // Appended (928): Toolkit UID only. "When glasses connect": ConnectAutomation.NOTHING..APP_DRAWER, a gesture
    // mode (GestureModeOrder index, -1 Native, -2 leave unchanged) and an app package ("" none). All unset = off.
    // skipWhenAppOpen: leave out the App Drawer and the app when an app window is already open.
    boolean configureConnectAutomation(int open, int gestureIndex, String app, boolean skipWhenAppOpen);
    // Appended (931): Toolkit UID only. "When 3D display mode starts" (starts) or "ends": the same actions as
    // configureConnectAutomation, run only in the window mode given (PerAppAutomationSettings BOTH, SINGLE, MULTI).
    boolean configureModeAutomation(boolean starts, int open, int gestureIndex, String app, boolean skipWhenAppOpen,
            int scope);
    // Appended (931): Toolkit UID only. "When glasses disconnect": pause what is playing.
    boolean configureDisconnectAutomation(boolean pauseMedia);
    // Appended (932): Toolkit UID only. Per-app actions when a new window opens in Multi-window:
    // PerAppAutomationSettings.OPEN_RECENTER and/or OPEN_FULLSCREEN (bits), parallel to packages.
    boolean configureOpenActions(in String[] packages, in int[] actions);
    // Appended (936): Toolkit UID only. "Wait before running" in seconds (AutomationWait.SECONDS values only):
    // per app (parallel to packages; apps with no wait left out), per display trigger in ConnectAutomation.Trigger
    // order as {before, after gesture mode, after the app} (9 values), and Pause media's extra wait.
    boolean configureAutomationWaits(in String[] packages, in int[] appWaitSeconds, in int[] triggerWaitSeconds,
            int pauseWaitSeconds);
    // 938 (owner): "Go to desktop first" for the display triggers, in Trigger order (connect, 3D starts, 3D ends).
    boolean configureTriggerDesktopFirst(in boolean[] desktopFirst);
    // Appended (945): Toolkit UID only. Per-app rules for each window mode plus the default layout and the fan rules
    // (as configureAutomations). values holds 8 per package: layout in Single-window, layout in Multi-window, AI 3D
    // Single, AI 3D Multi, gesture mode Single, gesture mode Multi (GestureModeOrder index, -1 Native Air Mouse),
    // gesture wait Single, gesture wait Multi (seconds, 0 none). -2 means not set for that mode.
    boolean configureModeAutomations(int defaultLayout, in String[] packages, in int[] values,
            in String[] fanPackages, in int[] fans);
    // Appended (945): Toolkit UID only. Each display trigger's actions per window mode, in Trigger order (connect,
    // 3D starts, 3D ends), Single-window then Multi-window: 7 values each (open, gesture index or -2, skip when an app
    // is open 0/1, waits before / after gesture mode / after the app in seconds, go to desktop first 0/1) and one app
    // package each ("" none). 947: 11 values each instead (open, gesture, skip, wait before, wait after the app, go
    // to desktop first, recenter 0/1, fan mode or -1, waits after desktop / after recenter / after Show).
    // 1008 sends 12 values per mode: position 2 skips the selected app, position 11 skips the App Drawer.
    // 1010 may append up to five ordered packages for the connect trigger in Multi-window.
    boolean configureModeTriggers(in int[] values, in String[] apps);
    // Appended (948): Toolkit UID only. The distance of the app windows open now (Multi-window only), or NaN.
    float readOpenWindowDistance();
    // Appended (948): Toolkit UID only. Moves the app windows open now to this distance (Multi-window only), as the
    // Window Controls slider does; saves nothing (Settings' Use temporary distance).
    boolean previewOpenWindowDistance(float distance);
    // Appended (959): Toolkit UID only. "If it starts again before it's done": Let it finish for these apps and, in
    // ConnectAutomation.Trigger order (connect, 3D starts, 3D ends), for the display triggers; the rest start over.
    // bootRun: "Also run at Pod startup" may arm the connect automation now (Toolkit sends it once per Pod start).
    boolean configureRunChoices(in String[] letFinishApps, in boolean[] letFinishTriggers, boolean bootRun);
    // Appended (966): Toolkit UID only. One Bluetooth Input vibration on the Pod while its page is shown: a HapticEngine
    // type (TICK, ACTION, MODE or ACTIVATE), scaled by Haptic strength.
    void performPodBluetoothHaptic(int type);
    // Appended (970): Toolkit UID only. "When you leave the app" for apps whose gesture mode rule says something other
    // than go back to the earlier mode: values holds 2 per package (Single-window, Multi-window): 0 earlier mode,
    // 1 Native Air Mouse, 2 keep the mode. Apps not listed go back to the earlier mode.
    boolean configureGestureLeave(in String[] packages, in int[] values);
    // Appended (971): Toolkit UID only. Scroll settings for Scroll mode and Reader's scrolling (speed 0.5-3, natural =
    // the content follows the finger), the Trackpad's extra acceleration (0-2) and whether its two fingers scroll like
    // a mouse wheel at the cursor (with Scroll's speed and direction) instead of dragging the content.
    void configureScrollFeel(float scrollSpeed, boolean naturalScroll, float trackpadExtra, boolean trackpadWheel);
    // Appended (980): Toolkit UID only. Whether a Trackpad tap over an app built with Flutter is caught (INAIR delivers
    // it with no button pressed, which Flutter ignores) and sent again as a normal left click at the same spot.
    void configureTrackpadClickFix(boolean enabled);
    // Toolkit UID and current callback owner only. Requests a read of one fixed global setting.
    oneway void signalWindowModeObserver(IGestureEventCallback owner, boolean watching);
    void setFullWindowPolicy(int policy);
    String launchDrawerAtCapacity(String packageName, int policy, in ParcelFileDescriptor lease);
    // Toolkit lifecycle owner only. Each row is one trigger and one to five ordered launcher packages.
    boolean configureCompanionApps(in String[] rows);
    // Toolkit UID only. Saved startup permission and the once-per-boot grant are distinct.
    boolean configureRunChoicesWithStartup(in String[] finishingApps, in boolean[] letFinishTriggers,
            boolean startupEnabled, boolean bootRun);
    void updateLgPickerFrame(in byte[] png,in int[] rows);
    boolean configurePodCloseButton(int mode);
    int changePodAudioProfile(String address, int profile, boolean restore);
    // One owner-requested local Samsung SSDP search. The network must match the helper's default LAN.
    String[] discoverSamsungTvs(long requiredLan, in ParcelFileDescriptor lease);
    // Toolkit UID only. Turns from one Remote Controls page to another, drawn with the given picture and TV Remote keys.
    void openRemotePage(int page, in byte[] png, in int[] keys);
    // Toolkit UID only. Bluetooth Input is listening to speech, which counts as using the Pod.
    oneway void reportPodListening();
    // Appended (1080): Toolkit UID only. Read only. The identity address the Pod's Bluetooth holds for a device that
    // paired under a private address (BluetoothDevice.getIdentityAddress), the address itself when it has none, or
    // null when unavailable.
    String podBluetoothIdentity(String address);
    // Appended (1081): Toolkit lifecycle owner only. Each row: package, window mode (1 Single-window, 2 Multi-window),
    // wait seconds, then one to five apps or shortcuts to open in order after that app's last window closes.
    boolean configureCloseAutomations(in String[] rows);
    // Appended (1083): Toolkit lifecycle owner only. App groups' close actions (configureCloseAutomations' rows with
    // "toolkit.group.<id>" as the owner), each group's member apps (owner, then packages), and the external display's
    // Disconnects tab (on, close the glasses' apps, wait seconds, Pod widget page to show).
    boolean configureDisplayCloses(in String[] groupRows, in String[] groupMembers, in int[] disconnect);
    // Appended (1087): Toolkit UID only, within 90 s of the helper relaying a Voice commands press. Runs one of the
    // helper-owned shortcut actions (Window controls, recenter, fullscreen, window positions, App drawer, AI 3D,
    // Native Air Mouse) for a spoken command.
    boolean runVoiceAction(int action);
    // Appended (1087): Toolkit UID only, within the same window. Shows a voice command card on the external display,
    // or on the Pod's own screen when no external display is connected; a negative duration keeps it until replaced
    // (30 s at most). Returns true only once the card is on a screen.
    boolean showVoiceCard(in byte[] imagePng, long durationMs);
    // Appended (1088): as showVoiceCard, with a card for the glasses and one for the Pod's own screen: the glasses
    // card when an external display can show it, otherwise (no display, or the glasses card can't be drawn there yet)
    // the Pod card. Either may be null. Returns true only once a card is on a screen.
    boolean showVoiceCards(in byte[] glassesPng, in byte[] podPng, long durationMs);
    // Appended: as showVoiceCards, plus an 800x110 banner for INAIR's own notification surface, used on the external
    // display when the glasses card can't be drawn there (its display format isn't known, e.g. after the helper
    // started while the glasses were already connected). Any picture may be null.
    boolean showVoiceCardSet(in byte[] glassesPng, in byte[] bannerPng, in byte[] podPng, long durationMs);
    // Appended: Toolkit UID only. Turns Android's Low Power Standby on or off (the global setting only). Returns 0
    // when written, -1 when the write failed, -2 for another caller.
    int setLowPowerStandby(boolean enabled);
    // Appended: Toolkit UID only. Bluetooth Input's services are registered: when owner (a binder that lives as long as
    // Toolkit's process) dies, register the same services until Toolkit takes them back, answering paired hosts with the
    // fixed description (pnp: the 7-byte PnP ID; up to 32 bonded addresses with their remembered subscription flags,
    // 1 input, 2 keyboard, 4 media). Returns 0 when armed, 2 when unavailable, 3 when refused.
    int armBluetoothInputStandby(IBinder owner, boolean keys, in byte[] pnp, in String[] addresses, in int[] flags);
    // Appended: Toolkit UID only. Toolkit's services were removed for good: nothing to hold (a held copy goes too).
    int disarmBluetoothInputStandby();
    // Appended: Toolkit UID only. Release a held copy before Toolkit adds its own (owner: the caller's token; an older
    // process's watch ends here): 0 released, 1 nothing held, 2 failed, 3 refused.
    int releaseBluetoothInputStandby(IBinder owner);
    // Appended: Toolkit UID only, during a Voice commands press. A voice command's yes/no question that stays until
    // it's answered: on the external display a popup with No and Yes buttons (shown like Window controls), on the Pod's
    // own screen podButtons (the Pod widgets open: its No and Yes take taps) or podPlain. danger: Yes closes or turns
    // something off. micMs: how long the microphone listens. Returns true when it's on its way; what happens next comes
    // as onVoiceQuestion(id, event).
    boolean showVoiceQuestion(int id, String title, String yesLabel, boolean danger, int micMs, in byte[] podButtons,
            in byte[] podPlain);
    // Appended: Toolkit UID only. The question's microphone stopped: tapping is the way to answer now.
    void voiceQuestionMicOff(int id, in byte[] podButtons, in byte[] podPlain);
    // Appended: Toolkit UID only. The voice command moved on (the press ended, or another card took over): it goes.
    void endVoiceQuestion(int id);
    // Appended: Toolkit UID only. Yes or no said, or the voice button pressed (yes). The helper decides in order with
    // taps and Home: YES or NO comes back as onVoiceQuestion, or nothing if the question had already ended.
    void answerVoiceQuestionByVoice(int id, boolean yes);
    // Appended: Toolkit UID only. The Pod Wi-Fi page's switch: turns Wi-Fi off (the page asks twice while a network is
    // connected). "requested" when Android took the request.
    String disablePodWifi();
    // Appended: Toolkit UID only. Voice "take a screenshot": the Pod widgets' screenshot, the same as holding both volume
    // buttons (Screenshots setting, widgets shown, no external display). 0 started, 1 widgets not shown, 2 screenshots
    // off, 3 busy or unavailable.
    int takePodWidgetScreenshot();
    // Appended (1108): Toolkit UID only. Sent just before a Widget Deck frame: the setup requests that frame shows
    // waiting for a display (Android Widget, Wallpaper; 0 none). They apply when that frame does, so a Cancel tap
    // comes back with the request that was on screen (onPodSetupCancel).
    void setPodSetupWaitShown(long widgetToken, long wallpaperToken);
    // Appended (1113): Toolkit UID only. Bluetooth Input's Classic profile (ClassicMouseHost): 0 reads its flags, 1 turns
    // it on, 2 off (root helper only: a fixed resource overlay on the Bluetooth app, then a Bluetooth restart). The
    // flags (PROFILE_*) or a negative failure. Blocking for up to about 40 s while Bluetooth restarts.
    int classicInputProfile(int action);
    // Appended (1113): Toolkit UID only. Classic Pair: the Pod is discoverable for 2 minutes (on), or back to its scan
    // mode (off). owner: Toolkit's token; the window ends when its process does. 0, or a failure code.
    int classicInputDiscoverable(IBinder owner, boolean on);
    // Appended (1114): Toolkit UID only. The fan heat rule: from onCelsius (0 = off) the fan goes to INAIR's Default
    // until the processor cools to coolCelsius (a lower level). False for values outside FanHeatRule's levels.
    boolean configureFanHeatRule(int onCelsius, int coolCelsius);
    // Appended (1114): Toolkit UID only. The hottest CPU core in tenths of a degree Celsius, or Integer.MIN_VALUE.
    int readCpuTemperature();
    // Appended (1115): Toolkit UID only. Custom fan speed (FanSpeed): percent MIN..MAX, or 0 for INAIR's own speeds.
    // A FanSpeedCommand result.
    int setFanCustomSpeed(int percent);
    // Appended (1115): Toolkit UID only. {has a fan (0/1), chosen speed, duty %, rpm, fan type}, -1 where unknown;
    // null when refused. Blocks for about 2 s while INAIR's fan service measures the rpm.
    int[] readFanStatus();
    // Appended (1115): Toolkit UID only. While the heat rule finds the Pod hot, the fan runs at full speed (FanSpeed.FULL)
    // instead of INAIR's speeds.
    boolean configureFanHeatFull(boolean full);
    // Appended (1115): Toolkit UID only. Android's Dark theme (night mode) for its own pages. 0 done, -1 not confirmed,
    // -2 refused.
    int setAndroidDarkTheme(boolean dark);
    // Appended (1116): Toolkit UID only. Lets Toolkit use the plugged-in IR blaster named deviceName (a /dev/bus/usb
    // path; only the supported blaster family) without Android's USB prompt. 0 granted, -1 failed, -2 refused,
    // -3 no such blaster.
    int grantIrBlasterUsb(String deviceName);
    // Appended (1116): what is running the fan right now: {package or the heat rule's key, mode}; empty when nothing is.
    String[] readFanController();
    // Appended (1117): Toolkit UID only. The Pod's Remotes page is turned upside down (a USB-C IR blaster at the Pod's
    // bottom points at the device): the helper turns its picture and touches over, and swaps the Volume keys.
    void setPodRemoteFlipped(boolean flipped);
    // Appended (1119): Toolkit UID only. The automations that have a "Send an IR button" step (IrSteps keys: a display
    // or 3D automation's result key and window mode, the Disconnects tab, an app's opens and closes). When one runs the
    // helper calls onAutomationIrStep and Toolkit sends the button. Display and 3D automations with only that step run
    // too. False when refused.
    boolean configureIrSteps(in String[] keys);
    // Appended (1119): Toolkit UID only. Whether the IR button of a step the helper asked for went out, for Recent runs.
    void reportIrStep(String key, boolean sent);
    // Appended (1120): Toolkit UID only. Custom fan speed's By temperature choice (FanCurve): an encoded curve, or null
    // or "" to end one and go back to INAIR's speeds. A FanSpeedCommand result. From 1120 readFanStatus's answer is
    // longer (FanCurve.STATUS_LENGTH: INAIR's fan temperature, the curve, and the Pod's own speeds and points).
    int setFanCurve(String curve);
    // Appended (1121): Toolkit UID only. The fan's live reading without any setting reads: {duty %, rpm, INAIR's fan
    // temperature in tenths of °C}, -1 (the temperature Integer.MIN_VALUE) where unknown; null when refused. From 1121
    // readFanStatus's answer also carries the Pod's own CPU and GPU load points (FanCurve.LOADS_LENGTH).
    int[] readFanLive();
    // Appended (1130). Toolkit UID only. Bounded recent runs, in memory for this helper session.
    String[] readAutomationHistory();
    // Appended in 1157 for the opt-in Pod camera test.
    int grantPodPreviewUsb(String deviceName);

    // Appended in 1220. Same-UID voice session only. No speech, intent or arbitrary setting.
    // A positive one-use handle binds this operation and open task through confirmation.
    long prepareVoiceWindow(int operation, int amount, String appPackage);
    int applyVoiceWindow(long handle);

    // Appended in 1227. The helper rechecks the slot when a queued drawing arrives.
    boolean shortcutCurrent(int slot, long revision);
    boolean runDrawShortcut(int slot, int action, long revision);
}
