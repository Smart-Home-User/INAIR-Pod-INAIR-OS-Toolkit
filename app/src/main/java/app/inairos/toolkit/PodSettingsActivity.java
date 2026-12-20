package app.inairos.toolkit;

import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Widget Deck's ordinary-app settings host. Effects stay in the shared controller. */
public final class PodSettingsActivity extends ToolkitActivity {
    private PodSettingsController controller;
    private PodSettingsPanel panel;
    private boolean resumed;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        controller = new PodSettingsController(this, () -> {
            if (resumed && panel != null) panel.bind(controller.snapshot());
        });
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(PodUi.pageBackground(this));
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        Button back = PodUi.backButton(this);
        back.setOnClickListener(v -> onBackPressed());
        header.addView(back, PodUi.backLayout(this));
        TextView title = PodUi.text(this, WidgetPages.POD_SETTINGS_TITLE, 20, PodUi.TEXT);
        header.addView(title);
        root.addView(PodUi.pageHeader(this, header, back, title, "Pod screen and connection settings"));
        PodUi.addFixedSectionGap(root);
        panel = new PodSettingsPanel(this, controller.snapshot(), new PodSettingsPanel.Actions() {
            public void brightness(int percent) { if (resumed) controller.setPercent(percent); }
            public void keepAwake(int group, boolean enabled) {
                if (resumed) controller.setKeepAwake(group, enabled);
            }
            public void openDebugging() { openChild(WidgetPages.DEBUGGING); }
            public void openAccess() { openChild(WidgetPages.CONTROLS); }
            public void lowPowerStandby() {
                // Shown as it is again when nothing changes; otherwise the new reading follows.
                if (!resumed || !controller.toggleLowPowerStandby()) panel.bind(controller.snapshot());
            }
        });
        root.addView(panel, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        getWindow().setStatusBarColor(PodUi.BG);
        getWindow().setNavigationBarColor(PodUi.BG);
        PodUi.immersive(root);
    }

    private void openChild(int page) {
        if (resumed) PodWidgetDeckActivity.openSettingsChild(this, page);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        controller.visible(true);
        panel.bind(controller.snapshot());
    }

    @Override protected void onPause() {
        resumed = false;
        panel.cancelBrightnessInput();
        controller.visible(false);
        super.onPause();
    }

    @Override protected void onDestroy() {
        controller.close();
        super.onDestroy();
    }
}
