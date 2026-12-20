package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/**
 * Voice commands: the page (tabs, groups, own phrases, typed test, options) in three window sizes, both settings
 * searches, backup, restore and reset of its four settings, which buttons offer it, and the Pod card. Synthetic
 * phrases only; nothing is listened to and no command runs.
 */
final class Voice1087Checks {
    private static final String[] SIZES = {"1920x1080", "1440x1080", "810x1080"};

    private Voice1087Checks() { }

    private static void require(boolean ok, String why) { if (!ok) throw new AssertionError(why); }

    private static <T> T onMain(Instrumentation test, Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        test.runOnMainSync(task);
        return task.get();
    }

    /** What 1086 lacks: the page, the button action and the settings. Reflection only, so it runs on 1086 too. */
    static String runPreviousOnly(Instrumentation test) throws Exception {
        try {
            Class.forName("app.inairos.toolkit.VoiceCommandsActivity");
        } catch (ClassNotFoundException missing) {
            throw new AssertionError("No Voice commands page");
        }
        boolean action = false;
        for (Object value : AppPreferences.ShortcutAction.class.getEnumConstants())
            action |= ((Enum<?>) value).name().equals("VOICE_COMMANDS");
        require(action, "No Voice commands button action");
        return "Voice commands page and button action present";
    }

    static String run(Instrumentation test) throws Exception {
        Context context = test.getTargetContext();
        SharedPreferences prefs = context.getSharedPreferences(VoiceCommandSettings.FILE, Context.MODE_PRIVATE);
        int checks = 0;
        try {
            checks += stored();
            checks += choices();
            checks += searches();
            checks += backup(context, prefs);
            checks += cards(test);
            checks += page(test, prefs);
        } finally {
            prefs.edit().remove(VoiceCommandSettings.KEY_ONLINE).remove(VoiceCommandSettings.KEY_ASK_CLOSE)
                    .remove(VoiceCommandSettings.KEY_SHOW_HEARD).remove(VoiceCommandSettings.KEY_PHRASES).commit();
            shell(test, "wm size 1920x1080");
        }
        return checks + " checks: own phrases stored by ID, button choices, both searches, backup/restore/reset, "
                + "Pod and glasses cards, the page in " + SIZES.length + " sizes with its tabs, search, test and phrases";
    }

