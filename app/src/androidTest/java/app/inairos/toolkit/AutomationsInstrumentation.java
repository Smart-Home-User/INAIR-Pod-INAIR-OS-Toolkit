package app.inairos.toolkit;

import android.app.Instrumentation;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.AbsListView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Runs against a stopped, isolated AVD and exercises the vendor fan policy with a fake driver. */
final class AutomationsInstrumentation {
    static void checkProtectedFanSetting(Instrumentation host) throws ReflectiveOperationException {
        Context context = host.getTargetContext();
        // Apply the OEM model and Settings readability classification only in this test process.
        var model = android.os.Build.class.getField("MODEL");
        var display = android.os.Build.class.getField("DISPLAY");
        model.setAccessible(true);
        display.setAccessible(true);
        Object originalModel = model.get(null);
        Object originalDisplay = display.get(null);
        var globals = org.lsposed.hiddenapibypass.HiddenApiBypass
                .getStaticFields(android.provider.Settings.Global.class).stream()
                .filter(field -> "sNameValueCache".equals(field.getName())).findFirst().orElseThrow();
        globals.setAccessible(true);
        Object cache = globals.get(null);
        var keysField = org.lsposed.hiddenapibypass.HiddenApiBypass.getInstanceFields(cache.getClass()).stream()
                .filter(field -> "mAllFields".equals(field.getName())).findFirst().orElseThrow();
        keysField.setAccessible(true);
        @SuppressWarnings("unchecked")
        java.util.Set<String> keys = (java.util.Set<String>) keysField.get(cache);
        boolean added = keys.add(InairSettings.FAN_AVAILABLE);
        Activity activity = null;
        try {
            model.set(null, "Pod");
            display.set(null, "DP2_fixture");
            require(InairSettings.supported(), "Exercise the INAIR firmware path");
            try {
                android.provider.Settings.Global.getString(context.getContentResolver(), InairSettings.FAN_AVAILABLE);
                throw new AssertionError("The fixture must reproduce the platform's settings read restriction");
            } catch (SecurityException denied) {
                require(denied.getMessage().contains(InairSettings.FAN_AVAILABLE), "Wrong setting was rejected");
            }
            activity = host.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("automation_package", "com.android.settings"));
            host.waitForIdleSync();
            View decor = activity.getWindow().getDecorView();
            onUi(host, () -> {
                require(visible(decor.findViewWithTag("automation-editor-card")), "Open the actual rule editor");
                require(!visible(decor.findViewWithTag("automation-rule-Fan mode")),
                        "Hide fan mode until an authorized helper confirms it");
            });
        } finally {
            if (activity != null) host.runOnMainSync(activity::finish);
            model.set(null, originalModel);
            display.set(null, originalDisplay);
            if (added) keys.remove(InairSettings.FAN_AVAILABLE);
        }
    }

    static void run(Instrumentation host, String viewport) throws java.io.IOException {
        Context context = host.getTargetContext();
        checkSettingsEntry(host, context, viewport);
        if ("landscape".equals(viewport)) checkSearchDefaults(host, context);
        checkEmptyEntry(host, context);
        String pkg = "com.android.settings";
        Intent page = new Intent().setClassName(context, "app.inairos.toolkit.PerAppAutomationsActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("automation_package", pkg)
                .putExtra("automation_section", "position");
        android.content.SharedPreferences general = context.getSharedPreferences("inair_os_toolkit", 0);
        android.content.SharedPreferences positions = context.getSharedPreferences(WindowPositionSettings.STORE, 0);
        String originalDefault = general.getString("default_window_layout", null);
        java.util.Set<String> originalPositions = positions.getStringSet(WindowPositionSettings.KEY, null);
        java.util.Map<String, Integer> seededPositions = new java.util.HashMap<>(WindowPositionSettings.load(context));
        seededPositions.put(pkg, WindowPositionRules.CENTER);
        try {
            AppPreferences.setDefaultWindowLayout(context, AppPreferences.WindowLayout.LANDSCAPE);
            require(WindowPositionSettings.save(context, seededPositions), "Could not seed Settings position");
            android.app.Activity activity = host.startActivitySync(page);
            try {
                inspectEditor(host, context, activity, viewport);
            } finally {
                host.runOnMainSync(activity::finish);
            }
            if ("widescreen".equals(viewport)) captureEligibleAi3dApp(host, context);
            checkLargeSavedList(host, context, viewport);
            checkTurnedOff(host, context, viewport);
            captureFanConditions(host, context);
        } finally {
            require(positions.edit().putStringSet(WindowPositionSettings.KEY, originalPositions).commit(),
                    "Could not restore position rules");
            require(general.edit().putString("default_window_layout", originalDefault).commit(),
                    "Could not restore default layout");
        }
        onUi(host, () -> responsive(context));
        fan();
    }

    private static void checkSettingsEntry(Instrumentation host, Context context, String viewport) throws java.io.IOException {
        Activity settings = host.startActivitySync(new Intent(context, SettingsHubActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            host.waitForIdleSync();
            View decor = settings.getWindow().getDecorView();
            View tagged = decor.findViewWithTag("automation-settings-entry");
            View entry = tagged != null ? tagged : findOption(decor, "Open Automations");
            onUi(host, () -> {
                require(entry != null && entry.getHeight() >= PodUi.dp(context, 48),
                        "Give Open Automations a full 48 dp Settings target");
                View parent = (View) entry.getParent();
                require(entry instanceof TextView link && link.getCompoundDrawablesRelative()[2] != null
                                && link.getCurrentTextColor() == PodUi.CYAN
                                && link.getCompoundDrawablePadding() <= PodUi.dp(context, 10)
                                && Math.abs(2 * screenX(entry) + entry.getWidth()
                                        - 2 * screenX(parent) - parent.getWidth()) <= 2,
                        "Center Open Automations and its close chevron in Settings");
                entry.requestRectangleOnScreen(new Rect(0, 0, entry.getWidth(), entry.getHeight() + PodUi.dp(context, 14)), true);
            });
            if ("landscape".equals(viewport)) capture(host, context, "automation-settings-entry.png");
            Instrumentation.ActivityMonitor monitor = host.addMonitor(PerAppAutomationsActivity.class.getName(), null, false);
            try {
                onUi(host, () -> require(entry.performClick(), "Open Automations from the Settings action"));
                Activity opened = host.waitForMonitorWithTimeout(monitor, 6000);
                require(opened != null, "The Settings action must open the real Automations activity");
                host.runOnMainSync(opened::finish);
            } finally {
                host.removeMonitor(monitor);
            }
            require(settings.getWindow().getDecorView().findViewWithTag("restricted-settings-entry")==null, "App access has moved to the main screen");
        } finally {
            host.runOnMainSync(settings::finish);
        }
    }

    /** Search results for per-app defaults and resets open Automations' Manage defaults, not the old app lists. */
    private static void checkSearchDefaults(Instrumentation host, Context context) {
        for (String label : PerAppAutomationsActivity.MANAGE_FINDS) {
            SettingsSearch.Entry entry = null;
            for (SettingsSearch.Entry candidate : SettingsSearch.ENTRIES)
                if (candidate.title().equals(label)) entry = candidate;
            require(entry != null && entry.page() == PerAppAutomationsActivity.class
                            && "Automations".equals(entry.where()) && label.equals(entry.find()),
                    "Search result " + label + " must open Automations");
            SettingsSearch.lastRevealed = new java.lang.ref.WeakReference<>(null);
            Activity opened = host.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(SettingsSearch.EXTRA_FIND, label));
            try {
                View decor = opened.getWindow().getDecorView();
                long until = android.os.SystemClock.uptimeMillis() + 4000;
                while (SettingsSearch.lastRevealed.get() == null && android.os.SystemClock.uptimeMillis() < until)
                    android.os.SystemClock.sleep(100);
                host.waitForIdleSync();
                onUi(host, () -> {
                    View target = SettingsSearch.lastRevealed.get();
                    require(target != null && target.isShown() && hasText(target, label)
                                    && target.getRootView() != decor
                                    && hasText(target.getRootView(), "Clear rules"),
                            "Search for " + label + " opens Manage defaults with it outlined");
                });
                host.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
                host.waitForIdleSync();
            } finally {
                host.runOnMainSync(opened::finish);
                host.waitForIdleSync();
            }
        }
    }

    static void captureFanConditions(Instrumentation host, Context context) throws java.io.IOException {
        String player = "qa.video.player";
        // AI 3D has no default window mode; each editor tab has its own action.
        Activity editor = host.startActivitySync(PerAppAutomationsActivity.forApp(context, player, null)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            host.waitForIdleSync();
            View decor = editor.getWindow().getDecorView();
            onUi(host, () -> {
                try {
                    Class<?> type = PerAppAutomationsActivity.class;
                    var names = type.getDeclaredField("names");
                    names.setAccessible(true);
                    @SuppressWarnings("unchecked") var labels = (Map<String, String>) names.get(editor);
                    labels.put(player, "App One");
                    labels.put("qa.game", "App Two");
                    var sampledRule = new PerAppAutomationSettings.Rule(AppPreferences.WindowLayout.LANDSCAPE,
                            PerAppAutomationSettings.MULTI, WindowPositionRules.CENTER, Ai3dRules.ENABLE, 1, Ai3dWindowScope.MULTI);
                    for (String key : List.of("saved", "draft")) {
                        var field = type.getDeclaredField(key);
                        field.setAccessible(true);
                        field.set(editor, sampledRule);
                    }
                    var active = type.getDeclaredField("fanStatusActive");
                    active.setAccessible(true);
                    active.set(editor, false);
                    var mode = type.getDeclaredField("editMode");  // The sampled rule's actions are Multi-window's
                    mode.setAccessible(true);
                    mode.set(editor, PerAppAutomationSettings.MULTI);
                    var availability = type.getDeclaredMethod("updateFanAvailability", boolean.class);
                    availability.setAccessible(true);
                    availability.invoke(editor, true);
                    var render = type.getDeclaredMethod("renderEditor", String.class);
                    render.setAccessible(true);
                    render.invoke(editor, (String) null);
                    View heat = decor.findViewWithTag("automation-fan-heat");
                    require(visible(heat) && hasText(heat, "AI 3D runs hot. Silent may let the Pod get warm."),
                            "Warn that AI 3D runs hot with a quiet fan");
                    View card = decor.findViewWithTag("automation-editor-card");
                    // Window position's own "When it opens" line is fine; the trigger is "is open", not "opens".
                    require(hasText(card, "When") && hasText(card, "App One") && hasText(card, "is open")
                                    && !hasText(card, "App One opens") && !hasText(card, "Do the following"),
                            "Use the When [app] is open trigger without the old heading");
                    var outcome = type.getDeclaredMethod("showFanOutcome", PrivilegeBridge.AutomationFanStatus.class);
                    outcome.setAccessible(true);
                    outcome.invoke(editor, new PrivilegeBridge.AutomationFanStatus("qa.game", 0));
                    require(hasText(decor, "Fan is using Default because App Two is also visible."),
                            "Explain the confirmed winner when the visible app's rule is outvoted");
                    View fanCondition = decor.findViewWithTag("automation-fan-condition");
                    require(visible(fanCondition) && hasText(fanCondition, "While on screen")
                                    && hasText(decor.findViewWithTag("automation-rule-Fan mode"), "Set fan mode to"),
                            "Show the fan condition above its action");
                    View layout = decor.findViewWithTag("automation-rule-Window layout");
                    // The tab is the window mode, so there's no condition line above the window action.
                    // The position has its own "When it opens · wait" line, so it's on its own row.
                    require(hasText(layout, "Set window layout to") && hasText(layout, "Set window position to")
                                    && !hasText(layout, "and window position to") && !hasText(layout, "In Multi-window"),
                            "Layout and position each on their own row");
                    View ai = decor.findViewWithTag("automation-rule-AI 3D");
                    require(hasText(ai, "Set AI 3D to")
                                    && hasText(decor.findViewWithTag("automation-ai3d-condition"), "3D display mode")
                                    && hasText(decor.findViewWithTag("automation-ai3d-requirement"),
                                    "Makes the app window a full-screen app window."),
                            "Show the AI 3D condition with 3D display mode and its window note");
                    View fan = decor.findViewWithTag("automation-fan-help");
                    require(visible(fan) && fan.performClick(), "Open fan help from the info icon");
                } catch (ReflectiveOperationException error) {
                    throw new AssertionError(error);
                }
            });
            host.waitForIdleSync();
            onUi(host, () -> {
                View help = null;
                for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews())
                    if (hasText(window, "How fan mode is chosen")) help = window;
                require(help != null && hasText(help, "The focused app's fan mode is used.")
                                && hasText(help, "Default takes priority, then Silent, then Off")
                                && hasText(help, "App One is set to Silent and App Two to Auto")
                                && hasText(help, "your choice takes priority")
                                && hasText(help, "Manage defaults"),
                        "Explain how the fan mode is chosen in its own dialog");
                View close = findOption(help, "Close");
                require(close != null && close.performClick(), "Close the fan help dialog");
            });
            host.waitForIdleSync();
            onUi(host, () -> {
                // No window-mode dropdowns (the editor's tabs replaced them).
                ViewGroup layoutValue = decor.findViewWithTag("automation-layout-value");
                TextView layout = (TextView) layoutValue.getChildAt(0);
                require(decor.findViewWithTag("automation-layout-scope") == null
                                && decor.findViewWithTag("automation-ai3d-scope") == null,
                        "No window-mode dropdowns: the tab is the window mode");
                require(layout.getHeight() >= PodUi.dp(context, 48), "Keep a 48 dp layout dropdown target");
                ViewGroup fanBlock = decor.findViewWithTag("automation-rule-Fan mode");
                ViewGroup fanValue = decor.findViewWithTag("automation-fan-value");
                View fanLabel = ((ViewGroup) fanValue.getParent()).getChildAt(0);
                require(screenX(fanLabel) - screenX(fanBlock.getChildAt(0)) >= PodUi.dp(context, 10),
                        "Indent the fan action beneath its condition");
                View requirement = decor.findViewWithTag("automation-ai3d-requirement");
                View fanStatus = decor.findViewWithTag("automation-fan-rule-status");
                View heat = decor.findViewWithTag("automation-fan-heat");
                ViewGroup aiValue = decor.findViewWithTag("automation-ai3d-action");
                View aiLabel = ((ViewGroup) aiValue.getParent()).getChildAt(0);
                ViewGroup aiCondition = decor.findViewWithTag("automation-ai3d-condition");
                int tolerance = PodUi.dp(context, 2);
                require(screenX(aiLabel) - screenX(aiCondition.getChildAt(0)) >= PodUi.dp(context, 10)
                                && screenY(aiCondition) < screenY(aiLabel),
                        "Put the AI 3D condition above its indented action");
                require(Math.abs(screenX(requirement) + requirement.getPaddingLeft() - screenX(aiLabel)) <= tolerance
                                && Math.abs(screenX(fanStatus) + fanStatus.getPaddingLeft() - screenX(fanLabel)) <= tolerance
                                && Math.abs(screenX(heat) + heat.getPaddingLeft() - screenX(fanLabel)) <= tolerance,
                        "Keep the 3D note, fan status and heat warning under their indented actions");
                require(screenY(requirement) >= screenY(aiLabel) && screenY(heat) > screenY(fanStatus),
                        "Show each note below its action, the heat warning after the fan status");
                ViewGroup condition = decor.findViewWithTag("automation-fan-condition");
                TextView conditionText = (TextView) condition.getChildAt(0);
                View info = decor.findViewWithTag("automation-fan-help");
                float textEnd = screenX(conditionText) + conditionText.getPaddingLeft()
                        + conditionText.getPaint().measureText(conditionText.getText().toString());
                float glyphStart = screenX(info) + (info.getWidth() - PodUi.dp(context, 16)) / 2f;
                float twoSpaces = conditionText.getPaint().measureText("  ");
                require(Math.abs(glyphStart - textEnd - twoSpaces) <= tolerance
                                && info.getWidth() >= PodUi.dp(context, 48) && info.getHeight() >= PodUi.dp(context, 48),
                        "Start the info icon two text spaces after While on screen, with a 48 dp target. Gap "
                                + Math.round(glyphStart - textEnd) + " px for " + Math.round(twoSpaces));
            });
            capture(host, context, "automation-fan-conditions.png");
            // On's full-screen note is Multi-window's (Single-window is already full screen).
            ViewGroup ai = decor.findViewWithTag("automation-ai3d-action");
            View requirement = decor.findViewWithTag("automation-ai3d-requirement");
            onUi(host, () -> require(visible(requirement)
                            && hasText(requirement, "Makes the app window a full-screen app window.")
                            && hasText(requirement, Ai3dRules.DEPTH_HELP),
                    "Multi-window's On shows both the full-screen warning and the depth tip"));
            chooseOption(host, decor, ai, "Off");
            onUi(host, () -> require(!visible(requirement), "Off has no full-screen note"));
            chooseOption(host, decor, ai, "Leave unchanged");
            onUi(host, () -> require(!visible(requirement)
                            && !visible(decor.findViewWithTag("automation-ai3d-condition")),
                    "Leave unchanged hides the condition and the note"));
            onUi(host, () -> require(decor.findViewWithTag("automation-edit-single").performClick(),
                    "Open the Single-window tab"));
            host.waitForIdleSync();
            ViewGroup singleAi = decor.findViewWithTag("automation-ai3d-action");
            chooseOption(host, decor, singleAi, "On");
            onUi(host, () -> {
                View help = decor.findViewWithTag("automation-ai3d-requirement");
                require(visible(help) && hasText(help, Ai3dRules.DEPTH_HELP)
                                && !hasText(help, "Makes the app window a full-screen app window.")
                                && visible(decor.findViewWithTag("automation-ai3d-condition")),
                        "Single-window's On shows the depth tip and condition without the Multi-window warning");
            });
        } finally {
            host.runOnMainSync(editor::finish);
        }
    }

    private static void checkEmptyEntry(Instrumentation host, Context context) throws java.io.IOException {
        var general = context.getSharedPreferences("inair_os_toolkit", 0);
        var positions = context.getSharedPreferences(WindowPositionSettings.STORE, 0);
        var ai3d = context.getSharedPreferences(Ai3dSettings.STORE, 0);
        var policies = context.getSharedPreferences(PerAppAutomationSettings.STORE, 0);
        var originalLayouts = general.getStringSet("app_window_layouts", null);
        var originalPositions = positions.getStringSet(WindowPositionSettings.KEY, null);
        var originalAi3d = ai3d.getStringSet(Ai3dSettings.KEY, null);
        var originalScopes = policies.getStringSet(PerAppAutomationSettings.LAYOUT_SCOPE, null);
        var originalFans = policies.getStringSet(PerAppAutomationSettings.FAN, null);
        // Each window mode's keys (the first 945 start copied saved rules into the Multi-window ones).
        String[] modeKeys = {PerAppAutomationSettings.LAYOUT_MULTI, PerAppAutomationSettings.AI3D_MULTI,
                PerAppAutomationSettings.GESTURE, PerAppAutomationSettings.GESTURE_MULTI,
                PerAppAutomationSettings.OPEN_ACTIONS};
        Map<String, java.util.Set<String>> originalModeKeys = new java.util.HashMap<>();
        for (String key : modeKeys) originalModeKeys.put(key, policies.getStringSet(key, null));
        try {
            AppPreferences.clearAppWindowLayouts(context);
            var clearPolicies = policies.edit().remove(PerAppAutomationSettings.FAN)
                    .remove(PerAppAutomationSettings.LAYOUT_SCOPE);
            for (String key : modeKeys) clearPolicies.remove(key);
            require(positions.edit().remove(WindowPositionSettings.KEY).commit()
                    && ai3d.edit().remove(Ai3dSettings.KEY).commit()
                    && clearPolicies.commit(), "Set up the empty rules fixture");
            PerAppAutomationsActivity activity = (PerAppAutomationsActivity) host.startActivitySync(
                    new Intent(context, PerAppAutomationsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            try {
                host.waitForIdleSync();
                View decor = activity.getWindow().getDecorView();
                onUi(host, () -> {
                    View empty = decor.findViewWithTag("automation-empty-state");
                    View add = decor.findViewWithTag("automation-empty-add");
                    require(visible(empty) && visible(add) && hasText(empty, "No automations yet")
                                    && hasText(empty, "Choose an app"), "Show the centered first-use state (empty "
                                    + visible(empty) + ", add " + visible(add) + ", rules "
                                    + PerAppAutomationSettings.load(context).keySet() + ", display automations "
                                    + java.util.Arrays.stream(ConnectAutomation.Trigger.values())
                                    .filter(t -> ConnectAutomation.configured(context, t)).collect(java.util.stream.Collectors.toList())
                                    + ", window mode " + readField(activity, "windowMode") + ", text "
                                    + (empty == null ? "" : textOf(empty)) + ")");
                    require(!visible(decor.findViewWithTag("automation-header-filters"))
                                    && !visible(decor.findViewWithTag("automation-rule-list"))
                                    && !visible(decor.findViewWithTag("automation-editor-card")),
                            "An empty library shows only its first-use actions");
                    // Centered in the first-use pane's content (a scroll rail can take its right edge).
                    View content = ((ViewGroup) empty).getChildAt(0);
                    require(Math.abs(2 * screenX(add) + add.getWidth() - 2 * screenX(content) - content.getWidth())
                                    <= PodUi.dp(context, 2), "Center the primary Add action");
                });
                capture(host, context, "automation-empty.png");
                onUi(host, () -> require(decor.findViewWithTag("automation-empty-add").performClick(),
                        "Open the real app picker from the empty state"));
                host.waitForIdleSync();
                onUi(host, () -> chooseSettingsInPicker());
                host.waitForIdleSync();
                // Window position is on the Multi-window tab.
                onUi(host, () -> require(decor.findViewWithTag("automation-edit-multi").performClick(),
                        "Open the Multi-window tab"));
                host.waitForIdleSync();
                onUi(host, () -> {
                    checkSearchControls(decor, true);
                    View card = decor.findViewWithTag("automation-editor-card");
                    require(hasText(card, "Settings") && findOption(decor, "Save") == null,
                            "Preselect the app without saving an action");
                    require(hasText(card, "Window layout") && hasText(card, "Window position")
                                    && !hasText(card, "In Multi-window") && !hasText(card, "Set window"),
                            "A new rule shows its unset actions as muted rows without conditions");
                });
                ViewGroup selector = decor.findViewWithTag("automation-position-value");
                require(visible(selector), "Open the position menu directly from its displayed value");
                chooseOption(host, decor, selector, "Top center");
                onUi(host, () -> {
                    View card = decor.findViewWithTag("automation-editor-card");
                    require(!hasText(card, "In Multi-window") && hasText(card, "Set window position to")
                                    && hasText(card, "Window layout") && !hasText(card, "Set window layout to"),
                            "Setting the position makes it an action (the tab is its window mode)");
                    // Discard and the shared Save pill sit in the top bar; no bottom bar.
                    ViewGroup header = decor.findViewWithTag("automation-header");
                    View save = decor.findViewWithTag("automation-header-save");
                    View discard = decor.findViewWithTag("automation-header-discard");
                    require(visible(save) && visible(discard) && header.findViewWithTag("automation-header-save") == save
                                    && header.findViewWithTag("automation-header-discard") == discard
                                    && screenX(discard) < screenX(save)
                                    && save.getHeight() >= PodUi.dp(context, 48) && discard.getHeight() >= PodUi.dp(context, 48),
                            "Show Discard and Save in the editor top bar for unsaved changes");
                    View card2 = decor.findViewWithTag("automation-editor-card");
                    require(screenY(save) + save.getHeight() <= screenY(card2),
                            "Keep Save out of the bottom of the page");
                    require(findOption(decor, "Save").performClick(), "Save the first automation");
                });
                awaitUi(host, () -> {
                    View list = decor.findViewWithTag("automation-rule-list");
                    return visible(list) && !visible(decor.findViewWithTag("automation-empty-state"));
                }, "Saving the first rule opens the populated list");
                // In portrait the display cards (and the "Rules aren't running" line) can fill the first screen,
                // so the new card may sit just below it; bring it into view before looking for it.
                onUi(host, () -> ((AutomationRuleList) decor.findViewWithTag("automation-rule-list")).scrollToRule(0, 0));
                awaitUi(host, () -> findSavedRow(decor.findViewWithTag("automation-rule-list"), "Settings",
                        "Multi-window: Top center") != null, "The saved rule is in the list");
                // The App groups section makes the header taller; in portrait the only rule can sit just below
                // the first screen, so bring it into view before tapping it.
                onUi(host, () -> ((AutomationRuleList) decor.findViewWithTag("automation-rule-list")).scrollToRule(0, 0));
                awaitUi(host, () -> {
                    View list = decor.findViewWithTag("automation-rule-list");
                    View row = list == null ? null : findSavedRow(list, "Settings", "Top center");
                    return row != null && row.isShown();
                }, "Scroll the only saved rule into view");
                onUi(host, () -> {
                    AbsListView list = decor.findViewWithTag("automation-rule-list");
                    require(clickSavedRow(list, findSavedRow(list, "Settings", "Top center")), "Open the only saved rule");
                });
                host.waitForIdleSync();
                onUi(host, () -> require(findOption(decor, "Remove automation").performClick(),
                        "Remove the only saved rule"));
                host.waitForIdleSync();
                onUi(host, () -> {
                    for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
                        if (!hasText(window, "Remove automation for Settings?")) continue;
                        View remove = findOption(window, "Remove");
                        if (remove != null && remove.performClick()) return;
                    }
                    throw new AssertionError("Confirm removing the only saved rule");
                });
                awaitUi(host, () -> visible(decor.findViewWithTag("automation-empty-state"))
                                && !visible(decor.findViewWithTag("automation-header-filters"))
                                && !visible(decor.findViewWithTag("automation-header-controls"))
                                && !visible(decor.findViewWithTag("automation-rule-list")),
                        "Removing the last rule hides Search and Filter and shows the first-use state again");
            } finally {
                host.runOnMainSync(activity::finish);
            }
        } finally {
            require(general.edit().putStringSet("app_window_layouts", originalLayouts).commit()
                    && positions.edit().putStringSet(WindowPositionSettings.KEY, originalPositions).commit()
                    && ai3d.edit().putStringSet(Ai3dSettings.KEY, originalAi3d).commit()
                    && restoreModeKeys(policies.edit().putStringSet(PerAppAutomationSettings.FAN, originalFans)
                    .putStringSet(PerAppAutomationSettings.LAYOUT_SCOPE, originalScopes), originalModeKeys).commit(),
                    "Restore all fixture automation preferences");
        }
    }

    private static android.content.SharedPreferences.Editor restoreModeKeys(
            android.content.SharedPreferences.Editor edit, Map<String, java.util.Set<String>> values) {
        values.forEach(edit::putStringSet);  // a null set removes the key
        return edit;
    }

    private static void chooseSettingsInPicker() {
        for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
            if (!hasText(window, "Choose app")) continue;
            ArrayList<View> rows = new ArrayList<>();
            window.findViewsWithText(rows, "Settings, choose app", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            for (View row : rows) {
                if ("Settings, choose app".contentEquals(row.getContentDescription()) && row.performClick()) return;
            }
        }
        throw new AssertionError("Choose Settings in the app picker");
    }

    private static void inspectEditor(Instrumentation host, Context context, android.app.Activity activity,
                                      String viewport) throws java.io.IOException {
        View decor = activity.getWindow().getDecorView();
        host.waitForIdleSync();
        View[] layoutTrigger = new View[1];
        onUi(host, () -> {
            ViewGroup card = decor.findViewWithTag("automation-editor-card");
            checkSearchControls(decor, true);
            // Manual app access and battery controls left Automations for their own pages.
            require(card != null && decor.findViewWithTag("automation-app-settings") == null
                            && !hasText(decor, "App settings")
                            && !hasText(decor, "Accessibility & restricted settings")
                            && !hasText(decor, "Battery & background"),
                    "Automations has no App settings button");
            View lowerBack = decor.findViewWithTag("automation-editor-back-bottom");
            View row = (View) lowerBack.getParent().getParent();
            require(Math.abs(2 * screenX(lowerBack) + lowerBack.getWidth() - 2 * screenX(row) - row.getWidth()) <= 2,
                    "Keep the lower Back centered without App settings");
            require(hasSingleTriggerDivider(decor), "Expected the title row right above the editor tabs, with no line");
            View trigger = card.getChildAt(0);
            require(hasText(trigger, "When") && hasText(trigger, "Settings") && hasText(trigger, "is open")
                            && hasIcon(trigger), "Saved Settings trigger text or app icon missing");
            int available = decor.getWidth();
            int editorCap = PodUi.dp(activity, available >= PodUi.dp(activity, 720) ? 760 : 600);
            require(card.getWidth() > 0 && card.getWidth() <= Math.min(available, editorCap),
                    "Rule editor fits the available window and its responsive width cap");
            if (available >= PodUi.dp(activity, 900))
                require(card.getWidth() > PodUi.dp(activity, 640), "Wide rule editor uses the added space");
            require(hasText(card, "Window layout") && hasText(card, "Toolkit default (Landscape)")
                            && !hasText(card, "Set window layout to"),
                    "Show the inherited layout as one muted row");
            require(!hasText(card, "In both window modes") && !hasText(card, "In Multi-window")
                            && hasText(card, "Set window position to"),
                    "The Multi-window tab shows the position without a condition line");
            require(hasText(card, "window position to") && hasText(card, "Center"),
                    "Saved position missing from the action");
            require(!hasText(decor, "Fan mode"), "Fan mode incorrectly visible");
            ViewGroup layoutSelector = decor.findViewWithTag("automation-layout-value");
            require(visible(layoutSelector), "Show the layout as an inline value");
            layoutTrigger[0] = layoutSelector.getChildAt(0);
            require(layoutTrigger[0].getHeight() >= PodUi.dp(context, 48),
                    "Keep an accessible input target for the compact value");
        });
        onUi(host, () -> require(layoutTrigger[0].performClick(), "Open the layout choices immediately"));
        host.waitForIdleSync();
        onUi(host, () -> {
            View landscape = findMenuOption(decor, "Landscape");
            require(landscape != null && landscape.getWidth() * 2 < decor.getWidth(),
                    "One click opens the choices in a content-width popup");
        });
        capture(host, context, "automation-expanded.png");
        if ("landscape".equals(viewport)) capture(host, context, "automation-choices.png");
        host.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
        host.waitForIdleSync();
        capture(host, context, "automation-editor.png");
        onUi(host, () -> require(!((PerAppAutomationsActivity) activity).hasUnsavedChanges(),
                "Browsing the choices modified the rule"));
        host.runOnMainSync(activity::onBackPressed);
        host.waitForIdleSync();
        // In portrait the display cards fill the first screen and scroll away; go to the first rule.
        onUi(host, () -> ((AutomationRuleList) decor.findViewWithTag("automation-rule-list")).scrollToRule(0, 0));
        host.waitForIdleSync();
        onUi(host, () -> {
            require(hasText(decor, "Add automation") && decor.findViewWithTag("automation-trigger-divider") == null,
                    "Back did not return to the saved rules");
            checkSearchControls(decor, false);
            requireColumns(decor.findViewWithTag("automation-rule-list"), viewport);
            View row = findSettingsRow(decor);
            require(row != null && hasIcon(row), "Saved Settings row or icon missing");
        });
        capture(host, context, "automation-list.png");
        if ("portrait".equals(viewport)) checkPortraitResults(host, activity);
    }

    private static void captureEligibleAi3dApp(Instrumentation host, Context context) throws java.io.IOException {
        android.content.pm.PackageManager manager = context.getPackageManager();
        java.util.Set<String> packages = new java.util.LinkedHashSet<>(java.util.List.of(
                "com.android.chrome", "com.google.android.deskclock", "com.android.deskclock",
                "com.google.android.calculator", "com.android.calculator2"));
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        manager.queryIntentActivities(launcher, 0).forEach(info -> packages.add(info.activityInfo.packageName));
        java.util.Set<String> configured = PerAppAutomationSettings.load(context).keySet();
        String pkg = packages.stream().filter(candidate -> !configured.contains(candidate) && !Ai3dRules.excluded(candidate)
                        && Ai3dRules.packageName(candidate) && manager.getLaunchIntentForPackage(candidate) != null)
                .findFirst().orElseThrow(() -> new AssertionError("No launchable AI 3D example on the emulator"));
        String label;
        try {
            label = manager.getApplicationLabel(manager.getApplicationInfo(pkg, 0)).toString();
        } catch (android.content.pm.PackageManager.NameNotFoundException disappeared) {
            throw new AssertionError(disappeared);
        }
        android.content.SharedPreferences store = context.getSharedPreferences(Ai3dSettings.STORE, 0);
        java.util.Set<String> originalRules = store.getStringSet(Ai3dSettings.KEY, null);
        java.util.Map<String, Integer> rules = new java.util.HashMap<>(Ai3dSettings.load(context));
        rules.put(pkg, Ai3dRules.ENABLE);
        Intent page = new Intent(context, PerAppAutomationsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("automation_package", pkg);
        try {
            require(store.edit().putStringSet(Ai3dSettings.KEY, Ai3dRules.encode(rules)).commit(),
                    "Could not seed the enabled AI 3D rule");
            android.app.Activity activity = host.startActivitySync(page);
            try {
                host.waitForIdleSync();
                onUi(host, () -> {
                    View decor = activity.getWindow().getDecorView();
                    ViewGroup card = decor.findViewWithTag("automation-editor-card");
                    require(card != null && hasText(card.getChildAt(0), label), "AI 3D example opened the wrong app");
                    View action = card.findViewWithTag("automation-rule-AI 3D");
                    require(action != null && action.isShown() && hasText(action, "On")
                                    && hasText(action, "3D display mode"),
                            "Eligible app must show the enabled AI 3D action and its output requirement");
                });
                capture(host, context, "automation-ai3d.png");
                host.runOnMainSync(activity::onBackPressed);
                host.waitForIdleSync();
                onUi(host, () -> {
                    View decor = activity.getWindow().getDecorView();
                    // The rule is Single-window's, so the All tab names its window mode.
                    View row = findSavedRow(decor.findViewWithTag("automation-rule-list"), label,
                            "Single-window: AI 3D on");
                    require(row != null && row.isShown(), "Saved list row must show AI 3D on for Single-window");
                    requireBoldLabel(row, "Single-window:");
                });
            } finally {
                host.runOnMainSync(activity::finish);
            }
        } finally {
            require(store.edit().putStringSet(Ai3dSettings.KEY, originalRules).commit(), "Could not restore AI 3D rules");
        }
    }

    static void checkLargeSavedList(Instrumentation host, Context context, String viewport) throws java.io.IOException {
        var positions = context.getSharedPreferences(WindowPositionSettings.STORE, 0);
        var original = positions.getStringSet(WindowPositionSettings.KEY, null);
        var policies = context.getSharedPreferences(PerAppAutomationSettings.STORE, 0);
        var originalScopes = policies.getStringSet(PerAppAutomationSettings.LAYOUT_SCOPE, null);
        var originalFans = policies.getStringSet(PerAppAutomationSettings.FAN, null);
        Map<String, Integer> rules = new java.util.HashMap<>();
        for (int i = 1000; i < 1200; i++) rules.put("qa.rows.app" + i, WindowPositionRules.CENTER);
        rules.put(context.getPackageName(), WindowPositionRules.CENTER);
        Activity[] current = new Activity[1];
        try {
            require(WindowPositionSettings.save(context, rules), "Could not seed the large saved list");
            int total = PerAppAutomationSettings.load(context).size();
            current[0] = host.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            host.waitForIdleSync();
            View decor = current[0].getWindow().getDecorView();
            View view = decor.findViewWithTag("automation-rule-list");
            int columns = expectedColumns(viewport);
            onUi(host, () -> {
                require(view != null && view.isShown() && decor.findViewWithTag("automation-editor-card") == null,
                        "Measure the list-only view");
                requireColumns(view, viewport);
                // In portrait the display cards and the App groups section fill the first screen, so no rule
                // may be attached yet; the attached rows are checked again once the list scrolls to the first rule.
                int attached = savedRows(view).size();
                require(attached <= columns * (view.getHeight() / PodUi.dp(view.getContext(), 48) + 2),
                        "Render only the visible saved cards");
                require(hasText(decor, context.getResources().getQuantityString(R.plurals.automation_rules_shown,
                        total, total)), "The count must include offscreen saved rules");
            });
            AbsListView list = (AbsListView) view;
            var metrics = new android.os.Bundle();
            var seen = new IdentityHashMap<View, String>();
            // The display cards sit over the top of the list and scroll away; count the rules a screen
            // shows once they have (in portrait they fill most of the first screen).
            onUi(host, () -> ((AutomationRuleList) list).scrollToRule(0, 0));
            host.waitForIdleSync();
            onUi(host, () -> {
                inspectVisibleRules(list, current[0], seen);
                long full = savedRows(list).stream().filter(AutomationsInstrumentation::fullyVisible).count();
                require(full >= 2, "Expected complete saved rows once the display cards scroll away");
                int shown = savedRows(list).size();
                require(shown > 0 && shown <= columns * (list.getHeight() / PodUi.dp(list.getContext(), 48) + 2),
                        "Render only the visible saved cards once the list reaches the rules");
                metrics.putInt("fully_visible_saved_rows_" + viewport, (int) full);
                metrics.putInt("total_saved_rows_" + viewport, total);
                metrics.putInt("attached_saved_rows_" + viewport, savedRows(list).size());
            });
            capture(host, context, "automation-large-list.png");
            if ("widescreen".equals(viewport)) checkGridKeys(host, list, columns);
            int clip = PodUi.dp(list.getContext(), 9);
            moveList(host, list, 85, -clip);
            onUi(host, () -> inspectVisibleRules(list, current[0], seen));
            moveList(host, list, 174, -clip);
            Anchor[] before = new Anchor[1];
            String[] opened = new String[1];
            onUi(host, () -> {
                View reused = inspectVisibleRules(list, current[0], seen);
                before[0] = anchor(list);
                require(list.getFirstVisiblePosition() - ((AutomationRuleList) list).spacers() == 174
                                && before[0].offset() == -clip,
                        "Open a rule with a partially visible row at the top");
                require(reused != null, "Recycle an existing row view for a different saved rule");
                opened[0] = label(reused);
                require(clickSavedRow(list, reused), "Activate the recycled row");
            });
            host.waitForIdleSync();
            onUi(host, () -> {
                ViewGroup card = decor.findViewWithTag("automation-editor-card");
                require(card != null && card.isShown() && hasText(card.getChildAt(0), opened[0]),
                        "The recycled row opens its currently displayed app");
            });
            ViewGroup selector = decor.findViewWithTag("automation-position-value");
            chooseOption(host, decor, selector, "Top center");
            requireDirtyRule(host, current[0], opened[0]);
            Activity previous = current[0];
            Instrumentation.ActivityMonitor monitor = host.addMonitor(previous.getClass().getName(), null, false);
            try {
                host.runOnMainSync(previous::recreate);
                Activity replacement = host.waitForMonitorWithTimeout(monitor, 7000);
                require(replacement != null && replacement != previous, "Recreate the edited activity");
                current[0] = replacement;
            } finally {
                host.removeMonitor(monitor);
            }
            host.waitForIdleSync();
            requireDirtyRule(host, current[0], opened[0]);
            // Discard the restored draft through the same Back dialog used from the app.
            host.runOnMainSync(current[0]::onBackPressed);
            host.waitForIdleSync();
            onUi(host, () -> {
                for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
                    if (!hasText(window, "Unsaved changes")) continue;
                    View discard = findOption(window, "Discard changes");
                    if (discard != null && discard.performClick()) return;
                }
                throw new AssertionError("Discard the edited rule through the Back dialog");
            });
            host.waitForIdleSync();
            Activity restored = current[0];
            View restoredDecor = restored.getWindow().getDecorView();
            AbsListView restoredList = restoredDecor.findViewWithTag("automation-rule-list");
            onUi(host, () -> require(before[0].equals(anchor(restoredList)),
                    "Back restores the same saved app and its clipped pixel offset after recreation"));
            if ("landscape".equals(viewport))
                checkSaveAndBack(host, (PerAppAutomationsActivity) restored, restoredList, opened[0], before[0]);
            ViewGroup pair = restoredDecor.findViewWithTag("automation-header-filters");
            EditText search = (EditText) pair.getChildAt(0);
            onUi(host, () -> search.setText("qa"));
            host.waitForIdleSync();
            onUi(host, () -> {
                require(restoredList.getFirstVisiblePosition() == 0 && anchor(restoredList).offset() == 0
                                && findSavedRow(restoredList, "qa.rows.app1000", "Center") != null,
                        "Changing the query starts the new result list at its first row");
                require(hasText(restoredDecor, "200 rules shown"), "All 200 synthetic rules should match");
            });
            String target = "qa.rows.app1199";
            for (String query : List.of(target, "toolk", "TOOL inai")) {
                onUi(host, () -> search.setText(query));
                host.waitForIdleSync();
                onUi(host, () -> {
                    String match = target.equals(query) ? target : "INAIR OS Toolkit";
                    List<View> rows = savedRows(restoredList);
                    require(rows.size() == 1 && match.equals(label(rows.get(0))) && fullyVisible(rows.get(0))
                                    && restoredList.getFirstVisiblePosition() == 0,
                            "Word-start search must show the sole matching app for " + query);
                });
            }
            checkManageToolbar(host, restored, restoredList);
            if ("widescreen".equals(viewport)) {
                checkChooseAppSearch(host, restored);
                checkThousandItemAdapter(host, restoredList);
                metrics.putInt("adapter_rules_browsed", 1000);
            }
            metrics.putInt("saved_rules_searched", 200);
            host.sendStatus(0, metrics);
        } finally {
            if (current[0] != null) host.runOnMainSync(current[0]::finish);
            require(positions.edit().putStringSet(WindowPositionSettings.KEY, original).commit(),
                    "Restore the original saved list after the large fixture");
            if ("landscape".equals(viewport)) require(policies.edit()
                    .putStringSet(PerAppAutomationSettings.LAYOUT_SCOPE, originalScopes)
                    .putStringSet(PerAppAutomationSettings.FAN, originalFans).commit(),
                    "Restore scope and fan preference keys after exercising Save");
        }
    }

    /** Uses only APIs older builds have, so 923 fails here for the missing switch rather than a link error. */
    /**
     * The "rules aren't running" line, per-action result lines (amber when skipped), the card's issue
     * line, the per-app gesture mode action, the Gesture mode filter and Test.
     */
    static void check927(Instrumentation host, Context context) throws java.io.IOException {
        long now = System.currentTimeMillis();
        String pkg = "com.android.settings";
        var skipped = new AutomationResults.Result(now - 2 * 60_000L - 5_000L, AutomationResults.SKIPPED,
                AutomationResults.NEEDS_MULTI, WindowPositionRules.CENTER);
        var applied = new AutomationResults.Result(now - 2 * 60_000L, AutomationResults.APPLIED,
                AutomationResults.NONE, 5);
        var decoded = AutomationResults.decode(List.of(
                AutomationResults.encode(pkg, AutomationResults.POSITION, skipped),
                AutomationResults.encode(pkg, AutomationResults.GESTURE, applied),
                "damaged", "qa.bad\u001f" + AutomationResults.ACTIONS + "\u001f1\u001f1\u001f0\u001f0"));
        require(decoded.size() == 1 && skipped.equals(decoded.get(pkg)[AutomationResults.POSITION])
                        && applied.equals(decoded.get(pkg)[AutomationResults.GESTURE]),
                "Results round trip and damaged entries are dropped");
        require("Skipped 2 min ago: needs Multi-window".equals(AutomationResults.line(skipped, now, java.util.Locale.US))
                        && "Applied 2 min ago".equals(AutomationResults.line(applied, now, java.util.Locale.US)),
                "Result lines read naturally");
        require("Skipped 2 min ago · Window position: needs Multi-window".equals(
                        AutomationResults.cardIssue(decoded.get(pkg), now, java.util.Locale.US))
                        && AutomationResults.cardIssue(new AutomationResults.Result[]{null, null, applied, null, null},
                                now, java.util.Locale.US) == null
                        && AutomationResults.cardIssue(new AutomationResults.Result[]{null, null, null, null,
                                new AutomationResults.Result(now, AutomationResults.SKIPPED, AutomationResults.MANUAL, 5)},
                                now, java.util.Locale.US) == null,
                "The card names a skipped action; a manual change is not an issue");
        require(PerAppAutomationSettings.validGestureIndex(GestureModeOrder.NATIVE)
                        && PerAppAutomationSettings.validGestureIndex(4)
                        && !PerAppAutomationSettings.validGestureIndex(CircularGestureView.Mode.WINDOW_DISTANCE.ordinal())
                        && PerAppAutomationSettings.validModes(java.util.Set.of(pkg + "\u001f5"), PerAppAutomationSettings.GESTURE)
                        && !PerAppAutomationSettings.validModes(java.util.Set.of(pkg + "\u001f9"), PerAppAutomationSettings.GESTURE),
                "Gesture rules take Native and the custom modes, never Window distance");
        require("Media".equals(PerAppAutomationsActivity.gestureLabel(5))
                        && "Native Air Mouse".equals(PerAppAutomationsActivity.gestureLabel(0)),
                "Gesture mode names");
        Map<String, PerAppAutomationSettings.Rule> before = PerAppAutomationSettings.load(context);
        PerAppAutomationSettings.Rule original = before.getOrDefault(pkg, PerAppAutomationSettings.DEFAULT);
        PerAppAutomationSettings.Rule seeded = new PerAppAutomationSettings.Rule(original.layout(), original.layoutScope(),
                WindowPositionRules.CENTER, original.ai3d(), original.fan(), original.ai3dScope()).withGesture(5);
        Activity[] current = new Activity[1];
        try {
            require(PerAppAutomationSettings.save(context, pkg, original, seeded), "Could not seed the gesture rule");
            require(PerAppAutomationSettings.load(context).get(pkg).gesture() == 5, "Save keeps the gesture rule");
            current[0] = host.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(PerAppAutomationsActivity.EXTRA_PACKAGE, pkg));
            host.waitForIdleSync();
            Activity editor = current[0];
            View decor = editor.getWindow().getDecorView();
            onUi(host, () -> {
                View notice = decor.findViewWithTag("automation-running-notice");
                require(visible(notice) && hasText(notice, "Rules aren't running: Shizuku or Root isn't connected.")
                                && hasText(notice, "Connect"),
                        "Say that rules aren't running without Shizuku or Root");
                View gesture = decor.findViewWithTag("automation-rule-Gesture mode");
                require(visible(gesture) && hasText(gesture, "While focused") && hasText(gesture, "Set gesture mode to")
                                && hasText(gesture, "Media") && visible(decor.findViewWithTag("automation-gesture-note")),
                        "Show the gesture mode action with its condition and note");
                View test = decor.findViewWithTag("automation-test");
                require(visible(test) && test.isEnabled() && test.getHeight() >= PodUi.dp(context, 48),
                        "Show Test for a saved rule");
                require(!visible(decor.findViewWithTag("automation-result-" + AutomationResults.POSITION)),
                        "No result line before the helper reports one");
            });
            setField(editor, "results", decoded);
            setField(editor, "indexedRules", null);  // as readResults does, so the cards pick the results up too
            host.runOnMainSync(() -> invoke(editor, "syncRows"));
            host.waitForIdleSync();
            // Window position is on the Multi-window tab, and so is its result line.
            onUi(host, () -> require(decor.findViewWithTag("automation-edit-multi").performClick(), "Open the Multi-window tab"));
            host.waitForIdleSync();
            onUi(host, () -> {
                TextView position = decor.findViewWithTag("automation-result-" + AutomationResults.POSITION);
                TextView gesture = decor.findViewWithTag("automation-result-" + AutomationResults.GESTURE);
                require(visible(position) && position.getText().toString().replace(' ', ' ')
                                .matches("Skipped \\d+ min ago: needs Multi-window")
                                && position.getCurrentTextColor() == PodUi.WARNING,
                        "Show the skipped position result in amber");
                require(visible(gesture) && gesture.getText().toString().replace(' ', ' ')
                                .matches("Applied \\d+ min ago")
                                && gesture.getCurrentTextColor() == PodUi.SECONDARY,
                        "Show the applied gesture result");
            });
            capture(host, context, "automation-results.png");
            View[] trigger = new View[1];
            onUi(host, () -> trigger[0] = ((ViewGroup) decor.findViewWithTag("automation-gesture-value")).getChildAt(0));
            onUi(host, () -> require(trigger[0].performClick(), "Open the gesture mode choices"));
            host.waitForIdleSync();
            onUi(host, () -> {
                View trackpad = findMenuOption(decor, "Trackpad");
                require(trackpad != null && trackpad.performClick(), "Choose Trackpad");
            });
            host.waitForIdleSync();
            onUi(host, () -> {
                require(((PerAppAutomationsActivity) editor).hasUnsavedChanges()
                                && !visible(decor.findViewWithTag("automation-result-" + AutomationResults.GESTURE))
                                && !decor.findViewWithTag("automation-test").isEnabled(),
                        "An edited action hides its old result and Test waits for Save");
            });
            host.runOnMainSync(() -> decor.findViewWithTag("automation-header-discard") .performClick());
            host.waitForIdleSync();
            onUi(host, () -> require(!((PerAppAutomationsActivity) editor).hasUnsavedChanges()
                    && decor.findViewWithTag("automation-test").isEnabled(), "Discard restores Test"));
            onUi(host, () -> require(decor.findViewWithTag("automation-test").performClick(), "Run Test"));
            long until = android.os.SystemClock.uptimeMillis() + 5000;
            boolean[] done = {false};
            while (!done[0] && android.os.SystemClock.uptimeMillis() < until) {
                android.os.SystemClock.sleep(150);
                host.runOnMainSync(() -> done[0] = decor.findViewWithTag("automation-test").isEnabled());
            }
            require(done[0], "Test answers without a helper and re-enables");
            host.runOnMainSync(editor::onBackPressed);
            host.waitForIdleSync();
            onUi(host, () -> {
                View row = findSavedRow(decor, "Settings", "Gesture: Media");
                require(row != null, "The card summary names the gesture mode");
                TextView status = row.findViewWithTag("automation-rule-status");
                String text = status == null ? "" : status.getText().toString().replace(' ', ' ');
                require(text.startsWith("Skipped ") && text.endsWith(" min ago · Window position: needs Multi-window")
                                && status.getCurrentTextColor() == PodUi.WARNING,
                        "The card shows the skipped action in amber (" + text + ")");
            });
            capture(host, context, "automation-results-list.png");
            onUi(host, () -> {
                PodUi.Selector filter = findSelector(decor, "Filter automation rules");
                require(filter != null && java.util.Arrays.asList((String[]) readField(filter, "labels"))
                                .contains("Gesture mode"), "Filter by gesture mode");
            });
            host.runOnMainSync(editor::finish);
            current[0] = host.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(PerAppAutomationsActivity.EXTRA_PACKAGE, context.getPackageName()));
            host.waitForIdleSync();
            View own = current[0].getWindow().getDecorView();
            onUi(host, () -> require(own.findViewWithTag("automation-rule-Gesture mode") == null,
                    "Toolkit's own rule has no gesture mode action"));
        } finally {
            if (current[0] != null) host.runOnMainSync(current[0]::finish);
            require(PerAppAutomationSettings.save(context, pkg, PerAppAutomationSettings.load(context)
                    .getOrDefault(pkg, PerAppAutomationSettings.DEFAULT), original), "Restore the Settings rule");
        }
    }

    /**
     * The External display section (connect and disconnect cards), the immediate-save connect editor
     * with its Run now, the Run now button at the far left of an app rule (outlined, with "Save to run your changes"
     * while edits are unsaved), and the connect card's skipped-result line.
     */
    static void check928(Instrumentation host, Context context) throws java.io.IOException {
        var store = context.getSharedPreferences(PerAppAutomationSettings.STORE, 0);
        java.util.Map<String, ?> before = new java.util.HashMap<>(store.getAll());
        require(!ConnectAutomation.save(context, new ConnectAutomation.Rule(5, -1, "", true))
                        && !ConnectAutomation.save(context, new ConnectAutomation.Rule(0, 9, "", true))
                        && ConnectAutomation.validGesture(5) && !ConnectAutomation.validGesture(9),
                "Invalid glasses-connect settings are rejected");
        String pkg = "com.android.settings";
        Map<String, PerAppAutomationSettings.Rule> rules = PerAppAutomationSettings.load(context);
        PerAppAutomationSettings.Rule original = rules.getOrDefault(pkg, PerAppAutomationSettings.DEFAULT);
        Activity[] current = new Activity[1];
        try {
            require(ConnectAutomation.save(context, ConnectAutomation.DEFAULT), "Start from an empty connect rule");
            require(PerAppAutomationSettings.save(context, pkg, original, new PerAppAutomationSettings.Rule(original.layout(),
                    original.layoutScope(), WindowPositionRules.CENTER, original.ai3d(), original.fan(), original.ai3dScope())),
                    "Seed an app rule");
            current[0] = host.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            host.waitForIdleSync();
            Activity page = current[0];
            View decor = page.getWindow().getDecorView();
            onUi(host, () -> {
                View section = decor.findViewWithTag("automation-display-section");
                View connect = decor.findViewWithTag("automation-connect-card");
                View disconnect = decor.findViewWithTag("automation-disconnect-card");
                require(visible(section) && hasText(section, "EXTERNAL DISPLAY") && hasText(section, "WHEN AN APP OPENS"),
                        "Show the External display section above the app rules");
                require(visible(connect) && hasText(connect, "When an external display connects")
                                && hasText(connect, "Not set · Tap to choose actions")
                                && !connect.findViewWithTag("automation-connect-switch").isEnabled(),
                        "An empty connect card invites a tap and its switch waits for an action");
                require(visible(disconnect) && hasText(disconnect, "When an external display disconnects")
                                && hasText(disconnect, "Set in Widget Deck ·") && hasText(disconnect, "Change"),
                        "The disconnect card points to Widget Deck");
                require(connect.getHeight() >= PodUi.dp(context, 48) && disconnect.getHeight() >= PodUi.dp(context, 48),
                        "Display cards keep 48 dp targets");
            });
            capture(host, context, "automation-display-list.png");
            // Each card has a ⋮ menu (Edit, Run now, Remove automation); Manage defaults ends with Remove all.
            onUi(host, () -> {
                View row = findSavedRow(decor, "Settings", "Center");
                View more = row == null ? null : row.findViewWithTag("automation-rule-more");
                require(visible(more) && more.getHeight() >= PodUi.dp(context, 48) && more.getContentDescription() != null
                                && visible(decor.findViewWithTag("automation-connect-more")),
                        "Cards show a ⋮ menu button with a 48 dp target");
                require(more.performClick(), "Open the card menu");
            });
            host.waitForIdleSync();
            onUi(host, () -> {
                View menu = globalTagged("automation-card-menu");
                View row = findSavedRow(decor, "Settings", "Center");
                View more = row.findViewWithTag("automation-rule-more");
                require(menu != null && menu.getRootView() != decor, "The card menu opens as its own small popup");
                TextView title = menu.findViewWithTag("automation-menu-title");
                require(title != null && "When Settings opens".equals(title.getText().toString().replace(' ', ' ')),
                        "The menu names the automation (" + (title == null ? null : title.getText()) + ")");
                TextView edit = menu.findViewWithTag("automation-menu-edit");
                TextView run = menu.findViewWithTag("automation-menu-run");
                TextView remove = menu.findViewWithTag("automation-menu-remove");
                require(edit != null && "Edit".contentEquals(edit.getText()) && run != null
                                && (PerAppAutomationsActivity.RUN_NOW.contentEquals(run.getText())
                                    || PerAppAutomationsActivity.OPEN_APP.contentEquals(run.getText()))
                                && remove != null && "Remove automation".contentEquals(remove.getText())
                                && remove.getCurrentTextColor() == PodUi.ERROR,
                        "The card menu offers Edit, Run now and a red Remove automation");
                require(edit.getHeight() >= PodUi.dp(context, 48) && remove.getHeight() >= PodUi.dp(context, 48)
                                && edit.getCompoundDrawablesRelative()[0] != null
                                && remove.getCompoundDrawablesRelative()[0] != null,
                        "Menu rows have icons and 48 dp targets");
                require(findOption(menu.getRootView(), "Cancel") == null, "The menu has no Cancel button (tap outside closes it)");
                int menuRight = screenX(menu) + menu.getWidth(), moreRight = screenX(more) + more.getWidth();
                require(Math.abs(menuRight - moreRight) <= PodUi.dp(context, 8)
                                && Math.abs(screenY(menu) - screenY(more) - more.getHeight()) <= PodUi.dp(context, 8)
                                        || screenY(menu) + menu.getHeight() <= screenY(more) + PodUi.dp(context, 8),
                        "The menu opens beside its ⋮ (menu right " + menuRight + ", ⋮ right " + moreRight + ")");
            });
            capture(host, context, "automation-card-menu.png");
            host.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
            host.waitForIdleSync();
            onUi(host, () -> require(globalTagged("automation-card-menu") == null, "Back closes the card menu"));
            onUi(host, () -> require(decor.findViewWithTag("automation-manage-defaults").performClick(), "Open Manage defaults"));
            host.waitForIdleSync();
            onUi(host, () -> {
                View removeAll = globalTagged("automation-remove-all");
                require(removeAll != null && hasText(removeAll, "Remove all automations"),
                        "Manage defaults ends with Remove all automations");
                View root = removeAll.getRootView();
                require(hasText(root, "Manage defaults") && hasText(root, "Defaults") && hasText(root, "Clear rules")
                                && findOption(root, "Done") != null && findOption(root, "Cancel") == null
                                && findOption(root, "Save defaults") == null,
                        "Manage defaults has Defaults and Clear rules sections and one Done button");
                TextView count = removeAll.findViewWithTag("automation-remove-all-count");
                require(removeAll.isEnabled() && count != null && count.getText().toString().matches("\\d+ automations?"),
                        "Remove all says how many automations it removes (" + (count == null ? null : count.getText()) + ")");
                View layouts = root.findViewWithTag("automation-clear-layouts");
                View positions = root.findViewWithTag("automation-clear-positions");
                TextView positionsCount = root.findViewWithTag("automation-clear-positions-count");
                require(layouts != null && positions != null && layouts.getHeight() >= PodUi.dp(context, 48)
                                && positions.isEnabled() && positionsCount != null
                                && positionsCount.getText().toString().matches("\\d+ apps?"),
                        "Clear rows are 48 dp rows that say how many apps they affect");
                int left = screenX(layouts) - screenX(root);
                int right = screenX(root) + root.getWidth() - screenX(layouts) - layouts.getWidth();
                // When the dialog scrolls, its rail takes room on the right (gap rule); compare without it.
                View scroll = (View) layouts.getParent().getParent();
                int rail = scroll.getPaddingRight() - scroll.getPaddingLeft();
                require(Math.abs(left - (right - rail)) <= PodUi.dp(context, 4),
                        "Manage defaults keeps even side padding (left " + left + ", right " + right + ", rail " + rail + ")");
                int panelId = root.getResources().getIdentifier("buttonPanel", "id", "android");
                View panel = panelId == 0 ? null : root.findViewById(panelId);
                require(panel != null && !panel.isVerticalScrollBarEnabled(),
                        "The dialog's button bar draws no scroll track beside Done");
            });
            capture(host, context, "automation-manage-defaults.png");
            // Each window mode has its own AI 3D rule, so the AI 3D window-mode default is gone.
            onUi(host, () -> require(findSelector(globalTagged("automation-remove-all").getRootView(),
                    "AI 3D window modes") == null, "Manage defaults has no AI 3D window-mode default"));
            onUi(host, () -> require(findOption(globalTagged("automation-remove-all").getRootView(), "Done").performClick(),
                    "Done closes Manage defaults"));
            host.waitForIdleSync();
            onUi(host, () -> require(decor.findViewWithTag("automation-connect-card").performClick(), "Open the connect editor"));
            host.waitForIdleSync();
            onUi(host, () -> {
                // "When INAIR Home or an app is in front" (it never needed Home alone).
                require(hasText(decor, "HDMI, USB-C DisplayPort, XR glasses or Pod Miracast")
                                && hasText(decor, "When INAIR Home or an app is in front")
                                && !hasText(decor, "After INAIR Home is showing")
                                && visible(decor.findViewWithTag("automation-connect-note"))
                                && !decor.findViewWithTag("automation-connect-run").isEnabled()
                                && !decor.findViewWithTag("automation-connect-clear").isEnabled(),
                        "The connect editor shows its condition and note; Run now and Clear wait for an action");
            });
            View[] trigger = new View[1];
            onUi(host, () -> trigger[0] = ((ViewGroup) decor.findViewWithTag("automation-connect-open")).getChildAt(0));
            onUi(host, () -> require(trigger[0].performClick(), "Open the Open choices"));
            host.waitForIdleSync();
            onUi(host, () -> {
                View option = findMenuOption(decor, "Window Controls");
                require(option != null && option.performClick(), "Choose Window Controls");
            });
            host.waitForIdleSync();
            // The connect editor keeps a draft with Save and Discard in the top bar, like app rules.
            require(ConnectAutomation.load(context).open() == ConnectAutomation.NOTHING
                    && ((PerAppAutomationsActivity) page).hasUnsavedChanges(), "The choice waits for Save");
            onUi(host, () -> require(visible(decor.findViewWithTag("automation-header-save"))
                            && visible(decor.findViewWithTag("automation-header-discard"))
                            && !decor.findViewWithTag("automation-connect-run").isEnabled()
                            && visible(decor.findViewWithTag("automation-run-hint"))
                            && decor.findViewWithTag("automation-connect-clear").isEnabled()
                            && !visible(decor.findViewWithTag("automation-connect-skip")),
                    "Unsaved: Save and Discard show, Run now waits; Window Controls has no skip choice"));
            onUi(host, () -> trigger[0] = ((ViewGroup) decor.findViewWithTag("automation-connect-open")).getChildAt(0));
            onUi(host, () -> require(trigger[0].performClick(), "Open the Open choices again"));
            host.waitForIdleSync();
            onUi(host, () -> {
                View option = findMenuOption(decor, "App Drawer");
                require(option != null && option.performClick(), "Choose App Drawer");
            });
            host.waitForIdleSync();
            onUi(host, () -> {
                View skip = decor.findViewWithTag("automation-connect-skip");
                // The choice is a draft until Save, so read the editor's draft, not the store.
                // The draft holds both window modes; read the tab being edited.
                ConnectAutomation.Rule draft = ((ConnectAutomation.Modes) readField(page, "connectDraft"))
                        .in((int) readField(page, "editMode"));
                require(draft != null && draft.open() == ConnectAutomation.APP_DRAWER
                                && ConnectAutomation.load(context).open() == ConnectAutomation.NOTHING && visible(skip)
                                && ((android.widget.CheckBox) skip).isChecked() && skip.getHeight() >= PodUi.dp(context, 48),
                        "Opening the App Drawer offers Skip when an app is already open, on by default");
            });
            capture(host, context, "automation-connect-editor.png");
            onUi(host, () -> require(decor.findViewWithTag("automation-header-save").performClick(), "Save the connect automation"));
            host.waitForIdleSync();
            onUi(host, () -> require(ConnectAutomation.modes(context, ConnectAutomation.Trigger.CONNECT)
                            .in((int) readField(page, "editMode")).open() == ConnectAutomation.APP_DRAWER
                            && visible(decor.findViewWithTag("automation-connect-card"))
                            && !((PerAppAutomationsActivity) page).hasUnsavedChanges(),
                    "Save stores the draft and returns to the list"));
            onUi(host, () -> require(decor.findViewWithTag("automation-connect-card").performClick(), "Reopen the connect editor"));
            host.waitForIdleSync();
            onUi(host, () -> require(decor.findViewWithTag("automation-connect-run").isEnabled()
                    && !visible(decor.findViewWithTag("automation-run-hint")), "A saved action can run now"));
            onUi(host, () -> require(decor.findViewWithTag("automation-connect-run").performClick(), "Run now"));
            long until = android.os.SystemClock.uptimeMillis() + 5000;
            boolean[] done = {false};
            while (!done[0] && android.os.SystemClock.uptimeMillis() < until) {
                android.os.SystemClock.sleep(150);
                host.runOnMainSync(() -> done[0] = decor.findViewWithTag("automation-connect-run").isEnabled());
            }
            require(done[0], "Run now answers without a helper and re-enables");
            host.runOnMainSync(page::onBackPressed);
            host.waitForIdleSync();
            long now = System.currentTimeMillis();
            setField(page, "results", AutomationResults.decode(List.of(AutomationResults.encode(ConnectAutomation.RESULT_KEY,
                    ConnectAutomation.RESULT_OPEN, new AutomationResults.Result(now - 60_000L, AutomationResults.SKIPPED,
                            AutomationResults.CHOOSER, 1)))));
            host.runOnMainSync(() -> invoke(page, "refreshDisplaySection"));
            onUi(host, () -> {
                View connect = decor.findViewWithTag("automation-connect-card");
                TextView status = connect.findViewWithTag("automation-display-status");
                String text = status.getText().toString().replace(' ', ' ');
                require(hasText(connect, "Show: App Drawer") && connect.findViewWithTag("automation-connect-switch").isEnabled()
                                && text.startsWith("Skipped ") && text.endsWith("INAIR's 2D/3D choice didn't finish in time")
                                && status.getCurrentTextColor() == PodUi.WARNING,
                        "The connect card names its actions and shows a skipped run in amber (" + text + ")");
            });
            host.runOnMainSync(page::finish);
            current[0] = host.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(PerAppAutomationsActivity.EXTRA_PACKAGE, pkg));
            host.waitForIdleSync();
            Activity editor = current[0];
            View root = editor.getWindow().getDecorView();
            onUi(host, () -> {
                TextView run = root.findViewWithTag("automation-test");
                View card = root.findViewWithTag("automation-editor-card");
                View back = root.findViewWithTag("automation-editor-back-bottom");
                View tools = (View) back.getParent().getParent();
                require(run != null && "Run now".contentEquals(run.getText()) && run.getBackground() != null
                                && run.getCompoundDrawablesRelative()[0] != null,
                        "Run now is an outlined button with its icon");
                require(Math.abs(screenX(run) - screenX(tools)) <= PodUi.dp(context, 24)
                                && Math.abs(2 * screenX(back) + back.getWidth() - 2 * screenX(tools) - tools.getWidth()) <= 2
                                && card != null,
                        "Run now sits at the far left and Back stays centered");
                require(!visible(root.findViewWithTag("automation-run-hint")), "No hint while nothing is unsaved");
            });
            View[] position = new View[1];
            onUi(host, () -> position[0] = ((ViewGroup) root.findViewWithTag("automation-position-value")).getChildAt(0));
            onUi(host, () -> require(position[0].performClick(), "Open the position choices"));
            host.waitForIdleSync();
            onUi(host, () -> {
                View top = findMenuOption(root, WindowPositionRules.label(WindowPositionRules.TOP_CENTER));
                require(top != null && top.performClick(), "Choose another position");
            });
            host.waitForIdleSync();
            onUi(host, () -> require(!root.findViewWithTag("automation-test").isEnabled()
                    && visible(root.findViewWithTag("automation-run-hint")), "Unsaved edits show Save to run your changes"));
            capture(host, context, "automation-run-unsaved.png");
            host.runOnMainSync(() -> root.findViewWithTag("automation-header-discard").performClick());
            host.waitForIdleSync();
        } finally {
            if (current[0] != null) host.runOnMainSync(current[0]::finish);
            require(PerAppAutomationSettings.save(context, pkg, PerAppAutomationSettings.load(context)
                    .getOrDefault(pkg, PerAppAutomationSettings.DEFAULT), original), "Restore the Settings rule");
            var edit = store.edit();
            // Each window mode's keys (saving writes both).
            for (String key : triggerKeys(ConnectAutomation.Trigger.CONNECT)) {
                Object value = before.get(key);
                if (value == null) edit.remove(key);
                else if (value instanceof Integer number) edit.putInt(key, number);
                else if (value instanceof Boolean flag) edit.putBoolean(key, flag);
                else edit.putString(key, String.valueOf(value));
            }
            require(edit.commit(), "Restore the glasses-connect settings");
        }
    }

    /**
     * The 3D display mode triggers (own settings, window-mode condition, cards and editor), the helper's
     * stereo-change logic, Copy to another app and Recent runs (Pause media on disconnect is gone).
     */
    static void check931(Instrumentation host, Context context) throws java.io.IOException {
        var store = context.getSharedPreferences(PerAppAutomationSettings.STORE, 0);
        java.util.Map<String, ?> before = new java.util.HashMap<>(store.getAll());
        ConnectAutomation.Trigger start = ConnectAutomation.Trigger.MODE3D_START;
        ConnectAutomation.Trigger end = ConnectAutomation.Trigger.MODE3D_END;
        // Settings: each trigger has its own keys; only the 3D triggers keep a window mode.
        require(ConnectAutomation.Trigger.forResultKey("toolkit.mode3d.start") == start
                        && ConnectAutomation.Trigger.forResultKey(ConnectAutomation.RESULT_KEY) == ConnectAutomation.Trigger.CONNECT
                        && start.scoped() && end.scoped() && !ConnectAutomation.Trigger.CONNECT.scoped()
                        && !start.key("open").equals(ConnectAutomation.OPEN) && ConnectAutomation.Trigger.CONNECT.key("open").equals(ConnectAutomation.OPEN),
                "Each display trigger stores its own settings; only the 3D ones have a window mode");
        // The helper's 3D logic, on a helper without a context (it changes nothing on the device).
        PrivilegedUserService helper = new PrivilegedUserService(null);
        host.waitForIdleSync();
        host.runOnMainSync(() -> {
            setField(helper, "controllerEnabled", true);
            Object startTrigger = readField(helper, "mode3dStartTrigger");
            Object endTrigger = readField(helper, "mode3dEndTrigger");
            configureTrigger(startTrigger, ConnectAutomation.APP_DRAWER);
            configureTrigger(endTrigger, ConnectAutomation.WINDOW_CONTROLS);
            stereo(helper, true, true);
            require(pending(startTrigger) < 0 && pending(endTrigger) < 0, "The first stereo flag seen is only a baseline");
            stereo(helper, false, true);
            require(pending(endTrigger) >= 0 && pending(startTrigger) < 0, "A live switch to 2D arms When 3D display mode ends");
            stereo(helper, true, true);
            require(pending(endTrigger) < 0 && pending(startTrigger) < 0,
                    "Switching back before it ran cancels it and arms nothing");
            stereo(helper, false, false);
            require(pending(endTrigger) < 0, "A replayed (not live) change arms nothing");
            stereo(helper, true, true);
            require(pending(startTrigger) >= 0, "A live switch to 3D arms When 3D display mode starts");
            setField(startTrigger, "pendingSince", -1L);
            configureTrigger(endTrigger, ConnectAutomation.NOTHING);
            stereo(helper, false, true);
            require(pending(endTrigger) < 0, "A trigger without actions never waits");
            configureTrigger(startTrigger, ConnectAutomation.APP_DRAWER);
            setField(helper, "controllerEnabled", false);
            stereo(helper, true, true);
            require(pending(startTrigger) < 0, "Nothing arms while the controls are stopped");
        });
        // Each window mode has its own actions; with the mode unknown only actions that are the same in
        // both run (the 3D triggers' window-mode condition became these per-mode actions).
        host.runOnMainSync(() -> {
            Object trigger = readField(helper, "mode3dStartTrigger");
            PrivilegedUserService.TriggerActions drawer = PrivilegedUserService.TriggerActions.NONE
                    .withActions(ConnectAutomation.APP_DRAWER, -2, "", true);
            setTrigger(trigger, drawer, PrivilegedUserService.TriggerActions.NONE);
            require(drawer.equals(forMode(trigger, ExternalShortcutPolicy.SINGLE))
                            && !forMode(trigger, ExternalShortcutPolicy.MULTI).configured()
                            && forMode(trigger, ExternalShortcutPolicy.UNKNOWN) == null,
                    "Each window mode has its own actions; an unknown mode runs none that differ");
            setTrigger(trigger, drawer, drawer);
            require(drawer.equals(forMode(trigger, ExternalShortcutPolicy.UNKNOWN)),
                    "Actions that are the same in both modes run while the mode is unknown");
            setTrigger(trigger, PrivilegedUserService.TriggerActions.NONE, PrivilegedUserService.TriggerActions.NONE);
        });
        // Copy to another app keeps only what the target's editor offers.
        String own = context.getPackageName();
        PerAppAutomationSettings.Rule wide = new PerAppAutomationSettings.Rule(AppPreferences.WindowLayout.ULTRAWIDE,
                PerAppAutomationSettings.MULTI, WindowPositionRules.TOP_CENTER, Ai3dRules.ENABLE,
                PerAppAutomationSettings.UNCHANGED, Ai3dWindowScope.MULTI, 3);
        String settings = "com.android.settings";
        PerAppAutomationSettings.Rule copied = PerAppAutomationSettings.adaptForApp(wide, settings, own);
        require(copied.layout() == AppPreferences.WindowLayout.DEFAULT && copied.layoutScope() == PerAppAutomationSettings.BOTH
                        && copied.ai3d() == (Ai3dRules.excluded(settings) ? Ai3dRules.UNCHANGED : Ai3dRules.ENABLE)
                        && copied.position() == (WindowPositionRules.excluded(settings) ? WindowPositionRules.DEFAULT
                                : WindowPositionRules.TOP_CENTER) && copied.gesture() == 3,
                "Ultra-wide stays with INAIR Space; AI 3D and position follow the target (" + copied + ")");
        PerAppAutomationSettings.Rule landscape = new PerAppAutomationSettings.Rule(AppPreferences.WindowLayout.LANDSCAPE,
                PerAppAutomationSettings.SINGLE, WindowPositionRules.DEFAULT, Ai3dRules.UNCHANGED,
                PerAppAutomationSettings.UNCHANGED, 0, 2);
        PerAppAutomationSettings.Rule toToolkit = PerAppAutomationSettings.adaptForApp(landscape, own, own);
        require(toToolkit.gesture() == PerAppAutomationSettings.UNCHANGED && toToolkit.layoutScope() == PerAppAutomationSettings.BOTH
                        && toToolkit.layout() == AppPreferences.WindowLayout.LANDSCAPE,
                "Toolkit itself takes no gesture mode and no window-mode condition");
        // Recent runs: newest first, every app and trigger.
        long now = System.currentTimeMillis();
        Map<String, AutomationResults.Result[]> seeded = AutomationResults.decode(List.of(
                AutomationResults.encode(settings, AutomationResults.LAYOUT,
                        new AutomationResults.Result(now - 600_000L, AutomationResults.APPLIED, AutomationResults.NONE, 0)),
                AutomationResults.encode(start.resultKey, ConnectAutomation.RESULT_OPEN,
                        new AutomationResults.Result(now - 120_000L, AutomationResults.SKIPPED, AutomationResults.WINDOW_MODE, 2)),
                AutomationResults.encode(ConnectAutomation.Trigger.MODE3D_END.resultKey, ConnectAutomation.RESULT_GESTURE,
                        new AutomationResults.Result(now - 60_000L, AutomationResults.APPLIED, AutomationResults.NONE, 0))));
        List<PerAppAutomationsActivity.RecentRun> runs = PerAppAutomationsActivity.recentRuns(seeded, 40);
        require(runs.size() == 3 && runs.get(0).key().equals(ConnectAutomation.Trigger.MODE3D_END.resultKey)
                        && runs.get(1).key().equals(start.resultKey) && runs.get(2).key().equals(settings)
                        && PerAppAutomationsActivity.recentRuns(seeded, 2).size() == 2,
                "Recent runs lists the latest results newest first, up to its limit");

        Map<String, PerAppAutomationSettings.Rule> rules = PerAppAutomationSettings.load(context);
        PerAppAutomationSettings.Rule original = rules.getOrDefault(settings, PerAppAutomationSettings.DEFAULT);
        String target = copyTarget(context, rules.keySet(), settings);
        PerAppAutomationSettings.Rule targetOriginal = rules.getOrDefault(target, PerAppAutomationSettings.DEFAULT);
        Activity[] current = new Activity[1];
        try {
            for (ConnectAutomation.Trigger trigger : ConnectAutomation.Trigger.values())
                require(ConnectAutomation.save(context, trigger, ConnectAutomation.DEFAULT), "Start with empty display triggers");
            require(!ConnectAutomation.save(context, start, ConnectAutomation.DEFAULT.withOpen(5)),
                    "An invalid action is rejected");
            PerAppAutomationSettings.Rule seed = new PerAppAutomationSettings.Rule(AppPreferences.WindowLayout.DEFAULT,
                    PerAppAutomationSettings.BOTH, WindowPositionRules.CENTER, original.ai3d(), original.fan(), original.ai3dScope());
            require(PerAppAutomationSettings.save(context, settings, original, seed), "Seed an app rule to copy");
            current[0] = host.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            host.waitForIdleSync();
            PerAppAutomationsActivity page = (PerAppAutomationsActivity) current[0];
            View decor = page.getWindow().getDecorView();
            onUi(host, () -> {
                // One 3D display mode card (Starts | Ends) beside the External display card (Connects | Disconnects).
                View section = decor.findViewWithTag("automation-display-section");
                View mode3dCard = decor.findViewWithTag("automation-mode3d-card");
                View display = decor.findViewWithTag("automation-connect-card");
                require(hasText(section, "EXTERNAL DISPLAY") && visible(mode3dCard)
                                && decor.findViewWithTag("automation-mode3d-start-card") == null
                                && decor.findViewWithTag("automation-mode3d-end-card") == null
                                && hasText(mode3dCard, "3D display mode")
                                && hasText(mode3dCard, "Not set · Tap to choose actions")
                                && !mode3dCard.findViewWithTag("automation-connect-switch").isEnabled()
                                && mode3dCard.getHeight() >= PodUi.dp(context, 48),
                        "The 3D display mode card shows beside the External display card, empty until set");
                require(visible(display) && hasText(display, "Disconnects")
                                && decor.findViewWithTag("automation-disconnect-card") == null
                                && decor.findViewWithTag("automation-disconnect-pause") == null,
                        "937: the External display card has a Disconnects line, without Pause media");
            });
            host.waitForIdleSync();
            // With saved rules showing, the display cards sit over the top of the list and scroll away with it.
            awaitUi(host, () -> {
                AutomationRuleList list = decor.findViewWithTag("automation-rule-list");
                View section = decor.findViewWithTag("automation-display-section");
                View rule = firstRule(list);
                return !list.isLayoutRequested() && list.spacers() > 0 && rule != null
                        && rule.getTop() >= section.getBottom();
            }, "The rule list settles below the display cards");
            onUi(host, () -> {
                AutomationRuleList list = decor.findViewWithTag("automation-rule-list");
                View section = decor.findViewWithTag("automation-display-section");
                View rule = firstRule(list);
                require(section.getParent() == list.getParent() && list.spacers() == list.getNumColumns()
                                && list.getPaddingTop() == PodUi.dp(context, 5)
                                && "automation-display-space".equals(list.getChildAt(0).getTag())
                                && rule.getTop() >= section.getBottom()
                                && rule.getTop() - section.getBottom() <= PodUi.dp(context, 12),
                        "The rules start just below the display cards (cards " + section.getHeight()
                                + ", first rule " + rule.getTop() + ")");
            });
            boolean[] scrolls = new boolean[1];
            onUi(host, () -> {
                AutomationRuleList list = decor.findViewWithTag("automation-rule-list");
                scrolls[0] = list.canScrollVertically(1);
                if (scrolls[0]) list.scrollListBy(PodUi.dp(context, 60));
            });
            host.waitForIdleSync();
            if (scrolls[0]) onUi(host, () -> {
                AutomationRuleList list = decor.findViewWithTag("automation-rule-list");
                View section = decor.findViewWithTag("automation-display-section");
                int scrolled = Math.min(list.headerScroll(), section.getHeight());
                View rule = firstRule(list);
                require(scrolled > 0 && Math.abs(section.getTranslationY() + scrolled) <= 1
                                && Math.abs(rule.getTop() - (section.getBottom() + section.getTranslationY())) <= PodUi.dp(context, 12),
                        "Scrolling the list moves the display cards up with it (moved " + scrolled + ", cards at "
                                + section.getTranslationY() + ")");
            });
            if (scrolls[0]) {
                capture(host, context, "automation-mode3d-scrolled.png");
                onUi(host, () -> ((AutomationRuleList) decor.findViewWithTag("automation-rule-list"))
                        .scrollListBy(-PodUi.dp(context, 60)));
            }
            host.waitForIdleSync();
            onUi(host, () -> {
                View recent = decor.findViewWithTag("automation-recent-runs");
                View manage = decor.findViewWithTag("automation-manage-defaults");
                require(visible(recent) && recent.getContentDescription() != null && recent.getWidth() >= PodUi.dp(context, 44)
                                && screenX(recent) + recent.getWidth() <= screenX(manage) + PodUi.dp(context, 2),
                        "A Recent runs clock sits just before Manage defaults");
            });
            capture(host, context, "automation-mode3d-list.png");
            onUi(host, () -> require(decor.findViewWithTag("automation-mode3d-card").performClick(),
                    "Open the 3D display mode editor (Starts)"));
            host.waitForIdleSync();
            onUi(host, () -> {
                // The window-mode condition became the editor's Single-window / Multi-window tabs.
                require(hasText(decor, "When 3D display mode starts") && hasText(decor, "INAIR switches to 3D")
                                && decor.findViewWithTag("automation-connect-scope") == null
                                && visible(decor.findViewWithTag("automation-editor-tabs"))
                                && visible(decor.findViewWithTag("automation-connect-note"))
                                && hasText(decor, "When INAIR Home or an app is in front"),  // Same line
                        "The 3D editor has its title, the window-mode tabs, its note and the shared condition");
                require(decor.findViewWithTag("automation-edit-multi").performClick(), "Open the Multi-window tab");
            });
            host.waitForIdleSync();
            View[] open = new View[1];
            onUi(host, () -> open[0] = ((ViewGroup) decor.findViewWithTag("automation-connect-open")).getChildAt(0));
            onUi(host, () -> require(open[0].performClick(), "Open the Open choices"));
            host.waitForIdleSync();
            onUi(host, () -> {
                View option = findMenuOption(decor, "App Drawer");
                require(option != null && option.performClick(), "Choose App Drawer");
            });
            host.waitForIdleSync();
            require(page.hasUnsavedChanges() && ConnectAutomation.load(context, start).open() == ConnectAutomation.NOTHING,
                    "The 3D editor keeps a draft until Save");
            capture(host, context, "automation-mode3d-editor.png");
            onUi(host, () -> require(decor.findViewWithTag("automation-header-save").performClick(), "Save the 3D automation"));
            host.waitForIdleSync();
            ConnectAutomation.Modes saved = ConnectAutomation.modes(context, start);
            require(saved.multi().open() == ConnectAutomation.APP_DRAWER && !saved.single().configured()
                            && !ConnectAutomation.configured(context, end)
                            && !ConnectAutomation.configured(context, ConnectAutomation.Trigger.CONNECT),
                    "Save stores only this trigger, in its Multi-window tab");
            onUi(host, () -> {
                View card = decor.findViewWithTag("automation-mode3d-card");
                require(hasText(card, "Starts") && hasText(card, "Multi-window: Show: App Drawer")
                                && card.findViewWithTag("automation-connect-switch").isEnabled(),
                        "The card leads with its window mode and can be switched off");
                require(card.findViewWithTag("automation-connect-more").performClick(), "Open the 3D card menu");
            });
            host.waitForIdleSync();
            onUi(host, () -> {
                View menu = globalTagged("automation-card-menu");
                TextView title = menu == null ? null : menu.findViewWithTag("automation-menu-title");
                require(title != null && "3D display mode".equals(title.getText().toString().replace(' ', ' '))
                                && menu.findViewWithTag("automation-menu-run-start") != null
                                && menu.findViewWithTag("automation-menu-run-end") != null,
                        "The 3D card's menu names the card and runs either tab");
            });
            closeCardMenu(host, page);  // check928 covers Back closing it
            // Copy to another app from the app card's menu. Searching hides the display cards (portrait stacks them).
            onUi(host, () -> ((android.widget.EditText) readField(page, "search")).setText("Settings"));
            host.waitForIdleSync();
            onUi(host, () -> {
                View row = findSavedRow(decor, "Settings", "Center");
                require(row != null && row.findViewWithTag("automation-rule-more").performClick(), "Open the app card menu");
            });
            host.waitForIdleSync();
            onUi(host, () -> {
                View menu = globalTagged("automation-card-menu");
                TextView copy = menu == null ? null : menu.findViewWithTag("automation-menu-copy");
                require(copy != null && "Copy to another app".contentEquals(copy.getText()) && copy.isEnabled()
                                && copy.getCompoundDrawablesRelative()[0] != null && copy.getHeight() >= PodUi.dp(context, 48),
                        "The app card menu offers Copy to another app (menu " + (menu != null) + ", row "
                                + (copy == null ? "missing" : copy.getText() + " enabled " + copy.isEnabled()
                                        + " height " + copy.getHeight()) + ")");
            });
            closeCardMenu(host, page);
            PerAppAutomationSettings.Rule source = PerAppAutomationSettings.load(context).get(settings);
            host.runOnMainSync(() -> {
                try {
                    java.lang.reflect.Method copy = PerAppAutomationsActivity.class.getDeclaredMethod("copyRuleTo",
                            String.class, PerAppAutomationSettings.Rule.class, String.class);
                    copy.setAccessible(true);
                    copy.invoke(page, settings, source, target);
                } catch (ReflectiveOperationException failure) {
                    throw new AssertionError(failure);
                }
            });
            // The copy saves on a worker, then the page opens the target's rule.
            awaitUi(host, () -> target.equals(readField(page, "selectedPackage")), "The copied rule opens");
            require(PerAppAutomationSettings.adaptForApp(source, target, own).equals(PerAppAutomationSettings.load(context).get(target))
                            && target.equals(readField(page, "selectedPackage")),
                    "Copy saves the adapted rule for the other app and opens it");
            host.runOnMainSync(page::onBackPressed);
            host.waitForIdleSync();
            onUi(host, () -> ((android.widget.EditText) readField(page, "search")).setText(""));
            host.waitForIdleSync();
            // Recent runs, with the page's own results while no helper answers.
            setField(page, "results", seeded);
            host.runOnMainSync(() -> invoke(page, "refreshDisplaySection"));
            onUi(host, () -> {
                require(decor.findViewWithTag("automation-recent-runs").performClick(), "Open Recent runs");
            });
            awaitUi(host, () -> globalTagged("automation-recent-list") != null, "Recent runs opens");
            onUi(host, () -> {
                View list = globalTagged("automation-recent-list");
                List<View> rows = new ArrayList<>();
                collectTagged(list, "automation-recent-row", rows);
                require(rows.size() == 3 && hasText(rows.get(0), "When 3D display mode ends · Gesture mode")
                                && hasText(rows.get(1), "When 3D display mode starts · Show")
                                && hasText(rows.get(2), "Settings · Window layout")
                                && rows.get(0).getHeight() >= PodUi.dp(context, 48),
                        "Recent runs names each trigger or app and action, newest first");
            });
            capture(host, context, "automation-recent-runs.png");
            onUi(host, () -> require(findOption(globalTagged("automation-recent-list").getRootView(), "Done").performClick(),
                    "Done closes Recent runs"));
            host.waitForIdleSync();
        } finally {
            if (current[0] != null) host.runOnMainSync(current[0]::finish);
            Map<String, PerAppAutomationSettings.Rule> now931 = PerAppAutomationSettings.load(context);
            require(PerAppAutomationSettings.save(context, settings, now931.getOrDefault(settings, PerAppAutomationSettings.DEFAULT),
                    original), "Restore the Settings rule");
            require(PerAppAutomationSettings.save(context, target, PerAppAutomationSettings.load(context)
                    .getOrDefault(target, PerAppAutomationSettings.DEFAULT), targetOriginal), "Restore the copy target's rule");
            var edit = store.edit();
            List<String> keys = new ArrayList<>();
            // Each window mode's keys (saving a trigger writes both).
            for (ConnectAutomation.Trigger trigger : ConnectAutomation.Trigger.values()) keys.addAll(triggerKeys(trigger));
            for (String key : keys) {
                Object value = before.get(key);
                if (value == null) edit.remove(key);
                else if (value instanceof Integer number) edit.putInt(key, number);
                else if (value instanceof Boolean flag) edit.putBoolean(key, flag);
                else edit.putString(key, String.valueOf(value));
            }
            require(edit.commit(), "Restore the display trigger settings");
        }
    }

    private static void closeCardMenu(Instrumentation host, Activity page) {
        host.runOnMainSync(() -> {
            Object menu = readField(page, "cardMenu");
            if (menu instanceof android.widget.PopupWindow popup) popup.dismiss();
        });
        host.waitForIdleSync();
        require(globalTagged("automation-card-menu") == null, "The card menu closes");
    }

    /** The first saved rule card attached to the list (below the header row's empty cells). */
    private static View firstRule(AbsListView list) {
        for (int i = 0; i < list.getChildCount(); i++)
            if ("automation-saved-rule".equals(list.getChildAt(i).getTag())) return list.getChildAt(i);
        return null;
    }

    /** A launchable app other than {@code avoid} and Toolkit, preferring one without a saved rule. */
    private static String copyTarget(Context context, java.util.Set<String> configured, String avoid) {
        android.content.pm.PackageManager manager = context.getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<String> candidates = new ArrayList<>();
        manager.queryIntentActivities(launcher, 0).forEach(info -> candidates.add(info.activityInfo.packageName));
        return candidates.stream().filter(pkg -> !pkg.equals(avoid) && !pkg.equals(context.getPackageName())
                        && Ai3dRules.packageName(pkg) && !configured.contains(pkg)).findFirst()
                .orElseThrow(() -> new AssertionError("No other launchable app to copy to"));
    }

    private static void configureTrigger(Object trigger, int open) {
        PrivilegedUserService.TriggerActions actions = PrivilegedUserService.TriggerActions.NONE
                .withActions(open, -2, "", true);
        setTrigger(trigger, actions, actions);
    }

    /** A display trigger's Single-window and Multi-window actions. */
    private static void setTrigger(Object trigger, PrivilegedUserService.TriggerActions single,
            PrivilegedUserService.TriggerActions multi) {
        try {
            java.lang.reflect.Method set = trigger.getClass().getDeclaredMethod("set",
                    PrivilegedUserService.TriggerActions.class, PrivilegedUserService.TriggerActions.class);
            set.setAccessible(true);
            set.invoke(trigger, single, multi);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static PrivilegedUserService.TriggerActions forMode(Object trigger, int mode) {
        try {
            java.lang.reflect.Method method = trigger.getClass().getDeclaredMethod("forMode", int.class);
            method.setAccessible(true);
            return (PrivilegedUserService.TriggerActions) method.invoke(trigger, mode);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static long pending(Object trigger) {
        return (Long) readField(trigger, "pendingSince");
    }

    private static void stereo(PrivilegedUserService helper, boolean stereo, boolean live) {
        try {
            java.lang.reflect.Method method = PrivilegedUserService.class.getDeclaredMethod("onRendererStereo",
                    boolean.class, boolean.class);
            method.setAccessible(true);
            method.invoke(helper, stereo, live);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static void collectTagged(View view, String tag, List<View> out) {
        if (tag.equals(view.getTag())) out.add(view);
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) collectTagged(group.getChildAt(i), tag, out);
    }

    /**
     * Run automation (choices, edge allowlist, Draw, the runner's checks), Recenter view / App fullscreen
     * when an app opens (model, editor, summary, Manage defaults) and the "automation ran" popup (setting, helper's
     * one-per-run callback).
     */
    static void check932(Instrumentation host, Context context) throws java.io.IOException {
        var store = context.getSharedPreferences(PerAppAutomationSettings.STORE, 0);
        java.util.Map<String, ?> before = new java.util.HashMap<>(store.getAll());
        String settings = "com.android.settings";
        // The runner first: an empty key is not set.
        require(AutomationRunner.status(context, "") == AutomationRunner.Status.NOT_SET
                        && AutomationRunner.status(context, null) == AutomationRunner.Status.NOT_SET,
                "Run automation without a chosen automation says to choose one");
        // The action offered where it runs.
        AppPreferences.ShortcutAction run = AppPreferences.ShortcutAction.RUN_AUTOMATION;
        require(run.code == 22 && AppPreferences.ShortcutAction.fromCode(22) == run
                        && AppPreferences.HomeAction.fromCode(22) == AppPreferences.HomeAction.RUN_AUTOMATION,
                "Run automation is code 22 in both action lists");
        for (int mode : new int[]{ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.MULTI}) {
            for (int source : new int[]{ShortcutActionChoices.SOURCE_LONG_HOME, ShortcutActionChoices.SOURCE_CENTER_HOME,
                    ShortcutActionChoices.SOURCE_CENTER_VOLUME, ShortcutActionChoices.SOURCE_BOTTOM_HOLD, 4, 5, 6,
                    ShortcutActionChoices.DRAW})
                require(ShortcutActionChoices.offered(true, mode, source, run.code),
                        "Run automation is offered with a display (mode " + mode + ", source " + source + ")");
            require(!ShortcutActionChoices.offered(false, mode, ShortcutActionChoices.SOURCE_CENTER_HOME, run.code),
                    "Run automation needs an external display");
            for (int edge = 3; edge <= 6; edge++)
                require(ExternalShortcutPolicy.safeAction(mode, edge, run.code) == run.code,
                        "Edge holds keep Run automation (" + edge + ")");
        }
        require(ShortcutActionChoices.section(run) == ShortcutActionMenu.SECTION_LAUNCH
                        && "Runs one of your saved automations".equals(ShortcutActionChoices.detail(run,
                                ShortcutActionChoices.SOURCE_CENTER_HOME)),
                "Run automation sits with the launch actions and says what it does");
        require(DrawActions.runsInApp(run.code) && !DrawActions.runsInHelper(run.code)
                        && DrawActions.validAutomationKey("toolkit.mode3d.start") && !DrawActions.validAutomationKey("")
                        && !DrawActions.validAutomationKey("not a key"),
                "A drawn gesture runs it in the app, with its automation");
        // Result names and reasons.
        require(AutomationResults.ACTIONS == 19 /* 1119: IR, CLOSE_IR */ && AutomationResults.CLOSES == 10 && AutomationResults.COMPANIONS == 9 /* WAITED, 959: RUN */ && "Recenter view".equals(AutomationResults.actionName(AutomationResults.RECENTER))
                        && "App fullscreen".equals(AutomationResults.actionName(AutomationResults.FULLSCREEN))
                        && "needs the app in front".equals(AutomationResults.reason(AutomationResults.NEEDS_FRONT))
                        && "another window is fullscreen".equals(AutomationResults.reason(AutomationResults.OTHER_FULLSCREEN)),
                "The open actions have result names and reasons");
        // The helper's popup callback: once per run, not for an app's focus-following gesture rule.
        PrivilegedUserService helper = new PrivilegedUserService(null);
        host.waitForIdleSync();
        @SuppressWarnings("unchecked")
        java.util.Map<String, Long> ranAt = (java.util.Map<String, Long>) readField(helper, "automationRanAt");
        recordResult(helper, "qa.ran.app", AutomationResults.GESTURE);
        require(!ranAt.containsKey("qa.ran.app"), "An app's gesture rule doesn't count as a run for the popup");
        recordResult(helper, "qa.ran.app", AutomationResults.LAYOUT);
        long first = ranAt.getOrDefault("qa.ran.app", -1L);
        recordResult(helper, "qa.ran.app", AutomationResults.POSITION);
        require(first > 0 && ranAt.get("qa.ran.app") == first, "One popup per run (15 s apart)");
        recordResult(helper, ConnectAutomation.Trigger.MODE3D_START.resultKey, AutomationResults.GESTURE);
        require(ranAt.containsKey(ConnectAutomation.Trigger.MODE3D_START.resultKey),
                "A display automation's gesture change counts as a run");
        setField(helper, "openActionRules", Map.of("qa.open.app", PerAppAutomationSettings.OPEN_RECENTER));
        require(!(Boolean) invokeResult(helper, "noNewWindowRules"),
                "The new-window engine runs while only open actions are set");

        Map<String, PerAppAutomationSettings.Rule> rules = PerAppAutomationSettings.load(context);
        PerAppAutomationSettings.Rule original = rules.getOrDefault(settings, PerAppAutomationSettings.DEFAULT);
        boolean popupBefore = PerAppAutomationSettings.ranPopup(context);
        Activity[] current = new Activity[1];
        try {
            // Model: the open actions save, load, copy and keep through rebuilt rules.
            PerAppAutomationSettings.Rule recenter = PerAppAutomationSettings.DEFAULT.withOpen(PerAppAutomationSettings.OPEN_RECENTER);
            require(recenter.configured() && !PerAppAutomationSettings.validOpen(4) && PerAppAutomationSettings.validOpen(3),
                    "An open action alone is a rule; only the two actions are valid");
            require(PerAppAutomationSettings.adaptForApp(recenter, "com.duoping.launcher", context.getPackageName()).open() == 0
                            && PerAppAutomationSettings.adaptForApp(recenter, settings, context.getPackageName()).open()
                                    == PerAppAutomationSettings.OPEN_RECENTER,
                    "Copying leaves out open actions for INAIR's launchers");
            PerAppAutomationSettings.Rule rebuilt = recenter.withLayout(PerAppAutomationSettings.SINGLE,
                    AppPreferences.WindowLayout.LANDSCAPE).withAi3d(PerAppAutomationSettings.MULTI, Ai3dRules.ENABLE);
            require(rebuilt.open() == PerAppAutomationSettings.OPEN_RECENTER, "Edited rules keep their open actions");
            require(PerAppAutomationSettings.save(context, settings, original, original.withOpen(PerAppAutomationSettings.OPEN_FULLSCREEN))
                            && PerAppAutomationSettings.load(context).get(settings).open() == PerAppAutomationSettings.OPEN_FULLSCREEN,
                    "The open actions save and load");
            String openSummary = PerAppAutomationsActivity.summary(settings, PerAppAutomationSettings.load(context).get(settings),
                    false, PerAppAutomationsActivity.TAB_MULTI);
            require(openSummary.contains("On open") && openSummary.contains(": Fullscreen"),
                    "The Multi-window card summary says what happens when it opens: " + openSummary);
            // The runner's checks for an app rule.
            require(AutomationRunner.status(context, settings) == AutomationRunner.Status.READY, "A saved rule can run");
            require(PerAppAutomationSettings.setTurnedOff(context, settings, true)
                            && AutomationRunner.status(context, settings) == AutomationRunner.Status.OFF
                            && PerAppAutomationSettings.setTurnedOff(context, settings, false),
                    "A switched-off rule says it's off");
            require(AutomationRunner.status(context, "qa.no.rule.app") == AutomationRunner.Status.REMOVED,
                    "An app without a rule says it was removed");
            ConnectAutomation.Trigger start = ConnectAutomation.Trigger.MODE3D_START;
            require(ConnectAutomation.save(context, start, ConnectAutomation.DEFAULT)
                            && AutomationRunner.status(context, start.resultKey) == AutomationRunner.Status.NO_ACTIONS,
                    "A display automation without actions says so");
            require(ConnectAutomation.save(context, start, ConnectAutomation.DEFAULT.withOpen(ConnectAutomation.APP_DRAWER).withOn(false))
                            && AutomationRunner.status(context, start.resultKey) == AutomationRunner.Status.OFF,
                    "A switched-off display automation says it's off");
            require(ConnectAutomation.save(context, start, ConnectAutomation.DEFAULT.withOpen(ConnectAutomation.APP_DRAWER))
                            && AutomationRunner.status(context, start.resultKey) == AutomationRunner.Status.READY,
                    "A display automation with actions can run");
            List<AutomationRunner.Choice> choices = AutomationRunner.choices(context);
            require(choices.stream().anyMatch(choice -> choice.key().equals(start.resultKey))
                            && choices.stream().anyMatch(choice -> choice.key().equals(settings)
                                    && choice.label().equals("When Settings opens"))
                            && choices.stream().noneMatch(choice -> choice.key().equals(context.getPackageName())),
                    "The picker lists display automations and app rules, not Toolkit itself");
            require("When 3D display mode starts".equals(AutomationRunner.name(context, start.resultKey))
                            && "When an external display disconnects".equals(AutomationRunner.name(context,
                                    ConnectAutomation.DISCONNECT_RESULT_KEY)), "Popups name display automations");

            // Editor: the open actions block.
            current[0] = host.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(PerAppAutomationsActivity.EXTRA_PACKAGE, settings));
            host.waitForIdleSync();
            PerAppAutomationsActivity page = (PerAppAutomationsActivity) current[0];
            View decor = page.getWindow().getDecorView();
            // When it opens is on the Multi-window tab only, so its condition no longer names the mode.
            onUi(host, () -> require(decor.findViewWithTag("automation-edit-multi").performClick(), "Open the Multi-window tab"));
            host.waitForIdleSync();
            onUi(host, () -> {
                View value = decor.findViewWithTag("automation-open-value");
                require(visible(value) && hasText(decor, "When it opens") && hasText(decor, "Then")
                                && visible(decor.findViewWithTag("automation-open-note")),
                        "The editor shows When it opens with its condition and note");
                PodUi.Selector selector = (PodUi.Selector) value;
                // One choice each; the rule already goes fullscreen, so choose Recenter view.
                ((PodUi.Selector.Listener) readField(selector, "listener")).onSelected(1);
            });
            host.waitForIdleSync();
            require(page.hasUnsavedChanges(), "Choosing an open action is a draft");
            capture(host, context, "automation-open-actions.png");
            onUi(host, () -> require(decor.findViewWithTag("automation-header-save").performClick(), "Save the rule"));
            host.waitForIdleSync();
            require(PerAppAutomationSettings.load(context).get(settings).open() == PerAppAutomationSettings.OPEN_RECENTER,
                    "Save stores the open action");
            // Manage defaults: the popup choice and the clear row.
            awaitUi(host, () -> decor.findViewWithTag("automation-manage-defaults") != null
                    && decor.findViewWithTag("automation-manage-defaults").isShown(), "Back on the list after Save");
            onUi(host, () -> require(decor.findViewWithTag("automation-manage-defaults").performClick(), "Open Manage defaults"));
            host.waitForIdleSync();
            onUi(host, () -> {
                android.widget.CheckBox popup = (android.widget.CheckBox) globalTagged("automation-ran-popup");
                View clear = globalTagged("automation-clear-open");
                TextView count = clear == null ? null : clear.findViewWithTag("automation-clear-open-count");
                require(popup != null, "Manage defaults has the popup choice");
                require(popup.isChecked() == PerAppAutomationSettings.ranPopup(context),
                        "The popup choice shows the saved value");
                require(popup.getHeight() >= PodUi.dp(context, 48),
                        "The popup choice is at least 48 dp tall (" + popup.getHeight() + " px, min "
                                + popup.getMinHeight() + ", measured " + popup.getMeasuredHeight() + ", parent "
                                + ((View) popup.getParent()).getClass().getSimpleName() + " "
                                + ((View) popup.getParent()).getHeight() + ", lp " + popup.getLayoutParams().height
                                + ", pad " + popup.getPaddingTop() + "/" + popup.getPaddingBottom() + ")");
                require(clear != null && clear.isEnabled() && count != null
                                && count.getText().toString().matches("\\d+ apps?"),
                        "Manage defaults has Clear recenter and fullscreen rules"
                                + (count == null ? "" : " (" + count.getText() + ")"));
                popup.setChecked(!popup.isChecked());
            });
            host.waitForIdleSync();
            require(PerAppAutomationSettings.ranPopup(context) != popupBefore, "The popup choice saves at once");
            capture(host, context, "automation-manage-932.png");
            onUi(host, () -> require(findOption(globalTagged("automation-ran-popup").getRootView(), "Done").performClick(),
                    "Close Manage defaults"));
            host.waitForIdleSync();
        } finally {
            if (current[0] != null) host.runOnMainSync(current[0]::finish);
            require(PerAppAutomationSettings.save(context, settings, PerAppAutomationSettings.load(context)
                    .getOrDefault(settings, PerAppAutomationSettings.DEFAULT), original), "Restore the Settings rule");
            var edit = store.edit();
            List<String> keys = new ArrayList<>(List.of(PerAppAutomationSettings.RAN_POPUP));
            for (String suffix : List.of(ConnectAutomation.K_OPEN, ConnectAutomation.K_GESTURE, ConnectAutomation.K_APP,
                    ConnectAutomation.K_ON, ConnectAutomation.K_SKIP, ConnectAutomation.K_SCOPE, ConnectAutomation.K_DESKTOP)) {
                keys.add(ConnectAutomation.Trigger.MODE3D_START.key(suffix));
                keys.add(ConnectAutomation.Trigger.MODE3D_START.key(suffix, PerAppAutomationSettings.MULTI));
            }
            for (String key : keys) {
                Object value = before.get(key);
                if (value == null) edit.remove(key);
                else if (value instanceof Integer number) edit.putInt(key, number);
                else if (value instanceof Boolean flag) edit.putBoolean(key, flag);
                else edit.putString(key, String.valueOf(value));
            }
            require(edit.commit(), "Restore the automation settings");
        }
    }

    private static void recordResult(PrivilegedUserService helper, String key, int slot) {
        try {
            java.lang.reflect.Method method = PrivilegedUserService.class.getDeclaredMethod("recordAutomationResult",
                    String.class, int.class, int.class, int.class, int.class);
            method.setAccessible(true);
            method.invoke(helper, key, slot, AutomationResults.APPLIED, AutomationResults.NONE, 0);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static Object invokeResult(Object target, String name) {
        try {
            java.lang.reflect.Method method = target.getClass().getDeclaredMethod(name);
            method.setAccessible(true);
            return method.invoke(target);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static View globalTagged(String tag) {
        for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
            if (!window.isShown()) continue;
            View found = window.findViewWithTag(tag);
            if (found != null && found.isShown()) return found;
        }
        return null;
    }

    private static void setField(Object target, String name, Object value) {
        try {
            java.lang.reflect.Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException missing) {
            throw new AssertionError("Missing field " + name, missing);
        }
    }

    private static void invoke(Object target, String name) {
        try {
            java.lang.reflect.Method method = target.getClass().getDeclaredMethod(name);
            method.setAccessible(true);
            method.invoke(target);
        } catch (ReflectiveOperationException missing) {
            throw new AssertionError("Missing method " + name, missing);
        }
    }

    private static Object readField(Object target, String name) {
        try {
            java.lang.reflect.Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException missing) {
            throw new AssertionError("Missing field " + name, missing);
        }
    }

    private static PodUi.Selector findSelector(View node, String name) {
        if (node instanceof PodUi.Selector selector && name.equals(readField(selector, "subject"))) return selector;
        if (node instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) {
                PodUi.Selector found = findSelector(group.getChildAt(i), name);
                if (found != null) return found;
            }
        return null;
    }

    static void checkSwitchPresent(Instrumentation host, Context context) {
        var positions = context.getSharedPreferences(WindowPositionSettings.STORE, 0);
        var original = positions.getStringSet(WindowPositionSettings.KEY, null);
        Map<String, Integer> rules = new java.util.HashMap<>(WindowPositionSettings.load(context));
        rules.put("qa.switch.app", WindowPositionRules.CENTER);
        Activity[] current = new Activity[1];
        try {
            require(WindowPositionSettings.save(context, rules), "Could not seed a saved rule");
            current[0] = host.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            host.waitForIdleSync();
            View decor = current[0].getWindow().getDecorView();
            onUi(host, () -> {
                View row = findSavedRow(decor, "qa.switch.app", "Center");
                require(row != null, "Show the seeded saved rule");
                require(row.findViewWithTag("automation-rule-switch") instanceof android.widget.Switch,
                        "Show an on/off switch on each saved automation");
            });
        } finally {
            if (current[0] != null) host.runOnMainSync(current[0]::finish);
            require(positions.edit().putStringSet(WindowPositionSettings.KEY, original).commit(),
                    "Restore the original saved list after the switch check");
        }
    }

    /**
     * Each saved card has an on/off switch and a status line (Last triggered, Not triggered yet or
     * Turned off); a Turned off filter lists the switched-off apps; switched-off rules never reach the helper; the
     * Choose app picker shows 1, 2 or 3 columns.
     */
    static void checkTurnedOff(Instrumentation host, Context context, String viewport) throws java.io.IOException {
        var positions = context.getSharedPreferences(WindowPositionSettings.STORE, 0);
        var original = positions.getStringSet(WindowPositionSettings.KEY, null);
        var policies = context.getSharedPreferences(PerAppAutomationSettings.STORE, 0);
        var originalOff = policies.getStringSet(PerAppAutomationSettings.TURNED_OFF, null);
        var originalTriggers = policies.getStringSet(PerAppAutomationSettings.LAST_TRIGGERED, null);
        String alpha = "qa.off.alpha", beta = "qa.off.beta", gamma = "qa.off.gamma";
        Map<String, Integer> rules = new java.util.HashMap<>(WindowPositionSettings.load(context));
        for (String pkg : List.of(alpha, beta, gamma)) rules.put(pkg, WindowPositionRules.CENTER);
        Activity[] current = new Activity[1];
        try {
            require(WindowPositionSettings.save(context, rules), "Could not seed the on/off rules");
            long now = System.currentTimeMillis();
            require(policies.edit().putStringSet(PerAppAutomationSettings.TURNED_OFF, java.util.Set.of(beta))
                    .putStringSet(PerAppAutomationSettings.LAST_TRIGGERED,
                            java.util.Set.of(alpha + '\u001f' + (now - 5 * 60_000L - 10_000L)))
                    .commit(), "Could not seed the switched-off and triggered state");
            require(PerAppAutomationSettings.withoutTurnedOff(context, rules).keySet().containsAll(List.of(alpha, gamma))
                            && !PerAppAutomationSettings.withoutTurnedOff(context, rules).containsKey(beta),
                    "A switched-off app's rules are left out of what the helper receives");
            require("Not triggered yet".equals(PerAppAutomationsActivity.status(true, null, now))
                            && "Turned off".equals(PerAppAutomationsActivity.status(false, now, now))
                            && "Last triggered yesterday".equals(PerAppAutomationsActivity.status(true,
                                    now - 30 * 3_600_000L, now))
                            && "Last triggered 2 hr ago".equals(PerAppAutomationsActivity.status(true,
                                    now - 2 * 3_600_000L - 60_000L, now)),
                    "Status lines read naturally");
            current[0] = host.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            host.waitForIdleSync();
            View decor = current[0].getWindow().getDecorView();
            AbsListView list = decor.findViewWithTag("automation-rule-list");
            ViewGroup pair = decor.findViewWithTag("automation-header-filters");
            EditText search = (EditText) pair.getChildAt(0);
            onUi(host, () -> search.setText("qa off"));
            host.waitForIdleSync();
            onUi(host, () -> {
                View a = findSavedRow(list, alpha, "Center"), b = findSavedRow(list, beta, "Center"),
                        g = findSavedRow(list, gamma, "Center");
                require(a != null && b != null && g != null && savedRows(list).size() == 3,
                        "Search shows the three seeded rules");
                require(switchOf(a).isChecked() && !switchOf(b).isChecked() && switchOf(g).isChecked(),
                        "Each card's switch shows whether its rules are on");
                require(statusOf(a).equals("Last triggered 5 min ago") && statusOf(b).equals("Turned off")
                                && statusOf(g).equals("Not triggered yet"),
                        "Status lines: " + statusOf(a) + " / " + statusOf(b) + " / " + statusOf(g));
                int touch = PodUi.dp(context, 48);
                for (View row : List.of(a, b, g)) {
                    android.widget.Switch control = switchOf(row);
                    require(control.getHeight() >= touch && control.getWidth() >= touch
                                    && control.getRight() <= row.getWidth() && control.getLeft() > 0,
                            "The switch keeps a 48 dp target inside its card");
                    require(row.getContentDescription().toString().contains(statusOf(row)),
                            "The card announces its status");
                }
            });
            // Show Manage defaults hovered, so the preview shows how far its highlight reaches.
            View manage = decor.findViewWithTag("automation-manage-defaults");
            onUi(host, () -> manage.setHovered(true));
            host.waitForIdleSync();
            capture(host, context, "automation-turned-off.png");
            onUi(host, () -> manage.setHovered(false));
            ViewGroup filter = pair.findViewWithTag("automation-filter-menu");
            chooseOption(host, decor, filter, "Turned off");
            onUi(host, () -> {
                List<View> shown = savedRows(list);
                require(shown.size() == 1 && beta.equals(label(shown.get(0))),
                        "The Turned off filter lists only switched-off apps");
            });
            chooseOption(host, decor, filter, "Turned off");
            onUi(host, () -> {
                View g = findSavedRow(list, gamma, "Center");
                require(g != null, "Find the rule to turn off");
                switchOf(g).performClick();  // a Switch toggles but returns false without a click listener
            });
            host.waitForIdleSync();
            onUi(host, () -> {
                require(PerAppAutomationSettings.turnedOff(context).containsAll(List.of(beta, gamma)),
                        "The switch saves the app as turned off");
                require(!PerAppAutomationSettings.withoutTurnedOff(context, rules).containsKey(gamma),
                        "A rule turned off from its card stops reaching the helper");
                View g = findSavedRow(list, gamma, "Center");
                require(g != null && !switchOf(g).isChecked() && statusOf(g).equals("Turned off"),
                        "The card shows Turned off after the switch");
                View b = findSavedRow(list, beta, "Center");
                require(b != null, "Find the switched-off rule");
                switchOf(b).performClick();
            });
            host.waitForIdleSync();
            onUi(host, () -> require(!PerAppAutomationSettings.turnedOff(context).contains(beta)
                            && PerAppAutomationSettings.withoutTurnedOff(context, rules).containsKey(beta),
                    "Turning a rule back on sends it to the helper again"));
            PerAppAutomationSettings.Rule gammaRule = PerAppAutomationSettings.load(context).get(gamma);
            require(gammaRule != null && PerAppAutomationSettings.save(context, gamma, gammaRule,
                            PerAppAutomationSettings.DEFAULT)
                            && !PerAppAutomationSettings.turnedOff(context).contains(gamma),
                    "Removing a rule leaves nothing switched off behind it");
            // A rule added again starts at "Not triggered yet" (Reset keeps this device-only history).
            PerAppAutomationSettings.Rule alphaRule = PerAppAutomationSettings.load(context).get(alpha);
            require(alphaRule != null && PerAppAutomationSettings.lastTriggered(context).containsKey(alpha)
                            && PerAppAutomationSettings.save(context, alpha, alphaRule, PerAppAutomationSettings.DEFAULT)
                            && !PerAppAutomationSettings.lastTriggered(context).containsKey(alpha)
                            && PerAppAutomationSettings.save(context, alpha, PerAppAutomationSettings.DEFAULT, alphaRule)
                            && !PerAppAutomationSettings.lastTriggered(context).containsKey(alpha),
                    "Removing or re-adding a rule clears its Last triggered time");
            checkChooseAppColumns(host, current[0], viewport);
        } finally {
            if (current[0] != null) host.runOnMainSync(current[0]::finish);
            require(positions.edit().putStringSet(WindowPositionSettings.KEY, original).commit(),
                    "Restore the original saved list after the on/off fixture");
            require(policies.edit().putStringSet(PerAppAutomationSettings.TURNED_OFF, originalOff)
                    .putStringSet(PerAppAutomationSettings.LAST_TRIGGERED, originalTriggers).commit(),
                    "Restore the on/off and trigger history keys");
        }
    }

    private static android.widget.Switch switchOf(View row) {
        return row.findViewWithTag("automation-rule-switch");
    }

    private static String statusOf(View row) {
        // Reading text keeps its last two words together with a no-break space ("5 min ago").
        TextView stacked = row.findViewWithTag("automation-rule-status");
        if (stacked != null && stacked.getVisibility() == View.VISIBLE)
            return stacked.getText().toString().replace(' ', ' ');
        // Side-by-side cards show the same status under the name instead.
        View labels = ((ViewGroup) row).getChildAt(1);
        TextView inline = (TextView) ((ViewGroup) ((ViewGroup) labels).getChildAt(0)).getChildAt(1);
        return inline.getText().toString().replace(' ', ' ');
    }

    /** Choose app shows one, two or three columns in a wider dialog. */
    private static void checkChooseAppColumns(Instrumentation host, Activity activity, String viewport)
            throws java.io.IOException {
        android.app.Dialog[] dialog = new android.app.Dialog[1];
        try {
            onUi(host, () -> dialog[0] = LauncherAppPicker.show(activity, "Choose app", null, 0,
                    List.of(new LauncherAppPicker.App("qa.grid.one", "Grid One"),
                            new LauncherAppPicker.App("qa.grid.two", "Grid Two"),
                            new LauncherAppPicker.App("qa.grid.three", "Grid Three")), pkg -> {}));
            host.waitForIdleSync();
            View decor = dialog[0].getWindow().getDecorView();
            int expected = expectedColumns(viewport);
            onUi(host, () -> {
                ViewGroup grid = decor.findViewWithTag("launcher-app-grid");
                require(grid != null && grid.getChildCount() >= 3, "Find the Choose app grid");
                java.util.Set<Integer> lefts = new java.util.TreeSet<>();
                int top = grid.getChildAt(0).getTop();
                for (int i = 0; i < grid.getChildCount(); i++) {
                    View child = grid.getChildAt(i);
                    if (child.getVisibility() == View.VISIBLE) lefts.add(child.getLeft());
                    require(child.getHeight() >= PodUi.dp(activity, 48), "App tiles keep a 48 dp target");
                }
                require(lefts.size() == expected && grid.getChildAt(expected - 1).getTop() == top,
                        "Choose app shows " + expected + " columns in " + viewport + ", saw " + lefts.size());
            });
            capture(host, activity, "automation-choose-app.png");
        } finally {
            if (dialog[0] != null) host.runOnMainSync(dialog[0]::dismiss);
        }
    }

    private static void checkSaveAndBack(Instrumentation host, PerAppAutomationsActivity activity, AbsListView list,
                                         String pkg, Anchor expected) {
        View decor = activity.getWindow().getDecorView();
        onUi(host, () -> {
            View row = findSavedRow(list, pkg, "Center");
            require(pkg.startsWith("qa.rows.app") && row != null && clickSavedRow(list, row),
                    "Reopen the offscreen fixture rule from the retained list position");
        });
        host.waitForIdleSync();
        ViewGroup selector = decor.findViewWithTag("automation-position-value");
        chooseOption(host, decor, selector, "Bottom center");
        onUi(host, () -> {
            View save = findOption(decor, "Save");
            require(activity.hasUnsavedChanges() && save != null && save.performClick(),
                    "Save the window-position change using the editor button");
        });
        awaitUi(host, () -> !activity.navigationBusy() && !activity.hasUnsavedChanges(),
                "Save did not finish");
        require(WindowPositionRules.BOTTOM_CENTER == WindowPositionSettings.load(activity).getOrDefault(pkg, -1),
                "Save persists the new position for the selected fixture package");
        awaitUi(host, () -> list.isShown() && expected.equals(anchor(list))
                        && findSavedRow(list, pkg, "Bottom center") != null,
                "Save returns to the list with the first saved app, clipped offset and updated summary");
    }

    private static void checkManageToolbar(Instrumentation host, Activity activity, AbsListView list) {
        boolean touchMode = list.isInTouchMode();
        try {
            host.setInTouchMode(false);
            host.waitForIdleSync();
            View manage = activity.getWindow().getDecorView().findViewWithTag("automation-manage-defaults");
            onUi(host, () -> {
                require(list.requestFocus() && visible(manage), "Find the grid and its Manage action");
                list.setSelection(0);
            });
            pressDpadUntil(host, android.view.KeyEvent.KEYCODE_DPAD_UP, manage::hasFocus);
            awaitUi(host, manage::hasFocus, () -> "D-pad Up reaches Manage from the single matching card. Focus: "
                    + activity.getCurrentFocus() + "; selection: " + list.getSelectedItemPosition());
            host.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_CENTER);
            awaitUi(host, () -> manageDialog(activity) != null, "D-pad Center opens Manage");
            onUi(host, () -> require(findOption(manageDialog(activity), "Done").performClick(),
                    "Close Manage without changing defaults"));
            host.waitForIdleSync();
        } finally {
            host.setInTouchMode(touchMode);
        }
    }

    private static int expectedColumns(String viewport) {
        return "widescreen".equals(viewport) ? 3 : "landscape".equals(viewport) ? 2 : 1;
    }

    private static void requireColumns(View list, String viewport) {
        int expected = expectedColumns(viewport);
        require(list instanceof GridView grid && grid.getNumColumns() == expected,
                "Use " + expected + " saved-rule columns in " + viewport);
    }

    private static void checkGridKeys(Instrumentation host, AbsListView list, int columns) {
        boolean touchMode = list.isInTouchMode();
        try {
            host.setInTouchMode(false);
            host.waitForIdleSync();
            onUi(host, () -> {
                require(list.requestFocus(), "Focus saved rule grid");
                list.setSelection(((AutomationRuleList) list).spacers());
            });
            int first = ((AutomationRuleList) list).spacers();  // The header row's empty cells come first
            awaitUi(host, () -> list.hasWindowFocus() && list.hasFocus(), "Focus the grid before checking key input");
            pressDpadUntil(host, android.view.KeyEvent.KEYCODE_DPAD_RIGHT, () -> list.getSelectedItemPosition() == first + 1);
            awaitUi(host, () -> list.getSelectedItemPosition() == first + 1,
                    () -> "D-pad Right moves between automation cards. Selection: " + list.getSelectedItemPosition()
                            + "; grid focused: " + list.hasFocus());
            host.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_DOWN);
            awaitUi(host, () -> list.getSelectedItemPosition() == first + columns + 1,
                    "D-pad Down stays in the same column");
        } finally {
            host.setInTouchMode(touchMode);
        }
    }

    private static void pressDpadUntil(Instrumentation host, int keyCode, java.util.function.BooleanSupplier reached) {
        boolean[] ready = {false};
        for (int press = 0; press < 3 && !ready[0]; press++) {
            host.sendKeyDownUpSync(keyCode);
            host.waitForIdleSync();
            onUi(host, () -> ready[0] = reached.getAsBoolean());
        }
    }


    private static View manageDialog(Activity activity) {
        for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
            if (window != activity.getWindow().getDecorView() && window.isShown()
                    && hasText(window, "Manage defaults") && findOption(window, "Done") != null)
                return window;
        }
        return null;
    }

    private static void awaitUi(Instrumentation host, java.util.function.BooleanSupplier condition, String failure) {
        awaitUi(host, condition, () -> failure);
    }

    private static void awaitUi(Instrumentation host, java.util.function.BooleanSupplier condition,
                                java.util.function.Supplier<String> failure) {
        long deadline = android.os.SystemClock.uptimeMillis() + 6000;
        boolean[] ready = {false};
        do {
            onUi(host, () -> ready[0] = condition.getAsBoolean());
            if (ready[0]) return;
            android.os.SystemClock.sleep(32);
        } while (android.os.SystemClock.uptimeMillis() < deadline);
        onUi(host, () -> { throw new AssertionError(failure.get()); });
    }

    private record Anchor(String app, int offset) {}

    private static Anchor anchor(AbsListView list) {
        View first = list.getChildAt(0);
        require(first != null && "automation-saved-rule".equals(first.getTag()), "Expected a saved rule at the top");
        return new Anchor(label(first), first.getTop() - list.getListPaddingTop());
    }

    private static void moveList(Instrumentation host, AbsListView list, int index, int offset) {
        onUi(host, () -> ((AutomationRuleList) list).scrollToRule(index, offset));
        host.waitForIdleSync();
    }

    private static void checkThousandItemAdapter(Instrumentation host, AbsListView list) {
        // Keep the adapter-only fixture separate from the stored-rule limits and the old-APK regression entry.
        onUi(host, () -> ThousandRuleData.submit(list));
        host.waitForIdleSync();
        int maxRows = ((GridView) list).getNumColumns() * (list.getHeight() / PodUi.dp(list.getContext(), 48) + 2);
        onUi(host, () -> require(findSavedRow(list, "Example 1000", "Center") != null
                        && savedRows(list).size() <= maxRows && findSavedRow(list, "Example 1999", "Center") == null,
                "A thousand adapter items initially bind only the first visible rows"));
        moveList(host, list, 999, 0);
        onUi(host, () -> {
            View last = findSavedRow(list, "Example 1999", "Center");
            require(last != null && fullyVisible(last) && savedRows(list).size() <= maxRows,
                    "Reach the last of a thousand adapter items with bounded row views");
        });
    }

    private static final class ThousandRuleData {
        static void submit(AbsListView list) {
            List<AutomationRuleList.Item> items = new ArrayList<>();
            for (int i = 1000; i < 2000; i++)
                items.add(new AutomationRuleList.Item("qa.large.app" + i, "Example " + i, "Center"));
            ((AutomationRuleList) list).submit(items, null, "", true);
        }
    }

    private static List<View> savedRows(View root) {
        List<View> rows = new ArrayList<>();
        collectRows(root, rows);
        return rows;
    }

    private static void collectRows(View view, List<View> rows) {
        if ("automation-saved-rule".equals(view.getTag())) rows.add(view);
        else if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) collectRows(group.getChildAt(i), rows);
    }

    private static boolean fullyVisible(View row) {
        Rect rect = new Rect();
        return row.getLocalVisibleRect(rect) && rect.height() == row.getHeight();
    }

    private static String label(View row) {
        return row.getContentDescription().toString().split(",", 2)[0];
    }

    private static View inspectVisibleRules(AbsListView list, Activity activity, IdentityHashMap<View, String> seen) {
        List<View> rows = savedRows(list);
        int columns = ((GridView) list).getNumColumns();
        // Grid cards add the "Last triggered" line under the two-line summary.
        int minimum = PodUi.dp(activity, 48), compactLimit = PodUi.dp(activity, columns > 1 ? 96 : 52);
        int rowGap = PodUi.dp(activity, 4), columnGap = PodUi.dp(activity, 8);
        require(!rows.isEmpty() && rows.size() <= columns * (list.getHeight() / minimum + 2),
                "Render only the visible saved rules");
        View previous = null, reused = null;
        Map<?, ?> icons = boundIcons(activity);
        for (View row : rows) {
            String app = label(row);
            String old = seen.put(row, app);
            require(row.getHeight() >= minimum, "Saved rule rows must retain a 48 dp touch target");
            if (app.startsWith("qa.rows.app")) {
                require(row.getHeight() <= compactLimit && hasText(row, app) && hasText(row, "Multi-window: Center"),
                        "Bind compact app names and condition-first summaries to the current row");
                requireBoldLabel(row, "Multi-window:");
                ImageView image = (ImageView) ((ViewGroup) row).getChildAt(0);
                require(app.equals(icons.get(image)) && image.getDrawable() != null,
                        "Bind the recycled icon slot to the currently displayed app");
                View labels = ((ViewGroup) row).getChildAt(1);
                require(Math.abs(labels.getLeft() - image.getRight() - PodUi.dp(activity, 8)) <= 1,
                        "Keep the app title and summary 8 dp from their icon");
                if (old != null && !app.equals(old) && fullyVisible(row)) reused = row;
            }
            if (previous != null) {
                if (row.getTop() == previous.getTop()) {
                    require(Math.abs(row.getLeft() - previous.getRight() - columnGap) <= 1,
                            "Use an 8 dp gap between neighboring cards");
                } else require(Math.abs(row.getTop() - previous.getBottom() - rowGap) <= 1,
                        "Use a 4 dp gap between grid rows");
            }
            previous = row;
        }
        return reused;
    }

    private static void requireBoldLabel(View row, String label) {
        ViewGroup labels = (ViewGroup) ((ViewGroup) row).getChildAt(1);
        CharSequence text = ((TextView) labels.getChildAt(1)).getText();
        if (text instanceof android.text.Spanned styled) {
            for (var span : styled.getSpans(0, styled.length(), android.text.style.StyleSpan.class)) {
                if (span.getStyle() == android.graphics.Typeface.BOLD
                        && label.contentEquals(styled.subSequence(styled.getSpanStart(span), styled.getSpanEnd(span))
                                .toString().replace((char) 0xa0, ' '))) return;  // Items keep their words together
            }
        }
        throw new AssertionError("Bold only the saved rule label " + label);
    }

    private static Map<?, ?> boundIcons(Activity activity) {
        try {
            var loaderField = RestrictedSettingsActivity.class.getDeclaredField("icons");
            var bindings = AppIconLoader.class.getDeclaredField("bound");
            loaderField.setAccessible(true);
            bindings.setAccessible(true);
            return (Map<?, ?>) bindings.get(loaderField.get(activity));
        } catch (ReflectiveOperationException missing) {
            throw new AssertionError("Cannot inspect the app icon loader bindings", missing);
        }
    }

    private static boolean clickSavedRow(AbsListView list, View row) {
        if (row == null) return false;
        int position = list.getPositionForView(row);
        return position >= 0 && list.performItemClick(row, position, list.getItemIdAtPosition(position));
    }

    private static void requireDirtyRule(Instrumentation host, Activity activity, String app) {
        onUi(host, () -> {
            ViewGroup card = activity.getWindow().getDecorView().findViewWithTag("automation-editor-card");
            require(card != null && card.isShown() && hasText(card.getChildAt(0), app)
                            && hasText(card, "Top center") && ((PerAppAutomationsActivity) activity).hasUnsavedChanges(),
                    "Preserve the actual edited app and its position draft");
        });
    }

    private static void checkChooseAppSearch(Instrumentation host, Activity activity) throws java.io.IOException {
        String[] chosen = new String[1];
        android.app.Dialog[] dialog = new android.app.Dialog[1];
        var prefs = activity.getSharedPreferences(DrawerPrefs.STORE, Context.MODE_PRIVATE);
        boolean hadChoice = prefs.contains(DrawerPrefs.SEARCH_KEYBOARD);
        int oldChoice = DrawerPrefs.searchKeyboard(activity);
        try {
            require(DrawerPrefs.setSearchKeyboard(activity, DrawerPrefs.KEYBOARD_COMPACT), "Select the shared compact keyboard");
            onUi(host, () -> dialog[0] = LauncherAppPicker.show(activity, "Choose app", null, 0,
                    List.of(new LauncherAppPicker.App("qa.photo.studio", "Photo Studio")), pkg -> chosen[0] = pkg));
            host.waitForIdleSync();
            View decor = dialog[0].getWindow().getDecorView();
            onUi(host, () -> {
                ArrayList<View> fields = new ArrayList<>();
                decor.findViewsWithText(fields, "Search apps by name", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
                require(fields.size() == 1 && fields.get(0) instanceof EditText, "Find the app picker search");
                EditText search = (EditText) fields.get(0);
                DrawerKeypad keypad = decor.findViewWithTag(DrawerKeypad.TAG);
                require(search.performClick() && visible(keypad) && keypad.compact() && !search.getShowSoftInputOnFocus(),
                        "App chooser opens the shared Compact built-in keyboard");
                search.setText("studio");
                ArrayList<View> wrong = new ArrayList<>();
                decor.findViewsWithText(wrong, "Photo Studio, choose app", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
                require(wrong.isEmpty(), "Only match the first letters of the app title");
                search.setText("");
                require(keypad.findViewWithTag(DrawerKeypad.KEY_TAG + "p").performClick()
                                && keypad.findViewWithTag(DrawerKeypad.KEY_TAG + "h").performClick()
                                && "ph".contentEquals(search.getText()),
                        "Compact keys type the first letters into the chooser");
            });
            capture(host, activity, "automation-picker-keyboard.png");
            host.waitForIdleSync();
            onUi(host, () -> {
                DrawerKeypad keypad = decor.findViewWithTag(DrawerKeypad.TAG);
                View cancel = findOption(decor, "Cancel");
                require(visible(cancel) && screenY(cancel) + cancel.getHeight() <= screenY(keypad),
                        "The picker action row stays above the keyboard");
                dialog[0].onBackPressed();
                require(dialog[0].isShowing() && !visible(keypad),
                        "Back closes the keyboard and leaves the matching app visible");
                ArrayList<View> rows = new ArrayList<>();
                decor.findViewsWithText(rows, "Photo Studio, choose app", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
                require(rows.size() == 1 && rows.get(0).performClick() && "qa.photo.studio".equals(chosen[0]),
                        "The chooser matches the title prefix and returns the matching package");
            });
        } finally {
            if (dialog[0] != null) host.runOnMainSync(dialog[0]::dismiss);
            if (hadChoice) require(DrawerPrefs.setSearchKeyboard(activity, oldChoice), "Restore the prior search keyboard");
            else require(prefs.edit().remove(DrawerPrefs.SEARCH_KEYBOARD).commit(), "Restore the implicit default");
        }
    }

    private static void checkPortraitResults(Instrumentation host, android.app.Activity activity) {
        View decor = activity.getWindow().getDecorView();
        ViewGroup pair = decor.findViewWithTag("automation-header-filters");
        android.widget.EditText search = (android.widget.EditText) pair.getChildAt(0);
        ViewGroup filter = pair.findViewWithTag("automation-filter-menu");
        View list = decor.findViewWithTag("automation-rule-list");
        onUi(host, () -> search.setText("no-saved-rule-matches-this"));
        host.waitForIdleSync();
        onUi(host, () -> {
            require(pair.isShown() && list.isShown() && hasText(list, "No matching automations.")
                            && !visible(decor.findViewWithTag("automation-empty-state")),
                    "No matches keep the list controls available without the first-use state");
            View clear = decor.findViewWithTag("automation-clear-matches");
            require(visible(clear) && hasText(clear, "Clear search") && clear.performClick(),
                    "Clear the zero-match query from the list");
        });
        onUi(host, () -> search.setText("Settings"));
        chooseOption(host, decor, filter, "Window layout");
        onUi(host, () -> {
            View clear = decor.findViewWithTag("automation-clear-matches");
            require(pair.isShown() && hasText(list, "No matching automations.")
                            && visible(clear) && hasText(clear, "Clear filters") && clear.performClick() && "Settings".contentEquals(search.getText()),
                    "Clear filters keeps the query when no rules match");
        });
        onUi(host, () -> search.setText("Settings"));
        chooseOption(host, decor, filter, "Window position");
        onUi(host, () -> require(clickSavedRow((AbsListView) list, findSettingsRow(list)), "Open the saved rule"));
        host.waitForIdleSync();
        ViewGroup selector = decor.findViewWithTag("automation-position-value");
        chooseOption(host, decor, selector, "Top center");
        onUi(host, () -> {
            requireDraftEditor(activity);
            require(!pair.isShown() && !list.isShown(), "The draft has a dedicated editor area");
            require(decor.findViewWithTag("automation-editor-back-bottom").performClick(),
                    "Use the centered Back button below the card");
        });
        host.waitForIdleSync();
        onUi(host, () -> clickDraftDialog("Keep editing"));
        host.waitForIdleSync();
        onUi(host, () -> requireDraftEditor(activity));
        onUi(host, () -> require(decor.findViewWithTag("toolkit-page-back").performClick(),
                "Use the standard editor chevron to return to the list"));
        host.waitForIdleSync();
        onUi(host, () -> clickDraftDialog("Discard changes"));
        host.waitForIdleSync();
        onUi(host, () -> require(list.isShown() && findSettingsRow(list) != null
                        && "Settings".contentEquals(search.getText()) && hasText(filter, "Window position"),
                "Back restores the search and filter with the previous saved rule"));
    }

    private static void clickDraftDialog(String label) {
        for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
            if (!hasText(window, "Unsaved changes")) continue;
            View button = findOption(window, label);
            if (button != null && button.performClick()) return;
        }
        throw new AssertionError("Missing draft dialog action " + label);
    }

    private static void requireDraftEditor(android.app.Activity activity) {
        ViewGroup card = activity.getWindow().getDecorView().findViewWithTag("automation-editor-card");
        require(card != null && card.isShown() && hasText(card.getChildAt(0), "Settings")
                        && hasText(card, "Top center") && ((PerAppAutomationsActivity) activity).hasUnsavedChanges(),
                "Keep editing preserves the selected app and unsaved position");
    }

    private static void chooseOption(Instrumentation host, View decor, ViewGroup selector, String label) {
        onUi(host, () -> require(selector.getChildAt(0).performClick(), "Could not open selector for " + label));
        host.waitForIdleSync();
        onUi(host, () -> {
            View option = findMenuOption(decor, label);
            require(option != null && option.performClick(), "Could not select " + label);
            if ("automation-filter-menu".equals(selector.getTag())) {
                View done = findOption(decor, "Done");
                require(done != null && done.performClick(), "Close the filter checklist");
            }
        });
        host.waitForIdleSync();
    }

    /** A menu choice may carry a grey line under its name; match the name. */
    private static String firstLine(CharSequence text) {
        String value = String.valueOf(text);
        int end = value.indexOf('\n');
        return end < 0 ? value : value.substring(0, end);
    }

    private static View findMenuOption(View node, String label) {
        if (!node.isShown()) return null;
        if (node instanceof TextView text && node.isClickable() && label.contentEquals(firstLine(text.getText()))
                && "android.widget.RadioButton".contentEquals(node.createAccessibilityNodeInfo().getClassName())) {
            return node;
        }
        if (node instanceof ViewGroup group) {
            for (int i = group.getChildCount() - 1; i >= 0; i--) {
                View option = findMenuOption(group.getChildAt(i), label);
                if (option != null) return option;
            }
        }
        return null;
    }

    private static View findOption(View node, String label) {
        if (!node.isShown()) return null;
        if (node instanceof TextView text && node.isClickable()
                && text.getText().toString().replace('\u00a0', ' ').equals(label)) return node;
        if (node instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View option = findOption(group.getChildAt(i), label);
                if (option != null) return option;
            }
        }
        return null;
    }

    private static View findSettingsRow(View node) {
        return findSavedRow(node, "Settings", "Center");
    }

    private static View findSavedRow(View node, String label, String summary) {
        if ("automation-saved-rule".equals(node.getTag())
                && hasText(node, label) && hasText(node, summary)) return node;
        if (node instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View match = findSavedRow(group.getChildAt(i), label, summary);
                if (match != null) return match;
            }
        }
        return null;
    }

    /** Every setting a display trigger keeps, in both window modes. */
    private static List<String> triggerKeys(ConnectAutomation.Trigger trigger) {
        List<String> keys = new ArrayList<>();
        for (String suffix : ConnectAutomation.MODE_SUFFIXES) {
            keys.add(trigger.key(suffix));
            keys.add(trigger.key(suffix, PerAppAutomationSettings.MULTI));
        }
        // The wait after Show (per mode), Recenter view and its waits (Multi-window), and fan mode (shared).
        keys.add(trigger.key(ConnectAutomation.K_WAIT_SHOW));
        keys.add(trigger.key(ConnectAutomation.K_WAIT_SHOW, PerAppAutomationSettings.MULTI));
        for (String suffix : List.of(ConnectAutomation.K_ON, ConnectAutomation.K_SCOPE, ConnectAutomation.K_DESKTOP,
                ConnectAutomation.K_RECENTER, ConnectAutomation.K_WAIT_DESKTOP, ConnectAutomation.K_WAIT_RECENTER,
                ConnectAutomation.K_FAN))
            keys.add(trigger.key(suffix));
        return keys;
    }

    /** The shown text under a view, for failure messages. */
    private static String textOf(View node) {
        StringBuilder out = new StringBuilder();
        collectText(node, out);
        return out.toString();
    }

    private static void collectText(View node, StringBuilder out) {
        if (!node.isShown()) return;
        if (node instanceof TextView text) out.append(text.getText()).append(" | ");
        if (node instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) collectText(group.getChildAt(i), out);
    }

    private static boolean hasIcon(View node) {
        if (node instanceof android.widget.ImageView image) return image.getDrawable() != null;
        if (node instanceof TextView label && label.getText() instanceof android.text.Spanned text
                && text.getSpans(0, text.length(), android.text.style.ImageSpan.class).length > 0) return true;
        if (node instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) if (hasIcon(group.getChildAt(i))) return true;
        return false;
    }

    private static void capture(Instrumentation host, Context context, String name) throws java.io.IOException {
        host.waitForIdleSync();
        android.os.SystemClock.sleep(360L);
        saveScreenshot(host, context, name);
    }

    private static void onUi(Instrumentation host, Runnable check) {
        java.util.concurrent.atomic.AtomicReference<Throwable> failure = new java.util.concurrent.atomic.AtomicReference<>();
        host.runOnMainSync(() -> {
            try { check.run(); }
            catch (RuntimeException | AssertionError error) { failure.set(error); }
        });
        if (failure.get() != null) throw new AssertionError(failure.get().getMessage(), failure.get());
    }

    private static boolean hasSingleTriggerDivider(View decor) {
        // No line above the editor tabs; the title row (with its name link) sits right above them.
        View tabs = decor.findViewWithTag("automation-editor-tabs");
        if (decor.findViewWithTag("automation-trigger-divider") != null || tabs == null
                || !(tabs.getParent() instanceof ViewGroup card) || hasText(card, "Do the following")) return false;
        int at = card.indexOfChild(tabs);
        // The name link moved to the bottom of the card, so the title is the first view.
        // The title shares its row with the gear menu (automation-title-gear-row).
        View first = at < 1 ? null : card.getChildAt(0);
        // (The title sits in a holder that gives the gear the rest of the row.)
        if (first instanceof ViewGroup row && "automation-title-gear-row".equals(row.getTag())
                && row.getChildAt(0) instanceof ViewGroup slot && slot.getChildCount() > 0)
            first = slot.getChildAt(0);
        if (!(first instanceof TextView)) return false;
        for (int i = 0; i < at; i++) if (card.getChildAt(i).getClass() == View.class) return false;
        return true;
    }

    private static void checkSearchControls(View decor, boolean editing) {
        ViewGroup header = decor.findViewWithTag("automation-header");
        ViewGroup filters = decor.findViewWithTag("automation-header-filters");
        View list = decor.findViewWithTag("automation-rule-list");
        View actions = decor.findViewWithTag("automation-list-actions");
        View back = header.findViewWithTag("toolkit-page-back");
        if (editing) {
            View card = decor.findViewWithTag("automation-editor-card");
            require(visible(header) && visible(back) && back.isClickable() && hasText(header, "Automations")
                            && "Back to all automations".contentEquals(back.getContentDescription()),
                    "Keep the standard Automations title bar and a chevron back to the saved list");
            View lowerBack = decor.findViewWithTag("automation-editor-back-bottom");
            require(visible(lowerBack) && lowerBack.isClickable() && hasText(lowerBack, "Back")
                            && lowerBack.getHeight() >= PodUi.dp(decor.getContext(), 48)
                            && Math.abs(2 * screenX(lowerBack) + lowerBack.getWidth()
                            - 2 * screenX(card) - card.getWidth()) <= PodUi.dp(decor.getContext(), 2),
                    "Show a centered Back button with the editor actions (back x=" + screenX(lowerBack) + " w="
                            + lowerBack.getWidth() + " h=" + lowerBack.getHeight() + ", card x=" + screenX(card)
                            + " w=" + card.getWidth() + ")" + layoutTrace(lowerBack));
            require(visible(card) && !visible(filters) && !visible(list) && !visible(actions),
                    "The editor replaces the list and its controls");
            int centerDifference = 2 * (screenX(card) - screenX(decor)) + card.getWidth() - decor.getWidth();
            // An editor that scrolls keeps room for its scroll bar on the right (the scrollbar gap rule), which
            // moves the card left by up to half that room; the editor no longer tightens its gaps to avoid scrolling.
            View scroller = card;
            while (scroller != null && !(scroller instanceof android.widget.ScrollView))
                scroller = scroller.getParent() instanceof View parent ? parent : null;
            int rail = scroller != null && (scroller.canScrollVertically(1) || scroller.canScrollVertically(-1))
                    ? scroller.getPaddingRight() : 0;
            require(Math.abs(centerDifference) <= PodUi.dp(header.getContext(), 18) + rail,
                    "Center the editor card in the page (twice the offset " + centerDifference + " px, rail " + rail
                            + " px)");
            return;
        }
        require(header != null && header.isShown() && filters != null && filters.isShown(),
                "Title bar and body search controls must be visible");
        View search = filters.getChildAt(0);
        View filter = ((ViewGroup) filters.getChildAt(filters.getChildCount() - 1)).getChildAt(0);
        int searchLeft = screenX(search);
        int filterLeft = screenX(filter);
        int controlsLeft = Math.min(searchLeft, filterLeft);
        int controlsRight = Math.max(searchLeft + search.getWidth(), filterLeft + filter.getWidth());
        View anchor = decor.findViewWithTag("automation-saved-rule");
        require(anchor != null && anchor.isShown(), "Expected rendered rule content below search controls");
        int tolerance = PodUi.dp(header.getContext(), 2);
        int anchorLeft = screenX(anchor);
        int listRight = screenX(list) + list.getWidth() - list.getPaddingRight();
        boolean wide = decor.getWidth() >= PodUi.dp(decor.getContext(), PerAppAutomationsView.HEADER_CONTROLS_DP);
        if (wide) {
            // Landscape and Widescreen put Search and Filter in the top bar. Centred on the
            // page (over Add automation), at least 24 dp after the title text.
            require(header.findViewWithTag("automation-header-filters") == filters && hasText(header, "Automations"),
                    "Put Search and Filter in the top bar in Landscape and Widescreen");
            TextView title = null;
            for (View view : allViews(header))
                if (view instanceof TextView text && "Automations".contentEquals(text.getText()) && view.isShown())
                    title = text;
            require(title != null, "Find the page title");
            int titleEnd = screenX(title) + title.getPaddingLeft()
                    + (int) Math.ceil(title.getPaint().measureText(title.getText().toString()));
            require(search.getWidth() > filter.getWidth()
                            && controlsLeft - titleEnd >= PodUi.dp(decor.getContext(), 24) - tolerance
                            && controlsRight <= listRight + tolerance,
                    "Give Search the spare width, clear of the title: controls " + controlsLeft + ".."
                            + controlsRight + " title end " + titleEnd + " page width " + decor.getWidth());
            require(screenY(filters) >= screenY(header) - tolerance
                            && screenY(filters) + filters.getHeight() <= screenY(header) + header.getHeight() + tolerance,
                    "Keep the top-bar controls inside the title bar");
        } else {
            require(Math.abs(controlsLeft - anchorLeft) <= tolerance
                            && Math.abs(controlsRight - listRight) <= tolerance,
                    "Align both body controls with the saved grid edges");
            require(header.findViewWithTag("automation-header-filters") == null && hasText(header, "Automations"),
                    "Portrait keeps Search and Filter below the title bar");
            require(screenY(filters) >= screenY(header) + header.getHeight() - tolerance,
                    "Body controls must appear below the title bar");
        }
        android.graphics.Rect visibleAnchor = new android.graphics.Rect();
        require(anchor.getLocalVisibleRect(visibleAnchor)
                        && screenY(filters) + filters.getHeight() <= screenY(anchor) + visibleAnchor.top + tolerance,
                "Body controls must appear above the visible rule content");
        int touch = PodUi.dp(header.getContext(), 48);
        require(search.getWidth() >= touch && search.getHeight() >= touch
                        && filter.getWidth() >= touch && filter.getHeight() >= touch,
                "Search and Filter must each have a 48 dp touch target");
        require(visible(actions) && visible(list) && visible(back),
                "Show the result count and Add action only with the saved list");
        int rowLeft = wide ? anchorLeft : controlsLeft; // In the top bar, Search no longer marks the grid edge.
        int toolbarRight = 2 * screenX(decor) + decor.getWidth() - rowLeft;
        View add = findOption(actions, "Add automation");
        require(visible(add) && Math.abs(2 * screenX(add) + add.getWidth() - rowLeft - toolbarRight) <= tolerance,
                "Center Add automation above the saved grid");
        // The list's tabs sit right under the count / Add automation / Manage defaults row.
        View countRow = ((ViewGroup) actions).getChildAt(0);
        View tabs = decor.findViewWithTag("automation-list-tabs");
        require(countRow.getHeight() <= PodUi.dp(decor.getContext(), 34)
                        && list.getPaddingTop() == PodUi.dp(decor.getContext(), 5),
                "Tighten the spacing around the count and Add row (row " + countRow.getHeight() + " px)");
        // When "App groups ›" moved to a line of its own (portrait), the tabs sit just under that line.
        View groupsLine = decor.findViewWithTag("automation-groups-line");
        View above = visible(groupsLine) ? groupsLine : countRow;
        require(!visible(groupsLine) || screenY(groupsLine) >= screenY(countRow) + countRow.getHeight(),
                "The App groups line sits under the count and Add row");
        require(visible(tabs) && screenY(tabs) >= screenY(above) + above.getHeight()
                        && screenY(tabs) - screenY(above) - above.getHeight() <= PodUi.dp(decor.getContext(), 4),
                "The list tabs sit just under the count and Add row");
        View manage = decor.findViewWithTag("automation-manage-defaults");
        require(visible(manage) && hasText(manage, "Manage defaults")
                        && Math.abs(screenX(manage) + manage.getWidth() - manage.getPaddingRight() - toolbarRight) <= tolerance
                        && Math.abs(2 * screenY(manage) + manage.getHeight() - 2 * screenY(add) - add.getHeight()) <= tolerance
                        && screenX(manage) >= screenX(add) + add.getWidth(),
                "Match the Manage and count page-edge gaps on the same Add toolbar line");
        // The hover highlight hugs the label with even padding instead of filling the space after Add.
        android.widget.TextView manageText = (android.widget.TextView) manage;
        int labelWidth = (int) Math.ceil(manageText.getPaint().measureText(manageText.getText().toString()));
        require(manage.getPaddingLeft() == manage.getPaddingRight()
                        && manage.getWidth() <= labelWidth + manage.getPaddingLeft() + manage.getPaddingRight()
                                + PodUi.dp(decor.getContext(), 2),
                "Manage defaults wraps its label (hover hugs the text): width " + manage.getWidth()
                        + " label " + labelWidth);
        require(screenY(actions) + actions.getHeight() <= screenY(list) + tolerance
                        && screenY(actions) >= screenY(filters) + filters.getHeight() - tolerance,
                "Keep the list actions between Search and the scrolling rows");
    }

    private static int screenX(View view) {
        int[] location = new int[2];
        view.getLocationOnScreen(location);
        return location[0];
    }

    private static int screenY(View view) {
        int[] location = new int[2];
        view.getLocationOnScreen(location);
        return location[1];
    }

    private static void responsive(Context context) {
        PerAppAutomationsView view = new PerAppAutomationsView(context, () -> {}, () -> {});
        view.setHasSavedRules(true);
        view.showEditor(true);
        for (int width : new int[]{320, 720}) {
            view.measure(View.MeasureSpec.makeMeasureSpec(PodUi.dp(context, width), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(PodUi.dp(context, 440), View.MeasureSpec.EXACTLY));
            view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
            require(visible(view.editorRows), "Editor hidden at " + width);
            require(!visible(view.findViewWithTag("automation-rule-list")), "Editor should take over at " + width);
        }
    }

    private static void saveScreenshot(Instrumentation host, Context context, String path) throws java.io.IOException {
        android.graphics.Bitmap image = host.getUiAutomation().takeScreenshot();
        if (image == null) return;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(context.getExternalFilesDir(null), path))) {
            image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
        } finally {
            image.recycle();
        }
    }

    /** The measured heights from a view up to its scroll view, for a failure message. */
    private static String layoutTrace(View view) {
        StringBuilder out = new StringBuilder();
        for (View node = view; node != null; node = node.getParent() instanceof View parent ? parent : null) {
            out.append(" | ").append(node.getClass().getSimpleName()).append(" h=").append(node.getHeight())
                    .append(" mh=").append(node.getMeasuredHeight())
                    .append((node.getMeasuredHeightAndState() & View.MEASURED_STATE_TOO_SMALL) != 0 ? " small" : "")
                    .append(" minH=").append(node.getMinimumHeight());
            if (node.getLayoutParams() instanceof ViewGroup.MarginLayoutParams params)
                out.append(" m=").append(params.topMargin).append('/').append(params.bottomMargin);
            if (node instanceof android.widget.ScrollView scroll) {
                out.append(" pad=").append(scroll.getPaddingTop()).append('/').append(scroll.getPaddingBottom());
                if (scroll.getChildAt(0) instanceof ViewGroup rows)
                    for (int i = 0; i < rows.getChildCount(); i++)
                        out.append(" [").append(i).append(':').append(rows.getChildAt(i).getHeight()).append(']');
                break;
            }
        }
        return out.toString();
    }

    private static boolean visible(View view) {
        if (view == null) return false;
        for (View node = view; node != null; node = node.getParent() instanceof View parent ? parent : null) {
            if (node.getVisibility() != View.VISIBLE) return false;
        }
        return true;
    }

    private static void fan() {
        class Driver implements FocusedFanAutomation.Driver {
            int mode, journal, writes;
            boolean writable = true;
            @Override public int savedMode() { return mode; }
            @Override public int journal() { return journal; }
            @Override public boolean journal(int next) { journal = next; return true; }
            @Override public boolean apply(int next) {
                if (!writable) return false;
                mode = next;
                writes++;
                return true;
            }
        }
        Driver driver = new Driver();
        FocusedFanAutomation.Target app = new FocusedFanAutomation.Target(42, "com.example.app", 2);
        FocusedFanAutomation policy = new FocusedFanAutomation();
        require(!policy.update(driver, app, () -> false) && driver.writes == 0, "Stale focus changed fan");
        require(policy.update(driver, app, () -> true) && driver.mode == 2, "Off rule not applied");
        int writes = driver.writes;
        require(policy.update(driver, app, () -> true) && writes == driver.writes,
                "Stable focus reapplied the rule");
        driver.writable = false;
        require(policy.update(driver, null, () -> true) && driver.journal != 0, "Failed restore lost its journal");
        driver.writable = true;
        require(!new FocusedFanAutomation().update(driver, null, () -> true)
                && driver.mode == 0 && driver.journal == 0, "New helper did not restore the prior mode");
        policy = new FocusedFanAutomation();
        require(policy.update(driver, app, () -> true), "Rule should apply again");
        driver.mode = 1;
        require(!policy.update(driver, app, () -> true) && driver.mode == 1
                && driver.journal == 0, "Override fought a user's newer choice");

        var game = new FocusedFanAutomation.Target(50, "qa.game", 0);
        var player = new FocusedFanAutomation.Target(51, "qa.player", 1);
        var visible = List.of(app, game, player);
        require(FocusedFanAutomation.choose(ExternalShortcutPolicy.MULTI, 50, visible).equals(game)
                        && FocusedFanAutomation.choose(ExternalShortcutPolicy.MULTI, 51, visible).equals(game),
                "Multi-window priority must remain stable when focus changes");
        require(FocusedFanAutomation.choose(ExternalShortcutPolicy.SINGLE, 51, visible).equals(player),
                "Single-window applies only the app in front");
        require(FocusedFanAutomation.choose(ExternalShortcutPolicy.MULTI, 50, List.of(app, player)).equals(player),
                "The next visible rule takes over when the higher-priority window closes");
        driver = new Driver();
        policy = new FocusedFanAutomation();
        policy.update(driver, app, () -> true);
        writes = driver.writes;
        policy.update(driver, player, () -> true);
        require(driver.mode == 1 && driver.writes == writes + 1, "Fan handoff goes directly to the next mode");
        policy.update(driver, null, () -> true);
        require(driver.mode == 0 && driver.journal == 0, "Handoff preserves the original setting for restore");
        policy.update(driver, player, 2, () -> true);
        policy.update(driver, null, 2, () -> true);
        require(driver.mode == 2 && driver.journal == 0, "A configured fallback applies on normal release");
        policy.update(driver, player, () -> true);
        driver.mode = 0;
        policy.userChangedMode(driver);
        require(!policy.update(driver, app, () -> true) && driver.mode == 0,
                "Manual choice takes priority across the active fan session");
        for (int mode : new int[]{1, 2}) {
            Driver interrupted = new Driver();
            interrupted.mode = mode;
            interrupted.journal = 10 + 2 * 3 + 1;
            new FocusedFanAutomation().update(interrupted, null, () -> true);
            require(interrupted.mode == 0 && interrupted.journal == 0,
                    "Recover either side of an interrupted fan handoff");
        }
    }

    private static List<View> allViews(View view) {
        List<View> views = new ArrayList<>();
        views.add(view);
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) views.addAll(allViews(group.getChildAt(i)));
        return views;
    }

    private static boolean hasText(View view, String text) {
        if (view.getVisibility() != View.VISIBLE) return false;
        if (view instanceof TextView label
                && label.getText().toString().replace('\u00a0', ' ').contains(text)) return true;
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++)
                if (hasText(group.getChildAt(i), text)) return true;
        return false;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
