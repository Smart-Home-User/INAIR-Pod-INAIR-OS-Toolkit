package app.inairos.toolkit;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/** Gesture feedback and cursor preferences shown directly on the Custom gestures page. */
final class GesturePopupSettingsPanel extends LinearLayout {
    private final Activity host;
    private final AppPreferences.GesturePopupStyle[] styles =
            AppPreferences.GesturePopupStyle.values();
    private final AppPreferences.PopupDuration[] durations =
            AppPreferences.PopupDuration.values();
    private final PodUi.Selector styleSelector, durationSelector;
    private final TextView styleDetail;
    private final LinearLayout fullGuideCaution;
    private final LinearLayout previewSlot;
    private final MainGestureControlPair choicePair;
    private final LinearLayout cursorRow;
    private final Switch cursorSwitch;
    private final Button reset;
    private java.util.function.Consumer<Boolean> dirtyListener;
    private AppPreferences.GesturePopupStyle savedStyle;
    private AppPreferences.PopupDuration savedDuration;
    private boolean savedCursor, selectedCursor, binding;
    private int selectedStyle, selectedDuration;
    /** Receives the draft (not saved) style and duration, so a preview can follow it before Apply. */
    interface DraftListener {
        void onDraft(AppPreferences.GesturePopupStyle style, AppPreferences.PopupDuration duration);
    }
    private DraftListener draftListener;

