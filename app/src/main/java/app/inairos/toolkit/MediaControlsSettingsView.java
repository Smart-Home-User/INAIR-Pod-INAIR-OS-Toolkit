package app.inairos.toolkit;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

/** Media Controls setup page: live read-only Pod preview beside one reusable settings panel. Presentation only. */
final class MediaControlsSettingsView extends LinearLayout {
    interface Actions extends MediaControlsSettingsPanel.Actions {}

    /** Centers and caps the page content; the surrounding scroll view stays full width. */
    private static final class Column extends LinearLayout {
        Column(Context c) { super(c); setOrientation(VERTICAL); }
        @Override protected void onMeasure(int w, int h) {
            int cap = Math.min(MeasureSpec.getSize(w), PodUi.dp(getContext(), PodSetupLayout.MAX_WIDTH_DP));
            super.onMeasure(MeasureSpec.makeMeasureSpec(cap, MeasureSpec.EXACTLY), h);
        }
    }

    private final MediaControlsSettingsPanel panel;
    private final PodSetupLayout setup;
    private int viewportHeight;

    MediaControlsSettingsView(Context c, View preview, Actions actions) {
        super(c);
        setOrientation(VERTICAL);
        ToolkitScrollView scroll = new ToolkitScrollView(c);
        scroll.setTag("media-settings-scroll");
        scroll.setAdaptiveRailGutter(true);
        scroll.setFillViewport(false);
        addView(scroll, new LayoutParams(-1, -1));
        Column page = new Column(c);
        page.setPadding(dp(16), dp(8), 0, dp(16)); // The right inset is the setup layout's (setEdgeInset)
        scroll.addView(page, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL));

        LinearLayout card = new LinearLayout(c);
        card.setTag("media-settings-content");
        card.setOrientation(VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.setBackground(PodUi.pageCard(12, c));
        panel = new MediaControlsSettingsPanel(c, actions);
        card.addView(panel, new LinearLayout.LayoutParams(-1, -2));

        PodSetupPreview box = new PodSetupPreview(c, preview, "media-preview-caption", new PodSetupPreview.Room() {
            public int viewport() { return viewportHeight; }
            public boolean stacked() { return MediaControlsSettingsView.this.setup.getOrientation() == VERTICAL; }
            public int reserved() { return dp(52); }
        });
        setup = new PodSetupLayout(c, box, card);
        setup.setEdgeInset(dp(16));
        page.addView(setup, new LinearLayout.LayoutParams(-1, -2));
    }

    @Override protected void onMeasure(int w, int h) {
        viewportHeight = MeasureSpec.getMode(h) == MeasureSpec.UNSPECIFIED ? 0 : MeasureSpec.getSize(h);
        super.onMeasure(w, h);
    }

    /** Reads current state only; never writes. */
    void refresh() { panel.refresh(); }

    private int dp(float v) { return PodUi.dp(getContext(), v); }
}
