package app.inairos.toolkit;

import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.SystemClock;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/**
 * 1109: voice cards follow the Gesture popup style like gesture popups (Full guide keeps them on the glasses' own
 * picture, Compact uses the banner), the voice question as a card without buttons for that picture, and the Pod's
 * Volume buttons answering a question (Volume + Yes, Volume − No) with synthetic key edges (no real input).
 */
final class Checks1109 {
    private Checks1109() {}

    static String run(Instrumentation test) throws Exception {
        // First, so exact 1108 fails here: its voice cards don't follow Full guide.
        styleRules();
        File folder = new File(test.getTargetContext().getExternalFilesDir(null), "audit/checks1109");
        require(folder.isDirectory() || folder.mkdirs(), "Preview directory");
        onMain(test, () -> {
            DisplayModePanel panel = new DisplayModePanel(test.getTargetContext(), null);
            try { questionCard(panel, folder); } finally { panel.destroy(); }
            return null;
        });
        keyRules();
        int keys = new VolumeKeys(test).run();
        podCards(folder);
        return "voice cards follow the popup style, the question card without buttons (listening, microphone off, "
                + "two-line title, danger), Volume answers (rules and " + keys + " key checks), Pod cards";
    }

    private static void styleRules() {
        StartupChooserMonitor.AutomaticStatus none = StartupChooserMonitor.AutomaticStatus.NO_CONFIGURATION;
        StartupChooserMonitor.AutomaticStatus noObserver = StartupChooserMonitor.AutomaticStatus.NO_OBSERVER;
        require(GesturePopupStylePolicy.assumeTwoD(GesturePopupStylePolicy.FULL_GUIDE, "voice", none),
                "Voice cards don't follow Full Gesture Guide");
        require(GesturePopupStylePolicy.assumeTwoD(GesturePopupStylePolicy.FULL_GUIDE, "voice", noObserver),
                "Voice cards: no observer either");
        require(!GesturePopupStylePolicy.assumeTwoD(GesturePopupStylePolicy.AUTOMATIC, "voice", none)
                        && !GesturePopupStylePolicy.assumeTwoD(GesturePopupStylePolicy.COMPACT, "voice", none),
                "Automatic and Compact don't assume 2D for voice cards");
        for (StartupChooserMonitor.AutomaticStatus status : StartupChooserMonitor.AutomaticStatus.values()) {
            if (status == none || status == noObserver) continue;
            require(!GesturePopupStylePolicy.assumeTwoD(GesturePopupStylePolicy.FULL_GUIDE, "voice", status),
                    "A known format is used as it is: " + status);
        }
        require(!GesturePopupStylePolicy.assumeTwoD(GesturePopupStylePolicy.FULL_GUIDE, "not-a-popup", none),
                "Other feedback keeps its own rule");
        require(GesturePopupStylePolicy.voiceBannerFirst(GesturePopupStylePolicy.COMPACT)
                        && !GesturePopupStylePolicy.voiceBannerFirst(GesturePopupStylePolicy.FULL_GUIDE)
                        && !GesturePopupStylePolicy.voiceBannerFirst(GesturePopupStylePolicy.AUTOMATIC),
                "Only Compact puts voice cards on the banner first");
        require(!GesturePopupStylePolicy.styledFeedback("voice"), "Voice cards aren't gesture popups otherwise");
    }

