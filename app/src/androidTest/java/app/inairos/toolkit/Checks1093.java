package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.SystemClock;
import android.speech.RecognizerIntent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.Consumer;

/**
 * 1093: a tap on the Pod (on the widgets, any touch) or a Home press closes a voice card, and Home on the Pod widgets
 * closes them for INAIR's clock page; the microphone is asked for before the first card is drawn and the names to match
 * are read in the background. Synthetic touches, keys and sessions only.
 */
final class Checks1093 {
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

    /** For exact 1092: the first card was drawn before the microphone was asked for. */
    static String previous(Instrumentation test) throws Exception {
        List<String> calls = new ArrayList<>();
        VoiceCommandSession session = session(test, calls, false);
        try {
            onMain(test, () -> { session.press(true, ExternalShortcutPolicy.MULTI); return null; });
            int mic = calls.indexOf("mic:true"), card = calls.indexOf("render");
            if (mic < 0 || card >= 0 && card < mic)
                throw new AssertionError("The first card was drawn before the microphone was asked for: " + calls);
            return "Microphone first";
        } finally {
            onMain(test, () -> { session.close(); return null; });
        }
    }

    static String run(Instrumentation test) throws Exception {
        checks = 0;
        try {
            tap();
            touches(test);
            home(test);
            voice(test);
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
        return checks + " checks: a short still tap closes a voice card (a hold, a swipe, two fingers or a button "
                + "during the touch don't), on the widgets the whole touch is the card's and no widget acts on it, a Home "
                + "press closes the card and the widgets before going to INAIR (with and without a long-Home action, "
                + "Sketchpad included); a closed card ends a listen or question without another card and a running "
                + "command finishes; the microphone is asked for before the first card and a refusal shows only its own "
                + "card; the names to match are read in the background and used for the recognizer's hints";
    }

    // ---- Which touches close the card (pure) -------------------------------------------------------------------------
    private static void tap() {
        VoiceCardTap tap = new VoiceCardTap();
        tap.begin(true, 1_000L, 100f, 100f, false);
        require(!tap.ownsWidgets(), "Elsewhere the touch still goes where it would");
        require(tap.end(1_200L), "A short still tap closes the card");
        tap.begin(true, 1_000L, 100f, 100f, false);
        require(!tap.end(1_000L + VoiceCardTap.MAX_TAP_MS + 1L), "A hold (a screen edge hold) doesn't close it");
        tap.begin(true, 1_000L, 100f, 100f, false);
        tap.move(1, 140f, 100f);
        require(!tap.end(1_100L), "A swipe doesn't close it");
        tap.begin(true, 1_000L, 100f, 100f, false);
        tap.move(2, 100f, 100f);
        require(!tap.end(1_100L), "Two fingers don't close it");
        tap.begin(true, 1_000L, 100f, 100f, false);
        tap.key();
        require(!tap.end(1_100L), "A button during the touch (a center touch shortcut) doesn't close it");
        tap.begin(false, 1_000L, 100f, 100f, true);
        require(!tap.ownsWidgets() && !tap.end(1_100L), "No card when the touch began: nothing happens");
        tap.begin(true, 1_000L, 100f, 100f, true);
        require(tap.ownsWidgets(), "On the widgets the touch is the card's");
        tap.move(1, 300f, 300f);
        require(tap.end(5_000L), "On the widgets it closes the card even after a hold or a slide");
        tap.begin(true, 1_000L, 100f, 100f, true);
        tap.key();
        require(!tap.end(1_100L), "On the widgets a button during the touch keeps the card");
        tap.begin(true, 1_000L, 100f, 100f, true);
        tap.cancel();
        require(!tap.ownsWidgets() && !tap.end(1_100L), "A cancelled touch does nothing");
    }

    // ---- The touch path in the input controller --------------------------------------------------------------------
    private static final class Fixture implements AutoCloseable {
        final List<String> calls = new ArrayList<>();
        boolean cardShown;
        final RawPodInputController raw;

        Fixture(Context context, boolean widgets) throws Exception {
            RawPodInputController.Listener listener = (RawPodInputController.Listener) Proxy.newProxyInstance(
                    RawPodInputController.Listener.class.getClassLoader(), new Class<?>[]{RawPodInputController.Listener.class},
                    (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "voiceCardShown" -> { return cardShown; }
                            case "onVoiceCardTapped" -> calls.add("card-tap");
                            case "onHomePressed" -> calls.add("home");
                            case "onPodWidgetDeckPointer" -> calls.add("widget-pointer");
                            case "onPodWidgetDeckGesture", "onPodWidgetDeckHold" -> calls.add("widget-action");
                            case "onPodWidgetDeckFrame" -> calls.add("widget-frame");
                            default -> { }
                        }
                        Class<?> type = method.getReturnType();
                        return type == boolean.class ? (Object) false : type == long.class ? (Object) 0L
                                : type == int.class ? (Object) 0 : null;
                    });
            CircularGestureView.Input input = new CircularGestureView.Input() {
                public boolean isReady() { return true; }
                public void sendKey(int key) { throw new AssertionError("Unexpected injected key"); }
                public void swipe(float a, float b, float c, float d, long t) { throw new AssertionError("Unexpected swipe"); }
                public void scroll(float amount) { throw new AssertionError("Unexpected scroll"); }
            };
            raw = new RawPodInputController(context, listener, input, (code, value) -> calls.add("native:" + code + ":" + value));
            set(raw, "running", true);
            set(raw, "keysExclusive", true);
            set(raw, "podWidgetDeckActive", widgets);
        }

        void frame(int count, float x, float y) throws Exception { frame(count, x, y, SystemClock.uptimeMillis(), true); }

        /** A touch frame with its own event time (the touch's timing comes from the events, not their delivery). */
        void frame(int count, float x, float y, long eventTime, boolean validTime) throws Exception {
            Class<?> type = Class.forName("app.inairos.toolkit.RawPodInputController$TouchFrame");
            var ctor = type.getDeclaredConstructors()[0];
            ctor.setAccessible(true);
            int[] ids = new int[count];
            float[] xs = new float[count], ys = new float[count];
            for (int i = 0; i < count; i++) { ids[i] = i; xs[i] = x; ys[i] = y; }
            Object frame = ctor.newInstance(0, 1L, 1L, ids, xs, ys, x, y, x, y, eventTime, validTime);
            set(raw, "latestTouchFrame", frame);
            Method handle = RawPodInputController.class.getDeclaredMethod("handleFrame", type);
            handle.setAccessible(true);
            handle.invoke(raw, frame);
        }

        /** What the key reader does for every Pod button edge going down (owned or not). */
        void keyEdge() throws Exception {
            Method edge = RawPodInputController.class.getDeclaredMethod("voiceCardKey");
            edge.setAccessible(true);
            edge.invoke(raw);
        }

        void key(int code, int value) throws Exception {
            if (value == 1) keyEdge();
            Method handle = RawPodInputController.class.getDeclaredMethod("handleHardwareKey", int.class, int.class);
            handle.setAccessible(true);
            handle.invoke(raw, code, value);
        }

        /** The tap's close is due after the center shortcut's grace: run it now if it's waiting. */
        boolean flushTap() throws Exception {
            Handler main = (Handler) field(raw, "main");
            Runnable tapped = (Runnable) field(raw, "voiceCardTapped");
            if (!main.hasCallbacks(tapped)) return false;
            main.removeCallbacks(tapped);
            tapped.run();
            return true;
        }

        @Override public void close() throws Exception {
            set(raw, "running", false);
            set(raw, "keysExclusive", false);
            set(raw, "podWidgetDeckActive", false);
            ((Handler) field(raw, "main")).removeCallbacksAndMessages(null);
        }
    }

