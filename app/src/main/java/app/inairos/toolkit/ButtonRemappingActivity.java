package app.inairos.toolkit;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.AbsoluteSizeSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.TypefaceSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Context-aware Home and Pod touchscreen shortcut configuration. */
public final class ButtonRemappingActivity extends ToolkitActivity {
    static final String TITLE = "Button & touch remapping";
    static final String DESCRIPTION = "Home and screen-edge holds, plus touch + button combos.";
    /** Compact height of the Reset / Touch zones actions in card headers. */
    private static final int HEADER_ACTION_DP = 36;
    private static final int SOURCE_LONG_HOME = 0;
    private static final int SOURCE_CENTER_HOME = 1;
    private static final int SOURCE_CENTER_VOLUME = 2;
    private static final int SOURCE_BOTTOM_HOLD = 3;
    private static final int SOURCE_TOP_HOLD = 4;
    private static final int SOURCE_LEFT_HOLD = 5;
    private static final int SOURCE_RIGHT_HOLD = 6;
    /** Readable action/focus blue for text and unboxed icon feedback. */
    private static final android.content.res.ColorStateList CUSTOM_ARROW = new android.content.res.ColorStateList(
            new int[][]{{-android.R.attr.state_enabled},{android.R.attr.state_pressed},{android.R.attr.state_focused},
                    {android.R.attr.state_hovered},{}},new int[]{PodUi.DISABLED_TEXT,PodUi.BLUE,PodUi.BLUE,PodUi.WARNING,PodUi.SECONDARY});
    private String renderedAssistantLabel;
    private android.widget.Switch screenshotSwitch;
    private ScreenshotStyleRow screenshotStyle;
    private android.widget.Switch serviceSwitch;
    private TextView serviceStatus;
    private final Runnable serviceStatusRefresh = () -> runOnUiThread(this::refreshServiceStatus);
    private ScrollView contentScroll;
    private int restoredScrollY;
    private int lastExternalPickerMode = ExternalShortcutPolicy.SINGLE;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        restoredScrollY = state == null ? 0 : state.getInt("mapping_scroll_y", 0);
        lastExternalPickerMode = state == null ? ExternalShortcutPolicy.SINGLE
                : state.getInt("external_picker_mode", ExternalShortcutPolicy.SINGLE);
        if (!ShortcutSlots.valid(lastExternalPickerMode))
            lastExternalPickerMode = ExternalShortcutPolicy.SINGLE;
        getWindow().setStatusBarColor(PodUi.BG);
        getWindow().setNavigationBarColor(PodUi.BG);
        rebuild();
    }

    @Override protected void onResume() {
        super.onResume();
        // Android's assistant can change while its settings screen is open.
        if (!selectedAssistantLabel().equals(renderedAssistantLabel)) rebuild();
        // The Widget Deck page toggles the same screenshot setting.
        if (screenshotSwitch != null) screenshotSwitch.setChecked(WidgetScreenshotSettings.enabled(this));
        if (screenshotStyle != null) screenshotStyle.refresh();
        PrivilegeBridge.get(this).addStateListener(serviceStatusRefresh);
        refreshServiceStatus();
        PodUi.immersive(getWindow().getDecorView());
    }

    @Override protected void onPause() {
        PrivilegeBridge.get(this).removeStateListener(serviceStatusRefresh);
        super.onPause();
    }

    /** Whether the service shortcut can work right now: a label beside the title, a reason if not. */
    void refreshServiceStatus() {
        if (serviceStatus == null || serviceSwitch == null || isDestroyed()) return;
        PrivilegeBridge bridge = PrivilegeBridge.get(this);
        String connected = switch (bridge.getBackend()) {
            case SHIZUKU -> "Shizuku";
            case SUI -> "Sui";
            case ROOT -> "Root";
            default -> null;
        };
        String selected = AppPreferences.getPrivilegeMode(this) == AppPreferences.PrivilegeMode.ROOT ? "Root" : "Shizuku";
        ServiceShortcutStatus.Line line = ServiceShortcutStatus.of(StandbyShortcutSettings.enabled(this),
                connected, selected);
        int color = switch (line.tone()) {
            case READY -> PodUi.SUCCESS;
            case WARNING -> PodUi.WARNING;
            default -> PodUi.SECONDARY;
        };
        // Same small label as the context cards' "● Active"; it wraps as one piece.
        String label = line.label().replace(' ', ' ');
        android.text.SpannableStringBuilder title = new android.text.SpannableStringBuilder(ServiceShortcutHelp.TITLE)
                .append("  ");
        int start = title.length();
        title.append(label);
        title.setSpan(new android.text.style.ForegroundColorSpan(color), start, title.length(), 0);
        title.setSpan(new android.text.style.RelativeSizeSpan(12f / 14f), start, title.length(), 0);
        title.setSpan(new android.text.style.TypefaceSpan("sans-serif"), start, title.length(), 0);
        serviceSwitch.setText(title);
        serviceSwitch.setContentDescription(ServiceShortcutHelp.TITLE + ", " + line.label().substring(2));
        serviceStatus.setText(line.reason() == null ? "" : line.reason());
        serviceStatus.setVisibility(line.reason() == null ? View.GONE : View.VISIBLE);
    }

    private void rebuild() {
        int scrollY = contentScroll == null ? restoredScrollY : contentScroll.getScrollY();
        renderedAssistantLabel = selectedAssistantLabel();
        setContentView(buildContent());
        ScrollView restoredScroll = contentScroll;
        restoredScroll.post(() -> restoredScroll.scrollTo(0, scrollY));
        PodUi.immersive(getWindow().getDecorView());
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("mapping_scroll_y", contentScroll == null ? restoredScrollY : contentScroll.getScrollY());
        state.putInt("external_picker_mode", lastExternalPickerMode);
        super.onSaveInstanceState(state);
    }

    private View buildContent() {
        boolean presenting = ExternalDisplayMonitor.isExternalOrMiracastActive(this);
        int inset = PodUi.dp(this, 16);

        LinearLayout root = new LinearLayout(this);
        root.setTag("remapping-page");
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(PodUi.pageBackground(this));

        // Fixed shared header. Navigation stays at the window edge even when
        // the wider card content is centered below it.
        LinearLayout headerRow = new LinearLayout(this);
        Button back = PodUi.backButton(this);
        back.setOnClickListener(view -> onBackPressed());
        headerRow.addView(back, PodUi.backLayout(this));
        TextView title = PodUi.readingText(this, TITLE, 20, PodUi.TEXT);
        headerRow.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        // The commands a Voice commands button can run.
        TextView voice = PodUi.voiceCommandsLink(this);
        voice.setTag("remapping-voice-commands");
        voice.setOnClickListener(view -> startActivity(new android.content.Intent(this, VoiceCommandsActivity.class)));
        headerRow.addView(new HeaderLinkGroup(this, title, voice),
                new LinearLayout.LayoutParams(-2, PodUi.dp(this, 44)));
        View header = PodUi.pageHeader(this, headerRow, back, title,
                "Actions for the Pod screen and each window mode");
        header.setTag("remapping-header");
        root.addView(header, lp(-1, -2, 0));
        PodUi.addFixedSectionGap(root);

        ToolkitScrollView scroll = new ToolkitScrollView(this);
        scroll.setTag("remapping-scroll");
        contentScroll = scroll;
        scroll.setFillViewport(true);
        // The rail gutter is only reserved once the content actually overflows.
        scroll.setAdaptiveRailGutter(true);
        BoundedColumn content = new BoundedColumn(this,
                PodUi.dp(this, SettingsCardsLayout.MAX_CARD_GRID_WIDTH_DP));
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(inset, 0, inset, PodUi.dp(this, 12));

        // Keep the shortcut prominent without permanently consuming the limited
        // height of a landscape window. Only the page header stays fixed.
        LinearLayout safety = serviceShortcutCard();

        LinearLayout screenshots = widgetScreenshotCard();
        // Two cards side by side when wide, stacked when narrow; heights stay natural.
        LinearLayout shortcutCards = new LinearLayout(this);
        shortcutCards.addView(safety);
        shortcutCards.addView(screenshots);
        SettingsCardsLayout topCards = new SettingsCardsLayout(this, shortcutCards);
        topCards.setMatchRowHeights(true);
        content.addView(topCards, lp(-1, -2, 0));

        MatchedMappingCards cards = new MatchedMappingCards(this);
        cards.setTag("remapping-contexts");
        cards.setAdaptiveColumns(true);
        cards.setGravity(Gravity.TOP);

        LinearLayout external = contextCard(true, presenting);
        LinearLayout standalone = contextCard(false, !presenting);
        cards.addView(external, lp(-1, -2, 0));
        cards.addView(standalone, lp(-1, -2, 0));
        // Match corresponding rows in both stacked and side-by-side layouts.
        content.addView(cards, lp(-1, -2, 8));
        ExternalHoldCardLayout holdAlignment = new ExternalHoldCardLayout(this);
        holdAlignment.setTag("remapping-edge-hold-alignment");
        holdAlignment.addView(edgeHoldCard(), lp(-1, -2, 0));
        content.addView(holdAlignment, lp(-1, -2, 8));
        scroll.addView(content, new FrameLayout.LayoutParams(-1, -2,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        return root;
    }

    private LinearLayout topCard(String tag) {
        LinearLayout card = new LinearLayout(this);
        card.setTag(tag);
        card.setOrientation(LinearLayout.VERTICAL);
        // Top gap matches the context cards: the toggle sits about 10 units below the edge.
        card.setPadding(PodUi.dp(this, 8), PodUi.dp(this, 6),
                PodUi.dp(this, 8), PodUi.dp(this, 8));
        card.setBackground(PodUi.pageCard(16, this));
        return card;
    }

    private LinearLayout serviceShortcutCard() {
        LinearLayout safety = topCard("remapping-service-shortcut");
        android.widget.Switch shortcut = new android.widget.Switch(this);
        shortcut.setText(ServiceShortcutHelp.TITLE);
        styleSwitchRow(shortcut);
        shortcut.setChecked(StandbyShortcutSettings.enabled(this));
        shortcut.setTag("remapping-service-shortcut-switch");
        serviceSwitch = shortcut;
        LinearLayout serviceHeader = new LinearLayout(this);
        serviceHeader.setGravity(Gravity.CENTER_VERTICAL);
        serviceHeader.addView(shortcut, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams helpParams = lp(48, HEADER_ACTION_DP, 0);
        helpParams.setMarginStart(PodUi.dp(this, 4));
        View serviceHelp = ServiceShortcutHelp.icon(this);
        serviceHelp.setTag("remapping-service-shortcut-help");
        serviceHeader.addView(serviceHelp, helpParams);
        serviceHeader.setTag("remapping-service-shortcut-row");
        safety.addView(serviceHeader, lp(-1, -2, 0));
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setGravity(Gravity.CENTER_VERTICAL);
        body.setTag("remapping-service-shortcut-body");
        TextView instruction = cardText(ServiceShortcutHelp.INSTRUCTION, 13f, PodUi.TEXT);
        instruction.setTag("remapping-service-shortcut-instruction");
        body.addView(instruction, lp(-1, -2, 0));
        // The reason appears only when the shortcut can't work right now.
        serviceStatus = cardText("", 12f, PodUi.WARNING);
        serviceStatus.setTag("remapping-service-shortcut-status");
        body.addView(serviceStatus, lp(-1, -2, 6));
        LinearLayout.LayoutParams bodyParams = lp(-1, -2, 0);
        bodyParams.topMargin = safety.getPaddingBottom();
        bodyParams.weight = 1f;
        safety.addView(body, bodyParams);
        shortcut.setOnCheckedChangeListener((view, checked) -> {
            StandbyShortcutSettings.save(this, checked);
            PrivilegeBridge.get(this).configureStandbyShortcut(checked);
            refreshServiceStatus();
        });
        refreshServiceStatus();
        return safety;
    }

    private LinearLayout widgetScreenshotCard() {
        LinearLayout screenshots = topCard("remapping-widget-screenshots");
        android.widget.Switch screenshot = new android.widget.Switch(this);
        screenshot.setTag("widget-screenshot-switch");
        screenshot.setText(WidgetScreenshotSettings.TITLE);
        styleSwitchRow(screenshot);
        screenshot.setChecked(WidgetScreenshotSettings.enabled(this));
        LinearLayout screenshotHeader = new LinearLayout(this);
        screenshotHeader.setTag("remapping-widget-screenshots-row");
        screenshotHeader.setGravity(Gravity.CENTER_VERTICAL);
        screenshotHeader.addView(screenshot, new LinearLayout.LayoutParams(0, -2, 1f));
        View screenshotHelp = new WidgetHelpIcon(this);
        screenshotHelp.setTag("remapping-widget-screenshots-help");
        screenshotHelp.setContentDescription(WidgetScreenshotSettings.TITLE + " help");
        screenshotHelp.setTooltipText(WidgetScreenshotSettings.TITLE + " help");
        screenshotHelp.setOnClickListener(view -> ToolkitDialog.builder(this)
                .setTitle(WidgetScreenshotSettings.TITLE)
                .setMessage(WidgetScreenshotSettings.helpText(this))
                .setPositiveButton("Done", null)
                .show());
        LinearLayout.LayoutParams screenshotHelpParams = lp(48, HEADER_ACTION_DP, 0);
        screenshotHelpParams.setMarginStart(PodUi.dp(this, 4));
        screenshotHeader.addView(screenshotHelp, screenshotHelpParams);
        screenshots.addView(screenshotHeader, lp(-1, -2, 0));
        TextView screenshotNote = cardText(WidgetScreenshotSettings.SUBTITLE, 12f, PodUi.SECONDARY);
        screenshotNote.setTag("remapping-widget-screenshots-note");
        screenshots.addView(screenshotNote, lp(-1, -2, 0));
        TextView styleLabel = cardText(PodWidgetSetupLayout.CAPTURE_TITLE, 14f, PodUi.TEXT);
        styleLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        // Label and dropdown share a line unless the card is too narrow; styles are explained in help.
        screenshotStyle = new ScreenshotStyleRow(this, "remapping-screenshot-style", styleLabel);
        screenshots.addView(screenshotStyle, lp(-1, -2, 6));
        screenshots.addView(cardText(WidgetScreenshotSettings.PRIVACY,
                12f, PodUi.WARNING), lp(-1, -2, 4));
        screenshotSwitch = screenshot;
        screenshot.setOnCheckedChangeListener((view, checked) -> {
            if (WidgetScreenshotSettings.enabled(this) == checked) return;
            WidgetScreenshotSettings.save(this, checked);
            PrivilegeBridge.get(this).configureWidgetScreenshot(checked);
            screenshotStyle.refresh();
        });
        return screenshots;
    }

    /** Switch rows keep the shared label scale, a 48-unit target and a visible focus ring. */
    private void styleSwitchRow(android.widget.Switch control) {
        PodUi.styleSwitch(control);
        control.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        control.setMinHeight(PodUi.dp(this, HEADER_ACTION_DP));
        control.setPadding(PodUi.dp(this, 8), 0, PodUi.dp(this, 8), 0);
        control.setDefaultFocusHighlightEnabled(false);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_focused},
                PodUi.roundRect(Color.TRANSPARENT, PodUi.BLUE, 10, this, 2));
        states.addState(new int[] {android.R.attr.state_hovered},
                PodUi.roundRect(PodUi.HOVER_FILL, PodUi.HOVER_EDGE, 10, this, 1));  // The shared blue
        states.addState(new int[] {},
                PodUi.roundRect(Color.TRANSPARENT, Color.TRANSPARENT, 10, this, 1));
        control.setBackground(states);
    }

    private TextView cardText(String value, float sp, int color) {
        TextView text = PodUi.readingText(this, value, sp, color);
        text.setGravity(Gravity.START);
        text.setPadding(PodUi.dp(this, 8), 0, PodUi.dp(this, 8), 0);
        return text;
    }

    /** Quiet action surface: subtle hover, explicit blue keyboard focus, amber when customized. */
    private StateListDrawable actionBackground(int fill, int stroke, int hoverStroke) {
        if (fill == PodUi.CONTROL_FILL && stroke == PodUi.CONTROL_BORDER) return GlassSurface.control(this, 12);
        // Customized rows (amber edge) were solid; see-through now, the edge says it's customized.
        if (fill == PodUi.CONTROL_FILL) return GlassSurface.control(this, 12, stroke);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {-android.R.attr.state_enabled},
                PodUi.roundRect(GlassSurface.DISABLED_FILL, GlassSurface.DISABLED_EDGE, 12, this));
        states.addState(new int[] {android.R.attr.state_pressed},
                PodUi.roundRect(Color.rgb(36, 50, 76), PodUi.BLUE, 12, this, 2));
        states.addState(new int[] {android.R.attr.state_focused},
                PodUi.roundRect(Color.rgb(34, 44, 62), PodUi.BLUE, 12, this, 2));
        states.addState(new int[] {android.R.attr.state_hovered},
                PodUi.roundRect(Color.rgb(48, 48, 52), hoverStroke, 12, this, 1));
        states.addState(new int[] {}, PodUi.roundRect(fill, stroke, 12, this));
        return states;
    }

    private LinearLayout contextCard(boolean presenting, boolean active) {
        LinearLayout card = new LinearLayout(this);
        card.setTag(presenting ? "remapping-external" : "remapping-pod");
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(PodUi.dp(this, 14), PodUi.dp(this, 10),
                PodUi.dp(this, 14), PodUi.dp(this, 10));
        // The green "● Active" line marks the active context; a blue card read as a hover or focus.
        card.setBackground(PodUi.pageCard(16, this));

        String prefix = presenting ? "remapping-external" : "remapping-pod";
        TextView heading = PodUi.readingText(this, presenting
                ? "External display / Miracast"
                : "Pod screen (no external display)", 15f, PodUi.TEXT);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        heading.setMinHeight(PodUi.dp(this, 24));
        heading.setTag(prefix + "-title");
        TextView state = PodUi.readingText(this, active
                ? "● Active"
                : "○ Inactive", 12f,
                active ? PodUi.SUCCESS : PodUi.SECONDARY);
        state.setMinHeight(PodUi.dp(this, 20));
        state.setTag(prefix + "-status");

        // Reset lives in the header as a compact text button; callbacks are unchanged.
        Button reset = PodUi.button(this, "Reset", false);
        reset.setTag(prefix + "-reset");
        reset.setContentDescription(presenting ? "Reset external shortcuts to defaults in both window modes"
                : "Reset this context to defaults");
        reset.setMinHeight(PodUi.dp(this, HEADER_ACTION_DP));
        reset.setMinimumHeight(PodUi.dp(this, HEADER_ACTION_DP));
        reset.setMinWidth(PodUi.dp(this, 48));
        reset.setMinimumWidth(PodUi.dp(this, 48));
        styleResetState(reset, presenting
                ? externalChanged(SOURCE_LONG_HOME, SOURCE_CENTER_HOME, SOURCE_CENTER_VOLUME)
                : podChanged());
        reset.setPadding(PodUi.dp(this, 10), 0, PodUi.dp(this, 10), 0);
        reset.setStateListAnimator(null);
        reset.setDefaultFocusHighlightEnabled(false);
        reset.setBackground(actionBackground(PodUi.CONTROL_FILL, PodUi.CONTROL_BORDER,
                Color.rgb(104, 104, 110)));
        reset.setOnClickListener(view -> {
            if (presenting) resetExternalContext();
            else resetPodContext();
        });
        ContextHeader header = new ContextHeader(this, heading, state, reset);
        header.setTag(prefix + "-header");
        card.addView(header, lp(-1, -2, 0));

        addMappingRow(card, presenting, SOURCE_LONG_HOME, "Long-press Home");
        addMappingRow(card, presenting, SOURCE_CENTER_HOME, "Center touch + Home tap");
        addMappingRow(card, presenting, SOURCE_CENTER_VOLUME,
                "Center touch + Volume press");
        return card;
    }

    private LinearLayout edgeHoldCard() {
        LinearLayout card = new LinearLayout(this);
        card.setTag("remapping-edge-holds");
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(PodUi.dp(this, 14), PodUi.dp(this, 10),
                PodUi.dp(this, 14), PodUi.dp(this, 10));
        card.setBackground(PodUi.pageCard(16, this));
        TextView heading = PodUi.readingText(this, "Pod touchscreen edge hold shortcuts", 15f, PodUi.TEXT);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        heading.setMinHeight(PodUi.dp(this, 24));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(heading, lp(-1, -2, 0));
        TextView detail = PodUi.readingText(this,
                "Set each window mode separately · hold 2 seconds, then lift",
                12f, PodUi.SECONDARY);
        detail.setMinHeight(PodUi.dp(this, 20));
        titles.addView(detail, lp(-1, -2, 0));

        LinearLayout top = new LinearLayout(this);
        top.setTag("remapping-top-hold");
        top.setOrientation(LinearLayout.VERTICAL);
        addExternalMappingRow(top, SOURCE_TOP_HOLD, "Top-center edge hold", 0);

        LinearLayout bottom = new LinearLayout(this);
        bottom.setTag("remapping-bottom-hold");
        bottom.setOrientation(LinearLayout.VERTICAL);
        addExternalMappingRow(bottom, SOURCE_BOTTOM_HOLD, "Bottom-center edge hold", 0);

        LinearLayout left = new LinearLayout(this);
        left.setTag("remapping-left-hold");
        left.setOrientation(LinearLayout.VERTICAL);
        addExternalMappingRow(left, SOURCE_LEFT_HOLD, "Left-center edge hold", 0);

        LinearLayout right = new LinearLayout(this);
        right.setTag("remapping-right-hold");
        right.setOrientation(LinearLayout.VERTICAL);
        addExternalMappingRow(right, SOURCE_RIGHT_HOLD, "Right-center edge hold", 0);

        LinearLayout choices = new LinearLayout(this);
        choices.addView(top);
        choices.addView(bottom);
        choices.addView(left);
        choices.addView(right);
        // Rows fill their wrapper so side-by-side holds match heights like the context cards.
        for (LinearLayout hold : new LinearLayout[]{top, bottom, left, right})
            hold.getChildAt(0).getLayoutParams().height = ViewGroup.LayoutParams.MATCH_PARENT;
        SettingsCardsLayout columns = new SettingsCardsLayout(this, choices, 6);
        columns.setMatchRowHeights(true);
        columns.setTag("remapping-edge-hold-choices");
        card.addView(columns, lp(-1, -2, 6));
        card.addView(PodUi.readingText(this,
                "The timer appears after 1 second. Native Air Mouse may also open a right-click menu.",
                12f, PodUi.SECONDARY), lp(-1, -2, 6));
        Button touchZones = PodUi.button(this, "Touch zones...", false);
        styleEdgeAction(touchZones);
        touchZones.setOnClickListener(view -> TouchZoneDialog.show(this,
                AppPreferences.getEdgeZoneSettings(this), settings -> {
                    if (!AppPreferences.saveEdgeZoneSettings(this, settings)) return;
                    PrivilegeBridge.get(this).configureEdgeHoldZonesFromPreferences();
                }));
        touchZones.setTag("remapping-touch-zones");
        Button reset = PodUi.button(this, "Reset", false);
        styleEdgeAction(reset);
        styleResetState(reset, externalChanged(SOURCE_TOP_HOLD, SOURCE_BOTTOM_HOLD,
                SOURCE_LEFT_HOLD, SOURCE_RIGHT_HOLD));
        reset.setContentDescription("Reset all edge holds");
        reset.setOnClickListener(view -> resetEdgeHolds());
        reset.setTag("remapping-edge-reset");
        // Beside the title when there is room (saves a row in landscape); otherwise below it,
        // side by side or stacked with the same 8dp gap.
        EdgeCardHead head = new EdgeCardHead(this, titles, touchZones, reset);
        head.setTag("remapping-edge-actions");
        card.addView(head, 0, lp(-1, -2, 0));
        return card;
    }

    /**
     * Same compact height, padding, alignment and surface as the card header Reset buttons. The
     * 48-unit minimum width overrides the theme's wider default, so each action hugs its text at
     * every window size (widescreen text is smaller than that default).
     */
    private void styleEdgeAction(Button action) {
        action.setMinHeight(PodUi.dp(this, HEADER_ACTION_DP));
        action.setMinimumHeight(PodUi.dp(this, HEADER_ACTION_DP));
        action.setMinWidth(PodUi.dp(this, 48));
        action.setMinimumWidth(PodUi.dp(this, 48));
        action.setGravity(Gravity.CENTER);
        action.setPadding(PodUi.dp(this, 10), 0, PodUi.dp(this, 10), 0);
        action.setStateListAnimator(null);
        action.setDefaultFocusHighlightEnabled(false);
        action.setBackground(actionBackground(PodUi.CONTROL_FILL, PodUi.CONTROL_BORDER,
                Color.rgb(104, 104, 110)));
    }

    private void addMappingRow(LinearLayout card, boolean presenting,
            int source, String title) {
        if (presenting) {
            addExternalMappingRow(card, source, title);
            return;
        }
        int code = actionCode(presenting, source);
        int defaultCode = defaultCode(presenting, source);
        boolean customized = code != defaultCode;
        String duplicate = duplicateSource(presenting, source, code);
        String label = actionLabel(presenting, source);
        boolean voice = code == AppPreferences.ShortcutAction.VOICE_COMMANDS.code;
        // A customized assignment is shown by the amber outline (and announced as
        // "Customized"); no extra word, so long action names keep to their line.
        String shown = voice ? label + VOICE_GEAR_MARK : label;  // Voice commands: its gear right after it
        String detail = shown;
        if (duplicate != null) detail += "\nAlso used by " + duplicate;
        String text = title + "\n" + detail;
        // One native, full-text action row: small source line, prominent assignment.
        SpannableString styled = new SpannableString(text);
        int labelEnd = title.length() + 1 + shown.length();
        java.util.List<Integer> gears = voice ? java.util.List.of(labelEnd - 1) : java.util.List.of();
        styleSmall(styled, 0, title.length(), PodUi.SECONDARY);
        if (duplicate != null) styleSmall(styled, labelEnd, text.length(), PodUi.SECONDARY);
        Button row = PodUi.button(this, text, false);
        row.setText(styled);
        row.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 14.5f * PodUi.scale(this));
        row.setLineSpacing(PodUi.dp(this, 1), 1f);
        row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        row.setPadding(PodUi.dp(this, 14), PodUi.dp(this, 6),
                PodUi.dp(this, 10), PodUi.dp(this, 6));
        row.setMinHeight(PodUi.dp(this, 48));
        row.setMinimumHeight(PodUi.dp(this, 48));
        row.setMinWidth(0);
        row.setMinimumWidth(0);
        row.setSingleLine(false);
        row.setMaxLines(Integer.MAX_VALUE);
        row.setEllipsize(null);
        row.setTextColor(PodUi.TEXT);
        row.setStateListAnimator(null);
        row.setDefaultFocusHighlightEnabled(false);
        row.setCompoundDrawablesRelativeWithIntrinsicBounds(
                null, null, new ChevronDrawable(PodUi.dp(this, 18), customized), null);
        row.setCompoundDrawablePadding(PodUi.dp(this, 8));
        row.setContentDescription(title + ". " + label + (customized ? ", Customized" : "")
                + (duplicate == null ? "" : ". Also used by " + duplicate));
        row.setBackground(actionBackground(PodUi.CONTROL_FILL,
                customized ? PodUi.WARNING : PodUi.CONTROL_BORDER,
                customized ? PodUi.WARNING : Color.rgb(104, 104, 110)));
        row.setOnClickListener(view -> showActionChoices(presenting, source));
        addVoiceGears(row, styled, gears);
        card.addView(row, lp(-1, -2, 6));
    }

    /** Between "Voice commands" and its gear: two non-breaking spaces, then the gear's place in the text. */
    static final String VOICE_GEAR_MARK = "\u00a0\u00a0\uFFFC";
    static final String VOICE_GEAR_ACTION = "Voice commands settings";

    /**
     * A row set to Voice commands gets a gear right after those words (on that window mode's line) that opens the
     * Voice commands page. The gear has its own 44-unit tap area inside the row; elsewhere the row opens its choices.
     * Screen readers get it as an action on the row; the D-pad has the Voice commands link in the page header.
     * The touch listener only takes touches on the gear; the row's own clicks stay with the row.
     */
    private void addVoiceGears(Button row, SpannableString styled, java.util.List<Integer> at) {
        addGears(row, styled, at, java.util.Collections.emptySet());
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private void addGears(Button row, SpannableString styled, java.util.List<Integer> at,
                          java.util.Set<Integer> remotes) {
        if (at.isEmpty()) return;
        int size = PodUi.dp(this, 18);
        java.util.List<InlineGear> drawn = new java.util.ArrayList<>();
        for (int index : at) {
            InlineGear gear = new InlineGear(size);
            drawn.add(gear);
            styled.setSpan(new android.text.style.ImageSpan(gear, android.text.style.ImageSpan.ALIGN_CENTER),
                    index, index + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        row.setText(styled);
        row.setTag(at.size() == remotes.size() ? "remapping-remote-row" : "remapping-voice-row");
        Runnable open = () -> startActivity(new android.content.Intent(this, VoiceCommandsActivity.class));
        final int[] pressed = {-1};
        row.setOnTouchListener((view, event) -> {
            switch (event.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN -> {
                    pressed[0] = gearAt(row, at, event.getX(), event.getY());
                    if (pressed[0] < 0) return false;  // Elsewhere: the row's own choices
                    drawn.get(pressed[0]).active = true;
                    row.invalidate();
                    return true;
                }
                case android.view.MotionEvent.ACTION_UP -> {
                    int gear = pressed[0];
                    pressed[0] = -1;
                    if (gear < 0) return false;
                    drawn.get(gear).active = false;
                    row.invalidate();
                    if (gearAt(row, at, event.getX(), event.getY()) == gear) {
                        HapticEngine.perform(this, HapticEngine.TICK);
                        if (remotes.contains(at.get(gear))) RemoteShortcutPicker.settings(this);
                        else open.run();
                    }
                    return true;
                }
                case android.view.MotionEvent.ACTION_CANCEL -> {
                    if (pressed[0] >= 0) { drawn.get(pressed[0]).active = false; row.invalidate(); }
                    boolean had = pressed[0] >= 0;
                    pressed[0] = -1;
                    return had;
                }
                default -> { return pressed[0] >= 0; }
            }
        });
        row.setOnHoverListener((view, event) -> {
            int over = event.getActionMasked() == android.view.MotionEvent.ACTION_HOVER_EXIT ? -1
                    : gearAt(row, at, event.getX(), event.getY());
            boolean changed = false;
            for (int i = 0; i < drawn.size(); i++) {
                boolean active = i == over;
                changed |= drawn.get(i).active != active;
                drawn.get(i).active = active;
            }
            if (changed) row.invalidate();
            return false;  // The row keeps its own hover highlight
        });
        int actionId = R.id.remapping_voice_gear_action;
        int remoteId = R.id.remapping_remote_gear_action;
        boolean hasVoice = at.size() > remotes.size();
        row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host,
                    android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                if (hasVoice) info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                        actionId, VOICE_GEAR_ACTION));
                if (!remotes.isEmpty()) info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                        remoteId, "Paired devices"));
            }
            @Override public boolean performAccessibilityAction(View host, int action, android.os.Bundle args) {
                if (hasVoice && action == actionId) { open.run(); return true; }
                if (!remotes.isEmpty() && action == remoteId) {
                    RemoteShortcutPicker.settings(ButtonRemappingActivity.this);
                    return true;
                }
                return super.performAccessibilityAction(host, action, args);
            }
        });
    }

    /** Which gear (by its place in {@code at}) is under x, y in its 44-unit target, or -1. */
    private int gearAt(Button row, java.util.List<Integer> at, float x, float y) {
        android.text.Layout layout = row.getLayout();
        if (layout == null) return -1;
        int half = PodUi.dp(this, 22), size = PodUi.dp(this, 18);
        int hit = -1;
        float nearest = Float.MAX_VALUE;
        for (int i = 0; i < at.size(); i++) {
            int index = at.get(i);
            int line = layout.getLineForOffset(index);
            float cx = row.getTotalPaddingLeft() + layout.getPrimaryHorizontal(index) + size / 2f - row.getScrollX();
            float cy = row.getTotalPaddingTop() + (layout.getLineTop(line) + layout.getLineBottom(line)) / 2f
                    - row.getScrollY();
            float distance = (x-cx)*(x-cx) + (y-cy)*(y-cy);
            if (Math.abs(x - cx) <= half && Math.abs(y - cy) <= half && distance < nearest) {
                hit = i;
                nearest = distance;
            }
        }
        return hit;
    }

    /** The gear drawn inside a row's text: grey, blue while pointed at or pressed (the page header's gear). */
    static final class InlineGear extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint ink = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        boolean active;

        InlineGear(int size) {
            setBounds(0, 0, size, size);
            ink.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        }

        @Override public void draw(android.graphics.Canvas canvas) {
            android.graphics.Rect bounds = getBounds();
            WidgetNavigationGlyphs.drawSettingsGear(canvas, ink, bounds.exactCenterX(), bounds.exactCenterY(),
                    active ? PodUi.BLUE : PodUi.SECONDARY, bounds.width());
        }

        /** As a button's own icon it turns blue with the button; in a row's text the row sets {@link #active}. */
        @Override public boolean isStateful() { return true; }

        @Override protected boolean onStateChange(int[] state) {
            boolean on = false;
            for (int value : state)
                on |= value == android.R.attr.state_hovered || value == android.R.attr.state_pressed
                        || value == android.R.attr.state_focused;
            if (active == on) return false;
            active = on;
            invalidateSelf();
            return true;
        }

        @Override public void setAlpha(int alpha) { ink.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { ink.setColorFilter(filter); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    private void addExternalMappingRow(LinearLayout card, int source, String title) {
        addExternalMappingRow(card, source, title, 6);
    }

    private void addExternalMappingRow(LinearLayout card, int source, String title,
            int topGapDp) {
        final int single = ExternalShortcutPolicy.SINGLE, multi = ExternalShortcutPolicy.MULTI;
        int singleCode = actionCode(true, single, source), multiCode = actionCode(true, multi, source);
        String singleLabel = actionLabel(true, single, source);
        String multiLabel = actionLabel(true, multi, source);
        boolean custom3d = !AppPreferences.inherits2d(this,2,source) || !AppPreferences.inherits2d(this,3,source);
        boolean anyCustomized = custom3d || singleCode != defaultCode(true, source)
                || multiCode != defaultCode(true, source);
        // Identical choices collapse to one line only when action, label, app/assistant
        // target and the "also used by" note all match; anything else keeps both lines.
        boolean both = !custom3d && singleCode == multiCode && singleLabel.equals(multiLabel)
                && java.util.Objects.equals(actionTarget(true, single, source),
                        actionTarget(true, multi, source))
                && java.util.Objects.equals(
                        AppPreferences.getExternalAssistantPackage(this, single, source),
                        AppPreferences.getExternalAssistantPackage(this, multi, source))
                && java.util.Objects.equals(duplicateSource(true, single, source, singleCode),
                        duplicateSource(true, multi, source, multiCode));
        // A row with any customized mode gets the amber outline (and is announced as
        // "Customized"); mode labels stay gray so long action names keep to their line.
        StringBuilder value = new StringBuilder(title);
        StringBuilder spoken = new StringBuilder(title);
        java.util.List<int[]> prefixes = new java.util.ArrayList<>();
        int voice = AppPreferences.ShortcutAction.VOICE_COMMANDS.code;
        java.util.List<Integer> gears = new java.util.ArrayList<>();
        int remote = AppPreferences.ShortcutAction.SEND_IR.code;
        java.util.Set<Integer> remotes = new java.util.HashSet<>();
        String shared = ShortcutSlots.ALL_LABEL + ": ";
        if (both) {
            String duplicate = duplicateSource(true, single, source, singleCode);
            prefixes.add(new int[]{value.length() + 1, value.length() + 1 + shared.length()});
            value.append('\n').append(shared).append(singleLabel);
            if (singleCode == voice || singleCode == remote) {
                value.append(VOICE_GEAR_MARK);
                gears.add(value.length() - 1);
                if (singleCode == remote) remotes.add(value.length() - 1);
            }
            spoken.append(". ").append(shared).append(singleLabel).append(anyCustomized ? ", Customized" : "");
            if (duplicate != null) {
                value.append(" (also ").append(duplicate).append(')');
                spoken.append(" (also ").append(duplicate).append(')');
            }
        } else for (int mode : new int[] {single, multi}) {
            int code = mode == single ? singleCode : multiCode;
            String label = mode == single ? singleLabel : multiLabel;
            boolean customized = code != defaultCode(true, source);
            String prefix = ShortcutSlots.applies(mode, AppPreferences.inherits2d(this, mode + 2, source)) + ": ";
            prefixes.add(new int[]{value.length() + 1, value.length() + 1 + prefix.length()});
            value.append('\n').append(prefix).append(label);
            if (code == voice || code == remote) {
                value.append(VOICE_GEAR_MARK);
                gears.add(value.length() - 1);
                if (code == remote) remotes.add(value.length() - 1);
            }
            spoken.append(". ").append(prefix).append(label).append(customized ? ", Customized" : "");
            String duplicate = duplicateSource(true, mode, source, code);
            if (duplicate != null) {
                value.append(" (also ").append(duplicate).append(')');
                spoken.append(" (also ").append(duplicate).append(')');
            }
        }
        if (custom3d) {
            for (int slot : new int[]{3,2}) {
                if (AppPreferences.inherits2d(this,slot,source)) continue;
                String prefix=ShortcutSlots.title(slot)+": ";
                prefixes.add(new int[]{value.length()+1,value.length()+1+prefix.length()});
                value.append('\n').append(prefix).append(actionLabel(true,slot,source));
                int code = actionCode(true,slot,source);
                if (code == voice || code == remote) {
                    if (code == remote) remotes.add(value.length()+VOICE_GEAR_MARK.length()-1);
                    value.append(VOICE_GEAR_MARK);
                    gears.add(value.length()-1);
                }
                spoken.append(". ").append(prefix).append(actionLabel(true,slot,source));
            }
        }
        String text = value.toString();
        SpannableString styled = new SpannableString(text);
        styleSmall(styled, 0, title.length(), PodUi.SECONDARY);
        for (int[] prefix : prefixes)
            styleSmall(styled, prefix[0], prefix[1], PodUi.SECONDARY);
        Button row = PodUi.button(this, text, false);
        row.setText(styled);
        row.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 14.5f * PodUi.scale(this));
        row.setLineSpacing(PodUi.dp(this, 1), 1f);
        row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        row.setPadding(PodUi.dp(this, 14), PodUi.dp(this, 6),
                PodUi.dp(this, 10), PodUi.dp(this, 6));
        row.setMinHeight(PodUi.dp(this, 48));
        row.setMinimumHeight(PodUi.dp(this, 48));
        row.setMinWidth(0);
        row.setMinimumWidth(0);
        row.setSingleLine(false);
        row.setMaxLines(Integer.MAX_VALUE);
        row.setEllipsize(null);
        row.setTextColor(PodUi.TEXT);
        row.setStateListAnimator(null);
        row.setDefaultFocusHighlightEnabled(false);
        row.setCompoundDrawablesRelativeWithIntrinsicBounds(
                null, null, new ChevronDrawable(PodUi.dp(this, 18), anyCustomized), null);
        row.setCompoundDrawablePadding(PodUi.dp(this, 8));
        row.setContentDescription(spoken.toString());
        row.setBackground(actionBackground(PodUi.CONTROL_FILL,
                anyCustomized ? PodUi.WARNING : PodUi.CONTROL_BORDER,
                anyCustomized ? PodUi.WARNING : Color.rgb(104, 104, 110)));
        row.setOnClickListener(view -> showActionChoices(true, source));
        addGears(row, styled, gears, remotes);
        // Measure after the card and its chevron have their real width. Only the visual text changes.
        row.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            if (r-l != or-ol) fitSavedActions(row, styled, prefixes);
        });
        card.addView(row, lp(-1, -2, topGapDp));
    }

    private void styleSmall(SpannableString text, int start, int end, int color) {
        if (end <= start) return;
        text.setSpan(new AbsoluteSizeSpan(Math.round(12f * PodUi.scale(this)), false),
                start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new TypefaceSpan("sans-serif"), start, end,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new ForegroundColorSpan(color), start, end,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private int actionCode(boolean presenting, int source) {
        return actionCode(presenting, lastExternalPickerMode, source);
    }

    private int actionCode(boolean presenting, int mode, int source) {
        if (presenting) return AppPreferences.getExternalActionCode(
                this, mode, source);
        if (source == SOURCE_BOTTOM_HOLD)
            return AppPreferences.getEffectiveBottomHoldAction(this).code;
        if (source == SOURCE_TOP_HOLD) return AppPreferences.getTopHoldAction(this).code;
        if (source == SOURCE_LEFT_HOLD) return AppPreferences.getSideHoldAction(this, false).code;
        if (source == SOURCE_RIGHT_HOLD) return AppPreferences.getSideHoldAction(this, true).code;
        if (source == SOURCE_LONG_HOME) return (presenting
                ? AppPreferences.getExternalHomeAction(this)
                : AppPreferences.getStandaloneHomeAction(this)).code;
        if (source == SOURCE_CENTER_HOME) {
            return AppPreferences.getCenterHomeAction(this, presenting).code;
        }
        return AppPreferences.getCenterVolumeAction(this, presenting).code;
    }

    /** True when any listed external shortcut differs from its default in either window mode. */
    private boolean externalChanged(int... sources) {
        for (int source : sources)
            for (int mode : new int[] {ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.MULTI})
                if (actionCode(true, mode, source) != defaultCode(true, source)
                        || !AppPreferences.inherits2d(this,mode+2,source)) return true;
        return false;
    }

    /** True when any Pod-screen shortcut differs from its default. */
    private boolean podChanged() {
        for (int source : new int[] {SOURCE_LONG_HOME, SOURCE_CENTER_HOME, SOURCE_CENTER_VOLUME})
            if (actionCode(false, source) != defaultCode(false, source)) return true;
        return false;
    }

    /** Reset reads white when its card has changes and greys out, disabled, when all is default. */
    private void styleResetState(Button reset, boolean changed) {
        reset.setEnabled(changed);
        reset.setTextColor(new android.content.res.ColorStateList(
                new int[][] {{-android.R.attr.state_enabled}, {}},
                new int[] {PodUi.DISABLED_TEXT, PodUi.TEXT}));
    }

    private int defaultCode(boolean presenting, int source) {
        if (source == SOURCE_BOTTOM_HOLD) return AppPreferences.ShortcutAction.NONE.code;
        if (source == SOURCE_TOP_HOLD) return AppPreferences.ShortcutAction.NONE.code;
        if (source == SOURCE_LEFT_HOLD || source == SOURCE_RIGHT_HOLD)
            return AppPreferences.ShortcutAction.NONE.code;
        if (source == SOURCE_LONG_HOME) return AppPreferences.HomeAction.INAIR_DEFAULT.code;
        if (source == SOURCE_CENTER_HOME) return presenting
                ? AppPreferences.ShortcutAction.WINDOW_CONTROLS.code
                : AppPreferences.ShortcutAction.PREFERRED_WIDGET.code;
        return presenting ? AppPreferences.ShortcutAction.GESTURE_CONTROLS.code
                : AppPreferences.ShortcutAction.NATIVE_DEFAULT.code;
    }

    private String duplicateSource(boolean presenting, int source, int code) {
        return duplicateSource(presenting, lastExternalPickerMode, source, code);
    }

    private String duplicateSource(boolean presenting, int mode, int source, int code) {
        if (source >= SOURCE_BOTTOM_HOLD) return null;
        if (code == AppPreferences.ShortcutAction.NATIVE_DEFAULT.code
                || code == AppPreferences.ShortcutAction.NONE.code) return null;
        String[] names = {"Long-press Home", "Center + Home", "Center + Volume tap"};
        for (int candidate = 0; candidate < 3; candidate++) {
            if (candidate != source && MappingAssignment.same(code, actionTarget(presenting, mode, source),
                    actionCode(presenting, mode, candidate), actionTarget(presenting, mode, candidate),
                    code == AppPreferences.ShortcutAction.LAUNCH_APP.code
                            || code == AppPreferences.ShortcutAction.RUN_AUTOMATION.code
                            || code == AppPreferences.ShortcutAction.SEND_IR.code)) {
                return names[candidate];
            }
        }
        return null;
    }

    private String actionTarget(boolean presenting, int source) {
        return actionTarget(presenting, lastExternalPickerMode, source);
    }

    private String actionTarget(boolean presenting, int mode, int source) {
        int code = actionCode(presenting, mode, source);
        // Run automation keeps its automation where Launch app keeps its app.
        if (presenting && (code == AppPreferences.ShortcutAction.RUN_AUTOMATION.code
                || code == AppPreferences.ShortcutAction.SEND_IR.code))
            return AppPreferences.getExternalAppPackage(this, mode, source);
        if (code != AppPreferences.ShortcutAction.LAUNCH_APP.code) return null;
        if (presenting) return AppPreferences.getExternalAppPackage(
                this, mode, source);
        if (source >= SOURCE_BOTTOM_HOLD)
            return source == SOURCE_LEFT_HOLD || source == SOURCE_RIGHT_HOLD
                    ? AppPreferences.getSideHoldAppPackage(this, source == SOURCE_RIGHT_HOLD)
                    : AppPreferences.getEdgeHoldAppPackage(this, source == SOURCE_TOP_HOLD);
        return source == SOURCE_LONG_HOME ? AppPreferences.getHomeAppPackage(this, presenting)
                : AppPreferences.getShortcutAppPackage(this, presenting, source == SOURCE_CENTER_HOME);
    }

    /** Keep the value with its action. Replacing a space one-for-one preserves gear hit offsets. */
    private static void fitSavedActions(Button row, SpannableString original, java.util.List<int[]> prefixes) {
        int width = row.getWidth() - row.getCompoundPaddingLeft() - row.getCompoundPaddingRight();
        if (width <= 0) return;
        String raw = original.toString();
        var paint = row.getPaint();
        android.text.SpannableStringBuilder fitted = null;
        for (int[] prefix : prefixes) {
            int start = prefix[0], action = prefix[1];
            int end = raw.indexOf('\n', action);
            if (end < 0) end = raw.length();
            if (android.text.Layout.getDesiredWidth(original, start, end, paint) <= width) continue;
            int indent = Math.round(android.text.Layout.getDesiredWidth(original, start, action, paint));
            int colon = raw.indexOf(": ", action);
            int split = colon > action && colon < end ? colon + 1 : -1;
            if (split < 0 || android.text.Layout.getDesiredWidth(original, start, split, paint) > width
                    || android.text.Layout.getDesiredWidth(original, split + 1, end, paint) > width - indent) {
                // A narrow card needs most of the line for the name itself.
                split = action - 1;
                indent = PodUi.dp(row.getContext(), 10);
            }
            if (fitted == null) fitted = new android.text.SpannableStringBuilder(original);
            fitted.replace(split, split + 1, "\n");
            fitted.setSpan(new android.text.style.LeadingMarginSpan.Standard(indent), split + 1,
                    Math.min(end + 1, raw.length()), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (fitted != null) row.setText(fitted);
        else if (!android.text.TextUtils.equals(row.getText(), original)) row.setText(original);
    }

    private String actionLabel(boolean presenting, int source) {
        return actionLabel(presenting, lastExternalPickerMode, source);
    }

    private String actionLabel(boolean presenting, int mode, int source) {
        if (actionCode(presenting, mode, source) == AppPreferences.ShortcutAction.SYSTEM_ASSISTANT.code)
            return AppPreferences.ShortcutAction.SYSTEM_ASSISTANT.label + (presenting
                    ? ": " + assistantChoiceLabel(true, mode, source) : " (unavailable on Pod screen)");
        if (presenting) {
            int code = actionCode(true, mode, source);
            if (code == AppPreferences.ShortcutAction.LAUNCH_APP.code)
                return targetLabel(actionTarget(true, mode, source));
            if (code == AppPreferences.ShortcutAction.RUN_AUTOMATION.code)
                return runAutomationLabel(actionTarget(true, mode, source));
            if (code == AppPreferences.ShortcutAction.SEND_IR.code) {
                String target = actionTarget(true, mode, source);
                return RemoteShortcut.valid(target) ? "Remote: " + RemoteShortcut.title(this, target)
                        : RemoteShortcut.LABEL;
            }
            return labelForAction(source, code);
        }
        if (source >= SOURCE_BOTTOM_HOLD) {
            AppPreferences.ShortcutAction action = source == SOURCE_TOP_HOLD
                    ? AppPreferences.getTopHoldAction(this)
                    : source == SOURCE_LEFT_HOLD || source == SOURCE_RIGHT_HOLD
                    ? AppPreferences.getSideHoldAction(this, source == SOURCE_RIGHT_HOLD)
                    : AppPreferences.getEffectiveBottomHoldAction(this);
            if (action == AppPreferences.ShortcutAction.LAUNCH_APP)
                return appLabel(actionTarget(presenting, source));
            return labelForAction(source, action.code);
        }
        if (source == SOURCE_LONG_HOME) {
            AppPreferences.HomeAction action = presenting
                    ? AppPreferences.getExternalHomeAction(this)
                    : AppPreferences.getStandaloneHomeAction(this);
            if (action == AppPreferences.HomeAction.LAUNCH_APP) {
                return appLabel(AppPreferences.getHomeAppPackage(this, presenting));
            }
            if (action == AppPreferences.HomeAction.PREFERRED_WIDGET) {
                return preferredWidgetActionLabel();
            }
            return labelForAction(source, action.code);
        }
        AppPreferences.ShortcutAction action = source == SOURCE_CENTER_HOME
                ? AppPreferences.getCenterHomeAction(this, presenting)
                : AppPreferences.getCenterVolumeAction(this, presenting);
        if (action == AppPreferences.ShortcutAction.LAUNCH_APP) {
            return appLabel(AppPreferences.getShortcutAppPackage(
                    this, presenting, source == SOURCE_CENTER_HOME));
        }
        if (action == AppPreferences.ShortcutAction.PREFERRED_WIDGET) {
            return preferredWidgetActionLabel();
        }
        return labelForAction(source, action.code);
    }

    private static String labelForAction(int source, int code) {
        if (code == AppPreferences.ShortcutAction.GESTURE_CONTROLS.code)
            return ShortcutActionChoices.label(AppPreferences.ShortcutAction.GESTURE_CONTROLS, source);
        // Only external-display menus offer it, for every source (Long-press Home included).
        if (code == AppPreferences.ShortcutAction.LAUNCH_APP.code)
            return AppPreferences.ShortcutAction.LAUNCH_APP.label;
        if (source >= SOURCE_BOTTOM_HOLD
                && code == AppPreferences.ShortcutAction.NONE.code)
            return AppPreferences.ShortcutAction.NONE.edgeHoldLabel();
        return source == SOURCE_LONG_HOME ? AppPreferences.HomeAction.fromCode(code).label
                : AppPreferences.ShortcutAction.fromCode(code).label;
    }

    /** "Run automation: When Notes opens" (or the bare label before one is chosen). */
    private String runAutomationLabel(String key) {
        return key == null || key.isBlank() ? AppPreferences.ShortcutAction.RUN_AUTOMATION.label
                : AppPreferences.ShortcutAction.RUN_AUTOMATION.label + ": " + AutomationRunner.title(this, key);
    }

    /** The picker keeps the complete title even when the saved row uses the short form. */
    private String sendIrLabel(String target) {
        return !RemoteShortcut.valid(target) ? AppPreferences.ShortcutAction.SEND_IR.label
                : AppPreferences.ShortcutAction.SEND_IR.label + ": " + RemoteShortcut.title(this, target);
    }

    private String preferredWidgetActionLabel() {
        return "Preferred widget: " + AppPreferences.getPreferredHomeWidget(this).label;
    }

    private void showActionChoices(boolean presenting, int source) {
        String title = source == SOURCE_LONG_HOME ? "Long-press Home"
                : source == SOURCE_CENTER_HOME ? "Center touch + Home"
                : source == SOURCE_CENTER_VOLUME ? "Center touch + Volume press"
                : source == SOURCE_BOTTOM_HOLD ? "Bottom-center edge hold"
                : source == SOURCE_TOP_HOLD ? "Top-center edge hold"
                : source == SOURCE_LEFT_HOLD ? "Left-center edge hold"
                : "Right-center edge hold";
        if (presenting) {
            ShortcutDraft draft = new ShortcutDraft(source,lastExternalPickerMode,d -> finishExternalChoices(source,d));
            String[] pendingAppPackages=draft.targets, pendingAssistantPackages=draft.assistants;
            ShortcutActionMenu.ModeList[] assistantRows=draft.rows;
            for(int slot:ShortcutSlots.ALL) {
                pendingAppPackages[slot]=AppPreferences.getExternalAppPackage(this,slot,source);
                pendingAssistantPackages[slot]=AppPreferences.getExternalAssistantPackage(this,slot,source);
                draft.linked[slot]=AppPreferences.inherits2d(this,slot,source);
                assistantRows[slot]=modeList(true,slot,source,draft.choices.get(slot));
            }
            ShortcutActionMenu.showSlots(this,title,draft,
                    (mode, which, stage) -> {
                        List<AppPreferences.ShortcutAction> choices = draft.choices.get(mode);
                        if (!ShortcutSlots.valid(mode)
                                || which < 0 || which >= choices.size()) return;
                        if (choices.get(which) == AppPreferences.ShortcutAction.SYSTEM_ASSISTANT) {
                            AssistantPicker.showShortcutChoice(this, false,
                                    pendingAssistantPackages[mode], packageName -> {
                                        pendingAssistantPackages[mode] = packageName;
                                        // The visible action row is refreshed by the menu's
                                        // stage callback when its mode label changes.
                                        assistantRows[mode].labels[which] = AppPreferences.ShortcutAction.SYSTEM_ASSISTANT.label + ": "
                                                + assistantChoiceLabel(packageName);
                                        stage.run();
                                    });
                            return;
                        }
                        if (choices.get(which) == AppPreferences.ShortcutAction.RUN_AUTOMATION) {
                            // The automation is part of this staged row, like Launch app's app.
                            AutomationRunner.pick(this, "Choose an automation for "
                                    + ShortcutSlots.title(mode),
                                    pendingAppPackages[mode], mode & 1, key -> {
                                        pendingAppPackages[mode] = key;
                                        assistantRows[mode].labels[which] = runAutomationLabel(key);
                                        stage.run();
                                    });
                            return;
                        }
                        if (choices.get(which) == AppPreferences.ShortcutAction.SEND_IR) {
                            // The remote command is part of this staged row, like Launch app's app.
                            RemoteShortcutPicker.pick(this, "Choose a remote for "
                                    + ShortcutSlots.title(mode),
                                    pendingAppPackages[mode], target -> {
                                        pendingAppPackages[mode] = target;
                                        assistantRows[mode].labels[which] = sendIrLabel(target);
                                        stage.run();
                                    });
                            return;
                        }
                        if (choices.get(which) != AppPreferences.ShortcutAction.LAUNCH_APP) {
                            stage.run();
                            return;
                        }
                        // App choice is part of this staged row. Canceling that
                        // picker leaves the action menu and saved mapping intact.
                        chooseExternalApp(mode, pendingAppPackages[mode], packageName -> {
                            pendingAppPackages[mode] = packageName;
                            assistantRows[mode].labels[which] = "Launch · " + targetLabel(packageName);
                            stage.run();
                        });
                    });
        } else {
            List<AppPreferences.ShortcutAction> choices = actionChoices(false,
                    ExternalShortcutPolicy.SINGLE, source);
            ShortcutActionMenu.ModeList data = modeList(false,
                    ExternalShortcutPolicy.SINGLE, source, choices);
            ShortcutActionMenu.show(this, title, false, data,
                    which -> finishActionChoice(false, ExternalShortcutPolicy.SINGLE,
                            source, choices.get(which)));
        }
    }

    /** The shared list (ShortcutActionChoices), also used by drawn gestures. */
    private List<AppPreferences.ShortcutAction> actionChoices(boolean presenting, int mode,
            int source) {
        return ShortcutActionChoices.choices(presenting, mode, source);
    }

    private ShortcutActionMenu.ModeList modeList(boolean presenting, int mode, int source,
            List<AppPreferences.ShortcutAction> actions) {
        String[] labels = new String[actions.size()];
        for (int index = 0; index < actions.size(); index++) {
            AppPreferences.ShortcutAction action = actions.get(index);
            // Launch app, Run automation and Send remote command save their target in one place: only the chosen
            // action may name it.
            String target = presenting && actionCode(true, mode, source) == action.code
                    ? actionTarget(true, mode, source) : null;
            labels[index] = (action == AppPreferences.ShortcutAction.SYSTEM_ASSISTANT
                    ? AppPreferences.ShortcutAction.SYSTEM_ASSISTANT.label + ": "
                            + assistantChoiceLabel(presenting, mode, source)
                    : action == AppPreferences.ShortcutAction.RUN_AUTOMATION
                    ? runAutomationLabel(target)
                    : action == AppPreferences.ShortcutAction.SEND_IR
                    ? sendIrLabel(target)
                    : presenting && action == AppPreferences.ShortcutAction.LAUNCH_APP
                            && actionCode(true, mode, source) == action.code
                    ? "Launch · " + targetLabel(target)
                    : labelForAction(source, action.code))
                    + (action.code == defaultCode(presenting, source)
                    ? "  ·  Default" : "");
        }
        int checked = -1;
        int currentCode = actionCode(presenting, mode, source);
        for (int index = 0; index < actions.size(); index++) {
            if (actions.get(index).code == currentCode) checked = index;
        }
        int[] sections = new int[actions.size()];
        String[] details = new String[actions.size()];
        for (int index = 0; index < actions.size(); index++) {
            AppPreferences.ShortcutAction action = actions.get(index);
            sections[index] = ShortcutActionChoices.slotSection(action, mode);
            details[index] = ShortcutActionChoices.detail(action, source);
            if (action == AppPreferences.ShortcutAction.TOGGLE_AI3D) labels[index] = "Toggle AI 3D";
        }
        return new ShortcutActionMenu.ModeList(labels, checked, sections, details, mode).withDestinations(actions);
    }

    private void finishActionChoice(boolean presenting, int mode, int source,
            AppPreferences.ShortcutAction selected) {
        if (selected == AppPreferences.ShortcutAction.SYSTEM_ASSISTANT) {
            showAssistantAssignment(presenting, mode, source);
        } else if (selected == AppPreferences.ShortcutAction.LAUNCH_APP) {
            showAppChoices(presenting, mode, source, selected);
        } else {
            saveAction(presenting, mode, source, selected);
            finishSelection(presenting, mode, source);
        }
    }

    private void finishExternalChoices(int source, ShortcutDraft draft) {
        lastExternalPickerMode = draft.current;
        int[] codes = new int[4];
        if (draft.pending().isEmpty()) return;
        for (int slot : ShortcutSlots.ALL) {
            codes[slot]=draft.code(slot);
            if (!draft.touched[slot] || draft.linked[slot]) continue;
            if (draft.indices[slot]<0) return;
            String target=draft.targets[slot];
            if (codes[slot]==DrawActions.LAUNCH_APP && LaunchTarget.parse(target)==null
                    || codes[slot]==DrawActions.SEND_IR && !RemoteShortcut.valid(target)
                    || codes[slot]==DrawActions.RUN_AUTOMATION && !DrawActions.validAutomationKey(target)
                    || codes[slot]==DrawActions.VOICE_ASSISTANT && draft.assistants[slot]==null) return;
        }
        AppPreferences.saveShortcutSlots(this,source,codes,draft.targets,draft.assistants,draft.touched,draft.linked);
        for (int slot:ShortcutSlots.ALL) if(draft.touched[slot]) {
            String duplicate=duplicateSource(true,slot,source,codes[slot]);
            if (duplicate!=null) Toast.makeText(this,"Also used by "+duplicate,Toast.LENGTH_SHORT).show();
        }
        applyAndRefresh();
    }

    private void chooseExternalApp(int mode, String selectedPackage,
            Consumer<String> chosen) {
        LaunchTargetPicker.show(this, "Choose what opens in "
                        + ShortcutSlots.title(mode),
                selectedPackage, chosen);
    }

    private String selectedAssistantLabel() {
        String packageName = selectedAssistantPackage();
        return packageName.isBlank() ? "Not selected" : appLabel(packageName);
    }

    private String selectedAssistantPackage() {
        for (String key : new String[] {"voice_interaction_service", "assistant"}) {
            String value = Settings.Secure.getString(getContentResolver(), key);
            android.content.ComponentName component = value == null ? null
                    : android.content.ComponentName.unflattenFromString(value);
            if (component != null) return component.getPackageName();
        }
        return "";
    }

    private String assistantChoiceLabel(boolean presenting, int mode, int source) {
        String packageName = presenting
                ? AppPreferences.getExternalAssistantPackage(this, mode, source)
                : AppPreferences.getStandaloneAssistantPackage(this, source);
        return assistantChoiceLabel(packageName);
    }

    private String assistantChoiceLabel(String packageName) {
        if (packageName.isBlank()) return "Android default (" + selectedAssistantLabel() + ")";
        // Already names its mode, so no "(voice)" style ending.
        if (AssistantChoices.isLive(packageName)) return AssistantChoices.liveLabel(packageName);
        return appLabel(packageName) + switch (AssistantChoices.section(packageName)) {
            case VOICE -> " (voice)";
            case AI_APP -> " (opens app)";
            case OTHER -> " (assistant screen)";
        };
    }

    private void showAssistantAssignment(boolean presenting, int mode, int source) {
        AssistantPicker.showShortcutChoice(this, !presenting,
                AppPreferences.getStandaloneAssistantPackage(this, source), packageName -> {
            AppPreferences.setStandaloneAssistantPackage(this, source, packageName);
            saveAction(presenting, mode, source, AppPreferences.ShortcutAction.SYSTEM_ASSISTANT);
            finishSelection(presenting, mode, source);
        });
    }

    private void saveAction(boolean presenting, int mode, int source,
            AppPreferences.ShortcutAction selected) {
        if (presenting) {
            AppPreferences.setExternalActionCode(this, mode,
                    source, selected.code);
            return;
        }
        if (source == SOURCE_BOTTOM_HOLD) {
            AppPreferences.setBottomHoldAction(this, selected);
            AppPreferences.setBottomCenterRecenter(this,
                    selected != AppPreferences.ShortcutAction.NONE);
        } else if (source == SOURCE_TOP_HOLD) {
            AppPreferences.setTopHoldAction(this, selected);
        } else if (source == SOURCE_LEFT_HOLD || source == SOURCE_RIGHT_HOLD) {
            AppPreferences.setSideHoldAction(this, source == SOURCE_RIGHT_HOLD, selected);
        } else if (source == SOURCE_LONG_HOME) {
            AppPreferences.HomeAction value = AppPreferences.HomeAction.fromCode(selected.code);
            if (presenting) AppPreferences.setExternalHomeAction(this, value);
            else AppPreferences.setStandaloneHomeAction(this, value);
        } else if (source == SOURCE_CENTER_HOME) {
            AppPreferences.setCenterHomeAction(this, presenting, selected);
        } else {
            AppPreferences.setCenterVolumeAction(this, presenting, selected);
        }
    }

    private void showAppChoices(boolean presenting, int mode, int source,
            AppPreferences.ShortcutAction selected) {
        LauncherAppPicker.show(this, "Choose an app",
                actionTarget(presenting, mode, source), 0, packageName -> {
                    if (presenting) {
                        AppPreferences.setExternalAppPackage(this, mode,
                                source, packageName);
                    } else if (source == SOURCE_LONG_HOME) {
                        AppPreferences.setHomeAppPackage(this, presenting, packageName);
                    } else if (source >= SOURCE_BOTTOM_HOLD) {
                        if (source == SOURCE_LEFT_HOLD || source == SOURCE_RIGHT_HOLD)
                            AppPreferences.setSideHoldAppPackage(this,
                                    source == SOURCE_RIGHT_HOLD, packageName);
                        else AppPreferences.setEdgeHoldAppPackage(this,
                                source == SOURCE_TOP_HOLD, packageName);
                    } else {
                        AppPreferences.setShortcutAppPackage(this, presenting,
                                source == SOURCE_CENTER_HOME, packageName);
                    }
                    saveAction(presenting, mode, source, selected);
                    finishSelection(presenting, mode, source);
                });
    }

    private void finishSelection(boolean presenting, int mode, int source) {
        String duplicate = duplicateSource(presenting, mode, source,
                actionCode(presenting, mode, source));
        if (duplicate != null) {
            Toast.makeText(this, "Also used by " + duplicate,
                    Toast.LENGTH_SHORT).show();
        }
        applyAndRefresh();
    }

    /** External launch target: "App", "App: Activity" or "App: Shortcut"; unavailable says so. */
    private String targetLabel(String stored) {
        LaunchTarget target = LaunchTarget.parse(stored);
        if (target == null) return stored == null || stored.isBlank()
                ? "Choose an app, activity or shortcut" : "Selected item unavailable";
        String app;
        try {
            app = getPackageManager().getApplicationLabel(
                    getPackageManager().getApplicationInfo(target.packageName, 0)).toString();
        } catch (Exception ignored) {
            return "App not installed";
        }
        return switch (target.kind) {
            case APP -> app;
            case SHORTCUT -> app + ": " + (target.label.isEmpty() ? "shortcut" : target.label);
            case ACTIVITY -> {
                String name = target.name.substring(target.name.lastIndexOf('.') + 1);
                try {
                    android.content.pm.ActivityInfo info = getPackageManager().getActivityInfo(
                            new android.content.ComponentName(target.packageName, target.name), 0);
                    if (info.labelRes != 0 || info.nonLocalizedLabel != null)
                        name = String.valueOf(info.loadLabel(getPackageManager()));
                } catch (Exception missing) {
                    yield app + ": activity unavailable";
                }
                yield app + ": " + name;
            }
        };
    }

    private String appLabel(String packageName) {
        if (packageName == null || packageName.isBlank()) return "Choose an installed app";
        try {
            return getPackageManager().getApplicationLabel(
                    getPackageManager().getApplicationInfo(packageName, 0)).toString();
        } catch (Exception ignored) {
            return "Selected app unavailable";
        }
    }

    /** One tap restores the card's three button shortcuts in both window modes; edge holds are separate. */
    private void resetExternalContext() {
        AppPreferences.resetExternalActions(this,
                ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.MULTI);
        applyAndRefresh();
        Toast.makeText(this, "All external shortcuts reset", Toast.LENGTH_SHORT).show();
    }

    private void resetEdgeHolds() {
        AppPreferences.resetExternalEdgeHolds(this,
                ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.MULTI);
        applyAndRefresh();
        Toast.makeText(this, "All edge holds reset", Toast.LENGTH_SHORT).show();
    }

    private void resetPodContext() {
        AppPreferences.setStandaloneHomeAction(
                this, AppPreferences.HomeAction.INAIR_DEFAULT);
        AppPreferences.setStandaloneAssistantPackage(this, SOURCE_LONG_HOME, "");
        AppPreferences.setCenterHomeAction(this, false,
                AppPreferences.ShortcutAction.PREFERRED_WIDGET);
        AppPreferences.setStandaloneAssistantPackage(this, SOURCE_CENTER_HOME, "");
        AppPreferences.setCenterVolumeAction(this, false,
                AppPreferences.ShortcutAction.NATIVE_DEFAULT);
        AppPreferences.setStandaloneAssistantPackage(this, SOURCE_CENTER_VOLUME, "");
        applyAndRefresh();
        Toast.makeText(this, "Default mappings restored", Toast.LENGTH_SHORT).show();
    }

    private void applyAndRefresh() {
        ControlOverlayService.refreshHomeButtonPolicy(this);
        PrivilegeBridge.get(this).configureWindowSceneAutomationFromPreferences();
        rebuild();
    }

    private LinearLayout.LayoutParams lp(int width, int heightDp, int topDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                width < 0 ? width : PodUi.dp(this, width),
                heightDp < 0 ? heightDp : PodUi.dp(this, heightDp));
        params.topMargin = PodUi.dp(this, topDp);
        return params;
    }

    /** Title + status share a line when they fit; the reset action sits beside them or wraps below. */
    private static final class ContextHeader extends ViewGroup {
        private final View title, state, action;
        private boolean actionBeside, stateInline;
        private int titleW, titleH, stateW, stateH, actionW, actionH, leftH;

        ContextHeader(Context context, View title, View state, View action) {
            super(context);
            this.title = title;
            this.state = state;
            this.action = action;
            addView(title);
            addView(state);
            addView(action);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int gap = PodUi.dp(getContext(), 8);
            int width = MeasureSpec.getSize(widthSpec);
            int avail = Math.max(0, width - getPaddingLeft() - getPaddingRight());
            action.measure(MeasureSpec.makeMeasureSpec(avail, MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            actionW = Math.max(action.getMeasuredWidth(), PodUi.dp(getContext(), 48));
            actionH = Math.max(action.getMeasuredHeight(), PodUi.dp(getContext(), HEADER_ACTION_DP));
            actionBeside = avail - actionW - gap >= PodUi.dp(getContext(), 150);
            int leftW = actionBeside ? avail - actionW - gap : avail;
            title.measure(MeasureSpec.makeMeasureSpec(leftW, MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            state.measure(MeasureSpec.makeMeasureSpec(leftW, MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            titleW = title.getMeasuredWidth();
            titleH = title.getMeasuredHeight();
            stateW = state.getMeasuredWidth();
            stateH = state.getMeasuredHeight();
            stateInline = titleW + gap + stateW <= leftW;
            leftH = stateInline ? Math.max(titleH, stateH) : titleH + stateH;
            action.measure(MeasureSpec.makeMeasureSpec(actionW, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(actionH, MeasureSpec.EXACTLY));
            int height = getPaddingTop() + getPaddingBottom()
                    + (actionBeside ? Math.max(leftH, actionH) : leftH + actionH);
            setMeasuredDimension(width, resolveSize(height, heightSpec));
        }

        private void place(View child, int x, int y, int w, int h, int width) {
            int left = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? width - x - w : x;
            child.layout(left, y, left + w, y + h);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int gap = PodUi.dp(getContext(), 8);
            int width = r - l;
            int avail = Math.max(0, width - getPaddingLeft() - getPaddingRight());
            int x = getPaddingLeft(), y = getPaddingTop();
            int bodyH = actionBeside ? Math.max(leftH, actionH) : leftH;
            int top = y + (bodyH - leftH) / 2;
            if (stateInline) {
                place(title, x, top + (leftH - titleH) / 2, titleW, titleH, width);
                place(state, x + titleW + gap, top + (leftH - stateH) / 2, stateW, stateH, width);
            } else {
                place(title, x, top, titleW, titleH, width);
                place(state, x, top + titleH, stateW, stateH, width);
            }
            if (actionBeside) {
                place(action, x + avail - actionW, y + (bodyH - actionH) / 2,
                        actionW, actionH, width);
            } else {
                place(action, x, y + leftH, actionW, actionH, width);
            }
        }
    }

    /**
     * Edge-hold card head: title block on the left and both actions on the right when the title
     * keeps a readable width; otherwise the actions go below it, left-aligned and side by side when
     * both fit, else stacked. Actions keep their natural width (never stretched) and the compact
     * header height, so the edge Reset matches the context cards' Reset; Touch zones follows it at 8dp.
     */
    private static final class EdgeCardHead extends ViewGroup {
        private final View titles, first, second;
        private int mode; // 0 inline, 1 below side by side, 2 below stacked

        EdgeCardHead(Context context, View titles, View first, View second) {
            super(context);
            this.titles = titles; this.first = first; this.second = second;
            addView(titles);
            addView(first);
            addView(second);
        }

        private int dp(float v) { return PodUi.dp(getContext(), v); }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec), gap = dp(8), row = dp(HEADER_ACTION_DP);
            int unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            first.measure(unspecified, MeasureSpec.makeMeasureSpec(row, MeasureSpec.EXACTLY));
            second.measure(unspecified, MeasureSpec.makeMeasureSpec(row, MeasureSpec.EXACTLY));
            int actions = first.getMeasuredWidth() + gap + second.getMeasuredWidth();
            mode = width >= dp(300) + dp(16) + actions ? 0 : width >= actions ? 1 : 2;
            int height;
            if (mode == 0) {
                titles.measure(MeasureSpec.makeMeasureSpec(width - dp(16) - actions, MeasureSpec.EXACTLY), unspecified);
                height = Math.max(titles.getMeasuredHeight(), row);
            } else {
                titles.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), unspecified);
                int available = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY);
                int fixedRow = MeasureSpec.makeMeasureSpec(row, MeasureSpec.EXACTLY);
                if (first.getMeasuredWidth() > width) first.measure(available, fixedRow);
                if (second.getMeasuredWidth() > width) second.measure(available, fixedRow);
                height = titles.getMeasuredHeight() + dp(10) + (mode == 1 ? row : row * 2 + gap);
            }
            setMeasuredDimension(width, resolveSize(height, heightSpec));
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int width = r - l, gap = dp(8);
            if (mode == 0) {
                int height = b - t;
                int ty = (height - titles.getMeasuredHeight()) / 2;
                titles.layout(0, ty, titles.getMeasuredWidth(), ty + titles.getMeasuredHeight());
                int y = (height - first.getMeasuredHeight()) / 2;
                int x = width - second.getMeasuredWidth();
                second.layout(x, y, width, y + second.getMeasuredHeight());
                x -= gap + first.getMeasuredWidth();
                first.layout(x, y, x + first.getMeasuredWidth(), y + first.getMeasuredHeight());
                return;
            }
            titles.layout(0, 0, width, titles.getMeasuredHeight());
            int y = titles.getMeasuredHeight() + dp(10);
            first.layout(0, y, first.getMeasuredWidth(), y + first.getMeasuredHeight());
            if (mode == 1) {
                int x = first.getMeasuredWidth() + gap;
                second.layout(x, y, x + second.getMeasuredWidth(), y + second.getMeasuredHeight());
            } else {
                y += first.getMeasuredHeight() + gap;
                second.layout(0, y, second.getMeasuredWidth(), y + second.getMeasuredHeight());
            }
        }
    }

    /** Centers bounded content on wide windows; uses the full width when narrower. */
    private static final class BoundedColumn extends LinearLayout {
        private final int maxContentWidth;

        BoundedColumn(Context context, int maxContentWidth) {
            super(context);
            this.maxContentWidth = maxContentWidth;
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int cap = maxContentWidth + getPaddingLeft() + getPaddingRight();
            int mode = MeasureSpec.getMode(widthSpec);
            if (mode != MeasureSpec.UNSPECIFIED && MeasureSpec.getSize(widthSpec) > cap) {
                widthSpec = MeasureSpec.makeMeasureSpec(cap,
                        mode == MeasureSpec.EXACTLY ? MeasureSpec.EXACTLY : MeasureSpec.AT_MOST);
            }
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    /** Unboxed affordance: only its colour changes on hover, focus and press. */
    private static final class ChevronDrawable extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final int size;

        private final android.content.res.ColorStateList colors;
        ChevronDrawable(int size, boolean customized) {
            colors=customized?CUSTOM_ARROW:GlassSurface.ROW_ARROW;
            this.size = size;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(Math.max(2f, size / 9f));
            paint.setColor(PodUi.SECONDARY);
        }

        @Override public void draw(Canvas canvas) {
            float cx = getBounds().exactCenterX();
            float cy = getBounds().exactCenterY();
            float unit = size / 18f;
            path.reset();
            path.moveTo(cx - 2.5f * unit, cy - 5f * unit);
            path.lineTo(cx + 2.5f * unit, cy);
            path.lineTo(cx - 2.5f * unit, cy + 5f * unit);
            canvas.drawPath(path, paint);
        }

        @Override public boolean isStateful() { return true; }

        @Override protected boolean onStateChange(int[] states) {
            int next = colors.getColorForState(states, PodUi.SECONDARY);
            if (paint.getColor() == next) return false;
            paint.setColor(next);
            invalidateSelf();
            return true;
        }

        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
