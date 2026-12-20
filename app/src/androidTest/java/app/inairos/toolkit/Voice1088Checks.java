package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/**
 * Voice command sounds (setting, search, backup, restore, reset), the voice test (opens on the microphone, one-tap
 * allow when it isn't allowed, typing still works, stops when closed), the gear on rows set to Voice commands, and
 * the Utilities tools as commands. Run with the microphone not yet allowed; the check allows it partway through.
 */
final class Voice1088Checks {
    private Voice1088Checks() { }

    private static void require(boolean ok, String why) { if (!ok) throw new AssertionError(why); }

    private static <T> T onMain(Instrumentation test, Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        test.runOnMainSync(task);
        return task.get();
    }

    /** What 1087 lacks: the sounds setting. Reflection only, so it runs on 1087 too. */
    static String runPreviousOnly(Instrumentation test) throws Exception {
        boolean sounds = false;
        for (Field field : VoiceCommandSettings.class.getDeclaredFields())
            sounds |= field.getName().equals("KEY_SOUNDS");
        require(sounds, "No voice command sounds setting");
        return "Voice command sounds present";
    }

    static String run(Instrumentation test) throws Exception {
        Context context = test.getTargetContext();
        SharedPreferences prefs = context.getSharedPreferences(VoiceCommandSettings.FILE, Context.MODE_PRIVATE);
        int checks = 0;
        try {
            checks += tools();
            checks += searches();
            checks += backup(context, prefs);
            checks += testDialog(test);
            checks += gear(test);
        } finally {
            prefs.edit().remove(VoiceCommandSettings.KEY_SOUNDS).commit();
        }
        return checks + " checks: Utilities tools as commands, sounds in both searches and backup/restore/reset, "
                + "the voice test (microphone first, one-tap allow, typing, stops when closed), the gear on Voice commands rows";
    }

    // ---- the Utilities tools ----------------------------------------------------------------------------------
    private static int tools() {
        VoiceCommands.State pod = new VoiceCommands.State(false, false, true, false);
        VoiceCommands.Names names = new VoiceCommands.Names(Map.of(), Map.of(), Map.of(), Map.of());
        String[][] cases = {
                {"open the bubble level", "tool_level"}, {"compass", "tool_compass"},
                {"open the sound meter", "tool_sound"}, {"open the magnetometer", "tool_magnet"},
                {"battery level", "battery"}};
        for (String[] c : cases) {
            VoiceCommands.Match match = VoiceCommands.matchOne(c[0], names, List.of(), pod);
            require(match != null && match.command().id().equals(c[1]) && match.exact(), c[0] + " -> " + c[1]);
        }
        List<String> listed = new ArrayList<>();
        for (VoiceCommands.Command command : VoiceCommands.listed(true, "")) listed.add(command.id());
        for (String id : new String[]{"tool_level", "tool_compass", "tool_sound", "tool_magnet"}) {
            require(listed.contains(id), id + " is on the Pod screen tab");
            require(VoiceCommands.unavailable(VoiceCommands.byId(id), pod) == null, id + " works without a display");
        }
        return cases.length + 8;
    }

    // ---- both searches ------------------------------------------------------------------------------------------
    private static int searches() {
        String[][] cases = {
                {"voice command sounds", "Voice command sounds"},
                {"beep listening", "Voice command sounds"},
                {"speak a test command", "Test a voice command"}};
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
        prefs.edit().remove(VoiceCommandSettings.KEY_SOUNDS).commit();
        require(VoiceCommandSettings.sounds(context), "Sounds are on by default");
        require(prefs.edit().putBoolean(VoiceCommandSettings.KEY_SOUNDS, false).commit(), "Synthetic setting saved");
        byte[] file = SettingsBackup.encode(SettingsBackup.capture(context));
        String key = VoiceCommandSettings.FILE + "/" + VoiceCommandSettings.KEY_SOUNDS;
        JSONObject settings = new JSONObject(new String(file, StandardCharsets.UTF_8)).getJSONObject("settings");
        require(Boolean.FALSE.equals(settings.get(key)), "Sounds are backed up");
        SettingsBackup.resetPortable(context);
        require(VoiceCommandSettings.sounds(context), "Reset turns sounds back on");
        SettingsBackup.restore(context, SettingsBackup.decode(file));
        require(!VoiceCommandSettings.sounds(context), "Restore brings the choice back");
        JSONObject older = new JSONObject(new String(file, StandardCharsets.UTF_8));
        older.getJSONObject("settings").remove(key);
        SettingsBackup.restore(context, SettingsBackup.decode(older.toString().getBytes(StandardCharsets.UTF_8)));
        require(!VoiceCommandSettings.sounds(context), "An older backup keeps the current choice");
        // The page's checkbox shows the same setting.
        return 6;
    }

