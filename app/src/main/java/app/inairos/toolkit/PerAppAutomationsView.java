package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.PathShape;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.TextView;
import java.util.regex.Pattern;

/** Shows the saved library, its empty state, or the selected app's editor. */
@android.annotation.SuppressLint("ViewConstructor") // The activity supplies the callbacks for the empty state.
final class PerAppAutomationsView extends LinearLayout {
    private static final int LIST_MAX_DP = 1160;
    private static final int EDITOR_MAX_DP = 600;
    private static final int WIDE_EDITOR_MAX_DP = 760;
    /** From this width (Landscape, Widescreen) Search and Filter sit in the top bar. */
    static final int HEADER_CONTROLS_DP = 720;
    private android.widget.FrameLayout headerSlot;
    private boolean controlsInHeader, placementPending;
    final LinearLayout listControls, editorRows, footer;
    final AutomationRuleList rules;
    private final LinearLayout panes, editorPane;
    private final ToolkitScrollView emptyPane;
    /** The first-use content: the display cards above the "No automations yet" message, scrolling together. */
    private final LinearLayout emptyContent, emptyMessage;
    private final Button emptyAdd;
    private final RelativeLayout controlsStrip;
    private final ToolkitScrollView editorScroll;
    private AutomationListControls searchControls;
    private boolean selected, hasSavedRules;
    /** The External display cards, above the app rules (also in the first-use state). */
    private LinearLayout displaySection;
    /** The rule list and, while it shows, the display cards over its top that scroll away with it. */
    private final ListFrame listFrame;
    private boolean displayOverList;
    private boolean displayShown = true;
    private boolean returnFocusToList;

    /** A card's actions: light grey, lighter than its status line and dimmer than its white title. */
    static final int ACTIONS_TEXT = Color.rgb(196, 204, 214);
    /** A card set only for the other window mode, on a mode tab. */
    static final float DIM_ALPHA = 0.62f;

