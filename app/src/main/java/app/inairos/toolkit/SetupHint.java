package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.ForegroundColorSpan;
import android.text.style.TypefaceSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

/**
 * The slim line above two tab groups. It names the open tabs ("Setting up Single-window · 2D") in the tabs' own
 * colors and says that each combination is set up separately. One line when it fits, two lines otherwise. It's
 * information, not a control, so it takes no focus and has no hover.
 */
@android.annotation.SuppressLint("ViewConstructor")  // made in code, never from XML
final class SetupHint extends TextView {
    static final String LEAD = "Setting up ";
    static final String EACH = "You can set each combination separately.", EACH_SHORT = "Set each combination separately.";
    static final String WINDOW_ONLY = "You can set each window mode separately.",
            WINDOW_ONLY_SHORT = "Set each window mode separately.";
    static final String SHARED = "Used in both window modes.";
    /** The second tab group's teal (Display mode, Opens, Connects, Starts). */
    static final int SECOND_ACCENT = Color.rgb(70, 194, 192);
    private static final float SIZE = 12f, SMALLEST_LINE = 11f, SMALLEST = 9.25f, STEP = .25f;
    /** Narrower than this, the tabs themselves say "Single" and "Multi". */
    private static final int BRIEF_DP = 240;
    private static final int RADIUS = 9;

    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint probe = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface plain = Typeface.create("sans-serif", Typeface.NORMAL),
            medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private String window = "", brief = "", second = "";
    private int laidOutFor = -1;

    SetupHint(Context context) {
        super(context);
        setTag("setup-hint");
        setTextColor(PodUi.SECONDARY);
        setTypeface(plain);
        setIncludeFontPadding(false);
        setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        setLineSpacing(0f, 1.12f);
        setMinHeight(dp(30));
        setPadding(dp(12), dp(6), dp(8), dp(6));
        setBackground(PodUi.roundRect(Color.argb(209, 38, 44, 56), Color.TRANSPARENT, RADIUS, context));
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(1.3f * PodUi.scale(context));
    }

    /** The open tabs: a window mode, a second tab, or both. {@code brief} is the window mode's short name. */
    void show(String window, String brief, String second) {
        String w = window == null ? "" : window, b = brief == null ? w : brief, s = second == null ? "" : second;
        if (w.equals(this.window) && b.equals(this.brief) && s.equals(this.second)) return;
        this.window = w;
        this.brief = b;
        this.second = s;
        laidOutFor = -1;
        colorEdge();
        setContentDescription(LEAD + names(w, s) + ". " + sentence(false));
        requestLayout();
        invalidate();
    }

    private static String names(String window, String second) {
        return window.isEmpty() ? second : second.isEmpty() ? window : window + " \u00b7 " + second;
    }

    private String sentence(boolean small) {
        if (window.isEmpty()) return SHARED;
        if (second.isEmpty()) return small ? WINDOW_ONLY_SHORT : WINDOW_ONLY;
        return small ? EACH_SHORT : EACH;
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED ? dp(480) : MeasureSpec.getSize(widthSpec);
        if (width != laidOutFor) {
            laidOutFor = width;
            arrange(width);
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    private void arrange(int width) {
        float room = width - getPaddingLeft() - getPaddingRight(), unit = PodUi.scale(getContext());
        String names = names(window, second);
        String end = ".\u2002" + sentence(false);
        for (float size = SIZE; size >= SMALLEST_LINE; size -= STEP) {
            float px = size * unit;
            if (measure(LEAD, plain, px) + measure(names, medium, px) + measure(end, plain, px) <= room) {
                compose(window, end, px);
                return;
            }
        }
        float size = SIZE * unit;
        String shown = width < dp(BRIEF_DP) ? brief : window, below = sentence(true);
        names = names(shown, second);
        while (size > SMALLEST * unit && Math.max(measure(LEAD, plain, size) + measure(names, medium, size),
                measure(below, plain, size)) > room) size -= STEP * unit;
        compose(shown, "\n" + below, size);
    }

    private float measure(String text, Typeface face, float size) {
        probe.setTypeface(face);
        probe.setTextSize(size);
        return probe.measureText(text);
    }

    private void compose(String shown, String end, float size) {
        SpannableStringBuilder text = new SpannableStringBuilder(LEAD);
        name(text, shown, PodUi.ACTIVE);
        if (!shown.isEmpty() && !second.isEmpty()) text.append(" \u00b7 ");
        name(text, second, SECOND_ACCENT);
        text.append(end);
        setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        setText(text);
    }

    private static void name(SpannableStringBuilder text, String name, int accent) {
        if (name.isEmpty()) return;
        int start = text.length();
        text.append(name);
        text.setSpan(new TypefaceSpan("sans-serif-medium"), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new ForegroundColorSpan(ColorUtils.blendARGB(accent, PodUi.TEXT, .42f)), start, text.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    /** The border: blue on its top half for the window mode, teal on its bottom half for the second tab. */
    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        colorEdge();
    }

    private void colorEdge() {
        int top = soft(window.isEmpty() ? SECOND_ACCENT : PodUi.ACTIVE), bottom = soft(second.isEmpty() ? PodUi.ACTIVE : SECOND_ACCENT);
        edge.setShader(new LinearGradient(0f, 0f, 0f, Math.max(1, getHeight()), new int[]{top, top, bottom, bottom},
                new float[]{0f, .47f, .53f, 1f}, Shader.TileMode.CLAMP));
    }

    private static int soft(int color) { return ColorUtils.setAlphaComponent(color, 215); }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float half = edge.getStrokeWidth() / 2f, radius = dp(RADIUS) - half;
        canvas.drawRoundRect(half, half, getWidth() - half, getHeight() - half, radius, radius, edge);
    }

    private int dp(float value) { return PodUi.dp(getContext(), value); }
}
