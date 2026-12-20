package app.inairos.toolkit;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.FocusFinder;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.Display;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.util.DisplayMetrics;
import android.util.TypedValue;

import java.util.ArrayList;
import java.lang.ref.WeakReference;
import java.util.List;

final class PodUi {
    /** Icon-only feedback: no background, stroke, or focus rectangle. White (nothing brighter) turns the focus blue. */
    static ColorStateList iconFeedbackTint(int restingColor) {
        int active = restingColor == TEXT ? SELECTED_FOCUS
                : androidx.core.graphics.ColorUtils.blendARGB(restingColor, TEXT, 0.65f);
        return new ColorStateList(new int[][] {
                {android.R.attr.state_pressed}, {android.R.attr.state_hovered},
                {android.R.attr.state_focused}, {}
        }, new int[] {active, active, active, restingColor});
    }

    enum WindowClass { PORTRAIT, LANDSCAPE, WIDE }

    // Neutral INAIR OS surfaces. Bright colors are reserved for state and focus.
    static final int BG = Color.rgb(5, 5, 6);
    static final int SURFACE = Color.rgb(48, 48, 50);
    static final int SURFACE_RAISED = Color.rgb(27, 27, 29);
    static final int BORDER = Color.rgb(68, 68, 72);
    static final int BLUE = Color.rgb(47, 125, 244);
    // Page cards are translucent (opt-in via pageCard); controls stay opaque.
    static final int PAGE_CARD_FILL = Color.argb(242, 27, 29, 34);
    static final int PAGE_CARD_BORDER = Color.rgb(0x35, 0x39, 0x40);
    static final int CONTROL_FILL = Color.rgb(0x28, 0x2C, 0x32);
    static final int CONTROL_BORDER = Color.rgb(0x3A, 0x3F, 0x47);
    // Solid menus and accessible primary controls share the page palette.
    static final int DIALOG_FILL = Color.rgb(27, 29, 34);
    static final int PRIMARY_FILL = Color.rgb(24, 91, 190);
    static final int CYAN = Color.rgb(101, 230, 255);
    /** Cyan at about 60%: resting keys you can tap that sit in a thin column (the A–Z rail, the search side keys). */
    static final int CYAN_MUTED = Color.rgb(61, 138, 153);
    static final int VIOLET = Color.rgb(141, 131, 255);
    static final int TEXT = Color.rgb(245, 247, 250);
    static final int SECONDARY = Color.rgb(153, 165, 178);
    static final int SUCCESS = Color.rgb(105, 227, 173);
    static final int WARNING = Color.rgb(255, 208, 115);
    static final int ERROR = Color.rgb(255, 114, 122);
    // Disabled controls stay legible at full opacity: dim text on the inactive surface.
    static final int DISABLED_TEXT = Color.rgb(119, 123, 132);
    // Hidden widget pages and gesture modes (name, status, icon) share the disabled grey.
    static final int HIDDEN_TEXT = DISABLED_TEXT;
    // One selected look for tabs, section lists and segmented filters.
    static final int SELECTED_FILL = Color.rgb(28, 46, 78);
    // Fixed page/subpage headers use the main page's near-black control surface and border.
    static final int HEADER_FILL = Color.rgb(16, 18, 22);
    static final int HEADER_BORDER = Color.rgb(53, 57, 64);
    static final int SELECTED_FOCUS = Color.rgb(120, 178, 255);
    /**
     * Cyan means "tapping or hovering this does something" (opens a page or acts in place). This blue marks which
     * option is on or chosen in a control whose shape already shows it can be tapped; red removes or forgets; white
     * and grey are for text that does nothing; done or connected is green.
     */
    static final int ACTIVE = SELECTED_FOCUS;

    private PodUi() {}

    /** What most of Toolkit's automatic features need, for {@link #withRequires}. */
    static final String NEEDS_TOOLKIT = "Toolkit service and Shizuku or Root";

