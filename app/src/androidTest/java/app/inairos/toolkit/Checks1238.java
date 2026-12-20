package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.Spanned;
import android.text.style.DrawableMarginSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.StyleSpan;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * The shorter Help popups and their look, whose Start on boot each startup text means, the fan curve notes, and the
 * yellow screen share warnings. Texts are read from the app as installed, so the previous build runs the same checks
 * and fails them. The round screen popups have their own shell probe, PodServicePopup1238Probe.
 */
final class Checks1238 {
    private static final String SHARE = "Hide passwords, account details and private notifications before sharing your screen.";
    private final Instrumentation inst;
    private final Context app;
    private final int width;
    private final List<String> problems = new ArrayList<>();
    private int checked;

    private Checks1238(Instrumentation inst) {
        this.inst = inst;
        app = inst.getTargetContext();
        width = app.getResources().getDisplayMetrics().widthPixels;
    }

    static String run(Instrumentation inst, String part) throws Exception {
        Checks1116.stopControls(inst.getTargetContext());
        Checks1238 checks = new Checks1238(inst);
        String done = switch (part) {
            case "share" -> checks.share();
            case "look" -> checks.look();
            case "policy" -> checks.policy();
            default -> checks.words();
        };
        if (!checks.problems.isEmpty()) throw new AssertionError(checks.problems.size() + " of " + checks.checked + ": " + String.join(" | ", checks.problems));
        return done + ", " + checks.checked + " checks";
    }

    private void check(boolean ok, String problem) {
        checked++;
        if (!ok) problems.add(problem);
    }

    /** A constant as the installed app has it (a direct reference would be copied into the test app). */
    private static String text(String type, String name) throws Exception {
        for (Field field : Class.forName("app.inairos.toolkit." + type).getDeclaredFields()) if (field.getName().equals(name)) {
            field.setAccessible(true);
            return (String) field.get(null);
        }
        return "";
    }

    private static int words(String text) {
        return text.replace("**", "").trim().split("\\s+").length;
    }

    // ---- the texts ----

    private String words() throws Exception {
        String assistant = text("AssistantPicker", "CHOOSER_HELP"), overlap = text("PerAppAutomationsActivity", "OVERLAP_HELP"),
                sketch = text("SketchpadSettingsActivity", "GUIDE"), root = text("RootBootPresentation", "HELP"),
                startup = text("WidgetStartupControls", "DECK_HELP"), shortcut = text("ServiceShortcutHelp", "HELP_TEXT");
        check(words(assistant) <= 110 && assistant.contains("**Gemini Live and Grok Live:** start in the mode you choose"), "AI & Voice Assistant: " + words(assistant) + " words");
        check(words(overlap) <= 120 && overlap.contains("**Start over (default):**") && overlap.contains("**Let it finish:**"), "When automations overlap: " + words(overlap) + " words");
        check(!sketch.isEmpty() && words(sketch) <= 115 && sketch.contains("**Shapes:** drag from corner to corner"), "Sketchpad guide: " + words(sketch) + " words");
        check(words(root) <= 120 && root.endsWith("Requires: Root selected in Toolkit, with Start on boot turned on") && !root.contains("**"), "Root startup script: " + words(root) + " words");
        check(words(shortcut) <= 75 && shortcut.endsWith("Requires: Shizuku or Root, already connected"), "Service shortcut: " + words(shortcut) + " words");
        check(startup.contains("**Standard:**") && startup.contains("• Start on boot and Widget Deck turned on in Toolkit")
                && startup.contains("• Display over other apps allowed for Toolkit") && startup.contains("turn on Start on boot in the Shizuku app too"), "Pod widget startup doesn't list what Standard needs");
        for (String help : new String[]{assistant, overlap, sketch, root, startup, shortcut})
            check(!help.contains("Direct Root") && !help.contains("bounded") && !help.contains("; "), "Old words in: " + help.substring(0, Math.min(40, help.length())));
        // Toolkit and Shizuku both have a Start on boot switch.
        Method hint = Class.forName("app.inairos.toolkit.WidgetStartupControls").getDeclaredMethod("standardHint", boolean.class, boolean.class, boolean.class);
        hint.setAccessible(true);
        check("Turn on Toolkit's Start on boot.".equals(hint.invoke(null, false, true, true)), "Hint: " + hint.invoke(null, false, true, true));
        check("Turn on Toolkit's Start on boot and Widget Deck. Allow Display over other apps.".equals(hint.invoke(null, false, false, false)), "Hint: " + hint.invoke(null, false, false, false));
        check("".equals(hint.invoke(null, true, true, true)), "A hint with nothing missing");
        String reading = text("FanCurve", "READING_NOTE"), override = text("FanCurve", "AUTO_NOTE");
        check(reading.contains("average from the Pod's built-in sensors") && !reading.contains("INAIR's fan reading"), "Fan temperatures: " + reading);
        check(override.startsWith("The fan stops following these temperatures when:\n• ") && override.contains("\n• the Pod gets hot and you've chosen Full speed"), "Fan override: " + override);
        return "Help, startup and fan wording";
    }

