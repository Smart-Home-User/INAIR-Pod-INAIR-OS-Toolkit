package app.inairos.toolkit;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputFilter;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * Searchable app drawer in its own Toolkit app window. Opened from the Window Controls popup's
 * Apps link or an "App drawer" shortcut. Search matches the first letters of an app's name
 * (its drawer name or its real name), never its package. Names reserve the same number of
 * lines in every cell (ending in "..."), so icons line up.
 * <p>
 * Top to bottom: Favorites, Recent (apps opened from the drawer), smart folders
 * ({@link DrawerSmartFolders}, which fill themselves and never move apps), then all apps with
 * the user's folders ({@link DrawerFolders}) first. An app in a folder only shows in the main
 * grid when searching. The View button sets the layout (grid or list), sort order, icon size,
 * names and smart folders ({@link DrawerPrefs}); an A-Z rail ({@link DrawerLetterRail})
 * filters by first letter. Right-click or press and hold an app or folder for its menu;
 * "Select" picks several apps for one action.
 */
public final class AppDrawerActivity extends ToolkitActivity {
    static final String COMPONENT = "app.inairos.toolkit.AppDrawerActivity";
    /** Opens a per-app settings page searched for one app (sent from the app menu). */
    static final String EXTRA_APP_SEARCH = "app.inairos.toolkit.extra.APP_SEARCH";
    /** Vendor launcher/control surfaces are not apps the drawer should offer. */
    private static final Set<String> HIDDEN = Set.of("com.duoping.launcher",
            "com.android.inairlauncher3", "com.android.dplauncher3");

    /** INAIR's own launcher surfaces, which aren't apps (also skipped by the settings search). */
    static boolean vendorLauncher(String packageName) { return HIDDEN.contains(packageName); }
    /** Narrowest cell at the default icon size; the grid uses as many columns as fit, at least three. */
    static final int CELL_MIN_DP = 104;
    static final int ICON_DP = 56;
    static final float LABEL_SP = 13f;
    /** The Menu's names choice (it covers folder tiles too). */
    static final String NAMES_LABEL = "App/folder names";
    /** The A-Z rail only shows when the list has at least this many letters. */
    static final int MIN_RAIL_LETTERS = 4;

    static final String FOLDER_PANEL_TAG = "app-drawer-folder-panel";
    private enum Section { FAVORITES, RECENT, ALL, FOLDER }

    private final List<LauncherAppPicker.App> apps = new ArrayList<>();
    private final Map<String, LauncherAppPicker.App> byPackage = new HashMap<>();
    private List<DrawerFolders.Folder> folders = new ArrayList<>();
    private List<String> favorites = new ArrayList<>();
    private Set<String> hiddenApps = new LinkedHashSet<>();
    private Map<String, String> names = new HashMap<>();
    private LinkedHashMap<String, Long> recent = new LinkedHashMap<>();
    /** First-install times, read when sorting by Recently installed or for smart folders. */
    private final Map<String, Long> installedAt = new HashMap<>();
    /** Each app's size (its installed package files), read in the background. */
    private final Map<String, Long> appSizes = new java.util.concurrent.ConcurrentHashMap<>();
    /** Where each app's package files are, for {@link #appSizes}. */
    private final Map<String, String[]> appFiles = new HashMap<>();
    /** Size labels in list rows waiting for (or showing) a size. */
    private final List<TextView> sizeViews = new ArrayList<>();
    private int sizeGeneration;
    /** Each app's Android category and old "is a game" flag, read once for smart folders. */
    private final Map<String, DrawerSmartFolders.AppInfo> appInfo = new HashMap<>();
    private int sort, iconSize, labels, layout, content;
    private boolean showRecent, showSize, smartOn;
    private Set<String> smartHidden = new LinkedHashSet<>();
    private Map<String, String> smartOverrides = new HashMap<>();
    /** The smart folders shown by the last grid render, with their apps. */
    private Map<DrawerSmartFolders.Kind, List<String>> smart = Map.of();
    private final Collator collator = Collator.getInstance();

    private DrawerMenu menu;
    /** Header Sort and Layout buttons (kept to refresh their text and icon), and the tabs. */
    private LinearLayout sortButton, layoutButton, windowButton;
    private boolean sortPortrait;
    private DrawerTabs tabs;
    private TextView hint;
    /** The search text of the last grid render; matching letters in names show in bold. */
    private String boldQuery = "";
    /** Open folder overlay, its title and grid; null while closed. */
    private FrameLayout folderPanel;
    private TextView panelTitle, panelCount;
    private TextView panelSmartNote;
    private View panelDescriptionDivider;
    private ToolkitScrollView panelScroll;
    private LinearLayout panelGrid;
    private String openFolderId;
    private int panelWidth;
    /** Selection mode's Select all box, and the apps it covers: those shown now. */
    private TextView selectAll;
    private List<String> selectableShown = List.of();
    /** The sparkle badge's legend beside the hint. */
    private LinearLayout legend;
    /** "Select apps" at the left of the hint row; HintRow omits it when there is no room. */
    private LinearLayout selectShortcut;
    /** Packages of the open app windows, one entry per window, from the helper. */
    private List<String> openWindows = List.of();
    private LinearLayout panelCard;
    /** Set after opening App info, uninstall or a settings page, so returning re-reads the apps. */
    private boolean reloadOnResume;
    private AppIconLoader icons;
    private EditText search;
    /** App count, at the right of the search box. */
    private TextView summary;
    /** "Opening..." and launch problems; shown under the search row only when set. */
    private TextView message;
    /** The built-in search keypad (shown under the grid), and which keyboard search uses. */
    private DrawerKeypad keypad;
    /** The apps with the keypad over their bottom. */
    private KeypadStage stage;
    private int searchKeyboard;
    /** Selecting from the Favorites tab: it keeps the favorites, and the star removes them. */
    private boolean selectingFavorites;
    private ImageView favoriteAction;
    private LinearLayout grid;
    private ToolkitScrollView scroll;
    private DrawerLetterRail rail;
    /** The available side keys and filter when switching keyboard choices. */
    private Set<String> railLetters = Set.of();
    private String railChosen;
    /** The A-Z rail's letter: only apps (and folders) whose name starts with it show; null
     *  shows every app. A search replaces it. */
    private String letterFilter;
    private int columns;
    private boolean launching;
    private int launchGeneration;
    private DrawerLaunchLease capacityLease;

