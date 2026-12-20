package app.inairos.toolkit;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import java.util.ArrayList;
import java.util.List;

/**
 * A page's content (the app drawer's apps, the main page's cards and search results) with the built-in
 * search keypad over its bottom. Where the keypad leaves room beside it (the compact keypad in landscape and
 * widescreen, the full one in widescreen), the content and its scroll bar run down beside the keypad to its bottom edge,
 * but never show behind it: they fade out along the keypad's top and both sides over {@link DrawerKeypad#fadeDp()}.
 * Beside it, the scrolling lists get that much more room at their end ({@link #addScroll}), so their last row can still
 * scroll clear of the keypad and its fade. Where the keypad nearly fills the width (portrait, the full keypad with its
 * number pad in landscape) the content and scroll bars end above the keypad and the lists fade out just above it, as
 * before (their own fades, so the scroll bars stay whole).
 */
@SuppressLint("ViewConstructor")  // built in code only, never inflated
final class KeypadStage extends FrameLayout {
    /** The narrowest gap beside the keypad that shows content; less, and the content ends above the keypad. */
    static final int MIN_SIDE_DP = 120;
    static final String TAG = "keypad-stage";
    private final View content;
    private DrawerKeypad keypad;
    /** The scrolling lists, their contents (whose bottom padding gets {@link #room} added) and how much each has now. */
    private final List<ScrollView> scrolls = new ArrayList<>();
    private final List<View> padded = new ArrayList<>();
    private final List<Integer> applied = new ArrayList<>();
    private int room, listFade = -1;
    private boolean sides;
    // The fade beside the keypad: erases the content from clear (outside) to gone (at the keypad), like
    // ToolkitScrollView's bottom fade. Unit gradients stretched with a matrix, so drawing allocates nothing.
    private static final int[] FADE_IN = {0x00000000, 0x66000000, 0xFF000000};
    private static final float[] FADE_AT = {0f, .55f, 1f};
    private final LinearGradient vertical = new LinearGradient(0, 0, 0, 1, FADE_IN, FADE_AT, Shader.TileMode.CLAMP);
    private final LinearGradient horizontal = new LinearGradient(0, 0, 1, 0, FADE_IN, FADE_AT, Shader.TileMode.CLAMP);
    private final RadialGradient corner = new RadialGradient(0, 0, 1, new int[]{0xFF000000, 0x66000000, 0x00000000},
            new float[]{0f, .45f, 1f}, Shader.TileMode.CLAMP);
    private final Paint solid = new Paint(), verticalPaint = new Paint(Paint.ANTI_ALIAS_FLAG),
            horizontalPaint = new Paint(Paint.ANTI_ALIAS_FLAG), cornerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix matrix = new Matrix();

    KeypadStage(Context context, View content) {
        super(context);
        this.content = content;
        setTag(TAG);
        addView(content, new LayoutParams(-1, -1));
        PorterDuffXfermode erase = new PorterDuffXfermode(PorterDuff.Mode.DST_OUT);
        for (Paint paint : new Paint[]{solid, verticalPaint, horizontalPaint, cornerPaint}) paint.setXfermode(erase);
        verticalPaint.setShader(vertical);
        horizontalPaint.setShader(horizontal);
        cornerPaint.setShader(corner);
    }

    /** The keypad, over the bottom of the content. */
    void setKeypad(DrawerKeypad value) {
        if (keypad != null) removeView(keypad);
        keypad = value;
        addView(keypad, new LayoutParams(-1, -2, Gravity.BOTTOM));
    }

    /** A scrolling list and its content: beside the keypad the content's bottom padding grows by the keypad's room;
     *  above it the list fades out at its own bottom (a {@link ToolkitScrollView}'s fade, or the native fading edge). */
    void addScroll(ScrollView scroll, View view) {
        scrolls.add(scroll);
        padded.add(view);
        applied.add(0);
        if (room > 0) apply();
        listFade = -1;
        requestLayout();
    }

    /** Whether the content shows beside the keypad now (tests). */
    boolean contentBeside() { return sides && keypadUp(); }

