package app.inairos.toolkit;

import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.InstallSourceInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 839 "Accessibility &amp; restricted apps".
 * Installed user apps that offer an Accessibility service or Notification access, in two sections by what Android
 * reports for each: Restricted (deny / ignore) and Not restricted (allow, or never set); one list while that can't be
 * read. Android restricts by how an app was installed (opening an APK file), not by which store it came from; on INAIR
 * an adb install at "default" (Toolkit itself) can turn its service on. Each row names its install source. Each
 * service has its own on / off switch, switched through
 * Shizuku or Root (INAIR's settings can't open one service's page for Toolkit, and warn "restricted" without a way to
 * allow); accessibility services can be kept running; Allow sets Android's restricted-settings switch to allowed (what
 * the missing app-info menu does). 1 / 2 / 3 columns per section (ColumnGrid), search and filter.
 */
public class RestrictedSettingsActivity extends ToolkitActivity {
    static final String TITLE = "Accessibility & restricted apps";
    static final String INTRO = "Turn an app’s accessibility services on or off with Shizuku or Root. Apps that support notification access also show a switch here. "
            + "Only turn on apps you trust: they can see your screen or read your notifications.";
    static final String RESTRICTED_NOTE = "Android blocks turning these on until you allow them. It does this for apps "
            + "installed by opening an APK file, whichever website or app the file came from. Apps installed by an app "
            + "store or with adb usually aren't restricted.";
    /** Under a restricted app's services while one is off: they turn on only after Allow, as in Android's settings. */
    static final String ALLOW_FIRST = "Allow restricted settings first to turn these on.";
    static final String KEEP_RUNNING_PAUSED = "Keep running paused: it kept being switched off. Turn it off and on here to try again.";
    static final String KEEP_RUNNING_RESTRICTED = "Keep running paused: Android restricts this app. Allow restricted settings first.";
    /** Source line when Android recorded no installer: usually adb, or a Shizuku / Root install (short: one line on a narrow card). */
    static final String NO_INSTALLER = "No installer recorded (adb, Shizuku or Root)";
    private static final String[] FILTER_LABELS = {"All", "Turned on", "Needs Allow"};
    private static final int FILTER_ALL = 0, FILTER_ON = 1, FILTER_ALLOW = 2;
    /** Installers named as app stores on a row's source line, with their icon (this decides nothing about Allow). */
    static final String[] STORE_INSTALLERS = {"com.android.vending", "com.duoping.app.appstore"};
    static final int UNKNOWN = RestrictedSettingsCommand.STATE_UNKNOWN, RESTRICTED = RestrictedSettingsCommand.STATE_RESTRICTED,
            ALLOWED = RestrictedSettingsCommand.STATE_ALLOWED, NOT_RESTRICTED = RestrictedSettingsCommand.STATE_NOT_RESTRICTED;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<App> apps = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();
    private final Map<String, String> modes = new HashMap<>();
    private PrivilegeBridge bridge;
    private AppIconLoader icons;
    private ColumnGrid restrictedHost, openHost;
    private TextView summary, empty, restrictedHeading, openHeading, restrictedNote;
    private LinearLayout setupCard;
    private PodUi.Selector filterSelector;
    private EditText search;
    private String query = "";
    private String enabledServices = "", enabledListeners = "";
    /** Accessibility services Android is running now (on in settings is not the same as running). */
    private final java.util.Set<String> runningServices = new java.util.HashSet<>();
    private boolean runningKnown;
    private int filterIndex = FILTER_ALL;
    private boolean modesKnown, statesKnown, loading, appsLoaded, appsFailed, busy;
    private LinearLayout embeddedAccess;
    private String embeddedPackage;

    static final class Service {
        final String component, label;
        final boolean listener;
        Service(String component, String label, boolean listener) { this.component = component; this.label = label; this.listener = listener; }
    }

    static final class App {
        final String packageName, label, source, storeInstaller;
        final List<Service> services = new ArrayList<>();
        App(String packageName, String label, String source, String storeInstaller) {
            this.packageName = packageName; this.label = label; this.source = source; this.storeInstaller = storeInstaller;
        }
        boolean fromStore() { return storeInstaller != null; }
        boolean hasAccessibility() { for (Service s : services) if (!s.listener) return true; return false; }
        boolean hasListener() { for (Service s : services) if (s.listener) return true; return false; }
    }

    static boolean storeInstaller(String installer) {
        if (installer == null) return false;
        for (String store : STORE_INSTALLERS) if (store.equals(installer)) return true;
        return false;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        bridge = PrivilegeBridge.get(this);
        icons = new AppIconLoader(this);
        if (embedsAppAccess()) {
            loadApps();
            return;
        }
        setContentView(build());
        PodUi.immersive(getWindow().getDecorView());
        // Opened for one app from the main page's app search card: search for that app's name.
        String preset = getIntent().getStringExtra(AppDrawerActivity.EXTRA_APP_SEARCH);
        if (state == null && preset != null && !preset.isEmpty()) {
            search.setText(preset);
            search.setSelection(search.length());
        }
        loadApps();
    }

