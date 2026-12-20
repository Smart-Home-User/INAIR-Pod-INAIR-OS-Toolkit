package app.inairos.toolkit;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The main page's Shizuku setup guide, in the setup area under "Choose Shizuku or Root…" while Shizuku is
 * selected (the button tapped last) and neither Shizuku nor Root is ready. One step at a time, like a slideshow: a row
 * of three step circles (the Draw recorder's look, StepCircles: Install · Pair · Start) and the selected step's card
 * below. It moves on by itself when a step is done; tapping a circle, Back or Next shows another step. Step 1 has the
 * Shizuku build list, step 2 the shared pairing panel (code field, status, shortcuts, "Needed for pairing" checklist),
 * step 3 Start Shizuku. After Shizuku has run here once (so it is paired), a stop later shows a short "Start Shizuku"
 * card instead, with "Pair again" if pairing was lost. It replaces the Pair Shizuku window on the main page; nothing
 * here starts anything by itself.
 */
@android.annotation.SuppressLint("ViewConstructor")  // made in code with its host, never from XML
final class ShizukuSetupGuide extends LinearLayout {
    interface Host {
        /** Opens the Shizuku controls (the build list installs Shizuku; Start Shizuku with a saved key). */
        void openShizukuControls();
        boolean shizukuInstalled();
        boolean shizukuRunning();
        /** The Shizuku build list, as in the Shizuku controls (null: a "Choose a build" button instead). */
        ShizukuBuildChooser newBuildChooser();
        /** Opens a web page (the TCP mode section of the Shizuku features page). */
        void openPage(String url);
        /** What Toolkit can do with the installed Shizuku (ShizukuStartSupport.of); null when the host doesn't say. */
        default ShizukuStartSupport startSupport() { return null; }
        /** The Pod has an su Toolkit can run (PrivilegeBridge.suPresent): the Start step offers root first. */
        default boolean podRooted() { return false; }
        /** Toolkit got Sui's Shizuku interface at start (ShizukuSource): one Allow step instead of the three. */
        default boolean suiFound() { return false; }
        /** Starts Shizuku with root (ShizukuRootStart); {@code reply} gets null or a message, on the main thread. */
        default void startWithRoot(java.util.function.Consumer<String> reply) { reply.accept(ShizukuRootStart.NOT_ROOTED); }
        /** Asks Sui for Toolkit's access (its prompt opens on the external display). */
        default void allowSui() {}
        /** Uses the Shizuku app instead of Sui, from the next time Toolkit starts. */
        default void useShizukuApp() {}
    }

    static final String TAG = "main-shizuku-guide";
    static final String[] LABELS = {"Install", "Pair", "Start"};
    static final String[] TITLES = {"Install Shizuku", "Pair with wireless debugging", "Start Shizuku"};
    private static final String GUIDE_TITLE = "Set up Shizuku";
    /** The third step's last sentence, by what Toolkit can do with the installed build. */
    // True with or without a saved key, whether it comes from the main page's card or from Shizuku controls.
    static final String START_THEN_KEY = "Once Shizuku’s auth key is saved in Toolkit, Toolkit can start Shizuku "
            + "for you.";
    static final String START_NO_KEY = "Toolkit can’t start or stop this Shizuku build. It connects while Shizuku runs.";
    static final String START_GENERAL = "Set up optional Start and Stop automation in Manage Shizuku.";
    private static String startWhy() {
        return "After pairing, tap Start in " + ShizukuApp.name() + " and return to INAIR OS Toolkit. Approve Shizuku’s "
                + "authorization request when it appears. If you still need to grant access, tap Authorize Toolkit. ";
    }
    /** The button for a build that confirms pairing on its own screen. */
    static String pairedLabel() { return "I’ve paired in " + ShizukuApp.name(); }
    private static final String STORE = "shizuku_setup";
    private static final String RAN_INSTALL_TIME = "ran_install_time";

    private final Activity activity;
    private final Host host;
    private final TextView title, againNote, stepCount, nextHint;
    /** On the short card, Shizuku's own Start on boot is off (ShizukuBootStart). */
    private final Callout bootHint;
    private final TextView bootHintText;
    private final ShizukuBootWatch bootWatch = new ShizukuBootWatch(this, this::render);
    /** The same on step 3 (Start), or a line saying it's on. */
    private final Callout stepBootHint;
    private final TextView stepBootHintText, stepBootOn;
    /** The Pair step's callout while an ADB TCP port is open (AdbTcpPort), with its link to the TCP mode section. */
    private final Callout tcpMode;
    private final TcpModeNotes tcpNotes;
    private final Runnable tcpCheck = this::updateTcpNotice;
    private static final long TCP_CHECK_MS = 2000L;
    private final Button againStart, pairAgain, chooseBuild, startButton, back, next, confirmedPairing;
    private final LinearLayout againRow;
    private final StepperRow stepsRow;
    private final LinearLayout nav;
    private final View stepsRule, navRule;
    /** The stepper's widest (a centred row, not spread across a widescreen card). */
    static final int STEPPER_MAX_DP = 520;
    /** Room around a step's circle and label inside its hover box. */
    static final int STEP_BOX_PAD_DP = 12;
    private final StepItem[] items = new StepItem[3];
    private final Page[] pages = new Page[3];
    private final TextView startWhy;
    final ShizukuPairingPanel panel;
    private ShizukuBuildChooser chooser;
    /**
     * The step shown (-1: follow the current step); a tap keeps it until the current step changes. Kept for the
     * process (static), so it survives the main page's rebuild after a Settings shortcut and a recreation.
     */
    private static int selected = -1, lastCurrent = -1;
    // Local to the Root switch popup's recovery visit. Never changes the saved startup method.
    private boolean pairingFromRoot;

    void setPairingFromRoot(boolean open) {
        if (pairingFromRoot == open) return;
        pairingFromRoot = open;
        selected = -1;
        if (open) {
            confirmedInstallTime = 0;
            panel.resetPairingResult();
        }
    }
    private static long confirmedInstallTime;
    private long shownInstallTime;
    /** When "Pair again" (tapped on the short Start Shizuku card) ends, wall clock; saved (ShizukuSetupSteps). */
    private static final String PAIR_AGAIN_UNTIL = "pair_again_until";
    private final Runnable rerender = this::render;
    /** The Start step's two cards on a rooted Pod (root first), and the way back to them from wireless debugging. */
    private final SplitColumns rootChoices;
    private final TextView rootBoot, wirelessBoot;
    private int rootAttempt;
    private final Runnable clearRootStatus = this::resetRootStatus;
    private final TextView rootStatus, rootInstead, rootInsteadPair;
    private final Button rootStart, wirelessStart;
    /** Sui found: one "Allow Toolkit" card instead of the steps. */
    private final LinearLayout suiCard;
    private final TextView suiStatus, suiAppLink;
    private final Button suiAllow;
    /** Wireless debugging was chosen over root on this Pod (device-only, in STORE). */
    private static final String WIRELESS_CHOSEN = "wireless_chosen";
    static final String ROOT_TITLE = "Start with root", ROOT_TAG = "Root access",
            ROOT_BODY = "Allow Toolkit if your root manager asks on the external display. Shizuku also needs root approval.",
            ROOT_POINTS = "No pairing code or Wi-Fi needed.",
            WIRELESS_TITLE = "Wireless debugging", WIRELESS_TAG = "No root",
            WIRELESS_BODY = "Connect to Wi-Fi. Pair with the code from Wireless debugging, then start Shizuku.",
            WIRELESS_POINTS = "Uses Android shell access.",
            SUI_BODY = "Sui is a Magisk module that gives Toolkit the same access as Shizuku running as root. "
                    + "You don’t need to install, pair or start anything.",
            SUI_FOUND = "Sui found", SUI_ALLOW_NOTE = "Allow Toolkit if Sui asks on the external display.",
            SUI_ALLOWING = "Answer Sui’s prompt on the external display.",
            SUI_APP_PENDING = "Close Toolkit and open it again to use the Shizuku app.";

    ShizukuSetupGuide(Activity activity, Host host) {
        super(activity);
        this.activity = activity;
        this.host = host;
        setOrientation(VERTICAL);
        setTag(TAG);
        setPadding(dp(18), dp(10), dp(18), dp(10));
        setBackground(PodUi.pageCard(18, activity));
        // The title with "Step 2 of 3" at its right.
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        title = PodUi.readingText(activity, "Set up Shizuku", 17, PodUi.TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setAccessibilityHeading(true);
        header.addView(title, new LayoutParams(0, -2, 1f));
        stepCount = PodUi.text(activity, "", 12.5f, PodUi.SECONDARY);
        stepCount.setTag("main-shizuku-guide-step-count");
        header.addView(stepCount, new LayoutParams(-2, -2));
        addView(header, new LayoutParams(-1, -2));

        // Sui found: no install, pair or start; Toolkit only needs Sui's permission.
        suiCard = new LinearLayout(activity);
        suiCard.setOrientation(VERTICAL);
        suiCard.setTag("main-shizuku-guide-sui");
        suiCard.addView(PodUi.readingText(activity, SUI_BODY, 13, PodUi.SECONDARY), params(-2, 0));
        LinearLayout allowCard = optionCard("Allow Toolkit", null, SUI_ALLOW_NOTE, null);
        suiStatus = PodUi.readingText(activity, "", 12.5f, PodUi.WARNING);  // before the clicks that set it
        suiStatus.setTag("main-shizuku-guide-sui-status");
        suiStatus.setVisibility(View.GONE);
        suiAllow = filled("Allow Toolkit", "main-shizuku-guide-sui-allow");
        suiAllow.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            host.allowSui();
            suiStatus.setText(SUI_ALLOWING);
            suiStatus.setVisibility(View.VISIBLE);
        });
        allowCard.addView(suiAllow, params(44, 10));
        suiCard.addView(allowCard, params(-2, 12));
        suiCard.addView(suiStatus, params(-2, 8));
        suiAppLink = PodUi.readingText(activity, "Also have the Shizuku app? Use the Shizuku app instead", 13, PodUi.CYAN);
        suiAppLink.setTag("main-shizuku-guide-sui-app");
        styleLink(suiAppLink);
        suiAppLink.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            host.useShizukuApp();
            suiStatus.setText(SUI_APP_PENDING);
            suiStatus.setVisibility(View.VISIBLE);
        });
        suiCard.addView(suiAppLink, params(-2, 8));
        suiCard.setVisibility(View.GONE);
        addView(suiCard, params(-2, 12));

        // The short card (paired before, Shizuku stopped).
        // Shorter, and reading text balances its lines. "Likely"
        //: Toolkit only knows Shizuku ran with this install; Android's paired-device list needs Shizuku or Root
        // to read, and the pairing can be forgotten in Wireless debugging.
        againNote = PodUi.readingText(activity, againText(), 13, PodUi.SECONDARY);
        againNote.setTag("main-shizuku-guide-again");
        addView(againNote, params(-2, 8));
        // Why Shizuku is stopped after a restart: its own Start on boot is off.
        bootHint = new Callout(activity, PodUi.WARNING, ShizukuSetupSteps.BOOT_HINT_TITLE, "main-shizuku-guide-boot-hint");
        bootHintText = bootHint.addText("", PodUi.TEXT);
        bootHint.setVisibility(View.GONE);
        addView(bootHint, params(-2, 10));
        // Pair again and Start Shizuku side by side, equal width: Pair again an outlined cyan button on the
        // left (it was a link under Start), Start Shizuku the filled violet main action on the right.
        againRow = new LinearLayout(activity);
        againRow.setOrientation(HORIZONTAL);
        againRow.setTag("main-shizuku-guide-again-row");
        pairAgain = outlined("Pair again", "main-shizuku-guide-pair-again");
        pairAgain.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            confirmedInstallTime = 0;
            setPairAgain(activity, true);
            showPairing();
        });
        againStart = filled("Start Shizuku", "main-shizuku-guide-again-start");
        againStart.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            host.openShizukuControls();
        });
        againRow.addView(pairAgain, new LayoutParams(0, dp(44), 1f));
        LayoutParams startParams = new LayoutParams(0, dp(44), 1f);
        startParams.setMarginStart(dp(12));
        againRow.addView(againStart, startParams);
        addView(againRow, params(44, 12));

        // The step circles, Draw-recorder style: circle over a short label; a tap shows that step. Joined by
        // a line that is green up to the last finished step, in a centred row of at most STEPPER_MAX_DP.
        stepsRow = new StepperRow();
        stepsRow.setTag("main-shizuku-guide-steps");
        for (int i = 0; i < items.length; i++) {
            items[i] = new StepItem(i);
            stepsRow.addView(items[i], new LayoutParams(0, dp(64), 1f));
        }
        LayoutParams stepperParams = new LayoutParams(-2, -2);
        stepperParams.gravity = Gravity.CENTER_HORIZONTAL;
        stepperParams.topMargin = dp(6);
        addView(stepsRow, stepperParams);
        View rule = new View(activity);  // a hairline between the stepper and the step's content
        rule.setBackgroundColor(Callout.withAlpha(PodUi.TEXT, 22));
        rule.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        stepsRule = rule;
        addView(rule, params(1, 4));

        for (int i = 0; i < pages.length; i++) {
            pages[i] = new Page(i);
            addView(pages[i], params(-2, 8));
        }
        // Step 1: the build list (added the first time this step is shown; it checks GitHub then).
        chooseBuild = filled("Choose a build", "main-shizuku-guide-choose");
        chooseBuild.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            host.openShizukuControls();
        });
        pages[0].content.addView(chooseBuild, params(44, 10));
        // Step 2. The multi-window explanation moved into the panel's closed "How
        // entering the code works" section (Toolkit switches single- and multi-window mode only with Shizuku or Root).
        // Shizuku's TCP mode leaves an ADB port open (chosen in the Shizuku app) until the Pod restarts. The notice says
        // what that means and how to close it; the Wireless debugging pairing steps stay available below it.
        tcpMode = new Callout(activity, PodUi.WARNING, "", "main-shizuku-guide-tcp");
        tcpNotes = new TcpModeNotes(activity, "main-shizuku-guide-tcp-notes");
        tcpNotes.link.setTag("main-shizuku-guide-tcp-link");
        tcpNotes.onLink(() -> host.openPage(ShizukuBuildCatalog.TCP_MODE_URL));
        tcpMode.fold(TcpModeNotes.HOW, tcpNotes);
        tcpMode.setVisibility(View.GONE);
        pages[1].content.addView(tcpMode, params(-2, 0));
        panel = new ShizukuPairingPanel(activity, new ShizukuPairingPanel.Host() {
            @Override public void finished() { render(); }
            @Override public boolean inWindow() { return false; }
            @Override public boolean pairAndSwitch() { return pairingFromRoot; }
        });
        pages[1].content.addView(panel, params(-2, 12));
        confirmedPairing = outlined(pairedLabel(), "main-shizuku-guide-confirm-pairing");
        confirmedPairing.setOnClickListener(view -> {
            if (!host.shizukuInstalled()) return;
            confirmedInstallTime = shizukuInstallTime(activity);
            render();
        });
        pages[1].content.addView(confirmedPairing, params(44, 10));
        // Step 3.
        // Its last sentence follows what Toolkit can do with the installed build (set in render()).
        startWhy = PodUi.readingText(activity, startWhy() + START_GENERAL, 13, PodUi.SECONDARY);
        startWhy.setTag("main-shizuku-guide-start-why");
        pages[2].content.addView(startWhy, params(-2, 0));
        startButton = filled("Start Shizuku", "main-shizuku-guide-start-button");
        startButton.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            // The paired notification's own Start action when there is one; otherwise the Shizuku controls (Start with a
            // saved key, or Open Shizuku).
            if (!(ShizukuPairingRelay.state() == ShizukuPairingCodes.State.SUCCEEDED
                    && ShizukuPairingRelay.canStart() && ShizukuPairingRelay.startShizuku(activity))) {
                host.openShizukuControls();
            }
        });
        pages[2].content.addView(startButton, params(44, 10));
        // On a rooted Pod: two cards, root first; wireless debugging adds the Pair step.
        rootChoices = new SplitColumns(activity, true);
        rootChoices.setTag("main-shizuku-guide-root-choices");
        LinearLayout rootCard = optionCard(ROOT_TITLE, ROOT_TAG, ROOT_BODY, ROOT_POINTS);
        rootBoot = bootLine(rootCard, "main-shizuku-guide-root-boot");
        rootStart = filled(ROOT_TITLE, "main-shizuku-guide-root-start");
        rootStatus = PodUi.readingText(activity, "", 12.5f, PodUi.SECONDARY);
        rootStart.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            resetRootStatus();
            int attempt = rootAttempt;
            rootStart.setEnabled(false);
            rootStatus.setText(ShizukuRootStart.STARTING);
            rootStatus.setTextColor(PodUi.SECONDARY);
            rootStatus.setVisibility(View.VISIBLE);
            host.startWithRoot(result -> {
                if (attempt != rootAttempt || activity.isDestroyed()) return;
                rootStart.setEnabled(true);
                rootStatus.setText(result == null ? ShizukuRootStart.STARTED : result);
                rootStatus.setTextColor(result == null ? PodUi.SUCCESS : PodUi.WARNING);
                rootStatus.postDelayed(clearRootStatus, ShizukuRunNotice.RESULT_MS);
                render();
            });
        });
        rootStatus.setTag("main-shizuku-guide-root-status");
        rootStatus.setVisibility(View.GONE);
        rootCard.addView(rootStatus, params(-2, 8));
        rootCard.addView(rootStart, params(48, 12));
        rootChoices.left.addView(rootCard, params(-1, 0));
        LinearLayout wirelessCard = optionCard(WIRELESS_TITLE, WIRELESS_TAG, WIRELESS_BODY, WIRELESS_POINTS);
        wirelessBoot = bootLine(wirelessCard, "main-shizuku-guide-wireless-boot");
        wirelessStart = outlined("Pair and start", "main-shizuku-guide-wireless-start");
        wirelessStart.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            setWirelessChosen(activity, true);
            showPairing();
        });
        wirelessCard.addView(wirelessStart, params(48, 12));
        rootChoices.right.addView(wirelessCard, params(-1, 0));
        rootChoices.setVisibility(View.GONE);
        pages[2].content.addView(rootChoices, 0, params(-2, 0));
        rootInstead = rootInsteadLink("main-shizuku-guide-root-instead");
        pages[2].content.addView(rootInstead, params(-2, 8));
        // The same on the Pair step, so a pairing that fails still has a way back to root.
        rootInsteadPair = rootInsteadLink("main-shizuku-guide-root-instead-pair");
        pages[1].content.addView(rootInsteadPair, params(-2, 8));
        // Shizuku's own Start on boot belongs to setting it up: off shows how to turn it on, on says so.
        stepBootHint = new Callout(activity, PodUi.WARNING, ShizukuSetupSteps.BOOT_HINT_TITLE, "main-shizuku-guide-step-boot");
        stepBootHintText = stepBootHint.addText("", PodUi.TEXT);
        stepBootHint.setVisibility(View.GONE);
        pages[2].content.addView(stepBootHint, params(-2, 12));
        stepBootOn = PodUi.readingText(activity, ShizukuSetupSteps.BOOT_ON_LINE, 13, PodUi.SUCCESS);
        stepBootOn.setTag("main-shizuku-guide-step-boot-on");
        stepBootOn.setVisibility(View.GONE);
        pages[2].content.addView(stepBootOn, params(-2, 12));

        // Back / Next under the step, after a hairline. Next is an outlined button, Back a text link.
        View navRule = new View(activity);
        navRule.setBackgroundColor(Callout.withAlpha(PodUi.TEXT, 22));
        navRule.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        this.navRule = navRule;
        addView(navRule, params(1, 8));
        nav = new LinearLayout(activity);
        nav.setOrientation(HORIZONTAL);
        nav.setGravity(Gravity.CENTER_VERTICAL);
        back = link("‹ Previous step", "main-shizuku-guide-back");
        back.setTextColor(PodUi.iconFeedbackTint(PodUi.CYAN));
        back.setContentDescription("Previous step");
        back.setOnClickListener(view -> select(ShizukuSetupSteps.neighbour(shownStep(), -1, rootPath())));
        next = PodUi.button(activity, "Next ›", false);
        next.setTag("main-shizuku-guide-next");
        next.setTextColor(PodUi.CYAN);
        next.setMinWidth(0);
        next.setMinimumWidth(0);
        next.setPadding(dp(20), 0, dp(20), 0);
        next.setBackground(PodUi.interactiveRect(PodUi.CONTROL_FILL, ShizukuControlsView.BUTTON_BORDER, 13, activity));
        next.setContentDescription("Next step");
        next.setOnClickListener(view -> select(ShizukuSetupSteps.neighbour(shownStep(), 1, rootPath())));
        nav.addView(back, new LayoutParams(-2, dp(40)));
        PodUi.linkHover(back);  // Hover
        nav.addView(new View(activity), new LayoutParams(0, 1, 1f));
        nav.addView(next, new LayoutParams(-2, dp(40)));
        addView(nav, params(-2, 6));
        nextHint = PodUi.readingText(activity, "", 12, PodUi.SECONDARY);
        nextHint.setGravity(Gravity.END);
        addView(nextHint, params(-2, 4));
        render();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        ShizukuPairingRelay.addListener(rerender);  // the steps follow Shizuku's pairing request too
        render();
    }

    @Override protected void onDetachedFromWindow() {
        ShizukuPairingRelay.removeListener(rerender);
        removeCallbacks(tcpCheck);
        if (chooser != null) chooser.dispose();
        super.onDetachedFromWindow();
    }


    /**
     * Shizuku has run on this Pod (so it is paired). Only while it is the same install of Shizuku; a reinstall
     * deletes the pairing kept in Shizuku's app data (ShizukuSetupSteps.stillPaired). Device-only: not in backups.
     */
    static boolean ranBefore(Context context) {
        android.content.SharedPreferences store = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        return ShizukuSetupSteps.stillPaired(store.getBoolean("ran", false), store.getLong(RAN_INSTALL_TIME, 0L),
                shizukuInstallTime(context));
    }

    /** "Pair again" is on (tapped less than ShizukuSetupSteps.PAIR_AGAIN_MS ago, Shizuku not running since). */
    static boolean pairAgainOpen(Context context) {
        return ShizukuSetupSteps.pairAgainActive(context.getSharedPreferences(STORE, Context.MODE_PRIVATE)
                .getLong(PAIR_AGAIN_UNTIL, 0L), System.currentTimeMillis());
    }

    /** Turns "Pair again" on (for PAIR_AGAIN_MS) or off (Shizuku runs). Device-only: not in backups. */
    static void setPairAgain(Context context, boolean on) {
        android.content.SharedPreferences store = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        if (on) store.edit().putLong(PAIR_AGAIN_UNTIL, System.currentTimeMillis() + ShizukuSetupSteps.PAIR_AGAIN_MS).apply();
        else if (store.contains(PAIR_AGAIN_UNTIL)) store.edit().remove(PAIR_AGAIN_UNTIL).apply();
    }

    static void markRan(Context context) {
        long installTime = shizukuInstallTime(context);
        android.content.SharedPreferences store = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        if (!store.getBoolean("ran", false) || store.getLong(RAN_INSTALL_TIME, 0L) != installTime) {
            store.edit().putBoolean("ran", true).putLong(RAN_INSTALL_TIME, installTime).apply();
        }
    }

    /** Shizuku's first-install time (kept by updates, new after a reinstall); 0 when it can't be read. */
    static long shizukuInstallTime(Context context) {
        try {
            return context.getPackageManager().getPackageInfo(ShizukuBuildCatalog.PACKAGE, 0).firstInstallTime;
        } catch (android.content.pm.PackageManager.NameNotFoundException | RuntimeException e) {
            return 0L;
        }
    }

    static boolean recordFirstAuthorizationOffer(Context context, long installTime) {
        if (installTime <= 0 || installTime != shizukuInstallTime(context)) return false;
        android.content.SharedPreferences store = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        if (authorizationOffered(context, installTime)) return false;
        store.edit().putLong("authorization_offer_install", installTime).apply();
        return true;
    }

    static boolean authorizationOffered(Context context, long installTime) {
        return installTime > 0 && context.getSharedPreferences(STORE, Context.MODE_PRIVATE)
                .getLong("authorization_offer_install", 0L) == installTime;
    }

    private int[] states = ShizukuSetupSteps.states(false, false, false);

    private int shownStep() { return ShizukuSetupSteps.shown(selected, states); }

    int[] stepPosition() {
        if (host.suiFound() || getVisibility() != VISIBLE || shortCardActive()) return null;
        return new int[] {ShizukuSetupSteps.currentStep(states), shownStep()};
    }

    private boolean shortCardActive() { return nav.getVisibility() == GONE; }

    boolean sameStep(int current, int shown) {
        int[] position = stepPosition();
        return position != null && position[0] == current && position[1] == shown;
    }

    boolean restoreStep(int current, int shown) {
        int[] position = stepPosition();
        if (position == null || position[0] != current || shown < 0 || shown >= states.length
                || !ShizukuSetupSteps.canShow(shown, states) || (shown == 1 && rootPath())) return false;
        if (position[1] != shown) select(shown);
        return sameStep(current, shown);
    }

    /** Shows step {@code step} (a tap on its circle, Back or Next). */
    private void select(int step) {
        if (!ShizukuSetupSteps.canShow(step, states)) return;
        selected = step;
        render();
    }

    private static String againText() {
        return "Shizuku has run on this Pod before, so it's likely still paired. Start it in " + ShizukuApp.name()
                + ", or in Manage Shizuku once its key is saved.";
    }

    /** The texts that send the user to the app follow the installed build's name. */
    private void nameApp() {
        updateLine(againNote, againText());
        updateLine(confirmedPairing, pairedLabel());
    }

    /** Redraws the guide (on resume, and when Shizuku's state or its pairing request changes). */
    void render() {
        if (activity.isDestroyed()) return;
        boolean installed = host.shizukuInstalled(), running = host.shizukuRunning();
        if (running) { markRan(activity); setPairAgain(activity, false); }  // Paired and running: Pair again ends
        nameApp();
        if (rootStatus.getVisibility() == View.VISIBLE
                && (running || !installed || host.suiFound() || !rootPath())) resetRootStatus();
        if (host.suiFound()) {
            renderSui();
            return;
        }
        suiCard.setVisibility(View.GONE);
        boolean rootPath = rootPath();
        items[1].setVisibility(rootPath ? View.GONE : View.VISIBLE);
        if (rootPath && selected == 1) selected = -1;
        boolean pairAgainOpen = pairingFromRoot || pairAgainOpen(activity);
        boolean asking = ShizukuPairingRelay.state() != ShizukuPairingCodes.State.NONE;
        boolean shortCard = ShizukuSetupSteps.shortCard(ranBefore(activity), installed, running, pairAgainOpen, asking);
        title.setText(shortCard ? "Start Shizuku" : pairingFromRoot ? GUIDE_TITLE : pairAgainOpen ? "Pair Shizuku again" : "Set up Shizuku");
        againNote.setVisibility(shortCard ? View.VISIBLE : View.GONE);
        ShizukuBootStart.State startup = installed ? ShizukuBootStart.state(activity) : ShizukuBootStart.State.UNKNOWN;
        String bootText = installed && (!rootPath || shortCard) ? startup.hint() : null;
        String boot = shortCard ? bootText : null;
        bootHint.setVisibility(boot == null ? View.GONE : View.VISIBLE);
        if (boot != null && !boot.contentEquals(bootHintText.getText())) bootHintText.setText(boot);
        stepBootHint.setVisibility(bootText == null ? View.GONE : View.VISIBLE);
        if (bootText != null && !bootText.contentEquals(stepBootHintText.getText())) stepBootHintText.setText(bootText);
        boolean showWireless = installed && !rootPath && bootText == null;
        stepBootOn.setVisibility(showWireless ? View.VISIBLE : View.GONE);
        if (showWireless) {
            updateLine(stepBootOn, startup.wirelessLine());
            stepBootOn.setTextColor(startup.wirelessBoot() && startup.setting() == ShizukuSetupSteps.BOOT_ON
                    ? PodUi.SUCCESS : PodUi.SECONDARY);
        }
        againRow.setVisibility(shortCard ? View.VISIBLE : View.GONE);
        stepsRow.setVisibility(shortCard ? View.GONE : View.VISIBLE);
        stepsRule.setVisibility(shortCard ? View.GONE : View.VISIBLE);
        stepCount.setVisibility(shortCard ? View.GONE : View.VISIBLE);
        navRule.setVisibility(shortCard ? View.GONE : View.VISIBLE);
        nav.setVisibility(shortCard ? View.GONE : View.VISIBLE);
        nextHint.setVisibility(View.GONE);
        if (shortCard) {
            for (Page page : pages) page.setVisibility(View.GONE);
            bootWatch.refreshed(startup.wirelessBoot());
            return;
        }
        long installTime = installed ? shizukuInstallTime(activity) : 0;
        if (shownInstallTime != installTime) panel.resetPairingResult();
        shownInstallTime = installTime;
        if (confirmedInstallTime != installTime || running) confirmedInstallTime = 0;
        boolean confirmed = confirmedInstallTime > 0;
        boolean paired = ShizukuPairingRelay.state() == ShizukuPairingCodes.State.SUCCEEDED || panel.paired();
        states = ShizukuSetupSteps.states(installed, rootPath || paired || confirmed, running);
        int current = ShizukuSetupSteps.currentStep(states);
        if (current != lastCurrent) {  // a step got done (or undone): follow the work
            lastCurrent = current;
            selected = -1;
        }
        int shown = shownStep();
        bootWatch.refreshed(shown == 2 && startup.wirelessBoot());  // Its line is on the Start step
        updateTcpNotice();
        stepCount.setText(ShizukuSetupSteps.stepCount(shown, rootPath));
        if (shown == 0 && getVisibility() == View.VISIBLE) ensureChooser();
        if (chooser != null) chooser.refresh();
        chooseBuild.setVisibility(chooser == null ? View.VISIBLE : View.GONE);
        ShizukuBuildCatalog.Build build = startup.build();
        String[] notes = {
                installed ? (build == null ? "Shizuku is installed." : build.fullName() + " is installed.")
                        : "Not installed yet.",
                states[1] == RecorderSteps.DONE ? (confirmed && !paired ? "Confirmed in " + ShizukuApp.name() + "." : "Paired.")
                        : states[1] == RecorderSteps.CURRENT ? ""
                        : "Install Shizuku first.",
                running ? "Running." : states[2] == RecorderSteps.CURRENT || rootPath ? "" : "Paired before? Start it here."};
        for (int i = 0; i < 3; i++) {
            items[i].number = rootPath && i == 2 ? 2 : i + 1;
            items[i].set(states[i], i == shown);
            items[i].setAvailable(ShizukuSetupSteps.canShow(i, states));
            pages[i].set(i == shown, notes[i]);
        }
        stepsRow.invalidate();  // the joining line follows the steps' states
        back.setVisibility(shown > 0 ? View.VISIBLE : View.INVISIBLE);
        next.setVisibility(shown < 2 ? View.VISIBLE : View.INVISIBLE);
        boolean canContinue = ShizukuSetupSteps.canShow(ShizukuSetupSteps.neighbour(shown, 1, rootPath), states);
        next.setEnabled(canContinue);
        next.setTextColor(canContinue ? PodUi.TEXT : PodUi.DISABLED_TEXT);
        ShizukuPairingCodes.State pairingState = ShizukuPairingRelay.state();
        boolean canConfirm = installTime > 0 && !paired && !confirmed && !running
                && (pairingState == ShizukuPairingCodes.State.NONE || pairingState == ShizukuPairingCodes.State.FAILED
                || pairingState == ShizukuPairingCodes.State.FINISHED);
        confirmedPairing.setVisibility(canConfirm ? View.VISIBLE : View.GONE);
        if (shown < 2 && !canContinue) {
            nextHint.setText(shown == 0 ? "Install Shizuku to continue."
                    : canConfirm ? "Use this after Shizuku says pairing succeeded." : "Pair Shizuku to continue.");
            nextHint.setVisibility(View.VISIBLE);
        }
        // The Start step's last sentence, by what Toolkit can do with the installed build.
        ShizukuStartSupport support = installed ? host.startSupport() : null;
        String startText = pairingFromRoot
                ? "If Shizuku hasn’t started, open it and tap Start. Allow Toolkit if prompted."
                : startWhy() + (support == null ? START_GENERAL : support.canStart() ? START_THEN_KEY
                : support.cannotStart() ? START_NO_KEY : START_GENERAL);
        if (!startText.contentEquals(startWhy.getText().toString().replace(LastWords.NO_BREAK, ' ')))
            startWhy.setText(startText);
        boolean canStartHere = ShizukuPairingRelay.state() == ShizukuPairingCodes.State.SUCCEEDED
                && ShizukuPairingRelay.canStart();
        startButton.setText(canStartHere ? "Start Shizuku" : "Manage Shizuku");
        // A rooted Pod: root first; after choosing wireless debugging, a way back to it.
        boolean choices = rootPath && !running;
        rootChoices.setVisibility(choices ? View.VISIBLE : View.GONE);
        if (choices) {
            updateLine(rootBoot, startup.rootLine());
            updateLine(wirelessBoot, startup.wirelessLine());
        }
        startWhy.setVisibility(choices ? View.GONE : View.VISIBLE);
        startButton.setVisibility(choices ? View.GONE : View.VISIBLE);
        boolean back = !pairingFromRoot && host.podRooted() && !rootPath && !running;
        rootInstead.setVisibility(back ? View.VISIBLE : View.GONE);
        rootInsteadPair.setVisibility(back ? View.VISIBLE : View.GONE);
        panel.render();
    }

    /**
     * On a rooted Pod, until wireless debugging is chosen: Install · Start, with root first. Shizuku asking for a
     * pairing code (its notification) is a wireless choice too, so the Pair step shows.
     */
    private boolean rootPath() {
        return !pairingFromRoot && host.podRooted() && !wirelessChosen(activity)
                && ShizukuPairingRelay.state() == ShizukuPairingCodes.State.NONE;
    }

    /** "Start with root instead ›": back to the two cards on the Start step. */
    private TextView rootInsteadLink(String tag) {
        TextView link = PodUi.readingText(activity, "Start with root instead", 13, PodUi.CYAN);
        link.setTag(tag);
        styleLink(link);
        link.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            setWirelessChosen(activity, false);
            selected = 2;
            render();
        });
        link.setVisibility(View.GONE);
        return link;
    }

    static boolean wirelessChosen(Context context) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE).getBoolean(WIRELESS_CHOSEN, false);
    }

    static void setWirelessChosen(Context context, boolean chosen) {
        context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit().putBoolean(WIRELESS_CHOSEN, chosen).apply();
    }

    /** Sui found: its one card, no steps. */
    private void renderSui() {
        title.setText(GUIDE_TITLE);
        stepCount.setText(SUI_FOUND);
        stepCount.setVisibility(View.VISIBLE);
        for (View view : new View[]{againNote, bootHint, againRow, stepsRow, stepsRule, navRule, nav, nextHint})
            view.setVisibility(View.GONE);
        for (Page page : pages) page.setVisibility(View.GONE);
        suiCard.setVisibility(View.VISIBLE);
        suiAppLink.setVisibility(host.shizukuInstalled() ? View.VISIBLE : View.GONE);
    }

    private void resetRootStatus() {
        rootAttempt++;
        rootStatus.removeCallbacks(clearRootStatus);
        rootStatus.setVisibility(View.GONE);
        rootStatus.setText("");
        rootStart.setEnabled(true);
    }

    private TextView bootLine(LinearLayout card, String tag) {
        TextView line = PodUi.readingText(activity, "", 13, PodUi.SECONDARY);
        line.setTag(tag);
        LayoutParams p = params(-2, 8);
        p.weight = 1f;
        card.addView(line, p);
        return line;
    }

    private static void updateLine(TextView line, String value) {
        if (!value.contentEquals(line.getText().toString().replace(LastWords.NO_BREAK, ' '))) line.setText(value);
    }

    /**
     * Shows the TCP notice only while a port is open. Read again on resume, focus and Shizuku changes, and every
     * two seconds while the notice is on screen: with two windows side by side, turning TCP mode off in Shizuku's doesn't
     * resume Toolkit's.
     */
    void updateTcpNotice() {
        removeCallbacks(tcpCheck);
        int port = AdbTcpPort.open();
        if (port > 0) {
            tcpMode.setTitle(String.format(java.util.Locale.ROOT, "ADB " + TcpModeNotes.TITLE, port));
            tcpNotes.update(host.shizukuInstalled(), ShizukuStartSupport.of(activity).build, AdbTcpPort.kept());
        }
        if (port <= 0) tcpMode.setOpen(false);
        tcpMode.setVisibility(port > 0 ? View.VISIBLE : View.GONE);
        if (port > 0 && tcpMode.isShown() && getWindowVisibility() == View.VISIBLE) postDelayed(tcpCheck, TCP_CHECK_MS);
    }

    /** A titled option card (the Start step's root and wireless debugging choices, Sui's Allow). */
    private LinearLayout optionCard(String name, String tag, String body, String points) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setBackground(PodUi.roundRect(PodUi.BG, PodUi.BORDER, 14, activity));
        LinearLayout head = new LinearLayout(activity);
        head.setOrientation(HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView heading = PodUi.readingText(activity, name, 15, PodUi.TEXT);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        heading.setAccessibilityHeading(true);
        head.addView(heading, new LayoutParams(0, -2, 1f));
        if (tag != null) {
            TextView label = PodUi.text(activity, tag, 12, ROOT_TAG.equals(tag) ? PodUi.SUCCESS : PodUi.SECONDARY);
            LayoutParams tagParams = new LayoutParams(-2, -2);
            tagParams.setMarginStart(dp(8));
            head.addView(label, tagParams);
        }
        card.addView(head, new LayoutParams(-1, -2));
        card.addView(PodUi.readingText(activity, body, 13, PodUi.SECONDARY), params(-2, 4));
        if (points != null) card.addView(PodUi.readingText(activity, points, 13, PodUi.TEXT), params(-2, 4));
        return card;
    }

    /** A cyan text link with a chevron, like the TCP mode link. */
    private void styleLink(TextView link) {
        link.setTextColor(PodUi.iconFeedbackTint(PodUi.CYAN));
        link.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        link.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        link.setClickable(true);
        link.setFocusable(true);
        link.setBackground(null);
        link.setDefaultFocusHighlightEnabled(false);
        link.setMinHeight(dp(36));
        android.graphics.drawable.Drawable chevron = activity.getDrawable(R.drawable.ic_link_chevron);
        if (chevron != null) {
            chevron = chevron.mutate();
            chevron.setBounds(0, 0, dp(8), dp(12));
            chevron.setTintList(link.getTextColors());
            link.setCompoundDrawablesRelative(null, null, chevron, null);
            link.setCompoundDrawablePadding(Math.round(link.getPaint().measureText("  ")));
        }
        PodUi.linkHover(link);
    }

    /** Shows or hides the guide (the main page: setup mode with Shizuku selected). */
    void show(boolean shown) {
        setVisibility(shown ? View.VISIBLE : View.GONE);
        if (shown) render();
        else if (rootStatus.getVisibility() == View.VISIBLE) resetRootStatus();
    }

    /** The build list is made once, the first time step 1 is shown (it checks GitHub for releases when made). */
    private void ensureChooser() {
        if (chooser != null) return;
        chooser = host.newBuildChooser();
        if (chooser != null) {
            int margin = dp(12);
            LayoutParams slot = new LayoutParams(-1, -2);
            slot.setMargins(-margin, 0, -margin, 0);
            pages[0].content.addView(chooser, 0, slot);
            chooser.useRowBleed(margin);
            PodUi.allowOverhang(chooser);
        }
    }

    /** Shows the pairing step, scrolls it into view and puts the cursor in the code field while Shizuku waits. */
    void showPairing() {
        // Every way to the Pair step (Pair again, Shizuku's pairing notification, Pair and start) picks wireless
        // debugging on a rooted Pod, where the steps otherwise leave Pair out.
        if (!pairingFromRoot && host.podRooted()) setWirelessChosen(activity, true);
        selected = 1;
        render();
        if (pairingFromRoot && ShizukuPairingRelay.state() != ShizukuPairingCodes.State.WAITING) return;
        post(() -> {
            if (!pages[1].isShown()) return;
            View target = pages[1];
            target.requestRectangleOnScreen(new android.graphics.Rect(0, 0, target.getWidth(), target.getHeight()), false);
            panel.focusCode();
        });
    }

    private Button filled(String label, String tag) {
        Button b = PodUi.button(activity, label, true);
        b.setTag(tag);
        b.setTextColor(PodUi.BG);
        b.setBackground(ShizukuControlsView.filledButton(PodUi.VIOLET, 13, activity));
        return b;
    }

    /** An outlined cyan button (Pair again beside Start Shizuku), with Toolkit's hover and press look. */
    private Button outlined(String label, String tag) {
        Button b = PodUi.button(activity, label, false);
        b.setTag(tag);
        b.setTextColor(PodUi.CYAN);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setBackground(PodUi.interactiveRect(Callout.withAlpha(PodUi.CYAN, 18), PodUi.CYAN, 13, activity));
        return b;
    }

    private Button link(String label, String tag) {
        Button b = PodUi.button(activity, label, false);
        b.setTag(tag);
        b.setBackground(null);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(4), 0, dp(4), 0);
        b.setTextColor(PodUi.iconFeedbackTint(PodUi.CYAN));
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return b;
    }

    private LayoutParams params(int height, int top) {
        LayoutParams p = new LayoutParams(-1, height < 0 ? height : dp(height));
        p.topMargin = dp(top);
        return p;
    }

    private int dp(float value) { return PodUi.dp(activity, value); }

    /**
     * The steps row, at most STEPPER_MAX_DP wide and centred, with a line joining the
     * circles: green after a finished step, a faint grey before the steps still to do.
     */
    private final class StepperRow extends LinearLayout {
        private final android.graphics.Paint line = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        StepperRow() {
            super(activity);
            setOrientation(HORIZONTAL);
            setWillNotDraw(false);
            line.setStyle(android.graphics.Paint.Style.STROKE);
            line.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            line.setStrokeWidth(dp(2));
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int available = MeasureSpec.getSize(widthSpec);
            int width = MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED ? dp(STEPPER_MAX_DP)
                    : Math.min(available, dp(STEPPER_MAX_DP));
            super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightSpec);
        }

        @Override protected void onDraw(android.graphics.Canvas canvas) {
            super.onDraw(canvas);
            float gap = dp(6);
            for (int i = 0; i + 1 < items.length; i++) {
                StepItem from = items[i];
                if (from == null || from.getVisibility() != VISIBLE || from.getWidth() == 0) continue;
                int j = i + 1;  // the next shown circle (Pair is left out on the root path)
                while (j < items.length && (items[j] == null || items[j].getVisibility() != VISIBLE)) j++;
                if (j >= items.length) break;
                StepItem to = items[j];
                // Leave clear space outside both highlight boxes, including when Pair is hidden.
                StepItem left = from.getLeft() < to.getLeft() ? from : to;
                StepItem right = left == from ? to : from;
                float x1 = left.getRight() - left.boxLeft + gap;
                float x2 = right.getLeft() + right.boxLeft - gap;
                if (x2 <= x1) continue;
                float y = from.getTop() + from.circle.getTop() + from.circle.getHeight() / 2f;
                line.setColor(i < states.length && states[i] == RecorderSteps.DONE ? PodUi.SUCCESS
                        : Callout.withAlpha(PodUi.TEXT, 46));
                canvas.drawLine(x1, y, x2, y, line);
            }
        }
    }

    /** One circle of the steps row and its label; a tap shows that step. */
    private final class StepItem extends LinearLayout {
        final StepCircles.View1 circle;
        final TextView label;
        final int index;
        /** The number read out for this step ("Step 2" for Start while Pair is left out). */
        int number;

        StepItem(int index) {
            super(activity);
            this.index = index;
            this.number = index + 1;
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER);
            setTag("main-shizuku-guide-step:" + index);
            setClickable(true);
            setFocusable(true);
            setBackground(box);
            circle = new StepCircles.View1(activity);
            addView(circle, new LayoutParams(dp(28), dp(28)));
            label = PodUi.text(activity, LABELS[index], 12, PodUi.SECONDARY);
            LayoutParams labelParams = new LayoutParams(-2, -2);
            labelParams.topMargin = dp(4);
            addView(label, labelParams);
            setOnClickListener(view -> {
                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
                select(index);
            });
        }

        /** The hover and focus box hugs the circle and its label; the whole column still takes the tap. */
        private final android.graphics.drawable.LayerDrawable box = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{PodUi.interactiveRect(android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT, 10, activity)});
        private int boxLeft = -1, boxTop = -1, boxBottom = -1;

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            super.onLayout(changed, l, t, r, b);
            int content = Math.max(circle.getWidth(), label.getWidth()) + dp(2 * STEP_BOX_PAD_DP);
            int left = Math.max(0, (getWidth() - content) / 2);
            int top = Math.max(0, circle.getTop() - dp(STEP_BOX_PAD_DP / 2f));
            int bottom = Math.max(0, getHeight() - label.getBottom() - dp(STEP_BOX_PAD_DP / 2f));
            if (left == boxLeft && top == boxTop && bottom == boxBottom) return;
            boxLeft = left;
            boxTop = top;
            boxBottom = bottom;
            box.setLayerInset(0, left, top, left, bottom);
            box.setBounds(0, 0, 0, 0);  // New insets take effect when the bounds are set again
            box.setBounds(0, 0, getWidth(), getHeight());
            invalidate();
        }

        void setAvailable(boolean available) {
            // The generic disabled control has a grey fill that looks selected in the progress row.
            setBackground(available ? box : null);
            setEnabled(available);
            setClickable(available);
            setFocusable(available);
        }

        void set(int state, boolean shown) {
            circle.setState(state);
            label.setTypeface(shown ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            label.setTextColor(shown || state != RecorderSteps.TODO ? PodUi.TEXT : PodUi.SECONDARY);
            setContentDescription("Step " + number + ", " + TITLES[index]
                    + (state == RecorderSteps.DONE ? ", done"
                    : state == RecorderSteps.CURRENT ? ", now" : ", to do") + (shown ? ", shown" : ""));
        }
    }

    /** One step's card: its title and state line, then its content. */
    private final class Page extends LinearLayout {
        final TextView name, note;
        final LinearLayout content;

        Page(int index) {
            super(activity);
            setOrientation(VERTICAL);
            setTag("main-shizuku-guide-page:" + index);
            // No "2." prefix: "Step 2 of 3" sits beside the guide's title.
            name = PodUi.readingText(activity, TITLES[index], 16, PodUi.TEXT);
            name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            name.setAccessibilityHeading(true);
            note = PodUi.readingText(activity, "", 12.5f, PodUi.SECONDARY);
            addView(name, new LayoutParams(-1, -2));
            addView(note, new LayoutParams(-1, -2));
            content = new LinearLayout(activity);
            content.setOrientation(VERTICAL);
            LayoutParams contentParams = new LayoutParams(-1, -2);
            contentParams.topMargin = dp(8);
            addView(content, contentParams);
        }

        void set(boolean shown, String line) {
            setVisibility(shown ? View.VISIBLE : View.GONE);
            note.setText(line);
            note.setVisibility(line.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }
}