    private static void touches(Instrumentation test) throws Exception {
        Context context = test.getTargetContext();
        onMain(test, () -> {
            // INAIR's screens / the glasses: a tap closes the card.
            try (Fixture f = new Fixture(context, false)) {
                f.cardShown = true;
                f.frame(1, 300f, 120f);
                f.frame(0, 300f, 120f);
                require(!f.calls.contains("card-tap"), "The close waits for the center shortcut's grace");
                require(f.flushTap() && f.calls.contains("card-tap"), "A tap while a card shows closes it: " + f.calls);
                f.calls.clear();
                f.cardShown = false;
                f.frame(1, 300f, 120f);
                f.frame(0, 300f, 120f);
                require(!f.flushTap() && !f.calls.contains("card-tap"), "Without a card a tap does nothing new");
                // A touch that began before the card (the center touch of a shortcut) doesn't close it.
                f.frame(1, 208f, 208f);
                f.cardShown = true;
                f.frame(0, 208f, 208f);
                require(!f.flushTap(), "A touch from before the card doesn't close it");
                // A touch + button shortcut while a card shows (pressing again to stop listening).
                f.frame(1, 208f, 208f);
                f.keyEdge();
                f.frame(0, 208f, 208f);
                require(!f.flushTap(), "A center touch + button doesn't close it");
                // The button right after the lift, within the shortcut's grace (center tap, then Volume).
                f.frame(1, 208f, 208f);
                f.frame(0, 208f, 208f);
                f.keyEdge();
                require(!f.flushTap() && !f.calls.contains("card-tap"), "A button within the grace keeps the card");
                // The touch's own times decide: a 0.8 s hold delivered late isn't a tap, nor one with bad timing.
                long t0 = SystemClock.uptimeMillis() - 2_000L;
                f.frame(1, 300f, 120f, t0, true);
                f.frame(0, 300f, 120f, t0 + 800L, true);
                require(!f.flushTap(), "A hold delivered in a burst isn't a tap");
                f.frame(1, 300f, 120f, t0, false);
                f.frame(0, 300f, 120f, t0 + 50L, true);
                require(!f.flushTap(), "A touch with unreliable timing isn't a tap");
            }
            // The widgets: the touch is the card's and no widget acts on it.
            try (Fixture f = new Fixture(context, true)) {
                f.frame(1, 300f, 120f);
                f.frame(0, 300f, 120f);
                require(f.calls.contains("widget-frame"), "Without a card the widgets get the touch (fixture check): " + f.calls);
                f.calls.clear();
                f.cardShown = true;
                f.frame(1, 300f, 120f);
                f.frame(1, 320f, 140f);
                f.frame(0, 320f, 140f);
                require(f.flushTap() && f.calls.contains("card-tap"), "A touch on the widgets closes the card");
                require(f.calls.stream().noneMatch(c -> c.startsWith("widget")), "No widget acted on it: " + f.calls);
                // The widgets close during the card's touch (Home pressed): the lift still goes nowhere else.
                f.calls.clear();
                set(f.raw, "podWidgetDeckActive", true);
                f.frame(1, 208f, 208f);
                set(f.raw, "podWidgetDeckActive", false);
                f.frame(1, 210f, 210f);
                f.frame(0, 210f, 210f);
                require(f.calls.stream().noneMatch(c -> c.startsWith("widget") || c.startsWith("native")),
                        "The card's touch stays the card's after the widgets close: " + f.calls);
                require(!(boolean) field(f.raw, "centerTouchSession"), "Its center contact ended with it");
            }
            return null;
        });
    }

