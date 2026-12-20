package app.inairos.toolkit;

import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Gesture settings: popup style and duration and the cursor while custom gestures are on. Opened from the
 * gear on the Custom gestures page (GestureModesActivity); it was the main gestures page with links to Guides and Gesture
 * modes.
 */
public final class CustomGesturesActivity extends ToolkitActivity {
    static final String TITLE = "Gesture settings", SUBTITLE = "Popups and cursor while using gestures";
    private GesturePopupSettingsPanel settingsPanel;
    private Button save;
    private PodSetupLayout setupLayout;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(PodUi.BG);
        getWindow().setNavigationBarColor(PodUi.BG);
        setContentView(buildPage());
        settingsPanel.restoreDraft(state);
        PodUi.immersive(getWindow().getDecorView());
    }

    @Override protected void onResume() {
        super.onResume();
        PodUi.immersive(getWindow().getDecorView());
        if (settingsPanel != null) settingsPanel.refreshFromPreferences();
    }

    private int dp(int value) { return PodUi.dp(this, value); }

    private LinearLayout.LayoutParams lp(int width, int height, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, height);
        params.topMargin = dp(top);
        return params;
    }

    @Override protected boolean hasUnsavedChanges(){return settingsPanel!=null&&settingsPanel.hasUnsavedChanges();}
    // The Unsaved changes prompt offers Save.
    @Override protected boolean canSaveFromPrompt(){return settingsPanel!=null;}
    @Override protected boolean saveFromPrompt(){settingsPanel.save();return true;}
    @Override protected boolean closeNavigationMenus(){return settingsPanel!=null&&settingsPanel.closeMenus();}
    @Override protected void onSaveInstanceState(Bundle state){if(settingsPanel!=null)settingsPanel.saveDraft(state);super.onSaveInstanceState(state);}

    private LinearLayout buildPage() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(PodUi.pageBackground(this));
        root.setPadding(0, 0, 0, dp(20));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        Button back = PodUi.backButton(this);
        back.setOnClickListener(v -> onBackPressed());
        header.addView(back, PodUi.backLayout(this));
        // This page opens from the gear on Custom gestures (GestureModesActivity, the main gestures page
        // now), like Draw settings from the Draw page. Guides lives on that page.
        TextView title = PodUi.readingText(this, TITLE, 20, PodUi.TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        title.setMaxLines(1);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        header.addView(title, new LinearLayout.LayoutParams(0, dp(48), 1f));
        save = PodUi.headerSaveButton(this, "Save gesture settings");
        save.setOnClickListener(v -> { if (settingsPanel != null) settingsPanel.save(); });
        header.addView(save, PodUi.headerSaveLayout(this));
        root.addView(PodUi.pageHeader(this, header, back, title, SUBTITLE), lp(-1, -2, 0));
        PodUi.addFixedSectionGap(root);

        GesturePopupPreview preview = new GesturePopupPreview(this);
        // The Toolkit scroll bar (and its side gap rule) instead of Android's own thin one at the window edge.
        ToolkitScrollView scroll = new ToolkitScrollView(this);
        scroll.setTag("custom-gesture-scroll");
        scroll.setPalette(PodUi.BG, PodUi.BORDER, PodUi.BLUE);
        scroll.setAdaptiveRailGutter(true);
        // The preview sizes its two screens to what is visible without scrolling.
        scroll.setViewportListener(visible -> {
            preview.setViewportHeight(visible);
            if (setupLayout != null) setupLayout.setViewport(visible);
        });
        scroll.setFillViewport(false);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setPadding(dp(24), dp(16), 0, dp(24)); // The right inset is the setup layout's (setEdgeInset)

        // Shared setup layout: popup preview beside the settings on wide windows; narrow
        // windows show it inside the form, directly under the Style choice it previews.
        settingsPanel = new GesturePopupSettingsPanel(this);
        PodSetupLayout setup = new PodSetupLayout(this, preview, settingsPanel);
        setupLayout = setup;
        setup.setTag("custom-gesture-setup");
        setup.setControlsFirstWhenStacked(true);
        setup.setStackedSlot(settingsPanel.previewSlot());
        // Inside the form the popups show without the display frame, to keep it compact.
        setup.setStackListener(stacked -> preview.setFramed(!stacked));
        settingsPanel.setDraftListener(preview::show);
        settingsPanel.setDirtyListener(save::setEnabled);
        setup.setEdgeInset(dp(24));
        content.addView(setup, lp(-1, -2, 0));
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        return root;
    }

}
