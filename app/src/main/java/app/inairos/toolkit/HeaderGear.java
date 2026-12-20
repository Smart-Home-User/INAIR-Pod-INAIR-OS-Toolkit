package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/**
 * An icon-only gear at the right of a page header that opens the page's settings. The same gear as the
 * Widget Deck rows and the Pod's settings pages (WidgetNavigationGlyphs), grey at rest and blue on hover, press or focus
 * (an icon-only control changes colour, no box), in a 44-unit target.
 */
@android.annotation.SuppressLint("ViewConstructor")  // made in code with its action, never from XML
final class HeaderGear extends View {
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);

    HeaderGear(Context context, String description) {
        super(context);
        setClickable(true);
        setFocusable(true);
        setDefaultFocusHighlightEnabled(false);
        setContentDescription(description);
        setTooltipText(description);
        // The soft highlight behind the gear, inside the 44-unit target.
        setBackground(PodUi.softHover(context, 10, 3, 3));
        ink.setStrokeCap(Paint.Cap.ROUND);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int size = PodUi.dp(getContext(), 44);
        setMeasuredDimension(resolveSize(size, widthSpec), resolveSize(size, heightSpec));
    }

    @Override protected void onDraw(Canvas canvas) {
        boolean active = isPressed() || isHovered() || isFocused();
        int color = !isEnabled() ? PodUi.DISABLED_TEXT : active ? PodUi.BLUE : PodUi.SECONDARY;
        WidgetNavigationGlyphs.drawSettingsGear(canvas, ink, getWidth() / 2f, getHeight() / 2f, color,
                PodUi.dp(getContext(), 22));
    }

    @Override protected void drawableStateChanged() {
        super.drawableStateChanged();
        invalidate();
    }
}