    // ---- the Help popups as shown ----

    private String look() throws Exception {
        String plain = "One.\n\n**Name:** does this.\n• A point\n\nRequires: This\n• And that\n\nAfter";
        Class<?> help;
        try {
            help = Class.forName("app.inairos.toolkit.HelpText");
        } catch (ClassNotFoundException older) {
            throw new AssertionError("The Help popups have no bold names or yellow requirements");
        }
        Method of = help.getDeclaredMethod("of", Context.class, String.class);
        of.setAccessible(true);
        Spanned styled = (Spanned) of.invoke(null, app, plain);
        String shown = styled.toString().replace(LastWords.NO_BREAK, ' ');
        check("One.\n\nName: does this.\n• A point\n\nRequires: This\n• And that\n\nAfter".equals(shown), "Text: " + shown);
        check(bold(styled, "Name:") && bold(styled, "Requires:") && !bold(styled, "does") && !bold(styled, "This"), "Bold parts");
        check(amber(styled, "Requires:") && amber(styled, "And that") && !amber(styled, "After") && !amber(styled, "A point"), "Yellow parts");
        check(styled.getSpans(0, shown.length(), LeadingMarginSpan.class).length == 2, "Both bullets keep their wrapped lines in place");
        check("".equals(of.invoke(null, app, "").toString()), "Empty text");
        check(of.invoke(null, app, "Closing it cancels the opening.\nOne two three four").toString().contains("three" + LastWords.NO_BREAK + "four"), "The last two words stay together");

        Activity settings = open(SettingsHubActivity.class);
        popup(settings, "shortcut", "ServiceShortcutHelp", "show", "Requires: Shizuku or Root, already connected");
        popup(settings, "root", "RootBootHelperControls", "showHelp", "Requires: Root selected in Toolkit, with Start on boot turned on");
        popup(settings, "assistant", "AssistantPicker", "showChooserHelp", null);
        View[] controls = new View[1];
        inst.runOnMainSync(() -> {
            controls[0] = new WidgetStartupControls(settings, true);
            controls[0].findViewWithTag("widget-startup-help").performClick();
        });
        dialog("startup", "Requires:\n• Start on boot and Widget Deck turned on in Toolkit", "Requires: Root selected in Toolkit, with Start on boot turned on");
        inst.runOnMainSync(settings::finish);

        Activity sketch = open(SketchpadSettingsActivity.class);
        Method guide = SketchpadSettingsActivity.class.getDeclaredMethod("showGuide");
        guide.setAccessible(true);
        inst.runOnMainSync(() -> call(guide, sketch));
        dialog("sketchpad");
        inst.runOnMainSync(sketch::finish);

        Activity automations = open(PerAppAutomationsActivity.class);
        inst.runOnMainSync(() -> {
            for (Method method : PerAppAutomationsActivity.class.getDeclaredMethods())
                if (method.getName().equals("showOverlapHelp")) {
                    method.setAccessible(true);
                    call(method, automations);
                }
        });
        dialog("overlap");
        inst.runOnMainSync(automations::finish);
        return "Help popups at " + width + " px";
    }

    private void popup(Activity page, String name, String type, String method, String needs) throws Exception {
        Method show = Class.forName("app.inairos.toolkit." + type).getDeclaredMethod(method, Activity.class);
        show.setAccessible(true);
        inst.runOnMainSync(() -> call(show, null, page));
        if (needs == null) dialog(name); else dialog(name, needs);
    }