    // ---- own phrases as stored ---------------------------------------------------------------------------------
    private static int stored() throws Exception {
        List<VoiceCommands.Own> phrases = List.of(
                new VoiceCommands.Own("my settings", "open_app", "com.android.settings"),
                new VoiceCommands.Own("half volume", "volume_set", "50"),
                new VoiceCommands.Own("tea time", "timer", "180"),
                new VoiceCommands.Own("reading please", "gesture_mode", "READER"));
        String encoded = VoiceCommandSettings.encode(phrases);
        require(VoiceCommandSettings.parse(encoded).equals(phrases), "Own phrases survive saving");
        require(VoiceCommandSettings.validEncoded(encoded) && VoiceCommandSettings.validEncoded(""), "Saved list is valid");
        JSONArray list = new JSONArray(encoded);
        require(list.getJSONObject(0).length() == 3 && !list.getJSONObject(0).has("name"),
                "Only phrase, command and target (an ID, never a name) are stored");
        String[] bad = {
                "[{\"phrase\":\"x y\",\"command\":\"no_such\",\"target\":\"\"}]",
                "[{\"phrase\":\"my settings\",\"command\":\"open_app\",\"target\":\"Settings app\"}]",
                "[{\"phrase\":\"loud\",\"command\":\"volume_set\",\"target\":\"150\"}]",
                "[{\"phrase\":\"stop it\",\"command\":\"cancel\",\"target\":\"\"}]",
                "[{\"phrase\":\"a\",\"command\":\"battery\",\"target\":\"\"},{\"phrase\":\"A\",\"command\":\"time\",\"target\":\"\"}]",
                "[{\"phrase\":\"power\",\"command\":\"battery\",\"target\":\"\",\"name\":\"x\"}]",
                "{not json", "[1]",
                // Trailing data, deep nesting, the same words in another order, and reserved words.
                "[{\"phrase\":\"power\",\"command\":\"battery\",\"target\":\"\"}] extra",
                "[[[{\"phrase\":\"power\",\"command\":\"battery\",\"target\":\"\"}]]]",
                "[{\"phrase\":\"good night\",\"command\":\"battery\",\"target\":\"\"},{\"phrase\":\"night good\",\"command\":\"time\",\"target\":\"\"}]",
                "[{\"phrase\":\"never mind\",\"command\":\"battery\",\"target\":\"\"}]",
                "[{\"phrase\":\"what can I say\",\"command\":\"battery\",\"target\":\"\"}]",
                // Comments, single quotes and bare words, which could hide brackets from the depth count.
                "[/*\"*/[[[{\"phrase\":\"power\",\"command\":\"battery\",\"target\":\"\"}]]]]",
                "[{\"phrase\":\"power\",\"command\":\"battery\",\"target\":\"\"}] // note",
                "[{'phrase':'power','command':'battery','target':''}]",
                "[{phrase:\"power\",command:\"battery\",target:\"\"}]"};
        for (String json : bad) require(!VoiceCommandSettings.validEncoded(json), "Backup refuses " + json);
        JSONArray many = new JSONArray();
        for (int i = 0; i <= VoiceCommandSettings.MAX_PHRASES; i++)
            many.put(new JSONObject().put("phrase", "phrase number " + i).put("command", "battery").put("target", ""));
        require(!VoiceCommandSettings.validEncoded(many.toString()), "At most " + VoiceCommandSettings.MAX_PHRASES + " phrases");
        // A phrase is matched before the built-in commands, and its target comes from the ID, not a name.
        VoiceCommands.Names names = new VoiceCommands.Names(java.util.Map.of("Settings", "com.android.settings"),
                java.util.Map.of(), java.util.Map.of(), java.util.Map.of());
        VoiceCommands.Match own = VoiceCommands.matchOne("my settings", names, phrases, null);
        require(own != null && own.own() && own.exact() && own.command().id().equals("open_app")
                && "com.android.settings".equals(own.target()), "Own phrase opens the stored app");
        VoiceCommands.Names renamed = new VoiceCommands.Names(java.util.Map.of("System settings", "com.android.settings"),
                java.util.Map.of(), java.util.Map.of(), java.util.Map.of());
        require("System settings".equals(VoiceCommands.targetName(VoiceCommands.byId("open_app"),
                "com.android.settings", renamed)), "A renamed app shows its current name");
        require(VoiceCommands.targetName(VoiceCommands.byId("open_app"), "com.example.gone", renamed) == null,
                "A removed app shows as no longer installed");
        return 8 + bad.length;
    }

    // ---- which buttons offer it -------------------------------------------------------------------------------
    private static int choices() {
        int code = AppPreferences.ShortcutAction.VOICE_COMMANDS.code;
        require(code == 28, "Voice commands keeps code 28");
        for (int mode : new int[]{ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.MULTI})
            for (int source = 0; source <= 6; source++)
                require(ShortcutActionChoices.offered(true, mode, source, code), "With a display, source " + source);
        for (int source = 0; source <= 2; source++)
            require(ShortcutActionChoices.offered(false, ExternalShortcutPolicy.SINGLE, source, code),
                    "Without a display, button " + source);
        for (int source = 3; source <= 6; source++)
            require(!ShortcutActionChoices.offered(false, ExternalShortcutPolicy.SINGLE, source, code),
                    "Edge holds need a display, source " + source);
        require(!ShortcutActionChoices.offered(true, ExternalShortcutPolicy.MULTI, ShortcutActionChoices.DRAW, code),
                "Drawn gestures don't offer Voice commands");
        require(ShortcutActionChoices.section(AppPreferences.ShortcutAction.VOICE_COMMANDS) >= 0
                && ShortcutActionChoices.detail(AppPreferences.ShortcutAction.VOICE_COMMANDS, 0).startsWith("Say a command"),
                "Voice commands has a section and its note");
        for (int mode : new int[]{ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.MULTI})
            for (int source = 0; source <= 6; source++)
                require(ExternalShortcutPolicy.safeAction(mode, source, code) == code, "Saved choice kept, source " + source);
        return 14 + 3 + 4 + 3;
    }

