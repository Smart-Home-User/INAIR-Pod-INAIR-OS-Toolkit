package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

/**
 * A radio mark: a 20-unit ring (grey, blue when chosen) with a blue dot when chosen. Shared by RadioOptionRow and
 * RadioStops; the row or stop around it says its state to screen readers.
 */
final class RadioMark extends View {
    /** The ring's outer radius in dp (the stops' joining line starts this far from the centre). */
    static final float RADIUS_DP = 10f;
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean checked;
    private final boolean darkCenter;

    RadioMark(Context context) {
        this(context, false);
    }

    RadioMark(Context context, boolean darkCenter) {
        super(context);
        this.darkCenter = darkCenter;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void setChecked(boolean value) {
        if (checked == value) return;
        checked = value;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        float density = getResources().getDisplayMetrics().density;
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        if (darkCenter) {
            ink.setStyle(Paint.Style.FILL);
            ink.setColor(Color.rgb(16, 21, 27));
            canvas.drawCircle(cx, cy, (RADIUS_DP - 1f) * density, ink);
        }
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(2f * density);
        ink.setColor(checked ? PodUi.BLUE : darkCenter ? Color.rgb(193, 201, 210) : PodUi.SECONDARY);
        canvas.drawCircle(cx, cy, RADIUS_DP * density - ink.getStrokeWidth() / 2f, ink);
        if (!checked) return;
        ink.setStyle(Paint.Style.FILL);
        canvas.drawCircle(cx, cy, 5f * density, ink);
    }
}
