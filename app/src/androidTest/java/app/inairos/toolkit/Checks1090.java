package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Build;
import android.os.SystemClock;
import android.speech.RecognizerIntent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/**
 * 1090: a command said in parts (this Pod's recognizer splits speech at short pauses) counts as a whole; the recognizer
 * is asked for a segmented session; the outcome log carries counts, never words; cyan is kept for things that open:
 * the Voice commands page's tags are white and its checkboxes use the selection blue. Synthetic data only.
 */
final class Checks1090 {
    private static int checks;

    private static void require(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
        checks++;
    }

    private static <T> T onMain(Instrumentation test, Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        test.runOnMainSync(task);
        return task.get();
    }

    /** For exact 1089: the Voice commands page draws its info tags ("Multi-window") in cyan. */
    static String previous(Instrumentation test) throws Exception {
        Activity page = open(test);
        try {
            List<TextView> tags = onMain(test, () -> tagLines(page));
            if (tags.isEmpty()) throw new AssertionError("No tag line found");
            for (TextView tag : tags)
                if (tag.getCurrentTextColor() == PodUi.CYAN) throw new AssertionError("Voice command tags are cyan");
            return "the tags aren't cyan";
        } finally {
            close(test, page);
        }
    }

    static String run(Instrumentation test) throws Exception {
        checks = 0;
        try {
            parts();
            intent(test.getTargetContext());
            colors();
            page(test);
        } catch (AssertionError failure) {
            throw failure;
        } catch (Throwable failure) {
            Throwable cause = failure;
            while ((cause instanceof java.lang.reflect.InvocationTargetException
                    || cause instanceof java.util.concurrent.ExecutionException) && cause.getCause() != null) {
                cause = cause.getCause();
            }
            if (cause instanceof AssertionError assertion) throw assertion;
            throw new AssertionError(cause.toString(), failure);
        }
        return checks + " checks: a command said in parts counts as a whole (also when the recognizer repeats earlier "
                + "parts, not a word inside another); segments; a finished part's other guesses still count for no or "
                + "cancel; a blank final result clears an older guess; counts without words; a segmented session only "
                + "for offline commands; cyan only for openers (selection blue, white tags, blue checkboxes, white "
                + "icons show focus)";
    }

