package app.inairos.toolkit;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

/** USB Camera setup page layout: live camera preview beside the camera settings. Presentation only. */
final class CameraSettingsView extends LinearLayout {
    /** Centers and caps the page content; the surrounding scroll view stays full width. */
    private static final class Column extends LinearLayout {
        Column(Context c) { super(c); setOrientation(VERTICAL); }
        @Override protected void onMeasure(int w, int h) {
            int cap = Math.min(MeasureSpec.getSize(w), PodUi.dp(getContext(), PodSetupLayout.MAX_WIDTH_DP));
            super.onMeasure(MeasureSpec.makeMeasureSpec(cap, MeasureSpec.EXACTLY), h);
        }
    }

    final PodSetupPreview previewBox;
    final PodSetupLayout setup;
    final LinearLayout card;
    private int viewportHeight;

    CameraSettingsView(Context c, View preview, CameraSettingsPanel panel) {
        super(c);
        setOrientation(VERTICAL);
        ToolkitScrollView scroll = new ToolkitScrollView(c);
        scroll.setTag("camera-settings-scroll");
        scroll.setAdaptiveRailGutter(true);
        scroll.setFillViewport(false);
        addView(scroll, new LayoutParams(-1, -1));
        Column page = new Column(c);
        page.setPadding(dp(16), dp(8), 0, dp(16)); // The right inset is the setup layout's (setEdgeInset)
        scroll.addView(page, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL));

        card = new LinearLayout(c);
        card.setTag("camera-settings-content");
        card.setOrientation(VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.setBackground(PodUi.pageCard(12, c));
        card.addView(panel, new LayoutParams(-1, -2));

        previewBox = new PodSetupPreview(c, preview, "camera-preview-caption", new PodSetupPreview.Room() {
            public int viewport() { return viewportHeight; }
            public boolean stacked() { return setup.getOrientation() == VERTICAL; }
            public int reserved() { return dp(52); }
        });
        previewBox.setCaption("Live preview");
        setup = new PodSetupLayout(c, previewBox, card);
        setup.setEdgeInset(dp(16));
        page.addView(setup, new LinearLayout.LayoutParams(-1, -2));
    }

    @Override protected void onMeasure(int w, int h) {
        viewportHeight = MeasureSpec.getMode(h) == MeasureSpec.UNSPECIFIED ? 0 : MeasureSpec.getSize(h);
        super.onMeasure(w, h);
    }

    private int dp(float v) { return PodUi.dp(getContext(), v); }
}
