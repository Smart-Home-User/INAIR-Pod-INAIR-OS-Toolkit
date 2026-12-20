package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.net.Uri;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Toolkit and per-app power controls. Each mutation is an explicit, verified user action. */
public final class BatteryBackgroundActivity extends ToolkitActivity {
    private static final String[] FILTERS = {
            "All apps", "Optimization enabled", "Optimization disabled", "Restricted", "Allowed", "Android default"
    };
    private static final String[] BACKGROUND_CHOICES = {
            "Android default", "Allow background", "Restrict background"
    };
    private static final String[] BACKGROUND_VALUES = {"default", "allow", "ignore"};

    private static final class AppEntry {
        final String packageName, label;
        final boolean hasRealLabel;
        final boolean protectedSystem;
        Boolean exempt;

        AppEntry(String packageName, String label, boolean hasRealLabel, boolean protectedSystem,
                Boolean exempt) {
            this.packageName = packageName;
            this.label = label;
            this.hasRealLabel = hasRealLabel;
            this.protectedSystem = protectedSystem;
            this.exempt = exempt;
        }
    }

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<AppEntry> apps = new ArrayList<>();
    private final List<AppRow> rows = new ArrayList<>();
    private final Map<String, String> backgroundModes = new HashMap<>();
    private final List<PodUi.Selector> detailSelectors = new ArrayList<>();
    private PrivilegeBridge bridge;
    private AppEntry toolkit;
    private LinearLayout toolkitHost, listHost, detailHost;
    private AppRowGrid rowGrid;
    private AppIconLoader icons;
    private ImageView detailIcon;
    private final Rect viewport = new Rect();
    private final ViewTreeObserver.OnGlobalLayoutListener iconLayout = this::updateVisibleIcons;
    private TextView count, empty;
    private EditText search;
    private PodUi.Selector filter;
    private Dialog detailDialog;
    private ToolkitScrollView appScroll;
    private View pageRoot;
    private PodUi.WindowClass renderedWindowClass;
    private int pendingScrollY = -1;
    private boolean rebuildPending;
    private boolean wide, loading = true, loadingDetails, listFailed, modesKnown, modesLoading,
            backendReady, mutating;
    private int rowGeneration;
    private int filterIndex;
    private String query = "", selectedPackage;
    private boolean revealExactApp;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) {
            query = state.getString("query", "");
            filterIndex = Math.max(0, Math.min(FILTERS.length - 1, state.getInt("filter")));
            selectedPackage = state.getString("selected");
            pendingScrollY = state.getInt("scroll", -1);
        }
        bridge = PrivilegeBridge.get(this);
        getWindow().setStatusBarColor(PodUi.BG);
        getWindow().setNavigationBarColor(PodUi.BG);
        SearchImeSupport.resizeActivity(getWindow());
        renderedWindowClass = PodUi.windowClass(this);
        wide = renderedWindowClass == PodUi.WindowClass.WIDE;
        setContentView(buildPage());
        PodUi.immersive(getWindow().getDecorView());
        // Opened for one app (settings search, 730): search for that app's name.
        String preset = getIntent().getStringExtra(AppDrawerActivity.EXTRA_APP_SEARCH);
        if (state == null && preset != null && !preset.isEmpty()) query = preset;
        if (state == null) selectedPackage = getIntent().getStringExtra(PerAppAutomationsActivity.EXTRA_PACKAGE);
        // A selected app means its popup is open (or was, before a rotation): show it once apps load.
        revealExactApp = selectedPackage != null;
        search.setText(query);
        search.setSelection(search.length());
        loadApps();
    }

    @Override protected void onStart() {
        super.onStart();
        // The popup is the largest consumer. Retain a short scroll-back history while visible.
        icons = new AppIconLoader(this, 40, 48);
        getWindow().getDecorView().getViewTreeObserver().addOnGlobalLayoutListener(iconLayout);
        updateVisibleIcons();
        if (detailIcon != null && selectedPackage != null) icons.bind(detailIcon, selectedPackage);
    }

    @Override protected void onStop() {
        getWindow().getDecorView().getViewTreeObserver().removeOnGlobalLayoutListener(iconLayout);
        releaseRowIcons();
        if (detailIcon != null) icons.unbind(detailIcon);
        icons.close();
        icons = null;
        super.onStop();
    }

    // One clipped grid rectangle accounts for either header position, keyboard and window size.
    private void updateVisibleIcons() {
        if (icons == null || rowGrid == null) return;
        boolean shown = rowGrid.getLocalVisibleRect(viewport);
        for (AppRow row : rows) {
            boolean visible = shown && row.getVisibility() == View.VISIBLE
                    && row.getBottom() > viewport.top && row.getTop() < viewport.bottom;
            if (visible != row.iconBound) {
                if (visible) icons.bind(row.appIcon, row.app.packageName);
                else icons.unbind(row.appIcon);
                row.iconBound = visible;
            }
        }
    }

    private void releaseRowIcons() {
        for (AppRow row : rows) {
            if (row.iconBound) icons.unbind(row.appIcon);
            row.iconBound = false;
        }
    }

    @Override protected void onResume() {
        super.onResume();
        PodUi.immersive(getWindow().getDecorView());
        refreshPowerStatus();
        refreshBackgroundModes();
    }

    @Override protected void onPause() {
        if (filter != null) filter.close();
        for (PodUi.Selector selector : detailSelectors) selector.close();
        super.onPause();
    }

    @Override protected void onDestroy() {
        worker.shutdown();
        closePopupSilently();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (filter != null && filter.isOpen()) { filter.close(); return; }
        for (PodUi.Selector selector : detailSelectors) {
            if (selector.isOpen()) { selector.close(); return; }
        }
        if (detailDialog != null && detailDialog.isShowing()) { detailDialog.dismiss(); return; }
        super.onBackPressed();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putString("query", search == null ? query : search.getText().toString());
        out.putInt("filter", filterIndex);
        out.putString("selected", selectedPackage);
        out.putInt("scroll", appScroll == null ? 0 : appScroll.getScrollY());
        super.onSaveInstanceState(out);
    }

    private static PodUi.WindowClass classifyWindow(int width, int height) {
        float ratio = (float) width / Math.max(1, height);
        return ratio < .90f ? PodUi.WindowClass.PORTRAIT
                : ratio > 1.50f ? PodUi.WindowClass.WIDE : PodUi.WindowClass.LANDSCAPE;
    }

    private void rebuildForWindowClass(PodUi.WindowClass actual) {
        if (actual == renderedWindowClass || isFinishing() || isDestroyed()) return;
        String entered = search.getText().toString();
        if (pendingScrollY < 0) pendingScrollY = appScroll == null ? 0 : appScroll.getScrollY();
        if (filter != null) filter.close();
        for (PodUi.Selector selector : detailSelectors) selector.close();
        renderedWindowClass = actual;
        wide = actual == PodUi.WindowClass.WIDE;
        setContentView(buildPage());
        search.setText(entered);
        search.setSelection(search.length());
        renderRows();
        renderToolkit();
        restoreScrollWhenReady();
        renderDetail();
    }

    private void closePopupSilently() {
        Dialog open = detailDialog;
        if (open == null) return;
        releaseDetailIcon();
        detailDialog = null;
        detailHost = null;
        open.setOnDismissListener(null);
        open.dismiss();
    }

    private void restoreRowFocus(String packageName) {
        if (packageName == null || pageRoot == null || pageRoot.isInTouchMode()) return;
        for (AppRow row : rows) {
            if (packageName.equals(row.app.packageName) && row.getVisibility() == View.VISIBLE) {
                row.requestFocus();
                break;
            }
        }
    }

    private void restoreScrollWhenReady() {
        if (pendingScrollY < 0 || appScroll == null) return;
        ToolkitScrollView current = appScroll;
        current.post(() -> {
            if (current != appScroll || pendingScrollY < 0) return;
            current.scrollTo(0, pendingScrollY);
            if (!loading && rows.size() == apps.size()) pendingScrollY = -1;
        });
    }

    private View buildPage() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(PodUi.pageBackground(this));
        pageRoot = root;
        root.addOnLayoutChangeListener((view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> {
            if (view != pageRoot || right <= left || bottom <= top || rebuildPending) return;
            PodUi.WindowClass actual = classifyWindow(right - left, bottom - top);
            if (actual == renderedWindowClass) return;
            rebuildPending = true;
            view.postDelayed(() -> {
                rebuildPending = false;
                if (view != pageRoot || !view.isAttachedToWindow()) return;
                android.view.WindowInsets insets = view.getRootWindowInsets();
                if (insets != null && android.os.Build.VERSION.SDK_INT >= 30
                        && insets.isVisible(android.view.WindowInsets.Type.ime())) return;
                PodUi.WindowClass measured = classifyWindow(view.getWidth(), view.getHeight());
                if (measured != renderedWindowClass) rebuildForWindowClass(measured);
            }, 180L);
        });
        int inset = wide ? 24 : 16;

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(inset), dp(12), dp(inset), dp(10));
        header.setBackgroundColor(PodUi.SURFACE_RAISED);
        Button back = PodUi.backButton(this);
        back.setOnClickListener(view -> onBackPressed());
        header.addView(back, PodUi.backLayout(this));
        TextView title = text("Battery & background", 20, PodUi.TEXT, true);
        title.setMinHeight(dp(46));
        title.setAccessibilityHeading(true);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(PodUi.pageHeader(this, header, back, title,
                "Review and adjust per-app restrictions"),
                new LinearLayout.LayoutParams(-1, -2));

        // At every width the Toolkit card and search stay put above the app list only when the
        // list keeps enough room (PinnedHeaderScroll); otherwise they scroll with it, so the list
        // is never squeezed into a short strip under fixed panels.
        ToolkitScrollView pageScroll = scroll();
        appScroll = pageScroll;
        pageScroll.setOnScrollChangeListener((v, x, y, oldX, oldY) -> {
            if (v == appScroll) updateVisibleIcons();
        });
        LinearLayout listHeader = new LinearLayout(this);
        listHeader.setOrientation(LinearLayout.VERTICAL);
        listHeader.setTag("battery-list-header");
        int endInset = ScrollRailMetrics.PAGE_CONTENT_GAP;

        toolkitHost = new LinearLayout(this);
        toolkitHost.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ownParams = new LinearLayout.LayoutParams(-1, -2);
        ownParams.setMargins(dp(inset), dp(12), dp(endInset), dp(10));
        listHeader.addView(toolkitHost, ownParams);

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.VERTICAL);
        tools.setPadding(dp(inset), dp(5), dp(endInset), dp(10));
        TextView appsHeading = text("Installed apps", 16, PodUi.TEXT, true);
        appsHeading.setAccessibilityHeading(true);
        tools.addView(appsHeading, new LinearLayout.LayoutParams(-1, -2));
        count = text("Loading apps…", 12, PodUi.SECONDARY, false);
        count.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        tools.addView(count, margin(3));

        LinearLayout searchRow = new LinearLayout(this);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("Search apps by name...");
        search.setHintTextColor(PodUi.SECONDARY);
        search.setTextColor(PodUi.TEXT);
        search.setTextSize(TypedValue.COMPLEX_UNIT_PX, 14f * PodUi.scale(this));
        // The shared search look (blended field and magnifier), as in every page search.
        search.setBackground(PodUi.blendedHeaderField(this));
        search.setCompoundDrawablesRelative(PodUi.settingsSearchIcon(this), null, null, null);
        search.setCompoundDrawablePadding(dp(10));
        search.setPaddingRelative(dp(12), 0, dp(12), 0);
        SearchImeSupport.configure(search, EditorInfo.IME_ACTION_DONE);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                query = s == null ? "" : s.toString().trim().toLowerCase(Locale.ROOT);
                refreshList();
            }
            @Override public void afterTextChanged(Editable value) {}
        });
        searchRow.addView(search, new LinearLayout.LayoutParams(0, dp(48), 1f));
        filter = new PodUi.Selector(this, "Filter apps", index -> {
            filterIndex = index;
            refreshList();
        });
        filter.setOptions(FILTERS);
        filter.setSelectedIndex(filterIndex);
        filter.useClosedFace(() -> PodUi.blendedHeaderField(this));
        LinearLayout.LayoutParams filterParams = new LinearLayout.LayoutParams(
                dp(wide ? 210 : 148), -2);
        filterParams.setMarginStart(dp(12));
        searchRow.addView(filter, filterParams);
        LinearLayout.LayoutParams searchParams = margin(9);
        tools.addView(searchRow, searchParams);
        listHeader.addView(tools, new LinearLayout.LayoutParams(-1, -2));

        listHost = new LinearLayout(this);
        listHost.setOrientation(LinearLayout.VERTICAL);
        empty = text("Loading apps…", 13, PodUi.SECONDARY, false);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(12), dp(24), dp(12), dp(24));
        listHost.addView(empty, new LinearLayout.LayoutParams(-1, -2));
        listHost.setPadding(dp(inset), 0, dp(endInset), dp(16));
        PinnedHeaderScroll pinned = new PinnedHeaderScroll(this, listHeader, listHost, pageScroll);
        pinned.setTag("battery-list-pinned");
        root.addView(pinned, new LinearLayout.LayoutParams(-1, 0, 1f));
        SearchImeSupport.collapseAboveResults(search, pageScroll,
                toolkitHost, appsHeading, count);
        renderToolkit();
        SearchKeyboard.wrapContents(root, search);
        return root;
    }

    private ToolkitScrollView scroll() {
        ToolkitScrollView result = new ToolkitScrollView(this);
        result.setAdaptiveRailGutter(true);
        result.setPalette(PodUi.BG, PodUi.BORDER, PodUi.BLUE);
        result.setVerticalScrollBarEnabled(true);
        result.setScrollbarFadingEnabled(false);
        return result;
    }

    private void loadApps() {
        worker.execute(() -> {
            List<AppEntry> loaded = new ArrayList<>();
            AppEntry self = null;
            boolean failed = false;
            try {
                PackageManager manager = getPackageManager();
                for (ApplicationInfo info : manager.getInstalledApplications(0)) {
                    if (info.packageName == null || info.packageName.isEmpty()) continue;
                    CharSequence sourceLabel = manager.getApplicationLabel(info);
                    String label = sourceLabel == null ? "" : sourceLabel.toString().trim();
                    boolean hasRealLabel = !label.isEmpty()
                            && !label.equalsIgnoreCase(info.packageName);
                    if (!hasRealLabel) label = info.packageName;
                    AppEntry entry = new AppEntry(info.packageName, label, hasRealLabel,
                            !BatteryAppCommand.validPackage(info.packageName)
                                    || info.uid < 10_000
                                    || (info.flags & ApplicationInfo.FLAG_PERSISTENT) != 0,
                            null);
                    if (getPackageName().equals(info.packageName)) self = entry;
                    else loaded.add(entry);
                }
                loaded.sort((a, b) -> {
                    if (a.hasRealLabel != b.hasRealLabel) return a.hasRealLabel ? -1 : 1;
                    int order = a.label.compareToIgnoreCase(b.label);
                    return order != 0 ? order : a.packageName.compareToIgnoreCase(b.packageName);
                });
            } catch (RuntimeException unavailable) { failed = true; }
            AppEntry own = self;
            boolean error = failed;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                toolkit = own;
                apps.clear(); apps.addAll(loaded);
                loading = false; listFailed = error;
                loadingDetails = !error;
                renderRows(); renderToolkit(); renderDetail();
                if (revealExactApp) {
                    revealExactApp = false;
                    AppEntry selected = findSelected();
                    if (selected != null) openApp(selected); else selectedPackage = null;
                }
            });
            if (!error) loadDetails(loaded, own);
        });
    }

    private void loadDetails(List<AppEntry> loaded, AppEntry own) {
        PowerManager power = getSystemService(PowerManager.class);
        List<AppEntry> all = new ArrayList<>();
        if (own != null) all.add(own);
        all.addAll(loaded);
        for (int start = 0; start < all.size(); start += 16) {
            int end = Math.min(start + 16, all.size());
            List<Boolean> exemptions = new ArrayList<>();
            for (int index = start; index < end; index++) {
                AppEntry app = all.get(index);
                Boolean exempt = null;
                try { if (power != null) exempt = power.isIgnoringBatteryOptimizations(
                        app.packageName); }
                catch (RuntimeException unavailable) { /* Unknown is not Not exempt. */ }
                exemptions.add(exempt);
            }
            int first = start;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                for (int index = 0; index < exemptions.size(); index++) {
                    AppEntry app = all.get(first + index);
                    app.exempt = exemptions.get(index);
                }
                refreshList();
                if (own != null && first == 0) renderToolkit();
                AppEntry selected = findSelected();
                if (selected != null && all.subList(first, first + exemptions.size()).contains(selected))
                    renderDetail();
            });
        }
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            loadingDetails = false;
            refreshList();
        });
    }

    private void refreshPowerStatus() {
        if (loading) return;
        List<AppEntry> snapshot = new ArrayList<>(apps);
        if (toolkit != null) snapshot.add(toolkit);
        worker.execute(() -> {
            PowerManager power = getSystemService(PowerManager.class);
            if (power == null) return;
            List<Boolean> exemptions = new ArrayList<>();
            for (AppEntry app : snapshot) {
                Boolean exempt = null;
                try { exempt = power.isIgnoringBatteryOptimizations(app.packageName); }
                catch (RuntimeException unavailable) { /* Keep status unknown. */ }
                exemptions.add(exempt);
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                for (int index = 0; index < snapshot.size(); index++)
                    snapshot.get(index).exempt = exemptions.get(index);
                renderToolkit(); refreshList(); renderDetail();
            });
        });
    }

    private void refreshBackgroundModes() {
        backendReady = bridge.isModeReady(AppPreferences.getPrivilegeMode(this));
        modesKnown = false;
        modesLoading = backendReady;
        backgroundModes.clear();
        renderToolkit(); refreshList(); renderDetail();
        if (!backendReady) return;
        bridge.getBatteryBackgroundModes(result -> {
            if (isFinishing() || isDestroyed()) return;
            modesLoading = false;
            backgroundModes.clear();
            modesKnown = result != null && !"unknown".equals(result)
                    && !"unavailable".equals(result);
            if (modesKnown) {
                for (String line : result.split("\\R")) {
                    String[] parts = line.split("\\t", 2);
                    if (parts.length == 2 && BatteryAppCommand.validPackage(parts[1])
                            && knownMode(parts[0])) backgroundModes.put(parts[1], parts[0]);
                }
            }
            renderToolkit(); refreshList(); renderDetail();
        });
    }

    private void renderRows() {
        releaseRowIcons();
        listHost.removeAllViews();
        rows.clear();
        // Loading/empty message spans the whole list width; the rows flow in 1-3 columns beneath it.
        listHost.addView(empty, margin(0));
        rowGrid = new AppRowGrid(this);
        listHost.addView(rowGrid, new LinearLayout.LayoutParams(-1, -2));
        int generation = ++rowGeneration;
        appendRows(generation, 0);
    }

    private void appendRows(int generation, int start) {
        if (generation != rowGeneration || isFinishing() || isDestroyed()) return;
        int end = Math.min(start + 20, apps.size());
        for (int index = start; index < end; index++) {
            AppRow row = new AppRow(apps.get(index));
            rows.add(row);
            rowGrid.addView(row, new ViewGroup.LayoutParams(-1, -2));
        }
        refreshList();
        restoreScrollWhenReady();
        if (end < apps.size()) listHost.post(() -> appendRows(generation, end));
    }

    private void refreshList() {
        if (listHost == null) return;
        int shown = 0;
        for (AppRow row : rows) {
            row.bind();
            AppEntry app = row.app;
            String mode = modeFor(app.packageName);
            boolean match = WidgetPickerSearch.matches(app.label, query)
                    && (filterIndex == 0
                    || filterIndex == 1 && Boolean.FALSE.equals(app.exempt)
                    || filterIndex == 2 && Boolean.TRUE.equals(app.exempt)
                    || filterIndex == 3 && ("ignore".equals(mode) || "deny".equals(mode))
                    || filterIndex == 4 && "allow".equals(mode)
                    || filterIndex == 5 && "default".equals(mode));
            row.setVisibility(match ? View.VISIBLE : View.GONE);
            if (match) shown++;
        }
        if (count != null) count.setText(loading ? "Loading apps…" : listFailed
                ? "Could not load all installed apps" : rows.size() < apps.size()
                ? "Showing apps… " + rows.size() + " of " + apps.size()
                : shown + " apps shown");
        empty.setVisibility(shown == 0 ? View.VISIBLE : View.GONE);
        if (loading) empty.setText("Loading apps…");
        else if (listFailed) empty.setText("Could not load apps. Try reopening this page.");
        else if (loadingDetails && (filterIndex == 1 || filterIndex == 2))
            empty.setText("Checking battery status…");
        else if (!modesKnown && filterIndex >= 3)
            empty.setText(backendReady ? modesLoading ? "Checking background rules…"
                    : "Could not read background rules. Reopen this page to retry."
                    : "Connect Shizuku or Root to filter by background rule.");
        else empty.setText(query.isEmpty() ? "No apps in this filter" : "No app names start with your search");
    }

    private void renderToolkit() {
        if (toolkitHost == null) return;
        toolkitHost.removeAllViews();
        detailSelectors.clear();
        LinearLayout card = panel();
        LinearLayout identity = new LinearLayout(this);
        identity.setGravity(Gravity.CENTER_VERTICAL);
        // Same mark as the main page header, so the page reads as Toolkit's own settings.
        ToolkitBrandMark mark = new ToolkitBrandMark(this);
        mark.setTag("battery-toolkit-mark");
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        identity.addView(mark, new LinearLayout.LayoutParams(dp(34), dp(34)));
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        TextView title = text("INAIR OS Toolkit", 16, PodUi.TEXT, true);
        title.setAccessibilityHeading(true);
        names.addView(title, new LinearLayout.LayoutParams(-1, -2));
        TextView hint = text("Two separate Android power rules. Other device limits may still apply.",
                12, PodUi.SECONDARY, false);
        names.addView(hint, margin(2));
        LinearLayout.LayoutParams namesParams = new LinearLayout.LayoutParams(0, -2, 1f);
        namesParams.setMarginStart(dp(10));
        identity.addView(names, namesParams);
        card.addView(identity, new LinearLayout.LayoutParams(-1, -2));
        // Side by side in landscape and widescreen; stacked in portrait.
        boolean sideBySide = renderedWindowClass != PodUi.WindowClass.PORTRAIT;
        LinearLayout controls = new LinearLayout(this);
        controls.setTag("battery-toolkit-rules");
        controls.setOrientation(sideBySide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        LinearLayout.LayoutParams controlsParams = margin(12);
        card.addView(controls, controlsParams);
        View doze = ruleCard(toolkit, true, true);
        controls.addView(doze, sideBySide ? new LinearLayout.LayoutParams(0, -1, 1f)
                : new LinearLayout.LayoutParams(-1, -2));
        View background = ruleCard(toolkit, false, true);
        // Both cards fill the row height so they match; a fixed-height spacer would collapse the row.
        LinearLayout.LayoutParams backgroundParams = sideBySide
                ? new LinearLayout.LayoutParams(0, -1, 1f)
                : new LinearLayout.LayoutParams(-1, -2);
        if (sideBySide) backgroundParams.setMarginStart(dp(12)); else backgroundParams.topMargin = dp(8);
        controls.addView(background, backgroundParams);
        // Say up front that other apps' rules need Shizuku or Root (Toolkit's own setting works without).
        if (!backendReady) {
            LinearLayout.LayoutParams setupParams = new LinearLayout.LayoutParams(-1, -2);
            setupParams.bottomMargin = dp(10);
            toolkitHost.addView(PrivilegedSetupGate.card(this, "Changing other apps' battery and background rules "
                    + "needs Shizuku or Root. Toolkit's own battery setting below works without it."), setupParams);
        }
        toolkitHost.addView(card, new LinearLayout.LayoutParams(-1, -2));
    }

    /** Refreshes the open app popup (if any) after its app, rule or busy state changed. */
    private void renderDetail() {
        if (detailHost == null) return;
        AppEntry app = findSelected();
        if (app == null) return;
        detailHost.removeAllViews();
        detailHost.addView(detailCard(app), new LinearLayout.LayoutParams(-1, -2));
    }

    private View detailCard(AppEntry app) {
        LinearLayout card = panel();
        card.setBackground(PodUi.roundRect(PodUi.PAGE_CARD_FILL, PodUi.PAGE_CARD_BORDER, 16, this));
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        releaseDetailIcon();
        detailIcon = icon();
        if (icons != null) icons.bind(detailIcon, app.packageName);
        header.addView(detailIcon, new LinearLayout.LayoutParams(dp(40), dp(40)));
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        TextView label = text(app.label, 17, PodUi.TEXT, true);
        label.setAccessibilityHeading(true);
        names.addView(label);
        TextView pkg = text(app.packageName, 12, PodUi.SECONDARY, false);
        pkg.setMaxLines(2);
        names.addView(pkg, margin(3));
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, -2, 1f);
        nameParams.setMarginStart(dp(12));
        header.addView(names, nameParams);
        card.addView(header);
        if (app.protectedSystem) {
            TextView locked = text("Core system app: changes are unavailable.",
                    12, PodUi.WARNING, false);
            card.addView(locked, margin(14));
        }
        card.addView(ruleCard(app, true, false), margin(16));
        card.addView(ruleCard(app, false, false), margin(10));
        return card;
    }

    private View ruleCard(AppEntry app, boolean doze, boolean onPage) {
        RuleBox box = new RuleBox(wide ? 205 : 176);
        box.setTag(doze ? "battery-rule-optimization" : "battery-rule-background");
        box.setPadding(dp(14), dp(10), dp(14), dp(10));
        box.setBackground(onPage ? GlassSurface.panel(this, 12) :
                PodUi.roundRect(PodUi.CONTROL_FILL, PodUi.CONTROL_BORDER, 12, this));
        LinearLayout copy = box.copy;
        TextView title = text(doze ? "Battery optimization" : "Run in background", 14,
                PodUi.TEXT, true);
        copy.addView(title);
        String mode = modeFor(app == null ? "" : app.packageName);
        TextView status = text(doze ? dozeStatus(app) : backgroundStatus(app, true), 13,
                doze ? Boolean.TRUE.equals(app == null ? null : app.exempt) ? PodUi.SUCCESS
                        : Boolean.FALSE.equals(app == null ? null : app.exempt) ? PodUi.WARNING
                        : PodUi.SECONDARY
                        : "ignore".equals(mode) || "deny".equals(mode) ? PodUi.WARNING
                        : "allow".equals(mode) || "default".equals(mode) ? PodUi.SUCCESS
                        : PodUi.SECONDARY, true);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        copy.addView(status, margin(4));
        TextView explanation = text(doze
                ? app == null || app.exempt == null
                        ? "Checking Android's battery optimization setting."
                        : app.exempt
                        ? "Android skips most battery-saving limits for this app. Some limits still apply."
                        : "Android may apply its normal battery-saving limits to this app."
                : "Android default and Allowed both let it run in the background. Restricted stops it.",
                12, PodUi.SECONDARY, false);
        copy.addView(explanation, margin(4));
        if (app == null) return box;
        boolean canChange = backendReady && !app.protectedSystem && !mutating;
        if (doze) {
            boolean exempt = Boolean.TRUE.equals(app.exempt);
            Button action = PodUi.button(this, exempt ? "Restore optimization"
                    : canChange ? "Disable optimization"
                    : app == toolkit && !backendReady ? "Request exemption" : "Connect to change", false, onPage);
            action.setFilterTouchesWhenObscured(true);
            action.setMinHeight(dp(48));
            action.setEnabled(app.exempt != null && (canChange
                    || app == toolkit && !backendReady && !exempt));
            action.setOnClickListener(view -> {
                if (!backendReady) requestOwnExemption();
                else confirmDoze(app, !exempt);
            });
            box.setAction(action);
        } else if (app != toolkit) {
            Button change = PodUi.button(this, "Change rule", false, onPage);
            change.setContentDescription("Change Run in background for " + app.label);
            change.setMinHeight(dp(48));
            change.setEnabled(canChange && modesKnown);
            change.setOnClickListener(view -> showBackgroundChoices(app));
            box.setAction(change);
            if (!backendReady) copy.addView(text("Connect Shizuku or Root to change this rule.",
                    12, PodUi.SECONDARY, false), margin(4));
        } else if (!backendReady || !modesKnown) {
            Button unavailable = PodUi.button(this, backendReady
                    ? "Status unavailable" : "Connect to change", false, onPage);
            unavailable.setEnabled(false);
            unavailable.setMinHeight(dp(48));
            box.setAction(unavailable);
        } else {
            PodUi.Selector selector = new PodUi.Selector(this,
                    "Run in background for " + app.label, index -> {
                String before = modeFor(app.packageName);
                String next = BACKGROUND_VALUES[index];
                if (next.equals(before)) return;
                confirmBackground(app, next);
            });
            selector.setOptions(BACKGROUND_CHOICES);
            selector.setSelectedIndex(backgroundIndex(modeFor(app.packageName)));
            selector.setEnabled(canChange && modesKnown);
            detailSelectors.add(selector);
            box.setAction(selector);
        }
        return box;
    }

    /** Rule text beside its action when the card has room; the action drops below on narrow cards. */
    private final class RuleBox extends LinearLayout {
        final LinearLayout copy;
        private final int actionWidth;
        private View action;
        private Boolean side;

        RuleBox(int actionWidthDp) {
            super(BatteryBackgroundActivity.this);
            actionWidth = dp(actionWidthDp);
            setOrientation(VERTICAL);
            copy = new LinearLayout(BatteryBackgroundActivity.this);
            copy.setOrientation(VERTICAL);
            addView(copy, new LayoutParams(-1, -2));
        }

        void setAction(View view) { action = view; side = null; addView(view, new LayoutParams(-1, -2)); }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            boolean next = action != null && MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED
                    && MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight()
                    >= actionWidth + dp(14 + 190);
            if (action != null && (side == null || side != next)) {
                side = next;
                setOrientation(next ? HORIZONTAL : VERTICAL);
                setGravity(next ? Gravity.CENTER_VERTICAL : Gravity.NO_GRAVITY);
                LayoutParams text = (LayoutParams) copy.getLayoutParams();
                text.width = next ? 0 : -1;
                text.weight = next ? 1f : 0f;
                copy.setLayoutParams(text);
                LayoutParams params = (LayoutParams) action.getLayoutParams();
                params.width = next ? actionWidth : -1;
                params.height = -2;
                params.setMarginStart(next ? dp(14) : 0);
                params.topMargin = next ? 0 : dp(10);
                action.setLayoutParams(params);
            }
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    private void confirmDoze(AppEntry app, boolean exempt) {
        ToolkitDialog.builder(this)
                .setTitle(exempt ? "Disable optimization?" : "Restore optimization?")
                .setMessage("Change the battery optimization rule for " + app.label + " only?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton(exempt ? "Disable" : "Restore", (dialog, which) -> {
                    if (mutating) return;
                    mutating = true; renderToolkit(); renderDetail();
                    java.util.function.Consumer<String> done = result -> {
                        if (isFinishing() || isDestroyed()) return;
                        mutating = false;
                        PowerManager power = getSystemService(PowerManager.class);
                        Boolean actual = null;
                        try { if (power != null) actual = power.isIgnoringBatteryOptimizations(
                                app.packageName); }
                        catch (RuntimeException unavailable) { /* Unknown is not success. */ }
                        app.exempt = actual;
                        boolean verified = actual != null && actual == exempt;
                        Toast.makeText(this, verified ? "Battery rule updated"
                                : "Could not verify the battery change", Toast.LENGTH_LONG).show();
                        renderToolkit(); refreshList(); renderDetail();
                    };
                    if (app == toolkit) bridge.setToolkitBatteryExemption(exempt, done);
                    else bridge.setAppBatteryExemption(app.packageName, exempt, done);
                }).show();
    }

    private void confirmBackground(AppEntry app, String mode) {
        ToolkitDialog.builder(this)
                .setTitle("Change Run in background?")
                .setMessage("Set " + app.label + " to " + backgroundLabel(mode)
                        + "? This changes only whether Android lets it run in the background.")
                .setNegativeButton("Cancel", (dialog, which) -> { renderToolkit(); renderDetail(); })
                .setPositiveButton("Change", (dialog, which) -> {
                    if (mutating) return;
                    mutating = true; renderToolkit(); renderDetail();
                    bridge.setAppBackgroundMode(app.packageName, mode, result -> {
                        if (isFinishing() || isDestroyed()) return;
                        mutating = false;
                        boolean verified = mode.equals(result);
                        if (verified) backgroundModes.put(app.packageName, result);
                        else refreshBackgroundModes();
                        Toast.makeText(this, verified ? "Background rule updated"
                                : "Could not verify the background change", Toast.LENGTH_LONG).show();
                        renderToolkit(); refreshList(); renderDetail();
                    });
                }).show();
    }

    private void showBackgroundChoices(AppEntry app) {
        ToolkitDialog.builder(this)
                .setTitle("Run in background for " + app.label)
                .setSingleChoiceItems(BACKGROUND_CHOICES,
                        backgroundIndex(modeFor(app.packageName)), (dialog, index) -> {
                            dialog.dismiss();
                            String next = BACKGROUND_VALUES[index];
                            if (!next.equals(modeFor(app.packageName)))
                                confirmBackground(app, next);
                        })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void requestOwnExemption() {
        if (toolkit == null || Boolean.TRUE.equals(toolkit.exempt)) return;
        Intent request = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:" + getPackageName()));
        try { ExternalUiScaleRecovery.markExternalLaunch(); startActivity(request); }
        catch (RuntimeException unavailable) {
            Toast.makeText(this, "Android's exemption request is unavailable",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void openApp(AppEntry app) {
        selectedPackage = app.packageName;
        closePopupSilently();
        detailHost = new LinearLayout(this);
        detailHost.setOrientation(LinearLayout.VERTICAL);
        detailHost.addView(detailCard(app), new LinearLayout.LayoutParams(-1, -2));
        ToolkitScrollView scroll = scroll();
        // The dialog focuses this padded scroller when neither rule can take focus.
        scroll.setDefaultFocusHighlightEnabled(false);
        scroll.setPadding(dp(10), dp(10), dp(10), dp(10));
        scroll.setAdaptiveRailPadding(dp(10));
        scroll.addView(detailHost, new ScrollView.LayoutParams(-1, -2));
        // The dialog window matches the owner window; the card is centered in it, wraps its content
        // and is capped to the window height (minus margins) so a tall card scrolls.
        FrameLayout host = new FrameLayout(this) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                ViewGroup.LayoutParams params = scroll.getLayoutParams();
                params.width = Math.max(0, Math.min(MeasureSpec.getSize(widthSpec) - dp(24), dp(620)));
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        host.setPadding(0, dp(16), 0, dp(16));
        host.addView(scroll, new FrameLayout.LayoutParams(dp(620), -2, Gravity.CENTER));
        Dialog dialog = new Dialog(this);
        detailDialog = dialog;
        host.setOnClickListener(view -> dialog.dismiss());  // Tap outside the card closes it.
        host.setFocusable(false);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        dialog.setContentView(host, new ViewGroup.LayoutParams(-1, -1));
        dialog.setOnDismissListener(ignored -> {
            if (detailDialog != dialog) return;
            releaseDetailIcon();
            detailDialog = null; detailHost = null;
            if (isFinishing() || isDestroyed()) return;
            String closed = selectedPackage;
            selectedPackage = null;
            restoreRowFocus(closed);
        });
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            PodUi.immersive(dialog.getWindow().getDecorView());
            dialog.getWindow().setLayout(-1, -1);
        }
    }

    private AppEntry findSelected() {
        if (selectedPackage == null) return null;
        for (AppEntry app : apps) {
            if (selectedPackage.equals(app.packageName)) return app;
        }
        return null;
    }

    private String modeFor(String name) {
        return modesKnown ? backgroundModes.getOrDefault(name, "default") : "unknown";
    }

    private static boolean knownMode(String mode) {
        return "default".equals(mode) || "allow".equals(mode)
                || "ignore".equals(mode) || "deny".equals(mode);
    }

    private static int backgroundIndex(String mode) {
        return "allow".equals(mode) ? 1 : "ignore".equals(mode) || "deny".equals(mode)
                ? 2 : 0;
    }

    private static String backgroundLabel(String mode) {
        return "allow".equals(mode) ? "Allowed" : "ignore".equals(mode)
                || "deny".equals(mode) ? "Restricted" : "Android default";
    }

    /** Yes/No first (Android default allows background running); the detail names the rule. */
    private String backgroundStatus(AppEntry app, boolean detail) {
        if (app == null) return "Checking…";
        String mode = modeFor(app.packageName);
        if ("unknown".equals(mode)) return backendReady ? modesLoading ? "Checking…"
                : "Unknown" : "Connect to check";
        String answer = "ignore".equals(mode) || "deny".equals(mode) ? "No" : "Yes";
        return detail ? answer + " (" + backgroundLabel(mode) + ")" : answer;
    }

    private String dozeStatus(AppEntry app) {
        return app == null || app.exempt == null ? loadingDetails ? "Checking…" : "Unknown"
                : app.exempt ? "Disabled" : "Enabled";
    }

    private LinearLayout panel() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setBackground(PodUi.pageCard(16, this));
        return card;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = PodUi.readingText(this, value, size, color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private void releaseDetailIcon() {
        if (detailIcon != null && icons != null) icons.unbind(detailIcon);
        detailIcon = null;
    }

    private ImageView icon() {
        ImageView view = new ImageView(this);
        view.setContentDescription(null);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        view.setPadding(dp(2), dp(2), dp(2), dp(2));
        return view;
    }

    private int dp(float size) { return PodUi.dp(this, size); }

    private LinearLayout.LayoutParams margin(int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        return params;
    }

    private final class AppRow extends LinearLayout {
        final AppEntry app;
        final ImageView appIcon;
        boolean iconBound;
        final TextView statuses;
        private String inlineStatus = "", stackedStatus = "";
        private boolean stacked;

        AppRow(AppEntry app) {
            super(BatteryBackgroundActivity.this);
            this.app = app;
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(dp(12), dp(6), dp(10), dp(6));
            setMinimumHeight(dp(52));
            setClickable(true);
            setFocusable(true);
            setBackground(GlassSurface.row(BatteryBackgroundActivity.this, 12));  // See-through app rows
            appIcon = icon();
            addView(appIcon, new LinearLayout.LayoutParams(dp(30), dp(30)));
            LinearLayout labels = new LinearLayout(BatteryBackgroundActivity.this);
            labels.setOrientation(VERTICAL);
            TextView name = text(app.label, 14, PodUi.TEXT, true);
            name.setMaxLines(1);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            labels.addView(name);
            statuses = text("", 12, PodUi.SECONDARY, false);
            // Never truncated: both labels sit on one line when they fit, else one per line (see onMeasure).
            labels.addView(statuses, margin(1));
            LinearLayout.LayoutParams labelsParams = new LinearLayout.LayoutParams(0, -2, 1f);
            labelsParams.setMarginStart(dp(10));
            addView(labels, labelsParams);
            TextView arrow = PodUi.text(BatteryBackgroundActivity.this, "›", 22,
                    PodUi.SECONDARY);
            GlassSurface.followRow(arrow, GlassSurface.ROW_ARROW);
            addView(arrow, new LinearLayout.LayoutParams(dp(20), dp(30)));
            setOnClickListener(view -> openApp(app));
            bind();
        }

        void bind() {
            String optimization = "Optimization: " + dozeStatus(app);
            String background = "Run in background: " + backgroundStatus(app, false);
            String next = optimization + "  ·  " + background;
            String description = app.label + ", battery optimization " + dozeStatus(app)
                    + ", run in background " + backgroundStatus(app, true) + ". Open controls.";
            if (next.equals(inlineStatus) && description.equals(getContentDescription())) return;
            inlineStatus = next;
            stackedStatus = optimization + "\n" + background;
            statuses.setText(stacked ? stackedStatus : inlineStatus);
            setContentDescription(description);
        }

        /** Compact single-line status when the column has room; otherwise one label per line. */
        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            if (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED) {
                // Row width minus padding, icon (30 + 10 gap) and arrow (20).
                int room = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight()
                        - dp(30 + 10 + 20);
                boolean next = statuses.getPaint().measureText(inlineStatus) > room;
                if (next != stacked) {
                    stacked = next;
                    statuses.setText(stacked ? stackedStatus : inlineStatus);
                }
            }
            super.onMeasure(widthSpec, heightSpec);
        }
    }
}
