package app.inairos.toolkit;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;

/** Keep the edge-hold card full width below both context cards at every window size. */
final class ExternalHoldCardLayout extends LinearLayout {
    ExternalHoldCardLayout(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setGravity(Gravity.START);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        if (getChildCount() == 1) {
            int width = MeasureSpec.getSize(widthSpec);
            View card = getChildAt(0);
            LayoutParams params = (LayoutParams) card.getLayoutParams();
            if (params.width != width) {
                params.width = width;
                card.setLayoutParams(params);
            }
        }
        super.onMeasure(widthSpec, heightSpec);
    }
}
