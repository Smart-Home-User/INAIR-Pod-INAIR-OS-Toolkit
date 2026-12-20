package app.inairos.toolkit;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.StateListDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.view.ViewCompat;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * Presentation-only header for the shortcut slots: a Window mode pair and a Display mode pair,
 * a centered caption, and (3D only) a "Use same action as 2D" row. Slots: 0 multi 2D, 1 single 2D,
 * 2 multi 3D, 3 single 3D (bit 0 = single window, bit 1 = 3D). Callbacks fire only on user input and
 * the owner calls {@link #bind} again; the header never changes its own state when tapped.
 */
final class ShortcutModeHeader extends LinearLayout {
    private static final int DISPLAY_ACCENT = SetupHint.SECOND_ACCENT;
    private static final int ACTIVE_STATUS = androidx.core.graphics.ColorUtils.blendARGB(PodUi.SECONDARY, PodUi.TEXT, .42f);

    /** The caption's text and jump link belong to the owner (Card.bindChoice). */
    final TextView caption;
    private final SetupHint hint;
    private final Tab single, multi, flat, deep;
    private final Row inheritRow;
    private final IntConsumer select;
    private int slot;

    public ShortcutModeHeader(Context context, android.util.AttributeSet attributes) {
        this(context, 1, value -> {}, value -> {});
    }

    ShortcutModeHeader(Context context, int initial, IntConsumer select, Consumer<Boolean> inherit) {
        super(context);
        this.select = select;
        setOrientation(VERTICAL);

        single = new Tab(context, "Window mode", "Single-window", "Single", "shortcut-single",
                () -> choose(slot | 1));
        multi = new Tab(context, "Window mode", "Multi-window", "Multi", "shortcut-multi",
                () -> choose(slot & 2));
        flat = new Tab(context, "Display mode", "2D", "2D", "shortcut-2d", () -> choose(slot & 1));
        deep = new Tab(context, "Display mode", "3D", "3D", "shortcut-3d", () -> choose(slot | 2));
        hint = new SetupHint(context);
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(-1, -2);
        hintParams.bottomMargin = PodUi.dp(context, 9);
        addView(hint, hintParams);
        Groups groups = new Groups(context);
        groups.addView(group(context, "WINDOW MODE", "Window mode", single, multi));
        groups.addView(group(context, "DISPLAY MODE", "Display mode", flat, deep));
        addView(groups, new LinearLayout.LayoutParams(-1, -2));

        caption = PodUi.readingText(context, "", 12f, PodUi.SECONDARY);
        caption.setMinHeight(PodUi.dp(context, 48));
        caption.setGravity(Gravity.CENTER);
        caption.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        caption.setTag("external-mode-tabs-caption");
        LinearLayout.LayoutParams captionParams = new LinearLayout.LayoutParams(-1, -2);
        captionParams.topMargin = PodUi.dp(context, 6);
        addView(caption, captionParams);

        inheritRow = new Row(context, inherit);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
        rowParams.topMargin = PodUi.dp(context, 6);
        addView(inheritRow, rowParams);

        bind(initial, false, true);
    }

    /** Shows the slot and inheritance state. Updates views in place (focus stays) and never calls back. */
    void bind(int slot, boolean inherited, boolean canInherit) {
        this.slot = slot < 0 || slot > 3 ? 0 : slot;
        boolean threeD = (this.slot & 2) != 0;
        single.show((this.slot & 1) != 0);
        multi.show((this.slot & 1) == 0);
        flat.show(!threeD);
        deep.show(threeD);
        Tab window = (this.slot & 1) != 0 ? single : multi;
        hint.show(window.full, window.brief, threeD ? deep.full : flat.full);
        if (!threeD && inheritRow.hasFocus()) deep.requestFocus();
        inheritRow.show(inherited, canInherit);
        inheritRow.setVisibility(threeD ? VISIBLE : GONE);
    }

    /** Sets the second line of each half. Pass the final labels (e.g. Saved, Not set, Not saved) right after bind. */
    void setStatuses(String single, String multi, String twoD, String threeD) {
        this.single.setStatus(single);
        this.multi.setStatus(multi);
        flat.setStatus(twoD);
        deep.setStatus(threeD);
    }

    private void choose(int next) {
        if (select != null) select.accept(next);
    }

    private LinearLayout group(Context context, String title, String spoken, Tab first, Tab second) {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(VERTICAL);
        TextView heading = PodUi.readingText(context, title, 11f, PodUi.SECONDARY);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        heading.setLetterSpacing(0.08f);
        heading.setGravity(Gravity.CENTER_HORIZONTAL);
        heading.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        heading.setContentDescription(spoken);
        ViewCompat.setAccessibilityHeading(heading, true);
        LinearLayout.LayoutParams headingParams = new LinearLayout.LayoutParams(-1, -2);
        headingParams.bottomMargin = PodUi.dp(context, 4);
        box.addView(heading, headingParams);
        LinearLayout pair = new LinearLayout(context);
        pair.setBaselineAligned(false);
        pair.setGravity(Gravity.CENTER_VERTICAL);
        pair.setBackground(PodUi.roundRect(GlassSurface.FILL, GlassSurface.EDGE, 12, context));
        pair.addView(first, new LinearLayout.LayoutParams(0, -1, 1f));
        pair.addView(second, new LinearLayout.LayoutParams(0, -1, 1f));
        // The pair takes whatever height the group is given, so both groups match.
        box.addView(pair, new LinearLayout.LayoutParams(-1, 0, 1f));
        return box;
    }

    /**
     * Lays the two groups side by side (60/40 after the gap) when the window is not portrait and every
     * half can keep at least 68dp; otherwise stacks them at full width. Both groups share one height.
     */
    private static final class Groups extends ViewGroup {
        private boolean side;

        Groups(Context context) { super(context); }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int gap = PodUi.dp(getContext(), 12);
            boolean free = MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED;
            int limit = free ? PodUi.dp(getContext(), 480) : MeasureSpec.getSize(widthSpec);
            int minGroup = PodUi.dp(getContext(), 2 * 68 + 6);
            int shared = limit - gap;
            side = PodUi.windowClass(getContext()) != PodUi.WindowClass.PORTRAIT
                    && shared * 2 / 5 >= minGroup;
            int wb = side ? shared * 2 / 5 : limit;
            int wa = side ? shared - wb : limit;
            int unbound = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            View a = getChildAt(0), b = getChildAt(1);
            a.measure(MeasureSpec.makeMeasureSpec(wa, MeasureSpec.EXACTLY), unbound);
            b.measure(MeasureSpec.makeMeasureSpec(wb, MeasureSpec.EXACTLY), unbound);
            int each = Math.max(a.getMeasuredHeight(), b.getMeasuredHeight());
            int exact = MeasureSpec.makeMeasureSpec(each, MeasureSpec.EXACTLY);
            a.measure(MeasureSpec.makeMeasureSpec(wa, MeasureSpec.EXACTLY), exact);
            b.measure(MeasureSpec.makeMeasureSpec(wb, MeasureSpec.EXACTLY), exact);
            int height = side ? each : each * 2 + PodUi.dp(getContext(), 8);
            setMeasuredDimension(limit, height);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            View first = getChildAt(0), second = getChildAt(1);
            int width = r - l;
            boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            int top2 = side ? 0 : first.getMeasuredHeight() + PodUi.dp(getContext(), 8);
            int x2 = side ? first.getMeasuredWidth() + PodUi.dp(getContext(), 12) : 0;
            place(first, 0, 0, width, rtl);
            place(second, x2, top2, width, rtl);
        }

        private static void place(View view, int x, int y, int width, boolean rtl) {
            int left = rtl ? width - x - view.getMeasuredWidth() : x;
            view.layout(left, y, left + view.getMeasuredWidth(), y + view.getMeasuredHeight());
        }
    }

    /** The inheritance checkbox keeps the standalone action-list treatment. */
    private static StateListDrawable background(Context context) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {-android.R.attr.state_enabled},
                PodUi.roundRect(GlassSurface.DISABLED_FILL, GlassSurface.DISABLED_EDGE, 12, context, 1));
        states.addState(new int[] {android.R.attr.state_pressed},
                PodUi.roundRect(Color.rgb(36, 50, 76), PodUi.BLUE, 12, context, 2));
        states.addState(new int[] {android.R.attr.state_focused, android.R.attr.state_selected},
                PodUi.roundRect(Color.rgb(28, 42, 68), PodUi.CYAN, 12, context, 2));
        states.addState(new int[] {android.R.attr.state_focused},
                PodUi.roundRect(Color.rgb(54, 58, 66), PodUi.CYAN, 12, context, 2));
        states.addState(new int[] {android.R.attr.state_hovered, android.R.attr.state_selected},
                PodUi.roundRect(Color.rgb(34, 52, 84),
                        Color.rgb(140, 180, 250), 12, context, 2));
        states.addState(new int[] {android.R.attr.state_hovered},
                PodUi.roundRect(Color.rgb(52, 56, 63), Color.rgb(109, 116, 128), 12, context, 1));
        states.addState(new int[] {android.R.attr.state_selected},
                PodUi.roundRect(Color.rgb(28, 42, 68), PodUi.BLUE, 12, context, 2));
        states.addState(new int[] {},
                PodUi.roundRect(PodUi.GLASS_CONTROL_FILL, PodUi.GLASS_CONTROL_EDGE, 12, context, 1));
        return states;
    }

    private static final class Tab extends TextView {
        private static final int NOT_SAVED = Color.rgb(255, 209, 102);
        private final Paint probe = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint indicator = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float unit;
        private final String group, full, brief;
        private String status = "";
        private boolean compact;

        Tab(Context context, String group, String label, String brief, String tag, Runnable action) {
            super(context);
            this.group = group;
            full = label;
            this.brief = brief;
            setTag(tag);
            float size = 14f * PodUi.scale(context);
            probe.setTextSize(size);
            probe.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size);
            setTextColor(new ColorStateList(
                    new int[][] {new int[] {-android.R.attr.state_enabled}, new int[] {}},
                    new int[] {PodUi.DISABLED_TEXT, PodUi.TEXT}));
            setIncludeFontPadding(false);
            setGravity(Gravity.CENTER);
            setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
            setMinHeight(PodUi.dp(context, 54));
            setClickable(true);
            setFocusable(true);
            setDefaultFocusHighlightEnabled(false);
            boolean display = tag.equals("shortcut-2d") || tag.equals("shortcut-3d");
            int accent = display ? DISPLAY_ACCENT : PodUi.ACTIVE;
            unit = PodUi.scale(context);
            indicator.setColor(accent);
            setBackground(WidgetVisibilityFilter.segmentBackground(context, accent, true));
            int padding = PodUi.dp(context, 9);
            setPadding(padding, padding, padding, padding);
            render();
            setOnClickListener(view -> { if (!isSelected()) action.run(); });
            setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View host,
                        AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.setClassName(android.widget.RadioButton.class.getName());
                    info.setCheckable(true);
                    info.setChecked(host.isSelected());
                }
            });
        }

        void show(boolean active) {
            if (isSelected() == active) return;
            setSelected(active);
            render();
            sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_SELECTED);
        }

        void setStatus(String value) {
            String next = value == null ? "" : value;
            if (next.equals(status)) return;
            status = next;
            render();
        }

        /** Title (bold when selected) over a smaller muted status line; also the spoken description. */
        private void render() {
            String title = compact ? brief : full;
            SpannableStringBuilder text = new SpannableStringBuilder(title);
            if (isSelected()) {
                text.setSpan(new StyleSpan(Typeface.BOLD), 0, title.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (!status.isEmpty()) {
                text.append('\n');
                int start = text.length();
                text.append(status);
                int end = text.length();
                text.setSpan(new TypefaceSpan("sans-serif"), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                text.setSpan(new RelativeSizeSpan(0.86f), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                text.setSpan(new ForegroundColorSpan(status.equals("Not saved") ? NOT_SAVED
                        : isSelected() ? ACTIVE_STATUS : PodUi.SECONDARY),
                        start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            setText(text);
            setContentDescription(group + ", " + full.replace('-', ' ')
                    + (status.isEmpty() ? "" : ", " + status));
        }

        @Override protected void onMeasure(int width, int height) {
            if (MeasureSpec.getMode(width) != MeasureSpec.UNSPECIFIED && !brief.equals(full)) {
                int room = MeasureSpec.getSize(width) - getPaddingLeft() - getPaddingRight();
                boolean tight = probe.measureText(full) > room;
                if (tight != compact) {
                    compact = tight;
                    render();
                }
            }
            super.onMeasure(width, height);
        }

        // Focus can move independently of the active half. Keep the mark inside the bottom padding.
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (!isSelected() || !isEnabled()) return;
            float x = getWidth() / 2f;
            canvas.drawRoundRect(x - 13 * unit, getHeight() - 7 * unit, x + 13 * unit,
                    getHeight() - 5 * unit, unit, unit, indicator);
        }

        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }
    }

    /** The single full-row "Use same action as 2D" checkbox, with a short reason when unavailable. */
    private static final class Row extends LinearLayout {
        private static final String LABEL = "Use same action as 2D";
        private static final String REASON = "The 2D action can't be reused";
        private final Box box;
        private final TextView reason;
        private boolean inherited;

        Row(Context context, Consumer<Boolean> inherit) {
            super(context);
            setTag("shortcut-inherit");
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(PodUi.dp(context, 48));
            setPadding(PodUi.dp(context, 14), PodUi.dp(context, 6), PodUi.dp(context, 14),
                    PodUi.dp(context, 6));
            setClickable(true);
            setFocusable(true);
            setDefaultFocusHighlightEnabled(false);
            setBackground(background(context));
            box = new Box(context);
            LinearLayout.LayoutParams boxParams = new LinearLayout.LayoutParams(
                    PodUi.dp(context, 22), PodUi.dp(context, 22));
            boxParams.setMarginEnd(PodUi.dp(context, 12));
            addView(box, boxParams);
            LinearLayout words = new LinearLayout(context);
            words.setOrientation(VERTICAL);
            words.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            String caption = PodUi.windowClass(context) == PodUi.WindowClass.PORTRAIT ? "Same as 2D" : LABEL;
            TextView label = PodUi.readingText(context, caption, 14f, PodUi.TEXT);
            label.setTextColor(new ColorStateList(
                    new int[][] {new int[] {-android.R.attr.state_enabled}, new int[] {}},
                    new int[] {PodUi.DISABLED_TEXT, PodUi.TEXT}));
            words.setDuplicateParentStateEnabled(true);
            words.addView(label, new LinearLayout.LayoutParams(-1, -2));
            reason = PodUi.readingText(context, REASON, 12f, PodUi.SECONDARY);
            words.addView(reason, new LinearLayout.LayoutParams(-1, -2));
            addView(words, new LinearLayout.LayoutParams(0, -2, 1f));
            label.setDuplicateParentStateEnabled(true);
            setOnClickListener(view -> { if (isEnabled() && inherit != null) inherit.accept(!inherited); });
            setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View host,
                        AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.setClassName(android.widget.CheckBox.class.getName());
                    info.setCheckable(true);
                    info.setChecked(inherited);
                }
            });
        }

        void show(boolean checked, boolean available) {
            inherited = checked;
            setEnabled(available);
            setSelected(checked);
            box.set(checked, available);
            reason.setVisibility(available ? GONE : VISIBLE);
            String description = available ? LABEL : LABEL + ", unavailable, " + REASON;
            if (!description.contentEquals(String.valueOf(getContentDescription()))) {
                setContentDescription(description);
            }
        }
    }

    /** Drawn box: blue fill with a white check when on, outline only when off. */
    private static final class Box extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF bounds = new RectF();
        private boolean checked, available = true;

        Box(Context context) {
            super(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void set(boolean checked, boolean available) {
            this.checked = checked;
            this.available = available;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), s = PodUi.scale(getContext());
            float edge = 2f * s;
            bounds.set(edge / 2f, edge / 2f, w - edge / 2f, h - edge / 2f);
            int accent = available ? PodUi.BLUE : PodUi.DISABLED_TEXT;
            paint.setStyle(checked ? Paint.Style.FILL : Paint.Style.STROKE);
            paint.setStrokeWidth(edge);
            paint.setColor(checked ? accent : available ? PodUi.SECONDARY : PodUi.DISABLED_TEXT);
            canvas.drawRoundRect(bounds, 5f * s, 5f * s, paint);
            if (!checked) return;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(Math.max(2f, w / 10f));
            paint.setColor(Color.WHITE);
            path.reset();
            path.moveTo(w * .27f, h * .52f);
            path.lineTo(w * .43f, h * .68f);
            path.lineTo(w * .74f, h * .34f);
            canvas.drawPath(path, paint);
        }
    }
}