    GesturePopupSettingsPanel(Activity host) {
        super(host);
        this.host = host;
        setTag("custom-gesture-settings");
        setOrientation(VERTICAL);
        setPadding(dp(16), dp(18), dp(16), dp(18));
        setBackground(PodUi.pageCard(17, host));
        savedStyle = AppPreferences.getGesturePopupStyle(host);
        savedDuration = AppPreferences.getPopupDuration(host);
        savedCursor = AppPreferences.shouldHideCustomCursor(host);
        selectedStyle = savedStyle.ordinal();
        selectedDuration = savedDuration.ordinal();
        selectedCursor = savedCursor;

        LinearLayout content = new LinearLayout(host);
        content.setOrientation(VERTICAL);

        TextView title = PodUi.readingText(host, "Popup & cursor", 17, PodUi.TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        // Guides and Gesture modes are page links, so they live in the page header.
        title.setTag("custom-gesture-card-title");
        content.addView(title, lp(-1, -2, 0));
        TextView intro = PodUi.readingText(host,
                "Choose feedback for gesture changes and recenter holds. Hold cues stay until release. Tap Save to keep your choices.",
                11.75f, PodUi.SECONDARY);
        intro.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        content.addView(intro, lp(-1, -2, 5));
        LinearLayout styleColumn = new LinearLayout(host);
        styleColumn.setOrientation(VERTICAL);
        styleColumn.addView(section("STYLE"), lp(-1, -2, 0));
        styleSelector = new PodUi.Selector(host, "Gesture popup style", index -> {
            selectedStyle = index;
            refreshSelection();
        });
        String[] styleLabels = new String[styles.length];
        for (int i = 0; i < styles.length; i++) styleLabels[i] = styles[i].label;
        styleSelector.setOptions(styleLabels);
        styleColumn.addView(selectorBox(styleSelector, 270), lp(-1, -2, 7));
        styleDetail = PodUi.readingText(host, "", 12.5f, PodUi.SECONDARY);
        styleColumn.addView(styleDetail, lp(-1, -2, 8));
        fullGuideCaution = new LinearLayout(host);
        fullGuideCaution.setOrientation(VERTICAL);
        fullGuideCaution.setPadding(dp(12), dp(10), dp(12), dp(10));
        fullGuideCaution.setBackground(PodUi.roundRect(Color.rgb(51, 43, 30),
                PodUi.WARNING, 13, host));
        fullGuideCaution.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        TextView cautionTitle = PodUi.readingText(host, "Full guide note", 12.5f,
                PodUi.WARNING);
        cautionTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        fullGuideCaution.addView(cautionTitle, lp(-1, -2, 0));
        TextView cautionBody = PodUi.readingText(host,
                "If INAIR does not report the display format, Toolkit assumes 2D for gesture and voice popups. An unreported 3D guide, voice card or recenter cue may look wrong. Compact is tried only if the full popup cannot open.",
                12, PodUi.TEXT);
        fullGuideCaution.addView(cautionBody, lp(-1, -2, 4));
        styleColumn.addView(fullGuideCaution, lp(-1, -2, 9));
        // Narrow layouts show the popup preview here: under the style choice, or (Automatic, with
        // Style and Duration side by side) in its own row below both, previews side by side.
        previewSlot = new LinearLayout(host);
        previewSlot.setOrientation(VERTICAL);
        previewSlot.setTag("custom-gesture-preview-slot");
        previewSlot.setVisibility(GONE);

        LinearLayout durationColumn = new LinearLayout(host);
        durationColumn.setOrientation(VERTICAL);
        durationColumn.addView(section("DURATION"), lp(-1, -2, 0));
        durationSelector = new PodUi.Selector(host, "Gesture popup duration", index -> {
            selectedDuration = index;
            refreshSelection();
        });
        String[] durationLabels = new String[durations.length];
        for (int i = 0; i < durations.length; i++) durationLabels[i] = durations[i].label;
        durationSelector.setOptions(durationLabels);
        durationColumn.addView(selectorBox(durationSelector, 190), lp(-1, -2, 7));
        TextView durationDetail = PodUi.readingText(host,
                "How long a completed gesture popup remains visible.", 12.5f, PodUi.SECONDARY);
        durationColumn.addView(durationDetail, lp(-1, -2, 8));
        choicePair = new MainGestureControlPair(host, styleColumn, durationColumn,
                PodUi.windowClass(host) == PodUi.WindowClass.PORTRAIT,
                320, 250);
        choicePair.setSlot(previewSlot);
        content.addView(choicePair, lp(-1, -2, 18));

        View divider = new View(host);
        divider.setBackgroundColor(PodUi.BORDER);
        content.addView(divider, lp(-1, dp(1), 14));
        LinearLayout cursorGroup = new LinearLayout(host);
        cursorGroup.setOrientation(VERTICAL);
        cursorGroup.addView(section("CURSOR"), lp(-1, -2, 0));
        cursorRow = new LinearLayout(host);
        cursorRow.setOrientation(HORIZONTAL);
        cursorRow.setGravity(Gravity.CENTER_VERTICAL);
        cursorRow.setMinimumHeight(dp(62));
        // Room for the hover highlight inside the row (the page's edge clips anything outside it).
        cursorRow.setPadding(dp(PodUi.HOVER_GAP_DP), dp(7), dp(PodUi.HOVER_GAP_DP), dp(7));
        cursorRow.setClickable(true);
        cursorRow.setFocusable(true);
        LinearLayout cursorCopy = new LinearLayout(host);
        cursorCopy.setOrientation(VERTICAL);
        TextView cursorTitle = PodUi.readingText(host,
                "Hide cursor in custom gestures", 14, PodUi.TEXT);
        cursorTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        cursorTitle.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        cursorCopy.addView(cursorTitle, lp(-1, -2, 0));
        TextView cursorDetail = PodUi.readingText(host,
                "Native Air Mouse and Trackpad keep their cursor", 12.5f, PodUi.SECONDARY);
        cursorDetail.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        cursorCopy.addView(cursorDetail, lp(-1, -2, 3));
        cursorRow.addView(cursorCopy, new LinearLayout.LayoutParams(0, -2, 1f));
        cursorSwitch = new Switch(host);
        cursorSwitch.setShowText(false);
        cursorSwitch.setContentDescription("Hide cursor in custom gestures");
        PodUi.switchColors(cursorSwitch);
        LinearLayout.LayoutParams switchParams = new LinearLayout.LayoutParams(-2, dp(48));
        switchParams.setMarginStart(dp(12));
        cursorRow.addView(cursorSwitch, switchParams);
        cursorSwitch.setOnCheckedChangeListener((button, checked) -> {
            if (!binding) {
                selectedCursor = checked;
                refreshSelection();
            }
        });
        cursorRow.setOnClickListener(v -> cursorSwitch.setChecked(!cursorSwitch.isChecked()));
        cursorGroup.addView(cursorRow, lp(-1, -2, 6));
        PodUi.hoverRow(cursorRow, cursorSwitch);  // Hover
        LinearLayout.LayoutParams cursorParams = lp(-1, -2, 12);
        cursorParams.gravity = Gravity.START;
        content.addView(cappedBox(cursorGroup, 330), cursorParams);

        // Save lives in the page header; Reset stays at the end of the form.
        reset = PodUi.button(host, "Reset settings", false);
        reset.setContentDescription("Reset gesture settings");
        reset.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 14f * PodUi.scale(host));
        reset.setBackground(PodUi.interactiveRect(Color.TRANSPARENT, PodUi.BORDER, 12, host));
        reset.setMinimumWidth(dp(120));
        LinearLayout.LayoutParams resetParams = lp(-2, dp(48), 16);
        resetParams.gravity = Gravity.START;
        content.addView(reset, resetParams);
        reset.setOnClickListener(v -> {
            selectedStyle = AppPreferences.GesturePopupStyle.AUTOMATIC.ordinal();
            selectedDuration = AppPreferences.PopupDuration.BRIEF.ordinal();
            selectedCursor = true;
            refreshSelection();
        });
        LinearLayout.LayoutParams contentParams = lp(-1, -2, 0);
        contentParams.gravity = Gravity.CENTER_HORIZONTAL;
        addView(cappedBox(content, 700), contentParams);
        refreshSelection();
    }

