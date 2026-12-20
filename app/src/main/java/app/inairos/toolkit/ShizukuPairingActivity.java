package app.inairos.toolkit;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Toolkit's own "Pair Shizuku" window. Pairing moved to the main page's Shizuku setup guide; every
 * request to this window (Shizuku controls' Pair Shizuku, Toolkit's pairing notification, Shizuku's result) goes there
 * while the main page shows it (setup mode with Shizuku selected). The window itself only appears when Root is already
 * set up and Shizuku is being paired anyway; it shows the same ShizukuPairingPanel. It isn't exported: a notification's
 * Start Shizuku is handled here, and the public main page only gets a request to show the guide (no action).
 */
public final class ShizukuPairingActivity extends Activity {
    private ShizukuPairingPanel panel;

    /** The main page shows the guide (setup mode with Shizuku selected), so pairing happens there. */
    static boolean guideShown(android.content.Context context) {
        return AppPreferences.getPrivilegeMode(context) == AppPreferences.PrivilegeMode.SHIZUKU
                && PrivilegedSetupGate.setupMode(PrivilegedSetupGate.ready(context), PrivilegedSetupGate.connecting(context));
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (ShizukuSetupCleanup.handle(this, getIntent())) {  // "Shizuku is running: tap to close …"
            finish();
            return;
        }
        if (guideShown(this)) {
            forwardToGuide(getIntent());
            return;
        }
        LinearLayout frame = new LinearLayout(this);
        frame.setOrientation(LinearLayout.VERTICAL);
        frame.setTag("shizuku-pairing-window");
        frame.setPadding(dp(20), dp(6), dp(20), dp(16));  // The 44 dp title row (X) sets the top gap; bottom matches
        frame.setBackground(PodUi.roundRect(PodUi.DIALOG_FILL, PodUi.PAGE_CARD_BORDER, 20, this));
        // The title row ends with a neutral X, as in the Shizuku controls.
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = PodUi.readingText(this, "Pair Shizuku", 19, PodUi.TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setSingleLine(true);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        ImageView close = new ImageView(this);
        close.setTag("shizuku-pairing-close");
        close.setImageResource(R.drawable.ic_close);
        close.setImageTintList(PodUi.iconFeedbackTint(PodUi.SECONDARY));
        close.setScaleType(ImageView.ScaleType.FIT_CENTER);
        close.setPadding(dp(11), dp(11), dp(11), dp(11));
        close.setClickable(true);
        close.setFocusable(true);
        close.setDefaultFocusHighlightEnabled(false);
        close.setContentDescription("Close");
        close.setTooltipText("Close");
        close.setOnClickListener(view -> finish());
        LinearLayout.LayoutParams closeParams = new LinearLayout.LayoutParams(dp(44), dp(44));
        closeParams.setMarginEnd(-dp(10));  // the cross lines up with the panel's text edge
        titleRow.addView(close, closeParams);
        frame.addView(titleRow, new LinearLayout.LayoutParams(-1, -2));
        panel = new ShizukuPairingPanel(this, new ShizukuPairingPanel.Host() {
            @Override public void finished() { finish(); }
            @Override public boolean inWindow() { return true; }
        });
        // The checklist makes the panel taller: it scrolls inside the window when the screen is short.
        ToolkitScrollView scroll = PodUi.popupScrollView(this);
        scroll.setTag("shizuku-pairing-scroll");
        scroll.addView(panel, new android.widget.ScrollView.LayoutParams(-1, -2));
        LinearLayout.LayoutParams panelParams = new LinearLayout.LayoutParams(-1, -2);
        panelParams.topMargin = dp(6);
        frame.addView(scroll, panelParams);
        setContentView(frame);
        sizeWindow();
        if (!panel.handleNotificationAction(getIntent())) panel.focusCode();
        if (android.os.Build.VERSION.SDK_INT >= 33)
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::onBackPressed);
    }

    /** Back puts the number pad away first. */
    @android.annotation.SuppressLint("GestureBackNavigation")  // The registered callback uses this same path
    @Override public void onBackPressed() {
        if (panel == null || !panel.closeKeypad()) super.onBackPressed();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (ShizukuSetupCleanup.handle(this, intent)) {
            finish();
            return;
        }
        if (guideShown(this)) {
            forwardToGuide(intent);
            return;
        }
        if (panel == null) return;
        panel.render();
        if (!panel.handleNotificationAction(intent)) panel.focusCode();
    }

    private static int visibleGeneration = -1;
    static boolean resultVisible(int generation) { return visibleGeneration == generation; }
    @Override protected void onPause() {
        visibleGeneration = -1;
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        if (panel != null) visibleGeneration = ShizukuPairingRelay.waitingGeneration();
        if (panel != null) panel.render();  // The reader or notification access may have changed in Settings
    }

    @Override protected void onDestroy() {
        if (panel != null && isFinishing() && panel.switchResultVisible())
            PrivilegeBridge.get(this).cancelPairSwitch(null);
        if (panel != null && isFinishing() && !panel.pairedOrSent()) ShizukuPairingRelay.windowDismissed();
        super.onDestroy();
    }

    /**
     * A notification's Start Shizuku is handled here (this window isn't exported); the main page then only shows
     * its guide at the pairing step.
     */
    private void forwardToGuide(Intent intent) {
        String action = intent == null ? null : intent.getStringExtra(ShizukuPairingNotice.EXTRA_ACTION);
        if (ShizukuPairingNotice.ACTION_START.equals(action)
                && ShizukuPairingRelay.state() == ShizukuPairingCodes.State.SUCCEEDED) {
            ShizukuPairingRelay.startShizuku(this);
        }
        try {
            startActivity(new Intent(this, MainActivity.class)
                    .putExtra(MainActivity.EXTRA_SHOW_SHIZUKU_GUIDE, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        } catch (RuntimeException blocked) {
            android.util.Log.w("INAIRShizukuPair", "Setup guide could not open: " + blocked.getClass().getSimpleName());
        }
        finish();
    }

    private void sizeWindow() {
        Window window = getWindow();
        if (window == null) return;
        int available = getResources().getDisplayMetrics().widthPixels;
        WindowManager manager = getSystemService(WindowManager.class);
        if (android.os.Build.VERSION.SDK_INT >= 30 && manager != null) {
            available = manager.getCurrentWindowMetrics().getBounds().width();
        }
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setLayout(Math.max(1, Math.min(dp(400), available - dp(32))), -2);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);  // The code field has its own number pad
    }

    private int dp(float value) { return PodUi.dp(this, value); }
}
