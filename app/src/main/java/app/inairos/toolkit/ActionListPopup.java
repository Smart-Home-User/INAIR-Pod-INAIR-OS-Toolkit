package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.List;

/**
 * The cyan counts on automation cards ("Opens · 3 actions"). Pointing at a count shows that tab's actions in a small
 * list that goes away when the pointer leaves; tapping it keeps the list open, with a close X, Edit automation and,
 * when it can run now, Run now. A card's ⋮ menu offers the same list (Show actions) for the D-pad and screen readers.
 */
final class ActionListPopup {
    static final String SHOW_ACTIONS = "Show actions", EDIT = "Edit automation";

    /** What a kept-open list's buttons do for one card. */
    interface Host {
        void edit(String owner, String tab);
        /** Run now for this tab, or null when it can't run now. */
        Run run(String owner, String tab);
    }

    record Run(String label, Runnable action) {}

    /** The cyan count of one tab inside a card's line. */
    static final class CountSpan extends ForegroundColorSpan {
        final String owner, title;
        final ActionList list;

        CountSpan(String owner, String title, ActionList list) {
            super(PodUi.CYAN);
            this.owner = owner;
            this.title = title;
            this.list = list;
        }
    }

    private static final int TAB_GAP = 3;  // Non-breaking spaces between a card's tabs
    private static final long HOVER_CLOSE_MS = 150L;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static WeakReference<PopupWindow> shown = new WeakReference<>(null);
    private static CountSpan shownSpan;
    private static boolean shownPinned;
    private static WeakReference<View> shownAnchor = new WeakReference<>(null);
    private static final int[] shownAt = new int[2];  // Where its card was on screen when the list opened
    private static final Runnable closeHover = () -> { if (!shownPinned) dismiss(); };

    private ActionListPopup() {}