    private static void questionCard(DisplayModePanel panel, File folder) throws Exception {
        VoiceQuestionPrompt withButtons = new VoiceQuestionPrompt(panel, "Close Settings?", "Yes, close Settings", true,
                10_000L, answer -> { });
        VoiceQuestionPrompt card = new VoiceQuestionPrompt(panel, "Close Settings?", "Yes, close Settings", true,
                10_000L, answer -> { }, false);
        float buttonsHeight = ((android.graphics.RectF) field(withButtons, "card")).height();
        float cardHeight = ((android.graphics.RectF) field(card, "card")).height();
        float hintY = (Float) field(card, "hintY"), barY = (Float) field(card, "barY");
        require(cardHeight == hintY + 24 && cardHeight < buttonsHeight - 60, "The card ends below its hint (no buttons)");
        long now = SystemClock.uptimeMillis();
        card.startMic(now - 3_000L, now + 7_000L);  // 70% of the microphone's time left
        Bitmap listening = card.renderCard(2f);
        require(listening != null && listening.getWidth() == 1120 && listening.getHeight() == Math.round(cardHeight * 2),
                "Drawn at twice its size: " + (listening == null ? "none" : listening.getWidth() + "x" + listening.getHeight()));
        int cyan = 0, track = 0, y = Math.round((barY + 2) * 2);
        for (int x = 70; x < 1050; x++) {
            int c = listening.getPixel(x, y);
            if (diff(c, PodUi.CYAN) <= 30) cyan++; else if (diff(c, 0xFF26324A) <= 12) track++;
        }
        float filled = cyan / (float) Math.max(1, cyan + track);
        require(filled > .6f && filled < .8f, "The bar shows the microphone's time left: " + filled);
        require(Color.alpha(listening.getPixel(2, 2)) < 40 && Color.alpha(listening.getPixel(560, listening.getHeight() / 2)) > 200,
                "Rounded card: clear corners, solid middle");
        Bitmap shown = Bitmap.createBitmap(listening.getWidth(), listening.getHeight(), Bitmap.Config.ARGB_8888);
        new Canvas(shown).drawColor(0xFF0B0D11);
        new Canvas(shown).drawBitmap(listening, 0, 0, null);
        save(folder, "card-listening.png", shown);

        card.micOff();
        Bitmap off = card.renderCard(2f);
        int barPixels = 0;
        for (int x = 70; x < 1050; x++) if (diff(off.getPixel(x, y), PodUi.CYAN) <= 30 || diff(off.getPixel(x, y), 0xFF26324A) <= 12) barPixels++;
        require(barPixels == 0, "No bar once the microphone is off");
        save(folder, "card-mic-off.png", onDark(off));
        save(folder, "card-listening-raw.png", listening);

        VoiceQuestionPrompt two = new VoiceQuestionPrompt(panel, "Did you mean “Open Spotify Premium Family Settings”?",
                "Yes", false, 10_000L, answer -> { }, false);
        two.startMic(now, now + 10_000L);
        float twoHeight = ((android.graphics.RectF) field(two, "card")).height();
        require(twoHeight == cardHeight + 30, "A two-line title adds a line: " + twoHeight);
        save(folder, "card-two-lines.png", onDark(two.renderCard(2f)));
        card.release();
        two.release();
        withButtons.release();
    }

    /** VoiceQuestionKeys: which presses are the question's and which answer it. */
    private static void keyRules() {
        require(VoiceQuestionKeys.takes(true, true, 0, false, false), "A plain press is the question's");
        require(!VoiceQuestionKeys.takes(false, true, 0, false, false), "Not without a question");
        require(!VoiceQuestionKeys.takes(true, false, 0, false, false), "Not without the buttons");
        require(!VoiceQuestionKeys.takes(true, true, 1, false, false), "A finger on the Pod keeps Volume's meaning");
        require(!VoiceQuestionKeys.takes(true, true, 0, true, false), "A center chord keeps Volume's meaning");
        require(!VoiceQuestionKeys.takes(true, true, 0, false, true), "The other button held from before: not taken");
        long shown = 10_000L;
        require(VoiceQuestionKeys.answers(true, shown, shown + 300L, shown + 500L, false), "A quick press answers");
        require(!VoiceQuestionKeys.answers(true, shown, shown + 299L, shown + 400L, false), "Too soon after it appeared");
        require(VoiceQuestionKeys.answers(true, shown, shown + 500L, shown + 1_500L, false), "Held a second: still answers");
        require(!VoiceQuestionKeys.answers(true, shown, shown + 500L, shown + 1_501L, false), "Held longer: nothing");
        require(!VoiceQuestionKeys.answers(true, shown, shown + 500L, shown + 600L, true), "Both buttons: nothing");
        require(!VoiceQuestionKeys.answers(false, shown, shown + 500L, shown + 600L, false), "Question gone: nothing");
        require(!VoiceQuestionKeys.answers(true, shown, shown + 500L, shown + 400L, false), "Clock went back: nothing");
    }

    /** The real input controller's key handling, in a synthetic Native idle state (no devices, no grabs). */
    private static final class VolumeKeys {
        private final Instrumentation test;
        private final List<String> forwarded = new ArrayList<>();
        private final List<Boolean> answers = new ArrayList<>();
        private RawPodInputController raw;
        private Method key;
        private int checks;

        VolumeKeys(Instrumentation test) { this.test = test; }

