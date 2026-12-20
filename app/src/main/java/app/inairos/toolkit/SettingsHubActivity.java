package app.inairos.toolkit;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.ContentObserver;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Secondary home for less-frequent settings, access repair, and documentation. */
public final class SettingsHubActivity extends ToolkitActivity {
    private enum Page { SETTINGS, PERMISSIONS, RESOURCES }
    private static final String STATE_PAGE = "settings_hub_page";
    private static final String STATE_SCROLL_Y = "settings_hub_scroll_y";

    private static final String VOICE_INTERACTION_SERVICE =
            "android.service.voice.VoiceInteractionService";

    private static final class AssistantOption {
        final String packageName;
        final String label;

        AssistantOption(String packageName, String label) {
            this.packageName = packageName;
            this.label = label;
        }
    }

    private LinearLayout pageHost;
    private LinearLayout startupCard;
    private ShizukuBootWatch startupWatch;
    private TextView pageTitle;
    private ScrollView pageScroll;
    private int pageScrollY;
    private final List<TextView> tabs = new ArrayList<>();
    private PrivilegeBridge privilege;
    // Use temporary distance on the Multi-window distance card. The slider moves the app windows open now and
    // nothing is saved. NONE: not read yet; READING: asked the helper; READ: openDistance holds its answer (NaN when
    // the windows can't be moved: not Multi-window, controls stopped or an older helper).
    private static final int OPEN_DISTANCE_NONE = 0, OPEN_DISTANCE_READING = 1, OPEN_DISTANCE_READ = 2;
    private boolean distanceTemporary;
    private int openDistanceState = OPEN_DISTANCE_NONE;
    private float openDistance = Float.NaN;
    private Page page = Page.SETTINGS;
    private PodUi.WindowClass renderedWindowClass;
    private boolean responsiveRebuildPending;
    private boolean activityResumed;
    private boolean notificationGrantBusy;
    private boolean nearbyGrantBusy;
    private boolean inairSettingBusy;
    private boolean inairReading;
    private boolean inairReadAgain;
    private boolean inairReadFailed;
    private InairSettings.Snapshot inairStatus;
    /** Custom fan speed and the fan's live reading (FanSpeed): {has a fan, chosen, duty, rpm, type}; null until read. */
    private int[] fanStatus;
    private boolean fanReading;
    /** The automation or heat rule running the fan now (null: none), read every few seconds while shown. */
    private PrivilegeBridge.FanController fanController;
    private boolean fanControllerReading;
    private final Runnable fanControllerPoll = this::readFanController;
    /** The fan's latest live reading {duty %, rpm, temperature} (FanLive), read every few seconds while it shows. */
    private int[] fanLive;
    private boolean fanLiveDisplay, fanLiveReading;
    private TextView fanLiveLine;
    private final FanLive.Tracker cardTracker = new FanLive.Tracker();
    private final Runnable fanLivePoll = this::readFanLiveForCard;
    /** The Custom fan speed popup while it's open: it reads on its own, so the card waits. */
    private AlertDialog fanDialog;
    private FanPanelRefresh fanPanelRefresh;
    private boolean fanSpeedBusy;
    private boolean darkThemeBusy;
    private int notificationGrantEpoch;
    private int appliedExternalUiGeneration;
    private int pendingExternalUiGeneration;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Runnable externalUiScaleRecovery = this::applyExternalUiScaleRecovery;
    private final Runnable privilegeListener = () -> {
        reloadInairSettings();
        refreshCurrentPage();
    };
    private final Runnable castStatusListener = this::refreshCurrentPage;
    private final Runnable inairSettingsChanged = this::reloadInairSettings;
    private final ContentObserver inairSettingsObserver = new ContentObserver(uiHandler) {
        @Override public void onChange(boolean selfChange) {
            uiHandler.removeCallbacks(inairSettingsChanged);
            uiHandler.postDelayed(inairSettingsChanged, 120);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        appliedExternalUiGeneration = ExternalUiScaleRecovery.currentGeneration();
        getWindow().setStatusBarColor(PodUi.BG);
        getWindow().setNavigationBarColor(PodUi.BG);
        privilege = PrivilegeBridge.get(this);
        privilege.addStateListener(privilegeListener);
        RemoteCastNotificationService.addStatusListener(castStatusListener);
        privilege.connectSelected(false);
        setContentView(buildContent());
        PodUi.immersive(getWindow().getDecorView());
        Page initialPage = Page.SETTINGS;
        // A settings search result names its tab.
        String requested = state == null && getIntent() != null
                ? getIntent().getStringExtra(SettingsSearch.EXTRA_HUB_PAGE) : null;
        if (requested != null) {
            for (Page candidate : Page.values()) if (candidate.name().equals(requested)) initialPage = candidate;
        }
        if (state != null) {
            int ordinal = state.getInt(STATE_PAGE, Page.SETTINGS.ordinal());
            if (ordinal >= 0 && ordinal < Page.values().length) {
                initialPage = Page.values()[ordinal];
            }
            pageScrollY = Math.max(0, state.getInt(STATE_SCROLL_Y, 0));
        }
        selectPage(initialPage);
    }

    @Override
    protected void onResume() {
        super.onResume();
        activityResumed = true;
        if (fanPanelRefresh != null) fanPanelRefresh.visible(true);
        if (InairSettings.supported()) {
            for (Uri uri : InairSettings.OBSERVED) {
                try {
                    getContentResolver().registerContentObserver(uri, false, inairSettingsObserver);
                } catch (SecurityException denied) {
                    // Entering the tab and explicit refresh still query the helper.
                }
            }
        }
        reloadInairSettings();
        PodUi.immersive(getWindow().getDecorView());
        refreshCurrentPage();
        scheduleExternalUiScaleRecovery();
    }

    @Override
    protected void onPause() {
        activityResumed = false;
        if (fanPanelRefresh != null) fanPanelRefresh.visible(false);
        if (InairSettings.supported()) {
            getContentResolver().unregisterContentObserver(inairSettingsObserver);
            uiHandler.removeCallbacks(inairSettingsChanged);
        }
        notificationGrantEpoch++; notificationGrantBusy = false;
        openDistanceState = OPEN_DISTANCE_NONE;  // The open windows may move while Toolkit is away.
        if (pageScroll != null) pageScrollY = pageScroll.getScrollY();
        uiHandler.removeCallbacks(externalUiScaleRecovery);
        uiHandler.removeCallbacks(fanControllerPoll);
        uiHandler.removeCallbacks(fanLivePoll);
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        if (pageScroll != null) pageScrollY = pageScroll.getScrollY();
        state.putInt(STATE_PAGE, page.ordinal());
        state.putInt(STATE_SCROLL_Y, pageScrollY);
        super.onSaveInstanceState(state);
    }

    @Override
    protected void onDestroy() {
        uiHandler.removeCallbacks(externalUiScaleRecovery);
        if (fanPanelRefresh != null) fanPanelRefresh.close();
        fanPanelRefresh = null;
        privilege.removeStateListener(privilegeListener);
        RemoteCastNotificationService.removeStatusListener(castStatusListener);
        super.onDestroy();
    }

    private void scheduleExternalUiScaleRecovery() {
        int generation = ExternalUiScaleRecovery.currentGeneration();
        if (generation <= appliedExternalUiGeneration) return;
        pendingExternalUiGeneration = generation;
        uiHandler.removeCallbacks(externalUiScaleRecovery);
        uiHandler.postDelayed(externalUiScaleRecovery, 450L);
    }

    private void applyExternalUiScaleRecovery() {
        if (!activityResumed || pendingExternalUiGeneration <= appliedExternalUiGeneration) {
            return;
        }
        if (pageScroll != null) pageScrollY = pageScroll.getScrollY();
        Page selectedPage = page;
        pageScroll = null;
        tabs.clear();
        setContentView(buildContent());
        PodUi.immersive(getWindow().getDecorView());
        selectPage(selectedPage);
        appliedExternalUiGeneration = pendingExternalUiGeneration;
        android.util.Log.i("INAIRToolkit",
                "Rebuilt Settings Hub after external INAIR display transition");
    }

    private View buildContent() {
        renderedWindowClass = PodUi.windowClass(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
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

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        int headerInset = renderedWindowClass == PodUi.WindowClass.PORTRAIT ? 18
                : renderedWindowClass == PodUi.WindowClass.WIDE ? 34 : 24;
        header.setPadding(PodUi.dp(this, headerInset), PodUi.dp(this, 12),
                PodUi.dp(this, headerInset), PodUi.dp(this, 10));
        header.setBackgroundColor(PodUi.SURFACE_RAISED);
        Button back = PodUi.backButton(this);
        back.setOnClickListener(view -> onBackPressed());
        header.addView(back, PodUi.backLayout(this));

        pageTitle = PodUi.text(this, "Settings", 22, PodUi.TEXT);
        pageTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        pageTitle.setGravity(Gravity.CENTER);
        header.addView(pageTitle, new LinearLayout.LayoutParams(
                0, PodUi.dp(this, 46), 1f));

        // No Home logo on the right; the back chevron already returns to the main page.
        // Settings, Permissions and Resources are one slim segmented control. When the window is wide
        // it sits in the top bar, centred on the page (like Automations' search); in portrait it goes under the title.
        boolean tabsInBar = renderedWindowClass != PodUi.WindowClass.PORTRAIT;
        LinearLayout strip = PodUi.segmentTrack(this, true);
        strip.setTag("settings-tab-track");
        addTab(strip, "Settings", Page.SETTINGS);
        addTab(strip, "Permissions", Page.PERMISSIONS);
        addTab(strip, "Resources", Page.RESOURCES);
        strip.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right - left != oldRight - oldLeft) view.post(() -> PodUi.fitOneLine(tabs, 14f, 6));
        });
        FrameLayout slot = null;
        if (tabsInBar) {
            slot = new FrameLayout(this);
            slot.setTag("settings-tab-slot");
            LinearLayout.LayoutParams slotParams = new LinearLayout.LayoutParams(-2, -2);
            slotParams.setMarginStart(PodUi.dp(this, 16));
            header.addView(slot, slotParams);
            slot.addView(strip, new FrameLayout.LayoutParams(PodUi.dp(this, tabsWidthDp()), -2,
                    Gravity.CENTER_VERTICAL | Gravity.END));
        }
        View pageHeader = PodUi.pageHeader(this, header, back, pageTitle,
                "Manage Toolkit settings, permissions, and resources");
        root.addView(pageHeader, new LinearLayout.LayoutParams(-1, -2));
        if (tabsInBar) {
            // The tabs already say what the subtitle did, and it would run into them.
            View subtitle = pageHeader.findViewWithTag("toolkit-page-subtitle");
            if (subtitle != null) subtitle.setVisibility(View.GONE);
            FrameLayout tabSlot = slot;
            header.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                    view.post(() -> centerTabs(header, tabSlot, strip)));
        } else {
            LinearLayout holder = new LinearLayout(this);
            holder.setPadding(PodUi.dp(this, headerInset), PodUi.dp(this, 2),
                    PodUi.dp(this, headerInset), PodUi.dp(this, 2));
            holder.addView(strip, new LinearLayout.LayoutParams(-1, -2));
            root.addView(holder, new LinearLayout.LayoutParams(-1, -2));
        }
        PodUi.addFixedSectionGap(root);

        pageHost = new LinearLayout(this);
        pageHost.setOrientation(LinearLayout.VERTICAL);
        root.addView(pageHost, new LinearLayout.LayoutParams(-1, 0, 1f));
        return root;
    }

    private void addTab(LinearLayout strip, String label, Page target) {
        TextView tab = PodUi.text(this, label, 14f, PodUi.SECONDARY);
        tab.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        tab.setMaxLines(1);
        tab.setTextColor(PodUi.segmentText());
        // A pill drawn 34 dp tall inside the slim track; the tap target is the full 48 dp row.
        tab.setBackground(PodUi.trackSegmentBackground(this, 17, 7));
        tab.setDefaultFocusHighlightEnabled(false);
        tab.setClickable(true);
        tab.setFocusable(true);
        tab.setOnClickListener(view -> selectPage(target));
        tab.setTag(target);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, PodUi.dp(this, 48), 1f);
        if (!tabs.isEmpty()) params.setMarginStart(PodUi.dp(this, 2));
        strip.addView(tab, params);
        tabs.add(tab);
    }

    /** The tabs' width in the top bar: three readable segments, a little wider in widescreen. */
    private int tabsWidthDp() {
        return renderedWindowClass == PodUi.WindowClass.WIDE ? 480 : 420;
    }

    /**
     * Centres the tabs on the page in the top bar, narrowing them when they would come closer than 24 dp to
     * the title (the same rule as Automations' search).
     */
    private void centerTabs(LinearLayout row, FrameLayout slot, View tabsView) {
        if (row.getWidth() == 0 || !(slot.getLayoutParams() instanceof LinearLayout.LayoutParams slotParams)) return;
        int center = row.getWidth() / 2;
        int width = PodUi.dp(this, tabsWidthDp());
        int titleEnd = pageTitle.getLeft() + pageTitle.getPaddingLeft()
                + (int) Math.ceil(pageTitle.getPaint().measureText(pageTitle.getText().toString()));
        if (pageTitle.getParent() instanceof View box) titleEnd += box.getLeft();
        width = Math.max(PodUi.dp(this, 300), Math.min(width, 2 * (center - titleEnd - PodUi.dp(this, 24))));
        int end = Math.max(0, row.getWidth() - row.getPaddingRight() - center - width / 2);
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) tabsView.getLayoutParams();
        if (slotParams.getMarginEnd() == end && params.width == width) return;
        slotParams.setMarginEnd(end);
        slot.setLayoutParams(slotParams);
        params.width = width;
        tabsView.setLayoutParams(params);
    }

    private void selectPage(Page selected) {
        if (page != selected) {
            pageScrollY = 0;
            pageScroll = null;
        }
        page = selected;
        pageTitle.setText(selected == Page.SETTINGS ? "Settings"
                : selected == Page.PERMISSIONS ? "Permissions" : "Resources");
        for (TextView tab : tabs) tab.setSelected(tab.getTag() == selected);
        reloadInairSettings();
        refreshCurrentPage();
    }

    void refreshCurrentPage() {
        if (pageHost == null) return;
        runOnUiThread(() -> {
            if (pageScroll != null) pageScrollY = pageScroll.getScrollY();
            View focused = pageHost.isInTouchMode() ? null : pageHost.findFocus();
            Object focusTag = focused == null ? null : focused.getTag();
            pageScroll = null;
            startupCard = null;
            pageHost.removeAllViews();
            View newPage = page == Page.SETTINGS ? buildSettingsPage()
                    : page == Page.PERMISSIONS ? buildPermissionsPage() : buildResourcesPage();
            pageHost.addView(newPage, new LinearLayout.LayoutParams(-1, -1));
            if ("settings-start-on-boot".equals(focusTag) || "pod-startup-row".equals(focusTag)
                    || "resources-security-guide".equals(focusTag) || "resources-licenses".equals(focusTag)
                    || "permissions-security-guide".equals(focusTag)) {
                // Restore the focused entry after the refreshed rows have been laid out.
                newPage.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                    @Override public void onLayoutChange(View view, int left, int top, int right, int bottom,
                            int oldLeft, int oldTop, int oldRight, int oldBottom) {
                        view.removeOnLayoutChangeListener(this);
                        View replacement = view.findViewWithTag(focusTag);
                        if (view.getParent() == pageHost && !view.isInTouchMode() && replacement != null)
                            replacement.requestFocus();
                    }
                });
            }
            ScrollView restoredScroll = pageScroll;
            if (restoredScroll != null && pageScrollY > 0) {
                restoredScroll.post(() -> restoredScroll.scrollTo(0, pageScrollY));
            }
        });
    }

    private static final int CARD_BOTTOM_DP = 14;
    private static final int PERMISSION_ROW_INSET_DP = 8;

    /** A centered final action already supplies the bottom gap inside its tap target.
     * A permission footer supplies its own row padding below its status. */
    private LinearLayout finishRowCard(LinearLayout card, int includedInsetDp) {
        card.setPaddingRelative(card.getPaddingStart(), card.getPaddingTop(), card.getPaddingEnd(),
                Math.max(0, card.getPaddingBottom() - PodUi.dp(this, includedInsetDp)));
        return card;
    }

    private void refreshStartupRow() {
        if (startupCard == null) return;
        LinearLayout row = startupCard.findViewWithTag("pod-startup-row");
        String method = WidgetStartupControls.methodLabel(this);
        TextView label = row.findViewWithTag("pod-startup-method");
        label.setText(method);
        row.setContentDescription(WidgetStartupControls.DECK_TITLE + " \u00b7 " + method);
        TextView hint = startupCard.findViewWithTag("pod-startup-hint");
        String message = WidgetStartupControls.hint(this);
        hint.setText(message);
        hint.setTextColor(WidgetStartupControls.needsAttention(this) ? PodUi.WARNING : PodUi.SECONDARY);
        hint.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
        startupWatch.refreshed(WidgetStartupControls.followsManager(this));
    }

    private View buildSettingsPage() {
        LinearLayout content = pageContent();
        // First, the overview of every setting (search, what changed, what's hidden by default).
        LinearLayout all = card(AllSettingsCatalog.TITLE,
                "Every setting in one place: search it, see what you changed and what's hidden by default.");
        all.addView(navRow("Browse all settings", "", PodUi.SECONDARY,
                view -> startActivity(new Intent(this, AllSettingsActivity.class))), rowParams(8));
        content.addView(finishRowCard(all, CARD_BOTTOM_DP), cardParams(12));
        LinearLayout startup = card("Startup & recovery",
                "Keep Toolkit available after the Pod restarts, even when no external display is connected.");
        android.widget.Switch startOnBoot = new android.widget.Switch(this);
        startOnBoot.setTag("settings-start-on-boot");
        startOnBoot.setText("Start on boot");
        styleSwitchRow(startOnBoot);
        startOnBoot.setChecked(AppPreferences.isStartOnBootEnabled(this));
        startOnBoot.setOnCheckedChangeListener((view, checked) -> {
            AppPreferences.setStartOnBootEnabled(this, checked);
            refreshStartupRow();
        });
        startup.addView(startOnBoot, rowParams(8));
        String startupMethod = WidgetStartupControls.methodLabel(this);
        LinearLayout podStartup = navRow("Pod widget startup", startupMethod,
                PodUi.CYAN, view -> WidgetStartupControls.show(this, this::refreshStartupRow));
        podStartup.setTag("pod-startup-row");
        // The method label is the row's second child (after the title block) when there is one.
        podStartup.getChildAt(1).setTag("pod-startup-method");
        startup.addView(podStartup, rowParams(0));
        TextView hint = bodyText("");
        hint.setTag("pod-startup-hint");
        startup.addView(hint, lp(-1, -2, 4));
        startupCard = startup;
        startupWatch = new ShizukuBootWatch(startup, this::refreshStartupRow);
        refreshStartupRow();
        content.addView(startup, cardParams(12));

        LinearLayout backups = card("Backup, restore & reset",
                "Back up settings, restore them, or reset preferences.");
        backups.addView(navRow("Manage settings & backups", "", PodUi.SECONDARY,
                view -> startActivity(new Intent(this, BackupRestoreActivity.class))), rowParams(8));
        content.addView(finishRowCard(backups, CARD_BOTTOM_DP), cardParams(12));
        content.addView(hapticCard(), cardParams(12));
        if (InairSettings.supported()) content.addView(inairSettingsCard(), cardParams(12));
        content.addView(androidPagesCard(), cardParams(12));

        content.addView(windowBehaviorCard(), cardParams(12));

        content.addView(distanceCard(), cardParams(12));

        LinearLayout automations = card(PerAppAutomationsActivity.TITLE,
                "Set what happens when an app opens.");
        TextView openAutomations = PodUi.textLink(this, "Open Automations", "Open Automations");
        openAutomations.setOnClickListener(
                view -> startActivity(new Intent(this, PerAppAutomationsActivity.class)));
        openAutomations.setTag("automation-settings-entry");
        openAutomations.setMinHeight(PodUi.dp(this, 48));
        LinearLayout.LayoutParams openParams = new LinearLayout.LayoutParams(-2, -2);
        openParams.topMargin = PodUi.dp(this, 8);
        openParams.gravity = Gravity.CENTER_HORIZONTAL;
        automations.addView(openAutomations, openParams);
        content.addView(finishRowCard(automations, CARD_BOTTOM_DP), cardParams(11));

        // Two columns start with the two short one-link cards side by side: All settings | Backup, restore & reset,
        // then Haptic strength | Startup & recovery.
        return wrapPage(content, null, 0, 2, 3, 1);
    }


    /** Compact haptic strength: a slate header with its help, then the four saved strength stops. */
    private LinearLayout hapticCard() {
        String titleLabel = "Haptic strength";
        LinearLayout card = card(titleLabel, null);
        card.setTag("settings-haptic-card");
        LinearLayout strip = (LinearLayout) card.getChildAt(0);
        strip.getChildAt(0).setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        WidgetHelpIcon help = new WidgetHelpIcon(this);
        help.setTag("settings-haptic-help");
        help.setContentDescription("Haptic strength help");
        help.setTooltipText("Haptic strength help");
        help.setOnClickListener(view -> ToolkitDialog.builder(this)
                .setTitle(titleLabel)
                .setMessage("Controls how strongly the Pod vibrates for Toolkit taps and gestures. "
                        + "Tap Low, Medium, or High to feel a sample. Off turns off Toolkit vibration.")
                .setPositiveButton("Done", null)
                .show());
        // The icon's tap area reaches past the strip's padding so the strip keeps its height.
        LinearLayout.LayoutParams helpParams = new LinearLayout.LayoutParams(PodUi.dp(this, 48), PodUi.dp(this, 48));
        helpParams.topMargin = helpParams.bottomMargin = -PodUi.dp(this, 8);
        strip.addView(help, helpParams);

        AppPreferences.HapticStrength[] values = AppPreferences.HapticStrength.values();
        String[] labels = new String[values.length];
        for (int i = 0; i < values.length; i++) labels[i] = values[i].label;
        RadioStops stops = new RadioStops(this, labels, -1, false, true,
                index -> selectHapticStrength(values[index]));
        stops.setTag("settings-haptic-levels");
        stops.setChecked(AppPreferences.getHapticStrength(this).ordinal());
        card.addView(stops, lp(-1, -2, 0));
        return card;
    }

    private void selectHapticStrength(AppPreferences.HapticStrength choice) {
        AppPreferences.setHapticStrength(this, choice);
        ControlOverlayService.refreshFeedbackPolicy(this);
        if (choice != AppPreferences.HapticStrength.OFF) HapticEngine.perform(this, HapticEngine.ACTION);
    }

    private View inairSettingsCard() {
        return inairSettingsCard(inairStatus, privilege.isConnected());
    }

    private View inairSettingsCard(InairSettings.Snapshot status, boolean connected) {
        LinearLayout section = card(InairSettings.TITLE, null);
        if (status == null) {
            if (!connected) {
                section.addView(bodyText("Connect Shizuku or Root to load INAIR settings."), lp(-1, -2, 4));
            } else if (inairReadFailed && !inairReading) {
                section.addView(navRow("Retry reading INAIR settings", "", PodUi.SECONDARY, view -> {
                    reloadInairSettings();
                    refreshCurrentPage();
                }), rowParams(4));
            } else {
                section.addView(bodyText("Reading INAIR settings…"), lp(-1, -2, 4));
            }
            section.addView(inairPageButtons(), lp(-1, -2, 10));
            return section;
        }
        boolean editable = connected && !inairSettingBusy && !inairReading;
        if (InairSettings.trackingMode(status.dof())) {
            section.addView(inairSwitch("AR Space", InairSettings.AR_SPACE, status.arSpace(),
                    status.dof(), editable), rowParams(4));
            if (status.arSpace() && status.background() >= 0) {
                android.widget.CheckBox background = new android.widget.CheckBox(this);
                background.setTag("inair-keep-background-checkbox");
                background.setText(R.string.xr_keep_background_visible);
                background.setTextColor(PodUi.TEXT);
                background.setButtonTintList(new android.content.res.ColorStateList(new int[][]{
                        {-android.R.attr.state_enabled}, {android.R.attr.state_checked}, {}},
                        new int[]{PodUi.DISABLED_TEXT, PodUi.ACTIVE, PodUi.SECONDARY}));
                background.setMinHeight(PodUi.dp(this, 48));
                background.setPaddingRelative(PodUi.dp(this, 8), 0, PodUi.dp(this, 10), 0);
                background.setBackground(rowBackground(false));
                PodUi.checkHalo(background);  // Hover shows only the box's halo
                background.setChecked(status.background() > 0);
                background.setEnabled(editable);
                background.setOnCheckedChangeListener((view, on) ->
                        changeInairSetting(InairSettings.AR_BACKGROUND, on ? 1 : 0, status.dof()));
                LinearLayout.LayoutParams indent = rowParams(0);
                indent.setMarginStart(indent.getMarginStart() + PodUi.dp(this, 16));
                section.addView(background, indent);
            }
            section.addView(inairSwitch("Edge Fade Effect", InairSettings.EDGE_FADE, status.edgeFade(),
                    status.dof(), editable), rowParams(0));
        } else {
            section.addView(bodyText(status.xrSupported()
                    ? "Switch to 3DoF or 6DoF for AR Space and Edge Fade Effect."
                    : "Connect supported AR glasses and enable tracking for AR Space and Edge Fade Effect."),
                    lp(-1, -2, 4));
        }
        if (status.background() == 2 && (!status.arSpace() || !InairSettings.trackingMode(status.dof()))) {
            section.addView(navRow("Restore immersion settings", "", PodUi.SECONDARY, editable
                    ? view -> changeInairSetting(InairSettings.RESTORE_IMMERSION, 0, status.dof()) : null), rowParams(0));
        }
        if (status.hasFan()) {
            // One list for the fan: Auto, Silent, Custom (a steady speed or a curve) or Off. While an automation or
            // the heat rule runs the fan, the row is greyed out and says which.
            int custom = fanStatus == null ? -1 : fanStatus[1];
            boolean curve = FanCurve.curveIn(fanStatus) != null;
            String label = fanSpeedBusy ? "Applying…" : fanModeLabel(status.fanMode(), custom, curve);
            PrivilegeBridge.FanController running = fanController;
            String note = fanNote(running);
            boolean ready = editable && running == null && !fanSpeedBusy && (status.fanMode() != 0 || fanStatus != null);
            LinearLayout mode = listRow("Fan mode", note, label, running != null ? FAN_LOCKED : PodUi.SECONDARY,
                    running != null ? FAN_LOCKED : PodUi.TEXT, PodUi.WARNING, ready ? view -> showInairFanMode(status) : null);
            mode.setTag("inair-fan-mode");
            // The fan's live reading under its name, kept current while the card shows (FanLive).
            String now = fanCardText();
            TextView liveLine = PodUi.readingText(this, now == null ? "" : now,
                    renderedWindowClass == PodUi.WindowClass.PORTRAIT ? 12f : 12.5f, PodUi.SECONDARY);
            liveLine.setTag("inair-fan-live");
            liveLine.setVisibility(now == null ? View.GONE : View.VISIBLE);
            ((LinearLayout) mode.getChildAt(0)).addView(liveLine, lp(-1, -2, 2));
            fanLiveLine = liveLine;
            scheduleFanLive();
            if (running != null) {
                // Clearly off: the name and value faded; the amber note says why.
                mode.setEnabled(false);
                mode.setContentDescription("Fan mode, " + label + ", unavailable. " + note);
            }
            section.addView(mode, rowParams(0));
        }
        if (inairSettingBusy || !connected) {
            section.addView(bodyText(inairSettingBusy ? "Applying…" : "Connect Shizuku or Root to make changes."),
                    lp(-1, -2, 4));
        }
        section.addView(inairPageButtons(), lp(-1, -2, 10));
        return section;
    }

    static final String INAIR_SOUND_BUTTON = "Display & Sound", INAIR_GENERAL_BUTTON = "General";
    /** INAIR's General page (DPLanguageSettingsActivity → DPSystemDashboardFragment), tested on the Pod 2026-11-26. */
    static final String INAIR_GENERAL_ACTION = "android.settings.LANGUAGE_SETTINGS";

    /**
     * INAIR's own Display & Sound and General pages, one tap from this card, side by side (stacked when
     * narrow). They open INAIR Settings itself, so they work without Shizuku or Root.
     */
    private View inairPageButtons() {
        Button sound = PodUi.pageButton(this, INAIR_SOUND_BUTTON, false);
        sound.setTag("inair-open-display-sound");
        sound.setContentDescription("Open INAIR Display & Sound settings");
        sound.setOnClickListener(view -> openInairPage(Settings.ACTION_SOUND_SETTINGS, INAIR_SOUND_BUTTON));
        Button general = PodUi.pageButton(this, INAIR_GENERAL_BUTTON, false);
        general.setTag("inair-open-general");
        general.setContentDescription("Open INAIR General settings");
        general.setOnClickListener(view -> openInairPage(INAIR_GENERAL_ACTION, INAIR_GENERAL_BUTTON));
        for (Button button : new Button[]{sound, general}) {
            button.setMinHeight(PodUi.dp(this, 44));
            button.setMinimumHeight(PodUi.dp(this, 44));
        }
        DistanceChoices row = new DistanceChoices(sound, general, PodUi.dp(this, 150));
        row.setTag("inair-page-buttons");
        return row;
    }

    private void openInairPage(String action, String name) {
        try {
            startActivity(new Intent(action).setPackage("com.android.settings"));
        } catch (android.content.ActivityNotFoundException | SecurityException unavailable) {
            Toast.makeText(this, "Open INAIR Settings → " + name + ".", Toast.LENGTH_LONG).show();
        }
    }

    private void reloadInairSettings() {
        if (!activityResumed || page != Page.SETTINGS || !InairSettings.supported()) return;
        if (inairSettingBusy || inairReading) {
            inairReadAgain = true;
            return;
        }
        inairReadAgain = false;
        if (!privilege.isConnected()) {
            inairStatus = null;
            inairReadFailed = false;
            return;
        }
        inairReading = true;
        privilege.readInairSettings(result -> {
            inairReading = false;
            if (!activityResumed || page != Page.SETTINGS || isFinishing()) return;
            inairStatus = result;
            inairReadFailed = result == null;
            if (result != null && result.hasFan()) {
                readFanStatus();
                readFanController();
            }
            if (inairReadAgain) reloadInairSettings();
            refreshCurrentPage();
        });
    }

    private View inairSwitch(String title, int setting, boolean checked, int dof, boolean editable) {
        android.widget.Switch control = new android.widget.Switch(this);
        control.setText(title);
        styleSwitchRow(control);
        control.setChecked(checked);
        control.setEnabled(editable);
        control.setOnCheckedChangeListener((view, on) -> changeInairSetting(setting, on ? 1 : 0, dof));
        return control;
    }

    /** Fan mode's name and value while an automation or the heat rule runs the fan. */
    static final int FAN_LOCKED = Color.rgb(78, 84, 92);

    /** The Fan mode list's choices, in order. Custom is INAIR's Default (Auto) mode with Toolkit's speeds. */
    static final String[] FAN_CHOICES = {InairSettings.FAN_AUTO_CHOICE, "Silent", FanSpeed.CUSTOM, "Off"};
    static final int CHOICE_DEFAULT = 0, CHOICE_SILENT = 1, CHOICE_CUSTOM = 2, CHOICE_OFF = 3;

    /** "Auto", "Silent", "Custom 30%", "Off" or "Unknown". */
    static String fanModeLabel(int mode, int custom) {
        return fanModeLabel(mode, custom, false);
    }

    /** The same, with "Custom · By temperature" while a curve is set. */
    static String fanModeLabel(int mode, int custom, boolean curve) {
        if (mode < 0 || mode >= InairSettings.FAN_LABELS.size()) return "Unknown";
        if (mode == 0 && curve) return FanCurve.ROW_VALUE;
        if (mode == 0 && FanSpeed.valid(custom)) return FanSpeed.label(custom);
        return InairSettings.FAN_LABELS.get(mode);
    }

    /** Which list choice is showing now. */
    static int fanChoice(int mode, int custom) {
        return fanChoice(mode, custom, false);
    }

    static int fanChoice(int mode, int custom, boolean curve) {
        return mode == 1 ? CHOICE_SILENT : mode == 2 ? CHOICE_OFF
                : FanSpeed.valid(custom) || curve ? CHOICE_CUSTOM : CHOICE_DEFAULT;
    }

    /** The amber line under Fan mode while something else runs the fan. */
    private String fanNote(PrivilegeBridge.FanController running) {
        if (running == null) return null;
        return running.heat() ? "Set by the heat rule until the Pod cools"
                : "Set by the " + appName(running.owner()) + " automation until the app closes";
    }

    private String appName(String pkg) {
        try {
            android.content.pm.PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Exception missing) {
            return pkg;
        }
    }

    /** Asks the helper what runs the fan, then again every few seconds while the Settings page shows. */
    private void readFanController() {
        uiHandler.removeCallbacks(fanControllerPoll);
        if (fanControllerReading || !activityResumed || page != Page.SETTINGS || inairStatus == null
                || !inairStatus.hasFan()) return;
        fanControllerReading = true;
        privilege.readFanController(controller -> {
            fanControllerReading = false;
            if (!activityResumed || page != Page.SETTINGS || isFinishing()) return;
            boolean changed = !java.util.Objects.equals(controller, fanController);
            fanController = controller;
            if (changed) refreshCurrentPage();
            uiHandler.postDelayed(fanControllerPoll, FAN_CONTROLLER_POLL_MS);
        });
    }
    static final long FAN_CONTROLLER_POLL_MS = 3000;

    /** The card's "Now:" line from the latest reading (live, else the status), or null before any. */
    private String fanCardText() {
        int[] reading = fanLive != null ? fanLive : fanStatus == null ? null
                : new int[]{fanStatus[2], fanStatus[3], FanCurve.temperatureIn(fanStatus)};
        if (reading == null) return null;
        if (fanLive == null) fanLiveDisplay = FanLive.displayConnected(this);
        int state = cardTracker.state(reading[0], reading[1], fanLiveDisplay, android.os.SystemClock.elapsedRealtime());
        return FanLive.cardLine(FanLive.temperature(reading[2], FanHeatRule.fahrenheit()), state, reading[0], reading[1]);
    }

    private void showFanLiveLine() {
        TextView line = fanLiveLine;
        String now = fanCardText();
        if (line == null || now == null) return;
        line.setText(now);
        line.setVisibility(View.VISIBLE);
    }

    /** Starts the card's reading unless one is already due. */
    private void scheduleFanLive() {
        if (!fanLiveReading && !uiHandler.hasCallbacks(fanLivePoll))
            uiHandler.postDelayed(fanLivePoll, fanLive == null ? 0 : FanLive.POLL_MS);
    }

    /**
     * Reads the fan every few seconds while the card's line is on screen: two quick questions to INAIR's fan service
     * and its temperature, no setting reads. Skipped while the line is scrolled away or the popup reads on its own.
     */
    private void readFanLiveForCard() {
        uiHandler.removeCallbacks(fanLivePoll);
        if (!activityResumed || page != Page.SETTINGS || inairStatus == null || !inairStatus.hasFan()) return;
        TextView line = fanLiveLine;
        boolean shown = line != null && line.isAttachedToWindow() && line.getGlobalVisibleRect(new android.graphics.Rect())
                && (fanDialog == null || !fanDialog.isShowing());
        if (!shown || fanLiveReading || !privilege.isConnected()) {
            uiHandler.postDelayed(fanLivePoll, FanLive.POLL_MS);
            return;
        }
        fanLiveReading = true;
        android.content.Context app = getApplicationContext();
        Thread reader = new Thread(() -> {
            int[] live = PrivilegeBridge.get(app).readFanLive();
            boolean display = FanLive.displayConnected(app);
            runOnUiThread(() -> {
                fanLiveReading = false;
                if (isFinishing() || isDestroyed()) return;
                if (live != null) {
                    fanLive = live;
                    fanLiveDisplay = display;
                    showFanLiveLine();
                }
                if (activityResumed && page == Page.SETTINGS) uiHandler.postDelayed(fanLivePoll, FanLive.POLL_MS);
            });
        }, "ToolkitFanCardLive");
        reader.setDaemon(true);
        reader.start();
    }

    private void showInairFanMode(InairSettings.Snapshot status) {
        int custom = fanStatus == null ? -1 : fanStatus[1];
        boolean curve = FanCurve.curveIn(fanStatus) != null;
        int now = fanChoice(status.fanMode(), custom, curve);
        ToolkitDialog.builder(this).setTitle("Fan mode")
                .setSingleChoiceItems(FAN_CHOICES, now, (dialog, choice) -> {
                    dialog.dismiss();
                    if (choice == CHOICE_CUSTOM) {
                        showFanSpeed(status);
                        return;
                    }
                    if (choice == now) return;
                    Runnable apply = () -> {
                        // Leaving Custom puts INAIR's own speeds and points back; then the mode.
                        if (FanSpeed.valid(custom) || curve) applyFanSpeed(0);
                        int mode = choice == CHOICE_SILENT ? 1 : choice == CHOICE_OFF ? 2 : 0;
                        if (mode != status.fanMode()) changeInairSetting(InairSettings.FAN_MODE, mode, status.dof());
                    };
                    if (choice == CHOICE_DEFAULT) {
                        apply.run();
                        return;
                    }
                    ToolkitDialog.builder(this)
                            .setTitle(choice == CHOICE_SILENT ? "Use Silent fan mode?" : "Turn the fan off?")
                            .setMessage((choice == CHOICE_SILENT
                                    ? "Silent mode reduces cooling and stays selected until you change it."
                                    : "Turning the fan off reduces cooling. It stays off until you change the mode.")
                                    + (FanHeatRule.on(this) == 0 ? "\n\n" + FanHeatRule.SILENT_HINT : ""))
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Apply", (confirmation, which) -> apply.run())
                            .show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Reads the chosen fan speed and the live reading off the main thread (about 2 s: INAIR measures the rpm). */
    private void readFanStatus() {
        if (fanReading || !privilege.isConnected()) return;
        fanReading = true;
        android.content.Context app = getApplicationContext();
        Thread reader = new Thread(() -> {
            int[] status = PrivilegeBridge.get(app).readFanStatus();
            runOnUiThread(() -> {
                fanReading = false;
                if (isFinishing() || isDestroyed()) return;
                fanStatus = status;
                if (activityResumed && page == Page.SETTINGS) refreshCurrentPage();
            });
        }, "ToolkitFanStatus");
        reader.setDaemon(true);
        reader.start();
    }

    /**
     * Fan mode → Custom: Same speed (one steady speed, FanSpeed.MIN..MAX) or, with helper 1120, By temperature (a curve,
     * FanCurve), with the fan's live reading. Apply also picks Auto.
     */
    AlertDialog showFanSpeed(InairSettings.Snapshot inair) {
        int[] status = fanStatus;
        if (status == null) return null;
        boolean estimate = status[4] == 1;  // Measured on this fan type only
        boolean curves = status.length >= FanCurve.STATUS_LENGTH;  // The helper can set a curve
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = PodUi.dp(this, 22);
        body.setPadding(pad, PodUi.dp(this, 6), pad, PodUi.dp(this, 4));
        boolean[] byTemperature = {curves && FanCurve.curveIn(status) != null};
        Runnable[] switcher = new Runnable[1];
        DrawerTabs tabs = null;
        TextView hint = null;
        if (curves) {
            tabs = new DrawerTabs(this, new String[]{FanCurve.SAME_TAB, FanCurve.TEMP_TAB},
                    new String[]{"fan-speed-tab-same", "fan-speed-tab-temperature"},
                    new String[]{FanCurve.SAME_TAB, FanCurve.TEMP_TAB}, value -> {
                        byTemperature[0] = value == 1;
                        if (switcher[0] != null) switcher[0].run();
                    });
            tabs.setTag("fan-speed-tabs");
            tabs.setGravity(Gravity.CENTER);
            body.addView(tabs, lp(-1, -2, 0));
            hint = PodUi.text(this, "", 13f, PodUi.SECONDARY);
            hint.setTag("fan-speed-tab-hint");
            hint.setGravity(Gravity.CENTER);
            body.addView(hint, lp(-1, -2, 2));
        }
        LinearLayout same = new LinearLayout(this);
        same.setOrientation(LinearLayout.VERTICAL);
        same.setTag("fan-speed-same");
        TextView value = PodUi.readingText(this, "", 14f, PodUi.TEXT);
        value.setTag("fan-speed-value");
        same.addView(value, lp(-1, -2, 6));
        android.widget.SeekBar slider = new android.widget.SeekBar(this);
        slider.setTag("fan-speed-slider");
        slider.setMax(FanSpeed.MAX - FanSpeed.MIN);
        slider.setProgress((FanSpeed.valid(status[1]) ? status[1] : 30) - FanSpeed.MIN);
        slider.setProgressTintList(android.content.res.ColorStateList.valueOf(PodUi.ACTIVE));
        slider.setThumbTintList(android.content.res.ColorStateList.valueOf(PodUi.ACTIVE));
        slider.setMinimumHeight(PodUi.dp(this, 44));
        same.addView(slider, lp(-1, -2, 2));
        body.addView(same, lp(-1, -2, 0));
        FanCurveEditor editor = curves ? new FanCurveEditor(this, FanCurve.startIn(status),
                FanCurve.ownIn(status, true), estimate, FanHeatRule.fahrenheit()) : null;
        // The live reading, pinned under the title on both tabs (FanLive): the latest one the card read, else the status.
        int[] first = fanLive != null ? fanLive : new int[]{status[2], status[3], FanCurve.temperatureIn(status)};
        boolean fahrenheit = FanHeatRule.fahrenheit();
        FanLive.Tracker tracker = new FanLive.Tracker();
        FanLive.Panel panel = new FanLive.Panel(this);
        panel.setTag("fan-speed-live");
        panel.set(FanLive.temperature(first[2], fahrenheit), tracker.state(first[0], first[1],
                FanLive.displayConnected(this), android.os.SystemClock.elapsedRealtime()), first[0], first[1]);
        if (editor != null) {
            editor.setTemperature(first[2]);
            editor.setLoadLevels(FanCurve.levelsLine(FanCurve.loadsIn(status)));
            body.addView(editor, lp(-1, -2, 4));
            body.addView(editor.extras(), lp(-1, -2, 8));
        }
        TextView notes = bodyText(FanSpeed.LIMIT_NOTE + "\n\n" + FanSpeed.DEFAULT_NOTE + "\n\n" + FanSpeed.STAYS_NOTE);
        notes.setTag("fan-speed-notes");
        body.addView(notes, lp(-1, -2, 12));
        TextView curveNotes = curves ? bodyText("") : null;
        if (curveNotes != null) {
            curveNotes.setText(HelpText.of(this, FanCurve.READING_NOTE + "\n\n" + FanCurve.AUTO_NOTE + "\n\n"
                    + FanSpeed.STAYS_NOTE.replace("Your speed", "Your curve")));
            curveNotes.setTag("fan-curve-notes");
            body.addView(curveNotes, lp(-1, -2, 12));
        }
        Runnable show = () -> value.setText(FanSpeed.choice(slider.getProgress() + FanSpeed.MIN, estimate));
        slider.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar bar, int progress, boolean user) { show.run(); }
            @Override public void onStartTrackingTouch(android.widget.SeekBar bar) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar bar) {}
        });
        show.run();
        TextView tabHint = hint;
        Runnable switchTab = () -> {
            boolean temperature = byTemperature[0];
            same.setVisibility(temperature ? View.GONE : View.VISIBLE);
            notes.setVisibility(temperature ? View.GONE : View.VISIBLE);
            if (editor != null) {
                editor.setVisibility(temperature ? View.VISIBLE : View.GONE);
                editor.extras().setVisibility(temperature ? View.VISIBLE : View.GONE);
            }
            if (curveNotes != null) curveNotes.setVisibility(temperature ? View.VISIBLE : View.GONE);
            if (tabHint != null) tabHint.setText(temperature ? FanCurve.TEMP_HINT : FanCurve.SAME_HINT);
        };
        if (tabs != null) tabs.select(byTemperature[0] ? 1 : 0);
        switcher[0] = switchTab;
        switchTab.run();
        body.setTag("fan-speed-body");
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(body);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams panelParams = new LinearLayout.LayoutParams(-1, -2);
        panelParams.setMargins(pad, PodUi.dp(this, 8), pad, PodUi.dp(this, 6));
        content.addView(panel, panelParams);
        content.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
        AlertDialog dialog = ToolkitDialog.builder(this).setTitle(FanSpeed.TITLE).setView(content)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Apply", (d, which) -> {
                    if (editor != null && byTemperature[0]) applyFanCurve(editor.curve());
                    else applyFanSpeed(slider.getProgress() + FanSpeed.MIN);
                    // Custom is Auto with Toolkit's speeds: under Silent or Off the fan wouldn't use them.
                    if (inair != null && inair.fanMode() > 0)
                        changeInairSetting(InairSettings.FAN_MODE, 0, inair.dof());
                })
                .show();
        if (fanPanelRefresh != null) fanPanelRefresh.close();
        fanDialog = dialog;
        android.content.Context app = getApplicationContext();
        FanPanelRefresh refresh = new FanPanelRefresh(uiHandler, () -> {
            int[] now = PrivilegeBridge.get(app).readFanLive();
            boolean display = FanLive.displayConnected(app);
            return () -> {
                if (fanDialog != dialog || !dialog.isShowing() || isFinishing() || now == null) return;
                fanLive = now;
                fanLiveDisplay = display;
                panel.set(FanLive.temperature(now[2], fahrenheit), tracker.state(now[0], now[1], display,
                        android.os.SystemClock.elapsedRealtime()), now[0], now[1]);
                if (editor != null) editor.setTemperature(now[2]);
                showFanLiveLine();
            };
        });
        fanPanelRefresh = refresh;
        dialog.setOnDismissListener(ignored -> {
            refresh.close();
            if (fanPanelRefresh == refresh) {
                fanPanelRefresh = null;
                fanDialog = null;
                if (activityResumed && !isFinishing()) readFanLiveForCard();
            }
        });
        refresh.visible(activityResumed);
        return dialog;
    }
    private android.widget.RadioButton fanRadio(String text) {
        android.widget.RadioButton radio = new android.widget.RadioButton(this);
        radio.setId(View.generateViewId());
        radio.setText(text);
        radio.setTextColor(PodUi.TEXT);
        radio.setTextSize(15f);
        radio.setMinHeight(PodUi.dp(this, 44));
        radio.setButtonTintList(new android.content.res.ColorStateList(new int[][]{
                {android.R.attr.state_checked}, {}}, new int[]{PodUi.ACTIVE, PodUi.SECONDARY}));
        return radio;
    }

    private void applyFanCurve(FanCurve.Curve curve) {
        if (fanSpeedBusy || curve == null || !curve.valid()) return;
        fanSpeedBusy = true;
        refreshCurrentPage();
        android.content.Context app = getApplicationContext();
        Thread writer = new Thread(() -> {
            int result = PrivilegeBridge.get(app).setFanCurve(curve);
            runOnUiThread(() -> {
                fanSpeedBusy = false;
                if (isFinishing() || isDestroyed()) return;
                String message = switch (result) {
                    case FanSpeedCommand.APPLIED, FanSpeedCommand.UNCHANGED -> "Fan curve saved.";
                    case FanSpeedCommand.UNAVAILABLE -> "Connect Shizuku or Root to change it.";
                    default -> "Change not confirmed. Check the setting before retrying.";
                };
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
                readFanStatus();
                refreshCurrentPage();
            });
        }, "ToolkitFanCurve");
        writer.setDaemon(true);
        writer.start();
    }

    private void applyFanSpeed(int percent) {
        if (fanSpeedBusy) return;
        fanSpeedBusy = true;
        refreshCurrentPage();
        android.content.Context app = getApplicationContext();
        Thread writer = new Thread(() -> {
            int result = PrivilegeBridge.get(app).setFanCustomSpeed(percent);
            runOnUiThread(() -> {
                fanSpeedBusy = false;
                if (isFinishing() || isDestroyed()) return;
                String message = switch (result) {
                    case FanSpeedCommand.APPLIED, FanSpeedCommand.UNCHANGED -> "Fan speed saved.";
                    case FanSpeedCommand.UNAVAILABLE -> "Connect Shizuku or Root to change it.";
                    default -> "Change not confirmed. Check the setting before retrying.";
                };
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
                readFanStatus();
                refreshCurrentPage();
            });
        }, "ToolkitFanSpeed");
        writer.setDaemon(true);
        writer.start();
    }

    /** Android's Dark theme for its own pages: a switch with Shizuku or Root, else a link to Android's page. */
    /** Android's dark theme, which INAIR hides from its Settings (any device; INAIR's own pages are always dark). */
    private View androidPagesCard() {
        LinearLayout card = card(AndroidDarkTheme.CARD, null);
        card.setTag("settings-android-pages");
        darkThemeRows(card, privilege.isConnected());
        return card;
    }

    private void darkThemeRows(LinearLayout section, boolean connected) {
        int state = AndroidDarkTheme.state(this);
        if (connected) {
            android.widget.Switch control = new android.widget.Switch(this);
            control.setTag("android-dark-theme");
            control.setText(darkThemeBusy ? AndroidDarkTheme.TITLE + " · Applying…" : AndroidDarkTheme.TITLE);
            styleSwitchRow(control);
            control.setChecked(state == 1);
            control.setEnabled(!darkThemeBusy && state >= 0);
            // Asks first: INAIR's Home restarts when the theme changes. Until confirmed the switch shows the current state.
            control.setOnCheckedChangeListener((view, on) -> {
                boolean[] chosen = {false};
                ToolkitDialog.builder(this).setTitle(AndroidDarkTheme.confirmTitle(on))
                        .setMessage(AndroidDarkTheme.RESTART)
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton(on ? "Turn on" : "Turn off", (d, which) -> {
                            chosen[0] = true;
                            darkThemeBusy = true;
                            refreshCurrentPage();
                            AndroidDarkTheme.set(this, on, problem -> {
                                darkThemeBusy = false;
                                if (problem != null) Toast.makeText(this, problem + ".", Toast.LENGTH_SHORT).show();
                                if (!isFinishing() && !isDestroyed()) refreshCurrentPage();
                            });
                        })
                        .setOnDismissListener(d -> {
                            if (!chosen[0] && !isFinishing() && !isDestroyed()) refreshCurrentPage();
                        })
                        .show();
            });
            section.addView(control, rowParams(4));
        } else {
            LinearLayout open = navRow(AndroidDarkTheme.TITLE, state == 1 ? "On" : state == 0 ? "Off" : "",
                    PodUi.SECONDARY, view -> {
                        if (!AndroidDarkTheme.open(this))
                            Toast.makeText(this, "Android’s Dark theme page isn’t available.", Toast.LENGTH_SHORT).show();
                    });
            open.setTag("android-dark-theme-open");
            open.setContentDescription(AndroidDarkTheme.OPEN);
            section.addView(open, rowParams(4));
        }
        TextView note = bodyText(AndroidDarkTheme.NOTE);
        note.setTag("android-dark-theme-note");
        section.addView(note, lp(-1, -2, 0));
    }

    private void changeInairSetting(int setting, int value, int dof) {
        if (inairSettingBusy || inairReading || !activityResumed || page != Page.SETTINGS) return;
        inairSettingBusy = true;
        refreshCurrentPage();
        privilege.setInairSetting(setting, value, dof, result -> {
            inairSettingBusy = false;
            if (!activityResumed || page != Page.SETTINGS || isFinishing()) return;
            reloadInairSettings();
            refreshCurrentPage();
            if (result == InairSettingsCommand.OPEN_EDGE_FADE_SETTINGS) {
                inairEdgeFadeSettingsDialog(value == 1).show();
                return;
            }
            String message = switch (result) {
                case InairSettingsCommand.APPLIED -> null;
                case InairSettingsCommand.FAN_MODE_SAVED -> "Fan mode saved.";
                case InairSettingsCommand.CHANGED -> "Display mode changed. Try again.";
                case InairSettingsCommand.UNAVAILABLE -> "INAIR control is unavailable.";
                case InairSettingsCommand.BACKGROUND_UNCONFIRMED -> "AR Space changed. The immersion change could not be confirmed.";
                default -> "Change not confirmed. Check the setting before retrying.";
            };
            if (message != null) Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        });
    }

    private AlertDialog inairEdgeFadeSettingsDialog(boolean enable) {
        String instruction = enable
                ? "Turn Field of View Boundary off to enable Edge Fade Effect."
                : "Turn Field of View Boundary on to disable Edge Fade Effect.";
        return ToolkitDialog.builder(this).setTitle("Edge Fade Effect")
                .setMessage(instruction)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Open Display & Sound", (dialog, which) ->
                        openInairPage(Settings.ACTION_SOUND_SETTINGS, INAIR_SOUND_BUTTON)).create();
    }

    private void showSoundCalibrationChoices() { SoundMeterSettings.show(this, this::refreshCurrentPage); }

    private void showNotificationListenerAccessChoices() {
        new MediaSettingsActions(this, this::refreshCurrentPage).showNotificationListenerAccessChoices();
    }

    private String homeActionSummary(boolean presenting) {
        AppPreferences.HomeAction action = presenting
                ? AppPreferences.getExternalHomeAction(this)
                : AppPreferences.getStandaloneHomeAction(this);
        if (action == AppPreferences.HomeAction.PREFERRED_WIDGET) {
            return AppPreferences.isWidgetDeckEnabled(this)
                    ? AppPreferences.getPreferredHomeWidget(this).label
                    : "Preferred Widget · Widgets disabled";
        }
        if (action == AppPreferences.HomeAction.LAUNCH_APP) {
            String packageName = AppPreferences.getHomeAppPackage(this, presenting);
            if (packageName != null && !packageName.isBlank()) {
                try {
                    return "Open " + getPackageManager().getApplicationLabel(
                            getPackageManager().getApplicationInfo(packageName, 0));
                } catch (PackageManager.NameNotFoundException ignored) {}
            }
            return "Choose an app";
        }
        if (action == AppPreferences.HomeAction.SYSTEM_ASSISTANT) {
            return presenting ? "Voice Assistant · " + currentAssistantLabel()
                    : "Voice Assistant · unavailable on Pod screen";
        }
        return action.label;
    }

    private void showHomeActionChoices(boolean presenting) {
        AppPreferences.HomeAction[] values = presenting
                ? new AppPreferences.HomeAction[]{
                        AppPreferences.HomeAction.INAIR_DEFAULT,
                        AppPreferences.HomeAction.WINDOW_CONTROLS,
                        AppPreferences.HomeAction.TOGGLE_GESTURES,
                        AppPreferences.HomeAction.SYSTEM_ASSISTANT,
                        AppPreferences.HomeAction.VOICE_COMMANDS,
                        AppPreferences.HomeAction.LAUNCH_APP,
                        AppPreferences.HomeAction.NONE}
                : new AppPreferences.HomeAction[]{
                        AppPreferences.HomeAction.INAIR_DEFAULT,
                        AppPreferences.HomeAction.PREFERRED_WIDGET,
                        AppPreferences.HomeAction.VOICE_COMMANDS,
                        AppPreferences.HomeAction.NONE};
        AppPreferences.HomeAction current = presenting
                ? AppPreferences.getExternalHomeAction(this)
                : AppPreferences.getStandaloneHomeAction(this);
        String[] labels = new String[values.length];
        int selected = -1;
        for (int index = 0; index < values.length; index++) {
            labels[index] = values[index] == AppPreferences.HomeAction.SYSTEM_ASSISTANT
                    ? "Voice Assistant · " + currentAssistantLabel()
                    : values[index] == AppPreferences.HomeAction.PREFERRED_WIDGET
                            && !AppPreferences.isWidgetDeckEnabled(this)
                            ? "Preferred Widget · unavailable while Widgets are disabled"
                            : values[index].label;
            if (values[index] == current) selected = index;
        }
        ToolkitDialog.builder(this)
                .setTitle(presenting
                        ? "Long-press Home — External display or Miracast"
                        : "Long-press Home — Pod touchscreen only")
                .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                    AppPreferences.HomeAction chosen = values[which];
                    dialog.dismiss();
                    if (chosen == AppPreferences.HomeAction.LAUNCH_APP) {
                        showHomeAppChoices(presenting);
                        return;
                    }
                    if (chosen == AppPreferences.HomeAction.SYSTEM_ASSISTANT) {
                        showVoiceAssistantChoices(presenting);
                        return;
                    }
                    if (chosen == AppPreferences.HomeAction.PREFERRED_WIDGET) {
                        if (!AppPreferences.isWidgetDeckEnabled(this)) {
                            Toast.makeText(this,
                                    "Enable Widget Deck on the main page first",
                                    Toast.LENGTH_SHORT).show();
                            refreshCurrentPage();
                            return;
                        }
                        AppPreferences.setStandaloneHomeAction(this, chosen);
                        showPreferredWidgetChoices();
                    } else {
                        setHomeAction(presenting, chosen);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void setHomeAction(boolean presenting, AppPreferences.HomeAction action) {
        if (presenting) AppPreferences.setExternalHomeAction(this, action);
        else AppPreferences.setStandaloneHomeAction(this, action);
        ControlOverlayService.refreshHomeButtonPolicy(this);
        refreshCurrentPage();
    }

    private void showPreferredWidgetChoices() {
        List<AppPreferences.WidgetPage> enabled = new ArrayList<>();
        for (AppPreferences.WidgetPage page : AppPreferences.getWidgetPageOrder(this)) {
            if (AppPreferences.isWidgetPageEnabled(this, page)) enabled.add(page);
        }
        String[] labels = new String[enabled.size()];
        int selected = 0;
        AppPreferences.WidgetPage current = AppPreferences.getPreferredHomeWidget(this);
        for (int index = 0; index < enabled.size(); index++) {
            labels[index] = enabled.get(index).label;
            if (enabled.get(index) == current) selected = index;
        }
        ToolkitDialog.builder(this)
                .setTitle("Preferred Long-Home widget")
                .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                    AppPreferences.setPreferredHomeWidget(this, enabled.get(which));
                    ControlOverlayService.refreshHomeButtonPolicy(this);
                    dialog.dismiss();
                    refreshCurrentPage();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showHomeAppChoices(boolean presenting) {
        LauncherAppPicker.show(this, "Choose Long-Home app",
                AppPreferences.getHomeAppPackage(this, presenting),
                PackageManager.MATCH_ALL, packageName -> {
                    AppPreferences.setHomeAppPackage(this, presenting, packageName);
                    setHomeAction(presenting, AppPreferences.HomeAction.LAUNCH_APP);
                });
    }

    private void showVoiceAssistantChoices(Boolean presenting) {
        AssistantPicker.show(this, Boolean.FALSE.equals(presenting), none -> {
            if (presenting != null) setHomeAction(presenting, none
                    ? AppPreferences.HomeAction.NONE : AppPreferences.HomeAction.SYSTEM_ASSISTANT);
        });
    }

    private List<AssistantOption> availableVoiceAssistants(String currentPackage) {
        PackageManager manager = getPackageManager();
        Map<String, AssistantOption> byPackage = new HashMap<>();
        Intent services = new Intent(VOICE_INTERACTION_SERVICE);
        for (ResolveInfo info : manager.queryIntentServices(services, PackageManager.MATCH_ALL)) {
            if (info.serviceInfo == null || info.serviceInfo.packageName == null) continue;
            String packageName = info.serviceInfo.packageName;
            String label = String.valueOf(info.loadLabel(manager));
            if (label.isBlank()) label = applicationLabel(packageName);
            byPackage.put(packageName, new AssistantOption(packageName, label));
        }
        if (currentPackage != null && !byPackage.containsKey(currentPackage)) {
            byPackage.put(currentPackage,
                    new AssistantOption(currentPackage, applicationLabel(currentPackage)));
        }
        List<AssistantOption> result = new ArrayList<>(byPackage.values());
        result.sort((left, right) -> {
            if (left.packageName.equals(currentPackage)) return -1;
            if (right.packageName.equals(currentPackage)) return 1;
            return left.label.compareToIgnoreCase(right.label);
        });
        return result;
    }

    private String currentAssistantPackage() {
        String[] keys = {"assistant", "voice_interaction_service"};
        for (String key : keys) {
            String flattened = Settings.Secure.getString(getContentResolver(), key);
            if (flattened == null || flattened.isBlank() || "null".equals(flattened)) continue;
            ComponentName component = ComponentName.unflattenFromString(flattened);
            if (component != null) return component.getPackageName();
        }
        ResolveInfo resolved = getPackageManager().resolveActivity(
                new Intent(Intent.ACTION_ASSIST), PackageManager.MATCH_DEFAULT_ONLY);
        if (resolved != null && resolved.activityInfo != null
                && resolved.activityInfo.packageName != null
                && !"android".equals(resolved.activityInfo.packageName)) {
            return resolved.activityInfo.packageName;
        }
        return null;
    }

    private String currentAssistantLabel() {
        String packageName = currentAssistantPackage();
        return packageName == null ? "Not assigned" : applicationLabel(packageName);
    }

    private String applicationLabel(String packageName) {
        try {
            ApplicationInfo info = getPackageManager().getApplicationInfo(packageName, 0);
            return String.valueOf(getPackageManager().getApplicationLabel(info));
        } catch (PackageManager.NameNotFoundException ignored) {
            return packageName;
        }
    }

    private void openAssistantSettings(String requestedAssistant) {
        if (requestedAssistant != null && !requestedAssistant.isBlank()) {
            Toast.makeText(this, "Select " + requestedAssistant
                    + " as Android's Voice Assistant", Toast.LENGTH_LONG).show();
        }
        try {
            ExternalUiScaleRecovery.markExternalLaunch();
            startActivity(new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS));
        } catch (RuntimeException exception) {
            try {
                ExternalUiScaleRecovery.markExternalLaunch();
                startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
            } catch (RuntimeException fallbackException) {
                ExternalUiScaleRecovery.markExternalLaunch();
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            }
        }
    }

    /** Section title inside a combined card; sits one level below the card heading. */
    private static String appRuleCount(int count) {
        return count == 0 ? "No app rules" : count + (count == 1 ? " app rule" : " app rules");
    }

    private TextView sectionHeading(String title) {
        TextView heading = PodUi.text(this, title, 13f, PodUi.SECONDARY);
        heading.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        heading.setMinHeight(PodUi.dp(this, 24));
        heading.setAccessibilityHeading(true);
        return heading;
    }

    private View buildPermissionsPage() {
        LinearLayout content = pageContent();

        LinearLayout access = card("Core controls",
                "The selected backend supplies protected input and window controls");
        AppPreferences.PrivilegeMode selected = AppPreferences.getPrivilegeMode(this);
        String selectedName = selected == AppPreferences.PrivilegeMode.ROOT ? "Root" : "Shizuku";
        String status = privilege.describeModeStatus(selected);
        addPermissionRow(access, permissionRow("Protected controls", "Input and window control through " + selectedName,
                status, privilege.isModeReady(selected), "Connect", () -> privilege.connectSelected(true)));
        TextView security = PodUi.textLink(this, SecurityPrivacyActivity.TITLE, "Open the security and privacy guide");
        security.setTag("permissions-security-guide");
        security.setMinHeight(PodUi.dp(this, 44));
        security.setOnClickListener(view -> openSecurityGuide());
        access.addView(security, new LinearLayout.LayoutParams(-2, -2));
        content.addView(finishRowCard(access, PERMISSION_ROW_INSET_DP), cardParams(12));

        // "Accessibility & restricted apps" moved to the Settings tab (Other apps card). With Shizuku or Root ready,
        // Toolkit's own permissions below are one-tap switches; without, the rows open Android's pages as before.
        boolean helper = privilege.isModeReady(AppPreferences.getPrivilegeMode(this));

        LinearLayout androidAccess = card("Background reliability",
                "Review restrictions that can interrupt the controller");
        boolean exempt = BatteryOptimizationFlow.isExempt(this);
        addPermissionRow(androidAccess, permissionRow("Battery & background", "Manage battery settings for apps.",
                exempt ? "Optimization disabled" : "Optimization enabled", exempt,
                "Manage", () -> startActivity(new Intent(this, BatteryBackgroundActivity.class))));

        boolean notifications = Build.VERSION.SDK_INT < 33
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
        addPermissionRow(androidAccess, helper && Build.VERSION.SDK_INT >= 33
                ? permissionSwitchRow("Notifications", "Service status and alerts.",
                        notifications ? "Allowed" : "Not allowed", notifications, ToolkitPermissionSwitches.NOTIFICATIONS)
                : permissionRow("Notifications", "Service status and alerts.",
                notifications ? "Allowed" : "Not allowed", notifications,
                notifications ? "Open settings" : notificationGrantBusy ? "Allowing…" : "Allow", this::requestNotificationAccess));

        boolean overlay = WidgetStartup.permission(this);
        String overlayStatus = overlay ? "Allowed"
                : WidgetStartup.method(this) == WidgetStartupPolicy.STANDARD
                ? "Required for Standard widget startup" : "Optional · needed for Standard widget startup";
        addPermissionRow(androidAccess, helper
                ? permissionSwitchRow("Display over other apps", "Lets Standard startup show Pod widgets after the Pod restarts.",
                        overlayStatus, overlay, ToolkitPermissionSwitches.OVERLAY)
                : permissionRow("Display over other apps",
                "Lets Standard startup show Pod widgets after the Pod restarts.",
                overlayStatus, overlay,
                overlay ? "Manage" : "Allow", this::manageOverlayAccess));

        content.addView(finishRowCard(androidAccess, PERMISSION_ROW_INSET_DP), cardParams(11));

        LinearLayout utilityAccess = card("Widgets & utilities",
                "Check each built-in sensor and repair Sound Meter access");
        SensorManager sensors = getSystemService(SensorManager.class);
        Sensor rotation = sensors == null ? null
                : sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        Sensor gravity = sensors == null ? null
                : sensors.getDefaultSensor(Sensor.TYPE_GRAVITY);
        Sensor magnetic = sensors == null ? null
                : sensors.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);

        utilityAccess.addView(sensorReadinessRow("Compass", magnetic != null && gravity != null ? magnetic : rotation,
                magnetic != null && gravity != null
                        ? "Uses the magnetometer with gravity, like most compass apps. Magnetic calibration is checked live. True north also needs Location once."
                        : "Uses Android's fused rotation sensor. Magnetic calibration is checked live. True north also needs Location once."),
                rowParams(8));

        Sensor levelSensor = gravity != null ? gravity : rotation;
        utilityAccess.addView(sensorReadinessRow("Bubble Level", levelSensor,
                gravity != null
                        ? "Uses Android's filtered gravity sensor. No permission is required."
                        : "Uses fused orientation because a gravity sensor is not exposed."),
                rowParams(0));

        utilityAccess.addView(sensorReadinessRow("Magnetometer", magnetic,
                "Uses the built-in magnetic-field sensor. No permission is required."),
                rowParams(0));

        boolean microphone = checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        addPermissionRow(utilityAccess, helper
                ? permissionSwitchRow("Microphone", "Sound Meter, voice search and Voice in Bluetooth Input.",
                        microphone ? "Allowed" : "Optional", microphone, ToolkitPermissionSwitches.MICROPHONE)
                : permissionRow("Microphone", "Sound Meter, voice search and Voice in Bluetooth Input.",
                microphone ? "Allowed" : "Optional", microphone,
                "Manage access", this::requestMicrophoneAccess));

        // The remaining runtime permissions Toolkit declares, so every one can be checked here.
        boolean precise = CompassNorthSettings.precisePermitted(this);
        boolean approximate = CompassNorthSettings.locationPermitted(this);
        String locationStatus = precise ? "Precise allowed" : approximate ? "Approximate allowed · precise finds GPS faster"
                : "Optional · needed for true north from your location";
        addPermissionRow(utilityAccess, helper
                ? permissionSwitchRow("Location", "Only to get the compass true-north offset once; the location itself is not saved.",
                        locationStatus, precise, ToolkitPermissionSwitches.LOCATION)
                : permissionRow("Location", "Only to get the compass true-north offset once; the location itself is not saved.",
                locationStatus, approximate,
                precise ? "Manage access" : approximate ? "Allow precise" : "Allow", this::requestLocationAccess));

        boolean camera = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        String cameraStatus = camera ? "Allowed" : "Optional · needed for the USB camera widget";
        addPermissionRow(utilityAccess, helper
                ? permissionSwitchRow("Camera", "Android requires it before Toolkit can show a USB camera.",
                        cameraStatus, camera, ToolkitPermissionSwitches.CAMERA)
                : permissionRow("Camera", "Android requires it before Toolkit can show a USB camera.",
                cameraStatus, camera,
                camera ? "Manage access" : "Allow", this::requestCameraAccess));

        // The Wallpaper widget uses Android's photo picker, so there is no photo permission to manage.
        utilityAccess.addView(bodyText("Wallpaper photos need no permission: Toolkit uses Android's photo picker, which shares only the photo you choose, and keeps its own copy."),
                lp(-1, -2, 10));
        utilityAccess.addView(bodyText("Motion and magnetic sensors need no Android permission. Sound Meter needs microphone access. Shizuku or root can repair microphone access but cannot add missing hardware. Readings remain sensor-dependent estimates."),
                lp(-1, -2, 10));
        content.addView(utilityAccess, cardParams(11));

        LinearLayout nearbyAccess = card("Bluetooth", "Optional access for Bluetooth Input");
        boolean nearby = BluetoothMouseController.permissions(this);
        String nearbyStatus = nearby ? "Allowed" : nearbyGrantBusy ? "Allowing…" : "Optional · needed for Bluetooth Input";
        addPermissionRow(nearbyAccess, helper && Build.VERSION.SDK_INT >= 31
                ? permissionSwitchRow("Nearby devices", "Lets the Pod control a phone or computer over Bluetooth.",
                        nearbyStatus, nearby, ToolkitPermissionSwitches.NEARBY)
                : permissionRow("Nearby devices", "Lets the Pod control a phone or computer over Bluetooth.",
                nearbyStatus, nearby,
                nearby ? "Manage access" : "Allow", this::requestNearbyAccess));
        content.addView(finishRowCard(nearbyAccess, PERMISSION_ROW_INSET_DP), cardParams(11));
        LinearLayout mediaAccess=card("Notifications", "Optional for Cast media controls and Shizuku pairing");
        boolean listener=RemoteCastNotificationService.isAccessGranted(this);
        String listenerStatus = listener ? "Allowed" : "Optional · not allowed";
        addPermissionRow(mediaAccess, helper
                ? permissionSwitchRow("Notification access", "Read supported Cast media controls, help enter the wireless pairing code when Shizuku requests it, and see when Shizuku rejects the saved auth key.",
                        listenerStatus, listener, NOTIFICATION_LISTENER_SWITCH)
                : permissionRow("Notification access", "Read supported Cast media controls, help enter the wireless pairing code when Shizuku requests it, and see when Shizuku rejects the saved auth key.",
                listenerStatus,listener,"Manage access",this::showNotificationListenerAccessChoices));
        content.addView(finishRowCard(mediaAccess, PERMISSION_ROW_INSET_DP), cardParams(11));
        return wrapPage(content);
    }

    /** Adds a permission row; the first row in a card leaves room below the card's description. */
    private void addPermissionRow(LinearLayout card, View row) {
        card.addView(row, rowParams(card.getChildCount() > 2 ? 2 : 8));
    }

    /** Full-width row like the Settings tab: name, purpose and status, then action name and chevron. */
    private View permissionRow(String name, String purpose, String status, boolean allowed, String action, Runnable run) {
        boolean optional = !allowed && status.startsWith("Optional");
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(PodUi.dp(this, 48));
        row.setPadding(PodUi.dp(this, 10), PodUi.dp(this, PERMISSION_ROW_INSET_DP),
                PodUi.dp(this, 10), PodUi.dp(this, PERMISSION_ROW_INSET_DP));
        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        TextView label = PodUi.readingText(this, name, 14f, PodUi.TEXT);
        label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        text.addView(label);
        text.addView(bodyText(purpose), lp(-1, -2, 2));
        text.addView(PodUi.readingText(this, (allowed ? "✓ " : "○ ") + status, 13f,
                allowed ? PodUi.SUCCESS : optional ? PodUi.SECONDARY : PodUi.WARNING),
                lp(-1, -2, 4));
        row.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView actionLabel = PodUi.readingText(this, action, 13f, PodUi.SECONDARY);
        actionLabel.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        actionLabel.setMaxWidth(PodUi.dp(this, renderedWindowClass == PodUi.WindowClass.PORTRAIT ? 96 : 160));
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(-2, -2);
        actionParams.setMarginStart(PodUi.dp(this, 12));
        row.addView(actionLabel, actionParams);
        TextView chevron = PodUi.text(this, "›", 18, PodUi.SECONDARY);
        GlassSurface.followRow(chevron, GlassSurface.OPTION_ARROW);
        LinearLayout.LayoutParams chevronParams = new LinearLayout.LayoutParams(-2, -2);
        chevronParams.setMarginStart(PodUi.dp(this, 8));
        row.addView(chevron, chevronParams);
        row.setClickable(true);
        row.setFocusable(true);
        row.setDefaultFocusHighlightEnabled(false);
        row.setBackground(rowBackground(false));
        row.setOnClickListener(view -> run.run());
        row.setContentDescription(name + " · " + status + " · " + action);
        actionSemantics(row, false);
        return row;
    }

    // ---- One-tap permission switches (Shizuku or Root) ---------------------------------------------------
    private static final String NOTIFICATION_LISTENER_SWITCH = "toolkit.notification_listener";
    private boolean permissionSwitchBusy;

    /** Same row as permissionRow, with a switch instead of the action and chevron; the whole row toggles it. */
    private View permissionSwitchRow(String name, String purpose, String status, boolean allowed, String key) {
        boolean optional = !allowed && status.startsWith("Optional");
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(PodUi.dp(this, 48));
        row.setPadding(PodUi.dp(this, 10), PodUi.dp(this, PERMISSION_ROW_INSET_DP),
                PodUi.dp(this, 10), PodUi.dp(this, PERMISSION_ROW_INSET_DP));
        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        TextView label = PodUi.readingText(this, name, 14f, PodUi.TEXT);
        label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        text.addView(label);
        text.addView(bodyText(purpose), lp(-1, -2, 2));
        text.addView(PodUi.readingText(this, (allowed ? "✓ " : "○ ") + status, 13f,
                allowed ? PodUi.SUCCESS : optional ? PodUi.SECONDARY : PodUi.WARNING), lp(-1, -2, 4));
        row.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
        android.widget.Switch control = new android.widget.Switch(this);
        PodUi.styleSwitch(control);
        control.setChecked(allowed);
        control.setEnabled(!permissionSwitchBusy);
        control.setContentDescription(name);
        control.setOnCheckedChangeListener((view, checked) -> togglePermission(key, name, checked));
        LinearLayout.LayoutParams switchParams = new LinearLayout.LayoutParams(-2, -2);
        switchParams.setMarginStart(PodUi.dp(this, 12));
        row.addView(control, switchParams);
        row.setClickable(true);
        row.setFocusable(true);
        row.setDefaultFocusHighlightEnabled(false);
        row.setBackground(rowBackground(false));
        PodUi.toggleRow(row, control);  // The row only flips the switch: the switch's halo, no row highlight
        row.setOnClickListener(view -> { if (control.isEnabled()) control.toggle(); });
        row.setContentDescription(name + " · " + status);
        return row;
    }

    private void togglePermission(String key, String name, boolean on) {
        if (permissionSwitchBusy) { refreshCurrentPage(); return; }
        if (!on && ToolkitPermissionSwitches.offRestartsToolkit(key)) {
            ToolkitDialog.builder(this)
                    .setTitle("Turn off " + name + "?")
                    .setMessage("Android restarts Toolkit when a permission is taken away. Toolkit's service starts "
                            + "again by itself; this page closes.")
                    .setPositiveButton("Turn off", (d, w) -> applyPermission(key, false))
                    .setNegativeButton("Cancel", (d, w) -> refreshCurrentPage())
                    .setOnCancelListener(d -> refreshCurrentPage())
                    .show();
            return;
        }
        applyPermission(key, on);
    }

    private void applyPermission(String key, boolean on) {
        permissionSwitchBusy = true;
        PrivilegeBridge.BooleanResult done = accepted -> {
            permissionSwitchBusy = false;
            if (isFinishing() || isDestroyed()) return;
            if (!accepted) Toast.makeText(this, "Could not change it. Try again.", Toast.LENGTH_LONG).show();
            refreshCurrentPage();
        };
        if (NOTIFICATION_LISTENER_SWITCH.equals(key)) privilege.setNotificationListenerAccess(on, done);
        else privilege.setToolkitRuntimePermission(key, on, done);
    }

    private boolean overlayGrantBusy;

    /** One-tap grant through the ready helper when it is missing; otherwise Android's own page. */
    private void manageOverlayAccess() {
        if (overlayGrantBusy) return;
        if (!WidgetStartup.permission(this)
                && privilege.isModeReady(AppPreferences.getPrivilegeMode(this))) {
            overlayGrantBusy = true;
            privilege.grantToolkitOverlay(ignored -> {
                overlayGrantBusy = false;
                if (isFinishing() || isDestroyed()) return;
                refreshCurrentPage();
                if (!WidgetStartup.permission(this) && hasWindowFocus()) openOverlaySettings();
            });
            return;
        }
        openOverlaySettings();
    }

    private void openOverlaySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        } catch (RuntimeException missing) {
            Toast.makeText(this, "Open Android Settings → Special app access → Display over other apps.",
                    Toast.LENGTH_LONG).show();
        }
    }

    private View sensorReadinessRow(String label, Sensor sensor, String detail) {
        boolean available = sensor != null;
        LinearLayout button = navRow(label, available ? "Hardware ready" : "Hardware unavailable",
                available ? PodUi.SUCCESS : PodUi.WARNING, ignored -> { });
        button.setOnClickListener(view -> ToolkitDialog.builder(this)
                .setTitle(label)
                .setMessage(available
                        ? detail + "\n\nDetected: " + sensor.getName()
                                + "\nVendor: " + sensor.getVendor()
                        : detail + "\n\nINAIR OS does not expose the required sensor. "
                                + "This is a hardware or firmware limitation, not a permission problem.")
                .setPositiveButton("OK", null)
                .show());
        return button;
    }

    /** At the top of Resources: what the "Unofficial project" under the main page's title means. */
    static final String UNOFFICIAL_NOTE = "Unofficial project. INAIR OS Toolkit is not affiliated with or endorsed by INAIR.";

    private View buildResourcesPage() {
        LinearLayout content = pageContent();

        LinearLayout intro = new LinearLayout(this);
        intro.setOrientation(LinearLayout.VERTICAL);
        intro.setTag("resources-about");
        TextView unofficial = PodUi.readingText(this, UNOFFICIAL_NOTE, 12.5f, PodUi.SECONDARY);
        unofficial.setTag("resources-unofficial");
        intro.addView(unofficial);

        LinearLayout destinations = new LinearLayout(this);
        LinearLayout security = resourceLinkCard(SecurityPrivacyActivity.TITLE, SecurityPrivacyActivity.SUMMARY,
                "View details", view -> openSecurityGuide());
        security.setTag("resources-security-guide");
        destinations.addView(security);
        LinearLayout licenses = resourceLinkCard(OpenSourceLicensesActivity.TITLE,
                OpenSourceLicensesActivity.SUMMARY, "View licenses",
                view -> startActivity(new Intent(this, OpenSourceLicensesActivity.class)));
        licenses.setTag("resources-licenses");
        destinations.addView(licenses);
        SettingsCardsLayout links = new SettingsCardsLayout(this, destinations);
        links.setMatchRowHeights(true);
        intro.addView(links, lp(-1, -2, 12));

        LinearLayout guides = card("Guides",
                "Community guides that also cover the INAIR Pod");
        addGuideLink(guides, "XREAL Unofficial Guide",
                "https://xrealguide.wixsite.com/unofficial");
        TextView lastGuide = addGuideLink(guides, "How to Root INAIR Pod",
                "https://xrealguide.wixsite.com/unofficial/how-to-root-inair-pod");
        matchBottomGap(guides, lastGuide);
        content.addView(guides, cardParams(12));

        LinearLayout privilegeTools = card("Tools & downloads",
                "Companion services used by INAIR OS Toolkit");
        // Thedjchi's build was recommended on INAIR (its pairing works here). Shizuku-Next is
        // recommended; it pairs on INAIR OS through Toolkit's Pair Shizuku.
        addResourceItem(privilegeTools, "Shizuku-Next (recommended)",
                // Shorter; the details are in Shizuku controls.
                "The most actively updated build, with the most tools and automation intents. On INAIR OS it pairs "
                        + "through Toolkit's Pair Shizuku. Install or switch builds in Manage Shizuku.",
                new String[]{"GitHub"},
                new String[]{"https://github.com/rushiranpise/Shizuku-Next"});
        addResourceItem(privilegeTools, "Shizuku · thedjchi",
                "Pairs on INAIR OS with its own dialog in multi-window mode. Start on boot, a watchdog, TCP mode and "
                        + "a few basic automation intents.",
                new String[]{"GitHub"},
                new String[]{"https://github.com/thedjchi/Shizuku"});
        addResourceItem(privilegeTools, "Sui",
                "A root-backed, Shizuku-compatible system service for rooted devices.",
                new String[]{"GitHub"},
                new String[]{"https://github.com/RikkaApps/Sui"});
        content.addView(privilegeTools, cardParams(12));

        LinearLayout xrApps = card("Display & remote apps",
                "Useful tools for external displays and spatial devices");
        addResourceItem(xrApps, "PortalPad",
                "Turns an Android phone into a trackpad, air mouse, and TV-style remote "
                        + "for AR glasses, HDMI displays, TVs, and projectors.",
                new String[]{"GitHub"},
                new String[]{"https://github.com/Smart-Home-User/PortalPad"});
        addResourceItem(xrApps, "DroidOS Launcher",
                "An app launcher and multi-window controller for Android devices, "
                        + "including cover screens and external displays.",
                new String[]{"GitHub", "F-Droid"},
                new String[]{"https://github.com/Katsuyamaki/DroidOS",
                        "https://f-droid.org/en/packages/com.katsuyamaki.DroidOSFOSSLauncher/"});
        addResourceItem(xrApps, "ScreenLab XR: External Display",
                "Visual effects and display tools for external displays and XR glasses.",
                new String[]{"Play Store"},
                new String[]{"https://play.google.com/store/apps/details?id=com.northnroro.nroro_shader"});
        content.addView(xrApps, cardParams(11));

        LinearLayout otherApps = card("Other useful apps",
                "Companion apps for the Pod");
        addResourceItem(otherApps, "Easy Drawer",
                "A keyboard-style app drawer for quickly finding and opening apps. "
                        + "Pin frequent apps as Favorites. Add Easy Drawer to INAIR's "
                        + "main home screen or dock for quick access.",
                new String[]{"Play Store", "View setup guide on Reddit"},
                new String[]{"https://play.google.com/store/apps/details?id=com.appthrob.android.launchboard",
                        "https://www.reddit.com/r/INAIR/comments/1sokg1i/quick_access_to_app_drawer_apps_using_inair_main/"});
        addResourceItem(otherApps, "Kodi",
                "Open-source media center with a remote-friendly interface. It is useful "
                        + "for local, network, and 3D SBS media.",
                new String[]{"Play Store", "Kodi.tv"},
                new String[]{"https://play.google.com/store/apps/details?id=org.xbmc.kodi",
                        "https://kodi.tv/download/android/"});
        addResourceItem(otherApps, "Key Mapper & Floating Buttons",
                "Remap buttons, keyboards, gamepads, mice, and floating controls with "
                        + "macros, repeating actions, and per-app conditions.",
                new String[]{"Play Store", "GitHub"},
                new String[]{"https://play.google.com/store/apps/details?id=io.github.sds100.keymapper",
                        "https://github.com/keymapperorg/KeyMapper"});
        content.addView(otherApps, cardParams(11));

        return wrapPage(content, intro);
    }

    /**
     * The gap below a card's last link is the card's own bottom padding, as under any other card's last line. The
     * link's tap area reaches down to the card's edge instead of running 44 units past its text.
     */
    private void matchBottomGap(LinearLayout card, TextView link) {
        link.setMinHeight(0);
        link.setPadding(link.getPaddingLeft(), link.getPaddingTop(), link.getPaddingRight(), card.getPaddingBottom());
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) link.getLayoutParams();
        params.bottomMargin = -card.getPaddingBottom();
        link.setLayoutParams(params);
    }

    private void openSecurityGuide() {
        startActivity(new Intent(this, SecurityPrivacyActivity.class));
    }

    private TextView addGuideLink(LinearLayout section, String title, String url) {
        boolean first = section.getChildCount() <= 2;
        TextView heading = PodUi.readingText(this, title, 14, PodUi.TEXT);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        section.addView(heading, lp(-1, -2, first ? 10 : 6));

        TextView link = PodUi.readingText(this, url, 13, PodUi.BLUE);
        link.setGravity(Gravity.START | Gravity.TOP);
        link.setPaintFlags(link.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
        link.setSingleLine(false);
        link.setEllipsize(null);
        link.setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE);
        link.setMinHeight(PodUi.dp(this, 44));
        // The hit area extends below the URL; the text stays directly under its title.
        link.setPadding(0, PodUi.dp(this, 2), 0, 0);
        link.setBackground(null);
        link.setFocusable(true);
        link.setClickable(true);
        link.setTextColor(new android.content.res.ColorStateList(new int[][] {
                {android.R.attr.state_pressed}, {android.R.attr.state_focused},
                {android.R.attr.state_hovered}, {}
        }, new int[] {PodUi.TEXT, PodUi.TEXT, PodUi.TEXT, Color.rgb(79, 151, 255)}));
        link.setContentDescription(title + ". Link: " + url);
        link.setOnClickListener(view -> openUrl(url));
        section.addView(link, lp(-1, -2, 0));
        PodUi.linkHover(link);  // Hover
        return link;
    }

    private void addResourceItem(LinearLayout section, String title, String summary,
            String[] linkLabels, String[] urls) {
        boolean first = section.getChildCount() <= 2;
        if (!first) section.addView(divider(), lp(-1, 1, 12));
        TextView heading = PodUi.text(this, title, 14, PodUi.TEXT);
        heading.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        heading.setMinHeight(PodUi.dp(this, 24));
        section.addView(heading, lp(-1, -2, first ? 10 : 12));
        TextView description = bodyText(summary);
        section.addView(description, lp(-1, -2, 2));

        LinearLayout links = new LinearLayout(this);
        boolean stackLinks = renderedWindowClass == PodUi.WindowClass.PORTRAIT
                && "Easy Drawer".equals(title);
        links.setOrientation(stackLinks ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        links.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        // Each compact link includes its destination label and icon.
        for (int index = 0; index < Math.min(linkLabels.length, urls.length); index++) {
            String linkLabel = linkLabels[index];
            LinearLayout link = new LinearLayout(this);
            link.setOrientation(LinearLayout.HORIZONTAL);
            link.setGravity(Gravity.CENTER_VERTICAL);
            link.setPadding(PodUi.dp(this, 11), 0, PodUi.dp(this, 11), 0);
            link.setClickable(true);
            link.setFocusable(true);
            link.setBackground(GlassSurface.control(this, 14));
            link.setContentDescription(linkLabel + " for " + title);
            ImageView icon = new ImageView(this);
            icon.setImageResource(R.drawable.ic_external_link);
            link.addView(icon, new LinearLayout.LayoutParams(
                    PodUi.dp(this, 17), PodUi.dp(this, 17)));
            TextView label = PodUi.text(this, linkLabel, 12, PodUi.TEXT);
            label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
            labelParams.setMarginStart(PodUi.dp(this, 7));
            link.addView(label, labelParams);
            String url = urls[index];
            link.setOnClickListener(view -> openUrl(url));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, PodUi.dp(this, 44));
            if (index > 0) {
                if (stackLinks) params.topMargin = PodUi.dp(this, 8);
                else params.setMarginStart(PodUi.dp(this, 8));
            }
            links.addView(link, params);
        }
        section.addView(links, lp(-1, -2, 6));
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (RuntimeException exception) {
            Toast.makeText(this, "No app can open this link", Toast.LENGTH_SHORT).show();
        }
    }

    private LinearLayout pageContent() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int left = renderedWindowClass == PodUi.WindowClass.PORTRAIT ? 20
                : renderedWindowClass == PodUi.WindowClass.WIDE ? 38 : 34;
        int right = 0; // The scroll viewport reserves the separate rail area.
        content.setPadding(PodUi.dp(this, left), 0,
                PodUi.dp(this, right), PodUi.dp(this, 28));
        return content;
    }

    private View wrapPage(LinearLayout content) {
        return wrapPage(content, null);
    }

    /**
     * {@code header}, when given, spans the cards' full width above them (it is not one of the cards).
     * {@code paired} lists the cards two columns place first, see {@link SettingsCardsLayout#setPairedOrder}.
     */
    private View wrapPage(LinearLayout content, View header, int... paired) {
        SettingsCardsLayout grid = new SettingsCardsLayout(this, content);
        if (paired.length > 0) grid.setPairedOrder(paired);
        LinearLayout centered = new LinearLayout(this);
        centered.setOrientation(LinearLayout.VERTICAL);
        centered.setGravity(Gravity.CENTER_HORIZONTAL);
        // Symmetric content inset; the rail's own gutter is added only on overflow.
        int inset = renderedWindowClass == PodUi.WindowClass.PORTRAIT ? 16 : 24;
        centered.setPadding(PodUi.dp(this,inset),0,PodUi.dp(this,inset),PodUi.dp(this,28));
        if (header != null) {
            // As wide as the card grid, which stops growing at its maximum width.
            FrameLayout capped = new FrameLayout(this) {
                @Override protected void onMeasure(int widthSpec, int heightSpec) {
                    int cap = PodUi.dp(getContext(), SettingsCardsLayout.MAX_CARD_GRID_WIDTH_DP);
                    super.onMeasure(MeasureSpec.makeMeasureSpec(Math.min(MeasureSpec.getSize(widthSpec), cap),
                            MeasureSpec.EXACTLY), heightSpec);
                }
            };
            capped.addView(header, new FrameLayout.LayoutParams(-1, -2));
            LinearLayout.LayoutParams headerParams = new LinearLayout.LayoutParams(-2, -2);
            headerParams.bottomMargin = PodUi.dp(this, 11);
            centered.addView(capped, headerParams);
        }
        centered.addView(grid,new LinearLayout.LayoutParams(-1,-2));

        FrameLayout body = new FrameLayout(this) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                // Always test the unguttered width first, including after a resize.
                // Otherwise wrapping at the old narrow width can keep a stale rail.
                if (getChildCount() == 0) { super.onMeasure(widthSpec, heightSpec); return; }
                ScrollView viewport = (ScrollView) getChildAt(0);
                FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) viewport.getLayoutParams();
                params.rightMargin = 0;
                super.onMeasure(widthSpec, heightSpec);
                if (viewport.getChildCount() > 0
                        && viewport.getChildAt(0).getMeasuredHeight() > viewport.getMeasuredHeight()) {
                    // Gap | cards | gap | bar | gap, the gap being the cards' left inset
                    // (shared with any spare width when the grid is capped and centred).
                    int start = PodUi.dp(SettingsHubActivity.this, inset);
                    int bar = PodUi.dp(SettingsHubActivity.this, ScrollRailRule.BAR_DP), span = getMeasuredWidth();
                    int gutter = ScrollRailRule.gutter(start, start, bar);
                    params.rightMargin = gutter;
                    super.onMeasure(widthSpec, heightSpec);
                    int content = grid.getMeasuredWidth() + 2 * start;
                    if (content < span - gutter) {
                        gutter = ScrollRailRule.cappedGutter(span, content, start, start, bar);
                        params.rightMargin = gutter;
                        super.onMeasure(widthSpec, heightSpec);
                        content = grid.getMeasuredWidth() + 2 * start;
                    }
                    if (getChildCount() > 1) {
                        View rail = getChildAt(1);
                        FrameLayout.LayoutParams railParams = (FrameLayout.LayoutParams) rail.getLayoutParams();
                        float centre = ScrollRailRule.centre(ScrollRailRule.gap(span, content, gutter, start), bar);
                        int margin = Math.max(0, Math.round(centre - railParams.width / 2f));
                        if (railParams.rightMargin != margin) {
                            railParams.rightMargin = margin;
                            super.onMeasure(widthSpec, heightSpec);
                        }
                    }
                }
            }
        };
        ScrollView scroll = new ScrollView(this);
        pageScroll = scroll;
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(centered, new ScrollView.LayoutParams(-1, -2));
        FrameLayout.LayoutParams viewportParams=new FrameLayout.LayoutParams(-1,-1);
        // The page body's two-pass measurement reserves a gutter only on overflow.
        viewportParams.rightMargin=0;
        body.addView(scroll,viewportParams);

        PageScrollRail rail = new PageScrollRail(scroll);
        rail.cards = grid;
        FrameLayout.LayoutParams railParams = new FrameLayout.LayoutParams(
                PodUi.dp(this, ScrollRailMetrics.PAGE_RAIL), ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.END | Gravity.CENTER_VERTICAL);
        railParams.topMargin = PodUi.dp(this, 8);
        railParams.bottomMargin = PodUi.dp(this, 8);
        railParams.rightMargin = PodUi.dp(this, ScrollRailMetrics.PAGE_OUTER);
        body.addView(rail, railParams);
        scroll.setOnScrollChangeListener((view, x, y, oldX, oldY) -> rail.refresh());
        grid.addOnLayoutChangeListener((view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> rail.refresh());
        scroll.post(rail::refresh);
        return body;
    }

    private static PodUi.WindowClass classifyWindow(int width, int height) {
        float ratio = Math.max(1, width) / (float) Math.max(1, height);
        if (ratio < .90f) return PodUi.WindowClass.PORTRAIT;
        if (ratio > 1.50f) return PodUi.WindowClass.WIDE;
        return PodUi.WindowClass.LANDSCAPE;
    }

    private final class PageScrollRail extends View implements ScrollRailTarget {
        private final ScrollView target;
        private View cards;
        private String railTrace;
        private final int[] at = new int[2];
        private final Runnable traceAction = this::traceRail;
        private final ScrollRailInput railInput;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        PageScrollRail(ScrollView target) {
            super(SettingsHubActivity.this);
            this.target = target;
            railInput=new ScrollRailInput(progress->target.scrollTo(0,(int)Math.round(progress*scrollRange())),
                    direction->target.smoothScrollBy(0,direction*Math.max(PodUi.dp(SettingsHubActivity.this,150),Math.round(target.getHeight()*.68f))));
            setClickable(true);
            setContentDescription("Scroll this page up or down");
        }

        void refresh() {
            boolean needed = target.getChildCount() > 0
                    && target.getChildAt(0).getHeight() > target.getHeight();
            setVisibility(needed ? VISIBLE : GONE);
            invalidate();
            // Logged once the page has settled (the first pass lays the cards out before the rail's room).
            if (BuildConfig.DIAGNOSTICS && needed) { removeCallbacks(traceAction); postDelayed(traceAction, 400L); }
        }

        @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            super.onLayout(changed, left, top, right, bottom);
            // DEBUG: the bar moves when the page body measures again; log the settled gaps then too.
            if (BuildConfig.DIAGNOSTICS && changed && getVisibility() == VISIBLE) {
                removeCallbacks(traceAction);
                postDelayed(traceAction, 400L);
            }
        }

        /** DEBUG: the three gaps as laid out (850 side gap rule), one line per change. */
        private void traceRail() {
            View root = getRootView();
            if (!isAttachedToWindow() || cards == null || root == null || getWidth() <= 0 || cards.getWidth() <= 0) return;
            float bar = ScrollRailRule.BAR_DP * PodUi.scale(SettingsHubActivity.this);
            getLocationInWindow(at);
            float centre = at[0] + getWidth() / 2f;
            cards.getLocationInWindow(at);
            // Not placed yet (the bar is not right of the cards): try again once the page has been laid out.
            if (centre <= at[0] + cards.getWidth()) { removeCallbacks(traceAction); postDelayed(traceAction, 400L); return; }
            int window = root.getWidth();
            String line = "page=SettingsHubActivity tag=settings-page window=" + window + " rule=true left=" + at[0]
                    + " cardsToBar=" + Math.round(centre - bar / 2f - (at[0] + cards.getWidth()))
                    + " barToEdge=" + Math.round(window - centre - bar / 2f) + " px";
            if (line.equals(railTrace)) return;
            railTrace = line;
            android.util.Log.i("INAIRScrollRail", line);
        }

        @Override protected void onDraw(Canvas canvas) {
            if (target.getChildCount() == 0) return;
            float width = getWidth();
            float height = getHeight();
            float centerX = width / 2f;
            float trackTop = PodUi.dp(SettingsHubActivity.this, 48);
            float trackBottom = height - trackTop;

            int contentHeight = target.getChildAt(0).getHeight();
            int viewport = Math.max(1, target.getHeight());
            int range = Math.max(1, contentHeight - viewport);
            float trackLength = Math.max(1f, trackBottom - trackTop);
            float thumbHeight = Math.max(PodUi.dp(SettingsHubActivity.this, 30),
                    trackLength * viewport / Math.max(viewport, contentHeight));
            thumbHeight = Math.min(trackLength, thumbHeight);
            float progress = Math.max(0f,
                    Math.min(1f, target.getScrollY() / (float) range));
            float thumbTop = trackTop + progress * (trackLength - thumbHeight);
            float scale=PodUi.scale(SettingsHubActivity.this);
            boolean active=isHovered()||isPressed()||isFocused();
            ScrollRailArtwork.track(canvas,paint,centerX,trackTop,trackBottom,thumbTop,thumbHeight,
                    scale,ScrollRailArtwork.PAGE,active);
            ScrollRailArtwork.arrows(canvas,paint,centerX,PodUi.dp(SettingsHubActivity.this,20),
                    height-PodUi.dp(SettingsHubActivity.this,20),scale,ScrollRailArtwork.PAGE,
                    target.canScrollVertically(-1),target.canScrollVertically(1),active);
        }

        @Override protected void drawableStateChanged(){super.drawableStateChanged();invalidate();}

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            int action=event.getActionMasked();
            boolean consumed=railInput.event(action,event.getPointerCount(),event.getX(),event.getY(),
                    railGeometry(),PodUi.dp(SettingsHubActivity.this,12));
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
            float top=PodUi.dp(SettingsHubActivity.this,48),bottom=getHeight()-top;
            float length=Math.max(1f,bottom-top);int viewport=Math.max(1,target.getHeight());
            int content=target.getChildCount()==0?viewport:target.getChildAt(0).getHeight();
            float height=Math.min(length,Math.max(PodUi.dp(SettingsHubActivity.this,30),length*viewport/Math.max(viewport,content)));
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

        @Override public boolean performClick() {
            super.performClick();
            return true;
        }

    }

    /**
     * A Settings, Permissions or Resources card: its title in the tinted strip across the top (as on All settings),
     * the subtitle as the first grey line below it.
     */
    private LinearLayout card(String title, String subtitle) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        // Rows bleed 10 units into the padding so row text aligns with card text.
        card.setClipToPadding(false);
        card.setPadding(PodUi.dp(this, 16), 0, PodUi.dp(this, 16), PodUi.dp(this, CARD_BOTTOM_DP));
        card.setBackground(PodUi.pageCard(18, this));
        card.setClipToOutline(true);  // the strip follows the rounded corners
        float headingSize = renderedWindowClass == PodUi.WindowClass.PORTRAIT
                ? 14f : 14.75f;
        TextView heading = PodUi.text(this, title, headingSize, PodUi.TEXT);
        heading.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        heading.setAccessibilityHeading(true);
        LinearLayout strip = new LinearLayout(this);
        strip.setTag("settings-card-strip");
        strip.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        strip.setMinimumHeight(PodUi.dp(this, 40));
        strip.setPadding(PodUi.dp(this, 16), PodUi.dp(this, 8), PodUi.dp(this, 16), PodUi.dp(this, 8));
        strip.setBackgroundColor(AllSettingsActivity.STRIP_FILL);
        strip.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams stripParams = lp(-1, -2, 0);
        // The strip reaches past the card's side padding to its edges.
        stripParams.leftMargin = stripParams.rightMargin = -PodUi.dp(this, 16);
        stripParams.bottomMargin = PodUi.dp(this, 10);
        card.addView(strip, stripParams);
        if (subtitle != null && !subtitle.isEmpty()) card.addView(bodyText(subtitle), lp(-1, -2, 0));
        return card;
    }

    private LinearLayout resourceLinkCard(String title, String subtitle, String action, View.OnClickListener open) {
        LinearLayout card = card(title, subtitle);
        TextView summary = (TextView) card.getChildAt(1);
        LinearLayout.LayoutParams summaryParams = (LinearLayout.LayoutParams) summary.getLayoutParams();
        summaryParams.weight = 1f;
        summary.setLayoutParams(summaryParams);
        TextView link = PodUi.textLink(this, action, action);
        link.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        link.setTextColor(PodUi.linkText());
        android.graphics.drawable.Drawable arrow = link.getCompoundDrawablesRelative()[2];
        if (arrow != null) arrow.setTintList(link.getTextColors());
        link.setBackground(PodUi.linkStates(this));
        int side = PodUi.dp(this, 6);
        int vertical = PodUi.dp(this, 4);
        link.setMinHeight(0);
        link.setPaddingRelative(side, vertical, side, 0);
        LinearLayout.LayoutParams linkParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        linkParams.topMargin = PodUi.dp(this, 4);
        linkParams.setMarginStart(-side);
        linkParams.gravity = Gravity.START;
        card.addView(link, linkParams);
        link.setOnClickListener(view -> card.performClick());
        link.setFocusable(false);

        StateListDrawable focus = new StateListDrawable();
        focus.addState(new int[]{android.R.attr.state_focused},
                PodUi.roundRect(Color.TRANSPARENT, PodUi.BLUE, 18, this, 2));
        card.setForeground(focus);
        card.setDefaultFocusHighlightEnabled(false);
        card.setOnClickListener(open);
        card.setFocusable(true);
        card.setContentDescription(title + ". " + subtitle + ". " + action);
        actionSemantics(card, false);
        return card;
    }

    /**
     * The same multi-window distance rule as the Window Controls popup. Settings saves at once;
     * with Use preferred distance the slider only stores the preferred distance, so app windows
     * already open do not move. With Use temporary distance it moves the open windows and
     * saves nothing, like the popup's temporary choice.
     */
    private LinearLayout distanceCard() {
        LinearLayout card = card("Multi-window distance",
                "Set a preferred distance for app windows in multi-window. These settings are"
                        + " also in the Window Controls popup.");
        card.setTag("settings-multiwindow-distance");
        boolean apply = AppPreferences.getStartupApplyWindowDistance(this);
        int timing = AppPreferences.getWindowDistanceTiming(this);
        boolean temporary = distanceTemporary;
        if (temporary && openDistanceState == OPEN_DISTANCE_NONE) readOpenDistance();
        boolean openKnown = temporary && openDistanceState == OPEN_DISTANCE_READ
                && WindowSceneControl.valid(openDistance);
        float saved = WindowSceneControl.step(openKnown ? openDistance
                : AppPreferences.getPreferredWindowDistance(this));
        // Active: the slider does something (stores the preferred distance, or moves the open windows).
        boolean active = temporary ? openKnown : apply;
        PodUi.Selector rule = new PodUi.Selector(this, "Preferred distance", index -> {
            if (index == DISTANCE_TEMPORARY) {
                // Nothing saved: the rule stays as it is for windows that open later.
                if (!distanceTemporary) openDistanceState = OPEN_DISTANCE_NONE;
                distanceTemporary = true;
                refreshCurrentPage();
                return;
            }
            distanceTemporary = false;
            saveDistanceRule(Float.NaN, index == DISTANCE_PREFERRED, timing);
            refreshCurrentPage();  // Also when saving failed: the dropdown goes back to the saved rule.
        });
        rule.setTag("settings-distance-rule");
        rule.setOptions(DISTANCE_CHOICES);
        rule.setSelectedIndex(temporary ? DISTANCE_TEMPORARY : apply ? DISTANCE_PREFERRED : DISTANCE_DISABLED);
        PodUi.Selector when = new PodUi.Selector(this, "When to apply", index -> {
            if (saveDistanceRule(Float.NaN, true, index)) refreshCurrentPage();
        });
        when.setTag("settings-distance-timing");
        when.setOptions(WindowSceneControl.TIMING_LABELS);
        when.setSelectedIndex(timing);
        LinearLayout whenColumn = selectorColumn("When to apply", when);
        whenColumn.setVisibility(apply && !temporary ? View.VISIBLE : View.GONE);
        card.addView(new DistanceChoices(selectorColumn("Preferred distance", rule), whenColumn,
                Math.max(rule.preferredWidthPx(), when.preferredWidthPx())), lp(-1, -2, 12));

        LinearLayout valueRow = new LinearLayout(this);
        valueRow.setOrientation(LinearLayout.HORIZONTAL);
        valueRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = PodUi.text(this, temporary ? "Open windows' distance" : "Window distance", 13.5f,
                active ? PodUi.TEXT : PodUi.DISABLED_TEXT);
        name.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        valueRow.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView value = PodUi.text(this, temporary && !openKnown ? "–"
                : String.format(Locale.US, "%.1f", saved), 14.5f, active ? PodUi.BLUE : PodUi.DISABLED_TEXT);
        value.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        value.setTag("settings-distance-value");
        valueRow.addView(value, new LinearLayout.LayoutParams(-2, -2));
        card.addView(valueRow, lp(-1, -2, 14));

        android.widget.SeekBar slider = new android.widget.SeekBar(this);
        slider.setTag("settings-distance-slider");
        slider.setMax(Math.round((WindowSceneControl.MAX_DISTANCE
                - WindowSceneControl.MIN_DISTANCE) * 10f));
        slider.setProgress(Math.round((saved - WindowSceneControl.MIN_DISTANCE) * 10f));
        // Disabled is a solid gray (not a faded blue), like the popup's slider.
        int sliderColor = active ? PodUi.BLUE : Color.rgb(96, 100, 108);
        slider.setProgressTintList(android.content.res.ColorStateList.valueOf(sliderColor));
        slider.setThumbTintList(android.content.res.ColorStateList.valueOf(sliderColor));
        slider.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(
                Color.rgb(64, 68, 76)));
        slider.setEnabled(active);
        slider.setContentDescription("Window distance " + String.format(Locale.US, "%.1f", saved));
        card.addView(slider, lp(-1, 48, 2));
        PodUi.hoverSelf(slider);  // Hover

        LinearLayout range = new LinearLayout(this);
        range.setOrientation(LinearLayout.HORIZONTAL);
        int rangeColor = active ? PodUi.SECONDARY : PodUi.DISABLED_TEXT;
        TextView closer = PodUi.text(this, "1.3 · Closer", 12.5f, rangeColor);
        closer.setGravity(Gravity.START);
        range.addView(closer, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView farther = PodUi.text(this, "9.0 · Farther", 12.5f, rangeColor);
        farther.setGravity(Gravity.END);
        range.addView(farther, new LinearLayout.LayoutParams(0, -2, 1f));
        card.addView(range, lp(-1, -2, 0));

        // Puts the saved distance back to Toolkit's default; open windows are not moved.
        float defaultDistance = WindowSceneControl.DEFAULT_DISTANCE;
        Button resetDistance = PodUi.pageButton(this, String.format(Locale.US,
                "Reset distance to %.1f", defaultDistance), false);
        resetDistance.setTag("settings-reset-window-distance");
        resetDistance.setEnabled(apply && Math.abs(saved - defaultDistance) >= .05f);
        // Reset is for the saved distance; Use temporary distance saves nothing.
        resetDistance.setVisibility(temporary ? View.GONE : View.VISIBLE);
        resetDistance.setOnClickListener(view -> ToolkitDialog.builder(this)
                .setTitle("Reset preferred distance?")
                .setMessage(String.format(Locale.US, "The saved distance goes back to %.1f. "
                        + "Windows that are already open stay where they are.", defaultDistance))
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Reset", (dialog, which) -> {
                    saveDistanceRule(defaultDistance, true, timing);
                    refreshCurrentPage();
                }).show());
        resetDistance.setMinimumWidth(PodUi.dp(this, 168));
        LinearLayout.LayoutParams resetDistanceParams = lp(-1, 44, 12);
        resetDistanceParams.width = ViewGroup.LayoutParams.WRAP_CONTENT;
        card.addView(resetDistance, resetDistanceParams);
        card.addView(bodyText(temporary
                ? openKnown ? "The slider moves the app windows open now. Nothing is saved: windows that open later "
                        + (apply ? "use your preferred distance." : "keep INAIR's distance.")
                : openDistanceState == OPEN_DISTANCE_READ
                        ? "Needs Multi-window with Toolkit's controls running."
                        : "Reading the open windows' distance…"
                : apply
                ? "Changes here apply to app windows that open later. To move open windows now, use Window Controls."
                : "Toolkit leaves the window distance to INAIR. Choose Use preferred distance to set one."),
                lp(-1, -2, temporary ? 12 : 8));

        android.widget.SeekBar.OnSeekBarChangeListener tracker =
                new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar bar, int progress,
                    boolean user) {
                float distance = sliderDistance(progress);
                value.setText(String.format(Locale.US, "%.1f", distance));
                bar.setContentDescription("Window distance "
                        + String.format(Locale.US, "%.1f", distance));
                resetDistance.setEnabled(Math.abs(distance - defaultDistance) >= .05f);
                if (temporary && user) {
                    // Move the open windows now; the bridge sends only the latest value.
                    openDistance = distance;
                    privilege.previewOpenWindowDistance(distance);
                }
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar bar) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar bar) {
                if (!temporary) saveDistanceRule(sliderDistance(bar.getProgress()), true, timing);
            }
        };
        slider.setOnSeekBarChangeListener(tracker);
        // Keyboard/D-pad adjustments have no touch-stop callback.
        slider.setOnKeyListener((view, code, event) -> {
            if (!temporary && event.getAction() == android.view.KeyEvent.ACTION_UP)
                saveDistanceRule(sliderDistance(slider.getProgress()), true, timing);
            return false;
        });
        return card;
    }

    /** Use temporary distance sits between Disabled and Use preferred distance, as in Window Controls. */
    static final int DISTANCE_DISABLED = 0, DISTANCE_TEMPORARY = 1, DISTANCE_PREFERRED = 2;
    static final String[] DISTANCE_CHOICES = {"Disabled", "Use temporary distance", "Use preferred distance"};

    /** Asks the helper once for the open windows' distance, then rebuilds the card with it. */
    private void readOpenDistance() {
        openDistanceState = OPEN_DISTANCE_READING;
        privilege.readOpenWindowDistance(distance -> {
            if (isDestroyed() || !distanceTemporary || openDistanceState != OPEN_DISTANCE_READING) return;
            openDistance = distance;
            openDistanceState = OPEN_DISTANCE_READ;
            refreshCurrentPage();
        });
    }

    private static float sliderDistance(int progress) {
        return WindowSceneControl.step(WindowSceneControl.MIN_DISTANCE + progress / 10f);
    }

    /** One commit, then the connected helper gets the whole rule. */
    private boolean saveDistanceRule(float distance, boolean apply, int timing) {
        if (!AppPreferences.saveWindowDistanceRule(this, distance, apply, timing)) return false;
        privilege.configureWindowSceneAutomationFromPreferences();
        return true;
    }

    static final String SINGLE_WINDOW_LABEL = "Single window · When switching apps";
    static final String MULTI_WINDOW_LABEL = "Multi-window · When all 6 windows are open";
    /** The start of the note under that dropdown, so it isn’t read as covering the Single window one too. */
    static final String MULTI_WINDOW_ONLY = "Multi-window only:";
    static final String[] PREVIOUS_WINDOW_CHOICES = {"Keep open", "Ask before closing · Default", "Close automatically"};
    static final String[] FULL_WINDOW_CHOICES = {"Let INAIR decide · Default", "Ask which window to close",
            "Keep all 6 windows open"};

    /** One card for both modes: what happens to a window when switching apps, and when all 6 windows are open. */
    private LinearLayout windowBehaviorCard() {
        LinearLayout card = card("App window behavior",
                "Choose what happens to your open windows when you open another app or bring an existing app to the front.");
        card.setTag("settings-window-behavior");

        PodUi.Selector single = new PodUi.Selector(this, SINGLE_WINDOW_LABEL, index -> {
            if (index == AppPreferences.getPreviousWindowPolicy(this)) return;
            if (index == 2) ToolkitDialog.builder(this).setTitle("Close previous windows automatically?")
                    .setMessage("Unsaved work may be lost and playback may stop. Only the previous window is closed, after the new app opens in single-window mode.")
                    .setNegativeButton("Cancel", (d, w) -> refreshCurrentPage())
                    .setOnCancelListener(d -> refreshCurrentPage())  // the dropdown goes back to the saved choice
                    .setPositiveButton("Enable", (d, w) -> savePreviousWindowPolicy(2)).show();
            else savePreviousWindowPolicy(index);
        });
        single.setTag("settings-previous-window-policy");
        single.setOptions(PREVIOUS_WINDOW_CHOICES);
        single.setSelectedIndex(Math.max(0, Math.min(PREVIOUS_WINDOW_CHOICES.length - 1,
                AppPreferences.getPreviousWindowPolicy(this))));
        card.addView(windowPolicyColumn(SINGLE_WINDOW_LABEL, single), lp(-1, -2, 8));

        PodUi.Selector multi = new PodUi.Selector(this, MULTI_WINDOW_LABEL, index -> {
            if (index == AppPreferences.getFullWindowPolicy(this)) return;
            AppPreferences.setFullWindowPolicy(this, index);
            privilege.setFullWindowPolicy(index);
            refreshCurrentPage();
        });
        multi.setTag("settings-full-window-policy");
        multi.setOptions(FULL_WINDOW_CHOICES);
        multi.setSelectedIndex(Math.max(0, Math.min(FULL_WINDOW_CHOICES.length - 1,
                AppPreferences.getFullWindowPolicy(this))));
        card.addView(windowPolicyColumn(MULTI_WINDOW_LABEL, multi), lp(-1, -2, 12));

        String scope = MULTI_WINDOW_ONLY + " Applies when Toolkit’s App Drawer or an automation opens a new app window."
                + " Apps opened from INAIR Home or the Dock aren’t affected.";
        if (AppPreferences.getFullWindowPolicy(this) == WindowCapacity.KEEP)
            scope += " When all six are open, Toolkit skips the new app.";
        TextView note = bodyText("");
        android.text.SpannableString labeled = new android.text.SpannableString(scope);
        labeled.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, MULTI_WINDOW_ONLY.length(), 0);
        note.setText(labeled);
        note.setTag("settings-full-window-note");
        card.addView(note, lp(-1, -2, 8));
        return card;
    }

    /**
     * A dropdown under its wrapping label. The dropdown carries the same text as its accessible name, so the
     * visible label is hidden from screen readers rather than read twice.
     */
    private LinearLayout windowPolicyColumn(String label, PodUi.Selector selector) {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        TextView heading = PodUi.readingText(this, label, 12.5f, PodUi.SECONDARY);
        heading.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        heading.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        column.addView(heading, lp(-1, -2, 0));
        column.addView(selector, lp(-1, -2, 6));
        return column;
    }

    private LinearLayout selectorColumn(String label, PodUi.Selector selector) {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        TextView heading = PodUi.text(this, label, 12.5f, PodUi.SECONDARY);
        heading.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        column.addView(heading, lp(-1, -2, 0));
        column.addView(selector, lp(-1, -2, 6));
        return column;
    }

    /**
     * The rule and timing dropdowns: two equal columns when both labels fit on one line,
     * stacked otherwise (portrait, or a narrow card in the two-column layout). With the rule
     * off, the first column keeps its place and width.
     */
    private final class DistanceChoices extends LinearLayout {
        private final View first, second;
        private final int columnWidth, gap;
        private final LayoutParams firstSide = new LayoutParams(0, -2, 1f);
        private final LayoutParams secondSide = new LayoutParams(0, -2, 1f);
        private final LayoutParams firstStack = new LayoutParams(-1, -2);
        private final LayoutParams secondStack = new LayoutParams(-1, -2);
        private int applied = -1;

        DistanceChoices(View first, View second, int columnWidth) {
            super(SettingsHubActivity.this);
            this.first = first;
            this.second = second;
            this.columnWidth = columnWidth;
            gap = PodUi.dp(getContext(), 12);
            secondSide.setMarginStart(gap);
            secondStack.topMargin = PodUi.dp(getContext(), 8);
            addView(first);
            addView(second);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            boolean sideBySide = MeasureSpec.getSize(widthSpec) >= columnWidth * 2 + gap;
            int orientation = sideBySide ? HORIZONTAL : VERTICAL;
            if (applied != orientation) {
                applied = orientation;
                setOrientation(orientation);
                setWeightSum(sideBySide ? 2f : -1f);
                first.setLayoutParams(sideBySide ? firstSide : firstStack);
                second.setLayoutParams(sideBySide ? secondSide : secondStack);
            }
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    /** Hairline between groups inside a card. */
    private View divider() {
        View line = new View(this);
        line.setBackgroundColor(PodUi.BORDER);
        line.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return line;
    }

    /** Full-width row whose text aligns with the card text; background bleeds outward. */
    private LinearLayout.LayoutParams rowParams(int topDp) {
        LinearLayout.LayoutParams params = lp(-1, -1, topDp);
        params.setMarginStart(-PodUi.dp(this, 10));
        params.setMarginEnd(-PodUi.dp(this, 10));
        return params;
    }

    private void styleSwitchRow(android.widget.Switch control) {
        PodUi.styleSwitch(control);
        control.setMinHeight(PodUi.dp(this, 48));
        control.setPadding(PodUi.dp(this, 10), 0, PodUi.dp(this, 10), 0);
        control.setBackground(rowBackground(false));
        control.setDefaultFocusHighlightEnabled(false);
    }

    /** Invisible at rest; blue focus, neutral hover; explicit tint+outline when selected. */
    private StateListDrawable rowBackground(boolean selected) {
        return GlassSurface.optionRow(this, 12, selected);  // See-through, the shared blue
    }

    private LinearLayout navRow(String label, String value, int valueColor,
            View.OnClickListener action) {
        return listRow(label, null, value, valueColor, PodUi.TEXT, action);
    }

    /** Title (+ optional detail) at the start, state value and chevron at the end. */
    private LinearLayout listRow(String title, String detail, String value, int valueColor,
            int titleColor, View.OnClickListener action) {
        return listRow(title, detail, value, valueColor, titleColor, PodUi.SECONDARY, action);
    }

    private LinearLayout listRow(String title, String detail, String value, int valueColor,
            int titleColor, int detailColor, View.OnClickListener action) {
        boolean portrait = renderedWindowClass == PodUi.WindowClass.PORTRAIT;
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(PodUi.dp(this, 48));
        row.setPadding(PodUi.dp(this, 10), PodUi.dp(this, 6),
                PodUi.dp(this, 10), PodUi.dp(this, 6));
        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.addView(PodUi.readingText(this, title, portrait ? 14f : 14.5f, titleColor),
                new LinearLayout.LayoutParams(-1, -2));
        if (detail != null) {
            labels.addView(PodUi.readingText(this, detail, portrait ? 12f : 12.5f,
                    detailColor), lp(-1, -2, 2));
        }
        row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1f));
        if (value != null && !value.isEmpty()) {
            TextView state = PodUi.readingText(this, value, 13f,
                    valueColor == PodUi.BLUE ? Color.rgb(79, 151, 255) : valueColor);
            state.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            state.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_END);
            // Status carries recovery information; wrap it rather than hide it.
            state.setEllipsize(null);
            state.setMaxWidth(PodUi.dp(this, portrait ? 128 : 240));
            LinearLayout.LayoutParams stateParams = new LinearLayout.LayoutParams(-2, -2);
            stateParams.setMarginStart(PodUi.dp(this, 10));
            row.addView(state, stateParams);
            // In a very narrow window the value gives way, so the title never breaks inside a word.
            TextView name = (TextView) labels.getChildAt(0);
            labels.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                if (right - left == oldRight - oldLeft) return;
                state.post(() -> {  // The value has its width by then
                    float longest = 0f;
                    for (String word : name.getText().toString().split(" "))
                        longest = Math.max(longest, name.getPaint().measureText(word));
                    int missing = (int) Math.ceil(longest) + 1 - labels.getWidth(), width = state.getWidth() - missing;
                    if (missing > 1 && width >= PodUi.dp(this, 48)) state.setMaxWidth(width);
                });
            });
        }
        if (action != null) {
            TextView chevron = PodUi.text(this, "›", 18, PodUi.SECONDARY);
            GlassSurface.followRow(chevron, GlassSurface.OPTION_ARROW);
            LinearLayout.LayoutParams chevronParams = new LinearLayout.LayoutParams(-2, -2);
            chevronParams.setMarginStart(PodUi.dp(this, 8));
            row.addView(chevron, chevronParams);
            row.setClickable(true);
            row.setFocusable(true);
            row.setDefaultFocusHighlightEnabled(false);
            row.setBackground(rowBackground(false));
            row.setOnClickListener(action);
        }
        row.setContentDescription(value == null || value.isEmpty() ? title
                : title + " · " + value);
        if (action != null) actionSemantics(row, false);
        return row;
    }

    /** Composite rows retain the role of the controls they visually replace. */
    private void actionSemantics(LinearLayout row, boolean radio) {
        row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        for (int i = 0; i < row.getChildCount(); i++)
            row.getChildAt(i).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host,
                    android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(radio ? android.widget.RadioButton.class.getName() : Button.class.getName());
                if (radio) { info.setCheckable(true); info.setChecked(host.isSelected()); }
            }
        });
    }

    /** Single-choice row: explicit radio mark plus a tinted, outlined selected state. */
    private LinearLayout optionRow(String title, String detail, boolean selected) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(PodUi.dp(this, 56));
        row.setPadding(PodUi.dp(this, 10), PodUi.dp(this, 8),
                PodUi.dp(this, 10), PodUi.dp(this, 8));
        row.setClickable(true);
        row.setFocusable(true);
        row.setDefaultFocusHighlightEnabled(false);
        row.setSelected(selected);
        row.setBackground(rowBackground(selected));
        row.setContentDescription(title + ". " + detail + (selected ? " Selected." : ""));
        FrameLayout radio = new FrameLayout(this);
        radio.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(Color.TRANSPARENT);
        ring.setStroke(PodUi.dp(this, 2), selected ? PodUi.BLUE : PodUi.SECONDARY);
        View ringView = new View(this);
        ringView.setBackground(ring);
        radio.addView(ringView, new FrameLayout.LayoutParams(
                PodUi.dp(this, 20), PodUi.dp(this, 20), Gravity.CENTER));
        if (selected) {
            GradientDrawable dot = new GradientDrawable();
            dot.setShape(GradientDrawable.OVAL);
            dot.setColor(PodUi.BLUE);
            View dotView = new View(this);
            dotView.setBackground(dot);
            radio.addView(dotView, new FrameLayout.LayoutParams(
                    PodUi.dp(this, 10), PodUi.dp(this, 10), Gravity.CENTER));
        }
        LinearLayout.LayoutParams radioParams = new LinearLayout.LayoutParams(
                PodUi.dp(this, 24), PodUi.dp(this, 24));
        radioParams.setMarginEnd(PodUi.dp(this, 12));
        row.addView(radio, radioParams);
        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        TextView name = PodUi.readingText(this, title, 14f, PodUi.TEXT);
        name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        labels.addView(name, new LinearLayout.LayoutParams(-1, -2));
        labels.addView(bodyText(detail), lp(-1, -2, 2));
        row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1f));
        actionSemantics(row, true);
        return row;
    }

    private TextView bodyText(String text) {
        // Descriptions keep their last two words together (no word alone on the last line), like 863's
        // reading text elsewhere.
        TextView view = PodUi.readingText(this, text,
                renderedWindowClass == PodUi.WindowClass.PORTRAIT ? 12.5f : 13f,
                PodUi.SECONDARY);
        view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        view.setLineSpacing(0, 1.12f);
        return view;
    }

    private Button headerButton(String text, String description) {
        Button button = PodUi.pageButton(this, text, false);
        button.setContentDescription(description);
        button.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
                22f * PodUi.scale(this));
        button.setPadding(0, 0, 0, 0);
        return button;
    }

    private void savePreviousWindowPolicy(int value) {
        AppPreferences.setPreviousWindowPolicy(this,value);
        privilege.setPreviousWindowPolicy(value);
        refreshCurrentPage();
    }


    private void requestNotificationAccess() {
        if (!activityResumed || notificationGrantBusy) return;
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            if (privilege == null || !privilege.isConnected()) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 41);
                return;
            }
            int ticket = ++notificationGrantEpoch;
            notificationGrantBusy = true;
            refreshCurrentPage();
            privilege.grantToolkitNotificationPermission(accepted -> {
                if (ticket != notificationGrantEpoch) return;
                notificationGrantBusy = false;
                if (!activityResumed || isFinishing() || isDestroyed()) return;
                // Permission is observed separately from Android's per-channel settings.
                boolean granted = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
                refreshCurrentPage();
                if (!granted) {
                    ToolkitDialog.builder(this).setTitle("Notification permission")
                            .setMessage("Notification access was not confirmed. You can use Android's permission prompt instead.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Android permission", (dialog, which) -> {
                                if (activityResumed && !isFinishing() && !isDestroyed())
                                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 41);
                            }).show();
                }
            });
        } else {
            try {
                ExternalUiScaleRecovery.markExternalLaunch();
                startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
            } catch (RuntimeException exception) {
                Toast.makeText(this, "Notification settings are unavailable",
                        Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void requestMicrophoneAccess() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            if (privilege != null && privilege.isConnected()) {
                AppPreferences.PrivilegeMode selected =
                        AppPreferences.getPrivilegeMode(this);
                String backend = selected == AppPreferences.PrivilegeMode.ROOT
                        ? "Root" : "Shizuku";
                Toast.makeText(this, "Repairing microphone access with " + backend + "…",
                        Toast.LENGTH_SHORT).show();
                privilege.setToolkitRuntimePermission(
                        Manifest.permission.RECORD_AUDIO, true, accepted ->
                                pageHost.postDelayed(() -> {
                                    boolean granted = checkSelfPermission(
                                            Manifest.permission.RECORD_AUDIO)
                                            == PackageManager.PERMISSION_GRANTED;
                                    if (accepted && granted) {
                                        Toast.makeText(this,
                                                "Microphone access granted",
                                                Toast.LENGTH_SHORT).show();
                                        refreshCurrentPage();
                                    } else {
                                        Toast.makeText(this,
                                                "Protected repair was unavailable · using Android prompt",
                                                Toast.LENGTH_SHORT).show();
                                        requestPermissions(new String[]{
                                                Manifest.permission.RECORD_AUDIO}, 42);
                                    }
                                }, 350L));
                return;
            }
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 42);
            return;
        }
        ToolkitDialog.builder(this)
                .setTitle("Microphone access")
                .setMessage("Microphone access is allowed. Toolkit listens only while Sound Meter is open, "
                        + "or after you tap a microphone button.")
                .setPositiveButton("Open app permissions", (dialog, which) ->
                        openAppPermissionSettings())
                .setNegativeButton("Done", null)
                .show();
    }

    private void openAppPermissionSettings() {
        try {
            ExternalUiScaleRecovery.markExternalLaunch();
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        } catch (RuntimeException exception) {
            Toast.makeText(this, "App permission settings are unavailable",
                    Toast.LENGTH_SHORT).show();
        }
    }

    /** Bluetooth mouse access. Shizuku or root grants it in one tap; otherwise Android's prompt. */
    private void requestNearbyAccess() {
        if (BluetoothMouseController.permissions(this)) {
            permissionInfo("Nearby devices", "Nearby-device access is allowed. Toolkit uses it only while the "
                    + "Bluetooth Input page is in use.");
            return;
        }
        if (nearbyGrantBusy) return;
        if (privilege != null && privilege.isConnected()) {
            nearbyGrantBusy = true;
            refreshCurrentPage();
            try {
                privilege.grantToolkitBluetoothPermissions(result -> {
                    nearbyGrantBusy = false;
                    if (!BluetoothMouseController.permissions(this) && Build.VERSION.SDK_INT >= 31) {
                        Toast.makeText(this, "Protected repair was unavailable · using Android prompt",
                                Toast.LENGTH_SHORT).show();
                        requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT,
                                Manifest.permission.BLUETOOTH_ADVERTISE}, 43);
                    }
                    refreshCurrentPage();
                });
            } catch (RuntimeException uncertain) {
                nearbyGrantBusy = false; // an uncertain grant is never retried automatically
                refreshCurrentPage();
            }
            return;
        }
        if (Build.VERSION.SDK_INT >= 31) requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_ADVERTISE}, 43);
    }

    /** Location for the true-north offset. Android lets the user choose approximate or precise. */
    private void requestLocationAccess() {
        if (CompassNorthSettings.precisePermitted(this)) {
            permissionInfo("Location", "Precise location is allowed. Toolkit asks for a location only when you "
                    + "tap Get offset from my location in Utilities, and saves only the offset.");
            return;
        }
        requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION}, 44);
    }

    /** Camera, which Android requires before a USB video device can be opened. */
    private void requestCameraAccess() {
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            permissionInfo("Camera", "Camera access is allowed. Toolkit opens a camera only while the USB camera "
                    + "widget is showing.");
            return;
        }
        requestPermissions(new String[]{Manifest.permission.CAMERA}, 45);
    }

    private void permissionInfo(String title, String message) {
        ToolkitDialog.builder(this).setTitle(title).setMessage(message)
                .setPositiveButton("Open app permissions", (dialog, which) -> openAppPermissionSettings())
                .setNegativeButton("Done", null).show();
    }

    @Override public void onRequestPermissionsResult(int requestCode,
            String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode >= 41 && requestCode <= 45) refreshCurrentPage();
        // Android answers at once (no prompt) after "Don't allow" twice: point to app settings instead.
        if (requestCode >= 43 && requestCode <= 45 && permissions.length > 0 && grantResults.length > 0
                && grantResults[0] != PackageManager.PERMISSION_GRANTED
                && !(requestCode == 44 && CompassNorthSettings.locationPermitted(this)) // approximate chosen
                && !shouldShowRequestPermissionRationale(permissions[0])) {
            permissionInfo("Allow in Android settings", "Android won't ask again. Open app permissions to "
                    + "allow it there.");
        }
    }

    private LinearLayout.LayoutParams lp(int widthDp, int heightDp, int topDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                widthDp < 0 ? ViewGroup.LayoutParams.MATCH_PARENT : PodUi.dp(this, widthDp),
                heightDp < 0 ? ViewGroup.LayoutParams.WRAP_CONTENT : PodUi.dp(this, heightDp));
        params.topMargin = PodUi.dp(this, topDp);
        return params;
    }

    private LinearLayout.LayoutParams cardParams(int topDp) {
        return lp(-1, -1, topDp);
    }
}
