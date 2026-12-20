package app.inairos.toolkit;

import android.content.Context;
import android.text.Layout;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Cyan page links (for example Guides and Gesture modes) at the right of a page header. When the
 * page title and the labelled links do not fit on one line, every link drops its word and keeps
 * a 44-unit icon, so the links always match.
 */
final class HeaderLinkGroup extends LinearLayout {
    private final TextView title;
    private final TextView[] links;
    /** Optional: a link drawn over {@code links[overlaySlot]}, which then stays invisible. */
    private final TextView overlay;
    private final int overlaySlot;
    private final int titleGap;
    private Boolean labels;
    private View divider;

    /** {@code title} is the page title beside the group; only its natural width is read. */
    HeaderLinkGroup(Context context, TextView title, TextView... links) {
        this(context, title, links, null, -1);
    }

    /** Adds a faint separator between the two labelled actions. */
    void addDivider() {
        Context context = getContext();
        divider = new View(context);
        divider.setTag("gesture-header-divider");
        divider.setBackgroundColor(0x24FFFFFF);
        divider.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        divider.setVisibility(GONE);
        LayoutParams gap = new LayoutParams(Math.max(1, PodUi.dp(context, 1)), PodUi.dp(context, 14));
        gap.setMarginStart(PodUi.dp(context, 5));
        gap.setMarginEnd(PodUi.dp(context, 3));
        addView(divider, 1, gap);
    }