    /** The open popup: no marks left, its requirements yellow, and its button on the screen. */
    private void dialog(String name, String... needs) throws Exception {
        inst.waitForIdleSync();
        SystemClock.sleep(500L);
        TextView[] body = new TextView[1];
        inst.runOnMainSync(() -> {
            for (View root : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
                TextView longest = longest(root, null);
                if (root.hasWindowFocus() && longest != null) body[0] = longest;
            }
        });
        check(body[0] != null, name + ": no popup");
        if (body[0] == null) return;
        String shown = body[0].getText().toString().replace(LastWords.NO_BREAK, ' ');
        check(shown.length() > 250, name + ": wrong text " + shown);
        check(!shown.contains("**"), name + ": marks show in the text");
        check(body[0].getText() instanceof Spanned styled && styled.getSpans(0, styled.length(), StyleSpan.class).length > 0, name + ": nothing is bold");
        for (String need : needs) check(shown.contains(need) && amber((Spanned) body[0].getText(), need.split("\n")[0]), name + " doesn't show in yellow: " + need);
        save(name);
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        inst.waitForIdleSync();
        SystemClock.sleep(250L);
    }

    private static TextView longest(View from, TextView best) {
        if (from instanceof TextView view && view.isShown() && (best == null || view.length() > best.length())) best = view;
        if (from instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) best = longest(group.getChildAt(i), best);
        return best;
    }

    // ---- the screen share warning ----

    private String share() throws Exception {
        Activity voice = open(VoiceCommandsActivity.class);
        View root = voice.getWindow().getDecorView();
        for (String id : new String[]{"gemini_screen", "grok_screen"}) {
            View item = root.findViewWithTag("voice-command:" + id);
            check(item != null, "No " + id + " row");
            if (item == null) continue;
            inst.runOnMainSync(() -> item.requestRectangleOnScreen(new android.graphics.Rect(0, 0, item.getWidth(), item.getHeight()), true));
            SystemClock.sleep(300L);
            warning(item, "Voice commands " + id);
        }
        // No other command carries it.
        List<TextView> all = new ArrayList<>();
        inst.runOnMainSync(() -> collect(root, all));
        check(all.size() == 2, all.size() + " screen share notes on Voice commands");
        save("share-voice");
        inst.runOnMainSync(voice::finish);
        inst.waitForIdleSync();

        Activity page = open(SettingsHubActivity.class);
        inst.runOnMainSync(() -> AssistantPicker.showShortcutChoice(page, false, null, pkg -> {}));
        inst.waitForIdleSync();
        SystemClock.sleep(700L);
        List<View> windows = new ArrayList<>();
        inst.runOnMainSync(() -> windows.addAll(android.view.inspector.WindowInspector.getGlobalWindowViews()));
        List<TextView> notes = new ArrayList<>();
        for (View window : windows) if (window != page.getWindow().getDecorView()) inst.runOnMainSync(() -> collectHidden(window, notes));
        // Present only when Gemini or Grok is installed; otherwise the picker's own builder is checked.
        if (notes.isEmpty()) {
            for (Method method : AssistantPicker.class.getDeclaredMethods()) if (method.getName().equals("screenShareWarning")) {
                method.setAccessible(true);
                notes.add((TextView) method.invoke(null, page, 13f));
            }
        }
        check(!notes.isEmpty(), "The picker has no separate screen share warning");
        for (TextView note : notes) warning(note, "Picker");
        Method live = AssistantPicker.class.getDeclaredMethod("liveNote", Context.class, boolean.class);
        live.setAccessible(true);
        for (boolean gemini : new boolean[]{true, false}) check(!((String) live.invoke(null, page, gemini)).contains("Hide passwords"), "The how-it-opens note still carries the warning");
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        inst.runOnMainSync(page::finish);
        return "Screen share warnings at " + width + " px";
    }

    private void warning(View from, String where) {
        List<TextView> found = new ArrayList<>();
        collectHidden(from, found);
        check(found.size() == 1, where + ": " + found.size() + " notes");
        if (found.isEmpty()) return;
        TextView note = found.get(0);
        check(note.getCurrentTextColor() == PodUi.WARNING, where + ": the note isn't yellow");
        check(SHARE.equals(note.getText().toString().replace(LastWords.NO_BREAK, ' ')), where + ": " + note.getText());
        check(note.getText() instanceof Spanned styled && styled.getSpans(0, styled.length(), DrawableMarginSpan.class).length == 1, where + ": no warning icon");
        if (note.getText() instanceof Spanned styled) for (DrawableMarginSpan span : styled.getSpans(0, styled.length(), DrawableMarginSpan.class)) {
            int margin = span.getLeadingMargin(true);
            check(margin >= PodUi.dp(note.getContext(), 18) && margin <= PodUi.dp(note.getContext(), 26) && margin == span.getLeadingMargin(false), where + ": the text starts " + margin + " px in");
        }
    }