    // ---- A command said in parts -----------------------------------------------------------------------------------
    private static void parts() {
        HeardWords words = new HeardWords();
        words.nextPart();
        require(words.update("open"), "First part");
        words.nextPart();  // A short pause: the recognizer starts a new stretch
        require("open".equals(words.words()), "The finished part stays");
        require(words.update("settings") && "open settings".equals(words.words()), "Parts joined: " + words.words());
        require(words.all().equals(List.of("open settings")), "Alternatives follow the earlier part");
        // A recognizer whose partial text already repeats the earlier part isn't doubled.
        words.clear();
        words.update("open");
        words.nextPart();
        require(words.update("Open settings") && "Open settings".equals(words.words()), "Not doubled: " + words.words());
        // Alternatives of the current part each follow the earlier part; a "no" in any still counts.
        words.clear();
        words.update("close");
        words.nextPart();
        words.update(List.of("settings", "no"));
        require(words.all().equals(List.of("close settings", "close no")), "Every alternative after the earlier part");
        // A segment (the recognizer handing a part over) ends the part; the next words follow it.
        words.clear();
        require(words.segment(List.of("volume")) && "volume".equals(words.words()), "A segment counts");
        require(words.update("50") && "volume 50".equals(words.words()), "Words after a segment follow it");
        // A segment with no words ends its part with nothing heard: the partial guess no longer counts.
        require(words.segment(List.of(" ", "")) && "volume".equals(words.words()), "A blank segment drops the partial");
        require(!words.segment(null) && "volume".equals(words.words()), "Finished parts stay");
        // A part that ended with only a blank best guess adds nothing; the earlier words remain the answer.
        words.clear();
        words.update("yes");
        words.nextPart();
        words.update(List.of("", "uh"));
        require("yes".equals(words.words()) && words.all().get(0).equals("yes"), "A blank guess keeps the finished part");
        // Within one part a blank newer best guess still replaces an older one (only a real first guess confirms).
        words.clear();
        words.update("yes");
        require(words.update(List.of("", "no")) && words.words().isEmpty() && words.all().equals(List.of("", "no")),
                "Same part: a blank best guess stays first");
        // The outcome log's counts never contain the words.
        words.clear();
        words.nextPart();
        words.update("open the compass");
        words.nextPart();
        words.update("please");
        words.segment(List.of("please"));
        String counts = words.counts();
        require(!counts.contains("open") && !counts.contains("compass") && !counts.contains("please"),
                "Counts carry no words: " + counts);
        require(counts.contains("partials=2") && counts.contains("segments=1") && counts.contains("parts=2")
                && counts.contains("words=4"), "Counts: " + counts);
        // A segment arriving after the next stretch began (before it has words) is the previous part's final
        // version: it replaces the provisional words instead of being added after them.
        words.clear();
        words.update(List.of("opn", "cancel"));
        words.nextPart();
        require(words.segment(List.of("open", "oven")) && words.revisedLast(), "A late final version");
        require("open".equals(words.words()) && words.others().equals(List.of("oven")),
                "It replaces the provisional words and their other guesses: " + words.words() + " " + words.others());
        require(words.update("settings") && "open settings".equals(words.words()), "The next part follows it");
        words.segment(List.of("settings"));
        require(!words.revisedLast() && "open settings".equals(words.words()), "The current part's own segment");
        words.clear();
        words.update("noise");
        words.nextPart();
        words.segment(null);
        require(!words.any(), "A blank late final version drops the provisional words");
        words.clear();
        require(!words.any() && words.counts().contains("partials=0") && words.counts().contains("words=0"),
                "A new listen starts empty");
        require("a b".equals(HeardWords.join("a", "b")) && "A b".equals(HeardWords.join("a", "A b"))
                && "a".equals(HeardWords.join("a", "")) && "b".equals(HeardWords.join("", "b")), "join");
        // A single earlier word must match whole; a grown last word of several isn't doubled.
        require("open OpenVPN".equals(HeardWords.join("open", "OpenVPN")), "A word inside another isn't a repeat");
        require("open settings please".equals(HeardWords.join("open setting", "open settings please")),
                "A grown last word: " + HeardWords.join("open setting", "open settings please"));
        require("volume 50".equals(HeardWords.join("volume", "50")), "Different words are joined");
        // A finished part's other guesses still count for a no or cancel.
        words.clear();
        require(words.segment(List.of("yes", "no")) && words.others().contains("no"), "A segment's other guess kept");
        words.clear();
        words.update(List.of("open", "cancel"));
        words.nextPart();
        require(words.others().contains("cancel") && "open".equals(words.words()), "A part's other guess kept");
        words.update(List.of("settings"));
        require(words.others().contains("settings"), "Once a part ended, the current part's guesses on their own");
        words.clear();
        require(words.others().isEmpty(), "Cleared with the words");
        // A final result: a blank one clears the current part's older guess; a real one follows the earlier parts.
        words.update("yes");
        words.result(List.of(""));
        require(!words.any() && words.all().isEmpty(), "A blank final result clears an older yes");
        words.update("open");
        words.nextPart();
        words.update("settings");
        words.result(null);
        require("open".equals(words.words()) && words.all().equals(List.of("open")), "The finished part stays");
        words.clear();
        words.update("volume");
        words.nextPart();
        words.result(List.of("50", "fifty"));
        require(words.all().equals(List.of("volume 50", "volume fifty")), "Final result after the earlier part");
        require(HeardWords.SPEECH_START_SETTLE_MS > HeardWords.SETTLE_MS, "A new stretch gets longer for its words");
        // "Cancel" in a guess checked on its own wins; other words don't.
        VoiceCommands.Names names = new VoiceCommands.Names(java.util.Map.of(), java.util.Map.of(), java.util.Map.of(),
                java.util.Map.of());
        VoiceCommands.State state = new VoiceCommands.State(true, false, true, false);
        VoiceCommands.Match cancel = VoiceCommands.cancelIn(List.of("settings", "cancel"), names, List.of(), state);
        require(cancel != null && cancel.command().id().equals("cancel"), "cancelIn finds cancel");
        require(VoiceCommands.cancelIn(List.of("open settings", "the timer"), names, List.of(), state) == null,
                "cancelIn ignores other words");
        // An exact command of the joined words beats a "cancel" heard only on its own in a part.
        VoiceCommands.Match clear = VoiceCommands.match(List.of("clear the timer"), List.of("cancel"), names,
                List.of(), state);
        require(clear != null && clear.command().id().equals("timer_cancel"),
                "Clear the timer stays: " + (clear == null ? null : clear.command().id()));
        VoiceCommands.Match vetoed = VoiceCommands.match(List.of("open settings cancel"), List.of("cancel"), names,
                List.of(), state);
        require(vetoed != null && vetoed.command().id().equals("cancel"), "Otherwise cancel wins");
        require(VoiceCommands.match(List.of("open settings cancel"), List.of(), names, List.of(), state) == null
                || !VoiceCommands.match(List.of("open settings cancel"), List.of(), names, List.of(), state).exact(),
                "Without it, the joined words aren't an exact command");
    }