    /**
     * Each "Label: value" stays whole and a line never starts with "·"; The labels are bold (same length,
     * so the label spans found in the plain text line up).
     */
    static CharSequence styledSummary(String text) {
        android.text.SpannableStringBuilder styled = new android.text.SpannableStringBuilder(keepItemsTogether(text));
        var labels = SavedRuleRow.SUMMARY_LABEL.matcher(text);
        while (labels.find()) {
            styled.setSpan(new StyleSpan(Typeface.BOLD), labels.start(1), labels.end(1),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return styled;
    }

    @android.annotation.SuppressLint("ViewConstructor") // Populated with an app and saved rule in code.
    static final class SavedRuleRow extends LinearLayout {
        /** The "Last triggered" line; dimmer than the summary. */
        private static final int STATUS_TEXT = Color.rgb(153, 165, 178);
        private static final Pattern SUMMARY_LABEL = Pattern.compile("(?:^| · )([^:·]+:)(?= )");
        final ImageView icon;
        String boundPackage;
        private final LinearLayout labels, nameColumn;
        private final TextView name, summary;
        /** "Last triggered 5 min ago", "Not triggered yet" or "Turned off"; one line under the summary in
         *  stacked cards, under the name when name and summary share a line. */
        private final TextView status, inlineStatus;
        /** The title is the automation's own name (always one line, "…" when long). */
        private boolean aliasTitle;
        /** Turns this app's saved rules off and back on without opening the rule. */
        final android.widget.Switch onSwitch;
        /** The card's menu (Edit, Run now, Remove automation); long press opens it too. */
        final android.widget.ImageButton more;
        private java.util.function.BiConsumer<String, Boolean> toggle;
        private java.util.function.BiConsumer<View, String> menu;
        private boolean gridCard, binding, inlineShown;
        /** Lines the summary takes in a grid card: 2 with actions, 1 with only a named card's app, 0 without. */
        private int summaryLines = 2;

        SavedRuleRow(Context context) {
            super(context);
            setTag("automation-saved-rule");
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(PodUi.dp(context, 48));
            int inset = PodUi.dp(context, 12);
            int padding = PodUi.dp(context, 6);
            setPadding(inset, padding, inset, padding);
            // The switch and ⋮ reach into this padding for their 48 dp targets; without this the row cut
            // off the ⋮ highlight's right side (and 2 dp of its top and bottom).
            setClipToPadding(false);
            setFocusable(false); // ListView owns keyboard focus and selection.
            setDefaultFocusHighlightEnabled(false);

            icon = new ImageView(context);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            icon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            int iconSize = PodUi.dp(context, 32);
            LayoutParams iconParams = new LayoutParams(iconSize, iconSize);
            iconParams.setMarginEnd(PodUi.dp(context, 8));
            addView(icon, iconParams);

            labels = new LinearLayout(context);
            labels.setGravity(Gravity.CENTER_VERTICAL);
            labels.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            nameColumn = new LinearLayout(context);
            nameColumn.setOrientation(VERTICAL);
            name = PodUi.readingText(context, "", 14, PodUi.TEXT);
            name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            inlineStatus = statusText(context);
            inlineStatus.setVisibility(GONE);
            nameColumn.addView(name, new LayoutParams(-1, -2));
            nameColumn.addView(inlineStatus, new LayoutParams(-1, -2));
            summary = PodUi.readingText(context, "", 13, ACTIONS_TEXT);  // Lighter than the status line
            summary.setTag("automation-rule-summary");
            ActionListPopup.attach(summary, new ActionListPopup.Host() {
                @Override public void edit(String owner, String tab) { if (actions != null) actions.edit(owner, tab); }
                @Override public ActionListPopup.Run run(String owner, String tab) {
                    return actions == null ? null : actions.run(owner, tab);
                }
            });
            status = statusText(context);
            status.setTag("automation-rule-status");
            labels.addView(nameColumn, new LayoutParams(-1, -2));
            labels.addView(summary, new LayoutParams(-1, -2));
            labels.addView(status, new LayoutParams(-1, -2));
            addView(labels, new LayoutParams(0, -2, 1f));

            onSwitch = new android.widget.Switch(context);
            onSwitch.setTag("automation-rule-switch");
            PodUi.styleSwitch(onSwitch);
            onSwitch.setShowText(false);
            // The grid owns keyboard focus; the row's accessibility action and Space toggle it from the keyboard.
            onSwitch.setFocusable(false);
            onSwitch.setMinWidth(PodUi.dp(context, 48));
            onSwitch.setMinHeight(PodUi.dp(context, 48));
            onSwitch.setGravity(Gravity.CENTER);
            onSwitch.setOnCheckedChangeListener((view, checked) -> {
                if (!binding && toggle != null && boundPackage != null) toggle.accept(boundPackage, checked);
            });
            LayoutParams switchParams = new LayoutParams(-2, PodUi.dp(context, 48));
            switchParams.setMarginStart(PodUi.dp(context, 8));
            // The 48 dp target uses the card's own top and bottom padding, so the switch adds no height.
            switchParams.topMargin = -padding;
            switchParams.bottomMargin = -padding;
            // The card opens the editor, so it lights up, except over the switch, which shows its halo.
            addView(onSwitch, switchParams);

            more = new android.widget.ImageButton(context);
            more.setTag("automation-rule-more");
            more.setImageResource(R.drawable.ic_more_vert);
            more.setImageTintList(PodUi.iconFeedbackTint(PodUi.SECONDARY));
            more.setBackground(moreHighlight(context));
            more.setScaleType(ImageView.ScaleType.CENTER);
            more.setFocusable(false); // the grid owns focus; the Menu key and long press open the same menu
            more.setOnClickListener(view -> { if (menu != null && boundPackage != null) menu.accept(more, boundPackage); });
            int target = PodUi.dp(context, 48);
            LayoutParams moreParams = new LayoutParams(PodUi.dp(context, 36), target);
            moreParams.topMargin = -padding;
            moreParams.bottomMargin = -padding;
            // 8 dp from the card's edge, as on the display cards.
            moreParams.setMarginEnd(-PodUi.dp(context, 4));
            addView(more, moreParams);
            setOnLongClickListener(view -> {
                if (menu == null || boundPackage == null) return false;
                menu.accept(more, boundPackage);
                return true;
            });
        }

        void setMenu(java.util.function.BiConsumer<View, String> menu) { this.menu = menu; }

        /** The card's tab counts open their action lists; their buttons go to the page. */
        private ActionListPopup.Host actions;
        void setActions(ActionListPopup.Host actions) { this.actions = actions; }

        /** The Menu key opens the focused card's menu. */
        boolean openMenuFromKeyboard() {
            if (menu == null || boundPackage == null) return false;
            menu.accept(more, boundPackage);
            return true;
        }

        private static TextView statusText(Context context) {
            TextView text = PodUi.readingText(context, "", 12, STATUS_TEXT);
            text.setMaxLines(1);
            text.setEllipsize(TextUtils.TruncateAt.END);
            return text;
        }

        void setToggle(java.util.function.BiConsumer<String, Boolean> toggle) { this.toggle = toggle; }

        /** The keyboard and accessibility route to the switch (it isn't focusable inside the grid). */
        boolean toggleFromKeyboard() {
            if (boundPackage == null || toggle == null) return false;
            onSwitch.setChecked(!onSwitch.isChecked());
            return true;
        }

        void bind(AutomationRuleList.Item item, boolean active) {
            if (boundPackage == null || active != isActivated()) {
                setActivated(active);
                // A card with a rule of its own lights up on hover too (it was a plain face).
                setBackground(active
                        ? GlassSurface.activeRow(getContext(), 12)
                        : PodUi.interactivePageCard(12, getContext()));
                name.setTextColor(active ? PodUi.ACTIVE : PodUi.TEXT);
            }
            // Recycled for another automation: an open action list belonged to the old one.
            if (boundPackage != null && !boundPackage.equals(item.pkg())) {
                ActionListPopup.dismissFor(summary);
                ActionListPopup.dismissFor(more);  // Show actions from its menu
            }
            boundPackage = item.pkg();
            binding = true;
            onSwitch.setChecked(item.on());
            binding = false;
            onSwitch.setContentDescription(item.name() + " automation");
            more.setContentDescription("More options for " + item.name());
            more.setTooltipText("More options");
            status.setText(item.status());
            inlineStatus.setText(item.status());
            // Part of the latest run was skipped or not confirmed.
            int statusColor = !item.on() ? PodUi.DISABLED_TEXT : item.warning() ? PodUi.WARNING : STATUS_TEXT;
            status.setTextColor(statusColor);
            inlineStatus.setTextColor(statusColor);
            // A named automation's name is the title; the app moves down in grey before the actions.
            aliasTitle = !item.alias().isEmpty();
            name.setText(aliasTitle ? item.alias() : item.name());
            applyTitleLines();
            android.text.SpannableStringBuilder styled = new android.text.SpannableStringBuilder();
            if (aliasTitle) {
                styled.append(item.name().replace(' ', '\u00a0'));
                styled.setSpan(new android.text.style.ForegroundColorSpan(PodUi.SECONDARY), 0, styled.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                if (!item.summary().isEmpty()) styled.append("\u00a0\u00b7 ");
            }
            String spoken = item.summary();
            if (!item.lists().isEmpty()) {
                // Action details off: a cyan count per tab ("Opens · 3 actions") that opens its list.
                if (aliasTitle && styled.length() > 0 && item.summary().isEmpty()) styled.append("\u00a0· ");
                android.text.SpannableStringBuilder tabs = new android.text.SpannableStringBuilder();
                java.util.List<String> words = new java.util.ArrayList<>();
                for (ActionList list : item.lists()) {
                    ActionListPopup.appendTab(tabs, list.tab(), "", item.pkg(), aliasTitle ? item.alias() : item.name(), list);
                    words.add(list.spoken());
                }
                styled.append(tabs);
                if (!item.summary().isEmpty()) styled.append("\u00a0\u00a0").append(item.summary());  // "+ Video apps"
                spoken = String.join(". ", words) + (item.summary().isEmpty() ? "" : ". " + item.summary());
            } else styled.append(styledSummary(item.summary()));
            summary.setText(styled);
            // With action details off, a card shows its counts (or just a named card's app) and its status.
            summaryLines = !item.lists().isEmpty() ? 1 : !item.summary().isEmpty() ? 2 : aliasTitle ? 1 : 0;
            summary.setVisibility(summaryLines == 0 ? GONE : VISIBLE);
            summary.setMinLines(gridCard ? summaryLines : 0);
            setAlpha(item.dim() ? DIM_ALPHA : 1f);  // Set only for the other window mode
            setContentDescription((aliasTitle ? item.alias() + ", " : "") + item.name() + ", " + spoken
                    + (item.status().isEmpty() ? "" : ", " + item.status()));
        }

        @Override public void onInitializeAccessibilityNodeInfo(android.view.accessibility.AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                    R.id.automation_rule_toggle, onSwitch.isChecked() ? "Turn off automation" : "Turn on automation"));
        }

        @Override public boolean performAccessibilityAction(int action, android.os.Bundle arguments) {
            if (action == R.id.automation_rule_toggle) return toggleFromKeyboard();
            return super.performAccessibilityAction(action, arguments);
        }

        @Override public CharSequence getAccessibilityClassName() { return Button.class.getName(); }

        void useGridCard(boolean grid) {
            if (gridCard == grid) return;
            gridCard = grid;
            applyTitleLines();
            summary.setMaxLines(grid ? 2 : Integer.MAX_VALUE);
            // A summary that fits on one line still reserves the second, so the status lines up across the row.
            summary.setMinLines(grid ? 2 : 0);
            summary.setEllipsize(grid ? TextUtils.TruncateAt.END : null);
        }

        /** One title line in grid cards and for a named automation, else as many as the app name needs. */
        private void applyTitleLines() {
            boolean one = gridCard || aliasTitle;
            name.setMaxLines(one ? 1 : Integer.MAX_VALUE);
            name.setEllipsize(one ? TextUtils.TruncateAt.END : null);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            Context context = getContext();
            int available = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight()
                    - PodUi.dp(context, 40) // 32dp icon + 8dp gap
                    - PodUi.dp(context, 56); // 48dp switch + 8dp gap
            boolean inline = !gridCard && available >= PodUi.dp(context, 300);
            labels.setOrientation(inline ? HORIZONTAL : VERTICAL);
            if (inline != inlineShown || status.getVisibility() == inlineStatus.getVisibility()) {
                inlineShown = inline;
                status.setVisibility(inline ? GONE : VISIBLE);
                inlineStatus.setVisibility(inline ? VISIBLE : GONE);
            }
            LayoutParams nameParams = (LayoutParams) nameColumn.getLayoutParams();
            nameParams.width = inline ? 0 : -1;
            nameParams.weight = inline ? 1f : 0f;
            LayoutParams summaryParams = (LayoutParams) summary.getLayoutParams();
            summaryParams.width = inline ? Math.min(available * 45 / 100, PodUi.dp(context, 232)) : -1;
            summary.setGravity((inline ? Gravity.END : Gravity.START) | Gravity.CENTER_VERTICAL);
            if (gridCard) {
                int lines = name.getLineHeight() + summaryLines * summary.getLineHeight() + status.getLineHeight();
                int height = lines + getPaddingTop() + getPaddingBottom() + PodUi.dp(context, 4);
                heightSpec = MeasureSpec.makeMeasureSpec(Math.max(getMinimumHeight(), height), MeasureSpec.EXACTLY);
            }
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    PerAppAutomationsView(Context context, Runnable addRule, Runnable manageRules) {
        this(context, addRule, manageRules, null);
    }

    /** {@code openGroups}: 953's "App groups ›" beside Manage defaults on the first-use page (null: none). */
    PerAppAutomationsView(Context context, Runnable addRule, Runnable manageRules, Runnable openGroups) {
        super(context);
        setOrientation(VERTICAL);
        controlsStrip = new RelativeLayout(context);
        LayoutParams stripParams = new LayoutParams(-1, -2);
        stripParams.topMargin = dp(8);
        addView(controlsStrip, stripParams);
        listControls = column(context);
        listControls.setTag("automation-list-actions");
        controlsStrip.addView(listControls, new RelativeLayout.LayoutParams(-1, -2));
        panes = new LinearLayout(context);
        panes.setOrientation(VERTICAL);
        panes.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        addView(panes, new LayoutParams(-1, 0, 1f));
        rules = new AutomationRuleList(context);
        listFrame = new ListFrame(context);
        listFrame.addView(rules, new android.widget.FrameLayout.LayoutParams(-1, -1));
        panes.addView(listFrame, new LayoutParams(-1, -1));
        rules.onScrolled(this::followListScroll);

        emptyPane = scroll(context);
        emptyPane.setTag("automation-empty-state");
        emptyPane.setFillViewport(true);
        emptyContent = column(context);
        emptyContent.setGravity(Gravity.CENTER_HORIZONTAL);
        emptyPane.addView(emptyContent, new android.widget.FrameLayout.LayoutParams(-1, -2));
        LinearLayout empty = column(context);
        emptyMessage = empty;
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(20), dp(12), dp(20), dp(36));
        // The message fills the space below the cards and stays centered in it.
        emptyContent.addView(empty, new LayoutParams(-1, 0, 1f));
        emptyTitle = PodUi.readingText(context, EMPTY_TITLE, 20, PodUi.TEXT);
        emptyTitle.setTag("automation-empty-title");
        emptyTitle.setAccessibilityHeading(true);
        emptyTitle.setGravity(Gravity.CENTER);
        empty.addView(emptyTitle, new LayoutParams(-1, -2));
        TextView explanation = PodUi.readingText(context,
                "Choose an app and set what happens when it opens.", 14, PodUi.SECONDARY);
        explanation.setGravity(Gravity.CENTER);
        LayoutParams explanationParams = new LayoutParams(-1, -2);
        explanationParams.topMargin = dp(6);
        empty.addView(explanation, explanationParams);
        emptyAdd = addAutomationButton(context, addRule);
        emptyAdd.setTag("automation-empty-add");
        LayoutParams addParams = new LayoutParams(-2, -2);
        addParams.topMargin = dp(18);
        empty.addView(emptyAdd, addParams);
        Button manage = PodUi.button(context, PerAppAutomationsActivity.MANAGE_DEFAULTS, false);
        manage.setBackground(PodUi.interactiveRect(Color.TRANSPARENT, Color.TRANSPARENT, 8, context));
        manage.setTextColor(PodUi.iconFeedbackTint(PodUi.CYAN));
        manage.setMinHeight(dp(48));
        manage.setOnClickListener(view -> manageRules.run());
        // App groups (their own page) beside Manage defaults.
        LinearLayout links = new LinearLayout(context);
        links.setGravity(Gravity.CENTER);
        if (openGroups != null) {
            emptyGroups = PodUi.button(context, PerAppAutomationsActivity.GROUPS_TITLE + " ›", false);
            emptyGroups.setTag("automation-empty-groups");
            emptyGroups.setBackground(PodUi.interactiveRect(Color.TRANSPARENT, Color.TRANSPARENT, 8, context));
            emptyGroups.setTextColor(PodUi.iconFeedbackTint(PodUi.CYAN));  // Cyan like the list's link
            emptyGroups.setMinHeight(dp(48));
            emptyGroups.setOnClickListener(view -> openGroups.run());
            links.addView(emptyGroups, new LayoutParams(-2, -2));
        }
        links.addView(manage, new LayoutParams(-2, -2));
        empty.addView(links, new LayoutParams(-2, -2));
        panes.addView(emptyPane, new LayoutParams(-1, -1));

        editorPane = column(context);
        editorScroll = scroll(context);
        editorScroll.setFillViewport(true);
        editorRows = column(context);
        editorRows.setGravity(Gravity.CENTER_VERTICAL);
        inset(editorRows);
        editorScroll.addView(editorRows);
        // The editor keeps its spacing and scrolls; tightening its gaps when it barely overflowed squeezed the
        // Run now / Back row below its 48 dp (widescreen, once the name row moved to the bottom of the card).
        editorScroll.excludeFromSlackFit(editorRows);
        editorPane.addView(editorScroll, new LayoutParams(-1, 0, 1f));
        footer = column(context);
        footer.setOrientation(HORIZONTAL);
        footer.setPadding(dp(16), dp(4), dp(16), dp(10));
        footer.setBackgroundColor(PodUi.SURFACE_RAISED);
        footer.setVisibility(GONE);
        editorPane.addView(footer, new LayoutParams(-1, -2));
        panes.addView(editorPane, new LayoutParams(-1, -1));
        updateSections();
    }

    static Button addAutomationButton(Context context, Runnable action) {
        Button add = PodUi.button(context, ADD_LABEL, false);
        add.setMinHeight(PodUi.dp(context, 48));
        add.setTextColor(PodUi.iconFeedbackTint(PodUi.CYAN));
        add.setBackground(PodUi.interactiveRect(Color.TRANSPARENT, Color.TRANSPARENT, 12, context));
        Path plus = new Path();
        plus.moveTo(2, 7);
        plus.lineTo(12, 7);
        plus.moveTo(7, 2);
        plus.lineTo(7, 12);
        ShapeDrawable icon = new ShapeDrawable(new PathShape(plus, 14, 14));
        icon.getPaint().setStyle(Paint.Style.STROKE);
        icon.getPaint().setStrokeCap(Paint.Cap.ROUND);
        icon.getPaint().setStrokeWidth(1.75f);
        icon.getPaint().setColor(PodUi.CYAN);
        int size = PodUi.dp(context, 14);
        icon.setBounds(0, 0, size, size);
        add.setCompoundDrawablesRelative(icon, null, null, null);
        add.setCompoundDrawablePadding(PodUi.dp(context, 8));
        add.setOnClickListener(view -> action.run());
        return add;
    }

    /**
     * Lets the list actions draw a hover highlight a few dp past the grid edge (into the page gutter), so a
     * text button can line its label up with the cards and still have even padding.
     */
    void allowEdgeBleed() {
        listControls.setClipChildren(false);
        controlsStrip.setClipChildren(false);
    }

    void setSearchControls(AutomationListControls controls) {
        searchControls = controls;
        controls.setTag("automation-header-filters");
        controls.setId(View.generateViewId());
        controlsStrip.addView(controls, 0, new RelativeLayout.LayoutParams(-1, -2));
    }

    /** The space after the page title where Search and Filter go when the window is wide enough. */
    void setHeaderSlot(android.widget.FrameLayout slot) {
        headerSlot = slot;
        // The centred width depends on where the title ends, known only once the top bar is laid out; sizing
        // returns early when nothing changes, so this settles after one pass.
        if (slot.getParent() instanceof View row)
            row.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                if (controlsInHeader) post(this::sizeHeaderControls);
            });
        updateSections();
    }

