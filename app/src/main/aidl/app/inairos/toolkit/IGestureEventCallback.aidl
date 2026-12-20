package app.inairos.toolkit;

interface IGestureEventCallback {
    void onModeChanged(String mode, String hint, int displayId);
    void onNativeTrackpad(int displayId);
    void onControllerStopped();
    void onControllerStopRequested();
    void onHaptic(int type);
    void onDpadSelectArmed(int displayId);
    void onLongHomeRequested(boolean presenting);
    void onMappedShortcutRequested(boolean presenting, int action, int source);
    void onToolkitSurfaceToggleRequested();
    void onPodWidgetDeckVisibilityChanged(boolean visible, boolean previewMode);
    void onPodWidgetDeckPageChanged(int page);
    void onPodWidgetDeckAction(int action);
    void onSketchSettingsChanged(int brushSize, int eraserSize,
            int brushColor, int backgroundColor, int lastMenu,
            boolean eraserSelected);
    void onSketchDocumentChanged(in byte[] imagePng);
    void onDisplayModeMenuVisibilityChanged(boolean visible, int displayId, int dismissReason);
    void onDisplayModeDpadChanged(boolean enabled);
    void onDisplayModeResult(String title, String detail, int displayId);
    int getShizukuAuthorizationState();
    void onPodMediaSeek(String identity, int permille);
    void onPodWidgetScreenshot(in byte[] imagePng);
    void onPodWidgetDeckOrderChanged(in int[] expectedPages, in int[] orderedPages);
    void onPodWidgetDeckResetOrder(in int[] expectedPages);
    void onPodWidgetNavigationRequest(String expected,int action,int page,in int[] ordered);
    void onPodWidgetScreenshotCaptured(int requestId,in byte[] imagePng);
    // Appended: actual surface/touch/page result, separate from Binder queue acceptance.
    void onPodWidgetRestoreResult(int requestId,int origin,int page,int result);
    // Appended: fresh artwork only after the helper proves a missed output edge.
    void onWidgetDisconnectFrameRequested(long requestId,long deadlineElapsed);
    // Fixed warning only, with no commands or user data.
    void onGestureActivationUnavailable();
    // Appended: bounded, fixed mode-name feedback from the currently attached helper.
    void onGestureModeTextFeedback(IBinder helper, long request, String key, long deadlineElapsed);
    // A current helper and exact displayed revision are required for every panel action.
    void onPodAccessPanelAction(IBinder helper,long session,long revision,int action);
    // Only after the privileged helper has read back INAIR's saved distance.
    boolean onWindowDistanceSaved(IBinder helper, float distance);
    // App-owned assistant/launch-app routes carry the helper-confirmed mode.
    void onExternalModeShortcutRequested(IBinder helper, int mode, int action, int source);
    // Appended: a round capture of the Pod's own screen (widgets closed, no external display).
    void onPodScreenScreenshotCaptured(int requestId, in byte[] imagePng);
    // Appended: what this helper's format observer can vouch for; empty withdraws it.
    oneway void onRendererFormatHandoff(in long[] handoff);
    // Appended (build 670): durable app-side record that the helper is about to turn a
    // background-start exemption on for this package (owned=true; the helper grants only after
    // true) or has confirmed it reset (owned=false). Fixed app-op; validated package.
    boolean onBackgroundStartExemption(IBinder helper, String packageName, boolean owned);
    // Appended (build 682): the USB Camera page's pinch zoom on the Pod screen (1-4x and the
    // centre it looks at), so photos, videos and screenshots match what the screen shows.
    oneway void onPodCameraZoom(IBinder helper, float zoom, float centerX, float centerY);
    // Appended (build 687): the Android Widget page's grab bars on the Pod asked for this size
    // (finger lifted). The app applies it only while its resize-with-handles screen is open.
    oneway void onPodAndroidWidgetResize(IBinder helper, int width, int height);
    // Appended (build 698): Window Controls saved the multi-window distance rule. distance is NaN
    // when the preferred distance is unchanged; the app commits all three before acknowledging.
    boolean onWindowDistanceRuleSaved(IBinder helper, float distance, boolean applyDistance,
            int timing);
    // Appended (768): bind every media action to the rendered source and attached helper.
    void onPodMediaControlBound(IBinder helper, String token, int action);
    void onPodMediaSeekBound(IBinder helper, String token, String identity, int permille);
    // Appended (770): bounded original-uptime contacts; only the current helper/page/host owns them.
    oneway void onPodBluetoothTouch(IBinder helper,long pageEpoch,long hostEpoch,long revision,
            int generation,long sequence,long eventTime,boolean valid,boolean cancelled,
            in int[] ids,in float[] xs,in float[] ys);
    oneway void onPodBluetoothControl(IBinder helper,long pageEpoch,long hostEpoch,long revision,int action);
    // Appended (773): the current helper's visible Remote Controls launcher only.
    oneway void onRemoteControlsAction(IBinder helper,int action);
    // Appended (774): current helper/session only; bounded genuine-request status, never persisted.
    oneway void onPodBluetoothPairingEvent(IBinder helper,long operation,long challenge,
            int event,int reason,int variant,int key,String address,String label,long deadlineElapsed);
    // Appended (779): observation correlation is retained through async callback delivery.
    oneway void onPodBluetoothObservedPairingEvent(IBinder helper,long operation,long observationId,long challenge,
            int event,int reason,int variant,int key,String address,String label,long deadlineElapsed);
    // Appended (788): current helper and visible Settings page lifetime only.
    // 0 enters the page, -1 leaves it. 2000..2003 are explicit user controls.
    oneway void onPodSettingsAction(IBinder helper,long pageSession,int action,int value);
    // Appended (789): a held +/- adjustment is bound to its original timer field and page.
    oneway void onPodTimeToolAction(IBinder helper,long pageSession,int mode,int selectedField,int action,long stateRevision,long eventUptime);
    // Appended (830): a Draw mode stroke in Pod coordinates (x,y pairs), the most fingers down at once and its
    // duration. tap: a short still one-finger touch (not a drawing).
    oneway void onPodDrawStroke(IBinder helper,in float[] points,int fingers,long durationMs,boolean tap);
    // Appended (831): replaces onPodDrawStroke (no longer sent). tapFingers: 0 for a drawing, otherwise the finger
    // count of a short still tap. windowMode: the helper-confirmed external window mode (ExternalShortcutPolicy
    // SINGLE/MULTI, -1 unknown) so the app runs the gesture's action for that mode.
    oneway void onPodDrawStroke2(IBinder helper,in float[] points,int fingers,long durationMs,int tapFingers,int windowMode);
    // Appended (831): the path so far while drawing, only while the Draw gestures recorder asked for it.
    oneway void onPodDrawProgress(IBinder helper,in float[] points,int fingers);
    // Appended (832): replaces onPodDrawStroke2 (no longer sent). flags: 1 = held still at the end, 2 = the touch
    // ended as a slide adjust (nothing to run).
    oneway void onPodDrawStroke3(IBinder helper,in float[] points,int fingers,long durationMs,int tapFingers,int windowMode,int flags);
    // Appended (832): replaces onPodDrawProgress: only the points added since index start of stroke strokeId;
    // sentUptime is the helper's uptimeMillis when sent (preview delay log).
    oneway void onPodDrawProgress2(IBinder helper,int strokeId,int start,in float[] points,int fingers,long sentUptime);
    // Appended (832): the drawing so far, held still at its end (fingers still down) so a slide action can begin.
    // 833: no longer sent (slide actions retired); kept so the callback ids stay put.
    oneway void onPodDrawEndHold(IBinder helper,in float[] points,int fingers,int windowMode);
    // Appended (834): the Wallpaper page's zoom and position after a pinch, drag or double-tap, to save.
    oneway void onPodWallpaperFraming(IBinder helper,float zoom,float panX,float panY);
    // Appended (849): replaces onPodDrawStroke3 (no longer sent): also each finger's own path for two- and three-finger
    // drawings, concatenated in fingerPoints with the point count of each finger in fingerCounts (empty otherwise).
    oneway void onPodDrawStroke4(IBinder helper,in float[] points,int fingers,long durationMs,int tapFingers,int windowMode,int flags,in float[] fingerPoints,in int[] fingerCounts);
    // Appended (849): replaces onPodDrawProgress2 (no longer sent): live preview tracks (0 = midpoint, 1.. = each
    // finger); starts[t] is where track t's new points start, counts[t] how many, all new points concatenated.
    oneway void onPodDrawProgress3(IBinder helper,int strokeId,in int[] starts,in float[] points,in int[] counts,int fingers,long sentUptime);
    // App-owned picker visibility. Writes compare the exact displayed choices and expire promptly.
    int[] getGesturePickerVisibility(IBinder helper,int windowMode,int source);
    int[] setGesturePickerVisibility(IBinder helper,int windowMode,int source,in int[] expected,
            int mode,boolean shown,long deadlineElapsed);
    // Fixed footer actions from the current gesture picker.
    int[] showAllGesturePickerModes(IBinder helper,int windowMode,int source,in int[] expected,long deadlineElapsed);
    oneway void onGesturePickerOpenCustomGestures(IBinder helper,int windowMode,int source);
    // Appended (932): an automation just ran (an app's package or a display trigger's key); at most once per
    // key every 15 s. Toolkit shows its popup when the user turned that on.
    oneway void onAutomationRan(IBinder helper,String key);
    // Queried once before a physical display-connect automation. No receiver or setup details cross IPC.
    boolean widgetSetupOwnsConnection(IBinder helper);
    // Appended (1093): the user closed the voice card (a tap on the Pod, or Home). A listen in progress ends as
    // cancelled; a question counts as no.
    oneway void onVoiceCardDismissed(IBinder helper);
    // Appended: what happened to the voice question shown with showVoiceQuestion: 1 on a screen, 2 couldn't be shown,
    // 3 Yes (tapped, said or the voice button), 4 No (tapped or said), 5 went away by itself (its display changed),
    // 6 nobody answered in time.
    oneway void onVoiceQuestion(IBinder helper, int id, int event);
    // Appended (1108): a tap on the Cancel place of the Android Widget or Wallpaper page (page), with the setup request
    // that page showed when the finger went down (0: it showed no wait, so the tap is the page's own note).
    oneway void onPodSetupCancel(IBinder helper, int page, long shownToken);
    // Appended (1119): an automation with a "Send an IR button" step ran (key: its IrSteps key). Toolkit sends the
    // button and answers with reportIrStep.
    oneway void onAutomationIrStep(IBinder helper, String key);
    // Appended in 1157 for the opt-in Pod camera test.
    oneway void onPodPreviewTap(IBinder helper, int token, long uptime);

    // 1227. A queued action is valid only within the originating mode interval.
    oneway void onExternalShortcut(IBinder helper,int slot,int action,int source,long revision,long at);
    oneway void onPodDrawStroke5(IBinder helper,in float[] points,int fingers,long durationMs,int tapFingers,
            int slot,int flags,in float[] fingerPoints,in int[] fingerCounts,long revision,long at);
}
