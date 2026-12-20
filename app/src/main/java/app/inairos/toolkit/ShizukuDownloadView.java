package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/** A non-interactive progress row underneath the existing status and Cancel controls. */
final class ShizukuDownloadView extends ViewGroup {
    private final TextView percent, estimate;
    private TextView heading;
    private final Track track;
    private final int gap;
    private boolean stacked, visible;
    private ShizukuBuildInstaller.Transfer transfer;
    private ShizukuBuildInstaller.Transfer.Reading last;
    private final Runnable sample = this::sample;

    ShizukuDownloadView(Context context) {
        super(context);
        gap = PodUi.dp(context, 12);
        setTag("shizuku-download");
        track = new Track(context);
        percent = PodUi.readingText(context, "", 14, PodUi.CYAN);
        percent.setTypeface(Typeface.DEFAULT_BOLD);
        percent.setGravity(Gravity.CENTER);
        estimate = PodUi.readingText(context, "", 12.5f, PodUi.SECONDARY);
        estimate.setGravity(Gravity.END);
        addView(track);
        addView(percent);
        addView(estimate);
        setVisibility(GONE);
    }

    void bind(ShizukuBuildInstaller.Transfer next, TextView heading) {
        this.heading = heading;
        if (transfer == next) return;
        transfer = next;
        last = null;
        setVisibility(next == null ? GONE : VISIBLE);
        sample();
    }

    @Override public void onVisibilityAggregated(boolean shown) {
        super.onVisibilityAggregated(shown);
        visible = shown;
        sample();
    }

    @Override protected void onDetachedFromWindow() {
        visible = false;
        removeCallbacks(sample);
        super.onDetachedFromWindow();
    }

    private void sample() {
        removeCallbacks(sample);
        if (transfer == null || !visible || !isAttachedToWindow()) return;
        display(transfer.read(SystemClock.elapsedRealtime()));
        postDelayed(sample, 350);
    }

    private void display(ShizukuBuildInstaller.Transfer.Reading value) {
        if (value.equals(last)) return;
        if (last == null || !last.amount().equals(value.amount())) heading.setText(String.format(java.util.Locale.ROOT, "Downloading · %s", value.amount()));
        if (last == null || last.percent() != value.percent()) percent.setText(String.format(java.util.Locale.ROOT, "%d%%", value.percent()));
        if (last == null || !last.time().equals(value.time())) estimate.setText(value.time());
        last = value;
        if (track.percent != value.percent()) {
            track.percent = value.percent();
            track.invalidate();
        }
    }

    private int reserve(TextView label, String longest) {
        return (int) Math.ceil(label.getPaint().measureText(longest)) + PodUi.dp(getContext(), 4);
    }

    @Override protected void onMeasure(int w, int h) {
        int width = MeasureSpec.getSize(w);
        int digits = reserve(percent, "100%");
        int time = Math.min(width, Math.max(reserve(estimate, "Over a minute left"),
                reserve(estimate, "Waiting for data…")));
        stacked = width < PodUi.dp(getContext(), 128) + digits + time + 2 * gap;
        int exact = MeasureSpec.EXACTLY;
        int free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        percent.measure(MeasureSpec.makeMeasureSpec(digits, exact), free);
        estimate.measure(MeasureSpec.makeMeasureSpec(stacked ? width : time, exact), free);
        int bar = Math.max(0, width - digits - gap - (stacked ? 0 : time + gap));
        track.measure(MeasureSpec.makeMeasureSpec(bar, exact),
                MeasureSpec.makeMeasureSpec(PodUi.dp(getContext(), 6), exact));
        int height = stacked ? percent.getMeasuredHeight() + estimate.getMeasuredHeight()
                : Math.max(percent.getMeasuredHeight(), estimate.getMeasuredHeight());
        setMeasuredDimension(width, resolveSize(height + gap / 2, h));
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int line = stacked ? percent.getMeasuredHeight() : getMeasuredHeight() - gap / 2;
        int barTop = (line - track.getMeasuredHeight()) / 2;
        int pctTop = (line - percent.getMeasuredHeight()) / 2;
        int pctLeft = track.getMeasuredWidth() + gap;
        int etaTop = stacked ? line : (line - estimate.getMeasuredHeight()) / 2;
        track.layout(0, barTop, track.getMeasuredWidth(), barTop + track.getMeasuredHeight());
        percent.layout(pctLeft, pctTop, pctLeft + percent.getMeasuredWidth(), pctTop + percent.getMeasuredHeight());
        estimate.layout(getWidth() - estimate.getMeasuredWidth(), etaTop, getWidth(), etaTop + estimate.getMeasuredHeight());
    }

    private static final class Track extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int percent;
        Track(Context context) { super(context); }

        @Override protected void onDraw(Canvas canvas) {
            float r = getHeight() / 2f;
            paint.setColor(PodUi.CONTROL_FILL);
            canvas.drawRoundRect(0, 0, getWidth(), getHeight(), r, r, paint);
            paint.setColor(PodUi.CYAN);
            canvas.drawRoundRect(0, 0, getWidth() * percent / 100f, getHeight(), r, r, paint);
        }
    }
}
