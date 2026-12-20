package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Read-only example of the gesture popup for the selected (draft) style and duration. Uses the
 * same artwork the Pod sends to the external display; it only draws and never takes touch.
 * Automatic can produce either popup, so it shows both: the full guide above the compact notice.
 */
final class GesturePopupPreview extends LinearLayout {
    static final String FULL_LABEL = "Display format confirmed: full gesture guide";
    static final String COMPACT_LABEL = "Format not confirmed: compact notice";
    /** Why the format can be unknown, and how to get the full guide back. */
    static final String COMPACT_REASON = "INAIR reports 2D or 3D only when the display connects or "
            + "its mode changes. If Toolkit or Shizuku restarted since then (for example after an "
            + "update or reboot), the format is unknown. Reconnect the display or switch 2D/3D to "
            + "show the full guide again.";
    /** Page chrome above and below the preview: header, gaps and paddings. */
    private static final int CHROME_DP = 150;
    /** Page padding inside the scroll area above and below the preview column. */
    private static final int SCROLL_INSETS_DP = 56;
    private final Screen screen, second;
    private final TextView firstLabel, secondLabel, reason, caption;
    /**
     * Automatic shows two previews; each sits in its own bordered panel with its title (and, for
     * the compact one, its explanation) so it is clear which text belongs to which preview.
     */
    private final LinearLayout fullPanel, compactPanel;
    private static final int PANEL_PAD_DP = 10;
    /** From this width the two Automatic panels sit side by side (landscape form row). */
    private static final int SIDE_BY_SIDE_DP = 560;
    private Bitmap guide, compact;
    private boolean guideTried, compactTried;

    GesturePopupPreview(Context c) {
        super(c);
        setOrientation(VERTICAL);
        setTag("gesture-popup-preview");
        fullPanel = new LinearLayout(c);
        fullPanel.setOrientation(VERTICAL);
        fullPanel.setTag("gesture-popup-preview-full-panel");
        addView(fullPanel, new LayoutParams(-1, -2));
        compactPanel = new LinearLayout(c);
        compactPanel.setOrientation(VERTICAL);
        compactPanel.setTag("gesture-popup-preview-compact-panel");
        LayoutParams compactPanelParams = new LayoutParams(-1, -2);
        compactPanelParams.topMargin = PodUi.dp(c, 12);
        addView(compactPanel, compactPanelParams);
        firstLabel = label(c, "gesture-popup-preview-full-label");
        fullPanel.addView(firstLabel, new LayoutParams(-1, -2));
        screen = new Screen(c);
        screen.setTag("gesture-popup-preview-full");
        LayoutParams screenParams = new LayoutParams(-2, -2);
        screenParams.gravity = Gravity.CENTER_HORIZONTAL;
        screenParams.topMargin = PodUi.dp(c, 6);
        fullPanel.addView(screen, screenParams);
        secondLabel = label(c, "gesture-popup-preview-compact-label");
        compactPanel.addView(secondLabel, new LayoutParams(-1, -2));
        second = new Screen(c);
        second.setTag("gesture-popup-preview-compact");
        LayoutParams secondParams = new LayoutParams(-2, -2);
        secondParams.gravity = Gravity.CENTER_HORIZONTAL;
        secondParams.topMargin = PodUi.dp(c, 6);
        compactPanel.addView(second, secondParams);
        // The explanation follows the compact image it explains.
        reason = PodUi.readingText(c, COMPACT_REASON, 11.5f, PodUi.SECONDARY);
        reason.setGravity(Gravity.START);
        reason.setLineSpacing(0, 1.08f);
        reason.setTag("gesture-popup-preview-compact-reason");
        LayoutParams reasonParams = new LayoutParams(-1, -2);
        reasonParams.topMargin = PodUi.dp(c, 6);
        compactPanel.addView(reason, reasonParams);
        caption = PodUi.readingText(c, "", 13, PodUi.SECONDARY);
        caption.setGravity(Gravity.CENTER_HORIZONTAL);
        caption.setTag("gesture-popup-preview-caption");
        LayoutParams captionParams = new LayoutParams(-1, -2);
        captionParams.topMargin = PodUi.dp(c, 10);
        addView(caption, captionParams);
    }

