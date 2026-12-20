package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.TreeMap;

/** Synthetic chooser layout and callback checks. Never changes the Android assistant. */
public final class AssistantPickerDesignInstrumentation extends Instrumentation {
    private int checks;
    private Activity activity;
    private void check(boolean ok, String label) { checks++; if (!ok) throw new AssertionError(label); }

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        try {
            String emulator = (String) Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class).invoke(null, "ro.kernel.qemu");
            check("1".equals(emulator) && android.os.Build.VERSION.SDK_INT == 35,
                    "Owned API35 emulator only");
            getTargetContext().getSharedPreferences("inair_os_toolkit", 0).edit()
                    .putBoolean("start_on_boot", false).putBoolean("controller_requested", false).commit();
            BootRecoveryCoordinator.startupSettingChanged(getTargetContext(), false);
            start();
        } catch (Throwable error) {
            Bundle result = new Bundle(); result.putString("result", "FAIL: " + error); finish(0, result);
        }
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            activity = startActivitySync(new Intent(getTargetContext(), ButtonRemappingActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            Throwable[] failure = {null};
            runOnMainSync(() -> { try { inspect(); } catch (Throwable error) { failure[0] = error; } });
            if (failure[0] != null) throw failure[0];
            result.putString("result", "PASS: " + checks + " synthetic assistant chooser checks");
            finish(-1, result);
        } catch (Throwable error) {
            result.putString("result", "FAIL: " + android.util.Log.getStackTraceString(error));
            finish(0, result);
        } finally {
            runOnMainSync(() -> { if (activity != null) activity.finish(); });
        }
    }

    private void inspect() throws Exception {
        String[] names = {"App Manager", "ChatGPT", "Easy Drawer", "Google", "Hail",
                "MacroDroid", "OmniPrompt", "Popup Launcher", "Tasker"};
        for (int size : new int[] {4, 9}) {
            TreeMap<String,String> providers = new TreeMap<>();
            ArrayList<String> packages = new ArrayList<>();
            for (int i = 0; i < size; i++) {
                String pkg = "synthetic.assistant." + i;
                providers.put(pkg, names[i]); packages.add(pkg);
            }
            ArrayList<String> chosen = new ArrayList<>();
            int[] settings = {0}, cancel = {0};
            View card = AssistantPicker.content(activity, activity.getPackageManager(), false,
                    "", "Check Android settings", providers, packages, chosen::add,
                    () -> settings[0]++, () -> cancel[0]++);
            int width = PodUi.dp(activity, 480), height = PodUi.dp(activity, 680);
            card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST));
            card.layout(0, 0, card.getMeasuredWidth(), card.getMeasuredHeight());
            check(card.getMeasuredWidth() <= width && card.getMeasuredHeight() <= height,
                    "Chooser contained within available window");
            Button settingsButton = findButton(card, "Open Android settings");
            Button cancelButton = findButton(card, "Cancel");
            check(settingsButton != null && cancelButton != null, "Persistent footer buttons");
            check(settingsButton.getHeight() >= PodUi.dp(activity, 48)
                    && cancelButton.getHeight() >= PodUi.dp(activity, 48), "Footer touch targets");
            check(bottomInCard(settingsButton, card) <= card.getHeight(), "Footer not clipped");
            View none = findDescription(card, "None, clear Android assistant");
            check(none != null && none.getHeight() >= PodUi.dp(activity, 56),
                    "None is an accessible first-row choice");
            for (int i = 0; i < size; i++) {
                View row = findDescription(card, names[i] + ", choose Android assistant");
                check(row != null && row.getHeight() >= PodUi.dp(activity, 56),
                        "Candidate row present with touch target: " + names[i]);
            }
            findDescription(card, names[size - 1] + ", choose Android assistant").performClick();
            check(chosen.size() == 1 && chosen.get(0).equals(packages.get(size - 1)),
                    "Last visible candidate callback matches package");
            none.performClick();
            check(chosen.size() == 2 && chosen.get(1).isEmpty(), "None callback is distinct");
            settingsButton.performClick(); cancelButton.performClick();
            check(settings[0] == 1 && cancel[0] == 1, "Footer callbacks are distinct");
            if (size == 9) save(card, "assistant-nine-synthetic");
        }
        TreeMap<String,String> one = new TreeMap<>();
        one.put("synthetic.assistant.google", "Google");
        View selectedCard = AssistantPicker.content(activity, activity.getPackageManager(), false,
                "synthetic.assistant.google", "Google", one,
                new ArrayList<>(one.keySet()), ignored -> {}, () -> {}, () -> {});
        layout(selectedCard);
        View selectedRow = findDescription(selectedCard, "Google, current Android assistant");
        check(selectedRow != null && selectedRow.isSelected(), "Current choice visibly selected");
        check(findText(selectedCard, "Current Android assistant") != null,
                "Current choice has a readable badge");
        View emptyCard = AssistantPicker.content(activity, activity.getPackageManager(), false,
                "", "Check Android settings", new TreeMap<>(), new ArrayList<>(),
                ignored -> {}, () -> {}, () -> {});
        layout(emptyCard);
        check(findText(emptyCard, "No voice-assistant apps found.") != null,
                "Empty state points to Android settings");
        shortcutSections();
        check(AndroidAssistantRoleChange.roleMatches("com.openai.chatgpt\n", "com.openai.chatgpt"),
                "Exact role holder accepted");
        check(!AndroidAssistantRoleChange.roleMatches("com.other.assistant\n", "com.openai.chatgpt"),
                "Different role holder rejected");
        check(AndroidAssistantRoleChange.assistantMatches(
                "com.openai.chatgpt/.VoiceInteractionService\n", "com.openai.chatgpt"),
                "Secure component package verified");
        check(!AndroidAssistantRoleChange.assistantMatches(
                "com.other.assistant/.VoiceInteractionService", "com.openai.chatgpt"),
                "Different Secure assistant rejected");
        check(!AndroidAssistantRoleChange.roleMatches(
                "com.openai.chatgpt\ncom.other.assistant", "com.openai.chatgpt"),
                "Multiple holders are not a verified singleton");
        check(!AndroidAssistantRoleChange.assistantMatches(
                "com.openai.chatgpt.evil/.Service", "com.openai.chatgpt"),
                "Package prefix does not verify");
        for (String invalid : new String[]{"-x", "a", "a..b", "com.foo;id",
                "a.b\nother", "a".repeat(256)}) {
            check(!AndroidAssistantRoleChange.validRequest(invalid), "Invalid package rejected");
        }
        check(!AndroidAssistantRoleChange.validRequest(null), "Null is not None");
        check(AndroidAssistantRoleChange.validRequest(""), "Explicit empty selects None");
    }

    /** The per-shortcut chooser groups choices by what they open. */
    private void shortcutSections() throws Exception {
        check(AssistantPicker.SHORTCUT_TITLE.equals("AI & Voice Assistant for this shortcut"),
                "Shortcut chooser title names AI apps");
        TreeMap<String,String> mixed = new TreeMap<>();
        mixed.put("com.openai.chatgpt", "ChatGPT");
        mixed.put("com.google.android.googlequicksearchbox", "Google");
        mixed.put("com.anthropic.claude", "Claude");
        mixed.put("ai.perplexity.app.android", "Perplexity");
        mixed.put("net.dinglisch.android.taskerm", "Tasker");
        mixed.put("ai.x.grok", "Grok Live");
        ArrayList<String> order = new ArrayList<>(mixed.keySet());
        order.sort((a, b) -> mixed.get(a).compareToIgnoreCase(mixed.get(b)));
        ArrayList<String> picked = new ArrayList<>();
        int[] settings = {0}, cancel = {0};
        View card = AssistantPicker.shortcutContent(activity, activity.getPackageManager(), false,
                "com.anthropic.claude", "None or not reported", mixed, order, picked::add,
                () -> settings[0]++, () -> cancel[0]++);
        layout(card);
        check(findText(card, AssistantPicker.SHORTCUT_TITLE) != null, "Shortcut title shown");
        // Rows stage the choice; Cancel | Done close it; Android settings is a small link.
        Button done = findButton(card, "Done");
        Button cancelButton = findButton(card, "Cancel");
        check(done != null && cancelButton != null && findButton(card, "Open Android settings") == null,
                "Shortcut chooser footer is Cancel and Done");
        check(done.getHeight() >= PodUi.dp(activity, 48) && bottomInCard(done, card) <= card.getHeight(),
                "Done is a full-size, unclipped footer button");
        View change = card.findViewWithTag("assistant-change-default");
        check(change instanceof TextView && "Change".contentEquals(((TextView) change).getText())
                && change.getHeight() >= PodUi.dp(activity, 40), "Change link beside the current assistant");
        change.performClick();
        check(settings[0] == 1 && picked.isEmpty(), "Change opens Android settings and picks nothing");
        View voice = card.findViewWithTag("assistant-section-VOICE");
        View ai = card.findViewWithTag("assistant-section-AI_APP");
        View other = card.findViewWithTag("assistant-section-OTHER");
        check(voice != null && ai != null && other != null, "All three sections shown");
        check(findText(card, "Starts voice, video, or screen share") == voice && findText(card, "AI apps · opens the app") == ai
                && findText(card, "Other assistant apps") == other, "Section headings read clearly");
        check(voice.getParent() == ai.getParent() && ai.getParent() == other.getParent()
                && voice.getTop() < ai.getTop() && ai.getTop() < other.getTop(),
                "Voice first, then AI apps, then other assistant apps");
        View androidDefault = findDescription(card, "Use Android default, choose for this shortcut");
        check(androidDefault != null && androidDefault.getTop() < voice.getTop(),
                "Android default stays first, above the sections");
        String[][] rows = {
                {"ChatGPT, starts voice, choose for this shortcut", "VOICE"},
                {"Google, starts voice, choose for this shortcut", "VOICE"},
                {"Claude, opens the app, selected for this shortcut", "AI_APP"},
                {"Perplexity, opens the app, choose for this shortcut", "AI_APP"},
                {"Tasker, opens its assistant screen, choose for this shortcut", "OTHER"}};
        for (String[] row : rows) {
            View view = findDescription(card, row[0]);
            check(view != null && view.getParent() == voice.getParent(), "Row present: " + row[0]);
            int top = view.getTop();
            boolean placed = switch (row[1]) {
                case "VOICE" -> top > voice.getTop() && top < ai.getTop();
                case "AI_APP" -> top > ai.getTop() && top < other.getTop();
                default -> top > other.getTop();
            };
            check(placed && view.getHeight() >= PodUi.dp(activity, 56), "Row under its section: " + row[0]);
        }
        // Grok is a Grok Live row (like Gemini Live) in the voice section, closed by default.
        View grokGroup = card.findViewWithTag("assistant-grok-live");
        View grokRow = findDescription(card, "Grok Live, show voice, video and screen share");
        check(grokGroup != null && grokRow != null && grokGroup.getTop() > voice.getTop()
                && grokGroup.getTop() < ai.getTop(), "Grok Live row sits in the voice section");
        check(card.findViewWithTag("assistant-grok-live-modes").getVisibility() == View.GONE,
                "Grok Live modes start hidden without a Grok Live choice");
        View claude = findDescription(card, rows[2][0]);
        check(claude.isSelected(), "Saved choice stays selected");
        View tasker = findDescription(card, rows[4][0]);
        tasker.performClick();
        check(picked.isEmpty(), "Tapping a row does not close or return yet");
        check(tasker.isSelected() && !claude.isSelected()
                && "Tasker, opens its assistant screen, selected for this shortcut".contentEquals(
                        tasker.getContentDescription())
                && "Claude, opens the app, choose for this shortcut".contentEquals(
                        claude.getContentDescription()), "The check moves to the tapped row");
        check(findText(card, "Selected for this shortcut") != null, "The staged row shows its badge");
        cancelButton.performClick();
        check(cancel[0] == 1 && picked.isEmpty(), "Cancel returns nothing");
        done.performClick();
        check(picked.size() == 1 && picked.get(0).equals("net.dinglisch.android.taskerm"),
                "Done returns the staged package");
        findDescription(card, "Use Android default, choose for this shortcut").performClick();
        done.performClick();
        check(picked.size() == 2 && picked.get(1).isEmpty(), "Android default can be staged and returned");
        check("right".equals(AssistantPicker.markShape(false, false, false))
                && "right".equals(AssistantPicker.markShape(false, true, false))
                && "down".equals(AssistantPicker.markShape(false, true, true))
                && "check".equals(AssistantPicker.markShape(true, true, true))
                && "check".equals(AssistantPicker.markShape(true, false, false)),
                "Gemini Live uses the right chevron, turned down while open");
        layout(card);
        save(card, "assistant-shortcut-sections");
        TreeMap<String,String> voiceOnly = new TreeMap<>();
        voiceOnly.put("com.openai.chatgpt", "ChatGPT");
        View onlyVoice = AssistantPicker.shortcutContent(activity, activity.getPackageManager(), false,
                "", "None or not reported", voiceOnly, new ArrayList<>(voiceOnly.keySet()),
                ignored -> {}, () -> {}, () -> {});
        layout(onlyVoice);
        check(onlyVoice.findViewWithTag("assistant-section-VOICE") != null
                && onlyVoice.findViewWithTag("assistant-section-AI_APP") == null
                && onlyVoice.findViewWithTag("assistant-section-OTHER") == null,
                "Empty sections are left out");
        check(findText(onlyVoice, "The selected app opens on the external display.") != null,
                "External note is plain and short");

        // Gemini Live is one voice row that opens Voice / Screen share / Video and its notes inline.
        TreeMap<String,String> gemini = new TreeMap<>();
        gemini.put("com.openai.chatgpt", "ChatGPT");
        gemini.put("com.google.android.apps.bard", "Gemini Live");
        ArrayList<String> gorder = new ArrayList<>(gemini.keySet());
        ArrayList<String> gpicked = new ArrayList<>();
        View gcard = AssistantPicker.shortcutContent(activity, activity.getPackageManager(), false,
                "com.google.android.apps.bard.livescreen", "None or not reported", gemini, gorder,
                gpicked::add, () -> {}, () -> {});
        layout(gcard);
        View gVoice = gcard.findViewWithTag("assistant-section-VOICE");
        View liveGroup = gcard.findViewWithTag("assistant-gemini-live");
        View liveRow = findDescription(gcard, "Gemini Live, screen share selected for this shortcut, hide modes");
        check(gVoice != null && liveGroup != null && liveRow != null && liveGroup.getTop() > gVoice.getTop(),
                "One Gemini Live row sits in the voice section");
        check(findText(gcard, "Gemini Live (voice)") == null && findText(gcard, "Gemini Live (video)") == null,
                "No separate Gemini Live mode rows");
        check(findText(gcard, "Selected: Screen share") != null, "The row names the saved mode");
        View modes = gcard.findViewWithTag("assistant-gemini-live-modes");
        check(modes != null && modes.getVisibility() == View.VISIBLE, "A saved Gemini Live mode keeps the modes open");
        View voiceMode = findDescription(gcard, "Gemini Live voice, opens Gemini Live, choose for this shortcut");
        View shareMode = findDescription(gcard,
                "Gemini Live screen share, opens Gemini Live with screen share, selected for this shortcut");
        View videoMode = findDescription(gcard, "Gemini Live video, opens Gemini Live with the camera, choose for this shortcut");
        check(voiceMode != null && shareMode != null && videoMode != null && shareMode.isSelected()
                && !voiceMode.isSelected() && voiceMode.getHeight() >= PodUi.dp(activity, 48),
                "Three mode buttons, the saved one selected, each at least 48 units tall");
        check(gcard.findViewWithTag("assistant-section-AI_APP") == null,
                "Gemini is not an opens-the-app AI entry");
        check(findDescription(gcard, "AI & Voice Assistant help") != null,
                "Help icon beside the title");
        View liveNote = gcard.findViewWithTag("assistant-gemini-live-note");
        check(liveNote instanceof TextView && isInside(liveNote, modes)
                && ((TextView) liveNote).getText().toString().contains("presses its Live button")
                && !((TextView) liveNote).getText().toString().contains("widget"),
                "Gemini Live note (Shizuku default) sits under its modes and no longer mentions a widget");
        check(voiceMode.getLeft() < videoMode.getLeft() && videoMode.getLeft() < shareMode.getLeft(),
                "Modes read Voice, Video, Screen share");
        View videoNote = gcard.findViewWithTag("assistant-gemini-live-video-note");
        check(videoNote instanceof TextView && isInside(videoNote, modes)
                && "Video uses the camera Android reports.".contentEquals(((TextView) videoNote).getText()),
                "Short video note shown with the modes");
        check(!containsText(gcard, "placeholder"), "No placeholder-camera sentence in the chooser");
        videoMode.performClick();
        check(gpicked.isEmpty() && videoMode.isSelected() && !shareMode.isSelected()
                && "Gemini Live video, opens Gemini Live with the camera, selected for this shortcut"
                        .contentEquals(videoMode.getContentDescription()),
                "Tapping Video stages it without closing");
        check(findText(gcard, "Selected: Video") != null && liveRow.isSelected()
                && "Gemini Live, video selected for this shortcut, hide modes".contentEquals(
                        liveRow.getContentDescription()), "The Gemini Live row names the staged mode");
        Button gdone = findButton(gcard, "Done");
        gdone.performClick();
        check(gpicked.size() == 1 && gpicked.get(0).equals("com.google.android.apps.bard.livevideo"),
                "Done returns the video choice");
        findDescription(gcard, "ChatGPT, starts voice, choose for this shortcut").performClick();
        check(!liveRow.isSelected() && !videoMode.isSelected() && findText(gcard, "Selected: Video") == null
                && modes.getVisibility() == View.VISIBLE,
                "Choosing another row clears Gemini Live and keeps it open");
        videoMode.performClick();
        liveRow.performClick();
        check(modes.getVisibility() == View.GONE, "Tapping the row hides the modes");
        ArrayList<String> closedPick = new ArrayList<>();
        View closed = AssistantPicker.shortcutContent(activity, activity.getPackageManager(), false,
                "com.openai.chatgpt", "None or not reported", gemini, gorder, closedPick::add, () -> {}, () -> {});
        layout(closed);
        View closedModes = closed.findViewWithTag("assistant-gemini-live-modes");
        View closedRow = findDescription(closed, "Gemini Live, show voice, video and screen share");
        check(closedModes != null && closedModes.getVisibility() == View.GONE && closedRow != null,
                "Without a Gemini Live choice the modes start hidden");
        save(closed, "assistant-gemini-closed");
        closedRow.performClick();
        check(closedModes.getVisibility() == View.VISIBLE && closedPick.isEmpty(),
                "Tapping Gemini Live opens its modes without choosing one");
        layout(closed);
        save(closed, "assistant-gemini-open-unselected");
        layout(gcard);
        liveRow.performClick();
        layout(gcard);
        save(gcard, "assistant-gemini-live");

        // Grok Live has the same three modes; a saved mode keeps them open.
        TreeMap<String,String> grok = new TreeMap<>();
        grok.put("com.openai.chatgpt", "ChatGPT");
        grok.put("ai.x.grok", "Grok Live");
        ArrayList<String> korder = new ArrayList<>(grok.keySet());
        ArrayList<String> kpicked = new ArrayList<>();
        View kcard = AssistantPicker.shortcutContent(activity, activity.getPackageManager(), false,
                "ai.x.grok.livescreen", "None or not reported", grok, korder, kpicked::add, () -> {}, () -> {});
        layout(kcard);
        View kModes = kcard.findViewWithTag("assistant-grok-live-modes");
        View kRow = findDescription(kcard, "Grok Live, screen share selected for this shortcut, hide modes");
        check(kModes != null && kModes.getVisibility() == View.VISIBLE && kRow != null,
                "A saved Grok Live mode keeps its modes open");
        View kVoice = findDescription(kcard, "Grok Live voice, opens Grok Live, choose for this shortcut");
        View kVideo = findDescription(kcard, "Grok Live video, opens Grok Live with the camera, choose for this shortcut");
        View kShare = findDescription(kcard,
                "Grok Live screen share, opens Grok Live with screen share, selected for this shortcut");
        check(kVoice != null && kVideo != null && kShare != null && kShare.isSelected()
                && kVoice.getLeft() < kVideo.getLeft() && kVideo.getLeft() < kShare.getLeft(),
                "Grok Live modes read Voice, Video, Screen share; the saved one is selected");
        View kNote = kcard.findViewWithTag("assistant-grok-live-note");
        check(kNote instanceof TextView && isInside(kNote, kModes)
                && ((TextView) kNote).getText().toString().contains("presses Grok's"),
                "Grok Live note explains the button presses");
        kVideo.performClick();
        findButton(kcard, "Done").performClick();
        check(kpicked.size() == 1 && kpicked.get(0).equals("ai.x.grok.livevideo"), "Done returns Grok Live video");
        layout(kcard);
        save(kcard, "assistant-grok-live");
    }

    private static boolean containsText(View view, String part) {
        if (view instanceof TextView text && text.getText().toString().contains(part)) return true;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++)
            if (containsText(group.getChildAt(i), part)) return true;
        return false;
    }

    private static boolean isInside(View view, View ancestor) {
        for (android.view.ViewParent p = view.getParent(); p != null; p = p.getParent()) if (p == ancestor) return true;
        return false;
    }

    private void layout(View view) {
        view.measure(View.MeasureSpec.makeMeasureSpec(PodUi.dp(activity, 480), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(PodUi.dp(activity, 680), View.MeasureSpec.AT_MOST));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
    }

    private static int bottomInCard(View view, View card) {
        int bottom = view.getBottom();
        for (android.view.ViewParent parent = view.getParent(); parent instanceof View
                && parent != card; parent = parent.getParent()) bottom += ((View) parent).getTop();
        return bottom;
    }
    private static Button findButton(View view, String label) {
        if (view instanceof Button button && label.contentEquals(button.getText())) return button;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            Button found = findButton(group.getChildAt(i), label); if (found != null) return found;
        }
        return null;
    }
    private static TextView findText(View view, String label) {
        if (view instanceof TextView text && label.contentEquals(text.getText())) return text;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            TextView found = findText(group.getChildAt(i), label); if (found != null) return found;
        }
        return null;
    }
    private static View findDescription(View view, String description) {
        if (view.getContentDescription() != null
                && description.contentEquals(view.getContentDescription())) return view;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            View found = findDescription(group.getChildAt(i), description);
            if (found != null) return found;
        }
        return null;
    }
    private void save(View card, String name) throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(card.getWidth(), card.getHeight(), Bitmap.Config.ARGB_8888);
        try {
            card.draw(new Canvas(bitmap));
            try (FileOutputStream stream = new FileOutputStream(new File(
                    getTargetContext().getCacheDir(), name + "-" + BuildConfig.VERSION_CODE + ".png"))) {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream), "Synthetic screenshot saved");
            }
        } finally { bitmap.recycle(); }
    }
}