    private boolean wantsHeaderControls(int width) {
        return headerSlot != null && searchControls != null && width >= dp(HEADER_CONTROLS_DP)
                && width >= searchControls.minimumInlineWidth() + dp(220);
    }

    /** Moves the same live Search and Filter between the top bar and the body, keeping focus and text. */
    private void placeSearchControls() {
        placementPending = false;
        if (searchControls == null) return;
        boolean header = wantsHeaderControls(getWidth());
        if (header == controlsInHeader) {
            if (header) sizeHeaderControls();
            return;
        }
        View focused = searchControls.findFocus();
        if (searchControls.getParent() instanceof android.view.ViewGroup parent) parent.removeView(searchControls);
        controlsInHeader = header;
        if (header) {
            headerSlot.addView(searchControls, new android.widget.FrameLayout.LayoutParams(
                    -1, -2, Gravity.CENTER_VERTICAL | Gravity.END));
            sizeHeaderControls();
        } else {
            controlsStrip.addView(searchControls, 0, new RelativeLayout.LayoutParams(-1, -2));
        }
        updateSections();
        requestLayout();
        if (focused != null) focused.requestFocus();
    }

    /** Use the space between the title and the trailing edge of the card grid. */
    private void sizeHeaderControls() {
        if (!controlsInHeader || !(headerSlot.getParent() instanceof LinearLayout row) || row.getWidth() == 0) return;
        int gutter = Math.max(dp(12), (getWidth() - Math.min(getWidth(), dp(LIST_MAX_DP))) / 2 + dp(12));
        int end = Math.max(0, gutter - row.getPaddingRight());
        int controls = Math.max(1, row.getWidth() - end - row.getPaddingRight()
                - Math.max(gutter, titleTextEnd(row) + dp(24)));
        LinearLayout.LayoutParams slotParams = (LinearLayout.LayoutParams) headerSlot.getLayoutParams();
        android.widget.FrameLayout.LayoutParams params =
                (android.widget.FrameLayout.LayoutParams) searchControls.getLayoutParams();
        if (slotParams.getMarginEnd() == end && params.width == controls) return;
        slotParams.setMarginEnd(end);
        headerSlot.setLayoutParams(slotParams);
        params.width = controls;
        searchControls.setLayoutParams(params);
    }

