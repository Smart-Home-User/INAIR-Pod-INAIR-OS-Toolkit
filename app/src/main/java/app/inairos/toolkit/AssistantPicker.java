package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.provider.Settings;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.StateListDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.TypefaceSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

/** Shared provider chooser; role and Secure-setting readback remain authoritative. */
final class AssistantPicker {
    private static final int FOCUS = Color.rgb(120, 176, 255);
    private static final int ACCENT_TEXT = Color.rgb(140, 184, 255);
    private static final int CHOICE_TEXT = Color.rgb(220, 225, 233);
    private static final int MAX_WIDTH_DP = 480;
    private static final int WINDOW_MARGIN_DP = 16;
    static final String SHORTCUT_TITLE = AppPreferences.ShortcutAction.SYSTEM_ASSISTANT.label
            + " for this shortcut";
    /** Section headings, in {@link AssistantChoices.Section} order. */
    static final String[] SECTION_TITLES = {"Starts voice, video, or screen share", "AI apps \u00b7 opens the app",
            "Other assistant apps"};

    /** Chooses a target for one shortcut without changing Android's global assistant role. */
    static void showShortcutChoice(Activity activity, boolean standalone,
            String selectedPackage, Consumer<String> onChosen) {
        PackageManager pm = activity.getPackageManager();
        String rolePackage = currentPackage(activity);
        String selected = selectedPackage == null ? "" : selectedPackage;
        TreeMap<String,String> providers = providers(pm);
        // Known voice-link and AI apps join even if they don't register as assistants; only
        // installed ones show.
        for (String pkg : AssistantChoices.AI_APPS)
            if (pm.getLaunchIntentForPackage(pkg) != null) providers.put(pkg, label(pm, pkg));
        if (pm.getLaunchIntentForPackage(AssistantChoices.CHATGPT) != null)
            providers.put(AssistantChoices.CHATGPT, label(pm, AssistantChoices.CHATGPT));
        if (!rolePackage.isEmpty()) providers.put(rolePackage, label(pm, rolePackage));
        boolean liveSelected = AssistantChoices.isLive(selected);
        if (!selected.isEmpty() && !liveSelected) providers.put(selected, label(pm, selected));
        // Gemini Live and Grok Live are one row each (shown when the app is installed) that opens
        // its three modes: voice, video and screen share. The row's key is the voice choice.
        for (String app : LIVE_APPS) {
            if (pm.getLaunchIntentForPackage(app) != null || providers.containsKey(app)
                    || (liveSelected && AssistantChoices.appPackage(selected).equals(app)))
                providers.put(app, AssistantChoices.liveTitle(app));
        }
        ArrayList<String> packages = new ArrayList<>(providers.keySet());
        packages.sort((a,b) -> sortKey(providers, a).compareToIgnoreCase(sortKey(providers, b)));
        String currentLabel = rolePackage.isEmpty() ? "None or not reported"
                : providers.get(rolePackage);
        AlertDialog dialog = new AlertDialog.Builder(activity).create();
        if (dialog.getWindow() != null)
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        boolean[] done = new boolean[1];
        dialog.setOnDismissListener(ignored -> done[0] = true);
        dialog.setView(content(activity, pm, standalone, selected, currentLabel,
                providers, packages, pkg -> {
                    if (done[0] || !dialog.isShowing()) return;
                    done[0] = true;
                    dialog.dismiss();
                    onChosen.accept(pkg);
                }, () -> {
                    if (done[0] || !dialog.isShowing()) return;
                    done[0] = true;
                    dialog.dismiss();
                    openSettings(activity);
                }, dialog::dismiss, true), 0, 0, 0, 0);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setTitle(SHORTCUT_TITLE);
            dialog.getWindow().setLayout(dialogWidth(activity), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    private static TreeMap<String,String> providers(PackageManager pm) {
        TreeMap<String,String> providers = new TreeMap<>();
        for (ResolveInfo info : pm.queryIntentServices(
                new Intent("android.service.voice.VoiceInteractionService"), PackageManager.MATCH_ALL)) {
            if (info.serviceInfo != null)
                providers.put(info.serviceInfo.packageName, label(pm, info.serviceInfo.packageName));
        }
        for (ResolveInfo info : pm.queryIntentActivities(
                new Intent(Intent.ACTION_ASSIST), PackageManager.MATCH_ALL)) {
            if (info.activityInfo != null) {
                String pkg = info.activityInfo.packageName;
                providers.putIfAbsent(pkg, label(pm, pkg));
            }
        }
        return providers;
    }

    static void show(Activity activity, boolean standalone, Consumer<Boolean> onChosen) {
        PackageManager pm = activity.getPackageManager();
        String current = currentPackage(activity);
        TreeMap<String,String> providers = providers(pm);
        if (!current.isEmpty()) providers.put(current, label(pm,current));
        final String selected = current;
        ArrayList<String> packages = new ArrayList<>(providers.keySet());
        packages.sort((a,b) -> a.equals(b) ? 0 : a.equals(selected) ? -1 : b.equals(selected) ? 1 : providers.get(a).compareToIgnoreCase(providers.get(b)));
        String currentLabel = selected.isEmpty() ? "None or not reported" : providers.get(selected);
        AlertDialog dialog = new AlertDialog.Builder(activity).create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        boolean[] done = new boolean[1];
        dialog.setOnDismissListener(ignored -> done[0] = true);
        dialog.setView(content(activity, pm, standalone, selected, currentLabel, providers, packages,
                pkg -> {
                    if (done[0] || !dialog.isShowing()) return;
                    done[0] = true;
                    dialog.dismiss();
                    if (!pkg.isEmpty() && pkg.equals(selected)) { onChosen.accept(false); return; }
                    PrivilegeBridge.get(activity).selectAndroidAssistant(pkg, result -> {
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        if ("applied".equals(result)) onChosen.accept(pkg.isEmpty());
                        else if ("unavailable".equals(result) || "rejected".equals(result))
                            confirmChange(activity, pkg.isEmpty() ? "None" : providers.get(pkg),
                                    pkg.isEmpty(), onChosen);
                        else if ("busy".equals(result)) Toast.makeText(activity,
                                "Assistant change already in progress", Toast.LENGTH_SHORT).show();
                        else Toast.makeText(activity,
                                "Assistant change unconfirmed. Check Android settings.", Toast.LENGTH_LONG).show();
                    });
                },
                () -> {
                    if (done[0] || !dialog.isShowing()) return;
                    done[0] = true;
                    dialog.dismiss();
                    openSettings(activity);
                },
                dialog::dismiss), 0, 0, 0, 0);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setTitle("Voice Assistant");
            dialog.getWindow().setLayout(dialogWidth(activity), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    private static String currentPackage(Activity activity) {
        for (String key : new String[]{"voice_interaction_service", "assistant"}) {
            String value = Settings.Secure.getString(activity.getContentResolver(), key);
            ComponentName component = value == null ? null : ComponentName.unflattenFromString(value);
            if (component != null) return component.getPackageName();
        }
        return "";
    }

    /** Explicit fallback when the selected privilege helper cannot change the role. */
    private static void confirmChange(Activity activity, String label, boolean none,
            Consumer<Boolean> onChosen) {
        AlertDialog dialog = new AlertDialog.Builder(activity).create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        boolean[] done = new boolean[1];
        dialog.setOnDismissListener(ignored -> done[0] = true);
        Card card = new Card(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(activity, 20), dp(activity, 18), dp(activity, 20), dp(activity, 16));
        card.setBackground(PodUi.roundRect(PodUi.DIALOG_FILL, PodUi.PAGE_CARD_BORDER, 20, activity));
        TextView heading = PodUi.readingText(activity, "Change Android assistant", 19f, PodUi.TEXT);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        ViewCompat.setAccessibilityHeading(heading, true);
        card.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        ToolkitScrollView scroll = new ToolkitScrollView(activity);
        scroll.setAdaptiveRailGutter(true);
        scroll.setPalette(PodUi.SURFACE_RAISED, PodUi.BORDER, PodUi.BLUE);
        scroll.setTopEdgeDivider(true, 0, 0, Color.rgb(52, 52, 57));
        scroll.setHorizontalScrollBarEnabled(false);
        TextView message = PodUi.readingText(activity, none
                ? "Choose the blocking action for this shortcut, then choose None in Android settings. "
                        + "The Android choice affects every Voice Assistant shortcut."
                : "Map this shortcut to Voice Assistant, then choose " + label
                        + " in Android settings. Android's choice affects every Voice Assistant shortcut.",
                14f, CHOICE_TEXT);
        message.setLineSpacing(dp(activity, 2), 1f);
        scroll.addView(message, new android.widget.FrameLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(-1, 0, 1f);
        scrollParams.topMargin = dp(activity, 10);
        card.addView(scroll, scrollParams);
        LinearLayout.LayoutParams footerParams = new LinearLayout.LayoutParams(-1, -2);
        footerParams.topMargin = dp(activity, 16);
        card.addView(footer(activity, dialog::dismiss, () -> {
            if (done[0] || !dialog.isShowing()) return;
            done[0] = true;
            dialog.dismiss();
            onChosen.accept(none);
            openSettings(activity);
        }), footerParams);
        dialog.setView(card, 0, 0, 0, 0);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setTitle("Change Android assistant");
            dialog.getWindow().setLayout(dialogWidth(activity), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    static View content(Activity context, PackageManager pm, boolean standalone,
            String selected, String currentLabel, Map<String,String> providers,
            List<String> packages, Consumer<String> choose, Runnable settings, Runnable cancel) {
        return content(context, pm, standalone, selected, currentLabel, providers,
                packages, choose, settings, cancel, false);
    }

    /** The per-shortcut chooser card, grouped into sections. */
    static View shortcutContent(Activity context, PackageManager pm, boolean standalone,
            String selected, String currentLabel, Map<String,String> providers,
            List<String> packages, Consumer<String> choose, Runnable settings, Runnable cancel) {
        return content(context, pm, standalone, selected, currentLabel, providers,
                packages, choose, settings, cancel, true);
    }

    private static View content(Activity context, PackageManager pm, boolean standalone,
            String selected, String currentLabel, Map<String,String> providers,
            List<String> packages, Consumer<String> choose, Runnable settings, Runnable cancel,
            boolean shortcutMode) {
        Card card = new Card(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(context, 14), dp(context, 18), dp(context, 14), dp(context, 14));
        card.setBackground(PodUi.roundRect(PodUi.DIALOG_FILL, PodUi.PAGE_CARD_BORDER, 20, context));

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(context, 6), 0, dp(context, 6), 0);
        TextView heading = PodUi.readingText(context, shortcutMode
                ? SHORTCUT_TITLE : "Voice Assistant", 19f, PodUi.TEXT);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        ViewCompat.setAccessibilityHeading(heading, true);
        LinearLayout titleRow = new LinearLayout(context);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(heading, new LinearLayout.LayoutParams(0, -2, 1f));
        if (shortcutMode) {
            // A "?" beside the title (not inside a row) so it can't be mistaken for a choice.
            View help = new WidgetHelpIcon(context);
            help.setContentDescription("AI & Voice Assistant help");
            help.setTooltipText("Help");
            help.setOnClickListener(view -> showChooserHelp(context));
            titleRow.addView(help, new LinearLayout.LayoutParams(dp(context, 44), dp(context, 44)));
        }
        header.addView(titleRow, new LinearLayout.LayoutParams(-1, -2));

        String lead = "Current Android assistant: ";
        SpannableStringBuilder statusText = new SpannableStringBuilder(lead + currentLabel);
        statusText.setSpan(new ForegroundColorSpan(selected.isEmpty() ? CHOICE_TEXT : PodUi.TEXT),
                lead.length(), statusText.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (!selected.isEmpty()) {
            statusText.setSpan(new TypefaceSpan("sans-serif-medium"), lead.length(), statusText.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        TextView status = PodUi.readingText(context, "", 14f, PodUi.SECONDARY);
        status.setText(statusText);
        if (shortcutMode) {
            // Android's own default is changed in Android settings: a small link beside it, since
            // this chooser only picks what one shortcut opens.
            LinearLayout statusRow = new LinearLayout(context);
            statusRow.setOrientation(LinearLayout.HORIZONTAL);
            statusRow.setGravity(Gravity.CENTER_VERTICAL);
            statusRow.addView(status, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView change = changeLink(context);
            change.setOnClickListener(view -> { if (settings != null) settings.run(); });
            LinearLayout.LayoutParams changeParams = new LinearLayout.LayoutParams(-2, dp(context, 40));
            changeParams.setMarginStart(dp(context, 8));
            statusRow.addView(change, changeParams);
            header.addView(statusRow, new LinearLayout.LayoutParams(-1, -2));
        } else {
            LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(-1, -2);
            statusParams.topMargin = dp(context, 4);
            header.addView(status, statusParams);
        }

        TextView note = PodUi.readingText(context, shortcutMode
                ? "Choose separately for this shortcut. Android's default assistant isn't changed."
                : "All Voice Assistant shortcuts use Android's selected assistant."
                        + " None clears that system-wide selection.",
                13f, CHOICE_TEXT);
        note.setLineSpacing(dp(context, 2), 1f);
        LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(-1, -2);
        noteParams.topMargin = dp(context, shortcutMode ? 0 : 3);
        header.addView(note, noteParams);
        card.addView(header, new LinearLayout.LayoutParams(-1, -2));

        // Short windows keep the caveat inside the list so the rows and footer keep their room.
        boolean shortWindow = windowSize(context)[1] < dp(context, 520);
        TextView warning = PodUi.readingText(context, shortcutMode
                ? (standalone ? "The selected app opens on the Pod screen."
                    : "The selected app opens on the external display.")
                : standalone
                ? "Opening a third-party assistant on the Pod screen is not yet verified. INAIR’s default button behavior remains separate."
                : "Selecting an assistant does not guarantee it can open on this display.",
                13f, PodUi.WARNING);
        warning.setLineSpacing(dp(context, 2), 1f);
        warning.setPadding(dp(context, 12), dp(context, 9), dp(context, 12), dp(context, 9));
        warning.setBackground(PodUi.roundRect(Color.rgb(46, 40, 26), Color.rgb(104, 86, 44), 12, context));
        if (!shortWindow) {
            LinearLayout.LayoutParams warningParams = new LinearLayout.LayoutParams(-1, -2);
            warningParams.topMargin = dp(context, 12);
            card.addView(warning, warningParams);
        }

        ToolkitScrollView scroll = new ToolkitScrollView(context);
        scroll.setAdaptiveRailGutter(true);
        scroll.setPalette(PodUi.SURFACE_RAISED, PodUi.BORDER, PodUi.BLUE);
        scroll.setTopEdgeDivider(true, 0, 0, Color.rgb(52, 52, 57));
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, dp(context, 2), 0, dp(context, 2));
        if (shortWindow) {
            LinearLayout.LayoutParams warningParams = new LinearLayout.LayoutParams(-1, -2);
            warningParams.bottomMargin = dp(context, 8);
            list.addView(warning, warningParams);
        }
        // The shortcut chooser stages a tap (the check moves, the chooser stays open) and Done
        // returns it; the Android-default chooser still applies a tap straight away.
        String[] staged = {selected};
        List<Runnable> refreshers = new ArrayList<>();
        Consumer<String> tap = !shortcutMode ? choose : pkg -> {
            staged[0] = pkg;
            for (Runnable refresh : refreshers) refresh.run();
        };
        LinearLayout.LayoutParams noneParams = new LinearLayout.LayoutParams(-1, -2);
        ChoiceRow none = row(context, pm, "", shortcutMode ? "Use Android default" : "None",
                shortcutMode && selected.isEmpty(), tap, shortcutMode);
        refreshers.add(() -> none.setCurrent(staged[0].isEmpty(), null));
        list.addView(none.row, noneParams);
        if (shortcutMode) {
            // Voice activity, then AI apps, then other assistant apps; empty sections are left out.
            AssistantChoices.Section[] sections = AssistantChoices.Section.values();
            for (int section = 0; section < sections.length; section++) {
                List<String> group = AssistantChoices.in(sections[section], packages);
                if (group.isEmpty()) continue;
                TextView title = PodUi.readingText(context, SECTION_TITLES[section], 13f, PodUi.SECONDARY);
                title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                title.setTag("assistant-section-" + sections[section].name());
                title.setPadding(dp(context, 6), 0, dp(context, 6), 0);
                ViewCompat.setAccessibilityHeading(title, true);
                LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-1, -2);
                titleParams.topMargin = dp(context, 16);
                list.addView(title, titleParams);
                for (String pkg : group) {
                    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
                    params.topMargin = dp(context, 6);
                    if (LIVE_APPS.contains(pkg)) {
                        list.addView(liveRow(context, pm, pkg, staged, tap, refreshers), params);
                        continue;
                    }
                    ChoiceRow choice = row(context, pm, pkg, providers.get(pkg), pkg.equals(selected),
                            tap, true);
                    refreshers.add(() -> choice.setCurrent(pkg.equals(staged[0]), null));
                    list.addView(choice.row, params);
                }
            }
        } else {
            for (int index = 0; index < packages.size(); index++) {
                String pkg = packages.get(index);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
                params.topMargin = dp(context, 6);
                list.addView(row(context, pm, pkg, providers.get(pkg), pkg.equals(selected),
                        choose, false).row, params);
            }
        }
        if (packages.isEmpty()) {
            LinearLayout empty = new LinearLayout(context);
            empty.setOrientation(LinearLayout.VERTICAL);
            empty.setPadding(dp(context, 16), dp(context, 16), dp(context, 16), dp(context, 16));
            empty.setBackground(PodUi.roundRect(PodUi.CONTROL_FILL, PodUi.CONTROL_BORDER, 12, context));
            empty.addView(PodUi.readingText(context, "No voice-assistant apps found.", 15f, CHOICE_TEXT),
                    new LinearLayout.LayoutParams(-1, -2));
            TextView hint = PodUi.readingText(context,
                    "Open Android settings to check or choose an assistant.", 13f, PodUi.SECONDARY);
            LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(-1, -2);
            hintParams.topMargin = dp(context, 4);
            empty.addView(hint, hintParams);
            list.addView(empty, new LinearLayout.LayoutParams(-1, -2));
        }
        scroll.addView(list, new android.widget.FrameLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(-1, 0, 1f);
        scrollParams.topMargin = dp(context, 12);
        scrollParams.bottomMargin = dp(context, 6);
        card.addView(scroll, scrollParams);

        View divider = new View(context);
        divider.setBackgroundColor(Color.rgb(52, 52, 57));
        divider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(-1, dp(context, 1));
        dividerParams.topMargin = dp(context, 12);
        dividerParams.setMarginStart(dp(context, 6));
        dividerParams.setMarginEnd(dp(context, 6));
        card.addView(divider, dividerParams);

        LinearLayout.LayoutParams footerParams = new LinearLayout.LayoutParams(-1, -2);
        footerParams.topMargin = dp(context, 12);
        card.addView(shortcutMode
                ? footer(context, cancel, () -> choose.accept(staged[0]), "Done",
                        "Done, use the selected choice for this shortcut")
                : footer(context, cancel, settings), footerParams);
        return card;
    }

    /** Small cyan link to Android's assistant settings; a 40-unit target with a compact pill. */
    private static TextView changeLink(Context context) {
        TextView change = PodUi.readingText(context, "Change", 13f, PodUi.CYAN);
        change.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        change.setTextColor(PodUi.linkText());
        change.setGravity(Gravity.CENTER);
        change.setClickable(true);
        change.setFocusable(true);
        change.setTag("assistant-change-default");
        change.setContentDescription("Change Android's default assistant in Android settings");
        // Compact highlight first: an inset background replaces padding.
        change.setBackground(PodUi.compactLinkStates(context));
        change.setPadding(dp(context, 9), 0, dp(context, 9), 0);
        change.setMinWidth(dp(context, 44));
        return change;
    }

    private static LinearLayout footer(Context context, Runnable cancel, Runnable settings) {
        return footer(context, cancel, settings, "Open Android settings", "Open Android assistant settings");
    }

    /** Cancel and a primary action, side by side, stacked when the dialog is very narrow. */
    private static LinearLayout footer(Context context, Runnable cancel, Runnable primary,
            String primaryLabel, String primaryDescription) {
        boolean stacked = dialogWidth(context) < dp(context, 360);
        Button cancelButton = PodUi.button(context, "Cancel", false);
        Button primaryButton = PodUi.button(context, primaryLabel, true);
        primaryButton.setContentDescription(primaryDescription);
        for (Button button : new Button[]{cancelButton, primaryButton}) {
            button.setMinHeight(dp(context, 48));
            button.setMinimumHeight(dp(context, 48));
            button.setStateListAnimator(null);
            button.setElevation(0f);
            button.setDefaultFocusHighlightEnabled(false);
        }
        cancelButton.setOnClickListener(view -> { if (cancel != null) cancel.run(); });
        primaryButton.setOnClickListener(view -> { if (primary != null) primary.run(); });
        LinearLayout footer = new LinearLayout(context);
        footer.setOrientation(stacked ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        footer.setPadding(dp(context, 6), 0, dp(context, 6), 0);
        LinearLayout.LayoutParams first = stacked ? new LinearLayout.LayoutParams(-1, -2)
                : new LinearLayout.LayoutParams(0, -2, 1f);
        LinearLayout.LayoutParams second = stacked ? new LinearLayout.LayoutParams(-1, -2)
                : new LinearLayout.LayoutParams(0, -2, 1f);
        if (stacked) second.topMargin = dp(context, 10);
        else second.setMarginStart(dp(context, 10));
        footer.addView(stacked ? primaryButton : cancelButton, first);
        footer.addView(stacked ? cancelButton : primaryButton, second);
        return footer;
    }

    /** One chooser row; its selected look can change while the chooser stays open. */
    private static final class ChoiceRow {
        final String pkg, label;
        final boolean shortcutMode;
        final LinearLayout row;
        final TextView name, badge;
        final Mark mark;

        ChoiceRow(String pkg, String label, boolean shortcutMode, LinearLayout row,
                TextView name, TextView badge, Mark mark) {
            this.pkg = pkg;
            this.label = label;
            this.shortcutMode = shortcutMode;
            this.row = row;
            this.name = name;
            this.badge = badge;
            this.mark = mark;
        }

        /** Selected look, badge and spoken state; a null badge uses the usual wording. */
        void setCurrent(boolean current, String badgeText) {
            row.setSelected(current);
            name.setTextColor(current ? PodUi.TEXT : CHOICE_TEXT);
            name.setTypeface(Typeface.create(current ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
            badge.setText(badgeText != null ? badgeText : shortcutMode
                    ? "Selected for this shortcut" : "Current Android assistant");
            badge.setVisibility(current ? View.VISIBLE : View.GONE);
            mark.setCurrent(current);
            row.setContentDescription(shortcutMode
                    ? label + opens(pkg)
                            + (current ? ", selected for this shortcut" : ", choose for this shortcut")
                    : pkg.isEmpty() ? "None, clear Android assistant"
                    : label + (current ? ", current Android assistant" : ", choose Android assistant"));
        }
    }

    private static ChoiceRow row(Context context, PackageManager pm, String pkg, String label,
            boolean current, Consumer<String> choose, boolean shortcutMode) {
        return row(context, pm, pkg, label, current, choose, shortcutMode, null, false);
    }

    private static ChoiceRow row(Context context, PackageManager pm, String pkg, String label,
            boolean current, Consumer<String> choose, boolean shortcutMode, String badgeText,
            boolean expands) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(context, 56));
        row.setPadding(dp(context, 12), dp(context, 8), dp(context, 12), dp(context, 8));
        row.setClickable(true);
        row.setFocusable(true);
        row.setDefaultFocusHighlightEnabled(false);
        row.setBackground(rowBackground(context));

        ImageView icon = new ImageView(context);
        Drawable drawable;
        try { drawable = pkg.isEmpty() ? context.getDrawable(shortcutMode
                    ? android.R.drawable.ic_menu_manage
                    : android.R.drawable.ic_menu_close_clear_cancel)
                : pm.getApplicationIcon(AssistantChoices.appPackage(pkg)); }
        catch (PackageManager.NameNotFoundException missing) { drawable = pm.getDefaultActivityIcon(); }
        icon.setImageDrawable(drawable);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        float radius = dp(context, 9);
        icon.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
        icon.setClipToOutline(true);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(icon, new LinearLayout.LayoutParams(dp(context, 36), dp(context, 36)));

        LinearLayout text = new LinearLayout(context);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        TextView name = PodUi.readingText(context, label, 15f, CHOICE_TEXT);
        name.setLineSpacing(dp(context, 2), 1f);
        text.addView(name, new LinearLayout.LayoutParams(-1, -2));
        TextView badge = PodUi.readingText(context, "", 12f, ACCENT_TEXT);
        LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(-1, -2);
        badgeParams.topMargin = dp(context, 2);
        text.addView(badge, badgeParams);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(0, -2, 1f);
        textParams.setMarginStart(dp(context, 12));
        row.addView(text, textParams);

        Mark mark = new Mark(context, expands);
        LinearLayout.LayoutParams markParams = new LinearLayout.LayoutParams(dp(context, 22), dp(context, 22));
        markParams.setMarginStart(dp(context, 12));
        row.addView(mark, markParams);

        ViewCompat.setAccessibilityDelegate(row, new AccessibilityDelegateCompat() {
            @Override public void onInitializeAccessibilityNodeInfo(View host,
                    AccessibilityNodeInfoCompat info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName("android.widget.Button");
                info.setSelected(host.isSelected());
            }
        });
        row.setOnClickListener(view -> choose.accept(pkg));
        ChoiceRow choice = new ChoiceRow(pkg, label, shortcutMode, row, name, badge, mark);
        choice.setCurrent(current, badgeText);
        return choice;
    }

    /** What a shortcut choice opens, for screen readers. */
    private static String opens(String pkg) {
        if (pkg.isEmpty()) return "";
        AssistantChoices.LiveMode live = AssistantChoices.liveMode(pkg);
        if (live != null) return ", opens " + AssistantChoices.liveTitle(pkg) + switch (live) {
            case VOICE -> "";
            case VIDEO -> " with the camera";
            case SCREEN_SHARE -> " with screen share";
        };
        return switch (AssistantChoices.section(pkg)) {
            case VOICE -> ", starts voice";
            case AI_APP -> ", opens the app";
            case OTHER -> ", opens its assistant screen";
        };
    }

    /** Apps with a live row, by the voice choice that keys the row. */
    private static final List<String> LIVE_APPS = List.of(AssistantChoices.GEMINI, AssistantChoices.GROK);

    /**
     * Gemini Live / Grok Live: one row that opens its three modes and what to know about them,
     * rather than three rows or another popup. A saved mode keeps it open. Mode taps stage the
     * choice like any other row; staged holds the chooser's current choice.
     */
    private static View liveRow(Context context, PackageManager pm, String app, String[] staged,
            Consumer<String> tap, List<Runnable> refreshers) {
        boolean gemini = AssistantChoices.GEMINI.equals(app);
        List<String> choices = gemini ? AssistantChoices.GEMINI_LIVE : AssistantChoices.GROK_LIVE;
        String title = AssistantChoices.liveTitle(app);
        String key = gemini ? "assistant-gemini-live" : "assistant-grok-live";
        String[] names = AssistantChoices.LIVE_MODE_NAMES;
        int saved = choices.indexOf(staged[0]);
        LinearLayout group = new LinearLayout(context);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setTag(key);
        ChoiceRow header = row(context, pm, app, title, false, tap, true, null, true);
        group.addView(header.row, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout details = new LinearLayout(context);
        details.setOrientation(LinearLayout.VERTICAL);
        details.setTag(key + "-modes");
        details.setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 12));
        details.setBackground(PodUi.roundRect(Color.rgb(30, 32, 37), PodUi.CONTROL_BORDER, 14, context, 1));
        boolean stacked = dialogWidth(context) < dp(context, 380);
        LinearLayout modes = new LinearLayout(context);
        modes.setOrientation(stacked ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        Button[] modeButtons = new Button[choices.size()];
        for (int i = 0; i < choices.size(); i++) {
            String id = choices.get(i);
            Button mode = PodUi.button(context, names[i], false);
            mode.setMinHeight(dp(context, 48));
            mode.setMinimumHeight(dp(context, 48));
            mode.setStateListAnimator(null);
            mode.setElevation(0f);
            mode.setOnClickListener(view -> tap.accept(id));
            modeButtons[i] = mode;
            LinearLayout.LayoutParams params = stacked ? new LinearLayout.LayoutParams(-1, -2)
                    : new LinearLayout.LayoutParams(0, -2, 1f);
            if (i > 0) {
                if (stacked) params.topMargin = dp(context, 8);
                else params.setMarginStart(dp(context, 8));
            }
            modes.addView(mode, params);
        }
        details.addView(modes, new LinearLayout.LayoutParams(-1, -2));
        TextView note = PodUi.readingText(context, liveNote(context, gemini), 13f, CHOICE_TEXT);
        note.setLineSpacing(dp(context, 2), 1f);
        note.setTag(key + "-note");
        LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(-1, -2);
        noteParams.topMargin = dp(context, 10);
        details.addView(note, noteParams);
        TextView share = screenShareWarning(context, 13f);
        share.setLineSpacing(dp(context, 2), 1f);
        LinearLayout.LayoutParams shareParams = new LinearLayout.LayoutParams(-1, -2);
        shareParams.topMargin = dp(context, 8);
        details.addView(share, shareParams);
        TextView video = PodUi.readingText(context, LIVE_VIDEO_NOTE, 13f, PodUi.SECONDARY);
        video.setLineSpacing(dp(context, 2), 1f);
        video.setTag(key + "-video-note");
        LinearLayout.LayoutParams videoParams = new LinearLayout.LayoutParams(-1, -2);
        videoParams.topMargin = dp(context, 6);
        details.addView(video, videoParams);
        LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(-1, -2);
        detailParams.topMargin = dp(context, 6);
        group.addView(details, detailParams);

        boolean[] open = {saved >= 0};
        Runnable refresh = () -> {
            int chosen = choices.indexOf(staged[0]);
            header.setCurrent(chosen >= 0, chosen >= 0 ? "Selected: " + names[chosen] : null);
            for (int i = 0; i < modeButtons.length; i++)
                styleMode(context, modeButtons[i], title, choices.get(i), names[i], i == chosen);
            details.setVisibility(open[0] ? View.VISIBLE : View.GONE);
            header.row.setActivated(open[0]);
            header.row.setContentDescription(title
                    + (chosen >= 0 ? ", " + names[chosen].toLowerCase(java.util.Locale.ROOT)
                            + " selected for this shortcut" : "")
                    + (open[0] ? ", hide modes" : ", show voice, video and screen share"));
            header.mark.invalidate();
        };
        refresh.run();
        refreshers.add(refresh);
        header.row.setOnClickListener(view -> {
            open[0] = !open[0];
            refresh.run();
            if (open[0]) details.post(() -> details.requestRectangleOnScreen(
                    new Rect(0, 0, details.getWidth(), details.getHeight()), false));
        });
        return group;
    }

    static final String SCREEN_SHARE_NOTE =
            "Hide passwords, account details and private notifications before sharing your screen.";
    /** That note in the warning amber with a warning triangle, wherever a live mode can share the screen. */
    static TextView screenShareWarning(Context context, float sp) {
        TextView view = PodUi.readingText(context, "", sp, PodUi.WARNING);
        view.setText(PodUi.withWarningIcon(context, SCREEN_SHARE_NOTE, sp));
        view.setTag("screen-share-warning");
        return view;
    }
    static final String LIVE_VIDEO_NOTE = "Video uses the camera Android reports.";

    /** A live mode button: filled blue when it is the chooser's choice, charcoal otherwise. */
    private static void styleMode(Context context, Button mode, String title, String id, String name,
            boolean chosen) {
        mode.setSelected(chosen);
        mode.setTextColor(new android.content.res.ColorStateList(
                new int[][]{{-android.R.attr.state_enabled}, {}},
                new int[]{PodUi.DISABLED_TEXT, chosen ? Color.WHITE : PodUi.TEXT}));
        mode.setBackground(PodUi.interactiveRect(chosen ? PodUi.PRIMARY_FILL : PodUi.CONTROL_FILL,
                chosen ? PodUi.BLUE : PodUi.CONTROL_BORDER, 18, context));
        mode.setContentDescription(title + " " + name.toLowerCase(java.util.Locale.ROOT)
                + opens(id) + (chosen ? ", selected for this shortcut" : ", choose for this shortcut"));
    }

    /** What Toolkit does to start the live mode with the selected backend. */
    static String liveNote(Context context, boolean gemini) {
        if (!gemini)
            return "Toolkit opens Grok Voice. For Video or Screen share it also presses Grok's "
                    + "camera or screen-share button for you.";
        if (AppPreferences.getPrivilegeMode(context) == AppPreferences.PrivilegeMode.ROOT)
            return "Toolkit opens Gemini Live directly.";
        return "Toolkit opens Gemini and presses its Live button for you. For Video or Screen share "
                + "it also turns on Gemini's camera or screen sharing.";
    }

    private static final String CHOOSER_HELP =
            "Choose what this shortcut opens. Android's default assistant stays the same.\n\n"
            + "**ChatGPT and Google:** start listening right away.\n"
            + "**Gemini Live and Grok Live:** start in the mode you choose: Voice, Video or Screen share.\n"
            + "**AI apps:** just open the app.\n"
            + "**Other assistant apps:** open the screen the app shows for the assistant gesture.\n"
            + "**Use Android default:** opens the assistant set in Android.\n\n"
            + "Toolkit sometimes presses an app's own buttons for you. If an update renames one, Toolkit tells you it couldn't start.\n\n"
            + "On the INAIR Pod, Video only shows a placeholder image for now.";

    private static void showChooserHelp(Activity activity) {
        ToolkitDialog.builder(activity)
                .setTitle(AppPreferences.ShortcutAction.SYSTEM_ASSISTANT.label)
                .setMessage(HelpText.of(activity, CHOOSER_HELP))
                .setPositiveButton("Done", null)
                .show();
    }

    /** Quiet at rest, lighter on hover, blue for the current provider, bright ring on focus. */
    private static StateListDrawable rowBackground(Context context) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_pressed},
                PodUi.roundRect(Color.rgb(36, 50, 76), PodUi.BLUE, 14, context, 1));
        states.addState(new int[] {android.R.attr.state_focused},
                PodUi.roundRect(Color.rgb(34, 44, 62), FOCUS, 14, context, 2));
        states.addState(new int[] {android.R.attr.state_selected, android.R.attr.state_hovered},
                PodUi.roundRect(Color.rgb(34, 52, 84), PodUi.BLUE, 14, context, 1));
        states.addState(new int[] {android.R.attr.state_hovered},
                PodUi.roundRect(Color.rgb(46, 46, 50), Color.rgb(96, 96, 102), 14, context, 1));
        states.addState(new int[] {android.R.attr.state_selected},
                PodUi.roundRect(Color.rgb(28, 42, 68), PodUi.BLUE, 14, context, 1));
        states.addState(new int[] {},
                PodUi.roundRect(PodUi.CONTROL_FILL, PodUi.CONTROL_BORDER, 14, context, 1));
        return states;
    }

    /** Width bounded by the live window of this context, not by the physical display. */
    private static int[] windowSize(Context context) {
        WindowManager manager = context.getSystemService(WindowManager.class);
        if (manager != null) {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                Rect bounds = manager.getCurrentWindowMetrics().getBounds();
                return new int[] {bounds.width(), bounds.height()};
            }
            Point size = new Point();
            manager.getDefaultDisplay().getSize(size);
            return new int[] {size.x, size.y};
        }
        android.util.DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        return new int[] {metrics.widthPixels, metrics.heightPixels};
    }

    private static int dialogWidth(Context context) {
        int margin = dp(context, WINDOW_MARGIN_DP);
        return Math.max(1, Math.min(dp(context, MAX_WIDTH_DP), windowSize(context)[0] - 2 * margin));
    }

    private static int dialogMaxHeight(Context context) {
        int margin = dp(context, WINDOW_MARGIN_DP);
        return Math.max(dp(context, 160), windowSize(context)[1] - 2 * margin);
    }

    private static int dp(Context context, float value) { return PodUi.dp(context, value); }

    /** Applies the responsive width/height bounds; the list is the flexible, scrolling part. */
    private static final class Card extends LinearLayout {
        Card(Context context) { super(context); }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            Context context = getContext();
            int width = dialogWidth(context);
            if (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED) {
                width = Math.min(width, MeasureSpec.getSize(widthSpec));
            }
            int height = dialogMaxHeight(context);
            if (MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED) {
                height = Math.min(height, MeasureSpec.getSize(heightSpec));
            }
            super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST));
        }
    }

    /**
     * The trailing mark's shape: a check for the current choice, otherwise the same right
     * chevron as every row; an expanding row (Gemini Live) turns it down while it is open.
     */
    static String markShape(boolean current, boolean expands, boolean open) {
        return current ? "check" : expands && open ? "down" : "right";
    }

    /** Trailing mark drawn as {@link #markShape}. */
    private static final class Mark extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final boolean expands;
        private boolean current;

        Mark(Context context, boolean expands) {
            super(context);
            this.expands = expands;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setCurrent(boolean current) {
            if (this.current == current) return;
            this.current = current;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(Math.max(2f, w / 10f));
            path.reset();
            boolean open = getParent() instanceof View && ((View) getParent()).isActivated();
            String shape = markShape(current, expands, open);
            if ("check".equals(shape)) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(PodUi.BLUE);
                canvas.drawCircle(w / 2f, h / 2f, Math.min(w, h) / 2f, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(Color.WHITE);
                path.moveTo(w * .29f, h * .52f);
                path.lineTo(w * .44f, h * .66f);
                path.lineTo(w * .72f, h * .36f);
            } else if ("down".equals(shape)) {
                paint.setColor(PodUi.SECONDARY);
                path.moveTo(w * .26f, h * .38f);
                path.lineTo(w * .5f, h * .64f);
                path.lineTo(w * .74f, h * .38f);
            } else {
                paint.setColor(PodUi.SECONDARY);
                path.moveTo(w * .38f, h * .26f);
                path.lineTo(w * .64f, h * .5f);
                path.lineTo(w * .38f, h * .74f);
            }
            canvas.drawPath(path, paint);
        }
    }
    private static String sortKey(java.util.Map<String,String> providers, String pkg) {
        return providers.get(pkg);
    }

    private static String label(PackageManager pm,String pkg) {
        try { return pm.getApplicationLabel(pm.getApplicationInfo(pkg,0)).toString(); }
        catch (PackageManager.NameNotFoundException missing) { return pkg; }
    }
    private static void openSettings(Activity activity) {
        ExternalUiScaleRecovery.markExternalLaunch();
        try { activity.startActivity(new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)); }
        catch (RuntimeException unavailable) {
            try { activity.startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)); }
            catch (RuntimeException missing) { Toast.makeText(activity,"Assistant settings unavailable",Toast.LENGTH_LONG).show(); }
        }
    }
}