    private static TextView label(Context c, String tag) {
        TextView label = PodUi.readingText(c, "", 12.5f, PodUi.SECONDARY);
        label.setGravity(Gravity.START);
        label.setTag(tag);
        return label;
    }

    void show(AppPreferences.GesturePopupStyle style, AppPreferences.PopupDuration duration) {
        boolean off = duration == AppPreferences.PopupDuration.OFF;
        boolean both = !off && style == AppPreferences.GesturePopupStyle.AUTOMATIC;
        boolean compactStyle = style == AppPreferences.GesturePopupStyle.COMPACT;
        screen.set(off ? null : compactStyle ? compact() : guide(), compactStyle);
        screen.setFitContent(compactStyle);
        second.set(both ? compact() : null, true);
        second.setVisibility(both ? VISIBLE : GONE);
        firstLabel.setText(both ? FULL_LABEL : "");
        firstLabel.setVisibility(both ? VISIBLE : GONE);
        secondLabel.setText(both ? COMPACT_LABEL : "");
        secondLabel.setVisibility(both ? VISIBLE : GONE);
        reason.setVisibility(both ? VISIBLE : GONE);
        compactPanel.setVisibility(both ? VISIBLE : GONE);
        // Panels (with a border) only when there are two previews to tell apart.
        int pad = both ? PodUi.dp(getContext(), PANEL_PAD_DP) : 0;
        for (LinearLayout panel : new LinearLayout[]{fullPanel, compactPanel}) {
            panel.setBackground(both ? PodUi.roundRect(android.graphics.Color.TRANSPARENT,
                    PodUi.BORDER, 14, getContext()) : null);
            panel.setPadding(pad, pad, pad, pad);
        }
        // Inside a bordered panel the display frame keeps its fill but drops its own outline.
        screen.setOutlined(!both);
        second.setOutlined(!both);
        // The previews and dropdowns say the rest; a caption is only needed when popups are off.
        caption.setText(off ? "Gesture popups are off" : "");
        caption.setVisibility(off ? VISIBLE : GONE);
        screen.setContentDescription(off ? "Popup preview: no popup"
                : "Popup preview: " + (compactStyle ? "compact Trackpad name" : "full Trackpad guide"));
        second.setContentDescription(both ? "Popup preview: compact Trackpad name" : null);
    }

    boolean showsImage() { return screen.image() != null; }
    boolean showsBoth() { return second.getVisibility() == VISIBLE && second.image() != null; }

    private int viewportHeight = -1;

    /**
     * The page scroll area's visible height, given before it measures its content. Both screens
     * are sized to fit it. Marks the views up to the scroll area for a fresh measurement when
     * it changes, because their measure specs alone do not.
     */
    void setViewportHeight(int height) {
        int next = Math.max(0, height - PodUi.dp(getContext(), SCROLL_INSETS_DP));
        if (next == viewportHeight) return;
        viewportHeight = next;
        for (View view = this; view != null; ) {
            view.forceLayout();
            if (!(view.getParent() instanceof View parent) || parent instanceof android.widget.ScrollView) break;
            view = parent;
        }
    }

    private boolean framed = true;

    /**
     * Framed: each popup sits on a 16:9 stand-in for the display (side column). Unframed: just
     * the popup artwork, for compact layouts inside the form.
     */
    void setFramed(boolean value) {
        if (framed == value) return;
        framed = value;
        screen.setFramed(value);
        second.setFramed(value);
        forceLayout();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        boolean both = second.getVisibility() == VISIBLE;
        arrangePanels(both && !framed
                && MeasureSpec.getSize(widthSpec) >= PodUi.dp(getContext(), SIDE_BY_SIDE_DP));
        // Two framed screens share the visible height so neither has to be scrolled to.
        int cap = Integer.MAX_VALUE;
        if (framed && second.getVisibility() == VISIBLE) {
            int text = measureText(firstLabel, widthSpec) + measureText(secondLabel, widthSpec)
                    + measureText(reason, widthSpec) + measureText(caption, widthSpec)
                    + PodUi.dp(getContext(), 6 + 12 + 6 + 6 + 10 + PANEL_PAD_DP * 4);
            cap = Math.max(PodUi.dp(getContext(), 90), (visibleHeight() - text) / 2);
        }
        screen.setMaximumHeight(cap);
        second.setMaximumHeight(cap);
        // Short labels line up with the screens when the height cap makes them narrower; the
        // longer explanation keeps the full column width so it does not grow taller.
        int width = MeasureSpec.getSize(widthSpec) - fullPanel.getPaddingLeft() - fullPanel.getPaddingRight();
        // In a bordered panel the title starts at the panel's padding, like its explanation.
        int inset = cap == Integer.MAX_VALUE || both ? 0 : Math.max(0, (width - cap * 16 / 9) / 2);
        LayoutParams first = (LayoutParams) firstLabel.getLayoutParams();
        LayoutParams secondTitle = (LayoutParams) secondLabel.getLayoutParams();
        first.leftMargin = first.rightMargin = inset;
        secondTitle.leftMargin = secondTitle.rightMargin = inset;
        super.onMeasure(widthSpec, heightSpec);
    }

