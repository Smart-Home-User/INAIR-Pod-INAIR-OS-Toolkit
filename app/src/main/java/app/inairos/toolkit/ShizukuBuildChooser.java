package app.inairos.toolkit;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;

/**
 * The Shizuku build chooser at the top of the Shizuku controls. A dropdown of the three builds
 * (recommended first; each row names its GitHub owner and whether it is installed), a check-for-updates
 * icon, the selected release's notes, and one action: Install, Update, Switch (after a confirmation)
 * or Up to date. Choosing a build checks it too (a recent check is reused).
 */
@android.annotation.SuppressLint("ViewConstructor")  // Built in code with its Host; never inflated from XML.
final class ShizukuBuildChooser extends LinearLayout implements ShizukuBuildInstaller.Listener {
    interface Host {
        /** Toolkit's helper (Shizuku or Root) is connected. */
        boolean helperReady();
        /** That helper is Toolkit's own Root helper. */
        boolean rootHelperReady();
        /** Toolkit uses Shizuku (not Root) for its protected controls. */
        boolean shizukuSelected();
        PrivilegeBridge bridge();
        Activity activity();
        void openPage(String url);
        int maxDialogHeight();
    }

    private static final List<ShizukuBuildCatalog.Build> BUILDS = ShizukuBuildCatalog.BUILDS;
    private final Host host;
    private final ShizukuBuildInstaller installer;
    private final PodUi.Selector selector;
    private final ShizukuDownloadView download;
    private final ImageView check;
    private final TextView notes, action, status, why, descriptionToggle, descriptionHint, github, otherManagerNote;
    private final PodUi.DisclosureChevron descriptionArrow;
    /** "Details" folds the why text, Release notes, GitHub and the features link under one row. */
    private final LinearLayout details, detailsBody;
    private boolean showUninstall = true;
    private Runnable stateListener = () -> {};
    private ShizukuBuildCatalog.Build expandedDescription;
    /** Opens the page explaining TCP mode and the other features (the two forks only). */
    private final TextView features;
    /** Removes the installed build (Android's own prompt), to move to another one. */
    private final TextView uninstall, editSource, deleteSaved, deleteOrphan, savedNote;
    private android.graphics.drawable.Drawable notesChevron;
    private String otherShizuku = "";
    private ObjectAnimator spin;
    private int selected;
    private boolean userChose, attached;
    private boolean installed;
    private PackageInfo installedInfo;
    private ShizukuBuildCatalog.Build installedBuild;
    private ShizukuBuildCatalog.Build customSource;
    private String installedVersion = "";
    private String shownLabels = "";
    private Runnable onAction = () -> {};
    private AlertDialog notesDialog, confirmDialog, sourceDialog;
    // The trust question for a custom source's first download, and the selected build's offer as last shown.
    private AlertDialog trustDialog;
    private ShizukuBuildCatalog.Offer shownOffer = ShizukuBuildCatalog.Offer.UNKNOWN;

    ShizukuBuildChooser(Context context, Host host) {
        super(context);
        this.host = host;
        installer = ShizukuBuildInstaller.get(context);
        customSource = CustomShizukuSource.load(context);
        setOrientation(VERTICAL);
        setTag("shizuku-build-chooser");

        LinearLayout top = new LinearLayout(context);
        top.setOrientation(HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        selector = new PodUi.Selector(context, "Shizuku build", this::choose);
        top.addView(selector, new LayoutParams(0, -2, 1));
        check = new ImageView(context);
        check.setImageResource(R.drawable.ic_update);
        check.setImageTintList(PodUi.iconFeedbackTint(PodUi.CYAN));
        check.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        check.setPadding(dp(10), dp(12), dp(10), dp(12));
        check.setBackground(null);
        check.setDefaultFocusHighlightEnabled(false);
        check.setClickable(true);
        check.setFocusable(true);
        check.setContentDescription("Check for updates");
        check.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            installer.check(selectedBuild(), true);
        });
        LayoutParams checkParams = new LayoutParams(dp(44), dp(48));
        checkParams.setMarginStart(dp(4));
        top.addView(check, checkParams);
        addView(top, new LayoutParams(-1, -2));