    @Override protected void onResume() {
        super.onResume();
        if (!embedsAppAccess() || embeddedAccess != null) refreshStates();
    }

    protected boolean embedsAppAccess() { return false; }

    final void bindAppIcon(ImageView view, String packageName) {
        icons.bind(view, packageName);
    }

    final void bindAppIcon(PodUi.Selector selector, String packageName) {
        selector.bindAppIcon(icons, packageName);
    }

    final void bindInlineAppIcon(TextView view, String pkg, String label, int offset) {
        icons.bindInline(view, pkg, label, offset, PodUi.dp(this, 20), PodUi.dp(this, 6));
    }

    final void showAppAccess(LinearLayout host, String pkg) {
        embeddedAccess = host;
        embeddedPackage = pkg;
        renderApps();
        if (host != null && !statesKnown) refreshStates();
    }

    final List<LauncherAppPicker.App> appAccessChoices() {
        List<LauncherAppPicker.App> choices = new ArrayList<>();
        for (App app : apps) choices.add(new LauncherAppPicker.App(app.packageName, app.label));
        return choices;
    }

    @Override protected void onDestroy() {
        if (icons != null) icons.close();
        super.onDestroy();
    }

    static int stateFor(boolean known, String mode) { return RestrictedSettingsCommand.state(known, mode); }