    // ---- Home ---------------------------------------------------------------------------------------------------------
    private static void home(Instrumentation test) throws Exception {
        Context context = test.getTargetContext();
        onMain(test, () -> {
            for (boolean longHome : new boolean[]{false, true}) {
                try (Fixture f = new Fixture(context, true)) {
                    set(f.raw, "homeOverrideEnabled", longHome);
                    f.key(102, 1);
                    require(f.calls.isEmpty(), "Nothing happens until Home is released: " + f.calls);
                    f.key(102, 0);
                    int home = f.calls.indexOf("home"), sent = f.calls.indexOf("native:102:1");
                    require(home >= 0 && sent > home && !f.calls.contains("native:102:0"),
                            "Home on the widgets closes them on release, then one complete press goes to INAIR"
                            + (longHome ? " (with a long-Home action)" : "") + ": " + f.calls);
                    require((int) field(f.raw, "timedHomeCode") < 0, "Never the timed route from the widgets");
                }
            }
            // Home released while a finger is still drawing on the widgets: they close once the finger lifts.
            try (Fixture f = new Fixture(context, true)) {
                f.frame(1, 300f, 120f);  // Away from the center (not a center touch + Home shortcut)
                f.calls.clear();
                f.key(102, 1);
                f.key(102, 0);
                require(!f.calls.contains("home"), "Not while the stroke is still going: " + f.calls);
                f.frame(0, 300f, 120f);
                Handler main = (Handler) field(f.raw, "main");
                Runnable after = (Runnable) field(f.raw, "widgetHomeAfterLift");
                require(main.hasCallbacks(after), "Closing waits for the lift to be handled first");
                main.removeCallbacks(after);
                after.run();
                int home = f.calls.indexOf("home"), sent = f.calls.indexOf("native:102:1");
                require(home >= 0 && sent > home, "Then the widgets close and Home goes to INAIR: " + f.calls);
            }
            // The Sketchpad's Home hint is gone: Home closes the widgets on every page.
            boolean hint = false;
            for (Method method : RawPodInputController.Listener.class.getDeclaredMethods())
                if (method.getName().equals("onSketchpadHomeHintRequested")) hint = true;
            require(!hint, "No Sketchpad hint for Home");
            // Outside the widgets Home still goes to INAIR as before (the helper closes a card if one shows).
            try (Fixture f = new Fixture(context, false)) {
                f.key(102, 1);
                f.key(102, 0);
                require(f.calls.contains("native:102:1") && f.calls.contains("native:102:0"),
                        "Elsewhere Home keeps its real press timing: " + f.calls);
            }
            return null;
        });
    }