        LinearLayout links = new LinearLayout(context) {
            @Override protected void onMeasure(int w, int h) {
                boolean compact = MeasureSpec.getSize(w) < dp(276) && installer.transfer() != null
                        && selectedBuild().equals(installer.jobBuild());
                setOrientation(compact ? VERTICAL : HORIZONTAL);
                LayoutParams title = (LayoutParams) status.getLayoutParams();
                title.width = compact ? -1 : 0;
                title.weight = compact ? 0 : 1;
                LayoutParams button = (LayoutParams) action.getLayoutParams();
                button.gravity = compact ? Gravity.END : Gravity.CENTER_VERTICAL;
                button.setMarginEnd(compact ? 0 : dp(48));
                super.onMeasure(w,h);
            }
        };
        links.setOrientation(HORIZONTAL);
        links.setGravity(Gravity.CENTER_VERTICAL);
        // Toolkit's text-link style (cyan, medium, trailing chevron, as "Gestures ›") instead of an underline.
        notes = link("Release notes", 13);
        notes.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        notes.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        android.graphics.drawable.Drawable chevron = context.getDrawable(R.drawable.ic_link_chevron);
        if (chevron != null) {
            notesChevron = chevron.mutate();
            notesChevron.setBounds(0, 0, dp(8), dp(12));
            notes.setCompoundDrawablesRelative(null, null, notesChevron, null);
            notes.setCompoundDrawablePadding(Math.round(notes.getPaint().measureText("  ")));
        }
        notes.setOnClickListener(view -> showNotes());
        notes.setTag("shizuku-build-notes");
        // The status line sits beside the action, so the build section stays short with no fold.
        status = PodUi.readingText(context, "", 12.5f, PodUi.SECONDARY);
        status.setTag("shizuku-build-status");
        status.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        links.addView(status, new LayoutParams(0, -2, 1));
        action = link("", 14);
        action.setTag("shizuku-build-primary");
        action.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        action.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        action.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            onAction.run();
        });
        LayoutParams actionParams = new LayoutParams(-2, dp(44));
        actionParams.setMarginStart(dp(12));
        // The button's right edge lines up with the dropdown's, not the refresh icon's (44 + 4 units).
        actionParams.setMarginEnd(checkParams.width + checkParams.getMarginStart());
        links.addView(action, actionParams);
        LayoutParams linksParams = new LayoutParams(-1, -2);
        linksParams.topMargin = dp(2);
        addView(links, linksParams);
        download = new ShizukuDownloadView(context);
        addView(download, new LayoutParams(-1, -2));
        // Release notes (far left) and View on GitHub (far right) are always shown under the status line;
        // the GitHub chevron ends as far from the right edge as Release notes starts from the left.
        // A custom source's Edit source sits centred between them (its own centred line when the three
        // don't fit, as in portrait).
        LinksRow references = new LinksRow(context);
        references.setTag("shizuku-build-links");
        references.addView(notes, new MarginLayoutParams(-2, dp(40)));
        PodUi.linkHover(notes);
        editSource = link("Edit source", 13);
        editSource.setTag("shizuku-build-edit-source");
        editSource.setTextColor(PodUi.iconFeedbackTint(PodUi.CYAN));
        editSource.setGravity(Gravity.CENTER);
        editSource.setOnClickListener(view -> editCustomSource());
        references.addView(editSource, new MarginLayoutParams(-2, dp(40)));
        PodUi.linkHover(editSource);
        github = chevronLink("View on GitHub");
        github.setTag("shizuku-build-github");
        github.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        github.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            ShizukuBuildCatalog.Build build = selectedBuild();
            ShizukuReleaseClient.Release release = installer.release(build);
            host.openPage(release == null ? build.releasesUrl() : release.pageUrl());
        });
        references.addView(github, new MarginLayoutParams(-2, dp(40)));
        PodUi.linkHover(github);
        references.links(notes, editSource, github);
        addView(references, new LayoutParams(-1, -2));
        savedNote = PodUi.readingText(context, "", 12.5f, PodUi.WARNING);
        savedNote.setTag("shizuku-build-saved-note");
        addView(savedNote, new LayoutParams(-1, -2));
        deleteSaved = savedLink(" to delete the locally saved APK.", "shizuku-build-delete-saved");
        deleteOrphan = savedLink(" to delete the saved custom APK.", "shizuku-build-delete-custom");
        deleteSaved.setOnClickListener(view -> confirmDelete(false));
        deleteOrphan.setOnClickListener(view -> confirmDelete(true));

        // "show more here" is a white row with a gray chevron at its end; cyan stays for links.
        View descriptionRule = new View(context);
        descriptionRule.setBackgroundColor(android.graphics.Color.rgb(0x2A, 0x2C, 0x31));
        descriptionRule.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        LayoutParams ruleParams = new LayoutParams(-1, Math.max(1, dp(1)));
        ruleParams.topMargin = dp(4);
        addView(descriptionRule, ruleParams);
        // One "Details" row (label, a grey hint while folded, chevron); the whole row is the target.
        details = new LinearLayout(context);
        details.setOrientation(HORIZONTAL);
        details.setGravity(Gravity.CENTER_VERTICAL);
        details.setTag("shizuku-build-description-toggle");
        details.setMinimumHeight(dp(48));
        details.setClickable(true);
        details.setFocusable(true);
        details.setBackground(PodUi.interactiveRect(Color.TRANSPARENT, Color.TRANSPARENT, 10, context));
        descriptionToggle = PodUi.readingText(context, "Details", 14, PodUi.TEXT);
        descriptionToggle.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        details.addView(descriptionToggle, new LayoutParams(-2, -2));
        descriptionHint = PodUi.readingText(context, "", 12.5f, PodUi.SECONDARY);
        descriptionHint.setTag("shizuku-build-details-hint");
        descriptionHint.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        descriptionHint.setMaxLines(1);
        descriptionHint.setEllipsize(android.text.TextUtils.TruncateAt.END);
        descriptionHint.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        LayoutParams hintParams = new LayoutParams(0, -2, 1);
        hintParams.setMarginStart(dp(12));
        details.addView(descriptionHint, hintParams);
        descriptionArrow = new PodUi.DisclosureChevron(context);
        ImageView arrow = new ImageView(context);
        arrow.setImageDrawable(descriptionArrow);
        arrow.setDuplicateParentStateEnabled(true);
        arrow.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        LayoutParams arrowParams = new LayoutParams(dp(16), dp(16));
        arrowParams.setMarginStart(dp(8));
        arrowParams.setMarginEnd(dp(4));
        details.addView(arrow, arrowParams);
        details.setOnClickListener(view -> {
            ShizukuBuildCatalog.Build build = selectedBuild();
            expandedDescription = build.equals(expandedDescription) ? null : build;
            bindDescription(build);
        });
        addView(details, new LayoutParams(-1, -2));
        detailsBody = new LinearLayout(context);
        detailsBody.setOrientation(VERTICAL);
        detailsBody.setTag("shizuku-build-details");
        detailsBody.setVisibility(GONE);
        detailsBody.setPadding(0, 0, 0, dp(4));
        addView(detailsBody, new LayoutParams(-1, -2));
        // Why this build sits where it does (grey), what doesn't work with it on INAIR (amber), and any
        // other Shizuku app Toolkit can't use (amber).
        why = PodUi.readingText(context, "", 12.5f, PodUi.SECONDARY);
        why.setTag("shizuku-build-why");
        why.setVisibility(GONE);
        LayoutParams whyParams = new LayoutParams(-1, -2);
        whyParams.topMargin = dp(3);
        detailsBody.addView(why, whyParams);
        otherManagerNote = PodUi.readingText(context, "", 12.5f, PodUi.WARNING);
        addView(otherManagerNote, new LayoutParams(-1, -2));
        // Under the note (the link row above has no room for it beside "Switch to this build" in portrait).
        features = link("Learn about TCP mode and other features", 13);
        features.setTag("shizuku-build-features");
        features.setTextColor(PodUi.iconFeedbackTint(PodUi.CYAN));
        features.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        features.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        android.graphics.drawable.Drawable featuresChevron = context.getDrawable(R.drawable.ic_link_chevron);
        if (featuresChevron != null) {
            featuresChevron = featuresChevron.mutate();
            featuresChevron.setBounds(0, 0, dp(8), dp(12));
            featuresChevron.setTintList(features.getTextColors());
            features.setCompoundDrawablesRelative(null, null, featuresChevron, null);
            features.setCompoundDrawablePadding(Math.round(features.getPaint().measureText("  ")));
        }
        features.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            host.openPage(ShizukuBuildCatalog.FEATURES_URL);
        });
        detailsBody.addView(features, new LayoutParams(-2, dp(40)));
        PodUi.linkHover(features);

        // Centred at the bottom, only on the installed build's page. A red outlined button
        // (a text link didn't look tappable) naming the build and its GitHub owner ("Shizuku · thedjchi"), since other
        // apps can be called Shizuku too.
        uninstall = link("", 13);
        PodUi.linkHover(uninstall);  // before its red button face, as in the first 940 builds
        uninstall.setTextColor(PodUi.iconFeedbackTint(PodUi.ERROR));
        uninstall.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        uninstall.setGravity(Gravity.CENTER);
        uninstall.setPadding(dp(16), 0, dp(16), 0);
        uninstall.setBackground(PodUi.interactiveRect(Color.rgb(58, 30, 34), PodUi.ERROR, 13, context));
        uninstall.setTag("shizuku-build-uninstall");
        uninstall.setVisibility(GONE);
        uninstall.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            confirmUninstall();
        });
        LayoutParams uninstallParams = new LayoutParams(-2, dp(40));
        uninstallParams.gravity = Gravity.CENTER_HORIZONTAL;
        uninstallParams.topMargin = dp(8);
        addView(uninstall, uninstallParams);
    }

    /**
     * Shizuku controls show Uninstall beside Open Shizuku instead, so the build section has no button
     * of its own for it. The setup guide keeps the chooser's own Uninstall.
     */
    void hideUninstall() {
        showUninstall = false;
        uninstall.setVisibility(GONE);
    }

    /** The installed build can be removed now (a known build, no install job running). */
    boolean canUninstall() {
        return installed && installedBuild != null && !installer.busy();
    }

    /** The installed build, for the Uninstall button's spoken label (null when not a known build). */
    ShizukuBuildCatalog.Build installedBuild() { return installed ? installedBuild : null; }

    /** The same confirmation and Android prompt as the chooser's own Uninstall. */
    void requestUninstall() {
        if (canUninstall()) confirmUninstall();
    }

    /** Called after every redraw, so the host's Uninstall button follows the installed build and jobs. */
    void setStateListener(Runnable listener) { stateListener = listener == null ? () -> {} : listener; }

    /**
     * The Details row's hover reaches {@code bleed} past the text on both sides. The host places this
     * chooser {@code bleed} wider on each side; the padding keeps everything else where it was.
     */
    void useRowBleed(int bleed) {
        setPadding(bleed, getPaddingTop(), bleed, getPaddingBottom());
        setClipToPadding(false);
        LayoutParams params = (LayoutParams) details.getLayoutParams();
        params.setMarginStart(-bleed);
        params.setMarginEnd(-bleed);
        details.setLayoutParams(params);
        details.setPaddingRelative(bleed, 0, bleed, 0);
    }

    /** Show directions for the installed manager, independently of the build being browsed. */
    /** One line for the folded Build row: the installed build and version, an update, or Not installed. */
    String summary() {
        if (!installed) return "Not installed";
        if (installedBuild == null) return "Shizuku " + ShizukuBuildCatalog.versionText(installedVersion);
        ShizukuReleaseClient.Release release = installer.release(installedBuild);
        if (ShizukuBuildCatalog.offer(installedBuild, true, installedBuild, installedVersion,
                release == null ? null : release.tag()) == ShizukuBuildCatalog.Offer.UPDATE) return UPDATE_SUMMARY;
        return installedBuild.fullName() + " " + ShizukuBuildCatalog.versionText(installedVersion);
    }

    /** The folded Build row asks for attention when Shizuku is missing or has an update. */
    boolean summaryNeedsAttention() {
        String summary = summary();
        return !installed || UPDATE_SUMMARY.equals(summary);
    }

    private static final String UPDATE_SUMMARY = "Update available";

    String keySteps() {
        if (installed && installedBuild == null)
            return "For automated Start and Stop, use a supported Shizuku build. Open the installed app for manual controls.";
        return ShizukuBuildCatalog.keySteps(installedBuild);
    }

    /** Shizuku managers under another package name (they declare their own ...permission.API_V23). Off the main thread. */
    private void scanOtherShizuku() {
        Context app = getContext().getApplicationContext();
        Thread scan = new Thread(() -> {
            StringBuilder found = new StringBuilder();
            try {
                android.content.pm.PackageManager pm = app.getPackageManager();
                for (PackageInfo info : pm.getInstalledPackages(android.content.pm.PackageManager.GET_PERMISSIONS)) {
                    if (ShizukuBuildCatalog.PACKAGE.equals(info.packageName) || info.permissions == null) continue;
                    for (android.content.pm.PermissionInfo permission : info.permissions) {
                        if (permission.name == null || !permission.name.endsWith(".permission.API_V23")) continue;
                        if (found.length() > 0) found.append(", ");
                        found.append(info.applicationInfo == null ? info.packageName
                                : pm.getApplicationLabel(info.applicationInfo)).append(" (").append(info.packageName).append(')');
                        break;
                    }
                }
            } catch (Exception unavailable) { /* Nothing to warn about. */ }
            String result = found.toString();
            post(() -> { otherShizuku = result; if (attached) render(); });
        }, "inair-shizuku-scan");
        scan.setDaemon(true);
        scan.start();
    }

    ShizukuBuildCatalog.Build selectedBuild() {
        return selected == BUILDS.size() && customSource != null ? customSource : BUILDS.get(Math.min(selected, BUILDS.size() - 1));
    }

    /** On show: reads the installed Shizuku and checks the selected build (a recent check is reused). */
    void begin() {
        refresh();
        scanOtherShizuku();
        installer.check(selectedBuild(), false);
    }

    /** Re-reads the installed Shizuku; called with the popup's own refresh. */
    void refresh() {
        readInstalled();
        installer.onPackageState(installed, hasWindowFocus());
        render();
    }

    // Only refresh presentation here. Advancing the installer again inside its callback can re-enter it.
    private void readInstalled() {
        PackageInfo info = ShizukuSigners.installed(getContext().getPackageManager());
        installedInfo = info;
        boolean wasInstalled = installed;
        installed = info != null;
        if (wasInstalled != installed) scanOtherShizuku();  // A removal or install may change the warning
        installedBuild = ShizukuSigners.buildOf(info);
        installedVersion = info == null || info.versionName == null ? "" : info.versionName;
        if (!userChose) selected = installedBuild == null && customSource != null && ShizukuSigners.matches(customSource, info)
                ? BUILDS.size() : Math.max(0, BUILDS.indexOf(installedBuild));
    }

    void dispose() {
        if (notesDialog != null) notesDialog.dismiss();
        if (confirmDialog != null) confirmDialog.dismiss();
        if (sourceDialog != null) sourceDialog.dismiss();
        if (trustDialog != null) {
            // Closing the popup leaves the question for next time (the download stays held, not trusted).
            trustDialog.setOnCancelListener(null);
            trustDialog.dismiss();
        }
        download.bind(null, status);
        stopSpin();
        installer.removeListener(this);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        installer.addListener(this);
        readInstalled();
        render();
    }

    @Override protected void onDetachedFromWindow() {
        attached = false;
        installer.removeListener(this);
        stopSpin();
        super.onDetachedFromWindow();
    }

    @Override public void changed() {
        if (!attached) return;
        // Either installer can finish between host refreshes. A failed switch may also remove a build.
        ShizukuBuildInstaller.Phase phase = installer.phase();
        if (phase == ShizukuBuildInstaller.Phase.DONE || phase == ShizukuBuildInstaller.Phase.FAILED)
            readInstalled();
        render();
    }

    private void choose(int index) {
        if (index < 0 || index > BUILDS.size()) return;
        if (index == BUILDS.size() && customSource == null) {
            selector.setSelectedIndex(selected);
            editCustomSource();
            return;
        }
        selected = index;
        userChose = true;
        render();
        installer.check(selectedBuild(), false);
    }

    private void render() {
        ShizukuBuildCatalog.Build saved = CustomShizukuSource.load(getContext());
        if (!java.util.Objects.equals(saved, customSource)) {
            if (notesDialog != null) notesDialog.dismiss();
            customSource = saved;
            if (customSource == null && selected == BUILDS.size()) selected = 0;
        }
        CharSequence[] labels = new CharSequence[BUILDS.size() + 1];
        StringBuilder key = new StringBuilder();
        for (int i = 0; i < BUILDS.size(); i++) {
            labels[i] = label(BUILDS.get(i), i == 0);
            key.append(labels[i]).append('|');
        }
        labels[BUILDS.size()] = customSource == null ? "Add custom GitHub source…" : label(customSource, false);
        key.append(labels[BUILDS.size()]);
        if (!key.toString().equals(shownLabels)) {
            shownLabels = key.toString();
            selector.setStyledOptions(labels);
        }
        selector.setSelectedIndex(selected);

        ShizukuBuildCatalog.Build build = selectedBuild();
        installedBuild = ShizukuSigners.matches(build, installedInfo) ? build : ShizukuSigners.buildOf(installedInfo);
        if (installedBuild == null && customSource != null && ShizukuSigners.matches(customSource, installedInfo))
            installedBuild = customSource;
        savedNote.setText(build.custom()
                ? "Toolkit saves the APK on this Pod. After Toolkit restarts, you may need internet to check the custom release again."
                : "Toolkit saves the APK on this Pod. You can switch back offline if the saved APK matches the selected version.");
        updateDeleteLink(deleteSaved, installer.localCopy(savedSlot(build)));
        updateDeleteLink(deleteOrphan, customSource == null ? installer.localCopy("custom") : null);
        editSource.setVisibility(build.custom() ? VISIBLE : GONE);
        editSource.setEnabled(!installer.busy());
        ShizukuReleaseClient.Release release = installer.release(build);
        boolean checking = installer.checking(build);
        if (checking) startSpin(); else stopSpin();
        String error = installer.checkError(build);
        ShizukuBuildCatalog.Offer offer = ShizukuBuildCatalog.offer(build, installed, installedBuild, installedVersion,
                release == null ? null : release.tag());
        shownOffer = offer;
        // No fingerprint yet: Install downloads once and asks to trust its signing certificate first.
        boolean needsFingerprint = build.custom() && build.signerSha256().isEmpty()
                && release != null && release.installable() && offer != ShizukuBuildCatalog.Offer.UNKNOWN;
        boolean hasNotes = release != null;
        notes.setEnabled(hasNotes);
        notes.setTextColor(hasNotes ? PodUi.iconFeedbackTint(PodUi.CYAN)
                : android.content.res.ColorStateList.valueOf(PodUi.DISABLED_TEXT));
        if (notesChevron != null) notesChevron.setTintList(notes.getTextColors());

        ShizukuBuildInstaller.Phase phase = installer.phase();
        boolean jobHere = build.equals(installer.jobBuild());
        String label;
        boolean enabled = true;
        Runnable run;
        if (installer.busy()) {
            boolean cancellable = jobHere && installer.canCancel();
            label = cancellable ? "Cancel" : phase == ShizukuBuildInstaller.Phase.INSTALLING ? "Installing…" : "Busy…";
            enabled = cancellable;
            run = installer::cancel;
        } else if ((build.custom() || offer != ShizukuBuildCatalog.Offer.UNKNOWN)
                && offer != ShizukuBuildCatalog.Offer.UP_TO_DATE
                && release != null && !release.installable()) {
            label = build.custom() ? "No installable APK" : "View on GitHub";
            enabled = !build.custom();
            run = () -> host.openPage(release.pageUrl());
        } else {
            switch (offer) {
                case INSTALL: label = "Install " + release.version(); run = () -> start(offer); break;
                case UPDATE: label = "Update to " + release.version(); run = () -> start(offer); break;
                case UP_TO_DATE: label = "Up to date"; enabled = false; run = () -> {}; break;
                case SWITCH: label = "Switch to this build"; run = () -> confirm(offer); break;
                case REPLACE: label = build.custom() ? "Switch to this build" : "Replace installed Shizuku"; run = () -> confirm(offer); break;
                default:
                    label = checking ? "Checking…" : error != null ? "Try again" : "Check";
                    enabled = !checking;
                    run = () -> installer.check(selectedBuild(), true);
            }
        }
        if (needsFingerprint && !installer.busy() && enabled) run = () -> installer.inspect(selectedBuild());
        onAction = enabled ? run : () -> {};
        action.setText(label);
        action.setEnabled(enabled);
        // A compact pill. Filled for Install (the one next step; the popup keeps one filled button at a time),
        // outlined for Update / Switch / Try again / Cancel, plain grey text when there is nothing to do. 
        // the Shizuku controls' violet (as Save key) instead of cyan; the outline keeps white text.
        boolean filled = enabled && !installer.busy()
                && offer == ShizukuBuildCatalog.Offer.INSTALL
                && release != null && release.installable();
        if (!enabled) {
            action.setBackground(null);
            action.setPadding(0, 0, 0, 0);
            action.setTextColor(android.content.res.ColorStateList.valueOf(PodUi.DISABLED_TEXT));
        } else {
            // The filled pill gets a visible hover and press (ShizukuControlsView.filledButton).
            action.setBackground(new android.graphics.drawable.InsetDrawable(filled
                    ? ShizukuControlsView.filledButton(PodUi.VIOLET, 18, getContext())
                    : PodUi.interactiveRect(PodUi.CONTROL_FILL, PodUi.VIOLET, 18, getContext()), 0, dp(4), 0, dp(4)));
            action.setPadding(dp(14), 0, dp(14), 0);
            action.setTextColor(android.content.res.ColorStateList.valueOf(filled ? PodUi.BG : PodUi.TEXT));
        }
        action.setContentDescription(label + ", " + build.label());
        // No second "View on GitHub" when the action already is one (a release without an installable APK).
        github.setVisibility("View on GitHub".equals(label) ? INVISIBLE : VISIBLE);

        // Uninstall on the installed build's page (no Switch here), not while a job runs.
        boolean canUninstall = showUninstall && installed && build.equals(installedBuild) && !installer.busy();
        uninstall.setVisibility(canUninstall ? VISIBLE : GONE);
        if (canUninstall) {
            String uninstallLabel = "Uninstall " + build.label();  // "Uninstall Shizuku · thedjchi"
            uninstall.setText(uninstallLabel);
            uninstall.setContentDescription("Uninstall " + build.fullName() + " by " + build.owner());
        }

        String text;
        int color = PodUi.SECONDARY;
        if (jobHere && phase != ShizukuBuildInstaller.Phase.IDLE && !installer.message().isEmpty()) {
            text = installer.message();
            if (phase == ShizukuBuildInstaller.Phase.FAILED) color = PodUi.WARNING;
            if (phase == ShizukuBuildInstaller.Phase.DONE) color = PodUi.SUCCESS;
        } else if (needsFingerprint) {
            text = FIRST_INSTALL_NOTE;
        } else if (checking) {
            text = "Checking GitHub…";
        } else if (error != null) {
            text = error;
            color = PodUi.WARNING;
        } else if (release != null) {
            String date = ShizukuReleaseClient.date(release.publishedAt());
            // One short line beside the action ("Latest 14.0.36 · Nov 15, 2026").
            text = "Latest " + release.version() + (date.isEmpty() ? "" : " · " + date);
            if (offer == ShizukuBuildCatalog.Offer.REPLACE)
                text += ". The installed Shizuku is none of these three builds.";
        } else {
            text = "Not checked yet.";
        }
        var active = jobHere ? installer.transfer() : null;
        if (active == null) status.setText(text);
        status.setTextColor(color);
        download.bind(active, status);
        if (!build.equals(expandedDescription)) expandedDescription = null;
        bindDescription(build);
        otherManagerNote.setText(otherShizuku.isEmpty() ? "" : "Also installed: " + otherShizuku
                + ". Toolkit can't use this package.");
        otherManagerNote.setVisibility(otherShizuku.isEmpty() ? GONE : VISIBLE);
        // The features link lives inside the opened description, not as another always-on cyan link.
        features.setVisibility(ShizukuBuildCatalog.hasFeaturesPage(build) ? VISIBLE : GONE);
        ShizukuBuildInstaller.TrustCandidate candidate = installer.trustCandidate();
        if (candidate != null && candidate.build().equals(build) && attached) showTrust(candidate);
        stateListener.run();
    }

    static final String FIRST_INSTALL_NOTE = "First install: Toolkit downloads it and shows its signing certificate "
            + "for you to check before anything is installed.";
    static final String TRUST_TITLE = "Trust this publisher?", TRUST_ACCEPT = "Trust and continue";
    /**
     * Trusting a custom source's certificate now also lets Toolkit start and stop an installed build
     * signed with it (ShizukuStartSupport), so both places that accept a fingerprint say so.
     */
    static final String TRUST_START_NOTE = "With an auth key saved, Toolkit also sends Start and Stop to an installed "
            + "build signed with it.";

    /** "AB:CD:…" in four lines of eight pairs. Pure. */
    static String formatFingerprint(String hex) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i + 1 < hex.length(); i += 2) {
            if (i > 0) text.append(i % 16 == 0 ? "\n" : ":");
            text.append(hex.substring(i, i + 2).toUpperCase(java.util.Locale.ROOT));
        }
        return text.toString();
    }

    /**
     * Publishers often print the fingerprint as signing tools do, in lowercase without colons; the
     * question says that's the same number, starting as this one does. Pure.
     */
    static String plainFingerprintNote(String hex) {
        String start = (hex.length() > 8 ? hex.substring(0, 8) : hex).toLowerCase(java.util.Locale.ROOT);
        return "They may write it in lowercase without colons (" + start + "…); it's the same number. ";
    }

    /**
     * What the trust question says beside the fingerprint: a built-in build with the same certificate, and how
     * the installed Shizuku's certificate compares (a different one is removed first, after its own question). Pure.
     */
    static String trustNotes(String signer, String installedSigner) {
        StringBuilder notes = new StringBuilder();
        ShizukuBuildCatalog.Build builtIn = ShizukuBuildCatalog.bySigner(signer);
        if (builtIn != null)
            notes.append("This is the same certificate as ").append(builtIn.fullName()).append(" by ")
                    .append(builtIn.owner()).append(".\n\n");
        if (installedSigner != null && installedSigner.equals(signer))
            notes.append("Your installed Shizuku has this certificate.\n\n");
        else if (installedSigner != null)
            notes.append("Your installed Shizuku has a different certificate, so installing this one removes it first. "
                    + "Toolkit asks before it does.\n\n");
        return notes.toString();
    }

    private void showTrust(ShizukuBuildInstaller.TrustCandidate candidate) {
        if (trustDialog != null && trustDialog.isShowing()) return;
        ShizukuBuildCatalog.Build build = candidate.build();
        android.text.SpannableStringBuilder message = new android.text.SpannableStringBuilder();
        message.append(build.owner()).append("/").append(build.repo()).append(" · ")
                .append(candidate.release().tag()).append("\nShizuku ").append(candidate.versionName())
                .append("\n\nSigning certificate (SHA-256):\n");
        int start = message.length();
        message.append(formatFingerprint(candidate.signer()));
        message.setSpan(new android.text.style.TypefaceSpan("monospace"), start, message.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        message.setSpan(new ForegroundColorSpan(PodUi.TEXT), start, message.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        message.append("\n\n").append(trustNotes(candidate.signer(),
                ShizukuSigners.signer(ShizukuSigners.installed(getContext().getPackageManager()))));
        message.append("Compare it with the fingerprint the publisher lists, on their GitHub page or website. "
                + plainFingerprintNote(candidate.signer())
                + "If you trust it, Toolkit saves it and only installs this and later versions signed with the same "
                + "certificate. " + TRUST_START_NOTE + " Nothing is installed if you cancel.");
        trustDialog = ToolkitDialog.builder(getContext())
                .setTitle(TRUST_TITLE)
                .setMessage(message)
                .setPositiveButton(TRUST_ACCEPT, (dialog, which) -> trustAccepted(candidate))
                .setNegativeButton("Cancel", (dialog, which) -> installer.declineTrust())
                .create();
        trustDialog.setOnCancelListener(dialog -> installer.declineTrust());
        trustDialog.setCanceledOnTouchOutside(false);
        trustDialog.show();
    }

    /** Saves the trusted source, then goes on with the install the user started (Switch asks first, as usual). */
    private void trustAccepted(ShizukuBuildInstaller.TrustCandidate candidate) {
        installer.acceptTrust(candidate, trusted -> {
            if (trusted == null || !attached) { if (attached) refresh(); return; }
            selected = BUILDS.size();
            userChose = true;
            refresh();
            if (!trusted.equals(selectedBuild())) return;
            switch (shownOffer) {
                case INSTALL: case UPDATE: start(shownOffer); break;
                case SWITCH: case REPLACE: confirm(shownOffer); break;
                default: break;  // Up to date: the installed Shizuku already is this version.
            }
        });
    }

    private void bindDescription(ShizukuBuildCatalog.Build build) {
        boolean open = build.equals(expandedDescription);
        boolean recommended = build.equals(ShizukuBuildCatalog.NEXT);
        // "Why it's recommended" didn't say what "it" was.
        String about = recommended ? "Why this build is recommended" : "About this build";
        // Release notes and GitHub are always shown above, so the hint names only what the fold holds.
        descriptionHint.setText(about);
        descriptionHint.setVisibility(open ? INVISIBLE : VISIBLE);
        details.setContentDescription("Details, " + about.toLowerCase(java.util.Locale.ROOT)
                + (open ? ", expanded" : ", collapsed"));
        descriptionArrow.setExpanded(open);
        detailsBody.setVisibility(open ? VISIBLE : GONE);
        if (!open) {
            why.setVisibility(GONE);
            return;
        }
        // For the installed build, say what it accepts now (not what its name used to mean).
        String reason = ShizukuBuildCatalog.note(build,
                ShizukuSigners.matches(build, installedInfo) ? ShizukuStartSupport.of(getContext()) : null);
        String pairingNote = ShizukuBuildCatalog.notificationPairingNote(build);
        why.setText(pairingNote.isEmpty() ? reason : reason + "\n" + pairingNote);
        why.setVisibility(VISIBLE);
    }

    /** "Shizuku-Next · rushiranpise" over a smaller grey line: recommended, installed version or latest release. */
    private CharSequence label(ShizukuBuildCatalog.Build build, boolean recommended) {
        SpannableStringBuilder text = new SpannableStringBuilder(build.label());
        // The GitHub owner ("· thedjchi") in a lighter grey than the build's name, still full size.
        text.setSpan(new ForegroundColorSpan(Color.rgb(184, 193, 202)), build.name().length(), text.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        StringBuilder detail = new StringBuilder();
        if (recommended) detail.append("Recommended");
        if (ShizukuSigners.matches(build, installedInfo)) {
            append(detail, "Installed " + ShizukuBuildCatalog.versionText(installedVersion));
        } else {
            ShizukuReleaseClient.Release release = installer.release(build);
            append(detail, release == null ? "Not installed" : "Not installed · latest " + release.version());
        }
        text.append('\n');
        int start = text.length();
        text.append(detail);
        text.setSpan(new RelativeSizeSpan(0.86f), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new ForegroundColorSpan(PodUi.SECONDARY), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (recommended)
            text.setSpan(new ForegroundColorSpan(PodUi.SUCCESS), start, start + "Recommended".length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return text;
    }

    private static void append(StringBuilder text, String part) {
        if (text.length() > 0) text.append(" · ");
        text.append(part);
    }

    @android.annotation.SuppressLint("SetTextI18n") // Inline English copy follows the rest of the Shizuku chooser.
    private void editCustomSource() {
        if (installer.busy() || (sourceDialog != null && sourceDialog.isShowing())) return;
        Context context = getContext();
        ShizukuBuildCatalog.Build previous = customSource;
        LinearLayout fields = new LinearLayout(context);
        fields.setOrientation(VERTICAL);
        fields.setPadding(dp(18), dp(6), dp(18), dp(14));
        android.widget.EditText url = sourceField("GitHub repository URL", 180);
        url.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        if (previous != null) url.setText(previous.pageUrl());
        fields.addView(url, new LayoutParams(-1, -2));
        // A blank fingerprint no longer blocks installing: the first install asks to trust the APK's.
        TextView help = PodUi.readingText(context, "Optional: the publisher’s SHA-256 signing certificate fingerprint, "
                + "from a source you trust. Leave it blank and the first install shows the downloaded APK’s "
                + "certificate for you to check and trust. " + TRUST_START_NOTE, 13, PodUi.SECONDARY);
        LayoutParams helpParams = new LayoutParams(-1, -2);
        helpParams.topMargin = dp(10);
        fields.addView(help, helpParams);
        android.widget.EditText fingerprint = sourceField("Signing certificate fingerprint (optional)", 104);
        if (previous != null) fingerprint.setText(previous.signerSha256());
        fields.addView(fingerprint, new LayoutParams(-1, -2));
        TextView error = PodUi.readingText(context, "", 13, PodUi.WARNING);
        error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        fields.addView(error, new LayoutParams(-1, -2));
        ToolkitScrollView scroll = new ToolkitScrollView(context);
        scroll.setMaximumHeight(host.maxDialogHeight());
        scroll.addView(fields, new ScrollView.LayoutParams(-1, -2));
        android.app.AlertDialog.Builder builder = ToolkitDialog.builder(context)
                .setTitle(previous == null ? "Add custom GitHub source" : "Edit custom GitHub source")
                .setView(scroll).setNegativeButton("Cancel", null).setPositiveButton("Save", null);
        if (previous != null) builder.setNeutralButton("Remove source", (dialog, which) -> changeSource(previous, null));
        sourceDialog = builder.create();
        sourceDialog.show();
        sourceDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                ShizukuBuildCatalog.Build saved = CustomShizukuSource.parse(url.getText().toString(),
                        fingerprint.getText().toString());
                if (changeSource(previous, saved)) sourceDialog.dismiss();
                else error.setText("The source changed or an installation is in progress. Reopen this form and try again.");
            } catch (IllegalArgumentException invalid) {
                error.setText(invalid.getMessage());
            }
        });
    }

    private android.widget.EditText sourceField(String label, int limit) {
        android.widget.EditText field = new android.widget.EditText(getContext());
        field.setSingleLine(true);
        field.setHint(label);
        field.setContentDescription(label);
        field.setTextColor(PodUi.TEXT);
        field.setHintTextColor(PodUi.SECONDARY);
        field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(limit)});
        return field;
    }

    private boolean changeSource(ShizukuBuildCatalog.Build previous, ShizukuBuildCatalog.Build next) {
        if (installer.busy() || !java.util.Objects.equals(previous, CustomShizukuSource.load(getContext()))) return false;
        installer.forgetCustom(previous);
        CustomShizukuSource.save(getContext(), next);
        selected = next == null ? 0 : BUILDS.size();
        userChose = true;
        render();
        installer.check(selectedBuild(), next != null);
        return true;
    }

    private void start(ShizukuBuildCatalog.Offer offer) {
        ShizukuBuildCatalog.Build build = selectedBuild();
        ShizukuBuildCatalog.Route route = ShizukuBuildCatalog.route(offer,
                !build.custom() && host.helperReady(), !build.custom() && host.rootHelperReady());
        installer.start(host.activity(), build, offer, route, host.bridge());
    }

    /** Switching removes the installed build first: say what is lost and how it happens, then go on. */
    private void confirm(ShizukuBuildCatalog.Offer offer) {
        if (confirmDialog != null && confirmDialog.isShowing()) return;
        ShizukuBuildCatalog.Build build = selectedBuild();
        ShizukuReleaseClient.Release release = installer.release(build);
        if (release == null) return;
        String old = installedBuild == null ? "the installed Shizuku" : installedBuild.fullName();
        PackageInfo previous = ShizukuSigners.installed(getContext().getPackageManager());
        if (!ShizukuBuildInstaller.sameInstallation(installedInfo, previous)) { refresh(); return; }
        boolean root = !build.custom() && host.helperReady() && host.rootHelperReady();
        StringBuilder message = new StringBuilder();
        if (offer == ShizukuBuildCatalog.Offer.REPLACE)
            message.append("The installed Shizuku has a different signing certificate. ");
        message.append("Only one Shizuku can be installed, so ").append(old)
                .append(" is removed first, with its pairing, auth token, start settings and the apps you authorized.\n\n");
        message.append(root
                ? "Toolkit's Root access removes it and installs " + build.fullName() + " " + release.version() + " for you."
                : "Android asks you to remove it, then to install " + build.fullName() + " " + release.version() + ".");
        if (host.shizukuSelected())
            message.append("\n\nToolkit's Shizuku connection stops until you set up ").append(build.fullName())
                    .append(" and authorize Toolkit again.");
        message.append("\n\nAfterwards, open ").append(build.fullName())
                .append(", pair and start it, then authorize Toolkit.");
        if (ShizukuBuildCatalog.hasFeaturesPage(build))
            message.append(AppPreferences.hasStoredShizukuAuthKey(getContext())
                    ? " Toolkit deletes its saved auth key, so save the new one in Manage Shizuku."
                    : " If you use automation with an auth key, save the new key in Manage Shizuku.");
        confirmDialog = ToolkitDialog.builder(getContext())
                .setTitle(offer == ShizukuBuildCatalog.Offer.REPLACE ? "Replace Shizuku?" : "Switch to " + build.fullName() + "?")
                .setMessage(message.toString())
                .setPositiveButton("Remove and switch", (dialog, which) -> {
                    if (build.equals(selectedBuild()) && release.equals(installer.release(build))
                            && ShizukuBuildInstaller.sameInstallation(previous,
                            ShizukuSigners.installed(getContext().getPackageManager()))) start(offer);
                    else refresh();
                })
                .setNegativeButton("Cancel", null)
                .create();
        confirmDialog.show();
    }

    static final String KEY_GOES = "\n\nToolkit deletes its saved auth key too. A new installation makes a new key.";

    /** Say what is lost, then open Android's uninstall prompt (no Root or Shizuku needed). */
    private void confirmUninstall() {
        if ((confirmDialog != null && confirmDialog.isShowing()) || installedBuild == null) return;
        ShizukuBuildCatalog.Build build = installedBuild;
        PackageInfo previous = ShizukuSigners.installed(getContext().getPackageManager());
        if (!ShizukuBuildInstaller.sameInstallation(installedInfo, previous)) { refresh(); return; }
        StringBuilder message = new StringBuilder("Removes ").append(build.fullName())
                .append(" with its pairing, auth token, start settings and the apps you authorized. Android asks you to confirm.");
        if (AppPreferences.hasStoredShizukuAuthKey(getContext())) message.append(KEY_GOES);
        if (host.shizukuSelected())
            message.append("\n\nToolkit's Shizuku connection stops until you set up Shizuku again.");
        message.append("\n\nAfterwards, choose a build under Build and tap Install.");
        confirmDialog = ToolkitDialog.builder(getContext())
                .setTitle("Uninstall " + build.fullName() + "?")
                .setMessage(message.toString())
                .setPositiveButton("Uninstall", (dialog, which) -> {
                    if (ShizukuBuildInstaller.sameInstallation(previous,
                            ShizukuSigners.installed(getContext().getPackageManager()))) openUninstall(build);
                    else refresh();
                })
                .setNegativeButton("Cancel", null)
                .create();
        confirmDialog.show();
    }

    private TextView savedLink(String suffix, String tag) {
        TextView view = PodUi.readingText(getContext(), "", 13, PodUi.WARNING);
        String prefix = "Click here";
        SpannableStringBuilder text = new SpannableStringBuilder(prefix).append(suffix);
        text.setSpan(new ForegroundColorSpan(PodUi.CYAN), 0, prefix.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        view.setText(text);
        view.setTag(tag);
        view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        view.setFocusable(true);
        view.setMinimumHeight(dp(44));
        view.setVisibility(GONE);
        addView(view, new LayoutParams(-1, -2));
        PodUi.linkHover(view);
        return view;
    }

    private static String savedSlot(ShizukuBuildCatalog.Build build) {
        return build.custom() ? "custom" : build.id();
    }

    private void updateDeleteLink(TextView link, ShizukuApkStore.LocalCopy copy) {
        link.setVisibility(copy == null ? GONE : VISIBLE);
        link.setEnabled(!installer.busy());
        link.setAlpha(installer.busy() ? 0.5f : 1f);
    }

    private void confirmDelete(boolean orphan) {
        if (!attached || installer.busy() || (confirmDialog != null && confirmDialog.isShowing())) return;
        ShizukuBuildCatalog.Build build = selectedBuild();
        String slot = orphan ? "custom" : savedSlot(build);
        ShizukuApkStore.LocalCopy copy = installer.localCopy(slot);
        if (copy == null || (orphan && customSource != null)) return;
        String label = "custom".equals(slot) ? "Custom Shizuku build" : build.label();
        String size = android.text.format.Formatter.formatFileSize(getContext(), copy.bytes());
        confirmDialog = ToolkitDialog.builder(getContext())
                .setTitle("Delete saved APK?")
                .setMessage(label + " (" + size + ")\n\nThis removes the download from this Pod. "
                        + "Your installed Shizuku and its settings stay in place. "
                        + "Switching back to this build may require another download.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete APK", (dialog, which) -> {
                    if (!attached || !build.equals(selectedBuild()) || (orphan && customSource != null)) return;
                    installer.deleteLocalCopy(copy, message -> {
                        if (attached) android.widget.Toast.makeText(getContext(), message,
                                android.widget.Toast.LENGTH_SHORT).show();
                    });
                }).create();
        confirmDialog.show();
    }

    private void openUninstall(ShizukuBuildCatalog.Build build) {
        android.content.Intent prompt = new android.content.Intent(android.content.Intent.ACTION_DELETE,
                android.net.Uri.parse("package:" + ShizukuBuildCatalog.PACKAGE));
        try {
            Activity activity = host.activity();
            if (activity != null) activity.startActivity(prompt);
            else getContext().startActivity(prompt.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
            android.util.Log.i("INAIRShizukuBuilds", "Uninstall prompt opened build=" + build.id());
        } catch (RuntimeException unavailable) {
            String text = "Android's uninstall prompt didn't open. Remove Shizuku in Android's app settings.";
            status.setText(text);
            status.setTextColor(PodUi.WARNING);
        }
    }

    private void showNotes() {
        ShizukuBuildCatalog.Build build = selectedBuild();
        ShizukuReleaseClient.Release release = installer.release(build);
        if (release == null || (notesDialog != null && notesDialog.isShowing())) return;
        Context context = getContext();
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(VERTICAL);
        content.setPadding(dp(18), dp(4), dp(18), dp(12));
        String date = ShizukuReleaseClient.date(release.publishedAt());
        TextView meta = PodUi.readingText(context, build.owner() + "/" + build.repo()
                + (date.isEmpty() ? "" : " · released " + date), 12, PodUi.SECONDARY);
        content.addView(meta, new LayoutParams(-1, -2));
        TextView body = ReleaseNotesRenderer.view(context);
        ReleaseNotesRenderer.show(body, release.notesHtml(), release.notesText());
        LayoutParams bodyParams = new LayoutParams(-1, -2);
        bodyParams.topMargin = dp(10);
        content.addView(body, bodyParams);
        ToolkitScrollView scroll = new ToolkitScrollView(context);
        scroll.setPalette(Color.TRANSPARENT, PodUi.BORDER, PodUi.BLUE);
        scroll.setAdaptiveRailGutter(true);
        scroll.setMaximumHeight(host.maxDialogHeight());
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        notesDialog = ToolkitDialog.builder(context)
                .setTitle(build.fullName() + " " + release.version())
                .setView(scroll)
                .setPositiveButton("Done", null)
                .setNeutralButton("View on GitHub", (dialog, which) -> host.openPage(release.pageUrl()))
                .create();
        notesDialog.show();
    }

    /** Cyan medium text with the shared link chevron two spaces after it ("View on GitHub ›"). */
    private TextView chevronLink(String value) {
        TextView view = link(value, 13);
        view.setTextColor(PodUi.iconFeedbackTint(PodUi.CYAN));
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        android.graphics.drawable.Drawable chevron = getContext().getDrawable(R.drawable.ic_link_chevron);
        if (chevron != null) {
            chevron = chevron.mutate();
            chevron.setBounds(0, 0, dp(8), dp(12));
            chevron.setTintList(view.getTextColors());
            view.setCompoundDrawablesRelative(null, null, chevron, null);
            view.setCompoundDrawablePadding(Math.round(view.getPaint().measureText("  ")));
        }
        return view;
    }

    /**
     * Release notes at the left, View on GitHub at the right and, for a custom source, Edit source centred
     * between them; Edit source drops to its own centred line below when it would come within 12 units of either.
     * Children keep their margins (link hover pulls them outward), so the text stays where it was.
     */
    static final class LinksRow extends android.view.ViewGroup {
        private final int gap;
        private View left, middle, right;
        private boolean stacked, separateEnds;

        LinksRow(Context context) {
            super(context);
            gap = PodUi.dp(context, 12);
            setClipChildren(false);
            setClipToPadding(false);
        }

        void links(View start, View centre, View end) { left = start; middle = centre; right = end; requestLayout(); }

        /** Edit source is on its own line (the three didn't fit in one row). */
        boolean stacked() { return stacked; }

        private static boolean shown(View view) { return view != null && view.getVisibility() != GONE; }

        private static int footprint(View view) {
            MarginLayoutParams edges = (MarginLayoutParams) view.getLayoutParams();
            return view.getMeasuredWidth() + edges.getMarginStart() + edges.getMarginEnd();
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            int row = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                if (!shown(child)) continue;
                measureChildWithMargins(child, MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST), 0,
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), 0);
                if (child != middle) row = Math.max(row, child.getMeasuredHeight());
            }
            separateEnds = shown(left) && shown(right) && footprint(left) + gap + footprint(right) > width;
            if (separateEnds) {
                stacked = shown(middle);
                int total = left.getMeasuredHeight() + right.getMeasuredHeight()
                        + (stacked ? middle.getMeasuredHeight() : 0);
                setMeasuredDimension(width, resolveSize(total, heightSpec));
                return;
            }
            stacked = false;
            int height = row;
            if (shown(middle)) {
                int half = footprint(middle) / 2, centre = width / 2;
                int leftEnd = shown(left) ? footprint(left) : 0;
                int rightStart = shown(right) ? width - footprint(right) : width;
                stacked = centre - half < leftEnd + gap || centre + half > rightStart - gap;
                height = stacked ? row + middle.getMeasuredHeight() : Math.max(row, middle.getMeasuredHeight());
            }
            setMeasuredDimension(width, resolveSize(height, heightSpec));
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int width = r - l;
            int row = 0;
            if (separateEnds) {
                int y = 0;
                for (int i = 0; i < 3; i++) {
                    View child = i == 0 ? left : i == 1 ? middle : right;
                    if (!shown(child)) continue;
                    int x = (width - child.getMeasuredWidth()) / 2;
                    child.layout(x, y, x + child.getMeasuredWidth(), y + child.getMeasuredHeight());
                    y += child.getMeasuredHeight();
                }
                return;
            }
            if (shown(left)) row = left.getMeasuredHeight();
            if (shown(right)) row = Math.max(row, right.getMeasuredHeight());
            if (!stacked && shown(middle)) row = Math.max(row, middle.getMeasuredHeight());
            if (shown(left)) {
                MarginLayoutParams edges = (MarginLayoutParams) left.getLayoutParams();
                int x = edges.getMarginStart(), y = (row - left.getMeasuredHeight()) / 2;
                left.layout(x, y, x + left.getMeasuredWidth(), y + left.getMeasuredHeight());
            }
            if (shown(right)) {
                MarginLayoutParams edges = (MarginLayoutParams) right.getLayoutParams();
                int x = width - edges.getMarginEnd() - right.getMeasuredWidth(), y = (row - right.getMeasuredHeight()) / 2;
                right.layout(x, y, x + right.getMeasuredWidth(), y + right.getMeasuredHeight());
            }
            if (shown(middle)) {
                int x = (width - middle.getMeasuredWidth()) / 2;
                int y = stacked ? row : (row - middle.getMeasuredHeight()) / 2;
                middle.layout(x, y, x + middle.getMeasuredWidth(), y + middle.getMeasuredHeight());
            }
        }

        @Override protected LayoutParams generateDefaultLayoutParams() { return new MarginLayoutParams(-2, -2); }
        @Override public LayoutParams generateLayoutParams(android.util.AttributeSet attrs) {
            return new MarginLayoutParams(getContext(), attrs);
        }
        @Override protected LayoutParams generateLayoutParams(LayoutParams params) { return new MarginLayoutParams(params); }
        @Override protected boolean checkLayoutParams(LayoutParams params) { return params instanceof MarginLayoutParams; }
    }

    private TextView link(String value, float size) {
        TextView view = PodUi.readingText(getContext(), value, size, PodUi.TEXT);
        view.setClickable(true);
        view.setFocusable(true);
        view.setMaxLines(1);
        view.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return view;
    }

    // One animator for the chooser's whole life, so stopping it always stops the spin that is showing (the icon
    // was seen spinning on the Pod for a minute after its check had finished; a replaced animator nothing pointed to
    // anymore could cause that, so there is only ever one).
    private void startSpin() {
        if (spin == null) {
            spin = ObjectAnimator.ofFloat(check, View.ROTATION, 0f, 360f);
            spin.setDuration(900L);
            spin.setRepeatCount(ObjectAnimator.INFINITE);
            spin.setInterpolator(new LinearInterpolator());
        }
        if (spin.isStarted()) return;
        check.setImageTintList(PodUi.iconFeedbackTint(PodUi.VIOLET));
        spin.start();
    }

    private void stopSpin() {
        if (spin != null) spin.cancel();
        check.setRotation(0f);
        check.setImageTintList(PodUi.iconFeedbackTint(PodUi.CYAN));
    }

    /**
     * Coming back to the controls (for example from Android's uninstall prompt) re-reads the installed Shizuku and
     * redraws, so the icon always matches whether a check is running and Install shows after an uninstall.
     */
    @Override public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (hasWindowFocus && attached) refresh();
    }

    private int dp(float value) { return PodUi.dp(getContext(), value); }
}
