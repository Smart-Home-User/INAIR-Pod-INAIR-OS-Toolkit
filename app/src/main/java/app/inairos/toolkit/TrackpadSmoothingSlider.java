package app.inairos.toolkit;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.Locale;

/**
 * Shared smoothing control. The caller owns persistence and its chosen pointer output. The trailing label shows
 * the slider strength (position as a percentage, with a name only at the Off/Low/Balanced/High anchors). It is
 * not a measured input latency.
 */
final class TrackpadSmoothingSlider extends LinearLayout {
    private final TextView label;
    private final TextView value;
    private final SeekBar bar;
    private Runnable changed = () -> {};
    private boolean tracking;

    public TrackpadSmoothingSlider(Context context) {
        this(context, TrackpadPointerPacing.OFF);
    }

    TrackpadSmoothingSlider(Context context, int setting) {
        super(context);
        setOrientation(VERTICAL);
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        // The slider's own description covers both texts; avoid reading them twice.
        header.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        label = PodUi.readingText(context, "Cursor smoothing", 14f, PodUi.TEXT);
        label.setTag("trackpad-pacing-label");
        header.addView(label, new LayoutParams(0, -2, 1f));
        value = PodUi.readingText(context, "", 14f, PodUi.TEXT);
        value.setTag("trackpad-pacing-value");
        value.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        value.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_END);
        LayoutParams valueParams = new LayoutParams(-2, -2);
        valueParams.setMarginStart(dp(8));
        header.addView(value, valueParams);
        addView(header, new LayoutParams(-1, -2));
        bar = new SeekBar(context);
        bar.setTag("trackpad-pacing");
        bar.setMax(TrackpadPointerPacing.SLIDER_MAX);
        bar.setProgressTintList(ColorStateList.valueOf(PodUi.BLUE));
        bar.setThumbTintList(ColorStateList.valueOf(PodUi.BLUE));
        LayoutParams sliderParams = new LayoutParams(-1, dp(48));
        sliderParams.topMargin = dp(2);
        addView(bar, sliderParams);
        PodUi.hoverSelf(bar);  // Hover
        setSetting(setting);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar view, int progress, boolean user) {
                refreshLabel();
                // Accessibility and keyboard changes do not have a touch-stop event.
                if (user && !tracking) changed.run();
            }
            @Override public void onStartTrackingTouch(SeekBar view) { tracking = true; }
            @Override public void onStopTrackingTouch(SeekBar view) {
                tracking = false;
                changed.run();
            }
        });
    }

    void onSettingChanged(Runnable callback) { changed = callback == null ? () -> {} : callback; }
    int setting() { return TrackpadPointerPacing.fromSliderProgress(bar.getProgress()); }
    void setSetting(int setting) {
        bar.setProgress(TrackpadPointerPacing.sliderProgress(setting));
        refreshLabel();
    }
    private void refreshLabel() {
        int progress = bar.getProgress();
        int percent = Math.round(progress * 100f / TrackpadPointerPacing.SLIDER_MAX);
        String name = TrackpadPointerPacing.label(setting());
        // Names only at the real anchors; any other position shows just its strength.
        String text = "Custom".equals(name)
                ? String.format(Locale.getDefault(), "%d%%", percent)
                : String.format(Locale.getDefault(), "%s · %d%%", name, percent);
        value.setText(text);
        bar.setContentDescription("Cursor smoothing · " + text);
    }
    private int dp(float amount) { return PodUi.dp(getContext(), amount); }
}