    // ---- both searches ------------------------------------------------------------------------------------------
    private static int searches() {
        String[][] cases = {
                {"voice commands", "Voice commands"},
                {"speech recognition offline", "Speech recognition offline or online"},
                {"download english", "Download English for voice commands"},
                {"own voice phrases", "Your own voice phrases"},
                {"test a voice command", "Test a voice command"},
                {"ask before closing", "Ask before closing an app"},
                {"show what i said", "Show what I said"}};
        for (String[] c : cases) {
            List<SettingsSearch.Entry> found = SettingsSearch.search(c[0]);
            require(found.stream().anyMatch(e -> c[1].equals(e.title())), "Main search: " + c[0]);
            require(AllSettingsCatalog.rows().stream().anyMatch(r -> c[1].equals(r.name()) && r.foundIn(found)),
                    "All settings: " + c[0]);
            require(AllSettingsCatalog.rows().stream().filter(r -> c[1].equals(r.name()))
                    .allMatch(r -> r.description() != null && !r.description().isBlank()), "Description: " + c[1]);
        }
        return cases.length * 3;
    }

    // ---- backup, restore, reset --------------------------------------------------------------------------------
    private static int backup(Context context, SharedPreferences prefs) throws Exception {
        require(SettingsBackup.canRestore(context), "Toolkit's service must be stopped for this check");
        String phrases = VoiceCommandSettings.encode(List.of(new VoiceCommands.Own("my settings", "open_app",
                "com.android.settings"), new VoiceCommands.Own("tea time", "timer", "180")));
        require(prefs.edit().putBoolean(VoiceCommandSettings.KEY_ONLINE, true)
                .putBoolean(VoiceCommandSettings.KEY_ASK_CLOSE, false)
                .putBoolean(VoiceCommandSettings.KEY_SHOW_HEARD, false)
                .putString(VoiceCommandSettings.KEY_PHRASES, phrases).commit(), "Synthetic voice settings saved");
        SettingsBackup.Snapshot snapshot = SettingsBackup.capture(context);
        require(snapshot.summary().contains("Voice commands"), "Restore review names Voice commands");
        byte[] file = SettingsBackup.encode(snapshot);
        JSONObject settings = new JSONObject(new String(file, StandardCharsets.UTF_8)).getJSONObject("settings");
        String store = VoiceCommandSettings.FILE + "/";
        require(Boolean.TRUE.equals(settings.get(store + VoiceCommandSettings.KEY_ONLINE))
                && Boolean.FALSE.equals(settings.get(store + VoiceCommandSettings.KEY_ASK_CLOSE))
                && Boolean.FALSE.equals(settings.get(store + VoiceCommandSettings.KEY_SHOW_HEARD))
                && phrases.equals(settings.get(store + VoiceCommandSettings.KEY_PHRASES)), "All four are backed up");
        // A file with a broken phrase list is refused as a whole.
        JSONObject broken = new JSONObject(new String(file, StandardCharsets.UTF_8));
        broken.getJSONObject("settings").put(store + VoiceCommandSettings.KEY_PHRASES,
                "[{\"phrase\":\"x\",\"command\":\"no_such\",\"target\":\"\"}]");
        boolean refused = false;
        try { SettingsBackup.decode(broken.toString().getBytes(StandardCharsets.UTF_8)); }
        catch (SettingsBackup.Invalid expected) { refused = true; }
        require(refused, "A backup with a broken phrase list is refused");
        // Reset returns the defaults (Offline, ask before closing, show what was heard, no phrases).
        SettingsBackup.resetPortable(context);
        require(!VoiceCommandSettings.online(context) && VoiceCommandSettings.askBeforeClosing(context)
                && VoiceCommandSettings.showHeard(context) && VoiceCommandSettings.ownPhrases(context).isEmpty(),
                "Reset returns Voice commands to its defaults");
        SettingsBackup.restore(context, SettingsBackup.decode(file));
        require(VoiceCommandSettings.online(context) && !VoiceCommandSettings.askBeforeClosing(context)
                && !VoiceCommandSettings.showHeard(context) && VoiceCommandSettings.ownPhrases(context).size() == 2,
                "Restore brings them back");
        // An older backup without the voice keys leaves current choices as they are.
        JSONObject older = new JSONObject(new String(file, StandardCharsets.UTF_8));
        for (String key : new String[]{VoiceCommandSettings.KEY_ONLINE, VoiceCommandSettings.KEY_ASK_CLOSE,
                VoiceCommandSettings.KEY_SHOW_HEARD, VoiceCommandSettings.KEY_PHRASES})
            older.getJSONObject("settings").remove(store + key);
        SettingsBackup.restore(context, SettingsBackup.decode(older.toString().getBytes(StandardCharsets.UTF_8)));
        require(VoiceCommandSettings.online(context) && VoiceCommandSettings.ownPhrases(context).size() == 2,
                "An older backup keeps the current voice choices");
        return 7;
    }