    // ---- The voice session --------------------------------------------------------------------------------------------
    private static VoiceCommandSession session(Instrumentation test, List<String> calls, boolean refuse) throws Exception {
        Context context = test.getTargetContext();
        return onMain(test, () -> new VoiceCommandSession(context, new VoiceCommandSession.Host() {
            @Override public PrivilegeBridge bridge() { return null; }
            @Override public boolean presenting() { return true; }
            @Override public Context renderContext() { calls.add("render"); return context; }
            @Override public void microphone(boolean on, Consumer<Boolean> ready) {
                calls.add("mic:" + on);
                if (!on || refuse) ready.accept(false);  // Otherwise it stays on its way
            }
            @Override public void launch(String packageName) { }
            @Override public void runAutomation(String key) { }
            @Override public String gestureMode(String mode) { return null; }
            @Override public String customGestures(boolean on) { return null; }
            @Override public String widgets(String what, int page) { return null; }
            @Override public String time(String command, int seconds) { return null; }
        }));
    }

    private static Object phase(String name) throws Exception {
        @SuppressWarnings({"unchecked", "rawtypes"})
        Object value = Enum.valueOf((Class) Class.forName(VoiceCommandSession.class.getName() + "$Phase"), name);
        return value;
    }

    private static void voice(Instrumentation test) throws Exception {
        List<String> calls = new ArrayList<>();
        VoiceCommandSession session = session(test, calls, false);
        try {
            onMain(test, () -> {
                session.press(true, ExternalShortcutPolicy.MULTI);
                int mic = calls.indexOf("mic:true"), card = calls.indexOf("render");
                require(mic >= 0 && card > mic, "The microphone is asked for before the first card is drawn: " + calls);
                require(field(session, "namesForPress") != null, "The names to match are read in the background");
                require(field(session, "phase") == phase("PREPARING"), "Waiting for the microphone");
                // A tap closes the card: the listen ends, the microphone goes back, no new card.
                calls.clear();
                session.dismissed();
                require(field(session, "phase") == phase("IDLE"), "A closed card ends the press");
                require(calls.contains("mic:false"), "The microphone is given back");
                require(!calls.contains("render"), "No card after the user closed it");
                require(field(session, "namesForPress") == null, "The next press reads the names again");
                // A question counts as no.
                set(session, "phase", phase("CONFIRMING"));
                session.dismissed();
                require(field(session, "phase") == phase("IDLE") && field(session, "pending") == null,
                        "A closed question counts as no");
                // A command already running finishes, without showing its result card.
                set(session, "phase", phase("RUNNING"));
                session.dismissed();
                require(field(session, "phase") == phase("RUNNING"), "A running command isn't stopped");
                require((boolean) field(session, "closedByUser"), "Its result card won't show");
                session.press(true, ExternalShortcutPolicy.MULTI);  // Ignored while it runs
                require((boolean) field(session, "closedByUser"), "A press while it runs doesn't bring the cards back");
                set(session, "phase", phase("IDLE"));
                return null;
            });
            // The names read when the button was pressed are the ones matched.
            onMain(test, () -> {
                session.press(true, ExternalShortcutPolicy.MULTI);
                require(!(boolean) field(session, "closedByUser"), "A new press shows its cards again");
                Method read = VoiceCommandSession.class.getDeclaredMethod("namesNow", long.class);
                read.setAccessible(true);
                Object first = read.invoke(session, 4_000L), again = read.invoke(session, 0L);
                require(first != null && first == again, "The names are read once per press");
                session.dismissed();
                require(field(session, "pressNames") == null && field(session, "namesForPress") == null,
                        "The next press reads them again");
                return null;
            });
        } finally {
            onMain(test, () -> { session.close(); return null; });
        }
        // Names still loading when the words are decided: the main thread isn't held, and a tap meanwhile ends the
        // press before anything is matched or shown.
        List<String> waiting = new ArrayList<>();
        VoiceCommandSession slow = session(test, waiting, false);
        try {
            long held = onMain(test, () -> {
                slow.press(true, ExternalShortcutPolicy.MULTI);
                java.util.concurrent.FutureTask<VoiceCommands.Names> never = new java.util.concurrent.FutureTask<>(() -> null);
                set(slow, "namesForPress", never);
                set(slow, "phase", phase("LISTENING"));
                waiting.clear();
                Method heard = VoiceCommandSession.class.getDeclaredMethod("heardText", List.class, boolean.class, String.class);
                heard.setAccessible(true);
                long start = SystemClock.uptimeMillis();
                heard.invoke(slow, List.of("open settings"), false, "test");
                return SystemClock.uptimeMillis() - start;
            });
            require(held < 200L, "Waiting for the names doesn't hold the main thread: " + held + " ms");
            onMain(test, () -> { slow.dismissed(); return null; });
            Thread.sleep(300L);
            require(!waiting.contains("render"), "A tap while the names load: nothing is matched or shown: " + waiting);
            require(onMain(test, () -> field(slow, "phase")) == phase("IDLE"), "The press ended");
        } finally {
            onMain(test, () -> { slow.close(); return null; });
        }
        // A refusal that arrives at once shows only its own card (not "Getting the microphone ready" too).
        List<String> refused = new ArrayList<>();
        VoiceCommandSession refusing = session(test, refused, true);
        try {
            onMain(test, () -> { refusing.press(true, ExternalShortcutPolicy.MULTI); return null; });
            long renders = refused.stream().filter("render"::equals).count();
            require(renders == 2, "Only the refusal's card is drawn (glasses and banner): " + refused);
        } finally {
            onMain(test, () -> { refusing.close(); return null; });
        }
        // The recognizer's hints come from the names already read; a yes/no listen has none.
        Context context = test.getTargetContext();
        VoiceCommands.Names names = VoiceCommandSession.names(context);
        Intent command = VoiceCommandSession.recognizerIntent(context, false, true, names);
        Intent answer = VoiceCommandSession.recognizerIntent(context, false, false, null);
        Intent test3 = VoiceCommandSession.recognizerIntent(context, false, true);
        if (Build.VERSION.SDK_INT >= 33) {
            require(command.hasExtra(RecognizerIntent.EXTRA_BIASING_STRINGS), "A command listen gets the hints");
            require(!answer.hasExtra(RecognizerIntent.EXTRA_BIASING_STRINGS), "A yes/no listen has none");
            require(test3.hasExtra(RecognizerIntent.EXTRA_BIASING_STRINGS), "Test a command still gets the hints");
        }
    }

    private static Object field(Object owner, String name) throws Exception {
        Class<?> type = owner.getClass();
        while (type != null) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(owner);
            } catch (NoSuchFieldException next) {
                type = type.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static void set(Object owner, String name, Object value) throws Exception {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(owner, value);
    }
}