        int run() throws Exception {
            try {
                onMain(test, () -> { fixture(); return null; });
                question(true);
                // Volume + then Volume −, each a quick press: Yes, then No; nothing reaches Android.
                press(115, 1, 115, 2, 115, 0);
                check(answers.equals(List.of(true)) && forwarded.isEmpty(), "Volume + answers Yes " + answers + forwarded);
                press(114, 1, 114, 0);
                check(answers.equals(List.of(true, false)) && forwarded.isEmpty(), "Volume − answers No " + answers + forwarded);
                // Held longer than a second: no answer, and the volume doesn't change either.
                press(115, 1);
                setLong("voiceKeyDownAt", 1, SystemClock.uptimeMillis() - 1_600L);
                press(115, 0);
                check(answers.size() == 2 && forwarded.isEmpty(), "A long hold answers nothing");
                // Both buttons together (the screenshot hold): neither answers.
                press(115, 1, 114, 1, 114, 0, 115, 0);
                check(answers.size() == 2 && forwarded.isEmpty(), "Both buttons answer nothing");
                // A finger on the Pod: Volume keeps its usual meaning (here Native volume).
                onMain(test, () -> { set("rawPointerCount", 1); return null; });
                press(115, 1);
                onMain(test, () -> { set("rawPointerCount", 0); return null; });
                press(115, 0);
                check(answers.size() == 2 && forwarded.equals(List.of("115:1", "115:0")), "With a finger, Volume is volume " + forwarded);
                forwarded.clear();
                // The question ends during a press: its release answers nothing and reaches nothing.
                press(114, 1);
                question(false);
                press(114, 0);
                check(answers.size() == 2 && forwarded.isEmpty(), "A press across the end answers nothing");
                // No question: ordinary volume again.
                press(114, 1, 114, 0);
                check(forwarded.equals(List.of("114:1", "114:0")), "After the question, Volume is volume " + forwarded);
                forwarded.clear();
                // A button held when the question appears keeps its press; the other one with it isn't taken either.
                press(115, 1);
                question(true);
                press(114, 1, 114, 0, 115, 0);
                check(answers.size() == 2 && forwarded.equals(List.of("115:1", "114:1", "114:0", "115:0")),
                        "Presses held from before stay ordinary " + forwarded);
                forwarded.clear();
                // A press right as the question appears answers nothing (it may have been meant for the volume).
                question(false);
                onMain(test, () -> { raw.setVoiceQuestionKeys(true); return null; });
                test.waitForIdleSync();
                press(115, 1, 115, 0);
                check(answers.size() == 2 && forwarded.isEmpty(), "Too soon after it appeared: nothing");
                // INAIR's power menu opens during a question's press: its release ends there, reaching nothing.
                question(true);
                press(114, 1);
                onMain(test, () -> { set("systemMenuSuspended", true); return null; });
                press(114, 0);
                onMain(test, () -> { set("systemMenuSuspended", false); return null; });
                check(answers.size() == 2 && forwarded.isEmpty() && !((boolean[]) get("voiceKeyOwned"))[0],
                        "A press across INAIR's menu answers nothing and reaches nothing " + forwarded);
                press(114, 1, 114, 0);
                check(answers.equals(List.of(true, false, false)) && forwarded.isEmpty(), "The next press answers again");
                // Home and Power keep their paths while the question owns Volume.
                press(116, 1, 116, 0);
                check(forwarded.equals(List.of("116:1", "116:0")), "Power still reaches Android " + forwarded);
                check(onMain(test, () -> raw.ownsVoiceQuestionKeys()), "The controller says it owns the answers");
                return checks;
            } finally {
                test.runOnMainSync(() -> {
                    try {
                        set("running", false); set("keysExclusive", false);
                        ((android.os.Handler) get("main")).removeCallbacksAndMessages(null);
                    } catch (Exception ignored) { }
                });
            }
        }