    // ---- the voice test ----------------------------------------------------------------------------------------
    private static int testDialog(Instrumentation test) throws Exception {
        Context context = test.getTargetContext();
        require(context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED,
                "Run this check with the microphone not allowed");
        int checks = 1;
        shell(test, "wm size 1920x1080");
        Activity page = test.startActivitySync(new Intent(context, VoiceCommandsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            test.waitForIdleSync();
            checks += onMain(test, () -> {
                View decor = page.getWindow().getDecorView();
                CheckBox sounds = (CheckBox) decor.findViewWithTag("voice-sounds");
                require(sounds != null && !sounds.isChecked(), "Sounds checkbox shows the saved choice");
                require(decor.findViewWithTag("voice-test").performClick(), "Test a command taps");
                return 1;
            });
            test.waitForIdleSync();
            SystemClock.sleep(500);
            checks += onMain(test, () -> {
                View box = dialogRoot(page);
                View mic = box.findViewWithTag("voice-test-mic");
                Button allow = (Button) box.findViewWithTag("voice-test-allow");
                TextView status = (TextView) box.findViewWithTag("voice-test-status");
                require(mic != null && mic.isShown(), "The microphone shows first");
                android.view.WindowInsets insets = box.getRootWindowInsets();
                require(insets != null && !insets.isVisible(android.view.WindowInsets.Type.ime()),
                        "The keyboard doesn't open by itself (the microphone comes first)");
                require(allow.isShown() && allow.getText().toString().equals("Allow microphone"),
                        "One-tap allow without Shizuku or Root: " + allow.getText());
                require(text(status).contains("need the microphone"), "Says why: " + text(status));
                require(field(page, "tester") == null, "Nothing listens without the microphone");
                return 5;
            });
            picture(test, dialog(page).getWindow(), "test-allow");
            // Typing still works, and nothing runs.
            checks += onMain(test, () -> {
                View box = dialogRoot(page);
                EditText words = box.findViewWithTag("voice-test-words");
                words.setText("what can I say");
                String answer = text(box.findViewWithTag("voice-test-answer"));
                require(answer.startsWith("Would run"), "Typed test answers: " + answer);
                words.setText("");
                require(text(box.findViewWithTag("voice-test-answer")).startsWith("Nothing runs"),
                        "Erasing the words clears the answer");
                words.setText("open the compass");
                String tool = text(box.findViewWithTag("voice-test-answer"));
                boolean utilities = false;
                for (int id : AppPreferences.getEnabledWidgetPageIds(page))
                    utilities |= id == AppPreferences.WidgetPage.SENSORS.id;
                require(utilities ? tool.startsWith("Would run") : tool.contains("Utilities is hidden"),
                        "A tool command answers as a press would: " + tool);
                words.setText("what can I say");
                return 3;
            });
            // Allowed now (as the helper or Android's prompt would): a tap on the microphone starts the test.
            shell(test, "pm grant " + context.getPackageName() + " android.permission.RECORD_AUDIO");
            require(context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
                    "Microphone allowed for the rest of the check");
            checks += onMain(test, () -> {
                View box = dialogRoot(page);
                require(box.findViewWithTag("voice-test-mic").performClick(), "Microphone taps");
                require(!box.findViewWithTag("voice-test-allow").isShown(), "Allow hides once allowed");
                String status = text(box.findViewWithTag("voice-test-status"));
                require(status.startsWith("Starting the microphone") || status.startsWith("Listening")
                        || status.contains("offline") || status.contains("speech recognition")
                        || status.contains("Speech recognition"), "Test starts or says why it can't: " + status);
                return 3;
            });
            SystemClock.sleep(1500);
            boolean heardSomething = onMain(test, () -> dialogRoot(page).findViewWithTag("voice-test-heard").isShown());
            if (!heardSomething) picture(test, dialog(page).getWindow(), "test-started");  // Never a picture of speech
            // One microphone: a press that starts listening stops the test, and a test waits for a listening press.
            checks += onMain(test, () -> {
                View box = dialogRoot(page);
                if (field(page, "tester") != null) {
                    VoiceCommandsActivity.stopTests();
                    require(field(page, "tester") == null
                            && text(box.findViewWithTag("voice-test-status")).startsWith("Stopped: a voice command"),
                            "A press stops the test");
                }
                VoiceCommandSession.listening = true;
                try {
                    require(box.findViewWithTag("voice-test-mic").performClick(), "Microphone taps again");
                    require(field(page, "tester") == null
                            && text(box.findViewWithTag("voice-test-status")).startsWith("A voice command is listening"),
                            "The test waits for a listening press");
                } finally {
                    VoiceCommandSession.listening = false;
                }
                return 2;
            });
            // Closing stops listening.
            checks += onMain(test, () -> {
                dialog(page).dismiss();
                return 0;
            });
            test.waitForIdleSync();
            checks += onMain(test, () -> {
                require(field(page, "tester") == null && field(page, "testDialog") == null, "Closing stops the test");
                return 1;
            });
            // Leaving the page while listening also stops it.
            onMain(test, () -> { page.findViewById(android.R.id.content).findViewWithTag("voice-test").performClick(); return null; });
            test.waitForIdleSync();
            SystemClock.sleep(500);
        } finally {
            onMain(test, () -> { page.finish(); return null; });
            test.waitForIdleSync();
        }
        // The page pauses a moment after finish() on a busy emulator: wait for it (at most 5 s) before checking.
        for (long until = SystemClock.uptimeMillis() + 5_000L; SystemClock.uptimeMillis() < until; SystemClock.sleep(100)) {
            if (onMain(test, () -> page.isDestroyed() || field(page, "tester") == null)) break;
        }
        checks += onMain(test, () -> {
            require(field(page, "tester") == null, "Leaving the page stops the test");
            return 1;
        });
        return checks;
    }

    // ---- the gear on Voice commands rows -----------------------------------------------------------------------
    private static int gear(Instrumentation test) throws Exception {
        Context context = test.getTargetContext();
        AppPreferences.HomeAction standalone = AppPreferences.getStandaloneHomeAction(context);
        int single = AppPreferences.getExternalActionCode(context, ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.LONG_HOME);
        int multi = AppPreferences.getExternalActionCode(context, ExternalShortcutPolicy.MULTI, ExternalShortcutPolicy.LONG_HOME);
        int voice = AppPreferences.ShortcutAction.VOICE_COMMANDS.code;
        int checks = 0;
        try {
            AppPreferences.setStandaloneHomeAction(context, AppPreferences.HomeAction.VOICE_COMMANDS);
            AppPreferences.setExternalActionCode(context, ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.LONG_HOME, voice);
            AppPreferences.setExternalActionCode(context, ExternalShortcutPolicy.MULTI, ExternalShortcutPolicy.LONG_HOME, voice);
            Instrumentation.ActivityMonitor monitor = test.addMonitor(VoiceCommandsActivity.class.getName(), null, false);
            Activity remap = test.startActivitySync(new Intent(context, ButtonRemappingActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            Activity opened = null;
            try {
                test.waitForIdleSync();
                // The gear sits inside the row, right after "Voice commands" (an ImageSpan on that line).
                checks += onMain(test, () -> {
                    View decor = remap.getWindow().getDecorView();
                    require(decor.findViewWithTag("remapping-voice-commands") != null, "Header link stays");
                    List<View> rows = new ArrayList<>();
                    collect(decor, "remapping-voice-row", rows);
                    require(!rows.isEmpty(), "A Voice commands row has a gear");
                    for (View view : rows) {
                        require(view instanceof Button row && text(row).contains("Voice commands"),
                                "The gear is inside a Voice commands row");
                        CharSequence shown = ((Button) view).getText();
                        require(shown instanceof android.text.Spanned spanned
                                && spanned.getSpans(0, spanned.length(), android.text.style.ImageSpan.class).length > 0,
                                "The gear is drawn in the row's text");
                    }
                    return 3;
                });
                picture(test, remap.getWindow(), "remapping-gear");
                onMain(test, () -> {
                    View row = remap.getWindow().getDecorView().findViewWithTag("remapping-voice-row");
                    require(row.performAccessibilityAction(R.id.remapping_voice_gear_action, null), "Gear taps");
                    return null;
                });
                opened = test.waitForMonitorWithTimeout(monitor, 5000);
                require(opened != null, "The gear opens the Voice commands page");
                checks++;
            } finally {
                test.removeMonitor(monitor);
                Activity done = opened;
                onMain(test, () -> { if (done != null) done.finish(); remap.finish(); return null; });
                test.waitForIdleSync();
            }
        } finally {
            AppPreferences.setStandaloneHomeAction(context, standalone);
            AppPreferences.setExternalActionCode(context, ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.LONG_HOME, single);
            AppPreferences.setExternalActionCode(context, ExternalShortcutPolicy.MULTI, ExternalShortcutPolicy.LONG_HOME, multi);
        }
        return checks;
    }

    // ---- helpers -----------------------------------------------------------------------------------------------
    private static AlertDialog dialog(Activity page) throws Exception {
        AlertDialog dialog = (AlertDialog) field(page, "testDialog");
        require(dialog != null && dialog.isShowing(), "Test a command is open");
        return dialog;
    }

    private static View dialogRoot(Activity page) throws Exception {
        return dialog(page).getWindow().getDecorView();
    }

    private static Object field(Activity page, String name) throws Exception {
        Field field = VoiceCommandsActivity.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(page);
    }

    private static void collect(View view, String tag, List<View> into) {
        if (tag.equals(view.getTag())) into.add(view);
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), tag, into);
    }

    private static String text(View view) {
        return view instanceof TextView t ? t.getText().toString().replace('\u00a0', ' ') : "";
    }

    private static void shell(Instrumentation test, String command) throws Exception {
        try (android.os.ParcelFileDescriptor out = test.getUiAutomation().executeShellCommand(command);
             java.io.InputStream in = new android.os.ParcelFileDescriptor.AutoCloseInputStream(out)) {
            while (in.read() != -1) { /* wait for the command to finish */ }
        }
        SystemClock.sleep(1500);
    }

    private static void picture(Instrumentation test, Window window, String name) throws Exception {
        View decor = window.getDecorView();
        java.util.concurrent.CountDownLatch drawn = new java.util.concurrent.CountDownLatch(1);
        onMain(test, () -> { decor.getViewTreeObserver().registerFrameCommitCallback(drawn::countDown); decor.invalidate(); return null; });
        require(drawn.await(4, java.util.concurrent.TimeUnit.SECONDS), "Preview frame was not drawn");
        Bitmap image = Bitmap.createBitmap(decor.getWidth(), decor.getHeight(), Bitmap.Config.ARGB_8888);
        java.util.concurrent.CompletableFuture<Integer> copied = new java.util.concurrent.CompletableFuture<>();
        android.view.PixelCopy.request(window, image, copied::complete,
                new android.os.Handler(android.os.Looper.getMainLooper()));
        require(copied.get(4, java.util.concurrent.TimeUnit.SECONDS) == android.view.PixelCopy.SUCCESS, "Preview window copy failed");
        File folder = new File(test.getTargetContext().getExternalFilesDir(null), "audit/voice1088");
        require(folder.isDirectory() || folder.mkdirs(), "Preview directory");
        try (FileOutputStream out = new FileOutputStream(new File(folder, name + ".png"))) {
            require(image.compress(Bitmap.CompressFormat.PNG, 100, out), "Preview saved");
        }
        image.recycle();
    }
}