    // ---- layout -------------------------------------------------------------------------------------------
    private View build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(PodUi.pageBackground(this));
        int inset = PodUi.windowClass(this) == PodUi.WindowClass.PORTRAIT ? 16 : 24;

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(inset), dp(12), dp(inset), dp(10));
        header.setBackgroundColor(PodUi.SURFACE_RAISED);
        Button back = PodUi.backButton(this);
        back.setOnClickListener(v -> onBackPressed());
        header.addView(back, PodUi.backLayout(this));
        TextView title = PodUi.readingText(this, TITLE, 20, PodUi.TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setMaxLines(2);
        title.setMinHeight(dp(46));
        title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(PodUi.pageHeader(this, header, back, title,
                "Turn other apps' accessibility services and notification access on or off"), new LinearLayout.LayoutParams(-1, -2));

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.VERTICAL);
        tools.setPadding(dp(inset), dp(2), dp(inset), dp(4));  // The list starts close below the search
        // No band; the search sits on the page like the Clear top bar above it.
        summary = PodUi.text(this, "", 12, PodUi.SECONDARY);
        summary.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        summary.setMinHeight(dp(28));
        summary.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        summary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        tools.addView(summary, new LinearLayout.LayoutParams(-1, -2));
        search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("Search apps by name...");
        search.setHintTextColor(PodUi.SECONDARY);
        search.setTextColor(PodUi.TEXT);
        search.setTextSize(TypedValue.COMPLEX_UNIT_PX, 14f * PodUi.scale(this));
        search.setBackground(PodUi.interactiveRect(PodUi.CONTROL_FILL, PodUi.CONTROL_BORDER, 14, this));
        search.setPadding(dp(14), 0, dp(14), 0);
        SearchImeSupport.configure(search, EditorInfo.IME_ACTION_DONE);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                query = s == null ? "" : s.toString().trim().toLowerCase(Locale.ROOT);
                refresh();
            }
            @Override public void afterTextChanged(Editable value) {}
        });
        filterSelector = new PodUi.Selector(this, "Show apps", index -> { filterIndex = index; refresh(); });
        filterSelector.setOptions(FILTER_LABELS);
        LinearLayout.LayoutParams searchRow = new LinearLayout.LayoutParams(-1, -2);
        tools.addView(new PodUi.SearchFilterRow(this, search, filterSelector), searchRow);
        root.addView(tools, new LinearLayout.LayoutParams(-1, -2));

        ToolkitScrollView scroll = new ToolkitScrollView(this);
        scroll.setAdaptiveRailGutter(true);
        scroll.setPalette(PodUi.BG, PodUi.BORDER, PodUi.BLUE);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setScrollbarFadingEnabled(false);
        LinearLayout listHeader = new LinearLayout(this);
        listHeader.setOrientation(LinearLayout.VERTICAL);
        listHeader.setPadding(dp(inset), dp(4), dp(inset), 0);
        LinearLayout intro = new LinearLayout(this);
        intro.setOrientation(LinearLayout.VERTICAL);
        intro.setPadding(dp(16), dp(14), dp(16), dp(14));
        intro.setBackground(PodUi.pageCard(16, this));
        TextView introTitle = PodUi.readingText(this, "Turn services on from here", 15, PodUi.TEXT);
        introTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        introTitle.setAccessibilityHeading(true);
        intro.addView(introTitle, new LinearLayout.LayoutParams(-1, -2));
        // Shorter; Allow and Keep running explain themselves in their dialog and checkbox.
        intro.addView(PodUi.readingText(this, INTRO, 12, PodUi.SECONDARY), rowParams(5));
        listHeader.addView(intro, new LinearLayout.LayoutParams(-1, -2));
        setupCard = PrivilegedSetupGate.card(this, "Toolkit reads and changes these settings with Shizuku or Root.");
        LinearLayout.LayoutParams setupParams = new LinearLayout.LayoutParams(-1, -2);
        setupParams.topMargin = dp(10);
        listHeader.addView(setupCard, setupParams);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(inset), 0, dp(inset), dp(28));
        empty = PodUi.readingText(this, "", 13, PodUi.SECONDARY);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(0, dp(24), 0, dp(24));
        content.addView(empty, new LinearLayout.LayoutParams(-1, -2));
        restrictedHeading = heading(content, 14);
        restrictedNote = PodUi.readingText(this, RESTRICTED_NOTE, 12, PodUi.SECONDARY);
        LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(-1, -2);
        noteParams.bottomMargin = dp(6);
        content.addView(restrictedNote, noteParams);
        restrictedHost = new ColumnGrid(this);
        content.addView(restrictedHost, new LinearLayout.LayoutParams(-1, -2));
        openHeading = heading(content, 22);
        openHost = new ColumnGrid(this);
        content.addView(openHost, new LinearLayout.LayoutParams(-1, -2));
        SearchImeSupport.collapseAboveResults(search, scroll, intro, summary, restrictedHeading);
        PinnedHeaderScroll pinned = new PinnedHeaderScroll(this, listHeader, content, scroll);
        pinned.reserve(dp(27));
        root.addView(pinned, new LinearLayout.LayoutParams(-1, 0, 1f));
        SearchKeyboard.wrapContents(root, search);
        return root;
    }

    private TextView heading(LinearLayout parent, int top) {
        TextView view = PodUi.readingText(this, "", 15, PodUi.TEXT);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setAccessibilityHeading(true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        params.bottomMargin = dp(4);
        parent.addView(view, params);
        return view;
    }

    // ---- data ---------------------------------------------------------------------------------------------
    private void loadApps() {
        Thread worker = new Thread(() -> {
            List<App> found = new ArrayList<>();
            boolean failed = false;
            try {
                found = findApps();
            } catch (RuntimeException unavailable) {
                failed = true;
            }
            List<App> result = found;
            boolean error = failed;
            main.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                apps.clear();
                apps.addAll(result);
                appsLoaded = true;
                appsFailed = error;
                renderApps();
            });
        }, "accessibility-apps");
        worker.setDaemon(true);
        worker.start();
    }

    private List<App> findApps() {
        PackageManager manager = getPackageManager();
        Map<String, App> byPackage = new LinkedHashMap<>();
        collect(manager, RestrictedSettingsCommand.ACCESSIBILITY_SERVICE, "android.permission.BIND_ACCESSIBILITY_SERVICE", false, byPackage);
        collect(manager, RestrictedSettingsCommand.NOTIFICATION_LISTENER, "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE", true, byPackage);
        List<App> result = new ArrayList<>();
        for (App app : byPackage.values()) if (!app.services.isEmpty()) result.add(app);
        result.sort((a, b) -> a.label.compareToIgnoreCase(b.label));
        return result;
    }

    private void collect(PackageManager manager, String action, String permission, boolean listener, Map<String, App> byPackage) {
        for (ResolveInfo info : manager.queryIntentServices(new Intent(action), PackageManager.MATCH_ALL)) {
            if (info.serviceInfo == null || info.serviceInfo.packageName == null || info.serviceInfo.name == null) continue;
            if (!permission.equals(info.serviceInfo.permission)) continue;
            String name = info.serviceInfo.packageName;
            if (getPackageName().equals(name) || !BatteryAppCommand.validPackage(name)) continue;
            App app = byPackage.get(name);
            if (app == null) {
                try {
                    ApplicationInfo appInfo = manager.getApplicationInfo(name, 0);
                    // Preinstalled apps are never restricted and are not switched from here.
                    if ((appInfo.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0) continue;
                    String[] source = source(manager, name);
                    app = new App(name, String.valueOf(manager.getApplicationLabel(appInfo)), source[0], source[1]);
                    byPackage.put(name, app);
                } catch (PackageManager.NameNotFoundException gone) {
                    continue;
                }
            }
            String component = AccessServiceList.normalize(name + "/" + info.serviceInfo.name);
            if (component == null) continue;
            CharSequence label = info.loadLabel(manager);
            String text = label == null || label.toString().trim().isEmpty() ? app.label : label.toString().trim();
            app.services.add(new Service(component, text, listener));
        }
    }

    /** {display text, store installer package or null}: a file, an app store, another installer, or not recorded. */
    private static String[] source(PackageManager manager, String name) {
        try {
            String installer;
            int kind = -1;
            if (Build.VERSION.SDK_INT >= 30) {
                InstallSourceInfo info = manager.getInstallSourceInfo(name);
                if (Build.VERSION.SDK_INT >= 33) kind = info.getPackageSource();
                installer = info.getInstallingPackageName();
            } else {
                @SuppressWarnings("deprecation") String legacy = manager.getInstallerPackageName(name);
                installer = legacy;
            }
            boolean store = storeInstaller(installer)
                    || Build.VERSION.SDK_INT >= 33 && kind == PackageInstaller.PACKAGE_SOURCE_STORE && installer != null;
            if (store) return new String[]{"From " + label(manager, installer), installer};
            if (kind == PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE || kind == PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)
                return new String[]{"Installed from a file", null};
            if (installer != null && !installer.isEmpty()) return new String[]{"Installed by " + label(manager, installer), null};
        } catch (Exception unavailable) {
            // Fall through: not recorded.
        }
        return new String[]{NO_INSTALLER, null};
    }

    private static String label(PackageManager manager, String pkg) {
        try {
            return String.valueOf(manager.getApplicationLabel(manager.getApplicationInfo(pkg, 0)));
        } catch (PackageManager.NameNotFoundException gone) {
            return "another app";
        }
    }

    /** Restricted-settings modes and the enabled services / listeners, both through the helper. */
    private void refreshStates() {
        if (loading) return;
        boolean ready = PrivilegedSetupGate.ready(this);
        if (setupCard != null) setupCard.setVisibility(ready ? View.GONE : View.VISIBLE);
        if (!ready) {
            modesKnown = statesKnown = false;
            modes.clear();
            renderApps(); // back to one list: which apps are restricted can't be read
            return;
        }
        loading = true;
        refresh();
        bridge.getRestrictedSettingsModes(result -> {
            if (isFinishing() || isDestroyed()) return;
            modes.clear();
            modesKnown = result != null && !"unknown".equals(result) && !"unavailable".equals(result);
            if (modesKnown) {
                for (String line : result.split("\\R")) {
                    String[] parts = line.split("\\t", 2);
                    if (parts.length == 2 && BatteryAppCommand.validPackage(parts[1])
                            && RestrictedSettingsCommand.knownMode(parts[0])) modes.put(parts[1], parts[0]);
                }
            }
            bridge.getAccessibilityAccessStates(states -> {
                if (isFinishing() || isDestroyed()) return;
                loading = false;
                statesKnown = parseStates(states);
                readRunningServices();
                if (setupCard != null) setupCard.setVisibility(
                        PrivilegedSetupGate.ready(this) ? View.GONE : View.VISIBLE);
                renderApps();
            });
        });
    }

    private boolean parseStates(String states) {
        if (states == null || "unknown".equals(states) || "unavailable".equals(states)) return false;
        String services = null, listeners = null;
        for (String line : states.split("\\R")) {
            if (line.startsWith("A\t")) services = line.substring(2);
            else if (line.startsWith("N\t")) listeners = line.substring(2);
        }
        if (services == null || listeners == null) return false;
        enabledServices = services;
        enabledListeners = listeners;
        return true;
    }

    /** Read in the app (public API), no helper needed. */
    private void readRunningServices() {
        runningServices.clear();
        try {
            android.view.accessibility.AccessibilityManager manager = getSystemService(android.view.accessibility.AccessibilityManager.class);
            for (android.accessibilityservice.AccessibilityServiceInfo info : manager.getEnabledAccessibilityServiceList(
                    android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)) {
                String normal = AccessServiceList.normalize(info.getId());
                if (normal != null) runningServices.add(normal);
            }
            runningKnown = true;
        } catch (RuntimeException unavailable) {
            runningKnown = false;
        }
    }

    /** On in Android's settings, but Android isn't running it (on INAIR: its app was stopped). */
    private boolean onButIdle(Service service) {
        return !service.listener && runningKnown && isOn(service)
                && !runningServices.contains(AccessServiceList.normalize(service.component));
    }

    /**
     * Opens the app (so its process runs), then switches its kept services off and on once each so Android
     * connects them. One "Open app" button per app.
     */
    private void openAndReconnect(App app, List<Service> services) {
        if (!helperReady() || busy || services.isEmpty()) return;
        Intent launch = getPackageManager().getLaunchIntentForPackage(app.packageName);
        if (launch == null) { Toast.makeText(this, app.label + " can't be opened from here", Toast.LENGTH_SHORT).show(); return; }
        try {
            startActivity(launch);
        } catch (RuntimeException failed) {
            Toast.makeText(this, "Could not open " + app.label, Toast.LENGTH_SHORT).show();
            return;
        }
        busy = true;
        refresh();
        main.postDelayed(() -> reconnectNext(services, 0), 3_000L);
    }

    /** One at a time (the helper takes one change at a time). */
    private void reconnectNext(List<Service> services, int index) {
        if (isFinishing() || isDestroyed()) return;
        if (index >= services.size()) { busy = false; refreshStates(); return; }
        bridge.restartAccessibilityService(services.get(index).component, result -> {
            if (isFinishing() || isDestroyed()) return;
            if (!AccessibilityAccessCommand.ON.equals(result)) { busy = false; failed(result); refreshStates(); return; }
            reconnectNext(services, index + 1);
        });
    }

    private int stateOf(App app) { return stateFor(modesKnown, modes.get(app.packageName)); }
    private boolean isOn(Service service) {
        return statesKnown && AccessServiceList.contains(service.listener ? enabledListeners : enabledServices, service.component);
    }
    private int onCount(App app) { int n = 0; for (Service s : app.services) if (isOn(s)) n++; return n; }
    /**
     * Allow only where Android blocks the app (deny / ignore). Never set ("default") is not restricted: Toolkit, an adb
     * install at default, turns its own accessibility service on through INAIR's page.
     */
    private boolean needsAllow(App app) { return stateOf(app) == RESTRICTED; }
    /** Pure: a service switch works with the helper ready and states read; a restricted app's only to turn it off. */
    static boolean switchUsable(boolean ready, boolean statesKnown, boolean busy, boolean on, boolean restricted) {
        return ready && statesKnown && !busy && (on || !restricted);
    }
    /** Which section: Restricted (true) or Not restricted; one list (Restricted's host) while modes are unknown. */
    private boolean inRestrictedSection(App app) { return !modesKnown || needsAllow(app); }

    // ---- list ---------------------------------------------------------------------------------------------
    private void renderApps() {
        if (embedsAppAccess()) {
            rows.clear();
            if (embeddedAccess == null) return;
            embeddedAccess.removeAllViews();
            for (App app : apps) {
                if (!app.packageName.equals(embeddedPackage)) continue;
                Row row = new Row(app);
                rows.add(row);
                embeddedAccess.addView(row, new LinearLayout.LayoutParams(-1, -2));
            }
            if (rows.isEmpty()) {
                String message = !appsLoaded ? "Checking app access…"
                        : appsFailed ? "Could not load app access."
                        : "This app has no supported accessibility or notification service.";
                embeddedAccess.addView(PodUi.readingText(this, message, 14, PodUi.SECONDARY));
            } else if (!PrivilegedSetupGate.ready(this)) {
                Button setup = PodUi.button(this, "Set up Shizuku or Root", false);
                setup.setOnClickListener(view -> PrivilegedSetupGate.show(this, TITLE));
                embeddedAccess.addView(setup);
            }
            refresh();
            return;
        }
        restrictedHost.removeAllViews();
        openHost.removeAllViews();
        rows.clear();
        List<App> ordered = new ArrayList<>(apps);
        ordered.sort((a, b) -> a.label.compareToIgnoreCase(b.label));
        for (App app : ordered) {
            Row row = new Row(app);
            rows.add(row);
            (inRestrictedSection(app) ? restrictedHost : openHost).addView(row, new ViewGroup.LayoutParams(-1, -2));
        }
        refresh();
    }

    private void refresh() {
        if (embedsAppAccess()) {
            for (Row row : rows) row.bind();
            return;
        }
        if (restrictedHost == null) return;
        int restricted = 0, open = 0, servicesOn = 0, allowNeeded = 0;
        for (Row row : rows) {
            App app = row.app;
            int on = onCount(app);
            servicesOn += on;
            if (needsAllow(app)) allowNeeded++;
            boolean matchesFilter = filterIndex == FILTER_ALL || filterIndex == FILTER_ON && on > 0
                    || filterIndex == FILTER_ALLOW && needsAllow(app);
            boolean show = matchesFilter && WidgetPickerSearch.matches(app.label, query);
            row.setVisibility(show ? View.VISIBLE : View.GONE);
            row.bind();
            if (show) { if (row.getParent() == openHost) open++; else restricted++; }
        }
        filterSelector.setSelectedIndex(filterIndex);
        boolean ready = PrivilegedSetupGate.ready(this);
        summary.setText(!ready ? "Needs Shizuku or Root"
                : loading ? "Checking apps…"
                : !statesKnown ? "Could not read accessibility settings. Try again."
                : (servicesOn == 1 ? "1 service on" : servicesOn + " services on")
                        + (modesKnown && allowNeeded > 0 ? " · " + allowNeeded + (allowNeeded == 1 ? " app needs" : " apps need") + " Allow" : ""));
        summary.setTextColor(!ready ? PodUi.WARNING : PodUi.SECONDARY);
        boolean listed = appsLoaded && !appsFailed;
        // Two sections once Android's modes are read (renderApps runs whenever they change), else one list.
        boolean split = modesKnown;
        restrictedHeading.setText((split ? "Restricted" : "Apps") + (listed ? " · " + restricted : ""));
        openHeading.setText("Not restricted" + (listed ? " · " + open : ""));
        restrictedHeading.setVisibility(listed && restricted > 0 ? View.VISIBLE : View.GONE);
        openHeading.setVisibility(listed && split && open > 0 ? View.VISIBLE : View.GONE);
        restrictedNote.setVisibility(listed && split && restricted > 0 ? View.VISIBLE : View.GONE);
        int visible = restricted + open;
        empty.setVisibility(visible == 0 ? View.VISIBLE : View.GONE);
        if (!appsLoaded) empty.setText("Loading apps…");
        else if (appsFailed) empty.setText("Could not load apps.");
        else if (apps.isEmpty()) empty.setText("No installed apps offer an accessibility service or notification access.");
        else empty.setText(query.isEmpty() ? "No apps in this filter" : "No apps match your search in this filter");
    }

    // ---- actions ------------------------------------------------------------------------------------------
    private boolean helperReady() {
        if (PrivilegedSetupGate.ready(this)) return true;
        PrivilegedSetupGate.show(this, TITLE);
        return false;
    }

    private void confirmAllow(App app) {
        if (!helperReady()) return;
        ToolkitDialog.builder(this)
                .setTitle("Allow restricted settings for " + app.label + "?")
                .setMessage("Android's settings (INAIR's Accessibility page too) will then let you turn on its services. "
                        + "An accessibility service can see everything on screen and act for you, and notification access "
                        + "can read your notifications. Only allow apps you trust.")
                .setPositiveButton("Allow", (d, w) -> changeMode(app, RestrictedSettingsCommand.ALLOW))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void confirmRestrict(App app) {
        if (!helperReady()) return;
        ToolkitDialog.builder(this)
                .setTitle("Restrict " + app.label + " again?")
                .setMessage("Android's settings will block turning on its services again. Anything already on stays on "
                        + "until you turn it off.")
                .setPositiveButton("Restrict", (d, w) -> changeMode(app, RestrictedSettingsCommand.DENY))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void changeMode(App app, String mode) {
        if (busy) return;
        busy = true;
        refresh();
        bridge.setRestrictedSettingsMode(app.packageName, mode, result -> {
            if (isFinishing() || isDestroyed()) return;
            busy = false;
            boolean verified = mode.equals(result);
            if (verified) { modes.put(app.packageName, mode); renderApps(); } // the row moves to its new section
            else if (RestrictedSettingsCommand.knownMode(result)) {
                // Android's mode changed since the page read it, so nothing was changed: show it as it is now.
                modes.put(app.packageName, result);
                renderApps();
                Toast.makeText(this, app.label + " had already changed. Showing it as it is now.", Toast.LENGTH_LONG).show();
                refreshStates();
                return;
            }
            else refresh();
            if (!verified) { failed(result); refreshStates(); return; }
            Toast.makeText(this, RestrictedSettingsCommand.ALLOW.equals(mode) ? app.label + " allowed"
                    : app.label + " is restricted again", Toast.LENGTH_SHORT).show();
        });
    }

    /** A switch was flipped: confirm turning on, then change it through the helper; the switch follows the result. */
    private void requestSwitch(App app, Service service, boolean on) {
        if (!helperReady() || busy) { refresh(); return; }
        if (!on) { applySwitch(app, service, false); return; }
        String what = service.listener ? "notification access" : "its accessibility service \"" + service.label + "\"";
        ToolkitDialog.builder(this)
                .setTitle("Turn on " + (service.listener ? "notification access" : "accessibility") + " for " + app.label + "?")
                .setMessage("This turns on " + what + ". " + (service.listener
                        ? "It will be able to read all your notifications."
                        : "It will be able to see everything on your screen and act for you.")
                        + " Only turn this on for apps you trust.")
                .setPositiveButton("Turn on", (d, w) -> applySwitch(app, service, true))
                .setNegativeButton("Cancel", (d, w) -> refresh())
                .setOnCancelListener(d -> refresh())
                .show();
    }

    private void applySwitch(App app, Service service, boolean on) {
        busy = true;
        refresh();
        java.util.function.Consumer<String> done = result -> {
            if (isFinishing() || isDestroyed()) return;
            busy = false;
            boolean verified = (on ? AccessibilityAccessCommand.ON : AccessibilityAccessCommand.OFF).equals(result);
            if (!verified) failed(result);
            if (!service.listener) {
                if (!on && verified) AppPreferences.setAccessibilityKeepRunning(this, service.component, false);
                AccessibilityKeepRunning.changed(this, service.component);
            }
            refreshStates();
            // Android takes a moment to start a service it was just given; look again before saying "not running".
            if (on && verified && !service.listener) main.postDelayed(() -> { if (!isFinishing() && !isDestroyed()) refreshStates(); }, 2_500L);
        };
        if (service.listener) bridge.setNotificationListenerEnabled(service.component, on, done);
        else bridge.setAccessibilityServiceEnabled(service.component, on, done);
    }

    private void setKeepRunning(Service service, boolean keep) {
        AppPreferences.setAccessibilityKeepRunning(this, service.component, keep);
        AccessibilityKeepRunning.changed(this, service.component);
        refresh();
    }

    private void failed(String result) {
        Toast.makeText(this, "busy".equals(result) ? "Another change is still running"
                : "unavailable".equals(result) ? "Toolkit can't change this app"
                : AccessibilityAccessCommand.RESTRICTED.equals(result) ? "Android restricts this app. Allow restricted settings first."
                : "Could not confirm the change", Toast.LENGTH_LONG).show();
    }

    // ---- row ----------------------------------------------------------------------------------------------
    private final class Row extends LinearLayout {
        final App app;
        final TextView status, allowFirst;
        final Button allow, restrict;
        final List<Switch> switches = new ArrayList<>();
        final Map<Switch, Service> serviceOf = new HashMap<>();
        final Map<String, CheckBox> keepBoxes = new HashMap<>();
        final Map<String, TextView> pausedNotes = new HashMap<>();
        final Button openApp;
        final LinearLayout actions;
        boolean binding;

        Row(App app) {
            super(RestrictedSettingsActivity.this);
            this.app = app;
            setOrientation(VERTICAL);
            setPadding(dp(12), dp(8), dp(12), dp(10));
            setBackground(GlassSurface.panel(RestrictedSettingsActivity.this, 14));  // See-through app rows
            LinearLayout head = new LinearLayout(RestrictedSettingsActivity.this);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.setMinimumHeight(dp(48));
            ImageView icon = new ImageView(RestrictedSettingsActivity.this);
            icons.bind(icon, app.packageName);
            icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            head.addView(icon, new LinearLayout.LayoutParams(dp(38), dp(38)));
            LinearLayout labels = new LinearLayout(RestrictedSettingsActivity.this);
            labels.setOrientation(VERTICAL);
            labels.setPadding(dp(12), 0, dp(8), 0);
            TextView name = PodUi.readingText(RestrictedSettingsActivity.this, app.label, 14, PodUi.TEXT);
            name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            labels.addView(name, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout sourceLine = new LinearLayout(RestrictedSettingsActivity.this);
            sourceLine.setGravity(Gravity.CENTER_VERTICAL);
            if (app.fromStore()) {
                // The store's own installed icon (nothing bundled).
                ImageView store = new ImageView(RestrictedSettingsActivity.this);
                icons.bind(store, app.storeInstaller);
                store.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                LinearLayout.LayoutParams storeParams = new LinearLayout.LayoutParams(dp(16), dp(16));
                storeParams.rightMargin = dp(6);
                sourceLine.addView(store, storeParams);
            }
            sourceLine.addView(PodUi.readingText(RestrictedSettingsActivity.this, app.source, 12, PodUi.SECONDARY),
                    new LinearLayout.LayoutParams(0, -2, 1f));
            labels.addView(sourceLine, new LinearLayout.LayoutParams(-1, -2));
            status = PodUi.readingText(RestrictedSettingsActivity.this, "", 12, PodUi.SECONDARY);
            status.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            labels.addView(status, rowParams(2));
            head.addView(labels, new LinearLayout.LayoutParams(0, -2, 1f));
            addView(head, new LinearLayout.LayoutParams(-1, -2));

            for (Service service : app.services) {
                Switch control = new Switch(RestrictedSettingsActivity.this);
                control.setText((service.listener ? "Notification access" : "Accessibility") + " · " + service.label);
                PodUi.styleSwitch(control);
                control.setMinHeight(dp(44));
                PodUi.hoverSelf(control);  // Hover
                control.setTextSize(TypedValue.COMPLEX_UNIT_PX, 13f * PodUi.scale(RestrictedSettingsActivity.this));
                control.setContentDescription((service.listener ? "Notification access for " : "Accessibility service ")
                        + service.label + ", " + app.label);
                control.setOnCheckedChangeListener((view, checked) -> { if (!binding) requestSwitch(app, service, checked); });
                switches.add(control);
                serviceOf.put(control, service);
                addView(control, rowParams(4));
                if (!service.listener) {
                    // No "not running" line; "Open app" sits in the action row below.
                    CheckBox keep = new CheckBox(RestrictedSettingsActivity.this);
                    keep.setText("Keep running (turn it back on when it's switched off)");
                    keep.setTextSize(TypedValue.COMPLEX_UNIT_PX, 12f * PodUi.scale(RestrictedSettingsActivity.this));
                    keep.setTextColor(PodUi.SECONDARY);
                    keep.setMinHeight(dp(40));
                    PodUi.hoverSelf(keep);  // Hover
                    keep.setButtonTintList(new ColorStateList(
                            new int[][]{{-android.R.attr.state_enabled}, {android.R.attr.state_checked}, {}},
                            new int[]{PodUi.DISABLED_TEXT, PodUi.ACTIVE, PodUi.SECONDARY}));
                    keep.setContentDescription("Keep " + service.label + " running");
                    keep.setOnCheckedChangeListener((view, checked) -> { if (!binding) setKeepRunning(service, checked); });
                    keepBoxes.put(service.component, keep);
                    LinearLayout.LayoutParams keepParams = rowParams(0);
                    keepParams.leftMargin = dp(8);
                    addView(keep, keepParams);
                    TextView pausedNote = PodUi.readingText(RestrictedSettingsActivity.this, KEEP_RUNNING_PAUSED, 12, PodUi.WARNING);
                    pausedNotes.put(service.component, pausedNote);
                    LinearLayout.LayoutParams noteParams = rowParams(0);
                    noteParams.leftMargin = dp(8);
                    addView(pausedNote, noteParams);
                }
            }
            allowFirst = PodUi.readingText(RestrictedSettingsActivity.this, ALLOW_FIRST, 12, PodUi.SECONDARY);
            addView(allowFirst, rowParams(4));
            allow = PodUi.button(RestrictedSettingsActivity.this, "Allow restricted settings", true);
            allow.setContentDescription("Allow restricted settings for " + app.label);
            allow.setOnClickListener(v -> confirmAllow(app));
            restrict = PodUi.pageButton(RestrictedSettingsActivity.this, "Restrict again", false);
            restrict.setContentDescription("Restrict " + app.label + " again");
            restrict.setOnClickListener(v -> confirmRestrict(app));
            // One compact row: Allow / Restrict again on the left, "Open app" on the right (shown when a
            // kept accessibility service is on but its app is stopped); visible buttons share the width.
            openApp = PodUi.pageButton(RestrictedSettingsActivity.this, "Open app", false);
            openApp.setContentDescription("Open " + app.label + " and reconnect its accessibility service");
            openApp.setOnClickListener(v -> openAndReconnect(app, idleKeptServices()));
            actions = new LinearLayout(RestrictedSettingsActivity.this);
            actions.setOrientation(HORIZONTAL);
            for (Button button : new Button[]{allow, restrict, openApp}) {
                LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(0, dp(44), 1f);
                actionParams.leftMargin = button == allow ? 0 : dp(8);
                actions.addView(button, actionParams);
            }
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
            rowParams.topMargin = dp(6);
            addView(actions, rowParams);
            bind();
        }

        /** The app's accessibility services that are kept running, on in settings, but not running. */
        List<Service> idleKeptServices() {
            Set<String> keep = AppPreferences.getAccessibilityKeepRunning(RestrictedSettingsActivity.this);
            List<Service> out = new ArrayList<>();
            for (Service service : app.services) if (onButIdle(service) && keep.contains(service.component)) out.add(service);
            return out;
        }

        void bind() {
            binding = true;
            int state = stateOf(app);
            boolean ready = PrivilegedSetupGate.ready(RestrictedSettingsActivity.this);
            status.setText(!modesKnown ? (ready ? "" : "Needs Shizuku or Root")
                    : state == RESTRICTED ? "Restricted by Android"
                    : state == ALLOWED ? "Restricted settings allowed"
                    : "Not restricted");
            status.setVisibility(status.getText().length() == 0 ? GONE : VISIBLE);
            status.setTextColor(state == RESTRICTED ? PodUi.WARNING : state == ALLOWED ? PodUi.SUCCESS : PodUi.SECONDARY);
            Set<String> keep = AppPreferences.getAccessibilityKeepRunning(RestrictedSettingsActivity.this);
            // Like Android's own settings: a restricted app's services can be turned off, but on only after Allow.
            boolean blocked = modesKnown && needsAllow(app);
            boolean anyBlocked = false;
            for (Switch control : switches) {
                Service service = serviceOf.get(control);
                boolean on = isOn(service);
                control.setChecked(on);
                control.setEnabled(switchUsable(ready, statesKnown, busy, on, blocked));
                anyBlocked |= blocked && !on;
                if (!service.listener) {
                    CheckBox box = keepBoxes.get(service.component);
                    box.setChecked(keep.contains(service.component));
                    box.setVisibility(on || keep.contains(service.component) ? VISIBLE : GONE);
                    box.setEnabled(ready && !busy);
                    TextView pausedNote = pausedNotes.get(service.component);
                    pausedNote.setText(blocked ? KEEP_RUNNING_RESTRICTED : KEEP_RUNNING_PAUSED);
                    pausedNote.setVisibility(
                            keep.contains(service.component) && AccessibilityKeepRunning.paused(service.component) ? VISIBLE : GONE);
                }
            }
            allowFirst.setVisibility(anyBlocked ? VISIBLE : GONE);
            allow.setVisibility(blocked ? VISIBLE : GONE);
            restrict.setVisibility(modesKnown && state == ALLOWED ? VISIBLE : GONE);
            // Open app (and reconnect) only when a service the user keeps running isn't running.
            openApp.setVisibility(!idleKeptServices().isEmpty() ? VISIBLE : GONE);
            allow.setEnabled(!busy);
            restrict.setEnabled(!busy);
            openApp.setEnabled(ready && !busy);
            boolean any = allow.getVisibility() == VISIBLE || restrict.getVisibility() == VISIBLE || openApp.getVisibility() == VISIBLE;
            actions.setVisibility(any ? VISIBLE : GONE);
            // The first visible button has no gap on its left.
            boolean first = true;
            for (Button button : new Button[]{allow, restrict, openApp}) {
                if (button.getVisibility() != VISIBLE) continue;
                ((LinearLayout.LayoutParams) button.getLayoutParams()).leftMargin = first ? 0 : dp(8);
                first = false;
            }
            binding = false;
        }
    }

    private LinearLayout.LayoutParams rowParams(int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        return params;
    }

    private int dp(float value) { return PodUi.dp(this, value); }
}
