package app.inairos.toolkit;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.InsetDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.Space;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

public final class PerAppAutomationsActivity extends RestrictedSettingsActivity {
    static final String TITLE = "Automations";
    static final String MANAGE_DEFAULTS = "Manage defaults";
    static final int MANAGE_PAD_DP = 8;
    private static final int EDITOR_TEXT_INSET = 8;
    /** How far the Copy from link's touch area reaches into the empty top of the first action row. */
    static final int COPY_LINK_OVERLAP_DP = 14;
    private static final int EDITOR_ACTION_INDENT = 12;
    private static final int EDITOR_ACTION_OFFSET = -4;
    private static final int EDITOR_WINDOW_OFFSET = 12;
    static final String EXTRA_PACKAGE = "automation_package";
    static final String EXTRA_SECTION = "automation_section";
    // Turned off sits right after All rules; Fan mode stays last (dropped without a fan).
    // Recenter or fullscreen (932's "when it opens" actions) had no filter. Rules with a wait.
    // Apps in a group, and apps with close actions (before Fan mode, which stays last).
    private static final String[] FILTERS = {"All rules", "Turned off", "Window layout", "Window position", "AI 3D",
            "Gesture mode", "Recenter or fullscreen", "With a wait", "In a group", "When it closes", "Fan mode"};
    // IDs remain stable across menu reordering and old saved activity state.
    private static final int[] MENU_IDS = {1, 8, 7, 9, 4, 5, 2, 10, 3, 6};
    private static final int ACTION_SECTION = 4;
    private static final int FILTER_WINDOW_POSITION = 3, FILTER_RECENTER_FULLSCREEN = 6, FILTER_FAN_MODE = 10;
    private static final int MULTI_WINDOW_FILTERS = (1 << FILTER_WINDOW_POSITION) | (1 << FILTER_RECENTER_FULLSCREEN);
    private static final String[] SORT_LABELS = {"Name A to Z", "Name Z to A", "Last triggered"};
    private static final int SORT_DESCENDING = 1, SORT_LAST_TRIGGERED = 2;
    static final String TURNED_OFF = "Turned off";
    private static final AppPreferences.WindowLayout[] APP_LAYOUTS = {
            AppPreferences.WindowLayout.DEFAULT, AppPreferences.WindowLayout.FOLLOW,
            AppPreferences.WindowLayout.PORTRAIT, AppPreferences.WindowLayout.LANDSCAPE,
            AppPreferences.WindowLayout.WIDE
    };
    private static final int[] POSITIONS = {WindowPositionRules.DEFAULT, WindowPositionRules.TOP_CENTER,
            WindowPositionRules.BOTTOM_CENTER, WindowPositionRules.CENTER};  // This order
    private static final int[] AI3D = {Ai3dRules.UNCHANGED, Ai3dRules.ENABLE, Ai3dRules.DISABLE};
    private static final String[] AI3D_ACTIONS = {"Leave unchanged", "On", "Off"};
    // Each action reads as a condition line with its action indented beneath it.
    private static final String TRIGGER_SUFFIX = " is open", CLOSES_SUFFIX = " closes";
    // Each window mode has its own tab, so the conditions no longer name a window mode.
    private static final String AI3D_CONDITION = "In 3D display mode";
    private static final String AI3D_NOTE = "Makes the app window a full-screen app window.";
    private static final String FAN_CONDITION = "While on screen";
    static final String FAN_SHARED = "Same in both modes";
    private static final String LAYOUT_UNSET = "Window layout";
    private static final String POSITION_UNSET = "Window position";
    private static final String SPACE_CONDITION = "In the PC stream";
    private static final String TOOLKIT_LAYOUT_NOTE = "Applies to Toolkit's main window in both window modes.";
    private static final String AI3D_UNSET = "AI 3D";
    private static final String FAN_UNSET = "Fan mode";
    // Gesture mode while the app is focused. Values are the stored codes: -1 unset, 0 Native Air Mouse,
    // otherwise the mode's ordinal + 1 (Window distance is temporary and not offered). gestureCodes() lists them
    // in your Custom gestures order.
    private static final String GESTURE_CONDITION = "While focused";
    /** In Multi-window an app's gesture mode applies while it is INAIR's fullscreen app. */
    private static final String GESTURE_CONDITION_MULTI = "While fullscreen";
    private static final String GESTURE_UNSET = "Gesture mode";
    // "Wait before running"; the display automations' Window Controls / App Drawer row is "Show".
    static final String WAIT_LABEL = "Wait before running";
    static final String SHOW_LABEL = "Show", THEN_SHOW_LABEL = "Then show", GAP_LABEL = "Then wait";
    /** A wait on a line: "then wait" after an action, "· wait" after the display condition. */
    static final String GAP_INLINE = "then wait", CONDITION_WAIT = "· wait";
    private static final int ACTION_WAIT_GAP_DP = 5;
    // App rules wait per action (layout, position, AI 3D and fan mode apply as INAIR places the window).
    static final String GESTURE_WAIT_LABEL = "Wait before gesture mode", OPEN_WAIT_LABEL = "Wait before it runs";
    // Window position and AI 3D get their own waits too (layout and fan mode don't: INAIR sets the
    // layout as the app launches, and fan mode follows what's on screen).
    static final String POSITION_WAIT_LABEL = "Wait before window position", AI3D_WAIT_LABEL = "Wait before AI 3D";
    // Each wait's editor says what the automation already waits; Default keeps exactly that.
    // A set wait replaces the built-in time, which is the shortest
    // wait, so each line says what the wait counts from and its shortest time.
    static final String BUILT_IN_CONNECT = "Counts from when it's ready: about 3 seconds after the display connects, "
            + "once INAIR Home or an app is in front and 2D or 3D is chosen.";
    static final String BUILT_IN_MODE3D = "Counts from when it's ready: once INAIR Home or an app is in front, and at "
            + "least 4 seconds after another display automation ran.";
    static final String BUILT_IN_AFTER_SHOW = "Without a wait, the next action follows right away.";
    // The display automations' waits after Go to desktop, Recenter view and Show.
    static final String BUILT_IN_AFTER_DESKTOP = "Counts from going to the desktop. Shortest: 0.6 seconds when an app "
            + "was fullscreen.";
    static final String BUILT_IN_AFTER_RECENTER = "Counts from the recenter. Shortest: 0.6 seconds.";
    static final String BUILT_IN_AFTER_CONTROLS = "Counts from when Window Controls closes.";
    static final String BUILT_IN_AFTER_APP = "Counts from when the app opens. Shortest: 1.5 seconds.";
    static final String BUILT_IN_GESTURE = "Counts from when the app gets focus. Shortest: 0.4 seconds.";
    static final String BUILT_IN_GESTURE_MULTI = "Counts from when the app goes fullscreen. Shortest: about 1 second.";
    static final String BUILT_IN_OPEN = "Counts from when a new window opens. Shortest: about 1.3 seconds.";
    static final String BUILT_IN_POSITION = "Counts from when a new window opens. Shortest: right away (Center: about "
            + "0.6 seconds).";
    static final String BUILT_IN_AI3D = "Counts from when the app opens or you come back to it. Shortest: right away.";
    /** The same built-in times on the chips while no wait is set ("actual seconds", not "Default"). */
    // The 3D triggers show "0 s" (it was "0–4 s", which read like a value); the 4 s gap is in the line.
    static final String CHIP_CONNECT = "3 s", CHIP_MODE3D = "0 s", CHIP_AFTER_SHOW = "0 s",
            CHIP_AFTER_APP = "1.5 s", CHIP_GESTURE = "0.4 s", CHIP_OPEN = "1.3 s", CHIP_AFTER_SCENE = "0.6 s",
            CHIP_POSITION = "0 s", CHIP_AI3D = "0 s";
    // A mode chosen by hand now stays until you leave the app. What happens on leaving is its own
    // choice under the mode; an app with its own gesture mode always uses its own.
    private static final String GESTURE_NOTE = "A mode you choose yourself stays until you leave the app. Another app "
            + "with its own gesture mode uses its own.";
    private static final String GESTURE_NOTE_MULTI = "Only while the app is fullscreen; leaving fullscreen counts as "
            + "leaving the app. A mode you choose yourself stays until you leave it.";
    /** The leave row tucks under the raised mode row, as the notes do. */
    private static final int LEAVE_ROW_TUCK = 18;
    // Recenter view and App fullscreen when the app opens (on the Multi-window tab, new windows only).
    private static final String OPEN_CONDITION = "When it opens";
    private static final String OPEN_UNSET = "Recenter or fullscreen";
    // "Leave unchanged" everywhere; "Fullscreen and recenter" is gone (fullscreen is just fullscreen).
    static final String[] OPEN_LABELS = {"Leave unchanged", "Recenter view", "Make it fullscreen"};
    static final String RAN_POPUP_LABEL = "Show a popup when an automation runs";
    /** The actions under each card's name; off shows just the name and its status. */
    static final String CARD_DETAILS_LABEL = "Show action details on cards";
    static final String CARD_DETAILS_NOTE = "Off: each card shows how many actions each tab has. Point at the count "
            + "to see them, or tap it to keep the list open.";
    // Leaving fullscreen is Go to desktop (INAIR's top bar, or a button, touch zone or drawn gesture).
    private static final String OPEN_NOTE = "Once per new window, about a second after it opens. Fullscreen needs the "
            + "window in front. To leave fullscreen, use Go to desktop in INAIR's top bar or as a button action.";
    private static final String HEAT_SILENT = "AI 3D runs hot. Silent may let the Pod get warm.";
    private static final String HEAT_OFF = "AI 3D runs hot. Turning the fan off may let the Pod get warm.";
    private static final int BLOCK_DIVIDER = Color.argb(20, 255, 255, 255);
    private static final int FAN_HELP_BODY = Color.rgb(195, 203, 212);

    private PerAppAutomationsView page;
    private SearchKeyboard searchKeyboard;
    private EditText search;
    private PodUi.Selector filterMenu;
    private TextView resultCount;
    private String selectedPackage, query = "";
    /**
     * The app the open automation
     * is saved for. selectedPackage is the draft's app; Save moves the automation when they differ.
     */
    private String savedPackage;
    private final Map<String, String> names = new java.util.HashMap<>();
    private Map<String, PerAppAutomationSettings.Rule> rules = Map.of();
    private record SavedApp(AutomationRuleList.Item item, List<String> words, PerAppAutomationSettings.Rule rule, boolean grouped) {}
    private final List<SavedApp> library = new ArrayList<>();
    private Map<String, PerAppAutomationSettings.Rule> indexedRules;
    private boolean indexedFan;
    private int indexedTab = -2;
    /** The Manage defaults choice to show each card's actions (read when the list is indexed). */
    private boolean cardDetails = true;
    /** Switched-off apps and when each rule last ran (merged from the helper on resume). */
    private java.util.Set<String> offApps = java.util.Set.of();
    private Map<String, Long> triggers = Map.of();
    private int triggerRead;
    /** The helper's latest result per app and action (memory only). */
    private Map<String, AutomationResults.Result[]> results = Map.of();
    private int resultRead;
    private TextView runningNotice;
    private boolean testing;
    // The External display trigger (immediate-save editor) and the apps with an open window.
    private boolean connectSelected;
    /** The trigger's saved actions in both window modes. */
    private ConnectAutomation.Modes connectRule = ConnectAutomation.DEFAULT_MODES;
    /** Edits to the External display trigger are a draft with Save and Discard, like app rules. */
    private ConnectAutomation.Modes connectDraft = ConnectAutomation.DEFAULT_MODES;
    // The list's tabs (All, Single-window, Multi-window; it opens on the current window mode) and the
    // editors' tabs (Single-window, Multi-window; they open on the list tab you came from).
    static final int TAB_ALL = 0, TAB_SINGLE = 1, TAB_MULTI = 2;
    static final String[] LIST_TABS = {"All", "Single-window", "Multi-window"};
    static final String[] EDITOR_TABS = {"Single-window", "Multi-window"};
    private int listTab = -1;
    private int editMode = PerAppAutomationSettings.SINGLE;
    /** INAIR's window mode now (ExternalShortcutPolicy), for "• Now" on its tab; unknown until read. */
    private int windowMode = ExternalShortcutPolicy.UNKNOWN;
    private int windowModeRead;
    private WidgetVisibilityFilter listTabs, editorTabs;
    // App groups. The group open in the editor (its id) uses the app editor's rows with this stand-in
    // package (no app's: it isn't Toolkit, INAIR Space or an excluded app, so every action is offered).
    static final String GROUP_SUBJECT = "app.inairos.toolkit.group";
    static final String NEW_GROUP = "+ New group";
    // App groups on their own page, opened from "App groups ›" in the list's top row.
    static final String EXTRA_GROUPS = "automation_groups_page";
    static final String GROUPS_TITLE = "App groups";
    static final String GROUPS_INTRO = "Give several apps the same actions. An app's own choice wins.";
    static final String GROUPS_EMPTY_TITLE = "No app groups yet";
    static final String GROUPS_EMPTY_TEXT = "Give several apps the same actions, like one gesture mode for all your "
            + "video apps. An app's own choice still wins.";
    static final String GROUPS_NEW_BUTTON = "New group";
    static final String LEAVE_GROUP = "Leave group";
    private String editingGroup;
    private List<AutomationGroups.Group> groups = new ArrayList<>();
    private List<String> groupAppsDraft = List.of(), groupAppsSaved = List.of();
    private String groupSmartDraft = "", groupSmartSaved = "";
    private boolean groupOnSaved = true;
    /** The open group editor's group as it was when it opened (null for a group not saved yet). */
    private AutomationGroups.Group groupBaseline;
    /** The open app's group (or null), and the group actions it skips (saved with its rule). */
    private AutomationGroups.Group memberGroup;
    private java.util.Set<String> skipDraft = java.util.Set.of(), skipSaved = java.util.Set.of();
    /** A draft moved to another app: that app's skipped group actions when it moved there (Save compares with them). */
    private java.util.Set<String> skipMoved = java.util.Set.of();
    private android.view.ViewGroup groupsBox;
    private TextView newGroupLink;
    /** This page lists the App groups (EXTRA_GROUPS) instead of the automations. */
    private boolean groupsPage;
    private LinearLayout groupsHeaderRow, groupsEmpty, groupsLine, manageRowView, countRowView;
    private RelativeLayout listActionsRow;
    private TextView groupsIntro, groupsCount;
    private Button groupsLink, listAddButton;
    /** The External display card (Connects | Disconnects) and the 3D display mode card (Starts | Ends). */
    private LinearLayout connectCard, mode3dCard;
    /** An automation is saved in either window mode (the list's tabs show even when this tab has none). */
    private boolean anySaved;
    /** The editor's line saying which window mode INAIR is in, shown on the other mode's tab. */
    private TextView editorModeNote;
    /** Which display trigger the editor shows (the external display, or 3D display mode starts / ends). */
    private ConnectAutomation.Trigger editingTrigger = ConnectAutomation.Trigger.CONNECT;
    /** The External display editor's Disconnects tab is open (editingTrigger stays CONNECT). */
    private boolean disconnectTab;
    /** The Disconnects tab's saved actions and its draft (Save keeps both tabs' changes). */
    private DisconnectAutomation.Rule disconnectSaved = DisconnectAutomation.DEFAULT,
            disconnectDraft = DisconnectAutomation.DEFAULT;

    /** The 3D editor's other tab (Starts | Ends) while this one is shown: its saved actions and its draft. */
    private record TriggerTabState(ConnectAutomation.Trigger trigger, ConnectAutomation.Modes saved,
            ConnectAutomation.Modes draft, String nameSaved, String nameDraft, boolean letFinishSaved,
            boolean letFinishDraft) {
        boolean dirty() {
            return !draft.equals(saved) || !nameDraft.equals(nameSaved) || letFinishDraft != letFinishSaved;
        }
        TriggerTabState reverted() {
            return new TriggerTabState(trigger, saved, saved, nameSaved, nameSaved, letFinishSaved, letFinishSaved);
        }
    }
    private TriggerTabState otherTriggerTab;
    private java.util.Set<String> openApps = java.util.Set.of();
    private boolean openAppsKnown;
    private TextView runHint;
    private PerAppAutomationSettings.Rule saved = PerAppAutomationSettings.DEFAULT, draft = saved;
    /** The open editor's automation name, saved and in the draft (Save stores it, Discard drops it). */
    private String nameSaved = "", nameDraft = "";
    /** "When you leave the app" for the open app or group, {Single-window, Multi-window}. */
    private int[] leaveSaved = {GestureLeave.EARLIER, GestureLeave.EARLIER}, leaveDraft = leaveSaved.clone();
    /** The gear menu's "If it starts again before it's done" (true: Let it finish) and the connect
     *  automation's "Also run at Pod startup"; part of the editor's draft (Save keeps them). */
    private boolean letFinishSaved, letFinishDraft, atBootSaved, atBootDraft;
    /** The app rules' names, for their cards and the search. */
    private Map<String, String> appNames = Map.of();
    private int filterMask, sortOrder;
    private boolean saving, hasFan, hasConfiguredDisplay;
    private int[] filterMenuIds = new int[0];
    private PodUi.Selector sortMenu;
    private int fanRead;
    private boolean fanStatusActive;
    private int fanStatusEpoch;
    private final Runnable fanOutcomePoll = this::readFanOutcome;
    private final Runnable fanStatusListener = this::refreshFanAvailability;
    private boolean editorShown;
    private CharSequence listBackDescription;
    private Button pageBack, clearMatches, saveButton, discardButton, manageButton, testButton;
    private android.widget.ImageButton recentButton;
    /** Whether the editor shown has the "When it opens" rows (Multi-window tab, apps that offer it). */
    private boolean openRowsShown;
    private View fanDivider;
    private Runnable fanSync;
    // Re-derives the sentence rows (grouping, inherited values, visibility) from `draft`; run after any change.
    private final List<Runnable> rowSync = new ArrayList<>();

    static Intent forApp(Context context, String pkg, String section) {
        return new Intent(context, PerAppAutomationsActivity.class)
                .putExtra(EXTRA_PACKAGE, pkg).putExtra(EXTRA_SECTION, section);
    }

    @Override protected boolean embedsAppAccess() { return true; }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        SearchImeSupport.resizeActivity(getWindow());
        rules = PerAppAutomationSettings.load(this);
        loadRuleState();
        if (state != null) {
            query = state.getString("automation_query", "");
            filterMask = state.getInt("automation_filter_mask", filterBit(state.getInt("automation_filter")))
                    & ((1 << FILTERS.length) - 2);
            sortOrder = state.getInt("automation_sort", state.getBoolean("automation_reverse") ? SORT_DESCENDING : 0);
            if (sortOrder < 0 || sortOrder >= SORT_LABELS.length) sortOrder = 0;
            listTab = state.getInt("automation_list_tab", -1);
            editMode = state.getInt("automation_edit_mode", PerAppAutomationSettings.SINGLE) == PerAppAutomationSettings.MULTI
                    ? PerAppAutomationSettings.MULTI : PerAppAutomationSettings.SINGLE;
        }
        groupsPage = getIntent().getBooleanExtra(EXTRA_GROUPS, false);
        page = new PerAppAutomationsView(this, this::chooseApp, this::manageRules,
                groupsPage ? null : this::openGroupsPage);
        page.setGroupsPage(groupsPage);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(PodUi.pageBackground(this));
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(16), dp(8), dp(16), dp(8));
        pageBack = PodUi.backButton(this);
        pageBack.setOnClickListener(view -> onBackPressed());
        header.addView(pageBack, PodUi.backLayout(this));
        TextView pageTitle = PodUi.readingText(this, groupsPage ? GROUPS_TITLE : TITLE, 20, PodUi.TEXT);
        header.addView(pageTitle, new LinearLayout.LayoutParams(0, -2, 1f));
        FrameLayout headerControls = new FrameLayout(this);
        headerControls.setTag("automation-header-controls");
        LinearLayout.LayoutParams headerControlsParams = new LinearLayout.LayoutParams(-2, -2);
        headerControlsParams.setMarginStart(dp(16));
        header.addView(headerControls, headerControlsParams);
        buildHeaderSave(header);
        View pageHeader = PodUi.pageHeader(this, header, pageBack, pageTitle, "");
        listBackDescription = pageBack.getContentDescription();
        pageHeader.setTag("automation-header");
        root.addView(pageHeader, new LinearLayout.LayoutParams(-1, -2));
        root.addView(buildRunningNotice(), new LinearLayout.LayoutParams(-1, -2));
        page.setSearchControls(buildListControls());
        page.setDisplaySection(buildDisplaySection());
        page.setHeaderSlot(headerControls);
        page.rules.configure(this::bindAppIcon, this::switchApp);
        page.rules.configureToggle(this::toggleRule);
        page.rules.configureMenu(this::showRuleMenu);
        page.rules.configureActions(actionsHost);
        page.rules.setId(View.generateViewId());
        page.rules.setNextFocusUpId(manageButton.getId());
        manageButton.setNextFocusDownId(page.rules.getId());
        searchKeyboard = new SearchKeyboard(page, search);
        root.addView(searchKeyboard, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
        String pkg = state == null ? getIntent().getStringExtra(EXTRA_PACKAGE)
                : state.getString("automation_package");
        if (Ai3dRules.packageName(pkg)) {
            if (state == null) editMode = openingMode(getIntent().getStringExtra(EXTRA_SECTION),
                    rules.getOrDefault(pkg, PerAppAutomationSettings.DEFAULT));
            selectedPackage = pkg;
            // The app the open automation is saved for (the draft may have moved to another app).
            String savedApp = state == null ? null : state.getString("automation_saved_package");
            savedPackage = Ai3dRules.packageName(savedApp) ? savedApp : pkg;
            // A draft comes back only with what the editor opened with, so Save still finds a change made elsewhere;
            // without it the editor opens as saved.
            AppOpened opened = state == null ? null : appOpened(state, savedPackage);
            Bundle restored = opened != null ? state : null;
            if (opened == null) savedPackage = pkg;
            saved = opened != null ? opened.rule() : rules.getOrDefault(savedPackage, PerAppAutomationSettings.DEFAULT);
            draft = restored == null ? saved : restoredRule(restored, saved);
            if (restored != null) {
                java.util.ArrayList<String> companions = strings(restored, "automation_companions");
                if (companions != null && CompanionApps.valid(selectedPackage, companions)) draft = draft.withCompanions(companions);
                else draft = draft.withCompanions(saved.companions());
                AppCloseAutomations.Closes closes = AppCloseAutomations.fromDraftRows(selectedPackage,
                        strings(restored, "automation_closes"));
                draft = draft.withCloses(closes != null ? closes : saved.closes());
                editClosing = restored.getBoolean("automation_edit_closing", false) && AppCloseAutomations.subject(selectedPackage);
            }
            nameSaved = opened != null ? opened.name() : AutomationNames.get(this, savedPackage);
            nameDraft = restored == null ? nameSaved
                    : AutomationNames.clean(restored.getString("automation_name", nameSaved));
            leaveSaved = opened != null ? opened.leave() : GestureLeave.get(this, savedPackage);
            leaveDraft = restoredLeave(restored, leaveSaved);
            letFinishSaved = opened != null ? opened.letFinish() : AutomationGroups.letFinish(this, savedPackage);
            letFinishDraft = restored == null ? letFinishSaved : restored.getBoolean("automation_let_finish", letFinishSaved);
            // The app's group and the group actions it skips.
            groups = AutomationGroups.load(this);
            memberGroup = AutomationGroups.groupOf(this, pkg, groups);
            skipSaved = opened != null ? opened.skips() : AutomationGroups.skips(this, savedPackage);
            java.util.Set<String> skips = restored == null ? null : skipFields(strings(restored, "automation_skips"));
            skipDraft = skips != null ? skips : pkg.equals(savedPackage) ? skipSaved : AutomationGroups.skips(this, pkg);
            if (!pkg.equals(savedPackage)) {
                // A moved draft's skips come back only with what that app skipped when it moved there; without it
                // both are read again (the rest of the draft stays).
                java.util.Set<String> moved = restored == null ? null : skipFields(strings(restored, "automation_skips_moved"));
                if (moved != null && skips != null) skipMoved = moved;
                else skipDraft = skipMoved = AutomationGroups.skips(this, pkg);
            }
        } else if (state != null) {
            restoreEditor(state);
        }
        renderList();
        if (state != null) page.rules.restoreAnchor(state);
        if (state != null && state.containsKey("automation_ir_subject")) irRestored = state;
        renderEditor(state == null ? getIntent().getStringExtra(EXTRA_SECTION) : null);
        // A search result for a default or reset opens Manage defaults and outlines it there.
        String find = state == null ? getIntent().getStringExtra(SettingsSearch.EXTRA_FIND) : null;
        if (find != null && java.util.Arrays.asList(MANAGE_FINDS).contains(find)) {
            getIntent().removeExtra(SettingsSearch.EXTRA_FIND);
            getWindow().getDecorView().post(() -> revealManaged(find));
        }
        // The "App groups" search result opens the App groups page over this one.
        if (!groupsPage && GROUPS_TITLE.equals(find)) {
            getIntent().removeExtra(SettingsSearch.EXTRA_FIND);
            getWindow().getDecorView().post(this::openGroupsPage);
        }
    }

    /** Settings search results that live in Manage defaults. */
    static final String[] MANAGE_FINDS = {"Window layout default",
            "Reset window layouts", "Clear window position rules", "Clear AI 3D app rules", "Clear gesture mode rules",
            "Show a popup when an automation runs", "Clear recenter and fullscreen rules",
            "Show action details on cards",
            "Remove all automations"};

    private void revealManaged(String find) {
        if (isFinishing() || isDestroyed() || selectedPackage != null) return;
        android.app.AlertDialog dialog = manageRules();
        if (dialog == null || dialog.getWindow() == null) return;
        View decor = dialog.getWindow().getDecorView();
        int[] tries = {0};
        Runnable[] attempt = new Runnable[1];
        attempt[0] = () -> {
            if (!dialog.isShowing()) return;
            TextView label = SettingsSearch.findLabel(decor, find);
            if (label != null && label.getWidth() > 0) SettingsSearch.reveal(SettingsSearch.outlineTarget(label));
            else if (++tries[0] < 20) decor.postDelayed(attempt[0], 100);
        };
        decor.postDelayed(attempt[0], 150);
    }

    @Override protected void onResume() {
        super.onResume();
        fanStatusActive = true;
        PodUi.immersive(getWindow().getDecorView());
        if (!hasUnsavedChanges() && !saving) {
            rules = PerAppAutomationSettings.load(this);
            loadRuleState();
            if (selectedPackage != null) {
                PerAppAutomationSettings.Rule current =
                        rules.getOrDefault(selectedPackage, PerAppAutomationSettings.DEFAULT);
                String name = AutomationNames.get(this, selectedPackage);
                if (!current.equals(saved) || !name.equals(nameSaved)) {
                    draft = saved = current;
                    nameDraft = nameSaved = name;
                    renderEditor(null);
                }
            }
            renderList();
        }
        indexedRules = null; // "5 min ago" moves on while the page is away
        renderList();
        readWindowMode();  // "• Now" on the current window mode's tab
        readTriggers();
        refreshOpenApps();  // The card menus' Run now / Open app
        syncRows(); // Defaults may have changed in Toolkit settings while this page was paused.
        if (InairSettings.supported()) {
            PrivilegeBridge.get(this).addStateListener(fanStatusListener);
            refreshFanAvailability();
        }
        updateFanOutcomePolling();
        updateRunningNotice();
    }

    @Override protected void onPause() {
        ActionListPopup.dismiss();
        getWindow().getDecorView().removeCallbacks(runningCheck);
        fanStatusActive = false;
        updateFanOutcomePolling();
        if (InairSettings.supported()) {
            PrivilegeBridge.get(this).removeStateListener(fanStatusListener);
            fanRead++;
        }
        super.onPause();
    }

    // Rules run only while Toolkit's controls run with Shizuku or Root; say so when they can't.
    private LinearLayout runningRow;
    private TextView runningAction;
    private final Runnable runningCheck = this::updateRunningNotice;

    private View buildRunningNotice() {
        runningRow = new LinearLayout(this);
        runningRow.setTag("automation-running-notice");
        runningRow.setGravity(Gravity.CENTER);
        runningRow.setPadding(dp(16), dp(4), dp(16), dp(2));
        runningRow.setVisibility(View.GONE);
        runningNotice = PodUi.readingText(this, "", 13, PodUi.WARNING);
        runningNotice.setGravity(Gravity.CENTER_VERTICAL);
        runningNotice.setCompoundDrawablesRelative(PodUi.warningGlyph(this, 15), null, null, null);
        runningNotice.setCompoundDrawablePadding(dp(6));
        runningRow.addView(runningNotice, new LinearLayout.LayoutParams(-2, -2));
        runningAction = PodUi.textLink(this, "", "");
        runningAction.setTag("automation-running-action");
        runningAction.setMinHeight(dp(40));
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(-2, -2);
        actionParams.setMarginStart(dp(8));
        runningRow.addView(runningAction, actionParams);
        return runningRow;
    }

    /** Hidden while rules can run; otherwise names what stops them and offers the fix. Rechecked every few seconds. */
    private void updateRunningNotice() {
        View decor = getWindow().getDecorView();
        decor.removeCallbacks(runningCheck);
        if (runningRow == null || isFinishing() || isDestroyed()) return;
        boolean ready = PrivilegedSetupGate.ready(this);
        boolean connecting = !ready && PrivilegedSetupGate.connecting(this);
        boolean stopped = ready && !ControlOverlayService.isRunning();
        if (!ready && !connecting) {
            showRunningNotice(NOT_CONNECTED);
            setRunningAction("Connect", () -> PrivilegedSetupGate.show(this, TITLE));
        } else if (stopped) {
            showRunningNotice(CONTROLS_STOPPED);
            setRunningAction("Start", () -> {
                ControlOverlayService.startControllerNative(this);
                decor.postDelayed(runningCheck, 1500L);
            });
        }
        runningRow.setVisibility(!ready && !connecting || stopped ? View.VISIBLE : View.GONE);
        decor.postDelayed(runningCheck, 3000L);
    }

    private static final String NOT_CONNECTED = "Rules aren't running: Shizuku or Root isn't connected.";
    private static final String CONTROLS_STOPPED = "Rules aren't running: Toolkit's controls are stopped.";

    private void showRunningNotice(String message) {
        runningNotice.setText(message);
    }

    private void setRunningAction(String label, Runnable action) {
        runningAction.setText(label);
        runningAction.setContentDescription(label);
        runningAction.setOnClickListener(view -> action.run());
    }

    private void refreshFanAvailability() {
        int read = ++fanRead;
        PrivilegeBridge privilege = PrivilegeBridge.get(this);
        if (!privilege.isConnected()) {
            updateFanAvailability(false);
            return;
        }
        privilege.readInairSettings(status -> {
            if (read == fanRead && !isFinishing() && !isDestroyed()) {
                updateFanAvailability(status != null && status.hasFan());
            }
        });
    }

    private void updateFanAvailability(boolean available) {
        if (hasFan == available) return;
        hasFan = available;
        updateFilters();
        renderList();
        appendFanSelector();
        // A display automation's or an app's Closes tab has its fan row only on a Pod with a fan.
        if (editorShown && (connectSelected || closingEditor())) renderEditor(null);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        page.rules.saveAnchor(state);
        state.putString("automation_query", query);
        state.putInt("automation_filter_mask", filterMask);
        state.putInt("automation_sort", sortOrder);
        // A save still going finishes on its own; the page then reopens on the list, which shows its result.
        state.putString("automation_package", saving ? null : selectedPackage);
        state.putString("automation_saved_package", savedPackage);
        state.putString("automation_name", nameDraft);
        state.putIntArray("automation_leave", leaveDraft);
        state.putBoolean("automation_let_finish", letFinishDraft);
        state.putInt("automation_list_tab", listTab);
        state.putInt("automation_edit_mode", editMode);
        putRule(state, draft);
        state.putStringArrayList("automation_companions", new ArrayList<>(draft.companions()));
        if (selectedPackage != null)
            state.putStringArrayList("automation_closes", AppCloseAutomations.draftRows(selectedPackage, draft.closes()));
        state.putBoolean("automation_edit_closing", editClosing);
        if (selectedPackage != null && savedPackage != null && !saving) saveAppEditor(state);
        if (connectSelected) saveDisplayEditor(state);
        // A group save still going finishes on its own; the page then reopens on the list, which shows its result.
        if (editingGroup != null && !saving) saveGroupEditor(state);
        // The open editor's IR buttons with what it opened with, so Save still finds one changed elsewhere.
        if (!irSubject.isEmpty() && !saving) {
            state.putString("automation_ir_subject", irSubject);
            state.putString("automation_ir_saved", IrSteps.encode(irSaved));
            state.putString("automation_ir_draft", IrSteps.encode(irDraft));
        }
    }

    /** An editor's rule, without its companions and closes, in a page state (read back by {@link #restoredRule}). */
    private static void putRule(Bundle state, PerAppAutomationSettings.Rule rule) {
        state.putString("automation_layout", rule.layout().name());
        state.putString("automation_layout_multi", rule.layoutMulti().name());
        state.putInt("automation_position", rule.position());
        state.putInt("automation_3d", rule.ai3d());
        state.putInt("automation_3d_multi", rule.ai3dMulti());
        state.putInt("automation_fan", rule.fan());
        state.putInt("automation_gesture", rule.gesture());
        state.putInt("automation_gesture_multi", rule.gestureMulti());
        state.putInt("automation_open", rule.open());
        state.putInt("automation_wait_gesture", rule.waitGesture());
        state.putInt("automation_wait_gesture_multi", rule.waitGestureMulti());
        state.putInt("automation_wait_open", rule.waitOpen());
        state.putInt("automation_wait_between", rule.waitBetween());
        state.putInt("automation_wait_position", rule.waitPosition());
        state.putInt("automation_wait_ai3d", rule.waitAi3d());
        state.putInt("automation_wait_ai3d_multi", rule.waitAi3dMulti());
    }
    private static final String[] RULE_KEYS = {"automation_layout", "automation_layout_multi", "automation_position",
            "automation_3d", "automation_3d_multi", "automation_fan", "automation_gesture", "automation_gesture_multi",
            "automation_open", "automation_wait_gesture", "automation_wait_gesture_multi", "automation_wait_open",
            "automation_wait_between", "automation_wait_position", "automation_wait_ai3d", "automation_wait_ai3d_multi"};

    /** What an app's editor opened with, and the group actions skipped in the draft. */
    private void saveAppEditor(Bundle state) {
        Bundle opened = new Bundle();
        opened.putString("package", savedPackage);
        putRule(opened, saved);
        opened.putStringArrayList("companions", new ArrayList<>(saved.companions()));
        opened.putStringArrayList("closes", AppCloseAutomations.draftRows(savedPackage, saved.closes()));
        opened.putString("name", nameSaved);
        opened.putIntArray("leave", leaveSaved);
        opened.putBoolean("let_finish", letFinishSaved);
        opened.putStringArrayList("skips", new ArrayList<>(skipSaved));
        state.putBundle("automation_app_opened", opened);
        state.putStringArrayList("automation_skips", new ArrayList<>(skipDraft));
        if (!savedPackage.equals(selectedPackage))
            state.putStringArrayList("automation_skips_moved", new ArrayList<>(skipMoved));
    }

    record AppOpened(PerAppAutomationSettings.Rule rule, String name, int[] leave, boolean letFinish,
            java.util.Set<String> skips) {}

    /** What the app's editor opened with, or null when it's missing, for another app or malformed. */
    private static AppOpened appOpened(Bundle state, String pkg) {
        Bundle opened = state.getBundle("automation_app_opened");
        if (opened == null || !pkg.equals(opened.getString("package"))) return null;
        for (String key : RULE_KEYS) if (!opened.containsKey(key)) return null;
        java.util.ArrayList<String> companions = strings(opened, "companions");
        AppCloseAutomations.Closes closes = AppCloseAutomations.fromDraftRows(pkg, strings(opened, "closes"));
        String name = opened.getString("name");
        int[] leave = opened.getIntArray("leave");
        java.util.Set<String> skips = skipFields(strings(opened, "skips"));
        if (companions == null || !CompanionApps.valid(pkg, companions) || closes == null || name == null
                || leave == null || leave.length != 2 || !GestureLeave.validCode(leave[0]) || !GestureLeave.validCode(leave[1])
                || !opened.containsKey("let_finish") || skips == null) return null;
        PerAppAutomationSettings.Rule rule = restoredRule(opened, PerAppAutomationSettings.DEFAULT)
                .withCompanions(companions).withCloses(closes);
        return new AppOpened(rule, AutomationNames.clean(name), leave.clone(), opened.getBoolean("let_finish"), skips);
    }

    /** Skipped group actions from a page state, or null when the list is missing or holds anything else. */
    private static java.util.Set<String> skipFields(List<String> fields) {
        if (fields == null || fields.size() > AutomationGroups.FIELDS.size()
                || !AutomationGroups.FIELDS.containsAll(fields)) return null;
        return new java.util.HashSet<>(fields);
    }

    /** An editor's rule from its saved page state; {@code saved} for anything missing (companions and closes aside). */
    private static PerAppAutomationSettings.Rule restoredRule(Bundle state, PerAppAutomationSettings.Rule saved) {
        return new PerAppAutomationSettings.Rule(
                AppPreferences.WindowLayout.fromName(state.getString("automation_layout"), saved.layout()),
                AppPreferences.WindowLayout.fromName(state.getString("automation_layout_multi"), saved.layoutMulti()),
                state.getInt("automation_position", saved.position()),
                state.getInt("automation_3d", saved.ai3d()), state.getInt("automation_3d_multi", saved.ai3dMulti()),
                state.getInt("automation_fan", saved.fan()),
                state.getInt("automation_gesture", saved.gesture()),
                state.getInt("automation_gesture_multi", saved.gestureMulti()),
                state.getInt("automation_open", saved.open()),
                state.getInt("automation_wait_gesture", saved.waitGesture()),
                state.getInt("automation_wait_gesture_multi", saved.waitGestureMulti()),
                state.getInt("automation_wait_open", saved.waitOpen()),
                state.getInt("automation_wait_between", saved.waitBetween()),
                state.getInt("automation_wait_position", saved.waitPosition()),
                state.getInt("automation_wait_ai3d", saved.waitAi3d()),
                state.getInt("automation_wait_ai3d_multi", saved.waitAi3dMulti()));
    }

    // ---- The display, 3D and group editors across a recreated page (rotation, a display change) ----
    // What the editor opened with is kept too, so Save still finds a change made elsewhere since then.

    private void saveDisplayEditor(Bundle state) {
        state.putString("automation_trigger", editingTrigger.name());
        putModes(state, "automation_connect_saved", connectRule);
        putModes(state, "automation_connect_draft", connectDraft);
        state.putString("automation_name_saved", nameSaved);
        state.putBoolean("automation_let_finish_saved", letFinishSaved);
        state.putBoolean("automation_at_boot_saved", atBootSaved);
        state.putBoolean("automation_at_boot", atBootDraft);
        state.putBoolean("automation_disconnect_tab", disconnectTab);
        state.putIntArray("automation_disconnect_saved", disconnectFields(disconnectSaved));
        state.putIntArray("automation_disconnect_draft", disconnectFields(disconnectDraft));
        TriggerTabState other = otherTriggerTab;
        if (other == null) return;
        state.putString("automation_other_trigger", other.trigger().name());
        putModes(state, "automation_other_saved", other.saved());
        putModes(state, "automation_other_draft", other.draft());
        state.putString("automation_other_name_saved", other.nameSaved());
        state.putString("automation_other_name", other.nameDraft());
        state.putBoolean("automation_other_let_finish_saved", other.letFinishSaved());
        state.putBoolean("automation_other_let_finish", other.letFinishDraft());
    }

    private void saveGroupEditor(Bundle state) {
        state.putString("automation_group", editingGroup);
        AutomationGroups.Group baseline = groupBaseline;
        if (baseline != null) {
            state.putString("automation_group_baseline", AutomationGroups.encode(baseline));
            state.putStringArrayList("automation_group_baseline_closes",
                    AppCloseAutomations.draftRows(AutomationGroups.closeKey(editingGroup), baseline.rule().closes()));
        }
        state.putStringArrayList("automation_group_apps", new ArrayList<>(groupAppsDraft));
        state.putString("automation_group_smart", groupSmartDraft);
        state.putStringArrayList("automation_group_closes",
                AppCloseAutomations.draftRows(AutomationGroups.closeKey(editingGroup), draft.closes()));
        state.putIntArray("automation_leave_saved", leaveSaved);
        state.putBoolean("automation_let_finish_saved", letFinishSaved);
    }

    /** The display, 3D or group editor that was open, with its unsaved changes; nothing when its state is malformed. */
    private void restoreEditor(Bundle state) {
        ConnectAutomation.Trigger trigger = triggerNamed(state.getString("automation_trigger"));
        if (trigger != null) {
            restoreDisplayEditor(state, trigger);
            return;
        }
        String id = state.getString("automation_group");
        if (AutomationGroups.validId(id)) restoreGroupEditor(state, id);
    }

    private void restoreDisplayEditor(Bundle state, ConnectAutomation.Trigger trigger) {
        boolean connect = trigger == ConnectAutomation.Trigger.CONNECT;
        editingTrigger = trigger;
        // Each draft comes back only with what the editor opened with (else storage, with nothing unsaved), so Save
        // still finds a change made elsewhere.
        ConnectAutomation.Modes opened = restoredModes(state, "automation_connect_saved", null);
        connectRule = opened != null ? opened : ConnectAutomation.modes(this, trigger);
        connectDraft = opened != null ? restoredModes(state, "automation_connect_draft", connectRule) : connectRule;
        String openedName = state.getString("automation_name_saved");
        nameSaved = openedName != null ? AutomationNames.clean(openedName) : AutomationNames.get(this, trigger.resultKey);
        nameDraft = openedName != null ? AutomationNames.clean(state.getString("automation_name", nameSaved)) : nameSaved;
        leaveSaved = new int[]{GestureLeave.EARLIER, GestureLeave.EARLIER};  // An app automation's choice
        leaveDraft = leaveSaved.clone();
        boolean finishOpened = state.containsKey("automation_let_finish_saved");
        letFinishSaved = finishOpened ? state.getBoolean("automation_let_finish_saved")
                : ConnectAutomation.letFinish(this, trigger);
        letFinishDraft = finishOpened ? state.getBoolean("automation_let_finish", letFinishSaved) : letFinishSaved;
        boolean bootOpened = state.containsKey("automation_at_boot_saved");
        atBootSaved = connect && (bootOpened ? state.getBoolean("automation_at_boot_saved") : ConnectAutomation.atBoot(this));
        atBootDraft = connect && (bootOpened ? state.getBoolean("automation_at_boot", atBootSaved) : atBootSaved);
        DisconnectAutomation.Rule disconnectOpened = restoredDisconnect(state.getIntArray("automation_disconnect_saved"), null);
        disconnectSaved = disconnectOpened != null ? disconnectOpened : DisconnectAutomation.load(this);
        disconnectDraft = disconnectOpened != null
                ? restoredDisconnect(state.getIntArray("automation_disconnect_draft"), disconnectSaved) : disconnectSaved;
        disconnectTab = connect && state.getBoolean("automation_disconnect_tab", false);
        ConnectAutomation.Trigger sibling = siblingTrigger(trigger);
        otherTriggerTab = sibling == null ? null : restoredOtherTab(state, sibling);
        connectSelected = true;
    }

    private TriggerTabState restoredOtherTab(Bundle state, ConnectAutomation.Trigger sibling) {
        TriggerTabState stored = savedTriggerTab(sibling);
        if (!sibling.name().equals(state.getString("automation_other_trigger"))) return stored;
        ConnectAutomation.Modes saved = restoredModes(state, "automation_other_saved", null);
        String name = state.getString("automation_other_name_saved");
        if (saved == null || name == null || !state.containsKey("automation_other_let_finish_saved")) return stored;
        name = AutomationNames.clean(name);
        boolean finish = state.getBoolean("automation_other_let_finish_saved");
        return new TriggerTabState(sibling, saved, restoredModes(state, "automation_other_draft", saved), name,
                AutomationNames.clean(state.getString("automation_other_name", name)), finish,
                state.getBoolean("automation_other_let_finish", finish));
    }

    private void restoreGroupEditor(Bundle state, String id) {
        groups = AutomationGroups.load(this);
        AutomationGroups.Group baseline = null;
        if (state.containsKey("automation_group_baseline")) {
            baseline = AutomationGroups.decode(state.getString("automation_group_baseline"));
            AppCloseAutomations.Closes closes = AppCloseAutomations.fromDraftRows(AutomationGroups.closeKey(id),
                    strings(state, "automation_group_baseline_closes"));
            if (baseline == null || !id.equals(baseline.id()) || closes == null) return;  // Malformed: the list shows
            baseline = baseline.withRule(baseline.rule().withCloses(AutomationGroups.cleanCloses(closes)));
        }
        selectedPackage = savedPackage = null;
        connectSelected = false;
        memberGroup = null;
        skipDraft = skipSaved = java.util.Set.of();
        editingGroup = id;
        groupBaseline = baseline;
        saved = baseline != null ? baseline.rule() : PerAppAutomationSettings.DEFAULT;
        AppCloseAutomations.Closes closes = AppCloseAutomations.fromDraftRows(AutomationGroups.closeKey(id),
                strings(state, "automation_group_closes"));
        // A wait set before its first action is chosen stays (Save leaves out unused waits).
        draft = restoredRule(state, saved).withCloses(closes != null ? closes.withCompanions(false) : saved.closes());
        nameSaved = baseline != null ? baseline.name() : "";
        String name = AutomationNames.clean(state.getString("automation_name", ""));
        nameDraft = !name.isEmpty() ? name : baseline != null ? baseline.name() : AutomationGroups.nextName(groups);
        groupAppsSaved = baseline != null ? baseline.apps() : List.of();
        java.util.ArrayList<String> apps = strings(state, "automation_group_apps");
        groupAppsDraft = apps != null && validGroupApps(apps) ? List.copyOf(apps) : groupAppsSaved;
        groupSmartSaved = baseline != null ? baseline.smart() : "";
        String smart = state.getString("automation_group_smart", groupSmartSaved);
        groupSmartDraft = smart != null && (smart.isEmpty() || DrawerSmartFolders.Kind.byId(smart) != null
                && !DrawerSmartFolders.Kind.RECENT.id.equals(smart)) ? smart : groupSmartSaved;
        groupOnSaved = baseline == null || baseline.on();
        int[] leave = state.getIntArray("automation_leave_saved");
        leaveSaved = leave != null && leave.length == 2 && GestureLeave.validCode(leave[0]) && GestureLeave.validCode(leave[1])
                ? leave.clone() : GestureLeave.get(this, baseline != null ? id : null);
        leaveDraft = restoredLeave(state, leaveSaved);
        letFinishSaved = state.getBoolean("automation_let_finish_saved",
                baseline != null && AutomationGroups.letFinishGroups(this).contains(id));
        letFinishDraft = state.getBoolean("automation_let_finish", letFinishSaved);
        atBootSaved = atBootDraft = false;
        editClosing = state.getBoolean("automation_edit_closing", false);
    }

    private static boolean validGroupApps(List<String> apps) {
        if (apps.size() > AutomationGroups.MAX_APPS) return false;
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String pkg : apps) if (!Ai3dRules.packageName(pkg) || !seen.add(pkg)) return false;
        return true;
    }

    static ConnectAutomation.Trigger triggerNamed(String name) {
        if (name == null) return null;
        try {
            return ConnectAutomation.Trigger.valueOf(name);
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }

    static void putModes(Bundle state, String key, ConnectAutomation.Modes modes) {
        state.putStringArrayList(key + "_single", ConnectAutomation.draftFields(modes.single()));
        state.putStringArrayList(key + "_multi", ConnectAutomation.draftFields(modes.multi()));
    }

    static ConnectAutomation.Modes restoredModes(Bundle state, String key, ConnectAutomation.Modes fallback) {
        ConnectAutomation.Rule single = ConnectAutomation.fromDraftFields(strings(state, key + "_single"));
        ConnectAutomation.Rule multi = ConnectAutomation.fromDraftFields(strings(state, key + "_multi"));
        // On/off and fan mode are the trigger's own: both window modes have the same.
        return single == null || multi == null || single.on() != multi.on() || single.fan() != multi.fan() ? fallback
                : new ConnectAutomation.Modes(single, multi);
    }

    /** A saved string list, or null when it's missing or holds anything but strings. */
    static java.util.ArrayList<String> strings(Bundle state, String key) {
        java.util.ArrayList<?> list = state.getStringArrayList(key);  // Unchecked: its items are checked here
        if (list == null) return null;
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof String text)) return null;
            out.add(text);
        }
        return out;
    }

    static int[] disconnectFields(DisconnectAutomation.Rule rule) {
        return new int[]{rule.on() ? 1 : 0, rule.closeApps() ? 1 : 0, rule.delay(), rule.show()};
    }

    static DisconnectAutomation.Rule restoredDisconnect(int[] values, DisconnectAutomation.Rule fallback) {
        DisconnectAutomation.Rule rule = DisconnectAutomation.fromHelperValues(values);
        return rule != null ? rule : fallback;
    }

    @Override protected boolean hasUnsavedChanges() {
        // A wait left on an action that was then turned off isn't saved, so it isn't a change either.
        return !draft.withoutUnusedWaits().equals(saved.withoutUnusedWaits())
                || !irDraft.equals(irSaved)
                || connectSelected && !connectDraft.equals(connectRule)
                || connectSelected && editingTrigger == ConnectAutomation.Trigger.CONNECT
                        && !disconnectDraft.withoutUnusedWaits().equals(disconnectSaved.withoutUnusedWaits())
                || connectSelected && otherTriggerTab != null && otherTriggerTab.dirty()
                || (selectedPackage != null || connectSelected || editingGroup != null)
                        && (!nameDraft.equals(nameSaved)
                        || letFinishDraft != letFinishSaved || atBootDraft != atBootSaved)
                || editingGroup != null && (!groupAppsDraft.equals(groupAppsSaved)
                        || !groupSmartDraft.equals(groupSmartSaved))
                || selectedPackage != null && !skipDraft.equals(skipSaved)
                || selectedPackage != null && savedPackage != null && !savedPackage.equals(selectedPackage)
                // A leave choice only counts while its gesture mode is set.
                || (selectedPackage != null || editingGroup != null) && !java.util.Arrays.equals(
                        GestureLeave.effective(draft, leaveDraft), GestureLeave.effective(saved, leaveSaved));
    }

    /** The leave choices saved with the activity's state, else {@code fallback}. */
    private static int[] restoredLeave(Bundle state, int[] fallback) {
        int[] stored = state == null ? null : state.getIntArray("automation_leave");
        if (stored == null || stored.length != 2 || !GestureLeave.validCode(stored[0])
                || !GestureLeave.validCode(stored[1])) return fallback.clone();
        return stored.clone();
    }
    @Override protected boolean navigationBusy() { return saving; }

    /** The Unsaved changes prompt's Save is the editor's Save (which returns to the list when it has saved). */
    @Override protected boolean canSaveFromPrompt() { return !saving; }

    @Override protected boolean saveFromPrompt() {
        saveCurrent();
        return false;
    }

    @Override protected void finishToolkitNavigation() {
        if (connectSelected) closeConnectEditor();
        else if (editingGroup != null && !saving) closeGroupEditor();
        else if (selectedPackage != null && !saving) selectApp(null, null);
        else super.finishToolkitNavigation();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.isCtrlPressed()
                && event.getKeyCode() == KeyEvent.KEYCODE_S && hasUnsavedChanges()) {
            saveCurrent();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private AutomationListControls buildListControls() {
        search = new EditText(this);
        search.setSingleLine();
        PodUi.styleSettingsSearchText(search);
        search.setHint("Search apps…");
        search.setContentDescription("Search automation apps by name");
        search.setBackground(PodUi.blendedHeaderField(this));
        search.setPaddingRelative(dp(12), 0, dp(12), 0);
        search.setCompoundDrawablesRelative(PodUi.settingsSearchIcon(this), null, null, null);
        search.setCompoundDrawablePadding(dp(10));
        SearchImeSupport.configure(search, EditorInfo.IME_ACTION_SEARCH);
        search.setText(query);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                String next = s.toString();
                if (query.equals(next)) return;
                query = next;
                renderList(true);
            }
            @Override public void afterTextChanged(Editable text) {}
        });
        filterMenu = new PodUi.Selector(this, "Filter automation rules", index -> {
            int bit = filterBit(filterMenuIds[index]);
            if (shownTab() == TAB_SINGLE && (MULTI_WINDOW_FILTERS & bit) != 0) {
                listTab = TAB_MULTI;
                filterMask |= bit;
            } else {
                filterMask ^= bit;
            }
            updateFilters();
            renderList(true);
        });
        filterMenu.setTag("automation-filter-menu");
        sortMenu = new PodUi.Selector(this, "Sort automation rules", index -> {
            if (sortOrder == index) return;
            sortOrder = index;
            sortMenu.setSelectedIndex(index);
            renderList(true);
        });
        sortMenu.setTag("automation-sort-menu");
        sortMenu.setOptions(SORT_LABELS);
        sortMenu.setSelectedIndex(sortOrder);
        updateFilters();
        AutomationListControls filters = new AutomationListControls(this, search, filterMenu, sortMenu);
        resultCount = PodUi.readingText(this, "", 13, PodUi.SECONDARY);
        resultCount.setTag("automation-result-count");  // Tests read the count
        resultCount.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        RelativeLayout listActions = new RelativeLayout(this);
        Button add = PerAppAutomationsView.addAutomationButton(this, this::chooseApp);
        listAddButton = add;
        add.setMinHeight(dp(32));
        add.setId(View.generateViewId());
        RelativeLayout.LayoutParams addParams = new RelativeLayout.LayoutParams(-2, -2);
        addParams.addRule(RelativeLayout.CENTER_IN_PARENT);
        listActions.addView(add, addParams);
        // "App groups ›" sits right after the count, on the left (it was at the right, with the tools).
        LinearLayout countRow = new LinearLayout(this);
        countRow.setGravity(Gravity.CENTER_VERTICAL);
        countRow.setClipChildren(false);
        countRow.setTag("automation-count-row");
        countRowView = countRow;
        countRow.addView(resultCount, new LinearLayout.LayoutParams(-2, -2));
        RelativeLayout.LayoutParams countParams = new RelativeLayout.LayoutParams(-2, -2);
        countParams.addRule(RelativeLayout.ALIGN_PARENT_START);
        countParams.addRule(RelativeLayout.START_OF, add.getId());
        countParams.addRule(RelativeLayout.CENTER_VERTICAL);
        countParams.setMarginEnd(dp(6));
        listActions.addView(countRow, countParams);
        manageButton = quietButton(MANAGE_DEFAULTS, this::manageRules);
        manageButton.setId(View.generateViewId());
        manageButton.setTag("automation-manage-defaults");
        manageButton.setTextColor(PodUi.iconFeedbackTint(PodUi.CYAN));
        manageButton.setMinHeight(dp(32));
        manageButton.setGravity(Gravity.CENTER);
        // The hover hugs the label. The button wraps its text inside a slot that keeps it clear of
        // Add automation (the button itself used to stretch across that whole space); its padding reaches past
        // the page edge so the text still lines up with the cards while the highlight has even sides.
        manageButton.setPaddingRelative(dp(MANAGE_PAD_DP), dp(2), dp(MANAGE_PAD_DP), dp(2));
        android.widget.FrameLayout manageSlot = new android.widget.FrameLayout(this);
        manageSlot.setClipChildren(false);
        // Recent runs, a clock just before Manage defaults.
        LinearLayout manageRow = new LinearLayout(this);
        manageRow.setGravity(Gravity.CENTER_VERTICAL);
        manageRow.setClipChildren(false);
        manageRowView = manageRow;
        // "App groups ›" (with how many); on a line of its own when the row is full. Right
        // after the count, in cyan like the app's other "›" links.
        groupsLink = quietButton(GROUPS_TITLE + " ›", this::openGroupsPage);
        groupsLink.setTag("automation-groups-link");
        groupsLink.setTextColor(PodUi.iconFeedbackTint(PodUi.CYAN));
        groupsLink.setMinHeight(dp(32));
        groupsLink.setMinWidth(0);
        groupsLink.setMinimumWidth(0);
        groupsLink.setGravity(Gravity.CENTER);
        groupsLink.setPaddingRelative(dp(MANAGE_PAD_DP), dp(2), dp(MANAGE_PAD_DP), dp(2));
        if (!groupsPage) countRow.addView(groupsLink, new LinearLayout.LayoutParams(-2, -2));
        recentButton = new android.widget.ImageButton(this);
        recentButton.setTag("automation-recent-runs");
        recentButton.setImageResource(R.drawable.ic_recent);
        recentButton.setImageTintList(PodUi.iconFeedbackTint(PodUi.SECONDARY));
        recentButton.setBackground(PodUi.interactiveRect(Color.TRANSPARENT, Color.TRANSPARENT, 10, this));
        recentButton.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        recentButton.setPadding(dp(10), dp(6), dp(10), dp(6));
        recentButton.setContentDescription(RECENT_RUNS);
        recentButton.setTooltipText(RECENT_RUNS);
        recentButton.setOnClickListener(view -> showRecentRuns());
        // The same 32 dp height as Manage defaults keeps the toolbar row compact (926 spacing).
        manageRow.addView(recentButton, new LinearLayout.LayoutParams(dp(44), dp(32)));
        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(-2, -2);
        buttonParams.setMarginEnd(-dp(MANAGE_PAD_DP));
        manageRow.addView(manageButton, buttonParams);
        manageSlot.addView(manageRow, new android.widget.FrameLayout.LayoutParams(
                -2, -2, Gravity.END | Gravity.CENTER_VERTICAL));
        RelativeLayout.LayoutParams manageParams = new RelativeLayout.LayoutParams(-2, -2);
        manageParams.addRule(RelativeLayout.ALIGN_PARENT_END);
        manageParams.addRule(RelativeLayout.END_OF, add.getId());
        manageParams.addRule(RelativeLayout.CENTER_VERTICAL);
        listActions.addView(manageSlot, manageParams);
        listActions.setClipChildren(false);
        page.listControls.addView(listActions);
        listActionsRow = listActions;
        groupsLine = new LinearLayout(this);
        groupsLine.setTag("automation-groups-line");
        groupsLine.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);  // On the left, under the count
        groupsLine.setClipChildren(false);
        groupsLine.setVisibility(View.GONE);
        page.listControls.addView(groupsLine, new LinearLayout.LayoutParams(-1, -2));
        listActions.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right - left != oldRight - oldLeft) view.post(this::placeGroupsLink);
        });
        // All · Single-window · Multi-window, in Widget Deck's segmented look, under that row.
        listTabs = new WidgetVisibilityFilter(this, tab -> {
            listTab = tab;
            indexedRules = null;
            renderList(true);
        }, LIST_TABS, new String[]{"automation-tab-all", "automation-tab-single", "automation-tab-multi"},
                new String[]{"All automations", "Single-window automations", "Multi-window automations"});
        listTabs.setTag("automation-list-tabs");
        LinearLayout.LayoutParams tabParams = new LinearLayout.LayoutParams(-1, -2);
        tabParams.topMargin = dp(2);
        tabParams.bottomMargin = dp(4);
        page.listControls.addView(listTabs, tabParams);
        page.allowEdgeBleed();
        clearMatches = quietButton("Clear search", this::clearMatches);
        clearMatches.setTag("automation-clear-matches");
        clearMatches.setVisibility(View.GONE);
        page.listControls.addView(clearMatches, new LinearLayout.LayoutParams(-2, -2));
        return filters;
    }

    private void updateFilters() {
        int length = MENU_IDS.length - (hasFan ? 0 : 1);
        if (filterMenuIds.length != length) {
            filterMenuIds = java.util.Arrays.stream(MENU_IDS).filter(id -> hasFan || id != FILTER_FAN_MODE).toArray();
            String[] labels = new String[length];
            for (int i = 0; i < length; i++) labels[i] = FILTERS[filterMenuIds[i]];
            filterMenu.setChecklist(labels, ACTION_SECTION, length - 2, this::clearFilters);
        }
        int active = activeFilters();
        boolean[] checked = new boolean[length];
        for (int i = 0; i < length; i++) checked[i] = (active & filterBit(filterMenuIds[i])) != 0;
        filterMenu.setCheckedOptions(checked);
    }

    static int filterBit(int id) { return id > 0 && id < FILTERS.length ? 1 << id : 0; }

    private int activeFilters() {
        int active = hasFan ? filterMask : filterMask & ~filterBit(FILTER_FAN_MODE);
        return shownTab() == TAB_SINGLE ? active & ~MULTI_WINDOW_FILTERS : active;
    }

    private void clearFilters() {
        filterMask = 0;
        updateFilters();
        renderList(true);
    }

    /**
     * Unsaved edits show Discard and the shared Save pill in the top bar, which is
     * otherwise empty while editing, instead of a separate bar at the bottom of the page.
     */
    private void buildHeaderSave(LinearLayout header) {
        discardButton = quietButton("Discard", () -> {
            if (editingGroup != null && AutomationGroups.find(groups, editingGroup) == null) {
                closeGroupEditor();  // A new group that was never saved
                return;
            }
            draft = saved;
            connectDraft = connectRule;
            disconnectDraft = disconnectSaved;
            if (otherTriggerTab != null) otherTriggerTab = otherTriggerTab.reverted();
            nameDraft = nameSaved;
            leaveDraft = leaveSaved.clone();
            letFinishDraft = letFinishSaved;
            atBootDraft = atBootSaved;
            groupAppsDraft = groupAppsSaved;
            groupSmartDraft = groupSmartSaved;
            skipDraft = skipSaved;
            if (selectedPackage != null && savedPackage != null && !savedPackage.equals(selectedPackage)) {
                selectedPackage = savedPackage;  // Back to the app it is saved for
                memberGroup = AutomationGroups.groupOf(this, savedPackage, groups);
                renderList();
            }
            renderEditor(null);
        });
        discardButton.setTag("automation-header-discard");
        discardButton.setTextColor(PodUi.iconFeedbackTint(PodUi.WARNING));
        discardButton.setMinHeight(dp(48));
        discardButton.setPaddingRelative(dp(12), 0, dp(12), 0);
        discardButton.setContentDescription("Discard unsaved automation changes");
        discardButton.setVisibility(View.GONE);
        LinearLayout.LayoutParams discardParams = new LinearLayout.LayoutParams(-2, dp(48));
        discardParams.setMarginStart(dp(8));
        header.addView(discardButton, discardParams);
        saveButton = PodUi.headerSaveButton(this, "Save automation");
        saveButton.setTag("automation-header-save");
        saveButton.setOnClickListener(view -> saveCurrent());
        saveButton.setVisibility(View.GONE);
        header.addView(saveButton, PodUi.headerSaveLayout(this));
        page.footer.setVisibility(View.GONE);
    }

    private void clearMatches() {
        if (activeFilters() != 0) clearFilters();
        else search.setText("");
        if (!page.isInTouchMode()) page.rules.requestFocus();
    }

    private void hideKeyboard() {
        SearchKeyboard.dismissIn(getWindow());
        android.view.inputmethod.InputMethodManager keyboard =
                getSystemService(android.view.inputmethod.InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(page.getWindowToken(), 0);
    }

    private void draftChanged() {
        refreshFooter();
    }

    private void renderList() {
        renderList(false);
    }

    /** The IR steps when the list was last indexed. */
    private Map<String, String> irIndexed = Map.of();

    /** The app has an IR step on this window mode's tab (opens or closes). */
    private boolean irIn(String pkg, int mode) {
        return irIndexed.containsKey(IrSteps.open(pkg, mode)) || irIndexed.containsKey(IrSteps.close(pkg, mode));
    }

    /** An app card's IR parts for the list's tab ("IR: Power on TV", "On close: IR: ..."), or "". */
    private String irCardText(String pkg, int tab) {
        List<String> parts = new ArrayList<>();
        for (boolean close : new boolean[]{false, true}) {
            String single = irPart(irIndexed, close ? IrSteps.close(pkg, PerAppAutomationSettings.SINGLE)
                    : IrSteps.open(pkg, PerAppAutomationSettings.SINGLE));
            String multi = irPart(irIndexed, close ? IrSteps.close(pkg, PerAppAutomationSettings.MULTI)
                    : IrSteps.open(pkg, PerAppAutomationSettings.MULTI));
            String prefix = close ? "On close: " : "";
            if (tab == TAB_SINGLE) { if (single != null) parts.add(prefix + single); }
            else if (tab == TAB_MULTI) { if (multi != null) parts.add(prefix + multi); }
            else if (java.util.Objects.equals(single, multi)) { if (single != null) parts.add(prefix + single); }
            else {
                if (single != null) parts.add(EDITOR_TABS[0] + ": " + prefix + single);
                if (multi != null) parts.add(EDITOR_TABS[1] + ": " + prefix + multi);
            }
        }
        return String.join(" \u00b7 ", parts);
    }

    private static String joinParts(String a, String b) {
        return a == null || a.isEmpty() ? b == null ? "" : b : b == null || b.isEmpty() ? a : a + " \u00b7 " + b;
    }

    private void indexLibrary() {
        if (rules == indexedRules && hasFan == indexedFan && shownTab() == indexedTab) return;
        cardDetails = PerAppAutomationSettings.cardDetails(this);
        library.clear();
        anySaved = false;
        Map<String, java.util.Set<String>> groupSkips = groups.isEmpty() ? Map.of() : AutomationGroups.skips(this);
        int tab = shownTab();
        irIndexed = IrSteps.all(this);
        // An app whose only action is an IR button has a card too.
        Map<String, PerAppAutomationSettings.Rule> withIr = new java.util.LinkedHashMap<>(rules);
        for (String irApp : IrSteps.apps(irIndexed)) withIr.putIfAbsent(irApp, PerAppAutomationSettings.DEFAULT);
        for (var entry : withIr.entrySet()) {
            String pkg = entry.getKey();
            PerAppAutomationSettings.Rule rule = entry.getValue();
            boolean ir = IrSteps.app(irIndexed, pkg);
            // A rule with only a fan mode is hidden on a Pod without a fan.
            PerAppAutomationSettings.Rule visible = hasFan ? rule : rule.withFan(PerAppAutomationSettings.UNCHANGED)
                    .withCloses(withoutCloseFan(rule.closes()));
            if (visible.configured() || ir) anySaved = true;
            // Each window mode's tab lists the rules with something set for that mode. A
            // rule set only for the other mode is listed too, dimmed ("Set for Multi-window only"), as the display
            // cards are; searching or filtering leaves those out.
            if (!visible.configured() && !ir) continue;
            AutomationGroups.Group inGroup = AutomationGroups.groupOf(this, pkg, groups);
            PerAppAutomationSettings.Rule effective = inGroup != null && inGroup.on()
                    ? AutomationGroups.merge(visible, inGroup.rule(), groupSkips.getOrDefault(pkg, java.util.Set.of()),
                            pkg, getPackageName()) : visible;
            boolean dim = tab == TAB_SINGLE && !effective.configuredIn(PerAppAutomationSettings.SINGLE)
                    && !irIn(pkg, PerAppAutomationSettings.SINGLE)
                    || tab == TAB_MULTI && !effective.configuredIn(PerAppAutomationSettings.MULTI)
                    && !irIn(pkg, PerAppAutomationSettings.MULTI);
            String label = (ConnectAutomation.shortcut(pkg) ? "Run " : "") + name(pkg);
            String custom = appNames.get(pkg);
            boolean on = !offApps.contains(pkg);
            // Part of the latest run skipped or not confirmed shows instead of "Last triggered", in amber.
            String issue = on ? AutomationResults.cardIssue(results.get(pkg), System.currentTimeMillis(),
                    java.util.Locale.getDefault()) : null;
            String plus = inGroup == null || !inGroup.on() || !inGroup.rule().configured() ? ""
                    : " · + " + inGroup.name();
            // Action details off: a cyan count per tab that opens its list (the group stays named after them).
            List<ActionList> lists = dim || cardDetails ? List.of() : appLists(pkg, visible, hasFan, tab);
            library.add(new SavedApp(new AutomationRuleList.Item(pkg, label, dim ? otherModeOnly(tab)
                    : cardDetails ? joinParts(summary(pkg, visible, hasFan, tab, this::name), irCardText(pkg, tab)) + plus
                    : plus.isEmpty() ? "" : plus.substring(3), on,
                    issue != null ? issue : !on && !plus.isEmpty() ? groupStillApplies(inGroup.name())
                            : status(on, triggers.get(pkg), System.currentTimeMillis()), issue != null,
                    custom == null ? "" : custom, dim, lists),
                    SettingsSearch.words((custom == null ? label : label + " " + custom)
                            + (rule.companions().isEmpty() ? "" : " " + appWords(rule.companions()))
                            + closeWords(rule) + " " + irCardText(pkg, TAB_ALL)), effective, inGroup != null));
        }
        indexedRules = rules;
        indexedFan = hasFan;
        indexedTab = tab;
        if (filterMenu != null) updateFilters();
    }

    /** The list tab shown (the current window mode's until one is chosen; All while that isn't known). */
    private int shownTab() {
        if (listTab >= TAB_ALL) return listTab;
        return windowMode == ExternalShortcutPolicy.SINGLE ? TAB_SINGLE
                : windowMode == ExternalShortcutPolicy.MULTI ? TAB_MULTI : TAB_ALL;
    }

    /**
     * INAIR's window mode can change while an editor stays open (Window Controls opens over it); reading it again
     * when the page gets focus back keeps Run now's greyed-out state current.
     */
    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && testButton != null) readWindowMode();
    }

    /** INAIR's window mode now (a settings read, off the main thread), for "• Now" and the opening tab. */
    private void readWindowMode() {
        int read = ++windowModeRead;
        android.content.Context app = getApplicationContext();
        new Thread(() -> {
            int mode = WindowSceneControl.currentMode(app);
            runOnUiThread(() -> {
                if (read != windowModeRead || isFinishing() || isDestroyed()) return;
                boolean changed = mode != windowMode;
                windowMode = mode;
                updateModeNote();
                if (testButton != null) refreshFooter();  // Run now follows INAIR's window mode
                if (changed && listTab < TAB_ALL) {
                    indexedRules = null;
                    renderList(true);
                }
            });
        }, "AutomationsWindowMode").start();
    }

    /**
     * Which window mode INAIR is in, said once in the editor while you're on the other mode's tab (945's
     * "• Now" on the tabs read like "the tab you're on"). Unknown mode: nothing.
     */
    private void updateModeNote() {
        if (listTabs != null) listTabs.select(shownTab());
        if (editorModeNote == null) return;
        int current = windowMode == ExternalShortcutPolicy.SINGLE ? PerAppAutomationSettings.SINGLE
                : windowMode == ExternalShortcutPolicy.MULTI ? PerAppAutomationSettings.MULTI : 0;
        boolean other = current != 0 && current != editMode;
        editorModeNote.setVisibility(other ? View.VISIBLE : View.GONE);
        if (other) editorModeNote.setText(modeNote(current));
    }

    /** The editor's note while INAIR is in {@code current} and the other mode's tab is shown. */
    static String modeNote(int current) {
        boolean multi = current == PerAppAutomationSettings.MULTI;
        return "INAIR is in " + (multi ? EDITOR_TABS[1] : EDITOR_TABS[0]) + " now. These actions run in "
                + (multi ? EDITOR_TABS[0] : EDITOR_TABS[1]) + ".";
    }

    /** A card set only for the other window mode, on {@code tab}. */
    static String otherModeOnly(int tab) {
        return "Set for " + (tab == TAB_MULTI ? EDITOR_TABS[0] : EDITOR_TABS[1]) + " only";
    }

    /**
     * A turned-off app in a group that's on still gets the group's actions (the switch turns off only the
     * app's own), so its card says so instead of a bare "Turned off".
     */
    static String groupStillApplies(String group) {
        return TURNED_OFF + " · " + group + " group still applies";
    }

    /** The card's last line. */
    static String status(boolean on, Long lastTriggered, long now) {
        if (!on) return TURNED_OFF;
        if (lastTriggered == null || lastTriggered <= 0) return "Not triggered yet";
        return "Last triggered " + PerAppAutomationSettings.ago(lastTriggered, now, java.util.Locale.getDefault());
    }

    private java.util.Set<String> configuredPackages() {
        java.util.Set<String> result = new java.util.HashSet<>();
        rules.forEach((pkg, rule) -> { if (rule.configured()) result.add(pkg); });
        return result;
    }

    /**
     * The apps with a rule and the display
     * triggers with actions, whose Last triggered times Toolkit keeps (the helper's own memory restarts with it).
     */
    private java.util.Set<String> configuredKeys() {
        java.util.Set<String> keys = configuredPackages();
        for (ConnectAutomation.Trigger trigger : ConnectAutomation.Trigger.values())
            if (ConnectAutomation.configured(this, trigger)) keys.add(trigger.resultKey);
        return keys;
    }

    /** The switched-off apps (dropping any whose rule is gone) and the stored trigger times. */
    private void loadRuleState() {
        offApps = PerAppAutomationSettings.pruneTurnedOff(this, configuredPackages());
        triggers = PerAppAutomationSettings.lastTriggered(this);
        appNames = AutomationNames.apps(this);
        groups = AutomationGroups.load(this);
        indexedRules = null;
    }

    /** Asks the helper when each rule last ran and keeps the newest time per app. */
    private void readTriggers() {
        int read = ++triggerRead;
        PrivilegeBridge.get(this).readAutomationTriggers(reported -> {
            if (read != triggerRead || isFinishing() || isDestroyed()) return;
            Map<String, Long> merged = PerAppAutomationSettings.mergeTriggers(this,
                    reported == null ? Map.of() : reported, configuredKeys(), System.currentTimeMillis());
            if (merged.equals(triggers)) return;
            triggers = merged;
            indexedRules = null;
            renderList();
            refreshDisplaySection();
        });
        readResults();
    }

    /** The helper's latest results per action, for the cards and the editor's result lines (memory only). */
    private void readResults() {
        int read = ++resultRead;
        PrivilegeBridge.get(this).readAutomationResults(reported -> {
            if (read != resultRead || isFinishing() || isDestroyed() || reported == null) return;
            if (sameResults(reported, results)) return;
            results = reported;
            indexedRules = null;
            renderList();
            syncRows();
        });
    }

    private static boolean sameResults(Map<String, AutomationResults.Result[]> a, Map<String, AutomationResults.Result[]> b) {
        if (!a.keySet().equals(b.keySet())) return false;
        for (var entry : a.entrySet()) if (!java.util.Arrays.equals(entry.getValue(), b.get(entry.getKey()))) return false;
        return true;
    }

    /** A card's switch turns that app's saved rules off or back on, without opening the rule. */
    private void toggleRule(String pkg, boolean on) {
        if (!PerAppAutomationSettings.setTurnedOff(getApplicationContext(), pkg, !on)) {
            Toast.makeText(this, "Couldn't change this automation. Try again.", Toast.LENGTH_SHORT).show();
        }
        offApps = PerAppAutomationSettings.turnedOff(this);
        indexedRules = null;
        renderList();
        page.announceForAccessibility(name(pkg) + (on ? " automation on" : " automation turned off"));
    }

    private void renderList(boolean resetToTop) {
        if (groupsPage) {  // The App groups page lists only the groups
            page.setHasSavedRules(false);
            refreshGroups();
            if (searchKeyboard != null) searchKeyboard.setSearchAvailable(false);
            return;
        }
        indexLibrary();
        List<AutomationRuleList.Item> shown = new ArrayList<>();
        List<String> terms = SettingsSearch.words(query);
        boolean symbolsOnly = terms.isEmpty() && !query.isBlank();
        int mask = activeFilters();
        int tab = shownTab();
        boolean narrowed = !query.isBlank() || mask != 0;
        for (SavedApp app : library) {
            if (app.item().dim() && narrowed) continue;
            if (!SettingsSearch.wordStarts(app.words(), terms)
                    || symbolsOnly && !WidgetPickerSearch.matches(app.item().name(), query)) continue;
            if (mask == 0 || tab != TAB_MULTI && appMatches(app, mask, PerAppAutomationSettings.SINGLE)
                    || tab != TAB_SINGLE && appMatches(app, mask, PerAppAutomationSettings.MULTI)) shown.add(app.item());
        }
        sortAppCards(shown, sortOrder, triggers);
        // Count configured display cards on All, and each matching display card in a narrowed list.
        int cardsShown = filterDisplayCards(terms, symbolsOnly, mask, tab, narrowed);
        int counted = shown.size() + cardsShown;
        String countText = getResources().getQuantityString(R.plurals.automation_rules_shown, counted, counted);
        if (!countText.contentEquals(resultCount.getText())) {
            resultCount.setText(countText);
            resultCount.post(this::placeGroupsLink);  // App groups follows the count
        }
        clearMatches.setText(mask == 0 ? "Clear search" : "Clear filters");
        page.rules.submit(shown, selectedPackage, tab == TAB_SINGLE && !narrowed
                ? "No Single-window app automations." : tab == TAB_MULTI && !narrowed
                ? "No Multi-window app automations." : cardsShown > 0
                ? "No matching app automations." : "No matching automations.", resetToTop);
        if (listTabs != null) listTabs.select(tab);
        page.setDisplayShown(!narrowed || cardsShown > 0);
        refreshDisplaySection();
        // Any automation in either window mode keeps the list (and its tabs); an empty tab says so in the list.
        boolean hasRules = anySaved || hasConfiguredDisplay;
        clearMatches.setVisibility(hasRules && counted == 0 && narrowed ? View.VISIBLE : View.GONE);
        page.setHasSavedRules(hasRules);
        searchKeyboard.setSearchAvailable(selectedPackage == null && hasRules);
    }

    static void sortAppCards(List<AutomationRuleList.Item> shown, int sortOrder, Map<String, Long> triggers) {
        Comparator<AutomationRuleList.Item> byName = Comparator.comparing(
                item -> item.alias().isEmpty() ? item.name() : item.alias(), String.CASE_INSENSITIVE_ORDER);
        Comparator<AutomationRuleList.Item> order = sortOrder == SORT_DESCENDING ? byName.reversed() : byName;
        if (sortOrder == SORT_LAST_TRIGGERED) {
            order = Comparator.comparingLong((AutomationRuleList.Item item) -> triggers.getOrDefault(item.pkg(), 0L))
                    .reversed().thenComparing(byName);
        }
        shown.sort(Comparator.comparing(AutomationRuleList.Item::dim).thenComparing(order)
                .thenComparing(AutomationRuleList.Item::pkg));
    }

    private boolean appMatches(SavedApp app, int mask, int mode) {
        PerAppAutomationSettings.Rule rule = app.rule();
        int s = PerAppAutomationSettings.SINGLE, m = PerAppAutomationSettings.MULTI;
        boolean single = mode == s, multi = mode == m;
        String pkg = app.item().pkg();
        if (!rule.configuredIn(mode) && !irIn(pkg, mode)) return false;
        for (int id : MENU_IDS) {
            if ((mask & filterBit(id)) == 0) continue;
            boolean match = switch (id) {
                case 1 -> !app.item().on();
                case 2 -> single && rule.layout(s) != AppPreferences.WindowLayout.DEFAULT
                        || multi && rule.layout(m) != AppPreferences.WindowLayout.DEFAULT;
                case 3 -> multi && rule.position() != PerAppAutomationSettings.DEFAULT.position();
                case 4 -> single && rule.ai3d(s) != Ai3dRules.UNCHANGED || multi && rule.ai3d(m) != Ai3dRules.UNCHANGED;
                case 5 -> single && rule.gesture(s) != PerAppAutomationSettings.UNCHANGED
                        || multi && rule.gesture(m) != PerAppAutomationSettings.UNCHANGED
                        || single && rule.closes().rule(s).gestureSet() || multi && rule.closes().rule(m).gestureSet();
                case 6 -> multi && (rule.open() != 0 || rule.closes().rule(m).recenter()
                        || rule.closes().rule(m).desktopFirst());
                case 7 -> single && (rule.effectiveWaitGesture(s) > 0 || rule.effectiveWaitAi3d(s) > 0)
                        || multi && (rule.effectiveWaitGesture(m) > 0 || rule.effectiveWaitOpen() > 0
                        || rule.effectiveWaitBetween() > 0 || rule.effectiveWaitPosition() > 0
                        || rule.effectiveWaitAi3d(m) > 0)
                        || single && (rule.closes().effectiveWait(s) > 0 || closeStepWaits(rule, s))
                        || multi && (rule.closes().effectiveWait(m) > 0 || closeStepWaits(rule, m));
                case 8 -> app.grouped();
                case 9 -> single && rule.closes().set(s) || multi && rule.closes().set(m)
                        || irIndexed.containsKey(IrSteps.close(pkg, mode));
                case 10 -> hasFan && (rule.fan() >= 0 || multi && rule.closes().rule(m).fanSet());
                default -> true;
            };
            if (!match) return false;
        }
        return true;
    }

    /**
     * Which display and 3D cards the search and filter
     * keep; returns how many are shown while narrowed (with nothing narrowed every card shows, as before). A card set
     * only for the other window mode is left out while narrowed, like the dimmed app cards.
     */
    private int filterDisplayCards(List<String> terms, boolean symbolsOnly, int filter, int tab, boolean narrowed) {
        if (connectCard == null) return 0;
        int count = 0;
        boolean single = tab != TAB_MULTI, multi = tab != TAB_SINGLE;
        for (boolean mode3d : new boolean[]{false, true}) {
            LinearLayout card = mode3d ? mode3dCard : connectCard;
            boolean show = true;
            if (narrowed) {
                String title = mode3d ? MODE3D_CARD_TITLE : EXTERNAL_DISPLAY_TITLE;
                show = false;
                for (ConnectAutomation.Trigger trigger : cardTriggers(mode3d)) {
                    ConnectAutomation.Modes rules = ConnectAutomation.modes(this, trigger);
                    for (int mode : new int[]{PerAppAutomationSettings.SINGLE, PerAppAutomationSettings.MULTI}) {
                        boolean one = mode == PerAppAutomationSettings.SINGLE;
                        if (one && !single || !one && !multi) continue;
                        if (rules.configured() && !rules.in(mode).configured()) continue;
                        String text = title + " " + trigger.title + " " + tabName(trigger) + " "
                                + AutomationNames.get(this, trigger.resultKey) + " " + appWords(rules.in(mode).apps());
                        if (textMatches(text, terms, symbolsOnly) && matchesAll(filter,
                                id -> triggerMatches(rules, id, one, !one, hasFan))) show = true;
                    }
                }
                if (!mode3d) {
                    DisconnectAutomation.Rule disconnect = DisconnectAutomation.load(this);
                    String text = title + " " + DISCONNECT_TITLE + " " + TriggerTabs.DISPLAY.labels[1]
                            + " widget deck preferred " + DisconnectAutomation.CLOSE_LABEL;
                    show |= textMatches(text, terms, symbolsOnly) && matchesAll(filter, id -> disconnectMatches(disconnect, id));
                }
            }
            card.setVisibility(show ? View.VISIBLE : View.GONE);
            if (show && (narrowed || displayCardConfigured(mode3d))) count++;
        }
        showRow(connectCard, "automation-display-heading");
        return count;
    }

    private boolean displayCardConfigured(boolean mode3d) {
        Map<String, String> steps = IrSteps.all(this);
        if (!mode3d && (DisconnectAutomation.load(this).configured() || steps.containsKey(IrSteps.disconnect()))) return true;
        for (ConnectAutomation.Trigger trigger : cardTriggers(mode3d))
            if (ConnectAutomation.configured(this, trigger) || irDisplay(steps, trigger)) return true;
        return false;
    }

    /**
     * Whether the Disconnects tab matches a list filter: All rules always (it always does something); Turned off when
     * set and off; With a wait and When it closes when it closes the glasses' apps.
     */
    private boolean textMatches(String text, List<String> terms, boolean symbolsOnly) {
        return SettingsSearch.wordStarts(SettingsSearch.words(text), terms)
                && (!symbolsOnly || WidgetPickerSearch.matches(text, query));
    }

    private static boolean matchesAll(int mask, java.util.function.IntPredicate matches) {
        for (int id : MENU_IDS) if ((mask & filterBit(id)) != 0 && !matches.test(id)) return false;
        return true;
    }

    static boolean disconnectMatches(DisconnectAutomation.Rule rule, int filter) {
        if (filter == 0) return true;
        if (!rule.configured()) return false;
        return switch (filter) {
            case 1 -> !rule.on();
            case 7 -> rule.closeApps() && rule.delay() != AutomationWait.NONE;
            case 9 -> rule.closeApps();
            default -> false;
        };
    }

    private String appWords(String pkg) {
        return pkg == null || pkg.isEmpty() ? "" : name(pkg);
    }

    /** The apps a rule opens when it closes (both window modes), so the card's search finds them too. */
    private String closeWords(PerAppAutomationSettings.Rule rule) {
        List<String> apps = new ArrayList<>(rule.closes().apps(PerAppAutomationSettings.SINGLE));
        for (String app : rule.closes().apps(PerAppAutomationSettings.MULTI)) if (!apps.contains(app)) apps.add(app);
        return apps.isEmpty() ? "" : " " + appWords(apps);
    }

    /** Every app's name in a trigger's list, so a card's search finds each of them. */
    private String appWords(List<String> apps) {
        List<String> words = new ArrayList<>();
        for (String pkg : apps) words.add(appWords(pkg));
        return String.join(" ", words);
    }

    /** A row of display cards, and its heading, show while one of its cards does. */
    private void showRow(View card, String headingTag) {
        if (!(card.getParent() instanceof android.view.ViewGroup row)) return;
        boolean any = false;
        for (int i = 0; i < row.getChildCount(); i++) any |= row.getChildAt(i).getVisibility() != View.GONE;
        row.setVisibility(any ? View.VISIBLE : View.GONE);
        View heading = page.findViewWithTag(headingTag);
        if (heading != null) heading.setVisibility(any ? View.VISIBLE : View.GONE);
    }

    /**
     * Whether a display or 3D card matches a list filter (the app cards' FILTERS, by index). All rules:
     * every card; Turned off: a set card that is off; the rest by its actions in the tab's window modes (display
     * automations have no window layout, window position or group). A 3D Starts rule may enable AI 3D. Recenter or fullscreen counts Recenter view
     * and Go to desktop (which leaves fullscreen).
     */
    static boolean triggerMatches(ConnectAutomation.Modes rules, int filter, boolean single, boolean multi,
            boolean hasFan) {
        if (filter == 0) return true;
        if (!rules.configured()) return false;
        if (filter == 1) return !rules.on();
        boolean match = false;
        for (int mode : new int[]{PerAppAutomationSettings.SINGLE, PerAppAutomationSettings.MULTI}) {
            boolean isMulti = mode == PerAppAutomationSettings.MULTI;
            if (isMulti ? !multi : !single) continue;
            ConnectAutomation.Rule rule = rules.in(mode);
            if (!rule.configured()) continue;
            match |= switch (filter) {
                case 4 -> rule.enableAi3d();
                case 5 -> rule.gestureSet();
                case 6 -> isMulti && (rule.recenter() || rule.desktopFirst());
                case 7 -> rule.waitBefore() != AutomationWait.NONE
                        || rule.gapAfterDesktop() && rule.waitAfterDesktop() != AutomationWait.NONE
                        || rule.gapAfterApp() && rule.waitAfterApp() != AutomationWait.NONE
                        || rule.gapAfterRecenter() && rule.waitAfterRecenter() != AutomationWait.NONE
                        || rule.gapAfterShow() && rule.waitAfterShow() != AutomationWait.NONE;
                case 10 -> hasFan && rule.fanSet();
                default -> false;
            };
        }
        return match;
    }

    /**
     * A card's actions for its list tab. A window mode's tab: that mode's actions ("Landscape, Center ·
     * On open: Fullscreen · AI 3D: On · Gesture: Media"). All: what both modes do, then each mode's own in brief
     * ("Landscape · Multi-window: Center, fullscreen on open"). Fan mode (both modes) ends it.
     */
    static String summary(String pkg, PerAppAutomationSettings.Rule rule, boolean hasFan, int tab) {
        return summary(pkg, rule, hasFan, tab, null);
    }

    /** Card summaries show the leading companion names when the label resolver is available. */
    static String summary(String pkg, PerAppAutomationSettings.Rule rule, boolean hasFan, int tab,
            java.util.function.Function<String, String> appName) {
        List<String> parts = new ArrayList<>();
        if (tab == TAB_SINGLE || tab == TAB_MULTI) {
            parts.addAll(modeParts(pkg, rule, tab == TAB_MULTI ? PerAppAutomationSettings.MULTI
                    : PerAppAutomationSettings.SINGLE, false, appName));
        } else {
            List<String> single = modeParts(pkg, rule, PerAppAutomationSettings.SINGLE, true, appName);
            List<String> multi = modeParts(pkg, rule, PerAppAutomationSettings.MULTI, true, appName);
            List<String> both = new ArrayList<>(single);
            both.retainAll(multi);
            List<String> onlySingle = new ArrayList<>(single), onlyMulti = new ArrayList<>(multi);
            onlySingle.removeAll(both);
            onlyMulti.removeAll(both);
            parts.addAll(both);
            if (!onlySingle.isEmpty()) parts.add("Single-window: " + String.join(", ", onlySingle));
            if (!onlyMulti.isEmpty()) parts.add("Multi-window: " + String.join(", ", onlyMulti));
        }
        if (hasFan && rule.fan() >= 0) parts.add("Fan: " + InairSettings.FAN_LABELS.get(rule.fan()));
        return String.join(" · ", parts);
    }

    /** One window mode's actions, as card parts ({@code brief}: the All tab's shorter words). */
    private static List<String> modeParts(String pkg, PerAppAutomationSettings.Rule rule, int mode, boolean brief,
            java.util.function.Function<String, String> appName) {
        return modeParts(pkg, rule, mode, brief, appName, true);
    }

    /** {@code joinLayout} false: the layout and the position are two parts (an action list counts each). */
    private static List<String> modeParts(String pkg, PerAppAutomationSettings.Rule rule, int mode, boolean brief,
            java.util.function.Function<String, String> appName, boolean joinLayout) {
        List<String> parts = new ArrayList<>();
        boolean multi = mode == PerAppAutomationSettings.MULTI;
        AppPreferences.WindowLayout layout = rule.layout(mode);
        // INAIR Space's layout is its PC stream's, which only Multi-window has.
        boolean layoutSet = layout != AppPreferences.WindowLayout.DEFAULT && (multi || !InairSpaceLayout.isSpace(pkg));
        boolean positionSet = multi && rule.position() != WindowPositionRules.DEFAULT;
        String position = positionSet ? WindowPositionRules.label(rule.position())
                + after(rule.effectiveWaitPosition()) : null;  // With its wait
        // All compares the modes part by part, so there the layout and position are separate parts.
        if (layoutSet && positionSet && !brief && joinLayout) parts.add(WindowLayoutAppsActivity.choiceLabel(pkg, layout) + ", " + position);
        else {
            if (layoutSet) parts.add(WindowLayoutAppsActivity.choiceLabel(pkg, layout));
            if (positionSet) parts.add(position);
        }
        if (multi && rule.open() != 0) {
            // What happens when it opens. With its waits.
            // One action each ("Fullscreen and recenter" is fullscreen).
            boolean recenter = PerAppAutomationSettings.openAction(rule.open()) == PerAppAutomationSettings.OPEN_RECENTER;
            if (brief) {
                parts.add(recenter ? "recenter on open" : "fullscreen on open");
            } else {
                String when = rule.effectiveWaitOpen() > 0
                        ? "On open after " + AutomationWait.shortLabel(rule.effectiveWaitOpen()) : "On open";
                parts.add(when + ": " + (recenter ? "Recenter" : "Fullscreen"));
            }
        }
        if (multi && !rule.companions().isEmpty()) {
            List<String> companions = rule.companions();
            String shown;
            if (appName == null) shown = String.valueOf(companions.size());
            else {
                shown = appName.apply(companions.get(0));
                if (companions.size() > 1) shown += ", " + appName.apply(companions.get(1));
                if (companions.size() > 2) shown += " +" + (companions.size() - 2) + " more";
            }
            parts.add("Companions: " + shown);
        }
        if (rule.ai3d(mode) != Ai3dRules.UNCHANGED) {
            boolean on = rule.ai3d(mode) == Ai3dRules.ENABLE;
            parts.add((brief ? (on ? "AI 3D on" : "AI 3D off") : (on ? "AI 3D: On" : "AI 3D: Off"))
                    + after(rule.effectiveWaitAi3d(mode)));  // With its wait
        }
        if (rule.gesture(mode) != PerAppAutomationSettings.UNCHANGED) {
            int wait = rule.effectiveWaitGesture(mode);
            // A Multi-window gesture mode only runs while the app is fullscreen. The Multi-window tab
            // says so; All keeps one "Gesture: Media" when both modes set the same one.
            boolean fullscreenOnOpen = rule.open() != 0
                    && PerAppAutomationSettings.openAction(rule.open()) == PerAppAutomationSettings.OPEN_FULLSCREEN;
            parts.add("Gesture: " + gestureLabel(rule.gesture(mode))
                    + (wait > 0 ? " after " + AutomationWait.shortLabel(wait) : "")
                    + (multi && !brief && !fullscreenOnOpen ? " (when fullscreen)" : ""));
        }
        if (rule.closes().set(mode)) {
            // What runs after its last window closes ("On close after 3 s: Spotify +2 more"; the first app, then
            // the count of its other actions).
            List<String> apps = rule.closes().apps(mode);
            int count = closesCount(rule, mode);
            String shown = appName == null || apps.isEmpty() ? count + (count == 1 ? " action" : " actions")
                    : appName.apply(apps.get(0)) + (count > 1 ? " +" + (count - 1) + " more" : "");
            parts.add((brief ? "on close: " : "On close" + after(rule.closes().effectiveWait(mode)) + ": ") + shown);
        }
        return parts;
    }

    /** An app card's tabs for its counts: Opens, and Closes when set ({@code tab}: the list's window-mode tab). */
    private List<ActionList> appLists(String pkg, PerAppAutomationSettings.Rule rule, boolean fan, int tab) {
        int single = PerAppAutomationSettings.SINGLE, multi = PerAppAutomationSettings.MULTI;
        ActionList opens = ActionList.of(TRIGGER_TABS[0], tab == TAB_MULTI ? null : opensItems(pkg, rule, single, fan),
                tab == TAB_SINGLE ? null : opensItems(pkg, rule, multi, fan));
        ActionList closes = ActionList.of(TRIGGER_TABS[1], tab == TAB_MULTI ? null : closesItems(pkg, rule, single),
                tab == TAB_SINGLE ? null : closesItems(pkg, rule, multi));
        List<ActionList> lists = new ArrayList<>();
        if (!opens.empty() || closes.empty()) lists.add(opens);
        if (!closes.empty()) lists.add(closes);
        return lists;
    }

    /** What runs when the app opens in {@code mode}: the card's words, with its fan mode (both modes). */
    private List<ActionList.Item> opensItems(String pkg, PerAppAutomationSettings.Rule rule, int mode, boolean fan) {
        List<String> parts = new ArrayList<>();
        for (String part : modeParts(pkg, rule, mode, false, this::name, false))
            if (!part.startsWith("On close")) parts.add(part);  // The Closes tab lists those
        if (fan && rule.fan() >= 0) parts.add("Fan: " + InairSettings.FAN_LABELS.get(rule.fan()));
        String ir = irPart(irIndexed, IrSteps.open(pkg, mode));
        if (ir != null) parts.add(ir);
        return ActionList.items(parts);
    }

    /** What runs after the app's last window closes in {@code mode}, in order. */
    private List<ActionList.Item> closesItems(String pkg, PerAppAutomationSettings.Rule rule, int mode) {
        AppCloseAutomations.Closes closes = rule.closes();
        String ir = irPart(irIndexed, IrSteps.close(pkg, mode));
        if (!closes.set(mode)) return ir == null ? List.of() : List.of(new ActionList.Item(ir, false));
        List<ActionList.Item> items = new ArrayList<>(ActionList.items(ConnectAutomation.summary(closes.rule(mode), this::name)));
        if (closes.companions(mode)) {
            int at = !items.isEmpty() && items.get(0).pause() ? 1 : 0;  // After its wait, as the editor lists it
            items.add(at, new ActionList.Item(CLOSE_COMPANIONS_LABEL, false));
        }
        if (ir != null) items.add(new ActionList.Item(ir, false));
        return items;
    }

    /** A display or 3D tab's actions for its count ({@code tab}: the list's window-mode tab). */
    private ActionList displayList(ConnectAutomation.Trigger trigger, ConnectAutomation.Modes modes, int tab) {
        int single = PerAppAutomationSettings.SINGLE, multi = PerAppAutomationSettings.MULTI;
        Map<String, String> steps = IrSteps.all(this);
        return ActionList.of(tabName(trigger),
                tab == TAB_MULTI ? null : withIr(ActionList.items(ConnectAutomation.summary(modes.in(single), this::name)),
                        irPart(steps, IrSteps.display(trigger, single))),
                tab == TAB_SINGLE ? null : withIr(ActionList.items(ConnectAutomation.summary(modes.in(multi), this::name)),
                        irPart(steps, IrSteps.display(trigger, multi))));
    }

    private static List<ActionList.Item> withIr(List<ActionList.Item> items, String ir) {
        if (ir == null) return items;
        List<ActionList.Item> out = new ArrayList<>(items);
        out.add(new ActionList.Item(ir, false));
        return out;
    }

    /** A display or 3D tab has an IR step in either window mode. */
    private boolean irDisplay(Map<String, String> steps, ConnectAutomation.Trigger trigger) {
        for (int mode : IR_MODES) if (steps.containsKey(IrSteps.display(trigger, mode))) return true;
        return false;
    }

    /** A display tab's IR parts for the list's tab, as irCardText. */
    private String irDisplayText(Map<String, String> steps, ConnectAutomation.Trigger trigger, int tab) {
        String single = irPart(steps, IrSteps.display(trigger, PerAppAutomationSettings.SINGLE));
        String multi = irPart(steps, IrSteps.display(trigger, PerAppAutomationSettings.MULTI));
        if (tab == TAB_SINGLE) return single;
        if (tab == TAB_MULTI) return multi;
        if (java.util.Objects.equals(single, multi)) return single;
        return joinParts(single == null ? null : EDITOR_TABS[0] + ": " + single,
                multi == null ? null : EDITOR_TABS[1] + ": " + multi);
    }

    /** A display card's tabs with actions, for Show actions (the list's window-mode tab applies). */
    private List<ActionList> displayCardLists(boolean mode3d) {
        int tab = shownTab();
        List<ActionList> lists = new ArrayList<>();
        Map<String, String> steps = IrSteps.all(this);
        for (ConnectAutomation.Trigger trigger : cardTriggers(mode3d)) {
            ConnectAutomation.Modes rule = ConnectAutomation.modes(this, trigger);
            if (!rule.configured() && !irDisplay(steps, trigger)) continue;
            ActionList list = displayList(trigger, rule, tab);
            if (!list.empty()) lists.add(list);
        }
        if (!mode3d) {
            DisconnectAutomation.Rule disconnect = DisconnectAutomation.load(this);
            if (disconnect.configured() || AppPreferences.isWidgetDeckEnabled(this) || steps.containsKey(IrSteps.disconnect())) {
                ActionList list = ActionList.plain(TriggerTabs.DISPLAY.labels[1], null,
                        withIr(ActionList.items(disconnectLine(disconnect)), irPart(steps, IrSteps.disconnect())));
                if (!list.empty()) lists.add(list);
            }
        }
        return lists;
    }

    /** " after 5 s" for a set wait, else nothing. */
    private static String after(int seconds) {
        return seconds > 0 ? " after " + AutomationWait.shortLabel(seconds) : "";
    }

    /** A stored gesture value's name ("Native Air Mouse", "Media"...). */
    static String gestureLabel(int stored) {
        if (stored == 0) return "Native Air Mouse";
        int index = PerAppAutomationSettings.gestureIndex(stored);
        String title = index < 0 || index >= CircularGestureView.Mode.values().length ? null
                : GestureNoticePolicy.title(CircularGestureView.Mode.values()[index].name());
        return title == null ? "Leave unchanged" : title;
    }

    /** Add automation: choose an app to open (or start) its automation. */
    private void chooseApp() {
        if (saving) return;
        hideKeyboard();
        LauncherAppPicker.show(this, "Choose app", selectedPackage, PackageManager.MATCH_ALL,
                appAccessChoices(), automationNotes(rules), this::switchApp);
    }

    /** The editor's "When [app] is open": another app for this automation (a change until Save). */
    private void chooseAppForEditor() {
        if (saving) return;
        hideKeyboard();
        LauncherAppPicker.show(this, "Choose app", selectedPackage, PackageManager.MATCH_ALL,
                appAccessChoices(), automationNotes(rules), this::retargetApp);
    }

    /**
     * Choosing another app in the editor's title is a change to this
     * automation (Discard and Save in the top bar); Save moves it to that app. An app with its own automation asks
     * first: open that one instead, or replace it on Save.
     */
    private void retargetApp(String pkg) {
        if (saving || pkg.equals(selectedPackage)) return;
        if (selectedPackage == null || editingGroup != null || connectSelected) { switchApp(pkg); return; }
        PerAppAutomationSettings.Rule theirs = rules.getOrDefault(pkg, PerAppAutomationSettings.DEFAULT);
        if (!pkg.equals(savedPackage) && theirs.configured()) {
            ToolkitDialog.builder(this).setTitle(name(pkg) + " already has an automation")
                    .setMessage("Save would replace " + name(pkg) + "'s automation with this one.")
                    .setNegativeButton("Cancel", null)
                    .setNeutralButton("Open " + name(pkg) + "'s", (dialog, which) -> switchApp(pkg))
                    .setPositiveButton("Replace on Save", (dialog, which) -> moveDraftTo(pkg)).show();
            return;
        }
        moveDraftTo(pkg);
    }

    /** The draft follows another app (its actions fitted to that app); back to the saved app undoes the move. */
    private void moveDraftTo(String pkg) {
        hideKeyboard();
        irMove(selectedPackage, pkg);
        selectedPackage = pkg;
        draft = PerAppAutomationSettings.adaptForApp(draft, pkg, getPackageName());
        memberGroup = AutomationGroups.groupOf(this, pkg, groups);
        if (pkg.equals(savedPackage)) skipDraft = skipSaved;
        else skipDraft = skipMoved = AutomationGroups.skips(this, pkg);
        renderList();
        renderEditor(null);
    }

    static final String HAS_AUTOMATION = "Has an automation";

    /** Apps that already have an automation say so (choosing one opens it, not a second one). */
    static Map<String, String> automationNotes(Map<String, PerAppAutomationSettings.Rule> saved) {
        Map<String, String> notes = new java.util.HashMap<>();
        for (Map.Entry<String, PerAppAutomationSettings.Rule> rule : saved.entrySet())
            if (rule.getValue().configured()) notes.put(rule.getKey(), HAS_AUTOMATION);
        return notes;
    }

    private void switchApp(String pkg) {
        if (saving) return;
        if (pkg.equals(selectedPackage)) return;
        if (!hasUnsavedChanges()) { selectApp(pkg, null); return; }
        android.app.AlertDialog.Builder prompt = ToolkitDialog.builder(this).setTitle("Unsaved changes")
                .setMessage("Save your changes before opening " + name(pkg) + "'s automation?")
                .setNegativeButton("Keep editing", null);
        if (selectedPackage != null && !connectSelected && editingGroup == null) {
            // Save here too (it opens the other automation once saved); Discard changes in red at the left.
            prompt.setNeutralButton("Discard changes", (dialog, which) -> selectApp(pkg, null))
                    .setPositiveButton("Save", (dialog, which) -> { pendingOpen = pkg; saveCurrent(); });
        } else {
            prompt.setPositiveButton("Discard changes", (dialog, which) -> selectApp(pkg, null));
        }
        prompt.show();
    }

    /** The automation to open once the current one has saved (the Unsaved changes prompt's Save). */
    private String pendingOpen;

    private void selectApp(String pkg, String section) {
        hideKeyboard();
        connectSelected = false;
        if (pkg != null && !pkg.equals(selectedPackage)) {
            PerAppAutomationSettings.Rule next = rules.getOrDefault(pkg, PerAppAutomationSettings.DEFAULT);
            // From the When it closes filter (or its result line) it opens on Closes, on a tab with close actions.
            editClosing = "closes".equals(section) || section == null && (activeFilters() & filterBit(9)) != 0 && next.closes().set();
            editMode = editClosing ? closesMode(next) : openingMode(section, next);
        }
        selectedPackage = pkg;
        savedPackage = pkg;
        draft = saved = pkg == null ? PerAppAutomationSettings.DEFAULT
                : rules.getOrDefault(pkg, PerAppAutomationSettings.DEFAULT);
        nameSaved = nameDraft = pkg == null ? "" : AutomationNames.get(this, pkg);
        leaveSaved = GestureLeave.get(this, pkg);
        leaveDraft = leaveSaved.clone();
        letFinishSaved = letFinishDraft = pkg != null && AutomationGroups.letFinish(this, pkg);
        atBootSaved = atBootDraft = false;
        // The app's group, and the group actions it skips.
        if (pkg != null) groups = AutomationGroups.load(this);
        memberGroup = pkg == null ? null : AutomationGroups.groupOf(this, pkg, groups);
        skipSaved = skipDraft = pkg == null ? java.util.Set.of() : AutomationGroups.skips(this, pkg);
        renderList();
        renderEditor(section);
    }

    /**
     * An editor opens on the list tab it came from (All: the current window mode); Window position and
     * the "when it opens" actions are on the Multi-window tab. From All, an automation with actions in one window mode
     * only opens on that mode's tab, so its actions show (a "Multi-window: Center" card doesn't open on an empty tab).
     */
    private int openingMode(String section, boolean singleSet, boolean multiSet) {
        if ("position".equals(section) || "open".equals(section) || "companions".equals(section))
            return PerAppAutomationSettings.MULTI;
        int tab = shownTab();
        if (tab == TAB_MULTI) return PerAppAutomationSettings.MULTI;
        if (tab == TAB_SINGLE) return PerAppAutomationSettings.SINGLE;
        if (singleSet != multiSet) return multiSet ? PerAppAutomationSettings.MULTI : PerAppAutomationSettings.SINGLE;
        return windowMode == ExternalShortcutPolicy.MULTI ? PerAppAutomationSettings.MULTI
                : PerAppAutomationSettings.SINGLE;
    }

    /** The list tab's window mode, else the one with close actions (Single-window when both or neither). */
    private int closesMode(PerAppAutomationSettings.Rule rule) {
        int tab = shownTab();
        if (tab == TAB_MULTI) return PerAppAutomationSettings.MULTI;
        if (tab == TAB_SINGLE) return PerAppAutomationSettings.SINGLE;
        return rule.closes().set(PerAppAutomationSettings.MULTI) && !rule.closes().set(PerAppAutomationSettings.SINGLE)
                ? PerAppAutomationSettings.MULTI : PerAppAutomationSettings.SINGLE;
    }

    /** A copy confirmed after the editor moved on (another app or tab, or while saving) does nothing. */
    private Runnable sameEditor(Runnable action) {
        String owner = selectedPackage;
        Object group = editingGroup;
        int mode = editMode;
        boolean closes = editClosing;
        return () -> {
            if (!saving && java.util.Objects.equals(owner, selectedPackage) && java.util.Objects.equals(group, editingGroup)
                    && mode == editMode && closes == editClosing) action.run();
        };
    }

    private int openingMode(String section, PerAppAutomationSettings.Rule rule) {
        // The Window position and Recenter or fullscreen filters list Multi-window actions: open on their tab.
        if (section == null && (activeFilters() & filterBit(3)) != 0) section = "position";
        else if (section == null && (activeFilters() & filterBit(6)) != 0) section = "open";
        return openingMode(section, rule.configuredIn(PerAppAutomationSettings.SINGLE),
                rule.configuredIn(PerAppAutomationSettings.MULTI));
    }

    /**
     * The editor's Single-window / Multi-window tabs (Widget Deck's segmented look), 946: a note when INAIR
     * is in the other window mode, and "Copy from <other mode> ›" when the other tab has actions this one doesn't match.
     */
    private void addModeTabs(LinearLayout card, boolean canCopy, String copyMessage, Runnable copy) {
        editorTabs = new WidgetVisibilityFilter(this, tab -> {
            editMode = tab == 1 ? PerAppAutomationSettings.MULTI : PerAppAutomationSettings.SINGLE;
            openWait = null;  // a wait editor belongs to the tab it was opened on
            openWaitTag = null;
            renderEditor(null);
        }, EDITOR_TABS, new String[]{"automation-edit-single", "automation-edit-multi"},
                new String[]{"Single-window actions", "Multi-window actions"}, false);
        editorTabs.setTag("automation-editor-tabs");
        editorTabs.select(editMode == PerAppAutomationSettings.MULTI ? 1 : 0);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(dp(EDITOR_TEXT_INSET), dp(8), dp(EDITOR_TEXT_INSET), 0);
        // Beside the window mode, each under its small label: an app's or group's Opens | Closes, the External display
        // card's Connects | Disconnects and the 3D card's Starts | Ends.
        if (!closesEditable()) editClosing = false;
        TriggerTabs kind = triggerTabsKind();
        triggerTabs = null;
        SetupHint hint = new SetupHint(this);
        // What happens when the display disconnects is one set of actions for both window modes.
        hint.show(kind != null && disconnectTab ? null : EDITOR_TABS[editMode == PerAppAutomationSettings.MULTI ? 1 : 0], null,
                kind == null ? null : kind.labels[triggerTabIndex()]);
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(-1, -2);
        hintParams.setMargins(dp(EDITOR_TEXT_INSET), dp(8), dp(EDITOR_TEXT_INSET), 0);
        card.addView(hint, hintParams);
        if (kind != null) {
            triggerTabs = new WidgetVisibilityFilter(this, tab -> {
                if (tab == triggerTabIndex()) return;
                openWait = null;  // a wait editor belongs to the tab it was opened on
                openWaitTag = null;
                if (kind == TriggerTabs.MODE3D) { switchTriggerTab(); return; }
                if (kind == TriggerTabs.DISPLAY) disconnectTab = tab == 1; else editClosing = tab == 1;
                renderEditor(null);
            }, kind.labels, kind.tags, kind.descriptions, true);
            triggerTabs.setTag("automation-trigger-tabs");
            triggerTabs.select(triggerTabIndex());
            TabPair pair = new TabPair(this).spacing(PodUi.windowClass(this) == PodUi.WindowClass.PORTRAIT
                    ? Integer.MAX_VALUE : dp(TAB_PAIR_STACK_DP), dp(12));
            pair.setTag("automation-tab-pair");
            // What happens when the display disconnects doesn't depend on the window mode.
            if (!disconnectTab) pair.addGroup(tabGroup(WINDOW_MODE_LABEL, editorTabs, "automation-tabs-label-mode"), 3f);
            pair.addGroup(tabGroup(kind.label, triggerTabs, "automation-tabs-label-trigger"), 2f);
            card.addView(pair, params);
            refreshEditorTabs();
        } else card.addView(editorTabs, params);
        editorModeNote = PodUi.readingText(this, "", 13, PodUi.SECONDARY);
        editorModeNote.setTag("automation-mode-note");
        LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(-1, -2);
        noteParams.setMargins(dp(EDITOR_TEXT_INSET), dp(6), dp(EDITOR_TEXT_INSET), 0);
        card.addView(editorModeNote, noteParams);
        updateModeNote();
        if (disconnectTab) {
            editorModeNote.setVisibility(View.GONE);
            editorModeNote = null;
            return;
        }
        if (!canCopy) return;
        String other = editMode == PerAppAutomationSettings.MULTI ? EDITOR_TABS[0] : EDITOR_TABS[1];
        TextView link = PodUi.textLink(this, "Copy from " + other, "Copy the actions from " + other);  // its own chevron
        link.setTag("automation-copy-mode");
        link.setMinHeight(dp(40));
        link.setGravity(Gravity.CENTER_VERTICAL);
        link.setOnClickListener(view -> ToolkitDialog.builder(this)
                .setTitle("Copy " + other + "'s actions?")
                .setMessage(copyMessage)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Copy", (dialog, which) -> copy.run()).show());
        LinearLayout.LayoutParams linkParams = new LinearLayout.LayoutParams(-2, -2);
        // Centred under the tabs (it copies between them), and its 40 dp touch area reaches into the
        // empty top of the first action row, so the gap under it matches the gap under the tabs. It sits above that
        // row (no shadow), so it keeps the taps where they overlap.
        linkParams.gravity = Gravity.CENTER_HORIZONTAL;
        linkParams.bottomMargin = -dp(COPY_LINK_OVERLAP_DP);
        link.setOutlineProvider(null);
        link.setTranslationZ(dp(1));
        card.addView(link, linkParams);
    }

    /** Whether a layout, AI 3D or gesture mode set on the other tab differs from this one's. */
    private static boolean modeCopyable(PerAppAutomationSettings.Rule rule, int mode) {
        int other = mode == PerAppAutomationSettings.MULTI ? PerAppAutomationSettings.SINGLE
                : PerAppAutomationSettings.MULTI;
        boolean otherSet = rule.layout(other) != AppPreferences.WindowLayout.DEFAULT
                || rule.ai3d(other) != Ai3dRules.UNCHANGED || rule.gesture(other) != PerAppAutomationSettings.UNCHANGED;
        return otherSet && !rule.copyMode(other, mode).equals(rule);
    }

    /** Hides a divider with nothing shown above it (INAIR Space's Single-window tab has no layout row). */
    private static void hideLeadingDivider(LinearLayout actions) {
        for (int i = 0; i < actions.getChildCount(); i++) {
            View child = actions.getChildAt(i);
            if (child.getVisibility() == View.GONE) continue;
            if ("automation-block-divider".equals(child.getTag())) child.setVisibility(View.GONE);
            return;
        }
    }

    private RuleLine fanLine;
    // Populated by the caller with the confirmed effective fan mode and winning app.
    private TextView fanRuleStatus, fanResult;

    // ---- Send an IR button (1119) ----

    /** The open editor's IR steps: what is stored and the draft (IrSteps key to IR target, "" for none). */
    private final Map<String, String> irSaved = new java.util.HashMap<>(), irDraft = new java.util.HashMap<>();
    /** Which editor those belong to: "app:pkg", "display", "3d", or "" while the list shows (groups have none). */
    private String irSubject = "";
    private static final int[] IR_MODES = {PerAppAutomationSettings.SINGLE, PerAppAutomationSettings.MULTI};

    private String irSubjectNow() {
        if (connectSelected && editingTrigger != null)
            return editingTrigger == ConnectAutomation.Trigger.CONNECT ? "display" : "3d";
        return selectedPackage != null && editingGroup == null ? "app:" + selectedPackage : "";
    }

    /** The open editor's IR keys: an app's opens and closes, or a display card's tabs (and Disconnects). */
    private List<String> irKeys(String subject) {
        List<String> keys = new ArrayList<>();
        if (subject.startsWith("app:")) {
            String pkg = subject.substring(4);
            for (int mode : IR_MODES) { keys.add(IrSteps.open(pkg, mode)); keys.add(IrSteps.close(pkg, mode)); }
        } else if (!subject.isEmpty()) {
            for (ConnectAutomation.Trigger trigger : cardTriggers(subject.equals("3d")))
                for (int mode : IR_MODES) keys.add(IrSteps.display(trigger, mode));
            if (subject.equals("display")) keys.add(IrSteps.disconnect());
        }
        return keys;
    }

    /** A recreated page's IR draft, used once by {@link #irSync} for the same editor. */
    private Bundle irRestored;

    /** Reads the stored steps when another editor opens; the list forgets them. */
    private void irSync() {
        String subject = irSubjectNow();
        Bundle restored = irRestored;
        irRestored = null;
        if (subject.equals(irSubject)) return;
        irSubject = subject;
        irSaved.clear();
        irDraft.clear();
        if (subject.isEmpty()) return;
        Map<String, String> stored = IrSteps.all(this);
        boolean back = restored != null && subject.equals(restored.getString("automation_ir_subject"))
                && restored.getString("automation_ir_saved") != null && restored.getString("automation_ir_draft") != null;
        Map<String, String> opened = back ? IrSteps.parse(restored.getString("automation_ir_saved")) : stored;
        Map<String, String> draft = back ? IrSteps.parse(restored.getString("automation_ir_draft")) : opened;
        for (String key : irKeys(subject)) {
            irSaved.put(key, opened.getOrDefault(key, ""));
            irDraft.put(key, draft.getOrDefault(key, ""));
        }
    }

    /** A draft moved to another app takes its IR choices along (Save removes them from the first app). */
    private void irMove(String from, String to) {
        if (from == null || to == null || from.equals(to) || !irSubject.equals("app:" + from)) return;
        Map<String, String> moved = new java.util.HashMap<>();
        for (int mode : IR_MODES) {
            moved.put(IrSteps.open(to, mode), irDraft.getOrDefault(IrSteps.open(from, mode), ""));
            moved.put(IrSteps.close(to, mode), irDraft.getOrDefault(IrSteps.close(from, mode), ""));
        }
        irSubject = "app:" + to;
        Map<String, String> stored = IrSteps.all(this);
        irSaved.clear();
        for (String key : moved.keySet()) irSaved.put(key, stored.getOrDefault(key, ""));
        irDraft.clear();
        irDraft.putAll(moved);
    }

    private boolean irSet(String key) { return !irDraft.getOrDefault(key, "").isEmpty(); }
    private boolean irSavedSet(String key) { return !irSaved.getOrDefault(key, "").isEmpty(); }
    private boolean irDirty(String key) { return !irDraft.getOrDefault(key, "").equals(irSaved.getOrDefault(key, "")); }
    private boolean irAnySaved() {
        for (String value : irSaved.values()) if (!value.isEmpty()) return true;
        return false;
    }

    /** "IR: Power on Living room TV" for a card, or null. */
    private String irPart(Map<String, String> steps, String key) {
        String target = steps.getOrDefault(key, "");
        if (target.isEmpty()) return null;
        IrRemotes.Remote r = IrRemotes.find(this, IrSend.id(target));
        return r == null ? "IR: a deleted remote" : "IR: " + IrRemotes.label(r, IrSend.key(target)) + " on " + r.name;
    }

    /**
     * "Send an IR button [None]" at the end of an editor tab: one learned button, sent when the automation runs. Shown
     * once an IR remote exists (or a step is set).
     */
    private void addIrRow(LinearLayout actions, String key, boolean indented) {
        String target = irDraft.getOrDefault(key, "");
        boolean set = !target.isEmpty();
        if (!set && !IrRemotes.any(this)) return;
        blockDivider(actions);
        LinearLayout block = sentenceBlock(actions, "ir");
        block.setTag("automation-ir");
        PhraseRow row = new PhraseRow(this);
        if (indented) row.setPaddingRelative(dp(EDITOR_ACTION_INDENT), 0, 0, 0);
        block.addView(row, new LinearLayout.LayoutParams(-2, -2));
        TextView label = phraseLabel(set ? "Send IR button" : IR_UNSET, 0);
        label.setTextColor(set ? PodUi.TEXT : PodUi.SECONDARY);
        LinearLayout phrase = phrase(label, row);
        IrRemotes.Remote remote = set ? IrRemotes.find(this, IrSend.id(target)) : null;
        String title = !set ? "" : remote == null ? "A deleted remote" : IrRemotes.label(remote, IrSend.key(target))
                + " on " + remote.name;
        String[] options = set ? new String[]{"None", title, "Choose another button…"} : new String[]{"None", "Choose a button…"};
        PodUi.Selector value = inlineOption(phrase, IR_UNSET, options, set ? 1 : 0, 0, index -> {
            if (index == 0) {
                irDraft.put(key, "");
                renderEditor(null);
                return;
            }
            if (set && index == 1) return;
            IrSend.pick(this, IR_UNSET, target, chosen -> {
                irDraft.put(key, chosen);
                renderEditor(null);
            });
            renderEditor(null);  // Back to what's chosen while the picker is open (Cancel leaves it as it was)
        });
        value.setTag("automation-ir-value");
        if (set && remote == null) {
            TextView gone = PodUi.readingText(this, "That IR remote was deleted. Choose another button or None.", 13,
                    PodUi.WARNING);
            gone.setTag("automation-ir-gone");
            gone.setPaddingRelative(indented ? dp(EDITOR_ACTION_INDENT) : 0, 0, 0, dp(6));
            block.addView(gone, new LinearLayout.LayoutParams(-1, -2));
        }
    }

    static final String IR_UNSET = "Send an IR button";
    /** Its settings search and All settings title ("Send an IR button" is already the button action's). */
    static final String IR_SEARCH = "IR button in automations";

    private void renderEditor(String section) {
        page.editorRows.removeAllViews();
        fanLine = null;
        fanDivider = null;
        fanSync = null;
        fanRuleStatus = null;
        fanResult = null;
        rowSync.clear();
        boolean selected = selectedPackage != null || connectSelected || editingGroup != null;
        boolean opening = selected && !editorShown;
        if (opening || !selected) {
            openWait = null;  // A newly opened editor starts with its waits closed
            openWaitTag = null;
        }
        editorShown = selected;
        irSync();
        // A list or chooser opened for another editor, tab or app must not act on this one.
        String editorKey = !selected ? "" : connectSelected ? "connect:" + editingTrigger + ":" + editMode
                + (disconnectTab ? ":disconnects" : "")
                : editingGroup != null ? "group:" + editingGroup + ":" + editMode + (editClosing ? ":closes" : "")
                : "app:" + selectedPackage + ":" + editMode + (editClosing ? ":closes" : "");
        if (!editorKey.equals(companionEditorKey)) {
            companionEditorKey = editorKey;
            companionEpoch++;
            if (companionOwner != null && connectAppsDialog != null && connectAppsDialog.isShowing())
                connectAppsDialog.dismiss();
        }
        pageBack.setContentDescription(selected ? "Back to all automations" : listBackDescription);
        page.showEditor(selected);
        if (opening && !page.isInTouchMode()) pageBack.requestFocus();
        if (!selected) { refreshFooter(); return; }
        if (connectSelected) { renderConnectEditor(); return; }
        String pkg = editingGroup != null ? GROUP_SUBJECT : selectedPackage;
        LinearLayout card = page.editorCard();
        if (editingGroup != null) addGroupHeader(card);
        else addAppHeader(card, pkg);
        // Single-window and Multi-window each have their own actions.
        int otherMode = editMode == PerAppAutomationSettings.MULTI ? PerAppAutomationSettings.SINGLE
                : PerAppAutomationSettings.MULTI;
        boolean closing = editClosing && closesEditable();
        if (closing) addModeTabs(card, draft.closes().copyable(editMode), editMode == PerAppAutomationSettings.MULTI
                ? "This tab's close actions are replaced with Single-window's (Switch to multi-window layout, Recenter "
                        + "view and closing companion apps stay as they are). Save keeps the change."
                : "This tab's close actions are replaced with Multi-window's (without Switch to multi-window layout, "
                        + "Recenter view and closing companion apps). Save keeps the change.", sameEditor(() -> {
                    draft = draft.withCloses(draft.closes().copy(otherMode, editMode));
                    renderEditor(null);
                    draftChanged();
                }));
        else addModeTabs(card, modeCopyable(draft, editMode), editMode == PerAppAutomationSettings.MULTI
                ? "Window layout, AI 3D and gesture mode on this tab are replaced with Single-window's. Window "
                        + "position and when it opens stay as they are. Save keeps the change."
                : "Window layout, AI 3D and gesture mode on this tab are replaced with Multi-window's. Save keeps "
                        + "the change.", sameEditor(() -> {
                    draft = draft.copyMode(otherMode, editMode);
                    renderEditor(null);
                    draftChanged();
                }));
        // The trigger and its conditions say it all, so the old "Do the following" heading is gone.
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.VERTICAL);
        actions.setTag("automation-actions");
        card.addView(actions, new LinearLayout.LayoutParams(-1, -2));
        View windowRows = null, open = null, companions = null, ai = null, gesture = null, closeRows = null;
        if (closing) {
            // When the app closes: the display automations' actions, in their order and with their waits.
            openRowsShown = false;
            closeRows = connectActionRows(actions);
        } else {
            AppPreferences.WindowLayout[] layouts = InairSpaceLayout.isSpace(pkg)
                    ? WindowLayoutAppsActivity.spaceChoices(draft.layout(editMode)) : APP_LAYOUTS;
            String[] labels = java.util.Arrays.stream(layouts)
                    .map(layout -> WindowLayoutAppsActivity.choiceLabel(pkg, layout)).toArray(String[]::new);
            windowRows = windowRows(actions, pkg, layouts, labels);
            // The "when it opens" actions (and window position) are on the Multi-window tab.
            open = WindowPositionRules.excluded(pkg) || editMode != PerAppAutomationSettings.MULTI ? null
                    : openRows(actions, blockDivider(actions));
            openRowsShown = open != null;  // The gesture mode's fullscreen line needs them
            // Open companion apps: per-app, Multi-window tab only (no group, trigger or Single-window row).
            if (editingGroup == null && editMode == PerAppAutomationSettings.MULTI && CompanionApps.subject(pkg)) {
                blockDivider(actions);
                companions = companionRows(actions);
            }
            if (!Ai3dRules.excluded(pkg)) ai = ai3dRows(actions, blockDivider(actions));
            gesture = getPackageName().equals(pkg) ? null : gestureRows(actions, blockDivider(actions));
            fanDivider = blockDivider(actions);
            fanLine = new RuleLine("fan");
            actions.addView(fanLine, new LinearLayout.LayoutParams(-1, -2));
            appendFanSelector();
        }
        // An app's IR button when it opens (or closes), on this window mode's tab. Groups have none.
        if (editingGroup == null && selectedPackage != null)
            addIrRow(actions, closing ? IrSteps.close(pkg, editMode) : IrSteps.open(pkg, editMode), closing);
        syncRows();
        hideLeadingDivider(actions);
        LinearLayout tools = new LinearLayout(this);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        page.editorRows.addView(tools, new LinearLayout.LayoutParams(-1, -2));
        // Manual app access and battery controls aren't automations; they live on their own pages.
        // Test takes that slot. It runs the saved rule on the app's open window, or opens the app.
        if (editingGroup == null && saved.configured() && !getPackageName().equals(pkg)) {
            // An outlined Run now (Open app when the app has no window) at the far left.
            testButton = runButton("Run now", this::testRule);
            testButton.setTag("automation-test");
            addRunSlot(tools, testButton);
            refreshRunLabel();
            refreshOpenApps();
        } else {
            testButton = null;
            tools.addView(new Space(this), new LinearLayout.LayoutParams(0, 1, 1f));
        }
        Button lowerBack = PodUi.pageButton(this, "Back", false);
        lowerBack.setTag("automation-editor-back-bottom");
        lowerBack.setBackground(new InsetDrawable(GlassSurface.control(this, 9), 0, dp(10), 0, dp(10)));
        lowerBack.setMinimumWidth(dp(56));
        lowerBack.setMinWidth(dp(56));
        lowerBack.setOnClickListener(view -> onBackPressed());
        addEditorAction(tools, lowerBack, Gravity.CENTER_HORIZONTAL);
        if (editingGroup != null && AutomationGroups.find(groups, editingGroup) != null) {
            // A saved group's Remove group.
            Button remove = quietButton("Remove group", () -> confirmRemoveGroup(editingGroup));
            remove.setTag("automation-group-remove");
            remove.setTextColor(PodUi.iconFeedbackTint(PodUi.ERROR));
            addEditorAction(tools, remove, Gravity.END);
        } else if (editingGroup == null && (saved.configured() || irAnySaved())) {
            Button remove = quietButton("Remove automation", this::confirmRemove);
            remove.setTextColor(PodUi.iconFeedbackTint(PodUi.ERROR));
            addEditorAction(tools, remove, Gravity.END);
        } else tools.addView(new Space(this), new LinearLayout.LayoutParams(0, 1, 1f));
        refreshFooter();
        // An open companion (or close) list follows the row that was changed or moved.
        String companionFocus = connectFocusTag;
        connectFocusTag = null;
        connectListFocus = companionFocus;
        View listRow = closing ? closeRows : companions;
        if (companionFocus != null && listRow != null && !page.isInTouchMode()
                && (connectAppsDialog == null || !connectAppsDialog.isShowing())) {
            View summary = listRow.findViewWithTag(closing ? CLOSES_TAG : COMPANION_TAG);
            if (summary == null && closing) summary = page.editorRows.findViewWithTag(companionFocus);
            if (summary != null) summary.requestFocus();
        }
        View anchor = switch (section == null ? "" : section) {
            case "ai3d" -> ai;
            case "fan" -> fanLine;
            case "gesture" -> gesture;
            case "open" -> open;
            case "companions" -> companions;
            case "closes" -> closeRows;
            case "wait" -> gesture != null ? gesture : open;  // The waits sit on those actions' lines
            case "position" -> windowRows.findViewWithTag("automation-position-value");
            default -> windowRows; // Layout and position share one sentence.
        };
        if (section != null && anchor != null) page.scrollToEditor(anchor);
    }

    /**
     * Evens the space around the faint dividers. A raised action row leaves room below its text and a
     * raised condition row leaves room above it, so blocks that start or end with one tuck into that room.
     */
    private void edges(View view, int top, int bottom) {
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) view.getLayoutParams();
        if (params.topMargin == top && params.bottomMargin == bottom) return;
        params.topMargin = top;
        params.bottomMargin = bottom;
        view.setLayoutParams(params);
    }

    /** Space below a divider: less before a raised condition row, the usual gap before a muted row. */
    private int dividerBottom(boolean conditionFollows) {
        return conditionFollows ? -dp(8) : 0;
    }

    /** Space below a block: tucked under a raised last row, a little more after a note. */
    private int blockBottom(boolean raisedLast, boolean noteLast) {
        return noteLast ? dp(8) : raisedLast ? -dp(14) : 0;
    }

    /** A faint rule between action blocks, so each condition reads with its own action. */
    private View blockDivider(LinearLayout parent) {
        View divider = new View(this);
        divider.setTag("automation-block-divider");
        divider.setBackgroundColor(BLOCK_DIVIDER);
        divider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1) / 2));
        params.setMarginStart(dp(EDITOR_TEXT_INSET));
        params.setMarginEnd(dp(EDITOR_TEXT_INSET));
        params.topMargin = dp(1);  // Tighter blocks; rows keep their 48 dp targets
        params.bottomMargin = 0;
        parent.addView(divider, params);
        return divider;
    }

    /** The cyan chevron that marks the trigger's app name as a menu, matching the inline values. */
    /**
     * A down chevron drawn in the text's own size: about half a letter wide, twice as wide as tall, its
     * middle on the middle of the lowercase letters (half the x-height above the baseline). The line's height is left
     * as the text sets it.
     */
    static final class HeaderChevronSpan extends android.text.style.ReplacementSpan {
        static final float WIDTH_EM = 0.5f, STROKE_EM = 0.085f;
        private final android.graphics.Paint ink = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path = new android.graphics.Path();
        private final android.graphics.Rect letter = new android.graphics.Rect();

        HeaderChevronSpan(int color) {
            ink.setStyle(android.graphics.Paint.Style.STROKE);
            ink.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            ink.setStrokeJoin(android.graphics.Paint.Join.ROUND);
            ink.setColor(color);
        }

        @Override public int getSize(android.graphics.Paint paint, CharSequence text, int start, int end,
                android.graphics.Paint.FontMetricsInt metrics) {
            float size = paint.getTextSize();
            return (int) Math.ceil(size * (WIDTH_EM + STROKE_EM));
        }

        @Override public void draw(android.graphics.Canvas canvas, CharSequence text, int start, int end, float x,
                int top, int y, int bottom, android.graphics.Paint paint) {
            float size = paint.getTextSize();
            paint.getTextBounds("x", 0, 1, letter);
            float middle = y - letter.height() / 2f;
            float stroke = size * STROKE_EM, width = size * WIDTH_EM, half = width / 4f;
            float left = x + stroke / 2f;
            ink.setStrokeWidth(stroke);
            path.reset();
            path.moveTo(left, middle - half);
            path.lineTo(left + width / 2f, middle + half);
            path.lineTo(left + width, middle - half);
            canvas.drawPath(path, ink);
        }
    }


    /** How the fan mode is chosen, opened from the fan condition's info icon. */
    private void showFanHelp() {
        ToolkitScrollView scroll = new ToolkitScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setTag("automation-fan-help-dialog");
        body.setPadding(dp(20), dp(4), dp(20), dp(8));
        scroll.addView(body);
        String[][] sections = {
                {"Single-window", "The focused app's fan mode is used."},
                {"Multi-window", "Visible apps share one fan mode. Auto takes priority, then Silent, then Off."},
                {null, "Example: App One is set to Silent and App Two to Auto. While both are visible, "
                        + "the fan uses Auto. Close or hide App Two and it switches to Silent."},
                {"Your own changes", "If you change the fan mode yourself, your choice takes priority."},
                {"When no automation applies", "The fan follows the fallback in Manage defaults. "
                        + "By default it goes back to the mode it had before."}};
        for (String[] section : sections) {
            if (section[0] != null) {
                TextView heading = PodUi.readingText(this, section[0], 14, PodUi.TEXT);
                heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                heading.setAccessibilityHeading(true);
                heading.setPadding(0, dp(10), 0, dp(2));
                body.addView(heading);
            }
            TextView text = PodUi.readingText(this, section[1], section[0] == null ? 13 : 14,
                    section[0] == null ? PodUi.SECONDARY : FAN_HELP_BODY);
            text.setLineSpacing(dp(2), 1f);
            if (section[0] == null) text.setPadding(0, dp(4), 0, 0);
            body.addView(text);
        }
        ToolkitDialog.builder(this).setTitle("How fan mode is chosen").setView(scroll)
                .setPositiveButton("Close", null).show();
    }

    /** A stroked info glyph: gray at rest, white while hovered, pressed or focused (no box, 922). */
    private static final class InfoGlyph extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint ink = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final float unit;
        private int color = PodUi.SECONDARY;

        InfoGlyph(Context context) {
            unit = context.getResources().getDisplayMetrics().density;
            ink.setStyle(android.graphics.Paint.Style.STROKE);
            ink.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        }

        @Override public boolean isStateful() { return true; }

        @Override protected boolean onStateChange(int[] state) {
            boolean active = false;
            for (int value : state) {
                if (value == android.R.attr.state_pressed || value == android.R.attr.state_hovered
                        || value == android.R.attr.state_focused) active = true;
            }
            int next = active ? PodUi.TEXT : PodUi.SECONDARY;
            if (next == color) return false;
            color = next;
            invalidateSelf();
            return true;
        }

        @Override public void draw(android.graphics.Canvas canvas) {
            android.graphics.Rect bounds = getBounds();
            float cx = bounds.exactCenterX(), cy = bounds.exactCenterY();
            ink.setColor(color);
            ink.setStrokeWidth(1.75f * unit);
            canvas.drawCircle(cx, cy, 8f * unit, ink);
            ink.setStrokeWidth(2f * unit);
            canvas.drawLine(cx, cy - 0.5f * unit, cx, cy + 4f * unit, ink);
            canvas.drawPoint(cx, cy - 4f * unit, ink);
        }

        @Override public void setAlpha(int alpha) { ink.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { ink.setColorFilter(filter); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    private void appendFanSelector() {
        if (fanLine == null) return;
        // Fan controls exist only on a Pod that confirms it has a fan; fanless Pods never show them.
        boolean available = hasFan && !WindowPositionRules.excluded(selectedPackage);
        fanLine.setVisibility(available ? View.VISIBLE : View.GONE);
        if (fanDivider != null) fanDivider.setVisibility(available ? View.VISIBLE : View.GONE);
        fanLine.phrase.removeViews(1, fanLine.phrase.getChildCount() - 1); // Keep only the label.
        rowSync.remove(fanSync);
        fanSync = null;
        if (!available) { updateFanOutcomePolling(); return; }
        PodUi.Selector value = inlineOption(fanLine.phrase, "Fan mode",
                new String[]{"Leave unchanged", InairSettings.FAN_AUTO_CHOICE, "Silent", "Off"},
                draft.fan() + 1, -EDITOR_WINDOW_OFFSET, index -> {
                    draft = draft.withFan(index - 1);  // The same in both window modes
                    syncRows();
                    draftChanged();
                    updateFanOutcomePolling();
                });
        value.setTag("automation-fan-value");
        if (fanRuleStatus == null) {
            fanRuleStatus = PodUi.readingText(this, "", 13, PodUi.TEXT);
            fanRuleStatus.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            fanRuleStatus.setTag("automation-fan-rule-status");
            fanRuleStatus.setPaddingRelative(dp(EDITOR_ACTION_INDENT), 0, 0, dp(4));
            fanRuleStatus.setVisibility(View.GONE);
            LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(-1, -2);
            statusParams.topMargin = -dp(18); // Up into the space below the raised fan action.
            fanLine.addView(fanRuleStatus, fanLine.indexOfChild(fanLine.heat), statusParams);
        }
        if (fanResult == null) fanResult = resultLine(fanLine, AutomationResults.FAN);
        if (fanLine.findViewWithTag("automation-group-note-" + AutomationGroups.FAN) == null)
            groupNote(fanLine, AutomationGroups.FAN);
        TextView result = fanResult;
        RuleLine line = fanLine;
        Runnable sync = () -> {
            boolean set = draft.fan() >= 0;
            line.conditionRow.setVisibility(set ? View.VISIBLE : View.GONE);
            line.label.setText(set ? emphasize("Set fan mode to", "fan mode") : FAN_UNSET);
            line.label.setTextColor(set ? PodUi.TEXT : PodUi.SECONDARY);
            rowOffset(line.label, value, set ? -EDITOR_WINDOW_OFFSET : 0);
            line.sentence.setPaddingRelative(set ? dp(EDITOR_ACTION_INDENT) : 0, 0, 0, 0);
            // AI 3D heats the Pod and the fan normally ramps, so warn before a quiet fan.
            boolean hot = (draft.ai3d() == Ai3dRules.ENABLE || draft.ai3dMulti() == Ai3dRules.ENABLE) && draft.fan() > 0;
            line.heat.setText(draft.fan() == 1 ? HEAT_SILENT : HEAT_OFF);
            line.heat.setVisibility(hot ? View.VISIBLE : View.GONE);
            LinearLayout.LayoutParams heatParams = (LinearLayout.LayoutParams) line.heat.getLayoutParams();
            boolean status = fanRuleStatus.getVisibility() == View.VISIBLE;
            heatParams.topMargin = status ? dp(2) : -dp(18);
            line.heat.setLayoutParams(heatParams);
            if (fanDivider != null) {
                LinearLayout.LayoutParams dividerParams = (LinearLayout.LayoutParams) fanDivider.getLayoutParams();
                edges(fanDivider, dividerParams.topMargin, dividerBottom(set));
            }
            boolean shown = showResult(result, AutomationResults.FAN, set, draft.fan() == saved.fan(),
                    status || hot ? 0 : resultTuck(set));
            edges(line, 0, blockBottom(set && !shown, status || hot || shown));
        };
        fanSync = sync;
        rowSync.add(sync);
        sync.run();
        updateFanOutcomePolling();
    }

    private boolean canReadFanOutcome() {
        return fanStatusActive && editorShown && hasFan && fanRuleStatus != null && selectedPackage != null
                && draft.fan() == saved.fan() && saved.fan() >= 0;
    }

    private void updateFanOutcomePolling() {
        fanStatusEpoch++;
        if (page == null) return;
        page.removeCallbacks(fanOutcomePoll);
        showFanOutcome(null);
        if (canReadFanOutcome()) page.post(fanOutcomePoll);
    }

    private void readFanOutcome() {
        if (!canReadFanOutcome()) return;
        int epoch = fanStatusEpoch;
        PrivilegeBridge.get(this).readAutomationFanStatus(selectedPackage, status -> {
            if (epoch != fanStatusEpoch || !canReadFanOutcome()) return;
            showFanOutcome(status);
            if (PrivilegeBridge.get(this).isConnected()) page.postDelayed(fanOutcomePoll, 2200);
        });
    }

    private void showFanOutcome(PrivilegeBridge.AutomationFanStatus status) {
        if (fanRuleStatus == null) return;
        boolean competing = status != null && status.mode() < saved.fan()
                && !status.winningApp().equals(selectedPackage);
        fanRuleStatus.setVisibility(competing ? View.VISIBLE : View.GONE);
        if (competing) fanRuleStatus.setText(getString(R.string.automation_fan_winner,
                InairSettings.FAN_LABELS.get(status.mode()), name(status.winningApp())));
        if (fanSync != null) fanSync.run(); // The heat note sits below the status when both show.
    }

    private String layoutValue(String pkg) {
        AppPreferences.WindowLayout layout = draft.layout(editMode);
        String value = WindowLayoutAppsActivity.choiceLabel(pkg, layout);
        if (layout == AppPreferences.WindowLayout.DEFAULT) value = "Toolkit default";
        if (layout == AppPreferences.WindowLayout.DEFAULT && !InairSpaceLayout.isSpace(pkg)) {
            AppPreferences.WindowLayout inherited = AppPreferences.getDefaultWindowLayout(this);
            if (inherited == AppPreferences.WindowLayout.PORTRAIT
                    || inherited == AppPreferences.WindowLayout.LANDSCAPE
                    || inherited == AppPreferences.WindowLayout.WIDE) {
                return value + " (" + inherited.label + ")";
            }
        }
        return value;
    }

    private void syncRows() {
        for (Runnable sync : rowSync) sync.run();
    }

    /**
     * This tab's window layout, and on the Multi-window tab its window position. No condition line for
     * the layout: the tab is the window mode. INAIR Space's layout is its PC stream's ("In the PC stream",
     * Multi-window tab only); Toolkit's and Space's layout is one for both modes. A set window position
     * has its own "When it opens · wait" line above it, so it's on its own row (no longer one sentence with the
     * layout: the wait delays only the position).
     */
    private View windowRows(LinearLayout parent, String pkg, AppPreferences.WindowLayout[] layouts, String[] labels) {
        int mode = editMode;
        boolean shared = !PerAppAutomationSettings.supportsLayoutScope(pkg, getPackageName());
        boolean space = InairSpaceLayout.isSpace(pkg);
        boolean showLayout = !space || mode == PerAppAutomationSettings.MULTI;
        boolean hasPosition = mode == PerAppAutomationSettings.MULTI && !WindowPositionRules.excluded(pkg);
        LinearLayout block = sentenceBlock(parent, "Window layout");
        TextView layoutNote = condition(block, SPACE_CONDITION);
        PhraseRow sentence = new PhraseRow(this);
        block.addView(sentence, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout layoutPhrase = phrase(phraseLabel("", 0), sentence);
        TextView layoutLabel = (TextView) layoutPhrase.getChildAt(0);
        PodUi.Selector layoutSelector = inlineOption(layoutPhrase, "Window layout", labels,
                java.util.Arrays.asList(layouts).indexOf(draft.layout(mode)), 0, index -> {
                    AppPreferences.WindowLayout value = layouts[index];
                    draft = shared ? draft.withLayout(PerAppAutomationSettings.SINGLE, value)
                            .withLayout(PerAppAutomationSettings.MULTI, value) : draft.withLayout(mode, value);
                    syncRows();
                    draftChanged();
                });
        layoutSelector.setTag("automation-layout-value");
        if (!showLayout) layoutPhrase.setVisibility(View.GONE);
        if (getPackageName().equals(pkg)) detail(block, TOOLKIT_LAYOUT_NOTE);
        TextView layoutResult = resultLine(block, AutomationResults.LAYOUT);
        TextView positionLabel = null;
        PodUi.Selector positionValue = null;
        PhraseRow positionCondition = null;
        WaitControl positionWait = null;
        LinearLayout positionPhraseRow = null;
        View positionDivider = null;
        if (hasPosition) {
            // Layout and position are now separate actions, so the faint rule between actions goes
            // between them too.
            positionDivider = new View(this);
            positionDivider.setTag("automation-position-divider");
            positionDivider.setBackgroundColor(BLOCK_DIVIDER);
            positionDivider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1) / 2));
            dividerParams.topMargin = dp(1);
            block.addView(positionDivider, dividerParams);
            // "When it opens · wait [0 s]" above a set window position.
            positionCondition = new PhraseRow(this);
            positionCondition.setTag("automation-position-condition");
            block.addView(positionCondition, new LinearLayout.LayoutParams(-2, -2));
            TextView condition = phraseLabel(OPEN_CONDITION, EDITOR_WINDOW_OFFSET);
            condition.setTextColor(PodUi.SECONDARY);
            phrase(condition, positionCondition);
            positionWait = conditionWait(positionCondition, POSITION_WAIT_LABEL, "automation-wait-position",
                    draft.waitPosition(), CHIP_POSITION, BUILT_IN_POSITION,
                    seconds -> draft = draft.withWaitPosition(seconds));
            addWaitEditor(block, positionWait, 0);
            PhraseRow positionSentence = new PhraseRow(this);
            block.addView(positionSentence, new LinearLayout.LayoutParams(-2, -2));
            LinearLayout positionPhrase = phrase(phraseLabel("", 0), positionSentence);
            positionPhraseRow = positionPhrase;
            positionLabel = (TextView) positionPhrase.getChildAt(0);
            positionValue = inlineOption(positionPhrase, "Window position",
                    java.util.Arrays.stream(POSITIONS).mapToObj(WindowPositionRules::label).toArray(String[]::new),
                    indexOf(POSITIONS, draft.position()), 0, index -> {
                        draft = draft.withPosition(POSITIONS[index]);
                        syncRows();
                        draftChanged();
                    });
            positionValue.setTag("automation-position-value");
            // Each choice says what it does under its name.
            // Bottom center's amber line about the window that was pinned.
            positionValue.setOptionHints(java.util.Arrays.stream(POSITIONS).mapToObj(WindowPositionRules::hint)
                    .toArray(String[]::new), java.util.Arrays.stream(POSITIONS)
                    .mapToObj(WindowPositionRules::warning).toArray(String[]::new));
        }
        // Once picked, the same line under the row (Top center also says how to see it without 3DoF).
        TextView positionNote = hasPosition ? editorNote(block, "automation-position-note") : null;
        if (positionNote != null) {
            // Under the raised position row, like AI 3D's and gesture mode's notes.
            positionNote.setPaddingRelative(dp(EDITOR_ACTION_INDENT), 0, 0, dp(4));
            ((LinearLayout.LayoutParams) positionNote.getLayoutParams()).topMargin = -dp(18);
        }
        TextView positionWarning = hasPosition ? editorNote(block, "automation-position-warning") : null;
        if (positionWarning != null) {
            positionWarning.setTextColor(PodUi.WARNING);
            positionWarning.setPaddingRelative(dp(EDITOR_ACTION_INDENT), 0, 0, dp(4));
            ((LinearLayout.LayoutParams) positionWarning.getLayoutParams()).topMargin = -dp(2);
        }
        View positionRule = positionDivider;
        TextView positionResult = hasPosition ? resultLine(block, AutomationResults.POSITION) : null;
        TextView positionText = positionLabel;
        PodUi.Selector positionSelector = positionValue;
        PhraseRow positionConditionRow = positionCondition;
        WaitControl positionWaitControl = positionWait;
        LinearLayout positionPhraseLine = positionPhraseRow;
        rowSync.add(() -> {
            // The inherited default shape stays in the trigger; the menu keeps its check on "Toolkit default".
            layoutSelector.setDisplayLabel(layoutValue(pkg));
            // An action that is still at its default is one muted row.
            boolean layoutSet = showLayout && draft.layout(mode) != AppPreferences.WindowLayout.DEFAULT;
            boolean positionSet = hasPosition && draft.position() != WindowPositionRules.DEFAULT;
            // INAIR Space's PC stream is the one condition left: its action is raised and indented beneath it.
            boolean conditioned = space && layoutSet;
            layoutNote.setVisibility(conditioned ? View.VISIBLE : View.GONE);
            layoutLabel.setText(layoutSet ? emphasize("Set window layout to", "window layout") : LAYOUT_UNSET);
            layoutLabel.setTextColor(layoutSet ? PodUi.TEXT : PodUi.SECONDARY);
            rowOffset(layoutLabel, layoutSelector, conditioned ? -EDITOR_WINDOW_OFFSET : 0);
            layoutPhrase.setPaddingRelative(conditioned ? dp(EDITOR_ACTION_INDENT) : 0, 0, 0, 0);
            if (positionText != null) {
                // A set position sits under its own condition line, raised and indented like the others.
                positionConditionRow.setVisibility(positionSet ? View.VISIBLE : View.GONE);
                if (!positionSet) positionWaitControl.dismiss();
                positionText.setText(positionSet ? emphasize("Set window position to", "window position")
                        : POSITION_UNSET);
                positionText.setTextColor(positionSet ? PodUi.TEXT : PodUi.SECONDARY);
                rowOffset(positionText, positionSelector, positionSet ? -EDITOR_WINDOW_OFFSET : 0);
                positionPhraseLine.setPaddingRelative(positionSet ? dp(EDITOR_ACTION_INDENT) : 0, 0, 0, 0);
                LinearLayout.LayoutParams ruleParams = (LinearLayout.LayoutParams) positionRule.getLayoutParams();
                edges(positionRule, ruleParams.topMargin, dividerBottom(positionSet));
            }
            if (positionNote != null) showNote(positionNote, positionSet ? WindowPositionRules.note(draft.position()) : null);
            if (positionWarning != null)
                showNote(positionWarning, positionSet ? WindowPositionRules.warning(draft.position()) : null);
            boolean toolkitNote = getPackageName().equals(pkg);  // "Applies to Toolkit's main window..." ends it
            boolean positionNoted = positionNote != null && positionNote.getVisibility() == View.VISIBLE;
            // Each set action's latest result, tucked under its rows.
            boolean layoutShown = showResult(layoutResult, AutomationResults.LAYOUT, layoutSet,
                    draft.layout(mode) == saved.layout(mode), toolkitNote ? 0 : resultTuck(conditioned));
            boolean positionShown = positionResult != null && showResult(positionResult, AutomationResults.POSITION,
                    positionSet, draft.position() == saved.position(), positionNoted ? 0 : resultTuck(true));
            boolean noteLast = hasPosition ? positionNoted || positionShown : toolkitNote || layoutShown;
            boolean raisedLast = hasPosition ? positionSet && !noteLast : conditioned && !noteLast;
            edges(block, 0, blockBottom(raisedLast, noteLast));
            block.setVisibility(showLayout || hasPosition ? View.VISIBLE : View.GONE);
            sentence.requestLayout();
        });
        if (showLayout) groupNote(block, mode == PerAppAutomationSettings.MULTI ? AutomationGroups.LAYOUT_MULTI
                : AutomationGroups.LAYOUT);
        if (hasPosition) groupNote(block, AutomationGroups.POSITION);
        restoreWait(positionWait);
        return block;
    }

    /**
     * "In 3D display mode" above "Set AI 3D to [action]": AI 3D works in either window mode whenever 3D
     * display mode is on. Each tab has its own; the Multi-window tab's On says it makes the window full
     * screen (Single-window's already is).
     */
    private View ai3dRows(LinearLayout parent, View divider) {
        int mode = editMode;
        LinearLayout block = sentenceBlock(parent, "AI 3D");
        // "In 3D display mode · wait [0 s]": AI 3D's own wait on its condition line.
        PhraseRow conditionPhrase = new PhraseRow(this);
        conditionPhrase.setTag("automation-ai3d-condition");
        block.addView(conditionPhrase, new LinearLayout.LayoutParams(-2, -2));
        TextView condition = phraseLabel(AI3D_CONDITION, EDITOR_WINDOW_OFFSET);
        condition.setTextColor(PodUi.SECONDARY);
        phrase(condition, conditionPhrase);
        WaitControl ai3dWait = conditionWait(conditionPhrase, AI3D_WAIT_LABEL, "automation-wait-ai3d",
                draft.waitAi3d(mode), CHIP_AI3D, BUILT_IN_AI3D, seconds -> draft = draft.withWaitAi3d(mode, seconds));
        addWaitEditor(block, ai3dWait, 0);
        PhraseRow sentence = new PhraseRow(this);
        block.addView(sentence, new LinearLayout.LayoutParams(-2, -2));
        TextView actionLabel = phraseLabel("", -EDITOR_WINDOW_OFFSET);
        LinearLayout actionPhrase = phrase(actionLabel, sentence);
        PodUi.Selector actionValue = inlineOption(actionPhrase, "AI 3D", AI3D_ACTIONS, indexOf(AI3D, draft.ai3d(mode)),
                -EDITOR_WINDOW_OFFSET, index -> {
                    draft = draft.withAi3d(mode, AI3D[index]);
                    syncRows();
                    draftChanged();
                });
        actionValue.setTag("automation-ai3d-action");
        TextView requirement = PodUi.readingText(this, AI3D_NOTE, 13, PodUi.SECONDARY);
        requirement.setTag("automation-ai3d-requirement");
        requirement.setPaddingRelative(dp(EDITOR_ACTION_INDENT), 0, 0, dp(4));
        LinearLayout.LayoutParams requirementParams = new LinearLayout.LayoutParams(-1, -2);
        // Bring the note up into the unused space below the raised inline text.
        requirementParams.topMargin = -dp(18);
        block.addView(requirement, requirementParams);
        TextView aiResult = resultLine(block, AutomationResults.AI3D);
        rowSync.add(() -> {
            boolean unchanged = draft.ai3d(mode) == Ai3dRules.UNCHANGED;
            actionLabel.setText(unchanged ? AI3D_UNSET : emphasize("Set AI 3D to", "AI 3D"));
            actionLabel.setTextColor(unchanged ? PodUi.SECONDARY : PodUi.TEXT);
            rowOffset(actionLabel, actionValue, unchanged ? 0 : -EDITOR_WINDOW_OFFSET);
            actionPhrase.setPaddingRelative(unchanged ? 0 : dp(EDITOR_ACTION_INDENT), 0, 0, 0);
            conditionPhrase.setVisibility(unchanged ? View.GONE : View.VISIBLE);
            if (unchanged) ai3dWait.dismiss();
            // AI 3D makes the window full screen in Multi-window; Single-window is already full screen.
            boolean note = draft.ai3d(mode) == Ai3dRules.ENABLE && mode == PerAppAutomationSettings.MULTI;
            boolean enabled = draft.ai3d(mode) == Ai3dRules.ENABLE;
            requirement.setText(depthHelp(note));
            requirement.setVisibility(enabled ? View.VISIBLE : View.GONE);
            LinearLayout.LayoutParams dividerParams = (LinearLayout.LayoutParams) divider.getLayoutParams();
            edges(divider, dividerParams.topMargin, dividerBottom(!unchanged));
            boolean aiShown = showResult(aiResult, AutomationResults.AI3D, !unchanged,
                    draft.ai3d(mode) == saved.ai3d(mode), enabled ? 0 : resultTuck(!unchanged));
            edges(block, 0, blockBottom(!unchanged && !aiShown, enabled || aiShown));
            sentence.requestLayout();
        });
        groupNote(block, mode == PerAppAutomationSettings.MULTI ? AutomationGroups.AI3D_MULTI : AutomationGroups.AI3D);
        restoreWait(ai3dWait);
        return block;
    }

    /**
     * "While focused" above "Set gesture mode to [mode]", like the other actions. The previous mode
     * comes back when the app loses focus, and a mode chosen by hand takes priority.
     */
    private View gestureRows(LinearLayout parent, View divider) {
        int mode = editMode;  // Single-window while focused, Multi-window while fullscreen
        boolean multi = mode == PerAppAutomationSettings.MULTI;
        LinearLayout block = sentenceBlock(parent, "Gesture mode");
        // "While focused · wait [Default]": gesture mode's own wait sits on its condition line.
        PhraseRow conditionRow = new PhraseRow(this);
        block.addView(conditionRow, new LinearLayout.LayoutParams(-2, -2));
        TextView condition = phraseLabel(multi ? GESTURE_CONDITION_MULTI : GESTURE_CONDITION, EDITOR_WINDOW_OFFSET);
        condition.setTextColor(PodUi.SECONDARY);
        condition.setTag("automation-gesture-condition");
        phrase(condition, conditionRow);
        WaitControl gestureWait = conditionWait(conditionRow, GESTURE_WAIT_LABEL, "automation-wait-gesture",
                draft.waitGesture(mode), CHIP_GESTURE, multi ? BUILT_IN_GESTURE_MULTI : BUILT_IN_GESTURE,
                seconds -> draft = draft.withWaitGesture(mode, seconds));
        addWaitEditor(block, gestureWait, 0);
        PhraseRow sentence = new PhraseRow(this);
        block.addView(sentence, new LinearLayout.LayoutParams(-2, -2));
        TextView actionLabel = phraseLabel("", -EDITOR_WINDOW_OFFSET);
        LinearLayout actionPhrase = phrase(actionLabel, sentence);
        // The modes in your Custom gestures order; hidden ones greyed.
        PodUi.Selector value = gestureOption(actionPhrase, draft.gesture(mode), -EDITOR_WINDOW_OFFSET, code -> {
            draft = draft.withGesture(mode, code);
            syncRows();
            draftChanged();
        });
        value.setTag("automation-gesture-value");
        // "When you leave the app [Go back to the earlier mode]" under the mode, for this window mode.
        int leaveIndex = multi ? 1 : 0;
        PhraseRow leaveRow = new PhraseRow(this);
        leaveRow.setTag("automation-gesture-leave-row");
        LinearLayout.LayoutParams leaveRowParams = new LinearLayout.LayoutParams(-2, -2);
        leaveRowParams.topMargin = -dp(LEAVE_ROW_TUCK);
        block.addView(leaveRow, leaveRowParams);
        TextView leaveLabel = phraseLabel(GestureLeave.CONDITION, -EDITOR_WINDOW_OFFSET);
        leaveLabel.setTextColor(PodUi.SECONDARY);
        LinearLayout leavePhrase = phrase(leaveLabel, leaveRow);
        leavePhrase.setPaddingRelative(dp(EDITOR_ACTION_INDENT), 0, 0, 0);
        PodUi.Selector leave = inlineOption(leavePhrase, GestureLeave.CONDITION, GestureLeave.LABELS,
                leaveDraft[leaveIndex], -EDITOR_WINDOW_OFFSET, index -> {
                    leaveDraft = leaveDraft.clone();
                    leaveDraft[leaveIndex] = index;
                    syncRows();
                    draftChanged();
                });
        leave.setTag("automation-gesture-leave");
        leave.setOptionHints(GestureLeave.HINTS);
        TextView note = PodUi.readingText(this, multi ? GESTURE_NOTE_MULTI : GESTURE_NOTE, 13, PodUi.SECONDARY);
        note.setTag("automation-gesture-note");
        note.setPaddingRelative(dp(EDITOR_ACTION_INDENT), 0, 0, dp(4));
        LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(-1, -2);
        noteParams.topMargin = -dp(18);
        block.addView(note, noteParams);
        // In Multi-window the mode only switches while the app is fullscreen; say so when nothing here
        // makes it fullscreen, with a one-tap fix.
        TextView fullscreen = multi && openRowsShown ? fullscreenLine(block) : null;
        View[] switchLine = switchShortcutRows(block, mode);
        TextView result = resultLine(block, AutomationResults.GESTURE);
        rowSync.add(() -> {
            boolean set = draft.gesture(mode) != PerAppAutomationSettings.UNCHANGED;
            conditionRow.setVisibility(set ? View.VISIBLE : View.GONE);
            if (!set) gestureWait.dismiss();
            actionLabel.setText(set ? emphasize("Set gesture mode to", "gesture mode") : GESTURE_UNSET);
            actionLabel.setTextColor(set ? PodUi.TEXT : PodUi.SECONDARY);
            rowOffset(actionLabel, value, set ? -EDITOR_WINDOW_OFFSET : 0);
            actionPhrase.setPaddingRelative(set ? dp(EDITOR_ACTION_INDENT) : 0, 0, 0, 0);
            leaveRow.setVisibility(set ? View.VISIBLE : View.GONE);
            if (leave.selectedIndex() != leaveDraft[leaveIndex]) leave.setSelectedIndex(leaveDraft[leaveIndex]);
            note.setVisibility(set ? View.VISIBLE : View.GONE);
            if (fullscreen != null) fullscreen.setVisibility(set && !opensFullscreen() ? View.VISIBLE : View.GONE);
            for (View line : switchLine) line.setVisibility(set ? View.VISIBLE : View.GONE);
            LinearLayout.LayoutParams dividerParams = (LinearLayout.LayoutParams) divider.getLayoutParams();
            edges(divider, dividerParams.topMargin, dividerBottom(set));
            boolean shown = showResult(result, AutomationResults.GESTURE, set,
                    draft.gesture(mode) == saved.gesture(mode), 0);
            edges(block, 0, blockBottom(false, set || shown));
            sentence.requestLayout();
        });
        restoreWait(gestureWait);
        groupNote(block, multi ? AutomationGroups.GESTURE_MULTI : AutomationGroups.GESTURE);
        return block;
    }

    /**
     * "· wait [Default]" after a condition: the wait before that action, raised like the condition.
     */
    private WaitControl conditionWait(LinearLayout row, String name, String tag, int seconds, String builtInChip,
            String builtIn, java.util.function.IntConsumer onWait) {
        TextView label = phraseLabel(CONDITION_WAIT, EDITOR_WINDOW_OFFSET);
        label.setTextColor(PodUi.SECONDARY);
        LinearLayout phrase = phrase(label, row);
        phrase.setPaddingRelative(Math.round(label.getPaint().measureText(" ")), 0, 0, 0);
        WaitControl control = waitChip(phrase, name, tag, seconds, builtInChip, builtIn, (value, closed) -> {
            onWait.accept(value);
            syncRows();
            draftChanged();
        });
        control.setVerticalOffset(EDITOR_WINDOW_OFFSET);
        return control;
    }

    /** A wait's time chip in {@code row}; addWaitEditor puts its editor under the row. */
    private WaitControl waitChip(LinearLayout row, String name, String tag, int seconds, String builtInChip,
            String builtIn, WaitControl.Listener listener) {
        WaitControl control = new WaitControl(this, name, seconds, builtInChip, builtIn, listener, (changed, isOpen) -> {
            if (isOpen) {
                // One editor at a time; one left from before a rebuild is already off the screen.
                if (openWait != null && openWait != changed && openWait.chip.isAttachedToWindow()) openWait.dismiss();
                openWait = changed;
                openWaitTag = tag;
            } else if (openWait == changed) {
                openWait = null;
                openWaitTag = null;
            }
            syncRows();
        });
        control.setTags(tag);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.setMarginStart(dp(8));  // air after "wait"
        row.addView(control.chip, params);
        return control;
    }

    private void addWaitEditor(LinearLayout block, WaitControl control, int indentDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMarginStart(dp(indentDp));
        params.topMargin = dp(2);
        params.bottomMargin = dp(6);
        block.addView(control.editor, params);
    }

    /** Opens the wait editor again when it was open before the editor was rebuilt. */
    private void restoreWait(WaitControl control) {
        if (control != null && control.chip.getTag() != null && control.chip.getTag().equals(openWaitTag)
                && !control.isOpen()) control.setOpen(true);
    }

    /**
     * "In Multi-window · When it opens" above "Then [Recenter view]". Runs once when a new window of
     * the app opens (not when you come back to it), after its window position.
     */
    private View openRows(LinearLayout parent, View divider) {
        LinearLayout block = sentenceBlock(parent, "Open actions");
        // The actions' own wait on the condition line.
        PhraseRow conditionRow = new PhraseRow(this);
        block.addView(conditionRow, new LinearLayout.LayoutParams(-2, -2));
        TextView condition = phraseLabel(OPEN_CONDITION, EDITOR_WINDOW_OFFSET);
        condition.setTextColor(PodUi.SECONDARY);
        condition.setTag("automation-open-condition");
        phrase(condition, conditionRow);
        WaitControl openWait = conditionWait(conditionRow, OPEN_WAIT_LABEL, "automation-wait-open",
                draft.waitOpen(), CHIP_OPEN, BUILT_IN_OPEN, seconds -> draft = draft.withWaitOpen(seconds));
        addWaitEditor(block, openWait, 0);
        PhraseRow sentence = new PhraseRow(this);
        block.addView(sentence, new LinearLayout.LayoutParams(-2, -2));
        TextView actionLabel = phraseLabel("", -EDITOR_WINDOW_OFFSET);
        LinearLayout actionPhrase = phrase(actionLabel, sentence);
        // One choice each; a saved "Fullscreen and recenter" became fullscreen.
        PodUi.Selector value = inlineOption(actionPhrase, "When it opens", OPEN_LABELS,
                Math.max(0, Math.min(OPEN_LABELS.length - 1, PerAppAutomationSettings.openAction(draft.open()))),
                -EDITOR_WINDOW_OFFSET, index -> {
                    draft = draft.withOpen(index);
                    syncRows();
                    draftChanged();
                });
        value.setTag("automation-open-value");
        // Recenter view says what it does, in the menu and under the row once picked.
        value.setOptionHints(null, WindowPositionRules.HINT_RECENTER_VIEW, null);
        TextView recenterNote = PodUi.readingText(this, WindowPositionRules.HINT_RECENTER_VIEW, 13, PodUi.SECONDARY);
        recenterNote.setTag("automation-open-recenter-note");
        recenterNote.setPaddingRelative(dp(EDITOR_ACTION_INDENT), 0, 0, dp(2));
        LinearLayout.LayoutParams recenterParams = new LinearLayout.LayoutParams(-1, -2);
        recenterParams.topMargin = -dp(18);
        block.addView(recenterNote, recenterParams);
        TextView note = PodUi.readingText(this, OPEN_NOTE, 13, PodUi.SECONDARY);
        note.setTag("automation-open-note");
        note.setPaddingRelative(dp(EDITOR_ACTION_INDENT), 0, 0, dp(4));
        LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(-1, -2);
        noteParams.topMargin = -dp(18);
        block.addView(note, noteParams);
        TextView fullscreenResult = resultLine(block, AutomationResults.FULLSCREEN);
        TextView recenterResult = resultLine(block, AutomationResults.RECENTER);
        rowSync.add(() -> {
            boolean set = draft.open() != 0;
            conditionRow.setVisibility(set ? View.VISIBLE : View.GONE);
            if (!set) openWait.dismiss();
            actionLabel.setText(set ? "Then" : OPEN_UNSET);
            actionLabel.setTextColor(set ? PodUi.TEXT : PodUi.SECONDARY);
            rowOffset(actionLabel, value, set ? -EDITOR_WINDOW_OFFSET : 0);
            actionPhrase.setPaddingRelative(set ? dp(EDITOR_ACTION_INDENT) : 0, 0, 0, 0);
            note.setVisibility(set ? View.VISIBLE : View.GONE);
            boolean recenterPicked = (draft.open() & PerAppAutomationSettings.OPEN_RECENTER) != 0;
            recenterNote.setVisibility(recenterPicked ? View.VISIBLE : View.GONE);
            int noteTop = recenterPicked ? 0 : -dp(18);  // the first grey line tucks up under the raised row
            if (noteParams.topMargin != noteTop) { noteParams.topMargin = noteTop; note.setLayoutParams(noteParams); }
            LinearLayout.LayoutParams dividerParams = (LinearLayout.LayoutParams) divider.getLayoutParams();
            edges(divider, dividerParams.topMargin, dividerBottom(set));
            boolean asSaved = draft.open() == saved.open();
            boolean full = showResult(fullscreenResult, AutomationResults.FULLSCREEN,
                    (draft.open() & PerAppAutomationSettings.OPEN_FULLSCREEN) != 0, asSaved, 0);
            boolean center = showResult(recenterResult, AutomationResults.RECENTER,
                    (draft.open() & PerAppAutomationSettings.OPEN_RECENTER) != 0, asSaved, 0);
            edges(block, 0, blockBottom(false, set || full || center));
            sentence.requestLayout();
        });
        restoreWait(openWait);
        groupNote(block, AutomationGroups.OPEN);
        return block;
    }

    /**
     * "Open companion apps [A, B +N more]" on the Multi-window tab, under When it opens: one regular row that reuses
     * the Open apps selector (its list, menus and icons). Choices go into the draft; Save keeps them.
     */
    private View companionRows(LinearLayout parent) {
        LinearLayout block = sentenceBlock(parent, "Companion apps");
        List<String> apps = draft.companions();
        boolean set = !apps.isEmpty();
        PhraseRow row = new PhraseRow(this);
        block.addView(row, new LinearLayout.LayoutParams(-2, -2));
        TextView label = phraseLabel("", 0);
        label.setText(set ? emphasize(COMPANION_LABEL, "companion apps") : COMPANION_LABEL);
        label.setTextColor(set ? PodUi.TEXT : PodUi.SECONDARY);
        LinearLayout phrase = phrase(label, row);
        PodUi.Selector selector = appsSelector(phrase, label, row, apps, COMPANION_LABEL, this::showCompanionApps);
        selector.setTag(COMPANION_TAG);
        if (set) bindAppIcon(selector, targetPackage(apps.get(0)));
        TextView result = resultLine(block, AutomationResults.COMPANIONS);
        rowSync.add(() -> {
            boolean shown = showResult(result, AutomationResults.COMPANIONS, !draft.companions().isEmpty(),
                    draft.companions().equals(saved.companions()), resultTuck(false));
            edges(block, 0, blockBottom(false, shown));
        });
        return block;
    }

    // ---- When the app closes (per app and window mode) ----

    static final String[] TRIGGER_TABS = {"Opens", "Closes"};
    static final String WINDOW_MODE_LABEL = "Window mode", WHEN_THE_APP_LABEL = "When the app";
    /** Below this card width the two tab groups stack. */
    private static final int TAB_PAIR_STACK_DP = 560;
    static final String CLOSES_TAG = "automation-close-apps";
    static final String CLOSES_LABEL = "Open an app or run a shortcut";
    /** The Closes tab's first line: the title already says when it runs, so just the wait. */
    static final String CLOSES_WAIT = "Wait";
    static final String CHIP_CLOSES = "3 s";
    static final String BUILT_IN_CLOSES = "Counts from when its last window closes. Shortest: about 3 seconds, while "
            + "the display stays connected.";
    static final String CLOSES_NOTE = "Runs once its last window closes while the display stays connected. It stops "
            + "if the app or another app opens first, the display disconnects or the window mode changes. Apps open in "
            + "order in 2D Multi-window, otherwise only the first.";
    static final String GROUP_CLOSES_NOTE = "Runs once the last open app of this group closes while the display stays "
            + "connected, unless that app has its own close actions for this window mode. It stops if one of its apps "
            + "or another app opens first, the display disconnects or the window mode changes. Apps open in order in 2D "
            + "Multi-window, otherwise only the first.";
    static final String CLOSE_COMPANIONS_LABEL = "Close the companion apps it opened";
    static final String CLOSE_COMPANIONS_NONE = "No companion apps are set on the Opens tab yet.";
    static final String CLOSES_TRIGGER = "Closing it runs this automation";
    static final String CLOSES_RUN_NOTE = "Close actions run when the app's last window closes";
    /** The Opens | Closes tabs (an app's own automation only) and which one is shown. */
    private WidgetVisibilityFilter triggerTabs;
    private boolean editClosing;
    /** The open Open apps list edits the app's close actions (with companionOwner as that app) for this mode. */
    private boolean closesList;
    private int closesDialogMode = PerAppAutomationSettings.SINGLE;
    static final String CLOSES_LIST_NOTE = "Apps open in order in 2D Multi-window, otherwise only the first. Apps "
            + "already open are skipped.";

    /** An app's own automation for an app with its own window, or an app group's (its last app closing). */
    private boolean closesEditable() {
        if (connectSelected) return false;
        if (editingGroup != null) return true;
        return selectedPackage != null && AppCloseAutomations.subject(selectedPackage);
    }

    /** The second tab group beside the window mode, by editor. */
    enum TriggerTabs {
        APP(WHEN_THE_APP_LABEL, TRIGGER_TABS, new String[]{"automation-edit-opens", "automation-edit-closes"},
                new String[]{"When the app opens", "When the app closes"}),
        GROUP("When an app", TRIGGER_TABS, new String[]{"automation-edit-opens", "automation-edit-closes"},
                new String[]{"When an app of the group opens", "When the group's last open app closes"}),
        DISPLAY("When the display", new String[]{"Connects", "Disconnects"},
                new String[]{"automation-edit-connects", "automation-edit-disconnects"},
                new String[]{"When the external display connects", "When the external display disconnects"}),
        MODE3D("When 3D display mode", new String[]{"Starts", "Ends"},
                new String[]{"automation-edit-starts", "automation-edit-ends"},
                new String[]{"When 3D display mode starts", "When 3D display mode ends"});

        final String label;
        final String[] labels, tags, descriptions;

        TriggerTabs(String label, String[] labels, String[] tags, String[] descriptions) {
            this.label = label;
            this.labels = labels;
            this.tags = tags;
            this.descriptions = descriptions;
        }
    }

    private TriggerTabs triggerTabsKind() {
        if (connectSelected) return editingTrigger == ConnectAutomation.Trigger.CONNECT ? TriggerTabs.DISPLAY
                : TriggerTabs.MODE3D;
        if (!closesEditable()) return null;
        return editingGroup != null ? TriggerTabs.GROUP : TriggerTabs.APP;
    }

    /** The shown tab of {@link #triggerTabsKind}: 0 Opens, Connects or Starts; 1 Closes, Disconnects or Ends. */
    private int triggerTabIndex() {
        if (connectSelected) return editingTrigger == ConnectAutomation.Trigger.MODE3D_END || disconnectTab ? 1 : 0;
        return editClosing ? 1 : 0;
    }

    /** A tab group under its small label ("Window mode"). */
    private LinearLayout tabGroup(String label, View tabs, String tag) {
        LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.VERTICAL);
        TextView title = PodUi.readingText(this, label, 11, PodUi.SECONDARY);
        title.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        title.setLetterSpacing(0.02f);
        title.setGravity(Gravity.CENTER);
        title.setTag(tag);
        title.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);  // Each tab says it
        title.setPadding(0, 0, 0, dp(4));
        group.addView(title, new LinearLayout.LayoutParams(-1, -2));
        group.addView(tabs, new LinearLayout.LayoutParams(-1, -2));
        return group;
    }

    /** Two tab groups side by side, stacked when the card is too narrow for both. */
    static final class TabPair extends LinearLayout {
        private int stackBelow, gap;
        private final java.util.List<Float> weights = new java.util.ArrayList<>();

        TabPair(Context context) {
            super(context);
            setOrientation(HORIZONTAL);
        }

        /** Stacks below {@code stackBelow} pixels wide, with {@code gap} pixels between the groups. */
        TabPair spacing(int stackBelow, int gap) {
            this.stackBelow = stackBelow;
            this.gap = gap;
            return this;
        }

        void addGroup(View group, float weight) {
            weights.add(weight);
            addView(group, new LayoutParams(0, -2, weight));
            arrange(getOrientation());
        }

        private void arrange(int orientation) {
            setOrientation(orientation);
            for (int i = 0; i < getChildCount(); i++) {
                LayoutParams params = (LayoutParams) getChildAt(i).getLayoutParams();
                boolean row = orientation == HORIZONTAL;
                params.width = row ? 0 : -1;
                params.weight = row ? weights.get(i) : 0f;
                params.setMarginStart(row && i > 0 ? gap : 0);
                params.topMargin = !row && i > 0 ? gap : 0;
                getChildAt(i).setLayoutParams(params);
            }
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int wanted = MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED
                    && MeasureSpec.getSize(widthSpec) < stackBelow ? VERTICAL : HORIZONTAL;
            if (wanted != getOrientation()) arrange(wanted);
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    /** Close actions without their fan mode (a Pod without a fan has no fan row to show it). */
    static AppCloseAutomations.Closes withoutCloseFan(AppCloseAutomations.Closes closes) {
        int multi = PerAppAutomationSettings.MULTI;
        return closes.with(multi, closes.rule(multi).withFan(PerAppAutomationSettings.UNCHANGED));
    }

    /** A wait between this window mode's close actions (only where an action follows it). */
    private static boolean closeStepWaits(PerAppAutomationSettings.Rule rule, int mode) {
        ConnectAutomation.Rule close = rule.closes().rule(mode);
        return close.gapAfterDesktop() && close.waitAfterDesktop() != AutomationWait.NONE
                || close.gapAfterApp() && close.waitAfterApp() != AutomationWait.NONE
                || close.gapAfterRecenter() && close.waitAfterRecenter() != AutomationWait.NONE
                || close.gapAfterShow() && close.waitAfterShow() != AutomationWait.NONE;
    }

    /** Each tab's second line: "Not set", "1 action" or "3 actions", or amber "Not saved". */
    private void refreshEditorTabs() {
        if (triggerTabs != null && editorTabs != null && connectSelected) {
            refreshTriggerEditorTabs();
            return;
        }
        if (triggerTabs == null || editorTabs == null || !closesEditable()) return;
        // Counts leave out a fan mode the Pod has no fan row for.
        PerAppAutomationSettings.Rule shown = hasFan ? draft : draft.withFan(PerAppAutomationSettings.UNCHANGED)
                .withCloses(withoutCloseFan(draft.closes()));
        String pkg = editingGroup == null ? selectedPackage : null;
        for (int i = 0; i < 2; i++) {
            int mode = i == 1 ? PerAppAutomationSettings.MULTI : PerAppAutomationSettings.SINGLE;
            String open = pkg == null ? "" : IrSteps.open(pkg, mode), close = pkg == null ? "" : IrSteps.close(pkg, mode);
            tabDetail(editorTabs, i, opensCount(shown, mode) + closesCount(shown, mode) + (irSet(open) ? 1 : 0)
                            + (irSet(close) ? 1 : 0),
                    !opensKey(draft, mode).equals(opensKey(saved, mode)) || !closesKey(draft, mode).equals(closesKey(saved, mode))
                            || irDirty(open) || irDirty(close));
        }
        String open = pkg == null ? "" : IrSteps.open(pkg, editMode), close = pkg == null ? "" : IrSteps.close(pkg, editMode);
        tabDetail(triggerTabs, 0, opensCount(shown, editMode) + (irSet(open) ? 1 : 0),
                !opensKey(draft, editMode).equals(opensKey(saved, editMode)) || irDirty(open));
        tabDetail(triggerTabs, 1, closesCount(shown, editMode) + (irSet(close) ? 1 : 0),
                !closesKey(draft, editMode).equals(closesKey(saved, editMode)) || irDirty(close));
    }

    /**
     * The display and 3D editors' tab lines: each window mode's actions on the open tab, and each trigger tab's
     * actions in the open window mode (Disconnects has no window mode).
     */
    private void refreshTriggerEditorTabs() {
        TriggerTabs kind = triggerTabsKind();
        if (kind == null) return;
        for (int i = 0; i < 2; i++) {
            int mode = i == 1 ? PerAppAutomationSettings.MULTI : PerAppAutomationSettings.SINGLE;
            String ir = IrSteps.display(editingTrigger, mode);
            tabDetail(editorTabs, i, connectCount(connectDraft.in(mode), hasFan) + (irSet(ir) ? 1 : 0),
                    !connectDraft.in(mode).equals(connectRule.in(mode)) || irDirty(ir));
        }
        String thisIr = IrSteps.display(editingTrigger, editMode);
        boolean thisDirty = !connectDraft.in(editMode).equals(connectRule.in(editMode)) || irDirty(thisIr);
        int thisCount = connectCount(connectDraft.in(editMode), hasFan) + (irSet(thisIr) ? 1 : 0);
        if (kind == TriggerTabs.DISPLAY) {
            tabDetail(triggerTabs, 0, thisCount, thisDirty);
            tabDetail(triggerTabs, 1, disconnectCount(disconnectDraft) + (irSet(IrSteps.disconnect()) ? 1 : 0),
                    !disconnectDraft.withoutUnusedWaits().equals(disconnectSaved.withoutUnusedWaits())
                            || irDirty(IrSteps.disconnect()));
            return;
        }
        TriggerTabState other = otherTriggerTab;
        String otherIr = other == null ? "" : IrSteps.display(other.trigger(), editMode);
        int otherCount = other == null ? 0 : connectCount(other.draft().in(editMode), hasFan) + (irSet(otherIr) ? 1 : 0);
        boolean otherDirty = other != null && (!other.draft().in(editMode).equals(other.saved().in(editMode))
                || irDirty(otherIr));
        boolean startShown = editingTrigger == ConnectAutomation.Trigger.MODE3D_START;
        tabDetail(triggerTabs, 0, startShown ? thisCount : otherCount, startShown ? thisDirty : otherDirty);
        tabDetail(triggerTabs, 1, startShown ? otherCount : thisCount, startShown ? otherDirty : thisDirty);
    }

    /** A display or 3D tab's actions in one window mode (each app or shortcut counts; fan mode only with a fan). */
    static int connectCount(ConnectAutomation.Rule rule, boolean fan) {
        int count = rule.apps().size();
        if (rule.desktopFirst()) count++;
        if (rule.recenter()) count++;
        if (rule.open() != ConnectAutomation.NOTHING) count++;
        if (rule.gestureSet()) count++;
        if (fan && rule.fanSet()) count++;
        if (rule.enableAi3d()) count++;
        return count;
    }

    /** The Disconnects tab's actions: closing the glasses' apps, and a Show on the Pod other than the default. */
    static int disconnectCount(DisconnectAutomation.Rule rule) {
        return (rule.closeApps() ? 1 : 0) + (rule.show() != DisconnectAutomation.SHOW_PREFERRED ? 1 : 0);
    }

    private static void tabDetail(WidgetVisibilityFilter tabs, int index, int count, boolean dirty) {
        tabs.setDetail(index, tabLine(count, dirty), dirty ? PodUi.WARNING : PodUi.SECONDARY);
    }

    static String tabLine(int count, boolean dirty) {
        return dirty ? "Not saved" : count == 0 ? "Not set" : count == 1 ? "1 action" : count + " actions";
    }

    /** The actions set for when the app opens in {@code mode} (fan mode counts in both). */
    static int opensCount(PerAppAutomationSettings.Rule rule, int mode) {
        int count = 0;
        if (rule.layout(mode) != AppPreferences.WindowLayout.DEFAULT) count++;
        if (rule.ai3d(mode) != Ai3dRules.UNCHANGED) count++;
        if (rule.gesture(mode) != PerAppAutomationSettings.UNCHANGED) count++;
        if (rule.fan() != PerAppAutomationSettings.UNCHANGED) count++;
        if (mode == PerAppAutomationSettings.MULTI) {
            if (rule.position() != WindowPositionRules.DEFAULT) count++;
            if (rule.open() != 0) count++;
            if (!rule.companions().isEmpty()) count++;
        }
        return count;
    }

    /** The close actions set in {@code mode}: each app or shortcut counts (fan mode counts in both). */
    static int closesCount(PerAppAutomationSettings.Rule rule, int mode) {
        AppCloseAutomations.Closes closes = rule.closes();
        ConnectAutomation.Rule close = closes.rule(mode);
        int count = close.apps().size();
        if (closes.companions(mode)) count++;
        if (close.desktopFirst()) count++;
        if (close.recenter()) count++;
        if (close.open() != ConnectAutomation.NOTHING) count++;
        if (close.gestureSet()) count++;
        if (close.fanSet()) count++;
        return count;
    }

    private static List<Object> opensKey(PerAppAutomationSettings.Rule rule, int mode) {
        PerAppAutomationSettings.Rule r = rule.withoutUnusedWaits();
        boolean multi = mode == PerAppAutomationSettings.MULTI;
        return List.of(r.layout(mode), r.ai3d(mode), r.gesture(mode), r.waitGesture(mode), r.waitAi3d(mode), r.fan(),
                multi ? List.of(r.position(), r.open(), r.waitOpen(), r.waitPosition(), r.companions()) : List.of());
    }

    private static List<Object> closesKey(PerAppAutomationSettings.Rule rule, int mode) {
        AppCloseAutomations.Closes closes = rule.closes().withoutUnusedWaits();
        return List.of(closes.rule(mode), closes.companions(mode));
    }

    /** The open app's or group's close list for this window mode: the same list and menus, over the draft's close actions. */
    private void showClosesApps() {
        String owner = closeOwner();
        if (!closesListEditable(owner, editMode, companionEpoch)) return;
        showAppsList(owner, true);
    }

    /** Whether {@code owner}'s close list may still be changed: same app or group, editor, window mode and Closes tab. */
    private boolean closesListEditable(String owner, int mode, int epoch) {
        return !saving && owner != null && owner.equals(closeOwner()) && closesEditable() && editClosing
                && editMode == mode && epoch == companionEpoch;
    }

    /** Whose close actions the Closes tab edits: the app, or the group (its close key). */
    private String closeOwner() {
        return editingGroup != null ? AutomationGroups.closeKey(editingGroup) : selectedPackage;
    }

    /** An empty result line for {@code action}; showResult fills it. */
    private TextView resultLine(LinearLayout block, int action) {
        TextView line = PodUi.readingText(this, "", 12, PodUi.SECONDARY);
        line.setTag("automation-result-" + action);
        line.setPaddingRelative(dp(EDITOR_ACTION_INDENT), 0, 0, dp(2));
        line.setVisibility(View.GONE);
        block.addView(line, new LinearLayout.LayoutParams(-1, -2));
        return line;
    }

    /** A grey line saying what the picked choice does, under its row; hidden until {@link #showNote}. */
    private TextView editorNote(LinearLayout block, String tag) {
        TextView note = PodUi.readingText(this, "", 13, PodUi.SECONDARY);
        note.setTag(tag);
        note.setPaddingRelative(0, 0, 0, dp(4));
        note.setVisibility(View.GONE);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = -dp(6);  // up into the space below the inline value
        block.addView(note, params);
        return note;
    }

    private static void showNote(TextView note, String text) {
        boolean shown = text != null && !text.isEmpty();
        if (shown) note.setText(text);  // ReadingText skips text it already has
        note.setVisibility(shown ? View.VISIBLE : View.GONE);
    }

    /** How far a result line moves up into the space below a raised action row (less below a muted row). */
    private int resultTuck(boolean raised) {
        return raised ? -dp(16) : -dp(8);
    }

    /**
     * Shows the action's latest result while it is set and still as saved (an edited value hasn't run yet);
     * amber when skipped or not confirmed. Returns whether it is shown.
     */
    private boolean showResult(TextView line, int action, boolean set, boolean asSaved, int topMargin) {
        AutomationResults.Result[] mine = selectedPackage == null ? null : results.get(selectedPackage);
        AutomationResults.Result result = mine == null || action >= mine.length ? null : mine[action];
        boolean shown = set && asSaved && result != null;
        line.setVisibility(shown ? View.VISIBLE : View.GONE);
        if (!shown) return false;
        line.setText(AutomationResults.line(result, System.currentTimeMillis(), java.util.Locale.getDefault()));
        line.setTextColor(result.issue() ? PodUi.WARNING : PodUi.SECONDARY);
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) line.getLayoutParams();
        if (params.topMargin != topMargin) {
            params.topMargin = topMargin;
            line.setLayoutParams(params);
        }
        return true;
    }

    private LinearLayout sentenceBlock(LinearLayout parent, String label) {
        LinearLayout block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);
        block.setTag("automation-rule-" + label);
        block.setPaddingRelative(dp(EDITOR_TEXT_INSET), 0, dp(EDITOR_TEXT_INSET), 0);
        parent.addView(block, new LinearLayout.LayoutParams(-1, -2));
        return block;
    }

    private TextView condition(LinearLayout parent, String text) {
        TextView condition = PodUi.readingText(this, text, 13, PodUi.SECONDARY);
        condition.setPadding(0, dp(2), 0, 0);
        parent.addView(condition);
        return condition;
    }

    private TextView phraseLabel(String text) {
        return phraseLabel(text, EDITOR_ACTION_OFFSET);
    }

    private TextView phraseLabel(String text, int verticalOffsetDp) {
        TextView label = PodUi.readingText(this, text, 14, PodUi.TEXT);
        label.setGravity(Gravity.CENTER_VERTICAL);
        label.setMinHeight(dp(48));
        label.setPadding(0, dp(Math.max(0, 2 * verticalOffsetDp)), 0,
                dp(Math.max(0, -2 * verticalOffsetDp)));
        return label;
    }

    /** A label followed by its inline values; always laid out together so a phrase is never split. */
    private LinearLayout phrase(TextView label, LinearLayout parent) {
        LinearLayout phrase = new PhraseRow(this);
        phrase.setGravity(Gravity.CENTER_VERTICAL);
        phrase.addView(label, new LinearLayout.LayoutParams(-2, -2));
        parent.addView(phrase, new LinearLayout.LayoutParams(-2, -2));
        return phrase;
    }

    /** Semibold on the key words only, keeping the established 14sp text. */
    private static CharSequence emphasize(String text, String key) {
        android.text.SpannableString styled = new android.text.SpannableString(text);
        int start = text.indexOf(key);
        if (start >= 0) {
            Object span = new android.text.style.TypefaceSpan(Typeface.create(Typeface.DEFAULT, 600, false));
            styled.setSpan(span, start, start + key.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return styled;
    }

    /** One line when every visible phrase fits and they may join; otherwise one complete phrase per line. */
    private static final class PhraseRow extends LinearLayout {
        boolean joinable = true;
        TextView wrappedLabel;

        PhraseRow(Context context) {
            super(context);
            setBaselineAligned(false);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int total = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                if (child.getVisibility() == GONE) continue;
                child.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED);
                total += child.getMeasuredWidth();
            }
            boolean oneLine = joinable && (MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED
                    || total <= MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight());
            setOrientation(oneLine ? HORIZONTAL : VERTICAL);
            if (wrappedLabel != null && getChildCount() == 2) {
                View wait = getChildAt(1);
                LayoutParams params = (LayoutParams)wait.getLayoutParams();
                params.setMarginStart(oneLine ? 0 : Math.max(0, wrappedLabel.getCompoundPaddingStart() - wait.getPaddingStart()));
                params.resolveLayoutDirection(getLayoutDirection());
            }
            super.onMeasure(widthSpec, heightSpec);
        }

        @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            super.onLayout(changed,left,top,right,bottom);
            if (wrappedLabel == null || getOrientation() != VERTICAL || getChildCount() != 2) return;
            LinearLayout waitPhrase = (LinearLayout)getChildAt(1);
            View caption = waitPhrase.getChildAt(0);
            boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            int textStart = rtl ? wrappedLabel.getRight() - wrappedLabel.getCompoundPaddingStart()
                    : wrappedLabel.getLeft() + wrappedLabel.getCompoundPaddingStart();
            int waitStart = waitPhrase.getLeft() + (rtl ? caption.getRight() : caption.getLeft());
            waitPhrase.offsetLeftAndRight(textStart - waitStart);
        }
    }

    private void addEditorAction(LinearLayout actions, Button button, int gravity) {
        button.setMinHeight(dp(48));
        FrameLayout slot = new FrameLayout(this);
        slot.addView(button, new FrameLayout.LayoutParams(-2, -2, gravity | Gravity.CENTER_VERTICAL));
        actions.addView(slot, new LinearLayout.LayoutParams(0, -2, 1f));
    }

    /** Raises a set action toward its condition, or centers a muted unset row, keeping 48 dp targets. */
    private void rowOffset(TextView label, PodUi.Selector value, int offsetDp) {
        label.setPadding(0, dp(Math.max(0, 2 * offsetDp)), 0, dp(Math.max(0, -2 * offsetDp)));
        if (value != null) value.useInlineValue(offsetDp);
    }

    private final class RuleLine extends LinearLayout {
        final LinearLayout phrase, conditionRow;
        final TextView label, heat;
        final PhraseRow sentence;
        final View help;

        /** "While on screen (i)" above "Set fan mode to [value]", then the outcome and heat notes. */
        RuleLine(String section) {
            super(PerAppAutomationsActivity.this);
            setOrientation(VERTICAL);
            setTag("automation-rule-Fan mode");
            setPaddingRelative(dp(EDITOR_TEXT_INSET), dp(2), dp(EDITOR_TEXT_INSET), dp(2));
            conditionRow = new LinearLayout(PerAppAutomationsActivity.this);
            conditionRow.setGravity(Gravity.CENTER_VERTICAL);
            conditionRow.setTag("automation-fan-condition");
            // Fan mode is one setting for both window modes.
            TextView condition = phraseLabel(FAN_CONDITION + " \u00b7 " + FAN_SHARED, EDITOR_WINDOW_OFFSET);
            condition.setTextColor(PodUi.SECONDARY);
            conditionRow.addView(condition, new LayoutParams(-2, -2));
            android.widget.ImageButton info = new android.widget.ImageButton(PerAppAutomationsActivity.this);
            info.setTag("automation-fan-help");
            info.setImageDrawable(new InfoGlyph(PerAppAutomationsActivity.this));
            info.setScaleType(android.widget.ImageView.ScaleType.CENTER);
            info.setBackground(null);
            info.setContentDescription("How fan mode is chosen");
            info.setTooltipText("How fan mode is chosen");
            int target = dp(48);
            info.setPadding(0, dp(2 * EDITOR_WINDOW_OFFSET), 0, 0);
            info.setOnClickListener(view -> showFanHelp());
            LayoutParams infoParams = new LayoutParams(target, target);
            // The glyph starts two text spaces after "While on screen".
            infoParams.setMarginStart(Math.round(condition.getPaint().measureText("  ")) - (target - dp(16)) / 2);
            conditionRow.addView(info, infoParams);
            help = info;
            addView(conditionRow, new LayoutParams(-2, -2));
            sentence = new PhraseRow(PerAppAutomationsActivity.this);
            addView(sentence, new LayoutParams(-2, -2));
            label = phraseLabel("", -EDITOR_WINDOW_OFFSET);
            phrase = phrase(label, sentence);
            heat = PodUi.readingText(PerAppAutomationsActivity.this, "", 13, PodUi.WARNING);
            heat.setTag("automation-fan-heat");
            heat.setCompoundDrawablesRelative(PodUi.warningGlyph(PerAppAutomationsActivity.this, 15), null, null, null);
            heat.setCompoundDrawablePadding(dp(6));
            heat.setGravity(Gravity.CENTER_VERTICAL);
            heat.setPaddingRelative(dp(EDITOR_ACTION_INDENT), 0, 0, dp(6));
            heat.setVisibility(GONE);
            addView(heat, new LayoutParams(-1, -2));
        }
    }

    /** A cyan-valued selector that sits inside a sentence and opens its own compact menu. */
    private PodUi.Selector inlineOption(LinearLayout area, String name, String[] labels, int index,
            java.util.function.IntConsumer consumer) {
        return inlineOption(area, name, labels, index, EDITOR_ACTION_OFFSET, consumer);
    }

    private PodUi.Selector inlineOption(LinearLayout area, String name, String[] labels, int index,
            int verticalOffsetDp, java.util.function.IntConsumer consumer) {
        PodUi.Selector selector = new PodUi.Selector(this, name, consumer::accept);
        selector.useInlineValue(verticalOffsetDp);
        selector.useCompactOptions();
        selector.useImmediateSelection();
        selector.setOptions(labels);
        selector.setSelectedIndex(index);
        area.addView(selector, new LinearLayout.LayoutParams(-2, -2));
        return selector;
    }

    private void refreshFooter() {
        refreshEditorTabs();  // "Not saved" under the tabs follows the draft
        boolean dirty = (selectedPackage != null || connectSelected || editingGroup != null) && hasUnsavedChanges();
        saveButton.setVisibility(dirty ? View.VISIBLE : View.GONE);
        discardButton.setVisibility(dirty ? View.VISIBLE : View.GONE);
        saveButton.setEnabled(dirty && !saving);
        discardButton.setEnabled(!saving);
        manageButton.setEnabled(!hasUnsavedChanges() && !saving);
        if (recentButton != null) recentButton.setEnabled(!saving);
        boolean runnable = !connectSelected || (connectRule.configured()
                || irSavedSet(IrSteps.display(editingTrigger, PerAppAutomationSettings.SINGLE))
                || irSavedSet(IrSteps.display(editingTrigger, PerAppAutomationSettings.MULTI))) && connectRule.on();
        boolean inMode = editorRunsInMode();
        if (testButton != null) testButton.setEnabled(runnable && inMode && !dirty && !saving && !testing);
        if (runHint != null) {
            // With actions on both tabs, say which ones Run now runs (INAIR's mode now).
            String hint = dirty ? RUN_HINT : runnable && !inMode ? AutomationPicker.modeNote(windowMode)
                    : runnable && laterOnlyNote(saved) != null && selectedPackage != null && editingGroup == null
                    ? laterOnlyNote(saved) : runnable ? editorRunsNote() : null;
            if (hint != null) runHint.setText(hint);
            runHint.setVisibility(hint != null && testButton != null ? View.VISIBLE : View.GONE);
        }
    }

    /**
     * "Runs the Single-window actions" when the automation has its own actions on both tabs and INAIR's
     * mode is known (Run now runs that mode's). Null otherwise. Pure.
     */
    static String runsNote(int ruleMode, PerAppAutomationSettings.Rule rule) {
        if (ruleMode == 0 || !rule.configuredIn(ruleMode)) return null;
        int other = ruleMode == PerAppAutomationSettings.SINGLE ? PerAppAutomationSettings.MULTI : PerAppAutomationSettings.SINGLE;
        boolean otherOwn = rule.layout(other) != AppPreferences.WindowLayout.DEFAULT
                || rule.ai3d(other) != Ai3dRules.UNCHANGED || rule.gesture(other) != PerAppAutomationSettings.UNCHANGED
                || other == PerAppAutomationSettings.MULTI
                        && (rule.position() != WindowPositionRules.DEFAULT || rule.open() != 0
                        || !rule.companions().isEmpty());
        return otherOwn ? runsLine(ruleMode) : null;
    }

    static String runsNote(int ruleMode, ConnectAutomation.Modes modes) {
        if (ruleMode == 0 || !modes.in(ruleMode).configured()) return null;
        return modes.single().configured() && modes.multi().configured() && modes.differ() ? runsLine(ruleMode) : null;
    }

    static String runsLine(int ruleMode) {
        return "Runs the " + (ruleMode == PerAppAutomationSettings.MULTI ? "Multi-window" : "Single-window") + " actions";
    }

    /** A rule whose only action is opening companion apps, which needs a new app window to start. */
    static boolean companionOnly(PerAppAutomationSettings.Rule rule) {
        return !rule.companions().isEmpty() && !rule.withCompanions(List.of()).configured();
    }

    /** What Run now can't show: companion apps (need a new window) or close actions (the window closing); else null. */
    static String laterOnlyNote(PerAppAutomationSettings.Rule rule) {
        if (rule.withCompanions(List.of()).withCloses(AppCloseAutomations.Closes.NONE).configured()) return null;
        return !rule.companions().isEmpty() ? COMPANION_RUN_NOTE : rule.closes().set() ? CLOSES_RUN_NOTE : null;
    }

    private String editorRunsNote() {
        int mode = currentRuleMode();
        if (mode == 0) return null;
        if (connectSelected) return runsNote(mode, connectRule);
        if (selectedPackage == null || editingGroup != null) return null;
        return runsNote(mode, runRule(selectedPackage, saved, memberGroup, skipSaved));
    }

    /** INAIR's window mode now as an automation mode (PerAppAutomationSettings.SINGLE/MULTI), 0 while unknown. */
    private int currentRuleMode() {
        return windowMode == ExternalShortcutPolicy.SINGLE ? PerAppAutomationSettings.SINGLE
                : windowMode == ExternalShortcutPolicy.MULTI ? PerAppAutomationSettings.MULTI : 0;
    }

    /**
     * Run now and Run automation are greyed out while INAIR's window mode has nothing set for the
     * automation (they used to run nothing and say so). An unknown mode (no glasses) leaves them on; the helper answers.
     * Pure.
     */
    static boolean runsInMode(int ruleMode, PerAppAutomationSettings.Rule rule) {
        return ruleMode == 0 || rule.configuredIn(ruleMode);
    }

    static boolean runsInMode(int ruleMode, ConnectAutomation.Modes modes) {
        return ruleMode == 0 || modes.in(ruleMode).configured();
    }

    /** An app's saved rule with its group's actions (unless skipped), as the helper runs it. */
    private PerAppAutomationSettings.Rule runRule(String pkg, PerAppAutomationSettings.Rule own,
            AutomationGroups.Group group, java.util.Set<String> skips) {
        if (group == null || !group.on() || !group.rule().configured()) return own;
        return AutomationGroups.merge(own, group.rule(), skips == null ? java.util.Collections.emptySet() : skips,
                pkg, getPackageName());
    }

    /** The open editor's saved automation has something set for INAIR's window mode now. */
    private boolean editorRunsInMode() {
        int mode = currentRuleMode();
        if (mode == 0) return true;
        if (connectSelected) return runsInMode(mode, connectRule) || irSavedSet(IrSteps.display(editingTrigger, mode));
        if (selectedPackage == null || editingGroup != null) return true;
        return runsInMode(mode, runRule(selectedPackage, saved, memberGroup, skipSaved));
    }

    // ---- Run now, and the External display trigger ----

    // "Open app" read like it only opened the app; its automation runs as it opens. "Run automation",
    // as the action list says for the same thing (it opens the app when it isn't open).
    static final String RUN_NOW = "Run now", OPEN_APP = "Run automation";
    private static final String RUN_HINT = "Save to run your changes";
    private static final String DISPLAY_HEADING = "EXTERNAL DISPLAY", APPS_HEADING = "WHEN AN APP OPENS OR CLOSES";
    /** The two display cards; their editors' titles say which tab is open ("When an external display connects"). */
    static final String EXTERNAL_DISPLAY_TITLE = "External display", MODE3D_CARD_TITLE = "3D display mode";
    /** The display cards' owners in their action lists (app cards use the package). */
    private static final String CARD_DISPLAY = "\u0000display", CARD_MODE3D = "\u0000mode3d";

    /** A card's kept-open action list: Edit automation opens that tab; Run now as the card's ⋮ menu offers it. */
    private final ActionListPopup.Host actionsHost = new ActionListPopup.Host() {
        @Override public void edit(String owner, String tab) {
            if (saving || isFinishing()) return;
            if (CARD_DISPLAY.equals(owner)) {
                if (hasUnsavedChanges()) return;
                if (TriggerTabs.DISPLAY.labels[1].equals(tab)) openDisconnectEditor(); else openConnectEditor();
            } else if (CARD_MODE3D.equals(owner)) {
                if (hasUnsavedChanges()) return;
                openTriggerEditor(TriggerTabs.MODE3D.labels[1].equals(tab) ? ConnectAutomation.Trigger.MODE3D_END
                        : ConnectAutomation.Trigger.MODE3D_START);
            } else if (hasUnsavedChanges()) switchApp(owner);  // Asks first, as the card's Edit does
            else selectApp(owner, TRIGGER_TABS[1].equals(tab) ? "closes" : "opens");  // The tab tapped, whatever the filter
        }

        @Override public ActionListPopup.Run run(String owner, String tab) {
            if (saving || hasUnsavedChanges()) return null;
            if (CARD_DISPLAY.equals(owner) || CARD_MODE3D.equals(owner)) {
                ConnectAutomation.Trigger trigger = CARD_DISPLAY.equals(owner)
                        ? (TriggerTabs.DISPLAY.labels[0].equals(tab) ? ConnectAutomation.Trigger.CONNECT : null)
                        : TriggerTabs.MODE3D.labels[1].equals(tab) ? ConnectAutomation.Trigger.MODE3D_END
                        : ConnectAutomation.Trigger.MODE3D_START;
                if (trigger == null) return null;  // Disconnects runs on its own
                ConnectAutomation.Modes rule = ConnectAutomation.modes(PerAppAutomationsActivity.this, trigger);
                if (!rule.configured() || !rule.on() || !runsInMode(currentRuleMode(), rule)) return null;
                return new ActionListPopup.Run(RUN_NOW, () -> {
                    editingTrigger = trigger;
                    connectRule = ConnectAutomation.modes(PerAppAutomationsActivity.this, trigger);
                    runConnect();
                });
            }
            if (!TRIGGER_TABS[0].equals(tab)) return null;  // Close actions run when the app closes
            return appRun(owner);
        }
    };

    /** Run now (or Run automation, which opens the app) as an app card's ⋮ menu offers it; null when greyed out. */
    private ActionListPopup.Run appRun(String pkg) {
        PerAppAutomationSettings.Rule rule = rules.getOrDefault(pkg, PerAppAutomationSettings.DEFAULT);
        boolean open = !openAppsKnown || openApps.contains(pkg);
        boolean runnable = rule.configured() && !getPackageName().equals(pkg) && !offApps.contains(pkg);
        PerAppAutomationSettings.Rule merged = runRule(pkg, rule, AutomationGroups.groupOf(this, pkg, groups),
                AutomationGroups.skips(this, pkg));
        if (!runnable || !runsInMode(currentRuleMode(), merged)) return null;
        return new ActionListPopup.Run(open ? RUN_NOW : OPEN_APP, () -> runRuleNow(pkg));
    }

    /** Whether {@code anchor}'s card still shows {@code pkg} (a recycled card shows another automation). */
    private static boolean boundTo(View anchor, String pkg) {
        if (anchor == null || !anchor.isAttachedToWindow()) return false;
        for (android.view.ViewParent parent = anchor.getParent(); parent != null; parent = parent.getParent())
            if (parent instanceof PerAppAutomationsView.SavedRuleRow row) return pkg.equals(row.boundPackage);
        return true;  // Not on a recycled card
    }

    /** All of a card's tabs, from its ⋮ menu (Show actions): the D-pad's and screen readers' way to the lists. */
    private void showCardActions(View anchor, String owner, String title, List<ActionList> lists) {
        ActionListPopup.showAll(anchor, owner, title, lists, actionsHost);
    }
    static final String DISCONNECT_TITLE = "When an external display disconnects";
    private static final String DISCONNECT_SUBTITLE = "HDMI, USB-C DisplayPort, XR glasses or Pod Miracast";
    static final String DISCONNECT_WAIT_CHIP = "5 s";
    static final String DISCONNECT_WAIT_BUILT_IN = "Counts from when the display disconnects. Shortest: 5 seconds, so "
            + "INAIR's resolution switch (the display goes for about 2 seconds) doesn't close anything.";
    static final String DISCONNECT_NOTE = "Runs each time the external display disconnects. Show on the Pod happens right away; closing waits, and stops if the "
            + "display comes back first.";
    static final String DISCONNECT_DECK_OFF = "Widget Deck is off, so nothing shows on the Pod.";
    static final String CLOSE_WAIT_PREFIX = "after";
    private static final String CONNECT_SUBTITLE = "HDMI, USB-C DisplayPort, XR glasses or Pod Miracast";
    /**
     * The display and 3D display mode automations' condition line, the same on all three: they run once
     * INAIR Home or an app window is in front (the connect one was "After INAIR Home is showing", though it never
     * needed Home; the 3D ones said "Once INAIR or an app is in front"). The window-mode choice is the tabs.
     */
    static final String FRONT_CONDITION = "When INAIR Home or an app is in front";
    private static final String CONNECT_EMPTY = "Not set · Tap to choose actions";
    private static final String CONNECT_NOTE = "Runs once per display connection. Running at Pod startup is optional.";
    private static final String CHOOSE_APP = "Choose app…";
    static final String CHOOSE_OTHER_APP = "Choose another app…";
    static final String SKIP_SELECTED_APP = "Skip the app when it is already open";
    static final String SKIP_SELECTED_APPS = "Skip apps that are already open";
    static final String SKIP_APP_DRAWER = "Skip the App Drawer when an app is already open";

    static final String CONNECT_APPS_NOTE = "Apps open in order in 2D. In 3D, only the first app opens.";
    static final String CONNECT_APP_LISTED = "Already in this list";
    private static final String[] CONNECT_APP_ACTIONS = {"Change app…", "Move up", "Move down", "Remove"};
    /** The app row to focus after the editor is rebuilt (a change, move or removal in the list). */
    private String connectFocusTag;
    /** The tag the last rebuild was asked to focus; the open Open apps list follows it. */
    private String connectListFocus;
    static final String CONNECT_POPUP_FIRST = "automation-connect-popup-app-1";
    private android.app.AlertDialog connectAppsDialog;
    private LinearLayout connectAppsBody;

    // Per-app companion launches share the Open apps selector, list and menus above.
    static final String COMPANION_TAG = "automation-companion-apps";
    static final String COMPANION_LABEL = "Open companion apps";
    static final String COMPANION_NOTE = "Opens once with a new app window in 2D Multi-window. Apps already open are "
            + "skipped. Companion apps do not start another companion list.";
    static final String COMPANION_TRIGGER = "Opens this automation";
    static final String COMPANION_RUN_NOTE = "Companion apps open only with a new app window";
    /** The app whose companion list the open Open apps list edits; null while it edits the display trigger's apps. */
    private String companionOwner;
    /** Bumped whenever the editor shows another automation, window mode or kind, so an older list or chooser goes stale. */
    private int companionEpoch;
    private int companionDialogEpoch;
    private String companionEditorKey = "";

    record AppSummary(String text, int secondIconAt) {}

    /** Reserve space for the hidden count before shortening a long app name. */
    static AppSummary appsSummary(List<String> names, float room, android.text.TextPaint paint, int secondIconWidth) {
        int total = names.size();
        if (total == 0) return new AppSummary("", -1);
        if (total >= 2) {
            String pair = names.get(0) + ", " + names.get(1);
            if (total > 2) pair += " +" + (total - 2) + " more";
            if (paint.measureText(pair) + secondIconWidth <= room)
                return new AppSummary(pair, names.get(0).length() + 2);
        }
        String suffix = total > 1 ? " +" + (total - 1) + " more" : "";
        String fitted = android.text.TextUtils.ellipsize(names.get(0), paint,
                Math.max(0, room - paint.measureText(suffix)), android.text.TextUtils.TruncateAt.END) + suffix;
        return new AppSummary(fitted, -1);
    }

    /** The tag of the app at {@code position} in the list: the first keeps its original tag. */
    static String connectAppTag(int position) {
        return position == 0 ? "automation-connect-app" : "automation-connect-app-" + (position + 1);
    }

    /** Opens the picker for the app at {@code position} (the list's size adds one); apps already chosen say so. */
    private void pickConnectShortcut(int position) {
        String owner = companionOwner;
        boolean closes = closesList && owner != null;
        String inline = owner == null ? inlineEditorKey() : null;
        if (saving || (closes ? !closesListEditable(owner, closesDialogMode, companionDialogEpoch)
                : inline == null)) return;
        List<String> before = List.copyOf(listApps());
        int mode = editMode;
        int epoch = companionDialogEpoch;
        var parent = connectAppsDialog;
        String current = position < before.size() ? before.get(position) : "";
        hideKeyboard();
        LaunchTargetPicker.showShortcuts(this, current, value -> {
            if (saving || isFinishing() || isDestroyed() || parent != connectAppsDialog || !listApps().equals(before)
                    || !ConnectAutomation.validTarget(value) || !ConnectAutomation.shortcut(value)) return;
            if (closes ? !owner.equals(companionOwner) || !closesList || !closesListEditable(owner, mode, epoch)
                    : companionOwner != null || !inline.equals(inlineEditorKey())) return;
            chooseConnectApp(position, value);
        });
    }

    private void pickConnectApp(int position) {
        if (saving) return;
        hideKeyboard();
        String inlineAtOpen = companionOwner == null ? inlineEditorKey() : null;
        int modeAtOpen = editMode;
        String ownerAtOpen = companionOwner;
        boolean closesAtOpen = closesList;
        int epochAtOpen = companionEpoch;
        List<String> apps = listApps();
        String current = position < apps.size() ? apps.get(position) : null;
        Map<String, String> notes = new java.util.HashMap<>();
        for (String pkg : apps) if (!pkg.equals(current)) notes.put(pkg, CONNECT_APP_LISTED);
        if (ownerAtOpen != null) {
            notes.put(ownerAtOpen, closesAtOpen ? CLOSES_TRIGGER : COMPANION_TRIGGER);
            if (!closesAtOpen) notes.put(getPackageName(), COMPANION_TRIGGER);
        } else if (closingEditor() && editingGroup == null) notes.put(selectedPackage, CLOSES_TRIGGER);
        LauncherAppPicker.show(this, position == 0 ? "Choose app" : current != null ? "Change app" : "Add app", current,
                PackageManager.MATCH_ALL, appAccessChoices(), notes, pkg -> {
                    // The list may have changed while the chooser was open: act only on the slot it was opened for.
                    List<String> now = listApps();
                    boolean same = current == null ? now.size() == position
                            : position < now.size() && now.get(position).equals(current);
                    if (saving || isFinishing() || isDestroyed() || !same) return;
                    if (ownerAtOpen != null) {
                        // The editor, tab and app it was opened for must still be the ones open.
                        if (!ownerAtOpen.equals(companionOwner) || closesList != closesAtOpen || (closesAtOpen
                                ? !closesListEditable(ownerAtOpen, modeAtOpen, epochAtOpen)
                                : !companionEditable(ownerAtOpen, epochAtOpen))) return;
                    } else if (companionOwner != null || inlineAtOpen == null
                            || !inlineAtOpen.equals(inlineEditorKey())) return;
                    chooseConnectApp(position, pkg);
                });
    }

    /** Add and uncheck several apps in one chooser. Done updates only this same open editor draft. */
    private void pickOrderedApps() {
        if (!connectAppsLive() || listApps().size() >= listMax()) return;
        android.app.AlertDialog parent = connectAppsDialog;
        List<String> before = List.copyOf(listApps());
        String owner = companionOwner;
        boolean closes = closesList;
        int epoch = companionEpoch;
        List<String> beforeApps = new ArrayList<>();
        for (String value : before) if (!ConnectAutomation.shortcut(value)) beforeApps.add(value);
        int available = listMax() - (before.size() - beforeApps.size());
        LauncherAppPicker.showMany(this, "Add apps", beforeApps, Map.of(), appAccessChoices(), available,
                pkg -> !getPackageName().equals(pkg) && (owner == null || !pkg.equals(owner)
                        && (closes || CompanionApps.subject(pkg))),
                selected -> {
                    if (isFinishing() || isDestroyed() || parent != connectAppsDialog || !connectAppsLive()
                            || epoch != companionEpoch || !java.util.Objects.equals(owner, companionOwner) || closes != closesList
                            || !before.equals(listApps()) || beforeApps.equals(selected)) return;
                    if (beforeApps.size() != before.size()) {
                        List<String> mixed = new ArrayList<>();
                        for (String item : before)
                            if (ConnectAutomation.shortcut(item) || selected.contains(item)) mixed.add(item);
                        for (String item : selected) if (!mixed.contains(item)) mixed.add(item);
                        selected = mixed;
                    }
                    if (owner == null ? !ConnectAutomation.validLaunchList(selected) : closes
                            ? !AppCloseAutomations.valid(owner, selected) : !CompanionApps.valid(owner, selected))
                        return;
                    setListApps(selected);
                    refreshConnectApps();
                });
    }

    /** The apps the open list shows: the open app's companions, or the display trigger's apps. */
    private List<String> listApps() {
        if (companionOwner != null && closesList) return draft.closes().apps(closesDialogMode);
        return companionOwner != null ? draft.companions() : currentConnect().apps();
    }

    private int listMax() {
        return companionOwner != null && !closesList ? CompanionApps.MAX : companionOwner != null
                ? AppCloseAutomations.MAX : ConnectAutomation.MAX_APPS;
    }

    /** Puts the whole list into the draft in one step and redraws the editor. */
    private void setListApps(List<String> apps) {
        if (companionOwner != null && closesList) {
            draft = draft.withCloses(draft.closes().withApps(closesDialogMode, apps));
            renderEditor(null);
        } else if (companionOwner != null) {
            draft = draft.withCompanions(apps);
            renderEditor(null);
        } else editConnect(currentConnect().withApps(apps));
    }

    /** Whether {@code owner}'s companion list may still be changed: same app, same editor and tab, Multi-window. */
    private boolean companionEditable(String owner, int epoch) {
        return !saving && owner != null && owner.equals(selectedPackage) && !connectSelected && editingGroup == null
                && editMode == PerAppAutomationSettings.MULTI && epoch == companionEpoch && CompanionApps.subject(owner);
    }

    /**
     * One change to the draft's app list: sets (or, past the end, adds) the app at {@code position}, or clears it with
     * an empty {@code pkg}. The whole list goes into the draft in one step, so choosing or clearing the first app never
     * drops the others: clearing it promotes the next one.
     */
    private void chooseConnectApp(int position, String pkg) {
        List<String> apps = new ArrayList<>(listApps());
        position = Math.max(0, Math.min(position, apps.size()));
        if (pkg == null || pkg.isEmpty()) {
            if (position >= apps.size()) return;
            apps.remove(position);
            if (position == 0 && !apps.isEmpty())
                Toast.makeText(this, name(apps.get(0)) + " is now the first app", Toast.LENGTH_SHORT).show();
        } else {
            if (!ConnectAutomation.validTarget(pkg) || getPackageName().equals(targetPackage(pkg))) return;
            if (companionOwner != null && !closesList && !CompanionApps.subject(pkg)) {
                Toast.makeText(this, "Choose an app with its own window", Toast.LENGTH_SHORT).show();
                return;
            }
            if (companionOwner != null && companionOwner.equals(targetPackage(pkg))) {
                Toast.makeText(this, name(companionOwner) + (closesList ? " is the app that closes"
                        : " is the app that opens these"), Toast.LENGTH_SHORT).show();
                return;
            }
            if (companionOwner == null && closingEditor() && editingGroup == null
                    && selectedPackage.equals(targetPackage(pkg))) {
                Toast.makeText(this, name(selectedPackage) + " is the app that closes", Toast.LENGTH_SHORT).show();
                return;
            }
            int at = apps.indexOf(pkg);
            if (at == position) return;  // already there
            if (at >= 0) {
                Toast.makeText(this, name(pkg) + " is already in the list", Toast.LENGTH_SHORT).show();
                return;
            }
            if (position < apps.size()) apps.set(position, pkg);
            else if (apps.size() >= listMax()) {
                Toast.makeText(this, "Up to " + listMax() + " apps", Toast.LENGTH_SHORT).show();
                return;
            } else apps.add(pkg);
        }
        connectFocusTag = connectAppTag(Math.max(0, Math.min(position, apps.size() - 1)));
        setListApps(apps);
        refreshConnectApps();
    }

    private void moveConnectApp(int from, int to) {
        List<String> apps = new ArrayList<>(listApps());
        if (from < 0 || to < 0 || from >= apps.size() || to >= apps.size()) return;
        java.util.Collections.swap(apps, from, to);
        connectFocusTag = connectAppTag(to);
        setListApps(apps);
        refreshConnectApps();
    }

    /** The editor shows the leading names in launch order. The dialog contains the full list. */
    private PodUi.Selector connectAppsSelector(LinearLayout phrase, TextView label, LinearLayout row,
            List<String> apps) {
        return appsSelector(phrase, label, row, apps, "Open apps or run shortcuts", this::showConnectApps);
    }

    /** The compact selector for either list: the display trigger's Open apps or an app's Open companion apps. */
    private PodUi.Selector appsSelector(LinearLayout phrase, TextView label, LinearLayout row,
            List<String> apps, String title, Runnable open) {
        List<String> names = new ArrayList<>();
        for (String pkg : apps) names.add(name(pkg));
        PodUi.Selector selector = new PodUi.Selector(this, title, null);
        selector.useInlineValue(0);
        selector.setOpenAction(open);
        phrase.addView(selector, new LinearLayout.LayoutParams(-2, -2));
        TextView trigger = (TextView) selector.getChildAt(0);
        trigger.setMaxLines(2);
        String description = names.isEmpty() ? title + ", none selected" :
                title + ", " + names.size() + " selected. " + String.join(", ", names);
        String initial = names.isEmpty() ? "Choose apps…" : appsSummary(names, Float.MAX_VALUE, trigger.getPaint(), dp(26)).text();
        selector.setDisplayLabel(initial);
        trigger.setContentDescription(description);
        if (!names.isEmpty() && row.getParent() instanceof android.view.ViewGroup block) {
            block.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                if (right - left == oldRight - oldLeft) return;
                int icon = dp(26); // 20 dp icon and its 6 dp gap, including while the icon loads.
                float room = right - left - block.getPaddingLeft() - block.getPaddingRight()
                        - row.getPaddingLeft() - row.getPaddingRight() - label.getMeasuredWidth()
                        - trigger.getPaddingLeft() - trigger.getPaddingRight() - icon;
                AppSummary fitted = appsSummary(names, room, trigger.getPaint(), icon);
                selector.setDisplayLabel(fitted.text());
                if (apps.size() >= 2) bindInlineAppIcon(trigger, targetPackage(apps.get(1)), fitted.text(), fitted.secondIconAt());
                trigger.setContentDescription(description);
            });
        }
        return selector;
    }

    /** Whether the Open apps list may still act: its editor is open on the Multi-window tab and nothing is saving. */
    private boolean connectAppsLive() {
        if (connectAppsDialog == null || !connectAppsDialog.isShowing() || connectAppsBody == null) return false;
        if (companionOwner != null && closesList)
            return closesListEditable(companionOwner, closesDialogMode, companionDialogEpoch);
        if (companionOwner != null) return companionEditable(companionOwner, companionDialogEpoch);
        return !saving && connectSelected && editingTrigger == ConnectAutomation.Trigger.CONNECT
                && editMode == PerAppAutomationSettings.MULTI;
    }

    /**
     * The centered, scrollable flat numbered list of the chosen apps: number, icon, name and ⋮ per row, each row opening
     * Change app / Move up / Move down / Remove, "N of 6 apps" with Add another app (off at six), the 2D/3D note and
     * Done. Changes go straight
     * into the editor's draft through chooseConnectApp and moveConnectApp; Back or Done only close it.
     */
    private void showConnectApps() {
        if (saving || !connectSelected || editingTrigger != ConnectAutomation.Trigger.CONNECT
                || editMode != PerAppAutomationSettings.MULTI) return;
        showAppsList(null);
    }

    /** The open app's Open companion apps list: the same list and menus, over the draft's companions. */
    private void showCompanionApps() {
        String owner = selectedPackage;
        if (!companionEditable(owner, companionEpoch)) return;
        showAppsList(owner, false);
    }

    private void showAppsList(String companion) {
        showAppsList(companion, false);
    }

    /**
     * {@code companion}: the app whose companions (or with {@code closes}, close actions for this window mode) the list
     * edits; null for the display trigger's Open apps.
     */
    private void showAppsList(String companion, boolean closes) {
        if (connectAppsDialog != null && connectAppsDialog.isShowing()) return;  // a second tap opens no second list
        hideKeyboard();
        ToolkitScrollView scroll = new ToolkitScrollView(this);
        scroll.setAdaptiveRailGutter(true);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setTag(closes ? "automation-close-apps-dialog" : companion != null ? "automation-companion-apps-dialog"
                : "automation-connect-apps-dialog");
        body.setPadding(dp(24), 0, dp(24), dp(8));
        scroll.addView(body);
        android.app.AlertDialog dialog = ToolkitDialog.builder(this)
                .setTitle(closes ? CLOSES_LABEL : companion != null ? COMPANION_LABEL : "Open apps").setView(scroll)
                .setPositiveButton("Done", null).create();
        connectAppsDialog = dialog;
        connectAppsBody = body;
        companionOwner = companion;
        closesList = closes && companion != null;
        closesDialogMode = editMode;
        companionDialogEpoch = companionEpoch;
        dialog.setOnDismissListener(shown -> {
            if (cardMenu != null && cardMenu.isShowing()) cardMenu.dismiss();  // Its row actions close with the list
            if (connectAppsDialog == dialog) {
                connectAppsDialog = null;
                connectAppsBody = null;
                companionOwner = null;
                closesList = false;
            }
            // Back to the summary the list was opened from (keyboard and D-pad only).
            if (isFinishing() || isDestroyed() || page.isInTouchMode()
                    || (companion != null ? !companion.equals(closes ? closeOwner() : selectedPackage)
                            : !connectSelected)) return;
            View summary = page.editorRows.findViewWithTag(closes ? CLOSES_TAG : companion != null ? COMPANION_TAG
                    : connectAppTag(0));
            if (summary != null) summary.requestFocus();
        });
        buildConnectApps();
        ToolkitDialog.onShow(dialog, shown -> focusConnectApps(null));
        dialog.show();
    }

    /** Rebuilds the open list after the draft changed, keeping focus on the row that was changed or moved. */
    private void refreshConnectApps() {
        String tag = connectListFocus;
        connectListFocus = null;
        if (!connectAppsLive()) return;
        buildConnectApps();
        focusConnectApps(connectAppTag(0).equals(tag) ? CONNECT_POPUP_FIRST : tag);
    }

    private void focusConnectApps(String tag) {
        LinearLayout body = connectAppsBody;
        if (body == null || body.isInTouchMode()) return;
        View target = tag == null ? null : body.findViewWithTag(tag);
        if (target == null) target = body.findViewWithTag(CONNECT_POPUP_FIRST);
        if (target == null) target = body.findViewWithTag("automation-connect-app-add");
        if (target != null) target.requestFocus();
    }

    private void buildConnectApps() {
        LinearLayout body = connectAppsBody;
        if (body == null) return;
        List<String> apps = new ArrayList<>(listApps());
        body.removeAllViews();
        for (int i = 0; i < apps.size(); i++) {
            if (i > 0) {
                View separator = new View(this);
                separator.setBackgroundColor(BLOCK_DIVIDER);
                separator.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1) / 2));
                line.setMarginStart(dp(8));
                line.setMarginEnd(dp(8));
                body.addView(separator, line);
            }
            body.addView(connectAppRow(apps, i), new LinearLayout.LayoutParams(-1, -2));
        }
        boolean room = apps.size() < listMax();
        String count = apps.size() + " of " + listMax() + " apps";
        LinearLayout countRow = new LinearLayout(this);
        countRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView countLabel = PodUi.readingText(this, count, 13, PodUi.SECONDARY);
        countLabel.setTag("automation-connect-app-count");
        countLabel.setMinHeight(dp(48));
        countLabel.setGravity(Gravity.CENTER_VERTICAL);
        countRow.addView(countLabel, new LinearLayout.LayoutParams(0, -2, 1f));
        Button add = quietButton("Add apps", this::pickOrderedApps);
        add.setTag("automation-connect-app-add");
        add.setMinHeight(dp(48));
        add.setEnabled(room);
        add.setTextColor(PodUi.iconFeedbackTint(room ? PodUi.CYAN : PodUi.SECONDARY));
        add.setContentDescription("Add apps. " + count);
        countRow.addView(add, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams footer = new LinearLayout.LayoutParams(-1, -2);
        footer.topMargin = dp(8);
        body.addView(countRow, footer);
        if (companionOwner == null || closesList) {
            Button shortcut = quietButton("Add shortcut", () -> pickConnectShortcut(listApps().size()));
            shortcut.setEnabled(room);
            shortcut.setTag("automation-add-shortcut");
            body.addView(shortcut, new LinearLayout.LayoutParams(-2, -2));
        }
        boolean companion = companionOwner != null && !closesList;
        TextView note = PodUi.readingText(this, closesList ? CLOSES_LIST_NOTE : companion ? COMPANION_NOTE
                : CONNECT_APPS_NOTE, 13, PodUi.SECONDARY);
        note.setTag(closesList ? "automation-close-apps-note" : companion ? "automation-companion-apps-note"
                : "automation-connect-apps-note");
        note.setPadding(0, 0, 0, dp(4));
        body.addView(note, new LinearLayout.LayoutParams(-1, -2));
    }

    /**
     * One flat numbered row: number, 20 dp app icon, name and trailing ⋮ in fixed columns. The whole row (48 dp at least)
     * is the one focus and touch target; it opens the row's actions.
     */
    private View connectAppRow(List<String> apps, int index) {
        String pkg = apps.get(index);
        String label = (ConnectAutomation.shortcut(pkg) ? "Run " : "") + name(pkg);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(48));
        row.setPaddingRelative(dp(4), dp(4), dp(4), dp(4));
        row.setBackground(PodUi.interactiveRect(Color.TRANSPARENT, Color.TRANSPARENT, 8, this));
        row.setDefaultFocusHighlightEnabled(false);
        row.setFocusable(true);
        row.setClickable(true);  // Tap, D-pad center and Enter all click it
        row.setTag(index == 0 ? CONNECT_POPUP_FIRST : connectAppTag(index));
        row.setContentDescription("App " + (index + 1) + " of " + apps.size() + ", " + label + ". Actions");
        row.setOnClickListener(view -> showConnectAppActions(row, pkg));
        TextView order = PodUi.readingText(this, String.valueOf(index + 1), 14, PodUi.SECONDARY);
        order.setGravity(Gravity.CENTER);
        order.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(order, new LinearLayout.LayoutParams(dp(28), -2));
        android.widget.ImageView icon = new android.widget.ImageView(this);
        icon.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        bindAppIcon(icon, targetPackage(pkg));
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(20), dp(20));
        iconParams.setMarginStart(dp(8));
        row.addView(icon, iconParams);
        TextView appName = PodUi.readingText(this, label, 14, PodUi.TEXT);
        appName.setSingleLine(true);
        appName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        appName.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, -2, 1f);
        nameParams.setMarginStart(dp(12));
        row.addView(appName, nameParams);
        android.widget.ImageView more = new android.widget.ImageView(this);
        more.setImageResource(R.drawable.ic_more_vert);
        more.setImageTintList(PodUi.iconFeedbackTint(PodUi.SECONDARY));
        more.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        more.setDuplicateParentStateEnabled(true);  // Brightens with the row's focus and press
        more.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(more, new LinearLayout.LayoutParams(dp(32), dp(24)));
        return row;
    }

    /** The row's actions in the themed anchored card menu; the first app can't move up, the last can't move down. */
    private void showConnectAppActions(View row, String pkg) {
        List<String> apps = listApps();
        int at = apps.indexOf(pkg);
        if (!connectAppsLive() || at < 0) return;
        showMenu(row, name(pkg), CONNECT_APP_ACTIONS, new int[]{GLYPH_EDIT, GLYPH_UP, GLYPH_DOWN, GLYPH_REMOVE},
                new String[]{"automation-connect-app-change", "automation-connect-app-up",
                        "automation-connect-app-down", "automation-connect-app-remove"},
                new Runnable[]{() -> runConnectAppAction(pkg, 0), () -> runConnectAppAction(pkg, 1),
                        () -> runConnectAppAction(pkg, 2), () -> runConnectAppAction(pkg, 3)},
                new boolean[]{true, at > 0, at < apps.size() - 1, true}, true);
    }

    /** The row is found again by its app when chosen, so a stale row never acts on another position. */
    private void runConnectAppAction(String pkg, int choice) {
        int at = listApps().indexOf(pkg);
        if (!connectAppsLive() || at < 0) return;
        if (choice == 0 && ConnectAutomation.shortcut(pkg)) pickConnectShortcut(at);
        else if (choice == 0) pickConnectApp(at);
        else if (choice == 1) moveConnectApp(at, at - 1);
        else if (choice == 2) moveConnectApp(at, at + 1);
        else chooseConnectApp(at, "");
    }

    @Override protected void onDestroy() {
        android.app.AlertDialog list = connectAppsDialog;
        connectAppsDialog = null;
        connectAppsBody = null;
        if (list != null && list.isShowing()) list.dismiss();
        super.onDestroy();
    }

    static final String CLOSE_OTHERS = "Close other app windows";
    static final String BRING_FORWARD = "Bring it to the front if another app covers it";
    private void addConnectSkip(LinearLayout block, boolean drawer, boolean checked) {
        android.widget.CheckBox skip = actionCheckBox(drawer ? SKIP_APP_DRAWER
                : currentConnect().apps().size() > 1 ? SKIP_SELECTED_APPS : SKIP_SELECTED_APP, checked);
        skip.setTag(drawer ? "automation-connect-skip" : "automation-connect-skip-app");
        skip.setOnCheckedChangeListener((view, enabled) -> editConnect(drawer
                ? currentConnect().withSkipDrawerWhenOpen(enabled) : currentConnect().withSkipAppWhenOpen(enabled)));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.setMarginStart(dp(EDITOR_ACTION_INDENT - 6));
        block.addView(skip, params);
    }
    static final String GESTURE_AFTER_CONTROLS = "Gesture mode switches after Window Controls closes if an app is in front. INAIR Home uses Native Air Mouse.";
    static final String CLEAR_TAB = "Clear this tab", LEAVE_UNCHANGED = "Leave unchanged";
    /** The display triggers can take a fullscreen app back to the desktop first. */
    static final String DESKTOP_FIRST = "Switch to multi-window layout first if an app is fullscreen";
    // The 3D display mode triggers.
    static final String MODE3D_START_SUBTITLE = "INAIR switches to 3D";
    static final String MODE3D_END_SUBTITLE = "INAIR switches back to 2D";
    static final String MODE3D_START_NOTE = "Runs each time INAIR switches to 3D display mode, also when you connect "
            + "a display with INAIR already set to 3D. It waits for INAIR Home or an app to be in front and runs after the "
            + "External display automation.";
    static final String MODE3D_END_NOTE = "Runs each time INAIR switches from 3D back to 2D while the display stays "
            + "connected. It waits for INAIR Home or an app to be in front.";

    private static String triggerSubtitle(ConnectAutomation.Trigger trigger) {
        return switch (trigger) {
            case MODE3D_START -> MODE3D_START_SUBTITLE;
            case MODE3D_END -> MODE3D_END_SUBTITLE;
            default -> CONNECT_SUBTITLE;
        };
    }

    private static String triggerNote(ConnectAutomation.Trigger trigger) {
        return switch (trigger) {
            case MODE3D_START -> MODE3D_START_NOTE + " " + TRIGGER_WAIT_NOTE;
            case MODE3D_END -> MODE3D_END_NOTE + " " + TRIGGER_WAIT_NOTE;
            default -> CONNECT_NOTE + " " + CONNECT_WAIT_NOTE;
        };
    }

    // What "Wait before running" counts from.
    private static final String TRIGGER_WAIT_NOTE = "Any delay you set starts when INAIR Home or an app is in front "
            + "and Toolkit’s controls are ready.";
    private static final String CONNECT_WAIT_NOTE = "Once 2D or 3D setup finishes and INAIR Home or an app appears, "
            + "any delay you set begins. If you open or close an app window during the wait, "
            + "Toolkit skips this run.";


    private Button runButton(String label, Runnable action) {
        Button button = PodUi.pageButton(this, label, false);
        button.setBackground(new InsetDrawable(GlassSurface.control(this, 9), 0, dp(10), 0, dp(10)));
        button.setCompoundDrawablesRelative(new ActionGlyph(this, false), null, null, null);
        button.setCompoundDrawablePadding(dp(8));
        button.setPaddingRelative(dp(14), 0, dp(16), 0);
        button.setMinimumWidth(dp(56));
        button.setMinWidth(dp(56));
        button.setMinHeight(dp(48));
        button.setOnClickListener(view -> action.run());
        return button;
    }

    /** The far-left slot: the Run now button, with "Save to run your changes" under it while edits are unsaved. */
    private void addRunSlot(LinearLayout tools, Button button) {
        LinearLayout slot = new LinearLayout(this);
        slot.setOrientation(LinearLayout.VERTICAL);
        slot.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        slot.addView(button, new LinearLayout.LayoutParams(-2, -2));
        runHint = PodUi.readingText(this, RUN_HINT, 12, PodUi.SECONDARY);
        runHint.setTag("automation-run-hint");
        runHint.setVisibility(View.GONE);
        slot.addView(runHint, new LinearLayout.LayoutParams(-2, -2));
        tools.addView(slot, new LinearLayout.LayoutParams(0, -2, 1f));
    }

    /** "Run now", or "Run automation" (opens the app) once the helper reports the app has no open window. */
    private void refreshRunLabel() {
        if (testButton == null || selectedPackage == null) return;
        boolean open = !openAppsKnown || openApps.contains(selectedPackage);
        String label = open ? RUN_NOW : OPEN_APP;
        testButton.setText(label);
        testButton.setContentDescription(label + ", " + name(selectedPackage));
        testButton.setCompoundDrawablesRelative(new ActionGlyph(this, !open), null, null, null);
    }

    private void refreshOpenApps() {
        PrivilegeBridge.get(this).openWindowPackages(packages -> {
            if (isFinishing() || isDestroyed()) return;
            // No helper answers with nothing: keep "Run now" rather than claim the app is closed.
            openAppsKnown = PrivilegedSetupGate.ready(this);
            openApps = new java.util.HashSet<>(java.util.Arrays.asList(packages));
            refreshRunLabel();
        });
    }

    /** A play triangle, or an open-in-window box and arrow, in cyan. */
    private static final class ActionGlyph extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final boolean open;
        private final float unit;

        ActionGlyph(Context context, boolean open) {
            this.open = open;
            unit = PodUi.dp(context, 1);
            paint.setColor(PodUi.CYAN);
            int size = PodUi.dp(context, open ? 15 : 12);
            setBounds(0, 0, size, size);
        }

        @Override public void draw(android.graphics.Canvas canvas) {
            android.graphics.Rect b = getBounds();
            float w = b.width(), h = b.height();
            android.graphics.Path path = new android.graphics.Path();
            if (!open) {
                paint.setStyle(android.graphics.Paint.Style.FILL);
                path.moveTo(b.left + w * 0.18f, b.top + h * 0.08f);
                path.lineTo(b.left + w * 0.95f, b.top + h * 0.5f);
                path.lineTo(b.left + w * 0.18f, b.top + h * 0.92f);
                path.close();
            } else {
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setStrokeWidth(1.6f * unit);
                paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                paint.setStrokeJoin(android.graphics.Paint.Join.ROUND);
                path.moveTo(b.left + w * 0.45f, b.top + h * 0.2f);
                path.lineTo(b.left + w * 0.12f, b.top + h * 0.2f);
                path.lineTo(b.left + w * 0.12f, b.top + h * 0.88f);
                path.lineTo(b.left + w * 0.8f, b.top + h * 0.88f);
                path.lineTo(b.left + w * 0.8f, b.top + h * 0.55f);
                path.moveTo(b.left + w * 0.48f, b.top + h * 0.52f);
                path.lineTo(b.left + w * 0.92f, b.top + h * 0.08f);
                path.moveTo(b.left + w * 0.6f, b.top + h * 0.08f);
                path.lineTo(b.left + w * 0.92f, b.top + h * 0.08f);
                path.lineTo(b.left + w * 0.92f, b.top + h * 0.4f);
            }
            canvas.drawPath(path, paint);
        }

        // Grey with its button when Run now is greyed out (it stayed bright beside greyed text).
        @Override public boolean isStateful() { return true; }

        @Override protected boolean onStateChange(int[] state) {
            boolean enabled = false;
            for (int item : state) enabled |= item == android.R.attr.state_enabled;
            int color = enabled ? PodUi.CYAN : PodUi.DISABLED_TEXT;
            if (paint.getColor() == color) return false;
            paint.setColor(color);
            invalidateSelf();
            return true;
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /**
     * XR glasses in front of a monitor, since the Pod works with glasses or any external display. The
     * glasses have a flat top bar, D-shaped lenses and a display panel in each lens; they hide the monitor's corner
     * and leave its stand in view. Grey with a slash for the disconnect card. Drawn in a 100-unit box.
     */
    static final class GlassesGlyph extends android.graphics.drawable.Drawable {  // The Run automation picker too
        private static final int PANEL_ALPHA = 140;  // the lens display panels: 55% of the line colour
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint panel = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint cut = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path glasses = new android.graphics.Path();
        private final android.graphics.RectF box = new android.graphics.RectF();
        private final float strokeWidth;
        private final boolean crossed;

        GlassesGlyph(Context context, boolean crossed) {
            this.crossed = crossed;
            int color = crossed ? PodUi.SECONDARY : PodUi.CYAN;
            strokeWidth = 1.8f * context.getResources().getDisplayMetrics().density;
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(strokeWidth);
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            paint.setStrokeJoin(android.graphics.Paint.Join.ROUND);
            paint.setColor(color);
            panel.setStyle(android.graphics.Paint.Style.FILL);
            panel.setColor(color);
            panel.setAlpha(PANEL_ALPHA);
            // Clears the monitor's lines behind the glasses (inside this drawable's own layer only).
            cut.setStyle(android.graphics.Paint.Style.FILL_AND_STROKE);
            cut.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            cut.setStrokeJoin(android.graphics.Paint.Join.ROUND);
            cut.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR));
        }

        @Override public void draw(android.graphics.Canvas canvas) {
            android.graphics.Rect b = getBounds();
            float u = Math.min(b.width(), b.height()) / 100f;
            float x0 = b.exactCenterX() - 50 * u, y0 = b.exactCenterY() - 50 * u;
            int layer = canvas.saveLayer(b.left, b.top, b.right, b.bottom, null);
            canvas.translate(x0, y0);
            // The monitor and its stand.
            box.set(4 * u, 20 * u, 66 * u, 62 * u);
            canvas.drawRoundRect(box, 7 * u, 7 * u, paint);
            canvas.drawLine(33 * u, 62 * u, 33 * u, 72 * u, paint);
            canvas.drawLine(20 * u, 73 * u, 46 * u, 73 * u, paint);
            // The glasses in front: a flat top bar and two D-shaped lenses.
            glasses.reset();
            glasses.moveTo(51 * u, 56 * u);
            glasses.lineTo(51 * u, 64 * u);
            glasses.quadTo(51 * u, 77 * u, 61.5f * u, 77 * u);
            glasses.quadTo(69.5f * u, 77 * u, 70.5f * u, 66 * u);
            glasses.lineTo(70.5f * u, 56 * u);
            glasses.close();
            glasses.moveTo(73.5f * u, 56 * u);
            glasses.lineTo(73.5f * u, 66 * u);
            glasses.quadTo(74.5f * u, 77 * u, 82.5f * u, 77 * u);
            glasses.quadTo(93 * u, 77 * u, 93 * u, 64 * u);
            glasses.lineTo(93 * u, 56 * u);
            glasses.close();
            glasses.moveTo(48 * u, 56 * u);
            glasses.lineTo(96 * u, 56 * u);
            cut.setStrokeWidth(strokeWidth + 7 * u);
            canvas.drawPath(glasses, cut);
            canvas.drawPath(glasses, paint);
            // The display panel inside each lens.
            box.set(55 * u, 59 * u, 66 * u, 64.5f * u);
            canvas.drawRoundRect(box, 1.6f * u, 1.6f * u, panel);
            box.offset(22.5f * u, 0);
            canvas.drawRoundRect(box, 1.6f * u, 1.6f * u, panel);
            if (crossed) canvas.drawLine(14 * u, 14 * u, 86 * u, 88 * u, paint);
            canvas.restoreToCount(layer);
        }

        @Override public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
            panel.setAlpha(alpha * PANEL_ALPHA / 255);
        }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) {
            paint.setColorFilter(filter);
            panel.setColorFilter(filter);
        }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** "3D" in a rounded frame, cyan; grey with a slash for "ends". */
    static final class Mode3dGlyph extends android.graphics.drawable.Drawable {  // The Run automation picker too
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint text = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final boolean crossed;

        Mode3dGlyph(Context context, boolean crossed) {
            this.crossed = crossed;
            float density = context.getResources().getDisplayMetrics().density;
            int color = crossed ? PodUi.SECONDARY : PodUi.CYAN;
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(1.8f * density);
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            paint.setColor(color);
            text.setColor(color);
            text.setTextAlign(android.graphics.Paint.Align.CENTER);
            text.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        }

        @Override public void draw(android.graphics.Canvas canvas) {
            android.graphics.Rect b = getBounds();
            float w = b.width(), h = b.height(), r = w * 0.12f;
            canvas.drawRoundRect(b.left + w * 0.1f, b.top + h * 0.24f, b.left + w * 0.9f, b.top + h * 0.8f, r, r, paint);
            text.setTextSize(h * 0.32f);
            android.graphics.Paint.FontMetrics m = text.getFontMetrics();
            canvas.drawText("3D", b.exactCenterX(), b.top + h * 0.52f - (m.ascent + m.descent) / 2f, text);
            if (crossed) canvas.drawLine(b.left + w * 0.16f, b.top + h * 0.14f, b.left + w * 0.84f, b.top + h * 0.9f, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); text.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { paint.setColorFilter(filter); text.setColorFilter(filter); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** Two cards side by side when there is room, stacked otherwise. */
    private static final class TwoUp extends LinearLayout {
        TwoUp(Context context) {
            super(context);
            setBaselineAligned(false);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            boolean wide = MeasureSpec.getSize(widthSpec) >= PodUi.dp(getContext(), 640);
            setOrientation(wide ? HORIZONTAL : VERTICAL);
            int gap = PodUi.dp(getContext(), 10);  // the rule grid's own gap
            int shown = 0;  // A card hidden by a filter takes no gap
            for (int i = 0; i < getChildCount(); i++) {
                LayoutParams params = (LayoutParams) getChildAt(i).getLayoutParams();
                params.width = wide ? 0 : LayoutParams.MATCH_PARENT;
                params.weight = wide ? 1f : 0f;
                // Side by side, both cards take the taller one's height.
                params.height = wide ? LayoutParams.MATCH_PARENT : LayoutParams.WRAP_CONTENT;
                boolean first = shown == 0;
                if (getChildAt(i).getVisibility() != GONE) shown++;
                int start = wide && !first ? gap : 0;
                params.setMarginStart(start);
                // Set the resolved side too: a margin changed during measure is read before it is resolved.
                if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) { params.rightMargin = start; params.leftMargin = 0; }
                else { params.leftMargin = start; params.rightMargin = 0; }
                params.topMargin = !wide && !first ? gap / 2 : 0;
            }
            // One card left by a filter keeps its half width, at the start.
            setWeightSum(wide ? getChildCount() : -1f);
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    private LinearLayout buildDisplaySection() {
        if (groupsPage) return buildGroupsSection();
        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setTag("automation-display-section");
        section.setPadding(0, dp(10), 0, 0);
        section.addView(sectionHeading(DISPLAY_HEADING, "automation-display-heading"));
        // One card each, with its tabs in the editor: External display (Connects | Disconnects) and 3D display
        // mode (Starts | Ends).
        TwoUp row = new TwoUp(this);
        connectCard = displayCard("automation-connect-card", EXTERNAL_DISPLAY_TITLE, false);
        mode3dCard = displayCard("automation-mode3d-card", MODE3D_CARD_TITLE, true);
        row.addView(connectCard, new LinearLayout.LayoutParams(-1, -2));
        row.addView(mode3dCard, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
        rowParams.topMargin = dp(6);
        section.addView(row, rowParams);
        TextView apps = sectionHeading(APPS_HEADING, "automation-apps-heading");
        LinearLayout.LayoutParams appsParams = new LinearLayout.LayoutParams(-1, -2);
        appsParams.topMargin = dp(14);
        section.addView(apps, appsParams);
        return section;
    }

    /** The App groups page: a short intro, the count and "+ New group", then the group cards. */
    private LinearLayout buildGroupsSection() {
        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setTag("automation-groups-section");
        section.setPadding(0, dp(10), 0, 0);
        groupsIntro = PodUi.readingText(this, GROUPS_INTRO, 14, PodUi.SECONDARY);
        groupsIntro.setTag("automation-groups-intro");
        section.addView(groupsIntro, new LinearLayout.LayoutParams(-1, -2));
        groupsHeaderRow = new LinearLayout(this);
        groupsHeaderRow.setGravity(Gravity.CENTER_VERTICAL);
        groupsCount = PodUi.readingText(this, "", 13, PodUi.SECONDARY);
        groupsCount.setTag("automation-groups-count");
        groupsCount.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        groupsHeaderRow.addView(groupsCount, new LinearLayout.LayoutParams(0, -2, 1f));
        newGroupLink = PodUi.readingText(this, NEW_GROUP, 14, PodUi.CYAN);
        newGroupLink.setTag("automation-new-group");
        newGroupLink.setGravity(Gravity.CENTER_VERTICAL);
        newGroupLink.setMinHeight(dp(40));
        newGroupLink.setPaddingRelative(dp(8), 0, dp(4), 0);
        newGroupLink.setClickable(true);
        newGroupLink.setFocusable(true);
        newGroupLink.setContentDescription("New app group");
        newGroupLink.setOnClickListener(view -> openGroupEditor(null));
        PodUi.linkHover(newGroupLink);
        groupsHeaderRow.addView(newGroupLink, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
        rowParams.topMargin = dp(6);
        section.addView(groupsHeaderRow, rowParams);
        groupsBox = new GroupGrid(this);  // 1, 2 or 3 columns, as the app cards
        groupsBox.setTag("automation-groups");
        LinearLayout.LayoutParams groupsParams = new LinearLayout.LayoutParams(-1, -2);
        groupsParams.topMargin = dp(2);
        section.addView(groupsBox, groupsParams);
        // No groups yet: what they're for and one button.
        groupsEmpty = new LinearLayout(this);
        groupsEmpty.setOrientation(LinearLayout.VERTICAL);
        groupsEmpty.setGravity(Gravity.CENTER_HORIZONTAL);
        groupsEmpty.setTag("automation-groups-empty");
        groupsEmpty.setPadding(dp(20), dp(56), dp(20), dp(36));
        TextView emptyTitle = PodUi.readingText(this, GROUPS_EMPTY_TITLE, 20, PodUi.TEXT);
        emptyTitle.setTag("automation-groups-empty-title");
        emptyTitle.setGravity(Gravity.CENTER);
        emptyTitle.setAccessibilityHeading(true);
        groupsEmpty.addView(emptyTitle, new LinearLayout.LayoutParams(-1, -2));
        TextView emptyText = PodUi.readingText(this, GROUPS_EMPTY_TEXT, 14, PodUi.SECONDARY);
        emptyText.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(-1, -2);
        textParams.topMargin = dp(6);
        groupsEmpty.addView(emptyText, textParams);
        Button add = PerAppAutomationsView.addAutomationButton(this, () -> openGroupEditor(null));
        add.setText(GROUPS_NEW_BUTTON);
        add.setTag("automation-groups-empty-new");
        LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(-2, -2);
        addParams.topMargin = dp(18);
        groupsEmpty.addView(add, addParams);
        groupsEmpty.setVisibility(View.GONE);
        section.addView(groupsEmpty, new LinearLayout.LayoutParams(-1, -2));
        return section;
    }

    /** Group cards in the app cards' columns (PerAppAutomationsView: 3 from 1080 dp, 2 from 720 dp, else 1). */
    private static final class GroupGrid extends ColumnGrid {
        GroupGrid(Context context) { super(context); }

        @Override int prepareColumns(int width, int gap) {
            float density = getResources().getDisplayMetrics().density;
            return width >= 1080 * density ? 3 : width >= 720 * density ? 2 : 1;
        }
    }

    /** Opens the App groups page (another copy of this page, listing the groups). */
    private void openGroupsPage() {
        if (saving || hasUnsavedChanges() || isFinishing()) return;
        startActivity(new Intent(this, PerAppAutomationsActivity.class).putExtra(EXTRA_GROUPS, true));
    }

    /** "App groups (2) ›", on the main page's top row and its first-use page. */
    private void updateGroupsLink() {
        int count = groups.size();
        String label = GROUPS_TITLE + (count > 0 ? " (" + count + ")" : "") + " ›";
        if (groupsLink != null && !label.contentEquals(groupsLink.getText())) {
            groupsLink.setText(label);
            groupsLink.setContentDescription(GROUPS_TITLE + (count == 1 ? ", 1 group" : ", " + count + " groups"));
            groupsLink.post(this::placeGroupsLink);
        }
        page.setGroupsLabel(label);
    }

    /**
     * "App groups ›" sits in the top row when there's room, else on its own line under it. 
     * right after the count, so the left half of the row (Add automation is centred) must hold both.
     */
    private void placeGroupsLink() {
        if (groupsPage || groupsLink == null || listActionsRow == null || countRowView == null
                || listAddButton == null || resultCount == null) return;
        int width = listActionsRow.getWidth();
        if (width <= 0 || listAddButton.getWidth() <= 0) return;
        int link = (int) Math.ceil(groupsLink.getPaint().measureText(groupsLink.getText().toString()))
                + groupsLink.getPaddingStart() + groupsLink.getPaddingEnd();
        int count = (int) Math.ceil(resultCount.getPaint().measureText(resultCount.getText().toString()));
        int need = count + link + dp(6);
        boolean inline = need <= (width - listAddButton.getWidth()) / 2;
        android.view.ViewParent parent = groupsLink.getParent();
        if (inline && parent == countRowView || !inline && parent == groupsLine) return;
        if (parent instanceof android.view.ViewGroup group) group.removeView(groupsLink);
        if (inline) {
            countRowView.addView(groupsLink, new LinearLayout.LayoutParams(-2, -2));
        } else {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.setMarginStart(-dp(MANAGE_PAD_DP));  // its text starts where the count's does
            groupsLine.addView(groupsLink, params);
        }
        groupsLine.setVisibility(inline ? View.GONE : View.VISIBLE);
    }

    private TextView sectionHeading(String text, String tag) {
        TextView heading = PodUi.readingText(this, text, 13, PodUi.SECONDARY);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        heading.setLetterSpacing(0.04f);
        heading.setAccessibilityHeading(true);
        heading.setTag(tag);
        return heading;
    }

    /**
     * The External display card ({@code mode3d} false: Connects | Disconnects) or the 3D display mode card (Starts |
     * Ends): a line per tab, the newest status, one switch for all its tabs and the ⋮ menu.
     */
    private LinearLayout displayCard(String tag, String title, boolean mode3d) {
        LinearLayout card = new LinearLayout(this);
        card.setTag(tag);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPaddingRelative(dp(14), dp(10), dp(8), dp(10));
        card.setMinimumHeight(dp(72));
        card.setBackground(PodUi.interactivePageCard(12, this));
        card.setFocusable(true);
        card.setOnClickListener(view -> openDisplayCard(mode3d));
        android.widget.ImageView icon = new android.widget.ImageView(this);
        icon.setImageDrawable(mode3d ? new Mode3dGlyph(this, false) : new GlassesGlyph(this, false));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        card.addView(icon, new LinearLayout.LayoutParams(dp(34), dp(34)));
        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        TextView name = PodUi.readingText(this, title, 15, PodUi.TEXT);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        name.setTag("automation-display-title");
        labels.addView(name);
        TextView summary = PodUi.readingText(this, "", 13, PerAppAutomationsView.ACTIONS_TEXT);
        summary.setTag("automation-display-summary");
        labels.addView(summary);
        TextView status = PodUi.readingText(this, "", 12, PodUi.SECONDARY);
        status.setTag("automation-display-status");
        labels.addView(status);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(0, -2, 1f);
        labelParams.setMarginStart(dp(12));
        card.addView(labels, labelParams);
        android.widget.Switch toggle = new android.widget.Switch(this);
        toggle.setTag("automation-connect-switch");
        PodUi.styleSwitch(toggle);
        toggle.setShowText(false);
        toggle.setMinWidth(dp(48));
        toggle.setMinHeight(dp(48));
        toggle.setGravity(Gravity.CENTER);
        // The card opens its editor and lights up, except over the switch (its halo only).
        card.addView(toggle, new LinearLayout.LayoutParams(-2, -2));
        // The same menu as the app cards (Edit, Run now, Clear actions); long press opens it too.
        android.widget.ImageButton more = new android.widget.ImageButton(this);
        more.setTag("automation-connect-more");
        more.setImageResource(R.drawable.ic_more_vert);
        more.setImageTintList(PodUi.iconFeedbackTint(PodUi.SECONDARY));
        more.setBackground(PerAppAutomationsView.moreHighlight(this));  // Same highlight as the app cards
        more.setContentDescription("More options for " + title);
        more.setTooltipText("More options");
        more.setOnClickListener(view -> showDisplayCardMenu(more, mode3d));
        card.addView(more, new LinearLayout.LayoutParams(dp(36), dp(48)));
        card.setOnLongClickListener(view -> { showDisplayCardMenu(more, mode3d); return true; });
        return card;
    }

    /** A card's tabs: Connects (and Disconnects, kept apart), or Starts and Ends. */
    private static ConnectAutomation.Trigger[] cardTriggers(boolean mode3d) {
        return mode3d ? new ConnectAutomation.Trigger[]{ConnectAutomation.Trigger.MODE3D_START,
                ConnectAutomation.Trigger.MODE3D_END} : new ConnectAutomation.Trigger[]{ConnectAutomation.Trigger.CONNECT};
    }

    /** A tab's name on its card and in its editor: Connects, Starts, Ends. */
    static String tabName(ConnectAutomation.Trigger trigger) {
        return switch (trigger) {
            case MODE3D_START -> TriggerTabs.MODE3D.labels[0];
            case MODE3D_END -> TriggerTabs.MODE3D.labels[1];
            default -> TriggerTabs.DISPLAY.labels[0];
        };
    }

    /** Opens a card's editor on the tab with actions (the first one when both or neither have). */
    private void openDisplayCard(boolean mode3d) {
        if (mode3d) {
            boolean endOnly = !ConnectAutomation.configured(this, ConnectAutomation.Trigger.MODE3D_START)
                    && ConnectAutomation.configured(this, ConnectAutomation.Trigger.MODE3D_END);
            openTriggerEditor(endOnly ? ConnectAutomation.Trigger.MODE3D_END : ConnectAutomation.Trigger.MODE3D_START);
        } else if (!ConnectAutomation.configured(this, ConnectAutomation.Trigger.CONNECT)
                && DisconnectAutomation.load(this).configured()) {
            openDisconnectEditor();
        } else openConnectEditor();
    }

    private record StatusLine(String text, boolean warning) {}

    private void refreshDisplaySection() {
        if (connectCard == null) return;
        if (!connectSelected) connectRule = ConnectAutomation.modes(this, editingTrigger);
        refreshDisplayCard(false);
        refreshDisplayCard(true);
        refreshGroups();
        View apps = page.findViewWithTag("automation-apps-heading");
        if (apps != null) apps.setVisibility(anySaved ? View.VISIBLE : View.GONE);  // An empty tab keeps it
        // With display or 3D automations set, the empty list is about app automations only.
        Map<String, String> steps = IrSteps.all(this);
        boolean displaySet = DisconnectAutomation.load(this).configured() || steps.containsKey(IrSteps.disconnect());
        for (ConnectAutomation.Trigger trigger : ConnectAutomation.Trigger.values())
            displaySet |= ConnectAutomation.configured(this, trigger) || irDisplay(steps, trigger);
        hasConfiguredDisplay = displaySet;
        page.setDisplayAutomationsSet(displaySet);
    }

    /** The Disconnects tab's line: what it does (Widget Deck's preferred widget unless set otherwise). */
    private String disconnectLine(DisconnectAutomation.Rule rule) {
        String set = rule.configured() ? DisconnectAutomation.summary(rule) : null;
        boolean deck = AppPreferences.isWidgetDeckEnabled(this);
        String preferred = deck ? "Show: Preferred widget (" + AppPreferences.getPreferredHomeWidget(this).label + ")"
                : "Nothing · Widget Deck is off";
        if (set == null) return preferred;
        return rule.show() == DisconnectAutomation.SHOW_PREFERRED && deck ? set + " · " + preferred : set;
    }

    /**
     * A card's lines (a tab each: its name in white, a set name, then its actions), the newest status, the switch for
     * all its tabs and the dimming of a card set only for the other window mode.
     */
    private void refreshDisplayCard(boolean mode3d) {
        LinearLayout card = mode3d ? mode3dCard : connectCard;
        if (card == null) return;
        int tab = shownTab();
        boolean details = PerAppAutomationSettings.cardDetails(this);
        DisconnectAutomation.Rule disconnect = mode3d ? null : DisconnectAutomation.load(this);
        android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder();
        StringBuilder spoken = new StringBuilder(mode3d ? MODE3D_CARD_TITLE : EXTERNAL_DISPLAY_TITLE);
        Map<String, String> steps = IrSteps.all(this);
        boolean disconnectIr = disconnect != null && steps.containsKey(IrSteps.disconnect());
        boolean anyConfigured = disconnect != null && (disconnect.configured() || disconnectIr),
                anyOn = anyConfigured && disconnect.on();
        boolean inMode = anyConfigured, anySet = false;
        List<String> keys = new ArrayList<>();
        for (ConnectAutomation.Trigger trigger : cardTriggers(mode3d)) {
            ConnectAutomation.Modes rule = ConnectAutomation.modes(this, trigger);
            keys.add(trigger.resultKey);
            if (!rule.configured() && !irDisplay(steps, trigger)) continue;
            anyConfigured = true;
            anySet = true;
            anyOn |= rule.on();
            String summary;
            if (tab == TAB_ALL) summary = triggerSummary(rule);
            else summary = ConnectAutomation.summary(rule.in(tab == TAB_MULTI ? PerAppAutomationSettings.MULTI
                    : PerAppAutomationSettings.SINGLE), this::name);
            // Its IR button, on the list's tab.
            String ir = irDisplayText(steps, trigger, tab);
            if (ir != null && !ir.isEmpty()) summary = joinParts(summary, ir);
            if (summary != null && summary.isEmpty()) summary = null;
            inMode |= summary != null;
            String custom = AutomationNames.get(this, trigger.resultKey);
            if (!details && summary != null) {
                // Action details off: the tab's count in cyan, which opens its list.
                ActionListPopup.appendTab(text, tabName(trigger), custom, mode3d ? CARD_MODE3D : CARD_DISPLAY,
                        mode3d ? MODE3D_CARD_TITLE : EXTERNAL_DISPLAY_TITLE, displayList(trigger, rule, tab));
            } else appendCardLine(text, tabName(trigger), custom, summary != null ? summary : otherModeOnly(tab), details
                    || summary == null);
            spoken.append(". ").append(tabName(trigger)).append(custom.isEmpty() ? "" : ", " + custom)
                    .append(": ").append(summary != null ? summary : otherModeOnly(tab));
        }
        if (!anySet && (mode3d || !disconnect.configured() && !disconnectIr)) {
            // Nothing set yet: the connect or start tab says so.
            appendCardLine(text, mode3d ? TriggerTabs.MODE3D.labels[0] : TriggerTabs.DISPLAY.labels[0], "",
                    CONNECT_EMPTY, true);
            spoken.append(". ").append(CONNECT_EMPTY);
        }
        if (disconnect != null) {
            keys.add(DisconnectAutomation.RESULT_KEY);
            String line = joinParts(disconnectLine(disconnect), irPart(steps, IrSteps.disconnect()));
            boolean nothing = !disconnect.configured() && !AppPreferences.isWidgetDeckEnabled(this);
            if (!details && !nothing) {
                ActionListPopup.appendTab(text, TriggerTabs.DISPLAY.labels[1], "", CARD_DISPLAY, EXTERNAL_DISPLAY_TITLE,
                        ActionList.plain(TriggerTabs.DISPLAY.labels[1], null, ActionList.items(line)));
            } else appendCardLine(text, TriggerTabs.DISPLAY.labels[1], "", line, details || nothing);
            spoken.append(". ").append(TriggerTabs.DISPLAY.labels[1]).append(": ").append(line);
        }
        card.setAlpha(tab != TAB_ALL && anyConfigured && !inMode ? PerAppAutomationsView.DIM_ALPHA : 1f);
        TextView cardSummary = card.findViewWithTag("automation-display-summary");
        cardSummary.setText(text);
        ActionListPopup.attach(cardSummary, actionsHost);
        cardSummary.setVisibility(text.length() == 0 ? View.GONE : View.VISIBLE);
        card.setContentDescription(spoken);
        StatusLine line = cardStatus(keys, anyConfigured, anyOn);
        TextView cardLine = card.findViewWithTag("automation-display-status");
        cardLine.setText(line.text());
        cardLine.setTextColor(line.warning() ? PodUi.WARNING : PodUi.SECONDARY);
        cardLine.setVisibility(line.text().isEmpty() ? View.GONE : View.VISIBLE);
        android.widget.Switch toggle = card.findViewWithTag("automation-connect-switch");
        toggle.setOnCheckedChangeListener(null);
        toggle.setChecked(anyConfigured && anyOn);
        toggle.setEnabled(anyConfigured);
        toggle.setContentDescription(mode3d ? MODE3D_CARD_TITLE : EXTERNAL_DISPLAY_TITLE);
        toggle.setOnCheckedChangeListener((view, on) -> {
            if (!setCardOn(mode3d, on))
                Toast.makeText(this, "Couldn't change this automation. Try again.", Toast.LENGTH_SHORT).show();
            else ControlOverlayService.pushWindowLayoutPolicy(getApplicationContext());  // Its IR steps follow the switch
            // The Turned off count and a filtered list follow the switch, as for app cards.
            updateFilters();
            renderList();
        });
    }

    /** One card line: the tab's name in white, a set name, then its actions (light grey) when shown. */
    private void appendCardLine(android.text.SpannableStringBuilder text, String tab, String custom, String actions,
            boolean showActions) {
        if (text.length() > 0) text.append('\n');
        int start = text.length();
        text.append(tab.replace(' ', ' '));
        text.setSpan(new android.text.style.ForegroundColorSpan(PodUi.TEXT), start, text.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (!custom.isEmpty()) text.append(" · ").append(custom);
        if (showActions && actions != null) text.append(" · ").append(PerAppAutomationsView.styledSummary(actions));
    }

    /** Every tab of a card on or off (the card's switch), in one write. False if it couldn't be saved. */
    private boolean setCardOn(boolean mode3d, boolean on) {
        return ConnectAutomation.setCardOn(getApplicationContext(), java.util.Arrays.asList(cardTriggers(mode3d)),
                !mode3d, on);
    }

    /** A card's last line: Turned off, Not triggered yet, Last triggered, or what was skipped and why (its tabs' newest). */
    private StatusLine cardStatus(List<String> keys, boolean configured, boolean on) {
        if (!configured) return new StatusLine("", false);
        if (!on) return new StatusLine(TURNED_OFF, false);
        AutomationResults.Result newest = null;
        long kept = 0L;
        for (String key : keys) {
            AutomationResults.Result[] mine = results.get(key);
            if (mine != null) for (AutomationResults.Result result : mine)
                if (result != null && (newest == null || result.time() > newest.time())) newest = result;
            // The time Toolkit kept, when the helper (restarted by an install) has nothing newer.
            Long time = triggers.get(key);
            if (time != null) kept = Math.max(kept, time);
        }
        long now = System.currentTimeMillis();
        java.util.Locale locale = java.util.Locale.getDefault();
        if (newest != null && newest.issue() && newest.time() >= kept)
            return new StatusLine(AutomationResults.line(newest, now, locale), true);
        long last = Math.max(newest == null ? 0L : newest.time(), kept);
        if (last > 0) return new StatusLine("Last triggered " + PerAppAutomationSettings.ago(last, now, locale), false);
        return new StatusLine("Not triggered yet", false);
    }

    /**
     * The All tab's trigger summary: the actions when both modes have the same ones (Go to desktop and
     * Recenter view are Multi-window's), else each mode's ("Single-window: Show: App Drawer · Multi-window: Gesture:
     * Media"). Fan mode, the same in both, once at the end.
     */
    private String triggerSummary(ConnectAutomation.Modes modes) {
        ConnectAutomation.Rule singleRule = modes.single().withFan(PerAppAutomationSettings.UNCHANGED);
        ConnectAutomation.Rule multiRule = modes.multi().withFan(PerAppAutomationSettings.UNCHANGED);
        String single = ConnectAutomation.summary(singleRule, this::name);
        String multi = ConnectAutomation.summary(multiRule.withoutMultiOnly(), this::name);
        List<String> extras = new ArrayList<>();
        if (multiRule.desktopFirst()) extras.add(ConnectAutomation.DESKTOP_LABEL);
        if (multiRule.recenter()) extras.add(ConnectAutomation.RECENTER_LABEL);
        List<String> parts = new ArrayList<>();
        // Extra apps are Multi-window's only, so the modes never read as the same then.
        if (multiRule.apps().size() <= 1 && java.util.Objects.equals(single, multi)) {
            if (single != null) parts.add(single);
            if (!extras.isEmpty()) parts.add(EDITOR_TABS[1] + ": " + String.join(", ", extras));
        } else {
            if (single != null) parts.add(EDITOR_TABS[0] + ": " + single);
            String multiFull = ConnectAutomation.summary(multiRule, this::name);
            if (multiFull != null) parts.add(EDITOR_TABS[1] + ": " + multiFull);
        }
        if (modes.single().fanSet())
            parts.add("Fan: " + InairSettings.FAN_LABELS.get(modes.single().fan()));
        return parts.isEmpty() ? null : String.join(" \u00b7 ", parts);
    }

    // ---- Card menus and Remove all ----

    private android.widget.PopupWindow cardMenu;
    /** The open wait editor (one at a time) and its tag, so it stays open when the editor is rebuilt. */
    private WaitControl openWait;
    private String openWaitTag;

    /**
     * A small menu beside the card's ⋮ (also long press and the Menu key): a muted line naming the
     * automation, then icon rows; the last row red after a divider when {@code dangerLast}. A tap outside or Back
     * closes it, so it has no Cancel button.
     */
    private void showMenu(View anchor, String header, String[] labels, int[] glyphs, String[] tags, Runnable[] actions,
            boolean[] enabled, boolean dangerLast) {
        showMenu(anchor, header, labels, glyphs, tags, actions, enabled, null, dangerLast);
    }

    /** {@code notes} puts a smaller second line under a row (why it's greyed out); null entries for none. */
    private void showMenu(View anchor, String header, String[] labels, int[] glyphs, String[] tags, Runnable[] actions,
            boolean[] enabled, String[] notes, boolean dangerLast) {
        if (cardMenu != null && cardMenu.isShowing()) return;
        if (anchor == null || !anchor.isAttachedToWindow()) return;
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setTag("automation-card-menu");
        list.setPadding(dp(4), dp(4), dp(4), dp(4));
        list.setBackground(PodUi.roundRect(PodUi.DIALOG_FILL, PodUi.PAGE_CARD_BORDER, 12, this));
        TextView title = PodUi.readingText(this, header, 12, PodUi.SECONDARY);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setPadding(dp(12), dp(8), dp(12), dp(6));
        title.setTag("automation-menu-title");
        list.addView(title, new LinearLayout.LayoutParams(-1, -2));
        android.widget.PopupWindow popup = new android.widget.PopupWindow(list, -2, -2, true);
        for (int i = 0; i < labels.length; i++) {
            boolean danger = dangerLast && i == labels.length - 1;
            if (danger) {
                View divider = new View(this);
                divider.setBackgroundColor(PodUi.BORDER);
                LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1)));
                line.setMargins(dp(8), dp(4), dp(8), dp(4));
                list.addView(divider, line);
            }
            Runnable action = actions[i];
            TextView row = menuRow(labels[i], notes == null ? null : notes[i], glyphs[i], danger, enabled[i], () -> {
                popup.dismiss();
                action.run();
            });
            row.setTag(tags[i]);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0 && !danger) params.topMargin = dp(2);
            list.addView(row, params);
        }
        list.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int rowsNeed = 0;  // The widest row's own text, icon and padding (the title may shorten with "…")
        for (int i = 0; i < list.getChildCount(); i++) {
            if (!(list.getChildAt(i) instanceof TextView row) || row == title) continue;
            android.graphics.drawable.Drawable icon = row.getCompoundDrawablesRelative()[0];
            // A row with a note measures its label and its smaller note line separately.
            String[] lines = row.getText().toString().split("\n");
            float text = row.getPaint().measureText(lines[0]);
            for (int l = 1; l < lines.length; l++)
                text = Math.max(text, row.getPaint().measureText(lines[l]) * MENU_NOTE_SCALE);
            int width = row.getPaddingStart() + row.getPaddingEnd()
                    + (icon == null ? 0 : icon.getBounds().width() + row.getCompoundDrawablePadding())
                    + (int) Math.ceil(text);
            rowsNeed = Math.max(rowsNeed, width);
        }
        rowsNeed += list.getPaddingLeft() + list.getPaddingRight() + dp(MENU_SPARE_DP);
        int widest = Math.max(rowsNeed, Math.min(dp(320), Math.max(dp(200), list.getMeasuredWidth())));
        int room = getWindow().getDecorView().getWidth() - dp(16);
        if (room > 0) widest = Math.min(widest, room);
        popup.setWidth(widest);
        // A known height lets the menu open above a card near the bottom instead of squeezing its rows.
        list.measure(View.MeasureSpec.makeMeasureSpec(widest, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        popup.setHeight(list.getMeasuredHeight());
        popup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        popup.setOutsideTouchable(true);
        popup.setElevation(dp(6));
        popup.setOnDismissListener(() -> { if (cardMenu == popup) cardMenu = null; });
        cardMenu = popup;
        popup.showAsDropDown(anchor, 0, 0, android.view.Gravity.END);
        // A keyboard user lands on the first row; a pointer or touch leaves nothing highlighted.
        if (anchor.isFocused() || anchor.hasFocus()) list.getChildAt(1).requestFocus();
    }

    private static final int GLYPH_EDIT = 0, GLYPH_RUN = 1, GLYPH_OPEN = 2, GLYPH_REMOVE = 3, GLYPH_COPY = 4,
            GLYPH_RENAME = 5,
            GLYPH_RECENT = 6,  // A clock, for the gear's Recent runs
            GLYPH_UP = 7, GLYPH_DOWN = 8,  // Arrows, for an Open apps row's Move up / Move down
            GLYPH_LIST = 9;  // Show actions
    /** Room a card menu keeps beyond its widest row (fonts differ a little between devices). */
    static final int MENU_SPARE_DP = 12;
    /** A menu row's note line is 12 px under its 14 px label. */
    private static final float MENU_NOTE_SCALE = 12f / 14f;

    /**
     * One 48 dp menu row: a drawn icon, then the label; red for the danger row, grey when unavailable. An optional
     * smaller note line under the label says why it's unavailable.
     */
    private TextView menuRow(String label, String note, int glyph, boolean danger, boolean enabled, Runnable action) {
        TextView row = new TextView(this);
        row.setText(label);
        row.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 14f * PodUi.scale(this));
        row.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        row.setIncludeFontPadding(false);
        row.setSingleLine(true);
        row.setEllipsize(android.text.TextUtils.TruncateAt.END);  // Never cut mid-word
        if (note != null) {
            android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder(label).append("\n");
            int start = text.length();
            text.append(note);
            text.setSpan(new android.text.style.RelativeSizeSpan(MENU_NOTE_SCALE), start, text.length(),
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.setSpan(new android.text.style.TypefaceSpan("sans-serif"), start, text.length(),
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.setSpan(new android.text.style.ForegroundColorSpan(PodUi.SECONDARY), start, text.length(),
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            row.setSingleLine(false);
            row.setMaxLines(2);
            row.setText(text);
        }
        row.setGravity(android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL);
        row.setMinHeight(dp(48));
        row.setPaddingRelative(dp(12), dp(6), dp(20), dp(6));
        int color = !enabled ? PodUi.DISABLED_TEXT : danger ? PodUi.ERROR : PodUi.TEXT;
        row.setTextColor(color);
        row.setCompoundDrawablesRelative(new MenuGlyph(this, glyph,
                !enabled ? PodUi.DISABLED_TEXT : danger ? PodUi.ERROR : PodUi.SECONDARY), null, null, null);
        row.setCompoundDrawablePadding(dp(12));
        row.setBackground(PodUi.menuRowBackground(this));
        row.setDefaultFocusHighlightEnabled(false);
        row.setFocusable(true);
        row.setClickable(true);
        row.setEnabled(enabled);
        row.setOnClickListener(view -> action.run());
        return row;
    }

    /** The card menu's icons, drawn in code: a pencil, a play triangle, a box and arrow, a bin (two pages for Copy). */
    private static final class MenuGlyph extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final int kind;

        MenuGlyph(Context context, int kind, int color) {
            this.kind = kind;
            paint.setColor(color);
            paint.setStrokeWidth(1.7f * context.getResources().getDisplayMetrics().density);
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            paint.setStrokeJoin(android.graphics.Paint.Join.ROUND);
            int size = PodUi.dp(context, 18);
            setBounds(0, 0, size, size);
        }

        @Override public void draw(android.graphics.Canvas canvas) {
            android.graphics.Rect b = getBounds();
            float l = b.left, t = b.top, w = b.width(), h = b.height();
            android.graphics.Path path = new android.graphics.Path();
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            switch (kind) {
                case GLYPH_EDIT -> {
                    path.moveTo(l + w * 0.16f, t + h * 0.84f);
                    path.lineTo(l + w * 0.21f, t + h * 0.63f);
                    path.lineTo(l + w * 0.66f, t + h * 0.18f);
                    path.lineTo(l + w * 0.82f, t + h * 0.34f);
                    path.lineTo(l + w * 0.37f, t + h * 0.79f);
                    path.close();
                    path.moveTo(l + w * 0.57f, t + h * 0.27f);
                    path.lineTo(l + w * 0.73f, t + h * 0.43f);
                }
                case GLYPH_RUN -> {
                    paint.setStyle(android.graphics.Paint.Style.FILL);
                    path.moveTo(l + w * 0.26f, t + h * 0.16f);
                    path.lineTo(l + w * 0.84f, t + h * 0.5f);
                    path.lineTo(l + w * 0.26f, t + h * 0.84f);
                    path.close();
                }
                case GLYPH_OPEN -> {
                    path.moveTo(l + w * 0.46f, t + h * 0.2f);
                    path.lineTo(l + w * 0.16f, t + h * 0.2f);
                    path.lineTo(l + w * 0.16f, t + h * 0.84f);
                    path.lineTo(l + w * 0.8f, t + h * 0.84f);
                    path.lineTo(l + w * 0.8f, t + h * 0.54f);
                    path.moveTo(l + w * 0.5f, t + h * 0.5f);
                    path.lineTo(l + w * 0.86f, t + h * 0.14f);
                    path.moveTo(l + w * 0.6f, t + h * 0.14f);
                    path.lineTo(l + w * 0.86f, t + h * 0.14f);
                    path.lineTo(l + w * 0.86f, t + h * 0.4f);
                }
                case GLYPH_RENAME -> {
                    // A text field with a cursor in it.
                    float r = w * 0.08f;
                    path.addRoundRect(l + w * 0.1f, t + h * 0.3f, l + w * 0.9f, t + h * 0.7f, r, r,
                            android.graphics.Path.Direction.CW);
                    path.moveTo(l + w * 0.6f, t + h * 0.14f);
                    path.lineTo(l + w * 0.6f, t + h * 0.86f);
                    path.moveTo(l + w * 0.52f, t + h * 0.14f);
                    path.lineTo(l + w * 0.68f, t + h * 0.14f);
                    path.moveTo(l + w * 0.52f, t + h * 0.86f);
                    path.lineTo(l + w * 0.68f, t + h * 0.86f);
                }
                case GLYPH_LIST -> {
                    // Three short lines with dots: a list of actions.
                    for (float y : new float[]{0.28f, 0.5f, 0.72f}) {
                        path.addCircle(l + w * 0.2f, t + h * y, w * 0.035f, android.graphics.Path.Direction.CW);
                        path.moveTo(l + w * 0.36f, t + h * y);
                        path.lineTo(l + w * 0.84f, t + h * y);
                    }
                }
                case GLYPH_RECENT -> {
                    // A clock face with its hands.
                    path.addCircle(l + w * 0.5f, t + h * 0.5f, w * 0.36f, android.graphics.Path.Direction.CW);
                    path.moveTo(l + w * 0.5f, t + h * 0.3f);
                    path.lineTo(l + w * 0.5f, t + h * 0.5f);
                    path.lineTo(l + w * 0.64f, t + h * 0.6f);
                }
                case GLYPH_UP, GLYPH_DOWN -> {
                    float tip = kind == GLYPH_UP ? 0.16f : 0.84f, tail = kind == GLYPH_UP ? 0.84f : 0.16f;
                    float wing = kind == GLYPH_UP ? 0.28f : -0.28f;
                    path.moveTo(l + w * 0.5f, t + h * tail);
                    path.lineTo(l + w * 0.5f, t + h * tip);
                    path.moveTo(l + w * 0.22f, t + h * (tip + wing));
                    path.lineTo(l + w * 0.5f, t + h * tip);
                    path.lineTo(l + w * 0.78f, t + h * (tip + wing));
                }
                case GLYPH_COPY -> {
                    float r = w * 0.08f;
                    path.addRoundRect(l + w * 0.34f, t + h * 0.14f, l + w * 0.86f, t + h * 0.66f, r, r,
                            android.graphics.Path.Direction.CW);
                    path.moveTo(l + w * 0.24f, t + h * 0.34f);
                    path.lineTo(l + w * 0.14f, t + h * 0.34f);
                    path.lineTo(l + w * 0.14f, t + h * 0.86f);
                    path.lineTo(l + w * 0.66f, t + h * 0.86f);
                    path.lineTo(l + w * 0.66f, t + h * 0.76f);
                }
                default -> {
                    path.moveTo(l + w * 0.16f, t + h * 0.26f);
                    path.lineTo(l + w * 0.84f, t + h * 0.26f);
                    path.moveTo(l + w * 0.39f, t + h * 0.26f);
                    path.lineTo(l + w * 0.42f, t + h * 0.14f);
                    path.lineTo(l + w * 0.58f, t + h * 0.14f);
                    path.lineTo(l + w * 0.61f, t + h * 0.26f);
                    path.moveTo(l + w * 0.25f, t + h * 0.26f);
                    path.lineTo(l + w * 0.3f, t + h * 0.86f);
                    path.lineTo(l + w * 0.7f, t + h * 0.86f);
                    path.lineTo(l + w * 0.75f, t + h * 0.26f);
                    path.moveTo(l + w * 0.43f, t + h * 0.42f);
                    path.lineTo(l + w * 0.43f, t + h * 0.7f);
                    path.moveTo(l + w * 0.57f, t + h * 0.42f);
                    path.lineTo(l + w * 0.57f, t + h * 0.7f);
                }
            }
            canvas.drawPath(path, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    private void showRuleMenu(View anchor, String pkg) {
        if (saving || hasUnsavedChanges()) return;
        PerAppAutomationSettings.Rule rule = rules.getOrDefault(pkg, PerAppAutomationSettings.DEFAULT);
        boolean open = !openAppsKnown || openApps.contains(pkg);
        boolean runnable = rule.configured() && !getPackageName().equals(pkg) && !offApps.contains(pkg);
        // Greyed out, with a note, while INAIR's window mode has nothing set for it (with its group's).
        PerAppAutomationSettings.Rule merged = runRule(pkg, rule, AutomationGroups.groupOf(this, pkg, groups),
                AutomationGroups.skips(this, pkg));
        boolean inMode = runsInMode(currentRuleMode(), merged);
        // Or, with actions on both tabs, which ones it runs.
        String runNote = runnable && !inMode ? AutomationPicker.modeNote(windowMode)
                : runnable ? runsNote(currentRuleMode(), merged) : null;
        runnable = runnable && inMode;
        // Leave group, for an app picked into a group by hand (a Smart folder's app follows the folder).
        AutomationGroups.Group group = null;
        for (AutomationGroups.Group candidate : groups) if (candidate.apps().contains(pkg)) group = candidate;
        AutomationGroups.Group leaving = group;
        // Show actions: the card's lists for the D-pad and screen readers (pointing or tapping a count opens one).
        PerAppAutomationSettings.Rule visible = hasFan ? rule : rule.withFan(PerAppAutomationSettings.UNCHANGED)
                .withCloses(withoutCloseFan(rule.closes()));
        List<ActionList> lists = visible.configured() ? appLists(pkg, visible, hasFan, shownTab()) : List.of();
        boolean anyActions = false;
        for (ActionList list : lists) anyActions |= !list.empty();
        String cardTitle = AutomationNames.orElse(this, pkg, name(pkg));
        Runnable show = () -> { if (boundTo(anchor, pkg)) showCardActions(anchor, pkg, cardTitle, lists); };
        if (leaving != null) {
            showMenu(anchor, AutomationNames.orElse(this, pkg, "When " + name(pkg) + " opens"),
                    new String[]{"Edit", ActionListPopup.SHOW_ACTIONS, nameAction(AutomationNames.get(this, pkg)),
                            open ? RUN_NOW : OPEN_APP, COPY_RULE, LEAVE_GROUP, "Remove automation"},
                    new int[]{GLYPH_EDIT, GLYPH_LIST, GLYPH_RENAME, open ? GLYPH_RUN : GLYPH_OPEN, GLYPH_COPY, GLYPH_REMOVE,
                            GLYPH_REMOVE},
                    new String[]{"automation-menu-edit", "automation-menu-show-actions", "automation-menu-rename",
                            "automation-menu-run", "automation-menu-copy", "automation-menu-leave-group",
                            "automation-menu-remove"},
                    new Runnable[]{() -> switchApp(pkg), show, () -> renameFromCard(pkg), () -> runRuleNow(pkg),
                            () -> copyRule(pkg), () -> leaveGroup(pkg, leaving), () -> confirmRemoveFromCard(pkg, rule)},
                    new boolean[]{true, anyActions, rule.configured(), runnable, rule.configured(), true, true},
                    new String[]{null, null, null, runNote, null, null, null}, true);
            return;
        }
        // "Name this automation" until it has a name, then "Rename automation" (as the gear menu).
        showMenu(anchor, AutomationNames.orElse(this, pkg, "When " + name(pkg) + " opens"),
                new String[]{"Edit", ActionListPopup.SHOW_ACTIONS, nameAction(AutomationNames.get(this, pkg)),
                        open ? RUN_NOW : OPEN_APP, COPY_RULE, "Remove automation"},
                new int[]{GLYPH_EDIT, GLYPH_LIST, GLYPH_RENAME, open ? GLYPH_RUN : GLYPH_OPEN, GLYPH_COPY, GLYPH_REMOVE},
                new String[]{"automation-menu-edit", "automation-menu-show-actions", "automation-menu-rename",
                        "automation-menu-run", "automation-menu-copy", "automation-menu-remove"},
                new Runnable[]{() -> switchApp(pkg), show, () -> renameFromCard(pkg), () -> runRuleNow(pkg),
                        () -> copyRule(pkg), () -> confirmRemoveFromCard(pkg, rule)},
                new boolean[]{true, anyActions, rule.configured(), runnable, rule.configured(), true},
                new String[]{null, null, null, runNote, null, null}, true);
    }

    static final String COPY_RULE = "Copy to another app";

    /** Copy a saved rule to another app, keeping only what that app's editor offers. */
    private void copyRule(String pkg) {
        if (saving || hasUnsavedChanges()) return;
        PerAppAutomationSettings.Rule source = rules.get(pkg);
        if (source == null || !source.configured()) return;
        hideKeyboard();
        LauncherAppPicker.show(this, "Copy " + name(pkg) + "'s automation to", null, PackageManager.MATCH_ALL,
                appAccessChoices(), automationNotes(rules), target -> {
                    if (target.equals(pkg)) {
                        Toast.makeText(this, "Choose a different app", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    PerAppAutomationSettings.Rule existing = rules.get(target);
                    // A copied Silent or Off fan mode asks first, as saving does.
                    Runnable copy = () -> confirmFan(PerAppAutomationSettings.adaptForApp(source, target,
                                    getPackageName()), existing == null ? PerAppAutomationSettings.DEFAULT : existing,
                            "Copy", () -> { }, () -> copyRuleTo(pkg, source, target));
                    if (existing == null || !existing.configured()) {
                        copy.run();
                        return;
                    }
                    ToolkitDialog.builder(this).setTitle("Replace " + name(target) + "'s automation?")
                            .setMessage("Its rules are replaced with " + name(pkg) + "'s.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Replace", (dialog, which) -> copy.run()).show();
                });
    }

    private void copyRuleTo(String from, PerAppAutomationSettings.Rule source, String target) {
        if (saving) return;
        PerAppAutomationSettings.Rule before = rules.getOrDefault(target, PerAppAutomationSettings.DEFAULT);
        PerAppAutomationSettings.Rule copy = PerAppAutomationSettings.adaptForApp(source, target, getPackageName());
        if (!copy.configured()) {
            Toast.makeText(this, "None of these actions apply to " + name(target), Toast.LENGTH_LONG).show();
            return;
        }
        boolean trimmed = !copy.equals(source);
        int[] leave = GestureLeave.effective(copy, GestureLeave.get(this, from));  // Its leave choices too
        saving = true;
        new Thread(() -> {
            boolean ok;
            try {
                ok = GestureLeave.set(getApplicationContext(), target, leave[0], leave[1])
                        && PerAppAutomationSettings.save(getApplicationContext(), target, before, copy);
            }
            catch (RuntimeException unavailable) { ok = false; }
            boolean stored = ok;
            runOnUiThread(() -> {
                saving = false;
                if (isDestroyed()) return;
                rules = PerAppAutomationSettings.load(this);
                loadRuleState();
                if (!stored) {
                    renderList();
                    Toast.makeText(this, "Couldn't copy the automation. Try again.", Toast.LENGTH_SHORT).show();
                    return;
                }
                selectApp(target, null);
                Toast.makeText(this, trimmed
                        ? "Copied to " + name(target) + ". Actions that app can't use were left out."
                        : "Copied to " + name(target), Toast.LENGTH_LONG).show();
            });
        }, "copy-automation").start();
    }

    /**
     * A display card's ⋮ menu: Edit, Rename (the External display card's Connects tab), Run now for each tab that
     * can run (Disconnects runs on its own), and Clear actions for all its tabs.
     */
    private void showDisplayCardMenu(View anchor, boolean mode3d) {
        if (saving || hasUnsavedChanges()) return;
        ConnectAutomation.Trigger[] triggers = cardTriggers(mode3d);
        List<String> labels = new ArrayList<>();
        List<Integer> glyphs = new ArrayList<>();
        List<String> tags = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        List<Boolean> enabled = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        labels.add("Edit");
        glyphs.add(GLYPH_EDIT);
        tags.add("automation-menu-edit");
        actions.add(() -> openDisplayCard(mode3d));
        enabled.add(true);
        notes.add(null);
        // Show actions: the card's lists for the D-pad and screen readers.
        List<ActionList> lists = displayCardLists(mode3d);
        labels.add(ActionListPopup.SHOW_ACTIONS);
        glyphs.add(GLYPH_LIST);
        tags.add("automation-menu-show-actions");
        actions.add(() -> showCardActions(anchor, mode3d ? CARD_MODE3D : CARD_DISPLAY,
                mode3d ? MODE3D_CARD_TITLE : EXTERNAL_DISPLAY_TITLE, lists));
        enabled.add(!lists.isEmpty());
        notes.add(null);
        boolean anyConfigured = !mode3d && DisconnectAutomation.load(this).configured();
        if (!mode3d) {
            ConnectAutomation.Trigger trigger = ConnectAutomation.Trigger.CONNECT;
            boolean set = ConnectAutomation.configured(this, trigger);
            labels.add(nameAction(AutomationNames.get(this, trigger.resultKey)));
            glyphs.add(GLYPH_RENAME);
            tags.add("automation-menu-rename");
            actions.add(() -> renameFromCard(trigger.resultKey));
            enabled.add(set);
            notes.add(null);
        }
        for (ConnectAutomation.Trigger trigger : triggers) {
            ConnectAutomation.Modes rule = ConnectAutomation.modes(this, trigger);
            anyConfigured |= rule.configured();
            // Run now greyed out, with a note, while INAIR's window mode has nothing set for this tab.
            boolean inMode = runsInMode(currentRuleMode(), rule);
            labels.add(mode3d ? RUN_NOW + " · " + tabName(trigger) : RUN_NOW);
            glyphs.add(GLYPH_RUN);
            tags.add(mode3d ? "automation-menu-run-" + (trigger == ConnectAutomation.Trigger.MODE3D_END ? "end" : "start")
                    : "automation-menu-run");
            actions.add(() -> {
                editingTrigger = trigger;
                connectRule = ConnectAutomation.modes(this, trigger);
                runConnect();
            });
            enabled.add(rule.configured() && rule.on() && inMode);
            notes.add(rule.configured() && rule.on() && !inMode ? AutomationPicker.modeNote(windowMode)
                    : rule.configured() && rule.on() ? runsNote(currentRuleMode(), rule) : null);
        }
        labels.add("Clear actions");
        glyphs.add(GLYPH_REMOVE);
        tags.add("automation-menu-clear");
        actions.add(() -> ToolkitDialog.builder(this)
                .setTitle("Clear these actions?")
                .setMessage(mode3d ? "Nothing will happen when 3D display mode starts or ends."
                        : "Nothing will happen when an external display connects, and Widget Deck's preferred widget "
                                + "shows when it disconnects.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Clear", (d, w) -> {
                    if (!clearCard(mode3d))
                        Toast.makeText(this, "Couldn't change this automation. Try again.", Toast.LENGTH_SHORT).show();
                    refreshDisplaySection();
                }).show());
        enabled.add(anyConfigured);
        notes.add(null);
        int[] glyphArray = glyphs.stream().mapToInt(Integer::intValue).toArray();
        boolean[] enabledArray = new boolean[enabled.size()];
        for (int i = 0; i < enabledArray.length; i++) enabledArray[i] = enabled.get(i);
        showMenu(anchor, mode3d ? MODE3D_CARD_TITLE : AutomationNames.orElse(this,
                        ConnectAutomation.Trigger.CONNECT.resultKey, EXTERNAL_DISPLAY_TITLE),
                labels.toArray(new String[0]), glyphArray, tags.toArray(new String[0]), actions.toArray(new Runnable[0]),
                enabledArray, notes.toArray(new String[0]), true);
    }

    /**
     * Clear actions on a card: every tab's actions and names, the Disconnects tab's too (the on/off choices stay), in
     * one write.
     */
    private boolean clearCard(boolean mode3d) {
        Context app = getApplicationContext();
        ConnectAutomation.Trigger[] triggers = cardTriggers(mode3d);
        boolean ok = ConnectAutomation.clearCard(app, java.util.Arrays.asList(triggers), !mode3d);
        if (ok) for (ConnectAutomation.Trigger trigger : triggers)
            PerAppAutomationSettings.forgetLastTriggered(app, trigger.resultKey);
        if (ok) {
            Map<String, String> irChanges = new java.util.HashMap<>();
            for (ConnectAutomation.Trigger trigger : triggers)
                for (int mode : IR_MODES) irChanges.put(IrSteps.display(trigger, mode), "");
            if (!mode3d) irChanges.put(IrSteps.disconnect(), "");
            ok = IrSteps.apply(app, irChanges);
            if (ok) ControlOverlayService.pushWindowLayoutPolicy(app);
        }
        return ok;
    }

    /** Run now from a card: the saved rule, as the editor's Run now does. */
    private void runRuleNow(String pkg) {
        if (testing) return;
        testing = true;
        PrivilegeBridge.get(this).testAutomation(pkg, outcome -> {
            testing = false;
            if (isFinishing() || isDestroyed()) return;
            String message = switch (outcome) {
                case AutomationResults.TEST_RAN -> "Ran " + name(pkg) + "'s automation. Open it to see each result.";
                case AutomationResults.TEST_OTHER_MODE -> otherModeMessage();
                case AutomationResults.TEST_STILL_RUNNING -> STILL_RUNNING_MESSAGE;
                case AutomationResults.TEST_NOTHING -> "Gesture and fan rules follow focus. Switch to the app to check them.";
                case AutomationResults.TEST_NOT_OPEN -> openForTest(pkg);
                default -> "Run now needs Toolkit's controls running with Shizuku or Root.";
            };
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
            readResults();
            refreshOpenApps();
        });
    }

    private void confirmRemoveFromCard(String pkg, PerAppAutomationSettings.Rule rule) {
        ToolkitDialog.builder(this).setTitle("Remove automation for " + name(pkg) + "?")
                .setMessage("This clears this app's automation rules.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove", (dialog, which) -> {
                    saving = true;
                    new Thread(() -> {
                        boolean ok;
                        try { ok = PerAppAutomationSettings.remove(getApplicationContext(), pkg, rule); }
                        catch (RuntimeException unavailable) { ok = false; }
                        boolean stored = ok;
                        runOnUiThread(() -> {
                            saving = false;
                            if (isDestroyed()) return;
                            rules = PerAppAutomationSettings.load(this);
                            loadRuleState();
                            renderList();
                            Toast.makeText(this, stored ? "Automation removed" : "Could not remove the automation",
                                    Toast.LENGTH_SHORT).show();
                        });
                    }, "remove-automation").start();
                }).show();
    }

    /** App rules and the display triggers that have actions. */
    private int automationCount() {
        int count = configuredPackages().size();
        for (ConnectAutomation.Trigger trigger : ConnectAutomation.Trigger.values())
            if (ConnectAutomation.configured(this, trigger)) count++;
        if (DisconnectAutomation.load(this).configured()) count++;
        return count + AutomationGroups.load(this).size();  // And the groups
    }

    // ---- Recent runs ----

    static final String RECENT_RUNS = "Recent runs";
    private static final int RECENT_LIMIT = 40;

    /** One action's latest result, for the Recent runs list. */
    record RecentRun(String key, int action, AutomationResults.Result result) {}

    /** Newest first, at most {@code limit}: every app's and trigger's latest result per action. */
    static List<RecentRun> recentRuns(Map<String, AutomationResults.Result[]> results, int limit) {
        List<RecentRun> runs = new ArrayList<>();
        if (results != null) for (Map.Entry<String, AutomationResults.Result[]> entry : results.entrySet()) {
            AutomationResults.Result[] actions = entry.getValue();
            if (actions == null) continue;
            for (int action = 0; action < actions.length; action++)
                if (actions[action] != null) runs.add(new RecentRun(entry.getKey(), action, actions[action]));
        }
        runs.sort((a, b) -> Long.compare(b.result().time(), a.result().time()));
        return runs.size() > limit ? new ArrayList<>(runs.subList(0, limit)) : runs;
    }

    /** "Notes · Window layout", "When 3D display mode starts · Show". */
    private String recentTitle(RecentRun run) {
        if (DisconnectAutomation.RESULT_KEY.equals(run.key())) {
            String action = run.action() == DisconnectAutomation.RESULT_CLOSE ? DisconnectAutomation.CLOSE_LABEL
                    : AutomationResults.actionName(run.action());
            return DISCONNECT_TITLE + " · " + action;
        }
        String group = AutomationGroups.closeId(run.key());
        if (group != null) {
            AutomationGroups.Group found = AutomationGroups.find(groups, group);
            String name = found != null ? found.name() : "App group";
            return name + " · " + AutomationResults.actionName(run.action());
        }
        ConnectAutomation.Trigger trigger = ConnectAutomation.Trigger.forResultKey(run.key());
        if (trigger != null) {
            String action = run.action() == ConnectAutomation.RESULT_OPEN ? SHOW_LABEL
                    : run.action() == ConnectAutomation.RESULT_APP ? "Open an app"
                    : run.action() == ConnectAutomation.RESULT_DESKTOP ? ConnectAutomation.DESKTOP_LABEL
                    : run.action() == ConnectAutomation.RESULT_RECENTER ? ConnectAutomation.RECENTER_LABEL
                    : run.action() == ConnectAutomation.RESULT_FAN ? "Fan mode"
                    : run.action() == AutomationResults.IR || run.action() == AutomationResults.AI3D
                    ? AutomationResults.actionName(run.action())
                    : run.action() == AutomationResults.WAITED ? AutomationResults.actionName(AutomationResults.WAITED)
                    : run.action() == AutomationResults.RUN ? AutomationResults.actionName(AutomationResults.RUN)
                    : "Gesture mode";
            return AutomationNames.orElse(this, run.key(), trigger.title) + " · " + action;  // Its name if named
        }
        return AutomationNames.orElse(this, run.key(), name(run.key())) + " · "
                + AutomationResults.actionName(run.action());
    }

    private String recentDetail(RecentRun run, long now) {
        // How long a trigger waited, and for what ("Waited 2 min for INAIR or an app window to have focus").
        if (run.action() == AutomationResults.WAITED)
            return AutomationResults.waitedLine(run.result(), now, java.util.Locale.getDefault());
        return AutomationResults.line(run.result(), now, java.util.Locale.getDefault());
    }

    private void showRecentRuns() {
        showRecentRuns(null, null);
    }

    /** One automation's Recent runs (the gear menu's), or everyone's with {@code keys} null. */
    static Map<String, AutomationResults.Result[]> onlyKeys(Map<String, AutomationResults.Result[]> results,
            java.util.Set<String> keys) {
        if (results == null || keys == null) return results;
        Map<String, AutomationResults.Result[]> out = new java.util.HashMap<>();
        for (String key : keys) if (results.containsKey(key)) out.put(key, results.get(key));
        return out;
    }

    private void showRecentRuns(java.util.Set<String> keys, String name) {
        if (saving) return;
        PrivilegeBridge.get(this).readAutomationHistory(history -> {
            if (isFinishing() || isDestroyed()) return;
            if (history == null) {
                showLatestActions(keys, name);
                return;
            }
            readResults();  // Keep the card and editor result lines current as before.
            showRunHistory(keys, name, history);
        });
    }

    void showRunHistory(java.util.Set<String> keys, String name, List<AutomationHistory.Run> history) {
        ToolkitScrollView scroll = new ToolkitScrollView(this);
        scroll.setAdaptiveRailGutter(true);
        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setTag("automation-recent-list");
        rows.setPadding(dp(24), 0, dp(24), dp(8));
        scroll.addView(rows);
        long now = System.currentTimeMillis();
        java.text.DateFormat time = android.text.format.DateFormat.getTimeFormat(this);
        for (var run : history) {
            if (keys != null && !keys.contains(run.key())) continue;
            var steps = run.steps();
            if (steps.isEmpty()) continue;
            if (rows.getChildCount() > 0) gearDivider(rows);
            LinearLayout group = new LinearLayout(this);
            group.setTag("automation-recent-row");
            group.setOrientation(LinearLayout.VERTICAL);
            group.setMinimumHeight(dp(48));
            group.setPadding(0, dp(10), 0, dp(10));
            group.setFocusable(true);
            var first = steps.get(0);
            String title = recentTitle(new RecentRun(first.key(), first.action(), first.result()));
            int cut = title.lastIndexOf(" · ");
            if (cut > 0) title = title.substring(0, cut);
            String count = steps.size() == 1 ? "1 result" : steps.size() + " results";
            TextView header = PodUi.readingText(this, title + "  ·  " + time.format(new java.util.Date(first.result().time()))
                    + "  ·  " + count, 14, PodUi.TEXT);
            header.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            androidx.core.view.ViewCompat.setAccessibilityHeading(header, true);
            group.addView(header);
            for (var step : steps) {
                RecentRun item = new RecentRun(step.key(), step.action(), step.result());
                String label = recentTitle(item);
                int start = label.lastIndexOf(" · ");
                String action = start < 0 ? label : label.substring(start + 3);
                String detail = item.action() == AutomationResults.WAITED ? recentDetail(item, now)
                        : action + "  ·  " + recentDetail(item, now);
                TextView line = PodUi.readingText(this, detail, 13,
                        item.result().issue() ? PodUi.WARNING : PodUi.SECONDARY);
                line.setPadding(0, dp(5), 0, 0);
                group.addView(line);
            }
            rows.addView(group, new LinearLayout.LayoutParams(-1, -2));
        }
        if (rows.getChildCount() == 0) {
            TextView empty = PodUi.readingText(this, "No results yet in this session.", 14, PodUi.SECONDARY);
            empty.setTag("automation-recent-empty");
            rows.addView(empty);
        }
        TextView foot = PodUi.readingText(this, "Up to 40 recent runs, newest activity first. Independent changes appear separately. History clears when Toolkit’s controls stop.", 12, PodUi.SECONDARY);
        foot.setPadding(0, dp(8), 0, 0);
        rows.addView(foot);
        ToolkitDialog.builder(this).setTitle(name == null ? RECENT_RUNS : RECENT_RUNS + " · " + name)
                .setView(scroll).setPositiveButton("Done", null).show();
    }

    private void showLatestActions(java.util.Set<String> keys, String name) {
        PrivilegeBridge.get(this).readAutomationResults(reported -> {
            if (isFinishing() || isDestroyed()) return;
            if (reported != null && !sameResults(reported, results)) {
                results = reported;
                indexedRules = null;
                renderList();
                syncRows();
            }
            ToolkitScrollView scroll = new ToolkitScrollView(this);
            scroll.setAdaptiveRailGutter(true);
            LinearLayout rows = new LinearLayout(this);
            rows.setOrientation(LinearLayout.VERTICAL);
            rows.setTag("automation-recent-list");
            rows.setPadding(dp(24), 0, dp(24), dp(8));
            scroll.addView(rows);
            // Without a helper answer, the results this page last read (they may be a little old).
            List<RecentRun> runs = recentRuns(onlyKeys(reported != null ? reported : results, keys), RECENT_LIMIT);
            long now = System.currentTimeMillis();
            if (runs.isEmpty()) {
                TextView empty = PodUi.readingText(this, reported == null
                        ? "Recent runs need Toolkit's controls running with Shizuku or Root."
                        : keys != null ? "This automation hasn't run yet. Its latest results show here until the "
                                + "Pod restarts or Toolkit's controls stop."
                        : "Nothing has run yet. Each automation's latest result shows here until the Pod restarts "
                                + "or Toolkit's controls stop.", 14, PodUi.SECONDARY);
                empty.setTag("automation-recent-empty");
                empty.setPadding(0, dp(4), 0, dp(4));
                rows.addView(empty);
            }
            for (RecentRun run : runs) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setTag("automation-recent-row");
                row.setPadding(0, dp(6), 0, dp(6));
                row.setMinimumHeight(dp(48));
                row.setFocusable(true);
                TextView title = PodUi.readingText(this, recentTitle(run), 14, PodUi.TEXT);
                title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                row.addView(title);
                TextView detail = PodUi.readingText(this, recentDetail(run, now), 13,
                        run.result().issue() ? PodUi.WARNING : PodUi.SECONDARY);
                row.addView(detail);
                rows.addView(row, new LinearLayout.LayoutParams(-1, -2));
            }
            if (!runs.isEmpty()) {
                TextView foot = PodUi.readingText(this, "Showing only the last known result per action. Full run history is unavailable. Kept until "
                        + "the Pod restarts or Toolkit's controls stop.", 12, PodUi.SECONDARY);
                foot.setPadding(0, dp(8), 0, 0);
                rows.addView(foot);
            }
            ToolkitDialog.builder(this).setTitle(name == null ? RECENT_RUNS : RECENT_RUNS + " · " + name)
                    .setView(scroll).setPositiveButton("Done", null).show();
        });
    }

    /** Remove all automations (Manage defaults): every app rule and the external display actions; defaults stay. */
    private void confirmRemoveAll() {
        int count = automationCount();
        ToolkitDialog.builder(this).setTitle("Remove all " + count + (count == 1 ? " automation?" : " automations?"))
                .setMessage("Removes every app automation, every app group and the external display (connects and "
                        + "disconnects) and 3D display mode actions. Manage defaults keep "
                        + "their settings, and Toolkit's own window keeps its default layout. This can't be undone; "
                        + "Settings › Backup & restore can save a copy first.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove all", (dialog, which) -> {
                    boolean ok = PerAppAutomationSettings.removeAll(getApplicationContext())
                            & AutomationNames.removeAll(getApplicationContext())  // And every name
                            & AutomationGroups.removeAll(getApplicationContext());  // And every group
                    for (ConnectAutomation.Trigger trigger : ConnectAutomation.Trigger.values())
                        ok &= ConnectAutomation.save(getApplicationContext(), trigger, ConnectAutomation.DEFAULT);
                    ok &= DisconnectAutomation.clear(getApplicationContext());  // And the Disconnects tab
                    reloadSavedRules(ok);
                    refreshDisplaySection();
                    if (ok) Toast.makeText(this, "All automations removed", Toast.LENGTH_SHORT).show();
                }).show();
    }

    private void saveCurrent() {
        if (editingGroup != null) saveGroup();
        else if (connectSelected) saveConnect(connectDraft);
        else save(draft);
    }

    private static CharSequence depthHelp(boolean fullscreenNote) {
        String text = (fullscreenNote ? AI3D_NOTE + "\n" : "") + Ai3dRules.DEPTH_LABEL + " " + Ai3dRules.DEPTH_HELP;
        return emphasize(text, Ai3dRules.DEPTH_LABEL);
    }

    private void openConnectEditor() {
        openTriggerEditor(ConnectAutomation.Trigger.CONNECT);
    }

    private void openTriggerEditor(ConnectAutomation.Trigger trigger) {
        if (saving || hasUnsavedChanges()) return;
        hideKeyboard();
        selectedPackage = savedPackage = null;
        draft = saved = PerAppAutomationSettings.DEFAULT;
        editingTrigger = trigger;
        connectRule = ConnectAutomation.modes(this, trigger);
        editMode = openingMode(null, connectRule.in(PerAppAutomationSettings.SINGLE).configured(),
                connectRule.in(PerAppAutomationSettings.MULTI).configured());
        connectDraft = connectRule;
        nameSaved = nameDraft = AutomationNames.get(this, trigger.resultKey);
        leaveSaved = new int[]{GestureLeave.EARLIER, GestureLeave.EARLIER};  // An app automation's choice
        leaveDraft = leaveSaved.clone();
        letFinishSaved = letFinishDraft = ConnectAutomation.letFinish(this, trigger);
        atBootSaved = atBootDraft = trigger == ConnectAutomation.Trigger.CONNECT && ConnectAutomation.atBoot(this);
        disconnectSaved = disconnectDraft = DisconnectAutomation.load(this);
        disconnectTab = false;
        ConnectAutomation.Trigger sibling = siblingTrigger(trigger);
        otherTriggerTab = sibling == null ? null : savedTriggerTab(sibling);
        connectSelected = true;
        renderList();
        renderEditor(null);
    }

    /** The External display editor on its Disconnects tab. */
    private void openDisconnectEditor() {
        if (saving || hasUnsavedChanges()) return;
        openTriggerEditor(ConnectAutomation.Trigger.CONNECT);
        if (!connectSelected) return;
        disconnectTab = true;
        renderEditor(null);
    }

    /** A card's other tab: the 3D card's Starts | Ends (the External display card's is Disconnects). */
    static ConnectAutomation.Trigger siblingTrigger(ConnectAutomation.Trigger trigger) {
        return trigger == ConnectAutomation.Trigger.MODE3D_START ? ConnectAutomation.Trigger.MODE3D_END
                : trigger == ConnectAutomation.Trigger.MODE3D_END ? ConnectAutomation.Trigger.MODE3D_START : null;
    }

    private TriggerTabState savedTriggerTab(ConnectAutomation.Trigger trigger) {
        ConnectAutomation.Modes modes = ConnectAutomation.modes(this, trigger);
        String name = AutomationNames.get(this, trigger.resultKey);
        boolean letFinish = ConnectAutomation.letFinish(this, trigger);
        return new TriggerTabState(trigger, modes, modes, name, name, letFinish, letFinish);
    }

    /** Shows the 3D card's other tab, keeping this one's unsaved changes for Save. */
    private void switchTriggerTab() {
        TriggerTabState next = otherTriggerTab;
        if (next == null || saving) return;
        otherTriggerTab = new TriggerTabState(editingTrigger, connectRule, connectDraft, nameSaved, nameDraft,
                letFinishSaved, letFinishDraft);
        editingTrigger = next.trigger();
        connectRule = next.saved();
        connectDraft = next.draft();
        nameSaved = next.nameSaved();
        nameDraft = next.nameDraft();
        letFinishSaved = next.letFinishSaved();
        letFinishDraft = next.letFinishDraft();
        openWait = null;  // a wait editor belongs to the tab it was opened on
        openWaitTag = null;
        renderEditor(null);
    }

    private void closeConnectEditor() {
        connectSelected = false;
        connectDraft = connectRule;
        disconnectDraft = disconnectSaved;
        disconnectTab = false;
        otherTriggerTab = null;
        nameSaved = nameDraft = "";
        letFinishSaved = letFinishDraft = atBootSaved = atBootDraft = false;
        renderEditor(null);
        renderList();
    }

    /**
     * The External display editor's Disconnects tab: Show on the Pod (right away), then Close the apps that were on the
     * glasses after a wait. Its own draft; Save keeps both tabs' changes.
     */
    private void renderDisconnectEditor() {
        testButton = null;
        runHint = null;
        DisconnectAutomation.Rule shown = disconnectDraft;
        LinearLayout card = page.editorCard();
        TextView title = PodUi.readingText(this, DISCONNECT_TITLE, 20, PodUi.TEXT);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setTag("automation-connect-trigger");
        title.setPaddingRelative(dp(EDITOR_TEXT_INSET), dp(10), dp(EDITOR_TEXT_INSET), 0);
        addTitleRow(card, title, true);
        // No name or gear on this tab (the gear's choices are the Connects tab's); its space stays, so the
        // tabs don't move when switching.
        View gear = card.findViewWithTag("automation-gear");
        if (gear != null) gear.setVisibility(View.INVISIBLE);
        TextView subtitle = PodUi.readingText(this, DISCONNECT_SUBTITLE, 13, PodUi.SECONDARY);
        subtitle.setPaddingRelative(dp(EDITOR_TEXT_INSET), dp(2), dp(EDITOR_TEXT_INSET), dp(4));
        card.addView(subtitle);
        addModeTabs(card, false, "", () -> {});
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.VERTICAL);
        actions.setTag("automation-disconnect-actions");
        card.addView(actions, new LinearLayout.LayoutParams(-1, -2));
        boolean[] first = {true};

        // Show on the Pod: Widget Deck's preferred widget (as before), another widget page, or nothing.
        LinearLayout showBlock = triggerBlock(actions, "disconnect-show", first);
        PhraseRow showRow = new PhraseRow(this);
        showRow.setPaddingRelative(dp(EDITOR_ACTION_INDENT), 0, 0, 0);
        showBlock.addView(showRow, new LinearLayout.LayoutParams(-2, -2));
        TextView showLabel = phraseLabel(DisconnectAutomation.SHOW_LABEL, 0);
        showLabel.setTextColor(PodUi.TEXT);
        LinearLayout showPhrase = phrase(showLabel, showRow);
        boolean deck = AppPreferences.isWidgetDeckEnabled(this);
        List<Integer> values = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        values.add(DisconnectAutomation.SHOW_PREFERRED);
        labels.add("Preferred widget (" + AppPreferences.getPreferredHomeWidget(this).label + ")");
        for (AppPreferences.WidgetPage page : AppPreferences.getWidgetPageOrder(this)) {
            if (page == null || !WidgetPages.isDeckPage(page.id) || values.contains(page.id)) continue;
            boolean enabled = AppPreferences.isWidgetPageEnabled(this, page);
            if (!enabled && page.id != shown.show()) continue;  // a turned-off page only while it's the choice
            values.add(page.id);
            labels.add(enabled ? page.label : page.label + " (turned off in Widget Deck)");
        }
        if (shown.show() >= 0 && !values.contains(shown.show())) {
            values.add(shown.show());
            labels.add(DisconnectAutomation.showLabel(shown.show()));
        }
        values.add(DisconnectAutomation.SHOW_NOTHING);
        labels.add("Nothing");
        int showIndex = Math.max(0, values.indexOf(shown.show()));
        inlineOption(showPhrase, DisconnectAutomation.SHOW_LABEL, labels.toArray(new String[0]), showIndex, 0, index -> {
            disconnectDraft = disconnectDraft.withShow(values.get(index));
            renderEditor(null);
        }).setTag("automation-disconnect-show");
        if (!deck && shown.show() != DisconnectAutomation.SHOW_NOTHING) {
            TextView off = PodUi.readingText(this, DISCONNECT_DECK_OFF, 13, PodUi.WARNING);
            off.setTag("automation-disconnect-deck-off");
            off.setPaddingRelative(dp(EDITOR_ACTION_INDENT), 0, 0, dp(4));
            showBlock.addView(off, new LinearLayout.LayoutParams(-1, -2));
        } else if (AppPreferences.WidgetPage.fromId(shown.show()) != null
                && !AppPreferences.isWidgetPageEnabled(this, AppPreferences.WidgetPage.fromId(shown.show()))) {
            TextView off = PodUi.readingText(this, "That widget is turned off in Widget Deck, so the preferred widget "
                    + "shows instead.", 13, PodUi.WARNING);
            off.setTag("automation-disconnect-page-off");
            off.setPaddingRelative(dp(EDITOR_ACTION_INDENT), 0, 0, dp(4));
            showBlock.addView(off, new LinearLayout.LayoutParams(-1, -2));
        }

        // Close the apps that were on the glasses, after a wait (it stops if the display comes back first).
        LinearLayout closeBlock = triggerBlock(actions, "disconnect-close", first);
        PhraseRow closeRow = new PhraseRow(this);
        closeRow.setPaddingRelative(dp(EDITOR_ACTION_INDENT - 6), 0, 0, 0);
        closeBlock.addView(closeRow, new LinearLayout.LayoutParams(-2, -2));
        android.widget.CheckBox close = actionCheckBox(DisconnectAutomation.CLOSE_LABEL, shown.closeApps());
        close.setTag("automation-disconnect-close");
        close.setOnCheckedChangeListener((view, checked) -> {
            disconnectDraft = disconnectDraft.withCloseApps(checked);
            renderEditor(null);
        });
        closeRow.wrappedLabel = close;
        closeRow.addView(close, new LinearLayout.LayoutParams(-2, -2));
        WaitControl wait = null;
        if (shown.closeApps()) {
            TextView after = phraseLabel(CLOSE_WAIT_PREFIX, 0);
            after.setTextColor(PodUi.SECONDARY);
            LinearLayout afterPhrase = phrase(after, closeRow);
            afterPhrase.setPaddingRelative(dp(ACTION_WAIT_GAP_DP), 0, 0, 0);
            wait = waitChip(afterPhrase, "Wait before closing", "automation-disconnect-wait", shown.delay(),
                    DISCONNECT_WAIT_CHIP, DISCONNECT_WAIT_BUILT_IN, (seconds, closed) -> {
                        disconnectDraft = disconnectDraft.withWait(seconds);
                        refreshFooter();
                    });
            addWaitEditor(closeBlock, wait, EDITOR_ACTION_INDENT);
            TextView note = PodUi.readingText(this, DisconnectAutomation.CLOSE_NOTE, 13, PodUi.SECONDARY);
            note.setTag("automation-disconnect-close-note");
            note.setPaddingRelative(dp(EDITOR_ACTION_INDENT - 6 + 32), 0, 0, dp(8));
            LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(-1, -2);
            noteParams.topMargin = -dp(8);
            closeBlock.addView(note, noteParams);
        }
        TextView closeResult = PodUi.readingText(this, "", 12, PodUi.SECONDARY);
        closeResult.setTag("automation-result-disconnect-close");
        closeResult.setPaddingRelative(dp(EDITOR_ACTION_INDENT), 0, 0, dp(2));
        closeResult.setVisibility(View.GONE);
        closeBlock.addView(closeResult, new LinearLayout.LayoutParams(-1, -2));

        addIrRow(actions, IrSteps.disconnect(), true);
        // Gesture modes need the glasses: nothing to choose here.
        TextView gestureNote = PodUi.readingText(this, DisconnectAutomation.GESTURE_NOTE, 13, PodUi.SECONDARY);
        gestureNote.setTag("automation-disconnect-gesture-note");
        LinearLayout.LayoutParams gestureParams = new LinearLayout.LayoutParams(-1, -2);
        gestureParams.setMargins(dp(EDITOR_TEXT_INSET), dp(10), dp(EDITOR_TEXT_INSET), 0);
        actions.addView(gestureNote, gestureParams);
        TextView note = PodUi.readingText(this, "", 13, PodUi.SECONDARY);
        note.setText(PodUi.withRequires(DISCONNECT_NOTE, PodUi.NEEDS_TOOLKIT));
        note.setTag("automation-disconnect-note");
        LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(-1, -2);
        noteParams.setMargins(dp(EDITOR_TEXT_INSET), dp(6), dp(EDITOR_TEXT_INSET), dp(4));
        actions.addView(note, noteParams);
        restoreWait(wait);
        boolean closeSaved = disconnectSaved.closeApps() && disconnectSaved.on();
        rowSync.add(() -> {
            // A result describes the saved choice, so an edited action hides it until saved and run.
            AutomationResults.Result[] mine = results.get(DisconnectAutomation.RESULT_KEY);
            int slot = DisconnectAutomation.RESULT_CLOSE;
            AutomationResults.Result result = mine == null || slot >= mine.length ? null : mine[slot];
            boolean visible = shown.closeApps() && closeSaved && result != null;
            closeResult.setVisibility(visible ? View.VISIBLE : View.GONE);
            if (!visible) return;
            String line = AutomationResults.line(result, System.currentTimeMillis(), java.util.Locale.getDefault());
            if (!result.issue() && result.value() > 0)
                line += " · " + result.value() + (result.value() == 1 ? " window closed" : " windows closed");
            closeResult.setText(line);
            closeResult.setTextColor(result.issue() ? PodUi.WARNING : PodUi.SECONDARY);
        });
        syncRows();

        LinearLayout tools = new LinearLayout(this);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        page.editorRows.addView(tools, new LinearLayout.LayoutParams(-1, -2));
        // It runs only when the display disconnects, so it has no Run now.
        tools.addView(new Space(this), new LinearLayout.LayoutParams(0, 1, 1f));
        Button lowerBack = PodUi.pageButton(this, "Back", false);
        lowerBack.setTag("automation-editor-back-bottom");
        lowerBack.setBackground(new InsetDrawable(GlassSurface.control(this, 9), 0, dp(10), 0, dp(10)));
        lowerBack.setMinimumWidth(dp(56));
        lowerBack.setMinWidth(dp(56));
        lowerBack.setOnClickListener(view -> onBackPressed());
        addEditorAction(tools, lowerBack, Gravity.CENTER_HORIZONTAL);
        Button clear = quietButton(CLEAR_TAB, () -> {
            disconnectDraft = DisconnectAutomation.DEFAULT.withOn(disconnectDraft.on());
            irDraft.put(IrSteps.disconnect(), "");
            renderEditor(null);
        });
        clear.setTag("automation-disconnect-clear");
        clear.setTextColor(PodUi.iconFeedbackTint(PodUi.ERROR));
        clear.setEnabled(shown.configured() || irSet(IrSteps.disconnect()));
        addEditorAction(tools, clear, Gravity.END);
        refreshFooter();
    }

    /** The External display editor: choices go into a draft; Save and Discard sit in the top bar. */
    private void renderConnectEditor() {
        if (disconnectTab) {
            renderDisconnectEditor();
            return;
        }
        // This tab's actions; the saved ones show their results.
        ConnectAutomation.Rule shown = currentConnect();
        boolean multiTab = editMode == PerAppAutomationSettings.MULTI;
        testButton = null;
        runHint = null;
        LinearLayout card = page.editorCard();
        ConnectAutomation.Trigger which = editingTrigger;
        TextView trigger = PodUi.readingText(this, which.title, 20, PodUi.TEXT);
        trigger.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        trigger.setTag("automation-connect-trigger");
        trigger.setPaddingRelative(dp(EDITOR_TEXT_INSET), dp(10), dp(EDITOR_TEXT_INSET), 0);
        // The gear at the right of the title holds the name and the other settings (958's name row at
        // the bottom of the card is gone); a set name shows as a grey line under the subtitle.
        addTitleRow(card, trigger, true);
        TextView subtitle = PodUi.readingText(this, triggerSubtitle(which), 13, PodUi.SECONDARY);
        subtitle.setPaddingRelative(dp(EDITOR_TEXT_INSET), dp(2), dp(EDITOR_TEXT_INSET), dp(4));
        card.addView(subtitle);
        addNameLine(card);
        ConnectAutomation.Rule otherRule = connectDraft.in(multiTab ? PerAppAutomationSettings.SINGLE
                : PerAppAutomationSettings.MULTI);
        // Go to desktop and Recenter view are Multi-window's own; fan mode is the same on both tabs.
        boolean copyable = otherRule.withoutMultiOnly().configured()
                && !otherRule.withoutMultiOnly().equals(shown.withoutMultiOnly());
        addModeTabs(card, copyable, multiTab
                ? "This tab's actions are replaced with Single-window's (Switch to multi-window layout and Recenter view stay as they "
                        + "are). Save keeps the change."
                : "This tab's actions are replaced with Multi-window's (without Switch to multi-window layout and Recenter view). "
                        + "Save keeps the change.", () -> {
                    ConnectAutomation.Rule copied = otherRule.withoutMultiOnly().withOn(shown.on()).withFan(shown.fan());
                    // Copying replaces this tab's list; Single-window keeps the first app only.
                    if (!multiTab && copied.apps().size() > 1) copied = copied.withApps(copied.apps().subList(0, 1));
                    if (multiTab) copied = copied.withDesktopFirst(shown.desktopFirst()).withRecenter(shown.recenter())
                            .withWaitAfterDesktop(shown.waitAfterDesktop())
                            .withWaitAfterRecenter(shown.waitAfterRecenter());
                    editConnect(copied);
                });
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.VERTICAL);
        actions.setTag("automation-connect-actions");
        card.addView(actions, new LinearLayout.LayoutParams(-1, -2));

        connectActionRows(actions);
        String irKey = IrSteps.display(which, editMode);
        addIrRow(actions, irKey, true);
        syncRows();

        LinearLayout tools = new LinearLayout(this);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        page.editorRows.addView(tools, new LinearLayout.LayoutParams(-1, -2));
        Button run = runButton(RUN_NOW, this::runConnect);
        run.setTag("automation-connect-run");
        run.setContentDescription(RUN_NOW + ", " + which.title);
        testButton = run;  // refreshFooter enables it (saved, set and on) and shows "Save to run your changes"
        addRunSlot(tools, run);
        Button lowerBack = PodUi.pageButton(this, "Back", false);
        lowerBack.setTag("automation-editor-back-bottom");
        lowerBack.setBackground(new InsetDrawable(GlassSurface.control(this, 9), 0, dp(10), 0, dp(10)));
        lowerBack.setMinimumWidth(dp(56));
        lowerBack.setMinWidth(dp(56));
        lowerBack.setOnClickListener(view -> onBackPressed());
        addEditorAction(tools, lowerBack, Gravity.CENTER_HORIZONTAL);
        // Clearing is part of the draft: Save applies it and Discard brings the actions back. This tab's.
        // "Clear this tab"; fan mode is shared, so it is cleared here too.
        Button clear = quietButton(CLEAR_TAB, () -> {
            irDraft.put(irKey, "");
            editConnect(ConnectAutomation.DEFAULT.withOn(connectDraft.on()));
        });
        clear.setTag("automation-connect-clear");
        clear.setTextColor(PodUi.iconFeedbackTint(PodUi.ERROR));
        clear.setEnabled(shown.configured() || irSet(irKey));
        addEditorAction(tools, clear, Gravity.END);
        refreshFooter();
        // Back to the app row that was changed or moved (keyboard and D-pad only; touch has no focus to keep).
        String focusTag = connectFocusTag;
        connectFocusTag = null;
        connectListFocus = focusTag;  // an open Open apps list follows the same row
        if (focusTag != null && !page.isInTouchMode()) {
            View focus = page.editorRows.findViewWithTag(focusTag);
            if (focus != null) focus.requestFocus();
        }
    }

    /** A display automation's checkbox row (the skip choice, 938's Go to desktop first). */
    private android.widget.CheckBox actionCheckBox(String text, boolean checked) {
        android.widget.CheckBox box = new android.widget.CheckBox(this);
        box.setText(text);
        box.setTextColor(PodUi.TEXT);
        box.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 14f * PodUi.scale(this));
        box.setButtonTintList(new android.content.res.ColorStateList(new int[][]{
                {-android.R.attr.state_enabled}, {android.R.attr.state_checked}, {}},
                new int[]{PodUi.DISABLED_TEXT, PodUi.ACTIVE, PodUi.SECONDARY}));
        box.setMinHeight(dp(48));
        box.setChecked(checked);
        PodUi.hoverSelf(box);  // Hover
        return box;
    }

    /**
     * The stored gesture codes in your Custom gestures order (Window distance is temporary and left out);
     * hidden modes come last, greyed "Hidden in Custom gestures", and can't be picked unless the rule already uses
     * one (nothing saved changes).
     */
    private int[] gestureCodes() {
        int[] order = GestureModeOrder.completeOrder(GestureModeSettings.fullOrder(this));
        java.util.Set<String> hidden = GestureModeSettings.hidden(this);
        List<Integer> codes = new ArrayList<>(List.of(PerAppAutomationSettings.UNCHANGED, 0));
        for (boolean hiddenPass : new boolean[]{false, true})
            for (int mode : order) {
                if (mode == CircularGestureView.Mode.WINDOW_DISTANCE.ordinal()) continue;
                if (hidden.contains(GestureModeOrder.NAMES[mode]) == hiddenPass) codes.add(mode + 1);
            }
        return codes.stream().mapToInt(Integer::intValue).toArray();
    }

    private boolean gestureHidden(int code) {
        return code > 0 && !GestureModeSettings.isShown(this, code - 1);
    }

    static final String HIDDEN_MODE = "Hidden in Custom gestures";

    /** The gesture mode value (ordered, hidden ones greyed); {@code onCode} gets the stored code. */
    private PodUi.Selector gestureOption(LinearLayout phrase, int current, int offsetDp,
            java.util.function.IntConsumer onCode) {
        int[] codes = gestureCodes();
        int at = -1;
        for (int i = 0; i < codes.length; i++) if (codes[i] == current) at = i;
        if (at < 0) {  // a mode no longer in the list (it can't be): keep it choosable as it is
            codes = java.util.Arrays.copyOf(codes, codes.length + 1);
            codes[codes.length - 1] = current;
            at = codes.length - 1;
        }
        int[] choices = codes;
        String[] plain = new String[codes.length];
        CharSequence[] styled = new CharSequence[codes.length];
        for (int i = 0; i < codes.length; i++) {
            plain[i] = gestureLabel(codes[i]);
            if (!gestureHidden(codes[i])) {
                styled[i] = plain[i];
                continue;
            }
            android.text.SpannableString text = new android.text.SpannableString(plain[i] + "\n" + HIDDEN_MODE);
            int start = plain[i].length() + 1;
            text.setSpan(new android.text.style.RelativeSizeSpan(0.85f), start, text.length(),
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.setSpan(new android.text.style.ForegroundColorSpan(PodUi.SECONDARY), start, text.length(),
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            styled[i] = text;
        }
        PodUi.Selector[] holder = new PodUi.Selector[1];
        holder[0] = inlineOption(phrase, "Gesture mode", plain, at, offsetDp, index -> {
            holder[0].setDisplayLabel(plain[index]);
            onCode.accept(choices[index]);
        });
        holder[0].setStyledOptions(styled);
        holder[0].setDisplayLabel(plain[at]);
        for (int i = 0; i < codes.length; i++)
            if (gestureHidden(codes[i]) && codes[i] != current) holder[0].setOptionEnabled(i, false);
        return holder[0];
    }

    /**
     * Under "Set gesture mode to …", the Button & touch remapping shortcuts that switch modes in this
     * window mode (amber when none does) and a link to that page with the row outlined. The mappings apply to every
     * app, so they're changed there, not here. Returns the two rows (for showing them only with a gesture mode).
     */
    private View[] switchShortcutRows(LinearLayout block, int mode) {
        int[] codes = SwitchShortcuts.codes(this, SwitchShortcuts.policyMode(mode));
        int[] stereo = SwitchShortcuts.codes(this, SwitchShortcuts.policyMode(mode) + 2);
        String text = SwitchShortcuts.summary(codes, stereo,
                mode == PerAppAutomationSettings.MULTI ? EDITOR_TABS[1] : EDITOR_TABS[0]);
        boolean none = text.contains(SwitchShortcuts.NONE_PREFIX);
        TextView line = PodUi.readingText(this, text, 13, none ? PodUi.WARNING : PodUi.SECONDARY);
        line.setTag("automation-switch-shortcuts");
        line.setPaddingRelative(dp(EDITOR_ACTION_INDENT), dp(2), 0, 0);
        block.addView(line, new LinearLayout.LayoutParams(-1, -2));
        TextView link = PodUi.readingText(this, "Change in Button & touch remapping \u203a", 13, PodUi.CYAN);
        link.setTag("automation-switch-link");
        link.setGravity(Gravity.CENTER_VERTICAL);
        link.setMinHeight(dp(48));
        link.setPaddingRelative(dp(EDITOR_ACTION_INDENT), 0, dp(8), 0);
        link.setClickable(true);
        link.setFocusable(true);
        link.setContentDescription("Change the mode-switch shortcuts in Button & touch remapping");
        String row = SwitchShortcuts.row(SwitchShortcuts.switching(codes).isEmpty() ? stereo : codes);
        link.setOnClickListener(view -> startActivity(new Intent(this, ButtonRemappingActivity.class)
                .putExtra(SettingsSearch.EXTRA_FIND, row)));
        PodUi.linkHover(link);
        LinearLayout.LayoutParams linkParams = new LinearLayout.LayoutParams(-2, -2);
        linkParams.topMargin = -dp(8);
        block.addView(link, linkParams);
        return new View[]{line, link};
    }

    /** An action block of a display automation, after a faint divider (none before the first action). */
    private LinearLayout triggerBlock(LinearLayout actions, String label, boolean[] first) {
        if (!first[0]) blockDivider(actions);
        first[0] = false;
        return sentenceBlock(actions, label);
    }

    /** "then wait [chip]" on an action's line, its editor under the block. */
    private WaitControl gapWait(LinearLayout block, LinearLayout row, String tag, int seconds, String builtInChip,
            String builtIn, java.util.function.IntConsumer onWait) {
        WaitControl gap = gapPhrase(row, tag, seconds, builtInChip, builtIn, onWait);
        addWaitEditor(block, gap, EDITOR_ACTION_INDENT);
        return gap;
    }

    /** "then wait [0:02]" on an action's line: the wait before the next action. */
    private WaitControl gapPhrase(LinearLayout row, String tag, int seconds, String builtInChip, String builtIn,
            java.util.function.IntConsumer onWait) {
        TextView label = phraseLabel(GAP_INLINE, 0);
        label.setTextColor(PodUi.SECONDARY);
        LinearLayout phrase = phrase(label, row);
        phrase.setPaddingRelative(dp(ACTION_WAIT_GAP_DP), 0, 0, 0);
        return waitChip(phrase, GAP_LABEL, tag, seconds, builtInChip, builtIn, (value, closed) -> {
            onWait.accept(value);
            refreshFooter();
        });
    }

    private FrameLayout wrapStart(Button button) {
        FrameLayout slot = new FrameLayout(this);
        slot.addView(button, new FrameLayout.LayoutParams(-2, -2, Gravity.START | Gravity.CENTER_VERTICAL));
        return slot;
    }

    /**
     * The display automations' action rows in run order (Go to desktop, the app, Recenter view, Show, gesture mode,
     * fan mode, each with "then wait" when another action follows), for the open tab of a display trigger or of an
     * app's Closes tab. The Closes tab adds "Close the companion apps it opened" first (Multi-window). Returns the
     * block of the app row.
     */
    private View connectActionRows(LinearLayout actions) {
        boolean closing = closingEditor();
        ConnectAutomation.Rule shown = currentConnect();
        ConnectAutomation.Rule savedRule = closing ? saved.closes().rule(editMode) : connectRule.in(editMode);
        boolean multiTab = editMode == PerAppAutomationSettings.MULTI;
        ConnectAutomation.Trigger which = closing ? null : editingTrigger;
        // One run order on every automation page: Go to desktop, the app, Recenter view, Show, gesture
        // mode, fan mode, with faint dividers between actions as on the app automations. Each action with another
        // after it has "then wait" on its line (a time chip whose editor opens under its row).
        List<WaitControl> waits = new ArrayList<>();
        LinearLayout waitBlock = sentenceBlock(actions, closing ? "close-wait" : "connect-wait");
        PhraseRow conditionRow = new PhraseRow(this);
        waitBlock.addView(conditionRow, new LinearLayout.LayoutParams(-2, -2));
        // The tabs replace the 3D triggers' window-mode condition. On a Closes tab the title says when it runs
        // ("When Settings closes"), so its first line is just the wait.
        if (!closing) {
            TextView condition = phraseLabel(FRONT_CONDITION, 0);
            condition.setTextColor(PodUi.SECONDARY);
            phrase(condition, conditionRow).setTag("automation-connect-condition");
        }
        TextView waitLabel = phraseLabel(closing ? CLOSES_WAIT : CONDITION_WAIT, 0);
        waitLabel.setTextColor(PodUi.SECONDARY);
        LinearLayout waitPhrase = phrase(waitLabel, conditionRow);
        if (closing) waitPhrase.setTag("automation-close-condition");
        else waitPhrase.setPaddingRelative(Math.round(waitLabel.getPaint().measureText(" ")), 0, 0, 0);
        WaitControl waitBefore = waitChip(waitPhrase, WAIT_LABEL, closing ? "automation-wait-close"
                : "automation-connect-wait", shown.waitBefore(),
                closing ? CHIP_CLOSES : which.scoped() ? CHIP_MODE3D : CHIP_CONNECT,
                closing ? BUILT_IN_CLOSES : which.scoped() ? BUILT_IN_MODE3D : BUILT_IN_CONNECT,
                (seconds, closed) -> {
                    setConnect(currentConnect().withWait(seconds));
                    refreshFooter();
                });
        addWaitEditor(waitBlock, waitBefore, 0);
        waits.add(waitBefore);
        boolean[] first = {true};

        // An app's Closes tab: close the companion apps its open actions opened (Multi-window, like those apps).
        TextView companionsResult = null;
        boolean companionsSet = closing && draft.closes().companions(editMode);
        // Groups have no companion apps.
        if (closing && multiTab && editingGroup == null && CompanionApps.subject(selectedPackage)) {
            LinearLayout companionsBlock = triggerBlock(actions, "close-companions", first);
            PhraseRow companionsRow = new PhraseRow(this);
            companionsRow.setPaddingRelative(dp(EDITOR_ACTION_INDENT - 6), 0, 0, 0);
            companionsBlock.addView(companionsRow, new LinearLayout.LayoutParams(-2, -2));
            android.widget.CheckBox companions = actionCheckBox(CLOSE_COMPANIONS_LABEL, companionsSet);
            companions.setTag("automation-close-companions");
            companions.setOnCheckedChangeListener((view, checked) -> {
                draft = draft.withCloses(draft.closes().withCompanions(checked));
                renderEditor(null);
            });
            companionsRow.wrappedLabel = companions;
            companionsRow.addView(companions, new LinearLayout.LayoutParams(-2, -2));
            if (companionsSet && draft.companions().isEmpty()) {
                // Nothing to close yet: the Opens tab's Open companion apps opens them.
                TextView none = PodUi.readingText(this, CLOSE_COMPANIONS_NONE, 13, PodUi.WARNING);
                none.setTag("automation-close-companions-note");
                none.setPaddingRelative(dp(EDITOR_ACTION_INDENT - 6 + 32), 0, 0, dp(8));
                LinearLayout.LayoutParams noneParams = new LinearLayout.LayoutParams(-1, -2);
                noneParams.topMargin = -dp(8);
                companionsBlock.addView(none, noneParams);
            }
            companionsResult = resultLine(companionsBlock, AutomationResults.CLOSE_COMPANIONS);
        }

        // Go to desktop first (INAIR's top-bar Go to desktop). Multi-window only (it has a desktop).
        TextView desktopResult = null;
        if (multiTab) {
            LinearLayout desktopBlock = triggerBlock(actions, "connect-desktop", first);
            PhraseRow desktopRow = new PhraseRow(this);
            desktopRow.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            desktopRow.setPaddingRelative(dp(EDITOR_ACTION_INDENT - 6), 0, 0, 0);
            desktopBlock.addView(desktopRow, new LinearLayout.LayoutParams(-2, -2));
            android.widget.CheckBox desktop = actionCheckBox(DESKTOP_FIRST, shown.desktopFirst());
            desktop.setTag("automation-connect-desktop");
            desktop.setOnCheckedChangeListener((view, checked) -> editConnect(currentConnect().withDesktopFirst(checked)));
            desktopRow.wrappedLabel = desktop;
            desktopRow.addView(desktop, new LinearLayout.LayoutParams(-2, -2));
            if (shown.gapAfterDesktop()) waits.add(gapWait(desktopBlock, desktopRow, "automation-connect-wait-desktop",
                    shown.waitAfterDesktop(), CHIP_AFTER_SCENE, BUILT_IN_AFTER_DESKTOP,
                    seconds -> setConnect(currentConnect().withWaitAfterDesktop(seconds))));
            desktopResult = resultLine(desktopBlock, connectSlot(ConnectAutomation.RESULT_DESKTOP));
        }

        LinearLayout appBlock = triggerBlock(actions, "connect-app", first);
        boolean appSet = !shown.app().isEmpty();
        PhraseRow appRow = new PhraseRow(this);
        appRow.setPaddingRelative(dp(EDITOR_ACTION_INDENT), 0, 0, 0);
        appBlock.addView(appRow, new LinearLayout.LayoutParams(-2, -2));
        // Several apps are Multi-window on the external display trigger and an app's Closes tab; the rest keep one app.
        boolean appList = multiTab && (closing || which == ConnectAutomation.Trigger.CONNECT);
        TextView appLabel = phraseLabel("", 0);
        boolean shortcutSet = ConnectAutomation.shortcut(shown.app());
        String appText = appList ? "Open apps or run shortcuts"
                : !appSet ? "Open an app or run a shortcut" : shortcutSet ? "Run shortcut" : "Open an app";
        appLabel.setText(appSet ? emphasize(appText, appList ? "apps" : "an app") : appText);
        appLabel.setTextColor(appSet ? PodUi.TEXT : PodUi.SECONDARY);
        LinearLayout appPhrase = phrase(appLabel, appRow);
        PodUi.Selector app;
        if (appList && closing) {
            app = appsSelector(appPhrase, appLabel, appRow, shown.apps(), "Open apps or run shortcuts",
                    this::showClosesApps);
        } else if (appList) {
            app = connectAppsSelector(appPhrase, appLabel, appRow, shown.apps());
        } else {
            // The menu checks the chosen app (it kept "Leave unchanged" checked), then "Choose another app…".
            String[] appChoices = appSet ? new String[]{LEAVE_UNCHANGED, name(shown.app()), CHOOSE_OTHER_APP, "Choose shortcut…"}
                    : new String[]{LEAVE_UNCHANGED, CHOOSE_APP, "Choose shortcut…"};
            int appIndex = appSet ? 1 : 0;
            PodUi.Selector[] appSelector = new PodUi.Selector[1];
            app = inlineOption(appPhrase, "App to open", appChoices, appIndex, 0, index -> {
                if (index == 0) {
                    chooseConnectApp(0, "");
                    return;
                }
                if (appSet && index == 1) return;  // the app already chosen
                // Until an app is picked (or if the list is closed), the menu shows the current choice.
                if (appSelector[0] != null) appSelector[0].setSelectedIndex(appIndex);
                if (index == appChoices.length - 1) pickConnectShortcut(0);
                else pickConnectApp(0);
            });
            appSelector[0] = app;
        }
        if (appSet) bindAppIcon(app, targetPackage(shown.app()));
        app.setTag(appList && closing ? CLOSES_TAG : connectAppTag(0));
        if (appSet && !shortcutSet && !closing && editingTrigger == ConnectAutomation.Trigger.MODE3D_START
                && !Ai3dRules.excluded(shown.app())) {
            android.widget.CheckBox ai3d = actionCheckBox("Enable AI 3D after the app opens", shown.enableAi3d());
            ai3d.setTag("automation-3d-start-enable-ai3d");
            ai3d.setOnCheckedChangeListener((view, enabled) -> editConnect(currentConnect().withAi3d(enabled)));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.setMarginStart(dp(EDITOR_ACTION_INDENT - 6));
            appBlock.addView(ai3d, params);
            if (shown.enableAi3d()) {
                TextView help = PodUi.readingText(this, "", 13, PodUi.SECONDARY);
                help.setText(depthHelp(false));
                help.setTag("automation-ai3d-depth");
                help.setPaddingRelative(dp(EDITOR_ACTION_INDENT), 0, dp(8), dp(4));
                appBlock.addView(help, new LinearLayout.LayoutParams(-1, -2));
            }
        }
        if (appSet && shown.apps().stream().anyMatch(value -> !ConnectAutomation.shortcut(value))) addConnectSkip(appBlock, false, shown.skipAppWhenOpen());
        if (appSet && !multiTab && shown.skipAppWhenOpen() && !ConnectAutomation.shortcut(shown.app())) {
            String[] labels = {"Leave windows as they are", "Bring the app to the front", CLOSE_OTHERS};
            var choices = ConnectAutomation.ExistingApp.values();
            TextView choice = phraseLabel(labels[shown.existingApp().ordinal()] + "  ▾", 0);
            choice.setTextColor(PodUi.CYAN);
            choice.setContentDescription("When already open: " + labels[shown.existingApp().ordinal()]);
            choice.setTag("automation-existing-app");
            choice.setFocusable(true);
            choice.setOnClickListener(v -> {
                Runnable[] select = new Runnable[choices.length];
                for (int i = 0; i < choices.length; i++) {
                    var action = choices[i];
                    select[i] = () -> editConnect(currentConnect().withExistingApp(action));
                }
                showMenu(v, "When the selected app is already open", labels,
                        new int[]{GLYPH_OPEN, GLYPH_OPEN, GLYPH_REMOVE},
                        new String[]{"existing-leave", "existing-bring", "existing-close"}, select,
                        new boolean[]{true, true, true}, false);
            });
            LinearLayout.LayoutParams child = new LinearLayout.LayoutParams(-2, -2);
            child.setMarginStart(dp(EDITOR_ACTION_INDENT + 16));
            appBlock.addView(choice, child);
        }
        if (shown.gapAfterApp()) {
            // One shared "then wait" after the app (or the whole list), on the app's line.
            waits.add(gapWait(appBlock, appRow, "automation-connect-wait-app",
                    shown.waitAfterApp(), CHIP_AFTER_APP, BUILT_IN_AFTER_APP,
                    seconds -> setConnect(currentConnect().withWaitAfterApp(seconds))));
        }
        TextView appResult = resultLine(appBlock, connectSlot(ConnectAutomation.RESULT_APP));

        // INAIR's recenter, like the Recenter view button action (Multi-window only).
        TextView recenterResult = null;
        if (multiTab) {
            LinearLayout recenterBlock = triggerBlock(actions, "connect-recenter", first);
            PhraseRow recenterRow = new PhraseRow(this);
            recenterRow.setPaddingRelative(dp(EDITOR_ACTION_INDENT - 6), 0, 0, 0);
            recenterBlock.addView(recenterRow, new LinearLayout.LayoutParams(-2, -2));
            android.widget.CheckBox recenter = actionCheckBox(ConnectAutomation.RECENTER_LABEL, shown.recenter());
            recenter.setTag("automation-connect-recenter");
            recenter.setOnCheckedChangeListener((view, checked) -> editConnect(currentConnect().withRecenter(checked)));
            recenterRow.addView(recenter, new LinearLayout.LayoutParams(-2, -2));
            if (shown.recenter()) {  // What Recenter view does (the editor redraws on every change)
                TextView recenterNote = PodUi.readingText(this, WindowPositionRules.HINT_RECENTER_VIEW, 13,
                        PodUi.SECONDARY);
                recenterNote.setTag("automation-connect-recenter-note");
                // The same space under it as under the app editor's notes (it sat tight on the next rule).
                recenterNote.setPaddingRelative(dp(EDITOR_ACTION_INDENT - 6 + 32), 0, 0, dp(12));
                LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(-1, -2);
                noteParams.topMargin = -dp(8);
                recenterBlock.addView(recenterNote, noteParams);
            }
            if (shown.gapAfterRecenter()) waits.add(gapWait(recenterBlock, recenterRow,
                    "automation-connect-wait-recenter", shown.waitAfterRecenter(), CHIP_AFTER_SCENE,
                    BUILT_IN_AFTER_RECENTER, seconds -> setConnect(currentConnect().withWaitAfterRecenter(seconds))));
            recenterResult = resultLine(recenterBlock, connectSlot(ConnectAutomation.RESULT_RECENTER));
        }

        LinearLayout openBlock = triggerBlock(actions, "connect-open", first);
        boolean openSet = shown.open() != ConnectAutomation.NOTHING;
        boolean before = appSet || shown.desktopFirst() && multiTab || shown.recenter() && multiTab;
        PhraseRow openRow = new PhraseRow(this);
        openRow.setPaddingRelative(dp(EDITOR_ACTION_INDENT), 0, 0, 0);
        openBlock.addView(openRow, new LinearLayout.LayoutParams(-2, -2));
        TextView openLabel = phraseLabel("", 0);
        openLabel.setText(openSet ? emphasize(before ? THEN_SHOW_LABEL : SHOW_LABEL, before ? "show" : "Show")
                : before ? THEN_SHOW_LABEL : SHOW_LABEL);
        openLabel.setTextColor(openSet ? PodUi.TEXT : PodUi.SECONDARY);
        LinearLayout openPhrase = phrase(openLabel, openRow);
        inlineOption(openPhrase, SHOW_LABEL, ConnectAutomation.OPEN_LABELS, shown.open(), 0,
                index -> editConnect(currentConnect().withOpen(index))).setTag("automation-connect-open");
        boolean controls = shown.open() == ConnectAutomation.WINDOW_CONTROLS;
        if (shown.gapAfterShow()) waits.add(gapWait(openBlock, openRow, "automation-connect-wait-show",
                shown.waitAfterShow(), CHIP_AFTER_SHOW,
                controls && shown.gestureSet() ? BUILT_IN_AFTER_CONTROLS : BUILT_IN_AFTER_SHOW,
                seconds -> setConnect(currentConnect().withWaitAfterShow(seconds))));
        if (shown.open() == ConnectAutomation.APP_DRAWER) {
            if (!multiTab && appSet) {
                String text = shortcutSet
                        ? "If the shortcut opens a window, App Drawer can cover it."
                        : "When both actions run, App Drawer appears in front of the app.";
                TextView note = PodUi.readingText(this, text, 13, PodUi.SECONDARY);
                note.setTag("automation-connect-drawer-note");
                note.setPaddingRelative(dp(EDITOR_ACTION_INDENT), 0, 0, dp(4));
                openBlock.addView(note, new LinearLayout.LayoutParams(-1, -2));
            }
            addConnectSkip(openBlock, true, shown.skipDrawerWhenOpen());
        }
        TextView openResult = resultLine(openBlock, connectSlot(ConnectAutomation.RESULT_OPEN));

        LinearLayout gestureBlock = triggerBlock(actions, "connect-gesture", first);
        boolean gestureSet = shown.gestureSet();
        PhraseRow gestureRow = new PhraseRow(this);
        gestureRow.setPaddingRelative(dp(EDITOR_ACTION_INDENT), 0, 0, 0);
        gestureBlock.addView(gestureRow, new LinearLayout.LayoutParams(-2, -2));
        TextView gestureLabel = phraseLabel("", 0);
        gestureLabel.setText(gestureSet ? emphasize("Set gesture mode to", "gesture mode") : GESTURE_UNSET);
        gestureLabel.setTextColor(gestureSet ? PodUi.TEXT : PodUi.SECONDARY);
        LinearLayout gesturePhrase = phrase(gestureLabel, gestureRow);
        gestureOption(gesturePhrase, shown.gesture(), 0, code -> editConnect(currentConnect().withGesture(code)))
                .setTag("automation-connect-gesture");
        // Window Controls owns input while it's open, so gesture mode waits for it to close.
        if (gestureSet && controls) {
            TextView note = PodUi.readingText(this, GESTURE_AFTER_CONTROLS, 13, PodUi.SECONDARY);
            note.setTag("automation-connect-gesture-note");
            note.setPaddingRelative(dp(EDITOR_ACTION_INDENT), 0, 0, dp(4));
            gestureBlock.addView(note, new LinearLayout.LayoutParams(-1, -2));
        }
        if (gestureSet) switchShortcutRows(gestureBlock, editMode);
        TextView gestureResult = resultLine(gestureBlock, connectSlot(ConnectAutomation.RESULT_GESTURE));

        // Fan mode on the display automations too (Pods with a fan; sets and stays, both tabs).
        TextView fanResult = null;
        if (hasFan) {
            LinearLayout fanBlock = triggerBlock(actions, "connect-fan", first);
            boolean fanSet = shown.fanSet();
            PhraseRow fanRow = new PhraseRow(this);
            fanRow.setPaddingRelative(dp(EDITOR_ACTION_INDENT), 0, 0, 0);
            fanBlock.addView(fanRow, new LinearLayout.LayoutParams(-2, -2));
            TextView fanLabel = phraseLabel("", 0);
            fanLabel.setText(fanSet ? emphasize("Set fan mode to", "fan mode") : FAN_UNSET);
            fanLabel.setTextColor(fanSet ? PodUi.TEXT : PodUi.SECONDARY);
            LinearLayout fanPhrase = phrase(fanLabel, fanRow);
            inlineOption(fanPhrase, "Fan mode", new String[]{LEAVE_UNCHANGED, InairSettings.FAN_AUTO_CHOICE, "Silent", "Off"},
                    shown.fan() + 1, 0, index -> editConnect(currentConnect().withFan(index - 1)))
                    .setTag("automation-connect-fan");
            TextView shared = phraseLabel("· " + FAN_SHARED, 0);
            shared.setTextColor(PodUi.SECONDARY);
            shared.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 13f * PodUi.scale(this));
            LinearLayout sharedPhrase = phrase(shared, fanRow);
            sharedPhrase.setPaddingRelative(dp(8), 0, 0, 0);
            fanResult = resultLine(fanBlock, connectSlot(ConnectAutomation.RESULT_FAN));
        }

        // Notes are grey lines under what they explain (the tinted note box is gone).
        TextView note = PodUi.readingText(this, editingGroup != null ? GROUP_CLOSES_NOTE : CLOSES_NOTE, 13, PodUi.SECONDARY);
        if (!closing) note.setText(PodUi.withRequires(triggerNote(which), PodUi.NEEDS_TOOLKIT));
        note.setTag(closing ? "automation-close-note" : "automation-connect-note");
        LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(-1, -2);
        noteParams.setMargins(dp(EDITOR_TEXT_INSET), dp(10), dp(EDITOR_TEXT_INSET), dp(4));
        actions.addView(note, noteParams);
        for (WaitControl wait : waits) restoreWait(wait);
        TextView desktopLine = desktopResult, recenterLine = recenterResult, fanLine = fanResult,
                companionsLine = companionsResult;
        boolean companionsSaved = closing && saved.closes().companions(editMode);
        rowSync.add(() -> {
            // A result describes the saved choice, so an edited action hides it until saved and run.
            showConnectResult(openResult, ConnectAutomation.RESULT_OPEN, openSet && shown.open() == savedRule.open());
            showConnectResult(appResult, ConnectAutomation.RESULT_APP, appSet && shown.apps().equals(savedRule.apps()));
            showConnectResult(gestureResult, ConnectAutomation.RESULT_GESTURE,
                    gestureSet && shown.gesture() == savedRule.gesture());
            if (desktopLine != null) showConnectResult(desktopLine, ConnectAutomation.RESULT_DESKTOP,
                    shown.desktopFirst() && savedRule.desktopFirst());
            if (recenterLine != null) showConnectResult(recenterLine, ConnectAutomation.RESULT_RECENTER,
                    shown.recenter() && savedRule.recenter());
            if (fanLine != null) showConnectResult(fanLine, ConnectAutomation.RESULT_FAN,
                    shown.fanSet() && shown.fan() == savedRule.fan());
            if (companionsLine != null) showResult(companionsLine, AutomationResults.CLOSE_COMPANIONS,
                    companionsSet, companionsSaved, 0);
        });
        return appBlock;
    }

    /** An app's or a group's Closes tab is open (not a display trigger). */
    private boolean closingEditor() {
        return !connectSelected && editClosing && closesEditable();
    }

    /** A display trigger's result slot, or the app's close slot for the same action on the Closes tab. */
    private int connectSlot(int slot) {
        if (!closingEditor()) return slot;
        return slot == ConnectAutomation.RESULT_DESKTOP ? AutomationResults.CLOSE_DESKTOP
                : slot == ConnectAutomation.RESULT_APP ? AutomationResults.CLOSES
                : slot == ConnectAutomation.RESULT_RECENTER ? AutomationResults.CLOSE_RECENTER
                : slot == ConnectAutomation.RESULT_OPEN ? AutomationResults.CLOSE_SHOW
                : slot == ConnectAutomation.RESULT_GESTURE ? AutomationResults.CLOSE_GESTURE
                : AutomationResults.CLOSE_FAN;
    }

    /** The editor the inline app menu belongs to (a display trigger's tab or an app's Closes tab), or null. */
    private String inlineEditorKey() {
        if (connectSelected && editingTrigger != null)
            return disconnectTab ? null : "connect:" + editingTrigger + ":" + editMode;
        if (closingEditor()) return "close:" + closeOwner() + ":" + editMode + ":" + companionEpoch;
        return null;
    }

    private void showConnectResult(TextView line, int slot, boolean set) {
        // The Closes tab's results are the app's (or group's) own close slots.
        AutomationResults.Result[] mine = results.get(closingEditor() ? closeOwner() : editingTrigger.resultKey);
        int at = connectSlot(slot);
        AutomationResults.Result result = mine == null || at >= mine.length ? null : mine[at];
        boolean shown = set && result != null;
        line.setVisibility(shown ? View.VISIBLE : View.GONE);
        if (!shown) return;
        String summary = AutomationResults.line(result, System.currentTimeMillis(), java.util.Locale.getDefault());
        if (slot == ConnectAutomation.RESULT_APP && currentConnect().apps().size() > 1 && result.value() > 0)
            summary += " · " + result.value() + (result.value() == 1 ? " app opened" : " apps opened");
        line.setText(summary);
        line.setTextColor(result.issue() ? PodUi.WARNING : PodUi.SECONDARY);
    }

    private void editConnect(ConnectAutomation.Rule next) {
        setConnect(next);
        renderEditor(null);
    }

    /** The open tab's actions: the trigger draft's, or on an app's Closes tab its close actions in the draft. */
    private ConnectAutomation.Rule currentConnect() {
        return closingEditor() ? draft.closes().rule(editMode) : connectDraft.in(editMode);
    }

    private void setConnect(ConnectAutomation.Rule next) {
        if (closingEditor()) draft = draft.withCloses(draft.closes().with(editMode, next));
        else connectDraft = connectDraft.with(editMode, next);
    }

    /** Saves the draft and returns to the list, as saving an app rule does. */
    private void saveConnect(ConnectAutomation.Modes next) {
        // The changed tabs (this one, the card's other one, the Disconnects tab) go in one write; nothing is written when
        // one changed elsewhere since the editor opened.
        TriggerTabState other = otherTriggerTab;
        List<ConnectAutomation.TabSave> tabs = new ArrayList<>();
        tabs.add(new ConnectAutomation.TabSave(editingTrigger, connectRule, next, nameSaved,
                savedName(connectRule, next, nameSaved, nameDraft), letFinishSaved, letFinishDraft, atBootSaved,
                atBootDraft));
        if (other != null) tabs.add(new ConnectAutomation.TabSave(other.trigger(), other.saved(), other.draft(),
                other.nameSaved(), savedName(other.saved(), other.draft(), other.nameSaved(), other.nameDraft()),
                other.letFinishSaved(), other.letFinishDraft(), false, false));
        boolean display = editingTrigger == ConnectAutomation.Trigger.CONNECT;
        int outcome = ConnectAutomation.saveCard(getApplicationContext(), tabs, display ? disconnectSaved : null,
                display ? disconnectDraft : null);
        if (outcome == ConnectAutomation.CHANGED_ELSEWHERE) {
            Toast.makeText(this, "This automation changed elsewhere. Go back and open it again.", Toast.LENGTH_LONG).show();
            return;
        }
        boolean stored = outcome == ConnectAutomation.SAVED;
        // The card's IR buttons (its tabs' and the Disconnects tab's).
        Map<String, String> irChanges = IrSteps.changes(irSaved, irDraft);
        if (stored && !irChanges.isEmpty()) {
            stored = IrSteps.apply(getApplicationContext(), irChanges);
            if (stored) ControlOverlayService.pushWindowLayoutPolicy(getApplicationContext());
        }
        Toast.makeText(this, stored ? "Automation saved" : "Couldn't save this automation. Try again.",
                Toast.LENGTH_SHORT).show();
        if (!stored) return;
        irSaved.clear();
        irSaved.putAll(irDraft);
        ControlOverlayService.pushAutomationCards(this);  // Its names too
        connectRule = ConnectAutomation.modes(this, editingTrigger);
        connectDraft = connectRule;
        disconnectSaved = disconnectDraft = DisconnectAutomation.load(this);
        if (other != null) otherTriggerTab = savedTriggerTab(other.trigger());
        closeConnectEditor();
    }

    /** The name a tab saves: none without actions (an untouched tab keeps the one it has). */
    static String savedName(ConnectAutomation.Modes before, ConnectAutomation.Modes after, String nameBefore,
            String nameAfter) {
        if (after.equals(before) && nameAfter.equals(nameBefore)) return nameBefore;
        return after.configured() ? nameAfter : "";
    }

    private void runConnect() {
        if (testing || !connectRule.configured() || !connectRule.on()) return;
        testing = true;
        View run = page.editorRows.findViewWithTag("automation-connect-run");
        if (run != null) run.setEnabled(false);
        PrivilegeBridge.get(this).testAutomation(editingTrigger.resultKey, outcome -> {
            testing = false;
            if (isFinishing() || isDestroyed()) return;
            View again = page.editorRows.findViewWithTag("automation-connect-run");
            if (again != null) refreshFooter();  // Its editor's Run now (also follows the window mode)
            String message = outcome == AutomationResults.TEST_RAN ? "Ran the actions. Each one shows what happened."
                    : outcome == AutomationResults.TEST_NOTHING ? "Choose an action first."
                    : outcome == AutomationResults.TEST_OTHER_MODE ? otherModeMessage()
                    : outcome == AutomationResults.TEST_STILL_RUNNING ? STILL_RUNNING_MESSAGE
                    : "Run now needs the external display connected, INAIR Home or an app in front, and Toolkit's controls running.";
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
            readResults();
            getWindow().getDecorView().postDelayed(this::readResults, 2500L);
        });
    }

    /** Runs the saved rule now; an app without an open window is opened so the rule runs as it opens. */
    private void testRule() {
        String pkg = selectedPackage;
        if (pkg == null || testing || saving || hasUnsavedChanges() || !saved.configured() || !editorRunsInMode())
            return;
        testing = true;
        refreshFooter();
        // An open app is brought to the
        // front first, like the Run automation button action, so fullscreen and recenter can act on it.
        PrivilegeBridge bridge = PrivilegeBridge.get(this);
        bridge.openWindowPackages(open -> {
            if (isFinishing() || isDestroyed()) { testing = false; return; }
            LaunchTarget target = LaunchTarget.app(pkg);
            if (!java.util.Arrays.asList(open).contains(pkg) || target == null) { runRuleTest(pkg); return; }
            bridge.launchTarget(target, false, result -> { });
            getWindow().getDecorView().postDelayed(() -> {
                if (isFinishing() || isDestroyed()) { testing = false; return; }
                runRuleTest(pkg);
            }, RUN_NOW_FRONT_DELAY_MS);
        });
    }

    /** How long Run now lets a brought-forward app settle in front before running its actions. */
    static final long RUN_NOW_FRONT_DELAY_MS = 1200L;

    private void runRuleTest(String pkg) {
        PrivilegeBridge.get(this).testAutomation(pkg, outcome -> {
            testing = false;
            if (isFinishing() || isDestroyed()) return;
            refreshFooter();
            String message = switch (outcome) {
                case AutomationResults.TEST_RAN -> companionOnly(saved)
                        ? "Tested. " + COMPANION_RUN_NOTE + ", so close the app's window and open it again."
                        : CLOSES_RUN_NOTE.equals(laterOnlyNote(saved))
                        ? "Tested. " + CLOSES_RUN_NOTE + ", so close its window to try them."
                        : "Tested. Each action shows what happened.";
                case AutomationResults.TEST_OTHER_MODE -> otherModeMessage();
                case AutomationResults.TEST_STILL_RUNNING -> STILL_RUNNING_MESSAGE;
                case AutomationResults.TEST_NOTHING -> companionOnly(saved)
                        ? COMPANION_RUN_NOTE + ". Close the app's window and open it again to try it."
                        : CLOSES_RUN_NOTE.equals(laterOnlyNote(saved))
                        ? CLOSES_RUN_NOTE + ". Close its window to try them."
                        : "Gesture and fan rules follow focus. Switch to the app to check them.";
                case AutomationResults.TEST_NOT_OPEN -> openForTest(pkg);
                default -> "Test needs Toolkit's controls running with Shizuku or Root.";
            };
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
            readResults();
            if (outcome == AutomationResults.TEST_RAN) getWindow().getDecorView().postDelayed(this::readResults, 1500L);
        });
    }

    /** Run now found only the other window mode's actions. */
    private String otherModeMessage() {
        String now = windowMode == ExternalShortcutPolicy.SINGLE ? "Single-window"
                : windowMode == ExternalShortcutPolicy.MULTI ? "Multi-window" : null;
        String other = windowMode == ExternalShortcutPolicy.SINGLE ? "Multi-window" : "Single-window";
        return now == null ? "Nothing here is set for the window mode INAIR is in now."
                : "Nothing here is set for " + now + ". Its " + other + " actions run in " + other + ".";
    }

    private String openForTest(String pkg) {
        Intent launch;
        try { launch = getPackageManager().getLaunchIntentForPackage(pkg); }
        catch (RuntimeException unavailable) { launch = null; }
        if (launch == null) return name(pkg) + " isn't open and can't be opened from Toolkit.";
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(launch);
        } catch (RuntimeException unavailable) {
            return name(pkg) + " didn't open. Try again.";
        }
        return "Opening " + name(pkg) + ". The rule runs as it opens.";
    }

    private void confirmRemove() {
        ToolkitDialog.builder(this).setTitle("Remove automation for " + name(selectedPackage) + "?")
                .setMessage("This clears this app's automation rules.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove", (dialog, which) -> {
                    if (selectedPackage != null && !saving) store(PerAppAutomationSettings.DEFAULT, true);
                }).show();
    }

    private void save(PerAppAutomationSettings.Rule next) {
        if (selectedPackage == null || saving) return;
        confirmFan(next, saved, "Save", () -> pendingOpen = null, () -> store(next, false));
    }

    /**
     * Asks before a rule that newly sets Silent or Off (while the app shows, or when it closes, where it stays), then
     * runs {@code go}; {@code cancelled} when the owner backs out.
     */
    private void confirmFan(PerAppAutomationSettings.Rule next, PerAppAutomationSettings.Rule before, String action,
            Runnable cancelled, Runnable go) {
        int multi = PerAppAutomationSettings.MULTI;
        int closeFan = next.closes().rule(multi).fan();
        boolean openFan = next.fan() > 0 && before.fan() != next.fan();
        boolean closingFan = closeFan > 0 && before.closes().rule(multi).fan() != closeFan;
        if (!openFan && !closingFan) {
            go.run();
            return;
        }
        // The prompt names every fan mode the rule will set, also one that was already set.
        boolean both = next.fan() > 0 && closeFan > 0;
        int fan = next.fan() > 0 ? next.fan() : closeFan;
        String title = both && next.fan() != closeFan ? "Reduce cooling?"
                : fan == 1 ? "Use Silent fan mode?" : "Turn the fan off?";
        boolean group = editingGroup != null;
        String visible = group ? "this group's apps are visible" : "the app is visible";
        String closes = group ? "the group's last app closes" : "the app closes";
        String message = both
                ? "While " + visible + " in Multi-window or focused in Single-window, the fan is " + fanWords(next.fan())
                        + ". When " + closes + ", it's " + fanWords(closeFan)
                        + " and stays that way until you change it. This can reduce cooling."
                : openFan
                ? "This can reduce cooling while " + visible + " in Multi-window or focused in Single-window."
                : "When " + closes + ", this sets the Pod's fan mode, and it stays that way until you change it. "
                        + "This can reduce cooling.";
        if (FanHeatRule.on(this) == 0) message += "\n\n" + FanHeatRule.SILENT_HINT;
        ToolkitDialog.builder(this).setTitle(title).setMessage(message)
                .setNegativeButton("Cancel", (dialog, which) -> cancelled.run())
                .setOnCancelListener(dialog -> cancelled.run())  // No save, no switch
                .setPositiveButton(action, (dialog, which) -> go.run()).show();
    }

    private static String fanWords(int fan) {
        return fan == 1 ? "set to Silent" : "turned off";
    }

    /** {@code remove}: Remove automation (its close actions go even if saved elsewhere since the editor read them). */
    private void store(PerAppAutomationSettings.Rule next, boolean remove) {
        saving = true;
        refreshFooter();
        String pkg = selectedPackage, from = savedPackage;
        // The draft moved to another app: save it there (replacing that app's own), then remove it here.
        boolean moving = from != null && !from.equals(pkg);
        PerAppAutomationSettings.Rule previous = moving ? rules.getOrDefault(pkg, PerAppAutomationSettings.DEFAULT) : saved;
        PerAppAutomationSettings.Rule leaving = saved;
        boolean wasOff = moving && offApps.contains(from);
        String name = nameDraft;
        java.util.Set<String> skips = skipDraft, skipsBefore = moving ? skipMoved : skipSaved;
        boolean finish = letFinishDraft;
        int[] leave = GestureLeave.effective(next, leaveDraft);
        // The IR buttons this editor changed (Remove automation clears the app's).
        Map<String, String> irChanges = IrSteps.changes(irSaved, irDraft);
        if (remove) for (int mode : IR_MODES) {
            irChanges.put(IrSteps.open(pkg, mode), "");
            irChanges.put(IrSteps.close(pkg, mode), "");
        }
        boolean irSetNow = !remove && irDraft.values().stream().anyMatch(target -> !target.isEmpty());
        new Thread(() -> {
            boolean ok;
            try {
                // The app's own "If it starts again" choice, kept only when it differs from its group's
                // (so it follows the group otherwise); first, so the rule's save tells the helper about it too.
                Context app = getApplicationContext();
                ok = PerAppAutomationSettings.setRunChoice(app, pkg,
                        finish == AutomationGroups.groupLetFinish(app, pkg) ? null : finish);
                // "When you leave the app" too, before the rule's save tells the helper.
                ok = ok && GestureLeave.set(app, pkg, leave[0], leave[1]);
                ok = ok && (remove ? PerAppAutomationSettings.remove(app, pkg, previous)
                        : PerAppAutomationSettings.save(app, pkg, previous, next));
                // The group actions this app skips; the helper's rules use them.
                if (ok && !skips.equals(skipsBefore)) {
                    // Only the actions this editor switched, so a choice made elsewhere since it opened stays.
                    ok = AutomationGroups.switchSkips(app, pkg, skipsBefore, skips);
                    if (ok) ControlOverlayService.pushWindowLayoutPolicy(getApplicationContext());
                }
                // Its IR buttons, then a moved draft's are no longer the first app's.
                boolean irChanged = !irChanges.isEmpty() || moving;
                if (ok && !irChanges.isEmpty()) ok = IrSteps.apply(app, irChanges);
                if (ok && moving) ok = IrSteps.removeApp(app, from);
                if (ok && irChanged) ControlOverlayService.pushWindowLayoutPolicy(app);
                // The name goes with the rule (a removed rule's name was removed with it).
                if (ok && (next.configured() || irSetNow)) ok = AutomationNames.set(getApplicationContext(), pkg, name);
                if (ok && moving) {
                    // A turned-off automation stays off where it went; the old app's rule, name, run choice and
                    // skipped group actions go.
                    if (wasOff && next.configured()) ok = PerAppAutomationSettings.setTurnedOff(app, pkg, true);
                    ok = ok && PerAppAutomationSettings.remove(app, from, leaving);
                    if (ok && !AutomationGroups.skips(app, from).isEmpty())
                        ok = AutomationGroups.saveSkips(app, from, java.util.Set.of());
                    if (ok) ControlOverlayService.pushWindowLayoutPolicy(app);
                }
                // The name was saved after the rule's own push; the popup cards use it.
                if (ok) ControlOverlayService.pushAutomationCards(getApplicationContext());
            }
            catch (RuntimeException unavailable) { ok = false; }
            boolean stored = ok;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                saving = false;
                String then = pendingOpen;  // The automation the Unsaved changes prompt asked to open next
                pendingOpen = null;
                if (stored) {
                    rules = PerAppAutomationSettings.load(this);
                    loadRuleState();
                    setResult(RESULT_OK);
                    selectApp(then, null);
                }
                refreshFooter();
                // Removing the app's rules (or saving them all unchanged) says so.
                Toast.makeText(this, !stored ? "Could not save automation"
                        : next.configured() || !skips.isEmpty() || irSetNow ? "Automation saved" : "Automation removed",
                        Toast.LENGTH_SHORT).show();
            });
        }, "save-automation").start();
    }


    /** The app editor's title row ("When [app] is open", the name link) and, 951, the app's group line. */
    private void addAppHeader(LinearLayout card, String pkg) {
        Button trigger = quietButton("", this::chooseAppForEditor);
        trigger.setTextSize(20);
        trigger.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        trigger.setPaddingRelative(dp(EDITOR_TEXT_INSET), dp(4), dp(EDITOR_TEXT_INSET), dp(4));
        String prefix = "When\u2005";
        String app = name(pkg);
        android.text.SpannableStringBuilder triggerText = new android.text.SpannableStringBuilder(prefix);
        try {
            android.graphics.drawable.Drawable icon = getPackageManager().getApplicationIcon(pkg).mutate();
            icon.setBounds(0, 0, dp(23), dp(23));
            int iconStart = triggerText.length();
            triggerText.append('\uFFFC').append('\u00a0');
            triggerText.setSpan(new android.text.style.ImageSpan(icon, android.text.style.ImageSpan.ALIGN_CENTER),
                    iconStart, iconStart + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        } catch (PackageManager.NameNotFoundException unavailable) {
            // Keep an imported rule readable when its app is absent.
        }
        int appStart = triggerText.length();
        triggerText.append(app);
        // The app name is a choice like every other value: cyan, with its menu chevron.
        triggerText.setSpan(new android.text.style.ForegroundColorSpan(PodUi.CYAN),
                appStart, appStart + app.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        // On the Closes tab the title says when its actions run: "When Settings closes".
        String suffix = editClosing && closesEditable() ? CLOSES_SUFFIX : TRIGGER_SUFFIX;
        triggerText.append(suffix);
        // The chevron ends the line, two spaces after the last word: the whole line opens Choose app. Sized
        // to the header text and centred on its lowercase letters (a 16 dp icon centred on the line sat high and
        // read like a raised "v").
        int chevronStart = triggerText.length();
        triggerText.append('\u00a0').append('\u00a0').append('\ufffc');
        triggerText.setSpan(new HeaderChevronSpan(PodUi.CYAN), chevronStart + 2, chevronStart + 3,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        trigger.setText(triggerText);
        trigger.setContentDescription("When " + app + suffix + ". Choose app");
        // The gear at the right of the title holds the name and the other settings; a set name shows
        // as a grey line under the title (958's name row at the bottom of the card is gone).
        addTitleRow(card, trigger, false);
        addNameLine(card);
        if (memberGroup != null) card.addView(groupMemberLine(), new LinearLayout.LayoutParams(-1, -2));
    }

    // ---- App groups ----

    static final String GROUP_APPS_NONE = "Choose the apps for this group.";
    // Say where the Smart folder lives and that it adds to the chosen apps ("Also add the apps in" read
    // like it added apps to a folder).
    static final String SMART_LABEL = "Also include apps from App Drawer's Smart folder:";
    static final String SMART_NONE = "None";

    /** Loads the groups (the app cards' "+ X", the filter, the link); on the App groups page, its cards. */
    private void refreshGroups() {
        groups = AutomationGroups.load(this);
        updateGroupsLink();
        if (groupsBox == null) return;
        groupsBox.removeAllViews();
        for (AutomationGroups.Group group : groups)
            groupsBox.addView(groupCard(group), new android.view.ViewGroup.LayoutParams(-1, -2));
        boolean none = groups.isEmpty();
        groupsBox.setVisibility(none ? View.GONE : View.VISIBLE);
        if (groupsEmpty != null) groupsEmpty.setVisibility(none ? View.VISIBLE : View.GONE);
        if (groupsHeaderRow != null) groupsHeaderRow.setVisibility(none ? View.GONE : View.VISIBLE);
        if (groupsIntro != null) groupsIntro.setVisibility(none ? View.GONE : View.VISIBLE);
        if (groupsCount != null) groupsCount.setText(groups.size() == 1 ? "1 group" : groups.size() + " groups");
        if (newGroupLink != null) newGroupLink.setEnabled(groups.size() < AutomationGroups.MAX_GROUPS);
    }

    /** A group's card: name, its apps and actions, its switch and ⋮. */
    private LinearLayout groupCard(AutomationGroups.Group group) {
        LinearLayout card = new LinearLayout(this);
        card.setTag("automation-group-card-" + group.id());
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPaddingRelative(dp(14), dp(10), dp(8), dp(10));
        card.setMinimumHeight(dp(72));
        card.setBackground(PodUi.interactivePageCard(12, this));
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(view -> openGroupEditor(group.id()));
        android.widget.ImageView icon = new android.widget.ImageView(this);
        icon.setImageResource(group.smartKind() != null ? R.drawable.ic_smart_folder : R.drawable.ic_folder_outline);
        icon.setImageTintList(android.content.res.ColorStateList.valueOf(group.on() ? PodUi.ACTIVE : PodUi.SECONDARY));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        card.addView(icon, new LinearLayout.LayoutParams(dp(30), dp(30)));
        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        TextView name = PodUi.readingText(this, group.name(), 15, PodUi.TEXT);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        labels.addView(name);
        int count = AutomationGroups.members(this, java.util.List.of(group)).size();
        String actions = AutomationGroups.shortActions(group);
        TextView summary = PodUi.readingText(this, count + (count == 1 ? " app" : " apps")
                + (actions.isEmpty() ? " · No actions yet" : " · " + actions), 13, PerAppAutomationsView.ACTIONS_TEXT);
        summary.setTag("automation-group-summary");
        labels.addView(summary);
        if (!group.on()) {
            TextView status = PodUi.readingText(this, TURNED_OFF, 12, PodUi.SECONDARY);
            labels.addView(status);
        }
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(0, -2, 1f);
        labelParams.setMarginStart(dp(12));
        card.addView(labels, labelParams);
        android.widget.Switch toggle = new android.widget.Switch(this);
        toggle.setTag("automation-group-switch");
        PodUi.styleSwitch(toggle);
        toggle.setShowText(false);
        toggle.setMinWidth(dp(48));
        toggle.setMinHeight(dp(48));
        toggle.setChecked(group.on());
        toggle.setContentDescription(group.name() + (group.on() ? ", on" : ", turned off"));
        toggle.setOnCheckedChangeListener((button, on) -> {
            if (!AutomationGroups.setOn(getApplicationContext(), group.id(), on))
                Toast.makeText(this, "Couldn't change the group. Try again.", Toast.LENGTH_SHORT).show();
            refreshGroups();
            indexedRules = null;
            renderList();
        });
        // The card opens the group editor and lights up, except over the switch (its halo only).
        card.addView(toggle, new LinearLayout.LayoutParams(-2, -2));
        android.widget.ImageButton more = new android.widget.ImageButton(this);
        more.setTag("automation-group-more");
        more.setImageResource(R.drawable.ic_more_vert);
        more.setImageTintList(PodUi.iconFeedbackTint(PodUi.SECONDARY));
        more.setBackground(PerAppAutomationsView.moreHighlight(this));
        more.setContentDescription("More options for " + group.name());
        more.setTooltipText("More options");
        more.setOnClickListener(view -> showGroupMenu(more, group));
        card.addView(more, new LinearLayout.LayoutParams(dp(36), dp(48)));
        card.setOnLongClickListener(view -> { showGroupMenu(more, group); return true; });
        return card;
    }

    private void showGroupMenu(View anchor, AutomationGroups.Group group) {
        if (saving || hasUnsavedChanges()) return;
        showMenu(anchor, group.name(), new String[]{"Edit", "Remove group"}, new int[]{GLYPH_EDIT, GLYPH_REMOVE},
                new String[]{"automation-group-menu-edit", "automation-group-menu-remove"},
                new Runnable[]{() -> openGroupEditor(group.id()), () -> confirmRemoveGroup(group.id())},
                new boolean[]{true, true}, true);
    }

    /** Opens a group (or, with null, a new one) in the editor. */
    private void openGroupEditor(String id) {
        if (saving || hasUnsavedChanges()) return;
        hideKeyboard();
        groups = AutomationGroups.load(this);
        AutomationGroups.Group group = id == null ? null : AutomationGroups.find(groups, id);
        if (group == null && groups.size() >= AutomationGroups.MAX_GROUPS) return;
        selectedPackage = savedPackage = null;
        connectSelected = false;
        memberGroup = null;
        skipDraft = skipSaved = java.util.Set.of();
        editingGroup = group != null ? group.id() : AutomationGroups.newId(groups);
        draft = saved = group != null ? group.rule() : PerAppAutomationSettings.DEFAULT;
        leaveSaved = GestureLeave.get(this, group != null ? group.id() : null);
        leaveDraft = leaveSaved.clone();
        // A new group starts with a name to save (so Save shows), and no apps or actions yet.
        nameDraft = group != null ? group.name() : AutomationGroups.nextName(groups);
        nameSaved = group != null ? group.name() : "";
        groupAppsDraft = groupAppsSaved = group != null ? group.apps() : List.of();
        groupSmartDraft = groupSmartSaved = group != null ? group.smart() : "";
        groupOnSaved = group == null || group.on();
        groupBaseline = group;
        letFinishSaved = letFinishDraft = group != null
                && AutomationGroups.letFinishGroups(this).contains(group.id());
        atBootSaved = atBootDraft = false;
        editMode = openingMode(null, draft.configuredIn(PerAppAutomationSettings.SINGLE),
                draft.configuredIn(PerAppAutomationSettings.MULTI));
        renderList();
        renderEditor(null);
    }

    private void closeGroupEditor() {
        editingGroup = null;
        groupBaseline = null;
        draft = saved = PerAppAutomationSettings.DEFAULT;
        nameDraft = nameSaved = "";
        leaveSaved = new int[]{GestureLeave.EARLIER, GestureLeave.EARLIER};
        leaveDraft = leaveSaved.clone();
        groupAppsDraft = groupAppsSaved = List.of();
        groupSmartDraft = groupSmartSaved = "";
        letFinishSaved = letFinishDraft = false;
        renderEditor(null);
        renderList();
        refreshGroups();
    }

    /** The group editor's top: its name (Rename), its apps (Choose apps) and the optional Smart folder. */
    private void addGroupHeader(LinearLayout card) {
        TextView title = PodUi.readingText(this, nameDraft, 20, PodUi.TEXT);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setTag("automation-group-title");
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setPaddingRelative(dp(EDITOR_TEXT_INSET), dp(10), dp(EDITOR_TEXT_INSET), dp(4));
        // Rename group moved into the gear at the right of the name (949's TitleRow link).
        addTitleRow(card, title, true);
        // Its apps, and Choose apps.
        TextView apps = PodUi.readingText(this, "", 13, PodUi.SECONDARY);
        apps.setTag("automation-group-apps");
        apps.setMinHeight(dp(40));
        apps.setGravity(Gravity.CENTER_VERTICAL);
        apps.setPaddingRelative(dp(EDITOR_TEXT_INSET), 0, dp(EDITOR_TEXT_INSET), 0);
        android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder();
        if (groupAppsDraft.isEmpty()) {
            text.append(GROUP_APPS_NONE);
            text.setSpan(new android.text.style.ForegroundColorSpan(groupSmartDraft.isEmpty()
                    ? PodUi.WARNING : PodUi.SECONDARY), 0, text.length(), 0);
        } else {
            List<String> names = new ArrayList<>();
            for (String pkg : groupAppsDraft) names.add(name(pkg));
            names.sort(String.CASE_INSENSITIVE_ORDER);
            String shown = String.join(", ", names.subList(0, Math.min(3, names.size())));
            if (names.size() > 3) shown += " and " + (names.size() - 3) + " more";
            text.append(shown);
            text.setSpan(new android.text.style.ForegroundColorSpan(PodUi.TEXT), 0, text.length(), 0);
        }
        text.append("  ·  ");
        int link = text.length();
        text.append("Choose apps ›");
        text.setSpan(new android.text.style.ForegroundColorSpan(PodUi.CYAN), link, text.length(), 0);
        apps.setText(text);
        apps.setClickable(true);
        apps.setFocusable(true);
        apps.setContentDescription(groupAppsDraft.size() + " apps chosen. Choose apps");
        apps.setOnClickListener(view -> chooseGroupApps());
        PodUi.linkHover(apps);
        card.addView(apps, new LinearLayout.LayoutParams(-2, -2));
        // The optional App Drawer Smart folder: its apps join the group too (nothing is added to the drawer).
        LinearLayout smartBlock = sentenceBlock(card, "Smart folder");
        PhraseRow sentence = new PhraseRow(this);
        smartBlock.addView(sentence, new LinearLayout.LayoutParams(-2, -2));
        TextView smartLabel = phraseLabel(SMART_LABEL, 0);
        smartLabel.setTextColor(PodUi.SECONDARY);
        LinearLayout smartPhrase = phrase(smartLabel, sentence);
        List<DrawerSmartFolders.Kind> kinds = DrawerSmartFolders.categories();
        String[] labels = new String[kinds.size() + 1];
        labels[0] = SMART_NONE;
        int selectedIndex = 0;
        for (int i = 0; i < kinds.size(); i++) {
            labels[i + 1] = kinds.get(i).title;
            if (kinds.get(i).id.equals(groupSmartDraft)) selectedIndex = i + 1;
        }
        PodUi.Selector smart = inlineOption(smartPhrase, "Smart folder", labels, selectedIndex, 0, index -> {
            groupSmartDraft = index == 0 ? "" : kinds.get(index - 1).id;
            renderEditor(null);
            draftChanged();
        });
        smart.setTag("automation-group-smart");
        // A Smart folder another group uses would give this group none of its apps (an app is in one
        // group), so it's greyed out with that group's name. The one this group already has stays choosable.
        Map<String, String> owners = smartFolderOwners(groups, editingGroup);
        String[] hints = new String[labels.length];
        for (int i = 0; i < kinds.size(); i++) {
            String owner = owners.get(kinds.get(i).id);
            if (owner == null) continue;
            hints[i + 1] = SMART_USED_BY + owner;
        }
        smart.setOptionHints(hints);
        for (int i = 0; i < kinds.size(); i++)
            if (hints[i + 1] != null && i + 1 != selectedIndex) smart.setOptionEnabled(i + 1, false);
        if (!groupSmartDraft.isEmpty()) {
            String owner = owners.get(groupSmartDraft);
            // The group keeps using the folder when the App Drawer hides it or turns Smart folders off, so say
            // so (its apps would otherwise seem to join from nowhere).
            String drawer = !DrawerPrefs.smartFolders(this) ? "Smart folders are off in the App Drawer, but this "
                    + "group still includes that folder's apps."
                    : DrawerPrefs.smartHidden(this).contains(groupSmartDraft) ? "That Smart folder is hidden in the "
                    + "App Drawer, but this group still includes its apps." : null;
            TextView note = detail(smartBlock, owner != null
                    ? owner + " uses this Smart folder too. Its apps go to whichever group was made first."
                    : drawer != null ? drawer
                    : "New apps in that App Drawer Smart folder join this group by themselves.");
            note.setTag("automation-group-smart-note");
        }
        // Closer to the apps line and the tabs (the rows keep their touch height; only the empty space
        // above and below the line's text overlaps them).
        LinearLayout.LayoutParams smartParams = (LinearLayout.LayoutParams) smartBlock.getLayoutParams();
        smartParams.setMargins(0, -dp(6), 0, groupSmartDraft.isEmpty() ? -dp(6) : 0);
        smartBlock.setLayoutParams(smartParams);
    }

    static final String SMART_USED_BY = "Used by ";

    private void chooseGroupApps() {
        hideKeyboard();
        Map<String, String> notes = groupAppNotes(this, groups, editingGroup);
        LauncherAppPicker.showMany(this, "Apps in " + nameDraft, groupAppsDraft, notes, chosen -> {
            if (chosen.size() > AutomationGroups.MAX_APPS) chosen = chosen.subList(0, AutomationGroups.MAX_APPS);
            groupAppsDraft = List.copyOf(chosen);
            renderEditor(null);
            draftChanged();
        });
    }

    /**
     * Choose apps' grey lines: apps already in another group. Apps that are there through its Smart folder
     * too (picking one by hand moves it here, since a hand-picked app wins over a Smart folder).
     */
    static Map<String, String> groupAppNotes(android.content.Context context, List<AutomationGroups.Group> groups,
            String editing) {
        Map<String, String> notes = new java.util.HashMap<>();
        Map<String, String> names = new java.util.HashMap<>();
        for (AutomationGroups.Group other : groups) {
            names.put(other.id(), other.name());
            if (other.id().equals(editing)) continue;
            for (String pkg : other.apps()) notes.putIfAbsent(pkg, "In " + other.name() + " (moves here)");
        }
        for (Map.Entry<String, String> member : AutomationGroups.members(context, groups).entrySet()) {
            String group = member.getValue();
            if (group.equals(editing) || notes.containsKey(member.getKey()) || !names.containsKey(group)) continue;
            notes.put(member.getKey(), "In " + names.get(group) + " through its Smart folder (moves here)");
        }
        return notes;
    }

    /** The groups other than {@code editing} that use each Smart folder (id to the first such group). */
    static Map<String, String> smartFolderOwners(List<AutomationGroups.Group> groups, String editing) {
        Map<String, String> owners = new java.util.LinkedHashMap<>();
        for (AutomationGroups.Group other : groups)
            if (!other.id().equals(editing) && !other.smart().isEmpty()) owners.putIfAbsent(other.smart(), other.name());
        return owners;
    }

    private void saveGroup() {
        if (saving || editingGroup == null) return;
        // A Silent or Off fan mode, while its apps show or when its last app closes, asks first.
        confirmFan(draft, saved, "Save", () -> {}, this::storeGroup);
    }

    private void storeGroup() {
        saving = true;
        refreshFooter();
        AutomationGroups.Group group = new AutomationGroups.Group(editingGroup, nameDraft, groupOnSaved,
                groupSmartDraft, groupAppsDraft, draft.withoutUnusedWaits());
        boolean finish = letFinishDraft, finishBefore = letFinishSaved;
        AutomationGroups.Group original = groupBaseline;
        int[] leave = GestureLeave.effective(group.rule(), leaveDraft), leaveBefore = leaveSaved.clone();
        new Thread(() -> {
            boolean ok;
            try {
                // The group's "If it starts again" and "When you leave the app" choices go with it, and only while
                // nothing changed elsewhere since the editor opened.
                ok = AutomationGroups.saveEdited(getApplicationContext(), group, original, finish, finishBefore,
                        leave, leaveBefore);
                if (ok) ControlOverlayService.pushAutomationCards(getApplicationContext());
            } catch (RuntimeException unavailable) { ok = false; }
            boolean stored = ok;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                saving = false;
                if (stored) {
                    groups = AutomationGroups.load(this);
                    setResult(RESULT_OK);
                    closeGroupEditor();
                    indexedRules = null;
                    renderList();
                }
                refreshFooter();
                Toast.makeText(this, stored ? "Group saved" : "Could not save the group", Toast.LENGTH_SHORT).show();
            });
        }, "save-group").start();
    }

    private void confirmRemoveGroup(String id) {
        AutomationGroups.Group group = AutomationGroups.find(groups, id);
        if (group == null) return;
        ToolkitDialog.builder(this).setTitle("Remove the " + group.name() + " group?")
                .setMessage("Its apps keep their own automations.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove", (dialog, which) -> {
                    boolean ok = AutomationGroups.remove(getApplicationContext(), id);
                    if (ok) ControlOverlayService.pushAutomationCards(this);
                    groups = AutomationGroups.load(this);
                    if (editingGroup != null) closeGroupEditor(); else refreshGroups();
                    indexedRules = null;
                    renderList();
                    Toast.makeText(this, ok ? "Group removed" : "Could not remove the group", Toast.LENGTH_SHORT).show();
                }).show();
    }

    /** Card ⋮ Leave group: the app leaves its hand-picked group (its own automation stays). */
    private void leaveGroup(String pkg, AutomationGroups.Group group) {
        List<String> apps = new ArrayList<>(group.apps());
        apps.remove(pkg);
        boolean ok = AutomationGroups.save(getApplicationContext(), group.withApps(apps));
        if (ok) ControlOverlayService.pushAutomationCards(this);
        groups = AutomationGroups.load(this);
        refreshGroups();
        indexedRules = null;
        renderList();
        Toast.makeText(this, ok ? name(pkg) + " left " + group.name() : "Could not change the group",
                Toast.LENGTH_SHORT).show();
    }

    /** Under an app's title: "In the Video apps group ›" (opens the group). */
    private TextView groupMemberLine() {
        AutomationGroups.Group group = memberGroup;
        TextView line = PodUi.readingText(this, "", 13, PodUi.SECONDARY);
        line.setTag("automation-member-group");
        line.setMinHeight(dp(36));
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPaddingRelative(dp(EDITOR_TEXT_INSET), 0, dp(EDITOR_TEXT_INSET), 0);
        android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder("In the ");
        int start = text.length();
        text.append(group.name());
        text.setSpan(new android.text.style.ForegroundColorSpan(PodUi.CYAN), start, text.length(), 0);
        text.append(" group").append(group.on() ? "" : " (turned off)").append(" ›");
        line.setText(text);
        line.setClickable(true);
        line.setFocusable(true);
        line.setContentDescription("In the " + group.name() + " group. Open the group");
        line.setOnClickListener(view -> {
            if (hasUnsavedChanges()) {
                Toast.makeText(this, "Save or discard this app's changes first", Toast.LENGTH_SHORT).show();
                return;
            }
            openGroupEditor(group.id());
        });
        PodUi.linkHover(line);
        return line;
    }

    // ---- A Multi-window gesture mode needs the app fullscreen ----
    static final String FULLSCREEN_MISSING = "Not set to go fullscreen when it opens";
    static final String FULLSCREEN_FIX = "Make it fullscreen";

    /** "Not set to go fullscreen when it opens · Make it fullscreen": the link sets "When it opens" to fullscreen. */
    private TextView fullscreenLine(LinearLayout block) {
        TextView line = PodUi.readingText(this, "", 13, PodUi.SECONDARY);
        line.setTag("automation-gesture-fullscreen");
        line.setPaddingRelative(dp(EDITOR_ACTION_INDENT), 0, 0, dp(4));
        line.setMinHeight(dp(32));
        line.setGravity(Gravity.CENTER_VERTICAL);
        android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder(FULLSCREEN_MISSING + "  ·  ");
        int start = text.length();
        text.append(FULLSCREEN_FIX);
        text.setSpan(new android.text.style.ForegroundColorSpan(PodUi.CYAN), start, text.length(), 0);
        line.setText(text);
        line.setContentDescription(FULLSCREEN_MISSING + ". " + FULLSCREEN_FIX);
        line.setClickable(true);
        line.setFocusable(true);
        line.setOnClickListener(view -> {
            draft = draft.withOpen(PerAppAutomationSettings.OPEN_FULLSCREEN);
            syncRows();
            draftChanged();
        });
        line.setVisibility(View.GONE);
        block.addView(line, new LinearLayout.LayoutParams(-2, -2));
        PodUi.linkHover(line);
        return line;
    }

    /** Whether a new window of the app goes fullscreen: its own "When it opens", else its group's. */
    private boolean opensFullscreen() {
        int open = draft.open();
        if (open == 0) {
            AutomationGroups.Group group = memberGroup;
            if (group == null || !group.on() || editingGroup != null || selectedPackage == null
                    || skipDraft.contains(AutomationGroups.OPEN)) return false;
            open = PerAppAutomationSettings.adaptForApp(group.rule(), selectedPackage, getPackageName()).open();
        }
        return open != 0 && PerAppAutomationSettings.openAction(open) == PerAppAutomationSettings.OPEN_FULLSCREEN;
    }

    /**
     * Under an action of an app in a group: what the group sets there ("Video apps sets Landscape · Skip here"), that
     * the app skips it ("Use here"), or that the app's own choice overrides it.
     */
    private void groupNote(LinearLayout block, String field) {
        TextView note = PodUi.readingText(this, "", 13, PodUi.SECONDARY);
        note.setTag("automation-group-note-" + field);
        note.setPaddingRelative(dp(EDITOR_ACTION_INDENT), 0, 0, dp(4));
        note.setMinHeight(dp(32));
        note.setGravity(Gravity.CENTER_VERTICAL);
        note.setVisibility(View.GONE);
        block.addView(note, new LinearLayout.LayoutParams(-2, -2));
        rowSync.add(() -> syncGroupNote(note, field));
    }

    private void syncGroupNote(TextView note, String field) {
        AutomationGroups.Group group = memberGroup;
        if (group == null || editingGroup != null || selectedPackage == null) { note.setVisibility(View.GONE); return; }
        PerAppAutomationSettings.Rule fitted = PerAppAutomationSettings.adaptForApp(group.rule(), selectedPackage,
                getPackageName());
        if (!AutomationGroups.set(fitted, field)) { note.setVisibility(View.GONE); return; }
        String value = groupValue(fitted, field);
        boolean own = AutomationGroups.set(draft, field);
        boolean skipped = skipDraft.contains(field);
        android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder();
        String action = null;
        if (own) text.append("Overrides ").append(group.name()).append(" (").append(value).append(")");
        else if (skipped) {
            text.append(group.name()).append("'s ").append(value).append(" is skipped here  ·  ");
            action = "Use here";
        } else {
            text.append(group.name()).append(" sets ").append(value).append("  ·  ");
            action = "Skip here";
        }
        if (action != null) {
            int start = text.length();
            text.append(action);
            text.setSpan(new android.text.style.ForegroundColorSpan(PodUi.CYAN), start, text.length(), 0);
        }
        note.setText(text);
        note.setVisibility(View.VISIBLE);
        note.setClickable(action != null);
        note.setFocusable(action != null);
        note.setOnClickListener(action == null ? null : view -> {
            java.util.Set<String> next = new java.util.HashSet<>(skipDraft);
            if (!next.remove(field)) next.add(field);
            skipDraft = next;
            syncRows();
            draftChanged();
        });
        note.setContentDescription(text.toString().replace("  ·  ", ". "));
    }

    /** The group's value for one action, as the app editor names it. */
    private String groupValue(PerAppAutomationSettings.Rule rule, String field) {
        return switch (field) {
            case AutomationGroups.LAYOUT -> rule.layout().label;
            case AutomationGroups.LAYOUT_MULTI -> rule.layoutMulti().label;
            case AutomationGroups.POSITION -> WindowPositionRules.label(rule.position());
            case AutomationGroups.AI3D -> rule.ai3d() == Ai3dRules.ENABLE ? "AI 3D on" : "AI 3D off";
            case AutomationGroups.AI3D_MULTI -> rule.ai3dMulti() == Ai3dRules.ENABLE ? "AI 3D on" : "AI 3D off";
            case AutomationGroups.GESTURE -> gestureLabel(rule.gesture());
            case AutomationGroups.GESTURE_MULTI -> gestureLabel(rule.gestureMulti());
            case AutomationGroups.OPEN -> (rule.open() & PerAppAutomationSettings.OPEN_FULLSCREEN) != 0
                    ? "Make it fullscreen" : "Recenter view";
            case AutomationGroups.FAN -> "Fan " + InairSettings.FAN_LABELS.get(rule.fan());
            default -> "";
        };
    }

    // ---- Automation names ----
    static final String RENAME = "Rename";
    // The gear menu and the card's ⋮ menu say what they name ("Rename" alone read like renaming the app).
    static final String NAME_THIS = "Name this automation", RENAME_AUTOMATION = "Rename automation",
            RENAME_GROUP = "Rename group";
    static final String NAME_NOTE = "Shown on the card in place of its actions, and in Recent runs, the run popup and "
            + "the Run automation choices. Leave it empty to show the actions.";

    /** "Name this automation" until a name is set, then "Rename automation". */
    static String nameAction(String name) {
        return name == null || name.isEmpty() ? NAME_THIS : RENAME_AUTOMATION;
    }

    /** A set name, as a grey line under the title (naming is in the gear menu). */
    private void addNameLine(LinearLayout card) {
        if (nameDraft.isEmpty()) return;
        TextView line = PodUi.readingText(this, "Name: " + nameDraft, 13, PodUi.SECONDARY);
        line.setTag("automation-editor-name");
        line.setSingleLine(true);
        line.setEllipsize(android.text.TextUtils.TruncateAt.END);
        line.setPaddingRelative(dp(EDITOR_TEXT_INSET), 0, dp(EDITOR_TEXT_INSET), dp(2));
        card.addView(line, new LinearLayout.LayoutParams(-1, -2));
    }

    // ---- The gear menu ----
    static final String GEAR = "Automation settings";
    static final String AGAIN_TITLE = "If it starts again before it's done";
    static final String STILL_RUNNING_MESSAGE = "Still running from the last start. It's set to let that run finish "
            + "(its gear menu).";
    static final String START_OVER = "Start over", LET_FINISH = "Let it finish", DEFAULT_MARK = " (default)";
    static final String START_OVER_HINT = "Stops the earlier run and starts again.";
    static final String LET_FINISH_HINT = "Skips the new start until the earlier run ends.";
    static final String AT_BOOT = "Also run at Pod startup";
    static final String AT_BOOT_HINT = "Runs on automatic startup with a display connected. Manual access setup skips this run.";
    static final String GROUP_AGAIN_HINT = "Its apps follow this unless they choose their own.";
    static final String OVERLAP_TITLE = "When automations overlap";
    static final String OVERLAP_HELP =
            "This is what happens when an automation starts again before it has finished. Choose one in its gear menu:\n\n"
            + "**Start over (default):** stops the earlier run and starts from the top.\n"
            + "**Let it finish:** skips the new start. Recent runs shows the skip.\n\n"
            + "**Always the same**\n"
            + "• A run stops if the display is unplugged for 3 seconds, 3D mode switches back, or the app's window closes.\n"
            + "• Each window of an app gets its own run.\n"
            + "• The external display automation runs first, then the 3D ones.\n"
            + "• An app's own actions win over its group's.\n"
            + "• A gesture mode you pick yourself stays until you leave the app.";
    private static final int GEAR_MENU_DP = 360;

    private android.widget.PopupWindow gearMenu;

    /**
     * The editor card's title line with the gear at its right (all automation editors). The gear's icon
     * sits as far from the card's edge as the title's text does on the left.
     */
    private void addTitleRow(LinearLayout card, View title, boolean fill) {
        LinearLayout row = new LinearLayout(this);
        row.setTag("automation-title-gear-row");
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        FrameLayout slot = new FrameLayout(this);
        slot.setClipChildren(false);
        slot.addView(title, new FrameLayout.LayoutParams(fill ? -1 : -2, -2, Gravity.START | Gravity.CENTER_VERTICAL));
        row.addView(slot, new LinearLayout.LayoutParams(0, -2, 1f));
        HeaderGear gear = new HeaderGear(this, GEAR);
        gear.setTag("automation-gear");
        gear.setOnClickListener(this::showGearMenu);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(44), dp(44));
        // HeaderGear draws a 22 dp icon in the middle of its 44 dp target, 11 dp in from each side.
        params.setMarginEnd(dp(EDITOR_TEXT_INSET) - dp(11));
        params.setMarginStart(dp(8));
        row.addView(gear, params);
        card.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    /** The automation's Recent runs keys: its card's tabs, or a group's own close actions and its apps. */
    private java.util.Set<String> automationKeys() {
        if (connectSelected && editingTrigger != null) {
            ConnectAutomation.Trigger sibling = siblingTrigger(editingTrigger);
            return sibling != null ? java.util.Set.of(editingTrigger.resultKey, sibling.resultKey)
                    : editingTrigger == ConnectAutomation.Trigger.CONNECT
                    ? java.util.Set.of(editingTrigger.resultKey, DisconnectAutomation.RESULT_KEY)
                    : java.util.Set.of(editingTrigger.resultKey);
        }
        if (editingGroup != null) {
            java.util.Set<String> keys = new java.util.HashSet<>();
            keys.add(AutomationGroups.closeKey(editingGroup));
            AutomationGroups.members(this, groups).forEach((pkg, id) -> { if (id.equals(editingGroup)) keys.add(pkg); });
            return keys;
        }
        return selectedPackage == null ? java.util.Set.of() : java.util.Set.of(selectedPackage);
    }

    /** Preview the fields shown in the editor. No Test, privilege call, rule write or IR probe. */
    private void showAutomationPreview(String who) {
        if (saving || isFinishing() || isDestroyed()) return;
        boolean disconnect = connectSelected && disconnectTab;
        boolean closing = !connectSelected && closingEditor();
        boolean multi = editMode == PerAppAutomationSettings.MULTI;
        boolean group = !connectSelected && editingGroup != null;
        String pkg = selectedPackage;
        List<String> steps = new ArrayList<>();
        List<String> checks = new ArrayList<>();
        List<String> conditions = new ArrayList<>();
        String trigger;
        String ir = null;
        boolean enabled;
        if (disconnect) {
            trigger = DISCONNECT_TITLE;
            enabled = disconnectDraft.on();
            if (disconnectDraft.closeApps()) {
                previewWait(steps, Math.max(DisconnectAutomation.SETTLE_SECONDS, disconnectDraft.delay()));
                steps.add(DisconnectAutomation.CLOSE_LABEL);
                conditions.add("Reconnecting the display cancels pending app closures.");
            }
            if (disconnectDraft.show() == DisconnectAutomation.SHOW_NOTHING) {
                conditions.add("No widget will open on disconnect.");
            } else if (!AppPreferences.isWidgetDeckEnabled(this)) {
                checks.add("Widget Deck is off. The Pod cannot show the selected widget.");
            } else {
                String page = disconnectDraft.show() == DisconnectAutomation.SHOW_PREFERRED
                        ? AppPreferences.getPreferredHomeWidget(this).label
                        : DisconnectAutomation.showLabel(disconnectDraft.show());
                conditions.add("Widget on disconnect · " + page);
            }
            ir = IrSteps.disconnect();
        } else if (connectSelected || closing) {
            trigger = closing ? (group ? "When the last group app closes" : "When the app closes")
                    : editingTrigger.title;
            ConnectAutomation.Rule rule = closing ? draft.closes().rule(editMode) : connectDraft.in(editMode);
            enabled = closing ? !offApps.contains(closeOwner()) : connectDraft.on();
            if (connectSelected) ir = IrSteps.display(editingTrigger, editMode);
            else if (!group && pkg != null) ir = IrSteps.close(pkg, editMode);
            boolean cleanup = closing && draft.closes().companions(editMode);
            if (rule.configured() || cleanup || ir != null && irSet(ir)) previewWait(steps, rule.waitBefore());
            if (cleanup) steps.add(CLOSE_COMPANIONS_LABEL);
            if (rule.desktopFirst()) steps.add(ConnectAutomation.DESKTOP_LABEL);
            if (rule.gapAfterDesktop()) previewWait(steps, rule.waitAfterDesktop());
            for (String target : rule.apps()) {
                steps.add("Open " + name(target));
                checkPreviewApp(target, checks);
            }
            if (rule.enableAi3d()) {
                steps.add("Enable AI 3D after the app opens");
                conditions.add("AI 3D needs 3D display mode and a supported app window.");
            }
            if (rule.gapAfterApp()) previewWait(steps, rule.waitAfterApp());
            if (rule.recenter()) steps.add(ConnectAutomation.RECENTER_LABEL);
            if (rule.gapAfterRecenter()) previewWait(steps, rule.waitAfterRecenter());
            if (rule.open() != ConnectAutomation.NOTHING) steps.add("Show " + ConnectAutomation.OPEN_LABELS[rule.open()]);
            if (rule.gapAfterShow()) previewWait(steps, rule.waitAfterShow());
            if (rule.gestureSet()) steps.add("Gesture mode · " + gestureLabel(rule.gesture()));
            previewFan(rule.fan(), steps, checks);
            if (rule.skipAppWhenOpen() && rule.apps().stream().anyMatch(t -> !ConnectAutomation.shortcut(t))) {
                conditions.add(switch (rule.existingApp()) {
                    case CLOSE_OTHERS -> "If the app is already open, other windows may close.";
                    case BRING_FORWARD -> "Bring the existing window forward instead of opening it again.";
                    default -> "Skip opening apps that are already open.";
                });
            }
            if (rule.skipDrawerWhenOpen() && rule.open() == ConnectAutomation.APP_DRAWER)
                conditions.add("Skip the app drawer if an app is already open.");
            if (closing) conditions.add("Reopening the app or changing the display can cancel remaining steps.");
            else {
                if (editingTrigger == ConnectAutomation.Trigger.CONNECT && atBootDraft)
                    conditions.add("Also runs at startup with a display connected.");
                conditions.add(editingTrigger == ConnectAutomation.Trigger.CONNECT
                        ? "Disconnecting the display stops pending steps."
                        : "Disconnecting the display or changing 3D display mode stops pending steps.");
            }
        } else {
            if (draft == null) return;
            trigger = group ? "When a group app opens" : "When the app opens";
            enabled = pkg == null || !offApps.contains(pkg);
            String subject = group && !groupAppsDraft.isEmpty() ? groupAppsDraft.get(0) : pkg;
            if (subject == null) subject = getPackageName();
            for (String line : modeParts(subject, draft, editMode, false, this::name, false))
                if (!line.startsWith("On close") && !line.startsWith("Companions:")) steps.add(line);
            if (multi) for (String app : draft.companions()) {
                steps.add("Open companion · " + name(app));
                checkPreviewApp(app, checks);
                if (app.equals(pkg)) checks.add("A companion is also the triggering app.");
            }
            previewFan(draft.fan(), steps, checks);
            if (!group && pkg != null) {
                ir = IrSteps.open(pkg, editMode);
                checkPreviewApp(pkg, checks);
            }
            if (draft.ai3d(editMode) != Ai3dRules.UNCHANGED)
                conditions.add("AI 3D needs 3D display mode and a supported app window.");
            if (multi && draft.gesture(editMode) != PerAppAutomationSettings.UNCHANGED)
                conditions.add("The selected gesture mode needs the app in fullscreen.");
            if (draft.fan() >= 0) conditions.add(multi
                    ? "Visible apps share one fan mode. Auto takes priority, then Silent, then Off."
                    : "The fan rule follows the focused app.");
            conditions.add("Opening actions have separate timers. Closing the window can cancel pending steps.");
        }
        if (group) {
            List<String> members = new ArrayList<>();
            for (String app : groupAppsDraft) members.add(name(app));
            if (members.isEmpty()) checks.add("Choose apps for this group.");
            else conditions.add("Group apps · " + String.join(", ", members));
        }
        if (ir != null && irSet(ir)) {
            String target = irDraft.get(ir);
            IrRemotes.Remote remote = IrRemotes.find(this, IrSend.id(target));
            if (remote == null || remote.code(IrSend.key(target)) == null)
                checks.add("The IR remote or its recording is missing. Choose a learned button.");
            if (remote != null) {
                String via = remote.via == IrBlaster.VIA_USB ? "USB IR" : remote.via == IrBlaster.VIA_HUB
                        ? "IR hub" : "Automatic (USB IR or IR hub)";
                conditions.add(irPart(irDraft, ir) + " · " + via + ". The emitter must be ready.");
            }
        }
        if (!disconnect) {
            int active = windowMode == ExternalShortcutPolicy.SINGLE ? PerAppAutomationSettings.SINGLE
                    : windowMode == ExternalShortcutPolicy.MULTI ? PerAppAutomationSettings.MULTI : 0;
            if (active != 0 && active != editMode) checks.add(modeNote(active));
        }
        if (!enabled) checks.add("This automation is turned off.");
        if (!PrivilegeBridge.get(this).isConnected()) checks.add("Toolkit controls are disconnected. Check Shizuku or Root before testing.");
        if (steps.isEmpty() && (ir == null || !irSet(ir)) && !disconnect)
            checks.add("No actions on this tab. Check the other window mode or trigger.");
        if (!disconnect && !closing) conditions.add(letFinishDraft
                ? "A new start is skipped while the current run finishes."
                : "Starting again stops the remaining steps of the previous run.");
        String tab = disconnect ? trigger : trigger + " · " + (multi ? ActionList.MULTI : ActionList.SINGLE);
        String title = nameDraft != null && !nameDraft.isBlank() ? nameDraft
                : disconnect ? null : who;
        AutomationPreview.show(this, title, tab, hasUnsavedChanges(), checks, steps, conditions,
                connectSelected && !disconnect || closing);
    }

    private void previewFan(int mode, List<String> steps, List<String> checks) {
        if (mode < 0) return;
        if (!hasFan) checks.add("Fan control is unavailable on this Pod.");
        else if (mode > 0 && FanHeatRule.on(this) > 0)
            checks.add("The heat rule can override this fan choice with Auto while the Pod is hot.");
        if (mode < InairSettings.FAN_LABELS.size()) steps.add("Fan mode · " + InairSettings.FAN_LABELS.get(mode));
    }

    private static void previewWait(List<String> steps, int seconds) {
        if (seconds > 0) steps.add("Wait " + AutomationWait.shortLabel(seconds));
    }

    private void checkPreviewApp(String target, List<String> checks) {
        LaunchTarget parsed = LaunchTarget.parse(target);
        if (parsed == null) { checks.add("Choose the app again. Its target is unavailable."); return; }
        try {
            if (!getPackageManager().getApplicationInfo(parsed.packageName, 0).enabled)
                checks.add(name(target) + " is disabled.");
        } catch (PackageManager.NameNotFoundException unavailable) {
            checks.add("Toolkit cannot find " + name(target) + ". Check the app before testing.");
        }
    }

    /** The editor's gear menu. Its choices go into the draft (Save keeps them), like the card's rows. */
    private void showGearMenu(View anchor) {
        if (saving || gearMenu != null && gearMenu.isShowing()) return;
        if (anchor == null || !anchor.isAttachedToWindow()) return;
        boolean app = selectedPackage != null && editingGroup == null && !connectSelected;
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setTag("automation-gear-menu");
        list.setPadding(dp(4), dp(4), dp(4), dp(4));
        list.setBackground(PodUi.roundRect(PodUi.DIALOG_FILL, PodUi.PAGE_CARD_BORDER, 12, this));
        android.widget.PopupWindow popup = new android.widget.PopupWindow(list, -2, -2, true);
        // Recent runs first (the one used most), then naming, then an app's own items.
        String who = connectSelected ? AutomationNames.orElse(this, editingTrigger.resultKey, editingTrigger.title)
                : editingGroup != null ? nameDraft : AutomationNames.orElse(this, selectedPackage, name(selectedPackage));
        java.util.Set<String> keys = automationKeys();
        gearRow(list, popup, RECENT_RUNS, GLYPH_RECENT, null, "automation-gear-recent", true,
                () -> showRecentRuns(keys, who));
        gearRow(list, popup, "Preview automation", GLYPH_LIST, null, "automation-gear-preview", true,
                () -> showAutomationPreview(who));
        String naming = editingGroup != null ? RENAME_GROUP : nameAction(nameDraft);
        gearRow(list, popup, naming, GLYPH_RENAME, nameDraft.isEmpty() ? null : nameDraft, "automation-gear-name",
                true, this::renameFromEditor);
        if (app) {
            // Like the card's ⋮ menu, these act on the saved automation.
            boolean clean = !hasUnsavedChanges() && saved.configured();
            gearRow(list, popup, COPY_RULE, GLYPH_COPY, clean ? null : "Save first", "automation-gear-copy", clean,
                    () -> copyRule(selectedPackage));
            AutomationGroups.Group group = memberGroup;
            if (group != null && group.apps().contains(selectedPackage)) {
                boolean free = !hasUnsavedChanges();
                gearRow(list, popup, LEAVE_GROUP, GLYPH_REMOVE, group.name(), "automation-gear-leave", free, () -> {
                    String pkg = selectedPackage;
                    leaveGroup(pkg, group);
                    selectApp(pkg, null);
                });
            }
        }
        gearDivider(list);
        if (connectSelected && editingTrigger == ConnectAutomation.Trigger.CONNECT) {
            TextView boot = choiceRow(AT_BOOT, AT_BOOT_HINT, false, atBootDraft, () -> {
                popup.dismiss();
                atBootDraft = !atBootDraft;
                draftChanged();
            });
            boot.setTag("automation-gear-at-boot");
            list.addView(boot, new LinearLayout.LayoutParams(-1, -2));
            gearDivider(list);
        }
        TextView heading = PodUi.readingText(this, AGAIN_TITLE + "  ", 12, PodUi.SECONDARY);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        heading.setTag("automation-gear-again");
        heading.setCompoundDrawablesRelative(null, null, new QuestionGlyph(this), null);
        heading.setCompoundDrawablePadding(dp(4));
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setMinHeight(dp(40));
        heading.setPaddingRelative(dp(12), dp(4), dp(12), 0);
        heading.setClickable(true);
        heading.setFocusable(true);
        heading.setContentDescription(AGAIN_TITLE + ". " + OVERLAP_TITLE);
        heading.setBackground(PodUi.menuRowBackground(this));
        heading.setOnClickListener(view -> {
            popup.dismiss();
            showOverlapHelp();
        });
        list.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        String hint = editingGroup != null ? GROUP_AGAIN_HINT : app && memberGroup != null
                ? memberGroup.name() + " group: " + (AutomationGroups.groupLetFinish(this, selectedPackage)
                        ? LET_FINISH : START_OVER) : null;
        if (hint != null) {
            TextView line = PodUi.readingText(this, hint, 12, PodUi.SECONDARY);
            line.setTag("automation-gear-again-hint");
            line.setPaddingRelative(dp(12), 0, dp(12), dp(4));
            list.addView(line, new LinearLayout.LayoutParams(-1, -2));
        }
        for (boolean finish : new boolean[]{false, true}) {
            TextView row = choiceRow(finish ? LET_FINISH : START_OVER + DEFAULT_MARK,
                    finish ? LET_FINISH_HINT : START_OVER_HINT, true, letFinishDraft == finish, () -> {
                        popup.dismiss();
                        if (letFinishDraft == finish) return;
                        letFinishDraft = finish;
                        draftChanged();
                    });
            row.setTag(finish ? "automation-gear-let-finish" : "automation-gear-start-over");
            list.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        int room = getWindow().getDecorView().getWidth() - dp(16);
        int width = room > 0 ? Math.min(dp(GEAR_MENU_DP), room) : dp(GEAR_MENU_DP);
        popup.setWidth(width);
        list.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int available = popup.getMaxAvailableHeight(anchor) - dp(8);
        if (available > 0 && list.getMeasuredHeight() > available) {
            ToolkitScrollView viewport = new ToolkitScrollView(this);
            viewport.addView(list);
            popup.setContentView(viewport);
            popup.setHeight(available);
        } else popup.setHeight(list.getMeasuredHeight());
        popup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        popup.setOutsideTouchable(true);
        popup.setElevation(dp(6));
        popup.setOnDismissListener(() -> { if (gearMenu == popup) gearMenu = null; });
        gearMenu = popup;
        popup.showAsDropDown(anchor, 0, 0, Gravity.END);
        if (anchor.isFocused() || anchor.hasFocus()) list.getChildAt(0).requestFocus();
    }

    private void gearRow(LinearLayout list, android.widget.PopupWindow popup, String label, int glyph, String detail,
            String tag, boolean enabled, Runnable action) {
        TextView row = menuRow(label, null, glyph, false, enabled, () -> {
            popup.dismiss();
            action.run();
        });
        if (detail != null) {
            // The name or group, grey after the label (cut short with "…" when long).
            String shown = detail.length() > 24 ? detail.substring(0, 23) + "…" : detail;
            android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder(label + "   ");
            int at = text.length();
            text.append(shown);
            text.setSpan(new android.text.style.ForegroundColorSpan(PodUi.SECONDARY), at, text.length(), 0);
            text.setSpan(new android.text.style.RelativeSizeSpan(0.86f), at, text.length(), 0);
            row.setText(text);
        }
        row.setTag(tag);
        list.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    private void gearDivider(LinearLayout list) {
        View divider = new View(this);
        divider.setBackgroundColor(PodUi.BORDER);
        LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1)));
        line.setMargins(dp(8), dp(4), dp(8), dp(4));
        list.addView(divider, line);
    }

    /** A radio (or check box) row: its label, then a grey line under it. */
    private TextView choiceRow(String label, String hint, boolean radio, boolean checked, Runnable action) {
        TextView row = new TextView(this);
        android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder(label);
        int mark = label.indexOf(DEFAULT_MARK);
        if (mark >= 0) text.setSpan(new android.text.style.ForegroundColorSpan(PodUi.SECONDARY), mark,
                mark + DEFAULT_MARK.length(), 0);
        text.append('\n');
        int at = text.length();
        text.append(hint);
        text.setSpan(new android.text.style.ForegroundColorSpan(PodUi.SECONDARY), at, text.length(), 0);
        text.setSpan(new android.text.style.RelativeSizeSpan(0.86f), at, text.length(), 0);
        row.setText(text);
        row.setTextColor(PodUi.TEXT);
        row.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 14f * PodUi.scale(this));
        row.setLineSpacing(dp(2), 1f);
        row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        row.setMinHeight(dp(56));
        row.setPaddingRelative(dp(12), dp(8), dp(16), dp(8));
        row.setCompoundDrawablesRelative(new ChoiceGlyph(this, radio, checked), null, null, null);
        row.setCompoundDrawablePadding(dp(12));
        row.setBackground(PodUi.menuRowBackground(this));
        // A check box row only ticks its box, so it shows the box's halo on hover, not a row highlight
        // (a radio row picks a choice and keeps its highlight).
        if (!radio) PodUi.stripHover(row);
        row.setDefaultFocusHighlightEnabled(false);
        row.setFocusable(true);
        row.setClickable(true);
        row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host,
                    android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(radio ? android.widget.RadioButton.class.getName()
                        : android.widget.CheckBox.class.getName());
                info.setCheckable(true);
                info.setChecked(checked);
            }
        });
        row.setOnClickListener(view -> action.run());
        return row;
    }

    /** A radio button or check box drawn in code (blue when on). */
    private static final class ChoiceGlyph extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final boolean radio, checked;
        private final float stroke;

        private final int haloExtra;
        private boolean halo;

        ChoiceGlyph(Context context, boolean radio, boolean checked) {
            this.radio = radio;
            this.checked = checked;
            stroke = 2f * context.getResources().getDisplayMetrics().density;
            haloExtra = PodUi.dp(context, PodUi.SWITCH_HALO_DP) / 2;
            int size = PodUi.dp(context, 20);
            setBounds(0, 0, size, size);
        }

        /** A check box follows its row's hover and focus (the row passes its state to its drawables). */
        @Override public boolean isStateful() { return !radio; }

        @Override protected boolean onStateChange(int[] state) {
            boolean next = !radio && PodUi.haloState(state);
            if (next == halo) return false;
            halo = next;
            invalidateSelf();
            return true;
        }

        boolean haloShown() { return halo; }

        @Override public void draw(android.graphics.Canvas canvas) {
            android.graphics.Rect b = getBounds();
            float cx = b.exactCenterX(), cy = b.exactCenterY(), half = b.width() / 2f - stroke;
            // A check box's halo while its row is hovered or focused (past the box's corners).
            if (halo) PodUi.drawSwitchHalo(canvas, paint, cx, cy, half * 1.42f + haloExtra);
            paint.setStrokeWidth(stroke);
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setColor(checked ? PodUi.ACTIVE : PodUi.SECONDARY);
            if (radio) {
                canvas.drawCircle(cx, cy, half, paint);
                if (checked) {
                    paint.setStyle(android.graphics.Paint.Style.FILL);
                    canvas.drawCircle(cx, cy, half * 0.5f, paint);
                }
                return;
            }
            float r = half * 0.25f;
            if (checked) {
                paint.setStyle(android.graphics.Paint.Style.FILL);
                canvas.drawRoundRect(cx - half, cy - half, cx + half, cy + half, r, r, paint);
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setColor(PodUi.DIALOG_FILL);
                paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                paint.setStrokeJoin(android.graphics.Paint.Join.ROUND);
                android.graphics.Path tick = new android.graphics.Path();
                tick.moveTo(cx - half * 0.55f, cy);
                tick.lineTo(cx - half * 0.12f, cy + half * 0.42f);
                tick.lineTo(cx + half * 0.6f, cy - half * 0.45f);
                canvas.drawPath(tick, paint);
            } else {
                canvas.drawRoundRect(cx - half, cy - half, cx + half, cy + half, r, r, paint);
            }
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** The small circled "?" after the gear menu's heading (opens When automations overlap). */
    private static final class QuestionGlyph extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        QuestionGlyph(Context context) {
            paint.setStrokeWidth(1.6f * context.getResources().getDisplayMetrics().density);
            paint.setColor(PodUi.SECONDARY);
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            int size = PodUi.dp(context, 16);
            setBounds(0, 0, size, size);
        }

        @Override public void draw(android.graphics.Canvas canvas) {
            android.graphics.Rect b = getBounds();
            float cx = b.exactCenterX(), cy = b.exactCenterY(), r = b.width() / 2f - paint.getStrokeWidth();
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            canvas.drawCircle(cx, cy, r, paint);
            canvas.drawLine(cx, cy - r * 0.05f, cx, cy + r * 0.45f, paint);
            paint.setStyle(android.graphics.Paint.Style.FILL);
            canvas.drawCircle(cx, cy - r * 0.42f, paint.getStrokeWidth() * 0.75f, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    private void showOverlapHelp() {
        ToolkitDialog.builder(this).setTitle(OVERLAP_TITLE).setMessage(HelpText.of(this, OVERLAP_HELP))
                .setPositiveButton("OK", null).show();
    }

    /** The gear's naming row: the name goes into the draft (a group always keeps a name). */
    private void renameFromEditor() {
        askAutomationName(nameDraft, name -> {
            if (editingGroup != null && name.isEmpty()) return;
            nameDraft = name;
            renderEditor(null);
            draftChanged();
        });
    }

    /** A card's Rename: saves straight away (like the card's on/off switch). */
    private void renameFromCard(String key) {
        if (saving || hasUnsavedChanges()) return;
        String current = AutomationNames.get(this, key);
        askAutomationName(current, name -> {
            if (name.equals(current)) return;
            if (!AutomationNames.set(getApplicationContext(), key, name)) {
                Toast.makeText(this, "Couldn't rename this automation. Try again.", Toast.LENGTH_SHORT).show();
                return;
            }
            appNames = AutomationNames.apps(this);
            indexedRules = null;
            renderList();
            refreshDisplaySection();
            // The gesture popup's "Set by the … automation" card uses the name; redraw the cards now.
            ControlOverlayService.pushAutomationCards(this);
            Toast.makeText(this, name.isEmpty() ? "Name removed" : "Automation renamed", Toast.LENGTH_SHORT).show();
        });
    }

    /** The name dialog: one line, at most AutomationNames.MAX_LENGTH characters; Save with it empty removes the name. */
    private void askAutomationName(String current, java.util.function.Consumer<String> done) {
        EditText field = new EditText(this);
        field.setTag("automation-name-field");
        field.setTextColor(PodUi.TEXT);
        field.setHintTextColor(PodUi.SECONDARY);
        field.setTextSize(16);
        field.setSingleLine(true);
        field.setHint("For example, Movie setup");
        field.setFilters(new android.text.InputFilter[]{
                new android.text.InputFilter.LengthFilter(AutomationNames.MAX_LENGTH)});
        field.setText(current);
        field.setSelectAllOnFocus(true);
        SearchImeSupport.configure(field, EditorInfo.IME_ACTION_DONE);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(20), dp(4), dp(20), 0);
        wrap.addView(field, new FrameLayout.LayoutParams(-1, -2));
        android.app.AlertDialog.Builder builder = ToolkitDialog.builder(this)
                .setTitle(current.isEmpty() ? "Name this automation" : "Rename automation")
                .setMessage(NAME_NOTE)
                .setView(wrap)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (shown, which) ->
                        done.accept(AutomationNames.clean(field.getText().toString())));
        if (!current.isEmpty()) builder.setNeutralButton("Remove name", (shown, which) -> done.accept(""));
        android.app.AlertDialog dialog = builder.create();
        if (dialog.getWindow() != null) dialog.getWindow().setSoftInputMode(
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        field.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            Button save = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE);
            if (save != null) save.performClick();
            return true;
        });
        ToolkitDialog.onShow(dialog, shown -> field.requestFocus());
        dialog.show();
    }

    private static final String MANAGE_TITLE = "Manage defaults";

    /**
     * Manage defaults. A Defaults section whose choices apply as soon as they are picked (so one Done
     * button), then Clear rules as quiet rows that say how many apps each affects and grey out when there is nothing
     * to clear, then Remove all automations in red after a divider. Each clear row keeps its own confirmation.
     */
    private android.app.AlertDialog manageRules() {
        if (saving || hasUnsavedChanges()) return null;
        ToolkitScrollView scroll = new ToolkitScrollView(this);
        scroll.setAdaptiveRailGutter(true);  // no empty rail beside content that fits
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(24), 0, dp(24), dp(8));  // lines up with the dialog title
        scroll.addView(fields);
        android.app.AlertDialog dialog = ToolkitDialog.builder(this).setTitle(MANAGE_TITLE)
                .setView(scroll).setPositiveButton("Done", null).create();
        List<Runnable> counts = new ArrayList<>();
        Runnable recount = () -> { for (Runnable count : counts) count.run(); };

        fields.addView(manageHeading("Defaults", 6));
        AppPreferences.WindowLayout[] defaults = java.util.Arrays.copyOfRange(APP_LAYOUTS, 1, APP_LAYOUTS.length);
        int selected = java.util.Arrays.asList(defaults).indexOf(AppPreferences.getDefaultWindowLayout(this));
        LinearLayout layoutField = field(fields, "Window layout default");
        option(layoutField, "Window layout default",
                java.util.Arrays.stream(defaults).map(value -> value.label).toArray(String[]::new),
                Math.max(0, selected), index -> {
                    reloadSavedRules(AppPreferences.saveWindowLayoutConfiguration(this, defaults[index],
                            AppPreferences.getAppWindowLayouts(this)));
                    recount.run();
                });
        detail(layoutField, "For apps without their own window layout.");
        if (hasFan) {
            LinearLayout fallback = field(fields, "When no fan rule is active");
            option(fallback, "Fan fallback", new String[]{"Restore previous fan setting", InairSettings.FAN_AUTO_CHOICE, "Silent", "Off"},
                    PerAppAutomationSettings.fanIdleMode(this) + 1,
                    index -> reloadSavedRules(PerAppAutomationSettings.saveFanIdleMode(this, index - 1)));
            detail(fallback, "Used when no app has an active fan rule, for example after the last app with a rule "
                    + "closes or is hidden. Silent and Off reduce cooling: When the Pod is hot (below) brings the fan "
                    + "back if the Pod heats up.");
            heatRule(fields);
        }

        // A popup on the glasses when an automation runs.
        android.widget.CheckBox ranPopup = new android.widget.CheckBox(this);
        ranPopup.setTag("automation-ran-popup");
        ranPopup.setText(RAN_POPUP_LABEL);
        ranPopup.setTextColor(PodUi.TEXT);
        ranPopup.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 14f * PodUi.scale(this));
        ranPopup.setButtonTintList(new android.content.res.ColorStateList(new int[][]{
                {-android.R.attr.state_enabled}, {android.R.attr.state_checked}, {}},
                new int[]{PodUi.DISABLED_TEXT, PodUi.ACTIVE, PodUi.SECONDARY}));
        ranPopup.setMinHeight(dp(48));
        ranPopup.setChecked(PerAppAutomationSettings.ranPopup(this));
        ranPopup.setOnCheckedChangeListener((view, checked) -> {
            if (!PerAppAutomationSettings.setRanPopup(getApplicationContext(), checked))
                Toast.makeText(this, "Couldn't change this setting. Try again.", Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams ranParams = new LinearLayout.LayoutParams(-2, -2);
        ranParams.topMargin = dp(8);
        ranParams.setMarginStart(-dp(6));
        fields.addView(ranPopup, ranParams);
        PodUi.hoverSelf(ranPopup);  // Hover
        TextView ranDetail = PodUi.readingText(this, "Names the automation, once per run.", 13, PodUi.SECONDARY);
        fields.addView(ranDetail);

        // Each card's actions written out under its name; off by default (a cyan count opens them).
        android.widget.CheckBox details = new android.widget.CheckBox(this);
        details.setTag("automation-card-details");
        details.setText(CARD_DETAILS_LABEL);
        details.setTextColor(PodUi.TEXT);
        details.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 14f * PodUi.scale(this));
        details.setButtonTintList(new android.content.res.ColorStateList(new int[][]{
                {-android.R.attr.state_enabled}, {android.R.attr.state_checked}, {}},
                new int[]{PodUi.DISABLED_TEXT, PodUi.ACTIVE, PodUi.SECONDARY}));
        details.setMinHeight(dp(48));
        details.setChecked(PerAppAutomationSettings.cardDetails(this));
        details.setOnCheckedChangeListener((view, checked) -> {
            if (!PerAppAutomationSettings.setCardDetails(getApplicationContext(), checked))
                Toast.makeText(this, "Couldn't change this setting. Try again.", Toast.LENGTH_SHORT).show();
            indexedRules = null;
            renderList();
            refreshDisplaySection();
        });
        LinearLayout.LayoutParams detailsParams = new LinearLayout.LayoutParams(-2, -2);
        detailsParams.topMargin = dp(8);
        detailsParams.setMarginStart(-dp(6));
        fields.addView(details, detailsParams);
        PodUi.hoverSelf(details);
        fields.addView(PodUi.readingText(this, CARD_DETAILS_NOTE, 13, PodUi.SECONDARY));

        fields.addView(manageHeading("Clear rules", 20));
        String own = getPackageName();
        counts.add(clearRow(fields, "Reset window layouts", "automation-clear-layouts", false, () -> {
            int apps = 0;
            // A layout in either window mode.
            for (Map.Entry<String, PerAppAutomationSettings.Rule> entry : PerAppAutomationSettings.load(this).entrySet()) {
                PerAppAutomationSettings.Rule rule = entry.getValue();
                if (own.equals(entry.getKey()) ? rule.layout() != AppPreferences.WindowLayout.DEFAULT
                        && rule.layout() != AppPreferences.TOOLKIT_DEFAULT_LAYOUT
                        : rule.layout() != AppPreferences.WindowLayout.DEFAULT
                        || rule.layoutMulti() != AppPreferences.WindowLayout.DEFAULT) apps++;
            }
            boolean customDefault = AppPreferences.getDefaultWindowLayout(this) != AppPreferences.WindowLayout.FOLLOW;
            if (apps == 0) return customDefault ? "The default" : null;
            return customDefault ? appCount(apps) + " and the default" : appCount(apps);
        }, () -> {
            dialog.dismiss();
            confirmClear("Reset window layouts?",
                    "Resets the Toolkit default and clears per-app layouts in both window modes.", () -> {
                        boolean ok = AppPreferences.saveWindowLayoutConfiguration(this,
                                AppPreferences.WindowLayout.FOLLOW,
                                Map.of(getPackageName(), AppPreferences.TOOLKIT_DEFAULT_LAYOUT));
                        if (ok) PerAppAutomationSettings.retainMultiLayouts(this, java.util.Set.of());
                        return ok;
                    });
        }));
        counts.add(clearRow(fields, "Clear window position rules", "automation-clear-positions", false,
                () -> appCountOrNull(WindowPositionSettings.load(this).size()), () -> {
                    dialog.dismiss();
                    confirmClear("Clear window position rules?", "Open windows stay where they are.",
                            () -> PerAppAutomationSettings.clearPositionRules(this));
                }));
        counts.add(clearRow(fields, "Clear AI 3D app rules", "automation-clear-ai3d", false,
                () -> appCountOrNull(bothModes(Ai3dSettings.load(this).keySet(),
                        PerAppAutomationSettings.loadModes(this, PerAppAutomationSettings.AI3D_MULTI).keySet())), () -> {
                    dialog.dismiss();
                    confirmClear("Clear AI 3D app rules?", "Clears how AI 3D changes when an app opens or returns, "
                                    + "in both window modes.",
                            () -> PerAppAutomationSettings.clearAi3dRules(this));
                }));
        counts.add(clearRow(fields, "Clear gesture mode rules", "automation-clear-gestures", false,
                () -> appCountOrNull(bothModes(
                        PerAppAutomationSettings.loadModes(this, PerAppAutomationSettings.GESTURE).keySet(),
                        PerAppAutomationSettings.loadModes(this, PerAppAutomationSettings.GESTURE_MULTI).keySet())),
                () -> {
                    dialog.dismiss();
                    confirmClear("Clear gesture mode rules?", "Apps keep whatever gesture mode is active.",
                            () -> PerAppAutomationSettings.clearGestureRules(this));
                }));
        counts.add(clearRow(fields, "Clear recenter and fullscreen rules", "automation-clear-open", false,
                () -> appCountOrNull(PerAppAutomationSettings.loadModes(this, PerAppAutomationSettings.OPEN_ACTIONS).size()),
                () -> {
                    dialog.dismiss();
                    confirmClear("Clear recenter and fullscreen rules?", "Apps open as INAIR places them.",
                            () -> PerAppAutomationSettings.clearOpenActions(this));
                }));
        if (hasFan) counts.add(clearRow(fields, "Clear per-app fan rules", "automation-clear-fan", false,
                () -> appCountOrNull(PerAppAutomationSettings.loadModes(this, PerAppAutomationSettings.FAN).size()),
                () -> {
                    dialog.dismiss();
                    confirmClear("Clear per-app fan rules?", "Toolkit releases any active fan override.",
                            () -> PerAppAutomationSettings.clearFanRules(this));
                }));
        View divider = new View(this);
        divider.setBackgroundColor(PodUi.BORDER);
        LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1)));
        line.setMargins(dp(8), dp(8), dp(8), dp(6));
        fields.addView(divider, line);
        // One red action for everything, last.
        counts.add(clearRow(fields, "Remove all automations", "automation-remove-all", true, () -> {
            int all = automationCount();
            return all == 0 ? null : all + (all == 1 ? " automation" : " automations");
        }, () -> {
            dialog.dismiss();
            confirmRemoveAll();
        }));
        dialog.show();
        return dialog;
    }

    private TextView manageHeading(String text, int topDp) {
        TextView heading = PodUi.readingText(this, text, 13, PodUi.SECONDARY);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        heading.setAccessibilityHeading(true);
        heading.setPadding(0, dp(topDp), 0, dp(2));
        heading.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        return heading;
    }

    private static String appCount(int apps) { return apps == 1 ? "1 app" : apps + " apps"; }

    /** How many apps have a rule in either window mode. */
    private static int bothModes(java.util.Set<String> single, java.util.Set<String> multi) {
        java.util.Set<String> all = new java.util.HashSet<>(single);
        all.addAll(multi);
        return all.size();
    }

    private static String appCountOrNull(int apps) { return apps == 0 ? null : appCount(apps); }

    /**
     * One quiet Manage defaults row: a bin, the action, and under it what it affects ({@code summary}, null
     * when there is nothing to clear: then "None saved" and greyed out). Returns the refresh for that line.
     */
    private Runnable clearRow(LinearLayout parent, String title, String tag, boolean danger,
            java.util.function.Supplier<String> summary, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(52));
        row.setPaddingRelative(dp(12), dp(6), dp(12), dp(6));
        row.setBackground(PodUi.menuRowBackground(this));
        row.setDefaultFocusHighlightEnabled(false);
        row.setFocusable(true);
        row.setClickable(true);
        row.setTag(tag);
        android.widget.ImageView glyph = new android.widget.ImageView(this);
        glyph.setImageDrawable(new MenuGlyph(this, GLYPH_REMOVE, danger ? PodUi.ERROR : PodUi.SECONDARY));
        row.addView(glyph, new LinearLayout.LayoutParams(dp(18), dp(18)));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView name = PodUi.readingText(this, title, 14, danger ? PodUi.ERROR : PodUi.TEXT);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        TextView count = PodUi.readingText(this, "", 12, PodUi.SECONDARY);
        count.setTag(tag + "-count");
        words.addView(name);
        words.addView(count);
        LinearLayout.LayoutParams wordsParams = new LinearLayout.LayoutParams(0, -2, 1f);
        wordsParams.setMarginStart(dp(12));
        row.addView(words, wordsParams);
        row.setOnClickListener(view -> action.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(2);
        parent.addView(row, params);
        Runnable update = () -> {
            String value = summary.get();
            boolean any = value != null;
            row.setEnabled(any);
            count.setText(any ? value : "None saved");
            float alpha = any ? 1f : 0.45f;
            glyph.setAlpha(alpha);
            name.setAlpha(alpha);
            count.setAlpha(any ? 1f : 0.7f);
            row.setContentDescription(title + ", " + count.getText());
        };
        update.run();
        return update;
    }

    private void confirmClear(String title, String message, java.util.function.BooleanSupplier clear) {
        ToolkitDialog.builder(this).setTitle(title).setMessage(message)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Confirm", (dialog, which) -> reloadSavedRules(clear.getAsBoolean())).show();
    }

    private void reloadSavedRules(boolean stored) {
        ControlOverlayService.pushWindowLayoutPolicy(this);
        rules = PerAppAutomationSettings.load(this);
        loadRuleState();
        selectApp(selectedPackage, null);
        if (!stored) Toast.makeText(this, "Could not save all changes", Toast.LENGTH_SHORT).show();
    }

    private static String targetPackage(String value) {
        LaunchTarget target = LaunchTarget.parse(value);
        return target == null ? value : target.packageName;
    }

    private String name(String pkg) {
        if (ConnectAutomation.shortcut(pkg)) {
            LaunchTarget target = LaunchTarget.parse(pkg);
            if (target != null) return target.label.isEmpty() ? name(target.packageName) : target.label;
        }
        return names.computeIfAbsent(pkg, key -> {
            try {
                PackageManager manager = getPackageManager();
                return manager.getApplicationLabel(manager.getApplicationInfo(key, 0)).toString();
            } catch (PackageManager.NameNotFoundException unavailable) {
                return key;
            }
        });
    }

    private LinearLayout field(LinearLayout parent, String label) {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(0, dp(8), 0, 0);
        TextView heading = PodUi.readingText(this, label, 14, PodUi.TEXT);
        heading.setAccessibilityHeading(true);
        column.addView(heading);
        parent.addView(column, new LinearLayout.LayoutParams(-1, -2));
        return column;
    }

    private PodUi.Selector option(LinearLayout area, String name, String[] labels, int index,
            java.util.function.IntConsumer consumer) {
        PodUi.Selector selector = new PodUi.Selector(this, name, consumer::accept);
        selector.setGlass(true);
        selector.setTriggerHeight(36);
        selector.useCompactOptions();
        selector.useImmediateSelection();
        selector.setOptions(labels);
        selector.setSelectedIndex(index);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(4);
        area.addView(selector, params);
        return selector;
    }

    private Button button(LinearLayout area, String title, boolean primary, Runnable action) {
        Button button = PodUi.button(this, title, primary);
        button.setMinHeight(dp(48));
        button.setOnClickListener(view -> action.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(6);
        area.addView(button, params);
        return button;
    }

    private Button quietButton(String title, Runnable action) {
        Button button = PodUi.button(this, title, false);
        button.setBackground(PodUi.interactiveRect(Color.TRANSPARENT, Color.TRANSPARENT, 8, this));
        button.setMinHeight(dp(48));
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        button.setPadding(dp(10), dp(4), dp(10), dp(4));
        button.setOnClickListener(view -> action.run());
        return button;
    }

    /**
     * The fan heat rule (FanHeatRule) in Manage rules, on a Pod with a fan: the level the fan goes to Default at, the
     * lower level it goes back at, and the processor's temperature now (read by the helper, off the main thread).
     */
    private void heatRule(LinearLayout fields) {
        boolean fahrenheit = FanHeatRule.fahrenheit();
        LinearLayout heat = field(fields, HEAT_TITLE);
        heat.setTag("fan-heat-rule");
        String[] onLabels = new String[FanHeatRule.ON_LEVELS.length + 1];
        onLabels[0] = "Off";
        for (int i = 0; i < FanHeatRule.ON_LEVELS.length; i++) onLabels[i + 1] = FanHeatRule.label(FanHeatRule.ON_LEVELS[i], fahrenheit);
        int on = FanHeatRule.on(this);
        PodUi.Selector[] cool = new PodUi.Selector[1];
        PodUi.Selector[] speed = new PodUi.Selector[1];
        TextView[] coolLabel = new TextView[1], speedLabel = new TextView[1];
        Runnable showCool = () -> {
            int current = FanHeatRule.on(this);
            int[] levels = FanHeatRule.coolLevels(Math.max(current, FanHeatRule.WARM));
            String[] labels = new String[levels.length];
            for (int i = 0; i < levels.length; i++) labels[i] = FanHeatRule.label(levels[i], fahrenheit);
            cool[0].setOptions(labels);
            cool[0].setSelectedIndex(indexOf(levels, FanHeatRule.cool(this)));
            int shown = current == 0 ? android.view.View.GONE : android.view.View.VISIBLE;
            cool[0].setVisibility(shown);
            coolLabel[0].setVisibility(shown);
            if (speed[0] != null) {
                speed[0].setVisibility(shown);
                speedLabel[0].setVisibility(shown);
            }
        };
        option(heat, "Fan heat rule", onLabels, on == 0 ? 0 : indexOf(FanHeatRule.ON_LEVELS, on) + 1, index -> {
            int level = index == 0 ? 0 : FanHeatRule.ON_LEVELS[index - 1];
            reloadSavedRules(FanHeatRule.save(this, level, FanHeatRule.cool(this)));
            showCool.run();
        });
        coolLabel[0] = PodUi.readingText(this, HEAT_COOL_LABEL, 13, PodUi.SECONDARY);
        coolLabel[0].setPadding(0, dp(8), 0, 0);
        heat.addView(coolLabel[0]);
        cool[0] = option(heat, HEAT_COOL_LABEL, new String[]{""}, 0, index -> {
            int current = FanHeatRule.on(this);
            int[] levels = FanHeatRule.coolLevels(current);
            if (current == 0 || index < 0 || index >= levels.length) return;
            reloadSavedRules(FanHeatRule.save(this, current, levels[index]));
        });
        cool[0].setTag("fan-heat-cool");
        // While hot, the fan runs at INAIR's Default speeds or at full speed (65%, the most INAIR allows).
        speedLabel[0] = PodUi.readingText(this, HEAT_SPEED_LABEL, 13, PodUi.SECONDARY);
        speedLabel[0].setPadding(0, dp(8), 0, 0);
        heat.addView(speedLabel[0]);
        speed[0] = option(heat, HEAT_SPEED_LABEL, FanHeatRule.SPEED_CHOICES, FanHeatRule.full(this) ? 1 : 0,
                index -> reloadSavedRules(FanHeatRule.saveFull(this, index == 1)));
        speed[0].setTag("fan-heat-speed");
        showCool.run();
        TextView now = detail(heat, "");
        now.setText(PodUi.withRequires(HEAT_DETAIL, PodUi.NEEDS_TOOLKIT));
        now.setTag("fan-heat-detail");
        android.content.Context app = getApplicationContext();
        Thread reader = new Thread(() -> {
            int tenths = PrivilegeBridge.get(app).readCpuTemperature();
            if (tenths == CpuTemperature.UNKNOWN) return;
            // The fan too, where it's running (INAIR measures the rpm for about 1.5 s).
            int[] fan = PrivilegeBridge.get(app).readFanStatus();
            String fanNow = fan == null ? "" : FanSpeed.live(fan[2], fan[3]);
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed())
                    now.setText(PodUi.withRequires(heatDetail(FanHeatRule.reading(tenths, fahrenheit), fanNow), PodUi.NEEDS_TOOLKIT));
            });
        }, "ToolkitFanHeatRead");
        reader.setDaemon(true);
        reader.start();
    }

    static final String HEAT_TITLE = "When the Pod is hot", HEAT_COOL_LABEL = "Back when it cools to",
            HEAT_SPEED_LABEL = "While hot, the fan runs at",
            HEAT_DETAIL = "Sets the fan to Auto from this processor temperature, over app fan rules and Silent or "
                    + "Off, and puts it back when the Pod cools. Full speed holds 65%, the most INAIR allows (about "
                    + "33,000 rpm). The reading is the hottest processor core, which runs hotter than the temperature "
                    + "INAIR's fan uses, averaged over half a minute. "
                    + "The fan runs only while an external display is connected.";

    /** The explanation with the processor's current reading after it. */
    static String heatDetail(String reading) { return HEAT_DETAIL + " Processor now: " + reading + "."; }

    /** With the fan's live line after it ("Fan 65% · 32,000 rpm", "Fan stopped"), when known. */
    static String heatDetail(String reading, String fan) {
        return fan == null || fan.isEmpty() ? heatDetail(reading) : HEAT_DETAIL + " Processor now: " + reading + " · " + fan + ".";
    }

    private TextView detail(LinearLayout area, String message) {
        TextView text = PodUi.readingText(this, message, 13, PodUi.SECONDARY);
        text.setPadding(0, dp(4), 0, 0);
        area.addView(text);
        return text;
    }

    private static int indexOf(int[] values, int value) {
        for (int i = 0; i < values.length; ++i) if (values[i] == value) return i;
        return 0;
    }

    private int dp(int value) { return PodUi.dp(this, value); }
}
