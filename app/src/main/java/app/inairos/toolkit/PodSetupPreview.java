package app.inairos.toolkit;

import android.content.Context;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

/** Square, touch-transparent live preview with its read-only caption, sized from the real window. */
final class PodSetupPreview extends FrameLayout {
    /** Window facts the owning page knows at measure time. */
    interface Room {
        int viewport();
        boolean stacked();
        /** Height the rest of the page needs beside a side-by-side preview. */
        int reserved();
    }

    private final View preview;
    private final TextView caption;
    private final Room room;

    PodSetupPreview(Context c, View preview, String captionTag, Room room) {
        super(c);
        this.preview = preview;
        this.room = room;
        preview.setClickable(false);
        preview.setLongClickable(false);
        preview.setFocusable(false);
        addView(preview, new LayoutParams(0, 0, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        caption = PodUi.readingText(c, "Live preview · read-only", 13, PodUi.SECONDARY);
        caption.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        caption.setTag(captionTag);
        caption.setClickable(false);
        caption.setFocusable(false);
        addView(caption, new LayoutParams(0, 0, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
    }

    /** Replaces the caption (e.g. the camera's live size and frame rate). */
    void setCaption(CharSequence text) {
        if (!text.toString().contentEquals(caption.getText())) caption.setText(text);
    }

    @Override protected void onMeasure(int w, int h) {
        Context c = getContext();
        int width = MeasureSpec.getSize(w);
        int gap = PodUi.dp(c, 8);
        caption.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        int captionH = caption.getMeasuredHeight();
        int viewport = room.viewport();
        int side;
        if (room.stacked()) {
            side = Math.min(width, PodUi.dp(c, 340));
            if (viewport > 0) side = Math.min(side, Math.max(PodUi.dp(c, 160), viewport * 35 / 100));
        } else {
            side = Math.min(width, PodUi.dp(c, 520));
            if (viewport > 0) side = Math.min(side,
                    Math.max(PodUi.dp(c, 160), viewport - room.reserved() - gap - captionH));
        }
        side = Math.max(0, side);
        preview.measure(MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY));
        side = preview.getMeasuredHeight();
        setMeasuredDimension(width, side + gap + captionH);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) { return false; }
    @Override public boolean dispatchTouchEvent(MotionEvent e) { return false; }
}
