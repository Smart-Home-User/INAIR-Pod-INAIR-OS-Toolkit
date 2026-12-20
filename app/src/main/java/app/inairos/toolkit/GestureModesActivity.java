package app.inairos.toolkit;

import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Choose which custom gesture modes the center + Volume cycle visits, and their order. Reuses the
 * Widget Deck list parts (filter, rows, reset actions). Native Air Mouse is always first.
 */
public final class GestureModesActivity extends ToolkitActivity {
    static final String[] LABELS = {"Trackpad", "Scroll", "Swipe", "D-pad", "Media", "Volume", "Reader", "Draw", "Window distance"};
    /** The main Custom gestures page (it was "Gesture modes" behind a link on that page). */
    static final String TITLE = "Custom gestures", SUBTITLE = "Choose and arrange gesture modes";
    private OrderGrid rows;
    private TextView heading, reorderHint;
    private WidgetVisibilityFilter filter;
    private Button resetOrder, showAll;
    private int selectedFilter = WidgetVisibilityFilter.ALL;
    private final Runnable refreshVisibility = this::refreshRows;
    private final SharedPreferences.OnSharedPreferenceChangeListener visibilityChanged = (prefs, key) -> {
        if (GestureModeSettings.KEY_HIDDEN.equals(key) || GestureModeSettings.KEY_OPTED_IN.equals(key)) {
            rows.removeCallbacks(refreshVisibility);
            rows.post(refreshVisibility);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) selectedFilter = Math.max(0, Math.min(2, state.getInt("visibility_filter", 0)));
        getWindow().setStatusBarColor(PodUi.BG);
        getWindow().setNavigationBarColor(PodUi.BG);
        setContentView(buildContent());
        PodUi.immersive(getWindow().getDecorView());
    }

    @Override protected void onResume() {
        super.onResume();
        getSharedPreferences(GestureModeSettings.STORE, MODE_PRIVATE)
                .registerOnSharedPreferenceChangeListener(visibilityChanged);
        PodUi.immersive(getWindow().getDecorView());
        refreshRows();
    }

    @Override protected void onPause() {
        getSharedPreferences(GestureModeSettings.STORE, MODE_PRIVATE)
                .unregisterOnSharedPreferenceChangeListener(visibilityChanged);
        rows.removeCallbacks(refreshVisibility);
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("visibility_filter", selectedFilter);
        state.putString("order_focus", WidgetDeckSettingsActivity.orderFocusTag(filter.hasFocus() ? filter : rows));
        super.onSaveInstanceState(state);
    }

    @Override protected void onRestoreInstanceState(Bundle state) {
        super.onRestoreInstanceState(state);
        WidgetDeckSettingsActivity.restoreOrderFocusAfterLayout(rows, state.getString("order_focus"), filter);
    }

