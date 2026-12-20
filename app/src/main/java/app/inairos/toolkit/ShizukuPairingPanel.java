package app.inairos.toolkit;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.Intent;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The pairing panel, shared by the main page's Shizuku setup guide (step 2) and the Pair Shizuku window
 * (kept only for pairing Shizuku while Root is already set up). It holds what the 853–859 window held: the state of
 * Shizuku's request (ShizukuPairingRelay), the steps for the installed build, the 6-digit code field, Wireless
 * Debugging and Accessibility Service buttons, the PC command when Android may restrict Toolkit's accessibility
 * settings, the main action, and a checklist for wireless debugging and optional Toolkit pairing assistance.
 */
@android.annotation.SuppressLint("ViewConstructor")  // made in code with its host, never from XML
final class ShizukuPairingPanel extends LinearLayout {
    interface Host {
        /** Pairing moved on (Shizuku started, or opened): the window closes; the guide stays. */
        void finished();
        /** True in the Pair Shizuku window (texts say "this window"); false on the main page. */
        boolean inWindow();
        default boolean pairAndSwitch() { return false; }
    }

    private final Activity activity;
    private final Host host;
    final TextView status, detail, autoLine, command;
    final EditText code;
    /** The code field with its eye, and Toolkit's own number pad under it (INAIR's keyboard stays closed). */
    private final SecretField codeField;
    private final PairingKeypad keypad;
    final Button primary, wireless, access;
    private final LinearLayout shortcutRow, checklist;
    /** Numbered pairing steps, the closed explanation and the restriction callout. */
    private final NumberedSteps steps;
    private final Disclosure howItWorks;
    private final Callout restricted;
    private TextView howText;
    private final SplitColumns columns;
    /** The PC command in its box, with copy and share icons at its top right. */
    private final android.widget.FrameLayout commandBox;
    private final Check notificationAccess, automaticEntry, toolkitNotices;
    /** Developer options and Wireless debugging, read live from Android's global settings. */
    private final Check developerOptions, wirelessDebugging;
    private boolean sending, paired;
    // What each item does for pairing, in plain words.
    private static final String AUTOMATIC_WHY = "Requires Toolkit’s accessibility service to enter the code "
            + "for you, even in single-window mode.";
    private static final String ACCESS_WHY = "Needed to enter the code in Toolkit when Shizuku posts a pairing notification.";
    private static final String NEXT_ACCESS_WHY = "Toolkit needs this to show the code field for manual pairing with Shizuku-Next.";
    private static final String AUTOMATIC_OFF = AUTOMATIC_WHY + " " + ShizukuSetupSteps.ACCESSIBILITY_HINT;
    private boolean nextRequest, requestEnded, clearingCode, styledPrimary;
    private ShizukuBuildCatalog.Build guideBuild;
    private String plainGuide;
    private boolean guideReady, guideFound;
    private boolean numberedGuide;
    private int seenGeneration = -1;
    private final Runnable render = this::render;
    /** Redraws when Developer options, Wireless debugging or the accessibility services change. */
    private final android.database.ContentObserver settingsObserver =
            new android.database.ContentObserver(new android.os.Handler(android.os.Looper.getMainLooper())) {
                @Override public void onChange(boolean selfChange) { render(); }
            };

    ShizukuPairingPanel(Activity activity, Host host) {
        super(activity);
        this.activity = activity;
        this.host = host;
        setOrientation(VERTICAL);
        setTag("shizuku-pairing-panel");
        // Landscape and widescreen: the action on the left (status, code, Pair, shortcuts), what pairing
        // needs on the right (checklist, the two ways, the PC command); portrait: one above the other.
        columns = new SplitColumns(activity);
        columns.setTag("shizuku-pairing-columns");
        addView(columns, new LayoutParams(-1, -2));
        LinearLayout left = columns.left, right = columns.right;
        status = PodUi.readingText(activity, "", 14, PodUi.SECONDARY);
        status.setTag("shizuku-pairing-status");
        status.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        left.addView(status, params(-2, 0));

        code = new EditText(activity);
        code.setTag("shizuku-pairing-code");
        code.setSingleLine(true);
        code.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        code.setSaveEnabled(false);
        code.setFilters(new InputFilter[]{new InputFilter.LengthFilter(ShizukuPairingCodes.CODE_LENGTH)});
        code.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        code.setGravity(Gravity.CENTER);
        code.setHint("6-digit code");
        code.setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(24));
        code.setLetterSpacing(0f);  // spaced digits only once typed (the hint stays normal)
        code.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        code.setTextColor(PodUi.TEXT);
        code.setHintTextColor(PodUi.DISABLED_TEXT);
        code.setIncludeFontPadding(false);
        code.setPaddingRelative(dp(60), 0, dp(12), 0);  // The eye takes 48 at the end; the same at the start keeps it centred
        code.setBackground(GlassSurface.field(activity, 12));  // See-through
        code.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        code.setShowSoftInputOnFocus(false);
        code.setOnClickListener(view -> openKeypad());  // D-pad and accessibility; a first touch only focuses
        openOnTap();
        codeField = new SecretField(code);
        codeField.protectWith(activity.getWindow());
        codeField.describe("code");
        left.addView(codeField, params(56, 10));
        keypad = new PairingKeypad(activity, code, this::closeKeypad);
        keypad.setVisibility(View.GONE);
        left.addView(keypad, params(-2, 8));

        // The actions come before the long explanation and steps so they stay in reach: the main action is one
        // full-width button, with Developer options and Accessibility service side by side under it, both neutral.
        primary = PodUi.button(activity, "Pair", true);
        primary.setTag("shizuku-pairing-primary");
        primary.setOnClickListener(this::primaryAction);
        left.addView(primary, params(44, 10));
        shortcutRow = new LinearLayout(activity);
        shortcutRow.setOrientation(HORIZONTAL);
        shortcutRow.setBaselineAligned(false);  // Level also when only one of the two names needs a second line
        wireless = PodUi.button(activity, "Developer options", false);
        wireless.setTag("shizuku-pairing-wireless");
        wireless.setOnClickListener(view -> openDeveloperOptions());
        access = PodUi.button(activity, "Accessibility service", false);
        access.setTag("shizuku-pairing-accessibility");
        access.setOnClickListener(view -> openAccessibilitySettings());
        shortcutButton(wireless);
        shortcutButton(access);
        shortcutRow.addView(wireless, new LayoutParams(0, dp(44), 1));
        LayoutParams accessParams = new LayoutParams(0, dp(44), 1);
        accessParams.setMarginStart(dp(10));
        shortcutRow.addView(access, accessParams);
        left.addView(shortcutRow, params(44, 8));