    /** Holder under the style choice for a preview that narrow layouts move into the form. */
    LinearLayout previewSlot() { return previewSlot; }

    void setDraftListener(DraftListener listener) {
        draftListener = listener;
        if (listener != null) listener.onDraft(styles[selectedStyle], durations[selectedDuration]);
    }

    /** Reports whether the draft differs from what is saved, now and after every change. */
    void setDirtyListener(java.util.function.Consumer<Boolean> listener) {
        dirtyListener = listener;
        if (listener != null) listener.accept(hasUnsavedChanges());
    }

    void save() { applyChanges(); }

    boolean hasUnsavedChanges() {
        return styles[selectedStyle]!=savedStyle || durations[selectedDuration]!=savedDuration || selectedCursor!=savedCursor;
    }
    boolean closeMenus() {
        boolean open=styleSelector.isOpen()||durationSelector.isOpen();styleSelector.close();durationSelector.close();return open;
    }
    void saveDraft(android.os.Bundle out) {
        out.putInt("gesture_style_draft",selectedStyle);out.putInt("gesture_duration_draft",selectedDuration);out.putBoolean("gesture_cursor_draft",selectedCursor);
    }
    void restoreDraft(android.os.Bundle state) {
        if(state==null)return;
        int style=state.getInt("gesture_style_draft",selectedStyle),duration=state.getInt("gesture_duration_draft",selectedDuration);
        if(style>=0&&style<styles.length)selectedStyle=style;
        if(duration>=0&&duration<durations.length)selectedDuration=duration;
        selectedCursor=state.getBoolean("gesture_cursor_draft",selectedCursor);refreshSelection();
    }

    void refreshFromPreferences() {
        // Returning from Gesture guides should not erase a draft on this page.
        if (styles[selectedStyle] != savedStyle || durations[selectedDuration] != savedDuration
                || selectedCursor != savedCursor) return;
        savedStyle = AppPreferences.getGesturePopupStyle(host);
        savedDuration = AppPreferences.getPopupDuration(host);
        savedCursor = AppPreferences.shouldHideCustomCursor(host);
        selectedStyle = savedStyle.ordinal();
        selectedDuration = savedDuration.ordinal();
        selectedCursor = savedCursor;
        refreshSelection();
    }

    private int dp(int value) { return PodUi.dp(host, value); }