    /** Where the title's text ends in the top bar (the furthest text before the controls, in row coordinates). */
    private int titleTextEnd(LinearLayout row) {
        int end = 0;
        for (int i = row.indexOfChild(headerSlot) - 1; i >= 0; i--) end = Math.max(end, textEnd(row.getChildAt(i), 0));
        return end;
    }

    /** PodUi.pageHeader wraps the title in a box, so this looks inside; {@code left} is the parent's row offset. */
    private static int textEnd(View view, int left) {
        if (view.getVisibility() != VISIBLE) return 0;
        int start = left + view.getLeft();
        if (view instanceof TextView text && text.getText().length() > 0)
            return start + text.getPaddingLeft()
                    + (int) Math.ceil(text.getPaint().measureText(text.getText().toString()));
        int end = 0;
        if (view instanceof android.view.ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) end = Math.max(end, textEnd(group.getChildAt(i), start));
        return end;
    }

    void showEditor(boolean next) {
        if (next == selected) return;
        if (next) returnFocusToList = rules.hasFocus();
        selected = next;
        updateSections();
        if (!next && returnFocusToList) {
            returnFocusToList = false;
            post(() -> {
                if (rules.isShown() && !isInTouchMode()) rules.requestFocus();
            });
        }
    }

    void setDisplaySection(LinearLayout section) {
        displaySection = section;
        // Below the count, Add automation and Manage defaults row, above the app rules.
        // Over the list while rules show, above the first-use message otherwise.
        emptyContent.addView(section, 0, new LayoutParams(-1, -2));
        // The list reserves the cards' height while they sit over it.
        section.addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob) -> {
            if (b - t != ob - ot) post(this::updateHeaderInset);
        });
        updateSections();
    }

    /**
     * With saved rules showing, the display cards sit over the top of the list and scroll away with it, so
     * the rules get the whole page once you scroll; in the first-use state (no rules) they stay above the
     * empty message.
     */
    private void placeDisplaySection(boolean overList) {
        if (displaySection == null || overList == displayOverList) return;
        displayOverList = overList;
        MarginLayoutParams old = (MarginLayoutParams) displaySection.getLayoutParams();
        ((android.view.ViewGroup) displaySection.getParent()).removeView(displaySection);
        displaySection.setTranslationY(0);
        if (overList) {
            android.widget.FrameLayout.LayoutParams params = new android.widget.FrameLayout.LayoutParams(-1, -2,
                    Gravity.TOP);
            params.leftMargin = old.leftMargin;
            params.rightMargin = old.rightMargin;
            listFrame.addView(displaySection, params);
        } else {
            // In the first-use state the cards scroll with the message below them.
            LayoutParams params = new LayoutParams(-1, -2);
            params.leftMargin = old.leftMargin;
            params.rightMargin = old.rightMargin;
            emptyContent.addView(displaySection, 0, params);
        }
        updateHeaderInset();
    }

    private void updateHeaderInset() {
        boolean over = displayOverList && displaySection != null && displaySection.getVisibility() != GONE;
        // The header row's cells sit below the list's own top padding, like the first rules did.
        rules.setHeaderSpace(over ? Math.max(1, displaySection.getHeight() - rules.getPaddingTop()) : 0);
        followListScroll();
    }

    private void followListScroll() {
        if (!displayOverList || displaySection == null || displaySection.getVisibility() == GONE) return;
        int height = displaySection.getHeight();
        int scrolled = rules.spacers() == 0 ? 0 : Math.min(rules.headerScroll(), height);
        displaySection.setTranslationY(-scrolled);
        // Gone from view: no focus or hover lands on it.
        displaySection.setVisibility(height > 0 && scrolled >= height ? INVISIBLE : VISIBLE);
    }

    /**
     * Holds the list and the cards over it. A drag that starts on a card scrolls the list (the card's tap
     * is cancelled); the mouse wheel over the cards reaches the list on its own.
     */
    private final class ListFrame extends android.widget.FrameLayout {
        private float downX, downY;
        private boolean dragging;

        ListFrame(Context context) {
            super(context);
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    downX = event.getX();
                    downY = event.getY();
                    dragging = false;
                }
                case MotionEvent.ACTION_MOVE -> {
                    float dx = event.getX() - downX, dy = event.getY() - downY;
                    int slop = android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop();
                    if (!dragging && displayOverList && displaySection != null && displaySection.isShown()
                            && downY < displaySection.getY() + displaySection.getHeight()
                            && Math.abs(dy) > slop && Math.abs(dy) > Math.abs(dx)) {
                        dragging = true;
                        MotionEvent down = MotionEvent.obtain(event);
                        down.setAction(MotionEvent.ACTION_DOWN);
                        down.setLocation(downX, downY);
                        rules.dispatchTouchEvent(down);
                        down.recycle();
                        return true;
                    }
                }
                default -> { }
            }
            return dragging;
        }

        // Only a drag that began on a card reaches here, and it goes to the list: the frame has no click.
        @android.annotation.SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent event) {
            if (!dragging) return super.onTouchEvent(event);
            rules.dispatchTouchEvent(event);
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) dragging = false;
            return true;
        }
    }

    /** Hidden while searching or filtering app rules, so the results follow the toolbar. */
    void setDisplayShown(boolean shown) {
        if (displayShown == shown) return;
        displayShown = shown;
        updateSections();
    }

    /** The visible part of a ⋮ highlight sits this far inside its 48 dp target, top and bottom. */
    static final int MORE_HIGHLIGHT_INSET_DP = 4;

    /**
     * The hover/press highlight of a card's ⋮ button. The 48 dp target spans a compact app card's full
     * height, so the highlight drawn at full size touched the card's top and bottom edges and looked cut off; it is
     * drawn 4 dp inside the target instead. The display cards' ⋮ uses the same highlight.
     */
    /**
     * A card's action list ("Go to desktop · Gesture: Trackpad · App: Gallery") wraps between items,
     * never inside one, and the "·" stays at the end of a line instead of starting the next. Same length as the input.
     */
    static String keepItemsTogether(String summary) {
        if (summary == null) return null;
        String[] parts = summary.split(" · ", -1);
        StringBuilder out = new StringBuilder(summary.length());
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) out.append("\u00a0· ");
            out.append(parts[i].replace(' ', '\u00a0'));
        }
        return out.toString();
    }

    static android.graphics.drawable.Drawable moreHighlight(Context context) {
        int inset = PodUi.dp(context, MORE_HIGHLIGHT_INSET_DP);
        return new android.graphics.drawable.InsetDrawable(
                PodUi.interactiveRect(Color.TRANSPARENT, Color.TRANSPARENT, 10, context), 0, inset, 0, inset);
    }

    static final String EMPTY_TITLE = "No automations yet", EMPTY_APP_TITLE = "No app automations yet";
    static final String ADD_LABEL = "Add automation", ADD_APP_LABEL = "Add app automation";
    private TextView emptyTitle;
    private boolean displayAutomationsSet;
    private Button emptyGroups;

    /** The first-use page's "App groups (2) ›". */
    void setGroupsLabel(String label) {
        if (emptyGroups != null && !label.contentEquals(emptyGroups.getText())) emptyGroups.setText(label);
    }

    /** The App groups page shows its own section in place of the "No automations yet" message. */
    void setGroupsPage(boolean groups) {
        emptyMessage.setVisibility(groups ? GONE : VISIBLE);
    }

    /**
     * When display or 3D mode automations are set but no app has one, the empty message and its button
     * say "app automation", since they only add app rules.
     */
    void setDisplayAutomationsSet(boolean set) {
        if (displayAutomationsSet == set && emptyTitle != null) return;
        displayAutomationsSet = set;
        if (emptyTitle != null) emptyTitle.setText(set ? EMPTY_APP_TITLE : EMPTY_TITLE);
        if (emptyAdd != null) emptyAdd.setText(set ? ADD_APP_LABEL : ADD_LABEL);
    }

    void setHasSavedRules(boolean hasRules) {
        if (hasSavedRules == hasRules) return;
        hasSavedRules = hasRules;
        updateSections();
    }

    private void updateSections() {
        boolean showList = !selected && hasSavedRules;
        placeDisplaySection(showList);
        listFrame.setVisibility(showList ? VISIBLE : GONE);
        if (displaySection != null) displaySection.setVisibility(!selected && displayShown ? VISIBLE : GONE);
        updateHeaderInset();
        controlsStrip.setVisibility(showList ? VISIBLE : GONE);
        if (headerSlot != null) headerSlot.setVisibility(showList && controlsInHeader ? VISIBLE : GONE);
        rules.showList(showList);
        editorPane.setVisibility(selected ? VISIBLE : GONE);
        emptyPane.setVisibility(!selected && !hasSavedRules ? VISIBLE : GONE);
        if (emptyPane.getVisibility() == VISIBLE) {
            post(() -> {
                if (emptyPane.isShown() && !isInTouchMode()) emptyAdd.requestFocus();
            });
        }
    }

    void scrollToEditor(View anchor) {
        editorRows.post(() -> {
            if (!anchor.isAttachedToWindow()) return;
            Rect position = new Rect(0, 0, anchor.getWidth(), anchor.getHeight());
            editorRows.offsetDescendantRectToMyCoords(anchor, position);
            editorScroll.smoothScrollTo(0, position.top - dp(10));
        });
    }

    LinearLayout editorCard() {
        LinearLayout card = new EditorCard(getContext());
        LayoutParams params = new LayoutParams(-1, -2);
        params.bottomMargin = dp(10);
        editorRows.addView(card, params);
        return card;
    }

    private static final class EditorCard extends LinearLayout {
        EditorCard(Context context) {
            super(context);
            setOrientation(VERTICAL);
            setTag("automation-editor-card");
            setBackground(PodUi.pageCard(18, context));
            int inset = PodUi.dp(context, 12);
            setPadding(inset, inset, inset, inset);
        }
    }

    /** Reflows the same two groups without replacing live selectors or the focused view. */
    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int listWidth = Math.min(dp(LIST_MAX_DP), width);
        int editorMax = width >= dp(HEADER_CONTROLS_DP) ? WIDE_EDITOR_MAX_DP : EDITOR_MAX_DP;
        int editorWidth = Math.min(dp(editorMax), width);
        rules.useColumns(listWidth >= dp(1080) ? 3 : listWidth >= dp(720) ? 2 : 1);
        setPaneWidth(listFrame, listWidth);  // The list sits in a frame with the display cards
        setPaneWidth(editorPane, editorWidth);
        setPaneWidth(emptyPane, listWidth);  // The display cards line up with the list here too
        setPaneWidth(emptyMessage, Math.min(dp(440), listWidth));
        alignControls(width, listWidth);
        super.onMeasure(widthSpec, heightSpec);
        if (alignControls(width, listWidth))
            super.onMeasure(widthSpec, heightSpec);
    }

    private boolean alignControls(int width, int listWidth) {
        if (searchControls == null) return false;
        if (wantsHeaderControls(width) != controlsInHeader && !placementPending) {
            // Never re-parent while measuring; move once this pass is done.
            placementPending = true;
            post(this::placeSearchControls);
        }
        int outer = (width - listWidth) / 2;
        int left = outer + rules.getPaddingLeft();
        int right = width - outer - listWidth + rules.getPaddingRight();
        boolean changed = false;
        if (displaySection != null) {
            // The External display cards line up with the rule cards (within the list's frame
            // while they sit over the list).
            MarginLayoutParams section = (MarginLayoutParams) displaySection.getLayoutParams();
            // Over the list or in the first-use pane, both as wide as the list.
            int sectionLeft = rules.getPaddingLeft();
            int sectionRight = displayOverList ? rules.getPaddingRight() : rules.getPaddingLeft();
            if (section.leftMargin != sectionLeft || section.rightMargin != sectionRight) {
                section.leftMargin = sectionLeft;
                section.rightMargin = sectionRight;
                displaySection.setLayoutParams(section);
                changed = true;
            }
        }
        if (controlsStrip.getVisibility() != VISIBLE) return changed;
        changed |= !controlsInHeader && alignControl(searchControls, left, right, 0);
        changed |= alignControl(listControls, left, left, controlsInHeader ? 0 : searchControls.getId());
        return changed;
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        if (controlsInHeader) post(this::sizeHeaderControls);
    }

    private static boolean alignControl(View controls, int left, int right, int belowId) {
        RelativeLayout.LayoutParams params = (RelativeLayout.LayoutParams) controls.getLayoutParams();
        if (params.leftMargin == left && params.rightMargin == right
                && params.getRule(RelativeLayout.BELOW) == belowId) return false;
        params.leftMargin = left;
        params.rightMargin = right;
        params.addRule(RelativeLayout.BELOW, belowId);
        controls.setLayoutParams(params);
        return true;
    }

    private void setPaneWidth(View pane, int width) {
        LayoutParams params = (LayoutParams) pane.getLayoutParams();
        params.width = width;
    }

    private ToolkitScrollView scroll(Context context) {
        ToolkitScrollView scroll = new ToolkitScrollView(context);
        scroll.setAdaptiveRailGutter(true);
        scroll.setPalette(PodUi.SURFACE_RAISED, PodUi.BORDER, PodUi.BLUE);
        return scroll;
    }

    private void inset(View view) {
        view.setPadding(dp(12), dp(10), dp(12), dp(10));
    }

    private static LinearLayout column(Context context) {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(VERTICAL);
        return column;
    }

    private int dp(int value) { return PodUi.dp(getContext(), value); }
}