    /** How much room the lists get at their end now (tests). */
    int room() { return room; }

    private boolean keypadUp() { return keypad != null && keypad.getVisibility() == VISIBLE; }

    private int fade() { return keypad == null ? 0 : PodUi.dp(getContext(), keypad.fadeDp()); }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        boolean up = keypadUp();
        int height = 0;
        boolean beside = false;
        if (up) {
            measureChildWithMargins(keypad, widthSpec, 0, heightSpec, 0);
            height = keypad.getMeasuredHeight();
            int panel = keypad.getChildCount() > 0 ? keypad.getChildAt(0).getMeasuredWidth() : 0;
            beside = (MeasureSpec.getSize(widthSpec) - panel) / 2 >= PodUi.dp(getContext(), MIN_SIDE_DP);
        }
        sides = beside;
        // Beside: the content runs to the bottom; otherwise it ends at the keypad's top.
        LayoutParams params = (LayoutParams) content.getLayoutParams();
        int margin = up && !beside ? height : 0;
        if (params.bottomMargin != margin) params.bottomMargin = margin;
        int wanted = up && beside ? height + fade() : 0;
        if (wanted != room) {
            room = wanted;
            apply();
        }
        int below = up && !beside ? fade() : 0;  // above the keypad: the lists' own bottom fade
        if (below != listFade) {
            listFade = below;
            for (ScrollView scroll : scrolls) {
                if (scroll instanceof ToolkitScrollView list) list.setBottomFade(below);
                else {
                    if (below > 0) scroll.setFadingEdgeLength(below);
                    scroll.setVerticalFadingEdgeEnabled(below > 0);
                }
            }
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    private void apply() {
        for (int i = 0; i < padded.size(); i++) {
            View view = padded.get(i);
            int base = view.getPaddingBottom() - applied.get(i);
            if (view.getPaddingBottom() != base + room)
                view.setPadding(view.getPaddingLeft(), view.getPaddingTop(), view.getPaddingRight(), base + room);
            applied.set(i, room);
        }
    }

    @Override protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
        if (child != content || !sides || !keypadUp() || keypad.getChildCount() == 0)
            return super.drawChild(canvas, child, drawingTime);
        int layer = canvas.saveLayer(0, 0, getWidth(), getHeight(), null);
        boolean more = super.drawChild(canvas, child, drawingTime);
        erase(canvas);
        canvas.restoreToCount(layer);
        return more;
    }

    /** Erases the content behind the keypad and fades it out above and beside it. */
    private void erase(Canvas canvas) {
        int f = fade();
        View panel = keypad.getChildAt(0);
        float top = keypad.getTop() + panel.getTop();
        float left = keypad.getLeft() + panel.getLeft();
        float right = keypad.getLeft() + panel.getRight();
        float bottom = getHeight();
        canvas.drawRect(left, top, right, bottom, solid);
        if (f <= 0) return;
        matrix.setScale(1, f);  // above the keypad: clear at top - f, gone at its top
        matrix.postTranslate(0, top - f);
        vertical.setLocalMatrix(matrix);
        canvas.drawRect(left, top - f, right, top, verticalPaint);
        matrix.setScale(f, 1);  // left of it: clear at left - f, gone at its edge
        matrix.postTranslate(left - f, 0);
        horizontal.setLocalMatrix(matrix);
        canvas.drawRect(left - f, top, left, bottom, horizontalPaint);
        matrix.setScale(-f, 1);  // right of it, mirrored
        matrix.postTranslate(right + f, 0);
        horizontal.setLocalMatrix(matrix);
        canvas.drawRect(right, top, right + f, bottom, horizontalPaint);
        matrix.setScale(f, f);  // the two top corners: round fades around the keypad's top corners
        matrix.postTranslate(left, top);
        corner.setLocalMatrix(matrix);
        canvas.drawRect(left - f, top - f, left, top, cornerPaint);
        matrix.setScale(f, f);
        matrix.postTranslate(right, top);
        corner.setLocalMatrix(matrix);
        canvas.drawRect(right, top - f, right + f, top, cornerPaint);
    }
}