    /** {@code text} with "Requires: ..." on its own line below it, in amber with a bold label, as in the gesture guides. */
    static CharSequence withRequires(CharSequence text, String needs) {
        android.text.SpannableStringBuilder all = new android.text.SpannableStringBuilder(text).append('\n');
        int start = all.length();
        all.append("Requires: ");
        all.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), start, all.length(), 0);
        all.append(needs);
        all.setSpan(new android.text.style.ForegroundColorSpan(WARNING), start, all.length(), 0);
        return all;
    }

    /** A stroked warning triangle in the shared warning amber. */
    static android.graphics.drawable.Drawable warningGlyph(Context context, float size) {
        android.graphics.Path path = new android.graphics.Path();
        path.moveTo(8, 2);
        path.lineTo(14.5f, 13.5f);
        path.lineTo(1.5f, 13.5f);
        path.close();
        path.moveTo(8, 6.5f);
        path.lineTo(8, 9.5f);
        path.moveTo(8, 11.6f);
        path.lineTo(8, 11.7f);
        android.graphics.drawable.ShapeDrawable glyph = new android.graphics.drawable.ShapeDrawable(
                new android.graphics.drawable.shapes.PathShape(path, 16, 16));
        android.graphics.Paint ink = glyph.getPaint();
        ink.setStyle(android.graphics.Paint.Style.STROKE);
        ink.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        ink.setStrokeJoin(android.graphics.Paint.Join.ROUND);
        ink.setStrokeWidth(1.5f);
        ink.setColor(WARNING);
        int side = dp(context, size);
        glyph.setIntrinsicWidth(side);
        glyph.setIntrinsicHeight(side);
        glyph.setBounds(0, 0, side, side);
        return glyph;
    }

    /** {@code text} with the warning triangle beside its first line; every line starts after the triangle. */
    static CharSequence withWarningIcon(Context context, CharSequence text, float sp) {
        android.text.SpannableString marked = new android.text.SpannableString(text);
        marked.setSpan(new android.text.style.DrawableMarginSpan(warningGlyph(context, sp + 1.5f), dp(context, 6)), 0, marked.length(), 0);
        return marked;
    }

    /** Shared app-page theme only; native Pod widgets and privileged popups keep their own canvases. */
    static android.graphics.drawable.Drawable pageBackground(Context context) { return new ToolkitStarfield(context); }

    /** Non-scrolling gap below a fixed header. See-through, like the Clear top bar above it. */
    static void addFixedSectionGap(android.widget.LinearLayout parent) {
        View band = new View(parent.getContext());
        band.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        parent.addView(band, new android.widget.LinearLayout.LayoutParams(-1, dp(parent.getContext(), 11)));
    }

    /** Page header title and subtitle sizes (full and smallest before the text is cut short). */
    static final float PAGE_TITLE_MAX = 20f, PAGE_TITLE_MIN = 15f, PAGE_SUBTITLE_MAX = 12f, PAGE_SUBTITLE_MIN = 10f;

    /** Match Button remapping's fixed page header without changing child actions. */
    static View pageHeader(Context context, LinearLayout row, Button back,
            View heading, String description) {
        back.setTag("toolkit-page-back");
        int position = row.indexOfChild(heading);
        if (position < 0 || row.indexOfChild(back) < 0)
            throw new IllegalArgumentException("Header controls must be direct children");
        row.removeView(heading);
        if (heading instanceof TextView title) {
            title.setTextSize(TypedValue.COMPLEX_UNIT_PX, 20f * scale(context));
            title.setTextColor(TEXT);
            title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            title.setMinHeight(0);
            // One line in every layout; a long title shrinks (down to 15) before it is cut short.
            // maxLines, not singleLine: singleLine scrolls sideways, which stops the text from shrinking.
            title.setSingleLine(false);
            title.setHorizontallyScrolling(false);
            title.setMaxLines(1);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            title.setAutoSizeTextTypeUniformWithConfiguration(Math.round(PAGE_TITLE_MIN * scale(context)),
                    Math.round(PAGE_TITLE_MAX * scale(context)), 1, TypedValue.COMPLEX_UNIT_PX);
            androidx.core.view.ViewCompat.setAccessibilityHeading(title, true);
        }
        LinearLayout titleBox = new LinearLayout(context);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setGravity(Gravity.CENTER_VERTICAL);
        titleBox.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        if (description != null && !description.isBlank()) {
            TextView subtitle = readingText(context, description, 12, SECONDARY);
            subtitle.setTag("toolkit-page-subtitle");
            // One line too (shrinks down to 10 first), so the top bar stays short in portrait.
            subtitle.setHorizontallyScrolling(false);
            subtitle.setMaxLines(1);
            subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
            subtitle.setAutoSizeTextTypeUniformWithConfiguration(Math.round(PAGE_SUBTITLE_MIN * scale(context)),
                    Math.round(PAGE_SUBTITLE_MAX * scale(context)), 1, TypedValue.COMPLEX_UNIT_PX);
            titleBox.addView(subtitle, new LinearLayout.LayoutParams(-1, -2));
        }
        row.addView(titleBox, position, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams backParams =
                new LinearLayout.LayoutParams(dp(context, 48), dp(context, 48));
        backParams.setMarginEnd(dp(context, 16));
        back.setLayoutParams(backParams);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(context, 16), dp(context, 6), dp(context, 16), dp(context, 6));
        // No band; the page's starfield runs behind the title.
        row.setBackground(null);
        PageHeaderFrame frame = new PageHeaderFrame(context);
        frame.addView(row, new FrameLayout.LayoutParams(-1, -2));
        return frame;
    }

    /** The Clear top bar's line once the page below has scrolled (a faint white line, not the old grey band edge). */
    static final int HEADER_EDGE = Color.argb(46, 255, 255, 255);

    /** Always draw the header's bottom line (a header that sits over other content rather than the page). */
    static void setHeaderEdgeAlways(View header, boolean always) {
        if (!(header instanceof PageHeaderFrame frame) || frame.alwaysEdge == always) return;
        frame.alwaysEdge = always;
        frame.invalidate();
    }

    /** True while the Clear top bar shows its line (tests and screenshots). */
    static boolean headerEdgeShown(View header) {
        return header instanceof PageHeaderFrame frame && frame.edgeStart >= 0
                && (frame.alwaysEdge || frame.edgeShown >= 1f);
    }

    /**
     * Starts the header's bottom hairline {@code start} pixels from the left, so navigation
     * attached below the header reads as one surface with it. A negative value hides the line.
     */
    static void setHeaderEdgeStart(View header, int start) {
        if (!(header instanceof PageHeaderFrame frame) || frame.edgeStart == start) return;
        frame.edgeStart = start;
        frame.invalidate();
    }

    /** The colour of a page header's bottom hairline (the app drawer keeps it faint, 744). */
    static void setHeaderEdgeColor(View header, int color) {
        if (!(header instanceof PageHeaderFrame frame) || frame.edge.getColor() == color) return;
        frame.edge.setColor(color);
        frame.invalidate();
    }

    /**
     * The fixed page header. No background of its own; its bottom line stays hidden while
     * the page is at the top and fades in once a list or page that starts right below it has scrolled.
     */
    private static final class PageHeaderFrame extends FrameLayout {
        /** A list this close below the header slides under it. Farther down, its own controls sit in between. */
        private static final int REACH_DP = 24;
        private final android.graphics.Paint edge = new android.graphics.Paint();
        private int edgeStart;
        private boolean alwaysEdge, scrolled, scrollersDirty = true;
        private float edgeShown;
        private android.animation.ValueAnimator fade;
        private final java.util.List<java.lang.ref.WeakReference<View>> scrollers = new java.util.ArrayList<>();
        private final android.view.ViewTreeObserver.OnScrollChangedListener onScroll = this::refreshScrolled;
        private final android.view.ViewTreeObserver.OnGlobalLayoutListener onLayout = () -> {
            scrollersDirty = true;
            refreshScrolled();
        };
        private android.view.ViewTreeObserver watched;

        PageHeaderFrame(Context context) { super(context); edge.setColor(HEADER_EDGE); }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            watched = getViewTreeObserver();
            watched.addOnScrollChangedListener(onScroll);
            watched.addOnGlobalLayoutListener(onLayout);
            scrollersDirty = true;
            refreshScrolled();
        }

        @Override protected void onDetachedFromWindow() {
            if (watched != null && watched.isAlive()) {
                watched.removeOnScrollChangedListener(onScroll);
                watched.removeOnGlobalLayoutListener(onLayout);
            }
            watched = null;
            if (fade != null) fade.cancel();
            super.onDetachedFromWindow();
        }

        private void refreshScrolled() {
            boolean now = contentBelowScrolled();
            if (now == scrolled) return;
            scrolled = now;
            if (fade != null) fade.cancel();
            fade = android.animation.ValueAnimator.ofFloat(edgeShown, now ? 1f : 0f).setDuration(160);
            fade.addUpdateListener(step -> {
                edgeShown = (float) step.getAnimatedValue();
                invalidate();
            });
            fade.start();
        }

        /** A list or page that starts right below the header and is scrolled away from its top. */
        private boolean contentBelowScrolled() {
            if (!isAttachedToWindow()) return false;
            if (scrollersDirty) {
                scrollers.clear();
                collect(getRootView());
                scrollersDirty = false;
            }
            int[] at = new int[2];
            getLocationInWindow(at);
            int bottom = at[1] + getHeight() - dp(getContext(), 4);
            int reach = at[1] + getHeight() + dp(getContext(), REACH_DP);
            for (java.lang.ref.WeakReference<View> ref : scrollers) {
                View view = ref.get();
                if (view == null || !view.isShown() || !view.canScrollVertically(-1)) continue;
                // A list that draws its own top line (under fixed controls) gets that one line, not two.
                if (view instanceof ToolkitScrollView list && list.drawsOwnTopEdge()) continue;
                view.getLocationInWindow(at);
                if (at[1] >= bottom && at[1] <= reach) return true;
            }
            return false;
        }

        private void collect(View view) {
            if (view == this) return;
            if (view instanceof android.widget.ScrollView || view instanceof android.widget.AbsListView
                    || view.getClass().getName().endsWith("RecyclerView")
                    || view.getClass().getName().endsWith("NestedScrollView")) {
                scrollers.add(new java.lang.ref.WeakReference<>(view));
            }
            if (view instanceof android.view.ViewGroup group)
                for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i));
        }

        /** The bottom line, faded by how far it has appeared. */
        @Override protected void dispatchDraw(android.graphics.Canvas canvas) {
            super.dispatchDraw(canvas);
            float shown = alwaysEdge ? 1f : edgeShown;
            if (edgeStart < 0 || shown <= 0f) return;
            int base = edge.getColor();
            int alpha = Math.round(Color.alpha(base) * shown);
            edge.setColor(Color.argb(alpha, Color.red(base), Color.green(base), Color.blue(base)));
            canvas.drawRect(edgeStart, getHeight() - Math.max(1, dp(getContext(), 1)), getWidth(), getHeight(), edge);
            edge.setColor(base);
        }
        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            View row = getChildAt(0);
            row.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            setMeasuredDimension(resolveSize(width, widthSpec),
                    resolveSize(row.getMeasuredHeight(), heightSpec));
        }
        @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            View row = getChildAt(0);
            row.layout(0, 0, row.getMeasuredWidth(), row.getMeasuredHeight());
        }
    }

    /** Classifies the live app window, independent of density and font-size settings. */
    static WindowClass windowClass(Context context) {
        float width;
        float height;
        android.view.WindowManager manager = context.getSystemService(
                android.view.WindowManager.class);
        if (android.os.Build.VERSION.SDK_INT >= 30 && manager != null) {
            Rect bounds = manager.getCurrentWindowMetrics().getBounds();
            width = Math.max(1f, bounds.width());
            height = Math.max(1f, bounds.height());
        } else {
            Point size = new Point();
            if (manager != null) manager.getDefaultDisplay().getSize(size);
            width = Math.max(1f, size.x);
            height = Math.max(1f, size.y);
        }
        float ratio = width / height;
        if (ratio < .90f) return WindowClass.PORTRAIT;
        if (ratio > 1.50f) return WindowClass.WIDE;
        return WindowClass.LANDSCAPE;
    }

    /** Explicit 1x coordinates for a fixed Pod bitmap; resource density stays with the supplied context. */
    static Context podBitmapContext(Context context) {
        return new PodBitmapContext(context);
    }

    private static final class PodBitmapContext extends ContextWrapper {
        PodBitmapContext(Context context) { super(context); }
    }

    /** App-owned visual scale that ignores Android density and font-scale preferences. */
    static float scale(Context context) {
        for (Context current = context; current instanceof ContextWrapper wrapper;
                current = wrapper.getBaseContext()) {
            if (current instanceof PodBitmapContext) return 1f;
        }
        DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        float width = Math.max(1f, metrics.widthPixels);
        float height = Math.max(1f, metrics.heightPixels);
        android.view.WindowManager manager = context.getSystemService(
                android.view.WindowManager.class);
        Display display = null;
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            try {
                // Service/application contexts are deliberately not associated with
                // a display on Android 14. Calling getDisplay() on them crashes the
                // boot-restored controller while it builds feedback artwork.
                display = context.getDisplay();
            } catch (UnsupportedOperationException ignored) {
                android.hardware.display.DisplayManager displayManager =
                        context.getSystemService(android.hardware.display.DisplayManager.class);
                if (displayManager != null) {
                    for (Display candidate : displayManager.getDisplays(
                            android.hardware.display.DisplayManager
                                    .DISPLAY_CATEGORY_PRESENTATION)) {
                        if (candidate != null && candidate.getState() == Display.STATE_ON) {
                            display = candidate;
                            break;
                        }
                    }
                }
            }
        } else if (manager != null) {
            display = manager.getDefaultDisplay();
        }
        if (display != null && display.getMode() != null) {
            width = Math.max(1f, display.getMode().getPhysicalWidth());
            height = Math.max(1f, display.getMode().getPhysicalHeight());
        }
        if (Math.max(width, height) <= 600f) return 1f;
        // INAIR renders apps in a narrow 810x1080 virtual surface and composites that
        // surface into the 1920x1080 output. Width-based scaling incorrectly shrinks the
        // entire Toolkit. The stable visual reference is the surface height.
        float scale = height / 720f;
        // App pages: on a 4K output INAIR's widescreen window is 3840x2160, the same size on
        // screen as a 1440x1080 landscape window. Up to 3x keeps both the same apparent size
        // (and lays a 4K widescreen page out like the tested 1920x1080 one). Popups, notices and
        // other artwork drawn outside an Activity keep the earlier 2x limit.
        float cap = activityOf(context) != null ? 3f : 2f;
        return Math.max(1f, Math.min(cap, scale));
    }

    private static android.app.Activity activityOf(Context context) {
        while (context instanceof android.content.ContextWrapper wrapper) {
            if (context instanceof android.app.Activity activity) return activity;
            context = wrapper.getBaseContext();
        }
        return null;
    }

    static int dp(Context context, float value) {
        return Math.round(value * scale(context));
    }

    static TextView text(Context context, String value, float sp, int color) {
        return styleText(new TextView(context), value, sp, color);
    }

    private static TextView styleText(TextView view, String value, float sp, int color) {
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp * scale(view.getContext()));
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER);
        view.setIncludeFontPadding(false);
        view.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        view.setFontFeatureSettings("tnum");
        return view;
    }

    /**
     * Reading text uses the leading edge; controls and visual captions use text(). 862 (a lone last word on its
     * own line) balanced the lines; Lines fill normally and the last two words stay
     * together (ReadingText), so no word is left alone on the last line.
     */
    static TextView readingText(Context context, String value, float sp, int color) {
        TextView view = styleText(new ReadingText(context), value, sp, color);
        view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        return view;
    }

    /**
     * Short names side by side stay on one line each. Where one doesn't fit (a very narrow window), all shrink
     * together until the longest does, measured in bold so choosing another one changes nothing.
     */
    static void fitOneLine(java.util.List<TextView> names, float size, int spareDp) {
        if (names.isEmpty()) return;
        Context context = names.get(0).getContext();
        float natural = size * scale(context), fitting = natural;
        android.text.TextPaint bold = new android.text.TextPaint(names.get(0).getPaint());
        bold.setTypeface(Typeface.DEFAULT_BOLD);
        bold.setTextSize(natural);
        for (TextView name : names) {
            int room = name.getWidth() - name.getPaddingLeft() - name.getPaddingRight() - dp(context, spareDp);
            if (room <= 0) return;
            fitting = Math.min(fitting, natural * room / Math.max(1f, bold.measureText(name.getText().toString())));
        }
        // Whole pixels below the natural size, so equal names never end up a hair apart.
        if (fitting < natural) fitting = (float) Math.floor(Math.max(fitting, 10f * scale(context)));
        for (TextView name : names) if (name.getTextSize() != fitting) name.setTextSize(TypedValue.COMPLEX_UNIT_PX, fitting);
    }

    /**
     * {@code text} with the space before its last word made a no-break space (LastWords), so a wrapped paragraph
     * never ends with one word alone; styled text keeps its styles.
     */
    static CharSequence keepLastTwoWords(CharSequence text) {
        int[] pair = LastWords.pair(text);
        if (pair == null) return text;
        if (text instanceof android.text.Spanned) {
            android.text.SpannableStringBuilder styled = new android.text.SpannableStringBuilder(text);
            styled.replace(pair[2], pair[2] + 1, String.valueOf(LastWords.NO_BREAK));
            return styled;
        }
        return LastWords.keep(text.toString());
    }

    /**
     * Reading text that keeps its last two words together (keepLastTwoWords). It remembers the text it was given:
     * setting the same plain text again does nothing, so the "set only when changed" checks around the app (which
     * compare with getText(), now holding a no-break space) don't redo the layout on every refresh.
     */
    @android.annotation.SuppressLint("AppCompatCustomView")  // a plain TextView like the rest of Toolkit's text
    static final class ReadingText extends TextView {
        private CharSequence given;
        private BufferType givenType = BufferType.NORMAL;

        ReadingText(Context context) { super(context); }

        @Override public void setText(CharSequence text, BufferType type) {
            if (text instanceof String && text.equals(given) && type == givenType) return;
            given = text;
            givenType = type;
            super.setText(keepLastTwoWords(text), type);
        }

        /**
         * The two words are kept together only while they fit on one line: a narrow column (large text) would
         * otherwise split them mid-word. Then the text wraps normally.
         */
        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int[] pair = LastWords.pair(given);
            if (pair != null) {
                int available = MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED ? Integer.MAX_VALUE
                        : MeasureSpec.getSize(widthSpec) - getCompoundPaddingLeft() - getCompoundPaddingRight();
                boolean fits = getPaint().measureText(given, pair[0], pair[1]) * 1.1f <= available;
                CharSequence wanted = fits ? keepLastTwoWords(given) : given;
                if (!android.text.TextUtils.equals(wanted, getText())) super.setText(wanted, givenType);
            }
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    /** Keep switch labels at the same app-owned text scale as other controls. */
    static void styleSwitch(android.widget.Switch control) {
        control.setTextSize(TypedValue.COMPLEX_UNIT_PX, 14f * scale(control.getContext()));
        control.setTextColor(TEXT);
        control.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        control.setIncludeFontPadding(false);
        switchColors(control);
    }

    /**
     * One on/off look for every switch: on is a white thumb on a blue track, off is a dark
     * thumb on a mid-gray track, and disabled dims whichever state is shown. The track is
     * solid (not the theme's translucent one) so the off track keeps at least 3:1 contrast
     * against the app's dark surfaces.
     */
    static void switchColors(android.widget.Switch control) {
        Context context = control.getContext();
        GradientDrawable track = new GradientDrawable();
        track.setColor(Color.WHITE);
        track.setCornerRadius(dp(context, 7));
        track.setSize(dp(context, 36), dp(context, 14));
        control.setTrackDrawable(track);
        // Room for the hover halo past an "on" thumb at the switch's end (rows usually have more already).
        int end = dp(context, SWITCH_HALO_DP);
        if (control.getPaddingEnd() < end)
            control.setPaddingRelative(control.getPaddingStart(), control.getPaddingTop(), end, control.getPaddingBottom());
        switchTints(control);
    }

    /** POD_SWITCH_* sizes, in px on the Pod's 416 px screen: the drawn Wireless debugging switch's. */
    static final int POD_SWITCH_WIDTH = 34, POD_SWITCH_HEIGHT = 20, POD_SWITCH_THUMB = 14, POD_SWITCH_INSET = 3;

    /**
     * On the Pod screen a switch is the same size as the
     * drawn Wireless debugging one, a 34x20 track with a 14 px thumb 3 px inside it, instead of the stock 20 px
     * thumb overhanging a 14 px track. {@code false} puts the normal app switch back. Colors stay the shared ones.
     */
    static void podSwitch(android.widget.Switch control, boolean pod) {
        Context context = control.getContext();
        Object saved = control.getTag(R.id.switch_default_thumb);
        if (!pod) {
            if (saved instanceof android.graphics.drawable.Drawable thumb) {
                control.setTag(R.id.switch_default_thumb, null);
                control.setThumbDrawable(thumb);
                control.setSwitchMinWidth(0);
                switchColors(control);
            }
            return;
        }
        if (saved == null) control.setTag(R.id.switch_default_thumb, control.getThumbDrawable());
        int inset = dp(context, POD_SWITCH_INSET);
        GradientDrawable track = new GradientDrawable();
        track.setColor(Color.WHITE);
        track.setCornerRadius(dp(context, POD_SWITCH_HEIGHT) * .5f);
        track.setSize(dp(context, POD_SWITCH_WIDTH), dp(context, POD_SWITCH_HEIGHT));
        track.setPadding(inset, 0, inset, 0);  // the thumb travels 3 px inside each end
        control.setTrackDrawable(track);
        control.setThumbDrawable(new PodSwitchThumb(dp(context, POD_SWITCH_THUMB), dp(context, POD_SWITCH_HEIGHT)));
        control.setSwitchMinWidth(dp(context, POD_SWITCH_WIDTH));
        switchTints(control);
    }

    /**
     * The Pod switch's thumb, a dot as wide as the cell, centred in a cell as tall as the track. An InsetDrawable
     * would report its insets as optical insets, and Switch trims those off the track (it drew 34x14).
     */
    static final class PodSwitchThumb extends android.graphics.drawable.Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int width, height;
        private ColorStateList tint;

        PodSwitchThumb(int width, int height) {
            this.width = width;
            this.height = height;
            paint.setColor(Color.WHITE);
        }

        @Override public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            canvas.drawCircle(bounds.exactCenterX(), bounds.exactCenterY(),
                    Math.min(bounds.width(), bounds.height()) * .5f, paint);
        }

        @Override public int getIntrinsicWidth() { return width; }
        @Override public int getIntrinsicHeight() { return height; }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) {
            paint.setColorFilter(filter);
            invalidateSelf();
        }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        @Override public void setTintList(ColorStateList list) {
            tint = list;
            if (color(getState())) invalidateSelf();
        }
        @Override public boolean isStateful() { return tint != null && tint.isStateful(); }
        @Override protected boolean onStateChange(int[] state) { return color(state); }

        private boolean color(int[] state) {
            int color = tint == null ? Color.WHITE : tint.getColorForState(state, tint.getDefaultColor());
            if (paint.getColor() == color) return false;
            paint.setColor(color);
            return true;
        }
    }

    /**
     * The switch halo and how far it reaches past the thumb. 968's halo was the row highlight's blue, so on a lit row and an "on" (blue) track it
     * nearly vanished; it is now a cyan glow with a cyan ring, distinct from the blue highlight on every background.
     */
    static final int SWITCH_HALO = Color.argb(70, 101, 230, 255), SWITCH_HALO_RING = Color.argb(230, 101, 230, 255);
    static final int SWITCH_HALO_DP = 6;
    static final float SWITCH_HALO_RING_DP = 1.75f;

    /** The shared hover/focus halo centred on a switch's thumb (cyan glow and ring). */
    static void drawSwitchHalo(Canvas canvas, Paint paint, float cx, float cy, float radius) {
        int color = paint.getColor();
        Paint.Style style = paint.getStyle();
        float stroke = paint.getStrokeWidth();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(SWITCH_HALO);
        canvas.drawCircle(cx, cy, radius, paint);
        float ring = Math.max(1f, radius * SWITCH_HALO_RING_DP / 16f);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(ring);
        paint.setColor(SWITCH_HALO_RING);
        canvas.drawCircle(cx, cy, radius - ring / 2f, paint);
        paint.setColor(color);
        paint.setStyle(style);
        paint.setStrokeWidth(stroke);
    }

    /** A hand-drawn switch view that shows the halo when hovered (forced hover marks it like a Switch). */
    interface HaloSwitch {}

    /** True when a drawable state shows a switch's halo: enabled, and hovered or focused. */
    static boolean haloState(int[] state) {
        boolean enabled = false, hovered = false, focused = false;
        for (int s : state) {
            if (s == android.R.attr.state_enabled) enabled = true;
            else if (s == android.R.attr.state_hovered) hovered = true;
            else if (s == android.R.attr.state_focused) focused = true;
        }
        return enabled && (hovered || focused);
    }

    /**
     * A halo around a
     * switch's thumb while the switch is hovered or has focus (cyan, and the only hover a toggle shows, see
     * {@link #toggleRow}). The wrapper keeps the thumb's size, padding and optical insets, so no switch moves or
     * changes size.
     */
    static final class HaloThumb extends android.graphics.drawable.DrawableWrapper {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Rect padding = new Rect();
        private final int extra;
        private boolean halo;

        HaloThumb(android.graphics.drawable.Drawable thumb, int extra) {
            super(thumb);
            this.extra = extra;
        }

        boolean haloShown() { return halo; }

        @Override public void draw(Canvas canvas) {
            if (halo) {
                Rect bounds = getBounds();
                getPadding(padding);
                float width = bounds.width() - padding.left - padding.right;
                float height = bounds.height() - padding.top - padding.bottom;
                drawSwitchHalo(canvas, paint, bounds.left + padding.left + width * .5f,
                        bounds.top + padding.top + height * .5f, Math.min(width, height) * .5f + extra);
            }
            super.draw(canvas);
        }

        @Override public boolean isStateful() { return true; }

        @Override protected boolean onStateChange(int[] state) {
            boolean next = haloState(state);
            boolean changed = next != halo;
            halo = next;
            boolean child = super.onStateChange(state);
            if (changed) invalidateSelf();
            return changed || child;
        }
    }

    private static void switchTints(android.widget.Switch control) {
        android.graphics.drawable.Drawable thumb = control.getThumbDrawable();
        if (thumb != null && !(thumb instanceof HaloThumb))
            control.setThumbDrawable(new HaloThumb(thumb, dp(control.getContext(), SWITCH_HALO_DP)));
        int[][] states = {
                {-android.R.attr.state_enabled, android.R.attr.state_checked},
                {-android.R.attr.state_enabled},
                {android.R.attr.state_checked},
                {}};
        control.setThumbTintList(new android.content.res.ColorStateList(states, new int[]{
                SWITCH_DISABLED_THUMB, SWITCH_OFF_THUMB, TEXT, SWITCH_OFF_THUMB}));
        control.setTrackTintList(new android.content.res.ColorStateList(states, new int[]{
                Color.rgb(36, 74, 128), BORDER, BLUE, SWITCH_OFF_TRACK}));
        toggleOwnHover(control);
    }

    /**
     * A checkbox's hover and focus halo, the switches' cyan glow and ring around its box (drawn under the box).
     * Keeps the box's size, so nothing moves. Its background loses its hover look, as a switch's does.
     */
    static void checkHalo(android.widget.CheckBox box) {
        android.graphics.drawable.Drawable button = box.getButtonDrawable();
        if (button != null && !(button instanceof HaloBox) && !(button instanceof android.graphics.drawable.InsetDrawable inset
                && inset.getDrawable() instanceof HaloBox)) {
            // setButtonDrawable resets the minimum height to the box's own height; keep the control's touch target.
            int minHeight = box.getMinHeight();
            box.setButtonDrawable(new HaloBox(button));
            if (minHeight > box.getMinHeight()) box.setMinHeight(minHeight);
        }
        toggleOwnHover(box);
    }

    /** {@link #checkHalo}'s wrapper around a checkbox's box. */
    static final class HaloBox extends android.graphics.drawable.DrawableWrapper {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean halo;

        HaloBox(android.graphics.drawable.Drawable box) {
            super(box);
        }

        boolean haloShown() { return halo; }

        @Override public void draw(Canvas canvas) {
            if (halo) {
                Rect bounds = getBounds();
                drawSwitchHalo(canvas, paint, bounds.exactCenterX(), bounds.exactCenterY(),
                        Math.min(bounds.width(), bounds.height()) * .5f);
            }
            super.draw(canvas);
        }

        @Override public boolean isStateful() { return true; }

        @Override protected boolean onStateChange(int[] state) {
            boolean next = haloState(state);
            boolean changed = next != halo;
            halo = next;
            boolean child = super.onStateChange(state);
            if (changed) invalidateSelf();
            return changed || child;
        }
    }

    static final int SWITCH_OFF_TRACK = Color.rgb(116, 124, 136);
    static final int SWITCH_OFF_THUMB = Color.rgb(38, 42, 48);
    static final int SWITCH_DISABLED_THUMB = Color.rgb(119, 123, 132);

    static Button backButton(Context context) {
        Button back = new Button(context) {
            private final android.graphics.Paint ink = new android.graphics.Paint(
                    android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.Path arrow = new android.graphics.Path();
            private int arrowWidth = -1, arrowHeight = -1;
            private float arrowScale;

            @Override protected void onDraw(android.graphics.Canvas canvas) {
                float s = scale(context);
                ink.setStyle(android.graphics.Paint.Style.STROKE);
                ink.setStrokeWidth(2.4f * s);
                ink.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                ink.setStrokeJoin(android.graphics.Paint.Join.ROUND);
                ink.setColor(!isEnabled() ? BORDER : isPressed() || isHovered()
                        || isFocused() ? BLUE : SECONDARY);
                // A display change can alter the scale without resizing this button.
                if (arrowWidth != getWidth() || arrowHeight != getHeight() || arrowScale != s) {
                    arrowWidth = getWidth();
                    arrowHeight = getHeight();
                    arrowScale = s;
                    float cx = arrowWidth / 2f, cy = arrowHeight / 2f;
                    arrow.rewind();
                    arrow.moveTo(cx + 4f * s, cy - 9f * s);
                    arrow.lineTo(cx - 5f * s, cy);
                    arrow.lineTo(cx + 4f * s, cy + 9f * s);
                }
                canvas.drawPath(arrow, ink);
            }
            @Override protected void drawableStateChanged() {
                super.drawableStateChanged();
                invalidate();
            }
        };
        back.setContentDescription("Back");
        // The soft highlight behind the chevron, inside the 48 x 44 target (the chevron also turns blue).
        back.setBackground(softHover(context, 10, 4, 4));
        back.setStateListAnimator(null);
        back.setElevation(0f);
        back.setPadding(0, 0, 0, 0);
        back.setMinimumWidth(0);
        back.setMinWidth(0);
        back.setMinimumHeight(0);
        back.setMinHeight(0);
        back.setDefaultFocusHighlightEnabled(false);
        return back;
    }

    static android.widget.LinearLayout.LayoutParams backLayout(Context context) {
        android.widget.LinearLayout.LayoutParams params =
                new android.widget.LinearLayout.LayoutParams(dp(context, 48), dp(context, 44));
        params.setMarginEnd(dp(context, 12));
        return params;
    }

    /**
     * Save for pages that keep a draft: the right end of the page header, greyed out until
     * something changed. Back asks before discarding, so the page needs no separate Discard.
     */
    /** The top-bar Save pill is drawn this tall; its tap area stays the 48 dp of headerSaveLayout. */
    static final int HEADER_SAVE_PILL_DP = 36, HEADER_SAVE_TAP_DP = 48;

    static Button headerSaveButton(Context context, String description) {
        Button save = styleButton(new HeaderSave(context), "Save", true, false);
        save.setTag("toolkit-header-save");
        save.setContentDescription(description);
        // A 36 dp pill centred in the 48 dp button (it looked bulky beside the one-line title); same states.
        int inset = dp(context, (HEADER_SAVE_TAP_DP - HEADER_SAVE_PILL_DP) / 2);
        save.setBackground(new android.graphics.drawable.InsetDrawable(save.getBackground(), 0, inset, 0, inset));
        save.setEnabled(false);
        return save;
    }

    /**
     * Save shows only while there is something to save. Disabled means nothing changed,
     * so the pill is hidden then; it keeps its space (invisible, not gone) so the title doesn't shift when it appears.
     */
    private static final class HeaderSave extends Button {
        HeaderSave(Context context) {
            super(context);
            addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) { showOrHide(); }
                @Override public void afterTextChanged(android.text.Editable value) {}
            });
        }
        @Override public void setEnabled(boolean enabled) {
            super.setEnabled(enabled);
            showOrHide();
        }
        /**
         * Hidden only while it is the plain, disabled "Save" (nothing changed). "Saving…" stays visible, and a page
         * that hides Save itself (GONE, like Automations) keeps that choice.
         */
        private void showOrHide() {
            if (getVisibility() == GONE) return;
            boolean clean = !isEnabled() && "Save".contentEquals(getText());
            setVisibility(clean ? INVISIBLE : VISIBLE);
        }
    }

    static LinearLayout.LayoutParams headerSaveLayout(Context context) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(context, 84), dp(context, HEADER_SAVE_TAP_DP));
        params.setMarginStart(dp(context, 8));
        return params;
    }

    static Button button(Context context, String value, boolean primary) {
        return button(context, value, primary, false);
    }

    static Button pageButton(Context context, String value, boolean primary) {
        return button(context, value, primary, true);
    }

    static Button button(Context context, String value, boolean primary, boolean onPage) {
        return styleButton(new Button(context), value, primary, onPage);
    }

    private static Button styleButton(Button button, String value, boolean primary, boolean onPage) {
        Context context = button.getContext();
        button.setText(value);
        button.setTextSize(TypedValue.COMPLEX_UNIT_PX, 13f * scale(context));
        button.setTextColor(new ColorStateList(
                new int[][]{
                        new int[]{-android.R.attr.state_enabled},
                        new int[]{}
                },
                // Filled primary buttons: white on blue. Outlined buttons: cyan (it does something).
                new int[]{DISABLED_TEXT, primary ? Color.WHITE : CYAN}));
        button.setAllCaps(false);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setIncludeFontPadding(false);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        button.setPadding(dp(context, 12), 0, dp(context, 12), 0);
        button.setBackground(onPage && !primary ? GlassSurface.control(context, 18) :
                interactiveRect(primary ? PRIMARY_FILL : CONTROL_FILL, primary ? BLUE : CONTROL_BORDER, 18, context));
        return button;
    }

    /**
     * One see-through track holding a row of segments, instead of separate outlined pills. With
     * {@code slim} (page tabs) the track is drawn 40 dp tall inside a 48 dp touch row; otherwise it wraps its
     * segments (in-page selectors whose labels may take two lines).
     */
    static LinearLayout segmentTrack(Context context, boolean slim) {
        return styleSegmentTrack(new LinearLayout(context), slim, GlassSurface.PAGE_FILL);
    }

    /** Gives an existing row of segments the {@link #segmentTrack} look. */
    static LinearLayout styleSegmentTrack(LinearLayout track, boolean slim, int fill) {
        Context context = track.getContext();
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setGravity(Gravity.CENTER_VERTICAL);
        android.graphics.drawable.Drawable face = roundRect(fill, GlassSurface.EDGE, slim ? 20 : 16, context);
        int vertical = slim ? dp(context, 4) : 0;
        track.setBackground(new android.graphics.drawable.InsetDrawable(face, 0, vertical, 0, vertical));
        int pad = dp(context, 3);
        track.setPadding(pad, slim ? 0 : pad, pad, slim ? 0 : pad);
        if (slim) track.setMinimumHeight(dp(context, 48));
        return track;
    }

    /**
     * A segment inside {@link #segmentTrack}: only the selected one is filled (the shared selected navy with a blue
     * edge; teal read as a cyan link); the others are plain text that brighten on hover. {@code insetDp} keeps a slim
     * tab's pill inside its track.
     */
    static android.graphics.drawable.Drawable trackSegmentBackground(Context context, float radiusDp, int insetDp) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_selected, android.R.attr.state_focused},
                roundRect(SELECTED_FILL, SELECTED_FOCUS, radiusDp, context, 2));
        states.addState(new int[]{android.R.attr.state_selected},
                roundRect(SELECTED_FILL, BLUE, radiusDp, context, 1));
        states.addState(new int[]{android.R.attr.state_focused},
                roundRect(Color.argb(56, 47, 125, 244), SELECTED_FOCUS, radiusDp, context, 2));
        states.addState(new int[]{android.R.attr.state_pressed},
                roundRect(Color.argb(80, 47, 125, 244), BLUE, radiusDp, context, 1));
        states.addState(new int[]{android.R.attr.state_hovered},
                roundRect(HOVER_FILL, HOVER_EDGE, radiusDp, context, 1));  // The shared blue
        states.addState(new int[]{}, roundRect(Color.TRANSPARENT, Color.TRANSPARENT, radiusDp, context, 1));
        int inset = dp(context, insetDp);
        return inset == 0 ? states : new android.graphics.drawable.InsetDrawable(states, 0, inset, 0, inset);
    }

    /**
     * Shared selected state for tabs, section lists and mode toggles: navy fill with a blue
     * outline when selected, charcoal with a gray border otherwise, and a brighter ring for
     * keyboard focus. Callers set {@code setSelected}; pair with {@link #segmentText()}.
     */
    static StateListDrawable segmentBackground(Context context, float radiusDp) {
        StateListDrawable states = new StateListDrawable();
        // See-through at rest; the shared blue for focus, press and hover.
        states.addState(new int[]{-android.R.attr.state_enabled},
                roundRect(GlassSurface.DISABLED_FILL, GlassSurface.DISABLED_EDGE, radiusDp, context));
        states.addState(new int[]{android.R.attr.state_selected, android.R.attr.state_focused},
                roundRect(SELECTED_FILL, SELECTED_FOCUS, radiusDp, context, 2));
        states.addState(new int[]{android.R.attr.state_selected},
                roundRect(SELECTED_FILL, BLUE, radiusDp, context, 2));
        states.addState(new int[]{android.R.attr.state_focused},
                roundRect(Color.argb(56, 47, 125, 244), SELECTED_FOCUS, radiusDp, context, 2));
        states.addState(new int[]{android.R.attr.state_pressed},
                roundRect(SOFT_PRESS_FILL, BLUE, radiusDp, context, 1));
        states.addState(new int[]{android.R.attr.state_hovered},
                roundRect(HOVER_FILL, HOVER_EDGE, radiusDp, context, 1));
        states.addState(new int[]{}, roundRect(GLASS_CONTROL_FILL, GLASS_CONTROL_EDGE, radiusDp, context));
        return states;
    }

    /** White when selected or under the pointer, gray at rest, dimmer when disabled. */
    static ColorStateList segmentText() {
        return new ColorStateList(new int[][]{
                {-android.R.attr.state_enabled}, {android.R.attr.state_selected},
                {android.R.attr.state_pressed}, {android.R.attr.state_hovered},
                {android.R.attr.state_focused}, {}},
                new int[]{DISABLED_TEXT, TEXT, TEXT, TEXT, TEXT, SECONDARY});
    }

    // Page cards share the All settings surface. Dialogs choose their own fill and edge.
    static GradientDrawable pageCard(float radiusDp, Context context) {
        return GlassSurface.panel(context, radiusDp);
    }

    static StateListDrawable interactivePageCard(float radiusDp, Context context) {
        return GlassSurface.row(context, radiusDp);
    }

    static StateListDrawable interactiveRect(int fill, int stroke, float radiusDp,
            Context context) {
        // The solid charcoal control fill is see-through; its edge is
        // kept (amber, red), the plain grey edge becomes the glass one.
        if (fill == CONTROL_FILL) return GlassSurface.control(context, radiusDp, stroke);
        StateListDrawable states = new StateListDrawable();
        if (Color.alpha(fill) < 255) {
            // See-through buttons (icon and text buttons, outlined buttons) use the shared see-through blue, not
            // an opaque violet square over the background. The disabled look is unchanged.
            // Faintly tinted fills too (the chips,
            // notes and callout buttons); their blend turned opaque and light under grey or cyan text. They keep
            // their tint at rest.
            android.graphics.drawable.Drawable rest = Color.alpha(fill) == 0 && Color.alpha(stroke) == 0
                    ? new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
                    : roundRect(fill, stroke, radiusDp, context);
            states.addState(new int[]{-android.R.attr.state_enabled},
                    roundRect(GlassSurface.DISABLED_FILL, GlassSurface.DISABLED_EDGE, radiusDp, context));
            states.addState(new int[]{android.R.attr.state_pressed},
                    roundRect(SOFT_PRESS_FILL, HOVER_EDGE, radiusDp, context, 1));
            states.addState(new int[]{android.R.attr.state_hovered},
                    roundRect(HOVER_FILL, HOVER_EDGE, radiusDp, context, 1));
            states.addState(new int[]{android.R.attr.state_focused},
                    roundRect(Color.argb(46, 47, 125, 244), SELECTED_FOCUS, radiusDp, context, 2));
            states.addState(new int[]{}, rest);
            return states;
        }
        int accent = semanticAccent(fill, stroke);
        int focusedFill = blend(fill, accent, .30f);
        int hoveredFill = blend(fill, accent, .18f);
        int highlightStroke = blend(accent, Color.WHITE, .16f);
        states.addState(new int[]{-android.R.attr.state_enabled},
                roundRect(GlassSurface.DISABLED_FILL, GlassSurface.DISABLED_EDGE, radiusDp, context));
        states.addState(new int[]{android.R.attr.state_pressed},
                roundRect(focusedFill, highlightStroke, radiusDp, context, 2));
        states.addState(new int[]{android.R.attr.state_hovered},
                roundRect(hoveredFill, highlightStroke, radiusDp, context, 2));
        states.addState(new int[]{android.R.attr.state_focused},
                roundRect(focusedFill, highlightStroke, radiusDp, context, 2));
        states.addState(new int[]{}, roundRect(fill, stroke, radiusDp, context));
        return states;
    }

    private static int semanticAccent(int fill, int stroke) {
        if ((fill == PAGE_CARD_FILL && stroke == PAGE_CARD_BORDER)
                || (fill == CONTROL_FILL && stroke == CONTROL_BORDER)) return BLUE;
        if (fill == ERROR || stroke == ERROR) return ERROR;
        if (fill == WARNING || stroke == WARNING) return WARNING;
        if (fill == SUCCESS || stroke == SUCCESS) return SUCCESS;
        if (fill == CYAN || stroke == CYAN) return CYAN;
        if (fill == BLUE || stroke == BLUE) return BLUE;
        return VIOLET;
    }

    private static int blend(int base, int tint, float amount) {
        float keep = 1f - amount;
        return Color.rgb(
                Math.round(Color.red(base) * keep + Color.red(tint) * amount),
                Math.round(Color.green(base) * keep + Color.green(tint) * amount),
                Math.round(Color.blue(base) * keep + Color.blue(tint) * amount));
    }

    static GradientDrawable roundRect(int fill, int stroke, float radiusDp, Context context) {
        return roundRect(fill, stroke, radiusDp, context, 1);
    }

    static GradientDrawable roundRect(int fill, int stroke, float radiusDp, Context context,
            int strokeDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(context, radiusDp));
        drawable.setStroke(dp(context, strokeDp), stroke);
        return drawable;
    }

    /** App-drawn, persistent popup rail, independent of firmware native scrollbar rendering. */
    static ToolkitScrollView popupScrollView(Context context) {
        ToolkitScrollView scroll = new ToolkitScrollView(context);
        scroll.setAdaptiveRailGutter(true);
        scroll.setPalette(DIALOG_FILL, PAGE_CARD_BORDER, BLUE);
        return scroll;
    }

    /** Native framework message/list fallback: supply artwork as well as enabling the bar. */
    /** A dropdown option's hover, focus and press faces, for other small menus (Automations card menus). */
    static StateListDrawable menuRowBackground(Context context) {
        return Selector.optionBackground(context);
    }

    // ---- 940 ("hover around everything that opens something or does an action"; "make sure the hover
    // effects dont touch text or get cut off") ----

    /** The hover look of glass buttons, rows and cards: the buttons' blue tint with a light-blue edge. */
    static final int HOVER_FILL = Color.argb(56, 47, 125, 244), HOVER_EDGE = Color.rgb(80, 146, 246);
    /** Icons and links: the same tint without an edge, a little stronger when pressed. */
    static final int SOFT_PRESS_FILL = Color.argb(96, 47, 125, 244);
    /**
     * Icons on a tinted title strip: a faint light-grey circle while
     * the glyph turns cyan.
     */
    static final int STRIP_ICON_HOVER = Color.argb(40, 255, 255, 255), STRIP_ICON_PRESS = Color.argb(64, 255, 255, 255);

    /** The hover and press circle behind an icon button on a title strip, {@code insetDp} inside the button's edge. */
    static android.graphics.drawable.Drawable stripIconHover(Context context, int insetDp) {
        StateListDrawable states = new StateListDrawable();
        GradientDrawable pressed = new GradientDrawable();
        pressed.setShape(GradientDrawable.OVAL);
        pressed.setColor(STRIP_ICON_PRESS);
        GradientDrawable hovered = new GradientDrawable();
        hovered.setShape(GradientDrawable.OVAL);
        hovered.setColor(STRIP_ICON_HOVER);
        states.addState(new int[]{android.R.attr.state_pressed}, pressed);
        states.addState(new int[]{android.R.attr.state_hovered}, hovered);
        states.addState(new int[]{}, new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        int inset = dp(context, insetDp);
        return new android.graphics.drawable.InsetDrawable(states, inset);
    }
    /** The room kept between a highlight's edge and the text, icon or control inside it. */
    static final int HOVER_GAP_DP = 8;

    /** A row or control that has no face of its own: transparent at rest; the glass hover, press and focus. */
    static StateListDrawable hoverFace(Context context, float radiusDp) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{-android.R.attr.state_enabled}, new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        states.addState(new int[]{android.R.attr.state_pressed},
                roundRect(SOFT_PRESS_FILL, HOVER_EDGE, radiusDp, context, 1));
        states.addState(new int[]{android.R.attr.state_focused},
                roundRect(Color.argb(46, 47, 125, 244), SELECTED_FOCUS, radiusDp, context, 2));
        states.addState(new int[]{android.R.attr.state_hovered},
                roundRect(HOVER_FILL, HOVER_EDGE, radiusDp, context, 1));
        states.addState(new int[]{}, new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        return states;
    }

    /**
     * The soft highlight behind an icon or link: transparent at rest, the hover tint with no edge, and the focus ring
     * for the keyboard. {@code insetHDp} / {@code insetVDp} keep it inside the view's tap area.
     */
    static android.graphics.drawable.Drawable softHover(Context context, float radiusDp, int insetHDp, int insetVDp) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, roundRect(SOFT_PRESS_FILL, Color.TRANSPARENT, radiusDp, context, 0));
        states.addState(new int[]{android.R.attr.state_focused}, roundRect(HOVER_FILL, SELECTED_FOCUS, radiusDp, context, 2));
        states.addState(new int[]{android.R.attr.state_hovered}, roundRect(HOVER_FILL, Color.TRANSPARENT, radiusDp, context, 0));
        states.addState(new int[]{}, new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        int h = dp(context, insetHDp), v = dp(context, insetVDp);
        return h == 0 && v == 0 ? states : new android.graphics.drawable.InsetDrawable(states, h, v, h, v);
    }

    /** Sets a background without letting an inset background replace the view's padding. */
    static void keepPadding(View view, android.graphics.drawable.Drawable background) {
        int start = view.getPaddingStart(), top = view.getPaddingTop(), end = view.getPaddingEnd(), bottom = view.getPaddingBottom();
        view.setBackground(background);
        view.setPaddingRelative(start, top, end, bottom);
    }

    /** Whether a background (or the drawable inside an inset) changes on hover. */
    static boolean hasHoverState(android.graphics.drawable.Drawable drawable) {
        if (drawable instanceof NoHover) return false;
        if (drawable instanceof android.graphics.drawable.DrawableWrapper wrapper) return hasHoverState(wrapper.getDrawable());
        if (!(drawable instanceof StateListDrawable states)) return false;
        for (int i = 0; i < states.getStateCount(); i++)
            for (int state : states.getStateSet(i)) if (state == android.R.attr.state_hovered) return true;
        return false;
    }

    /** The row a switch, checkbox or slider passes its hover to, or null. */
    static View hoverRowOf(View view) {
        Object row = view == null ? null : view.getTag(R.id.hover_row);
        return row instanceof View target ? target : null;
    }

    /**
     * A row whose slider should light up the whole row (one highlight, not one inside another). A row without a hover
     * face gets {@link #hoverFace}, and at least {@link #HOVER_GAP_DP} between its edge and its content (its edges move
     * out by the same amount, so nothing in it moves). Call after the row is in its parent. A switch or checkbox
     * makes it a {@link #toggleRow} instead (the face keeps only its focus and press looks).
     */
    static void hoverRow(View row, View... controls) {
        Context context = row.getContext();
        if (!hasHoverState(row.getBackground()) && !(row.getBackground() instanceof NoHover)) {
            row.setBackground(hoverFace(context, 10));
            int gap = dp(context, HOVER_GAP_DP);
            growEdges(row, Math.max(0, gap - row.getPaddingStart()), 0, Math.max(0, gap - row.getPaddingEnd()), 0);
        }
        for (View control : controls) {
            if (isToggle(control)) toggleRow(row, control);
            else hoverTo(row, control);
        }
    }

    // ---- 969 ("if clicking on the card opens a page..hover effect...if the card only has a toggle switch but
    // the card doesn't open a page or anything..hover effect only on toggle switch") ----

    /** A switch, checkbox or hand-drawn switch: its hover shows on itself (its halo), never as a row highlight. */
    static boolean isToggle(View view) {
        return view instanceof android.widget.Switch || view instanceof android.widget.CheckBox
                || view instanceof HaloSwitch;
    }

    /** The toggle a {@link #toggleRow} passes its hover to, or null. */
    static View hoverToggleOf(View view) {
        Object toggle = view == null ? null : view.getTag(R.id.hover_toggle);
        return toggle instanceof View target ? target : null;
    }

    /**
     * A row or card whose only click flips its toggle doesn't light up: while the pointer is anywhere on it (a click
     * there flips the toggle), the toggle shows its halo instead. Keyboard focus and a press still show on the row.
     * A card whose click opens a page keeps its own highlight; its toggle just shows its halo when pointed at.
     */
    static void toggleRow(View row, View toggle) {
        row.setTag(R.id.hover_toggle, toggle);
        stripHover(row);
        // Dialogs and popups (no forced hover): a real hover on the row shows the toggle's halo.
        row.setOnHoverListener((view, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_HOVER_ENTER || action == MotionEvent.ACTION_HOVER_MOVE) {
                if (!toggle.isHovered()) toggle.setHovered(true);
            } else if (action == MotionEvent.ACTION_HOVER_EXIT && !pointsAt(view, toggle, event)) {
                toggle.setHovered(false);
            }
            return false;
        });
    }

    /** Whether a row's hover event lies on its toggle (the row's own hover ends there as the toggle's starts). */
    private static boolean pointsAt(View row, View toggle, MotionEvent event) {
        if (toggle == row || !toggle.isShown()) return false;
        int[] r = new int[2], t = new int[2];
        row.getLocationInWindow(r);
        toggle.getLocationInWindow(t);
        float x = event.getX() + r[0] - t[0], y = event.getY() + r[1] - t[1];
        return x >= 0 && y >= 0 && x < toggle.getWidth() && y < toggle.getHeight();
    }

    /** Keeps a view's background apart from its hover look (its press and keyboard focus looks stay). */
    static void stripHover(View view) {
        android.graphics.drawable.Drawable background = view.getBackground();
        if (background == null || background instanceof NoHover) return;
        if (!hasHoverState(background) && !(background instanceof android.graphics.drawable.RippleDrawable)) return;
        keepPadding(view, new NoHover(background));
    }

    /** {@link #stripHover}'s wrapper: passes every state on except hovered. */
    static final class NoHover extends android.graphics.drawable.DrawableWrapper {
        NoHover(android.graphics.drawable.Drawable drawable) {
            super(drawable);
        }

        @Override protected boolean onStateChange(int[] state) {
            int kept = 0;
            for (int value : state) if (value != android.R.attr.state_hovered) kept++;
            if (kept == state.length) return super.onStateChange(state);
            int[] without = new int[kept];
            int at = 0;
            for (int value : state) if (value != android.R.attr.state_hovered) without[at++] = value;
            return super.onStateChange(without);
        }
    }

    private static final View.OnAttachStateChangeListener TOGGLE_HOVER = new View.OnAttachStateChangeListener() {
        @Override public void onViewAttachedToWindow(View view) { stripHover(view); }
        @Override public void onViewDetachedFromWindow(View view) {}
    };

    /**
     * A toggle's own background (a settings row's face, hoverSelf's, or the theme's ripple) never shows a hover: the
     * halo does. Checked again when the toggle is shown, since its page may set the background after styling it.
     */
    static void toggleOwnHover(View toggle) {
        toggle.removeOnAttachStateChangeListener(TOGGLE_HOVER);
        toggle.addOnAttachStateChangeListener(TOGGLE_HOVER);
        stripHover(toggle);
    }

    /**
     * Like {@link #hoverRow} for a row or card that already has its own hover face (only passes the hover on). A
     * toggle is skipped: on a card whose click opens a page, the toggle shows only its halo when pointed at.
     */
    static void hoverTo(View row, View... controls) {
        for (View control : controls) {
            if (isToggle(control)) continue;
            control.setTag(R.id.hover_row, row);
            // Dialogs and popups (no forced hover): a real hover on the control lights the row too.
            control.setOnHoverListener((view, event) -> {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_HOVER_ENTER || action == MotionEvent.ACTION_HOVER_MOVE) row.setHovered(true);
                else if (action == MotionEvent.ACTION_HOVER_EXIT) row.setHovered(false);
                return false;
            });
        }
    }

    /**
     * A slider on its own (not in a row that lights up) highlights itself; A switch or checkbox shows only its
     * halo, its face keeping the focus and press looks. Its content gets
     * {@link #HOVER_GAP_DP} of room on each side (a checkbox's box is inset, since Android draws the box at the view's
     * edge whatever the padding), and its sides move out by the same amount, so the content stays where it was; the
     * parent draws the overhang. Nothing overhangs above or below (stacked controls would overlap); a switch or
     * checkbox is at least 44 dp tall so its text keeps room there. Can be called before it is in its parent.
     */
    static void hoverSelf(View control) {
        Context context = control.getContext();
        int gap = dp(context, HOVER_GAP_DP);
        control.setBackground(hoverFace(context, 10));
        if (control instanceof android.widget.CheckBox box && box.getButtonDrawable() != null) {
            // setButtonDrawable resets the minimum height to the box's own height; keep the control's touch target.
            int minHeight = box.getMinHeight();
            checkHalo(box);  // The halo around the box, inside the room kept beside it
            box.setButtonDrawable(new android.graphics.drawable.InsetDrawable(box.getButtonDrawable(), gap, 0, 0, 0));
            if (minHeight > box.getMinHeight()) box.setMinHeight(minHeight);
            growEdges(control, gap, 0, gap, 0, false);
        } else {
            growEdges(control, gap, 0, gap, 0, true);
        }
        if (control instanceof android.widget.CompoundButton button && button.getMinHeight() < dp(context, 44))
            button.setMinHeight(dp(context, 44));
        // A switch or checkbox on its own shows only its halo on hover (the face keeps focus and press).
        if (isToggle(control)) toggleOwnHover(control);
    }

    /**
     * A link (cyan text, "… ›") gets the soft highlight with {@link #HOVER_GAP_DP} of room beside its text and 4 dp
     * above and below; its edges move out by the same amounts, so the text stays put. Can be called before the link is
     * added to its parent.
     */
    static void linkHover(TextView link) {
        Context context = link.getContext();
        if (hasHoverState(link.getBackground())) return;
        link.setBackground(softHover(context, 8, 0, 0));
        link.setDefaultFocusHighlightEnabled(false);
        int gap = dp(context, HOVER_GAP_DP), vertical = dp(context, 4);
        // Room above and below is padding only: pulling the edges out there overlapped the line below.
        link.setPadding(link.getPaddingLeft(), Math.max(vertical, link.getPaddingTop()),
                link.getPaddingRight(), Math.max(vertical, link.getPaddingBottom()));
        growEdges(link, Math.max(0, gap - link.getPaddingStart()), 0, Math.max(0, gap - link.getPaddingEnd()), 0, true);
    }

    /**
     * Adds to the padding and takes the same from the margins, so the content stays put; the containers around it
     * stop clipping (never a scrolling list, which must clip). Before the view is in a parent, the margins change
     * when it is attached. {@code padStart} false: the start margin moves but the start padding doesn't (a checkbox's
     * box is inset instead).
     */
    private static void growEdges(View view, int start, int top, int end, int bottom) {
        growEdges(view, start, top, end, bottom, true);
    }

    private static void growEdges(View view, int start, int top, int end, int bottom, boolean padStart) {
        if (start == 0 && top == 0 && end == 0 && bottom == 0) return;
        view.setPaddingRelative(view.getPaddingStart() + (padStart ? start : 0), view.getPaddingTop() + top,
                view.getPaddingEnd() + end, view.getPaddingBottom() + bottom);
        Runnable margins = () -> {
            ViewGroup.LayoutParams params = view.getLayoutParams();
            if (params instanceof ViewGroup.MarginLayoutParams edges) {
                edges.setMarginStart(edges.getMarginStart() - start);
                edges.setMarginEnd(edges.getMarginEnd() - end);
                edges.topMargin -= top;
                edges.bottomMargin -= bottom;
                view.setLayoutParams(edges);
            }
        };
        // The edges move as soon as the view is in its parent, so its layout never depends on being in a window;
        // only lifting the containers' clipping waits for that.
        if (view.getParent() != null) margins.run(); else whenInParent(view, margins);
        allowOverhang(view);
    }

    /**
     * Lets a view's highlight reach past its parent's edge: up to four containers above it stop clipping (never a
     * scrolling list or page, which must clip). Can be called before the view is in its parent.
     */
    static void allowOverhang(View view) {
        whenInParent(view, () -> unclip(view));
    }

    private static void unclip(View view) {
        ViewParent parent = view.getParent();
        for (int level = 0; level < 4 && parent instanceof ViewGroup group; level++) {
            if (group instanceof android.widget.ScrollView || group instanceof android.widget.HorizontalScrollView
                    || group instanceof android.widget.AbsListView) break;
            group.setClipToPadding(false);
            group.setClipChildren(false);
            parent = group.getParent();
        }
    }

    /** Runs now when the view is in a window (its containers all exist), or when it is first attached. */
    private static void whenInParent(View view, Runnable action) {
        if (view.isAttachedToWindow()) {
            action.run();
            return;
        }
        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View attached) {
                view.removeOnAttachStateChangeListener(this);
                action.run();
            }
            @Override public void onViewDetachedFromWindow(View detached) {}
        });
    }

    static void showPopupScrollbars(View scroll) {
        Context context = scroll.getContext();
        scroll.setVerticalScrollbarThumbDrawable(context.getDrawable(R.drawable.scrollbar_thumb));
        scroll.setVerticalScrollbarTrackDrawable(context.getDrawable(R.drawable.scrollbar_track));
        scroll.setScrollBarSize(dp(context, 6));
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setScrollbarFadingEnabled(false);
        scroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_INSET);
    }

    static StateListDrawable settingsSearchFace(Context context) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused},
                roundRect(AppDrawerActivity.SEARCH_FILL, SELECTED_FOCUS, 12, context, 1));
        states.addState(new int[]{android.R.attr.state_hovered},
                roundRect(AppDrawerActivity.SEARCH_FILL, AppDrawerActivity.SEARCH_EDGE_HOVER, 12, context, 1));
        states.addState(new int[]{}, roundRect(AppDrawerActivity.SEARCH_FILL,
                AppDrawerActivity.SEARCH_EDGE, 12, context, 1));
        return states;
    }

    static void styleSettingsSearchText(TextView search) {
        search.setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(search.getContext(), 14));
        search.setTextColor(TEXT);
        search.setHintTextColor(SECONDARY);
    }

    /** Shows the first of these hints that fits the field, so a narrow window gets shorter words, never cut-off ones. */
    static void fitHint(TextView field, String... longestFirst) {
        field.setHint(longestFirst[0]);
        field.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            float room = right - left - field.getCompoundPaddingLeft() - field.getCompoundPaddingRight();
            String chosen = longestFirst[longestFirst.length - 1];
            for (String hint : longestFirst)
                if (field.getPaint().measureText(hint) <= room) { chosen = hint; break; }
            String fitting = chosen;
            if (!fitting.contentEquals(field.getHint())) field.post(() -> field.setHint(fitting));
        });
    }

    static android.graphics.drawable.Drawable settingsSearchIcon(Context context) {
        android.graphics.drawable.Drawable icon = context.getDrawable(android.R.drawable.ic_menu_search).mutate();
        icon.setTint(SECONDARY);
        int size = dp(context, 20);
        icon.setBounds(0, 0, size, size);
        return icon;
    }

    static android.graphics.drawable.Drawable compactHeaderField(Context context) {
        int inset = dp(context, 6);
        return new android.graphics.drawable.InsetDrawable(settingsSearchFace(context), 0, inset, 0, inset);
    }

    /** A field inside the top bar is the bar's charcoal, a touch lighter, with a faint edge. */
    static android.graphics.drawable.Drawable blendedHeaderField(Context context) {
        int fill = Color.argb(15, 255, 255, 255);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, roundRect(fill, SELECTED_FOCUS, 12, context, 1));
        states.addState(new int[]{android.R.attr.state_hovered},
                roundRect(Color.argb(22, 255, 255, 255), HOVER_EDGE, 12, context, 1));  // The shared blue edge
        states.addState(new int[]{}, roundRect(fill, Color.argb(26, 255, 255, 255), 12, context, 1));
        int inset = dp(context, 6);
        return new android.graphics.drawable.InsetDrawable(states, 0, inset, 0, inset);
    }

    /**
     * Shared pick-one selector: a trigger joined to a floating menu with a straight seam. While
     * open, the menu lives in a scrim added to the Activity's content frame (never a PopupWindow
     * or Dialog, so no extra focus host) and is positioned over the trigger's bottom (or top)
     * edge at the trigger's width. The selector's own layout never changes, so cards, rows and
     * page scroll stay put. The scrim exists only while open, so the closed state intercepts
     * no touch or hover. Opening or closing changes no selection; only {@link Listener}
     * callbacks do. Callers can update the choice after validation or opt into immediate selection.
     */
    static final class Selector extends LinearLayout {
        interface Listener { void onSelected(int index); }
        interface OnToggle { void onToggle(boolean open); }

        private static final int MENU_FILL = DIALOG_FILL;
        private static final int MENU_PADDING_DP = 4;
        private static final int SELECTED_FILL = Color.rgb(30, 52, 88);
        private static final int CHECK = Color.rgb(120, 170, 255);
        private static final int DISABLED_TEXT = Color.rgb(119, 123, 132);

        private String subject;
        private final Listener listener;
        private final Trigger trigger;
        /** Drawn see-through, for a dropdown inside a see-through card (GlassSurface). */
        // Every dropdown is see-through when closed.
        private boolean glass = true, compactHeader, compactOptions, immediateSelection, inline;
        private java.util.function.Supplier<android.graphics.drawable.Drawable> closedFace;
        private String display;  // trigger/spoken text when it should differ from the selected option's label
        private boolean[] checked;
        private String spokenSelection;
        private static final int CLOSED = 0, BELOW = 1, ABOVE = 2;
        private static WeakReference<Selector> active = new WeakReference<>(null);

        private final LinearLayout menu;
        private final ScrollView scroller;
        private final Scrim scrim;
        private final ViewTreeObserver.OnGlobalLayoutListener relayout = this::layoutMenu;
        private final ViewTreeObserver.OnScrollChangedListener rescroll = this::layoutMenu;
        private final List<Option> options = new ArrayList<>();
        private ViewTreeObserver watched;
        private Activity backOwner;
        private Object backHook;
        private String[] labels = new String[0];
        private CharSequence[] styled;  // setStyledOptions; null for plain labels
        private String[] hints;  // setOptionHints; null without
        private OnToggle onToggle;
        private Runnable openAction;
        private int selected;
        private int placement = CLOSED;
        private boolean open;

        Selector(Context context, String subject, Listener listener) {
            super(context);
            this.subject = subject;
            this.listener = listener;
            setOrientation(VERTICAL);
            trigger = new Trigger(context);
            trigger.setTextSize(TypedValue.COMPLEX_UNIT_PX, 14f * scale(context));
            trigger.setTextColor(textColors());
            trigger.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            trigger.setIncludeFontPadding(false);
            trigger.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            trigger.setMaxLines(3);
            trigger.setMinHeight(dp(context, 48));
            trigger.setPadding(dp(context, 16), dp(context, 6), dp(context, 40), dp(context, 6));
            trigger.setClickable(true);
            trigger.setFocusable(true);
            trigger.setDefaultFocusHighlightEnabled(false);
            trigger.setBackground(glassTriggerBackground(context, CLOSED));
            trigger.setOnClickListener(view -> setOpen(!open));
            trigger.setOnKeyListener((view, code, event) -> escape(code, event));
            trigger.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View host,
                        AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.setClassName("android.widget.Spinner");
                    info.addAction(open ? AccessibilityNodeInfo.AccessibilityAction.ACTION_COLLAPSE
                            : AccessibilityNodeInfo.AccessibilityAction.ACTION_EXPAND);
                }

                @Override public boolean performAccessibilityAction(View host, int action,
                        Bundle args) {
                    if (action == AccessibilityNodeInfo.ACTION_EXPAND) { setOpen(true); return true; }
                    if (action == AccessibilityNodeInfo.ACTION_COLLAPSE) { setOpen(false); return true; }
                    return super.performAccessibilityAction(host, action, args);
                }
            });
            addView(trigger, new LinearLayout.LayoutParams(-1, -2));

            menu = new LinearLayout(context);
            menu.setOrientation(VERTICAL);
            ToolkitScrollView popupScroll = popupScrollView(context);
            int menuPadding = dp(context, MENU_PADDING_DP);
            popupScroll.setAdaptiveRailPadding(menuPadding);
            popupScroll.setPalette(MENU_FILL, BORDER, BLUE);
            scroller = popupScroll;
            scroller.setPadding(menuPadding, menuPadding, menuPadding, menuPadding);
            scroller.setClipToPadding(true);
            scroller.setOverScrollMode(OVER_SCROLL_NEVER);
            scroller.setElevation(dp(context, 6));
            scroller.setBackground(shape(context, MENU_FILL, BORDER, 1, 0, 12));
            scroller.addView(menu, new FrameLayout.LayoutParams(-1, -2));
            scrim = new Scrim(context);
            scrim.addView(scroller, new FrameLayout.LayoutParams(0, 0, Gravity.TOP | Gravity.LEFT));
        }

        /** Replaces the choices. Does not fire the listener. */
        void setOptions(String... values) {
            Context context = getContext();
            styled = null;
            hints = null;
            labels = values.clone();
            options.clear();
            menu.removeAllViews();
            for (int i = 0; i < labels.length; i++) {
                final int index = i;
                Option option = new Option(context);
                option.setText(labels[i]);
                option.setTextSize(TypedValue.COMPLEX_UNIT_PX, 14f * scale(context));
                option.setTextColor(textColors());
                option.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                option.setIncludeFontPadding(false);
                option.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                option.setMaxLines(3);
                int verticalPadding = dp(context, compactOptions ? 4 : 6);
                option.setMinHeight(dp(context, compactOptions ? 40 : 48));
                option.setPadding(dp(context, 12), verticalPadding, dp(context, 36), verticalPadding);
                option.setClickable(true);
                option.setFocusable(true);
                option.setDefaultFocusHighlightEnabled(false);
                option.setBackground(optionBackground(context));
                option.setEnabled(isEnabled());
                option.setOnClickListener(view -> choose(index));
                option.setOnKeyListener((view, code, event) -> escape(code, event));
                option.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                    @Override public void onInitializeAccessibilityNodeInfo(View host,
                            AccessibilityNodeInfo info) {
                        super.onInitializeAccessibilityNodeInfo(host, info);
                        info.setClassName(checked == null ? android.widget.RadioButton.class.getName()
                                : android.widget.CheckBox.class.getName());
                        info.setCheckable(true);
                        info.setChecked(host.isSelected());
                    }
                });
                options.add(option);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
                if (i > 0) params.topMargin = dp(context, 2);
                menu.addView(option, params);
            }
            selected = Math.max(0, Math.min(selected, labels.length - 1));
            bind();
        }

        /**
         * Replaces the choices with styled text (for example a smaller grey second line); spoken
         * labels are the plain text. Does not fire the listener.
         */
        void setStyledOptions(CharSequence... values) {
            String[] plain = new String[values.length];
            for (int i = 0; i < values.length; i++) plain[i] = String.valueOf(values[i]).replace('\n', ' ');
            // A version can change while the list is open. Keep the focused row and scroll position.
            if (open && styled != null && labels.length == plain.length && hints == null && checked == null)
                labels = plain;
            else setOptions(plain);
            styled = values.clone();
            for (int i = 0; i < options.size() && i < styled.length; i++) options.get(i).setText(styled[i]);
            bind();
        }

        /**
         * A grey line under each choice in the open menu (null or empty: none). The closed value and
         * spoken label stay the choice's name; the line is spoken after it. Call after setOptions.
         */
        void setOptionHints(String... values) {
            Context context = getContext();
            hints = new String[labels.length];
            for (int i = 0; i < options.size(); i++) {
                String hint = values != null && i < values.length ? values[i] : null;
                hints[i] = hint == null || hint.isEmpty() ? null : hint;
                Option option = options.get(i);
                if (hints[i] == null) { option.setText(labels[i]); continue; }
                android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder(labels[i]);
                int start = text.length();
                text.append('\n').append(hints[i]);
                text.setSpan(new android.text.style.AbsoluteSizeSpan(Math.round(12f * scale(context)), false),
                        start, text.length(), 0);
                text.setSpan(new android.text.style.ForegroundColorSpan(SECONDARY), start, text.length(), 0);
                option.setText(text);
                option.setMaxLines(Integer.MAX_VALUE);
                option.setLineSpacing(dp(context, 2), 1f);
            }
            bind();
        }

        /** setOptionHints, plus an amber line after a choice's grey one (null or empty: none). */
        void setOptionHints(String[] values, String[] warnings) {
            setOptionHints(values);
            if (warnings == null) return;
            Context context = getContext();
            for (int i = 0; i < options.size() && i < warnings.length; i++) {
                if (warnings[i] == null || warnings[i].isEmpty()) continue;
                Option option = options.get(i);
                android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder(option.getText());
                int start = text.length();
                text.append('\n').append(warnings[i]);
                text.setSpan(new android.text.style.AbsoluteSizeSpan(Math.round(12f * scale(context)), false),
                        start, text.length(), 0);
                text.setSpan(new android.text.style.ForegroundColorSpan(WARNING), start, text.length(), 0);
                option.setText(text);
                option.setMaxLines(Integer.MAX_VALUE);
                option.setLineSpacing(dp(context, 2), 1f);
            }
            bind();
        }

        /** Greys out one choice (it can't be picked); setOptions and setEnabled bring every choice back. */
        void setOptionEnabled(int index, boolean enabled) {
            if (index >= 0 && index < options.size()) options.get(index).setEnabled(enabled && isEnabled());
        }

        /** Updates the shown choice and check mark. Never fires the listener. */
        void setSelectedIndex(int index) {
            selected = Math.max(0, Math.min(index, Math.max(0, labels.length - 1)));
            bind();
        }

        /** A persistent checklist using the same anchored popup, back handling and focus as other selectors. */
        void setChecklist(String[] values, int actionSection, int multiWindowSection, Runnable clear) {
            if (checked == null) trigger.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (r - l != or - ol) bind();
            });
            checked = new boolean[values.length];
            setOptions(values);
            addSectionLabel("Rule properties", 0);
            addSectionLabel("Actions", menu.indexOfChild(options.get(actionSection)));
            addSectionLabel("Multi-window only", menu.indexOfChild(options.get(multiWindowSection)));
            for (Option option : options) option.checkbox = true;
            Context context = getContext();
            LinearLayout footer = new LinearLayout(context);
            footer.setPaddingRelative(dp(context, 6), dp(context, 8), dp(context, 6), dp(context, 4));
            Button clearButton = button(context, "Clear filters", false);
            clearButton.setBackground(hoverFace(context, 8));
            clearButton.setPaddingRelative(dp(context, 4), 0, dp(context, 4), 0);
            clearButton.setOnClickListener(view -> clear.run());
            clearButton.setOnKeyListener((view, key, event) -> escape(key, event));
            footer.addView(clearButton, new LinearLayout.LayoutParams(0, dp(context, 48), 1.5f));
            Button doneButton = button(context, "Done", true);
            doneButton.setBackground(new android.graphics.drawable.InsetDrawable(
                    interactiveRect(PRIMARY_FILL, BLUE, 10, context), 0, dp(context, 4), 0, dp(context, 4)));
            doneButton.setOnClickListener(view -> dismiss());
            doneButton.setOnKeyListener((view, key, event) -> escape(key, event));
            LinearLayout.LayoutParams doneLayout = new LinearLayout.LayoutParams(0, dp(context, 48), 1f);
            doneLayout.setMarginStart(dp(context, 12));
            footer.addView(doneButton, doneLayout);
            menu.addView(footer);
        }

        private void addSectionLabel(String text, int at) {
            TextView heading = readingText(getContext(), text, 12, SECONDARY);
            int inset = dp(getContext(), 12);
            heading.setPaddingRelative(inset, inset, inset, dp(getContext(), 2));
            heading.setAccessibilityHeading(true);
            menu.addView(heading, at);
        }

        void setCheckedOptions(boolean[] values) {
            checked = values.clone();
            bind();
        }

        /** Show each choice as soon as it is made, for selectors that edit a local draft. */
        void useImmediateSelection() { immediateSelection = true; }

        int selectedIndex() { return selected; }

        boolean isOpen() { return open; }

        /** Use the same trigger for a picker with its own dialog. */
        void setOpenAction(Runnable action) { openAction = action; }

        void setOnToggle(OnToggle next) { onToggle = next; }

        /** Use compact rows when the caller next supplies the options. */
        void useCompactOptions() { compactOptions = true; }

        /**
         * Opt-in: the trigger is a cyan text value with a small chevron, sized to its text, for use inside a
         * sentence. Its menu is a compact, fully rounded list sized to the longest option, opening just below
         * (or above) the value. The 48dp touch target is kept; only a smaller pill is drawn.
         */
        void useInlineValue(int verticalOffsetDp) {
            inline = true;
            Context context = getContext();
            trigger.setTextColor(new ColorStateList(
                    new int[][]{new int[]{-android.R.attr.state_enabled}, new int[]{}},
                    new int[]{DISABLED_TEXT, CYAN}));
            trigger.setMinWidth(dp(context, 48));
            trigger.inline = true;
            StateListDrawable states = new StateListDrawable();
            states.addState(new int[]{android.R.attr.state_pressed},
                    shape(context, Color.argb(80, 47, 125, 244), BLUE, 2, 8, 8));
            states.addState(new int[]{android.R.attr.state_focused},
                    shape(context, Color.argb(56, 47, 125, 244), BLUE, 2, 8, 8));
            states.addState(new int[]{android.R.attr.state_hovered},
                    shape(context, HOVER_FILL, HOVER_EDGE, 1, 8, 8));  // The shared blue
            states.addState(new int[]{}, shape(context, Color.TRANSPARENT, Color.TRANSPARENT, 0, 8, 8));
            int inset = Math.max(8, Math.abs(verticalOffsetDp));
            int top = dp(context, inset + verticalOffsetDp);
            int bottom = dp(context, inset - verticalOffsetDp);
            trigger.setBackground(new android.graphics.drawable.InsetDrawable(states, 0, top, 0, bottom));
            trigger.setPaddingRelative(dp(context, 8), top, dp(context, 24), bottom);
            trigger.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
        }

        /** The selected app and its name share one focusable trigger. */
        void bindAppIcon(AppIconLoader loader, String packageName) {
            trigger.setCompoundDrawablePadding(dp(getContext(), 6));
            loader.bindStart(trigger, packageName, dp(getContext(), 20));
        }

        /** Shows this text in the trigger (and speaks it) instead of the selected option's label; null restores it. */
        void setDisplayLabel(String text) {
            display = text;
            bind();
        }

        private int inlineMenuWidth() {
            Paint paint = options.isEmpty() ? trigger.getPaint() : options.get(0).getPaint();
            float widest = 0f;
            for (String label : labels) widest = Math.max(widest, paint.measureText(label));
            if (hints != null) {  // Grey lines wrap at about 300dp, so the menu isn't one tall column
                Paint small = new Paint(paint);
                small.setTextSize(12f * scale(getContext()));
                float cap = dp(getContext(), 300);
                for (String hint : hints) if (hint != null) widest = Math.max(widest, Math.min(cap, small.measureText(hint)));
            }
            // Option text inset (12 start, 36 end for the check mark) plus the menu's padding on both sides.
            return (int) Math.ceil(widest) + dp(getContext(), 12 + 36 + 2 * MENU_PADDING_DP);
        }

        /** Shorter closed dropdown, e.g. 36 to match nearby header buttons. Menu rows keep their height. */
        void setTriggerHeight(int heightDp) {
            Context context = getContext();
            int vertical = dp(context, heightDp < 48 ? 4 : 6);
            trigger.setMinHeight(dp(context, heightDp));
            trigger.setPadding(trigger.getPaddingLeft(), vertical, trigger.getPaddingRight(), vertical);
        }

        /** Width that fits the longest option plus text inset and chevron/check area. */
        int preferredWidthPx() {
            Context context = getContext();
            Paint paint = trigger.getPaint();
            float widest = 0f;
            for (String label : labels) widest = Math.max(widest, paint.measureText(label));
            return (int) Math.ceil(widest) + dp(context, 16 + 40 + 4);
        }

        void setOpen(boolean next) {
            if (open == next) return;
            if (next && openAction != null) {
                if (isEnabled() && isShown()) openAction.run();
                return;
            }
            if (next) {
                FrameLayout host = menuHost();
                if (host == null || !isEnabled() || !isShown() || labels.length == 0
                        || trigger.getWidth() == 0) return;
                Selector previous = active.get();
                if (previous != null && previous != this) previous.close();
                open = true;
                active = new WeakReference<>(this);
                showMenu(host);
            } else {
                open = false;
                hideMenu();
                if (active.get() == this) active.clear();
            }
            trigger.expanded = open;
            trigger.invalidate();
            bind();
            if (onToggle != null) onToggle.onToggle(open);
        }

        void close() { setOpen(false); }

        @Override public void setEnabled(boolean enabled) {
            super.setEnabled(enabled);
            if (trigger == null) return;
            trigger.setEnabled(enabled);
            for (Option option : options) option.setEnabled(enabled);
            if (!enabled) setOpen(false);
        }

        @Override protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            setOpen(false);
        }

        @Override protected void onVisibilityChanged(View changedView, int visibility) {
            super.onVisibilityChanged(changedView, visibility);
            if (open && visibility != VISIBLE) setOpen(false);
        }

        private void choose(int index) {
            if (checked == null) dismiss();
            if (immediateSelection) setSelectedIndex(index);
            if (listener != null) listener.onSelected(index);
        }

        /** Closes the menu, moving focus back to the trigger first if the menu held it. */
        private void dismiss() {
            if (scrim.hasFocus()) trigger.requestFocus();
            setOpen(false);
        }

        private boolean escape(int code, KeyEvent event) {
            if (!open || (code != KeyEvent.KEYCODE_ESCAPE && code != KeyEvent.KEYCODE_BACK)
                    || event.getAction() != KeyEvent.ACTION_DOWN) return false;
            dismiss();
            return true;
        }

        private FrameLayout menuHost() {
            View root = getRootView();
            View content = root.findViewById(android.R.id.content);
            if (content instanceof FrameLayout) return (FrameLayout) content;
            return root instanceof FrameLayout ? (FrameLayout) root : null;
        }

        private Activity activity() {
            Context context = getContext();
            while (context instanceof ContextWrapper) {
                if (context instanceof Activity) return (Activity) context;
                context = ((ContextWrapper) context).getBaseContext();
            }
            return null;
        }

        private void showMenu(FrameLayout host) {
            host.addView(scrim, new FrameLayout.LayoutParams(-1, -1));
            layoutMenu();
            ViewTreeObserver observer = trigger.getViewTreeObserver();
            if (observer.isAlive()) {
                observer.addOnGlobalLayoutListener(relayout);
                observer.addOnScrollChangedListener(rescroll);
                watched = observer;
            }
            Activity activity = activity();
            if (activity != null && Build.VERSION.SDK_INT >= 33) {
                try {
                    backHook = Back33.register(activity, this::dismiss);
                    backOwner = activity;
                } catch (RuntimeException ignored) {
                    backHook = null;
                }
            }
            // Touch mode still needs focus inside the scrim so Back/Escape reach it.
            if (isInTouchMode()) scrim.requestFocus();
            else options.get(selected).requestFocus();
            scroller.post(this::revealSelected);
        }

        private void hideMenu() {
            ViewTreeObserver observer = watched;
            watched = null;
            if (observer != null && observer.isAlive()) {
                observer.removeOnGlobalLayoutListener(relayout);
                observer.removeOnScrollChangedListener(rescroll);
            }
            if (backOwner != null && backHook != null && Build.VERSION.SDK_INT >= 33) {
                try {
                    Back33.unregister(backOwner, backHook);
                } catch (RuntimeException ignored) {
                    // The activity is already tearing down.
                }
            }
            backOwner = null;
            backHook = null;
            ViewParent parent = scrim.getParent();
            if (parent instanceof ViewGroup) ((ViewGroup) parent).removeView(scrim);
            scroller.scrollTo(0, 0);
            applyPlacement(CLOSED);
        }

        private void revealSelected() {
            if (!open || selected >= options.size()) return;
            Option option = options.get(selected);
            int offset = option.getTop() - Math.max(0, (scroller.getHeight() - option.getHeight()) / 2);
            scroller.scrollTo(0, Math.max(0, offset));
        }

        /**
         * Places the menu at the trigger's width: below if it fits, else above, else on the
         * roomier side with a scrolling list, always inside the host's visible bounds.
         */
        private void layoutMenu() {
            ViewParent parent = scrim.getParent();
            if (!open || !(parent instanceof ViewGroup)) return;
            if (!trigger.isShown()) {
                post(() -> setOpen(false));
                return;
            }
            ViewGroup host = (ViewGroup) parent;
            Context context = getContext();
            int[] at = new int[2];
            int[] origin = new int[2];
            trigger.getLocationInWindow(at);
            host.getLocationInWindow(origin);
            int margin = dp(context, 8);
            int seam = inline ? -dp(context, 2) : dp(context, 1);  // inline menus float just clear of the value
            int width = inline ? Math.min(inlineMenuWidth(), Math.max(0, host.getWidth() - 2 * margin))
                    : trigger.getWidth();
            int triggerHeight = trigger.getHeight();
            int x = at[0] - origin[0];
            int y = at[1] - origin[1];
            if (inline) x = Math.max(margin, Math.min(x, host.getWidth() - width - margin));
            else if (host.getWidth() >= width) x = Math.max(0, Math.min(x, host.getWidth() - width));
            // Probe fitting content at the rest width, not a previous overflow rail's gutter.
            // ToolkitScrollView reserves the rail itself if the chosen viewport overflows.
            int padX = 2 * dp(context, MENU_PADDING_DP);
            int padY = scroller.getPaddingTop() + scroller.getPaddingBottom();
            menu.measure(MeasureSpec.makeMeasureSpec(Math.max(0, width - padX), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            int wanted = menu.getMeasuredHeight() + padY;
            int below = host.getHeight() - (y + triggerHeight) - margin + seam;
            int above = y - margin + seam;
            boolean openBelow = wanted <= below || (wanted > above && below >= above);
            int height = Math.max(Math.min(wanted, openBelow ? below : above),
                    Math.min(wanted, dp(context, 56)));
            if (inline && wanted > height) {
                // A scrolling inline menu gives its scroll rail a gutter; widen it by that much so the choices keep
                // their width (they broke mid-word, e.g. "Accessibili / ty" in the Smart folder menu).
                int wider = Math.min(width + dp(context, ScrollRailMetrics.GUTTER) - dp(context, MENU_PADDING_DP),
                        Math.max(0, host.getWidth() - 2 * margin));
                if (wider > width) {
                    width = wider;
                    x = Math.max(margin, Math.min(at[0] - origin[0], host.getWidth() - width - margin));
                    // Wider lines can wrap less, so everything may fit without the rail: end the menu under the last choice.
                    menu.measure(MeasureSpec.makeMeasureSpec(Math.max(0, width - padX), MeasureSpec.EXACTLY),
                            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                    height = Math.min(height, menu.getMeasuredHeight() + padY);
                }
            }
            int top = openBelow ? y + triggerHeight - seam : y + seam - height;
            applyPlacement(openBelow ? BELOW : ABOVE);
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) scroller.getLayoutParams();
            if (params.width != width || params.height != height
                    || params.leftMargin != x || params.topMargin != top) {
                params.width = width;
                params.height = height;
                params.leftMargin = x;
                params.topMargin = top;
                scroller.setLayoutParams(params);
            }
        }

        private void applyPlacement(int next) {
            if (placement == next) return;
            placement = next;
            // The open menu stays solid (it floats over the rows); while it is open the button turns solid
            // too, so the two still read as one joined shape. Closed, a see-through button is see-through again.
            if (!inline) {  // an inline value keeps its own text-style face; its menu is not joined to it
                // An inset face (the blended header field) set the trigger's padding to its insets, which put
                // the text against the field's edge; the trigger keeps its own padding.
                keepPadding(trigger, closedFace != null && next == CLOSED ? closedFace.get()
                        : compactHeader && next == CLOSED ? compactHeaderField(getContext())
                        : glass && next == CLOSED ? glassTriggerBackground(getContext(), next)
                        : triggerBackground(getContext(), next));
            }
            if (compactHeader) setHeaderPadding();
            if (next != CLOSED) {
                scroller.setBackground(shape(getContext(), MENU_FILL, BORDER, 1,
                        inline || next == ABOVE ? 12 : 0, inline || next == BELOW ? 12 : 0));
            }
        }

        /** Full-host layer that exists only while open: outside taps dismiss, nothing leaks through. */
        private final class Scrim extends FrameLayout {
            Scrim(Context context) {
                super(context);
                setFocusable(true);
                setFocusableInTouchMode(true);
                setDefaultFocusHighlightEnabled(false);
                setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            }

            @Override public boolean onTouchEvent(MotionEvent event) {
                if (event.getActionMasked() == MotionEvent.ACTION_UP) dismiss();
                return true;
            }

            @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
                super.dispatchGenericMotionEvent(event);
                return true;
            }

            @Override public boolean dispatchKeyEvent(KeyEvent event) {
                int code = event.getKeyCode();
                if (code == KeyEvent.KEYCODE_ESCAPE || code == KeyEvent.KEYCODE_BACK) {
                    if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                        dismiss();
                    }
                    return true;
                }
                return super.dispatchKeyEvent(event);
            }

            /** Keep keyboard focus inside the menu while it is open. */
            @Override public View focusSearch(View focused, int direction) {
                return FocusFinder.getInstance().findNextFocus(this, focused, direction);
            }
        }

        @android.annotation.TargetApi(33)
        private static final class Back33 {
            static Object register(Activity activity, Runnable action) {
                android.window.OnBackInvokedCallback callback = action::run;
                activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                        android.window.OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback);
                return callback;
            }

            static void unregister(Activity activity, Object callback) {
                activity.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                        (android.window.OnBackInvokedCallback) callback);
            }
        }

        void setSubject(String title) {
            subject = title;
            bind();
        }

        private void bind() {
            String label = labels.length == 0 ? "" : labels[selected];
            String shown = display != null ? display : label;
            if (checked != null) {
                java.util.List<String> names = new java.util.ArrayList<>();
                for (int i = 0; i < checked.length; i++) if (checked[i]) names.add(labels[i]);
                spokenSelection = names.isEmpty() ? "All rules" : String.join(", ", names);
                shown = spokenSelection;
                int available = trigger.getWidth() - trigger.getPaddingLeft() - trigger.getPaddingRight();
                for (int n = names.size(); n > 1 && trigger.getPaint().measureText(shown) > available; n--)
                    shown = String.join(", ", names.subList(0, n - 1)) + " +" + (names.size() - n + 1);
            }
            if (styled != null && selected < styled.length && display == null) trigger.setText(styled[selected]);
            else if (!shown.contentEquals(trigger.getText())) trigger.setText(shown);
            describe(trigger, subject + ", " + (checked == null ? shown : spokenSelection)
                    + (open ? ", expanded" : ", collapsed"));
            for (int i = 0; i < options.size(); i++) {
                boolean active = checked == null ? i == selected : checked[i];
                Option option = options.get(i);
                option.setSelected(active);
                String hint = hints != null && i < hints.length && hints[i] != null ? ". " + hints[i] : "";
                describe(option, labels[i] + (active ? ", selected" : "") + hint);
            }
        }

        private static void describe(View view, String text) {
            if (!text.contentEquals(String.valueOf(view.getContentDescription()))) {
                view.setContentDescription(text);
            }
        }

        private static android.content.res.ColorStateList textColors() {
            return new ColorStateList(
                    new int[][]{new int[]{-android.R.attr.state_enabled}, new int[]{}},
                    new int[]{DISABLED_TEXT, TEXT});
        }

        private static GradientDrawable shape(Context context, int fill, int stroke,
                int strokeDp, float topDp, float bottomDp) {
            GradientDrawable drawable = new GradientDrawable();
            float top = dp(context, topDp);
            float bottom = dp(context, bottomDp);
            drawable.setColor(fill);
            drawable.setCornerRadii(new float[]{top, top, top, top, bottom, bottom, bottom, bottom});
            drawable.setStroke(dp(context, strokeDp), stroke);
            return drawable;
        }

        /**
         * See-through inside see-through cards: a little brighter than the card (white 10% fill, 24%
         * edge) so it still reads as a control; hover brighter; focus and press use the shared blue.
         */
        void setGlass(boolean value) {
            glass = value;
            trigger.setBackground(value ? glassTriggerBackground(getContext(), CLOSED) : triggerBackground(getContext(), CLOSED));
        }

        void useCompactHeaderStyle() {
            compactHeader = true;
            trigger.setTypeface(Typeface.DEFAULT);
            trigger.setBackground(compactHeaderField(getContext()));
            setHeaderPadding();
        }

        /** A different closed face for a compact header selector (inside a top bar); null restores it. */
        void useClosedFace(java.util.function.Supplier<android.graphics.drawable.Drawable> face) {
            closedFace = face;
            if (placement == CLOSED) keepPadding(trigger, face != null ? face.get() : compactHeaderField(getContext()));
        }

        private void setHeaderPadding() {
            trigger.setPaddingRelative(dp(getContext(), 12), 0, dp(getContext(), 36), 0);
        }

        private static StateListDrawable glassTriggerBackground(Context context, int placement) {
            float top = placement == ABOVE ? 0 : 12;
            float bottom = placement == BELOW ? 0 : 12;
            StateListDrawable states = new StateListDrawable();
            states.addState(new int[]{-android.R.attr.state_enabled},
                    shape(context, Color.argb(10, 255, 255, 255), Color.argb(26, 255, 255, 255), 1, top, bottom));
            states.addState(new int[]{android.R.attr.state_pressed},
                    shape(context, Color.argb(80, 47, 125, 244), BLUE, 2, top, bottom));
            states.addState(new int[]{android.R.attr.state_focused},
                    shape(context, Color.argb(56, 47, 125, 244), BLUE, 2, top, bottom));
            states.addState(new int[]{android.R.attr.state_hovered},
                    shape(context, HOVER_FILL, HOVER_EDGE, 1, top, bottom));  // The shared blue
            states.addState(new int[]{}, shape(context, GLASS_CONTROL_FILL, GLASS_CONTROL_EDGE, 1, top, bottom));
            return states;
        }

        private static StateListDrawable triggerBackground(Context context, int placement) {
            // The edge facing an open menu goes square so the two read as one joined shape.
            float top = placement == ABOVE ? 0 : 12;
            float bottom = placement == BELOW ? 0 : 12;
            StateListDrawable states = new StateListDrawable();
            states.addState(new int[]{-android.R.attr.state_enabled},
                    shape(context, Color.rgb(28, 29, 32), Color.rgb(52, 54, 59), 1, top, bottom));
            states.addState(new int[]{android.R.attr.state_pressed},
                    shape(context, Color.rgb(44, 56, 80), BLUE, 2, top, bottom));
            states.addState(new int[]{android.R.attr.state_focused},
                    shape(context, Color.rgb(54, 58, 66), BLUE, 2, top, bottom));
            states.addState(new int[]{android.R.attr.state_hovered},
                    shape(context, Color.rgb(56, 56, 60), SECONDARY, 1, top, bottom));
            states.addState(new int[]{}, shape(context, CONTROL_FILL, CONTROL_BORDER, 1, top, bottom));
            return states;
        }

        static final int COMPACT_DIALOG_HIT_INSET_DP=6;
        /** The same closed selector face for settings whose choices require their existing dialog. */
        static void styleCompactDialogTrigger(Button button) {
            Context context=button.getContext();
            int inset=dp(context,COMPACT_DIALOG_HIT_INSET_DP);
            button.setBackgroundTintList(null);
            button.setStateListAnimator(null);
            button.setBackground(new android.graphics.drawable.InsetDrawable(glassTriggerBackground(context,CLOSED),0,inset,0,inset));
            button.setTextSize(TypedValue.COMPLEX_UNIT_PX,14f*scale(context));
            button.setTextColor(textColors());
            button.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            button.setPaddingRelative(dp(context,16),dp(context,10),dp(context,14),dp(context,10));
            button.setMinHeight(dp(context,48));
            button.setMinimumHeight(dp(context,48));
            button.setCompoundDrawablePadding(dp(context,8));
            button.setCompoundDrawablesRelativeWithIntrinsicBounds(null,null,new DisclosureChevron(context),null);
        }

        private static StateListDrawable optionBackground(Context context) {
            StateListDrawable states = new StateListDrawable();
            states.addState(new int[]{-android.R.attr.state_enabled, android.R.attr.state_selected},
                    shape(context, Color.rgb(34, 40, 52), Color.rgb(52, 54, 59), 1, 10, 10));
            states.addState(new int[]{-android.R.attr.state_enabled},
                    shape(context, Color.rgb(28, 29, 32), Color.rgb(28, 29, 32), 1, 10, 10));
            states.addState(new int[]{android.R.attr.state_pressed},
                    shape(context, Color.rgb(40, 60, 96), BLUE, 2, 10, 10));
            states.addState(new int[]{android.R.attr.state_focused, android.R.attr.state_selected},
                    shape(context, SELECTED_FILL, BLUE, 2, 10, 10));
            states.addState(new int[]{android.R.attr.state_focused},
                    shape(context, Color.rgb(52, 54, 60), BLUE, 2, 10, 10));
            states.addState(new int[]{android.R.attr.state_hovered, android.R.attr.state_selected},
                    shape(context, Color.rgb(36, 62, 106), Color.rgb(140, 180, 250), 1, 10, 10));
            states.addState(new int[]{android.R.attr.state_hovered},
                    shape(context, Color.rgb(52, 52, 56), SECONDARY, 1, 10, 10));
            states.addState(new int[]{android.R.attr.state_selected},
                    shape(context, SELECTED_FILL, SELECTED_FILL, 1, 10, 10));
            states.addState(new int[]{}, shape(context, MENU_FILL, MENU_FILL, 1, 10, 10));
            return states;
        }

        private static final class Trigger extends TextView {
            /** An inline chevron's size, in ems. */
            static final float INLINE_WIDTH_EM = .5f, INLINE_STROKE_EM = .085f;
            boolean expanded, inline;
            private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Path chevron = new Path();
            private final android.graphics.Rect letter = new android.graphics.Rect();

            Trigger(Context context) {
                super(context);
                ink.setStyle(Paint.Style.STROKE);
                ink.setStrokeCap(Paint.Cap.ROUND);
                ink.setStrokeJoin(Paint.Join.ROUND);
            }

            @Override protected void onDraw(Canvas canvas) {
                super.onDraw(canvas);
                float s = scale(getContext());
                ink.setColor(!isEnabled() ? DISABLED_TEXT : inline ? CYAN
                        : isPressed() || isHovered() || isFocused() || expanded ? TEXT : SECONDARY);
                if (inline) {
                    // Sized from the value's text (half a letter wide, half as tall as wide) and centred on its
                    // lowercase letters, like the editor title's chevron. It starts where the 10 dp one did, 6 dp
                    // after the text; the padding (tap and hover area) is unchanged.
                    float size = getPaint().getTextSize();
                    float stroke = Math.max(1.5f * s, size * INLINE_STROKE_EM), width = size * INLINE_WIDTH_EM;
                    getPaint().getTextBounds("x", 0, 1, letter);
                    float middle = getBaseline() - letter.height() / 2f;
                    float inset = 18f * s - stroke / 2f;
                    float left = getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                            ? inset - width : getWidth() - inset;
                    float half = (expanded ? -1f : 1f) * width / 4f;
                    ink.setStrokeWidth(stroke);
                    chevron.reset();
                    chevron.moveTo(left, middle - half);
                    chevron.lineTo(left + width / 2f, middle + half);
                    chevron.lineTo(left + width, middle - half);
                    canvas.drawPath(chevron, ink);
                    return;
                }
                ink.setStrokeWidth(2f * s);
                float right = getWidth() - (inline ? 8f : 16f) * s;
                float left = right - (inline ? 10f : 12f) * s;
                // The inline label can sit above or below the center of the touch target.
                float cy = (getHeight() + (inline ? getPaddingTop() - getPaddingBottom() : 0)) / 2f;
                float tip = (expanded ? -3f : 3f) * (inline ? .8f : 1f) * s;
                chevron.reset();
                chevron.moveTo(left, cy - tip);
                chevron.lineTo((left + right) / 2f, cy + tip);
                chevron.lineTo(right, cy - tip);
                canvas.drawPath(chevron, ink);
            }

            @Override protected void drawableStateChanged() {
                super.drawableStateChanged();
                invalidate();
            }
        }

        private static final class Option extends TextView {
            boolean checkbox;
            private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Path check = new Path();

            Option(Context context) {
                super(context);
                ink.setStyle(Paint.Style.STROKE);
                ink.setStrokeCap(Paint.Cap.ROUND);
                ink.setStrokeJoin(Paint.Join.ROUND);
            }

            @Override protected void onDraw(Canvas canvas) {
                super.onDraw(canvas);
                float s = scale(getContext());
                ink.setStrokeWidth(2f * s);
                ink.setColor(isEnabled() ? CHECK : DISABLED_TEXT);
                float right = getWidth() - 12f * s;
                float left = right - 12f * s;
                float cy = getHeight() / 2f;
                if (checkbox) canvas.drawRoundRect(left - 3*s, cy - 9*s, right + 3*s, cy + 9*s, 3*s, 3*s, ink);
                if (!isSelected()) return;
                check.reset();
                check.moveTo(left, cy);
                check.lineTo(left + 4f * s, cy + 4f * s);
                check.lineTo(right, cy - 4f * s);
                canvas.drawPath(check, ink);
            }

            @Override protected void drawableStateChanged() {
                super.drawableStateChanged();
                invalidate();
            }
        }
    }

    /**
     * Search plus one filter selector. Both children always exist; only orientation and
     * layout params change. At 600dp or wider they share a row (search takes the remainder).
     * From 360dp (portrait at the Pod's window size) they share a row too, the
     * filter at most 45% of it; only narrower than that the filter stacks under search.
     */
    /** A control inside a see-through card: white 10% fill, 24% edge (GlassSurface rows are 7% / 13%). */
    static final int GLASS_CONTROL_FILL = Color.argb(26, 255, 255, 255), GLASS_CONTROL_EDGE = Color.argb(60, 255, 255, 255);

    static final class SearchFilterRow extends LinearLayout {
        /** Side by side from this width (search and filter share one row). */
        static final int SIDE_BY_SIDE_DP = 360;
        private final View search;
        private final View gap;
        private final Selector filter;
        private final boolean compactHeader;

        SearchFilterRow(Context context, View search, Selector filter) {
            this(context, search, filter, false);
        }

        SearchFilterRow(Context context, View search, Selector filter, boolean compactHeader) {
            super(context);
            this.search = search;
            this.filter = filter;
            this.compactHeader = compactHeader;
            if (compactHeader) filter.useCompactHeaderStyle();
            // Every page's search and filter share Automations' blended field, and the
            // search shows the magnifier.
            search.setBackground(blendedHeaderField(context));
            if (search instanceof TextView field) {
                android.graphics.drawable.Drawable[] icons = field.getCompoundDrawablesRelative();
                if (icons[0] == null) {
                    // Keep the end icon (voice search's mic / clear).
                    field.setCompoundDrawablesRelative(settingsSearchIcon(context), icons[1], icons[2], icons[3]);
                    field.setCompoundDrawablePadding(dp(context, 10));
                }
                field.setPaddingRelative(dp(context, 12), 0, dp(context, 12), 0);
            }
            filter.useClosedFace(() -> blendedHeaderField(context));
            setGravity(Gravity.TOP);
            addView(search, new LinearLayout.LayoutParams(-1, dp(context, 48)));
            gap = new View(context);
            gap.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(gap, new LinearLayout.LayoutParams(dp(context, 12), dp(context, 8)));
            addView(filter, new LinearLayout.LayoutParams(-1, -2));
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            Context context = getContext();
            int width = MeasureSpec.getSize(widthSpec);
            boolean measured = MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED;
            boolean wide = measured && width >= dp(context, 600);
            boolean side = measured && width >= dp(context, compactHeader ? 286 : SIDE_BY_SIDE_DP);
            setOrientation(side ? HORIZONTAL : VERTICAL);
            LinearLayout.LayoutParams searchParams = (LinearLayout.LayoutParams) search.getLayoutParams();
            LinearLayout.LayoutParams gapParams = (LinearLayout.LayoutParams) gap.getLayoutParams();
            LinearLayout.LayoutParams filterParams = (LinearLayout.LayoutParams) filter.getLayoutParams();
            if (side) {
                searchParams.width = 0;
                searchParams.weight = 1f;
                gapParams.width = dp(context, compactHeader ? 8 : wide ? 12 : 10);
                gapParams.height = 1;
                filterParams.width = wide ? Math.max(dp(context, 200),
                        Math.min(filter.preferredWidthPx(), dp(context, 240)))
                        : Math.max(dp(context, 140), Math.min(filter.preferredWidthPx(), Math.round(width * 0.45f)));
                filterParams.weight = 0f;
                filterParams.topMargin = 0;
            } else {
                searchParams.width = -1;
                searchParams.weight = 0f;
                gapParams.width = 1;
                gapParams.height = dp(context, 8);
                filterParams.width = -1;
                filterParams.weight = 0f;
                filterParams.topMargin = 0;
            }
            filterParams.setMarginStart(0);
            filterParams.leftMargin = filterParams.rightMargin = 0;
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    /**
     * Stroked chevron matching the shared selector trigger, for disclosures and dropdown
     * buttons. Points down when collapsed and up when expanded. Gray at rest, white while
     * pressed, hovered or focused, and the shared disabled gray when disabled.
     */
    static final class DisclosureChevron extends android.graphics.drawable.Drawable {
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final float unit;
        private boolean expanded;
        private int resting = SECONDARY, color = SECONDARY;

        DisclosureChevron(Context context) {
            unit = scale(context);
            ink.setStyle(Paint.Style.STROKE);
            ink.setStrokeCap(Paint.Cap.ROUND);
            ink.setStrokeJoin(Paint.Join.ROUND);
        }

        /** Cyan beside a cyan label. */
        void setRestingColor(int value) {
            resting = value;
            color = value;
            invalidateSelf();
        }

        void setExpanded(boolean value) {
            if (expanded == value) return;
            expanded = value;
            invalidateSelf();
        }

        @Override public int getIntrinsicWidth() { return Math.round(16 * unit); }
        @Override public int getIntrinsicHeight() { return Math.round(16 * unit); }
        @Override public boolean isStateful() { return true; }

        @Override protected boolean onStateChange(int[] state) {
            boolean enabled = false, active = false;
            for (int value : state) {
                if (value == android.R.attr.state_enabled) enabled = true;
                if (value == android.R.attr.state_pressed || value == android.R.attr.state_hovered
                        || value == android.R.attr.state_focused) active = true;
            }
            int next = !enabled ? DISABLED_TEXT : active ? TEXT : resting;
            if (next == color) return false;
            color = next;
            invalidateSelf();
            return true;
        }

        @Override public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            float cx = bounds.exactCenterX(), cy = bounds.exactCenterY();
            float half = 6f * unit, tip = (expanded ? -3f : 3f) * unit;
            ink.setStrokeWidth(2f * unit);
            ink.setColor(color);
            path.reset();
            path.moveTo(cx - half, cy - tip);
            path.lineTo(cx, cy + tip);
            path.lineTo(cx + half, cy - tip);
            canvas.drawPath(path, ink);
        }

        @Override public void setAlpha(int alpha) { ink.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { ink.setColorFilter(filter); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /**
     * Cyan book link to Gesture guides, shared by Custom gestures and the main status card.
     * Icon-only keeps a 44-unit target; colour changes only on hover, press and focus.
     */
    static TextView guidesLink(Context context, boolean showLabel) {
        return headerLink(context, "Guides", R.drawable.ic_guide_book, "Open gesture guides", showLabel);
    }

    static TextView popupCursorLink(Context context) {
        TextView link = headerLink(context, "Popups & cursor", R.drawable.ic_popup_cursor,
                "Popups and cursor settings", true);
        link.setTooltipText("Popups & cursor");
        return link;
    }

    /**
     * The Draw page's "Test gestures" link: a clipboard (a pass row and a fail row) and the word, the look
     * and sizes of {@link #guidesLink}.
     */
    static TextView testGesturesLink(Context context) {
        return headerLink(context, "Test gestures", R.drawable.ic_test_gestures, "Test your drawn gestures", true);
    }

    /** Cyan sliders link to the Gesture modes page; same look and sizes as {@link #guidesLink}. */
    static TextView gestureModesLink(Context context, boolean showLabel) {
        return headerLink(context, "Gesture modes", R.drawable.ic_customize_sliders,
                "Open gesture modes", showLabel);
    }

    /**
     * Cyan "Gestures  ›" text link from the main status card to the Custom gestures page. Always
     * labelled (no icon); the trailing chevron marks it as a link and keeps a 44-unit target.
     */
    static TextView gesturesLink(Context context) {
        return textLink(context, "Gestures", "Open custom gestures");
    }

    /**
     * A cyan "{@code label}  ›" text link, the look of {@link #gesturesLink} (the Draw page's "Test gestures ›"
     * uses it too).
     */
    static TextView textLink(Context context, String label, String description) {
        TextView link = readingText(context, label, 13, CYAN);
        link.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        link.setGravity(Gravity.CENTER);
        link.setClickable(true);
        link.setFocusable(true);
        link.setContentDescription(description);
        // The chevron is an icon, not a larger text glyph, so the word stays vertically centred;
        // the gap is two of the link's own spaces.
        android.graphics.drawable.Drawable chevron = context.getDrawable(R.drawable.ic_link_chevron);
        if (chevron != null) {
            chevron = chevron.mutate();
            chevron.setTint(CYAN);
            chevron.setBounds(0, 0, dp(context, 8), dp(context, 12));
            link.setCompoundDrawablesRelative(null, null, chevron, null);
            link.setCompoundDrawablePadding(Math.round(link.getPaint().measureText("  ")));
        }
        // Compact highlight (set before the padding, which an inset background would replace).
        link.setBackground(compactLinkStates(context));
        int side = dp(context, HOVER_GAP_DP);
        link.setPadding(side, 0, side, 0);
        link.setMinWidth(dp(context, 44));
        return link;
    }

    /** A header link with its words and chevron, or only its icon when the page title needs the room. */
    private record CompactLink(String label, android.graphics.drawable.Drawable chevron, int gap,
            android.graphics.drawable.Drawable icon) {}

    /** "Voice commands ›" for a {@link HeaderLinkGroup}; in a narrow window only the microphone stays. */
    static TextView voiceCommandsLink(Context context) {
        TextView link = textLink(context, VoiceCommandsActivity.TITLE, "Open voice commands");
        link.setTag(R.id.toolkit_header_link_label, new CompactLink(VoiceCommandsActivity.TITLE,
                link.getCompoundDrawablesRelative()[2], link.getCompoundDrawablePadding(),
                VoiceMicGlyph.icon(dp(context, 18), CYAN)));
        return link;
    }

    private static void showCompactLink(TextView link, CompactLink parts, boolean words) {
        Context context = link.getContext();
        int side = words ? dp(context, HOVER_GAP_DP) : (dp(context, 44) - dp(context, 18)) / 2;
        int right = words ? side : dp(context, 44) - dp(context, 18) - side;
        link.setText(words ? parts.label() : "");
        link.setTooltipText(words ? null : parts.label());
        link.setCompoundDrawablesRelative(words ? null : parts.icon(), null, words ? parts.chevron() : null, null);
        link.setCompoundDrawablePadding(words ? parts.gap() : 0);
        link.setPadding(side, 0, right, 0);
    }

    private static TextView headerLink(Context context, String label, int iconRes,
            String description, boolean showLabel) {
        TextView link = readingText(context, "", 13, CYAN);
        link.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        link.setGravity(Gravity.CENTER);
        link.setClickable(true);
        link.setFocusable(true);
        link.setContentDescription(description);
        link.setTag(R.id.toolkit_header_link_label, label);
        android.graphics.drawable.Drawable glyph = context.getDrawable(iconRes);
        if (glyph != null) {
            glyph = glyph.mutate();
            glyph.setTint(CYAN);
            int icon = dp(context, 18);
            glyph.setBounds(0, 0, icon, icon);
            link.setCompoundDrawablesRelative(glyph, null, null, null);
        }
        // Compact highlight first: an inset background replaces padding, which the label sets.
        link.setBackground(compactLinkStates(context));
        setHeaderLinkLabel(link, showLabel);
        return link;
    }

    /** Shows or hides a header link's word; icon-only keeps a 44-unit target. */
    static void setHeaderLinkLabel(TextView link, boolean showLabel) {
        Object label = link.getTag(R.id.toolkit_header_link_label);
        if (label instanceof CompactLink parts) {
            showCompactLink(link, parts, showLabel);
            return;
        }
        Context context = link.getContext();
        int icon = dp(context, 18), side = showLabel ? dp(context, 9) : (dp(context, 44) - icon) / 2;
        // Icon-only: the odd pixel goes to the right, so the target is a full 44 units.
        int right = showLabel ? side : dp(context, 44) - icon - side;
        link.setText(showLabel && label instanceof String text ? text : "");
        link.setPadding(side, 0, right, 0);
        link.setCompoundDrawablePadding(showLabel ? dp(context, 7) : 0);
    }

    /**
     * {@link #linkStates} drawn as a compact ~30-unit pill inside a taller (44-unit) link target.
     * It carries padding, so set it before the view's own padding.
     */
    static android.graphics.drawable.Drawable compactLinkStates(Context context) {
        int inset = dp(context, 7);
        return new android.graphics.drawable.InsetDrawable(linkStates(context), 0, inset, 0, inset);
    }

    /** Background shared by cyan links: fill on press and hover, cyan outline on press and focus. */
    static StateListDrawable linkStates(Context context) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed},
                roundRect(Color.rgb(39, 51, 65), CYAN, 12, context));
        // The shared hover tint.
        states.addState(new int[]{android.R.attr.state_hovered},
                roundRect(HOVER_FILL, Color.TRANSPARENT, 12, context));
        states.addState(new int[]{android.R.attr.state_focused},
                roundRect(HOVER_FILL, CYAN, 12, context));
        states.addState(new int[]{}, roundRect(Color.TRANSPARENT, Color.TRANSPARENT, 12, context));
        return states;
    }

    /** Cyan link text that brightens with its link target's press, hover and focus. */
    static ColorStateList linkText() {
        int active = androidx.core.graphics.ColorUtils.blendARGB(CYAN, Color.WHITE, .45f);
        return new ColorStateList(new int[][]{{android.R.attr.state_pressed}, {android.R.attr.state_hovered},
                {android.R.attr.state_focused}, {}}, new int[]{active, active, active, CYAN});
    }

    static void immersive(View view) {
        view.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }
}
