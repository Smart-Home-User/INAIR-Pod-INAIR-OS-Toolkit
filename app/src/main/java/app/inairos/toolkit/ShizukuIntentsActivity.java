package app.inairos.toolkit;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * "Intents for automation apps ›" (it was "More intents ›") in the Shizuku controls, for any
 * installed build that has intents. The watchdog (its state from Shizuku, Turn on /
 * Turn off) and the broadcasts automation apps can send, each with a copy button for its action name. Start and Stop
 * stay in the Shizuku controls (their lifecycle checks live there). The Auth token is never read, shown or copied.
 */
public final class ShizukuIntentsActivity extends ToolkitActivity {
    static final String TITLE = "Shizuku intents";
    /** A custom or unrecognised build may accept more than the actions Toolkit knows by name. */
    static final String OTHER_INTENTS = "This build may have other intents. Toolkit lists only the ones it knows.";

    /** Thedjchi's build has Start and Stop only, so the subtitle promises a watchdog only when there is one. Pure. */
    static String subtitle(boolean watchdog) {
        return watchdog ? "The watchdog and actions for automation apps" : "Actions for automation apps";
    }
    private static final String TAG = "INAIRShizukuIntents";
    /** Re-asks Shizuku after Turn on / Turn off, once its receiver has run. */
    private static final long RECHECK_MS = 500L;

    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView watchdogAbout, watchdogState, watchdogNote, inairNote, noActions, caution, otherNote;
    private LinearLayout buttons;
    private ColumnGrid actionGrid;
    private String shownActions = "";
    private Button turnOn, turnOff;
    private int state = ShizukuIntents.UNKNOWN;
    private boolean asking;
    private final Runnable recheck = this::askWatchdog;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setStatusBarColor(PodUi.BG);
        getWindow().setNavigationBarColor(PodUi.BG);
        setContentView(build());
        PodUi.immersive(getWindow().getDecorView());
    }

    @Override protected void onResume() {
        super.onResume();
        refreshActions();
        askWatchdog();
    }

    @Override protected void onDestroy() {
        main.removeCallbacks(recheck);
        super.onDestroy();
    }

    private View build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(PodUi.pageBackground(this));
        int inset = PodUi.windowClass(this) == PodUi.WindowClass.PORTRAIT ? 16 : 24;

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(inset), dp(12), dp(inset), dp(10));
        header.setBackgroundColor(PodUi.SURFACE_RAISED);
        Button back = PodUi.backButton(this);
        back.setOnClickListener(v -> onBackPressed());
        header.addView(back, PodUi.backLayout(this));
        TextView title = PodUi.readingText(this, TITLE, 20, PodUi.TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setMinHeight(dp(46));
        title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(PodUi.pageHeader(this, header, back, title,
                subtitle(ShizukuIntents.watchdogAvailable(getPackageManager()))), new LinearLayout.LayoutParams(-1, -2));
        PodUi.addFixedSectionGap(root);

        ToolkitScrollView scroll = new ToolkitScrollView(this);
        scroll.setTag("shizuku-intents-scroll");
        scroll.setAdaptiveRailGutter(true);
        scroll.setPalette(PodUi.BG, PodUi.BORDER, PodUi.BLUE);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setScrollbarFadingEnabled(false);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(inset), dp(10), dp(inset), dp(28));
        // Two stacked cards (a grid would stretch the short watchdog card to the actions card's height); the actions
        // themselves sit in 1, 2 or 3 columns by width (ColumnGrid).
        content.addView(watchdogCard(), new LinearLayout.LayoutParams(-1, -2));
        content.addView(actionsCard(), rowParams(10));
        scroll.addView(content, new android.widget.ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        return root;
    }

    // ---- watchdog -------------------------------------------------------------------------------------------
    private View watchdogCard() {
        LinearLayout card = card("shizuku-intents-watchdog");
        card.addView(heading("Watchdog"));
        watchdogAbout = PodUi.readingText(this, "Restarts Shizuku if it stops unexpectedly. While it's on, stop "
                + "Shizuku with Stop in Manage Shizuku (it sends Shizuku's STOP), not by turning off debugging.",
                12.5f, PodUi.SECONDARY);
        card.addView(watchdogAbout, rowParams(6));
        watchdogState = PodUi.readingText(this, "Asking Shizuku…", 14, PodUi.TEXT);
        watchdogState.setTag("shizuku-intents-watchdog-state");
        watchdogState.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        watchdogState.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        card.addView(watchdogState, rowParams(12));
        buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        turnOn = PodUi.pageButton(this, "Turn on", false);
        turnOn.setTag("shizuku-intents-watchdog-on");
        turnOn.setOnClickListener(v -> setWatchdog(true));
        turnOff = PodUi.pageButton(this, "Turn off", false);
        turnOff.setTag("shizuku-intents-watchdog-off");
        turnOff.setOnClickListener(v -> setWatchdog(false));
        buttons.addView(turnOn, new LinearLayout.LayoutParams(0, dp(44), 1f));
        LinearLayout.LayoutParams offParams = new LinearLayout.LayoutParams(0, dp(44), 1f);
        offParams.setMarginStart(dp(8));
        buttons.addView(turnOff, offParams);
        card.addView(buttons, rowParams(10));
        watchdogNote = PodUi.readingText(this, "", 12.5f, PodUi.SECONDARY);
        watchdogNote.setVisibility(View.GONE);
        card.addView(watchdogNote, rowParams(8));
        // INAIR OS force-stops Shizuku's app when its window closes, and the watchdog runs in
        // that app (its server keeps running).
        inairNote = PodUi.readingText(this, "On INAIR OS, closing Shizuku's window stops Shizuku's app, and the watchdog "
                + "runs in that app, so it may not restart Shizuku after that. The server itself keeps running.",
                12.5f, PodUi.WARNING);
        inairNote.setTag("shizuku-intents-inair-note");
        card.addView(inairNote, rowParams(10));
        render();
        return card;
    }

    private void askWatchdog() {
        main.removeCallbacks(recheck);
        if (asking) return;
        if (!ShizukuIntents.watchdogAvailable(getPackageManager())) {
            state = ShizukuIntents.UNKNOWN;
            render();
            return;
        }
        asking = true;
        // Through Toolkit's helper when it's connected (INAIR OS doesn't let Toolkit's own broadcast start a
        // stopped Shizuku app); otherwise Toolkit's broadcast.
        PrivilegeBridge.get(this).shizukuWatchdog(ShizukuWatchdogCommand.STATUS, viaHelper -> {
            android.util.Log.i(TAG, "Watchdog state asked: helper answer=" + viaHelper
                    + (viaHelper == ShizukuWatchdogCommand.UNAVAILABLE ? " (no helper: Toolkit's broadcast)" : ""));
            if (viaHelper != ShizukuWatchdogCommand.UNAVAILABLE) {
                answered(fromHelper(viaHelper));
                return;
            }
            ShizukuIntents.requestWatchdogState(this, this::answered);
        });
    }

    private void answered(int answer) {
        asking = false;
        if (isFinishing() || isDestroyed()) return;
        state = answer;
        render();
    }

    /** The helper's answer (ShizukuWatchdogCommand) as the page's ON / OFF / UNKNOWN. */
    static int fromHelper(int result) {
        return result == ShizukuWatchdogCommand.ON ? ShizukuIntents.ON
                : result == ShizukuWatchdogCommand.OFF ? ShizukuIntents.OFF : ShizukuIntents.UNKNOWN;
    }

    private void setWatchdog(boolean on) {
        main.removeCallbacks(recheck);
        PrivilegeBridge.get(this).shizukuWatchdog(on ? ShizukuWatchdogCommand.TURN_ON : ShizukuWatchdogCommand.TURN_OFF,
                viaHelper -> {
                    android.util.Log.i(TAG, "Watchdog " + (on ? "on" : "off") + " sent: helper answer=" + viaHelper
                            + (viaHelper == ShizukuWatchdogCommand.UNAVAILABLE ? " (no helper: Toolkit's broadcast)" : ""));
                    if (isFinishing() || isDestroyed()) return;
                    if (viaHelper != ShizukuWatchdogCommand.UNAVAILABLE) {  // the helper asked Shizuku again afterwards
                        state = fromHelper(viaHelper);
                        render();
                        return;
                    }
                    if (!ShizukuIntents.setWatchdog(this, on)) {
                        Toast.makeText(this, "Couldn't reach Shizuku", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    main.postDelayed(recheck, RECHECK_MS);
                });
    }

    private void render() {
        if (watchdogState == null) return;
        boolean available = ShizukuIntents.watchdogAvailable(getPackageManager());
        String text;
        int color = PodUi.TEXT;
        if (!available) {
            text = "Not available";
            color = PodUi.SECONDARY;
        } else if (state == ShizukuIntents.ON) {
            text = "Watchdog is on";
            color = PodUi.SUCCESS;
        } else if (state == ShizukuIntents.OFF) {
            text = "Watchdog is off";
        } else {
            text = asking ? "Asking Shizuku…" : "Shizuku didn't answer";
            color = asking ? PodUi.SECONDARY : PodUi.WARNING;
        }
        watchdogState.setText(text);
        watchdogState.setTextColor(color);
        turnOn.setEnabled(available && state != ShizukuIntents.ON);
        turnOff.setEnabled(available && state != ShizukuIntents.OFF);
        // Without the watchdog intents only the title and a note stay (no dead buttons).
        int controls = available ? View.VISIBLE : View.GONE;
        watchdogAbout.setVisibility(controls);
        watchdogState.setVisibility(controls);
        buttons.setVisibility(controls);
        inairNote.setVisibility(controls);
        String note = !available
                ? "The installed Shizuku has no watchdog intents. Shizuku-Next has them (Manage Shizuku → the build list)."
                : "";
        watchdogNote.setText(note);
        watchdogNote.setVisibility(note.isEmpty() ? View.GONE : View.VISIBLE);
    }

    // ---- actions for automation apps ------------------------------------------------------------------------
    private View actionsCard() {
        LinearLayout card = card("shizuku-intents-actions");
        card.addView(heading("For automation apps"));
        card.addView(PodUi.readingText(this, "Send these as broadcasts to the package " + ShizukuIntents.PACKAGE
                + ". The copy button copies the action's name; Toolkit never copies the Auth token.",
                12.5f, PodUi.SECONDARY), rowParams(6));
        actionGrid = new ColumnGrid(this);
        actionGrid.setTag("shizuku-intents-action-grid");
        card.addView(actionGrid, rowParams(10));
        noActions = PodUi.readingText(this, "The installed Shizuku has no intents for automation apps.", 12.5f,
                PodUi.SECONDARY);
        card.addView(noActions, rowParams(10));
        caution = PodUi.readingText(this, "The watchdog actions need no token, so any app on this Pod can "
                + "send them.", 12.5f, PodUi.WARNING);
        card.addView(caution, rowParams(12));
        otherNote = PodUi.readingText(this, OTHER_INTENTS, 12.5f, PodUi.SECONDARY);
        otherNote.setTag("shizuku-intents-other-note");
        otherNote.setVisibility(View.GONE);
        card.addView(otherNote, rowParams(10));
        refreshActions();
        card.addView(link("About Shizuku's intents", ShizukuBuildCatalog.FEATURES_URL + "#intents"),
                new LinearLayout.LayoutParams(-2, dp(40)));
        return card;
    }

    /** Lists the actions the installed Shizuku has (a later version of any build may add some); on create and resume. */
    private void refreshActions() {
        if (actionGrid == null) return;
        ShizukuStartSupport support = ShizukuStartSupport.of(this);  // A custom or unrecognised build
        otherNote.setVisibility(support.custom() || support.kind == ShizukuStartSupport.Kind.UNTRUSTED
                ? View.VISIBLE : View.GONE);
        java.util.List<ShizukuIntents.Action> found = ShizukuIntents.available(getPackageManager());
        String shown = found.toString();
        if (shown.equals(shownActions)) return;
        shownActions = shown;
        actionGrid.removeAllViews();
        boolean watchdog = false;
        for (ShizukuIntents.Action action : found) {
            actionGrid.addView(actionRow(action));
            if (action.action().startsWith(ShizukuIntents.PACKAGE + ".WATCHDOG_")) watchdog = true;
        }
        actionGrid.setVisibility(found.isEmpty() ? View.GONE : View.VISIBLE);
        noActions.setVisibility(found.isEmpty() ? View.VISIBLE : View.GONE);
        caution.setVisibility(watchdog ? View.VISIBLE : View.GONE);
    }

    private View actionRow(ShizukuIntents.Action action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setTag("shizuku-intents-action");
        row.setPadding(dp(12), dp(8), dp(4), dp(8));
        row.setBackground(GlassSurface.panel(this, 12));  // See-through
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView name = PodUi.readingText(this, action.shortName(), 13.5f, PodUi.TEXT);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        words.addView(name, new LinearLayout.LayoutParams(-1, -2));
        words.addView(PodUi.readingText(this, action.detail(), 12, PodUi.SECONDARY), rowParams(2));
        row.addView(words, new LinearLayout.LayoutParams(0, -2, 1f));
        ImageView copy = new ImageView(this);
        copy.setTag("shizuku-intents-copy-" + action.shortName());
        copy.setImageResource(R.drawable.ic_copy);
        copy.setImageTintList(PodUi.iconFeedbackTint(PodUi.CYAN));
        copy.setScaleType(ImageView.ScaleType.FIT_CENTER);
        // The soft highlight (set before the padding: an inset background sets the padding to its insets).
        copy.setBackground(PodUi.softHover(this, 10, 3, 3));
        copy.setPadding(dp(11), dp(11), dp(11), dp(11));
        copy.setClickable(true);
        copy.setFocusable(true);
        copy.setDefaultFocusHighlightEnabled(false);
        String label = "Copy " + action.shortName();
        copy.setContentDescription(label);
        copy.setTooltipText(label);
        copy.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            copy(action.action(), action.shortName());
        });
        LinearLayout.LayoutParams copyParams = new LinearLayout.LayoutParams(dp(44), dp(44));
        copyParams.setMarginStart(dp(6));
        row.addView(copy, copyParams);
        return row;
    }

    /** Copies only the action's name (Toolkit's own text): nothing is read from the clipboard. */
    private void copy(String action, String shortName) {
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        if (clipboard == null) return;
        clipboard.setPrimaryClip(ClipData.newPlainText("Shizuku action", action));
        Toast.makeText(this, "Copied " + shortName, Toast.LENGTH_SHORT).show();
    }

    // ---- small parts ------------------------------------------------------------------------------------------
    private LinearLayout card(String tag) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setTag(tag);
        card.setPadding(dp(16), dp(14), dp(16), dp(12));
        card.setBackground(PodUi.pageCard(16, this));
        return card;
    }

    private TextView heading(String text) {
        TextView view = PodUi.readingText(this, text, 15, PodUi.TEXT);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setAccessibilityHeading(true);
        return view;
    }

    private TextView link(String text, String url) {
        TextView view = PodUi.readingText(this, text, 13, PodUi.CYAN);
        view.setTextColor(PodUi.iconFeedbackTint(PodUi.CYAN));
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        view.setClickable(true);
        view.setFocusable(true);
        PodUi.linkHover(view);  // Hover
        view.setDefaultFocusHighlightEnabled(false);
        android.graphics.drawable.Drawable chevron = getDrawable(R.drawable.ic_link_chevron);
        if (chevron != null) {
            chevron = chevron.mutate();
            chevron.setBounds(0, 0, dp(8), dp(12));
            chevron.setTintList(view.getTextColors());
            view.setCompoundDrawablesRelative(null, null, chevron, null);
            view.setCompoundDrawablePadding(Math.round(view.getPaint().measureText("  ")));
        }
        view.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (RuntimeException noBrowser) {
                Toast.makeText(this, "No app can open web pages", Toast.LENGTH_SHORT).show();
            }
        });
        return view;
    }

    private LinearLayout.LayoutParams rowParams(int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        return params;
    }

    private int dp(float value) { return PodUi.dp(this, value); }
}
