package app.inairos.toolkit;

import android.animation.ObjectAnimator;
import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.TextUtils;
import android.text.Spanned;
import android.text.InputType;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;
import java.lang.reflect.Method;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import org.lsposed.hiddenapibypass.HiddenApiBypass;

import rikka.shizuku.Shizuku;
import java.util.List;
import java.util.ArrayList;

public class MainActivity extends ToolkitActivity {
    private static final String ACTION_RECREATE_WINDOW =
            "app.inairos.toolkit.action.RECREATE_WINDOW";
    /** Show the Shizuku setup guide at its pairing step (UI only; no action). From ShizukuPairingActivity. */
    static final String EXTRA_SHOW_SHIZUKU_GUIDE = "app.inairos.toolkit.extra.SHOW_SHIZUKU_GUIDE";
    /** Under the app name, before the version. Settings › Resources has the full sentence (SettingsHubActivity). */
    static final String UNOFFICIAL_LABEL = "Unofficial project";
    private ShizukuSetupGuide shizukuGuide;
    private long firstSetupAuthorizationInstall;
    /** The Shizuku or Root button tapped last (null: the saved privilege mode); Root hides the Shizuku guide. */
    private AppPreferences.PrivilegeMode setupChoice;
    private static final long CONTROLLER_START_RECHECK_MS = 650L;
    private PrivilegeBridge privilege;
    private PodAccessView podAccessView;
    private PodAccessState podAccessState;
    private boolean podAccessKeySaved,podAccessCannotStart,podReturning;
    private java.util.concurrent.atomic.AtomicBoolean podReturnAllowed;
    private int podAccessPanel, podAccessReturnPage=0,podAccessTarget=PodAccessState.SHIZUKU;
    private boolean podAccessRecovery,podBootBusy,podRemovingRoot;
    private long podRemoveArmedUntil;
    private String podBootStatus="not_checked";
    private Object podBootConnection;
    private int podBootGeneration;
    private ExternalDisplayMonitor podAccessDisplays;
    private int podAccessBackPanel;
    private Object podAccessHiddenConnection;
    private final Runnable podAccessRefresh=()->{
        if(podAccessView!=null&&this.activityResumed&&!isFinishing()){
            refreshPodAccess();this.lifecycleHandler.postDelayed(this.podAccessRefresh,900L);
        }
    };
    private SettingToggleRow bootSetting;
    private BatteryStatusRow batterySetting;
    private String toolkitBackgroundMode = "unknown";
    private int toolkitBackgroundRequest;
    private boolean toolkitBackgroundPending;
    private AppPreferences.PrivilegeMode toolkitBackgroundRequestedMode;
    private SettingToggleRow widgetDeckSetting;
    private LinearLayout podStartupRow;
    private TextView podStartupMethod, podStartupHint, podStartupAllow;
    private ShizukuBootWatch podStartupWatch;
    private LinearLayout podStartupAccess;
    private int bootMinimum;
    private boolean podStartupBusy;
    private Button serviceButton;
    private TextView modeStatusValue;
    private TextView modeStatusDetail;
    private TextView statusGestures;
    private TextView updateStatusBadge;
    private ImageView updateAction;
    private ObjectAnimator updateSpin;
    private boolean shizukuLifecycleInFlight;
    private final Object shizukuLifecycleOwner=new Object();
    private boolean shizukuMutationSent;
    private int shizukuLifecycleGeneration;
    private String shizukuLifecycleMessage = "";
    private String shizukuLifecycleFailure = "";
    private Runnable shizukuLifecyclePoll;
    private AlertDialog shizukuControlDialog;
    private AlertDialog rootControlDialog;
    private AlertDialog shizukuControlHelpDialog;
    private final ShizukuOpenRetrySession shizukuOpenRetry = new ShizukuOpenRetrySession();
    /** The return to Toolkit has its own generation; set while an early return (Shizuku running) confirms. */
    private int shizukuReturnGeneration;
    private boolean shizukuEarlyReturnActive;
    private final ShizukuStartupConnection shizukuStartupConnection = new ShizukuStartupConnection();
    private final ShizukuStopSession shizukuStopRetry = new ShizukuStopSession();
    private boolean shizukuStopPending;
    private final ShizukuReturnSession shizukuReturn = new ShizukuReturnSession();
    private final ShizukuAttachRecovery shizukuAttachRecovery = new ShizukuAttachRecovery();
    private Runnable shizukuAttachPoll;
    private java.util.concurrent.atomic.AtomicBoolean shizukuAttachOwned;
    private Runnable shizukuReturnPoll;
    private java.util.concurrent.atomic.AtomicBoolean shizukuReturnFallbackAllowed;
    private final Handler lifecycleHandler = new Handler(Looper.getMainLooper());
    private final Runnable widgetSetupOffer=this::offerWidgetSetup;
    private void offerWidgetSetup(){
        lifecycleHandler.removeCallbacks(widgetSetupOffer);
        if(!activityResumed)return;
        long wait=WidgetSetupHandoff.confirmWait(this);
        if(WidgetSetupHandoff.pending(this)&&wait>0)lifecycleHandler.postDelayed(widgetSetupOffer,wait+1L);
        else WidgetSetupHandoff.offer(this);
    }
    private LinearLayout privilegeButtons;
    /** Under the privilege buttons while Shizuku is connected: what its kind adds (ShizukuKind.rootFeatures). */
    // Setup mode (neither Shizuku nor Root ready): only the Shizuku / Root buttons and a centred note show.
    private View serviceControlsRow, settingsSearchRow, bodyRowView, overflowView;
    private TextView setupNote;
    private Button leavePairing;
    private ToolkitScrollView setupScroll;
    private static final String GUIDE_POSITION = "main.guide.position";
    private boolean pairingFromRoot;
    private static final String PAIRING_FROM_ROOT = "pairingFromRoot";
    /**
     * In setup mode the PRIVILEGE MODE label, the Shizuku / Root buttons and the note form one block
     * centred in the page (the note no longer points "above"); they go back to the header when one is ready.
     */
    private LinearLayout setupBlock, setupColumn, headerView;
    /** The Shizuku / Root, service, search and hint rows, beside the side keys (headerView keeps the title). */
    private LinearLayout headerLower;
    private int headerLowerInsetDp;
    private TextView privilegeLabelView;
    private int privilegeLabelIndex = -1;
    private ViewGroup.LayoutParams privilegeLabelParams, privilegeButtonsParams;
    private boolean setupModeShown;
    /** When the current gap with nothing ready or connecting began (0: none). */
    private long setupGapSince;
    private final Runnable setupGapSettled = this::refresh;  // the setup card too, not only the page around it
    /** The auth key card after a first setup, above the sections; GONE when there is nothing to offer. */
    private ShizukuKeyCard keyCard;
    private static final String KEY_CARD_OPEN = "shizuku_key_card_open";
    /** After a first setup the status card says TOOLKIT IS READY for a moment once the service runs. */
    private AppPreferences.PrivilegeMode firstReadyMode;
    private long firstReadyUntil;
    static final long FIRST_READY_MS = 6_000L;
    private final Runnable firstReadyOver = this::refreshControllerState;
    private ScrollView mainScroll;
    private ScrollRailView scrollRail;
    /** The line under the fixed header; its right end follows the cards' right edge. */
    private View headerDivider;
    private int headerDividerInset;
    /** Settings search: the box under the service row, and the results that take the
     *  cards' place while it has text. The query survives the page being rebuilt. */
    private EditText settingsSearch;
    private ToolkitScrollView searchResults;
    private LinearLayout searchList;
    private TextView searchClear;
    private String searchQuery = "";
    /** Keyboard button beside the search box and the app drawer's built-in keypad. The
     *  keyboard choice is the drawer's saved one, so both searches behave the same. */
    private LinearLayout searchKeyboardButton;
    // With "System keyboard & side keys", the drawer's letter column types into the search.
    private DrawerLetterRail searchKeys;
    private TextView searchKeysHint;
    private SearchBackspaceButton searchBackspace;
    private boolean searchKeysDigits;
    private SettingsSearch.Finder searchFinder;
    private int searchEdgeDp;
    static final String SEARCH_KEYS_HINT = "Type in the search bar, or tap the letters on the right.";
    /** Visible gap between the tiles (or search results) and the side keys, the keys' width, and
     *  their distance from the window edge. */
    static final int SEARCH_KEYS_GAP_DP = 14, SEARCH_KEYS_WIDTH_DP = 28, SEARCH_KEYS_END_DP = 6;
    /** The cards' own inner side padding: the tiles start this far inside the scroll padding. */
    static final int CARD_INSET_DP = 14;

    /** Right padding of the cards' scroll view beside the side keys: the tiles stop
     *  {@link #SEARCH_KEYS_GAP_DP} before the keys; while the cards scroll, the rail sits between,
     *  its touch area over the cards' empty inner padding, so the tiles end at its edge. */
    static int keysCardsPaddingDp(boolean scrolls) {
        return scrolls ? ScrollRailMetrics.PAGE_RAIL + ScrollRailMetrics.PAGE_OUTER - CARD_INSET_DP
                : SEARCH_KEYS_GAP_DP - CARD_INSET_DP;
    }

    /** The rows' own end margin: the Shizuku / Root, service and search rows end 4 inside their padding. */
    static final int HEADER_ROW_END_DP = 4;