    private void arrangePanels(boolean sideBySide) {
        if ((getOrientation() == HORIZONTAL) == sideBySide) return;
        setOrientation(sideBySide ? HORIZONTAL : VERTICAL);
        LayoutParams full = (LayoutParams) fullPanel.getLayoutParams();
        LayoutParams compact = (LayoutParams) compactPanel.getLayoutParams();
        full.width = compact.width = sideBySide ? 0 : LayoutParams.MATCH_PARENT;
        full.weight = compact.weight = sideBySide ? 1 : 0;
        // Side by side the two panels share one height.
        full.height = compact.height = sideBySide ? LayoutParams.MATCH_PARENT : LayoutParams.WRAP_CONTENT;
        compact.topMargin = sideBySide ? 0 : PodUi.dp(getContext(), 12);
        compact.setMarginStart(sideBySide ? PodUi.dp(getContext(), 12) : 0);
        // Margins set after attachment need resolving to left/right before this measure pass.
        compact.resolveLayoutDirection(getLayoutDirection());
        setBaselineAligned(false);
    }

    /** True when the two Automatic panels sit side by side. */
    boolean panelsSideBySide() { return getOrientation() == HORIZONTAL; }

    /** Height the preview can use: the page's viewport if known, else the window less chrome. */
    private int visibleHeight() {
        if (viewportHeight > 0) return viewportHeight;
        int window = getResources().getDisplayMetrics().heightPixels;
        android.view.WindowManager manager =
                getContext().getSystemService(android.view.WindowManager.class);
        if (android.os.Build.VERSION.SDK_INT >= 30 && manager != null)
            window = manager.getCurrentWindowMetrics().getBounds().height();
        return window - PodUi.dp(getContext(), CHROME_DP);
    }

    private static int measureText(TextView view, int widthSpec) {
        if (view.getVisibility() == GONE) return 0;
        view.measure(MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthSpec), MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        return view.getMeasuredHeight();
    }

    private Bitmap guide() {
        if (!guideTried) {
            guideTried = true;
            guide = decode(ControllerFeedbackAssets.modeGuide(getContext(),
                    CircularGestureView.Mode.TRACKPAD, PodUi.CYAN));
        }
        return guide;
    }

    private Bitmap compact() {
        if (!compactTried) {
            compactTried = true;
            compact = decode(ControllerFeedbackAssets.compactNotice(getContext(),
                    ControllerFeedbackAssets.MODE_TRACKPAD));
        }
        return compact;
    }

    private static Bitmap decode(byte[] png) {
        try { return png == null ? null : BitmapFactory.decodeByteArray(png, 0, png.length); }
        catch (RuntimeException unavailable) { return null; }
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) { return false; }
    @Override public boolean dispatchTouchEvent(MotionEvent e) { return false; }

    /** A 16:9 stand-in for the external display with the popup centered on it. */
    private static final class Screen extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint image = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF frame = new RectF(), target = new RectF();
        private Bitmap bitmap;
        private boolean compactStyle;
        private int maximumHeight = Integer.MAX_VALUE;
        private boolean framed = true;
        /** Framed Compact preview: a short strip around the notice, not a mostly empty 16:9 frame. */
        private boolean fitContent;
        private boolean outlined = true;
        Bitmap image() { return bitmap; }