    private static void collect(View from, List<TextView> into) {
        if (from.getVisibility() != View.VISIBLE) return;
        if (from instanceof TextView view && view.getText().toString().replace(LastWords.NO_BREAK, ' ').contains(SHARE)) into.add(view);
        if (from instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), into);
    }

    private static void collectHidden(View from, List<TextView> into) {
        if (from instanceof TextView view && view.getText().toString().replace(LastWords.NO_BREAK, ' ').contains(SHARE)) into.add(view);
        if (from instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) collectHidden(group.getChildAt(i), into);
    }

    // ---- which popups may show on the Pod's screen ----

    private String policy() throws Exception {
        Class<?> type;
        try {
            type = Class.forName("app.inairos.toolkit.PodServicePopup");
        } catch (ClassNotFoundException older) {
            throw new AssertionError("Start and Stop popups never show on the Pod's screen");
        }
        var pictures = ControllerFeedbackAssets.render(app);
        int own = 0;
        for (String key : pictures.keySet()) {
            if (key.endsWith("_pod") || key.endsWith("_notice")) continue;
            boolean service = PodServicePopup.service(key);
            if (service) {
                own++;
                check(pictures.containsKey(key + "_pod"), key + " has no Pod picture");
                var bounds = new android.graphics.BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                byte[] png = pictures.get(key + "_pod");
                android.graphics.BitmapFactory.decodeByteArray(png, 0, png.length, bounds);
                double corner = Math.hypot(bounds.outWidth / 2.0, bounds.outHeight / 2.0);
                check(corner <= 204, key + ": its corners leave the round screen (" + Math.round(corner) + " from the middle)");
            } else check(!PodServicePopup.onPod(key, false, true), key + " would show on the Pod's screen");
        }
        // Three countdown steps each, three release hints each, and four results.
        check(own == 16, own + " Start and Stop popups");
        check(PodServicePopup.onPod(ControllerFeedbackAssets.STARTED, false, true) && !PodServicePopup.onPod(ControllerFeedbackAssets.STARTED, true, true)
                && !PodServicePopup.onPod(ControllerFeedbackAssets.STARTED, false, false) && !PodServicePopup.service(null) && !PodServicePopup.service("voice"), "When it may show");
        check(PodServicePopup.starting("start_progress_1") && PodServicePopup.starting("release_START_2") && PodServicePopup.starting(ControllerFeedbackAssets.STARTING)
                && !PodServicePopup.starting(ControllerFeedbackAssets.STARTED) && !PodServicePopup.starting(ControllerFeedbackAssets.SERVICE_STOPPED) && !PodServicePopup.starting(null), "Popups of a start in progress");
        check(PodServicePopup.duration(-1L) == 8_000L && PodServicePopup.duration(2_500L) == 2_500L && PodServicePopup.duration(60_000L) == 13_000L, "How long it may stay");
        check(PodServicePopup.changesScreen(0, 3) && PodServicePopup.changesScreen(3, 0) && !PodServicePopup.changesScreen(0, 0) && !PodServicePopup.changesScreen(3, 5), "Moving between screens");
        check(type != null, "");
        return "round screen popup rules";
    }

    // ---- shared ----

    private static boolean bold(Spanned text, String part) {
        int at = text.toString().indexOf(part);
        for (StyleSpan span : text.getSpans(at, at + part.length(), StyleSpan.class))
            if (span.getStyle() == Typeface.BOLD && text.getSpanStart(span) <= at && text.getSpanEnd(span) >= at + part.length()) return true;
        return false;
    }

    private static boolean amber(Spanned text, String part) {
        int at = text.toString().replace(LastWords.NO_BREAK, ' ').indexOf(part);
        for (ForegroundColorSpan span : text.getSpans(at, at + part.length(), ForegroundColorSpan.class))
            if (span.getForegroundColor() == PodUi.WARNING && text.getSpanStart(span) <= at && text.getSpanEnd(span) >= at + part.length()) return true;
        return false;
    }

    private static void call(Method method, Object on, Object... args) {
        try {
            method.invoke(on, args);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(method.getName() + ": " + failure.getCause(), failure);
        }
    }

    private Activity open(Class<? extends Activity> type) {
        Activity page = inst.startActivitySync(new Intent(app, type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        SystemClock.sleep(700L);
        return page;
    }

    private void save(String name) throws Exception {
        Bitmap picture = inst.getUiAutomation().takeScreenshot();
        try (FileOutputStream out = new FileOutputStream(new File(app.getExternalFilesDir(null), "new38-" + name + "-" + width + ".png"))) {
            picture.compress(Bitmap.CompressFormat.PNG, 100, out);
        } finally {
            picture.recycle();
        }
    }
}