    private LinearLayout.LayoutParams lp(int width, int height, int topDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, height);
        params.topMargin = dp(topDp);
        return params;
    }

    private LinearLayout selectorBox(PodUi.Selector selector, int maximumDp) {
        LinearLayout box = new LinearLayout(host) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int cap = Math.min(dp(maximumDp), selector.preferredWidthPx());
                if (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED
                        && MeasureSpec.getSize(widthSpec) > cap)
                    widthSpec = MeasureSpec.makeMeasureSpec(cap, MeasureSpec.EXACTLY);
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        box.setOrientation(VERTICAL);
        box.addView(selector, new LinearLayout.LayoutParams(-1, -2));
        return box;
    }

    private LinearLayout cappedBox(View child, int maximumDp) {
        LinearLayout box = new LinearLayout(host) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int cap = dp(maximumDp);
                if (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED
                        && MeasureSpec.getSize(widthSpec) > cap)
                    widthSpec = MeasureSpec.makeMeasureSpec(cap, MeasureSpec.EXACTLY);
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        box.setOrientation(VERTICAL);
        box.addView(child, new LinearLayout.LayoutParams(-1, -2));
        return box;
    }

    private TextView section(String label) {
        TextView heading = PodUi.readingText(host, label, 12.5f, PodUi.SECONDARY);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        heading.setLetterSpacing(.08f);
        heading.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        return heading;
    }

    private void refreshSelection() {
        styleSelector.setSelectedIndex(selectedStyle);
        durationSelector.setSelectedIndex(selectedDuration);
        String[] details = {
                "Shows the full gesture guide when the display format can be confirmed; otherwise a compact notice. Voice cards do the same.",
                "Shows how to perform gestures as you switch modes. Voice cards stay in view the same way.",
                "Shows the gesture name and brief recenter cues. Voice cards use the one-line banner."
        };
        styleDetail.setText(details[selectedStyle]);
        choicePair.setSlotSpans(styles[selectedStyle] == AppPreferences.GesturePopupStyle.AUTOMATIC
                && durations[selectedDuration] != AppPreferences.PopupDuration.OFF);
        fullGuideCaution.setVisibility(styles[selectedStyle]
                == AppPreferences.GesturePopupStyle.FULL_GUIDE
                && savedStyle != AppPreferences.GesturePopupStyle.FULL_GUIDE
                ? VISIBLE : GONE);
        binding = true;
        cursorSwitch.setChecked(selectedCursor);
        binding = false;
        cursorRow.setContentDescription("Hide cursor in custom gestures, "
                + (selectedCursor ? "on" : "off") + ". Pending until Save.");
        boolean changed = styles[selectedStyle] != savedStyle
                || durations[selectedDuration] != savedDuration || selectedCursor != savedCursor;
        if (dirtyListener != null) dirtyListener.accept(changed);
        reset.setEnabled(selectedStyle != AppPreferences.GesturePopupStyle.AUTOMATIC.ordinal()
                || selectedDuration != AppPreferences.PopupDuration.BRIEF.ordinal()
                || !selectedCursor);
        if (draftListener != null) draftListener.onDraft(styles[selectedStyle], durations[selectedDuration]);
    }

    private void applyChanges() {
        AppPreferences.GesturePopupStyle nextStyle = styles[selectedStyle];
        AppPreferences.PopupDuration nextDuration = durations[selectedDuration];
        boolean styleChanged = nextStyle != savedStyle;
        boolean durationChanged = nextDuration != savedDuration;
        boolean cursorChanged = selectedCursor != savedCursor;
        if (!styleChanged && !durationChanged && !cursorChanged) return;
        if (styleChanged) AppPreferences.setGesturePopupStyle(host, nextStyle);
        if (durationChanged) AppPreferences.setPopupDuration(host, nextDuration);
        if (cursorChanged) {
            AppPreferences.setHideCustomCursor(host, selectedCursor);
            PrivilegeBridge.get(host).setHideCursorInCustomMode(selectedCursor);
        }
        if (styleChanged || durationChanged)
            ControlOverlayService.refreshFeedbackPolicy(host);
        savedStyle = nextStyle;
        savedDuration = nextDuration;
        savedCursor = selectedCursor;
        refreshSelection();
        Toast.makeText(host, "Custom gesture settings saved", Toast.LENGTH_SHORT).show();
        if (durationChanged && nextDuration != AppPreferences.PopupDuration.OFF)
            new ExternalModeBanner(host).showActivated(
                    "D-PAD", "Double-tap center for OK · Swipe direction", -1);
    }

}
