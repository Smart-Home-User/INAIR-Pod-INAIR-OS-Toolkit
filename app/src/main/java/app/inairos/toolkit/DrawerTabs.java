package app.inairos.toolkit;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.IntConsumer;

/**
 * The app drawer's All | Apps | Folders (| Hidden) tabs: plain text, centred, thin dividers
 * between them; a tab can be left out ({@link #setTabShown}).
 * The open tab is bright blue and bold with a short line under its word; the others are gray
 * and turn white on hover. No boxes or fills, so they read as a view switch rather than buttons.
 * A tab can be set apart ({@link #setTabApart}, Hidden): an icon before its word and a dimmer gray.
 */
final class DrawerTabs extends LinearLayout {
    private static final int SELECTED = Color.rgb(120, 178, 255), FOCUS_LINE = Color.rgb(120, 178, 255);
    /** Rest gray of a tab set apart: dimmer than the others' gray, still readable. */
    static final int APART_REST = Color.rgb(122, 132, 145);
    static final int APART_ICON_DP = 16, APART_ICON_GAP_DP = 6;
    private final Tab[] tabs;
    /** The line before each tab (none before the first). */
    private final View[] dividers;
    /** The value each tab stands for (its position unless given, 722). */
    private final int[] values;
    private final String[] descriptions;
    private int selected = -1;

    DrawerTabs(Context context, String[] labels, String[] tags, String[] descriptions, IntConsumer changed) {
        this(context, labels, tags, descriptions, null, changed);
    }

    /** {@code values} (or null for 0, 1, 2...) is what each tab stands for: select, setTabShown
     *  and the callback use values, so tabs can be listed in any order. */
    DrawerTabs(Context context, String[] labels, String[] tags, String[] descriptions, int[] values,
            IntConsumer changed) {
        super(context);
        this.values = new int[labels.length];
        for (int i = 0; i < labels.length; i++) this.values[i] = values == null ? i : values[i];
        this.descriptions = descriptions;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        tabs = new Tab[labels.length];
        dividers = new View[labels.length];
        ColorStateList ink = ink(PodUi.SECONDARY);
        for (int i = 0; i < labels.length; i++) {
            if (i > 0) {
                View divider = new View(context);
                divider.setBackgroundColor(PodUi.BORDER);
                dividers[i] = divider;
                addView(divider, new LayoutParams(Math.max(1, PodUi.dp(context, 1)), PodUi.dp(context, 16)));
            }
            final int value = this.values[i];
            Tab tab = new Tab(context);
            tab.setText(labels[i]);
            tab.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 14 * PodUi.scale(context));
            tab.setTextColor(ink);
            tab.setGravity(Gravity.CENTER);
            tab.setIncludeFontPadding(false);
            tab.setSingleLine(true);
            tab.setTag(tags[i]);
            // View-level minimum: TextView's own setMinHeight is capped by the single line.
            tab.setMinimumHeight(PodUi.dp(context, 40));
            tab.setPadding(PodUi.dp(context, 14), 0, PodUi.dp(context, 14), 0);
            tab.setClickable(true);
            tab.setFocusable(true);
            tab.setDefaultFocusHighlightEnabled(false);
            tab.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.setClassName("android.widget.RadioButton");
                    info.setCheckable(true);
                    info.setChecked(host.isSelected());
                }
            });
            tab.setOnClickListener(view -> {
                if (selected == value) return;
                select(value);
                changed.accept(value);
            });
            tabs[i] = tab;
            addView(tab, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        }
        select(this.values[0]);
    }

    /** Blue when open, white on press/hover/focus, {@code rest} otherwise. */
    private static ColorStateList ink(int rest) {
        return new ColorStateList(new int[][]{
                {android.R.attr.state_selected}, {android.R.attr.state_pressed},
                {android.R.attr.state_hovered}, {android.R.attr.state_focused}, {}},
                new int[]{SELECTED, PodUi.TEXT, PodUi.TEXT, PodUi.TEXT, rest});
    }

    /**
     * Sets one tab apart from the view switches (Hidden is a separate view, not a filter
     * like All): an icon before its word and a dimmer gray at rest. Hover, focus and the open
     * look (blue, bold, line under the word) match the other tabs; the line before it is unchanged.
     */
    void setTabApart(int value, int iconRes) {
        int index = indexOf(value);
        if (index < 0) return;
        Tab tab = tabs[index];
        ColorStateList ink = ink(APART_REST);
        tab.setTextColor(ink);
        Drawable icon = getContext().getDrawable(iconRes);
        if (icon == null) return;
        icon = icon.mutate();
        int size = PodUi.dp(getContext(), APART_ICON_DP);
        icon.setBounds(0, 0, size, size);
        tab.setCompoundDrawablesRelative(icon, null, null, null);
        tab.setCompoundDrawablePadding(PodUi.dp(getContext(), APART_ICON_GAP_DP));
        tab.setCompoundDrawableTintList(ink);
    }

    private int indexOf(int value) {
        for (int i = 0; i < values.length; i++) if (values[i] == value) return i;
        return -1;
    }

    /** Shows or leaves out one tab together with the line before it. */
    void setTabShown(int value, boolean shown) {
        int index = indexOf(value);
        if (index < 0) return;
        int visibility = shown ? VISIBLE : GONE;
        tabs[index].setVisibility(visibility);
        if (dividers[index] != null) dividers[index].setVisibility(visibility);
    }

    /** Updates the look and spoken state only; never calls back. */
    void select(int value) {
        int index = indexOf(value);
        if (index < 0) return;
        selected = value;
        for (int i = 0; i < tabs.length; i++) {
            boolean on = i == index;
            boolean changed = tabs[i].isSelected() != on;
            tabs[i].setSelected(on);
            tabs[i].setTypeface(Typeface.DEFAULT, on ? Typeface.BOLD : Typeface.NORMAL);
            tabs[i].setContentDescription(descriptions[i] + ", " + (on ? "selected" : "not selected"));
            if (changed && on) tabs[i].sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED);
        }
    }

    /** One tab: its word, with a short line under it when open (blue) or keyboard-focused. */
    private static final class Tab extends TextView {
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);

        Tab(Context context) { super(context); }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            boolean focused = isFocused() && !isInTouchMode();
            if (!isSelected() && !focused) return;
            // onDraw runs in the text's scrolled coordinates (single-line text scrolls internally).
            float text = getPaint().measureText(getText().toString());
            // Under the word only: an icon before it (a tab set apart) moves the word right.
            float inner = getWidth() - getCompoundPaddingLeft() - getCompoundPaddingRight();
            float left = getScrollX() + getCompoundPaddingLeft() + (inner - text) / 2f;
            float stroke = PodUi.dp(getContext(), 2);
            float y = getScrollY() + getBaseline() + PodUi.dp(getContext(), 6);
            line.setColor(isSelected() ? PodUi.BLUE : FOCUS_LINE);
            canvas.drawRoundRect(left, y, left + text, y + stroke, stroke / 2f, stroke / 2f, line);
        }
    }
}