        detail = PodUi.readingText(activity, "", 13, PodUi.SECONDARY);
        detail.setTag("shizuku-pairing-detail");
        detail.setLineSpacing(0f, 1.1f);
        left.addView(detail, params(-2, 10));
        // The installed build's pairing steps as numbered rows (instead of `detail`).
        steps = new NumberedSteps(activity);
        steps.setVisibility(View.GONE);
        left.addView(steps, params(-2, 10));

        // What pairing needs, each with the step guide's circles (done = green check, to do = grey ring).
        checklist = new LinearLayout(activity);
        checklist.setOrientation(VERTICAL);
        checklist.setTag("shizuku-pairing-checklist");
        TextView needed = PodUi.readingText(activity, "Pairing setup", 13, PodUi.TEXT);
        needed.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        needed.setAccessibilityHeading(true);
        checklist.addView(needed, params(-2, 0));
        // Developer options and Wireless debugging first (read live from Android; INAIR OS's steps while off).
        developerOptions = new Check("Developer options", true, ShizukuSetupSteps.developerNote(false),
                "shizuku-pairing-check-developer");
        wirelessDebugging = new Check("Wireless debugging", true, ShizukuSetupSteps.wirelessNote(false, false),
                "shizuku-pairing-check-wireless");
        checklist.addView(developerOptions, params(-2, 4));
        checklist.addView(wirelessDebugging, params(-2, 0));
        // "Required" / "Optional" as small tags beside each name; shorter notes.
        notificationAccess = new Check("Notification access", false, ACCESS_WHY, "shizuku-pairing-check-notification-access");
        automaticEntry = new Check("Automatic code entry", false, AUTOMATIC_WHY, "shizuku-pairing-check-automatic");
        toolkitNotices = new Check("Toolkit notifications", false, "Toolkit tells you when Shizuku is waiting for the "
                + "code and when pairing is done.", "shizuku-pairing-check-notices");
        checklist.addView(notificationAccess, params(-2, 0));
        checklist.addView(automaticEntry, params(-2, 0));
        checklist.addView(toolkitNotices, params(-2, 0));
        right.addView(checklist, params(-2, 0));

