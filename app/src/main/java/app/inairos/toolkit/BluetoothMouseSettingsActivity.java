package app.inairos.toolkit;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Ordinary app fallback; the helper Widget Deck presents an in-widget popup. */
public final class BluetoothMouseSettingsActivity extends ToolkitActivity {
    private static final String EXTRA_FROM_POD = "bluetooth_settings_from_pod";
    private TextView permissionStatus;
    private Button allow;
    private Button androidPermission;
    private Button bluetooth;
    private AlertDialog dialog;
    private boolean resumed;
    private BluetoothMouseSettingsActions actions;
    private BluetoothMouseSettingsPanel panel;
    private InputSettingsDraft draft;
    private BluetoothConnectionView connection;
    private boolean fromPod;
    private ExternalDisplayMonitor externalDisplayMonitor;

    static void open(android.content.Context context, boolean guide) {
        Intent intent = new Intent(context, BluetoothMouseSettingsActivity.class)
                .putExtra("guide", guide).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }
    static void openFromPod(android.content.Context context, boolean guide) {
        Intent intent = new Intent(context, BluetoothMouseSettingsActivity.class)
                .putExtra("guide", guide).putExtra(EXTRA_FROM_POD, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        fromPod = getIntent().getBooleanExtra(EXTRA_FROM_POD, false);
        if (fromPod) {
            externalDisplayMonitor = new ExternalDisplayMonitor(this, connected -> {
                if (connected) closeForExternalDisplay();
            });
            if (externalDisplayMonitor.start()) {
                closeForExternalDisplay();
                return;
            }
        }
        getWindow().setStatusBarColor(PodUi.BG); getWindow().setNavigationBarColor(PodUi.BG);
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(PodUi.pageBackground(this));
        ToolkitScrollView scroll = PodUi.popupScrollView(this);
        scroll.setTag("bluetooth-mouse-settings-scroll");
        LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        int pad = PodUi.dp(this, 20); body.setPadding(pad, 0, pad, pad);
        permissionStatus = PodUi.readingText(this, "", 14, PodUi.TEXT); body.addView(permissionStatus);
        actions = new BluetoothMouseSettingsActions(this, this::showSetupState);
        allow = PodUi.button(this, "Allow nearby devices", true);
        allow.setOnClickListener(v -> actions.allowNearby());
        body.addView(allow, row());
        androidPermission = PodUi.pageButton(this, "Use Android permission prompt", false);
        androidPermission.setOnClickListener(v -> actions.requestNearbyFromAndroid());
        body.addView(androidPermission, row());
        bluetooth = PodUi.pageButton(this, "Turn on Bluetooth", false);
        bluetooth.setOnClickListener(v -> actions.requestBluetoothEnabled());
        Button guide = PodUi.pageButton(this, "Gesture guide", false);
        TextView guideText = PodUi.readingText(this, "", 13, PodUi.SECONDARY);
        guideText.setTag("bluetooth-guide-text");
        guideText.setLineSpacing(0, 1.12f);
        guideText.setText(guideText());
        guideText.setVisibility(getIntent().getBooleanExtra("guide", false) ? android.view.View.VISIBLE : android.view.View.GONE);
        guide.setOnClickListener(v -> guideText.setVisibility(guideText.getVisibility() == android.view.View.VISIBLE
                ? android.view.View.GONE : android.view.View.VISIBLE));
        draft = new InputSettingsDraft(this, BluetoothMouseSettings.STORE);
        panel = new BluetoothMouseSettingsPanel(draft, BluetoothMouseSettings.speed(draft),
                BluetoothMouseSettings.slowPrecision(draft), BluetoothMouseSettings.hold(draft),
                BluetoothMouseSettings.pointerPacing(draft),
                BluetoothMouseSettingsPanel.draftListener(draft, this::refreshReset));
        panel.useFixedReset();
        // The page body already supplies the shared horizontal inset.
        panel.setPadding(0, panel.getPaddingTop(), 0, panel.getPaddingBottom());
        // Connection first: it decides how every device below connects.
        connection = new BluetoothConnectionView(this);
        LinearLayout.LayoutParams connectionParams = new LinearLayout.LayoutParams(-1, -2);
        connectionParams.topMargin = PodUi.dp(this, 12);
        connectionParams.bottomMargin = PodUi.dp(this, 12);
        body.addView(connection, connectionParams);
        body.addView(panel, new LinearLayout.LayoutParams(-1, -2));
        body.addView(bluetooth, row());
        body.addView(guide, row());
        body.addView(guideText, new LinearLayout.LayoutParams(-1, -2));
        // Device groups: shared with Remotes; on the Pod, the device list's group menu shows one.
        groups = new DeviceGroupsCard(this);
        LinearLayout.LayoutParams groupsParams = new LinearLayout.LayoutParams(-1, -2);
        groupsParams.topMargin = PodUi.dp(this, 14);
        body.addView(groups.view, groupsParams);
        boolean guideOnly = getIntent().getBooleanExtra("guide", false);
        if (guideOnly) { body.removeAllViews(); body.addView(guideText, new LinearLayout.LayoutParams(-1, -2)); }
        scroll.addView(body);
        setContentView(root); PodUi.immersive(root);
        AlertDialog.Builder builder = ToolkitDialog.builder(this).setTitle(guideOnly ? "Gesture guide" : SETTINGS_TITLE)
                .setView(scroll).setPositiveButton("Done", (value, which) -> {
                    if (!guideOnly && resumed && !isFinishing() && draft.save())
                        BluetoothMouseController.refreshVisibleSettings();
                    finish();
                });
        if (!guideOnly) builder.setNeutralButton("Reset", null);
        dialog = builder.create();
        dialog.setOnDismissListener(value -> { if (!isFinishing()) finish(); });
        dialog.show();
        dialog.setCanceledOnTouchOutside(true);
        if (!guideOnly) {
            Button reset = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            reset.setContentDescription("Choose Bluetooth settings to reset");
            reset.setOnClickListener(view -> chooseResetSection());
            refreshReset();
        }
    }

    private void refreshReset() {
        if (dialog == null || panel == null) return;
        Button reset = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        if (reset != null) reset.setEnabled(panel.canResetSection(BluetoothMouseSettingsPanel.TRACKPAD)
                || panel.canResetSection(BluetoothMouseSettingsPanel.AIR)
                || panel.canResetSection(BluetoothMouseSettingsPanel.READER));
    }

    private void chooseResetSection() {
        java.util.List<String> labels = new java.util.ArrayList<>();
        java.util.List<Integer> sections = new java.util.ArrayList<>();
        for (int i = 0; i < PodBluetoothSettingsPopup.TAB_SECTIONS.length; i++) {
            int section = PodBluetoothSettingsPopup.TAB_SECTIONS[i];
            if (panel.canResetSection(section)) {
                labels.add(PodBluetoothSettingsPopup.TAB_LABELS[i]);
                sections.add(section);
            }
        }
        if (!sections.isEmpty()) ToolkitDialog.builder(this).setTitle("Reset defaults for")
                .setItems(labels.toArray(new String[0]), (value, index) -> panel.resetSection(sections.get(index)))
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    /** Bluetooth Mouse is now Bluetooth Input. */
    static final String SETTINGS_TITLE = "Bluetooth Input settings";
    private DeviceGroupsCard groups;

    /**
     * Both modes' gestures, each under its name. Requirement lines ("Requires: ...") in amber with the label
     * bold, as on the Pod guide.
     */
    /** Every mode (D-pad, Media, Volume and Reader too). */
    static CharSequence guideText() {
        android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder();
        for (int mode = 0; mode < BluetoothInputMode.COUNT; mode++) {
            if (mode > 0) text.append("\n\n");
            int titleStart = text.length();
            text.append(BluetoothInputMode.guideTitle(mode)).append("\n\n");
            text.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), titleStart,
                    text.length() - 2, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.setSpan(new android.text.style.ForegroundColorSpan(PodUi.TEXT), titleStart, text.length() - 2,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            String gestures = BluetoothInputMode.gestures(mode);
            for (int start = 0; start < gestures.length(); ) {
                int end = gestures.indexOf('\n', start);
                if (end < 0) end = gestures.length();
                PodBluetoothSettingsLayout.appendGuideLine(text, gestures.substring(start, end));
                if (end < gestures.length()) text.append('\n');
                start = end + 1;
            }
        }
        return text;
    }

    private LinearLayout.LayoutParams row() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, PodUi.dp(this, 44));
        params.topMargin = PodUi.dp(this, 8); return params;
    }
    private void showSetupState(BluetoothMouseSettingsActions.State state) {
        if (!resumed || isFinishing() || isDestroyed()) return;
        permissionStatus.setText(state.permissionStatus);
        allow.setVisibility(state.permissionGranted ? android.view.View.GONE : android.view.View.VISIBLE);
        androidPermission.setVisibility(state.permissionGranted ? android.view.View.GONE : android.view.View.VISIBLE);
        allow.setEnabled(!state.grantBusy); androidPermission.setEnabled(!state.grantBusy);
        bluetooth.setVisibility(state.radio == BluetoothMouseSettingsActions.Radio.OFF
                ? android.view.View.VISIBLE : android.view.View.GONE);
    }
    @Override protected void onResume() {
        super.onResume();
        if (fromPod && ExternalDisplayMonitor.isExternalOrMiracastActive(this)) {
            closeForExternalDisplay();
            return;
        }
        resumed = true;
        if (panel != null) panel.refreshModes();
        if (connection != null) connection.refresh();
        if (groups != null) groups.render();
        refreshReset();
        if (actions != null) actions.setActive(true);
        BluetoothMouseController.refreshVisibleSettings();
    }
    private void closeForExternalDisplay() {
        resumed = false;
        if (actions != null) actions.setActive(false);
        finish();
    }
    @Override protected void onPause() { resumed = false; if (actions != null) actions.setActive(false); super.onPause(); }
    @Override protected void onDestroy() {
        if (actions != null) actions.close();
        if (connection != null) connection.close();
        if (externalDisplayMonitor != null) {
            externalDisplayMonitor.stop();
            externalDisplayMonitor = null;
        }
        if (dialog != null) { dialog.setOnDismissListener(null); dialog.dismiss(); dialog = null; }
        super.onDestroy();
    }
    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (actions != null) actions.onRequestPermissionsResult(request, permissions, results);
    }
}