    // ---- The recognition request ---------------------------------------------------------------------------------
    private static void intent(Context context) {
        Intent request = VoiceCommandSession.recognizerIntent(context, false, true);
        if (Build.VERSION.SDK_INT >= 33) {
            require(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS.equals(
                    request.getStringExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION)), "A segmented session");
            Object minimum = request.getExtras().get(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS);
            require(minimum instanceof Integer && (Integer) minimum == 9_000, "Its length, as an Integer: " + minimum);
        } else {
            checks++;
        }
        require(request.getExtras().get(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS)
                instanceof Integer, "Silence lengths stay Integers");
        require(request.getBooleanExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false), "Partial results");
        require(request.getBooleanExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false), "Offline stays offline");
        // A yes/no listen and the online recognizer keep the standard request.
        Intent confirm = VoiceCommandSession.recognizerIntent(context, false, false);
        Intent online = VoiceCommandSession.recognizerIntent(context, true, true);
        require(!confirm.hasExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION)
                && !confirm.hasExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS), "Yes/no isn't segmented");
        require(!online.hasExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION)
                && !online.hasExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS), "Online isn't segmented");
        require(!online.getBooleanExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false), "Online stays online");
    }

    // ---- Colors ------------------------------------------------------------------------------------------------------
    private static boolean blueish(int color) {
        return Color.blue(color) > Color.green(color) + 30;
    }

    private static void colors() {
        require(PodUi.ACTIVE == PodUi.SELECTED_FOCUS && PodUi.ACTIVE != PodUi.CYAN, "The selection blue isn't cyan");
        require(blueish(PodUi.ACTIVE) && !blueish(PodUi.CYAN), "ACTIVE reads blue, CYAN doesn't");
        require(blueish(PodWidgetControlPalette.SELECTED_BORDER) && blueish(PodWidgetControlPalette.SELECTED_FILL),
                "Pod selected rows are blue, not steel-cyan");
        require(PodWidgetControlPalette.PRESSED_BORDER == 0xFF65E6FF, "Press feedback is unchanged");
        require(MediaWidgetLayout.PROGRESS_COLOR == PodUi.ACTIVE, "Media progress in the selection blue");
        // White icons and in-place actions still show hover, press and focus.
        ColorStateList white = PodUi.iconFeedbackTint(PodUi.TEXT);
        require(white.getDefaultColor() == PodUi.TEXT, "White at rest");
        for (int state : new int[]{android.R.attr.state_focused, android.R.attr.state_hovered,
                android.R.attr.state_pressed})
            require(white.getColorForState(new int[]{state}, PodUi.TEXT) == PodUi.SELECTED_FOCUS,
                    "White icons turn the focus blue: " + state);
        require("Set up remote".equals(LgRemotePanel.SET_UP_REMOTE), "LG setup label");
    }

    // ---- The Voice commands page -------------------------------------------------------------------------------------
    private static Activity open(Instrumentation test) {
        Activity page = test.startActivitySync(new Intent(test.getTargetContext(), VoiceCommandsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        test.waitForIdleSync();
        SystemClock.sleep(600L);
        return page;
    }

    private static void close(Instrumentation test, Activity page) throws Exception {
        onMain(test, () -> { page.finish(); return null; });
        test.waitForIdleSync();
    }

    /** The tag lines under the commands ("Multi-window", "Pod screen  ·  Asks first"). */
    private static List<TextView> tagLines(Activity page) {
        List<TextView> all = new ArrayList<>(), tags = new ArrayList<>();
        collect(page.getWindow().getDecorView(), all);
        for (TextView view : all) {
            // The page's tabs (All | External display | Pod screen) are tappable; tag lines aren't.
            if (view.isClickable() || view.getParent() instanceof DrawerTabs) continue;
            String text = String.valueOf(view.getText());
            boolean tagWords = text.equals("Multi-window") || text.equals("Asks first") || text.equals("Pod screen")
                    || text.contains("  ·  Asks first") || text.contains("Multi-window  ·  ")
                    || text.contains("  ·  Multi-window") || text.startsWith("Pod screen  ·  ");
            if (tagWords) tags.add(view);
        }
        return tags;
    }

    private static void collect(View node, List<TextView> out) {
        if (node instanceof TextView text && !(node instanceof CompoundButton)) out.add(text);
        if (node instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), out);
    }

    private static void boxes(View node, List<CompoundButton> out) {
        if (node instanceof CompoundButton box) out.add(box);
        if (node instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) boxes(group.getChildAt(i), out);
    }

    private static void page(Instrumentation test) throws Exception {
        Activity page = open(test);
        try {
            onMain(test, () -> {
                List<TextView> tags = tagLines(page);
                require(tags.size() >= 2, "Tag lines found: " + tags.size());
                for (TextView tag : tags)
                    require(tag.getCurrentTextColor() == PodUi.TEXT, "Tags are white, not cyan: " + tag.getText());
                List<CompoundButton> boxes = new ArrayList<>();
                boxes(page.getWindow().getDecorView(), boxes);
                int tinted = 0;
                for (CompoundButton box : boxes) {
                    ColorStateList tint = box.getButtonTintList();
                    if (tint == null) continue;
                    int on = tint.getColorForState(new int[]{android.R.attr.state_checked, android.R.attr.state_enabled},
                            tint.getDefaultColor());
                    require(on != PodUi.CYAN, "A checked box isn't cyan");
                    if (on == PodUi.ACTIVE) tinted++;
                }
                require(tinted >= 1, "Checked boxes use the selection blue: " + tinted + " of " + boxes.size());
                return null;
            });
            picture(test, "voice-page");
        } finally {
            close(test, page);
        }
    }

    private static void picture(Instrumentation test, String name) throws Exception {
        test.waitForIdleSync();
        SystemClock.sleep(300L);
        android.graphics.Bitmap image = test.getUiAutomation().takeScreenshot();
        if (image == null) return;
        File dir = new File(test.getTargetContext().getExternalFilesDir(null), "audit/checks1090");
        require(dir.isDirectory() || dir.mkdirs(), "Picture directory");
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
        } finally {
            image.recycle();
        }
    }
}