    /**
     * As above, but {@code overlay} takes the place of {@code links[overlaySlot]}: that link (and
     * any other invisible one) keeps its room, and {@code overlay} starts where it starts and
     * follows the same word/icon choice. Gesture modes uses it so its Guides link lands exactly
     * where Custom gestures shows its Gesture modes link.
     */
    HeaderLinkGroup(Context context, TextView title, TextView[] links, TextView overlay, int overlaySlot) {
        super(context);
        this.title = title;
        this.links = links;
        this.overlay = overlay;
        this.overlaySlot = overlaySlot;
        titleGap = PodUi.dp(context, 8);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        int row = PodUi.dp(context, 44);
        for (int i = 0; i < links.length; i++) {
            LayoutParams params = new LayoutParams(LayoutParams.WRAP_CONTENT, row);
            params.setMarginStart(i == 0 ? titleGap : PodUi.dp(context, 2));
            addView(links[i], params);
        }
        if (overlay != null) addView(overlay, new LayoutParams(LayoutParams.WRAP_CONTENT, row));
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        // The header gives this group everything left after the Back button, title included.
        if (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED) {
            // The header measures this group (after the weighted title) with its whole inner width, so the Back
            // button (and anything else before the title) is taken off here; Save after it is the reserved width.
            int size = MeasureSpec.getSize(widthSpec) - widthBefore();
            int titleWidth = fullTitleWidth();
            boolean fit = titleWidth + linksWidth(true) <= size - reserved;
            // When the matching room does not fit (portrait), a page with an overlay link (Gesture
            // modes) drops its invisible slots and the placeholder room, so the title stays on one line and the
            // link sits at the right edge. The decision uses the full layout, so it never flips back and forth.
            boolean collapse = !fit && overlay != null;
            // Only overlay groups have invisible slots; Custom gestures' links are real and always stay.
            if (overlay != null && (collapsed == null || collapsed != collapse)) {
                collapsed = collapse;
                for (TextView link : links) link.setVisibility(collapse ? GONE : INVISIBLE);
                if (room != null) room.setVisibility(collapse ? GONE : INVISIBLE);
            }
            boolean words = collapse ? titleWidth + overlayWidth(true) <= size : fit;
            if (labels == null || labels != words) {
                labels = words;
                for (TextView link : links) PodUi.setHeaderLinkLabel(link, words);
                if (divider != null) divider.setVisibility(words ? VISIBLE : GONE);
            }
            if (overlay != null) PodUi.setHeaderLinkLabel(overlay, words);
        }
        if (overlay != null) {
            if (Boolean.TRUE.equals(collapsed)) clearOverlayMargins();
            else placeOverlay();
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    /**
     * The heading's one-line width at full size: the title, or the subtitle under it when that is wider (both
     * shrink to fit, so their current sizes can be smaller; The subtitle counts too, so on Gesture modes in
     * portrait the room is freed and the subtitle is not cut short while the slots keep their room).
     */
    private int fullTitleWidth() {
        int width = fullWidth(title);
        if (title.getParent() instanceof android.view.ViewGroup box) {
            android.view.View subtitle = box.findViewWithTag("toolkit-page-subtitle");
            if (subtitle instanceof TextView line && line.getVisibility() != GONE) width = Math.max(width, fullWidth(line));
        }
        return width;
    }

    private static int fullWidth(TextView view) {
        android.text.TextPaint paint = new android.text.TextPaint(view.getPaint());
        float full = view.getAutoSizeTextType() == TextView.AUTO_SIZE_TEXT_TYPE_UNIFORM
                ? view.getAutoSizeMaxTextSize() : view.getTextSize();
        if (full > 0f) paint.setTextSize(full);
        return (int) Math.ceil(Layout.getDesiredWidth(view.getText(), paint));
    }

    /** Fixed widths and margins of the header controls before this group (Back; the weighted title adds 0). */
    private int widthBefore() {
        if (!(getParent() instanceof android.view.ViewGroup parent)) return 0;
        int width = 0;
        for (int i = 0, end = parent.indexOfChild(this); i < end; i++) {
            android.view.View child = parent.getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            android.view.ViewGroup.LayoutParams params = child.getLayoutParams();
            if (params == null) continue;
            if (params.width > 0) width += params.width;
            if (params instanceof android.view.ViewGroup.MarginLayoutParams margins)
                width += margins.getMarginStart() + margins.getMarginEnd();
        }
        return width;
    }

    private int overlayWidth(boolean withLabel) {
        int unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        PodUi.setHeaderLinkLabel(overlay, withLabel);
        overlay.measure(unspecified, unspecified);
        int width = getPaddingLeft() + getPaddingRight() + titleGap + overlay.getMeasuredWidth();
        if (labels != null && labels != withLabel) PodUi.setHeaderLinkLabel(overlay, labels);
        return width;
    }

    private void clearOverlayMargins() {
        LayoutParams params = (LayoutParams) overlay.getLayoutParams();
        params.setMarginStart(titleGap);
        params.leftMargin = titleGap;
        params.setMarginEnd(0);
        params.rightMargin = 0;
    }

    /** The overlay steps back over its slot and keeps the rest of the slot free after it. */
    private void placeOverlay() {
        int unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        TextView slot = links[overlaySlot];
        slot.measure(unspecified, unspecified);
        overlay.measure(unspecified, unspecified);
        // Everything after the slot sits between it and the overlay.
        int after = 0;
        for (int i = overlaySlot + 1; i < links.length; i++)
            after += links[i].getMeasuredWidth() + ((LayoutParams) links[i].getLayoutParams()).getMarginStart();
        LayoutParams params = (LayoutParams) overlay.getLayoutParams();
        int back = slot.getMeasuredWidth() + after;
        int rest = Math.max(0, back - overlay.getMeasuredWidth());
        // Left-to-right header: set the resolved margins too (start/end resolve only later).
        params.setMarginStart(-back);
        params.leftMargin = -back;
        params.setMarginEnd(rest);
        params.rightMargin = rest;
    }

    /** Every link and its margin, with or without words. */
    private int linksWidth(boolean withLabels) {
        int unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        int total = getPaddingLeft() + getPaddingRight();
        if (withLabels && divider != null) {
            LayoutParams gap = (LayoutParams) divider.getLayoutParams();
            total += gap.width + gap.getMarginStart() + gap.getMarginEnd();
        }
        for (TextView link : links) {
            PodUi.setHeaderLinkLabel(link, withLabels);
            link.measure(unspecified, unspecified);
            total += link.getMeasuredWidth() + ((LayoutParams) link.getLayoutParams()).getMarginStart();
        }
        if (labels != null && labels != withLabels)
            for (TextView link : links) PodUi.setHeaderLinkLabel(link, labels);
        return total;
    }

    boolean showsLabels() { return Boolean.TRUE.equals(labels); }

    /** Width a later header control (such as Save) needs, kept free before links show words. */
    void reserve(int width) { reserved = Math.max(0, width); requestLayout(); }
    private int reserved;

    /** As above, where {@code placeholder} is only kept room (not a real control): it goes with the slots. */
    void reserve(int width, android.view.View placeholder) { room = placeholder; reserve(width); }
    private android.view.View room;
    private Boolean collapsed;
}