    /** Selection mode: tap apps to pick them, then move, favorite or hide them together. */
    private boolean selecting;
    private final LinkedHashSet<String> selected = new LinkedHashSet<>();
    private LinearLayout selectionBar;
    /** The All / Apps / Folders row with the app count; gone while selecting. */
    private FrameLayout tabRow;
    /** The Hidden tab is open. Not saved: the drawer always opens on the saved tab. */
    private boolean showingHidden;
    private TextView selectionCount;
    private int currentWindowShape = -1;
    private ImageView openWindowMenuIcon;
    private final List<View> selectionActions = new ArrayList<>();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(PodUi.BG);
        getWindow().setNavigationBarColor(PodUi.BG);
        SearchImeSupport.resizeActivity(getWindow());
        collator.setStrength(Collator.SECONDARY);
        boolean keyboardOnOpen = AppPreferences.isAppDrawerKeyboardEnabled(this);
        searchKeyboard = DrawerPrefs.searchKeyboard(this);
        // The keypad never wants the system keyboard; the system keyboard opens with the
        // drawer only when that is switched on.
        if (usesKeypad()) keyboardOnOpen(false);
        else if (keyboardOnOpen) keyboardOnOpen(true);
        icons = new AppIconLoader(this);
        loadApps();
        boolean portrait = PodUi.windowClass(this) == PodUi.WindowClass.PORTRAIT;
        currentWindowShape = observedWindowShape();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop)
                refreshWindowShape();
        });
        root.setBackground(PodUi.pageBackground(this));
        int inset = portrait ? 16 : 24;

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(inset), dp(12), dp(inset), dp(10));
        header.setBackgroundColor(PodUi.SURFACE_RAISED);
        // The shared page header expects a Back button; the drawer closes with the X at the
        // right instead, so Back is removed once the header is built.
        Button back = PodUi.backButton(this);
        header.addView(back, PodUi.backLayout(this));
        TextView title = PodUi.readingText(this, "Apps", 21, PodUi.TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setMinHeight(dp(46));
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        // Sort and Layout are changed while browsing, so they get their own buttons; the
        // rarer choices live in the Menu at the end, before the X.
        header.addView(sortButton(portrait), new LinearLayout.LayoutParams(-2, -2));
        header.addView(layoutButton(), new LinearLayout.LayoutParams(-2, -2));
        header.addView(windowButton(), new LinearLayout.LayoutParams(-2, -2));
        // Keyboard moved beside the search box, as on the main page, so no line splits off
        // a Keyboard + Menu group any more. Buttons that open a list end in a chevron when
        // labelled. In portrait the Menu is the usual three dots on their own; beside the word
        // "Menu" they would say it twice.
        LinearLayout menuButton = headerButton("app-drawer-menu-button", portrait ? R.drawable.ic_more_horiz : 0,
                portrait ? null : "Menu", "Menu", "Menu", this::showMainMenu);
        if (!portrait) addChevron(menuButton);
        else dotsOnly(menuButton);
        header.addView(menuButton, new LinearLayout.LayoutParams(-2, -2));
        // A quiet line sets Close apart from the tools. Its margins balance the blank space
        // inside the buttons on either side (the dots in portrait, the chevron otherwise).
        View divider = new View(this);
        divider.setTag("app-drawer-header-divider");
        divider.setBackgroundColor(PodUi.HEADER_BORDER);
        divider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(Math.max(1, dp(1)), dp(24));
        dividerParams.setMarginStart(dp(portrait ? 5 : 6));
        dividerParams.setMarginEnd(0);
        header.addView(divider, dividerParams);
        TextView close = panelAction("×", PodUi.SECONDARY, "app-drawer-close", this::finish);
        iconOnly(close);
        close.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, dp(28));
        close.setPadding(0, 0, 0, 0);
        close.setContentDescription("Close the app drawer");
        close.setTooltipText("Close");
        header.addView(close, new LinearLayout.LayoutParams(dp(HEADER_CLOSE_WIDTH_DP), dp(48)));
        // The hint ("Tap to open...") sits under the tabs instead, so the bar is one
        // centred row: "Apps", the buttons and the X share its middle.
        View headerFrame = PodUi.pageHeader(this, header, back, title, null);
        // The top bar's underline is as faint as the line under the search.
        PodUi.setHeaderEdgeColor(headerFrame, EDGE_LINE);
        root.addView(headerFrame, new LinearLayout.LayoutParams(-1, -2));
        header.removeView(back);
        // "Apps" lines up with the search box below; the X's glyph lines up with the count.
        // Thinner than other page headers: buttons keep a 48-unit tap area, their highlight
        // is drawn a little smaller so it never crowds the bar's edges.
        header.setPadding(dp(inset), dp(HEADER_PAD_DP), dp(Math.max(2, inset - 14)), dp(HEADER_PAD_DP));

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.VERTICAL);
        // No band behind the search row: it sits on the drawer background like the grid.
        tools.setPadding(dp(inset), dp(14), dp(inset), dp(8));
        // One compact row: search box, then the app count at its right.
        LinearLayout searchRow = new LinearLayout(this);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout searchBox = new LinearLayout(this);
        searchBox.setGravity(Gravity.CENTER_VERTICAL);
        searchBox.setPadding(dp(12), 0, dp(12), 0);
        // See-through: a faint fill and a light outline over the starfield, the outline
        // turning blue while you type.
        searchBox.setTag("app-drawer-search-box");
        searchBox.setAddStatesFromChildren(true);
        StateListDrawable searchLook = new StateListDrawable();
        searchLook.addState(new int[]{android.R.attr.state_focused},
                PodUi.roundRect(SEARCH_FILL, PodUi.SELECTED_FOCUS, 12, this, 1));
        // A brighter outline while the cursor is over it, so it reads as a field to click.
        searchLook.addState(new int[]{android.R.attr.state_hovered},
                PodUi.roundRect(SEARCH_FILL, SEARCH_EDGE_HOVER, 12, this, 1));
        searchLook.addState(new int[]{}, PodUi.roundRect(SEARCH_FILL, SEARCH_EDGE, 12, this, 1));
        searchBox.setBackground(searchLook);
        ImageView searchIcon = new ImageView(this);
        searchIcon.setImageResource(android.R.drawable.ic_menu_search);
        searchIcon.setColorFilter(PodUi.SECONDARY);
        searchIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        searchBox.addView(searchIcon, new LinearLayout.LayoutParams(dp(20), dp(20)));
        search = new EditText(this);
        search.setTag("app-drawer-search");
        search.setSingleLine(true);
        search.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, dp(14));
        search.setTextColor(PodUi.TEXT);
        search.setHintTextColor(PodUi.SECONDARY);
        search.setHint("Search apps by name...");
        search.setContentDescription("Search apps by name");
        SearchImeSupport.configure(search, EditorInfo.IME_ACTION_SEARCH);
        search.setBackgroundColor(Color.TRANSPARENT);
        search.setPadding(dp(10), 0, 0, 0);
        VoiceSearch.attach(search, true);  // The mic at the box's end (the clear once it has text)
        searchBox.addView(search, new LinearLayout.LayoutParams(0, dp(SEARCH_DP), 1f));
        searchRow.addView(searchBox, new LinearLayout.LayoutParams(0, -2, 1f));
        // Backspace beside the box, deleting one letter per tap (held: keeps deleting).
        SearchBackspaceButton backspace = new SearchBackspaceButton(this, search,
                type -> HapticEngine.perform(this, type));
        backspace.setTag("app-drawer-search-backspace");
        LinearLayout.LayoutParams backParams = new LinearLayout.LayoutParams(dp(36), dp(36));
        backParams.setMarginStart(dp(6));
        searchRow.addView(backspace, backParams);
        // The keyboard choice beside the box it's for, where the New folder "+" was (the
        // keyboard was in the top bar, the "+" moved to the Folders heading), as on the main page.
        LinearLayout.LayoutParams keyboardParams = new LinearLayout.LayoutParams(-2, dp(SEARCH_DP));
        keyboardParams.setMarginStart(dp(4));
        searchRow.addView(searchKeyboardButton(this, "app-drawer-keyboard", "Keyboard options",
                this::showKeyboardMenu), keyboardParams);
        tools.addView(searchRow, new LinearLayout.LayoutParams(-1, -2));
        // All | Apps | Folders as plain text, centred under the search box; the count at the
        // right. The tabs step aside while searching, filtering by letter or selecting (those
        // always cover every app and folder); the count stays.
        tabRow = new FrameLayout(this);
        tabRow.setTag("app-drawer-tab-row");
        // Favorites shows once there are favorites; Hidden only while apps are hidden.
        tabs = new DrawerTabs(this, new String[]{"All", "Favorites", "Apps", "Folders", "Hidden"},
                new String[]{"app-drawer-tab-all", "app-drawer-tab-favorites", "app-drawer-tab-apps",
                        "app-drawer-tab-folders", "app-drawer-tab-hidden"},
                new String[]{"Show everything", "Show favorites only", "Show apps only", "Show folders only",
                        "Show hidden apps"},
                new int[]{DrawerPrefs.CONTENT_ALL, DrawerPrefs.CONTENT_FAVORITES, DrawerPrefs.CONTENT_APPS,
                        DrawerPrefs.CONTENT_FOLDERS, DrawerPrefs.CONTENT_HIDDEN},
                this::setContent);
        tabs.setTabApart(DrawerPrefs.CONTENT_HIDDEN, R.drawable.ic_hidden);
        tabs.setTag("app-drawer-tabs");
        tabs.select(content);
        tabRow.addView(tabs, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        summary = PodUi.text(this, "", 13, PodUi.SECONDARY);
        summary.setTag("app-drawer-count");
        summary.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        summary.setSingleLine(true);
        summary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        tabRow.addView(summary, new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.CENTER_VERTICAL));
        LinearLayout.LayoutParams tabRowParams = new LinearLayout.LayoutParams(-1, -2);
        tabRowParams.topMargin = dp(4);
        tools.addView(tabRow, tabRowParams);
        // How to open an app and reach its options, centred under the tabs (it was the
        // header's subtitle). It steps aside with the tabs, keeping its space.
        hint = PodUi.text(this, "", 12, PodUi.SECONDARY);
        hint.setText(hintText());
        hint.setTag("app-drawer-hint");
        hint.setGravity(Gravity.CENTER);
        hint.setSingleLine(true);
        // What the sparkle badge means, at the right of the hint while a smart folder shows.
        legend = new LinearLayout(this);
        legend.setTag("app-drawer-smart-legend");
        legend.setGravity(Gravity.CENTER_VERTICAL);
        legend.setContentDescription("Sparkle badge: smart folder");
        legend.addView(smartBadge(LEGEND_BADGE_DP), new LinearLayout.LayoutParams(dp(LEGEND_BADGE_DP), dp(LEGEND_BADGE_DP)));
        TextView legendText = PodUi.text(this, "Smart folder", 12, PodUi.SECONDARY);
        legendText.setSingleLine(true);
        legendText.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams legendTextParams = new LinearLayout.LayoutParams(-2, -2);
        legendTextParams.setMarginStart(dp(6));
        legend.addView(legendText, legendTextParams);
        legend.setVisibility(View.GONE);
        selectShortcut = selectShortcut();
        HintRow hintRow = new HintRow(this, hint, legend, selectShortcut);
        hintRow.setTag("app-drawer-hint-row");
        // The row spans the shortcut's side padding on both sides (so the hint stays centred in the
        // drawer, and the icon and the legend's last letter sit the same distance from its edges).
        int bleed = dp(SHORTCUT_BLEED_DP);
        tools.setClipToPadding(false);
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(-1, -2);
        hintParams.setMargins(-bleed, dp(2), -bleed, 0);
        tools.addView(hintRow, hintParams);
        selectionBar = selectionBar();
        tools.addView(selectionBar);
        message = PodUi.readingText(this, "", 13, PodUi.SECONDARY);
        message.setTag("app-drawer-message");
        message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        message.setVisibility(View.GONE);
        LinearLayout.LayoutParams messageParams = new LinearLayout.LayoutParams(-1, -2);
        messageParams.topMargin = dp(8);
        tools.addView(message, messageParams);
        root.addView(tools, new LinearLayout.LayoutParams(-1, -2));

        // The grid scrolls; the A-Z rail sits at its right and does not scroll.
        // The line under the fixed controls runs edge to edge, across the scroll rail and
        // the A-Z letters too (the scroll view's own divider stops at its rail gutter); it shows
        // while the list scrolls, as before.
        LinearLayout body = new LinearLayout(this) {
            private final android.graphics.Paint line = new android.graphics.Paint();

            @Override protected void dispatchDraw(android.graphics.Canvas canvas) {
                super.dispatchDraw(canvas);
                if (scroll == null || !scroll.topEdgeDividerShown()) return;
                line.setColor(EDGE_LINE);
                canvas.drawRect(0, scroll.getTop(), getWidth(), scroll.getTop() + Math.max(1, dp(1)), line);
            }
        };
        body.setTag("app-drawer-body");
        body.setOrientation(LinearLayout.HORIZONTAL);
        scroll = new ToolkitScrollView(this);
        // Window size changes (INAIR layouts, rotation) re-flow the grid's columns.
        scroll.addOnLayoutChangeListener((view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right - left != oldRight - oldLeft) view.post(this::renderGrid);
        });
        scroll.setTag("app-drawer-scroll");
        scroll.setAdaptiveRailGutter(true);
        scroll.setPalette(PodUi.SURFACE_RAISED, PodUi.BORDER, PodUi.BLUE);
        // Keeps the gap under the line; the line itself is drawn edge to edge by the body.
        scroll.setTopEdgeDivider(true, 0, 0, Color.TRANSPARENT);
        scroll.setHorizontalScrollBarEnabled(false);
        grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setTag("app-drawer-grid");
        grid.setPadding(dp(inset - 8), dp(8), dp(inset - 8), dp(16));
        scroll.addView(grid, new FrameLayout.LayoutParams(-1, -2));
        body.addView(scroll, new LinearLayout.LayoutParams(0, -1, 1f));
        rail = new DrawerLetterRail(this, this::setLetterFilter);
        rail.setPadding(0, dp(8), 0, dp(16));
        rail.setVisibility(View.GONE);
        LinearLayout.LayoutParams railParams = new LinearLayout.LayoutParams(dp(28), -1);
        railParams.setMarginEnd(dp(Math.max(4, inset - 18)));
        body.addView(rail, railParams);
        // The keypad sits over the apps' bottom; beside it (landscape, widescreen) the apps and the scroll
        // bar run down to its bottom edge and fade out along its top and sides (KeypadStage).
        stage = new KeypadStage(this, body);
        root.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1f));
        keypad = new DrawerKeypad(this, search, this::hideKeypad,
                type -> HapticEngine.perform(this, type), searchKeyboard == DrawerPrefs.KEYBOARD_COMPACT);
        keypad.setVisibility(View.GONE);
        stage.setKeypad(keypad);
        dismissKeypadOnOutsideTap(keypad, searchRow, rail);
        stage.addScroll(scroll, grid);
        search.setShowSoftInputOnFocus(!usesKeypad());
        // Focus returns the results to the top (nothing collapses: the count shares the search
        // row). With the built-in keypad, focus or a tap on the search box opens the keypad.
        search.setOnFocusChangeListener((view, focused) -> {
            if (!focused) return;
            scroll.post(() -> scroll.scrollTo(0, 0));
            if (usesKeypad()) showKeypad();
        });
        search.setOnClickListener(view -> { if (usesKeypad()) showKeypad(); });

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                // A new search clears an earlier launch problem, and replaces a letter filter.
                if (!launching) showMessage(null);
                if (!s.toString().trim().isEmpty()) letterFilter = null;
                renderGrid();
                scroll.scrollTo(0, 0);
            }
            @Override public void afterTextChanged(Editable value) {}
        });
        setContentView(root);
        PodUi.immersive(getWindow().getDecorView());
        renderGrid();
        if (keyboardOnOpen) {
            // The built-in keypad opens with the drawer in every window shape (it was
            // widescreen only, but portrait leaves enough of the list visible).
            if (usesKeypad()) showKeypad();
            else search.requestFocus();
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Reopened from the popup or a shortcut: start from the full list again.
        launchGeneration++;
        launching = false;
        closeMenu();
        closeFolder();
        // The Hidden tab isn't remembered: back to the saved tab.
        if (showingHidden) {
            showingHidden = false;
            if (tabs != null) tabs.select(content);
            renderGrid();
        }
        if (selecting) stopSelecting();
        setLetterFilter(null);
        if (search != null && search.getText().length() > 0) search.setText("");
        if (scroll != null) scroll.scrollTo(0, 0);
        showMessage(null);
        if (search == null) return;
        syncKeyboardChoice();
        if (!AppPreferences.isAppDrawerKeyboardEnabled(this)) hideKeypad();
        else if (usesKeypad()) showKeypad();
        else showKeyboard();
    }

    static final int SEARCH_DP = 36;
    /** The search box's faint fill and light outline. */
    static final int SEARCH_FILL = Color.argb(16, 255, 255, 255), SEARCH_EDGE = Color.argb(64, 255, 255, 255),
            SEARCH_EDGE_HOVER = Color.argb(120, 255, 255, 255);
    /** Header padding above and below its 48-unit buttons (page headers use 6), and how
     *  far a button's highlight is drawn inside its tap area. */
    static final int HEADER_PAD_DP = 2, HEADER_HIGHLIGHT_INSET_DP = 4;
    /** Top-bar spacing: every neighbour (button, divider, ×) about 13 units apart, half the
     *  old widest gaps. Buttons pad their content by 4 at the sides, their highlight sits 1 in
     *  (so two never touch), icon-only ones are at least 32 wide (48 tall), and a button's icon
     *  is 5 from its word so each still reads as one item. */
    static final int HEADER_SIDE_PAD_DP = 4, HEADER_HIGHLIGHT_INSET_X_DP = 1, HEADER_MIN_WIDTH_DP = 32,
            HEADER_ICON_GAP_DP = 5, HEADER_CLOSE_WIDTH_DP = 40;

    /** One header button: a gray icon (none when {@code iconRes} is 0), then {@code label}
     *  (none in portrait, where the buttons are icon-only and the tooltip names them on hover). */
    private LinearLayout headerButton(String tag, int iconRes, CharSequence label, String description,
            String tooltip, java.util.function.Consumer<View> click) {
        LinearLayout button = new LinearLayout(this);
        button.setTag(tag);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(HEADER_SIDE_PAD_DP), 0, dp(HEADER_SIDE_PAD_DP), 0);
        button.setMinimumHeight(dp(48));
        button.setMinimumWidth(dp(HEADER_MIN_WIDTH_DP));
        button.setClickable(true);
        button.setFocusable(true);
        button.setDefaultFocusHighlightEnabled(false);
        button.setBackground(new android.graphics.drawable.InsetDrawable(cellBackground(12),
                dp(HEADER_HIGHLIGHT_INSET_X_DP), dp(HEADER_HIGHLIGHT_INSET_DP),
                dp(HEADER_HIGHLIGHT_INSET_X_DP), dp(HEADER_HIGHLIGHT_INSET_DP)));
        // An inset background replaces the view's padding with its insets; put it back.
        button.setPadding(dp(HEADER_SIDE_PAD_DP), 0, dp(HEADER_SIDE_PAD_DP), 0);
        button.setContentDescription(description);
        button.setTooltipText(tooltip);
        if (iconRes != 0) {
            ImageView icon = new ImageView(this);
            icon.setImageResource(iconRes);
            icon.setImageTintList(labelHoverTint());
            icon.setTag(tag + "-icon");
            icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            // Follows the button's hover/focus (set before adding, or the button won't pass it on).
            icon.setDuplicateParentStateEnabled(true);
            button.addView(icon, new LinearLayout.LayoutParams(dp(22), dp(22)));
        }
        if (label != null) {
            TextView text = PodUi.text(this, "", 13, PodUi.SECONDARY);
            text.setText(label);
            text.setTextColor(labelHoverTint());
            text.setDuplicateParentStateEnabled(true);
            text.setSingleLine(true);
            text.setTag(tag + "-label");
            text.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(-2, -2);
            labelParams.setMarginStart(iconRes != 0 ? dp(HEADER_ICON_GAP_DP) : 0);
            button.addView(text, labelParams);
        }
        button.setOnClickListener(click::accept);
        return button;
    }

    /** The portrait Menu button is just its three dots: like the rows' ⋮, nothing is drawn
     *  behind them and they turn cyan on hover, focus or while the menu is open. */
    private void dotsOnly(LinearLayout button) {
        button.setBackground(null);
        button.setPadding(dp(HEADER_SIDE_PAD_DP), 0, dp(HEADER_SIDE_PAD_DP), 0);
        ImageView icon = button.findViewWithTag(button.getTag() + "-icon");
        icon.clearColorFilter();
        icon.setImageTintList(iconHoverTint());
    }

    /** Icon-only buttons (the three-dot options, the selection bar's actions): gray at rest,
     *  cyan while hovered, focused, pressed or while their menu is open. No circle or box behind
     *  them. */
    /** A labelled top-bar button's word, icon and chevron: gray at rest, white while hovered,
     *  focused, pressed or while its menu is open (the button keeps its see-through box). */
    static android.content.res.ColorStateList labelHoverTint() {
        return new android.content.res.ColorStateList(new int[][]{
                {android.R.attr.state_pressed}, {android.R.attr.state_selected},
                {android.R.attr.state_hovered}, {android.R.attr.state_focused}, {}},
                new int[]{PodUi.TEXT, PodUi.TEXT, PodUi.TEXT, PodUi.TEXT, PodUi.SECONDARY});
    }

    /** An icon-only text button (the × closes): no box behind it, gray turning cyan. */
    private void iconOnly(TextView view) {
        view.setBackground(null);
        view.setTextColor(iconHoverTint());
    }

    /** An in-place text action ("Show all"): no box; cyan, underlined and brighter on hover, press or focus. */
    private void linkLook(TextView view) {
        view.setBackground(null);
        view.setTextColor(PodUi.iconFeedbackTint(PodUi.CYAN));
        view.setOnHoverListener((link, event) -> {
            int flags = link instanceof TextView text ? text.getPaintFlags() : 0;
            boolean inside = event.getActionMasked() != android.view.MotionEvent.ACTION_HOVER_EXIT;
            if (link instanceof TextView text)
                text.setPaintFlags(inside ? flags | android.graphics.Paint.UNDERLINE_TEXT_FLAG
                        : flags & ~android.graphics.Paint.UNDERLINE_TEXT_FLAG);
            return false;
        });
    }

    /** The keyboard button beside a search box (main page 728, drawer 731): keyboard icon and a
     *  small down chevron (it opens a menu), no box, gray, cyan on hover and while its menu is
     *  open. 36 tall like the search box; its chevron is tagged {@code tag + "-chevron"}. */
    static LinearLayout searchKeyboardButton(android.content.Context context, String tag, String description,
            View.OnClickListener open) {
        LinearLayout button = new LinearLayout(context);
        button.setTag(tag);
        button.setGravity(Gravity.CENTER);
        button.setPadding(PodUi.dp(context, 8), 0, PodUi.dp(context, 6), 0);
        ImageView icon = new ImageView(context);
        icon.setTag(tag + "-icon");
        icon.setImageResource(R.drawable.ic_keyboard);
        icon.setImageTintList(iconHoverTint());
        icon.setDuplicateParentStateEnabled(true);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        button.addView(icon, new LinearLayout.LayoutParams(PodUi.dp(context, 24), PodUi.dp(context, 24)));
        ImageView chevron = new ImageView(context);
        chevron.setImageResource(R.drawable.ic_dropdown);
        chevron.setImageTintList(iconHoverTint());
        chevron.setDuplicateParentStateEnabled(true);
        chevron.setTag(tag + "-chevron");
        chevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams chevronParams = new LinearLayout.LayoutParams(
                PodUi.dp(context, 14), PodUi.dp(context, 14));
        chevronParams.setMarginStart(PodUi.dp(context, 3));
        button.addView(chevron, chevronParams);
        button.setClickable(true);
        button.setFocusable(true);
        button.setDefaultFocusHighlightEnabled(false);
        button.setContentDescription(description);
        button.setTooltipText(description);
        button.setOnClickListener(open);
        return button;
    }

    /** The drawer's horizontal lines, under the top bar and under the fixed controls (as
     *  faint as the main page's header line, opaque so it looks the same over the starfield). */
    static final int EDGE_LINE = Color.rgb(32, 35, 41);

    static android.content.res.ColorStateList iconHoverTint() {
        return new android.content.res.ColorStateList(new int[][]{
                {android.R.attr.state_pressed}, {android.R.attr.state_selected},
                {android.R.attr.state_hovered}, {android.R.attr.state_focused}, {}},
                new int[]{PodUi.CYAN, PodUi.CYAN, PodUi.CYAN, PodUi.CYAN, PodUi.SECONDARY});
    }

    /** The small chevron after a header button's label: this button opens a list. */
    private void addChevron(LinearLayout button) {
        ImageView chevron = new ImageView(this);
        chevron.setImageResource(R.drawable.ic_dropdown);
        chevron.setImageTintList(labelHoverTint());
        chevron.setDuplicateParentStateEnabled(true);
        chevron.setTag(button.getTag() + "-chevron");
        chevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams chevronParams = new LinearLayout.LayoutParams(dp(14), dp(14));
        chevronParams.setMarginStart(dp(3));
        button.addView(chevron, chevronParams);
    }

    /** "Sort by: A-Z" (just "A-Z" in portrait) with a small chevron; opens the Sort dropdown. */
    private View sortButton(boolean portrait) {
        sortPortrait = portrait;
        sortButton = headerButton("app-drawer-sort", R.drawable.ic_sort, sortText(),
                sortDescription(), "Sort apps", this::showSortMenu);
        addChevron(sortButton);
        return sortButton;
    }

    /** The current order in bold and brighter; "Sort by:" stays quiet (dropped in portrait). */
    private CharSequence sortText() {
        SpannableStringBuilder text = new SpannableStringBuilder(sortPortrait ? "" : "Sort by: ");
        int start = text.length();
        text.append(DrawerPrefs.SORT_SHORT[sort]);
        text.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), start, text.length(), 0);
        text.setSpan(new ForegroundColorSpan(PodUi.TEXT), start, text.length(), 0);
        return text;
    }

    private String sortDescription() { return "Sort by: " + DrawerPrefs.SORT_LABELS[sort]; }

    private void showSortMenu(View anchor) {
        closeMenu();
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_sort);
        icon.setColorFilter(PodUi.SECONDARY);
        List<DrawerMenu.Row> rows = new ArrayList<>();
        for (int index = 0; index < DrawerPrefs.SORT_LABELS.length; index++) {
            int value = index;
            rows.add(DrawerMenu.Row.pick(DrawerPrefs.SORT_LABELS[index], index == sort, () -> setSort(value)));
        }
        menu = DrawerMenu.showBelow(this, anchor, icon, "Sort by", rows, null);
    }

    private void setSort(int value) {
        sort = value;
        DrawerPrefs.setChoice(this, DrawerPrefs.SORT, value);
        refreshHeader();
        viewChanged();
    }

    /** "View: Grid" (just "Grid" in portrait) with the current layout's icon and a chevron;
     *  opens the Grid / List dropdown, like Sort (it was a toggle whose icon showed the
     *  other layout, so a word beside it could not say which one you were in). */
    private View layoutButton() {
        layoutButton = headerButton("app-drawer-layout", layoutIcon(), layoutText(), layoutDescription(),
                "Change view", this::showLayoutMenu);
        addChevron(layoutButton);
        return layoutButton;
    }

    private int layoutIcon() { return list() ? R.drawable.ic_view_list : R.drawable.ic_view_grid; }

    /** The current layout in bold and brighter; "View:" stays quiet (dropped in portrait). */
    private CharSequence layoutText() {
        SpannableStringBuilder text = new SpannableStringBuilder(sortPortrait ? "" : "View: ");
        int start = text.length();
        text.append(list() ? "List" : "Grid");
        text.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), start, text.length(), 0);
        text.setSpan(new ForegroundColorSpan(PodUi.TEXT), start, text.length(), 0);
        return text;
    }

    private String layoutDescription() { return "View: " + (list() ? "List" : "Grid"); }

    /** The drawer's own window shape: "Window: Landscape" with the shape's icon and a
     *  chevron (just the icon in portrait); opens INAIR default / Portrait / Landscape /
     *  Widescreen. Toolkit's row in App window layouts keeps shaping only the main window. */
    private View windowButton() {
        windowButton = headerButton("app-drawer-window", windowIcon(), sortPortrait ? null : windowText(),
                windowDescription(), "Window shape", this::showWindowMenu);
        addChevron(windowButton);
        return windowButton;
    }

    private int windowIcon() {
        return switch (currentWindowShape) {
            case DisplayModePanel.LAYOUT_PORTRAIT -> R.drawable.ic_window_portrait;
            case DisplayModePanel.LAYOUT_LANDSCAPE -> R.drawable.ic_window_landscape;
            case DisplayModePanel.LAYOUT_WIDE, DisplayModePanel.LAYOUT_ULTRAWIDE -> R.drawable.ic_window_wide;
            default -> R.drawable.ic_window_default;
        };
    }

    private String windowLabel() {
        if (currentWindowShape == DisplayModePanel.LAYOUT_ULTRAWIDE) return "Ultrawide";
        return currentWindowShape < 0 ? "Unknown" : DrawerPrefs.WINDOW_LABELS[currentWindowShape + 1];
    }

    private int observedWindowShape() {
        WindowManager manager = getWindowManager();
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            android.graphics.Rect bounds = manager.getCurrentWindowMetrics().getBounds();
            return DisplayModePanel.layoutForSize(bounds.width(), bounds.height());
        }
        android.graphics.Point size = new android.graphics.Point();
        manager.getDefaultDisplay().getRealSize(size);
        return DisplayModePanel.layoutForSize(size.x, size.y);
    }

    private void refreshWindowShape() {
        int shape = observedWindowShape();
        if (currentWindowShape == shape) return;
        currentWindowShape = shape;
        refreshWindowButton();
        if (openWindowMenuIcon != null && menu != null && menu.isOpen()) {
            openWindowMenuIcon.setImageResource(windowIcon());
            menu.setRows("Window", windowRows());
        }
    }

    /** The current shape in bold and brighter; "Window:" stays quiet. */
    private CharSequence windowText() {
        SpannableStringBuilder text = new SpannableStringBuilder("Window: ");
        int start = text.length();
        text.append(windowLabel());
        text.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), start, text.length(), 0);
        text.setSpan(new ForegroundColorSpan(PodUi.TEXT), start, text.length(), 0);
        return text;
    }

    private String windowDescription() { return "Window: " + windowLabel(); }

    private CharSequence windowLaunchNote() {
        int saved = DrawerPrefs.windowLayout(this);
        if (saved < 0) return "INAIR chooses the starting shape.";
        SpannableStringBuilder note = new SpannableStringBuilder("Opens as ");
        note.append(DrawerPrefs.WINDOW_LABELS[saved + 1]).append('\n');
        int start = note.length();
        note.append("Overrides INAIR on launch");
        note.setSpan(new ForegroundColorSpan(PodUi.WARNING), start, note.length(), 0);
        return note;
    }

    private void showWindowMenu(View anchor) {
        closeMenu();
        refreshWindowShape();
        ImageView icon = new ImageView(this);
        icon.setImageResource(windowIcon());
        icon.setColorFilter(PodUi.SECONDARY);
        openWindowMenuIcon = icon;
        menu = DrawerMenu.showBelowWithNote(this, anchor, icon, "Window", windowLaunchNote(),
                windowRows(), () -> openWindowMenuIcon = null);
    }

    private List<DrawerMenu.Row> windowRows() {
        int saved = DrawerPrefs.windowLayout(this);
        List<DrawerMenu.Row> rows = new ArrayList<>();
        for (int value = -1; value <= DisplayModePanel.LAYOUT_WIDE; value++) {
            int chosen = value;
            rows.add(DrawerMenu.Row.pick(DrawerPrefs.WINDOW_LABELS[value + 1], value == saved,
                    () -> setWindowLayout(chosen)));
            if (value == saved && currentWindowShape >= 0 && currentWindowShape != saved)
                rows.add(DrawerMenu.Row.caption("Current window: " + windowLabel()));
        }
        return rows;
    }

    private void setWindowLayout(int value) {
        if (!DrawerPrefs.setWindowLayout(this, value)) {
            showMessage("The window shape could not be saved. Try again");
            return;
        }
        // A named choice also requests an immediate resize. The indicator follows the effective bounds.
        PrivilegeBridge.get(this).setDrawerWindowLayout(value, true);
    }

    private void showLayoutMenu(View anchor) {
        closeMenu();
        ImageView icon = new ImageView(this);
        icon.setImageResource(layoutIcon());
        icon.setColorFilter(PodUi.SECONDARY);
        List<DrawerMenu.Row> rows = new ArrayList<>();
        rows.add(DrawerMenu.Row.pick("Grid", !list(), () -> setLayout(DrawerPrefs.LAYOUT_GRID)));
        rows.add(DrawerMenu.Row.pick("List", list(), () -> setLayout(DrawerPrefs.LAYOUT_LIST)));
        menu = DrawerMenu.showBelow(this, anchor, icon, "View", rows, null);
    }

    /** Grid tiles have no options button, so the hint names press and hold; list rows show
     *  their ⋮ (drawn with the same icon: the system font may not have that character), and
     *  press and hold works there too. */
    static final int LEGEND_BADGE_DP = 14, LEGEND_GAP_DP = 16;
    /** "Select apps" shortcut: side padding (its highlight reaches this far past the icon and
     *  word), tap height and icon size. */
    static final int SHORTCUT_BLEED_DP = 6, SHORTCUT_HEIGHT_DP = 44, SHORTCUT_ICON_DP = 16;

    /**
     * The hint, centred, and the smart-folder legend: at the right end, level with the hint,
     * when it fits beside the hint's words with {@link #LEGEND_GAP_DP} to spare; otherwise
     * (a narrow window with the long list hint) centred on its own line under the hint.
     */
    static final class HintRow extends ViewGroup {
        private final TextView hint;
        private final View legend;
        /** Optional "Select apps" shortcut at the left end; null for a row without one. */
        private final View shortcut;
        /** Side padding the shortcut and legend keep inside this row (the row is that much wider
         *  than the drawer's content on each side); 0 without a shortcut. */
        private final int bleed;
        private boolean stacked, shortcutShown, shortcutUsable = true;

        HintRow(android.content.Context context, TextView hint, View legend) {
            this(context, hint, legend, null);
        }

        HintRow(android.content.Context context, TextView hint, View legend, View shortcut) {
            super(context);
            this.hint = hint;
            this.legend = legend;
            this.shortcut = shortcut;
            this.bleed = shortcut == null ? 0 : PodUi.dp(context, SHORTCUT_BLEED_DP);
            addView(hint);
            addView(legend);
            if (shortcut != null) addView(shortcut);
        }

        boolean stacked() { return stacked; }

        /** Whether the shortcut has room beside the centred hint in the last measure. It does not
         *  depend on the legend: each side is checked against the hint's words on its own. */
        boolean shortcutShown() { return shortcutShown; }

        private float hintWords() {
            if (hint.getVisibility() == GONE) return 0;
            android.text.Layout layout = hint.getLayout();
            return layout != null && layout.getLineCount() > 0 ? layout.getLineWidth(0)
                    : hint.getPaint().measureText(hint.getText().toString());
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            int unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            int height = 0;
            stacked = false;
            shortcutShown = false;
            if (hint.getVisibility() != GONE) {
                hint.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), unspecified);
                height = hint.getMeasuredHeight();
            }
            int gap = PodUi.dp(getContext(), LEGEND_GAP_DP);
            // The shortcut keeps its (invisible) space while the hint does, so a search does not
            // move the list; it is omitted when its words would come within the gap of the hint's.
            if (shortcut != null && shortcut.getVisibility() != GONE) {
                shortcut.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST), unspecified);
                shortcutShown = shortcut.getMeasuredWidth() - bleed + gap <= (width - hintWords()) / 2f;
                if (shortcutShown) height = Math.max(height, shortcut.getMeasuredHeight());
            }
            int line = height;
            if (legend.getVisibility() != GONE) {
                legend.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST), unspecified);
                float room = (width - hintWords()) / 2f - bleed;
                stacked = legend.getMeasuredWidth() + gap > room;
                height = stacked ? line + legend.getMeasuredHeight() + PodUi.dp(getContext(), 2)
                        : Math.max(line, legend.getMeasuredHeight());
            }
            setMeasuredDimension(width, height);
        }

        @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            int width = right - left;
            int hintHeight = hint.getVisibility() != GONE ? hint.getMeasuredHeight() : 0;
            int line = Math.max(hintHeight, shortcutShown ? shortcut.getMeasuredHeight() : 0);
            if (hint.getVisibility() != GONE) hint.layout(0, (line - hintHeight) / 2, width,
                    (line - hintHeight) / 2 + hintHeight);
            if (shortcut != null && shortcut.getVisibility() != GONE) {
                if (shortcutShown) {
                    int h = shortcut.getMeasuredHeight();
                    shortcut.layout(0, (line - h) / 2, shortcut.getMeasuredWidth(), (line - h) / 2 + h);
                } else {
                    shortcut.layout(0, 0, 0, 0);
                }
                // An omitted shortcut is neither tappable nor reachable by keyboard or screen reader.
                if (shortcutUsable != shortcutShown) {
                    shortcutUsable = shortcutShown;
                    shortcut.setClickable(shortcutShown);
                    shortcut.setFocusable(shortcutShown);
                    shortcut.setImportantForAccessibility(shortcutShown ? IMPORTANT_FOR_ACCESSIBILITY_AUTO
                            : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
                }
            }
            if (legend.getVisibility() == GONE) return;
            int w = legend.getMeasuredWidth(), h = legend.getMeasuredHeight();
            if (stacked) {
                int y = line + PodUi.dp(getContext(), 2), x = (width - w) / 2;
                legend.layout(x, y, x + w, y + h);
            } else {
                int y = (Math.max(line, h) - h) / 2;
                legend.layout(width - bleed - w, y, width - bleed, y + h);
            }
        }
    }

    private CharSequence hintText() {
        if (!list()) return "Tap to open · Hold for options";
        // The icon has its own space at both sides, so no spaces around it.
        SpannableStringBuilder text = new SpannableStringBuilder("Tap to open · Tap");
        android.graphics.drawable.Drawable dots = getDrawable(R.drawable.ic_more_vert);
        if (dots == null) return "Tap to open · Hold for options";
        dots = dots.mutate();
        dots.setTint(PodUi.SECONDARY);
        int size = dp(14);
        dots.setBounds(0, 0, size, size);
        int start = text.length();
        text.append("⋮");
        text.setSpan(new android.text.style.ImageSpan(dots, android.text.style.DynamicDrawableSpan.ALIGN_CENTER),
                start, text.length(), 0);
        text.append("or hold for options");
        return text;
    }

    private void setLayout(int value) {
        layout = value;
        DrawerPrefs.setLayout(this, value);
        refreshHeader();
        viewChanged();
    }

    /** Brings the Sort and Layout buttons up to date with the current choices. */
    private void refreshHeader() {
        if (sortButton != null) {
            TextView label = sortButton.findViewWithTag("app-drawer-sort-label");
            if (label != null) label.setText(sortText());
            sortButton.setContentDescription(sortDescription());
        }
        if (layoutButton != null) {
            ImageView icon = layoutButton.findViewWithTag("app-drawer-layout-icon");
            if (icon != null) icon.setImageResource(layoutIcon());
            TextView label = layoutButton.findViewWithTag("app-drawer-layout-label");
            if (label != null) label.setText(layoutText());
            layoutButton.setContentDescription(layoutDescription());
        }
        refreshWindowButton();
        if (hint != null) hint.setText(hintText());
    }

    private void refreshWindowButton() {
        if (windowButton != null) {
            ImageView icon = windowButton.findViewWithTag("app-drawer-window-icon");
            if (icon != null) icon.setImageResource(windowIcon());
            TextView label = windowButton.findViewWithTag("app-drawer-window-label");
            if (label != null) label.setText(windowText());
            windowButton.setContentDescription(windowDescription());
        }
    }

    /** All / Favorites / Apps / Folders (saved) or Hidden (not saved), from the tabs under the
     *  search box. */
    private void setContent(int value) {
        showingHidden = value == DrawerPrefs.CONTENT_HIDDEN;
        if (showingHidden) {
            renderGrid();
            scroll.scrollTo(0, 0);
            return;
        }
        content = value;
        DrawerPrefs.setContent(this, value);
        renderGrid();
        scroll.scrollTo(0, 0);
    }

    private void showKeyboardMenu(View anchor) {
        closeMenu();
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_keyboard);
        icon.setColorFilter(PodUi.SECONDARY);
        menu = DrawerMenu.showBelow(this, anchor, icon, "Keyboard", keyboardRows(), null);
    }

    /** Only the system keyboard with side keys includes the A-Z column. */
    static final String SYSTEM_KEYBOARD = "System keyboard & side keys";
    static final String SYSTEM_KEYBOARD_ONLY = "System keyboard";
    static final String CUSTOM_KEYBOARD_LAYOUTS = "Custom layouts";
    /** The full keypad's name and the compact keypad's. */
    static final String BUILT_IN_KEYPAD = "Full built-in keyboard";
    static final String BUILT_IN_COMPACT = "Compact built-in keyboard";

    /** The keyboard choice (checked) and "Show when the drawer opens" (checked when on). */
    private List<DrawerMenu.Row> keyboardRows() {
        boolean onOpen = AppPreferences.isAppDrawerKeyboardEnabled(this);
        List<DrawerMenu.Row> rows = new ArrayList<>();
        rows.add(DrawerMenu.Row.choice(SYSTEM_KEYBOARD_ONLY, searchKeyboard == DrawerPrefs.KEYBOARD_SYSTEM_ONLY,
                () -> setSearchKeyboard(DrawerPrefs.KEYBOARD_SYSTEM_ONLY)));
        rows.add(DrawerMenu.Row.centeredHeader(CUSTOM_KEYBOARD_LAYOUTS));
        rows.add(DrawerMenu.Row.choice(SYSTEM_KEYBOARD, searchKeyboard == DrawerPrefs.KEYBOARD_SYSTEM,
                () -> setSearchKeyboard(DrawerPrefs.KEYBOARD_SYSTEM)));
        rows.add(DrawerMenu.Row.choice(BUILT_IN_KEYPAD, searchKeyboard == DrawerPrefs.KEYBOARD_KEYPAD,
                () -> setSearchKeyboard(DrawerPrefs.KEYBOARD_KEYPAD)));
        rows.add(DrawerMenu.Row.choice(BUILT_IN_COMPACT, searchKeyboard == DrawerPrefs.KEYBOARD_COMPACT,
                () -> setSearchKeyboard(DrawerPrefs.KEYBOARD_COMPACT)));
        if (usesKeypad()) rows.add(DrawerKeypad.outsideTapSetting(this, this::refreshKeyboardMenu));
        // A setting for the menu as a whole, not a third keyboard: its own card with a switch.
        rows.add(DrawerMenu.Row.setting("Show when the drawer opens", null, onOpen, () -> {
            AppPreferences.setAppDrawerKeyboardEnabled(this, !onOpen);
            if (!usesKeypad()) keyboardOnOpen(!onOpen);
            refreshKeyboardMenu();
        }));
        return rows;
    }

    private void refreshKeyboardMenu() {
        if (menu != null && menu.isOpen()) menu.setRows("Keyboard", keyboardRows());
    }

    boolean usesKeypad() { return DrawerPrefs.isKeypad(searchKeyboard); }  // Full or compact

    /** Switches the search keyboard. Choosing the keypad shows it straight away, so the choice
     *  is visible; choosing the system keyboard puts the keypad away. */
    private void setSearchKeyboard(int value) {
        if (value != searchKeyboard && DrawerPrefs.setSearchKeyboard(this, value)) {
            syncKeyboardChoice();
            if (usesKeypad()) showKeypad();
        }
        refreshKeyboardMenu();
    }

    /** A retained drawer can regain focus after the main page changed the shared choice. */
    private void syncKeyboardChoice() {
        int value = DrawerPrefs.searchKeyboard(this);
        if (searchKeyboard == value) return;
        searchKeyboard = value;
        if (!DrawerPrefs.sideKeys(value)) setLetterFilter(null);
        keypad.setCompact(value == DrawerPrefs.KEYBOARD_COMPACT);
        applySearchKeyboard();
        updateRail(railLetters, railChosen);
    }

    /** Keypad: search never asks for the system keyboard, and an open one is put away.
     *  System keyboard: the keypad hides and search opens the system keyboard as before. */
    private void applySearchKeyboard() {
        boolean keypadMode = usesKeypad();
        search.setShowSoftInputOnFocus(!keypadMode);
        keyboardOnOpen(!keypadMode && AppPreferences.isAppDrawerKeyboardEnabled(this));
        if (keypadMode) {
            InputMethodManager input = getSystemService(InputMethodManager.class);
            if (input != null) input.hideSoftInputFromWindow(search.getWindowToken(), 0);
        } else {
            hideKeypad();
        }
    }

    private void showKeypad() {
        if (keypad == null || !usesKeypad()) return;
        // The apps fade out just above the keys (and beside them, when they show there), as if they slide under them:
        // the stage sets that up.
        keypad.setVisibility(View.VISIBLE);
        updateRail(railLetters, railChosen);
        if (!search.hasFocus()) search.requestFocus();
    }

    private void hideKeypad() {
        if (keypad == null) return;
        keypad.stopRepeat();
        keypad.setVisibility(View.GONE);
        updateRail(railLetters, railChosen);
    }

    boolean keypadShown() { return keypad != null && keypad.getVisibility() == View.VISIBLE; }

    /** Window keyboard state for later openings: visible when the switch is on, else hidden. */
    private void keyboardOnOpen(boolean on) {
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | (on ? WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                        : WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN));
    }

    private void showKeyboard() {
        search.requestFocus();
        search.post(() -> {
            InputMethodManager input = getSystemService(InputMethodManager.class);
            if (input != null && search.hasFocus()) input.showSoftInput(search, 0);
        });
    }

    /** Messages show for a few seconds, then fold away so the list moves back up. */
    static final long MESSAGE_MS = 4000, LONG_MESSAGE_MS = 6500;
    private final Runnable hideMessage = () -> showMessage(null);

    private void showMessage(String text) {
        if (message == null) return;
        boolean shown = text != null && !text.isEmpty();
        message.removeCallbacks(hideMessage);
        message.setText(shown ? text : "");
        message.setVisibility(shown ? View.VISIBLE : View.GONE);
        if (shown) message.postDelayed(hideMessage, text.length() > 50 ? LONG_MESSAGE_MS : MESSAGE_MS);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            refreshWindowShape();
            if (keypad != null) syncKeyboardChoice();
            refreshOpenWindows();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        refreshWindowShape();
        refreshOpenWindows();
        if (!reloadOnResume) return;
        reloadOnResume = false;
        loadApps();
        renderGrid();
        renderPanel();
    }

    /** Back closes an open menu first, then an open folder, then the keypad, then a letter
     *  filter, then selection, then the drawer. (The X in the header closes the drawer at once.) */
    @Override protected boolean closeNavigationMenus() {
        if (menu != null && menu.isOpen()) { closeMenu(); return true; }
        if (folderPanel != null) { closeFolder(); return true; }
        if (keypadShown()) { hideKeypad(); return true; }
        if (letterFilter != null) { setLetterFilter(null); return true; }
        if (selecting) { stopSelecting(); return true; }
        return super.closeNavigationMenus();
    }

    @Override protected void onDestroy() {
        if (capacityLease != null) capacityLease.close();
        sizeGeneration++;
        closeMenu();
        if (icons != null) icons.close();
        super.onDestroy();
    }

    /** Launchable apps and saved drawer choices, minus apps that are no longer installed. */
    private void loadApps() {
        apps.clear();
        byPackage.clear();
        installedAt.clear();
        appInfo.clear();
        for (LauncherAppPicker.App app : LauncherAppPicker.installedLaunchers(getPackageManager(), 0)) {
            if (HIDDEN.contains(app.packageName())) continue;
            apps.add(app);
            byPackage.put(app.packageName(), app);
        }
        // One package query gives every app's category, game flag and install time.
        try {
            for (android.content.pm.PackageInfo info : getPackageManager().getInstalledPackages(0)) {
                if (!byPackage.containsKey(info.packageName) || info.applicationInfo == null) continue;
                ApplicationInfo application = info.applicationInfo;
                @SuppressWarnings("deprecation") boolean game =
                        (application.flags & ApplicationInfo.FLAG_IS_GAME) != 0;
                appInfo.put(info.packageName, new DrawerSmartFolders.AppInfo(info.packageName,
                        application.category, game, info.firstInstallTime));
                installedAt.put(info.packageName, info.firstInstallTime);
                appFiles.put(info.packageName, packageFiles(application));
            }
        } catch (RuntimeException unavailable) { /* smart folders then use the built-in list only */ }
        loadChoices();
        readSizes();
    }

    /** An app's installed package files: its main APK and any split APKs. */
    private static String[] packageFiles(ApplicationInfo application) {
        String[] splits = application.splitSourceDirs == null ? new String[0] : application.splitSourceDirs;
        String[] files = new String[splits.length + 1];
        files[0] = application.sourceDir;
        System.arraycopy(splits, 0, files, 1, splits.length);
        return files;
    }

    /** Adds up each app's package files off the main thread (no permission needed: Android
     *  lets any app read installed APKs), then fills the size labels. Apps whose files can't be
     *  read show no size. */
    private void readSizes() {
        int generation = ++sizeGeneration;
        Map<String, String[]> files = new HashMap<>(appFiles);
        Thread reader = new Thread(() -> {
            Map<String, Long> sizes = new HashMap<>();
            for (Map.Entry<String, String[]> entry : files.entrySet()) {
                long total = 0;
                for (String path : entry.getValue()) {
                    if (path == null) continue;
                    try { total += new java.io.File(path).length(); } catch (SecurityException ignored) { }
                }
                if (total > 0) sizes.put(entry.getKey(), total);
            }
            runOnUiThread(() -> {
                if (generation != sizeGeneration || isDestroyed()) return;
                appSizes.clear();
                appSizes.putAll(sizes);
                fillSizes();
            });
        }, "ToolkitDrawerSizes");
        reader.setDaemon(true);
        reader.start();
    }

    /** Shows the read sizes on the list rows now on screen. */
    private void fillSizes() {
        sizeViews.removeIf(view -> view.getParent() == null);
        for (TextView view : sizeViews) showSize(view);
    }

    private void showSize(TextView view) {
        Long bytes = appSizes.get(String.valueOf(view.getTag()).substring(SIZE_TAG.length()));
        view.setText(bytes == null ? "" : android.text.format.Formatter.formatShortFileSize(this, bytes));
        view.setVisibility(bytes == null ? View.GONE : View.VISIBLE);
    }

    static final String SIZE_TAG = "app-drawer-size:";

    /** A list row's app size label, right before its ⋮: small and gray, filled in once the
     *  sizes are read. */
    private TextView sizeLabel(String pkg) {
        TextView size = PodUi.text(this, "", 12f, PodUi.SECONDARY);
        size.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        size.setSingleLine(true);
        size.setTag(SIZE_TAG + pkg);
        size.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        showSize(size);
        if (sizeViews.size() > 400) sizeViews.removeIf(view -> view.getParent() == null);
        sizeViews.add(size);
        return size;
    }

    private void loadChoices() {
        folders = DrawerFolders.pruned(DrawerFolders.load(this), byPackage.keySet());
        favorites = DrawerPrefs.favorites(this);
        hiddenApps = DrawerPrefs.hidden(this);
        names = DrawerPrefs.names(this);
        recent = DrawerPrefs.recent(this);
        sort = DrawerPrefs.sort(this);
        iconSize = DrawerPrefs.iconSize(this);
        labels = DrawerPrefs.labels(this);
        layout = DrawerPrefs.layout(this);
        content = DrawerPrefs.content(this);
        showRecent = DrawerPrefs.showRecent(this);
        showSize = DrawerPrefs.showSize(this);
        smartOn = DrawerPrefs.smartFolders(this);
        smartHidden = DrawerPrefs.smartHidden(this);
        smartOverrides = DrawerPrefs.smartOverrides(this);
    }

    private boolean list() { return layout == DrawerPrefs.LAYOUT_LIST; }

    /** Columns for a grid (or list) {@code widthPx} wide: grid cells at the minimum cell width,
     *  at least three; list columns at least {@link DrawerPrefs#LIST_COLUMN_MIN_DP} wide. */
    private int columnsFor(int widthPx) {
        // List columns are at least the minimum wide with the gaps between them counted.
        return list() ? Math.max(1, (widthPx + dp(LIST_GAP_DP)) / (dp(DrawerPrefs.LIST_COLUMN_MIN_DP) + dp(LIST_GAP_DP)))
                : columnsFor(widthPx, dp(cellMinDp()));
    }

    /** What the drawer knows about an app for smart folders; unknown apps get no category. */
    private DrawerSmartFolders.AppInfo infoOf(String pkg) {
        DrawerSmartFolders.AppInfo info = appInfo.get(pkg);
        return info != null ? info : new DrawerSmartFolders.AppInfo(pkg,
                DrawerSmartFolders.CATEGORY_UNDEFINED, false, 0L);
    }

    /** The smart folders to show and their visible apps (A-Z; Recently installed newest first). */
    private Map<DrawerSmartFolders.Kind, List<String>> smartFolders() {
        if (!smartOn) return Map.of();
        List<DrawerSmartFolders.AppInfo> infos = new ArrayList<>();
        List<LauncherAppPicker.App> visibleApps = new ArrayList<>();
        for (LauncherAppPicker.App app : apps) if (visible(app)) visibleApps.add(app);
        visibleApps.sort(byName());
        for (LauncherAppPicker.App app : visibleApps) infos.add(infoOf(app.packageName()));
        return DrawerSmartFolders.build(infos, smartOverrides, smartHidden, System.currentTimeMillis());
    }

    /** The apps in one smart folder now (empty when it has too few or is hidden). */
    private List<LauncherAppPicker.App> appsIn(DrawerSmartFolders.Kind kind) {
        List<LauncherAppPicker.App> out = new ArrayList<>();
        for (String pkg : smartFolders().getOrDefault(kind, List.of())) {
            LauncherAppPicker.App app = byPackage.get(pkg);
            if (app != null) out.add(app);
        }
        // The drawer's Sort by order, except Recently installed: newest first is its point.
        return kind == DrawerSmartFolders.Kind.RECENT ? out : ordered(out);
    }

    /** The installed apps the drawer lists (tests). */
    List<LauncherAppPicker.App> appsForTest() { return new ArrayList<>(apps); }

    /** Stands in for the helper's open-window list (tests; the emulator has no helper). */
    void setOpenWindowsForTest(List<String> packages) { openWindows = List.copyOf(packages); }

    /** Re-reads saved folders and drawer choices, e.g. after a settings restore. */
    void reloadFolders() {
        loadChoices();
        refreshHeader();
        if (tabs != null) tabs.select(showingHidden ? DrawerPrefs.CONTENT_HIDDEN : content);
        renderGrid();
        renderPanel();
    }

    /** Columns that fit {@code widthPx} at the minimum cell width, never fewer than three. */
    static int columnsFor(int widthPx, int cellMinPx) {
        return Math.max(3, cellMinPx <= 0 ? 3 : widthPx / cellMinPx);
    }

    /** The name the drawer shows: the drawer-only name if one was set, else the app's own. */
    String nameOf(LauncherAppPicker.App app) {
        String alias = names.get(app.packageName());
        return alias != null ? alias : app.label();
    }

    private boolean visible(LauncherAppPicker.App app) { return !hiddenApps.contains(app.packageName()); }

    private boolean matches(LauncherAppPicker.App app, String query) {
        return WidgetPickerSearch.matches(nameOf(app), query)
                || WidgetPickerSearch.matches(app.label(), query);
    }

    private Comparator<LauncherAppPicker.App> byName() {
        return (a, b) -> {
            int order = collator.compare(nameOf(a), nameOf(b));
            return order != 0 ? order : a.packageName().compareTo(b.packageName());
        };
    }

    private long installTime(String pkg) {
        Long time = installedAt.get(pkg);
        if (time == null) {
            try { time = getPackageManager().getPackageInfo(pkg, 0).firstInstallTime; }
            catch (Exception unavailable) { time = 0L; }
            installedAt.put(pkg, time);
        }
        return time;
    }

    /** Visible apps in the chosen order; ties (and never-opened apps) fall back to the name. */
    private List<LauncherAppPicker.App> ordered(List<LauncherAppPicker.App> list) {
        List<LauncherAppPicker.App> out = new ArrayList<>(list);
        Comparator<LauncherAppPicker.App> name = byName();
        switch (sort) {
            case DrawerPrefs.SORT_RECENT -> out.sort(Comparator.comparingLong(
                    (LauncherAppPicker.App app) -> -recent.getOrDefault(app.packageName(), 0L)).thenComparing(name));
            case DrawerPrefs.SORT_INSTALLED -> out.sort(Comparator.comparingLong(
                    (LauncherAppPicker.App app) -> -installTime(app.packageName())).thenComparing(name));
            default -> out.sort(name);
        }
        return out;
    }

    /** Favorites in your order: apps, your folders and smart folders. Entries that are
     *  gone, hidden or (a smart folder) not shown now are left out. */
    private List<Object> favoriteItems() {
        List<Object> out = new ArrayList<>();
        for (String entry : favorites) {
            LauncherAppPicker.App app = byPackage.get(entry);
            if (app != null) {
                if (visible(app)) out.add(app);
                continue;
            }
            DrawerFolders.Folder folder = DrawerFolders.find(folders, entry);
            if (folder != null) { out.add(folder); continue; }
            DrawerSmartFolders.Kind kind = DrawerSmartFolders.Kind.byFolderId(entry);
            if (kind != null && smart.containsKey(kind)) out.add(kind);
        }
        return out;
    }

    /** What a favorites entry is saved as: the package, the folder id or the smart folder id. */
    private static String favoriteKey(Object item) {
        if (item instanceof LauncherAppPicker.App app) return app.packageName();
        if (item instanceof DrawerFolders.Folder folder) return folder.id();
        return ((DrawerSmartFolders.Kind) item).folderId();
    }

    /** Your folders and the smart folders, A-Z by name in one list (the badge tells them
     *  apart). On a tie your folder comes first. */
    private List<Object> folderItems(List<DrawerFolders.Folder> mine,
            Collection<DrawerSmartFolders.Kind> kinds) {
        List<Object> out = new ArrayList<>(mine);
        out.addAll(kinds);
        out.sort((a, b) -> collator.compare(folderTitle(a), folderTitle(b)));
        return out;
    }

    private static String folderTitle(Object item) {
        return item instanceof DrawerFolders.Folder folder ? folder.name() : ((DrawerSmartFolders.Kind) item).title;
    }

    private List<LauncherAppPicker.App> recentApps(int limit) {
        List<LauncherAppPicker.App> out = new ArrayList<>();
        for (String pkg : recent.keySet()) {
            if (out.size() >= limit) break;
            LauncherAppPicker.App app = byPackage.get(pkg);
            if (app != null && visible(app)) out.add(app);
        }
        return out;
    }

    private List<LauncherAppPicker.App> hiddenInstalled() {
        List<LauncherAppPicker.App> out = new ArrayList<>();
        for (LauncherAppPicker.App app : apps) if (!visible(app)) out.add(app);
        out.sort(byName());
        return out;
    }

    private int iconDp() { return DrawerPrefs.ICON_DP[iconSize]; }
    private int cellMinDp() { return DrawerPrefs.CELL_MIN_DP[iconSize]; }

    void renderGrid() {
        if (grid == null || isFinishing()) return;
        int width = scroll.getWidth() - grid.getPaddingLeft() - grid.getPaddingRight()
                - scroll.getPaddingLeft() - scroll.getPaddingRight();
        columns = columnsFor(width > 0 ? width : dp(cellMinDp() * 4));
        grid.removeAllViews();
        String query = search.getText().toString();
        boolean searching = !query.trim().isEmpty();
        boldQuery = searching ? query.trim() : "";
        // A search replaces the letter filter; filtering by either works the same way below.
        String letter = searching ? null : letterFilter;
        boolean filtering = searching || letter != null;
        // Searching, a letter and selection always cover every app and folder, so the
        // All / Apps / Folders tabs step aside for them. While searching or filtering they keep
        // their space (no jump while typing) and the count stays; while selecting the row and
        // the hint fold away so the selection bar sits right under the search box.
        // Hidden apps never show in All, Apps or Folders, only in the Hidden tab, which is
        // there only while some app is hidden (unhiding the last one goes back to the saved tab).
        List<LauncherAppPicker.App> hiddenList = new ArrayList<>();
        for (LauncherAppPicker.App app : apps) if (!visible(app)) hiddenList.add(app);
        if (hiddenList.isEmpty() && showingHidden) {
            showingHidden = false;
            if (tabs != null) tabs.select(content);
        }
        if (tabs != null) tabs.setTabShown(DrawerPrefs.CONTENT_HIDDEN, !hiddenList.isEmpty());
        // The Favorites tab is there while there are favorites; removing the last one
        // while it is open goes back to All, and that is saved.
        smart = smartFolders();
        List<Object> favoriteList = favoriteItems();
        if (favoriteList.isEmpty() && content == DrawerPrefs.CONTENT_FAVORITES) {
            content = DrawerPrefs.CONTENT_ALL;
            DrawerPrefs.setContent(this, content);
            if (tabs != null && !showingHidden) tabs.select(content);
        }
        if (tabs != null) tabs.setTabShown(DrawerPrefs.CONTENT_FAVORITES, !favoriteList.isEmpty());
        // Selecting from Favorites stays in Favorites (it used to switch to every app). A
        // search or letter still covers every app.
        selectingFavorites = selecting && !filtering && !showingHidden
                && content == DrawerPrefs.CONTENT_FAVORITES;
        updateFavoriteAction();
        int tab = filtering || (selecting && !selectingFavorites) ? DrawerPrefs.CONTENT_ALL
                : showingHidden ? DrawerPrefs.CONTENT_HIDDEN : content;
        if (tabRow != null) tabRow.setVisibility(selecting ? View.GONE : View.VISIBLE);
        if (tabs != null) tabs.setVisibility(filtering ? View.INVISIBLE : View.VISIBLE);
        if (hint != null) hint.setVisibility(selecting ? View.GONE : filtering ? View.INVISIBLE : View.VISIBLE);
        // The Select apps shortcut goes with the hint: gone while selecting, space kept (so the
        // list does not move) but not tappable while filtering. Not tied to the legend.
        if (selectShortcut != null)
            selectShortcut.setVisibility(selecting ? View.GONE : filtering ? View.INVISIBLE : View.VISIBLE);
        // The legend follows the hint while the tab shows a smart folder's badge.
        boolean badges = !showingHidden && switch (content) {
            case DrawerPrefs.CONTENT_ALL, DrawerPrefs.CONTENT_FOLDERS -> !smart.isEmpty();
            case DrawerPrefs.CONTENT_FAVORITES -> favoriteList.stream().anyMatch(item -> item instanceof DrawerSmartFolders.Kind);
            default -> false;
        };
        if (legend != null && hint != null) legend.setVisibility(badges ? hint.getVisibility() : View.GONE);
        List<LauncherAppPicker.App> visibleApps = new ArrayList<>();
        for (LauncherAppPicker.App app : apps) if (visible(app)) visibleApps.add(app);

        // The rail's letters come from every visible app and folder name.
        Set<String> withApps = new LinkedHashSet<>();
        List<DrawerFolders.Folder> sortedFolders = DrawerFolders.sorted(folders);
        for (DrawerFolders.Folder folder : sortedFolders) withApps.add(DrawerLetterRail.letterOf(folder.name()));
        List<LauncherAppPicker.App> orderedApps = ordered(visibleApps);
        for (LauncherAppPicker.App app : orderedApps) withApps.add(DrawerLetterRail.letterOf(nameOf(app)));

        if (filtering) {
            // Matching folders first (A-Z), then every matching app, those in folders too.
            // Folders can't be picked in selection mode, so they step aside there.
            List<Object> shown = new ArrayList<>();
            if (!selecting) for (DrawerFolders.Folder folder : sortedFolders) {
                boolean show = searching ? WidgetPickerSearch.matches(folder.name(), query)
                        : letter.equals(DrawerLetterRail.letterOf(folder.name()));
                if (show) shown.add(folder);
            }
            int matches = 0;
            for (LauncherAppPicker.App app : orderedApps) {
                boolean show = searching ? matches(app, query)
                        : letter.equals(DrawerLetterRail.letterOf(nameOf(app)));
                if (!show) continue;
                shown.add(app);
                matches++;
            }
            summary.setText(matches + " of " + visibleApps.size() + " apps");
            List<String> covered = new ArrayList<>();
            if (selecting) for (Object item : shown)
                if (item instanceof LauncherAppPicker.App app) covered.add(app.packageName());
            selectableShown = covered;
            updateSelectAll();
            if (letter != null) grid.addView(letterHeader(letter), sectionParams(false));
            if (shown.isEmpty()) addEmpty(apps.isEmpty() ? "No launchable apps are available."
                    : searching ? "No app names start with that search."
                    : "No app names start with " + letterText(letter) + ".");
            else fillGrid(grid, shown, columns, true, null, Section.ALL);
            updateRail(searching ? Set.of() : withApps, letter);
            return;
        }

        if (tab == DrawerPrefs.CONTENT_FAVORITES && selecting) {
            // Your favorite apps, in your order; favorite folders step aside (folders can't be
            // selected), as they do in every selection.
            List<Object> favoriteApps = new ArrayList<>();
            List<String> covered = new ArrayList<>();
            for (Object item : favoriteList)
                if (item instanceof LauncherAppPicker.App app) {
                    favoriteApps.add(app);
                    covered.add(app.packageName());
                }
            selectableShown = covered;
            updateSelectAll();
            fillGrid(grid, favoriteApps, columns, true, null, Section.FAVORITES);
            updateRail(Set.of(), null);
            return;
        }
        if (tab == DrawerPrefs.CONTENT_FAVORITES) {
            summary.setText(favoriteList.size() + (favoriteList.size() == 1 ? " favorite" : " favorites"));
            // In your own order (Move left / right in an app's menu).
            fillGrid(grid, favoriteList, columns, true, null, Section.FAVORITES);
            updateRail(Set.of(), null);
            return;
        }

        if (tab == DrawerPrefs.CONTENT_HIDDEN) {
            summary.setText(hiddenList.size() + (hiddenList.size() == 1 ? " hidden app" : " hidden apps"));
            fillGrid(grid, ordered(hiddenList), columns, true, null, Section.ALL);
            updateRail(Set.of(), null);
            return;
        }

        // Apps tab, and selection: every app, those in folders too (they say which folder).
        if (tab == DrawerPrefs.CONTENT_APPS || selecting) {
            List<String> covered = new ArrayList<>();
            if (selecting) for (LauncherAppPicker.App app : orderedApps) covered.add(app.packageName());
            selectableShown = covered;
            updateSelectAll();
            summary.setText(appCount(visibleApps.size()));
            if (orderedApps.isEmpty()) addEmpty(emptyAppsText());
            else fillGrid(grid, orderedApps, columns, true, null, Section.ALL);
            updateRail(withApps, null);
            return;
        }

        // Folders: yours and the smart folders, A-Z in one section.
        List<Object> folderItems = folderItems(sortedFolders, smart.keySet());
        if (tab == DrawerPrefs.CONTENT_FOLDERS) {
            summary.setText(folderItems.size() + (folderItems.size() == 1 ? " folder" : " folders"));
            grid.addView(foldersHeading(), sectionParams(false));
            if (folderItems.isEmpty()) addEmpty(smartOn
                    ? "No folders yet. Make one with New folder above."
                    : "No folders yet. Make one with New folder above, or turn on smart folders in Menu.");
            else fillGrid(grid, folderItems, columns, false, null, Section.ALL);
            // The A-Z rail is for long app lists; a letter would bring every app back anyway.
            updateRail(Set.of(), null);
            return;
        }

        // All: Favorites, Recent and Folders above the apps that are not in a folder.
        List<LauncherAppPicker.App> listed = new ArrayList<>();
        for (LauncherAppPicker.App app : orderedApps)
            if (DrawerFolders.folderOf(folders, app.packageName()) == null) listed.add(app);
        summary.setText(appCount(visibleApps.size()));
        // Recent is one grid row; a list gets a few rows instead.
        int recentLimit = list() ? Math.max(4, columns * 2) : columns;
        List<LauncherAppPicker.App> recentList = showRecent ? recentApps(recentLimit) : List.of();
        boolean headed = !favoriteList.isEmpty() || !recentList.isEmpty() || !folderItems.isEmpty();
        if (!favoriteList.isEmpty()) {
            grid.addView(sectionLabel("Favorites", false), sectionParams(false));
            fillGrid(grid, favoriteList, columns, false, null, Section.FAVORITES);
        }
        if (!recentList.isEmpty()) {
            grid.addView(sectionLabel("Recent", false), sectionParams(!favoriteList.isEmpty()));
            fillGrid(grid, recentList, columns, false, null, Section.RECENT);
        }
        if (!folderItems.isEmpty()) {
            grid.addView(foldersHeading(), sectionParams(!favoriteList.isEmpty() || !recentList.isEmpty()));
            fillGrid(grid, folderItems, columns, false, null, Section.ALL);
        }
        if (!listed.isEmpty()) {
            if (headed) grid.addView(sectionLabel("All apps", false), sectionParams(true));
            fillGrid(grid, listed, columns, false, null, Section.ALL);
        } else if (folderItems.isEmpty()) {
            addEmpty(emptyAppsText());
        }
        // The rail stays in every sort order; a search hides it.
        updateRail(withApps, null);
    }

    private static String appCount(int count) { return count + (count == 1 ? " app" : " apps"); }

    private String emptyAppsText() {
        return apps.isEmpty() ? "No launchable apps are available."
                : "Every app is hidden. Show them again from Menu, Hidden apps.";
    }

    private void addEmpty(String text) {
        TextView empty = PodUi.readingText(this, text, 14f, PodUi.SECONDARY);
        empty.setTag("app-drawer-empty");
        empty.setPadding(dp(12), dp(22), dp(12), dp(22));
        grid.addView(empty, new LinearLayout.LayoutParams(-1, -2));
    }

    /** {@code name} with its first letters in bold while they match the search. */
    private CharSequence bolded(String name) {
        if (boldQuery.isEmpty() || name == null) return name;
        String trimmed = name.trim();
        int lead = name.indexOf(trimmed);
        if (!trimmed.toLowerCase(java.util.Locale.ROOT).startsWith(boldQuery.toLowerCase(java.util.Locale.ROOT)))
            return name;
        SpannableStringBuilder text = new SpannableStringBuilder(name);
        text.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), lead, lead + boldQuery.length(), 0);
        return text;
    }

    /** Shows only apps (and folders) whose name starts with {@code letter}; null shows all. */
    private void setLetterFilter(String letter) {
        if (java.util.Objects.equals(letter, letterFilter)) return;
        letterFilter = letter;
        if (grid == null) return;
        renderGrid();
        scroll.scrollTo(0, 0);
    }

    private static String letterText(String letter) {
        return "#".equals(letter) ? "a number or symbol" : letter;
    }

    /** "Starting with M" above a letter-filtered grid, with a way back to every app. */
    private View letterHeader(String letter) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setTag("app-drawer-letter-filter");
        TextView label = sectionLabel("Starting with " + letterText(letter), false);
        // The letter itself is what to look for: brighter than the quiet "Starting with".
        SpannableStringBuilder text = new SpannableStringBuilder("Starting with ");
        int start = text.length();
        text.append(letterText(letter));
        text.setSpan(new ForegroundColorSpan(PodUi.TEXT), start, text.length(), 0);
        label.setText(text);
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView all = panelAction("Show all", PodUi.CYAN, "app-drawer-letter-clear",
                () -> setLetterFilter(null));
        linkLook(all);
        all.setContentDescription("Show all apps");
        row.addView(all, new LinearLayout.LayoutParams(-2, dp(36)));
        return row;
    }

    /** Inset of the New folder icon inside its 36-unit button: small before the glyph so it
     *  sits about two spaces after "Folders", the rest after it and above/below (22-unit glyph,
     *  A little bigger than 20 so it's easy to spot). */
    static final int NEW_FOLDER_INSET_START_DP = 4, NEW_FOLDER_INSET_END_DP = 10, NEW_FOLDER_INSET_Y_DP = 7;
    /** The Folders heading's "+" at rest: 70% cyan, full text colour on hover, press and focus. */
    static final int NEW_FOLDER_IDLE = 0xB365E6FF;

    /** "Folders" with the New folder icon right after it (731 had a cyan "New folder" link
     *  at the far right, which looked detached). Cyan like Toolkit's other actions you may not
     *  look for (gray was easy to miss), white on hover, like "Show all". Also in Menu, for
     *  when no Folders heading shows. */
    private View foldersHeading() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setTag("app-drawer-folders-heading");
        TextView label = sectionLabel("Folders", false);
        // No end padding: the icon's own small inset is the gap after the word.
        label.setPadding(label.getPaddingLeft(), 0, 0, 0);
        row.addView(label, new LinearLayout.LayoutParams(-2, -2));
        ImageView add = new ImageView(this);
        add.setTag("app-drawer-new-folder");
        add.setImageResource(R.drawable.ic_new_folder);
        add.setImageTintList(new android.content.res.ColorStateList(new int[][]{
                {android.R.attr.state_pressed}, {android.R.attr.state_hovered},
                {android.R.attr.state_focused}, {}},
                new int[]{PodUi.TEXT, PodUi.TEXT, PodUi.TEXT, NEW_FOLDER_IDLE}));
        add.setScaleType(ImageView.ScaleType.FIT_CENTER);
        add.setPadding(dp(NEW_FOLDER_INSET_START_DP), dp(NEW_FOLDER_INSET_Y_DP),
                dp(NEW_FOLDER_INSET_END_DP), dp(NEW_FOLDER_INSET_Y_DP));
        add.setBackground(null);
        add.setClickable(true);
        add.setFocusable(true);
        add.setDefaultFocusHighlightEnabled(false);
        add.setContentDescription("New folder");
        add.setTooltipText("New folder");
        add.setOnClickListener(view -> newFolder(null));
        row.addView(add, new LinearLayout.LayoutParams(dp(36), dp(36)));
        return row;
    }

    private TextView sectionLabel(String text, boolean inPanel) {
        TextView label = PodUi.text(this, text, 13, PodUi.SECONDARY);
        label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        label.setTag("app-drawer-section:" + text);
        label.setPadding(dp(inPanel ? 4 : 8), 0, dp(8), 0);
        return label;
    }

    private LinearLayout.LayoutParams sectionParams(boolean gapAbove) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = gapAbove ? dp(14) : dp(2);
        params.bottomMargin = dp(2);
        return params;
    }

    /** Shows the full #, A-Z rail (letters with no app or folder dimmed, {@code chosen} marked),
     *  or hides it when fewer than {@link #MIN_RAIL_LETTERS} letters have apps. The letters come
     *  from every visible app, so a filter can reach apps inside folders too. The system
     *  keyboard with side keys is the only choice that displays the rail. */
    private void updateRail(Set<String> withApps, String chosen) {
        railLetters = withApps;
        railChosen = chosen;
        boolean show = withApps.size() >= MIN_RAIL_LETTERS && !keypadShown()
                && DrawerPrefs.sideKeys(searchKeyboard);
        rail.setLetters(show ? DrawerLetterRail.ALL : List.of(), withApps, show ? chosen : null);
        int visibility = show ? View.VISIBLE : View.GONE;
        if (rail.getVisibility() != visibility) rail.setVisibility(visibility);
    }

    /** Rows of equal-width cells (or list rows, in the List layout); the last row is padded
     *  so its cells keep the same width. Items are apps, folders or smart folders. */
    private void fillGrid(LinearLayout target, List<?> items, int count, boolean searching,
            DrawerFolders.Folder inside, Section section) {
        LinearLayout row = null;
        for (int index = 0; index < items.size(); index++) {
            if (index % count == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                // Rows are top-aligned; every cell is the same height, so the gap below each
                // row of names is the same whether a name used one line or two.
                row.setGravity(Gravity.TOP);
                LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
                // List rows rest on tiles, so they keep a small gap to stay separate items.
                if (index > 0) rowParams.topMargin = dp(list() ? 6 : 4);
                target.addView(row, rowParams);
            }
            Object item = items.get(index);
            View cell;
            if (item instanceof DrawerFolders.Folder folder) {
                cell = folderCell(folder, section);
            } else if (item instanceof DrawerSmartFolders.Kind kind) {
                cell = smartCell(kind, section);
            } else {
                LauncherAppPicker.App app = (LauncherAppPicker.App) item;
                cell = cell(app, searching, inside, section);
            }
            row.addView(cell, columnParams(index % count, -2));
        }
        int remainder = items.size() % count;
        for (int pad = remainder == 0 ? 0 : count - remainder; pad > 0; pad--) {
            View spacer = new View(this);
            spacer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.addView(spacer, columnParams(count - pad, 1));
        }
    }

    /** List columns keep a gap between them, so a row's options button reads as part of its
     *  own row rather than the next column's; grid cells sit side by side as before. */
    private LinearLayout.LayoutParams columnParams(int column, int height) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, height, 1f);
        if (list() && column > 0) params.setMarginStart(dp(LIST_GAP_DP));
        return params;
    }

    static final int LIST_GAP_DP = 12;

    private LinearLayout baseCell(String description, String tag) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        // A smart folder's badge reaches past its tile's corner into this padding; let it
        // draw there instead of being cut off (the padding clip as well).
        cell.setClipChildren(false);
        cell.setClipToPadding(false);
        cell.setClickable(true);
        cell.setFocusable(true);
        cell.setDefaultFocusHighlightEnabled(false);
        // The highlight sits a little inside the cell, so two side by side (a hover next
        // to a picked or focused tile, or selection boxes) keep a 6-unit gap instead of touching
        // (rows already have 4 units between them).
        cell.setBackground(new android.graphics.drawable.InsetDrawable(cellBackground(14),
                dp(CELL_INSET_X_DP), dp(CELL_INSET_Y_DP), dp(CELL_INSET_X_DP), dp(CELL_INSET_Y_DP)));
        // After the background: an inset background brings padding of its own otherwise.
        cell.setPadding(dp(6), dp(10), dp(6), dp(10));
        cell.setContentDescription(description);
        cell.setTag(tag);
        return cell;
    }

    static final int CELL_INSET_X_DP = 3, CELL_INSET_Y_DP = 1;

    /** Every name in a grid reserves the same lines (two, or one), so cells match in height;
     *  longer names end in "...". Hidden hides app and folder names alike; a folder's window
     *  still shows its name as its title. */
    private TextView nameView(CharSequence text, boolean folder) {
        TextView name = PodUi.readingText(this, "", LABEL_SP, PodUi.TEXT);
        name.setText(text);
        name.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        int lines = labels == DrawerPrefs.LABELS_TWO ? 2 : 1;
        name.setLines(lines);
        name.setMaxLines(lines);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (labels == DrawerPrefs.LABELS_NONE) name.setVisibility(View.GONE);
        return name;
    }

    /** A grid name shrinks to fit its longest word down to this much of its size. */
    static final float MIN_NAME_SCALE = .85f;

    /**
     * A grid name never breaks inside a word ("Magnetomet / er"). When its longest word is
     * wider than the label, this label alone gets just enough smaller for the word to fit, down
     * to {@link #MIN_NAME_SCALE}; past that the name stays on its first line, the word whole up
     * to an ending "…", and the cell keeps its usual height. Names with several words still
     * wrap at spaces.
     */
    private void keepWordsWhole(TextView name, String plain) {
        if (plain == null || name.getVisibility() == View.GONE) return;
        name.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View view, int left, int top, int right,
                    int bottom, int oldLeft, int oldTop, int oldRight, int oldBottom) {
                int width = right - left - view.getPaddingLeft() - view.getPaddingRight();
                if (width <= 0) return;
                view.removeOnLayoutChangeListener(this);
                float widest = 0;
                for (String word : plain.trim().split("\\s+"))
                    widest = Math.max(widest, name.getPaint().measureText(word));
                // A little room for the bold letters of a search match and rounding.
                float room = width * .96f;
                if (widest <= room) return;
                float scale = room / widest, base = name.getTextSize();
                if (scale >= MIN_NAME_SCALE) {
                    // Smaller text would also shorten the lines it reserves; keep the label (and
                    // so the cell and its highlight) as tall as its neighbours.
                    int height = bottom - top;
                    view.post(() -> {
                        name.setMinimumHeight(height);
                        name.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, base * scale);
                    });
                } else {
                    // Too long even smaller: keep it whole on one line ("…"); the minimum lines
                    // set earlier keep the cell as tall as the others.
                    view.post(() -> name.setMaxLines(1));
                }
            }
        });
    }

    private static LinearLayout.LayoutParams nameParams(int topMargin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = topMargin;
        return params;
    }

    /** {@code inside} is the open folder when this cell is in the folder panel. */
    private View cell(LauncherAppPicker.App app, boolean searching, DrawerFolders.Folder inside,
            Section section) {
        String pkg = app.packageName();
        String label = nameOf(app);
        String tag = switch (section) {
            case FAVORITES -> "app-drawer-favorite:" + pkg;
            case RECENT -> "app-drawer-recent:" + pkg;
            default -> "app-drawer-cell:" + pkg;
        };
        boolean listed = list();
        LinearLayout cell = listed ? baseRow(label, tag) : baseCell(label, tag);
        if (listed && section == Section.FOLDER) cell.setBackground(cellBackground(12));
        ImageView icon = new ImageView(this);
        icons.bind(icon, pkg);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int size = listed ? listIconDp() : iconDp();
        boolean picking = selecting && section == Section.ALL;
        boolean on = picking && selected.contains(pkg);
        // Search results include apps in folders; they say which folder.
        DrawerFolders.Folder holder = searching && inside == null
                ? DrawerFolders.folderOf(folders, pkg) : null;
        if (picking && !listed) {
            // Selection mode: a round mark at the icon's top corner, filled when picked.
            FrameLayout iconHolder = new FrameLayout(this);
            iconHolder.addView(icon, new FrameLayout.LayoutParams(dp(size), dp(size), Gravity.CENTER));
            iconHolder.addView(selectionMark(on),
                    new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP | Gravity.END));
            cell.addView(iconHolder, new LinearLayout.LayoutParams(dp(size + 12), dp(size)));
        } else {
            cell.addView(icon, new LinearLayout.LayoutParams(dp(size), dp(size)));
        }
        // Second line: which folder (search, Apps tab), when it was opened (Recent) or when it
        // was installed (the Recently installed smart folder).
        String detail = holder != null ? "in " + holder.name() : timeDetail(pkg, section, !listed);
        CharSequence shownName = bolded(label);
        if (listed) {
            cell.addView(rowText(shownName, detail), rowTextParams());
            if (showSize) {
                LinearLayout.LayoutParams sizeParams = new LinearLayout.LayoutParams(-2, -2);
                sizeParams.setMarginEnd(dp(4));
                cell.addView(sizeLabel(pkg), sizeParams);
            }
            // In a list the selection mark sits at the row's end; otherwise the options button.
            if (picking) cell.addView(selectionMark(on), new LinearLayout.LayoutParams(dp(22), dp(22)));
            else addMore(cell, label, "app-drawer-more:" + pkg, anchor -> showAppMenu(app, anchor, section));
        } else {
            TextView name = nameView(shownName, false);
            if (detail != null && labels == DrawerPrefs.LABELS_TWO) secondLine(name, shownName, detail);
            else keepWordsWhole(name, label);
            cell.addView(name, nameParams(dp(6)));
        }
        if (picking) {
            cell.setActivated(on);
            cell.setContentDescription(label + (on ? ", selected" : ", not selected"));
        } else if (detail != null) {
            cell.setContentDescription(label + ", " + detail);
        }
        if (picking) {
            cell.setOnClickListener(view -> toggleSelected(pkg));
            menuOn(cell, () -> toggleSelected(pkg));
        } else {
            // Grid tiles show a ⋮ in their corner while hovered; clicking it opens the
            // menu, clicking anywhere else opens the app.
            if (listed) cell.setOnClickListener(view -> open(pkg));
            else GridHoverDots.attach(cell, () -> open(pkg), () -> showAppMenu(app, cell, section));
            menuOn(cell, () -> showAppMenu(app, cell, section));
        }
        return cell;
    }

    private View folderCell(DrawerFolders.Folder folder, Section section) {
        List<LauncherAppPicker.App> inside = appsIn(folder);
        String count = inside.size() + (inside.size() == 1 ? " app" : " apps");
        // In Favorites a folder has its own tag, as it can show in Folders too.
        String tag = (section == Section.FAVORITES ? "app-drawer-favorite:" : "app-drawer-folder:") + folder.id();
        LinearLayout cell = folderBase(folder.name() + ", folder, " + count, tag,
                folderTile(inside, list() ? listIconDp() : iconDp()), folder.name(), "Folder · " + count,
                anchor -> showFolderMenu(folder.id(), anchor, section));
        if (list()) cell.setOnClickListener(view -> openFolder(folder.id()));
        else GridHoverDots.attach(cell, () -> openFolder(folder.id()), () -> showFolderMenu(folder.id(), cell, section));
        menuOn(cell, () -> showFolderMenu(folder.id(), cell, section));
        return cell;
    }

    /** A smart folder: a folder tile with a sparkle badge; it fills itself (see
     *  {@link DrawerSmartFolders}) and never moves apps out of the list. */
    private View smartCell(DrawerSmartFolders.Kind kind, Section section) {
        List<LauncherAppPicker.App> inside = new ArrayList<>();
        for (String pkg : smart.getOrDefault(kind, List.of())) {
            LauncherAppPicker.App app = byPackage.get(pkg);
            if (app != null) inside.add(app);
        }
        String count = inside.size() + (inside.size() == 1 ? " app" : " apps");
        String tag = section == Section.FAVORITES ? "app-drawer-favorite:" + kind.folderId()
                : "app-drawer-smart:" + kind.id;
        LinearLayout cell = folderBase(kind.title + ", smart folder, " + count,
                tag, smartTile(inside, list() ? listIconDp() : iconDp()),
                kind.title, "Smart folder · " + count, anchor -> showSmartMenu(kind, anchor, section));
        if (list()) cell.setOnClickListener(view -> openFolder(kind.folderId()));
        else GridHoverDots.attach(cell, () -> openFolder(kind.folderId()), () -> showSmartMenu(kind, cell, section));
        menuOn(cell, () -> showSmartMenu(kind, cell, section));
        return cell;
    }

    /** A folder's cell (grid) or row (list, with its options button) around {@code tile}. */
    private LinearLayout folderBase(String description, String tag, View tile, String name, String detail,
            java.util.function.Consumer<View> showMenu) {
        if (list()) {
            LinearLayout row = baseRow(description, tag);
            int size = listIconDp();
            row.addView(tile, new LinearLayout.LayoutParams(dp(size), dp(size)));
            row.addView(rowText(bolded(name), detail), rowTextParams());
            addMore(row, name, tag.replace("app-drawer-", "app-drawer-more-"), showMenu);
            return row;
        }
        LinearLayout cell = baseCell(description, tag);
        int size = iconDp();
        cell.addView(tile, new LinearLayout.LayoutParams(dp(size), dp(size)));
        TextView label = nameView(bolded(name), true);
        keepWordsWhole(label, name);
        cell.addView(label, nameParams(dp(6)));
        return cell;
    }

    /** A list row's options button (three dots) at its right end: gray at rest, cyan while
     *  the cursor is on it (no circle behind it, 718). It opens the same menu as a
     *  right-click or press and hold on the row. */
    private void addMore(LinearLayout row, String name, String tag, java.util.function.Consumer<View> showMenu) {
        // The cursor on the ⋮ leaves the row (Android moves hover to the button), so the ⋮
        // keeps the row highlighted itself.
        ImageView more = new ImageView(this) {
            @Override public void onHoverChanged(boolean hovered) {
                super.onHoverChanged(hovered);
                if (row instanceof ListRow listRow) listRow.setOptionsHovered(hovered);
            }
        };
        more.setImageResource(R.drawable.ic_more_vert);
        more.setImageTintList(iconHoverTint());
        more.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        more.setPadding(dp(10), dp(10), dp(10), dp(10));
        more.setBackground(null);
        more.setClickable(true);
        more.setFocusable(true);
        more.setDefaultFocusHighlightEnabled(false);
        more.setContentDescription("Options for " + name);
        more.setTooltipText("Options");
        more.setTag(tag);
        more.setOnClickListener(view -> showMenu.accept(more));
        row.addView(more, new LinearLayout.LayoutParams(dp(MORE_DP), dp(MORE_DP)));
        row.setPadding(row.getPaddingLeft(), row.getPaddingTop(), dp(6), row.getPaddingBottom());
    }

    static final int MORE_DP = 40;

    /** A list row that also shows its hover look while the cursor is on its ⋮ button. */
    static final class ListRow extends LinearLayout {
        private boolean optionsHovered;

        ListRow(android.content.Context context) { super(context); }

        void setOptionsHovered(boolean hovered) {
            if (optionsHovered == hovered) return;
            optionsHovered = hovered;
            refreshDrawableState();
        }

        /** Whether the row shows hover: the cursor is on it or on its ⋮. */
        boolean showsHover() { return isHovered() || optionsHovered; }

        @Override protected int[] onCreateDrawableState(int extraSpace) {
            if (!optionsHovered) return super.onCreateDrawableState(extraSpace);
            int[] state = super.onCreateDrawableState(extraSpace + 1);
            return mergeDrawableStates(state, new int[]{android.R.attr.state_hovered});
        }
    }

    /** "Opened 2 h ago" in Recent, "Installed Oct 30" in the Recently installed folder, else
     *  null. Grid cells get the short form ("2 h ago"). */
    private String timeDetail(String pkg, Section section, boolean shortForm) {
        long now = System.currentTimeMillis();
        if (section == Section.RECENT) {
            Long opened = recent.get(pkg);
            return opened == null ? null
                    : DrawerTimes.opened(now, opened, java.time.ZoneId.systemDefault(), dateFormat(), shortForm);
        }
        if (section == Section.FOLDER && DrawerSmartFolders.Kind.RECENT.folderId().equals(openFolderId)) {
            long installed = installTime(pkg);
            return installed <= 0 ? null
                    : DrawerTimes.installed(now, installed, java.time.ZoneId.systemDefault(), dateFormat(), shortForm);
        }
        return null;
    }

    private java.time.format.DateTimeFormatter dateFormatter;

    /** Month and day in the Pod's own order and language, e.g. "Oct 30". */
    private java.time.format.DateTimeFormatter dateFormat() {
        if (dateFormatter == null) {
            java.util.Locale locale = java.util.Locale.getDefault();
            dateFormatter = java.time.format.DateTimeFormatter.ofPattern(
                    android.text.format.DateFormat.getBestDateTimePattern(locale, "MMMd"), locale);
        }
        return dateFormatter;
    }

    /** {@link #folderTile} with a sparkle badge centred on its rounded top-right corner. */
    private View smartTile(List<LauncherAppPicker.App> inside, int sizeDp) {
        FrameLayout holder = new FrameLayout(this);
        holder.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        holder.setClipChildren(false);
        holder.addView(folderTile(inside, sizeDp), new FrameLayout.LayoutParams(-1, -1));
        int badgeDp = badgeDp(sizeDp);
        ImageView badge = smartBadge(badgeDp);
        badge.setTag("app-drawer-smart-badge");
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(dp(badgeDp), dp(badgeDp),
                Gravity.TOP | Gravity.END);
        // Like a notification badge: centred on the tile's rounded top-right corner, so about
        // half of it reaches past the tile (the cell and row padding leave room). Its centre
        // sits on the border where the corner curves (the corner radius is a quarter of the
        // tile), or a little further out when that is needed to keep BADGE_GAP_DP clear of the
        // round mini icon in the tile's top-right slot.
        float onBorder = sizeDp / 4f * (1 - (float) Math.sqrt(.5));
        float mini = sizeDp * (1 - 2 * FOLDER_PAD - FOLDER_GAP) / 2f;
        float miniCentre = sizeDp * FOLDER_PAD + mini / 2f;
        float clear = miniCentre - (badgeDp / 2f + mini / 2f + BADGE_GAP_DP) / (float) Math.sqrt(2);
        int past = dp(badgeDp) / 2 - dp(Math.max(0f, Math.min(onBorder, clear)));
        params.setMargins(0, -past, -past, 0);
        holder.addView(badge, params);
        return holder;
    }

    /** The sparkle badge, {@code badgeDp} across: cyan sparkle in a dark cyan-edged circle. */
    private ImageView smartBadge(int badgeDp) {
        ImageView badge = new ImageView(this);
        badge.setImageResource(R.drawable.ic_smart_folder);
        badge.setColorFilter(PodUi.CYAN);
        badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int pad = Math.max(2, badgeDp / 6);
        badge.setPadding(dp(pad), dp(pad), dp(pad), dp(pad));
        badge.setBackground(PodUi.roundRect(Color.rgb(24, 34, 52), PodUi.CYAN, badgeDp / 2f, this, 1));
        return badge;
    }

    /** The smart-folder badge's size for a folder tile {@code sizeDp} wide. */
    static int badgeDp(int sizeDp) { return Math.max(12, Math.round(sizeDp * .26f)); }

    /** Gap planned between the badge and the tile's top-right mini icon; the mini icons'
     *  pixel rounding can take up to about 2 units of it, leaving a visible gap. */
    static final float BADGE_GAP_DP = 4;

    private int listIconDp() { return DrawerPrefs.LIST_ICON_DP[iconSize]; }

    /** A list row: icon at the start, then the name (and an optional second line). Same
     *  tags, clicks and menus as a grid cell. */
    private LinearLayout baseRow(String description, String tag) {
        LinearLayout row = new ListRow(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(DrawerPrefs.LIST_ROW_PAD_DP), dp(12), dp(DrawerPrefs.LIST_ROW_PAD_DP));
        row.setMinimumHeight(dp(DrawerPrefs.listRowMinDp(listIconDp())));
        row.setClickable(true);
        row.setFocusable(true);
        row.setDefaultFocusHighlightEnabled(false);
        row.setBackground(listRowBackground());
        row.setContentDescription(description);
        row.setTag(tag);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        return row;
    }

    /** A list row's text: the name on one line, then {@code detail} (if any) quieter below. */
    private View rowText(CharSequence name, String detail) {
        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        TextView title = PodUi.readingText(this, "", 15f, PodUi.TEXT);
        title.setText(name);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTag("app-drawer-row-name");
        title.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        text.addView(title, new LinearLayout.LayoutParams(-1, -2));
        if (detail != null) {
            TextView second = PodUi.readingText(this, "", 12.5f, PodUi.SECONDARY);
            second.setText(detail);
            second.setSingleLine(true);
            second.setEllipsize(TextUtils.TruncateAt.END);
            second.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            text.addView(second, new LinearLayout.LayoutParams(-1, -2));
        }
        return text;
    }

    private LinearLayout.LayoutParams rowTextParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1f);
        params.setMarginStart(dp(12));
        params.setMarginEnd(dp(4));
        return params;
    }

    /** Selection mode's round mark: filled with a tick when picked. */
    private TextView selectionMark(boolean on) {
        TextView mark = PodUi.text(this, on ? "✓" : "", 13, Color.WHITE);
        mark.setGravity(Gravity.CENTER);
        mark.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        mark.setIncludeFontPadding(false);
        mark.setBackground(on ? PodUi.roundRect(PodUi.BLUE, Color.WHITE, 11, this, 2)
                : PodUi.roundRect(Color.argb(150, 0, 0, 0), PodUi.SECONDARY, 11, this, 2));
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        mark.setTag("app-drawer-mark");
        return mark;
    }

    /** Right-click (context click) and press-and-hold both open the menu. */
    private static void menuOn(View cell, Runnable show) {
        cell.setOnLongClickListener(view -> { show.run(); return true; });
        cell.setOnContextClickListener(view -> { show.run(); return true; });
    }

    /** First line: the app name (ellipsized to one line); second line: {@code detail}, quieter
     *  ("in Folder", "2 h ago"). The two lines fit the two a grid name reserves anyway. */
    private void secondLine(TextView name, CharSequence label, String detail) {
        name.setText(hinted(label, detail));
        name.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View view, int left, int top, int right,
                    int bottom, int oldLeft, int oldTop, int oldRight, int oldBottom) {
                int width = right - left - view.getPaddingLeft() - view.getPaddingRight();
                if (width <= 0) return;
                view.removeOnLayoutChangeListener(this);
                CharSequence fitted = TextUtils.ellipsize(label, name.getPaint(), width,
                        TextUtils.TruncateAt.END);
                view.post(() -> name.setText(hinted(fitted, detail)));
            }
        });
    }

    private static CharSequence hinted(CharSequence label, String detail) {
        SpannableStringBuilder text = new SpannableStringBuilder(label).append('\n');
        int start = text.length();
        text.append(detail);
        text.setSpan(new ForegroundColorSpan(PodUi.SECONDARY), start, text.length(), 0);
        text.setSpan(new RelativeSizeSpan(.9f), start, text.length(), 0);
        return text;
    }

    /** The folder's installed, visible apps, A-Z by drawer name. */
    private List<LauncherAppPicker.App> appsIn(DrawerFolders.Folder folder) {
        List<LauncherAppPicker.App> inside = new ArrayList<>();
        for (LauncherAppPicker.App app : apps)
            if (visible(app) && folder.packages().contains(app.packageName())) inside.add(app);
        // A folder lists its apps in the drawer's Sort by order.
        return ordered(inside);
    }

    /** Rounded tile with the first four apps' icons in a 2x2 grid. */
    /** A folder tile's inner padding and the gap between its four mini icons, as fractions of
     *  the tile's size. */
    static final float FOLDER_PAD = .14f, FOLDER_GAP = .08f;

    private View folderTile(List<LauncherAppPicker.App> inside, int sizeDp) {
        FrameLayout tile = new FrameLayout(this);
        tile.setBackground(PodUi.roundRect(Color.rgb(44, 48, 56), PodUi.BORDER, sizeDp / 4f, this, 1));
        tile.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        float pad = sizeDp * FOLDER_PAD, gap = sizeDp * FOLDER_GAP, size = (sizeDp - 2 * pad - gap) / 2f;
        LinearLayout previews = new LinearLayout(this);
        previews.setOrientation(LinearLayout.VERTICAL);
        for (int r = 0; r < 2; r++) {
            LinearLayout row = new LinearLayout(this);
            for (int c = 0; c < 2; c++) {
                ImageView icon = new ImageView(this);
                int index = r * 2 + c;
                if (index < inside.size()) icons.bind(icon, inside.get(index).packageName());
                LinearLayout.LayoutParams params =
                        new LinearLayout.LayoutParams(dp(size), dp(size));
                if (c == 1) params.setMarginStart(dp(gap));
                row.addView(icon, params);
            }
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-2, -2);
            if (r == 1) rowParams.topMargin = dp(gap);
            previews.addView(row, rowParams);
        }
        tile.addView(previews, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        return tile;
    }

    // ---- Folder panel -------------------------------------------------------------------

    private void openFolder(String id) {
        DrawerSmartFolders.Kind smartKind = DrawerSmartFolders.Kind.byFolderId(id);
        if (DrawerFolders.find(folders, id) == null && smartKind == null) return;
        closeMenu();
        closeFolder();
        View content = findViewById(android.R.id.content);
        if (!(content instanceof FrameLayout host)) return;
        openFolderId = id;
        folderPanel = new FrameLayout(this) {
            @Override public boolean dispatchKeyEvent(KeyEvent event) {
                int code = event.getKeyCode();
                if (code == KeyEvent.KEYCODE_ESCAPE || code == KeyEvent.KEYCODE_BACK) {
                    if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0)
                        closeFolder();
                    return true;
                }
                return super.dispatchKeyEvent(event);
            }
        };
        folderPanel.setTag(FOLDER_PANEL_TAG);
        // A stronger scrim keeps the faint glass and its secondary text legible over light wallpaper.
        folderPanel.setBackgroundColor(Color.argb(214, 0, 0, 0));
        folderPanel.setClickable(true);
        folderPanel.setFocusable(true);
        folderPanel.setDefaultFocusHighlightEnabled(false);
        // A click on the dimmed area outside the card closes the folder.
        folderPanel.setOnClickListener(view -> closeFolder());

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setTag("app-drawer-folder-card");
        card.setBackground(GlassSurface.panel(this, 18));
        card.setClipToOutline(true);
        card.setElevation(dp(10));
        card.setPadding(0, 0, 0, dp(14));
        card.setClickable(true);
        LinearLayout header = new LinearLayout(this);
        header.setTag("app-drawer-folder-strip");
        header.setBackgroundColor(AllSettingsActivity.STRIP_FILL);
        header.setPadding(dp(18), dp(6), dp(10), dp(6));
        header.setGravity(Gravity.CENTER_VERTICAL);
        // Decorative: the title names the folder, so the icon takes no focus or reading turn.
        int identitySize = smartKind != null ? LEGEND_BADGE_DP : 18;
        ImageView identity;
        if (smartKind != null) {
            identity = smartBadge(identitySize);
        } else {
            identity = new ImageView(this);
            identity.setImageResource(R.drawable.ic_folder_outline);
            identity.setImageTintList(android.content.res.ColorStateList.valueOf(PodUi.SECONDARY));
            identity.setScaleType(ImageView.ScaleType.FIT_CENTER);
        }
        identity.setTag("app-drawer-folder-identity");
        identity.setFocusable(false);
        identity.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams identityParams = new LinearLayout.LayoutParams(dp(identitySize), dp(identitySize));
        identityParams.setMarginEnd(dp(8));
        header.addView(identity, identityParams);
        panelTitle = PodUi.readingText(this, "", 18, PodUi.TEXT);
        panelTitle.setTag("app-drawer-folder-title");
        panelTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        panelTitle.setSingleLine(true);
        panelTitle.setEllipsize(TextUtils.TruncateAt.END);
        // The muted count follows the title directly; it is read right after it, as "2 apps".
        panelCount = PodUi.text(this, "", 14, PodUi.TEXT);
        panelCount.setTag("app-drawer-folder-count");
        panelCount.setSingleLine(true);
        LinearLayout identityRow = new LinearLayout(this);
        identityRow.setGravity(Gravity.CENTER_VERTICAL);
        // Wrap the pair at its natural width. Only the title gives up space if the pair is too wide.
        identityRow.addView(panelTitle, new LinearLayout.LayoutParams(-2, -2, 1f));
        LinearLayout.LayoutParams countParams = new LinearLayout.LayoutParams(-2, -2);
        countParams.setMarginStart(dp(8));
        identityRow.addView(panelCount, countParams);
        FrameLayout titleArea = new FrameLayout(this);
        titleArea.addView(identityRow, new FrameLayout.LayoutParams(-2, -2, Gravity.START));
        header.addView(titleArea, new LinearLayout.LayoutParams(0, -2, 1f));
        // The folder's options: gray dots, cyan on hover over a faint light-grey circle (the strip's hover look).
        ImageView more = new ImageView(this);
        more.setImageResource(R.drawable.ic_more_vert);
        more.setImageTintList(iconHoverTint());
        more.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        more.setBackground(PodUi.stripIconHover(this, 4));  // before the padding, which an inset drawable would replace
        more.setPadding(dp(10), dp(10), dp(10), dp(10));
        more.setClickable(true);
        more.setFocusable(true);
        more.setDefaultFocusHighlightEnabled(false);
        more.setContentDescription("Folder options");
        more.setTooltipText("Folder options");
        more.setTag("app-drawer-folder-more");
        more.setOnClickListener(view -> showPanelMenu(more));
        header.addView(more, new LinearLayout.LayoutParams(dp(44), dp(44)));
        TextView close = panelAction("×", PodUi.SECONDARY, "app-drawer-folder-close", this::closeFolder);
        close.setBackground(PodUi.stripIconHover(this, 4));
        close.setPadding(0, 0, 0, 0);
        close.setTextColor(iconHoverTint());
        close.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, dp(26));
        close.setContentDescription("Close folder");
        close.setTooltipText("Close folder");
        LinearLayout.LayoutParams closeParams = new LinearLayout.LayoutParams(dp(44), dp(44));
        closeParams.setMarginStart(dp(6));
        header.addView(close, closeParams);
        card.addView(header, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout folderBody = new LinearLayout(this);
        folderBody.setOrientation(LinearLayout.VERTICAL);
        folderBody.setPadding(dp(18), 0, dp(10), 0);
        card.addView(folderBody, new LinearLayout.LayoutParams(-1, -2));
        if (smartKind != null) {
            String description = smartKind.description + ".";
            if (smartKind != DrawerSmartFolders.Kind.RECENT) {
                description += " Fills automatically.\nAdd more in ⋮ → Choose apps.";
            }
            panelSmartNote = PodUi.readingText(this, description, 13f, PodUi.SECONDARY);
            panelSmartNote.setTag("app-drawer-smart-note");
            panelSmartNote.setPadding(0, dp(6), dp(8), 0);
            folderBody.addView(panelSmartNote, new LinearLayout.LayoutParams(-1, -2));
        }

        if (panelSmartNote != null) {
            View divider = new View(this);
            divider.setTag("app-drawer-folder-divider");
            divider.setBackgroundColor(AllSettingsActivity.LINE);
            divider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1)));
            dividerParams.topMargin = dp(FOLDER_DIVIDER_GAP_DP);
            dividerParams.bottomMargin = dp(FOLDER_DIVIDER_GAP_DP);
            folderBody.addView(divider, dividerParams);
            panelDescriptionDivider = divider;
        }

        panelScroll = new ToolkitScrollView(this);
        panelScroll.setTag("app-drawer-folder-apps");
        panelScroll.setAdaptiveRailGutter(true);
        panelScroll.setPalette(PodUi.SURFACE_RAISED, PodUi.BORDER, PodUi.BLUE);
        panelScroll.setHorizontalScrollBarEnabled(false);
        panelGrid = new LinearLayout(this);
        panelGrid.setOrientation(LinearLayout.VERTICAL);
        panelScroll.addView(panelGrid, new FrameLayout.LayoutParams(-1, -2));
        folderBody.addView(panelScroll, new LinearLayout.LayoutParams(-1, -2));

        panelCard = card;
        panelWidth = folderPanelWidth(host.getWidth(), folderItemCount());
        folderPanel.addView(card, new FrameLayout.LayoutParams(panelWidth, -2, Gravity.CENTER));
        host.addView(folderPanel, new FrameLayout.LayoutParams(-1, -1));
        folderPanel.requestFocus();
        renderPanel();
    }

    private TextView panelAction(String label, int color, String tag, Runnable action) {
        TextView view = PodUi.text(this, label, 14, color);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setTag(tag);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(12), 0, dp(12), 0);
        view.setClickable(true);
        view.setFocusable(true);
        view.setDefaultFocusHighlightEnabled(false);
        view.setBackground(cellBackground(12));
        view.setOnClickListener(clicked -> action.run());
        return view;
    }

    private void renderPanel() {
        if (folderPanel == null) return;
        boolean showNote = panelSmartNote != null && DrawerPrefs.smartDescriptions(this);
        if (panelSmartNote != null) panelSmartNote.setVisibility(showNote ? View.VISIBLE : View.GONE);
        if (panelDescriptionDivider != null) {
            panelDescriptionDivider.setVisibility(showNote ? View.VISIBLE : View.GONE);
        }
        LinearLayout.LayoutParams scrollParams = (LinearLayout.LayoutParams) panelScroll.getLayoutParams();
        int scrollTopMargin = showNote ? 0 : dp(FOLDER_DIVIDER_GAP_DP);
        if (scrollParams.topMargin != scrollTopMargin) {
            scrollParams.topMargin = scrollTopMargin;
            panelScroll.setLayoutParams(scrollParams);
        }
        int reserved = dp(72) + (showNote ? dp(FOLDER_NOTE_RESERVE_DP)
                + 2 * dp(FOLDER_DIVIDER_GAP_DP) + Math.max(1, dp(1)) : scrollTopMargin);
        View host = findViewById(android.R.id.content);
        panelScroll.setMaximumHeight(Math.max(dp(160), (int) (host.getHeight() * .8f) - reserved));
        DrawerSmartFolders.Kind smartKind = DrawerSmartFolders.Kind.byFolderId(openFolderId);
        DrawerFolders.Folder folder = DrawerFolders.find(folders, openFolderId);
        if (folder == null && smartKind == null) { closeFolder(); return; }
        panelGrid.removeAllViews();
        List<LauncherAppPicker.App> inside = folder != null ? appsIn(folder) : appsIn(smartKind);
        // Title and count come from the same membership the grid below is filled from.
        panelTitle.setText(folder != null ? folder.name() : smartKind.title);
        String countLabel = appCount(inside.size());
        panelCount.setText(getString(R.string.folder_count_inline, countLabel));
        panelCount.setContentDescription(countLabel);
        resizePanel(inside.size());
        if (inside.isEmpty()) {
            TextView empty = PodUi.readingText(this, folder != null
                    ? "This folder is empty. Right-click an app, or press and hold it, then "
                    + "choose Move to folder."
                    : "No apps are in this smart folder now.", 14f, PodUi.SECONDARY);
            empty.setPadding(dp(4), dp(18), dp(4), dp(18));
            panelGrid.addView(empty, new LinearLayout.LayoutParams(-1, -2));
            return;
        }
        int columns = columnsFor(panelContentWidth());
        if (!list() && inside.size() < columns) {
            // A compact panel with fewer apps than columns: one row of the usual cell width,
            // centred, instead of leaving the empty columns on the right (no spacer cells).
            LinearLayout centred = new LinearLayout(this);
            centred.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams compactRow = new LinearLayout.LayoutParams(
                    panelContentWidth() * inside.size() / columns, -2);
            compactRow.gravity = Gravity.CENTER_HORIZONTAL;
            panelGrid.addView(centred, compactRow);
            fillGrid(centred, inside, inside.size(), false, folder, Section.FOLDER);
            return;
        }
        fillGrid(panelGrid, inside, columns, false, folder, Section.FOLDER);
    }

    static final int FOLDER_MIN_DP = 360, FOLDER_MAX_DP = 960, FOLDER_LIST_ROWS = 6;
    static final int FOLDER_DIVIDER_GAP_DP = 8, FOLDER_NOTE_RESERVE_DP = 62;

    /** The open folder's app count (for its first width, before its grid is filled). */
    private int folderItemCount() {
        DrawerFolders.Folder folder = DrawerFolders.find(folders, openFolderId);
        if (folder != null) return appsIn(folder).size();
        DrawerSmartFolders.Kind kind = DrawerSmartFolders.Kind.byFolderId(openFolderId);
        return kind != null ? appsIn(kind).size() : 0;
    }

    /** The card's side padding plus the scroll rail's room: what the grid can't use. */
    private int panelChrome() { return dp(28) + dp(ScrollRailMetrics.GUTTER); }

    private int panelContentWidth() { return panelWidth - panelChrome(); }

    /**
     * The folder window is as wide as its apps need: a few apps get a compact window, more apps
     * widen it (one grid row up to about eight across, or a list column per six rows) until it
     * reaches {@link #FOLDER_MAX_DP} or the window's edge; past that it scrolls. Cells keep the
     * drawer's Icon size, App/folder names and View choices.
     */
    private int folderPanelWidth(int hostWidth, int items) {
        int max = Math.max(0, Math.min(hostWidth - 2 * dp(16), dp(FOLDER_MAX_DP)));
        int fit = max - panelChrome();
        int need;
        if (list()) {
            int column = dp(DrawerPrefs.LIST_COLUMN_MIN_DP), gap = dp(LIST_GAP_DP);
            int fits = Math.max(1, (fit + gap) / (column + gap));
            int columns = Math.max(1, Math.min(fits, (items + FOLDER_LIST_ROWS - 1) / FOLDER_LIST_ROWS));
            need = columns * column + (columns - 1) * gap;
        } else {
            int cell = dp(cellMinDp());
            int columns = Math.min(columnsFor(fit, cell), Math.max(3, items));
            need = columns * cell;
        }
        return Math.min(max, Math.max(dp(FOLDER_MIN_DP), need + panelChrome()));
    }

    /** Re-sizes the open folder window when its apps (or the drawer's choices) change. */
    private void resizePanel(int items) {
        if (panelCard == null || !(panelCard.getLayoutParams() instanceof FrameLayout.LayoutParams params))
            return;
        View host = findViewById(android.R.id.content);
        if (host == null || host.getWidth() <= 0) return;
        int width = folderPanelWidth(host.getWidth(), items);
        if (width == panelWidth && params.width == width) return;
        panelWidth = width;
        params.width = width;
        panelCard.setLayoutParams(params);
    }

    private void closeFolder() {
        if (folderPanel == null) return;
        ViewGroup parent = (ViewGroup) folderPanel.getParent();
        if (parent != null) parent.removeView(folderPanel);
        folderPanel = null;
        panelTitle = null;
        panelCount = null;
        panelSmartNote = null;
        panelDescriptionDivider = null;
        panelScroll = null;
        panelGrid = null;
        panelCard = null;
        if (menu != null && menu.isOpen() && panelMenuOpen) closeMenu();
        panelMenuOpen = false;
        openFolderId = null;
    }

    // ---- Menus --------------------------------------------------------------------------

    private void closeMenu() {
        if (menu != null) menu.close();
        menu = null;
    }

    private void showAppMenu(LauncherAppPicker.App app, View anchor, Section section) {
        closeMenu();
        ImageView icon = new ImageView(this);
        icons.bind(icon, app.packageName());
        menu = DrawerMenu.show(this, anchor, icon, nameOf(app), app.packageName(), appRows(app, section), null);
    }

    private List<DrawerMenu.Row> appRows(LauncherAppPicker.App app, Section section) {
        String pkg = app.packageName();
        if (hiddenApps.contains(pkg)) {
            // A hidden app (in the Hidden tab): bring it back, or the system actions.
            List<DrawerMenu.Row> rows = new ArrayList<>();
            rows.add(DrawerMenu.Row.of("Unhide app", () -> unhide(pkg)));
            rows.add(DrawerMenu.Row.divider());
            rows.add(DrawerMenu.Row.of("App info", () -> openAppInfo(pkg)));
            if (canUninstall(pkg)) rows.add(DrawerMenu.Row.danger("Uninstall app", () -> uninstall(pkg)));
            return rows;
        }
        DrawerFolders.Folder holder = DrawerFolders.folderOf(folders, pkg);
        List<DrawerMenu.Row> rows = new ArrayList<>();
        rows.add(DrawerMenu.Row.of("App info", () -> openAppInfo(pkg)));
        // The store page, for apps the Play Store installed (and only while it's there).
        if (fromPlayStore(pkg)) rows.add(DrawerMenu.Row.of("View in Play Store", () -> openPlayStore(pkg)));
        // Only while the app has a window open (the helper's list, refreshed as the drawer
        // comes to the front); closes it the way Window Controls' Close does.
        int windows = java.util.Collections.frequency(openWindows, pkg);
        if (windows > 0) rows.add(DrawerMenu.Row.of(windows == 1 ? "Close window" : "Close " + windows + " windows",
                () -> closeWindows(app)));
        // Groups: info | favorites and folders | name and settings | select and hide.
        rows.add(DrawerMenu.Row.divider());
        addFavoriteRows(rows, pkg, section);
        if (folders.size() > (holder == null ? 0 : 1))
            rows.add(DrawerMenu.Row.submenu(holder == null ? "Move to folder..." : "Move to another folder...",
                    () -> showMoveRows(app, section)));
        rows.add(DrawerMenu.Row.of("New folder with this app", () -> newFolder(pkg)));
        if (holder != null)
            rows.add(DrawerMenu.Row.of("Remove from folder",
                    () -> change(DrawerFolders.removeApp(folders, pkg))));
        rows.add(DrawerMenu.Row.divider());
        rows.add(DrawerMenu.Row.of("Rename...", () -> renameApp(app)));
        if (smartOn) {
            DrawerSmartFolders.Kind kind = smartKindOf(pkg);
            rows.add(DrawerMenu.Row.submenu("Smart folder: " + (kind == null ? "None" : kind.title) + "...",
                    () -> showSmartRows(app, section)));
        }
        rows.add(DrawerMenu.Row.submenu("App window settings...", () -> showWindowRows(app, section)));
        rows.add(DrawerMenu.Row.divider());
        rows.add(DrawerMenu.Row.of("Select app", () -> startSelecting(pkg)));
        rows.add(DrawerMenu.Row.of("Hide app", () -> hide(List.of(pkg))));
        if (canUninstall(pkg)) rows.add(DrawerMenu.Row.danger("Uninstall app", () -> uninstall(pkg)));
        return rows;
    }

    private void showMoveRows(LauncherAppPicker.App app, Section section) {
        if (menu == null) return;
        String pkg = app.packageName();
        DrawerFolders.Folder holder = DrawerFolders.folderOf(folders, pkg);
        List<DrawerMenu.Row> rows = new ArrayList<>();
        for (DrawerFolders.Folder folder : DrawerFolders.sorted(folders))
            if (holder == null || !folder.id().equals(holder.id()))
                rows.add(DrawerMenu.Row.of(folder.name(),
                        () -> change(DrawerFolders.moveApp(folders, pkg, folder.id()))));
        rows.add(backRow(() -> menu.setRows(nameOf(app), app.packageName(), appRows(app, section))));
        menu.setRows("Move " + nameOf(app) + " to", rows);
    }

    /** The app's rows on the per-app settings pages, opened searched for this app. */
    private void showWindowRows(LauncherAppPicker.App app, Section section) {
        if (menu == null) return;
        String pkg = app.packageName();
        List<DrawerMenu.Row> rows = new ArrayList<>();
        rows.add(DrawerMenu.Row.of("Window shape", () -> openAppAutomation("layout", app)));
        if (!WindowPositionRules.excluded(pkg))
            rows.add(DrawerMenu.Row.of("Window position (multi-window)",
                    () -> openAppAutomation("position", app)));
        if (!Ai3dRules.excluded(pkg))
            rows.add(DrawerMenu.Row.of("AI 3D", () -> openAppAutomation("ai3d", app)));
        rows.add(backRow(() -> menu.setRows(nameOf(app), app.packageName(), appRows(app, section))));
        menu.setRows(nameOf(app) + " settings", rows);
    }

    /** The category folder an app is in now (its override, else automatic), or null. */
    private DrawerSmartFolders.Kind smartKindOf(String pkg) {
        DrawerSmartFolders.AppInfo info = infoOf(pkg);
        return DrawerSmartFolders.kindOf(pkg, info.category(), info.gameFlag(), smartOverrides);
    }

    /** Which smart folder an app goes in: Automatic (the built-in list or Android's category,
     *  named in brackets), one category picked by hand, or none. */
    private void showSmartRows(LauncherAppPicker.App app, Section section) {
        if (menu == null) return;
        String pkg = app.packageName();
        DrawerSmartFolders.AppInfo info = infoOf(pkg);
        DrawerSmartFolders.Kind automatic = DrawerSmartFolders.automatic(pkg, info.category(), info.gameFlag());
        String override = smartOverrides.get(pkg);
        List<DrawerMenu.Row> rows = new ArrayList<>();
        rows.add(DrawerMenu.Row.choice("Automatic (" + (automatic == null ? "none" : automatic.title) + ")",
                override == null, () -> setSmartOverride(app, section, null)));
        for (DrawerSmartFolders.Kind kind : DrawerSmartFolders.categories())
            rows.add(DrawerMenu.Row.choice(kind.title, kind.id.equals(override),
                    () -> setSmartOverride(app, section, kind.id)));
        rows.add(DrawerMenu.Row.choice("Not in a smart folder", DrawerSmartFolders.NONE.equals(override),
                () -> setSmartOverride(app, section, DrawerSmartFolders.NONE)));
        rows.add(backRow(() -> menu.setRows(nameOf(app), app.packageName(), appRows(app, section))));
        menu.setRows("Smart folder for " + nameOf(app), rows);
    }

    private void setSmartOverride(LauncherAppPicker.App app, Section section, String value) {
        Map<String, String> next = DrawerSmartFolders.withOverride(smartOverrides, app.packageName(), value);
        if (next.size() > DrawerSmartFolders.MAX_OVERRIDES) return;
        smartOverrides = next;
        if (!DrawerPrefs.saveSmartOverrides(this, smartOverrides))
            showMessage("The smart folder choice could not be saved. Try again");
        renderGrid();
        renderPanel();
        if (menu != null && menu.isOpen()) showSmartRows(app, section);
    }

    private void showSmartMenu(DrawerSmartFolders.Kind kind, View anchor, Section section) {
        closeMenu();
        List<LauncherAppPicker.App> inside = new ArrayList<>();
        for (String pkg : smart.getOrDefault(kind, List.of())) {
            LauncherAppPicker.App app = byPackage.get(pkg);
            if (app != null) inside.add(app);
        }
        menu = DrawerMenu.show(this, anchor, smartTile(inside, 30), kind.title,
                smartRows(kind, section, true), null);
    }

    private void setSmartHidden(DrawerSmartFolders.Kind kind, boolean hide) {
        Set<String> next = new LinkedHashSet<>(smartHidden);
        if (hide) next.add(kind.id);
        else next.remove(kind.id);
        if (next.equals(smartHidden)) return;
        smartHidden = next;
        if (!DrawerPrefs.saveSmartHidden(this, smartHidden)) showMessage("Smart folders could not be saved. Try again");
        else if (hide) showMessage(kind.title + " hidden. Show it again from Menu, Smart folders");
        renderGrid();
        renderPanel();
    }

    /** Menu, Smart folders: on or off (a switch: the whole feature), and which ones show (a box
     *  per folder under a Select all box, each group set apart by a line, 719). */
    private void showSmartFolderRows() {
        if (menu == null) return;
        List<DrawerMenu.Row> rows = new ArrayList<>();
        rows.add(DrawerMenu.Row.option("Show smart folders", smartOn, () -> {
            smartOn = !smartOn;
            DrawerPrefs.setSmartFolders(this, smartOn);
            renderGrid();
            renderPanel();
            showSmartFolderRows();
        }));
        if (smartOn) {
            boolean showDescriptions = DrawerPrefs.smartDescriptions(this);
            rows.add(DrawerMenu.Row.option("Show folder descriptions", showDescriptions, () -> {
                if (!DrawerPrefs.setSmartDescriptions(this, !showDescriptions))
                    showMessage("Folder descriptions could not be saved. Try again");
                renderPanel();
                showSmartFolderRows();
            }));
            int shown = 0;
            for (DrawerSmartFolders.Kind kind : DrawerSmartFolders.Kind.values())
                if (!smartHidden.contains(kind.id)) shown++;
            int total = DrawerSmartFolders.Kind.values().length;
            boolean all = shown == total;
            rows.add(DrawerMenu.Row.divider());
            // Ticked = all shown; unticking hides them all. A dash (some shown) ticks them all.
            rows.add(DrawerMenu.Row.checkAll("Select all", shown, total, () -> setAllSmartShown(!all)));
            // The switch and Select all stay put while the folder list scrolls.
            rows.add(DrawerMenu.Row.scrollFrom());
            // Recently installed (by date, not a category) first, set apart; then the rest A-Z.
            List<DrawerSmartFolders.Kind> order = new ArrayList<>();
            order.add(DrawerSmartFolders.Kind.RECENT);
            order.addAll(DrawerSmartFolders.categories());
            for (DrawerSmartFolders.Kind kind : order) {
                rows.add(DrawerMenu.Row.check(kind.title, !smartHidden.contains(kind.id), () -> {
                    setSmartHidden(kind, !smartHidden.contains(kind.id));
                    showSmartFolderRows();
                }));
                if (kind == DrawerSmartFolders.Kind.RECENT) rows.add(DrawerMenu.Row.divider());
            }
        }
        rows.add(backRow(() -> menu.setRows("Menu", menuRows())));
        menu.setRows("Smart folders", rows);
    }

    /** The Select all box in Menu, Smart folders: shows or hides every smart folder. */
    private void setAllSmartShown(boolean show) {
        Set<String> next = new LinkedHashSet<>();
        if (!show) for (DrawerSmartFolders.Kind kind : DrawerSmartFolders.Kind.values()) next.add(kind.id);
        if (!next.equals(smartHidden)) {
            smartHidden = next;
            if (!DrawerPrefs.saveSmartHidden(this, smartHidden)) showMessage("Smart folders could not be saved. Try again");
            renderGrid();
            renderPanel();
        }
        showSmartFolderRows();
    }

    private static DrawerMenu.Row backRow(Runnable back) {
        return DrawerMenu.Row.back("‹ Back", back);
    }

    private void showFolderMenu(String id, View anchor, Section section) {
        DrawerFolders.Folder folder = DrawerFolders.find(folders, id);
        if (folder == null) return;
        closeMenu();
        menu = DrawerMenu.show(this, anchor, folderTile(appsIn(folder), 30), folder.name(),
                folderRows(id, section, true), null);
    }

    /** A folder's rows: Open folder (not in its own window's ⋮) | favorites | Choose
     *  apps, Rename | Delete. */
    private List<DrawerMenu.Row> folderRows(String id, Section section, boolean withOpen) {
        List<DrawerMenu.Row> rows = new ArrayList<>();
        if (withOpen) {
            rows.add(DrawerMenu.Row.of("Open folder", () -> openFolder(id)));
            rows.add(DrawerMenu.Row.divider());
        }
        addFavoriteRows(rows, id, section);
        rows.add(DrawerMenu.Row.divider());
        rows.add(DrawerMenu.Row.submenu("Choose apps...", () -> showChooseRows(id, section, withOpen)));
        rows.add(DrawerMenu.Row.of("Rename folder", () -> renameFolder(id)));
        rows.add(DrawerMenu.Row.danger("Delete folder", () -> confirmDelete(id)));
        return rows;
    }

    /** A smart folder's rows: Open folder | favorites | Choose apps (not Recently
     *  installed, which fills by date), Hide, Smart folder settings. */
    private List<DrawerMenu.Row> smartRows(DrawerSmartFolders.Kind kind, Section section, boolean withOpen) {
        List<DrawerMenu.Row> rows = new ArrayList<>();
        if (withOpen) {
            rows.add(DrawerMenu.Row.of("Open folder", () -> openFolder(kind.folderId())));
            rows.add(DrawerMenu.Row.divider());
        }
        addFavoriteRows(rows, kind.folderId(), section);
        rows.add(DrawerMenu.Row.divider());
        if (kind != DrawerSmartFolders.Kind.RECENT)
            rows.add(DrawerMenu.Row.submenu("Choose apps...", () -> showSmartChooseRows(kind, section, withOpen)));
        // From its own window, hiding the folder also closes the window.
        rows.add(DrawerMenu.Row.of("Hide this smart folder", () -> {
            setSmartHidden(kind, true);
            if (!withOpen) closeFolder();
        }));
        rows.add(DrawerMenu.Row.submenu("Smart folder settings...", this::showSmartFolderRows));
        return rows;
    }

    /** The open folder window's ⋮ menu, under the button. */
    private void showPanelMenu(View anchor) {
        if (openFolderId == null) return;
        closeMenu();
        DrawerSmartFolders.Kind kind = DrawerSmartFolders.Kind.byFolderId(openFolderId);
        if (kind != null) {
            menu = DrawerMenu.showBelow(this, anchor, smartTile(appsIn(kind), 30), kind.title,
                    smartRows(kind, Section.FOLDER, false), () -> panelMenuOpen = false);
        } else {
            DrawerFolders.Folder folder = DrawerFolders.find(folders, openFolderId);
            if (folder == null) return;
            menu = DrawerMenu.showBelow(this, anchor, folderTile(appsIn(folder), 30), folder.name(),
                    folderRows(folder.id(), Section.FOLDER, false), () -> panelMenuOpen = false);
        }
        panelMenuOpen = menu != null;
    }

    /** True while the folder window's own ⋮ menu is open (closing the window closes it). */
    private boolean panelMenuOpen;

    /** Add to / Remove from favorites, and in Favorites itself Move left / right (apps,
     *  folders and smart folders share these). */
    private void addFavoriteRows(List<DrawerMenu.Row> rows, String key, Section section) {
        if (favorites.contains(key)) {
            rows.add(DrawerMenu.Row.of("Remove from favorites",
                    () -> changeFavorites(DrawerPrefs.removeFavorite(favorites, key))));
            List<Object> shown = favoriteItems();
            int at = -1;
            for (int i = 0; i < shown.size(); i++) if (favoriteKey(shown.get(i)).equals(key)) at = i;
            if (section == Section.FAVORITES && at > 0)
                rows.add(DrawerMenu.Row.of("Move left", () -> moveFavorite(key, -1)));
            if (section == Section.FAVORITES && at >= 0 && at < shown.size() - 1)
                rows.add(DrawerMenu.Row.of("Move right", () -> moveFavorite(key, 1)));
        } else {
            rows.add(DrawerMenu.Row.of("Add to favorites", () -> addFavorites(List.of(key))));
        }
    }

    /** Every visible app A-Z with a box: ticked = in this folder. Ticking moves an app here
     *  (from another folder too, named in gray); unticking takes it out. */
    private void showChooseRows(String id, Section section, boolean fromItemMenu) {
        if (menu == null || !menu.isOpen()) return;
        DrawerFolders.Folder folder = DrawerFolders.find(folders, id);
        if (folder == null) { closeMenu(); return; }
        List<LauncherAppPicker.App> list = new ArrayList<>();
        for (LauncherAppPicker.App app : apps) if (visible(app)) list.add(app);
        list.sort(byName());
        List<DrawerMenu.Row> rows = new ArrayList<>();
        for (LauncherAppPicker.App app : list) {
            String pkg = app.packageName();
            DrawerFolders.Folder holder = DrawerFolders.folderOf(folders, pkg);
            boolean in = holder != null && holder.id().equals(id);
            String label = nameOf(app) + (holder != null && !in ? " · in " + holder.name() : "");
            rows.add(DrawerMenu.Row.check(label, in, () -> {
                List<DrawerFolders.Folder> next = in ? DrawerFolders.removeApp(folders, pkg)
                        : DrawerFolders.moveApp(folders, pkg, id);
                if (next == folders) showMessage("That app couldn't be moved. The folder may be full");
                change(next);
                showChooseRows(id, section, fromItemMenu);
            }).app(pkg));
        }
        rows.add(backRow(() -> {
            DrawerFolders.Folder now = DrawerFolders.find(folders, id);
            if (now == null) { closeMenu(); return; }
            menu.setRows(now.name(), folderRows(id, section, fromItemMenu));
        }));
        menu.setAppIcons(icons);
        menu.setRows("Apps in " + folder.name(), rows);
    }

    /** Every visible app A-Z with a box: ticked = in this smart folder. Ticking puts an app
     *  here, unticking sends it to its automatic folder (or none, when that's this one), saved
     *  as the same per-app choice as "Smart folder: ...". */
    private void showSmartChooseRows(DrawerSmartFolders.Kind kind, Section section, boolean fromItemMenu) {
        if (menu == null || !menu.isOpen()) return;
        List<LauncherAppPicker.App> list = new ArrayList<>();
        for (LauncherAppPicker.App app : apps) if (visible(app)) list.add(app);
        list.sort(byName());
        List<DrawerMenu.Row> rows = new ArrayList<>();
        for (LauncherAppPicker.App app : list) {
            String pkg = app.packageName();
            DrawerSmartFolders.Kind now = smartKindOf(pkg);
            boolean in = now == kind;
            String label = nameOf(app) + (now != null && !in ? " · in " + now.title : "");
            rows.add(DrawerMenu.Row.check(label, in, () -> {
                DrawerSmartFolders.AppInfo info = infoOf(pkg);
                DrawerSmartFolders.Kind automatic = DrawerSmartFolders.automatic(pkg, info.category(), info.gameFlag());
                String value = in ? (automatic == kind ? DrawerSmartFolders.NONE : null)
                        : (automatic == kind ? null : kind.id);
                Map<String, String> next = DrawerSmartFolders.withOverride(smartOverrides, pkg, value);
                if (next.size() > DrawerSmartFolders.MAX_OVERRIDES) {
                    showMessage("Too many smart folder choices to save another");
                    return;
                }
                smartOverrides = next;
                if (!DrawerPrefs.saveSmartOverrides(this, smartOverrides))
                    showMessage("The smart folder choice could not be saved. Try again");
                renderGrid();
                renderPanel();
                showSmartChooseRows(kind, section, fromItemMenu);
            }).app(pkg));
        }
        rows.add(backRow(() -> menu.setRows(kind.title, smartRows(kind, section, fromItemMenu))));
        menu.setAppIcons(icons);
        menu.setRows("Apps in " + kind.title, rows);
    }

    // ---- Menu ---------------------------------------------------------------------------

    private void showMainMenu(View anchor) {
        closeMenu();
        menu = DrawerMenu.showBelow(this, anchor, null, "Menu", menuRows(), null);
    }

    /** The Menu, in three groups: how apps look, the sections above the list, and managing
     *  apps. (Sort and grid/list have their own header buttons.) */
    private List<DrawerMenu.Row> menuRows() {
        List<DrawerMenu.Row> rows = new ArrayList<>();
        rows.add(DrawerMenu.Row.header("Appearance"));
        rows.add(DrawerMenu.Row.value("Icon size", DrawerPrefs.ICON_LABELS[iconSize],
                () -> showChoices("Icon size", DrawerPrefs.ICON_LABELS, iconSize, value -> {
                    iconSize = value;
                    DrawerPrefs.setChoice(this, DrawerPrefs.ICON_SIZE, value);
                })).icon(R.drawable.ic_icon_size));
        // A list always shows names, on one line, so this only applies to the grid.
        if (!list()) rows.add(DrawerMenu.Row.value(NAMES_LABEL, DrawerPrefs.LABEL_LABELS[labels],
                () -> showChoices(NAMES_LABEL, DrawerPrefs.LABEL_LABELS, labels, value -> {
                    labels = value;
                    DrawerPrefs.setChoice(this, DrawerPrefs.LABELS, value);
                })).icon(R.drawable.ic_app_names));
        // App size sits at the end of list rows; the grid has no room for it.
        if (list()) rows.add(DrawerMenu.Row.option("Show app size", showSize, () -> {
            showSize = !showSize;
            DrawerPrefs.setShowSize(this, showSize);
            viewChanged();
        }).icon(R.drawable.ic_app_size));
        rows.add(DrawerMenu.Row.header("Sections"));
        rows.add(DrawerMenu.Row.status("Smart folders", smartOn, this::showSmartFolderRows)
                .icon(R.drawable.ic_smart_folder));
        rows.add(DrawerMenu.Row.option("Show recent apps", showRecent, () -> {
            showRecent = !showRecent;
            DrawerPrefs.setShowRecent(this, showRecent);
            viewChanged();
        }).icon(R.drawable.ic_recent));
        if (!recent.isEmpty()) rows.add(DrawerMenu.Row.of("Clear recent apps", () -> {
            recent = new LinkedHashMap<>();
            DrawerPrefs.clearRecent(this);
            renderGrid();
        }).icon(R.drawable.ic_clear));
        rows.add(DrawerMenu.Row.header("Manage"));
        String closeLabel = "Close drawer on app launch";
        rows.add(DrawerMenu.Row.submenu(closeLabel, () -> showChoices(closeLabel,
                DrawerPrefs.CLOSE_LABELS, DrawerPrefs.closeAfterOpen(this), choice -> {
                    if (!DrawerPrefs.setCloseAfterOpen(this, choice)) showMessage("Couldn't save the drawer setting");
                })).icon(R.drawable.ic_close_after_launch));
        int hiddenCount = hiddenInstalled().size();
        if (hiddenCount > 0)
            rows.add(DrawerMenu.Row.submenu("Hidden apps (" + hiddenCount + ")...", this::showHiddenRows)
                    .icon(R.drawable.ic_hidden));
        rows.add(DrawerMenu.Row.of("Select apps", () -> startSelecting(null)).icon(R.drawable.ic_select));
        // Also beside the Folders heading; here for when no folders show yet.
        rows.add(DrawerMenu.Row.of("New folder...", () -> newFolder(null)).icon(R.drawable.ic_new_folder));
        return rows;
    }

    /** One submenu of choices; picking one applies it and returns to the Menu rows. */
    private void showChoices(String title, String[] labels, int current, IntConsumer apply) {
        if (menu == null) return;
        List<DrawerMenu.Row> rows = new ArrayList<>();
        for (int index = 0; index < labels.length; index++) {
            int value = index;
            rows.add(DrawerMenu.Row.choice(labels[index], index == current, () -> {
                apply.accept(value);
                viewChanged();
            }));
        }
        rows.add(backRow(() -> menu.setRows("Menu", menuRows())));
        menu.setChoiceRows(title, rows);
    }

    private void viewChanged() {
        renderGrid();
        renderPanel();
        scroll.scrollTo(0, 0);
        if (menu != null && menu.isOpen()) menu.setRows("Menu", menuRows());
    }

    private void showHiddenRows() {
        if (menu == null) return;
        List<LauncherAppPicker.App> hidden = hiddenInstalled();
        if (hidden.isEmpty()) { menu.setRows("Menu", menuRows()); return; }
        List<DrawerMenu.Row> rows = new ArrayList<>();
        for (LauncherAppPicker.App app : hidden)
            rows.add(DrawerMenu.Row.submenu("Show " + nameOf(app), () -> {
                unhide(app.packageName());
                showHiddenRows();
            }).app(app.packageName()));
        rows.add(backRow(() -> menu.setRows("Menu", menuRows())));
        menu.setAppIcons(icons);
        menu.setRows("Hidden apps", rows);
    }

    // ---- Selection mode -----------------------------------------------------------------

    /** While selecting: one compact row under the search box, no card. Stop selecting
     *  and the count on the left; Move to folder, Add to favorites and Hide as icon buttons on
     *  the right (gray, cyan on hover, named by their tooltips), so it fits on one line in
     *  every window shape. */
    private LinearLayout selectionBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setTag("app-drawer-selection");
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setVisibility(View.GONE);
        ImageView stop = barIcon(R.drawable.ic_close, "app-drawer-selection-done", "Stop selecting",
                view -> stopSelecting());
        bar.addView(stop, new LinearLayout.LayoutParams(dp(44), dp(44)));
        selectionCount = PodUi.text(this, "", 14, PodUi.TEXT);
        selectionCount.setTag("app-drawer-selection-count");
        selectionCount.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        selectionCount.setSingleLine(true);
        selectionCount.setEllipsize(android.text.TextUtils.TruncateAt.END);
        selectionCount.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        selectionCount.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        // The 22 dp X has 5 dp of transparent space at its end, plus the button's 11 dp padding.
        // Borrow that space from the row's outer inset so the X stays put and its tap area stays 44 dp.
        int countGap = twoSpaces(selectionCount);
        int shift = Math.max(0, Math.min(dp(11), dp(16) - countGap));
        stop.setPadding(dp(11) + shift, dp(11), dp(11) - shift, dp(11));
        LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(-1, -2);
        barParams.topMargin = dp(4);
        barParams.setMarginStart(-shift);
        bar.setLayoutParams(barParams);

        // Let the count and All wrap together at the start of the remaining space. Only the
        // count shrinks if the right-hand actions leave too little room for the whole group.
        FrameLayout available = new FrameLayout(this);
        bar.addView(available, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout group = new LinearLayout(this);
        group.setGravity(Gravity.CENTER_VERTICAL);
        available.addView(group, new FrameLayout.LayoutParams(-2, -2, Gravity.START | Gravity.CENTER_VERTICAL));
        LinearLayout.LayoutParams countParams = new LinearLayout.LayoutParams(-2, -2, 1f);
        countParams.setMarginStart(Math.max(0, countGap - dp(16)));
        group.addView(selectionCount, countParams);
        // Select all, left of the actions: ticked when every app shown is selected, a dash
        // for some, empty for none (the Smart folders menu's box). Tapping it when ticked clears
        // those apps; otherwise it selects every app shown (only a search's matches, if any).
        selectAll = PodUi.text(this, "All", 14, PodUi.SECONDARY);
        selectAll.setTag("app-drawer-select-all");
        selectAll.setSingleLine(true);
        selectAll.setGravity(Gravity.CENTER_VERTICAL);
        selectAll.setPadding(dp(7), 0, dp(7), 0);
        selectAll.setCompoundDrawablePadding(twoSpaces(selectAll));
        selectAll.setTextColor(labelHoverTint());
        selectAll.setClickable(true);
        selectAll.setFocusable(true);
        selectAll.setDefaultFocusHighlightEnabled(false);
        selectAll.setBackground(null);
        selectAll.setOnClickListener(view -> toggleSelectAll());
        selectAll.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host,
                    android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(android.widget.CheckBox.class.getName());
                info.setCheckable(true);
                android.graphics.drawable.Drawable icon = selectAll.getCompoundDrawablesRelative()[0];
                info.setChecked(icon instanceof DrawerMenu.BoxMark box && box.checked);
            }
        });
        LinearLayout.LayoutParams allParams = new LinearLayout.LayoutParams(-2, dp(44));
        allParams.setMarginStart(dp(4));
        group.addView(selectAll, allParams);
        selectionActions.clear();
        View[] made = {
                barIcon(R.drawable.ic_move_to_folder, "app-drawer-selection-move", "Move to folder",
                        this::showSelectionMove),
                favoriteAction = barIcon(R.drawable.ic_favorite, "app-drawer-selection-favorite", "Add to favorites",
                        view -> {
                            // In Favorites everything shown is a favorite already.
                            if (selectingFavorites) removeFavorites(new ArrayList<>(selected));
                            else addFavorites(new ArrayList<>(selected));
                            stopSelecting();
                        }),
                barIcon(R.drawable.ic_hidden, "app-drawer-selection-hide", "Hide",
                        view -> { hide(new ArrayList<>(selected)); stopSelecting(); })};
        for (View action : made) {
            selectionActions.add(action);
            bar.addView(action, new LinearLayout.LayoutParams(dp(44), dp(44)));
        }
        return bar;
    }

    /** "Select apps" beside the hint: the Menu's icon and words, small and gray, white on hover,
     *  focus and press, with a see-through box only then (nothing behind it at rest). Opens
     *  selection the same way the Menu entry does; HintRow places it and omits it when cramped. */
    private LinearLayout selectShortcut() {
        LinearLayout shortcut = new LinearLayout(this);
        shortcut.setTag("app-drawer-select-shortcut");
        shortcut.setGravity(Gravity.CENTER_VERTICAL);
        shortcut.setMinimumHeight(dp(SHORTCUT_HEIGHT_DP));
        shortcut.setClickable(true);
        shortcut.setFocusable(true);
        shortcut.setDefaultFocusHighlightEnabled(false);
        // The box is shorter than the tap area; set the padding after the inset background.
        int vertical = (SHORTCUT_HEIGHT_DP - 32) / 2;
        shortcut.setBackground(new android.graphics.drawable.InsetDrawable(cellBackground(10), 0, dp(vertical), 0, dp(vertical)));
        // At 16 dp the select vector has 2 dp of transparent space before its first stroke.
        shortcut.setPadding(dp(SHORTCUT_BLEED_DP) - dp(2), 0, dp(SHORTCUT_BLEED_DP), 0);
        shortcut.setContentDescription("Select apps");
        shortcut.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host,
                    android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
            }
        });
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_select);
        icon.setImageTintList(labelHoverTint());
        icon.setDuplicateParentStateEnabled(true);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        shortcut.addView(icon, new LinearLayout.LayoutParams(dp(SHORTCUT_ICON_DP), dp(SHORTCUT_ICON_DP)));
        TextView text = PodUi.text(this, "Select apps", 12, PodUi.SECONDARY);
        text.setTextColor(labelHoverTint());
        text.setDuplicateParentStateEnabled(true);
        text.setSingleLine(true);
        text.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(-2, -2);
        textParams.setMarginStart(Math.max(0, twoSpaces(text) - dp(2)));
        shortcut.addView(text, textParams);
        shortcut.setOnClickListener(view -> startSelecting(null));
        return shortcut;
    }

    private static int twoSpaces(TextView label) {
        return Math.round(label.getPaint().measureText("  "));
    }

    /** An icon button for the selection bar: 22 units of icon in a 44-unit target. */
    private ImageView barIcon(int icon, String tag, String label, View.OnClickListener click) {
        ImageView view = new ImageView(this);
        view.setImageResource(icon);
        view.setImageTintList(iconHoverTint());
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        view.setPadding(dp(11), dp(11), dp(11), dp(11));
        view.setClickable(true);
        view.setFocusable(true);
        view.setDefaultFocusHighlightEnabled(false);
        view.setContentDescription(label);
        view.setTooltipText(label);
        view.setTag(tag);
        view.setOnClickListener(click);
        return view;
    }

    private void startSelecting(String pkg) {
        closeMenu();
        closeFolder();
        selecting = true;
        selected.clear();
        if (pkg != null) selected.add(pkg);
        updateSelectionBar();
        renderGrid();
    }

    private void stopSelecting() {
        selecting = false;
        selected.clear();
        updateSelectionBar();
        renderGrid();
    }

    private void toggleSelected(String pkg) {
        if (!selected.remove(pkg)) selected.add(pkg);
        updateSelectionBar();
        int y = scroll.getScrollY();
        renderGrid();
        scroll.post(() -> scroll.scrollTo(0, y));
    }

    private void updateSelectionBar() {
        if (selectionBar == null) return;
        selectionBar.setVisibility(selecting ? View.VISIBLE : View.GONE);
        int count = selected.size();
        selectionCount.setText(count == 0 ? "Tap apps to select them"
                : count + (count == 1 ? " app selected" : " apps selected"));
        for (View action : selectionActions) {
            action.setEnabled(count > 0);
            action.setAlpha(count > 0 ? 1f : .4f);
        }
        updateSelectAll();
    }

    /** The selection bar's star: Add to favorites, or Remove from favorites (star with a line
     *  through it, like Hide's eye) when selecting from the Favorites tab. */
    private void updateFavoriteAction() {
        if (favoriteAction == null) return;
        String label = selectingFavorites ? "Remove from favorites" : "Add to favorites";
        favoriteAction.setImageResource(selectingFavorites ? R.drawable.ic_unfavorite : R.drawable.ic_favorite);
        favoriteAction.setContentDescription(label);
        favoriteAction.setTooltipText(label);
    }

    /** The Select all box's state for the apps shown now. */
    private void updateSelectAll() {
        if (selectAll == null) return;
        int picked = 0;
        for (String pkg : selectableShown) if (selected.contains(pkg)) picked++;
        boolean all = !selectableShown.isEmpty() && picked == selectableShown.size(), some = picked > 0 && !all;
        DrawerMenu.BoxMark mark = new DrawerMenu.BoxMark(dp(18), dp(2), all, some, true);
        mark.setBounds(0, 0, dp(18), dp(18));
        selectAll.setCompoundDrawablesRelative(mark, null, null, null);
        String action = all ? "Clear selection" : "Select all";
        selectAll.setTooltipText(action);
        selectAll.setContentDescription("Select all, " + (all ? "checked" : some ? "partly checked" : "not checked"));
        selectAll.setEnabled(!selectableShown.isEmpty());
        selectAll.setAlpha(selectableShown.isEmpty() ? .4f : 1f);
    }

    private void toggleSelectAll() {
        if (selectableShown.isEmpty()) return;
        if (selected.containsAll(selectableShown)) selectableShown.forEach(selected::remove);
        else selected.addAll(selectableShown);
        updateSelectionBar();
        int y = scroll.getScrollY();
        renderGrid();
        scroll.post(() -> scroll.scrollTo(0, y));
    }

    private void showSelectionMove(View anchor) {
        if (selected.isEmpty()) return;
        closeMenu();
        List<String> packages = new ArrayList<>(selected);
        List<DrawerMenu.Row> rows = new ArrayList<>();
        for (DrawerFolders.Folder folder : DrawerFolders.sorted(folders))
            rows.add(DrawerMenu.Row.of(folder.name(), () -> {
                List<DrawerFolders.Folder> before = folders;
                change(DrawerFolders.moveApps(folders, packages, folder.id()));
                showMessage(movedText(before, folders, packages, folder.name()));
                stopSelecting();
            }));
        if (folders.size() < DrawerFolders.MAX_FOLDERS)
            rows.add(DrawerMenu.Row.of("New folder...", () ->
                    askFolderName("New folder", DrawerFolders.nextName(folders), "Create", name -> {
                        List<DrawerFolders.Folder> before = folders;
                        change(DrawerFolders.createWith(folders, name, packages));
                        showMessage(movedText(before, folders, packages, name));
                        stopSelecting();
                    })));
        menu = DrawerMenu.showBelow(this, anchor, null, "Move to folder", rows, null);
    }

    /** "Moved 3 apps to Tools", counting only the apps whose folder really changed (apps
     *  already there, or a refused move, aren't counted). A selection always goes to one folder. */
    private static String movedText(List<DrawerFolders.Folder> before, List<DrawerFolders.Folder> after,
            Collection<String> packages, String folder) {
        if (after == before) return "Those apps couldn't be moved. The folder may be full";
        int count = 0;
        for (String pkg : packages) {
            DrawerFolders.Folder was = DrawerFolders.folderOf(before, pkg), now = DrawerFolders.folderOf(after, pkg);
            if (now != null && (was == null || !was.id().equals(now.id()))) count++;
        }
        if (count == 0) return (packages.size() == 1 ? "That app is" : "Those apps are") + " already in " + folder;
        return "Moved " + count + (count == 1 ? " app" : " apps") + " to " + folder;
    }

    // ---- Favorites, hidden apps and names -----------------------------------------------

    private void removeFavorites(Collection<String> packages) {
        List<String> next = favorites;
        for (String pkg : packages) next = DrawerPrefs.removeFavorite(next, pkg);
        changeFavorites(next);
    }

    private void addFavorites(List<String> packages) {
        List<String> next = favorites;
        int added = 0;
        for (String pkg : packages) {
            List<String> after = DrawerPrefs.addFavorite(next, pkg);
            if (after != next) added++;
            next = after;
        }
        boolean full = added < packages.stream().filter(p -> !favorites.contains(p)).count();
        changeFavorites(next);
        if (full) showMessage("Favorites are full (" + DrawerPrefs.MAX_FAVORITES + ")");
    }

    private void moveFavorite(String key, int step) {
        // Move among the favorites that are shown, skipping hidden or removed ones.
        List<Object> shown = favoriteItems();
        int at = -1;
        for (int i = 0; i < shown.size(); i++) if (favoriteKey(shown.get(i)).equals(key)) at = i;
        int to = at + step;
        if (at < 0 || to < 0 || to >= shown.size()) return;
        String pkg = key;
        String other = favoriteKey(shown.get(to));
        List<String> next = new ArrayList<>(favorites);
        int a = next.indexOf(pkg), b = next.indexOf(other);
        next.set(a, other);
        next.set(b, pkg);
        changeFavorites(next);
    }

    private void changeFavorites(List<String> next) {
        if (next == favorites) return;
        favorites = next;
        if (!DrawerPrefs.saveFavorites(this, favorites)) showMessage("Favorites could not be saved. Try again");
        renderGrid();
    }

    private void hide(Collection<String> packages) {
        Set<String> next = new LinkedHashSet<>(hiddenApps);
        next.addAll(packages);
        if (next.size() > DrawerPrefs.MAX_HIDDEN || next.equals(hiddenApps)) return;
        hiddenApps = next;
        if (!DrawerPrefs.saveHidden(this, hiddenApps)) { showMessage("Hidden apps could not be saved. Try again"); }
        else showMessage((packages.size() == 1 ? "App hidden" : packages.size() + " apps hidden")
                + ". Show them again from Menu, Hidden apps");
        renderGrid();
        renderPanel();
    }

    private void unhide(String pkg) {
        Set<String> next = new LinkedHashSet<>(hiddenApps);
        if (!next.remove(pkg)) return;
        hiddenApps = next;
        if (!DrawerPrefs.saveHidden(this, hiddenApps)) showMessage("Hidden apps could not be saved. Try again");
        renderGrid();
        renderPanel();
    }

    private void renameApp(LauncherAppPicker.App app) {
        String pkg = app.packageName();
        boolean renamed = names.containsKey(pkg);
        askName("Rename app", "Only changes the name in this drawer.", app.label(), nameOf(app),
                "Save", "app-drawer-app-name", name -> {
                    Map<String, String> next = new LinkedHashMap<>(names);
                    if (name.equals(app.label())) next.remove(pkg);
                    else next.put(pkg, name);
                    changeNames(next);
                }, renamed ? "Use original name" : null, () -> {
                    Map<String, String> next = new LinkedHashMap<>(names);
                    next.remove(pkg);
                    changeNames(next);
                });
    }

    private void changeNames(Map<String, String> next) {
        if (next.size() > DrawerPrefs.MAX_NAMES) return;
        names = next;
        if (!DrawerPrefs.saveNames(this, names)) showMessage("The name could not be saved. Try again");
        renderGrid();
        renderPanel();
    }

    // ---- Folder actions -----------------------------------------------------------------

    /** New folder, optionally holding {@code packageName}. */
    private void newFolder(String packageName) {
        if (folders.size() >= DrawerFolders.MAX_FOLDERS) {
            showMessage("You already have the most folders (" + DrawerFolders.MAX_FOLDERS + ")");
            return;
        }
        askFolderName("New folder", DrawerFolders.nextName(folders), "Create",
                name -> change(DrawerFolders.create(folders, name, packageName)));
    }

    private void renameFolder(String id) {
        DrawerFolders.Folder folder = DrawerFolders.find(folders, id);
        if (folder == null) return;
        askFolderName("Rename folder", folder.name(), "Save",
                name -> change(DrawerFolders.rename(folders, id, name)));
    }

    private void confirmDelete(String id) {
        DrawerFolders.Folder folder = DrawerFolders.find(folders, id);
        if (folder == null) return;
        ToolkitDialog.builder(this).setTitle("Delete “" + folder.name() + "”?")
                .setMessage("The folder is removed and its apps go back to the app list. "
                        + "Nothing is uninstalled.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete folder", (dialog, which) -> {
                    change(DrawerFolders.delete(folders, id));
                    changeFavorites(DrawerPrefs.removeFavorite(favorites, id));
                })
                .show();
    }

    private void askFolderName(String title, String initial, String action, Consumer<String> done) {
        askName(title, null, "Folder name", initial, action, "app-drawer-folder-name", done, null, null);
    }

    /** A name dialog; {@code action} stays disabled while the name is empty. */
    private void askName(String title, String note, String hint, String initial, String action,
            String tag, Consumer<String> done, String neutral, Runnable neutralAction) {
        EditText field = new EditText(this);
        field.setTag(tag);
        field.setTextColor(PodUi.TEXT);
        field.setHintTextColor(PodUi.SECONDARY);
        field.setTextSize(16);
        field.setSingleLine(true);
        field.setHint(hint);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(DrawerFolders.MAX_NAME)});
        field.setText(initial);
        field.setSelectAllOnFocus(true);
        SearchImeSupport.configure(field, EditorInfo.IME_ACTION_DONE);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(20), dp(4), dp(20), 0);
        wrap.addView(field, new FrameLayout.LayoutParams(-1, -2));
        AlertDialog.Builder builder = ToolkitDialog.builder(this).setTitle(title).setView(wrap)
                .setNegativeButton("Cancel", null)
                .setPositiveButton(action, (shown, which) -> {
                    String name = DrawerFolders.cleanName(field.getText().toString());
                    if (name != null) done.accept(name);
                });
        if (note != null) builder.setMessage(note);
        if (neutral != null) builder.setNeutralButton(neutral, (shown, which) -> neutralAction.run());
        AlertDialog dialog = builder.create();
        if (dialog.getWindow() != null) dialog.getWindow().setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        ToolkitDialog.onShow(dialog, shown -> {
            android.widget.Button save = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
            Runnable check = () -> {
                if (save != null)
                    save.setEnabled(DrawerFolders.cleanName(field.getText().toString()) != null);
            };
            field.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) { check.run(); }
                @Override public void afterTextChanged(Editable value) {}
            });
            check.run();
            field.requestFocus();
        });
        dialog.show();
    }

    /** Saves {@code next} and redraws; an unchanged list (a refused change) does nothing. */
    private void change(List<DrawerFolders.Folder> next) {
        if (next == folders) return;
        folders = next;
        if (!DrawerFolders.save(this, folders)) showMessage("Folders could not be saved. Try again");
        renderGrid();
        renderPanel();
    }

    static final String PLAY_STORE = "com.android.vending";

    /** True when the Play Store installed {@code pkg} and is there to open its page. */
    private boolean fromPlayStore(String pkg) {
        try {
            android.content.pm.PackageManager manager = getPackageManager();
            String installer = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R
                    ? manager.getInstallSourceInfo(pkg).getInstallingPackageName()
                    : legacyInstaller(manager, pkg);
            return PLAY_STORE.equals(installer) && manager.getLaunchIntentForPackage(PLAY_STORE) != null;
        } catch (Exception unavailable) {
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    private static String legacyInstaller(android.content.pm.PackageManager manager, String pkg) {
        return manager.getInstallerPackageName(pkg);
    }

    private void openPlayStore(String pkg) {
        try {
            Uri page = Uri.parse("market://details").buildUpon().appendQueryParameter("id", pkg).build();
            startActivity(new Intent(Intent.ACTION_VIEW, page).setPackage(PLAY_STORE)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            reloadOnResume = true;
        } catch (RuntimeException unavailable) {
            showMessage("The Play Store isn't available");
        }
    }

    /** A window list or close already asked of the helper; another waits for its answer. */
    private boolean windowsRefreshing, closingWindows;

    /** Asks the helper which apps have windows open; the app menu offers Close window for them.
     *  One question at a time, so focus changes can't queue up calls behind a slow one. */
    private void refreshOpenWindows() {
        if (windowsRefreshing) return;
        windowsRefreshing = true;
        PrivilegeBridge.get(this).openWindowPackages(packages -> {
            windowsRefreshing = false;
            if (isDestroyed()) return;
            openWindows = List.of(packages);
        });
    }

    private void closeWindows(LauncherAppPicker.App app) {
        if (closingWindows) return;
        closingWindows = true;
        String name = nameOf(app);
        PrivilegeBridge.get(this).closeWindowsOf(app.packageName(), closed -> {
            closingWindows = false;
            if (isDestroyed()) return;
            if (closed > 0) showMessage(closed == 1 ? "Closed " + name + "'s window" : "Closed " + closed + " " + name + " windows");
            else if (closed == 0) showMessage(name + " has no window open now");
            else showMessage("The window couldn't be closed. Is the controller on?");
            refreshOpenWindows();
        });
    }

    private void openAppInfo(String pkg) {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", pkg, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            reloadOnResume = true;
        } catch (RuntimeException unavailable) {
            showMessage("App info isn't available for that app");
        }
    }

    /** A Toolkit per-app settings page, searched for this app's real name. */
    private void openAppAutomation(String section, LauncherAppPicker.App app) {
        try {
            startActivity(PerAppAutomationsActivity.forApp(this, app.packageName(), section));
            reloadOnResume = true;
        } catch (RuntimeException unavailable) {
            showMessage("That settings page didn't open. Try again");
        }
    }

    /** Only apps the user can remove: not system apps and not Toolkit itself. */
    boolean canUninstall(String pkg) {
        if (getPackageName().equals(pkg)) return false;
        try {
            ApplicationInfo info = getPackageManager().getApplicationInfo(pkg, 0);
            return (info.flags & ApplicationInfo.FLAG_SYSTEM) == 0;
        } catch (Exception missing) {
            return false;
        }
    }

    /** Android's own uninstall confirmation; nothing is removed unless the user confirms there. */
    private void uninstall(String pkg) {
        try {
            startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pkg))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            reloadOnResume = true;
        } catch (RuntimeException unavailable) {
            showMessage("Uninstall isn't available for that app");
        }
    }

    /** Hover and focus only: no box at rest, so the grid reads as icons, not buttons.
     *  Selected apps (selection mode) keep a blue tint; an item whose menu is open keeps the
     *  hover look. */
    private StateListDrawable cellBackground(int radius) {
        return cellBackground(radius, new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
    }

    /** List rows rest on a faint tile so the icon, name and options button read as one item
     *  rather than a far-off separate button. */
    private StateListDrawable listRowBackground() {
        return cellBackground(12, PodUi.roundRect(GlassSurface.PAGE_FILL,
                Color.argb(34, 255, 255, 255), 12, this, 1));
    }

    /** Highlights are see-through, so the starfield shows through a hovered or picked
     *  tile instead of a solid gray box: white for hover, blue for press, focus and picked. */
    static final int HOVER_FILL = Color.argb(30, 255, 255, 255), HOVER_EDGE = Color.argb(70, 255, 255, 255);

    private StateListDrawable cellBackground(int radius, android.graphics.drawable.Drawable resting) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed},
                PodUi.roundRect(Color.argb(80, 47, 125, 244), PodUi.BLUE, radius, this, 1));
        states.addState(new int[]{android.R.attr.state_focused},
                PodUi.roundRect(Color.argb(56, 47, 125, 244), Color.rgb(120, 176, 255), radius, this, 2));
        states.addState(new int[]{android.R.attr.state_activated},
                PodUi.roundRect(Color.argb(64, 47, 125, 244), PodUi.BLUE, radius, this, 1));
        // The item or button whose menu is open keeps the hover look.
        states.addState(new int[]{android.R.attr.state_selected},
                PodUi.roundRect(HOVER_FILL, HOVER_EDGE, radius, this, 1));
        states.addState(new int[]{android.R.attr.state_hovered},
                PodUi.roundRect(HOVER_FILL, HOVER_EDGE, radius, this, 1));
        states.addState(new int[]{}, resting);
        return states;
    }

    private void open(String packageName) {
        if (launching || isFinishing()) return;
        LaunchTarget target = LaunchTarget.app(packageName);
        if (target == null) return;
        launching = true;
        showMessage("Opening...");
        int generation = ++launchGeneration;
        int choice = DrawerPrefs.closeAfterOpen(this);
        if (choice == DrawerPrefs.CLOSE_SINGLE || choice == DrawerPrefs.CLOSE_MULTI) {
            // The vendor setting can require a bounded shell read. Sample it before the new window opens.
            new Thread(() -> {
                int mode = WindowSceneControl.currentMode(getApplicationContext());
                boolean close = DrawerPrefs.shouldCloseAfterOpen(choice, mode);
                runOnUiThread(() -> launchApp(target, generation, close));
            }, "DrawerWindowMode").start();
        } else {
            launchApp(target, generation, choice == DrawerPrefs.CLOSE_BOTH);
        }
    }

    private boolean currentLaunch(int generation) {
        return generation == launchGeneration && !isFinishing() && !isDestroyed();
    }

    private void launchApp(LaunchTarget target, int generation, boolean closeAfterOpen) {
        if (!currentLaunch(generation)) return;
        int policy = AppPreferences.getFullWindowPolicy(this);
        final DrawerLaunchLease request;
        try { request = policy == WindowCapacity.DEFAULT ? null : new DrawerLaunchLease(); }
        catch (java.io.IOException unavailable) { failed("Couldn't check the window limit. Try again."); return; }
        capacityLease = request;
        PrivilegeBridge.get(this).launchTarget(target, false, policy, request == null ? null : request.reader(), result -> {
            if (request != null) request.close();
            if (capacityLease == request) capacityLease = null;
            if (policy != WindowCapacity.DEFAULT && "unavailable".equals(result)) {
                new Thread(() -> {
                    int mode = WindowSceneControl.currentMode(getApplicationContext());
                    runOnUiThread(() -> {
                        if (!currentLaunch(generation)) return;
                        if (mode == ExternalShortcutPolicy.SINGLE) openDirectly(target.packageName, closeAfterOpen);
                        else failed("Couldn't verify the open windows. Try again.");
                    });
                }, "DrawerCapacityMode").start();
                return;
            }
            if (currentLaunch(generation)) launchResult(target.packageName, result, closeAfterOpen);
        });
    }

    private void launchResult(String packageName, String result, boolean closeAfterOpen) {
        switch (result) {
            case "accepted", "accepted_always" -> appOpened(packageName, closeAfterOpen);
            case "unavailable" -> openDirectly(packageName, closeAfterOpen);
            case "app_unavailable" -> failed("That app is no longer installed");
            case WindowCapacity.SKIPPED -> failed("Kept the current windows open");
            case WindowCapacity.UNKNOWN -> failed("Couldn't verify the open windows. Try again.");
            case WindowCapacity.CLOSE_SENT -> failed("A close was requested. Check the windows before opening another app.");
            case "display_unavailable" -> failed("Connect the external display, then try again");
            case "busy" -> failed("Still opening the last app. Try again");
            default -> failed("The app didn't open. Try again");
        }
    }

    private void openDirectly(String packageName, boolean closeAfterOpen) {
        Intent launch = getPackageManager().getLaunchIntentForPackage(packageName);
        if (launch == null) { failed("That app can't be opened"); return; }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(launch);
        } catch (RuntimeException unavailable) {
            failed("The app didn't open. Try again");
            return;
        }
        appOpened(packageName, closeAfterOpen);
    }

    private void appOpened(String packageName, boolean closeAfterOpen) {
        DrawerPrefs.recordOpened(this, packageName, System.currentTimeMillis());
        launching = false;
        if (closeAfterOpen) {
            finish();
            return;
        }
        showMessage(null);
        recent = DrawerPrefs.recent(this);
        renderGrid();
        renderPanel();
    }

    private void failed(String text) {
        launching = false;
        showMessage(text);
    }

    private int dp(float value) { return PodUi.dp(this, value); }

    /** True for the drawer's own task, which window prompts must not treat as an app. */
    static boolean isDrawer(String packageName, String className) {
        return ShizukuReturnLaunch.TOOLKIT_PACKAGE.equals(packageName) && COMPONENT.equals(className);
    }
}
