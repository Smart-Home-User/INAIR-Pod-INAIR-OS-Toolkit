package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * One place for "this needs Shizuku or Root". Pages and entries that only work through the privileged helper
 * check {@link #ready}, show the "Requires Shizuku or Root" popup or an inline card, and offer Set up Shizuku / Set up
 * Root. Those open the main page's existing Shizuku or Root controls through an in-app request (never an intent
 * extra: the main page is a public launcher and only takes actions from the app's own controls).
 */
final class PrivilegedSetupGate {
    static final String TITLE = "Requires Shizuku or Root";
    static final String SHORT = "Needs Shizuku or Root";
    /** The note sits right under the Shizuku / Root buttons in the centred setup block (no "above"). */
    static final String MAIN_NOTE = "Choose Shizuku or Root to set things up.";
    /** The ⋮ menu's update row says what it does (the page itself stays "App updates"). */
    static final String CHECK_UPDATES = "Check for app updates";
    /** ⋮-menu and card button height (the earlier menu buttons were wrap-content, about 36 dp). */
    static final int MENU_BUTTON_DP = 44;
    static final int NONE = 0, SHIZUKU = 1, ROOT = 2;
    private static int pending = NONE;

    private PrivilegedSetupGate() { }

    /** Shizuku or Root is connected right now. */
    static boolean ready(Context context) {
        PrivilegeBridge bridge = PrivilegeBridge.get(context);
        return bridge.isModeReady(AppPreferences.PrivilegeMode.SHIZUKU) || bridge.isModeReady(AppPreferences.PrivilegeMode.ROOT);
    }

    /** Shizuku or Root is still connecting (keep the normal page meanwhile). */
    static boolean connecting(Context context) {
        PrivilegeBridge bridge = PrivilegeBridge.get(context);
        return bridge.isModeConnecting(AppPreferences.PrivilegeMode.SHIZUKU) || bridge.isModeConnecting(AppPreferences.PrivilegeMode.ROOT);
    }

    /** How long nothing must be ready or connecting before a set-up Pod's main page switches to setup. */
    static final long SETUP_SETTLE_MS = 4000;

    /** Pure: the main page shows only the Shizuku / Root buttons and the note. */
    static boolean setupMode(boolean ready, boolean connecting) { return !ready && !connecting; }

    /** Opens {@code page} when ready; otherwise explains and offers setup. */
    static void open(Activity activity, String feature, Class<?> page) {
        if (ready(activity)) activity.startActivity(new Intent(activity, page));
        else show(activity, feature);
    }

    /** The popup: what needs it, and the two setup buttons. */
    static AlertDialog show(Activity activity, String feature) {
        return ToolkitDialog.builder(activity)
                .setTitle(TITLE)
                .setMessage((feature == null || feature.isEmpty() ? "This page" : feature)
                        + " needs Shizuku or Root to work. Set one up, then come back here.")
                .setPositiveButton("Set up Shizuku", (d, w) -> setUp(activity, SHIZUKU))
                .setNeutralButton("Set up Root", (d, w) -> setUp(activity, ROOT))
                .setNegativeButton("Cancel", null)
                .show();
    }

    /**
     * The main page's ⋮ while nothing is set up: setup first, then what still works without Shizuku or Root
     * (Check for app updates, Backup & restore, Help).
     */
    static AlertDialog showMainMenu(Activity activity) {
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        int pad = PodUi.dp(activity, 20);
        list.setPadding(pad, PodUi.dp(activity, 4), pad, PodUi.dp(activity, 8));
        list.addView(PodUi.readingText(activity, "Most settings need Shizuku or Root. Choose one to set things up.",
                13, PodUi.SECONDARY), params(activity, 0));
        AlertDialog[] dialog = new AlertDialog[1];
        // Set up Shizuku | Set up Root side by side, and every button MENU_BUTTON_DP tall.
        list.addView(setupPair(activity, () -> { dialog[0].dismiss(); setUp(activity, SHIZUKU); },
                () -> { dialog[0].dismiss(); setUp(activity, ROOT); }), params(activity, 12));
        TextView still = PodUi.readingText(activity, "Available now", 12, PodUi.SECONDARY);
        still.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        list.addView(still, params(activity, 16));
        list.addView(button(activity, CHECK_UPDATES, false,
                () -> { dialog[0].dismiss(); activity.startActivity(new Intent(activity, UpdateActivity.class)); }), tall(activity, 6));
        // Backup & restore | Help & downloads side by side, as the setup pair.
        LinearLayout pair = new LinearLayout(activity);
        pair.setOrientation(LinearLayout.HORIZONTAL);
        pair.addView(button(activity, "Backup & restore", false,
                () -> { dialog[0].dismiss(); activity.startActivity(new Intent(activity, BackupRestoreActivity.class)); }),
                new LinearLayout.LayoutParams(0, PodUi.dp(activity, MENU_BUTTON_DP), 1f));
        LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(0, PodUi.dp(activity, MENU_BUTTON_DP), 1f);
        second.setMarginStart(PodUi.dp(activity, 8));
        pair.addView(button(activity, "Help & downloads", false, () -> { dialog[0].dismiss(); openHelp(activity); }), second);
        list.addView(pair, params(activity, 8));
        dialog[0] = ToolkitDialog.builder(activity).setTitle(TITLE).setView(list).setNegativeButton("Close", null).show();
        return dialog[0];
    }

    /** An inline card for a page that needs the helper: the short title, why, and the two setup buttons. */
    static LinearLayout card(Activity activity, String message) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(PodUi.dp(activity, 16), PodUi.dp(activity, 14), PodUi.dp(activity, 16), PodUi.dp(activity, 14));
        card.setBackground(PodUi.pageCard(16, activity));
        TextView title = PodUi.readingText(activity, SHORT, 15, PodUi.WARNING);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setAccessibilityHeading(true);
        card.addView(title, new LinearLayout.LayoutParams(-1, -2));
        card.addView(PodUi.readingText(activity, message, 12, PodUi.SECONDARY), params(activity, 5));
        card.addView(setupPair(activity, () -> setUp(activity, SHIZUKU), () -> setUp(activity, ROOT)), params(activity, 10));
        return card;
    }

    /** Set up Shizuku | Set up Root, equal halves, MENU_BUTTON_DP tall (card and ⋮ menu). */
    private static LinearLayout setupPair(Activity activity, Runnable shizuku, Runnable root) {
        LinearLayout buttons = new LinearLayout(activity);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, PodUi.dp(activity, MENU_BUTTON_DP), 1f);
        buttons.addView(button(activity, "Set up Shizuku", true, shizuku), half);
        LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(0, PodUi.dp(activity, MENU_BUTTON_DP), 1f);
        second.setMarginStart(PodUi.dp(activity, 8));
        buttons.addView(button(activity, "Set up Root", false, root), second);
        return buttons;
    }

    /** Opens the main page and asks it to show its Shizuku or Root controls. */
    static void setUp(Activity activity, int which) {
        pending = which == ROOT ? ROOT : SHIZUKU;
        Intent main = new Intent(activity, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (activity instanceof MainActivity) {
            ((MainActivity) activity).consumeSetupRequest();
            return;
        }
        activity.startActivity(main);
    }

    /** The main page takes a pending Set up request once (SHIZUKU, ROOT or NONE). Main thread. */
    static int takePending() {
        int value = pending;
        pending = NONE;
        return value;
    }

    /** Settings › Resources: guides (incl. How to Root INAIR Pod) and Shizuku / Sui downloads. */
    private static void openHelp(Activity activity) {
        activity.startActivity(new Intent(activity, SettingsHubActivity.class)
                .putExtra(SettingsSearch.EXTRA_HUB_PAGE, "RESOURCES"));
    }

    private static Button button(Activity activity, String text, boolean primary, Runnable action) {
        Button button = PodUi.button(activity, text, primary);
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private static LinearLayout.LayoutParams params(Context context, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = PodUi.dp(context, top);
        return params;
    }

    /** A full-width ⋮-menu button row, MENU_BUTTON_DP tall. */
    private static LinearLayout.LayoutParams tall(Context context, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, PodUi.dp(context, MENU_BUTTON_DP));
        params.topMargin = PodUi.dp(context, top);
        return params;
    }

    /** View helper: dim a control that needs the helper (still tappable so it can explain). */
    static void dim(View view, boolean dimmed) {
        if (view != null) view.setAlpha(dimmed ? 0.45f : 1f);
    }
}