    /**
     * Adds one tab to a card's line: its name, a set name, then its count in cyan (a link to its list). A tab with
     * no actions reads "Not set" in grey.
     */
    static void appendTab(SpannableStringBuilder text, String tab, String custom, String owner, String title,
            ActionList list) {
        if (text.length() > 0) text.append("\u00a0".repeat(TAB_GAP));
        text.append(tab.replace(' ', '\u00a0'));
        if (custom != null && !custom.isEmpty()) text.append("\u00a0· ").append(custom);
        text.append("\u00a0·\u00a0");
        int start = text.length();
        if (list == null || list.empty()) {
            text.append("Not\u00a0set");
            text.setSpan(new ForegroundColorSpan(PodUi.SECONDARY), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            return;
        }
        text.append(list.countLabel().replace(' ', '\u00a0'));
        text.setSpan(new CountSpan(owner, title, list), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    /**
     * Makes the counts in {@code text} open their lists. Safe to call again (the listeners are replaced). The touch
     * listener only takes touches on a count; the card's ⋮ menu (Show actions) is the screen reader and D-pad route.
     */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    static void attach(TextView text, Host host) {
        final CountSpan[] pressed = new CountSpan[1];
        text.setOnTouchListener((view, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    pressed[0] = spanAt(text, event.getX(), event.getY());
                    return pressed[0] != null;  // Elsewhere the card's own tap opens its editor
                }
                case MotionEvent.ACTION_UP -> {
                    CountSpan span = pressed[0];
                    pressed[0] = null;
                    if (span == null) return false;
                    if (span == spanAt(text, event.getX(), event.getY())) {
                        HapticEngine.perform(text.getContext(), HapticEngine.TICK);
                        show(text, span, true, host);
                    }
                    return true;
                }
                case MotionEvent.ACTION_CANCEL -> { boolean had = pressed[0] != null; pressed[0] = null; return had; }
                default -> { return pressed[0] != null; }
            }
        });
        text.setOnHoverListener((view, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                    CountSpan span = spanAt(text, event.getX(), event.getY());
                    if (span != null) {
                        main.removeCallbacks(closeHover);
                        if (!(shownPinned && isShowing()) && shownSpan != span) show(text, span, false, host);
                    } else if (!shownPinned) {
                        main.removeCallbacks(closeHover);
                        main.postDelayed(closeHover, HOVER_CLOSE_MS);
                    }
                }
                case MotionEvent.ACTION_HOVER_EXIT -> {
                    if (!shownPinned) { main.removeCallbacks(closeHover); main.postDelayed(closeHover, HOVER_CLOSE_MS); }
                }
                default -> { }
            }
            return false;  // The card keeps its own hover highlight
        });
    }

    /** All of a card's tabs in one kept-open list, from its ⋮ menu (Show actions). */
    static void showAll(View anchor, String owner, String title, List<ActionList> lists, Host host) {
        dismiss();
        if (anchor == null || !anchor.isAttachedToWindow() || lists.isEmpty()) return;
        Context context = anchor.getContext();
        LinearLayout box = frame(context, title, true);
        LinearLayout rows = body(box, anchor);
        for (ActionList list : lists) {
            TextView tab = PodUi.readingText(context, list.tab() + "  ·  " + list.countLabel(), 13, PodUi.TEXT);
            tab.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.topMargin = PodUi.dp(context, 12);
            rows.addView(tab, params);
            sections(rows, list);
            // Each tab its own Edit automation and Run now (Starts and Ends run separately).
            footer(rows, owner, list.tab(), host);
        }
        PopupWindow popup = popup(box, true);
        popup.showAsDropDown(anchor, PodUi.dp(context, 12), -PodUi.dp(context, 8), Gravity.START);
        remember(popup, null, true, anchor);
    }

    static void dismiss() {
        main.removeCallbacks(closeHover);
        PopupWindow popup = shown.get();
        shown = new WeakReference<>(null);
        shownSpan = null;
        shownPinned = false;
        shownAnchor = new WeakReference<>(null);
        if (popup != null && popup.isShowing()) {
            try { popup.dismiss(); } catch (RuntimeException ignored) { }
        }
    }

    /**
     * Closes the list when its card moved (the cards scrolled) or is no longer shown. A layout pass that leaves the
     * card where it was keeps the list open.
     */
    static void anchorMoved() {
        View anchor = shownAnchor.get();
        if (anchor == null || !isShowing()) return;
        int[] now = new int[2];
        anchor.getLocationOnScreen(now);
        if (!anchor.isShown() || now[0] != shownAt[0] || now[1] != shownAt[1]) dismiss();
    }

    /** Closes the list that belongs to {@code anchor} (its card was rebound to another automation). */
    static void dismissFor(View anchor) {
        if (anchor != null && shownAnchor.get() == anchor) dismiss();
    }

    private static boolean isShowing() {
        PopupWindow popup = shown.get();
        return popup != null && popup.isShowing();
    }

    private static void show(TextView text, CountSpan span, boolean pinned, Host host) {
        dismiss();
        if (!text.isAttachedToWindow() || !(text.getText() instanceof Spanned spanned)) return;
        Layout layout = text.getLayout();
        int start = spanned.getSpanStart(span);
        if (layout == null || start < 0) return;
        Context context = text.getContext();
        LinearLayout box = frame(context, span.title + "  ·  " + span.list.tab(), pinned);
        sections(body(box, text), span.list);
        if (pinned) footer(box, span.owner, span.list.tab(), host);  // Outside the scrolling part: always in view
        PopupWindow popup = popup(box, pinned);
        int line = layout.getLineForOffset(start);
        int x = text.getTotalPaddingLeft() + (int) layout.getPrimaryHorizontal(start) - PodUi.dp(context, 14);
        int y = text.getTotalPaddingTop() + layout.getLineBottom(line) - text.getHeight() + PodUi.dp(context, 6);
        popup.showAsDropDown(text, Math.max(0, x), y, Gravity.START);
        remember(popup, span, pinned, text);
    }

    private static void remember(PopupWindow popup, CountSpan span, boolean pinned, View anchor) {
        shown = new WeakReference<>(popup);
        shownSpan = span;
        shownPinned = pinned;
        shownAnchor = new WeakReference<>(anchor);
        anchor.getLocationOnScreen(shownAt);
        // Its card leaving the window (page closed, list recycled it away) takes the list with it.
        View.OnAttachStateChangeListener gone = new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) { }
            @Override public void onViewDetachedFromWindow(View view) { if (shown.get() == popup) dismiss(); }
        };
        anchor.addOnAttachStateChangeListener(gone);
        popup.setOnDismissListener(() -> {
            anchor.removeOnAttachStateChangeListener(gone);
            if (shown.get() == popup) {
                shown = new WeakReference<>(null);
                shownSpan = null;
                shownPinned = false;
                shownAnchor = new WeakReference<>(null);
            }
        });
    }

    /** The scrolling part of a list, capped below the window height (the footer stays outside it). */
    private static LinearLayout body(LinearLayout box, View anchor) {
        Context context = box.getContext();
        LinearLayout rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        ToolkitScrollView scroll = new ToolkitScrollView(context);
        scroll.setAdaptiveRailGutter(true);
        scroll.setPalette(PodUi.DIALOG_FILL, PodUi.BORDER, PodUi.BLUE);
        scroll.setHorizontalScrollBarEnabled(false);
        // Below 60% of the screen and inside this window, leaving room for the title and the footer.
        int screen = context.getResources().getDisplayMetrics().heightPixels;
        int window = anchor.getRootView().getHeight() > 0 ? anchor.getRootView().getHeight() : screen;
        scroll.setMaximumHeight(Math.max(PodUi.dp(context, 96), Math.min((int) (screen * 0.6f), window - PodUi.dp(context, 180))));
        scroll.addView(rows, new android.widget.FrameLayout.LayoutParams(-1, -2));
        box.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
        return rows;
    }

    /** The list's card: a title, and a close X when it stays open. */
    private static LinearLayout frame(Context context, String title, boolean pinned) {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setTag("automation-action-list");
        box.setPadding(PodUi.dp(context, 16), PodUi.dp(context, pinned ? 6 : 12), PodUi.dp(context, pinned ? 6 : 16),
                PodUi.dp(context, 14));
        box.setBackground(PodUi.roundRect(PodUi.DIALOG_FILL, PodUi.PAGE_CARD_BORDER, 12, context));
        LinearLayout head = new LinearLayout(context);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = PodUi.readingText(context, title, 14, PodUi.TEXT);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setTag("automation-action-list-title");
        head.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
        if (pinned) {
            ImageButton close = new ImageButton(context);
            close.setTag("automation-action-list-close");
            close.setImageResource(R.drawable.ic_close);
            close.setImageTintList(PodUi.iconFeedbackTint(PodUi.SECONDARY));
            close.setBackgroundColor(Color.TRANSPARENT);
            close.setContentDescription("Close");
            close.setOnClickListener(view -> dismiss());
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(PodUi.dp(context, 40), PodUi.dp(context, 40));
            params.setMarginStart(PodUi.dp(context, 8));
            head.addView(close, params);
        }
        box.addView(head, new LinearLayout.LayoutParams(-1, -2));
        return box;
    }

    private static void sections(LinearLayout box, ActionList list) {
        Context context = box.getContext();
        boolean titled = list.sections().size() > 1
                || list.sections().size() == 1 && list.sections().get(0).title() != null;
        for (ActionList.Section section : list.sections()) {
            if (titled && section.title() != null) {
                TextView label = PodUi.readingText(context, section.title().toUpperCase(java.util.Locale.ROOT), 11,
                        PodUi.SECONDARY);
                label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                label.setLetterSpacing(0.04f);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
                params.topMargin = PodUi.dp(context, 10);
                box.addView(label, params);
            }
            for (ActionList.Item item : section.items()) {
                TextView row = PodUi.readingText(context, item.text(), 13, item.pause() ? PodUi.SECONDARY : PodUi.TEXT);
                row.setTag("automation-action-list-item");
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
                params.topMargin = PodUi.dp(context, 5);
                box.addView(row, params);
            }
        }
    }

    /** Edit automation (opens this tab), and Run now when this tab can run now. */
    private static void footer(LinearLayout box, String owner, String tab, Host host) {
        if (host == null) return;
        Context context = box.getContext();
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView edit = PodUi.readingText(context, EDIT + " ›", 13, PodUi.CYAN);
        edit.setTag("automation-action-list-edit");
        edit.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        edit.setMinHeight(PodUi.dp(context, 40));
        edit.setGravity(Gravity.CENTER_VERTICAL);
        edit.setClickable(true);
        edit.setFocusable(true);
        edit.setOnClickListener(view -> { dismiss(); host.edit(owner, tab); });
        PodUi.linkHover(edit);
        row.addView(edit, new LinearLayout.LayoutParams(0, -2, 1f));
        Run run = host.run(owner, tab);
        if (run != null) {
            TextView now = PodUi.readingText(context, run.label(), 13, PodUi.TEXT);
            now.setTag("automation-action-list-run");
            now.setMinHeight(PodUi.dp(context, 40));
            now.setGravity(Gravity.CENTER_VERTICAL);
            now.setClickable(true);
            now.setFocusable(true);
            now.setOnClickListener(view -> { dismiss(); run.action().run(); });
            PodUi.linkHover(now);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.setMarginStart(PodUi.dp(context, 16));
            params.setMarginEnd(PodUi.dp(context, 10));
            row.addView(now, params);
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = PodUi.dp(context, 10);
        box.addView(row, params);
    }

    private static PopupWindow popup(LinearLayout box, boolean pinned) {
        Context context = box.getContext();
        int max = Math.min(PodUi.dp(context, 380), context.getResources().getDisplayMetrics().widthPixels - PodUi.dp(context, 24));
        box.measure(View.MeasureSpec.makeMeasureSpec(max, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int width = Math.max(Math.min(box.getMeasuredWidth(), max), Math.min(max, PodUi.dp(context, 240)));
        PopupWindow popup = new PopupWindow(box, width, -2, pinned);
        popup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        popup.setOutsideTouchable(pinned);
        popup.setTouchable(pinned);  // A pointed-at list never takes the pointer from the card
        popup.setElevation(PodUi.dp(context, 8));
        return popup;
    }

    /** The count under the pointer or finger, or null. */
    private static CountSpan spanAt(TextView text, float x, float y) {
        if (!(text.getText() instanceof Spanned spanned)) return null;
        Layout layout = text.getLayout();
        if (layout == null) return null;
        float lx = x - text.getTotalPaddingLeft() + text.getScrollX();
        float ly = y - text.getTotalPaddingTop() + text.getScrollY();
        if (ly < 0 || ly > layout.getHeight()) return null;
        int line = layout.getLineForVertical((int) ly);
        if (lx < layout.getLineLeft(line) || lx > layout.getLineRight(line)) return null;
        int offset = layout.getOffsetForHorizontal(line, lx);
        for (CountSpan span : spanned.getSpans(Math.max(0, offset - 1), offset, CountSpan.class)) {
            int start = spanned.getSpanStart(span), end = spanned.getSpanEnd(span);
            if (offset >= start && offset <= end) {
                float left = layout.getPrimaryHorizontal(start), right = layout.getPrimaryHorizontal(end);
                if (layout.getLineForOffset(start) != line) left = layout.getLineLeft(line);
                if (layout.getLineForOffset(end) != line) right = layout.getLineRight(line);
                if (lx >= Math.min(left, right) - 6 && lx <= Math.max(left, right) + 6) return span;
            }
        }
        return null;
    }
}