        private void fixture() throws Exception {
            RawPodInputController.Listener listener = (RawPodInputController.Listener) Proxy.newProxyInstance(
                    RawPodInputController.Listener.class.getClassLoader(),
                    new Class<?>[]{RawPodInputController.Listener.class}, (proxy, method, args) -> {
                        if (method.getName().equals("onVoiceQuestionKey")) answers.add((Boolean) args[0]);
                        Class<?> type = method.getReturnType();
                        if (type == boolean.class) return Boolean.FALSE;
                        if (type == int.class) return Integer.valueOf(-1);
                        if (type == long.class) return Long.valueOf(0L);
                        if (type == float.class) return Float.valueOf(0f);
                        return null;
                    });
            CircularGestureView.Input input = new CircularGestureView.Input() {
                public boolean isReady() { return true; }
                public void sendKey(int code) { throw new AssertionError("Unexpected injected key"); }
                public void swipe(float a, float b, float c, float d, long t) { throw new AssertionError("Unexpected swipe"); }
                public void scroll(float amount) { throw new AssertionError("Unexpected scroll"); }
            };
            raw = new RawPodInputController(test.getTargetContext(), listener, input,
                    new RawPodInputController.KeyForwarder() {
                        @Override public void forward(int code, int value) { forwarded.add(code + ":" + value); }
                        @Override public void forwardTimed(int code, int value) { forwarded.add("timed" + code + ":" + value); }
                    });
            // Synthetic Native idle state that already owns both button devices: no start, streams or grabs.
            set("running", true); set("keysExclusive", true);
            key = RawPodInputController.class.getDeclaredMethod("handleHardwareKey", int.class, int.class);
            key.setAccessible(true);
        }

        /** Shows or ends the question; a shown one is treated as up for a while (past the settle time). */
        private void question(boolean on) throws Exception {
            onMain(test, () -> { raw.setVoiceQuestionKeys(on); return null; });
            test.waitForIdleSync();
            if (on) onMain(test, () -> { set("voiceKeysSince", SystemClock.uptimeMillis() - 1_000L); return null; });
        }

        private void press(int... codeValue) throws Exception {
            onMain(test, () -> {
                for (int i = 0; i < codeValue.length; i += 2) {
                    try { key.invoke(raw, codeValue[i], codeValue[i + 1]); }
                    catch (java.lang.reflect.InvocationTargetException failure) {
                        Throwable cause = failure.getCause();
                        StackTraceElement[] at = cause.getStackTrace();
                        throw new AssertionError("Key " + codeValue[i] + ":" + codeValue[i + 1] + " threw " + cause
                                + (at.length > 0 ? " at " + at[0] + (at.length > 1 ? " / " + at[1] : "") : ""), cause);
                    }
                }
                return null;
            });
        }

        private void setLong(String name, int index, long value) throws Exception {
            onMain(test, () -> { ((long[]) get(name))[index] = value; return null; });
        }

        private Object get(String name) throws Exception {
            Field f = RawPodInputController.class.getDeclaredField(name);
            f.setAccessible(true);
            return f.get(raw);
        }

        private void set(String name, Object value) throws Exception {
            Field f = RawPodInputController.class.getDeclaredField(name);
            f.setAccessible(true);
            f.set(raw, value);
        }

        private void check(boolean passed, String description) {
            checks++;
            require(passed, description);
        }
    }

    /** The Pod's own question cards say which Volume button is which (previews for review). */
    private static void podCards(File folder) throws Exception {
        for (boolean buttons : new boolean[]{true, false}) {
            for (boolean mic : new boolean[]{true, false}) {
                byte[] png = ModeChipRenderer.renderPodQuestion("Close Settings?", true, mic, buttons);
                Bitmap card = android.graphics.BitmapFactory.decodeByteArray(png, 0, png.length);
                require(card != null && card.getWidth() == VoiceQuestionLayout.CARD_WIDTH, "Pod card drawn");
                save(folder, "pod-" + (buttons ? "buttons" : "plain") + (mic ? "-listening" : "-mic-off") + ".png", onDark(card));
            }
        }
    }
    private static Bitmap onDark(Bitmap card) {
        Bitmap shown = Bitmap.createBitmap(card.getWidth(), card.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(shown);
        canvas.drawColor(0xFF0B0D11);
        canvas.drawBitmap(card, 0, 0, null);
        card.recycle();
        return shown;
    }

    private static <T> T onMain(Instrumentation test, Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        test.runOnMainSync(task);
        return task.get();
    }

    private static Object field(Object owner, String name) throws Exception {
        Field f = VoiceQuestionPrompt.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(owner);
    }

    private static int diff(int a, int b) {
        return Math.max(Math.abs(Color.red(a) - Color.red(b)),
                Math.max(Math.abs(Color.green(a) - Color.green(b)), Math.abs(Color.blue(a) - Color.blue(b))));
    }

    private static void save(File folder, String name, Bitmap image) throws Exception {
        try (FileOutputStream out = new FileOutputStream(new File(folder, name))) {
            require(image.compress(Bitmap.CompressFormat.PNG, 100, out), "Preview saved");
        } finally { image.recycle(); }
    }

    private static void require(boolean passed, String description) {
        if (!passed) throw new AssertionError(description);
    }
}