    // ---- cards -----------------------------------------------------------------------------------------------
    private static int cards(Instrumentation test) throws Exception {
        Context context = test.getTargetContext();
        byte[] pod = ModeChipRenderer.renderPodCard("Volume 40%", "", PodUi.CYAN);
        Bitmap card = BitmapFactory.decodeByteArray(pod, 0, pod.length);
        require(card != null && card.getWidth() == 316 && card.getHeight() > 40, "Pod card renders");
        save(context, "pod-card", card);
        card.recycle();
        byte[] warn = ModeChipRenderer.renderPodCard("English isn't downloaded",
                "Download it on the Voice commands page, or choose Online", PodUi.WARNING);
        card = BitmapFactory.decodeByteArray(warn, 0, warn.length);
        require(card != null, "Pod warning card renders");
        save(context, "pod-card-warning", card);
        card.recycle();
        List<String> lines = new ArrayList<>(VoiceCommands.suggestions(
                new VoiceCommands.State(false, false, true, false), 4));
        require(lines.size() == 4, "Four ideas without a display");
        lines.add("An external display adds apps, windows and gestures");
        byte[] help = ModeChipRenderer.renderPodCard("Try saying", String.join("\n", lines), PodUi.CYAN);
        card = BitmapFactory.decodeByteArray(help, 0, help.length);
        require(card != null, "Pod help card renders");
        save(context, "pod-help", card);
        card.recycle();
        byte[] glasses = onMain(test, () -> ModeChipRenderer.render(context, "Open Settings", "", PodUi.CYAN));
        card = BitmapFactory.decodeByteArray(glasses, 0, glasses.length);
        require(card != null, "Glasses card renders");
        save(context, "glasses-card", card);
        card.recycle();
        List<String> ideas = VoiceCommands.suggestions(new VoiceCommands.State(true, false, true, true), 6);
        byte[] guide = onMain(test, () -> ModeChipRenderer.renderGestureGuide(context, "Try saying",
                GestureIconRenderer.Type.VOICE, ideas.toArray(new String[0]), PodUi.CYAN, "Voice commands"));
        card = BitmapFactory.decodeByteArray(guide, 0, guide.length);
        require(card != null, "Glasses help renders");
        save(context, "glasses-help", card);
        card.recycle();
        return 6;
    }

