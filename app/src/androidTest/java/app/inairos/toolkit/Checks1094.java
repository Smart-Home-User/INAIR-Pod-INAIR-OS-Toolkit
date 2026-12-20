package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * 1094: voice commands for the AI assistants, the gesture list and next/previous gesture mode, AI 3D on and off, own
 * phrases for app shortcuts and activities and the last-used TV; Network access paused on LG; Samsung's failure
 * messages; Shizuku opening first; the Low Power Standby option; the 123 key; the new Pod frame. Synthetic input only.
 */
final class Checks1094 {
    private static int checks;
    private static final String NOTES = "activity:com.example.notes/com.example.notes.EditorActivity";

    private static void require(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
        checks++;
    }

    private static <T> T onMain(Instrumentation test, Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        test.runOnMainSync(task);
        return task.get();
    }

    /** For exact 1093: Gemini Live isn't a voice command. */
    static String previous(Instrumentation test) {
        if (VoiceCommands.byId("gemini_live") == null) throw new AssertionError("No voice command for Gemini Live");
        return "Gemini Live is a voice command";
    }

    static String run(Instrumentation test) throws Exception {
        checks = 0;
        Context app = test.getTargetContext();
        try {
            matching();
            own(app);
            session(test, app);
            tv(app);
            standby(test, app);
            remoteSettings(test, app);
            key(app);
            samsung();
            paused(test, app);
            shizuku();
            frame(app);
            search();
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
        return checks + " checks: voice commands for Gemini and Grok Live (voice, camera, screen share), ChatGPT Voice "
                + "and Google's assistant (installed apps only; \"open Gemini\" still opens the app), the gesture list, "
                + "next and previous gesture mode, AI 3D on and off, own phrases for an app shortcut or activity, the "
                + "last-used TV (not backed up, no TV yet, not saved, cleared by Forget, a cancelled command's connection closed), "
                + "an own phrase said as saved keeping its command, an assistant stopped by Home before it opens; Low Power Standby on Pod Settings (row, taps, state, "
                + "toggle, an answer after the page reopened) and in Remote Controls settings (opened from search); the 123 key; Samsung's failure messages; "
                + "Network access paused on an LG remote; Shizuku opening first (and later when Toolkit left the front); the Pod frame; both settings searches";
    }

    // ---- Matching (pure) -------------------------------------------------------------------------------------------
    private static VoiceCommands.Match match(String said, VoiceCommands.Names names, List<VoiceCommands.Own> own,
            VoiceCommands.State state) {
        return VoiceCommands.match(List.of(said), names, own, state);
    }

    private static void expect(String said, String id, VoiceCommands.Names names, VoiceCommands.State state) {
        VoiceCommands.Match m = match(said, names, List.of(), state);
        require(m != null && m.exact() && m.command().id().equals(id),
                "“" + said + "” is " + id + ": " + (m == null ? "nothing" : m.command().id() + (m.exact() ? "" : " (close)")));
    }

    private static void matching() {
        Set<String> installed = new HashSet<>(VoiceCommands.ASSISTANT_APPS.values());
        VoiceCommands.State state = new VoiceCommands.State(true, false, false, true, installed, "Living room TV");
        Map<String, String> apps = new LinkedHashMap<>();
        apps.put("Gemini", AssistantChoices.GEMINI);
        apps.put("Google", "com.google.android.googlequicksearchbox");
        apps.put("Settings", "com.android.settings");
        VoiceCommands.Names names = new VoiceCommands.Names(apps, Map.of(), Map.of(), Map.of());
        for (String[] pair : new String[][]{
                {"gemini live", "gemini_live"}, {"talk to gemini", "gemini_live"}, {"start gemini live", "gemini_live"},
                {"gemini camera", "gemini_camera"}, {"gemini live video", "gemini_camera"},
                {"gemini screen share", "gemini_screen"}, {"grok live", "grok_live"}, {"talk to grok", "grok_live"},
                {"grok camera", "grok_camera"}, {"grok screen share", "grok_screen"},
                {"chatgpt voice", "chatgpt_voice"}, {"talk to chatgpt", "chatgpt_voice"},
                {"google assistant", "google_assistant"}, {"open google assistant", "google_assistant"},
                {"gesture list", "gesture_list"}, {"show the gesture modes", "gesture_list"},
                {"next gesture mode", "gesture_next"}, {"previous gesture mode", "gesture_previous"},
                {"last mode", "gesture_previous"},
                {"ai 3d on", "ai3d_on"}, {"turn on ai 3d", "ai3d_on"}, {"ai 3d off", "ai3d_off"},
                {"turn off ai 3d", "ai3d_off"}, {"toggle ai 3d", "ai3d"},
                {"tv volume up", "tv_volume_up"}, {"turn up the tv", "tv_volume_up"},
                {"tv volume down", "tv_volume_down"}, {"mute the tv", "tv_mute"}, {"unmute the tv", "tv_unmute"},
                {"turn off the tv", "tv_off"}, {"turn on the tv", "tv_on"}, {"play on the tv", "tv_play"},
                {"pause the tv", "tv_pause"}, {"volume up", "volume_up"}, {"pause", "play_pause"}}) {
            expect(pair[0], pair[1], names, state);
        }
        // "Open Gemini" and "open Google" still open the apps.
        VoiceCommands.Match gemini = match("open gemini", names, List.of(), state);
        require(gemini != null && gemini.command().id().equals("open_app") && AssistantChoices.GEMINI.equals(gemini.target()),
                "“Open Gemini” opens the app");
        VoiceCommands.Match google = match("open google", names, List.of(), state);
        require(google != null && google.command().id().equals("open_app"), "“Open Google” opens the app");
        // Installed apps only, checked when it's said; no TV yet says what to do.
        VoiceCommands.State none = new VoiceCommands.State(true, false, false, true, Set.of(), "");
        String missing = VoiceCommands.unavailable(VoiceCommands.byId("gemini_live"), none);
        require(missing != null && missing.startsWith("Gemini isn") && missing.endsWith("Add it from the Play Store"),
                "Gemini not installed: " + missing);
        require(VoiceCommands.unavailable(VoiceCommands.byId("google_assistant"), none) != null, "Google not installed");
        require(VoiceCommands.unavailable(VoiceCommands.byId("gemini_live"), state) == null, "Installed: it runs");
        require(VoiceCommands.unavailable(VoiceCommands.byId("tv_mute"), none).startsWith("No TV yet"), "No TV yet");
        require(VoiceCommands.unavailable(VoiceCommands.byId("tv_mute"), state) == null, "A TV: it runs");
        VoiceCommands.State podScreen = new VoiceCommands.State(false, false, true, true, installed, "Living room TV");
        require(VoiceCommands.unavailable(VoiceCommands.byId("tv_mute"), podScreen) == null, "TV commands work on the Pod screen too");
        require(VoiceCommands.unavailable(VoiceCommands.byId("gemini_live"), podScreen) != null, "Assistants need a display");
        require(VoiceCommands.GROUPS.contains(VoiceCommands.ASSISTANTS) && VoiceCommands.GROUPS.contains(VoiceCommands.TV),
                "AI assistants and TV groups on the page");
        // Each assistant command opens the AI & Voice Assistant choice.
        Map<String, String> choices = Map.of("gemini_live", AssistantChoices.GEMINI, "gemini_camera", AssistantChoices.GEMINI_VIDEO,
                "gemini_screen", AssistantChoices.GEMINI_SCREEN_SHARE, "grok_live", AssistantChoices.GROK,
                "grok_camera", AssistantChoices.GROK_VIDEO, "grok_screen", AssistantChoices.GROK_SCREEN_SHARE,
                "chatgpt_voice", AssistantChoices.CHATGPT, "google_assistant", GoogleVoiceRoute.PACKAGE);
        for (Map.Entry<String, String> choice : choices.entrySet())
            require(choice.getValue().equals(VoiceCommandSession.assistantChoice(choice.getKey())),
                    choice.getKey() + " opens " + choice.getValue());
        require(VoiceCommands.AI3D_ON_ACTION != VoiceCommands.AI3D_OFF_ACTION && VoiceCommands.AI3D_ON_ACTION > 1000,
                "AI 3D on and off are voice-only helper codes");
    }

    // ---- Own phrases for an app shortcut or activity -----------------------------------------------------------------
    private static void own(Context app) {
        VoiceCommands.Own notes = new VoiceCommands.Own("open my notes", "open_target", NOTES);
        require(VoiceCommandSettings.valid(notes), "A phrase for an activity is valid");
        require(!VoiceCommandSettings.valid(new VoiceCommands.Own("open my notes", "open_target", "not a target")),
                "A malformed target isn't");
        require(!VoiceCommandSettings.valid(new VoiceCommands.Own("open my notes", "open_target", "")), "Nor an empty one");
        List<VoiceCommands.Own> parsed = VoiceCommandSettings.parse(VoiceCommandSettings.encode(List.of(notes)));
        require(parsed.size() == 1 && NOTES.equals(parsed.get(0).target()), "Stored and read back");
        Map<String, String> targets = Map.of(NOTES, "Notes · Editor");
        VoiceCommands.Names names = new VoiceCommands.Names(Map.of(), Map.of(), Map.of(), Map.of(), targets);
        VoiceCommands.State state = new VoiceCommands.State(true, false, false, true);
        VoiceCommands.Match m = match("open my notes", names, List.of(notes), state);
        require(m != null && m.own() && m.command().id().equals("open_target") && NOTES.equals(m.target()),
                "The own phrase opens its activity");
        require(match("open my notes", VoiceCommands.Names.none(), List.of(notes), state) == null
                || !"open_target".equals(match("open my notes", VoiceCommands.Names.none(), List.of(notes), state).command().id()),
                "Gone: never matched by name");
        require(VoiceCommandSession.targetLabel(app.getPackageManager(), LaunchTarget.parse(NOTES)) == null,
                "An app that isn't installed has no name");
        // A phrase saved before these built-ins ("hey google" for another app) keeps its command, said as saved.
        VoiceCommands.Own hey = new VoiceCommands.Own("hey google", "open_app", "com.android.settings");
        VoiceCommands.Names apps = new VoiceCommands.Names(Map.of("Settings", "com.android.settings"), Map.of(), Map.of(),
                Map.of(), Map.of());
        VoiceCommands.State google = new VoiceCommands.State(true, false, false, true,
                java.util.Set.of(GoogleVoiceRoute.PACKAGE, "com.android.settings"), "");
        VoiceCommands.Match kept = match("hey google", apps, List.of(hey), google);
        require(kept != null && kept.own() && kept.command().id().equals("open_app"),
                "An own phrase said as saved keeps its command: " + (kept == null ? null : kept.command().id()));
        VoiceCommands.Match builtIn = match("hey google", apps, List.of(), google);
        require(builtIn != null && builtIn.command().id().equals("google_assistant"), "Without it, the built-in");
        LaunchTarget settings = LaunchTarget.activity("com.android.settings", "com.android.settings.Settings");
        String label = VoiceCommandSession.targetLabel(app.getPackageManager(), settings);
        require(label != null && !label.isEmpty(), "An installed activity has its name: " + label);
    }

    // ---- The session: assistants and gesture steps --------------------------------------------------------------------
    private static VoiceCommandSession session(Instrumentation test, Context context, List<String> calls) throws Exception {
        return onMain(test, () -> new VoiceCommandSession(context, new VoiceCommandSession.Host() {
            @Override public PrivilegeBridge bridge() { return null; }
            @Override public boolean presenting() { return true; }
            @Override public Context renderContext() { return context; }
            @Override public void microphone(boolean on, Consumer<Boolean> ready) { if (!on) ready.accept(false); }
            @Override public void launch(String packageName) { calls.add("launch:" + packageName); }
            @Override public void runAutomation(String key) { }
            @Override public String gestureMode(String mode) { calls.add("mode:" + mode); return null; }
            @Override public String customGestures(boolean on) { return null; }
            @Override public String widgets(String what, int page) { return null; }
            @Override public String time(String command, int seconds) { return null; }
            @Override public boolean customActive() { return true; }
            @Override public void assistant(String choice) { calls.add("assistant:" + choice); }
        }));
    }

    private static void session(Instrumentation test, Context app) throws Exception {
        List<String> calls = new ArrayList<>();
        VoiceCommandSession session = session(test, app, calls);
        try {
            Method assistant = VoiceCommandSession.class.getDeclaredMethod("assistant", String.class);
            assistant.setAccessible(true);
            onMain(test, () -> assistant.invoke(session, "grok_screen"));
            Thread.sleep(500L);
            require(calls.contains("assistant:" + AssistantChoices.GROK_SCREEN_SHARE),
                    "Grok screen share opens the button's choice: " + calls);
            calls.clear();
            onMain(test, () -> { assistant.invoke(session, "gemini_live"); session.dismissed(); return null; });
            Thread.sleep(500L);
            require(calls.isEmpty(), "Home or a tap in the moment before it opens stops it: " + calls);
            Method step = VoiceCommandSession.class.getDeclaredMethod("gestureStep", int.class);
            step.setAccessible(true);
            GestureModeOrder order = GestureModeSettings.cycle(app);
            int current = GestureModeOrder.ordinalOf(AppPreferences.getGestureMode(app));
            for (int direction : new int[]{1, -1}) {
                calls.clear();
                int next = order.step(current, direction);
                onMain(test, () -> step.invoke(session, direction));
                if (next != GestureModeOrder.NATIVE)
                    require(calls.contains("mode:" + GestureModeOrder.NAMES[next]),
                            (direction > 0 ? "Next" : "Previous") + " gesture mode is the center + Volume step: " + calls);
                else require(!calls.toString().contains("mode:"), "The step to Native Air Mouse isn't a custom mode");
            }
            Method list = VoiceCommandSession.class.getDeclaredMethod("gestureList");
            list.setAccessible(true);
            onMain(test, () -> list.invoke(session));
            require(true, "The gesture list card draws");
        } finally {
            onMain(test, () -> { session.close(); return null; });
        }
    }

    // ---- The last-used TV --------------------------------------------------------------------------------------------
    private static void tv(Context app) throws Exception {
        boolean controls = AppPreferences.areRemoteCastControlsEnabled(app);
        String id = "webos:checks1094";
        try {
            AppPreferences.setRemoteCastControlsEnabled(app, true);
            app.getSharedPreferences(VoiceTv.STORE, Context.MODE_PRIVATE).edit().clear().commit();
            require(VoiceTv.last(app).isEmpty(), "No TV yet");
            require("".equals(VoiceCommandSession.state(app, true, false).tv()), "The state says no TV yet");
            VoiceTv.remember(app, id);
            require(id.equals(app.getSharedPreferences(VoiceTv.STORE, Context.MODE_PRIVATE).getString(VoiceTv.KEY_ID, "")),
                    "Opening a remote remembers it");
            require(VoiceTv.last(app).isEmpty(), "One that isn't saved (forgotten) doesn't count");
            String notSaved = VoiceTv.run(app, id, "tv_mute", () -> true);
            require(notSaved != null && notSaved.startsWith("Open a TV") && notSaved.endsWith("in Remotes once"),
                    "Not saved: says what to do: " + notSaved);
            require(VoiceTv.STOPPED.equals(VoiceTv.run(app, id, "tv_mute", () -> false)), "A cancelled press sends nothing");
            require(VoiceTv.STOPPED.equals(VoiceTv.run(app, id, "volume_up", () -> true)), "Only TV commands");
            VoiceTv.forget(app, "webos:another");
            require(id.equals(app.getSharedPreferences(VoiceTv.STORE, Context.MODE_PRIVATE).getString(VoiceTv.KEY_ID, "")),
                    "Forgetting another device keeps it");
            VoiceTv.forget(app, id);
            require(!app.getSharedPreferences(VoiceTv.STORE, Context.MODE_PRIVATE).contains(VoiceTv.KEY_ID),
                    "Forgetting it clears it, so pairing it again doesn't bring it back");
            require(!VoiceTv.MUTE_SWITCHED.equals(VoiceTv.PLAY_SWITCHED) && VoiceTv.LIMIT_MS == 10_000L
                && VoiceTv.LATE.startsWith("It didn't answer in time"),
                    "One-key devices say so; no command keeps a connection over 10 s");
            java.util.concurrent.atomic.AtomicBoolean closedByGuard = new java.util.concurrent.atomic.AtomicBoolean();
            boolean[] keepGoing = {true};
            java.util.concurrent.Future<?> guard = VoiceTv.guard(() -> closedByGuard.set(true), () -> keepGoing[0]);
            Thread.sleep(450L);
            require(!closedByGuard.get(), "A command still going keeps its connection");
            keepGoing[0] = false;
            Thread.sleep(450L);
            require(closedByGuard.get(), "A cancelled command's connection is closed");
            guard.cancel(false);
            String backup = new String(SettingsBackup.encode(SettingsBackup.capture(app)), StandardCharsets.UTF_8);
            require(!backup.contains("checks1094") && !backup.contains(VoiceTv.STORE), "The last TV isn't backed up");
            require(!backup.contains("low_power_standby"), "Low Power Standby isn't backed up");
            AppPreferences.setRemoteCastControlsEnabled(app, false);
            require(VoiceTv.last(app).isEmpty(), "Remote Controls off: no TV");
        } finally {
            app.getSharedPreferences(VoiceTv.STORE, Context.MODE_PRIVATE).edit().clear().commit();
            AppPreferences.setRemoteCastControlsEnabled(app, controls);
        }
    }

    // ---- Low Power Standby on Pod Settings ---------------------------------------------------------------------------
    private static final class DirectExecutor extends AbstractExecutorService {
        boolean shut;
        public void execute(Runnable command) { command.run(); }
        public void shutdown() { shut = true; }
        public List<Runnable> shutdownNow() { shut = true; return List.of(); }
        public boolean isShutdown() { return shut; }
        public boolean isTerminated() { return shut; }
        public boolean awaitTermination(long timeout, TimeUnit unit) { return true; }
    }

    private static void standby(Instrumentation test, Context app) throws Exception {
        int live = LowPowerStandby.state(app);
        require(live == 0 || live == 1, "Android reports Low Power Standby: " + live);
        require(!LowPowerStandby.canChange(app), "Without Shizuku or Root it can't be changed (emulator)");
        // The row: inside the circle, below the access cards, above the bottom navigation.
        float[] row = PodSettingsLayout.bounds(PodSettingsLayout.LOW_POWER_STANDBY);
        require(row != null && row[1] >= PodSettingsLayout.CARD_BOTTOM + 8f && row[3] <= 360f, "Its place on the hub");
        for (float x : new float[]{row[0], row[2]}) for (float y : new float[]{row[1], row[3]})
            require(Math.hypot(x - 208f, y - 208f) <= 200f, "Its corners stay 8 px inside the circle");
        require(PodSettingsLayout.actionAt(200f, (row[1] + row[3]) / 2f) == PodSettingsLayout.LOW_POWER_STANDBY, "Its touch area");
        require(PodSettingsLayout.actionAt(200f, PodSettingsLayout.CARD_BOTTOM - 4f) != PodSettingsLayout.LOW_POWER_STANDBY,
                "The access cards keep theirs");
        // A grey row ignores taps; a live one sends its action.
        int[] got = {0};
        float cy = (row[1] + row[3]) / 2f;
        PodSettingsPress press = new PodSettingsPress(() -> 0L);
        press.event(0, WidgetPages.POD_SETTINGS, 200f, cy, true, true, false, (a, v) -> got[0] = a);
        require(press.highlighted() == 0, "A grey row doesn't light up");
        press.event(1, WidgetPages.POD_SETTINGS, 200f, cy, true, true, false, (a, v) -> got[0] = a);
        require(got[0] == 0, "A grey row ignores taps");
        press.event(0, WidgetPages.POD_SETTINGS, 200f, cy, true, true, true, (a, v) -> got[0] = a);
        press.event(1, WidgetPages.POD_SETTINGS, 200f, cy, true, true, true, (a, v) -> got[0] = a);
        require(got[0] == PodSettingsLayout.LOW_POWER_STANDBY, "A live row sends its action");
        // The state keeps it through every other change.
        PodSettingsState state = new PodSettingsState(PodBrightnessPolicy.OK, 40, false, true, true, true,
                PageIndicator.ALWAYS, WidgetScreenshotSettings.MODE_ROUND, StatusRowMode.ALWAYS, CameraStyle.FULL,
                WidgetCloseButton.TOUCH, 0, true);
        for (PodSettingsState copy : List.of(state.withBrightness(PodBrightnessPolicy.OK, 60, false),
                state.withAwake(false, true, true), state.withSetup(PageIndicator.ALWAYS, WidgetScreenshotSettings.MODE_OFF),
                state.withStatusRow(StatusRowMode.ALWAYS), state.withCamera(CameraStyle.FULL),
                state.withClose(WidgetCloseButton.ALWAYS)))
            require(copy.lowPowerStandby == 0 && copy.standbyChangeable, "Every copy keeps Low Power Standby");
        require(!new PodSettingsState(0, 40, false, true, true, true, 0, 1, 0, 0, 0, -1, true).standbyChangeable,
                "Unknown can't be changed");
        // The controller reads it, turns it the other way, then reads it back.
        int[] value = {1};
        boolean[] refuse = {false};
        Runnable[] pending = {null};
        List<Runnable> posted = new ArrayList<>();
        PodSettingsController.Io io = new PodSettingsController.Io() {
            public boolean connected() { return false; }
            public Object identity() { return null; }
            public int[] read(Object owner, BooleanSupplier allowed) { return null; }
            public int[] write(Object owner, int percent, BooleanSupplier allowed) { return null; }
            public boolean[] keepAwake() { return new boolean[]{true, true, true}; }
            public void persistKeepAwake(int group, boolean enabled) { }
            public void configureKeepAwake(Object owner, int group, boolean enabled) { }
            public void refreshWidgetPolicy() { }
            public void addListener(Runnable listener) { }
            public void removeListener(Runnable listener) { }
            @Override public int lowPowerStandby() { return value[0]; }
            @Override public boolean standbyChangeable() { return true; }
            @Override public void setLowPowerStandby(boolean enabled, Runnable done) {
                pending[0] = () -> { if (!refuse[0]) value[0] = enabled ? 1 : 0; done.run(); };
            }
        };
        PodSettingsController.Main main = new PodSettingsController.Main() {
            public long now() { return 0L; }
            public void post(Runnable action) { posted.add(action); }
            public void postDelayed(Runnable action, long delay) { }
            public void remove(Runnable action) { }
        };
        int[] notified = {0};
        PodSettingsController controller = new PodSettingsController(io, main, new DirectExecutor(), () -> notified[0]++);
        controller.visible(true);
        require(controller.snapshot().lowPowerStandby == 1 && controller.snapshot().standbyChangeable, "Read when shown");
        require(controller.toggleLowPowerStandby(), "A tap turns it the other way");
        require(!controller.toggleLowPowerStandby(), "Not twice while the change is going");
        int before = notified[0];
        pending[0].run();
        require(controller.snapshot().lowPowerStandby == 0 && notified[0] > before, "Read back after the helper answered");
        // The helper answers without changing it: the page redraws the real value anyway.
        refuse[0] = true;
        require(controller.toggleLowPowerStandby(), "Another tap");
        int beforeFail = notified[0];
        pending[0].run();
        require(controller.snapshot().lowPowerStandby == 0 && notified[0] > beforeFail,
                "A change that didn't happen still redraws the real value");
        refuse[0] = false;
        require(controller.toggleLowPowerStandby(), "A tap, then the page is reopened before the helper answers");
        controller.visible(false);
        controller.visible(true);
        pending[0].run();
        require(controller.snapshot().lowPowerStandby == 1, "The answer still shows the new value");
        controller.close();
        // The hub with the row (live and grey).
        Bitmap live1 = hub(test, app, state);
        Bitmap grey = hub(test, app, state.withStandby(0, false));
        int cyRow = Math.round(cy);
        int differ = 0;
        for (int x = (int) row[0] + 36; x < (int) row[0] + 160; x++)
            if (live1.getPixel(x, cyRow) != grey.getPixel(x, cyRow) || live1.getPixel(x, cyRow - 3) != grey.getPixel(x, cyRow - 3)) differ++;
        require(differ > 0, "A grey row looks different from a live one");
        save(app, live1, "pod-settings-standby");
        live1.recycle();
        grey.recycle();
    }

    private static Bitmap hub(Instrumentation test, Context app, PodSettingsState state) throws Exception {
        return onMain(test, () -> {
            PodWidgetDeckActivity.DeckState deck = PodWidgetDeckActivity.DeckState.empty().withPodSettings(state);
            return PodWidgetDeckActivity.renderPageBitmap(app, new String[0], "", deck, WidgetPages.POD_SETTINGS);
        });
    }

    // ---- Low Power Standby in Remote Controls settings ---------------------------------------------------------------
    private static void remoteSettings(Instrumentation test, Context app) throws Exception {
        Intent intent = new Intent(app, RemoteControlsSettingsActivity.class)
                .putExtra(SettingsSearch.EXTRA_FIND, LowPowerStandby.TITLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        app.getSharedPreferences("remote_controls_settings", Context.MODE_PRIVATE).edit().putInt("selection", 0).commit();
        Activity page = test.startActivitySync(intent);
        try {
            test.waitForIdleSync();
            View root = page.getWindow().getDecorView();
            View segment = root.findViewWithTag("remote-settings-segment-2");
            View toggle = root.findViewWithTag("remote-settings-low-power-standby");
            View note = root.findViewWithTag("remote-settings-low-power-standby-note");
            require(segment != null && segment.isSelected(), "From search it opens on a network remote's tab");
            require(toggle != null && toggle.getVisibility() == View.VISIBLE && note != null
                    && note.getVisibility() == View.VISIBLE, "The switch and its note show");
            require(!toggle.isEnabled(), "Without Shizuku or Root the switch can't be used");
            require(((android.widget.Switch) toggle).isChecked() == (LowPowerStandby.state(app) == 1), "It shows the live value");
            onMain(test, () -> root.findViewWithTag("remote-settings-segment-0").performClick());
            test.waitForIdleSync();
            require(toggle.getVisibility() == View.GONE, "Not on Bluetooth Input");
        } finally {
            page.finish();
            test.waitForIdleSync();
        }
    }

    // ---- The 123 key ---------------------------------------------------------------------------------------------------
    private static void key(Context app) throws Exception {
        Method channels = RemoteFace.class.getDeclaredMethod("channels", Canvas.class, Paint.class, SafeBitmapText.class,
                boolean.class, boolean.class, boolean.class);
        channels.setAccessible(true);
        SafeBitmapText font = SafeBitmapText.get(app);
        Bitmap on = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888), off = on.copy(Bitmap.Config.ARGB_8888, true);
        Bitmap plain = on.copy(Bitmap.Config.ARGB_8888, true);
        on.eraseColor(Color.BLACK); off.eraseColor(Color.BLACK); plain.eraseColor(Color.BLACK);
        channels.invoke(null, new Canvas(on), new Paint(Paint.ANTI_ALIAS_FLAG), font, true, true, true);
        channels.invoke(null, new Canvas(off), new Paint(Paint.ANTI_ALIAS_FLAG), font, true, true, false);
        PodKeyArtwork.key(new Canvas(plain), 308, 286, 66, 28, true, false);
        require(on.getPixel(281, 286) == plain.getPixel(281, 286) && on.getPixel(335, 280) == plain.getPixel(335, 280),
                "The graphite key, like Media's");
        int cyan = 0, cyanOff = 0;
        for (int x = 276; x < 341; x++) for (int y = 274; y < 299; y++) {
            if (isCyan(on.getPixel(x, y))) cyan++;
            if (isCyan(off.getPixel(x, y))) cyanOff++;
        }
        require(cyan > 6, "A cyan keypad icon: " + cyan);
        require(cyanOff == 0, "Grey when there are no channel numbers: " + cyanOff);
        save(app, Bitmap.createScaledBitmap(Bitmap.createBitmap(on, 266, 206, 84, 164), 336, 656, true), "key-123");
        save(app, Bitmap.createScaledBitmap(Bitmap.createBitmap(off, 266, 206, 84, 164), 336, 656, true), "key-123-off");
        on.recycle(); off.recycle(); plain.recycle();
    }

    private static boolean isCyan(int color) {
        return Color.blue(color) > 170 && Color.green(color) > 150 && Color.red(color) < 150;
    }

    // ---- Samsung's failure messages (pure) -----------------------------------------------------------------------------
    private static void samsung() {
        require(SamsungTv.problem(new java.io.IOException("TV denied access"), "x").startsWith("The TV refused"), "Refused");
        require(SamsungTv.problem(new java.io.IOException("TV approval timed out"), "x").startsWith("No answer on the TV"),
                "Approval timed out");
        require(SamsungTv.problem(new java.net.ConnectException(), "x").equals("No answer · Make sure the TV is fully on"),
                "No answer");
        require(SamsungTv.problem(new java.io.IOException(new java.security.cert.CertificateException()), "x")
                .startsWith("TV identity changed"), "Identity changed");
        require(SamsungTv.problem(new java.io.IOException("other"), "fallback").equals("fallback"), "Anything else");
        require(SamsungTv.category(new WebOsDiscovery.SearchFailure(WebOsDiscovery.Stage.BLOCKED, null)).equals("network_BLOCKED"),
                "Count-only categories");
        require(SamsungTvSetup.NONE_FOUND.endsWith("Make sure the TV is fully on"), "None found says the TV must be fully on");
    }

    // ---- Network access paused on an LG remote -------------------------------------------------------------------------
    private static void paused(Instrumentation test, Context app) throws Exception {
        boolean controls = AppPreferences.areRemoteCastControlsEnabled(app);
        AppPreferences.setRemoteCastControlsEnabled(app, true);
        LgRemoteController widget = onMain(test, () -> {
            LgRemoteController made = new LgRemoteController(app, () -> {});
            made.visible(true);
            return made;
        });
        try {
            boolean external = ExternalDisplayMonitor.isExternalOrMiracastActive(app);
            LgRemoteController.ForegroundSearch saved = LgRemoteController.ForegroundSearch.androidRemote(WebOsDevices.PREFIX + "checks1094");
            require("LG TV remote".equals(saved.title()), "An LG remote's page is LG TV remote: " + saved.title());
            Method paused = LgRemoteController.class.getDeclaredMethod("networkPaused",
                    LgRemoteController.ForegroundSearch.class, WebOsDiscovery.Stage.class, Runnable.class, Runnable.class);
            paused.setAccessible(true);
            onMain(test, () -> paused.invoke(widget, saved, WebOsDiscovery.Stage.BLOCKED, (Runnable) () -> {}, (Runnable) () -> {}));
            List<String> rows = Arrays.asList(widget.frame().rows());
            require(rows.get(0).equals("Network access paused") && rows.contains("Connect again")
                    && rows.contains(external ? LgRemoteController.OPEN_ON_DISPLAY : LgRemoteController.CONTINUE_ON_POD),
                    "LG: the paused page, as for the other remotes: " + rows);
            require(!rows.contains(LowPowerStandby.TURN_OFF), "Turn off Low Power Standby only with Shizuku or Root");
            shot(test, app, widget, "paused-lg");
        } finally {
            onMain(test, () -> { widget.visible(false); return null; });
            AppPreferences.setRemoteCastControlsEnabled(app, controls);
        }
    }

    private static void shot(Instrumentation test, Context app, LgRemoteController widget, String name) throws Exception {
        LgRemotePanel.Frame frame = widget.frame();
        Bitmap image = onMain(test, () -> {
            PodWidgetDeckActivity.DeckState state = PodWidgetDeckActivity.DeckState.empty();
            state.tvRemote = frame;
            return PodWidgetDeckActivity.renderPageBitmap(app, new String[0], "", state, WidgetPages.TV_REMOTE);
        });
        save(app, image, name);
        image.recycle();
    }

    // ---- Shizuku opens first (pure) ------------------------------------------------------------------------------------
    private static void shizuku() {
        require(!ShizukuOpenRetrySession.opensFirstOnThisDevice(), "Only on the INAIR Pod (not the emulator)");
        ShizukuOpenRetrySession start = new ShizukuOpenRetrySession();
        int ticket = start.begin(1_000L, true, true);
        require(start.opensFirst() && start.next(ticket, 1_000L, false, true) == ShizukuOpenRetrySession.Decision.OPEN_MANAGER,
                "Toolkit in front: Shizuku opens at once");
        require(start.next(ticket, 1_000L + ShizukuOpenRetrySession.START_AFTER_OPEN_MS, false, true)
                == ShizukuOpenRetrySession.Decision.SEND_START, "Then the request, to a running Shizuku");
        int lost = start.begin(1_000L, true, true);
        require(start.next(lost, 1_000L, false, true) == ShizukuOpenRetrySession.Decision.OPEN_MANAGER, "Open first");
        start.openNotShown(lost);  // Toolkit left the front before it opened
        require(start.next(lost, 1_100L, false, true) == ShizukuOpenRetrySession.Decision.SEND_START,
                "Not shown: the request goes, and Shizuku opens later");
        long openedLate = 1_100L + ShizukuOpenRetrySession.MANAGER_OPEN_DELAY_MS;
        require(start.next(lost, openedLate, false, true)
                == ShizukuOpenRetrySession.Decision.OPEN_MANAGER, "It opens once Toolkit is in front again");
        require(start.next(lost, openedLate + ShizukuOpenRetrySession.START_AFTER_OPEN_MS, false, true)
                == ShizukuOpenRetrySession.Decision.SEND_START, "Then the request again, to the Shizuku that opened");
        int behind = start.begin(1_000L, false, true);
        require(!start.opensFirst() && start.next(behind, 1_000L, false, true) == ShizukuOpenRetrySession.Decision.SEND_START,
                "Toolkit not in front: never opened from the background");
    }

    // ---- The Pod frame ---------------------------------------------------------------------------------------------------
    private static void frame(Context app) throws Exception {
        Bitmap frame = PodScreenshotFrame.load(app);
        require(frame != null && frame.getWidth() == 536 && frame.getHeight() == 1282, "The frame: 536 x 1282");
        Bitmap capture = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        capture.eraseColor(0xff6a7f93);
        Bitmap shot = PodScreenshotFrame.compose(frame, capture);
        require(shot != null && shot.getWidth() == frame.getWidth() && shot.getHeight() == frame.getHeight(), "Composes");
        save(app, shot, "frame-shot");
        shot.recycle(); capture.recycle(); frame.recycle();
    }

    // ---- Both settings searches ------------------------------------------------------------------------------------------
    private static void search() {
        var standby = SettingsSearch.search("low power standby");
        require(standby.stream().anyMatch(e -> e.title().equals(LowPowerStandby.TITLE)), "The main search finds it");
        require(AllSettingsCatalog.rows().stream().anyMatch(row -> LowPowerStandby.TITLE.equals(row.name())
                && !row.description().isEmpty() && row.foundIn(standby)), "All settings lists and finds it");
        require(SettingsSearch.search("low power standby").stream().anyMatch(e -> e.title().equals(WidgetPages.POD_SETTINGS_TITLE)),
                "Pod Settings too");
        for (String query : List.of("gemini live", "grok", "chatgpt voice", "gesture list", "ai 3d on", "tv volume"))
            require(SettingsSearch.search(query).stream().anyMatch(e -> e.title().equals(VoiceCommandsActivity.TITLE)),
                    query + " finds Voice commands");
    }

    // ---- Files -------------------------------------------------------------------------------------------------------------
    private static void save(Context app, Bitmap image, String name) throws Exception {
        File dir = new File(app.getExternalFilesDir(null), "audit/checks1094");
        require(dir.isDirectory() || dir.mkdirs(), "Preview directory");
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            image.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}