    private View buildContent() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(PodUi.pageBackground(this));
        root.setPadding(0, 0, 0, dp(20));
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        Button back = PodUi.backButton(this);
        back.setOnClickListener(v -> onBackPressed());
        header.addView(back, PodUi.backLayout(this));
        TextView title = heading(TITLE, 20);
        header.addView(title, new LinearLayout.LayoutParams(0, dp(48), 1));
        TextView guides = PodUi.guidesLink(this, true);
        guides.setTag("gesture-modes-guides");
        guides.setOnClickListener(v -> startActivity(
                GuideActivity.intentFor(this, null)));
        TextView popupCursor = PodUi.popupCursorLink(this);
        popupCursor.setTag("gesture-popup-cursor-link");
        popupCursor.setOnClickListener(v -> startActivity(new android.content.Intent(this, CustomGesturesActivity.class)));
        HeaderLinkGroup links = new HeaderLinkGroup(this, title, guides, popupCursor);
        links.addDivider();
        links.setTag("gesture-modes-heading");
        header.addView(links, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(44)));
        root.addView(PodUi.pageHeader(this, header, back, title, SUBTITLE), lp(-1, -2, 0));
        PodUi.addFixedSectionGap(root);

        ToolkitScrollView scroll = new ToolkitScrollView(this);
        scroll.setTag("gesture-modes-scroll");
        scroll.setAdaptiveRailGutter(true);
        scroll.setPalette(PodUi.SURFACE_RAISED, PodUi.BORDER, PodUi.BLUE);
        scroll.setFillViewport(false);
        // Controls above the list stay put while only the rows scroll (same as Widget Deck);
        // short or portrait windows scroll them with the list instead.
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setTag("gesture-modes-header");
        controls.setPadding(0, 0, dp(4), 0);
        heading = heading("Modes", 16);
        controls.addView(titleRow(heading), lp(-1, -2, 0));
        controls.addView(copy("Eye shows or hides · Arrows change the cycle order · Native Air Mouse is always first", 12),
                lp(-1, -2, 0));
        filter = new WidgetVisibilityFilter(this, value -> { selectedFilter = value; refreshRows(); }, "modes");
        filter.setTag("gesture-modes-filter");
        controls.addView(filter, lp(-1, -2, 8));
        reorderHint = copy("Switch to All to reorder.", 12);
        reorderHint.setTag("gesture-modes-filter-hint");
        controls.addView(reorderHint, lp(-1, -2, 4));
        resetOrder = PodUi.pageButton(this, "Reset order", false);
        showAll = PodUi.pageButton(this, "Show all modes", false);
        resetOrder.setTag("gesture-modes-reset-order");
        showAll.setTag("gesture-modes-show-all");
        for (Button button : new Button[]{resetOrder, showAll}) {
            button.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 14f * PodUi.scale(this));
            button.setMaxLines(2);
        }
        resetOrder.setOnClickListener(v -> confirm("Reset mode order?",
                "Gesture modes return to the default order. Which modes are shown or hidden does not change.",
                () -> GestureModeSettings.resetOrder(this)));
        showAll.setOnClickListener(v -> confirm("Show all modes?",
                "Every gesture mode is added back to the cycle. The order is kept.",
                () -> GestureModeSettings.showAll(this)));
        WidgetDeckSettingsActivity.ResetActions actions = new WidgetDeckSettingsActivity.ResetActions(this);
        actions.addView(resetOrder);
        actions.addView(showAll);
        controls.addView(actions, lp(-1, -2, 8));
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setTag("gesture-modes-column");
        list.setPadding(0, 0, dp(4), dp(12));
        rows = new OrderGrid(this);
        rows.setTag("gesture-mode-rows");
        list.addView(rows, lp(-1, -2, 8));
        PinnedHeaderScroll pinned = new PinnedHeaderScroll(this, controls, list, scroll);
        pinned.setTag("gesture-modes-pinned");
        pinned.setPadding(dp(24), 0, 0, 0);
        scroll.setAdaptiveRailPadding(dp(24));
        scroll.setSideGap(dp(24));
        root.addView(pinned, new LinearLayout.LayoutParams(-1, 0, 1));
        refreshRows();
        return root;
    }

    private void refreshRows() {
        if (rows == null) return;
        String focusTag = WidgetDeckSettingsActivity.orderFocusTag(rows);
        rows.removeAllViews();
        int[] order = GestureModeSettings.fullOrder(this);
        GestureModeOrder cycle = GestureModeSettings.cycle(this);
        int shownCount = cycle.shown().length;
        // Native Air Mouse counts as shown; it is always in the cycle.
        heading.setText("Modes · " + (shownCount + 1) + " shown, " + (order.length - shownCount) + " hidden");
        filter.select(selectedFilter);
        boolean reorder = selectedFilter == WidgetVisibilityFilter.ALL;
        reorderHint.setVisibility(reorder ? View.GONE : View.VISIBLE);
        if (selectedFilter != WidgetVisibilityFilter.HIDDEN) {
            WidgetPageRow nativeRow = new WidgetPageRow(this, "Native Air Mouse", 0, true, false,
                    false, false, () -> {}, () -> {}, () -> {}, () -> {});
            nativeRow.asGestureMode(new GestureModeIcon(this, GestureIconRenderer.Type.AIR_MOUSE, PodUi.SECONDARY),
                    "Always available · First in cycle", true);
            nativeRow.setTag("gesture-mode-NATIVE");
            nativeRow.rowUp.setTag("gesture-row-up-NATIVE");
            nativeRow.rowDown.setTag("gesture-row-down-NATIVE");
            rows.addView(nativeRow, lp(-1, -2, 0));
        }
        for (int i = 0; i < order.length; i++) {
            int mode = order[i];
            boolean shown = cycle.isShown(mode);
            if (selectedFilter == WidgetVisibilityFilter.SHOWN && !shown
                    || selectedFilter == WidgetVisibilityFilter.HIDDEN && shown) continue;
            String name = GestureModeOrder.NAMES[mode];
            WidgetPageRow row = new WidgetPageRow(this, LABELS[mode], 0, shown, false,
                    reorder && i > 0, reorder && i < order.length - 1,
                    () -> setShown(mode, !GestureModeSettings.isShown(this, mode)), () -> {},
                    () -> move(order, mode, -1), () -> move(order, mode, 1));
            row.setRowMoves(offset -> move(order, mode, offset), reorder ? i : 0, reorder ? order.length - i - 1 : 0);
            String status = shown ? "Shown · #" + (cycle.positionOf(mode) + 1) + " in cycle" : "Hidden";
            if ("WINDOW_DISTANCE".equals(name)) status += " · Multi-window only";
            row.asGestureMode(new GestureModeIcon(this, GestureModeIcon.typeFor(mode),
                    shown ? PodUi.TEXT : PodUi.HIDDEN_TEXT), status, false); // Hidden = disabled grey
            row.setToggleAllowed(!shown || shownCount > 1, "Keep one gesture mode shown.");
            if (!reorder) {
                row.up.setContentDescription("Switch to All to reorder " + LABELS[mode]);
                row.down.setContentDescription("Switch to All to reorder " + LABELS[mode]);
            }
            row.setTag("gesture-mode-" + name);
            row.eye.setTag("gesture-eye-" + name);
            row.up.setTag("gesture-up-" + name);
            row.down.setTag("gesture-down-" + name);
            row.rowUp.setTag("gesture-row-up-" + name);
            row.rowDown.setTag("gesture-row-down-" + name);
            if (mode == GestureModeOrder.ordinalOf("TRACKPAD")) {
                // Settings stay reachable while Trackpad is hidden.
                row.setSettingsAction("Trackpad settings", () -> TrackpadSettingsPanel.show(this));
                if (row.settings != null) row.settings.setTag("gesture-settings-TRACKPAD");
            } else if ("SCROLL".equals(name)) {
                // Scroll speed and direction (Reader's scrolling uses them too).
                row.setSettingsAction(ScrollSettingsPanel.TITLE, () -> ScrollSettingsPanel.show(this));
                if (row.settings != null) row.settings.setTag("gesture-settings-SCROLL");
            } else if (mode == GestureModeOrder.ordinalOf("READER")) {
                row.setSettingsAction("Reader settings", () -> ReaderSettingsPanel.show(this));
                if (row.settings != null) row.settings.setTag("gesture-settings-READER");
            } else if ("WINDOW_DISTANCE".equals(name)) {
                row.setSettingsAction("Window distance settings", this::showWindowDistanceSettings);
                row.settings.setTag("gesture-settings-WINDOW_DISTANCE");
            } else if (mode == GestureModeOrder.ordinalOf("DRAW")) {
                // The drawn gestures page stays reachable while Draw is hidden (record before turning it on).
                row.setSettingsAction("Draw gestures",
                        () -> startActivity(new android.content.Intent(this, DrawGesturesActivity.class)));
                if (row.settings != null) row.settings.setTag("gesture-settings-DRAW");
            }
            rows.addView(row, lp(-1, -2, 0));
        }
        if (rows.getChildCount() == 0) {
            TextView empty = copy("Nothing hidden.", 13);
            empty.setPadding(dp(12), dp(16), dp(12), dp(16));
            rows.addView(empty, lp(-1, -2, 0));
        }
        resetOrder.setEnabled(!GestureModeSettings.orderIsDefault(this));
        showAll.setEnabled(!GestureModeSettings.allShown(this));
        WidgetDeckSettingsActivity.restoreOrderFocus(rows, focusTag, filter);
    }

    private void showWindowDistanceSettings() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(4), dp(20), dp(8));
        android.widget.Switch popup = new android.widget.Switch(this);
        popup.setTag("window-distance-live-popup");
        popup.setText(R.string.window_distance_show_live_popup);
        PodUi.styleSwitch(popup);
        popup.setMinHeight(dp(48));
        PodUi.hoverSelf(popup);  // Hover
        popup.setChecked(WindowDistanceFeedbackSettings.enabled(this));
        popup.setOnCheckedChangeListener((button, enabled) -> {
            WindowDistanceFeedbackSettings.setEnabled(this, enabled);
            WindowDistanceFeedbackSettings.push(this, PrivilegeBridge.get(this));
        });
        body.addView(popup, lp(-1, -2, 0));
        body.addView(copy("Show the distance and direction in the lower-right corner of the external display. The popup also shows when you reach a limit.", 13),
                lp(-1, -2, 4));
        ToolkitDialog.builder(this).setTitle("Window distance").setView(body).setPositiveButton("Done", null).show();
    }

    private void setShown(int mode, boolean shown) {
        if (!GestureModeSettings.setShown(this, mode, shown)) {
            Toast.makeText(this, "Keep at least one gesture mode shown.", Toast.LENGTH_SHORT).show();
            return;
        }
        rows.announceForAccessibility(LABELS[mode] + (shown ? " shown" : " hidden"));
        applied();
    }

    private void move(int[] expected, int mode, int offset) {
        if (selectedFilter != WidgetVisibilityFilter.ALL) return;
        if (GestureModeSettings.swap(this, expected, mode, offset)) {
            applied();
            WidgetDeckSettingsActivity.announceOrder(rows, "gesture-mode-" + GestureModeOrder.NAMES[mode], LABELS[mode]);
        } else {
            refreshRows();
        }
    }

    private void applied() {
        GestureModeSettings.refresh(this);
        rows.removeCallbacks(refreshVisibility);
        refreshRows();
    }

    private void confirm(String title, String message, java.util.function.BooleanSupplier action) {
        ToolkitDialog.builder(this).setTitle(title).setMessage(message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton("Confirm", (dialog, which) -> {
                    if (action.getAsBoolean()) {
                        applied();
                        Toast.makeText(this, "Gesture modes updated", Toast.LENGTH_SHORT).show();
                    }
                }).show();
    }

    private View titleRow(TextView title) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        View help = new WidgetHelpIcon(this);
        help.setTag("gesture-modes-help");
        help.setContentDescription("Gesture modes help");
        help.setTooltipText("Gesture modes help");
        help.setOnClickListener(v -> ToolkitDialog.builder(this).setTitle("Gesture modes")
                .setMessage("Hold the center of the Pod touchscreen and tap Volume Up or Down to move through these modes in this order. Hidden modes are skipped. If you hide the mode you are using, it keeps working until you next switch modes.\n\nNative Air Mouse is always first and can't be hidden; Toolkit returns to it when it stops. At least one custom mode stays shown.\n\nGesture guides still describe every mode.")
                .setPositiveButton("Done", null).show());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(48), dp(48));
        params.setMarginStart(dp(4));
        row.addView(help, params);
        return row;
    }

    private TextView heading(String value, float size) {
        TextView text = PodUi.readingText(this, value, size, PodUi.TEXT);
        text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        text.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        return text;
    }

    private TextView copy(String value, float size) {
        TextView text = PodUi.readingText(this, value, size, PodUi.SECONDARY);
        text.setLineSpacing(0, 1.08f);
        return text;
    }

    private int dp(float value) { return PodUi.dp(this, value); }

    private LinearLayout.LayoutParams lp(int width, int height, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                width < 0 ? width : dp(width), height < 0 ? height : dp(height));
        params.topMargin = dp(top);
        return params;
    }
}