        // Automatic code entry (Toolkit's pairing-code reader, an accessibility service the person turns on).
        // Plain text, not a link; the buttons below open the settings. Only
        // the green "it's on" line stays out; the two ways of entering the code and the multi-window note (moved from
        // the guide) sit in a closed "How entering the code works" section.
        autoLine = PodUi.readingText(activity, "", 13, PodUi.SECONDARY);
        autoLine.setTag("shizuku-pairing-auto");
        autoLine.setLineSpacing(0f, 1.1f);
        right.addView(autoLine, params(-2, 10));
        howItWorks = new Disclosure(activity, "How entering the code works", "shizuku-pairing-how");
        right.addView(howItWorks, params(-2, 6));
        // INAIR has no App info override. Toolkit's restricted apps list excludes Toolkit itself.
        restricted = new Callout(activity, PodUi.WARNING, "Installed from a downloaded file?", "shizuku-pairing-restricted");
        restricted.addText("If Accessibility is blocked, you can still type the code here with Notification access. "
                + "INAIR OS has no Allow restricted settings option in App info. Toolkit can’t lift its own restriction. "
                + "If needed, use the command below on a trusted PC to allow restricted settings for Toolkit.",
                PodUi.SECONDARY);
        right.addView(restricted, params(-2, 10));
        command = PodUi.readingText(activity, commandText(), 12, PodUi.TEXT);
        command.setTag("shizuku-pairing-command");
        command.setTypeface(Typeface.MONOSPACE);
        command.setTextIsSelectable(true);
        command.setPadding(dp(10), dp(8), dp(84), dp(8));  // room for the two icons at the top right
        commandBox = new android.widget.FrameLayout(activity);
        commandBox.setTag("shizuku-pairing-command-box");
        commandBox.setBackground(PodUi.roundRect(PodUi.BG, PodUi.BORDER, 10, activity));
        commandBox.addView(command, new android.widget.FrameLayout.LayoutParams(-1, -2));
        LinearLayout commandIcons = new LinearLayout(activity);
        commandIcons.setOrientation(HORIZONTAL);
        commandIcons.addView(commandIcon(R.drawable.ic_copy, "Copy command", "shizuku-pairing-command-copy",
                view -> copyCommand()), new LayoutParams(dp(40), dp(40)));
        commandIcons.addView(commandIcon(R.drawable.ic_share, "Share command", "shizuku-pairing-command-share",
                view -> shareCommand()), new LayoutParams(dp(40), dp(40)));
        commandBox.addView(commandIcons, new android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END));
        restricted.addBody(commandBox, params(-2, 8));

        code.setOnEditorActionListener((view, action, event) -> {
            if (action == EditorInfo.IME_ACTION_DONE) { if (primary.isEnabled()) primary.performClick(); return true; }
            return false;
        });
        code.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable value) {
                code.setLetterSpacing(value.length() == 0 ? 0f : 0.25f);
                if (clearingCode) return;
                // Only the action can change while typing in the same request.
                if (seenGeneration == ShizukuPairingRelay.waitingGeneration()
                        && ShizukuPairingRelay.state() == ShizukuPairingCodes.State.WAITING
                        && codeField.getVisibility() == View.VISIBLE) {
                    primaryButton(host.pairAndSwitch() ? "Pair & switch" : "Pair",
                            !sending && ShizukuPairingCodes.normalizeCode(value) != null);
                } else render();
            }
        });
        notificationAccess.action.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            if (!RemoteCastNotificationService.isAccessGranted(activity)) openNotificationAccess();
            else RemoteCastNotificationService.rebindIfUnbound(activity, true);  // Allowed but not connected
            render();
        });
        toolkitNotices.action.setOnClickListener(view -> openToolkitNotificationSettings());
        automaticEntry.action.setOnClickListener(view -> openAccessibilitySettings());
        developerOptions.action.setOnClickListener(view -> openAboutDevice());
        wirelessDebugging.action.setOnClickListener(view -> openDeveloperOptions());
        render();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        ShizukuPairingRelay.addListener(render);
        watchSettings(true);
        render();
    }

    @Override protected void onDetachedFromWindow() {
        watchSettings(false);
        ShizukuPairingRelay.removeListener(render);
        super.onDetachedFromWindow();
    }

    /**
     * The checklist follows Developer options, Wireless debugging and the accessibility services as they
     * change (Settings open beside Toolkit in multi-window mode), not only when Toolkit comes back. Only while shown.
     */
    private void watchSettings(boolean watch) {
        android.content.ContentResolver resolver = activity.getContentResolver();
        try {
            if (!watch) { resolver.unregisterContentObserver(settingsObserver); return; }
            resolver.registerContentObserver(android.provider.Settings.Global.getUriFor(
                    android.provider.Settings.Global.DEVELOPMENT_SETTINGS_ENABLED), false, settingsObserver);
            resolver.registerContentObserver(android.provider.Settings.Global.getUriFor("adb_wifi_enabled"), false,
                    settingsObserver);
            resolver.registerContentObserver(android.provider.Settings.Secure.getUriFor(
                    android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, settingsObserver);
        } catch (RuntimeException unavailable) {
            // Not watched: the checklist still refreshes when Toolkit comes back.
        }
    }

    /** Shizuku reported that it paired while this panel was shown (kept after its notification goes). */
    boolean paired() { return paired; }

    void resetPairingResult() { paired = nextRequest = requestEnded = false; }

    /** Paired (or a code was sent) while this panel was shown; the window uses it when it closes. */
    boolean pairedOrSent() { return paired || ShizukuPairingRelay.sentThisPeriod(); }

    /**
     * An action from Toolkit's pairing notification (ShizukuPairingNotice). Only Start Shizuku (a tap on the
     * "Paired" notification). Each intent is handled once.
     */
    boolean handleNotificationAction(Intent intent) {
        String action = intent == null ? null : intent.getStringExtra(ShizukuPairingNotice.EXTRA_ACTION);
        if (action == null) return false;
        intent.removeExtra(ShizukuPairingNotice.EXTRA_ACTION);
        if (ShizukuPairingNotice.ACTION_START.equals(action)
                && ShizukuPairingRelay.state() == ShizukuPairingCodes.State.SUCCEEDED) {
            if (ShizukuPairingRelay.startShizuku(activity)) host.finished();
            return true;
        }
        return false;
    }

    boolean switchResultVisible() {
        return seenGeneration == ShizukuPairingRelay.waitingGeneration()
                && !ShizukuPairingRelay.switchStatus().isEmpty();
    }

    private void primaryAction(View view) {
        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
        if (switchResultVisible() && PrivilegeBridge.get(activity).pairSwitchPending()
                && (ShizukuPairingCodes.isResult(ShizukuPairingRelay.state())
                        || ShizukuPairingRelay.state() == ShizukuPairingCodes.State.NONE)) {
            PrivilegeBridge.get(activity).cancelPairSwitch(null);
            return;
        }
        ShizukuPairingCodes.State state = ShizukuPairingRelay.state();
        if (state == ShizukuPairingCodes.State.SUCCEEDED) {
            if (!ShizukuPairingRelay.startShizuku(activity)) {
                say(detail, ShizukuApp.open() + " and tap Start there.");
                return;
            }
            host.finished();
            return;
        }
        if (state == ShizukuPairingCodes.State.FAILED) {
            if (ShizukuPairingRelay.retry(activity)) code.setText("");
            else say(detail, "Start pairing again in " + ShizukuApp.name() + ".");
            return;
        }
        if (state == ShizukuPairingCodes.State.FINISHED) {
            if (ShizukuPairingRelay.openShizuku(activity)) host.finished();
            else say(detail, ShizukuApp.open() + " to see whether it paired.");
            return;
        }
        if (state == ShizukuPairingCodes.State.NONE) {  // Step 1 happens in Shizuku; keep the panel open
            if (!ShizukuPairingRelay.openShizuku(activity)) say(detail, "Install Shizuku first: Manage Shizuku → the list at the top.");
            return;
        }
        if (state == ShizukuPairingCodes.State.SEARCHING) {  // Step 2
            openDeveloperOptions();
            return;
        }
        ShizukuPairingRelay.Send result = ShizukuPairingRelay.send(activity, code.getText());
        switch (result) {
            case SENT:
                sending = true;
                if (host.pairAndSwitch()) PrivilegeBridge.get(activity).pairSubmitted(activity);
                code.setText("");  // the code is used once; don't keep it on screen
                break;
            case BAD_CODE:
                say(detail, "Enter the 6 digits shown in Android's pairing dialog.");
                detail.setTextColor(PodUi.WARNING);
                return;
            case NOT_VERIFIED:
                say(detail, "Toolkit couldn't confirm this Shizuku app's signing key, so it didn't send the code.");
                detail.setTextColor(PodUi.ERROR);
                return;
            case ENDED:
                say(detail, "Shizuku's request has ended. Start pairing again in " + ShizukuApp.name() + ".");
                detail.setTextColor(PodUi.WARNING);
                return;
            default:
                break;
        }
        render();
    }

    /** Redraws for Shizuku's request, the typed code and the checklist (also on resume: settings may have changed). */
    void render() {
        if (activity.isDestroyed()) return;
        int generation = ShizukuPairingRelay.waitingGeneration();
        if (generation != seenGeneration) {  // Shizuku asks for a new code: start afresh
            boolean reset = seenGeneration != -1;
            seenGeneration = generation;
            if (reset) { sending = false; paired = false; clearCode(); }
        }
        ShizukuPairingCodes.State state = ShizukuPairingRelay.state();
        String build = ShizukuPairingRelay.buildName();
        boolean next = ShizukuBuildCatalog.NEXT.fullName().equals(build);
        if (state == ShizukuPairingCodes.State.NONE) {
            if (nextRequest && !paired && !sending && !ShizukuPairingRelay.sentThisPeriod()) requestEnded = true;
            clearCode();
        } else requestEnded = false;
        nextRequest = next && (state == ShizukuPairingCodes.State.SEARCHING || state == ShizukuPairingCodes.State.WAITING);
        boolean valid = ShizukuPairingCodes.normalizeCode(code.getText()) != null;
        if (state != ShizukuPairingCodes.State.WAITING && state != ShizukuPairingCodes.State.WORKING) sending = false;
        code.setEnabled(state == ShizukuPairingCodes.State.WAITING && !sending
                || state == ShizukuPairingCodes.State.SEARCHING || state == ShizukuPairingCodes.State.FAILED
                || state == ShizukuPairingCodes.State.NONE);
        // The field only while Shizuku asks for the code (or is pairing with it); steps otherwise.
        codeField.setVisibility(state == ShizukuPairingCodes.State.WAITING || state == ShizukuPairingCodes.State.WORKING
                ? View.VISIBLE : View.GONE);
        if (!canType()) {  // Sent, or the request ended
            closeKeypad();
            codeField.hide();
        }
        // Automatic code entry, while the code is still to come.
        boolean autoMatters = state == ShizukuPairingCodes.State.NONE || state == ShizukuPairingCodes.State.SEARCHING
                || state == ShizukuPairingCodes.State.WAITING;
        boolean autoOn = autoMatters && ShizukuPairingCodeReader.isEnabled(activity);
        renderAutomaticEntry(autoMatters, autoOn);
        checklist.setVisibility(autoMatters ? View.VISIBLE : View.GONE);
        shortcutRow.setVisibility(autoMatters ? View.VISIBLE : View.GONE);
        primary.setVisibility(View.VISIBLE);
        boolean idle = state == ShizukuPairingCodes.State.NONE && !paired && !switchResultVisible();
        if (!idle) {
            steps.setVisibility(View.GONE);
            detail.setVisibility(View.VISIBLE);
        }
        status.setTextColor(PodUi.SECONDARY);
        detail.setTextColor(PodUi.SECONDARY);
        String here = host.inWindow() ? "this window" : "Toolkit";
        if (switchResultVisible() && (state == ShizukuPairingCodes.State.FINISHED
                || state == ShizukuPairingCodes.State.SUCCEEDED || state == ShizukuPairingCodes.State.NONE)) {
            boolean pending = PrivilegeBridge.get(activity).pairSwitchPending();
            boolean connected = !pending && AppPreferences.getPrivilegeMode(activity) == AppPreferences.PrivilegeMode.SHIZUKU
                    && PrivilegeBridge.get(activity).isModeReady(AppPreferences.PrivilegeMode.SHIZUKU);
            say(status, connected ? "Shizuku connected" : pending ? "Checking Shizuku" : "Check Shizuku");
            status.setTextColor(connected ? PodUi.SUCCESS : PodUi.SECONDARY);
            say(detail, connected ? "Toolkit is ready." : pending ? ShizukuPairingRelay.switchStatus()
                    : "Once Shizuku is running, tap Shizuku in Toolkit to connect.");
            shortcutRow.setVisibility(View.GONE);
            if (pending) primaryButton("Cancel switch", true);
            else primary.setVisibility(View.GONE);
            checklist.setVisibility(View.GONE);
            autoLine.setVisibility(View.GONE);
            command.setVisibility(View.GONE);
            finishRender();
            return;
        }
        switch (state) {
            case WAITING:
                say(status, sending ? "Sending the code to " + build + "…" : build + " is waiting for the pairing code.");
                String timeout = next
                        ? ShizukuBuildCatalog.NEXT_TIMEOUT + " " : "";
                say(detail, timeout + "Keep Android's code dialog beside " + here + " in multi-window mode and enter the code "
                        + "here. Switching apps in single-window mode can close Android's dialog. If it closes, "
                        + "request a new code." + (autoOn
                        ? " For automatic entry, stay on Android's dialog until Toolkit enters the code."
                        : ""));
                primaryButton(host.pairAndSwitch() ? "Pair & switch" : "Pair", valid && !sending);
                break;
            case WORKING:
                say(status, "Pairing…");
                say(detail, "Keep Android's pairing dialog open.");
                primaryButton("Pair", false);
                break;
            case SUCCEEDED:
                paired = true;
                say(status, "Paired with Android.");
                status.setTextColor(PodUi.SUCCESS);
                say(detail, "Next, start Shizuku" + (ShizukuPairingRelay.canStart() ? "." : " in its app."));
                primaryButton("Start Shizuku", ShizukuPairingRelay.canStart());
                break;
            case FAILED:
                String reason = ShizukuPairingRelay.text();
                say(status, ShizukuPairingRelay.title().isEmpty() ? "Pairing failed" : ShizukuPairingRelay.title());
                status.setTextColor(PodUi.ERROR);
                say(detail, (reason.isEmpty() ? "" : reason + ". ").replace("..", ".")
                        + "Open “Pair device with pairing code” again for a new code, then tap Try again.");
                primaryButton("Try again", ShizukuPairingRelay.canRetry());
                break;
            case FINISHED:  // a result without actions (RikkaApps): Shizuku's own words
                say(status, ShizukuPairingRelay.title().isEmpty() ? "Shizuku finished pairing" : ShizukuPairingRelay.title());
                say(detail, (ShizukuPairingRelay.text().isEmpty() ? "" : ShizukuPairingRelay.text() + " ")
                        + "If it paired, start Shizuku in its app; if not, start pairing again in " + ShizukuApp.name() + ".");
                primaryButton(ShizukuApp.open(), true);
                break;
            case SEARCHING:  // The next steps are the two buttons; no main button
                say(status, build + " is looking for Android's pairing dialog.");
                say(detail, autoOn
                        ? "In Developer options, open Wireless debugging → Pair device with pairing code and stay on that dialog without "
                                + "tapping outside it: Toolkit enters the code for you."
                        : "In Developer options, open Wireless debugging → Pair device with pairing code. In multi-window mode keep " + here
                                + " open beside Android Settings: the code field appears here. Otherwise turn on automatic "
                                + "code entry first.");
                primary.setVisibility(View.GONE);
                break;
            default:
                if (paired) {  // Shizuku's success notification was dismissed or tapped: keep the result
                    say(status, "Paired with Android.");
                    status.setTextColor(PodUi.SUCCESS);
                    // Toolkit pressed Shizuku's Start (by itself after its pairing, or on a tap): it takes a few seconds.
                    say(detail, ShizukuPairingRelay.startSent()
                            ? "Starting Shizuku… If it doesn't start in a few seconds, open " + ShizukuApp.name() + " and tap Start."
                            : "Next, start Shizuku in its app.");
                    codeField.setVisibility(View.GONE);
                    shortcutRow.setVisibility(View.GONE);  // Pairing is done; no setup shortcuts
                    autoLine.setVisibility(View.GONE);
                    command.setVisibility(View.GONE);
                    checklist.setVisibility(View.GONE);
                    primaryButton("Start Shizuku", false);
                    break;
                }
                // Not pairing yet: the steps for the installed build, Open Shizuku and the shortcuts.
                android.content.pm.PackageInfo info = ShizukuSigners.installed(activity.getPackageManager());
                ShizukuBuildCatalog.Build installed = ShizukuSigners.buildOf(info);
                if (installed == null && info != null) {
                    ShizukuBuildCatalog.Build source = CustomShizukuSource.load(activity);
                    if (source != null && ShizukuSigners.matches(source, info)) installed = source;
                }
                showGuide(installed, info != null);
                next = installed == ShizukuBuildCatalog.NEXT;
                break;
        }
        if (checklist.getVisibility() == View.VISIBLE) renderChecklist(next, autoOn);
        finishRender();
    }

    private void clearCode() {
        codeField.hide();
        if (code.length() == 0) return;
        clearingCode = true;
        try { code.setText(""); } finally { clearingCode = false; }
    }

    private void showGuide(ShizukuBuildCatalog.Build installed, boolean found) {
        if (installed != ShizukuBuildCatalog.NEXT) requestEnded = false;
        say(status, requestEnded
                ? "Pairing request ended. In Shizuku-Next, choose Pair → Manual again. Then request a new code in Settings."
                : installed != null ? installed.fullName() + " isn't pairing yet."
                : !found ? "Shizuku isn't installed." : "An unrecognized Shizuku build is installed.");
        if (!guideReady || guideBuild != installed || guideFound != found) {
            String copy = installed == null && found ? ShizukuApp.open() + " from Android and follow its pairing instructions."
                    : ShizukuBuildCatalog.pairingSteps(installed);
            java.util.List<String> numbered = NumberedSteps.parse(copy);
            numberedGuide = !numbered.isEmpty();
            if (numberedGuide) steps.setSteps(numbered);
            plainGuide = numberedGuide ? null : NumberedSteps.plain(copy);
            guideBuild = installed;
            guideFound = found;
            guideReady = true;
        }
        steps.setVisibility(numberedGuide ? View.VISIBLE : View.GONE);
        detail.setVisibility(numberedGuide ? View.GONE : View.VISIBLE);
        if (!numberedGuide) say(detail, plainGuide);
        primaryButton(ShizukuApp.open(), installed != null);
        if (installed == null) {
            shortcutRow.setVisibility(View.GONE);
            checklist.setVisibility(View.GONE);
        }
        if (installed == null || installed.custom()) {
            autoLine.setVisibility(View.GONE);
            command.setVisibility(View.GONE);
        }
    }

    /** The right column collapses when it has nothing to show (e.g. after pairing). */
    private void finishRender() {
        commandBox.setVisibility(command.getVisibility());
        restricted.setVisibility(command.getVisibility());  // The command lives in the restriction callout
        howItWorks.setVisibility(checklist.getVisibility());  // Explained while the checklist matters
        columns.syncRight();
    }

    /** A copy or share icon for the PC command (colour-only hover, as Toolkit's other icons). */
    private android.widget.ImageView commandIcon(int drawable, String label, String tag, View.OnClickListener action) {
        android.widget.ImageView icon = new android.widget.ImageView(activity);
        icon.setTag(tag);
        icon.setImageResource(drawable);
        icon.setImageTintList(PodUi.iconFeedbackTint(PodUi.CYAN));
        icon.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        icon.setPadding(dp(10), dp(10), dp(10), dp(10));
        icon.setClickable(true);
        icon.setFocusable(true);
        icon.setDefaultFocusHighlightEnabled(false);
        icon.setContentDescription(label);
        icon.setTooltipText(label);
        icon.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            action.onClick(view);
        });
        return icon;
    }

    /**
     * The PC command that lifts the restriction, exactly (copy and share use this, never the shown text, which
     * reading text may lay out with a no-break space).
     */
    private String commandText() {
        return "adb shell appops set " + activity.getPackageName() + " ACCESS_RESTRICTED_SETTINGS allow";
    }

    /** Copies the PC command (Toolkit's own text; nothing is read from the clipboard). */
    private void copyCommand() {
        android.content.ClipboardManager clipboard = activity.getSystemService(android.content.ClipboardManager.class);
        if (clipboard == null) return;
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("ADB command", commandText()));
        android.widget.Toast.makeText(activity, "Command copied", android.widget.Toast.LENGTH_SHORT).show();
    }

    /** Shares the PC command (Android's share sheet: an ADB app, a message to the PC…). */
    private void shareCommand() {
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, commandText());
        try {
            ExternalUiScaleRecovery.markExternalLaunch();
            activity.startActivity(Intent.createChooser(send, "Share ADB command"));
        } catch (RuntimeException none) {
            android.widget.Toast.makeText(activity, "No app to share with", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    /** The checklist while the code is still to come. */
    private void renderChecklist(boolean next, boolean autoOn) {
        boolean granted = RemoteCastNotificationService.isAccessGranted(activity);
        boolean connected = granted && RemoteCastNotificationService.isConnected();
        notificationAccess.set(connected, granted ? "Reconnect" : "Allow", next, next ? NEXT_ACCESS_WHY : ACCESS_WHY);
        // INAIR OS hides Accessibility in Settings until unlocked; the hint shows while automatic entry is off.
        automaticEntry.set(autoOn, "Turn on", false, autoOn ? AUTOMATIC_WHY : AUTOMATIC_OFF);
        boolean developerOn = globalOn(android.provider.Settings.Global.DEVELOPMENT_SETTINGS_ENABLED);
        boolean wirelessOn = globalOn("adb_wifi_enabled");
        developerOptions.set(developerOn, "Open", true, ShizukuSetupSteps.developerNote(developerOn));
        wirelessDebugging.set(wirelessOn, "Open", true, ShizukuSetupSteps.wirelessNote(wirelessOn, developerOn));
        wirelessDebugging.action.setVisibility(!wirelessOn && developerOn ? View.VISIBLE : View.GONE);
        NotificationManager manager = activity.getSystemService(NotificationManager.class);
        toolkitNotices.set(manager != null && manager.areNotificationsEnabled(), "Allow", false, null);
    }

    /**
     * What automatic code entry is for, as plain text, and the PC command when Android may restrict
     * Toolkit's accessibility settings (installed from a downloaded or local file, or Toolkit can't tell).
     */
    private void renderAutomaticEntry(boolean shown, boolean autoOn) {
        // The green "it's on" line only; the explanation is in "How entering the code
        // works" and the restriction (with the PC command) in its amber callout.
        autoLine.setVisibility(shown && autoOn ? View.VISIBLE : View.GONE);
        boolean restrictable = shown && !autoOn && mayBeRestricted();
        command.setVisibility(shown && restrictable ? View.VISIBLE : View.GONE);
        if (howText == null) {
            String here = host.inWindow() ? "Keep this window open" : "Keep Toolkit open";
            howItWorks.addText("If Shizuku opens a pairing dialog, enter the code there. Keep "
                    + "Shizuku beside Android Settings in multi-window mode.");
            String lead = "If Shizuku posts a pairing notification, enter the code with Toolkit.";
            android.text.SpannableStringBuilder styled = new android.text.SpannableStringBuilder(lead + " " + here
                    + " beside Android Settings in multi-window mode and type it here, or turn on Toolkit's accessibility "
                    + "service (Toolkit Shizuku pairing code) to enter it automatically, also in single-window mode.");
            styled.setSpan(new android.text.style.ForegroundColorSpan(PodUi.TEXT), 0, lead.length(),
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            howText = howItWorks.addText(styled);
            // Moved from the 860 guide's step 2: Toolkit switches single- and multi-window mode only with Shizuku or Root.
            howItWorks.addText("Multi-window mode is switched in INAIR OS until Shizuku or Root is set up; then Toolkit "
                    + "can switch it too.");
            howItWorks.addText("Switching apps in single-window mode can close Android's code dialog. If it closes, "
                    + "open Pair device with pairing code again.");
        }
        if (autoOn) {
            say(autoLine, "Automatic code entry is on. Toolkit can enter the code when Shizuku asks by notification.");
            autoLine.setTextColor(PodUi.SUCCESS);
        }
    }

    /**
     * Whether Android may restrict Toolkit's accessibility settings. Android 13+ restricts apps installed from a
     * downloaded or local file (not from a store or with ADB); Toolkit can read how it was installed, but not whether
     * the restriction was lifted (its "access restricted settings" app op isn't readable by the app; Checked on
     * the emulator: with the op set to "ignore", the app's own app-op list still had no entry for it). True when unknown.
     */
    private boolean mayBeRestricted() {
        if (android.os.Build.VERSION.SDK_INT < 33) return false;
        try {
            int source = activity.getPackageManager().getInstallSourceInfo(activity.getPackageName()).getPackageSource();
            return source == android.content.pm.PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE
                    || source == android.content.pm.PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE;
        } catch (Exception unreadable) {
            return true;
        }
    }

    /** Wireless Debugging and Accessibility Service share one neutral style with a visible border. */
    private void shortcutButton(Button button) {
        button.setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(14));
        button.setTextColor(PodUi.CYAN);
        button.setBackground(PodUi.interactiveRect(PodUi.CONTROL_FILL, ShizukuControlsView.BUTTON_BORDER, 13, activity));
    }

    private void primaryButton(String label, boolean enabled) {
        say(primary, label);
        if (styledPrimary && primary.isEnabled() == enabled) return;
        styledPrimary = true;
        primary.setEnabled(enabled);
        primary.setTextColor(!enabled ? PodUi.DISABLED_TEXT : PodUi.BG);
        // The Shizuku controls' violet; Filled with a visible hover and press.
        primary.setBackground(enabled ? ShizukuControlsView.filledButton(PodUi.VIOLET, 13, activity)
                : PodUi.interactiveRect(PodUi.CONTROL_FILL, PodUi.CONTROL_BORDER, 13, activity));
    }

    /** Android's Accessibility settings, where Toolkit's pairing-code reader is turned on or off. */
    private void openAccessibilitySettings() {
        try {
            ExternalUiScaleRecovery.markExternalLaunch();
            activity.startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            android.widget.Toast.makeText(activity, ShizukuPairingCodeReader.isEnabled(activity)
                    ? "Turn off “Toolkit Shizuku pairing code” there if you no longer need it."
                    : "Turn on “Toolkit Shizuku pairing code” there.", android.widget.Toast.LENGTH_LONG).show();
        } catch (RuntimeException unavailable) {
            say(detail, "Open Android Settings → Accessibility → Toolkit Shizuku pairing code.");
        }
    }

    /** Toolkit's notification-access switch (lets it see Shizuku's pairing notification). */
    private void openNotificationAccess() {
        try {
            Intent intent = android.os.Build.VERSION.SDK_INT >= 30
                    ? new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                            .putExtra(android.provider.Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                                    RemoteCastNotificationService.component(activity).flattenToString())
                    : new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
            ExternalUiScaleRecovery.markExternalLaunch();
            activity.startActivity(intent);
        } catch (RuntimeException detailUnavailable) {
            try {
                ExternalUiScaleRecovery.markExternalLaunch();
                activity.startActivity(new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
            } catch (RuntimeException unavailable) {
                say(detail, "Open Android Settings → Notifications → Device & app notifications → Toolkit.");
            }
        }
    }

    /** A global setting is 1 (Developer options, Wireless debugging); any app may read these. */
    private boolean globalOn(String name) {
        try {
            return android.provider.Settings.Global.getInt(activity.getContentResolver(), name, 0) == 1;
        } catch (RuntimeException unreadable) {
            return false;
        }
    }

    /** Settings → About device, where INAIR OS turns on Developer options (tap the serial number 7 times). */
    private void openAboutDevice() {
        try {
            ExternalUiScaleRecovery.markExternalLaunch();
            activity.startActivity(new Intent(android.provider.Settings.ACTION_DEVICE_INFO_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            android.widget.Toast.makeText(activity, "Tap the serial number (SN) 7 times.",
                    android.widget.Toast.LENGTH_LONG).show();
        } catch (RuntimeException unavailable) {
            say(detail, "Open Android Settings → About device and tap the serial number (SN) 7 times.");
        }
    }

    /** Toolkit's own notification settings (its pairing notice). */
    private void openToolkitNotificationSettings() {
        try {
            ExternalUiScaleRecovery.markExternalLaunch();
            activity.startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, activity.getPackageName()));
        } catch (RuntimeException unavailable) {
            say(detail, "Open Android Settings → Apps → INAIR OS Toolkit → Notifications.");
        }
    }

    /** Open Developer options and ask Android Settings to highlight Wireless debugging. */
    private void openDeveloperOptions() {
        Intent target = new Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                .putExtra(":settings:fragment_args_key", "toggle_adb_wireless")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            ExternalUiScaleRecovery.markExternalLaunch();
            activity.startActivity(target);
        } catch (RuntimeException unavailable) {
            try {
                activity.startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException none) {
                say(detail, "Open Android Settings → Developer options → Wireless debugging.");
            }
        }
    }

    /** Puts the cursor in the code field and opens the number pad while Shizuku waits for the code. */
    void focusCode() {
        if (canType()) openKeypad();
    }

    private boolean canType() {
        return ShizukuPairingRelay.state() == ShizukuPairingCodes.State.WAITING && code.isEnabled();
    }

    /** The first touch on the field only focuses it (no click), so the touch opens the number pad itself. */
    @android.annotation.SuppressLint("ClickableViewAccessibility")  // Android still gets every event; a click opens it too
    private void openOnTap() {
        code.setOnTouchListener((view, event) -> {
            if (event.getActionMasked() == android.view.MotionEvent.ACTION_UP
                    && event.getEventTime() - event.getDownTime() < android.view.ViewConfiguration.getLongPressTimeout()
                    && event.getX() >= 0 && event.getX() < view.getWidth() && event.getY() >= 0 && event.getY() < view.getHeight())
                view.post(this::openKeypad);
            return false;
        });
    }

    private void openKeypad() {
        if (!canType()) return;
        code.requestFocus();
        InputMethodManager system = activity.getSystemService(InputMethodManager.class);
        if (system != null && code.getWindowToken() != null) system.hideSoftInputFromWindow(code.getWindowToken(), 0);
        if (keypad.getVisibility() == View.VISIBLE) return;
        keypad.setVisibility(View.VISIBLE);
        // The field, its keys and Pair in view once they have their places.
        post(() -> columns.left.requestRectangleOnScreen(new android.graphics.Rect(0, status.getTop(),
                columns.left.getWidth(), primary.getBottom()), false));
    }

    /** Puts the number pad away, keeping the typed digits; false when it wasn't open (Back then goes on). */
    boolean closeKeypad() {
        if (keypad.getVisibility() != View.VISIBLE) return false;
        boolean focused = keypad.hasFocus();
        keypad.setVisibility(View.GONE);
        if (focused) code.requestFocus();
        return true;
    }

    private LayoutParams params(int height, int top) {
        LayoutParams p = new LayoutParams(-1, height < 0 ? height : dp(height));
        p.topMargin = dp(top);
        return p;
    }

    /** Panel text (English like the rest of Toolkit; Shizuku's own result text is shown as it comes). */
    private static void say(TextView view, CharSequence text) {
        if (!android.text.TextUtils.equals(view.getText(), text)) view.setText(text);
    }

    private int dp(float value) { return PodUi.dp(activity, value); }

    /** One checklist row: a step circle, the item and what it's for, and its button while it's not done. */
    private final class Check extends LinearLayout {
        final StepCircles.View1 circle;
        final TextView name, note, kind;
        final Button action;
        private boolean required, bound, complete;

        Check(String label, boolean required, String why, String tag) {
            super(activity);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setTag(tag);
            setMinimumHeight(dp(56));
            circle = new StepCircles.View1(activity);
            addView(circle, new LayoutParams(dp(28), dp(28)));
            LinearLayout text = new LinearLayout(activity);
            text.setOrientation(VERTICAL);
            // The name with a small "Required" (amber) or "Optional" (grey) tag.
            // Name and tag share a line when both fit; otherwise the tag goes under the name (a tight column with
            // large text squeezed the tag into "Req/uire/d"). NameTagRow.
            NameTagRow nameRow = new NameTagRow(activity, dp(8), dp(4));
            name = PodUi.readingText(activity, label, 14, PodUi.TEXT);
            nameRow.addView(name);
            kind = PodUi.text(activity, "", 10.5f, PodUi.SECONDARY);
            kind.setTag(tag + "-kind");
            kind.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            kind.setIncludeFontPadding(false);
            kind.setSingleLine(true);
            kind.setPadding(dp(8), dp(2), dp(8), dp(3));
            // The medium "d" ran past its measured width and TextView clips text to its padded area (the emulator
            // showed "Requirec"); an invisible shadow widens that clip by its radius.
            kind.setShadowLayer(dp(2), 0f, 0f, android.graphics.Color.TRANSPARENT);
            requirement(required);
            nameRow.addView(kind);
            note = PodUi.readingText(activity, why, 12, PodUi.SECONDARY);
            text.addView(nameRow, new LayoutParams(-1, -2));
            LayoutParams noteParams = new LayoutParams(-1, -2);
            noteParams.topMargin = dp(3);
            text.addView(note, noteParams);
            LayoutParams textParams = new LayoutParams(0, -2, 1);
            textParams.setMarginStart(dp(10));
            textParams.topMargin = dp(8);
            textParams.bottomMargin = dp(8);
            addView(text, textParams);
            action = PodUi.button(activity, "Allow", false);
            action.setTag(tag + "-action");
            action.setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(13));
            action.setTextColor(PodUi.CYAN);
            action.setMinWidth(0);
            action.setMinimumWidth(0);
            action.setPadding(dp(14), 0, dp(14), 0);
            action.setBackground(PodUi.interactiveRect(PodUi.CONTROL_FILL, ShizukuControlsView.BUTTON_BORDER, 12, activity));
            // One width for all checklist actions, including Reconnect, fitted to the widest at this text size plus the side padding.
            float actionTextW = 0f;
            for (String s : new String[] {"Open", "Allow", "Turn on", "Reconnect"}) {
                actionTextW = Math.max(actionTextW, action.getPaint().measureText(s));
            }
            LayoutParams actionParams = new LayoutParams((int) Math.ceil(actionTextW) + dp(28) + dp(2), dp(36));
            actionParams.setMarginStart(dp(10));
            addView(action, actionParams);
        }

        private void requirement(boolean value) {
            required = value;
            int color = value ? PodUi.WARNING : PodUi.SECONDARY;
            kind.setText(value ? "Required" : "Optional");
            kind.setTextColor(color);
            kind.setBackground(PodUi.roundRect(Callout.withAlpha(color, 26), Callout.withAlpha(color, 90), 9, activity));
        }

        void set(boolean done, String label, boolean needed, String why) {
            boolean newNote = why != null && !why.contentEquals(note.getText());
            if (bound && complete == done && required == needed && !newNote && label.contentEquals(action.getText())) return;
            if (required != needed) requirement(needed);
            if (newNote) note.setText(why);
            if (!bound || complete != done) circle.setState(done ? RecorderSteps.DONE : RecorderSteps.TODO);
            complete = done;
            bound = true;
            say(action, label);
            action.setVisibility(done ? View.GONE : View.VISIBLE);
            setContentDescription(name.getText() + (required ? ", required" : ", optional")
                    + (done ? ", done. " : ", not done. ") + note.getText());
        }
    }

    /**
     * A checklist row's name (child 0) and its tag (child 1): side by side, centred on each other, when the name's
     * natural width plus the gap and the tag fit; otherwise the name takes the whole width (wrapping as text does) and
     * the tag sits under it. The tag is measured on one line, never squeezed.
     */
    @android.annotation.SuppressLint("ViewConstructor")  // made in code, never from XML
    static final class NameTagRow extends android.view.ViewGroup {
        private final int gap, lineGap;
        private boolean stacked;

        NameTagRow(android.content.Context context, int gap, int lineGap) {
            super(context);
            this.gap = gap;
            this.lineGap = lineGap;
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int available = MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED ? Integer.MAX_VALUE
                    : MeasureSpec.getSize(widthSpec);
            View name = getChildAt(0), tag = getChildAt(1);
            int unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            tag.measure(unspecified, unspecified);
            name.measure(unspecified, unspecified);  // the name's natural one-line width
            stacked = (long) name.getMeasuredWidth() + gap + tag.getMeasuredWidth() > available;
            int nameWidth = stacked ? available : name.getMeasuredWidth();
            name.measure(MeasureSpec.makeMeasureSpec(nameWidth, MeasureSpec.AT_MOST), unspecified);
            int width = stacked ? Math.max(name.getMeasuredWidth(), tag.getMeasuredWidth())
                    : name.getMeasuredWidth() + gap + tag.getMeasuredWidth();
            int height = stacked ? name.getMeasuredHeight() + lineGap + tag.getMeasuredHeight()
                    : Math.max(name.getMeasuredHeight(), tag.getMeasuredHeight());
            setMeasuredDimension(resolveSize(Math.min(width, available), widthSpec), resolveSize(height, heightSpec));
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            View name = getChildAt(0), tag = getChildAt(1);
            boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            int width = r - l;
            int nameW = name.getMeasuredWidth(), nameH = name.getMeasuredHeight();
            int tagW = tag.getMeasuredWidth(), tagH = tag.getMeasuredHeight();
            if (stacked) {
                int nameX = rtl ? width - nameW : 0, tagX = rtl ? width - tagW : 0;
                name.layout(nameX, 0, nameX + nameW, nameH);
                tag.layout(tagX, nameH + lineGap, tagX + tagW, nameH + lineGap + tagH);
                return;
            }
            int height = Math.max(nameH, tagH);
            int nameY = (height - nameH) / 2, tagY = (height - tagH) / 2;
            int nameX = rtl ? width - nameW : 0;
            int tagX = rtl ? nameX - gap - tagW : nameW + gap;
            name.layout(nameX, nameY, nameX + nameW, nameY + nameH);
            tag.layout(tagX, tagY, tagX + tagW, tagY + tagH);
        }
    }
}