    /** Right padding of the rows beside the side keys: their visible edge ends {@link #SEARCH_KEYS_GAP_DP}
     *  before the keys (as the tiles and results do); without keys, the usual page inset. */
    static int headerRowsPaddingDp(boolean keysShown, int pageInsetDp) {
        return keysShown ? SEARCH_KEYS_GAP_DP - HEADER_ROW_END_DP : pageInsetDp;
    }
    private DrawerKeypad searchKeypad;
    /** The cards and results with the search keypad over their bottom. */
    private KeypadStage keypadStage;
    private DrawerMenu keyboardMenu;
    private boolean searchKeypadWanted;
    /** Launcher apps for the settings search, loaded once in the background on the first
     *  search and again after returning to the page; null until loaded. */
    private volatile List<SettingsSearch.App> searchApps;
    private boolean searchAppsLoading;
    private AppIconLoader searchIcons;
    private PodUi.WindowClass renderedWindowClass;
    private boolean responsiveRebuildPending;
    private boolean activityResumed;
    private int appliedExternalUiGeneration;
    private int pendingExternalUiGeneration;
    private Boolean windowTrackingEnabled;
    private boolean controllerStateListenerRegistered;
    private final Runnable controllerStartingRecheck = this::reconcileStartingControllerState;
    private final Runnable externalUiScaleRecovery = this::applyExternalUiScaleRecovery;
    private final SharedPreferences.OnSharedPreferenceChangeListener
            controllerStatePreferenceListener = (preferences, key) -> {
                boolean stateChanged = AppPreferences.isControllerStatePreference(key);
                if (!stateChanged && !AppPreferences.isGestureModePreference(key)) return;
                runOnUiThread(() -> {
                    if (serviceButton == null) return;
                    // A mode event can refresh before the service saves its new
                    // gesture name. Observe that write even when ACTIVE stays ACTIVE.
                    refreshControllerState();
                    if (stateChanged) syncWindowTrackingMode();
                });
            };
    private final Runnable privilegeListener = () -> {
        refresh();
        refreshToolkitBackgroundStatus();
        runOnUiThread(this::completePendingShizukuSwitch);
    };
    private final PrivilegeBridge.GestureListener controllerListener =
            new PrivilegeBridge.GestureListener() {
                @Override public void onModeChanged(String mode, String hint, int displayId) {
                    refresh();
                }
                @Override public void onNativeTrackpad(int displayId) {
                    refresh();
                }
                @Override public void onControllerStopped() {
                    refresh();
                }
            };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        BootDiagnostics.captureLatestProcessExit(this);
        BootDiagnostics.record(this, "main_activity_created", "user opened Toolkit");
        appliedExternalUiGeneration = ExternalUiScaleRecovery.currentGeneration();
        AppPreferences.registerControllerStateListener(
                this, controllerStatePreferenceListener);
        controllerStateListenerRegistered = true;
        if (AppPreferences.detectPackageUpdate(this)) {
            AppPreferences.requestNativeFallback(this);
            android.util.Log.i("INAIRToolkit",
                    "Package update detected; requiring Native recovery");
        }
        getWindow().setStatusBarColor(PodUi.BG);
        getWindow().setNavigationBarColor(PodUi.BG);
        reconcileControllerState();
        privilege = PrivilegeBridge.get(this);
        privilege.addStateListener(privilegeListener);
        privilege.addGestureListener(controllerListener);
        privilege.connectSelected(false);
        setContentView(buildContent());
        PodUi.immersive(getWindow().getDecorView());
        if (state != null) {
            restoreSetupPosition(state);
            if (keyCard != null && state.getBoolean(KEY_CARD_OPEN)) keyCard.setOpen(true);
        }
        if(!(this instanceof PodAccessActivity))requestNotificationPermissionIfNeeded();
    }

    @Override
    protected void onResume() {
        super.onResume();
        activityResumed = true;
        ShizukuAutomationAuth.forgetRemovedKey(this);  // Shizuku may have been uninstalled meanwhile
        if(!(this instanceof PodAccessActivity))offerWidgetSetup();
        privilege.onToolkitForegrounded();
        completePendingShizukuSwitch();  // Back from Shizuku after the popup's Open Shizuku
        RemoteCastNotificationService.rebindIfUnbound(this, false);  // E.g. after an update INAIR refused the bind
        // Apply an own-window rule only when the main page is actually resumed
        // on an external app display, never while a Settings subpage is edited.
        android.view.Display activityDisplay = android.os.Build.VERSION.SDK_INT >= 30
                ? getDisplay() : getWindowManager().getDefaultDisplay();
        if (getClass() == MainActivity.class && activityDisplay != null
                && activityDisplay.getDisplayId() > 2)
            ControlOverlayService.pushWindowLayoutPolicy(this);
        reconcileControllerState();
        PodUi.immersive(getWindow().getDecorView());
        refresh();
        refreshToolkitBackgroundStatus();
        // The drawer shares the search keyboard choice; it may have changed meanwhile.
        applySearchKeyboard();
        // Apps may have been installed or removed meanwhile: refresh a loaded list in the
        // background; the current results stay until the new list arrives.
        if (searchApps != null) loadSearchApps();
        if(this instanceof PodAccessActivity){
            podAccessKeySaved=ShizukuAutomationAuth.ready(this);podAccessCannotStart=ShizukuStartSupport.of(this).cannotStart();
            lifecycleHandler.removeCallbacks(podAccessRefresh);lifecycleHandler.post(podAccessRefresh);
        }else{refreshUpdateHeader();scheduleExternalUiScaleRecovery();consumeSetupRequest();showGuideIfAsked(getIntent());}
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        saveSetupPosition(state);
        // Only whether it was open; a pasted key is never written out.
        if (keyCard != null && keyCard.getVisibility() == View.VISIBLE) state.putBoolean(KEY_CARD_OPEN, keyCard.isOpen());
    }

    // Preserve only presentation state. Never restore a code, a grant or a completed step.
    private void saveSetupPosition(Bundle state) {
        if (pairingFromRoot) state.putBoolean(PAIRING_FROM_ROOT, true);
        if (setupScroll == null || !setupModeShown || shizukuGuide == null
                || shizukuGuide.getVisibility() != View.VISIBLE) return;
        int[] steps = shizukuGuide.stepPosition();
        if (steps == null) return;
        View focus = getCurrentFocus();
        if (focus != null && !focus.isInTouchMode() && focus.getTag() instanceof String tag
                && guideFocusTarget(tag)) state.putString(GUIDE_POSITION + ".focus", tag);
        state.putIntArray(GUIDE_POSITION, new int[] {steps[0], steps[1], setupScroll.getScrollY(),
                setupRange(setupScroll), setupScroll.getWidth()});
    }

    // Restore keyboard navigation only for known controls, never the code field or its contents.
    private static boolean guideFocusTarget(String tag) {
        return "main-back-to-menu".equals(tag) || "main-shizuku-guide-back".equals(tag)
                || "main-shizuku-guide-next".equals(tag) || "shizuku-pairing-primary".equals(tag)
                || "shizuku-pairing-wireless".equals(tag) || "shizuku-pairing-accessibility".equals(tag)
                || (tag.startsWith("shizuku-pairing-check-") && tag.endsWith("-action"))
                || tag.startsWith("main-shizuku-guide-step:");
    }

    private void restoreSetupPosition(Bundle state) {
        if (shizukuGuide == null || setupScroll == null) return;
        boolean fromRoot = state.getBoolean(PAIRING_FROM_ROOT);
        if (fromRoot && !canPairFromRoot()) return;
        int[] position = state.getIntArray(GUIDE_POSITION);
        if (position == null || position.length != 5) {
            if (fromRoot) openPairingFromRoot();
            return;
        }
        if (fromRoot) {
            pairingFromRoot = true;
            shizukuGuide.setPairingFromRoot(true);
        } else {
            setupChoice = AppPreferences.PrivilegeMode.SHIZUKU;
        }
        applySetupMode();
        updateShizukuGuide();
        if (!setupModeShown || !shizukuGuide.restoreStep(position[0], position[1])) return;
        ToolkitScrollView scroll = setupScroll;
        String focusTag = state.getString(GUIDE_POSITION + ".focus");
        scroll.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                scroll.removeOnLayoutChangeListener(this);
                if (scroll != setupScroll || !setupModeShown || !shizukuGuide.sameStep(position[0],position[1])) return;
                restoreOffset(scroll, position[2], position[3], position[4]);
                if (focusTag == null || !guideFocusTarget(focusTag) || scroll.isInTouchMode()
                        || ShizukuPairingRelay.state() == ShizukuPairingCodes.State.WAITING) return;
                View target = "main-back-to-menu".equals(focusTag) ? leavePairing : scroll.findViewWithTag(focusTag);
                if (target != null && target.isShown() && target.isEnabled()) target.requestFocus();
            }
        });
    }

    private static int setupRange(ToolkitScrollView scroll) {
        return Math.max(0, scroll.getChildAt(0).getHeight() - scroll.getHeight()
                + scroll.getPaddingTop() + scroll.getPaddingBottom());
    }

    private static void restoreOffset(ToolkitScrollView scroll, int y, int range, int width) {
        int now = setupRange(scroll);
        int target = range > 0 && width != scroll.getWidth() ? Math.round(now * (y / (float) range)) : y;
        scroll.scrollTo(0, Math.max(0, Math.min(now, target)));
    }

    private static void rememberSetupScroll(ToolkitScrollView scroll) {
        // A width change can also happen in place without Activity recreation.
        scroll.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            int lastRange, lastY, lastWidth;
            boolean applying;
            {
                scroll.setOnScrollChangeListener((v, x, y, ox, oy) -> {
                    if (!applying && v.getWidth() == lastWidth) lastY = y;
                });
            }
            @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                if (lastWidth > 0 && lastWidth != scroll.getWidth() && lastRange > 0) {
                    applying = true;
                    restoreOffset(scroll, lastY, lastRange, lastWidth);
                    applying = false;
                }
                lastRange = setupRange(scroll);
                lastWidth = scroll.getWidth();
                lastY = scroll.getScrollY();
            }
        });
    }

    /** The Shizuku setup guide shows in setup mode while Shizuku is selected (see ShizukuPairingActivity). */
    private void updateShizukuGuide() {
        if (shizukuGuide == null) return;
        boolean running = isShizukuRunning();
        AppPreferences.PrivilegeMode choice = setupChoice != null ? setupChoice : AppPreferences.getPrivilegeMode(this);
        boolean shown = setupModeShown && (pairingFromRoot || choice == AppPreferences.PrivilegeMode.SHIZUKU);
        if (!shown || pairingFromRoot) firstSetupAuthorizationInstall = 0;
        else if (activityResumed && !running && !ShizukuSetupGuide.ranBefore(this)) {
            firstSetupAuthorizationInstall = ShizukuSetupGuide.shizukuInstallTime(this);
            // A first setup: the main page offers the auth key once Shizuku is connected.
            ShizukuKeyCard.note(this, firstSetupAuthorizationInstall);
        }
        if (running) ShizukuSetupGuide.markRan(this);  // paired: later stops get the short Start card
        shizukuGuide.show(shown);
        maybeOfferFirstSetupAuthorization();
    }

    private void maybeOfferFirstSetupAuthorization() {
        if (firstSetupAuthorizationInstall == 0 || !activityResumed || !hasWindowFocus()
                || shizukuGuide == null || !shizukuGuide.isShown() || !isShizukuRunning()) return;
        long install = firstSetupAuthorizationInstall;
        firstSetupAuthorizationInstall = 0;
        privilege.offerFirstSetupShizukuAuthorization(this, install);
    }

    /** A request to show the guide's pairing step (Pair Shizuku, Toolkit's pairing notification). UI only. */
    private void showGuideIfAsked(Intent intent) {
        if (intent == null || !intent.getBooleanExtra(EXTRA_SHOW_SHIZUKU_GUIDE, false)) return;
        intent.removeExtra(EXTRA_SHOW_SHIZUKU_GUIDE);
        setupChoice = AppPreferences.PrivilegeMode.SHIZUKU;  // a Shizuku pairing request: show the Shizuku guide
        updateShizukuGuide();
        if (shizukuGuide != null && shizukuGuide.getVisibility() == View.VISIBLE) shizukuGuide.showPairing();
    }

    @Override
    protected void onPause() {
        activityResumed = false;
        toolkitBackgroundRequest++;
        toolkitBackgroundPending = false;
        lifecycleHandler.removeCallbacks(podAccessRefresh);
        lifecycleHandler.removeCallbacks(widgetSetupOffer);
        lifecycleHandler.removeCallbacks(externalUiScaleRecovery);
        podRemoveArmedUntil = 0;  // Remove root access asks again after the page was left
        super.onPause();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if(this instanceof PodAccessActivity){readPodAccessRequest();refreshPodAccess();}
        if (intent != null && ACTION_RECREATE_WINDOW.equals(intent.getAction())) {
            getWindow().getDecorView().post(this::recreate);
        }
        // This launcher is public. Controller and widget actions must originate
        // from the app's controls, never from an incoming activity intent.
    }

    @Override
    protected void onDestroy() {
        if (searchIcons != null) searchIcons.close();
        lifecycleHandler.removeCallbacks(widgetSetupOffer);
        lifecycleHandler.removeCallbacks(setupGapSettled);
        lifecycleHandler.removeCallbacks(firstReadyOver);
        lifecycleHandler.removeCallbacks(podAccessRefresh);
        podBootGeneration++;
        if(podReturnAllowed!=null)podReturnAllowed.set(false);
        if(podAccessDisplays!=null)podAccessDisplays.stop();
        if (privilege != null) privilege.cancelPairSwitch(this);
        if (pairingFromRoot && shizukuGuide != null) shizukuGuide.setPairingFromRoot(false);
        if (shizukuStartOffer != null) shizukuStartOffer.dismiss();
        if(rootControlDialog!=null)rootControlDialog.dismiss();
        cancelShizukuLifecycleAction();
        if (shizukuControlHelpDialog != null) shizukuControlHelpDialog.dismiss();
        if (shizukuControlDialog != null) shizukuControlDialog.dismiss();
        lifecycleHandler.removeCallbacks(controllerStartingRecheck);
        lifecycleHandler.removeCallbacks(externalUiScaleRecovery);
        if (controllerStateListenerRegistered) {
            AppPreferences.unregisterControllerStateListener(
                    this, controllerStatePreferenceListener);
            controllerStateListenerRegistered = false;
        }
        privilege.removeStateListener(privilegeListener);
        privilege.removeGestureListener(controllerListener);
        super.onDestroy();
    }

    private void scheduleExternalUiScaleRecovery() {
        int generation = ExternalUiScaleRecovery.currentGeneration();
        if (generation <= appliedExternalUiGeneration) return;
        pendingExternalUiGeneration = generation;
        lifecycleHandler.removeCallbacks(externalUiScaleRecovery);
        lifecycleHandler.postDelayed(externalUiScaleRecovery, 450L);
    }

    private void applyExternalUiScaleRecovery() {
        if (!activityResumed || pendingExternalUiGeneration <= appliedExternalUiGeneration) {
            return;
        }
        Bundle setupPosition = new Bundle();
        saveSetupPosition(setupPosition);
        int scrollY = mainScroll == null ? 0 : mainScroll.getScrollY();
        if (updateSpin != null) {
            updateSpin.cancel();
            updateSpin = null;
        }
        setContentView(buildContent());
        PodUi.immersive(getWindow().getDecorView());
        refresh();
        refreshUpdateHeader();
        if (setupPosition.containsKey(GUIDE_POSITION)) restoreSetupPosition(setupPosition);
        if (mainScroll != null) {
            mainScroll.post(() -> mainScroll.scrollTo(0, scrollY));
        }
        appliedExternalUiGeneration = pendingExternalUiGeneration;
        android.util.Log.i("INAIRToolkit",
                "Rebuilt main UI after external INAIR display transition");
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (isCustomGestureMode()
                && action == MotionEvent.ACTION_SCROLL
                && (event.getMetaState() & KeyEvent.META_FUNCTION_ON) == 0) {
            // INAIR can report IMU-derived wheel bursts through more than one source.
            // Block every unmarked scroll while Custom mode owns the Pod. Scroll mode
            // marks its intentionally injected wheel events so they still reach this UI.
            return true;
        }
        if (cursorHiddenByCustomMode()
                && (action == MotionEvent.ACTION_HOVER_ENTER
                || action == MotionEvent.ACTION_HOVER_MOVE
                || action == MotionEvent.ACTION_HOVER_EXIT)) {
            // The firmware's invisible air ray can continue emitting hover motion after
            // its graphic is hidden. Do not let that motion change Toolkit focus/state.
            return true;
        }
        return super.dispatchGenericMotionEvent(event);
    }

    @Override
    protected boolean suppressToolkitHover() {
        return cursorHiddenByCustomMode();
    }

    /**
     * Hover is ignored only while a custom mode hides the cursor. Trackpad keeps its cursor,
     * as does every custom mode when "Hide cursor in custom gestures" is off, so hover
     * highlights stay on there.
     */
    private boolean cursorHiddenByCustomMode() {
        return isCustomGestureMode() && AppPreferences.shouldHideCustomCursor(this)
                && !"TRACKPAD".equals(AppPreferences.getGestureMode(this));
    }

    private boolean isCustomGestureMode() {
        return AppPreferences.getControllerState(this)
                == AppPreferences.ControllerState.ACTIVE;
    }

    private void syncWindowTrackingMode() {
        boolean enabled = !isCustomGestureMode();
        if (windowTrackingEnabled != null && windowTrackingEnabled == enabled) return;
        try {
            HiddenApiBypass.setHiddenApiExemptions(
                    "Landroid/view/Window;",
                    "Landroid/view/Window$WindowControllerCallback;",
                    "Landroid/app/ActivityClient;");
            Method getCallback = android.view.Window.class.getMethod(
                    "getWindowControllerCallback");
            Object callback = getCallback.invoke(getWindow());
            if (callback == null) return;
            Method setTrackMode = callback.getClass().getMethod(
                    "setWindowTrackMode", boolean.class);
            setTrackMode.setAccessible(true);
            setTrackMode.invoke(callback, enabled);
            windowTrackingEnabled = enabled;
            android.util.Log.i("INAIRToolkit", enabled
                    ? "Enabled INAIR window tracking for Native Air Mouse"
                    : "Disabled INAIR window tracking for Custom gestures");
        } catch (ReflectiveOperationException | RuntimeException exception) {
            android.util.Log.w("INAIRToolkit",
                    "INAIR per-window tracking control is unavailable", exception);
        }
    }

    private View buildContent() {
        if(this instanceof PodAccessActivity)return buildPodAccessContent();
        renderedWindowClass = PodUi.windowClass(this);
        boolean portrait = renderedWindowClass == PodUi.WindowClass.PORTRAIT;
        boolean wide = renderedWindowClass == PodUi.WindowClass.WIDE;
        FrameLayout root = new FrameLayout(this);
        root.setBackground(PodUi.pageBackground(this));
        root.addOnLayoutChangeListener((view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right <= left || bottom <= top || responsiveRebuildPending) return;
            PodUi.WindowClass actual = classifyWindow(right - left, bottom - top);
            if (actual == renderedWindowClass) return;
            responsiveRebuildPending = true;
            view.postDelayed(() -> {
                responsiveRebuildPending = false;
                if (PodUi.windowClass(this) != renderedWindowClass) recreate();
            }, 180L);
        });

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        root.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        int pageInset = portrait ? 22 : wide ? 46 : 38;
        // 10 below the search box, matching its 10 above, so it sits centred between the
        // service row and the divider (the header keeps its height). That bottom 10 now belongs
        // to the rows beside the side keys (headerLower); this part holds the title and PRIVILEGE MODE.
        header.setPadding(PodUi.dp(this, pageInset), PodUi.dp(this, 18),
                PodUi.dp(this, pageInset), 0);
        header.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        page.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Fit Back in the top bar during measurement, including live multi-window resizing.
        ToolkitBrandMark brandMark = new ToolkitBrandMark(this);
        brandMark.setClickable(true);
        brandMark.setFocusable(true);
        brandMark.setLongClickable(true);
        brandMark.setOnLongClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            openApplicationInfo();
            return true;
        });
        LinearLayout brandText = new LinearLayout(this);
        brandText.setOrientation(LinearLayout.VERTICAL);
        brandText.setPadding(PodUi.dp(this, 13), 0, 0, 0);
        float appTitleSize = portrait ? 20.5f : wide ? 22.5f : 22f;
        TextView title = PodUi.text(this, "INAIR Pod - INAIR OS Toolkit",
                appTitleSize, PodUi.TEXT);
        title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        brandText.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, PodUi.dp(this, 27)));
        LinearLayout versionRow = new LinearLayout(this);
        versionRow.setOrientation(LinearLayout.HORIZONTAL);
        versionRow.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        // A community app, not INAIR's: said under the name; the full sentence is in Settings › Resources.
        TextView unofficial = PodUi.text(this, UNOFFICIAL_LABEL + "  ·  ", 11f, PodUi.SECONDARY);
        unofficial.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        unofficial.setSingleLine(true);
        unofficial.setTag("main-unofficial");
        versionRow.addView(unofficial, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        TextView version = PodUi.text(this, "Ver: " + BuildConfig.VERSION_NAME,
                11f, PodUi.SECONDARY);
        version.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        versionRow.addView(version, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        updateAction = new ImageView(this);
        updateAction.setImageResource(R.drawable.ic_update);
        updateAction.setImageTintList(PodUi.iconFeedbackTint(PodUi.CYAN));
        updateAction.setDefaultFocusHighlightEnabled(false);
        // Keep the hit area, but align the glyph's visible edge near the version text.
        updateAction.setScaleType(ImageView.ScaleType.FIT_START);
        updateAction.setPadding(0, PodUi.dp(this, 3), PodUi.dp(this, 12), PodUi.dp(this, 3));
        updateAction.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            ImageView icon=(ImageView)v;
            icon.setPivotX(Math.min(r-l-icon.getPaddingRight(),b-t-icon.getPaddingTop()-icon.getPaddingBottom())/2f);
            icon.setPivotY((b-t)/2f);
        });
        updateAction.setClickable(true);
        updateAction.setFocusable(true);
        // A soft circle around the icon, which sits at the view's start.
        updateAction.setBackground(new GlyphHalo(updateAction, PodUi.dp(this, 3)));
        PodUi.allowOverhang(updateAction);
        updateAction.setContentDescription("Check updates");
        updateAction.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            startActivity(new Intent(this, UpdateActivity.class));
        });
        LinearLayout.LayoutParams updateParams = new LinearLayout.LayoutParams(
                PodUi.dp(this, 25), ViewGroup.LayoutParams.MATCH_PARENT);
        // ic_update has a 4/24 viewport inset; two real font spaces are the target ink gap.
        updateParams.setMarginStart(Math.max(0,Math.round(version.getPaint().measureText("  ")-PodUi.dp(this,13)/6f)));
        versionRow.addView(updateAction, updateParams);
        updateStatusBadge = PodUi.text(this, "", 9.5f, PodUi.SUCCESS);
        updateStatusBadge.setGravity(Gravity.CENTER);
        updateStatusBadge.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        updateStatusBadge.setPadding(PodUi.dp(this, 7), 0, PodUi.dp(this, 7), 0);
        updateStatusBadge.setVisibility(View.GONE);
        LinearLayout.LayoutParams updateBadgeParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, PodUi.dp(this, 17));
        // Overlap only the update view's empty right padding and vector inset.
        // Keep the icon's tap area while leaving two visible text spaces to the badge.
        updateBadgeParams.setMarginStart(Math.round(updateStatusBadge.getPaint().measureText("  ")
                - PodUi.dp(this, 12) - PodUi.dp(this, 13) / 6f));
        versionRow.addView(updateStatusBadge, updateBadgeParams);
        brandText.addView(versionRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, PodUi.dp(this, 19)));
        LinearLayout brand = new LinearLayout(this) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                Button back = leavePairing;
                int width = MeasureSpec.getSize(widthSpec);
                boolean showBack = back != null && back.getParent() == this && back.getVisibility() != GONE;
                boolean compact = width < PodUi.dp(getContext(), 560);
                // A window can become portrait without recreating the original wide header.
                float titlePx = (showBack && compact ? Math.min(20.5f, appTitleSize) : appTitleSize)
                        * PodUi.scale(getContext());
                if (title.getTextSize() != titlePx) {
                    title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, titlePx);
                }
                if (showBack) {
                    versionRow.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED);
                    float titleWidth = android.text.Layout.getDesiredWidth(title.getText(), title.getPaint());
                    float labelWidth = Math.max(titleWidth, versionRow.getMeasuredWidth());
                    LayoutParams margins = (LayoutParams) back.getLayoutParams();
                    int fixed = brandMark.getLayoutParams().width + overflowView.getLayoutParams().width
                            + margins.getMarginStart() + margins.getMarginEnd()
                            + brandText.getPaddingLeft() + brandText.getPaddingRight();
                    String full = "‹ Back to main menu";
                    float linkWidth = back.getPaint().measureText(full) + back.getPaddingLeft() + back.getPaddingRight();
                    String label = !compact
                            && width >= fixed + Math.ceil(labelWidth) + Math.ceil(linkWidth) ? full : "‹ Back";
                    if (!label.contentEquals(back.getText())) back.setText(label);
                }
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        brand.setOrientation(LinearLayout.HORIZONTAL);
        brand.setGravity(Gravity.CENTER_VERTICAL);
        brand.addView(brandMark, new LinearLayout.LayoutParams(
                PodUi.dp(this, 46), PodUi.dp(this, 46)));
        brand.addView(brandText, new LinearLayout.LayoutParams(
                0, PodUi.dp(this, 46), 1f));
        OverflowDotsView overflow = new OverflowDotsView();
        overflow.setContentDescription("Open Settings, Permissions, and Resources");
        // While nothing is set up, ⋮ (dimmed) offers setup and what still works without Shizuku or Root.
        overflow.setOnClickListener(view -> {
            if (setupModeShown) PrivilegedSetupGate.showMainMenu(this);
            else startActivity(new Intent(this, SettingsHubActivity.class));
        });
        overflowView = overflow;
        brand.addView(overflow, new LinearLayout.LayoutParams(
                PodUi.dp(this, 46), PodUi.dp(this, 46)));
        // The normal 46-unit bar grows to 48 only while the Back target is visible.
        header.addView(brand, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        refreshUpdateHeader();

        TextView privilegeLabel = PodUi.text(this, "PRIVILEGE MODE", 11.5f,
                PodUi.SECONDARY);
        privilegeLabel.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        header.addView(privilegeLabel, lp(-1, 22, 8));
        headerView = header;
        privilegeLabelView = privilegeLabel;
        privilegeLabelIndex = header.indexOfChild(privilegeLabel);
        privilegeLabelParams = privilegeLabel.getLayoutParams();

        // The side keys start at the top of the Shizuku / Root row. From that row down the page is
        // [rows, line, cards] beside the keys column; the rows end the keys' gap before them (the usual
        // page inset while the keys are hidden). bodyRow is added to the page below, after the header.
        LinearLayout bodyRow = new LinearLayout(this);
        bodyRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout keysSideColumn = new LinearLayout(this);
        keysSideColumn.setOrientation(LinearLayout.VERTICAL);
        bodyRow.addView(keysSideColumn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        headerLower = new LinearLayout(this);
        headerLower.setOrientation(LinearLayout.VERTICAL);
        headerLowerInsetDp = pageInset;
        headerLower.setPadding(PodUi.dp(this, pageInset), 0, PodUi.dp(this, pageInset), PodUi.dp(this, 10));
        keysSideColumn.addView(headerLower, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        privilegeButtons = new PrivilegeButtonPair();
        privilegeButtons.setOrientation(LinearLayout.HORIZONTAL);
        privilegeButtons.setGravity(Gravity.CENTER);
        addPrivilegeButton("Shizuku", AppPreferences.PrivilegeMode.SHIZUKU);
        addPrivilegeButton("Root", AppPreferences.PrivilegeMode.ROOT);
        headerLower.addView(privilegeButtons, lp(-1, -2, 0));
        privilegeButtonsParams = privilegeButtons.getLayoutParams();

        LinearLayout serviceControls = new ServiceControlPair(portrait);
        serviceControls.setOrientation(LinearLayout.HORIZONTAL);
        serviceControls.setGravity(Gravity.CENTER);
        serviceButton = PodUi.button(this, "Start service", false);
        serviceButton.setOnClickListener(v -> toggleService());
        styleAction(serviceButton, MainHeaderStyle.Finish.START);
        // Equal halves with the same 4-unit outer and inner margins as Shizuku/Root above, so
        // both rows share edges and the centre gap in every layout.
        LinearLayout.LayoutParams serviceButtonParams = new LinearLayout.LayoutParams(0,
                PodUi.dp(this, 48), 1f);
        serviceButtonParams.setMarginStart(PodUi.dp(this, 4));
        serviceButtonParams.setMarginEnd(PodUi.dp(this, 4));
        serviceControls.addView(serviceButton, serviceButtonParams);
        LinearLayout modeStatus = new LinearLayout(this);
        modeStatus.setOrientation(LinearLayout.HORIZONTAL);
        modeStatus.setGravity(Gravity.CENTER_VERTICAL);
        // Right padding plus the link's own inset matches the 15-unit left text inset. Two units
        // top and bottom let the 44-unit link sit exactly centred in the 48-unit card.
        modeStatus.setPadding(PodUi.dp(this, 15), PodUi.dp(this, 2),
                PodUi.dp(this, portrait ? 2 : 6), PodUi.dp(this, 2));
        modeStatus.setMinimumHeight(PodUi.dp(this, 48));
        modeStatus.setBackground(MainHeaderStyle.card(this));
        LinearLayout modeText = new LinearLayout(this);
        modeText.setOrientation(LinearLayout.VERTICAL);
        modeText.setGravity(Gravity.CENTER_VERTICAL);
        modeStatusValue = PodUi.text(this, "SERVICE OFF", 13, PodUi.SECONDARY);
        modeStatusValue.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        modeStatusValue.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        // One line that shrinks (down to 9.5) when a long mode name meets the Gestures link.
        modeStatusValue.setMaxLines(1);
        modeStatusValue.setAutoSizeTextTypeUniformWithConfiguration(
                Math.round(9.5f * PodUi.scale(this)), Math.round(13f * PodUi.scale(this)), 1,
                TypedValue.COMPLEX_UNIT_PX);
        modeText.addView(modeStatusValue, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, PodUi.dp(this, 22)));
        modeStatusDetail = PodUi.text(this, "Native controls", 10.75f,
                PodUi.SECONDARY);
        modeStatusDetail.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        // Long details (for example after privilege loss) shrink to 8 instead of wrapping.
        modeStatusDetail.setMaxLines(1);
        modeStatusDetail.setAutoSizeTextTypeUniformWithConfiguration(
                Math.round(8f * PodUi.scale(this)), Math.round(10.75f * PodUi.scale(this)), 1,
                TypedValue.COMPLEX_UNIT_PX);
        modeStatusDetail.setMinHeight(PodUi.dp(this, 16));
        // A fixed line height lets auto-size keep the full 10.75 size whenever the text fits.
        modeText.addView(modeStatusDetail, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, PodUi.dp(this, 16)));
        modeStatus.addView(modeText, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        // Opens Custom gestures (the modes, Guides, and the gear for popup and cursor settings); "Gestures ›" in every
        // layout. That page is GestureModesActivity now.
        statusGestures = PodUi.gesturesLink(this);
        statusGestures.setTag("main-status-gestures");
        statusGestures.setOnClickListener(v ->
                startActivity(new Intent(this, GestureModesActivity.class)));
        LinearLayout.LayoutParams guidesParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, PodUi.dp(this, 44));
        guidesParams.setMarginStart(PodUi.dp(this, 4));
        modeStatus.addView(statusGestures, guidesParams);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(0,
                PodUi.dp(this, 48), 1f);
        statusParams.setMarginStart(PodUi.dp(this, 4));
        statusParams.setMarginEnd(PodUi.dp(this, 4));
        serviceControls.addView(modeStatus, statusParams);
        headerLower.addView(serviceControls, lp(-1, -2, 8));
        serviceControlsRow = serviceControls;
        // Settings search, at the bottom of the fixed header so it never scrolls away and
        // sits right above the settings it searches.
        settingsSearchRow = settingsSearchBox();
        headerLower.addView(settingsSearchRow, lp(-1, -2, 10));
        // Says what the side keys are for, just under the search box, above the line.
        searchKeysHint = PodUi.text(this, SEARCH_KEYS_HINT, 12, PodUi.SECONDARY);
        searchKeysHint.setTag("main-search-keys-hint");
        // Centred under the search row (which now ends before the side keys).
        searchKeysHint.setGravity(Gravity.CENTER_HORIZONTAL);
        searchKeysHint.setSingleLine(true);
        searchKeysHint.setEllipsize(android.text.TextUtils.TruncateAt.END);
        headerLower.addView(searchKeysHint, lp(-1, -2, 4));

        View divider = new View(this);
        divider.setBackgroundColor(MainHeaderStyle.DIVIDER);
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, PodUi.dp(this, 1));
        dividerParams.setMarginStart(PodUi.dp(this, pageInset + 14));
        dividerParams.setMarginEnd(PodUi.dp(this, pageInset + 14));
        keysSideColumn.addView(divider, dividerParams);
        headerDivider = divider;
        headerDividerInset = pageInset + 14;

        // Each section supplies its own 8–9 dp top inset below this divider.
        View headerSeparation = new View(this);
        headerSeparation.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        keysSideColumn.addView(headerSeparation, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, PodUi.dp(this, 3)));

        FrameLayout body = new FrameLayout(this);
        // The side keys sit at the far right, beside the cards or results (and their rail);
        // And beside the Shizuku / Root, service and search rows above them.
        keysSideColumn.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        searchKeys = new DrawerLetterRail(this, this::onSearchKey, true);
        // No top padding, so the keys start level with the top of the Shizuku / Root buttons.
        searchKeys.setPadding(0, 0, 0, PodUi.dp(this, 12));
        LinearLayout.LayoutParams keysParams = new LinearLayout.LayoutParams(
                PodUi.dp(this, SEARCH_KEYS_WIDTH_DP), ViewGroup.LayoutParams.MATCH_PARENT);
        keysParams.setMarginEnd(PodUi.dp(this, SEARCH_KEYS_END_DP));
        bodyRow.addView(searchKeys, keysParams);
        // The search keypad sits over the bottom of the cards / results; beside it (landscape, widescreen)
        // they and their scroll bar run down to its bottom edge and fade out along its top and sides (KeypadStage).
        keypadStage = new KeypadStage(this, bodyRow);
        page.addView(keypadStage, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        bodyRowView = keypadStage;  // setup mode hides the cards, results and keypad together
        // Centred (both ways) in the area the cards use, shown only in setup mode.
        // One centred block: PRIVILEGE MODE + the Shizuku / Root buttons (moved here) + this note (no hint).
        setupBlock = new LinearLayout(this);
        setupBlock.setOrientation(LinearLayout.VERTICAL);
        setupBlock.setGravity(Gravity.CENTER);
        setupBlock.setPadding(PodUi.dp(this, pageInset + 24), PodUi.dp(this, 8), PodUi.dp(this, pageInset + 24),
                PodUi.dp(this, 12));
        setupBlock.setVisibility(View.GONE);
        // As wide as the guide, so the Shizuku / Root cards line up with it; the note keeps its own narrower column.
        setupColumn = new SetupColumn(this, PodUi.dp(this, SETUP_GUIDE_MAX_DP));
        setupColumn.setGravity(Gravity.CENTER_HORIZONTAL);
        setupBlock.addView(setupColumn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        setupNote = PodUi.readingText(this, PrivilegedSetupGate.MAIN_NOTE, 15, PodUi.SECONDARY);
        setupNote.setTag("main-setup-note");
        setupNote.setGravity(Gravity.CENTER);
        setupNote.setVisibility(View.GONE);
        SetupColumn setupNoteColumn = new SetupColumn(this, PodUi.dp(this, SETUP_BLOCK_MAX_DP));
        setupNoteColumn.addView(setupNote, lp(-1, -2, 10));
        setupColumn.addView(setupNoteColumn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        // The short hint line that sat under this note is removed.
        // The Shizuku setup guide (install, pair, start) under the note while Shizuku is selected.
        if (!(this instanceof PodAccessActivity)) {
            // A compact unboxed cyan link in the fixed brand bar, just before the overflow dots.
            leavePairing = PodUi.button(this, "‹ Back to main menu", false);
            leavePairing.setContentDescription("Back to main menu");
            leavePairing.setBackground(null);
            leavePairing.setStateListAnimator(null);
            leavePairing.setDefaultFocusHighlightEnabled(false);
            leavePairing.setMinWidth(PodUi.dp(this, 48));
            leavePairing.setMinimumWidth(PodUi.dp(this, 48));
            leavePairing.setMinHeight(PodUi.dp(this, 48));
            leavePairing.setMinimumHeight(PodUi.dp(this, 48));
            leavePairing.setSingleLine(true);
            leavePairing.setGravity(Gravity.CENTER);
            leavePairing.setPadding(PodUi.dp(this, 5), 0, PodUi.dp(this, 5), 0);  // a padded touch area
            leavePairing.setTextColor(PodUi.iconFeedbackTint(PodUi.CYAN));
            leavePairing.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
            PodUi.linkHover(leavePairing);
            leavePairing.setVisibility(View.GONE);
            leavePairing.setOnClickListener(v -> closePairingFromRoot());
            LinearLayout.LayoutParams backParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, PodUi.dp(this, 48));
            backParams.gravity = Gravity.CENTER_VERTICAL;
            backParams.setMarginStart(PodUi.dp(this, 4));
            backParams.setMarginEnd(PodUi.dp(this, 8));  // the gap to the overflow dots; none while GONE
            brand.addView(leavePairing, brand.indexOfChild(overflowView), backParams);
            leavePairing.setTag("main-back-to-menu");
            shizukuGuide = new ShizukuSetupGuide(this, new ShizukuSetupGuide.Host() {
                @Override public void openShizukuControls() { showShizukuControls(); }
                @Override public boolean shizukuInstalled() { return isPackageInstalled("moe.shizuku.privileged.api"); }
                @Override public boolean shizukuRunning() { return isShizukuRunning(); }
                @Override public ShizukuBuildChooser newBuildChooser() {
                    return new ShizukuBuildChooser(MainActivity.this, buildChooserHost());
                }
                @Override public void openPage(String url) { openWebPage(url); }
                // A rooted Pod offers Start with root first; Sui needs only Toolkit's permission.
                @Override public boolean podRooted() { return PrivilegeBridge.suPresent(); }
                @Override public boolean suiFound() { return PrivilegeBridge.suiInterface(); }
                @Override public void startWithRoot(java.util.function.Consumer<String> reply) {
                    ShizukuRootStart.start(MainActivity.this, privilege, reply);
                }
                @Override public void allowSui() { choosePrivilege(AppPreferences.PrivilegeMode.SHIZUKU); }
                @Override public void useShizukuApp() { ShizukuSource.choose(MainActivity.this, true); }
                @Override public ShizukuStartSupport startSupport() { return ShizukuStartSupport.of(MainActivity.this); }
            });
            shizukuGuide.setPairingFromRoot(pairingFromRoot);
            shizukuGuide.setVisibility(View.GONE);
        }
        // The setup area scrolls (the guide is taller than a short window); short content stays centred.
        setupBlock.removeView(setupColumn);
        setupScroll = new ToolkitScrollView(this);
        setupScroll.setTag("main-setup-scroll");
        setupScroll.setFillViewport(true);
        setupScroll.setPalette(PodUi.BG, PodUi.BORDER, PodUi.BLUE);
        setupScroll.setVerticalScrollBarEnabled(true);
        setupScroll.setScrollbarFadingEnabled(false);
        setupScroll.setAdaptiveRailGutter(true);  // the rail gets its gutter only when the guide overflows
        // The side gaps move inside the scroll so its bar sits at the window edge, as on the other pages.
        int setupSide = setupBlock.getPaddingLeft();
        int setupTop = setupBlock.getPaddingTop();
        setupBlock.setPadding(0, 0, 0, setupBlock.getPaddingBottom());  // the top gap moves into the scroll
        LinearLayout setupCentre = new LinearLayout(this);
        setupCentre.setOrientation(LinearLayout.VERTICAL);
        setupCentre.setGravity(Gravity.CENTER);
        setupCentre.setPadding(setupSide, setupTop, setupSide, 0);
        setupCentre.addView(setupColumn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        if (shizukuGuide != null) {
            SetupColumn guideColumn = new SetupColumn(this, PodUi.dp(this, SETUP_GUIDE_MAX_DP));
            guideColumn.addView(shizukuGuide, new LinearLayout.LayoutParams(-1, -2));
            setupCentre.addView(guideColumn, lp(-1, -2, 20));
        }
        setupScroll.addView(setupCentre, new android.widget.ScrollView.LayoutParams(-1, -2));
        rememberSetupScroll(setupScroll);
        setupBlock.addView(setupScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        page.addView(setupBlock, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        // The drawer's built-in keypad, under the cards/results; hidden until asked for.
        searchKeypad = new DrawerKeypad(this, settingsSearch, this::hideSearchKeypad,
                type -> HapticEngine.perform(this, type),
                DrawerPrefs.searchKeyboard(this) == DrawerPrefs.KEYBOARD_COMPACT);
        searchKeypad.setVisibility(View.GONE);
        keypadStage.setKeypad(searchKeypad);
        dismissKeypadOnOutsideTap(searchKeypad, settingsSearchRow, searchKeys);

        int contentLeft = portrait ? 22 : wide ? 46 : 38;
        mainScroll = new ScrollView(this) {
            private final ScrollSlackFit slackFit = new ScrollSlackFit();
            private boolean railRoom;
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                // The right side matches the left while the cards fit; room for the rail is
                // added only when they scroll (they can only grow taller at the narrower width).
                setRailRoom(false);
                // A barely-overflowing page tightens its gaps instead of showing a scroll rail.
                slackFit.measure(this, () -> super.onMeasure(widthSpec, heightSpec));
                if (getChildCount() > 0 && getChildAt(0).getMeasuredHeight()
                        > getMeasuredHeight() - getPaddingTop() - getPaddingBottom()) {
                    setRailRoom(true);
                    slackFit.measure(this, () -> super.onMeasure(widthSpec, heightSpec));
                }
            }
            private void setRailRoom(boolean room) {
                railRoom = room;
                // Beside the side keys the tiles stop a short gap before them (or the rail).
                int right = PodUi.dp(getContext(), searchKeysShown() ? keysCardsPaddingDp(room)
                        : room ? ScrollRailMetrics.PAGE_GUTTER : contentLeft);
                if (getPaddingRight() != right)
                    setPadding(getPaddingLeft(), getPaddingTop(), right, getPaddingBottom());
            }
            @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
                super.onLayout(changed, l, t, r, b);
                matchHeaderDivider(railRoom);
            }
            // With the keypad up the cards fade out at the bottom only, as in the drawer.
            @Override protected float getTopFadingEdgeStrength() { return 0f; }
        };
        ScrollView scroll = mainScroll;
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);

        LinearLayout content = new LinearLayout(this);
        content.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        content.setOrientation(LinearLayout.VERTICAL);
        int contentRight = 0; // The scroll view's right padding holds the gap (and rail room).
        content.setPadding(PodUi.dp(this, contentLeft), 0, PodUi.dp(this, contentRight), 0);
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (!(this instanceof PodAccessActivity)) {
            ShizukuKeyCard previous = keyCard;
            keyCard = new ShizukuKeyCard(this, keyCardHost(), mainControlTitleSize(), mainBodySize());
            keyCard.adopt(previous);
            keyCard.setVisibility(View.GONE);
            LinearLayout.LayoutParams keyParams = wrapCardParams(4);
            keyParams.setMarginStart(PodUi.dp(this, CARD_INSET_DP));
            keyParams.setMarginEnd(PodUi.dp(this, CARD_INSET_DP));
            keyParams.bottomMargin = PodUi.dp(this, 8);
            content.addView(keyCard, keyParams);
        }
        body.addView(scroll,new FrameLayout.LayoutParams(-1,-1));

        scrollRail = new ScrollRailView(scroll);
        FrameLayout.LayoutParams railParams = new FrameLayout.LayoutParams(
                PodUi.dp(this, ScrollRailMetrics.PAGE_RAIL), ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.END | Gravity.CENTER_VERTICAL);
        railParams.topMargin = PodUi.dp(this, 8);
        railParams.bottomMargin = PodUi.dp(this, 8);
        railParams.rightMargin = PodUi.dp(this, ScrollRailMetrics.PAGE_OUTER);
        body.addView(scrollRail, railParams);
        // Search results take the cards' place; the cards come back when the box is cleared.
        searchResults = new ToolkitScrollView(this);
        searchResults.setTag("main-search-results");
        // The main page keeps its own scroll bar geometry (cards and results alike) until its wider side
        // gaps are decided; 0 leaves this list out of the side gap rule.
        searchResults.setSideGap(0);
        // Results line up with the search box's edges; a scrolling list widens the right side
        // only as far as the rail needs.
        searchEdgeDp = pageInset + 4;
        int searchEdge = PodUi.dp(this, searchEdgeDp);
        searchResults.setAdaptiveRailPadding(searchKeysShown() ? PodUi.dp(this, SEARCH_KEYS_GAP_DP) : searchEdge);
        searchResults.setHorizontalScrollBarEnabled(false);
        searchList = new LinearLayout(this);
        searchList.setOrientation(LinearLayout.VERTICAL);
        searchList.setTag("main-search-list");
        searchList.setPadding(searchEdge, 0, 0, PodUi.dp(this, 12));
        searchResults.addView(searchList, new FrameLayout.LayoutParams(-1, -2));
        searchResults.setVisibility(View.GONE);
        body.addView(searchResults, new FrameLayout.LayoutParams(-1, -1));
        keypadStage.addScroll(mainScroll, content);
        keypadStage.addScroll(searchResults, searchList);
        if (!searchQuery.isEmpty()) showSearch(searchQuery);
        applySearchKeyboard();
        if (searchKeypadWanted) showSearchKeypad();
        scroll.setOnScrollChangeListener((view, x, y, oldX, oldY) -> scrollRail.refresh());
        content.addOnLayoutChangeListener((view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> scrollRail.refresh());
        scroll.post(scrollRail::refresh);

        TextView automations = PodUi.textLink(this, "Open Automations", "Open Automations");
        automations.setOnClickListener(v ->
                startActivity(new Intent(this, PerAppAutomationsActivity.class)));
        LinearLayout podCard = buildCard("POD EXPERIENCE",
                wide ? "Widgets and window controls" : "Widgets, window controls and buttons",
                automations, wide ? 0 : portrait ? 4 : 7);

        widgetDeckSetting = new SettingToggleRow(
                "Widget Deck", "Show widgets on the Pod screen.", ActionGlyphView.WIDGETS);
        View.OnClickListener toggleWidgetDeck = v -> {
            boolean enabled = !AppPreferences.isWidgetDeckEnabled(this);
            AppPreferences.setWidgetDeckEnabled(this, enabled);
            privilege.setPodWidgetDeckEnabled(enabled);
            ControlOverlayService.refreshWidgetDeckPolicy(this);
            if (!enabled) {
                privilege.hidePodWidgetDeck();
                PodWidgetDeckActivity.closeIfVisible();
            }
            refresh();
            Toast.makeText(this, enabled
                    ? "Widget Deck enabled"
                    : "Widget Deck disabled · shortcut blocked",
                    Toast.LENGTH_SHORT).show();
        };
        widgetDeckSetting.setOnClickListener(toggleWidgetDeck);
        widgetDeckSetting.setToggleAction(toggleWidgetDeck);
        // Scoped wrapping/padding: no changes to the other main-page toggle rows.
        // Portrait uses the compact 64-unit rows so the page scrolls less.
        int deckPadding = renderedWindowClass == PodUi.WindowClass.LANDSCAPE ? 4 : portrait ? 8 : 12;
        widgetDeckSetting.setPadding(PodUi.dp(this,12),PodUi.dp(this,deckPadding),PodUi.dp(this,12),PodUi.dp(this,deckPadding));
        widgetDeckSetting.detail.setLayoutParams(detailParams());
        widgetDeckSetting.detail.setSingleLine(false);
        ActionTile customizeWidgets = new ActionTile("Customize Widget Deck",
                "Arrange pages, choose widgets and set your preferred widget.",ActionGlyphView.CUSTOMIZE);
        customizeWidgets.setOnClickListener(v ->
                startActivity(new Intent(this, WidgetDeckSettingsActivity.class)));
        customizeWidgets.setPadding(PodUi.dp(this,12),PodUi.dp(this,deckPadding),PodUi.dp(this,12),PodUi.dp(this,deckPadding));
        customizeWidgets.title.setLayoutParams(titleParams());
        customizeWidgets.title.setSingleLine(false);
        customizeWidgets.detail.setLayoutParams(detailParams());
        customizeWidgets.detail.setSingleLine(false);
        // WIDE stacks every control full-width on a shared 78dp minimum so both sections align row-for-row.
        boolean stackControls = portrait || wide;
        if (wide) {
            widgetDeckSetting.setMinimumHeight(PodUi.dp(this, WIDE_ROW));
            customizeWidgets.setMinimumHeight(PodUi.dp(this, WIDE_ROW));
        }
        WidgetDeckControlPair deckPair = new WidgetDeckControlPair(this,widgetDeckSetting,customizeWidgets,stackControls,
                wide ? WIDE_ROW : portrait ? PORTRAIT_ROW : LANDSCAPE_ROW);
        deckPair.setIndependentHeights(portrait);
        podCard.addView(deckPair,lp(-1,-2,8));

        ActionTile displayMode = new ActionTile(
                "Window controls", "Display and window modes", ActionGlyphView.WINDOW);
        displayMode.setOnClickListener(v -> openDisplayModeMenu());
        ActionTile buttonRemapping = new ActionTile(
                ButtonRemappingActivity.TITLE, ButtonRemappingActivity.DESCRIPTION,
                ActionGlyphView.REMAP);
        buttonRemapping.setTag("main-button-remapping");
        buttonRemapping.setOnClickListener(v ->
                startActivity(new Intent(this, ButtonRemappingActivity.class)));
        LinearLayout podControlActions = new LinearLayout(this);
        podControlActions.setOrientation(stackControls
                ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        podControlActions.setGravity(Gravity.CENTER);
        int stackedTileHeight = wide ? WIDE_ROW : PORTRAIT_ROW;
        LinearLayout.LayoutParams windowControlParams = stackControls
                ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        PodUi.dp(this, stackedTileHeight))
                : new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        if (!stackControls) windowControlParams.setMarginEnd(PodUi.dp(this, 4));
        podControlActions.addView(displayMode, windowControlParams);
        if (!wide) {
            LinearLayout.LayoutParams remapParams = portrait
                    ? lp(-1, PORTRAIT_ROW, 8)
                    : new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            if (!portrait) remapParams.setMarginStart(PodUi.dp(this, 4));
            podControlActions.addView(buttonRemapping, remapParams);
        }
        podCard.addView(podControlActions, lp(-1,
                wide ? WIDE_ROW : portrait ? PORTRAIT_ROW * 2 + 8 : LANDSCAPE_ROW, 8));

        LinearLayout behaviorCard = buildCard(wide ? "STARTUP & SHORTCUTS" : "STARTUP & BACKGROUND",
                wide ? "Startup, app access and button shortcuts" : "Startup, battery and app access",
                null, 0);

        bootSetting = new SettingToggleRow(
                "Start on boot", BOOT_SUBTITLE, ActionGlyphView.POWER);
        bootSetting.setOnClickListener(v -> {
            boolean enabled = !AppPreferences.isStartOnBootEnabled(this);
            AppPreferences.setStartOnBootEnabled(this, enabled);
            refresh();
            Toast.makeText(this, enabled
                    ? "Start on boot enabled"
                    : "Start on boot disabled", Toast.LENGTH_SHORT).show();
        });
        bootSetting.detail.setSingleLine(false);
        // Narrow portrait cards need a third line now that every tile has an icon, and a fourth
        // beside the side keys.
        bootSetting.detail.setMaxLines(4);
        bootSetting.detail.setLayoutParams(detailParams());
        batterySetting = new BatteryStatusRow();
        batterySetting.setOnClickListener(v -> startActivity(
                new Intent(this, BatteryBackgroundActivity.class)));
        int bootRowHeight = wide ? WIDE_ROW : portrait ? PORTRAIT_ROW : LANDSCAPE_ROW;
        if (wide) batterySetting.setMinimumHeight(PodUi.dp(this, WIDE_ROW));

        // One bordered card holds both rows, so the rows draw only their own hover and focus.
        LinearLayout bootCard = new LinearLayout(this);
        bootCard.setOrientation(LinearLayout.VERTICAL);
        bootCard.setBackground(PodUi.pageCard(17, this));
        bootSetting.setBackground(GlassSurface.optionRow(this, 12, false));
        bootSetting.setDefaultFocusHighlightEnabled(false);
        bootMinimum = PodUi.dp(this, bootRowHeight);
        bootSetting.setMinimumHeight(bootMinimum);
        LinearLayout.LayoutParams bootParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        bootParams.setMargins(PodUi.dp(this, 4), PodUi.dp(this, 4), PodUi.dp(this, 4), 0);
        bootCard.addView(bootSetting, bootParams);
        View cardDivider = new View(this);
        cardDivider.setBackgroundColor(PodUi.BORDER);
        cardDivider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams dividerLine = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, PodUi.dp(this, 1));
        dividerLine.setMargins(PodUi.dp(this, 16), PodUi.dp(this, 2), PodUi.dp(this, 16), PodUi.dp(this, 2));
        bootCard.addView(cardDivider, dividerLine);
        podStartupAllow = PodUi.textLink(this, "Allow display over other apps",
                "Allow display over other apps for Pod widget startup");
        podStartupAllow.setTag("pod-startup-allow");
        podStartupAllow.setVisibility(View.GONE);
        podStartupAllow.setCompoundDrawablesRelative(null, null, null, null);
        podStartupAllow.setOnClickListener(action -> {
            if (podStartupBusy || action != podStartupAllow) return;
            WidgetStartupControls.requestOverlay(this, action, checking -> {
                podStartupBusy = checking;
                refreshPodStartup();
            });
        });
        podStartupAllow.setGravity(Gravity.START | Gravity.TOP);
        podStartupAllow.setMinHeight(PodUi.dp(this, 48));
        podStartupAllow.setPadding(PodUi.dp(this, 8), 0, 0, 0);
        TextView tail = PodUi.text(this, "to open widgets at startup.", mainBodySize(), PodUi.SECONDARY);
        tail.setGravity(Gravity.START | Gravity.TOP);
        podStartupAccess = new LinearLayout(this) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int width = MeasureSpec.getSize(widthSpec);
                TextView link = (TextView) getChildAt(0);
                int needed = link.getPaddingStart() + tail.getPaddingStart()
                        + (int) Math.ceil(link.getPaint().measureText(link.getText().toString())
                        + tail.getPaint().measureText(tail.getText().toString()));
                boolean inline = needed <= width;
                setOrientation(inline ? HORIZONTAL : VERTICAL);
                link.setGravity(Gravity.START | (inline ? Gravity.TOP : Gravity.CENTER_VERTICAL));
                tail.setPadding(inline ? PodUi.dp(getContext(), 3) : link.getPaddingStart(), 0, 0, 0);
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        podStartupAccess.setGravity(Gravity.START | Gravity.TOP);
        podStartupAccess.addView(podStartupAllow, new LinearLayout.LayoutParams(-2, -2));
        podStartupAccess.addView(tail, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams podStartupParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        podStartupParams.setMargins(PodUi.dp(this, 4), 0, PodUi.dp(this, 4), PodUi.dp(this, 4));
        bootCard.addView(buildPodStartupRow(), podStartupParams);
        LinearLayout.LayoutParams accessParams = new LinearLayout.LayoutParams(-1, -2);
        accessParams.setMarginStart(PodUi.dp(this, 4 + 12 + 32 + 10) - podStartupAllow.getPaddingStart());
        accessParams.setMarginEnd(PodUi.dp(this, 16));
        accessParams.bottomMargin = PodUi.dp(this, 4);
        bootCard.addView(podStartupAccess, accessParams);

        LinearLayout endStack = new LinearLayout(this);
        endStack.setOrientation(LinearLayout.VERTICAL);
        endStack.addView(batterySetting, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        endStack.addView(buildRestrictedSettingsEntry(), lp(-1, -2, 8));
        MainStartupControlPair startupPair = new MainStartupControlPair(this, bootCard, endStack,
                stackControls, bootRowHeight);
        // The stacked rows size to their own content; side by side the two columns share a height.
        startupPair.setIndependentHeights(true);
        behaviorCard.addView(startupPair, lp(-1, -2, 8));

        if (wide) {
            behaviorCard.addView(buttonRemapping, lp(-1, WIDE_ROW, 8));
            LinearLayout columns = new LinearLayout(this);
            columns.setOrientation(LinearLayout.HORIZONTAL);
            columns.setGravity(Gravity.TOP);
            LinearLayout leftColumn = new LinearLayout(this);
            leftColumn.setOrientation(LinearLayout.VERTICAL);
            leftColumn.addView(podCard, wrapCardParams(0));
            LinearLayout.LayoutParams leftParams = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            leftParams.setMarginEnd(PodUi.dp(this, 6));
            columns.addView(leftColumn, leftParams);

            LinearLayout rightColumn = new LinearLayout(this);
            rightColumn.setOrientation(LinearLayout.VERTICAL);
            rightColumn.addView(behaviorCard, wrapCardParams(0));
            LinearLayout.LayoutParams rightParams = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            rightParams.setMarginStart(PodUi.dp(this, 6));
            columns.addView(rightColumn, rightParams);
            content.addView(columns, wrapCardParams(0));
        } else {
            content.addView(podCard, wrapCardParams(0));
            content.addView(behaviorCard, wrapCardParams(portrait ? 4 : 0));
        }
        return root;
    }

    private static final String BOOT_SUBTITLE = "Restore Toolkit controls after a restart.";

    /** Opens the widget startup choices: no icon, with its title under Start on boot's title. */
    private View buildPodStartupRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setTag("pod-startup-row");
        row.setClickable(true);
        row.setFocusable(true);
        row.setDefaultFocusHighlightEnabled(false);
        row.setBackground(GlassSurface.optionRow(this, 12, false));
        row.setMinimumHeight(PodUi.dp(this, 48));
        row.setGravity(Gravity.CENTER_VERTICAL);
        // The start inset of Start on boot's title: row padding, icon slot, then the icon-to-text gap.
        row.setPadding(PodUi.dp(this, 12 + 32 + 10), PodUi.dp(this, 6), PodUi.dp(this, 12), PodUi.dp(this, 6));
        row.setOnClickListener(v -> WidgetStartupControls.show(this, this::refresh));

        LinearLayout line = new LinearLayout(this);
        line.setDuplicateParentStateEnabled(true);
        line.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = PodUi.text(this, "Pod widget startup", mainControlTitleSize(), PodUi.TEXT);
        label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        line.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        podStartupMethod = PodUi.text(this, "", mainBodySize(), PodUi.CYAN);
        podStartupMethod.setTag("pod-startup-method");
        podStartupMethod.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        podStartupMethod.setMaxWidth(PodUi.dp(this, 160));
        LinearLayout.LayoutParams methodParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        methodParams.setMarginStart(PodUi.dp(this, 10));
        line.addView(podStartupMethod, methodParams);
        TextView chevron = PodUi.text(this, "›", 20, PodUi.CYAN);
        GlassSurface.followRow(chevron, GlassSurface.STARTUP_ARROW);
        chevron.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams chevronParams = new LinearLayout.LayoutParams(
                PodUi.dp(this, 18), ViewGroup.LayoutParams.WRAP_CONTENT);
        chevronParams.setMarginStart(PodUi.dp(this, 8));
        line.addView(chevron, chevronParams);
        row.addView(line, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Under the label, but spanning the whole row so it wraps at full width.
        podStartupHint = PodUi.text(this, "", mainBodySize(), PodUi.SECONDARY);
        podStartupHint.setTag("pod-startup-hint");
        podStartupHint.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        podStartupHint.setVisibility(View.GONE);
        row.addView(podStartupHint, detailParams());
        podStartupRow = row;
        podStartupWatch = new ShizukuBootWatch(row, this::refreshPodStartup);
        refreshPodStartup();
        return row;
    }

    /** Shows the current method and, only while there is one, the hint (amber when it needs attention). */
    private void refreshPodStartup() {
        if (podStartupRow == null) return;
        String method = WidgetStartupControls.methodLabel(this);
        boolean missing = WidgetStartupControls.needsOverlay(this);
        String hint = missing ? WidgetStartupControls.standardStatus(this, true) : WidgetStartupControls.hint(this);
        boolean hasHint = hint != null && !hint.isEmpty();
        podStartupMethod.setText(method);
        String detail = hasHint || missing ? hint : "Open widgets when the Pod starts without an external display.";
        podStartupHint.setText(detail);
        podStartupHint.setTextColor(hasHint && WidgetStartupControls.needsAttention(this)?PodUi.WARNING:PodUi.SECONDARY);
        podStartupHint.setVisibility(detail.isEmpty() ? View.GONE : View.VISIBLE);
        podStartupWatch.refreshed(WidgetStartupControls.followsManager(this));
        podStartupRow.setContentDescription("Pod widget startup, " + method + ". " + detail);
        bootSetting.setMinimumHeight(missing ? PodUi.dp(this, 48) : bootMinimum);
        // Keep the two 48 dp targets independent, with their text grouped at the shared edge.
        podStartupRow.setGravity(Gravity.START | (missing ? Gravity.BOTTOM : Gravity.CENTER_VERTICAL));
        podStartupRow.setPaddingRelative(podStartupRow.getPaddingStart(), PodUi.dp(this, 6),
                podStartupRow.getPaddingEnd(), PodUi.dp(this, missing ? 2 : 6));
        podStartupAccess.setVisibility(missing ? View.VISIBLE : View.GONE);
        boolean returnFocus = !missing && podStartupAllow.hasFocus();
        podStartupAllow.setVisibility(missing ? View.VISIBLE : View.GONE);
        podStartupAllow.setEnabled(!podStartupBusy);
        podStartupAllow.setText(podStartupBusy ? "Checking permission…" : "Allow display over other apps");
        if (returnFocus) podStartupRow.requestFocus();
    }

    /** One compact tile to the restricted-apps page, with its two guidance lines below it. */
    private View buildRestrictedSettingsEntry() {
        String description = "Turn accessibility services on or off for individual apps.\n"
                + "If Android blocks a service for an app installed from an APK, choose “Allow restricted settings” on that app’s card.";
        ActionTile tile = new ActionTile(RestrictedSettingsActivity.TITLE, description, ActionGlyphView.ACCESS);
        tile.setTag("restricted-settings-entry");
        tile.detail.setSingleLine(false);
        tile.detail.setMaxLines(Integer.MAX_VALUE);
        tile.detail.setEllipsize(null);
        tile.setMinimumHeight(PodUi.dp(this, LANDSCAPE_ROW));
        tile.setPadding(tile.getPaddingLeft(), PodUi.dp(this, 8), tile.getPaddingRight(), PodUi.dp(this, 8));
        tile.setOnClickListener(v -> PrivilegedSetupGate.open(this, RestrictedSettingsActivity.TITLE,
                RestrictedSettingsActivity.class));
        return tile;
    }

    /** Main-page row heights: widescreen stacks full-width rows, landscape pairs them. */
    private static final int WIDE_ROW = 72;
    private static final int LANDSCAPE_ROW = 56;
    /** Portrait stacks every row at one compact height; content can still make a row taller. */
    private static final int PORTRAIT_ROW = 64;

    private static PodUi.WindowClass classifyWindow(int width, int height) {
        float ratio = Math.max(1, width) / (float) Math.max(1, height);
        if (ratio < .90f) return PodUi.WindowClass.PORTRAIT;
        if (ratio > 1.50f) return PodUi.WindowClass.WIDE;
        return PodUi.WindowClass.LANDSCAPE;
    }

    private LinearLayout buildCard(String title, String subtitle, TextView action, int bottomPaddingDp) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        boolean compact = renderedWindowClass == PodUi.WindowClass.PORTRAIT;
        card.setPadding(PodUi.dp(this, 14), PodUi.dp(this, compact ? 8 : 9),
                PodUi.dp(this, 14), PodUi.dp(this, bottomPaddingDp));
        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.setGravity(Gravity.CENTER_VERTICAL);
        TextView heading = PodUi.text(this, title, mainSectionSize(), PodUi.SECONDARY);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        heading.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        heading.setMinHeight(PodUi.dp(this, 21));
        labels.addView(heading, lp(-1, -2, 0));
        if (subtitle != null) {
            TextView description = PodUi.text(this, subtitle, mainBodySize(), PodUi.SECONDARY);
            description.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            description.setMinHeight(PodUi.dp(this, 20));
            labels.addView(description, lp(-1, -2, 1));
        }
        int headerHeight = PodUi.dp(this, subtitle == null ? 24 : 48);
        if (action == null) {
            labels.setMinimumHeight(headerHeight);
            card.addView(labels, lp(-1, -2, 0));
        } else {
            action.setMinHeight(headerHeight);
            action.setPaddingRelative(action.getPaddingStart() + PodUi.dp(this, 8),
                    action.getPaddingTop(), action.getPaddingEnd(), action.getPaddingBottom());
            card.addView(new CardHeader(labels, action), lp(-1, -2, 0));
        }
        return card;
    }

    private final class CardHeader extends LinearLayout {
        private final LinearLayout labels;
        private final TextView action;

        CardHeader(LinearLayout labels, TextView action) {
            super(MainActivity.this);
            this.labels = labels;
            this.action = action;
            setBaselineAligned(false);
            addView(labels, lp(-1, -2, 0));
            addView(action, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            labels.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED);
            action.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED);
            boolean stack = MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED
                    && labels.getMeasuredWidth() + action.getMeasuredWidth()
                            > MeasureSpec.getSize(widthSpec);
            setOrientation(stack ? VERTICAL : HORIZONTAL);
            LayoutParams labelsParams = (LayoutParams) labels.getLayoutParams();
            labelsParams.width = stack ? LayoutParams.MATCH_PARENT : 0;
            labelsParams.weight = stack ? 0f : 1f;
            labelsParams.gravity = stack ? Gravity.START : Gravity.CENTER_VERTICAL;
            LayoutParams actionParams = (LayoutParams) action.getLayoutParams();
            actionParams.gravity = stack ? Gravity.END : Gravity.CENTER_VERTICAL;
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    /** Leading icon slot shared by every main-page tile, so titles start at one inset. */
    private LinearLayout.LayoutParams glyphParams() {
        return new LinearLayout.LayoutParams(PodUi.dp(this, 32), PodUi.dp(this, 32));
    }

    private LinearLayout.LayoutParams titleParams() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    /** The same small gap below every tile title. */
    private LinearLayout.LayoutParams detailParams() {
        LinearLayout.LayoutParams params = titleParams();
        params.topMargin = PodUi.dp(this, 2);
        return params;
    }

    private LinearLayout.LayoutParams wrapCardParams(int topDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = PodUi.dp(this, topDp);
        return params;
    }

    private float mainSectionSize() {
        return renderedWindowClass == PodUi.WindowClass.PORTRAIT ? 13.25f
                : renderedWindowClass == PodUi.WindowClass.WIDE ? 14.25f : 13.75f;
    }

    private float mainControlTitleSize() {
        return renderedWindowClass == PodUi.WindowClass.PORTRAIT ? 13.75f
                : renderedWindowClass == PodUi.WindowClass.WIDE ? 14.75f : 14.25f;
    }

    private float mainBodySize() {
        return renderedWindowClass == PodUi.WindowClass.PORTRAIT ? 11.5f
                : renderedWindowClass == PodUi.WindowClass.WIDE ? 12f : 11.75f;
    }

    /** A soft circle around an ImageView's icon (at the view's start) on hover, press or focus. */
    private static final class GlyphHalo extends android.graphics.drawable.Drawable {
        private final ImageView owner;
        private final int gap;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean hovered, pressed, focused;

        GlyphHalo(ImageView owner, int gap) {
            this.owner = owner;
            this.gap = gap;
        }

        @Override public boolean isStateful() { return true; }

        @Override protected boolean onStateChange(int[] state) {
            boolean h = false, p = false, f = false;
            for (int value : state) {
                if (value == android.R.attr.state_hovered) h = true;
                else if (value == android.R.attr.state_pressed) p = true;
                else if (value == android.R.attr.state_focused) f = true;
            }
            boolean changed = h != hovered || p != pressed || f != focused;
            hovered = h;
            pressed = p;
            focused = f;
            if (changed) invalidateSelf();
            return changed;
        }

        @Override public void draw(Canvas canvas) {
            if (!hovered && !pressed && !focused) return;
            android.graphics.Rect bounds = getBounds();
            int size = Math.min(bounds.width() - owner.getPaddingLeft() - owner.getPaddingRight(),
                    bounds.height() - owner.getPaddingTop() - owner.getPaddingBottom());
            if (size <= 0) return;
            fill.setColor(pressed ? PodUi.SOFT_PRESS_FILL : PodUi.HOVER_FILL);
            canvas.drawCircle(bounds.left + owner.getPaddingLeft() + size / 2f, bounds.exactCenterY(), size / 2f + gap, fill);
        }

        @Override public void setAlpha(int alpha) { fill.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { fill.setColorFilter(filter); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    private final class OverflowDotsView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        OverflowDotsView() {
            super(MainActivity.this);
            setClickable(true);
            setFocusable(true);
            setBackground(PodUi.softHover(MainActivity.this, 10, 4, 4));  // Hover around the dots too
            setDefaultFocusHighlightEnabled(false);
        }

        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float centerX = getWidth() / 2f;
            float centerY = getHeight() / 2f;
            float radius = PodUi.dp(MainActivity.this, 2.1f);
            float spacing = PodUi.dp(MainActivity.this, 6.2f);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(isHovered() || isFocused() || isPressed()
                    ? PodUi.TEXT : PodUi.SECONDARY);
            canvas.drawCircle(centerX, centerY - spacing, radius, paint);
            canvas.drawCircle(centerX, centerY, radius, paint);
            canvas.drawCircle(centerX, centerY + spacing, radius, paint);
        }
    }

    private void refreshUpdateHeader() {
        if (updateAction == null || updateStatusBadge == null) return;
        String state = UpdateActivity.headerState(this);
        boolean checking = UpdateActivity.STATE_CHECKING.equals(state);
        if (checking && (updateSpin == null || !updateSpin.isRunning())) {
            updateSpin = ObjectAnimator.ofFloat(updateAction, View.ROTATION, 0f, 360f);
            updateSpin.setDuration(900L);
            updateSpin.setRepeatCount(ObjectAnimator.INFINITE);
            updateSpin.setInterpolator(new LinearInterpolator());
            updateSpin.start();
        } else if (!checking && updateSpin != null) {
            updateSpin.cancel();
            updateAction.setRotation(0f);
            updateSpin = null;
        }

        String label;
        int color;
        switch (state) {
            case UpdateActivity.STATE_CHECKING:
                label = "CHECKING";
                color = PodUi.VIOLET;
                updateAction.setImageTintList(PodUi.iconFeedbackTint(PodUi.VIOLET));
                break;
            case UpdateActivity.STATE_UPDATE_AVAILABLE:
                label = "NEW";
                color = PodUi.WARNING;
                updateAction.setImageTintList(PodUi.iconFeedbackTint(PodUi.WARNING));
                break;
            case UpdateActivity.STATE_CHECK_FAILED:
                label = "CHECK FAILED";
                color = PodUi.WARNING;
                updateAction.setImageTintList(PodUi.iconFeedbackTint(PodUi.WARNING));
                break;
            default:
                updateAction.setImageTintList(PodUi.iconFeedbackTint(PodUi.CYAN));
                updateStatusBadge.setVisibility(View.GONE);
                return;
        }
        updateStatusBadge.setText(label);
        updateStatusBadge.setTextColor(color);
        updateStatusBadge.setBackground(PodUi.roundRect(PodUi.SURFACE, color, 9, this));
        updateStatusBadge.setVisibility(View.VISIBLE);
    }

    private final class SettingToggleRow extends LinearLayout {
        private final TextView heading;
        private final TextView detail;
        private final ToggleIndicator indicator;

        SettingToggleRow(String title, String subtitle, int icon) {
            super(MainActivity.this);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(PodUi.dp(MainActivity.this, 12), 0,
                    PodUi.dp(MainActivity.this, 12), 0);
            setClickable(true);
            setFocusable(true);
            setBackground(PodUi.interactivePageCard(17, MainActivity.this));
            addView(new ActionGlyphView(icon), glyphParams());
            LinearLayout copy = new LinearLayout(MainActivity.this);
            copy.setOrientation(VERTICAL);
            copy.setGravity(Gravity.CENTER_VERTICAL);
            copy.setPadding(PodUi.dp(MainActivity.this, 10), 0, 0, 0);
            heading = PodUi.text(MainActivity.this, title,
                    mainControlTitleSize(), PodUi.TEXT);
            heading.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            copy.addView(heading, titleParams());
            detail = PodUi.text(MainActivity.this, subtitle, mainBodySize(),
                    PodUi.SECONDARY);
            detail.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            copy.addView(detail, detailParams());
            // Wrap the text (centred by the row's gravity): LinearLayout leaves a full-height
            // child out of its own natural height, so a third line used to be cut off.
            addView(copy, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            indicator = new ToggleIndicator();
            addView(indicator, new LinearLayout.LayoutParams(
                    PodUi.dp(MainActivity.this, 50), PodUi.dp(MainActivity.this, 30)));
            setContentDescription(title + ", " + subtitle);
            // A click on the card only flips the switch, so the card doesn't light up; pointing anywhere
            // on it shows the switch's halo.
            PodUi.toggleRow(this, indicator);
        }

        void setToggleAction(View.OnClickListener action) {
            indicator.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            indicator.setFocusable(true);
            indicator.setOnClickListener(action);
            indicator.setContentDescription("Enable or disable Widget Deck");
            indicator.setLayoutParams(new LinearLayout.LayoutParams(
                    PodUi.dp(MainActivity.this, 50), PodUi.dp(MainActivity.this, 48)));
        }

        void setChecked(boolean checked, String subtitle) {
            indicator.setChecked(checked);
            if (android.os.Build.VERSION.SDK_INT >= 30)
                indicator.setStateDescription(checked ? "On" : "Off");
            android.text.SpannableString styled = new android.text.SpannableString(subtitle);
            int hint = subtitle.indexOf("Use the switch");
            if (hint >= 0) styled.setSpan(new android.text.style.ForegroundColorSpan(0xFF929AA5),
                    hint, subtitle.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            detail.setText(styled);
            setContentDescription(heading.getText() + ", " + subtitle + ", " + (checked ? "on" : "off"));
        }
    }

    private final class ToggleIndicator extends View implements PodUi.HaloSwitch {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean checked;

        ToggleIndicator() {
            super(MainActivity.this);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setChecked(boolean value) {
            checked = value;
            invalidate();
        }

        // The switch halo on hover or focus, as on every other switch.
        @Override public void onHoverChanged(boolean hovered) {
            super.onHoverChanged(hovered);
            invalidate();
        }

        @Override protected void onFocusChanged(boolean focused, int direction, android.graphics.Rect previous) {
            super.onFocusChanged(focused, direction, previous);
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float inset = PodUi.dp(MainActivity.this, 1);
            float trackHeight = Math.min(getHeight(), PodUi.dp(MainActivity.this, 30));
            float top = (getHeight() - trackHeight) / 2f;
            // Same on/off colors as PodUi.switchColors, so main-page toggles match other pages.
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(checked ? PodUi.BLUE : PodUi.SWITCH_OFF_TRACK);
            canvas.drawRoundRect(inset, top + inset, getWidth() - inset, top + trackHeight - inset,
                    getHeight() / 2f, getHeight() / 2f, paint);
            float radius = trackHeight * .32f;
            float x = checked ? getWidth() - trackHeight / 2f : trackHeight / 2f;
            if (isEnabled() && (isHovered() || isFocused())) {
                float halo = Math.min(radius + PodUi.dp(MainActivity.this, PodUi.SWITCH_HALO_DP),
                        Math.min(Math.min(x, getWidth() - x), getHeight() / 2f));
                PodUi.drawSwitchHalo(canvas, paint, x, getHeight() / 2f, halo);
            }
            paint.setColor(checked ? PodUi.TEXT : PodUi.SWITCH_OFF_THUMB);
            canvas.drawCircle(x, getHeight() / 2f, radius, paint);
        }
    }

    /**
     * Main-page card with a title, a short description and two status lines. The statuses sit in
     * a column beside the text when the card has room, and move below it on narrow cards so the
     * title keeps its width. The chevron always stays at the row's end.
     */
    private abstract class StatusCardRow extends LinearLayout {
        final TextView firstStatus;
        final TextView secondStatus;
        private final LinearLayout body;
        private final LinearLayout copy;
        private final LinearLayout statuses;
        private final View divider;
        private final TextView chevron;
        private final ActionGlyphView glyph;
        private final int sideWidthDp;
        private Boolean stacked;
        private boolean inlineStatuses;

        StatusCardRow(String titleText, String detailText, int sideWidthDp,
                      boolean singleLineStatus, int icon) {
            super(MainActivity.this);
            this.sideWidthDp = sideWidthDp;
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(PodUi.dp(MainActivity.this, 12), PodUi.dp(MainActivity.this, 8),
                    PodUi.dp(MainActivity.this, 12), PodUi.dp(MainActivity.this, 8));
            setMinimumHeight(PodUi.dp(MainActivity.this, 76));
            setClickable(true);
            setFocusable(true);
            setBackground(PodUi.interactivePageCard(17, MainActivity.this));

            copy = new LinearLayout(MainActivity.this);
            copy.setOrientation(VERTICAL);
            copy.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = PodUi.text(MainActivity.this, titleText,
                    mainControlTitleSize(), PodUi.TEXT);
            title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            title.setMaxLines(2);
            title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            copy.addView(title, new LinearLayout.LayoutParams(-1, -2));
            TextView detail = PodUi.text(MainActivity.this, detailText, mainBodySize(),
                    PodUi.SECONDARY);
            detail.setMaxLines(2);
            detail.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            copy.addView(detail, detailParams());
            divider = new View(MainActivity.this);
            divider.setBackgroundColor(PodUi.BORDER);

            statuses = new LinearLayout(MainActivity.this);
            statuses.setOrientation(VERTICAL);
            statuses.setGravity(Gravity.CENTER_VERTICAL);
            firstStatus = statusText(singleLineStatus);
            secondStatus = statusText(singleLineStatus);
            statuses.addView(firstStatus, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout.LayoutParams secondParams = new LinearLayout.LayoutParams(-1, -2);
            secondParams.topMargin = PodUi.dp(MainActivity.this, 3);
            statuses.addView(secondStatus, secondParams);
            chevron = PodUi.text(MainActivity.this, "›", 22, PodUi.SECONDARY);
            GlassSurface.followRow(chevron, GlassSurface.ROW_ARROW);
            chevron.setGravity(Gravity.CENTER);

            body = new LinearLayout(MainActivity.this);
            body.setGravity(Gravity.CENTER_VERTICAL);
            body.addView(copy, new LinearLayout.LayoutParams(0, -2, 1f));
            body.addView(divider, new LinearLayout.LayoutParams(1, 1));
            body.addView(statuses, new LinearLayout.LayoutParams(-1, -2));
            glyph = new ActionGlyphView(icon);
            addView(glyph, glyphParams());
            LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(0, -2, 1f);
            bodyParams.setMarginStart(PodUi.dp(MainActivity.this, 10));
            addView(body, bodyParams);
            LinearLayout.LayoutParams chevronParams = new LinearLayout.LayoutParams(
                    PodUi.dp(MainActivity.this, 16), PodUi.dp(MainActivity.this, 42));
            chevronParams.setMarginStart(PodUi.dp(MainActivity.this, 12));
            addView(chevron, chevronParams);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            if (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED) {
                boolean narrow = MeasureSpec.getSize(widthSpec)
                        < PodUi.dp(MainActivity.this, 420);
                int bodyWidth = MeasureSpec.getSize(widthSpec) - getPaddingLeft()
                        - getPaddingRight() - PodUi.dp(MainActivity.this, 28 + 42);
                float statusWidth = android.text.Layout.getDesiredWidth(firstStatus.getText(), firstStatus.getPaint())
                        + android.text.Layout.getDesiredWidth(secondStatus.getText(), secondStatus.getPaint())
                        + PodUi.dp(MainActivity.this, 16);
                boolean inline = narrow && statusWidth <= bodyWidth;
                if (stacked == null || stacked != narrow || inlineStatuses != inline)
                    arrange(narrow, inline);
            }
            super.onMeasure(widthSpec, heightSpec);
        }

        /** Re-arranges existing children only when the width crosses the threshold. */
        private void arrange(boolean stack, boolean inline) {
            stacked = stack;
            inlineStatuses = inline;
            int gravity = stack ? Gravity.START : Gravity.END;
            firstStatus.setGravity(gravity | Gravity.CENTER_VERTICAL);
            secondStatus.setGravity(gravity | Gravity.CENTER_VERTICAL);
            body.setOrientation(stack ? VERTICAL : HORIZONTAL);
            statuses.setOrientation(inline ? HORIZONTAL : VERTICAL);
            firstStatus.setLayoutParams(new LinearLayout.LayoutParams(inline ? -2 : -1, -2));
            LinearLayout.LayoutParams secondParams = new LinearLayout.LayoutParams(inline ? -2 : -1, -2);
            if (inline) secondParams.setMarginStart(PodUi.dp(MainActivity.this, 12));
            else secondParams.topMargin = PodUi.dp(MainActivity.this, 3);
            secondStatus.setLayoutParams(secondParams);
            LinearLayout.LayoutParams copyParams = stack
                    ? new LinearLayout.LayoutParams(-1, -2)
                    : new LinearLayout.LayoutParams(0, -2, 1f);
            copy.setLayoutParams(copyParams);
            LinearLayout.LayoutParams dividerParams;
            LinearLayout.LayoutParams statusParams;
            if (stack) {
                dividerParams = new LinearLayout.LayoutParams(-1, PodUi.dp(MainActivity.this, 1));
                dividerParams.topMargin = PodUi.dp(MainActivity.this, 4);
                dividerParams.bottomMargin = PodUi.dp(MainActivity.this, 4);
                statusParams = new LinearLayout.LayoutParams(-1, -2);
            } else {
                dividerParams = new LinearLayout.LayoutParams(
                        PodUi.dp(MainActivity.this, 1), PodUi.dp(MainActivity.this, 42));
                dividerParams.setMarginStart(PodUi.dp(MainActivity.this, 8));
                dividerParams.setMarginEnd(PodUi.dp(MainActivity.this, 10));
                statusParams = new LinearLayout.LayoutParams(
                        PodUi.dp(MainActivity.this, sideWidthDp), -2);
            }
            divider.setLayoutParams(dividerParams);
            statuses.setLayoutParams(statusParams);
            LinearLayout.LayoutParams chevronParams =
                    (LinearLayout.LayoutParams) chevron.getLayoutParams();
            chevronParams.gravity = stack ? Gravity.TOP : Gravity.CENTER_VERTICAL;
            chevron.setLayoutParams(chevronParams);
            // Stacked cards keep the icon beside the title, not centred on the status lines.
            LinearLayout.LayoutParams glyphParams = (LinearLayout.LayoutParams) glyph.getLayoutParams();
            glyphParams.gravity = stack ? Gravity.TOP : Gravity.CENTER_VERTICAL;
            glyph.setLayoutParams(glyphParams);
        }

        private TextView statusText(boolean singleLine) {
            TextView text = PodUi.text(MainActivity.this, "", 11.5f, PodUi.SECONDARY);
            if (singleLine) {
                text.setSingleLine(true);
                text.setEllipsize(android.text.TextUtils.TruncateAt.END);
            } else {
                text.setMaxLines(2);
            }
            text.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            return text;
        }

        void bindStatus(TextView target, String label, String value, int color) {
            SpannableString line = new SpannableString(label + value);
            int start = label.length();
            line.setSpan(new ForegroundColorSpan(color), start, line.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            line.setSpan(new StyleSpan(Typeface.BOLD), start, line.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            target.setText(line);
        }
    }

    /** Keeps portrait service controls together when their actual labels fit. */
    private final class ServiceControlPair extends LinearLayout {
        private final boolean portrait;

        ServiceControlPair(boolean portrait) {
            super(MainActivity.this);
            this.portrait = portrait;
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            if (portrait && getChildCount() == 2
                    && MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED) {
                int available = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
                View status = getChildAt(1);
                int margin = PodUi.dp(getContext(), 4);
                int buttonMin = Math.max(PodUi.dp(getContext(), 140),
                        textWidth(serviceButton) + serviceButton.getPaddingLeft()
                                + serviceButton.getPaddingRight() + PodUi.dp(getContext(), 12));
                // Both status lines shrink to fit, so measure them at their smallest sizes.
                statusGestures.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED);
                int linkWidth = statusGestures.getMeasuredWidth();
                int statusMin = Math.max(Math.max(minTextWidth(modeStatusValue), minTextWidth(modeStatusDetail)),
                        PodUi.dp(getContext(), 60))
                        + status.getPaddingLeft() + status.getPaddingRight()
                        + PodUi.dp(getContext(), 4) + linkWidth;
                int half = available / 2 - margin * 2;
                boolean stack = half < Math.max(buttonMin, statusMin);
                setOrientation(stack ? VERTICAL : HORIZONTAL);
                LinearLayout.LayoutParams buttonParams = (LinearLayout.LayoutParams) serviceButton.getLayoutParams();
                LinearLayout.LayoutParams statusParams = (LinearLayout.LayoutParams) status.getLayoutParams();
                buttonParams.weight = statusParams.weight = stack ? 0f : 1f;
                buttonParams.width = stack ? LayoutParams.MATCH_PARENT : 0;
                statusParams.width = stack ? LayoutParams.MATCH_PARENT : 0;
                statusParams.height = stack ? LayoutParams.WRAP_CONTENT : PodUi.dp(getContext(), 48);
                buttonParams.setMarginStart(margin);
                buttonParams.setMarginEnd(margin);
                statusParams.setMarginStart(margin);
                statusParams.setMarginEnd(margin);
                int gap = margin * 2;
                statusParams.topMargin = stack ? gap : 0;
            }
            super.onMeasure(widthSpec, heightSpec);
        }

        private int textWidth(TextView text) {
            return (int) Math.ceil(android.text.Layout.getDesiredWidth(text.getText(), text.getPaint()));
        }

        /** Width of an auto-sizing label at its minimum size. */
        private int minTextWidth(TextView text) {
            android.text.TextPaint paint = new android.text.TextPaint(text.getPaint());
            paint.setTextSize(text.getAutoSizeMinTextSize());
            return (int) Math.ceil(android.text.Layout.getDesiredWidth(text.getText(), paint));
        }
    }

    private final class BatteryStatusRow extends StatusCardRow {
        private final TextView batteryStatus = firstStatus;
        private final TextView backgroundStatus = secondStatus;

        BatteryStatusRow() {
            super("Battery & background", "Manage battery settings for apps.", 164, false,
                    ActionGlyphView.BATTERY);
        }

        void setStatuses(boolean exempt, String backgroundMode) {
            String battery = exempt ? "Disabled" : "Enabled";
            // Android only stops background work when the rule is Restricted; its default allows it.
            boolean restricted = "ignore".equals(backgroundMode) || "deny".equals(backgroundMode);
            boolean runs = "allow".equals(backgroundMode) || "default".equals(backgroundMode);
            // Short words keep both statuses on one line where they fit, as before.
            String background = runs ? "Yes" : restricted ? "No"
                    : "checking".equals(backgroundMode) ? "Checking" : "Unknown";
            bindStatus(batteryStatus, "Battery optimization: ", battery,
                    exempt ? PodUi.SUCCESS : PodUi.WARNING);
            bindStatus(backgroundStatus, "Run in background: ", background,
                    runs ? PodUi.SUCCESS : restricted ? PodUi.WARNING : PodUi.SECONDARY);
            setContentDescription("Battery and background. Battery optimization: "
                    + (exempt ? "off, exempt" : "on, not exempt")
                    + ". Run in background: " + background
                    + ("default".equals(backgroundMode) ? ", Android default" : "")
                    + ". Double tap to manage app battery settings.");
        }
    }

    private final class ActionTile extends LinearLayout {
        private final TextView title;
        private final TextView detail;
        private final ActionGlyphView glyph;

        ActionTile(String label, String subtitle, int icon) {
            super(MainActivity.this);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(PodUi.dp(MainActivity.this, 12), 0,
                    PodUi.dp(MainActivity.this, 12), 0);
            setClickable(true);
            setFocusable(true);
            setBackground(PodUi.interactivePageCard(17, MainActivity.this));
            glyph = new ActionGlyphView(icon);
            addView(glyph, new LinearLayout.LayoutParams(
                    PodUi.dp(MainActivity.this, 32), PodUi.dp(MainActivity.this, 32)));
            LinearLayout copy = new LinearLayout(MainActivity.this);
            copy.setOrientation(VERTICAL);
            copy.setGravity(Gravity.CENTER_VERTICAL);
            copy.setPadding(PodUi.dp(MainActivity.this, 10), 0, 0, 0);
            title = PodUi.text(MainActivity.this, label,
                    mainControlTitleSize(), PodUi.TEXT);
            title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            copy.addView(title, titleParams());
            detail = PodUi.text(MainActivity.this, subtitle, mainBodySize(),
                    PodUi.SECONDARY);
            detail.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            copy.addView(detail, detailParams());
            // Wrap the text (centred by the row's gravity): LinearLayout leaves a full-height
            // child out of its own natural height, so a third line used to be cut off.
            addView(copy, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView chevron = PodUi.text(MainActivity.this, "›", 20, PodUi.SECONDARY);
            GlassSurface.followRow(chevron, GlassSurface.ROW_ARROW);
            addView(chevron, new LinearLayout.LayoutParams(
                    PodUi.dp(MainActivity.this, 18), ViewGroup.LayoutParams.MATCH_PARENT));
            setLabel(label, subtitle);
        }

        void setLabel(String label, String subtitle) {
            title.setText(label);
            detail.setText(subtitle);
            setContentDescription(label + ", " + subtitle);
        }

        void setAvailable(boolean available) {
            title.setTextColor(available ? PodUi.TEXT : PodUi.SECONDARY);
            glyph.setActive(available);
        }
    }

    private final class ActionGlyphView extends View {
        static final int WINDOW = 0;
        static final int PREVIEW = 1;
        static final int GUIDE = 2;
        static final int REMAP = 3;
        static final int CUSTOMIZE = 4;
        static final int WIDGETS = 5;
        static final int POWER = 6;
        static final int BATTERY = 7;
        static final int GESTURE = 8;
        static final int ACCESS = 9;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final int kind;
        private boolean active = true;

        ActionGlyphView(int kind) {
            super(MainActivity.this);
            this.kind = kind;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setActive(boolean value) {
            active = value;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            // All icons draw in 32-unit local coordinates centered in the view,
            // scaled once so stroke width and geometry share the same unit.
            paint.setColor(active ? PodUi.BLUE : PodUi.SECONDARY);
            paint.setStrokeWidth(1.7f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStyle(Paint.Style.STROKE);
            int save = canvas.save();
            canvas.translate(getWidth() / 2f, getHeight() / 2f);
            float s = PodUi.scale(MainActivity.this);
            canvas.scale(s, s);
            if (kind == WINDOW) {
                canvas.drawRoundRect(-9, -7.5f, 9, 7.5f, 2.5f, 2.5f, paint);
                canvas.drawLine(-9, -3, 9, -3, paint);
            } else if (kind == PREVIEW) {
                canvas.drawOval(-9.5f, -9.5f, 9.5f, 9.5f, paint);
                path.reset();
                path.moveTo(-2, -5);
                path.lineTo(6, 0);
                path.lineTo(-2, 5);
                path.close();
                paint.setStyle(Paint.Style.FILL);
                canvas.drawPath(path, paint);
            } else if (kind == GUIDE) {
                path.reset();
                path.moveTo(0, -7);
                path.quadTo(-6, -10, -10, -6);
                path.lineTo(-10, 7);
                path.quadTo(-5, 4, 0, 8);
                path.quadTo(5, 4, 10, 7);
                path.lineTo(10, -6);
                path.quadTo(6, -10, 0, -7);
                path.close();
                canvas.drawPath(path, paint);
                canvas.drawLine(0, -7, 0, 8, paint);
            } else if (kind == WIDGETS) {
                // Round Pod screen showing a clock widget.
                canvas.drawCircle(0, 0, 9.5f, paint);
                canvas.drawLine(0, 0, 0, -5, paint);
                canvas.drawLine(0, 0, 3.5f, 2.5f, paint);
            } else if (kind == POWER) {
                canvas.drawArc(-8.5f, -7.5f, 8.5f, 9.5f, -60, 300, false, paint);
                canvas.drawLine(0, -9.5f, 0, -0.5f, paint);
            } else if (kind == BATTERY) {
                canvas.drawRoundRect(-10, -6, 7.5f, 6, 2.5f, 2.5f, paint);
                canvas.drawLine(10, -2.5f, 10, 2.5f, paint);
                canvas.drawLine(-6.5f, -2.5f, -6.5f, 2.5f, paint);
                canvas.drawLine(-3, -2.5f, -3, 2.5f, paint);
            } else if (kind == GESTURE) {
                // A touch point with swipe arrows to either side.
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(0, 0, 3f, paint);
                paint.setStyle(Paint.Style.STROKE);
                path.reset();
                path.moveTo(-5.5f, 0); path.lineTo(-11.5f, 0);
                path.moveTo(-8.5f, -3.5f); path.lineTo(-12, 0); path.lineTo(-8.5f, 3.5f);
                path.moveTo(5.5f, 0); path.lineTo(11.5f, 0);
                path.moveTo(8.5f, -3.5f); path.lineTo(12, 0); path.lineTo(8.5f, 3.5f);
                canvas.drawPath(path, paint);
            } else if (kind == ACCESS) {
                // A person with arms out, in a ring.
                canvas.drawCircle(0, 0, 10f, paint);
                canvas.drawLine(-5.5f, -2f, 5.5f, -2f, paint);
                canvas.drawLine(0, -2f, 0, 2f, paint);
                canvas.drawLine(0, 2f, -3f, 6.5f, paint);
                canvas.drawLine(0, 2f, 3f, 6.5f, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(0, -5.5f, 1.5f, paint);
            } else if (kind == CUSTOMIZE) {
                for (int row = 0; row < 2; row++) for (int col = 0; col < 2; col++) {
                    float x = -9 + col * 11, y = -9 + row * 11;
                    canvas.drawRoundRect(x, y, x + 7, y + 7, 2, 2, paint);
                }
            } else {
                canvas.drawRoundRect(-9, -7, 9, 7, 5, 5, paint);
                canvas.drawCircle(-4, 0, 2.2f, paint);
                canvas.drawLine(1, -3, 6, -3, paint);
                canvas.drawLine(1, 3, 6, 3, paint);
            }
            canvas.restoreToCount(save);
        }
    }

    private final class ScrollRailView extends View implements ScrollRailTarget {
        private final ScrollView target;
        private final ScrollRailInput railInput;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        ScrollRailView(ScrollView target) {
            super(MainActivity.this);
            this.target = target;
            railInput=new ScrollRailInput(progress->target.scrollTo(0,(int)Math.round(progress*scrollRange())),
                    direction->target.smoothScrollBy(0,direction*Math.max(PodUi.dp(MainActivity.this,150),Math.round(target.getHeight()*.68f))));
            setClickable(true);
            setContentDescription("Scroll up or down");
        }

        void refresh() {
            boolean needed = target.getChildCount() > 0
                    && target.getChildAt(0).getHeight() > target.getHeight();
            setVisibility(needed ? VISIBLE : GONE);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (target.getChildCount() == 0) return;
            float width = getWidth();
            float height = getHeight();
            float centerX = width / 2f;
            float arrowInset = PodUi.dp(MainActivity.this, 13);
            float trackTop = PodUi.dp(MainActivity.this, 48);
            float trackBottom = height - trackTop;

            int contentHeight = target.getChildAt(0).getHeight();
            int viewport = Math.max(1, target.getHeight());
            int range = Math.max(1, contentHeight - viewport);
            float trackLength = Math.max(1f, trackBottom - trackTop);
            float thumbHeight = Math.max(PodUi.dp(MainActivity.this, 30),
                    trackLength * viewport / Math.max(viewport, contentHeight));
            thumbHeight = Math.min(trackLength, thumbHeight);
            float progress = Math.max(0f, Math.min(1f, target.getScrollY() / (float) range));
            float thumbTop = trackTop + progress * (trackLength - thumbHeight);
            float scale=PodUi.scale(MainActivity.this);
            boolean active=isHovered()||isPressed()||isFocused();
            ScrollRailArtwork.track(canvas,paint,centerX,trackTop,trackBottom,thumbTop,thumbHeight,
                    scale,ScrollRailArtwork.PAGE,active);
            ScrollRailArtwork.arrows(canvas,paint,centerX,arrowInset+6,height-arrowInset-6,
                    scale,ScrollRailArtwork.PAGE,target.canScrollVertically(-1),target.canScrollVertically(1),active);
        }

        @Override protected void drawableStateChanged(){super.drawableStateChanged();invalidate();}

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            int action=event.getActionMasked();
            boolean consumed=railInput.event(action,event.getPointerCount(),event.getX(),event.getY(),
                    railGeometry(),PodUi.dp(MainActivity.this,12));
            setPressed(railInput.active());
            if(getParent()!=null){
                if(action==MotionEvent.ACTION_DOWN&&consumed)getParent().requestDisallowInterceptTouchEvent(true);
                else if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)getParent().requestDisallowInterceptTouchEvent(false);
            }
            invalidate();return consumed;
        }
        private int scrollRange(){return target.getChildCount()==0?0:Math.max(0,target.getChildAt(0).getHeight()-target.getHeight());}
        /** The whole rail (arrows and track) while it shows; built-in keyboards stay open on it. */
        @Override public boolean railAt(float rawX,float rawY){
            return ScrollRailTarget.inside(this,rawX,rawY,new float[2])&&railGeometry().valid();
        }
        private ScrollRailInput.Geometry railGeometry(){
            float top=PodUi.dp(MainActivity.this,48),bottom=getHeight()-top;
            float length=Math.max(1f,bottom-top);int viewport=Math.max(1,target.getHeight());
            int content=target.getChildCount()==0?viewport:target.getChildAt(0).getHeight();
            float height=Math.min(length,Math.max(PodUi.dp(MainActivity.this,30),length*viewport/Math.max(viewport,content)));
            float progress=Math.max(0f,Math.min(1f,target.getScrollY()/(float)Math.max(1,scrollRange())));
            return new ScrollRailInput.Geometry(getWidth(),getHeight(),top,bottom,top+progress*(length-height),height,
                    isEnabled()&&target.isEnabled()&&scrollRange()>0);
        }
        private void cancelRailInput(){
            if(railInput!=null)railInput.cancel();setPressed(false);
            if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);
        }
        @Override protected void onWindowVisibilityChanged(int visibility){
            super.onWindowVisibilityChanged(visibility);if(visibility!=VISIBLE)cancelRailInput();
        }
        @Override protected void onDetachedFromWindow(){cancelRailInput();super.onDetachedFromWindow();}

        @Override
        public boolean performClick() {
            super.performClick();
            return true;
        }

    }

    private final java.util.EnumMap<AppPreferences.PrivilegeMode, Button> setupButtons =
            new java.util.EnumMap<>(AppPreferences.PrivilegeMode.class);
    private final java.util.EnumMap<AppPreferences.PrivilegeMode, LinearLayout> manageCards =
            new java.util.EnumMap<>(AppPreferences.PrivilegeMode.class);

    /**
     * Two equal cards in a row, flush with the guide below, with a small gap. The text is centred between equal
     * reserves for the Manage link when both fit; when only the label and the link fit, the reserve at the start
     * shrinks so the label stays on one line. Stacks (full width) when even that cannot fit, and on portrait widths.
     */
    private final class PrivilegeButtonPair extends LinearLayout {
        PrivilegeButtonPair() { super(MainActivity.this); }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            boolean setup = getParent() == setupColumn;
            int edge = PodUi.dp(getContext(), 8);
            int symmetric = 0, compact = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                TextView label;
                int inset;
                if (child instanceof LinearLayout card) {
                    label = (TextView) card.getChildAt(0);
                    View link = card.getChildAt(1);
                    link.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED);
                    inset = card.getPaddingEnd() + link.getMeasuredWidth();
                } else {
                    label = (TextView) child;
                    inset = label.getCompoundPaddingEnd();
                }
                int text = (int) Math.ceil(android.text.Layout.getDesiredWidth(label.getText(), label.getPaint()));
                if (child instanceof LinearLayout) text += label.getPaddingLeft() + label.getPaddingRight();
                symmetric = Math.max(symmetric, text + 2 * inset);
                compact = Math.max(compact, child instanceof LinearLayout ? text + inset + edge : text + 2 * inset);
            }
            int gap = PodUi.dp(getContext(), 8);
            boolean bounded = MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED;
            int available = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
            // Portrait (about 540 design units) always stacks; a row needs room for two cards.
            boolean stack = bounded && (setup
                    ? available < PodUi.dp(getContext(), 480) || (available - gap) / 2 < compact
                    : available / 2 - gap < symmetric);
            int slot = stack ? available : (available - gap) / 2;
            setOrientation(stack ? VERTICAL : HORIZONTAL);
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                if (child instanceof LinearLayout card) {
                    View link = card.getChildAt(1);
                    int inset = card.getPaddingEnd() + link.getMeasuredWidth();
                    int start = !setup || !bounded || slot >= symmetric ? inset : edge;
                    if (card.getPaddingStart() != start) card.setPaddingRelative(start, 0, card.getPaddingEnd(), 0);
                }
                LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) child.getLayoutParams();
                params.width = stack ? LayoutParams.MATCH_PARENT : 0;
                params.weight = stack ? 0 : 1;
                params.height = PodUi.dp(getContext(), 54);
                params.topMargin = stack && i > 0 ? gap : 0;
                int margin = PodUi.dp(getContext(), 4);
                int start = setup ? (!stack && i > 0 ? gap : 0) : margin;
                int end = setup ? 0 : margin;
                params.setMarginStart(start);
                params.setMarginEnd(end);
                boolean rtl = getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
                params.leftMargin = rtl ? end : start;
                params.rightMargin = rtl ? start : end;
            }
            super.onMeasure(widthSpec, heightSpec);
        }

    }

    private void addPrivilegeButton(String text, AppPreferences.PrivilegeMode mode) {
        Button button = PodUi.button(this, text, false);
        button.setBackground(MainHeaderStyle.button(this, false));
        button.setLines(2);
        button.setLineSpacing(PodUi.dp(this, 2), 1f);
        // Match the visible tip of the chevron centered in an ActionTile's trailing 18dp slot.
        android.graphics.drawable.Drawable arrow = getDrawable(R.drawable.ic_link_chevron).mutate();
        arrow.setTintList(MainHeaderStyle.setupChevron());
        arrow.setBounds(0, 0, PodUi.dp(this, 8), PodUi.dp(this, 12));
        button.setCompoundDrawablesRelative(null, null, arrow, null);
        button.setCompoundDrawablePadding(PodUi.dp(this, 4));
        int endInset = PodUi.dp(this, 18);
        button.setPaddingRelative(endInset + arrow.getBounds().width() + button.getCompoundDrawablePadding(),
                0, endInset, 0);
        button.setTag(mode);
        button.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            if (pairingFromRoot) closePairingFromRoot();
            setupChoice = mode;  // The setup guide follows the button tapped last
            updateShizukuGuide();
            if (mode == AppPreferences.PrivilegeMode.ROOT) {
                if ("Not checked".equals(privilege.rootControlStatus())
                        || "Disconnected".equals(privilege.rootControlStatus())) privilege.selectRoot();
                showRootControls();
                return;
            }
            boolean selected = AppPreferences.getPrivilegeMode(this) == mode;
            if (selected || !isPackageInstalled("moe.shizuku.privileged.api")) {
                showPrivilegeControls(mode);
            } else {
                choosePrivilege(mode);
            }
        });
        button.setOnLongClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            showPrivilegeControls(mode);
            return true;
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        params.setMarginStart(PodUi.dp(this, 4));
        params.setMarginEnd(PodUi.dp(this, 4));
        setupButtons.put(mode, button);
        LinearLayout card = new LinearLayout(this);
        card.setTag(mode);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPaddingRelative(PodUi.dp(this, 8), 0, PodUi.dp(this, 12), 0);
        card.setBackground(MainHeaderStyle.button(this, true));
        TextView status = PodUi.readingText(this, text, 14, PodUi.TEXT);
        status.setGravity(Gravity.CENTER);
        card.addView(status, new LinearLayout.LayoutParams(0, -1, 1f));
        TextView manage = PodUi.textLink(this, "Manage", mode == AppPreferences.PrivilegeMode.ROOT
                ? "Manage root access" : "Manage Shizuku");
        manage.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            showPrivilegeControls(mode);
        });
        card.addView(manage, new LinearLayout.LayoutParams(-2, -1));
        manageCards.put(mode, card);
        privilegeButtons.addView(button, params);
    }

    /** The search box: drawer-style (see-through, light outline, blue while typing), the same
     *  edges as the service row above, a clear × while it has text. */
    /** Ends the header line where the cards end: like the left side while they fit, short of the
     *  scroll rail while they scroll. Posted, since it runs from the cards' layout pass. */
    private void matchHeaderDivider(boolean railRoom) {
        View divider = headerDivider;
        if (divider == null) return;
        // Beside the side keys the line (now in the column left of them) ends the keys' gap before them.
        int end = PodUi.dp(this, searchKeysShown() ? SEARCH_KEYS_GAP_DP
                : railRoom ? ScrollRailMetrics.PAGE_GUTTER + 14 : headerDividerInset);
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) divider.getLayoutParams();
        if (params.getMarginEnd() == end) return;
        divider.post(() -> {
            LinearLayout.LayoutParams now = (LinearLayout.LayoutParams) divider.getLayoutParams();
            if (now.getMarginEnd() == end) return;
            now.setMarginEnd(end);
            divider.setLayoutParams(now);
        });
    }

    private View settingsSearchBox() {
        LinearLayout box = new LinearLayout(this);
        box.setTag("main-settings-search-box");
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(PodUi.dp(this, 12), 0, PodUi.dp(this, 4), 0);
        box.setAddStatesFromChildren(true);
        box.setBackground(PodUi.settingsSearchFace(this));
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(PodUi.settingsSearchIcon(this));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        box.addView(icon, new LinearLayout.LayoutParams(PodUi.dp(this, 20), PodUi.dp(this, 20)));
        settingsSearch = new EditText(this);
        settingsSearch.setTag("main-settings-search");
        settingsSearch.setSingleLine(true);
        PodUi.styleSettingsSearchText(settingsSearch);
        PodUi.fitHint(settingsSearch, "Search settings, apps & voice commands...", "Search settings & apps...", "Search");
        settingsSearch.setContentDescription("Search settings, apps & voice commands");
        SearchImeSupport.configure(settingsSearch, android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        settingsSearch.setBackgroundColor(Color.TRANSPARENT);
        settingsSearch.setPadding(PodUi.dp(this, 10), 0, PodUi.dp(this, 6), 0);
        settingsSearch.setText(searchQuery);
        // Voice search's mic at the end while the box is empty; the box keeps its own clear (×) for typed text.
        VoiceSearch.attach(settingsSearch, false);
        settingsSearch.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(android.text.Editable value) { showSearch(value.toString()); }
        });
        // Enter opens the first result.
        settingsSearch.setOnEditorActionListener((view, action, event) -> {
            List<SettingsSearch.Entry> found = SettingsSearch.search(searchQuery);
            if (!found.isEmpty()) openSearchResult(found.get(0));
            return true;
        });
        box.addView(settingsSearch, new LinearLayout.LayoutParams(0, PodUi.dp(this, 36), 1f));
        searchClear = PodUi.text(this, "×", 22, PodUi.SECONDARY);
        searchClear.setTag("main-settings-search-clear");
        searchClear.setGravity(Gravity.CENTER);
        searchClear.setTextColor(AppDrawerActivity.iconHoverTint());
        searchClear.setClickable(true);
        searchClear.setFocusable(true);
        searchClear.setDefaultFocusHighlightEnabled(false);
        searchClear.setContentDescription("Clear search");
        searchClear.setTooltipText("Clear search");
        searchClear.setOnClickListener(view -> settingsSearch.setText(""));
        searchClear.setVisibility(searchQuery.isEmpty() ? View.GONE : View.VISIBLE);
        box.addView(searchClear, new LinearLayout.LayoutParams(PodUi.dp(this, 36), PodUi.dp(this, 36)));
        // Backspace beside the box (the side keys and keypad users have no other way back).
        searchBackspace = new SearchBackspaceButton(this, settingsSearch,
                type -> HapticEngine.perform(this, type));
        searchBackspace.setTag("main-settings-search-backspace");
        // With the built-in keypad, focus or a tap on the box opens the keypad (as in the drawer).
        settingsSearch.setOnFocusChangeListener((view, focused) -> {
            if (focused && usesSearchKeypad()) showSearchKeypad();
        });
        settingsSearch.setOnClickListener(view -> { if (usesSearchKeypad()) showSearchKeypad(); });
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams boxParams = new LinearLayout.LayoutParams(0, -2, 1f);
        boxParams.setMarginStart(PodUi.dp(this, 4));
        row.addView(box, boxParams);
        LinearLayout.LayoutParams backParams = new LinearLayout.LayoutParams(
                PodUi.dp(this, 36), PodUi.dp(this, 36));
        backParams.setMarginStart(PodUi.dp(this, 4));
        row.addView(searchBackspace, backParams);
        // Keyboard choice: keyboard icon and a small down chevron (it opens a menu), no box,
        // gray, cyan on hover and while its menu is open; the same button as the drawer's.
        searchKeyboardButton = AppDrawerActivity.searchKeyboardButton(this, "main-settings-keyboard",
                "Search keyboard", this::showSearchKeyboardMenu);
        LinearLayout.LayoutParams keyParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, PodUi.dp(this, 36));
        keyParams.setMarginStart(PodUi.dp(this, 6));
        keyParams.setMarginEnd(PodUi.dp(this, 4));
        row.addView(searchKeyboardButton, keyParams);
        return row;
    }

    static final String SYSTEM_KEYBOARD = AppDrawerActivity.SYSTEM_KEYBOARD;

    /** The drawer's Keyboard menu, without its "Show when the drawer opens" row. */
    private void showSearchKeyboardMenu(View anchor) {
        closeSearchKeyboardMenu();
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_keyboard);
        icon.setColorFilter(PodUi.SECONDARY);
        keyboardMenu = DrawerMenu.showBelow(this, anchor, icon, "Keyboard", searchKeyboardRows(), null);
    }

    private List<DrawerMenu.Row> searchKeyboardRows() {
        int keyboard = DrawerPrefs.searchKeyboard(this);
        List<DrawerMenu.Row> rows = new ArrayList<>(List.of(
                DrawerMenu.Row.choice(AppDrawerActivity.SYSTEM_KEYBOARD_ONLY,
                        keyboard == DrawerPrefs.KEYBOARD_SYSTEM_ONLY,
                        () -> setSearchKeyboard(DrawerPrefs.KEYBOARD_SYSTEM_ONLY)),
                DrawerMenu.Row.centeredHeader(AppDrawerActivity.CUSTOM_KEYBOARD_LAYOUTS),
                DrawerMenu.Row.choice(SYSTEM_KEYBOARD, keyboard == DrawerPrefs.KEYBOARD_SYSTEM,
                        () -> setSearchKeyboard(DrawerPrefs.KEYBOARD_SYSTEM)),
                DrawerMenu.Row.choice(AppDrawerActivity.BUILT_IN_KEYPAD, keyboard == DrawerPrefs.KEYBOARD_KEYPAD,
                        () -> setSearchKeyboard(DrawerPrefs.KEYBOARD_KEYPAD)),
                // The compact keypad, here as in the app drawer.
                DrawerMenu.Row.choice(AppDrawerActivity.BUILT_IN_COMPACT, keyboard == DrawerPrefs.KEYBOARD_COMPACT,
                        () -> setSearchKeyboard(DrawerPrefs.KEYBOARD_COMPACT))));
        if (DrawerPrefs.isKeypad(keyboard)) rows.add(DrawerKeypad.outsideTapSetting(this, this::refreshSearchKeyboardMenu));
        return rows;
    }

    private void closeSearchKeyboardMenu() {
        if (keyboardMenu != null && keyboardMenu.isOpen()) keyboardMenu.close();
        keyboardMenu = null;
    }

    private boolean usesSearchKeypad() {
        return DrawerPrefs.isKeypad(DrawerPrefs.searchKeyboard(this));  // Full or compact
    }

    /** Choosing the keypad shows it straight away; choosing the system keyboard puts it away. */
    private void setSearchKeyboard(int value) {
        if (DrawerPrefs.searchKeyboard(this) != value && DrawerPrefs.setSearchKeyboard(this, value)) {
            applySearchKeyboard();
            if (usesSearchKeypad()) showSearchKeypad();
        }
        refreshSearchKeyboardMenu();
    }

    private void refreshSearchKeyboardMenu() {
        if (keyboardMenu != null && keyboardMenu.isOpen())
            keyboardMenu.setRows("Keyboard", searchKeyboardRows());
    }

    /** Keypad: the box never asks for the system keyboard (an open one is put away). System
     *  keyboard: the keypad hides and the box opens the system keyboard as before. */
    private void applySearchKeyboard() {
        if (settingsSearch == null) return;
        int keyboard = DrawerPrefs.searchKeyboard(this);
        boolean keypad = DrawerPrefs.isKeypad(keyboard);
        updateSearchKeys();
        settingsSearch.setShowSoftInputOnFocus(!keypad);
        if (keypad) {
            if (searchKeypad != null) searchKeypad.setCompact(keyboard == DrawerPrefs.KEYBOARD_COMPACT);
            android.view.inputmethod.InputMethodManager input =
                    getSystemService(android.view.inputmethod.InputMethodManager.class);
            if (input != null) input.hideSoftInputFromWindow(settingsSearch.getWindowToken(), 0);
        } else {
            hideSearchKeypad();
        }
    }

    private void showSearchKeypad() {
        if (searchKeypad == null || !usesSearchKeypad()) return;
        searchKeypadWanted = true;
        // Results and cards fade out just above the keys (and beside them, when they show there), as if they slide
        // under them: the stage sets that up.
        searchKeypad.setVisibility(View.VISIBLE);
        if (!settingsSearch.hasFocus()) settingsSearch.requestFocus();
    }

    private void hideSearchKeypad() {
        searchKeypadWanted = false;
        if (searchKeypad == null) return;
        searchKeypad.stopRepeat();
        searchKeypad.setVisibility(View.GONE);
    }

    boolean searchKeypadShown() {
        return searchKeypad != null && searchKeypad.getVisibility() == View.VISIBLE;
    }

    boolean searchKeysShown() {
        return searchKeys != null && searchKeys.getVisibility() == View.VISIBLE;
    }

    /** Side keys: shown with "System keyboard & side keys"; a key that would find nothing
     *  after the current search is dimmed, as the drawer dims letters without apps. */
    private void updateSearchKeys() {
        if (searchKeys == null) return;
        boolean show = DrawerPrefs.searchKeyboard(this) == DrawerPrefs.KEYBOARD_SYSTEM;
        int visibility = show ? View.VISIBLE : View.GONE;
        if (searchKeys.getVisibility() != visibility) {
            searchKeys.setVisibility(visibility);
            if (mainScroll != null) mainScroll.requestLayout();
            // Results end the same short gap before the keys, or at the search row's edge.
            if (searchResults != null) searchResults.setAdaptiveRailPadding(PodUi.dp(this,
                    show ? SEARCH_KEYS_GAP_DP : searchEdgeDp));
        }
        // The rows beside the keys end the keys' gap before them (set every time: the keys start visible).
        if (headerLower != null) {
            int right = PodUi.dp(this, headerRowsPaddingDp(show, headerLowerInsetDp));
            if (headerLower.getPaddingRight() != right) headerLower.setPadding(headerLower.getPaddingLeft(),
                    headerLower.getPaddingTop(), right, headerLower.getPaddingBottom());
        }
        // Never shown in setup mode (this runs again on resume and when the app list loads).
        if (searchKeysHint != null) searchKeysHint.setVisibility(show && !setupModeShown ? View.VISIBLE : View.GONE);
        if (!show) return;
        if (searchApps == null) loadSearchApps();
        if (searchFinder == null) searchFinder = new SettingsSearch.Finder(searchApps);
        List<String> keys = searchKeysDigits ? DrawerLetterRail.DIGITS : DrawerLetterRail.ALL;
        String query = searchQuery == null ? "" : searchQuery;
        java.util.Set<String> finds = new java.util.HashSet<>();
        for (String key : keys) {
            if (DrawerLetterRail.DIGITS_KEY.equals(key) || DrawerLetterRail.LETTERS_KEY.equals(key)
                    || searchFinder.finds(query + key.toLowerCase(java.util.Locale.ROOT))) finds.add(key);
        }
        searchKeys.setLetters(keys, finds, null);
    }

    /** A side key: "#" and "ABC" swap digits and letters; any other key is typed. */
    void onSearchKey(String key) {
        if (DrawerLetterRail.DIGITS_KEY.equals(key) || DrawerLetterRail.LETTERS_KEY.equals(key)) {
            searchKeysDigits = DrawerLetterRail.DIGITS_KEY.equals(key);
            HapticEngine.perform(this, HapticEngine.KEY);
            updateSearchKeys();
            return;
        }
        if (settingsSearch == null || settingsSearch.length() >= DrawerKeypad.MAX_LENGTH) return;
        // No focus on the box: that would bring up the system keyboard.
        settingsSearch.getText().append(key.toLowerCase(java.util.Locale.ROOT));
        settingsSearch.setSelection(settingsSearch.length());
        HapticEngine.perform(this, HapticEngine.KEY);
    }

    /** Shows the results for {@code query} in the cards' place, or the cards again when empty. */
    private void showSearch(String query) {
        searchQuery = query == null ? "" : query;
        updateSearchKeys();
        boolean searching = !searchQuery.trim().isEmpty();
        if (searchClear != null) searchClear.setVisibility(searchQuery.isEmpty() ? View.GONE : View.VISIBLE);
        if (mainScroll == null || searchResults == null) return;
        mainScroll.setVisibility(searching ? View.GONE : View.VISIBLE);
        if (scrollRail != null) scrollRail.setVisibility(searching ? View.GONE : View.VISIBLE);
        searchResults.setVisibility(searching ? View.VISIBLE : View.GONE);
        if (!searching) return;
        searchList.removeAllViews();
        List<SettingsSearch.Entry> found = SettingsSearch.search(searchQuery);
        if (searchApps == null) loadSearchApps();
        List<SettingsSearch.App> apps = SettingsSearch.searchApps(searchApps, searchQuery);
        boolean anything = !found.isEmpty() || !apps.isEmpty();
        if (anything) {
            TextView count = PodUi.text(this, searchCount(found.size(), apps.size()), 12, PodUi.SECONDARY);
            count.setTag("main-search-count");
            count.setGravity(Gravity.START);
            count.setPadding(PodUi.dp(this, 14), 0, 0, 0);
            searchList.addView(count, lp(-1, -2, 0));
        } else {
            TextView empty = PodUi.readingText(this, "No settings or apps match \u201c" + searchQuery.trim()
                    + "\u201d. Try one word, like trackpad, distance or backup.", 14f, PodUi.SECONDARY);
            empty.setTag("main-search-empty");
            empty.setPadding(PodUi.dp(this, 4), PodUi.dp(this, 16), PodUi.dp(this, 4), PodUi.dp(this, 16));
            searchList.addView(empty, lp(-1, -2, 0));
        }
        List<String> words = SettingsSearch.words(searchQuery);
        // One card per page: the page name inside at the top, its settings below with thin
        // lines between them, cards in the order of their best match, in as many columns as fit.
        // App cards follow the settings cards.
        SearchColumns columns = new SearchColumns(this);
        if (anything) searchList.addView(columns, lp(-1, -2, 6));
        java.util.Map<String, List<SettingsSearch.Entry>> groups = new java.util.LinkedHashMap<>();
        for (SettingsSearch.Entry entry : found)
            groups.computeIfAbsent(entry.where(), key -> new java.util.ArrayList<>()).add(entry);
        int index = 0, group = 0;
        for (java.util.Map.Entry<String, List<SettingsSearch.Entry>> page : groups.entrySet()) {
            LinearLayout card = searchCard("main-search-card:" + group);
            TextView heading = PodUi.text(this, page.getKey(), 13, PodUi.SECONDARY);
            heading.setTag("main-search-group:" + group);
            heading.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            heading.setPadding(PodUi.dp(this, 14), PodUi.dp(this, 12), PodUi.dp(this, 14), PodUi.dp(this, 2));
            heading.setSingleLine(true);
            heading.setEllipsize(TextUtils.TruncateAt.END);
            heading.setAccessibilityHeading(true);
            card.addView(heading, new LinearLayout.LayoutParams(-1, -2));
            boolean firstRow = true;
            for (SettingsSearch.Entry entry : page.getValue()) {
                if (!firstRow) card.addView(searchDivider(), searchDividerParams());
                card.addView(searchRow(entry, words, index++), new LinearLayout.LayoutParams(-1, -2));
                firstRow = false;
            }
            columns.addView(card);
            group++;
        }
        int shownApps = Math.min(apps.size(), SettingsSearch.MAX_APP_CARDS);
        if (shownApps > 0) {
            // Rules are local preferences: read once per search, not per row.
            java.util.Map<String, Integer> ai3d = Ai3dSettings.load(this);
            java.util.Map<String, Integer> positions = WindowPositionSettings.load(this);
            for (int i = 0; i < shownApps; i++)
                columns.addView(appCard(apps.get(i), words, i, ai3d, positions));
        }
        if (apps.size() > shownApps) {
            int more = apps.size() - shownApps;
            TextView note = PodUi.text(this, more + (more == 1 ? " more app matches" : " more apps match")
                    + " \u2013 keep typing", 12.5f, PodUi.SECONDARY);
            note.setTag("main-search-more-apps");
            note.setGravity(Gravity.START);
            note.setPadding(PodUi.dp(this, 14), 0, 0, 0);
            searchList.addView(note, lp(-1, -2, 10));
        }
        // When a search doesn't find it, the full list is one tap away.
        TextView all = PodUi.text(this, "Show all settings", 13, PodUi.CYAN);
        all.setTag("main-search-all-settings");
        all.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        all.setTextColor(PodUi.iconFeedbackTint(PodUi.CYAN));
        all.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        all.setPadding(PodUi.dp(this, 14), 0, PodUi.dp(this, 14), 0);
        all.setClickable(true);
        all.setFocusable(true);
        android.graphics.drawable.Drawable chevron = getDrawable(R.drawable.ic_link_chevron);
        if (chevron != null) {
            chevron = chevron.mutate();
            chevron.setTintList(all.getTextColors());
            chevron.setBounds(0, 0, PodUi.dp(this, 8), PodUi.dp(this, 12));
            all.setCompoundDrawablesRelative(null, null, chevron, null);
            all.setCompoundDrawablePadding(Math.round(all.getPaint().measureText("  ")));
        }
        all.setOnClickListener(view -> startActivity(new Intent(this, AllSettingsActivity.class)));
        LinearLayout.LayoutParams allParams = new LinearLayout.LayoutParams(-2, PodUi.dp(this, 44));
        allParams.topMargin = PodUi.dp(this, 6);
        searchList.addView(all, allParams);
        PodUi.linkHover(all);  // Hover
        searchResults.scrollTo(0, 0);
    }

    /** "3 settings · 2 apps"; either part alone when the other has none. */
    static String searchCount(int settings, int apps) {
        String settingText = settings == 1 ? "1 setting" : settings + " settings";
        String appText = apps == 1 ? "1 app" : apps + " apps";
        if (apps == 0) return settingText;
        if (settings == 0) return appText;
        return settingText + " \u00b7 " + appText;
    }

    /** A results card: see-through fill, rounded, rows' highlights clipped to its corners. */
    private LinearLayout searchCard(String tag) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setTag(tag);
        card.setBackground(PodUi.roundRect(GlassSurface.PAGE_FILL,
                Color.argb(34, 255, 255, 255), 18, this, 1));
        // Row highlights follow the card's rounded corners.
        card.setClipToOutline(true);
        // 3 + the highlight's 3-unit inset: a last row's highlight sits 6 from the bottom edge,
        // as from the sides.
        card.setPadding(0, 0, 0, PodUi.dp(this, 3));
        return card;
    }

    /** The thin line between two rows of a card, starting where the names start. */
    private View searchDivider() {
        View line = new View(this);
        line.setTag("main-search-divider");
        line.setBackgroundColor(Color.argb(38, 255, 255, 255));
        return line;
    }

    private LinearLayout.LayoutParams searchDividerParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, PodUi.dp(this, 1));
        params.setMarginStart(PodUi.dp(this, 14));
        params.setMarginEnd(PodUi.dp(this, 14));
        return params;
    }

    /** A per-app settings page an app card offers. */
    private record AppPage(String key, String title, String value) {}

    /** The per-app pages that list {@code app} (as the app drawer's "App window settings..."
     *  menu, plus Battery & background), each with the app's current rule when one is set. */
    private List<AppPage> appPages(SettingsSearch.App app, java.util.Map<String, Integer> ai3d,
            java.util.Map<String, Integer> positions) {
        String pkg = app.packageName();
        List<AppPage> pages = new java.util.ArrayList<>();
        AppPreferences.WindowLayout layout = AppPreferences.getAppWindowLayout(this, pkg);
        pages.add(new AppPage("window-shape", "Window shape",
                layout == AppPreferences.WindowLayout.DEFAULT ? null : layout.label));
        if (!WindowPositionRules.excluded(pkg) && WindowPositionRules.packageName(pkg)) {
            Integer rule = positions.get(pkg);
            pages.add(new AppPage("window-position", "Window position",
                    rule == null || rule == WindowPositionRules.DEFAULT ? null : WindowPositionRules.label(rule)));
        }
        if (!Ai3dRules.excluded(pkg) && Ai3dRules.packageName(pkg)) {
            Integer rule = ai3d.get(pkg);
            pages.add(new AppPage("ai3d", "AI 3D",
                    rule == null || rule == Ai3dRules.UNCHANGED ? null : Ai3dRules.label(rule)));
        }
        if (!getPackageName().equals(pkg) && BatteryAppCommand.validPackage(pkg))
            pages.add(new AppPage("battery", "Battery & background", null));
        // Every per-app page that lists the app; this one only lists apps offering a service.
        if (RestrictedSettingsCommand.eligible(this, pkg))
            pages.add(new AppPage("access", RestrictedSettingsActivity.TITLE, null));
        return pages;
    }

    /** One matching app: its icon and name at the top (matched word starts highlighted), then
     *  its per-app pages; each opens filtered to the app with its row outlined. */
    private View appCard(SettingsSearch.App app, List<String> words, int index,
            java.util.Map<String, Integer> ai3d, java.util.Map<String, Integer> positions) {
        LinearLayout card = searchCard("main-search-app-card:" + index);
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(PodUi.dp(this, 14), PodUi.dp(this, 10), PodUi.dp(this, 14), PodUi.dp(this, 2));
        ImageView icon = new ImageView(this);
        icon.setTag("main-search-app-icon");
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (searchIcons == null) searchIcons = new AppIconLoader(this);
        searchIcons.bind(icon, app.packageName());
        header.addView(icon, new LinearLayout.LayoutParams(PodUi.dp(this, 22), PodUi.dp(this, 22)));
        TextView name = PodUi.text(this, "", 13, PodUi.SECONDARY);
        name.setTag("main-search-app-name");
        name.setText(highlightWordStarts(app.label(), words));
        name.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setAccessibilityHeading(true);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, -2, 1f);
        nameParams.setMarginStart(PodUi.dp(this, 8));
        header.addView(name, nameParams);
        card.addView(header, new LinearLayout.LayoutParams(-1, -2));
        boolean firstRow = true;
        for (AppPage page : appPages(app, ai3d, positions)) {
            if (!firstRow) card.addView(searchDivider(), searchDividerParams());
            String description = page.title() + " for " + app.label()
                    + (page.value() == null ? "" : ", " + page.value());
            card.addView(resultRow(page.title(), page.value(), description,
                    "main-search-app-row:" + index + ":" + page.key(),
                    () -> openAppPage(page.key(), app)), new LinearLayout.LayoutParams(-1, -2));
            firstRow = false;
        }
        return card;
    }

    /** Open the exact package even when several apps share the same label. */
    private void openAppPage(String section, SettingsSearch.App app) {
        hideSearchKeypad();
        // App access and battery aren't automations, so they open their own pages for this app.
        if ("access".equals(section) || "battery".equals(section)) {
            startActivity(new Intent(this, "access".equals(section)
                    ? RestrictedSettingsActivity.class : BatteryBackgroundActivity.class)
                    .putExtra(PerAppAutomationsActivity.EXTRA_PACKAGE, app.packageName())
                    .putExtra(AppDrawerActivity.EXTRA_APP_SEARCH, app.label()));
            return;
        }
        startActivity(PerAppAutomationsActivity.forApp(this, app.packageName(), section));
    }

    /** Loads launcher apps (not INAIR's own launcher surfaces) in the background, with their app
     *  drawer renames, then shows them in the current search. */
    private void loadSearchApps() {
        if (searchAppsLoading) return;
        searchAppsLoading = true;
        android.content.Context context = getApplicationContext();
        new Thread(() -> {
            List<SettingsSearch.App> loaded = new java.util.ArrayList<>();
            try {
                android.content.pm.PackageManager manager = context.getPackageManager();
                java.util.Map<String, String> aliases = DrawerPrefs.names(context);
                java.util.Set<String> seen = new java.util.HashSet<>();
                for (android.content.pm.ResolveInfo info : manager.queryIntentActivities(
                        new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
                        android.content.pm.PackageManager.MATCH_ALL)) {
                    if (info.activityInfo == null) continue;
                    String pkg = info.activityInfo.packageName;
                    if (pkg == null || AppDrawerActivity.vendorLauncher(pkg) || !seen.add(pkg)) continue;
                    loaded.add(new SettingsSearch.App(pkg, String.valueOf(info.loadLabel(manager)),
                            aliases.get(pkg)));
                }
                loaded.sort((a, b) -> a.label().compareToIgnoreCase(b.label()));
            } catch (RuntimeException unavailable) {
                // Settings still search; apps just don't show.
            }
            runOnUiThread(() -> {
                searchAppsLoading = false;
                if (isFinishing() || isDestroyed()) return;
                searchApps = loaded;
                searchFinder = null;
                if (!searchQuery.trim().isEmpty()) showSearch(searchQuery);
                else updateSearchKeys();
            });
        }, "settings-search-apps").start();
    }

    /** Gaps around a result's highlight inside its card: from the card's sides, and from the
     *  lines above and below, so it never looks fused to them. */
    static final int RESULT_HIGHLIGHT_INSET_X_DP = 6, RESULT_HIGHLIGHT_INSET_Y_DP = 3;

    /** One result inside its page's card: its name, matching word starts highlighted. No box or
     *  chevron of its own (not needed); hover, press and focus show a rounded highlight
     *  floating inside the card (728 filled the whole row). */
    private View searchRow(SettingsSearch.Entry entry, List<String> words, int index) {
        return resultRow(highlightWordStarts(entry.title(), words), null, entry.title() + ", " + entry.where(),
                "main-search-result:" + index, () -> openSearchResult(entry));
    }

    /** A result row: its title, an optional gray value at the end (an app's current rule, 730). */
    private View resultRow(CharSequence titleText, String value, String description, String tag, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setTag(tag);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(PodUi.dp(this, 48));
        row.setClickable(true);
        row.setFocusable(true);
        row.setDefaultFocusHighlightEnabled(false);
        android.graphics.drawable.StateListDrawable look = new android.graphics.drawable.StateListDrawable();
        look.addState(new int[]{android.R.attr.state_pressed},
                PodUi.roundRect(Color.argb(80, 47, 125, 244), Color.TRANSPARENT, 10, this, 0));
        look.addState(new int[]{android.R.attr.state_focused},
                PodUi.roundRect(Color.argb(56, 47, 125, 244), PodUi.SELECTED_FOCUS, 10, this, 2));
        look.addState(new int[]{android.R.attr.state_hovered},
                PodUi.roundRect(AppDrawerActivity.HOVER_FILL, Color.TRANSPARENT, 10, this, 0));
        look.addState(new int[]{}, new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        int insetX = PodUi.dp(this, RESULT_HIGHLIGHT_INSET_X_DP), insetY = PodUi.dp(this, RESULT_HIGHLIGHT_INSET_Y_DP);
        row.setBackground(new android.graphics.drawable.InsetDrawable(look, insetX, insetY, insetX, insetY));
        // After the background: an inset drawable would otherwise replace the row's padding.
        row.setPadding(PodUi.dp(this, 14), PodUi.dp(this, 8), PodUi.dp(this, 14), PodUi.dp(this, 8));
        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        TextView title = PodUi.text(this, "", 15, PodUi.TEXT);
        title.setText(titleText);
        title.setGravity(Gravity.START);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        text.addView(title, new LinearLayout.LayoutParams(-1, -2));
        row.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
        if (value != null) {
            TextView valueView = PodUi.text(this, value, 12.5f, PodUi.SECONDARY);
            valueView.setTag("main-search-row-value");
            valueView.setSingleLine(true);
            valueView.setEllipsize(TextUtils.TruncateAt.END);
            valueView.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams valueParams = new LinearLayout.LayoutParams(-2, -2);
            valueParams.setMarginStart(PodUi.dp(this, 10));
            row.addView(valueView, valueParams);
        }
        row.setContentDescription(description);
        row.setOnClickListener(view -> action.run());
        return row;
    }

    /** {@code title} with the start of each word that a query word begins in bold and in the
     *  focus blue (the blue that outlines a setting once its result is opened). */
    private static CharSequence highlightWordStarts(String title, List<String> words) {
        SpannableString text = new SpannableString(title);
        String lower = title.toLowerCase(java.util.Locale.ROOT);
        for (int i = 0; i < title.length(); i++) {
            boolean wordStart = Character.isLetterOrDigit(title.charAt(i))
                    && (i == 0 || !Character.isLetterOrDigit(title.charAt(i - 1)));
            if (!wordStart) continue;
            for (String word : words)
                if (lower.startsWith(word, i)) {
                    text.setSpan(new StyleSpan(Typeface.BOLD), i, i + word.length(), 0);
                    text.setSpan(new ForegroundColorSpan(PodUi.SELECTED_FOCUS), i, i + word.length(), 0);
                    break;
                }
        }
        return text;
    }

    /** Opens a result: its page at the setting, or on this page scrolls to it and outlines it. */
    void openSearchResult(SettingsSearch.Entry entry) {
        hideSearchKeypad();
        if (entry.page() != MainActivity.class) {
            startActivity(SettingsSearch.intent(this, entry));
            return;
        }
        settingsSearch.setText("");
        android.view.inputmethod.InputMethodManager keyboard =
                (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(settingsSearch.getWindowToken(), 0);
        settingsSearch.clearFocus();
        if (SettingsSearch.openAccessPage(this, entry)) return;
        View decor = getWindow().getDecorView();
        decor.post(() -> {
            TextView label = SettingsSearch.findLabel(mainScroll, entry.find());
            if (label != null) SettingsSearch.reveal(SettingsSearch.outlineTarget(label));
        });
    }

    /** Back closes the pairing number pad or the keyboard menu, then the keypad, then clears the search. */
    @Override protected boolean closeNavigationMenus() {
        if (shizukuGuide != null && shizukuGuide.panel.closeKeypad()) return true;
        if (pairingFromRoot) { closePairingFromRoot(); return true; }
        if (keyboardMenu != null && keyboardMenu.isOpen()) { closeSearchKeyboardMenu(); return true; }
        if (searchKeypadShown()) { hideSearchKeypad(); return true; }
        if (settingsSearch != null && !searchQuery.isEmpty()) {
            settingsSearch.setText("");
            return true;
        }
        return super.closeNavigationMenus();
    }

    private LinearLayout.LayoutParams lp(int width, int heightDp, int topDp) {
        // Android's negative layout constants are not pixel sizes and must not be scaled.
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                width < 0 ? ViewGroup.LayoutParams.MATCH_PARENT : PodUi.dp(this, width),
                heightDp < 0 ? heightDp : PodUi.dp(this, heightDp));
        params.topMargin = PodUi.dp(this, topDp);
        return params;
    }

    private void choosePrivilege(AppPreferences.PrivilegeMode mode) {
        if(privilege.shizukuLifecycleBusyForOther(shizukuLifecycleOwner)||privilege.isRootBootMutationBusy()){
            Toast.makeText(this,"Another Shizuku action is in progress",Toast.LENGTH_SHORT).show();return;
        }
        // From Root, a tap on Shizuku while it isn't running kept Root and only changed a small status
        // line, which looked like nothing happened. Offer to start it, then switch once it runs.
        if (BackendSwitch.offerStart(AppPreferences.getPrivilegeMode(this), mode, isShizukuRunning())) {
            offerShizukuStart();
            return;
        }
        pendingShizukuSwitchUntil = 0L;
        cancelShizukuAttachRecovery();
        if (mode == AppPreferences.PrivilegeMode.SHIZUKU) {
            privilege.selectShizuku(this);
        } else if (mode == AppPreferences.PrivilegeMode.ROOT) {
            privilege.selectRoot();
        }
        refresh();
        if(mode==AppPreferences.PrivilegeMode.SHIZUKU)beginShizukuAttachRecovery();
    }

    /** Until then a Shizuku start from the popup also switches Toolkit to Shizuku (elapsed realtime). */
    private long pendingShizukuSwitchUntil;
    private AlertDialog shizukuStartOffer;

    private boolean canPairFromRoot() {
        return shizukuGuide != null && BackendSwitch.canPair(
                AppPreferences.getPrivilegeMode(this) == AppPreferences.PrivilegeMode.ROOT,
                isPackageInstalled("moe.shizuku.privileged.api"), isShizukuRunning(), PrivilegeBridge.suiInterface(),
                ShizukuRootStart.busy() || shizukuLifecycleInFlight || shizukuStopPending
                        || privilege.shizukuLifecycleBusyForOther(shizukuLifecycleOwner) || privilege.isRootBootMutationBusy());
    }

    // Opening setup alone never changes mode. Only submitting Pair & switch arms the handoff.
    private void openPairingFromRoot() {
        pendingShizukuSwitchUntil = 0L;
        if (isFinishing() || isDestroyed()) return;
        if (!canPairFromRoot()) {
            Toast.makeText(this, isShizukuRunning() ? "Shizuku is running. Tap Shizuku to switch."
                    : "Pairing is unavailable. Check Shizuku and try again.", Toast.LENGTH_SHORT).show();
            refresh();
            return;
        }
        pairingFromRoot = true;
        shizukuGuide.setPairingFromRoot(true);
        applySetupMode();
        updateShizukuGuide();
        if (pairingFromRoot) {
            setupScroll.scrollTo(0, 0);
            shizukuGuide.showPairing();
        }
    }

    private void closePairingFromRoot() {
        privilege.cancelPairSwitch(this);
        pairingFromRoot = false;
        shizukuGuide.setPairingFromRoot(false);
        applySetupMode();
        updateShizukuGuide();
    }

    private void offerShizukuStart() {
        if (isFinishing() || isDestroyed() || shizukuStartOffer != null && shizukuStartOffer.isShowing()) return;
        pendingShizukuSwitchUntil = 0L;  // A new choice supersedes any old Start/Open, even on Cancel.
        boolean canStart = ShizukuAutomationAuth.ready(this);
        boolean canPair = canPairFromRoot();
        AlertDialog.Builder offer = ToolkitDialog.builder(this).setTitle(BackendSwitch.OFFER_TITLE)
                .setMessage(BackendSwitch.offerMessage(canStart, canPair))
                .setPositiveButton(canStart ? "Start Shizuku" : ShizukuApp.open(), (dialog, which) -> {
                    pendingShizukuSwitchUntil = android.os.SystemClock.elapsedRealtime() + BackendSwitch.PENDING_MS;
                    android.util.Log.i("INAIRShizukuControl", "Switch to Shizuku waits for Shizuku to run ("
                            + (canStart ? "Start sent" : "Shizuku opened") + ")");
                    if (canStart) performShizukuOpenRetry(this::refresh);
                    else openShizukuApp();
                })
                .setNegativeButton("Cancel", null);
        if (canPair) offer.setNeutralButton("Pair Shizuku", (dialog, which) -> openPairingFromRoot());
        shizukuStartOffer = offer.show();
    }

    private void openShizukuApp() {
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
            if (launch != null) startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException unavailable) {
            Toast.makeText(this, "Shizuku app is not available", Toast.LENGTH_SHORT).show();
        }
    }

    /** Shizuku now runs after the popup's Start/Open: finish the switch the user asked for. */
    private void completePendingShizukuSwitch() {
        if (pairingFromRoot) pendingShizukuSwitchUntil = 0L;
        if (pendingShizukuSwitchUntil == 0L) return;
        switch (BackendSwitch.pending(android.os.SystemClock.elapsedRealtime(), pendingShizukuSwitchUntil,
                isShizukuRunning(), AppPreferences.getPrivilegeMode(this))) {
            case WAIT -> { }
            case DROP -> pendingShizukuSwitchUntil = 0L;
            case SWITCH -> {
                pendingShizukuSwitchUntil = 0L;
                android.util.Log.i("INAIRShizukuControl", "Shizuku is running; switching Toolkit from Root to Shizuku");
                choosePrivilege(AppPreferences.PrivilegeMode.SHIZUKU);
            }
        }
    }

    private void cancelShizukuAttachRecovery() {
        if(shizukuAttachPoll!=null)lifecycleHandler.removeCallbacks(shizukuAttachPoll);
        shizukuAttachPoll=null;
        shizukuAttachRecovery.cancel();
        if(shizukuAttachOwned!=null)shizukuAttachOwned.set(false);
        shizukuAttachOwned=null;
    }

    private void beginShizukuAttachRecovery() {
        cancelShizukuAttachRecovery();
        if(isFinishing()||isDestroyed()||!isToolkitWindowInForeground())return;
        final int task=getTaskId();
        final boolean controlsWereRequested=AppPreferences.isControllerRequested(this);
        final java.util.concurrent.atomic.AtomicBoolean owned=new java.util.concurrent.atomic.AtomicBoolean(true);
        shizukuAttachOwned=owned;
        shizukuAttachRecovery.begin(android.os.SystemClock.elapsedRealtime());
        shizukuAttachPoll=()->{
            if(!owned.get()||shizukuAttachOwned!=owned)return;
            if(isFinishing()||isDestroyed()||getTaskId()!=task){cancelShizukuAttachRecovery();return;}
            boolean running=false,authorized=false;
            try {running=Shizuku.pingBinder();authorized=running&&Shizuku.checkSelfPermission()==PackageManager.PERMISSION_GRANTED;}
            catch(RuntimeException ignored) { }
            ShizukuAttachRecovery.Action action=shizukuAttachRecovery.next(android.os.SystemClock.elapsedRealtime(),
                    AppPreferences.getPrivilegeMode(this)==AppPreferences.PrivilegeMode.SHIZUKU,
                    running,authorized,privilege.isModeReady(AppPreferences.PrivilegeMode.SHIZUKU),
                    privilege.isShizukuProviderWaiting(),isToolkitWindowInForeground(),shizukuLifecycleInFlight
                            ||controlsWereRequested&&!AppPreferences.isControllerRequested(this));
            if(action==ShizukuAttachRecovery.Action.DONE){cancelShizukuAttachRecovery();return;}
            if(action==ShizukuAttachRecovery.Action.RETURN){
                if(this instanceof PodAccessActivity){cancelShizukuAttachRecovery();returnFromShizuku(task,true);return;}
                // Existing helper validates both the original task and Manager foreground.
                // Never use a general startActivity return that could steal another app's focus.
                privilege.returnToToolkitWindow(task,owned::get,result->{
                    if(shizukuAttachOwned!=owned||!owned.get())return;
                    android.util.Log.i("INAIRShizukuControl","Explicit helper reconnect return: "+result);
                    cancelShizukuAttachRecovery();
                });
                return;
            }
            if(action==ShizukuAttachRecovery.Action.OPEN){
                try {
                    Intent launch=getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
                    if(launch==null){cancelShizukuAttachRecovery();return;}
                    startActivity(launch);
                    android.util.Log.i("INAIRShizukuControl","Opening Manager for explicit helper reconnect, try "
                            +shizukuAttachRecovery.opens()+" of "+ShizukuAttachRecovery.MAX_OPENS);
                } catch(RuntimeException unavailable){cancelShizukuAttachRecovery();return;}
            }
            lifecycleHandler.postDelayed(shizukuAttachPoll,500L);
        };
        lifecycleHandler.post(shizukuAttachPoll);
    }

    /**
     * Setup mode while neither Shizuku nor Root is ready (and neither is connecting): hide the service row,
     * search, side keys and cards; show the centred note; dim ⋮ (it then offers setup and what still works).
     */
    private void applySetupMode() {
        if (this instanceof PodAccessActivity || setupNote == null || bodyRowView == null) return;
        if (pairingFromRoot && ((isShizukuRunning() && !privilege.pairSwitchPending()) || PrivilegeBridge.suiInterface()
                || AppPreferences.getPrivilegeMode(this) != AppPreferences.PrivilegeMode.ROOT
                || !isPackageInstalled("moe.shizuku.privileged.api"))) {
            pairingFromRoot = false;
            shizukuGuide.setPairingFromRoot(false);
        }
        boolean ready = PrivilegedSetupGate.ready(this), connecting = PrivilegedSetupGate.connecting(this);
        boolean nothingReady = PrivilegedSetupGate.setupMode(ready, connecting);
        // Reconnecting (after an update, or Shizuku's helper starting again) switches between connecting and short
        // gaps with nothing ready or connecting. Each switch used to flip the page between setup and the main page.
        // Now setup is left only once something is ready, and a Pod that was set up before keeps its main page
        // through gaps shorter than SETUP_SETTLE_MS.
        if (setupModeShown && !ready && connecting) nothingReady = true;
        boolean setUpBefore = ShizukuSetupGuide.ranBefore(this)
                || AppPreferences.getPrivilegeMode(this) == AppPreferences.PrivilegeMode.ROOT;
        if (!nothingReady) {
            setupGapSince = 0;
            lifecycleHandler.removeCallbacks(setupGapSettled);
        } else if (!pairingFromRoot && !setupModeShown && setUpBefore) {
            long now = android.os.SystemClock.elapsedRealtime();
            if (setupGapSince == 0) setupGapSince = now;
            long waited = now - setupGapSince;
            if (waited < PrivilegedSetupGate.SETUP_SETTLE_MS) {
                lifecycleHandler.removeCallbacks(setupGapSettled);
                lifecycleHandler.postDelayed(setupGapSettled, PrivilegedSetupGate.SETUP_SETTLE_MS - waited);
                return;
            }
        }
        boolean setup = pairingFromRoot || nothingReady;
        // Nothing was ever set up or started here: the first connection starts the service (startAfterFirstSetup).
        if (nothingReady && !pairingFromRoot && !setUpBefore) FirstSetupStart.note(this);
        if (setup == setupModeShown
                && (leavePairing == null || (leavePairing.getVisibility() == View.VISIBLE) == pairingFromRoot)
                && setupNote.getVisibility() == (setup ? View.VISIBLE : View.GONE)) return;
        setupModeShown = setup;
        if (leavePairing != null) leavePairing.setVisibility(pairingFromRoot ? View.VISIBLE : View.GONE);
        String note = pairingFromRoot ? "Pair & switch keeps Root active until Toolkit connects to Shizuku."
                : PrivilegedSetupGate.MAIN_NOTE;
        if (!note.contentEquals(setupNote.getText().toString().replace(LastWords.NO_BREAK, ' '))) setupNote.setText(note);
        int shown = setup ? View.GONE : View.VISIBLE;
        if (serviceControlsRow != null) serviceControlsRow.setVisibility(shown);
        if (settingsSearchRow != null) settingsSearchRow.setVisibility(shown);
        bodyRowView.setVisibility(shown);
        setupNote.setVisibility(setup ? View.VISIBLE : View.GONE);
        if (setupBlock != null) setupBlock.setVisibility(setup ? View.VISIBLE : View.GONE);
        if (headerDivider != null) headerDivider.setVisibility(shown); // No line under the header in setup mode
        movePrivilegeControls(setup);
        if (setup) {
            hideSearchKeypad();
            if (searchKeysHint != null) searchKeysHint.setVisibility(View.GONE);
        } else updateSearchKeys();
        PrivilegedSetupGate.dim(overflowView, setup);
        if (overflowView != null) overflowView.setContentDescription(setup
                ? "Settings need Shizuku or Root. Open setup and what is available now"
                : "Open Settings, Permissions, and Resources");
    }

    /**
     * The auth key card shows once Shizuku is connected after a first setup, when the installed build accepts Start and
     * Stop and Toolkit can't start it yet. With nothing to offer (a key is saved, No Auth Key is chosen, or the build
     * can't be started) it is closed for this install, so it doesn't turn up later.
     */
    private void updateKeyCard() {
        if (keyCard == null) return;
        boolean due = false;
        if (!setupModeShown && ShizukuKeyCard.owed(this)) {
            boolean selected = AppPreferences.getPrivilegeMode(this) == AppPreferences.PrivilegeMode.SHIZUKU;
            boolean running = selected && isShizukuRunning();
            boolean ready = running && privilege.isModeReady(AppPreferences.PrivilegeMode.SHIZUKU);
            if (ready) {
                boolean canStart = ShizukuStartSupport.of(this).canStart();
                boolean startReady = ShizukuAutomationAuth.ready(this);
                if (ShizukuSetupSteps.keyCardMoot(true, selected, running, ready, canStart, startReady))
                    ShizukuKeyCard.finish(this);
                due = ShizukuSetupSteps.keyCardDue(true, selected, running, ready, canStart, startReady);
            }
        }
        if (due) keyCard.render();
        int visibility = due ? View.VISIBLE : View.GONE;
        if (keyCard.getVisibility() != visibility) keyCard.setVisibility(visibility);
    }

    private boolean keyCardShown() { return keyCard != null && keyCard.getVisibility() == View.VISIBLE; }

    private ShizukuKeyCard.Host keyCardHost() {
        return new ShizukuKeyCard.Host() {
            @Override public ShizukuStartSupport startSupport() { return ShizukuStartSupport.of(MainActivity.this); }
            @Override public boolean noKeyOffered() {
                return ShizukuAutomationAuth.compatibleInstall(MainActivity.this) > 0L;
            }
            @Override public boolean saveKey(String key) { return saveShizukuAuthKey(key); }
            @Override public boolean chooseNoKey() {
                return !shizukuLifecycleInFlight && !privilege.shizukuLifecycleBusyForOther(shizukuLifecycleOwner)
                        && ShizukuAutomationAuth.select(MainActivity.this, true);
            }
            @Override public void openShizukuApp() { MainActivity.this.openShizukuApp(); }
            @Override public void keyCardFinished(boolean skipped) {
                Toast.makeText(MainActivity.this, skipped ? "You can add the auth key later in Manage Shizuku."
                        : "Toolkit can now start and stop Shizuku.", Toast.LENGTH_LONG).show();
                refresh();
            }
        };
    }

    /** Shizuku or Root connected for the first time: start the service once, and say Toolkit is ready. */
    private void startAfterFirstSetup() {
        if (!activityResumed || setupModeShown || this instanceof PodAccessActivity || !FirstSetupStart.pending(this)) return;
        AppPreferences.PrivilegeMode mode = AppPreferences.getPrivilegeMode(this);
        if (mode == AppPreferences.PrivilegeMode.NONE || !privilege.isModeReady(mode)) return;
        FirstSetupStart.Step step = FirstSetupStart.take(this);
        android.util.Log.i("INAIRToolkit", "First setup connected with " + mode + ": " + step);
        if (step == FirstSetupStart.Step.NOTHING) return;
        firstReadyMode = mode;
        firstReadyUntil = 0L;
        if (step == FirstSetupStart.Step.START) startController();
        refreshControllerState();
    }

    /**
     * Saves Shizuku's auth key (the Shizuku controls' Save key and the main page's card). A No Auth Key
     * choice left from an earlier install of Shizuku no longer applies and would keep the saved key unused, so it is
     * cleared with the save.
     */
    private boolean saveShizukuAuthKey(String key) {
        if (shizukuLifecycleInFlight || privilege.shizukuLifecycleBusyForOther(shizukuLifecycleOwner)) return false;
        if (!AppPreferences.setShizukuAutomationAuthKey(this, key)) return false;
        if (!key.isEmpty() && AppPreferences.getShizukuKeylessInstall(this) > 0L
                && AppPreferences.getShizukuKeylessInstall(this) != ShizukuAutomationAuth.compatibleInstall(this))
            ShizukuAutomationAuth.select(this, false);
        cancelShizukuLifecycleAction();
        shizukuLifecycleFailure = "";
        if (!key.isEmpty() && ShizukuKeyCheck.canListen(this) && ShizukuKeyCheck.blocked(this) == null) checkShizukuKey();
        return true;
    }

    /** A failed Start or Stop is no longer about the key once Shizuku accepts it. */
    private void endSolvedKeyFailure() {
        if (ShizukuControlStatus.isKeyProblem(shizukuLifecycleFailure) && !AppPreferences.isShizukuKeyRejected(this))
            shizukuLifecycleFailure = "";
    }

    /** Asks Shizuku about the saved key. Manage Shizuku shows the answer; with it closed, a rejection is a message. */
    private void checkShizukuKey() {
        ShizukuKeyCheck.run(this, () -> !shizukuLifecycleInFlight
                && !privilege.shizukuLifecycleBusyForOther(shizukuLifecycleOwner), () -> {
            if (shizukuControlDialog == null || !shizukuControlDialog.isShowing())
                Toast.makeText(getApplicationContext(), ShizukuControlStatus.KEY_REJECTED
                        + ". Replace it in Manage Shizuku.", Toast.LENGTH_LONG).show();
        });
    }

    /** Moves PRIVILEGE MODE and the Shizuku / Root buttons into the centred setup block, or back to the header. */
    private void movePrivilegeControls(boolean toSetup) {
        if (privilegeLabelView == null || privilegeButtons == null || headerView == null || headerLower == null
                || setupColumn == null || privilegeLabelIndex < 0) return;
        // Back home the label goes to the title part and the buttons to the rows beside the side keys.
        ViewGroup labelTarget = toSetup ? setupColumn : headerView;
        ViewGroup buttonsTarget = toSetup ? setupColumn : headerLower;
        if (privilegeLabelView.getParent() == labelTarget && privilegeButtons.getParent() == buttonsTarget) return;
        if (privilegeLabelView.getParent() instanceof ViewGroup labelParent) labelParent.removeView(privilegeLabelView);
        if (privilegeButtons.getParent() instanceof ViewGroup buttonsParent) buttonsParent.removeView(privilegeButtons);
        if (toSetup) {
            privilegeLabelView.setGravity(Gravity.CENTER);
            setupColumn.addView(privilegeLabelView, 0, lp(-1, 22, 0));
            setupColumn.addView(privilegeButtons, 1, lp(-1, -2, 4));
        } else {
            privilegeLabelView.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            headerView.addView(privilegeLabelView, privilegeLabelIndex, privilegeLabelParams);
            headerLower.addView(privilegeButtons, 0, privilegeButtonsParams);
        }
    }

    /** The setup note's column never grows wider than {@link #SETUP_BLOCK_MAX_DP} (its lines stay short). */
    private static final int SETUP_BLOCK_MAX_DP = 620;
    /**
     * The Shizuku setup guide's column (two pairing columns in landscape and widescreen). Wide enough to fill a
     * widescreen window like other pages' cards, so the scroll bar sits evenly between the guide and the edge.
     */
    private static final int SETUP_GUIDE_MAX_DP = 1200;

    private static final class SetupColumn extends LinearLayout {
        private final int maxWidth;
        SetupColumn(android.content.Context context, int maxWidth) { super(context); setOrientation(VERTICAL); this.maxWidth = maxWidth; }
        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int mode = MeasureSpec.getMode(widthSpec), size = MeasureSpec.getSize(widthSpec);
            if (mode != MeasureSpec.UNSPECIFIED && size > maxWidth) widthSpec = MeasureSpec.makeMeasureSpec(maxWidth, MeasureSpec.EXACTLY);
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    /** Set up Shizuku / Set up Root from another page (in-app request, see PrivilegedSetupGate). */
    void consumeSetupRequest() {
        int request = PrivilegedSetupGate.takePending();
        if (request == PrivilegedSetupGate.ROOT) showPrivilegeControls(AppPreferences.PrivilegeMode.ROOT);
        else if (request == PrivilegedSetupGate.SHIZUKU) showPrivilegeControls(AppPreferences.PrivilegeMode.SHIZUKU);
    }

    private void showPrivilegeControls(AppPreferences.PrivilegeMode mode) {
        setupChoice = mode;
        updateShizukuGuide();
        if (mode == AppPreferences.PrivilegeMode.ROOT) {
            showRootControls();
        } else {
            showShizukuControls();
        }
    }

    // Android's installer (Shizuku builds in the Shizuku controls) reports back here.
    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == ShizukuBuildInstaller.REQUEST_INSTALL) {
            ShizukuBuildInstaller.get(this).onInstallerResult(resultCode, data);
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    /** The Shizuku build list's host; Shared by the Shizuku controls and the main page's setup guide. */
    private ShizukuBuildChooser.Host buildChooserHost() {
        return new ShizukuBuildChooser.Host() {
            @Override public boolean helperReady() {
                return privilege.isModeReady(AppPreferences.getPrivilegeMode(MainActivity.this));
            }
            @Override public boolean rootHelperReady() {
                return AppPreferences.getPrivilegeMode(MainActivity.this) == AppPreferences.PrivilegeMode.ROOT
                        && privilege.isModeReady(AppPreferences.PrivilegeMode.ROOT);
            }
            @Override public boolean shizukuSelected() {
                return AppPreferences.getPrivilegeMode(MainActivity.this) == AppPreferences.PrivilegeMode.SHIZUKU;
            }
            @Override public PrivilegeBridge bridge() { return privilege; }
            @Override public android.app.Activity activity() { return MainActivity.this; }
            @Override public void openPage(String url) { openWebPage(url); }
            @Override public int maxDialogHeight() { return shizukuControlsMaximumHeight(); }
        };
    }

    private void showShizukuControls() {
        if (shizukuControlDialog != null && shizukuControlDialog.isShowing()) return;
        final String shizukuPackage = "moe.shizuku.privileged.api";
        ShizukuControlsView panel=new ShizukuControlsView(this,AppPreferences.hasStoredShizukuAuthKey(this));
        Button start=panel.start,stop=panel.stop,restart=panel.restart,reconnect=panel.reconnect,
                authorize=panel.authorize,save=panel.save,clear=panel.clear,open=panel.open;
        EditText keyField=panel.keyField;
        final String[] connectionHelp={ShizukuControlStatus.startHelp()};
        ShizukuRunNotice notice = new ShizukuRunNotice();
        panel.scroll.setMaximumHeight(Math.max(1,shizukuControlsMaximumHeight()));  // No footer below the scroll any more
        // Shizuku build chooser (install, update or switch Shizuku from its GitHub releases).
        ShizukuBuildChooser chooser = new ShizukuBuildChooser(this, buildChooserHost());
        panel.addChooser(chooser);
        // Uninstall sits beside Open Shizuku; it follows the installed build and any install job.
        chooser.setStateListener(() -> panel.setUninstall(chooser.installedBuild(), chooser.canUninstall()));
        panel.uninstall.setOnClickListener(v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK);
            chooser.requestUninstall();
        });
        panel.tcpNotes.onLink(() -> openWebPage(ShizukuBuildCatalog.TCP_MODE_URL));
        panel.moreIntents.setOnClickListener(v -> {  // The Shizuku intents page (the popup stays open behind it)
            v.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK);
            startActivity(new Intent(this, ShizukuIntentsActivity.class));
        });
        AlertDialog dialog=new AlertDialog.Builder(this).create();
        panel.secret.protectWith(dialog.getWindow());
        dialog.setView(panel,0,0,0,0);
        shizukuControlDialog = dialog;

        Runnable[] refreshState = new Runnable[1];
        refreshState[0] = () -> {
            if (!dialog.isShowing()) return;
            boolean installed = isPackageInstalled(shizukuPackage);
            boolean running = isShizukuRunning();
            shizukuLifecycleFailure = ShizukuControlStatus.resolveStartupFailure(shizukuLifecycleFailure, running);
            endSolvedKeyFailure();
            boolean authorized = isShizukuAuthorized();
            boolean sui = PrivilegeBridge.suiInterface();
            ShizukuKind live = running && authorized && privilege.isModeReady(AppPreferences.PrivilegeMode.SHIZUKU)
                    ? privilege.shizukuKind() : null;
            // During a source change the route alone cannot establish access.
            if (live != null && sui != (live == ShizukuKind.SUI)) live = null;
            boolean connected = live != null;
            if (panel.savedKey() && !AppPreferences.hasStoredShizukuAuthKey(this)) panel.keySaved(false);  // Deleted with its Shizuku
            boolean hasKey = AppPreferences.hasStoredShizukuAuthKey(this);
            long compatibleInstall = ShizukuAutomationAuth.compatibleInstall(this);
            long chosenInstall = AppPreferences.getShizukuKeylessInstall(this);
            boolean keyless = compatibleInstall > 0L && chosenInstall == compatibleInstall;
            boolean automationReady = ShizukuAutomationAuth.ready(this);
            boolean modeEditable = !shizukuLifecycleInFlight
                    && !privilege.shizukuLifecycleBusyForOther(shizukuLifecycleOwner);
            panel.setAutomationAuthMode(compatibleInstall > 0L, keyless, modeEditable);
            boolean providerWaiting = running && authorized && !connected
                    && privilege.isShizukuProviderWaiting();
            String pending = ShizukuStartFallback.status(this);
            ShizukuControlStatus.Status snapshot = ShizukuControlStatus.describe(installed || sui,
                    running, authorized, connected, shizukuLifecycleInFlight,
                    shizukuLifecycleMessage, privilege.isShizukuRetryPaused(),
                    shizukuLifecycleFailure, pending, automationReady, providerWaiting);
            // What the installed build accepts decides the auth guidance and the wording, not its name.
            ShizukuStartSupport startSupport = ShizukuStartSupport.of(this);
            snapshot = ShizukuControlStatus.forSupport(snapshot, startSupport);
            panel.setStartSupport(installed ? startSupport : null);
            panel.setTcpPort(AdbTcpPort.open(), AdbTcpPort.kept(), installed, startSupport.build);
            panel.setKeyCheck(AppPreferences.isShizukuKeyRejected(this), ShizukuKeyCheck.state(), ShizukuKeyCheck.why(),
                    ShizukuKeyCheck.canListen(this));
            // When Shizuku isn't running, say when Toolkit saw its server stop.
            if (sui && !running) snapshot = new ShizukuControlStatus.Status(
                    "Sui is unavailable. Check the module in Magisk.", ShizukuControlStatus.Tone.WARNING);
            if (!sui && installed && !running) snapshot = ShizukuControlStatus.withLastStop(snapshot,
                    ShizukuServerStops.labelWithReason(this, System.currentTimeMillis()));  // And why
            chooser.refresh();
            panel.setKeySteps(chooser.keySteps());
            // "More intents ›" for any installed build that has intents for automation apps.
            panel.setMoreIntents(installed && !ShizukuIntents.available(getPackageManager()).isEmpty());
            // Use the connected helper for the access label. Sui can be present without a manager app.
            ShizukuKind kind = sui ? ShizukuKind.SUI : live;
            boolean rooted = PrivilegeBridge.suPresent();
            ShizukuBootStart.State startup = installed && !sui
                    ? ShizukuBootStart.state(this) : ShizukuBootStart.State.UNKNOWN;
            panel.setKind(kind);
            panel.setStartup(installed || sui, startup, kind);
            panel.setRootFeatures(live == null ? "" : live.rootFeatures(rooted,
                    startup.setting() == ShizukuSetupSteps.BOOT_ON));
            boolean rootStarting = ShizukuRootStart.busy();
            if (!installed || sui) notice.clear();
            panel.setRunsAs(rooted, installed, kind, !modeEditable || rootStarting,
                    notice.text(live, running, shizukuStopPending, !shizukuLifecycleFailure.isEmpty(),
                            android.os.SystemClock.elapsedRealtime()));
            panel.setUse(ShizukuSource.offer(this, installed), !ShizukuSource.useApp(this), ShizukuSource.pending(this));
            // Sui provides Shizuku without the app, so the status card counts it as installed.
            panel.render(installed||sui,running,authorized,connected,hasKey,automationReady,
                    shizukuLifecycleInFlight||rootStarting,
                    shizukuStopPending,AppPreferences.getPrivilegeMode(this)==AppPreferences.PrivilegeMode.ROOT,snapshot);
            // Shizuku is asking for a pairing code; without notification access Toolkit can't see it.
            boolean pairingAvailable = installed && !running && !sui && !rootStarting;
            boolean needsAccess = pairingAvailable && !RemoteCastNotificationService.isAccessGranted(this);
            panel.setPairing(sui || rootStarting ? ShizukuPairingCodes.State.NONE : ShizukuPairingRelay.state(), needsAccess);
            panel.setPairingAvailable(pairingAvailable);
            panel.setPairingLink(needsAccess, pairingAvailable && !needsAccess && !RemoteCastNotificationService.isConnected());
            boolean stopUnconfirmed = installed && !shizukuLifecycleInFlight
                    && ShizukuControlStatus.STOP_NOT_CONFIRMED.equals(shizukuLifecycleFailure);
            boolean debuggingOff = shizukuLifecycleInFlight && !shizukuStopPending
                    && shizukuStartupConnection.wirelessOff();
            boolean debuggingInterrupted = (debuggingOff && shizukuStartupConnection.wasInterrupted())
                    || ShizukuControlStatus.START_INTERRUPTED_NOT_CONFIRMED.equals(shizukuLifecycleFailure);
            boolean debuggingOffFailure = ShizukuControlStatus.START_WIRELESS_OFF_NOT_CONFIRMED
                    .equals(shizukuLifecycleFailure);
            String help = ShizukuControlStatus.startHelp();
            if (sui) help = !running ? "Check the Sui module in Magisk."
                    : !authorized ? "Tap Authorize Toolkit and allow access in Sui."
                    : connected ? "Toolkit is connected through Sui."
                    : "Tap Reconnect Toolkit to reconnect through Sui.";
            else if (ShizukuControlStatus.isKeyProblem(snapshot.text)) help = ShizukuControlStatus.keyProblemHelp();
            else if (stopUnconfirmed) help = ShizukuControlStatus.stopHelp();
            else if (providerWaiting) help = ShizukuControlStatus.providerHelp();
            else if (debuggingInterrupted) help = ShizukuControlStatus.START_INTERRUPTED_HELP;
            else if (debuggingOff || debuggingOffFailure) help = ShizukuControlStatus.START_WIRELESS_OFF_HELP;
            else if (running && authorized && connected)
                help = "Shizuku is running and Toolkit is connected. No recovery is needed.";
            else if (running && !authorized)
                help = "Tap Authorize Toolkit, then approve Shizuku's request.";
            else if (running)
                help = "Tap Reconnect Toolkit to restore its Shizuku connection. This does not start Toolkit's service.";
            else if (!installed)
                help = "Install Shizuku with the list at the top, start its service, then authorize Toolkit. "
                        + "The Authentication key row below then says whether Toolkit can start and stop that build.";
            else if (startSupport.cannotStart())
                help = "Toolkit can't start this Shizuku build. " + ShizukuApp.open() + " and tap Start, then come back: "
                        + "Toolkit connects by itself while Shizuku runs.";
            connectionHelp[0] = help;
            lifecycleHandler.removeCallbacks(refreshState[0]);
            lifecycleHandler.postDelayed(refreshState[0], 900L);
        };

        start.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            notice.clear();
            performShizukuLifecycleAction(ShizukuLifecycleAction.START, refreshState[0]);
        });
        stop.setOnClickListener(view -> {
            if(!panel.secondaryActionReady())return;
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            notice.clear();
            performShizukuLifecycleAction(ShizukuLifecycleAction.STOP, refreshState[0]);
        });
        restart.setOnClickListener(view -> {
            if(!panel.secondaryActionReady())return;
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            notice.clear();
            performShizukuLifecycleAction(ShizukuLifecycleAction.RESTART, refreshState[0]);
        });
        reconnect.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            notice.clear();
            choosePrivilege(AppPreferences.PrivilegeMode.SHIZUKU);
        });
        // Runs as: Root runs Shizuku's own root starter (it replaces a running server, and reports Started only once a
        // server answers as root). No root can't be forced from Toolkit: Shizuku's Start action uses the way Shizuku
        // last started, which may be root again. So No root stops Shizuku and points to the Shizuku app's wireless
        // debugging start; the status card then says "Running without root" once a server runs as shell.
        panel.runsAsRoot.setOnClickListener(view -> {
            if (!view.isEnabled() || view.isSelected() || PrivilegeBridge.suiInterface()
                    || ShizukuRootStart.busy() || shizukuLifecycleInFlight
                    || privilege.shizukuLifecycleBusyForOther(shizukuLifecycleOwner)) return;
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            int attempt = notice.startRoot();
            ShizukuRootStart.start(this, privilege, result -> {
                if (!dialog.isShowing()) return;
                notice.finishRoot(attempt, result, android.os.SystemClock.elapsedRealtime());
                refreshState[0].run();
            });
            refreshState[0].run();
        });
        panel.runsAsNoRoot.setOnClickListener(view -> {
            if (!view.isEnabled() || view.isSelected() || PrivilegeBridge.suiInterface()
                    || ShizukuRootStart.busy() || shizukuLifecycleInFlight
                    || privilege.shizukuLifecycleBusyForOther(shizukuLifecycleOwner)) return;
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            boolean running = isShizukuRunning();
            boolean canStop = running && ShizukuAutomationAuth.ready(this);
            notice.noRoot(running, canStop, android.os.SystemClock.elapsedRealtime());
            if (!running || !canStop) {
                refreshState[0].run();
                if (!running) open.performClick();
                return;
            }
            performShizukuLifecycleAction(ShizukuLifecycleAction.STOP, refreshState[0]);
            refreshState[0].run();
        });
        panel.useSui.setOnClickListener(view -> {
            if (view.isSelected()) return;
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            notice.clear();
            ShizukuSource.choose(this, false);
            refreshState[0].run();
        });
        panel.useApp.setOnClickListener(view -> {
            if (view.isSelected()) return;
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            notice.clear();
            ShizukuSource.choose(this, true);
            refreshState[0].run();
        });
        authorize.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            notice.clear();
            choosePrivilege(AppPreferences.PrivilegeMode.SHIZUKU);
        });
        panel.setAutomationAuthListener(keyless -> {
            if (shizukuLifecycleInFlight || privilege.shizukuLifecycleBusyForOther(shizukuLifecycleOwner)
                    || !ShizukuAutomationAuth.select(this, keyless)) {
                Toast.makeText(this, "Could not change the Shizuku auth option.", Toast.LENGTH_SHORT).show();
            } else {
                shizukuLifecycleFailure = "";
            }
            refreshState[0].run();
            if (keyCardShown()) refresh();  // The main page's card ends once Toolkit can start Shizuku
        });
        save.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            String draft = keyField.getText().toString().trim();
            if (draft.isEmpty()) return;
            if (shizukuLifecycleInFlight || privilege.shizukuLifecycleBusyForOther(shizukuLifecycleOwner)) {
                Toast.makeText(this, "Shizuku is still starting or stopping. Save the key after that.", Toast.LENGTH_LONG).show();
                return;
            }
            if (!saveShizukuAuthKey(draft)) {  // Shared with the main page's card
                Toast.makeText(this, "Could not securely save key. Please try again.", Toast.LENGTH_LONG).show();
                return;
            }
            panel.keySaved(true);
            Toast.makeText(this, "Auth key saved",
                    Toast.LENGTH_SHORT).show();
            refreshState[0].run();
            if (keyCardShown()) refresh();  // The main page's card ends once the key is saved here
        });
        clear.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            if (shizukuLifecycleInFlight || privilege.shizukuLifecycleBusyForOther(shizukuLifecycleOwner)) return;
            ToolkitDialog.builder(this).setTitle("Clear saved Shizuku key?")
                    .setMessage("Toolkit will need a new key to start or stop Shizuku with this build.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Clear", (confirmation, which) -> {
                        if (!dialog.isShowing() || shizukuLifecycleInFlight
                                || privilege.shizukuLifecycleBusyForOther(shizukuLifecycleOwner)) return;
                        if (!AppPreferences.setShizukuAutomationAuthKey(this, "")) {
                            Toast.makeText(this, "Could not clear key. Please try again.", Toast.LENGTH_LONG).show();
                            return;
                        }
                        cancelShizukuLifecycleAction();
                        shizukuLifecycleFailure = "";
                        panel.keySaved(false);
                        Toast.makeText(this, "Auth key cleared", Toast.LENGTH_SHORT).show();
                        refreshState[0].run();
                    }).show();
        });
        panel.keyCheck.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            if (!ShizukuKeyCheck.canListen(this)) panel.pairAccess.performClick();  // The same switch
            else if (!shizukuLifecycleInFlight) checkShizukuKey();
            refreshState[0].run();
        });
        panel.pair.setOnClickListener(view -> {  // Toolkit's pairing-code window
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            pendingShizukuSwitchUntil = 0L;
            if (canPairFromRoot()) {
                dialog.dismiss();
                openPairingFromRoot();
                return;
            }
            // In setup mode pairing happens in the main page's guide; close this popup and go there.
            updateShizukuGuide();
            if (shizukuGuide != null && shizukuGuide.getVisibility() == View.VISIBLE) {
                dialog.dismiss();
                shizukuGuide.showPairing();
            } else {
                ShizukuPairingRelay.openWindow(this, false);
            }
        });
        panel.pairAccess.setOnClickListener(view -> {  // Android's notification-access switch for Toolkit
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            if (!RemoteCastNotificationService.isAccessGranted(this)) {
                openNotificationAccessForPairing();
            } else {  // Allowed but not connected
                RemoteCastNotificationService.rebindIfUnbound(this, true);
                Toast.makeText(this, "Reconnecting Toolkit to notifications…", Toast.LENGTH_SHORT).show();
            }
        });
        open.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            shizukuReturn.cancel();
            cancelShizukuReturnPoll();
            if (isPackageInstalled(shizukuPackage)) openInstalledApp(shizukuPackage);
            else openWebPage(chooser.selectedBuild().pageUrl());  // The build chosen above
        });
        dialog.setOnShowListener(ignored -> {
            panel.help.setOnClickListener(view -> {
                panel.maskKey();
                showShizukuControlHelp(panel.connectionHelp(connectionHelp[0]));
            });
            panel.close.setOnClickListener(view->dialog.dismiss());
            RemoteCastNotificationService.rebindIfUnbound(this, false);
            chooser.begin();
            refreshState[0].run();
        });
        Runnable binderRefresh = () -> lifecycleHandler.post(refreshState[0]);
        privilege.addStateListener(binderRefresh);
        ShizukuPairingRelay.addListener(binderRefresh);
        ShizukuKeyCheck.addListener(binderRefresh);
        dialog.setOnDismissListener(ignored -> {
            notice.clear();
            chooser.dispose();
            panel.dispose();
            lifecycleHandler.removeCallbacks(refreshState[0]);
            privilege.removeStateListener(binderRefresh);
            ShizukuPairingRelay.removeListener(binderRefresh);
            ShizukuKeyCheck.removeListener(binderRefresh);
            if (shizukuControlHelpDialog != null) shizukuControlHelpDialog.dismiss();
            if (shizukuControlDialog == dialog) shizukuControlDialog = null;
        });
        dialog.show();
        ShizukuControlsView.sizeWindow(dialog,true);
        panel.requestFocus();
    }

    /** Toolkit's notification-access switch (lets it see Shizuku's pairing notification). */
    private void openNotificationAccessForPairing() {
        try {
            Intent intent;
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                intent = new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                                RemoteCastNotificationService.component(this).flattenToString());
            } else {
                intent = new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
            }
            ExternalUiScaleRecovery.markExternalLaunch();
            startActivity(intent);
        } catch (RuntimeException detailUnavailable) {
            try {
                ExternalUiScaleRecovery.markExternalLaunch();
                startActivity(new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
            } catch (RuntimeException unavailable) {
                Toast.makeText(this, "Notification access settings are unavailable", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private int shizukuControlsMaximumHeight() {
        int height = getResources().getDisplayMetrics().heightPixels;
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            android.view.WindowManager manager = getSystemService(android.view.WindowManager.class);
            if (manager != null) {
                android.view.WindowMetrics metrics = manager.getCurrentWindowMetrics();
                // Without the status and navigation bars (none on INAIR OS) the popup's bottom isn't cut off.
                android.graphics.Insets bars = metrics.getWindowInsets().getInsetsIgnoringVisibility(
                        android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
                height = metrics.getBounds().height() - bars.top - bars.bottom;
            }
        }
        return Math.min(PodUi.dp(this, 590), Math.max(1, height - PodUi.dp(this, 100)));
    }

    private void showShizukuControlHelp(String connectionHelp) {
        if (shizukuControlHelpDialog != null && shizukuControlHelpDialog.isShowing()) return;
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(PodUi.dp(this, 18), PodUi.dp(this, 6),
                PodUi.dp(this, 18), PodUi.dp(this, 12));
        String optional = ShizukuBuildCatalog.optionalPairingNote(ShizukuStartSupport.of(this).build);
        String[][] sections = {
                {"Connection help", connectionHelp},
                // INAIR OS's own steps for the settings pairing needs.
                {"Developer options and Accessibility on INAIR OS", "If Developer options is missing, open Android Settings "
                        + "→ About device and tap the serial number (SN) seven times. The Developer options shortcut in "
                        + "Toolkit's pairing guide opens that page. Scroll to USB debugging and Wireless debugging. "
                        + "If Accessibility is hidden, tap Android version quickly in About device about 20 times until "
                        + "Accessibility appears above Developer options."},
                // "auth key" throughout, and what Toolkit can do follows what the installed build accepts.
                {"Let Toolkit start Shizuku (auth key)", "Toolkit can start, stop and restart Shizuku for you when "
                        + "the installed build accepts Start and Stop from other apps. It needs Shizuku’s auth key for "
                        + "that, and you copy it from the Shizuku app. Shizuku-Next: bottom toolbar → Settings "
                        + "(the gear at the far right) → Tools → Intents → Auth token → Copy. Shizuku (thedjchi): "
                        + "on its home screen, Automation → View intents. Paste only that token into Toolkit’s "
                        + "auth key box and tap Save key. If you regenerate the token or replace Shizuku, repeat "
                        + "these steps to replace Toolkit’s saved key. The key is encrypted on this Pod. Clear "
                        + "removes it from Toolkit. " + ShizukuControlsView.AUTH_REQUIRED + " Choose No Auth Key in "
                        + "Toolkit only if you turned it off.\n\nToolkit checks the key when you save it, and again when you tap "
                        + ShizukuControlsView.CHECK_KEY + ". This needs Shizuku running and Notification access, because Shizuku "
                        + "reports a wrong key only in a notification. It doesn’t confirm a right one."},
                {"Shizuku compatibility", "Shizuku-Next and Shizuku (thedjchi) accept Start and Stop from Toolkit. "
                        + "Shizuku (thedjchi) requires the auth key. Compatible Shizuku-Next builds can also accept "
                        + "Start and Stop without one. Toolkit’s Restart uses Stop followed by Start.\n\n"
                        + "The original RikkaApps build has no Start or Stop intents so far, so Toolkit can’t start "
                        + "or stop it. Toolkit connects only while Shizuku is running: start it in the Shizuku app, "
                        + "and when it stops, open " + ShizukuApp.name() + " and tap Start again. If a later release adds those "
                        + "intents, Toolkit offers the auth key for it by itself.\n\n"
                        + "A custom build you added is started and stopped the same way when its signing "
                        + "certificate is the one you accepted and it has Start and Stop intents. Toolkit hasn’t "
                        + "been tested with such builds, and No Auth Key stays for Shizuku-Next. Toolkit sends "
                        + "nothing to a Shizuku whose signing certificate it doesn’t recognise.\n\n"
                        + "Each build has its own signing key, so changing build means removing the installed one "
                        + "first (the list at the top does this after asking). Then set up Shizuku again, authorize "
                        + "Toolkit and add its auth key. Toolkit’s controls target the standard Shizuku package."},
                {"Pairing instructions", "After installing Shizuku, tap Pair Shizuku in Manage Shizuku or open Pair with wireless "
                        + "debugging on Toolkit’s home screen. "
                        + (optional.isEmpty() ? "Turn off battery optimization for Shizuku to help it run in the background."
                                : NumberedSteps.plain(optional)) + "\n\n"
                        + "Shizuku-Next. " + NumberedSteps.plain(ShizukuBuildCatalog.NEXT_OPEN) + " "
                        + NumberedSteps.plain(ShizukuBuildCatalog.NEXT_ACCESS) + "\n\n"
                        + NumberedSteps.plain(ShizukuBuildCatalog.NEXT_PAIR) + " "
                        + NumberedSteps.plain(ShizukuBuildCatalog.NEXT_CODE) + "\n\n"
                        + (optional.isEmpty() ? "" : "If you want Shizuku-Next’s Pairing service later, "
                                + "you can review its restrictions once Toolkit connects to Shizuku or Root. "
                                + "Open Accessibility & restricted apps and look for Allow restricted settings "
                                + "for Shizuku-Next.\n\n")
                        + "Shizuku (thedjchi and RikkaApps). " + NumberedSteps.plain(ShizukuBuildCatalog.DIALOG_SETUP)
                        + " Under Start via Wireless debugging, tap Pair (thedjchi) or Pairing (RikkaApps). "
                        + NumberedSteps.plain(ShizukuBuildCatalog.DIALOG_SEARCH) + " "
                        + NumberedSteps.plain(ShizukuBuildCatalog.DIALOG_PAIRING) + "\n\n"
                        + NumberedSteps.plain(ShizukuBuildCatalog.NOTIFICATION_PAIRING) + "\n\n"
                        + "Optional automatic code entry. This requires Toolkit’s own accessibility service. "
                        + "Android may restrict it if you installed Toolkit from a GitHub APK. To use it, enable "
                        + "Toolkit Shizuku pairing code in Accessibility and stay on Android’s pairing dialog. "
                        + "If Toolkit's notification listener "
                        + "is disconnected after an update, reopen Toolkit or use Reconnect in Manage Shizuku. "
                        + "Toolkit shows Start Shizuku or Try again when Shizuku reports a result. After starting "
                        + "Shizuku, return to Toolkit and approve its authorization request. The auth key is "
                        + "optional: with it, Toolkit can start and stop Shizuku for you on builds that accept it."},
                {"Shizuku builds", "The list at the top offers Shizuku-Next, recommended as the most actively "
                        + "updated, Shizuku (thedjchi), and Shizuku (RikkaApps), the original. Use Toolkit’s Pair "
                        + "Shizuku for the notification route. If your build opens a pairing dialog, enter the code "
                        + "in Shizuku. Both forks add a more robust start on boot, a watchdog, TCP mode and the "
                        + "Start/Stop intents Toolkit’s auth key uses. The original only has a basic start on "
                        + "boot and no Start or Stop intents, so Toolkit connects to it only while it runs. All "
                        + "come from their GitHub "
                        + "releases. Toolkit checks every download against the build’s own signing key before "
                        + "installing it. With Toolkit connected, updates install without a prompt; otherwise "
                        + "Android’s installer asks. Switching to another build removes the installed one first, "
                        + "after you confirm. INAIR OS Toolkit saves one verified APK per build. Uninstalling a Shizuku "
                        + "build removes the app and keeps its APK available so you can reinstall it or switch back later."},
                {"Root access", "Root access can bypass this protection. Apps granted root may be able "
                        + "to read the key. This also applies when using Shizuku on a rooted Pod."},
                {"Start, Stop & Restart", "These controls need a build that accepts Start and Stop, and its auth "
                        + "key unless No Auth Key is chosen. They first send the request in the background. "
                        + "For Start with Toolkit in front, Toolkit opens Shizuku after 5 seconds if it hasn't "
                        + "started, or straight away when INAIR had closed the Shizuku app, and returns here "
                        + "once Shizuku runs. Opening Shizuku may require an external display. "
                        + "Starting Shizuku does not start Toolkit's service."},
                {"Automatic recovery", "When Toolkit's service is requested, its saved auth key can start "
                        + "Shizuku: one automatic attempt per Toolkit start or boot. Stopping Toolkit "
                        + "does not stop Shizuku. Reconnect Toolkit only restores the connection. With a build "
                        + "Toolkit can't start, open " + ShizukuApp.name() + " and tap Start: Toolkit then connects by itself."},
                {"Wi-Fi & reboot", "Once started, Shizuku runs locally without Wi-Fi. It normally "
                        + "needs to be started again after a Pod reboot. Toolkit does not change debugging "
                        + "settings or switch privilege modes. Status checks the service connection, "
                        + "not whether Shizuku's window is open."}
        };
        for (int index = 0; index < sections.length; index++) {
            TextView heading = PodUi.readingText(this, sections[index][0], 14, PodUi.TEXT);
            heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            content.addView(heading, lp(-1, -2, index == 0 ? 0 : 14));
            TextView body = PodUi.readingText(this, sections[index][1], 13,
                    "Root access".equals(sections[index][0]) ? PodUi.WARNING : PodUi.SECONDARY);
            body.setLineSpacing(0f, 1.12f);
            content.addView(body, lp(-1, -2, 5));
        }
        ToolkitScrollView scroll = new ToolkitScrollView(this);
        scroll.setPalette(Color.TRANSPARENT, PodUi.BORDER, PodUi.BLUE);
        scroll.setAdaptiveRailGutter(true);
        scroll.setMaximumHeight(shizukuControlsMaximumHeight());
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        AlertDialog help = ToolkitDialog.builder(this)
                .setTitle("Shizuku help").setView(scroll).setPositiveButton("Done", null).create();
        shizukuControlHelpDialog = help;
        help.setOnDismissListener(ignored -> {
            if (shizukuControlHelpDialog == help) shizukuControlHelpDialog = null;
        });
        help.show();
        ShizukuControlsView.sizeWindow(help,false);
    }

    private enum ShizukuLifecycleAction { START, STOP, RESTART }
    /** Runs as: No root stops Shizuku (Stop needs the auth key, or No Auth Key) and points to the wireless start. */
    static String runsAsNeedsKey() {
        return "Stop Shizuku in " + ShizukuApp.theApp() + ", then start it there with wireless debugging.";
    }
    static String runsAsStopping() {
        return "Stopping Shizuku. Then start it in " + ShizukuApp.theApp() + " with wireless debugging.";
    }
    static String runsAsStartWireless() {
        return "Start Shizuku in " + ShizukuApp.theApp() + " with wireless debugging.";
    }

    private void cancelShizukuLifecycleAction() {
        cancelShizukuLifecycleAction(false);
    }

    private void cancelShizukuLifecycleAction(boolean keepReturnOwnership) {
        cancelShizukuLifecycleAction(keepReturnOwnership, false);
    }

    /** {@code keepReturnPoll} lets an early return to Toolkit finish confirming after the Start ends. */
    private void cancelShizukuLifecycleAction(boolean keepReturnOwnership, boolean keepReturnPoll) {
        cancelShizukuAttachRecovery();
        shizukuLifecycleGeneration++;
        shizukuOpenRetry.cancel();
        shizukuStartupConnection.cancel();
        shizukuStopRetry.cancel();
        shizukuStopPending = false;
        if (shizukuLifecyclePoll != null) lifecycleHandler.removeCallbacks(shizukuLifecyclePoll);
        shizukuLifecyclePoll = null;
        shizukuLifecycleInFlight = false;
        shizukuLifecycleMessage = "";
        if (!keepReturnOwnership) shizukuReturn.cancel();
        if (!keepReturnPoll) {
            shizukuReturnGeneration++;
            shizukuEarlyReturnActive = false;
            cancelShizukuReturnPoll();
        }
        if (privilege != null) {
            if(shizukuMutationSent)privilege.abandonShizukuLifecycle(shizukuLifecycleOwner);
            else privilege.endShizukuLifecycle(shizukuLifecycleOwner);
        }
        shizukuMutationSent=false;
    }

    private void finishShizukuLifecycleAction(int generation, boolean success,
            String message, Runnable refreshState) {
        finishShizukuLifecycleAction(generation, success, message, refreshState, false);
    }

    private void finishShizukuLifecycleAction(int generation, boolean success,
            String message, Runnable refreshState, boolean waitForHelper) {
        if (generation != shizukuLifecycleGeneration) return;
        int returnTask = shizukuReturn.complete(success);
        if(success){shizukuMutationSent=false;privilege.endShizukuLifecycle(shizukuLifecycleOwner);}
        // An early return already under way (Shizuku running) keeps confirming that Toolkit came back.
        cancelShizukuLifecycleAction(false, shizukuEarlyReturnActive && shizukuReturnPoll != null);
        shizukuLifecycleFailure = success ? "" : message;
        android.util.Log.i("INAIRShizukuControl", success
                ? "Manual action confirmed by live Binder state"
                : "Manual action not confirmed: " + message);
        if (!isFinishing() && !isDestroyed()) {
            String toastMessage = ShizukuControlStatus.isStartupUnconfirmed(message)
                    ? ShizukuControlStatus.startupFailureToast(message)
                    : ShizukuControlStatus.isKeyProblem(message) ? ShizukuControlStatus.keyProblemToast(message)
                    : ShizukuControlStatus.STOP_NOT_CONFIRMED.equals(message)
                    ? ShizukuControlStatus.stopFailureToast() : message;
            Toast.makeText(getApplicationContext(), toastMessage,
                    success ? Toast.LENGTH_SHORT : Toast.LENGTH_LONG).show();
            refreshState.run();
            refresh();
            if (returnTask >= 0) returnFromShizuku(returnTask, waitForHelper);
        }
    }

    private void cancelShizukuReturnPoll() {
        if (shizukuReturnPoll != null) lifecycleHandler.removeCallbacks(shizukuReturnPoll);
        shizukuReturnPoll = null;
        if (shizukuReturnFallbackAllowed != null) shizukuReturnFallbackAllowed.set(false);
        shizukuReturnFallbackAllowed = null;
    }

    private boolean isToolkitWindowInForeground() {
        boolean focused = getWindow().getDecorView().hasWindowFocus();
        if (shizukuControlDialog != null && shizukuControlDialog.isShowing()
                && shizukuControlDialog.getWindow() != null) {
            focused |= shizukuControlDialog.getWindow().getDecorView().hasWindowFocus();
        }
        android.view.Display display = android.os.Build.VERSION.SDK_INT >= 30
                ? getDisplay() : getWindowManager().getDefaultDisplay();
        boolean displayOn = display != null && (display.getState() == android.view.Display.STATE_ON
                || display.getState() == android.view.Display.STATE_VR);
        return ShizukuReturnSession.windowInForeground(activityResumed, focused, displayOn);
    }

    private Intent shizukuReturnIntent() {
        if(this instanceof PodAccessActivity)return PodAccessActivity.request(this,podAccessRecovery,podAccessReturnPage,podAccessTarget);
        // The normal launcher route enters INAIR's activity-show/display activation
        // path. singleTask reuses MainActivity; no external command extras are accepted.
        return new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setClass(this, getClass())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    /** Reopen only our owned existing Main task through INAIR's normal launch route. */
    private void returnFromShizuku(int originalTask, boolean waitForHelper) {
        // Its own generation, so the early return (Shizuku running, helper still connecting) survives the
        // Start finishing a few seconds later; a new Shizuku action or leaving still cancels it.
        final int generation = shizukuReturnGeneration;
        final long beganAt = android.os.SystemClock.elapsedRealtime();
        shizukuReturnPoll = () -> {
            if (generation != shizukuReturnGeneration || isFinishing() || isDestroyed()
                    || originalTask != getTaskId()) {
                cancelShizukuReturnPoll();
                return;
            }
            if (isToolkitWindowInForeground()) {
                cancelShizukuReturnPoll();
                android.util.Log.i("INAIRShizukuControl", "Toolkit return confirmed by visible focused window");
                return;
            }
            if (waitForHelper && !privilege.isModeReady(AppPreferences.PrivilegeMode.SHIZUKU)) {
                if (ShizukuReturnSession.helperWaitRemainingMs(beganAt,
                        android.os.SystemClock.elapsedRealtime()) > 0L) {
                    lifecycleHandler.postDelayed(shizukuReturnPoll, 500L);
                    return;
                }
                cancelShizukuReturnPoll();
                Toast.makeText(getApplicationContext(),
                        "Shizuku started. Keep it open while Toolkit reconnects; press Back to return.",
                        Toast.LENGTH_LONG).show();
                return;
            }
            cancelShizukuReturnPoll();
            try {
                ActivityManager manager = getSystemService(ActivityManager.class);
                if (manager != null) for (ActivityManager.AppTask task : manager.getAppTasks()) {
                    ActivityManager.RecentTaskInfo info = task.getTaskInfo();
                    if (info.taskId != originalTask || info.baseActivity == null
                            || !getPackageName().equals(info.baseActivity.getPackageName())
                            || info.topActivity == null
                            || !getClass().getName().equals(info.topActivity.getClassName())) continue;
                    try {
                        if(this instanceof PodAccessActivity){
                            if(ExternalDisplayMonitor.isExternalOrMiracastActive(this))return;
                            startActivity(shizukuReturnIntent(),android.app.ActivityOptions.makeBasic().setLaunchDisplayId(android.view.Display.DEFAULT_DISPLAY).toBundle());
                        }else startActivity(shizukuReturnIntent());
                        android.util.Log.i("INAIRShizukuControl",
                                "Requested return to owned Toolkit task");
                    } catch (RuntimeException unavailable) {
                        android.util.Log.i("INAIRShizukuControl", "Normal Toolkit return launch unavailable");
                    }
                    final long requestedAt = android.os.SystemClock.elapsedRealtime();
                    final long[] confirmationDeadline = {requestedAt + ShizukuReturnSession.RETURN_CONFIRM_MS};
                    final boolean[] helperAttempted = {false};
                    // Dispatch/resume alone is not proof that INAIR showed the window.
                    shizukuReturnPoll = () -> {
                        if (generation != shizukuReturnGeneration || isFinishing() || isDestroyed()
                                || originalTask != getTaskId()) {
                            cancelShizukuReturnPoll();
                            return;
                        }
                        if (isToolkitWindowInForeground()) {
                            cancelShizukuReturnPoll();
                            android.util.Log.i("INAIRShizukuControl",
                                    "Toolkit return confirmed by visible focused window");
                        } else if (android.os.SystemClock.elapsedRealtime() < confirmationDeadline[0]) {
                            lifecycleHandler.postDelayed(shizukuReturnPoll, 250L);
                        } else if (!helperAttempted[0] && privilege.isConnected()&&!(this instanceof PodAccessActivity)) {
                            helperAttempted[0] = true;
                            confirmationDeadline[0] = android.os.SystemClock.elapsedRealtime() + 5_000L;
                            java.util.concurrent.atomic.AtomicBoolean allowed =
                                    new java.util.concurrent.atomic.AtomicBoolean(true);
                            shizukuReturnFallbackAllowed = allowed;
                            privilege.returnToToolkitWindow(originalTask, allowed::get, result -> {
                                if (generation != shizukuReturnGeneration || !allowed.get()
                                        || shizukuReturnFallbackAllowed != allowed) return;
                                android.util.Log.i("INAIRShizukuControl",
                                        "Existing-helper Toolkit return: " + result);
                            });
                            lifecycleHandler.postDelayed(shizukuReturnPoll, 250L);
                        } else {
                            cancelShizukuReturnPoll();
                            android.util.Log.i("INAIRShizukuControl", "Toolkit window return not confirmed");
                            Toast.makeText(getApplicationContext(), "Press Back to return to Toolkit",
                                    Toast.LENGTH_LONG).show();
                        }
                    };
                    lifecycleHandler.postDelayed(shizukuReturnPoll, 250L);
                    return;
                }
            } catch (RuntimeException unavailable) {
                android.util.Log.i("INAIRShizukuControl", "Automatic task return unavailable");
            }
            Toast.makeText(getApplicationContext(), "Press Back to return to Toolkit",
                    Toast.LENGTH_LONG).show();
        };
        lifecycleHandler.post(shizukuReturnPoll);
    }

    private void finishShizukuStartAction(int generation, String message, Runnable refreshState) {
        if (generation != shizukuLifecycleGeneration) return;
        if (isShizukuRunning()) ShizukuStartFallback.confirmRunning(this);
        if (pendingShizukuSwitchUntil != 0L) lifecycleHandler.post(this::completePendingShizukuSwitch);
        final android.os.IBinder startupSource=rikka.shizuku.Shizuku.getBinder();
        if(AppPreferences.getPrivilegeMode(this)==AppPreferences.PrivilegeMode.SHIZUKU
                &&isShizukuRunning()&&startupSource!=null){
            // START is confirmed, but Toolkit is not ready until the exact current
            // helper attaches. Release only the completed mutation lease so binding
            // can proceed; never replay START while waiting for attachment.
            shizukuMutationSent=false;privilege.endShizukuLifecycle(shizukuLifecycleOwner);
            privilege.connectSelected(true);
            final ShizukuToolkitReadyPolicy ready=new ShizukuToolkitReadyPolicy(
                    startupSource,android.os.SystemClock.elapsedRealtime());
            shizukuLifecycleMessage="Shizuku running · connecting Toolkit…";
            refreshState.run();
            android.util.Log.i("INAIRShizukuControl","Server running; awaiting verified Toolkit helper readiness");
            // If Toolkit opened Shizuku, come back now; the helper connects through the running
            // server, not Shizuku's window, so it doesn't need to stay in front.
            int earlyReturn=shizukuReturn.takeEarlyReturn();
            if(earlyReturn>=0&&!isFinishing()&&!isDestroyed()){
                android.util.Log.i("INAIRShizukuControl","Returning to Toolkit now; its helper is still connecting");
                shizukuEarlyReturnActive=true;
                returnFromShizuku(earlyReturn,false);
            }
            shizukuLifecyclePoll=()->{
                if(generation!=shizukuLifecycleGeneration||isFinishing()||isDestroyed())return;
                ShizukuToolkitReadyPolicy.Decision decision=ready.next(android.os.SystemClock.elapsedRealtime(),
                        isShizukuRunning()?rikka.shizuku.Shizuku.getBinder():null,
                        AppPreferences.getPrivilegeMode(this)==AppPreferences.PrivilegeMode.SHIZUKU,
                        privilege.isModeReady(AppPreferences.PrivilegeMode.SHIZUKU));
                if(decision==ShizukuToolkitReadyPolicy.Decision.WAIT){lifecycleHandler.postDelayed(shizukuLifecyclePoll,500L);return;}
                finishShizukuLifecycleAction(generation,decision==ShizukuToolkitReadyPolicy.Decision.READY,
                        decision==ShizukuToolkitReadyPolicy.Decision.READY?"Shizuku and Toolkit connected"
                                :decision==ShizukuToolkitReadyPolicy.Decision.MODE_CHANGED?"Connection mode changed"
                                :decision==ShizukuToolkitReadyPolicy.Decision.SERVER_CHANGED?"Shizuku connection changed · reconnect Toolkit"
                                :"Shizuku running · Toolkit not connected. Keep Shizuku open and reconnect Toolkit.",refreshState);
            };
            lifecycleHandler.post(shizukuLifecyclePoll);return;
        }
        finishShizukuLifecycleAction(generation, true, message, refreshState,
                AppPreferences.getPrivilegeMode(this) == AppPreferences.PrivilegeMode.SHIZUKU);
        // Completing an explicit Start/Restart connects the helper even while the
        // controller is stopped. It never starts controls, requests access or selects a backend.
        if (!isFinishing() && !isDestroyed() && isShizukuRunning()
                && AppPreferences.getPrivilegeMode(this) == AppPreferences.PrivilegeMode.SHIZUKU) {
            privilege.connectSelected(true);
            beginShizukuAttachRecovery();
            android.util.Log.i("INAIRShizukuControl",
                    "Toolkit helper reconnect requested after confirmed manual Start; controller state unchanged");
        }
    }

    private void performShizukuOpenRetry(Runnable refreshState) {
        performShizukuOpenRetry(refreshState, false);
    }

    private void performShizukuOpenRetry(Runnable refreshState, boolean restartContinuation) {
        if (shizukuLifecycleInFlight) return;
        if (!ShizukuAutomationAuth.ready(this)) {
            Toast.makeText(this, ShizukuStartSupport.of(this).blocked(false), Toast.LENGTH_SHORT).show();
            return;
        }
        cancelShizukuLifecycleAction(restartContinuation);
        final int generation = shizukuLifecycleGeneration;
        shizukuLifecycleInFlight = true;
        if(!privilege.beginShizukuLifecycle(shizukuLifecycleOwner)){shizukuLifecycleInFlight=false;shizukuReturn.cancel();refreshState.run();return;}
        if (!restartContinuation) shizukuReturn.begin(getTaskId());
        shizukuLifecycleFailure = "";
        shizukuLifecycleMessage = "Starting Shizuku in the background…";
        ShizukuStartFallback.suppress(this);
        refreshState.run();
        if (isShizukuRunning()) {
            finishShizukuStartAction(generation, "Shizuku is already running", refreshState);
            return;
        }
        ShizukuKeyCheck.cancel();
        final int keyMark = ShizukuKeyCheck.mark();
        shizukuStartupConnection.begin(readWirelessDebuggingState());
        final String[] phaseMessage = {ShizukuControlStatus.START_SENT};
        // Ask in the background first; open Shizuku after 5 s without a server, or at once on the Pod or when
        // INAIR has force-stopped it (a background request can't start an app that isn't running there).
        final boolean[] shizukuOpened = {false};
        final boolean shizukuStopped = ShizukuOpenRetrySession.forceStopped(this,
                ShizukuOpenRetrySession.SHIZUKU_PACKAGE);
        final boolean podDevice = ShizukuOpenRetrySession.opensFirstOnThisDevice();
        final int ticket = shizukuOpenRetry.begin(android.os.SystemClock.elapsedRealtime(),
                isToolkitWindowInForeground(), shizukuStopped || podDevice);
        android.util.Log.i("INAIRShizukuControl", "Start: " + (shizukuOpenRetry.opensFirst()
                ? "opening Shizuku first (" + (shizukuStopped ? "INAIR had force-stopped it"
                        : "on the Pod a background request can't start it") + ")"
                : "background request first" + (shizukuStopped || podDevice ? " (Toolkit not in front)" : "")));
        shizukuLifecyclePoll = () -> {
            if (generation != shizukuLifecycleGeneration || isFinishing() || isDestroyed()) return;
            boolean running = isShizukuRunning();
            if (!running && ShizukuKeyCheck.rejectedSince(keyMark)) {
                shizukuMutationSent = false;  // Shizuku did nothing: the key can be replaced right away
                finishShizukuLifecycleAction(generation, false, ShizukuControlStatus.startRejected(this), refreshState);
                return;
            }
            if (!running && shizukuStartupConnection.observe(readWirelessDebuggingState())) {
                android.util.Log.i("INAIRShizukuControl",
                        "Wireless debugging changed from enabled to disabled during pending Start; "
                                + "keeping bounded retry; no settings changed by Toolkit");
            }
            ShizukuOpenRetrySession.Decision decision = shizukuOpenRetry.next(ticket,
                    android.os.SystemClock.elapsedRealtime(), running, ShizukuAutomationAuth.ready(this));
            switch (decision) {
                case STALE -> { return; }
                case CONNECTED -> {
                    if (shizukuMutationSent) ShizukuKeyCheck.started(this, keyMark);
                    finishShizukuStartAction(generation, "Shizuku started", refreshState);
                    return;
                }
                case MISSING_KEY -> {
                    finishShizukuLifecycleAction(generation, false,
                            "Start cancelled · check the Shizuku auth option", refreshState);
                    return;
                }
                case TIMED_OUT -> {
                    finishShizukuLifecycleAction(generation, false,
                            shizukuStartupConnection.timeoutMessage(), refreshState);
                    return;
                }
                case SEND_START -> {
                    if (!sendShizukuAutomation(true)) {
                        finishShizukuLifecycleAction(generation, false,
                                "Could not send Start · check Shizuku directly", refreshState);
                        return;
                    }
                    phaseMessage[0] = shizukuOpened[0] ? ShizukuControlStatus.START_KEEP_OPEN
                            : ShizukuControlStatus.START_SENT;
                }
                case OPEN_MANAGER -> {
                    if (!isToolkitWindowInForeground()) shizukuOpenRetry.openNotShown(ticket);
                    else {
                        phaseMessage[0] = ShizukuControlStatus.START_KEEP_OPEN;
                        updateShizukuStartupFeedback(phaseMessage[0], refreshState);
                        if (!openShizukuForLifecycle(generation, refreshState, "Start")) return;
                        shizukuOpened[0] = true;
                        // Closing Shizuku's window on INAIR force-stops it and ends the start.
                        Toast.makeText(getApplicationContext(), shizukuOpenRetry.opensFirst()
                                        ? ShizukuControlStatus.START_KEEP_OPEN_TOAST
                                        : ShizukuControlStatus.START_OPENED_TOAST, Toast.LENGTH_LONG).show();
                    }
                }
                case TAP_HINT -> {
                    if (shizukuOpened[0]) {
                        phaseMessage[0] = ShizukuControlStatus.startTapHint();
                        android.util.Log.i("INAIRShizukuControl", "Start: not running 10 s after opening Shizuku; "
                                + "suggesting Start in Shizuku");
                        Toast.makeText(getApplicationContext(), ShizukuControlStatus.startTapHintToast(),
                                Toast.LENGTH_LONG).show();
                    }
                }
                case WAIT -> { }
            }
            updateShizukuStartupFeedback(phaseMessage[0], refreshState);
            lifecycleHandler.postDelayed(shizukuLifecyclePoll, 500L);
        };
        lifecycleHandler.post(shizukuLifecyclePoll);
    }

    private int readWirelessDebuggingState() {
        try {
            // Read-only, no privileged helper or permanent observer. Missing/denied is unknown.
            return Settings.Global.getInt(getContentResolver(), "adb_wifi_enabled", -1);
        } catch (RuntimeException unavailable) {
            return -1;
        }
    }

    private void updateShizukuStartupFeedback(String phase, Runnable refreshState) {
        String message = shizukuStartupConnection.pendingMessage(phase);
        if (!message.equals(shizukuLifecycleMessage)) {
            shizukuLifecycleMessage = message;
            refreshState.run();
        }
    }

    private boolean openShizukuForLifecycle(int generation, Runnable refreshState, String action) {
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
            if (launch == null) {
                finishShizukuLifecycleAction(generation, false, "Shizuku app is not available", refreshState);
                return false;
            }
            // Explicit user action only. Returning normally is not proof the OS opened it.
            startActivity(launch);
            shizukuReturn.openedForAction();
            android.util.Log.i("INAIRShizukuControl",
                    "Opening Shizuku for foreground " + action + " fallback");
            return true;
        } catch (RuntimeException failure) {
            finishShizukuLifecycleAction(generation, false,
                    "Could not open " + ShizukuApp.name() + " · connect a display and try opening it manually", refreshState);
            return false;
        }
    }

    private void performShizukuLifecycleAction(
            ShizukuLifecycleAction action, Runnable refreshState) {
        if (action == ShizukuLifecycleAction.START) {
            // Explicit user action only: first try without interrupting the Toolkit window.
            performShizukuOpenRetry(refreshState);
            return;
        }
        if (shizukuLifecycleInFlight
                && (action != ShizukuLifecycleAction.STOP || shizukuStopPending)) return;
        if (!ShizukuAutomationAuth.ready(this)) {
            Toast.makeText(this, ShizukuStartSupport.of(this).blocked(action == ShizukuLifecycleAction.STOP),
                    Toast.LENGTH_SHORT).show();
            return;
        }
        cancelShizukuLifecycleAction();
        final int generation = shizukuLifecycleGeneration;
        shizukuLifecycleInFlight = true;
        shizukuStopPending = true;
        if(!privilege.beginShizukuLifecycle(shizukuLifecycleOwner)){shizukuLifecycleInFlight=false;shizukuStopPending=false;shizukuReturn.cancel();refreshState.run();return;}
        shizukuReturn.begin(getTaskId());
        shizukuLifecycleFailure = "";
        shizukuLifecycleMessage = "Stopping Shizuku in the background…";
        ShizukuStartFallback.suppress(this);
        refreshState.run();
        ShizukuKeyCheck.cancel();
        final int keyMark = ShizukuKeyCheck.mark();
        final int ticket = shizukuStopRetry.begin(android.os.SystemClock.elapsedRealtime(),
                isShizukuRunning());
        shizukuLifecyclePoll = () -> {
            if (generation != shizukuLifecycleGeneration || isFinishing() || isDestroyed()) return;
            boolean runningNow = isShizukuRunning();
            if (runningNow && ShizukuKeyCheck.stopRejectedSince(keyMark)) {
                shizukuMutationSent = false;
                finishShizukuLifecycleAction(generation, false, ShizukuControlStatus.stopRejected(this), refreshState);
                return;
            }
            ShizukuStopSession.Decision decision = shizukuStopRetry.next(ticket,
                    android.os.SystemClock.elapsedRealtime(), runningNow, ShizukuAutomationAuth.ready(this));
            switch (decision) {
                case STALE -> { return; }
                case TIMED_OUT -> {
                    finishShizukuLifecycleAction(generation, false,
                            ShizukuControlStatus.STOP_NOT_CONFIRMED, refreshState);
                    return;
                }
                case MISSING_KEY -> {
                    finishShizukuLifecycleAction(generation, false,
                            "Stop cancelled · check the Shizuku auth option", refreshState);
                    return;
                }
                case SEND_STOP -> {
                    if (!sendShizukuAutomation(false)) {
                        finishShizukuLifecycleAction(generation, false,
                                "Could not send Stop · check Shizuku directly", refreshState);
                        return;
                    }
                    shizukuLifecycleMessage = action == ShizukuLifecycleAction.RESTART
                            ? "Stopping Shizuku before restart…" : ShizukuControlStatus.STOP_SENT;
                    refreshState.run();
                }
                case OPEN_MANAGER -> {
                    if (isToolkitWindowInForeground()) {
                        shizukuLifecycleMessage = "Opening Shizuku to finish stopping…";
                        refreshState.run();
                        if (!openShizukuForLifecycle(generation, refreshState, "Stop")) return;
                    }
                }
                case STOPPED -> {
                    ShizukuKeyCheck.worked(this);
                    if (action == ShizukuLifecycleAction.RESTART) {
                        // No START before a STOP was dispatched and the server Binder disappeared.
                        shizukuMutationSent=false;
                        privilege.endShizukuLifecycle(shizukuLifecycleOwner);
                        cancelShizukuLifecycleAction(true);
                        performShizukuOpenRetry(refreshState, true);
                    } else {
                        privilege.noteShizukuStoppedByUser(); // No helper reconnects after a deliberate Stop
                        finishShizukuLifecycleAction(generation, true, "Shizuku stopped", refreshState);
                    }
                    return;
                }
                case WAIT -> { }
            }
            lifecycleHandler.postDelayed(shizukuLifecyclePoll, 500L);
        };
        lifecycleHandler.post(shizukuLifecyclePoll);
    }

    private boolean sendShizukuAutomation(boolean start) {
        try {
            Intent command = ShizukuAutomationAuth.command(this, start);
            if (command == null) return false;
            sendBroadcast(command);
            ShizukuKeyCheck.sent();
            shizukuMutationSent=true;
            privilege.shizukuLifecycleDispatched(shizukuLifecycleOwner);
            android.util.Log.i("INAIRShizukuControl", (start ? "START" : "STOP")
                    + " broadcast dispatched; service state not yet confirmed");
            return true;
        } catch (RuntimeException exception) {
            android.util.Log.w("INAIRShizukuControl", "Automation dispatch failed: "
                    + exception.getClass().getSimpleName());
            return false;
        }
    }

    private boolean isShizukuRunning() {
        try {
            return Shizuku.pingBinder();
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private boolean isShizukuAuthorized() {
        try {
            return Shizuku.pingBinder()
                    && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private AlertDialog showRootControls() {
        if(rootControlDialog!=null&&rootControlDialog.isShowing())return rootControlDialog;
        RootControlsView panel=new RootControlsView(this);
        panel.scroll.setMaximumHeight(Math.max(1,shizukuControlsMaximumHeight()));  // No footer below the scroll any more
        AlertDialog dialog=new AlertDialog.Builder(this).create();dialog.setView(panel,0,0,0,0);rootControlDialog=dialog;
        Runnable update = () -> runOnUiThread(() -> {
            if (!dialog.isShowing()) return;
            boolean connected = privilege.isModeReady(AppPreferences.PrivilegeMode.ROOT);
            boolean checking = privilege.isRootCheckInProgress();
            String status = privilege.rootControlStatus();
            panel.status.setText(status);
            panel.status.setTextColor(connected?PodUi.SUCCESS:checking?PodUi.WARNING:PodUi.SECONDARY);
            panel.detail.setText(connected
                    ? "Direct root is ready. Wi-Fi and wireless debugging are not required."
                    : checking ? "Allow Toolkit if your root manager asks. Your working connection stays selected until root is ready."
                    : "Allow Toolkit in your root manager, then retry. A timeout does not prove access was denied.");
            panel.setBootSummary(RootBootHelperControls.summary(this,connected),
                    RootBootHelperControls.savedOff(this));
            panel.setConnectionState(connected, checking, status,
                    AppPreferences.getPrivilegeMode(this) == AppPreferences.PrivilegeMode.ROOT);
        });
        panel.turnOff.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            confirmTurnOffRoot(dialog);
        });
        dialog.setOnShowListener(ignored -> {
            panel.primary.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
                choosePrivilege(AppPreferences.PrivilegeMode.ROOT); update.run();
            });
            privilege.addStateListener(update);
            update.run();
        });
        panel.close.setOnClickListener(v->dialog.dismiss());
        panel.bootRecovery.setOnClickListener(v->showRootBootHelperControls());
        panel.bootInfo.setOnClickListener(v->RootBootHelperControls.showHelp(this));
        panel.help.setOnClickListener(v->ToolkitDialog.builder(this).setTitle("Root access")
                .setMessage("Toolkit cannot root your Pod. Grant access in your root manager, then retry. Your current backend is kept until Root is ready.\n\nOpening these controls does not start Toolkit's service. The root startup script needs Root selected in Toolkit, with Toolkit's Start on boot turned on.")
                .setPositiveButton("Close",null).show());
        panel.guide.setOnClickListener(v->openWebPage("https://xrealguide.wixsite.com/unofficial/how-to-root-inair-pod"));
        dialog.setOnDismissListener(ignored -> {privilege.removeStateListener(update);if(rootControlDialog==dialog)rootControlDialog=null;});
        dialog.show();
        ShizukuControlsView.sizeWindow(dialog,true);
        return dialog;
    }

    /**
     * Turn off Root for Toolkit. The Root helper removes Toolkit's boot script and its own Magisk entry
     * (MagiskGrant), then Toolkit leaves Root mode and disconnects, which stops the root daemon (a removed grant doesn't
     * stop a running root process). Whatever the helper managed, Toolkit stops using Root: that's what was asked.
     */
    private void confirmTurnOffRoot(AlertDialog controls) {
        ToolkitDialog.builder(this).setTitle("Remove Toolkit’s root access?")
                .setMessage("Toolkit stops its root helper, removes its Pod widget startup script and deletes its own "
                        + "entry from Magisk's Superuser list, then stops using Root. Magisk and other apps' access stay "
                        + "as they are. To use Root again, open Manage root access and tap Check / Request access.")
                .setPositiveButton("Remove access", (confirm, which) -> turnOffRoot(controls))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void turnOffRoot(AlertDialog controls) {
        if (AppPreferences.getPrivilegeMode(this) != AppPreferences.PrivilegeMode.ROOT
                || !privilege.isModeReady(AppPreferences.PrivilegeMode.ROOT)) {
            Toast.makeText(this, "Root is no longer active. Access was not removed.", Toast.LENGTH_LONG).show();
            return;
        }
        RootTurnOff.run(this, privilege, result -> {
            if (RootTurnOff.BUSY.equals(result)) {
                if (isFinishing() || isDestroyed()) return;
                ToolkitDialog.builder(this).setTitle("Root wasn't changed")
                        .setMessage("Pod widget startup is still being changed. Try again in a moment.")
                        .setPositiveButton("Close", null).show();
                return;
            }
            if (controls != null && controls.isShowing()) controls.dismiss();
            refresh();
            if (isFinishing() || isDestroyed()) return;
            ToolkitDialog.builder(this)
                    .setTitle(RootTurnOffResult.revoked(result) ? "Root is off for Toolkit" : "Toolkit stopped using Root")
                    .setMessage(RootTurnOffResult.message(result))
                    .setPositiveButton("Close", null)
                    .show();
        });
    }

    private View buildPodAccessContent(){
        readPodAccessRequest();
        podAccessKeySaved=ShizukuAutomationAuth.ready(this);podAccessCannotStart=ShizukuStartSupport.of(this).cannotStart();
        podAccessView=new PodAccessView(this,this::podAccessAction);
        podAccessDisplays=new ExternalDisplayMonitor(this,connected->{if(connected&&!isFinishing())finish();});
        boolean external=podAccessDisplays.start();
        if(external||podAccessDisplayId()!=android.view.Display.DEFAULT_DISPLAY){
            podAccessView.post(this::finish);
        }
        refreshPodAccess();return podAccessView;
    }
    private void readPodAccessRequest(){
        Intent request=getIntent();
        if(request!=null&&request.hasExtra(PodAccessActivity.RECOVERY))podAccessRecovery=request.getBooleanExtra(PodAccessActivity.RECOVERY,false);
        int page=request==null?podAccessReturnPage:request.getIntExtra(PodAccessActivity.RETURN_PAGE,podAccessReturnPage);
        podAccessReturnPage=page>=0&&page<WidgetPages.COUNT?page:0;
        int target=request==null?podAccessTarget:request.getIntExtra(PodAccessActivity.TARGET,podAccessTarget);
        podAccessTarget=target==PodAccessState.ROOT?PodAccessState.ROOT:PodAccessState.SHIZUKU;
        if(request!=null&&request.hasExtra(PodAccessActivity.TARGET)){podAccessPanel=PodAccessState.HOME;podRemoveArmedUntil=0;}
    }
    private PodAccessState podAccessSnapshot(){
        PodAccessState state=new PodAccessState();
        state.root=podAccessTarget==PodAccessState.ROOT;
        AppPreferences.PrivilegeMode viewed=state.root?AppPreferences.PrivilegeMode.ROOT:AppPreferences.PrivilegeMode.SHIZUKU;
        AppPreferences.PrivilegeMode selected=AppPreferences.getPrivilegeMode(this);
        state.selected=viewed==selected;state.ready=state.selected&&privilege.isModeReady(viewed);
        state.widgetsReady=privilege.isModeReady(selected);
        state.rootReady=selected==AppPreferences.PrivilegeMode.ROOT&&privilege.isModeReady(AppPreferences.PrivilegeMode.ROOT);
        state.rootChecking=privilege.isRootCheckInProgress();
        state.running=isShizukuRunning();state.authorized=isShizukuAuthorized();
        state.ready=state.ready&&(state.root||state.running&&state.authorized);
        state.widgetsReady=state.widgetsReady&&(selected==AppPreferences.PrivilegeMode.ROOT||state.running&&state.authorized);
        state.keySaved=podAccessKeySaved;state.cannotStart=podAccessCannotStart;state.returning=podReturning;
        state.busy=podReturning||shizukuLifecycleInFlight||privilege.shizukuLifecycleBusyForOther(shizukuLifecycleOwner);
        state.stopping=shizukuStopPending;state.recovery=podAccessRecovery;
        state.controllerRequested=AppPreferences.isControllerRequested(this);
        state.page=podAccessPanel;
        String rootStatus=privilege.rootControlStatus();
        state.status=state.root?(state.ready&&"Connected".equals(rootStatus)?PodAccessState.ROOT_CONNECTED:rootStatus)
                :state.running?"Shizuku running":"Shizuku not reachable";
        state.keyNote=state.root||state.cannotStart?"":PodAccessState.keyNote(this);
        endSolvedKeyFailure();
        state.detail=podReturning?"Opening widget…":state.busy?(shizukuLifecycleMessage.isEmpty()?"Previous Shizuku action still pending":shizukuLifecycleMessage):!shizukuLifecycleFailure.isEmpty()?shizukuLifecycleFailure
                :!state.root&&!state.keySaved?state.startBlocked()
                :state.ready||!state.keyNote.isEmpty()?state.keyNote:state.root?PodAccessState.rootDetail(ExternalDisplayMonitor.isExternalOrMiracastActive(this),
                        AppPreferences.wasRootPreviouslyGranted(this),state.rootChecking,state.selected)
                :!state.selected?"Start Shizuku, then choose Use Shizuku"
                :state.running&&!state.authorized?"Authorize Toolkit to reconnect":"Reconnect Toolkit or open "+ShizukuApp.name();
        state.removing=podRemovingRoot;
        state.needsDisplay=state.root&&!state.ready&&PodAccessState.rootNeedsDisplay(ExternalDisplayMonitor.isExternalOrMiracastActive(this),
                AppPreferences.wasRootPreviouslyGranted(this));
        state.removeArmed=state.root&&podAccessPanel==PodAccessState.MORE&&!podRemovingRoot&&android.os.SystemClock.elapsedRealtime()<podRemoveArmedUntil;
        state.bootBusy=podBootBusy||privilege.isRootBootMutationBusy();state.bootStatus=RootBootPresentation.heading(RootBootHelperControls.summary(this,state.rootReady),podBootStatus,state.rootReady);
        state.bootDetail=RootBootPresentation.visibleDetail(podBootStatus,RootBootHelperSettings.enabled(this),state.rootReady);
        if(state.root)state.help=podAccessBackPanel==PodAccessState.BOOT?RootBootPresentation.HELP
                :"Toolkit cannot root your Pod. If it is already rooted, connect a display, choose Root and allow Toolkit in Magisk's prompt on that display: INAIR doesn't show the prompt on the Pod screen.\n\nA timeout does not prove access was denied. Retry once access is available. Your current backend stays selected until Root is ready.\n\nRoot does not require wireless debugging. Boot recovery additionally requires Direct Root and Start on boot. Opening these controls does not start Toolkit's service.";
        state.canEnableBoot=RootBootPresentation.canEnable(state.rootReady,state.bootBusy,podBootStatus);
        state.canDisableBoot=RootBootPresentation.canDisable(state.rootReady,state.bootBusy,podBootStatus,
                !RootBootHelperSettings.hasChoice(this),RootBootHelperSettings.enabled(this));
        state.startupHint=state.root&&state.rootReady&&state.selected&&podAccessPanel==PodAccessState.HOME
                &&RootBootHelperSettings.startupHint(this)&&AppPreferences.isStartOnBootEnabled(this)&&!RootBootPresentation.installed(podBootStatus)
                &&RootBootPresentation.canEnable(true,false,podBootStatus);
        if(state.startupHint&&state.detail.isEmpty())state.detail=PodAccessState.STARTUP_HINT;
        int[] ids=AppPreferences.getEnabledWidgetPageIds(this);state.count=ids.length;
        for(int i=0;i<ids.length;i++)if(ids[i]==WidgetPages.CONTROLS)state.position=i+1;
        return state;
    }
    private void refreshPodAccess(){
        if(podAccessView==null||isFinishing())return;
        if(ExternalDisplayMonitor.isExternalOrMiracastActive(this)){finish();return;}
        boolean wasReady=podAccessState!=null&&podAccessState.widgetsReady;
        podAccessState=podAccessSnapshot();
        if(wasReady&&!podAccessState.widgetsReady){podAccessRecovery=true;podAccessState.recovery=true;}
        podAccessView.setState(podAccessState);
        if(podAccessPanel==PodAccessState.BOOT||podAccessPanel==PodAccessState.HOME&&podAccessState.root
                &&RootBootHelperSettings.startupHint(this))queryPodBoot();
        if(getWindow().getDecorView().hasWindowFocus()&&podAccessDisplayId()==0&&privilege.isConnected()){
            Object connection=privilege.getConnectionIdentity();
            if(connection!=podAccessHiddenConnection){podAccessHiddenConnection=connection;privilege.hidePodAccessDeck();}
        }
    }
    @Override public void onWindowFocusChanged(boolean focus){
        super.onWindowFocusChanged(focus);
        if (focus) maybeOfferFirstSetupAuthorization();
        // With two windows side by side, coming back from Shizuku's only moves the focus.
        if (focus && shizukuGuide != null && shizukuGuide.isShown()) shizukuGuide.updateTcpNotice();
        if(focus&&podAccessView!=null){
            android.util.Log.i("INAIRPodAccess","Pod controls window focused on display="+podAccessDisplayId());
            refreshPodAccess();
        }
    }
    private void queryPodBoot(){
        Object connection=privilege.isModeReady(AppPreferences.PrivilegeMode.ROOT)?privilege.getConnectionIdentity():null;
        if(connection==null){podBootStatus="root_required";podBootConnection=null;return;}
        if(podBootBusy||connection==podBootConnection)return;
        podBootConnection=connection;podBootStatus="checking";int generation=++podBootGeneration;
        privilege.rootBootHelperStatus(answer->{
            if(isFinishing()||isDestroyed()||generation!=podBootGeneration||connection!=privilege.getConnectionIdentity())return;
            podBootStatus=answer;refreshPodAccess();
        });
    }
    private void podAccessAction(int action){
        if(ExternalDisplayMonitor.isExternalOrMiracastActive(this)||podAccessDisplayId()!=0){finish();return;}
        if(action==PodAccessState.SERVICE||action==PodAccessState.RESTART)podAccessKeySaved=ShizukuAutomationAuth.ready(this);podAccessCannotStart=ShizukuStartSupport.of(this).cannotStart();
        PodAccessState shown=podAccessState,current=podAccessSnapshot();
        if(shown==null||!current.actionEnabled(action))return;
        // A contact drawn as Start must never become Stop (or target a different backend).
        if(shown.root!=current.root||shown.running!=current.running||shown.busy!=current.busy
                ||shown.page!=current.page||shown.ready!=current.ready||shown.selected!=current.selected
                ||shown.removeArmed!=current.removeArmed||shown.startupHint!=current.startupHint
                ||shown.needsDisplay!=current.needsDisplay){refreshPodAccess();return;}
        // The confirmation is for that one button: any other tap (navigation included) drops it.
        if(action!=PodAccessState.REMOVE_ROOT)podRemoveArmedUntil=0;
        switch(action){
            case PodAccessState.SHIZUKU,PodAccessState.ROOT -> {
                podAccessTarget=action;podAccessPanel=0;podBootGeneration++;podBootConnection=null;podBootStatus="checking";
                // A configuration recreation should retain the explicitly viewed profile.
                if(getIntent()!=null)getIntent().putExtra(PodAccessActivity.TARGET,action);
            }
            case PodAccessState.SERVICE -> performShizukuLifecycleAction(current.running?ShizukuLifecycleAction.STOP:ShizukuLifecycleAction.START,this::refreshPodAccess);
            case PodAccessState.RECONNECT -> {
                // INAIR refuses Magisk's prompt on the Pod screen: without a display a request can only time out.
                if(current.root&&PodAccessState.rootNeedsDisplay(ExternalDisplayMonitor.isExternalOrMiracastActive(this),
                        AppPreferences.wasRootPreviouslyGranted(this)))break;
                choosePrivilege(current.root?AppPreferences.PrivilegeMode.ROOT:AppPreferences.PrivilegeMode.SHIZUKU);
            }
            case PodAccessState.REMOVE_ROOT -> {
                if(!current.removeArmed){
                    podRemoveArmedUntil=android.os.SystemClock.elapsedRealtime()+PodAccessDeckController.REMOVE_ARM_MS;
                    podAccessView.postDelayed(this::refreshPodAccess,PodAccessDeckController.REMOVE_ARM_MS+50);
                }else{
                    podRemoveArmedUntil=0;podRemovingRoot=true;
                    RootTurnOff.run(this,privilege,result->{podRemovingRoot=false;if(!isFinishing()&&!isDestroyed())refresh();refreshPodAccess();});
                }
            }
            case PodAccessState.RESTART -> performShizukuLifecycleAction(ShizukuLifecycleAction.RESTART,this::refreshPodAccess);
            case PodAccessState.MORE_OPTIONS -> podAccessPanel=PodAccessState.MORE;
            case PodAccessState.BACK -> podAccessPanel=podAccessPanel==PodAccessState.HELP?podAccessBackPanel:PodAccessState.HOME;
            case PodAccessState.INFO -> {podAccessBackPanel=podAccessPanel;podAccessPanel=PodAccessState.HELP;}
            case PodAccessState.BOOT_CONTROLS -> {podBootConnection=null;podAccessPanel=PodAccessState.BOOT;RootBootHelperSettings.setStartupHint(this,false);}
            case PodAccessState.BOOT_ENABLE,PodAccessState.BOOT_OFF -> {
                podBootBusy=true;int generation=++podBootGeneration;Object connection=privilege.getConnectionIdentity();
                privilege.configureRootBootHelper(action==PodAccessState.BOOT_ENABLE,result->{
                    if(isFinishing()||isDestroyed()||generation!=podBootGeneration)return;
                    podBootBusy=false;podBootStatus=connection==privilege.getConnectionIdentity()?result:"root_required";
                    if(action==PodAccessState.BOOT_ENABLE&&RootBootPresentation.installed(podBootStatus))RootBootHelperSettings.setStartupHint(this,false);
                    podBootConnection=privilege.getConnectionIdentity();refreshPodAccess();
                });
            }
            case PodAccessState.OPEN_MANAGER -> {
                Intent launch=getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
                if(launch!=null)try{startActivity(launch);}catch(RuntimeException blocked){Toast.makeText(this,"Could not open "+ShizukuApp.name(),Toast.LENGTH_LONG).show();}
                else Toast.makeText(this,"Install Shizuku using the Toolkit app",Toast.LENGTH_LONG).show();
            }
            case PodAccessState.PREVIOUS,PodAccessState.NEXT -> {
                int[] ids=AppPreferences.getEnabledWidgetPageIds(this);int at=-1;
                for(int i=0;i<ids.length;i++)if(ids[i]==WidgetPages.CONTROLS)at=i;
                int next=at+(action==PodAccessState.PREVIOUS?-1:1);
                if(at>=0&&next>=0&&next<ids.length)returnToPodWidget(ids[next]);
            }
            case PodAccessState.RETURN_WIDGETS -> returnToPodWidget(podAccessReturnPage);
            case PodAccessState.CLOSE -> {
                if(!current.canReturn()||!returnToPodWidget(WidgetPages.CONTROLS,true))closePodAccessNative();
            }
            default -> {return;}
        }
        refreshPodAccess();
    }
    private int podAccessDisplayId(){
        if(Build.VERSION.SDK_INT>=30){android.view.Display display=getDisplay();return display==null?-1:display.getDisplayId();}
        return getWindowManager().getDefaultDisplay().getDisplayId();
    }
    private void returnToPodWidget(int page){returnToPodWidget(page,false);}
    private void closePodAccessNative(){
        if(podReturnAllowed!=null)podReturnAllowed.set(false);
        privilege.hidePodAccessDeck();finish();
    }
    private boolean returnToPodWidget(int page,boolean closeIfFailed){
        if(podReturning||!AppPreferences.isControllerRequested(this)||!privilege.isConnected())return false;
        int target=page;int[] enabled=AppPreferences.getEnabledWidgetPageIds(this);
        boolean found=false;for(int id:enabled)if(id==target)found=true;
        if(!found)target=enabled.length==0?0:enabled[0];
        podReturning=true;java.util.concurrent.atomic.AtomicBoolean allowed=new java.util.concurrent.atomic.AtomicBoolean(true);podReturnAllowed=allowed;
        final int requested=target;
        byte[] frame=PodWidgetDeckActivity.renderDeck(this,new String[0],privilege.describeState());
        privilege.returnToPodWidgetPage(requested,frame,()->allowed.get()&&AppPreferences.isControllerRequested(this)&&!ExternalDisplayMonitor.isExternalOrMiracastActive(this),accepted->{
            if(isFinishing()||isDestroyed())return;
            podReturning=false;if(podReturnAllowed==allowed)podReturnAllowed=null;
            if(accepted&&!ExternalDisplayMonitor.isExternalOrMiracastActive(this))finish();
            else if(closeIfFailed)closePodAccessNative();
            else {Toast.makeText(this,"Widgets are not ready · retry after reconnecting",Toast.LENGTH_LONG).show();refreshPodAccess();}
        });
        return true;
    }
    @Override public void onBackPressed(){
        if(podAccessView==null){super.onBackPressed();return;}
        podAccessAction(podAccessPanel==0?PodAccessState.CLOSE:PodAccessState.BACK);
    }
    @Override public boolean onKeyDown(int key,KeyEvent event){
        if(podAccessView!=null&&(key==KeyEvent.KEYCODE_VOLUME_UP||key==KeyEvent.KEYCODE_VOLUME_DOWN))return true;
        return super.onKeyDown(key,event);
    }
    @Override public boolean onKeyUp(int key,KeyEvent event){
        if(podAccessView!=null&&(key==KeyEvent.KEYCODE_VOLUME_UP||key==KeyEvent.KEYCODE_VOLUME_DOWN)){
            if(!event.isCanceled())podAccessAction(key==KeyEvent.KEYCODE_VOLUME_UP?PodAccessState.PREVIOUS:PodAccessState.NEXT);return true;
        }
        return super.onKeyUp(key,event);
    }

    private void showRootBootHelperControls() {
        RootBootHelperControls.show(this);
    }

    private boolean isPackageInstalled(String packageName) {
        try {
            getPackageManager().getPackageInfo(packageName, 0);
            return true;
        } catch (PackageManager.NameNotFoundException ignored) {
            return false;
        }
    }

    private void openInstalledApp(String packageName) {
        Intent launch = getPackageManager().getLaunchIntentForPackage(packageName);
        if (launch != null) startActivity(launch);
        else Toast.makeText(this, "App is not available", Toast.LENGTH_SHORT).show();
    }

    private void openWebPage(String url) {
        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
    }

    private void openApplicationInfo() {
        try {
            ExternalUiScaleRecovery.markExternalLaunch();
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        } catch (RuntimeException exception) {
            Toast.makeText(this, "Could not open app info", Toast.LENGTH_SHORT).show();
        }
    }

    private void startController() {
        if (AppPreferences.getPrivilegeMode(this) == AppPreferences.PrivilegeMode.NONE) {
            Toast.makeText(this, "Choose Shizuku or root first", Toast.LENGTH_SHORT).show();
            return;
        }
        ShizukuStartFallback.allowExplicitStart(this);
        privilege.refreshTargetDisplay();
        AppPreferences.setControllerState(this, AppPreferences.ControllerState.STARTING);
        ControlOverlayService.startControllerNative(this);
        privilege.connectSelected(true);
        if(AppPreferences.getPrivilegeMode(this)==AppPreferences.PrivilegeMode.SHIZUKU)
            beginShizukuAttachRecovery();
    }

    private void openDisplayModeMenu() {
        AppPreferences.ControllerState state = AppPreferences.getControllerState(this);
        if (!ControlOverlayService.isInputReady()) {
            if (AppPreferences.isControllerRequested(this)
                    || state == AppPreferences.ControllerState.STARTING) {
                ControlOverlayService.retryInputReadiness();
                StartupFeedback.show(this, privilege.isConnected());
            } else {
                Toast.makeText(this, "Start the gesture service first", Toast.LENGTH_SHORT).show();
            }
            return;
        }
        ControlOverlayService.toggleDisplayModePanel(this);
    }

    private void toggleService() {
        cancelShizukuAttachRecovery();
        AppPreferences.ControllerState state = AppPreferences.getControllerState(this);
        boolean running = ControlOverlayService.isRunning()
                || state == AppPreferences.ControllerState.STARTING
                || state == AppPreferences.ControllerState.ACTIVE
                || state == AppPreferences.ControllerState.NATIVE;
        if (!running) {
            startController();
            return;
        }
        firstReadyMode = null;
        AppPreferences.setControllerState(this, AppPreferences.ControllerState.STOPPED);
        privilege.hideController();
        ControlOverlayService.stopController(this);
        refresh();
        Toast.makeText(this, "Gesture service stopped", Toast.LENGTH_SHORT).show();
    }

    private void refreshToolkitBackgroundStatus() {
        runOnUiThread(() -> {
            if (!activityResumed || batterySetting == null) return;
            AppPreferences.PrivilegeMode selected = AppPreferences.getPrivilegeMode(this);
            if (!privilege.isModeReady(selected)) {
                toolkitBackgroundRequest++;
                toolkitBackgroundPending = false;
                toolkitBackgroundRequestedMode = null;
                toolkitBackgroundMode = "unknown";
                batterySetting.setStatuses(BatteryOptimizationFlow.isExempt(this),
                        toolkitBackgroundMode);
                return;
            }
            if (toolkitBackgroundPending && toolkitBackgroundRequestedMode == selected) return;
            toolkitBackgroundPending = true;
            toolkitBackgroundRequestedMode = selected;
            int request = ++toolkitBackgroundRequest;
            toolkitBackgroundMode = "checking";
            batterySetting.setStatuses(BatteryOptimizationFlow.isExempt(this),
                    toolkitBackgroundMode);
            privilege.getBatteryBackgroundModes(result -> {
                if (request != toolkitBackgroundRequest || !activityResumed
                        || isFinishing() || isDestroyed()
                        || AppPreferences.getPrivilegeMode(this) != selected) return;
                toolkitBackgroundPending = false;
                String mode = "unknown";
                if (result != null && !"unknown".equals(result)
                        && !"unavailable".equals(result)) {
                    mode = "default";
                    for (String line : result.split("\\R")) {
                        String[] fields = line.split("\\t", 2);
                        if (fields.length == 2 && getPackageName().equals(fields[1])) {
                            String candidate = fields[0];
                            if ("allow".equals(candidate) || "ignore".equals(candidate)
                                    || "deny".equals(candidate)
                                    || "default".equals(candidate)) mode = candidate;
                            else mode = "unknown";
                            break;
                        }
                    }
                }
                toolkitBackgroundMode = mode;
                batterySetting.setStatuses(BatteryOptimizationFlow.isExempt(this), mode);
            });
        });
    }

    void refresh() {
        if(podAccessView!=null){runOnUiThread(this::refreshPodAccess);return;}
        if (serviceButton == null) return;
        runOnUiThread(() -> {
            refreshPrivilegeButtons();
            boolean bootEnabled = AppPreferences.isStartOnBootEnabled(this);
            bootSetting.setChecked(bootEnabled, BOOT_SUBTITLE);
            refreshPodStartup();
            boolean batteryExempt = BatteryOptimizationFlow.isExempt(this);
            batterySetting.setStatuses(batteryExempt,
                    toolkitBackgroundMode);
            boolean widgetDeckEnabled = AppPreferences.isWidgetDeckEnabled(this);
            widgetDeckSetting.setChecked(widgetDeckEnabled, "Show widgets on the Pod screen.");
            boolean external = ExternalDisplayMonitor.isExternalOrMiracastActive(this);
            if (privilege.isConnected()) {
                privilege.setPodWidgetDeckEnabled(widgetDeckEnabled);
                privilege.setPodWidgetDeckPages(
                        AppPreferences.getEnabledWidgetPageIds(this));
            }
            refreshControllerState();
            syncWindowTrackingMode();
            applySetupMode();
            updateShizukuGuide();
            updateKeyCard();
            startAfterFirstSetup();
        });
    }

    /** The Shizuku and Root buttons in the header: name, then a coloured status line. */
    private void refreshPrivilegeButtons() {
        if (privilegeButtons == null) return;
        AppPreferences.PrivilegeMode selected = AppPreferences.getPrivilegeMode(this);
        AppPreferences.ControllerState controller = AppPreferences.getControllerState(this);
        for (int index = 0; index < privilegeButtons.getChildCount(); index++) {
            View current = privilegeButtons.getChildAt(index);
            AppPreferences.PrivilegeMode mode = (AppPreferences.PrivilegeMode) current.getTag();
            Button button = setupButtons.get(mode);
            boolean preferred = mode == selected;
            boolean ready = privilege.isModeReady(mode);
            boolean connecting = privilege.isModeConnecting(mode);
            // Connected but the service is stopped: amber, so it doesn't look ready to use.
            boolean serviceOff = ServiceStatus.serviceOff(ready, preferred, controller);
            String status = serviceOff ? ServiceStatus.BUTTON_LINE : privilege.describeModeStatus(mode);
            String title = mode == AppPreferences.PrivilegeMode.ROOT ? "Root" : "Shizuku";
            String statusLine = (ready || connecting ? "● " : "") + status;
            SpannableString label = new SpannableString(title + "\n" + statusLine);
            int statusStart = title.length() + 1;
            String normalizedStatus = status.toLowerCase(Locale.ROOT);
            int statusColor = serviceOff ? PodUi.WARNING
                    : ready ? PodUi.SUCCESS
                    : connecting ? PodUi.WARNING
                    : normalizedStatus.contains("denied")
                            || normalizedStatus.contains("not installed")
                            || normalizedStatus.contains("unavailable") ? PodUi.ERROR
                    : preferred ? PodUi.WARNING : PodUi.SECONDARY;
            label.setSpan(new ForegroundColorSpan(statusColor), statusStart, label.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            label.setSpan(new RelativeSizeSpan(.82f), statusStart, label.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            button.setText(label);
            button.setTextColor(PodUi.TEXT);
            MainHeaderStyle.apply(button,preferred?MainHeaderStyle.Finish.SELECTED:MainHeaderStyle.Finish.UNSELECTED);
            button.setContentDescription(title + ", " + status
                    + (preferred ? ", selected" : ""));
            LinearLayout card = manageCards.get(mode);
            TextView passive = (TextView) card.getChildAt(0);
            passive.setText(label);
            passive.setContentDescription(title + ", " + status + ", selected");
            boolean manage = preferred && (ready || AppPreferences.hasChosenPrivilegeMode(this));
            View target = manage ? card : button;
            if (current != target) {
                boolean transferFocus = current.hasFocus();
                ViewGroup.LayoutParams params = current.getLayoutParams();
                privilegeButtons.removeViewAt(index);
                privilegeButtons.addView(target, index, params);
                if (transferFocus) (manage ? card.getChildAt(1) : button).requestFocus();
            }
        }
    }

    private void refreshControllerState() {
        AppPreferences.ControllerState state = AppPreferences.getControllerState(this);
        lifecycleHandler.removeCallbacks(controllerStartingRecheck);
        refreshPrivilegeButtons();
        if (state == AppPreferences.ControllerState.ACTIVE) {
            serviceButton.setText("Stop service");
            serviceButton.setContentDescription("Stop active gesture service");
            styleAction(serviceButton, MainHeaderStyle.Finish.STOP);
            modeStatusValue.setText(AppPreferences.getGestureMode(this).replace('_', ' '));
            modeStatusValue.setTextColor(PodUi.VIOLET);
            modeStatusDetail.setText("Custom gestures active");
            modeStatusDetail.setTextColor(PodUi.SECONDARY);
        } else if (state == AppPreferences.ControllerState.STARTING) {
            serviceButton.setText("Stop service");
            serviceButton.setContentDescription("Cancel service startup");
            styleAction(serviceButton, MainHeaderStyle.Finish.STARTING);
            modeStatusValue.setText("CONNECTING");
            modeStatusValue.setTextColor(PodUi.WARNING);
            modeStatusDetail.setText(privilege.describeState());
            modeStatusDetail.setTextColor(PodUi.SECONDARY);
            lifecycleHandler.postDelayed(
                    controllerStartingRecheck, CONTROLLER_START_RECHECK_MS);
        } else if (state == AppPreferences.ControllerState.NATIVE) {
            serviceButton.setText("Stop service");
            serviceButton.setContentDescription("Stop gesture service in Native Air Mouse mode");
            styleAction(serviceButton, MainHeaderStyle.Finish.STOP);
            modeStatusValue.setText("NATIVE AIR MOUSE");
            boolean fallback = AppPreferences.isNativeFallbackPending(this);
            modeStatusValue.setTextColor(fallback ? PodUi.WARNING : PodUi.BLUE);
            modeStatusDetail.setText(fallback
                    ? "Privilege lost · Native controls restored"
                    : "Gesture service ready");
            modeStatusDetail.setTextColor(PodUi.SECONDARY);
            if (!fallback) showFirstReady();
        } else {
            serviceButton.setText("Start service");
            serviceButton.setContentDescription("Start gesture service");
            styleAction(serviceButton, MainHeaderStyle.Finish.START);
            modeStatusValue.setText("SERVICE OFF");
            // With Shizuku or Root connected, a stopped service is why nothing responds: say so.
            boolean connected = privilege.isConnected();
            modeStatusValue.setTextColor(connected ? PodUi.WARNING : PodUi.SECONDARY);
            modeStatusDetail.setText(connected ? ServiceStatus.CARD_DETAIL : "Native Pod controls");
            modeStatusDetail.setTextColor(PodUi.SECONDARY);
        }
    }

    /** For a moment after the first setup the status card says that everything works. */
    private void showFirstReady() {
        if (firstReadyMode == null) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (firstReadyUntil == 0L) {
            firstReadyUntil = now + FIRST_READY_MS;
            lifecycleHandler.removeCallbacks(firstReadyOver);
            lifecycleHandler.postDelayed(firstReadyOver, FIRST_READY_MS);
            modeStatusValue.announceForAccessibility("Toolkit is ready");
        } else if (now >= firstReadyUntil) {
            firstReadyMode = null;
            return;
        }
        modeStatusValue.setText(ServiceStatus.READY);
        modeStatusValue.setTextColor(PodUi.SUCCESS);
        modeStatusDetail.setText(ServiceStatus.readyDetail(firstReadyMode));
    }

    private void reconcileStartingControllerState() {
        if (serviceButton == null
                || AppPreferences.getControllerState(this)
                != AppPreferences.ControllerState.STARTING
                || privilege == null
                || !privilege.isConnected()) {
            return;
        }
        privilege.getGestureControllerState((state, mode) -> {
            if (AppPreferences.getControllerState(this)
                    != AppPreferences.ControllerState.STARTING) return;
            AppPreferences.ControllerState resolved;
            if (state == RawPodInputController.STATE_ACTIVE) {
                resolved = AppPreferences.ControllerState.ACTIVE;
                try {
                    CircularGestureView.Mode.valueOf(mode);
                    AppPreferences.setGestureMode(this, mode);
                } catch (IllegalArgumentException | NullPointerException ignored) {}
            } else if (state == RawPodInputController.STATE_NATIVE) {
                resolved = AppPreferences.ControllerState.NATIVE;
            } else {
                // The controller service owns retries and its hard timeout. Leave the
                // honest STARTING state in place until that service resolves it.
                return;
            }
            AppPreferences.setControllerState(this, resolved);
            AppPreferences.setBootTargetState(this, resolved);
            android.util.Log.i("INAIRToolkit",
                    "Reconciled stale Starting UI from privileged helper state=" + resolved);
        });
    }

    private void styleAction(Button button,MainHeaderStyle.Finish finish) {
        button.setEnabled(true);
        button.setTextColor(PodUi.TEXT);
        MainHeaderStyle.apply(button,finish);
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.POST_NOTIFICATIONS}, 21);
        }
    }

    private void reconcileControllerState() {
        if (ControlOverlayService.isRunning()) return;
        AppPreferences.ControllerState state = AppPreferences.getControllerState(this);
        if (state == AppPreferences.ControllerState.STOPPED) return;
        AppPreferences.ControllerState target = state == AppPreferences.ControllerState.ACTIVE
                ? AppPreferences.ControllerState.ACTIVE
                : state == AppPreferences.ControllerState.NATIVE
                        ? AppPreferences.ControllerState.NATIVE
                        : AppPreferences.getBootTargetState(this);
        if (target != AppPreferences.ControllerState.ACTIVE) {
            target = AppPreferences.ControllerState.NATIVE;
        }
        ControlOverlayService.resumeController(this, target);
        android.util.Log.i("INAIRToolkit",
                "Reconnecting UI to persistent privileged controller in " + target + " mode");
    }
}