    // ---- the page ------------------------------------------------------------------------------------------------
    private static int page(Instrumentation test, SharedPreferences prefs) throws Exception {
        require(prefs.edit().putString(VoiceCommandSettings.KEY_PHRASES, VoiceCommandSettings.encode(List.of(
                new VoiceCommands.Own("my settings", "open_app", "com.android.settings"),
                new VoiceCommands.Own("gone app", "open_app", "com.example.gone")))).commit(), "Page phrases saved");
        prefs.edit().putBoolean(VoiceCommandSettings.KEY_ASK_CLOSE, true).commit();
        int checks = 0;
        for (String size : SIZES) {
            shell(test, "wm size " + size);
            Activity page = test.startActivitySync(new Intent(test.getTargetContext(), VoiceCommandsActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            try {
                test.waitForIdleSync();
                checks += onMain(test, () -> {
                    View decor = page.getWindow().getDecorView();
                    ViewGroup groups = tagged(decor, "voice-groups");
                    require(groups.getChildCount() == VoiceCommands.GROUPS.size(), "All tab shows every group at " + size);
                    View own = tagged(decor, "voice-own:my settings");
                    require(own != null && anyText(own, "Open Settings"), "Own phrase shows the app's name at " + size);
                    View gone = tagged(decor, "voice-own:gone app");
                    require(gone != null && anyText(gone, "no longer installed"), "Removed app is marked at " + size);
                    require(tagged(decor, "voice-add:open_app") != null && tagged(decor, "voice-add:help") == null,
                            "Add a phrase, but not for help and cancel");
                    require(((CheckBox) tagged(decor, "voice-ask-close")).isChecked(), "Ask before closing is on");
                    for (VoiceCommands.Command command : VoiceCommands.listed(null, ""))
                        require(tagged(decor, "voice-command:" + command.id()) != null, "Row for " + command.id());
                    return 6;
                });
                picture(test, page, "page-" + size + "-all");
                // Pod screen tab: only commands that work on the Pod itself.
                onMain(test, () -> { select(page, 2); return null; });
                test.waitForIdleSync();
                checks += onMain(test, () -> {
                    View decor = page.getWindow().getDecorView();
                    require(tagged(decor, "voice-command:open_app") == null && tagged(decor, "voice-command:widgets") != null
                            && tagged(decor, "voice-command:brightness_set") != null, "Pod screen tab at " + size);
                    for (VoiceCommands.Command command : VoiceCommands.listed(true, ""))
                        require(command.podScreen(), command.id() + " belongs on the Pod screen tab");
                    require(VoiceCommandsActivity.TAB_NOTES[2].equals(text(tagged(decor, "voice-tab-note"))), "Pod tab note");
                    return 3;
                });
                picture(test, page, "page-" + size + "-pod");
                onMain(test, () -> { select(page, 1); return null; });
                test.waitForIdleSync();
                checks += onMain(test, () -> {
                    View decor = page.getWindow().getDecorView();
                    require(tagged(decor, "voice-command:open_app") != null && tagged(decor, "voice-command:widgets") == null,
                            "External display tab at " + size);
                    // Search narrows the list (volume works anywhere, so it's on the Pod screen tab, not this one).
                    ((EditText) tagged(decor, "voice-search")).setText("window");
                    require(tagged(decor, "voice-command:window_controls") != null
                            && tagged(decor, "voice-command:open_app") == null, "Search finds the window commands");
                    ((EditText) tagged(decor, "voice-search")).setText("volume");
                    require(tagged(decor, "voice-command:volume_set") == null && anyText(decor, "No commands match"),
                            "Volume isn't an External display command");
                    ((EditText) tagged(decor, "voice-search")).setText("zzzz nothing");
                    require(anyText(decor, "No commands match"), "Empty search says so");
                    ((EditText) tagged(decor, "voice-search")).setText("");
                    return 3;
                });
            } finally {
                onMain(test, () -> { page.finish(); return null; });
                test.waitForIdleSync();
            }
        }
        // The typed test never runs anything and answers what would happen.
        shell(test, "wm size 1920x1080");
        Activity page = test.startActivitySync(new Intent(test.getTargetContext(), VoiceCommandsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            test.waitForIdleSync();
            checks += onMain(test, () -> {
                Method result = VoiceCommandsActivity.class.getDeclaredMethod("testResult", String.class);
                result.setAccessible(true);
                String[] own = (String[]) result.invoke(page, "my settings");
                String[] help = (String[]) result.invoke(page, "what can I say");
                String[] nothing = (String[]) result.invoke(page, "purple elephant dancing");
                String[] close = (String[]) result.invoke(page, "close settings");
                require(own[0].endsWith("(your phrase)") || own[0].contains("Needs an external display"), "Own phrase in the test: " + own[0]);
                require("ok".equals(help[1]) && help[0].startsWith("Would run"), "Help always works: " + help[0]);
                require("no".equals(nothing[1]) && nothing[0].startsWith("Not a command"), "Unknown words: " + nothing[0]);
                require(close[0].startsWith("Would ask first") || close[0].contains("external display"),
                        "Closing asks first: " + close[0]);
                return 4;
            });
            onMain(test, () -> { page.findViewById(android.R.id.content).findViewWithTag("voice-test").performClick(); return null; });
            test.waitForIdleSync();
            SystemClock.sleep(400);
        } finally {
            onMain(test, () -> { page.finish(); return null; });
            test.waitForIdleSync();
        }
        return checks;
    }

    /** Taps the tab itself, as a user would. */
    private static void select(Activity page, int tab) throws Exception {
        View view = tagged(page.getWindow().getDecorView(), new String[]{"voice-tab-all", "voice-tab-display", "voice-tab-pod"}[tab]);
        require(view != null && view.performClick(), "Tab " + tab + " taps");
        Field field = VoiceCommandsActivity.class.getDeclaredField("tab");
        field.setAccessible(true);
        require(field.getInt(page) == tab, "Tab " + tab + " selected");
    }

    @SuppressWarnings("unchecked")
    private static <T extends View> T tagged(View root, String tag) {
        return (T) root.findViewWithTag(tag);
    }

    private static String text(View view) {
        return view instanceof TextView t ? t.getText().toString().replace(' ', ' ') : "";
    }

    private static boolean anyText(View view, String needle) {
        if (view instanceof TextView t && text(t).contains(needle)) return true;
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) if (anyText(group.getChildAt(i), needle)) return true;
        return false;
    }

    private static void shell(Instrumentation test, String command) throws Exception {
        try (android.os.ParcelFileDescriptor out = test.getUiAutomation().executeShellCommand(command);
             java.io.InputStream in = new android.os.ParcelFileDescriptor.AutoCloseInputStream(out)) {
            while (in.read() != -1) { /* wait for the command to finish */ }
        }
        SystemClock.sleep(1500);
    }

    private static void picture(Instrumentation test, Activity activity, String name) throws Exception {
        View decor = activity.getWindow().getDecorView();
        java.util.concurrent.CountDownLatch drawn = new java.util.concurrent.CountDownLatch(1);
        onMain(test, () -> { decor.getViewTreeObserver().registerFrameCommitCallback(drawn::countDown); decor.invalidate(); return null; });
        require(drawn.await(4, java.util.concurrent.TimeUnit.SECONDS), "Preview frame was not drawn");
        Bitmap image = Bitmap.createBitmap(decor.getWidth(), decor.getHeight(), Bitmap.Config.ARGB_8888);
        java.util.concurrent.CompletableFuture<Integer> copied = new java.util.concurrent.CompletableFuture<>();
        android.view.PixelCopy.request(activity.getWindow(), image, copied::complete,
                new android.os.Handler(android.os.Looper.getMainLooper()));
        require(copied.get(4, java.util.concurrent.TimeUnit.SECONDS) == android.view.PixelCopy.SUCCESS, "Preview window copy failed");
        save(test.getTargetContext(), name, image);
        image.recycle();
    }

    private static void save(Context context, String name, Bitmap image) throws Exception {
        File folder = new File(context.getExternalFilesDir(null), "audit/voice1087");
        require(folder.isDirectory() || folder.mkdirs(), "Preview directory");
        try (FileOutputStream out = new FileOutputStream(new File(folder, name + ".png"))) {
            require(image.compress(Bitmap.CompressFormat.PNG, 100, out), "Preview saved");
        }
    }
}