        void setOutlined(boolean value) {
            if (outlined == value) return;
            outlined = value;
            invalidate();
        }

        void setFitContent(boolean value) {
            if (fitContent == value) return;
            fitContent = value;
            requestLayout();
            invalidate();
        }

        private int stripPad() { return PodUi.dp(getContext(), 22); }

        void setFramed(boolean value) {
            if (framed == value) return;
            framed = value;
            forceLayout();
            invalidate();
        }

        Screen(Context c) {
            super(c);
            setClickable(false);
            setFocusable(false);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            label.setColor(PodUi.SECONDARY);
            label.setTextAlign(Paint.Align.CENTER);
            label.setTextSize(14f * PodUi.scale(c));
        }

        void set(Bitmap next, boolean compact) {
            if (bitmap == next && compactStyle == compact) return;
            bitmap = next;
            compactStyle = compact;
            // Unframed artwork is sized by its image, so a new image needs a new measurement.
            if (!framed) requestLayout();
            invalidate();
        }

        void setMaximumHeight(int height) {
            int next = Math.max(1, height);
            if (next == maximumHeight) return;
            maximumHeight = next;
            // The cap is not part of the measure spec, so force a fresh measurement.
            forceLayout();
        }

        @Override protected void onMeasure(int w, int h) {
            int width = MeasureSpec.getSize(w);
            if (!framed) {
                // Artwork only: the compact strip a little narrower than the full guide.
                if (bitmap == null) { setMeasuredDimension(width, PodUi.dp(getContext(), 44)); return; }
                int artWidth = Math.round(width * (compactStyle ? .85f : 1f));
                setMeasuredDimension(artWidth, Math.round(artWidth * bitmap.getHeight() / (float) bitmap.getWidth()));
                return;
            }
            // Full available width, or narrower when the height cap needs it; always 16:9.
            if (maximumHeight != Integer.MAX_VALUE) width = Math.min(width, maximumHeight * 16 / 9);
            if (fitContent && bitmap != null) {
                float artWidth = width * .62f;
                int artHeight = Math.round(artWidth * bitmap.getHeight() / (float) bitmap.getWidth());
                setMeasuredDimension(width, Math.min(width * 9 / 16, artHeight + stripPad() * 2));
                return;
            }
            setMeasuredDimension(width, width * 9 / 16);
        }

        @Override protected void onDraw(Canvas canvas) {
            if (!framed) {
                if (bitmap == null) {
                    float y = getHeight() / 2f - (label.ascent() + label.descent()) / 2f;
                    canvas.drawText("No popup", getWidth() / 2f, y, label);
                } else {
                    target.set(0, 0, getWidth(), getHeight());
                    canvas.drawBitmap(bitmap, null, target, image);
                }
                return;
            }
            float density = getResources().getDisplayMetrics().density;
            float radius = 14 * density, stroke = density;
            frame.set(stroke / 2, stroke / 2, getWidth() - stroke / 2, getHeight() - stroke / 2);
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(0xFF05070B);
            canvas.drawRoundRect(frame, radius, radius, fill);
            if (outlined) {
                fill.setStyle(Paint.Style.STROKE);
                fill.setStrokeWidth(stroke);
                fill.setColor(PodUi.BORDER);
                canvas.drawRoundRect(frame, radius, radius, fill);
            }
            if (bitmap == null) {
                float y = getHeight() / 2f - (label.ascent() + label.descent()) / 2f;
                canvas.drawText("No popup", getWidth() / 2f, y, label);
                return;
            }
            // The compact name is a smaller strip on the real display than the full guide.
            float maxW = getWidth() * (compactStyle ? .62f : .74f);
            float maxH = fitContent ? getHeight() - stripPad() * 2f : getHeight() * .78f;
            float scale = Math.min(maxW / bitmap.getWidth(), maxH / bitmap.getHeight());
            float w = bitmap.getWidth() * scale, h = bitmap.getHeight() * scale;
            target.set((getWidth() - w) / 2f, (getHeight() - h) / 2f,
                    (getWidth() + w) / 2f, (getHeight() + h) / 2f);
            canvas.drawBitmap(bitmap, null, target, image);
        }
    }
}
